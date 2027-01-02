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

import java.lang.reflect.*;

import org.apache.juneau.marshall.*;
import org.apache.juneau.marshall.MarshallingTraverseContext.*;

/**
 * Exhaustive serialization tests for MarshallingTraverseContext properties.
 */
@SuppressWarnings({
	"java:S2187" // Test methods are inherited from ComboRoundTripTest_Base (@ParameterizedTest + @MethodSource("testers")); this subclass only supplies the tester data.
})
class BeanTraverseProperties_ComboRoundTripTest extends ComboRoundTripTest_Base {

	private static <T> ComboRoundTrip_Tester.Builder<T> tester(int index, String label, Type type, T bean) {
		return ComboRoundTrip_Tester.create(index, label, type, ()->bean);
	}

	private static final ComboRoundTrip_Tester<?>[] TESTERS = {
		tester(1, "BEANTRAVERSE_initialDepth", A.class, new A().init())
			.json5("{f:1}")
			.json5T("{f:1}")
			.json5R("\t\t{\n\t\t\tf: 1\n\t\t}")
			.json("{\"f\":1}")
			.jsonT("{\"f\":1}")
			.jsonR("\t\t{\n\t\t\t\"f\": 1\n\t\t}")
			.xml("<object><f>1</f></object>")
			.xmlT("<object><f>1</f></object>")
			.xmlR("\t\t<object>\n\t\t\t<f>1</f>\n\t\t</object>\n")
			.xmlNs("<object><f>1</f></object>")
			.html("<table><tr><td>f</td><td>1</td></tr></table>")
			.htmlT("<table><tr><td>f</td><td>1</td></tr></table>")
			.htmlR("\t\t\t\t<table>\n\t\t\t\t\t<tr>\n\t\t\t\t\t\t<td>f</td>\n\t\t\t\t\t\t<td>1</td>\n\t\t\t\t\t</tr>\n\t\t\t\t</table>\n")
			.uon("(f=1)")
			.uonT("(f=1)")
			.uonR("\t\t(\n\t\t\tf=1\n\t\t)")
			.urlEnc("f=1")
			.urlEncT("f=1")
			.urlEncR("\t\tf=1")
			.msgPack("81A16601")
			.msgPackT("81A16601")
			.apply(MarshallingTraverseContext.Builder.class, x -> x.initialDepth(2))
			.javaprops("f=1\n")
			.ion("{f:1}")
			.ionBinary("E00100EAE78183D487B28166D38A2101")
			.smile("3A290A01FA8066C2FB")
			.avro("4F626A0104166176726F2E736368656D6196027B2274797065223A227265636F7264222C226E616D65223A224265616E547261766572736550726F706572746965735F436F6D626F526F756E6454726970546573745F41222C226E616D657370616365223A226F72672E6170616368652E6A756E656175222C226669656C6473223A5B7B226E616D65223A2266222C2274797065223A22696E74227D5D7D166A756E6561752E726F6F740C73696E676C65000102030405060708090A0B0C0D0E0F100202020102030405060708090A0B0C0D0E0F10")
			.cbor("A1616601")
			.jsonl("{\"f\":1}\n")
			.json5l("{\"f\":1}\n")
			.protobuf("0801")
			.ini("f = 1\n")
			.prototext("f: 1\n")
			.yaml("f: 1")
			.yamlT("f: 1")
			.yamlR("f: 1")
			.toml("_value = {f = 1}\n")
			.markdown("| Property | Value |\n|---|---|\n| f | 1 |\n")
			.hjson("\t\t{\n\t\tf: 1}")
			.bson("0C0000001066000100000000")
			.parquet("504152311500151415142C15021500150615060000020000000301010000001502192C4804726F6F74150200150225021801662522001602191C191C26081C150219250006192804726F6F740166150016021614163626080000161416022608163600280D417061636865204A756E656175005400000050415231")
			.csv("f,_type\n1,\n")
			.hocon("\t\t\n\t\tf = 1")
			.build(),
		tester(2, "BEANTRAVERSE_detectRecursions", B.class, new B().initRecursion())
			.json5("x")
			.json5T("x")
			.json5R("x")
			.json("x")
			.jsonT("x")
			.jsonR("x")
			.xml("x")
			.xmlT("x")
			.xmlR("x")
			.xmlNs("x")
			.html("x")
			.htmlT("x")
			.htmlR("x")
			.uon("x")
			.uonT("x")
			.uonR("x")
			.urlEnc("x")
			.urlEncT("x")
			.urlEncR("x")
			.msgPack("x")
			.msgPackT("x")
			.apply(MarshallingTraverseContext.Builder.class, Builder::detectRecursions)
			.exceptionMsg("Recursion occurred")
			.javaprops("x")
			.ion("x")
			.ionBinary("x")
			.smile("x")
			.avro("x")
			.cbor("x")
			.jsonl("x")
			.json5l("x")
			.protobuf("x")
			.ini("x")
			.prototext("x")
			.yaml("x")
			.yamlT("x")
			.yamlR("x")
			.toml("x")
			.markdown("x")
			.hjson("x")
			.bson("x")
			.parquet("x")
			.csv("x")
			.hocon("x")
			.build(),
		tester(3, "BEANTRAVERSE_ignoreRecursions", B.class, new B().initRecursion())
			.json5("{}")
			.json5T("{}")
			.json5R("{\n}")
			.json("{}")
			.jsonT("{}")
			.jsonR("{\n}")
			.xml("<object/>")
			.xmlT("<object/>")
			.xmlR("<object/>\n")
			.xmlNs("<object/>")
			.html("<table></table>")
			.htmlT("<table></table>")
			.htmlR("<table>\n</table>\n")
			.uon("()")
			.uonT("()")
			.uonR("(\n)")
			.urlEnc("")
			.urlEncT("")
			.urlEncR("")
			.msgPack("80")
			.msgPackT("80")
			.apply(MarshallingTraverseContext.Builder.class, Builder::ignoreRecursions)
			.javaprops("")
			.ion("{}")
			.ionBinary("E00100EAD0")
			.smile("3A290A01FAFB")
			.avro("4F626A0104166176726F2E736368656D6198027B2274797065223A227265636F7264222C226E616D65223A224265616E547261766572736550726F706572746965735F436F6D626F526F756E6454726970546573745F42222C226E616D657370616365223A226F72672E6170616368652E6A756E656175222C226669656C6473223A5B7B226E616D65223A2266222C2274797065223A226E756C6C227D5D7D166A756E6561752E726F6F740C73696E676C65000102030405060708090A0B0C0D0E0F1002000102030405060708090A0B0C0D0E0F10")
			.cbor("A0")
			.jsonl("{\"f\":null}\n")
			.json5l("{\"f\":null}\n")
			.protobuf("0A00")
			.ini("")
			.prototext("f {}\n")
			.yaml("{}")
			.yamlT("{}")
			.yamlR("{}")
			.toml("_value = {}\n")
			.markdown("| Property | Value |\n|---|---|\n| f | `{}` |\n")
			.hjson("{\nf: {}}")
			.bson("0D000000036600050000000000")
			.parquet("504152311500150E150E2C15021500150615060000030000000300001502193C4804726F6F741502003502180166150200150C25021801662500001602191C191C26081C150C19250006193804726F6F740166016615001602160E163026080000160E16022608163000280D417061636865204A756E656175005E00000050415231")
			.skipParse("parquet") // round trip: the column layout follows the written depth, and a cut-off reference is stored as null, so the parsed value writes a shallower layout
			.csv("f,_type\n<NULL>,\n")
			.hocon("\nf = {\n\n}")
			.build(),
		tester(4, "BEANTRAVERSE_maxDepth", B.class, new B().initA())
			.json5("{}")
			.json5T("{}")
			.json5R("{\n}")
			.json("{}")
			.jsonT("{}")
			.jsonR("{\n}")
			.xml("<object/>")
			.xmlT("<object/>")
			.xmlR("<object/>\n")
			.xmlNs("<object/>")
			.html("<table></table>")
			.htmlT("<table></table>")
			.htmlR("<table>\n</table>\n")
			.uon("()")
			.uonT("()")
			.uonR("(\n)")
			.urlEnc("")
			.urlEncT("")
			.urlEncR("")
			.msgPack("80")
			.msgPackT("80")
			.apply(MarshallingTraverseContext.Builder.class, x -> x.maxDepth(1))
			.javaprops("")
			.ion("{}")
			.ionBinary("E00100EAD0")
			.smile("3A290A01FAFB")
			.avro("4F626A0104166176726F2E736368656D6198027B2274797065223A227265636F7264222C226E616D65223A224265616E547261766572736550726F706572746965735F436F6D626F526F756E6454726970546573745F42222C226E616D657370616365223A226F72672E6170616368652E6A756E656175222C226669656C6473223A5B7B226E616D65223A2266222C2274797065223A226E756C6C227D5D7D166A756E6561752E726F6F740C73696E676C65000102030405060708090A0B0C0D0E0F1002000102030405060708090A0B0C0D0E0F10")
			.cbor("A0")
			.jsonl("{\"f\":null}\n")
			.json5l("{\"f\":null}\n")
			.protobuf("0A020801")
			.ini("")
			.prototext("f {}\n")
			.yaml("{}")
			.yamlT("{}")
			.yamlR("{}")
			.toml("_value = {}\n")
			.markdown("| Property | Value |\n|---|---|\n| f | `{}` |\n")
			.hjson("{\nf: {}}")
			.bson("140000000366000C000000106600010000000000")
			.parquet("504152311500151615162C1502150015061506000003000000030100010000001502193C4804726F6F741502003502180166150200150225021801662522001602191C191C26081C150219250006193804726F6F7401660166150016021616163826080000161616022608163800280D417061636865204A756E656175005E00000050415231")
			.skipParse("parquet") // round trip: the column layout follows the written depth, and a cut-off reference is stored as null, so the parsed value writes a shallower layout
			.csv("f,_type\n<NULL>,\n")
			.hocon("\nf = {\n\n}")
			.build()
	};

	static ComboRoundTrip_Tester<?>[] testers() {
		return TESTERS;
	}

	public static class A {
		public int f;

		public A init() {
			f = 1;
			return this;
		}
	}

	public static class B {
		public Object f;

		public B initRecursion() {
			f = this;
			return this;
		}

		public B initA() {
			f = new A().init();
			return this;
		}
	}
}
