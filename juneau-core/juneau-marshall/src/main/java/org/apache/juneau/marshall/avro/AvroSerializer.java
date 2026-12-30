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
import org.apache.juneau.marshall.annotated.*;
import org.apache.juneau.marshall.serializer.*;

/**
 * Serializes POJO models to Apache Avro Object Container Files (embedded schema, version 1).
 *
 * <h2 class='section'>Media types:</h2>
 *
 * Handles <c>Accept</c> types:  <bc>application/avro</bc>, <bc>avro/binary</bc>
 * <p>
 * Produces <c>Content-Type</c> types: <bc>application/avro</bc>
 *
 * <h2 class='topic'>Description</h2>
 * <p>
 * The schema is derived from the data and written into the file header, so the output can be read by any Avro reader.
 * Java-to-Avro type mapping:
 * <ul class='spaced-list'>
 * 	<li>Beans → Avro record (fields in bean property order; the record name is the class name)
 * 	<li>Maps → Avro map (keys are written as strings)
 * 	<li>Collections and arrays → Avro array
 * 	<li>{@link String} and other text-like types (dates, URIs, UUIDs, characters, big numbers) → Avro string
 * 	<li>{@link Boolean} → boolean; byte, short and int → int; long → long; float → float; double and other numbers → double
 * 	<li>{@code byte[]} → Avro bytes
 * 	<li>{@link Enum} → Avro enum when every constant is a valid Avro name and serializes as its name; otherwise string
 * 	<li>Every reference-typed position is nullable, written as a union of <c>null</c> and the type
 * </ul>
 *
 * <p>
 * A root bean, map or scalar is written as one datum; a root collection or array is written as one datum per element.
 * The custom <c>juneau.root</c> metadata entry records which, so a list round-trips even when it holds one element.
 *
 * <h2 class='section'>Behavior-specific subclasses:</h2>
 * <ul class='spaced-list'>
 * 	<li>{@link SpacedHex} — Spaced-hex text output for debugging
 * 	<li>{@link Base64} — Base64 text output
 * </ul>
 *
 * <h2 class='section'>Notes:</h2><ul>
 * 	<li class='note'>This class is thread safe and reusable.
 * 	<li class='note'>Properties of one bean type must be written with the same property set at every position.
 * 	<li class='note'>Values of different Avro types at one position (e.g. an <c>Integer</c> and a <c>Long</c> in one list) are rejected.
 * 	<li class='note'>Supported block codecs: <c>null</c> and <c>deflate</c>.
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
public class AvroSerializer extends OutputStreamSerializer implements AvroMetaProvider, BinaryAnnotatable {

	private static final String DEFAULT_NULL_KEY = "<NULL>";
	private static final int DEFAULT_BLOCK_SIZE = 64 * 1024;

	/** Default serializer, BASE64 string output. */
	public static class Base64 extends AvroSerializer {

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

		private static final Cache<HashKey,AvroSerializer> CACHE = Cache.of(HashKey.class, AvroSerializer.class).build();

		private boolean addBeanTypesAvro;
		private AvroCodec codec = AvroCodec.NULL;
		private int blockSize = DEFAULT_BLOCK_SIZE;
		private String nullKeyString = DEFAULT_NULL_KEY;
		private byte[] syncMarker;

		/**
		 * Constructor, default settings.
		 */
		protected Builder() {
			produces("application/avro");
			accept("application/avro,avro/binary");
			addBeanTypesAvro = env("AvroSerializer.addBeanTypesAvro", false);
			blockSize = env("AvroSerializer.blockSize", DEFAULT_BLOCK_SIZE);
			nullKeyString = env("AvroSerializer.nullKeyString", DEFAULT_NULL_KEY);
		}

		/**
		 * Copy constructor.
		 *
		 * @param copyFrom The builder to copy from.
		 */
		protected Builder(Builder copyFrom) {
			super(reqnn("copyFrom", copyFrom));
			addBeanTypesAvro = copyFrom.addBeanTypesAvro;
			codec = copyFrom.codec;
			blockSize = copyFrom.blockSize;
			nullKeyString = copyFrom.nullKeyString;
			syncMarker = copyFrom.syncMarker;
		}

		/**
		 * Copy constructor.
		 *
		 * @param copyFrom The serializer to copy from.
		 */
		protected Builder(AvroSerializer copyFrom) {
			super(reqnn("copyFrom", copyFrom));
			addBeanTypesAvro = copyFrom.addBeanTypesAvro;
			codec = copyFrom.codec;
			blockSize = copyFrom.blockSize;
			nullKeyString = copyFrom.nullKeyString;
			syncMarker = copyFrom.syncMarker;
		}

		/**
		 * Add <js>"_type"</js> properties when needed.
		 *
		 * @return This object.
		 */
		public Builder addBeanTypesAvro() {
			return addBeanTypesAvro(true);
		}

		/**
		 * Same as {@link #addBeanTypesAvro()} but allows you to explicitly specify the value.
		 *
		 * @param value The value for this setting.
		 * @return This object.
		 */
		public Builder addBeanTypesAvro(boolean value) {
			addBeanTypesAvro = value;
			return this;
		}

		/**
		 * The block compression codec.
		 *
		 * <p>
		 * The default is {@link AvroCodec#NULL} (no compression).  Parsers read both codecs regardless of this setting.
		 *
		 * @param value The codec.  A <jk>null</jk> value restores the default.
		 * @return This object.
		 */
		public Builder codec(AvroCodec value) {
			codec = or(value, AvroCodec.NULL);
			return this;
		}

		/**
		 * The uncompressed size, in bytes, at which a data block is written.
		 *
		 * <p>
		 * The default is 65536.  Values below 1 are treated as 1.
		 *
		 * @param value The block size.
		 * @return This object.
		 */
		public Builder blockSize(int value) {
			blockSize = Math.max(1, value);
			return this;
		}

		/**
		 * Placeholder name written for a <jk>null</jk> map key.
		 *
		 * <p>
		 * Avro map keys are always strings, so a <jk>null</jk> key is written as this placeholder and read back as
		 * <jk>null</jk> by a parser using the same value.  The default is <js>"&lt;NULL&gt;"</js>.
		 *
		 * @param value The placeholder.  A <jk>null</jk> value restores the default.
		 * @return This object.
		 */
		public Builder nullKeyString(String value) {
			nullKeyString = or(value, DEFAULT_NULL_KEY);
			return this;
		}

		/*
		 * Fixes the 16-byte sync marker instead of generating a random one.  For tests.
		 */
		Builder syncMarker(byte[] value) {
			syncMarker = value;
			return this;
		}

		@Override /* Overridden from Context.Builder<?> */
		public Builder copy() {
			return new Builder(this);
		}

		@Override /* Overridden from Context.Builder<?> */
		public AvroSerializer build() {
			return cache(CACHE).build(AvroSerializer.class);
		}

		@Override /* Overridden from Context.Builder<?> */
		public HashKey hashKey() {
			return HashKey.of(super.hashKey(), addBeanTypesAvro, codec, blockSize, nullKeyString, syncMarker == null ? null : Arrays.toString(syncMarker));
		}
	}

	/** Default serializer, spaced-hex string output. */
	public static class SpacedHex extends AvroSerializer {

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
	public static final AvroSerializer DEFAULT = new AvroSerializer(create());
	/** Default serializer, spaced-hex string output. */
	public static final AvroSerializer DEFAULT_SPACED_HEX = new SpacedHex(create());
	/** Default serializer, BASE64 string output. */
	public static final AvroSerializer DEFAULT_BASE64 = new Base64(create());

	/**
	 * Creates a new builder for this object.
	 *
	 * @return A new builder.
	 */
	public static Builder create() {
		return new Builder();
	}

	protected final boolean addBeanTypesAvro;
	protected final AvroCodec codec;
	protected final int blockSize;
	protected final String nullKeyString;
	private final byte[] syncMarker;

	private final Map<BeanPropertyMeta,AvroBeanPropertyMeta> avroBeanPropertyMetas = new ConcurrentHashMap<>();
	private final Map<ClassMeta<?>,AvroClassMeta> avroClassMetas = new ConcurrentHashMap<>();

	/**
	 * Constructor.
	 *
	 * @param builder The builder for this object.
	 */
	public AvroSerializer(Builder builder) {
		super(builder);
		this.addBeanTypesAvro = builder.addBeanTypesAvro;
		this.codec = builder.codec;
		this.blockSize = builder.blockSize;
		this.nullKeyString = builder.nullKeyString;
		this.syncMarker = builder.syncMarker;
	}

	byte[] getSyncMarker() {
		return syncMarker;
	}

	@Override /* Overridden from Context */
	public Builder copy() {
		return new Builder(this);
	}

	@Override /* Overridden from Context */
	public AvroSerializerSession.Builder createSession() {
		return AvroSerializerSession.create(this);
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
	public AvroSerializerSession getSession() {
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
		return addBeanTypesAvro || super.isAddBeanTypes();
	}

	@Override /* Overridden from OutputStreamSerializer */
	protected FluentMap<String,Object> properties() {
		return super.properties()
			.a("addBeanTypesAvro", addBeanTypesAvro)
			.a("codec", codec)
			.a("blockSize", blockSize)
			.a("nullKeyString", nullKeyString);
	}
}
