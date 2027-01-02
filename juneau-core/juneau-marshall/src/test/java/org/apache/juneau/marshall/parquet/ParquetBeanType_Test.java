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

import static org.apache.juneau.commons.utils.Shorts.*;
import static org.junit.jupiter.api.Assertions.*;

import java.util.*;

import org.apache.juneau.*;
import org.apache.juneau.marshall.*;
import org.apache.juneau.marshall.parser.*;
import org.apache.juneau.marshall.serializer.*;
import org.junit.jupiter.api.*;

/**
 * Tests for the bean type column of the parquet codec.
 */
class ParquetBeanType_Test extends TestBase {

	@Marshalled(dictionary={Circle.class, Square.class, Disc.class})
	public interface Shape {}

	@Marshalled(typeName="circle")
	public static class Circle implements Shape {
		public int radius;
		public Circle() { /* Public no-arg constructor required for Juneau bean recognition. */ }
		public Circle(int radius) { this.radius = radius; }
	}

	@Marshalled(typeName="square")
	public static class Square implements Shape {
		public int side;
		public Square() { /* Public no-arg constructor required for Juneau bean recognition. */ }
		public Square(int side) { this.side = side; }
	}

	@Marshalled(typeName="clash")
	public static class Clash implements Shape {
		public String radius;
		public Clash() { /* Public no-arg constructor required for Juneau bean recognition. */ }
	}

	@Marshalled(typeName="disc")
	public static class Disc implements Shape {
		public int radius;
		public Disc() { /* Public no-arg constructor required for Juneau bean recognition. */ }
	}

	@Marshalled(typeName="nested")
	public static class Nested implements Shape {
		public Square radius;
		public Nested() { /* Public no-arg constructor required for Juneau bean recognition. */ }
	}

	@Marshalled(dictionary=Square.class)
	public interface Other {}

	@Marshalled(typeName="tagged")
	public static class Tagged implements Shape {
		@SuppressWarnings("java:S116") // The field name is the name of the type column.
		public String _type;
		public Tagged() { /* Public no-arg constructor required for Juneau bean recognition. */ }
	}

	@Marshalled(typeName="odd", typePropertyName="kind")
	public static class Odd implements Shape {
		public int n;
		public Odd() { /* Public no-arg constructor required for Juneau bean recognition. */ }
	}

	private static final ParquetSerializer TYPED = ParquetSerializer.create().addBeanTypes().addRootType().build();

	@SuppressWarnings("unchecked")
	private static List<Shape> roundTrip(ParquetSerializer s, List<Shape> shapes) throws Exception {
		return (List<Shape>)ParquetParser.DEFAULT.read(s.write(shapes), List.class, Shape.class);
	}

	@Test
	void a01_mixedSubtypesRoundTrip() throws Exception {
		var out = roundTrip(TYPED, l(new Circle(1), new Square(2), new Circle(3)));
		assertEquals(3, out.size());
		assertEquals(1, ((Circle)out.get(0)).radius);
		assertEquals(2, ((Square)out.get(1)).side);
		assertEquals(3, ((Circle)out.get(2)).radius);
	}

	@Test
	void a02_singleSubtypeRowsCarryTheTypeColumn() throws Exception {
		var out = roundTrip(TYPED, l(new Circle(4)));
		assertEquals(4, ((Circle)out.get(0)).radius);
		assertTrue(TYPED.write(l(new Circle(4))).length > ParquetSerializer.DEFAULT.write(l(new Circle(4))).length);
	}

	@Test
	void a03_flagOffIsUnchangedAndMixedRowsStillFail() throws Exception {
		var plain = ParquetSerializer.create().build();
		assertArrayEquals(ParquetSerializer.DEFAULT.write(l(new Circle(1))), plain.write(l(new Circle(1))));
		var e = assertThrows(SerializeException.class, () -> ParquetSerializer.DEFAULT.write(l(new Circle(1), new Square(2))));
		assertTrue(e.getMessage().contains("must all be of the same bean type"), e.getMessage());
	}

	@Test
	@SuppressWarnings("unchecked")
	void a04_fileWithoutTypeColumnStillReads() throws Exception {
		var bytes = ParquetSerializer.DEFAULT.write(l(new Circle(8)));
		var out = (List<Circle>)ParquetParser.DEFAULT.read(bytes, List.class, Circle.class);
		assertEquals(8, out.get(0).radius);
	}

	@Test
	void a05_conflictingColumnTypesFailFast() {
		var e = assertThrows(SerializeException.class, () -> TYPED.write(l(new Circle(1), new Clash())));
		assertTrue(e.getMessage().contains("column 'radius' is declared differently"), e.getMessage());
		assertTrue(e.getMessage().contains("Circle") && e.getMessage().contains("Clash"), e.getMessage());
	}

	@Test
	void a06_propertyNamedLikeTheTypeColumnFails() {
		var e = assertThrows(SerializeException.class, () -> TYPED.write(l(new Tagged())));
		assertTrue(e.getMessage().contains("type column '_type'"), e.getMessage());
	}

	@Test
	void a07_rowsWithDifferentTypePropertyNamesFail() {
		var e = assertThrows(SerializeException.class, () -> TYPED.write(l(new Circle(1), new Odd())));
		assertTrue(e.getMessage().contains("one column"), e.getMessage());
	}

	@Test
	void a08_nullAndSiblingColumnsStayNull() throws Exception {
		var out = roundTrip(TYPED, l(new Square(5), null, new Circle(6)));
		assertEquals(5, ((Square)out.get(0)).side);
		assertNull(out.get(1));
		assertEquals(6, ((Circle)out.get(2)).radius);
	}

	@Test
	void a09_addBeanTypesParquetOption() throws Exception {
		var s = ParquetSerializer.create().addBeanTypesParquet(true).build();
		var out = roundTrip(s, l(new Circle(1), new Square(2)));
		assertEquals(2, ((Square)out.get(1)).side);
	}

	@Test
	void a10_singleBeanRoot() throws Exception {
		var out = ParquetParser.DEFAULT.read(TYPED.write(new Circle(9)), Shape.class);
		assertEquals(9, ((Circle)out).radius);
	}

	@Test
	void a11_identicalSharedColumnIsWrittenOnce() throws Exception {
		var out = roundTrip(TYPED, l(new Circle(1), new Disc()));
		assertEquals(1, ((Circle)out.get(0)).radius);
		assertInstanceOf(Disc.class, out.get(1));
	}

	@Test
	void a12_sameColumnNameWithDifferentShapeFails() {
		var e = assertThrows(SerializeException.class, () -> TYPED.write(l(new Circle(1), new Nested())));
		assertTrue(e.getMessage().contains("column 'radius' is declared differently"), e.getMessage());
	}

	@Test
	@SuppressWarnings("unchecked")
	void a13_typeNameUnknownToTheTargetTypeIsNotResolved() throws Exception {
		var bytes = TYPED.write(l(new Circle(1)));
		assertThrows(ParseException.class, () -> ParquetParser.DEFAULT.read(bytes, List.class, Other.class));
	}

	@Test
	void a14_nullElementOfPolymorphicListKeepsNullAndAddsNoValueColumn() throws Exception {
		var bytes = TYPED.write(l(new Circle(1), null, new Square(2)));
		var out = roundTrip(TYPED, l(new Circle(1), null, new Square(2)));
		assertEquals(3, out.size());
		assertEquals(1, ((Circle)out.get(0)).radius);
		assertNull(out.get(1));
		assertEquals(2, ((Square)out.get(2)).side);
		var text = new String(bytes, java.nio.charset.StandardCharsets.ISO_8859_1);
		assertFalse(text.contains("value"), "spurious value column");
		assertTrue(text.contains("_null"));
	}

	@Test
	void a15_listWithoutNullIsUnchanged() throws Exception {
		var bytes = TYPED.write(l(new Circle(1), new Square(2)));
		assertFalse(new String(bytes, java.nio.charset.StandardCharsets.ISO_8859_1).contains("_null"));
	}
}
