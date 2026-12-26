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

import static org.apache.juneau.commons.utils.Shorts.*;
import static org.junit.jupiter.api.Assertions.*;

import java.util.*;

import org.apache.juneau.*;
import org.apache.juneau.marshall.cbor.*;
import org.apache.juneau.marshall.csv.*;
import org.apache.juneau.marshall.hjson.*;
import org.apache.juneau.marshall.html.*;
import org.apache.juneau.marshall.ion.*;
import org.apache.juneau.marshall.javaprops.*;
import org.apache.juneau.marshall.jcs.*;
import org.apache.juneau.marshall.jena.*;
import org.apache.juneau.marshall.json.*;
import org.apache.juneau.marshall.json5.*;
import org.apache.juneau.marshall.markdown.*;
import org.apache.juneau.marshall.msgpack.*;
import org.apache.juneau.marshall.avro.*;
import org.apache.juneau.marshall.smile.*;
import org.apache.juneau.marshall.toml.*;
import org.apache.juneau.marshall.uon.*;
import org.apache.juneau.marshall.urlencoding.*;
import org.apache.juneau.marshall.xml.*;
import org.apache.juneau.marshall.yaml.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.*;
import org.junit.jupiter.params.provider.*;

/**
 * Tests designed to serialize and parse objects to make sure we end up
 * with the same objects for all serializers and parsers.
 *
 * <p>
 * Round-trips a 20000-element object across every serializer/parser pair in the reactor, 10 times each;
 * tagged manual because the runtime cost is too high for the normal build, not because of a correctness issue.
 * </p>
 */
@Tag("manual")
@SuppressWarnings({
	"serial"  // serialVersionUID not required for test classes.
})
class RoundTripLargeObjects_Test extends TestBase {

	private static final int NUM_RUNS = 10;
	private static final int SIZE_PARAM = 20000;

	private static final RoundTrip_Tester[] TESTERS = {
		tester(1, "Json - default")
			.serializer(JsonSerializer.create().keepNullProperties())
			.parser(JsonParser.create())
			.build(),
		tester(2, "Json - readable")
			.serializer(JsonSerializer.create().ws().keepNullProperties())
			.parser(JsonParser.create())
			.build(),
		tester(3, "Json5 - default")
			.serializer(Json5Serializer.create().keepNullProperties())
			.parser(Json5Parser.create())
			.build(),
		tester(4, "Json5 - readable")
			.serializer(Json5Serializer.create().ws().keepNullProperties())
			.parser(Json5Parser.create())
			.build(),
		tester(5, "Xml DEFAULT w/namespaces,validation")
			.serializer(XmlSerializer.create().sq().ns().keepNullProperties().addNamespaceUrisToRoot().useWhitespace())
			.parser(XmlParser.create())
			.validateXml()
			.validateXmlWhitespace()
			.build(),
		tester(6, "Xml DEFAULT wo/namespaces,validation")
			.serializer(XmlSerializer.create().sq().keepNullProperties())
			.parser(XmlParser.create())
			.validateXmlWhitespace()
			.build(),
		tester(7, "Html")
			.serializer(HtmlSerializer.create().keepNullProperties())
			.parser(HtmlParser.create())
			.validateXmlWhitespace()
			.build(),
		tester(8, "UrlEncoding")
			.serializer(UrlEncodingSerializer.create().keepNullProperties())
			.parser(UrlEncodingParser.create())
			.build(),
		tester(9, "Uon")
			.serializer(UonSerializer.create().keepNullProperties())
			.parser(UonParser.create())
			.build(),
		tester(10, "MsgPack")
			.serializer(MsgPackSerializer.create().keepNullProperties())
			.parser(MsgPackParser.create())
			.build(),
		tester(11, "RdfXml")
			.serializer(RdfXmlSerializer.create().keepNullProperties().addBeanTypes().addRootType())
			.parser(RdfXmlParser.create())
			.build(),
		tester(12, "RdfThrift")
			.serializer(RdfThriftSerializer.create().keepNullProperties().addBeanTypes().addRootType())
			.parser(RdfThriftParser.create())
			.build(),
		tester(13, "RdfProto")
			.serializer(RdfProtoSerializer.create().keepNullProperties().addBeanTypes().addRootType())
			.parser(RdfProtoParser.create())
			.build(),
		tester(14, "RdfXmlAbbrev")
			.serializer(RdfXmlAbbrevSerializer.create().keepNullProperties().addBeanTypes().addRootType())
			.parser(RdfXmlParser.create())
			.build(),
		tester(15, "RdfTurtle")
			.serializer(TurtleSerializer.create().keepNullProperties().addBeanTypes().addRootType())
			.parser(TurtleParser.create())
			.build(),
		tester(16, "RdfN3")
			.serializer(N3Serializer.create().keepNullProperties().addBeanTypes().addRootType())
			.parser(N3Parser.create())
			.build(),
		tester(17, "RdfNtriple")
			.serializer(NTripleSerializer.create().keepNullProperties().addBeanTypes().addRootType())
			.parser(NTripleParser.create())
			.build(),
		tester(18, "RdfNquads")
			.serializer(NQuadsSerializer.create().keepNullProperties().addBeanTypes().addRootType())
			.parser(NQuadsParser.create())
			.build(),
		tester(19, "RdfTrig")
			.serializer(TriGSerializer.create().keepNullProperties().addBeanTypes().addRootType())
			.parser(TriGParser.create())
			.build(),
		tester(20, "RdfJsonLd")
			.serializer(JsonLdSerializer.create().keepNullProperties().addBeanTypes().addRootType())
			.parser(JsonLdParser.create())
			.build(),
		tester(21, "RdfJson")
			.serializer(RdfJsonSerializer.create().keepNullProperties().addBeanTypes().addRootType())
			.parser(RdfJsonParser.create())
			.build(),
		tester(22, "RdfTriX")
			.serializer(TriXSerializer.create().keepNullProperties().addBeanTypes().addRootType())
			.parser(TriXParser.create())
			.build(),
		tester(23, "Yaml - default")
			.serializer(YamlSerializer.create().keepNullProperties())
			.parser(YamlParser.create())
			.build(),
		tester(24, "Toml - default")
			.serializer(TomlSerializer.create())
			.parser(TomlParser.create())
			.build(),
		tester(25, "Csv - default")
			.serializer(CsvSerializer.create().keepNullProperties())
			.skipIf(o -> o == null || (o.getClass().isArray() && o.getClass().getComponentType().isPrimitive()))
			.returnOriginalObject()
			.build(),
		tester(26, "Markdown - default")
			.serializer(MarkdownSerializer.create().keepNullProperties().addBeanTypes().addRootType())
			.parser(MarkdownParser.create())
			.build(),
		tester(27, "Hjson - default")
			.serializer(HjsonSerializer.create().ws().keepNullProperties().addBeanTypes().addRootType())
			.parser(HjsonParser.create())
			.build(),
		tester(28, "Jcs - default")
			.serializer(JcsSerializer.create().keepNullProperties().addBeanTypes().addRootType())
			.parser(JsonParser.create())
			.skipIf(o -> o instanceof Double d && (d.isNaN() || d.isInfinite()))
			.build(),
		tester(29, "Cbor - default")
			.serializer(CborSerializer.create().keepNullProperties().addBeanTypes().addRootType())
			.parser(CborParser.create())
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
	};

	static RoundTrip_Tester[]  testers() {
		return TESTERS;
	}

	protected static RoundTrip_Tester.Builder tester(int index, String label) {
		return RoundTrip_Tester.create(index, label);
	}

	//====================================================================================================
	// test
	//====================================================================================================

	@ParameterizedTest
	@MethodSource("testers")
	void a01_largeMap(RoundTrip_Tester t) throws Exception {
		long startTime;
		var numRuns = NUM_RUNS;

		var a = A.create();
		var s = t.getSerializer();
		var p = t.getParser();
		System.err.println("\n---Speed test on " + t.label + "---"); // NOT DEBUG

		// Initialization run.
		Object r = s.write(a);
		System.err.println(f("Serialized size: %s ", (r instanceof String ? r.toString().length() : ((byte[])r).length))); // NOT DEBUG
		p.read(r, A.class);

		startTime = System.currentTimeMillis();
		for (var i = 0; i < numRuns; i++)
			r = s.write(a);
		System.err.println(f("Average serialize time: %sms", (System.currentTimeMillis()-startTime)/numRuns)); // NOT DEBUG
		startTime = System.currentTimeMillis();
		for (var i = 0; i < numRuns; i++)
			p.read(r, A.class);
		System.err.println(f("Average parsed time: %sms", (System.currentTimeMillis()-startTime)/numRuns)); // NOT DEBUG
		// Verify round-trip correctness
		var parsed = p.read(r, A.class);
		assertNotNull(parsed);
		assertEquals(a.a1Map.size(), parsed.a1Map.size());
		assertEquals(a.a1List.size(), parsed.a1List.size());
		assertEquals(a.a1Array.length, parsed.a1Array.length);
	}

	public static class A {
		public A1Map a1Map;
		public A1List a1List;
		public A1[] a1Array;

		static A create() {
			var a = new A();
			a.a1Map = new A1Map();
			a.a1List = new A1List();
			for (var i = 0; i < SIZE_PARAM; i++) {
				a.a1Map.put(String.valueOf(i), new A1());
				a.a1List.add(new A1());
			}
			a.a1Array = a.a1List.toArray(new A1[0]);
			return a;
		}
	}

	public static class A1 {
		public String f1 = "a123456789b123456789c123456789d123456789e123456789f123456789g123456789h123456789i123456789j123456789";
	}

	public static class A1Map extends LinkedHashMap<String,A1> {}

	public static class A1List extends LinkedList<A1> {}
}