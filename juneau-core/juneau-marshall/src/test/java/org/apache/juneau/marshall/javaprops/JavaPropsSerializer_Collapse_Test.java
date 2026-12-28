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

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;

import org.apache.juneau.*;
import org.apache.juneau.marshall.json5.*;
import org.junit.jupiter.api.*;

/**
 * Tests for the {@code collapseValues} serializer setting.
 */
class JavaPropsSerializer_Collapse_Test extends TestBase {

	//-----------------------------------------------------------------------------------------------------------------
	// Builder setting
	//-----------------------------------------------------------------------------------------------------------------

	@Test void a01_defaultOff() {
		assertFalse(JavaPropsSerializer.DEFAULT.isCollapseValues());
	}

	@Test void a02_builderFlag() {
		assertTrue(JavaPropsSerializer.create().collapseValues(true).build().isCollapseValues());
		assertFalse(JavaPropsSerializer.create().collapseValues(false).build().isCollapseValues());
	}

	@Test void a03_noArgForm() {
		assertTrue(JavaPropsSerializer.create().collapseValues().build().isCollapseValues());
	}

	@Test void a04_hashKeyDistinct() {
		assertNotSame(JavaPropsSerializer.create().build(), JavaPropsSerializer.create().collapseValues().build());
		assertSame(JavaPropsSerializer.create().collapseValues().build(), JavaPropsSerializer.create().collapseValues().build());
	}

	@Test void a05_copyFromBuilderAndContext() {
		assertTrue(JavaPropsSerializer.create().collapseValues().copy().build().isCollapseValues());
		assertTrue(JavaPropsSerializer.create().collapseValues().build().copy().build().isCollapseValues());
	}

	@Test void a06_propertiesEntry() {
		assertTrue(JavaPropsSerializer.create().collapseValues().build().toString().contains("collapseValues"));
	}

	@Test void a07_envDefault() {
		var key = "JavaPropsSerializer.collapseValues";
		System.setProperty(key, "true");
		try {
			assertTrue(JavaPropsSerializer.create().build().isCollapseValues());
		} finally {
			System.clearProperty(key);
		}
		assertFalse(JavaPropsSerializer.create().build().isCollapseValues());
	}

	//-----------------------------------------------------------------------------------------------------------------
	// Fixtures
	//-----------------------------------------------------------------------------------------------------------------

	public static class Addr {
		public String city = "Albany";
		public int zip = 12207;
	}

	public static class Person {
		public String name = "Ann Lee";
		public int[] nums = {1, 2};
		public int[][] matrix = {{1, 2}, {3, 4}};
		public List<String> tags = List.of("a", "b");
		public Addr address = new Addr();
		public List<Addr> history = List.of(new Addr());
		public Map<String,Integer> scores = new LinkedHashMap<>(Map.of("x.y", 1));
	}

	public static class Corpus {
		public Optional<List<String>> opt = Optional.of(List.of("p", "q"));
		public byte[] bytes = {1, 2, 3};
		public List<Map<String,Object>> rows = List.of(new LinkedHashMap<>(Map.of("k", 1)));
	}

	//-----------------------------------------------------------------------------------------------------------------
	// Flag off is unchanged
	//-----------------------------------------------------------------------------------------------------------------

	private static final String PERSON_EXPANDED = String.join("\n",
		"address.city=Albany", "address.zip=12207",
		"history[0].city=Albany", "history[0].zip=12207",
		"matrix[0][0]=1", "matrix[0][1]=2", "matrix[1][0]=3", "matrix[1][1]=4",
		"name=Ann Lee", "nums[0]=1", "nums[1]=2",
		"scores.x\\\\.y=1", "tags[0]=a", "tags[1]=b", "");
	private static final String MAP_EXPANDED = "m[0]=1\nm[1]=2\n";
	private static final String MATRIX_EXPANDED = "[0][0]=1\n[0][1]=2\n[1][0]=3\n[1][1]=4\n";
	private static final String CORPUS_EXPANDED = "bytes=AQID\nopt[0]=p\nopt[1]=q\nrows[0].k=1\n";

	@Test void b01_flagOffIsUnchanged() throws Exception {
		var off = JavaPropsSerializer.create().collapseValues(false).build();
		for (var s : List.of(JavaPropsSerializer.DEFAULT, off)) {
			assertEquals(PERSON_EXPANDED, s.write(new Person()));
			assertEquals(MAP_EXPANDED, s.write(new LinkedHashMap<>(Map.of("m", List.of(1, 2)))));
			assertEquals(MATRIX_EXPANDED, s.write(new int[][]{{1, 2}, {3, 4}}));
			assertEquals(CORPUS_EXPANDED, s.write(new Corpus()));
		}
	}

	//-----------------------------------------------------------------------------------------------------------------
	// Collapsing
	//-----------------------------------------------------------------------------------------------------------------

	private static final JavaPropsSerializer ON = JavaPropsSerializer.create().collapseValues().build();

	private static String j5(Object o) throws Exception {
		return Json5Serializer.DEFAULT.write(o);
	}

	public static class Grid {
		public List<List<Integer>> grid = List.of(List.of(1, 2), List.of(3, 4));
	}

	public static class Streams {
		public java.util.stream.Stream<Integer> s = java.util.stream.Stream.of(1, 2);
	}

	public static class Scalars {
		public String s = "x";
		public int i = 1;
		public boolean b = true;
		public java.time.Duration d = java.time.Duration.ofSeconds(5);
		public Thread.State e = Thread.State.NEW;
		public byte[] bytes = {1, 2, 3};
	}

	@Test void c01_personProperties() throws Exception {
		assertEquals(
			"address=" + j5(new Addr()) + "\nhistory=" + j5(List.of(new Addr())) + "\nmatrix=[[1,2],[3,4]]\nname=Ann Lee\nnums=[1,2]\nscores="
			+ j5(Map.of("x.y", 1)).replace("\\", "\\\\") + "\ntags=['a','b']\n",
			ON.write(new Person()));
	}

	@Test void c02_rootBeanNeverCollapsed() throws Exception {
		assertEquals("city=Albany\nzip=12207\n", ON.write(new Addr()));
		assertTrue(ON.write(new Person()).startsWith("address="));
	}

	@Test void c03_rootCollectionExpandsElements() throws Exception {
		assertEquals("[0]=[1,2]\n[1]=[3,4]\n", ON.write(List.of(List.of(1, 2), List.of(3, 4))));
		assertEquals("[0]=[1,2]\n[1]=[3,4]\n", ON.write(new int[][]{{1, 2}, {3, 4}}));
		assertEquals("[0]=1\n[1]=2\n", ON.write(List.of(1, 2)));
		assertEquals("k=[1,2]\n", ON.write(Map.of("k", List.of(1, 2))));
	}

	@Test void c04_rootScalarAndNull() throws Exception {
		assertEquals("=hello\n", ON.write("hello"));
		assertEquals("", ON.write(null));
	}

	@Test void c05_elementsOfExpandedList() throws Exception {
		assertEquals("grid[0][0]=1\ngrid[0][1]=2\ngrid[1][0]=3\ngrid[1][1]=4\n", JavaPropsSerializer.DEFAULT.write(new Grid()));
		assertEquals("grid=[[1,2],[3,4]]\n", ON.write(new Grid()));
	}

	@Test void c06_streamable() throws Exception {
		assertEquals("s=[1,2]\n", ON.write(new Streams()));
	}

	@Test void c07_byteArrayStaysBase64() throws Exception {
		assertTrue(ON.write(new Scalars()).contains("bytes=AQID\n"));
	}

	@Test void c08_scalarsUnchanged() throws Exception {
		assertEquals(JavaPropsSerializer.DEFAULT.write(new Scalars()), ON.write(new Scalars()));
	}
}
