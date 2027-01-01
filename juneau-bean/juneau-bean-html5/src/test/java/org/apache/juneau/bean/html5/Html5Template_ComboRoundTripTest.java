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
package org.apache.juneau.bean.html5;

import static org.apache.juneau.bean.html5.HtmlDsl.*;
import static org.apache.juneau.bct.assertions.Verify.*;

import java.lang.reflect.*;

import org.apache.juneau.*;
import org.apache.juneau.marshall.*;

/**
 * Tests serialization of HTML5 templates.
 */
@SuppressWarnings({
	"java:S1172" // Unused parameters in tests are intentional
})
class Html5Template_ComboRoundTripTest extends ComboRoundTripTest_Base {

	private static <T> ComboRoundTrip_Tester.Builder<T> tester(int index, String label, Type type, T bean) {
		return ComboRoundTrip_Tester.create(index, label, type, ()->bean);
	}

	private static final ComboRoundTrip_Tester<?>[] TESTERS = {
		tester(1, "FormTemplate-1", FormTemplate.class, new FormTemplate("http://myaction", 123, true))
			.json5("{a:{action:'http://myaction'},c:[{_type:'input',a:{type:'text',name:'v1',value:123}},{_type:'input',a:{type:'text',name:'v2',value:true}}]}")
			.json5T("{a:{action:'http://myaction'},c:[{t:'input',a:{type:'text',name:'v1',value:123}},{t:'input',a:{type:'text',name:'v2',value:true}}]}")
			.json5R("{\n\ta: {\n\t\taction: 'http://myaction'\n\t},\n\tc: [\n\t\t{\n\t\t\t_type: 'input',\n\t\t\ta: {\n\t\t\t\ttype: 'text',\n\t\t\t\tname: 'v1',\n\t\t\t\tvalue: 123\n\t\t\t}\n\t\t},\n\t\t{\n\t\t\t_type: 'input',\n\t\t\ta: {\n\t\t\t\ttype: 'text',\n\t\t\t\tname: 'v2',\n\t\t\t\tvalue: true\n\t\t\t}\n\t\t}\n\t]\n}")
			.json("{\"a\":{\"action\":\"http://myaction\"},\"c\":[{\"_type\":\"input\",\"a\":{\"type\":\"text\",\"name\":\"v1\",\"value\":123}},{\"_type\":\"input\",\"a\":{\"type\":\"text\",\"name\":\"v2\",\"value\":true}}]}")
			.jsonT("{\"a\":{\"action\":\"http://myaction\"},\"c\":[{\"t\":\"input\",\"a\":{\"type\":\"text\",\"name\":\"v1\",\"value\":123}},{\"t\":\"input\",\"a\":{\"type\":\"text\",\"name\":\"v2\",\"value\":true}}]}")
			.jsonR("{\n\t\"a\": {\n\t\t\"action\": \"http://myaction\"\n\t},\n\t\"c\": [\n\t\t{\n\t\t\t\"_type\": \"input\",\n\t\t\t\"a\": {\n\t\t\t\t\"type\": \"text\",\n\t\t\t\t\"name\": \"v1\",\n\t\t\t\t\"value\": 123\n\t\t\t}\n\t\t},\n\t\t{\n\t\t\t\"_type\": \"input\",\n\t\t\t\"a\": {\n\t\t\t\t\"type\": \"text\",\n\t\t\t\t\"name\": \"v2\",\n\t\t\t\t\"value\": true\n\t\t\t}\n\t\t}\n\t]\n}")
			.xml("<form action='http://myaction'><input type='text' name='v1' value='123'/><input type='text' name='v2' value='true'/></form>")
			.xmlT("<form action='http://myaction'><input type='text' name='v1' value='123'/><input type='text' name='v2' value='true'/></form>")
			.xmlR("<form action='http://myaction'><input type='text' name='v1' value='123'/><input type='text' name='v2' value='true'/></form>\n")
			.xmlNs("<form action='http://myaction'><input type='text' name='v1' value='123'/><input type='text' name='v2' value='true'/></form>")
			.html("<form action='http://myaction'><input type='text' name='v1' value='123'/><input type='text' name='v2' value='true'/></form>")
			.htmlT("<form action='http://myaction'><input type='text' name='v1' value='123'/><input type='text' name='v2' value='true'/></form>")
			.htmlR("<form action='http://myaction'><input type='text' name='v1' value='123'/><input type='text' name='v2' value='true'/></form>\n")
			.uon("(a=(action=http://myaction),c=@((_type=input,a=(type=text,name=v1,value=123)),(_type=input,a=(type=text,name=v2,value=true))))")
			.uonT("(a=(action=http://myaction),c=@((t=input,a=(type=text,name=v1,value=123)),(t=input,a=(type=text,name=v2,value=true))))")
			.uonR("(\n\ta=(\n\t\taction=http://myaction\n\t),\n\tc=@(\n\t\t(\n\t\t\t_type=input,\n\t\t\ta=(\n\t\t\t\ttype=text,\n\t\t\t\tname=v1,\n\t\t\t\tvalue=123\n\t\t\t)\n\t\t),\n\t\t(\n\t\t\t_type=input,\n\t\t\ta=(\n\t\t\t\ttype=text,\n\t\t\t\tname=v2,\n\t\t\t\tvalue=true\n\t\t\t)\n\t\t)\n\t)\n)")
			.urlEnc("a=(action=http://myaction)&c=@((_type=input,a=(type=text,name=v1,value=123)),(_type=input,a=(type=text,name=v2,value=true)))")
			.urlEncT("a=(action=http://myaction)&c=@((t=input,a=(type=text,name=v1,value=123)),(t=input,a=(type=text,name=v2,value=true)))")
			.urlEncR("a=(\n\taction=http://myaction\n)\n&c=@(\n\t(\n\t\t_type=input,\n\t\ta=(\n\t\t\ttype=text,\n\t\t\tname=v1,\n\t\t\tvalue=123\n\t\t)\n\t),\n\t(\n\t\t_type=input,\n\t\ta=(\n\t\t\ttype=text,\n\t\t\tname=v2,\n\t\t\tvalue=true\n\t\t)\n\t)\n)")
			.msgPack("82A16181A6616374696F6EAF687474703A2F2F6D79616374696F6EA1639282A55F74797065A5696E707574A16183A474797065A474657874A46E616D65A27631A576616C75657B82A55F74797065A5696E707574A16183A474797065A474657874A46E616D65A27632A576616C7565C3")
			.msgPackT("82A16181A6616374696F6EAF687474703A2F2F6D79616374696F6EA1639282A174A5696E707574A16183A474797065A474657874A46E616D65A27631A576616C75657B82A174A5696E707574A16183A474797065A474657874A46E616D65A27632A576616C7565C3")
			.javaprops("a.action=http://myaction\nc[0]._type=input\nc[0].a.type=text\nc[0].a.name=v1\nc[0].a.value=123\nc[1]._type=input\nc[1].a.type=text\nc[1].a.name=v2\nc[1].a.value=true\n")
			.ion("{a:{action:\"http://myaction\"},c:[{_type:\"input\",a:{type:\"text\",name:\"v1\",value:123}},{_type:\"input\",a:{type:\"text\",name:\"v2\",value:true}}]}")
			.ionBinary("E00100EAEEA88183DEA487BEA1816186616374696F6E8163855F747970658474797065846E616D658576616C7565DEC78ADE928B8E8F687474703A2F2F6D79616374696F6E8CBEAFDE968D85696E7075748ADD8E84746578748F82763190217BDE958D85696E7075748ADC8E84746578748F8276329011")
			.smile("3A290A01FA8061FA85616374696F6E4E687474703A2F2F6D79616374696F6EFB8063F8FA845F7479706544696E70757440FA83747970654374657874836E616D654176318476616C75652403B6FBFBFA4344696E70757440FA444374657874454176324623FBFBF9FB")
			.avro("4F626A0104166176726F2E736368656D61E6067B2274797065223A227265636F7264222C226E616D65223A22466F726D222C226E616D657370616365223A226F72672E6170616368652E6A756E6561752E6265616E2E68746D6C35222C226669656C6473223A5B7B226E616D65223A2261222C2274797065223A5B226E756C6C222C7B2274797065223A226D6170222C2276616C756573223A5B226E756C6C222C22737472696E67225D7D5D7D2C7B226E616D65223A2263222C2274797065223A5B226E756C6C222C7B2274797065223A226172726179222C226974656D73223A5B226E756C6C222C7B2274797065223A227265636F7264222C226E616D65223A22496E707574222C226E616D657370616365223A226F72672E6170616368652E6A756E6561752E6265616E2E68746D6C35222C226669656C6473223A5B7B226E616D65223A225F74797065222C2274797065223A5B226E756C6C222C22737472696E67225D7D2C7B226E616D65223A2261222C2274797065223A5B226E756C6C222C7B2274797065223A226D6170222C2276616C756573223A5B226E756C6C222C22737472696E67222C22696E74222C22626F6F6C65616E225D7D5D7D5D7D5D7D5D7D5D7D166A756E6561752E726F6F740C73696E676C65000102030405060708090A0B0C0D0E0F1002DA0102020C616374696F6E021E687474703A2F2F6D79616374696F6E00020402020A696E70757402060874797065020874657874086E616D65020476310A76616C756504F6010002020A696E70757402060874797065020874657874086E616D65020476320A76616C7565060100000102030405060708090A0B0C0D0E0F10")
			.cbor("A26161A166616374696F6E6F687474703A2F2F6D79616374696F6E616382A2655F7479706565696E7075746161A364747970656474657874646E616D656276316576616C7565187BA2655F7479706565696E7075746161A364747970656474657874646E616D656276326576616C7565F5")
			.jsonl("{\"a\":{\"action\":\"http://myaction\"},\"c\":[{\"_type\":\"input\",\"a\":{\"type\":\"text\",\"name\":\"v1\",\"value\":123}},{\"_type\":\"input\",\"a\":{\"type\":\"text\",\"name\":\"v2\",\"value\":true}}]}\n")
			.json5l("{\"a\":{\"action\":\"http://myaction\"},\"c\":[{\"_type\":\"input\",\"a\":{\"type\":\"text\",\"name\":\"v1\",\"value\":123}},{\"_type\":\"input\",\"a\":{\"type\":\"text\",\"name\":\"v2\",\"value\":true}}]}\n")
			.protobuf("FAFFFFFF0F04666F726D0A190A06616374696F6E120F687474703A2F2F6D79616374696F6E1233FAFFFFFF0F05696E7075740A0C0A04747970651204746578740A0A0A046E616D65120276310A0C0A0576616C756512033132331234FAFFFFFF0F05696E7075740A0C0A04747970651204746578740A0A0A046E616D65120276320A0D0A0576616C7565120474727565")
			.ini("_type = form\nc = [{_type:'input',a:{type:'text',name:'v1',value:123}},{_type:'input',a:{type:'text',name:'v2',value:true}}]\n\n[a]\naction = http://myaction\n")
			.prototext("_type: \"form\"\na {action: \"http://myaction\"\n}\nc: [\"<input type=\\'text\\' name=\\'v1\\' value=\\'123\\'/>\", \"<input type=\\'text\\' name=\\'v2\\' value=\\'true\\'/>\"]\n")
			.skipParse("prototext") // round trip: prototext writes mixed-type list elements as their HTML text, which cannot be read back as elements
			.yaml("a: \n  action: \"http://myaction\"\nc: \n  - _type: input\n    a: \n      type: text\n      name: v1\n      value: 123\n  - _type: input\n    a: \n      type: text\n      name: v2\n      value: true")
			.yamlT("a: \n  action: \"http://myaction\"\nc: \n  - t: input\n    a: \n      type: text\n      name: v1\n      value: 123\n  - t: input\n    a: \n      type: text\n      name: v2\n      value: true")
			.yamlR("a: \n  action: \"http://myaction\"\nc: \n  - _type: input\n    a: \n      type: text\n      name: v1\n      value: 123\n  - _type: input\n    a: \n      type: text\n      name: v2\n      value: true")
			.toml("_value = {a = {action = \"http://myaction\"}, c = [{_type = \"input\", a = {type = \"text\", name = \"v1\", value = 123}}, {_type = \"input\", a = {type = \"text\", name = \"v2\", value = true}}]}\n")
			.markdown("| Property | Value |\n|---|---|\n| _type | form |\n| a | `{action:'http://myaction'}` |\n| c | `[{_type:'input',a:{type:'text',name:'v1',value:123}},{_type:'input',a:{type:'text',name:'v2',value:true}}]` |\n")
			.hjson("{\n_type: form\na: {\n\t\taction: \"http://myaction\"}\nc: [\n\t\t\t{\n\t\t\t\t_type: input\na: {\n\t\t\t\t\t\ttype: text\nname: v1\nvalue: 123}}\n{\n\t\t\t\t_type: input\na: {\n\t\t\t\t\t\ttype: text\nname: v2\nvalue: true}}]}")
			.bson("CE000000025F747970650005000000666F726D000361002100000002616374696F6E0010000000687474703A2F2F6D79616374696F6E00000463009200000003300045000000025F747970650006000000696E707574000361002C000000027479706500050000007465787400026E616D6500030000007631001076616C7565007B000000000003310042000000025F747970650006000000696E7075740003610029000000027479706500050000007465787400026E616D6500030000007632000876616C7565000100000000")
			.parquet("504152311500151C151C2C1502150015061506000002000000030104000000666F726D1500152E152E2C150215001506150600000200000003000300000003010006000000616374696F6E1500154015402C15021500150615060000020000000300030000000301000F000000687474703A2F2F6D79616374696F6E15001582011582012C150C15001506150600000300000003940504000000036DDB020400000074797065040000006E616D650500000076616C75650400000074797065040000006E616D650500000076616C75651500157415742C150C1500150615060000030000000394050400000003DBB60104000000746578740200000076310300000031323304000000746578740200000076320400000074727565150219DC4804726F6F74150600150C250218055F7479706525000035021801611502150200350418096B65795F76616C7565150400150C250018036B6579250000150C2502180576616C756525000035021801631502150600350418046C69737415020035021807656C656D656E7415020035021801611502150200350418096B65795F76616C7565150400150C250018036B6579250000150C2502180576616C75652500001602191C195C26081C150C19250006192804726F6F74055F7479706515001602161C163E2608000026461C150C19250006194804726F6F740161096B65795F76616C7565036B657915001602162E1650264600002696011C150C19250006194804726F6F740161096B65795F76616C75650576616C75651500160216401662269601000026F8011C150C19250006197804726F6F740163046C69737407656C656D656E740161096B65795F76616C7565036B65791500160C16820116A80126F801000026A0031C150C19250006197804726F6F740163046C69737407656C656D656E740161096B65795F76616C75650576616C75651500160C167416960126A00300001680031602260816AE0400280D417061636865204A756E65617500C401000050415231")
			.skipParse("parquet") // round trip: parse does not restore an equal value
			.csv("a,c,_type\n\"{action:\"\"http://myaction\"\"}\",[{_type:input;a:{type:text;name:v1;value:123}};{_type:input;a:{type:text;name:v2;value:true}}],form\n")
			.hocon("\n_type = form\na {\n\n\taction = \"http://myaction\"\n}\nc = [\n\t\t{\n\n\t\t\t_type = input\na {\n\n\t\t\t\t\ttype = text\nname = v1\nvalue = 123\n}\n}\n{\n\n\t\t\t_type = input\na {\n\n\t\t\t\t\ttype = text\nname = v2\nvalue = true\n}\n}]")
			.verify(x -> verify(x).isType(FormTemplate.class))
			.build(),
	};

	@Marshalled(dictionary=HtmlBeanDictionary.class)
	public static class FormTemplate {

		private String action;
		private int value1;
		private boolean value2;

		public FormTemplate(Form f) {
			action = f.getAttr("action");
			value1 = f.getChild(Input.class, 0).getAttr(int.class, "value");
			value2 = f.getChild(Input.class, 1).getAttr(boolean.class, "value");
		}

		public FormTemplate(String action, int value1, boolean value2) {
			this.action = action;
			this.value1 = value1;
			this.value2 = value2;
		}

		@SuppressWarnings({
			"unused"  // Unused parameters/variables kept for consistent method signatures across test utilities.
		})
		public Form swap(MarshallingSession session) {
			return form(action,
				input("text").name("v1").value(value1),
				input("text").name("v2").value(value2)
			);
		}
	}

	static ComboRoundTrip_Tester<?>[] testers() {
		return TESTERS;
	}
}
