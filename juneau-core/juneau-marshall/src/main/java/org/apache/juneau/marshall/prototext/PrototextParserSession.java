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
package org.apache.juneau.marshall.prototext;

import static org.apache.juneau.commons.utils.CollectionUtils.isEmpty;
import static org.apache.juneau.commons.utils.Shorts.*;
import static org.apache.juneau.commons.utils.StringUtils.isEmpty;

import java.io.*;
import java.math.*;
import java.util.*;
import java.util.Map.*;

import org.apache.juneau.commons.bean.*;
import org.apache.juneau.commons.reflect.*;
import org.apache.juneau.marshall.*;
import org.apache.juneau.marshall.collections.*;
import org.apache.juneau.marshall.parser.*;
import org.apache.juneau.marshall.swap.spi.*;
import org.apache.juneau.marshall.stream.*;
import org.apache.juneau.marshall.utils.*;

/**
 * Session for parsing Protobuf Text Format into POJOs.
 */
@SuppressWarnings({
	"java:S135", // Multiple breaks acceptable in parse loop
	"java:S1192", // Duplicated literals (argument/property names) read more clearly inline than as constants
	"java:S3776", // Cognitive complexity acceptable for readMessage
	"java:S6541", // Brain method acceptable for readMessage
	"rawtypes", // Raw types necessary for generic Map/List handling
	"resource", // Closeable resources are owned by the caller's parser session; Eclipse JDT @Owning warning is by design.
	"unchecked" // Type erasure requires unchecked casts in convertValue
})
public class PrototextParserSession extends ReaderParserSession implements RecordReadable {

	/**
	 * Builder for Prototext parser session.
	 */
	public static class Builder extends ReaderParserSession.Builder<Builder> {

		protected Builder(PrototextParser ctx) {
			super(reqnn("ctx", ctx));
		}

		@Override
		public PrototextParserSession build() {
			return new PrototextParserSession(this);
		}
	}

	/**
	 * Creates a new builder.
	 *
	 * @param ctx The parser context.
	 * 	<br>Cannot be <jk>null</jk>.
	 * @return A new builder.
	 */
	public static Builder create(PrototextParser ctx) {
		return new Builder(reqnn("ctx", ctx));
	}

	protected PrototextParserSession(Builder builder) {
		super(builder);
	}

	@Override /* RecordReadable */
	public RecordReader readRecords(Object input) throws IOException {
		return RecordAdapter.reader(this, input);
	}

	@Override /* RecordReadable */
	public boolean isRecordStreaming() {
		return false;
	}

	@Override
	protected <T> T doRead(ParserPipe pipe, ClassMeta<T> type) throws IOException, ParseException, ExecutableException {
		try (Reader r = pipe.getParserReader()) {
			if (r == null)
				return null;
			var t = new PrototextTokenizer(r);
			Map<String,Object> root = readMessage(t, false);
			if (type.isOptional())
				return (T) Optional.ofNullable(isEmpty(root) ? null : readRoot(root, type.getElementType()));
			return (T) readRoot(root, type);
		}
	}

	private Object readRoot(Map<String,Object> root, ClassMeta<?> type) throws ParseException, ExecutableException {
		if (isEmpty(root))
			return type.canCreateNewBean(getOuter()) ? type.newInstance(getOuter()) : null;
		if (root.size() == 1 && root.containsKey("_value")) {
			var raw = root.get("_value");
			// Top-level only: when the root payload is a String-shaped byte[], consult the configured
			// BinaryFormat's variant BinarySwap before falling through to convertValue's default
			// String → byte[] UTF-8 coercion.  The collection-element route (Prototext's repeated
			// bytes field) is intentionally not touched here.
			if (raw instanceof String raw2 && type.inner() == byte[].class) {
				var swap = type.getSwap(this);
				if (swap != null)
					return unswap(swap, raw2, type);
			}
			return convertValue(raw, type);
		}
		// A root type that is swapped to a bean is read in its swapped form, then unswapped.
		var swap = type.getSwap(this);
		if (nn(swap) && swap.getSwapClassMeta(this).isBean())
			return unswap(swap, convertMapToType(root, swap.getSwapClassMeta(this)), type);
		return convertMapToType(root, type);
	}

	private Map<String,Object> readMessage(PrototextTokenizer t, boolean requireBraces) throws IOException, ParseException {
		enterParseDepth();
		try {
			return readMessageImpl(t, requireBraces);
		} finally {
			exitParseDepth();
		}
	}

	private Map<String,Object> readMessageImpl(PrototextTokenizer t, boolean requireBraces) throws IOException, ParseException {
		PrototextToken.TokenType closeBrace = null;
		if (requireBraces) {
			var tok = t.read();
			if (tok.type() == PrototextToken.TokenType.LBRACE)
				closeBrace = PrototextToken.TokenType.RBRACE;
			else if (tok.type() == PrototextToken.TokenType.LANGLE)
				closeBrace = PrototextToken.TokenType.RANGLE;
			else
				return m();
		}

		var result = new LinkedHashMap<String,Object>();

		while (true) {
			t.skipWhitespaceAndComments();
			var t2 = t.peek();
			if (t2.type() == PrototextToken.TokenType.EOF)
				break;
			if (closeBrace != null && t2.type() == closeBrace) {
				t.read();
				break;
			}

			var fieldName = readFieldName(t);
			if (isEmpty(fieldName))
				break;

			t.skipWhitespaceAndComments();
			t2 = t.peek();

			Object value;
			if (t2.type() == PrototextToken.TokenType.COLON) {
				t.read();
				t.skipWhitespaceAndComments();
				t2 = t.peek();
				if (t2.type() == PrototextToken.TokenType.LBRACKET) {
					value = readList(t);
				} else if (t2.type() == PrototextToken.TokenType.LBRACE || t2.type() == PrototextToken.TokenType.LANGLE) {
					value = readMessage(t, true);
				} else {
					value = readScalarValue(t);
				}
			} else if (t2.type() == PrototextToken.TokenType.LBRACE || t2.type() == PrototextToken.TokenType.LANGLE) {
				value = readMessage(t, true);
			} else {
				throw t.parseException("Expected ':' or '{' after field name");
			}

			if (result.containsKey(fieldName)) {
				var existing = result.get(fieldName);
				if (!(existing instanceof List)) {
					var list = l();
					list.add(existing);
					result.put(fieldName, list);
					existing = list;
				}
				((List) existing).add(value);
			} else {
				result.put(fieldName, value);
			}

			t.skipWhitespaceAndComments();
			t2 = t.peek();
			if (t2.type() == PrototextToken.TokenType.SEMICOLON || t2.type() == PrototextToken.TokenType.COMMA)
				t.read();
		}
		return result;
	}

	private static String readFieldName(PrototextTokenizer t) throws IOException, ParseException {
		var tok = t.peek();
		if (tok.type() == PrototextToken.TokenType.IDENT)
			return t.read().stringValue();
		if (tok.type() == PrototextToken.TokenType.STRING)
			return t.read().stringValue();
		// Bare integer / hex / octal field tags (e.g. {@code 0: "first"}).  Required to parse back
		// what the serialize side emits: numeric Map<K,V> keys as bare integer tags rather than
		// quoted strings.  The string-form of the numeric value is the
		// field-name; downstream key-type coercion in convertMapToType / convertValue handles the
		// conversion back to the bean property's declared key type.
		if (tok.type() == PrototextToken.TokenType.DEC_INT
			|| tok.type() == PrototextToken.TokenType.HEX_INT
			|| tok.type() == PrototextToken.TokenType.OCT_INT)
			return t.read().numberValue().toString();
		return null;
	}

	private List<Object> readList(PrototextTokenizer t) throws IOException, ParseException {
		enterParseDepth();
		try {
			return readListImpl(t);
		} finally {
			exitParseDepth();
		}
	}

	private List<Object> readListImpl(PrototextTokenizer t) throws IOException, ParseException {
		var tok = t.read();
		if (tok.type() != PrototextToken.TokenType.LBRACKET)
			throw t.parseException("Expected '['");
		var list = l();
		t.skipWhitespaceAndComments();
		tok = t.peek();
		if (tok.type() == PrototextToken.TokenType.RBRACKET) {
			t.read();
			return list;
		}
		while (true) {
			list.add(readScalarOrMessageInList(t));
			t.skipWhitespaceAndComments();
			tok = t.peek();
			if (tok.type() == PrototextToken.TokenType.RBRACKET) {
				t.read();
				break;
			}
			if (tok.type() == PrototextToken.TokenType.COMMA) {
				t.read();
				t.skipWhitespaceAndComments();
			} else {
				throw t.parseException("Expected ',' or ']'");
			}
		}
		return list;
	}

	private Object readScalarOrMessageInList(PrototextTokenizer t) throws IOException, ParseException {
		var tok = t.peek();
		if (tok.type() == PrototextToken.TokenType.LBRACE || tok.type() == PrototextToken.TokenType.LANGLE)
			return readMessage(t, true);
		return readScalarValue(t);
	}

	private static Object readScalarValue(PrototextTokenizer t) throws IOException, ParseException {
		var tok = t.read();
		if (tok.type() == PrototextToken.TokenType.STRING) {
			var sb = new StringBuilder(tok.stringValue());
			while (true) {
				t.skipWhitespaceAndComments();
				var next = t.peek();
				if (next.type() != PrototextToken.TokenType.STRING)
					break;
				// A quoted string followed by ':' or a message opener is the next field name, not a continuation.
				t.skipWhitespaceAndComments();
				var after = t.peekChar();
				if (after == ':' || after == '{' || after == '<')
					break;
				t.read();
				sb.append(next.stringValue());
			}
			return sb.toString();
		}
		return switch (tok.type()) {
			case DEC_INT, OCT_INT, HEX_INT -> tok.numberValue();
			case FLOAT -> tok.numberValue() instanceof PrototextDecimalLiteral ? tok.numberValue() : (Object)tok.numberValue().doubleValue();
			case IDENT -> {
				var s = tok.stringValue();
				if (s == null) yield null;
				var lower = s.toLowerCase(Locale.ROOT);
				if (eqa(lower, "true", "t", "1"))
					yield Boolean.TRUE;
				if (eqa(lower, "false", "f", "0"))
					yield Boolean.FALSE;
				if (eqa(lower, "inf", "infinity"))
					yield Double.POSITIVE_INFINITY;
				if (eq(lower, "-inf"))
					yield Double.NEGATIVE_INFINITY;
				if (eq(lower, "nan"))
					yield Double.NaN;
				yield s;
			}
			default -> throw t.parseException("Expected scalar value, got " + tok.type());
		};
	}

	private <T> T convertMapToType(Map<String,Object> map, ClassMeta<T> type) throws ParseException, ExecutableException {
		if (type.isMap()) {
			var inner = type.inner();
			if (JsonMap.class.isAssignableFrom(inner)) {
				if (map instanceof JsonMap map2)
					return (T) PrototextDecimalLiteral.unwrap(map2);
				return (T) toJsonMap(map);
			}
			// Coerce keys when the declared key type isn't String/Object.
			var keyType = type.getKeyType();
			var typed = convertMapValues(map, type);
			if (keyType != null && !keyType.isObject() && !keyType.isString())
				return convertToMemberType(null, typed, type);
			return (T) typed;
		}
		// A type property in the root message selects the concrete bean class (e.g. an interface or base class target).
		if (map.get(getBeanTypePropertyName(type)) instanceof String typeName) {
			var resolved = getClassMeta(typeName, null, type);
			if (nn(resolved) && ! eq(resolved, type) && type.inner().isAssignableFrom(resolved.inner()))
				type = (ClassMeta<T>) resolved;
		}
		var builder = (BuilderSwap<T,Object>) type.getBuilderSwap(this);
		if (nn(builder))
			return builder.build(this, convertMapToType(map, (ClassMeta<Object>) builder.getBuilderClassMeta(this)), type);
		var bm = toBeanMap(type.newInstance(getOuter()));
		populateBeanMap(bm, map);
		return checkRequired(bm).getBean();
	}

	/**
	 * Converts the values of a parsed message to the declared value type of the target map (for example the beans of a
	 * <c>Map&lt;String,Bean&gt;</c>).
	 *
	 * @param map The parsed message.
	 * @param type The target map type.
	 * @return The same map when the value type is not declared, otherwise a new map with converted values.
	 */
	private Map<String,Object> convertMapValues(Map<String,Object> map, ClassMeta<?> type) throws ParseException, ExecutableException {
		var valueType = type.getValueType();
		if (valueType == null || valueType.isObject())
			return (Map<String,Object>)PrototextDecimalLiteral.unwrap(map);
		var result = new LinkedHashMap<String,Object>();
		for (var e : map.entrySet())
			result.put(e.getKey(), convertValue(e.getValue(), valueType));
		return result;
	}

	private JsonMap toJsonMap(Map<?,?> map) throws ParseException, ExecutableException {
		var jm = new JsonMap();
		for (Entry<?,?> e : map.entrySet()) {
			var k = e.getKey();
			var v = e.getValue();
			Object converted = v instanceof Map v2 ? toJsonMap(v2) : convertValue(v, object());
			jm.put(k == null ? "null" : k.toString(), converted);
		}
		return jm;
	}

	private void populateBeanMap(BeanMap<?> bm, Map<String,Object> map) throws ParseException, ExecutableException {
		var typePropName = getBeanTypePropertyName((ClassMeta<?>) bm.getBeanInfo());
		for (Entry<String,Object> e : map.entrySet()) {
			var key = e.getKey();
			var val = e.getValue();
			var pMeta = bm.getPropertyMeta(key);
			if (eq(key, typePropName) && (pMeta == null || pMeta.isDyna()))
				continue;
			if (pMeta == null && isIgnoreUnknownBeanProperties())
				continue;
			if (pMeta == null)
				throw new ParseException(this, "Unknown property '%s'", key);
			var targetType = (ClassMeta<?>) pMeta.getBeanInfo();
			var converted = convertValue(val, targetType);
			bm.put(key, converted);
		}
	}

	private BigDecimal toBigDecimal(PrototextDecimalLiteral literal) throws ParseException {
		try {
			return literal.toBigDecimal();
		} catch (NumberFormatException e) {
			throw new ParseException(this, e.getMessage());
		}
	}

	private Object convertValue(Object val, ClassMeta<?> targetType) throws ParseException, ExecutableException {
		if (val == null)
			return null;
		if (val instanceof PrototextDecimalLiteral val2)
			val = targetType.inner() == BigDecimal.class ? toBigDecimal(val2) : val2.exact();
		else if (targetType.isObject())
			val = PrototextDecimalLiteral.unwrap(val);
		// A repeated field with a single occurrence parses as a bare value rather than a one-element list,
		// and a nested list is wrapped in a "_value" message (see PrototextSerializerSession); normalize both
		// before dispatching on the declared collection/array type.
		if (targetType.isCollectionOrArray() && targetType.inner() != byte[].class) {
			if (val instanceof Map val2 && val2.size() == 1 && val2.containsKey("_value"))
				val = val2.get("_value");
			if (!(val instanceof List))
				val = l(val);
		}
		if (val instanceof Map val2) {
			if (JsonMap.class.isAssignableFrom(targetType.inner()))
				return toJsonMap(val2);
			// A type with a swap to a bean or map is read as the swap's surrogate class and then unswapped.  This
			// mirrors the serializer, which only swaps bean/map surrogates; any other surrogate (e.g. String) is not
			// applied to a message, so the wire map still holds the original bean's fields.
			var swap = targetType.getSwap(this);
			if (nn(swap)) {
				var swapType = swap.getSwapClassMeta(this);
				if (swapType.isBean() || swapType.isMap())
					return unswap(swap, convertValue(val2, swapType), targetType);
			}
			var builder = (BuilderSwap<Object,Object>) targetType.getBuilderSwap(this);
			if (nn(builder))
				return builder.build(this, convertValue(val2, builder.getBuilderClassMeta(this)), targetType);
			if (targetType.isBean()) {
				var typeName = (String) val2.get(getBeanTypePropertyName(targetType));
				var beanType = targetType;
				if (!isEmpty(typeName)) {
					var resolved = getClassMeta(typeName, null, targetType);
					if (resolved != null && targetType.inner().isAssignableFrom(resolved.inner()))
						beanType = resolved;
				}
				var child = toBeanMap(beanType.newInstance(getOuter()));
				populateBeanMap(child, val2);
				return checkRequired(child).getBean();
			}
			if (targetType.isMap()) {
				// When the bean property's declared key type is non-String (e.g. Map<TestEnum,String>),
				// route through the converter's Map→Map path so keys are coerced to the declared type.
				// toJsonMap unconditionally toString-keys the entries which loses the enum/typed key.
				var keyType = targetType.getKeyType();
				var valueType = targetType.getValueType();
				if (valueType != null && !valueType.isObject()) {
					var typed = convertMapValues(val2, targetType);
					if (keyType != null && !keyType.isObject() && !keyType.isString())
						return convertToMemberType(null, typed, targetType);
					return typed;
				}
				if (keyType != null && !keyType.isObject() && !keyType.isString())
					return convertToMemberType(null, val2, targetType);
				return toJsonMap(val2);
			}
		}
		if (val instanceof List val2 && targetType.isCollectionOrArray()) {
			var elType = targetType.getElementType();
			var result = l();
			for (Object item : val2)
				result.add(convertValue(item, elType));
			return targetType.isArray() ? toArray(targetType, result) : result;
		}
		if (val instanceof Number val2) {
			if (targetType.isNumber())
				return convertToMemberType(null, val2, targetType);
			if (targetType.isDateOrCalendarOrTemporal())
				return Iso8601Utils.fromEpochMillis(val2.longValue(), targetType, getTimeZone());
		}
		if (val instanceof CharSequence val2) {
			if (targetType.isDate())
				return readDate(val2.toString(), targetType);
			if (targetType.isCalendar())
				return readCalendar(val2.toString(), targetType);
			if (targetType.isTemporal())
				return readTemporal(val2.toString(), targetType);
			if (targetType.isDuration())
				return readDuration(val2.toString());
			if (targetType.isPeriod())
				return readPeriod(val2.toString());
		}
		// String → byte[] dispatch at the collection-element / map-value / top-level call site.
		// Mirrors the top-level handling in doRead, but covers the collection-element path that
		// doRead intentionally leaves untouched.  Two routes:
		//   (1) non-NOT_SET: consult the variant BinarySwap installed on byte[].class via
		//       targetType.getSwap(this); the wire is a hex / base64 string emitted by the
		//       swap's swap() on the serializer side.
		//   (2) NOT_SET: BinarySwap.match returns 0 so no swap fires.  The Prototext serializer's
		//       bytesValue path emits each byte as a hex-escaped char ("\xFF" etc.); the proto
		//       tokenizer decodes those escapes back into a Java String where each char's code
		//       point equals the byte's unsigned value.  Reconstruct byte[] by iterating chars.
		if (val instanceof String val2 && targetType.inner() == byte[].class) {
			var swap = targetType.getSwap(this);
			if (swap != null)
				return unswap(swap, val2, targetType);
			var bytes = new byte[val2.length()];
			for (var i = 0; i < val2.length(); i++)
				bytes[i] = (byte) val2.charAt(i);
			return bytes;
		}
		return convertToMemberType(null, val, targetType);
	}
}
