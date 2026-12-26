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
package org.apache.juneau.marshall.javaprops;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;

import org.apache.juneau.*;
import org.junit.jupiter.api.*;

class JavaPropsParser_TypedConversion_Test extends TestBase {

	public static class A {
		public int f1;
	}

	public static class B {
		public List<List<A>> f3;
		public List<A[]> f4;
		public List<List<List<A>>> f5;
		public Map<String,List<A>> f6;
	}

	@Test void a01_nestedGenericCollectionsConvertElements() throws Exception {
		var b = JavaPropsParser.DEFAULT.read("f3[0][0].f1=3\nf4[0][0].f1=4\nf5[0][0][0].f1=5\nf6.k[0].f1=6\n", B.class);
		assertEquals(3, b.f3.get(0).get(0).f1);
		assertEquals(4, b.f4.get(0)[0].f1);
		assertEquals(5, b.f5.get(0).get(0).get(0).f1);
		assertEquals(6, b.f6.get("k").get(0).f1);
	}

	@Test void a02_nullKeyRejected() {
		var m = new LinkedHashMap<String,String>();
		m.put(null, "x");
		var e = assertThrows(Exception.class, () -> JavaPropsSerializer.DEFAULT.write(m));
		assertTrue(e.getMessage().contains("Null map key"), e.getMessage());
	}
}
