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
package org.apache.juneau.marshall.smile;

import static org.apache.juneau.BasicTestUtils.*;
import static org.apache.juneau.bct.BctAssertions.*;
import static org.junit.jupiter.api.Assertions.*;

import org.apache.juneau.*;
import org.apache.juneau.marshall.*;
import org.junit.jupiter.api.*;

@SuppressWarnings({
	"java:S1186" // Empty test method intentional for framework testing
})
class SmileAnnotation_Test extends TestBase {

	//------------------------------------------------------------------------------------------------------------------
	// Basic tests
	//------------------------------------------------------------------------------------------------------------------

	Smile a1 = SmileAnnotation.create()
		.description("a")
		.build();

	Smile a2 = SmileAnnotation.create()
		.description("a")
		.build();

	@Test void a01_basic() {
		assertBean(a1, "description", "[a]");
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

	@Smile(
		description={ "a" }
	)
	public static class D1 {}
	Smile d1 = D1.class.getAnnotationsByType(Smile.class)[0];

	@Smile(
		description={ "a" }
	)
	public static class D2 {}
	Smile d2 = D2.class.getAnnotationsByType(Smile.class)[0];

	@Test void d01_comparisonWithDeclarativeAnnotations() {
		assertEqualsAll(a1, d1, d2);
		assertNotEqualsAny(a1.hashCode(), 0, -1);
		assertEqualsAll(a1.hashCode(), d1.hashCode(), d2.hashCode());
	}

	//------------------------------------------------------------------------------------------------------------------
	// SmileApplyAnnotation tests.
	//------------------------------------------------------------------------------------------------------------------

	public static class E02_Class {}
	public static class E04_Class {}

	@Test void e01_applyAnnotationDefault() {
		assertNotNull(SmileApplyAnnotation.DEFAULT);
	}

	@Test void e02_applyAnnotationEmpty() {
		assertTrue(SmileApplyAnnotation.empty(null));
		assertTrue(SmileApplyAnnotation.empty(SmileApplyAnnotation.DEFAULT));
		assertFalse(SmileApplyAnnotation.empty(SmileApplyAnnotation.create(E02_Class.class).build()));
	}

	@Test void e03_applyAnnotationCreate() {
		var a = SmileApplyAnnotation.create().build();
		assertNotNull(a);
	}

	@Test void e04_applyAnnotationCreateWithClass() {
		var a = SmileApplyAnnotation.create(E04_Class.class).build();
		assertNotNull(a);
	}

	@Test void e05_applyAnnotationCreateWithString() {
		var a = SmileApplyAnnotation.create("myClass").build();
		assertNotNull(a);
	}

	@Test void e06_applyAnnotationBuilderValue() {
		var smile = SmileAnnotation.create().description("test").build();
		var a = SmileApplyAnnotation.create().value(smile).build();
		assertNotNull(a);
	}

	//------------------------------------------------------------------------------------------------------------------
	// SmileConfigAnnotation tests.
	//------------------------------------------------------------------------------------------------------------------

	@SmileConfig(addBeanTypes = "true")
	public static class G01_Bean {}

	@Test void g01_smileConfigAddBeanTypes() {
		var s = SmileSerializer.create().applyAnnotations(G01_Bean.class).build();
		assertNotNull(s);
	}

	@SmileConfig(sharedNames = "false", sharedStrings = "true", rawBinary = "true", endMarker = "true", maxLength = "1000")
	public static class G02_Bean {}

	@Test void g02_smileConfigAllOptions() throws Exception {
		var s = SmileSerializer.create().applyAnnotations(G02_Bean.class).build();
		assertFalse(s.sharedNames);
		assertTrue(s.sharedStrings);
		assertTrue(s.rawBinary);
		assertTrue(s.endMarker);
		var p = SmileParser.create().applyAnnotations(G02_Bean.class).build();
		assertEquals(1000, p.getMaxLength());
		var bytes = s.write(java.util.List.of("abc"));
		assertEquals((byte)0xFF, bytes[bytes.length - 1]);
	}

	@SmileConfig
	public static class G03_Bean {}

	@Test void g03_smileConfigParserApply() {
		var p = SmileParser.create().applyAnnotations(G03_Bean.class).build();
		assertNotNull(p);
	}

	//------------------------------------------------------------------------------------------------------------------
	// SmileBeanPropertyMeta + SmileClassMeta tests.
	//------------------------------------------------------------------------------------------------------------------

	public static class F02_Bean { public String name; }

	@Test void f01_smileBeanPropertyMeta_default() {
		assertNotNull(SmileBeanPropertyMeta.DEFAULT);
	}

	@Test void f02_smileBeanPropertyMeta_lookup() {
		var s = SmileSerializer.DEFAULT;
		var bc = MarshallingContext.DEFAULT;
		var bm = bc.getBeanMeta(F02_Bean.class);
		assertNotNull(bm);
		var bpm = bm.getPropertyMeta("name");
		assertNotNull(bpm);
		assertNotNull(s.getSmileBeanPropertyMeta(bpm));
		assertNotNull(s.getSmileBeanPropertyMeta(null));
	}

	@Test void f03_smileClassMeta_lookup() {
		var s = SmileSerializer.DEFAULT;
		var bc = MarshallingContext.DEFAULT;
		var cm = bc.getClassMeta(F02_Bean.class);
		assertNotNull(s.getSmileClassMeta(cm));
	}
}
