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
package org.apache.juneau.marshall.markdown;

import static org.junit.jupiter.api.Assertions.*;

import org.apache.juneau.*;
import org.junit.jupiter.api.*;

/**
 * Tests that {@link MarkdownSerializer} propagates traversal settings to inline JSON5 cells.
 */
class Markdown_Recursion_Test extends TestBase {

	public static class B {
		public Object f;
		public String name = "n";
	}

	private static B[] loop() {
		var b = new B();
		b.f = b;
		return new B[]{b};
	}

	@Test void a01_detectRecursionsThrows() {
		var s = MarkdownSerializer.create().detectRecursions().build();
		var e = assertThrows(Exception.class, () -> s.write(loop()));
		assertTrue(e.getMessage().contains("Recursion occurred"), e.getMessage());
	}

	@Test void a02_ignoreRecursionsOmitsCycle() throws Exception {
		var s = MarkdownSerializer.create().ignoreRecursions().build();
		var out = s.write(loop());
		assertTrue(out.contains("name"), out);
	}

	@Test void a03_maxDepthPropagated() throws Exception {
		var b = new B();
		var c = new B();
		c.f = new B();
		b.f = c;
		var deep = MarkdownSerializer.create().maxDepth(1).ignoreRecursions().build().write(new B[]{b});
		var full = MarkdownSerializer.DEFAULT.write(new B[]{b});
		assertNotEquals(full, deep);
	}
}
