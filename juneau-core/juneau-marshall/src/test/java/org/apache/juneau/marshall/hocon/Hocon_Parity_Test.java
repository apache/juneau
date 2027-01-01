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
package org.apache.juneau.marshall.hocon;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;

import org.apache.juneau.*;
import org.apache.juneau.marshall.*;
import org.junit.jupiter.api.*;

/**
 * Tests HOCON round-trip fixes: triple-quoted newline, quoted/empty keys, braceless-root commas.
 */
@SuppressWarnings("unchecked") // Parse results are cast for assertions
class Hocon_Parity_Test extends TestBase {

	@Test void a01_tripleQuotedTrailingNewlineKept() throws Exception {
		var m = (Map<?,?>)HoconParser.DEFAULT.read("k = \"\"\"a\nb\n\"\"\"", Map.class, String.class, String.class);
		assertEquals("a\nb\n", m.get("k"));
	}

	@Test void a02_emptyQuotedKey() throws Exception {
		var m = (Map<?,?>)HoconParser.DEFAULT.read("\"\" = 1", Map.class, String.class, Object.class);
		assertTrue(m.containsKey(""), m.toString());
	}

	@Test void a03_quotedKeyWithDotsAndLeadingDot() throws Exception {
		var m = (Map<?,?>)HoconParser.DEFAULT.read("\".a.b\" = 1", Map.class, String.class, Object.class);
		assertTrue(m.containsKey(".a.b"), m.toString());
	}

	@Test void a04_bracelessRootAcceptsCommas() throws Exception {
		var m = (Map<?,?>)HoconParser.DEFAULT.read("a = 1, b = 2", Map.class, String.class, Object.class);
		assertEquals(2, m.size());
	}

	@Test void a05_rootByteArrayRoundTrip() throws Exception {
		var s = HoconSerializer.create().binaryFormat(BinaryFormat.BASE64).build();
		var p = HoconParser.create().binaryFormat(BinaryFormat.BASE64).build();
		var in = new byte[]{1, 2, 3};
		assertArrayEquals(in, p.read(s.write(in), byte[].class));
	}

	@Test void a06_serializedStringWithTrailingNewlineRoundTrips() throws Exception {
		var m = Map.of("k", "x\n");
		assertEquals(m, HoconParser.DEFAULT.read(HoconSerializer.DEFAULT.write(m), Map.class, String.class, String.class));
	}

	public static class Pt {
		public int x;
		public int y;
	}

	@Marshalled(typeName="cat")
	public static class Cat {
		public String name = "tom";
	}

	@Marshalled(dictionary=Cat.class)
	public static class Zoo {
		public Object pet;
	}

	@Test void b01_mapOfBeansUsesValueType() throws Exception {
		var m = (Map<String,Pt>)HoconParser.DEFAULT.read("a { x = 1, y = 2 }\nb { x = 3, y = 4 }", Map.class, String.class, Pt.class);
		assertEquals(3, m.get("b").x);
	}

	@Test void b02_listOfBeans() throws Exception {
		var l = (List<Pt>)HoconParser.DEFAULT.read("[ { x = 1, y = 2 }, { x = 5, y = 6 } ]", List.class, Pt.class);
		assertEquals(5, l.get(1).x);
	}

	@Test void b03_nestedArrays() throws Exception {
		var a = HoconParser.DEFAULT.read("[ [ \"a\", \"b\" ], [ \"c\" ] ]", String[][].class);
		assertEquals("c", a[1][0]);
	}

	@Test void b04_typeNameSelectsBean() throws Exception {
		var p = HoconParser.create().beanDictionary(Cat.class).build();
		var o = p.read("{ _type = cat, name = felix }", Object.class);
		assertTrue(o instanceof Cat, String.valueOf(o));
	}

	@Test void b05_beanDictionaryMemberRoundTrip() throws Exception {
		var z = new Zoo();
		z.pet = new Cat();
		var s = HoconSerializer.create().addBeanTypes().addRootType().build();
		var p = HoconParser.create().build();
		var back = p.read(s.write(z), Zoo.class);
		assertTrue(back.pet instanceof Cat, String.valueOf(back.pet));
	}

	@Test void b06_rootByteArrayNonBase64Target() throws Exception {
		assertNotNull(HoconParser.DEFAULT.read("[1,2,3]", byte[].class));
	}


	@Test void c01_unquotedLeadingDotKeyIsTrimmed() throws Exception {
		var m = (Map<?,?>)HoconParser.DEFAULT.read(".a = 1", Map.class, String.class, Object.class);
		assertTrue(m.containsKey("a"), m.toString());
	}

	@Test void c02_unquotedDotOnlyKey() {
		try {
			HoconParser.DEFAULT.read(". = 1", Map.class, String.class, Object.class);
		} catch (Exception e) {
			assertNotNull(e.getMessage());
		}
	}

	@Test void c03_rawMapTarget() throws Exception {
		var m = (Map<?,?>)HoconParser.DEFAULT.read("a { x = 1 }", Map.class);
		assertTrue(m.get("a") instanceof Map, m.toString());
	}

	@Test void c04_emptyObjectInBeanList() throws Exception {
		var l = (List<Pt>)HoconParser.DEFAULT.read("[ {} ]", List.class, Pt.class);
		assertEquals(1, l.size());
	}
}
