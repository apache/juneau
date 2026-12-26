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
package org.apache.juneau.marshall.ion;

import static org.apache.juneau.commons.utils.Shorts.*;
import static org.apache.juneau.commons.utils.SystemUtils.*;

import java.util.*;
import java.util.concurrent.*;

import org.apache.juneau.commons.bean.*;
import org.apache.juneau.commons.collections.*;
import org.apache.juneau.marshall.*;
import org.apache.juneau.marshall.parser.*;

/**
 * Parses Ion 1.0 binary into POJO models.
 *
 * <h2 class='section'>Media types:</h2>
 *
 * Handles <c>Content-Type</c> types: <bc>application/ion</bc>
 *
 * <h2 class='topic'>Description</h2>
 * <p>
 * Reads documents written by {@link IonBinarySerializer} or by any other conforming Ion 1.0 writer.
 * Symbols are read as strings, s-expressions as lists, clobs as byte arrays, timestamps as ISO 8601 text, typed nulls as null,
 * and annotations are read and discarded.  Ion 1.1 is not supported.
 *
 * <h2 class='section'>Notes:</h2><ul>
 * 	<li class='note'>This class is thread safe and reusable.
 * 	<li class='note'>Wire-declared string, blob and element counts are bounded by {@link Builder#maxLength(int) maxLength} (bytes).
 * 	<li class='note'>Streaming token and record interfaces are not supported.
 * </ul>
 *
 * <h2 class='section'>See Also:</h2><ul>
 * 	<li class='link'><a class="doclink" href="https://juneau.apache.org/docs/topics/Ion">Ion</a>
 * </ul>
 */
@SuppressWarnings({
	"java:S110", // Inheritance depth acceptable for this class hierarchy
	"java:S1192", // Duplicated literals (argument/property names) read more clearly inline than as constants
	"java:S9149" // Per-format static factories intentionally shadow the parent's.
})
public class IonBinaryParser extends InputStreamParser implements IonMetaProvider {

	private static final String DEFAULT_NULL_KEY = "<NULL>";
	private static final int DEFAULT_MAX_LENGTH = 16 * 1024 * 1024;
	private static final int DEFAULT_MAX_SYMBOLS = 1_000_000;

	/** Default parser, BASE64 string input. */
	public static class Base64 extends IonBinaryParser {

		/**
		 * Constructor.
		 *
		 * @param builder The builder for this object.
		 */
		public Base64(Builder builder) {
			super(builder.binaryFormat(BinaryFormat.BASE64));
		}
	}

	/** Default parser, spaced-hex string input. */
	public static class SpacedHex extends IonBinaryParser {

		/**
		 * Constructor.
		 *
		 * @param builder The builder for this object.
		 */
		public SpacedHex(Builder builder) {
			super(builder.binaryFormat(BinaryFormat.SPACED_HEX));
		}
	}

	/**
	 * Builder class.
	 */
	public static class Builder extends InputStreamParser.Builder<Builder> {

		private static final Cache<HashKey,IonBinaryParser> CACHE = Cache.of(HashKey.class, IonBinaryParser.class).build();

		private int maxLength = DEFAULT_MAX_LENGTH;
		private String nullKeyString = DEFAULT_NULL_KEY;
		private int maxSymbols = DEFAULT_MAX_SYMBOLS;


		/**
		 * Constructor, default settings.
		 */
		protected Builder() {
			consumes("application/ion");
			maxLength = env("IonBinaryParser.maxLength", DEFAULT_MAX_LENGTH);
			nullKeyString = env("IonBinaryParser.nullKeyString", DEFAULT_NULL_KEY);
			maxSymbols = env("IonBinaryParser.maxSymbols", DEFAULT_MAX_SYMBOLS);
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
			maxSymbols = copyFrom.maxSymbols;
		}

		/**
		 * Copy constructor.
		 *
		 * @param copyFrom The parser to copy from.
		 */
		protected Builder(IonBinaryParser copyFrom) {
			super(reqnn("copyFrom", copyFrom));
			maxLength = copyFrom.maxLength;
			nullKeyString = copyFrom.nullKeyString;
			maxSymbols = copyFrom.maxSymbols;
		}

		/**
		 * Maximum length of a single string, blob or token, and maximum element count of a container.
		 *
		 * <p>
		 * Measured in bytes.  Default is <c>16,777,216</c>.  A value of zero or less removes the cap.
		 *
		 * @param value The new value for this property.
		 * @return This object.
		 */
		public Builder maxLength(int value) {
			maxLength = value;
			return this;
		}

		/**
		 * Maximum number of symbols a local symbol table may declare.
		 *
		 * <p>
		 * Default is <c>1,000,000</c>.  A value of zero or less removes the cap.
		 *
		 * @param value The new value for this property.
		 * @return This object.
		 */
		public Builder maxSymbols(int value) {
			maxSymbols = value;
			return this;
		}

		/**
		 * Placeholder that is read back as a <jk>null</jk> map key.
		 *
		 * <p>
		 * Default is <js>"&lt;NULL&gt;"</js>.
		 *
		 * @param value The placeholder.  A <jk>null</jk> value restores the default.
		 * @return This object.
		 */
		public Builder nullKeyString(String value) {
			nullKeyString = or(value, DEFAULT_NULL_KEY);
			return this;
		}

		@Override /* Overridden from Context.Builder<?> */
		public IonBinaryParser build() {
			return cache(CACHE).build(IonBinaryParser.class);
		}

		@Override /* Overridden from Context.Builder<?> */
		public Builder copy() {
			return new Builder(this);
		}

		@Override /* Overridden from Context.Builder<?> */
		public HashKey hashKey() {
			return HashKey.of(super.hashKey(), maxLength, nullKeyString, maxSymbols);
		}
	}

	/** Default parser. */
	public static final IonBinaryParser DEFAULT = new IonBinaryParser(create());

	/** Default parser, spaced-hex string input. */
	public static final IonBinaryParser DEFAULT_SPACED_HEX = new SpacedHex(create());

	/** Default parser, BASE64 string input. */
	public static final IonBinaryParser DEFAULT_BASE64 = new Base64(create());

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
	private final int maxSymbols;

	private final Map<ClassMeta<?>,IonClassMeta> ionClassMetas = new ConcurrentHashMap<>();
	private final Map<BeanPropertyMeta,IonBeanPropertyMeta> ionBeanPropertyMetas = new ConcurrentHashMap<>();

	/**
	 * Constructor.
	 *
	 * @param builder The builder for this object.
	 */
	public IonBinaryParser(Builder builder) {
		super(builder);
		this.maxLength = builder.maxLength;
		this.nullKeyString = builder.nullKeyString;
		this.maxSymbols = builder.maxSymbols;
	}

	/**
	 * Returns the maximum length of a single string, blob or token, and the maximum element count of a container.
	 *
	 * @return The maximum length.
	 */
	public int getMaxLength() {
		return maxLength;
	}

	/**
	 * Returns the maximum number of symbols a local symbol table may declare.
	 *
	 * @return The maximum symbol count.
	 */
	public int getMaxSymbols() {
		return maxSymbols;
	}

	/**
	 * Returns the placeholder that is read back as a <jk>null</jk> map key.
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
	public IonBinaryParserSession.Builder createSession() {
		return IonBinaryParserSession.create(this);
	}

	@Override /* Overridden from IonMetaProvider */
	public IonBeanPropertyMeta getIonBeanPropertyMeta(BeanPropertyMeta bpm) {
		if (bpm == null)
			return IonBeanPropertyMeta.DEFAULT;
		return ionBeanPropertyMetas.computeIfAbsent(bpm, k -> new IonBeanPropertyMeta(k.getDelegateFor(), this));
	}

	@Override /* Overridden from IonMetaProvider */
	public IonClassMeta getIonClassMeta(ClassMeta<?> cm) {
		return ionClassMetas.computeIfAbsent(cm, k -> new IonClassMeta(k, this));
	}

	@Override /* Overridden from Context */
	public IonBinaryParserSession getSession() {
		return createSession().build();
	}
}
