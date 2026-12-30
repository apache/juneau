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

import org.apache.juneau.*;
import org.apache.juneau.marshall.bson.*;
import org.apache.juneau.marshall.cbor.*;
import org.apache.juneau.marshall.collections.*;
import org.apache.juneau.marshall.csv.*;
import org.apache.juneau.marshall.hjson.*;
import org.apache.juneau.marshall.json5l.*;
import org.apache.juneau.marshall.html.*;
import org.apache.juneau.marshall.ion.*;
import org.apache.juneau.marshall.javaprops.*;
import org.apache.juneau.marshall.jcs.*;
import org.apache.juneau.marshall.jena.*;
import org.apache.juneau.marshall.json.*;
import org.apache.juneau.marshall.json5.*;
import org.apache.juneau.marshall.jsonl.*;
import org.apache.juneau.marshall.markdown.*;
import org.apache.juneau.marshall.msgpack.*;
import org.apache.juneau.marshall.parquet.*;
import org.apache.juneau.marshall.avro.*;
import org.apache.juneau.marshall.smile.*;
import org.apache.juneau.marshall.uon.*;
import org.apache.juneau.marshall.urlencoding.*;
import org.apache.juneau.marshall.xml.*;
import org.apache.juneau.marshall.yaml.*;

/**
 * Tests designed to serialize and parse objects to make sure we end up
 * with the same objects for all serializers and parsers.
 */
public abstract class RoundTripTest_Base extends TestBase {

	private static final RoundTrip_Tester[] TESTERS = {
		tester(1, "Json - default")
			.serializer(JsonSerializer.create().keepNullProperties().addBeanTypes().addRootType())
			.parser(JsonParser.create())
			.build(),
		tester(2, "Json - readable")
			.serializer(JsonSerializer.create().ws().keepNullProperties().addBeanTypes().addRootType())
			.parser(JsonParser.create())
			.build(),
		tester(3, "Json5 - default")
			.serializer(Json5Serializer.create().keepNullProperties().addBeanTypes().addRootType())
			.parser(Json5Parser.create())
			.build(),
		tester(4, "Json5 - readable")
			.serializer(Json5Serializer.create().ws().keepNullProperties().addBeanTypes().addRootType())
			.parser(Json5Parser.create())
			.build(),
		tester(5, "Jsonl - default")
			.serializer(JsonlSerializer.create().keepNullProperties().addBeanTypes().addRootType())
			.parser(JsonlParser.create())
			.build(),
		tester(6, "Xml - namespaces, validation, readable")
			.serializer(XmlSerializer.create().ns().sq().keepNullProperties().addNamespaceUrisToRoot().useWhitespace().addBeanTypes().addRootType())
			.parser(XmlParser.create())
			.validateXmlWhitespace()
			.validateXml()
			.build(),
		tester(7, "Xml - no namespaces, validation")
			.serializer(XmlSerializer.create().sq().keepNullProperties().addBeanTypes().addRootType())
			.parser(XmlParser.create())
			.validateXmlWhitespace()
			.build(),
		tester(8, "Html - default")
			.serializer(HtmlSerializer.create().keepNullProperties().addBeanTypes().addRootType())
			.parser(HtmlParser.create())
			.validateXmlWhitespace()
			.build(),
		tester(9, "Html - readable")
			.serializer(HtmlSerializer.create().sq().ws().keepNullProperties().addBeanTypes().addRootType())
			.parser(HtmlParser.create())
			.validateXmlWhitespace()
			.build(),
		tester(10, "Html - with key/value headers")
			.serializer(HtmlSerializer.create().addKeyValueTableHeaders().addBeanTypes().addRootType())
			.parser(HtmlParser.create())
			.validateXmlWhitespace()
			.build(),
		tester(11, "Uon - default")
			.serializer(UonSerializer.create().keepNullProperties().addBeanTypes().addRootType())
			.parser(UonParser.create())
			.build(),
		tester(12, "Uon - readable")
			.serializer(UonSerializer.create().ws().keepNullProperties().addBeanTypes().addRootType())
			.parser(UonParser.create())
			.build(),
		tester(13, "Uon - encoded")
			.serializer(UonSerializer.create().encoding().keepNullProperties().addBeanTypes().addRootType())
			.parser(UonParser.create().decoding())
			.build(),
		tester(14, "UrlEncoding - default")
			.serializer(UrlEncodingSerializer.create().keepNullProperties().addBeanTypes().addRootType())
			.parser(UrlEncodingParser.create())
			.build(),
		tester(15, "UrlEncoding - readable")
			.serializer(UrlEncodingSerializer.create().ws().keepNullProperties().addBeanTypes().addRootType())
			.parser(UrlEncodingParser.create())
			.build(),
		tester(16, "UrlEncoding - expanded params")
			.serializer(UrlEncodingSerializer.create().expandedParams().addBeanTypes().addRootType())
			.parser(UrlEncodingParser.create().expandedParams())
			.build(),
		tester(17, "MsgPack")
			.serializer(MsgPackSerializer.create().keepNullProperties().addBeanTypes().addRootType())
			.parser(MsgPackParser.create())
			.build(),
		tester(18, "RdfXml")
			.serializer(RdfXmlSerializer.create().keepNullProperties().addBeanTypes().addRootType())
			.parser(RdfXmlParser.create())
			.build(),
		tester(19, "RdfThrift")
			.serializer(RdfThriftSerializer.create().keepNullProperties().addBeanTypes().addRootType())
			.parser(RdfThriftParser.create())
			.build(),
		tester(20, "RdfProto")
			.serializer(RdfProtoSerializer.create().keepNullProperties().addBeanTypes().addRootType())
			.parser(RdfProtoParser.create())
			.build(),
		tester(21, "Json schema")
			.serializer(JsonSchemaSerializer.create().keepNullProperties().addBeanTypes().addRootType())
			.returnOriginalObject()
			.build(),
		tester(22, "Yaml - default")
			.serializer(YamlSerializer.create().keepNullProperties().addBeanTypes().addRootType())
			.parser(YamlParser.create())
			.build(),
		tester(23, "Csv - default")
			.serializer(CsvSerializer.create().keepNullProperties())
			// CSV serialization is validated here without parsing (returnOriginalObject), analogous
			// to the JSON schema tester.  Full CSV round-trip tests are in CsvParser_Test.
			// Only test serialization of inputs that CSV can represent.
			// Optional-wrapped beans nested in other Optionals are written with their toString form.
			.skipIf(o -> !isCsvSerializableInput(o) || o != null && o.getClass().getName().contains("OptionalObjects_RoundTripTest$B05"))
			.returnOriginalObject()
			.rejectIdentityLeaks()
			.build(),
		tester(24, "Markdown - default")
			.serializer(MarkdownSerializer.create().keepNullProperties().addBeanTypes().addRootType())
			.parser(MarkdownParser.create())
			.build(),
		tester(25, "Hjson - default")
			.serializer(HjsonSerializer.create().ws().keepNullProperties().addBeanTypes().addRootType())
			.parser(HjsonParser.create())
			.build(),
		tester(26, "Jcs - default")
			.serializer(JcsSerializer.create().keepNullProperties().addBeanTypes().addRootType())
			.parser(JsonParser.create())
			.skipIf(o -> o instanceof Double d && (d.isNaN() || d.isInfinite()))
			.build(),
		tester(27, "Bson - default")
			.serializer(BsonSerializer.create().keepNullProperties().addBeanTypes().addRootType())
			.parser(BsonParser.create())
			.build(),
		tester(28, "Cbor - default")
			.serializer(CborSerializer.create().keepNullProperties().addBeanTypes().addRootType())
			.parser(CborParser.create())
			.build(),
		tester(29, "Parquet - default")
			.serializer(ParquetSerializer.create().addBeanTypes())
			.parser(ParquetParser.create())
			// Parquet skip conditions for inherent format limitations:
			// - MarshalledList/MarshalledMap (and flavored subclasses): static schema vs mixed types
			// - 2D arrays: Parquet has no nested array support
			.skipIf(o -> o instanceof MarshalledList || o instanceof MarshalledMap
				|| (o != null && isParquetIncompatibleBeanOrCollection(o))
				|| (o != null && o.getClass().isArray() && o.getClass().getComponentType().isArray()))
			.build(),
		tester(30, "JavaProps - default")
			.serializer(JavaPropsSerializer.create().keepNullProperties().addBeanTypes().addRootType())
			.parser(JavaPropsParser.create())
			.skipIf(RoundTripTest_Base::isJavaPropsIncompatible)
			.build(),
		tester(31, "Smile - default")
			.serializer(SmileSerializer.create().keepNullProperties().addBeanTypes().addRootType())
			.parser(SmileParser.create())
			.build(),
		tester(32, "Smile - shared strings, raw binary")
			.serializer(SmileSerializer.create().sharedStrings().rawBinary().keepNullProperties().addBeanTypes().addRootType())
			.parser(SmileParser.create())
			.build(),
		tester(33, "Ion - default")
			.serializer(IonSerializer.create().keepNullProperties().addBeanTypes().addRootType())
			.parser(IonParser.create())
			.build(),
		tester(34, "IonBinary - default")
			.serializer(IonBinarySerializer.create().keepNullProperties().addBeanTypes().addRootType())
			.parser(IonBinaryParser.create())
			.build(),
		tester(35, "Avro - default")
			.serializer(AvroSerializer.create().keepNullProperties().addBeanTypes().addRootType())
			.parser(AvroParser.create())
			.build(),
		tester(36, "Json5l - default")
			.serializer(Json5lSerializer.create().keepNullProperties().addBeanTypes().addRootType())
			.parser(Json5lParser.create())
			.build(),
	};

	static RoundTrip_Tester[]  testers() {
		return TESTERS;
	}

	protected static RoundTrip_Tester.Builder tester(int index, String label) {
		return RoundTrip_Tester.create(index, label);
	}

	/**
	 * Returns true if the object is outside what the Java properties format can represent.
	 *
	 * <p>
	 * The format has no line for an empty collection or map nested in another value, so it reads back as a missing
	 * value.  It cannot name a map entry whose key is null, it has no parent or name back-references, its leaves are
	 * strings, so untyped numbers and booleans in generic maps and lists read back as strings, and a
	 * {@code JsonSchema} holds union-typed properties that the string leaves cannot resolve.
	 */
	static boolean isJavaPropsIncompatible(Object o) {
		if (o instanceof MarshalledList || o instanceof MarshalledMap)
			return true;
		if (o instanceof Optional<?> opt && opt.isEmpty())
			return true;
		if (o instanceof Map<?,?> m)
			for (var k : m.keySet())
				if (k == null)
					return true;
		if (o == null)
			return false;
		var name = o.getClass().getName();
		if (name.contains("JsonSchema") || name.contains("NameProperty_RoundTripTest") || name.contains("ParentProperty_RoundTripTest"))
			return true;
		if (o instanceof Collection<?> c && c.isEmpty() || o instanceof Map<?,?> m2 && m2.isEmpty())
			return false;
		try {
			var json = JsonSerializer.DEFAULT.toString(o);
			return ! json.equals("{}") && ! json.equals("[]") && (json.contains("[]") || json.contains("{}"));
		} catch (Exception e) {
			// Not serializable as JSON, so it has no empty container to detect.
			return false;
		}
	}

	/**
	 * Returns true if the object contains structures Parquet cannot serialize due to inherent format limitations:
	 * recursive schemas, annotation-based reconstruction, null beans in collections, etc.
	 */
	private static boolean isParquetIncompatibleBeanOrCollection(Object o) {
		if (o == null) return false;
		var cls = o.getClass();
		var name = cls.getName();
		// JsonSchema has recursive structures (properties that contain other JsonSchema instances)
		if (name.contains("JsonSchema"))
			return true;
		// Beans with @NameProperty or @ParentProperty - Parquet parser hits ArrayIndexOutOfBoundsException
		// in readMapKeyValueColumnChunk due to nested map schema mismatch
		if (name.contains("NameProperty_RoundTripTest") || name.contains("ParentProperty_RoundTripTest"))
			return true;
		// Collection containing Class or other incompatible elements
		if (o instanceof Collection<?> c) {
			boolean hasNull = false;
			Object firstNonNull = null;
			for (var elem : c) {
				if (elem == null) { hasNull = true; continue; }
				if (elem instanceof Class || isParquetIncompatibleBeanOrCollection(elem)) return true;
				if (firstNonNull == null) firstNonNull = elem;
			}
			// Parquet cannot encode a null bean in a list (no row-null sentinel in flat schema)
			if (hasNull && firstNonNull != null && isUserDefinedBeanInstance(firstNonNull))
				return true;
		}
		// Map containing Class keys/values or other incompatible elements
		if (o instanceof Map<?,?> m) {
			for (var k : m.keySet())
				if (k instanceof Class || (k != null && isParquetIncompatibleBeanOrCollection(k)))
					return true;
			for (var v : m.values())
				if (v instanceof Class || (v != null && isParquetIncompatibleBeanOrCollection(v)))
					return true;
		}
		return false;
	}

	/**
	 * Returns true if the object is a user-defined bean instance (not a scalar, array, collection, or JDK type).
	 * Used to detect collections of beans that contain null elements, which Parquet cannot encode faithfully.
	 */
	private static boolean isUserDefinedBeanInstance(Object o) {
		if (o == null) return false;
		var cls = o.getClass();
		return !cls.isPrimitive()
			&& !cls.isArray()
			&& !(o instanceof Number)
			&& !(o instanceof String)
			&& !(o instanceof Boolean)
			&& !(o instanceof Character)
			&& !(o instanceof Optional)
			&& !(o instanceof Collection)
			&& !(o instanceof Map)
			&& !cls.getName().startsWith("java.")
			&& !cls.getName().startsWith("javax.");
	}

	/**
	 * Returns true if the object can be serialized to CSV without error.
	 *
	 * <p>
	 * CSV supports byte[], primitive arrays ([1;2;3]), nested structures (when enabled),
	 * and type discriminators. Only 2D+ primitive arrays are excluded.
	 */
	protected static boolean isCsvSerializableInput(Object o) {
		if (o == null) return false;
		var cls = o.getClass();
		// Skip 2D+ primitive arrays (int[][], etc.) - not supported
		if (cls.isArray()) {
			var ct = cls.getComponentType();
			if (ct.isArray() && ct.getComponentType().isPrimitive()) return false;
		}
		return true;
	}
}