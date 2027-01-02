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
package org.apache.juneau.marshall.transforms;

import static org.apache.juneau.bct.assertions.Verify.*;

import java.lang.reflect.*;

import org.apache.juneau.*;
import org.apache.juneau.commons.bean.*;

/**
 * Round-trip testing for beans created via builder patterns.
 *
 * <p>RDF expected values (rdfXml, rdfThrift, rdfProto) are intentionally omitted. RDF output from
 * Jena can be non-deterministic, and builder-created beans with constructor-based instantiation
 * produce output that is brittle to assert. RDF round-trip is covered by other combo tests and
 * dedicated RDF tests.
 */
@SuppressWarnings({
	"java:S2187" // Test methods are inherited from ComboRoundTripTest_Base (@ParameterizedTest + @MethodSource("testers")); this subclass only supplies the tester data.
})
class Builder_ComboRoundTripTest extends ComboRoundTripTest_Base {

	private static <T> ComboRoundTrip_Tester.Builder<T> tester(int index, String label, Type type, T bean) {
		return ComboRoundTrip_Tester.create(index, label, type, ()->bean);
	}

	private static final ComboRoundTrip_Tester<?>[] TESTERS = {
		tester(1, "A", A.class, new A(null).init())
			.json5("{a:1}")
			.json5T("{a:1}")
			.json5R("{\n\ta: 1\n}")
			.json("{\"a\":1}")
			.jsonT("{\"a\":1}")
			.jsonR("{\n\t\"a\": 1\n}")
			.xml("<object><a>1</a></object>")
			.xmlT("<object><a>1</a></object>")
			.xmlR("<object>\n\t<a>1</a>\n</object>\n")
			.xmlNs("<object><a>1</a></object>")
			.html("<table><tr><td>a</td><td>1</td></tr></table>")
			.htmlT("<table><tr><td>a</td><td>1</td></tr></table>")
			.htmlR("<table>\n\t<tr>\n\t\t<td>a</td>\n\t\t<td>1</td>\n\t</tr>\n</table>\n")
			.uon("(a=1)")
			.uonT("(a=1)")
			.uonR("(\n\ta=1\n)")
			.urlEnc("a=1")
			.urlEncT("a=1")
			.urlEncR("a=1")
			.msgPack("81A16101")
			.msgPackT("81A16101")
			.javaprops("a=1\n")
			.ion("{a:1}")
			.ionBinary("E00100EAE78183D487B28161D38A2101")
			.smile("3A290A01FA8061C2FB")
			.avro("4F626A0104166176726F2E736368656D61A0027B2274797065223A227265636F7264222C226E616D65223A224275696C6465725F436F6D626F526F756E6454726970546573745F41222C226E616D657370616365223A226F72672E6170616368652E6A756E6561752E6D61727368616C6C2E7472616E73666F726D73222C226669656C6473223A5B7B226E616D65223A2261222C2274797065223A22696E74227D5D7D166A756E6561752E726F6F740C73696E676C65000102030405060708090A0B0C0D0E0F100202020102030405060708090A0B0C0D0E0F10")
			.cbor("A1616101")
			.jsonl("{\"a\":1}\n")
			.json5l("{\"a\":1}\n")
			.protobuf("0801")
			.ini("a = 1\n")
			.prototext("a: 1\n")
			.yaml("a: 1")
			.yamlT("a: 1")
			.yamlR("a: 1")
			.toml("_value = {a = 1}\n")
			.markdown("| Property | Value |\n|---|---|\n| a | 1 |\n")
			.hjson("{\na: 1}")
			.bson("0C0000001061000100000000")
			.parquet("504152311500151415142C15021500150615060000020000000301010000001502192C4804726F6F74150200150225021801612522001602191C191C26081C150219250006192804726F6F740161150016021614163626080000161416022608163600280D417061636865204A756E656175005400000050415231")
			.csv("a,_type\n1,\n")
			.hocon("\na = 1")
			.verify(x -> verify(x).isType(A.class))
			.verify(x -> verify(x.createdByBuilder).isTrue())
			.build(),
		tester(2, "B", B.class, new B(null).init())
			.json5("{a:1}")
			.json5T("{a:1}")
			.json5R("{\n\ta: 1\n}")
			.json("{\"a\":1}")
			.jsonT("{\"a\":1}")
			.jsonR("{\n\t\"a\": 1\n}")
			.xml("<object><a>1</a></object>")
			.xmlT("<object><a>1</a></object>")
			.xmlR("<object>\n\t<a>1</a>\n</object>\n")
			.xmlNs("<object><a>1</a></object>")
			.html("<table><tr><td>a</td><td>1</td></tr></table>")
			.htmlT("<table><tr><td>a</td><td>1</td></tr></table>")
			.htmlR("<table>\n\t<tr>\n\t\t<td>a</td>\n\t\t<td>1</td>\n\t</tr>\n</table>\n")
			.uon("(a=1)")
			.uonT("(a=1)")
			.uonR("(\n\ta=1\n)")
			.urlEnc("a=1")
			.urlEncT("a=1")
			.urlEncR("a=1")
			.msgPack("81A16101")
			.msgPackT("81A16101")
			.javaprops("a=1\n")
			.ion("{a:1}")
			.ionBinary("E00100EAE78183D487B28161D38A2101")
			.smile("3A290A01FA8061C2FB")
			.avro("4F626A0104166176726F2E736368656D61A0027B2274797065223A227265636F7264222C226E616D65223A224275696C6465725F436F6D626F526F756E6454726970546573745F42222C226E616D657370616365223A226F72672E6170616368652E6A756E6561752E6D61727368616C6C2E7472616E73666F726D73222C226669656C6473223A5B7B226E616D65223A2261222C2274797065223A22696E74227D5D7D166A756E6561752E726F6F740C73696E676C65000102030405060708090A0B0C0D0E0F100202020102030405060708090A0B0C0D0E0F10")
			.cbor("A1616101")
			.jsonl("{\"a\":1}\n")
			.json5l("{\"a\":1}\n")
			.protobuf("0801")
			.ini("a = 1\n")
			.prototext("a: 1\n")
			.yaml("a: 1")
			.yamlT("a: 1")
			.yamlR("a: 1")
			.toml("_value = {a = 1}\n")
			.markdown("| Property | Value |\n|---|---|\n| a | 1 |\n")
			.hjson("{\na: 1}")
			.bson("0C0000001061000100000000")
			.parquet("504152311500151415142C15021500150615060000020000000301010000001502192C4804726F6F74150200150225021801612522001602191C191C26081C150219250006192804726F6F740161150016021614163626080000161416022608163600280D417061636865204A756E656175005400000050415231")
			.csv("a,_type\n1,\n")
			.hocon("\na = 1")
			.verify(x -> verify(x).isType(B.class))
			.verify(x -> verify(x.createdByBuilder).isTrue())
			.build(),
		tester(3, "C", C.class, new C(null).init())
			.json5("{a:1}")
			.json5T("{a:1}")
			.json5R("{\n\ta: 1\n}")
			.json("{\"a\":1}")
			.jsonT("{\"a\":1}")
			.jsonR("{\n\t\"a\": 1\n}")
			.xml("<object><a>1</a></object>")
			.xmlT("<object><a>1</a></object>")
			.xmlR("<object>\n\t<a>1</a>\n</object>\n")
			.xmlNs("<object><a>1</a></object>")
			.html("<table><tr><td>a</td><td>1</td></tr></table>")
			.htmlT("<table><tr><td>a</td><td>1</td></tr></table>")
			.htmlR("<table>\n\t<tr>\n\t\t<td>a</td>\n\t\t<td>1</td>\n\t</tr>\n</table>\n")
			.uon("(a=1)")
			.uonT("(a=1)")
			.uonR("(\n\ta=1\n)")
			.urlEnc("a=1")
			.urlEncT("a=1")
			.urlEncR("a=1")
			.msgPack("81A16101")
			.msgPackT("81A16101")
			.javaprops("a=1\n")
			.ion("{a:1}")
			.ionBinary("E00100EAE78183D487B28161D38A2101")
			.smile("3A290A01FA8061C2FB")
			.avro("4F626A0104166176726F2E736368656D61A0027B2274797065223A227265636F7264222C226E616D65223A224275696C6465725F436F6D626F526F756E6454726970546573745F43222C226E616D657370616365223A226F72672E6170616368652E6A756E6561752E6D61727368616C6C2E7472616E73666F726D73222C226669656C6473223A5B7B226E616D65223A2261222C2274797065223A22696E74227D5D7D166A756E6561752E726F6F740C73696E676C65000102030405060708090A0B0C0D0E0F100202020102030405060708090A0B0C0D0E0F10")
			.cbor("A1616101")
			.jsonl("{\"a\":1}\n")
			.json5l("{\"a\":1}\n")
			.protobuf("0801")
			.ini("a = 1\n")
			.prototext("a: 1\n")
			.yaml("a: 1")
			.yamlT("a: 1")
			.yamlR("a: 1")
			.toml("_value = {a = 1}\n")
			.markdown("| Property | Value |\n|---|---|\n| a | 1 |\n")
			.hjson("{\na: 1}")
			.bson("0C0000001061000100000000")
			.parquet("504152311500151415142C15021500150615060000020000000301010000001502192C4804726F6F74150200150225021801612522001602191C191C26081C150219250006192804726F6F740161150016021614163626080000161416022608163600280D417061636865204A756E656175005400000050415231")
			.csv("a,_type\n1,\n")
			.hocon("\na = 1")
			.verify(x -> verify(x).isType(C.class))
			.verify(x -> verify(x.createdByBuilder).isTrue())
			.build(),
		tester(4, "D", D.class, new D(null).init())
			.json5("{a:1}")
			.json5T("{a:1}")
			.json5R("{\n\ta: 1\n}")
			.json("{\"a\":1}")
			.jsonT("{\"a\":1}")
			.jsonR("{\n\t\"a\": 1\n}")
			.xml("<object><a>1</a></object>")
			.xmlT("<object><a>1</a></object>")
			.xmlR("<object>\n\t<a>1</a>\n</object>\n")
			.xmlNs("<object><a>1</a></object>")
			.html("<table><tr><td>a</td><td>1</td></tr></table>")
			.htmlT("<table><tr><td>a</td><td>1</td></tr></table>")
			.htmlR("<table>\n\t<tr>\n\t\t<td>a</td>\n\t\t<td>1</td>\n\t</tr>\n</table>\n")
			.uon("(a=1)")
			.uonT("(a=1)")
			.uonR("(\n\ta=1\n)")
			.urlEnc("a=1")
			.urlEncT("a=1")
			.urlEncR("a=1")
			.msgPack("81A16101")
			.msgPackT("81A16101")
			.javaprops("a=1\n")
			.ion("{a:1}")
			.ionBinary("E00100EAE78183D487B28161D38A2101")
			.smile("3A290A01FA8061C2FB")
			.avro("4F626A0104166176726F2E736368656D61A0027B2274797065223A227265636F7264222C226E616D65223A224275696C6465725F436F6D626F526F756E6454726970546573745F44222C226E616D657370616365223A226F72672E6170616368652E6A756E6561752E6D61727368616C6C2E7472616E73666F726D73222C226669656C6473223A5B7B226E616D65223A2261222C2274797065223A22696E74227D5D7D166A756E6561752E726F6F740C73696E676C65000102030405060708090A0B0C0D0E0F100202020102030405060708090A0B0C0D0E0F10")
			.cbor("A1616101")
			.jsonl("{\"a\":1}\n")
			.json5l("{\"a\":1}\n")
			.protobuf("0801")
			.ini("a = 1\n")
			.prototext("a: 1\n")
			.yaml("a: 1")
			.yamlT("a: 1")
			.yamlR("a: 1")
			.toml("_value = {a = 1}\n")
			.markdown("| Property | Value |\n|---|---|\n| a | 1 |\n")
			.hjson("{\na: 1}")
			.bson("0C0000001061000100000000")
			.parquet("504152311500151415142C15021500150615060000020000000301010000001502192C4804726F6F74150200150225021801612522001602191C191C26081C150219250006192804726F6F740161150016021614163626080000161416022608163600280D417061636865204A756E656175005400000050415231")
			.csv("a,_type\n1,\n")
			.hocon("\na = 1")
			.verify(x -> verify(x).isType(D.class))
			.verify(x -> verify(x.createdByBuilder).isTrue())
			.build(),
		tester(5, "E", E.class, new E(null).init())
			.json5("{a:1}")
			.json5T("{a:1}")
			.json5R("{\n\ta: 1\n}")
			.json("{\"a\":1}")
			.jsonT("{\"a\":1}")
			.jsonR("{\n\t\"a\": 1\n}")
			.xml("<object><a>1</a></object>")
			.xmlT("<object><a>1</a></object>")
			.xmlR("<object>\n\t<a>1</a>\n</object>\n")
			.xmlNs("<object><a>1</a></object>")
			.html("<table><tr><td>a</td><td>1</td></tr></table>")
			.htmlT("<table><tr><td>a</td><td>1</td></tr></table>")
			.htmlR("<table>\n\t<tr>\n\t\t<td>a</td>\n\t\t<td>1</td>\n\t</tr>\n</table>\n")
			.uon("(a=1)")
			.uonT("(a=1)")
			.uonR("(\n\ta=1\n)")
			.urlEnc("a=1")
			.urlEncT("a=1")
			.urlEncR("a=1")
			.msgPack("81A16101")
			.msgPackT("81A16101")
			.javaprops("a=1\n")
			.ion("{a:1}")
			.ionBinary("E00100EAE78183D487B28161D38A2101")
			.smile("3A290A01FA8061C2FB")
			.avro("4F626A0104166176726F2E736368656D61A0027B2274797065223A227265636F7264222C226E616D65223A224275696C6465725F436F6D626F526F756E6454726970546573745F45222C226E616D657370616365223A226F72672E6170616368652E6A756E6561752E6D61727368616C6C2E7472616E73666F726D73222C226669656C6473223A5B7B226E616D65223A2261222C2274797065223A22696E74227D5D7D166A756E6561752E726F6F740C73696E676C65000102030405060708090A0B0C0D0E0F100202020102030405060708090A0B0C0D0E0F10")
			.cbor("A1616101")
			.jsonl("{\"a\":1}\n")
			.json5l("{\"a\":1}\n")
			.protobuf("0801")
			.ini("a = 1\n")
			.prototext("a: 1\n")
			.yaml("a: 1")
			.yamlT("a: 1")
			.yamlR("a: 1")
			.toml("_value = {a = 1}\n")
			.markdown("| Property | Value |\n|---|---|\n| a | 1 |\n")
			.hjson("{\na: 1}")
			.bson("0C0000001061000100000000")
			.parquet("504152311500151415142C15021500150615060000020000000301010000001502192C4804726F6F74150200150225021801612522001602191C191C26081C150219250006192804726F6F740161150016021614163626080000161416022608163600280D417061636865204A756E656175005400000050415231")
			.csv("a,_type\n1,\n")
			.hocon("\na = 1")
			.verify(x -> verify(x).isType(E.class))
			.verify(x -> verify(x.createdByBuilder).isTrue())
			.build(),
		tester(6, "H", H.class, new H(null).init())
			.json5("{fooBar:1}")
			.json5T("{fooBar:1}")
			.json5R("{\n\tfooBar: 1\n}")
			.json("{\"fooBar\":1}")
			.jsonT("{\"fooBar\":1}")
			.jsonR("{\n\t\"fooBar\": 1\n}")
			.xml("<object><fooBar>1</fooBar></object>")
			.xmlT("<object><fooBar>1</fooBar></object>")
			.xmlR("<object>\n\t<fooBar>1</fooBar>\n</object>\n")
			.xmlNs("<object><fooBar>1</fooBar></object>")
			.html("<table><tr><td>fooBar</td><td>1</td></tr></table>")
			.htmlT("<table><tr><td>fooBar</td><td>1</td></tr></table>")
			.htmlR("<table>\n\t<tr>\n\t\t<td>fooBar</td>\n\t\t<td>1</td>\n\t</tr>\n</table>\n")
			.uon("(fooBar=1)")
			.uonT("(fooBar=1)")
			.uonR("(\n\tfooBar=1\n)")
			.urlEnc("fooBar=1")
			.urlEncT("fooBar=1")
			.urlEncR("fooBar=1")
			.msgPack("81A6666F6F42617201")
			.msgPackT("81A6666F6F42617201")
			.javaprops("fooBar=1\n")
			.ion("{fooBar:1}")
			.ionBinary("E00100EAEC8183D987B786666F6F426172D38A2101")
			.smile("3A290A01FA85666F6F426172C2FB")
			.avro("4F626A0104166176726F2E736368656D61AA027B2274797065223A227265636F7264222C226E616D65223A224275696C6465725F436F6D626F526F756E6454726970546573745F48222C226E616D657370616365223A226F72672E6170616368652E6A756E6561752E6D61727368616C6C2E7472616E73666F726D73222C226669656C6473223A5B7B226E616D65223A22666F6F426172222C2274797065223A22696E74227D5D7D166A756E6561752E726F6F740C73696E676C65000102030405060708090A0B0C0D0E0F100202020102030405060708090A0B0C0D0E0F10")
			.cbor("A166666F6F42617201")
			.jsonl("{\"fooBar\":1}\n")
			.json5l("{\"fooBar\":1}\n")
			.protobuf("0801")
			.ini("fooBar = 1\n")
			.prototext("fooBar: 1\n")
			.yaml("fooBar: 1")
			.yamlT("fooBar: 1")
			.yamlR("fooBar: 1")
			.toml("_value = {fooBar = 1}\n")
			.markdown("| Property | Value |\n|---|---|\n| fooBar | 1 |\n")
			.hjson("{\nfooBar: 1}")
			.bson("1100000010666F6F426172000100000000")
			.parquet("504152311500151415142C15021500150615060000020000000301010000001502192C4804726F6F74150200150225021806666F6F4261722522001602191C191C26081C150219250006192804726F6F7406666F6F426172150016021614163626080000161416022608163600280D417061636865204A756E656175005E00000050415231")
			.csv("fooBar,_type\n1,\n")
			.hocon("\nfooBar = 1")
			.verify(x -> verify(x).isType(H.class))
			.verify(x -> verify(x.createdByBuilder).isTrue())
			.build()
	};

	static ComboRoundTrip_Tester<?>[] testers() {
		return TESTERS;
	}

	//-----------------------------------------------------------------------------------------------------------------
	// Typical builder scenario
	//-----------------------------------------------------------------------------------------------------------------

	public static class A {
		public int a;
		boolean createdByBuilder;

		public A(ABuilder x) {
			if (x != null)
				a = x.a;
		}

		public A init() {
			a = 1;
			return this;
		}

		public static ABuilder create() {
			return new ABuilder();
		}
	}

	public static class ABuilder {
		public int a;

		public A build() {
			var x = new A(this);
			x.createdByBuilder = true;
			return x;
		}
	}

	//-----------------------------------------------------------------------------------------------------------------
	// Builder detected through POJO constructor.
	//-----------------------------------------------------------------------------------------------------------------
	public static class B {
		public int a;
		boolean createdByBuilder;

		public B(BBuilder x) {
			if (x != null) {
				a = x.a;
				createdByBuilder = true;
			}
		}

		public B init() {
			a = 1;
			return this;
		}
	}

	public static class BBuilder implements org.apache.juneau.marshall.swap.spi.PojoBuilder {
		public int a;
	}

	//-----------------------------------------------------------------------------------------------------------------
	// Same as B, but should Builder.build() method.
	//-----------------------------------------------------------------------------------------------------------------

	public static class C {
		public int a;
		boolean createdByBuilder;

		public C(CBuilder x) {
			if (x != null) {
				a = x.a;
			}
		}

		public C init() {
			a = 1;
			return this;
		}
	}

	public static class CBuilder implements org.apache.juneau.marshall.swap.spi.PojoBuilder {
		public int a;

		public C build() {
			var x = new C(this);
			x.createdByBuilder = true;
			return x;
		}
	}

	//-----------------------------------------------------------------------------------------------------------------
	// @Builder annotation on POJO class.
	//-----------------------------------------------------------------------------------------------------------------

	@org.apache.juneau.commons.Builder(DBuilder.class)
	public static class D {
		public int a;
		boolean createdByBuilder;

		public D(DBuilder x) {
			if (x != null) {
				a = x.a;
				createdByBuilder = true;
			}
		}

		public D init() {
			a = 1;
			return this;
		}
	}

	public static class DBuilder {
		public int a;
	}

	//-----------------------------------------------------------------------------------------------------------------
	// @Builder annotation on POJO class, but uses build() method on builder.
	//-----------------------------------------------------------------------------------------------------------------

	@org.apache.juneau.commons.Builder(EBuilder.class)
	public static class E {
		public int a;
		boolean createdByBuilder;

		public E(EBuilder x) {
			if (x != null) {
				a = x.a;
			}
		}

		public E init() {
			a = 1;
			return this;
		}
	}

	public static class EBuilder {
		public int a;

		public E build() {
			var x = new E(this);
			x.createdByBuilder = true;
			return x;
		}
	}

	//-----------------------------------------------------------------------------------------------------------------
	// Builder with typical method setters.
	//-----------------------------------------------------------------------------------------------------------------

	public static class H {
		public int fooBar;
		boolean createdByBuilder;

		public H(HBuilder x) {
			if (x != null)
				this.fooBar = x.fooBar;
		}

		public H init() {
			fooBar = 1;
			return this;
		}

		public static HBuilder create() {
			return new HBuilder();
		}
	}

	public static class HBuilder {
		private int fooBar;

		public H build() {
			var x = new H(this);
			x.createdByBuilder = true;
			return x;
		}

		@BeanProp
		public HBuilder fooBar(int fooBar) {
			this.fooBar = fooBar;
			return this;
		}
	}
}
