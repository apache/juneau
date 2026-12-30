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

import java.io.*;
import java.lang.reflect.*;

import org.apache.juneau.marshall.annotated.*;
import org.apache.juneau.marshall.avro.*;
import org.apache.juneau.marshall.parser.*;
import org.apache.juneau.marshall.serializer.*;

/**
 * A pairing of a {@link AvroSerializer} and {@link AvroParser} into a single class with convenience read/write methods.
 *
 * <p>
 * Output is binary (<code><jk>byte</jk>[]</code>) in Apache Avro Object Container File format (embedded schema).
 *
 * <h2 class='figure'>Examples:</h2>
 * <p class='bjava'>
 * 	<jc>// Using static convenience methods</jc>
 * 	byte[] <jv>avro</jv> = Avro.<jsm>of</jsm>(<jv>myBean</jv>);
 * 	MyBean <jv>parsed</jv> = Avro.<jsm>to</jsm>(<jv>avro</jv>, MyBean.<jk>class</jk>);
 * </p>
 * <p class='bjava'>
 * 	<jc>// Using the DEFAULT instance</jc>
 * 	byte[] <jv>avro</jv> = Avro.<jsf>DEFAULT</jsf>.write(<jv>myBean</jv>);
 * 	MyBean <jv>parsed</jv> = Avro.<jsf>DEFAULT</jsf>.read(<jv>avro</jv>, MyBean.<jk>class</jk>);
 * </p>
 *
 * <h2 class='section'>See Also:</h2><ul>
 * 	<li class='link'><a class="doclink" href="https://juneau.apache.org/docs/topics/Marshallers">Marshallers</a>
 * 	<li class='link'><a class="doclink" href="https://juneau.apache.org/docs/topics/Avro">Avro</a>
 * </ul>
 */
public class Avro extends StreamMarshaller {

	/**
	 * Default reusable instance.
	 */
	public static final Avro DEFAULT = new Avro();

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
	 * Serializes a POJO using the {@link #DEFAULT} marshaller and reports what each byte range of the output means.
	 *
	 * <p>
	 * The bytes are identical to those produced by {@link #of(Object)}.  The same method is reachable as
	 * <c>Avro.<jsf>DEFAULT</jsf>.annotate(<jv>object</jv>)</c>; use {@link #writeAnnotated(Object)} to annotate with
	 * the serializer settings of a configured marshaller.
	 *
	 * <h4 class='section'>Example:</h4>
	 * <p class='bjava'>
	 * 	System.<jsf>out</jsf>.println(Avro.<jsm>annotate</jsm>(<jv>myBean</jv>).toText());
	 * </p>
	 *
	 * @param object The object to serialize.
	 * @return The bytes together with their segments.  Never <jk>null</jk>.
	 * @throws SerializeException If a problem occurred trying to convert the output.
	 */
	public static AnnotatedBinary annotate(Object object) throws SerializeException {
		return DEFAULT.writeAnnotated(object);
	}

	/**
	 * Serializes a POJO using this marshaller's serializer and reports what each byte range of the output means.
	 *
	 * @param object The object to serialize.
	 * @return The bytes together with their segments.  Never <jk>null</jk>.
	 * @throws SerializeException If a problem occurred trying to convert the output.
	 */
	public AnnotatedBinary writeAnnotated(Object object) throws SerializeException {
		return ((BinaryAnnotatable)getSerializer()).annotate(object);
	}

	/**
	 * Constructor.
	 *
	 * <p>
	 * Uses {@link AvroSerializer#DEFAULT} and {@link AvroParser#DEFAULT}.
	 */
	public Avro() {
		this(AvroSerializer.DEFAULT, AvroParser.DEFAULT);
	}

	/**
	 * Constructor.
	 *
	 * @param s The serializer to use for serializing output.
	 * @param p The parser to use for parsing input.
	 */
	public Avro(AvroSerializer s, AvroParser p) {
		super(s, p);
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
	 * 	Avro <jv>marshaller</jv> = Avro.<jsm>create</jsm>().build();
	 * </p>
	 *
	 * @return A new builder.
	 */
	public static Builder create() {
		return new Builder(AvroSerializer.DEFAULT.copy(), AvroParser.DEFAULT.copy());
	}

	/**
	 * Creates a builder seeded from this marshaller's serializer and parser.
	 *
	 * <p>
	 * Use it to derive a marshaller that is this one plus one or more changed settings.
	 *
	 * @return A new builder.
	 */
	public Builder copy() {
		return new Builder(((AvroSerializer)getSerializer()).copy(), ((AvroParser)getParser()).copy());
	}

	/**
	 * Builder for {@link Avro}.
	 *
	 * <p>
	 * One builder carries both the serializer settings and the parser settings; {@link #build()} returns a reusable
	 * {@link Avro}.
	 */
	public static class Builder extends StreamMarshaller.Builder<Builder, Avro, AvroSerializer.Builder, AvroParser.Builder> {

		/**
		 * Constructor.
		 *
		 * @param s The serializer builder to configure.  Must not be <jk>null</jk>.
		 * @param p The parser builder to configure.  Must not be <jk>null</jk>.
		 */
		protected Builder(AvroSerializer.Builder s, AvroParser.Builder p) {
			super(s, p);
		}

		@Override
		public Avro build() {
			return new Avro(sb.build(), pb.build());
		}
	}

	// END GENERATED BUILDER
}
