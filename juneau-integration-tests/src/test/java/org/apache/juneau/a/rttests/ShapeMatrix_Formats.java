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
package org.apache.juneau.a.rttests;

import java.util.*;
import java.util.function.*;

import org.apache.juneau.a.rttests.ShapeMatrix_Shapes.*;
import org.apache.juneau.marshall.avro.*;
import org.apache.juneau.marshall.bson.*;
import org.apache.juneau.marshall.cbor.*;
import org.apache.juneau.marshall.csv.*;
import org.apache.juneau.marshall.hjson.*;
import org.apache.juneau.marshall.hocon.*;
import org.apache.juneau.marshall.html.*;
import org.apache.juneau.marshall.ini.*;
import org.apache.juneau.marshall.ion.*;
import org.apache.juneau.marshall.javaprops.*;
import org.apache.juneau.marshall.jcs.*;
import org.apache.juneau.marshall.jena.*;
import org.apache.juneau.marshall.json.*;
import org.apache.juneau.marshall.json5.*;
import org.apache.juneau.marshall.json5l.*;
import org.apache.juneau.marshall.jsonl.*;
import org.apache.juneau.marshall.markdown.*;
import org.apache.juneau.marshall.msgpack.*;
import org.apache.juneau.marshall.parquet.*;
import org.apache.juneau.marshall.parser.*;
import org.apache.juneau.marshall.protobuf.*;
import org.apache.juneau.marshall.prototext.*;
import org.apache.juneau.marshall.serializer.*;
import org.apache.juneau.marshall.smile.*;
import org.apache.juneau.marshall.soap.*;
import org.apache.juneau.marshall.sse.*;
import org.apache.juneau.marshall.toml.*;
import org.apache.juneau.marshall.uon.*;
import org.apache.juneau.marshall.urlencoding.*;
import org.apache.juneau.marshall.xml.*;
import org.apache.juneau.marshall.yaml.*;

/**
 * Serializer and parser pairs used by {@link ShapeMatrix_Test}.
 *
 * <h2 class='topic'>Description</h2>
 * <p>
 * Each {@link Format} names one serializer and, when the format has one, the parser used to read the output back.
 * Two flags describe what the format can be asked to do:
 * <ul>
 * 	<li><c>oneWay</c> - the output is not meant to be parsed back (schema, event stream, SOAP envelope).
 * 	<li><c>erasesTypes</c> - values come back as strings, so only the serialized output is checked.
 * </ul>
 */
public final class ShapeMatrix_Formats {

	private ShapeMatrix_Formats() {}

	/**
	 * One serializer and parser pairing.
	 *
	 * @param name The format name used in the expectations table.
	 * @param serializer Creates a new serializer builder.
	 * @param parser Creates a new parser builder, or <jk>null</jk> if the format has no parser.
	 * @param oneWay Whether the output is not meant to be parsed back.
	 * @param erasesTypes Whether parsed values lose their types, so a round trip comparison is meaningless.
	 */
	public record Format(String name, Supplier<Serializer.Builder<?>> serializer, Supplier<Parser.Builder<?>> parser, boolean oneWay, boolean erasesTypes) {
		@Override public String toString() { return name; }

		/**
		 * Returns true if a round trip comparison applies to this format.
		 *
		 * @return True if the output can be parsed back and compared.
		 */
		public boolean roundTrips() {
			return parser != null && ! oneWay && ! erasesTypes;
		}

		/**
		 * Builds a serializer configured for the shape.
		 *
		 * @param shape The shape to serialize.
		 * @return A new serializer.
		 */
		public Serializer buildSerializer(Shape shape) {
			var b = serializer.get();
			b.keepNullProperties();
			b.addBeanTypes(shape.addBeanTypes());
			b.addRootType(shape.addBeanTypes());
			b.swaps(SWAPS);
			return b.build();
		}

		/**
		 * Builds a parser, or returns null if this format has none.
		 *
		 * @return A new parser, or <jk>null</jk>.
		 */
		public Parser buildParser() {
			if (parser == null)
				return null;
			var b = parser.get();
			b.swaps(SWAPS);
			return b.build();
		}
	}

	static final Class<?>[] SWAPS = {
		ShapeMatrix_Shapes.MoneySwap.class,
		ShapeMatrix_Shapes.TagSwap.class,
		ShapeMatrix_Shapes.TemperatureSwap.class
	};

	private static Format f(String name, Supplier<Serializer.Builder<?>> s, Supplier<Parser.Builder<?>> p) {
		return new Format(name, s, p, false, false);
	}

	private static Format oneWay(String name, Supplier<Serializer.Builder<?>> s) {
		return new Format(name, s, null, true, false);
	}

	private static Format erasing(String name, Supplier<Serializer.Builder<?>> s, Supplier<Parser.Builder<?>> p) {
		return new Format(name, s, p, false, true);
	}

	/**
	 * Returns every format.
	 *
	 * @return A new list of formats, in a stable order.
	 */
	public static List<Format> all() {
		var l = new ArrayList<Format>();
		l.add(f("Json", () -> JsonSerializer.create().numberStringFallback(), JsonParser::create));
		l.add(f("Json5", Json5Serializer::create, Json5Parser::create));
		l.add(f("Jsonl", () -> JsonlSerializer.create().numberStringFallback(), JsonlParser::create));
		l.add(f("Json5l", () -> Json5lSerializer.create().numberStringFallback(), Json5lParser::create));
		l.add(f("Jcs", () -> JcsSerializer.create().numberStringFallback(), JsonParser::create));
		l.add(f("Hjson", () -> HjsonSerializer.create().ws(), HjsonParser::create));
		l.add(f("Hocon", () -> HoconSerializer.create().ws(), HoconParser::create));
		l.add(f("Yaml", YamlSerializer::create, YamlParser::create));
		l.add(f("Toml", TomlSerializer::create, TomlParser::create));
		l.add(erasing("Ini", IniSerializer::create, IniParser::create));
		l.add(erasing("JavaProps", JavaPropsSerializer::create, JavaPropsParser::create));
		l.add(erasing("Csv", CsvSerializer::create, CsvParser::create));
		l.add(f("Markdown", MarkdownSerializer::create, MarkdownParser::create));
		l.add(f("MarkdownDoc", MarkdownDocSerializer::create, MarkdownDocParser::create));
		l.add(f("Xml", XmlSerializer::create, XmlParser::create));
		l.add(f("XmlDoc", XmlDocSerializer::create, XmlParser::create));
		l.add(f("Html", HtmlSerializer::create, HtmlParser::create));
		l.add(f("HtmlDoc", HtmlDocSerializer::create, HtmlParser::create));
		l.add(f("HtmlStrippedDoc", HtmlStrippedDocSerializer::create, HtmlParser::create));
		l.add(f("Uon", UonSerializer::create, UonParser::create));
		l.add(f("UrlEncoding", UrlEncodingSerializer::create, UrlEncodingParser::create));
		l.add(f("MsgPack", () -> MsgPackSerializer.create().numberStringFallback(), MsgPackParser::create));
		l.add(f("Cbor", CborSerializer::create, CborParser::create));
		l.add(f("Bson", BsonSerializer::create, BsonParser::create));
		l.add(f("Smile", SmileSerializer::create, SmileParser::create));
		l.add(f("Ion", IonSerializer::create, IonParser::create));
		l.add(f("IonBinary", IonBinarySerializer::create, IonBinaryParser::create));
		l.add(f("Avro", AvroSerializer::create, AvroParser::create));
		l.add(f("Parquet", ParquetSerializer::create, ParquetParser::create));
		l.add(f("Protobuf", ProtobufSerializer::create, ProtobufParser::create));
		l.add(f("Prototext", PrototextSerializer::create, PrototextParser::create));
		l.add(f("RdfXml", RdfXmlSerializer::create, RdfXmlParser::create));
		l.add(f("RdfXmlAbbrev", RdfXmlAbbrevSerializer::create, RdfXmlParser::create));
		l.add(f("RdfTurtle", TurtleSerializer::create, TurtleParser::create));
		l.add(f("RdfNTriple", NTripleSerializer::create, NTripleParser::create));
		l.add(f("RdfJsonLd", JsonLdSerializer::create, JsonLdParser::create));
		l.add(f("RdfThrift", RdfThriftSerializer::create, RdfThriftParser::create));
		l.add(f("RdfProto", RdfProtoSerializer::create, RdfProtoParser::create));
		l.add(oneWay("JsonSchema", JsonSchemaSerializer::create));
		l.add(new Format("Sse", SseSerializer::create, SseParser::create, true, false));
		l.add(oneWay("SoapXml", SoapXmlSerializer::create));
		return l;
	}
}
