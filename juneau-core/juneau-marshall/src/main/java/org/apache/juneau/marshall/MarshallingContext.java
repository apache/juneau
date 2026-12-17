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

import static org.apache.juneau.commons.function.Suppliers.*;
import static org.apache.juneau.commons.reflect.ReflectionUtils.*;
import static org.apache.juneau.commons.reflect.Visibility.*;
import static org.apache.juneau.commons.utils.ClassUtils.*;
import static org.apache.juneau.commons.utils.CollectionUtils.*;
import static org.apache.juneau.commons.utils.Shorts.*;
import static org.apache.juneau.commons.utils.StringUtils.*;
import static org.apache.juneau.commons.utils.SystemUtils.*;
import static org.apache.juneau.commons.utils.ThrowableUtils.*;

import java.beans.*;
import java.io.*;
import java.lang.reflect.*;
import java.math.*;
import java.net.*;
import java.nio.charset.*;
import java.time.*;
import java.time.temporal.*;
import java.util.*;
import java.util.function.*;
import java.util.stream.*;

import org.apache.juneau.commons.*;
import org.apache.juneau.commons.bean.*;
import org.apache.juneau.commons.bean.BeanInfo;
import org.apache.juneau.commons.collections.*;
import org.apache.juneau.commons.conversion.*;
import org.apache.juneau.commons.function.*;
import org.apache.juneau.commons.http.*;
import org.apache.juneau.commons.httppart.*;
import org.apache.juneau.commons.inject.*;
import org.apache.juneau.commons.reflect.*;
import org.apache.juneau.commons.reflect.Visibility;
import org.apache.juneau.marshall.collections.*;
import org.apache.juneau.marshall.json5.*;
import org.apache.juneau.marshall.marshaller.*;
import org.apache.juneau.marshall.parser.*;
import org.apache.juneau.marshall.serializer.*;
import org.apache.juneau.marshall.swap.spi.*;
import org.apache.juneau.marshall.utils.*;

/**
 * Bean context.
 *
 * <p>
 * This class servers multiple purposes:
 * <ul class='spaced-list'>
 * 	<li>
 * 		Provides the ability to wrap beans inside {@link Map} interfaces.
 * 	<li>
 * 		Serves as a repository for metadata on POJOs, such as associated {@link Bean @Marshalled} annotations,
 * 		{@link PropertyNamer PropertyNamers}, etc...  which are used to tailor how POJOs are serialized and parsed.
 * </ul>
 *
 * <p>
 * All serializers and parsers use this context so that they can handle POJOs using a common framework.
 *
 * <h2 class='topic'>Bean Contexts</h2>
 *
 * <p>
 * Bean contexts are created through the {@link MarshallingContext#create() MarshallingContext.create()} and {@link Builder#build()} methods.
 * <br>These context objects are read-only, reusable, and thread-safe.
 *
 * <p>
 * Each bean context maintains a cache of {@link ClassMeta} objects that describe information about classes encountered.
 * These <c>ClassMeta</c> objects are time-consuming to construct.
 * Therefore, instances of {@link MarshallingContext} that share the same <js>"MarshallingContext.*"</js> property values share
 * the same cache.  This allows for efficient reuse of <c>ClassMeta</c> objects so that the information about
 * classes only needs to be calculated once.
 * Because of this, many of the properties defined on the {@link MarshallingContext} class cannot be overridden on the session.
 *
 * <h2 class='topic'>Bean Sessions</h2>
 *
 * <p>
 * Whereas <c>MarshallingContext</c> objects are permanent, unchangeable, cached, and thread-safe,
 * {@link MarshallingSession} objects are ephemeral and not thread-safe.
 * They are meant to be used as quickly-constructed scratchpads for creating bean maps.
 * {@link BeanMap} objects can only be created through the session.
 *
 * <h2 class='topic'>MarshallingContext configuration properties</h2>
 *
 * <p>
 * <c>BeanContexts</c> have several configuration properties that can be used to tweak behavior on how beans are
 * handled.  These are denoted as the static <jsf>BEAN_*</jsf> fields on this class.
 *
 * <p>
 * Some settings (e.g. {@link Builder#beansRequireDefaultConstructor()}) are used to differentiate between bean
 * and non-bean classes.
 * Attempting to create a bean map around one of these objects will throw a {@link BeanRuntimeException}.
 * The purpose for this behavior is so that the serializers can identify these non-bean classes and convert them to
 * plain strings using the {@link Object#toString()} method.
 *
 * <p>
 * Some settings (e.g. {@link Builder#beanFieldVisibility(Visibility)}) are used to determine what kinds of properties are
 * detected on beans.
 *
 * <p>
 * Some settings (e.g. {@link Builder#beanMapPutReturnsOldValue()}) change the runtime behavior of bean maps.
 *
 * <h2 class='section'>Example:</h2>
 *
 * <p class='bjava'>
 * 	<jc>// Construct a context from scratch.</jc>
 * 	MarshallingContext <jv>marshallingContext</jv> = MarshallingContext
 * 		.<jsm>create</jsm>()
 * 		.beansRequireDefaultConstructor()
 * 		.notBeanClasses(Foo.<jk>class</jk>)
 * 		.build();
 * </p>
 *
 * <h2 class='topic'>Bean Maps</h2>
 *
 * <p>
 * {@link BeanMap BeanMaps} are wrappers around Java beans that allow properties to be retrieved and
 * set using the common {@link Map#put(Object,Object)} and {@link Map#get(Object)} methods.
 *
 * <p>
 * Bean maps are created in two ways...
 * <ol>
 * 	<li>{@link MarshallingSession#toBeanMap(Object) MarshallingSession.toBeanMap()} - Wraps an existing bean inside a {@code Map}
 * 		wrapper.
 * 	<li>{@link MarshallingSession#newBeanMap(Class) MarshallingSession.newBeanMap()} - Create a new bean instance wrapped in a
 * 		{@code Map} wrapper.
 * </ol>
 *
 * <h2 class='section'>Example:</h2>
 *
 * <p class='bjava'>
 * 	<jc>// A sample bean class</jc>
 * 	<jk>public class</jk> Person {
 * 		<jk>public</jk> String getName();
 * 		<jk>public void</jk> setName(String <jv>name</jv>);
 * 		<jk>public int</jk> getAge();
 * 		<jk>public void</jk> setAge(<jk>int</jk> <jv>age</jv>);
 * 	}
 *
 * 	<jc>// Create a new bean session</jc>
 * 	MarshallingSession <jv>session</jv> = MarshallingContext.<jsf>DEFAULT</jsf>.createSession();
 *
 * 	<jc>// Wrap an existing bean in a new bean map</jc>
 * 	BeanMap&lt;Person&gt; <jv>map1</jv> = <jv>session</jv>.toBeanMap(<jk>new</jk> Person());
 * 	<jv>map1</jv>.put(<js>"name"</js>, <js>"John Smith"</js>);
 * 	<jv>map1</jv>.put(<js>"age"</js>, 45);
 *
 * 	<jc>// Create a new bean instance wrapped in a new bean map</jc>
 * 	BeanMap&lt;Person&gt; <jv>map2</jv> = <jv>session</jv>.newBeanMap(Person.<jk>class</jk>);
 * 	<jv>map2</jv>.put(<js>"name"</js>, <js>"John Smith"</js>);
 * 	<jv>map2</jv>.put(<js>"age"</js>, 45);
 * 	Person <jv>person</jv> = <jv>map2</jv>.getBean();  <jc>// Get the bean instance that was created.</jc>
 * </p>
 *
 * <h2 class='section'>Notes:</h2><ul>
 * 	<li class='note'>This class is thread safe and reusable.
 * </ul>
 *
 * <h2 class='section'>See Also:</h2><ul>
 * 	<li class='link'><a class="doclink" href="https://juneau.apache.org/docs/topics/BeanContexts">Bean Contexts</a>
 * </ul>
 */
@SuppressWarnings({
	"java:S1192", // Duplicated literals (argument/property names) read more clearly inline than as constants
	"java:S1452", // Wildcard required - ClassMeta<?> for parameter resolution and type variables
	"java:S1612", // Lambdas used instead of method references for readability in complex chained expressions
	"java:S3776", // findConversion() registers the whole conversion matrix in one method, and resolveClassMeta(Type, ...) dispatches over every Type shape
	"java:S6539", // Monster class; MarshallingContext is intentionally the central bean-context configuration hub (also covers Collection.toArray() usage)
	"rawtypes", // Raw types necessary for generic type handling
	"unchecked" // Type erasure requires unchecked casts
})
public class MarshallingContext extends Context implements ConversionFinder, BeanTypeResolver {

	/**
	 * Builder class.
	 */
	public static class Builder extends Context.Builder<Builder> {

		private static final Cache<HashKey,MarshallingContext> CACHE = Cache.of(HashKey.class, MarshallingContext.class).build();

		private static int integer(boolean...values) {
			var n = 0;
			for (var b : values)
				n = (n << 1) | (b ? 1 : 0);
			return n;
		}
		private Visibility beanClassVisibility;
		private Visibility beanConstructorVisibility;
		private Visibility beanMethodVisibility;
		private Visibility beanFieldVisibility;
		private boolean disableBeansRequireSomeProperties;
		private boolean beanMapPutReturnsOldValue;
		private boolean beansRequireDefaultConstructor;
		private boolean beansRequireSerializable;
		private boolean beansRequireSettersForGetters;
		private boolean disableIgnoreTransientFields;
		private boolean disableIgnoreUnknownNullBeanProperties;
		private boolean disableIgnoreMissingSetters;
		private boolean disableInterfaceProxies;
		private boolean findFluentSetters;
		private boolean ignoreInvocationExceptionsOnGetters;
		private boolean ignoreInvocationExceptionsOnSetters;
		private boolean ignoreUnknownBeanProperties;
		private boolean ignoreUnknownEnumValues;
		private boolean unsortedProperties;
		private boolean recordComponentOrder;
		private boolean useJavaBeanIntrospector;
		private boolean validateSchema;
		private String typePropertyName;
		private MediaType mediaType;
		private Locale locale;
		private TimeZone timeZone;
		private DurationFormat durationFormat;
		private PeriodFormat periodFormat;
		private CalendarFormat calendarFormat;
		private DateFormat dateFormat;
		private TemporalFormat temporalFormat;
		private TimeZoneFormat timeZoneFormat;
		private LocaleFormat localeFormat;
		private BinaryFormat binaryFormat;
		private EnumFormat enumFormat;
		private UuidFormat uuidFormat;
		private BitSetFormat bitSetFormat;
		private BigNumberFormat bigNumberFormat;
		private BooleanFormat booleanFormat;
		private FloatFormat floatFormat;
		private CurrencyFormat currencyFormat;
		private ClassFormat classFormat;
		private ClassLoader classLoader;
		private Predicate<String> classNameGuard;
		private Class<? extends PropertyNamer> propertyNamer;
		private final List<ClassInfo> beanDictionary;
		private final List<Object> swaps;
		private final Set<ClassInfo> notBeanClasses;
		private final Set<String> notBeanPackages;
		private BeanStore beanStore;
		private String activeView;
		private boolean disableDefaultViewInclusion;

		/**
		 * Constructor.
		 *
		 * All default settings.
		 */
		protected Builder() {
			beanClassVisibility = env("MarshallingContext.beanClassVisibility", PUBLIC);
			beanConstructorVisibility = env("MarshallingContext.beanConstructorVisibility", PUBLIC);
			beanDictionary = list();
			beanFieldVisibility = env("MarshallingContext.beanFieldVisibility", PUBLIC);
			beanMapPutReturnsOldValue = env("MarshallingContext.beanMapPutReturnsOldValue", false);
			beanMethodVisibility = env("MarshallingContext.beanMethodVisibility", PUBLIC);
			beansRequireDefaultConstructor = env("MarshallingContext.beansRequireDefaultConstructor", false);
			beansRequireSerializable = env("MarshallingContext.beansRequireSerializable", false);
			beansRequireSettersForGetters = env("MarshallingContext.beansRequireSettersForGetters", false);
			disableBeansRequireSomeProperties = env("MarshallingContext.disableBeansRequireSomeProperties", false);
			disableIgnoreMissingSetters = env("MarshallingContext.disableIgnoreMissingSetters", false);
			disableIgnoreTransientFields = env("MarshallingContext.disableIgnoreTransientFields", false);
			disableIgnoreUnknownNullBeanProperties = env("MarshallingContext.disableIgnoreUnknownNullBeanProperties", false);
			disableInterfaceProxies = env("MarshallingContext.disableInterfaceProxies", false);
			findFluentSetters = env("MarshallingContext.findFluentSetters", false);
			ignoreInvocationExceptionsOnGetters = env("MarshallingContext.ignoreInvocationExceptionsOnGetters", false);
			ignoreInvocationExceptionsOnSetters = env("MarshallingContext.ignoreInvocationExceptionsOnSetters", false);
			ignoreUnknownBeanProperties = env("MarshallingContext.ignoreUnknownBeanProperties", false);
			ignoreUnknownEnumValues = env("MarshallingContext.ignoreUnknownEnumValues", false);
			locale = env("MarshallingContext.locale").map(Locale::forLanguageTag).orElse(Locale.getDefault());
			mediaType = env("MarshallingContext.mediaType").map(MediaType::of).orElse(null);
			notBeanClasses = new TreeSet<>();
			notBeanPackages = new TreeSet<>();
			propertyNamer = null;
			unsortedProperties = env("MarshallingContext.unsortedProperties", false);
			recordComponentOrder = env("MarshallingContext.recordComponentOrder", false);
			swaps = list();
			timeZone = env("MarshallingContext.timeZone").map(TimeZone::getTimeZone).orElse(null);
			durationFormat = env("MarshallingContext.durationFormat", DurationFormat.ISO_8601_WITH_DAYS);
			periodFormat = env("MarshallingContext.periodFormat", PeriodFormat.ISO_8601);
			calendarFormat = env("MarshallingContext.calendarFormat", CalendarFormat.ISO_OFFSET_DATE_TIME);
			dateFormat = env("MarshallingContext.dateFormat", DateFormat.ISO_LOCAL_DATE_TIME);
			temporalFormat = env("MarshallingContext.temporalFormat", TemporalFormat.DEFAULT);
			timeZoneFormat = env("MarshallingContext.timeZoneFormat", TimeZoneFormat.ID);
			localeFormat = env("MarshallingContext.localeFormat", LocaleFormat.BCP_47);
			binaryFormat = env("MarshallingContext.binaryFormat", BinaryFormat.NOT_SET);
			enumFormat = env("MarshallingContext.enumFormat", EnumFormat.TO_STRING);
			uuidFormat = env("MarshallingContext.uuidFormat", UuidFormat.STANDARD);
			bitSetFormat = env("MarshallingContext.bitSetFormat", BitSetFormat.INDICES);
			bigNumberFormat = env("MarshallingContext.bigNumberFormat", BigNumberFormat.NUMBER);
			booleanFormat = env("MarshallingContext.booleanFormat", BooleanFormat.TRUE_FALSE);
			floatFormat = env("MarshallingContext.floatFormat", FloatFormat.NaN_AS_NULL);
			currencyFormat = env("MarshallingContext.currencyFormat", CurrencyFormat.ISO_CODE);
			classFormat = env("MarshallingContext.classFormat", ClassFormat.FQCN);
			typePropertyName = env("MarshallingContext.typePropertyName", "_type");
			useJavaBeanIntrospector = env("MarshallingContext.useJavaBeanIntrospector", false);
			validateSchema = env("MarshallingContext.validateSchema", false);
			beanStore = null;
		}

		/**
		 * Copy constructor.
		 *
		 * @param copyFrom The bean to copy from.
		 */
		protected Builder(MarshallingContext copyFrom) {
			super(copyFrom);
			beanClassVisibility = copyFrom.beanClassVisibility;
			beanConstructorVisibility = copyFrom.beanConstructorVisibility;
			beanDictionary = cp(copyFrom.beanDictionary);
			beanFieldVisibility = copyFrom.beanFieldVisibility;
			beanMapPutReturnsOldValue = copyFrom.beanMapPutReturnsOldValue;
			beanMethodVisibility = copyFrom.beanMethodVisibility;
			beansRequireDefaultConstructor = copyFrom.beansRequireDefaultConstructor;
			beansRequireSerializable = copyFrom.beansRequireSerializable;
			beansRequireSettersForGetters = copyFrom.beansRequireSettersForGetters;
			disableBeansRequireSomeProperties = ! copyFrom.beansRequireSomeProperties;
			disableIgnoreMissingSetters = ! copyFrom.ignoreMissingSetters;
			disableIgnoreTransientFields = ! copyFrom.ignoreTransientFields;
			disableIgnoreUnknownNullBeanProperties = ! copyFrom.ignoreUnknownNullBeanProperties;
			disableInterfaceProxies = ! copyFrom.useInterfaceProxies;
			findFluentSetters = copyFrom.findFluentSetters;
			ignoreInvocationExceptionsOnGetters = copyFrom.ignoreInvocationExceptionsOnGetters;
			ignoreInvocationExceptionsOnSetters = copyFrom.ignoreInvocationExceptionsOnSetters;
			ignoreUnknownBeanProperties = copyFrom.ignoreUnknownBeanProperties;
			ignoreUnknownEnumValues = copyFrom.ignoreUnknownEnumValues;
			locale = copyFrom.locale;
			mediaType = copyFrom.mediaType;
			notBeanClasses = new TreeSet<>(copyFrom.notBeanClasses);
			notBeanPackages = toSortedSet(copyFrom.notBeanPackages, false);
			propertyNamer = copyFrom.propertyNamer;
			unsortedProperties = copyFrom.unsortedProperties;
			recordComponentOrder = copyFrom.recordComponentOrder;
			swaps = cp(copyFrom.swaps);
			timeZone = copyFrom.timeZone;
			durationFormat = copyFrom.durationFormat;
			periodFormat = copyFrom.periodFormat;
			calendarFormat = copyFrom.calendarFormat;
			dateFormat = copyFrom.dateFormat;
			temporalFormat = copyFrom.temporalFormat;
			timeZoneFormat = copyFrom.timeZoneFormat;
			localeFormat = copyFrom.localeFormat;
			binaryFormat = copyFrom.binaryFormat;
			enumFormat = copyFrom.enumFormat;
			uuidFormat = copyFrom.uuidFormat;
			bitSetFormat = copyFrom.bitSetFormat;
			bigNumberFormat = copyFrom.bigNumberFormat;
			booleanFormat = copyFrom.booleanFormat;
			floatFormat = copyFrom.floatFormat;
			currencyFormat = copyFrom.currencyFormat;
			classFormat = copyFrom.classFormat;
			classLoader = copyFrom.classLoader;
			classNameGuard = copyFrom.classNameGuard;
			typePropertyName = copyFrom.typePropertyName;
			useJavaBeanIntrospector = copyFrom.useJavaBeanIntrospector;
			validateSchema = copyFrom.validateSchema;
			beanStore = copyFrom.beanStore;
			activeView = copyFrom.activeView;
			disableDefaultViewInclusion = ! copyFrom.defaultViewInclusion;
		}

		/**
		 * Copy constructor.
		 *
		 * @param copyFrom The builder to copy from.
		 */
		protected Builder(Builder copyFrom) {
			super(copyFrom);
			beanClassVisibility = copyFrom.beanClassVisibility;
			beanConstructorVisibility = copyFrom.beanConstructorVisibility;
			beanDictionary = cp(copyFrom.beanDictionary);
			beanFieldVisibility = copyFrom.beanFieldVisibility;
			beanMapPutReturnsOldValue = copyFrom.beanMapPutReturnsOldValue;
			beanMethodVisibility = copyFrom.beanMethodVisibility;
			beansRequireDefaultConstructor = copyFrom.beansRequireDefaultConstructor;
			beansRequireSerializable = copyFrom.beansRequireSerializable;
			beansRequireSettersForGetters = copyFrom.beansRequireSettersForGetters;
			disableBeansRequireSomeProperties = copyFrom.disableBeansRequireSomeProperties;
			disableIgnoreMissingSetters = copyFrom.disableIgnoreMissingSetters;
			disableIgnoreTransientFields = copyFrom.disableIgnoreTransientFields;
			disableIgnoreUnknownNullBeanProperties = copyFrom.disableIgnoreUnknownNullBeanProperties;
			disableInterfaceProxies = copyFrom.disableInterfaceProxies;
			findFluentSetters = copyFrom.findFluentSetters;
			ignoreInvocationExceptionsOnGetters = copyFrom.ignoreInvocationExceptionsOnGetters;
			ignoreInvocationExceptionsOnSetters = copyFrom.ignoreInvocationExceptionsOnSetters;
			ignoreUnknownBeanProperties = copyFrom.ignoreUnknownBeanProperties;
			ignoreUnknownEnumValues = copyFrom.ignoreUnknownEnumValues;
			locale = copyFrom.locale;
			mediaType = copyFrom.mediaType;
			notBeanClasses = new TreeSet<>(copyFrom.notBeanClasses);
			notBeanPackages = toSortedSet(copyFrom.notBeanPackages);
			propertyNamer = copyFrom.propertyNamer;
			unsortedProperties = copyFrom.unsortedProperties;
			recordComponentOrder = copyFrom.recordComponentOrder;
			swaps = cp(copyFrom.swaps);
			timeZone = copyFrom.timeZone;
			durationFormat = copyFrom.durationFormat;
			periodFormat = copyFrom.periodFormat;
			calendarFormat = copyFrom.calendarFormat;
			dateFormat = copyFrom.dateFormat;
			temporalFormat = copyFrom.temporalFormat;
			timeZoneFormat = copyFrom.timeZoneFormat;
			localeFormat = copyFrom.localeFormat;
			binaryFormat = copyFrom.binaryFormat;
			enumFormat = copyFrom.enumFormat;
			uuidFormat = copyFrom.uuidFormat;
			bitSetFormat = copyFrom.bitSetFormat;
			bigNumberFormat = copyFrom.bigNumberFormat;
			booleanFormat = copyFrom.booleanFormat;
			floatFormat = copyFrom.floatFormat;
			currencyFormat = copyFrom.currencyFormat;
			classFormat = copyFrom.classFormat;
			classLoader = copyFrom.classLoader;
			classNameGuard = copyFrom.classNameGuard;
			typePropertyName = copyFrom.typePropertyName;
			useJavaBeanIntrospector = copyFrom.useJavaBeanIntrospector;
			validateSchema = copyFrom.validateSchema;
			beanStore = copyFrom.beanStore;
			activeView = copyFrom.activeView;
			disableDefaultViewInclusion = copyFrom.disableDefaultViewInclusion;
		}

		/**
		 * Minimum bean class visibility.
		 *
		 * <p>
		 * Classes are not considered beans unless they meet the minimum visibility requirements.
		 * For example, if the visibility is <jsf>PUBLIC</jsf> and the bean class is <jk>protected</jk>, then the class
		 * will not be interpreted as a bean class and be serialized as a string.
		 * Use this setting to reduce the visibility requirement.
		 *
		 * <h4 class='section'>Example:</h4>
		 * <p class='bjava'>
		 * 	<jc>// A bean with a protected class and one field.</jc>
		 * 	<jk>protected class</jk> MyBean {
		 * 		<jk>public</jk> String <jf>foo</jf> = <js>"bar"</js>;
		 * 	}
		 *
		 * 	<jc>// Create a serializer that's capable of serializing the class.</jc>
		 * 	WriterSerializer <jv>serializer</jv> = JsonSerializer
		 * 		.<jsm>create</jsm>()
		 * 		.beanClassVisibility(<jsf>PROTECTED</jsf>)
		 * 		.build();
		 *
		 * 	<jc>// Produces:  {"foo","bar"}</jc>
		 * 	String <jv>json</jv> = <jv>serializer</jv>.write(<jk>new</jk> MyBean());
		 * </p>
		 *
		 * <h4 class='section'>Notes:</h4><ul>
		 * 	<li class='note'>The {@link Bean @Marshalled} annotation can be used on a non-public bean class to override this setting.
		 * 	<li class='note'>The {@link BeanIgnore @BeanIgnore} annotation can also be used on a public bean class to ignore it as a bean.
		 * </ul>
		 *
		 * <h4 class='section'>See Also:</h4><ul>
		 * 	<li class='ja'>{@link BeanConfig#beanClassVisibility()}
		 * </ul>
		 *
		 * @param value
		 * 	The new value for this setting.
		 * 	<br>The default is {@link Visibility#PUBLIC}.
		 * 	<br>Cannot be <jk>null</jk>.
		 * @return This object.
		 */
		public Builder beanClassVisibility(Visibility value) {
			beanClassVisibility = reqnn("value", value);
			return this;
		}

		/**
		 * Minimum bean constructor visibility.
		 *
		 * <p>
		 * Only look for constructors with the specified minimum visibility.
		 *
		 * <p>
		 * This setting affects the logic for finding no-arg constructors for bean.  Normally, only <jk>public</jk> no-arg
		 * constructors are used.  Use this setting if you want to reduce the visibility requirement.
		 *
		 * <h4 class='section'>Example:</h4>
		 * <p class='bjava'>
		 * 	<jc>// A bean with a protected constructor and one field.</jc>
		 * 	<jk>public class</jk> MyBean {
		 * 		<jk>public</jk> String <jf>foo</jf>;
		 *
		 * 		<jk>protected</jk> MyBean() {}
		 * 	}
		 *
		 * 	<jc>// Create a parser capable of calling the protected constructor.</jc>
		 * 	ReaderParser <jv>parser</jv> = ReaderParser
		 * 		.<jsm>create</jsm>()
		 * 		.beanConstructorVisibility(<jsf>PROTECTED</jsf>)
		 * 		.build();
		 *
		 * 	<jc>// Use it.</jc>
		 * 	MyBean <jv>myBean</jv> = <jv>parser</jv>.read(<js>"{foo:'bar'}"</js>, MyBean.<jk>class</jk>);
		 * </p>
		 *
		 * <h4 class='section'>Notes:</h4><ul>
		 * 	<li class='note'>The {@link BeanCtor @BeanCtor} annotation can also be used to expose a non-public constructor.
		 * 	<li class='note'>The {@link BeanIgnore @BeanIgnore} annotation can also be used on a public bean constructor to ignore it.
		 * </ul>
		 *
		 * <h4 class='section'>See Also:</h4><ul>
		 * 	<li class='ja'>{@link BeanConfig#beanConstructorVisibility()}
		 * </ul>
		 *
		 * @param value
		 * 	The new value for this setting.
		 * 	<br>The default is {@link Visibility#PUBLIC}.
		 * 	<br>Cannot be <jk>null</jk>.
		 * @return This object.
		 */
		public Builder beanConstructorVisibility(Visibility value) {
			beanConstructorVisibility = reqnn("value", value);
			return this;
		}

		/**
		 * Returns the bean dictionary list.
		 *
		 * <p>
		 * Gives access to the inner list if you need to make more than simple additions via {@link #beanDictionary(Class...)}.
		 *
		 * @return The bean dictionary list.
		 * @see #beanDictionary(Class...)
		 */
		public List<ClassInfo> beanDictionary() {
			return beanDictionary;
		}

		/**
		 * Convenience method for {@link #beanDictionary(ClassInfo...)} that accepts {@link Class} objects.
		 *
		 * @param values
		 * 	The values to add to this setting.
		 * 	<br>Cannot contain <jk>null</jk> values.
		 * @return This object.
		 * @see #beanDictionary(ClassInfo...)
		 */
		public Builder beanDictionary(Class<?>...values) {
			reqnns("values", values);
			return beanDictionary(Stream.of(values).map(x -> info(x)).toArray(ClassInfo[]::new));
		}

		/**
		 * Bean dictionary.
		 *
		 * <p>
		 * The list of classes that make up the bean dictionary in this bean context.
		 *
		 * <p>
		 * Values are prepended to the list so that later calls can override classes of earlier calls.
		 *
		 * <p>
		 * A dictionary is a name/class mapping used to find class types during parsing when they cannot be inferred
		 * through reflection.  The names are defined through the {@link Marshalled#typeName() @Marshalled(typeName)} annotation defined
		 * on the bean class.  For example, if a class <c>Foo</c> has a type-name of <js>"myfoo"</js>, then it would end up
		 * serialized as <js>"{_type:'myfoo',...}"</js> in JSON
		 * or <js>"&lt;myfoo&gt;...&lt;/myfoo&gt;"</js> in XML.
		 *
		 * <p>
		 * This setting tells the parsers which classes to look for when resolving <js>"_type"</js> attributes.
		 *
		 * <p>
		 * Values can consist of any of the following types:
		 * <ul>
		 * 	<li>Any bean class that specifies a value for {@link Marshalled#typeName() @Marshalled(typeName)}.
		 * 	<li>Any subclass of {@link BeanDictionaryList} containing a collection of bean classes with type name annotations.
		 * 	<li>Any subclass of {@link BeanDictionaryMap} containing a mapping of type names to classes without type name annotations.
		 * 	<li>Any array or collection of the objects above.
		 * </ul>
		 *
		 * <h4 class='section'>Example:</h4>
		 * <p class='bjava'>
		 * 	<jc>// POJOs with @Marshalled(name) annotations.</jc>
		 * 	<ja>@Marshalled</ja>(typeName=<js>"foo"</js>)
		 * 	<jk>public class</jk> Foo {...}
		 * 	<ja>@Marshalled</ja>(typeName=<js>"bar"</js>)
		 * 	<jk>public class</jk> Bar {...}
		 *
		 * 	<jc>// Create a parser and tell it which classes to try to resolve.</jc>
		 * 	ReaderParser <jv>parser</jv> = JsonParser
		 * 		.<jsm>create</jsm>()
		 * 		.dictionary(Foo.<jk>class</jk>, Bar.<jk>class</jk>)
		 * 		.addBeanTypes()
		 * 		.build();
		 *
		 * 	<jc>// A bean with a field with an indeterminate type.</jc>
		 * 	<jk>public class</jk> MyBean {
		 * 		<jk>public</jk> Object <jf>mySimpleField</jf>;
		 * 	}
		 *
		 * 	<jc>// Parse bean.</jc>
		 * 	MyBean <jv>myBean</jv> = <jv>parser</jv>.read(<js>"{mySimpleField:{_type:'foo',...}}"</js>, MyBean.<jk>class</jk>);
		 * </p>
		 *
		 * <p>
		 * Another option is to use the {@link Marshalled#dictionary()} annotation on the POJO class itself:
		 *
		 * <p class='bjava'>
		 * 	<jc>// Instead of by parser, define a bean dictionary on a class through an annotation.</jc>
		 * 	<jc>// This applies to all properties on this class and all subclasses.</jc>
		 * 	<ja>@Marshalled</ja>(dictionary={Foo.<jk>class</jk>,Bar.<jk>class</jk>})
		 * 	<jk>public class</jk> MyBean {
		 * 		<jk>public</jk> Object <jf>mySimpleField</jf>;  <jc>// May contain Foo or Bar object.</jc>
		 * 		<jk>public</jk> Map&lt;String,Object&gt; <jf>myMapField</jf>;  <jc>// May contain Foo or Bar objects.</jc>
		 * 	}
		 * </p>
		 *
		 * <p>
		 * 	A typical usage is to allow for HTML documents to be parsed back into HTML beans:
		 * <p class='bjava'>
		 * 	<jc>// Use the predefined HTML5 bean dictionary which is a BeanDictionaryList.</jc>
		 * 	ReaderParser <jv>parser</jv> = HtmlParser
		 * 		.<jsm>create</jsm>()
		 * 		.dictionary(HtmlBeanDictionary.<jk>class</jk>)
		 * 		.build();
		 *
		 * 	<jc>// Parse an HTML body into HTML beans.</jc>
		 * 	Body <jv>body</jv> = <jv>parser</jv>.read(<js>"&lt;body&gt;&lt;ul&gt;&lt;li&gt;foo&lt;/li&gt;&lt;li&gt;bar&lt;/li&gt;&lt;/ul&gt;"</js>, Body.<jk>class</jk>);
		 * </p>
		 *
		 * <h4 class='section'>See Also:</h4><ul>
		 * 	<li class='ja'>{@link Marshalled#dictionary()}
		 * 	<li class='ja'>{@link MarshalledProp#dictionary()}
		 * 	<li class='ja'>{@link MarshalledConfig#dictionary()}
		 * 	<li class='ja'>{@link MarshalledConfig#dictionary_replace()}
		 * 	<li class='jm'>{@link MarshallingContext.Builder#beanDictionary(ClassInfo...)}
		 * </ul>
		 *
		 * @param values
		 * 	The values to add to this setting.
		 * 	<br>Cannot contain <jk>null</jk> values.
		 * @return This object.
		 */
		public Builder beanDictionary(ClassInfo...values) {
			reqnns("values", values);
			return beanDictionary(l(values));
		}

		/**
		 * Same as {@link #beanDictionary(ClassInfo...)} but allows you to pass in a collection of class info objects.
		 *
		 * @param values
		 * 	The values to add to this setting.
		 * 	<br>Cannot be <jk>null</jk> or contain <jk>null</jk> values.
		 * @return This object.
		 * @see #beanDictionary(ClassInfo...)
		 */
		public Builder beanDictionary(Collection<ClassInfo> values) {
			reqnns("values", values);
			beanDictionary().addAll(0, values);
			return this;
		}

		/**
		 * Minimum bean field visibility.
		 *
		 * <p>
		 * Only look for bean fields with the specified minimum visibility.
		 *
		 * <p>
		 * This affects which fields on a bean class are considered bean properties.  Normally only <jk>public</jk> fields are considered.
		 * Use this setting if you want to reduce the visibility requirement.
		 *
		 * <h4 class='section'>Example:</h4>
		 * <p class='bjava'>
		 * 	<jc>// A bean with a protected field.</jc>
		 * 	<jk>public class</jk> MyBean {
		 * 		<jk>protected</jk> String <jf>foo</jf> = <js>"bar"</js>;
		 * 	}
		 *
		 * 	<jc>// Create a serializer that recognizes the protected field.</jc>
		 * 	WriterSerializer <jv>serializer</jv> = JsonSerializer
		 * 		.<jsm>create</jsm>()
		 * 		.beanFieldVisibility(<jsf>PROTECTED</jsf>)
		 * 		.build();
		 *
		 * 	<jc>// Produces:  {"foo":"bar"}</jc>
		 * 	String <jv>json</jv> = <jv>serializer</jv>.write(<jk>new</jk> MyBean());
		 * </p>
		 *
		 * <p>
		 * Bean fields can be ignored as properties entirely by setting the value to {@link Visibility#NONE}
		 *
		 * <p class='bjava'>
		 * 	<jc>// Disable using fields as properties entirely.</jc>
		 * 	WriterSerializer <jv>serializer</jv> = JsonSerializer
		 * 		.<jsm>create</jsm>()
		 * 		.beanFieldVisibility(<jsf>NONE</jsf>)
		 * 		.build();
		 * </p>
		 *
		 * <h4 class='section'>Notes:</h4><ul>
		 * 	<li class='note'>The {@link BeanProp @BeanProp} annotation can also be used to expose a non-public field.
		 * 	<li class='note'>The {@link BeanIgnore @BeanIgnore} annotation can also be used on a public bean field to ignore it as a bean property.
		 * </ul>
		 *
		 * <h4 class='section'>See Also:</h4><ul>
		 * 	<li class='ja'>{@link BeanConfig#beanFieldVisibility()}
		 * </ul>
		 *
		 * @param value
		 * 	The new value for this setting.
		 * 	<br>The default is {@link Visibility#PUBLIC}.
		 * 	<br>Cannot be <jk>null</jk>.
		 * @return This object.
		 */
		public Builder beanFieldVisibility(Visibility value) {
			beanFieldVisibility = reqnn("value", value);
			return this;
		}

		/**
		 * Bean interceptor.
		 *
		 * <p>
		 * Bean interceptors can be used to intercept calls to getters and setters and alter their values in transit.
		 *
		 * <h4 class='section'>Example:</h4>
		 * <p class='bjava'>
		 * 	<jc>// Interceptor that strips out sensitive information.</jc>
		 * 	<jk>public class</jk> AddressInterceptor <jk>extends</jk> BeanInterceptor&lt;Address&gt; {
		 *
		 * 		<jk>public</jk> Object readProperty(Address <jv>bean</jv>, String <jv>name</jv>, Object <jv>value</jv>) {
		 * 			<jk>if</jk> (<js>"taxInfo"</js>.equals(<jv>name</jv>))
		 * 				<jk>return</jk> <js>"redacted"</js>;
		 * 			<jk>return</jk> <jv>value</jv>;
		 * 		}
		 *
		 * 		<jk>public</jk> Object writeProperty(Address <jv>bean</jv>, String <jv>name</jv>, Object <jv>value</jv>) {
		 * 			<jk>if</jk> (<js>"taxInfo"</js>.equals(<jv>name</jv>) &amp;&amp; <js>"redacted"</js>.equals(<jv>value</jv>))
		 * 				<jk>return</jk> TaxInfoUtils.<jsm>lookup</jsm>(<jv>bean</jv>.getStreet(), <jv>bean</jv>.getCity(), <jv>bean</jv>.getState());
		 * 			<jk>return</jk> <jv>value</jv>;
		 * 		}
		 * 	}
		 *
		 * 	<jc>// Our bean class.</jc>
		 * 	<jk>public class</jk> Address {
		 * 		<jk>public</jk> String getTaxInfo() {...}
		 * 		<jk>public void</jk> setTaxInfo(String <jv>value</jv>) {...}
		 * 	}
		 *
		 * 	<jc>// Register filter on serializer or parser.</jc>
		 * 	WriterSerializer <jv>serializer</jv> = JsonSerializer
		 * 		.<jsm>create</jsm>()
		 * 		.beanInterceptor(Address.<jk>class</jk>, AddressInterceptor.<jk>class</jk>)
		 * 		.build();
		 *
		 * 	<jc>// Produces:  {"taxInfo":"redacted"}</jc>
		 * 	String <jv>json</jv> = <jv>serializer</jv>.write(<jk>new</jk> Address());
		 * </p>
		 *
		 * <h4 class='section'>See Also:</h4><ul>
		 * 	<li class='jc'>{@link BeanInterceptor}
		 * 	<li class='ja'>{@link Marshalled#interceptor() @Marshalled(interceptor)}
		 * </ul>
		 *
		 * @param on The bean that the filter applies to.
		 * 	<br>Cannot be <jk>null</jk>.
		 * @param value
		 * 	The new value for this setting.
		 * 	<br>Cannot be <jk>null</jk>.
		 * @return This object.
		 */
		public Builder beanInterceptor(Class<?> on, Class<? extends BeanInterceptor<?>> value) {
			reqnn("on", on);
			reqnn("value", value);
			return annotations(MarshalledApplyAnnotation.create(on).value(MarshalledAnnotation.create().interceptor(value).build()).build());
		}

		/**
		 * BeanMap.put() returns old property value.
		 *
		 * <p>
		 * When enabled, then the {@link BeanMap#put(String,Object) BeanMap.put()} method will return old property
		 * values.  Otherwise, it returns <jk>null</jk>.
		 *
		 * <p>
		 * Disabled by default because it introduces a slight performance penalty during serialization.
		 *
		 * <h4 class='section'>Example:</h4>
		 * <p class='bjava'>
		 * 	<jc>// Create a context that creates BeanMaps with normal put() behavior.</jc>
		 * 	MarshallingContext <jv>context</jv> = MarshallingContext
		 * 		.<jsm>create</jsm>()
		 * 		.beanMapPutReturnsOldValue()
		 * 		.build();
		 *
		 * 	BeanMap&lt;MyBean&gt; <jv>myBeanMap</jv> = <jv>context</jv>.createSession().toBeanMap(<jk>new</jk> MyBean());
		 * 	<jv>myBeanMap</jv>.put(<js>"foo"</js>, <js>"bar"</js>);
		 * 	Object <jv>oldValue</jv> = <jv>myBeanMap</jv>.put(<js>"foo"</js>, <js>"baz"</js>);  <jc>// oldValue == "bar"</jc>
		 * </p>
		 *
		 * <h4 class='section'>See Also:</h4><ul>
		 * 	<li class='ja'>{@link BeanConfig#beanMapPutReturnsOldValue()}
		 * </ul>
		 *
		 * @return This object.
		 */
		public Builder beanMapPutReturnsOldValue() {
			return beanMapPutReturnsOldValue(true);
		}

		/**
		 * Same as {@link #beanMapPutReturnsOldValue()} but allows you to explicitly specify the value.
		 *
		 * @param value The value for this setting.
		 * @return This object.
		 */
		public Builder beanMapPutReturnsOldValue(boolean value) {
			beanMapPutReturnsOldValue = value;
			return this;
		}

		/**
		 * Minimum bean method visibility.
		 *
		 * <p>
		 * Only look for bean methods with the specified minimum visibility.
		 *
		 * <p>
		 * This affects which methods are detected as getters and setters on a bean class. Normally only <jk>public</jk> getters and setters are considered.
		 * Use this setting if you want to reduce the visibility requirement.
		 *
		 * <h4 class='section'>Example:</h4>
		 * <p class='bjava'>
		 * 	<jc>// A bean with a protected getter.</jc>
		 * 	<jk>public class</jk> MyBean {
		 * 		<jk>public</jk> String getFoo() { <jk>return</jk> <js>"foo"</js>; }
		 * 		<jk>protected</jk> String getBar() { <jk>return</jk> <js>"bar"</js>; }
		 * 	}
		 *
		 * 	<jc>// Create a serializer that looks for protected getters and setters.</jc>
		 * 	WriterSerializer <jv>serializer</jv> = JsonSerializer
		 * 		.<jsm>create</jsm>()
		 * 		.beanMethodVisibility(<jsf>PROTECTED</jsf>)
		 * 		.build();
		 *
		 * 	<jc>// Produces:  {"foo":"foo","bar":"bar"}</jc>
		 * 	String <jv>json</jv> = <jv>serializer</jv>.write(<jk>new</jk> MyBean());
		 * </p>
		 *
		 * <h4 class='section'>Notes:</h4><ul>
		 * 	<li class='note'>The {@link BeanProp @BeanProp} annotation can also be used to expose a non-public method.
		 * 	<li class='note'>The {@link BeanIgnore @BeanIgnore} annotation can also be used on a public bean getter/setter to ignore it as a bean property.
		 * </ul>
		 *
		 * <h4 class='section'>See Also:</h4><ul>
		 * 	<li class='ja'>{@link BeanConfig#beanMethodVisibility()}
		 * </ul>
		 *
		 * @param value
		 * 	The new value for this setting.
		 * 	<br>The default is {@link Visibility#PUBLIC}
		 * @return This object.
		 */
		public Builder beanMethodVisibility(Visibility value) {
			beanMethodVisibility = reqnn("value", value);
			return this;
		}

		/**
		 * Bean property includes.
		 *
		 * <p>
		 * Specifies the set and order of names of properties associated with the bean class.
		 *
		 * <p>
		 * For example, <c>beanProperties(MyBean.<jk>class</jk>, <js>"foo,bar"</js>)</c> means only serialize the <c>foo</c> and
		 * <c>bar</c> properties on the specified bean.  Likewise, parsing will ignore any bean properties not specified
		 * and either throw an exception or silently ignore them depending on whether {@link #ignoreUnknownBeanProperties()}
		 * has been called.
		 *
		 * <p>
		 * This value is entirely optional if you simply want to expose all the getters and public fields on
		 * a class as bean properties.  However, it's useful if you want certain getters to be ignored or you want the properties to be
		 * serialized in a particular order.  Note that on IBM JREs, the property order is the same as the order in the source code,
		 * whereas on Oracle JREs, the order is entirely random.
		 *
		 * <p>
		 * Setting applies to specified class and all subclasses.
		 *
		 * <h4 class='section'>Example:</h4>
		 * <p class='bjava'>
		 * 	<jc>// A bean with 3 properties.</jc>
		 * 	<jk>public class</jk> MyBean {
		 * 		<jk>public</jk> String
		 * 			<jf>foo</jf> = <js>"foo"</js>,
		 * 			<jf>bar</jf> = <js>"bar"</js>,
		 * 			<jf>baz</jf> = <js>"baz"</js>;
		 * 	}
		 *
		 * 	<jc>// Create a serializer that includes only the 'foo' and 'bar' properties on the MyBean class.</jc>
		 * 	WriterSerializer <jv>serializer</jv> = JsonSerializer
		 * 		.<jsm>create</jsm>()
		 * 		.beanProperties(MyBean.<jk>class</jk>, <js>"foo,bar"</js>)
		 * 		.build();
		 *
		 * 	<jc>// Produces:  {"foo":"foo","bar":"bar"}</jc>
		 * 	String <jv>json</jv> = <jv>serializer</jv>.write(<jk>new</jk> MyBean());
		 * </p>
		 *
		 * <p>
		 * This method is functionally equivalent to the following code:
		 * <p class='bjava'>
		 * 	<jv>builder</jv>.annotations(MarshalledAnnotation.<jsm>create</jsm>(<jv>beanClass</jv>).properties(<jv>properties</jv>).build());
		 * </p>
		 *
		 * <h4 class='section'>See Also:</h4><ul>
		 * 	<li class='jma'>{@link BeanType#properties()}/{@link BeanType#p()} - On an annotation on the bean class itself.
		 * </ul>
		 *
		 * @param beanClass The bean class.
		 * 	<br>Cannot be <jk>null</jk>.
		 * @param properties Comma-delimited list of property names.
		 * 	<br>Cannot be <jk>null</jk>.
		 * @return This object.
		 */
		public Builder beanProperties(Class<?> beanClass, String properties) {
			reqnn("beanClass", beanClass);
			reqnn("properties", properties);
			return annotations(BeanTypeApplyAnnotation.create(beanClass).value(BeanTypeAnnotation.create().p(properties).build()).build());
		}

		/**
		 * Bean property includes.
		 *
		 * <p>
		 * Specifies the set and order of names of properties associated with bean classes.
		 *
		 * <p>
		 * For example, <c>beanProperties(AMap.<jsm>of</jsm>(<js>"MyBean"</js>, <js>"foo,bar"</js>))</c> means only serialize the <c>foo</c> and
		 * <c>bar</c> properties on the specified bean.  Likewise, parsing will ignore any bean properties not specified
		 * and either throw an exception or silently ignore them depending on whether {@link #ignoreUnknownBeanProperties()}
		 * has been called.
		 *
		 * <p>
		 * This value is entirely optional if you simply want to expose all the getters and public fields on
		 * a class as bean properties.  However, it's useful if you want certain getters to be ignored or you want the properties to be
		 * serialized in a particular order.  Note that on IBM JREs, the property order is the same as the order in the source code,
		 * whereas on Oracle JREs, the order is entirely random.
		 *
		 * <p>
		 * Setting applies to specified class and all subclasses.
		 *
		 * <h4 class='section'>Example:</h4>
		 * <p class='bjava'>
		 * 	<jc>// A bean with 3 properties.</jc>
		 * 	<jk>public class</jk> MyBean {
		 * 		<jk>public</jk> String
		 * 			<jf>foo</jf> = <js>"foo"</js>,
		 * 			<jf>bar</jf> = <js>"bar"</js>,
		 * 			<jf>baz</jf> = <js>"baz"</js>;
		 * 	}
		 *
		 * 	<jc>// Create a serializer that includes only the 'foo' and 'bar' properties on the MyBean class.</jc>
		 * 	WriterSerializer <jv>serializer</jv> = JsonSerializer
		 * 		.<jsm>create</jsm>()
		 * 		.beanProperties(AMap.<jsm>of</jsm>(<js>"MyBean"</js>, <js>"foo,bar"</js>))
		 * 		.build();
		 *
		 * 	<jc>// Produces:  {"foo":"foo","bar":"bar"}</jc>
		 * 	String <jv>json</jv> = <jv>serializer</jv>.write(<jk>new</jk> MyBean());
		 * </p>
		 *
		 * <p>
		 * This method is functionally equivalent to the following code for each entry:
		 * <p class='bjava'>
		 * 	<jv>builder</jv>.annotations(MarshalledAnnotation.<jsm>create</jsm>(<jv>key</jv>).properties(<jv>value</jv>.toString()).build());
		 * </p>
		 *
		 * <h4 class='section'>See Also:</h4><ul>
		 * 	<li class='jma'>{@link BeanType#properties()} / {@link BeanType#p()}- On an annotation on the bean class itself.
		 * </ul>
		 *
		 * @param values
		 * 	The values to add to this builder.
		 * 	<br>Keys are bean class names which can be a simple name, fully-qualified name, or <js>"*"</js> for all beans.
		 * 	<br>Values are comma-delimited lists of property names.  Non-String objects are first converted to Strings.
		 * 	<br>Cannot be <jk>null</jk>.
		 * @return This object.
		 */
		public Builder beanProperties(Map<String,Object> values) {
			reqnn("values", values);
			values.forEach((k, v) -> annotations(BeanTypeApplyAnnotation.create(k).value(BeanTypeAnnotation.create().p(s(v)).build()).build()));
			return this;
		}

		/**
		 * Bean property includes.
		 *
		 * <p>
		 * Specifies the set and order of names of properties associated with the bean class.
		 *
		 * <p>
		 * For example, <c>beanProperties(<js>"MyBean"</js>, <js>"foo,bar"</js>)</c> means only serialize the <c>foo</c> and
		 * <c>bar</c> properties on the specified bean.  Likewise, parsing will ignore any bean properties not specified
		 * and either throw an exception or silently ignore them depending on whether {@link #ignoreUnknownBeanProperties()}
		 * has been called.
		 *
		 * <p>
		 * This value is entirely optional if you simply want to expose all the getters and public fields on
		 * a class as bean properties.  However, it's useful if you want certain getters to be ignored or you want the properties to be
		 * serialized in a particular order.  Note that on IBM JREs, the property order is the same as the order in the source code,
		 * whereas on Oracle JREs, the order is entirely random.
		 *
		 * <p>
		 * Setting applies to specified class and all subclasses.
		 *
		 * <h4 class='section'>Example:</h4>
		 * <p class='bjava'>
		 * 	<jc>// A bean with 3 properties.</jc>
		 * 	<jk>public class</jk> MyBean {
		 * 		<jk>public</jk> String
		 * 			<jf>foo</jf> = <js>"foo"</js>,
		 * 			<jf>bar</jf> = <js>"bar"</js>,
		 * 			<jf>baz</jf> = <js>"baz"</js>;
		 * 	}
		 *
		 * 	<jc>// Create a serializer that includes only the 'foo' and 'bar' properties on the MyBean class.</jc>
		 * 	WriterSerializer <jv>serializer</jv> = JsonSerializer
		 * 		.<jsm>create</jsm>()
		 * 		.beanProperties(<js>"MyBean"</js>, <js>"foo,bar"</js>)
		 * 		.build();
		 *
		 * 	<jc>// Produces:  {"foo":"foo","bar":"bar"}</jc>
		 * 	String <jv>json</jv> = <jv>serializer</jv>.write(<jk>new</jk> MyBean());
		 * </p>
		 *
		 * <p>
		 * This method is functionally equivalent to the following code:
		 * <p class='bjava'>
		 * 	<jv>builder</jv>.annotations(MarshalledAnnotation.<jsm>create</jsm>(<jv>beanClassName</jv>).properties(<jv>properties</jv>).build());
		 * </p>
		 *
		 * <h4 class='section'>See Also:</h4><ul>
		 * 	<li class='jma'>{@link BeanType#properties()} / {@link BeanType#p()} - On an annotation on the bean class itself.
		 * </ul>
		 *
		 * @param beanClassName
		 * 	The bean class name.
		 * 	<br>Can be a simple name, fully-qualified name, or <js>"*"</js> for all beans.
		 * @param properties Comma-delimited list of property names.
		 * 	<br>Cannot be <jk>null</jk>.
		 * @return This object.
		 */
		public Builder beanProperties(String beanClassName, String properties) {
			reqnn("beanClassName", beanClassName);
			reqnn("properties", properties);
			return annotations(BeanTypeApplyAnnotation.create(beanClassName).value(BeanTypeAnnotation.create().p(properties).build()).build());
		}

		/**
		 * Bean property excludes.
		 *
		 * <p>
		 * Specifies to exclude the specified list of properties for the specified bean class.
		 *
		 * <p>
		 * Same as {@link #beanProperties(Class, String)} except you specify a list of bean property names that you want to exclude from
		 * serialization.
		 *
		 * <p>
		 * Setting applies to specified class and all subclasses.
		 *
		 * <h4 class='section'>Example:</h4>
		 * <p class='bjava'>
		 * 	<jc>// A bean with 3 properties.</jc>
		 * 	<jk>public class</jk> MyBean {
		 * 		<jk>public</jk> String
		 * 			<jf>foo</jf> = <js>"foo"</js>,
		 * 			<jf>bar</jf> = <js>"bar"</js>,
		 * 			<jf>baz</jf> = <js>"baz"</js>;
		 * 	}
		 *
		 * 	<jc>// Create a serializer that excludes the "bar" and "baz" properties on the MyBean class.</jc>
		 * 	WriterSerializer <jv>serializer</jv> = JsonSerializer
		 * 		.<jsm>create</jsm>()
		 * 		.beanPropertiesExcludes(MyBean.<jk>class</jk>, <js>"bar,baz"</js>)
		 * 		.build();
		 *
		 * 	<jc>// Produces:  {"foo":"foo"}</jc>
		 * 	String <jv>json</jv> = <jv>serializer</jv>.write(<jk>new</jk> MyBean());
		 * </p>
		 *
		 * <p>
		 * This method is functionally equivalent to the following code:
		 * <p class='bjava'>
		 * 	<jv>builder</jv>.annotations(MarshalledAnnotation.<jsm>create</jsm>(<jv>beanClass</jv>).excludeProperties(<jv>properties</jv>).build());
		 * </p>
		 *
		 * <h4 class='section'>See Also:</h4><ul>
		 * 	<li class='jma'>{@link BeanType#excludeProperties()} / {@link BeanType#xp()}
		 * </ul>
		 *
		 * @param beanClass The bean class.
		 * 	<br>Cannot be <jk>null</jk>.
		 * @param properties Comma-delimited list of property names.
		 * 	<br>Cannot be <jk>null</jk>.
		 * @return This object.
		 */
		public Builder beanPropertiesExcludes(Class<?> beanClass, String properties) {
			reqnn("beanClass", beanClass);
			reqnn("properties", properties);
			return annotations(BeanTypeApplyAnnotation.create(beanClass).value(BeanTypeAnnotation.create().xp(properties).build()).build());
		}

		/**
		 * Bean property excludes.
		 *
		 * <p>
		 * Specifies to exclude the specified list of properties for the specified bean classes.
		 *
		 * <p>
		 * Same as {@link #beanProperties(Map)} except you specify a list of bean property names that you want to exclude from
		 * serialization.
		 *
		 * <p>
		 * Setting applies to specified class and all subclasses.
		 *
		 * <h4 class='section'>Example:</h4>
		 * <p class='bjava'>
		 * 	<jc>// A bean with 3 properties.</jc>
		 * 	<jk>public class</jk> MyBean {
		 * 		<jk>public</jk> String
		 * 			<jf>foo</jf> = <js>"foo"</js>,
		 * 			<jf>bar</jf> = <js>"bar"</js>,
		 * 			<jf>baz</jf> = <js>"baz"</js>;
		 * 	}
		 *
		 * 	<jc>// Create a serializer that excludes the "bar" and "baz" properties on the MyBean class.</jc>
		 * 	WriterSerializer <jv>serializer</jv> = JsonSerializer
		 * 		.<jsm>create</jsm>()
		 * 		.beanPropertiesExcludes(AMap.of(<js>"MyBean"</js>, <js>"bar,baz"</js>))
		 * 		.build();
		 *
		 * 	<jc>// Produces:  {"foo":"foo"}</jc>
		 * 	String <jv>json</jv> = <jv>serializer</jv>.write(<jk>new</jk> MyBean());
		 * </p>
		 *
		 * <p>
		 * This method is functionally equivalent to the following code for each entry:
		 * <p class='bjava'>
		 * 	<jv>builder</jv>.annotations(MarshalledAnnotation.<jsm>create</jsm>(<jv>key</jv>).excludeProperties(<jv>value</jv>.toString()).build());
		 * </p>
		 *
		 * <h4 class='section'>See Also:</h4><ul>
		 * 	<li class='jma'>{@link BeanType#excludeProperties()} / {@link BeanType#xp()}
		 * </ul>
		 *
		 * @param values
		 * 	The values to add to this builder.
		 * 	<br>Keys are bean class names which can be a simple name, fully-qualified name, or <js>"*"</js> for all beans.
		 * 	<br>Values are comma-delimited lists of property names.  Non-String objects are first converted to Strings.
		 * 	<br>Cannot be <jk>null</jk>.
		 * @return This object.
		 */
		public Builder beanPropertiesExcludes(Map<String,Object> values) {
			reqnn("values", values);
			values.forEach((k, v) -> annotations(BeanTypeApplyAnnotation.create(k).value(BeanTypeAnnotation.create().xp(s(v)).build()).build()));
			return this;
		}

		/**
		 * Bean property excludes.
		 *
		 * <p>
		 * Specifies to exclude the specified list of properties for the specified bean class.
		 *
		 * <p>
		 * Same as {@link #beanPropertiesExcludes(String, String)} except you specify a list of bean property names that you want to exclude from
		 * serialization.
		 *
		 * <p>
		 * Setting applies to specified class and all subclasses.
		 *
		 * <h4 class='section'>Example:</h4>
		 * <p class='bjava'>
		 * 	<jc>// A bean with 3 properties.</jc>
		 * 	<jk>public class</jk> MyBean {
		 * 		<jk>public</jk> String
		 * 			<jf>foo</jf> = <js>"foo"</js>,
		 * 			<jf>bar</jf> = <js>"bar"</js>,
		 * 			<jf>baz</jf> = <js>"baz"</js>;
		 * 	}
		 *
		 * 	<jc>// Create a serializer that excludes the "bar" and "baz" properties on the MyBean class.</jc>
		 * 	WriterSerializer <jv>serializer</jv> = JsonSerializer
		 * 		.<jsm>create</jsm>()
		 * 		.beanPropertiesExcludes(<js>"MyBean"</js>, <js>"bar,baz"</js>)
		 * 		.build();
		 *
		 * 	<jc>// Produces:  {"foo":"foo"}</jc>
		 * 	String <jv>json</jv> = <jv>serializer</jv>.write(<jk>new</jk> MyBean());
		 * </p>
		 *
		 * <p>
		 * This method is functionally equivalent to the following code:
		 * <p class='bjava'>
		 * 	<jv>builder</jv>.annotations(MarshalledAnnotation.<jsm>create</jsm>(<jv>beanClassName</jv>).excludeProperties(<jv>properties</jv>).build());
		 * </p>
		 *
		 * <h4 class='section'>See Also:</h4><ul>
		 * 	<li class='jma'>{@link BeanType#excludeProperties()} / {@link BeanType#xp()}
		 * </ul>
		 *
		 * @param beanClassName
		 * 	The bean class name.
		 * 	<br>Can be a simple name, fully-qualified name, or <js>"*"</js> for all bean classes.
		 * 	<br>Cannot be <jk>null</jk>.
		 * @param properties Comma-delimited list of property names.
		 * 	<br>Cannot be <jk>null</jk>.
		 * @return This object.
		 */
		public Builder beanPropertiesExcludes(String beanClassName, String properties) {
			reqnn("beanClassName", beanClassName);
			reqnn("properties", properties);
			return annotations(BeanTypeApplyAnnotation.create(beanClassName).value(BeanTypeAnnotation.create().xp(properties).build()).build());
		}

		/**
		 * Read-only bean properties.
		 *
		 * <p>
		 * Specifies one or more properties on a bean that are read-only despite having valid getters.
		 * Serializers will serialize such properties as usual, but parsers will silently ignore them.
		 * Note that this is different from the {@link #beanProperties(Class,String) beanProperties}/{@link #beanPropertiesExcludes(Class,String) beanPropertiesExcludes} settings which include or exclude properties
		 * for both serializers and parsers.
		 *
		 * <h4 class='section'>Example:</h4>
		 * <p class='bjava'>
		 * 	<jc>// A bean with 3 properties.</jc>
		 * 	<jk>public class</jk> MyBean {
		 * 		<jk>public</jk> String <jf>foo</jf>, <jf>bar</jf>, <jf>baz</jf>;
		 * 	}
		 *
		 * 	<jc>// Create a serializer with read-only property settings.</jc>
		 * 	WriterSerializer <jv>serializer</jv> = JsonSerializer
		 * 		.<jsm>create</jsm>()
		 * 		.beanPropertiesReadOnly(MyBean.<jk>class</jk>, <js>"bar,baz"</js>)
		 * 		.build();
		 *
		 * 	<jc>// All 3 properties will be serialized.</jc>
		 * 	String <jv>json</jv> = <jv>serializer</jv>.write(<jk>new</jk> MyBean());
		 *
		 * 	<jc>// Create a parser with read-only property settings.</jc>
		 * 	ReaderParser <jv>parser</jv> = JsonParser
		 * 		.<jsm>create</jsm>()
		 * 		.beanPropertiesReadOnly(MyBean.<jk>class</jk>, <js>"bar,baz"</js>)
		 * 		.ignoreUnknownBeanProperties()
		 * 		.build();
		 *
		 * 	<jc>// Parser ignores bar and baz properties.</jc>
		 * 	MyBean <jv>myBean</jv> = <jv>parser</jv>.read(<js>"{foo:'foo',bar:'bar',baz:'baz'}"</js>, MyBean.<jk>class</jk>);
		 * </p>
		 *
		 * <p>
		 * This method is functionally equivalent to the following code:
		 * <p class='bjava'>
		 * 	<jv>builder</jv>.annotations(MarshalledAnnotation.<jsm>create</jsm>(<jv>beanClass</jv>).readOnlyProperties(<jv>properties</jv>).build());
		 * </p>
		 *
		 * <h4 class='section'>See Also:</h4><ul>
		 * 	<li class='jma'>{@link BeanType#readOnlyProperties()} / {@link BeanType#ro()}
		 * </ul>
		 *
		 * @param beanClass The bean class.
		 * 	<br>Cannot be <jk>null</jk>.
		 * @param properties Comma-delimited list of property names.
		 * 	<br>Cannot be <jk>null</jk>.
		 * @return This object.
		 */
		public Builder beanPropertiesReadOnly(Class<?> beanClass, String properties) {
			reqnn("beanClass", beanClass);
			reqnn("properties", properties);
			return annotations(BeanTypeApplyAnnotation.create(beanClass).value(BeanTypeAnnotation.create().ro(properties).build()).build());
		}

		/**
		 * Read-only bean properties.
		 *
		 * <p>
		 * Specifies one or more properties on beans that are read-only despite having valid getters.
		 * Serializers will serialize such properties as usual, but parsers will silently ignore them.
		 * Note that this is different from the {@link #beanProperties(Class,String) beanProperties}/{@link #beanPropertiesExcludes(Class,String) beanPropertiesExcludes} settings which include or exclude properties
		 * for both serializers and parsers.
		 *
		 * <h4 class='section'>Example:</h4>
		 * <p class='bjava'>
		 * 	<jc>// A bean with 3 properties.</jc>
		 * 	<jk>public class</jk> MyBean {
		 * 		<jk>public</jk> String <jf>foo</jf>, <jf>bar</jf>, <jf>baz</jf>;
		 * 	}
		 *
		 * 	<jc>// Create a serializer with read-only property settings.</jc>
		 * 	WriterSerializer <jv>serializer</jv> = JsonSerializer
		 * 		.<jsm>create</jsm>()
		 * 		.beanPropertiesReadOnly(AMap.<jsm>of</jsm>(<js>"MyBean"</js>, <js>"bar,baz"</js>))
		 * 		.build();
		 *
		 * 	<jc>// All 3 properties will be serialized.</jc>
		 * 	String <jv>json</jv> = <jv>serializer</jv>.write(<jk>new</jk> MyBean());
		 *
		 * 	<jc>// Create a parser with read-only property settings.</jc>
		 * 	ReaderParser <jv>parser</jv> = JsonParser
		 * 		.<jsm>create</jsm>()
		 * 		.beanPropertiesReadOnly(AMap.<jsm>of</jsm>(<js>"MyBean"</js>, <js>"bar,baz"</js>))
		 * 		.ignoreUnknownBeanProperties()
		 * 		.build();
		 *
		 * 	<jc>// Parser ignores bar and baz properties.</jc>
		 * 	MyBean <jv>myBean</jv> = <jv>parser</jv>.read(<js>"{foo:'foo',bar:'bar',baz:'baz'}"</js>, MyBean.<jk>class</jk>);
		 * </p>
		 *
		 * <p>
		 * This method is functionally equivalent to the following code for each entry:
		 * <p class='bjava'>
		 * 	<jv>builder</jv>.annotations(MarshalledAnnotation.<jsm>create</jsm>(<jv>key</jv>).readOnlyProperties(<jv>value</jv>.toString()).build());
		 * </p>
		 *
		 * <h4 class='section'>See Also:</h4><ul>
		 * 	<li class='jma'>{@link BeanType#readOnlyProperties()} / {@link BeanType#ro()}
		 * </ul>
		 *
		 * @param values
		 * 	The values to add to this builder.
		 * 	<br>Keys are bean class names which can be a simple name, fully-qualified name, or <js>"*"</js> for all beans.
		 * 	<br>Values are comma-delimited lists of property names.  Non-String objects are first converted to Strings.
		 * 	<br>Cannot be <jk>null</jk>.
		 * @return This object.
		 */
		public Builder beanPropertiesReadOnly(Map<String,Object> values) {
			reqnn("values", values);
			values.forEach((k, v) -> annotations(BeanTypeApplyAnnotation.create(k).value(BeanTypeAnnotation.create().ro(s(v)).build()).build()));
			return this;
		}

		/**
		 * Read-only bean properties.
		 *
		 * <p>
		 * Specifies one or more properties on a bean that are read-only despite having valid getters.
		 * Serializers will serialize such properties as usual, but parsers will silently ignore them.
		 * Note that this is different from the {@link #beanProperties(Class,String) beanProperties}/{@link #beanPropertiesExcludes(Class,String) beanPropertiesExcludes} settings which include or exclude properties
		 * for both serializers and parsers.
		 *
		 * <h4 class='section'>Example:</h4>
		 * <p class='bjava'>
		 * 	<jc>// A bean with 3 properties.</jc>
		 * 	<jk>public class</jk> MyBean {
		 * 		<jk>public</jk> String <jf>foo</jf>, <jf>bar</jf>, <jf>baz</jf>;
		 * 	}
		 *
		 * 	<jc>// Create a serializer with read-only property settings.</jc>
		 * 	WriterSerializer <jv>serializer</jv> = JsonSerializer
		 * 		.<jsm>create</jsm>()
		 * 		.beanPropertiesReadOnly(<js>"MyBean"</js>, <js>"bar,baz"</js>)
		 * 		.build();
		 *
		 * 	<jc>// All 3 properties will be serialized.</jc>
		 * 	String <jv>json</jv> = <jv>serializer</jv>.write(<jk>new</jk> MyBean());
		 *
		 * 	<jc>// Create a parser with read-only property settings.</jc>
		 * 	ReaderParser <jv>parser</jv> = JsonParser
		 * 		.<jsm>create</jsm>()
		 * 		.beanPropertiesReadOnly(<js>"MyBean"</js>, <js>"bar,baz"</js>)
		 * 		.ignoreUnknownBeanProperties()
		 * 		.build();
		 *
		 * 	<jc>// Parser ignores bar and baz properties.</jc>
		 * 	MyBean <jv>myBean</jv> = <jv>parser</jv>.read(<js>"{foo:'foo',bar:'bar',baz:'baz'}"</js>, MyBean.<jk>class</jk>);
		 * </p>
		 *
		 * <p>
		 * This method is functionally equivalent to the following code:
		 * <p class='bjava'>
		 * 	<jv>builder</jv>.annotations(MarshalledAnnotation.<jsm>create</jsm>(<jv>beanClassName</jv>).readOnlyProperties(<jv>properties</jv>).build());
		 * </p>
		 *
		 * <h4 class='section'>See Also:</h4><ul>
		 * 	<li class='jma'>{@link BeanType#readOnlyProperties()} / {@link BeanType#ro()}
		 * </ul>
		 *
		 * @param beanClassName
		 * 	The bean class name.
		 * 	<br>Can be a simple name, fully-qualified name, or <js>"*"</js> for all bean classes.
		 * @param properties Comma-delimited list of property names.
		 * @return This object.
		 */
		public Builder beanPropertiesReadOnly(String beanClassName, String properties) {
			reqnn("beanClassName", beanClassName);
			reqnn("properties", properties);
			return annotations(BeanTypeApplyAnnotation.create(beanClassName).value(BeanTypeAnnotation.create().ro(properties).build()).build());
		}

		/**
		 * Write-only bean properties.
		 *
		 * <p>
		 * Specifies one or more properties on a bean that are write-only despite having valid setters.
		 * Parsers will parse such properties as usual, but serializers will silently ignore them.
		 * Note that this is different from the {@link #beanProperties(Class,String) beanProperties}/{@link #beanPropertiesExcludes(Class,String) beanPropertiesExcludes} settings which include or exclude properties
		 * for both serializers and parsers.
		 *
		 * <h4 class='section'>Example:</h4>
		 * <p class='bjava'>
		 * 	<jc>// A bean with 3 properties.</jc>
		 * 	<jk>public class</jk> MyBean {
		 * 		<jk>public</jk> String <jf>foo</jf>, <jf>bar</jf>, <jf>baz</jf>;
		 * 	}
		 *
		 * 	<jc>// Create a serializer with write-only property settings.</jc>
		 * 	WriterSerializer <jv>serializer</jv> = JsonSerializer
		 * 		.<jsm>create</jsm>()
		 * 		.beanPropertiesWriteOnly(MyBean.<jk>class</jk>, <js>"bar,baz"</js>)
		 * 		.build();
		 *
		 * 	<jc>// Only foo will be serialized.</jc>
		 * 	String <jv>json</jv> = <jv>serializer</jv>.write(<jk>new</jk> MyBean());
		 *
		 * 	<jc>// Create a parser with write-only property settings.</jc>
		 * 	ReaderParser <jv>parser</jv> = JsonParser
		 * 		.<jsm>create</jsm>()
		 * 		.beanPropertiesWriteOnly(MyBean.<jk>class</jk>, <js>"bar,baz"</js>)
		 * 		.build();
		 *
		 * 	<jc>// Parser parses all 3 properties.</jc>
		 * 	MyBean <jv>myBean</jv> = <jv>parser</jv>.read(<js>"{foo:'foo',bar:'bar',baz:'baz'}"</js>, MyBean.<jk>class</jk>);
		 * </p>
		 *
		 * <p>
		 * This method is functionally equivalent to the following code:
		 * <p class='bjava'>
		 * 	<jv>builder</jv>.annotations(MarshalledAnnotation.<jsm>create</jsm>(<jv>beanClass</jv>).writeOnlyProperties(<jv>properties</jv>).build());
		 * </p>
		 *
		 * <h4 class='section'>See Also:</h4><ul>
		 * 	<li class='jma'>{@link BeanType#writeOnlyProperties()} / {@link BeanType#wo()}
		 * </ul>
		 *
		 * @param beanClass The bean class.
		 * 	<br>Cannot be <jk>null</jk>.
		 * @param properties Comma-delimited list of property names.
		 * 	<br>Cannot be <jk>null</jk>.
		 * @return This object.
		 */
		public Builder beanPropertiesWriteOnly(Class<?> beanClass, String properties) {
			reqnn("beanClass", beanClass);
			reqnn("properties", properties);
			return annotations(BeanTypeApplyAnnotation.create(beanClass).value(BeanTypeAnnotation.create().wo(properties).build()).build());
		}

		/**
		 * Write-only bean properties.
		 *
		 * <p>
		 * Specifies one or more properties on a bean that are write-only despite having valid setters.
		 * Parsers will parse such properties as usual, but serializers will silently ignore them.
		 * Note that this is different from the {@link #beanProperties(Class,String) beanProperties}/{@link #beanPropertiesExcludes(Class,String) beanPropertiesExcludes} settings which include or exclude properties
		 * for both serializers and parsers.
		 *
		 * <h4 class='section'>Example:</h4>
		 * <p class='bjava'>
		 * 	<jc>// A bean with 3 properties.</jc>
		 * 	<jk>public class</jk> MyBean {
		 * 		<jk>public</jk> String <jf>foo</jf>, <jf>bar</jf>, <jf>baz</jf>;
		 * 	}
		 *
		 * 	<jc>// Create a serializer with write-only property settings.</jc>
		 * 	WriterSerializer <jv>serializer</jv> = JsonSerializer
		 * 		.<jsm>create</jsm>()
		 * 		.beanPropertiesWriteOnly(AMap.<jsm>of</jsm>(<js>"MyBean"</js>, <js>"bar,baz"</js>))
		 * 		.build();
		 *
		 * 	<jc>// Only foo will be serialized.</jc>
		 * 	String <jv>json</jv> = <jv>serializer</jv>.write(<jk>new</jk> MyBean());
		 *
		 * 	<jc>// Create a parser with write-only property settings.</jc>
		 * 	ReaderParser <jv>parser</jv> = JsonParser
		 * 		.<jsm>create</jsm>()
		 * 		.beanPropertiesWriteOnly(AMap.<jsm>of</jsm>(<js>"MyBean"</js>, <js>"bar,baz"</js>))
		 * 		.build();
		 *
		 * 	<jc>// Parser parses all 3 properties.</jc>
		 * 	MyBean <jv>myBean</jv> = <jv>parser</jv>.read(<js>"{foo:'foo',bar:'bar',baz:'baz'}"</js>, MyBean.<jk>class</jk>);
		 * </p>
		 *
		 * <p>
		 * This method is functionally equivalent to the following code for each entry:
		 * <p class='bjava'>
		 * 	<jv>builder</jv>.annotations(MarshalledAnnotation.<jsm>create</jsm>(<jv>key</jv>).writeOnlyProperties(<jv>value</jv>.toString()).build());
		 * </p>
		 *
		 * <h4 class='section'>See Also:</h4><ul>
		 * 	<li class='jma'>{@link BeanType#writeOnlyProperties()} / {@link BeanType#wo()}
		 * </ul>
		 *
		 * @param values
		 * 	The values to add to this builder.
		 * 	<br>Keys are bean class names which can be a simple name, fully-qualified name, or <js>"*"</js> for all beans.
		 * 	<br>Values are comma-delimited lists of property names.  Non-String objects are first converted to Strings.
		 * 	<br>Cannot be <jk>null</jk>.
		 * @return This object.
		 */
		public Builder beanPropertiesWriteOnly(Map<String,Object> values) {
			reqnn("values", values);
			values.forEach((k, v) -> annotations(BeanTypeApplyAnnotation.create(k).value(BeanTypeAnnotation.create().wo(s(v)).build()).build()));
			return this;
		}

		/**
		 * Write-only bean properties.
		 *
		 * <p>
		 * Specifies one or more properties on a bean that are write-only despite having valid setters.
		 * Parsers will parse such properties as usual, but serializers will silently ignore them.
		 * Note that this is different from the {@link #beanProperties(Class,String) beanProperties}/{@link #beanPropertiesExcludes(Class,String) beanPropertiesExcludes} settings which include or exclude properties
		 * for both serializers and parsers.
		 *
		 * <h4 class='section'>Example:</h4>
		 * <p class='bjava'>
		 * 	<jc>// A bean with 3 properties.</jc>
		 * 	<jk>public class</jk> MyBean {
		 * 		<jk>public</jk> String <jf>foo</jf>, <jf>bar</jf>, <jf>baz</jf>;
		 * 	}
		 *
		 * 	<jc>// Create a serializer with write-only property settings.</jc>
		 * 	WriterSerializer <jv>serializer</jv> = JsonSerializer
		 * 		.<jsm>create</jsm>()
		 * 		.beanPropertiesWriteOnly(<js>"MyBean"</js>, <js>"bar,baz"</js>)
		 * 		.build();
		 *
		 * 	<jc>// Only foo will be serialized.</jc>
		 * 	String <jv>json</jv> = <jv>serializer</jv>.write(<jk>new</jk> MyBean());
		 *
		 * 	<jc>// Create a parser with write-only property settings.</jc>
		 * 	ReaderParser <jv>parser</jv> = JsonParser
		 * 		.<jsm>create</jsm>()
		 * 		.beanPropertiesWriteOnly(<js>"MyBean"</js>, <js>"bar,baz"</js>)
		 * 		.build();
		 *
		 * 	<jc>// Parser parses all 3 properties.</jc>
		 * 	MyBean <jv>myBean</jv> = <jv>parser</jv>.read(<js>"{foo:'foo',bar:'bar',baz:'baz'}"</js>, MyBean.<jk>class</jk>);
		 * </p>
		 *
		 * <p>
		 * This method is functionally equivalent to the following code:
		 * <p class='bjava'>
		 * 	<jv>builder</jv>.annotations(MarshalledAnnotation.<jsm>create</jsm>(<jv>beanClassName</jv>).writeOnlyProperties(<jv>properties</jv>).build());
		 * </p>
		 *
		 * <h4 class='section'>See Also:</h4><ul>
		 * 	<li class='jma'>{@link BeanType#writeOnlyProperties()} / {@link BeanType#wo()}
		 * </ul>
		 *
		 * @param beanClassName
		 * 	The bean class name.
		 * 	<br>Can be a simple name, fully-qualified name, or <js>"*"</js> for all bean classes.
		 * @param properties Comma-delimited list of property names.
		 * @return This object.
		 */
		public Builder beanPropertiesWriteOnly(String beanClassName, String properties) {
			reqnn("beanClassName", beanClassName);
			reqnn("properties", properties);
			return annotations(BeanTypeApplyAnnotation.create(beanClassName).value(BeanTypeAnnotation.create().wo(properties).build()).build());
		}

		/**
		 * Beans require no-arg constructors.
		 *
		 * <p>
		 * When enabled, a Java class must implement a default no-arg constructor to be considered a bean.
		 * Otherwise, the bean will be serialized as a string using the {@link Object#toString()} method.
		 *
		 * <h4 class='section'>Example:</h4>
		 * <p class='bjava'>
		 * 	<jc>// A bean without a no-arg constructor.</jc>
		 * 	<jk>public class</jk> MyBean {
		 *
		 * 		<jc>// A property method.</jc>
		 * 		<jk>public</jk> String <jf>foo</jf> = <js>"bar"</js>;
		 *
		 * 		<jc>// A no-arg constructor</jc>
		 * 		<jk>public</jk> MyBean(String <jv>foo</jv>) {
		 * 			<jk>this</jk>.<jf>foo</jf> = <jv>foo</jv>;
		 * 		}
		 *
		 * 		<ja>@Override</ja>
		 * 		<jk>public</jk> String toString() {
		 * 			<jk>return</jk> <js>"bar"</js>;
		 * 		}
		 * 	}
		 *
		 * 	<jc>// Create a serializer that ignores beans without default constructors.</jc>
		 * 	WriterSerializer <jv>serializer</jv> = JsonSerializer
		 * 		.<jsm>create</jsm>()
		 * 		.beansRequireDefaultConstructor()
		 * 		.build();
		 *
		 * 	<jc>// Produces:  "bar"</jc>
		 * 	String <jv>json</jv> = <jv>serializer</jv>.write(<jk>new</jk> MyBean());
		 * </p>
		 *
		 * <h4 class='section'>Notes:</h4><ul>
		 * 	<li class='note'>The {@link Bean @Marshalled} annotation can be used on a bean class to override this setting.
		 * 	<li class='note'>The {@link BeanIgnore @BeanIgnore} annotation can also be used on a class to ignore it as a bean.
		 * </ul>
		 *
		 * <h4 class='section'>See Also:</h4><ul>
		 * 	<li class='ja'>{@link BeanConfig#beansRequireDefaultConstructor()}
		 * </ul>
		 *
		 * @return This object.
		 */
		public Builder beansRequireDefaultConstructor() {
			return beansRequireDefaultConstructor(true);
		}

		/**
		 * Same as {@link #beansRequireDefaultConstructor()} but allows you to explicitly specify the value.
		 *
		 * @param value The value for this setting.
		 * @return This object.
		 */
		public Builder beansRequireDefaultConstructor(boolean value) {
			beansRequireDefaultConstructor = value;
			return this;
		}

		/**
		 * Beans require Serializable interface.
		 *
		 * <p>
		 * When enabled, a Java class must implement the {@link Serializable} interface to be considered a bean.
		 * Otherwise, the bean will be serialized as a string using the {@link Object#toString()} method.
		 *
		 * <h4 class='section'>Example:</h4>
		 * <p class='bjava'>
		 * 	<jc>// A bean without a Serializable interface.</jc>
		 * 	<jk>public class</jk> MyBean {
		 *
		 * 		<jc>// A property method.</jc>
		 * 		<jk>public</jk> String <jf>foo</jf> = <js>"bar"</js>;
		 *
		 * 		<ja>@Override</ja>
		 * 		<jk>public</jk> String toString() {
		 * 			<jk>return</jk> <js>"bar"</js>;
		 * 		}
		 * 	}
		 *
		 * 	<jc>// Create a serializer that ignores beans not implementing Serializable.</jc>
		 * 	WriterSerializer <jv>serializer</jv> = JsonSerializer
		 * 		.<jsm>create</jsm>()
		 * 		.beansRequireSerializable()
		 * 		.build();
		 *
		 * 	<jc>// Produces:  "bar"</jc>
		 * 	String <jv>json</jv> = <jv>serializer</jv>.write(<jk>new</jk> MyBean());
		 * </p>
		 *
		 * <h4 class='section'>Notes:</h4><ul>
		 * 	<li class='note'>The {@link Bean @Marshalled} annotation can be used on a bean class to override this setting.
		 * 	<li class='note'>The {@link BeanIgnore @BeanIgnore} annotation can also be used on a class to ignore it as a bean.
		 * </ul>
		 *
		 * <h4 class='section'>See Also:</h4><ul>
		 * 	<li class='ja'>{@link BeanConfig#beansRequireSerializable()}
		 * </ul>
		 *
		 * @return This object.
		 */
		public Builder beansRequireSerializable() {
			return beansRequireSerializable(true);
		}

		/**
		 * Same as {@link #beansRequireSerializable()} but allows you to explicitly specify the value.
		 *
		 * @param value The value for this setting.
		 * @return This object.
		 */
		public Builder beansRequireSerializable(boolean value) {
			beansRequireSerializable = value;
			return this;
		}

		/**
		 * Beans require setters for getters.
		 *
		 * <p>
		 * When enabled, ignore read-only properties (properties with getters but not setters).
		 *
		 * <h4 class='section'>Example:</h4>
		 * <p class='bjava'>
		 * 	<jc>// A bean without a Serializable interface.</jc>
		 * 	<jk>public class</jk> MyBean {
		 *
		 * 		<jc>// A read/write property.</jc>
		 * 		<jk>public</jk> String getFoo() { <jk>return</jk> <js>"foo"</js>; }
		 * 		<jk>public void</jk> setFoo(String <jv>foo</jv>) { ... }
		 *
		 * 		<jc>// A read-only property.</jc>
		 * 		<jk>public</jk> String getBar() { <jk>return</jk> <js>"bar"</js>; }
		 * 	}
		 *
		 * 	<jc>// Create a serializer that ignores bean properties without setters.</jc>
		 * 	WriterSerializer <jv>serializer</jv> = JsonSerializer
		 * 		.<jsm>create</jsm>()
		 * 		.beansRequireSettersForGetters()
		 * 		.build();
		 *
		 * 	<jc>// Produces:  {"foo":"foo"}</jc>
		 * 	String <jv>json</jv> = <jv>serializer</jv>.write(<jk>new</jk> MyBean());
		 * </p>
		 *
		 * <h4 class='section'>Notes:</h4><ul>
		 * 	<li class='note'>The {@link BeanProp @BeanProp} annotation can be used on the getter to override this setting.
		 * 	<li class='note'>The {@link BeanIgnore @BeanIgnore} annotation can also be used on getters to ignore them as bean properties.
		 * </ul>
		 *
		 * @return This object.
		 */
		public Builder beansRequireSettersForGetters() {
			return beansRequireSettersForGetters(true);
		}

		/**
		 * Same as {@link #beansRequireSettersForGetters()} but allows you to explicitly specify the value.
		 *
		 * @param value The value for this setting.
		 * @return This object.
		 */
		public Builder beansRequireSettersForGetters(boolean value) {
			beansRequireSettersForGetters = value;
			return this;
		}

		/**
		 * Sets the bean store used for factory-based instantiation.
		 *
		 * <p>
		 * The bean store is used to resolve {@link BeanFactory} instances registered via
		 * <ja>@BeanType</ja><c>(factory=X.class)</c> and <ja>@BeanProp</ja><c>(factory=X.class)</c> annotations.
		 * When a factory class is encountered, the framework first looks it up in the bean store
		 * before attempting direct instantiation.
		 *
		 * <p>
		 * Typically set to a {@code SpringBeanStore} wrapping the application's
		 * {@code ApplicationContext} so that Spring-managed factories are resolved automatically.
		 *
		 * <h4 class='section'>Example:</h4>
		 * <p class='bjava'>
		 * 	<jk>public class</jk> MyRestServlet <jk>extends</jk> BasicRestServlet {
		 * 		<ja>@Autowired</ja> ApplicationContext <jv>ctx</jv>;
		 *
		 * 		<ja>@Override</ja>
		 * 		<jk>protected</jk> MarshallingContext createBeanContext(MarshallingContext.Builder&lt;?&gt; <jv>builder</jv>) {
		 * 			<jk>return</jk> <jv>builder</jv>.beanStore(<jk>new</jk> SpringBeanStore(<jv>ctx</jv>)).build();
		 * 		}
		 * 	}
		 * </p>
		 *
		 * @param value The bean store, or <jk>null</jk> to use direct instantiation only.
		 * @return This object.
		 */
		public Builder beanStore(BeanStore value) {
			beanStore = value;
			return this;
		}

		@Override /* Overridden from Context.Builder<?> */
		public MarshallingContext build() {
			return cache(CACHE).build(MarshallingContext.class);
		}

		@Override /* Overridden from Context.Builder<?> */
		public Builder copy() {
			return new Builder(this);
		}

		/**
		 * Null-safe copy: returns a deep copy of the specified value, or <jk>null</jk> if the value is <jk>null</jk>.
		 *
	 * @param value The value to copy.  Can be <jk>null</jk> (returns <jk>null</jk>).
	 * @return A copy of the value, or <jk>null</jk> if the value was <jk>null</jk>.
		 */
		public static Builder copyOrNull(Builder value) {
			return value == null ? null : value.copy();
		}

		/**
		 * Bean dictionary.
		 *
		 * <p>
		 * This is identical to {@link #beanDictionary(Class...)}, but specifies a dictionary within the context of
		 * a single class as opposed to globally.
		 *
		 * <h4 class='section'>Example:</h4>
		 * <p class='bjava'>
		 * 	<jc>// POJOs with @Marshalled(name) annotations.</jc>
		 * 	<ja>@Marshalled</ja>(typeName=<js>"foo"</js>)
		 * 	<jk>public class</jk> Foo {...}
		 * 	<ja>@Marshalled</ja>(typeName=<js>"bar"</js>)
		 * 	<jk>public class</jk> Bar {...}
		 *
		 * 	<jc>// A bean with a field with an indeterminate type.</jc>
		 * 	<jk>public class</jk> MyBean {
		 * 		<jk>public</jk> Object <jf>mySimpleField</jf>;
		 * 	}
		 *
		 * 	<jc>// Create a parser and tell it which classes to try to resolve.</jc>
		 * 	ReaderParser <jv>parser</jv> = JsonParser
		 * 		.<jsm>create</jsm>()
		 * 		.dictionaryOn(MyBean.<jk>class</jk>, Foo.<jk>class</jk>, Bar.<jk>class</jk>)
		 * 		.build();
		 *
		 * 	<jc>// Parse bean.</jc>
		 * 	MyBean <jv>myBean</jv> = <jv>parser</jv>.read(<js>"{mySimpleField:{_type:'foo',...}}"</js>, MyBean.<jk>class</jk>);
		 * </p>
		 *
		 * <p>
		 * This is functionally equivalent to the {@link Marshalled#dictionary()} annotation.
		 *
		 * <h4 class='section'>See Also:</h4><ul>
		 * 	<li class='jma'>{@link Marshalled#dictionary()}
		 * 	<li class='jm'>{@link #beanDictionary(Class...)}
		 * </ul>
		 *
		 * @param on The class that the dictionary values apply to.
		 * @param values
		 * 	The new values for this setting.
		 * @return This object.
		 */
		public Builder dictionaryOn(Class<?> on, Class<?>...values) {
			reqnn("on", on);
			reqnns("values", values);
			return annotations(MarshalledApplyAnnotation.create(on).value(MarshalledAnnotation.create().dictionary(values).build()).build());
		}

		/**
		 * Beans don't require at least one property.
		 *
		 * <p>
		 * When enabled, then a Java class doesn't need to contain at least 1 property to be considered a bean.
		 * Otherwise, the bean will be serialized as a string using the {@link Object#toString()} method.
		 *
		 * <p>
		 * The {@link Bean @Marshalled} annotation can be used on a class to override this setting when <jk>true</jk>.
		 *
		 * <h4 class='section'>Example:</h4>
		 * <p class='bjava'>
		 * 	<jc>// A bean with no properties.</jc>
		 * 	<jk>public class</jk> MyBean {
		 * 	}
		 *
		 * 	<jc>// Create a serializer that serializes beans even if they have zero properties.</jc>
		 * 	WriterSerializer <jv>serializer</jv> = JsonSerializer
		 * 		.<jsm>create</jsm>()
		 * 		.disableBeansRequireSomeProperties()
		 * 		.build();
		 *
		 * 	<jc>// Produces:  {}</jc>
		 * 	String <jv>json</jv> = <jv>serializer</jv>.write(<jk>new</jk> MyBean());
		 * </p>
		 *
		 * <h4 class='section'>Notes:</h4><ul>
		 * 	<li class='note'>The {@link Bean @Marshalled} annotation can be used on the class to force it to be recognized as a bean class
		 * 		even if it has no properties.
		 * </ul>
		 *
		 * <h4 class='section'>See Also:</h4><ul>
		 * 	<li class='ja'>{@link BeanConfig#disableBeansRequireSomeProperties()}
		 * </ul>
		 *
		 * @return This object.
		 */
		public Builder disableBeansRequireSomeProperties() {
			return disableBeansRequireSomeProperties(true);
		}

		/**
		 * Same as {@link #disableBeansRequireSomeProperties()} but allows you to explicitly specify the value.
		 *
		 * @param value The value for this setting.
		 * @return This object.
		 */
		public Builder disableBeansRequireSomeProperties(boolean value) {
			disableBeansRequireSomeProperties = value;
			return this;
		}

		/**
		 * Don't silently ignore missing setters.
		 *
		 * <p>
		 * When enabled, trying to set a value on a bean property without a setter will throw a {@link BeanRuntimeException}.
		 * Otherwise, it will be silently ignored.
		 *
		 * <h4 class='section'>Example:</h4>
		 * <p class='bjava'>
		 * 	<jc>// A bean with a property with a getter but not a setter.</jc>
		 * 	<jk>public class</jk> MyBean {
		 * 		<jk>public void</jk> getFoo() {
		 * 			<jk>return</jk> <js>"foo"</js>;
		 * 		}
		 * 	}
		 *
		 * 	<jc>// Create a parser that throws an exception if a setter is not found but a getter is.</jc>
		 * 	ReaderParser <jv>parser</jv> = JsonParser
		 * 		.<jsm>create</jsm>()
		 * 		.disableIgnoreMissingSetters()
		 * 		.build();
		 *
		 * 	<jc>// Throws a ParseException.</jc>
		 * 	MyBean <jv>myBean</jv> = <jv>parser</jv>.read(<js>"{foo:'bar'}"</js>, MyBean.<jk>class</jk>);
		 * </p>
		 *
		 * <h4 class='section'>Notes:</h4><ul>
		 * 	<li class='note'>The {@link BeanIgnore @BeanIgnore} annotation can also be used on getters and fields to ignore them.
		 * </ul>
		 *
		 * <h4 class='section'>See Also:</h4><ul>
		 * 	<li class='ja'>{@link BeanConfig#disableIgnoreMissingSetters()}
		 * </ul>
		 *
		 * @return This object.
		 */
		public Builder disableIgnoreMissingSetters() {
			return disableIgnoreMissingSetters(true);
		}

		/**
		 * Same as {@link #disableIgnoreMissingSetters()} but allows you to explicitly specify the value.
		 *
		 * @param value The value for this setting.
		 * @return This object.
		 */
		public Builder disableIgnoreMissingSetters(boolean value) {
			disableIgnoreMissingSetters = value;
			return this;
		}

		/**
		 * Don't ignore transient fields.
		 *
		 * <p>
		 * When enabled, methods and fields marked as <jk>transient</jk> will not be ignored as bean properties.
		 *
		 * <h4 class='section'>Example:</h4>
		 * <p class='bjava'>
		 * 	<jc>// A bean with a transient field.</jc>
		 * 	<jk>public class</jk> MyBean {
		 * 		<jk>public transient</jk> String <jf>foo</jf> = <js>"foo"</js>;
		 * 	}
		 *
		 * 	<jc>// Create a serializer that doesn't ignore transient fields.</jc>
		 * 	WriterSerializer <jv>serializer</jv> = JsonSerializer
		 * 		.<jsm>create</jsm>()
		 * 		.disableIgnoreTransientFields()
		 * 		.build();
		 *
		 * 	<jc>// Produces:  {"foo":"foo"}</jc>
		 * 	String <jv>json</jv> = <jv>serializer</jv>.write(<jk>new</jk> MyBean());
		 * </p>
		 *
		 * <h4 class='section'>Notes:</h4><ul>
		 * 	<li class='note'>The {@link BeanProp @BeanProp} annotation can also be used on transient fields to keep them from being ignored.
		 * </ul>
		 *
		 * <h4 class='section'>See Also:</h4><ul>
		 * 	<li class='ja'>{@link BeanConfig#disableIgnoreTransientFields()}
		 * </ul>
		 *
		 * @return This object.
		 */
		public Builder disableIgnoreTransientFields() {
			return disableIgnoreTransientFields(true);
		}

		/**
		 * Same as {@link #disableIgnoreTransientFields()} but allows you to explicitly specify the value.
		 *
		 * @param value The value for this setting.
		 * @return This object.
		 */
		public Builder disableIgnoreTransientFields(boolean value) {
			disableIgnoreTransientFields = value;
			return this;
		}

		/**
		 * Don't ignore unknown properties with null values.
		 *
		 * <p>
		 * When enabled, trying to set a <jk>null</jk> value on a non-existent bean property will throw a {@link BeanRuntimeException}.
		 * Otherwise it will be silently ignored.
		 *
		 * <h4 class='section'>Example:</h4>
		 * <p class='bjava'>
		 * 	<jc>// A bean with a single property.</jc>
		 * 	<jk>public class</jk> MyBean {
		 * 		<jk>public</jk> String <jf>foo</jf>;
		 * 	}
		 *
		 * 	<jc>// Create a parser that throws an exception on an unknown property even if the value being set is null.</jc>
		 * 	ReaderParser <jv>parser</jv> = JsonParser
		 * 		.<jsm>create</jsm>()
		 * 		.disableIgnoreUnknownNullBeanProperties()
		 * 		.build();
		 *
		 * 	<jc>// Throws a BeanRuntimeException wrapped in a ParseException on the unknown 'bar' property.</jc>
		 * 	MyBean <jv>myBean</jv> = <jv>parser</jv>.read(<js>"{foo:'foo',bar:null}"</js>, MyBean.<jk>class</jk>);
		 * </p>
		 *
		 * <h4 class='section'>See Also:</h4><ul>
		 * 	<li class='ja'>{@link BeanConfig#disableIgnoreUnknownNullBeanProperties()}
		 * </ul>
		 *
		 * @return This object.
		 */
		public Builder disableIgnoreUnknownNullBeanProperties() {
			return disableIgnoreUnknownNullBeanProperties(true);
		}

		/**
		 * Same as {@link #disableIgnoreUnknownNullBeanProperties()} but allows you to explicitly specify the value.
		 *
		 * @param value The value for this setting.
		 * @return This object.
		 */
		public Builder disableIgnoreUnknownNullBeanProperties(boolean value) {
			disableIgnoreUnknownNullBeanProperties = value;
			return this;
		}

		/**
		 * Don't use interface proxies.
		 *
		 * <p>
		 * When enabled, interfaces will be instantiated as proxy classes through the use of an
		 * {@link InvocationHandler} if there is no other way of instantiating them.
		 * Otherwise, throws a {@link BeanRuntimeException}.
		 *
		 * <h4 class='section'>See Also:</h4><ul>
		 * 	<li class='ja'>{@link BeanConfig#disableInterfaceProxies()}
		 * </ul>
		 *
		 * @return This object.
		 */
		public Builder disableInterfaceProxies() {
			return disableInterfaceProxies(true);
		}

		/**
		 * Same as {@link #disableInterfaceProxies()} but allows you to explicitly specify the value.
		 *
		 * @param value The value for this setting.
		 * @return This object.
		 */
		public Builder disableInterfaceProxies(boolean value) {
			disableInterfaceProxies = value;
			return this;
		}

		/**
		 * POJO example.
		 *
		 * <p>
		 * Specifies an example in JSON of the specified class.
		 *
		 * <p>
		 * Examples are used in cases such as POJO examples in Swagger documents.
		 *
		 * <p>
		 * Setting applies to specified class and all subclasses.
		 *
		 * <h4 class='section'>Example:</h4>
		 * <p class='bjava'>
		 * 	<jc>// Create a serializer that excludes the 'foo' and 'bar' properties on the MyBean class.</jc>
		 * 	WriterSerializer <jv>serializer</jv> = JsonSerializer
		 * 		.<jsm>create</jsm>()
		 * 		.example(MyBean.<jk>class</jk>, <js>"{foo:'bar'}"</js>)
		 * 		.build();
		 * </p>
		 *
		 * <p>
		 * This is a shorthand method for the following code:
		 * <p class='bjava'>
		 * 	<jv>builder</jv>.annotations(MarshalledAnnotation.<jsm>create</jsm>(<jv>pojoClass</jv>).example(<jv>json</jv>).build())
		 * </p>
		 *
		 * <p>
		 * POJO examples can also be defined on classes via the following:
		 * <ul class='spaced-list'>
		 * 	<li>A static field annotated with {@link Example @Example}.
		 * 	<li>A static method annotated with {@link Example @Example} with zero arguments or one {@link MarshallingSession} argument.
		 * 	<li>A static method with name <c>example</c> with no arguments or one {@link MarshallingSession} argument.
		 * </ul>
		 *
		 * <h4 class='section'>See Also:</h4><ul>
		 * 	<li class='ja'>{@link Marshalled#example()}
		 * </ul>
		 *
		 * @param <T> The POJO class type.
		 * @param pojoClass The POJO class.
		 * 	<br>Cannot be <jk>null</jk>.
		 * @param json The JSON 5 representation of the example.
		 * 	<br>Can be <jk>null</jk> or empty (treated as no example).
		 * @return This object.
		 */
		public <T> Builder example(Class<T> pojoClass, String json) {
			return annotations(MarshalledApplyAnnotation.create(reqnn("pojoClass", pojoClass)).value(MarshalledAnnotation.create().example(json).build()).build());
		}

		/**
		 * POJO example.
		 *
		 * <p>
		 * Specifies an example of the specified class.
		 *
		 * <p>
		 * Examples are used in cases such as POJO examples in Swagger documents.
		 *
		 * <h4 class='section'>Example:</h4>
		 * <p class='bjava'>
		 * 	<jc>// Create a serializer that excludes the 'foo' and 'bar' properties on the MyBean class.</jc>
		 * 	WriterSerializer <jv>serializer</jv> = JsonSerializer
		 * 		.<jsm>create</jsm>()
		 * 		.example(MyBean.<jk>class</jk>, <jk>new</jk> MyBean().setFoo(<js>"foo"</js>).setBar(123))
		 * 		.build();
		 * </p>
		 *
		 * <p>
		 * This is a shorthand method for the following code:
		 * <p class='bjava'>
		 * 		<jv>builder</jv>.annotations(MarshalledAnnotation.<jsm>create</jsm>(<jv>pojoClass</jv>).example(Json5.<jsf>DEFAULT</jsf>.toString(<jv>object</jv>)).build())
		 * </p>
		 *
		 * <h4 class='section'>Notes:</h4><ul>
		 * 	<li class='note'>Using this method assumes the serialized form of the object is the same as that produced
		 * 		by the default serializer.  This may not be true based on settings or swaps on the constructed serializer.
		 * </ul>
		 *
		 * <p>
		 * POJO examples can also be defined on classes via the following:
		 * <ul class='spaced-list'>
		 * 	<li>The {@link Marshalled#example()} annotation on the class itself.
		 * 	<li>A static field annotated with {@link Example @Example}.
		 * 	<li>A static method annotated with {@link Example @Example} with zero arguments or one {@link MarshallingSession} argument.
		 * 	<li>A static method with name <c>example</c> with no arguments or one {@link MarshallingSession} argument.
		 * </ul>
		 *
		 * @param <T> The POJO class.
		 * @param pojoClass The POJO class.
		 * 	<br>Cannot be <jk>null</jk>.
		 * @param o
		 * 	An instance of the POJO class used for examples.
		 * 	<br>Can be <jk>null</jk> (will be serialized as <js>"null"</js>).
		 * @return This object.
		 */
		public <T> Builder example(Class<T> pojoClass, T o) {
			return annotations(MarshalledApplyAnnotation.create(reqnn("pojoClass", pojoClass)).value(MarshalledAnnotation.create().example(Json5.of(o)).build()).build());
		}

		/**
		 * Find fluent setters.
		 *
		 * <p>
		 * When enabled, fluent setters are detected on beans during parsing.
		 *
		 * <p>
		 * Fluent setters must have the following attributes:
		 * <ul>
		 * 	<li>Public.
		 * 	<li>Not static.
		 * 	<li>Take in one parameter.
		 * 	<li>Return the bean itself.
		 * </ul>
		 *
		 * <h4 class='section'>Example:</h4>
		 * <p class='bjava'>
		 * 	<jc>// A bean with a fluent setter.</jc>
		 * 	<jk>public class</jk> MyBean {
		 * 		<jk>public</jk> MyBean foo(String <jv>value</jv>) {...}
		 * 	}
		 *
		 * 	<jc>// Create a parser that finds fluent setters.</jc>
		 * 	ReaderParser <jv>parser</jv> = JsonParser
		 * 		.<jsm>create</jsm>()
		 * 		.findFluentSetters()
		 * 		.build();
		 *
		 * 	<jc>// Parse into bean using fluent setter.</jc>
		 * 	MyBean <jv>myBean</jv> = <jv>parser</jv>.read(<js>"{foo:'bar'}"</js>);
		 * </p>
		 *
		 * <h4 class='section'>Notes:</h4><ul>
		 * 	<li class='note'>The {@link BeanProp @BeanProp} annotation can also be used on methods to individually identify them as fluent setters.
		 * 	<li class='note'>The {@link BeanType#findFluentSetters() @BeanType.findFluentSetters()} annotation can also be used on classes to specify to look for fluent setters.
		 * </ul>
		 *
		 * <h4 class='section'>See Also:</h4><ul>
		 * 	<li class='ja'>{@link BeanType#findFluentSetters()}
		 * 	<li class='ja'>{@link BeanConfig#findFluentSetters()}
		 * </ul>
		 *
		 * @return This object.
		 */
		public Builder findFluentSetters() {
			return findFluentSetters(true);
		}

		/**
		 * Same as {@link #findFluentSetters()} but allows you to explicitly specify the value.
		 *
		 * @param value The value for this setting.
		 * @return This object.
		 */
		public Builder findFluentSetters(boolean value) {
			findFluentSetters = value;
			return this;
		}

		/**
		 * Find fluent setters.
		 *
		 * <p>
		 * Identical to {@link #findFluentSetters()} but enables it on a specific class only.
		 *
		 * <h4 class='section'>Example:</h4>
		 * <p class='bjava'>
		 * 	<jc>// A bean with a fluent setter.</jc>
		 * 	<jk>public class</jk> MyBean {
		 * 		<jk>public</jk> MyBean foo(String <jv>value</jv>) {...}
		 * 	}
		 *
		 * 	<jc>// Create a parser that finds fluent setters.</jc>
		 * 	ReaderParser <jv>parser</jv> = JsonParser
		 * 		.<jsm>create</jsm>()
		 * 		.findFluentSetters(MyBean.<jk>class</jk>)
		 * 		.build();
		 *
		 * 	<jc>// Parse into bean using fluent setter.</jc>
		 * 	MyBean <jv>myBean</jv> = <jv>parser</jv>.read(<js>"{foo:'bar'}"</js>);
		 * </p>
		 *
		 * <h4 class='section'>Notes:</h4><ul>
		 * 	<li class='note'>This method is functionally equivalent to using the {@link BeanType#findFluentSetters()} annotation.
		 * </ul>
		 *
		 * <h4 class='section'>See Also:</h4><ul>
		 * 	<li class='ja'>{@link BeanType#findFluentSetters()}
		 * 	<li class='jm'>{@link #findFluentSetters()}
		 * </ul>
		 *
		 * @param on The class that this applies to.
		 * 	<br>Cannot be <jk>null</jk>.
		 * @return This object.
		 */
		public Builder findFluentSetters(Class<?> on) {
			reqnn("on", on);
			return annotations(BeanTypeApplyAnnotation.create(on).value(BeanTypeAnnotation.create().findFluentSetters(true).build()).build());
		}

		@Override /* Overridden from Context.Builder<?> */
		public HashKey hashKey() {
			// @formatter:off
			return HashKey.of(
				super.hashKey(),
				beanClassVisibility,
				beanConstructorVisibility,
				beanMethodVisibility,
				beanFieldVisibility,
				beanDictionary,
				swaps,
				notBeanClasses,
				notBeanPackages,
			integer(
				disableBeansRequireSomeProperties,
				beanMapPutReturnsOldValue,
				beansRequireDefaultConstructor,
				beansRequireSerializable,
				beansRequireSettersForGetters,
				disableIgnoreTransientFields,
				disableIgnoreUnknownNullBeanProperties,
				disableIgnoreMissingSetters,
				disableInterfaceProxies,
				findFluentSetters,
				ignoreInvocationExceptionsOnGetters,
				ignoreInvocationExceptionsOnSetters,
				ignoreUnknownBeanProperties,
				ignoreUnknownEnumValues,
				recordComponentOrder,
				unsortedProperties,
				useJavaBeanIntrospector,
				validateSchema,
				disableDefaultViewInclusion
			),
			activeView,
				typePropertyName,
				mediaType,
				timeZone,
				durationFormat,
				periodFormat,
				calendarFormat,
				dateFormat,
				temporalFormat,
				timeZoneFormat,
				localeFormat,
				binaryFormat,
				enumFormat,
				uuidFormat,
				bitSetFormat,
				bigNumberFormat,
				booleanFormat,
				floatFormat,
				currencyFormat,
				classFormat,
				locale,
				propertyNamer,
				System.identityHashCode(beanStore),
				System.identityHashCode(classLoader),
				System.identityHashCode(classNameGuard)
			);
			// @formatter:on
		}

		/**
		 * Sets the default active view name for all sessions created from this context.
		 *
		 * <p>
		 * When set, only bean properties whose declared {@link MarshalledProp#view()} set contains this view name
		 * will be included during serialization.  On the parse side, properties outside the active view are routed
		 * through the existing unknown/ignored-property mechanism governed by
		 * {@link #ignoreUnknownBeanProperties()}.
		 *
		 * <p>
		 * Untagged properties (those whose declared view set is empty) follow the default-view-inclusion policy:
		 * included under every active view unless {@link #disableDefaultViewInclusion()} has been called.
		 *
		 * <p>
		 * This value can be overridden per serialization or parse call via the session builder (e.g.
		 * {@link MarshallingSession.Builder#activeView(String)}).
		 *
		 * <h4 class='section'>Example:</h4>
		 * <p class='bjava'>
		 * 	JsonSerializer <jv>serializer</jv> = JsonSerializer.<jsm>create</jsm>()
		 * 		.activeView(<js>"summary"</js>)
		 * 		.build();
		 * </p>
		 *
		 * <h4 class='section'>See Also:</h4><ul>
		 * 	<li class='ja'>{@link MarshalledProp#view()}
		 * 	<li class='jm'>{@link MarshallingSession.Builder#activeView(String)}
		 * </ul>
		 *
		 * @param value The active view name.  Use <jk>null</jk> to disable view filtering.
		 * @return This object.
		 * @since 10.0.0
		 */
		public Builder activeView(String value) {
			activeView = value;
			return this;
		}

		/**
		 * Disables the default-view-inclusion policy.
		 *
		 * <p>
		 * By default, bean properties that carry no {@link MarshalledProp#view()} declaration are included under
		 * every active view (matching Jackson's {@code DEFAULT_VIEW_INCLUSION} behavior).
		 * Calling this method reverses the policy: untagged properties are <em>excluded</em> when any active view
		 * is set.
		 *
		 * <h4 class='section'>See Also:</h4><ul>
		 * 	<li class='ja'>{@link MarshalledProp#view()}
		 * 	<li class='jm'>{@link #activeView(String)}
		 * </ul>
		 *
		 * @return This object.
		 * @since 10.0.0
		 */
		public Builder disableDefaultViewInclusion() {
			return disableDefaultViewInclusion(true);
		}

		/**
		 * Same as {@link #disableDefaultViewInclusion()} but allows you to explicitly specify the value.
		 *
		 * @param value The value for this setting.
		 * @return This object.
		 * @since 10.0.0
		 */
		public Builder disableDefaultViewInclusion(boolean value) {
			disableDefaultViewInclusion = value;
			return this;
		}

		/**
		 * Ignore invocation errors on getters.
		 *
		 * <p>
		 * When enabled, errors thrown when calling bean getter methods will silently be ignored.
		 * Otherwise, a {@code BeanRuntimeException} is thrown.
		 *
		 * <h4 class='section'>Example:</h4>
		 * <p class='bjava'>
		 * 	<jc>// A bean with a property that throws an exception.</jc>
		 * 	<jk>public class</jk> MyBean {
		 * 		<jk>public</jk> String getFoo() {
		 * 			<jk>throw new</jk> RuntimeException(<js>"foo"</js>);
		 * 		}
		 * 	}
		 *
		 * 	<jc>// Create a serializer that ignores bean getter exceptions.</jc>
		 * 	WriterSerializer <jv>serializer</jv> = JsonSerializer
		 * 		.<jsm>create</jsm>()
		 * 		.ingoreInvocationExceptionsOnGetters()
		 * 		.build();
		 *
		 * 	<jc>// Exception is ignored.</jc>
		 * 	String <jv>json</jv> = <jv>serializer</jv>.write(<jk>new</jk> MyBean());
		 * </p>
		 *
		 * <h4 class='section'>See Also:</h4><ul>
		 * 	<li class='ja'>{@link BeanConfig#ignoreInvocationExceptionsOnGetters()}
		 * </ul>
		 *
		 * @return This object.
		 */
		public Builder ignoreInvocationExceptionsOnGetters() {
			return ignoreInvocationExceptionsOnGetters(true);
		}

		/**
		 * Same as {@link #ignoreInvocationExceptionsOnGetters()} but allows you to explicitly specify the value.
		 *
		 * @param value The value for this setting.
		 * @return This object.
		 */
		public Builder ignoreInvocationExceptionsOnGetters(boolean value) {
			ignoreInvocationExceptionsOnGetters = value;
			return this;
		}

		/**
		 * Ignore invocation errors on setters.
		 *
		 * <p>
		 * When enabled, errors thrown when calling bean setter methods will silently be ignored.
		 * Otherwise, a {@code BeanRuntimeException} is thrown.
		 *
		 * <h4 class='section'>Example:</h4>
		 * <p class='bjava'>
		 * 	<jc>// A bean with a property that throws an exception.</jc>
		 * 	<jk>public class</jk> MyBean {
		 * 		<jk>public void</jk> setFoo(String <jv>foo</jv>) {
		 * 			<jk>throw new</jk> RuntimeException(<js>"foo"</js>);
		 * 		}
		 * 	}
		 *
		 * 	<jc>// Create a parser that ignores bean setter exceptions.</jc>
		 * 	ReaderParser <jv>parser</jv> = JsonParser
		 * 		.<jsm>create</jsm>()
		 * 		.ignoreInvocationExceptionsOnSetters()
		 * 		.build();
		 *
		 * 	<jc>// Exception is ignored.</jc>
		 * 	MyBean <jv>myBean</jv> = <jv>parser</jv>.read(<js>"{foo:'bar'}"</js>, MyBean.<jk>class</jk>);
		 * </p>
		 *
		 * <h4 class='section'>See Also:</h4><ul>
		 * 	<li class='ja'>{@link BeanConfig#ignoreInvocationExceptionsOnSetters()}
		 * </ul>
		 *
		 * @return This object.
		 */
		public Builder ignoreInvocationExceptionsOnSetters() {
			return ignoreInvocationExceptionsOnSetters(true);
		}

		/**
		 * Same as {@link #ignoreInvocationExceptionsOnSetters()} but allows you to explicitly specify the value.
		 *
		 * @param value The value for this setting.
		 * @return This object.
		 */
		public Builder ignoreInvocationExceptionsOnSetters(boolean value) {
			ignoreInvocationExceptionsOnSetters = value;
			return this;
		}

		/**
		 * Ignore unknown properties.
		 *
		 * <p>
		 * When enabled, trying to set a value on a non-existent bean property will silently be ignored.
		 * Otherwise, a {@code BeanRuntimeException} is thrown.
		 *
		 * <h4 class='section'>Example:</h4>
		 * <p class='bjava'>
		 * 	<jc>// A bean with a single property.</jc>
		 * 	<jk>public class</jk> MyBean {
		 * 		<jk>public</jk> String <jf>foo</jf>;
		 * 	}
		 *
		 * 	<jc>// Create a parser that ignores missing bean properties.</jc>
		 * 	ReaderParser <jv>parser</jv> = JsonParser
		 * 		.<jsm>create</jsm>()
		 * 		.ignoreUnknownBeanProperties()
		 * 		.build();
		 *
		 * 	<jc>// Doesn't throw an exception on unknown 'bar' property.</jc>
		 * 	MyBean <jv>myBean</jv> = <jv>parser</jv>.read(<js>"{foo:'foo',bar:'bar'}"</js>, MyBean.<jk>class</jk>);
		 * </p>
		 *
		 * <h4 class='section'>See Also:</h4><ul>
		 * 	<li class='ja'>{@link BeanConfig#ignoreUnknownBeanProperties()}
		 * </ul>
		 *
		 * @return This object.
		 */
		public Builder ignoreUnknownBeanProperties() {
			return ignoreUnknownBeanProperties(true);
		}

		/**
		 * Same as {@link #ignoreUnknownBeanProperties()} but allows you to explicitly specify the value.
		 *
		 * @param value The value for this setting.
		 * @return This object.
		 */
		public Builder ignoreUnknownBeanProperties(boolean value) {
			ignoreUnknownBeanProperties = value;
			return this;
		}

		/**
		 * Schema validation mode.
		 *
		 * <p>
		 * When enabled, bean property values are validated against the constraints declared by
		 * {@link Schema @Schema} annotations on those properties.  Validation runs
		 * during both <b>parsing</b> (value set on the bean) and <b>serialization</b> (value read from the bean).
		 *
		 * <p>
		 * Backed by the typed {@code JsonSchema} bean in {@code juneau-bean-jsonschema} and JSON Schema Draft 2020-12
		 * semantics.  Validation failures throw {@link SchemaValidationException}
		 * wrapped in {@code BeanRuntimeException}; the parser surfaces them as
		 * {@link ParseException} and the serializer surfaces them as
		 * {@link SerializeException}.
		 *
		 * <p>
		 * If {@code juneau-bean-jsonschema} is not on the classpath, this flag becomes a silent no-op.
		 *
		 * <h4 class='section'>Example:</h4>
		 * <p class='bjava'>
		 * 	<jc>// A bean with a length-constrained property.</jc>
		 * 	<jk>public class</jk> MyBean {
		 * 		<ja>&#64;Schema</ja>(minLength=<js>"2"</js>, maxLength=<js>"10"</js>)
		 * 		<jk>public</jk> String <jf>name</jf>;
		 * 	}
		 *
		 * 	<jc>// Parser that validates inbound values.</jc>
		 * 	ReaderParser <jv>p</jv> = JsonParser.<jsm>create</jsm>().validateSchema().build();
		 *
		 * 	<jv>p</jv>.read(<js>"{name:'a'}"</js>, MyBean.<jk>class</jk>);  <jc>// throws ParseException - too short</jc>
		 * </p>
		 *
		 * <h4 class='section'>See Also:</h4><ul>
		 * 	<li class='ja'>{@link BeanConfig#validateSchema()}
		 * </ul>
		 *
		 * @return This object.
		 * @since 10.0.0
		 */
		public Builder validateSchema() {
			return validateSchema(true);
		}

		/**
		 * Same as {@link #validateSchema()} but allows you to explicitly specify the value.
		 *
		 * @param value The value for this setting.
		 * @return This object.
		 * @since 10.0.0
		 */
		public Builder validateSchema(boolean value) {
			validateSchema = value;
			return this;
		}

		/**
		 * Ignore unknown properties.
		 *
		 * <p>
		 * When enabled, unknown enum values will be set to <jk>null</jk> instead of throwing an exception.
		 *
		 * <h4 class='section'>See Also:</h4><ul>
		 * 	<li class='ja'>{@link BeanConfig#ignoreUnknownEnumValues()}
		 * </ul>
		 *
		 * @return This object.
		 */
		public Builder ignoreUnknownEnumValues() {
			return ignoreUnknownEnumValues(true);
		}

		/**
		 * Same as {@link #ignoreUnknownEnumValues()} but allows you to explicitly specify the value.
		 *
		 * @param value The value for this setting.
		 * @return This object.
		 */
		public Builder ignoreUnknownEnumValues(boolean value) {
			ignoreUnknownEnumValues = value;
			return this;
		}

		/**
		 * Implementation classes.
		 *
		 * <p>
		 * For interfaces and abstract classes this method can be used to specify an implementation class for the
		 * interface/abstract class so that instances of the implementation class are used when instantiated (e.g. during a
		 * parse).
		 *
		 * <h4 class='section'>Example:</h4>
		 * <p class='bjava'>
		 * 	<jc>// A bean interface.</jc>
		 * 	<jk>public interface</jk> MyBean {
		 * 		...
		 * 	}
		 *
		 * 	<jc>// A bean implementation.</jc>
		 * 	<jk>public class</jk> MyBeanImpl <jk>implements</jk> MyBean {
		 * 		...
		 * 	}

		 * 	<jc>// Create a parser that instantiates MyBeanImpls when parsing MyBeans.</jc>
		 * 	ReaderParser <jv>parser</jv> = JsonParser
		 * 		.<jsm>create</jsm>()
		 * 		.implClass(MyBean.<jk>class</jk>, MyBeanImpl.<jk>class</jk>)
		 * 		.build();
		 *
		 * 	<jc>// Instantiates a MyBeanImpl,</jc>
		 * 	MyBean <jv>myBean</jv> = <jv>parser</jv>.read(<js>"..."</js>, MyBean.<jk>class</jk>);
		 * </p>
		 *
		 * @param interfaceClass The interface class.
		 * 	<br>Cannot be <jk>null</jk>.
		 * @param implClass The implementation class.
		 * 	<br>Cannot be <jk>null</jk>.
		 * @return This object.
		 */
		public Builder implClass(Class<?> interfaceClass, Class<?> implClass) {
			reqnn("interfaceClass", interfaceClass);
			reqnn("implClass", implClass);
			return annotations(MarshalledApplyAnnotation.create(interfaceClass).value(MarshalledAnnotation.create().implClass(implClass).build()).build());
		}

		/**
		 * Implementation classes.
		 *
		 * <p>
		 * For interfaces and abstract classes this method can be used to specify an implementation class for the
		 * interface/abstract class so that instances of the implementation class are used when instantiated (e.g. during a
		 * parse).
		 *
		 * <h4 class='section'>Example:</h4>
		 * <p class='bjava'>
		 * 	<jc>// A bean with a single property.</jc>
		 * 	<jk>public interface</jk> MyBean {
		 * 		...
		 * 	}
		 *
		 * 	<jc>// A bean with a single property.</jc>
		 * 	<jk>public class</jk> MyBeanImpl <jk>implements</jk> MyBean {
		 * 		...
		 * 	}

		 * 	<jc>// Create a parser that instantiates MyBeanImpls when parsing MyBeans.</jc>
		 * 	ReaderParser <jv>parser</jv> = JsonParser
		 * 		.<jsm>create</jsm>()
		 * 		.implClasses(AMap.<jsm>of</jsm>(MyBean.<jk>class</jk>, MyBeanImpl.<jk>class</jk>))
		 * 		.build();
		 *
		 * 	<jc>// Instantiates a MyBeanImpl,</jc>
		 * 	MyBean <jv>myBean</jv> = <jv>parser</jv>.read(<js>"..."</js>, MyBean.<jk>class</jk>);
		 * </p>
		 *
		 * @param values
		 * 	The new value for this setting.
		 * 	<br>Cannot be <jk>null</jk>.
		 * @return This object.
		 */
		public Builder implClasses(Map<Class<?>,Class<?>> values) {
			reqnn("values", values);
			values.forEach((k, v) -> annotations(MarshalledApplyAnnotation.create(k).value(MarshalledAnnotation.create().implClass(v).build()).build()));
			return this;
		}

		/**
		 * Identifies a class to be used as the interface class for the specified class and all subclasses.
		 *
		 * <p>
		 * When specified, only the list of properties defined on the interface class will be used during serialization.
		 * Additional properties on subclasses will be ignored.
		 *
		 * <p class='bjava'>
		 * 	<jc>// Parent class or interface</jc>
		 * 	<jk>public abstract class</jk> A {
		 * 		<jk>public</jk> String <jf>foo</jf> = <js>"foo"</js>;
		 * 	}
		 *
		 * 	<jc>// Sub class</jc>
		 * 	<jk>public class</jk> A1 <jk>extends</jk> A {
		 * 		<jk>public</jk> String <jf>bar</jf> = <js>"bar"</js>;
		 * 	}
		 *
		 * 	<jc>// Create a serializer and define our interface class mapping.</jc>
		 * 	WriterSerializer <jv>serializer</jv> = JsonSerializer
		 * 		.<jsm>create</jsm>()
		 * 		.interfaceClass(A1.<jk>class</jk>, A.<jk>class</jk>)
		 * 		.build();
		 *
		 * 	<jc>// Produces "{"foo":"foo"}"</jc>
		 * 	String <jv>json</jv> = <jv>serializer</jv>.write(<jk>new</jk> A1());
		 * </p>
		 *
		 * <p>
		 * This annotation can be used on the parent class so that it filters to all child classes, or can be set
		 * individually on the child classes.
		 *
		 * <h4 class='section'>Notes:</h4><ul>
		 * 	<li class='note'>The {@link BeanType#interfaceClass() @BeanType(interfaceClass)} annotation is the equivalent annotation-based solution.
		 * </ul>
		 *
		 * @param on The class that the interface class applies to.
		 * 	<br>Cannot be <jk>null</jk>.
		 * @param value
		 * 	The new value for this setting.
		 * 	<br>Cannot be <jk>null</jk>.
		 * @return This object.
		 */
		public Builder interfaceClass(Class<?> on, Class<?> value) {
			reqnn("on", on);
			reqnn("value", value);
			return annotations(BeanTypeApplyAnnotation.create(on).value(BeanTypeAnnotation.create().interfaceClass(value).build()).build());
		}

		/**
		 * Identifies a set of interfaces.
		 *
		 * <p>
		 * When specified, only the list of properties defined on the interface class will be used during serialization
		 * of implementation classes.  Additional properties on subclasses will be ignored.
		 *
		 * <p class='bjava'>
		 * 	<jc>// Parent class or interface</jc>
		 * 	<jk>public abstract class</jk> A {
		 * 		<jk>public</jk> String <jf>foo</jf> = <js>"foo"</js>;
		 * 	}
		 *
		 * 	<jc>// Sub class</jc>
		 * 	<jk>public class</jk> A1 <jk>extends</jk> A {
		 * 		<jk>public</jk> String <jf>bar</jf> = <js>"bar"</js>;
		 * 	}
		 *
		 * 	<jc>// Create a serializer and define our interface class mapping.</jc>
		 * 	WriterSerializer <jv>serializer</jv> = JsonSerializer
		 * 		.<jsm>create</jsm>()
		 * 		.interfaces(A.<jk>class</jk>)
		 * 		.build();
		 *
		 * 	<jc>// Produces "{"foo":"foo"}"</jc>
		 * 	String <jv>json</jv> = <jv>serializer</jv>.write(<jk>new</jk> A1());
		 * </p>
		 *
		 * <p>
		 * This annotation can be used on the parent class so that it filters to all child classes, or can be set
		 * individually on the child classes.
		 *
		 * <h4 class='section'>Notes:</h4><ul>
		 * 	<li class='note'>The {@link BeanType#interfaceClass() @BeanType(interfaceClass)} annotation is the equivalent annotation-based solution.
		 * </ul>
		 *
		 * @param value
		 * 	The new value for this setting.
		 * 	<br>Cannot be <jk>null</jk>.
		 * @return This object.
		 */
		public Builder interfaces(Class<?>...value) {
			reqnns("value", value);
			for (var v : value)
				annotations(BeanTypeApplyAnnotation.create(v).value(BeanTypeAnnotation.create().interfaceClass(v).build()).build());
			return this;
		}

		/**
		 * <i><l>Context</l> configuration property:&emsp;</i>  Locale.
		 *
		 * <p>
		 * Specifies the default locale for serializer and parser sessions when not specified via {@link MarshallingSession.Builder#locale(Locale)}.
		 * Typically used for POJO swaps that need to deal with locales such as swaps that convert <l>Date</l> and <l>Calendar</l>
		 * objects to strings by accessing it via the session passed into the {@link ObjectSwap#swap(MarshallingSession, Object)} and
		 * {@link ObjectSwap#unswap(MarshallingSession, Object, ClassMeta, String)} methods.
		 *
		 * <h4 class='section'>Example:</h4>
		 * <p class='bjava'>
		 * 	<jc>// Define a POJO swap that skips serializing beans if we're in the UK.</jc>
		 * 	<jk>public class</jk> MyBeanSwap <jk>extends</jk> StringSwap&lt;MyBean&gt; {
		 * 		<ja>@Override</ja>
		 * 		<jk>public</jk> String swap(MarshallingSession <jv>session</jv>, MyBean <jv>bean</jv>) <jk>throws</jk> Exception {
		 * 			<jk>if</jk> (<jv>session</jv>.getLocale().equals(Locale.<jsf>UK</jsf>))
		 * 				<jk>return null</jk>;
		 * 			<jk>return</jk> <jv>bean</jv>.toString();
		 * 		}
		 * 	}
		 *
		 * 	<jc>// Create a serializer that uses the specified locale if it's not passed in through session args.</jc>
		 * 	WriterSerializer <jv>serializer</jv> = JsonSerializer
		 * 		.<jsm>create</jsm>()
		 * 		.locale(Locale.<jsf>UK</jsf>)
		 * 		.swaps(MyBeanSwap.<jk>class</jk>)
		 * 		.build();
		 * </p>
		 *
		 * <h4 class='section'>See Also:</h4><ul>
		 * 	<li class='ja'>{@link MarshalledConfig#locale()}
		 * 	<li class='jm'>{@link MarshallingSession.Builder#locale(Locale)}
		 * </ul>
		 *
		 * @param value The new value for this property.
		 * 	<br>Cannot be <jk>null</jk>.
		 * @return This object.
		 */
		public Builder locale(Locale value) {
			locale = reqnn("value", value);
			return this;
		}

		/**
		 * <i><l>Context</l> configuration property:&emsp;</i>  Media type.
		 *
		 * <p>
		 * Specifies the default media type for serializer and parser sessions when not specified via {@link MarshallingSession.Builder#mediaType(MediaType)}.
		 * Typically used for POJO swaps that need to serialize the same POJO classes differently depending on
		 * the specific requested media type.   For example, a swap could handle a request for media types <js>"application/json"</js>
		 * and <js>"application/json+foo"</js> slightly differently even though they're both being handled by the same JSON
		 * serializer or parser.
		 *
		 * <h4 class='section'>Example:</h4>
		 * <p class='bjava'>
		 * 	<jc>// Define a POJO swap that skips serializing beans if the media type is application/json.</jc>
		 * 	<jk>public class</jk> MyBeanSwap <jk>extends</jk> StringSwap&lt;MyBean&gt; {
		 * 		<ja>@Override</ja>
		 * 		<jk>public</jk> String swap(MarshallingSession <jv>session</jv>, MyBean <jv>bean</jv>) <jk>throws</jk> Exception {
		 * 			<jk>if</jk> (<jv>session</jv>.getMediaType().equals(<js>"application/json"</js>))
		 * 				<jk>return null</jk>;
		 * 			<jk>return</jk> <jv>bean</jv>.toString();
		 * 		}
		 * 	}
		 *
		 * 	<jc>// Create a serializer that uses the specified media type if it's not passed in through session args.</jc>
		 * 	WriterSerializer <jv>serializer</jv> = JsonSerializer
		 * 		.<jsm>create</jsm>()
		 * 		.mediaType(MediaType.<jsf>JSON</jsf>)
		 * 		.build();
		 * </p>
		 *
		 * <h4 class='section'>See Also:</h4><ul>
		 * 	<li class='ja'>{@link MarshalledConfig#mediaType()}
		 * 	<li class='jm'>{@link MarshallingSession.Builder#mediaType(MediaType)}
		 * </ul>
		 *
		 * @param value The new value for this property.
		 * 	<br>Can be <jk>null</jk> (no default media type will be set).
		 * @return This object.
		 */
		public Builder mediaType(MediaType value) {
			mediaType = value;
			return this;
		}

		/**
		 * Returns the set of not-bean classes.
		 *
		 * <p>
		 * Gives access to the inner set if you need to make more than simple additions via {@link #notBeanClasses(ClassInfo...)}.
		 *
		 * @return The set of not-bean classes.
		 * @see #notBeanClasses(ClassInfo...)
		 */
		public Set<ClassInfo> notBeanClasses() {
			return notBeanClasses;
		}

		/**
		 * Convenience method for {@link #notBeanClasses(ClassInfo...)} that accepts {@link Class} objects.
		 *
		 * @param values
		 * 	The values to add to this setting.
		 * 	<br>Cannot contain <jk>null</jk> values.
		 * @return This object.
		 * @see #notBeanClasses(ClassInfo...)
		 */
		public Builder notBeanClasses(Class<?>...values) {
			reqnns("values", values);
			return notBeanClasses(Stream.of(values).map(x -> info(x)).toArray(ClassInfo[]::new));
		}

		/**
		 * Bean class exclusions.
		 *
		 * <p>
		 * List of classes that should not be treated as beans even if they appear to be bean-like.
		 * Not-bean classes are converted to <c>Strings</c> during serialization.
		 *
		 * <p>
		 * Values can consist of any of the following types:
		 * <ul>
		 * 	<li>Classes.
		 * 	<li>Arrays and collections of classes.
		 * </ul>
		 *
		 * <h4 class='section'>Example:</h4>
		 * <p class='bjava'>
		 * 	<jc>// A bean with a single property.</jc>
		 * 	<jk>public class</jk> MyBean {
		 * 		<jk>public</jk> String <jf>foo</jf> = <js>"bar"</js>;
		 *
		 * 		<jk>public</jk> String toString() {
		 * 			<jk>return</jk> <js>"baz"</js>;
		 * 		}
		 * 	}
		 *
		 * 	<jc>// Create a serializer that doesn't treat MyBean as a bean class.</jc>
		 * 	WriterSerializer <jv>serializer</jv> = JsonSerializer
		 * 		.<jsm>create</jsm>()
		 * 		.notBeanClasses(MyBean.<jk>class</jk>)
		 * 		.build();
		 *
		 * 	<jc>// Produces "baz" instead of {"foo":"bar"}</jc>
		 * 	String <jv>json</jv> = <jv>serializer</jv>.write(<jk>new</jk> MyBean());
		 * </p>
		 *
		 * <h4 class='section'>Notes:</h4><ul>
		 * 	<li class='note'>The {@link BeanIgnore @BeanIgnore} annotation can also be used on classes to prevent them from being recognized as beans.
		 * </ul>
		 *
		 * <h4 class='section'>See Also:</h4><ul>
		 * 	<li class='ja'>{@link BeanIgnore}
		 * 	<li class='ja'>{@link BeanConfig#notBeanClasses()}
		 * </ul>
		 *
		 * @param values
		 * 	The values to add to this setting.
		 * 	<br>Cannot contain <jk>null</jk> values.
		 * @return This object.
		 */
		public Builder notBeanClasses(ClassInfo...values) {
			reqnns("values", values);
			notBeanClasses().addAll(l(values));
			return this;
		}

		/**
		 * Same as {@link #notBeanClasses(ClassInfo...)} but allows you to pass in a collection of class info objects.
		 *
		 * @param values
		 * 	The values to add to this setting.
		 * 	<br>Cannot be <jk>null</jk> or contain <jk>null</jk> values.
		 * @return This object.
		 * @see #notBeanClasses(ClassInfo...)
		 */
		public Builder notBeanClasses(Collection<ClassInfo> values) {
			reqnns("values", values);
			notBeanClasses().addAll(values);
			return this;
		}

		/**
		 * Returns the list of not-bean Java package names.
		 *
		 * <p>
		 * Gives access to the inner list if you need to make more than simple additions via {@link #notBeanPackages(String...)}.
		 *
		 * @return The list of not-bean Java package names.
		 * @see #notBeanPackages(String...)
		 */
		public Set<String> notBeanPackages() {
			return notBeanPackages;
		}

		/**
		 * Same as {@link #notBeanPackages(String...)} but allows you to pass in a collection of classes.
		 *
		 * @param values
		 * 	The values to add to this setting.
		 * 	<br>Cannot be <jk>null</jk> or contain <jk>null</jk> values.
		 * @return This object.
		 * @see #notBeanPackages(String...)
		 */
		public Builder notBeanPackages(Collection<String> values) {
			reqnns("values", values);
			notBeanPackages().addAll(values);
			return this;
		}

		/**
		 * Bean package exclusions.
		 *
		 * <p>
		 * Used as a convenient way of defining the {@link #notBeanClasses(Class...)} property for entire packages.
		 * Any classes within these packages will be serialized to strings using {@link Object#toString()}.
		 *
		 * <p>
		 * Note that you can specify suffix patterns to include all subpackages.
		 *
		 * <p>
		 * Values can consist of any of the following types:
		 * <ul>
		 * 	<li>Strings.
		 * 	<li>Arrays and collections of strings.
		 * </ul>
		 *
		 * <h4 class='section'>Example:</h4>
		 * <p class='bjava'>
		 * 	<jc>// Create a serializer that ignores beans in the specified packages.</jc>
		 * 	WriterSerializer <jv>serializer</jv> = JsonSerializer
		 * 		.<jsm>create</jsm>()
		 * 		.notBeanPackages(<js>"org.apache.foo"</js>, <js>"org.apache.bar.*"</js>)
		 * 		.build();
		 * </p>
		 *
		 * @param values
		 * 	The values to add to this setting.
		 * 	<br>Values can consist of any of the following types:
		 * 	<ul>
		 * 		<li>{@link Package} objects.
		 * 		<li>Strings.
		 * 		<li>Arrays and collections of anything in this list.
		 * 	</ul>
		 * 	<br>Cannot contain <jk>null</jk> values.
		 * @return This object.
		 */
		public Builder notBeanPackages(String...values) {
			reqnns("values", values);
			return notBeanPackages(l(values));
		}

		/**
		 * Bean property namer
		 *
		 * <p>
		 * Same as {@link #propertyNamer(Class)} but allows you to specify a namer for a specific class.
		 *
		 * <h4 class='section'>Example:</h4>
		 * <p class='bjava'>
		 * 	<jc>// A bean with a single property.</jc>
		 * 	<jk>public class</jk> MyBean {
		 * 		<jk>public</jk> String <jf>fooBarBaz</jf> = <js>"fooBarBaz"</js>;
		 * 	}
		 *
		 * 	<jc>// Create a serializer that uses Dashed-Lower-Case property names for the MyBean class only.</jc>
		 * 	<jc>// (e.g. "foo-bar-baz" instead of "fooBarBaz")</jc>
		 * 	WriterSerializer <jv>serializer</jv> = JsonSerializer
		 * 		.<jsm>create</jsm>()
		 * 		.propertyNamer(MyBean.<jk>class</jk>, PropertyNamerDLC.<jk>class</jk>)
		 * 		.build();
		 *
		 * 	<jc>// Produces:  {"foo-bar-baz":"fooBarBaz"}</jc>
		 * 	String <jv>json</jv> = <jv>serializer</jv>.write(<jk>new</jk> MyBean());
		 * </p>
		 *
		 * <h4 class='section'>See Also:</h4><ul>
		 * 	<li class='ja'>{@link BeanType#propertyNamer() @BeanType(propertyNamer)}
		 * 	<li class='jm'>{@link #propertyNamer(Class)}
		 * </ul>
		 *
		 * @param on The class that the namer applies to.
		 * 	<br>Cannot be <jk>null</jk>.
		 * @param value
		 * 	The new value for this setting.
		 * 	<br>The default is {@link BasicPropertyNamer}.
		 * 	<br>Cannot be <jk>null</jk>.
		 * @return This object.
		 */
		public Builder propertyNamer(Class<?> on, Class<? extends PropertyNamer> value) {
			reqnn("on", on);
			reqnn("value", value);
			return annotations(BeanTypeApplyAnnotation.create(on).value(BeanTypeAnnotation.create().propertyNamer(value).build()).build());
		}

		/**
		 * Bean property namer
		 *
		 * <p>
		 * The class to use for calculating bean property names.
		 *
		 * <p>
		 * Predefined classes:
		 * <ul>
		 * 	<li>{@link BasicPropertyNamer} - Default.
		 * 	<li>{@link PropertyNamerDLC} - Dashed-lower-case names.
		 * 	<li>{@link PropertyNamerULC} - Dashed-upper-case names.
		 * </ul>
		 *
		 * <h4 class='section'>Example:</h4>
		 * <p class='bjava'>
		 * 	<jc>// A bean with a single property.</jc>
		 * 	<jk>public class</jk> MyBean {
		 * 		<jk>public</jk> String <jf>fooBarBaz</jf> = <js>"fooBarBaz"</js>;
		 * 	}
		 *
		 * 	<jc>// Create a serializer that uses Dashed-Lower-Case property names.</jc>
		 * 	<jc>// (e.g. "foo-bar-baz" instead of "fooBarBaz")</jc>
		 * 	WriterSerializer <jv>serializer</jv> = JsonSerializer
		 * 		.<jsm>create</jsm>()
		 * 		.propertyNamer(PropertyNamerDLC.<jk>class</jk>)
		 * 		.build();
		 *
		 * 	<jc>// Produces:  {"foo-bar-baz":"fooBarBaz"}</jc>
		 * 	String <jv>json</jv> = <jv>serializer</jv>.write(<jk>new</jk> MyBean());
		 * </p>
		 *
		 * @param value
		 * 	The new value for this setting.
		 * 	<br>Can be <jk>null</jk> (will use {@link BasicPropertyNamer} as the default).
		 * @return This object.
		 */
		public Builder propertyNamer(Class<? extends PropertyNamer> value) {
			propertyNamer = value;
			return this;
		}

		/**
		 * Disable sorted bean properties.
		 *
		 * <p>
		 * By default, all bean properties are serialized and accessed in alphabetical order.
		 * Calling this method opts out of that behavior so that declaration order is used instead: record component order for records, field declaration order (superclass first) for other classes, then method-only properties alphabetically.
		 *
		 * <h4 class='section'>Example:</h4>
		 * <p class='bjava'>
		 * 	<jc>// A bean with 3 properties.</jc>
		 * 	<jk>public class</jk> MyBean {
		 * 		<jk>public</jk> String <jf>c</jf> = <js>"1"</js>;
		 * 		<jk>public</jk> String <jf>b</jf> = <js>"2"</js>;
		 * 		<jk>public</jk> String <jf>a</jf> = <js>"3"</js>;
		 * 	}
		 *
		 * 	<jc>// Create a serializer that does NOT sort bean properties.</jc>
		 * 	WriterSerializer <jv>serializer</jv> = JsonSerializer
		 * 		.<jsm>create</jsm>()
		 * 		.unsortedProperties()
		 * 		.build();
		 *
		 * 	<jc>// Produces:  {"c":"1","b":"2","a":"3"} (declaration order)</jc>
		 * 	String <jv>json</jv> = <jv>serializer</jv>.write(<jk>new</jk> MyBean());
		 * </p>
		 *
		 * <h4 class='section'>Notes:</h4><ul>
		 * 	<li class='note'>The {@link BeanType#unsorted() @BeanType.unsorted()} annotation can also be used to opt out of sorting on a single class.
		 * </ul>
		 *
		 * @return This object.
		 */
		public Builder unsortedProperties() {
			return unsortedProperties(true);
		}

		/**
		 * Same as {@link #unsortedProperties()} but allows you to explicitly specify the value.
		 *
		 * @param value The value for this setting.
		 * @return This object.
		 */
		public Builder unsortedProperties(boolean value) {
			unsortedProperties = value;
			return this;
		}

		/**
		 * Use record component order for {@link Record} beans.
		 *
		 * <p>
		 * By default, record properties are sorted alphabetically like every other bean.  Calling this method makes
		 * records keep their component (declaration) order, even when other beans are sorted.  Non-record beans are
		 * unaffected.
		 *
		 * <h4 class='section'>Example:</h4>
		 * <p class='bjava'>
		 * 	<jk>public record</jk> Person(String <jv>name</jv>, <jk>int</jk> <jv>age</jv>) {}
		 *
		 * 	WriterSerializer <jv>serializer</jv> = JsonSerializer
		 * 		.<jsm>create</jsm>()
		 * 		.recordComponentOrder()
		 * 		.build();
		 *
		 * 	<jc>// Produces:  {"name":"Alice","age":30}</jc>
		 * 	String <jv>json</jv> = <jv>serializer</jv>.write(<jk>new</jk> Person(<js>"Alice"</js>, 30));
		 * </p>
		 *
		 * <h4 class='section'>See Also:</h4><ul>
		 * 	<li class='jm'>{@link #unsortedProperties()} (declaration order for every bean, records included)
		 * 	<li class='ja'>{@link BeanConfig#recordComponentOrder()}
		 * </ul>
		 *
		 * @return This object.
		 */
		public Builder recordComponentOrder() {
			return recordComponentOrder(true);
		}

		/**
		 * Same as {@link #recordComponentOrder()} but allows you to explicitly specify the value.
		 *
		 * @param value The value for this setting.
		 * @return This object.
		 */
		public Builder recordComponentOrder(boolean value) {
			recordComponentOrder = value;
			return this;
		}

		/**
		 * Opt specific bean classes out of alphabetical property sorting.
		 *
		 * <p>
		 * Applies the {@link BeanType#unsorted() @BeanType(unsorted=true)} annotation to the specified classes,
		 * overriding the default sorted behavior for those specific beans.
		 *
		 * <h4 class='section'>See Also:</h4><ul>
		 * 	<li class='ja'>{@link BeanType#unsorted() @BeanType(unsorted)}
		 * </ul>
		 *
		 * @param on The bean classes to opt out of sorted properties.
		 * 	<br>Cannot contain <jk>null</jk> values.
		 * @return This object.
		 */
		public Builder unsortedProperties(Class<?>...on) {
			reqnns("on", on);
			for (var c : on)
				annotations(BeanTypeApplyAnnotation.create(c).value(BeanTypeAnnotation.create().unsorted(true).build()).build());
			return this;
		}

		/**
		 * Identifies a stop class for the annotated class.
		 *
		 * <p>
		 * Identical in purpose to the stop class specified by {@link Introspector#getBeanInfo(Class, Class)}.
		 * Any properties in the stop class or in its base classes will be ignored during analysis.
		 *
		 * <p>
		 * For example, in the following class hierarchy, instances of <c>C3</c> will include property <c>p3</c>,
		 * but not <c>p1</c> or <c>p2</c>.
		 *
		 * <h4 class='section'>Example:</h4>
		 * <p class='bjava'>
		 * 	<jk>public class</jk> C1 {
		 * 		<jk>public int</jk> getP1();
		 * 	}
		 *
		 * 	<jk>public class</jk> C2 <jk>extends</jk> C1 {
		 * 		<jk>public int</jk> getP2();
		 * 	}
		 *
		 * 	<jk>public class</jk> C3 <jk>extends</jk> C2 {
		 * 		<jk>public int</jk> getP3();
		 * 	}
		 *
		 * 	<jc>// Create a serializer specifies a stop class for C3.</jc>
		 * 	WriterSerializer <jv>serializer</jv> = JsonSerializer
		 * 		.<jsm>create</jsm>()
		 * 		.stopClass(C3.<jk>class</jk>, C2.<jk>class</jk>)
		 * 		.build();
		 *
		 * 	<jc>// Produces:  {"p3":"..."}</jc>
		 * 	String <jv>json</jv> = <jv>serializer</jv>.write(<jk>new</jk> C3());
		 * </p>
		 *
		 * @param on The class on which the stop class is being applied.
		 * 	<br>Cannot be <jk>null</jk>.
		 * @param value
		 * 	The new value for this setting.
		 * 	<br>Cannot be <jk>null</jk>.
		 * @return This object.
		 */
		public Builder stopClass(Class<?> on, Class<?> value) {
			reqnn("on", on);
			reqnn("value", value);
			return annotations(BeanTypeApplyAnnotation.create(on).value(BeanTypeAnnotation.create().stopClass(value).build()).build());
		}

		/**
		 * A shortcut for defining a {@link FunctionalSwap}.
		 *
		 * <h4 class='section'>Example:</h4>
		 * <p class='bjava'>
		 * 	<jc>// Create a serializer that performs a custom format for DAte objects.</jc>
		 * 	WriterSerializer <jv>serializer</jv> = JsonSerializer
		 * 		.<jsm>create</jsm>()
		 * 		.swap(Date.<jk>class</jk>, String.<jk>class</jk>, <jv>x</jv> -&gt; <jsm>format</jsm>(<jv>x</jv>))
		 * 		.build();
		 * </p>
		 *
		 * @param <T> The object type being swapped out.
		 * @param <S> The object type being swapped in.
		 * @param normalClass The object type being swapped out.
		 * 	<br>Cannot be <jk>null</jk>.
		 * @param swappedClass The object type being swapped in.
		 * 	<br>Cannot be <jk>null</jk>.
		 * @param swapFunction The function to convert the object.
		 * 	<br>Cannot be <jk>null</jk>.
		 * @return This object.
		 */
		public <T,S> Builder swap(Class<T> normalClass, Class<S> swappedClass, ThrowingFunction<T,S> swapFunction) {
			reqnn("normalClass", normalClass);
			reqnn("swappedClass", swappedClass);
			reqnn("swapFunction", swapFunction);
			swaps().add(0, new FunctionalSwap<>(normalClass, swappedClass, swapFunction, null));
			return this;
		}

		/**
		 * A shortcut for defining a {@link FunctionalSwap}.
		 *
		 * <h4 class='section'>Example:</h4>
		 * <p class='bjava'>
		 * 	<jc>// Create a serializer that performs a custom format for Date objects.</jc>
		 * 	WriterSerializer <jv>serializer</jv> = JsonSerializer
		 * 		.<jsm>create</jsm>()
		 * 		.swap(Date.<jk>class</jk>, String.<jk>class</jk>, <jv>x</jv> -&gt; <jsm>format</jsm>(<jv>x</jv>), <jv>x</jv> -&gt; <jsm>parse</jsm>(<jv>x</jv>))
		 * 		.build();
		 * </p>
		 *
		 * @param <T> The object type being swapped out.
		 * @param <S> The object type being swapped in.
		 * @param normalClass The object type being swapped out.
		 * 	<br>Cannot be <jk>null</jk>.
		 * @param swappedClass The object type being swapped in.
		 * 	<br>Cannot be <jk>null</jk>.
		 * @param swapFunction The function to convert the object during serialization.
		 * 	<br>Cannot be <jk>null</jk>.
		 * @param unswapFunction The function to convert the object during parsing.
		 * 	<br>Cannot be <jk>null</jk>.
		 * @return This object.
		 */
		public <T,S> Builder swap(Class<T> normalClass, Class<S> swappedClass, ThrowingFunction<T,S> swapFunction, ThrowingFunction<S,T> unswapFunction) {
			reqnn("normalClass", normalClass);
			reqnn("swappedClass", swappedClass);
			reqnn("swapFunction", swapFunction);
			reqnn("unswapFunction", unswapFunction);
			swaps().add(0, new FunctionalSwap<>(normalClass, swappedClass, swapFunction, unswapFunction));
			return this;
		}

		/**
		 * Returns the bean swaps list.
		 *
		 * <p>
		 * Gives access to the inner list if you need to make more than simple additions via {@link #swaps(Class...)}.
		 *
		 * @return The bean swaps list.
		 * @see #swaps(Class...)
		 */
		public List<Object> swaps() {
			return swaps;
		}

		/**
		 * Same as {@link #swaps(Object...)} but explicitly specifies an array of classes to avoid compilation warnings.
		 *
		 * @param values
		 * 	The values to add to this setting.
		 * 	<br>Values can consist of any of the following types:
		 * 	<ul>
		 * 		<li>Any subclass of {@link ObjectSwap}.
		 * 		<li>Any surrogate class.  A shortcut for defining a {@link SurrogateSwap}.
		 * 	</ul>
		 * 	<br>Cannot be <jk>null</jk>.
		 * @return This object.
		 */
		public Builder swaps(Class<?>...values) {
			reqnns("values", values);
			swaps().addAll(0, accumulate((Object[])values));
			return this;
		}

		/**
		 * Java object swaps.
		 *
		 * <p>
		 * Swaps are used to "swap out" non-serializable classes with serializable equivalents during serialization,
		 * and "swap in" the non-serializable class during parsing.
		 *
		 * <p>
		 * An example of a swap would be a <c>Calendar</c> object that gets swapped out for an ISO8601 string.
		 *
		 * <p>
		 * Multiple swaps can be associated with a single class.
		 * When multiple swaps are applicable to the same class, the media type pattern defined by
		 * {@link ObjectSwap#forMediaTypes()} or {@link Swap#mediaTypes() @Swap(mediaTypes)} are used to come up with the best match.
		 *
		 * <p>
		 * Values can consist of any of the following types:
		 * <ul>
		 * 	<li>Any subclass of {@link ObjectSwap}.
		 * 	<li>Any instance of {@link ObjectSwap}.
		 * 	<li>Any surrogate class.  A shortcut for defining a {@link SurrogateSwap}.
		 * 	<li>Any array or collection of the objects above.
		 * </ul>
		 *
		 * <h4 class='section'>Example:</h4>
		 * <p class='bjava'>
		 * 	<jc>// Sample swap for converting Dates to ISO8601 strings.</jc>
		 * 	<jk>public class</jk> MyDateSwap <jk>extends</jk> StringSwap&lt;Date&gt; {
		 * 		<jc>// ISO8601 formatter.</jc>
		 * 		<jk>private</jk> DateFormat <jf>format</jf> = <jk>new</jk> SimpleDateFormat(<js>"yyyy-MM-dd'T'HH:mm:ssZ"</js>);
		 *
		 * 		<ja>@Override</ja>
		 * 		<jk>public</jk> String swap(MarshallingSession <jv>session</jv>, Date <jv>date</jv>) {
		 * 			<jk>return</jk> <jf>format</jf>.format(<jv>date</jv>);
		 * 		}
		 *
		 * 		<ja>@Override</ja>
		 * 		<jk>public</jk> Date unswap(MarshallingSession <jv>session</jv>, String <jv>string</jv>, ClassMeta <jv>hint</jv>) <jk>throws</jk> Exception {
		 * 			<jk>return</jk> <jf>format</jf>.parse(<jv>string</jv>);
		 * 		}
		 * 	}
		 *
		 * 	<jc>// Sample bean with a Date field.</jc>
		 * 	<jk>public class</jk> MyBean {
		 * 		<jk>public</jk> Date <jf>date</jf> = <jk>new</jk> Date(112, 2, 3, 4, 5, 6);
		 * 	}
		 *
		 * 	<jc>// Create a serializer that uses our date swap.</jc>
		 * 	WriterSerializer <jv>serializer</jv> = JsonSerializer
		 * 		.<jsm>create</jsm>()
		 * 		.swaps(MyDateSwap.<jk>class</jk>)
		 * 		.build();
		 *
		 * 	<jc>// Produces:  {"date":"2012-03-03T04:05:06-0500"}</jc>
		 * 	String <jv>json</jv> = <jv>serializer</jv>.write(<jk>new</jk> MyBean());
		 *
		 * 	<jc>// Create a serializer that uses our date swap.</jc>
		 * 	ReaderParser <jv>parser</jv> = JsonParser
		 * 		.<jsm>create</jsm>()
		 * 		.swaps(MyDateSwap.<jk>class</jk>)
		 * 		.build();
		 *
		 * 	<jc>// Use our parser to parse a bean.</jc>
		 * 	MyBean <jv>bean</jv> = <jv>parser</jv>.read(<jv>json</jv>, MyBean.<jk>class</jk>);
		 * </p>
		 *
		 * <h4 class='section'>Notes:</h4><ul>
		 * 	<li class='note'>The {@link Swap @Swap} annotation can also be used on classes to identify swaps for the class.
		 * 	<li class='note'>The {@link Swap @Swap} annotation can also be used on bean methods and fields to identify swaps for values of those bean properties.
		 * </ul>
		 *
		 * @param values
		 * 	The values to add to this setting.
		 * 	<br>Values can consist of any of the following types:
		 * 	<ul>
		 * 		<li>Any subclass of {@link ObjectSwap}.
		 * 		<li>Any surrogate class.  A shortcut for defining a {@link SurrogateSwap}.
		 * 		<li>Any array/collection/stream of the objects above.
		 * 	</ul>
		 * 	<br>Cannot be <jk>null</jk>.
		 * @return This object.
		 */
		public Builder swaps(Object...values) {
			reqnns("values", values);
			swaps().addAll(0, accumulate(values));
			return this;
		}

		/**
		 * <i><l>Context</l> configuration property:&emsp;</i>  TimeZone.
		 *
		 * <p>
		 * Specifies the default time zone for serializer and parser sessions when not specified via {@link MarshallingSession.Builder#timeZone(TimeZone)}.
		 * Typically used for POJO swaps that need to deal with timezones such as swaps that convert <l>Date</l> and <l>Calendar</l>
		 * objects to strings by accessing it via the session passed into the {@link ObjectSwap#swap(MarshallingSession, Object)} and
		 * {@link ObjectSwap#unswap(MarshallingSession, Object, ClassMeta, String)} methods.
		 *
		 * <h4 class='section'>Example:</h4>
		 * <p class='bjava'>
		 * 	<jc>// Define a POJO swap that skips serializing beans if the time zone is GMT.</jc>
		 * 	<jk>public class</jk> MyBeanSwap <jk>extends</jk> StringSwap&lt;MyBean&gt; {
		 * 		<ja>@Override</ja>
		 * 		<jk>public</jk> String swap(MarshallingSession <jv>session</jv>, MyBean <jv>bean</jv>) <jk>throws</jk> Exception {
		 * 			<jk>if</jk> (<jv>session</jv>.getTimeZone().equals(TimeZone.<jsf>GMT</jsf>))
		 * 				<jk>return null</jk>;
		 * 			<jk>return</jk> <jv>bean</jv>.toString();
		 * 		}
		 * 	}
		 *
		 * 	<jc>// Create a serializer that uses GMT if the timezone is not specified in the session args.</jc>
		 * 	WriterSerializer <jv>serializer</jv> = JsonSerializer
		 * 		.<jsm>create</jsm>()
		 * 		.timeZone(TimeZone.<jsf>GMT</jsf>)
		 * 		.build();
		 * </p>
		 *
		 * <h4 class='section'>See Also:</h4><ul>
		 * 	<li class='ja'>{@link MarshalledConfig#timeZone()}
		 * 	<li class='jm'>{@link MarshallingSession.Builder#timeZone(TimeZone)}
		 * </ul>
		 *
		 * @param value The new value for this property.
		 * 	<br>Can be <jk>null</jk> (timezone will not be set, defaults to system timezone).
		 * @return This object.
		 */
		public Builder timeZone(TimeZone value) {
			timeZone = value;
			return this;
		}

		/**
		 * Duration wire format.
		 *
		 * @param value The value for this setting.
		 * 	<br>Can be <jk>null</jk> (defaults to {@link DurationFormat#ISO_8601_WITH_DAYS}).
		 * @return This object.
		 */
		public Builder durationFormat(DurationFormat value) {
			durationFormat = value == null ? DurationFormat.ISO_8601_WITH_DAYS : value;
			return this;
		}

		/**
		 * Period wire format.
		 *
		 * @param value The value for this setting.
		 * 	<br>Can be <jk>null</jk> (defaults to {@link PeriodFormat#ISO_8601}).
		 * @return This object.
		 */
		public Builder periodFormat(PeriodFormat value) {
			periodFormat = value == null ? PeriodFormat.ISO_8601 : value;
			return this;
		}

		/**
		 * Calendar wire format.
		 *
		 * @param value The value for this setting.
		 * 	<br>Can be <jk>null</jk> (defaults to {@link CalendarFormat#ISO_OFFSET_DATE_TIME}).
		 * @return This object.
		 */
		public Builder calendarFormat(CalendarFormat value) {
			calendarFormat = value == null ? CalendarFormat.ISO_OFFSET_DATE_TIME : value;
			return this;
		}

		/**
		 * Date wire format.
		 *
		 * @param value The value for this setting.
		 * 	<br>Can be <jk>null</jk> (defaults to {@link DateFormat#ISO_LOCAL_DATE_TIME}).
		 * @return This object.
		 */
		public Builder dateFormat(DateFormat value) {
			dateFormat = value == null ? DateFormat.ISO_LOCAL_DATE_TIME : value;
			return this;
		}

		/**
		 * Temporal wire format.
		 *
		 * @param value The value for this setting.
		 * 	<br>Can be <jk>null</jk> (defaults to {@link TemporalFormat#DEFAULT}).
		 * @return This object.
		 */
		public Builder temporalFormat(TemporalFormat value) {
			temporalFormat = value == null ? TemporalFormat.DEFAULT : value;
			return this;
		}

		/**
		 * Time-zone wire format.
		 *
		 * @param value The value for this setting.
		 * 	<br>Can be <jk>null</jk> (defaults to {@link TimeZoneFormat#ID}).
		 * @return This object.
		 */
		public Builder timeZoneFormat(TimeZoneFormat value) {
			timeZoneFormat = value == null ? TimeZoneFormat.ID : value;
			return this;
		}

		/**
		 * Locale wire format.
		 *
		 * @param value The value for this setting.
		 * 	<br>Can be <jk>null</jk> (defaults to {@link LocaleFormat#BCP_47}).
		 * @return This object.
		 */
		public Builder localeFormat(LocaleFormat value) {
			localeFormat = value == null ? LocaleFormat.BCP_47 : value;
			return this;
		}

		/**
		 * Binary wire format.
		 *
		 * <p>
		 * Controls how <code><jk>byte</jk>[]</code> values are written to and read from text-based
		 * serializer / parser wire formats, and the encoding used by stream-based serializers when
		 * converting their byte output to a string.
		 *
		 * @param value The value for this setting.
		 * 	<br>Can be <jk>null</jk> (defaults to {@link BinaryFormat#NOT_SET}).
		 * @return This object.
		 */
		public Builder binaryFormat(BinaryFormat value) {
			binaryFormat = value == null ? BinaryFormat.NOT_SET : value;
			return this;
		}

		/**
		 * Enum wire format.
		 *
		 * @param value The value for this setting.
		 * 	<br>Can be <jk>null</jk> (defaults to {@link EnumFormat#TO_STRING}).
		 * @return This object.
		 */
		public Builder enumFormat(EnumFormat value) {
			enumFormat = value == null ? EnumFormat.TO_STRING : value;
			return this;
		}

		/**
		 * UUID wire format.
		 *
		 * <p>
		 * Controls how {@link UUID} values are written to text-based wire formats. Binary
		 * serializers (BSON / CBOR / MsgPack / Prototext) emit native 16-byte binary regardless of this setting.
		 *
		 * @param value The value for this setting.
		 * 	<br>Can be <jk>null</jk> (defaults to {@link UuidFormat#STANDARD}).
		 * @return This object.
		 */
		public Builder uuidFormat(UuidFormat value) {
			uuidFormat = value == null ? UuidFormat.STANDARD : value;
			return this;
		}

		/**
		 * BitSet wire format.
		 *
		 * <p>
		 * Controls how {@link BitSet} values are written to text-based wire formats.
		 *
		 * @param value The value for this setting.
		 * 	<br>Can be <jk>null</jk> (defaults to {@link BitSetFormat#INDICES}).
		 * @return This object.
		 */
		public Builder bitSetFormat(BitSetFormat value) {
			bitSetFormat = value == null ? BitSetFormat.INDICES : value;
			return this;
		}

		/**
		 * Big-number wire format.
		 *
		 * <p>
		 * Controls how {@link BigInteger} and {@link BigDecimal} values are written to
		 * text-based wire formats. Useful for safe JS interop where values outside
		 * {@code ±(2^53 − 1)} would silently lose precision.
		 *
		 * @param value The value for this setting.
		 * 	<br>Can be <jk>null</jk> (defaults to {@link BigNumberFormat#NUMBER}).
		 * @return This object.
		 */
		public Builder bigNumberFormat(BigNumberFormat value) {
			bigNumberFormat = value == null ? BigNumberFormat.NUMBER : value;
			return this;
		}

		/**
		 * Boolean wire format.
		 *
		 * <p>
		 * Controls how {@link Boolean} / <code><jk>boolean</jk></code> values are written to text-based
		 * wire formats. Binary serializers (BSON / CBOR / MsgPack / Prototext / Parquet) emit a native
		 * boolean wire type regardless of this setting.
		 *
		 * @param value The value for this setting.
		 * 	<br>Can be <jk>null</jk> (defaults to {@link BooleanFormat#TRUE_FALSE}).
		 * @return This object.
		 */
		public Builder booleanFormat(BooleanFormat value) {
			booleanFormat = value == null ? BooleanFormat.TRUE_FALSE : value;
			return this;
		}

		/**
		 * Float / Double non-finite wire format.
		 *
		 * <p>
		 * Controls how non-finite {@link Float} / {@link Double} values ({@code NaN} / {@code ±Infinity})
		 * are written to text-based wire formats. The default {@link FloatFormat#NaN_AS_NULL} is
		 * JSON-spec-compliant. Binary serializers emit native IEEE-754 floats regardless of this setting.
		 *
		 * @param value The value for this setting.
		 * 	<br>Can be <jk>null</jk> (defaults to {@link FloatFormat#NaN_AS_NULL}).
		 * @return This object.
		 */
		public Builder floatFormat(FloatFormat value) {
			floatFormat = value == null ? FloatFormat.NaN_AS_NULL : value;
			return this;
		}

		/**
		 * Currency wire format.
		 *
		 * <p>
		 * Controls how {@link Currency} values are written to text-based wire formats. The
		 * default {@link CurrencyFormat#ISO_CODE} is the only setting safe for machine-to-machine wires;
		 * {@link CurrencyFormat#SYMBOL} and {@link CurrencyFormat#DISPLAY_NAME} are locale-sensitive and
		 * best-effort on the parse side.
		 *
		 * @param value The value for this setting.
		 * 	<br>Can be <jk>null</jk> (defaults to {@link CurrencyFormat#ISO_CODE}).
		 * @return This object.
		 */
		public Builder currencyFormat(CurrencyFormat value) {
			currencyFormat = value == null ? CurrencyFormat.ISO_CODE : value;
			return this;
		}

		/**
		 * Class wire format.
		 *
		 * <p>
		 * Controls how {@link Class} values are written to text-based wire formats. The default
		 * {@link ClassFormat#FQCN} matches the historical {@code ClassSwap} behavior.
		 * {@link ClassFormat#SIMPLE_NAME} is serialize-only — the parser path throws
		 * {@link UnsupportedOperationException}.
		 *
		 * @param value The value for this setting.
		 * 	<br>Can be <jk>null</jk> (defaults to {@link ClassFormat#FQCN}).
		 * @return This object.
		 */
		public Builder classFormat(ClassFormat value) {
			classFormat = value == null ? ClassFormat.FQCN : value;
			return this;
		}

		/**
		 * Session classloader.
		 *
		 * <p>
		 * Sets the classloader used when parsing wire-format class names (e.g. FQCN or binary-name strings
		 * written by {@link org.apache.juneau.marshall.swaps.ClassFormatSwap}).  When <jk>null</jk>, the thread-context classloader is
		 * used as a fallback — which is the historical behavior.
		 *
		 * <p>
		 * Useful in OSGi bundles, webapp classloaders, and plugin systems where the thread-context
		 * classloader does not have visibility into the classes that the session needs to resolve.
		 *
		 * @param value The classloader to use for class resolution. Can be <jk>null</jk> to reset to thread-context fallback.
		 * @return This object.
		 */
		public Builder classLoader(ClassLoader value) {
			classLoader = value;
			return this;
		}

		/**
		 * Class-name guard.
		 *
		 * <p>
		 * Vets class names before they are resolved to a {@link Class} from parsed or converted input.  The guard is
		 * consulted for every candidate name, including the nested-type <c>$</c>-rewritten forms tried by
		 * {@link ClassFormat#parse(String, ClassFormat, ClassLoader, Predicate)}, and for <c>String</c>-to-{@link Class}
		 * conversion through {@link #getConverter()}.  Names the guard rejects are treated as unresolvable.
		 *
		 * <p>
		 * The guard applies only to serializers, parsers and sessions built from this context, so different contexts
		 * in the same JVM can permit different types.  No guard is set by default: classes are resolved without
		 * running their static initializers, but any loadable name is accepted.  Contexts that read input from
		 * untrusted sources and materialize {@link Class} values from it should set a guard that permits only the
		 * expected types.
		 *
		 * <h4 class='section'>Example:</h4>
		 * <p class='bjava'>
		 * 	JsonParser <jv>parser</jv> = JsonParser.<jsm>create</jsm>()
		 * 		.classNameGuard(<jv>name</jv> -&gt; <jv>name</jv>.startsWith(<js>"com.example.model."</js>))
		 * 		.build();
		 * </p>
		 *
		 * @param value The guard returning <jk>true</jk> for permitted class names.
		 * 	<br>Can be <jk>null</jk> (all names allowed, the default).
		 * @return This object.
		 */
		public Builder classNameGuard(Predicate<String> value) {
			classNameGuard = value;
			return this;
		}

		@Override /* Overridden from Builder */
		public Builder type(Class<? extends Context> value) {
			reqnn("value", value);
			super.type(value);
			return this;
		}

		/**
		 * An identifying name for this class.
		 *
		 * <p>
		 * The name is used to identify the class type during parsing when it cannot be inferred through reflection.
		 * For example, if a bean property is of type <c>Object</c>, then the serializer will add the name to the
		 * output so that the class can be determined during parsing.
		 *
		 * <p>
		 * It is also used to specify element names in XML.
		 *
		 * <h4 class='section'>Example:</h4>
		 * <p class='bjava'>
		 * 	<jc>// Use _type='mybean' to identify this bean.</jc>
		 * 	<jk>public class</jk> MyBean {...}
		 *
		 * 	<jc>// Create a serializer and specify the type name..</jc>
		 * 	WriterSerializer <jv>serializer</jv> = JsonSerializer
		 * 		.<jsm>create</jsm>()
		 * 		.typeName(MyBean.<jk>class</jk>, <js>"mybean"</js>)
		 * 		.build();
		 *
		 * 	<jc>// Produces:  {"_type":"mybean",...}</jc>
		 * 	String <jv>json</jv> = <jv>serializer</jv>.write(<jk>new</jk> MyBean());
		 * </p>
		 *
		 * <h4 class='section'>Notes:</h4><ul>
		 * 	<li class='note'>Equivalent to the {@link Marshalled#typeName() @Marshalled(typeName)} annotation.
		 * </ul>
		 *
		 * <h4 class='section'>See Also:</h4><ul>
		 * 	<li class='jc'>{@link Marshalled#typeName() @Marshalled(typeName)}
		 * 	<li class='jm'>{@link #beanDictionary(Class...)}
		 * </ul>
		 *
		 * @param on
		 * 	The class the type name is being defined on.
		 * 	<br>Cannot be <jk>null</jk>.
		 * @param value
		 * 	The new value for this setting.
		 * 	<br>Cannot be <jk>null</jk>.
		 * @return This object.
		 */
		public Builder typeName(Class<?> on, String value) {
			reqnn("on", on);
			reqnn("value", value);
			return annotations(MarshalledApplyAnnotation.create(on).value(MarshalledAnnotation.create().typeName(value).build()).build());
		}

		/**
		 * Bean type property name.
		 *
		 * <p>
		 * Same as {@link #typePropertyName(String)} except targets a specific bean class instead of globally.
		 *
		 * <h4 class='section'>Example:</h4>
		 * <p class='bjava'>
		 * 	<jc>// POJOs with @Marshalled(name) annotations.</jc>
		 * 	<ja>@Marshalled</ja>(typeName=<js>"foo"</js>)
		 * 	<jk>public class</jk> Foo {...}
		 * 	<ja>@Marshalled</ja>(typeName=<js>"bar"</js>)
		 * 	<jk>public class</jk> Bar {...}
		 *
		 * 	<jc>// A bean with a field with an indeterminate type.</jc>
		 * 	<jk>public class</jk> MyBean {
		 * 		<jk>public</jk> Object <jf>mySimpleField</jf>;
		 * 	}
		 *
		 * 	<jc>// Create a serializer that uses 't' instead of '_type' for dictionary names.</jc>
		 * 	WriterSerializer <jv>serializer</jv> = JsonSerializer
		 * 		.<jsm>create</jsm>()
		 * 		.typePropertyName(MyBean.<jk>class</jk>, <js>"t"</js>)
		 * 		.dictionary(Foo.<jk>class</jk>, Bar.<jk>class</jk>)
		 * 		.build();
		 *
		 * 	<jc>// Produces "{mySimpleField:{t:'foo',...}}".</jc>
		 * 	String <jv>json</jv> = <jv>serializer</jv>.write(<jk>new</jk> MyBean());
		 * </p>
		 *
		 * <h4 class='section'>See Also:</h4><ul>
		 * 	<li class='ja'>{@link Marshalled#typePropertyName() @Marshalled(typePropertyName)}
		 * </ul>
		 *
		 * @param on The class the type property name applies to.
		 * 	<br>Cannot be <jk>null</jk>.
		 * @param value
		 * 	The new value for this setting.
		 * 	<br>The default is <js>"_type"</js>.
		 * 	<br>Cannot be <jk>null</jk>.
		 * @return This object.
		 */
		public Builder typePropertyName(Class<?> on, String value) {
			reqnn("on", on);
			reqnn("value", value);
			return annotations(MarshalledApplyAnnotation.create(on).value(MarshalledAnnotation.create().typePropertyName(value).build()).build());
		}

		/**
		 * Bean type property name.
		 *
		 * <p>
		 * This specifies the name of the bean property used to store the dictionary name of a bean type so that the
		 * parser knows the data type to reconstruct.
		 *
		 * <h4 class='section'>Example:</h4>
		 * <p class='bjava'>
		 * 	<jc>// POJOs with @Marshalled(name) annotations.</jc>
		 * 	<ja>@Marshalled</ja>(typeName=<js>"foo"</js>)
		 * 	<jk>public class</jk> Foo {...}
		 * 	<ja>@Marshalled</ja>(typeName=<js>"bar"</js>)
		 * 	<jk>public class</jk> Bar {...}
		 *
		 * 	<jc>// Create a serializer that uses 't' instead of '_type' for dictionary names.</jc>
		 * 	WriterSerializer <jv>serializer</jv> = JsonSerializer
		 * 		.<jsm>create</jsm>()
		 * 		.typePropertyName(<js>"t"</js>)
		 * 		.dictionary(Foo.<jk>class</jk>, Bar.<jk>class</jk>)
		 * 		.build();
		 *
		 * 	<jc>// Create a serializer that uses 't' instead of '_type' for dictionary names.</jc>
		 * 	ReaderParser <jv>parser</jv> = JsonParser
		 * 		.<jsm>create</jsm>()
		 * 		.typePropertyName(<js>"t"</js>)
		 * 		.dictionary(Foo.<jk>class</jk>, Bar.<jk>class</jk>)
		 * 		.build();
		 *
		 * 	<jc>// A bean with a field with an indeterminate type.</jc>
		 * 	<jk>public class</jk> MyBean {
		 * 		<jk>public</jk> Object <jf>mySimpleField</jf>;
		 * 	}
		 *
		 * 	<jc>// Produces "{mySimpleField:{t:'foo',...}}".</jc>
		 * 	String <jv>json</jv> = <jv>serializer</jv>.write(<jk>new</jk> MyBean());
		 *
		 * 	<jc>// Parse bean.</jc>
		 * 	MyBean <jv>bean</jv> = <jv>parser</jv>.read(<jv>json</jv>, MyBean.<jk>class</jk>);
		 * </p>
		 *
		 * <h4 class='section'>See Also:</h4><ul>
		 * 	<li class='ja'>{@link Marshalled#typePropertyName()}
		 * 	<li class='ja'>{@link MarshalledConfig#typePropertyName()}
		 * </ul>
		 *
		 * @param value
		 * 	The new value for this setting.
		 * 	<br>The default is <js>"_type"</js>.
		 * 	<br>Cannot be <jk>null</jk>.
		 * @return This object.
		 */
		public Builder typePropertyName(String value) {
			typePropertyName = reqnn("value", value);
			return this;
		}

		/**
		 * Use Java Introspector.
		 *
		 * <p>
		 * Using the built-in Java bean introspector will not pick up fields or non-standard getters/setters.
		 * <br>Most {@link Bean @Marshalled} annotations will be ignored.
		 *
		 * <h4 class='section'>Example:</h4>
		 * <p class='bjava'>
		 * 	<jc>// Create a serializer that only uses the built-in java bean introspector for finding properties.</jc>
		 * 	WriterSerializer <jv>serializer</jv> = JsonSerializer
		 * 		.<jsm>create</jsm>()
		 * 		.useJavaBeanIntrospector()
		 * 		.build();
		 * </p>
		 *
		 * @return This object.
		 */
		public Builder useJavaBeanIntrospector() {
			return useJavaBeanIntrospector(true);
		}

		/**
		 * Same as {@link #useJavaBeanIntrospector()} but allows you to explicitly specify the value.
		 *
		 * @param value The value for this setting.
		 * @return This object.
		 */
		public Builder useJavaBeanIntrospector(boolean value) {
			useJavaBeanIntrospector = value;
			return this;
		}
	}

	/*
	 * The default package pattern exclusion list.
	 * Any beans in packages in this list will not be considered beans.
	 */
	// @formatter:off
	private static final List<String> DEFAULT_NOTBEAN_PACKAGES = l(
		"java.lang",
		"java.lang.annotation",
		"java.lang.ref",
		"java.lang.reflect",
		"java.io",
		"java.net",
		"java.nio.*",
		"java.util.*"
	);
	// @formatter:on

	/*
	 * The default bean class exclusion list.
	 * Anything in this list will not be considered beans.
	 */
	// @formatter:off
	private static final List<ClassInfo> DEFAULT_NOTBEAN_CLASSES = l(
		info(Map.class),
		info(Collection.class),
		info(Reader.class),
		info(Writer.class),
		info(InputStream.class),
		info(OutputStream.class),
		info(Throwable.class)
	);
	// @formatter:on

	/** Default config.  All default settings. */
	public static final MarshallingContext DEFAULT = create().build();

	/** Default reusable unmodifiable session.  Can be used to avoid overhead of creating a session (for creating BeanMaps for example).*/
	public static final MarshallingSession DEFAULT_SESSION = DEFAULT.createSession().unmodifiable().build();

	/**
	 * Creates a new builder for this object.
	 *
	 * @return A new builder.
	 */
	public static Builder create() {
		return new Builder();
	}

	/** Runs the @BeanProp(required) check for a Map-to-bean conversion, adding the parse position when called from a parser. */
	private static <T> BeanMap<T> checkRequired(MarshallingSession bs, BeanMap<T> bm) {
		return MissingRequiredPropertyException.check(bs instanceof ParserSession ps ? ps : null, bm);
	}

	/**
	 * Checks if the specified class should be cached.
	 *
	 * <p>
	 * Generated classes (proxies, lambda expressions, etc.) shouldn't be cacheable to prevent
	 * needlessly filling up the cache.
	 *
	 * @param c The class to check.
	 * @return <jk>true</jk> if the class should be cached.
	 */
	private static boolean isCacheable(Class<?> c) {
		var n = c.getName();
		var x = n.charAt(n.length() - 1);  // All generated classes appear to end with digits.
		return !((x >= '0' && x <= '9') && (n.indexOf("$$") != -1 || n.startsWith("sun") || n.startsWith("com.sun") || n.indexOf("$Proxy") != -1));
	}

	private final NullableSupplier<WriterSerializer> beanToStringSerializer;
	private final NullableSupplier<BeanConfigContext> beanConfigContext;
	private final BeanRegistry beanRegistry;
	private final MarshallingSession defaultSession;
	private final ConfigurableConverter converter;
	private final BasicConverter basicConverter;
	private final boolean beanMapPutReturnsOldValue;
	private final boolean beansRequireDefaultConstructor;
	private final boolean beansRequireSerializable;
	private final boolean beansRequireSettersForGetters;
	private final boolean beansRequireSomeProperties;
	private final boolean findFluentSetters;
	private final boolean ignoreInvocationExceptionsOnGetters;
	private final boolean ignoreInvocationExceptionsOnSetters;
	private final boolean ignoreMissingSetters;
	private final boolean ignoreTransientFields;
	private final boolean ignoreUnknownBeanProperties;
	private final boolean ignoreUnknownEnumValues;
	private final boolean ignoreUnknownNullBeanProperties;
	private final boolean unsortedProperties;
	private final boolean recordComponentOrder;
	private final boolean useInterfaceProxies;
	private final boolean useJavaBeanIntrospector;
	private final boolean validateSchema;
	private final Class<? extends PropertyNamer> propertyNamer;
	private final ClassMeta<Object> cmObject;  // Reusable ClassMeta that represents general Objects.
	private final ClassMeta<String> cmString;  // Reusable ClassMeta that represents general Strings.
	private final HashKey hashKey;
	private final List<ClassInfo> beanDictionary;
	private final List<ClassInfo> notBeanClasses;
	private final List<Object> swaps;
	private final List<String> notBeanPackages;
	private final Locale locale;
	private final Cache<Class,ClassMeta> cmCache;
	private final MediaType mediaType;
	private final List<ObjectSwap<?,?>> objectSwaps;
	private final PropertyNamer propertyNamerBean;
	private final String typePropertyName;
	private final Set<String> notBeanPackageNames;
	private final List<String> notBeanPackagePrefixes;
	private final TimeZone timeZone;
	private final DurationFormat durationFormat;
	private final PeriodFormat periodFormat;
	private final CalendarFormat calendarFormat;
	private final DateFormat dateFormat;
	private final TemporalFormat temporalFormat;
	private final TimeZoneFormat timeZoneFormat;
	private final LocaleFormat localeFormat;
	private final BinaryFormat binaryFormat;
	private final EnumFormat enumFormat;
	private final UuidFormat uuidFormat;
	private final BitSetFormat bitSetFormat;
	private final BigNumberFormat bigNumberFormat;
	private final BooleanFormat booleanFormat;
	private final FloatFormat floatFormat;
	private final CurrencyFormat currencyFormat;
	private final ClassFormat classFormat;
	private final ClassLoader classLoader;
	private final Predicate<String> classNameGuard;
	private final Visibility beanClassVisibility;
	private final Visibility beanConstructorVisibility;
	private final Visibility beanFieldVisibility;
	private final Visibility beanMethodVisibility;
	private final BeanStore beanStore;
	private final String activeView;
	private final boolean defaultViewInclusion;

	/**
	 * Constructor.
	 *
	 * @param builder The builder for this object.
	 * 	<br>Cannot be <jk>null</jk>.
	 */
	public MarshallingContext(Builder builder) {
		super(builder);

		beanClassVisibility = builder.beanClassVisibility;
		beanConstructorVisibility = builder.beanConstructorVisibility;
		beanDictionary = u(cp(builder.beanDictionary));
		beanFieldVisibility = builder.beanFieldVisibility;
		beanMapPutReturnsOldValue = builder.beanMapPutReturnsOldValue;
		beanMethodVisibility = builder.beanMethodVisibility;
		beansRequireDefaultConstructor = builder.beansRequireDefaultConstructor;
		beansRequireSerializable = builder.beansRequireSerializable;
		beansRequireSettersForGetters = builder.beansRequireSettersForGetters;
		beansRequireSomeProperties = ! builder.disableBeansRequireSomeProperties;
		findFluentSetters = builder.findFluentSetters;
		hashKey = builder.hashKey();
		ignoreInvocationExceptionsOnGetters = builder.ignoreInvocationExceptionsOnGetters;
		ignoreInvocationExceptionsOnSetters = builder.ignoreInvocationExceptionsOnSetters;
		ignoreMissingSetters = ! builder.disableIgnoreMissingSetters;
		ignoreTransientFields = ! builder.disableIgnoreTransientFields;
		ignoreUnknownBeanProperties = builder.ignoreUnknownBeanProperties;
		ignoreUnknownEnumValues = builder.ignoreUnknownEnumValues;
		ignoreUnknownNullBeanProperties = ! builder.disableIgnoreUnknownNullBeanProperties;
		locale = o(builder.locale).orElse(Locale.getDefault());
		mediaType = builder.mediaType;
		notBeanPackages = u(new ArrayList<>(builder.notBeanPackages));
		propertyNamer = nn(builder.propertyNamer) ? builder.propertyNamer : BasicPropertyNamer.class;
		unsortedProperties = builder.unsortedProperties;
		recordComponentOrder = builder.recordComponentOrder;
		swaps = u(cp(builder.swaps));
		timeZone = builder.timeZone;
		durationFormat = builder.durationFormat;
		periodFormat = builder.periodFormat;
		calendarFormat = builder.calendarFormat;
		dateFormat = builder.dateFormat;
		temporalFormat = builder.temporalFormat;
		timeZoneFormat = builder.timeZoneFormat;
		localeFormat = builder.localeFormat;
		binaryFormat = builder.binaryFormat;
		enumFormat = builder.enumFormat;
		uuidFormat = builder.uuidFormat;
		bitSetFormat = builder.bitSetFormat;
		bigNumberFormat = builder.bigNumberFormat;
		booleanFormat = builder.booleanFormat;
		floatFormat = builder.floatFormat;
		currencyFormat = builder.currencyFormat;
		classFormat = builder.classFormat;
		classLoader = builder.classLoader;
		classNameGuard = builder.classNameGuard;
		typePropertyName = o(builder.typePropertyName).orElse("_type");
		useInterfaceProxies = ! builder.disableInterfaceProxies;
		useJavaBeanIntrospector = builder.useJavaBeanIntrospector;
		validateSchema = builder.validateSchema;
		beanStore = builder.beanStore;
		activeView = builder.activeView;
		defaultViewInclusion = ! builder.disableDefaultViewInclusion;

		var builderNotBeanClasses = new ArrayList<>(builder.notBeanClasses);
		notBeanClasses = builderNotBeanClasses.isEmpty() ? DEFAULT_NOTBEAN_CLASSES : Stream.concat(builderNotBeanClasses.stream(), DEFAULT_NOTBEAN_CLASSES.stream()).distinct().toList();

		List<String> notBeanPackagesList = notBeanPackages.isEmpty() ? DEFAULT_NOTBEAN_PACKAGES : Stream.concat(notBeanPackages.stream(), DEFAULT_NOTBEAN_PACKAGES.stream()).toList();
		LinkedHashSet<String> notBeanPackageNamesTemp = notBeanPackagesList.stream().filter(x -> ! x.endsWith(".*")).collect(Collectors.toCollection(LinkedHashSet::new));
		notBeanPackageNames = u(notBeanPackageNamesTemp);
		notBeanPackagePrefixes = notBeanPackagesList.stream().filter(x -> x.endsWith(".*")).map(x -> x.substring(0, x.length() - 2)).toList();

		propertyNamerBean = safe(()->propertyNamer.getDeclaredConstructor().newInstance());

		var objectSwapsList = new LinkedList<ObjectSwap<?,?>>();
		swaps.forEach(x -> {
			if (x instanceof ObjectSwap<?,?> x2) {
				objectSwapsList.add(x2);
			} else {
				var ci = info((Class<?>)x);
				if (ci.isAssignableTo(ObjectSwap.class))
					objectSwapsList.add(BeanInstantiator.of(ObjectSwap.class).type(ci).run());
				else if (ci.isAssignableTo(Surrogate.class))
					objectSwapsList.addAll(SurrogateSwap.findObjectSwaps(ci.inner(), this));
				else
					throw rex("Invalid class %s specified in MarshallingContext.swaps property.  Must be a subclass of ObjectSwap or Surrogate.", cn(ci.inner()));
			}
		});
		objectSwaps = u(objectSwapsList);
		converter = new ConfigurableConverter(classNameGuard, this);
		basicConverter = new BasicConverter(classNameGuard == null ? ClassFormat::isDefaultClassNameAllowed : classNameGuard);

		cmCache = Cache.<Class,ClassMeta>create().supplier(type -> new ClassMeta<>(type, this)).build();
		cmString = cmCache.get(String.class);
		cmObject = cmCache.get(Object.class);

		beanRegistry = new BeanRegistry(this, null, list());
		defaultSession = createSession().unmodifiable().build();
		beanToStringSerializer = memoize(() -> Json5Serializer.create().marshallingContext(this).build());
		beanConfigContext = memoize(this::buildBeanConfigContext);
	}

	/**
	 * Builds the {@link BeanConfigContext} snapshot exposed by {@link #getBeanConfigContext()}.
	 *
	 * Lifts the bean-modeling subset of this context's settings into a portable POJO that the bean-modeling
	 * runtime in {@code commons.bean} can consume without referencing any marshalling-aware types.
	 */
	private BeanConfigContext buildBeanConfigContext() {
		return BeanConfigContext.create()
			.beanClassVisibility(beanClassVisibility)
			.beanConstructorVisibility(beanConstructorVisibility)
			.beanFieldVisibility(beanFieldVisibility)
			.beanMethodVisibility(beanMethodVisibility)
			.beanMapPutReturnsOldValue(beanMapPutReturnsOldValue)
			.beansRequireDefaultConstructor(beansRequireDefaultConstructor)
			.beansRequireSerializable(beansRequireSerializable)
			.beansRequireSettersForGetters(beansRequireSettersForGetters)
			.beansRequireSomeProperties(beansRequireSomeProperties)
			.findFluentSetters(findFluentSetters)
			.ignoreInvocationExceptionsOnGetters(ignoreInvocationExceptionsOnGetters)
			.ignoreInvocationExceptionsOnSetters(ignoreInvocationExceptionsOnSetters)
			.ignoreMissingSetters(ignoreMissingSetters)
			.ignoreTransientFields(ignoreTransientFields)
			.ignoreUnknownBeanProperties(ignoreUnknownBeanProperties)
			.ignoreUnknownNullBeanProperties(ignoreUnknownNullBeanProperties)
			.unsortedProperties(unsortedProperties)
			.recordComponentOrder(recordComponentOrder)
			.useInterfaceProxies(useInterfaceProxies)
			.useJavaBeanIntrospector(useJavaBeanIntrospector)
			.propertyNamer(propertyNamerBean)
			.beanTypePropertyName(typePropertyName)
			.notBeanPackageNames(notBeanPackageNames)
			.notBeanPackagePrefixes(notBeanPackagePrefixes)
			.notBeanClasses(notBeanClasses.stream().map(ClassInfo::inner).toList())
			.beanStore(beanStore)
			.annotationProvider(getAnnotationProvider())
			.beanMetaInitializer(MarshalledBeanMetaInitializer.INSTANCE)
			.beanPropertyPostProcessor(MarshalledPropertyPostProcessor.INSTANCE)
			.build();
	}

	/**
	 * Converts the specified value to the specified class type.
	 *
	 * <p>
	 * This is a shortcut for the following code:  <c>createSession().build().convertToType(<jv>value</jv>, <jv>type</jv>);</c>
	 *
	 * @param <T> The class type to convert the value to.
	 * @param value The value to convert.
	 * 	<br>Can be <jk>null</jk> (returns <jk>null</jk>).
	 * @param type The class type to convert the value to.
	 * 	<br>Cannot be <jk>null</jk>.
	 * @throws InvalidDataConversionException If the specified value cannot be converted to the specified type.
	 * @return The converted value.
	 * @see MarshallingSession#convertToType(Object, Class)
	 */
	public final <T> T convertToType(Object value, Class<T> type) throws InvalidDataConversionException {
		return defaultSession.convertToType(value, type);
	}

	@Override /* Overridden from Context */
	public Builder copy() {
		return new Builder(this);
	}

	@Override /* Overridden from Context */
	public MarshallingSession.Builder<?> createSession() {
		return MarshallingSession.create(this);
	}

	/**
	 * Minimum bean class visibility.
	 *
	 * @see MarshallingContext.Builder#beanClassVisibility(Visibility)
	 * @return
	 * 	Classes are not considered beans unless they meet the minimum visibility requirements.
	 */
	public final Visibility getBeanClassVisibility() { return beanClassVisibility; }

	/**
	 * Minimum bean constructor visibility.
	 *
	 * @see MarshallingContext.Builder#beanConstructorVisibility(Visibility)
	 * @return
	 * 	Only look for constructors with this specified minimum visibility.
	 */
	public final Visibility getBeanConstructorVisibility() { return beanConstructorVisibility; }

	/**
	 * The bean store used for factory-based instantiation.
	 *
	 * @see MarshallingContext.Builder#beanStore(BeanStore)
	 * @return The bean store, or <jk>null</jk> if none configured.
	 */
	public final BeanStore getBeanStore() { return beanStore; }

	/**
	 * Bean dictionary.
	 *
	 * @see MarshallingContext.Builder#beanDictionary()
	 * @return
	 * 	The list of classes that make up the bean dictionary in this bean context.
	 * 	<br>Never <jk>null</jk>.
	 * 	<br>List is unmodifiable.
	 */
	public final List<ClassInfo> getBeanDictionary() { return beanDictionary; }

	/**
	 * Returns the {@link BeanConfigContext} snapshot for this marshalling context.
	 *
	 * <p>
	 * The snapshot lifts the bean-modeling subset of this context's settings into a portable POJO that the
	 * bean-modeling runtime in {@code commons.bean} can consume without referencing any marshalling-aware types.
	 * It is computed lazily on first access and cached for the lifetime of this context.
	 *
	 * <p>
	 * Mutating the returned snapshot's settings (via {@link BeanConfigContext#copy()} and a fresh build) does not
	 * affect this marshalling context.
	 *
	 * @return The bean-modeling configuration snapshot.  Never <jk>null</jk>.
	 */
	public final BeanConfigContext getBeanConfigContext() { return beanConfigContext.get(); }

	/**
	 * Minimum bean field visibility.
	 *
	 *
	 * @see MarshallingContext.Builder#beanFieldVisibility(Visibility)
	 * @return
	 * 	Only look for bean fields with this specified minimum visibility.
	 */
	public final Visibility getBeanFieldVisibility() { return beanFieldVisibility; }

	/**
	 * Returns the converter for this context.
	 *
	 * @return The converter.
	 */
	public final ConfigurableConverter getConverter() { return converter; }

	/**
	 * Returns the context-independent converter for this context.
	 *
	 * <p>
	 * Performs the same conversions as {@link BasicConverter#INSTANCE}, with the
	 * {@link Builder#classNameGuard(Predicate) class-name guard} of this context applied
	 * (the built-in default guard when none is set).
	 *
	 * @return The converter.
	 */
	public final BasicConverter getBasicConverter() { return basicConverter; }

	/**
	 * Fallback for an ObjectSwap-conversion whose swap-class doesn't bridge to the input, but where the input
	 * is already a {@link Map} matching the target's own Map shape -- copies its entries into a new instance
	 * of the target type rather than dropping the value as {@code null}.
	 *
	 * @param toMeta The target type.
	 * @param in The input value.
	 * @return A new map instance of the target type populated with the input's entries, or <jk>null</jk> if
	 * 	the target isn't Map-shaped or the input isn't a {@link Map}.
	 */
	private static Object copyMapEntries(ClassMeta<?> toMeta, Object in) {
		if (! (toMeta.isMap() && in instanceof Map<?,?> in2))
			return null;
		var result = (Map<Object,Object>) (toMeta.canCreateNewInstance() ? toMeta.newInstance() : new LinkedHashMap<>());
		result.putAll(in2);
		return result;
	}

	/**
	 * Implements {@link ConversionFinder} to provide all MarshallingContext-specific type conversions that cannot
	 * be expressed in {@link BasicConverter} (which has no dependency on {@code juneau-marshall}).
	 *
	 * <p>
	 * Conversions are resolved in this priority order:
	 * <ol>
	 * 	<li>ObjectSwap-based conversions (highest priority)
	 * 	<li>Iso8601 date/time formatting and parsing
	 * 	<li>Epoch-millis to date/time
	 * 	<li>Map/Bean/Collection/Array to String via serializer
	 * 	<li>String/CharSequence to Array, Map, Collection via JSON parsing
	 * 	<li>Map to Bean and String to Bean via BeanMap
	 * 	<li>Calendar/Date specialized copies
	 * 	<li>InputStream and Reader construction
	 * </ol>
	 *
	 * @param inType The input type class.
	 * @param outType The output type class.
	 * @return A matching {@link Conversion}, or {@code null} if none applies.
	 */
	@Override
	@SuppressWarnings({
		"java:S6541", // Brain Method: conversion dispatch inherently requires handling many type pairs in one place
		"null" // `builder` is guarded by `nn(builder)` before access; Eclipse doesn't recognise `nn()` as a null-check function.
	})
	public Conversion<?,?> findConversion(Class<?> inType, Class<?> outType) {
		var toMeta = getClassMeta(outType);
		var fromMeta = getClassMeta(inType);

		// --- ObjectSwap conversions (must come first) ---
		for (var swap : objectSwaps) {
			var nc = swap.getNormalClass().inner();
			var fc = swap.getSwapClass().inner();
			// Unswap: input is swap class (or convertible to it), output is normal class
			if (nc.isAssignableFrom(outType) && (fc.isAssignableFrom(inType) || Map.class.isAssignableFrom(inType) || Number.class.isAssignableFrom(inType))) {
				return (in, memberOf, session, args) -> {
					try {
						var bs = marshallingSession(session);
						var resolvedSwap = bs != null ? toMeta.getSwap(bs) : null;
						var activeSwap = (ObjectSwap<Object,Object>) or(resolvedSwap, swap);
						var swapClass = activeSwap.getSwapClass().inner();
						// Direct match
						if (swapClass.isInstance(in))
							return activeSwap.unswap(bs, in, toMeta);
						// Intermediate Map conversion
						if (Map.class.isAssignableFrom(swapClass) && in instanceof Map)
							return activeSwap.unswap(bs, converter.to(in, memberOf, bs, swapClass), toMeta);
						// Intermediate Number conversion
						if (Number.class.isAssignableFrom(swapClass) && in instanceof Number)
							return activeSwap.unswap(bs, converter.to(in, memberOf, bs, swapClass), toMeta);
						// The swap's own swap-class is shaped like neither Map nor Number, so it doesn't apply to
						// this input -- but if the input is already a Map matching toMeta's own Map shape, copy
						// its entries directly rather than dropping the value.
						return copyMapEntries(toMeta, in);
					} catch (Exception e) {
						throw rex(e);
					}
				};
			}
			// Swap: input is normal class, output is swap class
			if (nc.isAssignableFrom(inType) && fc.isAssignableFrom(outType)) {
				return (in, memberOf, session, args) -> {
					try {
						var bs = marshallingSession(session);
						return ((ObjectSwap<Object,Object>) swap).swap(bs, in);
					} catch (Exception e) {
						throw rex(e);
					}
				};
			}
		}

		// --- Inline/auto-detected swaps from ClassMeta (e.g. AutoNumberSwap, AutoObjectSwap) ---
		// These are swaps found on the class itself (via swap() methods, toXxx() patterns, etc.)
		// and not registered in the objectSwaps list.
		var toSwap = toMeta.getSwap(null);
		if (toSwap != null) {
			// Use boxed version of swap class to handle primitive swap types (e.g. toInt() → int.class → Integer.class)
			var fcBoxed = info(toSwap.getSwapClass().inner()).getWrapperIfPrimitive().inner();
			if (fcBoxed.isAssignableFrom(inType) || Map.class.isAssignableFrom(inType) || Number.class.isAssignableFrom(inType)) {
				return (in, memberOf, session, args) -> {
					try {
					var bs = marshallingSession(session);
					var activeSwap = (ObjectSwap<Object,Object>) toMeta.getSwap(bs);
						if (activeSwap == null) return null;
						// Use boxed swap class to handle primitive return types (e.g. int.class → Integer.class)
						var swapClass = info(activeSwap.getSwapClass().inner()).getWrapperIfPrimitive().inner();
						if (swapClass.isInstance(in))
							return activeSwap.unswap(bs, in, toMeta);
						if (Map.class.isAssignableFrom(swapClass) && in instanceof Map)
							return activeSwap.unswap(bs, converter.to(in, memberOf, bs, swapClass), toMeta);
						if (Number.class.isAssignableFrom(swapClass) && in instanceof Number)
							return activeSwap.unswap(bs, converter.to(in, memberOf, bs, swapClass), toMeta);
						// See the analogous fallback in the objectSwaps loop above.
						return copyMapEntries(toMeta, in);
					} catch (Exception e) {
						throw rex(e);
					}
				};
			}
		}
		var fromSwap = fromMeta.getSwap(null);
		if (fromSwap != null) {
			var fcBoxed = info(fromSwap.getSwapClass().inner()).getWrapperIfPrimitive().inner();
			if (fcBoxed.isAssignableFrom(outType) || outType == Object.class) {
				return (in, memberOf, session, args) -> {
					try {
					var bs = marshallingSession(session);
					var activeSwap = (ObjectSwap<Object,Object>) fromMeta.getSwap(bs);
						if (activeSwap == null) return null;
						return activeSwap.swap(bs, in);
					} catch (Exception e) {
						throw rex(e);
					}
				};
			}
		}

		// --- Date/time → CharSequence via Iso8601Utils (Gap 5) ---
		if (CharSequence.class.isAssignableFrom(outType) && (fromMeta.isDateOrCalendarOrTemporal() || fromMeta.isDuration()))
			return (in, memberOf, session, args) -> Iso8601Utils.format(in, fromMeta, sessionTimeZone(session));

		// --- CharSequence → date/time via Iso8601Utils (Gap 6) ---
		if (CharSequence.class.isAssignableFrom(inType) && (toMeta.isDateOrCalendarOrTemporal() || toMeta.isDuration()))
			return (in, memberOf, session, args) -> Iso8601Utils.parse(in.toString(), toMeta, sessionTimeZone(session));

		// --- Number → date/time via epoch millis (Gap 7) ---
		if (Number.class.isAssignableFrom(inType) && toMeta.isDateOrCalendarOrTemporal())
			return (in, memberOf, session, args) -> Iso8601Utils.fromEpochMillis(((Number)in).longValue(), toMeta, sessionTimeZone(session));

		// --- Map/Bean/Collection/Array/Optional → String via serializer (Gap 14) ---
		if (outType == String.class) {
			// byte[] → String must come before isCollectionOrArrayOrOptional since byte[] is an array type
			if (byte[].class == inType)
				return (in, memberOf, session, args) -> new String((byte[]) in, StandardCharsets.UTF_8);
			if (fromMeta.isMapOrBean() || fromMeta.isCollectionOrArrayOrOptional()) {
				return (in, memberOf, session, args) -> {
					try {
						var ws = getBeanToStringSerializer();
						return ws != null ? ws.write(in) : in.toString();
					} catch (Exception e) {
						throw rex(e);
					}
				};
			}
			if (Class.class == inType)
				return (in, memberOf, session, args) -> ((Class<?>) in).getName();
		}

		// --- CharSequence → Array via JSON parsing (Gap 10) ---
		// Excludes byte[] since that is handled by BasicConverter.findSpecialConversion (getBytes(UTF_8)).
		if (CharSequence.class.isAssignableFrom(inType) && outType.isArray() && outType != byte[].class) {
			return (in, memberOf, session, args) -> {
				try {
					var bs = beanSessionOrDefault(session);
					var str = in.toString();
					Json5List list;
					if (startsWith(str, '['))
						list = Json5List.ofString(str).setBeanSession(bs);
					else
						list = new Json5List((Object[]) splita(str)).setBeanSession(bs);
					return bs.convertToType(list, outType);
				} catch (Exception e) {
					throw rex(e);
				}
			};
		}

		// --- CharSequence → Map via JSON parsing (Gap 11) ---
		if (CharSequence.class.isAssignableFrom(inType) && Map.class.isAssignableFrom(outType) && !toMeta.canCreateNewInstanceFromString(null)) {
			return (in, memberOf, session, args) -> {
				try {
					var bs = beanSessionOrDefault(session);
					var m = Json5Map.ofString(in.toString());
					m.setBeanSession(bs);
					return bs.convertToType(m, outType);
				} catch (Exception e) {
					throw rex(e);
				}
			};
		}

		// --- Collection/Array → Collection with session-aware element conversion ---
		// When the target is an abstract collection type (List, Collection), uses JsonList instead of ArrayList
		// to preserve the session-aware default behavior from the original convertToCollectionType.
		if ((Collection.class.isAssignableFrom(inType) || inType.isArray()) && Collection.class.isAssignableFrom(outType)) {
			return (in, memberOf, session, args) -> {
				// Treat Object.class as "no element type" (untyped/raw, needs no element conversion).
				var elemType = args.length > 0 && args[0] != Object.class ? (Class<?>) args[0] : null;
				if (elemType == null && !inType.isArray() && outType.isAssignableFrom(in.getClass()))
					return in;
				var bs = beanSessionOrDefault(session);
				Collection<Object> result;
				if (outType.isAssignableFrom(JsonList.class)) {
					result = new JsonList(bs);  // Use JsonList for abstract types (List, Collection, Iterable)
				} else {
					result = newCollection(outType);
				}
				if (in instanceof Collection<?> col2) {
					for (var elem : col2)
						result.add(elemType != null ? converter.to(elem, memberOf, session, elemType) : elem);
				} else {
					var len = Array.getLength(in);
					for (var i = 0; i < len; i++) {
						var elem = Array.get(in, i);
						result.add(elemType != null ? converter.to(elem, memberOf, session, elemType) : elem);
					}
				}
				return result;
			};
		}

		// --- Map → Collection (wraps map as single element, preserving old convertToCollectionType behavior) ---
		if (Map.class.isAssignableFrom(inType) && Collection.class.isAssignableFrom(outType)) {
			return (in, memberOf, session, args) -> {
				var bs = beanSessionOrDefault(session);
				Collection<Object> result;
				if (outType.isAssignableFrom(JsonList.class)) {
					result = new JsonList(bs);
				} else {
					result = newCollection(outType);
				}
				var elemType = args.length > 0 && args[0] != Object.class ? (Class<?>) args[0] : null;
				result.add(elemType != null ? converter.to(in, memberOf, session, elemType) : in);
				return result;
			};
		}

		// --- CharSequence → Collection via JSON parsing (Gap 12) ---
		if (CharSequence.class.isAssignableFrom(inType) && Collection.class.isAssignableFrom(outType)) {
			return (in, memberOf, session, args) -> {
				try {
					var bs = beanSessionOrDefault(session);
					var str = in.toString();
					if (!isProbablyJsonArray(str, false))
						throw rex("Cannot convert string to %s: %s", outType.getName(), str);
					var elemType = args.length > 0 ? args[0] : null;
					var l2 = Json5List.ofString(str).setBeanSession(bs);
					var result = newCollection(outType);
					l2.forEach(x -> result.add(elemType != null && x != null ? converter.to(x, elemType) : x));
					return result;
				} catch (Exception e) {
					throw rex(e);
				}
			};
		}

		// --- Map → Bean via BeanMap/BuilderSwap/BeanRegistry (Gap 17) ---
		if (Map.class.isAssignableFrom(inType) && toMeta.isBean()) {
			return (in, memberOf, session, args) -> {
				try {
					var bs = beanSessionOrDefault(session);
					var m2 = (Map<?,?>) in;
					var builder = (BuilderSwap<Object,Object>) toMeta.getBuilderSwap(bs);
					if (m2 instanceof MarshalledMap mm && builder == null) {
						var typeName = mm.getString(bs.getBeanTypePropertyName(toMeta));
						if (nn(typeName)) {
							var cm = toMeta.getBeanRegistry().getClassMeta(typeName);
							if (nn(cm) && toMeta.isAssignableFrom(cm.inner()))
								return mm.cast(cm);
						}
					}
					if (nn(builder)) {
						var created = builder.create(bs, toMeta);
						if (created != null) {
							var bm = bs.toBeanMap(created);
							bm.load(m2);
							return builder.build(bs, checkRequired(bs, bm).getBean(), toMeta);
						}
					}
					return checkRequired(bs, bs.newBeanMap(toMeta.inner()).load(m2)).getBean();
				} catch (Exception e) {
					var mrpe = MissingRequiredPropertyException.find(e);
					throw nn(mrpe) ? mrpe : rex(e);
				}
			};
		}

		// --- CharSequence → URL (URL(String) is deprecated in Java 20+, use URI.create().toURL() instead) ---
		if (CharSequence.class.isAssignableFrom(inType) && outType == URL.class)
			return (in, memberOf, session, args) -> {
				try {
					return new URI(in.toString()).toURL();
				} catch (Exception e) {
					throw rex(e);
				}
			};

		// --- CharSequence → Bean via BeanMap (Gap 21) ---
		if (CharSequence.class.isAssignableFrom(inType) && toMeta.isBean()) {
			return (in, memberOf, session, args) -> {
				try {
					var bs = beanSessionOrDefault(session);
					return BeanMapLoader.load(bs.newBeanMap(toMeta.inner()), in.toString()).getBean();
				} catch (Exception e) {
					throw rex(e);
				}
			};
		}

		// --- Calendar/Date specialized conversions (Gap 19) ---
		if (toMeta.isCalendar()) {
			if (Calendar.class.isAssignableFrom(inType))
				return (in, memberOf, session, args) -> {
					var c = (Calendar) in;
					var c2 = new GregorianCalendar(c.getTimeZone());
					c2.setTime(c.getTime());
					return c2;
				};
			if (Date.class.isAssignableFrom(inType))
				return (in, memberOf, session, args) -> {
					var c2 = new GregorianCalendar(TimeZone.getDefault());
					c2.setTime((Date) in);
					return c2;
				};
			if (Temporal.class.isAssignableFrom(inType))
				return (in, memberOf, session, args) -> {
					var temporal = (Temporal) in;
					Instant instant;
					try {
					instant = Instant.from(temporal);
					} catch (@SuppressWarnings("unused") DateTimeException e) {
					// LocalDateTime lacks offset info - interpret using session/system timezone
					var tz = sessionTimeZone(session);
					var zoneId = tz != null ? tz.toZoneId() : ZoneId.systemDefault();
					instant = LocalDateTime.from(temporal).atZone(zoneId).toInstant();
				}
				return Iso8601Utils.fromEpochMillis(instant.toEpochMilli(), toMeta, sessionTimeZone(session));
				};
		}
		if (toMeta.isDate() && outType == Date.class) {
			if (Calendar.class.isAssignableFrom(inType))
				return (in, memberOf, session, args) -> ((Calendar) in).getTime();
			if (Temporal.class.isAssignableFrom(inType))
				return (in, memberOf, session, args) -> {
					var temporal = (Temporal) in;
					Instant instant;
					try {
					instant = Instant.from(temporal);
					} catch (@SuppressWarnings("unused") DateTimeException e) {
					// LocalDateTime lacks offset info - interpret using session/system timezone
					var tz = sessionTimeZone(session);
					var zoneId = tz != null ? tz.toZoneId() : ZoneId.systemDefault();
					instant = LocalDateTime.from(temporal).atZone(zoneId).toInstant();
				}
				return Date.from(instant);
				};
		}

		// --- byte[]/CharSequence → InputStream (Gap 18) ---
		if (InputStream.class.isAssignableFrom(outType)) {
			if (byte[].class == inType)
				return (in, memberOf, session, args) -> { var b = (byte[]) in; return new ByteArrayInputStream(b, 0, b.length); };
			if (CharSequence.class.isAssignableFrom(inType))
				return (in, memberOf, session, args) -> { var b = in.toString().getBytes(); return new ByteArrayInputStream(b, 0, b.length); };
		}

		// --- byte[]/CharSequence → Reader (Gap 18) ---
		if (Reader.class.isAssignableFrom(outType)) {
			if (byte[].class == inType)
				return (in, memberOf, session, args) -> new StringReader(new String((byte[]) in));
			if (CharSequence.class.isAssignableFrom(inType))
				return (in, memberOf, session, args) -> new StringReader(in.toString());
		}

		// --- CharSequence → Enum using ClassMeta (respects ignoreUnknownEnumValues) (Gap 13) ---
		if (CharSequence.class.isAssignableFrom(inType) && outType.isEnum()) {
			return (in, memberOf, session, args) -> {
				try {
					return toMeta.newInstanceFromString(memberOf, in.toString());
				} catch (Exception e) {
					throw rex(e);
				}
			};
		}

		// --- CharSequence → CharSequence subtype via ClassMeta (Gap 15) ---
		if (CharSequence.class.isAssignableFrom(inType) && toMeta.isCharSequence() && outType != String.class && toMeta.canCreateNewInstanceFromString(null)) {
			return (in, memberOf, session, args) -> {
				try {
					return toMeta.newInstanceFromString(memberOf, in.toString());
				} catch (Exception e) {
					throw rex(e);
				}
			};
		}

		// --- Array → CharSequence subtype via serializer (Gap 15) ---
		if (inType.isArray() && toMeta.isCharSequence() && outType != String.class && toMeta.canCreateNewInstanceFromString(null)) {
			return (in, memberOf, session, args) -> {
				try {
					var ws = getBeanToStringSerializer();
					var str = ws != null ? ws.write(in) : in.toString();
					return toMeta.newInstanceFromString(memberOf, str);
				} catch (Exception e) {
					throw rex(e);
				}
			};
		}

		// --- Enum → T via toString() (allows Enum→Boolean, Enum→Number, etc.) ---
		// Excludes Enum→Enum (handled by BasicConverter) and Enum→String (handled by BasicConverter/CharSequence path).
		if (inType.isEnum() && !outType.isEnum() && !CharSequence.class.isAssignableFrom(outType)) {
			return (in, memberOf, session, args) -> converter.to(in.toString(), memberOf, session, outType, args);
		}

		// --- Object → Boolean via toString() (lenient: any non-"true" string is false) ---
		// Excludes CharSequence types (handled by BasicConverter), primitives (handled by CachingConverter nullDefault),
		// and types that BasicConverter already handles (e.g. via toBoolean() instance method).
		if ((outType == Boolean.class || outType == boolean.class) && !CharSequence.class.isAssignableFrom(inType) && !Number.class.isAssignableFrom(inType) && inType != boolean.class && inType != Boolean.class && !BasicConverter.INSTANCE.canConvert(inType, Boolean.class)) {
			return (in, memberOf, session, args) -> converter.to(in.toString(), memberOf, session, Boolean.class);
		}

	// --- Object → Bean via toString() + BeanMap.load() (fallback for bean-compatible types) ---
	// Replicates the old convertToMemberType fallback for beans (newBeanMap + load + getBean).
	// Excludes cases where input is already assignable to output (handled by MarshallingSession isInstance shortcut).
		if (toMeta.isBean() && !Map.class.isAssignableFrom(inType) && !CharSequence.class.isAssignableFrom(inType)
				&& !outType.isAssignableFrom(inType)) {
			return (in, memberOf, session, args) -> {
				try {
					var bs = beanSessionOrDefault(session);
					return BeanMapLoader.load(bs.newBeanMap(toMeta.inner()), in.toString()).getBean();
				} catch (Exception e) {
					throw rex(e);
				}
			};
		}

		return null;
	}

	private static TimeZone sessionTimeZone(ConverterSession session) {
		return session == null ? null : session.get(TimeZone.class).orElse(null);
	}

	private static MarshallingSession marshallingSession(ConverterSession session) {
		return session instanceof MarshallingSession session2 ? session2 : null;
	}

	private MarshallingSession beanSessionOrDefault(ConverterSession session) {
		return session instanceof MarshallingSession session2 ? session2 : defaultSession;
	}

	private static Collection<Object> newCollection(Class<?> outType) {
		if (outType == List.class || outType == Collection.class || outType == Iterable.class || outType == AbstractList.class)
			return l();
		if (outType == Set.class || outType == LinkedHashSet.class || outType == AbstractSet.class)
			return new LinkedHashSet<>();
		if (outType == SortedSet.class || outType == NavigableSet.class || outType == TreeSet.class)
			return new TreeSet<>();
		try {
			return (Collection<Object>) outType.getDeclaredConstructor().newInstance();
		} catch (@SuppressWarnings("unused") Exception e) {
			return l();
		}
	}

	/**
	 * Returns the {@link BeanMeta} class for the specified class.
	 *
	 * @param <T> The class type to get the meta-data on.
	 * @param c The class to get the meta-data on.
	 * 	<br>Cannot be <jk>null</jk>.
	 * @return
	 * 	The {@link BeanMeta} for the specified class, or <jk>null</jk> if the class is not a bean per the settings on
	 * 	this context.
	 */
	public final <T> BeanMeta<T> getBeanMeta(Class<T> c) {
		reqnn("c", c);
		return getClassMeta(c).getBeanMeta();
	}

	/**
	 * Minimum bean method visibility.
	 *
	 * @see MarshallingContext.Builder#beanMethodVisibility(Visibility)
	 * @return
	 * 	Only look for bean methods with this specified minimum visibility.
	 */
	public final Visibility getBeanMethodVisibility() { return beanMethodVisibility; }


	/**
	 * Bean type property name.
	 *
	 * @see MarshallingContext.Builder#typePropertyName(String)
	 * @return
	 * The name of the bean property used to store the dictionary name of a bean type so that the parser knows the data type to reconstruct.
	 */
	public final String getBeanTypePropertyName() { return typePropertyName; }

	/**
	 * Construct a {@code ClassMeta} wrapper around a {@link Class} object.
	 *
	 * @param <T> The class type being wrapped.
	 * @param type The class to resolve.
	 * 	<br>Cannot be <jk>null</jk>.
	 * @return
	 * 	If the class is not an array, returns a cached {@link ClassMeta} object.
	 * 	Otherwise, returns a new {@link ClassMeta} object every time.
	 */
	public final <T> ClassMeta<T> getClassMeta(Class<T> type) {
		// Non-cacheable classes (proxies, generated classes) should not be cached
		if (! isCacheable(type))
			return new ClassMeta<>(type, this);
		return cmCache.get(type);
	}

	/**
	 * Used to resolve <c>ClassMetas</c> of type <c>Collection</c> and <c>Map</c> that have
	 * <c>ClassMeta</c> values that themselves could be collections or maps.
	 *
	 * <p>
	 * <c>Collection</c> meta objects are assumed to be followed by zero or one meta objects indicating the element type.
	 *
	 * <p>
	 * <c>Map</c> meta objects are assumed to be followed by zero or two meta objects indicating the key and value types.
	 *
	 * <p>
	 * The array can be arbitrarily long to indicate arbitrarily complex data structures.
	 *
	 * <h4 class='section'>Examples:</h4>
	 * <ul>
	 * 	<li><code>getClassMeta(String.<jk>class</jk>);</code> - A normal type.
	 * 	<li><code>getClassMeta(List.<jk>class</jk>);</code> - A list containing objects.
	 * 	<li><code>getClassMeta(List.<jk>class</jk>, String.<jk>class</jk>);</code> - A list containing strings.
	 * 	<li><code>getClassMeta(LinkedList.<jk>class</jk>, String.<jk>class</jk>);</code> - A linked-list containing
	 * 		strings.
	 * 	<li><code>getClassMeta(LinkedList.<jk>class</jk>, LinkedList.<jk>class</jk>, String.<jk>class</jk>);</code> -
	 * 		A linked-list containing linked-lists of strings.
	 * 	<li><code>getClassMeta(Map.<jk>class</jk>);</code> - A map containing object keys/values.
	 * 	<li><code>getClassMeta(Map.<jk>class</jk>, String.<jk>class</jk>, String.<jk>class</jk>);</code> - A map
	 * 		containing string keys/values.
	 * 	<li><code>getClassMeta(Map.<jk>class</jk>, String.<jk>class</jk>, List.<jk>class</jk>, MyBean.<jk>class</jk>);</code> -
	 * 		A map containing string keys and values of lists containing beans.
	 * </ul>
	 *
	 * @param <T>
	 * 	The class to resolve.
	 * @param type
	 * 	The class to resolve.
	 * 	<br>Can be any of the following: {@link ClassMeta}, {@link ClassInfo}, {@link Class}, {@link ParameterizedType}, {@link GenericArrayType}
	 * 	<br>Can be <jk>null</jk> (returns <jk>null</jk>).
	 * @param args
	 * 	The type arguments of the class if it's a collection or map.
	 * 	<br>Can be any of the following: {@link ClassMeta}, {@link ClassInfo}, {@link Class}, {@link ParameterizedType}, {@link GenericArrayType}
	 * 	<br>Ignored if the main type is not a map or collection.
	 * @return The resolved class meta, or <jk>null</jk> if the type was <jk>null</jk>.
	 */
	public final <T> ClassMeta<T> getClassMeta(Type type, Type...args) {
		if (type == null)
			return null;
		ClassMeta<T> cm = null;
		if (type instanceof Class type2)
			cm = getClassMeta(type2);
		else
			cm = resolveClassMeta(type, null);
		if (args.length == 0)
			return cm;
		var cma = new ClassMeta<?>[args.length + 1];
		cma[0] = cm;
		for (var i = 0; i < length(args); i++) {
			var arg = (Type)Array.get(args, i);
			if (arg instanceof Class arg2)
				cma[i + 1] = getClassMeta(arg2);
			else
				cma[i + 1] = resolveClassMeta(arg, null);
		}
		return (ClassMeta<T>)getTypedClassMeta(cma, 0);
	}

	/**
	 * Returns the {@link ClassMeta} for the object's class, unwrapping recognized proxies first.
	 *
	 * <p>
	 * Same contract as {@link MarshallingSession#getClassMetaForObject(Object, ClassMeta)}:
	 * {@link org.apache.juneau.commons.utils.ClassUtils#getProxyFor(Object)} if non-<jk>null</jk>,
	 * else {@code o.getClass()}. Used by object-tools and other context callers; parsers do not
	 * call this method.
	 *
	 * @param <T> The class of the object being passed in.
	 * @param o The object to find the class type for.
	 * 	<br>Cannot be <jk>null</jk>.
	 * @return The ClassMeta object.
	 */
	public final <T> ClassMeta<T> getClassMetaForObject(T o) {
		reqnn("o", o);
		var unwrapped = getProxyFor(o);
		Class<?> k = unwrapped != null ? unwrapped : o.getClass();
		return (ClassMeta<T>)getClassMeta(k);
	}

	/**
	 * Locale.
	 *
	 * @see MarshallingContext.Builder#locale(Locale)
	 * @return
	 * 	The default locale for serializer and parser sessions.
	 */
	public final Locale getDefaultLocale() { return locale; }

	/**
	 * Media type.
	 *
	 * @see MarshallingContext.Builder#mediaType(MediaType)
	 * @return
	 * 	The default media type value for serializer and parser sessions.
	 * 	<br>Can be <jk>null</jk> if no default media type has been configured.
	 */
	public final MediaType getDefaultMediaType() { return mediaType; }

	/**
	 * Time zone.
	 *
	 * @see MarshallingContext.Builder#timeZone(TimeZone)
	 * @return
	 * 	The default timezone for serializer and parser sessions.
	 * 	<br>Can be <jk>null</jk> if no default time zone has been configured.
	 */
	public final TimeZone getDefaultTimeZone() { return timeZone; }

	/**
	 * Bean package exclusions.
	 *
	 * @see MarshallingContext.Builder#notBeanPackages(String...)
	 * @return
	 * 	The set of fully-qualified package names to exclude from being classified as beans.
	 * 	<br>Never <jk>null</jk>.
	 * 	<br>Set is unmodifiable.
	 * 	<br>Backed by a {@link LinkedHashSet} to preserve insertion order.
	 */
	public final Set<String> getNotBeanPackagesNames() { return notBeanPackageNames; }

	/**
	 * Bean property namer.
	 *
	 * @see MarshallingContext.Builder#propertyNamer(Class)
	 * @return
	 * 	The interface used to calculate bean property names.
	 */
	public final PropertyNamer getPropertyNamer() { return propertyNamerBean; }

	@Override /* Overridden from Context */
	public MarshallingSession getSession() { return defaultSession; }

	/**
	 * Java object swaps.
	 *
	 * @see MarshallingContext.Builder#swaps(Class...)
	 * @return
	 * 	The list POJO swaps defined.
	 * 	<br>Never <jk>null</jk>.
	 * 	<br>List is unmodifiable.
	 */
	public final List<ObjectSwap<?,?>> getSwaps() { return objectSwaps; }

	/**
	 * Returns <jk>true</jk> if the specified bean context shares the same cache as this bean context.
	 *
	 * <p>
	 * Useful for testing purposes.
	 *
	 * @param bc The bean context to compare to.
	 * 	<br>Cannot be <jk>null</jk>.
	 * @return <jk>true</jk> if the bean contexts have equivalent settings and thus share caches.
	 */
	public final boolean hasSameCache(MarshallingContext bc) {
		reqnn("bc", bc);
		return bc.getCmCache() == this.getCmCache();
	}

	/**
	 * BeanMap.put() returns old property value.
	 *
	 * @see MarshallingContext.Builder#beanMapPutReturnsOldValue()
	 * @return
	 * 	<jk>true</jk> if the {@link BeanMap#put(String,Object) BeanMap.put()} method will return old property values.
	 * 	<br>Otherwise, it returns <jk>null</jk>.
	 */
	public final boolean isBeanMapPutReturnsOldValue() { return beanMapPutReturnsOldValue; }

	/**
	 * Beans require no-arg constructors.
	 *
	 * @see MarshallingContext.Builder#beansRequireDefaultConstructor()
	 * @return
	 * 	<jk>true</jk> if a Java class must implement a default no-arg constructor to be considered a bean.
	 * 	<br>Otherwise, the bean will be serialized as a string using the {@link Object#toString()} method.
	 */
	public final boolean isBeansRequireDefaultConstructor() { return beansRequireDefaultConstructor; }

	/**
	 * Beans require Serializable interface.
	 *
	 * @see MarshallingContext.Builder#beansRequireSerializable()
	 * @return
	 * 	<jk>true</jk> if a Java class must implement the {@link Serializable} interface to be considered a bean.
	 * 	<br>Otherwise, the bean will be serialized as a string using the {@link Object#toString()} method.
	 */
	public final boolean isBeansRequireSerializable() { return beansRequireSerializable; }

	/**
	 * Beans require setters for getters.
	 *
	 * @see MarshallingContext.Builder#beansRequireSettersForGetters()
	 * @return
	 * 	<jk>true</jk> if only getters that have equivalent setters will be considered as properties on a bean.
	 * 	<br>Otherwise, they are ignored.
	 */
	public final boolean isBeansRequireSettersForGetters() { return beansRequireSettersForGetters; }

	/**
	 * Beans require at least one property.
	 *
	 * @see MarshallingContext.Builder#disableBeansRequireSomeProperties()
	 * @return
	 * 	<jk>true</jk> if a Java class doesn't need to contain at least 1 property to be considered a bean.
	 * 	<br>Otherwise, the bean is serialized as a string using the {@link Object#toString()} method.
	 */
	public final boolean isBeansRequireSomeProperties() { return beansRequireSomeProperties; }

	/**
	 * Find fluent setters.
	 *
	 * <h4 class='section'>Description:</h4>
	 *
	 * @see MarshallingContext.Builder#findFluentSetters()
	 * @return
	 * 	<jk>true</jk> if fluent setters are detected on beans.
	 */
	public final boolean isFindFluentSetters() { return findFluentSetters; }

	/**
	 * Ignore invocation errors on getters.
	 *
	 * @see MarshallingContext.Builder#ignoreInvocationExceptionsOnGetters()
	 * @return
	 * 	<jk>true</jk> if errors thrown when calling bean getter methods are silently ignored.
	 */
	public final boolean isIgnoreInvocationExceptionsOnGetters() { return ignoreInvocationExceptionsOnGetters; }

	/**
	 * Ignore invocation errors on setters.
	 *
	 * @see MarshallingContext.Builder#ignoreInvocationExceptionsOnSetters()
	 * @return
	 * 	<jk>true</jk> if errors thrown when calling bean setter methods are silently ignored.
	 */
	public final boolean isIgnoreInvocationExceptionsOnSetters() { return ignoreInvocationExceptionsOnSetters; }

	/**
	 * Silently ignore missing setters.
	 *
	 * @see MarshallingContext.Builder#disableIgnoreMissingSetters()
	 * @return
	 * 	<jk>true</jk> if trying to set a value on a bean property without a setter should throw a {@link BeanRuntimeException}.
	 */
	public final boolean isIgnoreMissingSetters() { return ignoreMissingSetters; }

	/**
	 * Ignore unknown properties.
	 *
	 * @see MarshallingContext.Builder#ignoreUnknownBeanProperties()
	 * @return
	 * 	<jk>true</jk> if trying to set a value on a non-existent bean property is silently ignored.
	 * 	<br>Otherwise, a {@code RuntimeException} is thrown.
	 */
	public final boolean isIgnoreUnknownBeanProperties() { return ignoreUnknownBeanProperties; }

	/**
	 * Schema validation mode.
	 *
	 * @see MarshallingContext.Builder#validateSchema()
	 * @return
	 * 	<jk>true</jk> if bean property values should be validated against their {@code @Schema}-declared constraints
	 * 	during parsing and serialization.
	 * @since 10.0.0
	 */
	public final boolean isValidateSchema() { return validateSchema; }

	/**
	 * Ignore unknown enum values.
	 *
	 * @see MarshallingContext.Builder#ignoreUnknownEnumValues()
	 * @return
	 * 	<jk>true</jk> if unknown enum values should be set as <jk>null</jk> instead of throwing an exception.
	 */
	public final boolean isIgnoreUnknownEnumValues() { return ignoreUnknownEnumValues; }

	/**
	 * Ignore unknown properties with null values.
	 *
	 * @see MarshallingContext.Builder#disableIgnoreUnknownNullBeanProperties()
	 * @return
	 * 	<jk>true</jk> if trying to set a <jk>null</jk> value on a non-existent bean property should throw a {@link BeanRuntimeException}.
	 */
	public final boolean isIgnoreUnknownNullBeanProperties() { return ignoreUnknownNullBeanProperties; }

	/**
	 * Returns whether bean properties are unsorted (i.e. in declaration order rather than alphabetical).
	 *
	 * @see MarshallingContext.Builder#unsortedProperties()
	 * @return
	 * 	<jk>true</jk> if bean properties are in declaration order; <jk>false</jk> (the default) means alphabetical order.
	 */
	public final boolean isUnsortedProperties() { return unsortedProperties; }

	/**
	 * Returns whether {@link Record} beans use record component order.
	 *
	 * @see MarshallingContext.Builder#recordComponentOrder()
	 * @return <jk>true</jk> if record properties are in component order regardless of {@link #isUnsortedProperties()}.
	 */
	public final boolean isRecordComponentOrder() { return recordComponentOrder; }

	/**
	 * Use interface proxies.
	 *
	 * @see MarshallingContext.Builder#disableInterfaceProxies()
	 * @return
	 * 	<jk>true</jk> if interfaces will be instantiated as proxy classes through the use of an
	 * 	{@link InvocationHandler} if there is no other way of instantiating them.
	 */
	public final boolean isUseInterfaceProxies() { return useInterfaceProxies; }

	/**
	 * Use Java Introspector.
	 *
	 * @see MarshallingContext.Builder#useJavaBeanIntrospector()
	 * @return
	 * 	<jk>true</jk> if the built-in Java bean introspector should be used for bean introspection.
	 */
	public final boolean isUseJavaBeanIntrospector() { return useJavaBeanIntrospector; }

	/**
	 * Creates a new {@link BeanMap} object (a modifiable {@link Map}) of the given class with uninitialized
	 * property values.
	 *
	 * <p>
	 * This is a shortcut for the following code:  <c>createSession().build().newBeanMap(<jv>_class</jv>);</c>
	 *
	 * <h4 class='section'>Example:</h4>
	 * <p class='bjava'>
	 * 	<jc>// Construct a new bean map wrapped around a new Person object</jc>
	 * 	BeanMap&lt;Person&gt; <jv>beanMap</jv> = MarshallingContext.<jsf>DEFAULT</jsf>.newBeanMap(Person.<jk>class</jk>);
	 * </p>
	 *
	 * @param <T> The class of the object being wrapped.
	 * @param c The name of the class to create a new instance of.
	 * 	<br>Cannot be <jk>null</jk>.
	 * @return A new instance of the class, or <jk>null</jk> if the class is not a bean.
	 * @see MarshallingSession#newBeanMap(Class)
	 */
	public <T> BeanMap<T> newBeanMap(Class<T> c) {
		reqnn("c", c);
		return defaultSession.newBeanMap(c);
	}

	/**
	 * Wraps an object inside a {@link BeanMap} object (a modifiable {@link Map}).
	 *
	 * <p>
	 * This is a shortcut for the following code:  <c>createSession().build().toBeanMap(<jv>object</jv>);</c>
	 *
	 * <h4 class='section'>Example:</h4>
	 * <p class='bjava'>
	 * 	<jc>// Construct a bean map around a bean instance</jc>
	 * 	BeanMap&lt;Person&gt; <jv>beanMap</jv> = MarshallingContext.<jsf>DEFAULT</jsf>.toBeanMap(<jk>new</jk> Person());
	 * </p>
	 *
	 * @param <T> The class of the object being wrapped.
	 * @param object The object to wrap in a map interface.
	 * 	<br>Cannot be <jk>null</jk>.
	 * @return The wrapped object.
	 * @see MarshallingSession#toBeanMap(Object)
	 */
	public <T> BeanMap<T> toBeanMap(T object) {
		reqnn("object", object);
		return defaultSession.toBeanMap(object);
	}

	/**
	 * Returns the lookup table for resolving bean types by name.
	 *
	 * @return The lookup table for resolving bean types by name.
	 */
	protected final BeanRegistry getBeanRegistry() { return beanRegistry; }

	/**
	 * Returns the serializer to use for serializing beans when using the {@link MarshallingSession#convertToType(Object, Class)}
	 * and related methods.
	 *
	 * @return The serializer.  May be <jk>null</jk> if all initialization has occurred.
	 */
	protected WriterSerializer getBeanToStringSerializer() {
		return beanToStringSerializer.get();
	}

	/**
	 * Class metadata cache.
	 *
	 * @return The class metadata cache.
	 */
	protected final Cache<Class,ClassMeta> getCmCache() { return cmCache; }


	/**
	 * Hash key.
	 *
	 * @return The hash key.
	 */
	protected final HashKey getHashKey() { return hashKey; }

	/**
	 * Locale.
	 *
	 * @return The locale.
	 */
	protected final Locale getLocale() { return locale; }

	/**
	 * The default active view for sessions created from this context.
	 *
	 * <p>
	 * Returns the view name set via {@link Builder#activeView(String)}, or <jk>null</jk> if no default
	 * active view has been configured (all properties visible).
	 *
	 * @return The default active view, or <jk>null</jk>.
	 * @since 10.0.0
	 */
	public final String getActiveView() { return activeView; }

	/**
	 * Default-view-inclusion policy.
	 *
	 * <p>
	 * Returns <jk>true</jk> (the default) when untagged properties — those carrying no
	 * {@link MarshalledProp#view()} declaration — are included under every active view.
	 * Returns <jk>false</jk> when {@link Builder#disableDefaultViewInclusion()} has been called,
	 * in which case untagged properties are excluded when any active view is in effect.
	 *
	 * @return <jk>true</jk> if untagged properties are included under every active view.
	 * @since 10.0.0
	 */
	public final boolean isDefaultViewInclusion() { return defaultViewInclusion; }

	/**
	 * Media type.
	 *
	 * @return The media type, or <jk>null</jk> if no default media type has been configured.
	 */
	protected final MediaType getMediaType() { return mediaType; }

	/**
	 * Bean class exclusions.
	 *
	 * @see MarshallingContext.Builder#notBeanClasses(ClassInfo...)
	 * @return
	 * 	The list of classes that are explicitly not beans.
	 * 	<br>Never <jk>null</jk>.
	 * 	<br>List is unmodifiable.
	 */
	protected final List<ClassInfo> getNotBeanClasses() { return notBeanClasses; }

	/**
	 * Time zone.
	 *
	 * @return The time zone, or <jk>null</jk> if no default time zone has been configured.
	 */
	protected final TimeZone getTimeZone() { return timeZone; }

	/**
	 * Duration wire format.
	 *
	 * @return The duration wire format.
	 */
	public final DurationFormat getDurationFormat() { return durationFormat; }

	/**
	 * Period wire format.
	 *
	 * @return The period wire format.
	 */
	public final PeriodFormat getPeriodFormat() { return periodFormat; }

	/**
	 * Calendar wire format.
	 *
	 * @return The calendar wire format.
	 */
	public final CalendarFormat getCalendarFormat() { return calendarFormat; }

	/**
	 * Date wire format.
	 *
	 * @return The date wire format.
	 */
	public final DateFormat getDateFormat() { return dateFormat; }

	/**
	 * Temporal wire format.
	 *
	 * @return The temporal wire format.
	 */
	public final TemporalFormat getTemporalFormat() { return temporalFormat; }

	/**
	 * Time-zone wire format.
	 *
	 * @return The time-zone wire format.
	 */
	public final TimeZoneFormat getTimeZoneFormat() { return timeZoneFormat; }

	/**
	 * Locale wire format.
	 *
	 * @return The locale wire format.
	 */
	public final LocaleFormat getLocaleFormat() { return localeFormat; }

	/**
	 * Binary wire format.
	 *
	 * @return The binary wire format.
	 */
	public final BinaryFormat getBinaryFormat() { return binaryFormat; }

	/**
	 * Enum wire format.
	 *
	 * @return The enum wire format.
	 */
	public final EnumFormat getEnumFormat() { return enumFormat; }

	/**
	 * UUID wire format.
	 *
	 * @return The UUID wire format.
	 */
	public final UuidFormat getUuidFormat() { return uuidFormat; }

	/**
	 * BitSet wire format.
	 *
	 * @return The BitSet wire format.
	 */
	public final BitSetFormat getBitSetFormat() { return bitSetFormat; }

	/**
	 * Big-number wire format.
	 *
	 * @return The big-number wire format.
	 */
	public final BigNumberFormat getBigNumberFormat() { return bigNumberFormat; }

	/**
	 * Boolean wire format.
	 *
	 * @return The boolean wire format.
	 */
	public final BooleanFormat getBooleanFormat() { return booleanFormat; }

	/**
	 * Float / Double non-finite wire format.
	 *
	 * @return The float wire format.
	 */
	public final FloatFormat getFloatFormat() { return floatFormat; }

	/**
	 * Currency wire format.
	 *
	 * @return The currency wire format.
	 */
	public final CurrencyFormat getCurrencyFormat() { return currencyFormat; }

	/**
	 * Class wire format.
	 *
	 * @return The class wire format.
	 */
	public final ClassFormat getClassFormat() { return classFormat; }

	/**
	 * Session classloader.
	 *
	 * <p>
	 * Returns the classloader explicitly configured via {@link Builder#classLoader(ClassLoader)}, or
	 * <jk>null</jk> if none was set (callers should fall back to the thread-context classloader).
	 *
	 * @return The session classloader, or <jk>null</jk> if not set.
	 */
	public final ClassLoader getClassLoader() { return classLoader; }

	/**
	 * Class-name guard.
	 *
	 * @see Builder#classNameGuard(Predicate)
	 * @return The class-name guard, or <jk>null</jk> if the built-in default guard applies.
	 */
	public final Predicate<String> getClassNameGuard() { return classNameGuard; }

	/**
	 * Returns whether the specified class name may be resolved to a {@link Class} by this context.
	 *
	 * @param name The candidate class name.
	 * @return <jk>true</jk> if the guard permits the name, or, when no guard is set, the built-in default guard permits it.
	 */
	public final boolean isClassNameAllowed(String name) {
		return classNameGuard == null ? ClassFormat.isDefaultClassNameAllowed(name) : classNameGuard.test(name);
	}

	/**
	 * Ignore transient fields.
	 *
	 * @see MarshallingContext.Builder#disableIgnoreTransientFields()
	 * @return
	 * 	<jk>true</jk> if fields and methods marked as transient should not be ignored.
	 */
	protected final boolean isIgnoreTransientFields() { return ignoreTransientFields; }

	/**
	 * Returns a reusable {@link ClassMeta} representation for the class <c>Object</c>.
	 *
	 * <p>
	 * This <c>ClassMeta</c> is often used to represent "any object type" when an object type is not known.
	 *
	 * <p>
	 * This method is identical to calling <code>getClassMeta(Object.<jk>class</jk>)</code> but uses a cached copy to
	 * avoid a hashmap lookup.
	 *
	 * @return The {@link ClassMeta} object associated with the <c>Object</c> class.
	 */
	protected final ClassMeta<Object> object() {
		return cmObject;
	}

	//-----------------------------------------------------------------------------------------------------------------
	// BeanTypeResolver implementation — bridges the marshalling-side ClassMeta resolution into the bean-modeling
	// SPI seam that BeanPropertyMeta.Builder.validate() consumes.
	//-----------------------------------------------------------------------------------------------------------------

	@Override /* Overridden from BeanTypeResolver */
	public BeanInfo<?> resolveType(AnnotationInfo<BeanProp> lastBeanProp, ClassInfo type, TypeVariables typeVarImpls) {
		return resolveClassMeta(lastBeanProp, type, typeVarImpls);
	}

	@Override /* Overridden from BeanTypeResolver */
	public BeanInfo<?> objectType() {
		return cmObject;
	}

	@Override /* Overridden from Context */
	protected FluentMap<String,Object> properties() {
		return super.properties()
			.a("beanClassVisibility", beanClassVisibility)
			.a("beanConstructorVisibility", beanConstructorVisibility)
			.a("beanDictionary", beanDictionary)
			.a("beanFieldVisibility", beanFieldVisibility)
			.a("beanMethodVisibility", beanMethodVisibility)
			.a("beansRequireDefaultConstructor", beansRequireDefaultConstructor)
			.a("beansRequireSerializable", beansRequireSerializable)
			.a("beansRequireSettersForGetters", beansRequireSettersForGetters)
			.a("beansRequireSomeProperties", beansRequireSomeProperties)
			.a("id", System.identityHashCode(this))
			.a("ignoreInvocationExceptionsOnGetters", ignoreInvocationExceptionsOnGetters)
			.a("ignoreInvocationExceptionsOnSetters", ignoreInvocationExceptionsOnSetters)
			.a("ignoreTransientFields", ignoreTransientFields)
			.a("ignoreUnknownBeanProperties", ignoreUnknownBeanProperties)
			.a("ignoreUnknownNullBeanProperties", ignoreUnknownNullBeanProperties)
			.a("notBeanClasses", notBeanClasses)
			.a("notBeanPackageNames", notBeanPackageNames)
			.a("notBeanPackagePrefixes", notBeanPackagePrefixes)
			.a("unsortedProperties", unsortedProperties)
			.a("recordComponentOrder", recordComponentOrder)
			.a("swaps", swaps)
			.a("durationFormat", durationFormat)
			.a("periodFormat", periodFormat)
			.a("calendarFormat", calendarFormat)
			.a("dateFormat", dateFormat)
			.a("temporalFormat", temporalFormat)
			.a("timeZoneFormat", timeZoneFormat)
			.a("localeFormat", localeFormat)
			.a("binaryFormat", binaryFormat)
			.a("enumFormat", enumFormat)
			.a("uuidFormat", uuidFormat)
			.a("bitSetFormat", bitSetFormat)
			.a("bigNumberFormat", bigNumberFormat)
			.a("booleanFormat", booleanFormat)
			.a("floatFormat", floatFormat)
			.a("currencyFormat", currencyFormat)
			.a("classFormat", classFormat)
			.a("classLoader", classLoader)
			.a("classNameGuard", classNameGuard)
			.a("useInterfaceProxies", useInterfaceProxies)
			.a("useJavaBeanIntrospector", useJavaBeanIntrospector)
			.a("validateSchema", validateSchema);
	}

	/**
	 * Used for determining the class type on a method or field where a {@code @BeanProp} annotation may be present.
	 *
	 * @param <T> The class type we're wrapping.
	 * @param p The property annotation info on the type if there is one.
	 * 	<br>Can be <jk>null</jk> (the class type is resolved from <c>ci</c> alone, with no <ja>@BeanProp</ja>-based narrowing).
	 * @param ci The class info for the type.
	 * @param typeVarImpls
	 * 	Contains known resolved type parameters on the specified class so that we can result
	 * 	{@code ParameterizedTypes} and {@code TypeVariables}.
	 * 	Can be <jk>null</jk> if the information is not known.
	 * @return The new {@code ClassMeta} object wrapped around the type.
	 */
	protected final <T> ClassMeta<T> resolveClassMeta(AnnotationInfo<BeanProp> p, ClassInfo ci, TypeVariables typeVarImpls) {
		var cm = resolveClassMeta(ci, typeVarImpls);
		var cm2 = cm;

		if (nn(p)) {
			var beanp = p.inner();

			if (isNotVoid(beanp.type()))
				cm2 = resolveClassMeta(beanp.type(), typeVarImpls);

			if (cm2.isMap()) {
				var pParams = (beanp.params().length == 0 ? a(Object.class, Object.class) : beanp.params());
				if (pParams.length != 2)
					throw rex("Invalid number of parameters specified for Map (must be 2): %s", pParams.length);
				var keyType = resolveType(pParams[0], cm2.getKeyType(), cm.getKeyType());
				var valueType = resolveType(pParams[1], cm2.getValueType(), cm.getValueType());
				if (keyType.isObject() && valueType.isObject())
					return cm2;
				return new ClassMeta<>(cm2, keyType, valueType, null);
			}

			if (cm2.isCollection() || cm2.isOptional()) {
				var pParams = (beanp.params().length == 0 ? a(Object.class) : beanp.params());
				if (pParams.length != 1) {
					String typeName;
					if (cm2.isCollection()) {
						typeName = "Collection";
					} else if (cm2.isOptional()) {
						typeName = "Optional";
					} else {
						typeName = "Array";
					}
					throw rex("Invalid number of parameters specified for %2$s (must be 1): %1$s", pParams.length, typeName);
				}
				var elementType = resolveType(pParams[0], cm2.getElementType(), cm.getElementType());
				if (elementType.isObject())
					return cm2;
				return new ClassMeta<>(cm2, null, null, elementType);
			}

			// Handle @BeanProp(elementType=) for BeanSupplier, BeanConsumer, BeanChannel, and Stream properties.
			if (isNotVoid(beanp.elementType()) && (cm2.isIterable() || cm2.isStream())) {
				var elementType = resolveClassMeta(beanp.elementType(), typeVarImpls);
				if (! elementType.isObject())
					return new ClassMeta<>(cm2, null, null, elementType);
			}

			return cm2;
		}

		return cm;
	}

	/**
	 * Returns a reusable {@link ClassMeta} representation for the class <c>String</c>.
	 *
	 * <p>
	 * This <c>ClassMeta</c> is often used to represent key types in maps.
	 *
	 * <p>
	 * This method is identical to calling <code>getClassMeta(String.<jk>class</jk>)</code> but uses a cached copy to
	 * avoid a hashmap lookup.
	 *
	 * @return The {@link ClassMeta} object associated with the <c>String</c> class.
	 */
	protected final ClassMeta<String> string() {
		return cmString;
	}

	/**
	 * Finds the type parameters for a parameterized type.
	 *
	 * @param o The generic type.
	 * @param c The raw class.
	 * @return The array of {@link ClassMeta} for each type parameter, or an empty array if parameters cannot be resolved.
	 */
	final ClassMeta[] findParameters(Type o, Class c) {
		if (o == null)
			o = c;

		// Loop until we find a ParameterizedType
		if (! (o instanceof ParameterizedType)) {
			while (nn(c)) {
				o = c.getGenericSuperclass();
				if (!(o instanceof ParameterizedType))
					o = Arrays.stream(c.getGenericInterfaces()).filter(t -> t instanceof ParameterizedType).findFirst().orElse(null);
				if (o instanceof ParameterizedType)
					break;
				c = c.getSuperclass();
			}
		}

		if (o instanceof ParameterizedType o2 && neq(o2.getRawType(), Enum.class)) {
			var l = new LinkedList<ClassMeta<?>>();
			for (var pt2 : o2.getActualTypeArguments()) {
				if (pt2 instanceof WildcardType || pt2 instanceof TypeVariable)
					return new ClassMeta[0];
				l.add(resolveClassMeta(pt2, null));
			}
			if (l.isEmpty())
				return new ClassMeta[0];
			return l.toArray(new ClassMeta[l.size()]);
		}

		return new ClassMeta[0];
	}

	final ClassMeta resolveClassMeta(Type o, TypeVariables typeVars) {
		if (o == null)
			return null;

		if (o instanceof ClassMeta<?> o2) {

			// This classmeta could have been created by a different context.
			// Need to re-resolve it to pick up ObjectSwaps and stuff on this context.
			if (o2.getMarshallingContext() == this)
				return o2;
			if (o2.isMap())
				return getClassMeta(o2.inner(), o2.getKeyType(), o2.getValueType());
			if (o2.isCollection() || o2.isOptional())
				return getClassMeta(o2.inner(), o2.getElementType());
			return getClassMeta(o2.inner());
		}

		// Handle ClassInfo by extracting the underlying Type
		if (o instanceof ClassInfo o2) {
			return resolveClassMeta(o2.innerType(), typeVars);
		}

		var c = TypeVariables.resolve(o, typeVars);

		// This can happen when trying to resolve the "E getFirst()" method on LinkedList, whose type is a TypeVariable
		// These should just resolve to Object.
		if (c == null)
			return object();

		var rawType = getClassMeta(c);

		// If this is a Map or Collection, and the parameter types aren't part
		// of the class definition itself (e.g. class AddressBook extends List<Person>),
		// then we need to figure out the parameters.
		if (rawType.isMap() || rawType.isCollection() || rawType.isOptional()) {
			var params = findParameters(o, c);
			if (params.length == 0)
				return rawType;
			if (rawType.isMap()) {
				if (params.length != 2 || (params[0].isObject() && params[1].isObject()))
					return rawType;
				return new ClassMeta(rawType, params[0], params[1], null);
			}
			if (rawType.isCollection() || rawType.isOptional()) {
				if (params.length != 1 || params[0].isObject())
					return rawType;
				return new ClassMeta(rawType, null, null, params[0]);
			}
		}

		if (rawType.isArray() && o instanceof GenericArrayType o2) {
			var elementType = resolveClassMeta(o2.getGenericComponentType(), typeVars);
			return new ClassMeta(rawType, null, null, elementType);
		}

		return rawType;
	}

	/*
	 * Resolves the 'genericized' class meta at the specified position in the ClassMeta array.
	 */
	private ClassMeta<?> getTypedClassMeta(ClassMeta<?>[] c, int pos) {
		var cm = c[pos++];
		if (cm.isCollection() || cm.isOptional()) {
			var ce = c.length == pos ? object() : getTypedClassMeta(c, pos);
			return (ce.isObject() ? cm : new ClassMeta(cm, null, null, ce));
		} else if (cm.isMap()) {
			var ck = c.length == pos ? object() : c[pos++];
			var cv = c.length == pos ? object() : getTypedClassMeta(c, pos);
			return (ck.isObject() && cv.isObject() ? cm : new ClassMeta(cm, ck, cv, null));
		}
		return cm;
	}


	private ClassMeta<?> resolveType(Type...t) {
		for (var tt : t) {
			if (nn(tt)) {
				var cm = getClassMeta(tt);
				if (tt != cmObject)
					return cm;
			}
		}
		return cmObject;
	}
}
