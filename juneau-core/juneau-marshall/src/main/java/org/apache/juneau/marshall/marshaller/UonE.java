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
package org.apache.juneau.marshall.marshaller;

import org.apache.juneau.marshall.uon.*;
import java.io.*;
import java.lang.reflect.*;
import org.apache.juneau.marshall.parser.*;
import org.apache.juneau.marshall.serializer.*;
import org.apache.juneau.marshall.stream.*;
import java.util.function.*;
import org.apache.juneau.marshall.*;
import java.nio.charset.*;

/**
 * A {@link Uon} variant that percent-<b>encodes</b> reserved/URL-unsafe characters in its UON output.
 *
 * <p>
 * 	This is the first-class facade form of the encoding UON variant.  It pairs
 * 	{@link UonSerializer#DEFAULT_ENCODING} with {@link UonParser#DEFAULT_DECODING} (which decodes the
 * 	percent-encoded characters back) and exposes the full static shortcut surface bound to its own
 * 	{@link #DEFAULT} instance.
 *
 * <h2 class='figure'>Examples:</h2>
 * <p class='bjava'>
 *	<jc>// Using static shortcuts.</jc>
 * 	String <jv>uon</jv> = UonE.<jsm>of</jsm>(<jv>myPojo</jv>);
 * 	MyPojo <jv>myPojo</jv> = UonE.<jsm>to</jsm>(<jv>uon</jv>, MyPojo.<jk>class</jk>);
 * </p>
 *
 * <h2 class='section'>Notes:</h2><ul>
 * 	<li class='note'>Because Java <i>hides</i> (does not override) static members, this class redeclares the
 * 		entire static shortcut surface of {@link Uon} so that every shortcut is bound to this class's
 * 		encoding {@link #DEFAULT} rather than the {@link Uon#DEFAULT}.
 * </ul>
 *
 * <h2 class='section'>See Also:</h2><ul>
 * 	<li class='link'><a class="doclink" href="https://juneau.apache.org/docs/topics/Marshallers">Marshallers</a>
 * </ul>
 */
@SuppressWarnings({
	"java:S9149", // Per-format static factories intentionally shadow the parent's.
	"resource" // Cursor shortcut methods return Closeables owned by the caller; Eclipse JDT @Owning warning is by design.
})
public class UonE extends Uon {

	/** Default reusable instance, encoding format. */
	public static final UonE DEFAULT = new UonE();

	/**
	 * Serializes a POJO to a <c>String</c> using the {@link #DEFAULT} marshaller.
	 *
	 * @param object The object to serialize.
	 * @return The serialized object.
	 * @throws SerializeException If a problem occurred trying to convert the output.
	 */
	public static String of(Object object) throws SerializeException {
		return DEFAULT.write(object);
	}

	/**
	 * Parses an input into the specified object type using the {@link #DEFAULT} marshaller.
	 *
	 * @param <T> The class type of the object being created.
	 * @param input The input.
	 * @param type The object type to create.
	 * @return The parsed object.
	 * @throws ParseException Malformed input encountered.
	 */
	public static <T> T to(String input, Class<T> type) throws ParseException {
		return DEFAULT.read(input, type);
	}

	/**
	 * Parses an input into the specified parameterized object type using the {@link #DEFAULT} marshaller.
	 *
	 * @param <T> The class type of the object to create.
	 * @param input The input.
	 * @param type The object type to create.
	 * @param args The type arguments of the class if it's a collection or map.
	 * @return The parsed object.
	 * @throws ParseException Malformed input encountered.
	 */
	public static <T> T to(String input, Type type, Type... args) throws ParseException {
		return DEFAULT.read(input, type, args);
	}

	/**
	 * Parses the contents of a {@link Reader} into the specified object type using the {@link #DEFAULT} marshaller.
	 *
	 * <p>
	 * Catches any {@link IOException} from the underlying stream and rethrows it as an unchecked
	 * {@link ParseException}.
	 *
	 * @param <T> The class type of the object being created.
	 * @param input The input reader.
	 * @param type The object type to create.
	 * @return The parsed object.
	 * @throws ParseException Malformed input encountered or an I/O error occurred on the underlying stream.
	 */
	public static <T> T to(Reader input, Class<T> type) throws ParseException {
		try {
			return DEFAULT.read(input, type);
		} catch (IOException e) {
			throw new ParseException(e);
		}
	}

	/**
	 * Parses the contents of a {@link Reader} into the specified parameterized object type using the {@link #DEFAULT} marshaller.
	 *
	 * <p>
	 * Catches any {@link IOException} from the underlying stream and rethrows it as an unchecked
	 * {@link ParseException}.
	 *
	 * @param <T> The class type of the object to create.
	 * @param input The input reader.
	 * @param type The object type to create.
	 * @param args The type arguments of the class if it's a collection or map.
	 * @return The parsed object.
	 * @throws ParseException Malformed input encountered or an I/O error occurred on the underlying stream.
	 */
	public static <T> T to(Reader input, Type type, Type... args) throws ParseException {
		try {
			return DEFAULT.read(input, type, args);
		} catch (IOException e) {
			throw new ParseException(e);
		}
	}

	/**
	 * Serializes a POJO to the specified {@link Writer} using the {@link #DEFAULT} marshaller.
	 *
	 * <p>
	 * Catches any {@link IOException} from the underlying stream and rethrows it as an unchecked
	 * {@link SerializeException}.
	 *
	 * @param object The object to serialize.
	 * @param output The writer to serialize to.
	 * @throws SerializeException If a problem occurred trying to convert the output or an I/O error occurred on the underlying stream.
	 */
	public static void of(Object object, Writer output) throws SerializeException {
		try {
			DEFAULT.write(object, output);
		} catch (IOException e) {
			throw new SerializeException(e);
		}
	}

	/**
	 * Opens a low-level {@link RecordReader} cursor over the specified input using the {@link #DEFAULT} marshaller.
	 *
	 * @param input The input.
	 * @return A new {@link RecordReader}.
	 * @throws IOException If a problem occurred opening the underlying input.
	 */
	public static RecordReader toRecords(Object input) throws IOException {
		return DEFAULT.readRecords(input);
	}

	/**
	 * Opens a low-level {@link RecordWriter} cursor over the specified output using the {@link #DEFAULT} marshaller.
	 *
	 * @param output The output.
	 * @return A new {@link RecordWriter}.
	 * @throws IOException If a problem occurred opening the underlying output.
	 */
	public static RecordWriter ofRecords(Object output) throws IOException {
		return DEFAULT.writeRecords(output);
	}

	/**
	 * Constructor.
	 *
	 * <p>
	 * Uses {@link UonSerializer#DEFAULT_ENCODING} and {@link UonParser#DEFAULT_DECODING}.
	 */
	public UonE() {
		super(UonSerializer.DEFAULT_ENCODING, UonParser.DEFAULT_DECODING);
	}

	// BEGIN GENERATED BUILDER

	/**
	 * Creates a new builder for this marshaller.
	 *
	 * <p>
	 * The builder starts from the settings of this format's default serializer and parser, so building it unchanged
	 * behaves like the static shortcuts.
	 *
	 * <h4 class='section'>Example:</h4>
	 * <p class='bjava'>
	 * 	UonE <jv>marshaller</jv> = UonE.<jsm>create</jsm>().build();
	 * </p>
	 *
	 * @return A new builder.
	 */
	public static Builder create() {
		return new Builder(UonSerializer.DEFAULT_ENCODING.copy(), UonParser.DEFAULT_DECODING.copy());
	}

	/**
	 * Creates a builder seeded from this marshaller's serializer and parser.
	 *
	 * <p>
	 * Use it to derive a marshaller that is this one plus one or more changed settings.
	 *
	 * @return A new builder.
	 */
	@Override /* Uon */
	public Builder copy() {
		return new Builder(((UonSerializer)getSerializer()).copy(), ((UonParser)getParser()).copy());
	}

	/**
	 * Constructor.
	 *
	 * @param s
	 * 	The serializer to use for serializing output.
	 * 	<br>Must not be <jk>null</jk>.
	 * @param p
	 * 	The parser to use for parsing input.
	 * 	<br>Must not be <jk>null</jk>.
	 */
	public UonE(UonSerializer s, UonParser p) {
		super(s, p);
	}

	/**
	 * Builder for {@link UonE}.
	 *
	 * <p>
	 * One builder carries both the serializer settings and the parser settings; {@link #build()} returns a reusable
	 * {@link UonE}.
	 *
	 * <p>
	 * This builder is a subtype of {@link Uon.Builder} and re-declares every chained method so that a chain
	 * stays a UonE.Builder.
	 */
	public static class Builder extends Uon.Builder {

		/**
		 * Constructor.
		 *
		 * @param s The serializer builder to configure.  Must not be <jk>null</jk>.
		 * @param p The parser builder to configure.  Must not be <jk>null</jk>.
		 */
		protected Builder(UonSerializer.Builder<?> s, UonParser.Builder<?> p) {
			super(s, p);
		}

		@Override
		public UonE build() {
			return new UonE(sb.build(), pb.build());
		}

		@Override public Builder serializer(Consumer<? super UonSerializer.Builder<?>> c) { super.serializer(c); return this; }
		@Override public Builder parser(Consumer<? super UonParser.Builder<?>> c) { super.parser(c); return this; }
		@Override public Builder shared(Consumer<? super MarshallingContextable.Builder<?>> c) { super.shared(c); return this; }
		@Override public Builder addBeanTypes() { super.addBeanTypes(); return this; }
		@Override public Builder addBeanTypes(boolean value) { super.addBeanTypes(value); return this; }
		@Override public Builder keepNullProperties() { super.keepNullProperties(); return this; }
		@Override public Builder keepNullProperties(boolean value) { super.keepNullProperties(value); return this; }
		@Override public Builder sortCollections() { super.sortCollections(); return this; }
		@Override public Builder sortCollections(boolean value) { super.sortCollections(value); return this; }
		@Override public Builder sortMaps() { super.sortMaps(); return this; }
		@Override public Builder sortMaps(boolean value) { super.sortMaps(value); return this; }
		@Override public Builder trimEmptyCollections() { super.trimEmptyCollections(); return this; }
		@Override public Builder trimEmptyCollections(boolean value) { super.trimEmptyCollections(value); return this; }
		@Override public Builder trimEmptyMaps() { super.trimEmptyMaps(); return this; }
		@Override public Builder trimEmptyMaps(boolean value) { super.trimEmptyMaps(value); return this; }
		@Override public Builder trimStrings() { super.trimStrings(); return this; }
		@Override public Builder trimStrings(boolean value) { super.trimStrings(value); return this; }
		@Override public Builder unsortedProperties() { super.unsortedProperties(); return this; }
		@Override public Builder streamCharset(Charset value) { super.streamCharset(value); return this; }
		@Override public Builder ws() { super.ws(); return this; }
		@Override public Builder useWhitespace() { super.useWhitespace(); return this; }
		@Override public Builder useWhitespace(boolean value) { super.useWhitespace(value); return this; }
		@Override public Builder sq() { super.sq(); return this; }
		@Override public Builder quoteChar(char value) { super.quoteChar(value); return this; }
		@Override public Builder quoteCharOverride(char value) { super.quoteCharOverride(value); return this; }
		@Override public Builder maxIndent(int value) { super.maxIndent(value); return this; }
		@Override public Builder quoteCharUon(char value) { super.quoteCharUon(value); return this; }
	}

	// END GENERATED BUILDER
}
