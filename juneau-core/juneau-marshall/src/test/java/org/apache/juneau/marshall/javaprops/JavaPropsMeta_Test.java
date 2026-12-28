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

import org.apache.juneau.*;
import org.apache.juneau.marshall.*;
import org.junit.jupiter.api.*;

/**
 * Tests that the class and property metadata read {@link JavaProps#collapseValues()}.
 */
class JavaPropsMeta_Test extends TestBase {

	private static JavaPropsCollapse classOf(Class<?> c) {
		var cm = MarshallingContext.DEFAULT.getClassMeta(c);
		return JavaPropsSerializer.DEFAULT.getJavaPropsClassMeta(cm).getCollapseValues();
	}

	private static JavaPropsCollapse propOf(Class<?> c, String name) {
		var bpm = MarshallingContext.DEFAULT.getClassMeta(c).getBeanMeta().getPropertyMeta(name);
		return JavaPropsSerializer.DEFAULT.getJavaPropsBeanPropertyMeta(bpm).getCollapseValues();
	}

	//-----------------------------------------------------------------------------------------------------------------
	// Class metadata
	//-----------------------------------------------------------------------------------------------------------------

	public static class A1 {}

	@JavaProps(collapseValues=JavaPropsCollapse.ALWAYS)
	public static class A2 {}

	@JavaProps(collapseValues=JavaPropsCollapse.NEVER)
	public static class A3 {}

	@JavaProps(collapseValues=JavaPropsCollapse.ALWAYS)
	public static class A4Parent {}

	@JavaProps(collapseValues=JavaPropsCollapse.NEVER)
	public static class A4Child extends A4Parent {}

	@JavaProps(collapseValues=JavaPropsCollapse.NEVER)
	public static class A4Parent2 {}

	public static class A4Child2 extends A4Parent2 {}

	@JavaProps(description="x")
	public static class A4Child3 extends A4Parent {}

	public static class A5 {}

	@JavaPropsApply(on="A5", value=@JavaProps(collapseValues=JavaPropsCollapse.ALWAYS))
	private static class A5Config {}

	@Test void a01_classMeta_default() {
		assertEquals(JavaPropsCollapse.NOT_SET, classOf(A1.class));
	}

	@Test void a02_classMeta_always() {
		assertEquals(JavaPropsCollapse.ALWAYS, classOf(A2.class));
	}

	@Test void a03_classMeta_never() {
		assertEquals(JavaPropsCollapse.NEVER, classOf(A3.class));
	}

	@Test void a04_classMeta_subclassOverridesParent() {
		assertEquals(JavaPropsCollapse.NEVER, classOf(A4Child.class));
		assertEquals(JavaPropsCollapse.NEVER, classOf(A4Child2.class));
		assertEquals(JavaPropsCollapse.ALWAYS, classOf(A4Parent.class));
	}

	@Test void a04b_classMeta_subclassNotSetFallsToParent() {
		assertEquals(JavaPropsCollapse.ALWAYS, classOf(A4Child3.class));
	}

	@Test void a05_classMeta_viaApply() {
		var s = JavaPropsSerializer.create().applyAnnotations(A5Config.class).build();
		var cm = s.getMarshallingContext().getClassMeta(A5.class);
		assertEquals(JavaPropsCollapse.ALWAYS, s.getJavaPropsClassMeta(cm).getCollapseValues());
		assertEquals(JavaPropsCollapse.NOT_SET, classOf(A5.class));
	}

	//-----------------------------------------------------------------------------------------------------------------
	// Property metadata
	//-----------------------------------------------------------------------------------------------------------------

	public static class B1 {
		@JavaProps(collapseValues=JavaPropsCollapse.ALWAYS)
		public String f;
	}

	public static class B2 {
		private String g;
		@JavaProps(collapseValues=JavaPropsCollapse.NEVER)
		public String getG() { return g; }
		public void setG(String g) { this.g = g; }
	}

	public static class B3 {
		private String s;
		public String getS() { return s; }
		@JavaProps(collapseValues=JavaPropsCollapse.ALWAYS)
		public void setS(String s) { this.s = s; }
	}

	public static class B4 {
		@JavaProps(collapseValues=JavaPropsCollapse.ALWAYS)
		private String p;
		@JavaProps(collapseValues=JavaPropsCollapse.NEVER)
		public String getP() { return p; }
		public void setP(String p) { this.p = p; }
	}

	public static class B5 {
		public String plain;
	}

	@Test void b01_propertyMeta_field() {
		assertEquals(JavaPropsCollapse.ALWAYS, propOf(B1.class, "f"));
	}

	@Test void b02_propertyMeta_getter() {
		assertEquals(JavaPropsCollapse.NEVER, propOf(B2.class, "g"));
	}

	@Test void b03_propertyMeta_setter() {
		assertEquals(JavaPropsCollapse.ALWAYS, propOf(B3.class, "s"));
	}

	@Test void b04_propertyMeta_fieldAndGetter() {
		// The first configured value in the order returned by the property's annotation stream wins.
		assertEquals(JavaPropsCollapse.NEVER, propOf(B4.class, "p"));
	}

	@Test void b05_propertyMeta_default() {
		assertEquals(JavaPropsCollapse.NOT_SET, propOf(B5.class, "plain"));
		assertEquals(JavaPropsCollapse.NOT_SET, JavaPropsBeanPropertyMeta.DEFAULT.getCollapseValues());
		assertSame(JavaPropsBeanPropertyMeta.DEFAULT, JavaPropsSerializer.DEFAULT.getJavaPropsBeanPropertyMeta(null));
	}
}
