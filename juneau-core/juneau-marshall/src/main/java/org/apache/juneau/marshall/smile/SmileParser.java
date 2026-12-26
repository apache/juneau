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
package org.apache.juneau.marshall.smile;

import static org.apache.juneau.commons.utils.Shorts.*;
import static org.apache.juneau.commons.utils.SystemUtils.*;

import java.util.*;
import java.util.concurrent.*;

import org.apache.juneau.commons.bean.*;
import org.apache.juneau.commons.collections.*;
import org.apache.juneau.marshall.*;
import org.apache.juneau.marshall.parser.*;

/**
 * Parses Smile, the binary encoding of the JSON data model, into POJO models.
 *
 * <h2 class='section'>Media types:</h2>
 *
 * Handles <c>Content-Type</c> types: <bc>application/x-jackson-smile</bc>, <bc>application/smile</bc>
 *
 * <h2 class='topic'>Description</h2>
 * <p>
 * Reads documents written by {@link SmileSerializer} or by any other conforming Smile writer.  Both the 7-bit safe and
 * raw binary forms are accepted regardless of the header flags, and back-references to property names and string values
 * are resolved when the header enables them.  An optional end-of-content marker after the root value is accepted;
 * any other trailing data is rejected.
 *
 * <h2 class='section'>Behavior-specific subclasses:</h2>
 * <ul class='spaced-list'>
 * 	<li>{@link SpacedHex} — Parses spaced-hex text input
 * 	<li>{@link Base64} — Parses Base64 text input
 * </ul>
 *
 * <h2 class='section'>Notes:</h2><ul>
 * 	<li class='note'>This class is thread safe and reusable.
 * 	<li class='note'>Wire-declared string, binary and element counts are bounded by {@link Builder#maxLength(int) maxLength}.
 * 	<li class='note'>Streaming token and record interfaces are not supported.
 * </ul>
 *
 * <h2 class='section'>See Also:</h2><ul>
 * 	<li class='link'><a class="doclink" href="https://juneau.apache.org/docs/topics/Smile">Smile</a>
 * </ul>
 */
@SuppressWarnings({
	"java:S110", // Inheritance depth acceptable for this class hierarchy
	"java:S1192", // Duplicated literals (argument/property names) read more clearly inline than as constants
	"java:S9149" // Per-format static factories intentionally shadow the parent's.
})
public class SmileParser extends InputStreamParser implements SmileMetaProvider {

	private static final String DEFAULT_NULL_KEY = "<NULL>";
	private static final int DEFAULT_MAX_LENGTH = 16 * 1024 * 1024;

	/** Default parser, BASE64 string input. */
	public static class Base64 extends SmileParser {

		/**
		 * Constructor.
		 *
		 * @param builder The builder for this object.
		 */
		public Base64(Builder builder) {
			super(builder.binaryFormat(BinaryFormat.BASE64));
		}
	}

	/**
	 * Builder class.
	 */
	public static class Builder extends InputStreamParser.Builder<Builder> {

		private static final Cache<HashKey,SmileParser> CACHE = Cache.of(HashKey.class, SmileParser.class).build();

		private int maxLength = DEFAULT_MAX_LENGTH;
		private String nullKeyString = DEFAULT_NULL_KEY;

		/**
		 * Constructor, default settings.
		 */
		protected Builder() {
			consumes("application/x-jackson-smile,application/smile");
			maxLength = env("SmileParser.maxLength", DEFAULT_MAX_LENGTH);
			nullKeyString = env("SmileParser.nullKeyString", DEFAULT_NULL_KEY);
		}

		/**
		 * Copy constructor.
		 *
		 * @param copyFrom The builder to copy from.
		 */
		protected Builder(Builder copyFrom) {
			super(reqnn("copyFrom", copyFrom));
			maxLength = copyFrom.maxLength;
			nullKeyString = copyFrom.nullKeyString;
		}

		/**
		 * Copy constructor.
		 *
		 * @param copyFrom The parser to copy from.
		 */
		protected Builder(SmileParser copyFrom) {
			super(reqnn("copyFrom", copyFrom));
			maxLength = copyFrom.maxLength;
			nullKeyString = copyFrom.nullKeyString;
		}

		/**
		 * Maximum allowed wire-declared length for strings and binary values, and maximum element count for arrays and objects.
		 *
		 * <p>
		 * Guards against input where a small payload declares a huge length.
		 * The default is 16 MiB.  A value of <c>0</c> or less disables the cap.
		 *
		 * @param value The new value for this setting.
		 * @return This object.
		 */
		public Builder maxLength(int value) {
			maxLength = value;
			return this;
		}

		@Override /* Overridden from Context.Builder<?> */
		public SmileParser build() {
			return cache(CACHE).build(SmileParser.class);
		}

		/**
		 * Placeholder name written for a <jk>null</jk> map key.
		 *
		 * <p>
		 * Smile property names are always strings, so a map key equal to this placeholder is read back as <jk>null</jk> when a property name equals this placeholder.
		 * The default is <js>"&lt;NULL&gt;"</js>.
		 *
		 * @param value The placeholder.  A <jk>null</jk> value restores the default.
		 * @return This object.
		 */
		public Builder nullKeyString(String value) {
			nullKeyString = value == null ? DEFAULT_NULL_KEY : value;
			return this;
		}

		@Override /* Overridden from Context.Builder<?> */
		public Builder copy() {
			return new Builder(this);
		}

		@Override /* Overridden from Context.Builder<?> */
		public HashKey hashKey() {
			return HashKey.of(super.hashKey(), maxLength, nullKeyString);
		}
	}

	/** Default parser, spaced-hex string input. */
	public static class SpacedHex extends SmileParser {

		/**
		 * Constructor.
		 *
		 * @param builder The builder for this object.
		 */
		public SpacedHex(Builder builder) {
			super(builder.binaryFormat(BinaryFormat.SPACED_HEX));
		}
	}

	/** Default parser, all default settings. */
	public static final SmileParser DEFAULT = new SmileParser(create());
	/** Default parser, spaced-hex string input. */
	public static final SmileParser DEFAULT_SPACED_HEX = new SpacedHex(create());
	/** Default parser, BASE64 string input. */
	public static final SmileParser DEFAULT_BASE64 = new Base64(create());

	/**
	 * Creates a new builder for this object.
	 *
	 * @return A new builder.
	 */
	public static Builder create() {
		return new Builder();
	}

	private final int maxLength;
	private final String nullKeyString;

	private final Map<ClassMeta<?>,SmileClassMeta> smileClassMetas = new ConcurrentHashMap<>();
	private final Map<BeanPropertyMeta,SmileBeanPropertyMeta> smileBeanPropertyMetas = new ConcurrentHashMap<>();

	/**
	 * Constructor.
	 *
	 * @param builder The builder for this object.
	 */
	public SmileParser(Builder builder) {
		super(builder);
		this.maxLength = builder.maxLength;
		this.nullKeyString = builder.nullKeyString;
	}

	/**
	 * Returns the maximum wire-declared length accepted by this parser.
	 *
	 * @return The maximum length; a value of <c>0</c> or less means no cap.
	 */
	public int getMaxLength() {
		return maxLength;
	}

	/**
	 * Returns the placeholder property name read back as a <jk>null</jk> map key.
	 *
	 * @return The placeholder.
	 */
	public String getNullKeyString() {
		return nullKeyString;
	}

	@Override /* Overridden from Context */
	public Builder copy() {
		return new Builder(this);
	}

	@Override /* Overridden from Context */
	public SmileParserSession.Builder createSession() {
		return SmileParserSession.create(this);
	}

	@Override /* Overridden from SmileMetaProvider */
	public SmileBeanPropertyMeta getSmileBeanPropertyMeta(BeanPropertyMeta bpm) {
		if (bpm == null)
			return SmileBeanPropertyMeta.DEFAULT;
		return smileBeanPropertyMetas.computeIfAbsent(bpm, k -> new SmileBeanPropertyMeta(k.getDelegateFor(), this));
	}

	@Override /* Overridden from SmileMetaProvider */
	public SmileClassMeta getSmileClassMeta(ClassMeta<?> cm) {
		return smileClassMetas.computeIfAbsent(cm, k -> new SmileClassMeta(k, this));
	}

	@Override /* Overridden from Context */
	public SmileParserSession getSession() {
		return createSession().build();
	}
}
