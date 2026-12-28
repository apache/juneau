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
package org.apache.juneau.petstore.console.pages;

import static org.apache.juneau.commons.utils.Shorts.*;
import static org.junit.jupiter.api.Assertions.*;

import org.apache.juneau.*;
import org.junit.jupiter.api.*;

/** The {@link Labels} lookup as a {@link org.apache.juneau.console.views.LabelSource}. */
class Labels_Test extends TestBase {

	@Test void a01_findPresent() {
		assertNotNull(Labels.root().find("petstore.deals.title"));
	}

	@Test void a02_findMissingIsNull() {
		assertNull(Labels.root().find("petstore.no.such.key"));
	}

	@Test void a03_textMissingStillBraces() {
		assertEquals("{!petstore.no.such.key}", Labels.root().text("petstore.no.such.key"));
	}

	@Test void a04_lambdaFindReadsBracePlaceholder() {
		Labels l = k -> eq(k, "a") ? "A" : "{!" + k + "}";
		assertEquals("A", l.find("a"));
		assertNull(l.find("b"));
	}
}
