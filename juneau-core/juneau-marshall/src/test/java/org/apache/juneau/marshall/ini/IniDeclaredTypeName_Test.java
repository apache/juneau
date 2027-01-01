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
package org.apache.juneau.marshall.ini;

import static org.junit.jupiter.api.Assertions.*;

import org.apache.juneau.*;
import org.apache.juneau.marshall.*;
import org.apache.juneau.marshall.parser.*;
import org.junit.jupiter.api.*;

/**
 * Tests that the type entry is written under the declared type's property name, which is where the parser reads it.
 */
class IniDeclaredTypeName_Test extends TestBase {

	@Marshalled(dictionary={Sub.class, Other.class})
	public static class Base {
		public String name;
	}

	@Marshalled(typeName="sub", typePropertyName="kind")
	public static class Sub extends Base {
		public int extra;
	}

	@Marshalled(typeName="other")
	public static class Other {
		public String name;
	}

	public static class Holder {
		public Base item;
	}

	private static Sub sub() {
		var s = new Sub();
		s.name = "n";
		s.extra = 3;
		return s;
	}

	@Test void a01_nestedSubtypeWithOwnTypePropertyName() throws Exception {
		var h = new Holder();
		h.item = sub();
		var out = IniSerializer.create().addBeanTypes().build().write(h);
		var r = IniParser.DEFAULT.read(out, Holder.class);
		assertInstanceOf(Sub.class, r.item);
		assertEquals(3, ((Sub)r.item).extra);
	}

	@Test void a02_unknownTypeNameKeepsDeclaredType() throws Exception {
		var r = IniParser.DEFAULT.read("[item]\n_type = zzz\nname = n\n", Holder.class);
		assertEquals(Base.class, r.item.getClass());
		assertEquals("n", r.item.name);
	}

	@Test void a03_unrelatedTypeNameKeepsDeclaredType() throws Exception {
		var r = IniParser.DEFAULT.read("[item]\n_type = other\nname = n\n", Holder.class);
		assertEquals(Base.class, r.item.getClass());
	}

	@Test void a04_rootSubtypeWithOwnTypePropertyNameReadThroughBase() throws Exception {
		var out = IniSerializer.create().addBeanTypes().addRootType().build().write(sub());
		assertTrue(out.contains("kind"), out);
		var r = IniParser.DEFAULT.read(out, Base.class);
		assertInstanceOf(Sub.class, r);
		assertEquals(3, ((Sub)r).extra);
		assertEquals("n", r.name);
	}

	@Test void a05_rootUnrelatedTypeNameIsNotResolved() {
		// 'other' resolves to a type that is not a Base, and 'kind' is then an unknown property of Base.
		assertThrows(ParseException.class, () -> IniParser.DEFAULT.read("kind = other\nname = n\n", Base.class));
	}

	@Test void a06_rootTypeNameUnderWrongKeyIsNotResolved() {
		assertThrows(ParseException.class, () -> IniParser.DEFAULT.read("foo = sub\nname = n\n", Base.class));
	}

	@Test void a07_rootBlankTypeValueIsSkipped() throws Exception {
		var r = IniParser.DEFAULT.read("name = \n", Base.class);
		assertEquals(Base.class, r.getClass());
	}

	@Test void a08_rootUnresolvableDeclaredNameEntryWithRuntimeNameEntry() throws Exception {
		var r = IniParser.DEFAULT.read("_type = zzz\nkind = sub\nname = n\nextra = 3\n", Base.class);
		assertInstanceOf(Sub.class, r);
		assertEquals(3, ((Sub)r).extra);
	}

	@Test void a09_rootNonAssignableDeclaredNameEntryWithRuntimeNameEntry() throws Exception {
		var r = IniParser.DEFAULT.read("_type = other\nkind = sub\nname = n\nextra = 3\n", Base.class);
		assertInstanceOf(Sub.class, r);
		assertEquals("n", r.name);
	}

	@Test void a10_rootUnresolvableDeclaredNameEntryAloneKeepsDeclaredType() throws Exception {
		var r = IniParser.DEFAULT.read("_type = zzz\nname = n\n", Base.class);
		assertEquals(Base.class, r.getClass());
	}

	@Test void a11_rootDeclaredNameEntryStillResolves() throws Exception {
		var r = IniParser.DEFAULT.read("_type = sub\nname = n\nextra = 3\n", Base.class);
		assertInstanceOf(Sub.class, r);
	}
}
