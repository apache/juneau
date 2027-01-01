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
package org.apache.juneau.marshall.toml;

import static org.apache.juneau.commons.utils.CollectionUtils.isEmpty;
import static org.apache.juneau.commons.utils.Shorts.*;
import static org.apache.juneau.commons.utils.StringUtils.isEmpty;

import java.io.*;
import java.math.*;
import java.time.temporal.*;
import java.util.*;
import java.util.Map.*;
import java.util.regex.*;

import org.apache.juneau.commons.bean.*;
import org.apache.juneau.commons.reflect.*;
import org.apache.juneau.marshall.*;
import org.apache.juneau.marshall.collections.*;
import org.apache.juneau.marshall.parser.*;
import org.apache.juneau.marshall.stream.*;
import org.apache.juneau.marshall.swap.spi.*;

/**
 * Session for parsing TOML into POJOs.
 */
/*
 * Suppression rationale:
 * - rawtypes, unchecked: TOML maps use Map<String,Object> with dynamic values requiring casts.
 * - java:S3776: Cognitive complexity; parser logic is inherently branched for TOML syntax.
 * - java:S6541: Brain method; parser orchestration spans many concerns.
 * - java:S135: Multiple break/continue per loop needed for TOML state-machine parsing.
 * - java:S1192: Duplicated literals (argument/property names) read more clearly inline than as constants.
 */
@SuppressWarnings({
	"java:S135", // Multiple breaks acceptable in parse loop
	"java:S1192", // Duplicated literals (argument/property names) read more clearly inline than as constants
	"java:S1612", // Class.isAssignableFrom necessary when checking target type (Class<?>), not object instance
	"java:S3776", // Cognitive complexity acceptable for readMessage
	"java:S6541", // Brain method acceptable for readMessage
	"rawtypes", // Raw types necessary for generic Map/List handling
	"resource", // Closeable resources are owned by the caller's parser session; Eclipse JDT @Owning warning is by design.
	"unchecked" // Type erasure requires unchecked casts in convertValue
})
public class TomlParserSession extends ReaderParserSession implements RecordReadable {

	private static final String MSG_INVALID_NUMBER = "Invalid number: ";

	/**
	 * Builder for TOML parser session.
	 */
	public static class Builder extends ReaderParserSession.Builder<Builder> {

		private final TomlParser ctx;

		protected Builder(TomlParser ctx) {
			super(reqnn("ctx", ctx));
			this.ctx = ctx;
		}

		@Override
		public TomlParserSession build() {
			return new TomlParserSession(this);
		}
	}

	/**
	 * Creates a session builder.
	 *
	 * @param ctx The parser context.
	 * 	<br>Cannot be <jk>null</jk>.
	 * @return The builder.
	 */
	public static Builder create(TomlParser ctx) {
		return new Builder(reqnn("ctx", ctx));
	}

	private final TomlParser ctx;

	protected TomlParserSession(Builder builder) {
		super(builder);
		ctx = builder.ctx;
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
			Map<String,Object> root = readTomlDocument(new TomlTokenizer(r));
			if (isEmpty(root))
				return type.canCreateNewBean(getOuter()) ? type.newInstance(getOuter()) : null;
			// Root _value wrapper: document has exactly one key _value
			if (root.size() == 1 && root.containsKey("_value")) {
				Object inner = root.get("_value");
				return (T) convertValue(inner, type);
			}
			return convertMapToType(root, type);
		}
	}

	private Map<String,Object> readTomlDocument(TomlTokenizer t) throws IOException, ParseException {
		Map<String,Object> root = m();
		Map<String,Object> currentTable = root;

		while (!t.isEof()) {
			t.skipWhitespaceAndComments();
			if (t.isEof())
				break;

			int c = t.peek();
			if (c == '[') {
				t.read();
				if (t.peek() == '[') {
					t.read();
					List<String> path = readTablePath(t);
					Object existing = getOrCreateAt(root, path);
					if (!(existing instanceof List)) {
						if (existing != null)
							throw t.parseException("Key " + String.join(".", path) + " redefined");
						setAt(root, path, l());
						existing = getOrCreateAt(root, path);
					}
					Map<String,Object> newTable = m();
					((List)existing).add(newTable);
					currentTable = newTable;
				} else {
					List<String> path = readTablePath(t);
					currentTable = getOrCreateTableAt(root, path);
				}
			} else if (c == '=' || Character.isLetterOrDigit(c) || c == '"' || c == '\'' || c == '_' || c == '-') {
				List<String> keyPath = readKey(t);
				if (keyPath.isEmpty())
					throw t.parseException("Expected key");
				t.skipWhitespace();
				if (t.read() != '=')
					throw t.parseException("Expected '='");
				t.skipWhitespace();
				Object value = readValue(t);
				setValueAt(currentTable, keyPath, value);
			} else {
				break;
			}
		}
		return root;
	}

	private static List<String> readTablePath(TomlTokenizer t) throws IOException, ParseException {
		t.skipWhitespace();
		var parts = new ArrayList<String>();
		while (true) {
			String key = t.readBareKey();
			if (key == null)
				break;
			parts.add(key);
			if (parts.size() > DEFAULT_MAX_PARSE_DEPTH)
				throw t.parseException("Maximum key depth exceeded (" + DEFAULT_MAX_PARSE_DEPTH + ")");
			t.skipWhitespace();
			if (t.peek() != '.')
				break;
			t.read();
			t.skipWhitespace();
		}
		if (t.peek() == ']')
			t.read();
		if (t.peek() == ']')
			t.read();
		if (parts.isEmpty())
			parts.add("");
		return parts;
	}

	private static List<String> readKey(TomlTokenizer t) throws IOException, ParseException {
		var parts = new ArrayList<String>();
		while (true) {
			String key = t.readBareKey();
			if (key == null)
				break;
			parts.add(key);
			if (parts.size() > DEFAULT_MAX_PARSE_DEPTH)
				throw t.parseException("Maximum key depth exceeded (" + DEFAULT_MAX_PARSE_DEPTH + ")");
			t.skipWhitespace();
			if (t.peek() != '.')
				break;
			t.read();
			t.skipWhitespace();
		}
		return parts;
	}

	private Object readValue(TomlTokenizer t) throws IOException, ParseException {
		enterParseDepth();
		try {
			return readValueImpl(t);
		} finally {
			exitParseDepth();
		}
	}

	private Object readValueImpl(TomlTokenizer t) throws IOException, ParseException {
		int c = t.peek();
		if (c == '"') {
			if (isTripleQuote(t, '"'))
				return t.readMultiLineBasicString();
			return t.readBasicString();
		}
		if (c == '\'') {
			if (isTripleQuote(t, '\''))
				return t.readMultiLineLiteralString();
			return t.readLiteralString();
		}
		if (c == 't' || c == 'f')
			return t.readBoolean();
		if (c == '[') {
			t.read();
			t.skipWhitespaceAndComments();
			var list = l();
			while (t.peek() != ']') {
				list.add(readValue(t));
				t.skipWhitespaceAndComments();
				if (t.peek() == ',') {
					t.read();
					t.skipWhitespaceAndComments();
				}
			}
			t.read();
			return list;
		}
		if (c == '{') {
			t.read();
			t.skipWhitespace();
			var map = new LinkedHashMap<String,Object>();
			while (t.peek() != '}') {
				t.skipWhitespace();
				List<String> k = readKey(t);
				if (k.isEmpty())
					throw t.parseException("Expected key in inline table");
				t.skipWhitespace();
				if (t.read() != '=')
					throw t.parseException("Expected '='");
				t.skipWhitespace();
				Object v = readValue(t);
				setValueAt(map, k, v);
				t.skipWhitespace();
				if (t.peek() == ',') {
					t.read();
					t.skipWhitespace();
				}
			}
			t.read();
			return map;
		}
		if (Character.isDigit(c) || c == '+' || c == '-') {
			String s = readUntilValueEnd(t);
			if (isEmpty(s))
				throw t.parseException("Expected value");
			Number special = readSpecialFloat(s);
			if (special != null)
				return special;
			Number radix = readRadixInteger(s, t);
			if (radix != null)
				return radix;
			// TOML permits a space in place of 'T' between the date and time portions of an
			// offset/local date-time (e.g. "2024-01-15 10:30:00"). readUntilValueEnd() above hard-stops
			// at the first space -- a legitimate terminator for every other TOML value shape -- so
			// without this, the time portion is silently truncated and the bare date string is returned
			// instead. If what's been read so far is exactly a bare date and it's immediately followed by
			// " <digit>", that space belongs to *this* value: consume it and keep reading the time part.
			if (s.length() == 10 && s.charAt(4) == '-' && s.charAt(7) == '-' && t.peek() == ' ') {
				t.read();
				if (Character.isDigit(t.peek())) {
					s = s + " " + readUntilValueEnd(t);
				} else {
					t.unread(' ');
				}
			}
			String noUnderscore = s.replace("_", "");
			if (s.length() >= 10 && s.charAt(4) == '-' && (s.contains("T") || s.contains(":") || s.contains(" ")))
				return TomlTokenizer.parseDateTimeString(s);
			// Date-like patterns kept as string for convertValue to parse as LocalDate, YearMonth, Year
			if (isDateLikeString(noUnderscore))
				return s;
			if (s.contains(".") || s.toLowerCase(Locale.ROOT).contains("e"))
				return parseFloatLiteral(noUnderscore, t);
			try {
				return Long.parseLong(noUnderscore);
			} catch (@SuppressWarnings("unused") NumberFormatException e) {
				// Integer literal beyond the 64-bit range: keep every digit.
				if (BIG_INTEGER.matcher(noUnderscore).matches())
					return new BigInteger(noUnderscore);
				// May be date/time string that slipped through (e.g. LocalDate, LocalTime)
				if (s.contains("-") || s.contains(":"))
					return s;
				throw t.parseException(MSG_INVALID_NUMBER + s);
			}
		}
		if (c == 'i' || c == 'n') {
			String s = readUntilValueEnd(t);
			Number special = readSpecialFloat(s);
			if (special != null)
				return special;
			throw t.parseException("Expected inf or nan");
		}
		throw t.parseException("Unexpected character: " + (char)c);
	}

	private static boolean isTripleQuote(TomlTokenizer t, char q) throws IOException {
		if (t.peek() != q) return false;
		int c1 = t.read();
		int c2 = t.read();
		int c3 = t.peek();
		if (c2 == q && c3 == q) {
			t.read();
			return true;
		}
		if (c2 >= 0)
			t.unread(c2);
		t.unread(c1);
		return false;
	}

	private static boolean isDateLikeString(String s) {
		if (s == null || s.length() < 7)
			return false;
		// yyyy-MM-dd (LocalDate) | yyyy-MM (YearMonth) - exclude plain 4-digit (e.g. port numbers)
		return (s.length() == 10 && s.charAt(4) == '-' && s.charAt(7) == '-')
			|| (s.length() == 7 && s.charAt(4) == '-');
	}

	private static String readUntilValueEnd(TomlTokenizer t) throws IOException {
		var sb = new StringBuilder();
		int c;
		while ((c = t.peek()) >= 0 && c != ' ' && c != '\t' && c != '\n' && c != '\r' && c != '#' && c != ',' && c != ']' && c != '}') {
			sb.append((char) t.read());
		}
		return sb.isEmpty() ? null : sb.toString().trim();
	}

	private static final Pattern BIG_INTEGER = Pattern.compile("[+-]?\\d+");

	private static Number parseFloatLiteral(String s, TomlTokenizer t) throws ParseException {
		try {
			return new TomlDecimalLiteral(s);
		} catch (@SuppressWarnings("unused") NumberFormatException e) {
			throw t.parseException(MSG_INVALID_NUMBER + s);
		}
	}

	private static Number readSpecialFloat(String s) {
		if (s == null)
			return null;
		if (eqa(s, "inf", "+inf"))
			return Double.POSITIVE_INFINITY;
		if (eq(s, "-inf"))
			return Double.NEGATIVE_INFINITY;
		if (eqa(s, "nan", "+nan", "-nan"))
			return Double.NaN;
		return null;
	}

	private static Number readRadixInteger(String s, TomlTokenizer t) throws ParseException {
		if (s == null || s.length() < 3 || s.charAt(0) != '0')
			return null;
		char p = s.charAt(1);
		int radix;
		if (p == 'x' || p == 'X')
			radix = 16;
		else if (p == 'o' || p == 'O')
			radix = 8;
		else if (p == 'b' || p == 'B')
			radix = 2;
		else
			return null;
		String digits = s.substring(2).replace("_", "");
		if (digits.isEmpty())
			throw t.parseException(MSG_INVALID_NUMBER + s);
		try {
			return Long.parseUnsignedLong(digits, radix);
		} catch (@SuppressWarnings("unused") NumberFormatException e) {
			throw t.parseException(MSG_INVALID_NUMBER + s);
		}
	}

	// Steps into a child table.  Per TOML, a header path that traverses an array of tables refers to its most recent element.
	private static Object stepInto(Object current, String key) {
		if (current instanceof List l && !l.isEmpty())
			current = l.get(l.size() - 1);
		return ((Map)current).computeIfAbsent(key, k -> new LinkedHashMap<String,Object>());
	}

	private static Map<String,Object> lastTable(Object current) {
		if (current instanceof List l && !l.isEmpty())
			current = l.get(l.size() - 1);
		return (Map<String,Object>)current;
	}

	private static Object getOrCreateAt(Map<String,Object> root, List<String> parts) {
		Object current = root;
		for (int i = 0; i < parts.size() - 1; i++)
			current = stepInto(current, parts.get(i));
		return lastTable(current).get(parts.get(parts.size() - 1));
	}

	private static Map<String,Object> getOrCreateTableAt(Map<String,Object> root, List<String> parts) {
		Object current = root;
		for (String part : parts)
			current = stepInto(current, part);
		return lastTable(current);
	}

	private static void setAt(Map<String,Object> root, List<String> parts, Object value) {
		Object current = root;
		for (int i = 0; i < parts.size() - 1; i++)
			current = stepInto(current, parts.get(i));
		lastTable(current).put(parts.get(parts.size() - 1), value);
	}

	private static void setValueAt(Map<String,Object> root, List<String> keyPath, Object value) {
		if (keyPath.size() == 1) {
			root.put(keyPath.get(0), value);
			return;
		}
		Object current = root;
		for (int i = 0; i < keyPath.size() - 1; i++) {
			current = ((Map)current).computeIfAbsent(keyPath.get(i), k -> new LinkedHashMap<String,Object>());
		}
		((Map)current).put(keyPath.get(keyPath.size() - 1), value);
	}

	private <T> T convertMapToType(Map<String,Object> map, ClassMeta<T> type) throws ParseException, ExecutableException {
		return convertMapToType(map, type, null);
	}

	private <T> T convertMapToType(Map<String,Object> map, ClassMeta<T> type, BeanPropertyMeta pMeta) throws ParseException, ExecutableException {
		if (type.isMap()) {
			var keyType = type.getKeyType();
			var valueType = type.getValueType();
			Map m = type.canCreateNewInstance(getOuter()) ? (Map) type.newInstance(getOuter()) : newGenericMap(type);
			for (var e : map.entrySet()) {
				String keyStr = eq(e.getKey(), "null") ? null : e.getKey();
				Object key = convertAttrToType(m, keyStr, keyType);
				Object val = convertValue(e.getValue(), valueType, pMeta);
				m.put(key, val);
			}
			return (T) m;
		}
		// A type property in the root table selects the concrete bean class (e.g. an interface or base class target).
		if (map.get(getBeanTypePropertyName(type)) instanceof String typeName) {
			var resolved = getClassMeta(typeName, pMeta, type);
			if (nn(resolved) && ! eq(resolved, type) && type.inner().isAssignableFrom(resolved.inner()))
				type = (ClassMeta<T>) resolved;
		}
		var builder = (BuilderSwap<T,Object>) type.getBuilderSwap(this);
		if (nn(builder))
			return builder.build(this, convertMapToType(map, (ClassMeta<Object>) builder.getBuilderClassMeta(this)), type);
		BeanMap<?> bm = toBeanMap(type.newInstance(getOuter()));
		populateBeanMap(bm, map);
		return (T) checkRequired(bm).getBean();
	}

	private JsonMap toJsonMap(Map<?,?> map) throws ParseException, ExecutableException {
		enterParseDepth();
		try {
			var jm = new JsonMap();
			for (Entry<?,?> e : map.entrySet()) {
				Object k = e.getKey();
				Object v = e.getValue();
				Object converted = v instanceof Map v2 ? toJsonMap(v2) : convertValue(v, object());
				jm.put(k == null ? "null" : k.toString(), converted);
			}
			return jm;
		} finally {
			exitParseDepth();
		}
	}

	private void populateBeanMap(BeanMap<?> bm, Map<String,Object> map) throws ParseException, ExecutableException {
		for (Entry<String,Object> e : map.entrySet()) {
			String key = e.getKey();
			Object val = e.getValue();
			BeanPropertyMeta pMeta = bm.getPropertyMeta(key);
			// The bean type property is metadata, not a bean property.
			if ((pMeta == null || pMeta.isDyna()) && eq(key, getBeanTypePropertyName((ClassMeta<?>) bm.getBeanInfo())))
				continue;
			if (pMeta == null && isIgnoreUnknownBeanProperties())
				continue;
			if (pMeta == null)
				throw new ParseException(this, "Unknown property '%s'", key);
			ClassMeta<?> targetType = (ClassMeta<?>) pMeta.getBeanInfo();
			Object converted = convertValue(val, targetType, pMeta);
			bm.put(key, converted);
		}
	}

	private BigDecimal toBigDecimal(TomlDecimalLiteral literal) throws ParseException {
		try {
			return literal.toBigDecimal();
		} catch (NumberFormatException e) {
			throw new ParseException(this, e.getMessage());
		}
	}

	private Object convertLiteral(TomlDecimalLiteral literal, ClassMeta<?> targetType) throws ParseException {
		var c = targetType.inner();
		if (c == BigDecimal.class)
			return toBigDecimal(literal);
		return c == Number.class || targetType.isObject() ? literal.untyped() : literal.exact();
	}

	// True for a map or collection/array target whose values are untyped, so nested literals must be unwrapped.
	private static boolean isObjectValued(ClassMeta<?> targetType) {
		if (targetType.isMap()) {
			var vt = targetType.getValueType();
			return vt != null && vt.isObject();
		}
		if (targetType.isCollectionOrArray()) {
			var et = targetType.getElementType();
			return et != null && et.isObject();
		}
		return false;
	}

	private Object convertValue(Object val, ClassMeta<?> targetType) throws ParseException, ExecutableException {
		return convertValue(val, targetType, null);
	}

	private Object convertValue(Object val, ClassMeta<?> targetType, BeanPropertyMeta pMeta) throws ParseException, ExecutableException {
		enterParseDepth();
		try {
			return convertValueImpl(val, targetType, pMeta);
		} finally {
			exitParseDepth();
		}
	}

	@SuppressWarnings({
		"java:S9391" // Hot path; avoids stream allocation (and loop body throws checked exceptions).
	})
	private Object convertValueImpl(Object val, ClassMeta<?> targetType, BeanPropertyMeta pMeta) throws ParseException, ExecutableException {
		if (val == null)
			return null;
		if (val instanceof TomlDecimalLiteral val2)
			val = convertLiteral(val2, targetType);
		else if (targetType.isObject() || isObjectValued(targetType))
			val = TomlDecimalLiteral.unwrap(val);
		String nv = ctx != null ? ctx.getNullValue() : null;
		if (val instanceof String val2 && nv != null && eq(val2, nv))
			return null;
		if (val instanceof Map val2) {
			var swap = targetType.getSwap(this);
			if (nn(swap)) {
				var swapped = convertValue(val2, swap.getSwapClassMeta(this));
				return unswap(swap, swapped, targetType);
			}
		}
		if (val instanceof Map val2) {
			var typeKey = getBeanTypePropertyName(targetType);
			if (val2.get(typeKey) instanceof String typeName) {
				var resolved = getClassMeta(typeName, pMeta, targetType);
				if (nn(resolved) && !eq(resolved, targetType) && targetType.inner().isAssignableFrom(resolved.inner())) {
					var typed = new LinkedHashMap<String,Object>(val2);
					typed.remove(typeKey);
					return convertValue(typed, resolved, pMeta);
				}
			}
			if (JsonMap.class.isAssignableFrom(targetType.inner()))
				return toJsonMap(val2);
			// A map with a declared value type is rebuilt entry by entry so that nested arrays and typed beans are restored.
			if (targetType.isMap() && nn(targetType.getValueType()) && ! targetType.getValueType().isObject())
				return convertMapToType((Map<String,Object>) val2, targetType, pMeta);
			var builder = (BuilderSwap<Object,Object>) targetType.getBuilderSwap(this);
			if (nn(builder))
				return builder.build(this, convertValue(val2, builder.getBuilderClassMeta(this)), (ClassMeta<Object>) targetType);
			if (targetType.isBean()) {
				BeanMap<?> child = toBeanMap(targetType.newInstance(getOuter()));
				populateBeanMap(child, val2);
				return checkRequired(child).getBean();
			}
		}
		if (val instanceof List val2 && targetType.isCollectionOrArray()) {
			ClassMeta<?> elType = targetType.getElementType();
			List result = new ArrayList();
			for (Object item : val2) {
				result.add(convertValue(item, elType, pMeta));
			}
			return targetType.isArray() ? toArray(targetType, result) : result;
		}
		// Bare numeric wire literals (e.g. "2024", "8100000000000") arrive here as Number values
		// from the TOML tokenizer.  Route them through the format-aware parsers so the configured
		// MarshallingContext.get<Format>() hint (NANOS, ISO_YEAR, MILLIS, …) reaches the coercion.
		// Without this routing the generic Number → T coercion below would silently drop the hint
		// (e.g. treating Long(2024) as epoch-millis → 1970-01-01T00:00:02.024Z instead of year 2024).
		if (val instanceof Number val2) {
			if (targetType.isNumber())
				return convertToMemberType(null, val2, targetType);
			if (targetType.isDuration())
				return readDuration(val2.toString());
			if (targetType.isPeriod())
				return readPeriod(val2.toString());
			if (targetType.isDate())
				return readDate(val2.toString(), targetType);
			if (targetType.isCalendar())
				return readCalendar(val2.toString(), targetType);
			if (targetType.isTemporal())
				return readTemporal(val2.toString(), targetType);
		}
		if (val instanceof String val2) {
			if (targetType.isDate())
				return readDate(val2, targetType);
			if (targetType.isCalendar())
				return readCalendar(val2, targetType);
			if (targetType.isTemporal())
				return readTemporal(val2, targetType);
			if (targetType.isDuration())
				return readDuration(val2);
			if (targetType.isPeriod())
				return readPeriod(val2);
		}
		// Native TOML datetime literals (Z-zoned / offset / local) are returned by TomlTokenizer as
		// java.time.OffsetDateTime / LocalDateTime / LocalDate / LocalTime objects.  Re-stringify
		// through the temporal's own ISO toString() and route through readTemporal so the
		// configured TemporalFormat hint (e.g. ISO_INSTANT) is honored — otherwise the generic
		// Temporal → T coercion below applies the local zone and we lose the wire's UTC anchor.
		if (val instanceof TemporalAccessor val2 && targetType.isTemporal())
			return readTemporal(val2.toString(), targetType);
		// Route String-shaped byte[] values (collection-element + top-level dispatch sites) through
		// the configured BinaryFormat's variant binarySwap before falling through to the default
		// String → byte[] coercion.  The bean-property path is unaffected because the per-property
		// MPP install hides the type-level default swap behind the per-property swap.
		var binBytes = tryUnswapByteArray(val, targetType);
		if (binBytes != null)
			return binBytes;
		return convertToMemberType(null, val, targetType);
	}

	/**
	 * Routes a {@link String}-shaped {@code byte[]} value through the session-aware
	 * {@link org.apache.juneau.marshall.swaps.BinarySwap} when one is matched.
	 *
	 * <p>Collection-element and top-level dispatch sites don't go through
	 * {@code MarshalledPropertyPostProcessor}'s per-property swap install, so they fall back to the
	 * {@link org.apache.juneau.marshall.swap.spi.DefaultSwaps} registry.  Returns {@code null} when the target isn't
	 * {@code byte[]}, the value isn't a {@link String}, or no swap is matched on the current session
	 * (e.g. {@link BinaryFormat#NOT_SET} is configured).
	 */
	@SuppressWarnings({
		"java:S1168" // Null is a meaningful 'no byte[] unswap applies' signal; callers fall through on null (an empty array would wrongly mean 'unswapped to empty bytes').
	})
	private byte[] tryUnswapByteArray(Object val, ClassMeta<?> targetType) throws ParseException {
		if (!(val instanceof String val2) || targetType == null || targetType.inner() != byte[].class)
			return null;
		var swap = targetType.getSwap(this);
		if (swap == null)
			return null;
		return (byte[]) unswap(swap, val2, targetType);
	}
}
