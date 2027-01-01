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
import org.apache.juneau.marshall.*;
import org.junit.jupiter.api.*;

/**
 * Tests for reading <c>byte[]</c> values, at the root and nested in cell notation, and typed root rows.
 */
class CsvParser_ByteArrays_Test extends TestBase {

	public static class Holder {
		public byte[][] twoD;
		public List<byte[]> list;
		public Map<String,byte[]> map;
		public Object any;
		public Inner inner;
		public List<Inner> inners;
		public List<Optional<byte[]>> optList;
		public Map<String,Optional<byte[]>> optMap;
	}

	public static class Inner {
		public byte[] data;
	}

	@Marshalled(dictionary = {Circle.class})
	public interface Shape {}

	@Marshalled(typeName = "Circle")
	public static class Circle implements Shape {
		public int radius;
	}

	private static final byte[] ONE_TWO_THREE = {1, 2, 3};
	private static final byte[] FOUR_FIVE_SIX = {4, 5, 6};

	private static final CsvParser PARSER = CsvParser.create().ignoreUnknownBeanProperties().build();

	//====================================================================================================
	// a - Root byte[]
	//====================================================================================================

	@Test void a01_rootByteArray_singleCell() throws Exception {
		assertArrayEquals(ONE_TWO_THREE, PARSER.read("value\nAQID\n", byte[].class));
	}

	@Test void a02_rootByteArray_valueColumnNotFirst() throws Exception {
		assertArrayEquals(ONE_TWO_THREE, PARSER.read("other,value\nx,AQID\n", byte[].class));
	}

	@Test void a03_rootByteArray_firstColumnWhenNoValueHeader() throws Exception {
		assertArrayEquals(ONE_TWO_THREE, PARSER.read("data\nAQID\n", byte[].class));
	}

	@Test void a04_rootByteArray_headerOnly() throws Exception {
		assertNull(PARSER.read("value\n", byte[].class));
	}

	@Test void a05_rootByteArray_rowShorterThanValueColumn() throws Exception {
		assertNull(PARSER.read("a,value\nx\n", byte[].class));
	}

	@Test void a06_rootByteArray_roundTrip() throws Exception {
		var csv = CsvSerializer.DEFAULT.writeToString(ONE_TWO_THREE);
		assertArrayEquals(ONE_TWO_THREE, PARSER.read(csv, byte[].class));
	}

	//====================================================================================================
	// b - Nested byte[] in cell notation
	//====================================================================================================

	@Test void b01_twoDimensional() throws Exception {
		var r = PARSER.read("twoD\n[AQID;BAUG;<NULL>]\n", Holder.class);
		assertEquals(3, r.twoD.length);
		assertArrayEquals(ONE_TWO_THREE, r.twoD[0]);
		assertArrayEquals(FOUR_FIVE_SIX, r.twoD[1]);
		assertNull(r.twoD[2]);
	}

	@Test void b02_list() throws Exception {
		var r = PARSER.read("list\n[AQID;BAUG]\n", Holder.class);
		assertEquals(2, r.list.size());
		assertArrayEquals(ONE_TWO_THREE, r.list.get(0));
		assertArrayEquals(FOUR_FIVE_SIX, r.list.get(1));
	}

	@Test void b03_map() throws Exception {
		var r = PARSER.read("map\n{a:AQID;b:<NULL>}\n", Holder.class);
		assertArrayEquals(ONE_TWO_THREE, r.map.get("a"));
		assertNull(r.map.get("b"));
	}

	@Test void b04_beanProperty() throws Exception {
		var r = PARSER.read("inner\n{data:AQID}\n", Holder.class);
		assertArrayEquals(ONE_TWO_THREE, r.inner.data);
	}

	@Test void b05_listOfBeans() throws Exception {
		var r = PARSER.read("inners\n[{data:AQID};{data:BAUG}]\n", Holder.class);
		assertArrayEquals(ONE_TWO_THREE, r.inners.get(0).data);
		assertArrayEquals(FOUR_FIVE_SIX, r.inners.get(1).data);
	}

	@Test void b06_emptyElementKeptAsEmptyArray() throws Exception {
		var r = PARSER.read("list\n[;AQID]\n", Holder.class);
		assertEquals(0, r.list.get(0).length);
		assertArrayEquals(ONE_TWO_THREE, r.list.get(1));
	}

	@Test void b07_unknownBeanKeyIsLeftAlone() throws Exception {
		var r = PARSER.read("inner\n{data:AQID;nope:x}\n", Holder.class);
		assertArrayEquals(ONE_TWO_THREE, r.inner.data);
	}

	@Test void b08_objectTargetsAreNotDecoded() throws Exception {
		assertEquals("AQID", ((Map<?,?>)PARSER.read("any\n{k:AQID}\n", Holder.class).any).get("k"));
		assertEquals(List.of("AQID"), PARSER.read("any\n[AQID]\n", Holder.class).any);
	}

	@Test void b09_roundTrip() throws Exception {
		var in = new Holder();
		in.twoD = new byte[][]{ONE_TWO_THREE, null};
		in.list = List.of(ONE_TWO_THREE, FOUR_FIVE_SIX);
		in.map = Map.of("a", ONE_TWO_THREE);
		in.inner = new Inner();
		in.inner.data = FOUR_FIVE_SIX;
		var out = PARSER.read(CsvSerializer.DEFAULT.writeToString(in), Holder.class);
		assertArrayEquals(ONE_TWO_THREE, out.twoD[0]);
		assertNull(out.twoD[1]);
		assertArrayEquals(FOUR_FIVE_SIX, out.list.get(1));
		assertArrayEquals(ONE_TWO_THREE, out.map.get("a"));
		assertArrayEquals(FOUR_FIVE_SIX, out.inner.data);
	}

	//====================================================================================================
	// c - Typed root row
	//====================================================================================================

	@Test void c01_interfaceRoot_resolvedFromTypeColumn() throws Exception {
		var r = PARSER.read("radius,_type\n9,Circle\n", Shape.class);
		assertInstanceOf(Circle.class, r);
		assertEquals(9, ((Circle)r).radius);
	}

	@Test void c02_interfaceRoot_roundTripWithBeanTypes() throws Exception {
		var csv = CsvSerializer.create().addBeanTypes().addRootType().build().writeToString(new Circle());
		assertInstanceOf(Circle.class, PARSER.read(csv, Shape.class));
	}

	@Test void d01_optionalNestedValuesAreDecoded() throws Exception {
		var r = PARSER.read("optList\n[AQID;BAUG]\n", Holder.class);
		assertArrayEquals(ONE_TWO_THREE, r.optList.get(0).get());
		assertArrayEquals(FOUR_FIVE_SIX, r.optList.get(1).get());
		assertArrayEquals(ONE_TWO_THREE, PARSER.read("optMap\n{a:AQID}\n", Holder.class).optMap.get("a").get());
	}
}
