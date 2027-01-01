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
package org.apache.juneau.marshall.parquet;

import static org.apache.juneau.commons.utils.Shorts.*;
import static org.apache.juneau.marshall.parquet.ParquetSchemaElement.*;

import java.time.*;
import java.util.*;
import java.util.stream.*;

import org.apache.juneau.commons.bean.*;
import org.apache.juneau.commons.reflect.*;
import org.apache.juneau.marshall.*;
import org.apache.juneau.marshall.serializer.*;

/**
 * Builds Parquet schema (list of SchemaElement) from Juneau bean ClassMeta.
 *
 * <p>
 * Maps Java types to Parquet physical and logical types per the
 * <a class="doclink" href="https://parquet.apache.org/docs/file-format/">Parquet specification</a>.
 */
@SuppressWarnings({
	"java:S1192", // Duplicated "value" is Parquet Optional key; constant would obscure schema mapping
	"java:S3776" // addLeafSchema() and addBeanSchema() map every Java type to a Parquet physical/logical type in one pass; splitting them would obscure the mapping
})
public final class ParquetSchemaBuilder {

	private final MarshallingContext marshallingContext;
	private final boolean writeDatesAsTimestamp;
	private final ParquetCycleHandling cycleHandling;
	private final int maxRecursionDepth;
	private final boolean nativeLogicalTypes;
	private MarshallingSession session;

	/** Fixed scale/precision for INT64-backed native DECIMAL emission. 9 fractional digits, 18 total. */
	static final int DECIMAL_SCALE = 9;
	static final int DECIMAL_PRECISION = 18;

	/**
	 * Constructor.
	 *
	 * @param marshallingContext The bean context for type resolution.
	 * @param writeDatesAsTimestamp If true, Date/Calendar/Temporal map to INT64+TIMESTAMP_MILLIS; else to BYTE_ARRAY+STRING.
	 * @param cycleHandling How to handle structural cycles when building schema.
	 */
	public ParquetSchemaBuilder(MarshallingContext marshallingContext, boolean writeDatesAsTimestamp, ParquetCycleHandling cycleHandling) {
		this(marshallingContext, writeDatesAsTimestamp, cycleHandling, 5, false);
	}

	/**
	 * Constructor.
	 *
	 * @param marshallingContext The bean context for type resolution.
	 * @param writeDatesAsTimestamp If true, Date/Calendar/Temporal map to INT64+TIMESTAMP_MILLIS; else to BYTE_ARRAY+STRING.
	 * @param cycleHandling How to handle structural cycles when building schema.
	 * @param maxRecursionDepth Maximum expansion depth for self-referential bean types.
	 */
	public ParquetSchemaBuilder(MarshallingContext marshallingContext, boolean writeDatesAsTimestamp, ParquetCycleHandling cycleHandling, int maxRecursionDepth) {
		this(marshallingContext, writeDatesAsTimestamp, cycleHandling, maxRecursionDepth, false);
	}

	/**
	 * Constructor.
	 *
	 * @param marshallingContext The bean context for type resolution.
	 * @param writeDatesAsTimestamp If true, Date/Calendar/Temporal map to INT64+TIMESTAMP_MILLIS; else to BYTE_ARRAY+STRING.
	 * @param cycleHandling How to handle structural cycles when building schema.
	 * @param maxRecursionDepth Maximum expansion depth for self-referential bean types.
	 * @param nativeLogicalTypes If true, emit binary-native DECIMAL/DATE/TIME/TIMESTAMP-micros logical types
	 * 	instead of the default string / TIMESTAMP-millis normalization (native logical types).
	 */
	public ParquetSchemaBuilder(MarshallingContext marshallingContext, boolean writeDatesAsTimestamp, ParquetCycleHandling cycleHandling, int maxRecursionDepth, boolean nativeLogicalTypes) {
		this.marshallingContext = marshallingContext;
		this.writeDatesAsTimestamp = writeDatesAsTimestamp;
		this.cycleHandling = or(cycleHandling, ParquetCycleHandling.NULL);
		this.maxRecursionDepth = Math.max(1, maxRecursionDepth);
		this.nativeLogicalTypes = nativeLogicalTypes;
	}

	/**
	 * Sets the session used to resolve class-level swaps (e.g. a {@link org.apache.juneau.marshall.swap.spi.StringSwap}
	 * on a bean type), so a swapped bean type gets the column layout of its swapped form instead of its bean properties.
	 *
	 * @param session The session.  Can be <jk>null</jk> (swaps are not resolved).
	 * @return This object.
	 */
	ParquetSchemaBuilder session(MarshallingSession session) {
		this.session = session;
		return this;
	}

	/**
	 * Builds the Parquet schema for the given bean class.
	 *
	 * @param cm The bean class metadata.
	 * @return The depth-first list of schema elements (root first).
	 */
	public List<ParquetSchemaElement> buildSchema(ClassMeta<?> cm) {
		return buildSchema(cm, null);
	}

	/**
	 * Builds the Parquet schema, using a sample bean to resolve collection element types when generics are erased.
	 *
	 * @param cm The bean class metadata.
	 * @param sampleBean Optional sample instance; when provided, collection element types are resolved from actual values.
	 * @return The depth-first list of schema elements (root first).
	 */
	public List<ParquetSchemaElement> buildSchema(ClassMeta<?> cm, Object sampleBean) {
		var elements = new ArrayList<ParquetSchemaElement>();
		var typesInProgress = new HashMap<Class<?>,Integer>();
		addSchemaElements(elements, cm, "root", null, true, sampleBean, typesInProgress);
		return elements;
	}

	/**
	 * Builds one row schema that covers rows of several bean types, each row carrying its bean type name.
	 *
	 * <p>
	 * The schema is an optional string column named <c>typeColumn</c>, followed by the union of the columns of every
	 * row type.  Every column is optional, so a row leaves the columns of the other types null.  Two types may share
	 * a column name only when the column is the same in both.
	 *
	 * @param typeColumn The name of the bean type column.
	 * @param types The row types, each one distinct.
	 * @param samples One sample row for each type, in the same order as the types.
	 * @return The depth-first list of schema elements (root first).
	 * @throws SerializeException If two types declare a column of the same name that differs, or a type has a column named like the type column.
	 */
	List<ParquetSchemaElement> buildUnionSchema(String typeColumn, List<ClassMeta<?>> types, List<Object> samples) throws SerializeException {
		var blocks = new LinkedHashMap<String,List<ParquetSchemaElement>>();
		var owners = new HashMap<String,ClassMeta<?>>();
		ParquetSchemaElement root = null;
		for (var i = 0; i < types.size(); i++) {
			var schema = buildSchema(types.get(i), samples.get(i));
			if (root == null)
				root = schema.get(0);
			var at = 1;
			for (var c = 0; c < schema.get(0).numChildren; c++) {
				var end = subtreeEnd(schema, at);
				var block = schema.subList(at, end);
				var name = block.get(0).name;
				at = end;
				if (eq(name, typeColumn))
					throw new SerializeException("Parquet cannot write '%s' with a bean type column: the type column '%s' is also a property of that type.", types.get(i).inner().getName(), typeColumn);
				var existing = blocks.get(name);
				if (existing == null) {
					blocks.put(name, block);
					owners.put(name, types.get(i));
				} else if (! sameBlock(existing, block)) {
					throw new SerializeException("Parquet cannot write rows of '%s' and '%s' together: column '%s' is declared differently in the two types.", owners.get(name).inner().getName(), types.get(i).inner().getName(), name);
				}
			}
		}
		var result = new ArrayList<ParquetSchemaElement>();
		result.add(new ParquetSchemaElement(root.name, null, null, null, blocks.size() + 1, null, null, null, null, root.path));
		result.add(new ParquetSchemaElement(typeColumn, TYPE_BYTE_ARRAY, null, OPTIONAL, null, CONVERTED_UTF8, LOGICAL_TYPE_STRING, null, null, root.path + "." + typeColumn));
		blocks.values().forEach(result::addAll);
		return result;
	}

	/** Name of the optional boolean column that marks a row as a null element of a list of beans. */
	static final String NULL_ROW_COLUMN = "_null";

	/**
	 * Returns the schema with an optional boolean column added that marks a row as a null element.
	 *
	 * <p>
	 * A null element of a list of beans leaves every bean column null, exactly as a bean whose properties are all null does,
	 * so the marker is what tells the two apart when the file is read.
	 *
	 * @param schema The depth-first list of schema elements (root first).
	 * @return A new schema list that ends with the marker column.
	 * @throws SerializeException If a column of the schema already has the name of the marker column.
	 */
	static List<ParquetSchemaElement> withNullRowColumn(List<ParquetSchemaElement> schema) throws SerializeException {
		var root = schema.get(0);
		var path = root.path + "." + NULL_ROW_COLUMN;
		for (var e : schema)
			if (eq(e.path, path))
				throw new SerializeException("Parquet cannot write null list elements when a bean has a column named '%s'.", NULL_ROW_COLUMN);
		var result = new ArrayList<ParquetSchemaElement>(schema);
		result.set(0, new ParquetSchemaElement(root.name, null, null, null, root.numChildren + 1, null, null, null, null, root.path));
		result.add(new ParquetSchemaElement(NULL_ROW_COLUMN, TYPE_BOOLEAN, null, OPTIONAL, null, null, null, null, null, path));
		return result;
	}

	/** Returns the index just past the element at <c>at</c> and all of its descendants. */
	private static int subtreeEnd(List<ParquetSchemaElement> schema, int at) {
		var n = schema.get(at).numChildren;
		var end = at + 1;
		for (var i = 0; n != null && i < n; i++)
			end = subtreeEnd(schema, end);
		return end;
	}

	private static boolean sameBlock(List<ParquetSchemaElement> a, List<ParquetSchemaElement> b) {
		if (a.size() != b.size())
			return false;
		for (var i = 0; i < a.size(); i++) {
			var x = a.get(i);
			var y = b.get(i);
			if (! (eq(x.name, y.name) && eq(x.type, y.type) && eq(x.typeLength, y.typeLength) && eq(x.repetitionType, y.repetitionType)
				&& eq(x.numChildren, y.numChildren) && eq(x.convertedType, y.convertedType) && eq(x.logicalType, y.logicalType)
				&& eq(x.scale, y.scale) && eq(x.precision, y.precision) && eq(x.path, y.path)))
				return false;
		}
		return true;
	}

	/**
	 * Builds the Parquet schema for a Map root (single row, columns from map keys).
	 *
	 * @param map The map instance (keys become column names).
	 * @return The depth-first list of schema elements (root first).
	 */
	public List<ParquetSchemaElement> buildSchemaFromMap(Map<?,?> map) {
		var elements = new ArrayList<ParquetSchemaElement>();
		var keys = map.keySet().stream()
			.filter(String.class::isInstance)
			.map(k -> (String) k)
			.sorted()
			.toList();
		elements.add(new ParquetSchemaElement(
			"root",
			null,
			null,
			null,
			keys.size(),
			null,
			null,
			null,
			null,
			null));
		var typesInProgress = new HashMap<Class<?>,Integer>();
		for (var key : keys) {
			var val = map.get(key);
			Class<?> valClass = val != null ? val.getClass() : Object.class;
			var cm = marshallingContext.getClassMeta(valClass);
			addSchemaElements(elements, cm, key, "root", false, val, typesInProgress);
		}
		return elements;
	}

	/**
	 * Builds the Parquet schema for a Map root with non-String keys (flat list-of-pairs: root.key, root.value).
	 *
	 * <p>
	 * Each map entry becomes one Parquet row. Keys and values use native Parquet types.
	 *
	 * @param keySample Sample key for type inference.
	 * @param valueSample Sample value for type inference.
	 * @return The depth-first list of schema elements (root first).
	 */
	public List<ParquetSchemaElement> buildSchemaForKeyValuePairs(Object keySample, Object valueSample) {
		var elements = new ArrayList<ParquetSchemaElement>();
		var typesInProgress = new HashMap<Class<?>,Integer>();
		Class<?> keyClass = keySample != null ? keySample.getClass() : Object.class;
		Class<?> valueClass = valueSample != null ? valueSample.getClass() : Object.class;
		var keyCm = marshallingContext.getClassMeta(keyClass);
		var valueCm = marshallingContext.getClassMeta(valueClass);
		elements.add(new ParquetSchemaElement("root", null, null, null, 2, null, null, null, null, null));
		// The writer stores keys other than numbers, booleans and strings (dates, calendars, temporals, enums) as text.
		if (keyCm.isNumber() || keyCm.isBoolean() || keyCm.isAssignableTo(CharSequence.class))
			addSchemaElements(elements, keyCm, "key", "root", false, null, typesInProgress);
		else
			elements.add(new ParquetSchemaElement("key", TYPE_BYTE_ARRAY, null, OPTIONAL, null, CONVERTED_UTF8, LOGICAL_TYPE_STRING, null, null, "root.key"));
		addSchemaElements(elements, valueCm, "value", "root", false, null, typesInProgress);
		return elements;
	}

	/**
	 * Returns the class meta describing how a bean type is written when it has a class-level swap to a scalar
	 * (e.g. a bean swapped to a String), or the type itself otherwise.
	 *
	 * <p>
	 * Swaps to a structure (bean, map, collection, array) or to <c>Object</c> keep the bean's own column layout.
	 */
	private ClassMeta<?> resolveSwappedBean(ClassMeta<?> cm) {
		if (session == null || !cm.isBean())
			return cm;
		var swap = cm.getSwap(session);
		if (swap == null)
			return cm;
		var swapped = swap.getSwapClassMeta(session);
		return isScalarForm(swapped) ? swapped : cm;
	}

	/**
	 * Returns the swapped bean type when a non-structured class (e.g. a value object) has a class-level swap to a
	 * bean, since the swapped bean's properties are what get written; otherwise returns the type itself.
	 */
	private ClassMeta<?> resolveSwapToBean(ClassMeta<?> cm) {
		if (session == null || ! isScalarForm(cm))
			return cm;
		var swap = cm.getSwap(session);
		if (swap == null)
			return cm;
		var swapped = swap.getSwapClassMeta(session);
		return swapped.isBean() ? swapped : cm;
	}

	/** Returns <jk>true</jk> if the class meta is a scalar form (string, number, boolean, etc.) and not a structure or <c>Object</c>. */
	static boolean isScalarForm(ClassMeta<?> cm) {
		return !(cm.isObject() || cm.isBean() || cm.isMap() || cm.isCollection() || cm.isArray() || cm.isOptional());
	}

	private void addSchemaElements(List<ParquetSchemaElement> elements, ClassMeta<?> cm, String name, String parentPath, boolean isRoot, Object sampleBean, Map<Class<?>,Integer> typesInProgress) {
		cm = resolveSwappedBean(cm);
		cm = resolveSwapToBean(cm);
		if (cm.isOptional()) {
			addOptionalSchema(elements, cm, name, parentPath, isRoot, sampleBean, typesInProgress);
		} else if (cm.isBean()) {
			addBeanSchema(elements, cm, name, parentPath, isRoot, sampleBean, typesInProgress);
		} else if (cm.isByteArray()) {
			addLeafSchema(elements, cm, name, parentPath, isRoot);
		} else if (cm.isCollection() || cm.isArray()) {
			addListSchema(elements, cm, name, parentPath, isRoot, sampleBean, typesInProgress);
		} else if (cm.isMap()) {
			addMapSchema(elements, cm, name, parentPath, isRoot, typesInProgress);
		} else {
			addLeafSchema(elements, cm, name, parentPath, isRoot);
		}
	}

	/** Optional&lt;X&gt; → optional group with "value" child of type X (2.2). */
	/** The number of Optional layers currently being expanded below a list element. */
	private int optionalsInListElements;

	private void addOptionalSchema(List<ParquetSchemaElement> elements, ClassMeta<?> cm, String name, String parentPath, boolean isRoot, Object sampleBean, Map<Class<?>,Integer> typesInProgress) {
		var et = cm.getElementType();
		Object innerSample = sampleBean instanceof Optional<?> sampleBean2 ? sampleBean2.orElse(null) : sampleBean;
		var optPath = parentPath != null ? parentPath + "." + name : name;
		elements.add(new ParquetSchemaElement(name, null, null, isRoot ? null : OPTIONAL, 1, null, null, null, null, optPath));
		// A map below an Optional held by a list element would read back wrapped in its own value group, so it is rejected.
		var inListElement = optPath.contains(".list.element");
		if (inListElement)
			optionalsInListElements++;
		try {
			addSchemaElements(elements, et, "value", optPath, false, innerSample, typesInProgress);
		} finally {
			if (inListElement)
				optionalsInListElements--;
		}
	}

	private void addBeanSchema(List<ParquetSchemaElement> elements, ClassMeta<?> cm, String name, String parentPath, boolean isRoot, Object sampleBean, Map<Class<?>,Integer> typesInProgress) {
		var bm = cm.getBeanMeta();
		var beanClass = cm.inner();
		// Recursion reached here indirectly (e.g. through Optional/collection of the same type) at the depth
		// limit: keep the legacy String back-reference placeholder so the enclosing group's child count stays
		// consistent.  Direct bean-property recursion is handled by the per-property filter below (truncated
		// by omission, which round-trips as null).
		if (typesInProgress.getOrDefault(beanClass, 0) >= maxRecursionDepth) {
			if (cycleHandling == ParquetCycleHandling.THROW) {
				var path = parentPath + "." + name;
				throw new SerializeException("Cyclic type reference at '%s' (type '%s'). Use @ParentProperty to exclude back-references or set cycleHandling(NULL).", path, beanClass.getName());
			}
			addLeafSchema(elements, marshallingContext.getClassMeta(String.class), name, parentPath, isRoot);
			return;
		}
		typesInProgress.merge(beanClass, 1, Integer::sum);
		try {
			var ap = marshallingContext.getAnnotationProvider();
			var props = bm.getProperties().values().stream()
				.filter(BeanPropertyMeta::canRead)
				.filter(p -> !isParentProperty(ap, p))
				.toList();
			var childParentPath = parentPath != null ? parentPath + "." + name : name;
			// Resolve each property (incl. Object->sample inference) and drop direct recursive bean properties
			// that would exceed the depth limit.  Omitting them keeps the schema acyclic; on read the
			// missing column reconstructs as null (documented-lossy beyond the limit) instead of a toString.
			var entries = new ArrayList<ResolvedProp>();
			for (var p : props) {
				Object childSample = null;
				if (sampleBean instanceof Map<?,?> sampleBean2)
					childSample = sampleBean2.get(p.getName());
				ClassMeta<?> propCm = (ClassMeta<?>) p.getBeanInfo();
				// Native logical types: a java.time temporal property carries a swap, so its
				// resolved ClassMeta is an Object/String surrogate that hides the concrete type.  Recover the
				// declared field/getter type so the DATE/TIME/TIMESTAMP-micros leaf branches can fire.  Only
				// overrides when the declared type is one of the native logical types we emit.
				if (nativeLogicalTypes) {
					var declared = declaredNativeType(p);
					if (declared != null)
						propCm = marshallingContext.getClassMeta(declared);
				}
				// A boxed Float/Double property can carry a float-format swap whose swap type is Object; the
				// binary writer receives the native value, so recover the declared type to keep a FLOAT/DOUBLE column.
				if (propCm != null && propCm.isObject()) {
					var declaredFloat = declaredBoxedFloatType(p);
					if (declaredFloat != null)
						propCm = marshallingContext.getClassMeta(declaredFloat);
				}
				// When property type is Object, infer from sample so Map/Collection get proper schema (2.2)
				if ((propCm == null || propCm.isObject()) && childSample != null) // HTT: propCm is non-null (getBeanInfo always non-null for bean properties)
					propCm = marshallingContext.getClassMeta(childSample.getClass());
				// When property type is the abstract Number, re-type from a concrete numeric sample so
				// the column uses the actual physical width (INT32/INT64/DOUBLE) and fractional values survive
				// (INT64 number default).  Only fires when the sample is itself a Number — a swapped property whose raw sample
				// is non-numeric stays on the lossless INT64 default.
				else if (propCm != null && propCm.is(Number.class) && childSample instanceof Number) // HTT: propCm is non-null (same invariant as above)
					propCm = marshallingContext.getClassMeta(childSample.getClass());
				if (propCm != null && propCm.isBean() && typesInProgress.getOrDefault(propCm.inner(), 0) >= maxRecursionDepth) { // HTT: propCm is non-null
					if (cycleHandling == ParquetCycleHandling.THROW)
						throw new SerializeException("Cyclic type reference at '%s.%s' (type '%s'). Use @ParentProperty to exclude back-references or set cycleHandling(NULL).", childParentPath, p.getName(), propCm.inner().getName());
					continue;
				}
				entries.add(new ResolvedProp(p.getName(), propCm, childSample));
			}
			elements.add(new ParquetSchemaElement(
				name,
				null,
				null,
				isRoot ? null : OPTIONAL,
				entries.size(),
				null,
				null,
				null,
				null,
				childParentPath));
			for (var e : entries)
				addSchemaElements(elements, e.cm, e.name, childParentPath, false, e.sample, typesInProgress);
		} finally {
			typesInProgress.merge(beanClass, -1, (a, b) -> a + b == 0 ? null : a + b);
		}
	}

	private record ResolvedProp(String name, ClassMeta<?> cm, Object sample) {}

	/**
	 * Returns the property's declared field/getter class when it is a binary-native logical type
	 * (java.time temporal, {@link java.math.BigDecimal}, or {@link java.math.BigInteger}); otherwise
	 * <jk>null</jk>.  Used to look past a registered swap whose resolved ClassMeta hides the concrete
	 * type, so the native logical-type leaf branches in {@link #addLeafSchema} can fire.
	 */
	private static Class<?> declaredNativeType(BeanPropertyMeta p) {
		// Resolve the declared class from the field (preferred) or, for getter-only properties, the getter.
		var f = p.getField();
		Class<?> c = f != null ? f.getFieldType().inner() : p.getGetter().getReturnType().inner();
		if (c == LocalDate.class || c == LocalTime.class || c == OffsetTime.class
			|| c == java.math.BigDecimal.class || c == java.math.BigInteger.class
			|| Date.class.isAssignableFrom(c) || Calendar.class.isAssignableFrom(c)
			|| java.time.temporal.Temporal.class.isAssignableFrom(c))
			return c;
		return null;
	}

	/** Returns the property's declared class when it is a boxed {@link Float} or {@link Double}; otherwise <jk>null</jk>. */
	private static Class<?> declaredBoxedFloatType(BeanPropertyMeta p) {
		var f = p.getField();
		var g = p.getGetter();
		Class<?> c = null;
		if (f != null)
			c = f.getFieldType().inner();
		else if (g != null)
			c = g.getReturnType().inner();
		return c == Float.class || c == Double.class ? c : null;
	}

	private static boolean isParentProperty(AnnotationProvider ap, BeanPropertyMeta p) {
		var g = p.getGetter();
		if (g != null && ap.has(ParentProperty.class, g))
			return true;
		var s = p.getSetter();
		if (s != null && ap.has(ParentProperty.class, s))
			return true;
		var f = p.getField();
		return f != null && ap.has(ParentProperty.class, f);
	}

	private void addListSchema(List<ParquetSchemaElement> elements, ClassMeta<?> cm, String name, String parentPath, boolean isRoot, Object sampleBean, Map<Class<?>,Integer> typesInProgress) {
		var et = cm.getElementType();
		// Resolve element type from sample when generics are erased (et is Object) for proper list-of-bean
		// expansion into leaf columns (e.g. members.list.element.name, members.list.element.age)
		var sampleCollection = extractSampleCollection(sampleBean);
		// A declared map element type with a known value type keeps its generics; the runtime class would erase them.
		var declaredTypedMap = et.isMap() && neq(et.getValueType(), marshallingContext.getClassMeta(Object.class));
		if (ine(sampleCollection) && ! declaredTypedMap) {
			var first = sampleCollection.iterator().next();
			if (first != null)
				et = marshallingContext.getClassMeta(first.getClass());
		}
		var listPath = parentPath != null ? parentPath + "." + name : name;
		elements.add(new ParquetSchemaElement(name, null, null, isRoot ? null : OPTIONAL, 1, CONVERTED_LIST, null, null, null, null));
		elements.add(new ParquetSchemaElement("list", null, null, REPEATED, 1, null, null, null, null, null));
		Object elementSample = null;
		if (ine(sampleCollection))
			elementSample = sampleCollection.iterator().next();
		addSchemaElements(elements, et, "element", listPath + ".list", false, elementSample, typesInProgress);
	}

	private static Collection<?> extractSampleCollection(Object sampleBean) {
		if (sampleBean instanceof Collection<?> sampleBean2)
			return sampleBean2;
		return Collections.emptyList();
	}

	private void addMapSchema(List<ParquetSchemaElement> elements, ClassMeta<?> cm, String name, String parentPath, boolean isRoot, Map<Class<?>,Integer> typesInProgress) {
		var vt = cm.getValueType();
		// Parquet MAP stores keys as STRING; non-String keys (e.g. Enum) are serialized via toString/name()
		// vt is null for BeanMap-category classes (cat has both MAP and BEANMAP set, which suppresses the
		// key/value type resolution in ClassMeta.findKeyValueTypes()) -- genuinely reachable, not dead code.
		if (vt == null)
			vt = marshallingContext.getClassMeta(Object.class);
		var mapPath = parentPath != null ? parentPath + "." + name : name;
		// A map value that is itself a repeated column (collection or array, other than byte[]) needs two repetition
		// levels.  That layout is supported only for a list of scalars held by a direct property of the root bean;
		// anything else fails clearly instead of writing a file that cannot be read.
		var inner = vt;
		while (inner.isOptional())
			inner = inner.getElementType();
		if ((inner.isCollection() || (inner.isArray() && !inner.isByteArray())) && !isSupportedMapListValue(vt, parentPath))
			throw new SerializeException("Parquet does not support map values of collection or array type at '%s' unless the property is a map of lists of simple values. Wrap the values in a bean or use another format.", mapPath);
		// A map held by a list element needs two repetition levels.  That layout is supported only for one list level,
		// a single map level and a scalar value; anything else fails clearly instead of writing nulls.
		if (mapPath.contains(".list.element") && (optionalsInListElements > 0 || ! isSupportedListMap(mapPath, vt)))
			throw new SerializeException("Parquet does not support a map inside a list element at '%s' unless it is a single list of maps (or of beans with map properties) with simple values. Wrap the values in a bean or use another format.", mapPath);
		elements.add(new ParquetSchemaElement(name, null, null, isRoot ? null : OPTIONAL, 1, CONVERTED_MAP, null, null, null, null));
		elements.add(new ParquetSchemaElement("key_value", null, null, REPEATED, 2, null, null, null, null, null));
		elements.add(new ParquetSchemaElement("key", TYPE_BYTE_ARRAY, null, REQUIRED, null, CONVERTED_UTF8, LOGICAL_TYPE_STRING, null, null, mapPath + ".key_value.key"));
		addSchemaElements(elements, vt, "value", mapPath + ".key_value", false, null, typesInProgress);
	}

	/** A map held by a list element is supported with one list level, no enclosing map, and a scalar, byte array or untyped (stored as text) value. */
	private static boolean isSupportedListMap(String mapPath, ClassMeta<?> valueType) {
		var depth = 0;
		for (var idx = 0; (idx = mapPath.indexOf(".list.element", idx)) >= 0; idx += 13)
			depth++;
		return depth == 1 && ! mapPath.contains(".key_value.") && (isScalarForm(valueType) || valueType.isObject() || valueType.isByteArray());
	}

	/** A map value list is supported when it is a plain list of scalars (no Optional) under a direct property of the root bean. */
	private static boolean isSupportedMapListValue(ClassMeta<?> valueType, String parentPath) {
		if (!"root".equals(parentPath) || valueType.isOptional())
			return false;
		var et = valueType.getElementType();
		return et != null && isScalarForm(et) && !et.isByteArray();
	}

	private void addLeafSchema(List<ParquetSchemaElement> elements, ClassMeta<?> cm, String name, String parentPath, boolean isRoot) {
		int repetition = isRoot ? REQUIRED : OPTIONAL;
		String path = parentPath != null ? parentPath + "." + name : name;

		if (cm.isBoolean()) {
			elements.add(new ParquetSchemaElement(name, TYPE_BOOLEAN, null, repetition, null, null, null, null, null, path));
		} else if (cm.is(byte.class) || cm.is(Byte.class) || cm.is(short.class) || cm.is(Short.class) || cm.is(int.class) || cm.is(Integer.class)) {
			Integer ct;
			if (cm.is(byte.class) || cm.is(Byte.class))
				ct = CONVERTED_INT_8;
			else if (cm.is(short.class) || cm.is(Short.class))
				ct = CONVERTED_INT_16;
			else  // int/Integer — the only remaining type the enclosing guard admits.
				ct = CONVERTED_INT_32;
			elements.add(new ParquetSchemaElement(name, TYPE_INT32, null, repetition, null, ct, null, null, null, path));
		} else if (cm.is(Number.class)) {
			// A statically-typed Number leaf has no fixed physical width.  Mapping it to INT32 silently
			// truncates values above 2^31 (e.g. 5_000_000_000L -> 705032704).  Default to INT64, which
			// is lossless for every integral Number and keeps the wire value integral.  Integral matters for
			// round-trip correctness: an ObjectSwap whose swap type is exactly Number (e.g.
			// enum-as-ordinal) round-trips through String.valueOf(...), and "0" parses where "0.0" would not.
			// When a concrete runtime sample is available (addBeanSchema), the column is re-typed to the actual
			// subtype (INT32/INT64/DOUBLE) so fractional values are preserved too.  BigInteger/BigDecimal have
			// their own lossless string mappings and never reach this branch.
			elements.add(new ParquetSchemaElement(name, TYPE_INT64, null, repetition, null, CONVERTED_INT_64, null, null, null, path));
		} else if (cm.is(long.class) || cm.is(Long.class)) {
			elements.add(new ParquetSchemaElement(name, TYPE_INT64, null, repetition, null, CONVERTED_INT_64, null, null, null, path));
		} else if (cm.is(float.class) || cm.is(Float.class)) {
			elements.add(new ParquetSchemaElement(name, TYPE_FLOAT, null, repetition, null, null, null, null, null, path));
		} else if (cm.is(double.class) || cm.is(Double.class)) {
			elements.add(new ParquetSchemaElement(name, TYPE_DOUBLE, null, repetition, null, null, null, null, null, path));
		} else if (cm.isAssignableTo(CharSequence.class)) {  // String is a CharSequence, so this covers both.
			elements.add(new ParquetSchemaElement(name, TYPE_BYTE_ARRAY, null, repetition, null, CONVERTED_UTF8, LOGICAL_TYPE_STRING, null, null, path));
		} else if (cm.isEnum()) {
			elements.add(new ParquetSchemaElement(name, TYPE_BYTE_ARRAY, null, repetition, null, CONVERTED_ENUM, null, null, null, path));
		} else if (cm.isByteArray()) {
			elements.add(new ParquetSchemaElement(name, TYPE_BYTE_ARRAY, null, repetition, null, null, null, null, null, path));
		} else if (nativeLogicalTypes && cm.inner() == LocalDate.class) {
			// DATE: days since epoch as INT32.  Match on inner() (the concrete class resolved from a
			// runtime sample) since a swapped property ClassMeta reports neither is(LocalDate) nor isDateOrCalendarOrTemporal.
			elements.add(new ParquetSchemaElement(name, TYPE_INT32, null, repetition, null, CONVERTED_DATE, LOGICAL_TYPE_DATE, null, null, path));
		} else if (nativeLogicalTypes && (cm.inner() == LocalTime.class || cm.inner() == OffsetTime.class)) {
			// TIME: micros since midnight as INT64 (TIME_MICROS).
			elements.add(new ParquetSchemaElement(name, TYPE_INT64, null, repetition, null, CONVERTED_TIME_MICROS, LOGICAL_TYPE_TIME, null, null, path));
		} else if (nativeLogicalTypes && cm.isDateOrCalendarOrTemporal()) {
			// TIMESTAMP: micros since epoch as INT64 (TIMESTAMP_MICROS) — sub-millisecond precise.
			elements.add(new ParquetSchemaElement(name, TYPE_INT64, null, repetition, null, CONVERTED_TIMESTAMP_MICROS, LOGICAL_TYPE_TIMESTAMP, null, null, path));
		} else if (cm.isDateOrCalendarOrTemporal() && writeDatesAsTimestamp) {
			elements.add(new ParquetSchemaElement(name, TYPE_INT64, null, repetition, null, CONVERTED_TIMESTAMP_MILLIS, LOGICAL_TYPE_TIMESTAMP, null, null, path));
		} else if (cm.isDateOrCalendarOrTemporal()) {
			elements.add(new ParquetSchemaElement(name, TYPE_BYTE_ARRAY, null, repetition, null, CONVERTED_UTF8, LOGICAL_TYPE_STRING, null, null, path));
		} else if (cm.isDuration()) {
			elements.add(new ParquetSchemaElement(name, TYPE_BYTE_ARRAY, null, repetition, null, CONVERTED_UTF8, LOGICAL_TYPE_STRING, null, null, path));
		} else if (nativeLogicalTypes && (cm.is(java.math.BigDecimal.class) || cm.is(java.math.BigInteger.class))) {
			// DECIMAL: unscaled value as INT64 with scale/precision in the schema.  Scale is fixed at
			// DECIMAL_SCALE; values requiring more fractional digits are rounded (HALF_UP) on write.
			elements.add(new ParquetSchemaElement(name, TYPE_INT64, null, repetition, null, CONVERTED_DECIMAL, LOGICAL_TYPE_DECIMAL, DECIMAL_SCALE, DECIMAL_PRECISION, path));
		} else if (cm.isAssignableTo(UUID.class)) {
			elements.add(new ParquetSchemaElement(name, TYPE_FIXED_LEN_BYTE_ARRAY, 16, repetition, null, null, LOGICAL_TYPE_UUID, null, null, path));
		} else {
			elements.add(new ParquetSchemaElement(name, TYPE_BYTE_ARRAY, null, repetition, null, CONVERTED_UTF8, LOGICAL_TYPE_STRING, null, null, path));
		}
	}

	/**
	 * Returns leaf (primitive) schema elements suitable for column chunk writing.
	 *
	 * @param schema The full schema from buildSchema.
	 * @return List of leaf elements with non-null paths.
	 */
	public static List<ParquetSchemaElement> getLeafColumns(List<ParquetSchemaElement> schema) {
		return schema.stream().filter(ParquetSchemaElement::isLeaf).collect(Collectors.toCollection(ArrayList::new));
	}
}
