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
package org.apache.juneau.commons.conversion;

import static org.junit.jupiter.api.Assertions.*;

import org.apache.juneau.commons.*;
import org.junit.jupiter.api.*;

/**
 * Tests the checks applied to String-to-Class conversion regardless of the configured guard.
 */
class BasicConverter_ClassResolution_Test extends TestBase {

	@Test void a01_classLoaderTypeRejected() {
		assertThrows(RuntimeException.class, () -> BasicConverter.INSTANCE.to("java.lang.ClassLoader", Class.class));
		assertThrows(RuntimeException.class, () -> BasicConverter.INSTANCE.to("java.net.URLClassLoader", Class.class));
	}

	@Test void a02_moduleTypeRejected() {
		assertThrows(RuntimeException.class, () -> BasicConverter.INSTANCE.to("java.lang.Module", Class.class));
	}

	@Test void a03_classLoaderArrayRejected() {
		assertThrows(RuntimeException.class, () -> BasicConverter.INSTANCE.to("[Ljava.lang.ClassLoader;", Class.class));
	}

	@Test void a04_longUnknownNameIsAbbreviatedInMessage() {
		var name = "x".repeat(5000);
		var e = assertThrows(RuntimeException.class, () -> BasicConverter.INSTANCE.to(name, Class.class));
		var m = String.valueOf(e.getMessage());
		assertTrue(m.length() < 1000, "length=" + m.length());
	}

	@Test void a05_ordinaryNameStillResolves() {
		assertEquals(String.class, BasicConverter.INSTANCE.to("java.lang.String", Class.class));
	}
}
