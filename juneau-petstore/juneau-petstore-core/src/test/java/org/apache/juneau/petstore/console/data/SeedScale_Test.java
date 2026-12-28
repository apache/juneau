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
package org.apache.juneau.petstore.console.data;

import static org.junit.jupiter.api.Assertions.*;

import org.apache.juneau.*;
import org.junit.jupiter.api.*;

class SeedScale_Test extends TestBase {

	@Test void a01_fullCounts() {
		var s = SeedScale.FULL;
		assertEquals(1200, s.accounts());
		assertEquals(4000, s.contacts());
		assertEquals(3000, s.deals());
		assertEquals(7500, s.lines());
		assertEquals(15000, s.activities());
		assertEquals(500, s.pets());
		assertEquals(300, s.audit());
	}

	@Test void a02_smallIsOneTenth() {
		var s = SeedScale.SMALL;
		assertEquals(SeedScale.FULL.accounts() / 10, s.accounts());
		assertEquals(SeedScale.FULL.contacts() / 10, s.contacts());
		assertEquals(SeedScale.FULL.deals() / 10, s.deals());
		assertEquals(SeedScale.FULL.lines() / 10, s.lines());
		assertEquals(SeedScale.FULL.activities() / 10, s.activities());
		assertEquals(SeedScale.FULL.pets() / 10, s.pets());
		assertEquals(SeedScale.FULL.audit() / 10, s.audit());
	}

	@Test void a03_parseIsCaseInsensitiveAndDefaultsToFull() {
		assertEquals(SeedScale.SMALL, SeedScale.parse("Small"));
		assertEquals(SeedScale.SMALL, SeedScale.parse(" small "));
		assertEquals(SeedScale.FULL, SeedScale.parse("FULL"));
		assertEquals(SeedScale.FULL, SeedScale.parse("tiny"));
		assertEquals(SeedScale.FULL, SeedScale.parse(null));
		assertEquals(SeedScale.FULL, SeedScale.parse("  "));
	}

	@Test void a04_envName() {
		assertEquals("PETSTORE_SEED_SCALE", SeedScale.ENV);
	}
}
