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
package org.apache.juneau.marshall.cbor;

import static org.apache.juneau.commons.utils.Shorts.*;
import static org.apache.juneau.commons.utils.SystemUtils.*;

import java.io.*;
import java.math.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;

import org.apache.juneau.commons.bean.*;
import org.apache.juneau.commons.collections.*;
import org.apache.juneau.marshall.*;
import org.apache.juneau.marshall.annotated.*;
import org.apache.juneau.marshall.serializer.*;
import org.apache.juneau.marshall.stream.*;

/**
 * Serializes POJO models to CBOR (RFC 8949).
 *
 * <h2 class='section'>Media types:</h2>
 *
 * Handles <c>Accept</c> types:  <bc>application/cbor</bc>
 * <p>
 * Produces <c>Content-Type</c> types: <bc>application/cbor</bc>
 *
 * <h2 class='topic'>Description</h2>
 * <p>
 * Java-to-CBOR type mapping:
 * <ul class='spaced-list'>
 * 	<li>Maps and beans → CBOR map (major type 5)
 * 	<li>Collections and arrays → CBOR array (major type 4)
 * 	<li>{@link String} / {@link Enum} → CBOR text string (major type 3, UTF-8)
 * 	<li>{@link Boolean} → CBOR simple values 20/21 (<c>0xF4</c>/<c>0xF5</c>)
 * 	<li>{@link Number} (int, long, float, double) → CBOR compact integers (major types 0/1) or IEEE 754 floats (major type 7)
 * 	<li>{@link Date} / {@link Calendar} / {@link Instant} → ISO 8601 string
 * 	<li>{@link Duration} → ISO 8601 duration string
 * 	<li>{@code byte[]} → CBOR byte string (major type 2)
 * 	<li>{@code null} → CBOR simple value 22 (<c>0xF6</c>)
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
 * 	<jc>// Serialize a bean to CBOR bytes using the default serializer</jc>
 * 	byte[] <jv>cbor</jv> = CborSerializer.<jsf>DEFAULT</jsf>.write(<jv>myBean</jv>);
 *
 * 	<jc>// Custom serializer with bean type properties enabled</jc>
 * 	CborSerializer <jv>s</jv> = CborSerializer.<jsm>create</jsm>().addBeanTypes().build();
 * 	byte[] <jv>cbor</jv> = <jv>s</jv>.write(<jv>myBean</jv>);
 * </p>
 *
 * <h2 class='section'>Round-trip notes:</h2>
 * <ul class='spaced-list'>
 * 	<li>{@link BigInteger} — emitted losslessly as a native CBOR integer when it fits CBOR's integer
 * 		range ({@code -2^64 .. 2^64-1}), otherwise as a lossless decimal string.
 * 	<li>{@link BigDecimal} — emitted as a lossless decimal string (native CBOR has no decimal number
 * 		head without semantic tags).
 * 	<li>The high-level databind path emits definite-length containers; the streaming
 * 		{@link CborTokenWriter} emits indefinite-length containers (both are valid RFC 8949).
 * 	<li>Half-precision float (0xF9) not produced; always uses float32 (0xFA) or float64 (0xFB).
 * 	<li>Semantic tags (major type 6) are not emitted unless {@link Builder#useTags(boolean) useTags(true)}.
 * 		With it on, these tags are written: 2/3 ({@link java.math.BigInteger} beyond {@code ±2^64}), 4 ({@link java.math.BigDecimal}
 * 		as {@code [exponent, mantissa]}), 37 ({@link java.util.UUID}), 32 ({@link java.net.URI}/{@link java.net.URL}), and 0 (RFC 3339 text for
 * 		{@link java.util.Date}, {@link java.util.Calendar}, {@link java.time.Instant}, {@link java.time.OffsetDateTime} and
 * 		{@link java.time.ZonedDateTime}, but only when the configured format produces an RFC 3339 date-time).
 * </ul>
 *
 * <h2 class='section'>Notes:</h2><ul>
 * 	<li class='note'>This class is thread safe and reusable.
 * </ul>
 *
 * <h2 class='section'>See Also:</h2><ul>
 * 	<li class='link'><a class="doclink" href="https://juneau.apache.org/docs/topics/Cbor">CBOR</a>
 * 	<li class='link'><a class="doclink" href="https://www.rfc-editor.org/rfc/rfc8949.html">RFC 8949</a>
 * </ul>
 */
@SuppressWarnings({
	"java:S110", // Inheritance depth acceptable for this class hierarchy
	"java:S1192", // Duplicated literals (argument/property names) read more clearly inline than as constants
	"java:S9149", // Per-format static factories intentionally shadow the parent's.
	"resource" // Closeable resources are owned by the caller's serializer session; Eclipse JDT @Owning warning is by design.
})
public class CborSerializer extends OutputStreamSerializer implements CborMetaProvider, TokenWritable, ArrayRecordWritable, BinaryAnnotatable {

	/** Default serializer, BASE64 string output. */
	public static class Base64 extends CborSerializer {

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

		private static final Cache<HashKey,CborSerializer> CACHE = Cache.of(HashKey.class, CborSerializer.class).build();

		private boolean addBeanTypesCbor;
		private boolean useTags;

		/**
		 * Constructor, default settings.
		 */
		protected Builder() {
			produces("application/cbor");
			addBeanTypesCbor = env("CborSerializer.addBeanTypesCbor", false);
			useTags = env("CborSerializer.useTags", false);
		}

		/**
		 * Copy constructor.
		 *
		 * @param copyFrom The builder to copy from.
		 */
		protected Builder(Builder copyFrom) {
			super(reqnn("copyFrom", copyFrom));
			addBeanTypesCbor = copyFrom.addBeanTypesCbor;
			useTags = copyFrom.useTags;
		}

		/**
		 * Copy constructor.
		 *
		 * @param copyFrom The serializer to copy from.
		 */
		protected Builder(CborSerializer copyFrom) {
			super(reqnn("copyFrom", copyFrom));
			addBeanTypesCbor = copyFrom.addBeanTypesCbor;
			useTags = copyFrom.useTags;
		}

		/**
		 * Add <js>"_type"</js> properties when needed.
		 *
		 * @return This object.
		 */
		public Builder addBeanTypesCbor() {
			return addBeanTypesCbor(true);
		}

		/**
		 * Same as {@link #addBeanTypesCbor()} but allows you to explicitly specify the value.
		 *
		 * @param value The value for this setting.
		 * @return This object.
		 */
		public Builder addBeanTypesCbor(boolean value) {
			addBeanTypesCbor = value;
			return this;
		}

		/**
		 * Write CBOR semantic tags for big integers, big decimals, UUIDs, URIs and RFC 3339 date-times.
		 *
		 * <p>
		 * See the class description for the exact list of tags.  Default output (<jk>false</jk>) is unchanged.
		 *
		 * @return This object.
		 */
		public Builder useTags() {
			return useTags(true);
		}

		/**
		 * Same as {@link #useTags()} but allows you to explicitly specify the value.
		 *
		 * @param value The value for this setting.
		 * @return This object.
		 */
		public Builder useTags(boolean value) {
			useTags = value;
			return this;
		}

		@Override /* Overridden from Context.Builder<?> */
		public Builder copy() {
			return new Builder(this);
		}

		@Override /* Overridden from Context.Builder<?> */
		public CborSerializer build() {
			return cache(CACHE).build(CborSerializer.class);
		}

		@Override /* Overridden from Context.Builder<?> */
		public HashKey hashKey() {
			return HashKey.of(super.hashKey(), addBeanTypesCbor, useTags);
		}
	}

	/** Default serializer, spaced-hex string output. */
	public static class SpacedHex extends CborSerializer {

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
	public static final CborSerializer DEFAULT = new CborSerializer(create());
	/** Default serializer, spaced-hex string output. */
	public static final CborSerializer DEFAULT_SPACED_HEX = new SpacedHex(create());
	/** Default serializer, BASE64 string output. */
	public static final CborSerializer DEFAULT_BASE64 = new Base64(create());

	/**
	 * Creates a new builder for this object.
	 *
	 * @return A new builder.
	 */
	public static Builder create() {
		return new Builder();
	}

	protected final boolean addBeanTypesCbor;
	protected final boolean useTags;

	private final Map<BeanPropertyMeta,CborBeanPropertyMeta> cborBeanPropertyMetas = new ConcurrentHashMap<>();
	private final Map<ClassMeta<?>,CborClassMeta> cborClassMetas = new ConcurrentHashMap<>();

	/**
	 * Constructor.
	 *
	 * @param builder The builder for this object.
	 */
	public CborSerializer(Builder builder) {
		super(builder);
		this.addBeanTypesCbor = builder.addBeanTypesCbor;
		this.useTags = builder.useTags;
	}

	@Override /* Overridden from Context */
	public Builder copy() {
		return new Builder(this);
	}

	@Override /* Overridden from Context */
	public CborSerializerSession.Builder createSession() {
		return CborSerializerSession.create(this);
	}

	@Override /* Overridden from CborMetaProvider */
	public CborBeanPropertyMeta getCborBeanPropertyMeta(BeanPropertyMeta bpm) {
		if (bpm == null)
			return CborBeanPropertyMeta.DEFAULT;
		return cborBeanPropertyMetas.computeIfAbsent(bpm, k -> new CborBeanPropertyMeta(k.getDelegateFor(), this));
	}

	@Override /* Overridden from CborMetaProvider */
	public CborClassMeta getCborClassMeta(ClassMeta<?> cm) {
		return cborClassMetas.computeIfAbsent(cm, k -> new CborClassMeta(k, this));
	}

	@Override /* Overridden from Context */
	public CborSerializerSession getSession() {
		return createSession().build();
	}

	/**
	 * Convenience delegator that opens a {@link CborTokenWriter} over the output using
	 * <b>default session arguments</b> (mirrors {@link #write(Object)}).
	 *
	 * <p>
	 * The real implementation lives on {@link CborSerializerSession#writeTokens(Object)}.
	 * Callers that need request-derived configuration (locale, timezone, schema, swaps) should
	 * call {@link #createSession()} and invoke
	 * {@link CborSerializerSession#writeTokens(Object)} on the built session instead.
	 *
	 * @param output The output.  Accepts {@link OutputStream} or {@link File}.
	 * @return A new {@link CborTokenWriter}.
	 * @throws IOException If the output type is not supported or could not be opened.
	 */
	@Override /* TokenWritable */
	public TokenWriter writeTokens(Object output) throws IOException {
		return getSession().writeTokens(output);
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
		return addBeanTypesCbor || super.isAddBeanTypes();
	}

	@Override /* Overridden from OutputStreamSerializer */
	protected FluentMap<String,Object> properties() {
		return super.properties()
			.a("addBeanTypesCbor", addBeanTypesCbor)
			.a("useTags", useTags);
	}

	/**
	 * Convenience delegator for the streaming array-element {@link RecordWriter} (uses default
	 * session args; see {@link #writeTokens(Object)}).  Real impl on
	 * {@link CborSerializerSession#writeArrayRecords(Object)}.
	 *
	 * @param output The output.
	 * @return A new element-streamed {@link RecordWriter}.
	 * @throws IOException If a problem occurred opening the underlying output.
	 */
	@Override /* ArrayRecordWritable */
	public RecordWriter writeArrayRecords(Object output) throws IOException {
		return getSession().writeArrayRecords(output);
	}
}
