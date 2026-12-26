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

import static org.junit.jupiter.api.Assertions.*;

import org.apache.juneau.*;
import org.junit.jupiter.api.*;

/**
 * Media type tests for Smile.
 */
class SmileMediaType_Test extends TestBase {

	@Test
	void i01_producesCorrectMediaType() {
		var ct = SmileSerializer.DEFAULT.getResponseContentType();
		assertEquals("application", ct.getType());
		assertEquals("x-jackson-smile", ct.getSubType());
	}

	@Test
	void i02_consumesCorrectMediaType() {
		var types = SmileParser.DEFAULT.getMediaTypes().stream()
			.map(mt -> mt.getType() + "/" + mt.getSubType())
			.toList();
		assertTrue(types.stream().anyMatch(t -> t.contains("smile")), "Expected smile types: " + types);
	}

	@Test
	void i04_aliasAccepted() {
		var types = SmileParser.DEFAULT.getMediaTypes().stream()
			.map(mt -> mt.getType() + "/" + mt.getSubType())
			.toList();
		assertTrue(types.contains("application/smile"), "Expected application/smile alias: " + types);
		assertTrue(types.contains("application/x-jackson-smile"), types.toString());
	}

	@Test
	void i03_contentNegotiation() {
		var types = new java.util.ArrayList<String>();
		SmileSerializer.DEFAULT.forEachAcceptMediaType(mt -> types.add(mt.getType() + "/" + mt.getSubType()));
		assertTrue(types.stream().anyMatch(t -> t.contains("smile")), "Expected application/smile: " + types);
	}
}
