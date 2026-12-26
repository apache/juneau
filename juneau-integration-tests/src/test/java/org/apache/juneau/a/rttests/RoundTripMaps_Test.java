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

import static org.apache.juneau.commons.utils.CollectionUtils.*;
import static org.apache.juneau.commons.utils.Shorts.*;
import static org.junit.jupiter.api.Assertions.*;

import java.time.*;
import java.util.*;

import org.apache.juneau.*;
import org.apache.juneau.marshall.*;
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
import org.apache.juneau.marshall.parquet.*;
import org.apache.juneau.marshall.serializer.*;
import org.apache.juneau.marshall.avro.*;
import org.apache.juneau.marshall.smile.*;
import org.apache.juneau.marshall.toml.*;
import org.apache.juneau.marshall.uon.*;
import org.apache.juneau.marshall.urlencoding.*;
import org.apache.juneau.marshall.xml.*;
import org.apache.juneau.marshall.yaml.*;
import org.junit.jupiter.params.*;
import org.junit.jupiter.params.provider.*;

/**
 * Tests designed to serialize and parse objects to make sure we end up
 * with the same objects for all serializers and parsers.
 */
@SuppressWarnings({
	"deprecation", // Date-keyed map tests use the deprecated new Date(year, month, day, ...) constructor for fixed values
	"java:S1640" // HashMap required in one test for null key support (EnumMap doesn't allow)
})
class RoundTripMaps_Test extends TestBase {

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
		tester(5, "Xml - namespaces, validation, readable")
			.serializer(XmlSerializer.create().ns().sq().keepNullProperties().addNamespaceUrisToRoot().useWhitespace().addBeanTypes().addRootType())
			.parser(XmlParser.create())
			.validateXmlWhitespace()
			.validateXml()
			.build(),
		tester(6, "Xml - no namespaces, validation")
			.serializer(XmlSerializer.create().sq().keepNullProperties().addBeanTypes().addRootType())
			.parser(XmlParser.create())
			.validateXmlWhitespace()
			.build(),
		tester(7, "Html - default")
			.serializer(HtmlSerializer.create().keepNullProperties().addBeanTypes().addRootType())
			.parser(HtmlParser.create())
			.validateXmlWhitespace()
			.build(),
		tester(8, "Html - readable")
			.serializer(HtmlSerializer.create().sq().ws().keepNullProperties().addBeanTypes().addRootType())
			.parser(HtmlParser.create())
			.validateXmlWhitespace()
			.build(),
		tester(9, "Html - with key/value headers")
			.serializer(HtmlSerializer.create().addKeyValueTableHeaders().addBeanTypes().addRootType())
			.parser(HtmlParser.create())
			.validateXmlWhitespace()
			.build(),
		tester(10, "Uon - default")
			.serializer(UonSerializer.create().keepNullProperties().addBeanTypes().addRootType())
			.parser(UonParser.create())
			.build(),
		tester(11, "Uon - readable")
			.serializer(UonSerializer.create().ws().keepNullProperties().addBeanTypes().addRootType())
			.parser(UonParser.create())
			.build(),
		tester(12, "Uon - encoded")
			.serializer(UonSerializer.create().encoding().keepNullProperties().addBeanTypes().addRootType())
			.parser(UonParser.create().decoding())
			.build(),
		tester(13, "UrlEncoding - default")
			.serializer(UrlEncodingSerializer.create().keepNullProperties().addBeanTypes().addRootType())
			.parser(UrlEncodingParser.create())
			.build(),
		tester(14, "UrlEncoding - readable")
			.serializer(UrlEncodingSerializer.create().ws().keepNullProperties().addBeanTypes().addRootType())
			.parser(UrlEncodingParser.create())
			.build(),
		tester(15, "UrlEncoding - expanded params")
			.serializer(UrlEncodingSerializer.create().expandedParams().addBeanTypes().addRootType())
			.parser(UrlEncodingParser.create().expandedParams())
			.build(),
		tester(16, "MsgPack")
			.serializer(MsgPackSerializer.create().keepNullProperties().addBeanTypes().addRootType())
			.parser(MsgPackParser.create())
			.build(),
		tester(17, "RdfXml")
			.serializer(RdfXmlSerializer.create().keepNullProperties().addBeanTypes().addRootType())
			.parser(RdfXmlParser.create())
			.build(),
		tester(18, "RdfThrift")
			.serializer(RdfThriftSerializer.create().keepNullProperties().addBeanTypes().addRootType())
			.parser(RdfThriftParser.create())
			.build(),
		tester(19, "RdfProto")
			.serializer(RdfProtoSerializer.create().keepNullProperties().addBeanTypes().addRootType())
			.parser(RdfProtoParser.create())
			.build(),
		tester(20, "RdfXmlAbbrev")
			.serializer(RdfXmlAbbrevSerializer.create().keepNullProperties().addBeanTypes().addRootType())
			.parser(RdfXmlParser.create())
			.build(),
		tester(21, "RdfTurtle")
			.serializer(TurtleSerializer.create().keepNullProperties().addBeanTypes().addRootType())
			.parser(TurtleParser.create())
			.build(),
		tester(22, "RdfN3")
			.serializer(N3Serializer.create().keepNullProperties().addBeanTypes().addRootType())
			.parser(N3Parser.create())
			.build(),
		tester(23, "RdfNtriple")
			.serializer(NTripleSerializer.create().keepNullProperties().addBeanTypes().addRootType())
			.parser(NTripleParser.create())
			.build(),
		tester(24, "RdfNquads")
			.serializer(NQuadsSerializer.create().keepNullProperties().addBeanTypes().addRootType())
			.parser(NQuadsParser.create())
			.build(),
		tester(25, "RdfTrig")
			.serializer(TriGSerializer.create().keepNullProperties().addBeanTypes().addRootType())
			.parser(TriGParser.create())
			.build(),
		tester(26, "RdfJsonLd")
			.serializer(JsonLdSerializer.create().keepNullProperties().addBeanTypes().addRootType())
			.parser(JsonLdParser.create())
			.build(),
		tester(27, "RdfJson")
			.serializer(RdfJsonSerializer.create().keepNullProperties().addBeanTypes().addRootType())
			.parser(RdfJsonParser.create())
			.build(),
		tester(28, "RdfTriX")
			.serializer(TriXSerializer.create().keepNullProperties().addBeanTypes().addRootType())
			.parser(TriXParser.create())
			.build(),
		tester(29, "Json schema")
			.serializer(JsonSchemaSerializer.create().keepNullProperties().addBeanTypes().addRootType())
			.returnOriginalObject()
			.build(),
		tester(30, "Yaml - default")
			.serializer(YamlSerializer.create().keepNullProperties().addBeanTypes().addRootType())
			.parser(YamlParser.create())
			.build(),
		tester(31, "Toml - default")
			.serializer(TomlSerializer.create())
			.parser(TomlParser.create())
			.build(),
		tester(32, "Csv - default")
			.serializer(CsvSerializer.create().keepNullProperties())
			.skipIf(o -> o == null || (o.getClass().isArray() && o.getClass().getComponentType().isPrimitive()))
			.returnOriginalObject()
			.build(),
		tester(33, "Markdown - default")
			.serializer(MarkdownSerializer.create().keepNullProperties().addBeanTypes().addRootType())
			.parser(MarkdownParser.create())
			.build(),
		tester(34, "Hjson - default")
			.serializer(HjsonSerializer.create().ws().keepNullProperties().addBeanTypes().addRootType())
			.parser(HjsonParser.create())
			.build(),
		tester(35, "Jcs - default")
			.serializer(JcsSerializer.create().keepNullProperties().addBeanTypes().addRootType())
			.parser(JsonParser.create())
			.skipIf(o -> o instanceof Double d && (d.isNaN() || d.isInfinite()))
			.build(),
		tester(36, "Cbor - default")
			.serializer(CborSerializer.create().keepNullProperties().addBeanTypes().addRootType())
			.parser(CborParser.create())
			.build(),
		tester(37, "Parquet - default")
			.serializer(ParquetSerializer.create().keepNullProperties().addBeanTypes().addRootType())
			.parser(ParquetParser.create())
			.build(),
		tester(38, "JavaProps - default")
			.serializer(JavaPropsSerializer.create().keepNullProperties().addBeanTypes().addRootType())
			.parser(JavaPropsParser.create())
			.skipIf(RoundTripTest_Base::isJavaPropsIncompatible)
			.build(),
		tester(39, "Smile - default")
			.serializer(SmileSerializer.create().keepNullProperties().addBeanTypes().addRootType())
			.parser(SmileParser.create())
			.build(),
		tester(40, "Smile - shared strings, raw binary")
			.serializer(SmileSerializer.create().sharedStrings().rawBinary().keepNullProperties().addBeanTypes().addRootType())
			.parser(SmileParser.create())
			.build(),
		tester(41, "Ion - default")
			.serializer(IonSerializer.create().keepNullProperties().addBeanTypes().addRootType())
			.parser(IonParser.create())
			.build(),
		tester(42, "IonBinary - default")
			.serializer(IonBinarySerializer.create().keepNullProperties().addBeanTypes().addRootType())
			.parser(IonBinaryParser.create())
			.build(),
		tester(43, "Avro - default")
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
	// Map<Integer,String> test
	//====================================================================================================

	@ParameterizedTest
	@MethodSource("testers")
	void a01_mapIntegerString(RoundTrip_Tester t) throws Exception {
		var x = new TreeMap<Integer,String>();
		x.put(1, "a");
		x.put(2, null);
		x = t.roundTrip(x, TreeMap.class, Integer.class, String.class);
		assertEquals("a", x.get(1));
		assertNull(null, x.get(2));

		Map<Integer,String> x2 = m(1, "a", 2, null, null, "b");
		x2 = t.roundTrip(x2, HashMap.class, Integer.class, String.class);
		assertEquals("a", x2.get(1));
		assertNull(x2.get(2));
		assertEquals("b", x2.get(null));
	}

	//====================================================================================================
	// Map<Boolean,String> test
	//====================================================================================================

	@ParameterizedTest
	@MethodSource("testers")
	void a02_mapBooleanString(RoundTrip_Tester t) throws Exception {
		var x = new TreeMap<Boolean,String>();
		x.put(true, "a");
		x.put(false, null);
		x = t.roundTrip(x, TreeMap.class, Boolean.class, String.class);
		assertEquals("a", x.get(true));
		assertNull(null, x.get(false));

		Map<Boolean,String> x2 = m(true, "a", false, null, null, "b");
		x2 = t.roundTrip(x2, HashMap.class, Boolean.class, String.class);
		assertEquals("a", x2.get(true));
		assertNull(x2.get(false));
		assertEquals("b", x2.get(null));
	}

	//====================================================================================================
	// Map<byte[],String> test
	//====================================================================================================

	@ParameterizedTest
	@MethodSource("testers")
	void a03_mapByteArrayString(RoundTrip_Tester t) throws Exception {

		// Note, you cannot really test maps with byte[] keys since byte[] does not test for equality.
		// So just test serialization.
		String e;
		Object r;

		var x = map();
		x.put(bytes(1,2,3), "a");
		x.put(bytes(4,5,6), null);
		x.put(null, "b");

		var s = (Serializer)Json5Serializer.create().keepNullProperties().binaryFormat(BinaryFormat.BASE64).build();
		e = "{AQID:'a',BAUG:null,null:'b'}";
		r = s.write(x);
		assertEquals(e, r);

		s = XmlSerializer.create().ns().sq().keepNullProperties().binaryFormat(BinaryFormat.BASE64).build();
		e = "<object><AQID>a</AQID><BAUG _type='null'/><_x0000_>b</_x0000_></object>";
		r = s.write(x);
		assertEquals(e, r);

		s = HtmlSerializer.create().sq().keepNullProperties().addKeyValueTableHeaders().binaryFormat(BinaryFormat.BASE64).build();
		e = "<table><tr><th>key</th><th>value</th></tr><tr><td>AQID</td><td>a</td></tr><tr><td>BAUG</td><td><null/></td></tr><tr><td><null/></td><td>b</td></tr></table>";
		r = s.write(x);
		assertEquals(e, r);

		s = UonSerializer.create().encoding().keepNullProperties().binaryFormat(BinaryFormat.BASE64).build();
		e = "(AQID=a,BAUG=null,null=b)";
		r = s.write(x);
		assertEquals(e, r);

		s = UrlEncodingSerializer.create().keepNullProperties().binaryFormat(BinaryFormat.BASE64).build();
		e = "AQID=a&BAUG=null&null=b";
		r = s.write(x);
		assertEquals(e, r);
	}

	//====================================================================================================
	// Map<Date,String> test
	//====================================================================================================

	@ParameterizedTest
	@MethodSource("testers")
	void a04_mapDateString(RoundTrip_Tester t) throws Exception {
		var xd1 = new Date(1,2,3,4,5,6);
		var xd2 = new Date(2,3,4,5,6,7);

		var x = new TreeMap<Date,String>();
		x.put(xd1, "a");
		x.put(xd2, null);
		x = t.roundTrip(x, TreeMap.class, Date.class, String.class);
		assertEquals("a", x.get(xd1));
		assertNull(null, x.get(xd2));

		Map<Date,String> x2 = m(xd1, "a", xd2, null, null, "b");
		x2 = t.roundTrip(x2, HashMap.class, Date.class, String.class);
		assertEquals("a", x2.get(xd1));
		assertNull(x2.get(xd2));
		assertEquals("b", x2.get(null));
	}

	//====================================================================================================
	// Map<Calendar,String> test
	//====================================================================================================

	@ParameterizedTest
	@MethodSource("testers")
	void a05_mapCalendarString(RoundTrip_Tester t) throws Exception {
		var xc1 = GregorianCalendar.from(ZonedDateTime.parse("2012-12-21T12:34:56Z"));
		var xc2 = GregorianCalendar.from(ZonedDateTime.parse("2012-12-21T12:34:57Z"));

		var x = new TreeMap<Calendar,String>();
		x.put(xc1, "a");
		x.put(xc2, null);
		x = t.roundTrip(x, TreeMap.class, GregorianCalendar.class, String.class);
		assertEquals("a", x.get(xc1));
		assertNull(null, x.get(xc2));

		Map<Calendar,String> x2 = m(xc1, "a", xc2, null, null, "b");
		x2 = t.roundTrip(x2, HashMap.class, GregorianCalendar.class, String.class);

		assertEquals("a", x2.get(xc1));
		assertNull(x2.get(xc2));
		assertEquals("b", x2.get(null));
	}

	//====================================================================================================
	// Map<Enum,String> test
	//====================================================================================================

	@ParameterizedTest
	@MethodSource("testers")
	void a06_mapEnumString(RoundTrip_Tester t) throws Exception {

		var x = new TreeMap<TestEnum,String>();
		x.put(TestEnum.FOO, "a");
		x.put(TestEnum.BAR, null);
		x = t.roundTrip(x, TreeMap.class, TestEnum.class, String.class);
		assertEquals("a", x.get(TestEnum.FOO));
		assertNull(null, x.get(TestEnum.BAR));

		Map<TestEnum,String> x2 = m(TestEnum.FOO, "a", TestEnum.BAR, null, null, "b");
		x2 = t.roundTrip(x2, HashMap.class, TestEnum.class, String.class);
		assertEquals("a", x2.get(TestEnum.FOO));
		assertNull(x2.get(TestEnum.BAR));
		assertEquals("b", x2.get(null));
	}

	public enum TestEnum {
		FOO,BAR,BAZ
	}
}