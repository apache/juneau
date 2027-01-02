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
package org.apache.juneau.marshall.protobuf;

import static org.apache.juneau.commons.utils.Shorts.*;
import static org.junit.jupiter.api.Assertions.*;

import java.io.*;
import java.util.*;

import org.apache.juneau.*;
import org.apache.juneau.marshall.*;
import org.apache.juneau.marshall.parser.*;
import org.apache.juneau.marshall.serializer.*;
import org.junit.jupiter.api.*;

/**
 * Tests for the bean type name field of the protobuf codec.
 */
class ProtobufBeanType_Test extends TestBase {

	@Marshalled(dictionary={Circle.class, Square.class})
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

	public static class Holder {
		public Shape shape;
		public List<Shape> shapes;
		public Map<String,Shape> byName;
		public Holder() { /* Public no-arg constructor required for Juneau bean recognition. */ }
	}

	@Marshalled(dictionary={Derived.class}, typeName="base")
	public static class Base {
		public int x;
		public Base() { /* Public no-arg constructor required for Juneau bean recognition. */ }
	}

	@Marshalled(typeName="derived")
	public static class Derived extends Base {
		public int y;
		public Derived() { /* Public no-arg constructor required for Juneau bean recognition. */ }
	}

	public static class BaseHolder {
		public Base base;
		public BaseHolder() { /* Public no-arg constructor required for Juneau bean recognition. */ }
	}

	public static class Reserved {
		@Protobuf(fieldNumber=536870911)
		public int x;
		public Reserved() { /* Public no-arg constructor required for Juneau bean recognition. */ }
	}

	private static final ProtobufSerializer TYPED = ProtobufSerializer.create().addBeanTypes().addRootType().build();
	private static final ProtobufParser PARSER = ProtobufParser.DEFAULT;

	@Test
	void a01_interfaceRoot() throws IOException {
		var bytes = TYPED.write(new Circle(3));
		var o = PARSER.read(bytes, Shape.class);
		assertInstanceOf(Circle.class, o);
		assertEquals(3, ((Circle)o).radius);
	}

	@Test
	void a02_interfacePropertyListAndMap() throws IOException {
		var h = new Holder();
		h.shape = new Square(4);
		h.shapes = l(new Circle(1), new Square(2));
		h.byName = new LinkedHashMap<>();
		h.byName.put("c", new Circle(5));
		var h2 = PARSER.read(TYPED.write(h), Holder.class);
		assertEquals(4, ((Square)h2.shape).side);
		assertEquals(2, h2.shapes.size());
		assertEquals(1, ((Circle)h2.shapes.get(0)).radius);
		assertEquals(2, ((Square)h2.shapes.get(1)).side);
		assertEquals(5, ((Circle)h2.byName.get("c")).radius);
	}

	@Test
	void a03_concreteDeclaredTypeWithSubclassValue() throws IOException {
		var d = new Derived();
		d.x = 1;
		d.y = 2;
		var bh = new BaseHolder();
		bh.base = d;
		var bh2 = PARSER.read(TYPED.write(bh), BaseHolder.class);
		assertInstanceOf(Derived.class, bh2.base);
		assertEquals(2, ((Derived)bh2.base).y);
		assertEquals(1, bh2.base.x);
	}

	@Test
	void a04_flagOffIsUnchanged() {
		var h = new Holder();
		h.shape = new Square(4);
		var typed = TYPED.write(h);
		var plain = ProtobufSerializer.DEFAULT.write(h);
		assertTrue(typed.length > plain.length);
		// Without the flag the bytes are just the plain message.
		assertNotEquals((byte)0xFA, plain[0]);
	}

	@Test
	void a05_customTypeFieldNumber() throws IOException {
		var s = ProtobufSerializer.create().addBeanTypes().addRootType().typeFieldNumber(99).build();
		var p = ProtobufParser.create().typeFieldNumber(99).build();
		var bytes = s.write(new Circle(7));
		assertEquals((byte)0x9A, bytes[0]);
		assertEquals(0x06, bytes[1]);
		assertEquals(7, ((Circle)p.read(bytes, Shape.class)).radius);
		assertEquals(99, s.getTypeFieldNumber());
		assertEquals(99, p.getTypeFieldNumber());
	}

	@Test
	void a06_typeFieldAfterNumberedFields() throws IOException {
		// Message with radius (field 1) first, then the type field.
		var w = new java.io.ByteArrayOutputStream();
		var pw = new ProtobufWriter(w);
		pw.writeTag(1, WireType.VARINT);
		pw.writeVarint(9);
		pw.writeTag(ProtobufClassMeta.MAX_FIELD_NUMBER, WireType.LEN);
		pw.writeString("circle");
		pw.flush();
		var o = PARSER.read(w.toByteArray(), Shape.class);
		assertEquals(9, ((Circle)o).radius);
	}

	@Test
	void a07_unknownTypeNameFails() {
		var w = new java.io.ByteArrayOutputStream();
		var pw = new ProtobufWriter(w);
		pw.writeTag(ProtobufClassMeta.MAX_FIELD_NUMBER, WireType.LEN);
		pw.writeString("nope");
		pw.flush();
		var bytes = w.toByteArray();
		var e = assertThrows(ParseException.class, () -> PARSER.read(bytes, Shape.class));
		assertTrue(e.getMessage().contains("Unknown bean type name 'nope'"), e.getMessage());
	}

	@Test
	void a08_missingTypeNameForInterfaceFails() {
		var bytes = ProtobufSerializer.DEFAULT.write(new Circle(3));
		var e = assertThrows(ParseException.class, () -> PARSER.read(bytes, Shape.class));
		assertTrue(e.getMessage().contains("has no bean type name"), e.getMessage());
	}

	@Test
	void a09_reservedFieldNumberIsRejected() {
		var reserved = new Reserved();
		var e = assertThrows(SerializeException.class, () -> ProtobufSerializer.DEFAULT.write(reserved));
		assertTrue(e.getMessage().contains("reserved for the bean type name"), e.getMessage());
	}

	@Test
	void a10_invalidTypeFieldNumberIsRejected() {
		var serializerBuilder = ProtobufSerializer.create();
		var parserBuilder = ProtobufParser.create();
		assertThrows(IllegalArgumentException.class, () -> serializerBuilder.typeFieldNumber(0));
		assertThrows(IllegalArgumentException.class, () -> serializerBuilder.typeFieldNumber(19500));
		assertThrows(IllegalArgumentException.class, () -> parserBuilder.typeFieldNumber(536870912));
		assertTrue(ProtobufClassMeta.isValidTypeFieldNumber(1));
		assertTrue(ProtobufClassMeta.isValidTypeFieldNumber(536870911));
	}

	@Test
	void a11_sameTypeIsNotTagged() {
		// A declared type identical to the runtime type never carries a type name.
		var plain = ProtobufSerializer.create().addBeanTypes().build();
		assertArrayEquals(ProtobufSerializer.DEFAULT.write(new Circle(3)), plain.write(new Circle(3)));
	}

	@Test
	void a12_configAnnotation() {
		@ProtobufConfig(typeFieldNumber="77")
		class C {}
		var s = ProtobufSerializer.create().applyAnnotations(C.class).build();
		var p = ProtobufParser.create().applyAnnotations(C.class).build();
		assertEquals(77, s.getTypeFieldNumber());
		assertEquals(77, p.getTypeFieldNumber());
	}

	@Test
	void a13_serializerAndParserCopyKeepTypeFieldNumber() {
		assertEquals(5, ProtobufSerializer.create().typeFieldNumber(5).build().copy().build().getTypeFieldNumber());
		assertEquals(5, ProtobufParser.create().typeFieldNumber(5).build().copy().build().getTypeFieldNumber());
	}
}
