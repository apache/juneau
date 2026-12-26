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
package org.apache.juneau.marshall.stream;

import static org.junit.jupiter.api.Assertions.*;

import java.io.*;
import java.util.*;

import org.apache.juneau.marshall.json.*;
import org.junit.jupiter.api.*;

/**
 * Tests the nesting depth limit of {@link PojoWalker}.
 */
class PojoWalker_Depth_Test {

	private static Object nest(int depth) {
		Object o = "leaf";
		for (var i = 0; i < depth; i++)
			o = List.of(o);
		return o;
	}

	private static void walk(Object value) throws IOException {
		try (var w = new JsonTokenWriter(new StringWriter())) {
			PojoWalker.walk(w, value);
		}
	}

	@Test void a01_moderateNestingWalks() {
		assertDoesNotThrow(() -> walk(nest(100)));
	}

	@Test void a02_nestingAtLimitWalks() {
		assertDoesNotThrow(() -> walk(nest(PojoWalker.MAX_WALK_DEPTH)));
	}

	@Test void a03_nestingPastLimitFailsCleanly() {
		var tooDeep = nest(PojoWalker.MAX_WALK_DEPTH + 1);
		var e = assertThrows(IllegalStateException.class, () -> walk(tooDeep));
		assertTrue(e.getMessage().contains("Maximum walk depth exceeded"));
	}

	@Test void a04_deepMapNestingFailsCleanly() {
		Object o = "leaf";
		for (var i = 0; i < 100_000; i++) {
			var m = new LinkedHashMap<String,Object>();
			m.put("k", o);
			o = m;
		}
		var deep = o;
		assertThrows(IllegalStateException.class, () -> walk(deep));
	}
}
