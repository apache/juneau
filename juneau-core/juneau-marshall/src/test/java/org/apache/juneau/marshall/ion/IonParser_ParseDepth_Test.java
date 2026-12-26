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
 * Recursion-depth guard tests for {@link IonParserSession}.
 */
class IonParser_ParseDepth_Test extends TestBase {

	private static String nested(String open, String close, String leaf, int n) {
		var sb = new StringBuilder();
		for (var i = 0; i < n; i++)
			sb.append(open);
		sb.append(leaf);
		for (var i = 0; i < n; i++)
			sb.append(close);
		return sb.toString();
	}

	@Test void a01_deeplyNestedArraysFailWithParseException() {
		var bytes = nested("[", "]", "0", 1100);
		var e = assertThrows(ParseException.class, () -> IonParser.DEFAULT.read(bytes, Object.class));
		var msg = String.valueOf(e.getMessage());
		assertTrue(msg.contains("Maximum parse depth exceeded") || msg.contains("Depth too deep"), msg);
	}

	@Test void a02_deeplyNestedObjectsFailWithParseException() {
		var sb = new StringBuilder();
		for (var i = 0; i < 1100; i++)
			sb.append("{a:");
		sb.append("0");
		for (var i = 0; i < 1100; i++)
			sb.append("}");
		var bytes = sb.toString();
		assertThrows(ParseException.class, () -> IonParser.DEFAULT.read(bytes, Object.class));
	}

	@Test void a03_moderateNestingStillParses() throws Exception {
		Object o = IonParser.DEFAULT.read(nested("[", "]", "-3", 10), Object.class);
		for (var i = 0; i < 10; i++) {
			var l = (List<?>)o;
			assertEquals(1, l.size());
			o = l.get(0);
		}
		assertEquals(-3, o);
	}
}
