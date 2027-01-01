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

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;

import org.apache.juneau.*;
import org.apache.juneau.marshall.*;
import org.apache.juneau.marshall.parser.*;
import org.junit.jupiter.api.*;

/**
 * Tests for list elements of an undeclared element type, which are either text or a message with a bean type name.
 */
class ProtobufUntypedElements_Test extends TestBase {

	@Marshalled(typeName="chip")
	public static class Chip {
		public int size;
		public Chip() { /* Public no-arg constructor required for Juneau bean recognition. */ }
		public Chip(int size) { this.size = size; }
	}

	@Marshalled(dictionary={Chip.class})
	public static class Bag {
		public List<Object> items;
		public Bag() { /* Public no-arg constructor required for Juneau bean recognition. */ }
		public Bag(Object...items) { this.items = new ArrayList<>(Arrays.asList(items)); }
	}

	private static byte[] write(Object o) throws Exception {
		return ProtobufSerializer.create().addBeanTypes().addRootType().build().write(o);
	}

	@Test void a01_textAndBeansRoundTrip() throws Exception {
		var in = new Bag("hello", new Chip(3), "world", new Chip(4));
		var out = ProtobufParser.DEFAULT.read(write(in), Bag.class);
		assertEquals(4, out.items.size());
		assertEquals("hello", out.items.get(0));
		assertEquals(3, ((Chip)out.items.get(1)).size);
		assertEquals("world", out.items.get(2));
		assertEquals(4, ((Chip)out.items.get(3)).size);
	}

	@Test void a02_textOnly() throws Exception {
		var out = ProtobufParser.DEFAULT.read(ProtobufSerializer.DEFAULT.write(new Bag("a", "b")), Bag.class);
		assertEquals(List.of("a", "b"), out.items);
	}

	@Test void a03_beansWithoutTypeNamesStayText() throws Exception {
		var out = ProtobufParser.DEFAULT.read(ProtobufSerializer.DEFAULT.write(new Bag(new Chip(3))), Bag.class);
		assertEquals(1, out.items.size());
		assertInstanceOf(String.class, out.items.get(0));
	}

	@Test void a04_unknownTypeNameFails() throws Exception {
		var bytes = write(new Bag(new Chip(3)));
		// "chip" -> "chop": the type name is no longer in the dictionary.
		var i = new String(bytes, java.nio.charset.StandardCharsets.ISO_8859_1).indexOf("chip");
		bytes[i + 2] = 'o';
		var e = assertThrows(ParseException.class, () -> ProtobufParser.DEFAULT.read(bytes, Bag.class));
		assertTrue(e.getMessage().contains("Unknown bean type name 'chop'"), e.getMessage());
	}

	@Test void a05_textStartingWithInvalidTagIsText() throws Exception {
		// A lone 0x80 byte (an unterminated varint tag) is not a message, so it is read as text.
		var bytes = new byte[]{0x0A, 0x01, (byte)0x80};
		assertEquals(1, ProtobufParser.DEFAULT.read(bytes, Bag.class).items.size());
	}

	@Test void a06_emptyElementIsEmptyText() throws Exception {
		var out = ProtobufParser.DEFAULT.read(new byte[]{0x0A, 0x00}, Bag.class);
		assertEquals(List.of(""), out.items);
	}

	@Test void a07_textWithAnotherFirstFieldIsText() throws Exception {
		var out = ProtobufParser.DEFAULT.read(ProtobufSerializer.DEFAULT.write(new Bag("abc")), Bag.class);
		assertEquals(List.of("abc"), out.items);
	}

	@Test void a08_typeFieldWithWrongWireTypeIsText() throws Exception {
		// Tag for the type field number with wire type 0 (varint) instead of length-delimited.
		var bytes = new byte[]{0x0A, 0x05, (byte)0xF8, (byte)0xFF, (byte)0xFF, (byte)0xFF, 0x0F};
		assertEquals(1, ProtobufParser.DEFAULT.read(bytes, Bag.class).items.size());
	}
}
