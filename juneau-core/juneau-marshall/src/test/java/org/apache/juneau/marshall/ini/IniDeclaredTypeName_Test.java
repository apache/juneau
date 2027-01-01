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
}
