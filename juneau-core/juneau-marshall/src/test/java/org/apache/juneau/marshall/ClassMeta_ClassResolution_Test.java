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
package org.apache.juneau.marshall;

import static org.junit.jupiter.api.Assertions.*;

import org.apache.juneau.*;
import org.apache.juneau.commons.reflect.*;
import org.junit.jupiter.api.*;

/**
 * Tests class-name resolution when a {@link ClassMeta} for {@link Class} converts a string value.
 */
class ClassMeta_ClassResolution_Test extends TestBase {

	@Test void a01_allowedNameResolves() throws Exception {
		var cm = MarshallingContext.DEFAULT.getClassMeta(Class.class);
		assertEquals(String.class, cm.newInstanceFromString(null, "java.lang.String"));
	}

	@Test void a02_loaderTypeRejectedByDefault() {
		var cm = MarshallingContext.DEFAULT.getClassMeta(Class.class);
		assertThrows(ExecutableException.class, () -> cm.newInstanceFromString(null, "java.lang.ClassLoader"));
		assertThrows(ExecutableException.class, () -> cm.newInstanceFromString(null, "java.net.URLClassLoader"));
	}

	@Test void a03_customGuardApplies() {
		var ctx = MarshallingContext.create().classNameGuard(n -> n.startsWith("java.lang.S")).build();
		var cm = ctx.getClassMeta(Class.class);
		assertDoesNotThrow(() -> cm.newInstanceFromString(null, "java.lang.String"));
		assertThrows(ExecutableException.class, () -> cm.newInstanceFromString(null, "java.lang.Integer"));
	}

	@Test void a04_longNameShortenedInMessage() {
		var ctx = MarshallingContext.create().classNameGuard(n -> false).build();
		var cm = ctx.getClassMeta(Class.class);
		var name = "a".repeat(10_000);
		var e = assertThrows(ExecutableException.class, () -> cm.newInstanceFromString(null, name));
		assertTrue(e.getMessage().length() < 300, "message should repeat only a short prefix of the name");
	}
}
