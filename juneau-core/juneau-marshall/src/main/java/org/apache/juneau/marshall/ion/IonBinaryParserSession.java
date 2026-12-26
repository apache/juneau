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
package org.apache.juneau.marshall.ion;

import static org.apache.juneau.commons.utils.Shorts.*;
import static org.apache.juneau.marshall.ion.IonKind.*;

import java.io.*;
import java.util.*;

import org.apache.juneau.commons.bean.*;
import org.apache.juneau.commons.reflect.*;
import org.apache.juneau.marshall.*;
import org.apache.juneau.marshall.collections.*;
import org.apache.juneau.marshall.parser.*;
import org.apache.juneau.marshall.swap.spi.*;

/**
 * Session object that lives for the duration of a single use of {@link IonBinaryParser}.
 *
 * <h2 class='section'>Notes:</h2><ul>
 * 	<li class='warn'>This class is not thread safe and is typically discarded after one use.
 * </ul>
 *
 * <h2 class='section'>See Also:</h2><ul>
 * 	<li class='link'><a class="doclink" href="https://juneau.apache.org/docs/topics/Ion">Ion</a>
 * </ul>
 */
@SuppressWarnings({
	"java:S1192", // Duplicated literals (argument/property names) read more clearly inline than as constants
	"rawtypes", // Raw types necessary for generic type handling
	"resource", // Closeable resources are owned by the caller's parser session; Eclipse JDT @Owning warning is by design.
	"unchecked" // Type erasure requires unchecked casts
})
public class IonBinaryParserSession extends InputStreamParserSession {

	/**
	 * Builder class.
	 */
	public static class Builder extends InputStreamParserSession.Builder<Builder> {

		final int maxLength;
		final int maxSymbols;
		final String nullKeyString;

		/**
		 * Constructor
		 *
		 * @param ctx The context creating this session.
		 * 	<br>Cannot be <jk>null</jk>.
		 */
		protected Builder(IonBinaryParser ctx) {
			super(reqnn("ctx", ctx));
			this.maxLength = ctx.getMaxLength();
			this.maxSymbols = ctx.getMaxSymbols();
			this.nullKeyString = ctx.getNullKeyString();
		}

		@Override
		public IonBinaryParserSession build() {
			return new IonBinaryParserSession(this);
		}

	}

	/**
	 * Creates a new builder for this object.
	 *
	 * @param ctx The context creating this session.
	 * 	<br>Cannot be <jk>null</jk>.
	 * @return A new builder.
	 */
	public static Builder create(IonBinaryParser ctx) {
		return new Builder(reqnn("ctx", ctx));
	}

	private final int maxLength;
	private final int maxSymbols;
	private final String nullKeyString;

	/**
	 * Constructor.
	 *
	 * @param builder The builder for this object.
	 */
	protected IonBinaryParserSession(Builder builder) {
		super(builder);
		this.maxLength = builder.maxLength;
		this.maxSymbols = builder.maxSymbols;
		this.nullKeyString = builder.nullKeyString;
	}

	/*
	 * Workhorse entry point.  Wraps readAnything0 with the shared ParserSession recursion-depth guard so that
	 * deeply nested input fails with a ParseException instead of a StackOverflowError.
	 */
	<T> T readAnything(ClassMeta<?> eType, IonBinaryReader is, Object outer, BeanPropertyMeta pMeta) throws IOException, ParseException, ExecutableException {
		enterParseDepth();
		try {
			return readAnything0(eType, is, outer, pMeta);
		} finally {
			exitParseDepth();
		}
	}

	private MarshalledMap readGenericMap(IonBinaryReader is, BeanPropertyMeta pMeta) throws IOException, ParseException, ExecutableException {
		var m = newGenericMap();
		String name;
		while ((name = is.nextName()) != null)
			m.put(eq(name, nullKeyString) ? null : trim(name), readAnything(object(), is, m, pMeta));
		return m;
	}

	/*
	 * Workhorse method.
	 */
	@SuppressWarnings({
		"java:S3776", // Cognitive complexity acceptable for this specific logic
		"java:S6541" // Single-threaded session contexts do not require synchronization
	})
	private <T> T readAnything0(ClassMeta<?> eType, IonBinaryReader is, Object outer, BeanPropertyMeta pMeta) throws IOException, ParseException, ExecutableException {

		var swap = (ObjectSwap<T,Object>)eType.getSwap(this);
		var builder = (BuilderSwap<T,Object>)eType.getBuilderSwap(this);
		ClassMeta<?> sType;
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
		var k = is.next();

		if (k != NULL) {
			var container = k == START_LIST || k == START_STRUCT;
			if (! container)
				o = k == STRING ? trim((String)is.value()) : is.value();
			else if (k == START_LIST && sType.isObject()) {
				var jl = newGenericList();
				while (is.hasNextElement())
					jl.add(readAnything(object(), is, outer, pMeta));
				o = jl;
			} else if (k == START_STRUCT && sType.isObject()) {
				o = cast(readGenericMap(is, pMeta), pMeta, eType);
			}

			if (sType.isObject() || (k == BLOB && eType.isByteArray())) {
				// Do nothing (raw blob bytes bypass any BinaryFormat swap).
			} else if (nn(builder) || sType.canCreateNewBean(outer)) {
				if (k == START_STRUCT) {
					BeanMap m = builder == null ? newBeanMap(outer, sType.inner()) : toBeanMap(builder.create(this, eType));
					var pb = swapParentBean(m.getBean(false));
					try {
						String pName;
						while ((pName = is.nextName()) != null) {
							var bpm = m.getPropertyMeta(pName);
							if (bpm == null) {
								if (eq(pName, getBeanTypePropertyName(eType)))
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
					throw new ParseException(this, "Invalid data type %s encountered for parse type %s", k, sType);
				}
			} else if (sType.isMap()) {
				if (k == START_STRUCT) {
					Map m = (sType.canCreateNewInstance(outer) ? (Map)sType.newInstance(outer) : newGenericMap(sType));
					String name;
					while ((name = is.nextName()) != null) {
						Object key = eq(name, nullKeyString) ? null : convertToType(trim(name), sType.getKeyType());
						var vt = sType.getValueType();
						Object value = readAnything(vt, is, m, pMeta);
						setName(vt, value, key);
						m.put(key, value);
					}
					o = m;
				} else {
					throw new ParseException(this, "Invalid data type %s encountered for parse type %s", k, sType);
				}
			} else if (sType.isBoolean() || sType.isCharSequence() || sType.isChar() || sType.isNumber() || sType.isByteArray()) {
				// Merged scalar tier: one Ion value kind covers many scalar Java types; convertToType narrows.
				// A byte[]-targeted string element is a BinaryFormat-encoded payload (mirroring the serializer).
				var binaryFormat = getBinaryFormat();
				if (k == STRING && sType.isByteArray() && binaryFormat != BinaryFormat.NOT_SET)
					o = binaryFormat.parse((String)o);
				else if (! (k == BLOB && sType.isByteArray()))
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
			} else if (sType.canCreateNewInstanceFromString(outer) && k == STRING) {
				o = sType.newInstanceFromString(outer, o.toString());
			} else if (sType.isCollection()) {
				if (k == START_STRUCT) {
					o = cast(readGenericMap(is, pMeta), pMeta, eType);
					requireAssignable(o, Collection.class, sType);
				} else if (k == START_LIST) {
					Collection l = (sType.canCreateNewInstance(outer) ? (Collection)sType.newInstance() : newGenericList());
					while (is.hasNextElement())
						l.add(readAnything(sType.getElementType(), is, l, pMeta));
					o = l;
				} else {
					throw new ParseException(this, "Invalid data type %s encountered for parse type %s", k, sType);
				}
			} else if (sType.isArray()) { // Args metadata wraps Object[], so isArray() is also true for it.
				if (k == START_STRUCT) {
					o = cast(readGenericMap(is, pMeta), pMeta, eType);
					requireArray(o, sType);
				} else if (k == START_LIST) {
					Collection l = newGenericList();
					for (var i = 0; is.hasNextElement(); i++)
						l.add(readAnything(sType.isArgs() ? sType.getArg(i) : sType.getElementType(), is, l, pMeta));
					o = toArray(sType, l);
				} else {
					throw new ParseException(this, "Invalid data type %s encountered for parse type %s", k, sType);
				}
			} else if (k == START_STRUCT) {
				var m = readGenericMap(is, pMeta);
				if (m.containsKey(getBeanTypePropertyName(eType))) {
					o = cast(m, pMeta, eType);
					requireAssignable(o, sType.inner(), sType);
				} else if (nn(sType.getProxyInvocationHandler()))
					o = checkRequired(newBeanMap(outer, sType.inner()).load(m)).getBean();
				else
					throw new ParseException(this, "Class '%s' could not be instantiated.  Reason: '%s'", cn(sType), sType.getNotABeanReason());
			} else {
				throw new ParseException(this, "Invalid data type %s encountered for parse type %s", k, sType);
			}
		}

		if (nn(swap) && nn(o) && ! (k == BLOB && eType.isByteArray()))
			o = unswap(swap, o, eType);

		if (nn(parentBean()))
			setParent(eType, o, parentBean());

		return (T)o;
	}

	private void requireAssignable(Object o, Class<?> c, ClassMeta<?> sType) throws ParseException {
		if (nn(o) && ! c.isInstance(o))
			throw new ParseException(this, "Class '%s' could not be instantiated from the parsed data.  Parsed type: '%s'", cn(sType), cn(o));
	}

	private void requireArray(Object o, ClassMeta<?> sType) throws ParseException {
		if (nn(o) && ! o.getClass().isArray())
			throw new ParseException(this, "Class '%s' could not be instantiated from the parsed data.  Parsed type: '%s'", cn(sType), cn(o));
	}

	@Override /* Overridden from ParserSession */
	protected <T> T doRead(ParserPipe pipe, ClassMeta<T> type) throws IOException, ParseException, ExecutableException {
		try (var is = new IonBinaryReader(pipe)) {
			is.setMaxLength(maxLength);
			is.setMaxSymbols(maxSymbols);
			is.readHeader();
			T t = readAnything(type, is, getOuter(), null);
			is.readEnd();
			return t;
		}
	}
}
