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

import static org.apache.juneau.commons.reflect.ReflectionUtils.*;
import static org.apache.juneau.commons.utils.CollectionUtils.*;
import static org.apache.juneau.commons.utils.Shorts.*;
import static org.apache.juneau.commons.utils.SystemUtils.*;
import static org.apache.juneau.commons.utils.ThrowableUtils.*;

import java.lang.annotation.*;
import java.lang.reflect.*;
import java.util.*;
import java.util.function.*;

import org.apache.juneau.commons.bean.*;
import org.apache.juneau.commons.collections.*;
import org.apache.juneau.commons.reflect.*;
import org.apache.juneau.commons.svl.*;
import org.apache.juneau.commons.utils.*;
import org.apache.juneau.marshall.avro.*;
import org.apache.juneau.marshall.bson.*;
import org.apache.juneau.marshall.cbor.*;
import org.apache.juneau.marshall.csv.*;
import org.apache.juneau.marshall.hjson.*;
import org.apache.juneau.marshall.hocon.*;
import org.apache.juneau.marshall.html.*;
import org.apache.juneau.marshall.ini.*;
import org.apache.juneau.marshall.ion.*;
import org.apache.juneau.marshall.javaprops.*;
import org.apache.juneau.marshall.jcs.*;
import org.apache.juneau.marshall.json.*;
import org.apache.juneau.marshall.jsonl.*;
import org.apache.juneau.marshall.jsonschema.*;
import org.apache.juneau.marshall.markdown.*;
import org.apache.juneau.marshall.msgpack.*;
import org.apache.juneau.marshall.oapi.*;
import org.apache.juneau.marshall.parquet.*;
import org.apache.juneau.marshall.parser.*;
import org.apache.juneau.marshall.plaintext.*;
import org.apache.juneau.marshall.prototext.*;
import org.apache.juneau.marshall.serializer.*;
import org.apache.juneau.marshall.smile.*;
import org.apache.juneau.marshall.soap.*;
import org.apache.juneau.marshall.toml.*;
import org.apache.juneau.marshall.uon.*;
import org.apache.juneau.marshall.urlencoding.*;
import org.apache.juneau.marshall.xml.*;
import org.apache.juneau.marshall.yaml.*;

/**
 * Base class for all Context beans.
 *
 * <p>
 * Context beans follow the convention of having the following parts:
 * <ul>
 * 	<li>A {@link Builder} class for configuring the context bean.
 * 	<ul>
 * 		<li>This bean is non-thread-safe and meant for one-time use.
 * 	</ul>
 * 	<li>A {@link Context#Context(Builder)} constructor that takes in a builder object.
 * 	<ul>
 * 		<li>This bean is thread-safe and cacheable/reusable.
 * 	</ul>
 * 	<li>A {@link ContextSession} class for doing work.
 * 	<ul>
 * 		<li>This bean is non-thread-safe and meant for one-time use.
 * 	</ul>
 * </ul>
 *
 * <h2 class='section'>Notes:</h2><ul>
 * 	<li class='note'>This class is thread safe and reusable.
 * </ul>
 *
 */
@SuppressWarnings({
	"java:S1192", // Duplicated literals (argument/property names) read more clearly inline than as constants
	"java:S1452", // Builder<?> is returned by copyOrNull() because callers only need the base builder and the concrete SELF type is unknown.
	"java:S3740", // Raw Builder types in reflection-based context creation; parameterization is not possible at call sites
	"rawtypes", // Raw Builder is used by createBuilder(), the Context(Builder) constructor, copy() and the constructor cache because the builder subtype is only known reflectively.
	"unchecked" // Casts of the reflectively-resolved Class to Class<? extends Context> and of innerBuild() to T are guaranteed by the builder/context type pairing.
})
public abstract class Context {

	/**
	 * Builder class.
	 */
	@SuppressWarnings({
		"java:S119" // 'SELF' (CRTP self-type) is intentional and clearer than a single-letter name.
	})
	public abstract static class Builder<SELF extends Builder<SELF>> {

		/**
		 * Returns this object cast to the self (CRTP) type.
		 *
		 * @return This object.
		 */
		protected final SELF self() {
			return (SELF)this;
		}


		private boolean debug;
		private final AnnotationWorkList applied = AnnotationWorkList.create();
		private Cache<HashKey,? extends Context> cache;
		private Class<? extends Context> type;
		private Context impl;
		private final List<Annotation> annotations;
		private final List<Object> builders = list();

		/**
		 * Constructor.
		 * Default settings.
		 */
		protected Builder() {
			debug = env("Context.debug", false);
			annotations = list();
			registerBuilders(this);

			// By default, the type being created should be the class declaring the builder.
			var dc = getClass().getDeclaringClass();
			if (Context.class.isAssignableFrom(dc))
				type((Class<? extends Context>)dc);
		}

		/**
		 * Copy constructor.
		 *
		 * @param copyFrom The builder to copy from.
		 * 	<br>Cannot be <jk>null</jk>.
		 */
		protected Builder(Builder<?> copyFrom) {
			reqnn("copyFrom", copyFrom);
			annotations = cp(copyFrom.annotations);
			debug = copyFrom.debug;
			type = copyFrom.type;
			// Intentionally not copied: a prebuilt impl would bypass changes made to the copy, and the cache is per-builder.
			cache = null;
			impl = null;
			registerBuilders(this);
		}

		/**
		 * Copy constructor.
		 *
		 * @param copyFrom The bean to copy from.
		 * 	<br>Cannot be <jk>null</jk>.
		 */
		protected Builder(Context copyFrom) {
			reqnn("copyFrom", copyFrom);
			annotations = cp(copyFrom.annotations);
			debug = copyFrom.debug;
			type = copyFrom.getClass();
			// Intentionally not copied: a prebuilt impl would bypass changes made to the copy, and the cache is per-builder.
			cache = null;
			impl = null;
			registerBuilders(this);
		}

		/**
		 * Defines annotations to apply to specific classes and methods.
		 *
		 * <p>
		 * Allows you to dynamically apply Juneau annotations typically applied directly to classes and methods.
		 * Useful in cases where you want to use the functionality of the annotation on beans and bean properties but
		 * do not have access to the code to do so.
		 *
		 * <p>
		 * As a rule, any Juneau annotation with an <l>on()</l> method can be used with this setting.
		 *
		 * <p>
		 * The following example shows the equivalent methods for applying the {@link Marshalled @Marshalled} annotation:
		 * <p class='bjava'>
		 * 	<jc>// Class with explicit annotation.</jc>
		 * 	<ja>@Marshalled</ja>(properties=<js>"street,city,state"</js>)
		 * 	<jk>public class</jk> A {...}
		 *
		 * 	<jc>// Class with annotation applied via @MarshalledConfig</jc>
		 * 	<jk>public class</jk> B {...}
		 *
		 * 	<jc>// Java REST method with @MarshalledConfig annotation.</jc>
		 * 	<ja>@RestGet</ja>(...)
		 * 	<ja>@Marshalled</ja>(on=<js>"B"</js>, properties=<js>"street,city,state"</js>)
		 * 	<jk>public void</jk> doFoo() {...}
		 * </p>
		 *
		 * <p>
		 * In general, the underlying framework uses this method when it finds dynamically applied annotations on
		 * config annotations.  However, concrete implementations of annotations are also provided that can be passed
		 * directly into builder classes like so:
		 * <p class='bjava'>
		 * 	<jc>// Create a concrete @Marshalled annotation.</jc>
		 * 	<ja>Marshalled</ja> <jv>annotation</jv> = MarshalledAnnotation.<jsm>create</jsm>(B.<jk>class</jk>).properties(<js>"street,city,state"</js>).build();
		 *
		 * 	<jc>// Apply it to a serializer.</jc>
		 * 	WriterSerializer <jv>serializer</jv> = JsonSerializer.<jsm>create</jsm>().annotations(<jv>annotation</jv>).build();
		 *
		 * 	<jc>// Serialize a bean with the dynamically applied annotation.</jc>
		 * 	String <jv>json</jv> = <jv>serializer</jv>.write(<jk>new</jk> B());
		 * </p>
		 *
		 * <p>
		 * The following is the list of annotations builders provided that can be constructed
		 * and passed into the builder class:
		 * <ul class='javatreec'>
		 * 	<li class='ja'>{@link MarshalledAnnotation}
		 * 	<li class='ja'>{@link BeanCtorAnnotation}
		 * 	<li class='ja'>{@link BeanIgnoreAnnotation}
		 * 	<li class='ja'>{@link MarshalledIgnoreAnnotation}
		 * 	<li class='ja'>{@link BeanPropAnnotation}
		 * 	<li class='ja'>{@link MarshalledPropAnnotation}
		 * 	<li class='ja'>{@link ExampleAnnotation}
		 * 	<li class='ja'>{@link NamePropertyAnnotation}
		 * 	<li class='ja'>{@link ParentPropertyAnnotation}
		 * 	<li class='ja'>{@link SwapAnnotation}
		 * 	<li class='ja'>{@link UriAnnotation}
		 * 	<li class='ja'>{@link CsvAnnotation}
		 * 	<li class='ja'>{@link HtmlAnnotation}
		 * 	<li class='ja'>{@link JsonAnnotation}
		 * 	<li class='ja'>{@link SchemaAnnotation}
		 * 	<li class='ja'>{@link MsgPackAnnotation}
		 * 	<li class='ja'>{@link OpenApiAnnotation}
		 * 	<li class='ja'>{@link PlainTextAnnotation}
		 * 	<li class='ja'>{@link SoapXmlAnnotation}
		 * 	<li class='ja'>{@link UonAnnotation}
		 * 	<li class='ja'>{@link UrlEncodingAnnotation}
		 * 	<li class='ja'>{@link XmlAnnotation}
		 * </ul>
		 *
		 * <p>
		 * The syntax for the <l>on()</l> pattern match parameter depends on whether it applies to a class, method, field, or constructor.
		 * The valid pattern matches are:
		 * <ul class='spaced-list'>
		 *  <li>Classes:
		 * 		<ul>
		 * 			<li>Fully qualified:
		 * 				<ul>
		 * 					<li><js>"com.foo.MyClass"</js>
		 * 				</ul>
		 * 			<li>Fully qualified inner class:
		 * 				<ul>
		 * 					<li><js>"com.foo.MyClass$Inner1$Inner2"</js>
		 * 				</ul>
		 * 			<li>Simple:
		 * 				<ul>
		 * 					<li><js>"MyClass"</js>
		 * 				</ul>
		 * 			<li>Simple inner:
		 * 				<ul>
		 * 					<li><js>"MyClass$Inner1$Inner2"</js>
		 * 					<li><js>"Inner1$Inner2"</js>
		 * 					<li><js>"Inner2"</js>
		 * 				</ul>
		 * 		</ul>
		 * 	<li>Methods:
		 * 		<ul>
		 * 			<li>Fully qualified with args:
		 * 				<ul>
		 * 					<li><js>"com.foo.MyClass.myMethod(String,int)"</js>
		 * 					<li><js>"com.foo.MyClass.myMethod(java.lang.String,int)"</js>
		 * 					<li><js>"com.foo.MyClass.myMethod()"</js>
		 * 				</ul>
		 * 			<li>Fully qualified:
		 * 				<ul>
		 * 					<li><js>"com.foo.MyClass.myMethod"</js>
		 * 				</ul>
		 * 			<li>Simple with args:
		 * 				<ul>
		 * 					<li><js>"MyClass.myMethod(String,int)"</js>
		 * 					<li><js>"MyClass.myMethod(java.lang.String,int)"</js>
		 * 					<li><js>"MyClass.myMethod()"</js>
		 * 				</ul>
		 * 			<li>Simple:
		 * 				<ul>
		 * 					<li><js>"MyClass.myMethod"</js>
		 * 				</ul>
		 * 			<li>Simple inner class:
		 * 				<ul>
		 * 					<li><js>"MyClass$Inner1$Inner2.myMethod"</js>
		 * 					<li><js>"Inner1$Inner2.myMethod"</js>
		 * 					<li><js>"Inner2.myMethod"</js>
		 * 				</ul>
		 * 		</ul>
		 * 	<li>Fields:
		 * 		<ul>
		 * 			<li>Fully qualified:
		 * 				<ul>
		 * 					<li><js>"com.foo.MyClass.myField"</js>
		 * 				</ul>
		 * 			<li>Simple:
		 * 				<ul>
		 * 					<li><js>"MyClass.myField"</js>
		 * 				</ul>
		 * 			<li>Simple inner class:
		 * 				<ul>
		 * 					<li><js>"MyClass$Inner1$Inner2.myField"</js>
		 * 					<li><js>"Inner1$Inner2.myField"</js>
		 * 					<li><js>"Inner2.myField"</js>
		 * 				</ul>
		 * 		</ul>
		 * 	<li>Constructors:
		 * 		<ul>
		 * 			<li>Fully qualified with args:
		 * 				<ul>
		 * 					<li><js>"com.foo.MyClass(String,int)"</js>
		 * 					<li><js>"com.foo.MyClass(java.lang.String,int)"</js>
		 * 					<li><js>"com.foo.MyClass()"</js>
		 * 				</ul>
		 * 			<li>Simple with args:
		 * 				<ul>
		 * 					<li><js>"MyClass(String,int)"</js>
		 * 					<li><js>"MyClass(java.lang.String,int)"</js>
		 * 					<li><js>"MyClass()"</js>
		 * 				</ul>
		 * 			<li>Simple inner class:
		 * 				<ul>
		 * 					<li><js>"MyClass$Inner1$Inner2()"</js>
		 * 					<li><js>"Inner1$Inner2()"</js>
		 * 					<li><js>"Inner2()"</js>
		 * 				</ul>
		 * 		</ul>
		 * 	<li>A comma-delimited list of anything on this list.
		 * </ul>
		 *
		 * <h4 class='section'>See Also:</h4><ul>
		 * 	<li class='ja'>{@link MarshalledConfig}
		 * </ul>
		 *
		 * @param values
		 * 	The annotations to register with the context.
		 * 	<br>Cannot contain <jk>null</jk> values.
		 * @return This object.
		 */
		public SELF annotations(Annotation...values) {
			reqnns("values", values);
			annotations(l(values));
			return self();
		}

		/**
		 * Same as {@link #annotations(Annotation...)} but uses a list as input.
		 *
		 * @param values
		 * 	The annotations to register with the context.
		 * 	<br>Cannot be <jk>null</jk> or contain <jk>null</jk> values.
		 * @return This object.
		 */
		public SELF annotations(List<Annotation> values) {
			annotations.addAll(reqnns("values", values));
			return self();
		}

		/**
		 * Applies a set of applied to this builder.
		 *
		 * <p>
		 * An {@link AnnotationWork} consists of a single pair of {@link AnnotationInfo} that represents an annotation instance,
		 * and {@link AnnotationApplier} which represents the code used to apply the values in that annotation to a specific builder.
		 *
		 * <h4 class='section'>Example:</h4>
		 * <p class='bjava'>
		 * 	<jc>// A class annotated with a config annotation.</jc>
		 * 	<ja>@MarshalledConfig</ja>(unsortedProperties=<js>"${S:unsortedProperties:false}"</js>)
		 * 	<jk>public class</jk> MyClass {...}
		 *
		 * 	<jc>// Find all annotations that themselves are annotated with @ContextPropertiesApply.</jc>
		 * 	Stream&lt;AnnotationInfo&lt;?&gt;&gt; <jv>annotations</jv> = ClassInfo.<jsm>of</jsm>(MyClass.<jk>class</jk>).getAnnotations().stream().filter(<jsf>CONTEXT_APPLY_FILTER</jsf>);
		 * 	VarResolverSession <jv>vrs</jv> = VarResolver.<jsf>DEFAULT</jsf>.createSession();
		 * 	AnnotationWorkList <jv>work</jv> = AnnotationWorkList.of(<jv>vrs</jv>, <jv>annotations</jv>);
		 *
		 * 	<jc>// Apply any settings found on the annotations.</jc>
		 * 	WriterSerializer <jv>serializer</jv> = JsonSerializer
		 * 		.<jsm>create</jsm>()
		 * 		.apply(<jv>work</jv>)
		 * 		.build();
		 * </p>
		 *
		 * @param work The list of annotations and appliers to apply to this builder.
		 * 	<br>Cannot be <jk>null</jk>.
		 * @return This object.
		 */
		public SELF apply(AnnotationWorkList work) {
			reqnn("work", work);
			applied.addAll(work);
			work.forEach(x -> builders.forEach(x::apply));
			return self();
		}

		/**
		 * Same as {@link #applyAnnotations(Object...)} but explicitly specifies a class varargs to avoid compilation warnings.
		 *
		 * @param from The classes or methods on which the annotations are defined.
		 * 	<br>Cannot contain <jk>null</jk> values.
		 * @return This object.
		 */
		public SELF applyAnnotations(Class<?>...from) {
			reqnns("from", from);
			return applyAnnotations((Object[])from);
		}

		/**
		 * Applies any of the various <ja>@XConfig</ja> annotations on the specified classes or methods to this context.
		 *
		 * <p>
		 * Any annotations found that themselves are annotated with {@link ContextApply} will be resolved and
		 * applied as properties to this builder.  These annotations include:
		 * <ul class='javatreec'>
		 * 	<li class='ja'>{@link MarshalledConfig}
		 * 	<li class='ja'>{@link BsonConfig}
		 * 	<li class='ja'>{@link CborConfig}
		 * 	<li class='ja'>{@link CsvConfig}
		 * 	<li class='ja'>{@link HtmlConfig}
		 * 	<li class='ja'>{@link HtmlDocConfig}
		 * 	<li class='ja'>{@link HjsonConfig}
		 * 	<li class='ja'>{@link HoconConfig}
		 * 	<li class='ja'>{@link IniConfig}
		 * 	<li class='ja'>{@link IonConfig}
		 * 	<li class='ja'>{@link JavaPropsConfig}
		 * 	<li class='ja'>{@link JsonConfig}
		 * 	<li class='ja'>{@link JsonlConfig}
		 * 	<li class='ja'>{@link JsonSchemaConfig}
		 * 	<li class='ja'>{@link JcsConfig}
		 * 	<li class='ja'>{@link MarkdownConfig}
		 * 	<li class='ja'>{@link MsgPackConfig}
		 * 	<li class='ja'>{@link OpenApiConfig}
		 * 	<li class='ja'>{@link ParserConfig}
		 * 	<li class='ja'>{@link AvroConfig}
		 * 	<li class='ja'>{@link ParquetConfig}
		 * 	<li class='ja'>{@link PrototextConfig}
		 * 	<li class='ja'>{@link PlainTextConfig}
		 * 	<li class='ja'>{@link SerializerConfig}
		 * 	<li class='ja'>{@link SmileConfig}
		 * 	<li class='ja'>{@link SoapXmlConfig}
		 * 	<li class='ja'>{@link TomlConfig}
		 * 	<li class='ja'>{@link UonConfig}
		 * 	<li class='ja'>{@link UrlEncodingConfig}
		 * 	<li class='ja'>{@link XmlConfig}
		 * 	<li class='ja'>{@link YamlConfig}
		 * 	<li class='ja'><c>RdfConfig</c>
		 * </ul>
		 *
		 * <p>
		 * Annotations on classes are appended in the following order:
		 * <ol>
		 * 	<li>On the package of this class.
		 * 	<li>On interfaces ordered parent-to-child.
		 * 	<li>On parent classes ordered parent-to-child.
		 * 	<li>On this class.
		 * </ol>
		 *
		 * <p>
		 * Annotations on methods are appended in the following order:
		 * <ol>
		 * 	<li>On the package of the method class.
		 * 	<li>On interfaces ordered parent-to-child.
		 * 	<li>On parent classes ordered parent-to-child.
		 * 	<li>On the method class.
		 * 	<li>On this method and matching methods ordered parent-to-child.
		 * </ol>
		 *
		 * <p>
		 * The default var resolver {@link VarResolver#DEFAULT} is used to resolve any variables in annotation field values.
		 *
		 * <h4 class='section'>Example:</h4>
		 * <p class='bjava'>
		 * 	<jc>// A class annotated with a config annotation.</jc>
		 * 	<ja>@MarshalledConfig</ja>(unsortedProperties=<js>"${S:unsortedProperties:false}"</js>)
		 * 	<jk>public class</jk> MyClass {...}
		 *
		 * 	<jc>// Apply any settings found on the annotations.</jc>
		 * 	WriterSerializer <jv>serializer</jv> = JsonSerializer
		 * 		.<jsm>create</jsm>()
		 * 		.applyAnnotations(MyClass.<jk>class</jk>)
		 * 		.build();
		 *
		 * 	<jc>// A method annotated with a config annotation.</jc>
		 * 	<jk>public class</jk> MyClass {
		 * 		<ja>@MarshalledConfig</ja>(unsortedProperties=<js>"${S:unsortedProperties:false}"</js>)
		 * 		<jk>public void</jk> myMethod() {...}
		 * 	}
		 *
		 * 	<jc>// Apply any settings found on the annotations.</jc>
		 * 	WriterSerializer <jv>serializer</jv> = JsonSerializer
		 * 		.<jsm>create</jsm>()
		 * 		.applyAnnotations(MyClass.<jk>class</jk>.getMethod(<js>"myMethod"</js>))
		 * 		.build();
		 * </p>
		 *
		 * @param from The classes or methods on which the annotations are defined.
		 * 	Can be any of the following types:
		 * 	<ul>
		 * 		<li>{@link Class}
		 * 		<li>{@link ClassInfo}
		 * 		<li>{@link Method}
		 * 		<li>{@link MethodInfo}
		 *		<li>A collection/stream/array of anything on this list.
		 * 	</ul>
		 * 	<br>Cannot contain <jk>null</jk> values.
		 * @return This object.
		 */
		public SELF applyAnnotations(Object...from) {
			reqnns("from", from);
			var work = AnnotationWorkList.create();
			Arrays.stream(from).forEach(x -> traverse(work, x));
			return apply(work);
		}

		/**
		 * Traverses the specified object and adds applicable annotations to the work list.
		 *
		 * @param work The annotation work list to add to.
		 * @param x The object to traverse (Class, ClassInfo, Method, or MethodInfo).
		 * @return The work list.
		 */
		private static AnnotationWorkList traverse(AnnotationWorkList work, Object x) {
			var ap = AP;
			CollectionUtils.traverse(x, y -> {
				if (x instanceof Class<?> x2)
					work.add(rstream(ap.find(info(x2))).filter(CONTEXT_APPLY_FILTER));
				else if (x instanceof ClassInfo x2)
					work.add(rstream(ap.find(x2)).filter(CONTEXT_APPLY_FILTER));
				else if (x instanceof Method x2)
					work.add(rstream(ap.find(info(x2))).filter(CONTEXT_APPLY_FILTER));
				else if (x instanceof MethodInfo x2)
					work.add(rstream(ap.find(x2)).filter(CONTEXT_APPLY_FILTER));
				else
					iaex("Invalid type passed to applyAnnotations:  %s", cn(x));
			});
			return work;
		}

		/**
		 * Returns this builder cast to the specified subtype if it is an instance of that type.
		 *
		 * <p>
		 * This is a type-safe way to check if this builder is an instance of a specific builder subtype
		 * and cast it accordingly. Returns an empty {@link Optional} if this builder is not an instance
		 * of the specified subtype.
		 *
		 * <h4 class='section'>Example:</h4>
		 * <p class='bjava'>
		 * 	Builder <jv>b</jv> = JsonSerializer.<jsm>create</jsm>();
		 * 	Optional&lt;JsonSerializer.Builder&lt;?&gt;&gt; <jv>jsonBuilder</jv> = <jv>b</jv>.asSubtype(JsonSerializer.Builder.<jk>class</jk>);
		 * 	<jk>if</jk> (<jv>jsonBuilder</jv>.isPresent()) {
		 * 		<jc>// Use JsonSerializer.Builder&lt;?&gt;-specific methods</jc>
		 * 		<jv>jsonBuilder</jv>.get().pretty();
		 * 	}
		 * </p>
		 *
		 * @param <T> The builder subtype.
		 * @param subtype The builder subtype class to cast to.
		 * 	<br>Cannot be <jk>null</jk>.
		 * @return An {@link Optional} containing this builder cast to the subtype, or empty if not an instance.
		 */
		public <T extends Builder<?>> Optional<T> asSubtype(Class<T> subtype) {
			return o(reqnn("subtype", subtype).isInstance(this) ? subtype.cast(this) : null);
		}

		/**
		 * Build the object.
		 *
		 * @return The built object.
		 */
		public Context build() {
			return innerBuild();
		}

		/**
		 * Convenience method for calling {@link #build()} while avoiding a cast.
		 *
		 * @param <T> The type to cast the built object to.
		 * @param c The type to cast the built object to.
		 * 	<br>Cannot be <jk>null</jk>.
		 * @return The built context bean.
		 */
		public final <T extends Context> T build(Class<T> c) {
			if (type == null || ! reqnn("c", c).isAssignableFrom(type))
				type = c;
			return (T)innerBuild();
		}

		/**
		 * Specifies a cache to use for hashkey-based caching.
		 *
		 * <p>
		 * When a cache is specified, contexts with the same hash key will be reused from the cache
		 * instead of creating new instances.  This improves performance when building multiple contexts
		 * with identical configurations.
		 *
		 * <p>
		 * If <jk>null</jk> is specified, caching is disabled and each call to {@link #build()} will
		 * create a new context instance.
		 *
		 * @param value The cache.
		 * 	<br>Can be <jk>null</jk> (disables caching, each build creates a new instance).
		 * @return This object.
		 */
		public SELF cache(Cache<HashKey,? extends Context> value) {
			cache = value;
			return self();
		}

		/**
		 * Returns <jk>true</jk> if any of the annotations/appliers can be applied to this builder.
		 *
		 * @param work The work to check.
		 * 	<br>Cannot be <jk>null</jk>.
		 * @return <jk>true</jk> if any of the annotations/appliers can be applied to this builder.
		 */
		public boolean canApply(AnnotationWorkList work) {
			return reqnn("work", work).stream().anyMatch(x -> builders.stream().anyMatch(x::canApply));
		}

		/**
		 * Copy creator.
		 *
		 * @return A new mutable copy of this builder.
		 */
		public abstract SELF copy();

		/**
		 * Null-safe copy: returns a deep copy of the specified value, or <jk>null</jk> if the value is <jk>null</jk>.
		 *
		 * @param value The value to copy.  Can be <jk>null</jk> (returns <jk>null</jk>).
		 * @return A copy of the value, or <jk>null</jk> if the value was <jk>null</jk>.
		 */
		public static Builder<?> copyOrNull(Builder<?> value) {
			return value == null ? null : value.copy();
		}

		/**
		 * <i><l>Context</l> configuration property:&emsp;</i>  Debug mode.
		 *
		 * <p>
		 * Enables the following additional information during serialization:
		 * <ul class='spaced-list'>
		 * 	<li>
		 * 		When bean getters throws exceptions, the exception includes the object stack information
		 * 		in order to determine how that method was invoked.
		 * 	<li>
		 * 		Enables {@link MarshallingTraverseContext.Builder#detectRecursions()}.
		 * </ul>
		 *
		 * <p>
		 * Enables the following additional information during parsing:
		 * <ul class='spaced-list'>
		 * 	<li>
		 * 		When bean setters throws exceptions, the exception includes the object stack information
		 * 		in order to determine how that method was invoked.
		 * </ul>
		 *
		 * <h4 class='section'>Example:</h4>
		 * <p class='bjava'>
		 * 	<jc>// Create a serializer with debug enabled.</jc>
		 * 	WriterSerializer <jv>serializer</jv> = JsonSerializer
		 * 		.<jsm>create</jsm>()
		 * 		.debug()
		 * 		.build();
		 *
		 * 	<jc>// Create a POJO model with a recursive loop.</jc>
		 * 	<jk>public class</jk> MyBean {
		 * 		<jk>public</jk> Object <jf>f</jf>;
		 * 	}
		 * 	MyBean <jv>bean</jv> = <jk>new</jk> MyBean();
		 * 	<jv>bean</jv>.<jf>f</jf> = <jv>bean</jv>;
		 *
		 * 	<jc>// Throws a SerializeException and not a StackOverflowError</jc>
		 * 	String <jv>json</jv> = <jv>serializer</jv>.write(<jv>bean</jv>);
		 * </p>
		 *
		 * <h4 class='section'>See Also:</h4><ul>
		 * 	<li class='ja'>{@link MarshalledConfig#debug()}
		 * 	<li class='jm'>{@link ContextSession.Builder#debug(Boolean)}
		 * </ul>
		 *
		 * @return This object.
		 */
		public SELF debug() {
			return debug(true);
		}

		/**
		 * Same as {@link #debug()} but allows you to explicitly specify the value.
		 *
		 * @param value The value for this setting.
		 * @return This object.
		 */
		public SELF debug(boolean value) {
			debug = value;
			return self();
		}

		/**
		 * Returns all the annotations that have been applied to this builder.
		 *
		 * @return All the annotations that have been applied to this builder.
		 */
		public AnnotationWorkList getApplied() { return applied; }

		/**
		 * Returns the context class that this builder should create.
		 *
		 * @return The context class if it was specified.
		 */
		public Optional<Class<?>> getType() { return o(type); }

		/**
		 * Returns the hashkey of this builder.
		 *
		 * <p>
		 * Used to return previously instantiated context beans that have matching hashkeys.
		 * The {@link HashKey} object is suitable for use as a hashmap key of a map of context beans.
		 * A context bean is considered equivalent if the {@link HashKey#equals(Object)} method is the same.
		 *
		 * @return The hashkey of this builder.
		 */
		public HashKey hashKey() {
			return HashKey.of(debug, type, annotations);
		}

		/**
		 * Specifies a pre-instantiated bean for the {@link #build()} method to return.
		 *
		 * <p>
		 * If a non-null value is provided and it's an instance of the context type, {@link #build()} will return
		 * that instance instead of creating a new one.  If <jk>null</jk>, the normal build process continues.
		 *
		 * @param value The value for this setting.
		 * 	<br>Can be <jk>null</jk> (normal build process will continue).
		 * @return This object.
		 */
		public SELF impl(Context value) {
			impl = value;
			return self();
		}

		/**
		 * Returns <jk>true</jk> if debug is enabled.
		 *
		 * @return <jk>true</jk> if debug is enabled.
		 */
		public boolean isDebug() { return debug; }

		/**
		 * Associates a context class with this builder.
		 *
		 * <p>
		 * This is the type of object that this builder creates when the {@link #build()} method is called.
		 *
		 * <p>
		 * By default, it's the outer class of where the builder class is defined.
		 *
		 * <p>
		 * If <jk>null</jk> is set, {@link #build()} will throw an exception.  The default constructor automatically
		 * sets this to the outer class, so <jk>null</jk> should only be set explicitly if you want to override the default.
		 *
		 * @param value The context class that this builder should create.
		 * 	<br>Can be <jk>null</jk> (will cause {@link #build()} to throw an exception).
		 * @return This object.
		 */
		public SELF type(Class<? extends Context> value) {
			type = value;
			return self();
		}

		/**
		 * Registers the specified secondary builders with this context builder.
		 *
		 * <p>
		 * When {@link #apply(AnnotationWorkList)} is called, it gets called on all registered builders.
		 *
		 * @param values The builders to add to the list of builders.
		 * 	<br>Cannot contain <jk>null</jk> values.
		 */
		protected void registerBuilders(Object...values) {
			reqnns("values", values);
			for (var b : values) {
				if (b == this)
					builders.add(b);
				else if (b instanceof Builder b2)
					builders.addAll(b2.builders);
				else
					builders.add(b);
			}
		}

		private ConstructorInfo getContextConstructor() {
			return CONTEXT_CONSTRUCTORS.get(type, getClass());
		}

		private Context innerBuild() {
			if (type == null)
				throw rex("Type not specified for context builder %s", cn(getClass()));
			if (nn(impl) && type.isInstance(impl))
				return type.cast(impl);
			if (nn(cache))
				return cache.get(hashKey(), () -> getContextConstructor().newInstance(this));
			return getContextConstructor().newInstance(this);
		}
	}

	/**
	 * Cache of static <c>create</c> methods that return builder instances for context classes.
	 *
	 * <p>
	 * This cache stores {@link MethodInfo} objects for public static methods named <c>create</c> that return
	 * builder objects. The methods are discovered by:
	 * <ol>
	 * 	<li>Finding public constructors that take a single parameter (the builder type)
	 * 	<li>Looking for no-arg static <c>create</c> methods whose return type is assignable to one of those builder types
	 * 	<li>Choosing the one declared closest to the context class (so a subclass's own <c>create</c> wins over an
	 * 		inherited parent <c>create</c>)
	 * 	<li>Caching the result for future lookups
	 * </ol>
	 *
	 * <p>
	 * Used by {@link #createBuilder(Class)} to efficiently locate and invoke builder creation methods.
	 *
	 * @see #createBuilder(Class)
	 */
	private static final Cache<Class<?>,MethodInfo> BUILDER_CREATE_METHODS = Cache.<Class<?>,MethodInfo>create()
		.supplier(type -> {
			var c = info(type);
			// @formatter:off
			var builderTypes = c.getPublicConstructors().stream()
				.filter(ci -> ci.hasNumParameters(1) && ! ci.getParameter(0).getParameterType().is(type))
				.map(ci -> ci.getParameter(0).getParameterType())
				.toList();
			// A subclass's constructor can take a parent builder type (for example Json5Parser(JsonParser.Builder)
			// or HtmlSchemaDocSerializer(HtmlDocSerializer.Builder)), so both the subclass's own create() (whose
			// builder is assignable to that type) and the inherited parent create() match.  Prefer the create()
			// declared closest to the type itself so the subclass's own builder defaults win.
			return c.getPublicMethods().stream()
				.filter(x -> x.isStatic()
					&& x.isNotDeprecated()
					&& x.hasName("create")
					&& x.hasNumParameters(0)
					&& builderTypes.stream().anyMatch(bt -> x.getReturnType().isAssignableTo(bt)))
				.reduce((a, b) -> b.getDeclaringClass().isChildOf(a.getDeclaringClass()) ? b : a)
				.orElseThrow(() -> rex("Could not find builder create method on class %s", cn(type)));
			// @formatter:on
		})
		.build();


	/**
	 * Cache of public constructors on context classes that accept builder instances.
	 *
	 * <p>
	 * This cache stores {@link ConstructorInfo} objects for public constructors on context classes that take
	 * a single parameter of the builder type. The constructor is discovered by:
	 * <ol>
	 * 	<li>Finding public constructors on the context type that take exactly one parameter
	 * 	<li>Matching constructors where the parameter type is a parent of (or equal to) the builder type
	 * 	<li>Caching the result for future lookups
	 * </ol>
	 *
	 * <p>
	 * Used by {@link Builder#getContextConstructor()} to efficiently locate and invoke context constructors
	 * when building context instances from builders.
	 *
	 * @see Builder#getContextConstructor()
	 * @see Builder#innerBuild()
	 */
	private static final Cache2<Class<? extends Context>,Class<? extends Builder>,ConstructorInfo> CONTEXT_CONSTRUCTORS = Cache2.<Class<? extends Context>,Class<? extends Builder>,ConstructorInfo>create()
		.supplier((cacheType, builderType) -> {
			var ct = info(cacheType);
			var bt = info(builderType);
			return ct
				.getPublicConstructor(x -> x.hasNumParameters(1) && x.getParameter(0).getParameterType().isAssignableFrom(builderType))
				.orElseThrow(() -> rex("Public constructor not found: %s(%s)", ct.getName(), bt.getName()));
		})
		.build();

	/**
	 * Default annotation provider instance for finding annotations on classes, methods, fields, and constructors.
	 *
	 * <p>
	 * This is a static reference to {@link AnnotationProvider#INSTANCE}, used by the {@link Builder#traverse(AnnotationWorkList, Object)}
	 * method to discover annotations that can be applied to context builders.
	 *
	 * <p>
	 * The annotation provider supports:
	 * <ul>
	 * 	<li>Finding annotations on classes, methods, fields, and constructors
	 * 	<li>Traversing class hierarchies (parent-to-child or child-to-parent order)
	 * 	<li>Supporting runtime annotations (annotations added programmatically)
	 * 	<li>Caching results for performance
	 * </ul>
	 *
	 * @see AnnotationProvider
	 * @see Builder#traverse(AnnotationWorkList, Object)
	 */
	private static final AnnotationProvider AP = AnnotationProvider.INSTANCE;

	/**
	 * Predicate for annotations that themselves are annotated with {@link ContextApply}.
	 *
	 * <p>
	 * Also matches {@link BeanConfig} from {@code juneau-commons}, which intentionally lacks a
	 * {@link ContextApply @ContextApply} meta-annotation because {@code juneau-commons} cannot reference
	 * marshall-layer types. {@link AnnotationWorkList} routes {@link BeanConfig} to the
	 * {@link BeanConfigAnnotation} applier via an explicit special case.
	 */
	public static final Predicate<AnnotationInfo<?>> CONTEXT_APPLY_FILTER = x -> x.hasAnnotation(ContextApply.class) || x.annotationType() == BeanConfig.class;

	/**
	 * Instantiates a builder of the specified context class.
	 *
	 * <p>
	 * Looks for a public static method called <c>create</c> that returns an object that can be passed into a public
	 * or protected constructor of the class.
	 *
	 * @param type The builder to create.
	 * 	<br>Cannot be <jk>null</jk>.
	 * @return A new builder.
	 */
	public static Builder createBuilder(Class<? extends Context> type) {
		reqnn("type", type);
		try {
			return ((Builder)BUILDER_CREATE_METHODS.get(type).invoke(null)).type(type);
		} catch (ExecutableException e) {
			throw toRex(e);
		}
	}


	private final AnnotationProvider annotationProvider;
	private final boolean debug;
	private final List<Annotation> annotations;

	/**
	 * Constructor for this class.
	 *
	 * @param builder The builder for this class.
	 * 	<br>Cannot be <jk>null</jk>.
	 */
	protected Context(Builder builder) {
		reqnn("builder", builder);
		init(builder);
		annotations = cp(builder.annotations);
		annotationProvider = AnnotationProvider.create().addRuntimeAnnotations(annotations).build();
		debug = builder.debug;
	}

	/**
	 * Copy constructor.
	 *
	 * @param copyFrom The context to copy from.
	 * 	<br>Cannot be <jk>null</jk>.
	 */
	protected Context(Context copyFrom) {
		reqnn("copyFrom", copyFrom);
		annotationProvider = copyFrom.annotationProvider;
		annotations = cp(copyFrom.annotations);
		debug = copyFrom.debug;
	}

	/**
	 * Creates a builder from this context object.
	 *
	 * <p>
	 * Builders are used to define new contexts (e.g. serializers, parsers) based on existing configurations.
	 *
	 * @return A new Builder object.
	 */
	public Builder copy() {
		throw uoex();
	}

	/**
	 * Create a session builder based on the properties defined on this context.
	 *
	 * <p>
	 * Use this method for creating sessions where you want to override basic settings.
	 * Otherwise, use {@link #getSession()} directly.
	 *
	 * @return A new session builder.
	 */
	public ContextSession.Builder createSession() {
		throw uoex();
	}

	/**
	 * Returns the annotation provider for this context.
	 *
	 * @return The annotation provider for this context.
	 */
	public AnnotationProvider getAnnotationProvider() { return annotationProvider; }

	/**
	 * Returns a session to use for this context.
	 *
	 * <p>
	 * Note that subclasses may opt to return a reusable non-modifiable session.
	 *
	 * @return A new session object.
	 */
	public ContextSession getSession() { return createSession().build(); }

	/**
	 * Debug mode.
	 *
	 * @see Context.Builder#debug()
	 * @return
	 * 	<jk>true</jk> if debug mode is enabled.
	 */
	public boolean isDebug() { return debug; }

	@Override /* Overridden from Object */
	public String toString() {
		return r(properties());
	}

	/**
	 * Perform optional initialization on builder before it is used.
	 *
	 * <p>
	 * Default behavior is a no-op.
	 *
	 * @param builder The builder to initialize.
	 */
	protected void init(Builder builder) {}

	/**
	 * Returns the properties on this bean as a map for debugging.
	 *
	 * @return The properties on this bean as a map for debugging.
	 */
	protected FluentMap<String,Object> properties() {
		return filteredBeanPropertyMap()
			.a("annotations", annotations)
			.a("debug", debug);
	}
}
