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
package org.apache.juneau.marshall.protobuf;

import static org.apache.juneau.commons.utils.Shorts.*;
import static org.apache.juneau.commons.utils.SystemUtils.*;

import java.math.*;
import java.util.*;
import java.util.concurrent.*;

import org.apache.juneau.commons.bean.*;
import org.apache.juneau.commons.collections.*;
import org.apache.juneau.marshall.*;
import org.apache.juneau.marshall.parser.*;

/**
 * Parses the Protocol Buffers <b>binary</b> wire format into POJO models.
 *
 * <h2 class='topic'>Media types</h2>
 *
 * Handles <c>Content-Type</c> types:  <bc>application/protobuf</bc>, <bc>application/x-protobuf</bc>
 *
 * <h2 class='topic'>Description</h2>
 * <p>
 * Parsing requires the target type (<c>parse(bytes, MyBean.<jk>class</jk>)</c>) since the protobuf binary wire is
 * not self-describing.  The target type's field-number/scalar-type table (cached on {@link ProtobufClassMeta}) drives
 * decoding.  Unknown field numbers are skipped correctly by wire type (parsing never breaks) but are not preserved.
 *
 * <h2 class='section'>Limitations / round-trip guarantees:</h2>
 * <ul class='spaced-list'>
 * 	<li>Lossless for nullable Juneau&hArr;Juneau round-trips.
 * 	<li>proto3-inherent:  a primitive set to its zero value is wire-indistinguishable from unset.
 * 	<li>Unknown fields are skipped (by wire type) but not preserved.
 * 	<li>Both packed and unpacked repeated scalars are accepted on parse (interop tolerance).
 * 	<li>{@code uint64} values are surfaced by Java type:  a {@code long} field carries the raw bits; a {@link BigInteger}
 * 		field carries the full unsigned magnitude.
 * </ul>
 *
 * <h2 class='section'>Example:</h2>
 * <p class='bjava'>
 * 	<jc>// Parse protobuf binary bytes into a bean</jc>
 * 	MyBean <jv>bean</jv> = ProtobufParser.<jsf>DEFAULT</jsf>.read(<jv>bytes</jv>, MyBean.<jk>class</jk>);
 * </p>
 *
 * <h2 class='section'>Notes:</h2><ul>
 * 	<li class='note'>This class is thread safe and reusable.
 * </ul>
 *
 * <h2 class='section'>See Also:</h2><ul>
 * 	<li class='link'><a class="doclink" href="https://juneau.apache.org/docs/topics/Protobuf">Protobuf Binary Format Basics</a>
 * 	<li class='link'><a class="doclink" href="https://protobuf.dev/programming-guides/encoding/">Protocol Buffers Encoding</a>
 * </ul>
 */
@SuppressWarnings({
	"java:S110", // Inheritance depth acceptable for this class hierarchy
	"java:S1192", // Duplicated literals (argument/property names) read more clearly inline than as constants
	"java:S9149" // Per-format static factories intentionally shadow the parent's.
})
public class ProtobufParser extends InputStreamParser implements ProtobufMetaProvider {

	private static final int DEFAULT_MAX_LENGTH = ProtobufReader.DEFAULT_MAX_LENGTH;

	/**
	 * Builder class.
	 */
	public static class Builder extends InputStreamParser.Builder<Builder> {

		private static final Cache<HashKey,ProtobufParser> CACHE = Cache.of(HashKey.class, ProtobufParser.class).build();

		private boolean nativeTypes;
		private int maxLength = DEFAULT_MAX_LENGTH;
		private int typeFieldNumber = ProtobufClassMeta.MAX_FIELD_NUMBER;

		/**
		 * Constructor, default settings.
		 */
		protected Builder() {
			consumes("application/protobuf,application/x-protobuf");
			nativeTypes = env("ProtobufParser.nativeTypes", false);
			maxLength = env("ProtobufParser.maxLength", DEFAULT_MAX_LENGTH);
			typeFieldNumber = env("ProtobufParser.typeFieldNumber", ProtobufClassMeta.MAX_FIELD_NUMBER);
		}

		/**
		 * Copy constructor.
		 *
		 * @param copyFrom The builder to copy from.
		 * 	<br>Cannot be <jk>null</jk>.
		 */
		protected Builder(Builder copyFrom) {
			super(reqnn("copyFrom", copyFrom));
			nativeTypes = copyFrom.nativeTypes;
			maxLength = copyFrom.maxLength;
			typeFieldNumber = copyFrom.typeFieldNumber;
		}

		/**
		 * Copy constructor.
		 *
		 * @param copyFrom The parser to copy from.
		 * 	<br>Cannot be <jk>null</jk>.
		 */
		protected Builder(ProtobufParser copyFrom) {
			super(reqnn("copyFrom", copyFrom));
			nativeTypes = copyFrom.nativeTypes;
			maxLength = copyFrom.maxLength;
			typeFieldNumber = copyFrom.typeFieldNumber;
		}

		/**
		 * Opt in to native-type encodings.
		 *
		 * <p>
		 * Reserved opt-in axis for future native-type behaviors.  Currently a wired-but-documented placeholder.
		 *
		 * @return This object.
		 */
		public Builder nativeTypes() {
			return nativeTypes(true);
		}

		/**
		 * Same as {@link #nativeTypes()} but allows you to explicitly specify the value.
		 *
		 * @param value The value for this setting.
		 * @return This object.
		 */
		public Builder nativeTypes(boolean value) {
			nativeTypes = value;
			return this;
		}

		/**
		 * The maximum allowed wire-declared length (in bytes) for protobuf length-delimited blocks when parsing.
		 *
		 * <p>
		 * Guards against malformed or adversarial input where a small payload declares a huge length, which
		 * would otherwise trigger {@link OutOfMemoryError}.  Malformed lengths are reported as a clean parse
		 * error instead.
		 *
		 * @param value The maximum length in bytes.  Default is 16 MiB.  Values &le; 0 disable the cap.
		 * @return This object.
		 */
		public Builder maxLength(int value) {
			maxLength = value;
			return this;
		}

		/**
		 * The field number of the string field that carries the bean type name.
		 *
		 * <p>
		 * When a message has this field, its value names the bean class that the message is read as.
		 * The serializer must use the same number.
		 *
		 * <p>
		 * No bean property may use this number.  The default is <c>536870911</c>, the largest legal protobuf field number.
		 *
		 * @param value The field number.
		 * 	<br>Must be a legal protobuf field number outside the reserved <c>19000-19999</c> band.
		 * @return This object.
		 */
		public Builder typeFieldNumber(int value) {
			if (! ProtobufClassMeta.isValidTypeFieldNumber(value))
				throw iaex("Invalid protobuf type field number: {0}", value);
			typeFieldNumber = value;
			return this;
		}

		@Override /* Overridden from Context.Builder<?> */
		public ProtobufParser build() {
			return cache(CACHE).build(ProtobufParser.class);
		}

		@Override /* Overridden from Context.Builder<?> */
		public Builder copy() {
			return new Builder(this);
		}

		@Override /* Overridden from Context.Builder<?> */
		public HashKey hashKey() {
			return HashKey.of(super.hashKey(), nativeTypes, maxLength, typeFieldNumber);
		}
	}

	/** Default parser, all default settings. */
	public static final ProtobufParser DEFAULT = new ProtobufParser(create());

	/**
	 * Creates a new builder for this object.
	 *
	 * @return A new builder.
	 */
	public static Builder create() {
		return new Builder();
	}

	final boolean nativeTypes;

	private final int maxLength;
	private final int typeFieldNumber;

	private final Map<ClassMeta<?>,ProtobufClassMeta> protobufClassMetas = new ConcurrentHashMap<>();
	private final Map<BeanPropertyMeta,ProtobufBeanPropertyMeta> protobufBeanPropertyMetas = new ConcurrentHashMap<>();

	/**
	 * Constructor.
	 *
	 * @param builder The builder for this object.
	 */
	public ProtobufParser(Builder builder) {
		super(builder);
		this.nativeTypes = builder.nativeTypes;
		this.maxLength = builder.maxLength;
		this.typeFieldNumber = builder.typeFieldNumber;
	}

	@Override /* Overridden from ProtobufMetaProvider */
	public int getTypeFieldNumber() {
		return typeFieldNumber;
	}

	/**
	 * Returns the maximum allowed wire-declared length (in bytes) for length-delimited blocks.
	 *
	 * @return The maximum length in bytes.
	 */
	public int getMaxLength() {
		return maxLength;
	}

	@Override /* Overridden from Context */
	public Builder copy() {
		return new Builder(this);
	}

	@Override /* Overridden from Context */
	public ProtobufParserSession.Builder createSession() {
		return ProtobufParserSession.create(this);
	}

	@Override /* Overridden from ProtobufMetaProvider */
	public ProtobufBeanPropertyMeta getProtobufBeanPropertyMeta(BeanPropertyMeta bpm) {
		if (bpm == null)
			return ProtobufBeanPropertyMeta.DEFAULT;
		return protobufBeanPropertyMetas.computeIfAbsent(bpm, k -> new ProtobufBeanPropertyMeta(k.getDelegateFor(), this));
	}

	@Override /* Overridden from ProtobufMetaProvider */
	public ProtobufClassMeta getProtobufClassMeta(ClassMeta<?> cm) {
		return protobufClassMetas.computeIfAbsent(cm, k -> new ProtobufClassMeta(k, this));
	}

	@Override /* Overridden from Context */
	public ProtobufParserSession getSession() {
		return createSession().build();
	}

	@Override /* Overridden from InputStreamParser */
	protected FluentMap<String,Object> properties() {
		return super.properties()
			.a("nativeTypes", nativeTypes)
			.a("typeFieldNumber", typeFieldNumber);
	}
}
