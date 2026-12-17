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
package org.apache.juneau.marshall.uon;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;

import org.apache.juneau.marshall.parser.*;
import org.junit.jupiter.api.*;

/**
 * Tests that UON parse error messages describe the problem without repeating the input or internal details.
 */
class UonParser_ErrorMessages_Test {

	public static class NotABean {
		private NotABean() { /* Not instantiable as a bean. */ }
	}

	private static String message(Runnable r) {
		return assertThrows(RuntimeException.class, r::run).getMessage();
	}

	@Test void a01_trailingContent_notEchoed() {
		var m = message(() -> UonParser.DEFAULT.copy().validateEnd().build().read("(a=1)Zq9", Map.class));
		assertTrue(m.contains("Remainder after parse"), m);
		assertFalse(m.contains("Zq9"), m);
	}

	@Test void a02_badBoolean_notEchoed() {
		var m = message(() -> UonParser.DEFAULT.read("Qx7Zz", Boolean.class));
		assertFalse(m.contains("Qx7Zz"), m);
	}

	@Test void a03_notInstantiable_noInternalReason() {
		var m = message(() -> UonParser.DEFAULT.read("(a=1)", NotABean.class));
		assertFalse(m.contains("Reason"), m);
	}
}
