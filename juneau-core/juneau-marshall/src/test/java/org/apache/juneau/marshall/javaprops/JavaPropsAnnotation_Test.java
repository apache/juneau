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

import static org.apache.juneau.BasicTestUtils.*;
import static org.apache.juneau.bct.BctAssertions.*;
import static org.junit.jupiter.api.Assertions.*;

import org.apache.juneau.*;
import org.apache.juneau.marshall.*;
import org.junit.jupiter.api.*;

@SuppressWarnings({
	"java:S1186" // Empty test method intentional for framework testing
})
class JavaPropsAnnotation_Test extends TestBase {

	//------------------------------------------------------------------------------------------------------------------
	// Basic tests
	//------------------------------------------------------------------------------------------------------------------

	JavaProps a1 = JavaPropsAnnotation.create()
		.description("a")
		.collapseValues(JavaPropsCollapse.ALWAYS)
		.build();

	JavaProps a2 = JavaPropsAnnotation.create()
		.description("a")
		.collapseValues(JavaPropsCollapse.ALWAYS)
		.build();

	@Test void a01_basic() {
		assertBean(a1, "description,collapseValues", "[a],ALWAYS");
	}

	@Test void a03_defaultIsNotSet() {
		assertEquals(JavaPropsCollapse.NOT_SET, JavaPropsAnnotation.DEFAULT.collapseValues());
		assertEquals(JavaPropsCollapse.NOT_SET, JavaPropsAnnotation.create().build().collapseValues());
	}

	@Test void a04_differentValueNotEqual() {
		var a = JavaPropsAnnotation.create().description("a").collapseValues(JavaPropsCollapse.ALWAYS).build();
		var b = JavaPropsAnnotation.create().description("a").collapseValues(JavaPropsCollapse.NEVER).build();
		var c = JavaPropsAnnotation.create().description("a").build();
		assertNotEquals(a, b);
		assertNotEquals(a, c);
		assertNotEquals(b, c);
	}

	@Test void a02_testEquivalency() {
		assertEquals(a2, a1);
		assertNotEqualsAny(a1.hashCode(), 0, -1);
		assertEquals(a1.hashCode(), a2.hashCode());
	}

	//------------------------------------------------------------------------------------------------------------------
	// PropertyStore equivalency.
	//------------------------------------------------------------------------------------------------------------------

	@Test void b01_testEquivalencyInPropertyStores() {
		var bc1 = MarshallingContext.create().annotations(a1).build();
		var bc2 = MarshallingContext.create().annotations(a2).build();
		assertSame(bc1, bc2);
	}

	//------------------------------------------------------------------------------------------------------------------
	// Comparison with declared annotations.
	//------------------------------------------------------------------------------------------------------------------

	@JavaProps(
		description={ "a" },
		collapseValues=JavaPropsCollapse.ALWAYS
	)
	public static class D1 {}
	JavaProps d1 = D1.class.getAnnotationsByType(JavaProps.class)[0];

	@JavaProps(
		description={ "a" },
		collapseValues=JavaPropsCollapse.ALWAYS
	)
	public static class D2 {}
	JavaProps d2 = D2.class.getAnnotationsByType(JavaProps.class)[0];

	@Test void d01_comparisonWithDeclarativeAnnotations() {
		assertEqualsAll(a1, d1, d2);
		assertNotEqualsAny(a1.hashCode(), 0, -1);
		assertEqualsAll(a1.hashCode(), d1.hashCode(), d2.hashCode());
	}

	//------------------------------------------------------------------------------------------------------------------
	// JavaPropsApplyAnnotation tests.
	//------------------------------------------------------------------------------------------------------------------

	public static class E02_Class {}
	public static class E04_Class {}

	@Test void e01_applyAnnotationDefault() {
		assertNotNull(JavaPropsApplyAnnotation.DEFAULT);
	}

	@Test void e02_applyAnnotationEmpty() {
		assertTrue(JavaPropsApplyAnnotation.empty(null));
		assertTrue(JavaPropsApplyAnnotation.empty(JavaPropsApplyAnnotation.DEFAULT));
		assertFalse(JavaPropsApplyAnnotation.empty(JavaPropsApplyAnnotation.create(E02_Class.class).build()));
	}

	@Test void e03_applyAnnotationCreate() {
		var a = JavaPropsApplyAnnotation.create().build();
		assertNotNull(a);
	}

	@Test void e04_applyAnnotationCreateWithClass() {
		var a = JavaPropsApplyAnnotation.create(E04_Class.class).build();
		assertNotNull(a);
	}

	@Test void e05_applyAnnotationCreateWithString() {
		var a = JavaPropsApplyAnnotation.create("myClass").build();
		assertNotNull(a);
	}

	@Test void e06_applyAnnotationBuilderValue() {
		var props = JavaPropsAnnotation.create().description("test").build();
		var a = JavaPropsApplyAnnotation.create().value(props).build();
		assertNotNull(a);
	}

	//------------------------------------------------------------------------------------------------------------------
	// JavaPropsConfigAnnotation tests.
	//------------------------------------------------------------------------------------------------------------------

	@JavaPropsConfig(asciiEscape = "true", spacedSeparator = "true")
	public static class G01_Bean {}

	@Test void g01_configSerializerApply() {
		var s = JavaPropsSerializer.create().applyAnnotations(G01_Bean.class).build();
		assertTrue(s.isAsciiEscape());
		assertTrue(s.isSpacedSeparator());
	}

	@JavaPropsConfig(maxLineLength = "123", maxKeyLength = "45")
	public static class G02_Bean {}

	@Test void g02_configParserApply() {
		var p = JavaPropsParser.create().applyAnnotations(G02_Bean.class).build();
		assertEquals(123, p.getMaxLineLength());
		assertEquals(45, p.getMaxKeyLength());
	}

	@JavaPropsConfig
	public static class G03_Bean {}

	@Test void g03_configDefaultsUnchanged() {
		var s = JavaPropsSerializer.create().applyAnnotations(G03_Bean.class).build();
		assertFalse(s.isAsciiEscape());
		assertFalse(s.isSpacedSeparator());
		var p = JavaPropsParser.create().applyAnnotations(G03_Bean.class).build();
		assertEquals(JavaPropsParser.DEFAULT_MAX_LINE_LENGTH, p.getMaxLineLength());
	}

	//------------------------------------------------------------------------------------------------------------------
	// JavaPropsBeanPropertyMeta + JavaPropsClassMeta tests.
	//------------------------------------------------------------------------------------------------------------------

	public static class F02_Bean { public String name; }

	@Test void f01_beanPropertyMeta_default() {
		assertNotNull(JavaPropsBeanPropertyMeta.DEFAULT);
	}

	@Test void f02_beanPropertyMeta_lookup() {
		var s = JavaPropsSerializer.DEFAULT;
		var bc = MarshallingContext.DEFAULT;
		var bm = bc.getBeanMeta(F02_Bean.class);
		assertNotNull(bm);
		var bpm = bm.getPropertyMeta("name");
		assertNotNull(bpm);
		assertNotNull(s.getJavaPropsBeanPropertyMeta(bpm));
		assertNotNull(s.getJavaPropsBeanPropertyMeta(null));
	}

	@Test void f03_classMeta_lookup() {
		var s = JavaPropsSerializer.DEFAULT;
		var bc = MarshallingContext.DEFAULT;
		var cm = bc.getClassMeta(F02_Bean.class);
		assertNotNull(s.getJavaPropsClassMeta(cm));
	}
}
