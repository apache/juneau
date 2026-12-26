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

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;

import org.apache.juneau.*;
import org.junit.jupiter.api.*;

/**
 * Media type tests for {@link IonBinarySerializer} and {@link IonBinaryParser}.
 */
class IonBinaryMediaType_Test extends TestBase {

	private static final String TYPE = "application/ion";

	@Test
	void a01_producesCorrectMediaType() {
		var ct = IonBinarySerializer.DEFAULT.getResponseContentType();
		assertEquals(TYPE, ct.getType() + "/" + ct.getSubType());
	}

	@Test
	void a02_parserConsumesMediaType() {
		var types = IonBinaryParser.DEFAULT.getMediaTypes().stream().map(mt -> mt.getType() + "/" + mt.getSubType()).toList();
		assertEquals(List.of(TYPE), types);
	}

	@Test
	void a03_serializerAcceptsMediaType() {
		var types = new ArrayList<String>();
		IonBinarySerializer.DEFAULT.forEachAcceptMediaType(mt -> types.add(mt.getType() + "/" + mt.getSubType()));
		assertEquals(List.of(TYPE), types);
	}
}
