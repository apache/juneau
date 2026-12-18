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
package org.apache.juneau.commons.conversion;

import static org.apache.juneau.commons.reflect.ReflectionUtils.*;
import static org.apache.juneau.commons.utils.Shorts.*;
import static org.apache.juneau.commons.utils.StringUtils.*;

import java.lang.reflect.*;
import java.math.*;
import java.nio.charset.*;
import java.util.*;
import java.util.concurrent.atomic.*;
import java.util.function.*;

import org.apache.juneau.commons.reflect.*;

/**
 * A concrete {@link CachingConverter} that supports common type conversions without
 * requiring a {@code MarshallingContext} or {@code MarshallingSession}.
 *
 * <p>
 * The following conversions are supported:
 *
 * <table class='styled'>
 * 	<caption>Supported conversions</caption>
 * 	<tr><th>Input type</th><th>Output type</th><th>Notes</th></tr>
 * 	<tr>
 * 		<td>Any type</td>
 * 		<td>Same or supertype</td>
 * 		<td>Identity / widening (no-op cast)</td>
 * 	</tr>
 * 	<tr>
 * 		<td>{@link Number}</td>
 * 		<td>
 * 			{@link Integer}, {@link Long}, {@link Short}, {@link Float}, {@link Double}, {@link Byte},
 * 			{@link AtomicInteger}, {@link AtomicLong}, {@link BigDecimal}, {@link BigInteger},
 * 			and primitive equivalents
 * 		</td>
 * 		<td>Narrowing/widening numeric conversion</td>
 * 	</tr>
 * 	<tr>
 * 		<td>{@link Boolean}</td>
 * 		<td>{@link Number} types (including {@link BigDecimal}, {@link BigInteger})</td>
 * 		<td><c>true=1, false=0</c></td>
 * 	</tr>
 * 	<tr>
 * 		<td>{@link CharSequence}</td>
 * 		<td>{@link Number} types</td>
 * 		<td>Parsed via {@link org.apache.juneau.commons.utils.StringUtils#parseNumber(String, Class)};
 * 			empty string or {@code "null"} returns <jk>null</jk></td>
 * 	</tr>
 * 	<tr>
 * 		<td>{@link Number}</td>
 * 		<td>{@link Boolean}</td>
 * 		<td><c>intValue() != 0</c></td>
 * 	</tr>
 * 	<tr>
 * 		<td>{@link CharSequence}</td>
 * 		<td>{@link Boolean}</td>
 * 		<td>{@link Boolean#valueOf(String)}</td>
 * 	</tr>
 * 	<tr>
 * 		<td>{@link CharSequence} (length 1)</td>
 * 		<td>{@link Character}</td>
 * 		<td><c>charAt(0)</c></td>
 * 	</tr>
 * 	<tr>
 * 		<td>{@link Number}</td>
 * 		<td>{@link Character}</td>
 * 		<td>First character of {@code toString()} (e.g. {@code 65} → {@code '6'})</td>
 * 	</tr>
 * 	<tr>
 * 		<td>Any</td>
 * 		<td>{@link String}</td>
 * 		<td>{@link Object#toString()}, with array support via {@link Arrays#toString(Object[])}</td>
 * 	</tr>
 * 	<tr>
 * 		<td>{@link CharSequence}</td>
 * 		<td>{@code byte[]}</td>
 * 		<td>UTF-8 encoding via {@link String#getBytes(Charset)}</td>
 * 	</tr>
 * 	<tr>
 * 		<td>{@link CharSequence}</td>
 * 		<td>Any {@link Enum}</td>
 * 		<td>{@link Enum#valueOf(Class, String)}</td>
 * 	</tr>
 * 	<tr>
 * 		<td>{@link Collection} or array</td>
 * 		<td>{@link Collection} subtype</td>
 * 		<td>Copies elements; element type from <c>args[0]</c></td>
 * 	</tr>
 * 	<tr>
 * 		<td>{@link Map}</td>
 * 		<td>{@link Map} subtype</td>
 * 		<td>Copies entries; key type from <c>args[0]</c>, value type from <c>args[1]</c></td>
 * 	</tr>
 * 	<tr>
 * 		<td>{@link Collection} or array</td>
 * 		<td>Array type</td>
 * 		<td>Element type from <c>outType.getComponentType()</c></td>
 * 	</tr>
 * 	<tr>
 * 		<td>{@link String}</td>
 * 		<td>{@link TimeZone}</td>
 * 		<td>{@link TimeZone#getTimeZone(String)}</td>
 * 	</tr>
 * 	<tr>
 * 		<td>{@link TimeZone}</td>
 * 		<td>{@link String}</td>
 * 		<td>{@link TimeZone#getID()}</td>
 * 	</tr>
 * 	<tr>
 * 		<td>{@link String}</td>
 * 		<td>{@link Locale}</td>
 * 		<td>{@link Locale#forLanguageTag(String)} (underscores converted to hyphens)</td>
 * 	</tr>
 * 	<tr>
 * 		<td>Any</td>
 * 		<td>Any with <c>static T fromString/valueOf/of/from/parse/create/forName/fromValue/builder(X)</c>
 * 			or dynamic <c>fromX/forX/parseX</c> where X is the input class name</td>
 * 		<td>Reflection-based static factory lookup</td>
 * 	</tr>
 * 	<tr>
 * 		<td>Any</td>
 * 		<td>Any with <c>public T(X)</c> constructor</td>
 * 		<td>Reflection-based constructor lookup</td>
 * 	</tr>
 * 	<tr>
 * 		<td>Any with <c>toX()</c> instance method</td>
 * 		<td>Any type X</td>
 * 		<td>Instance method where name matches <c>to</c> + output class name (e.g. <c>toInteger()</c>)</td>
 * 	</tr>
 * </table>
 *
 * <h2 class='section'>Class-name guard:</h2>
 * <p>
 * <c>String</c>-to-{@link Class} conversion resolves the class without running its static initializer.  A converter
 * created with {@link #BasicConverter(Predicate)} additionally vets each class name with the specified guard and
 * rejects names the guard does not permit.  {@link #INSTANCE} uses the default guard, {@link #isDefaultClassNameAllowed(String)}.
 *
 * <h2 class='section'>Thread Safety:</h2>
 * <p>
 * This class is thread-safe. The singleton instance can be safely shared across multiple threads.
 */
@SuppressWarnings({
	"java:S1067", // Complex boolean expressions in conversion checks reflect the natural type hierarchy
	"java:S1192", // "parse" literal is used in multiple independent Sets/arrays; extracting it would reduce clarity
	"java:S3776", // Cognitive complexity of conversion dispatch methods is inherent to the number of supported type pairs
	"rawtypes", // Raw types necessary for generic conversion dispatch
	"unchecked" // Type erasure requires unchecked casts throughout conversion logic
})
public class BasicConverter extends CachingConverter {

	/**
	 * Singleton instance.
	 */
	public static final BasicConverter INSTANCE = new BasicConverter();

	/** Maximum accepted length of a class name by the default class-name check. */
	public static final int MAX_CLASS_NAME_LENGTH = 4096;

	private static final String[] DEFAULT_DENIED_PREFIXES = {
		"java.lang.reflect.", "java.lang.invoke.", "java.lang.instrument.", "java.lang.management.",
		"javax.script.", "javax.management.", "sun.", "jdk.internal.", "com.sun.", "jdk.nashorn.",
		"java.rmi.", "javax.rmi.", "javax.naming.", "java.beans."
	};

	private static final String[] DEFAULT_DENIED_NAMES = {
		"java.lang.Runtime", "java.lang.ProcessBuilder", "java.lang.Process", "java.lang.ClassLoader",
		"java.lang.System", "java.lang.Thread", "java.lang.ThreadGroup", "java.net.URLClassLoader",
		"java.lang.Module", "java.lang.ModuleLayer", "java.lang.SecurityManager", "java.lang.StackWalker",
		"java.lang.ProcessHandle", "java.security.SecureClassLoader"
	};

	/**
	 * Built-in class-name check used when no explicit guard is configured.
	 *
	 * <p>
	 * Returns <jk>false</jk> for names in platform-internal, reflection, invocation, scripting, management and
	 * process-control packages, and for a small set of runtime-control types.  Array descriptor forms such as
	 * {@code "[Ljava.lang.Runtime;"} and FQCN array forms are checked by their component name.
	 *
	 * @param name The candidate class name.  Can be <jk>null</jk> (returns <jk>false</jk>).
	 * @return <jk>true</jk> if the name is permitted by default.
	 */
	public static boolean isDefaultClassNameAllowed(String name) {
		if (name == null || name.length() > MAX_CLASS_NAME_LENGTH)
			return false;
		var n = name.trim();
		while (n.startsWith("["))
			n = n.substring(1);
		if (n.startsWith("L") && n.endsWith(";"))
			n = n.substring(1, n.length() - 1);
		while (n.endsWith("[]"))
			n = n.substring(0, n.length() - 2);
		for (var d : DEFAULT_DENIED_NAMES)
			if (eq(n, d) || n.startsWith(d + "$"))
				return false;
		for (var p : DEFAULT_DENIED_PREFIXES)
			if (n.startsWith(p))
				return false;
		return true;
	}

	private static final Set<String> FACTORY_METHOD_NAMES = Set.of(
		"fromString", "valueOf", "of", "from", "parse", "create", "forName", "fromValue", "builder"
	);

	private static final Map<Class<?>,Class<?>> PRIMITIVE_TO_WRAPPER = Map.of(
		boolean.class, Boolean.class,
		byte.class, Byte.class,
		char.class, Character.class,
		double.class, Double.class,
		float.class, Float.class,
		int.class, Integer.class,
		long.class, Long.class,
		short.class, Short.class
	);

	// Maximum number of characters of a class name echoed in an error message.
	private static final int MAX_ECHOED_NAME_LENGTH = 128;

	// Vets class names before a String is converted to a Class.  null == allow all.
	private final Predicate<String> classNameGuard;

	/**
	 * Constructor.
	 *
	 * <p>
	 * Creates a converter that vets class names with {@link #isDefaultClassNameAllowed(String)}.
	 */
	protected BasicConverter() {
		this(BasicConverter::isDefaultClassNameAllowed);
	}

	/**
	 * Constructor.
	 *
	 * @param classNameGuard
	 * 	Vets class names before a <c>String</c> is converted to a {@link Class}.
	 * 	Names the guard rejects fail with {@link IllegalArgumentException}.
	 * 	<br>Can be <jk>null</jk> (all names allowed).
	 */
	public BasicConverter(Predicate<String> classNameGuard) {
		this.classNameGuard = classNameGuard;
	}

	/**
	 * Returns the class-name guard of this converter.
	 *
	 * @return The class-name guard, or <jk>null</jk> if all names are allowed.
	 */
	public Predicate<String> getClassNameGuard() {
		return classNameGuard;
	}

	@Override
	protected <I,O> Conversion<I,O> findConversion(Class<I> inType, Class<O> outType) {
		var out = outType.isPrimitive() ? (Class<O>) PRIMITIVE_TO_WRAPPER.get(outType) : outType;

		Conversion<I,O> c;

		if ((c = findSpecialConversion(inType, out)) != null) return c;

		if (out.isAssignableFrom(inType) && !Collection.class.isAssignableFrom(out) && !Map.class.isAssignableFrom(out))
			return (in, memberOf, session, args) -> (O) in;

		if (Number.class.isAssignableFrom(out) && (c = findNumberConversion(inType, out)) != null) return c;

		if (out == Boolean.class && (c = findBooleanConversion(inType)) != null) return c;

		if (out == Character.class && (c = findCharacterConversion(inType)) != null) return c;

		if (out == String.class)
			return (Conversion<I,O>) findToStringConversion(inType);

		if (out.isEnum() && (c = findEnumConversion(inType, out)) != null) return c;

		if (out == Optional.class && (c = findOptionalConversion()) != null) return c;

		if ((out == OptionalInt.class || out == OptionalLong.class || out == OptionalDouble.class)
				&& (c = findPrimitiveOptionalConversion(out)) != null) return c;

		if (Collection.class.isAssignableFrom(out) && (c = findCollectionConversion(inType, out)) != null) return c;

		if (Map.class.isAssignableFrom(out) && (c = findMapConversion(inType, out)) != null) return c;

		if (out.isArray() && (c = findArrayConversion(inType, out)) != null) return c;

		if ((c = findToXMethod(inType, out)) != null) return c;

		if ((c = findStaticFactory(inType, out)) != null) return c;

		if ((c = findConstructorConversion(inType, out)) != null) return c;

		return null;
	}

	//-----------------------------------------------------------------------------------------------------------------
	// Number conversions
	//-----------------------------------------------------------------------------------------------------------------

	private <I,O> Conversion<I,O> findNumberConversion(Class<I> inType, Class<O> outType) {
		if (Number.class.isAssignableFrom(inType))
			return findNumberFromNumber(outType);
		if (inType == Boolean.class)
			return (Conversion<I,O>) findNumberFromBoolean(outType);
		if (CharSequence.class.isAssignableFrom(inType))
			return (Conversion<I,O>) findNumberFromString(outType);
		return null;
	}

	private <I,O> Conversion<I,O> findNumberFromNumber(Class<O> outType) {
		if (outType == Integer.class) return (in, memberOf, session, args) -> (O) Integer.valueOf(((Number) in).intValue());
		if (outType == Long.class) return (in, memberOf, session, args) -> (O) Long.valueOf(((Number) in).longValue());
		if (outType == Short.class) return (in, memberOf, session, args) -> (O) Short.valueOf(((Number) in).shortValue());
		if (outType == Float.class) return (in, memberOf, session, args) -> (O) Float.valueOf(((Number) in).floatValue());
		if (outType == Double.class) return (in, memberOf, session, args) -> (O) Double.valueOf(((Number) in).doubleValue());
		if (outType == Byte.class) return (in, memberOf, session, args) -> (O) Byte.valueOf(((Number) in).byteValue());
		if (outType == AtomicInteger.class) return (in, memberOf, session, args) -> (O) new AtomicInteger(((Number) in).intValue());
		if (outType == AtomicLong.class) return (in, memberOf, session, args) -> (O) new AtomicLong(((Number) in).longValue());
		if (outType == BigDecimal.class) return (in, memberOf, session, args) -> (O) parseBigDecimal(in.toString());
		if (outType == BigInteger.class) return (in, memberOf, session, args) -> {
			var n = (Number) in;
			if (n instanceof BigDecimal n2) return (O) n2.toBigInteger();
			if (n instanceof BigInteger n2) return (O) n2;
			return (O) BigInteger.valueOf(n.longValue());
		};
		return null;
	}

	private <O> Conversion<Boolean,O> findNumberFromBoolean(Class<O> outType) {
		if (outType == Integer.class) return (in, memberOf, session, args) -> (O) Integer.valueOf(in.booleanValue() ? 1 : 0);
		if (outType == Long.class) return (in, memberOf, session, args) -> (O) Long.valueOf(in.booleanValue() ? 1L : 0L);
		if (outType == Short.class) return (in, memberOf, session, args) -> (O) Short.valueOf(in.booleanValue() ? (short) 1 : (short) 0);
		if (outType == Float.class) return (in, memberOf, session, args) -> (O) Float.valueOf(in.booleanValue() ? 1f : 0f);
		if (outType == Double.class) return (in, memberOf, session, args) -> (O) Double.valueOf(in.booleanValue() ? 1d : 0d);
		if (outType == Byte.class) return (in, memberOf, session, args) -> (O) Byte.valueOf(in.booleanValue() ? (byte) 1 : (byte) 0);
		if (outType == AtomicInteger.class) return (in, memberOf, session, args) -> (O) new AtomicInteger(in.booleanValue() ? 1 : 0);
		if (outType == AtomicLong.class) return (in, memberOf, session, args) -> (O) new AtomicLong(in.booleanValue() ? 1L : 0L);
		if (outType == BigDecimal.class) return (in, memberOf, session, args) -> (O) BigDecimal.valueOf(in.booleanValue() ? 1L : 0L);
		if (outType == BigInteger.class) return (in, memberOf, session, args) -> (O) BigInteger.valueOf(in.booleanValue() ? 1L : 0L);
		return null;
	}

	private <O> Conversion<CharSequence,O> findNumberFromString(Class<O> outType) {
		return (in, memberOf, session, args) -> {
			var s = in.toString();
			if (s.isEmpty() || eq(s, "null"))
				return null;
			return (O) parseNumber(s, (Class<? extends Number>) outType);
		};
	}

	//-----------------------------------------------------------------------------------------------------------------
	// Boolean conversions
	//-----------------------------------------------------------------------------------------------------------------

	private <I,O> Conversion<I,O> findBooleanConversion(Class<I> inType) {
		if (Number.class.isAssignableFrom(inType))
			return (in, memberOf, session, args) -> (O) Boolean.valueOf(((Number) in).intValue() != 0);
		return null;
	}

	//-----------------------------------------------------------------------------------------------------------------
	// Character conversions
	//-----------------------------------------------------------------------------------------------------------------

	private <I,O> Conversion<I,O> findCharacterConversion(Class<I> inType) {
		if (CharSequence.class.isAssignableFrom(inType))
			return (in, memberOf, session, args) -> {
				var s = in.toString();
				if (s.length() != 1)
					throw iaex("Cannot convert string of length %s to char: '%s'", s.length(), s);
				return (O) Character.valueOf(s.charAt(0));
			};
		if (Number.class.isAssignableFrom(inType))
			return (in, memberOf, session, args) -> {
				var s = in.toString();
				return s.isEmpty() ? null : (O) Character.valueOf(s.charAt(0));
			};
		return null;
	}

	//-----------------------------------------------------------------------------------------------------------------
	// String conversions
	//-----------------------------------------------------------------------------------------------------------------

	private <I> Conversion<I,String> findToStringConversion(Class<I> inType) {
		if (inType.isArray()) {
			if (inType == int[].class) return (in, memberOf, session, args) -> Arrays.toString((int[]) in);
			if (inType == long[].class) return (in, memberOf, session, args) -> Arrays.toString((long[]) in);
			if (inType == double[].class) return (in, memberOf, session, args) -> Arrays.toString((double[]) in);
			if (inType == float[].class) return (in, memberOf, session, args) -> Arrays.toString((float[]) in);
			if (inType == boolean[].class) return (in, memberOf, session, args) -> Arrays.toString((boolean[]) in);
			if (inType == byte[].class) return (in, memberOf, session, args) -> Arrays.toString((byte[]) in);
			if (inType == short[].class) return (in, memberOf, session, args) -> Arrays.toString((short[]) in);
			if (inType == char[].class) return (in, memberOf, session, args) -> Arrays.toString((char[]) in);
			return (in, memberOf, session, args) -> Arrays.deepToString((Object[]) in);
		}
		return (in, memberOf, session, args) -> in.toString();
	}

	//-----------------------------------------------------------------------------------------------------------------
	// Enum conversions
	//-----------------------------------------------------------------------------------------------------------------

	private <I,O> Conversion<I,O> findEnumConversion(Class<I> inType, Class<O> outType) {
		if (CharSequence.class.isAssignableFrom(inType))
			return (in, memberOf, session, args) -> (O) Enum.valueOf((Class<Enum>) outType, in.toString());
		return null;
	}

	//-----------------------------------------------------------------------------------------------------------------
	// Optional conversions
	//-----------------------------------------------------------------------------------------------------------------

	private <I,O> Conversion<I,O> findOptionalConversion() {
		return (Conversion<I,O>) (Conversion<Object,Optional<?>>) (in, memberOf, session, args) -> {
			if (in instanceof Optional<?> in2) {
				if (args.length == 0)
					return in2;
				return in2.map(x -> to(x, memberOf, session, args[0]));
			}
			if (args.length == 0)
				return o(in);
			return o(to(in, memberOf, session, args[0]));
		};
	}

	/**
	 * Conversion to a primitive {@link OptionalInt}/{@link OptionalLong}/{@link OptionalDouble}.
	 *
	 * <p>
	 * Mirrors the {@link Optional} contract: a {@code null} input (or an empty optional of any flavor)
	 * yields the matching empty primitive optional; any other value is unwrapped (if it is itself an
	 * optional) and coerced to the matching boxed number before wrapping.
	 *
	 * @param out The target primitive-optional class.
	 * @return The conversion, never <jk>null</jk>.
	 */
	private <I,O> Conversion<I,O> findPrimitiveOptionalConversion(Class<O> out) {
		final Class<? extends Number> elementType;
		if (out == OptionalInt.class)
			elementType = Integer.class;
		else if (out == OptionalLong.class)
			elementType = Long.class;
		else
			elementType = Double.class;
		return (Conversion<I,O>) (Conversion<Object,Object>) (in, memberOf, session, args) -> {
			Object v = in;
			if (v instanceof Optional<?> v2)
				v = v2.orElse(null);
			else if (v instanceof OptionalInt v3)
				v = v3.isPresent() ? Integer.valueOf(v3.getAsInt()) : null;
			else if (v instanceof OptionalLong v4)
				v = v4.isPresent() ? Long.valueOf(v4.getAsLong()) : null;
			else if (v instanceof OptionalDouble v5)
				v = v5.isPresent() ? Double.valueOf(v5.getAsDouble()) : null;
			if (v == null)
				return emptyPrimitiveOptional(out);
			var n = (Number) to(v, memberOf, session, elementType);
			if (n == null)
				return emptyPrimitiveOptional(out);
			if (out == OptionalInt.class)
				return OptionalInt.of(n.intValue());
			if (out == OptionalLong.class)
				return OptionalLong.of(n.longValue());
			return OptionalDouble.of(n.doubleValue());
		};
	}

	private static Object emptyPrimitiveOptional(Class<?> out) {
		if (out == OptionalInt.class)
			return OptionalInt.empty();
		if (out == OptionalLong.class)
			return OptionalLong.empty();
		return OptionalDouble.empty();
	}

	//-----------------------------------------------------------------------------------------------------------------
	// Collection conversions
	//-----------------------------------------------------------------------------------------------------------------

	private <I,O> Conversion<I,O> findCollectionConversion(Class<I> inType, Class<O> outType) {
		if (Collection.class.isAssignableFrom(inType) || inType.isArray()) {
			return (in, memberOf, session, args) -> {
				// Treat Object.class as "no element type" since it means untyped/raw and needs no element conversion.
				var elemType = args.length > 0 && args[0] != Object.class ? args[0] : null;
				if (elemType == null && !inType.isArray() && outType.isAssignableFrom(inType))
					return (O) in;
				var result = newCollection(outType);
				if (Collection.class.isAssignableFrom(inType)) {
					for (var elem : (Collection<?>) in)
						result.add(elemType != null ? to(elem, elemType) : elem);
				} else {
					var len = Array.getLength(in);
					for (var i = 0; i < len; i++) {
						var elem = Array.get(in, i);
						result.add(elemType != null ? to(elem, elemType) : elem);
					}
				}
				return (O) result;
			};
		}
		return null;
	}

	private Collection<Object> newCollection(Class<?> outType) {
		if (outType == List.class || outType == Collection.class || outType == Iterable.class /* HTT: Iterable is a supertype of Collection so findCollectionConversion never passes Iterable as outType */ || outType == AbstractList.class)
			return l();
		if (outType == Set.class || outType == LinkedHashSet.class || outType == AbstractSet.class)
			return st();
		if (outType == SortedSet.class || outType == NavigableSet.class || outType == TreeSet.class)
			return new TreeSet<>();
		if (outType == Queue.class || outType == Deque.class || outType == LinkedList.class)
			return new LinkedList<>();
		return newInstanceOrDefault(outType, ArrayList::new);
	}

	//-----------------------------------------------------------------------------------------------------------------
	// Map conversions
	//-----------------------------------------------------------------------------------------------------------------

	private <I,O> Conversion<I,O> findMapConversion(Class<I> inType, Class<O> outType) {
		if (Map.class.isAssignableFrom(inType)) {
			return (in, memberOf, session, args) -> {
				// Treat Object.class as "no key/value type" since it means untyped/raw and needs no element conversion.
				var keyType = args.length > 0 && args[0] != Object.class ? args[0] : null;
				var valType = args.length > 1 && args[1] != Object.class ? args[1] : null;
				if (keyType == null && outType.isAssignableFrom(inType))
					return (O) in;
				var result = newMap(outType);
				((Map<?,?>) in).forEach((k, v) -> result.put(
					keyType != null ? to(k, keyType) : k,
					valType != null ? to(v, valType) : v
				));
				return (O) result;
			};
		}
		return null;
	}

	private Map<Object,Object> newMap(Class<?> outType) {
		if (outType == Map.class || outType == LinkedHashMap.class || outType == AbstractMap.class)
			return m();
		if (outType == SortedMap.class || outType == NavigableMap.class || outType == TreeMap.class)
			return new TreeMap<>();
		if (outType == HashMap.class)
			return new HashMap<>();
		return newInstanceOrDefault(outType, LinkedHashMap::new);
	}

	//-----------------------------------------------------------------------------------------------------------------
	// Array conversions
	//-----------------------------------------------------------------------------------------------------------------

	private <I,O> Conversion<I,O> findArrayConversion(Class<I> inType, Class<O> outType) {
		if (Collection.class.isAssignableFrom(inType) || inType.isArray()) {
			var componentType = outType.getComponentType();
			// For array→array, validate that element-level conversion is possible.
			// Skip the pre-check for Object[] — runtime elements may be of a more specific type.
			// Collections use runtime element types so we skip the pre-check there too.
			if (inType.isArray()) {
				var inComponentType = inType.getComponentType();
				// Primitive component types are auto-boxed by Array.get(), so skip the canConvert check.
				// Otherwise verify that element-level conversion is possible before returning a lambda.
				if (!inComponentType.isPrimitive()
						&& inComponentType != componentType
						&& inComponentType != Object.class
						&& !canConvert(inComponentType, componentType))
					return null;
			}
			return (in, memberOf, session, args) -> {
				if (Collection.class.isAssignableFrom(inType)) {
					var list = (Collection<?>) in;
					var arr = Array.newInstance(componentType, list.size());
					var i = 0;
					for (var elem : list)
						Array.set(arr, i++, to(elem, memberOf, session, componentType));
					return (O) arr;
				}
				var len = Array.getLength(in);
				var arr = Array.newInstance(componentType, len);
				for (var i = 0; i < len; i++)
					Array.set(arr, i, to(Array.get(in, i), memberOf, session, componentType));
				return (O) arr;
			};
		}
		return null;
	}

	//-----------------------------------------------------------------------------------------------------------------
	// Special-case conversions
	//-----------------------------------------------------------------------------------------------------------------

	/**
	 * Resolves a class name without running its static initializer.
	 *
	 * <p>
	 * {@link Class#forName(String)} initializes the class, which would let an input string trigger arbitrary
	 * static-initializer code, so the three-argument form with {@code initialize=false} is used instead.
	 */
	private Class<?> loadClassWithoutInit(String name) {
		var shown = abbreviate(name, MAX_ECHOED_NAME_LENGTH);
		if (classNameGuard != null && ! classNameGuard.test(name))
			throw new IllegalArgumentException("Class not found: " + shown);
		var cl = Thread.currentThread().getContextClassLoader();
		if (cl == null)
			cl = BasicConverter.class.getClassLoader();
		Class<?> result;
		try {
			result = Class.forName(name, false, cl);
		} catch (ClassNotFoundException e) {
			throw new IllegalArgumentException("Class not found: " + shown, e);
		}
		var component = result;
		while (component.isArray())
			component = component.getComponentType();
		if (ClassLoader.class.isAssignableFrom(component) || Module.class.isAssignableFrom(component) || ModuleLayer.class.isAssignableFrom(component))
			throw new IllegalArgumentException("Class not found: " + shown);
		return result;
	}

	private <I,O> Conversion<I,O> findSpecialConversion(Class<I> inType, Class<O> outType) {
		if (inType == String.class && outType == TimeZone.class)
			return (Conversion<I,O>) (Conversion<String,TimeZone>) (in, memberOf, session, args) -> TimeZone.getTimeZone(in);
		if (TimeZone.class.isAssignableFrom(inType) && outType == String.class)
			return (Conversion<I,O>) (Conversion<TimeZone,String>) (in, memberOf, session, args) -> in.getID();
		if (inType == String.class && outType == Class.class)
			return (Conversion<I,O>) (Conversion<String,Class<?>>) (in, memberOf, session, args) -> loadClassWithoutInit(in);
		if (inType == String.class && outType == Locale.class)
			return (Conversion<I,O>) (Conversion<String,Locale>) (in, memberOf, session, args) -> Locale.forLanguageTag(in.replace('_', '-'));
		if (CharSequence.class.isAssignableFrom(inType) && outType == Boolean.class)
			return (in, memberOf, session, args) -> {
				var s = in.toString();
				if (s.isEmpty() || eq(s, "null"))
					return null;
				return (O) Boolean.valueOf(s);
			};
		if (CharSequence.class.isAssignableFrom(inType) && outType == byte[].class)
			return (in, memberOf, session, args) -> (O) in.toString().getBytes(StandardCharsets.UTF_8);
		return null;
	}

	//-----------------------------------------------------------------------------------------------------------------
	// Reflection: static factory methods
	//-----------------------------------------------------------------------------------------------------------------

	private <I,O> Conversion<I,O> findStaticFactory(Class<I> inType, Class<O> outType) {
		var ci = info(outType);

		for (var name : FACTORY_METHOD_NAMES) {
			var opt = findStaticMethod(ci, name, inType, outType);
			if (opt.isPresent())
				return (in, memberOf, session, args) -> opt.get().invoke(null, in);
		}

		// Walk the type hierarchy (superclasses then interfaces) so that e.g. InputStreamReader
		// can be passed to a method declared as fromReader(Reader r).
		for (Class<?> c = inType; c != null && c != Object.class; c = c.getSuperclass()) {
			var inName = c.getSimpleName();
			for (var prefix : new String[]{"from", "for", "parse"}) {
				var opt = findStaticMethod(ci, prefix + inName, inType, outType);
				if (opt.isPresent())
					return (in, memberOf, session, args) -> opt.get().invoke(null, in);
			}
		}
		for (var iface : allInterfaces(inType)) {
			var inName = iface.getSimpleName();
			for (var prefix : new String[]{"from", "for", "parse"}) {
				var opt = findStaticMethod(ci, prefix + inName, inType, outType);
				if (opt.isPresent())
					return (in, memberOf, session, args) -> opt.get().invoke(null, in);
			}
		}

		return null;
	}

	private static List<Class<?>> allInterfaces(Class<?> c) {
		var result = new ArrayList<Class<?>>();
		for (var x = c; x != null; x = x.getSuperclass())
			for (var iface : x.getInterfaces())
				collectInterfaces(iface, result);
		return result;
	}

	private static void collectInterfaces(Class<?> iface, List<Class<?>> result) {
		if (!result.contains(iface)) {
			result.add(iface);
			for (var parent : iface.getInterfaces())
				collectInterfaces(parent, result);
		}
	}

	private Optional<MethodInfo> findStaticMethod(ClassInfo ci, String name, Class<?> inType, Class<?> outType) {
		return ci.getPublicMethod(m ->
			m.isStatic()
			&& m.isNotDeprecated()
			&& m.hasName(name)
			&& m.getParameterCount() == 1
			&& m.getParameterTypes().get(0).isAssignableFrom(inType)
			&& m.hasReturnTypeParent(outType)
			// Exclude generic Object-param factory methods (e.g. List.of(E)) when input is not Object,
			// since type erasure makes E appear as Object at runtime, causing false matches.
			&& (inType == Object.class || m.getParameterTypes().get(0).inner() != Object.class)
		);
	}

	//-----------------------------------------------------------------------------------------------------------------
	// Reflection: public constructors
	//-----------------------------------------------------------------------------------------------------------------

	private <I,O> Conversion<I,O> findConstructorConversion(Class<I> inType, Class<O> outType) {
		if (outType.getEnclosingClass() != null && !Modifier.isStatic(outType.getModifiers())) {
			var enclosing = outType.getEnclosingClass();
			var opt = info(outType).getPublicConstructor(c ->
				c.getParameterCount() == 2
				&& c.isNotDeprecated()
				&& c.getParameterTypes().get(0).inner() == enclosing
				&& c.getParameterTypes().get(1).isAssignableFrom(inType)
			);
			if (opt.isPresent()) {
				var ctor = opt.get();
				return (in, memberOf, session, args) -> ctor.newInstance(memberOf, in);
			}
		}

		var opt = info(outType).getPublicConstructor(c ->
			c.getParameterCount() == 1
			&& c.isNotDeprecated()
			&& c.getParameterTypes().get(0).isAssignableFrom(inType)
		);
		if (opt.isPresent()) {
			var ctor = opt.get();
			return (in, memberOf, session, args) -> ctor.newInstance(in);
		}
		return null;
	}

	//-----------------------------------------------------------------------------------------------------------------
	// Reflection: toX() instance methods
	//-----------------------------------------------------------------------------------------------------------------

	private <I,O> Conversion<I,O> findToXMethod(Class<I> inType, Class<O> outType) {
		// Use getNameReadable() so that array types use "Array" suffix (e.g. "toStringArray" for String[]).
		// Use equalsIgnoreCase to match Mutaters' behavior (e.g. "toByteArray" matches "tobyteArray" from byte[]).
		var methodName = "to" + info(outType).getNameReadable();
		var opt = info(inType).getPublicMethod(m ->
			m.isNotStatic()
			&& m.isNotDeprecated()
			&& m.getParameterCount() == 0
			&& eqic(m.getNameSimple(), methodName)
			&& m.hasReturnTypeParent(outType)
		);
		if (opt.isPresent()) {
			var method = opt.get();
			return (in, memberOf, session, args) -> method.invoke(in);
		}
		return null;
	}

	//-----------------------------------------------------------------------------------------------------------------
	// Helpers
	//-----------------------------------------------------------------------------------------------------------------

	private <T> T newInstanceOrDefault(Class<?> type, Supplier<T> defaultSupplier) {
		var opt = info(type).getPublicConstructor(c -> c.getParameterCount() == 0);
		if (opt.isPresent()) {
			var ctor = opt.get();
			try {
				return ctor.newInstance();
			} catch (@SuppressWarnings("unused") Exception e) { // HTT: constructor would have to throw to reach here
				return defaultSupplier.get(); // HTT
			}
		}
		return defaultSupplier.get();
	}
}
