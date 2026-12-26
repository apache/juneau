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
import static org.apache.juneau.commons.utils.SystemUtils.*;

import java.util.*;
import java.util.concurrent.*;

import org.apache.juneau.commons.bean.*;
import org.apache.juneau.commons.collections.*;
import org.apache.juneau.marshall.*;
import org.apache.juneau.marshall.parser.*;

/**
 * Parses Apache Avro Object Container Files (embedded schema, version 1) into POJO models.
 *
 * <h2 class='section'>Media types:</h2>
 *
 * Handles <c>Content-Type</c> types: <bc>application/avro</bc>, <bc>avro/binary</bc>
 *
 * <h2 class='topic'>Description</h2>
 * <p>
 * Reads files written by {@link AvroSerializer} or by any other conforming Avro writer.  The reader schema is the
 * writer schema embedded in the file header; records become beans or maps, arrays become collections, and unions are
 * resolved to the branch actually written.  Block codecs <c>null</c> and <c>deflate</c> are supported.
 *
 * <p>
 * The <c>juneau.root</c> metadata entry written by {@link AvroSerializer} selects between a single root value and a
 * root list (one datum per element).  Without it, a collection or array target receives all data as a list and any
 * other target receives the single datum.
 *
 * <h2 class='section'>Behavior-specific subclasses:</h2>
 * <ul class='spaced-list'>
 * 	<li>{@link SpacedHex} — Parses spaced-hex text input
 * 	<li>{@link Base64} — Parses Base64 text input
 * </ul>
 *
 * <h2 class='section'>Notes:</h2><ul>
 * 	<li class='note'>This class is thread safe and reusable.
 * 	<li class='note'>Declared lengths and counts are bounded by {@link Builder#maxLength(int) maxLength},
 * 		{@link Builder#maxElements(int) maxElements} and {@link Builder#maxSchemaLength(int) maxSchemaLength};
 * 		a declared size never drives an allocation larger than the data actually present.
 * 	<li class='note'>Schema features that do not affect the data layout (aliases, defaults, docs, logical types) are ignored.
 * 	<li class='note'>Codecs other than <c>null</c> and <c>deflate</c> are rejected.
 * </ul>
 *
 * <h2 class='section'>See Also:</h2><ul>
 * 	<li class='link'><a class="doclink" href="https://juneau.apache.org/docs/topics/Avro">Avro</a>
 * </ul>
 */
@SuppressWarnings({
	"java:S110", // Inheritance depth acceptable for this class hierarchy
	"java:S1192", // Duplicated literals (argument/property names) read more clearly inline than as constants
	"java:S9149" // Per-format static factories intentionally shadow the parent's.
})
public class AvroParser extends InputStreamParser implements AvroMetaProvider {

	private static final String DEFAULT_NULL_KEY = "<NULL>";
	private static final int DEFAULT_MAX_LENGTH = 16 * 1024 * 1024;
	private static final int DEFAULT_MAX_ELEMENTS = 1_000_000;
	private static final int DEFAULT_MAX_SCHEMA_LENGTH = 1024 * 1024;

	/** Default parser, BASE64 string input. */
	public static class Base64 extends AvroParser {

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

		private static final Cache<HashKey,AvroParser> CACHE = Cache.of(HashKey.class, AvroParser.class).build();

		private int maxLength = DEFAULT_MAX_LENGTH;
		private int maxElements = DEFAULT_MAX_ELEMENTS;
		private int maxSchemaLength = DEFAULT_MAX_SCHEMA_LENGTH;
		private String nullKeyString = DEFAULT_NULL_KEY;

		/**
		 * Constructor, default settings.
		 */
		protected Builder() {
			consumes("application/avro,avro/binary");
			maxLength = env("AvroParser.maxLength", DEFAULT_MAX_LENGTH);
			maxElements = env("AvroParser.maxElements", DEFAULT_MAX_ELEMENTS);
			maxSchemaLength = env("AvroParser.maxSchemaLength", DEFAULT_MAX_SCHEMA_LENGTH);
			nullKeyString = env("AvroParser.nullKeyString", DEFAULT_NULL_KEY);
		}

		/**
		 * Copy constructor.
		 *
		 * @param copyFrom The builder to copy from.
		 */
		protected Builder(Builder copyFrom) {
			super(reqnn("copyFrom", copyFrom));
			maxLength = copyFrom.maxLength;
			maxElements = copyFrom.maxElements;
			maxSchemaLength = copyFrom.maxSchemaLength;
			nullKeyString = copyFrom.nullKeyString;
		}

		/**
		 * Copy constructor.
		 *
		 * @param copyFrom The parser to copy from.
		 */
		protected Builder(AvroParser copyFrom) {
			super(reqnn("copyFrom", copyFrom));
			maxLength = copyFrom.maxLength;
			maxElements = copyFrom.maxElements;
			maxSchemaLength = copyFrom.maxSchemaLength;
			nullKeyString = copyFrom.nullKeyString;
		}

		/**
		 * Maximum allowed length, in bytes, of a block, string or byte sequence (after decompression).
		 *
		 * <p>
		 * Default is 16 MiB.  A value of 0 or less disables the cap.
		 *
		 * @param value The maximum length.
		 * @return This object.
		 */
		public Builder maxLength(int value) {
			maxLength = value;
			return this;
		}

		/**
		 * Maximum allowed number of elements in a block, array or map, and of data in a container.
		 *
		 * <p>
		 * Default is 1,000,000.  A value of 0 or less disables the cap.
		 *
		 * @param value The maximum number of elements.
		 * @return This object.
		 */
		public Builder maxElements(int value) {
			maxElements = value;
			return this;
		}

		/**
		 * Maximum allowed length, in bytes, of the schema JSON in the file header.
		 *
		 * <p>
		 * Default is 1 MiB.  A value of 0 or less disables the cap.
		 *
		 * @param value The maximum schema length.
		 * @return This object.
		 */
		public Builder maxSchemaLength(int value) {
			maxSchemaLength = value;
			return this;
		}

		/**
		 * Placeholder name read as a <jk>null</jk> map key.
		 *
		 * <p>
		 * The default is <js>"&lt;NULL&gt;"</js>.
		 *
		 * @param value The placeholder.  A <jk>null</jk> value restores the default.
		 * @return This object.
		 */
		public Builder nullKeyString(String value) {
			nullKeyString = or(value, DEFAULT_NULL_KEY);
			return this;
		}

		@Override /* Overridden from Context.Builder<?> */
		public AvroParser build() {
			return cache(CACHE).build(AvroParser.class);
		}

		@Override /* Overridden from Context.Builder<?> */
		public Builder copy() {
			return new Builder(this);
		}

		@Override /* Overridden from Context.Builder<?> */
		public HashKey hashKey() {
			return HashKey.of(super.hashKey(), maxLength, maxElements, maxSchemaLength, nullKeyString);
		}
	}

	/** Default parser, spaced-hex string input. */
	public static class SpacedHex extends AvroParser {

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
	public static final AvroParser DEFAULT = new AvroParser(create());
	/** Default parser, spaced-hex string input. */
	public static final AvroParser DEFAULT_SPACED_HEX = new SpacedHex(create());
	/** Default parser, BASE64 string input. */
	public static final AvroParser DEFAULT_BASE64 = new Base64(create());

	/**
	 * Creates a new builder for this object.
	 *
	 * @return A new builder.
	 */
	public static Builder create() {
		return new Builder();
	}

	private final int maxLength;
	private final int maxElements;
	private final int maxSchemaLength;
	private final String nullKeyString;

	private final Map<ClassMeta<?>,AvroClassMeta> avroClassMetas = new ConcurrentHashMap<>();
	private final Map<BeanPropertyMeta,AvroBeanPropertyMeta> avroBeanPropertyMetas = new ConcurrentHashMap<>();

	/**
	 * Constructor.
	 *
	 * @param builder The builder for this object.
	 */
	public AvroParser(Builder builder) {
		super(builder);
		this.maxLength = builder.maxLength;
		this.maxElements = builder.maxElements;
		this.maxSchemaLength = builder.maxSchemaLength;
		this.nullKeyString = builder.nullKeyString;
	}

	/**
	 * Returns the maximum block, string and byte sequence length.
	 *
	 * @return The maximum length.
	 */
	public int getMaxLength() {
		return maxLength;
	}

	/**
	 * Returns the maximum number of elements.
	 *
	 * @return The maximum number of elements.
	 */
	public int getMaxElements() {
		return maxElements;
	}

	/**
	 * Returns the maximum schema length.
	 *
	 * @return The maximum schema length.
	 */
	public int getMaxSchemaLength() {
		return maxSchemaLength;
	}

	/**
	 * Returns the placeholder read as a <jk>null</jk> map key.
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
	public AvroParserSession.Builder createSession() {
		return AvroParserSession.create(this);
	}

	@Override /* Overridden from AvroMetaProvider */
	public AvroBeanPropertyMeta getAvroBeanPropertyMeta(BeanPropertyMeta bpm) {
		if (bpm == null)
			return AvroBeanPropertyMeta.DEFAULT;
		return avroBeanPropertyMetas.computeIfAbsent(bpm, k -> new AvroBeanPropertyMeta(k.getDelegateFor(), this));
	}

	@Override /* Overridden from AvroMetaProvider */
	public AvroClassMeta getAvroClassMeta(ClassMeta<?> cm) {
		return avroClassMetas.computeIfAbsent(cm, k -> new AvroClassMeta(k, this));
	}

	@Override /* Overridden from Context */
	public AvroParserSession getSession() {
		return createSession().build();
	}
}
