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

import static org.apache.juneau.marshall.annotated.TraceAsserts.*;
import static org.junit.jupiter.api.Assertions.*;

import java.io.*;
import java.util.*;

import org.apache.juneau.*;
import org.junit.jupiter.api.*;

class BinaryTracer_Test extends TestBase {

	@Test
	void a01_single_segment() throws Exception {
		var segs = new ArrayList<BinarySegment>();
		var t = new BinaryTracer(segs::add);
		var os = t.wrap(new ByteArrayOutputStream());
		var s = t.begin();
		os.write(0x18);
		os.write(0x1E);
		t.end(s, BinaryKind.INTEGER, "uint", "30");
		t.finish();
		assertEquals(1, segs.size());
		assertEquals(0, segs.get(0).offset());
		assertEquals(2, segs.get(0).length());
		assertEquals("30", segs.get(0).value());
	}

	@Test
	void a02_label_is_one_shot() throws Exception {
		var segs = new ArrayList<BinarySegment>();
		var t = new BinaryTracer(segs::add);
		var os = t.wrap(new ByteArrayOutputStream());
		t.label(BinaryRole.VALUE, "x");
		var s = t.begin();
		os.write(1);
		t.end(s, BinaryKind.INTEGER, "fixint", "1");
		s = t.begin();
		os.write(2);
		t.end(s, BinaryKind.INTEGER, "fixint", "2");
		t.finish();
		assertEquals("x", segs.get(0).label());
		assertEquals(BinaryRole.VALUE, segs.get(0).role());
		assertNull(segs.get(1).label());
	}

	@Test
	void a03_untraced_bytes_become_raw() throws Exception {
		var segs = new ArrayList<BinarySegment>();
		var t = new BinaryTracer(segs::add);
		var os = t.wrap(new ByteArrayOutputStream());
		os.write(new byte[] {9, 9, 9});
		var s = t.begin();
		os.write(1);
		t.end(s, BinaryKind.INTEGER, "fixint", "1");
		os.write(7);
		t.finish();
		var ab = new AnnotatedBinary("test", new byte[] {9, 9, 9, 1, 7}, segs);
		assertTiles(ab);
		assertTrue(isRaw(ab.segments().get(0)));
		assertEquals(3, ab.segments().get(0).length());
		assertTrue(isRaw(ab.segments().get(2)));
	}

	@Test
	void a04_display_caps() {
		assertEquals("\"abc\"", BinaryTracer.text("abc"));
		assertEquals(BinaryTracer.MAX_VALUE_LENGTH, BinaryTracer.text("x".repeat(500)).length());
		assertEquals("0A0B", BinaryTracer.bytes(new byte[] {10, 11}));
		assertEquals(BinaryTracer.MAX_VALUE_LENGTH, BinaryTracer.bytes(new byte[500]).length());
		assertEquals("short", BinaryTracer.cap("short"));
		var capped = BinaryTracer.cap("y".repeat(100));
		assertEquals(BinaryTracer.MAX_VALUE_LENGTH, capped.length());
		assertTrue(capped.endsWith("\u2026"));
	}

	@Test
	void a05_tiling_is_validated() {
		var bad = List.of(new BinarySegment(0, 1, 0, BinaryKind.INTEGER, BinaryRole.ROOT, null, "x", null));
		assertThrows(RuntimeException.class, () -> new AnnotatedBinary("test", new byte[2], bad));
	}

	@Test
	void a06_fork_and_merge() throws Exception {
		var segs = new ArrayList<BinarySegment>();
		var root = new BinaryTracer(segs::add);
		var rootOs = root.wrap(new ByteArrayOutputStream());
		// Header (1 byte) written first, then the child content buffered separately and merged after it.
		var h = root.begin();
		rootOs.write(0x91);
		root.open(h, BinaryKind.ARRAY, "fixarray", 1);
		var child = root.fork(1);
		var childOs = child.wrap(new ByteArrayOutputStream());
		var s = child.begin();
		childOs.write(5);
		child.end(s, BinaryKind.INTEGER, "fixint", "5");
		root.merge(child, 1);
		root.finish();
		var ab = new AnnotatedBinary("test", new byte[] {(byte)0x91, 5}, segs);
		assertTiles(ab);
		assertEquals(1, ab.segments().get(1).offset());
		assertEquals(1, ab.segments().get(1).depth());
	}
}
