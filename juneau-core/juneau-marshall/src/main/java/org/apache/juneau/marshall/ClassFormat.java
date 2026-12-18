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
package org.apache.juneau.marshall;

import static org.apache.juneau.commons.utils.Shorts.*;
import static org.apache.juneau.commons.utils.StringUtils.*;

import java.util.function.*;

/**
 * Supported wire formats for {@link Class} values.
 *
 * <p>
 * Used by {@link MarshallingContext.Builder#classFormat(ClassFormat)},
 * {@link Marshalled#classFormat()},
 * {@link MarshalledProp#classFormat()}, and
 * {@link MarshalledConfig#classFormat()} to control how {@link Class} values
 * are written to text-based wire formats.
 *
 * <p>
 * The default is {@link #FQCN} which mirrors the historical {@code ClassSwap} behavior (canonical dotted
 * name with sensible fallback to the JVM binary name).
 *
 * <h2 class='topic'>FQCN vs BINARY_NAME for nested classes</h2>
 *
 * <p>
 * For nested-type encoding the two forms diverge:
 * <ul>
 * 	<li>{@link #FQCN} uses {@link Class#getCanonicalName()} when available — {@code "java.util.Map.Entry"}
 * 		— and falls back to {@link Class#getName()} for local / anonymous classes (where
 * 		{@code getCanonicalName()} returns {@code null}).
 * 	<li>{@link #BINARY_NAME} always uses {@link Class#getName()} — {@code "java.util.Map$Entry"}.
 * </ul>
 *
 * <p>
 * For arrays the difference is more dramatic:
 * <ul>
 * 	<li>{@link #FQCN} produces {@code "int[]"} / {@code "java.lang.String[]"}.
 * 	<li>{@link #BINARY_NAME} produces {@code "[I"} / {@code "[Ljava.lang.String;"} (JVM descriptor form).
 * </ul>
 *
 * <h2 class='topic'>SIMPLE_NAME is serialize-only</h2>
 *
 * <p>
 * {@link #SIMPLE_NAME} discards package and outer-class context and is <b>not round-trip safe</b>. The
 * parser path for this constant throws {@link UnsupportedOperationException}; use {@link #FQCN} or
 * {@link #BINARY_NAME} for round-trippable wires.
 *
 * <h2 class='topic'>Precedence (highest to lowest)</h2>
 * <ol>
 * 	<li>{@link MarshalledProp#classFormat() @MarshalledProp(classFormat=…)} on the bean property.
 * 	<li>{@link Marshalled#classFormat() @Marshalled(classFormat=…)} on the bean class.
 * 	<li>{@link MarshalledConfig#classFormat() @MarshalledConfig(classFormat=…)} on
 * 		<code><ja>@Rest</ja></code>-annotated classes / methods.
 * 	<li>Programmatic {@link MarshallingContext.Builder#classFormat(ClassFormat)}.
 * 	<li>Environment variable <c>MarshallingContext.classFormat</c>.
 * 	<li>The default constant ({@link #FQCN}).
 * </ol>
 *
 * <h2 class='topic'>Parser leniency</h2>
 *
 * <p>
 * Parsers SHALL try {@link Class#forName(String, boolean, ClassLoader)} first regardless of the
 * parser-side {@code ClassFormat} setting — this handles {@link #BINARY_NAME} and most {@link #FQCN}
 * inputs unambiguously. For nested-type {@link #FQCN} input ({@code "java.util.Map.Entry"}), the parser
 * walks back through dotted segments from right to left, replacing each uppercase-prefixed dot with
 * {@code $} and retrying — this resolves multi-level nesting like
 * {@code "com.example.Outer.Inner.Deepest"} to {@code com.example.Outer$Inner$Deepest}.  For
 * {@link #FQCN} array input the parser strips trailing {@code []} pairs, resolves the leaf component
 * type (including primitives like {@code "int"}), and rebuilds the array via {@link Class#arrayType()}
 * — so {@code "int[]"} resolves to {@code int[].class} and {@code "java.lang.String[][]"} resolves to
 * {@code String[][].class}.
 *
 * <h2 class='topic'>Class-name guard</h2>
 *
 * <p>
 * Parsed names are resolved without running static initializers.  When no guard is configured, a built-in default guard
 * ({@link #isDefaultClassNameAllowed(String)}) declines names in platform-internal, reflection, scripting and process-control
 * packages, and class-loader and module types.  Names longer than {@link #MAX_NAME_LENGTH} characters, array names with more than {@link #MAX_ARRAY_DIMENSIONS}
 * dimensions, and nested-type names that would need more than {@link #MAX_NESTED_ATTEMPTS} retries are treated as unresolvable.
 * To restrict which types may be resolved further, set
 * {@link MarshallingContext.Builder#classNameGuard(Predicate)} on the serializer or parser; the parse path then vets
 * every candidate name with that guard through {@link #parse(String, ClassFormat, ClassLoader, Predicate)}.
 *
 * <h2 class='topic'>Binary serializers</h2>
 *
 * <p>
 * Binary serializers (BSON / CBOR / MsgPack / Prototext / Parquet) emit a UTF-8 string regardless of this
 * setting — there is no native {@code Class} wire type in any supported binary format.
 */
public enum ClassFormat {

	/** Sentinel meaning "no value configured" — falls through to the next-higher precedence level. */
	NOT_SET,

	/**
	 * Canonical fully-qualified name with dotted nested-type separators (the default).
	 *
	 * <p>
	 * Uses {@link Class#getCanonicalName()} when available; falls back to {@link Class#getName()} for
	 * local / anonymous classes where {@code getCanonicalName()} returns {@code null}.
	 *
	 * <h4 class='figure'>Example:</h4>
	 * <p class='bcode'>
	 * 	java.lang.String
	 * 	java.util.Map.Entry
	 * 	int[]
	 * </p>
	 */
	FQCN,

	/**
	 * JVM binary name per {@link Class#getName()}.
	 *
	 * <h4 class='figure'>Example:</h4>
	 * <p class='bcode'>
	 * 	java.lang.String
	 * 	java.util.Map$Entry
	 * 	[Ljava.lang.String;
	 * 	[I
	 * </p>
	 *
	 * <p>
	 * Identical to {@link #FQCN} for top-level non-array reference types; diverges for nested types
	 * ({@code $} vs {@code .}) and arrays (JVM descriptor vs {@code Type[]} form).
	 */
	BINARY_NAME,

	/**
	 * Unqualified simple name per {@link Class#getSimpleName()}.
	 *
	 * <h4 class='figure'>Example:</h4>
	 * <p class='bcode'>
	 * 	java.lang.String
	 * 	Entry
	 * 	int
	 * </p>
	 *
	 * <p>
	 * <b>Serialize-only.</b> The parser path for this constant throws
	 * {@link UnsupportedOperationException} — there is no defensible way to resolve {@code "Map"} back
	 * to a unique {@link Class} without a registry hint, and adding such a hint is out of scope.
	 */
	SIMPLE_NAME;

	/** Maximum accepted length of a class name on the parser path. */
	public static final int MAX_NAME_LENGTH = 4096;

	/** Maximum accepted number of array dimensions on the parser path (the JVM limit). */
	public static final int MAX_ARRAY_DIMENSIONS = 255;

	/** Maximum number of nested-type rewrite attempts made for one name. */
	public static final int MAX_NESTED_ATTEMPTS = 16;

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
		if (name == null || name.length() > MAX_NAME_LENGTH)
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

	/**
	 * Formats the specified {@link Class} using this format.
	 *
	 * <p>
	 * {@link #NOT_SET} / {@code null} format are treated as {@link #FQCN}.
	 *
	 * @param value The value to format. Can be <jk>null</jk> (returns <jk>null</jk>).
	 * @param format The configured format. Can be <jk>null</jk> (treated as {@link #FQCN}).
	 * @return The formatted wire representation, or <jk>null</jk> if {@code value} is <jk>null</jk>.
	 */
	public static String format(Class<?> value, ClassFormat format) {
		if (value == null)
			return null;
		var fmt = format == null ? FQCN : format;
		return switch (fmt) {
			case NOT_SET, FQCN -> {
				// getCanonicalName() returns null for local / anonymous classes; fall back to binary name.
				var canonical = value.getCanonicalName();
				yield canonical != null ? canonical : value.getName();
			}
			case BINARY_NAME -> value.getName();
			case SIMPLE_NAME -> value.getSimpleName();
		};
	}

	/**
	 * Parses the specified wire value into a {@link Class}.
	 *
	 * <p>
	 * Lenient parsing — handles every shape produced by {@link #format(Class, ClassFormat)} for the
	 * round-trippable formats ({@link #FQCN} and {@link #BINARY_NAME}), and accepts cross-form input
	 * as well (an {@link #FQCN} parser still resolves {@link #BINARY_NAME} input and vice versa).
	 *
	 * <p>
	 * Resolution steps:
	 * <ol>
	 * 	<li>Strip trailing {@code []} pairs ({@link #FQCN} array form), tracking dimension count.  Empty
	 * 		brackets at the leading edge (JVM descriptor form like {@code "[I"} /
	 * 		{@code "[Ljava.lang.String;"}) are left to {@link Class#forName(String, boolean, ClassLoader)}
	 * 		because that method already handles them.
	 * 	<li>Resolve the leaf component:
	 * 		<ul>
	 * 			<li>If the leaf names a primitive type ({@code "int"}, {@code "boolean"}, etc. — emitted
	 * 				by {@link #FQCN} for primitive arrays), return the corresponding {@code TYPE} class.
	 * 			<li>Otherwise try {@link Class#forName(String, boolean, ClassLoader)} directly.
	 * 			<li>On failure, walk dots from right to left, replacing each uppercase-prefixed dot with
	 * 				{@code $} (cumulatively — already-replaced dots stay replaced) and retrying.  This
	 * 				resolves multi-level nesting like {@code "com.example.Outer.Inner.Deepest"} to
	 * 				{@code com.example.Outer$Inner$Deepest}.  Dots whose trailing segment starts with a
	 * 				lowercase letter are treated as package boundaries and skipped.
	 * 		</ul>
	 * 	<li>Apply {@link Class#arrayType()} once per stripped dimension to rebuild the array class.
	 * </ol>
	 *
	 * <p>
	 * {@link #SIMPLE_NAME} is not supported on the parser side — throws
	 * {@link UnsupportedOperationException}.
	 *
	 * @param value The wire value. Can be <jk>null</jk> or blank (returns <jk>null</jk>).
	 * @param format The configured format hint. Can be <jk>null</jk> (treated as {@link #FQCN}).
	 * @param classLoader The class loader. Can be <jk>null</jk> (uses
	 *   {@link Thread#getContextClassLoader() context class loader}).
	 * @return The parsed {@link Class}, or <jk>null</jk> if {@code value} is <jk>null</jk> or blank.
	 * @throws IllegalArgumentException If the value cannot be resolved.
	 * @throws UnsupportedOperationException If {@code format} is {@link #SIMPLE_NAME}.
	 */
	public static Class<?> parse(String value, ClassFormat format, ClassLoader classLoader) {
		return parse(value, format, classLoader, null);
	}

	/**
	 * Parses the specified wire value into a {@link Class}, vetting each candidate name with a guard.
	 *
	 * <p>
	 * Same as {@link #parse(String, ClassFormat, ClassLoader)}, except that every candidate class name (including the
	 * nested-type <c>$</c>-rewritten forms) is passed to {@code classNameGuard} before it is given to
	 * {@link Class#forName(String, boolean, ClassLoader)}.  Names the guard rejects are treated as unresolvable.
	 * Primitive names such as {@code "int"} are not vetted.
	 *
	 * <p>
	 * Serializers and parsers pass the guard set with {@link MarshallingContext.Builder#classNameGuard(Predicate)}.
	 *
	 * @param value The wire value. Can be <jk>null</jk> or blank (returns <jk>null</jk>).
	 * @param format The configured format hint. Can be <jk>null</jk> (treated as {@link #FQCN}).
	 * @param classLoader The class loader. Can be <jk>null</jk> (uses
	 *   {@link Thread#getContextClassLoader() context class loader}).
	 * @param classNameGuard The guard returning <jk>true</jk> for permitted class names.
	 * 	<br>Can be <jk>null</jk> (the built-in default guard is used).
	 * @return The parsed {@link Class}, or <jk>null</jk> if {@code value} is <jk>null</jk> or blank.
	 * @throws IllegalArgumentException If the value cannot be resolved or the guard rejects it.
	 * @throws UnsupportedOperationException If {@code format} is {@link #SIMPLE_NAME}.
	 */
	public static Class<?> parse(String value, ClassFormat format, ClassLoader classLoader, Predicate<String> classNameGuard) {
		if (value == null)
			return null;
		var s = value.trim();
		if (s.isEmpty())
			return null;
		var fmt = format == null ? FQCN : format;
		if (fmt == SIMPLE_NAME)
			throw new UnsupportedOperationException("SIMPLE_NAME is serialize-only — use FQCN or BINARY_NAME for round-trippable wires");
		if (s.length() > MAX_NAME_LENGTH)
			throw iaex("Could not resolve class: name is too long");
		var cl = classLoader != null ? classLoader : Thread.currentThread().getContextClassLoader();
		Predicate<String> guard = classNameGuard != null ? classNameGuard : ClassFormat::isDefaultClassNameAllowed;
		try {
			var result = resolveWithArraySuffix(s, cl, guard);
			if (classNameGuard == null && isDefaultDeniedType(result))
				throw new ClassNotFoundException("class not permitted");
			return result;
		} catch (ClassNotFoundException firstAttempt) {
			throw iaex("Could not resolve class '%s' for format %s: %s", abbreviate(value, 128), format, abbreviate(firstAttempt.getMessage(), 128));
		}
	}

	/**
	 * Strips trailing {@code []} pairs from the FQCN array form, resolves the leaf component, then
	 * rebuilds the array dimensions via {@link Class#arrayType()}.
	 *
	 * <p>
	 * Inputs that don't end in {@code []} (top-level classes and JVM-descriptor array forms like
	 * {@code "[I"}) pass straight through to {@link #resolveLeaf(String, ClassLoader, Predicate)}.
	 */
	private static Class<?> resolveWithArraySuffix(String s, ClassLoader cl, Predicate<String> guard) throws ClassNotFoundException {
		var dims = 0;
		var leaf = s;
		while (leaf.endsWith("[]")) {
			if (++dims > MAX_ARRAY_DIMENSIONS)
				throw new ClassNotFoundException(s.substring(0, Math.min(s.length(), 64)));

			leaf = leaf.substring(0, leaf.length() - 2);
		}
		if (dims == 0)
			return resolveLeaf(s, cl, guard);
		if (leaf.isEmpty())
			throw new ClassNotFoundException(s);
		var result = resolveLeaf(leaf, cl, guard);
		for (var i = 0; i < dims; i++)
			result = result.arrayType();
		return result;
	}

	/**
	 * Resolves a non-array leaf token to a {@link Class}.
	 *
	 * <p>
	 * Checks the primitive-name table first ({@link #FQCN} emits {@code "int"} / {@code "boolean"} /
	 * etc. for primitive array leafs), then falls through to {@link Class#forName(String, boolean,
	 * ClassLoader)} with a multi-level nested-type fallback heuristic.
	 */
	private static Class<?> resolveLeaf(String s, ClassLoader cl, Predicate<String> guard) throws ClassNotFoundException {
		var prim = primitiveByName(s);
		if (prim != null)
			return prim;
		if (! isAllowed(guard, s))
			throw new ClassNotFoundException(s);
		try {
			// Resolve without initializing — a parsed name must never trigger a target type's static initializer.
			return Class.forName(s, false, cl);
		} catch (ClassNotFoundException firstAttempt) {
			var nested = nestedTypeFallback(s, cl, guard);
			if (nested != null)
				return nested;
			throw firstAttempt;
		}
	}

	/**
	 * Walks dots from right to left, replacing each uppercase-prefixed dot with {@code $} and retrying
	 * {@link Class#forName(String, boolean, ClassLoader)}.  Replacements accumulate — once a dot has
	 * been replaced, it stays replaced for subsequent iterations — so multi-level nesting like
	 * {@code "Outer.Inner.Deepest"} resolves to {@code "Outer$Inner$Deepest"}.
	 *
	 * <p>
	 * Returns <jk>null</jk> if no rewrite resolves to a loadable class.  Dots whose trailing segment
	 * starts with a lowercase letter are treated as package boundaries and left alone.
	 */
	private static Class<?> nestedTypeFallback(String s, ClassLoader cl, Predicate<String> guard) {
		var chars = s.toCharArray();
		var attempts = 0;
		for (var i = chars.length - 1; i > 0; i--) {
			if (chars[i] == '.' && i + 1 < chars.length && Character.isUpperCase(chars[i + 1])) {
				if (++attempts > MAX_NESTED_ATTEMPTS)
					return null;
				chars[i] = '$';
				var candidate = new String(chars);
				if (! isAllowed(guard, candidate))
					continue;
				try {
					return Class.forName(candidate, false, cl);
				} catch (@SuppressWarnings("unused") ClassNotFoundException ignored) {
					// Keep walking; the previous-dot replacement persists in chars so deeper nesting can resolve.
				}
			}
		}
		return null;
	}

	/**
	 * Returns <jk>true</jk> if the resolved type (or array component type) is a class loader or module type,
	 * regardless of the name it was resolved from.
	 */
	static boolean isDefaultDeniedType(Class<?> type) {
		var c = type;
		while (c.isArray())
			c = c.getComponentType();
		return ClassLoader.class.isAssignableFrom(c) || Module.class.isAssignableFrom(c) || ModuleLayer.class.isAssignableFrom(c);
	}

	private static boolean isAllowed(Predicate<String> guard, String name) {
		return guard == null || guard.test(name);
	}

	private static Class<?> primitiveByName(String s) {
		return switch (s) {
			case "boolean" -> boolean.class;
			case "byte" -> byte.class;
			case "char" -> char.class;
			case "short" -> short.class;
			case "int" -> int.class;
			case "long" -> long.class;
			case "float" -> float.class;
			case "double" -> double.class;
			case "void" -> void.class;
			default -> null;
		};
	}

	/**
	 * Returns <jk>true</jk> if this format emits a numeric wire value.
	 *
	 * <p>
	 * Always <jk>false</jk> — every constant emits a textual representation.
	 *
	 * @return <jk>false</jk>.
	 */
	@SuppressWarnings({
		"java:S3400", // Same rationale — must remain an instance method, not a constant, to match the cross-Format API contract.
		"static-method" // Kept as an instance method for polymorphic-by-convention symmetry with the other Format classes (BigNumberFormat, FloatFormat, DurationFormat, etc.) where isNumeric() depends on the enum constant.
	})
	public boolean isNumeric() {
		return false;
	}
}
