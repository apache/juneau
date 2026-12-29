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

import org.apache.juneau.marshall.msgpack.*;
import java.io.*;
import java.lang.reflect.*;
import org.apache.juneau.marshall.parser.*;
import org.apache.juneau.marshall.serializer.*;
import org.apache.juneau.marshall.stream.*;
import java.util.function.*;
import org.apache.juneau.marshall.*;

/**
 * A {@link MsgPack} variant that represents binary values as <b>spaced hexadecimal</b> text instead
 * of raw MessagePack bytes.
 *
 * <p>
 * 	This is the first-class facade form of the spaced-hex MessagePack variant.  It pairs
 * 	{@link MsgPackSerializer#DEFAULT_SPACED_HEX} with {@link MsgPackParser#DEFAULT_SPACED_HEX} and exposes
 * 	the full static shortcut surface bound to its own {@link #DEFAULT} instance.
 *
 * <h2 class='figure'>Examples:</h2>
 * <p class='bjava'>
 *	<jc>// Using static shortcuts.</jc>
 * 	<jk>byte</jk>[] <jv>bytes</jv> = MsgPackSpacedHex.<jsm>of</jsm>(<jv>myPojo</jv>);
 * 	MyPojo <jv>myPojo</jv> = MsgPackSpacedHex.<jsm>to</jsm>(<jv>bytes</jv>, MyPojo.<jk>class</jk>);
 * </p>
 *
 * <h2 class='section'>Notes:</h2><ul>
 * 	<li class='note'>Because Java <i>hides</i> (does not override) static members, this class redeclares the
 * 		entire static shortcut surface of {@link MsgPack} so that every shortcut is bound to this class's
 * 		spaced-hex {@link #DEFAULT} rather than the {@link MsgPack#DEFAULT}.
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
public class MsgPackSpacedHex extends MsgPack {

	/** Default reusable instance, spaced-hex format. */
	public static final MsgPackSpacedHex DEFAULT = new MsgPackSpacedHex();

	/**
	 * Serializes a POJO to a <code><jk>byte</jk>[]</code> using the {@link #DEFAULT} marshaller.
	 *
	 * @param object The object to serialize.
	 * @return The serialized object.
	 * @throws SerializeException If a problem occurred trying to convert the output.
	 */
	public static byte[] of(Object object) throws SerializeException {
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
	public static <T> T to(byte[] input, Class<T> type) throws ParseException {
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
	public static <T> T to(byte[] input, Type type, Type... args) throws ParseException {
		return DEFAULT.read(input, type, args);
	}

	/**
	 * Parses the contents of an {@link InputStream} into the specified object type using the {@link #DEFAULT} marshaller.
	 *
	 * <p>
	 * Catches any {@link IOException} from the underlying stream and rethrows it as an unchecked
	 * {@link ParseException}.
	 *
	 * @param <T> The class type of the object being created.
	 * @param input The input stream.
	 * @param type The object type to create.
	 * @return The parsed object.
	 * @throws ParseException Malformed input encountered or an I/O error occurred on the underlying stream.
	 */
	public static <T> T to(InputStream input, Class<T> type) throws ParseException {
		try {
			return DEFAULT.read(input, type);
		} catch (IOException e) {
			throw new ParseException(e);
		}
	}

	/**
	 * Parses the contents of an {@link InputStream} into the specified parameterized object type using the {@link #DEFAULT} marshaller.
	 *
	 * <p>
	 * Catches any {@link IOException} from the underlying stream and rethrows it as an unchecked
	 * {@link ParseException}.
	 *
	 * @param <T> The class type of the object to create.
	 * @param input The input stream.
	 * @param type The object type to create.
	 * @param args The type arguments of the class if it's a collection or map.
	 * @return The parsed object.
	 * @throws ParseException Malformed input encountered or an I/O error occurred on the underlying stream.
	 */
	public static <T> T to(InputStream input, Type type, Type... args) throws ParseException {
		try {
			return DEFAULT.read(input, type, args);
		} catch (IOException e) {
			throw new ParseException(e);
		}
	}

	/**
	 * Serializes a POJO to the specified {@link OutputStream} using the {@link #DEFAULT} marshaller.
	 *
	 * <p>
	 * Catches any {@link IOException} from the underlying stream and rethrows it as an unchecked
	 * {@link SerializeException}.
	 *
	 * @param object The object to serialize.
	 * @param output The output stream to serialize to.
	 * @throws SerializeException If a problem occurred trying to convert the output or an I/O error occurred on the underlying stream.
	 */
	public static void of(Object object, OutputStream output) throws SerializeException {
		try {
			DEFAULT.write(object, output);
		} catch (IOException e) {
			throw new SerializeException(e);
		}
	}

	/**
	 * Opens a low-level {@link TokenReader} cursor over the specified input using the {@link #DEFAULT} marshaller.
	 *
	 * @param input The input.
	 * @return A new {@link TokenReader}.
	 * @throws IOException If a problem occurred opening the underlying input.
	 */
	public static TokenReader toTokens(Object input) throws IOException {
		return DEFAULT.readTokens(input);
	}

	/**
	 * Opens a low-level {@link TokenWriter} generator over the specified output using the {@link #DEFAULT} marshaller.
	 *
	 * @param output The output.
	 * @return A new {@link TokenWriter}.
	 * @throws IOException If a problem occurred opening the underlying output.
	 */
	public static TokenWriter ofTokens(Object output) throws IOException {
		return DEFAULT.writeTokens(output);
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
	 * Opens a {@link RecordReader} that yields each element of a top-level wire array using the {@link #DEFAULT} marshaller.
	 *
	 * @param input The input.
	 * @return A new {@link RecordReader}.
	 * @throws IOException If a problem occurred opening the underlying input.
	 */
	public static RecordReader toArrayRecords(Object input) throws IOException {
		return DEFAULT.readArrayRecords(input);
	}

	/**
	 * Opens a {@link RecordWriter} that wraps each written value as one element of a top-level wire array using the {@link #DEFAULT} marshaller.
	 *
	 * @param output The output.
	 * @return A new {@link RecordWriter}.
	 * @throws IOException If a problem occurred opening the underlying output.
	 */
	public static RecordWriter ofArrayRecords(Object output) throws IOException {
		return DEFAULT.writeArrayRecords(output);
	}

	/**
	 * Constructor.
	 *
	 * <p>
	 * Uses {@link MsgPackSerializer#DEFAULT_SPACED_HEX} and {@link MsgPackParser#DEFAULT_SPACED_HEX}.
	 */
	public MsgPackSpacedHex() {
		super(MsgPackSerializer.DEFAULT_SPACED_HEX, MsgPackParser.DEFAULT_SPACED_HEX);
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
	 * 	MsgPackSpacedHex <jv>marshaller</jv> = MsgPackSpacedHex.<jsm>create</jsm>().build();
	 * </p>
	 *
	 * @return A new builder.
	 */
	public static Builder create() {
		return new Builder(MsgPackSerializer.DEFAULT_SPACED_HEX.copy(), MsgPackParser.DEFAULT_SPACED_HEX.copy());
	}

	/**
	 * Creates a builder seeded from this marshaller's serializer and parser.
	 *
	 * <p>
	 * Use it to derive a marshaller that is this one plus one or more changed settings.
	 *
	 * @return A new builder.
	 */
	@Override /* MsgPack */
	public Builder copy() {
		return new Builder(((MsgPackSerializer)getSerializer()).copy(), ((MsgPackParser)getParser()).copy());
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
	public MsgPackSpacedHex(MsgPackSerializer s, MsgPackParser p) {
		super(s, p);
	}

	/**
	 * Builder for {@link MsgPackSpacedHex}.
	 *
	 * <p>
	 * One builder carries both the serializer settings and the parser settings; {@link #build()} returns a reusable
	 * {@link MsgPackSpacedHex}.
	 *
	 * <p>
	 * This builder is a subtype of {@link MsgPack.Builder} and re-declares every chained method so that a chain
	 * stays a MsgPackSpacedHex.Builder.
	 */
	public static class Builder extends MsgPack.Builder {

		/**
		 * Constructor.
		 *
		 * @param s The serializer builder to configure.  Must not be <jk>null</jk>.
		 * @param p The parser builder to configure.  Must not be <jk>null</jk>.
		 */
		protected Builder(MsgPackSerializer.Builder s, MsgPackParser.Builder p) {
			super(s, p);
		}

		@Override
		public MsgPackSpacedHex build() {
			return new MsgPackSpacedHex(sb.build(), pb.build());
		}

		@Override public Builder serializer(Consumer<? super MsgPackSerializer.Builder> c) { super.serializer(c); return this; }
		@Override public Builder parser(Consumer<? super MsgPackParser.Builder> c) { super.parser(c); return this; }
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
		@Override public Builder binaryFormat(BinaryFormat value) { super.binaryFormat(value); return this; }
	}

	// END GENERATED BUILDER
}
