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
package org.apache.juneau;

import static org.apache.juneau.bct.assertions.Verify.*;

import java.lang.reflect.*;
import java.util.*;
import java.util.regex.*;

/**
 * Round-trip testing of representative values through every RDF serializer and parser variant.
 *
 * <p>
 * RDF output embeds generated blank-node identifiers, so each case normalizes them before comparing.
 * For nested values the blank-node identifiers also change the order of the emitted statements, so the
 * order-sensitive formats (N-Triples, N-Quads, JSON-LD, RDF/JSON, TriX, RDF Thrift and RDF Protobuf)
 * are skipped for those cases.
 */
@SuppressWarnings({
	"java:S2187" // Test methods are inherited from ComboRoundTripTest_Base (@ParameterizedTest + @MethodSource("testers")); this subclass only supplies the tester data.
})
class Rdf_ComboRoundTripTest extends ComboRoundTripTest_Base {

	private static final String HEX = "(?:3[0-9]|6[1-6])";
	private static final Pattern GENERATED_ID = Pattern.compile(
		HEX + "{8}2D(?:" + HEX + "{4}2D){3}" + HEX + "{12}"
		+ "|[0-9a-f]{8}(?:-|X2D)[0-9a-f]{4}(?:-|X2D)[0-9a-f]{4}(?:-|X2D)[0-9a-f]{4}(?:-|X2D)[0-9a-f]{12}");

	private static String normalizeIds(String s) {
		return GENERATED_ID.matcher(s).replaceAll("UUID");
	}

	private static final String[] RDF_FORMATS = {
		"rdfXml", "rdfXmlT", "rdfXmlR", "rdfXmlAbbrev", "rdfTurtle", "rdfN3", "rdfNtriple", "rdfNquads", "rdfTrig",
		"rdfJsonLd", "rdfJson", "rdfTriX", "rdfThrift", "rdfThriftT", "rdfProto", "rdfProtoT"
	};

	private static C newC() {
		var c = new C();
		c.items = new ArrayList<>(List.of(new A(), new A()));
		return c;
	}

	private static <T> ComboRoundTrip_Tester.Builder<T> tester(int index, String label, Type type, T bean) {
		return ComboRoundTrip_Tester.create(index, label, type, ()->bean).normalize(Rdf_ComboRoundTripTest::normalizeIds);
	}

	private static final ComboRoundTrip_Tester<?>[] TESTERS = {
		tester(1, "Flat bean", A.class, new A())
			.json("{\"active\":true,\"age\":1,\"name\":\"foo\"}")
			.rdfXml("<rdf:RDF\n    xmlns:rdf=\"http://www.w3.org/1999/02/22-rdf-syntax-ns#\"\n    xmlns:j=\"http://www.apache.org/juneau/\"\n    xmlns:jp=\"http://www.apache.org/juneaubp/\">\n  <rdf:Description>\n    <jp:active>true</jp:active>\n    <jp:age>1</jp:age>\n    <jp:name>foo</jp:name>\n  </rdf:Description>\n</rdf:RDF>\n")
			.rdfXmlT("<rdf:RDF\n    xmlns:rdf=\"http://www.w3.org/1999/02/22-rdf-syntax-ns#\"\n    xmlns:j=\"http://www.apache.org/juneau/\"\n    xmlns:jp=\"http://www.apache.org/juneaubp/\">\n  <rdf:Description>\n    <jp:active>true</jp:active>\n    <jp:age>1</jp:age>\n    <jp:name>foo</jp:name>\n  </rdf:Description>\n</rdf:RDF>\n")
			.rdfXmlR("<rdf:RDF\n    xmlns:rdf=\"http://www.w3.org/1999/02/22-rdf-syntax-ns#\"\n    xmlns:j=\"http://www.apache.org/juneau/\"\n    xmlns:jp=\"http://www.apache.org/juneaubp/\">\n  <rdf:Description>\n    <jp:active>true</jp:active>\n    <jp:age>1</jp:age>\n    <jp:name>foo</jp:name>\n  </rdf:Description>\n</rdf:RDF>\n")
			.rdfXmlAbbrev("<rdf:RDF\n    xmlns:rdf=\"http://www.w3.org/1999/02/22-rdf-syntax-ns#\"\n    xmlns:j=\"http://www.apache.org/juneau/\"\n    xmlns:jp=\"http://www.apache.org/juneaubp/\">\n  <rdf:Description>\n    <jp:active>true</jp:active>\n    <jp:age>1</jp:age>\n    <jp:name>foo</jp:name>\n  </rdf:Description>\n</rdf:RDF>\n")
			.rdfTurtle("PREFIX j:  <http://www.apache.org/juneau/>\nPREFIX jp: <http://www.apache.org/juneaubp/>\n\n[ jp:active  \"true\";\n  jp:age     \"1\";\n  jp:name    \"foo\"\n] .\n")
			.rdfN3("PREFIX j:  <http://www.apache.org/juneau/>\nPREFIX jp: <http://www.apache.org/juneaubp/>\n\n[ jp:active  \"true\";\n  jp:age     \"1\";\n  jp:name    \"foo\"\n] .\n")
			.rdfNtriple("_:BUUID <http://www.apache.org/juneaubp/active> \"true\" .\n_:BUUID <http://www.apache.org/juneaubp/age> \"1\" .\n_:BUUID <http://www.apache.org/juneaubp/name> \"foo\" .\n")
			.rdfNquads("_:BUUID <http://www.apache.org/juneaubp/active> \"true\" .\n_:BUUID <http://www.apache.org/juneaubp/age> \"1\" .\n_:BUUID <http://www.apache.org/juneaubp/name> \"foo\" .\n")
			.rdfTrig("PREFIX j:  <http://www.apache.org/juneau/>\nPREFIX jp: <http://www.apache.org/juneaubp/>\n\n[ jp:active  \"true\";\n  jp:age     \"1\";\n  jp:name    \"foo\"\n] .\n")
			.rdfJsonLd("{\n    \"@id\": \"_:UUID\",\n    \"jp:active\": \"true\",\n    \"jp:age\": \"1\",\n    \"jp:name\": \"foo\",\n    \"@context\": {\n        \"jp\": \"http://www.apache.org/juneaubp/\",\n        \"j\": \"http://www.apache.org/juneau/\"\n    }\n}\n")
			.rdfJson("{ \n  \"_:UUID\" : { \n    \"http://www.apache.org/juneaubp/name\" : [ { \n      \"type\" : \"literal\" ,\n      \"value\" : \"foo\"\n    }\n     ] ,\n    \"http://www.apache.org/juneaubp/age\" : [ { \n      \"type\" : \"literal\" ,\n      \"value\" : \"1\"\n    }\n     ] ,\n    \"http://www.apache.org/juneaubp/active\" : [ { \n      \"type\" : \"literal\" ,\n      \"value\" : \"true\"\n    }\n     ]\n  }\n}\n")
			.rdfTriX("<trix xmlns=\"http://www.w3.org/2004/03/trix/trix-1/\">\n  <graph>\n    <triple>\n      <id>UUID</id>\n      <uri>http://www.apache.org/juneaubp/active</uri>\n      <plainLiteral>true</plainLiteral>\n    </triple>\n    <triple>\n      <id>UUID</id>\n      <uri>http://www.apache.org/juneaubp/age</uri>\n      <plainLiteral>1</plainLiteral>\n    </triple>\n    <triple>\n      <id>UUID</id>\n      <uri>http://www.apache.org/juneaubp/name</uri>\n      <plainLiteral>foo</plainLiteral>\n    </triple>\n  </graph>\n</trix>\n")
			.rdfThrift("1C18026A70181F687474703A2F2F7777772E6170616368652E6F72672F6A756E65617562702F00001C18016A181D687474703A2F2F7777772E6170616368652E6F72672F6A756E6561752F00002C1C2C1824UUID00001C4C18026A70180661637469766500001C3C180474727565000000002C1C2C1824UUID00001C4C18026A70180361676500001C3C180131000000002C1C2C1824UUID00001C4C18026A7018046E616D6500001C3C1803666F6F00000000")
			.rdfThriftT("1C18026A70181F687474703A2F2F7777772E6170616368652E6F72672F6A756E65617562702F00001C18016A181D687474703A2F2F7777772E6170616368652E6F72672F6A756E6561752F00002C1C2C1824UUID00001C4C18026A70180661637469766500001C3C180474727565000000002C1C2C1824UUID00001C4C18026A70180361676500001C3C180131000000002C1C2C1824UUID00001C4C18026A7018046E616D6500001C3C1803666F6F00000000")
			.rdfProto("270A250A026A70121F687474703A2F2F7777772E6170616368652E6F72672F6A756E65617562702F240A220A016A121D687474703A2F2F7777772E6170616368652E6F72672F6A756E6561752F6312610A2812260A24UUID12290A270A25687474703A2F2F7777772E6170616368652E6F72672F6A756E65617562702F6163746976651A0A1A080A047472756548015D125B0A2812260A24UUID12260A240A22687474703A2F2F7777772E6170616368652E6F72672F6A756E65617562702F6167651A071A050A0131480160125E0A2812260A24UUID12270A250A23687474703A2F2F7777772E6170616368652E6F72672F6A756E65617562702F6E616D651A091A070A03666F6F4801")
			.rdfProtoT("270A250A026A70121F687474703A2F2F7777772E6170616368652E6F72672F6A756E65617562702F240A220A016A121D687474703A2F2F7777772E6170616368652E6F72672F6A756E6561752F6312610A2812260A24UUID12290A270A25687474703A2F2F7777772E6170616368652E6F72672F6A756E65617562702F6163746976651A0A1A080A047472756548015D125B0A2812260A24UUID12260A240A22687474703A2F2F7777772E6170616368652E6F72672F6A756E65617562702F6167651A071A050A0131480160125E0A2812260A24UUID12270A250A23687474703A2F2F7777772E6170616368652E6F72672F6A756E65617562702F6E616D651A091A070A03666F6F4801")
			.verify(x -> verify(x).isType(A.class))
			.build(),
		// Blank-node ordering varies between runs for nested values, so the order-sensitive formats are skipped.
		tester(2, "Nested bean", B.class, new B())
			.json("{\"child\":{\"active\":true,\"age\":1,\"name\":\"foo\"},\"label\":\"b\"}")
			.rdfXml("<rdf:RDF\n    xmlns:rdf=\"http://www.w3.org/1999/02/22-rdf-syntax-ns#\"\n    xmlns:j=\"http://www.apache.org/juneau/\"\n    xmlns:jp=\"http://www.apache.org/juneaubp/\">\n  <rdf:Description>\n    <jp:child rdf:parseType=\"Resource\">\n      <jp:active>true</jp:active>\n      <jp:age>1</jp:age>\n      <jp:name>foo</jp:name>\n    </jp:child>\n    <jp:label>b</jp:label>\n  </rdf:Description>\n</rdf:RDF>\n")
			.rdfXmlT("<rdf:RDF\n    xmlns:rdf=\"http://www.w3.org/1999/02/22-rdf-syntax-ns#\"\n    xmlns:j=\"http://www.apache.org/juneau/\"\n    xmlns:jp=\"http://www.apache.org/juneaubp/\">\n  <rdf:Description>\n    <jp:child rdf:parseType=\"Resource\">\n      <jp:active>true</jp:active>\n      <jp:age>1</jp:age>\n      <jp:name>foo</jp:name>\n    </jp:child>\n    <jp:label>b</jp:label>\n  </rdf:Description>\n</rdf:RDF>\n")
			.rdfXmlR("<rdf:RDF\n    xmlns:rdf=\"http://www.w3.org/1999/02/22-rdf-syntax-ns#\"\n    xmlns:j=\"http://www.apache.org/juneau/\"\n    xmlns:jp=\"http://www.apache.org/juneaubp/\">\n  <rdf:Description>\n    <jp:child rdf:parseType=\"Resource\">\n      <jp:active>true</jp:active>\n      <jp:age>1</jp:age>\n      <jp:name>foo</jp:name>\n    </jp:child>\n    <jp:label>b</jp:label>\n  </rdf:Description>\n</rdf:RDF>\n")
			.rdfXmlAbbrev("<rdf:RDF\n    xmlns:rdf=\"http://www.w3.org/1999/02/22-rdf-syntax-ns#\"\n    xmlns:j=\"http://www.apache.org/juneau/\"\n    xmlns:jp=\"http://www.apache.org/juneaubp/\">\n  <rdf:Description>\n    <jp:child rdf:parseType=\"Resource\">\n      <jp:active>true</jp:active>\n      <jp:age>1</jp:age>\n      <jp:name>foo</jp:name>\n    </jp:child>\n    <jp:label>b</jp:label>\n  </rdf:Description>\n</rdf:RDF>\n")
			.rdfTurtle("PREFIX j:  <http://www.apache.org/juneau/>\nPREFIX jp: <http://www.apache.org/juneaubp/>\n\n[ jp:child  [ jp:active  \"true\";\n              jp:age     \"1\";\n              jp:name    \"foo\"\n            ];\n  jp:label  \"b\"\n] .\n")
			.rdfN3("PREFIX j:  <http://www.apache.org/juneau/>\nPREFIX jp: <http://www.apache.org/juneaubp/>\n\n[ jp:child  [ jp:active  \"true\";\n              jp:age     \"1\";\n              jp:name    \"foo\"\n            ];\n  jp:label  \"b\"\n] .\n")
			.rdfNtriple("SKIP")
			.rdfNquads("SKIP")
			.rdfTrig("PREFIX j:  <http://www.apache.org/juneau/>\nPREFIX jp: <http://www.apache.org/juneaubp/>\n\n[ jp:child  [ jp:active  \"true\";\n              jp:age     \"1\";\n              jp:name    \"foo\"\n            ];\n  jp:label  \"b\"\n] .\n")
			.rdfJsonLd("SKIP")
			.rdfJson("SKIP")
			.rdfTriX("SKIP")
			.rdfThrift("SKIP")
			.rdfThriftT("SKIP")
			.rdfProto("SKIP")
			.rdfProtoT("SKIP")
			.verify(x -> verify(x).isType(B.class))
			.build(),
		// Blank-node ordering varies between runs for nested values, so the order-sensitive formats are skipped.
		tester(3, "Bean with list of beans", C.class, newC())
			.json("{\"id\":\"c\",\"items\":[{\"active\":true,\"age\":1,\"name\":\"foo\"},{\"active\":true,\"age\":1,\"name\":\"foo\"}]}")
			.rdfXml("<rdf:RDF\n    xmlns:rdf=\"http://www.w3.org/1999/02/22-rdf-syntax-ns#\"\n    xmlns:j=\"http://www.apache.org/juneau/\"\n    xmlns:jp=\"http://www.apache.org/juneaubp/\">\n  <rdf:Description>\n    <jp:id>c</jp:id>\n    <jp:items>\n      <rdf:Seq>\n        <rdf:li rdf:parseType=\"Resource\">\n          <jp:active>true</jp:active>\n          <jp:age>1</jp:age>\n          <jp:name>foo</jp:name>\n        </rdf:li>\n        <rdf:li rdf:parseType=\"Resource\">\n          <jp:active>true</jp:active>\n          <jp:age>1</jp:age>\n          <jp:name>foo</jp:name>\n        </rdf:li>\n      </rdf:Seq>\n    </jp:items>\n  </rdf:Description>\n</rdf:RDF>\n")
			.rdfXmlT("<rdf:RDF\n    xmlns:rdf=\"http://www.w3.org/1999/02/22-rdf-syntax-ns#\"\n    xmlns:j=\"http://www.apache.org/juneau/\"\n    xmlns:jp=\"http://www.apache.org/juneaubp/\">\n  <rdf:Description>\n    <jp:id>c</jp:id>\n    <jp:items>\n      <rdf:Seq>\n        <rdf:li rdf:parseType=\"Resource\">\n          <jp:active>true</jp:active>\n          <jp:age>1</jp:age>\n          <jp:name>foo</jp:name>\n        </rdf:li>\n        <rdf:li rdf:parseType=\"Resource\">\n          <jp:active>true</jp:active>\n          <jp:age>1</jp:age>\n          <jp:name>foo</jp:name>\n        </rdf:li>\n      </rdf:Seq>\n    </jp:items>\n  </rdf:Description>\n</rdf:RDF>\n")
			.rdfXmlR("<rdf:RDF\n    xmlns:rdf=\"http://www.w3.org/1999/02/22-rdf-syntax-ns#\"\n    xmlns:j=\"http://www.apache.org/juneau/\"\n    xmlns:jp=\"http://www.apache.org/juneaubp/\">\n  <rdf:Description>\n    <jp:id>c</jp:id>\n    <jp:items>\n      <rdf:Seq>\n        <rdf:li rdf:parseType=\"Resource\">\n          <jp:active>true</jp:active>\n          <jp:age>1</jp:age>\n          <jp:name>foo</jp:name>\n        </rdf:li>\n        <rdf:li rdf:parseType=\"Resource\">\n          <jp:active>true</jp:active>\n          <jp:age>1</jp:age>\n          <jp:name>foo</jp:name>\n        </rdf:li>\n      </rdf:Seq>\n    </jp:items>\n  </rdf:Description>\n</rdf:RDF>\n")
			.rdfXmlAbbrev("<rdf:RDF\n    xmlns:rdf=\"http://www.w3.org/1999/02/22-rdf-syntax-ns#\"\n    xmlns:j=\"http://www.apache.org/juneau/\"\n    xmlns:jp=\"http://www.apache.org/juneaubp/\">\n  <rdf:Description>\n    <jp:id>c</jp:id>\n    <jp:items>\n      <rdf:Seq>\n        <rdf:li rdf:parseType=\"Resource\">\n          <jp:active>true</jp:active>\n          <jp:age>1</jp:age>\n          <jp:name>foo</jp:name>\n        </rdf:li>\n        <rdf:li rdf:parseType=\"Resource\">\n          <jp:active>true</jp:active>\n          <jp:age>1</jp:age>\n          <jp:name>foo</jp:name>\n        </rdf:li>\n      </rdf:Seq>\n    </jp:items>\n  </rdf:Description>\n</rdf:RDF>\n")
			.rdfTurtle("PREFIX j:  <http://www.apache.org/juneau/>\nPREFIX jp: <http://www.apache.org/juneaubp/>\n\n[ jp:id     \"c\";\n  jp:items  [ a       <http://www.w3.org/1999/02/22-rdf-syntax-ns#Seq>;\n              <http://www.w3.org/1999/02/22-rdf-syntax-ns#_1>\n                      [ jp:active  \"true\";\n                        jp:age     \"1\";\n                        jp:name    \"foo\"\n                      ];\n              <http://www.w3.org/1999/02/22-rdf-syntax-ns#_2>\n                      [ jp:active  \"true\";\n                        jp:age     \"1\";\n                        jp:name    \"foo\"\n                      ]\n            ]\n] .\n")
			.rdfN3("PREFIX j:  <http://www.apache.org/juneau/>\nPREFIX jp: <http://www.apache.org/juneaubp/>\n\n[ jp:id     \"c\";\n  jp:items  [ a       <http://www.w3.org/1999/02/22-rdf-syntax-ns#Seq>;\n              <http://www.w3.org/1999/02/22-rdf-syntax-ns#_1>\n                      [ jp:active  \"true\";\n                        jp:age     \"1\";\n                        jp:name    \"foo\"\n                      ];\n              <http://www.w3.org/1999/02/22-rdf-syntax-ns#_2>\n                      [ jp:active  \"true\";\n                        jp:age     \"1\";\n                        jp:name    \"foo\"\n                      ]\n            ]\n] .\n")
			.rdfNtriple("SKIP")
			.rdfNquads("SKIP")
			.rdfTrig("PREFIX j:  <http://www.apache.org/juneau/>\nPREFIX jp: <http://www.apache.org/juneaubp/>\n\n[ jp:id     \"c\";\n  jp:items  [ a       <http://www.w3.org/1999/02/22-rdf-syntax-ns#Seq>;\n              <http://www.w3.org/1999/02/22-rdf-syntax-ns#_1>\n                      [ jp:active  \"true\";\n                        jp:age     \"1\";\n                        jp:name    \"foo\"\n                      ];\n              <http://www.w3.org/1999/02/22-rdf-syntax-ns#_2>\n                      [ jp:active  \"true\";\n                        jp:age     \"1\";\n                        jp:name    \"foo\"\n                      ]\n            ]\n] .\n")
			.rdfJsonLd("SKIP")
			.rdfJson("SKIP")
			.rdfTriX("SKIP")
			.rdfThrift("SKIP")
			.rdfThriftT("SKIP")
			.rdfProto("SKIP")
			.rdfProtoT("SKIP")
			.verify(x -> verify(x).isType(C.class))
			.build(),
		// Blank-node ordering varies between runs for nested values, so the order-sensitive formats are skipped.
		tester(4, "Bean with enum, numbers and array", D.class, new D())
			.json("{\"d\":1.5,\"kind\":\"TWO\",\"n\":5,\"tags\":[\"x\",\"y\"]}")
			.rdfXml("<rdf:RDF\n    xmlns:rdf=\"http://www.w3.org/1999/02/22-rdf-syntax-ns#\"\n    xmlns:j=\"http://www.apache.org/juneau/\"\n    xmlns:jp=\"http://www.apache.org/juneaubp/\">\n  <rdf:Description>\n    <jp:d>1.5</jp:d>\n    <jp:kind>TWO</jp:kind>\n    <jp:n>5</jp:n>\n    <jp:tags>\n      <rdf:Seq>\n        <rdf:li>x</rdf:li>\n        <rdf:li>y</rdf:li>\n      </rdf:Seq>\n    </jp:tags>\n  </rdf:Description>\n</rdf:RDF>\n")
			.rdfXmlT("<rdf:RDF\n    xmlns:rdf=\"http://www.w3.org/1999/02/22-rdf-syntax-ns#\"\n    xmlns:j=\"http://www.apache.org/juneau/\"\n    xmlns:jp=\"http://www.apache.org/juneaubp/\">\n  <rdf:Description>\n    <jp:d>1.5</jp:d>\n    <jp:kind>TWO</jp:kind>\n    <jp:n>5</jp:n>\n    <jp:tags>\n      <rdf:Seq>\n        <rdf:li>x</rdf:li>\n        <rdf:li>y</rdf:li>\n      </rdf:Seq>\n    </jp:tags>\n  </rdf:Description>\n</rdf:RDF>\n")
			.rdfXmlR("<rdf:RDF\n    xmlns:rdf=\"http://www.w3.org/1999/02/22-rdf-syntax-ns#\"\n    xmlns:j=\"http://www.apache.org/juneau/\"\n    xmlns:jp=\"http://www.apache.org/juneaubp/\">\n  <rdf:Description>\n    <jp:d>1.5</jp:d>\n    <jp:kind>TWO</jp:kind>\n    <jp:n>5</jp:n>\n    <jp:tags>\n      <rdf:Seq>\n        <rdf:li>x</rdf:li>\n        <rdf:li>y</rdf:li>\n      </rdf:Seq>\n    </jp:tags>\n  </rdf:Description>\n</rdf:RDF>\n")
			.rdfXmlAbbrev("<rdf:RDF\n    xmlns:rdf=\"http://www.w3.org/1999/02/22-rdf-syntax-ns#\"\n    xmlns:j=\"http://www.apache.org/juneau/\"\n    xmlns:jp=\"http://www.apache.org/juneaubp/\">\n  <rdf:Description>\n    <jp:d>1.5</jp:d>\n    <jp:kind>TWO</jp:kind>\n    <jp:n>5</jp:n>\n    <jp:tags>\n      <rdf:Seq>\n        <rdf:li>x</rdf:li>\n        <rdf:li>y</rdf:li>\n      </rdf:Seq>\n    </jp:tags>\n  </rdf:Description>\n</rdf:RDF>\n")
			.rdfTurtle("PREFIX j:  <http://www.apache.org/juneau/>\nPREFIX jp: <http://www.apache.org/juneaubp/>\n\n[ jp:d     \"1.5\";\n  jp:kind  \"TWO\";\n  jp:n     \"5\";\n  jp:tags  [ a       <http://www.w3.org/1999/02/22-rdf-syntax-ns#Seq>;\n             <http://www.w3.org/1999/02/22-rdf-syntax-ns#_1>\n                     \"x\";\n             <http://www.w3.org/1999/02/22-rdf-syntax-ns#_2>\n                     \"y\"\n           ]\n] .\n")
			.rdfN3("PREFIX j:  <http://www.apache.org/juneau/>\nPREFIX jp: <http://www.apache.org/juneaubp/>\n\n[ jp:d     \"1.5\";\n  jp:kind  \"TWO\";\n  jp:n     \"5\";\n  jp:tags  [ a       <http://www.w3.org/1999/02/22-rdf-syntax-ns#Seq>;\n             <http://www.w3.org/1999/02/22-rdf-syntax-ns#_1>\n                     \"x\";\n             <http://www.w3.org/1999/02/22-rdf-syntax-ns#_2>\n                     \"y\"\n           ]\n] .\n")
			.rdfNtriple("SKIP")
			.rdfNquads("SKIP")
			.rdfTrig("PREFIX j:  <http://www.apache.org/juneau/>\nPREFIX jp: <http://www.apache.org/juneaubp/>\n\n[ jp:d     \"1.5\";\n  jp:kind  \"TWO\";\n  jp:n     \"5\";\n  jp:tags  [ a       <http://www.w3.org/1999/02/22-rdf-syntax-ns#Seq>;\n             <http://www.w3.org/1999/02/22-rdf-syntax-ns#_1>\n                     \"x\";\n             <http://www.w3.org/1999/02/22-rdf-syntax-ns#_2>\n                     \"y\"\n           ]\n] .\n")
			.rdfJsonLd("SKIP")
			.rdfJson("SKIP")
			.rdfTriX("SKIP")
			.rdfThrift("SKIP")
			.rdfThriftT("SKIP")
			.rdfProto("SKIP")
			.rdfProtoT("SKIP")
			.verify(x -> verify(x).isType(D.class))
			.build(),
		tester(5, "List of strings", getType(List.class, String.class), List.of("a", "b"))
			.json("[\"a\",\"b\"]")
			.rdfXml("<rdf:RDF\n    xmlns:rdf=\"http://www.w3.org/1999/02/22-rdf-syntax-ns#\"\n    xmlns:j=\"http://www.apache.org/juneau/\"\n    xmlns:jp=\"http://www.apache.org/juneaubp/\">\n  <rdf:Seq>\n    <rdf:li>a</rdf:li>\n    <rdf:li>b</rdf:li>\n  </rdf:Seq>\n</rdf:RDF>\n")
			.rdfXmlT("<rdf:RDF\n    xmlns:rdf=\"http://www.w3.org/1999/02/22-rdf-syntax-ns#\"\n    xmlns:j=\"http://www.apache.org/juneau/\"\n    xmlns:jp=\"http://www.apache.org/juneaubp/\">\n  <rdf:Seq>\n    <rdf:li>a</rdf:li>\n    <rdf:li>b</rdf:li>\n  </rdf:Seq>\n</rdf:RDF>\n")
			.rdfXmlR("<rdf:RDF\n    xmlns:rdf=\"http://www.w3.org/1999/02/22-rdf-syntax-ns#\"\n    xmlns:j=\"http://www.apache.org/juneau/\"\n    xmlns:jp=\"http://www.apache.org/juneaubp/\">\n  <rdf:Seq>\n    <rdf:li>a</rdf:li>\n    <rdf:li>b</rdf:li>\n  </rdf:Seq>\n</rdf:RDF>\n")
			.rdfXmlAbbrev("<rdf:RDF\n    xmlns:rdf=\"http://www.w3.org/1999/02/22-rdf-syntax-ns#\"\n    xmlns:j=\"http://www.apache.org/juneau/\"\n    xmlns:jp=\"http://www.apache.org/juneaubp/\">\n  <rdf:Seq>\n    <rdf:li>a</rdf:li>\n    <rdf:li>b</rdf:li>\n  </rdf:Seq>\n</rdf:RDF>\n")
			.rdfTurtle("PREFIX j:  <http://www.apache.org/juneau/>\nPREFIX jp: <http://www.apache.org/juneaubp/>\n\n[ a       <http://www.w3.org/1999/02/22-rdf-syntax-ns#Seq>;\n  <http://www.w3.org/1999/02/22-rdf-syntax-ns#_1>\n          \"a\";\n  <http://www.w3.org/1999/02/22-rdf-syntax-ns#_2>\n          \"b\"\n] .\n")
			.rdfN3("PREFIX j:  <http://www.apache.org/juneau/>\nPREFIX jp: <http://www.apache.org/juneaubp/>\n\n[ a       <http://www.w3.org/1999/02/22-rdf-syntax-ns#Seq>;\n  <http://www.w3.org/1999/02/22-rdf-syntax-ns#_1>\n          \"a\";\n  <http://www.w3.org/1999/02/22-rdf-syntax-ns#_2>\n          \"b\"\n] .\n")
			.rdfNtriple("_:BUUID <http://www.w3.org/1999/02/22-rdf-syntax-ns#_2> \"b\" .\n_:BUUID <http://www.w3.org/1999/02/22-rdf-syntax-ns#_1> \"a\" .\n_:BUUID <http://www.w3.org/1999/02/22-rdf-syntax-ns#type> <http://www.w3.org/1999/02/22-rdf-syntax-ns#Seq> .\n")
			.rdfNquads("_:BUUID <http://www.w3.org/1999/02/22-rdf-syntax-ns#_2> \"b\" .\n_:BUUID <http://www.w3.org/1999/02/22-rdf-syntax-ns#_1> \"a\" .\n_:BUUID <http://www.w3.org/1999/02/22-rdf-syntax-ns#type> <http://www.w3.org/1999/02/22-rdf-syntax-ns#Seq> .\n")
			.rdfTrig("PREFIX j:  <http://www.apache.org/juneau/>\nPREFIX jp: <http://www.apache.org/juneaubp/>\n\n[ a       <http://www.w3.org/1999/02/22-rdf-syntax-ns#Seq>;\n  <http://www.w3.org/1999/02/22-rdf-syntax-ns#_1>\n          \"a\";\n  <http://www.w3.org/1999/02/22-rdf-syntax-ns#_2>\n          \"b\"\n] .\n")
			.rdfJsonLd("{\n    \"@id\": \"_:UUID\",\n    \"http://www.w3.org/1999/02/22-rdf-syntax-ns#_2\": \"b\",\n    \"http://www.w3.org/1999/02/22-rdf-syntax-ns#_1\": \"a\",\n    \"@type\": \"http://www.w3.org/1999/02/22-rdf-syntax-ns#Seq\",\n    \"@context\": {\n        \"jp\": \"http://www.apache.org/juneaubp/\",\n        \"j\": \"http://www.apache.org/juneau/\"\n    }\n}\n")
			.rdfJson("{ \n  \"_:UUID\" : { \n    \"http://www.w3.org/1999/02/22-rdf-syntax-ns#type\" : [ { \n      \"type\" : \"uri\" ,\n      \"value\" : \"http://www.w3.org/1999/02/22-rdf-syntax-ns#Seq\"\n    }\n     ] ,\n    \"http://www.w3.org/1999/02/22-rdf-syntax-ns#_1\" : [ { \n      \"type\" : \"literal\" ,\n      \"value\" : \"a\"\n    }\n     ] ,\n    \"http://www.w3.org/1999/02/22-rdf-syntax-ns#_2\" : [ { \n      \"type\" : \"literal\" ,\n      \"value\" : \"b\"\n    }\n     ]\n  }\n}\n")
			.rdfTriX("<trix xmlns=\"http://www.w3.org/2004/03/trix/trix-1/\">\n  <graph>\n    <triple>\n      <id>UUID</id>\n      <uri>http://www.w3.org/1999/02/22-rdf-syntax-ns#_2</uri>\n      <plainLiteral>b</plainLiteral>\n    </triple>\n    <triple>\n      <id>UUID</id>\n      <uri>http://www.w3.org/1999/02/22-rdf-syntax-ns#_1</uri>\n      <plainLiteral>a</plainLiteral>\n    </triple>\n    <triple>\n      <id>UUID</id>\n      <uri>http://www.w3.org/1999/02/22-rdf-syntax-ns#type</uri>\n      <uri>http://www.w3.org/1999/02/22-rdf-syntax-ns#Seq</uri>\n    </triple>\n  </graph>\n</trix>\n")
			.rdfThrift("1C18026A70181F687474703A2F2F7777772E6170616368652E6F72672F6A756E65617562702F00001C18016A181D687474703A2F2F7777772E6170616368652E6F72672F6A756E6561752F00002C1C2C1824UUID00001C1C182D687474703A2F2F7777772E77332E6F72672F313939392F30322F32322D7264662D73796E7461782D6E73235F3200001C3C180162000000002C1C2C1824UUID00001C1C182D687474703A2F2F7777772E77332E6F72672F313939392F30322F32322D7264662D73796E7461782D6E73235F3100001C3C180161000000002C1C2C1824UUID00001C1C182F687474703A2F2F7777772E77332E6F72672F313939392F30322F32322D7264662D73796E7461782D6E73237479706500001C1C182E687474703A2F2F7777772E77332E6F72672F313939392F30322F32322D7264662D73796E7461782D6E732353657100000000")
			.rdfThriftT("1C18026A70181F687474703A2F2F7777772E6170616368652E6F72672F6A756E65617562702F00001C18016A181D687474703A2F2F7777772E6170616368652E6F72672F6A756E6561752F00002C1C2C1824UUID00001C1C182D687474703A2F2F7777772E77332E6F72672F313939392F30322F32322D7264662D73796E7461782D6E73235F3200001C3C180162000000002C1C2C1824UUID00001C1C182D687474703A2F2F7777772E77332E6F72672F313939392F30322F32322D7264662D73796E7461782D6E73235F3100001C3C180161000000002C1C2C1824UUID00001C1C182F687474703A2F2F7777772E77332E6F72672F313939392F30322F32322D7264662D73796E7461782D6E73237479706500001C1C182E687474703A2F2F7777772E77332E6F72672F313939392F30322F32322D7264662D73796E7461782D6E732353657100000000")
			.rdfProto("270A250A026A70121F687474703A2F2F7777772E6170616368652E6F72672F6A756E65617562702F240A220A016A121D687474703A2F2F7777772E6170616368652E6F72672F6A756E6561752F6812660A2812260A24UUID12310A2F0A2D687474703A2F2F7777772E77332E6F72672F313939392F30322F32322D7264662D73796E7461782D6E73235F321A071A050A016248016812660A2812260A24UUID12310A2F0A2D687474703A2F2F7777772E77332E6F72672F313939392F30322F32322D7264662D73796E7461782D6E73235F311A071A050A0161480196011293010A2812260A24UUID12330A310A2F687474703A2F2F7777772E77332E6F72672F313939392F30322F32322D7264662D73796E7461782D6E7323747970651A320A300A2E687474703A2F2F7777772E77332E6F72672F313939392F30322F32322D7264662D73796E7461782D6E7323536571")
			.rdfProtoT("270A250A026A70121F687474703A2F2F7777772E6170616368652E6F72672F6A756E65617562702F240A220A016A121D687474703A2F2F7777772E6170616368652E6F72672F6A756E6561752F6812660A2812260A24UUID12310A2F0A2D687474703A2F2F7777772E77332E6F72672F313939392F30322F32322D7264662D73796E7461782D6E73235F321A071A050A016248016812660A2812260A24UUID12310A2F0A2D687474703A2F2F7777772E77332E6F72672F313939392F30322F32322D7264662D73796E7461782D6E73235F311A071A050A0161480196011293010A2812260A24UUID12330A310A2F687474703A2F2F7777772E77332E6F72672F313939392F30322F32322D7264662D73796E7461782D6E7323747970651A320A300A2E687474703A2F2F7777772E77332E6F72672F313939392F30322F32322D7264662D73796E7461782D6E7323536571")
			.build(),
		// Statements are unordered in RDF, so a parsed map does not keep the entry order of the original.
		// The output is still asserted, but the parse-based tests are skipped.
		tester(6, "Map of integers", getType(Map.class, String.class, Integer.class), new TreeMap<>(Map.of("a", 1, "b", 2)))
			.skipParse(RDF_FORMATS)
			.json("{\"a\":1,\"b\":2}")
			.rdfXml("<rdf:RDF\n    xmlns:rdf=\"http://www.w3.org/1999/02/22-rdf-syntax-ns#\"\n    xmlns:j=\"http://www.apache.org/juneau/\"\n    xmlns:jp=\"http://www.apache.org/juneaubp/\">\n  <rdf:Description>\n    <jp:a>1</jp:a>\n    <jp:b>2</jp:b>\n  </rdf:Description>\n</rdf:RDF>\n")
			.rdfXmlT("<rdf:RDF\n    xmlns:rdf=\"http://www.w3.org/1999/02/22-rdf-syntax-ns#\"\n    xmlns:j=\"http://www.apache.org/juneau/\"\n    xmlns:jp=\"http://www.apache.org/juneaubp/\">\n  <rdf:Description>\n    <jp:a>1</jp:a>\n    <jp:b>2</jp:b>\n  </rdf:Description>\n</rdf:RDF>\n")
			.rdfXmlR("<rdf:RDF\n    xmlns:rdf=\"http://www.w3.org/1999/02/22-rdf-syntax-ns#\"\n    xmlns:j=\"http://www.apache.org/juneau/\"\n    xmlns:jp=\"http://www.apache.org/juneaubp/\">\n  <rdf:Description>\n    <jp:a>1</jp:a>\n    <jp:b>2</jp:b>\n  </rdf:Description>\n</rdf:RDF>\n")
			.rdfXmlAbbrev("<rdf:RDF\n    xmlns:rdf=\"http://www.w3.org/1999/02/22-rdf-syntax-ns#\"\n    xmlns:j=\"http://www.apache.org/juneau/\"\n    xmlns:jp=\"http://www.apache.org/juneaubp/\">\n  <rdf:Description>\n    <jp:a>1</jp:a>\n    <jp:b>2</jp:b>\n  </rdf:Description>\n</rdf:RDF>\n")
			.rdfTurtle("PREFIX j:  <http://www.apache.org/juneau/>\nPREFIX jp: <http://www.apache.org/juneaubp/>\n\n[ jp:a    \"1\";\n  jp:b    \"2\"\n] .\n")
			.rdfN3("PREFIX j:  <http://www.apache.org/juneau/>\nPREFIX jp: <http://www.apache.org/juneaubp/>\n\n[ jp:a    \"1\";\n  jp:b    \"2\"\n] .\n")
			.rdfNtriple("_:BUUID <http://www.apache.org/juneaubp/a> \"1\" .\n_:BUUID <http://www.apache.org/juneaubp/b> \"2\" .\n")
			.rdfNquads("_:BUUID <http://www.apache.org/juneaubp/a> \"1\" .\n_:BUUID <http://www.apache.org/juneaubp/b> \"2\" .\n")
			.rdfTrig("PREFIX j:  <http://www.apache.org/juneau/>\nPREFIX jp: <http://www.apache.org/juneaubp/>\n\n[ jp:a    \"1\";\n  jp:b    \"2\"\n] .\n")
			.rdfJsonLd("{\n    \"@id\": \"_:UUID\",\n    \"jp:a\": \"1\",\n    \"jp:b\": \"2\",\n    \"@context\": {\n        \"jp\": \"http://www.apache.org/juneaubp/\",\n        \"j\": \"http://www.apache.org/juneau/\"\n    }\n}\n")
			.rdfJson("{ \n  \"_:UUID\" : { \n    \"http://www.apache.org/juneaubp/a\" : [ { \n      \"type\" : \"literal\" ,\n      \"value\" : \"1\"\n    }\n     ] ,\n    \"http://www.apache.org/juneaubp/b\" : [ { \n      \"type\" : \"literal\" ,\n      \"value\" : \"2\"\n    }\n     ]\n  }\n}\n")
			.rdfTriX("<trix xmlns=\"http://www.w3.org/2004/03/trix/trix-1/\">\n  <graph>\n    <triple>\n      <id>UUID</id>\n      <uri>http://www.apache.org/juneaubp/a</uri>\n      <plainLiteral>1</plainLiteral>\n    </triple>\n    <triple>\n      <id>UUID</id>\n      <uri>http://www.apache.org/juneaubp/b</uri>\n      <plainLiteral>2</plainLiteral>\n    </triple>\n  </graph>\n</trix>\n")
			.rdfThrift("1C18026A70181F687474703A2F2F7777772E6170616368652E6F72672F6A756E65617562702F00001C18016A181D687474703A2F2F7777772E6170616368652E6F72672F6A756E6561752F00002C1C2C1824UUID00001C4C18026A7018016100001C3C180131000000002C1C2C1824UUID00001C4C18026A7018016200001C3C18013200000000")
			.rdfThriftT("1C18026A70181F687474703A2F2F7777772E6170616368652E6F72672F6A756E65617562702F00001C18016A181D687474703A2F2F7777772E6170616368652E6F72672F6A756E6561752F00002C1C2C1824UUID00001C4C18026A7018016100001C3C180131000000002C1C2C1824UUID00001C4C18026A7018016200001C3C18013200000000")
			.rdfProto("270A250A026A70121F687474703A2F2F7777772E6170616368652E6F72672F6A756E65617562702F240A220A016A121D687474703A2F2F7777772E6170616368652E6F72672F6A756E6561752F5B12590A2812260A24UUID12240A220A20687474703A2F2F7777772E6170616368652E6F72672F6A756E65617562702F611A071A050A013148015B12590A2812260A24UUID12240A220A20687474703A2F2F7777772E6170616368652E6F72672F6A756E65617562702F621A071A050A01324801")
			.rdfProtoT("270A250A026A70121F687474703A2F2F7777772E6170616368652E6F72672F6A756E65617562702F240A220A016A121D687474703A2F2F7777772E6170616368652E6F72672F6A756E6561752F5B12590A2812260A24UUID12240A220A20687474703A2F2F7777772E6170616368652E6F72672F6A756E65617562702F611A071A050A013148015B12590A2812260A24UUID12240A220A20687474703A2F2F7777772E6170616368652E6F72672F6A756E65617562702F621A071A050A01324801")
			.build()
	};

	static ComboRoundTrip_Tester<?>[] testers() {
		return TESTERS;
	}

	//-----------------------------------------------------------------------------------------------------------------
	// Test beans
	//-----------------------------------------------------------------------------------------------------------------

	public static class A {
		public String name = "foo";
		public int age = 1;
		public boolean active = true;
	}

	public static class B {
		public String label = "b";
		public A child = new A();
	}

	public static class C {
		public String id = "c";
		public List<A> items;
	}

	public enum E { ONE, TWO }

	public static class D {
		public E kind = E.TWO;
		public long n = 5L;
		public double d = 1.5;
		public String[] tags = {"x", "y"};
	}
}
