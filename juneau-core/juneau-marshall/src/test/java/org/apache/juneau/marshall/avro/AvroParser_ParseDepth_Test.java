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
package org.apache.juneau.marshall.avro;

import static org.apache.juneau.marshall.avro.AvroVectors.*;
import static org.junit.jupiter.api.Assertions.*;

import java.util.*;

import org.apache.juneau.*;
import org.apache.juneau.marshall.parser.*;
import org.junit.jupiter.api.*;

/**
 * Recursion-depth guard tests for {@link AvroParserSession}.
 *
 * <p>
 * A recursive schema lets a short schema describe arbitrarily deep data, so the parse depth is bounded at parse time.
 */
class AvroParser_ParseDepth_Test extends TestBase {

	private static final String NODE = "{\"type\":\"record\",\"name\":\"N\",\"fields\":[{\"name\":\"next\",\"type\":[\"null\",\"N\"]}]}";
	private static final String LIST = "{\"type\":\"record\",\"name\":\"L\",\"fields\":[{\"name\":\"kids\",\"type\":{\"type\":\"array\",\"items\":\"L\"}}]}";
	private static final String MAP = "{\"type\":\"record\",\"name\":\"M\",\"fields\":[{\"name\":\"kids\",\"type\":{\"type\":\"map\",\"values\":\"M\"}}]}";

	public static class Node {
		public Node next;
	}

	private static byte[] nodes(int n) {
		var out = new java.io.ByteArrayOutputStream();
		for (var i = 0; i < n; i++)
			out.writeBytes(lng(1));
		out.writeBytes(lng(0));
		return container(NODE, "single", 1, out.toByteArray());
	}

	private static byte[] lists(int n) {
		var out = new java.io.ByteArrayOutputStream();
		for (var i = 0; i < n; i++)
			out.writeBytes(cat(lng(1)));
		out.writeBytes(lng(0));
		for (var i = 0; i < n; i++)
			out.writeBytes(lng(0));
		return container(LIST, "single", 1, out.toByteArray());
	}

	private static byte[] maps(int n) {
		var out = new java.io.ByteArrayOutputStream();
		for (var i = 0; i < n; i++)
			out.writeBytes(cat(lng(1), str("k")));
		out.writeBytes(lng(0));
		for (var i = 0; i < n; i++)
			out.writeBytes(lng(0));
		return container(MAP, "single", 1, out.toByteArray());
	}

	private static void assertDepth(Throwable e) {
		assertTrue(String.valueOf(e.getMessage()).contains("Maximum parse depth exceeded"), String.valueOf(e.getMessage()));
	}

	@Test void a01_deeplyNestedRecordsFail() {
		var bytes = nodes(5000);
		assertDepth(assertThrows(ParseException.class, () -> AvroParser.DEFAULT.read(bytes, Object.class)));
		assertDepth(assertThrows(ParseException.class, () -> AvroParser.DEFAULT.read(bytes, Node.class)));
	}

	@Test void a02_deeplyNestedArraysFail() {
		var bytes = lists(5000);
		assertDepth(assertThrows(ParseException.class, () -> AvroParser.DEFAULT.read(bytes, Object.class)));
	}

	@Test void a03_deeplyNestedMapsFail() {
		var bytes = maps(5000);
		assertDepth(assertThrows(ParseException.class, () -> AvroParser.DEFAULT.read(bytes, Object.class)));
	}

	@Test void a04_moderateNestingStillParses() throws Exception {
		Object o = AvroParser.DEFAULT.read(nodes(10), Object.class);
		var depth = 0;
		while (o instanceof Map<?,?> m && m.get("next") != null) {
			o = m.get("next");
			depth++;
		}
		assertEquals(10, depth);
		var n = AvroParser.DEFAULT.read(nodes(10), Node.class);
		depth = 0;
		while (n.next != null) {
			n = n.next;
			depth++;
		}
		assertEquals(10, depth);
	}
}
