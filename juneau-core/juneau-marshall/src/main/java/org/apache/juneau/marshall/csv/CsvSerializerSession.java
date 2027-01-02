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
import java.time.*;
import java.time.Duration;
import java.time.temporal.*;
import java.util.*;

import javax.xml.datatype.*;

import org.apache.juneau.commons.bean.*;
import org.apache.juneau.commons.lang.*;
import org.apache.juneau.marshall.*;
import org.apache.juneau.marshall.serializer.*;
import org.apache.juneau.marshall.stream.*;
import org.apache.juneau.marshall.swap.spi.*;

/**
 * Session object that lives for the duration of a single use of {@link CsvSerializer}.
 *
 * <h2 class='section'>Notes:</h2><ul>
 * 	<li class='warn'>This class is not thread safe and is typically discarded after one use.
 * </ul>
 *
 */
@SuppressWarnings({
	"java:S110", // Inheritance depth acceptable for serializer session hierarchy
	"java:S1192", // Duplicated literals (argument/property names) read more clearly inline than as constants
	"java:S3776", // Cognitive complexity acceptable for doWrite, formatForCsvCell
	"java:S6541", // Brain method acceptable for doWrite, formatForCsvCell
	"rawtypes", // doWrite() casts the first entry and swapped values to a raw Map after instanceof/ClassMeta checks
	"resource" // Internal helpers return Closeables wired into pipe lifecycle; Eclipse JDT @Owning warning is by design.
})
public class CsvSerializerSession extends WriterSerializerSession implements RecordWritable {

	private final CsvByteArrayCellFormat byteArrayFormat;
	private final boolean neutralizeFormulas;
	private final String nullValue;

	/**
	 * Builder class.
	 */
	public static class Builder extends WriterSerializerSession.Builder<Builder> {

		private CsvByteArrayCellFormat byteArrayFormat;
		private boolean neutralizeFormulas;
		private String nullValue;

		/**
		 * Constructor
		 *
		 * @param ctx The context creating this session.
		 * 	<br>Cannot be <jk>null</jk>.
		 */
		protected Builder(CsvSerializer ctx) {
			super(reqnn("ctx", ctx));
			byteArrayFormat = ctx.getByteArrayFormat();
			neutralizeFormulas = ctx.isNeutralizeFormulas();
			nullValue = ctx.getNullValue();
		}

		/**
		 * Allow nested structures.
		 *
		 * <p>
		 * Accepted for symmetry with the parser; the serializer always writes nested values in the inline cell notation,
		 * so this setting has no effect on output.
		 *
		 * @param value The new value for this property.
		 * @return This object.
		 */
		@SuppressWarnings({
			"java:S1172" // Kept for API and property-name compatibility; the serializer ignores this setting.
		})
		public Builder allowNestedStructures(boolean value) {
			return this;
		}

		/**
		 * Neutralize spreadsheet formulas in string cells.
		 *
		 * @param value The new value for this property.
		 * @return This object.
		 */
		public Builder neutralizeFormulas(boolean value) {
			neutralizeFormulas = value;
			return this;
		}

		@Override
		public CsvSerializerSession build() {
			return new CsvSerializerSession(this);
		}

		/**
		 * Byte array format.
		 *
		 * @param value The new value for this property.
		 * @return This object.
		 */
		public Builder byteArrayFormat(CsvByteArrayCellFormat value) {
			if (nn(value))
				byteArrayFormat = value;
			return this;
		}

		/**
		 * Null value string.
		 *
		 * @param value The new value for this property. Can be <jk>null</jk> (resets to default).
		 * @return This object.
		 */
		public Builder nullValue(String value) {
			nullValue = value;
			return this;
		}

		@Override /* Overridden from Builder */
		public Builder property(String key, Object value) {
			if (key == null) {
				super.property(key, value);
				return this;
			}
			switch (key) {
				case "byteArrayFormat", "CsvSerializerSession.byteArrayFormat":
					return byteArrayFormat(cvt(value, CsvByteArrayCellFormat.class));
				case "allowNestedStructures", "CsvSerializerSession.allowNestedStructures":
					return allowNestedStructures(cvt(value, Boolean.class));
				case "neutralizeFormulas", "CsvSerializerSession.neutralizeFormulas":
					return neutralizeFormulas(cvt(value, Boolean.class));
				case "nullValue", "CsvSerializerSession.nullValue":
					return nullValue(cvt(value, String.class));
				default:
					super.property(key, value);
					return this;
			}
		}

	}

	/**
	 * Creates a new builder for this object.
	 *
	 * @param ctx The context creating this session.
	 * 	<br>Cannot be <jk>null</jk>.
	 * @return A new builder.
	 */
	public static Builder create(CsvSerializer ctx) {
		return new Builder(reqnn("ctx", ctx));
	}

	/**
	 * Constructor.
	 *
	 * @param builder The builder for this object.
	 */
	protected CsvSerializerSession(Builder builder) {
		super(builder);
		byteArrayFormat = builder.byteArrayFormat;
		neutralizeFormulas = builder.neutralizeFormulas;
		nullValue = or(builder.nullValue, "<NULL>");
	}

	@Override /* RecordWritable */
	public RecordWriter writeRecords(Object output) throws IOException {
		return RecordAdapter.arrayWriter(this, output);
	}

	@Override /* RecordWritable */
	public boolean isRecordStreaming() {
		return false;
	}

	/**
	 * Applies any registered object swap to the specified value.
	 *
	 * <p>
	 * If a swap is registered for the value's type, the value is transformed using the swap's
	 * {@code swap()} method before being serialized.
	 *
	 * @param value The value to potentially swap.
	 * @param type The class metadata of the value's type.
	 * @return The swapped value, or the original value if no swap is registered.
	 */
	private Object applySwap(Object value, ClassMeta<?> type) {
		try {
			if (value == null || type == null)
				return value;

			ObjectSwap swap = type.getSwap(this);
			if (nn(swap)) {
				return swap(swap, value);
			}
			if (type.isDate())
				return writeDate((Date)value, type);
			if (type.isCalendar())
				return writeCalendar(value, type);
			if (type.isTemporal())
				return writeTemporal((TemporalAccessor)value, type);
			if (type.isDuration())
				return writeDuration((Duration)value);
			if (type.isPeriod())
				return writePeriod((Period)value);
			return value;
		} catch (SerializeException e) {
			throw rex(e);
		}
	}

	@SuppressWarnings({
		"unchecked" // Type erasure requires unchecked casts
	})
	@Override /* Overridden from SerializerSession */
	protected void doWrite(SerializerPipe pipe, Object o) throws IOException, SerializeException {
		var cm = push2("root", o, getClassMetaForObject(o));
		if (cm == null)
			return;
		try {
			try (var w = getCsvWriter(pipe)) {
				Collection<?> l = null;
				if (cm.isArray()) {
				// Primitive arrays and byte[] serialize as single row (value = [1;2;3] or base64)
				if (o.getClass().getComponentType().isPrimitive())
					l = Collections.singletonList(o);
				else
					l = l((Object[])o);
			} else if (cm.isCollection()) {
				l = (Collection<?>)o;
			} else if (cm.isStreamable()) {
				// CSV must inspect first element for column headers, so materialization is unavoidable.
				l = toListFromStreamable(o, cm);
			} else {
				l = Collections.singleton(o);
			}

			if (ine(l)) {
				var firstOpt = first(l);
				if (!firstOpt.isPresent())
					return;

				// Apply any registered swap to the first element to determine column structure.
				var firstRaw = firstOpt.get();
				var firstEntry = applySwap(firstRaw, getClassMetaForObject(firstRaw));
				var entryType = getClassMetaForObject(firstEntry);
				// If swapped type is not a bean (e.g. interface proxy), use raw type for strategy
				if (! entryType.isBean() && firstRaw != null) {
					var rawType = getClassMetaForObject(firstRaw);
					if (rawType.isBean())
						entryType = rawType;
				}

				// Expected type for each element (for type discriminator)
				var eType = cm.isArray() || cm.isCollection() || cm.isStreamable()
					? cm.getElementType()
					: getExpectedRootType(firstRaw);

				// CSV is flat; when addBeanTypes or addRootType is set, add _type column to all rows
				var addTypeColumn = isAddBeanTypes() || isAddRootType();
				var typeColName = addTypeColumn ? getBeanTypePropertyName(entryType) : null;

				// Determine the best representation strategy.
				// Use the BeanMeta from the entry type for bean serialization.
				var bm = entryType.isBean() ? entryType.getBeanMeta() : null;

				if (bm != null) {
					var headerClass = entryType.inner();
					// Bean or DynaBean path: header row = property names + optional _type
					var addComma = Flag.create();
					var readableProps = bm.getProperties().values().stream().filter(BeanPropertyMeta::canRead).toList();
					// A dynamic ("*") property has no fixed column: it contributes one column per key found in the rows.
					var dynaKeys = readableProps.stream().anyMatch(BeanPropertyMeta::isDyna) ? collectDynaKeys(l, headerClass, bm) : List.<String>of();
					var columns = new ArrayList<Map.Entry<BeanPropertyMeta,String>>();
					readableProps.forEach(x -> {
						if (x.isDyna())
							dynaKeys.forEach(k -> columns.add(Map.entry(x, k)));
						else
							columns.add(Map.entry(x, x.getName()));
					});
					columns.forEach(x -> {
						addComma.ifSet(() -> w.w(',')).set();
						w.writeEntry(x.getValue());
					});
					// Always append _type when addBeanTypes or addRootType to support polymorphic parsing
					if (addTypeColumn && ine(typeColName)) {
						w.w(',');
						w.writeEntry(typeColName);
					}
					w.append('\n');
					l.forEach(x -> {
						var addComma2 = Flag.create();
						if (x == null) {
							// Null entry: write null marker for each column
							columns.forEach(y -> {
								addComma2.ifSet(() -> w.w(',')).set();
								w.writeEntry(nullValue);
							});
							if (addTypeColumn && ine(typeColName)) {
								w.w(',');
								w.writeEntry("");
							}
						} else {
							// Apply swap before extracting bean properties (e.g. surrogate swaps)
							var swapped = applySwap(x, getClassMetaForObject(x));
							var aType = getClassMetaForObject(swapped);
							// When swap yields non-bean (e.g. String), use raw object for property extraction
							var objForBean = aType.isBean() ? swapped : x;
							// CSV has one header row, so every row must be an instance of the first row's bean type.
							if (! headerClass.isInstance(objForBean) && getClassMetaForObject(objForBean).isBean())
								throw rex(new SerializeException(this,
									"CSV rows must all be of the same bean type because the header row comes from the first row. First row is %s but found %s with different columns. Serialize each type separately or use a format that supports mixed types.",
									headerClass.getName(), objForBean.getClass().getName()));
							BeanMap<?> bean = toBeanMap(objForBean);
							columns.forEach(y -> {
								addComma2.ifSet(() -> w.w(',')).set();
								var pm = y.getKey();
								var value = pm.get(bean, y.getValue());
								value = formatIfDateOrDuration(value);
								value = applyPropertySwap(value);
								value = formatForCsvCell(value, (ClassMeta<?>)pm.getBeanInfo(), pm);
								// Use toString() to respect trimStrings setting on String values
								if (value instanceof String value2) value = toString(value2);
								w.writeEntry(or(value, nullValue));
							});
							if (addTypeColumn && ine(typeColName)) {
								var typeName = getBeanTypeName(this, eType, aType, null);
								w.w(',');
								w.writeEntry(or(typeName, ""));
							}
						}
						w.w('\n');
					});
				} else if (entryType.isMap()) {
					// Map path: header row = map keys from the first entry + optional _type
					var addComma = Flag.create();
					var first = (Map) firstEntry;
					first.keySet().forEach(x -> {
						addComma.ifSet(() -> w.w(',')).set();
						// Apply trimStrings to map keys as well
						Object keyVal;
						if (x == null)
							keyVal = nullValue;
						else if (x instanceof String x2)
							keyVal = toString(x2);
						else
							keyVal = x;
						w.writeEntry(keyVal);
					});
					if (addTypeColumn && ine(typeColName)) {
						w.w(',');
						w.writeEntry(typeColName);
					}
					w.append('\n');
					var mapValueType = entryType.getValueType();
					l.forEach(x -> {
						var addComma2 = Flag.create();
						var swapped = applySwap(x, getClassMetaForObject(x));
						var aType = getClassMetaForObject(swapped);
						var map = (Map) swapped;
						map.values().forEach(y -> {
							addComma2.ifSet(() -> w.w(',')).set();
							var value = applySwap(y, getClassMetaForObject(y));
							value = formatForCsvCell(value, mapValueType, null);
							// Apply trimStrings to map values
							if (value instanceof String value2) value = toString(value2);
							w.writeEntry(or(value, nullValue));
						});
						if (addTypeColumn && ine(typeColName)) {
							var typeName = getBeanTypeName(this, eType, aType, null);
							w.w(',');
							w.writeEntry(or(typeName, ""));
						}
						w.w('\n');
					});
				} else {
					// Simple value path: single "value" column + optional _type
					w.writeEntry("value");
					if (addTypeColumn && ine(typeColName)) {
						w.w(',');
						w.writeEntry(typeColName);
					}
					w.append('\n');
					l.forEach(x -> {
						var value = applySwap(x, getClassMetaForObject(x));
						// The root is known only by its runtime classes, so a container cell declares nothing about its elements (same as JSON).
						value = formatForCsvCell(value, value instanceof String ? eType : object(), null);
						// Use toString() to respect trimStrings setting
						w.writeEntry(value != null ? toString(value) : nullValue);
						if (addTypeColumn && ine(typeColName)) {
							if (x != null) {
								var aType = getClassMetaForObject(x);
								var typeName = getBeanTypeName(this, eType, aType, null);
								w.w(',');
								w.writeEntry(or(typeName, ""));
							} else {
								w.w(',');
								w.writeEntry("");
							}
						}
						w.w('\n');
					});
				}
			}
			}
		} finally {
			pop();
		}
	}


	/**
	 * Applies a registered swap to a bean property value that has not been formatted yet.
	 */
	private Object applyPropertySwap(Object value) {
		if (value == null || value instanceof CharSequence || value instanceof Number || value instanceof Boolean)
			return value;
		return applySwap(value, getClassMetaForObject(value));
	}

	private Object formatIfDateOrDuration(Object value) {
		if (value == null)
			return null;
		var cm = getClassMetaForObject(value);
		if (value instanceof Date value2)
			return writeDate(value2, cm);
		if (value instanceof Calendar || value instanceof javax.xml.datatype.XMLGregorianCalendar)
			return writeCalendar(value, cm);
		if (value instanceof TemporalAccessor value2)
			return writeTemporal(value2, cm);
		if (value instanceof Duration)
			return value.toString();
		return value;
	}

	/**
	 * Formats a value for a CSV cell, handling byte[], primitive arrays, and nested structures.
	 */
	private Object formatForCsvCell(Object value, ClassMeta<?> declared, BeanPropertyMeta pMeta) {
		if (value == null)
			return null;
		// An Optional is written as its content; an empty one is written as null.
		if (value instanceof Optional<?> opt)
			return formatForCsvCell(opt.orElse(null), getOptionalType(declared), pMeta);
		// A string in an untyped slot that the reader would take for nested notation or a quoted string is quoted.
		if (value instanceof String s && CsvParserSession.readsNotation(declared))
			return CsvCellSerializer.escapeAmbiguous(s);
		// Nested values always use the inline cell notation; Object.toString() text is never written.
		// The parser reads that notation back by default (see CsvParser.Builder.allowNestedStructures).
		var type = getClassMetaForObject(value);
		if (value instanceof Map || value instanceof Collection || value instanceof Object[]
				|| (type.isBean() && !(value instanceof Map)))
			return new CsvCellSerializer(byteArrayFormat, nullValue).write(value, declared, pMeta, this);
		if (value instanceof byte[] value2) {
			return byteArrayFormat == CsvByteArrayCellFormat.SEMICOLON_DELIMITED
				? formatByteArraySemicolon(value2)
				: base64Encode(value2);
		}
		if (value instanceof int[] value2) {
			var sb = new StringBuilder();
			sb.append('[');
			for (var i = 0; i < value2.length; i++) {
				if (i > 0) sb.append(';');
				sb.append(value2[i]);
			}
			sb.append(']');
			return sb.toString();
		}
		if (value instanceof long[] value2) {
			var sb = new StringBuilder();
			sb.append('[');
			for (var i = 0; i < value2.length; i++) {
				if (i > 0) sb.append(';');
				sb.append(value2[i]);
			}
			sb.append(']');
			return sb.toString();
		}
		if (value instanceof double[] value2) {
			var sb = new StringBuilder();
			sb.append('[');
			for (var i = 0; i < value2.length; i++) {
				if (i > 0) sb.append(';');
				sb.append(value2[i]);
			}
			sb.append(']');
			return sb.toString();
		}
		if (value instanceof float[] value2) {
			var sb = new StringBuilder();
			sb.append('[');
			for (var i = 0; i < value2.length; i++) {
				if (i > 0) sb.append(';');
				sb.append(value2[i]);
			}
			sb.append(']');
			return sb.toString();
		}
		if (value instanceof short[] value2) {
			var sb = new StringBuilder();
			sb.append('[');
			for (var i = 0; i < value2.length; i++) {
				if (i > 0) sb.append(';');
				sb.append(value2[i]);
			}
			sb.append(']');
			return sb.toString();
		}
		if (value instanceof boolean[] value2) {
			var sb = new StringBuilder();
			sb.append('[');
			for (var i = 0; i < value2.length; i++) {
				if (i > 0) sb.append(';');
				sb.append(value2[i]);
			}
			sb.append(']');
			return sb.toString();
		}
		if (value instanceof char[] value2) {
			var sb = new StringBuilder();
			sb.append('[');
			for (var i = 0; i < value2.length; i++) {
				if (i > 0) sb.append(';');
				sb.append((int) value2[i]);
			}
			sb.append(']');
			return sb.toString();
		}
		return value;
	}

	private static String formatByteArraySemicolon(byte[] b) {
		var sb = new StringBuilder();
		for (var i = 0; i < b.length; i++) {
			if (i > 0) sb.append(';');
			sb.append(b[i] & 0xff);
		}
		return sb.toString();
	}

	/**
	 * Prepares a value for inline cell serialization (bean→Map, date format, etc.).
	 * Used by {@link CsvCellSerializer}.
	 */
	Object prepareForInlineValue(Object value) {
		if (value == null)
			return null;
		var swapped = applySwap(value, getClassMetaForObject(value));
		var type = getClassMetaForObject(swapped);
		if (type.isBean() && !(swapped instanceof Map))
			return toBeanMap(swapped);
		if (swapped instanceof Date swapped2)
			return writeDate(swapped2, type);
		if (swapped instanceof Calendar || swapped instanceof XMLGregorianCalendar)
			return writeCalendar(swapped, type);
		if (swapped instanceof TemporalAccessor swapped2)
			return writeTemporal(swapped2, type);
		if (swapped instanceof Duration)
			return swapped.toString();
		return swapped;
	}

	/**
	 * Resolves the dictionary name written as the type marker of a nested bean or map.
	 *
	 * @param declared The declared type of the slot.  <br>Can be <jk>null</jk> (an untyped slot).
	 * @param actual The runtime type of the value.
	 * @param pMeta The bean property the value belongs to.  <br>Can be <jk>null</jk>.
	 * @return The dictionary name, or <jk>null</jk> if bean types are not written or the types are the same.
	 */
	String nestedTypeName(ClassMeta<?> declared, ClassMeta<?> actual, BeanPropertyMeta pMeta) {
		if (! isAddBeanTypes())
			return null;
		var slotType = declared == null ? object() : declared;
		return getBeanTypeName(this, slotType, actual, pMeta);
	}

	/**
	 * Returns the name of the property that holds the type marker of a nested value.
	 *
	 * @param actual The runtime type of the value.
	 * @return The property name.
	 */
	String nestedTypePropertyName(ClassMeta<?> actual) {
		return getBeanTypePropertyName(actual);
	}

	@SuppressWarnings("java:S1452") // The wildcard is the type the framework's getOptionalType returns.
	ClassMeta<?> optionalType(ClassMeta<?> declared) {
		return getOptionalType(declared);
	}

	/**
	 * Registers a container being written inline so that recursion detection applies.
	 *
	 * @param value The container.
	 * @return <jk>false</jk> if the value is an ignored recursion and must be skipped (no {@link #exitInline()} call needed).
	 */
	boolean enterInline(Object value) {
		try {
			// A bean is wrapped in a new BeanMap each time it is prepared, so track the bean itself for recursion detection.
			var tracked = value instanceof BeanMap<?> bm ? bm.getBean() : value;
			var ok = push2("inline", tracked, getClassMetaForObject(tracked)) != null;
			if (! ok)
				pop();   // A push is always paired with a pop, even when it returns null.
			return ok;
		} catch (SerializeException e) {
			throw rex(e);
		}
	}

	void exitInline() {
		pop();
	}

	/**
	 * Collects the dynamic property keys of all rows, in order of first appearance.
	 */
	private List<String> collectDynaKeys(Collection<?> rows, Class<?> headerClass, BeanMeta<?> bm) {
		var keys = new LinkedHashSet<String>();
		rows.stream().filter(x -> x != null).forEach(x -> {
			var swapped = applySwap(x, getClassMetaForObject(x));
			var objForBean = getClassMetaForObject(swapped).isBean() ? swapped : x;
			if (headerClass.isInstance(objForBean)) {
				toBeanMap(objForBean).keySet().stream().filter(k -> ! bm.getProperties().containsKey(k)).forEach(keys::add);
			}
		});
		return new ArrayList<>(keys);
	}

	CsvWriter getCsvWriter(SerializerPipe out) {
		var output = out.getRawOutput();
		if (output instanceof CsvWriter output2)
			return output2;
		var w = new CsvWriter(out.getWriter(), isUseWhitespace(), getMaxIndent(), getQuoteChar(), isTrimStrings(), getUriResolver()).neutralizeFormulas(neutralizeFormulas);
		out.setWriter(w);
		return w;
	}
}