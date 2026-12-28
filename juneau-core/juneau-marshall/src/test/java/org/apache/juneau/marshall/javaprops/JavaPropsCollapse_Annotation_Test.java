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

import static org.apache.juneau.marshall.javaprops.JavaPropsCollapse.*;
import static org.junit.jupiter.api.Assertions.*;

import java.util.*;

import org.apache.juneau.*;
import org.junit.jupiter.api.*;

/**
 * Tests the precedence of the {@link JavaProps#collapseValues()} annotation against the builder setting.
 */
class JavaPropsCollapse_Annotation_Test extends TestBase {

	private static final JavaPropsSerializer ON = JavaPropsSerializer.create().collapseValues().build();
	private static final JavaPropsSerializer OFF = JavaPropsSerializer.DEFAULT;

	private static final String MATRIX_EXPANDED = "matrix[0][0]=1\nmatrix[0][1]=2\nmatrix[1][0]=3\nmatrix[1][1]=4\n";
	private static final String MATRIX_COLLAPSED = "matrix=[[1,2],[3,4]]\n";

	public static class F1 {
		@JavaProps(collapseValues=ALWAYS)
		public int[][] matrix = {{1, 2}, {3, 4}};
	}

	public static class F2 {
		@JavaProps(collapseValues=NEVER)
		public int[][] matrix = {{1, 2}, {3, 4}};
	}

	public static class F3 {
		public int[][] matrix = {{1, 2}, {3, 4}};
	}

	@Test void f01_propertyAlwaysFlagOff() throws Exception {
		assertEquals(MATRIX_COLLAPSED, OFF.write(new F1()));
	}

	@Test void f02_propertyNeverFlagOn() throws Exception {
		assertEquals(MATRIX_EXPANDED, ON.write(new F2()));
	}

	@Test void f03_propertyNotSetFollowsFlag() throws Exception {
		assertEquals(MATRIX_EXPANDED, OFF.write(new F3()));
		assertEquals(MATRIX_COLLAPSED, ON.write(new F3()));
	}

	@JavaProps(collapseValues=ALWAYS)
	public static class Addr2 {
		public String city = "Albany";
	}

	public static class F4 {
		public Addr2 addr = new Addr2();
		public List<Addr2> list = List.of(new Addr2());
	}

	@Test void f04_classAlways() throws Exception {
		assertEquals("addr={city:'Albany'}\nlist[0]={city:'Albany'}\n", OFF.write(new F4()));
	}

	@Test void f04b_classAlwaysAsElementOfExpandedList() throws Exception {
		assertEquals("[0]={city:'Albany'}\n", OFF.write(List.of(new Addr2())));
	}

	@JavaProps(collapseValues=NEVER)
	public static class Addr3 {
		public String city = "Albany";
		public List<String> tags = List.of("t");
	}

	public static class F5 {
		public Addr3 addr = new Addr3();
	}

	@Test void f05_classNever() throws Exception {
		assertEquals("addr.city=Albany\naddr.tags[0]=t\n", ON.write(new F5()));
	}

	public static class F6 {
		@JavaProps(collapseValues=NEVER)
		public Addr2 neverOnProp = new Addr2();
		@JavaProps(collapseValues=ALWAYS)
		public Addr3 alwaysOnProp = new Addr3();
	}

	@Test void f06_propertyBeatsClass() throws Exception {
		assertEquals("alwaysOnProp={city:'Albany',tags:['t']}\nneverOnProp.city=Albany\n", OFF.write(new F6()));
	}

	@JavaProps(collapseValues=ALWAYS)
	public static class F7 {
		public String name = "n";
		public List<Addr3> items = List.of(new Addr3());
		public Map<String,List<Integer>> deep = new LinkedHashMap<>(Map.of("k", List.of(1)));
	}

	@Test void f07_inheritedByDescendants() throws Exception {
		var text = OFF.write(new F7());
		assertEquals("deep={k:[1]}\nitems=[{city:'Albany',tags:['t']}]\nname=n\n", text);
	}

	public static class Inner8 {
		public List<Addr3> rows = List.of(new Addr3());
	}

	public static class F8 {
		@JavaProps(collapseValues=ALWAYS)
		public Inner8 inner = new Inner8();
	}

	@Test void f08_neverInsideCollapsedParentIgnored() throws Exception {
		assertEquals("inner={rows:[{city:'Albany',tags:['t']}]}\n", OFF.write(new F8()));
	}

	@JavaProps(collapseValues=ALWAYS)
	public static class Parent9 {
		public List<Integer> l = List.of(1);
	}

	@JavaProps(collapseValues=NEVER)
	public static class Child9 extends Parent9 {}

	public static class Child9b extends Parent9 {}

	public static class F9 {
		public Child9 a = new Child9();
		public Child9b b = new Child9b();
	}

	@Test void f09_subclassOverridesParent_f10_inherited() throws Exception {
		var text = OFF.write(new F9());
		assertEquals("a.l[0]=1\nb={l:[1]}\n", text);
	}

	public static class F11 {
		@JavaProps(collapseValues=ALWAYS)
		public List<Integer> onField = List.of(1);
		private List<Integer> g = List.of(2);
		@JavaProps(collapseValues=ALWAYS)
		public List<Integer> getOnGetter() { return g; }
		public void setOnGetter(List<Integer> v) { g = v; }
		private List<Integer> s = List.of(3);
		public List<Integer> getOnSetter() { return s; }
		@JavaProps(collapseValues=ALWAYS)
		public void setOnSetter(List<Integer> v) { s = v; }
	}

	@Test void f11_getterFieldSetter() throws Exception {
		assertEquals("onField=[1]\nonGetter=[2]\nonSetter=[3]\n", OFF.write(new F11()));
	}

	public static class F12 {
		public List<Integer> l = List.of(1);
	}

	@JavaPropsApply(on="F12.l", value=@JavaProps(collapseValues=ALWAYS))
	private static class F12Config {}

	@Test void f12_javaPropsApply() throws Exception {
		var s = JavaPropsSerializer.create().applyAnnotations(F12Config.class).build();
		assertEquals("l=[1]\n", s.write(new F12()));
		assertEquals("l[0]=1\n", OFF.write(new F12()));
	}
}
