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
package org.apache.juneau.marshall.parquet;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;

import org.apache.juneau.*;
import org.apache.juneau.marshall.*;
import org.junit.jupiter.api.*;

/**
 * Regression tests for Parquet writer edge cases.
 *
 * <h2 class='section'>Coverage</h2>
 * <ul>
 * 	<li>Re-serializing parsed beans with list and map columns.
 * 	<li>Physical column type of nullable <c>Double</c> properties.
 * 	<li>Rows with empty or null maps and lists alongside populated rows.
 * 	<li>Null handling in optional columns.
 * </ul>
 */
@SuppressWarnings({
	"unchecked" // Parser returns raw types; explicit casts required for typed assertions
})
class ParquetWriterRegression_Test extends TestBase {

	public static class Row {
		public String name;
		public List<String> tags;
		public Map<String,String> attrs;
		public Double score;
	}

	private static Row row(String name, List<String> tags, Map<String,String> attrs, Double score) {
		var r = new Row();
		r.name = name;
		r.tags = tags;
		r.attrs = attrs;
		r.score = score;
		return r;
	}

	private static List<Row> rows() {
		var a = new LinkedHashMap<String,String>();
		a.put("k1", "v1");
		a.put("k2", "v2");
		return List.of(
			row("a", List.of("x", "y"), a, 1.5),
			row("b", List.of(), Map.of(), null),
			row("c", null, null, 2.5),
			row("d", List.of("z"), Map.of("k", "v"), null));
	}

	@Test
	void a01_reserializeParsedBeansWithListAndMapColumns() throws Exception {
		var bytes = ParquetSerializer.DEFAULT.write(rows());
		var parsed = (List<Row>) ParquetParser.DEFAULT.read(bytes, List.class, Row.class);
		var bytes2 = ParquetSerializer.DEFAULT.write(parsed);
		var parsed2 = (List<Row>) ParquetParser.DEFAULT.read(bytes2, List.class, Row.class);
		assertEquals(4, parsed2.size());
		assertEquals(List.of("x", "y"), parsed2.get(0).tags);
		assertEquals("v1", parsed2.get(0).attrs.get("k1"));
	}

	@Test
	void a02_manyRowsListAndMapColumns() throws Exception {
		var list = new ArrayList<Row>();
		for (var i = 0; i < 40; i++)
			list.add(row("n" + i, i % 3 == 0 ? List.of() : List.of("t" + i), i % 4 == 0 ? Map.of() : Map.of("k" + i, "v"), i % 2 == 0 ? null : (double)i));
		var bytes = ParquetSerializer.DEFAULT.write(list);
		var parsed = (List<Row>) ParquetParser.DEFAULT.read(bytes, List.class, Row.class);
		var parsed2 = (List<Row>) ParquetParser.DEFAULT.read(ParquetSerializer.DEFAULT.write(parsed), List.class, Row.class);
		assertEquals(40, parsed2.size());
	}

	@Test
	void b01_nullableDoubleSchemaIsDouble() {
		var b = new ParquetSchemaBuilder(MarshallingContext.DEFAULT, true, ParquetCycleHandling.NULL);
		var schema = b.buildSchema(MarshallingContext.DEFAULT.getClassMeta(Row.class));
		var score = schema.stream().filter(e -> e.path.endsWith(".score")).findFirst().orElseThrow();
		assertEquals(ParquetSchemaElement.TYPE_DOUBLE, score.type);
	}

	@Test
	void b02_nullableDoubleRoundTrips() throws Exception {
		var bytes = ParquetSerializer.DEFAULT.write(rows());
		var parsed = (List<Row>) ParquetParser.DEFAULT.read(bytes, List.class, Row.class);
		assertEquals(1.5, parsed.get(0).score);
		assertNull(parsed.get(1).score);
		assertEquals(2.5, parsed.get(2).score);
		assertNull(parsed.get(3).score);
	}

	@Test
	void a03_levelEncoderRandomSequencesRoundTrip() throws Exception {
		var rnd = new Random(42);
		for (var iter = 0; iter < 5000; iter++) {
			var bitWidth = 1 + rnd.nextInt(3);
			var max = (1 << bitWidth);
			var n = rnd.nextInt(60);
			var vals = new int[n];
			var enc = new RleBitPackingEncoder(bitWidth);
			for (var i = 0; i < n; i++) {
				vals[i] = rnd.nextInt(4) == 0 ? rnd.nextInt(max) : (i > 0 ? vals[i - 1] : 0);
				enc.writeInt(vals[i]);
			}
			var bytes = enc.toByteArray();
			var dec = new RleBitPackingDecoder(bytes, bitWidth);
			for (var i = 0; i < n; i++)
				assertEquals(vals[i], dec.readInt(), "iter=" + iter + " i=" + i);
		}
	}

	@Test
	void a04_emptyAndNullMapRowsKeepTheirSlot() throws Exception {
		var list = new ArrayList<Row>();
		for (var i = 0; i < 30; i++) {
			var m = new LinkedHashMap<String,String>();
			for (var j = 0; j < i % 11; j++)
				m.put("k" + j, "v" + j);
			var t = new ArrayList<String>();
			for (var j = 0; j < i % 9; j++)
				t.add("t" + j);
			list.add(row("n" + i, t, m, i % 2 == 0 ? null : (double)i));
		}
		var parsed = (List<Row>) ParquetParser.DEFAULT.read(ParquetSerializer.DEFAULT.write(list), List.class, Row.class);
		assertEquals(list.get(10).attrs, parsed.get(10).attrs);
		assertEquals(list.get(10).tags, parsed.get(10).tags);
		var parsed2 = (List<Row>) ParquetParser.DEFAULT.read(ParquetSerializer.DEFAULT.write(parsed), List.class, Row.class);
		assertEquals(30, parsed2.size());
		assertEquals(list.get(10).attrs, parsed2.get(10).attrs);
	}
}
