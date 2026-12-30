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

import java.time.*;
import java.util.*;
import java.util.concurrent.*;

import org.apache.juneau.commons.bean.*;
import org.apache.juneau.commons.collections.*;
import org.apache.juneau.marshall.*;
import org.apache.juneau.marshall.annotated.*;
import org.apache.juneau.marshall.serializer.*;

/**
 * Serializes POJO models to Smile, the binary encoding of the JSON data model.
 *
 * <h2 class='section'>Media types:</h2>
 *
 * Handles <c>Accept</c> types:  <bc>application/x-jackson-smile</bc>, <bc>application/smile</bc>
 * <p>
 * Produces <c>Content-Type</c> types: <bc>application/x-jackson-smile</bc>
 *
 * <h2 class='topic'>Description</h2>
 * <p>
 * Java-to-Smile type mapping:
 * <ul class='spaced-list'>
 * 	<li>Maps and beans → Smile object
 * 	<li>Collections and arrays → Smile array
 * 	<li>{@link String} / {@link Enum} → Smile string (ASCII or Unicode form)
 * 	<li>{@link Boolean} → Smile <c>true</c> / <c>false</c> tokens
 * 	<li>{@link Number} → Smile small int, 32-bit int, 64-bit long, float, double, big integer or big decimal
 * 	<li>{@link Date} / {@link Calendar} / {@link Instant} → ISO 8601 string
 * 	<li>{@link Duration} → ISO 8601 duration string
 * 	<li>{@code byte[]} → Smile binary (7-bit safe by default, raw when {@link Builder#rawBinary() rawBinary} is set)
 * 	<li>{@code null} → Smile null token
 * 	<li>All other types → fallback to {@code toString()} as string
 * </ul>
 *
 * <h2 class='section'>Behavior-specific subclasses:</h2>
 * <ul class='spaced-list'>
 * 	<li>{@link SpacedHex} — Spaced-hex text output for debugging
 * 	<li>{@link Base64} — Base64 text output
 * </ul>
 *
 * <h2 class='section'>Example:</h2>
 * <p class='bjava'>
 * 	<jc>// Serialize a bean to Smile bytes using the default serializer</jc>
 * 	byte[] <jv>smile</jv> = SmileSerializer.<jsf>DEFAULT</jsf>.write(<jv>myBean</jv>);
 *
 * 	<jc>// Custom serializer that back-references repeated string values</jc>
 * 	SmileSerializer <jv>s</jv> = SmileSerializer.<jsm>create</jsm>().sharedStrings().build();
 * 	byte[] <jv>smile</jv> = <jv>s</jv>.write(<jv>myBean</jv>);
 * </p>
 *
 * <h2 class='section'>Notes:</h2><ul>
 * 	<li class='note'>This class is thread safe and reusable.
 * 	<li class='note'>Property names and string values are written as UTF-8; a lone surrogate is written as <c>?</c>.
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
public class SmileSerializer extends OutputStreamSerializer implements SmileMetaProvider, BinaryAnnotatable {

	private static final String DEFAULT_NULL_KEY = "<NULL>";

	/** Default serializer, BASE64 string output. */
	public static class Base64 extends SmileSerializer {

		/**
		 * Constructor.
		 *
		 * @param builder The builder for this object.
		 */
		public Base64(Builder builder) {
			super(reqnn("builder", builder).binaryFormat(BinaryFormat.BASE64));
		}
	}

	/**
	 * Builder class.
	 */
	public static class Builder extends OutputStreamSerializer.Builder<Builder> {

		private static final Cache<HashKey,SmileSerializer> CACHE = Cache.of(HashKey.class, SmileSerializer.class).build();

		private boolean addBeanTypesSmile;
		private boolean sharedNames;
		private boolean sharedStrings;
		private boolean rawBinary;
		private boolean endMarker;
		private String nullKeyString = DEFAULT_NULL_KEY;

		/**
		 * Constructor, default settings.
		 */
		protected Builder() {
			produces("application/x-jackson-smile");
			accept("application/x-jackson-smile,application/smile");
			addBeanTypesSmile = env("SmileSerializer.addBeanTypesSmile", false);
			sharedNames = env("SmileSerializer.sharedNames", true);
			sharedStrings = env("SmileSerializer.sharedStrings", false);
			rawBinary = env("SmileSerializer.rawBinary", false);
			endMarker = env("SmileSerializer.endMarker", false);
			nullKeyString = env("SmileSerializer.nullKeyString", DEFAULT_NULL_KEY);
		}

		/**
		 * Copy constructor.
		 *
		 * @param copyFrom The builder to copy from.
		 */
		protected Builder(Builder copyFrom) {
			super(reqnn("copyFrom", copyFrom));
			addBeanTypesSmile = copyFrom.addBeanTypesSmile;
			sharedNames = copyFrom.sharedNames;
			sharedStrings = copyFrom.sharedStrings;
			rawBinary = copyFrom.rawBinary;
			endMarker = copyFrom.endMarker;
			nullKeyString = copyFrom.nullKeyString;
		}

		/**
		 * Copy constructor.
		 *
		 * @param copyFrom The serializer to copy from.
		 */
		protected Builder(SmileSerializer copyFrom) {
			super(reqnn("copyFrom", copyFrom));
			addBeanTypesSmile = copyFrom.addBeanTypesSmile;
			sharedNames = copyFrom.sharedNames;
			sharedStrings = copyFrom.sharedStrings;
			rawBinary = copyFrom.rawBinary;
			endMarker = copyFrom.endMarker;
			nullKeyString = copyFrom.nullKeyString;
		}

		/**
		 * Add <js>"_type"</js> properties when needed.
		 *
		 * @return This object.
		 */
		public Builder addBeanTypesSmile() {
			return addBeanTypesSmile(true);
		}

		/**
		 * Same as {@link #addBeanTypesSmile()} but allows you to explicitly specify the value.
		 *
		 * @param value The value for this setting.
		 * @return This object.
		 */
		public Builder addBeanTypesSmile(boolean value) {
			addBeanTypesSmile = value;
			return this;
		}

		/**
		 * Back-reference repeated property names.
		 *
		 * <p>
		 * Enabled by default.
		 *
		 * @return This object.
		 */
		public Builder sharedNames() {
			return sharedNames(true);
		}

		/**
		 * Same as {@link #sharedNames()} but allows you to explicitly specify the value.
		 *
		 * @param value The value for this setting.
		 * @return This object.
		 */
		public Builder sharedNames(boolean value) {
			sharedNames = value;
			return this;
		}

		/**
		 * Back-reference repeated short string values (up to 64 bytes of UTF-8).
		 *
		 * <p>
		 * Disabled by default.
		 *
		 * @return This object.
		 */
		public Builder sharedStrings() {
			return sharedStrings(true);
		}

		/**
		 * Same as {@link #sharedStrings()} but allows you to explicitly specify the value.
		 *
		 * @param value The value for this setting.
		 * @return This object.
		 */
		public Builder sharedStrings(boolean value) {
			sharedStrings = value;
			return this;
		}

		/**
		 * Write byte arrays as raw bytes instead of the 7-bit safe encoding.
		 *
		 * <p>
		 * Disabled by default.  Parsers accept both forms regardless of this setting.
		 *
		 * @return This object.
		 */
		public Builder rawBinary() {
			return rawBinary(true);
		}

		/**
		 * Same as {@link #rawBinary()} but allows you to explicitly specify the value.
		 *
		 * @param value The value for this setting.
		 * @return This object.
		 */
		public Builder rawBinary(boolean value) {
			rawBinary = value;
			return this;
		}

		/**
		 * Write the optional end-of-content marker after the root value.
		 *
		 * <p>
		 * Disabled by default.
		 *
		 * @return This object.
		 */
		public Builder endMarker() {
			return endMarker(true);
		}

		/**
		 * Same as {@link #endMarker()} but allows you to explicitly specify the value.
		 *
		 * @param value The value for this setting.
		 * @return This object.
		 */
		public Builder endMarker(boolean value) {
			endMarker = value;
			return this;
		}

		@Override /* Overridden from Context.Builder<?> */
		public Builder copy() {
			return new Builder(this);
		}

		@Override /* Overridden from Context.Builder<?> */
		public SmileSerializer build() {
			return cache(CACHE).build(SmileSerializer.class);
		}

		/**
		 * Placeholder name written for a <jk>null</jk> map key.
		 *
		 * <p>
		 * Smile property names are always strings, so a <jk>null</jk> map key is written as this placeholder and
		 * read back as <jk>null</jk> by a parser using the same value.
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
		public HashKey hashKey() {
			return HashKey.of(super.hashKey(), addBeanTypesSmile, sharedNames, sharedStrings, rawBinary, endMarker, nullKeyString);
		}
	}

	/** Default serializer, spaced-hex string output. */
	public static class SpacedHex extends SmileSerializer {

		/**
		 * Constructor.
		 *
		 * @param builder The builder for this object.
		 */
		public SpacedHex(Builder builder) {
			super(builder.binaryFormat(BinaryFormat.SPACED_HEX));
		}
	}

	/** Default serializer, all default settings. */
	public static final SmileSerializer DEFAULT = new SmileSerializer(create());
	/** Default serializer, spaced-hex string output. */
	public static final SmileSerializer DEFAULT_SPACED_HEX = new SpacedHex(create());
	/** Default serializer, BASE64 string output. */
	public static final SmileSerializer DEFAULT_BASE64 = new Base64(create());

	/**
	 * Creates a new builder for this object.
	 *
	 * @return A new builder.
	 */
	public static Builder create() {
		return new Builder();
	}

	protected final boolean addBeanTypesSmile;
	protected final boolean sharedNames;
	protected final boolean sharedStrings;
	protected final boolean rawBinary;
	protected final String nullKeyString;
	protected final boolean endMarker;

	private final Map<BeanPropertyMeta,SmileBeanPropertyMeta> smileBeanPropertyMetas = new ConcurrentHashMap<>();
	private final Map<ClassMeta<?>,SmileClassMeta> smileClassMetas = new ConcurrentHashMap<>();

	/**
	 * Constructor.
	 *
	 * @param builder The builder for this object.
	 */
	public SmileSerializer(Builder builder) {
		super(builder);
		this.addBeanTypesSmile = builder.addBeanTypesSmile;
		this.sharedNames = builder.sharedNames;
		this.sharedStrings = builder.sharedStrings;
		this.rawBinary = builder.rawBinary;
		this.endMarker = builder.endMarker;
		this.nullKeyString = builder.nullKeyString;
	}

	@Override /* Overridden from Context */
	public Builder copy() {
		return new Builder(this);
	}

	@Override /* Overridden from Context */
	public SmileSerializerSession.Builder createSession() {
		return SmileSerializerSession.create(this);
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
	public SmileSerializerSession getSession() {
		return createSession().build();
	}

	/**
	 * Serializes the specified object using default session arguments and reports what each byte range of the output means.
	 *
	 * <p>
	 * The bytes are identical to those produced by {@link #write(Object)}.
	 *
	 * @param o The object to serialize.
	 * @return The bytes together with their segments.  Never <jk>null</jk>.
	 * @throws SerializeException If a problem occurred trying to convert the output.
	 */
	@Override /* BinaryAnnotatable */
	public AnnotatedBinary annotate(Object o) throws SerializeException {
		return getSession().annotate(o);
	}

	@Override
	protected final boolean isAddBeanTypes() {
		return addBeanTypesSmile || super.isAddBeanTypes();
	}

	@Override /* Overridden from OutputStreamSerializer */
	protected FluentMap<String,Object> properties() {
		return super.properties()
			.a("addBeanTypesSmile", addBeanTypesSmile)
			.a("sharedNames", sharedNames)
			.a("sharedStrings", sharedStrings)
			.a("rawBinary", rawBinary)
			.a("endMarker", endMarker)
			.a("nullKeyString", nullKeyString);
	}
}
