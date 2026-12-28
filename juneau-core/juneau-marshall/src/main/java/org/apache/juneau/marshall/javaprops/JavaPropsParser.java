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

import static org.apache.juneau.commons.utils.Shorts.*;
import static org.apache.juneau.commons.utils.SystemUtils.*;

import java.util.concurrent.*;

import org.apache.juneau.commons.bean.*;
import org.apache.juneau.commons.collections.*;
import org.apache.juneau.marshall.*;
import org.apache.juneau.marshall.parser.*;

/**
 * Parses Java properties text into POJO models.
 *
 * <p>
 * Input follows the {@link java.util.Properties#load(java.io.Reader)} line syntax (comments, continuation lines, escapes).
 * Keys are interpreted as paths: names separated by dots and list positions written as bracket indices
 * (e.g. <c>a.b[0].c=1</c>).  All values are read as strings and converted to the requested target types.
 *
 * <h2 class='topic'>Collapsed values</h2>
 * <p>
 * A value may hold a whole array, collection, map or bean written as a single JSON5 line
 * (e.g. <c>tags=['a','b']</c> or <c>address={city:'Albany'}</c>), as produced by a serializer with
 * {@link JavaPropsSerializer.Builder#collapseValues() collapseValues} enabled.
 * The rule is type-directed: it applies only when the swap-adjusted target type is an array, collection, map or bean and
 * the trimmed value starts with <c>[</c> (arrays and collections) or <c>{</c> (maps and beans).
 * Any other value is read as before, so a <c>String</c> target keeps the text unchanged.
 * An untyped target (<c>Object</c>) cannot be told apart from text, so it also keeps the JSON5 text as a string.
 * Malformed JSON5, or text after the closing bracket, is rejected with a {@link ParseException}.
 * Collapsed lines can be long, so raise or disable {@link Builder#maxLineLength(int) maxLineLength} for large values.
 *
 * <h2 class='topic'>Media types</h2>
 * <p>
 * Handles <bc>Content-Type</bc> types: <bc>text/x-java-properties, text/properties</bc>
 *
 * <h2 class='topic'>Limits</h2>
 * <ul class='spaced-list'>
 * 	<li>{@link Builder#maxLineLength(int) maxLineLength} - longest accepted physical or logical line (default 1048576).
 * 	<li>{@link Builder#maxKeyLength(int) maxKeyLength} - longest accepted key (default 4096).
 * 	<li><c>maxParseDepth</c> - deepest accepted key path.
 * </ul>
 * <p>
 * A limit of <c>0</c> disables the corresponding check.
 *
 * <h2 class='section'>See Also:</h2><ul>
 * 	<li class='link'><a class="doclink" href="https://juneau.apache.org/docs/topics/JavaProps">Java Properties</a>
 * </ul>
 */
@SuppressWarnings({
	"java:S110", // Parser hierarchy is inherently deep.
	"java:S1192", // Duplicated literals (argument/property names) read more clearly inline than as constants
	"java:S9149" // Per-format static factories intentionally shadow the parent's.
})
public class JavaPropsParser extends ReaderParser implements JavaPropsMetaProvider {

	/** Default value for {@link Builder#maxLineLength(int)}. */
	public static final int DEFAULT_MAX_LINE_LENGTH = 1_048_576;

	/** Default value for {@link Builder#maxKeyLength(int)}. */
	public static final int DEFAULT_MAX_KEY_LENGTH = 4096;

	/**
	 * Builder class.
	 */
	public static class Builder extends ReaderParser.Builder<Builder> {

		private static final Cache<HashKey,JavaPropsParser> CACHE = Cache.of(HashKey.class, JavaPropsParser.class).build();

		private int maxLineLength;
		private int maxKeyLength;

		/**
		 * Constructor, default settings.
		 */
		protected Builder() {
			consumes("text/x-java-properties,text/properties");
			maxLineLength = env("JavaPropsParser.maxLineLength", DEFAULT_MAX_LINE_LENGTH);
			maxKeyLength = env("JavaPropsParser.maxKeyLength", DEFAULT_MAX_KEY_LENGTH);
		}

		/**
		 * Copy constructor.
		 *
		 * @param copyFrom The builder to copy from.  Must not be <jk>null</jk>.
		 */
		protected Builder(Builder copyFrom) {
			super(reqnn("copyFrom", copyFrom));
			maxLineLength = copyFrom.maxLineLength;
			maxKeyLength = copyFrom.maxKeyLength;
		}

		/**
		 * Copy constructor.
		 *
		 * @param copyFrom The parser to copy from.  Must not be <jk>null</jk>.
		 */
		protected Builder(JavaPropsParser copyFrom) {
			super(reqnn("copyFrom", copyFrom));
			maxLineLength = copyFrom.maxLineLength;
			maxKeyLength = copyFrom.maxKeyLength;
		}

		/**
		 * Maximum line length.
		 *
		 * <p>
		 * The longest physical or logical (continued) line the parser accepts.
		 * A value of <c>0</c> disables the check.
		 *
		 * <p>
		 * Default is {@link #DEFAULT_MAX_LINE_LENGTH}.
		 *
		 * @param value The new value for this property.
		 * @return This object.
		 */
		public Builder maxLineLength(int value) {
			maxLineLength = value;
			return this;
		}

		/**
		 * Maximum key length.
		 *
		 * <p>
		 * The longest property key (after unescaping) the parser accepts.
		 * A value of <c>0</c> disables the check.
		 *
		 * <p>
		 * Default is {@link #DEFAULT_MAX_KEY_LENGTH}.
		 *
		 * @param value The new value for this property.
		 * @return This object.
		 */
		public Builder maxKeyLength(int value) {
			maxKeyLength = value;
			return this;
		}

		@Override /* Overridden from Context.Builder<?> */
		public Builder copy() {
			return new Builder(this);
		}

		@Override /* Overridden from Context.Builder<?> */
		public JavaPropsParser build() {
			return cache(CACHE).build(JavaPropsParser.class);
		}

		@Override /* Overridden from Context.Builder<?> */
		public HashKey hashKey() {
			return HashKey.of(super.hashKey(), maxLineLength, maxKeyLength);
		}
	}

	/** Default parser, all default settings. */
	public static final JavaPropsParser DEFAULT = new JavaPropsParser(create());

	/**
	 * Creates a new builder for this object.
	 *
	 * @return A new builder.
	 */
	public static Builder create() {
		return new Builder();
	}

	private final int maxLineLength;
	private final int maxKeyLength;

	private final ConcurrentHashMap<ClassMeta<?>,JavaPropsClassMeta> javaPropsClassMetas = new ConcurrentHashMap<>();
	private final ConcurrentHashMap<BeanPropertyMeta,JavaPropsBeanPropertyMeta> javaPropsBeanPropertyMetas = new ConcurrentHashMap<>();

	/**
	 * Constructor.
	 *
	 * @param builder The builder for this object.
	 */
	public JavaPropsParser(Builder builder) {
		super(builder);
		maxLineLength = builder.maxLineLength;
		maxKeyLength = builder.maxKeyLength;
	}

	@Override /* Overridden from Context */
	public Builder copy() {
		return new Builder(this);
	}

	@Override /* Overridden from Context */
	public JavaPropsParserSession.Builder createSession() {
		return JavaPropsParserSession.create(this);
	}

	@Override /* Overridden from Context */
	public JavaPropsParserSession getSession() {
		return createSession().build();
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

	/**
	 * Returns the maximum accepted line length.
	 *
	 * @return The maximum line length, or <c>0</c> if unlimited.
	 */
	public int getMaxLineLength() { return maxLineLength; }

	/**
	 * Returns the maximum accepted key length.
	 *
	 * @return The maximum key length, or <c>0</c> if unlimited.
	 */
	public int getMaxKeyLength() { return maxKeyLength; }

	@Override /* Overridden from Context */
	protected FluentMap<String,Object> properties() {
		return super.properties()
			.a("maxLineLength", maxLineLength)
			.a("maxKeyLength", maxKeyLength);
	}
}
