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

import java.lang.reflect.*;
import java.nio.charset.*;

import org.apache.juneau.marshall.*;
import org.apache.juneau.marshall.parser.*;
import org.apache.juneau.marshall.serializer.*;

/**
 * A subclass of {@link Marshaller} for character-based serializers and parsers.
 *
 * <h2 class='section'>See Also:</h2><ul>
 * 	<li class='link'><a class="doclink" href="https://juneau.apache.org/docs/topics/Marshallers">Marshallers</a>
 * </ul>
 */
public class CharMarshaller extends Marshaller {
	private final ReaderParser p;
	private final WriterSerializer s;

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
	public CharMarshaller(WriterSerializer s, ReaderParser p) {
		super(s, p);
		this.s = s;
		this.p = p;
	}

	/**
	 * Same as {@link #read(Object,Class)} but reads from a string and thus doesn't throw an <c>IOException</c>.
	 *
	 * <p>
	 * This is the preferred parse method for simple types since you don't need to cast the results.
	 *
	 * <h4 class='section'>Examples:</h4>
	 * <p class='bjava'>
	 * 	Marshaller <jv>marshaller</jv> = Json.<jsf>DEFAULT</jsf>;
	 *
	 * 	<jc>// Parse into a string.</jc>
	 * 	String <jv>string</jv> = <jv>marshaller</jv> .read(<jv>json</jv>, String.<jk>class</jk>);
	 *
	 * 	<jc>// Parse into a bean.</jc>
	 * 	MyBean <jv>bean</jv> = <jv>marshaller</jv> .read(<jv>json</jv>, MyBean.<jk>class</jk>);
	 *
	 * 	<jc>// Parse into a bean array.</jc>
	 * 	MyBean[] <jv>beanArray</jv> = <jv>marshaller</jv> .read(<jv>json</jv>, MyBean[].<jk>class</jk>);
	 *
	 * 	<jc>// Parse into a linked-list of objects.</jc>
	 * 	List <jv>list</jv> = <jv>marshaller</jv> .read(<jv>json</jv>, LinkedList.<jk>class</jk>);
	 *
	 * 	<jc>// Parse into a map of object keys/values.</jc>
	 * 	Map <jv>map</jv> = <jv>marshaller</jv> .read(<jv>json</jv>, TreeMap.<jk>class</jk>);
	 * </p>
	 *
	 * @param <T> The class type of the object being created.
	 * @param input The input.
	 * @param type The object type to create.
	 * @return The parsed object.
	 * @throws ParseException Malformed input encountered.
	 */
	public final <T> T read(String input, Class<T> type) throws ParseException {
		return p.read(input, type);
	}

	/**
	 * Same as {@link #read(Object,Type,Type...)} but reads from a string and thus doesn't throw an <c>IOException</c>.
	 *
	 * @param <T> The class type of the object to create.
	 * @param input The input.
	 * @param type
	 * 	The object type to create.
	 * 	<br>Can be any of the following: {@link ClassMeta}, {@link Class}, {@link ParameterizedType}, {@link GenericArrayType}
	 * @param args
	 * 	The type arguments of the class if it's a collection or map.
	 * 	<br>Can be any of the following: {@link ClassMeta}, {@link Class}, {@link ParameterizedType}, {@link GenericArrayType}
	 * 	<br>Ignored if the main type is not a map or collection.
	 * @return The parsed object.
	 * @throws ParseException Malformed input encountered.
	 * @see MarshallingSession#getClassMeta(Type,Type...) for argument syntax for maps and collections.
	 */
	public final <T> T read(String input, Type type, Type...args) throws ParseException {
		return p.read(input, type, args);
	}

	/**
	 * Serializes a POJO directly to a <c>String</c>.
	 *
	 * @param object The object to serialize.
	 * @return
	 * 	The serialized object.
	 * @throws SerializeException If a problem occurred trying to convert the output.
	 */
	public final String write(Object object) throws SerializeException {
		return s.writeToString(object);
	}

	/**
	 * Builder for a character-based marshaller facade whose format controls its own layout.
	 *
	 * <p>
	 * Adds {@link #streamCharset(Charset)} to the common {@link Marshaller.Builder} surface.
	 * Facades whose format has a fixed layout use this builder directly; facades whose layout is configurable use
	 * {@link FormattedBuilder}.
	 *
	 * @param <SELF> The concrete builder type, returned from every chained method.
	 * @param <M> The facade type returned from {@link #build()}.
	 * @param <SB> The serializer builder type.
	 * @param <PB> The parser builder type.
	 */
	@SuppressWarnings({
		"java:S119" // 'SELF', 'SB' and 'PB' are intentional CRTP and builder-pairing type parameter names, clearer than single letters.
	})
	public abstract static class Builder<SELF extends Builder<SELF,M,SB,PB>, M extends CharMarshaller, SB extends WriterSerializer.Builder<?>, PB extends ReaderParser.Builder<?>> extends Marshaller.Builder<SELF,M,SB,PB> {

		/**
		 * Constructor.
		 *
		 * @param sb The serializer builder to configure.  Must not be <jk>null</jk>.
		 * @param pb The parser builder to configure.  Must not be <jk>null</jk>.
		 */
		protected Builder(SB sb, PB pb) {
			super(sb, pb);
		}

		/**
		 * Sets the charset used to convert between bytes and characters on both the serializer and the parser.
		 *
		 * @param value The new value.  Must not be <jk>null</jk>.
		 * @return This object.
		 * @see WriterSerializer.Builder#streamCharset(Charset)
		 * @see ReaderParser.Builder#streamCharset(Charset)
		 */
		public SELF streamCharset(Charset value) {
			sb.streamCharset(value);
			pb.streamCharset(value);
			return self();
		}
	}

	/**
	 * Builder for a character-based marshaller facade whose layout is configurable.
	 *
	 * <p>
	 * Adds the serializer layout methods ({@link #ws()}, {@link #useWhitespace()}, {@link #sq()},
	 * {@link #quoteChar(char)}, {@link #quoteCharOverride(char)}, {@link #maxIndent(int)}) to {@link Builder}.
	 * All of them configure the serializer only.
	 *
	 * @param <SELF> The concrete builder type, returned from every chained method.
	 * @param <M> The facade type returned from {@link #build()}.
	 * @param <SB> The serializer builder type.
	 * @param <PB> The parser builder type.
	 */
	@SuppressWarnings({
		"java:S119" // 'SELF', 'SB' and 'PB' are intentional CRTP and builder-pairing type parameter names, clearer than single letters.
	})
	public abstract static class FormattedBuilder<SELF extends FormattedBuilder<SELF,M,SB,PB>, M extends CharMarshaller, SB extends WriterSerializer.Builder<?>, PB extends ReaderParser.Builder<?>> extends Builder<SELF,M,SB,PB> {

		/**
		 * Constructor.
		 *
		 * @param sb The serializer builder to configure.  Must not be <jk>null</jk>.
		 * @param pb The parser builder to configure.  Must not be <jk>null</jk>.
		 */
		protected FormattedBuilder(SB sb, PB pb) {
			super(sb, pb);
		}

		/**
		 * Enables whitespace (indentation and newlines) in the output.
		 *
		 * <p>
		 * Same as {@link #useWhitespace()}.
		 *
		 * @return This object.
		 * @see WriterSerializer.Builder#ws()
		 */
		public SELF ws() {
			sb.ws();
			return self();
		}

		/**
		 * Enables whitespace (indentation and newlines) in the output.
		 *
		 * @return This object.
		 * @see WriterSerializer.Builder#useWhitespace()
		 */
		public SELF useWhitespace() {
			sb.useWhitespace();
			return self();
		}

		/**
		 * Same as {@link #useWhitespace()} but with an explicit value.
		 *
		 * @param value The new value.
		 * @return This object.
		 * @see WriterSerializer.Builder#useWhitespace(boolean)
		 */
		public SELF useWhitespace(boolean value) {
			sb.useWhitespace(value);
			return self();
		}

		/**
		 * Uses single quotes instead of double quotes in the output.
		 *
		 * @return This object.
		 * @see WriterSerializer.Builder#sq()
		 */
		public SELF sq() {
			sb.sq();
			return self();
		}

		/**
		 * Sets the quote character used in the output.
		 *
		 * @param value The new value.
		 * @return This object.
		 * @see WriterSerializer.Builder#quoteChar(char)
		 */
		public SELF quoteChar(char value) {
			sb.quoteChar(value);
			return self();
		}

		/**
		 * Sets the quote character used in the output, overriding any format default.
		 *
		 * @param value The new value.
		 * @return This object.
		 * @see WriterSerializer.Builder#quoteCharOverride(char)
		 */
		public SELF quoteCharOverride(char value) {
			sb.quoteCharOverride(value);
			return self();
		}

		/**
		 * Sets the maximum indentation level in the output.
		 *
		 * @param value The new value.
		 * @return This object.
		 * @see WriterSerializer.Builder#maxIndent(int)
		 */
		public SELF maxIndent(int value) {
			sb.maxIndent(value);
			return self();
		}
	}
}