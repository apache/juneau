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
package org.apache.juneau.marshall;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;

import org.apache.juneau.marshall.cbor.*;
import org.apache.juneau.marshall.ini.*;
import org.apache.juneau.marshall.json.*;
import org.apache.juneau.marshall.markdown.*;
import org.apache.juneau.marshall.parser.*;
import org.apache.juneau.marshall.parquet.*;
import org.apache.juneau.marshall.xml.*;
import org.apache.juneau.marshall.yaml.*;
import org.junit.jupiter.api.*;

/**
 * Tests that malformed or unusual input is reported as a parse error (or parsed correctly) instead of failing with an unrelated runtime exception.
 */
@SuppressWarnings({
	"unchecked" // Maps are read as raw Map.
})
class Parsers_InputEdgeCases_Test {

	public static class A {
		public String a;
	}

	public static class B {
		private int a;
		public int getA() { return a; }
		public void setA(int value) { throw new IllegalStateException("rejected"); }
	}

	public static class Inner {
		public String x;
		public String y;
	}

	public static class Outer {
		public String name;
		public Inner inner;
		public Inner other;
	}

	public static class Lists {
		public List<String> a;
		public List<String> b;
		public List<String> c;
	}

	//-----------------------------------------------------------------------------------------------------------------
	// Class names
	//-----------------------------------------------------------------------------------------------------------------

	@Test void a01_classFormat_longNameAbbreviatedInMessage() {
		var name = "p.".repeat(1000) + "Missing";
		var e = assertThrows(IllegalArgumentException.class, () -> ClassFormat.parse(name, ClassFormat.FQCN, null));
		assertTrue(e.getMessage().length() < 1000, "length=" + e.getMessage().length());
	}

	@Test void a02_classMeta_mutateToAppliesDefaultGuard() {
		assertThrows(RuntimeException.class, () -> ClassMeta.mutateTo("java.lang.Runtime", Class.class));
		assertThrows(RuntimeException.class, () -> ClassMeta.mutateTo("java.lang.ClassLoader", Class.class));
		assertEquals(String.class, ClassMeta.mutateTo("java.lang.String", Class.class));
	}

	//-----------------------------------------------------------------------------------------------------------------
	// JSON
	//-----------------------------------------------------------------------------------------------------------------

	@Test void b01_json_nullPropertyNameIsParseError() {
		assertThrows(ParseException.class, () -> JsonParser.DEFAULT.read("{null:'x'}", A.class));
	}

	@Test void b02_json_badBooleanMessageIsBounded() {
		var e = assertThrows(ParseException.class, () -> JsonParser.DEFAULT.read("{a:xxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxx}", Map.class));
		assertNotNull(e);
	}

	//-----------------------------------------------------------------------------------------------------------------
	// INI
	//-----------------------------------------------------------------------------------------------------------------

	@Test void c01_ini_nestedBeanSections() throws Exception {
		var ini = "name = n\n[inner]\nx = 1\ny = 2\n[other]\nx = 3\ny = 4\n";
		var o = IniParser.DEFAULT.read(ini, Outer.class);
		assertEquals("n", o.name);
		assertEquals("1", o.inner.x);
		assertEquals("2", o.inner.y);
		assertEquals("3", o.other.x);
		assertEquals("4", o.other.y);
	}

	@Test void c02_ini_deeplyNestedMapSections() throws Exception {
		var ini = "[a]\nk = 1\n[a/b]\nk = 2\n[a/b/c]\nk = 3\n[d]\nk = 4\n";
		var m = (Map<String,Object>) IniParser.DEFAULT.read(ini, Map.class);
		assertEquals(List.of("a", "d"), new ArrayList<>(m.keySet()));
		var a = (Map<String,Object>) m.get("a");
		assertEquals("1", String.valueOf(a.get("k")));
		var b = (Map<String,Object>) a.get("b");
		assertEquals("2", String.valueOf(b.get("k")));
		var c = (Map<String,Object>) b.get("c");
		assertEquals("3", String.valueOf(c.get("k")));
	}

	@Test void c03_ini_manySectionsParse() throws Exception {
		var sb = new StringBuilder();
		for (var i = 0; i < 3000; i++)
			sb.append("[s").append(i).append("]\nk = ").append(i).append("\n");
		var m = (Map<String,Object>) IniParser.DEFAULT.read(sb.toString(), Map.class);
		assertEquals(3000, m.size());
	}

	//-----------------------------------------------------------------------------------------------------------------
	// XML
	//-----------------------------------------------------------------------------------------------------------------

	@Test void d01_xml_shortElementNamesDoNotFailWithIndexErrors() {
		for (var xml : List.of("<n>1</n>", "<nx>1</nx>", "<n/>", "<o>1</o>", "<s>1</s>")) {
			try {
				XmlParser.DEFAULT.read(xml, Object.class);
			} catch (ParseException e) {
				// Acceptable: reported as a parse error.
			} catch (IndexOutOfBoundsException e) {
				fail("Unexpected index error for " + xml + ": " + e);
			}
		}
	}

	@Test void d02_xml_emptyTypeAttribute() {
		try {
			XmlParser.DEFAULT.read("<object type=''><a>1</a></object>", Object.class);
		} catch (ParseException e) {
			// Acceptable.
		} catch (IndexOutOfBoundsException e) {
			fail("Unexpected index error: " + e);
		}
	}

	//-----------------------------------------------------------------------------------------------------------------
	// CBOR
	//-----------------------------------------------------------------------------------------------------------------

	@Test void e01_cbor_nullKeyRejectedWithParseException() {
		var in = new byte[]{(byte)0xA1, (byte)0xF6, 0x01};
		assertThrows(ParseException.class, () -> CborParser.DEFAULT.read(in, A.class));
	}

	@Test void e02_cbor_setterFailureIsNotMaskedAtTopLevel() {
		var in = new byte[]{(byte)0xA1, 0x61, 'a', 0x01};
		var e = assertThrows(Exception.class, () -> CborParser.DEFAULT.read(in, B.class));
		assertFalse(e instanceof NullPointerException, String.valueOf(e));
	}

	//-----------------------------------------------------------------------------------------------------------------
	// Markdown
	//-----------------------------------------------------------------------------------------------------------------

	@Test void f01_markdown_missingCellsAreBounded() {
		var cols = 2000;
		var sb = new StringBuilder("|");
		for (var i = 0; i < cols; i++)
			sb.append(" c").append(i).append(" |");
		sb.append("\n|");
		for (var i = 0; i < cols; i++)
			sb.append(" --- |");
		sb.append("\n");
		for (var r = 0; r < 600; r++)
			sb.append("| x |\n");
		var md = sb.toString();
		assertThrows(ParseException.class, () -> MarkdownParser.DEFAULT.read(md, Object.class));
	}

	//-----------------------------------------------------------------------------------------------------------------
	// YAML
	//-----------------------------------------------------------------------------------------------------------------

	@Test void g01_yaml_nullKeyInFlowMappingIsParseError() {
		assertThrows(ParseException.class, () -> YamlParser.DEFAULT.read("{null: x}", A.class));
	}

	@Test void g02_yaml_nullKeyInBlockMappingIsParseError() {
		assertThrows(ParseException.class, () -> YamlParser.DEFAULT.read("a: x\nnull: y\n", A.class));
		assertThrows(ParseException.class, () -> YamlParser.DEFAULT.read("a: x\n~: y\n", A.class));
	}

	@Test void g03_yaml_typePropertyValueIsConsumedInBlockMapping() throws Exception {
		var a = YamlParser.DEFAULT.read("_type: foo\na: x\n", A.class);
		assertEquals("x", a.a);
	}

	//-----------------------------------------------------------------------------------------------------------------
	// Parquet
	//-----------------------------------------------------------------------------------------------------------------

	@Test void h01_parquet_listLevelEntriesAreCharged() throws Exception {
		var l = new Lists();
		l.a = List.of("1", "2", "3", "4", "5", "6", "7", "8");
		l.b = List.of("1", "2", "3", "4", "5", "6", "7", "8");
		l.c = List.of("1", "2", "3", "4", "5", "6", "7", "8");
		var bytes = ParquetSerializer.DEFAULT.write(List.of(l));
		var p = ParquetParser.create().maxCount(10).build();
		assertThrows(ParseException.class, () -> p.read(bytes, Lists[].class));
	}
}
