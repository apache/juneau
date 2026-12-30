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

import static org.apache.juneau.commons.utils.CollectionUtils.*;
import static org.apache.juneau.commons.utils.IoUtils.*;
import static org.apache.juneau.commons.utils.Shorts.*;

import java.io.*;
import java.math.*;
import java.net.*;
import java.time.*;
import java.time.temporal.*;
import java.util.*;
import java.util.function.*;
import java.util.regex.*;

import org.apache.juneau.commons.bean.*;
import org.apache.juneau.marshall.*;
import org.apache.juneau.marshall.annotated.*;
import org.apache.juneau.marshall.serializer.*;
import org.apache.juneau.marshall.stream.*;

/**
 * Session object that lives for the duration of a single use of {@link CborSerializer}.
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
	"java:S110", // Inheritance depth acceptable for serializer session hierarchy
	"java:S1192", // Duplicated literals (argument/property names) read more clearly inline than as constants
	"rawtypes", // Raw BeanMap/Map/Collection casts in writeAnything() and the writeMap()/writeCollection() helpers, where element types are only known at runtime.
	"resource", // Output streams managed by calling code
	"unchecked" // Type erasure requires unchecked operations
})
public class CborSerializerSession extends OutputStreamSerializerSession implements TokenWritable, ArrayRecordWritable, BinaryAnnotatable {

	/**
	 * Builder class.
	 */
	public static class Builder extends OutputStreamSerializerSession.Builder<Builder> {

		private final boolean useTags;

		/**
		 * Constructor
		 *
		 * @param ctx The context creating this session.
		 * 	<br>Cannot be <jk>null</jk>.
		 */
		protected Builder(CborSerializer ctx) {
			super(reqnn("ctx", ctx));
			this.useTags = ctx.useTags;
		}

		@Override
		public CborSerializerSession build() {
			return new CborSerializerSession(this);
		}

	}

	private record SimpleMapEntry(Object key, Object value) {}

	// RFC 3339 date-time: full date, 'T', time with optional fraction, and 'Z' or a numeric offset.
	private static final Pattern RFC3339 = Pattern.compile("\\d{4}-\\d{2}-\\d{2}[Tt]\\d{2}:\\d{2}:\\d{2}(\\.\\d+)?([Zz]|[+-]\\d{2}:\\d{2})");

	private final boolean useTags;

	/**
	 * Creates a new builder for this object.
	 *
	 * @param ctx The context creating this session.
	 * 	<br>Cannot be <jk>null</jk>.
	 * @return A new builder.
	 */
	public static Builder create(CborSerializer ctx) {
		return new Builder(reqnn("ctx", ctx));
	}

	/**
	 * Converts the specified output target object to an {@link CborOutputStream}.
	 */
	private static CborOutputStream getCborOutputStream(SerializerPipe out) throws IOException {
		Object output = out.getRawOutput();
		if (output instanceof CborOutputStream output2)
			return output2;
		var os = new CborOutputStream(out.getOutputStream());
		out.setOutputStream(os);
		return os;
	}

	/**
	 * Constructor.
	 *
	 * @param builder The builder for this object.
	 */
	protected CborSerializerSession(Builder builder) {
		super(builder);
		useTags = builder.useTags;
	}

	/**
	 * Serializes the specified object and reports what each byte range of the output means.
	 *
	 * <p>
	 * The bytes are identical to those written by {@link #write(Object, Object)}.
	 *
	 * @param o The object to serialize.
	 * @return The bytes together with their segments.  Never <jk>null</jk>.
	 * @throws SerializeException If a problem occurred trying to convert the output.
	 */
	@Override /* BinaryAnnotatable */
	public AnnotatedBinary annotate(Object o) throws SerializeException {
		var segments = new ArrayList<BinarySegment>();
		var baos = new ByteArrayOutputStream();
		var out = new CborOutputStream(baos, new BinaryTracer(segments::add));
		try {
			write(o, out);
		} catch (IOException e) {
			throw new SerializeException(this, e);
		}
		out.finishTrace();
		return new AnnotatedBinary("cbor", baos.toByteArray(), segments);
	}

	/**
	 * Opens a low-level push generator that emits CBOR (RFC 8949) one structural event at a time,
	 * bound to this live session.
	 *
	 * <p>
	 * Containers ({@code startObject} / {@code startArray}) are emitted as CBOR
	 * <b>indefinite-length</b> markers (<c>0xBF</c> / <c>0x9F</c>) so the caller doesn't have to
	 * know element counts up front; matching {@code endXxx} calls emit the BREAK byte
	 * (<c>0xFF</c>).  Resulting bytes are valid RFC-8949 CBOR.
	 *
	 * <h4 class='section'>Builder properties honored:</h4>
	 * Databind-level settings flow through to {@link TokenWriter#object(Object) object(Object)}:
	 * <c>keepNullProperties</c>, <c>trimEmptyMaps</c>, <c>trimEmptyCollections</c>,
	 * <c>sortMaps</c>, <c>sortCollections</c>, <c>trimStrings</c>.
	 *
	 * <h4 class='section'>Builder properties NOT honored:</h4>
	 * <c>useWhitespace</c>, <c>maxIndent</c>, <c>quoteChar</c>, <c>escapeSolidus</c> (binary
	 * format &mdash; no text-formatting concepts apply); <c>uriContext</c>,
	 * <c>uriResolution</c>, <c>uriRelativity</c>, <c>listener</c>.
	 *
	 * @param output The output.  Accepts an {@link OutputStream}.
	 * @return A new {@link CborTokenWriter}.
	 * @throws IOException If the output type is not supported or could not be opened.
	 */
	@Override /* TokenWritable */
	public TokenWriter writeTokens(Object output) throws IOException {
		if (output == null)
			throw new IOException("Output cannot be null.");
		if (!(output instanceof OutputStream output2))
			throw ioex("Cannot convert object of type %s to an OutputStream.", output.getClass().getName());
		var walk = new PojoWalker.Options(
			isKeepNullProperties(),
			isTrimEmptyMaps(),
			isTrimEmptyCollections(),
			isSortMaps(),
			isSortCollections(),
			isTrimStrings(),
			getMarshallingContext());
		return new CborTokenWriter(output2, new CborTokenWriter.Settings(walk));
	}

	/**
	 * Streaming array-element {@link RecordWriter} backed by {@link CborTokenWriter}.
	 * Memory is O(1) &mdash; CBOR's writer always uses indefinite-length arrays
	 * (0x9F .. 0xFF) so element count is not required up front.
	 *
	 * @param output The output.
	 * @return A new element-streamed {@link RecordWriter}.
	 * @throws IOException If a problem occurred opening the underlying output.
	 */
	@Override /* ArrayRecordWritable */
	public RecordWriter writeArrayRecords(Object output) throws IOException {
		return StreamingArrayRecord.writer(writeTokens(output));
	}

	/*
	 * Workhorse method.
	 * Determines the type of object, and then calls the appropriate type-specific serialization method.
	 */
	@SuppressWarnings({
		"java:S3776" // Cognitive complexity acceptable for serialization dispatch logic
	})
	private CborOutputStream writeAnything(CborOutputStream out, Object o, ClassMeta<?> eType, String attrName, BeanPropertyMeta pMeta) throws SerializeException {

		if (o == null)
			return out.appendNull();

		if (eType == null)
			eType = object();

		ClassMeta<?> aType = null;
		ClassMeta<?> sType = null;

		aType = push2(attrName, o, eType);

		if (aType == null) {
			pop();   // A push is always paired with a pop, even when it returns null.
			return out.appendNull();
		}

		if (isOptional(aType)) {
			o = getOptionalValue(o);
			eType = getOptionalType(eType);
			aType = getClassMetaForObject(o, object());
		}

		sType = aType;
		String typeName = getBeanTypeName(this, eType, aType, pMeta);

		var swap = aType.getSwap(this);
		if (nn(swap)) {
			o = swap(swap, o);
			sType = swap.getSwapClassMeta(this);

			if (sType.isObject())
				sType = getClassMetaForObject(o);
		}

		if (o == null || (sType.isChar() && ((Character)o).charValue() == 0))
			out.appendNull();
		else if (sType.isBean())
			writeBeanMap(out, toBeanMap(o), typeName);
		else if (sType.isMap()) {
			if (sType.isBeanMap())
				writeBeanMap(out, (BeanMap)o, typeName);
			else
				writeMap(out, (Map)o, eType);
		} else if (sType.isCollection()) {
			writeCollection(out, (Collection)o, eType);
		} else if (sType.isByteArray()) {
			var binaryFormat = getBinaryFormat();
			if (binaryFormat == BinaryFormat.NOT_SET)
				out.appendBinary((byte[])o);
			else
				out.appendString(binaryFormat.format((byte[])o));
		} else if (sType.isArray()) {
			writeCollection(out, toList(sType.inner(), o), eType);
		} else if (sType.isBoolean()) {
			out.appendBoolean((Boolean)o);
		} else if (sType.isNumber()) {
			writeNumber(out, (Number)o);
		} else if (sType.isUri() || (nn(pMeta) && pMeta.isUri())) {
			if (useTags && (o instanceof URI || o instanceof URL))
				out.writeTag(32);
			out.appendString(resolveUri(o.toString()));
		} else if (sType.isDate()) {
			writeDateTime(out, writeDate((Date)o, sType), true);
		} else if (sType.isCalendar()) {
			writeDateTime(out, writeCalendar(o, sType), o instanceof Calendar);
		} else if (sType.isTemporal()) {
			writeDateTime(out, writeTemporal((TemporalAccessor)o, sType), o instanceof Instant || o instanceof OffsetDateTime || o instanceof ZonedDateTime);
		} else if (sType.isDuration()) {
			appendDuration(out, (Duration)o);
		} else if (sType.isPeriod()) {
			out.appendString(writePeriod((Period)o));
		} else if (sType.isStreamable()) {
			writeCollection(out, toListFromStreamable(o, sType), eType);
		} else if (sType.isReader()) {
			out.appendString(read((Reader)o, SerializerSession::handleThrown));
		} else if (sType.isInputStream()) {
			try {
				out.appendBinary(readBytes((InputStream)o));
			} catch (IOException e) {
				handleThrown(e);
			}
		} else if (useTags && o instanceof UUID u) {
			out.appendUuid(u);
		} else
			out.appendString(toString(o));

		pop();
		return out;
	}

	/*
	 * Writes a number.  With useTags, BigInteger values beyond the native integer range become tag 2/3
	 * bignums and BigDecimal values become tag 4 decimal fractions.
	 */
	private void writeNumber(CborOutputStream out, Number n) {
		if (useTags && n instanceof BigDecimal bd)
			out.appendDecimalFraction(bd);
		else if (useTags && n instanceof BigInteger bi)
			out.appendBigInteger(bi, true);
		else
			out.appendNumber(n);
	}

	/*
	 * Writes a formatted date/time string, prefixed with tag 0 when useTags is on, the type carries an offset
	 * and the configured format actually produced an RFC 3339 date-time (the tag must not misdescribe its content).
	 */
	private void writeDateTime(CborOutputStream out, String s, boolean taggable) {
		if (useTags && taggable && nn(s) && RFC3339.matcher(s).matches())
			out.writeTag(0);
		out.appendString(s);
	}

	private void writeBeanMap(CborOutputStream out, BeanMap<?> m, String typeName) throws SerializeException {

		Predicate<Object> checkNull = x -> isKeepNullProperties() || nn(x);

		var values = new ArrayList<BeanPropertyValue>();

		if (nn(typeName)) {
			BeanPropertyMeta pm = m.getMeta().getTypeProperty();
			values.add(new BeanPropertyValue(pm, pm.getName(), typeName, null));
		}

		m.forEachValue(checkNull, (pMeta, key, value, thrown) -> {
			if (nn(thrown)) {
				onBeanGetterException(pMeta, thrown);
				return;
			}
			var p = new BeanPropertyValue(pMeta, key, value, null);

			if ((! isKeepNullProperties()) && willRecurse(p)) {
				return;
			}

			values.add(p);
		});

		out.startMap(values.size());

		values.forEach(x -> {
			BeanPropertyMeta pMeta = x.getMeta();
			if (pMeta.canRead()) {
				ClassMeta<?> cMeta = (ClassMeta<?>) x.getBeanInfo();
				String key = x.getName();
				Object value = x.getValue();
				if (out.isTracing())
					out.label(BinaryRole.FIELD_NAME, key);
				writeAnything(out, key, null, null, null);
				if (out.isTracing())
					out.label(BinaryRole.VALUE, key);
				writeAnything(out, value, cMeta, key, pMeta);
			}
		});
	}

	private void writeCollection(CborOutputStream out, Collection c, ClassMeta<?> type) throws SerializeException {
		var elementType = type.getElementType();
		List<Object> l = listOfSize(c.size());
		c = sort(c);
		l.addAll(c);
		out.startArray(l.size());
		for (var i = 0; i < l.size(); i++) {
			if (out.isTracing())
				out.label(BinaryRole.ELEMENT, "[" + i + "]");
			writeAnything(out, l.get(i), elementType, "<iterator>", null);
		}
	}

	private void writeMap(CborOutputStream out, Map m, ClassMeta<?> type) throws SerializeException {

		var keyType = type.getKeyType();
		var valueType = type.getValueType();

		m = sort(m);

		List<SimpleMapEntry> entries = listOfSize(m.size());
		m.forEach((k, v) -> entries.add(new SimpleMapEntry(k, v)));

		out.startMap(entries.size());

		entries.forEach(x -> {
			Object value = x.value();
			Object key = generalize(x.key(), keyType);
			if (out.isTracing())
				out.label(BinaryRole.MAP_KEY, String.valueOf(key));
			writeAnything(out, key, keyType, null, null);
			if (out.isTracing())
				out.label(BinaryRole.VALUE, String.valueOf(key));
			writeAnything(out, value, valueType, null, null);
		});
	}

	private boolean willRecurse(BeanPropertyValue v) throws SerializeException {
		var aType = push2(v.getName(), v.getValue(), (ClassMeta<?>) v.getBeanInfo());
		pop();   // A push is always paired with a pop, even when it returns null.
		return aType == null;
	}

	@Override /* Overridden from SerializerSession */
	protected void doWrite(SerializerPipe out, Object o) throws IOException, SerializeException {
		var os = getCborOutputStream(out);
		if (os.isTracing())
			os.label(BinaryRole.ROOT, null);
		writeAnything(os, o, getExpectedRootType(o), "root", null);
	}

	private void appendDuration(CborOutputStream out, Duration value) {
		var f = getDurationFormat();
		var s = writeDuration(value);
		if (f == DurationFormat.NANOS || f == DurationFormat.MILLIS)
			out.appendNumber(Long.parseLong(s));
		else if (f == DurationFormat.SECONDS)
			out.appendNumber(Double.parseDouble(s));
		else
			out.appendString(s);
	}

}
