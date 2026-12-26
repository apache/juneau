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

import static org.apache.juneau.commons.utils.Shorts.*;
import static org.junit.jupiter.api.Assertions.*;

import java.util.*;

import org.apache.juneau.*;
import org.apache.juneau.marshall.avro.*;
import org.apache.juneau.marshall.cbor.*;
import org.apache.juneau.marshall.csv.*;
import org.apache.juneau.marshall.hjson.*;
import org.apache.juneau.marshall.hocon.*;
import org.apache.juneau.marshall.ion.*;
import org.apache.juneau.marshall.javaprops.*;
import org.apache.juneau.marshall.json.*;
import org.apache.juneau.marshall.msgpack.*;
import org.apache.juneau.marshall.prototext.*;
import org.apache.juneau.marshall.serializer.*;
import org.apache.juneau.marshall.smile.*;
import org.apache.juneau.marshall.uon.*;
import org.apache.juneau.marshall.yaml.*;
import org.junit.jupiter.api.*;

/**
 * Every {@code push} on the traverse stack needs a matching {@code pop}, including a push that returns <jk>null</jk>
 * (a skipped null property or an ignored recursion).  A serializer that skips the pop leaves the session's indent and
 * depth too high for the rest of the document.
 */
class SerializerStackBalance_Test extends TestBase {

	public static class Bean {
		public String a;
		public String b = "x";
	}

	public static class Node {
		public String name;
		public Node next;
	}

	private static Map<String,Object> selfReferencing() {
		var m = new LinkedHashMap<String,Object>();
		m.put("a", 1);
		m.put("self", m);
		m.put("b", 2);
		return m;
	}

	private static List<Object> selfReferencingList() {
		var l = new ArrayList<Object>();
		l.add(1);
		l.add(l);
		l.add(2);
		return l;
	}

	//------------------------------------------------------------------------------------------------------------------
	// Ion
	//------------------------------------------------------------------------------------------------------------------

	@Test void a01_ion_nullPropertyIsPopped() throws Exception {
		var session = IonSerializer.create().build().createSession().build();
		session.write(new Bean());
		assertEquals(0, session.indent);
	}

	@Test void a02_ion_ignoredRecursionIsPopped() throws Exception {
		var session = IonSerializer.create().detectRecursions().ignoreRecursions().build().createSession().build();
		session.write(selfReferencing());
		assertEquals(0, session.indent);
	}

	@Test void a03_ionBinary_nullPropertyIsPopped() throws Exception {
		var session = IonBinarySerializer.create().build().createSession().build();
		session.write(new Bean());
		assertEquals(0, session.indent);
	}

	@Test void a04_ionBinary_ignoredRecursionIsPopped() throws Exception {
		var session = IonBinarySerializer.create().detectRecursions().ignoreRecursions().build().createSession().build();
		session.write(selfReferencing());
		assertEquals(0, session.indent);
	}

	//------------------------------------------------------------------------------------------------------------------
	// JavaProps
	//------------------------------------------------------------------------------------------------------------------

	@Test void b01_javaProps_nullPropertyIsPopped() throws Exception {
		var session = JavaPropsSerializer.create().build().createSession().build();
		session.write(new Bean());
		assertEquals(0, session.indent);
	}

	@Test void b02_javaProps_ignoredRecursionIsPopped() throws Exception {
		var session = JavaPropsSerializer.create().detectRecursions().ignoreRecursions().build().createSession().build();
		session.write(selfReferencing());
		assertEquals(0, session.indent);
	}

	//------------------------------------------------------------------------------------------------------------------
	// Json
	//------------------------------------------------------------------------------------------------------------------

	@Test void c01_json_ignoredRecursionIsPopped() throws Exception {
		var session = JsonSerializer.create().detectRecursions().ignoreRecursions().build().createSession().build();
		session.write(selfReferencing());
		assertEquals(0, session.indent);
	}

	@Test void c02_json_valuesAfterAnIgnoredRecursionKeepTheirIndent() throws Exception {
		var s = JsonSerializer.create().detectRecursions().ignoreRecursions().ws().build();
		var lines = s.write(selfReferencing()).lines().toList();
		// "a" and "b" are siblings, so they must be indented the same amount.
		var a = lines.stream().filter(x -> x.contains("'a'") || x.contains("\"a\"")).findFirst().orElseThrow();
		var b = lines.stream().filter(x -> x.contains("'b'") || x.contains("\"b\"")).findFirst().orElseThrow();
		assertEquals(a.indexOf(a.strip()), b.indexOf(b.strip()), lines.toString());
	}

	//------------------------------------------------------------------------------------------------------------------
	// Yaml
	//------------------------------------------------------------------------------------------------------------------

	@Test void d01_yaml_nullPropertyIsPopped() throws Exception {
		var session = YamlSerializer.create().build().createSession().build();
		session.write(new Bean());
		assertEquals(0, session.indent);
	}

	@Test void d02_yaml_ignoredRecursionIsPopped() throws Exception {
		var session = YamlSerializer.create().detectRecursions().ignoreRecursions().build().createSession().build();
		session.write(selfReferencing());
		assertEquals(0, session.indent);
	}

	//------------------------------------------------------------------------------------------------------------------
	// Uon
	//------------------------------------------------------------------------------------------------------------------

	@Test void e01_uon_nullPropertyIsPopped() throws Exception {
		var session = UonSerializer.create().build().createSession().build();
		session.write(new Bean());
		assertEquals(0, session.indent);
	}

	@Test void e02_uon_ignoredRecursionIsPopped() throws Exception {
		var session = UonSerializer.create().detectRecursions().ignoreRecursions().build().createSession().build();
		session.write(selfReferencing());
		assertEquals(0, session.indent);
	}

	//------------------------------------------------------------------------------------------------------------------
	// Hjson
	//------------------------------------------------------------------------------------------------------------------

	@Test void f01_hjson_nullPropertyIsPopped() throws Exception {
		var session = HjsonSerializer.create().build().createSession().build();
		session.write(new Bean());
		assertEquals(0, session.indent);
	}

	@Test void f02_hjson_ignoredRecursionIsPopped() throws Exception {
		var session = HjsonSerializer.create().detectRecursions().ignoreRecursions().build().createSession().build();
		session.write(selfReferencing());
		assertEquals(0, session.indent);
	}

	//------------------------------------------------------------------------------------------------------------------
	// Hocon
	//------------------------------------------------------------------------------------------------------------------

	@Test void g01_hocon_nullPropertyIsPopped() throws Exception {
		var session = HoconSerializer.create().build().createSession().build();
		session.write(new Bean());
		assertEquals(0, session.indent);
	}

	@Test void g02_hocon_ignoredRecursionIsPopped() throws Exception {
		var session = HoconSerializer.create().detectRecursions().ignoreRecursions().build().createSession().build();
		session.write(selfReferencingList());
		assertEquals(0, session.indent);
	}

	@Test void g03_hocon_selfReferencingMapIsIgnored() throws Exception {
		var session = HoconSerializer.create().detectRecursions().ignoreRecursions().build().createSession().build();
		var out = session.write(selfReferencing());
		assertTrue(out.contains("a = 1"), out);
		assertTrue(out.contains("b = 2"), out);
		assertEquals(0, session.indent);
	}

	@Test void g04_hocon_selfReferencingMapThrowsWhenDetected() {
		var session = HoconSerializer.create().detectRecursions().build().createSession().build();
		var self = selfReferencing();
		assertThrows(SerializeException.class, () -> session.write(self));
	}

	@Test void g05_hocon_nestedMapsAreUnchanged() throws Exception {
		var session = HoconSerializer.create().detectRecursions().build().createSession().build();
		var out = session.write(m("a", m("b", m("c", 1))));
		assertTrue(out.contains("a {"), out);
		assertTrue(out.contains("c = 1"), out);
		assertEquals(0, session.indent);
	}

	@Test void g06_hocon_selfReferencingBeanIsIgnored() throws Exception {
		var session = HoconSerializer.create().detectRecursions().ignoreRecursions().build().createSession().build();
		var node = new Node();
		node.name = "n";
		node.next = node;
		var out = session.write(node);
		assertTrue(out.contains("name = n"), out);
		assertEquals(0, session.indent);
	}

	//------------------------------------------------------------------------------------------------------------------
	// Prototext
	//------------------------------------------------------------------------------------------------------------------

	@Test void h03_prototext_selfReferencingMapIsIgnored() throws Exception {
		var session = PrototextSerializer.create().detectRecursions().ignoreRecursions().build().createSession().build();
		var out = session.write(selfReferencing());
		assertTrue(out.contains("a"), out);
		assertTrue(out.contains("b"), out);
		assertEquals(0, session.indent);
	}

	@Test void h04_prototext_selfReferencingMapThrowsWhenDetected() {
		var session = PrototextSerializer.create().detectRecursions().build().createSession().build();
		var self = selfReferencing();
		assertThrows(SerializeException.class, () -> session.write(self));
	}

	@Test void h05_prototext_nestedMapsAreUnchanged() throws Exception {
		var session = PrototextSerializer.create().detectRecursions().build().createSession().build();
		var out = session.write(m("a", m("b", m("c", 1))));
		assertTrue(out.contains("a"), out);
		assertTrue(out.contains("c"), out);
		assertEquals(0, session.indent);
	}

	@Test void h06_prototext_selfReferencingBeanIsIgnored() throws Exception {
		var session = PrototextSerializer.create().detectRecursions().ignoreRecursions().build().createSession().build();
		var node = new Node();
		node.name = "n";
		node.next = node;
		var out = session.write(node);
		assertTrue(out.contains("name"), out);
		assertEquals(0, session.indent);
	}

	@Test void h07_prototext_selfReferencingMapInListIsIgnored() throws Exception {
		var session = PrototextSerializer.create().detectRecursions().ignoreRecursions().build().createSession().build();
		var inner = new LinkedHashMap<String,Object>();
		inner.put("list", new ArrayList<Object>(List.of(inner)));
		session.write(inner);
		assertEquals(0, session.indent);
	}

	@Test void h01_prototext_nullPropertyIsPopped() throws Exception {
		var session = PrototextSerializer.create().build().createSession().build();
		session.write(new Bean());
		assertEquals(0, session.indent);
	}

	@Test void h02_prototext_ignoredRecursionIsPopped() throws Exception {
		var session = PrototextSerializer.create().detectRecursions().ignoreRecursions().build().createSession().build();
		session.write(selfReferencingList());
		assertEquals(0, session.indent);
	}

	//------------------------------------------------------------------------------------------------------------------
	// Cbor
	//------------------------------------------------------------------------------------------------------------------

	@Test void i01_cbor_nullPropertyIsPopped() throws Exception {
		var session = CborSerializer.create().build().createSession().build();
		session.write(new Bean());
		assertEquals(0, session.indent);
	}

	@Test void i02_cbor_ignoredRecursionIsPopped() throws Exception {
		var session = CborSerializer.create().detectRecursions().ignoreRecursions().build().createSession().build();
		session.write(selfReferencing());
		assertEquals(0, session.indent);
	}

	//------------------------------------------------------------------------------------------------------------------
	// MsgPack
	//------------------------------------------------------------------------------------------------------------------

	@Test void j01_msgpack_nullPropertyIsPopped() throws Exception {
		var session = MsgPackSerializer.create().build().createSession().build();
		session.write(new Bean());
		assertEquals(0, session.indent);
	}

	@Test void j02_msgpack_ignoredRecursionIsPopped() throws Exception {
		var session = MsgPackSerializer.create().detectRecursions().ignoreRecursions().build().createSession().build();
		session.write(selfReferencing());
		assertEquals(0, session.indent);
	}

	//------------------------------------------------------------------------------------------------------------------
	// Avro
	//------------------------------------------------------------------------------------------------------------------

	@Test void k01_avro_nullPropertyIsPopped() throws Exception {
		var session = AvroSerializer.create().build().createSession().build();
		session.write(new Bean());
		assertEquals(0, session.indent);
	}

	@Test void k02_avro_ignoredRecursionIsPopped() throws Exception {
		var session = AvroSerializer.create().detectRecursions().ignoreRecursions().build().createSession().build();
		session.write(selfReferencing());
		assertEquals(0, session.indent);
	}

	//------------------------------------------------------------------------------------------------------------------
	// Smile
	//------------------------------------------------------------------------------------------------------------------

	@Test void l01_smile_nullPropertyIsPopped() throws Exception {
		var session = SmileSerializer.create().build().createSession().build();
		session.write(new Bean());
		assertEquals(0, session.indent);
	}

	@Test void l02_smile_ignoredRecursionIsPopped() throws Exception {
		var session = SmileSerializer.create().detectRecursions().ignoreRecursions().build().createSession().build();
		session.write(selfReferencing());
		assertEquals(0, session.indent);
	}

	//------------------------------------------------------------------------------------------------------------------
	// Csv
	//------------------------------------------------------------------------------------------------------------------

	@Test void m01_csv_nullPropertyIsPopped() throws Exception {
		var session = CsvSerializer.create().build().createSession().build();
		session.write(new Bean());
		assertEquals(0, session.indent);
	}

	@Test void m02_csv_ignoredRecursionIsPopped() throws Exception {
		var session = CsvSerializer.create().detectRecursions().ignoreRecursions().build().createSession().build();
		session.write(selfReferencing());
		assertEquals(0, session.indent);
	}
}
