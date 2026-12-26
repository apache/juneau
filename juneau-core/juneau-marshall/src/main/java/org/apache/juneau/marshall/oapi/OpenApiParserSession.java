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
package org.apache.juneau.marshall.oapi;

import static org.apache.juneau.commons.httppart.HttpPartCollectionFormat.*;
import static org.apache.juneau.commons.httppart.HttpPartDataType.*;
import static org.apache.juneau.commons.httppart.HttpPartFormat.*;
import static org.apache.juneau.commons.utils.ObjectUtils.*;
import static org.apache.juneau.commons.utils.Shorts.*;
import static org.apache.juneau.commons.utils.StringUtils.*;

import java.io.*;
import java.lang.reflect.*;
import java.util.*;

import org.apache.juneau.commons.httppart.*;
import org.apache.juneau.commons.reflect.*;
import org.apache.juneau.commons.time.*;
import org.apache.juneau.commons.utils.*;
import org.apache.juneau.marshall.*;
import org.apache.juneau.marshall.collections.*;
import org.apache.juneau.marshall.httppart.*;
import org.apache.juneau.marshall.parser.*;
import org.apache.juneau.marshall.swap.spi.*;
import org.apache.juneau.marshall.uon.*;
import org.apache.juneau.marshall.utils.*;

/**
 * Session object that lives for the duration of a single use of {@link OpenApiParser}.
 *
 * <h2 class='section'>Notes:</h2><ul>
 * 	<li class='warn'>This class is not thread safe and is typically discarded after one use.
 * </ul>
 *
 * <h2 class='section'>See Also:</h2><ul>
 * 	<li class='link'><a class="doclink" href="https://juneau.apache.org/docs/topics/OpenApiSupport">OpenApi</a>

 * </ul>
 */
@SuppressWarnings({
	"java:S110", // Inheritance depth acceptable for OpenApiParserSession hierarchy
	"java:S3776", // Branching is inherent to part-format dispatch
	"unchecked" // (T) casts of parsed part values and (Map<String,Object>) cast of type.newInstance() in the OBJECT part path follow the requested ClassMeta
})
public class OpenApiParserSession extends UonParserSession {

	/**
	 * Builder class.
	 */
	public static class Builder extends UonParserSession.Builder<Builder> {

		private final OpenApiParser ctx;

		/**
		 * Constructor
		 *
		 * @param ctx The context creating this session.
		 */
		protected Builder(OpenApiParser ctx) {
			super(ctx);
			this.ctx = ctx;
		}

		@Override
		public OpenApiParserSession build() {
			return new OpenApiParserSession(this);
		}

	}

	// Cache these for faster lookup
	private static final MarshallingContext BC = MarshallingContext.DEFAULT;
	private static final ClassMeta<Long> CM_Long = BC.getClassMeta(Long.class);
	private static final ClassMeta<Integer> CM_Integer = BC.getClassMeta(Integer.class);
	private static final ClassMeta<Double> CM_Double = BC.getClassMeta(Double.class);
	private static final ClassMeta<Float> CM_Float = BC.getClassMeta(Float.class);
	private static final ClassMeta<Boolean> CM_Boolean = BC.getClassMeta(Boolean.class);
	private static final ClassMeta<JsonList> CM_JsonList = BC.getClassMeta(JsonList.class);

	private static final ClassMeta<JsonMap> CM_JsonMap = BC.getClassMeta(JsonMap.class);

	private static final HttpPartSchema DEFAULT_SCHEMA = HttpPartSchema.DEFAULT;

	/**
	 * Creates a new builder for this object.
	 *
	 * @param ctx The context creating this session.
	 * @return A new builder.
	 */
	public static Builder create(OpenApiParser ctx) {
		return new Builder(ctx);
	}

	private final OpenApiParser ctx;

	/**
	 * Constructor.
	 *
	 * @param builder The builder for this object.
	 */
	protected OpenApiParserSession(Builder builder) {
		super(builder);
		ctx = builder.ctx;
	}

	@Override /* Overridden from HttpPartParser */
	public <T> T read(HttpPartType partType, HttpPartSchema schema, String in, ClassMeta<T> type) throws ParseException, SchemaValidationException {
		if (partType == null)
			partType = HttpPartType.OTHER;

		var isOptional = type.isOptional();

		while (nn(type) && type.isOptional())
			type = (ClassMeta<T>)type.getElementType();

		if (type == null)
			type = (ClassMeta<T>)object();

		schema = coalesce(schema, getSchema(), DEFAULT_SCHEMA);

		T t = readInner(partType, schema, in, type);
		if (t == null && type.isPrimitive())
			t = type.getPrimitiveDefault();
		schema.validateOutput(t);

		if (isOptional)
			t = (T)o(t);

		return t;
	}

	@SuppressWarnings({
		"java:S3776", // Cognitive complexity acceptable for this specific logic
		"java:S6541" // Single-threaded session contexts do not require synchronization
	})
	private <T> T readInner(HttpPartType partType, HttpPartSchema schema, String in, ClassMeta<T> type) throws SchemaValidationException, ParseException {
		schema.validateInput(in);
		if (in == null || eq(in, "null")) {
			if (schema.getDefault() == null)
				return null;
			in = schema.getDefault();
		} else {

			var swap = (ObjectSwap<T,Object>)type.getSwap(this);
			var builder = (BuilderSwap<T,Object>)type.getBuilderSwap(this);
			ClassMeta<?> sType = null;
			if (nn(builder))
				sType = builder.getBuilderClassMeta(this);
			else if (nn(swap))
				sType = swap.getSwapClassMeta(this);
			else
				sType = type;

			if (sType.isOptional())
				return (T)o(readInner(partType, schema, in, sType.getElementType()));

			var t = schema.getType(sType);
			if (partType == null)
				partType = HttpPartType.OTHER;

			var f = schema.getFormat(sType);
			if (f == HttpPartFormat.NO_FORMAT)
				f = ctx.getFormat();

			if (t == STRING) {
				if (sType.isObject()) {
					if (f == BYTE)
						return toType(base64Decode(in), type);
					if (f == DATE || f == DATE_TIME) {
						var in2 = in;
						return toType(o(in).filter(x1 -> ! isBlank(x1)).map(x -> GranularZonedDateTime.of(in2).getZonedDateTime()).map(GregorianCalendar::from).orElse(null), type);
					}
					if (f == BINARY)
						return toType(fromHex(in), type);
					if (f == BINARY_SPACED)
						return toType(fromSpacedHex(in), type);
					if (f == HttpPartFormat.UON)
						return super.read(partType, schema, in, type);
					return toType(in, type);
				}
				if (f == BYTE)
					return toType(base64Decode(in), type);
				if (f == DATE || f == DATE_TIME) {
					if (type.isDateOrCalendarOrTemporal())
						return toType(Iso8601Utils.parse(in, type, getTimeZone()), type);
					return toType(in, type);
				}
				if (f == BINARY)
					return toType(fromHex(in), type);
				if (f == BINARY_SPACED)
					return toType(fromSpacedHex(in), type);
				if (f == HttpPartFormat.UON)
					return super.read(partType, schema, in, type);
				return toType(in, type);

			} else if (t == BOOLEAN) {
				if (type.isObject())
					type = (ClassMeta<T>)CM_Boolean;
				if (type.isBoolean())
					return super.read(partType, schema, in, type);
				return toType(super.read(partType, schema, in, CM_Boolean), type);

			} else if (t == INTEGER) {
				if (type.isObject()) {
					if (f == INT64)
						type = (ClassMeta<T>)CM_Long;
					else
						type = (ClassMeta<T>)CM_Integer;
				}
				if (type.isNumber())
					return super.read(partType, schema, in, type);
				return toType(super.read(partType, schema, in, CM_Integer), type);

			} else if (t == NUMBER) {
				if (type.isObject()) {
					if (f == DOUBLE)
						type = (ClassMeta<T>)CM_Double;
					else
						type = (ClassMeta<T>)CM_Float;
				}
				if (type.isNumber())
					return super.read(partType, schema, in, type);
				return toType(super.read(partType, schema, in, CM_Double), type);

			} else if (t == ARRAY) {

				var cf = schema.getCollectionFormat();
				if (cf == HttpPartCollectionFormat.NO_COLLECTION_FORMAT)
					cf = ctx.getCollectionFormat();

				if (cf == HttpPartCollectionFormat.UONC)
					return super.read(partType, schema, in, type);

				if (type.isObject())
					type = (ClassMeta<T>)CM_JsonList;

				var spt = getClassMeta(schema.getParsedType());
				var eType = type.isObject() ? string() : type.getElementType();
				if (eType == null)
					eType = spt.getElementType();
				if (eType == null)
					eType = string();

				var ss = new String[] {};

				if (cf == MULTI)
					ss = a(in);
				else if (cf == CSV)
					ss = StringUtils.splita(in, ',');
				else if (cf == PIPES)
					ss = StringUtils.splita(in, '|');
				else if (cf == SSV)
					ss = StringUtils.splitQuoted(in);
				else if (cf == TSV)
					ss = StringUtils.splita(in, '\t');
				else if (cf == HttpPartCollectionFormat.UONC)
					return super.read(partType, null, in, type);
				else if (cf == NO_COLLECTION_FORMAT) {
					if (firstNonWhitespaceChar(in) == '@' && lastNonWhitespaceChar(in) == ')')
						return validateParsed(schema, super.read(partType, null, in, type));
					ss = StringUtils.splita(in, ',');
				}

				var items = schema.getItems();
				if (items == null)
					items = HttpPartSchema.DEFAULT;
				var o = Array.newInstance(eType.inner(), ss.length);
				for (var i = 0; i < ss.length; i++)
					Array.set(o, i, read(partType, items, ss[i], eType));
				if (type.hasMutaterFrom(spt) || spt.hasMutaterTo(type))
					return toType(toType(o, spt), type);
				return toType(o, type);

			} else if (t == OBJECT) {

				var cf = schema.getCollectionFormat();
				if (cf == HttpPartCollectionFormat.NO_COLLECTION_FORMAT)
					cf = ctx.getCollectionFormat();

				if (cf == HttpPartCollectionFormat.UONC)
					return super.read(partType, schema, in, type);

				if (type.isObject())
					type = (ClassMeta<T>)CM_JsonMap;

				if (! type.isMapOrBean())
					throw new ParseException("Invalid type %s for part type OBJECT.", type);

				var ss = new String[] {};

				if (cf == MULTI)
					ss = a(in);
				else if (cf == CSV)
					ss = StringUtils.splita(in, ',');
				else if (cf == PIPES)
					ss = StringUtils.splita(in, '|');
				else if (cf == SSV)
					ss = StringUtils.splitQuoted(in);
				else if (cf == TSV)
					ss = StringUtils.splita(in, '\t');
				else if (cf == HttpPartCollectionFormat.UONC)
					return super.read(partType, null, in, type);
				else if (cf == NO_COLLECTION_FORMAT) {
					if (firstNonWhitespaceChar(in) == '@' && lastNonWhitespaceChar(in) == ')')
						return validateParsed(schema, super.read(partType, null, in, type));
					ss = StringUtils.splita(in, ',');
				}

				if (type.isBean()) {
					var m = ctx.getMarshallingContext().newBeanMap(type.inner());
					for (var s : ss) {
						var kv = StringUtils.splita(s, '=', 2);
						if (kv.length != 2)
							throw new ParseException("Invalid input %s for part type OBJECT.", in);
						var key = kv[0];
						var value = kv[1];
						var bpm = m.getPropertyMeta(key);
						if (bpm == null && ! isIgnoreUnknownBeanProperties())
							throw new ParseException("Invalid input %s for part type OBJECT.  Cannot find property %s", in, key);
						m.put(key, read(partType, schema.getProperty(key), value, ((ClassMeta<T>)(bpm == null ? object() : bpm.getBeanInfo()))));
					}
					return checkRequired(m).getBean();
				}

				var eType = type.isObject() ? string() : type.getValueType();
				if (eType == null)
					eType = getClassMeta(schema.getParsedType()).getValueType();
				if (eType == null)
					eType = string();

				try {
					var m = (Map<String,Object>)type.newInstance();
					if (m == null)
						m = JsonMap.create();

					for (var s : ss) {
						var kv = StringUtils.splita(s, '=', 2);
						if (kv.length != 2)
							throw new ParseException("Invalid input %s for part type OBJECT.", in);
						var key = kv[0];
						var value = kv[1];
						m.put(key, read(partType, schema.getProperty(key), value, eType));
					}
					return (T)m;
				} catch (ExecutableException e) {
					throw new ParseException(e);
				}

			} else if (t == FILE) {
				throw new ParseException("File part not supported.");

			} else if (t == NO_TYPE) {
				// This should never be returned by HttpPartSchema.getType(ClassMeta).
				throw new ParseException("Invalid type.");
			}
		}

		return super.read(partType, schema, in, type);
	}

	/**
	 * Applies the item and property schemas to a value parsed through the UON syntax, so that the same per-element
	 * checks run as for the delimiter-separated formats.
	 */
	private <T> T validateParsed(HttpPartSchema schema, T o) throws SchemaValidationException {
		if (o == null)
			return o;
		if (o.getClass().isArray()) {
			var items = schema.getItems();
			if (nn(items))
				for (var i = 0; i < Array.getLength(o); i++)
					validateParsedItem(items, Array.get(o, i));
		} else if (o instanceof Collection<?> c) {
			var items = schema.getItems();
			if (nn(items))
				c.forEach(x -> validateParsedItem(items, x));
		} else if (o instanceof Map<?,?> m) {
			m.forEach((k, v) -> {
				var ps = schema.getProperty(String.valueOf(k));
				if (nn(ps))
					validateParsedItem(ps, v);
			});
		} else {
			var type = getClassMeta(o.getClass());
			if (type.isBean()) {
				var bm = toBeanMap(o);
				bm.forEach((k, v) -> {
					var ps = schema.getProperty(k);
					if (nn(ps))
						validateParsedItem(ps, v);
				});
			}
		}
		return o;
	}

	private void validateParsedItem(HttpPartSchema schema, Object v) throws SchemaValidationException {
		if (v == null || v instanceof CharSequence || v instanceof Number || v instanceof Boolean || v instanceof Character)
			schema.validateInput(v == null ? null : v.toString());
		else
			validateParsed(schema, v);
	}

	private <T> T toType(Object in, ClassMeta<T> type) throws ParseException {
		try {
			return convertToType(in, type);
		} catch (InvalidDataConversionException e) {
			throw new ParseException(e.getMessage());
		}
	}

	@Override /* Overridden from ParserSession */
	protected <T> T doRead(ParserPipe pipe, ClassMeta<T> type) throws IOException, ParseException, ExecutableException {
		return readInner(null, HttpPartSchema.DEFAULT, pipe.asString(), type);
	}
}
