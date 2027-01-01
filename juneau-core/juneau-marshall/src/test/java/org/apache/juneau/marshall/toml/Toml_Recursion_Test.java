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
package org.apache.juneau.marshall.toml;

import static org.junit.jupiter.api.Assertions.*;

import org.apache.juneau.*;
import org.junit.jupiter.api.*;

/**
 * Tests for recursion and depth handling when {@link TomlSerializer} writes inline tables.
 */
class Toml_Recursion_Test extends TestBase {

	public static class B {
		public Object f;
		public String name = "n";
	}

	public static class Wrap {
		public B b;
	}

	private static Wrap loop() {
		var b = new B();
		b.f = b;
		var w = new Wrap();
		w.b = b;
		return w;
	}

	@Test void a01_detectRecursionsThrows() {
		var s = TomlSerializer.create().detectRecursions().build();
		var e = assertThrows(Exception.class, () -> s.write(loop()));
		assertTrue(e.getMessage().contains("Recursion occurred"), e.getMessage());
	}

	@Test void a02_ignoreRecursionsOmitsKey() throws Exception {
		var s = TomlSerializer.create().ignoreRecursions().build();
		var out = s.write(loop());
		assertTrue(out.contains("name"), out);
		assertFalse(out.contains("f ="), out);
	}

	@Test void a03_maxDepthOmitsDeepKey() throws Exception {
		var b = new B();
		b.f = new B();
		var w = new Wrap();
		w.b = b;
		var s = TomlSerializer.create().maxDepth(1).build();
		var out = s.write(w);
		assertFalse(out.contains("f ="), out);
	}


	public static class Loop {
		public String name = "x";
		public Loop self;
	}

	@Test void b01_ignoreRecursionsOnBeanProperty() throws Exception {
		var l = new Loop();
		l.self = l;
		var out = TomlSerializer.create().ignoreRecursions().build().write(l);
		assertTrue(out.contains("name"), out);
	}

	@Test void b02_detectRecursionsOnBeanProperty() {
		var l = new Loop();
		l.self = l;
		assertThrows(Exception.class, () -> TomlSerializer.create().detectRecursions().build().write(l));
	}
}
