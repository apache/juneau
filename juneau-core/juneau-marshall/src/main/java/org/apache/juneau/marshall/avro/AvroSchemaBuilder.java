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
package org.apache.juneau.marshall.avro;

import static org.apache.juneau.commons.utils.Shorts.*;

import java.lang.reflect.Modifier;
import java.math.*;
import java.util.*;
import java.util.concurrent.atomic.*;
import java.util.function.*;
import java.util.stream.*;

import org.apache.juneau.commons.bean.*;
import org.apache.juneau.marshall.*;
import org.apache.juneau.marshall.avro.AvroSchema.*;
import org.apache.juneau.marshall.serializer.*;

/**
 * Derives Avro schemas from Java types and merges the schemas of sampled values.
 *
 * <p>
 * One instance serves one serialization.  It owns the table of named types (records and enums) that the resulting
 * {@link AvroSchema} refers to.
 *
 * <h2 class='section'>Notes:</h2><ul>
 * 	<li class='note'>This class is not intended for external use.
 * </ul>
 */
@SuppressWarnings({
	"java:S3776" // One branch per Java type category, mirroring the serializer dispatch
})
final class AvroSchemaBuilder {

	private final MarshallingSession session;
	private final Function<Object,String> enumText;
	private final Map<String,Named> names = new LinkedHashMap<>();
	private final Map<String,Class<?>> owners = new HashMap<>();
	private final Set<String> staticOnly = new HashSet<>();
	private final Map<Class<?>,Optional<String>> enumNames = new HashMap<>();

	/**
	 * Constructor.
	 *
	 * @param session The session used to resolve swaps.
	 * @param enumText Returns the text a serializer writes for an enum constant.
	 */
	AvroSchemaBuilder(MarshallingSession session, Function<Object,String> enumText) {
		this.session = session;
		this.enumText = enumText;
	}

	/**
	 * Returns the table of named types built so far.
	 *
	 * @return The table.
	 */
	Map<String,Named> names() {
		return names;
	}

	/**
	 * Returns true if the specified class meta is one of the primitive types that can never be null.
	 *
	 * @param cm The type.  Can be <jk>null</jk>.
	 * @return <jk>true</jk> if non-nullable.
	 */
	static boolean isNonNullable(ClassMeta<?> cm) {
		if (cm == null)
			return false;
		var c = cm.inner();
		return c.isPrimitive() && c != char.class;
	}

	/**
	 * Returns true if the bean property is a parent back-reference that is never serialized.
	 *
	 * @param p The property.
	 * @return <jk>true</jk> if the property carries <ja>@ParentProperty</ja>.
	 */
	boolean isParentProperty(BeanPropertyMeta p) {
		var ap = session.getMarshallingContext().getAnnotationProvider();
		var g = p.getGetter();
		if (g != null && ap.has(ParentProperty.class, g))
			return true;
		var s = p.getSetter();
		if (s != null && ap.has(ParentProperty.class, s))
			return true;
		var f = p.getField();
		return f != null && ap.has(ParentProperty.class, f);
	}

	// ------------------------------------------------------------------------------------------------------------
	// Static derivation
	// ------------------------------------------------------------------------------------------------------------

	/**
	 * Returns the non-null schema for a Java type.
	 *
	 * @param cm The type.  Can be <jk>null</jk>.
	 * @return The schema; {@link AvroSchema#NULL} when the type says nothing about the value (e.g. <c>Object</c>).
	 * @throws SerializeException If the type cannot be represented.
	 */
	Node staticSchema(ClassMeta<?> cm) throws SerializeException {
		if (cm == null)
			return AvroSchema.NULL;
		if (cm.isOptional())
			return staticSchema(cm.getElementType());
		var swap = cm.getSwap(session);
		if (swap != null) {
			var sc = swap.getSwapClassMeta(session);
			if (! sc.isObject())
				cm = sc;
		}
		if (cm.isObject())
			return AvroSchema.NULL;
		if (cm.isBean())
			return new Ref(ensureRecord(cm));
		if (cm.isMap())
			return new Mp(position(staticSchema(cm.getValueType()), cm.getValueType()));
		if (cm.isCollection() || (cm.isArray() && ! cm.isByteArray()) || cm.isStreamable())
			return new Arr(position(staticSchema(cm.getElementType()), cm.getElementType()));
		if (cm.isByteArray())
			return session.getMarshallingContext().getBinaryFormat() == BinaryFormat.NOT_SET ? AvroSchema.BYTES : AvroSchema.STRING;
		if (cm.isInputStream())
			return AvroSchema.BYTES;
		if (cm.isBoolean())
			return AvroSchema.BOOLEAN;
		if (cm.isNumber())
			return numberSchema(cm.inner());
		if (cm.isDuration()) {
			var f = session.getMarshallingContext().getDurationFormat();
			if (f == DurationFormat.NANOS || f == DurationFormat.MILLIS)
				return AvroSchema.LONG;
			return f == DurationFormat.SECONDS ? AvroSchema.DOUBLE : AvroSchema.STRING;
		}
		if (cm.isEnum()) {
			var n = enumName(cm.inner());
			return n == null ? AvroSchema.STRING : new Ref(n);
		}
		var c = cm.inner();
		if (c.isInterface() || Modifier.isAbstract(c.getModifiers()))
			return AvroSchema.NULL;
		return AvroSchema.STRING;
	}

	private static Node numberSchema(Class<?> c) {
		if (c == byte.class || c == Byte.class || c == short.class || c == Short.class || c == int.class || c == Integer.class || c == AtomicInteger.class)
			return AvroSchema.INT;
		if (c == long.class || c == Long.class || c == AtomicLong.class)
			return AvroSchema.LONG;
		if (c == float.class || c == Float.class)
			return AvroSchema.FLOAT;
		if (c == BigInteger.class || c == BigDecimal.class)
			return AvroSchema.STRING;
		if (c == double.class || c == Double.class)
			return AvroSchema.DOUBLE;
		return AvroSchema.NULL;
	}

	/**
	 * Wraps a schema for a position of the specified static type: nullable unless the type is a non-nullable primitive.
	 *
	 * @param inner The non-null schema.
	 * @param type The static type of the position.  Can be <jk>null</jk>.
	 * @return The position schema.
	 */
	static Node position(Node inner, ClassMeta<?> type) {
		return isNonNullable(type) ? inner : nullable(inner);
	}

	/**
	 * Returns the nullable form of a schema (<c>["null", T]</c>).
	 *
	 * @param n The schema.
	 * @return The nullable schema; <c>n</c> itself when already nullable or when it is the null type.
	 */
	static Node nullable(Node n) {
		if (isNullable(n))
			return n;
		var l = new ArrayList<Node>();
		l.add(AvroSchema.NULL);
		l.addAll(branches(n));
		return new Union(l);
	}

	private static List<Node> branches(Node n) {
		return n instanceof Union u ? u.branches() : List.of(n);
	}

	private static boolean isNullable(Node n) {
		return branches(n).contains(AvroSchema.NULL);
	}

	private static Node strip(Node n) {
		var l = tl(branches(n));
		l.remove(AvroSchema.NULL);
		if (l.isEmpty())
			return AvroSchema.NULL;
		return l.size() == 1 ? l.get(0) : new Union(l);
	}

	/**
	 * Returns the index of the union branch that carries a datum with the specified schema.
	 *
	 * @param u The union.
	 * @param datum The schema of the datum (never the null type).
	 * @return The branch index.
	 */
	static int branchIndex(Union u, Node datum) {
		var l = u.branches();
		return IntStream.range(0, l.size()).filter(i -> sameSlot(l.get(i), datum)).findFirst().orElseThrow(); // Merging guarantees a branch for every observed datum
	}

	private static boolean sameSlot(Node a, Node b) {
		return eq(a, b) || (a instanceof Arr && b instanceof Arr) || (a instanceof Mp && b instanceof Mp);
	}

	// ------------------------------------------------------------------------------------------------------------
	// Merging
	// ------------------------------------------------------------------------------------------------------------

	/**
	 * Merges two non-null schemas observed at the same position (a union when they differ).
	 *
	 * @param a The first schema.
	 * @param b The second schema.
	 * @return The merged schema.
	 */
	Node merge(Node a, Node b) {
		if (eq(a, b))
			return a;
		if (eq(a, AvroSchema.NULL))
			return b;
		if (eq(b, AvroSchema.NULL))
			return a;
		var result = tl(branches(a));
		for (var nb : branches(b)) {
			var found = false;
			for (var i = 0; ! found && i < result.size(); i++) {
				var ob = result.get(i);
				if (sameSlot(ob, nb)) {
					found = true;
					if (ob instanceof Arr x)
						result.set(i, new Arr(mergePosition(x.items(), ((Arr)nb).items())));
					else if (ob instanceof Mp x)
						result.set(i, new Mp(mergePosition(x.values(), ((Mp)nb).values())));
				}
			}
			if (! found)
				result.add(nb);
		}
		return result.size() == 1 ? result.get(0) : new Union(result);
	}

	/**
	 * Merges two position schemas (which may be nullable unions).
	 *
	 * @param a The first schema.
	 * @param b The second schema.
	 * @return The merged schema.
	 */
	Node mergePosition(Node a, Node b) {
		var m = merge(strip(a), strip(b));
		return Stream.of(a, b).anyMatch(AvroSchemaBuilder::isNullable) ? nullable(m) : m;
	}

	// ------------------------------------------------------------------------------------------------------------
	// Datum factories
	// ------------------------------------------------------------------------------------------------------------

	/**
	 * Creates a null datum for a position of the specified static type.
	 *
	 * @param type The static type.  Can be <jk>null</jk>.
	 * @return The datum.
	 * @throws SerializeException If the type cannot be represented.
	 */
	AvroDatum nullDatum(ClassMeta<?> type) throws SerializeException {
		return new AvroDatum.DNull(staticSchema(type));
	}

	/**
	 * Creates an array datum.
	 *
	 * @param items The item data.
	 * @param elementType The static element type.
	 * @return The datum.
	 */
	AvroDatum array(List<AvroDatum> items, ClassMeta<?> elementType) {
		return new AvroDatum.DArr(items, itemSchema(items, elementType));
	}

	/**
	 * Creates a map datum.
	 *
	 * @param keys The keys.
	 * @param values The values.
	 * @param valueType The static value type.
	 * @return The datum.
	 */
	AvroDatum map(List<String> keys, List<AvroDatum> values, ClassMeta<?> valueType) {
		return new AvroDatum.DMap(keys, values, itemSchema(values, valueType));
	}

	private Node itemSchema(List<AvroDatum> items, ClassMeta<?> type) {
		Node merged = AvroSchema.NULL;
		for (var d : items)
			merged = merge(merged, d.schema());
		if (eq(merged, AvroSchema.NULL))
			merged = staticSchema(type);
		return position(merged, type);
	}

	/**
	 * Creates the datum for an enum constant.
	 *
	 * @param e The constant.
	 * @return An enum datum, or a string datum when the enum cannot be represented as an Avro enum.
	 */
	AvroDatum enumDatum(Enum<?> e) {
		var n = enumName(e.getDeclaringClass());
		return n == null ? new AvroDatum.DStr(enumText.apply(e)) : new AvroDatum.DEnum(n, e.name());
	}

	// ------------------------------------------------------------------------------------------------------------
	// Named types
	// ------------------------------------------------------------------------------------------------------------

	/**
	 * Returns the full Avro name of a class.
	 *
	 * @param c The class.
	 * @return The full name.
	 * @throws SerializeException If the class has no valid Avro name or collides with another class.
	 */
	String fullName(Class<?> c) throws SerializeException {
		if (c.isLocalClass())
			throw new SerializeException("Type '%s' cannot be represented as an Avro name (local classes are not supported)", c.getName());
		var full = c.getName().replace('$', '_');
		if (! AvroSchema.isValidNamespace(full))
			throw new SerializeException("Type '%s' cannot be represented as an Avro name", c.getName());
		var owner = owners.putIfAbsent(full, c);
		if (owner != null && owner != c)
			throw new SerializeException("Types '%s' and '%s' map to the same Avro name '%s'", owner.getName(), c.getName(), full);
		return full;
	}

	/**
	 * Returns the Avro enum name for an enum class, registering the definition.
	 *
	 * @param c The enum class.
	 * @return The full name, or <jk>null</jk> when the enum is not representable (a constant name is not a valid Avro
	 * 	name, or serializes to text other than its name).
	 */
	String enumName(Class<?> c) {
		return enumNames.computeIfAbsent(c, k -> {
			var constants = k.getEnumConstants();
			var symbols = new ArrayList<String>();
			for (var x : constants) {
				var e = (Enum<?>)x;
				if (! AvroSchema.isValidName(e.name()) || neq(e.name(), enumText.apply(e)))
					return Optional.empty();
				symbols.add(e.name());
			}
			try {
				var full = fullName(k);
				names.put(full, new EnumDef(full, symbols));
				return Optional.of(full);
			} catch (SerializeException ex) {
				return Optional.empty();
			}
		}).orElse(null);
	}

	/**
	 * Registers (or returns) the record for a bean class derived from its declared properties.
	 *
	 * @param cm The bean type.
	 * @return The full name.
	 * @throws SerializeException If the bean cannot be represented.
	 */
	@SuppressWarnings({
		"java:S3516" // Returns the registered name for caller convenience, on both the new and existing paths
	})
	String ensureRecord(ClassMeta<?> cm) throws SerializeException {
		var full = fullName(cm.inner());
		var fields = new ArrayList<Field>();
		if (nn(names.putIfAbsent(full, new RecordDef(full, fields))))
			return full;
		staticOnly.add(full);
		for (var p : cm.getBeanMeta().getProperties().values()) {
			if (! p.canRead() || isParentProperty(p))
				continue;
			var pt = (ClassMeta<?>)p.getBeanInfo();
			fields.add(new Field(fieldName(cm, p.getName()), position(staticSchema(pt), pt)));
		}
		return full;
	}

	/**
	 * Validates a field name.
	 *
	 * @param cm The bean type.
	 * @param name The property name.
	 * @return The name.
	 * @throws SerializeException If the name is not a valid Avro name.
	 */
	String fieldName(ClassMeta<?> cm, String name) throws SerializeException {
		if (! AvroSchema.isValidName(name))
			throw new SerializeException("Property '%s' of type '%s' cannot be represented as an Avro name", name, cm.inner().getName());
		return name;
	}

	/**
	 * Registers the field list observed for a bean instance, merging it with earlier observations of the same class.
	 *
	 * @param cm The bean type.
	 * @param fields The fields (names validated, schemas already in position form).
	 * @return The full name.
	 * @throws SerializeException If the field list conflicts with an earlier observation.
	 */
	@SuppressWarnings({
		"java:S3516" // Returns the registered name for caller convenience, on both the new and existing paths
	})
	String registerRecord(ClassMeta<?> cm, List<Field> fields) throws SerializeException {
		var full = fullName(cm.inner());
		var created = new RecordDef(full, tl(fields));
		var existing = (RecordDef)names.putIfAbsent(full, created);
		if (existing == null)
			return full;
		var old = existing.fields();
		var wasStatic = staticOnly.remove(full);
		var merged = new ArrayList<Field>();
		for (var o : old) {
			var match = fields.stream().filter(f -> eq(f.name(), o.name())).findFirst();
			if (match.isPresent())
				merged.add(new Field(o.name(), mergePosition(o.schema(), match.get().schema())));
			else
				merged.add(new Field(o.name(), nullable(o.schema())));
		}
		for (var f : fields) {
			if (old.stream().noneMatch(o -> eq(o.name(), f.name())))
				merged.add(new Field(f.name(), wasStatic ? f.schema() : nullable(f.schema())));
		}
		old.clear();
		old.addAll(merged);
		return full;
	}
}
