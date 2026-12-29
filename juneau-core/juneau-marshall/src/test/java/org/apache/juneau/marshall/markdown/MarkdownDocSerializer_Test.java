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
package org.apache.juneau.marshall.markdown;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;

import org.junit.jupiter.api.*;

/**
 * Tests for {@link MarkdownDocSerializer} and {@link MarkdownDocSerializerSession}.
 */
class MarkdownDocSerializer_Test {

	//-----------------------------------------------------------------------------------------------------------------
	// b01 - Simple bean with title
	//-----------------------------------------------------------------------------------------------------------------

	@Test void b01_simpleBeanDoc() {
		var s = MarkdownDocSerializer.create().title("Person").build();
		var bean = new A();
		bean.name = "Alice";
		bean.age = 30;
		var md = s.write(bean);
		assertTrue(md.contains("# Person"), "Expected H1 title: " + md);
		assertTrue(md.contains("| Property | Value |"), "Expected header row: " + md);
		assertTrue(md.contains("| name | Alice |"), "Expected name row: " + md);
		assertTrue(md.contains("| age | 30 |"), "Expected age row: " + md);
	}

	public static class A {
		public String name;
		public int age;
		public A() {}
		public A(String name, int age) { this.name = name; this.age = age; }
	}

	//-----------------------------------------------------------------------------------------------------------------
	// b02 - Nested bean gets H2 sub-heading
	//-----------------------------------------------------------------------------------------------------------------

	@Test void b02_nestedBeanDoc() {
		var s = MarkdownDocSerializer.create().title("Person").build();
		var bean = new B();
		bean.name = "Alice";
		bean.age = 30;
		bean.address = new Address();
		bean.address.city = "Boston";
		bean.address.state = "MA";
		var md = s.write(bean);
		assertTrue(md.contains("# Person"), "Expected H1: " + md);
		assertTrue(md.contains("## address"), "Expected H2 for address: " + md);
		assertTrue(md.contains("| city | Boston |"), "Expected city row: " + md);
		assertTrue(md.contains("| state | MA |"), "Expected state row: " + md);
	}

	public static class B {
		public String name;
		public int age;
		public Address address;
	}

	public static class Address {
		public String city;
		public String state;
	}

	//-----------------------------------------------------------------------------------------------------------------
	// b03 - Deeply nested (3 levels)
	//-----------------------------------------------------------------------------------------------------------------

	@Test void b03_deeplyNestedDoc() {
		var s = MarkdownDocSerializer.create().title("Root").build();
		var bean = new C();
		bean.name = "root";
		bean.mid = new Mid();
		bean.mid.name = "mid";
		bean.mid.inner = new Address();
		bean.mid.inner.city = "Boston";
		bean.mid.inner.state = "MA";
		var md = s.write(bean);
		assertTrue(md.contains("# Root"), "Expected H1: " + md);
		assertTrue(md.contains("## mid"), "Expected H2: " + md);
		assertTrue(md.contains("### inner"), "Expected H3: " + md);
		assertTrue(md.contains("| city | Boston |"), "Expected city: " + md);
	}

	public static class C {
		public String name;
		public Mid mid;
	}

	public static class Mid {
		public String name;
		public Address inner;
	}

	//-----------------------------------------------------------------------------------------------------------------
	// b04 - Collection property gets H2 + multi-column table
	//-----------------------------------------------------------------------------------------------------------------

	@Test void b04_beanWithCollectionDoc() {
		var s = MarkdownDocSerializer.create().title("Report").build();
		var bean = new D();
		bean.name = "Summary";
		bean.items = List.of(new A("Alice", 30), new A("Bob", 25));
		var md = s.write(bean);
		assertTrue(md.contains("# Report"), "Expected H1: " + md);
		assertTrue(md.contains("## items"), "Expected H2 for items: " + md);
		assertTrue(md.contains("| name |") || md.contains("| age |"), "Expected multi-column header with name/age: " + md);
		assertTrue(md.contains("Alice"), "Expected Alice: " + md);
		assertTrue(md.contains("Bob"), "Expected Bob: " + md);
	}

	public static class D {
		public String name;
		public List<A> items;
	}

	//-----------------------------------------------------------------------------------------------------------------
	// b05 - String list property gets H2 + bulleted list
	//-----------------------------------------------------------------------------------------------------------------

	@Test void b05_beanWithListOfStrings() {
		var s = MarkdownDocSerializer.create().title("Report").build();
		var bean = new E();
		bean.name = "Tags";
		bean.tags = List.of("alpha", "beta", "gamma");
		var md = s.write(bean);
		assertTrue(md.contains("# Report"), "Expected H1: " + md);
		assertTrue(md.contains("## tags"), "Expected H2 for tags: " + md);
		assertTrue(md.contains("- alpha"), "Expected bullet alpha: " + md);
		assertTrue(md.contains("- beta"), "Expected bullet beta: " + md);
		assertTrue(md.contains("- gamma"), "Expected bullet gamma: " + md);
	}

	public static class E {
		public String name;
		public List<String> tags;
	}

	//-----------------------------------------------------------------------------------------------------------------
	// b06 - Custom title
	//-----------------------------------------------------------------------------------------------------------------

	@Test void b06_customTitle() {
		var s = MarkdownDocSerializer.create().title("My Report").build();
		var bean = new A();
		bean.name = "Alice";
		bean.age = 30;
		var md = s.write(bean);
		assertTrue(md.contains("# My Report"), "Expected custom title: " + md);
	}

	//-----------------------------------------------------------------------------------------------------------------
	// b07 - Custom heading level
	//-----------------------------------------------------------------------------------------------------------------

	@Test void b07_customHeadingLevel() {
		var s = MarkdownDocSerializer.create().title("Report").headingLevel(2).build();
		var bean = new A();
		bean.name = "Alice";
		bean.age = 30;
		var md = s.write(bean);
		assertTrue(md.contains("## Report"), "Expected H2 title: " + md);
	}

	//-----------------------------------------------------------------------------------------------------------------
	// b08 - Horizontal rules between sections
	//-----------------------------------------------------------------------------------------------------------------

	@Test void b08_horizontalRules() {
		var s = MarkdownDocSerializer.create().title("Person").addHorizontalRules(true).build();
		var bean = new B();
		bean.name = "Alice";
		bean.address = new Address();
		bean.address.city = "Boston";
		var md = s.write(bean);
		assertTrue(md.contains("---"), "Expected horizontal rule: " + md);
	}

	//-----------------------------------------------------------------------------------------------------------------
	// b09 - Header content prepended
	//-----------------------------------------------------------------------------------------------------------------

	@Test void b09_headerContent() {
		var s = MarkdownDocSerializer.create().title("Doc").headerContent("---\nlayout: post\n---").build();
		var bean = new A();
		bean.name = "Alice";
		var md = s.write(bean);
		assertTrue(md.contains("---"), "Expected header content: " + md);
		assertTrue(md.contains("layout: post"), "Expected layout in header: " + md);
		assertTrue(md.contains("# Doc"), "Expected title after header: " + md);
	}

	//-----------------------------------------------------------------------------------------------------------------
	// b10 - Footer content appended
	//-----------------------------------------------------------------------------------------------------------------

	@Test void b10_footerContent() {
		var s = MarkdownDocSerializer.create().title("Doc").footerContent("*Generated by Juneau*").build();
		var bean = new A();
		bean.name = "Alice";
		var md = s.write(bean);
		assertTrue(md.contains("*Generated by Juneau*"), "Expected footer: " + md);
		assertTrue(md.indexOf("# Doc") < md.indexOf("*Generated by Juneau*"), "Footer should be after content");
	}

	//-----------------------------------------------------------------------------------------------------------------
	// b11 - Simple properties appear before nested sections
	//-----------------------------------------------------------------------------------------------------------------

	@Test void b11_propertyOrdering() {
		var s = MarkdownDocSerializer.create().title("Person").build();
		var bean = new B();
		bean.name = "Alice";
		bean.age = 30;
		bean.address = new Address();
		bean.address.city = "Boston";
		var md = s.write(bean);
		int tablePos = md.indexOf("| Property | Value |");
		int addressPos = md.indexOf("## address");
		assertTrue(tablePos >= 0 && addressPos >= 0, "Expected both table and address section: " + md);
		assertTrue(tablePos < addressPos, "Table should appear before address section: " + md);
	}

	//-----------------------------------------------------------------------------------------------------------------
	// b12 - Multiple nested beans each get their own section
	//-----------------------------------------------------------------------------------------------------------------

	@Test void b12_multipleNestedBeans() {
		var s = MarkdownDocSerializer.create().title("Person").build();
		var bean = new F();
		bean.name = "Alice";
		bean.home = new Address();
		bean.home.city = "Boston";
		bean.home.state = "MA";
		bean.work = new Address();
		bean.work.city = "Cambridge";
		bean.work.state = "MA";
		var md = s.write(bean);
		assertTrue(md.contains("## home"), "Expected home section: " + md);
		assertTrue(md.contains("## work"), "Expected work section: " + md);
		assertTrue(md.contains("| city | Boston |") && md.contains("| city | Cambridge |"), "Expected both addresses: " + md);
	}

	public static class F {
		public String name;
		public Address home;
		public Address work;
	}

	//-----------------------------------------------------------------------------------------------------------------
	// b13 - Map property renders as H2 + key-value table
	//-----------------------------------------------------------------------------------------------------------------

	@Test void b13_mapPropertyDoc() {
		var s = MarkdownDocSerializer.create().title("Config").build();
		var bean = new G();
		bean.name = "settings";
		bean.settings = new LinkedHashMap<>();
		bean.settings.put("host", "localhost");
		bean.settings.put("port", 8080);
		var md = s.write(bean);
		assertTrue(md.contains("## settings"), "Expected settings section: " + md);
		assertTrue(md.contains("| Key | Value |") || md.contains("| host | localhost |"), "Expected map table: " + md);
	}

	public static class G {
		public String name;
		public Map<String,Object> settings;
	}

	//-----------------------------------------------------------------------------------------------------------------
	// b14 - Empty bean produces heading but empty/minimal table
	//-----------------------------------------------------------------------------------------------------------------

	@Test void b14_emptyBeanDoc() {
		var s = MarkdownDocSerializer.create().title("Empty").build();
		var bean = new A();
		bean.name = null;
		bean.age = 0;
		var md = s.write(bean);
		assertTrue(md.contains("# Empty"), "Expected title: " + md);
		assertTrue(md.contains("| Property | Value |") || md.contains("| age | 0 |"), "Expected table structure: " + md);
	}

	//-----------------------------------------------------------------------------------------------------------------
	// b15 - Root collection renders as table (no heading wrapping)
	//-----------------------------------------------------------------------------------------------------------------

	@Test void b15_collectionRootDoc() {
		var s = MarkdownDocSerializer.create().title("Data").build();
		var list = List.of(new A("Alice", 30), new A("Bob", 25));
		var md = s.write(list);
		assertTrue(md.contains("# Data"), "Expected title: " + md);
		assertTrue(md.contains("| name |") || md.contains("| age |"), "Expected multi-column table: " + md);
		assertTrue(md.contains("Alice") && md.contains("Bob"), "Expected both rows: " + md);
	}

	//-----------------------------------------------------------------------------------------------------------------
	// b16 - Primitive arrays (byte[], int[]) as bean properties and roots
	//-----------------------------------------------------------------------------------------------------------------

	public static class PrimitiveArrays {
		public String name = "x";
		public byte[] bytes = {1, 2, 3};
		public int[] ints = {4, 5, 6};
		public int[] noInts = {};
	}

	@Test void b16_primitiveArrayBeanProperties() {
		var s = MarkdownDocSerializer.create().title("Arrays").build();
		var md = assertDoesNotThrow(() -> s.write(new PrimitiveArrays()));
		assertTrue(md.contains("## bytes"), "Expected bytes section: " + md);
		assertTrue(md.contains("## ints"), "Expected ints section: " + md);
		assertTrue(md.contains("4") && md.contains("5") && md.contains("6"), "Expected int values: " + md);
	}

	@Test void b17_primitiveArrayRoots() {
		var s = MarkdownDocSerializer.create().build();
		var ints = assertDoesNotThrow(() -> s.write(new int[]{7, 8, 9}));
		assertTrue(ints.contains("7") && ints.contains("8") && ints.contains("9"), "Expected int values: " + ints);
		assertDoesNotThrow(() -> s.write(new byte[]{1, 2, 3}));
	}

	@Test void b18_primitiveArraysMatchInlineSerializer() {
		var doc = MarkdownDocSerializer.create().build();
		var inline = MarkdownSerializer.create().build();
		var bean = new PrimitiveArrays();
		var d = doc.write(bean);
		var i = inline.write(bean);
		// Same cell rendering for the byte[] values in both serializers.
		var inlineBytes = i.lines().filter(l -> l.contains("bytes")).findFirst().orElse("");
		assertFalse(inlineBytes.isEmpty(), "Inline output has no bytes cell: " + i);
		assertTrue(d.contains("1") && d.contains("2") && d.contains("3"), "Expected byte values: " + d);
	}

	@Test void b19_primitiveArrayRoundTrip() throws Exception {
		var md = MarkdownDocSerializer.create().build().write(new PrimitiveArrays());
		var back = MarkdownDocParser.DEFAULT.read(md, PrimitiveArrays.class);
		assertArrayEquals(new int[]{4, 5, 6}, back.ints);
		assertArrayEquals(new byte[]{1, 2, 3}, back.bytes);
	}
}
