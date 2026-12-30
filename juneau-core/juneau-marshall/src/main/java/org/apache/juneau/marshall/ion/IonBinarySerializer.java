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

import java.math.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;

import org.apache.juneau.commons.bean.*;
import org.apache.juneau.commons.collections.*;
import org.apache.juneau.marshall.*;
import org.apache.juneau.marshall.annotated.*;
import org.apache.juneau.marshall.serializer.*;

/**
 * Serializes POJO models to Ion 1.0 binary.
 *
 * <h2 class='section'>Media types:</h2>
 *
 * Handles <c>Accept</c> types:  <bc>application/ion</bc>
 * <p>
 * Produces <c>Content-Type</c> types: <bc>application/ion</bc>
 *
 * <h2 class='topic'>Description</h2>
 * <p>
 * Java-to-Ion type mapping:
 * <ul class='spaced-list'>
 * 	<li>Maps and beans → Ion struct
 * 	<li>Collections and arrays → Ion list
 * 	<li>{@link String} / {@link Enum} → Ion string
 * 	<li>{@link Boolean} → Ion bool
 * 	<li>{@link Number} → Ion int (integral types), float ({@link Float}, {@link Double}) or decimal ({@link BigDecimal})
 * 	<li>{@link Date} / {@link Calendar} / {@link Instant} → ISO 8601 string
 * 	<li>{@link Duration} → ISO 8601 duration string
 * 	<li>{@code byte[]} → Ion blob
 * 	<li>{@code null} → Ion null
 * 	<li>All other types → fallback to {@code toString()} as string
 * </ul>
 *
 * <h2 class='section'>Notes:</h2><ul>
 * 	<li class='note'>This class is thread safe and reusable.
 * 	<li class='note'>Null map keys are written as the {@link Builder#nullKeyString(String) nullKeyString} placeholder.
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
public class IonBinarySerializer extends OutputStreamSerializer implements IonMetaProvider, BinaryAnnotatable {

	private static final String DEFAULT_NULL_KEY = "<NULL>";

	/** Default serializer, BASE64 string output. */
	public static class Base64 extends IonBinarySerializer {

		/**
		 * Constructor.
		 *
		 * @param builder The builder for this object.
		 */
		public Base64(Builder builder) {
			super(reqnn("builder", builder).binaryFormat(BinaryFormat.BASE64));
		}
	}

	/** Default serializer, spaced-hex string output. */
	public static class SpacedHex extends IonBinarySerializer {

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
	public static class Builder extends OutputStreamSerializer.Builder<Builder> {

		private static final Cache<HashKey,IonBinarySerializer> CACHE = Cache.of(HashKey.class, IonBinarySerializer.class).build();

		private boolean addBeanTypesIon;
		private String nullKeyString = DEFAULT_NULL_KEY;

		/**
		 * Constructor, default settings.
		 */
		protected Builder() {
			produces("application/ion");
			accept("application/ion");
			addBeanTypesIon = env("IonBinarySerializer.addBeanTypesIon", false);
			nullKeyString = env("IonBinarySerializer.nullKeyString", DEFAULT_NULL_KEY);
		}

		/**
		 * Copy constructor.
		 *
		 * @param copyFrom The builder to copy from.
		 */
		protected Builder(Builder copyFrom) {
			super(reqnn("copyFrom", copyFrom));
			addBeanTypesIon = copyFrom.addBeanTypesIon;
			nullKeyString = copyFrom.nullKeyString;
		}

		/**
		 * Copy constructor.
		 *
		 * @param copyFrom The serializer to copy from.
		 */
		protected Builder(IonBinarySerializer copyFrom) {
			super(reqnn("copyFrom", copyFrom));
			addBeanTypesIon = copyFrom.addBeanTypesIon;
			nullKeyString = copyFrom.nullKeyString;
		}

		/**
		 * Add <js>"_type"</js> properties when needed.
		 *
		 * <p>
		 * Same as {@link #addBeanTypesIon(boolean) addBeanTypesIon(true)}.
		 *
		 * @return This object.
		 */
		public Builder addBeanTypesIon() {
			return addBeanTypesIon(true);
		}

		/**
		 * Add <js>"_type"</js> properties when needed.
		 *
		 * @param value The new value for this property.
		 * @return This object.
		 */
		public Builder addBeanTypesIon(boolean value) {
			addBeanTypesIon = value;
			return this;
		}

		/**
		 * Placeholder written for a <jk>null</jk> map key.
		 *
		 * <p>
		 * The parsers turn the same placeholder back into a <jk>null</jk> key.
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
		public Builder copy() {
			return new Builder(this);
		}

		@Override /* Overridden from Context.Builder<?> */
		public IonBinarySerializer build() {
			return cache(CACHE).build(IonBinarySerializer.class);
		}

		@Override /* Overridden from Context.Builder<?> */
		public HashKey hashKey() {
			return HashKey.of(super.hashKey(), addBeanTypesIon, nullKeyString);
		}
	}

	/** Default serializer. */
	public static final IonBinarySerializer DEFAULT = new IonBinarySerializer(create());

	/** Default serializer, spaced-hex string output. */
	public static final IonBinarySerializer DEFAULT_SPACED_HEX = new SpacedHex(create());

	/** Default serializer, BASE64 string output. */
	public static final IonBinarySerializer DEFAULT_BASE64 = new Base64(create());

	/**
	 * Creates a new builder for this object.
	 *
	 * @return A new builder.
	 */
	public static Builder create() {
		return new Builder();
	}

	protected final boolean addBeanTypesIon;
	protected final String nullKeyString;

	private final Map<BeanPropertyMeta,IonBeanPropertyMeta> ionBeanPropertyMetas = new ConcurrentHashMap<>();
	private final Map<ClassMeta<?>,IonClassMeta> ionClassMetas = new ConcurrentHashMap<>();

	/**
	 * Constructor.
	 *
	 * @param builder The builder for this object.
	 */
	public IonBinarySerializer(Builder builder) {
		super(builder);
		this.addBeanTypesIon = builder.addBeanTypesIon;
		this.nullKeyString = builder.nullKeyString;
	}

	@Override /* Overridden from Context */
	public Builder copy() {
		return new Builder(this);
	}

	@Override /* Overridden from Context */
	public IonBinarySerializerSession.Builder createSession() {
		return IonBinarySerializerSession.create(this);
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
	public IonBinarySerializerSession getSession() {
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
		return addBeanTypesIon || super.isAddBeanTypes();
	}

	@Override /* Overridden from OutputStreamSerializer */
	protected FluentMap<String,Object> properties() {
		return super.properties()
			.a("addBeanTypesIon", addBeanTypesIon)
			.a("nullKeyString", nullKeyString);
	}
}
