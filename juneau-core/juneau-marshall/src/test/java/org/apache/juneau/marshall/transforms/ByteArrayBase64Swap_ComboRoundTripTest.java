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
import static org.apache.juneau.commons.utils.CollectionUtils.*;
import static org.apache.juneau.commons.utils.Shorts.*;
import static org.apache.juneau.bct.assertions.Verify.*;

import java.lang.reflect.*;
import java.util.*;

import org.apache.juneau.*;
import org.apache.juneau.marshall.*;

/**
 * Round-trip testing for byte[] serialized as Base64 strings via {@link BinaryFormat#BASE64}.
 *
 * <p>RDF expected values (rdfXml, rdfThrift, rdfProto) are intentionally omitted. RDF output from
 * Jena can be non-deterministic, and byte arrays produce RDF that is brittle to assert. RDF
 * round-trip is covered by other combo tests and dedicated RDF tests.
 */
@SuppressWarnings({
	"java:S2187" // Test methods are inherited from ComboRoundTripTest_Base (@ParameterizedTest + @MethodSource("testers")); this subclass only supplies the tester data.
})
class ByteArrayBase64Swap_ComboRoundTripTest extends ComboRoundTripTest_Base {

	private static <T> ComboRoundTrip_Tester.Builder<T> tester(int index, String label, Type type, T bean) {
		return ComboRoundTrip_Tester.create(index, label, type, ()->bean)
			.serializerApply(s -> s.binaryFormat(BinaryFormat.BASE64).keepNullProperties())
			.parserApply(p -> p.binaryFormat(BinaryFormat.BASE64));
	}

	private static final ComboRoundTrip_Tester<?>[] TESTERS = {
		tester(1, "ByteArray1d", byte[].class, bytes(1,2,3))
			.json5("'AQID'")
			.json5T("'AQID'")
			.json5R("'AQID'")
			.json("\"AQID\"")
			.jsonT("\"AQID\"")
			.jsonR("\"AQID\"")
			.xml("<string>AQID</string>")
			.xmlT("<string>AQID</string>")
			.xmlR("<string>AQID</string>\n")
			.xmlNs("<string>AQID</string>")
			.html("<string>AQID</string>")
			.htmlT("<string>AQID</string>")
			.htmlR("<string>AQID</string>")
			.uon("AQID")
			.uonT("AQID")
			.uonR("AQID")
			.urlEnc("_value=AQID")
			.urlEncT("_value=AQID")
			.urlEncR("_value=AQID")
			.msgPack("A441514944")
			.msgPackT("A441514944")
			.javaprops("=AQID\n")
			.ion("\"AQID\"")
			.ionBinary("E00100EA8441514944")
			.smile("3A290A014341514944")
			.avro("4F626A0104166176726F2E736368656D611022737472696E6722166A756E6561752E726F6F740C73696E676C65000102030405060708090A0B0C0D0E0F10020A08415149440102030405060708090A0B0C0D0E0F10")
			.cbor("6441514944")
			.jsonl("1\n2\n3\n")
			.json5l("1\n2\n3\n")
			.protobuf("SKIP") // not supported: Protobuf binary needs a bean at the root
			.ini("SKIP") // not supported: INI needs a bean or map at the root
			.prototext("_value: \"AQID\"\n")
			.yaml("AQID")
			.yamlT("AQID")
			.yamlR("AQID")
			.toml("_value = \"AQID\"\n")
			.markdown("AQID")
			.hjson("AQID")
			.bson("150000000276616C75650005000000415149440000")
			.parquet("504152311500152415242C150615001506150600000200000003070100000002000000030000001502192C4804726F6F7415020015022502180576616C7565251E001606191C191C26081C150219250006192804726F6F740576616C7565150016061624164626080000162416062608164600280D417061636865204A756E656175005C00000050415231")
			.csv("value\nAQID\n")
			.skipParse("csv") // round trip: CSV cannot hold nested values
			.hocon("AQID")
			.verify(x -> verify(x).isType(byte[].class))
			.build(),
		tester(2, "ByteArray2d", byte[][].class, new byte[][]{{1,2,3},{4,5,6},null})
			.json5("['AQID','BAUG',null]")
			.json5T("['AQID','BAUG',null]")
			.json5R("[\n\t'AQID',\n\t'BAUG',\n\tnull\n]")
			.json("[\"AQID\",\"BAUG\",null]")
			.jsonT("[\"AQID\",\"BAUG\",null]")
			.jsonR("[\n\t\"AQID\",\n\t\"BAUG\",\n\tnull\n]")
			.xml("<array><string>AQID</string><string>BAUG</string><null/></array>")
			.xmlT("<array><string>AQID</string><string>BAUG</string><null/></array>")
			.xmlR("<array>\n\t<string>AQID</string>\n\t<string>BAUG</string>\n\t<null/>\n</array>\n")
			.xmlNs("<array><string>AQID</string><string>BAUG</string><null/></array>")
			.html("<ul><li>AQID</li><li>BAUG</li><li><null/></li></ul>")
			.htmlT("<ul><li>AQID</li><li>BAUG</li><li><null/></li></ul>")
			.htmlR("<ul>\n\t<li>AQID</li>\n\t<li>BAUG</li>\n\t<li><null/></li>\n</ul>\n")
			.uon("@(AQID,BAUG,null)")
			.uonT("@(AQID,BAUG,null)")
			.uonR("@(\n\tAQID,\n\tBAUG,\n\tnull\n)")
			.urlEnc("0=AQID&1=BAUG&2=null")
			.urlEncT("0=AQID&1=BAUG&2=null")
			.urlEncR("0=AQID\n&1=BAUG\n&2=null")
			.msgPack("93A441514944A442415547C0")
			.msgPackT("93A441514944A442415547C0")
			.javaprops("[0]=AQID\n[1]=BAUG\n[2]\n")
			.ion("[\"AQID\",\"BAUG\",null]")
			.ionBinary("E00100EABB844151494484424155470F")
			.smile("3A290A01F84341514944434241554721F9")
			.avro("4F626A0104166176726F2E736368656D61225B226E756C6C222C22737472696E67225D166A756E6561752E726F6F74086C697374000102030405060708090A0B0C0D0E0F10061A020841514944020842415547000102030405060708090A0B0C0D0E0F10")
			.cbor("8364415149446442415547F6")
			.jsonl("\"AQID\"\n\"BAUG\"\nnull\n")
			.json5l("\"AQID\"\n\"BAUG\"\nnull\n")
			.protobuf("SKIP") // not supported: Protobuf binary needs a bean at the root
			.ini("SKIP") // not supported: INI needs a bean or map at the root
			.prototext("SKIP") // not supported: Prototext cannot hold null elements in repeated fields
			.yaml("- AQID\n- BAUG\n- null")
			.yamlT("- AQID\n- BAUG\n- null")
			.yamlR("- AQID\n- BAUG\n- null")
			.toml("_value = [\"AQID\", \"BAUG\", \"<NULL>\"]\n")
			.markdown("- AQID\n- BAUG\n- *null*\n")
			.skipParse("markdown") // round trip: parse does not restore an equal value
			.hjson("[\n\t\tAQID\nBAUG\nnull]")
			.bson("2C0000000476616C756500200000000230000500000041514944000231000500000042415547000A32000000")
			.parquet("504152311500152C152C2C15061500150615060000020000000303040000004151494404000000424155471502192C4804726F6F74150200150C2502180576616C75652500001606191C191C26081C150C19250006192804726F6F740576616C756515001606162C164E26080000162C16062608164E00280D417061636865204A756E656175005C00000050415231")
			.skipParse("parquet") // round trip: parser cannot convert the serialized value back to the target type
			.csv("value\nAQID\nBAUG\n<NULL>\n")
			.hocon("[\n\t\tAQID\nBAUG\nnull]")
			.verify(x -> verify(x).isType(byte[][].class))
			.build(),
		tester(3, "ListOfByteArrays", getType(List.class,byte[].class), l(bytes(1,2,3),bytes(4,5,6),null))
			.json5("['AQID','BAUG',null]")
			.json5T("['AQID','BAUG',null]")
			.json5R("[\n\t'AQID',\n\t'BAUG',\n\tnull\n]")
			.json("[\"AQID\",\"BAUG\",null]")
			.jsonT("[\"AQID\",\"BAUG\",null]")
			.jsonR("[\n\t\"AQID\",\n\t\"BAUG\",\n\tnull\n]")
			.xml("<array><string>AQID</string><string>BAUG</string><null/></array>")
			.xmlT("<array><string>AQID</string><string>BAUG</string><null/></array>")
			.xmlR("<array>\n\t<string>AQID</string>\n\t<string>BAUG</string>\n\t<null/>\n</array>\n")
			.xmlNs("<array><string>AQID</string><string>BAUG</string><null/></array>")
			.html("<ul><li>AQID</li><li>BAUG</li><li><null/></li></ul>")
			.htmlT("<ul><li>AQID</li><li>BAUG</li><li><null/></li></ul>")
			.htmlR("<ul>\n\t<li>AQID</li>\n\t<li>BAUG</li>\n\t<li><null/></li>\n</ul>\n")
			.uon("@(AQID,BAUG,null)")
			.uonT("@(AQID,BAUG,null)")
			.uonR("@(\n\tAQID,\n\tBAUG,\n\tnull\n)")
			.urlEnc("0=AQID&1=BAUG&2=null")
			.urlEncT("0=AQID&1=BAUG&2=null")
			.urlEncR("0=AQID\n&1=BAUG\n&2=null")
			.msgPack("93A441514944A442415547C0")
			.msgPackT("93A441514944A442415547C0")
			.javaprops("[0]=AQID\n[1]=BAUG\n[2]\n")
			.ion("[\"AQID\",\"BAUG\",null]")
			.ionBinary("E00100EABB844151494484424155470F")
			.smile("3A290A01F84341514944434241554721F9")
			.avro("4F626A0104166176726F2E736368656D61225B226E756C6C222C22737472696E67225D166A756E6561752E726F6F74086C697374000102030405060708090A0B0C0D0E0F10061A020841514944020842415547000102030405060708090A0B0C0D0E0F10")
			.cbor("8364415149446442415547F6")
			.jsonl("\"AQID\"\n\"BAUG\"\nnull\n")
			.json5l("\"AQID\"\n\"BAUG\"\nnull\n")
			.protobuf("SKIP") // not supported: Protobuf binary needs a bean at the root
			.ini("SKIP") // not supported: INI needs a bean or map at the root
			.prototext("SKIP") // not supported: Prototext cannot hold null elements in repeated fields
			.yaml("- AQID\n- BAUG\n- null")
			.yamlT("- AQID\n- BAUG\n- null")
			.yamlR("- AQID\n- BAUG\n- null")
			.toml("_value = [\"AQID\", \"BAUG\", \"<NULL>\"]\n")
			.markdown("- AQID\n- BAUG\n- *null*\n")
			.skipParse("markdown") // round trip: parse does not restore an equal value
			.hjson("[\n\t\tAQID\nBAUG\nnull]")
			.bson("2C0000000476616C756500200000000230000500000041514944000231000500000042415547000A32000000")
			.parquet("504152311500152C152C2C15061500150615060000020000000303040000004151494404000000424155471502192C4804726F6F74150200150C2502180576616C75652500001606191C191C26081C150C19250006192804726F6F740576616C756515001606162C164E26080000162C16062608164E00280D417061636865204A756E656175005C00000050415231")
			.skipParse("parquet") // round trip: parser cannot convert the serialized value back to the target type
			.csv("value\nAQID\nBAUG\n<NULL>\n")
			.hocon("[\n\t\tAQID\nBAUG\nnull]")
			.verify(x -> verify(x).isType(List.class))
			.verify(x -> verify(x.get(0)).isType(byte[].class))
			.build(),
		tester(4, "MapOfByteArrays", getType(Map.class,String.class,byte[].class), mapBuilder(String.class,byte[].class).add("foo",bytes(1,2,3)).add("bar",null).add(null,bytes(4,5,6)).add("null",bytes(7,8,9)).build())
			.json5("{foo:'AQID',bar:null,null:'BAUG','null':'BwgJ'}")
			.json5T("{foo:'AQID',bar:null,null:'BAUG','null':'BwgJ'}")
			.json5R("{\n\tfoo: 'AQID',\n\tbar: null,\n\tnull: 'BAUG',\n\t'null': 'BwgJ'\n}")
			.json("{\"foo\":\"AQID\",\"bar\":null,null:\"BAUG\",\"null\":\"BwgJ\"}")
			.jsonT("{\"foo\":\"AQID\",\"bar\":null,null:\"BAUG\",\"null\":\"BwgJ\"}")
			.jsonR("{\n\t\"foo\": \"AQID\",\n\t\"bar\": null,\n\tnull: \"BAUG\",\n\t\"null\": \"BwgJ\"\n}")
			.xml("<object><foo>AQID</foo><bar _type='null'/><_x0000_>BAUG</_x0000_><null>BwgJ</null></object>")
			.xmlT("<object><foo>AQID</foo><bar t='null'/><_x0000_>BAUG</_x0000_><null>BwgJ</null></object>")
			.xmlR("<object>\n\t<foo>AQID</foo>\n\t<bar _type='null'/>\n\t<_x0000_>BAUG</_x0000_>\n\t<null>BwgJ</null>\n</object>\n")
			.xmlNs("<object><foo>AQID</foo><bar _type='null'/><_x0000_>BAUG</_x0000_><null>BwgJ</null></object>")
			.html("<table><tr><td>foo</td><td>AQID</td></tr><tr><td>bar</td><td><null/></td></tr><tr><td><null/></td><td>BAUG</td></tr><tr><td>null</td><td>BwgJ</td></tr></table>")
			.htmlT("<table><tr><td>foo</td><td>AQID</td></tr><tr><td>bar</td><td><null/></td></tr><tr><td><null/></td><td>BAUG</td></tr><tr><td>null</td><td>BwgJ</td></tr></table>")
			.htmlR("<table>\n\t<tr>\n\t\t<td>foo</td>\n\t\t<td>AQID</td>\n\t</tr>\n\t<tr>\n\t\t<td>bar</td>\n\t\t<td><null/></td>\n\t</tr>\n\t<tr>\n\t\t<td><null/></td>\n\t\t<td>BAUG</td>\n\t</tr>\n\t<tr>\n\t\t<td>null</td>\n\t\t<td>BwgJ</td>\n\t</tr>\n</table>\n")
			.uon("(foo=AQID,bar=null,null=BAUG,'null'=BwgJ)")
			.uonT("(foo=AQID,bar=null,null=BAUG,'null'=BwgJ)")
			.uonR("(\n\tfoo=AQID,\n\tbar=null,\n\tnull=BAUG,\n\t'null'=BwgJ\n)")
			.urlEnc("foo=AQID&bar=null&null=BAUG&'null'=BwgJ")
			.urlEncT("foo=AQID&bar=null&null=BAUG&'null'=BwgJ")
			.urlEncR("foo=AQID\n&bar=null\n&null=BAUG\n&'null'=BwgJ")
			.msgPack("84A3666F6FA441514944A3626172C0C0A442415547A46E756C6CA44277674A")
			.msgPackT("84A3666F6FA441514944A3626172C0C0A442415547A46E756C6CA44277674A")
			.javaprops("SKIP") // not supported: Java properties does not support null map keys
			.ion("{foo:\"AQID\",bar:null,\"<NULL>\":\"BAUG\",\"null\":\"BwgJ\"}")
			.ionBinary("E00100EAEE9B8183DE9787BE9483666F6F83626172863C4E554C4C3E846E756C6CDE948A84415149448B0F8C84424155478D844277674A")
			.smile("3A290A01FA82666F6F43415149448262617221853C4E554C4C3E4342415547836E756C6C434277674AFB")
			.avro("4F626A0104166176726F2E736368656D61527B2274797065223A226D6170222C2276616C756573223A5B226E756C6C222C22737472696E67225D7D166A756E6561752E726F6F740C73696E676C65000102030405060708090A0B0C0D0E0F1002520806666F6F02084151494406626172000C3C4E554C4C3E020842415547086E756C6C02084277674A000102030405060708090A0B0C0D0E0F10")
			.cbor("A463666F6F644151494463626172F6F66442415547646E756C6C644277674A")
			.jsonl("{\"foo\":\"AQID\",\"bar\":null,null:\"BAUG\",\"null\":\"BwgJ\"}\n")
			.json5l("{\"foo\":\"AQID\",\"bar\":null,null:\"BAUG\",\"null\":\"BwgJ\"}\n")
			.protobuf("SKIP") // not supported: Protobuf binary needs a bean at the root
			.ini("SKIP") // not supported: serializer does not support this input
			.prototext("foo: [1, 2, 3]\nnull: [7, 8, 9]\n")
			.yaml("foo: AQID\nbar: null\nnull: BAUG\n\"null\": BwgJ")
			.yamlT("foo: AQID\nbar: null\nnull: BAUG\n\"null\": BwgJ")
			.yamlR("foo: AQID\nbar: null\nnull: BAUG\n\"null\": BwgJ")
			.toml("_value = {foo = \"AQID\", bar = \"<NULL>\", null = \"BAUG\", null = \"BwgJ\"}\n")
			.skipParse("toml") // round trip: parse does not restore an equal value
			.markdown("| Key | Value |\n|---|---|\n| foo | AQID |\n| bar | *null* |\n| *null* | BAUG |\n| null | BwgJ |\n")
			.skipParse("markdown") // round trip: parse does not restore an equal value
			.hjson("{\nfoo: AQID\nbar: null\nnull: BAUG\n\"null\": BwgJ}")
			.bson("3800000002666F6F000500000041514944000A62617200023C4E554C4C3E00050000004241554700026E756C6C00050000004277674A0000")
			.parquet("504152311500151C151C2C1502150015061506000002000000030104000000424155471500150C150C2C150215001506150600000200000003001500151C151C2C1502150015061506000002000000030104000000415149441500151C151C2C15021500150615060000020000000301040000004277674A1502195C4804726F6F74150800150C250218063C4E554C4C3E250000150C25021803626172250000150C25021803666F6F250000150C250218046E756C6C2500001602191C194C26081C150C19250006192804726F6F74063C4E554C4C3E15001602161C163E2608000026461C150C19250006192804726F6F740362617215001602160C162E2646000026741C150C19250006192804726F6F7403666F6F15001602161C163E2674000026B2011C150C19250006192804726F6F74046E756C6C15001602161C163E26B201000016601602260816E80100280D417061636865204A756E65617500E700000050415231")
			.skipParse("parquet") // round trip: parse does not restore an equal value
			.csv("foo,bar,<NULL>,null\nAQID,<NULL>,BAUG,BwgJ\n")
			.hocon("\nfoo = AQID\nbar = null\n\"\" = BAUG\n\"null\" = BwgJ")
			.verify(x -> verify(x).isType(Map.class))
			.verify(x -> verify(x.keySet().iterator().next()).isType(String.class))
			.verify(x -> verify(x.values().iterator().next()).isType(byte[].class))
			.build(),
		tester(5, "BeanWithByteArrayField", BeanWithByteArrayField.class, new BeanWithByteArrayField().init())
			.json5("{f:'AQID'}")
			.json5T("{f:'AQID'}")
			.json5R("{\n\tf: 'AQID'\n}")
			.json("{\"f\":\"AQID\"}")
			.jsonT("{\"f\":\"AQID\"}")
			.jsonR("{\n\t\"f\": \"AQID\"\n}")
			.xml("<object><f>AQID</f></object>")
			.xmlT("<object><f>AQID</f></object>")
			.xmlR("<object>\n\t<f>AQID</f>\n</object>\n")
			.xmlNs("<object><f>AQID</f></object>")
			.html("<table><tr><td>f</td><td>AQID</td></tr></table>")
			.htmlT("<table><tr><td>f</td><td>AQID</td></tr></table>")
			.htmlR("<table>\n\t<tr>\n\t\t<td>f</td>\n\t\t<td>AQID</td>\n\t</tr>\n</table>\n")
			.uon("(f=AQID)")
			.uonT("(f=AQID)")
			.uonR("(\n\tf=AQID\n)")
			.urlEnc("f=AQID")
			.urlEncT("f=AQID")
			.urlEncR("f=AQID")
			.msgPack("81A166A441514944")
			.msgPackT("81A166A441514944")
			.javaprops("f=AQID\n")
			.ion("{f:\"AQID\"}")
			.ionBinary("E00100EAE78183D487B28166D68A8441514944")
			.smile("3A290A01FA80664341514944FB")
			.avro("4F626A0104166176726F2E736368656D61FA027B2274797065223A227265636F7264222C226E616D65223A22427974654172726179426173653634537761705F436F6D626F526F756E6454726970546573745F4265616E576974684279746541727261794669656C64222C226E616D657370616365223A226F72672E6170616368652E6A756E6561752E6D61727368616C6C2E7472616E73666F726D73222C226669656C6473223A5B7B226E616D65223A2266222C2274797065223A5B226E756C6C222C22737472696E67225D7D5D7D166A756E6561752E726F6F740C73696E676C65000102030405060708090A0B0C0D0E0F10020C0208415149440102030405060708090A0B0C0D0E0F10")
			.cbor("A161666441514944")
			.jsonl("{\"f\":\"AQID\"}\n")
			.json5l("{\"f\":\"AQID\"}\n")
			.protobuf("0A03010203")
			.skipParse("protobuf") // round trip: parse does not restore an equal value
			.ini("f = AQID\n")
			.prototext("f: \"AQID\"\n")
			.yaml("f: AQID")
			.yamlT("f: AQID")
			.yamlR("f: AQID")
			.toml("_value = {f = \"AQID\"}\n")
			.markdown("| Property | Value |\n|---|---|\n| f | AQID |\n")
			.hjson("{\nf: AQID}")
			.bson("1100000002660005000000415149440000")
			.parquet("504152311500151C151C2C1502150015061506000002000000030104000000415149441502192C4804726F6F74150200150C25021801662500001602191C191C26081C150C19250006192804726F6F74016615001602161C163E26080000161C16022608163E00280D417061636865204A756E656175005400000050415231")
			.csv("f\nAQID\n")
			.hocon("\nf = AQID")
			.verify(x -> verify(x).isType(BeanWithByteArrayField.class))
			.build(),
		tester(6, "BeanWithByteArray2dField", BeanWithByteArray2dField.class, new BeanWithByteArray2dField().init())
			.json5("{f:['AQID','BAUG',null]}")
			.json5T("{f:['AQID','BAUG',null]}")
			.json5R("{\n\tf: [\n\t\t'AQID',\n\t\t'BAUG',\n\t\tnull\n\t]\n}")
			.json("{\"f\":[\"AQID\",\"BAUG\",null]}")
			.jsonT("{\"f\":[\"AQID\",\"BAUG\",null]}")
			.jsonR("{\n\t\"f\": [\n\t\t\"AQID\",\n\t\t\"BAUG\",\n\t\tnull\n\t]\n}")
			.xml("<object><f><string>AQID</string><string>BAUG</string><null/></f></object>")
			.xmlT("<object><f><string>AQID</string><string>BAUG</string><null/></f></object>")
			.xmlR("<object>\n\t<f>\n\t\t<string>AQID</string>\n\t\t<string>BAUG</string>\n\t\t<null/>\n\t</f>\n</object>\n")
			.xmlNs("<object><f><string>AQID</string><string>BAUG</string><null/></f></object>")
			.html("<table><tr><td>f</td><td><ul><li>AQID</li><li>BAUG</li><li><null/></li></ul></td></tr></table>")
			.htmlT("<table><tr><td>f</td><td><ul><li>AQID</li><li>BAUG</li><li><null/></li></ul></td></tr></table>")
			.htmlR("<table>\n\t<tr>\n\t\t<td>f</td>\n\t\t<td>\n\t\t\t<ul>\n\t\t\t\t<li>AQID</li>\n\t\t\t\t<li>BAUG</li>\n\t\t\t\t<li><null/></li>\n\t\t\t</ul>\n\t\t</td>\n\t</tr>\n</table>\n")
			.uon("(f=@(AQID,BAUG,null))")
			.uonT("(f=@(AQID,BAUG,null))")
			.uonR("(\n\tf=@(\n\t\tAQID,\n\t\tBAUG,\n\t\tnull\n\t)\n)")
			.urlEnc("f=@(AQID,BAUG,null)")
			.urlEncT("f=@(AQID,BAUG,null)")
			.urlEncR("f=@(\n\tAQID,\n\tBAUG,\n\tnull\n)")
			.msgPack("81A16693A441514944A442415547C0")
			.msgPackT("81A16693A441514944A442415547C0")
			.javaprops("f[0]=AQID\nf[1]=BAUG\nf[2]\n")
			.ion("{f:[\"AQID\",\"BAUG\",null]}")
			.ionBinary("E00100EAE78183D487B28166DD8ABB844151494484424155470F")
			.smile("3A290A01FA8066F84341514944434241554721F9FB")
			.avro("4F626A0104166176726F2E736368656D61C2037B2274797065223A227265636F7264222C226E616D65223A22427974654172726179426173653634537761705F436F6D626F526F756E6454726970546573745F4265616E5769746842797465417272617932644669656C64222C226E616D657370616365223A226F72672E6170616368652E6A756E6561752E6D61727368616C6C2E7472616E73666F726D73222C226669656C6473223A5B7B226E616D65223A2266222C2274797065223A5B226E756C6C222C7B2274797065223A226172726179222C226974656D73223A5B226E756C6C222C22737472696E67225D7D5D7D5D7D166A756E6561752E726F6F740C73696E676C65000102030405060708090A0B0C0D0E0F100220020602084151494402084241554700000102030405060708090A0B0C0D0E0F10")
			.cbor("A161668364415149446442415547F6")
			.jsonl("{\"f\":[\"AQID\",\"BAUG\",null]}\n")
			.json5l("{\"f\":[\"AQID\",\"BAUG\",null]}\n")
			.protobuf("0A030102030A03040506")
			.ini("f = ['AQID','BAUG',null]\n")
			.prototext("SKIP") // not supported: Prototext cannot hold null elements in repeated fields
			.yaml("f: \n  - AQID\n  - BAUG\n  - null")
			.yamlT("f: \n  - AQID\n  - BAUG\n  - null")
			.yamlR("f: \n  - AQID\n  - BAUG\n  - null")
			.toml("_value = {f = [\"AQID\", \"BAUG\", \"<NULL>\"]}\n")
			.markdown("| Property | Value |\n|---|---|\n| f | `['AQID','BAUG',null]` |\n")
			.hjson("{\nf: [\n\t\t\tAQID\nBAUG\nnull]}")
			.bson("28000000046600200000000230000500000041514944000231000500000042415547000A32000000")
			.parquet("504152311500153A153A2C1506150015061506000002000000030603000000031F00040000004151494404000000424155471502194C4804726F6F7415020035021801661502150600350418046C697374150200150C25021807656C656D656E74001602191C191C26081C150C19250006194804726F6F740166046C69737407656C656D656E7415001606163A165C26080000163A16022608165C00280D417061636865204A756E656175007A00000050415231")
			.skipParse("parquet") // round trip: parse does not restore an equal value
			.csv("f\n[AQID;BAUG;<NULL>]\n")
			.skipParse("csv") // round trip: parse does not restore an equal value
			.hocon("\nf = [\n\t\tAQID\nBAUG\nnull]")
			.verify(x -> verify(x).isType(BeanWithByteArray2dField.class))
			.build(),
		tester(7, "BeanWithByteArrayNullField", BeanWithByteArrayNullField.class, new BeanWithByteArrayNullField().init())
			.json5("{f:null}")
			.json5T("{f:null}")
			.json5R("{\n\tf: null\n}")
			.json("{\"f\":null}")
			.jsonT("{\"f\":null}")
			.jsonR("{\n\t\"f\": null\n}")
			.xml("<object><f _type='null'/></object>")
			.xmlT("<object><f t='null'/></object>")
			.xmlR("<object>\n\t<f _type='null'/>\n</object>\n")
			.xmlNs("<object><f _type='null'/></object>")
			.html("<table><tr><td>f</td><td><null/></td></tr></table>")
			.htmlT("<table><tr><td>f</td><td><null/></td></tr></table>")
			.htmlR("<table>\n\t<tr>\n\t\t<td>f</td>\n\t\t<td><null/></td>\n\t</tr>\n</table>\n")
			.uon("(f=null)")
			.uonT("(f=null)")
			.uonR("(\n\tf=null\n)")
			.urlEnc("f=null")
			.urlEncT("f=null")
			.urlEncR("f=null")
			.msgPack("81A166C0")
			.msgPackT("81A166C0")
			.javaprops("f\n")
			.ion("{f:null}")
			.ionBinary("E00100EAE78183D487B28166D28A0F")
			.smile("3A290A01FA806621FB")
			.avro("4F626A0104166176726F2E736368656D61EC027B2274797065223A227265636F7264222C226E616D65223A22427974654172726179426173653634537761705F436F6D626F526F756E6454726970546573745F4265616E576974684279746541727261794E756C6C4669656C64222C226E616D657370616365223A226F72672E6170616368652E6A756E6561752E6D61727368616C6C2E7472616E73666F726D73222C226669656C6473223A5B7B226E616D65223A2266222C2274797065223A226E756C6C227D5D7D166A756E6561752E726F6F740C73696E676C65000102030405060708090A0B0C0D0E0F1002000102030405060708090A0B0C0D0E0F10")
			.cbor("A16166F6")
			.jsonl("{\"f\":null}\n")
			.json5l("{\"f\":null}\n")
			.protobuf("")
			.ini("f = null\n")
			.prototext("")
			.yaml("f: null")
			.yamlT("f: null")
			.yamlR("f: null")
			.toml("_value = {f = \"<NULL>\"}\n")
			.markdown("| Property | Value |\n|---|---|\n| f | *null* |\n")
			.hjson("{\nf: null}")
			.bson("080000000A660000")
			.parquet("504152311500150C150C2C150215001506150600000200000003001502192C4804726F6F74150200150C25021801662500001602191C191C26081C150C19250006192804726F6F74016615001602160C162E26080000160C16022608162E00280D417061636865204A756E656175005400000050415231")
			.csv("f\n<NULL>\n")
			.hocon("\nf = null")
			.verify(x -> verify(x).isType(BeanWithByteArrayNullField.class))
			.build(),
		tester(8, "BeanWithByteArrayListField", BeanWithByteArrayListField.class, new BeanWithByteArrayListField().init())
			.json5("{f:['AQID','BAUG',null]}")
			.json5T("{f:['AQID','BAUG',null]}")
			.json5R("{\n\tf: [\n\t\t'AQID',\n\t\t'BAUG',\n\t\tnull\n\t]\n}")
			.json("{\"f\":[\"AQID\",\"BAUG\",null]}")
			.jsonT("{\"f\":[\"AQID\",\"BAUG\",null]}")
			.jsonR("{\n\t\"f\": [\n\t\t\"AQID\",\n\t\t\"BAUG\",\n\t\tnull\n\t]\n}")
			.xml("<object><f><string>AQID</string><string>BAUG</string><null/></f></object>")
			.xmlT("<object><f><string>AQID</string><string>BAUG</string><null/></f></object>")
			.xmlR("<object>\n\t<f>\n\t\t<string>AQID</string>\n\t\t<string>BAUG</string>\n\t\t<null/>\n\t</f>\n</object>\n")
			.xmlNs("<object><f><string>AQID</string><string>BAUG</string><null/></f></object>")
			.html("<table><tr><td>f</td><td><ul><li>AQID</li><li>BAUG</li><li><null/></li></ul></td></tr></table>")
			.htmlT("<table><tr><td>f</td><td><ul><li>AQID</li><li>BAUG</li><li><null/></li></ul></td></tr></table>")
			.htmlR("<table>\n\t<tr>\n\t\t<td>f</td>\n\t\t<td>\n\t\t\t<ul>\n\t\t\t\t<li>AQID</li>\n\t\t\t\t<li>BAUG</li>\n\t\t\t\t<li><null/></li>\n\t\t\t</ul>\n\t\t</td>\n\t</tr>\n</table>\n")
			.uon("(f=@(AQID,BAUG,null))")
			.uonT("(f=@(AQID,BAUG,null))")
			.uonR("(\n\tf=@(\n\t\tAQID,\n\t\tBAUG,\n\t\tnull\n\t)\n)")
			.urlEnc("f=@(AQID,BAUG,null)")
			.urlEncT("f=@(AQID,BAUG,null)")
			.urlEncR("f=@(\n\tAQID,\n\tBAUG,\n\tnull\n)")
			.msgPack("81A16693A441514944A442415547C0")
			.msgPackT("81A16693A441514944A442415547C0")
			.javaprops("f[0]=AQID\nf[1]=BAUG\nf[2]\n")
			.ion("{f:[\"AQID\",\"BAUG\",null]}")
			.ionBinary("E00100EAE78183D487B28166DD8ABB844151494484424155470F")
			.smile("3A290A01FA8066F84341514944434241554721F9FB")
			.avro("4F626A0104166176726F2E736368656D61C6037B2274797065223A227265636F7264222C226E616D65223A22427974654172726179426173653634537761705F436F6D626F526F756E6454726970546573745F4265616E576974684279746541727261794C6973744669656C64222C226E616D657370616365223A226F72672E6170616368652E6A756E6561752E6D61727368616C6C2E7472616E73666F726D73222C226669656C6473223A5B7B226E616D65223A2266222C2274797065223A5B226E756C6C222C7B2274797065223A226172726179222C226974656D73223A5B226E756C6C222C22737472696E67225D7D5D7D5D7D166A756E6561752E726F6F740C73696E676C65000102030405060708090A0B0C0D0E0F100220020602084151494402084241554700000102030405060708090A0B0C0D0E0F10")
			.cbor("A161668364415149446442415547F6")
			.jsonl("{\"f\":[\"AQID\",\"BAUG\",null]}\n")
			.json5l("{\"f\":[\"AQID\",\"BAUG\",null]}\n")
			.protobuf("0A030102030A03040506")
			.ini("f = ['AQID','BAUG',null]\n")
			.prototext("SKIP") // not supported: Prototext cannot hold null elements in repeated fields
			.yaml("f: \n  - AQID\n  - BAUG\n  - null")
			.yamlT("f: \n  - AQID\n  - BAUG\n  - null")
			.yamlR("f: \n  - AQID\n  - BAUG\n  - null")
			.toml("_value = {f = [\"AQID\", \"BAUG\", \"<NULL>\"]}\n")
			.markdown("| Property | Value |\n|---|---|\n| f | `['AQID','BAUG',null]` |\n")
			.hjson("{\nf: [\n\t\t\tAQID\nBAUG\nnull]}")
			.bson("28000000046600200000000230000500000041514944000231000500000042415547000A32000000")
			.parquet("504152311500153A153A2C1506150015061506000002000000030603000000031F00040000004151494404000000424155471502194C4804726F6F7415020035021801661502150600350418046C697374150200150C25021807656C656D656E74001602191C191C26081C150C19250006194804726F6F740166046C69737407656C656D656E7415001606163A165C26080000163A16022608165C00280D417061636865204A756E656175007A00000050415231")
			.skipParse("parquet") // round trip: parse does not restore an equal value
			.csv("f\n[AQID;BAUG;<NULL>]\n")
			.skipParse("csv") // round trip: parse does not restore an equal value
			.hocon("\nf = [\n\t\tAQID\nBAUG\nnull]")
			.verify(x -> verify(x).isType(BeanWithByteArrayListField.class))
			.build(),
		tester(9, "BeanWithByteArrayMapField", BeanWithByteArrayMapField.class, new BeanWithByteArrayMapField().init())
			.json5("{f:{foo:'AQID',bar:null,null:'BAUG'}}")
			.json5T("{f:{foo:'AQID',bar:null,null:'BAUG'}}")
			.json5R("{\n\tf: {\n\t\tfoo: 'AQID',\n\t\tbar: null,\n\t\tnull: 'BAUG'\n\t}\n}")
			.json("{\"f\":{\"foo\":\"AQID\",\"bar\":null,null:\"BAUG\"}}")
			.jsonT("{\"f\":{\"foo\":\"AQID\",\"bar\":null,null:\"BAUG\"}}")
			.jsonR("{\n\t\"f\": {\n\t\t\"foo\": \"AQID\",\n\t\t\"bar\": null,\n\t\tnull: \"BAUG\"\n\t}\n}")
			.xml("<object><f><foo>AQID</foo><bar _type='null'/><_x0000_>BAUG</_x0000_></f></object>")
			.xmlT("<object><f><foo>AQID</foo><bar t='null'/><_x0000_>BAUG</_x0000_></f></object>")
			.xmlR("<object>\n\t<f>\n\t\t<foo>AQID</foo>\n\t\t<bar _type='null'/>\n\t\t<_x0000_>BAUG</_x0000_>\n\t</f>\n</object>\n")
			.xmlNs("<object><f><foo>AQID</foo><bar _type='null'/><_x0000_>BAUG</_x0000_></f></object>")
			.html("<table><tr><td>f</td><td><table><tr><td>foo</td><td>AQID</td></tr><tr><td>bar</td><td><null/></td></tr><tr><td><null/></td><td>BAUG</td></tr></table></td></tr></table>")
			.htmlT("<table><tr><td>f</td><td><table><tr><td>foo</td><td>AQID</td></tr><tr><td>bar</td><td><null/></td></tr><tr><td><null/></td><td>BAUG</td></tr></table></td></tr></table>")
			.htmlR("<table>\n\t<tr>\n\t\t<td>f</td>\n\t\t<td>\n\t\t\t<table>\n\t\t\t\t<tr>\n\t\t\t\t\t<td>foo</td>\n\t\t\t\t\t<td>AQID</td>\n\t\t\t\t</tr>\n\t\t\t\t<tr>\n\t\t\t\t\t<td>bar</td>\n\t\t\t\t\t<td><null/></td>\n\t\t\t\t</tr>\n\t\t\t\t<tr>\n\t\t\t\t\t<td><null/></td>\n\t\t\t\t\t<td>BAUG</td>\n\t\t\t\t</tr>\n\t\t\t</table>\n\t\t</td>\n\t</tr>\n</table>\n")
			.uon("(f=(foo=AQID,bar=null,null=BAUG))")
			.uonT("(f=(foo=AQID,bar=null,null=BAUG))")
			.uonR("(\n\tf=(\n\t\tfoo=AQID,\n\t\tbar=null,\n\t\tnull=BAUG\n\t)\n)")
			.urlEnc("f=(foo=AQID,bar=null,null=BAUG)")
			.urlEncT("f=(foo=AQID,bar=null,null=BAUG)")
			.urlEncR("f=(\n\tfoo=AQID,\n\tbar=null,\n\tnull=BAUG\n)")
			.msgPack("81A16683A3666F6FA441514944A3626172C0C0A442415547")
			.msgPackT("81A16683A3666F6FA441514944A3626172C0C0A442415547")
			.javaprops("SKIP") // not supported: Java properties does not support null map keys
			.ion("{f:{foo:\"AQID\",bar:null,\"<NULL>\":\"BAUG\"}}")
			.ionBinary("E00100EAEE988183DE9487BE91816683666F6F83626172863C4E554C4C3EDE918ADE8E8B84415149448C0F8D8442415547")
			.smile("3A290A01FA8066FA82666F6F43415149448262617221853C4E554C4C3E4342415547FBFB")
			.avro("4F626A0104166176726F2E736368656D61C2037B2274797065223A227265636F7264222C226E616D65223A22427974654172726179426173653634537761705F436F6D626F526F756E6454726970546573745F4265616E576974684279746541727261794D61704669656C64222C226E616D657370616365223A226F72672E6170616368652E6A756E6561752E6D61727368616C6C2E7472616E73666F726D73222C226669656C6473223A5B7B226E616D65223A2266222C2274797065223A5B226E756C6C222C7B2274797065223A226D6170222C2276616C756573223A5B226E756C6C222C22737472696E67225D7D5D7D5D7D166A756E6561752E726F6F740C73696E676C65000102030405060708090A0B0C0D0E0F10023E020606666F6F02084151494406626172000C3C4E554C4C3E020842415547000102030405060708090A0B0C0D0E0F10")
			.cbor("A16166A363666F6F644151494463626172F6F66442415547")
			.jsonl("{\"f\":{\"foo\":\"AQID\",\"bar\":null,null:\"BAUG\"}}\n")
			.json5l("{\"f\":{\"foo\":\"AQID\",\"bar\":null,null:\"BAUG\"}}\n")
			.protobuf("0A0A0A03666F6F1203010203")
			.ini("f = {foo:'AQID',bar:null,null:'BAUG'}\n")
			.prototext("f {foo: [1, 2, 3]\n}\n")
			.yaml("f: \n  foo: AQID\n  bar: null\n  null: BAUG")
			.yamlT("f: \n  foo: AQID\n  bar: null\n  null: BAUG")
			.yamlR("f: \n  foo: AQID\n  bar: null\n  null: BAUG")
			.toml("_value = {f = {foo = \"AQID\", bar = \"<NULL>\", null = \"BAUG\"}}\n")
			.markdown("| Property | Value |\n|---|---|\n| f | `{foo:'AQID',bar:null,null:'BAUG'}` |\n")
			.hjson("{\nf: {\n\t\tfoo: AQID\nbar: null\nnull: BAUG}}")
			.bson("310000000366002900000002666F6F000500000041514944000A62617200023C4E554C4C3E000500000042415547000000")
			.parquet("504152311500154A154A2C150615001506150600000200000003060300000003150003000000666F6F03000000626172060000003C4E554C4C3E1500153A153A2C1506150015061506000002000000030603000000031900040000004151494404000000424155471502195C4804726F6F7415020035021801661502150200350418096B65795F76616C7565150400150C250018036B6579250000150C2502180576616C7565001602191C192C26081C150C19250006194804726F6F740166096B65795F76616C7565036B657915001606164A166C2608000026741C150C19250006194804726F6F740166096B65795F76616C75650576616C756515001606163A165C267400001684011602260816C80100280D417061636865204A756E65617500BA00000050415231")
			.skipParse("parquet") // round trip: parse does not restore an equal value
			.csv("f\n{foo:AQID;bar:<NULL>;<NULL>:BAUG}\n")
			.skipParse("csv") // round trip: parse does not restore an equal value
			.hocon("\nf {\n\n\tfoo = AQID\nbar = null\n\"\" = BAUG\n}")
			.verify(x -> verify(x).isType(BeanWithByteArrayMapField.class))
			.build(),
		tester(10, "BeanWithByteArrayBeanListField", BeanWithByteArrayBeanListField.class, new BeanWithByteArrayBeanListField().init())
			.json5("{f:[{f1:'AQID',f2:['AQID','BAUG',null],f3:null,f4:['AQID','BAUG',null],f5:{foo:'AQID',bar:null,null:'BAUG'}},null]}")
			.json5T("{f:[{f1:'AQID',f2:['AQID','BAUG',null],f3:null,f4:['AQID','BAUG',null],f5:{foo:'AQID',bar:null,null:'BAUG'}},null]}")
			.json5R("{\n\tf: [\n\t\t{\n\t\t\tf1: 'AQID',\n\t\t\tf2: [\n\t\t\t\t'AQID',\n\t\t\t\t'BAUG',\n\t\t\t\tnull\n\t\t\t],\n\t\t\tf3: null,\n\t\t\tf4: [\n\t\t\t\t'AQID',\n\t\t\t\t'BAUG',\n\t\t\t\tnull\n\t\t\t],\n\t\t\tf5: {\n\t\t\t\tfoo: 'AQID',\n\t\t\t\tbar: null,\n\t\t\t\tnull: 'BAUG'\n\t\t\t}\n\t\t},\n\t\tnull\n\t]\n}")
			.json("{\"f\":[{\"f1\":\"AQID\",\"f2\":[\"AQID\",\"BAUG\",null],\"f3\":null,\"f4\":[\"AQID\",\"BAUG\",null],\"f5\":{\"foo\":\"AQID\",\"bar\":null,null:\"BAUG\"}},null]}")
			.jsonT("{\"f\":[{\"f1\":\"AQID\",\"f2\":[\"AQID\",\"BAUG\",null],\"f3\":null,\"f4\":[\"AQID\",\"BAUG\",null],\"f5\":{\"foo\":\"AQID\",\"bar\":null,null:\"BAUG\"}},null]}")
			.jsonR("{\n\t\"f\": [\n\t\t{\n\t\t\t\"f1\": \"AQID\",\n\t\t\t\"f2\": [\n\t\t\t\t\"AQID\",\n\t\t\t\t\"BAUG\",\n\t\t\t\tnull\n\t\t\t],\n\t\t\t\"f3\": null,\n\t\t\t\"f4\": [\n\t\t\t\t\"AQID\",\n\t\t\t\t\"BAUG\",\n\t\t\t\tnull\n\t\t\t],\n\t\t\t\"f5\": {\n\t\t\t\t\"foo\": \"AQID\",\n\t\t\t\t\"bar\": null,\n\t\t\t\tnull: \"BAUG\"\n\t\t\t}\n\t\t},\n\t\tnull\n\t]\n}")
			.xml("<object><f><object><f1>AQID</f1><f2><string>AQID</string><string>BAUG</string><null/></f2><f3 _type='null'/><f4><string>AQID</string><string>BAUG</string><null/></f4><f5><foo>AQID</foo><bar _type='null'/><_x0000_>BAUG</_x0000_></f5></object><null/></f></object>")
			.xmlT("<object><f><object><f1>AQID</f1><f2><string>AQID</string><string>BAUG</string><null/></f2><f3 t='null'/><f4><string>AQID</string><string>BAUG</string><null/></f4><f5><foo>AQID</foo><bar t='null'/><_x0000_>BAUG</_x0000_></f5></object><null/></f></object>")
			.xmlR("<object>\n\t<f>\n\t\t<object>\n\t\t\t<f1>AQID</f1>\n\t\t\t<f2>\n\t\t\t\t<string>AQID</string>\n\t\t\t\t<string>BAUG</string>\n\t\t\t\t<null/>\n\t\t\t</f2>\n\t\t\t<f3 _type='null'/>\n\t\t\t<f4>\n\t\t\t\t<string>AQID</string>\n\t\t\t\t<string>BAUG</string>\n\t\t\t\t<null/>\n\t\t\t</f4>\n\t\t\t<f5>\n\t\t\t\t<foo>AQID</foo>\n\t\t\t\t<bar _type='null'/>\n\t\t\t\t<_x0000_>BAUG</_x0000_>\n\t\t\t</f5>\n\t\t</object>\n\t\t<null/>\n\t</f>\n</object>\n")
			.xmlNs("<object><f><object><f1>AQID</f1><f2><string>AQID</string><string>BAUG</string><null/></f2><f3 _type='null'/><f4><string>AQID</string><string>BAUG</string><null/></f4><f5><foo>AQID</foo><bar _type='null'/><_x0000_>BAUG</_x0000_></f5></object><null/></f></object>")
			.html("<table><tr><td>f</td><td><ul><li><table><tr><td>f1</td><td>AQID</td></tr><tr><td>f2</td><td><ul><li>AQID</li><li>BAUG</li><li><null/></li></ul></td></tr><tr><td>f3</td><td><null/></td></tr><tr><td>f4</td><td><ul><li>AQID</li><li>BAUG</li><li><null/></li></ul></td></tr><tr><td>f5</td><td><table><tr><td>foo</td><td>AQID</td></tr><tr><td>bar</td><td><null/></td></tr><tr><td><null/></td><td>BAUG</td></tr></table></td></tr></table></li><li><null/></li></ul></td></tr></table>")
			.htmlT("<table><tr><td>f</td><td><ul><li><table><tr><td>f1</td><td>AQID</td></tr><tr><td>f2</td><td><ul><li>AQID</li><li>BAUG</li><li><null/></li></ul></td></tr><tr><td>f3</td><td><null/></td></tr><tr><td>f4</td><td><ul><li>AQID</li><li>BAUG</li><li><null/></li></ul></td></tr><tr><td>f5</td><td><table><tr><td>foo</td><td>AQID</td></tr><tr><td>bar</td><td><null/></td></tr><tr><td><null/></td><td>BAUG</td></tr></table></td></tr></table></li><li><null/></li></ul></td></tr></table>")
			.htmlR("<table>\n\t<tr>\n\t\t<td>f</td>\n\t\t<td>\n\t\t\t<ul>\n\t\t\t\t<li>\n\t\t\t\t\t<table>\n\t\t\t\t\t\t<tr>\n\t\t\t\t\t\t\t<td>f1</td>\n\t\t\t\t\t\t\t<td>AQID</td>\n\t\t\t\t\t\t</tr>\n\t\t\t\t\t\t<tr>\n\t\t\t\t\t\t\t<td>f2</td>\n\t\t\t\t\t\t\t<td>\n\t\t\t\t\t\t\t\t<ul>\n\t\t\t\t\t\t\t\t\t<li>AQID</li>\n\t\t\t\t\t\t\t\t\t<li>BAUG</li>\n\t\t\t\t\t\t\t\t\t<li><null/></li>\n\t\t\t\t\t\t\t\t</ul>\n\t\t\t\t\t\t\t</td>\n\t\t\t\t\t\t</tr>\n\t\t\t\t\t\t<tr>\n\t\t\t\t\t\t\t<td>f3</td>\n\t\t\t\t\t\t\t<td><null/></td>\n\t\t\t\t\t\t</tr>\n\t\t\t\t\t\t<tr>\n\t\t\t\t\t\t\t<td>f4</td>\n\t\t\t\t\t\t\t<td>\n\t\t\t\t\t\t\t\t<ul>\n\t\t\t\t\t\t\t\t\t<li>AQID</li>\n\t\t\t\t\t\t\t\t\t<li>BAUG</li>\n\t\t\t\t\t\t\t\t\t<li><null/></li>\n\t\t\t\t\t\t\t\t</ul>\n\t\t\t\t\t\t\t</td>\n\t\t\t\t\t\t</tr>\n\t\t\t\t\t\t<tr>\n\t\t\t\t\t\t\t<td>f5</td>\n\t\t\t\t\t\t\t<td>\n\t\t\t\t\t\t\t\t<table>\n\t\t\t\t\t\t\t\t\t<tr>\n\t\t\t\t\t\t\t\t\t\t<td>foo</td>\n\t\t\t\t\t\t\t\t\t\t<td>AQID</td>\n\t\t\t\t\t\t\t\t\t</tr>\n\t\t\t\t\t\t\t\t\t<tr>\n\t\t\t\t\t\t\t\t\t\t<td>bar</td>\n\t\t\t\t\t\t\t\t\t\t<td><null/></td>\n\t\t\t\t\t\t\t\t\t</tr>\n\t\t\t\t\t\t\t\t\t<tr>\n\t\t\t\t\t\t\t\t\t\t<td><null/></td>\n\t\t\t\t\t\t\t\t\t\t<td>BAUG</td>\n\t\t\t\t\t\t\t\t\t</tr>\n\t\t\t\t\t\t\t\t</table>\n\t\t\t\t\t\t\t</td>\n\t\t\t\t\t\t</tr>\n\t\t\t\t\t</table>\n\t\t\t\t</li>\n\t\t\t\t<li><null/></li>\n\t\t\t</ul>\n\t\t</td>\n\t</tr>\n</table>\n")
			.uon("(f=@((f1=AQID,f2=@(AQID,BAUG,null),f3=null,f4=@(AQID,BAUG,null),f5=(foo=AQID,bar=null,null=BAUG)),null))")
			.uonT("(f=@((f1=AQID,f2=@(AQID,BAUG,null),f3=null,f4=@(AQID,BAUG,null),f5=(foo=AQID,bar=null,null=BAUG)),null))")
			.uonR("(\n\tf=@(\n\t\t(\n\t\t\tf1=AQID,\n\t\t\tf2=@(\n\t\t\t\tAQID,\n\t\t\t\tBAUG,\n\t\t\t\tnull\n\t\t\t),\n\t\t\tf3=null,\n\t\t\tf4=@(\n\t\t\t\tAQID,\n\t\t\t\tBAUG,\n\t\t\t\tnull\n\t\t\t),\n\t\t\tf5=(\n\t\t\t\tfoo=AQID,\n\t\t\t\tbar=null,\n\t\t\t\tnull=BAUG\n\t\t\t)\n\t\t),\n\t\tnull\n\t)\n)")
			.urlEnc("f=@((f1=AQID,f2=@(AQID,BAUG,null),f3=null,f4=@(AQID,BAUG,null),f5=(foo=AQID,bar=null,null=BAUG)),null)")
			.urlEncT("f=@((f1=AQID,f2=@(AQID,BAUG,null),f3=null,f4=@(AQID,BAUG,null),f5=(foo=AQID,bar=null,null=BAUG)),null)")
			.urlEncR("f=@(\n\t(\n\t\tf1=AQID,\n\t\tf2=@(\n\t\t\tAQID,\n\t\t\tBAUG,\n\t\t\tnull\n\t\t),\n\t\tf3=null,\n\t\tf4=@(\n\t\t\tAQID,\n\t\t\tBAUG,\n\t\t\tnull\n\t\t),\n\t\tf5=(\n\t\t\tfoo=AQID,\n\t\t\tbar=null,\n\t\t\tnull=BAUG\n\t\t)\n\t),\n\tnull\n)")
			.msgPack("81A1669285A26631A441514944A2663293A441514944A442415547C0A26633C0A2663493A441514944A442415547C0A2663583A3666F6FA441514944A3626172C0C0A442415547C0")
			.msgPackT("81A1669285A26631A441514944A2663293A441514944A442415547C0A26633C0A2663493A441514944A442415547C0A2663583A3666F6FA441514944A3626172C0C0A442415547C0")
			.javaprops("SKIP") // not supported: Java properties does not support null map keys
			.ion("{f:[{f1:\"AQID\",f2:[\"AQID\",\"BAUG\",null],f3:null,f4:[\"AQID\",\"BAUG\",null],f5:{foo:\"AQID\",bar:null,\"<NULL>\":\"BAUG\"}},null]}")
			.ionBinary("E00100EAEEA78183DEA387BEA0816682663182663282663382663482663583666F6F83626172863C4E554C4C3EDEB98ABEB6DEB38B84415149448CBB844151494484424155470F8D0F8EBB844151494484424155470F8FDE8E908441514944910F9284424155470F")
			.smile("3A290A01FA8066F8FA8166314341514944816632F84341514944434241554721F981663321816634F84341514944434241554721F9816635FA82666F6F43415149448262617221853C4E554C4C3E4342415547FBFB21F9FB")
			.avro("4F626A0104166176726F2E736368656D61FC097B2274797065223A227265636F7264222C226E616D65223A22427974654172726179426173653634537761705F436F6D626F526F756E6454726970546573745F4265616E576974684279746541727261794265616E4C6973744669656C64222C226E616D657370616365223A226F72672E6170616368652E6A756E6561752E6D61727368616C6C2E7472616E73666F726D73222C226669656C6473223A5B7B226E616D65223A2266222C2274797065223A5B226E756C6C222C7B2274797065223A226172726179222C226974656D73223A5B226E756C6C222C7B2274797065223A227265636F7264222C226E616D65223A22427974654172726179426173653634537761705F436F6D626F526F756E6454726970546573745F42222C226E616D657370616365223A226F72672E6170616368652E6A756E6561752E6D61727368616C6C2E7472616E73666F726D73222C226669656C6473223A5B7B226E616D65223A226631222C2274797065223A5B226E756C6C222C22737472696E67225D7D2C7B226E616D65223A226632222C2274797065223A5B226E756C6C222C7B2274797065223A226172726179222C226974656D73223A5B226E756C6C222C22737472696E67225D7D5D7D2C7B226E616D65223A226633222C2274797065223A226E756C6C227D2C7B226E616D65223A226634222C2274797065223A5B226E756C6C222C7B2274797065223A226172726179222C226974656D73223A5B226E756C6C222C22737472696E67225D7D5D7D2C7B226E616D65223A226635222C2274797065223A5B226E756C6C222C7B2274797065223A226D6170222C2276616C756573223A5B226E756C6C222C22737472696E67225D7D5D7D5D7D5D7D5D7D5D7D166A756E6561752E726F6F740C73696E676C65000102030405060708090A0B0C0D0E0F100294010204020208415149440206020841514944020842415547000002060208415149440208424155470000020606666F6F02084151494406626172000C3C4E554C4C3E0208424155470000000102030405060708090A0B0C0D0E0F10")
			.cbor("A1616682A562663164415149446266328364415149446442415547F6626633F66266348364415149446442415547F6626635A363666F6F644151494463626172F6F66442415547F6")
			.jsonl("{\"f\":[{\"f1\":\"AQID\",\"f2\":[\"AQID\",\"BAUG\",null],\"f3\":null,\"f4\":[\"AQID\",\"BAUG\",null],\"f5\":{\"foo\":\"AQID\",\"bar\":null,null:\"BAUG\"}},null]}\n")
			.json5l("{\"f\":[{\"f1\":\"AQID\",\"f2\":[\"AQID\",\"BAUG\",null],\"f3\":null,\"f4\":[\"AQID\",\"BAUG\",null],\"f5\":{\"foo\":\"AQID\",\"bar\":null,null:\"BAUG\"}},null]}\n")
			.protobuf("0A250A0301020312030102031203040506220301020322030405062A0A0A03666F6F1203010203")
			.skipParse("protobuf") // round trip: parse does not restore an equal value
			.ini("f = [{f1:'AQID',f2:['AQID','BAUG',null],f4:['AQID','BAUG',null],f5:{foo:'AQID',bar:null,null:'BAUG'}},null]\n")
			.prototext("SKIP") // not supported: Prototext cannot hold null elements in repeated fields
			.yaml("f: \n  - f1: AQID\n    f2: \n      - AQID\n      - BAUG\n      - null\n    f3: null\n    f4: \n      - AQID\n      - BAUG\n      - null\n    f5: \n      foo: AQID\n      bar: null\n      null: BAUG\n  - null")
			.yamlT("f: \n  - f1: AQID\n    f2: \n      - AQID\n      - BAUG\n      - null\n    f3: null\n    f4: \n      - AQID\n      - BAUG\n      - null\n    f5: \n      foo: AQID\n      bar: null\n      null: BAUG\n  - null")
			.yamlR("f: \n  - f1: AQID\n    f2: \n      - AQID\n      - BAUG\n      - null\n    f3: null\n    f4: \n      - AQID\n      - BAUG\n      - null\n    f5: \n      foo: AQID\n      bar: null\n      null: BAUG\n  - null")
			.toml("_value = {f = [{f1 = \"AQID\", f2 = [\"AQID\", \"BAUG\", \"<NULL>\"], f3 = \"<NULL>\", f4 = [\"AQID\", \"BAUG\", \"<NULL>\"], f5 = {foo = \"AQID\", bar = \"<NULL>\", null = \"BAUG\"}}, \"<NULL>\"]}\n")
			.markdown("| Property | Value |\n|---|---|\n| f | `[{f1:'AQID',f2:['AQID','BAUG',null],f4:['AQID','BAUG',null],f5:{foo:'AQID',bar:null,null:'BAUG'}},null]` |\n")
			.hjson("{\nf: [\n\t\t\t{\n\t\t\t\tf1: AQID\nf2: [\n\t\t\t\t\t\t\tAQID\nBAUG\nnull]\nf3: null\nf4: [\n\t\t\t\t\t\t\tAQID\nBAUG\nnull]\nf5: {\n\t\t\t\t\t\tfoo: AQID\nbar: null\nnull: BAUG}}\nnull]}")
			.bson("9E000000046600960000000330008B0000000266310005000000415149440004663200200000000230000500000041514944000231000500000042415547000A3200000A66330004663400200000000230000500000041514944000231000500000042415547000A320000036635002900000002666F6F000500000041514944000A62617200023C4E554C4C3E0005000000424155470000000A31000000")
			.parquet("504152311500152A152A2C150415001506150600000200000003020300000003070004000000415149441500153E153E2C150815001506150600000300000003BC0004000000035B0500040000004151494404000000424155471500151A151A2C15041500150615060000020000000302030000000305001500153E153E2C150815001506150600000300000003BC0004000000035B0500040000004151494404000000424155471500151A151A2C15041500150615060000020000000302030000000305001500151A151A2C1504150015061506000002000000030203000000030500150219FC104804726F6F7415020035021801661502150600350418046C69737415020035021807656C656D656E74150A00150C2502180266312500003502180266321502150600350418046C697374150200150C25021807656C656D656E7400150C2502180266332500003502180266341502150600350418046C697374150200150C25021807656C656D656E74003502180266351502150200350418096B65795F76616C7565150400150C250018036B6579250000150C2502180576616C7565001602191C196C26081C150C19250006195804726F6F740166046C69737407656C656D656E7402663115001604162A164C2608000026541C150C19250006197804726F6F740166046C69737407656C656D656E74026632046C69737407656C656D656E7415001608163E16602654000026B4011C150C19250006195804726F6F740166046C69737407656C656D656E7402663315001604161A163C26B401000026F0011C150C19250006197804726F6F740166046C69737407656C656D656E74026634046C69737407656C656D656E7415001608163E166026F001000026D0021C150C19250006197804726F6F740166046C69737407656C656D656E74026635096B65795F76616C7565036B657915001604161A163C26D0020000268C031C150C19250006197804726F6F740166046C69737407656C656D656E74026635096B65795F76616C75650576616C756515001604161A163C268C03000016F4011602260816C00300280D417061636865204A756E656175003702000050415231")
			.skipParse("parquet") // round trip: parser cannot convert the serialized value back to the target type
			.csv("f\n[{f1:AQID;f2:[AQID;BAUG;<NULL>];f3:<NULL>;f4:[AQID;BAUG;<NULL>];f5:{foo:AQID;bar:<NULL>;<NULL>:BAUG}};<NULL>]\n")
			.skipParse("csv") // round trip: parse does not restore an equal value
			.hocon("\nf = [\n\t\t{\n\n\t\t\tf1 = AQID\nf2 = [\n\t\t\t\t\t\tAQID\nBAUG\nnull]\nf3 = null\nf4 = [\n\t\t\t\t\t\tAQID\nBAUG\nnull]\nf5 {\n\n\t\t\t\t\tfoo = AQID\nbar = null\n\"\" = BAUG\n}\n}\nnull]")
			.verify(x -> verify(x).isType(BeanWithByteArrayBeanListField.class))
			.build(),
		tester(11, "BeanWithByteArrayBeanMapField", BeanWithByteArrayBeanMapField.class, new BeanWithByteArrayBeanMapField().init())
			.json5("{f:{foo:{f1:'AQID',f2:['AQID','BAUG',null],f3:null,f4:['AQID','BAUG',null],f5:{foo:'AQID',bar:null,null:'BAUG'}},bar:null,null:{f1:'AQID',f2:['AQID','BAUG',null],f3:null,f4:['AQID','BAUG',null],f5:{foo:'AQID',bar:null,null:'BAUG'}}}}")
			.json5T("{f:{foo:{f1:'AQID',f2:['AQID','BAUG',null],f3:null,f4:['AQID','BAUG',null],f5:{foo:'AQID',bar:null,null:'BAUG'}},bar:null,null:{f1:'AQID',f2:['AQID','BAUG',null],f3:null,f4:['AQID','BAUG',null],f5:{foo:'AQID',bar:null,null:'BAUG'}}}}")
			.json5R("{\n\tf: {\n\t\tfoo: {\n\t\t\tf1: 'AQID',\n\t\t\tf2: [\n\t\t\t\t'AQID',\n\t\t\t\t'BAUG',\n\t\t\t\tnull\n\t\t\t],\n\t\t\tf3: null,\n\t\t\tf4: [\n\t\t\t\t'AQID',\n\t\t\t\t'BAUG',\n\t\t\t\tnull\n\t\t\t],\n\t\t\tf5: {\n\t\t\t\tfoo: 'AQID',\n\t\t\t\tbar: null,\n\t\t\t\tnull: 'BAUG'\n\t\t\t}\n\t\t},\n\t\tbar: null,\n\t\tnull: {\n\t\t\tf1: 'AQID',\n\t\t\tf2: [\n\t\t\t\t'AQID',\n\t\t\t\t'BAUG',\n\t\t\t\tnull\n\t\t\t],\n\t\t\tf3: null,\n\t\t\tf4: [\n\t\t\t\t'AQID',\n\t\t\t\t'BAUG',\n\t\t\t\tnull\n\t\t\t],\n\t\t\tf5: {\n\t\t\t\tfoo: 'AQID',\n\t\t\t\tbar: null,\n\t\t\t\tnull: 'BAUG'\n\t\t\t}\n\t\t}\n\t}\n}")
			.json("{\"f\":{\"foo\":{\"f1\":\"AQID\",\"f2\":[\"AQID\",\"BAUG\",null],\"f3\":null,\"f4\":[\"AQID\",\"BAUG\",null],\"f5\":{\"foo\":\"AQID\",\"bar\":null,null:\"BAUG\"}},\"bar\":null,null:{\"f1\":\"AQID\",\"f2\":[\"AQID\",\"BAUG\",null],\"f3\":null,\"f4\":[\"AQID\",\"BAUG\",null],\"f5\":{\"foo\":\"AQID\",\"bar\":null,null:\"BAUG\"}}}}")
			.jsonT("{\"f\":{\"foo\":{\"f1\":\"AQID\",\"f2\":[\"AQID\",\"BAUG\",null],\"f3\":null,\"f4\":[\"AQID\",\"BAUG\",null],\"f5\":{\"foo\":\"AQID\",\"bar\":null,null:\"BAUG\"}},\"bar\":null,null:{\"f1\":\"AQID\",\"f2\":[\"AQID\",\"BAUG\",null],\"f3\":null,\"f4\":[\"AQID\",\"BAUG\",null],\"f5\":{\"foo\":\"AQID\",\"bar\":null,null:\"BAUG\"}}}}")
			.jsonR("{\n\t\"f\": {\n\t\t\"foo\": {\n\t\t\t\"f1\": \"AQID\",\n\t\t\t\"f2\": [\n\t\t\t\t\"AQID\",\n\t\t\t\t\"BAUG\",\n\t\t\t\tnull\n\t\t\t],\n\t\t\t\"f3\": null,\n\t\t\t\"f4\": [\n\t\t\t\t\"AQID\",\n\t\t\t\t\"BAUG\",\n\t\t\t\tnull\n\t\t\t],\n\t\t\t\"f5\": {\n\t\t\t\t\"foo\": \"AQID\",\n\t\t\t\t\"bar\": null,\n\t\t\t\tnull: \"BAUG\"\n\t\t\t}\n\t\t},\n\t\t\"bar\": null,\n\t\tnull: {\n\t\t\t\"f1\": \"AQID\",\n\t\t\t\"f2\": [\n\t\t\t\t\"AQID\",\n\t\t\t\t\"BAUG\",\n\t\t\t\tnull\n\t\t\t],\n\t\t\t\"f3\": null,\n\t\t\t\"f4\": [\n\t\t\t\t\"AQID\",\n\t\t\t\t\"BAUG\",\n\t\t\t\tnull\n\t\t\t],\n\t\t\t\"f5\": {\n\t\t\t\t\"foo\": \"AQID\",\n\t\t\t\t\"bar\": null,\n\t\t\t\tnull: \"BAUG\"\n\t\t\t}\n\t\t}\n\t}\n}")
			.xml("<object><f><foo><f1>AQID</f1><f2><string>AQID</string><string>BAUG</string><null/></f2><f3 _type='null'/><f4><string>AQID</string><string>BAUG</string><null/></f4><f5><foo>AQID</foo><bar _type='null'/><_x0000_>BAUG</_x0000_></f5></foo><bar _type='null'/><_x0000_><f1>AQID</f1><f2><string>AQID</string><string>BAUG</string><null/></f2><f3 _type='null'/><f4><string>AQID</string><string>BAUG</string><null/></f4><f5><foo>AQID</foo><bar _type='null'/><_x0000_>BAUG</_x0000_></f5></_x0000_></f></object>")
			.xmlT("<object><f><foo><f1>AQID</f1><f2><string>AQID</string><string>BAUG</string><null/></f2><f3 t='null'/><f4><string>AQID</string><string>BAUG</string><null/></f4><f5><foo>AQID</foo><bar t='null'/><_x0000_>BAUG</_x0000_></f5></foo><bar t='null'/><_x0000_><f1>AQID</f1><f2><string>AQID</string><string>BAUG</string><null/></f2><f3 t='null'/><f4><string>AQID</string><string>BAUG</string><null/></f4><f5><foo>AQID</foo><bar t='null'/><_x0000_>BAUG</_x0000_></f5></_x0000_></f></object>")
			.xmlR("<object>\n\t<f>\n\t\t<foo>\n\t\t\t<f1>AQID</f1>\n\t\t\t<f2>\n\t\t\t\t<string>AQID</string>\n\t\t\t\t<string>BAUG</string>\n\t\t\t\t<null/>\n\t\t\t</f2>\n\t\t\t<f3 _type='null'/>\n\t\t\t<f4>\n\t\t\t\t<string>AQID</string>\n\t\t\t\t<string>BAUG</string>\n\t\t\t\t<null/>\n\t\t\t</f4>\n\t\t\t<f5>\n\t\t\t\t<foo>AQID</foo>\n\t\t\t\t<bar _type='null'/>\n\t\t\t\t<_x0000_>BAUG</_x0000_>\n\t\t\t</f5>\n\t\t</foo>\n\t\t<bar _type='null'/>\n\t\t<_x0000_>\n\t\t\t<f1>AQID</f1>\n\t\t\t<f2>\n\t\t\t\t<string>AQID</string>\n\t\t\t\t<string>BAUG</string>\n\t\t\t\t<null/>\n\t\t\t</f2>\n\t\t\t<f3 _type='null'/>\n\t\t\t<f4>\n\t\t\t\t<string>AQID</string>\n\t\t\t\t<string>BAUG</string>\n\t\t\t\t<null/>\n\t\t\t</f4>\n\t\t\t<f5>\n\t\t\t\t<foo>AQID</foo>\n\t\t\t\t<bar _type='null'/>\n\t\t\t\t<_x0000_>BAUG</_x0000_>\n\t\t\t</f5>\n\t\t</_x0000_>\n\t</f>\n</object>\n")
			.xmlNs("<object><f><foo><f1>AQID</f1><f2><string>AQID</string><string>BAUG</string><null/></f2><f3 _type='null'/><f4><string>AQID</string><string>BAUG</string><null/></f4><f5><foo>AQID</foo><bar _type='null'/><_x0000_>BAUG</_x0000_></f5></foo><bar _type='null'/><_x0000_><f1>AQID</f1><f2><string>AQID</string><string>BAUG</string><null/></f2><f3 _type='null'/><f4><string>AQID</string><string>BAUG</string><null/></f4><f5><foo>AQID</foo><bar _type='null'/><_x0000_>BAUG</_x0000_></f5></_x0000_></f></object>")
			.html("<table><tr><td>f</td><td><table><tr><td>foo</td><td><table><tr><td>f1</td><td>AQID</td></tr><tr><td>f2</td><td><ul><li>AQID</li><li>BAUG</li><li><null/></li></ul></td></tr><tr><td>f3</td><td><null/></td></tr><tr><td>f4</td><td><ul><li>AQID</li><li>BAUG</li><li><null/></li></ul></td></tr><tr><td>f5</td><td><table><tr><td>foo</td><td>AQID</td></tr><tr><td>bar</td><td><null/></td></tr><tr><td><null/></td><td>BAUG</td></tr></table></td></tr></table></td></tr><tr><td>bar</td><td><null/></td></tr><tr><td><null/></td><td><table><tr><td>f1</td><td>AQID</td></tr><tr><td>f2</td><td><ul><li>AQID</li><li>BAUG</li><li><null/></li></ul></td></tr><tr><td>f3</td><td><null/></td></tr><tr><td>f4</td><td><ul><li>AQID</li><li>BAUG</li><li><null/></li></ul></td></tr><tr><td>f5</td><td><table><tr><td>foo</td><td>AQID</td></tr><tr><td>bar</td><td><null/></td></tr><tr><td><null/></td><td>BAUG</td></tr></table></td></tr></table></td></tr></table></td></tr></table>")
			.htmlT("<table><tr><td>f</td><td><table><tr><td>foo</td><td><table><tr><td>f1</td><td>AQID</td></tr><tr><td>f2</td><td><ul><li>AQID</li><li>BAUG</li><li><null/></li></ul></td></tr><tr><td>f3</td><td><null/></td></tr><tr><td>f4</td><td><ul><li>AQID</li><li>BAUG</li><li><null/></li></ul></td></tr><tr><td>f5</td><td><table><tr><td>foo</td><td>AQID</td></tr><tr><td>bar</td><td><null/></td></tr><tr><td><null/></td><td>BAUG</td></tr></table></td></tr></table></td></tr><tr><td>bar</td><td><null/></td></tr><tr><td><null/></td><td><table><tr><td>f1</td><td>AQID</td></tr><tr><td>f2</td><td><ul><li>AQID</li><li>BAUG</li><li><null/></li></ul></td></tr><tr><td>f3</td><td><null/></td></tr><tr><td>f4</td><td><ul><li>AQID</li><li>BAUG</li><li><null/></li></ul></td></tr><tr><td>f5</td><td><table><tr><td>foo</td><td>AQID</td></tr><tr><td>bar</td><td><null/></td></tr><tr><td><null/></td><td>BAUG</td></tr></table></td></tr></table></td></tr></table></td></tr></table>")
			.htmlR("<table>\n\t<tr>\n\t\t<td>f</td>\n\t\t<td>\n\t\t\t<table>\n\t\t\t\t<tr>\n\t\t\t\t\t<td>foo</td>\n\t\t\t\t\t<td>\n\t\t\t\t\t\t<table>\n\t\t\t\t\t\t\t<tr>\n\t\t\t\t\t\t\t\t<td>f1</td>\n\t\t\t\t\t\t\t\t<td>AQID</td>\n\t\t\t\t\t\t\t</tr>\n\t\t\t\t\t\t\t<tr>\n\t\t\t\t\t\t\t\t<td>f2</td>\n\t\t\t\t\t\t\t\t<td>\n\t\t\t\t\t\t\t\t\t<ul>\n\t\t\t\t\t\t\t\t\t\t<li>AQID</li>\n\t\t\t\t\t\t\t\t\t\t<li>BAUG</li>\n\t\t\t\t\t\t\t\t\t\t<li><null/></li>\n\t\t\t\t\t\t\t\t\t</ul>\n\t\t\t\t\t\t\t\t</td>\n\t\t\t\t\t\t\t</tr>\n\t\t\t\t\t\t\t<tr>\n\t\t\t\t\t\t\t\t<td>f3</td>\n\t\t\t\t\t\t\t\t<td><null/></td>\n\t\t\t\t\t\t\t</tr>\n\t\t\t\t\t\t\t<tr>\n\t\t\t\t\t\t\t\t<td>f4</td>\n\t\t\t\t\t\t\t\t<td>\n\t\t\t\t\t\t\t\t\t<ul>\n\t\t\t\t\t\t\t\t\t\t<li>AQID</li>\n\t\t\t\t\t\t\t\t\t\t<li>BAUG</li>\n\t\t\t\t\t\t\t\t\t\t<li><null/></li>\n\t\t\t\t\t\t\t\t\t</ul>\n\t\t\t\t\t\t\t\t</td>\n\t\t\t\t\t\t\t</tr>\n\t\t\t\t\t\t\t<tr>\n\t\t\t\t\t\t\t\t<td>f5</td>\n\t\t\t\t\t\t\t\t<td>\n\t\t\t\t\t\t\t\t\t<table>\n\t\t\t\t\t\t\t\t\t\t<tr>\n\t\t\t\t\t\t\t\t\t\t\t<td>foo</td>\n\t\t\t\t\t\t\t\t\t\t\t<td>AQID</td>\n\t\t\t\t\t\t\t\t\t\t</tr>\n\t\t\t\t\t\t\t\t\t\t<tr>\n\t\t\t\t\t\t\t\t\t\t\t<td>bar</td>\n\t\t\t\t\t\t\t\t\t\t\t<td><null/></td>\n\t\t\t\t\t\t\t\t\t\t</tr>\n\t\t\t\t\t\t\t\t\t\t<tr>\n\t\t\t\t\t\t\t\t\t\t\t<td><null/></td>\n\t\t\t\t\t\t\t\t\t\t\t<td>BAUG</td>\n\t\t\t\t\t\t\t\t\t\t</tr>\n\t\t\t\t\t\t\t\t\t</table>\n\t\t\t\t\t\t\t\t</td>\n\t\t\t\t\t\t\t</tr>\n\t\t\t\t\t\t</table>\n\t\t\t\t\t</td>\n\t\t\t\t</tr>\n\t\t\t\t<tr>\n\t\t\t\t\t<td>bar</td>\n\t\t\t\t\t<td><null/></td>\n\t\t\t\t</tr>\n\t\t\t\t<tr>\n\t\t\t\t\t<td><null/></td>\n\t\t\t\t\t<td>\n\t\t\t\t\t\t<table>\n\t\t\t\t\t\t\t<tr>\n\t\t\t\t\t\t\t\t<td>f1</td>\n\t\t\t\t\t\t\t\t<td>AQID</td>\n\t\t\t\t\t\t\t</tr>\n\t\t\t\t\t\t\t<tr>\n\t\t\t\t\t\t\t\t<td>f2</td>\n\t\t\t\t\t\t\t\t<td>\n\t\t\t\t\t\t\t\t\t<ul>\n\t\t\t\t\t\t\t\t\t\t<li>AQID</li>\n\t\t\t\t\t\t\t\t\t\t<li>BAUG</li>\n\t\t\t\t\t\t\t\t\t\t<li><null/></li>\n\t\t\t\t\t\t\t\t\t</ul>\n\t\t\t\t\t\t\t\t</td>\n\t\t\t\t\t\t\t</tr>\n\t\t\t\t\t\t\t<tr>\n\t\t\t\t\t\t\t\t<td>f3</td>\n\t\t\t\t\t\t\t\t<td><null/></td>\n\t\t\t\t\t\t\t</tr>\n\t\t\t\t\t\t\t<tr>\n\t\t\t\t\t\t\t\t<td>f4</td>\n\t\t\t\t\t\t\t\t<td>\n\t\t\t\t\t\t\t\t\t<ul>\n\t\t\t\t\t\t\t\t\t\t<li>AQID</li>\n\t\t\t\t\t\t\t\t\t\t<li>BAUG</li>\n\t\t\t\t\t\t\t\t\t\t<li><null/></li>\n\t\t\t\t\t\t\t\t\t</ul>\n\t\t\t\t\t\t\t\t</td>\n\t\t\t\t\t\t\t</tr>\n\t\t\t\t\t\t\t<tr>\n\t\t\t\t\t\t\t\t<td>f5</td>\n\t\t\t\t\t\t\t\t<td>\n\t\t\t\t\t\t\t\t\t<table>\n\t\t\t\t\t\t\t\t\t\t<tr>\n\t\t\t\t\t\t\t\t\t\t\t<td>foo</td>\n\t\t\t\t\t\t\t\t\t\t\t<td>AQID</td>\n\t\t\t\t\t\t\t\t\t\t</tr>\n\t\t\t\t\t\t\t\t\t\t<tr>\n\t\t\t\t\t\t\t\t\t\t\t<td>bar</td>\n\t\t\t\t\t\t\t\t\t\t\t<td><null/></td>\n\t\t\t\t\t\t\t\t\t\t</tr>\n\t\t\t\t\t\t\t\t\t\t<tr>\n\t\t\t\t\t\t\t\t\t\t\t<td><null/></td>\n\t\t\t\t\t\t\t\t\t\t\t<td>BAUG</td>\n\t\t\t\t\t\t\t\t\t\t</tr>\n\t\t\t\t\t\t\t\t\t</table>\n\t\t\t\t\t\t\t\t</td>\n\t\t\t\t\t\t\t</tr>\n\t\t\t\t\t\t</table>\n\t\t\t\t\t</td>\n\t\t\t\t</tr>\n\t\t\t</table>\n\t\t</td>\n\t</tr>\n</table>\n")
			.uon("(f=(foo=(f1=AQID,f2=@(AQID,BAUG,null),f3=null,f4=@(AQID,BAUG,null),f5=(foo=AQID,bar=null,null=BAUG)),bar=null,null=(f1=AQID,f2=@(AQID,BAUG,null),f3=null,f4=@(AQID,BAUG,null),f5=(foo=AQID,bar=null,null=BAUG))))")
			.uonT("(f=(foo=(f1=AQID,f2=@(AQID,BAUG,null),f3=null,f4=@(AQID,BAUG,null),f5=(foo=AQID,bar=null,null=BAUG)),bar=null,null=(f1=AQID,f2=@(AQID,BAUG,null),f3=null,f4=@(AQID,BAUG,null),f5=(foo=AQID,bar=null,null=BAUG))))")
			.uonR("(\n\tf=(\n\t\tfoo=(\n\t\t\tf1=AQID,\n\t\t\tf2=@(\n\t\t\t\tAQID,\n\t\t\t\tBAUG,\n\t\t\t\tnull\n\t\t\t),\n\t\t\tf3=null,\n\t\t\tf4=@(\n\t\t\t\tAQID,\n\t\t\t\tBAUG,\n\t\t\t\tnull\n\t\t\t),\n\t\t\tf5=(\n\t\t\t\tfoo=AQID,\n\t\t\t\tbar=null,\n\t\t\t\tnull=BAUG\n\t\t\t)\n\t\t),\n\t\tbar=null,\n\t\tnull=(\n\t\t\tf1=AQID,\n\t\t\tf2=@(\n\t\t\t\tAQID,\n\t\t\t\tBAUG,\n\t\t\t\tnull\n\t\t\t),\n\t\t\tf3=null,\n\t\t\tf4=@(\n\t\t\t\tAQID,\n\t\t\t\tBAUG,\n\t\t\t\tnull\n\t\t\t),\n\t\t\tf5=(\n\t\t\t\tfoo=AQID,\n\t\t\t\tbar=null,\n\t\t\t\tnull=BAUG\n\t\t\t)\n\t\t)\n\t)\n)")
			.urlEnc("f=(foo=(f1=AQID,f2=@(AQID,BAUG,null),f3=null,f4=@(AQID,BAUG,null),f5=(foo=AQID,bar=null,null=BAUG)),bar=null,null=(f1=AQID,f2=@(AQID,BAUG,null),f3=null,f4=@(AQID,BAUG,null),f5=(foo=AQID,bar=null,null=BAUG)))")
			.urlEncT("f=(foo=(f1=AQID,f2=@(AQID,BAUG,null),f3=null,f4=@(AQID,BAUG,null),f5=(foo=AQID,bar=null,null=BAUG)),bar=null,null=(f1=AQID,f2=@(AQID,BAUG,null),f3=null,f4=@(AQID,BAUG,null),f5=(foo=AQID,bar=null,null=BAUG)))")
			.urlEncR("f=(\n\tfoo=(\n\t\tf1=AQID,\n\t\tf2=@(\n\t\t\tAQID,\n\t\t\tBAUG,\n\t\t\tnull\n\t\t),\n\t\tf3=null,\n\t\tf4=@(\n\t\t\tAQID,\n\t\t\tBAUG,\n\t\t\tnull\n\t\t),\n\t\tf5=(\n\t\t\tfoo=AQID,\n\t\t\tbar=null,\n\t\t\tnull=BAUG\n\t\t)\n\t),\n\tbar=null,\n\tnull=(\n\t\tf1=AQID,\n\t\tf2=@(\n\t\t\tAQID,\n\t\t\tBAUG,\n\t\t\tnull\n\t\t),\n\t\tf3=null,\n\t\tf4=@(\n\t\t\tAQID,\n\t\t\tBAUG,\n\t\t\tnull\n\t\t),\n\t\tf5=(\n\t\t\tfoo=AQID,\n\t\t\tbar=null,\n\t\t\tnull=BAUG\n\t\t)\n\t)\n)")
			.msgPack("81A16683A3666F6F85A26631A441514944A2663293A441514944A442415547C0A26633C0A2663493A441514944A442415547C0A2663583A3666F6FA441514944A3626172C0C0A442415547A3626172C0C085A26631A441514944A2663293A441514944A442415547C0A26633C0A2663493A441514944A442415547C0A2663583A3666F6FA441514944A3626172C0C0A442415547")
			.msgPackT("81A16683A3666F6F85A26631A441514944A2663293A441514944A442415547C0A26633C0A2663493A441514944A442415547C0A2663583A3666F6FA441514944A3626172C0C0A442415547A3626172C0C085A26631A441514944A2663293A441514944A442415547C0A26633C0A2663493A441514944A442415547C0A2663583A3666F6FA441514944A3626172C0C0A442415547")
			.javaprops("SKIP") // not supported: Java properties does not support null map keys
			.ion("{f:{foo:{f1:\"AQID\",f2:[\"AQID\",\"BAUG\",null],f3:null,f4:[\"AQID\",\"BAUG\",null],f5:{foo:\"AQID\",bar:null,\"<NULL>\":\"BAUG\"}},bar:null,\"<NULL>\":{f1:\"AQID\",f2:[\"AQID\",\"BAUG\",null],f3:null,f4:[\"AQID\",\"BAUG\",null],f5:{foo:\"AQID\",bar:null,\"<NULL>\":\"BAUG\"}}}}")
			.ionBinary("E00100EAEEA78183DEA387BEA0816683666F6F82663182663282663382663482663583626172863C4E554C4C3EDEF18ADEEE8BDEB38C84415149448DBB844151494484424155470F8E0F8FBB844151494484424155470F90DE8E8B8441514944910F928442415547910F92DEB38C84415149448DBB844151494484424155470F8E0F8FBB844151494484424155470F90DE8E8B8441514944910F928442415547")
			.smile("3A290A01FA8066FA82666F6FFA8166314341514944816632F84341514944434241554721F981663321816634F84341514944434241554721F9816635FA4143415149448262617221853C4E554C4C3E4342415547FBFB472148FA42434151494443F84341514944434241554721F9442145F84341514944434241554721F946FA4143415149444721484342415547FBFBFBFB")
			.avro("4F626A0104166176726F2E736368656D61F8097B2274797065223A227265636F7264222C226E616D65223A22427974654172726179426173653634537761705F436F6D626F526F756E6454726970546573745F4265616E576974684279746541727261794265616E4D61704669656C64222C226E616D657370616365223A226F72672E6170616368652E6A756E6561752E6D61727368616C6C2E7472616E73666F726D73222C226669656C6473223A5B7B226E616D65223A2266222C2274797065223A5B226E756C6C222C7B2274797065223A226D6170222C2276616C756573223A5B226E756C6C222C7B2274797065223A227265636F7264222C226E616D65223A22427974654172726179426173653634537761705F436F6D626F526F756E6454726970546573745F42222C226E616D657370616365223A226F72672E6170616368652E6A756E6561752E6D61727368616C6C2E7472616E73666F726D73222C226669656C6473223A5B7B226E616D65223A226631222C2274797065223A5B226E756C6C222C22737472696E67225D7D2C7B226E616D65223A226632222C2274797065223A5B226E756C6C222C7B2274797065223A226172726179222C226974656D73223A5B226E756C6C222C22737472696E67225D7D5D7D2C7B226E616D65223A226633222C2274797065223A226E756C6C227D2C7B226E616D65223A226634222C2274797065223A5B226E756C6C222C7B2274797065223A226172726179222C226974656D73223A5B226E756C6C222C22737472696E67225D7D5D7D2C7B226E616D65223A226635222C2274797065223A5B226E756C6C222C7B2274797065223A226D6170222C2276616C756573223A5B226E756C6C222C22737472696E67225D7D5D7D5D7D5D7D5D7D5D7D166A756E6561752E726F6F740C73696E676C65000102030405060708090A0B0C0D0E0F1002BE02020606666F6F020208415149440206020841514944020842415547000002060208415149440208424155470000020606666F6F02084151494406626172000C3C4E554C4C3E0208424155470006626172000C3C4E554C4C3E020208415149440206020841514944020842415547000002060208415149440208424155470000020606666F6F02084151494406626172000C3C4E554C4C3E02084241554700000102030405060708090A0B0C0D0E0F10")
			.cbor("A16166A363666F6FA562663164415149446266328364415149446442415547F6626633F66266348364415149446442415547F6626635A363666F6F644151494463626172F6F6644241554763626172F6F6A562663164415149446266328364415149446442415547F6626633F66266348364415149446442415547F6626635A363666F6F644151494463626172F6F66442415547")
			.jsonl("{\"f\":{\"foo\":{\"f1\":\"AQID\",\"f2\":[\"AQID\",\"BAUG\",null],\"f3\":null,\"f4\":[\"AQID\",\"BAUG\",null],\"f5\":{\"foo\":\"AQID\",\"bar\":null,null:\"BAUG\"}},\"bar\":null,null:{\"f1\":\"AQID\",\"f2\":[\"AQID\",\"BAUG\",null],\"f3\":null,\"f4\":[\"AQID\",\"BAUG\",null],\"f5\":{\"foo\":\"AQID\",\"bar\":null,null:\"BAUG\"}}}}\n")
			.json5l("{\"f\":{\"foo\":{\"f1\":\"AQID\",\"f2\":[\"AQID\",\"BAUG\",null],\"f3\":null,\"f4\":[\"AQID\",\"BAUG\",null],\"f5\":{\"foo\":\"AQID\",\"bar\":null,null:\"BAUG\"}},\"bar\":null,null:{\"f1\":\"AQID\",\"f2\":[\"AQID\",\"BAUG\",null],\"f3\":null,\"f4\":[\"AQID\",\"BAUG\",null],\"f5\":{\"foo\":\"AQID\",\"bar\":null,null:\"BAUG\"}}}}\n")
			.protobuf("0A2C0A03666F6F12250A0301020312030102031203040506220301020322030405062A0A0A03666F6F1203010203")
			.skipParse("protobuf") // round trip: parse does not restore an equal value
			.ini("f = {foo:{f1:'AQID',f2:['AQID','BAUG',null],f4:['AQID','BAUG',null],f5:{foo:'AQID',bar:null,null:'BAUG'}},bar:null,null:{f1:'AQID',f2:['AQID','BAUG',null],f4:['AQID','BAUG',null],f5:{foo:'AQID',bar:null,null:'BAUG'}}}\n")
			.prototext("SKIP") // not supported: Prototext cannot hold null elements in repeated fields
			.yaml("f: \n  foo: \n    f1: AQID\n    f2: \n      - AQID\n      - BAUG\n      - null\n    f3: null\n    f4: \n      - AQID\n      - BAUG\n      - null\n    f5: \n      foo: AQID\n      bar: null\n      null: BAUG\n  bar: null\n  null: \n    f1: AQID\n    f2: \n      - AQID\n      - BAUG\n      - null\n    f3: null\n    f4: \n      - AQID\n      - BAUG\n      - null\n    f5: \n      foo: AQID\n      bar: null\n      null: BAUG")
			.yamlT("f: \n  foo: \n    f1: AQID\n    f2: \n      - AQID\n      - BAUG\n      - null\n    f3: null\n    f4: \n      - AQID\n      - BAUG\n      - null\n    f5: \n      foo: AQID\n      bar: null\n      null: BAUG\n  bar: null\n  null: \n    f1: AQID\n    f2: \n      - AQID\n      - BAUG\n      - null\n    f3: null\n    f4: \n      - AQID\n      - BAUG\n      - null\n    f5: \n      foo: AQID\n      bar: null\n      null: BAUG")
			.yamlR("f: \n  foo: \n    f1: AQID\n    f2: \n      - AQID\n      - BAUG\n      - null\n    f3: null\n    f4: \n      - AQID\n      - BAUG\n      - null\n    f5: \n      foo: AQID\n      bar: null\n      null: BAUG\n  bar: null\n  null: \n    f1: AQID\n    f2: \n      - AQID\n      - BAUG\n      - null\n    f3: null\n    f4: \n      - AQID\n      - BAUG\n      - null\n    f5: \n      foo: AQID\n      bar: null\n      null: BAUG")
			.toml("_value = {f = {foo = {f1 = \"AQID\", f2 = [\"AQID\", \"BAUG\", \"<NULL>\"], f3 = \"<NULL>\", f4 = [\"AQID\", \"BAUG\", \"<NULL>\"], f5 = {foo = \"AQID\", bar = \"<NULL>\", null = \"BAUG\"}}, bar = \"<NULL>\", null = {f1 = \"AQID\", f2 = [\"AQID\", \"BAUG\", \"<NULL>\"], f3 = \"<NULL>\", f4 = [\"AQID\", \"BAUG\", \"<NULL>\"], f5 = {foo = \"AQID\", bar = \"<NULL>\", null = \"BAUG\"}}}}\n")
			.markdown("| Property | Value |\n|---|---|\n| f | `{foo:{f1:'AQID',f2:['AQID','BAUG',null],f4:['AQID','BAUG',null],f5:{foo:'AQID',bar:null,null:'BAUG'}},bar:null,null:{f1:'AQID',f2:['AQID','BAUG',null],f4:['AQID','BAUG',null],f5:{foo:'AQID',bar:null,null:'BAUG'}}}` |\n")
			.hjson("{\nf: {\n\t\tfoo: {\n\t\t\t\tf1: AQID\nf2: [\n\t\t\t\t\t\t\tAQID\nBAUG\nnull]\nf3: null\nf4: [\n\t\t\t\t\t\t\tAQID\nBAUG\nnull]\nf5: {\n\t\t\t\t\t\tfoo: AQID\nbar: null\nnull: BAUG}}\nbar: null\nnull: {\n\t\t\t\tf1: AQID\nf2: [\n\t\t\t\t\t\t\tAQID\nBAUG\nnull]\nf3: null\nf4: [\n\t\t\t\t\t\t\tAQID\nBAUG\nnull]\nf5: {\n\t\t\t\t\t\tfoo: AQID\nbar: null\nnull: BAUG}}}}")
			.bson("350100000366002D01000003666F6F008B0000000266310005000000415149440004663200200000000230000500000041514944000231000500000042415547000A3200000A66330004663400200000000230000500000041514944000231000500000042415547000A320000036635002900000002666F6F000500000041514944000A62617200023C4E554C4C3E0005000000424155470000000A62617200033C4E554C4C3E008B0000000266310005000000415149440004663200200000000230000500000041514944000231000500000042415547000A3200000A66330004663400200000000230000500000041514944000231000500000042415547000A320000036635002900000002666F6F000500000041514944000A62617200023C4E554C4C3E0005000000424155470000000000")
			.parquet("SKIP") // not supported: Parquet needs a bean at the root
			.csv("f\n{foo:{f1:AQID;f2:[AQID;BAUG;<NULL>];f3:<NULL>;f4:[AQID;BAUG;<NULL>];f5:{foo:AQID;bar:<NULL>;<NULL>:BAUG}};bar:<NULL>;<NULL>:{f1:AQID;f2:[AQID;BAUG;<NULL>];f3:<NULL>;f4:[AQID;BAUG;<NULL>];f5:{foo:AQID;bar:<NULL>;<NULL>:BAUG}}}\n")
			.skipParse("csv") // round trip: parse does not restore an equal value
			.hocon("\nf {\n\n\tfoo = {\n\n\t\t\tf1 = AQID\nf2 = [\n\t\t\t\t\t\tAQID\nBAUG\nnull]\nf3 = null\nf4 = [\n\t\t\t\t\t\tAQID\nBAUG\nnull]\nf5 {\n\n\t\t\t\t\tfoo = AQID\nbar = null\n\"\" = BAUG\n}\n}\nbar = null\n\"\" = {\n\n\t\t\tf1 = AQID\nf2 = [\n\t\t\t\t\t\tAQID\nBAUG\nnull]\nf3 = null\nf4 = [\n\t\t\t\t\t\tAQID\nBAUG\nnull]\nf5 {\n\n\t\t\t\t\tfoo = AQID\nbar = null\n\"\" = BAUG\n}\n}\n}")
			.verify(x -> verify(x).isType(BeanWithByteArrayBeanMapField.class))
			.build()
	};

	static ComboRoundTrip_Tester<?>[] testers() {
		return TESTERS;
	}

	public static class BeanWithByteArrayField {
		public byte[] f;
		public BeanWithByteArrayField init() {
			f = bytes(1,2,3);
			return this;
		}
	}

	public static class BeanWithByteArray2dField {
		public byte[][] f;
		public BeanWithByteArray2dField init() {
			f = new byte[][]{{1,2,3},{4,5,6},null};
			return this;
		}
	}

	public static class BeanWithByteArrayNullField {
		public byte[] f;
		public BeanWithByteArrayNullField init() {
			f = null;
			return this;
		}
	}

	public static class BeanWithByteArrayListField {
		public List<byte[]> f;
		public BeanWithByteArrayListField init() {
			f = l(bytes(1,2,3),bytes(4,5,6),null);
			return this;
		}
	}

	public static class BeanWithByteArrayMapField {
		public Map<String,byte[]> f;
		public BeanWithByteArrayMapField init() {
			f = m("foo",bytes(1,2,3),"bar",null,null,bytes(4,5,6));
			return this;
		}
	}

	public static class BeanWithByteArrayBeanListField {
		public List<B> f;
		public BeanWithByteArrayBeanListField init() {
			f = l(new B().init(),null);
			return this;
		}
	}

	public static class BeanWithByteArrayBeanMapField {
		public Map<String,B> f;
		public BeanWithByteArrayBeanMapField init() {
			f = m("foo",new B().init(),"bar",null,null,new B().init());
			return this;
		}
	}

	public static class B {
		public byte[] f1;
		public byte[][] f2;
		public byte[] f3;
		public List<byte[]> f4;
		public Map<String,byte[]> f5;

		public B init() {
			f1 = bytes(1,2,3);
			f2 = new byte[][]{{1,2,3},{4,5,6},null};
			f3 = null;
			f4 = l(bytes(1,2,3),bytes(4,5,6),null);
			f5 = m("foo",bytes(1,2,3),"bar",null,null,bytes(4,5,6));
			return this;
		}
	}
}
