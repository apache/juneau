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
package org.apache.juneau.marshall.json;

import static org.apache.juneau.commons.utils.Shorts.*;
import static org.apache.juneau.commons.utils.SystemUtils.*;

import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;

import org.apache.juneau.commons.bean.*;
import org.apache.juneau.commons.collections.*;
import org.apache.juneau.marshall.*;
import org.apache.juneau.marshall.json5.*;
import org.apache.juneau.marshall.serializer.*;
import org.apache.juneau.marshall.stream.*;
import org.apache.juneau.marshall.swap.spi.*;

/**
 * Serializes POJO models to RFC 8259 JSON.
 *
 * <p>
 * Produces strict JSON with double-quoted strings by default. For JSON5-style output (single quotes,
 * etc.), use {@link Json5Serializer}.
 *
 * <h2 class='topic'>Media types</h2>
 * <p>
 * Handles <c>Accept</c> types:  <bc>application/json, text/json</bc>
 * <p>
 * Produces <c>Content-Type</c> types:  <bc>application/json</bc>
 *
 * <h2 class='topic'>Description</h2>
 * <p>
 * The conversion is as follows...
 * <ul class='spaced-list'>
 * 	<li>
 * 		Maps (e.g. {@link HashMap HashMaps}, {@link TreeMap TreeMaps}) are converted to JSON objects.
 * 	<li>
 * 		Collections (e.g. {@link HashSet HashSets}, {@link LinkedList LinkedLists}) and Java arrays are converted to
 * 		JSON arrays.
 * 	<li>
 * 		{@link String Strings} are converted to JSON strings.
 * 	<li>
 * 		{@link Number Numbers} (e.g. {@link Integer}, {@link Long}, {@link Double}) are converted to JSON numbers.
 * 	<li>
 * 		{@link Boolean Booleans} are converted to JSON booleans.
 * 	<li>
 * 		{@code nulls} are converted to JSON nulls.
 * 	<li>
 * 		{@code arrays} are converted to JSON arrays.
 * 	<li>
 * 		{@code beans} are converted to JSON objects.
 * </ul>
 *
 * <p>
 * The types above are considered "JSON-primitive" object types.
 * Any non-JSON-primitive object types are transformed into JSON-primitive object types through
 * {@link ObjectSwap ObjectSwaps} associated through the
 * {@link org.apache.juneau.marshall.MarshallingContext.Builder#swaps(Class...) MarshallingContext.Builder#swaps(Class...)} method.
 * Several default transforms are provided for transforming Dates, Enums, Iterators, etc...
 *
 * <p>
 * This serializer provides several serialization options.
 * Typically, one of the predefined DEFAULT serializers will be sufficient.
 * However, custom serializers can be constructed to fine-tune behavior.
 *
 * <h2 class='topic'>Behavior-specific subclasses</h2>
 * <p>
 * The following direct subclasses are provided for convenience:
 * <ul class='spaced-list'>
 * 	<li>
 * 		{@link Json5Serializer} - Default serializer, single quotes, simple mode.
 * 	<li>
 * 		{@link org.apache.juneau.marshall.json5.Json5Serializer.Readable Json5Serializer.Readable} - Default serializer, single quotes, simple mode, with whitespace.
 * </ul>
 *
 * <h2 class='section'>Example:</h2>
 * <p class='bjava'>
 * 	<jc>// Use one of the default serializers to serialize a POJO</jc>
 * 	String <jv>json</jv> = JsonSerializer.<jsf>DEFAULT</jsf>.write(<jv>someObject</jv>);
 *
 * 	<jc>// Create a custom serializer for lax syntax using single quote characters</jc>
 * 	JsonSerializer <jv>serializer</jv> = Json5Serializer.<jsm>create</jsm>().build();
 *
 * 	<jc>// Clone an existing serializer and modify it to use single-quotes</jc>
 * 	<jv>serializer</jv> = JsonSerializer.<jsf>DEFAULT</jsf>.copy().sq().build();
 *
 * 	<jc>// Serialize a POJO to JSON</jc>
 * 	String <jv>json</jv> = <jv>serializer</jv>.write(<jv>someObject</jv>);
 * </p>
 *
 * <h2 class='figure'>Example output (Map of name/age):</h2>
 * <p class='bjson'>
 * 	{<js>"name"</js>:<js>"Alice"</js>,<js>"age"</js>:30}
 * </p>
 *
 * <h2 class='figure'>Complex (nested object + array):</h2>
 * <p class='bjson'>
 * 	{<js>"name"</js>:<js>"Alice"</js>,<js>"age"</js>:30,<js>"address"</js>:{<js>"street"</js>:<js>"123 Main St"</js>,<js>"city"</js>:<js>"Boston"</js>,<js>"state"</js>:<js>"MA"</js>},<js>"tags"</js>:[<js>"a"</js>,<js>"b"</js>,<js>"c"</js>]}
 * </p>
 *
 * <h2 class='section'>Notes:</h2><ul>
 * 	<li class='note'>This class is thread safe and reusable.
 * </ul>
 *
 * <h2 class='section'>See Also:</h2><ul>
 * 	<li class='link'><a class="doclink" href="https://juneau.apache.org/docs/topics/JsonSupport">JSON</a>
 * 	<li class='link'>{@link Json5Serializer} - For JSON5-style output (single quotes, etc.)
 * </ul>
 */
@SuppressWarnings({
	"java:S110", // Inheritance depth acceptable for this class hierarchy
	"java:S1192", // Duplicated literals (argument/property names) read more clearly inline than as constants
	"java:S9149", // Per-format static factories intentionally shadow the parent's.
	"resource" // writeTokens(...) returns a Closeable owned by the caller; Eclipse JDT @Owning warning is by design.
})
public class JsonSerializer extends WriterSerializer implements JsonMetaProvider, TokenWritable, ArrayRecordWritable {

	/**
	 * Builder class.
	 */
	@SuppressWarnings({
		"java:S119" // 'SELF' (CRTP self-type) is intentional and clearer than a single-letter name.
	})
	public abstract static class Builder<SELF extends Builder<SELF>> extends WriterSerializer.Builder<SELF> {

		private static final Cache<HashKey,JsonSerializer> CACHE = Cache.of(HashKey.class, JsonSerializer.class).build();

		private boolean addBeanTypesJson;
		private boolean escapeSolidus;
		private boolean numberStringFallback;

		/**
		 * Constructor, default settings.
		 */
		protected Builder() {
			produces("application/json");
			accept("application/json,text/json");
			addBeanTypesJson = env("JsonSerializer.addBeanTypes", false);
			escapeSolidus = env("JsonSerializer.escapeSolidus", false);
			numberStringFallback = env("JsonSerializer.numberStringFallback", false);
		}

		/**
		 * Copy constructor.
		 *
		 * @param copyFrom The builder to copy from.
		 * 	<br>Cannot be <jk>null</jk>.
		 */
		protected Builder(Builder<?> copyFrom) {
			super(reqnn("copyFrom", copyFrom));
			addBeanTypesJson = copyFrom.addBeanTypesJson;
			escapeSolidus = copyFrom.escapeSolidus;
			numberStringFallback = copyFrom.numberStringFallback;
		}

		/**
		 * Copy constructor.
		 *
		 * @param copyFrom The bean to copy from.
		 * 	<br>Cannot be <jk>null</jk>.
		 */
		protected Builder(JsonSerializer copyFrom) {
			super(reqnn("copyFrom", copyFrom));
			addBeanTypesJson = copyFrom.addBeanTypesJson;
			escapeSolidus = copyFrom.escapeSolidus;
			numberStringFallback = copyFrom.numberStringFallback;
		}

		/**
		 * Add <js>"_type"</js> properties when needed.
		 *
		 * <p>
		 * If <jk>true</jk>, then <js>"_type"</js> properties will be added to beans if their type cannot be inferred
		 * through reflection.
		 *
		 * <p>
		 * When present, this value overrides the {@link org.apache.juneau.marshall.serializer.Serializer.Builder#addBeanTypes() Serializer.Builder#addBeanTypes()} setting and is
		 * provided to customize the behavior of specific serializers in a {@link SerializerSet}.
		 *
		 * <p>
		 * <b>Token streams:</b> the cursor's raw structural methods do not emit <c>"_type"</c>;
		 * however this setting IS honored by
		 * {@link TokenWriter#object(Object) TokenWriter.object(Object)}
		 * when walking a bean.
		 *
		 * @return This object.
		 */
		public SELF addBeanTypesJson() {
			return addBeanTypesJson(true);
		}

		/**
		 * Same as {@link #addBeanTypesJson()} but allows you to explicitly specify the value.
		 *
		 * @param value The value for this setting.
		 * @return This object.
		 */
		public SELF addBeanTypesJson(boolean value) {
			addBeanTypesJson = value;
			return self();
		}

		@Override /* Overridden from Context.Builder<?> */
		public JsonSerializer build() {
			return cache(CACHE).build(JsonSerializer.class);
		}

		@Override /* Overridden from Context.Builder<?> */
		public abstract SELF copy();

		/**
		 * Prefix solidus <js>'/'</js> characters with escapes.
		 *
		 * <p>
		 * If enabled, solidus (e.g. slash) characters should be escaped.
		 *
		 * <p>
		 * The JSON specification allows for either format.
		 * <br>However, if you're embedding JSON in an HTML script tag, this setting prevents confusion when trying to serialize
		 * <xt>&lt;\/script&gt;</xt>.
		 *
		 * <h4 class='section'>Example:</h4>
		 * <p class='bjava'>
		 * 	<jc>// Create a JSON serializer that escapes solidus characters.</jc>
		 * 	WriterSerializer <jv>serializer</jv> = Json5Serializer
		 * 		.<jsm>create</jsm>()
		 * 		.escapeSolidus()
		 * 		.build();
		 *
		 * 	<jc>// Produces: "{foo:'&lt;\/bar&gt;'"</jc>
		 * 	String <jv>json</jv> = <jv>serializer</jv>.write(JsonMap.<jsm>of</jsm>(<js>"foo"</js>, <js>"&lt;/bar&gt;"</js>);
		 * </p>
		 *
		 * @return This object.
		 */
		public SELF escapeSolidus() {
			return escapeSolidus(true);
		}

		/**
		 * Same as {@link #escapeSolidus()} but allows you to explicitly specify the value.
		 *
		 * @param value The value for this setting.
		 * @return This object.
		 */
		public SELF escapeSolidus(boolean value) {
			escapeSolidus = value;
			return self();
		}

		/**
		 * Write non-finite floating-point numbers as strings.
		 *
		 * <p>
		 * JSON has no representation for <c>NaN</c>, <c>Infinity</c> and <c>-Infinity</c>, so by default
		 * a {@link SerializeException} is thrown when one is serialized.
		 * When this setting is enabled, those values are written as the strings <js>"NaN"</js>,
		 * <js>"Infinity"</js> and <js>"-Infinity"</js> instead.
		 * The parser reads those strings back when the target type is <c>double</c>, <c>float</c>,
		 * {@link Double} or {@link Float}.
		 *
		 * <p>
		 * The wire type of those values changes from a number to a string, so strict consumers see a string.
		 * Untyped (<c>Object</c>) targets read the value back as a {@link String}.
		 * JSON5 output is not affected and keeps its bare <c>NaN</c> and <c>Infinity</c> literals.
		 *
		 * @return This object.
		 */
		public SELF numberStringFallback() {
			return numberStringFallback(true);
		}

		/**
		 * Same as {@link #numberStringFallback()} but allows you to explicitly specify the value.
		 *
		 * @param value The value for this setting.
		 * @return This object.
		 */
		public SELF numberStringFallback(boolean value) {
			numberStringFallback = value;
			return self();
		}

		@Override /* Overridden from Context.Builder<?> */
		public HashKey hashKey() {
			// @formatter:off
			return HashKey.of(
				super.hashKey(),
				addBeanTypesJson,
				escapeSolidus,
				numberStringFallback
			);
			// @formatter:on
		}


	}

	/**
	 * Concrete default builder leaf for the non-subclassed {@link JsonSerializer#create()} / {@link JsonSerializer#copy()} path.
	 */
	public static final class DefaultBuilder extends Builder<DefaultBuilder> {

		DefaultBuilder() {}

		DefaultBuilder(JsonSerializer copyFrom) {
			super(copyFrom);
		}

		DefaultBuilder(Builder<?> copyFrom) {
			super(copyFrom);
		}

		@Override /* Overridden from Context.Builder<?> */
		public DefaultBuilder copy() {
			return new DefaultBuilder(this);
		}
	}

	/** Default serializer, with whitespace. */
	public static class Readable extends JsonSerializer {

		/**
		 * Constructor.
		 *
		 * @param builder The builder for this object.
		 */
		public Readable(Builder<?> builder) {
			super(builder.useWhitespace());
		}
	}

	/** Default serializer, all default settings.*/
	public static final JsonSerializer DEFAULT = new JsonSerializer(create());

	/** Default serializer, all default settings.*/
	public static final JsonSerializer DEFAULT_READABLE = new Readable(create());

	/**
	 * Creates a new builder for this object.
	 *
	 * @return A new builder.
	 */
	@SuppressWarnings({
		"java:S1452" // Builder<?> wildcard return intentional; callers chain via fluent API without needing the concrete type
	})
	public static Builder<?> create() {
		return new DefaultBuilder();
	}

	protected final boolean addBeanTypesJson;
	protected final boolean escapeSolidus;
	protected final boolean numberStringFallback;

	private final boolean addBeanTypes2;
	private final Map<BeanPropertyMeta,JsonBeanPropertyMeta> jsonBeanPropertyMetas = new ConcurrentHashMap<>();
	private final Map<ClassMeta<?>,JsonClassMeta> jsonClassMetas = new ConcurrentHashMap<>();

	private final AtomicReference<JsonSchemaSerializer> schemaSerializer = new AtomicReference<>();

	/**
	 * Constructor.
	 *
	 * @param builder The builder for this object.
	 */
	public JsonSerializer(Builder<?> builder) {
		super(builder);
		addBeanTypesJson = builder.addBeanTypesJson;
		escapeSolidus = builder.escapeSolidus;
		numberStringFallback = builder.numberStringFallback;

		addBeanTypes2 = addBeanTypesJson || super.isAddBeanTypes();
	}

	@Override /* Overridden from Context */
	public Builder<?> copy() {
		return new DefaultBuilder(this);
	}

	@Override /* Overridden from Context */
	public JsonSerializerSession.Builder<?> createSession() {
		return JsonSerializerSession.create(this);
	}

	@Override /* Overridden from JsonMetaProvider */
	public JsonBeanPropertyMeta getJsonBeanPropertyMeta(BeanPropertyMeta bpm) {
		if (bpm == null)
			return JsonBeanPropertyMeta.DEFAULT;
		return jsonBeanPropertyMetas.computeIfAbsent(bpm, k -> new JsonBeanPropertyMeta(k.getDelegateFor(), this));
	}

	@Override /* Overridden from JsonMetaProvider */
	public JsonClassMeta getJsonClassMeta(ClassMeta<?> cm) {
		return jsonClassMetas.computeIfAbsent(cm, k -> new JsonClassMeta(k, this));
	}

	/**
	 * Returns the schema serializer based on the settings of this serializer.
	 *
	 * <p>
	 * Note that this method creates a builder initialized to all default settings, whereas {@link #copy()} copies
	 * the settings of the object called on.
	 *
	 * @return The schema serializer.
	 */
	public JsonSchemaSerializer getSchemaSerializer() {
		JsonSchemaSerializer result = schemaSerializer.get();
		if (result == null) {
			result = JsonSchemaSerializer.create().marshallingContext(getMarshallingContext()).build();
			if (! schemaSerializer.compareAndSet(null, result)) {
				result = schemaSerializer.get();
			}
		}
		return result;
	}

	@Override /* Overridden from Context */
	public JsonSerializerSession getSession() { return createSession().build(); }

	/**
	 * Convenience delegator that opens a {@link JsonTokenWriter} over the output using
	 * <b>default session arguments</b> (mirrors {@link #write(Object, Object)}).
	 *
	 * <p>
	 * The real implementation lives on {@link JsonSerializerSession#writeTokens(Object)}.
	 * Callers that need request-derived configuration should call {@link #createSession()} and
	 * invoke {@link JsonSerializerSession#writeTokens(Object)} on the built session instead.
	 *
	 * @param output The output.  Accepts {@link Writer}, {@link OutputStream}, {@link File}, or
	 * 	{@link StringBuilder}.
	 * @return A new {@link JsonTokenWriter}.
	 * @throws IOException If the output type is not supported or could not be opened.
	 */
	@Override /* TokenWritable */
	public TokenWriter writeTokens(Object output) throws IOException {
		return getSession().writeTokens(output);
	}

	/**
	 * Add <js>"_type"</js> properties when needed.
	 *
	 * @see Builder#addBeanTypesJson()
	 * @return
	 * 	<jk>true</jk> if <js>"_type"</js> properties will be added to beans if their type cannot be inferred
	 * 	through reflection.
	 */
	@Override
	protected final boolean isAddBeanTypes() { return addBeanTypes2; }

	/**
	 * Prefix solidus <js>'/'</js> characters with escapes.
	 *
	 * @see Builder#escapeSolidus()
	 * @return
	 * 	<jk>true</jk> if solidus (e.g. slash) characters should be escaped.
	 */
	protected final boolean isEscapeSolidus() { return escapeSolidus; }

	/**
	 * Write non-finite floating-point numbers as strings.
	 *
	 * @see Builder#numberStringFallback()
	 * @return
	 * 	<jk>true</jk> if <c>NaN</c>, <c>Infinity</c> and <c>-Infinity</c> are written as strings.
	 */
	protected final boolean isNumberStringFallback() { return numberStringFallback; }

	@Override /* Overridden from WriterSerializer */
	protected FluentMap<String,Object> properties() {
		return super.properties()
			.a("addBeanTypesJson", addBeanTypesJson)
			.a("escapeSolidus", escapeSolidus)
			.a("numberStringFallback", numberStringFallback);
	}

	/**
	 * Convenience delegator for the streaming array-element {@link RecordWriter} (uses default
	 * session args; see {@link #writeTokens(Object)}).  Real impl on
	 * {@link JsonSerializerSession#writeArrayRecords(Object)}.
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