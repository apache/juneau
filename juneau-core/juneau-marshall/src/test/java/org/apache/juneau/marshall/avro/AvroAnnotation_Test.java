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
package org.apache.juneau.marshall.avro;

import static org.apache.juneau.BasicTestUtils.*;
import static org.apache.juneau.bct.BctAssertions.*;
import static org.junit.jupiter.api.Assertions.*;

import org.apache.juneau.*;
import org.apache.juneau.marshall.*;
import org.junit.jupiter.api.*;

@SuppressWarnings({
	"java:S1186" // Empty test method intentional for framework testing
})
class AvroAnnotation_Test extends TestBase {

	//------------------------------------------------------------------------------------------------------------------
	// Basic tests
	//------------------------------------------------------------------------------------------------------------------

	Avro a1 = AvroAnnotation.create()
		.description("a")
		.build();

	Avro a2 = AvroAnnotation.create()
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

	@Avro(
		description={ "a" }
	)
	public static class D1 {}
	Avro d1 = D1.class.getAnnotationsByType(Avro.class)[0];

	@Avro(
		description={ "a" }
	)
	public static class D2 {}
	Avro d2 = D2.class.getAnnotationsByType(Avro.class)[0];

	@Test void d01_comparisonWithDeclarativeAnnotations() {
		assertEqualsAll(a1, d1, d2);
		assertNotEqualsAny(a1.hashCode(), 0, -1);
		assertEqualsAll(a1.hashCode(), d1.hashCode(), d2.hashCode());
	}

	//------------------------------------------------------------------------------------------------------------------
	// AvroApplyAnnotation tests.
	//------------------------------------------------------------------------------------------------------------------

	public static class E02_Class {}
	public static class E04_Class {}

	@Test void e01_applyAnnotationDefault() {
		assertNotNull(AvroApplyAnnotation.DEFAULT);
	}

	@Test void e02_applyAnnotationEmpty() {
		assertTrue(AvroApplyAnnotation.empty(null));
		assertTrue(AvroApplyAnnotation.empty(AvroApplyAnnotation.DEFAULT));
		assertFalse(AvroApplyAnnotation.empty(AvroApplyAnnotation.create(E02_Class.class).build()));
	}

	@Test void e03_applyAnnotationCreate() {
		var a = AvroApplyAnnotation.create().build();
		assertNotNull(a);
	}

	@Test void e04_applyAnnotationCreateWithClass() {
		var a = AvroApplyAnnotation.create(E04_Class.class).build();
		assertNotNull(a);
	}

	@Test void e05_applyAnnotationCreateWithString() {
		var a = AvroApplyAnnotation.create("myClass").build();
		assertNotNull(a);
	}

	@Test void e06_applyAnnotationBuilderValue() {
		var avro = AvroAnnotation.create().description("test").build();
		var a = AvroApplyAnnotation.create().value(avro).build();
		assertNotNull(a);
	}

	//------------------------------------------------------------------------------------------------------------------
	// AvroConfigAnnotation tests.
	//------------------------------------------------------------------------------------------------------------------

	@AvroConfig(addBeanTypes = "true", rank = 1)
	public static class G01_Bean {}

	@Test void g01_avroConfigAddBeanTypes() {
		var s = AvroSerializer.create().applyAnnotations(G01_Bean.class).build();
		assertNotNull(s);
	}

	@AvroConfig(addBeanTypes = "true", codec = "DEFLATE", blockSize = "1000", nullKeyString = "NIL", maxElements = "50", maxSchemaLength = "2000", maxLength = "1000")
	public static class G02_Bean {}

	@Test void g02_avroConfigAllOptions() {
		var s = AvroSerializer.create().applyAnnotations(G02_Bean.class).build();
		assertEquals(AvroCodec.DEFLATE, s.codec);
		assertEquals(1000, s.blockSize);
		assertEquals("NIL", s.nullKeyString);
		var p = AvroParser.create().applyAnnotations(G02_Bean.class).build();
		assertEquals(1000, p.getMaxLength());
		assertEquals(50, p.getMaxElements());
		assertEquals(2000, p.getMaxSchemaLength());
		assertEquals("NIL", p.getNullKeyString());
	}

	@AvroConfig
	public static class G03_Bean {}

	@Test void g03_avroConfigParserApply() {
		var p = AvroParser.create().applyAnnotations(G03_Bean.class).build();
		assertNotNull(p);
	}

	//------------------------------------------------------------------------------------------------------------------
	// AvroBeanPropertyMeta + AvroClassMeta tests.
	//------------------------------------------------------------------------------------------------------------------

	public static class F02_Bean { public String name; }

	@Test void f01_avroBeanPropertyMeta_default() {
		assertNotNull(AvroBeanPropertyMeta.DEFAULT);
	}

	@Test void f02_avroBeanPropertyMeta_lookup() {
		var s = AvroSerializer.DEFAULT;
		var bc = MarshallingContext.DEFAULT;
		var bm = bc.getBeanMeta(F02_Bean.class);
		assertNotNull(bm);
		var bpm = bm.getPropertyMeta("name");
		assertNotNull(bpm);
		assertNotNull(s.getAvroBeanPropertyMeta(bpm));
		assertNotNull(s.getAvroBeanPropertyMeta(null));
		assertNotNull(new AvroBeanPropertyMeta(bpm, s));
	}

	@Test void f03_avroClassMeta_lookup() {
		var s = AvroSerializer.DEFAULT;
		var bc = MarshallingContext.DEFAULT;
		var cm = bc.getClassMeta(F02_Bean.class);
		assertNotNull(s.getAvroClassMeta(cm));
		assertNotNull(AvroParser.DEFAULT.getAvroClassMeta(cm));
		assertNotNull(AvroParser.DEFAULT.getAvroBeanPropertyMeta(null));
		assertNotNull(AvroParser.DEFAULT.getAvroBeanPropertyMeta(MarshallingContext.DEFAULT.getBeanMeta(F02_Bean.class).getPropertyMeta("name")));
	}
}
