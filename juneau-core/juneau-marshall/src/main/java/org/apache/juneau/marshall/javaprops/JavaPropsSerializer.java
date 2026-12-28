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
package org.apache.juneau.marshall.javaprops;

import static org.apache.juneau.commons.function.Suppliers.*;
import static org.apache.juneau.commons.utils.Shorts.*;
import static org.apache.juneau.commons.utils.SystemUtils.*;

import java.util.concurrent.*;

import org.apache.juneau.commons.bean.*;
import org.apache.juneau.commons.collections.*;
import org.apache.juneau.commons.function.*;
import org.apache.juneau.marshall.*;
import org.apache.juneau.marshall.json5.*;
import org.apache.juneau.marshall.serializer.*;

/**
 * Serializes POJO models to Java properties format.
 *
 * <p>
 * Every scalar leaf of the object tree is written as one <c>key=value</c> line.
 * Nested names are joined with dots and list positions are written as bracket indices (e.g. <c>a.b[0].c=1</c>).
 *
 * <h2 class='topic'>Media types</h2>
 * <p>
 * Produces: <bc>text/x-java-properties</bc>
 * <br>Accepts: <bc>text/x-java-properties, text/properties</bc>
 *
 * <h2 class='topic'>Format rules</h2>
 * <ul class='spaced-list'>
 * 	<li>The characters <c>\ . [ ]</c> are escaped with a backslash inside property names.
 * 	<li>The empty key holds a root scalar value (<c>=hello</c>).
 * 	<li>A null value is written as the key alone (no separator); the empty string is written as <c>key=</c>.
 * 	<li>Null properties are omitted unless {@link JavaPropsSerializer.Builder#keepNullProperties() keepNullProperties} is enabled.
 * 	<li>Empty maps and collections produce no lines, unless they are collapsed (see below).
 * 	<li>Map keys must be non-empty.
 * 	<li>With {@link JavaPropsSerializer.Builder#collapseValues() collapseValues}, or a {@link JavaProps#collapseValues() @JavaProps(collapseValues)}
 * 		annotation, an array, collection, map or bean is written as one <c>key=<jv>json5</jv></c> line.
 * 		The root of the document is never collapsed, and an empty collapsed container is written as <c>[]</c> or <c>{}</c>.
 * </ul>
 *
 * <h2 class='section'>Example:</h2>
 * <p class='bjava'>
 * 	String <jv>props</jv> = JavaPropsSerializer.<jsf>DEFAULT</jsf>.write(<jv>myBean</jv>);
 * </p>
 *
 * <h2 class='section'>See Also:</h2><ul>
 * 	<li class='link'><a class="doclink" href="https://juneau.apache.org/docs/topics/JavaProps">Java Properties</a>
 * </ul>
 */
@SuppressWarnings({
	"java:S110", // Serializer hierarchy is inherently deep.
	"java:S1192", // Duplicated literals (argument/property names) read more clearly inline than as constants
	"java:S9149" // Per-format static factories intentionally shadow the parent's.
})
public class JavaPropsSerializer extends WriterSerializer implements JavaPropsMetaProvider {

	private final ConcurrentHashMap<ClassMeta<?>,JavaPropsClassMeta> javaPropsClassMetas = new ConcurrentHashMap<>();
	private final ConcurrentHashMap<BeanPropertyMeta,JavaPropsBeanPropertyMeta> javaPropsBeanPropertyMetas = new ConcurrentHashMap<>();
	private final Memoizer<Json5Serializer> collapseSerializer = memoizer(() -> Json5Serializer.create().inheritFrom(this).build());

	/**
	 * Builder class.
	 */
	public static class Builder extends WriterSerializer.Builder<Builder> {

		private static final Cache<HashKey,JavaPropsSerializer> CACHE = Cache.of(HashKey.class, JavaPropsSerializer.class).build();

		private boolean asciiEscape;
		private boolean spacedSeparator;
		private boolean collapseValues;

		/**
		 * Constructor, default settings.
		 */
		protected Builder() {
			produces("text/x-java-properties");
			accept("text/x-java-properties,text/properties");
			asciiEscape = env("JavaPropsSerializer.asciiEscape", false);
			spacedSeparator = env("JavaPropsSerializer.spacedSeparator", false);
			collapseValues = env("JavaPropsSerializer.collapseValues", false);
		}

		/**
		 * Copy constructor.
		 *
		 * @param copyFrom The builder to copy from.  Must not be <jk>null</jk>.
		 */
		protected Builder(Builder copyFrom) {
			super(reqnn("copyFrom", copyFrom));
			asciiEscape = copyFrom.asciiEscape;
			spacedSeparator = copyFrom.spacedSeparator;
			collapseValues = copyFrom.collapseValues;
		}

		/**
		 * Copy constructor.
		 *
		 * @param copyFrom The serializer to copy from.  Must not be <jk>null</jk>.
		 */
		protected Builder(JavaPropsSerializer copyFrom) {
			super(reqnn("copyFrom", copyFrom));
			asciiEscape = copyFrom.asciiEscape;
			spacedSeparator = copyFrom.spacedSeparator;
			collapseValues = copyFrom.collapseValues;
		}

		/**
		 * ASCII-escape option.
		 *
		 * <p>
		 * When enabled, characters above <c>0x7e</c> are written as <c>&#92;uXXXX</c> sequences, matching the output of
		 * {@link java.util.Properties#store(java.io.Writer, String)}.
		 *
		 * <p>
		 * Default is <jk>false</jk> (UTF-8 text).
		 *
		 * @param value The new value for this property.
		 * @return This object.
		 */
		public Builder asciiEscape(boolean value) {
			asciiEscape = value;
			return this;
		}

		/**
		 * Same as {@link #asciiEscape(boolean) asciiEscape(true)}.
		 *
		 * @return This object.
		 */
		public Builder asciiEscape() {
			return asciiEscape(true);
		}

		/**
		 * Spaced separator option.
		 *
		 * <p>
		 * When enabled, entries are written as <c>key = value</c> instead of <c>key=value</c>.
		 *
		 * <p>
		 * Default is <jk>false</jk>.
		 *
		 * @param value The new value for this property.
		 * @return This object.
		 */
		public Builder spacedSeparator(boolean value) {
			spacedSeparator = value;
			return this;
		}

		/**
		 * Same as {@link #spacedSeparator(boolean) spacedSeparator(true)}.
		 *
		 * @return This object.
		 */
		public Builder spacedSeparator() {
			return spacedSeparator(true);
		}

		/**
		 * Collapse values option.
		 *
		 * <p>
		 * When enabled, every array, collection, map and bean below the root is written as a single
		 * <c>key=<jv>json5</jv></c> line instead of one line per scalar leaf.
		 * The value is compact JSON5 text, written through the same escaping as any other value.
		 *
		 * <h4 class='section'>Example:</h4>
		 * <p class='bjava'>
		 * 	<jc>// Writes: tags=['a','b'] and owner={name:'x',age:3}</jc>
		 * 	JavaPropsSerializer <jv>s</jv> = JavaPropsSerializer.<jsm>create</jsm>().collapseValues().build();
		 * </p>
		 *
		 * <p>
		 * The root of the document is never collapsed.
		 * Empty arrays, collections and maps are written as <c>[]</c> and <c>{}</c> when collapsed.
		 * A {@link JavaProps#collapseValues() @JavaProps(collapseValues)} annotation on a bean property or on a class
		 * wins over this setting in both directions; see {@link JavaPropsCollapse} for the precedence rules.
		 *
		 * <p>
		 * Notes:
		 * <ul>
		 * 	<li>{@link JavaPropsParser} reads a collapsed value back only when the target type is an array, collection,
		 * 		map or bean.
		 * 		An untyped parse (<c>Object</c>) returns the JSON5 text as a string.
		 * 	<li>The parser reads one logical line at a time and rejects a line longer than 1 MiB.
		 * 		The serializer does not check the length of a collapsed value.
		 * 	<li>Backslashes inside the JSON5 text are doubled by the property-value escaping, so a value with many escapes
		 * 		is harder to read by eye than the equivalent expanded lines.
		 * </ul>
		 *
		 * <p>
		 * Default is <jk>false</jk>.
		 *
		 * @param value The new value for this property.
		 * @return This object.
		 */
		public Builder collapseValues(boolean value) {
			collapseValues = value;
			return this;
		}

		/**
		 * Same as {@link #collapseValues(boolean) collapseValues(true)}.
		 *
		 * @return This object.
		 */
		public Builder collapseValues() {
			return collapseValues(true);
		}

		@Override /* Overridden from Context.Builder<?> */
		public Builder copy() {
			return new Builder(this);
		}

		@Override /* Overridden from Context.Builder<?> */
		public JavaPropsSerializer build() {
			return cache(CACHE).build(JavaPropsSerializer.class);
		}

		@Override /* Overridden from Context.Builder<?> */
		public HashKey hashKey() {
			return HashKey.of(super.hashKey(), asciiEscape, spacedSeparator, collapseValues);
		}
	}

	/** Default serializer, all default settings. */
	public static final JavaPropsSerializer DEFAULT = new JavaPropsSerializer(create());

	/** Default serializer writing <c>key = value</c> separators. */
	public static final JavaPropsSerializer DEFAULT_READABLE = new JavaPropsSerializer(create().spacedSeparator());

	/**
	 * Creates a new builder for this object.
	 *
	 * @return A new builder.
	 */
	public static Builder create() {
		return new Builder();
	}

	protected final boolean asciiEscape;
	protected final boolean spacedSeparator;
	protected final boolean collapseValues;

	/**
	 * Constructor.
	 *
	 * @param builder The builder for this object.
	 */
	public JavaPropsSerializer(Builder builder) {
		super(builder);
		asciiEscape = builder.asciiEscape;
		spacedSeparator = builder.spacedSeparator;
		collapseValues = builder.collapseValues;
	}

	@Override /* Overridden from Context */
	public Builder copy() {
		return new Builder(this);
	}

	@Override /* Overridden from Context */
	public JavaPropsSerializerSession.Builder createSession() {
		return JavaPropsSerializerSession.create(this);
	}

	@Override /* Overridden from JavaPropsMetaProvider */
	public JavaPropsBeanPropertyMeta getJavaPropsBeanPropertyMeta(BeanPropertyMeta bpm) {
		if (bpm == null)
			return JavaPropsBeanPropertyMeta.DEFAULT;
		return javaPropsBeanPropertyMetas.computeIfAbsent(bpm, k -> new JavaPropsBeanPropertyMeta(k.getDelegateFor(), this));
	}

	@Override /* Overridden from JavaPropsMetaProvider */
	public JavaPropsClassMeta getJavaPropsClassMeta(ClassMeta<?> cm) {
		return javaPropsClassMetas.computeIfAbsent(cm, k -> new JavaPropsClassMeta(k, this));
	}

	@Override /* Overridden from Context */
	public JavaPropsSerializerSession getSession() {
		return createSession().build();
	}

	/**
	 * Returns <jk>true</jk> if non-ASCII characters are written as unicode escapes.
	 *
	 * @return <jk>true</jk> if non-ASCII characters are written as unicode escapes.
	 */
	public boolean isAsciiEscape() {
		return asciiEscape;
	}

	/**
	 * Returns <jk>true</jk> if entries are written as <c>key = value</c>.
	 *
	 * @return <jk>true</jk> if entries are written with spaces around the separator.
	 */
	public boolean isSpacedSeparator() {
		return spacedSeparator;
	}

	/**
	 * Returns the compact JSON5 serializer used for collapsed values.
	 *
	 * <p>
	 * Built on first use, so a serializer that never collapses a value never builds it.
	 *
	 * @return The nested serializer.
	 */
	Json5Serializer getCollapseSerializer() {
		return collapseSerializer.get();
	}

	/**
	 * Returns <jk>true</jk> if arrays, collections, maps and beans below the root are written as one collapsed line.
	 *
	 * @return <jk>true</jk> if values are collapsed by default.
	 */
	public boolean isCollapseValues() {
		return collapseValues;
	}

	@Override /* Overridden from Context */
	protected FluentMap<String,Object> properties() {
		return super.properties()
			.a("asciiEscape", asciiEscape)
			.a("spacedSeparator", spacedSeparator)
			.a("collapseValues", collapseValues);
	}
}
