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
package org.apache.juneau.marshall.annotated;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;

/**
 * Shared invariants for annotated binary output.
 */
final class TraceAsserts {

	private TraceAsserts() {}

	/** Asserts that the segments tile the bytes exactly with increasing offsets and positive lengths. */
	static void assertTiles(AnnotatedBinary ab) {
		var pos = 0L;
		for (var s : ab.segments()) {
			assertEquals(pos, s.offset(), "gap or overlap before " + s);
			assertTrue(s.length() > 0, "empty segment " + s);
			assertTrue(s.value() == null || s.value().length() <= BinaryTracer.MAX_VALUE_LENGTH, "value too long " + s);
			pos = s.end();
		}
		assertEquals(ab.bytes().length, pos);
	}

	/** Returns the segments as <c>offset:length:kind:detail</c> strings. */
	static List<String> summary(AnnotatedBinary ab) {
		var l = new ArrayList<String>();
		for (var s : ab.segments())
			l.add(s.offset() + ":" + s.length() + ":" + s.depth() + ":" + s.kind() + ":" + s.detail());
		return l;
	}

	/** Returns true if the segment is a RAW gap. */
	static boolean isRaw(BinarySegment s) {
		return s.kind() == BinaryKind.RAW;
	}
}
