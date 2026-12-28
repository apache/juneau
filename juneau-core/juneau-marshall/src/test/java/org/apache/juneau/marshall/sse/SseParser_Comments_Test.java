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
package org.apache.juneau.marshall.sse;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;

import org.junit.jupiter.api.*;

/**
 * Tests for comment-line handling in the SSE parser.
 */
@SuppressWarnings({
	"java:S5976", // Each case reads as its own named scenario; a shared parameterization would hide the intent.
	"unchecked" // Parser returns Object; casts to List<SseEvent> below.
})
class SseParser_Comments_Test {

	private static List<SseEvent> parse(String wire) throws Exception {
		return (List<SseEvent>)SseParser.DEFAULT.read(wire, List.class, SseEvent.class);
	}

	@Test void a01_headerComment() throws Exception {
		var events = parse(": hello\ndata: x\n\n");
		assertEquals(1, events.size());
		assertEquals("x", events.get(0).getData());
	}

	@Test void a02_commentBetweenFields() throws Exception {
		var events = parse("data: x\n: mid\ndata: y\n\n");
		assertEquals(1, events.size());
		assertEquals("x\ny", events.get(0).getData());
	}

	@Test void a03_trailingCommentBlock() throws Exception {
		var events = parse("data: x\n\n: trailing\n\n");
		assertEquals(1, events.size());
		assertEquals("x", events.get(0).getData());
	}

	@Test void a04_trailingCommentNoTerminator() throws Exception {
		var events = parse("data: x\n\n: t");
		assertEquals(1, events.size());
	}

	@Test void a05_commentOnlyBlockYieldsNoEvent() throws Exception {
		assertEquals(0, parse(": ping\n\n").size());
		assertEquals(0, parse(": ping\n: pong\n\n").size());
		assertEquals(0, parse(": ping").size());
	}

	@Test void a06_heartbeatsBetweenEvents() throws Exception {
		var events = parse("data: a\n\n: ping\n\ndata: b\n\n");
		assertEquals(2, events.size());
		assertEquals("a", events.get(0).getData());
		assertEquals("b", events.get(1).getData());
	}

	@Test void a07_commentCharsInsideValueLeftIntact() throws Exception {
		var events = parse("data: a:b : c\n\n");
		assertEquals(1, events.size());
		assertEquals("a:b : c", events.get(0).getData());
	}
}
