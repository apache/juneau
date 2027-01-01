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
 * Tests that a bean element of a list binds the subtype named in the enclosing property's dictionary.
 */
class HoconPropertyDictionary_Test extends TestBase {

	public static class Base {
		public String name;
	}

	@Marshalled(typeName="sub")
	public static class Sub extends Base {
		public int extra;
	}

	public static class Holder {
		@MarshalledProp(dictionary={Sub.class})
		public List<Base> items;
	}

	@Test void a01_listElementBindsSubtypeFromPropertyDictionary() throws Exception {
		var sub = new Sub();
		sub.name = "n";
		sub.extra = 4;
		var h = new Holder();
		h.items = new ArrayList<>(List.of(sub));
		var out = HoconSerializer.create().ws().addBeanTypes().build().write(h);
		var r = HoconParser.DEFAULT.read(out, Holder.class);
		assertInstanceOf(Sub.class, r.items.get(0));
		assertEquals(4, ((Sub)r.items.get(0)).extra);
	}
}
