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
import static org.apache.juneau.commons.utils.CollectionUtils.*;
import static org.apache.juneau.commons.utils.Shorts.*;
import static org.apache.juneau.bct.assertions.Verify.*;

import java.util.*;

import org.apache.juneau.commons.bean.*;
import org.apache.juneau.marshall.*;
import org.apache.juneau.marshall.collections.*;
import org.apache.juneau.marshall.serializer.*;

/**
 * Exhaustive serialization tests DynaBean support.
 */
@SuppressWarnings({
	"java:S2187" // Test methods are inherited from ComboRoundTripTest_Base (@ParameterizedTest + @MethodSource("testers")); this subclass only supplies the tester data.
})
class DynaBean_ComboRoundTripTest extends ComboRoundTripTest_Base {

	private static final Calendar SINGLE_DATE = new GregorianCalendar(TimeZone.getTimeZone("PST"));
	static {
		SINGLE_DATE.setTimeInMillis(0);
		SINGLE_DATE.set(1901, 2, 3, 10, 11, 12);
	}

	private static <T> ComboRoundTrip_Tester.Builder<T> tester(int index, String label, Class<T> type, T bean) {
		return ComboRoundTrip_Tester.create(index, label, type, ()->bean).serializerApply(Serializer.Builder::keepNullProperties);
	}

	private static final ComboRoundTrip_Tester<?>[] TESTERS = {
		tester(1, "BeanWithDynaField", BeanWithDynaField.class, new BeanWithDynaField().init())
			.json5("{f1:1,f2a:'a',f2b:'b',f3:3}")
			.json5T("{f1:1,f2a:'a',f2b:'b',f3:3}")
			.json5R("{\n\tf1: 1,\n\tf2a: 'a',\n\tf2b: 'b',\n\tf3: 3\n}")
			.json("{\"f1\":1,\"f2a\":\"a\",\"f2b\":\"b\",\"f3\":3}")
			.jsonT("{\"f1\":1,\"f2a\":\"a\",\"f2b\":\"b\",\"f3\":3}")
			.jsonR("{\n\t\"f1\": 1,\n\t\"f2a\": \"a\",\n\t\"f2b\": \"b\",\n\t\"f3\": 3\n}")
			.xml("<object><f1>1</f1><f2a>a</f2a><f2b>b</f2b><f3>3</f3></object>")
			.xmlT("<object><f1>1</f1><f2a>a</f2a><f2b>b</f2b><f3>3</f3></object>")
			.xmlR("<object>\n\t<f1>1</f1>\n\t<f2a>a</f2a>\n\t<f2b>b</f2b>\n\t<f3>3</f3>\n</object>\n")
			.xmlNs("<object><f1>1</f1><f2a>a</f2a><f2b>b</f2b><f3>3</f3></object>")
			.html("<table><tr><td>f1</td><td>1</td></tr><tr><td>f2a</td><td>a</td></tr><tr><td>f2b</td><td>b</td></tr><tr><td>f3</td><td>3</td></tr></table>")
			.htmlT("<table><tr><td>f1</td><td>1</td></tr><tr><td>f2a</td><td>a</td></tr><tr><td>f2b</td><td>b</td></tr><tr><td>f3</td><td>3</td></tr></table>")
			.htmlR("<table>\n\t<tr>\n\t\t<td>f1</td>\n\t\t<td>1</td>\n\t</tr>\n\t<tr>\n\t\t<td>f2a</td>\n\t\t<td>a</td>\n\t</tr>\n\t<tr>\n\t\t<td>f2b</td>\n\t\t<td>b</td>\n\t</tr>\n\t<tr>\n\t\t<td>f3</td>\n\t\t<td>3</td>\n\t</tr>\n</table>\n")
			.uon("(f1=1,f2a=a,f2b=b,f3=3)")
			.uonT("(f1=1,f2a=a,f2b=b,f3=3)")
			.uonR("(\n\tf1=1,\n\tf2a=a,\n\tf2b=b,\n\tf3=3\n)")
			.urlEnc("f1=1&f2a=a&f2b=b&f3=3")
			.urlEncT("f1=1&f2a=a&f2b=b&f3=3")
			.urlEncR("f1=1\n&f2a=a\n&f2b=b\n&f3=3")
			.msgPack("84A2663101A3663261A161A3663262A162A2663303")
			.msgPackT("84A2663101A3663261A161A3663262A162A2663303")
			.javaprops("f1=1\nf2a=a\nf2b=b\nf3=3\n")
			.ion("{f1:1,f2a:\"a\",f2b:\"b\",f3:3}")
			.ionBinary("E00100EAEE958183DE9187BE8E8266318366326183663262826633DC8A21018B81618C81628D2103")
			.smile("3A290A01FA816631C2826632614061826632624062816633C6FB")
			.avro("4F626A0104166176726F2E736368656D61F2037B2274797065223A227265636F7264222C226E616D65223A2244796E614265616E5F436F6D626F526F756E6454726970546573745F4265616E5769746844796E614669656C64222C226E616D657370616365223A226F72672E6170616368652E6A756E656175222C226669656C6473223A5B7B226E616D65223A226631222C2274797065223A22696E74227D2C7B226E616D65223A22663261222C2274797065223A5B226E756C6C222C22737472696E67225D7D2C7B226E616D65223A22663262222C2274797065223A5B226E756C6C222C22737472696E67225D7D2C7B226E616D65223A226633222C2274797065223A22696E74227D5D7D166A756E6561752E726F6F740C73696E676C65000102030405060708090A0B0C0D0E0F10021002020261020262060102030405060708090A0B0C0D0E0F10")
			.cbor("A46266310163663261616163663262616262663303")
			.jsonl("{\"f1\":1,\"f2a\":\"a\",\"f2b\":\"b\",\"f3\":3}\n")
			.json5l("{\"f1\":1,\"f2a\":\"a\",\"f2b\":\"b\",\"f3\":3}\n")
			.protobuf("10011803")
			.ini("f1 = 1\nf2a = a\nf2b = b\nf3 = 3\n")
			.prototext("f1: 1\nf2a: \"a\"\nf2b: \"b\"\nf3: 3\n")
			.yaml("f1: 1\nf2a: a\nf2b: b\nf3: 3")
			.yamlT("f1: 1\nf2a: a\nf2b: b\nf3: 3")
			.yamlR("f1: 1\nf2a: a\nf2b: b\nf3: 3")
			.toml("_value = {f1 = 1, \"*\" = \"a\", \"*\" = \"b\", f3 = 3}\n")
			.skipParse("toml") // round trip: parse does not restore an equal value
			.markdown("| Property | Value |\n|---|---|\n| f2a | a |\n| f2b | b |\n| f1 | 1 |\n| f3 | 3 |\n")
			.hjson("{\nf1: 1\nf2a: a\nf2b: b\nf3: 3}")
			.bson("2B000000106631000100000002663261000200000061000266326200020000006200106633000300000000")
			.parquet("504152311500150C150C2C150215001506150600000200000003001500151415142C15021500150615060000020000000301010000001500151415142C15021500150615060000020000000301030000001502194C4804726F6F74150600150C250218012A250000150225021802663125220015022502180266332522001602191C193C26081C150C19250006192804726F6F74012A15001602160C162E2608000026361C150219250006192804726F6F74026631150016021614163626360000266C1C150219250006192804726F6F740266331500160216141636266C0000163416022608169A0100280D417061636865204A756E65617500A900000050415231")
			.csv("*,f1,f3,_type\n<NULL>,1,3,\n")
			.hocon("\nf1 = 1\nf2a = a\nf2b = b\nf3 = 3")
			.verify(x -> verify(x).isType(BeanWithDynaField.class))
			.build(),
		tester(2, "BeanWithDynaMethods", BeanWithDynaMethods.class, new BeanWithDynaMethods().init())
			.json5("{f1:1,f2a:'a',f2b:'b',f3:3}")
			.json5T("{f1:1,f2a:'a',f2b:'b',f3:3}")
			.json5R("{\n\tf1: 1,\n\tf2a: 'a',\n\tf2b: 'b',\n\tf3: 3\n}")
			.json("{\"f1\":1,\"f2a\":\"a\",\"f2b\":\"b\",\"f3\":3}")
			.jsonT("{\"f1\":1,\"f2a\":\"a\",\"f2b\":\"b\",\"f3\":3}")
			.jsonR("{\n\t\"f1\": 1,\n\t\"f2a\": \"a\",\n\t\"f2b\": \"b\",\n\t\"f3\": 3\n}")
			.xml("<object><f1>1</f1><f2a>a</f2a><f2b>b</f2b><f3>3</f3></object>")
			.xmlT("<object><f1>1</f1><f2a>a</f2a><f2b>b</f2b><f3>3</f3></object>")
			.xmlR("<object>\n\t<f1>1</f1>\n\t<f2a>a</f2a>\n\t<f2b>b</f2b>\n\t<f3>3</f3>\n</object>\n")
			.xmlNs("<object><f1>1</f1><f2a>a</f2a><f2b>b</f2b><f3>3</f3></object>")
			.html("<table><tr><td>f1</td><td>1</td></tr><tr><td>f2a</td><td>a</td></tr><tr><td>f2b</td><td>b</td></tr><tr><td>f3</td><td>3</td></tr></table>")
			.htmlT("<table><tr><td>f1</td><td>1</td></tr><tr><td>f2a</td><td>a</td></tr><tr><td>f2b</td><td>b</td></tr><tr><td>f3</td><td>3</td></tr></table>")
			.htmlR("<table>\n\t<tr>\n\t\t<td>f1</td>\n\t\t<td>1</td>\n\t</tr>\n\t<tr>\n\t\t<td>f2a</td>\n\t\t<td>a</td>\n\t</tr>\n\t<tr>\n\t\t<td>f2b</td>\n\t\t<td>b</td>\n\t</tr>\n\t<tr>\n\t\t<td>f3</td>\n\t\t<td>3</td>\n\t</tr>\n</table>\n")
			.uon("(f1=1,f2a=a,f2b=b,f3=3)")
			.uonT("(f1=1,f2a=a,f2b=b,f3=3)")
			.uonR("(\n\tf1=1,\n\tf2a=a,\n\tf2b=b,\n\tf3=3\n)")
			.urlEnc("f1=1&f2a=a&f2b=b&f3=3")
			.urlEncT("f1=1&f2a=a&f2b=b&f3=3")
			.urlEncR("f1=1\n&f2a=a\n&f2b=b\n&f3=3")
			.msgPack("84A2663101A3663261A161A3663262A162A2663303")
			.msgPackT("84A2663101A3663261A161A3663262A162A2663303")
			.javaprops("f1=1\nf2a=a\nf2b=b\nf3=3\n")
			.ion("{f1:1,f2a:\"a\",f2b:\"b\",f3:3}")
			.ionBinary("E00100EAEE958183DE9187BE8E8266318366326183663262826633DC8A21018B81618C81628D2103")
			.smile("3A290A01FA816631C2826632614061826632624062816633C6FB")
			.avro("4F626A0104166176726F2E736368656D61F6037B2274797065223A227265636F7264222C226E616D65223A2244796E614265616E5F436F6D626F526F756E6454726970546573745F4265616E5769746844796E614D6574686F6473222C226E616D657370616365223A226F72672E6170616368652E6A756E656175222C226669656C6473223A5B7B226E616D65223A226631222C2274797065223A22696E74227D2C7B226E616D65223A22663261222C2274797065223A5B226E756C6C222C22737472696E67225D7D2C7B226E616D65223A22663262222C2274797065223A5B226E756C6C222C22737472696E67225D7D2C7B226E616D65223A226633222C2274797065223A22696E74227D5D7D166A756E6561752E726F6F740C73696E676C65000102030405060708090A0B0C0D0E0F10021002020261020262060102030405060708090A0B0C0D0E0F10")
			.cbor("A46266310163663261616163663262616262663303")
			.jsonl("{\"f1\":1,\"f2a\":\"a\",\"f2b\":\"b\",\"f3\":3}\n")
			.json5l("{\"f1\":1,\"f2a\":\"a\",\"f2b\":\"b\",\"f3\":3}\n")
			.protobuf("10011803")
			.skipParse("protobuf") // round trip: dynamic bean properties are not part of the schema
			.ini("f1 = 1\nf2a = a\nf2b = b\nf3 = 3\n")
			.prototext("f1: 1\nf2a: \"a\"\nf2b: \"b\"\nf3: 3\n")
			.yaml("f1: 1\nf2a: a\nf2b: b\nf3: 3")
			.yamlT("f1: 1\nf2a: a\nf2b: b\nf3: 3")
			.yamlR("f1: 1\nf2a: a\nf2b: b\nf3: 3")
			.toml("_value = {f1 = 1, \"*\" = \"a\", \"*\" = \"b\", f3 = 3}\n")
			.skipParse("toml") // round trip: parse does not restore an equal value
			.markdown("| Property | Value |\n|---|---|\n| f2a | a |\n| f2b | b |\n| f1 | 1 |\n| f3 | 3 |\n")
			.hjson("{\nf1: 1\nf2a: a\nf2b: b\nf3: 3}")
			.bson("2B000000106631000100000002663261000200000061000266326200020000006200106633000300000000")
			.parquet("504152311500150C150C2C150215001506150600000200000003001500151415142C15021500150615060000020000000301010000001500151415142C15021500150615060000020000000301030000001502194C4804726F6F74150600150C250218012A250000150225021802663125220015022502180266332522001602191C193C26081C150C19250006192804726F6F74012A15001602160C162E2608000026361C150219250006192804726F6F74026631150016021614163626360000266C1C150219250006192804726F6F740266331500160216141636266C0000163416022608169A0100280D417061636865204A756E65617500A900000050415231")
			.csv("*,f1,f3,_type\n<NULL>,1,3,\n")
			.hocon("\nf1 = 1\nf2a = a\nf2b = b\nf3 = 3")
			.verify(x -> verify(x).isType(BeanWithDynaMethods.class))
			.verify(x -> x.setterCalled ? null : "Setter not called")
			.build(),
		tester(3, "BeanWithDynaGetterOnly", BeanWithDynaGetterOnly.class, new BeanWithDynaGetterOnly().init())
			.json5("{f1:1,f2a:'a',f2b:'b',f3:3}")
			.json5T("{f1:1,f2a:'a',f2b:'b',f3:3}")
			.json5R("{\n\tf1: 1,\n\tf2a: 'a',\n\tf2b: 'b',\n\tf3: 3\n}")
			.json("{\"f1\":1,\"f2a\":\"a\",\"f2b\":\"b\",\"f3\":3}")
			.jsonT("{\"f1\":1,\"f2a\":\"a\",\"f2b\":\"b\",\"f3\":3}")
			.jsonR("{\n\t\"f1\": 1,\n\t\"f2a\": \"a\",\n\t\"f2b\": \"b\",\n\t\"f3\": 3\n}")
			.xml("<object><f1>1</f1><f2a>a</f2a><f2b>b</f2b><f3>3</f3></object>")
			.xmlT("<object><f1>1</f1><f2a>a</f2a><f2b>b</f2b><f3>3</f3></object>")
			.xmlR("<object>\n\t<f1>1</f1>\n\t<f2a>a</f2a>\n\t<f2b>b</f2b>\n\t<f3>3</f3>\n</object>\n")
			.xmlNs("<object><f1>1</f1><f2a>a</f2a><f2b>b</f2b><f3>3</f3></object>")
			.html("<table><tr><td>f1</td><td>1</td></tr><tr><td>f2a</td><td>a</td></tr><tr><td>f2b</td><td>b</td></tr><tr><td>f3</td><td>3</td></tr></table>")
			.htmlT("<table><tr><td>f1</td><td>1</td></tr><tr><td>f2a</td><td>a</td></tr><tr><td>f2b</td><td>b</td></tr><tr><td>f3</td><td>3</td></tr></table>")
			.htmlR("<table>\n\t<tr>\n\t\t<td>f1</td>\n\t\t<td>1</td>\n\t</tr>\n\t<tr>\n\t\t<td>f2a</td>\n\t\t<td>a</td>\n\t</tr>\n\t<tr>\n\t\t<td>f2b</td>\n\t\t<td>b</td>\n\t</tr>\n\t<tr>\n\t\t<td>f3</td>\n\t\t<td>3</td>\n\t</tr>\n</table>\n")
			.uon("(f1=1,f2a=a,f2b=b,f3=3)")
			.uonT("(f1=1,f2a=a,f2b=b,f3=3)")
			.uonR("(\n\tf1=1,\n\tf2a=a,\n\tf2b=b,\n\tf3=3\n)")
			.urlEnc("f1=1&f2a=a&f2b=b&f3=3")
			.urlEncT("f1=1&f2a=a&f2b=b&f3=3")
			.urlEncR("f1=1\n&f2a=a\n&f2b=b\n&f3=3")
			.msgPack("84A2663101A3663261A161A3663262A162A2663303")
			.msgPackT("84A2663101A3663261A161A3663262A162A2663303")
			.javaprops("f1=1\nf2a=a\nf2b=b\nf3=3\n")
			.ion("{f1:1,f2a:\"a\",f2b:\"b\",f3:3}")
			.ionBinary("E00100EAEE958183DE9187BE8E8266318366326183663262826633DC8A21018B81618C81628D2103")
			.smile("3A290A01FA816631C2826632614061826632624062816633C6FB")
			.avro("4F626A0104166176726F2E736368656D61FC037B2274797065223A227265636F7264222C226E616D65223A2244796E614265616E5F436F6D626F526F756E6454726970546573745F4265616E5769746844796E614765747465724F6E6C79222C226E616D657370616365223A226F72672E6170616368652E6A756E656175222C226669656C6473223A5B7B226E616D65223A226631222C2274797065223A22696E74227D2C7B226E616D65223A22663261222C2274797065223A5B226E756C6C222C22737472696E67225D7D2C7B226E616D65223A22663262222C2274797065223A5B226E756C6C222C22737472696E67225D7D2C7B226E616D65223A226633222C2274797065223A22696E74227D5D7D166A756E6561752E726F6F740C73696E676C65000102030405060708090A0B0C0D0E0F10021002020261020262060102030405060708090A0B0C0D0E0F10")
			.cbor("A46266310163663261616163663262616262663303")
			.jsonl("{\"f1\":1,\"f2a\":\"a\",\"f2b\":\"b\",\"f3\":3}\n")
			.json5l("{\"f1\":1,\"f2a\":\"a\",\"f2b\":\"b\",\"f3\":3}\n")
			.protobuf("10011803")
			.ini("f1 = 1\nf2a = a\nf2b = b\nf3 = 3\n")
			.prototext("f1: 1\nf2a: \"a\"\nf2b: \"b\"\nf3: 3\n")
			.yaml("f1: 1\nf2a: a\nf2b: b\nf3: 3")
			.yamlT("f1: 1\nf2a: a\nf2b: b\nf3: 3")
			.yamlR("f1: 1\nf2a: a\nf2b: b\nf3: 3")
			.toml("_value = {f1 = 1, \"*\" = \"a\", \"*\" = \"b\", f3 = 3}\n")
			.skipParse("toml") // round trip: parse does not restore an equal value
			.markdown("| Property | Value |\n|---|---|\n| f2a | a |\n| f2b | b |\n| f1 | 1 |\n| f3 | 3 |\n")
			.hjson("{\nf1: 1\nf2a: a\nf2b: b\nf3: 3}")
			.bson("2B000000106631000100000002663261000200000061000266326200020000006200106633000300000000")
			.parquet("504152311500150C150C2C150215001506150600000200000003001500151415142C15021500150615060000020000000301010000001500151415142C15021500150615060000020000000301030000001502194C4804726F6F74150600150C250218012A250000150225021802663125220015022502180266332522001602191C193C26081C150C19250006192804726F6F74012A15001602160C162E2608000026361C150219250006192804726F6F74026631150016021614163626360000266C1C150219250006192804726F6F740266331500160216141636266C0000163416022608169A0100280D417061636865204A756E65617500A900000050415231")
			.csv("*,f1,f3,_type\n<NULL>,1,3,\n")
			.hocon("\nf1 = 1\nf2a = a\nf2b = b\nf3 = 3")
			.verify(x -> verify(x).isType(BeanWithDynaGetterOnly.class))
			.build(),
		tester(4, "BeanWithDynaFieldSwapped", BeanWithDynaFieldSwapped.class, new BeanWithDynaFieldSwapped().init())
			.serializerApply(b -> b.calendarFormat(CalendarFormat.ISO_INSTANT))
			.parserApply(b -> b.calendarFormat(CalendarFormat.ISO_INSTANT))
			.json5("{f1a:'1901-03-03T18:11:12Z'}")
			.json5T("{f1a:'1901-03-03T18:11:12Z'}")
			.json5R("{\n\tf1a: '1901-03-03T18:11:12Z'\n}")
			.json("{\"f1a\":\"1901-03-03T18:11:12Z\"}")
			.jsonT("{\"f1a\":\"1901-03-03T18:11:12Z\"}")
			.jsonR("{\n\t\"f1a\": \"1901-03-03T18:11:12Z\"\n}")
			.xml("<object><f1a>1901-03-03T18:11:12Z</f1a></object>")
			.xmlT("<object><f1a>1901-03-03T18:11:12Z</f1a></object>")
			.xmlR("<object>\n\t<f1a>1901-03-03T18:11:12Z</f1a>\n</object>\n")
			.xmlNs("<object><f1a>1901-03-03T18:11:12Z</f1a></object>")
			.html("<table><tr><td>f1a</td><td>1901-03-03T18:11:12Z</td></tr></table>")
			.htmlT("<table><tr><td>f1a</td><td>1901-03-03T18:11:12Z</td></tr></table>")
			.htmlR("<table>\n\t<tr>\n\t\t<td>f1a</td>\n\t\t<td>1901-03-03T18:11:12Z</td>\n\t</tr>\n</table>\n")
			.uon("(f1a=1901-03-03T18:11:12Z)")
			.uonT("(f1a=1901-03-03T18:11:12Z)")
			.uonR("(\n\tf1a=1901-03-03T18:11:12Z\n)")
			.urlEnc("f1a=1901-03-03T18:11:12Z")
			.urlEncT("f1a=1901-03-03T18:11:12Z")
			.urlEncR("f1a=1901-03-03T18:11:12Z")
			.msgPack("81A3663161B4313930312D30332D30335431383A31313A31325A")
			.msgPackT("81A3663161B4313930312D30332D30335431383A31313A31325A")
			.javaprops("f1a=1901-03-03T18:11:12Z\n")
			.ion("{f1a:\"1901-03-03T18:11:12Z\"}")
			.ionBinary("E00100EAE98183D687B483663161DE978A8E94313930312D30332D30335431383A31313A31325A")
			.smile("3A290A01FA8266316153313930312D30332D30335431383A31313A31325AFB")
			.avro("4F626A0104166176726F2E736368656D61C4027B2274797065223A227265636F7264222C226E616D65223A2244796E614265616E5F436F6D626F526F756E6454726970546573745F4265616E5769746844796E614669656C6453776170706564222C226E616D657370616365223A226F72672E6170616368652E6A756E656175222C226669656C6473223A5B7B226E616D65223A22663161222C2274797065223A5B226E756C6C222C22737472696E67225D7D5D7D166A756E6561752E726F6F740C73696E676C65000102030405060708090A0B0C0D0E0F10022C0228313930312D30332D30335431383A31313A31325A0102030405060708090A0B0C0D0E0F10")
			.cbor("A16366316174313930312D30332D30335431383A31313A31325A")
			.jsonl("{\"f1a\":\"1901-03-03T18:11:12Z\"}\n")
			.json5l("{\"f1a\":\"1901-03-03T18:11:12Z\"}\n")
			.protobuf("")
			.skipParse("protobuf") // round trip: dynamic bean properties are not part of the schema
			.ini("f1a = 1901-03-03T18:11:12Z\n")
			.prototext("f1a: \"1901-03-03T18:11:12Z\"\n")
			.yaml("f1a: \"1901-03-03T18:11:12Z\"")
			.yamlT("f1a: \"1901-03-03T18:11:12Z\"")
			.yamlR("f1a: \"1901-03-03T18:11:12Z\"")
			.toml("_value = {\"*\" = \"1901-03-03T18:11:12Z\"}\n")
			.skipParse("toml") // round trip: parse does not restore the expected type
			.markdown("| Property | Value |\n|---|---|\n| f1a | 1901-03-03T18:11:12Z |\n")
			.hjson("{\nf1a: \"1901-03-03T18:11:12Z\"}")
			.bson("23000000026631610015000000313930312D30332D30335431383A31313A31325A0000")
			.parquet("504152311500150C150C2C150215001506150600000200000003001502192C4804726F6F74150200150C250218012A2500001602191C191C26081C150C19250006192804726F6F74012A15001602160C162E26080000160C16022608162E00280D417061636865204A756E656175005400000050415231")
			.skipParse("parquet") // round trip: parse does not restore the expected type
			.csv("*,_type\n<NULL>,\n")
			.skipParse("csv") // round trip: CSV does not write the dynamic properties of a bean, so the swapped value is lost
			.hocon("\nf1a = \"1901-03-03T18:11:12Z\"")
			.verify(x -> verify(x).isType(BeanWithDynaFieldSwapped.class))
			.verify(x -> verify(x.f1.get("f1a")).isType(Calendar.class))
			.build(),
		tester(5, "BeanWithDynaFieldStringList", BeanWithDynaFieldStringList.class, new BeanWithDynaFieldStringList().init())
			.json5("{f1a:['foo','bar']}")
			.json5T("{f1a:['foo','bar']}")
			.json5R("{\n\tf1a: [\n\t\t'foo',\n\t\t'bar'\n\t]\n}")
			.json("{\"f1a\":[\"foo\",\"bar\"]}")
			.jsonT("{\"f1a\":[\"foo\",\"bar\"]}")
			.jsonR("{\n\t\"f1a\": [\n\t\t\"foo\",\n\t\t\"bar\"\n\t]\n}")
			.xml("<object><f1a><string>foo</string><string>bar</string></f1a></object>")
			.xmlT("<object><f1a><string>foo</string><string>bar</string></f1a></object>")
			.xmlR("<object>\n\t<f1a>\n\t\t<string>foo</string>\n\t\t<string>bar</string>\n\t</f1a>\n</object>\n")
			.xmlNs("<object><f1a><string>foo</string><string>bar</string></f1a></object>")
			.html("<table><tr><td>f1a</td><td><ul><li>foo</li><li>bar</li></ul></td></tr></table>")
			.htmlT("<table><tr><td>f1a</td><td><ul><li>foo</li><li>bar</li></ul></td></tr></table>")
			.htmlR("<table>\n\t<tr>\n\t\t<td>f1a</td>\n\t\t<td>\n\t\t\t<ul>\n\t\t\t\t<li>foo</li>\n\t\t\t\t<li>bar</li>\n\t\t\t</ul>\n\t\t</td>\n\t</tr>\n</table>\n")
			.uon("(f1a=@(foo,bar))")
			.uonT("(f1a=@(foo,bar))")
			.uonR("(\n\tf1a=@(\n\t\tfoo,\n\t\tbar\n\t)\n)")
			.urlEnc("f1a=@(foo,bar)")
			.urlEncT("f1a=@(foo,bar)")
			.urlEncR("f1a=@(\n\tfoo,\n\tbar\n)")
			.msgPack("81A366316192A3666F6FA3626172")
			.msgPackT("81A366316192A3666F6FA3626172")
			.javaprops("f1a[0]=foo\nf1a[1]=bar\n")
			.ion("{f1a:[\"foo\",\"bar\"]}")
			.ionBinary("E00100EAE98183D687B483663161DA8AB883666F6F83626172")
			.smile("3A290A01FA82663161F842666F6F42626172F9FB")
			.avro("4F626A0104166176726F2E736368656D618E037B2274797065223A227265636F7264222C226E616D65223A2244796E614265616E5F436F6D626F526F756E6454726970546573745F4265616E5769746844796E614669656C64537472696E674C697374222C226E616D657370616365223A226F72672E6170616368652E6A756E656175222C226669656C6473223A5B7B226E616D65223A22663161222C2274797065223A5B226E756C6C222C7B2274797065223A226172726179222C226974656D73223A5B226E756C6C222C22737472696E67225D7D5D7D5D7D166A756E6561752E726F6F740C73696E676C65000102030405060708090A0B0C0D0E0F10021A02040206666F6F0206626172000102030405060708090A0B0C0D0E0F10")
			.cbor("A1636631618263666F6F63626172")
			.jsonl("{\"f1a\":[\"foo\",\"bar\"]}\n")
			.json5l("{\"f1a\":[\"foo\",\"bar\"]}\n")
			.protobuf("")
			.ini("f1a = ['foo','bar']\n")
			.prototext("f1a: [\"foo\", \"bar\"]\n")
			.yaml("f1a: \n  - foo\n  - bar")
			.yamlT("f1a: \n  - foo\n  - bar")
			.yamlR("f1a: \n  - foo\n  - bar")
			.toml("_value = {\"*\" = [\"foo\", \"bar\"]}\n")
			.markdown("| Property | Value |\n|---|---|\n| f1a | `['foo','bar']` |\n")
			.hjson("{\nf1a: [\n\t\t\tfoo\nbar]}")
			.bson("2500000004663161001B00000002300004000000666F6F0002310004000000626172000000")
			.parquet("504152311500151A151A2C15021500150615060000020000000300030000000300001502194C4804726F6F74150200350218012A1502150600350418046C697374150200150C25021807656C656D656E742500001602191C191C26081C150C19250006194804726F6F74012A046C69737407656C656D656E7415001602161A163C26080000161A16022608163C00280D417061636865204A756E656175007C00000050415231")
			.csv("*,_type\n<NULL>,\n")
			.hocon("\nf1a = [\n\t\tfoo\nbar]")
			.verify(x -> verify(x).isType(BeanWithDynaFieldStringList.class))
			.build(),
		tester(6, "BeanWithDynaMethodsAndExtraKeys", BeanWithDynaMethodsAndExtraKeys.class, new BeanWithDynaMethodsAndExtraKeys().init())
			.json5("{f1:1,f2a:'a',f2b:'b',f3:3}")
			.json5T("{f1:1,f2a:'a',f2b:'b',f3:3}")
			.json5R("{\n\tf1: 1,\n\tf2a: 'a',\n\tf2b: 'b',\n\tf3: 3\n}")
			.json("{\"f1\":1,\"f2a\":\"a\",\"f2b\":\"b\",\"f3\":3}")
			.jsonT("{\"f1\":1,\"f2a\":\"a\",\"f2b\":\"b\",\"f3\":3}")
			.jsonR("{\n\t\"f1\": 1,\n\t\"f2a\": \"a\",\n\t\"f2b\": \"b\",\n\t\"f3\": 3\n}")
			.xml("<object><f1>1</f1><f2a>a</f2a><f2b>b</f2b><f3>3</f3></object>")
			.xmlT("<object><f1>1</f1><f2a>a</f2a><f2b>b</f2b><f3>3</f3></object>")
			.xmlR("<object>\n\t<f1>1</f1>\n\t<f2a>a</f2a>\n\t<f2b>b</f2b>\n\t<f3>3</f3>\n</object>\n")
			.xmlNs("<object><f1>1</f1><f2a>a</f2a><f2b>b</f2b><f3>3</f3></object>")
			.html("<table><tr><td>f1</td><td>1</td></tr><tr><td>f2a</td><td>a</td></tr><tr><td>f2b</td><td>b</td></tr><tr><td>f3</td><td>3</td></tr></table>")
			.htmlT("<table><tr><td>f1</td><td>1</td></tr><tr><td>f2a</td><td>a</td></tr><tr><td>f2b</td><td>b</td></tr><tr><td>f3</td><td>3</td></tr></table>")
			.htmlR("<table>\n\t<tr>\n\t\t<td>f1</td>\n\t\t<td>1</td>\n\t</tr>\n\t<tr>\n\t\t<td>f2a</td>\n\t\t<td>a</td>\n\t</tr>\n\t<tr>\n\t\t<td>f2b</td>\n\t\t<td>b</td>\n\t</tr>\n\t<tr>\n\t\t<td>f3</td>\n\t\t<td>3</td>\n\t</tr>\n</table>\n")
			.uon("(f1=1,f2a=a,f2b=b,f3=3)")
			.uonT("(f1=1,f2a=a,f2b=b,f3=3)")
			.uonR("(\n\tf1=1,\n\tf2a=a,\n\tf2b=b,\n\tf3=3\n)")
			.urlEnc("f1=1&f2a=a&f2b=b&f3=3")
			.urlEncT("f1=1&f2a=a&f2b=b&f3=3")
			.urlEncR("f1=1\n&f2a=a\n&f2b=b\n&f3=3")
			.msgPack("84A2663101A3663261A161A3663262A162A2663303")
			.msgPackT("84A2663101A3663261A161A3663262A162A2663303")
			.javaprops("f1=1\nf2a=a\nf2b=b\nf3=3\n")
			.ion("{f1:1,f2a:\"a\",f2b:\"b\",f3:3}")
			.ionBinary("E00100EAEE958183DE9187BE8E8266318366326183663262826633DC8A21018B81618C81628D2103")
			.smile("3A290A01FA816631C2826632614061826632624062816633C6FB")
			.avro("4F626A0104166176726F2E736368656D618E047B2274797065223A227265636F7264222C226E616D65223A2244796E614265616E5F436F6D626F526F756E6454726970546573745F4265616E5769746844796E614D6574686F6473416E6445787472614B657973222C226E616D657370616365223A226F72672E6170616368652E6A756E656175222C226669656C6473223A5B7B226E616D65223A226631222C2274797065223A22696E74227D2C7B226E616D65223A22663261222C2274797065223A5B226E756C6C222C22737472696E67225D7D2C7B226E616D65223A22663262222C2274797065223A5B226E756C6C222C22737472696E67225D7D2C7B226E616D65223A226633222C2274797065223A22696E74227D5D7D166A756E6561752E726F6F740C73696E676C65000102030405060708090A0B0C0D0E0F10021002020261020262060102030405060708090A0B0C0D0E0F10")
			.cbor("A46266310163663261616163663262616262663303")
			.jsonl("{\"f1\":1,\"f2a\":\"a\",\"f2b\":\"b\",\"f3\":3}\n")
			.json5l("{\"f1\":1,\"f2a\":\"a\",\"f2b\":\"b\",\"f3\":3}\n")
			.protobuf("10011803")
			.skipParse("protobuf") // round trip: dynamic bean properties are not part of the schema
			.ini("f1 = 1\nf2a = a\nf2b = b\nf3 = 3\n")
			.prototext("f1: 1\nf2a: \"a\"\nf2b: \"b\"\nf3: 3\n")
			.yaml("f1: 1\nf2a: a\nf2b: b\nf3: 3")
			.yamlT("f1: 1\nf2a: a\nf2b: b\nf3: 3")
			.yamlR("f1: 1\nf2a: a\nf2b: b\nf3: 3")
			.toml("_value = {f1 = 1, \"*\" = \"a\", \"*\" = \"b\", f3 = 3}\n")
			.skipParse("toml") // round trip: parse does not restore an equal value
			.markdown("| Property | Value |\n|---|---|\n| f2a | a |\n| f2b | b |\n| f1 | 1 |\n| f3 | 3 |\n")
			.hjson("{\nf1: 1\nf2a: a\nf2b: b\nf3: 3}")
			.bson("2B000000106631000100000002663261000200000061000266326200020000006200106633000300000000")
			.parquet("504152311500150C150C2C150215001506150600000200000003001500151415142C15021500150615060000020000000301010000001500151415142C15021500150615060000020000000301030000001502194C4804726F6F74150600150C250218012A250000150225021802663125220015022502180266332522001602191C193C26081C150C19250006192804726F6F74012A15001602160C162E2608000026361C150219250006192804726F6F74026631150016021614163626360000266C1C150219250006192804726F6F740266331500160216141636266C0000163416022608169A0100280D417061636865204A756E65617500A900000050415231")
			.csv("*,f1,f3,_type\n<NULL>,1,3,\n")
			.hocon("\nf1 = 1\nf2a = a\nf2b = b\nf3 = 3")
			.verify(x -> verify(x).isType(BeanWithDynaMethodsAndExtraKeys.class))
			.verify(x -> x.setterCalled, "Setter not called")
			.build()
	};

	static ComboRoundTrip_Tester<?>[] testers() {
		return TESTERS;
	}

	@Marshalled
	public static class BeanWithDynaField {
		public int f1;
		@BeanProp(name="*")
		public Map<String,Object> f2 = map();
		public int f3;

		public BeanWithDynaField init() {
			this.f1 = 1;
			this.f2 = JsonMap.of("f2a", "a", "f2b", "b");
			this.f3 = 3;
			return this;
		}
	}

	@Marshalled
	public static class BeanWithDynaMethods {

		private Map<String,Object> f2 = map();
		private boolean setterCalled;

		private int f1;
		public int getF1() { return f1; }
		public void setF1(int v) { f1 = v; }

		private int f3;
		public int getF3() { return f3; }
		public void setF3(int v) { f3 = v; }

		@BeanProp(name="*")
		public Map<String,Object> xxx() {
			return f2;
		}

		@BeanProp(name="*")
		public void setYYY(String name, Object o) {
			setterCalled = true;
			this.f2.put(name, o);
		}

		public BeanWithDynaMethods init() {
			this.f1 = 1;
			this.f2 = JsonMap.of("f2a", "a", "f2b", "b");
			this.f3 = 3;
			return this;
		}
	}

	@Marshalled
	public static class BeanWithDynaMethodsAndExtraKeys {

		private Map<String,Object> f2 = map();
		private boolean setterCalled;

		private int f1;
		public int getF1() { return f1; }
		public void setF1(int v) { f1 = v; }

		private int f3;
		public int getF3() { return f3; }
		public void setF3(int v) { f3 = v; }

		@BeanProp(name="*")
		public Object get(String name) {
			return f2.get(name);
		}

		@BeanProp(name="*")
		public void set(String name, Object o) {
			setterCalled = true;
			this.f2.put(name, o);
		}

		@BeanProp(name="*")
		public Collection<String> getExtraKeys() {
			return f2.keySet();
		}

		public BeanWithDynaMethodsAndExtraKeys init() {
			this.f1 = 1;
			this.f2 = JsonMap.of("f2a", "a", "f2b", "b");
			this.f3 = 3;
			return this;
		}
	}

	@Marshalled
	public static class BeanWithDynaGetterOnly {

		private Map<String,Object> f2 = map();

		private int f1;
		public int getF1() { return f1; }
		public void setF1(int v) { f1 = v; }

		private int f3;
		public int getF3() { return f3; }
		public void setF3(int v) { f3 = v; }

		@BeanProp(name="*")
		public Map<String,Object> xxx() {
			return f2;
		}

		public BeanWithDynaGetterOnly init() {
			f1 = 1;
			f2 = JsonMap.of("f2a", "a", "f2b", "b");
			f3 = 3;
			return this;
		}
	}

	@Marshalled
	public static class BeanWithDynaFieldSwapped {
		@BeanProp(name="*")
		public Map<String,Calendar> f1 = map();

		public BeanWithDynaFieldSwapped init() {
			f1.put("f1a", SINGLE_DATE);
			return this;
		}
	}

	@Marshalled
	public static class BeanWithDynaFieldStringList {
		@BeanProp(name="*")
		public Map<String,List<String>> f1 = map();

		public BeanWithDynaFieldStringList init() {
			f1.put("f1a", l(a("foo","bar")));
			return this;
		}
	}
}
