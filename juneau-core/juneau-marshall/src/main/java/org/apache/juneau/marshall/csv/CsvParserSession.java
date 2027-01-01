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
package org.apache.juneau.marshall.csv;

import static org.apache.juneau.commons.utils.CollectionUtils.*;
import static org.apache.juneau.commons.utils.Shorts.*;
import static org.apache.juneau.commons.utils.StringUtils.*;

import java.io.*;
import java.util.*;

import org.apache.juneau.commons.bean.*;
import org.apache.juneau.marshall.*;
import org.apache.juneau.marshall.collections.*;
import org.apache.juneau.marshall.parser.*;
import org.apache.juneau.marshall.stream.*;
import org.apache.juneau.marshall.swap.spi.*;

/**
 * Session object that lives for the duration of a single use of {@link CsvParser}.
 *
 * <p>
 * Parses CSV (Comma Separated Values) input into Java objects.  The first row of the CSV
 * is treated as a header row providing column names.  Subsequent rows are treated as data rows.
 *
 * <p>
 * The following target type mappings are supported:
 * <ul>
 *   <li>{@code Collection<Bean>} / {@code Bean[]} — Header row provides property names; each data row becomes a bean.
 *   <li>{@code Collection<Map>} / {@code Map[]} — Header row provides map keys; each data row becomes a map.
 *   <li>{@code Collection<SimpleType>} / {@code SimpleType[]} — Single {@code value} column; each row's value is coerced to the element type.
 *   <li>Single {@code Bean} — Header row + one data row → one bean.
 *   <li>Single {@code Map} — Header row + one data row → one map.
 *   <li>{@code Object} — Returns a {@link JsonList} of {@link JsonMap} entries.
 * </ul>
 *
 * <h2 class='section'>Notes:</h2><ul>
 * 	<li class='warn'>This class is not thread safe and is typically discarded after one use.
 * </ul>
 */
@SuppressWarnings({
	"java:S3776", // Cognitive complexity acceptable for CSV parse logic; branching is inherent to format
	"java:S6541", // Brain method acceptable for doRead; CSV parse flow is inherently sequential
	"rawtypes", // Raw types necessary for generic Map/List handling
	"resource", // Closeable resources are owned by the caller's parser session; Eclipse JDT @Owning warning is by design.
	"unchecked" // Type erasure requires unchecked casts in parse logic
})
public class CsvParserSession extends ReaderParserSession implements RecordReadable {

	private final CsvByteArrayCellFormat byteArrayFormat;
	private final boolean allowNestedStructures;
	private final String nullValue;
	private final String commentPrefix;
	private long paddedCells;

	/** Maximum number of absent cells that may be filled in (as nulls) across all rows of one parse. */
	static final long MAX_PADDED_CELLS = 1_000_000L;

	/**
	 * Builder class.
	 */
	public static class Builder extends ReaderParserSession.Builder<Builder> {

		private final CsvByteArrayCellFormat byteArrayFormat;
		private final boolean allowNestedStructures;
		private final String nullValue;
		private final String commentPrefix;

		/**
		 * Constructor
		 *
		 * @param ctx The context creating this session.
		 */
		protected Builder(CsvParser ctx) {
			super(ctx);
			byteArrayFormat = ctx.getByteArrayFormat();
			allowNestedStructures = ctx.isAllowNestedStructures();
			nullValue = ctx.getNullValue();
			commentPrefix = ctx.getCommentPrefix();
		}

		@Override
		public CsvParserSession build() {
			return new CsvParserSession(this);
		}

	}

	/**
	 * Creates a new builder for this object.
	 *
	 * @param ctx The context creating this session.
	 * @return A new builder.
	 */
	public static Builder create(CsvParser ctx) {
		return new Builder(ctx);
	}

	/**
	 * Constructor.
	 *
	 * @param builder The builder for this object.
	 */
	protected CsvParserSession(Builder builder) {
		super(builder);
		byteArrayFormat = builder.byteArrayFormat;
		allowNestedStructures = builder.allowNestedStructures;
		nullValue = or(builder.nullValue, "<NULL>");
		commentPrefix = builder.commentPrefix;
	}

	@Override /* RecordReadable */
	public RecordReader readRecords(Object input) throws IOException {
		return RecordAdapter.arrayReader(this, input);
	}

	@Override /* RecordReadable */
	public boolean isRecordStreaming() {
		return false;
	}

	@Override /* Overridden from ParserSession */
	protected <T> T doRead(ParserPipe pipe, ClassMeta<T> type) throws IOException, ParseException {
		try (var r = CsvReader.from(pipe, ',', '"', isTrimStrings(), commentPrefix)) {
			if (r == null)
				return null;
			return readAnything(type, r, getOuter(), null);
		}
	}

	/**
	 * Core parse dispatch.
	 *
	 * <p>
	 * Reads the header row, then dispatches to the appropriate parsing strategy based on the
	 * target type.
	 */
	private <T> T readAnything(ClassMeta<T> eType, CsvReader r, Object outer, BeanPropertyMeta pMeta) throws IOException, ParseException {
		if (eType == null)
			eType = (ClassMeta<T>) object();

		var swap = (ObjectSwap<T,Object>) eType.getSwap(this);
		var builder = (BuilderSwap<T,Object>) eType.getBuilderSwap(this);
		ClassMeta<?> sType;
		if (builder != null)
			sType = builder.getBuilderClassMeta(this);
		else if (swap != null)
			sType = swap.getSwapClassMeta(this);
		else
			sType = eType;

		if (sType.isOptional())
			return (T) o(readAnything(eType.getElementType(), r, outer, pMeta));

		// Read header row
		var headers = r.readRow();
		if (ie(headers))
			return null;

		Object o = null;

		if (sType.isByteArray()) {
			// A byte[] is written as one cell (see the serializer), not as one row per byte.
			var valueColIdx = Math.max(headers.indexOf("value"), 0);
			var row = r.readRow();
			if (row != null && valueColIdx < row.size())
				o = readCellValue(row.get(valueColIdx), sType);

		} else if (sType.isArray()) {
			var elementType = sType.getElementType();
			var list = list();
			for (var row = r.readRow(); row != null; row = r.readRow())
				list.add(readRow(headers, row, elementType, list));
			o = toArray(sType, list);

		} else if (sType.isCollection()) {
			var elementType = sType.getElementType();
			Collection<Object> l = sType.canCreateNewInstance(outer) ? (Collection<Object>) sType.newInstance() : l();
			for (var row = r.readRow(); row != null; row = r.readRow())
				l.add(readRow(headers, row, elementType, l));
			o = l;

		} else if (sType.isBean()) {
			var row = r.readRow();
			if (row != null)
				o = readRowIntoBean(headers, row, sType, outer);

		} else if (sType.isMap()) {
			var row = r.readRow();
			if (row != null)
				o = readRowIntoMap(headers, row, sType, outer);

		} else if (sType.isObject()) {
			// For Object target type: return a list of maps (or a single map if one row)
			var results = newGenericList();
			var typeColName = getBeanTypePropertyName(sType);
			for (var row = r.readRow(); row != null; row = r.readRow()) {
				countPadding(headers, row);
				var m = newGenericMap();
				for (var i = 0; i < headers.size(); i++) {
					var val = i < row.size() ? row.get(i) : null;
					// The serializer writes an empty type column for rows that have no type name; it is not an entry.
					if (eq(headers.get(i), typeColName) && ie(val))
						continue;
					m.put(headers.get(i), readCellValue(val, object()));
				}
				results.add(m);
			}
			if (!results.isEmpty()) {
				if (results.size() == 1)
					o = results.get(0);
				else
					o = results;
			}
		} else {
			// For simple target types (String, Number, Boolean, etc.) that are not beans/maps/collections,
			// treat CSV as a single "value" column.  Read the first data row's value column.
			var valueColIdx = headers.indexOf("value");
			if (valueColIdx < 0) valueColIdx = 0;
			var row = r.readRow();
			if (row != null && valueColIdx < row.size())
				o = readCellValue(row.get(valueColIdx), sType);
		}

		if (builder != null && o != null)
			o = builder.build(this, o, eType);

		if (swap != null && o != null)
			o = unswap(swap, o, eType);

		return (T) o;
	}

	/**
	 * Bounds the number of absent cells filled in for rows shorter than the header row.
	 */
	private void countPadding(List<String> headers, List<String> row) throws ParseException {
		if (row.size() >= headers.size())
			return;
		paddedCells += headers.size() - row.size();
		if (paddedCells > MAX_PADDED_CELLS)
			throw new ParseException(this, "Too many missing cells in CSV rows relative to the header row (limit %d).", MAX_PADDED_CELLS);
	}

	/**
	 * Parses a single data row into the appropriate element object.
	 *
	 * <p>
	 * Matches JSON behavior: for polymorphic types (interface/abstract with dictionary), parse to map
	 * first then use {@link #cast(JsonMap, BeanPropertyMeta, ClassMeta)} when <code>_type</code> is present.
	 */
	private Object readRow(List<String> headers, List<String> row, ClassMeta<?> eType, Object outer) throws ParseException {
		countPadding(headers, row);
		if (eType == null || eType.isObject()) {
			var m = newGenericMap();
			var objectTypeColName = getBeanTypePropertyName(object());
			for (var i = 0; i < headers.size(); i++) {
				var val = i < row.size() ? row.get(i) : null;
				// The serializer writes an empty type column for rows that have no type name; it is not an entry.
				if (eq(headers.get(i), objectTypeColName) && ie(val))
					continue;
				m.put(headers.get(i), readCellValue(val, object()));
			}
			return m;
		}
		// Polymorphic (registry + _type column): parse to map then cast - matches JSON
		var typeColName = getBeanTypePropertyName(eType);
		if (eType.getBeanRegistry() != null && headers.contains(typeColName)) {
			var m = newGenericMap();
			for (var i = 0; i < headers.size(); i++) {
				var val = i < row.size() ? row.get(i) : null;
				m.put(headers.get(i), readCellValue(val, object()));
			}
			// An empty type column means the row is of the expected type itself (the serializer writes no name in that case).
			if (nn(m.get(typeColName)) && ! m.get(typeColName).toString().trim().isEmpty()) {
				var casted = cast(m, null, eType);
				if (nn(casted) && ! eType.inner().isInstance(casted))
					throw new ParseException(this, "Row type is not assignable to '%s'", eType);
				return casted;
			}
			if (! eType.canCreateNewInstance(outer))
				throw new ParseException(this, "Polymorphic type '%s' requires _type column for resolution", eType);
		}
		if (eType.isBean()) {
			return readRowIntoBean(headers, row, eType, outer);
		}
		if (eType.isMap()) {
			return readRowIntoMap(headers, row, eType, outer);
		}
		// Simple type: use the "value" column (first column) or the only column present
		var val = row.isEmpty() ? null : row.get(0);
		return readCellValue(val, eType);
	}

	/**
	 * Parses a single data row into a bean of the specified type.
	 *
	 * <p>
	 * When a <code>_type</code> column (or configured type property) is present with a non-empty
	 * value, the type name is resolved to a concrete class for polymorphic bean creation.
	 */
	private <T> T readRowIntoBean(List<String> headers, List<String> row, ClassMeta<T> eType, Object outer) throws ParseException {
		countPadding(headers, row);
		var typeColName = getBeanTypePropertyName(eType);
		var typeColIdx = headers.indexOf(typeColName);
		ClassMeta<?> beanType = eType;
		if (typeColIdx >= 0 && typeColIdx < row.size()) {
			var typeVal = row.get(typeColIdx);
			if (nn(typeVal) && ! typeVal.trim().isEmpty()) {
				var resolved = getClassMeta(typeVal.trim(), null, eType);
				if (resolved != null && resolved.isBean()) {
					if (! eType.inner().isAssignableFrom(resolved.inner()))
						throw new ParseException(this, "Row type is not assignable to '%s'", eType);
					beanType = resolved;
				}
			}
		}
		var m = newBeanMap(outer, beanType.inner());
		for (var i = 0; i < headers.size(); i++) {
			if (i == typeColIdx)
				continue;
			var header = headers.get(i);
			var val = i < row.size() ? row.get(i) : null;
			var pm = m.getPropertyMeta(header);
			if (pm != null) {
				setCurrentProperty(pm);
				var converted = readCellValue(val, (ClassMeta<?>) pm.getBeanInfo(), pm);
				pm.set(m, header, converted);
				setCurrentProperty(null);
			} else {
				onUnknownProperty(header, m, val);
			}
		}
		return (T) checkRequired(m).getBean();
	}

	/**
	 * Parses a single data row into a map of the specified type.
	 */
	@SuppressWarnings({
		"java:S3740" // Raw Map required for generic map from ClassMeta
	})
	private Object readRowIntoMap(List<String> headers, List<String> row, ClassMeta<?> eType, Object outer) throws ParseException {
		countPadding(headers, row);
		Map m;
		if (eType.canCreateNewInstance(outer))
			m = (Map) eType.newInstance(outer);
		else
			m = newGenericMap();
		var keyType = eType.getKeyType() != null ? eType.getKeyType() : string();
		var valueType = eType.getValueType() != null ? eType.getValueType() : object();
		var typeColName = getBeanTypePropertyName(eType);
		for (var i = 0; i < headers.size(); i++) {
			var header = headers.get(i);
			var val = i < row.size() ? row.get(i) : null;
			// The serializer writes an empty type column for maps that have no type name; it is not an entry.
			if (eq(header, typeColName) && ie(val))
				continue;
			var key = convertAttrToType(m, header, keyType);
			var value = readCellValue(val, valueType);
			m.put(key, value);
		}
		return m;
	}

	/**
	 * Converts a raw CSV cell string value to the target type.
	 *
	 * <p>
	 * The unquoted literal {@code null} maps to Java {@code null}.
	 * Handles {@code byte[]} (BASE64 or semicolon-delimited) and primitive arrays {@code [1;2;3]}.
	 * All other values are converted via {@link #convertToType(Object, ClassMeta)}.
	 */
	private <T> T readCellValue(String val, ClassMeta<T> eType) throws ParseException {
		return readCellValue(val, eType, null);
	}

	/**
	 * Same as {@link #readCellValue(String, ClassMeta)}, for a value of a bean property.
	 *
	 * <p>
	 * The property is consulted when a type name inside the cell is resolved through the bean dictionary.
	 */
	private <T> T readCellValue(String val, ClassMeta<T> eType, BeanPropertyMeta pMeta) throws ParseException {
		if (val == null)
			return null;
		// Apply trimStrings at the cell level (before type conversion)
		if (isTrimStrings())
			val = val.trim();
		if (nullValue != null && val.equals(nullValue))
			return null;
		if (val.isEmpty() && eType.isCharSequence())
			return null;
		try {
			if (allowNestedStructures && !val.isEmpty() && readsNotation(eType)) {
				var trimmed = isTrimStrings() ? val.trim() : val;
				// A complete quoted string in an untyped cell is the text itself (the serializer quotes text that looks like notation).
				if (eType.isObject() && trimmed.startsWith("\"")) {
					var text = unquote(trimmed);
					if (text != null)
						return (T) text;
				}
				if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
					var parsed = readNestedCell(trimmed, eType);
					if (parsed != null)
						return convertToType(resolveNested(parsed, eType, pMeta), eType);
				}
			}
			var csvParsed = readCsvCellValue(val, eType);
			if (csvParsed != null)
				return (T) csvParsed;
			return convertToType(val, eType);
		} catch (InvalidDataConversionException | NumberFormatException e) {
			throw new ParseException(e, "Could not convert CSV cell value '%s' to type '%s'.", val, eType);
		}
	}

	/**
	 * Parses inline nested notation, returning <jk>null</jk> if the cell should be read as plain text instead.
	 */
	private Object readNestedCell(String trimmed, ClassMeta<?> eType) throws ParseException {
		try {
			return CsvCellParser.read(trimmed, nullValue, DEFAULT_MAX_PARSE_DEPTH);
		} catch (ParseException e) {
			// An Object target may legitimately hold literal text that is not valid notation, such as an
			// unterminated form like "[draft"; keep the raw string.
			// Depth-limit violations are never swallowed.
			if (!eType.isObject() || CsvCellParser.isDepthViolation(e))
				throw e;
			return null;
		}
	}

	/**
	 * Returns the text of a string that is exactly one quoted string, or <jk>null</jk> if it is anything else.
	 */
	private static String unquote(String s) {
		var sb = new StringBuilder();
		var i = 1;
		while (i < s.length()) {
			var c = s.charAt(i++);
			if (c == '"')
				return i == s.length() ? sb.toString() : null;
			if (c == '\\' && i < s.length())
				c = s.charAt(i++);
			sb.append(c);
		}
		return null;
	}

	/**
	 * Prepares a parsed cell for conversion to the target type.
	 *
	 * <p>
	 * The inline cell notation yields plain strings, numbers, maps and lists.  The walk follows the target type through
	 * collections, arrays, maps and bean properties, bottom-up, and does two things:
	 * <ul>
	 * 	<li>Replaces the text of each nested <c>byte[]</c> value with its decoded bytes.  A generic string-to-<c>byte[]</c>
	 * 		conversion would encode the text itself instead of decoding it.
	 * 	<li>Replaces each object carrying a type marker with the bean or map of the type it names, when the name resolves
	 * 		through the bean dictionary.  The marker entry is not a property.  An object whose marker does not resolve is left as is.
	 * </ul>
	 *
	 * @param parsed The value produced by the cell notation reader.
	 * @param type The type the value is converted to.
	 * @param pMeta The bean property the value belongs to, or <jk>null</jk>.
	 * @return The value with its nested byte arrays decoded and its typed objects created.
	 * @throws ParseException If a nested byte array cannot be decoded or a typed object cannot be created.
	 */
	private Object resolveNested(Object parsed, ClassMeta<?> type, BeanPropertyMeta pMeta) throws ParseException {
		if (type.isOptional())
			return resolveNested(parsed, type.getElementType(), pMeta);
		if (type.isByteArray())
			return parsed instanceof String s ? or(readCsvCellValue(s, type), s) : parsed;
		if (parsed instanceof List<?> list) {
			var elementType = type.isArray() || type.isCollection() ? type.getElementType() : null;
			var items = (List<Object>) list;
			// A ListIterator rather than List.replaceAll, because resolving an element throws a checked exception.
			for (var it = items.listIterator(); it.hasNext();)
				it.set(resolveNested(it.next(), or(elementType, object()), pMeta));
		} else if (parsed instanceof Map<?,?> map) {
			var entries = (Map<Object,Object>) map;
			var target = type;
			var typed = false;
			var marker = getBeanTypePropertyName(type);
			if (entries.get(marker) instanceof String name) {
				var resolved = getClassMeta(name.trim(), pMeta, type);
				if (resolved != null && (type.isObject() || type.inner().isAssignableFrom(resolved.inner()))) {
					entries.remove(marker);
					target = resolved;
					typed = true;
				}
			}
			for (var e : entries.entrySet()) {
				var property = target.isMap() || ! target.isBean() ? null : target.getBeanMeta().getPropertyMeta(String.valueOf(e.getKey()));
				ClassMeta<?> valueType = null;
				if (target.isMap())
					valueType = target.getValueType();
				else if (nn(property))
					valueType = (ClassMeta<?>)property.getBeanInfo();
				e.setValue(resolveNested(e.getValue(), or(valueType, object()), property == null ? pMeta : property));
			}
			if (typed)
				return convertToType(entries, target);
		}
		return parsed;
	}

	/**
	 * Returns <jk>true</jk> if a cell of the specified target type may hold the inline <c>{k:v}</c> / <c>[v;v]</c> notation.
	 *
	 * <p>
	 * Only beans, maps, collections, arrays (other than <c>byte[]</c> and primitive arrays, which have their own cell formats)
	 * and <c>Object</c> targets qualify.  Text targets such as {@link CharSequence} always receive the raw cell.
	 */
	static boolean readsNotation(ClassMeta<?> eType) {
		if (eType.isCharSequence())
			return false;
		if (eType.isArray())
			return !eType.isByteArray() && !eType.getElementType().isPrimitive();
		return eType.isObject() || eType.isBean() || eType.isMap() || eType.isCollection();
	}

	/**
	 * CSV-specific parsing for byte[] and primitive arrays. Returns null if not applicable.
	 */
	private Object readCsvCellValue(String val, ClassMeta<?> eType) throws ParseException {
		if (ie(val))
			return null;
		if (eType.isByteArray()) {
			if (byteArrayFormat == CsvByteArrayCellFormat.SEMICOLON_DELIMITED) {
				var parts = val.split(";");
				var b = new byte[parts.length];
				for (var i = 0; i < parts.length; i++) {
					var v = Integer.parseInt(parts[i].trim());
					if (v < Byte.MIN_VALUE || v > 255)
						throw new NumberFormatException("Byte value out of range: " + v);
					b[i] = (byte) v;
				}
				return b;
			}
			return base64Decode(val);
		}
		if (eType.isArray() && eType.getElementType().isPrimitive()) {
			if (!val.startsWith("[") || !val.endsWith("]"))
				return null;
			var inner = val.substring(1, val.length() - 1).trim();
			if (inner.isEmpty()) {
				return createEmptyPrimitiveArray(eType);
			}
			var parts = inner.split(";");
			var et = eType.getElementType();
			if (et.is(int.class)) {
				var a = new int[parts.length];
				for (var i = 0; i < parts.length; i++)
					a[i] = Integer.parseInt(parts[i].trim());
				return a;
			}
			if (et.is(long.class)) {
				var a = new long[parts.length];
				for (var i = 0; i < parts.length; i++)
					a[i] = Long.parseLong(parts[i].trim());
				return a;
			}
			if (et.is(double.class)) {
				var a = new double[parts.length];
				for (var i = 0; i < parts.length; i++)
					a[i] = Double.parseDouble(parts[i].trim());
				return a;
			}
			if (et.is(float.class)) {
				var a = new float[parts.length];
				for (var i = 0; i < parts.length; i++)
					a[i] = Float.parseFloat(parts[i].trim());
				return a;
			}
			if (et.is(short.class)) {
				var a = new short[parts.length];
				for (var i = 0; i < parts.length; i++)
					a[i] = Short.parseShort(parts[i].trim());
				return a;
			}
			if (et.is(boolean.class)) {
				var a = new boolean[parts.length];
				for (var i = 0; i < parts.length; i++)
					a[i] = Boolean.parseBoolean(parts[i].trim());
				return a;
			}
			if (et.is(char.class)) {
				var a = new char[parts.length];
				for (var i = 0; i < parts.length; i++)
				{
					var v = Integer.parseInt(parts[i].trim());
					if (v < 0 || v > Character.MAX_VALUE)
						throw new NumberFormatException("Char value out of range: " + v);
					a[i] = (char) v;
				}
				return a;
			}
		}
		return null;
	}

	private static Object createEmptyPrimitiveArray(ClassMeta<?> arrayType) throws ParseException {
		var et = arrayType.getElementType();
		if (et.is(int.class)) return new int[0];
		if (et.is(long.class)) return new long[0];
		if (et.is(double.class)) return new double[0];
		if (et.is(float.class)) return new float[0];
		if (et.is(short.class)) return new short[0];
		if (et.is(boolean.class)) return new boolean[0];
		if (et.is(char.class)) return new char[0];
		if (et.is(byte.class)) return new byte[0];
		return null;
	}
}
