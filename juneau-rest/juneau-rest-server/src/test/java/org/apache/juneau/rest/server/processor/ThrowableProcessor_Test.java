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
package org.apache.juneau.rest.server.processor;

import static org.junit.jupiter.api.Assertions.*;

import org.apache.juneau.http.response.*;
import org.junit.jupiter.api.*;

/**
 * Tests for {@link ThrowableProcessor#thrownHeader(Throwable, boolean)}.
 */
class ThrowableProcessor_Test {

	@Test void a01_renderOff_classNameOnly() {
		var h = ThrowableProcessor.thrownHeader(new BadRequest("sensitive detail"), false);
		assertEquals("Thrown", h.getName());
		assertTrue(h.getValue().startsWith(BadRequest.class.getName() + ";"), h.getValue());
		assertFalse(h.getValue().contains("sensitive"), h.getValue());
	}

	@Test void a02_renderOn_includesMessage() {
		var h = ThrowableProcessor.thrownHeader(new BadRequest("visible detail"), true);
		assertTrue(h.getValue().contains("visible"), h.getValue());
	}
}
