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
import java.util.function.*;

import org.apache.juneau.commons.httppart.*;
import org.apache.juneau.commons.lang.*;
import org.apache.juneau.commons.utils.*;
import org.apache.juneau.marshall.*;
import org.apache.juneau.marshall.collections.*;
import org.apache.juneau.marshall.httppart.*;
import org.apache.juneau.marshall.serializer.*;
import org.apache.juneau.marshall.uon.*;
import org.apache.juneau.marshall.utils.*;

/**
 * Session object that lives for the duration of a single use of {@link OpenApiSerializer}.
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
	"java:S110", // Inheritance depth acceptable for this class hierarchy
	"java:S3776", // Cognitive complexity acceptable for this specific logic
	"rawtypes", // toList returns a raw List and getClassMetaForObject results are held as raw ClassMeta
	"resource" // Resource management handled externally
})
public class OpenApiSerializerSession extends UonSerializerSession {

	/**
	 * Builder class.
	 */
	public static class Builder extends UonSerializerSession.Builder<Builder> {

		private final OpenApiSerializer ctx;

		/**
		 * Constructor
		 *
		 * @param ctx The context creating this session.
		 */
		protected Builder(OpenApiSerializer ctx) {
			super(ctx);
			this.ctx = ctx;
		}

		@Override
		public OpenApiSerializerSession build() {
			return new OpenApiSerializerSession(this);
		}

	}

	private static class OapiStringBuilder {
		static final AsciiSet EQ = AsciiSet.of("=\\");
		static final AsciiSet PIPE = AsciiSet.of("|\\");
		static final AsciiSet PIPE_OR_EQ = AsciiSet.of("|=\\");
		static final AsciiSet COMMA = AsciiSet.of(",\\");
		static final AsciiSet COMMA_OR_EQ = AsciiSet.of(",=\\");
		static final AsciiSet TAB = AsciiSet.of("\t\\");
		static final AsciiSet TAB_OR_EQ = AsciiSet.of("\t=\\");

		private final StringBuilder sb = new StringBuilder();
		private final HttpPartCollectionFormat cf;
		private boolean first = true;

		OapiStringBuilder(HttpPartCollectionFormat cf) {
			this.cf = cf;
		}

		@Override
		public String toString() {
			return sb.toString();
		}

		private void delim(HttpPartCollectionFormat cf) {
			if (cf == PIPES)
				sb.append('|');
			else if (cf == SSV)
				sb.append(' ');
			else if (cf == TSV)
				sb.append('\t');
			else
				sb.append(',');
		}

		// Elements that contain whitespace, quotes or backslashes are double-quoted (the parser splits space-separated
		// lists with quote handling), so the delimiter inside an element cannot split it.
		private static String quoteSpaceSeparated(String e) {
			var v = ein(e);
			if (v.isEmpty() || v.chars().anyMatch(c -> c == ' ' || c == '\t' || c == '\'' || c == '"'))
				return "\"" + v.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
			return v;
		}

		OapiStringBuilder append(Object o) {
			if (! first)
				delim(cf);
			first = false;
			if (cf == PIPES)
				sb.append(escapeChars(s(o), PIPE));
			else if (cf == SSV)
				sb.append(quoteSpaceSeparated(s(o)));
			else if (cf == TSV)
				sb.append(escapeChars(s(o), TAB));
			else
				sb.append(escapeChars(s(o), COMMA));
			return this;
		}

		OapiStringBuilder append(Object key, Object val) {
			if (! first)
				delim(cf);
			first = false;
			if (cf == PIPES)
				sb.append(escapeChars(s(key), PIPE_OR_EQ)).append('=').append(escapeChars(s(val), PIPE_OR_EQ));
			else if (cf == SSV)
				sb.append(quoteSpaceSeparated(escapeChars(s(key), EQ) + "=" + escapeChars(s(val), EQ)));
			else if (cf == TSV)
				sb.append(escapeChars(s(key), TAB_OR_EQ)).append('=').append(escapeChars(s(val), TAB_OR_EQ));
			else
				sb.append(escapeChars(s(key), COMMA_OR_EQ)).append('=').append(escapeChars(s(val), COMMA_OR_EQ));
			return this;
		}
	}

	// Cache these for faster lookup
	private static final MarshallingContext BC = MarshallingContext.DEFAULT;
	private static final ClassMeta<byte[]> CM_ByteArray = BC.getClassMeta(byte[].class);
	private static final ClassMeta<String[]> CM_StringArray = BC.getClassMeta(String[].class);
	private static final ClassMeta<Calendar> CM_Calendar = BC.getClassMeta(Calendar.class);
	private static final ClassMeta<Long> CM_Long = BC.getClassMeta(Long.class);
	private static final ClassMeta<Integer> CM_Integer = BC.getClassMeta(Integer.class);
	private static final ClassMeta<Double> CM_Double = BC.getClassMeta(Double.class);

	private static final ClassMeta<Float> CM_Float = BC.getClassMeta(Float.class);

	private static final ClassMeta<Boolean> CM_Boolean = BC.getClassMeta(Boolean.class);
	private static final HttpPartSchema DEFAULT_SCHEMA = HttpPartSchema.DEFAULT;

	/**
	 * Creates a new builder for this object.
	 *
	 * @param ctx The context creating this session.
	 * @return A new builder.
	 */
	public static Builder create(OpenApiSerializer ctx) {
		return new Builder(ctx);
	}

	private final OpenApiSerializer ctx;

	/**
	 * Constructor.
	 *
	 * @param builder The builder for this object.
	 */
	protected OpenApiSerializerSession(Builder builder) {
		super(builder);
		ctx = builder.ctx;
	}

	@Override /* Overridden from PartSerializer */
	@SuppressWarnings({
		"java:S6541" // Single-threaded session contexts do not require synchronization
	})
	public String write(HttpPartType partType, HttpPartSchema schema, Object value) throws SerializeException, SchemaValidationException {

		ClassMeta<?> type = getClassMetaForObject(value);
		if (type == null)
			type = object();

		// Swap if necessary
		var swap = type.getSwap(this);
		if (nn(swap) && ! type.isDateOrCalendarOrTemporal()) {
			value = swap(swap, value);
			type = swap.getSwapClassMeta(this);

			// If the getSwapClass() method returns Object, we need to figure out
			// the actual type now.
			if (type.isObject())
				type = getClassMetaForObject(value);
		}

		schema = coalesce(schema, DEFAULT_SCHEMA);

		HttpPartDataType t = schema.getType(type);

		HttpPartFormat f = schema.getFormat(type);
		if (f == HttpPartFormat.NO_FORMAT)
			f = ctx.getFormat();

		HttpPartCollectionFormat cf = schema.getCollectionFormat();
		if (cf == HttpPartCollectionFormat.NO_COLLECTION_FORMAT)
			cf = ctx.getCollectionFormat();

		String out = null;

		schema.validateOutput(value);

		var spt = getClassMeta(schema.getParsedType());
		if (type.hasMutaterTo(spt) || spt.hasMutaterFrom(type)) {
			value = toType(value, spt);
			type = spt;
		}

		if (type.isUri()) {
			value = getUriResolver().resolve(value);
			type = string();
		}

		if (nn(value)) {

			if (t == STRING) {

				if (f == BYTE) {
					out = base64Encode(toType(value, CM_ByteArray));
				} else if (f == BINARY) {
					out = toHex(toType(value, CM_ByteArray));
				} else if (f == BINARY_SPACED) {
					out = toSpacedHex(toType(value, CM_ByteArray));
				} else if (f == DATE) {
					out = Iso8601Utils.formatAsDate(value, type, getTimeZone());
				} else if (f == DATE_TIME) {
					out = Iso8601Utils.formatAsDateTime(value, type, getTimeZone());
				} else if (f == HttpPartFormat.UON) {
					out = super.write(partType, schema, value);
				} else {
					out = toType(value, string());
				}

			} else if (t == BOOLEAN) {

				out = s(toType(value, CM_Boolean));

			} else if (t == INTEGER) {

				if (f == INT64)
					out = s(toType(value, CM_Long));
				else
					out = s(toType(value, CM_Integer));

			} else if (t == NUMBER) {

				if (f == DOUBLE)
					out = s(toType(value, CM_Double));
				else
					out = s(toType(value, CM_Float));

			} else if (t == ARRAY) {

				if (cf == HttpPartCollectionFormat.UONC)
					out = super.write(partType, null, toList(partType, type, value, schema));
				else {

					HttpPartSchema items = schema.getItems();
					ClassMeta<?> vt = getClassMetaForObject(value);
					var sb = new OapiStringBuilder(cf);

					if (type.isArray()) {
						for (var i = 0; i < Array.getLength(value); i++)
							sb.append(write(partType, items, Array.get(value, i)));
					} else if (type.isCollection()) {
						((Collection<?>)value).forEach(x -> sb.append(write(partType, items, x)));
					} else if (type.isStreamable()) {
						forEachStreamableEntry(value, type, x -> sb.append(write(partType, items, x)));
					} else if (vt.hasMutaterTo(String[].class)) {
						String[] ss = toType(value, CM_StringArray);
						for (var element : ss)
							sb.append(write(partType, items, element));
					} else {
						throw new SerializeException("Input is not a valid array type: " + type);
					}

					out = sb.toString();
				}

			} else if (t == OBJECT) {

				if (cf == HttpPartCollectionFormat.UONC) {
					if (schema.hasProperties() && type.isMapOrBean())
						value = toMap(partType, type, value, schema);
					out = super.write(partType, null, value);

				} else if (type.isBean()) {
					var sb = new OapiStringBuilder(cf);
					Predicate<Object> checkNull = x -> isKeepNullProperties() || nn(x);
					HttpPartSchema schema2 = schema;

					toBeanMap(value).forEachValue(checkNull, (pMeta, key, val, thrown) -> {
						if (thrown == null)
							sb.append(key, write(partType, schema2.getProperty(key), val));
					});
					out = sb.toString();

				} else if (type.isMap()) {
					var sb = new OapiStringBuilder(cf);
					HttpPartSchema schema2 = schema;
					((Map<?,?>)value).forEach((k, v) -> sb.append(k, write(partType, schema2.getProperty(s(k)), v)));
					out = sb.toString();

				} else {
					throw new SerializeException("Input is not a valid object type: " + type);
				}

			} else if (t == FILE) {
				throw new SerializeException("File part not supported.");

			} else if (t == NO_TYPE) {
				// This should never be returned by HttpPartSchema.getType(ClassMeta).
				throw new SerializeException("Invalid type.");
			}
		}

		schema.validateInput(out);
		if (out == null)
			out = schema.getDefault();
		if (out == null)
			out = "null";
		return out;
	}

	private List toList(HttpPartType partType, ClassMeta<?> type, Object o, HttpPartSchema s) throws SerializeException, SchemaValidationException {
		if (s == null)
			s = DEFAULT_SCHEMA;
		var l = new JsonList();
		HttpPartSchema items = s.getItems();
		if (type.isArray()) {
			for (var i = 0; i < Array.getLength(o); i++)
				l.add(toObject(partType, Array.get(o, i), items));
		} else if (type.isCollection()) {
			((Collection<?>)o).forEach(x -> l.add(toObject(partType, x, items)));
		} else if (type.isStreamable()) {
			forEachStreamableEntry(o, type, x -> l.add(toObject(partType, x, items)));
		} else {
			l.add(toObject(partType, o, items));
		}
		if (isSortCollections())
			return sort(l);
		return l;
	}

	private Map<String,Object> toMap(HttpPartType partType, ClassMeta<?> type, Object o, HttpPartSchema s) throws SerializeException, SchemaValidationException {
		if (s == null)
			s = DEFAULT_SCHEMA;
		var m = new JsonMap();
		if (type.isBean()) {
			Predicate<Object> checkNull = x -> isKeepNullProperties() || nn(x);
			HttpPartSchema s2 = s;
			toBeanMap(o).forEachValue(checkNull, (pMeta, key, val, thrown) -> {
				if (thrown == null)
					m.put(key, toObject(partType, val, s2.getProperty(key)));
			});
		} else {
			HttpPartSchema s2 = s;
			((Map<?,?>)o).forEach((k, v) -> m.put(s(k), toObject(partType, v, s2.getProperty(s(k)))));
		}
		if (isSortMaps())
			return sort(m);
		return m;
	}

	private Object toObject(HttpPartType partType, Object o, HttpPartSchema s) throws SerializeException, SchemaValidationException {
		if (o == null)
			return null;
		if (s == null)
			s = DEFAULT_SCHEMA;
		ClassMeta cm = getClassMetaForObject(o);
		HttpPartDataType t = s.getType(cm);
		HttpPartFormat f = s.getFormat(cm);
		HttpPartCollectionFormat cf = s.getCollectionFormat();

		if (t == STRING) {
			if (f == BYTE)
				return base64Encode(toType(o, CM_ByteArray));
			if (f == BINARY)
				return toHex(toType(o, CM_ByteArray));
			if (f == BINARY_SPACED)
				return toSpacedHex(toType(o, CM_ByteArray));
			if (f == DATE)
				return toIsoDate(toType(o, CM_Calendar));
			if (f == DATE_TIME)
				return toIsoDateTime(toType(o, CM_Calendar));
			return o;
		} else if (t == ARRAY) {
			List l = toList(partType, getClassMetaForObject(o), o, s);
			if (cf == CSV)
				return StringUtils.joine(l, ',');
			if (cf == PIPES)
				return StringUtils.joine(l, '|');
			if (cf == SSV)
				return StringUtils.join(l, ' ');
			if (cf == TSV)
				return StringUtils.join(l, '\t');
			return l;
		} else if (t == OBJECT) {
			return toMap(partType, getClassMetaForObject(o), o, s);
		}

		return o;
	}

	private <T> T toType(Object in, ClassMeta<T> type) throws SerializeException {
		try {
			return convertToType(in, type);
		} catch (InvalidDataConversionException e) {
			throw new SerializeException(e);
		}
	}

	@Override /* Overridden from Serializer */
	protected void doWrite(SerializerPipe out, Object o) throws IOException, SerializeException {
		try {
			out.getWriter().write(write(HttpPartType.BODY, getSchema(), o));
		} catch (SchemaValidationException e) {
			throw new SerializeException(e);
		}
	}
}
