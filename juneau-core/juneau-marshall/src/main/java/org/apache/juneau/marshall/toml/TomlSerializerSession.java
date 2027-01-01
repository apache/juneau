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

import static org.apache.juneau.commons.utils.Shorts.*;

import java.io.*;
import java.lang.reflect.*;
import java.math.*;
import java.time.*;
import java.time.temporal.*;
import java.util.*;
import java.util.function.*;

import org.apache.juneau.commons.bean.*;
import org.apache.juneau.marshall.*;
import org.apache.juneau.marshall.serializer.*;
import org.apache.juneau.marshall.stream.*;

/**
 * Session for serializing objects to TOML format.
 */
@SuppressWarnings({
	"java:S110", // Inheritance depth acceptable for serializer session hierarchy
	"java:S1172", // pMeta accepted for API consistency with callers that track property context
	"java:S1192", // Duplicated literals (argument/property names) read more clearly inline than as constants
	"java:S3776", // Cognitive complexity acceptable for serialization logic
	"java:S6541", // Acceptable for session implementation
	"rawtypes", // Raw types necessary for generic type handling
	"resource", // TomlWriter lifecycle managed by SerializerPipe
	"unused" // pMeta parameters of writeValue and isSimpleOrInlineTable are unused but kept so callers pass property context uniformly
})
public class TomlSerializerSession extends WriterSerializerSession implements RecordWritable {

	/**
	 * Builder for TOML serializer session.
	 */
	public static class Builder extends WriterSerializerSession.Builder<Builder> {

		private final TomlSerializer ctx;

		protected Builder(TomlSerializer ctx) {
			super(reqnn("ctx", ctx));
			this.ctx = ctx;
		}

		@Override
		public TomlSerializerSession build() {
			return new TomlSerializerSession(this);
		}
	}

	/**
	 * Creates a session builder.
	 *
	 * @param ctx The serializer context.
	 * 	<br>Cannot be <jk>null</jk>.
	 * @return The builder.
	 */
	public static Builder create(TomlSerializer ctx) {
		return new Builder(reqnn("ctx", ctx));
	}

	private final TomlSerializer ctx;

	protected TomlSerializerSession(Builder builder) {
		super(builder);
		ctx = builder.ctx;
	}

	@Override /* RecordWritable */
	public RecordWriter writeRecords(Object output) throws IOException {
		return RecordAdapter.writer(this, output);
	}

	@Override /* RecordWritable */
	public boolean isRecordStreaming() {
		return false;
	}

	@Override
	protected void doWrite(SerializerPipe out, Object o) throws IOException, SerializeException {
		// A root Optional is unwrapped first; an empty Optional is written like a null root.
		o = getOptionalValue(o);
		if (o == null)
			return;
		TomlWriter w = getTomlWriter(out);
		writeRoot(w, o);
	}

	protected final TomlWriter getTomlWriter(SerializerPipe out) {
		var output = out.getRawOutput();
		if (output instanceof TomlWriter output2)
			return output2;
		var w = new TomlWriter(out.getWriter(), isUseWhitespace(), getMaxIndent(), isTrimStrings(), getUriResolver());
		out.setWriter(w);
		return w;
	}

	private void writeRoot(TomlWriter w, Object o) throws SerializeException {
		ClassMeta<?> eType = getExpectedRootType(o);
		if (eType.isBean()) {
			writeBean(w, toBeanMap(o), "");
		} else if (eType.isMap()) {
			writeMapAtRoot(w, (Map<?,?>)o, eType);
		} else if (eType.isCollection() || eType.isArray()) {
			Collection<?> c = eType.isArray() ? toList(eType.inner(), o) : (Collection<?>)o;
			ClassMeta<?> elType = eType.getElementType();
			if (elType.isBean() || elType.isMap()) {
				// Array of tables at root - use "item" as table name
				for (Object item : c) {
					w.blankLine();
					w.arrayOfTablesHeader("item");
					if (elType.isBean())
						writeBean(w, toBeanMap(item), "item");
					else
						writeMapAsTable(w, "item", (Map)item, elType);
				}
			} else {
				// Root array of simples: wrap in _value
				w.bareKey("_value");
				w.w(" = ");
				writeArray(w, c, eType);
				w.w('\n');
			}
		} else {
			// Root primitive: wrap in _value
			w.bareKey("_value");
			w.w(" = ");
			writeValue(w, o, eType);
			w.w('\n');
		}
	}

	private void writeMapAtRoot(TomlWriter w, Map<?,?> map, ClassMeta<?> type) throws SerializeException {
		Predicate<Object> checkNull = x -> isKeepNullProperties() || nn(x);
		forEachEntry(map, e -> {
			String k = e.getKey() == null ? "null" : toString(e.getKey());
			Object v = getOptionalValue(e.getValue());
			if (!checkNull.test(v))
				return;
			writeMapEntry(w, k, k, v, type);
		});
	}

	private void writeBean(TomlWriter w, BeanMap<?> m, String tablePath) throws SerializeException {
		// Track the bean so that a cycle is detected (or ignored, per the recursion settings) instead of overflowing the stack.
		var entered = push2(tablePath, m.getBean(), getClassMetaForObject(m.getBean()));
		try {
			if (nn(entered))
				writeBean0(w, m, tablePath);
		} finally {
			pop();
		}
	}

	private void writeBean0(TomlWriter w, BeanMap<?> m, String tablePath) throws SerializeException {
		Predicate<Object> checkNull = x -> isKeepNullProperties() || nn(x);
		List<Map.Entry<BeanPropertyMeta,Object>> simple = l();
		List<Map.Entry<BeanPropertyMeta,Object>> complex = l();

		m.forEachValue(checkNull, (pMeta, key, value, thrown) -> {
			if (nn(thrown))
				onBeanGetterException(pMeta, thrown);
			ClassMeta<?> cMeta = (ClassMeta<?>) pMeta.getBeanInfo();
			// An Optional property is written as its contained value; an empty one is treated as null.
			var unwrapped = getOptionalValue(value);
			if (unwrapped == null && !isKeepNullProperties())
				return;
			if (canIgnoreValue(pMeta, key, value))
				return;
			value = unwrapped;
			cMeta = getOptionalType(cMeta);
			ClassMeta<?> aType = value == null ? cMeta : getClassMetaForObject(value, cMeta);
			if (isSimpleOrInlineTable(aType, value, pMeta)) {
				simple.add(new AbstractMap.SimpleEntry<>(pMeta, value));
			} else {
				complex.add(new AbstractMap.SimpleEntry<>(pMeta, value));
			}
		});

		if (ctx.sortKeys) {
			simple.sort(Comparator.comparing(e -> e.getKey().getName()));
			complex.sort(Comparator.comparing(e -> e.getKey().getName()));
		}

		// Pass 1: simple values and inline tables
		for (var e : simple) {
			String key = e.getKey().getName();
			Object value = e.getValue();
			BeanPropertyMeta pMeta = e.getKey();
			writeKeyValue(w, key, value, pMeta);
		}

		// Pass 2: tables and array of tables
		for (var e : complex) {
			String key = e.getKey().getName();
			Object value = e.getValue();
			BeanPropertyMeta pMeta = e.getKey();
			ClassMeta<?> cMeta = (ClassMeta<?>) pMeta.getBeanInfo();
			String newPath = tablePath.isEmpty() ? w.pathSegment(key) : tablePath + "." + w.pathSegment(key);

			if (nn(value)) {
				w.blankLine();
				ClassMeta<?> aType = getClassMetaForObject(value, cMeta);
				if (aType.isBean()) {
					w.tableHeader(newPath);
					writeBean(w, toBeanMap(value), newPath);
				} else if (aType.isMap()) {
					w.tableHeader(newPath);
					writeMapAsTable(w, newPath, (Map)value, cMeta);
				} else {
					// Only table-worthy collections/arrays (non-empty, all bean/map elements) reach this bucket.
					for (Object item : tableElements(value)) {
						w.blankLine();
						w.arrayOfTablesHeader(newPath);
						if (item instanceof Map<?,?> im)
							writeMapAsTable(w, newPath, im, getClassMetaForObject(item));
						else
							writeBean(w, toBeanMap(item), newPath);
					}
				}
			} else if (isKeepNullProperties()) {
				// The "complex" bucket is classified purely from the property's declared type (cMeta),
				// before the value itself is known, so a null-valued Map/Collection-of-bean property lands
				// here just like a populated one -- but this branch previously only handled the non-null
				// case, silently dropping the property (regardless of keepNullProperties()) since there's
				// no sub-structure to write a table header for. Fall back to a plain key = <NULL> line,
				// same as writeKeyValue already does for a null-valued simple property.
				writeKeyValue(w, key, null, pMeta);
			}
		}
	}

	private void writeKeyValue(TomlWriter w, String key, Object value, BeanPropertyMeta pMeta) throws SerializeException {
		value = getOptionalValue(value);
		ClassMeta<?> cMeta;
		if (pMeta != null)
			cMeta = getOptionalType((ClassMeta<?>) pMeta.getBeanInfo());
		else if (value != null)
			cMeta = getClassMetaForObject(value);
		else
			cMeta = object();
		ClassMeta<?> aType = value == null ? cMeta : getClassMetaForObject(value, cMeta);

		// Apply swap.  Without a swap the declared type is passed through so the bean type marker
		// (and its type-property name) can be resolved against it.
		var declaredType = cMeta;
		var swap = aType.getSwap(this);
		if (nn(swap)) {
			declaredType = null;
			value = swap(swap, value);
			aType = swap.getSwapClassMeta(this);
			if (aType.isObject())
				aType = getClassMetaForObject(value);
		}

		if (value == null && !isKeepNullProperties())
			return;

		writeKey(w, key);
		w.w(" = ");
		if (value == null)
			w.stringValue(ctx.getNullValue());
		else
			writeValue(w, value, declaredType == null ? aType : declaredType, pMeta);
		w.w('\n');
	}

	private static void writeKey(TomlWriter w, String key) {
		if (w.isBareKey(key))
			w.bareKey(key);
		else
			w.quotedKey(key);
	}

	private void writeValue(TomlWriter w, Object value, ClassMeta<?> aType, BeanPropertyMeta pMeta) throws SerializeException {
		value = getOptionalValue(value);
		aType = getOptionalType(aType);
		if (value == null) {
			w.stringValue(ctx.getNullValue());
			return;
		}
		// Resolve to the runtime type and apply any registered swap.  Required for collection/array
		// elements that arrive here without having gone through writeKeyValue's swap step (e.g.
		// List<Locale> elements where the bean-property swap is on the List, not on Locale).
		// Without this, Locale list-elements wire as Locale.toString() ("en_US") regardless of
		// the configured LocaleFormat, breaking BCP_47 round-trips on the parser side.
		var declaredType = aType;
		var rType = getClassMetaForObject(value, aType);
		var typeName = rType.isBean() ? getBeanTypeName(this, declaredType, rType, pMeta) : null;
		var swap = rType.getSwap(this);
		if (nn(swap)) {
			typeName = null;
			value = swap(swap, value);
			rType = swap.getSwapClassMeta(this);
			if (rType.isObject())
				rType = getClassMetaForObject(value);
		}
		// Always dispatch on the runtime type: the declared/hinted type is often erased (e.g. Object for
		// the elements of a List<Integer> whose runtime class is a raw List).
		aType = rType;
		if (value == null) {
			w.stringValue(ctx.getNullValue());
			return;
		}
		// A bean or map in value position (after '=' or inside an array) can only be an inline table.
		if (aType.isBean()) {
			writeInlineTable(w, toBeanMap(value), typeName, declaredType);
		} else if (aType.isMap()) {
			writeInlineTable(w, (Map<?,?>)value);
		} else if (aType.isNumber()) {
			if (value instanceof BigDecimal value2)
				w.w(value2.toString());
			else if (value instanceof BigInteger value2)
				w.w(value2.toString());
			else if (value instanceof Float || value instanceof Double)
				w.floatValue(((Number)value).doubleValue());
			else if (value instanceof BigDecimal bd)
				w.w(bd.toPlainString());
			else if (value instanceof BigInteger bi)
				w.w(bi.toString());
			else
				w.integerValue(((Number)value).longValue());
		} else if (aType.isBoolean()) {
			w.booleanValue((Boolean)value);
		} else if (aType.isEnum()) {
			w.stringValue(((Enum<?>)value).name());
		} else if (aType.isDate()) {
			w.w(writeDate((Date)value, aType));
		} else if (aType.isCalendar()) {
			w.w(writeCalendar(value, aType));
		} else if (aType.isTemporal()) {
			Class<?> inner = aType.inner();
			if (inner == Year.class || inner == YearMonth.class)
				w.stringValue(writeTemporal((TemporalAccessor)value, aType));
			else
				w.w(writeTemporal((TemporalAccessor)value, aType));
		} else if (aType.isDuration()) {
			w.stringValue(writeDuration((Duration)value));
		} else if (aType.isPeriod()) {
			w.stringValue(writePeriod((Period)value));
		} else if (value.getClass().isArray()) {
			// Generalized fallback: when aType arrives erased — most commonly
			// because the value is a typed List<T[]> bean-property element and the parent List's
			// elementType resolved to Object (getClassMetaForObject(value, cMeta) ignores the
			// cMeta hint when value != null and returns the raw runtime ArrayList ClassMeta) —
			// the isCollection/isArray dispatch below doesn't fire and the value would otherwise
			// stringify via Object.toString() ("[B@<hash>", "[I@<hash>", …).  Detect the array
			// shape from the runtime class and emit a TOML inline-array, recursing on each
			// (boxed) element through writeValue so the per-element wire form (integer / float
			// / bool / string) follows the standard dispatch.  Subsumes the byte[]-only fix that
			// originally landed for the BinaryFormat.NOT_SET round-trip and extends it to
			// int[]/long[]/short[]/float[]/double[]/boolean[]/char[]/String[]/Object[] (and any
			// nested array shape via the recursive writeValue step).  At configured (non-NOT_SET)
			// binary formats the per-property BinarySwap has already fired in writeKeyValue's
			// swap step, so byte[] values reach this branch only at NOT_SET — a no-op for the
			// configured-format paths.  Array.get auto-boxes primitive
			// elements, so a single runtime-typed loop covers every primitive component type.
			int len = Array.getLength(value);
			w.arrayStart();
			for (int i = 0; i < len; i++) {
				if (i > 0) w.w(", ");
				Object el = Array.get(value, i);
				if (el == null)
					w.stringValue(ctx.getNullValue());
				else
					writeValue(w, el, getClassMeta(value.getClass().getComponentType()), null);
			}
			w.arrayEnd();
		} else if (aType.isCollection() || aType.isArray()) {
			Collection<?> c = aType.isArray() ? toList(aType.inner(), value) : (Collection<?>)value;
			ClassMeta<?> elType = aType.getElementType();
			// Beans/maps become inline tables inside the array; nested collections become nested arrays.
			w.arrayStart();
			boolean first = true;
			for (Object el : c) {
				if (!first) w.w(", ");
				first = false;
				if (el == null)
					w.stringValue(ctx.getNullValue());
				else
					writeValue(w, el, elType, null);
			}
			w.arrayEnd();
		} else {
			w.stringValue(toString(value));
		}
	}

	private void writeValue(TomlWriter w, Object value, ClassMeta<?> aType) throws SerializeException {
		writeValue(w, value, aType, null);
	}

	private void writeInlineTable(TomlWriter w, BeanMap<?> bm, String typeName, ClassMeta<?> declaredType) throws SerializeException {
		var entered = push2(null, bm.getBean(), getClassMetaForObject(bm.getBean()));
		try {
			if (nn(entered)) {
				writeInlineTable0(w, bm, typeName, declaredType);
			} else {
				// Ignored recursion or depth exceeded: still emit a valid (empty) inline table.
				w.inlineTableStart();
				w.inlineTableEnd();
			}
		} finally {
			pop();
		}
	}

	private void writeInlineTable0(TomlWriter w, BeanMap<?> bm, String typeName, ClassMeta<?> declaredType) throws SerializeException {
		w.inlineTableStart();
		boolean[] first = {true};
		if (nn(typeName)) {
			first[0] = false;
			writeKey(w, getBeanTypePropertyName(getClassMetaForObject(bm.getBean())));
			w.w(" = ");
			w.stringValue(typeName);
		}
		Predicate<Object> checkNull = x -> isKeepNullProperties() || nn(x);
		// Collect first: exceptions thrown inside the forEachValue action are swallowed and retried as a null value.
		List<Map.Entry<BeanPropertyMeta,Object>> entries = l();
		bm.forEachValue(checkNull, (pm, k, v, th) -> {
			if (getOptionalValue(v) == null && !isKeepNullProperties())
				return;
			entries.add(new AbstractMap.SimpleEntry<>(pm, v));
		});
		for (var e : entries) {
			var pm = e.getKey();
			var v = e.getValue();
			// A recursive or too-deep value writes nothing, so omit the whole key to keep the inline table valid.
			if (isOmittedByTraversal(pm.getName(), v))
				continue;
			if (!first[0]) w.w(", ");
			first[0] = false;
			writeKey(w, pm.getName());
			w.w(" = ");
			writeValue(w, v, (ClassMeta<?>) pm.getBeanInfo(), pm);
		}
		w.inlineTableEnd();
	}

	private boolean isOmittedByTraversal(String key, Object value) throws SerializeException {
		if (value == null)
			return false;
		try {
			return willRecurse(key, value, getClassMetaForObject(value)) || willExceedDepth();
		} catch (MarshallingRecursionException e) {
			throw new SerializeException(e);
		}
	}

	private void writeInlineTable(TomlWriter w, Map<?,?> map) throws SerializeException {
		w.inlineTableStart();
		boolean[] first = {true};
		Predicate<Object> checkNull = x -> isKeepNullProperties() || nn(x);
		forEachEntry(map, e -> {
			Object v = getOptionalValue(e.getValue());
			if (!checkNull.test(v))
				return;
			if (!first[0]) w.w(", ");
			first[0] = false;
			writeKey(w, e.getKey() == null ? "null" : toString(e.getKey()));
			w.w(" = ");
			writeValue(w, v, object(), null);
		});
		w.inlineTableEnd();
	}

	/**
	 * Returns the elements of a collection/array value if it is "table-worthy" (non-empty with every element a
	 * non-null bean or map, so it can be written as a TOML array of tables), otherwise an empty list.
	 */
	private List<Object> tableElements(Object value) throws SerializeException {
		List<Object> l;
		if (value instanceof Collection<?> c)
			l = new ArrayList<>(c);
		else if (value != null && value.getClass().isArray() && !value.getClass().getComponentType().isPrimitive())
			l = l((Object[])value);
		else
			return Collections.emptyList();
		if (l.isEmpty())
			return l;
		for (Object el : l) {
			if (el instanceof Map)
				continue;
			if (el == null || !getClassMetaForObject(el).isBean())
				return Collections.emptyList();
		}
		return l;
	}

	private void writeMapAsTable(TomlWriter w, String path, Map<?,?> map, ClassMeta<?> type) throws SerializeException {
		Predicate<Object> checkNull = x -> isKeepNullProperties() || nn(x);
		forEachEntry(map, e -> {
			String k = e.getKey() == null ? "null" : toString(e.getKey());
			Object v = getOptionalValue(e.getValue());
			if (!checkNull.test(v))
				return;
			writeMapEntry(w, path.isEmpty() ? w.pathSegment(k) : path + "." + w.pathSegment(k), k, v, type);
		});
	}

	/**
	 * Writes a single raw-map entry, recursing into a nested {@code [table]}/{@code [[array-of-tables]]}
	 * when the value is itself a {@link Map} or a {@link Collection} of Map/bean elements -- mirroring
	 * {@link #writeBean}'s complex pass, but for raw Map values, where there's no declared bean-property
	 * generic type to consult, so table-worthiness is determined from the actual runtime elements
	 * instead (unlike a bean property, a raw Map value's Collection entries never carry element-type
	 * info to fall back on).
	 */
	private void writeMapEntry(TomlWriter w, String tablePath, String key, Object value, ClassMeta<?> hint) throws SerializeException {
		if (value instanceof Map<?,?> v2) {
			w.blankLine();
			w.tableHeader(tablePath);
			writeMapAsTable(w, tablePath, v2, getClassMetaForObject(value, hint));
		} else if (! tableElements(value).isEmpty()) {
			for (Object item : tableElements(value)) {
				w.blankLine();
				w.arrayOfTablesHeader(tablePath);
				if (item instanceof Map<?,?> im)
					writeMapAsTable(w, tablePath, im, getClassMetaForObject(item));
				else
					writeBean(w, toBeanMap(item), tablePath);
			}
		} else {
			writeKeyValue(w, key, value, null);
		}
	}

	private void writeArray(TomlWriter w, Collection<?> c, ClassMeta<?> type) throws SerializeException {
		ClassMeta<?> elType = type.getElementType();
		w.arrayStart();
		boolean first = true;
		for (Object el : c) {
			if (!first) w.w(", ");
			first = false;
			writeValue(w, el, elType);
		}
		w.arrayEnd();
	}

	private boolean isSimpleOrInlineTable(ClassMeta<?> aType, Object value, BeanPropertyMeta pMeta) throws SerializeException {
		if (aType.isBean()) {
			BeanMap<?> bm = toBeanMap(value);
			return shouldUseInlineTable(bm);
		}
		if (aType.isCollectionOrArray())
			return tableElements(value).isEmpty();
		return !aType.isMap();
	}

	private boolean shouldUseInlineTable(BeanMap<?> bm) {
		if (!ctx.useInlineTables)
			return false;
		int count = 0;
		for (BeanPropertyMeta p : bm.getMeta().getProperties().values()) {
			if (!p.isWriteOnly()) {
				ClassMeta<?> cm = (ClassMeta<?>) p.getBeanInfo();
				if (cm.isBean() || cm.isMap() || (cm.isCollectionOrArray() && cm.getElementType().isBean()))
					return false;
				count++;
				if (count > ctx.inlineTableThreshold)
					return false;
			}
		}
		return count <= ctx.inlineTableThreshold;
	}
}
