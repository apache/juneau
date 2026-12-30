/*
 * Licensed to the Apache Software Foundation (ASF) under one or more
 * contributor license agreements.  See the NOTICE file distributed with
 * this work for additional information regarding copyright ownership.
 * The ASF licenses this file to You under the Apache License, Version 2.0
 * (the "License"); you may not use this file except in compliance with
 * the License.  You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.apache.juneau.marshall.cbor;

import static org.apache.juneau.commons.utils.Shorts.*;
import static org.apache.juneau.marshall.cbor.DataType.*;

import java.io.*;
import java.math.*;
import java.nio.*;
import java.util.*;

import org.apache.juneau.commons.bean.*;
import org.apache.juneau.commons.reflect.*;
import org.apache.juneau.marshall.*;
import org.apache.juneau.marshall.parser.*;
import org.apache.juneau.marshall.stream.*;
import org.apache.juneau.marshall.swap.spi.*;

/**
 * Session object that lives for the duration of a single use of {@link CborParser}.
 *
 * <h2 class='section'>Notes:</h2><ul>
 * 	<li class='warn'>This class is not thread safe and is typically discarded after one use.
 * </ul>
 *
 * <h2 class='section'>See Also:</h2><ul>
 * 	<li class='link'><a class="doclink" href="https://juneau.apache.org/docs/topics/Cbor">CBOR</a>
 * </ul>
 */
@SuppressWarnings({
	"java:S1192", // Duplicated literals (argument/property names) read more clearly inline than as constants
	"rawtypes", // Raw types necessary for generic type handling
	"resource", // Closeable resources are owned by the caller's parser session; Eclipse JDT @Owning warning is by design.
	"unchecked" // Type erasure requires unchecked casts
})
public class CborParserSession extends InputStreamParserSession implements TokenReadable, ArrayRecordReadable {

	/**
	 * Builder class.
	 */
	public static class Builder extends InputStreamParserSession.Builder<Builder> {

		final boolean nativeMode;
		final int maxLength;

		/**
		 * Constructor
		 *
		 * @param ctx The context creating this session.
		 * 	<br>Cannot be <jk>null</jk>.
		 */
		protected Builder(CborParser ctx) {
			super(reqnn("ctx", ctx));
			this.nativeMode = ctx.isNativeMode();
			this.maxLength = ctx.getMaxLength();
		}

		@Override
		public CborParserSession build() {
			return new CborParserSession(this);
		}

	}

	/**
	 * Creates a new builder for this object.
	 *
	 * @param ctx The context creating this session.
	 * 	<br>Cannot be <jk>null</jk>.
	 * @return A new builder.
	 */
	public static Builder create(CborParser ctx) {
		return new Builder(reqnn("ctx", ctx));
	}

	private final boolean nativeMode;
	private final int maxLength;

	/**
	 * Constructor.
	 *
	 * @param builder The builder for this object.
	 */
	protected CborParserSession(Builder builder) {
		super(builder);
		this.nativeMode = builder.nativeMode;
		this.maxLength = builder.maxLength;
	}

	/**
	 * Opens a low-level pull-parser cursor over a CBOR document, bound to this live session.
	 *
	 * <p>
	 * CBOR is already a token-shaped wire format (RFC 8949), so this cursor maps almost directly
	 * onto {@link CborInputStream#readDataType()}.  Indefinite-length containers
	 * (<c>0x9F</c> / <c>0xBF</c>) are handled by tracking a sentinel element-count of -1 on the
	 * container stack and emitting END_* on encountering the BREAK byte.
	 *
	 * <h4 class='section'>Builder properties honored:</h4>
	 * <c>autoCloseStreams</c>, <c>unbuffered</c>.
	 *
	 * <h4 class='section'>Builder properties NOT honored:</h4>
	 * <c>listener</c>, <c>debugOutputLines</c>, <c>consumes</c>, swaps, {@code @Schema}.
	 *
	 * @param input The input.
	 * @return A new {@link CborTokenReader}.
	 * @throws IOException If a problem occurred opening the underlying input.
	 */
	@SuppressWarnings({
		"java:S2095" // ParserPipe lifecycle is transferred to the returned CborTokenReader, which closes it via its own close(); the caller owns the cursor via try-with-resources.
	})
	@Override /* TokenReadable */
	public TokenReader readTokens(Object input) throws IOException {
		var pipe = new ParserPipe(input, isDebug(), isAutoCloseStreams(), isUnbuffered(), null);
		return new CborTokenReader(pipe, this).setNativeMode(nativeMode).setMaxLength(maxLength);
	}

	/**
	 * Streaming array-element {@link RecordReader} backed by {@link CborTokenReader}.
	 * Memory is O(1) in the array length &mdash; CBOR's indefinite-length array support
	 * (0x9F .. 0xFF) makes the wrapper trivial.
	 *
	 * @param input The input.
	 * @return A new element-streamed {@link RecordReader}.
	 * @throws IOException If a problem occurred opening the underlying input.
	 */
	@Override /* ArrayRecordReadable */
	public RecordReader readArrayRecords(Object input) throws IOException {
		try {
			return StreamingArrayRecord.reader(readTokens(input));
		} catch (ParseException e) {
			throw new IOException(e);
		}
	}

	/*
	 * Workhorse entry point.  Wraps readAnything0 with the shared ParserSession recursion-depth guard so that
	 * an adversarial deeply-nested document fails with a ParseException instead of a StackOverflowError.
	 */
	<T> T readAnything(ClassMeta<?> eType, CborInputStream is, Object outer, BeanPropertyMeta pMeta) throws IOException, ParseException, ExecutableException {
		enterParseDepth();
		try {
			return readAnything0(eType, is, outer, pMeta);
		} finally {
			exitParseDepth();
		}
	}

	/*
	 * Workhorse method.
	 */
	@SuppressWarnings({
		"java:S3776", // Cognitive complexity acceptable for this specific logic
		"java:S6541" // Single-threaded session contexts do not require synchronization
	})
	private <T> T readAnything0(ClassMeta<?> eType, CborInputStream is, Object outer, BeanPropertyMeta pMeta) throws IOException, ParseException, ExecutableException {

		if (eType == null)
			eType = object();
		var swap = (ObjectSwap<T,Object>)eType.getSwap(this);
		var builder = (BuilderSwap<T,Object>)eType.getBuilderSwap(this);
		ClassMeta<?> sType = null;
		if (nn(builder))
			sType = builder.getBuilderClassMeta(this);
		else if (nn(swap))
			sType = swap.getSwapClassMeta(this);
		else
			sType = eType;

		if (sType.isOptional())
			return (T)o(readAnything(eType.getElementType(), is, outer, pMeta));

		setCurrentClass(sType);

		Object o = null;
		DataType dt = is.readDataType();
		var indefinite = is.isIndefinite();
		long len = indefinite ? -1 : is.readLength();

		// Handle CBOR semantic tags: remember the tag nearest the data item, then parse that item.  Unknown tags are ignored.
		long tag = -1;
		var tagCount = 0;
		while (dt == TAG) {
			if (++tagCount > MAX_TAG_CHAIN)
				throw new ParseException(this, "CBOR semantic tag chain exceeds the maximum of %s tags.", MAX_TAG_CHAIN);
			tag = len;
			dt = is.readDataType();
			indefinite = is.isIndefinite();
			len = indefinite ? -1 : is.readLength();
		}

		// Bound a definite array/map element count up front.  This is the databind path (elements
		// accumulate into a collection below); the O(1)-memory streaming cursor is intentionally exempt so
		// it can still emit tokens for large definite-length containers.  A definite container whose
		// declared count is negative (e.g. an 8-byte 0xFFFFFFFFFFFFFFFF argument) is rejected here too.
		if ((dt == ARRAY || dt == MAP) && !indefinite)
			is.checkLength(len, dt == ARRAY ? "array" : "map");

		if ((tag == TAG_DATE_TIME || tag == TAG_URI) && dt != STRING)
			throw new ParseException(this, "CBOR tag %s requires a text string but found %s.", tag, dt);

		if (dt == NULL && (tag == 2 || tag == 3 || tag == 4 || tag == TAG_UUID))
			throw new ParseException(this, "CBOR tag %s requires %s but found %s.", tag, tag == 4 ? "a two-element array" : "a byte string", dt);

		var tagged = dt == NULL ? null : readTagged(tag, dt, len, indefinite, is, outer, pMeta);

		if (nn(tagged)) {
			// A tag-decoded value (BigInteger, BigDecimal or UUID).
			o = sType.isObject() || sType.inner().isInstance(tagged) ? tagged : convertToType(tagged, sType);
		} else if (dt != NULL) {
			if (dt == BOOLEAN)
				o = is.readBoolean();
			else if (dt == UINT || dt == NINT) {
				// Surface unsigned 64-bit by the target Java type (175fc GAP-1, aligned with the
				// proto-binary R5 decision): a BigInteger field carries the full magnitude (values
				// beyond signed long widen losslessly); any other type keeps the raw 64-bit bits as
				// a long (preserving the native int64 round-trip used by epoch/millis temporal and
				// duration values).
				o = sType.inner() == BigInteger.class ? is.readBigInteger() : (Object)is.readLong();
			}
			else if (dt == FLOAT) {
				// Prefer double for conversion; single-precision if target is Float
				if (sType.isFloat() && !sType.isDouble())
					o = is.readFloat();
				else
					o = is.readDouble();
			} else if (dt == STRING)
				o = trim(is.readString());
			else if (dt == BINARY)
				o = is.readBinary();
			else if (dt == ARRAY && sType.isObject()) {
				var jl = newGenericList();
				for (var i = 0; shouldContinueContainer(is, len, i); i++)
					jl.add(readAnything(object(), is, outer, pMeta));
				o = jl;
			} else if (dt == MAP && sType.isObject()) {
				var jm = newGenericMap();
				for (var i = 0; shouldContinueContainer(is, len, i); i++)
					jm.put((String)readAnything(string(), is, outer, pMeta), readAnything(object(), is, jm, pMeta));
				o = cast(jm, pMeta, eType);
			}

			if (sType.isObject()) {
				// Do nothing.
			} else if (nn(builder) || sType.canCreateNewBean(outer)) {
				if (dt == MAP) {
					BeanMap m = builder == null ? newBeanMap(outer, sType.inner()) : toBeanMap(builder.create(this, eType));
					var pb = swapParentBean(m.getBean(false));
					try {
						for (var i = 0; shouldContinueContainer(is, len, i); i++) {
							String pName = readAnything(string(), is, m.getBean(false), null);
							if (pName == null)
								throw new ParseException(this, "Null property name encountered for parse type %s", sType);
							var bpm = m.getPropertyMeta(pName);
							if (bpm == null) {
								if (pName.equals(getBeanTypePropertyName(eType)))
									readAnything(object(), is, null, null);
								else
									onUnknownProperty(pName, m, readAnything(object(), is, null, null));
							} else {
								var cm = (ClassMeta<?>) bpm.getBeanInfo();
								Object value = readAnything(cm, is, m.getBean(false), bpm);
								setName(cm, value, pName);
								try {
									bpm.set(m, pName, value);
								} catch (BeanRuntimeException e) {
									onBeanSetterException(bpm, e);
									throw e;
								}
							}
						}
					} finally {
						swapParentBean(pb);
					}
					o = builder == null ? checkRequired(m).getBean() : builder.build(this, checkRequired(m).getBean(), eType);
				} else {
					throw new ParseException(this, "Invalid data type %s encountered for parse type %s", dt, sType);
				}
			} else if (sType.isMap()) {
				if (dt == MAP) {
					Map m = (sType.canCreateNewInstance(outer) ? (Map)sType.newInstance(outer) : newGenericMap(sType));
					for (var i = 0; shouldContinueContainer(is, len, i); i++) {
						Object key = readAnything(sType.getKeyType(), is, outer, pMeta);
						var vt = sType.getValueType();
						Object value = readAnything(vt, is, m, pMeta);
						setName(vt, value, key);
						m.put(key, value);
					}
					o = m;
				} else {
					throw new ParseException(this, "Invalid data type %s encountered for parse type %s", dt, sType);
				}
			} else if (sType.isBoolean() || sType.isCharSequence() || sType.isChar() || sType.isNumber() || sType.isByteArray()) {
				// Merged scalar tier: one CBOR data type (BOOLEAN/UINT/NINT/FLOAT/STRING/BINARY) covers
				// many scalar Java types — the read already happened above and convertToType narrows.
				// A byte[]-targeted string element is a BinaryFormat-encoded payload (mirroring the
				// serializer) rather than a literal string - decode it back to bytes directly, since
				// the generic String-to-byte[] conversion doesn't know about BinaryFormat.
				var binaryFormat = getBinaryFormat();
				if (dt == STRING && sType.isByteArray() && binaryFormat != BinaryFormat.NOT_SET)
					o = binaryFormat.parse((String)o);
				else
					o = convertToType(o, sType);
			} else if (sType.isDate()) {
				o = readDate(String.valueOf(o), sType);
			} else if (sType.isCalendar()) {
				o = readCalendar(String.valueOf(o), sType);
			} else if (sType.isTemporal()) {
				o = readTemporal(String.valueOf(o), sType);
			} else if (sType.isDuration()) {
				o = readDuration(String.valueOf(o));
			} else if (sType.isPeriod()) {
				o = readPeriod(String.valueOf(o));
			} else if (sType.canCreateNewInstanceFromString(outer) && dt == STRING) {
				o = sType.newInstanceFromString(outer, o == null ? "" : o.toString());
			} else if (sType.isCollection()) {
				if (dt == MAP) {
					var m = newGenericMap();
					for (var i = 0; shouldContinueContainer(is, len, i); i++)
						m.put((String)readAnything(string(), is, outer, pMeta), readAnything(object(), is, m, pMeta));
					o = cast(m, pMeta, eType);
				} else if (dt == ARRAY) {
					Collection l = (sType.canCreateNewInstance(outer) ? (Collection)sType.newInstance() : newGenericList());
					for (var i = 0; shouldContinueContainer(is, len, i); i++)
						l.add(readAnything(sType.getElementType(), is, l, pMeta));
					o = l;
				} else {
					throw new ParseException(this, "Invalid data type %s encountered for parse type %s", dt, sType);
				}
			} else if (sType.isArray() || sType.isArgs()) {
				if (dt == MAP) {
					var m = newGenericMap();
					for (var i = 0; shouldContinueContainer(is, len, i); i++)
						m.put((String)readAnything(string(), is, outer, pMeta), readAnything(object(), is, m, pMeta));
					o = cast(m, pMeta, eType);
				} else if (dt == ARRAY) {
					Collection l = (sType.isCollection() && sType.canCreateNewInstance(outer) ? (Collection)sType.newInstance() : newGenericList());
					for (var i = 0; shouldContinueContainer(is, len, i); i++)
						l.add(readAnything(sType.isArgs() ? sType.getArg(i) : sType.getElementType(), is, l, pMeta));
					o = toArray(sType, l);
				} else {
					throw new ParseException(this, "Invalid data type %s encountered for parse type %s", dt, sType);
				}
			} else if (dt == MAP) {
				var m = newGenericMap();
				for (var i = 0; shouldContinueContainer(is, len, i); i++)
					m.put((String)readAnything(string(), is, outer, pMeta), readAnything(object(), is, m, pMeta));
				if (m.containsKey(getBeanTypePropertyName(eType)))
					o = cast(m, pMeta, eType);
				else if (nn(sType.getProxyInvocationHandler()))
					o = checkRequired(newBeanMap(outer, sType.inner()).load(m)).getBean();
				else
					throw new ParseException(this, "Class '%s' could not be instantiated.  Reason: '%s'", cn(sType), sType.getNotABeanReason());
			} else if (dt == UNDEFINED || dt == SIMPLE) {
				// Treat as null for unknown simple values
				o = null;
			} else {
				throw new ParseException(this, "Invalid data type %s encountered for parse type %s", dt, sType);
			}
		}

		if (nn(swap) && nn(o))
			o = unswap(swap, o, eType);

		if (nn(parentBean()))
			setParent(eType, o, parentBean());

		return (T)o;
	}

	private static final int MAX_TAG_CHAIN = 64;
	private static final int TAG_DATE_TIME = 0;
	private static final int TAG_URI = 32;
	private static final int TAG_UUID = 37;

	/*
	 * Decodes the value following tag 2, 3, 4 or 37.  Returns null when the tag is not one of those (the item is then parsed normally).
	 * A known tag over the wrong shape throws a ParseException.
	 */
	@SuppressWarnings({
		"java:S3776" // One branch per supported tag is inherent to the tag dispatch.
	})
	private Object readTagged(long tag, DataType dt, long len, boolean indefinite, CborInputStream is, Object outer, BeanPropertyMeta pMeta) throws IOException, ParseException {
		if (tag == 2 || tag == 3) {
			if (dt != BINARY)
				throw new ParseException(this, "CBOR tag %s requires a byte string but found %s.", tag, dt);
			var magnitude = new BigInteger(1, is.readBinary());
			return tag == 2 ? magnitude : BigInteger.ONE.negate().subtract(magnitude);
		}
		if (tag == 4) {
			if (dt != ARRAY || indefinite || len != 2)
				throw new ParseException(this, "CBOR tag 4 requires a two-element array but found %s.", dt);
			var exponent = readAnything(getClassMeta(Long.class), is, outer, pMeta);
			var mantissa = readAnything(getClassMeta(BigInteger.class), is, outer, pMeta);
			try {
				return new BigDecimal((BigInteger)mantissa, Math.toIntExact(-(Long)exponent));
			} catch (ArithmeticException | ClassCastException | NullPointerException e) {
				throw new ParseException(this, e, "Invalid CBOR tag 4 decimal fraction.");
			}
		}
		if (tag == 37) {
			if (dt != BINARY)
				throw new ParseException(this, "CBOR tag 37 requires a byte string but found %s.", dt);
			var bytes = is.readBinary();
			if (bytes.length != 16)
				throw new ParseException(this, "CBOR tag 37 requires a 16-byte string but found %s bytes.", bytes.length);
			var bb = ByteBuffer.wrap(bytes);
			return new UUID(bb.getLong(), bb.getLong());
		}
		return null;
	}

	@Override /* Overridden from ParserSession */
	protected <T> T doRead(ParserPipe pipe, ClassMeta<T> type) throws IOException, ParseException, ExecutableException {
		try (CborInputStream is = new CborInputStream(pipe)) {
			is.setMaxLength(maxLength);
			return readAnything(type, is, getOuter(), null);
		}
	}

	/**
	 * Returns whether the next iteration of a CBOR container loop should run.
	 *
	 * <p>
	 * For definite-length containers (<c>len &gt;= 0</c>) returns <jk>true</jk> while
	 * <c>i &lt; len</c>.  For indefinite-length containers (<c>len == -1</c>) peeks for the BREAK
	 * marker and returns <jk>false</jk> when found (consuming the BREAK byte), <jk>true</jk>
	 * otherwise.  In the indefinite case the accumulated element count is bounded by the configured
	 * maximum so a never-terminating stream of elements cannot grow the collection without limit.
	 */
	private static boolean shouldContinueContainer(CborInputStream is, long len, int i) throws IOException {
		if (len == -1) {
			is.checkLength(i, "container");
			return !is.peekBreak();
		}
		return i < len;
	}
}
