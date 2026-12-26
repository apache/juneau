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
package org.apache.juneau.marshall.ion;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;

import org.apache.juneau.*;
import org.apache.juneau.marshall.parser.*;
import org.junit.jupiter.api.*;

/**
 * Recursion-depth guard tests for {@link IonBinaryParserSession}.
 */
class IonBinaryParser_ParseDepth_Test extends TestBase {

	private static byte[] varUInt(int n) {
		var out = new java.io.ByteArrayOutputStream();
		var groups = new ArrayList<Integer>();
		do {
			groups.add(0, n & 0x7F);
			n >>>= 7;
		} while (n > 0);
		for (var g = 0; g < groups.size(); g++)
			out.write(groups.get(g) | (g == groups.size() - 1 ? 0x80 : 0));
		return out.toByteArray();
	}

	private static byte[] wrap(int typeNibble, byte[] content, boolean field) {
		var out = new java.io.ByteArrayOutputStream();
		out.write((typeNibble << 4) | 0xE);
		out.writeBytes(varUInt(content.length + (field ? 1 : 0)));
		if (field)
			out.write(0x84);
		out.writeBytes(content);
		return out.toByteArray();
	}

	private static byte[] nested(boolean struct, byte[] leaf, int n) {
		var cur = leaf;
		for (var i = 0; i < n; i++)
			cur = wrap(struct ? 0xD : 0xB, cur, struct);
		var out = new java.io.ByteArrayOutputStream();
		out.writeBytes(new byte[] {(byte)0xE0, 1, 0, (byte)0xEA});
		out.writeBytes(cur);
		return out.toByteArray();
	}

	private static void assertDepthError(byte[] bytes) {
		var e = assertThrows(ParseException.class, () -> IonBinaryParser.DEFAULT.read(bytes, Object.class));
		var msg = String.valueOf(e.getMessage());
		assertTrue(msg.contains("Maximum parse depth exceeded") || msg.contains("Depth too deep"), msg);
	}

	@Test void a01_deeplyNestedArraysFailWithParseException() {
		assertDepthError(nested(false, new byte[] {0x20}, 1100));
	}

	@Test void a02_deeplyNestedObjectsFailWithParseException() {
		assertDepthError(nested(true, new byte[] {0x20}, 1100));
	}

	@Test void a03_moderateNestingStillParses() throws Exception {
		Object o = IonBinaryParser.DEFAULT.read(nested(false, new byte[] {0x31, 3}, 10), Object.class);
		for (var i = 0; i < 10; i++) {
			var l = (List<?>)o;
			assertEquals(1, l.size());
			o = l.get(0);
		}
		assertEquals(-3, o);
	}
}
