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
package org.apache.juneau.marshall.csv;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;

import org.apache.juneau.*;
import org.apache.juneau.commons.bean.*;
import org.apache.juneau.marshall.*;
import org.apache.juneau.marshall.serializer.*;
import org.apache.juneau.marshall.swap.spi.*;
import org.junit.jupiter.api.*;

/**
 * Tests for dynamic ({@code *}) bean properties written as columns and read back by {@link CsvSerializer} and {@link CsvParser}.
 */
class Csv_DynaProperties_Test extends TestBase {

	public static class Dyna {
		public int id;

		@BeanProp(name="*")
		public Map<String,String> extras = new LinkedHashMap<>();
	}

	private static Dyna dyna(int id, String... kv) {
		var b = new Dyna();
		b.id = id;
		for (var i = 0; i < kv.length; i += 2)
			b.extras.put(kv[i], kv[i + 1]);
		return b;
	}

	@Test void a01_dynamicKeysBecomeColumns() throws Exception {
		assertEquals("extra,id\nx,1\n", CsvSerializer.DEFAULT.write(List.of(dyna(1, "extra", "x"))).replace("\r", ""));
	}

	@Test void a02_keysAreUnionedAcrossRows() throws Exception {
		var csv = CsvSerializer.DEFAULT.write(List.of(dyna(1, "a", "x"), dyna(2, "b", "y")));
		assertEquals("a,b,id\nx,<NULL>,1\n<NULL>,y,2\n", csv.replace("\r", ""));
	}

	@Test void a03_nullRowWritesNullForEveryColumn() throws Exception {
		var l = new ArrayList<Dyna>();
		l.add(dyna(1, "a", "x"));
		l.add(null);
		assertEquals("a,id\nx,1\n<NULL>,<NULL>\n", CsvSerializer.DEFAULT.write(l).replace("\r", ""));
	}

	@Test void a04_roundTrip() throws Exception {
		var in = new Dyna[]{dyna(1, "a", "x", "b", "y"), dyna(2, "a", "z", "b", "w")};
		var csv = CsvSerializer.DEFAULT.write(in);
		var out = CsvParser.DEFAULT.read(csv, Dyna[].class);
		assertEquals(2, out.length);
		assertEquals(1, out[0].id);
		assertEquals(Map.of("a", "x", "b", "y"), out[0].extras);
		assertEquals(Map.of("a", "z", "b", "w"), out[1].extras);
	}

	@Test void a05_beanWithoutDynamicPropertyUnchanged() throws Exception {
		var b = new Csv_NestedDefault_Test.Child();
		b.name = "n";
		b.age = 2;
		assertEquals("age,name\n2,n\n", CsvSerializer.DEFAULT.write(List.of(b)).replace("\r", ""));
	}

	@Test void a06_rowsWithoutKeysWriteEmptyDynamicSet() throws Exception {
		assertEquals("id\n1\n", CsvSerializer.DEFAULT.write(List.of(dyna(1))).replace("\r", ""));
	}

	public static class SwappedDyna extends Dyna {}

	public static class SwappedDynaSwap extends StringSwap<SwappedDyna> {
		@Override
		public String swap(MarshallingSession session, SwappedDyna o) {
			return "swapped";
		}
	}

	@Test void a07_swappedRowsUseTheRawBean() throws Exception {
		var b = new SwappedDyna();
		b.id = 1;
		b.extras.put("k", "v");
		assertEquals("k,id\nv,1\n", CsvSerializer.create().swaps(SwappedDynaSwap.class).build().write(List.of(b)).replace("\r", ""));
	}

	@Test void a08_rowOfAnotherBeanTypeIsRejected() {
		var rows = List.of(dyna(1, "a", "x"), new Csv_NestedDefault_Test.Child());
		assertThrows(SerializeException.class, () -> CsvSerializer.DEFAULT.write(rows));
	}
}
