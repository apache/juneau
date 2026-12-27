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
package org.apache.juneau.commons.reflect;

import static java.util.Collections.*;
import static java.util.stream.Collectors.*;
import static java.util.stream.Stream.*;
import static org.apache.juneau.commons.function.Suppliers.*;
import static org.apache.juneau.commons.reflect.ClassArrayFormat.*;
import static org.apache.juneau.commons.reflect.ClassNameFormat.*;
import static org.apache.juneau.commons.utils.AnnotationUtils.*;
import static org.apache.juneau.commons.utils.ClassUtils.*;
import static org.apache.juneau.commons.utils.CollectionUtils.*;
import static org.apache.juneau.commons.utils.CollectionUtils.list;
import static org.apache.juneau.commons.utils.CollectionUtils.toList;
import static org.apache.juneau.commons.utils.Shorts.*;
import static org.apache.juneau.commons.utils.Shorts.eqa;
import static org.apache.juneau.commons.utils.Shorts.eqic;
import static org.apache.juneau.commons.utils.Shorts.neq;
import static org.apache.juneau.commons.utils.Shorts.eq;

import java.lang.annotation.*;
import java.lang.reflect.*;
import java.security.*;
import java.util.*;
import java.util.function.*;
import java.util.stream.*;

import org.apache.juneau.commons.collections.*;
import org.apache.juneau.commons.inject.*;

/**
 * Lightweight utility class for introspecting information about a class.
 *
 * <p>
 * Provides various convenience methods for introspecting fields/methods/annotations
 * that aren't provided by the standard Java reflection APIs.
 *
 * <p>
 * Objects are designed to be lightweight to create and threadsafe.
 *
 * <h2 class='figure'>Example:</h2>
 * <p class='bjava'>
 * 	<jc>// Wrap our class inside a ClassInfo.</jc>
 * 	ClassInfo <jv>classInfo</jv> = ClassInfo.<jsm>of</jsm>(MyClass.<jk>class</jk>);
 *
 * 	<jc>// Get all methods in parent-to-child order, sorted alphabetically per class.</jc>
 * 	<jk>for</jk> (MethodInfo <jv>methodInfo</jv> : <jv>classInfo</jv>.getAllMethods()) {
 * 		<jc>// Do something with it.</jc>
 * 	}
 *
 * 	<jc>// Get all class-level annotations in parent-to-child order.</jc>
 * 	<jk>for</jk> (MyAnnotation <jv>annotation</jv> : <jv>classInfo</jv>.getAnnotations(MyAnnotation.<jk>class</jk>)) {
 * 		<jc>// Do something with it.</jc>
 * 	}
 * </p>
 *
 */
@SuppressWarnings({
	"java:S115", // Constants use UPPER_snakeCase naming convention
	"java:S1192", // Duplicated literals (argument/property names) read more clearly inline than as constants
	"java:S1452", // Wildcard required - List<AnnotationInfo<? extends Annotation>>, List<TypeVariable<?>>
	"java:S3776", // appendNameFormatted(), getParameterType() and findToString() resolve class names/type variables/toString methods through many branching cases
	"java:S6539", // Monster class; ClassInfo is intentionally a single cohesive reflection-metadata facade over Class
	"javabugs:S2259", // of(Object) requires a non-null object, and findParents() loops only while nn(pc) holds; list() is never null.
	"rawtypes", // Raw types necessary for generic type handling
	"unchecked" // Type erasure requires unchecked casts
})
public non-sealed class ClassInfo extends ElementInfo implements Annotatable, Type, Comparable<ClassInfo> {

	private static final Cache<Class,ClassInfo> CACHE = Cache.of(Class.class, ClassInfo.class).build();

	private static final Map<Class<?>,Class<?>> pmap1 = new HashMap<>();
	private static final Map<Class<?>,Class<?>> pmap2 = new HashMap<>();

	static {
		pmap1.put(boolean.class, Boolean.class);
		pmap1.put(byte.class, Byte.class);
		pmap1.put(short.class, Short.class);
		pmap1.put(char.class, Character.class);
		pmap1.put(int.class, Integer.class);
		pmap1.put(long.class, Long.class);
		pmap1.put(float.class, Float.class);
		pmap1.put(double.class, Double.class);
		pmap2.put(Boolean.class, boolean.class);
		pmap2.put(Byte.class, byte.class);
		pmap2.put(Short.class, short.class);
		pmap2.put(Character.class, char.class);
		pmap2.put(Integer.class, int.class);
		pmap2.put(Long.class, long.class);
		pmap2.put(Float.class, float.class);
		pmap2.put(Double.class, double.class);
	}

	// @formatter:off
	private static final Map<Class,Object> primitiveDefaultMap =
		mapBuilder(Class.class,Object.class)
			.unmodifiable()
			.add(Boolean.TYPE, false)
			.add(Character.TYPE, (char)0)
			.add(Short.TYPE, (short)0)
			.add(Integer.TYPE, 0)
			.add(Long.TYPE, 0L)
			.add(Float.TYPE, 0f)
			.add(Double.TYPE, 0d)
			.add(Byte.TYPE, (byte)0)
			.add(Boolean.class, false)
			.add(Character.class, (char)0)
			.add(Short.class, (short)0)
			.add(Integer.class, 0)
			.add(Long.class, 0L)
			.add(Float.class, 0f)
			.add(Double.class, 0d)
			.add(Byte.class, (byte)0)
			.build();
	// @formatter:on

	/**
	 * Returns a class info wrapper around the specified class type.
	 *
	 * @param inner The class type.  Can be <jk>null</jk> if <c>innerType</c> is specified.
	 * @param innerType The generic type (if parameterized type).  Can be <jk>null</jk> if <c>inner</c> is specified.
	 * @return The constructed class info.
	 */
	public static ClassInfo of(Class<?> inner, Type innerType) {
		if (inner == innerType)
			return of(inner);
		if (inner != null)
			return new ClassInfoTyped<>(inner, innerType);
		return new ClassInfo(null, innerType);
	}

	/**
	 * Returns a class info wrapper around the specified class type.
	 *
	 * @param <T> The class type.
	 * @param inner The class type.
	 * @return The constructed class info.
	 */
	public static <T> ClassInfoTyped<T> of(Class<T> inner) {
		return (ClassInfoTyped<T>) CACHE.get(inner, () -> new ClassInfoTyped<>(inner));
	}

	/**
	 * Same as using the constructor, but operates on an object instance.
	 *
	 * @param object The class instance.
	 * @return The constructed class info.
	 */
	public static ClassInfo of(Object object) {
		return of(object instanceof Class object2 ? (Class<?>)object2 : object.getClass());
	}

	/**
	 * Returns a class info wrapper around the specified class type.
	 *
	 * @param innerType The class type.
	 * @return The constructed class info.
	 */
	public static ClassInfo of(Type innerType) {
		if (innerType instanceof Class<?> innerType2)
			return of(innerType2);
		return new ClassInfo(toClass(innerType), innerType);
	}

	/**
	 * Same as {@link #of(Object)} but attempts to deproxify the object if it's wrapped in a CGLIB proxy.
	 *
	 * @param object The class instance.
	 * @return The constructed class info.
	 */
	@SuppressWarnings({
		"java:S9358" // The branches call different of(..) overloads (Object versus Type); merging the arguments would change which one runs.
	})
	public static ClassInfo ofProxy(Object object) {
		var inner = getProxyFor(object);
		return inner == null ? ClassInfo.of(object) : ClassInfo.of(inner);
	}

	private final Type innerType;  // The underlying Type object (may be Class, ParameterizedType, GenericArrayType, etc.).
	private final Class<?> inner;  // The underlying Class object (null for non-class types like TypeVariable).
	private final boolean isParameterizedType;  // True if this represents a ParameterizedType (e.g., List<String>).

	private final Supplier<Integer> dimensions;  // Number of array dimensions (0 if not an array).
	private final Supplier<ClassInfo> componentType;  // Base component type for arrays (e.g., String for String[][]), also handles GenericArrayType.  Cached and never null.
	private final Supplier<PackageInfo> packageInfo;  // The package this class belongs to (null for primitive types and arrays).
	private final Supplier<List<ClassInfo>> parents;  // All superclasses of this class in child-to-parent order, starting with this class.
	private final Supplier<List<AnnotationInfo>> declaredAnnotations;  // All annotations declared directly on this class, wrapped in AnnotationInfo.
	private final Supplier<String> nameFull;  // Fully qualified class name with generics (e.g., "java.util.List<java.lang.String>").
	private final Supplier<String> nameShort;  // Simple class name with generics (e.g., "List<String>").
	private final Supplier<String> nameReadable;  // Human-readable class name without generics (e.g., "List").
	private final Supplier<String> toString;  // String representation with modifiers, class type, name, and type parameters.
	private final Supplier<List<ClassInfo>> declaredInterfaces;  // All interfaces declared directly by this class.
	private final Supplier<List<ClassInfo>> interfaces;  // All interfaces implemented by this class and its parents, in child-to-parent order.
	private final Supplier<List<ClassInfo>> allParents;  // All parent classes and interfaces, classes first, then in child-to-parent order.
	private final Supplier<List<ClassInfo>> parentsAndInterfaces;  // All parent classes and interfaces with proper traversal of interface hierarchy to avoid duplicates.
	private final Supplier<List<AnnotationInfo<? extends Annotation>>> annotationInfos;  // All annotations on this class and parent classes/interfaces in child-to-parent order.
	private final Supplier<List<RecordComponent>> recordComponents;  // All record components if this is a record class (Java 14+).
	private final Supplier<List<Type>> genericInterfaces;  // All generic interface types (e.g., List<String> implements Comparable<List<String>>).
	private final Supplier<List<TypeVariable<?>>> typeParameters;  // All type parameters declared on this class (e.g., <T,U> in class Foo<T,U>).
	private final Supplier<List<AnnotatedType>> annotatedInterfaces;  // All annotated interface types with their annotations.
	private final Supplier<List<Object>> signers;  // All signers of this class (for signed JARs).
	private final Supplier<List<MethodInfo>> publicMethods;  // All public methods on this class and inherited, excluding Object methods.
	private final Supplier<List<MethodInfo>> declaredMethods;  // All methods declared directly on this class (public, protected, package, private).
	private final Supplier<List<MethodInfo>> allMethods;  // All methods from this class and all parents, in child-to-parent order.
	private final Supplier<List<MethodInfo>> allMethodsTopDown;  // All methods from this class and all parents, in parent-to-child order.
	private final Supplier<List<FieldInfo>> publicFields;  // All public fields from this class and parents, deduplicated by name (child wins).
	private final Supplier<List<FieldInfo>> declaredFields;  // All fields declared directly on this class (public, protected, package, private).
	private final Supplier<List<FieldInfo>> declaredFieldsInDeclarationOrder;  // Same as declaredFields, but in JVM-reported (declaration) order instead of alphabetical.
	private final Supplier<List<FieldInfo>> allFields;  // All fields from this class and all parents, in parent-to-child order.
	private final Supplier<List<ConstructorInfo>> publicConstructors;  // All public constructors declared on this class.
	private final Supplier<List<ConstructorInfo>> declaredConstructors;  // All constructors declared on this class (public, protected, package, private).
	private final Supplier<MethodInfo> repeatedAnnotationMethod;  // The repeated annotation method (value()) if this class is a @Repeatable container.
	private final Cache<Method,MethodInfo> methodCache;  // Cache of wrapped Method objects.
	private final Cache<Field,FieldInfo> fieldCache;  // Cache of wrapped Field objects.
	private final Cache<Constructor,ConstructorInfo> constructorCache;  // Cache of wrapped Constructor objects.

	/**
	 * Constructor.
	 *
	 * @param inner The class type.  Can be <jk>null</jk> if <c>innerType</c> is specified.
	 * @param innerType The generic type (if parameterized type).  Can be <jk>null</jk> if <c>inner</c> is specified.
	 */
	protected ClassInfo(Class<?> inner, Type innerType) {
		// @formatter:off
		super(inner == null ? 0 : inner.getModifiers());
		req(inner != null || innerType != null, "At least one of inner or innerType must be specified.");
		this.innerType = innerType;
		this.inner = inner;
		this.isParameterizedType = innerType instanceof ParameterizedType;
		this.dimensions = memoize(this::findDimensions);
		this.componentType = memoize(this::findComponentType);
		this.packageInfo = memoize(() -> o(inner).map(Class::getPackage).filter(p -> p != null).map(PackageInfo::of).orElse(null));  // PackageInfo may be null for primitive types and arrays.
		this.parents = memoize(this::findParents);
		this.declaredAnnotations = memoize(() -> (List)o(inner).map(x -> u(l(x.getDeclaredAnnotations()))).orElse(emptyList()).stream().flatMap(a -> streamRepeated(a)).map(a -> ai(this, a)).toList());
		this.nameFull = memoize(() -> getNameFormatted(FULL, true, '$', BRACKETS));
		this.nameShort = memoize(() -> getNameFormatted(SHORT, true, '$', BRACKETS));
		this.nameReadable = memoize(() -> getNameFormatted(SIMPLE, false, '$', WORD));
		this.toString = memoize(this::findToString);
		this.declaredInterfaces = memoize(() -> o(inner).map(x -> stream(x.getGenericInterfaces()).map(ClassInfo::of).map(ClassInfo.class::cast).toList()).orElse(emptyList()));
		this.interfaces = memoize(() -> getParents().stream().flatMap(x -> x.getDeclaredInterfaces().stream()).flatMap(ci2 -> concat(Stream.of(ci2), ci2.getInterfaces().stream())).distinct().toList());
		this.allParents = memoize(() -> concat(getParents().stream(), getInterfaces().stream()).toList());
		this.parentsAndInterfaces = memoize(this::findParentsAndInterfaces);
		this.annotationInfos = memoize(this::findAnnotations);
		this.recordComponents = memoize(() -> o(inner).filter(Class::isRecord).map(x -> u(l(x.getRecordComponents()))).orElse(emptyList()));
		this.genericInterfaces = memoize(() -> o(inner).map(x -> u(l(x.getGenericInterfaces()))).orElse(emptyList()));
		this.typeParameters = memoize(() -> o(inner).map(x -> u(l((TypeVariable<?>[])x.getTypeParameters()))).orElse(emptyList()));
		this.annotatedInterfaces = memoize(() -> o(inner).map(x -> u(l(x.getAnnotatedInterfaces()))).orElse(emptyList()));
		this.signers = memoize(() -> o(inner).map(Class::getSigners).map(x -> u(l(x))).orElse(emptyList()));
		this.publicMethods = memoize(() -> o(inner).map(x -> stream(x.getMethods()).filter(m -> neq(m.getDeclaringClass(), Object.class)).map(this::getMethod).sorted().toList()).orElse(emptyList()));
		this.declaredMethods = memoize(() -> o(inner).map(x -> stream(x.getDeclaredMethods()).filter(m -> neq("$jacocoInit", m.getName())).map(this::getMethod).sorted().toList()).orElse(emptyList()));
		this.allMethods = memoize(() -> allParents.get().stream().flatMap(c2 -> c2.getDeclaredMethods().stream()).toList());
		this.allMethodsTopDown = memoize(() -> rstream(getAllParents()).flatMap(c2 -> c2.getDeclaredMethods().stream()).toList());
		this.publicFields = memoize(() -> parents.get().stream().flatMap(c2 -> c2.getDeclaredFields().stream()).filter(f -> f.isPublic() && neq("$jacocoData", f.getName())).collect(toMap(FieldInfo::getName, x -> x, (a, b) -> a, LinkedHashMap::new)).values().stream().sorted().toList());
		this.declaredFields = memoize(() -> o(inner).map(x -> stream(x.getDeclaredFields()).filter(f -> neq("$jacocoData", f.getName())).map(this::getField).sorted().toList()).orElse(emptyList()));
		this.declaredFieldsInDeclarationOrder = memoize(() -> o(inner).map(x -> stream(x.getDeclaredFields()).filter(f -> neq("$jacocoData", f.getName())).map(this::getField).toList()).orElse(emptyList()));
		this.allFields = memoize(() -> rstream(allParents.get()).flatMap(c2 -> c2.getDeclaredFields().stream()).toList());
		this.publicConstructors = memoize(() -> o(inner).map(x -> stream(x.getConstructors()).map(this::getConstructor).sorted().toList()).orElse(emptyList()));
		this.declaredConstructors = memoize(() -> o(inner).map(x -> stream(x.getDeclaredConstructors()).map(this::getConstructor).sorted().toList()).orElse(emptyList()));
		this.repeatedAnnotationMethod = memoize(this::findRepeatedAnnotationMethod);
		this.methodCache = Cache.of(Method.class, MethodInfo.class).build();
		this.fieldCache = Cache.of(Field.class, FieldInfo.class).build();
		this.constructorCache = Cache.of(Constructor.class, ConstructorInfo.class).build();
		// @formatter:on
	}

	/**
	 * Appends a formatted class name to a StringBuilder with configurable options.
	 *
	 * <p>
	 * This is the core implementation method used by all other name formatting methods.
	 * Using this method directly avoids String allocations when building complex strings.
	 * The method is recursive to handle nested generic type parameters.
	 *
	 * <h4 class='section'>Example:</h4>
	 * <p class='bjava'>
	 * 	StringBuilder sb = <jk>new</jk> StringBuilder();
	 * 	sb.append(<js>"Class: "</js>);
	 * 	ClassInfo.<jsm>of</jsm>(HashMap.<jk>class</jk>).appendFormattedName(sb, ClassNameFormat.<jsf>FULL</jsf>, <jk>true</jk>, '$', ClassArrayFormat.<jsf>BRACKETS</jsf>);
	 * 	<jc>// sb now contains: "Class: java.util.HashMap"</jc>
	 * </p>
	 *
	 * @param sb
	 * 	The StringBuilder to append to.
	 * @param nameFormat
	 * 	Controls which parts of the class name to include (package, outer classes).
	 * @param includeTypeParams
	 * 	If <jk>true</jk>, include generic type parameters recursively.
	 * @param separator
	 * 	Character to use between outer and inner class names.
	 * 	<br>Ignored when <c>nameFormat</c> is {@link ClassNameFormat#SIMPLE}.
	 * @param arrayFormat
	 * 	How to format array dimensions.
	 * @return
	 * 	The same StringBuilder for method chaining.
	 */
	@SuppressWarnings({
		"java:S6541" // Synchronization not needed for local StringBuilder operations
	})
	public StringBuilder appendNameFormatted(StringBuilder sb, ClassNameFormat nameFormat, boolean includeTypeParams, char separator, ClassArrayFormat arrayFormat) {
		var dim = getDimensions();

		// Handle arrays - format component type recursively, then add array notation
		if (dim > 0) {
			var componentType2 = getComponentType();
			componentType2.appendNameFormatted(sb, nameFormat, includeTypeParams, separator, arrayFormat);

			if (arrayFormat == ClassArrayFormat.WORD) {
				for (var i = 0; i < dim; i++)
					sb.append("Array");
			} else if (arrayFormat == ClassArrayFormat.BRACKETS) {
				for (var i = 0; i < dim; i++)
					sb.append("[]");
			}
			// JVM format is already in getName() - would need special handling

			return sb;
		}

		// Get the raw class - for ParameterizedType, extract the raw type
		var ct = inner;
		if (ct == null && isParameterizedType) {
			var pt = (ParameterizedType)innerType;
			ct = (Class<?>)pt.getRawType();
		}

		// Append base class name based on format
		switch (nameFormat) {
			case FULL:
				// Full package name + outer classes
				if (nn(ct)) {
					sb.append(ct.getName());
					// Apply separator if not '$'
					if (separator != '$' && sb.indexOf("$") != -1) {
						for (var i = 0; i < sb.length(); i++) {
							if (sb.charAt(i) == '$')
								sb.setCharAt(i, separator);
						}
					}
				} else {
					sb.append(innerType.getTypeName());
				}
				break;

			case SHORT:
				// Outer classes but no package
				if (nn(ct)) {
					if (ct.isLocalClass()) {
						// Local class: recursively include all enclosing classes
						appendShortNameWithOuters(sb, of(ct.getEnclosingClass()), separator).append(separator).append(ct.getSimpleName());
					} else if (ct.isMemberClass()) {
						// Member class: recursively include all declaring classes
						appendShortNameWithOuters(sb, of(ct.getDeclaringClass()), separator).append(separator).append(ct.getSimpleName());
					} else {
						// Regular class: just simple name
						sb.append(ct.getSimpleName());
					}
				} else {
					sb.append(innerType.getTypeName());
				}
				break;

			default /* SIMPLE */:
				// Simple name only - no package, no outer classes
				if (nn(ct)) {
					sb.append(ct.getSimpleName());
				} else {
					sb.append(innerType.getTypeName());
				}
				break;
		}

		// Append type parameters if requested
		if (includeTypeParams && isParameterizedType) {
			var pt = (ParameterizedType)innerType;
			sb.append('<');
			var first = true;
			for (var t2 : pt.getActualTypeArguments()) {
				if (! first)
					sb.append(',');
				first = false;
				of(t2).appendNameFormatted(sb, nameFormat, includeTypeParams, separator, arrayFormat);
			}
			sb.append('>');
		}

		return sb;
	}

	/**
	 * Helper method to recursively append short name with all outer classes for SHORT format.
	 * This ensures multiply-nested classes include all outer class names.
	 *
	 * @param sb The StringBuilder to append to.
	 * @param classInfo The ClassInfo to append.
	 * @param separator The separator character between outer and inner classes.
	 */
	private StringBuilder appendShortNameWithOuters(StringBuilder sb, ClassInfo classInfo, char separator) {
		var ct = classInfo.inner();
		if (ct == null) {
			sb.append(classInfo.getNameSimple());
			return sb;
		}

		if (ct.isLocalClass()) {
			appendShortNameWithOuters(sb, of(ct.getEnclosingClass()), separator).append(separator).append(ct.getSimpleName());
		} else if (ct.isMemberClass()) {
			appendShortNameWithOuters(sb, of(ct.getDeclaringClass()), separator).append(separator).append(ct.getSimpleName());
		} else {
			sb.append(ct.getSimpleName());
		}
		return sb;
	}

	/**
	 * Returns a {@link ClassInfo} for an array type whose component type is this class.
	 *
	 * @return A {@link ClassInfo} representing an array type whose component type is this class.
	 */
	public ClassInfo arrayType() {
		if (inner == null)
			return null;
		return of(inner.arrayType());
	}

	/**
	 * Casts this {@link ClassInfo} object to represent a subclass of the class represented by the specified class object.
	 *
	 * @param <U> The type to cast to.
	 * @param clazz The class of the type to cast to.
	 * @return This {@link ClassInfo} object, cast to represent a subclass of the specified class object.
	 * @throws ClassCastException If this class is not assignable to the specified class.
	 */
	public <U> ClassInfo asSubclass(Class<U> clazz) {
		if (inner == null)
			return null;
		inner.asSubclass(clazz);  // Throws ClassCastException if not assignable
		return this;
	}

	/**
	 * Returns <jk>true</jk> if this type can be used as a parameter for the specified object.
	 *
	 * <p>
	 * For null values, returns <jk>true</jk> unless this type is a primitive
	 * (since primitives cannot accept null values in Java).
	 *
	 * <h4 class='section'>Examples:</h4>
	 * <ul class='spaced-list'>
	 * 	<li><c>ClassInfo.of(String.class).canAcceptArg("foo")</c> - returns <jk>true</jk>
	 * 	<li><c>ClassInfo.of(String.class).canAcceptArg(null)</c> - returns <jk>true</jk>
	 * 	<li><c>ClassInfo.of(int.class).canAcceptArg(5)</c> - returns <jk>true</jk>
	 * 	<li><c>ClassInfo.of(int.class).canAcceptArg(null)</c> - returns <jk>false</jk> (primitives can't be null)
	 * 	<li><c>ClassInfo.of(Integer.class).canAcceptArg(null)</c> - returns <jk>true</jk>
	 * </ul>
	 *
	 * @param child The argument to check.
	 * @return <jk>true</jk> if this type can be used as a parameter for the specified object.
	 */
	public boolean canAcceptArg(Object child) {
		if (inner == null)
			return false;
		if (child == null)
			return ! isPrimitive();  // Primitives can't accept null, all other types can
		if (inner.isInstance(child))
			return true;
		if (this.isPrimitive())
			return this.getWrapperIfPrimitive().isAssignableFrom(of(child).getWrapperIfPrimitive());
		return false;
	}

	/**
	 * Casts an object to the class represented by this {@link ClassInfo} object.
	 *
	 * @param <T> The type to cast to.
	 * @param obj The object to be cast.
	 * @return The object after casting, or <jk>null</jk> if obj is <jk>null</jk>.
	 * @throws ClassCastException If the object is not <jk>null</jk> and is not assignable to this class.
	 */
	public <T> T cast(Object obj) {
		return inner == null ? null : (T)inner.cast(obj);
	}

	/**
	 * Returns the component type of this class if it is an array type.
	 *
	 * <p>
	 * This is equivalent to {@link Class#getComponentType()} but returns a {@link ClassInfo} instead.
	 * Note that {@link #getComponentType()} also exists and returns the base component type for multi-dimensional arrays.
	 *
	 * @return The {@link ClassInfo} representing the component type, or <jk>null</jk> if this class does not represent an array type.
	 */
	public ClassInfo componentType() {
		if (inner == null)
			return null;
		var ct = inner.componentType();
		return ct == null ? null : of(ct);
	}

	/**
	 * Returns the descriptor string of this class.
	 *
	 * <p>
	 * The descriptor is a string representing the type of the class, as specified in JVMS 4.3.2.
	 * For example, the descriptor for <c>String</c> is <js>"Ljava/lang/String;"</js>.
	 *
	 * @return The descriptor string of this class.
	 */
	public String descriptorString() {
		return inner == null ? null : inner.descriptorString();
	}

	@Override
	public boolean equals(Object o) {
		return (o instanceof ClassInfo o2) && eq(this, o2, (x, y) -> eq(x.innerType, y.innerType));
	}

	@Override
	public int compareTo(ClassInfo o) {
		if (o == null)
			return 1;
		return cmp(getName(), o.getName());
	}

	/**
	 * Returns all fields on this class and all parent classes.
	 *
	 * <p>
	 * 	Results are ordered parent-to-child, and then alphabetical per class.
	 *
	 * @return
	 * 	All declared fields on this class.
	 * 	<br>List is unmodifiable.
	 */
	public List<FieldInfo> getAllFields() { return allFields.get(); }

	/**
	 * Returns all declared methods on this class and all parent classes in <b>child-to-parent order</b>.
	 *
	 * <p>
	 * This method returns methods of <b>all visibility levels</b> (public, protected, package-private, and private).
	 *
	 * <p>
	 * Methods are returned in <b>child-to-parent order</b> - methods from the current class appear first,
	 * followed by methods from the immediate parent, then grandparent, etc. Within each class, methods
	 * are sorted alphabetically.
	 *
	 * <h4 class='section'>Example:</h4>
	 * <p class='bjava'>
	 * 	<jc>// Given class hierarchy:</jc>
	 * 	<jk>class</jk> Parent {
	 * 		<jk>void</jk> method1() {}
	 * 		<jk>void</jk> method2() {}
	 * 	}
	 * 	<jk>class</jk> Child <jk>extends</jk> Parent {
	 * 		<jk>void</jk> method3() {}
	 * 		<jk>void</jk> method4() {}
	 * 	}
	 *
	 * 	<jc>// getAllMethods() returns in child-to-parent order:</jc>
	 * 	ClassInfo <jv>ci</jv> = ClassInfo.<jsm>of</jsm>(Child.<jk>class</jk>);
	 * 	List&lt;MethodInfo&gt; <jv>methods</jv> = <jv>ci</jv>.getAllMethods();
	 * 	<jc>// Returns: [method3, method4, method1, method2]</jc>
	 * 	<jc>//          ^Child methods^   ^Parent methods^</jc>
	 * </p>
	 *
	 * <h4 class='section'>Comparison with Similar Methods:</h4>
	 * <ul class='spaced-list'>
	 * 	<li>{@link #getDeclaredMethods()} - Returns methods declared on this class only (all visibility levels)
	 * 	<li>{@link #getAllMethods()} - Returns all methods in <b>child-to-parent order</b> ← This method
	 * 	<li>{@link #getAllMethodsTopDown()} - Returns all methods in <b>parent-to-child order</b>
	 * 	<li>{@link #getPublicMethods()} - Returns public methods only on this class and parents
	 * </ul>
	 *
	 * <h4 class='section'>Notes:</h4>
	 * <ul class='spaced-list'>
	 * 	<li>Unlike Java's {@link Class#getMethods()}, this returns methods of all visibility levels, not just public ones.
	 * 	<li>Methods from {@link Object} class are excluded from the results.
	 * 	<li>Use {@link #getAllMethodsTopDown()} if you need parent methods to appear before child methods.
	 * </ul>
	 *
	 * @return
	 * 	All declared methods on this class and all parent classes (all visibility levels).
	 * 	<br>Results are ordered child-to-parent, and then alphabetically per class.
	 * 	<br>List is unmodifiable.
	 */
	public List<MethodInfo> getAllMethods() { return allMethods.get(); }

	/**
	 * Returns all declared methods on this class and all parent classes in <b>parent-to-child order</b>.
	 *
	 * <p>
	 * This method returns methods of <b>all visibility levels</b> (public, protected, package-private, and private).
	 *
	 * <p>
	 * Methods are returned in <b>parent-to-child order</b> - methods from the most distant ancestor appear first,
	 * followed by methods from each subsequent child class, ending with methods from the current class. Within
	 * each class, methods are sorted alphabetically.
	 *
	 * <p>
	 * This ordering is useful for initialization hooks and lifecycle methods where parent methods should execute
	 * before child methods (e.g., <c>@RestInit</c>, <c>@PostConstruct</c>, etc.).
	 *
	 * <h4 class='section'>Example:</h4>
	 * <p class='bjava'>
	 * 	<jc>// Given class hierarchy:</jc>
	 * 	<jk>class</jk> Parent {
	 * 		<jk>void</jk> method1() {}
	 * 		<jk>void</jk> method2() {}
	 * 	}
	 * 	<jk>class</jk> Child <jk>extends</jk> Parent {
	 * 		<jk>void</jk> method3() {}
	 * 		<jk>void</jk> method4() {}
	 * 	}
	 *
	 * 	<jc>// getAllMethodsParentFirst() returns in parent-to-child order:</jc>
	 * 	ClassInfo <jv>ci</jv> = ClassInfo.<jsm>of</jsm>(Child.<jk>class</jk>);
	 * 	List&lt;MethodInfo&gt; <jv>methods</jv> = <jv>ci</jv>.getAllMethodsParentFirst();
	 * 	<jc>// Returns: [method1, method2, method3, method4]</jc>
	 * 	<jc>//          ^Parent methods^  ^Child methods^</jc>
	 * </p>
	 *
	 * <h4 class='section'>Comparison with Similar Methods:</h4>
	 * <ul class='spaced-list'>
	 * 	<li>{@link #getDeclaredMethods()} - Returns methods declared on this class only (all visibility levels)
	 * 	<li>{@link #getAllMethods()} - Returns all methods in <b>child-to-parent order</b>
	 * 	<li>{@link #getAllMethodsTopDown()} - Returns all methods in <b>parent-to-child order</b> ← This method
	 * 	<li>{@link #getPublicMethods()} - Returns public methods only on this class and parents
	 * </ul>
	 *
	 * <h4 class='section'>Notes:</h4>
	 * <ul class='spaced-list'>
	 * 	<li>Methods from {@link Object} class are excluded from the results.
	 * 	<li>Use {@link #getAllMethods()} if you need child methods to appear before parent methods.
	 * </ul>
	 *
	 * @return
	 * 	All declared methods on this class and all parent classes (all visibility levels).
	 * 	<br>Results are ordered parent-to-child, and then alphabetically per class.
	 * 	<br>List is unmodifiable.
	 */
	public List<MethodInfo> getAllMethodsTopDown() { return allMethodsTopDown.get(); }

	/**
	 * Returns a list including this class and all parent classes and interfaces.
	 *
	 * <p>
	 * Results are classes-before-interfaces, then child-to-parent order.
	 *
	 * @return An unmodifiable list including this class and all parent classes.
	 * 	<br>Results are ordered child-to-parent order with classes listed before interfaces.
	 */
	public List<ClassInfo> getAllParents() { return allParents.get(); }

	@Override /* Annotatable */
	public AnnotatableType getAnnotatableType() { return AnnotatableType.CLASS_TYPE; }

	/**
	 * Returns a list of {@link AnnotatedType} objects that represent the annotated interfaces
	 * implemented by this class.
	 *
	 * <p>
	 * Returns a cached, unmodifiable list.
	 * If this class represents a class or interface whose superinterfaces are annotated,
	 * the returned objects reflect the annotations used in the source code to declare the superinterfaces.
	 *
	 * @return
	 * 	An unmodifiable list of {@link AnnotatedType} objects representing the annotated superinterfaces.
	 * 	<br>Returns an empty list if this class implements no interfaces.
	 */
	public List<AnnotatedType> getAnnotatedInterfaces() { return annotatedInterfaces.get(); }

	/**
	 * Returns an {@link AnnotatedType} object that represents the annotated superclass of this class.
	 *
	 * <p>
	 * If this class represents a class type whose superclass is annotated, the returned object reflects
	 * the annotations used in the source code to declare the superclass.
	 *
	 * @return
	 * 	An {@link AnnotatedType} object representing the annotated superclass,
	 * 	or <jk>null</jk> if this class represents {@link Object}, an interface, a primitive type, or void.
	 */
	public AnnotatedType getAnnotatedSuperclass() { return inner == null ? null : inner.getAnnotatedSuperclass(); }

	/**
	 * Returns all annotations on this class and parent classes/interfaces in child-to-parent order.
	 *
	 * <p>
	 * This returns all declared annotations from:
	 * <ol>
	 * 	<li>This class
	 * 	<li>Parent classes in child-to-parent order
	 * 	<li>For each class, interfaces declared on that class and their parent interfaces
	 * 	<li>The package of this class
	 * </ol>
	 *
	 * <p>
	 * This does NOT include runtime annotations. For runtime annotation support, use
	 * {@link AnnotationProvider}.
	 *
	 * @return An unmodifiable list of all annotation infos.
	 */
	public List<AnnotationInfo<? extends Annotation>> getAnnotations() { return annotationInfos.get(); }

	/**
	 * Returns all annotations of the specified type on this class and parent classes/interfaces in child-to-parent order.
	 *
	 * <p>
	 * This returns all declared annotations from:
	 * <ol>
	 * 	<li>This class
	 * 	<li>Parent classes in child-to-parent order
	 * 	<li>For each class, interfaces declared on that class and their parent interfaces
	 * 	<li>The package of this class
	 * </ol>
	 *
	 * <p>
	 * This does NOT include runtime annotations. For runtime annotation support, use
	 * {@link AnnotationProvider}.
	 *
	 * @param <A> The annotation type.
	 * @param type The annotation type to filter by.  Must not be <jk>null</jk>.
	 * @return A stream of annotation infos of the specified type.
	 */
	public <A extends Annotation> Stream<AnnotationInfo<A>> getAnnotations(Class<A> type) {
		reqnn("type", type);
		return getAnnotations().stream().filter(a -> a.isType(type)).map(a -> (AnnotationInfo<A>)a);
	}

	/**
	 * Returns the {@link ClassLoader} for this class.
	 *
	 * <p>
	 * If this class represents a primitive type or void, <jk>null</jk> is returned.
	 *
	 * @return The class loader for this class, or <jk>null</jk> if it doesn't have one.
	 */
	public ClassLoader getClassLoader() { return inner == null ? null : inner.getClassLoader(); }

	/**
	 * Returns the base component type of this class.
	 *
	 * <p>
	 * For array types (e.g., <c>String[][]</c>), returns the deepest component type (e.g., <c>String</c>).
	 * <br>For non-array types, returns this class itself.
	 *
	 * <p>
	 * <b>Note:</b> Unlike {@link Class#getComponentType()}, this method also handles generic array types (e.g., <c>List&lt;String&gt;[]</c>)
	 * and returns the full parameterized type information (e.g., <c>List&lt;String&gt;</c>).
	 * Additionally, this method never returns <jk>null</jk> - non-array types return <jk>this</jk> instead.
	 *
	 * @return The base component type of an array, or this class if not an array.
	 */
	public ClassInfo getComponentType() { return componentType.get(); }

	/**
	 * Returns all annotations declared directly on this class, wrapped in {@link AnnotationInfo} objects.
	 *
	 * <p>
	 * This includes annotations explicitly applied to the class declaration, but excludes inherited annotations
	 * from parent classes. Each annotation is wrapped for additional functionality such as annotation member
	 * access and metadata inspection.
	 *
	 * <p>
	 * <b>Note on Repeatable Annotations:</b>
	 * Repeatable annotations (those marked with {@link Repeatable @Repeatable}) are automatically
	 * expanded into their individual annotation instances. For example, if a class has multiple {@code @Marshalled} annotations,
	 * this method returns each {@code @Marshalled} annotation separately, rather than the container annotation.
	 *
	 * @return
	 * 	An unmodifiable list of {@link AnnotationInfo} wrappers for annotations declared directly on this class.
	 * 	<br>List is empty if no annotations are declared.
	 * 	<br>Results are in declaration order.
	 * 	<br>Repeatable annotations are expanded into individual instances.
	 */
	public List<AnnotationInfo> getDeclaredAnnotations() { return declaredAnnotations.get(); }

	/**
	 * Returns the first matching declared constructor on this class.
	 *
	 * @param filter A predicate to apply to the entries to determine if value should be used.  Can be <jk>null</jk> (if null, all entries are accepted).
	 * @return The declared constructor that matches the specified predicate.
	 */
	public Optional<ConstructorInfo> getDeclaredConstructor(Predicate<ConstructorInfo> filter) {
		return declaredConstructors.get().stream().filter(x -> t(filter, x)).findFirst();
	}

	/**
	 * Returns all the constructors defined on this class.
	 *
	 * @return
	 * 	All constructors defined on this class.
	 * 	<br>List is unmodifiable.
	 */
	public List<ConstructorInfo> getDeclaredConstructors() { return declaredConstructors.get(); }

	/**
	 * Returns the first matching declared field on this class.
	 *
	 * @param filter A predicate to apply to the entries to determine if value should be used.  Can be <jk>null</jk> (if null, all entries are accepted).
	 * @return The declared field, or <jk>null</jk> if not found.
	 */
	public Optional<FieldInfo> getDeclaredField(Predicate<FieldInfo> filter) {
		return declaredFields.get().stream().filter(x -> t(filter, x)).findFirst();
	}

	/**
	 * Returns all declared fields on this class.
	 *
	 * @return
	 * 	All declared fields on this class.
	 * 	<br>Results are in alphabetical order.
	 * 	<br>List is unmodifiable.
	 */
	public List<FieldInfo> getDeclaredFields() { return declaredFields.get(); }

	/**
	 * Returns all fields declared directly on this class, in the order reported by {@link Class#getDeclaredFields()}.
	 *
	 * <p>
	 * Unlike {@link #getDeclaredFields()}, the result is <b>not</b> sorted.  On HotSpot and OpenJ9 this is source
	 * declaration order.  The JLS does not guarantee it, so treat it as an ordering <i>hint</i> only.
	 * Used by {@code BeanMeta} to seed bean properties in declaration order when unsorted properties are enabled.
	 *
	 * <h4 class='section'>Example:</h4>
	 * <p class='bjava'>
	 * 	<jk>public class</jk> MyBean {
	 * 		<jk>public</jk> String <jf>zeta</jf>;
	 * 		<jk>public int</jk> <jf>alpha</jf>;
	 * 	}
	 *
	 * 	<jc>// [zeta, alpha]</jc>
	 * 	List&lt;String&gt; <jv>names</jv> = ClassInfo.<jsm>of</jsm>(MyBean.<jk>class</jk>)
	 * 		.getDeclaredFieldsInDeclarationOrder().stream().map(FieldInfo::getName).toList();
	 * </p>
	 *
	 * @return
	 * 	All declared fields on this class (including static and private fields, excluding the jacoco probe field).
	 * 	<br>List is unmodifiable.  Elements are the same cached {@link FieldInfo} instances returned by {@link #getDeclaredFields()}.
	 */
	public List<FieldInfo> getDeclaredFieldsInDeclarationOrder() { return declaredFieldsInDeclarationOrder.get(); }

	/**
	 * Returns a list of interfaces declared on this class.
	 *
	 * <p>
	 * Does not include interfaces declared on parent classes.
	 *
	 * <p>
	 * Results are in the same order as Class.getInterfaces().
	 *
	 * @return
	 * 	An unmodifiable list of interfaces declared on this class.
	 * 	<br>Results are in the same order as {@link Class#getInterfaces()}.
	 */
	public List<ClassInfo> getDeclaredInterfaces() { return declaredInterfaces.get(); }

	/**
	 * Returns all classes and interfaces declared as members of this class.
	 *
	 * <p>
	 * This includes public, protected, default (package) access, and private classes and interfaces
	 * declared by the class, but excludes inherited classes and interfaces.
	 *
	 * @return
	 * 	An unmodifiable list of all classes and interfaces declared as members of this class.
	 * 	<br>Returns an empty list if this class declares no classes or interfaces as members.
	 */
	public List<ClassInfo> getDeclaredMemberClasses() {
		if (inner == null)
			return u(l());
		Class<?>[] classes = inner.getDeclaredClasses();
		List<ClassInfo> l = listOfSize(classes.length);
		for (Class<?> cc : classes)
			l.add(of(cc));
		return u(l);
	}

	/**
	 * Returns the first matching declared method on this class.
	 *
	 * @param filter A predicate to apply to the entries to determine if value should be used.  Can be <jk>null</jk> (if null, all entries are accepted).
	 * @return The first matching method, or <jk>null</jk> if no methods matched.
	 */
	public Optional<MethodInfo> getDeclaredMethod(Predicate<MethodInfo> filter) {
		return declaredMethods.get().stream().filter(x -> t(filter, x)).findFirst();
	}

	/**
	 * Returns all methods declared on this class.
	 *
	 * <p>
	 * This method returns methods of <b>all visibility levels</b> (public, protected, package-private, and private)
	 * declared directly on this class only (does not include inherited methods).
	 *
	 * <h4 class='section'>Comparison with Similar Methods:</h4>
	 * <ul class='spaced-list'>
	 * 	<li>{@link #getDeclaredMethods()} - Returns all declared methods on this class only (all visibility levels) ← This method
	 * 	<li>{@link #getAllMethods()} - Returns all declared methods on this class and parents (all visibility levels)
	 * 	<li>{@link #getPublicMethods()} - Returns public methods only on this class and parents
	 * </ul>
	 *
	 * <h4 class='section'>Notes:</h4>
	 * <ul class='spaced-list'>
	 * 	<li>Unlike Java's {@link Class#getDeclaredMethods()}, results are filtered to exclude synthetic methods like <c>$jacocoInit</c>.
	 * </ul>
	 *
	 * @return
	 * 	All methods declared on this class (all visibility levels).
	 * 	<br>Results are ordered alphabetically.
	 * 	<br>List is unmodifiable.
	 */
	public List<MethodInfo> getDeclaredMethods() { return declaredMethods.get(); }

	/**
	 * Returns the {@link Class} object representing the class or interface that declares the member class
	 * represented by this class.
	 *
	 * <p>
	 * This method returns the class in which this class is explicitly declared as a member.
	 * It only returns non-null for <b>member classes</b> (static and non-static nested classes).
	 *
	 * <h4 class='section'>Examples:</h4>
	 * <ul class='spaced-list'>
	 * 	<li><c>class Outer { class Inner {} }</c> - <c>Inner.getDeclaringClass()</c> returns <c>Outer</c>
	 * 	<li><c>class Outer { static class Nested {} }</c> - <c>Nested.getDeclaringClass()</c> returns <c>Outer</c>
	 * 	<li><c>class Outer { void method() { class Local {} } }</c> - <c>Local.getDeclaringClass()</c> returns <jk>null</jk>
	 * 	<li>Top-level class - <c>getDeclaringClass()</c> returns <jk>null</jk>
	 * 	<li>Anonymous class - <c>getDeclaringClass()</c> returns <jk>null</jk>
	 * </ul>
	 *
	 * <h4 class='section'>See Also:</h4><ul>
	 * 	<li class='ja'>{@link #getEnclosingClass()} - Returns the immediately enclosing class (works for local and anonymous classes too)
	 * </ul>
	 *
	 * @return The declaring class, or <jk>null</jk> if this class is not a member of another class.
	 */
	public ClassInfo getDeclaringClass() {
		if (inner == null)
			return null;
		var dc = inner.getDeclaringClass();
		return dc == null ? null : of(dc);
	}

	/**
	 * Returns the number of dimensions if this is an array type.
	 *
	 * @return The number of dimensions if this is an array type, or <c>0</c> if it is not.
	 */
	public int getDimensions() { return dimensions.get(); }

	/**
	 * Returns the immediately enclosing class of this class.
	 *
	 * <p>
	 * This method returns the lexically enclosing class, regardless of whether this class is a member,
	 * local, or anonymous class. Unlike {@link #getDeclaringClass()}, this method works for all types of nested classes.
	 *
	 * <h4 class='section'>Examples:</h4>
	 * <ul class='spaced-list'>
	 * 	<li><c>class Outer { class Inner {} }</c> - <c>Inner.getEnclosingClass()</c> returns <c>Outer</c>
	 * 	<li><c>class Outer { static class Nested {} }</c> - <c>Nested.getEnclosingClass()</c> returns <c>Outer</c>
	 * 	<li><c>class Outer { void method() { class Local {} } }</c> - <c>Local.getEnclosingClass()</c> returns <c>Outer</c>
	 * 	<li><c>class Outer { void method() { new Runnable() {...} } }</c> - Anonymous class <c>getEnclosingClass()</c> returns <c>Outer</c>
	 * 	<li>Top-level class - <c>getEnclosingClass()</c> returns <jk>null</jk>
	 * </ul>
	 *
	 * <h4 class='section'>Differences from {@link #getDeclaringClass()}:</h4>
	 * <ul class='spaced-list'>
	 * 	<li><c>getDeclaringClass()</c> - Returns non-null only for member classes (static or non-static nested classes)
	 * 	<li><c>getEnclosingClass()</c> - Returns non-null for all nested classes (member, local, and anonymous)
	 * </ul>
	 *
	 * <h4 class='section'>See Also:</h4><ul>
	 * 	<li class='ja'>{@link #getDeclaringClass()} - Returns the declaring class (only for member classes)
	 * 	<li class='ja'>{@link #getEnclosingConstructor()} - Returns the enclosing constructor (for classes defined in constructors)
	 * 	<li class='ja'>{@link #getEnclosingMethod()} - Returns the enclosing method (for classes defined in methods)
	 * </ul>
	 *
	 * @return The enclosing class, or <jk>null</jk> if this is a top-level class.
	 */
	public ClassInfo getEnclosingClass() {
		if (inner == null)
			return null;
		var ec = inner.getEnclosingClass();
		return ec == null ? null : of(ec);
	}

	/**
	 * Returns the {@link ConstructorInfo} object representing the constructor that declares this class if this is a
	 * local or anonymous class declared within a constructor.
	 *
	 * <p>
	 * Returns <jk>null</jk> if this class was not declared within a constructor.
	 *
	 * @return The enclosing constructor, or <jk>null</jk> if this class was not declared within a constructor.
	 */
	public ConstructorInfo getEnclosingConstructor() {
		if (inner == null)
			return null;
		Constructor<?> ec = inner.getEnclosingConstructor();
		return ec == null ? null : getConstructor(ec);
	}

	/**
	 * Returns the {@link MethodInfo} object representing the method that declares this class if this is a
	 * local or anonymous class declared within a method.
	 *
	 * <p>
	 * Returns <jk>null</jk> if this class was not declared within a method.
	 *
	 * @return The enclosing method, or <jk>null</jk> if this class was not declared within a method.
	 */
	public MethodInfo getEnclosingMethod() {
		if (inner == null)
			return null;
		var em = inner.getEnclosingMethod();
		return em == null ? null : getMethod(em);
	}

	/**
	 * Returns the {@link Type}s representing the interfaces directly implemented by this class.
	 *
	 * <p>
	 * Returns a cached, unmodifiable list.
	 * If a superinterface is a parameterized type, the {@link Type} returned for it reflects the actual
	 * type parameters used in the source code.
	 *
	 * @return
	 * 	An unmodifiable list of {@link Type}s representing the interfaces directly implemented by this class.
	 * 	<br>Returns an empty list if this class implements no interfaces.
	 */
	public List<Type> getGenericInterfaces() { return genericInterfaces.get(); }

	/**
	 * Returns the {@link Type} representing the direct superclass of this class.
	 *
	 * <p>
	 * If the superclass is a parameterized type, the {@link Type} returned reflects the actual
	 * type parameters used in the source code.
	 *
	 * @return
	 * 	The superclass of this class as a {@link Type},
	 * 	or <jk>null</jk> if this class represents {@link Object}, an interface, a primitive type, or void.
	 */
	public Type getGenericSuperclass() { return inner == null ? null : inner.getGenericSuperclass(); }

	/**
	 * Returns a list of interfaces defined on this class and superclasses.
	 *
	 * <p>
	 * Results are in child-to-parent order.
	 *
	 * @return
	 * 	An unmodifiable list of interfaces defined on this class and superclasses.
	 * 	<br>Results are in child-to-parent order.
	 */
	public List<ClassInfo> getInterfaces() { return interfaces.get(); }

	@Override /* Annotatable */
	public String getLabel() { return getNameSimple(); }

	/**
	 * Returns all public member classes and interfaces declared by this class and its superclasses.
	 *
	 * <p>
	 * This includes public class and interface members inherited from superclasses and
	 * public class and interface members declared by the class.
	 *
	 * @return
	 * 	An unmodifiable list of all public member classes and interfaces declared by this class.
	 * 	<br>Returns an empty list if this class has no public member classes or interfaces.
	 */
	public List<ClassInfo> getMemberClasses() {
		if (inner == null)
			return u(l());
		Class<?>[] classes = inner.getClasses();
		List<ClassInfo> l = listOfSize(classes.length);
		for (Class<?> cc : classes)
			l.add(of(cc));
		return u(l);
	}

	/**
	 * Returns the first matching method on this class.
	 *
	 * @param filter A predicate to apply to the entries to determine if value should be used.  Can be <jk>null</jk> (if null, all entries are accepted).
	 * @return The first matching method, or <jk>null</jk> if no methods matched.
	 */
	public Optional<MethodInfo> getMethod(Predicate<MethodInfo> filter) {
		return allMethods.get().stream().filter(x -> t(filter, x)).findFirst();
	}

	/**
	 * Returns the module that this class is a member of.
	 *
	 * <p>
	 * If this class is not in a named module, returns the unnamed module of the class loader for this class.
	 *
	 * @return The module that this class is a member of.
	 */
	public Module getModule() { return inner == null ? null : inner.getModule(); }

	/**
	 * Returns the name of the underlying class.
	 *
	 * <p>
	 * Equivalent to calling {@link Class#getName()} or {@link Type#getTypeName()} depending on whether
	 * this is a class or type.
	 *
	 * <p>
	 * This method returns the JVM internal format for class names:
	 * <ul>
	 * 	<li>Uses fully qualified package names
	 * 	<li>Uses <js>'$'</js> separator for nested classes
	 * 	<li>Uses JVM notation for arrays (e.g., <js>"[Ljava.lang.String;"</js>)
	 * 	<li>Uses single letters for primitive arrays (e.g., <js>"[I"</js> for <c>int[]</c>)
	 * </ul>
	 *
	 * <h4 class='section'>Examples:</h4>
	 * <ul>
	 * 	<li><js>"java.lang.String"</js> - Normal class
	 * 	<li><js>"[Ljava.lang.String;"</js> - Array
	 * 	<li><js>"[[Ljava.lang.String;"</js> - Multi-dimensional array
	 * 	<li><js>"java.util.Map$Entry"</js> - Nested class
	 * 	<li><js>"int"</js> - Primitive class
	 * 	<li><js>"[I"</js> - Primitive array
	 * 	<li><js>"[[I"</js> - Multi-dimensional primitive array
	 * </ul>
	 *
	 * <h4 class='section'>See Also:</h4>
	 * <ul class='spaced-list'>
	 * 	<li><c>{@link #getNameCanonical()}</c> - Java source code format (uses <js>'.'</js> and <js>"[]"</js>)
	 * 	<li><c>{@link #getNameSimple()}</c> - Simple class name without package
	 * 	<li><c>{@link #getNameFull()}</c> - Full name with type parameters
	 * 	<li><c>{@link #getNameShort()}</c> - Short name with type parameters
	 * 	<li><c>{@link #getNameReadable()}</c> - Human-readable name (uses <js>"Array"</js> suffix)
	 * </ul>
	 *
	 * @return The name of the underlying class in JVM format.
	 */
	public String getName() { return nn(inner) ? inner.getName() : innerType.getTypeName(); }

	/**
	 * Returns the canonical name of the underlying class.
	 *
	 * <p>
	 * The canonical name is the name that would be used in Java source code to refer to the class.
	 * For example:
	 * <ul>
	 * 	<li><js>"java.lang.String"</js> - Normal class
	 * 	<li><js>"java.lang.String[]"</js> - Array
	 * 	<li><js>"java.util.Map.Entry"</js> - Nested class
	 * 	<li><jk>null</jk> - Local or anonymous class
	 * </ul>
	 *
	 * @return The canonical name of the underlying class, or <jk>null</jk> if this class doesn't have a canonical name.
	 */
	public String getNameCanonical() {
		// For Class objects, delegate to Class.getCanonicalName() which handles local/anonymous classes
		// For Type objects (ParameterizedType, etc.), compute the canonical name
		if (inner != null && ! isParameterizedType) {
			return inner.getCanonicalName();
		}
		// For ParameterizedType, we can't have a true canonical name with type parameters
		// Return null to maintain consistency with Class.getCanonicalName() behavior
		return null;
	}

	/**
	 * Returns a formatted class name with configurable options.
	 *
	 * <p>
	 * This is a unified method that can produce output equivalent to all other name methods
	 * by varying the parameters.
	 *
	 * <h4 class='section'>Examples:</h4>
	 * <p class='bjava'>
	 * 	<jc>// Given: java.util.HashMap&lt;String,Integer&gt;[]</jc>
	 *
	 * 	<jc>// Full name with generics</jc>
	 * 	getFormattedName(ClassNameFormat.<jsf>FULL</jsf>, <jk>true</jk>, '$', ClassArrayFormat.<jsf>BRACKETS</jsf>)
	 * 	<jc>// → "java.util.HashMap&lt;java.lang.String,java.lang.Integer&gt;[]"</jc>
	 *
	 * 	<jc>// Short name with generics</jc>
	 * 	getFormattedName(ClassNameFormat.<jsf>SHORT</jsf>, <jk>true</jk>, '$', ClassArrayFormat.<jsf>BRACKETS</jsf>)
	 * 	<jc>// → "HashMap&lt;String,Integer&gt;[]"</jc>
	 *
	 * 	<jc>// Simple name</jc>
	 * 	getFormattedName(ClassNameFormat.<jsf>SIMPLE</jsf>, <jk>false</jk>, '$', ClassArrayFormat.<jsf>BRACKETS</jsf>)
	 * 	<jc>// → "HashMap[]"</jc>
	 *
	 * 	<jc>// With dot separator</jc>
	 * 	getFormattedName(ClassNameFormat.<jsf>SHORT</jsf>, <jk>false</jk>, '.', ClassArrayFormat.<jsf>BRACKETS</jsf>)
	 * 	<jc>// → "Map.Entry"</jc>
	 *
	 * 	<jc>// Word format for arrays</jc>
	 * 	getFormattedName(ClassNameFormat.<jsf>SIMPLE</jsf>, <jk>false</jk>, '$', ClassArrayFormat.<jsf>WORD</jsf>)
	 * 	<jc>// → "HashMapArray"</jc>
	 * </p>
	 *
	 * <h4 class='section'>Equivalent Methods:</h4>
	 * <ul class='spaced-list'>
	 * 	<li><c>getName()</c> = <c>getFormattedName(FULL, <jk>false</jk>, '$', JVM)</c>
	 * 	<li><c>getCanonicalName()</c> = <c>getFormattedName(FULL, <jk>false</jk>, '.', BRACKETS)</c>
	 * 	<li><c>getSimpleName()</c> = <c>getFormattedName(SIMPLE, <jk>false</jk>, '$', BRACKETS)</c>
	 * 	<li><c>getFullName()</c> = <c>getFormattedName(FULL, <jk>true</jk>, '$', BRACKETS)</c>
	 * 	<li><c>getShortName()</c> = <c>getFormattedName(SHORT, <jk>true</jk>, '$', BRACKETS)</c>
	 * 	<li><c>getReadableName()</c> = <c>getFormattedName(SIMPLE, <jk>false</jk>, '$', WORD)</c>
	 * </ul>
	 *
	 * @param nameFormat
	 * 	Controls which parts of the class name to include (package, outer classes).
	 * @param includeTypeParams
	 * 	If <jk>true</jk>, include generic type parameters recursively.
	 * 	<br>For example: <js>"HashMap&lt;String,Integer&gt;"</js> instead of <js>"HashMap"</js>
	 * @param separator
	 * 	Character to use between outer and inner class names.
	 * 	<br>Typically <js>'$'</js> (JVM format) or <js>'.'</js> (canonical format).
	 * 	<br>Ignored when <c>nameFormat</c> is {@link ClassNameFormat#SIMPLE}.
	 * @param arrayFormat
	 * 	How to format array dimensions.
	 * @return
	 * 	The formatted class name.
	 */
	public String getNameFormatted(ClassNameFormat nameFormat, boolean includeTypeParams, char separator, ClassArrayFormat arrayFormat) {
		var sb = new StringBuilder(128);
		appendNameFormatted(sb, nameFormat, includeTypeParams, separator, arrayFormat);
		return sb.toString();
	}

	/**
	 * Returns the full name of this class.
	 *
	 * <h4 class='section'>Examples:</h4>
	 * <ul>
	 * 	<li><js>"com.foo.MyClass"</js> - Normal class
	 * 	<li><js>"com.foo.MyClass[][]"</js> - Array.
	 * 	<li><js>"com.foo.MyClass$InnerClass"</js> - Inner class.
	 * 	<li><js>"com.foo.MyClass$InnerClass[][]"</js> - Inner class array.
	 * 	<li><js>"int"</js> - Primitive class.
	 * 	<li><js>"int[][]"</js> - Primitive class class.
	 * 	<li><js>"java.util.Map&lt;java.lang.String,java.lang.Object&gt;"</js> - Parameterized type.
	 * 	<li><js>"java.util.AbstractMap&lt;K,V&gt;"</js> - Parameterized generic type.
	 * 	<li><js>"V"</js> - Parameterized generic type argument.
	 * </ul>
	 *
	 * @return The underlying class name.
	 */
	public String getNameFull() { return nameFull.get(); }

	/**
	 * Same as {@link #getNameSimple()} but uses <js>"Array"</js> instead of <js>"[]"</js>.
	 *
	 * @return The readable name for this class.
	 */
	public String getNameReadable() { return nameReadable.get(); }

	/**
	 * Returns all possible names for this class.
	 *
	 * @return
	 * 	An array consisting of:
	 * 	<ul>
	 * 		<li>{@link #getNameFull()}
	 * 		<li>{@link Class#getName()} - Note that this might be a dup.
	 * 		<li>{@link #getNameShort()}
	 * 		<li>{@link #getNameSimple()}
	 * 	</ul>
	 */
	public String[] getNames() { return a(getNameFull(), inner.getName(), getNameShort(), getNameSimple()); }

	/**
	 * Returns the short name of the underlying class.
	 *
	 * <p>
	 * Similar to {@link #getNameSimple()} but also renders local or member class name prefixes.
	 *
	 * @return The short name of the underlying class.
	 */
	public String getNameShort() { return nameShort.get(); }

	/**
	 * Returns the simple name of the underlying class.
	 *
	 * <p>
	 * Returns either {@link Class#getSimpleName()} or {@link Type#getTypeName()} depending on whether
	 * this is a class or type.
	 *
	 * @return The simple name of the underlying class;
	 */
	public String getNameSimple() { return nn(inner) ? inner.getSimpleName() : innerType.getTypeName(); }

	/**
	 * Returns the nest host of this class.
	 *
	 * <p>
	 * Every class belongs to exactly one nest. A class that is not a member of a nest
	 * is its own nest host.
	 *
	 * @return The nest host of this class.
	 */
	public ClassInfo getNestHost() {
		if (inner == null)
			return null;
		return of(inner.getNestHost());
	}

	/**
	 * Returns an array containing all the classes and interfaces that are members of the nest
	 * to which this class belongs.
	 *
	 * @return
	 * 	An unmodifiable list of all classes and interfaces in the same nest as this class.
	 * 	<br>Returns an empty list if this object does not represent a class.
	 */
	public List<ClassInfo> getNestMembers() {
		if (inner == null)
			return u(l());
		var members = inner.getNestMembers();
		List<ClassInfo> l = listOfSize(members.length);
		for (Class<?> cc : members)
			l.add(of(cc));
		return u(l);
	}

	/**
	 * Locates the no-arg constructor for this class.
	 *
	 * <p>
	 * Constructor must match the visibility requirements specified by parameter 'v'.
	 * If class is abstract, always returns <jk>null</jk>.
	 * Note that this also returns the 1-arg constructor for non-static member classes.
	 *
	 * @param v The minimum visibility.
	 * @return The constructor, or <jk>null</jk> if no no-arg constructor exists with the required visibility.
	 */
	public Optional<ConstructorInfo> getNoArgConstructor(Visibility v) {
		if (isAbstract())
			return oe();
		int expectedParams = isNonStaticMemberClass() ? 1 : 0;
		// @formatter:off
		return getDeclaredConstructors().stream()
			.filter(cc -> cc.hasNumParameters(expectedParams))
			.filter(cc -> cc.isVisible(v))
			.map(cc -> cc.accessible())
			.findFirst();
		// @formatter:on
	}

	/**
	 * Returns the package of this class.
	 *
	 * <p>
	 * Returns <jk>null</jk> in the following cases:
	 * <ul>
	 * 	<li>Primitive types (e.g., <c>int.class</c>, <c>boolean.class</c>)
	 * 	<li>Array types of primitives (e.g., <c>int[].class</c>)
	 * 	<li>Classes in the default (unnamed) package - while the default package is technically a package,
	 * 		Java's <c>Class.getPackage()</c> returns <jk>null</jk> for classes in the default package because
	 * 		it has no name or associated <c>Package</c> object
	 * </ul>
	 *
	 * @return The package of this class wrapped in a {@link PackageInfo}, or <jk>null</jk> if this class has no package
	 * 	or is in the default (unnamed) package.
	 */
	public PackageInfo getPackage() { return packageInfo.get(); }

	/**
	 * Returns the specified annotation only if it's been declared on the package of this class.
	 *
	 * @param <A> The annotation type to look for.
	 * @param type The annotation class.
	 * @return The annotation, or <jk>null</jk> if not found.
	 */
	public <A extends Annotation> A getPackageAnnotation(Class<A> type) {
		PackageInfo pi = getPackage();
		if (pi == null)
			return null;
		var ai = pi.getAnnotations(type).findFirst().orElse(null);
		return ai == null ? null : ai.inner();
	}

	/**
	 * Finds the real parameter type of this class.
	 *
	 * @param index The zero-based index of the parameter to resolve.
	 * @param pt The parameterized type class containing the parameterized type to resolve (e.g. <c>HashMap</c>).  Must not be <jk>null</jk>.
	 * @return The resolved real class.
	 */
	public Class<?> getParameterType(int index, Class<?> pt) {
		reqnn("pt", pt);

		// We need to make up a mapping of type names.
		var typeMap = new HashMap<Type,Type>();
		var cc = inner;
		while (pt != cc.getSuperclass()) {
			extractTypes(typeMap, cc);
			cc = cc.getSuperclass();
			req(nn(cc), "Class '%s' is not a subclass of parameterized type '%s'", inner.getSimpleName(), pt.getSimpleName());
		}

		Type gsc = cc.getGenericSuperclass();

		req(gsc instanceof ParameterizedType, "Class '%s' is not a parameterized type", pt.getSimpleName());

		var cpt = (ParameterizedType)gsc;
		Type[] atArgs = cpt.getActualTypeArguments();
		req(index < atArgs.length, "Invalid type index. index=%s, argsLength=%s", index, atArgs.length);
		Type actualType = cpt.getActualTypeArguments()[index];

		if (typeMap.containsKey(actualType))
			actualType = typeMap.get(actualType);

		if (actualType instanceof Class actualType2) {
			return actualType2;

		} else if (actualType instanceof GenericArrayType actualType2) {
			Type gct = actualType2.getGenericComponentType();
			if (gct instanceof ParameterizedType gct2)
				return Array.newInstance((Class<?>)gct2.getRawType(), 0).getClass();
		} else if (actualType instanceof TypeVariable<?> actualType3) {
			for (Class<?> ec = cc.getEnclosingClass(); nn(ec); ec = ec.getEnclosingClass()) {
				var outerClass = ec;
				var outerTypeMap = new HashMap<Type,Type>();
				extractTypes(outerTypeMap, outerClass);
				for (var entry : outerTypeMap.entrySet()) {
					// HTT - Hard to test - requires nested generics where a type variable in an inner class
					// maps to another TypeVariable (not a Class) in the outer class's type map, which then
					// needs to be resolved further up the enclosing class chain.
					var key = entry.getKey();
					var value = entry.getValue();
					if (key instanceof TypeVariable<?> key2 && key2.getName().equals(actualType3.getName()) && isInnerClass(key2.getGenericDeclaration(), actualType3.getGenericDeclaration())) {
						if (value instanceof Class<?> value2)
							return value2;
						actualType3 = (TypeVariable<?>)entry.getValue();
					}
				}
			}
		} else if (actualType instanceof ParameterizedType actualType2) {
			return (Class<?>)actualType2.getRawType();
		}
		throw iaex("Could not resolve variable '%s' to a type.", actualType.getTypeName());
	}

	/**
	 * Extracts generic type parameter mappings from a class's superclass declaration and adds them to a type map.
	 *
	 * <p>
	 * This method builds a mapping between type variables (e.g., <c>T</c>, <c>K</c>, <c>V</c>) and their actual
	 * type arguments in the inheritance hierarchy. It's used to resolve generic type parameters when navigating
	 * through class hierarchies.
	 *
	 * <p>
	 * The method handles transitive type mappings by checking if an actual type argument is itself a type variable
	 * that's already been mapped, and resolving it to its final type.
	 *
	 * @param typeMap
	 * 	The map to populate with type variable to actual type mappings.
	 * 	<br>Existing entries are used to resolve transitive mappings.
	 * @param c
	 * 	The class whose generic superclass should be examined for type parameters.
	 */
	private static void extractTypes(Map<Type,Type> typeMap, Class<?> c) {
		var gs = c.getGenericSuperclass();
		if (gs instanceof ParameterizedType gs2) {
			var typeParameters = ((Class<?>)gs2.getRawType()).getTypeParameters();
			var actualTypeArguments = gs2.getActualTypeArguments();
			for (var i = 0; i < typeParameters.length; i++) {
				if (typeMap.containsKey(actualTypeArguments[i]))
					actualTypeArguments[i] = typeMap.get(actualTypeArguments[i]);
				typeMap.put(typeParameters[i], actualTypeArguments[i]);
			}
		}
	}

	/**
	 * Checks if one generic declaration (typically a class) is an inner class of another.
	 *
	 * <p>
	 * This method walks up the enclosing class hierarchy of the potential inner class to determine if it's
	 * nested within the outer class at any level. It's used during generic type resolution to determine if
	 * a type variable belongs to an inner class that's nested within an outer class.
	 *
	 * @param od
	 * 	The potential outer declaration (typically an outer class).
	 * @param id
	 * 	The potential inner declaration (typically an inner class).
	 * @return
	 * 	<jk>true</jk> if <c>id</c> is nested within <c>od</c> at any level, <jk>false</jk> otherwise.
	 * 	<br>Returns <jk>false</jk> if either parameter is not a <c>Class</c>.
	 */
	private static boolean isInnerClass(GenericDeclaration od, GenericDeclaration id) {
		if (od instanceof Class<?> od2 && id instanceof Class<?> id2) {
			while (nn(id2 = id2.getEnclosingClass()))
				if (id2 == od2)
					return true;
		}
		return false;
	}

	/**
	 * Returns a list including this class and all parent classes.
	 *
	 * <p>
	 * Does not include interfaces.
	 *
	 * <p>
	 * Results are in child-to-parent order.
	 *
	 * @return An unmodifiable list including this class and all parent classes.
	 * 	<br>Results are in child-to-parent order.
	 */
	public List<ClassInfo> getParents() { return parents.get(); }

	/**
	 * Returns all parent classes and interfaces in proper traversal order.
	 *
	 * <p>
	 * This method returns a unique list of all parent classes (including this class) and all interfaces
	 * (including interface hierarchies) with proper handling of duplicates. The order is:
	 * <ol>
	 * 	<li>This class
	 * 	<li>Parent classes in child-to-parent order
	 * 	<li>For each class, interfaces declared on that class and their parent interfaces
	 * </ol>
	 *
	 * <p>
	 * This is useful for annotation processing where you need to traverse the complete type hierarchy
	 * without duplicates.
	 *
	 * <h4 class='section'>Example:</h4>
	 * <p class='bjava'>
	 * 	<jc>// Interface hierarchy:</jc>
	 * 	<jk>interface</jk> ISuperGrandParent {}
	 * 	<jk>interface</jk> IGrandParent <jk>extends</jk> ISuperGrandParent {}
	 * 	<jk>interface</jk> ISuperParent {}
	 * 	<jk>interface</jk> IParent <jk>extends</jk> ISuperParent {}
	 * 	<jk>interface</jk> IChild {}
	 *
	 * 	<jc>// Class hierarchy:</jc>
	 * 	<jk>class</jk> GrandParent <jk>implements</jk> IGrandParent {}
	 * 	<jk>class</jk> Parent <jk>extends</jk> GrandParent <jk>implements</jk> IParent {}
	 * 	<jk>class</jk> Child <jk>extends</jk> Parent <jk>implements</jk> IChild {}
	 *
	 * 	<jc>// For Child, returns (in this order):</jc>
	 * 	ClassInfo <jv>ci</jv> = ClassInfo.<jsm>of</jsm>(Child.<jk>class</jk>);
	 * 	List&lt;ClassInfo&gt; <jv>result</jv> = <jv>ci</jv>.getParentsAndInterfaces();
	 * 	<jc>// Result: [</jc>
	 * 	<jc>//   Child,                  // 1. This class</jc>
	 * 	<jc>//   IChild,                 // 2. Interface on Child</jc>
	 * 	<jc>//   Parent,                 // 3. Parent class</jc>
	 * 	<jc>//   IParent,                // 4. Interface on Parent</jc>
	 * 	<jc>//   ISuperParent,           // 5. Parent interface of IParent</jc>
	 * 	<jc>//   GrandParent,            // 6. Grandparent class</jc>
	 * 	<jc>//   IGrandParent,           // 7. Interface on GrandParent</jc>
	 * 	<jc>//   ISuperGrandParent       // 8. Parent interface of IGrandParent</jc>
	 * 	<jc>// ]</jc>
	 * </p>
	 *
	 * @return An unmodifiable list of all parent classes and interfaces, properly ordered without duplicates.
	 */
	public List<ClassInfo> getParentsAndInterfaces() { return parentsAndInterfaces.get(); }

	/**
	 * Returns the permitted subclasses of this sealed class.
	 *
	 * <p>
	 * If this class is not sealed, returns an empty list.
	 *
	 * @return
	 * 	An unmodifiable list of permitted subclasses if this is a sealed class.
	 * 	<br>Returns an empty list if this class is not sealed.
	 */
	public List<ClassInfo> getPermittedSubclasses() {
		if (inner == null || ! inner.isSealed())
			return u(l());
		return u(stream(inner.getPermittedSubclasses()).map(ClassInfo::of).toList());
	}

	/**
	 * Returns the default value for this primitive class.
	 *
	 * @return The default value, or <jk>null</jk> if this is not a primitive class.
	 */
	public Object getPrimitiveDefault() { return primitiveDefaultMap.get(inner); }

	/**
	 * If this class is a primitive wrapper (e.g. <code><jk>Integer</jk>.<jk>class</jk></code>) returns it's
	 * primitive class (e.g. <code>int.<jk>class</jk></code>).
	 *
	 * @return The primitive class, or <jk>null</jk> if class is not a primitive wrapper.
	 */
	public Class<?> getPrimitiveForWrapper() { return pmap2.get(inner); }

	/**
	 * If this class is a primitive (e.g. <code><jk>int</jk>.<jk>class</jk></code>) returns it's wrapper class
	 * (e.g. <code>Integer.<jk>class</jk></code>).
	 *
	 * @return The wrapper class, or <jk>null</jk> if class is not a primitive.
	 */
	public Class<?> getPrimitiveWrapper() { return pmap1.get(inner); }

	/**
	 * Returns the {@link ProtectionDomain} of this class.
	 *
	 * <p>
	 * If a security manager is installed, this method requires <c>RuntimePermission("getProtectionDomain")</c>.
	 *
	 * @return The {@link ProtectionDomain} of this class, or <jk>null</jk> if the class does not have a protection domain.
	 */
	public ProtectionDomain getProtectionDomain() { return inner == null ? null : inner.getProtectionDomain(); }

	/**
	 * Returns the first matching public constructor on this class.
	 *
	 * @param filter A predicate to apply to the entries to determine if value should be used.  Can be <jk>null</jk> (if null, all entries are accepted).
	 * @return The public constructor that matches the specified predicate.
	 */
	public Optional<ConstructorInfo> getPublicConstructor(Predicate<ConstructorInfo> filter) {
		return publicConstructors.get().stream().filter(x -> t(filter, x)).findFirst();
	}

	/**
	 * Returns all the public constructors defined on this class.
	 *
	 * @return All public constructors defined on this class.
	 */
	public List<ConstructorInfo> getPublicConstructors() { return publicConstructors.get(); }

	/**
	 * Returns the first matching public field on this class.
	 *
	 * @param filter A predicate to apply to the entries to determine if value should be used.  Can be <jk>null</jk> (if null, all entries are accepted).
	 * @return The public field, or <jk>null</jk> if not found.
	 */
	public Optional<FieldInfo> getPublicField(Predicate<FieldInfo> filter) {
		return publicFields.get().stream().filter(x -> t(filter, x)).findFirst();
	}

	/**
	 * Returns all public fields on this class.
	 *
	 * <p>
	 * Hidden fields are excluded from the results.
	 *
	 * @return
	 * 	All public fields on this class.
	 * 	<br>Results are in alphabetical order.
	 * 	<br>List is unmodifiable.
	 */
	public List<FieldInfo> getPublicFields() { return publicFields.get(); }

	/**
	 * Returns the first matching public method on this class.
	 *
	 * @param filter A predicate to apply to the entries to determine if value should be used.  Can be <jk>null</jk> (if null, all entries are accepted).
	 * @return The first matching method, or <jk>null</jk> if no methods matched.
	 */
	public Optional<MethodInfo> getPublicMethod(Predicate<MethodInfo> filter) {
		return publicMethods.get().stream().filter(x -> t(filter, x)).findFirst();
	}

	/**
	 * Finds a public getter method for the specified bean property name.
	 *
	 * <p>
	 * Matches any public no-argument method named {@code get<PropertyName>} with a non-void return type,
	 * or {@code is<PropertyName>} with a {@code boolean}/{@link Boolean} return type.
	 *
	 * <h4 class='section'>Example:</h4>
	 * <p class='bjava'>
	 * 	<jc>// Find the getter for the "name" property on MyBean</jc>
	 * 	Optional&lt;MethodInfo&gt; <jv>getter</jv> = ClassInfo.<jsm>info</jsm>(MyBean.<jk>class</jk>).findGetter(<js>"name"</js>);
	 * 	<jv>getter</jv>.ifPresent(<jv>m</jv> -&gt; System.<jsf>out</jsf>.println(<jv>m</jv>.getName()));  <jc>// "getName"</jc>
	 * </p>
	 *
	 * @param propertyName The bean property name (e.g. <js>"name"</js> to match {@code getName()} or {@code isName()}).
	 * @return The matching getter method, or an empty {@link Optional} if not found.
	 */
	public Optional<MethodInfo> findGetter(String propertyName) {
		return getPublicMethod(m -> m.isGetter() && m.getPropertyName().equals(propertyName));
	}

	/**
	 * Finds a public setter method for the specified bean property name.
	 *
	 * <p>
	 * Matches any public single-argument method named {@code set<PropertyName>}.
	 *
	 * <h4 class='section'>Example:</h4>
	 * <p class='bjava'>
	 * 	<jc>// Find the setter for the "name" property on MyBean</jc>
	 * 	Optional&lt;MethodInfo&gt; <jv>setter</jv> = ClassInfo.<jsm>info</jsm>(MyBean.<jk>class</jk>).findSetter(<js>"name"</js>);
	 * 	<jv>setter</jv>.ifPresent(<jv>m</jv> -&gt; System.<jsf>out</jsf>.println(<jv>m</jv>.getName()));  <jc>// "setName"</jc>
	 * </p>
	 *
	 * @param propertyName The bean property name (e.g. <js>"name"</js> to match {@code setName(X)}).
	 * @return The matching setter method, or an empty {@link Optional} if not found.
	 */
	public Optional<MethodInfo> findSetter(String propertyName) {
		return getPublicMethod(m -> m.isSetter() && m.getPropertyName().equals(propertyName));
	}

	/**
	 * Returns all public methods on this class and parent classes.
	 *
	 * <p>
	 * This method returns <b>public methods only</b>, from this class and all parent classes and interfaces.
	 *
	 * <h4 class='section'>Comparison with Similar Methods:</h4>
	 * <ul class='spaced-list'>
	 * 	<li>{@link #getDeclaredMethods()} - Returns all declared methods on this class only (all visibility levels)
	 * 	<li>{@link #getAllMethods()} - Returns all declared methods on this class and parents (all visibility levels)
	 * 	<li>{@link #getPublicMethods()} - Returns public methods only on this class and parents ← This method
	 * </ul>
	 *
	 * <h4 class='section'>Notes:</h4>
	 * <ul class='spaced-list'>
	 * 	<li>This method behaves similarly to Java's {@link Class#getMethods()}, returning only public methods from this class and parent classes/interfaces.
	 * 	<li>Bridge and synthetic methods are included (matching {@link Class#getMethods()} behavior).
	 * 	<li>Methods defined on the {@link Object} class are excluded from the results.
	 * </ul>
	 *
	 * @return
	 * 	All public methods on this class and parent classes.
	 * 	<br>Results are ordered alphabetically.
	 * 	<br>List is unmodifiable.
	 */
	public List<MethodInfo> getPublicMethods() { return publicMethods.get(); }

	/**
	 * Returns the record components of this record class.
	 *
	 * <p>
	 * Returns a cached, unmodifiable list of record components.
	 * The components are returned in the same order as they appear in the record declaration.
	 * If this class is not a record, returns an empty list.
	 *
	 * @return An unmodifiable list of record components, or an empty list if this class is not a record.
	 */
	public List<RecordComponent> getRecordComponents() { return recordComponents.get(); }

	/**
	 * Returns the repeated annotation method on this class.
	 *
	 * <p>
	 * The repeated annotation method is the <code>value()</code> method that returns an array
	 * of annotations who themselves are marked with the {@link Repeatable @Repeatable} annotation
	 * of this class.
	 *
	 * @return The repeated annotation method on this class, or <jk>null</jk> if it doesn't exist.
	 */
	public MethodInfo getRepeatedAnnotationMethod() { return repeatedAnnotationMethod.get(); }

	/**
	 * Finds a resource with a given name.
	 *
	 * <p>
	 * The rules for searching resources associated with a given class are implemented by the defining class loader.
	 *
	 * @param name The resource name.
	 * @return A URL object for reading the resource, or <jk>null</jk> if the resource could not be found.
	 */
	public java.net.URL getResource(String name) {
		return inner == null ? null : inner.getResource(name);
	}

	/**
	 * Finds a resource with a given name and returns an input stream for reading the resource.
	 *
	 * <p>
	 * The rules for searching resources associated with a given class are implemented by the defining class loader.
	 *
	 * @param name The resource name.
	 * @return An input stream for reading the resource, or <jk>null</jk> if the resource could not be found.
	 */
	@SuppressWarnings({
		"resource" // Caller takes ownership of the returned InputStream
	})
	public java.io.InputStream getResourceAsStream(String name) {
		return inner == null ? null : inner.getResourceAsStream(name);
	}

	/**
	 * Returns the signers of this class.
	 *
	 * <p>
	 * Returns a cached, unmodifiable list.
	 *
	 * @return An unmodifiable list of signers, or an empty list if there are no signers.
	 */
	public List<Object> getSigners() { return signers.get(); }

	/**
	 * Returns the parent class.
	 *
	 * @return
	 * 	The parent class, or <jk>null</jk> if the class has no parent.
	 */
	public ClassInfo getSuperclass() {
		if (inner == null)
			return null;
		var sc = inner.getSuperclass();
		return sc == null ? null : of(sc);
	}

	/**
	 * Returns a list of {@link TypeVariable} objects that represent the type variables declared by this class.
	 *
	 * <p>
	 * Returns a cached, unmodifiable list.
	 * The type variables are returned in the same order as they appear in the class declaration.
	 *
	 * @return
	 * 	An unmodifiable list of {@link TypeVariable} objects representing the type parameters of this class.
	 * 	<br>Returns an empty list if this class declares no type parameters.
	 */
	public List<TypeVariable<?>> getTypeParameters() { return typeParameters.get(); }

	/**
	 * Returns the wrapper class if this is a primitive, otherwise returns this class.
	 *
	 * <p>
	 * If this class is a primitive (e.g. {@code int.class}), returns its wrapper class
	 * (e.g. {@code Integer.class}) wrapped in a {@link ClassInfo}.
	 * Otherwise, returns this {@link ClassInfo} instance.
	 *
	 * <h4 class='section'>Example:</h4>
	 * <p class='bjava'>
	 * 	ClassInfo <jv>intClass</jv> = ClassInfo.<jsm>of</jsm>(<jk>int</jk>.<jk>class</jk>);
	 * 	ClassInfo <jv>wrapper</jv> = <jv>intClass</jv>.getWrapperIfPrimitive();  <jc>// Returns ClassInfo for Integer.class</jc>
	 *
	 * 	ClassInfo <jv>stringClass</jv> = ClassInfo.<jsm>of</jsm>(String.<jk>class</jk>);
	 * 	ClassInfo <jv>same</jv> = <jv>stringClass</jv>.getWrapperIfPrimitive();  <jc>// Returns same ClassInfo</jc>
	 * </p>
	 *
	 * @return The wrapper {@link ClassInfo} if this is a primitive, or this {@link ClassInfo} if not a primitive.
	 */
	public ClassInfo getWrapperIfPrimitive() {
		if (inner == null || ! inner.isPrimitive())
			return this;
		return of(pmap1.get(inner));
	}

	/**
	 * Returns <jk>true</jk> if this class has the specified annotation.
	 *
	 * @param <A> The annotation type to look for.
	 * @param type The annotation to look for.
	 * @return The <jk>true</jk> if annotation if found.
	 */
	public <A extends Annotation> boolean hasAnnotation(Class<A> type) {
		return getAnnotations(type).findFirst().isPresent();
	}

	@Override
	public int hashCode() {
		return innerType.hashCode();
	}

	/**
	 * Returns <jk>true</jk> if this class is not in the root package.
	 *
	 * @return <jk>true</jk> if this class is not in the root package.
	 */
	public boolean hasPackage() {
		return nn(getPackage());
	}

	/**
	 * Returns <jk>true</jk> if the {@link #getPrimitiveWrapper()} method returns a value.
	 *
	 * @return <jk>true</jk> if the {@link #getPrimitiveWrapper()} method returns a value.
	 */
	public boolean hasPrimitiveWrapper() {
		return pmap1.containsKey(inner);
	}

	/**
	 * Returns the wrapped class as a {@link Class}.
	 *
	 * @param <T> The inner class type.
	 * @return The wrapped class as a {@link Class}, or <jk>null</jk> if it's not a class (e.g. it's a {@link ParameterizedType}).
	 */
	public <T> Class<T> inner() {
		return (Class<T>)inner;
	}

	/**
	 * Returns the wrapped class as a {@link Type}.
	 *
	 * @return The wrapped class as a {@link Type}.
	 */
	public Type innerType() {
		return innerType;
	}

	/**
	 * Checks for equality with the specified class.
	 *
	 * @param c The class to check equality with.
	 * @return <jk>true</jk> if the specified class is the same as this one.
	 */
	public boolean is(Class<?> c) {
		return nn(this.inner) && this.inner.equals(c);
	}

	/**
	 * Checks for equality with the specified class.
	 *
	 * @param c The class to check equality with.
	 * @return <jk>true</jk> if the specified class is the same as this one.
	 */
	public boolean is(ClassInfo c) {
		if (nn(this.inner))
			return this.inner.equals(c.inner());
		return innerType.equals(c.innerType);
	}

	/**
	 * Returns <jk>true</jk> if all specified flags are applicable to this class.
	 *
	 * @param flag The flag to test for.
	 * @return <jk>true</jk> if all specified flags are applicable to this class.
	 */
	@Override
	public boolean is(ElementFlag flag) {
		return switch (flag) {
			case ANNOTATION -> isAnnotation();
			case NOT_ANNOTATION -> ! isAnnotation();
			case ANONYMOUS -> isAnonymousClass();
			case NOT_ANONYMOUS -> ! isAnonymousClass();
			case ARRAY -> isArray();
			case NOT_ARRAY -> ! isArray();
			case CLASS -> ! isInterface();
			case DEPRECATED -> isDeprecated();
			case NOT_DEPRECATED -> isNotDeprecated();
			case ENUM -> isEnum();
			case NOT_ENUM -> ! isEnum();
			case LOCAL -> isLocalClass();
			case NOT_LOCAL -> ! isLocalClass();
			case MEMBER -> isMemberClass();
			case NOT_MEMBER -> isNotMemberClass();
			case NON_STATIC_MEMBER -> isNonStaticMemberClass();
			case NOT_NON_STATIC_MEMBER -> ! isNonStaticMemberClass();
			case PRIMITIVE -> isPrimitive();
			case NOT_PRIMITIVE -> ! isPrimitive();
			case RECORD -> isRecord();
			case NOT_RECORD -> ! isRecord();
			case SEALED -> isSealed();
			case NOT_SEALED -> ! isSealed();
			case SYNTHETIC -> isSynthetic();
			case NOT_SYNTHETIC -> ! isSynthetic(); // HTT - synthetic classes are compiler-generated and difficult to create in tests
			default -> super.is(flag);
		};
	}

	/**
	 * Returns <jk>true</jk> if this class is an annotation.
	 *
	 * @return <jk>true</jk> if this class is an annotation.
	 */
	public boolean isAnnotation() { return nn(inner) && inner.isAnnotation(); }

	/**
	 * Returns <jk>true</jk> if this class is an anonymous class.
	 *
	 * <p>
	 * An anonymous class is a local class declared within a method or constructor that has no name.
	 *
	 * @return <jk>true</jk> if this class is an anonymous class.
	 */
	public boolean isAnonymousClass() { return nn(inner) && inner.isAnonymousClass(); }

	/**
	 * Returns <jk>true</jk> if this class is any of the specified types.
	 *
	 * @param types The types to check against.
	 * @return <jk>true</jk> if this class is any of the specified types.
	 */
	public boolean isAny(Class<?>...types) {
		for (var cc : types)
			if (is(cc))
				return true;
		return false;
	}

	/**
	 * Returns <jk>true</jk> if this class is any of the specified types.
	 *
	 * <p>
	 * This is a high-performance overload that avoids array creation and iteration.
	 * Use this method instead of {@link #isAny(Class...)} when checking against exactly 2 types.
	 *
	 * @param t1 The first type to check against.
	 * @param t2 The second type to check against.
	 * @return <jk>true</jk> if this class is any of the specified types.
	 */
	public boolean isAny(Class<?> t1, Class<?> t2) {
		return inner == t1 || inner == t2;
	}

	/**
	 * Returns <jk>true</jk> if this class is any of the specified types.
	 *
	 * <p>
	 * This is a high-performance overload that avoids array creation and iteration.
	 * Use this method instead of {@link #isAny(Class...)} when checking against exactly 3 types.
	 *
	 * @param t1 The first type to check against.
	 * @param t2 The second type to check against.
	 * @param t3 The third type to check against.
	 * @return <jk>true</jk> if this class is any of the specified types.
	 */
	public boolean isAny(Class<?> t1, Class<?> t2, Class<?> t3) {
		return inner == t1 || inner == t2 || inner == t3;
	}

	/**
	 * Returns <jk>true</jk> if this class is any of the specified types.
	 *
	 * <p>
	 * This is a high-performance overload that avoids array creation and iteration.
	 * Use this method instead of {@link #isAny(Class...)} when checking against exactly 4 types.
	 *
	 * @param t1 The first type to check against.
	 * @param t2 The second type to check against.
	 * @param t3 The third type to check against.
	 * @param t4 The fourth type to check against.
	 * @return <jk>true</jk> if this class is any of the specified types.
	 */
	public boolean isAny(Class<?> t1, Class<?> t2, Class<?> t3, Class<?> t4) {
		return inner == t1 || inner == t2 || inner == t3 || inner == t4;
	}

	/**
	 * Returns <jk>true</jk> if this class is any of the specified types.
	 *
	 * <p>
	 * This is a high-performance overload that avoids array creation and iteration.
	 * Use this method instead of {@link #isAny(Class...)} when checking against exactly 5 types.
	 *
	 * @param t1 The first type to check against.
	 * @param t2 The second type to check against.
	 * @param t3 The third type to check against.
	 * @param t4 The fourth type to check against.
	 * @param t5 The fifth type to check against.
	 * @return <jk>true</jk> if this class is any of the specified types.
	 */
	public boolean isAny(Class<?> t1, Class<?> t2, Class<?> t3, Class<?> t4, Class<?> t5) {
		return inner == t1 || inner == t2 || inner == t3 || inner == t4 || inner == t5;
	}

	/**
	 * Returns <jk>true</jk> if this class is an array.
	 *
	 * @return <jk>true</jk> if this class is an array.
	 */
	public boolean isArray() { return nn(inner) && inner.isArray(); }

	/**
	 * Returns <jk>true</jk> if this class is a child or the same as <c>parent</c>.
	 *
	 * @param parent The parent class.
	 * @return <jk>true</jk> if this class is a child or the same as <c>parent</c>.
	 */
	public boolean isAssignableTo(Class<?> parent) {
		return and(nn(inner), nn(parent)) && parent.isAssignableFrom(inner);
	}

	/**
	 * Returns <jk>true</jk> if this class is strictly a child of <c>parent</c> (not the same class).
	 *
	 * <p>
	 * This method returns <jk>true</jk> only if this class is a child of the parent class,
	 * excluding the case where they are the same class.
	 *
	 * <h4 class='section'>Example:</h4>
	 * <p class='bjava'>
	 * 	ClassInfo <jv>child</jv> = ClassInfo.<jsm>of</jsm>(ArrayList.<jk>class</jk>);
	 * 	ClassInfo <jv>parent</jv> = ClassInfo.<jsm>of</jsm>(List.<jk>class</jk>);
	 * 	<jk>boolean</jk> <jv>b1</jv> = <jv>child</jv>.isChildOf(List.<jk>class</jk>);  <jc>// true</jc>
	 * 	<jk>boolean</jk> <jv>b2</jv> = <jv>child</jv>.isChildOf(ArrayList.<jk>class</jk>);  <jc>// false (same class)</jc>
	 * </p>
	 *
	 * @param parent The parent class.
	 * @return <jk>true</jk> if this class is strictly a child of <c>parent</c>.
	 */
	public boolean isChildOf(Class<?> parent) {
		return and(nn(inner), nn(parent)) && neq(inner, parent) && parent.isAssignableFrom(inner);
	}

	/**
	 * Returns <jk>true</jk> if this class is strictly a child of <c>parent</c> (not the same class).
	 *
	 * <p>
	 * Same as {@link #isChildOf(Class)} but takes in a {@link ClassInfo}.
	 *
	 * @param parent The parent class.
	 * @return <jk>true</jk> if this class is strictly a child of <c>parent</c>.
	 */
	public boolean isChildOf(ClassInfo parent) {
		return and(nn(inner), nn(parent)) && neq(inner, parent.inner()) && parent.inner().isAssignableFrom(inner);
	}

	/**
	 * Returns <jk>true</jk> if this class is strictly a child of <c>parent</c> (not the same class).
	 *
	 * @param parent The parent class.
	 * @return <jk>true</jk> if this class is strictly a child of <c>parent</c>.
	 */
	public boolean isChildOf(Type parent) {
		if (parent instanceof Class<?> parent2)
			return isChildOf(parent2);
		return false;
	}

	/**
	 * Returns <jk>true</jk> if this class is a child or the same as <c>parent</c>.
	 *
	 * @param parent The parent class.
	 * @return <jk>true</jk> if this class is a parent or the same as <c>parent</c>.
	 */
	public boolean isAssignableTo(ClassInfo parent) {
		return isAssignableTo(parent.inner());
	}

	/**
	 * Returns <jk>true</jk> if this class is a child or the same as <c>parent</c>.
	 *
	 * @param parent The parent class.
	 * @return <jk>true</jk> if this class is a parent or the same as <c>parent</c>.
	 */
	public boolean isAssignableTo(Type parent) {
		if (parent instanceof Class<?> parent2)
			return isAssignableTo(parent2);
		return false;
	}

	/**
	 * Returns <jk>true</jk> if this class is a child or the same as any of the <c>parents</c>.
	 *
	 * @param parents The parents class.
	 * @return <jk>true</jk> if this class is a child or the same as any of the <c>parents</c>.
	 */
	public boolean isAssignableToAny(Class<?>...parents) {
		for (var p : parents)
			if (isAssignableTo(p))
				return true;
		return false;
	}

	/**
	 * Returns <jk>true</jk> if this class is <jk>boolean</jk> or {@link Boolean}.
	 *
	 * @return <jk>true</jk> if this class is <jk>boolean</jk> or {@link Boolean}.
	 */
	public boolean isBoolean() { return isAny(boolean.class, Boolean.class); }

	/**
	 * Returns <jk>true</jk> if this class is assignable to {@link CharSequence}.
	 *
	 * @return <jk>true</jk> if this class is assignable to {@link CharSequence}.
	 */
	public boolean isCharSequence() { return isAssignableTo(CharSequence.class); }

	/**
	 * Returns <jk>true</jk> if this class is not an interface.
	 *
	 * @return <jk>true</jk> if this class is not an interface.
	 */
	public boolean isClass() { return nn(inner) && ! inner.isInterface(); }

	/**
	 * Returns <jk>true</jk> if this class is assignable to {@link Collection}.
	 *
	 * @return <jk>true</jk> if this class is assignable to {@link Collection}.
	 */
	public boolean isCollection() { return isAssignableTo(Collection.class); }

	/**
	 * Returns <jk>true</jk> if this class is a {@link Collection} or an array.
	 *
	 * @return <jk>true</jk> if this class is a {@link Collection} or an array.
	 */
	public boolean isCollectionOrArray() { return nn(inner) && (Collection.class.isAssignableFrom(inner) || inner.isArray()); }

	/**
	 * Returns <jk>true</jk> if this class is assignable to {@link Date} or {@link Calendar}.
	 *
	 * @return <jk>true</jk> if this class is assignable to {@link Date} or {@link Calendar}.
	 */
	public boolean isDateOrCalendar() { return isAssignableToAny(Date.class, Calendar.class); }

	/**
	 * Returns <jk>true</jk> if this class is a decimal number type ({@link Float}, {@link Double}, <jk>float</jk>, or <jk>double</jk>).
	 *
	 * @return <jk>true</jk> if this class is a decimal number type.
	 */
	public boolean isDecimal() { return isAssignableToAny(Float.class, Double.class) || isAny(float.class, double.class); }

	/**
	 * Returns <jk>true</jk> if this class has the {@link Deprecated @Deprecated} annotation on it.
	 *
	 * @return <jk>true</jk> if this class has the {@link Deprecated @Deprecated} annotation on it.
	 */
	public boolean isDeprecated() { return nn(inner) && inner.isAnnotationPresent(Deprecated.class); }

	/**
	 * Returns <jk>true</jk> if this class is {@link Double} or <jk>double</jk>.
	 *
	 * @return <jk>true</jk> if this class is {@link Double} or <jk>double</jk>.
	 */
	public boolean isDouble() { return isAny(Double.class, double.class); }

	/**
	 * Returns <jk>true</jk> if this class is an enum.
	 *
	 * @return <jk>true</jk> if this class is an enum.
	 */
	public boolean isEnum() { return nn(inner) && inner.isEnum(); }

	/**
	 * Returns <jk>true</jk> if this class is {@link Long} or <jk>long</jk>.
	 *
	 * @return <jk>true</jk> if this class is {@link Long} or <jk>long</jk>.
	 */
	public boolean isLong() { return isAny(Long.class, long.class); }

	/**
	 * Returns <jk>true</jk> if this class is assignable to {@link Map}.
	 *
	 * @return <jk>true</jk> if this class is assignable to {@link Map}.
	 */
	public boolean isMap() { return isAssignableTo(Map.class); }

	/**
	 * Returns <jk>true</jk> if this class is a numeric type (assignable to {@link Number} or a numeric primitive).
	 *
	 * @return <jk>true</jk> if this class is a numeric type.
	 */
	public boolean isNumber() { return isAssignableTo(Number.class) || isAny(byte.class, short.class, int.class, long.class, float.class, double.class); }

	/**
	 * Returns <jk>true</jk> if this class is exactly {@link Object}.
	 *
	 * @return <jk>true</jk> if this class is {@link Object}.
	 */
	public boolean isObject() { return is(Object.class); }

	/**
	 * Returns <jk>true</jk> if this class is {@link Optional}.
	 *
	 * @return <jk>true</jk> if this class is {@link Optional}.
	 */
	public boolean isOptional() { return is(Optional.class); }

	/**
	 * Returns <jk>true</jk> if this class is assignable to {@link java.time.temporal.Temporal}.
	 *
	 * @return <jk>true</jk> if this class is assignable to {@link java.time.temporal.Temporal}.
	 */
	public boolean isTemporal() { return isAssignableTo(java.time.temporal.Temporal.class); }

	/**
	 * Returns <jk>true</jk> if the specified value is an instance of this class.
	 *
	 * @param value The value to check.
	 * @return <jk>true</jk> if the specified value is an instance of this class.
	 */
	public boolean isInstance(Object value) {
		if (nn(this.inner))
			return inner.isInstance(value);
		return false;
	}

	/**
	 * Returns <jk>true</jk> if this class is a local class.
	 *
	 * @return <jk>true</jk> if this class is a local class.
	 */
	public boolean isLocalClass() { return nn(inner) && inner.isLocalClass(); }

	/**
	 * Returns <jk>true</jk> if this class is a member class.
	 *
	 * @return <jk>true</jk> if this class is a member class.
	 */
	public boolean isMemberClass() { return nn(inner) && inner.isMemberClass(); }

	/**
	 * Determines if this class and the specified class are nestmates.
	 *
	 * <p>
	 * Two classes are nestmates if they belong to the same nest.
	 *
	 * @param c The class to check.
	 * @return <jk>true</jk> if this class and the specified class are nestmates.
	 */
	public boolean isNestmateOf(Class<?> c) {
		return nn(this.inner) && nn(c) && this.inner.isNestmateOf(c);
	}

	/**
	 * Returns <jk>true</jk> if this class is a member class and not static.
	 *
	 * @return <jk>true</jk> if this class is a member class and not static.
	 */
	public boolean isNonStaticMemberClass() { return nn(inner) && inner.isMemberClass() && ! isStatic(); }

	/**
	 * Returns <jk>true</jk> if this class doesn't have the {@link Deprecated @Deprecated} annotation on it.
	 *
	 * @return <jk>true</jk> if this class doesn't have the {@link Deprecated @Deprecated} annotation on it.
	 */
	public boolean isNotDeprecated() { return inner == null || ! inner.isAnnotationPresent(Deprecated.class); }

	/**
	 * Returns <jk>true</jk> if this class is a local class.
	 *
	 * @return <jk>true</jk> if this class is a local class.
	 */
	public boolean isNotLocalClass() { return inner == null || ! inner.isLocalClass(); }

	/**
	 * Returns <jk>true</jk> if this class is a member class.
	 *
	 * @return <jk>true</jk> if this class is a member class.
	 */
	public boolean isNotMemberClass() { return inner == null || ! inner.isMemberClass(); }

	/**
	 * Returns <jk>false</jk> if this class is a member class and not static.
	 *
	 * @return <jk>false</jk> if this class is a member class and not static.
	 */
	public boolean isNotNonStaticMemberClass() { return ! isNonStaticMemberClass(); }

	/**
	 * Returns <jk>true</jk> if this is not a primitive class.
	 *
	 * @return <jk>true</jk> if this is not a primitive class.
	 */
	public boolean isNotPrimitive() { return inner == null || ! inner.isPrimitive(); }

	/**
	 * Returns <jk>true</jk> if this class is <c><jk>void</jk>.<jk>class</jk></c> or {@link Void} or has the simple name <js>"Void</js>.
	 *
	 * @return <jk>true</jk> if this class is <c><jk>void</jk>.<jk>class</jk></c> or {@link Void} or has the simple name <js>"Void</js>.
	 */
	public boolean isVoid() {
		return inner != null && (inner == void.class || inner == Void.class || eqic(inner.getSimpleName(), "void"));
	}

	/**
	 * Returns <jk>true</jk> if this class is not <c><jk>void</jk>.<jk>class</jk></c> and not {@link Void} and does not have the simple name <js>"Void</js>.
	 *
	 * @return <jk>true</jk> if this class is not <c><jk>void</jk>.<jk>class</jk></c> and not {@link Void} and does not have the simple name <js>"Void</js>.
	 */
	public boolean isNotVoid() { return ! isVoid(); }

	/**
	 * Returns <jk>true</jk> if this class is a parent or the same as <c>child</c>.
	 *
	 * @param child The child class.
	 * @return <jk>true</jk> if this class is a parent or the same as <c>child</c>.
	 */
	public boolean isAssignableFrom(Class<?> child) {
		return nn(inner) && nn(child) && inner.isAssignableFrom(child);
	}

	/**
	 * Returns <jk>true</jk> if this class is strictly a parent of <c>child</c> (not the same class).
	 *
	 * <p>
	 * This method returns <jk>true</jk> only if this class is a parent of the child class,
	 * excluding the case where they are the same class.
	 *
	 * <h4 class='section'>Example:</h4>
	 * <p class='bjava'>
	 * 	ClassInfo <jv>parent</jv> = ClassInfo.<jsm>of</jsm>(List.<jk>class</jk>);
	 * 	ClassInfo <jv>child</jv> = ClassInfo.<jsm>of</jsm>(ArrayList.<jk>class</jk>);
	 * 	<jk>boolean</jk> <jv>b1</jv> = <jv>parent</jv>.isParentOf(ArrayList.<jk>class</jk>);  <jc>// true</jc>
	 * 	<jk>boolean</jk> <jv>b2</jv> = <jv>parent</jv>.isParentOf(List.<jk>class</jk>);  <jc>// false (same class)</jc>
	 * </p>
	 *
	 * @param child The child class.
	 * @return <jk>true</jk> if this class is strictly a parent of <c>child</c>.
	 */
	public boolean isParentOf(Class<?> child) {
		return nn(inner) && nn(child) && neq(inner, child) && inner.isAssignableFrom(child);
	}

	/**
	 * Returns <jk>true</jk> if this class is strictly a parent of <c>child</c> (not the same class).
	 *
	 * <p>
	 * Same as {@link #isParentOf(Class)} but takes in a {@link ClassInfo}.
	 *
	 * @param child The child class.
	 * @return <jk>true</jk> if this class is strictly a parent of <c>child</c>.
	 */
	public boolean isParentOf(ClassInfo child) {
		return nn(inner) && nn(child) && neq(inner, child.inner()) && inner.isAssignableFrom(child.inner());
	}

	/**
	 * Returns <jk>true</jk> if this class is strictly a parent of <c>child</c> (not the same class).
	 *
	 * @param child The child class.
	 * @return <jk>true</jk> if this class is strictly a parent of <c>child</c>.
	 */
	public boolean isParentOf(Type child) {
		if (child instanceof Class<?> child2)
			return isParentOf(child2);
		return false;
	}

	/**
	 * Returns <jk>true</jk> if this class is a parent or the same as <c>child</c>.
	 *
	 * <p>
	 * Same as {@link #isAssignableFrom(Class)} but takes in a {@link ClassInfo}.
	 *
	 * <h4 class='section'>Example:</h4>
	 * <p class='bjava'>
	 * 	ClassInfo <jv>parent</jv> = ClassInfo.<jsm>of</jsm>(List.<jk>class</jk>);
	 * 	ClassInfo <jv>child</jv> = ClassInfo.<jsm>of</jsm>(ArrayList.<jk>class</jk>);
	 * 	<jk>boolean</jk> <jv>b</jv> = <jv>parent</jv>.isParentOf(<jv>child</jv>);  <jc>// true</jc>
	 * </p>
	 *
	 * @param child The child class.
	 * @return <jk>true</jk> if this class is a parent or the same as <c>child</c>.
	 */
	public boolean isAssignableFrom(ClassInfo child) {
		return nn(inner) && nn(child) && inner.isAssignableFrom(child.inner());
	}

	/**
	 * Returns <jk>true</jk> if this class is a parent or the same as <c>child</c>.
	 *
	 * @param child The child class.
	 * @return <jk>true</jk> if this class is a parent or the same as <c>child</c>.
	 */
	public boolean isAssignableFrom(Type child) {
		if (child instanceof Class<?> child2)
			return isAssignableFrom(child2);
		return false;
	}

	/**
	 * Returns <jk>true</jk> if this class is a parent or the same as <c>child</c>.
	 *
	 * <p>
	 * Primitive classes are converted to wrapper classes and compared.
	 *
	 * <h4 class='section'>Examples:</h4>
	 * <p class='bjava'>
	 * 		ClassInfo.<jsm>of</jsm>(String.<jk>class</jk>).isParentOfLenient(String.<jk>class</jk>);  <jc>// true</jc>
	 * 		ClassInfo.<jsm>of</jsm>(CharSequence.<jk>class</jk>).isParentOfLenient(String.<jk>class</jk>);  <jc>// true</jc>
	 * 		ClassInfo.<jsm>of</jsm>(String.<jk>class</jk>).isParentOfLenient(CharSequence.<jk>class</jk>);  <jc>// false</jc>
	 * 		ClassInfo.<jsm>of</jsm>(<jk>int</jk>.<jk>class</jk>).isParentOfLenient(Integer.<jk>class</jk>);  <jc>// true</jc>
	 * 		ClassInfo.<jsm>of</jsm>(Integer.<jk>class</jk>).isParentOfLenient(<jk>int</jk>.<jk>class</jk>);  <jc>// true</jc>
	 * 		ClassInfo.<jsm>of</jsm>(Number.<jk>class</jk>).isParentOfLenient(<jk>int</jk>.<jk>class</jk>);  <jc>// true</jc>
	 * 		ClassInfo.<jsm>of</jsm>(<jk>int</jk>.<jk>class</jk>).isParentOfLenient(Number.<jk>class</jk>);  <jc>// false</jc>
	 * 		ClassInfo.<jsm>of</jsm>(<jk>int</jk>.<jk>class</jk>).isParentOfLenient(<jk>long</jk>.<jk>class</jk>);  <jc>// false</jc>
	 * </p>
	 *
	 * @param child The child class.
	 * @return <jk>true</jk> if this class is a parent or the same as <c>child</c>.
	 */
	public boolean isParentOfLenient(Class<?> child) {
		if (inner == null || child == null)
			return false;
		if (inner.isAssignableFrom(child))
			return true;
		if (this.isPrimitive() || child.isPrimitive()) {
			return this.getWrapperIfPrimitive().isAssignableFrom(of(child).getWrapperIfPrimitive());
		}
		return false;
	}

	/**
	 * Same as {@link #isParentOfLenient(Class)} but takes in a {@link ClassInfo}.
	 *
	 * @param child The child class.
	 * @return <jk>true</jk> if this class is a parent or the same as <c>child</c>.
	 */
	public boolean isParentOfLenient(ClassInfo child) {
		if (inner == null || child == null)
			return false;
		if (inner.isAssignableFrom(child.inner()))
			return true;
		// If at least one is a primitive, convert both to wrappers and compare
		// Note: If both are primitives and the same type, we would have returned true above
		// So this branch is only reached when at least one is a primitive and they're not directly assignable
		if (this.isPrimitive() || child.isPrimitive()) {
			return this.getWrapperIfPrimitive().isAssignableFrom(child.getWrapperIfPrimitive());
		}
		return false;
	}

	/**
	 * Returns <jk>true</jk> if this class is a parent or the same as <c>child</c>.
	 *
	 * @param child The child class.
	 * @return <jk>true</jk> if this class is a parent or the same as <c>child</c>.
	 */
	public boolean isParentOfLenient(Type child) {
		if (child instanceof Class<?> child2)
			return isParentOfLenient(child2);
		return false;
	}

	/**
	 * Returns <jk>true</jk> if this is a primitive class.
	 *
	 * @return <jk>true</jk> if this is a primitive class.
	 */
	public boolean isPrimitive() { return nn(inner) && inner.isPrimitive(); }

	/**
	 * Returns <jk>true</jk> if this class is a record class.
	 *
	 * <p>
	 * A record class is a final class that extends {@link Record}.
	 *
	 * @return <jk>true</jk> if this class is a record class.
	 */
	public boolean isRecord() { return nn(inner) && inner.isRecord(); }

	/**
	 * Returns <jk>true</jk> if this is a repeated annotation class.
	 *
	 * <p>
	 * A repeated annotation has a single <code>value()</code> method that returns an array
	 * of annotations who themselves are marked with the {@link Repeatable @Repeatable} annotation
	 * of this class.
	 *
	 * @return <jk>true</jk> if this is a repeated annotation class.
	 */
	public boolean isRepeatedAnnotation() { return getRepeatedAnnotationMethod() != null; }

	/**
	 * Returns <jk>true</jk> if this class is a {@link RuntimeException}.
	 *
	 * @return <jk>true</jk> if this class is a {@link RuntimeException}.
	 */
	public boolean isRuntimeException() { return isAssignableTo(RuntimeException.class); }

	/**
	 * Returns <jk>true</jk> if this class is a sealed class.
	 *
	 * <p>
	 * A sealed class is a class that can only be extended by a permitted set of subclasses.
	 *
	 * @return <jk>true</jk> if this class is a sealed class.
	 */
	public boolean isSealed() { return nn(inner) && inner.isSealed(); }

	/**
	 * Returns <jk>true</jk> if this class is a child of <c>parent</c>.
	 *
	 * @param parent The parent class.
	 * @return <jk>true</jk> if this class is a parent of <c>child</c>.
	 */
	public boolean isStrictChildOf(Class<?> parent) {
		return nn(inner) && nn(parent) && parent.isAssignableFrom(inner) && ! inner.equals(parent);
	}

	/**
	 * Returns <jk>true</jk> if this class is a synthetic class.
	 *
	 * <p>
	 * A synthetic class is one that is generated by the compiler and does not appear in source code.
	 *
	 * @return <jk>true</jk> if this class is synthetic.
	 */
	public boolean isSynthetic() { return nn(inner) && inner.isSynthetic(); }  // HTT

	/**
	 * Identifies if the specified visibility matches this constructor.
	 *
	 * @param v The visibility to validate against.
	 * @return <jk>true</jk> if this visibility matches the modifier attribute of this constructor.
	 */
	public boolean isVisible(Visibility v) {
		return nn(inner) && v.isVisible(inner);
	}

	/**
	 * Shortcut for calling <c>Class.getDeclaredConstructor().newInstance()</c> on the underlying class.
	 *
	 * @return A new instance of the underlying class
	 * @throws ExecutableException Exception occurred on invoked constructor/method/field.
	 */
	public Object newInstance() throws ExecutableException {
		if (inner == null)
			throw exex("Type '%s' cannot be instantiated", getNameFull());
		try {
			return inner.getDeclaredConstructor().newInstance();
		} catch (InvocationTargetException | NoSuchMethodException | InstantiationException | IllegalAccessException e) {
			throw exex(e);
		}
	}

	/**
	 * Returns a detailed string representation of this class.
	 *
	 * <p>
	 * The returned string includes:
	 * <ul>
	 * 	<li>Modifiers (public, private, protected, static, final, abstract, etc.)
	 * 	<li>Class type (class, interface, enum, annotation, or record)
	 * 	<li>Fully qualified class name
	 * 	<li>Generic type parameters with bounds (if any)
	 * </ul>
	 *
	 * <h4 class='section'>Examples:</h4>
	 * <p class='bjava'>
	 * 	<jc>// Regular class</jc>
	 * 	ClassInfo.<jsm>of</jsm>(String.<jk>class</jk>).toString();
	 * 	<jc>// Returns: "public final class java.lang.String"</jc>
	 *
	 * 	<jc>// Interface</jc>
	 * 	ClassInfo.<jsm>of</jsm>(List.<jk>class</jk>).toString();
	 * 	<jc>// Returns: "public interface java.util.List"</jc>
	 *
	 * 	<jc>// Generic class</jc>
	 * 	ClassInfo.<jsm>of</jsm>(ArrayList.<jk>class</jk>).toString();
	 * 	<jc>// Returns: "public class java.util.ArrayList&lt;E&gt;"</jc>
	 *
	 * 	<jc>// Generic class with bounds</jc>
	 * 	ClassInfo <jv>ci</jv> = ClassInfo.<jsm>of</jsm>(Comparable.<jk>class</jk>);
	 * 	<jv>ci</jv>.toString();
	 * 	<jc>// Returns: "public interface java.lang.Comparable&lt;T&gt;"</jc>
	 *
	 * 	<jc>// Enum</jc>
	 * 	ClassInfo.<jsm>of</jsm>(Month.<jk>class</jk>).toString();
	 * 	<jc>// Returns: "public enum java.time.Month"</jc>
	 *
	 * 	<jc>// Record</jc>
	 * 	ClassInfo <jv>record</jv> = ClassInfo.<jsm>of</jsm>(MyRecord.<jk>class</jk>);
	 * 	<jv>record</jv>.toString();
	 * 	<jc>// Returns: "public record org.example.MyRecord"</jc>
	 * </p>
	 *
	 * <h4 class='section'>Notes:</h4>
	 * <ul class='spaced-list'>
	 * 	<li>For interfaces, the "abstract" modifier is omitted since it's implicit.
	 * 	<li>For non-class types (e.g., TypeVariable, ParameterizedType), returns the result of {@code Type.toString()}.
	 * 	<li>Type parameters include bounds when present (e.g., "&lt;T extends Comparable&lt;T&gt;&gt;").
	 * </ul>
	 *
	 * <h4 class='section'>Comparison with Other Methods:</h4>
	 * <ul class='spaced-list'>
	 * 	<li>{@link #getNameSimple()} - Returns simple class name without package (e.g., "String")
	 * 	<li>{@link #getNameShort()} - Returns short name with outer classes (e.g., "MyClass$Inner")
	 * 	<li>{@link #getNameFull()} - Returns fully qualified name with type parameters (e.g., "java.util.List&lt;String&gt;")
	 * </ul>
	 *
	 * @return A detailed string representation including modifiers, class type, name, and type parameters.
	 */
	@Override
	public String toString() {
		return toString.get();
	}

	private String findToString() {
		var sb = new StringBuilder(256);

		// Class type (class, interface, enum, annotation, record)
		if (inner == null) {
			// For non-class types (e.g., TypeVariable, ParameterizedType), use innerType.toString()
			return innerType.toString();
		}

		// Modifiers (filter out implicit modifiers)
		var mods = Modifier.toString(getModifiers());
		if (nn(mods) && ! mods.isEmpty()) {
			// Remove "abstract" for interfaces since it's implicit and redundant
			// Remove "final" for enums and records since it's implicit and redundant
			// Also remove "interface" if it somehow got included (shouldn't happen, but be safe)
			if (isInterface()) {
				mods = mods.replace("abstract", "").replace("interface", "").trim().replaceAll("\\s+", " ");
			} else if (isEnum() || isRecord()) {
				mods = mods.replace("final", "").trim().replaceAll("\\s+", " ");
			}
			if (! mods.isEmpty()) {
				sb.append(mods).append(" ");
			}
		}

		if (isRecord()) {
			sb.append("record ");
		} else if (isAnnotation()) {
			sb.append("@interface ");
		} else if (isEnum()) {
			sb.append("enum ");
		} else if (isInterface()) {
			sb.append("interface ");
		} else {
			sb.append("class ");
		}

		// Full name
		appendNameFormatted(sb, FULL, false, '$', BRACKETS);

		// Type parameters (if declared on the class itself, not as a parameterized type)
		var typeParams = getTypeParameters();
		if (! typeParams.isEmpty()) {
			sb.append('<');
			var first = true;
			for (var tv : typeParams) {
				if (! first)
					sb.append(", ");
				first = false;
				sb.append(tv.getName());
				var bounds = tv.getBounds();
				if (bounds.length > 0 && (bounds.length > 1 || ! bounds[0].equals(Object.class))) {
					sb.append(" extends ");
					var firstBound = true;
					for (var bound : bounds) {
						if (! firstBound)
							sb.append(" & ");
						firstBound = false;
						if (bound instanceof Class<?> bound2) {
							of(bound2).appendNameFormatted(sb, FULL, true, '$', BRACKETS);
						} else {
							sb.append(bound.getTypeName());
						}
					}
				}
			}
			sb.append('>');
		}

		return sb.toString();
	}

	/**
	 * Unwrap this class if it's a parameterized type of the specified type such as {@link Value} or {@link Optional}.
	 *
	 * @param wrapperTypes The parameterized types to unwrap if this class is one of those types.
	 * @return The class info on the unwrapped type, or just this type if this isn't one of the specified types.
	 */
	public ClassInfo unwrap(Class<?>...wrapperTypes) {
		for (var wt : wrapperTypes) {
			if (isParameterizedTypeOf(wt)) {
				Type t = getFirstParameterType(wt);
				if (nn(t))
					return of(t).unwrap(wrapperTypes); // Recursively do it again.
			}
		}
		return this;
	}

	/**
	 * Helper method to recursively add an interface and its parent interfaces to the set.
	 *
	 * @param set The set to add to.
	 * @param iface The interface to add.
	 */
	private void addInterfaceHierarchy(LinkedHashSet<ClassInfo> set, ClassInfo iface) {
		if (! set.add(iface))
			return;

		// Process parent interfaces recursively
		var parentInterfaces = iface.getDeclaredInterfaces();
		for (var i = 0; i < parentInterfaces.size(); i++)
			addInterfaceHierarchy(set, parentInterfaces.get(i));
	}

	/**
	 * Finds all annotations on this class and parent classes/interfaces in child-to-parent order.
	 *
	 * <p>
	 * This is similar to {@link AnnotationProvider#xfind(Class)} but without runtime annotations.
	 *
	 * <p>
	 * Order of traversal:
	 * <ol>
	 * 	<li>Annotations declared on this class
	 * 	<li>Annotations declared on parent classes (child-to-parent order)
	 * 	<li>For each parent class, annotations on interfaces declared on that class (child-to-parent interface hierarchy)
	 * 	<li>Annotations on the package of this class
	 * </ol>
	 *
	 * @return A list of all annotation infos in child-to-parent order.
	 */
	private List<AnnotationInfo<? extends Annotation>> findAnnotations() {
		var list = new ArrayList<AnnotationInfo<Annotation>>();

		// On all parent classes and interfaces (properly traversed to avoid duplicates)
		var parentsAndInterfaces2 = getParentsAndInterfaces();
		for (var i = 0; i < parentsAndInterfaces2.size(); i++) {
			var ci = parentsAndInterfaces2.get(i);
			// Add declared annotations from this class/interface
			for (var a : ci.inner().getDeclaredAnnotations())
				streamRepeated(a).forEach(a2 -> list.add(ai(ci, a2)));
		}

		// On the package of this class
		var pkg = getPackage();
		if (nn(pkg)) {
			var pi = PackageInfo.of(pkg.inner());
			for (var a : pkg.inner().getAnnotations())
				streamRepeated(a).forEach(a2 -> list.add(ai(pi, a2)));
		}

		return u(list);
	}

	private ClassInfo findComponentType() {
		Type ct = innerType;
		var cc = inner;

		// Handle GenericArrayType (e.g., List<String>[])
		while (ct instanceof GenericArrayType ct2) {
			ct = ct2.getGenericComponentType();
		}

		// Handle regular arrays
		while (nn(cc) && cc.isArray()) {
			cc = cc.getComponentType();
		}

		// Return the deepest component type found
		if (ct != innerType) {
			return of(ct);
		} else if (cc != inner) {
			return of(cc);
		} else {
			return this;
		}
	}

	private int findDimensions() {
		int d = 0;
		Type ct = innerType;

		// Handle GenericArrayType (e.g., List<String>[])
		while (ct instanceof GenericArrayType ct2) {
			d++;
			ct = ct2.getGenericComponentType();
		}

		// Handle regular arrays
		var cc = inner;
		while (nn(cc) && cc.isArray()) {
			d++;
			cc = cc.getComponentType();
		}

		return d;
	}

	private List<ClassInfo> findParents() {
		List<ClassInfo> l = list();
		var pc = inner;
		while (nn(pc) && pc != Object.class) {
			l.add(of(pc));
			pc = pc.getSuperclass();
		}
		return u(l);
	}

	/**
	 * Finds all parent classes and interfaces with proper traversal of interface hierarchy.
	 *
	 * @return A list of all parent classes and interfaces without duplicates.
	 */
	private List<ClassInfo> findParentsAndInterfaces() {
		var set = new LinkedHashSet<ClassInfo>();

		// Process all parent classes (includes this class)
		var parents2 = getParents();
		for (var i = 0; i < parents2.size(); i++) {
			var parent = parents2.get(i);
			set.add(parent);

			// Process interfaces declared on this parent (and their parent interfaces)
			var declaredInterfaces2 = parent.getDeclaredInterfaces();
			for (var j = 0; j < declaredInterfaces2.size(); j++)
				addInterfaceHierarchy(set, declaredInterfaces2.get(j));
		}

		return u(toList(set));
	}

	private MethodInfo findRepeatedAnnotationMethod() {
		// @formatter:off
		return getPublicMethods().stream()
			.filter(m -> m.hasName("value"))
			.filter(m -> m.getReturnType().isArray())
			.filter(m -> {
				var rct = m.getReturnType().getComponentType();
				if (rct.hasAnnotation(Repeatable.class)) {
					return rct.getAnnotations(Repeatable.class).findFirst().map(AnnotationInfo::inner).orElse(null).value().equals(inner);
				}
				return false;
			})
			.findFirst()
			.orElse(null);
		// @formatter:on
	}

	//-----------------------------------------------------------------------------------------------------------------
	// Find methods
	//-----------------------------------------------------------------------------------------------------------------

	/**
	 * Returns the first type parameter of this type if it's parameterized (e.g., T in Optional&lt;T&gt;).
	 *
	 * @param parameterizedType The expected parameterized class (e.g., Optional.class).
	 * @return The first type parameter, or <jk>null</jk> if not parameterized or no parameters exist.
	 */
	private Type getFirstParameterType(Class<?> parameterizedType) {
		if (innerType instanceof ParameterizedType innerType2) {
			var ta = innerType2.getActualTypeArguments();
			if (ta.length > 0)
				return ta[0];
		} else if (innerType instanceof Class<?> innerType3 && innerType3 != parameterizedType && parameterizedType.isAssignableFrom(innerType3)) /* Class that extends Optional<T> */ {
			return ClassInfo.of(innerType3).getParameterType(0, parameterizedType);
		}
		return null;
	}

	/**
	 * Returns <jk>true</jk> if this type is a parameterized type of the specified class or a subclass of it.
	 *
	 * @param c The class to check against (e.g., Optional.class, List.class).
	 * @return <jk>true</jk> if this is Optional&lt;T&gt; or a subclass like MyOptional extends Optional&lt;String&gt;.
	 */
	private boolean isParameterizedTypeOf(Class<?> c) {
		return (innerType instanceof ParameterizedType innerType3 && innerType3.getRawType() == c) || (innerType instanceof Class innerType2 && c.isAssignableFrom(innerType2));
	}

	/**
	 * Returns a {@link ConstructorInfo} wrapper for the specified raw {@link Constructor} object.
	 *
	 * <p>
	 * This is an internal method used to wrap raw reflection objects into their cached Info wrappers.
	 * The wrappers provide additional functionality and are cached to avoid creating duplicate objects.
	 *
	 * <p>
	 * This method is called internally when building the lists of constructors (public, declared, etc.)
	 * and ensures that the same {@link Constructor} object always maps to the same {@link ConstructorInfo} instance.
	 *
	 * @param x The raw constructor to wrap.
	 * @return The cached {@link ConstructorInfo} wrapper for this constructor.
	 */
	ConstructorInfo getConstructor(Constructor<?> x) {
		return constructorCache.get(x, () -> new ConstructorInfo(this, x));
	}

	//-----------------------------------------------------------------------------------------------------------------
	// Annotatable interface methods
	//-----------------------------------------------------------------------------------------------------------------

	/**
	 * Returns a {@link FieldInfo} wrapper for the specified raw {@link Field} object.
	 *
	 * <p>
	 * This is an internal method used to wrap raw reflection objects into their cached Info wrappers.
	 * The wrappers provide additional functionality and are cached to avoid creating duplicate objects.
	 *
	 * <p>
	 * This method is called internally when building the lists of fields (public, declared, all, etc.)
	 * and ensures that the same {@link Field} object always maps to the same {@link FieldInfo} instance.
	 *
	 * @param x The raw field to wrap.
	 * @return The cached {@link FieldInfo} wrapper for this field.
	 */
	FieldInfo getField(Field x) {
		return fieldCache.get(x, () -> new FieldInfo(this, x));
	}

	/**
	 * Returns a {@link MethodInfo} wrapper for the specified raw {@link Method} object.
	 *
	 * <p>
	 * This is an internal method used to wrap raw reflection objects into their cached Info wrappers.
	 * The wrappers provide additional functionality and are cached to avoid creating duplicate objects.
	 *
	 * <p>
	 * This method is called internally when building the lists of methods (public, declared, all, etc.)
	 * and ensures that the same {@link Method} object always maps to the same {@link MethodInfo} instance.
	 *
	 * @param x The raw method to wrap.
	 * @return The cached {@link MethodInfo} wrapper for this method.
	 */
	MethodInfo getMethod(Method x) {
		return methodCache.get(x, () -> new MethodInfo(eq(this.inner, x.getDeclaringClass()) ? this : of(x.getDeclaringClass()), x));
	}

	/**
	 * Returns <jk>true</jk> if this type is a collection type that should be populated with multiple beans.
	 *
	 * <p>
	 * Supported collection types:
	 * <ul>
	 * 	<li>Arrays (<c>T[]</c>)
	 * 	<li><c>List&lt;T&gt;</c> (interface only, not concrete implementations like <c>ArrayList</c> or <c>LinkedList</c>)
	 * 	<li><c>Set&lt;T&gt;</c> (interface only, not concrete implementations like <c>HashSet</c> or <c>LinkedHashSet</c>)
	 * 	<li><c>Map&lt;String,T&gt;</c> (interface only, not concrete implementations like <c>HashMap</c> or <c>LinkedHashMap</c>)
	 * </ul>
	 *
	 * <p>
	 * <b>Note:</b> This matches Spring's behavior where only the base interfaces trigger automatic collection injection.
	 * Concrete implementations like <c>ArrayList&lt;T&gt;</c> are treated as regular bean types, not collection types.
	 *
	 * @return <jk>true</jk> if this type is a supported collection, array, or map type.
	 */
	public boolean isInjectCollectionType() {
		if (isArray())
			return true;
		var inner2 = o(this.inner()).orElse(Object.class);
		// Only match the exact interfaces, not their implementations (matches Spring's behavior)
		return eqa(inner2, List.class, Set.class, Map.class);
	}

	/**
	 * Injects beans from the bean store into the specified object's fields and methods.
	 *
	 * <p>
	 * This method performs field and method injection based on {@code @Inject} or {@code @Autowired} annotations.
	 * After all injection is complete, it calls any methods annotated with {@code @PostConstruct}.
	 *
	 * <h4 class='section'>Injectable Fields:</h4>
	 * <ul class='spaced-list'>
	 * 	<li>Must be annotated with {@code @Inject} or {@code @Autowired} (matched by simple class name)
	 * 	<li>Must not be final
	 * 	<li>May have any valid name
	 * 	<li>Supports the same parameter types as parameter resolution: single beans, {@code Optional}, arrays, {@code List}, {@code Set}, {@code Map}
	 * </ul>
	 *
	 * <h4 class='section'>Injectable Methods:</h4>
	 * <ul class='spaced-list'>
	 * 	<li>Must be annotated with {@code @Inject} or {@code @Autowired} (matched by simple class name)
	 * 	<li>Must not be abstract
	 * 	<li>Must not declare type parameters
	 * 	<li>May return any type (return value is ignored)
	 * 	<li>May have any valid name
	 * 	<li>May accept zero or more dependencies as arguments
	 * 	<li>Supports the same parameter types as parameter resolution: single beans, {@code Optional}, arrays, {@code List}, {@code Set}, {@code Map}
	 * </ul>
	 *
	 * <h4 class='section'>PostConstruct Methods:</h4>
	 * <ul class='spaced-list'>
	 * 	<li>Must be annotated with {@code @PostConstruct} (matched by simple class name)
	 * 	<li>Must return {@code void}
	 * 	<li>Must have no parameters
	 * 	<li>Must not be abstract
	 * 	<li>Must not declare type parameters
	 * 	<li>Called after all field and method injection is complete
	 * 	<li>Called in parent-to-child order (parent methods execute before child methods)
	 * 	<li>Multiple methods can be annotated, and all will be called in order
	 * </ul>
	 *
	 * <h4 class='section'>Example:</h4>
	 * <p class='bjava'>
	 * 	<jc>// Class with injectable fields and methods</jc>
	 * 	<jk>public</jk> <jk>class</jk> MyService {
	 * 		<ja>@Inject</ja>
	 * 		<jk>private</jk> MyDependency <jv>dependency</jv>;
	 *
	 * 		<ja>@Autowired</ja>
	 * 		<jk>private</jk> List&lt;MyService&gt; <jv>allServices</jv>;
	 *
	 * 		<ja>@Inject</ja>
	 * 		<jk>public</jk> <jk>void</jk> init(MyConfig <jv>config</jv>) {
	 * 			<jc>// Initialization logic</jc>
	 * 		}
	 *
	 * 		<ja>@PostConstruct</ja>
	 * 		<jk>public</jk> <jk>void</jk> postConstruct() {
	 * 			<jc>// Called after all injection is complete</jc>
	 * 		}
	 * 	}
	 *
	 * 	<jc>// Inject beans</jc>
	 * 	MyService <jv>service</jv> = <jk>new</jk> MyService();
	 * 	ClassInfo.<jsm>of</jsm>(<jv>service</jv>).<jsm>inject</jsm>(<jv>beanStore</jv>);
	 * </p>
	 *
	 * @param <T> The bean type.
	 * @param bean The object to inject beans into.
	 * @param beanStore The bean store to resolve beans from.
	 * @return The same bean instance (for method chaining).
	 * @throws ExecutableException If any field or method cannot be injected (e.g., required bean not found in the bean store).
	 */
	public <T> T inject(T bean, BeanStore beanStore) {
		return inject(bean, beanStore, null);
	}

	/**
	 * Same as {@link #inject(Object, BeanStore)} but runs an additional hook after all
	 * {@code @Inject}/{@code @Autowired}/{@code @Value} field and method injection has completed but
	 * <i>before</i> any {@code @PostConstruct} method is dispatched.
	 *
	 * <p>
	 * This is the seam that lets a caller in another package (e.g. {@code BeanInstantiator} running a
	 * whole-object {@code @ConfigProperties} bind) populate additional fields between field injection and
	 * {@code @PostConstruct}, so that a {@code @PostConstruct} method observes the fully-populated object.
	 * Keeping the hook here — rather than teaching {@code ClassInfo} about any specific binder — preserves the
	 * {@code reflect} package's independence from the {@code inject} package's higher-level binders.
	 *
	 * <p>
	 * Passing a {@code null} hook is exactly equivalent to {@link #inject(Object, BeanStore)}, which is the form
	 * all existing callers use.
	 *
	 * @param <T> The bean type.
	 * @param bean The object to inject beans into.
	 * @param beanStore The bean store to resolve beans from.
	 * @param afterFieldInjection A hook run after field/method injection and before {@code @PostConstruct} dispatch.  Can be <jk>null</jk> (no hook).
	 * @return The same bean instance (for method chaining).
	 * @throws ExecutableException If any field or method cannot be injected (e.g., required bean not found in the bean store).
	 */
	public <T> T inject(T bean, BeanStore beanStore, Runnable afterFieldInjection) {
		// Inject into fields.
		getAllFields().stream()
			.filter(x -> x.isNotFinal() && x.getAnnotations().stream().anyMatch(ClassInfo::isInjectOrValueAnnotation))
			.forEach(x -> x.inject(beanStore, bean));

		// Inject into methods.
		getAllMethods().stream()
		.filter(x -> x.isNotAbstract() && eq(x.getTypeParameters().length, 0) && x.getAnnotations().stream().anyMatch(ClassInfo::isInjectOrValueAnnotation))
			.forEach(x -> x.inject(beanStore, bean));

		// Post-field-injection seam: bind whole-object config (@ConfigProperties) before @PostConstruct so
		// that a @PostConstruct method observes the fully-bound fields.
		if (afterFieldInjection != null)
			afterFieldInjection.run();

		// Call @PostConstruct methods after all injection is complete
		// Use getAllMethodsTopDown() to ensure parent methods are called before child methods
		getAllMethodsTopDown().stream()
			.filter(x -> x.isNotAbstract() && eq(x.getTypeParameters().length, 0))
			.filter(x -> x.getReturnType().is(void.class) && eq(x.getParameterCount(), 0))
			.filter(x -> x.getAnnotations().stream().anyMatch(JsrSupport::isPostConstructAnnotation))
			.forEach(x -> x.inject(beanStore, bean));

		return bean;
	}

	private static boolean isInjectOrValueAnnotation(AnnotationInfo<?> ai) {
		return JsrSupport.isInjectAnnotation(ai) || JsrSupport.isValueAnnotation(ai);
	}

}
