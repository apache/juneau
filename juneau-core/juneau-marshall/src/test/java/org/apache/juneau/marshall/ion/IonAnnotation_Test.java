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
package org.apache.juneau.marshall.ion;

import static org.apache.juneau.BasicTestUtils.*;
import static org.apache.juneau.bct.BctAssertions.*;
import static org.junit.jupiter.api.Assertions.*;

import org.apache.juneau.*;
import org.apache.juneau.marshall.*;
import org.junit.jupiter.api.*;

@SuppressWarnings({
	"java:S1186" // Empty test method intentional for framework testing
})
class IonAnnotation_Test extends TestBase {

	//------------------------------------------------------------------------------------------------------------------
	// Basic tests
	//------------------------------------------------------------------------------------------------------------------

	Ion a1 = IonAnnotation.create()
		.description("a")
		.build();

	Ion a2 = IonAnnotation.create()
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

	@Ion(
		description={ "a" }
	)
	public static class D1 {}
	Ion d1 = D1.class.getAnnotationsByType(Ion.class)[0];

	@Ion(
		description={ "a" }
	)
	public static class D2 {}
	Ion d2 = D2.class.getAnnotationsByType(Ion.class)[0];

	@Test void d01_comparisonWithDeclarativeAnnotations() {
		assertEqualsAll(a1, d1, d2);
		assertNotEqualsAny(a1.hashCode(), 0, -1);
		assertEqualsAll(a1.hashCode(), d1.hashCode(), d2.hashCode());
	}

	//------------------------------------------------------------------------------------------------------------------
	// IonApplyAnnotation tests.
	//------------------------------------------------------------------------------------------------------------------

	public static class E02_Class {}
	public static class E04_Class {}

	@Test void e01_applyAnnotationDefault() {
		assertNotNull(IonApplyAnnotation.DEFAULT);
	}

	@Test void e02_applyAnnotationEmpty() {
		assertTrue(IonApplyAnnotation.empty(null));
		assertTrue(IonApplyAnnotation.empty(IonApplyAnnotation.DEFAULT));
		assertFalse(IonApplyAnnotation.empty(IonApplyAnnotation.create(E02_Class.class).build()));
	}

	@Test void e03_applyAnnotationCreate() {
		var a = IonApplyAnnotation.create().build();
		assertNotNull(a);
	}

	@Test void e04_applyAnnotationCreateWithClass() {
		var a = IonApplyAnnotation.create(E04_Class.class).build();
		assertNotNull(a);
	}

	@Test void e05_applyAnnotationCreateWithString() {
		var a = IonApplyAnnotation.create("myClass").build();
		assertNotNull(a);
	}

	@Test void e06_applyAnnotationBuilderValue() {
		var ion = IonAnnotation.create().description("test").build();
		var a = IonApplyAnnotation.create().value(ion).build();
		assertNotNull(a);
	}

	//------------------------------------------------------------------------------------------------------------------
	// IonConfigAnnotation tests.
	//------------------------------------------------------------------------------------------------------------------

	@IonConfig(addBeanTypes = "true", maxLength = "1000", maxSymbols = "50")
	public static class G01_Bean {}

	@Test void g01_ionConfigAllOptions() {
		var s = IonSerializer.create().applyAnnotations(G01_Bean.class).build();
		assertNotNull(s);
		var bs = IonBinarySerializer.create().applyAnnotations(G01_Bean.class).build();
		assertNotNull(bs);
		var p = IonParser.create().applyAnnotations(G01_Bean.class).build();
		assertEquals(1000, p.getMaxLength());
		var bp = IonBinaryParser.create().applyAnnotations(G01_Bean.class).build();
		assertEquals(1000, bp.getMaxLength());
		assertEquals(50, bp.getMaxSymbols());
	}

	@IonConfig
	public static class G02_Bean {}

	@Test void g02_ionConfigDefaults() {
		var p = IonParser.create().applyAnnotations(G02_Bean.class).build();
		assertEquals(IonParser.DEFAULT.getMaxLength(), p.getMaxLength());
		var bp = IonBinaryParser.create().applyAnnotations(G02_Bean.class).build();
		assertEquals(IonBinaryParser.DEFAULT.getMaxSymbols(), bp.getMaxSymbols());
	}

	//------------------------------------------------------------------------------------------------------------------
	// IonBeanPropertyMeta + IonClassMeta tests.
	//------------------------------------------------------------------------------------------------------------------

	public static class F02_Bean { public String name; }

	@Test void f01_ionBeanPropertyMeta_default() {
		assertNotNull(IonBeanPropertyMeta.DEFAULT);
	}

	@Test void f02_ionBeanPropertyMeta_lookup() {
		var s = IonSerializer.DEFAULT;
		var bc = MarshallingContext.DEFAULT;
		var bm = bc.getBeanMeta(F02_Bean.class);
		assertNotNull(bm);
		var bpm = bm.getPropertyMeta("name");
		assertNotNull(bpm);
		assertNotNull(s.getIonBeanPropertyMeta(bpm));
		assertNotNull(s.getIonBeanPropertyMeta(null));
	}

	@Test void f03_ionClassMeta_lookup() {
		var s = IonSerializer.DEFAULT;
		var bc = MarshallingContext.DEFAULT;
		var cm = bc.getClassMeta(F02_Bean.class);
		assertNotNull(s.getIonClassMeta(cm));
	}
}
