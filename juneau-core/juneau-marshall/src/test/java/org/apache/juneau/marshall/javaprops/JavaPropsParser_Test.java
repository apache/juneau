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
package org.apache.juneau.marshall.javaprops;

import static java.nio.charset.StandardCharsets.*;
import static org.apache.juneau.commons.utils.Shorts.*;
import static org.junit.jupiter.api.Assertions.*;

import java.io.*;
import java.util.*;
import org.apache.juneau.marshall.parser.*;
import org.junit.jupiter.api.*;

class JavaPropsParser_Test {
	public static class A { public String name; public int n; public List<Integer> l; public Map<String,String> m; public B b; public List<B> bs; }
	public static class B { public boolean ok; public Double d; }

	@Test void a01_bean() throws Exception {
		var in = "name=x\nn=7\nl[0]=1\nl[1]=2\nm.k=v\nb.ok=true\nb.d=1.5\nbs[0].ok=false\nbs[1].d=2\n";
		var a = JavaPropsParser.DEFAULT.read(in, A.class);
		assertEquals("x", a.name); assertEquals(7, a.n); assertEquals(List.of(1, 2), a.l);
		assertEquals(Map.of("k", "v"), a.m); assertTrue(a.b.ok); assertEquals(1.5, a.b.d);
		assertFalse(a.bs.get(0).ok); assertEquals(2.0, a.bs.get(1).d);
	}
	@Test void a02_genericTargets() throws Exception {
		assertEquals(Map.of("a", "1"), JavaPropsParser.DEFAULT.read("a=1", Map.class));
		assertEquals(List.of("x", "y"), JavaPropsParser.DEFAULT.read("[0]=x\n[1]=y", List.class));
		assertEquals("hello", JavaPropsParser.DEFAULT.read("=hello", String.class));
		assertEquals(5, JavaPropsParser.DEFAULT.read("=5", Integer.class));
	}
	@Test void a03_nullMarker() throws Exception {
		var a = JavaPropsParser.DEFAULT.read("name\nn=3", A.class);
		assertNull(a.name);
		assertEquals(3, a.n);
	}
	@Test void a04_keyConflictAndGapReportParseException() {
		assertThrows(ParseException.class, () -> JavaPropsParser.DEFAULT.read("a=1\na.b=2", Map.class));
		assertThrows(ParseException.class, () -> JavaPropsParser.DEFAULT.read("l[1]=1", A.class));
	}
	@Test void a05_unknownProperty() {
		assertThrows(ParseException.class, () -> JavaPropsParser.DEFAULT.read("zzz=1", A.class));
		assertDoesNotThrow(() -> JavaPropsParser.create().ignoreUnknownBeanProperties().build().read("zzz=1", A.class));
	}
	@Test void a06_streamsAndReaders() throws Exception {
		assertEquals(Map.of("a", "café"), JavaPropsParser.DEFAULT.read(new ByteArrayInputStream("a=café".getBytes(UTF_8)), Map.class));
		assertEquals(Map.of("a", "b"), JavaPropsParser.DEFAULT.read(new StringReader("a=b"), Map.class));
	}
	@Test void a07_cacheKey() {
		assertNotSame(JavaPropsParser.create().maxKeyLength(5).build(), JavaPropsParser.create().build());
		assertNotSame(JavaPropsParser.create().maxLineLength(5).build(), JavaPropsParser.create().build());
		assertSame(JavaPropsParser.create().maxKeyLength(5).build(), JavaPropsParser.create().maxKeyLength(5).build());
	}
	@Test void a08_consumes() {
		assertTrue(JavaPropsParser.DEFAULT.getMediaTypes().stream().anyMatch(m -> eq(m.toString(), "text/x-java-properties")));
		assertTrue(JavaPropsParser.DEFAULT.getMediaTypes().stream().anyMatch(m -> eq(m.toString(), "text/properties")));
	}

	@Test void z01_whitespaceOnlyKeySegmentRejectedWhenTrimming() {
		var p = JavaPropsParser.create().trimStrings().build();
		assertThrows(ParseException.class, () -> p.read("a. .b=1", Map.class));
	}
}
