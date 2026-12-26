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
package org.apache.juneau.marshall.smile;

import static org.apache.juneau.commons.utils.Shorts.*;
import static org.apache.juneau.marshall.smile.SmileInputStream.Kind.*;

import java.io.*;
import java.util.*;

import org.apache.juneau.commons.bean.*;
import org.apache.juneau.commons.reflect.*;
import org.apache.juneau.marshall.*;
import org.apache.juneau.marshall.collections.*;
import org.apache.juneau.marshall.parser.*;
import org.apache.juneau.marshall.swap.spi.*;

/**
 * Session object that lives for the duration of a single use of {@link SmileParser}.
 *
 * <h2 class='section'>Notes:</h2><ul>
 * 	<li class='warn'>This class is not thread safe and is typically discarded after one use.
 * </ul>
 *
 * <h2 class='section'>See Also:</h2><ul>
 * 	<li class='link'><a class="doclink" href="https://juneau.apache.org/docs/topics/Smile">Smile</a>
 * </ul>
 */
@SuppressWarnings({
	"java:S1192", // Duplicated literals (argument/property names) read more clearly inline than as constants
	"rawtypes", // Raw types necessary for generic type handling
	"resource", // Closeable resources are owned by the caller's parser session; Eclipse JDT @Owning warning is by design.
	"unchecked" // Type erasure requires unchecked casts
})
public class SmileParserSession extends InputStreamParserSession {

	/**
	 * Builder class.
	 */
	public static class Builder extends InputStreamParserSession.Builder<Builder> {

		final int maxLength;
		final String nullKeyString;

		/**
		 * Constructor
		 *
		 * @param ctx The context creating this session.
		 * 	<br>Cannot be <jk>null</jk>.
		 */
		protected Builder(SmileParser ctx) {
			super(reqnn("ctx", ctx));
			this.maxLength = ctx.getMaxLength();
			this.nullKeyString = ctx.getNullKeyString();
		}

		@Override
		public SmileParserSession build() {
			return new SmileParserSession(this);
		}

	}

	/**
	 * Creates a new builder for this object.
	 *
	 * @param ctx The context creating this session.
	 * 	<br>Cannot be <jk>null</jk>.
	 * @return A new builder.
	 */
	public static Builder create(SmileParser ctx) {
		return new Builder(reqnn("ctx", ctx));
	}

	private final int maxLength;
	private final String nullKeyString;

	/**
	 * Constructor.
	 *
	 * @param builder The builder for this object.
	 */
	protected SmileParserSession(Builder builder) {
		super(builder);
		this.maxLength = builder.maxLength;
		this.nullKeyString = builder.nullKeyString;
	}

	/*
	 * Workhorse entry point.  Wraps readAnything0 with the shared ParserSession recursion-depth guard so that
	 * deeply nested input fails with a ParseException instead of a StackOverflowError.
	 */
	<T> T readAnything(ClassMeta<?> eType, SmileInputStream is, Object outer, BeanPropertyMeta pMeta) throws IOException, ParseException, ExecutableException {
		enterParseDepth();
		try {
			return readAnything0(eType, is, outer, pMeta);
		} finally {
			exitParseDepth();
		}
	}

	private MarshalledMap readGenericMap(SmileInputStream is, BeanPropertyMeta pMeta) throws IOException, ParseException, ExecutableException {
		var m = newGenericMap();
		String name;
		for (var i = 0; (name = is.nextName(i)) != null; i++)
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
	private <T> T readAnything0(ClassMeta<?> eType, SmileInputStream is, Object outer, BeanPropertyMeta pMeta) throws IOException, ParseException, ExecutableException {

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
			var container = k == START_ARRAY || k == START_OBJECT;
			if (k == TRUE)
				o = Boolean.TRUE;
			else if (k == FALSE)
				o = Boolean.FALSE;
			else if (! container)
				o = k == STRING ? trim((String)is.value()) : is.value();
			else if (k == START_ARRAY && sType.isObject()) {
				var jl = newGenericList();
				for (var i = 0; is.hasNextElement(i); i++)
					jl.add(readAnything(object(), is, outer, pMeta));
				o = jl;
			} else if (k == START_OBJECT && sType.isObject()) {
				o = cast(readGenericMap(is, pMeta), pMeta, eType);
			}

			if (sType.isObject()) {
				// Do nothing.
			} else if (nn(builder) || sType.canCreateNewBean(outer)) {
				if (k == START_OBJECT) {
					BeanMap m = builder == null ? newBeanMap(outer, sType.inner()) : toBeanMap(builder.create(this, eType));
					var pb = swapParentBean(m.getBean(false));
					try {
						String pName;
						for (var i = 0; (pName = is.nextName(i)) != null; i++) {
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
				if (k == START_OBJECT) {
					Map m = (sType.canCreateNewInstance(outer) ? (Map)sType.newInstance(outer) : newGenericMap(sType));
					String name;
					for (var i = 0; (name = is.nextName(i)) != null; i++) {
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
				// Merged scalar tier: one Smile value kind covers many scalar Java types; convertToType narrows.
				// A byte[]-targeted string element is a BinaryFormat-encoded payload (mirroring the serializer).
				if (container)
					throw new ParseException(this, "Invalid data type %s encountered for parse type %s", k, sType);
				var binaryFormat = getBinaryFormat();
				if (k == STRING && sType.isByteArray() && binaryFormat != BinaryFormat.NOT_SET)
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
			} else if (sType.canCreateNewInstanceFromString(outer) && k == STRING) {
				o = sType.newInstanceFromString(outer, o.toString());
			} else if (sType.isCollection()) {
				if (k == START_OBJECT) {
					o = cast(readGenericMap(is, pMeta), pMeta, eType);
				} else if (k == START_ARRAY) {
					Collection l = (sType.canCreateNewInstance(outer) ? (Collection)sType.newInstance() : newGenericList());
					for (var i = 0; is.hasNextElement(i); i++)
						l.add(readAnything(sType.getElementType(), is, l, pMeta));
					o = l;
				} else {
					throw new ParseException(this, "Invalid data type %s encountered for parse type %s", k, sType);
				}
			} else if (sType.isArray()) { // Args metadata wraps Object[], so isArray() is also true for it.
				if (k == START_OBJECT) {
					o = cast(readGenericMap(is, pMeta), pMeta, eType);
				} else if (k == START_ARRAY) {
					Collection l = newGenericList();
					for (var i = 0; is.hasNextElement(i); i++)
						l.add(readAnything(sType.isArgs() ? sType.getArg(i) : sType.getElementType(), is, l, pMeta));
					o = toArray(sType, l);
				} else {
					throw new ParseException(this, "Invalid data type %s encountered for parse type %s", k, sType);
				}
			} else if (k == START_OBJECT) {
				var m = readGenericMap(is, pMeta);
				if (m.containsKey(getBeanTypePropertyName(eType)))
					o = cast(m, pMeta, eType);
				else if (nn(sType.getProxyInvocationHandler()))
					o = checkRequired(newBeanMap(outer, sType.inner()).load(m)).getBean();
				else
					throw new ParseException(this, "Class '%s' could not be instantiated.  Reason: '%s'", cn(sType), sType.getNotABeanReason());
			} else {
				throw new ParseException(this, "Invalid data type %s encountered for parse type %s", k, sType);
			}
		}

		if (nn(swap) && nn(o))
			o = unswap(swap, o, eType);

		if (nn(parentBean()))
			setParent(eType, o, parentBean());

		return (T)o;
	}

	@Override /* Overridden from ParserSession */
	protected <T> T doRead(ParserPipe pipe, ClassMeta<T> type) throws IOException, ParseException, ExecutableException {
		try (var is = new SmileInputStream(pipe)) {
			is.setMaxLength(maxLength);
			is.readHeader();
			T t = readAnything(type, is, getOuter(), null);
			is.readEnd();
			return t;
		}
	}
}
