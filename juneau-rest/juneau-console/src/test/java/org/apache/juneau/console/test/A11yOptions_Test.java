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
package org.apache.juneau.console.test;

import static org.junit.jupiter.api.Assertions.*;

import org.apache.juneau.*;
import org.apache.juneau.console.*;
import org.junit.jupiter.api.*;

@SuppressWarnings({
	"java:S1192" // Targets and token names repeat across tests and read more clearly inline than as constants.
})
class A11yOptions_Test extends TestBase {

	@Test void a01_defaultsSkipNothing() {
		var o = A11yOptions.create();
		for (var r : A11yRule.values())
			assertFalse(o.isSkipped(r));
		assertTrue(o.exemptions().isEmpty());
	}

	@Test void a02_skipDisablesRules() {
		var o = A11yOptions.create().skip(A11yRule.THEME_CONTRAST, A11yRule.DOCUMENT);
		assertTrue(o.isSkipped(A11yRule.THEME_CONTRAST));
		assertTrue(o.isSkipped(A11yRule.DOCUMENT));
		assertFalse(o.isSkipped(A11yRule.LANDMARKS));
	}

	@Test void a03_exemptRequiresReason() {
		var o = A11yOptions.create();
		assertThrows(IllegalArgumentException.class, () -> o.exempt(A11yRule.CONTROL_NAME, "card:x", ""));
		assertThrows(IllegalArgumentException.class, () -> o.exempt(A11yRule.CONTROL_NAME, "card:x", "   "));
		assertThrows(IllegalArgumentException.class, () -> o.exempt(A11yRule.CONTROL_NAME, "card:x", null));
	}

	@Test void a04_exemptRequiresTargetAndRule() {
		var o = A11yOptions.create();
		assertThrows(IllegalArgumentException.class, () -> o.exempt(A11yRule.CONTROL_NAME, " ", "why"));
		assertThrows(IllegalArgumentException.class, () -> o.exempt(null, "card:x", "why"));
	}

	@Test void a05_matchIsExactOnRuleAndTarget() {
		var o = A11yOptions.create().exempt(A11yRule.CONTROL_NAME, "card:x", "third-party widget");
		assertNotNull(o.match(A11yRule.CONTROL_NAME, "card:x"));
		assertNull(o.match(A11yRule.CONTROL_NAME, "card:y"));
		assertNull(o.match(A11yRule.LANDMARKS, "card:x"));
	}

	@Test void a06_contrastPairValidatesMinimum() {
		var bare = A11yOptions.create();
		assertThrows(IllegalArgumentException.class, () -> bare.contrastPair("--jc-text", "--jc-card-bg", 0));
		assertEquals(1, A11yOptions.create().contrastPair("--jc-text", "--jc-card-bg", 7.0).pairs().size());
	}

	@Test void a07_toStringListsOptOutsWithReasons() {
		var s = A11yOptions.create().skip(A11yRule.THEME_CONTRAST)
			.exempt(A11yRule.CONTROL_NAME, "card:legacy-map", "third-party widget, tracked separately").toString();
		assertTrue(s.contains("THEME_CONTRAST"));
		assertTrue(s.contains("card:legacy-map"));
		assertTrue(s.contains("third-party widget, tracked separately"));
	}

	@Test void a08_themeIsStored() {
		assertSame(Theme.OPEN, A11yOptions.create().theme(Theme.OPEN).theme());
		assertNull(A11yOptions.create().theme());
	}

	@Test void a09_contrastPairRejectsNonFiniteMinimum() {
		var o = A11yOptions.create();
		assertThrows(IllegalArgumentException.class, () -> o.contrastPair("--jc-text", "--jc-card-bg", Double.NaN));
		assertThrows(IllegalArgumentException.class, () -> o.contrastPair("--jc-text", "--jc-card-bg", Double.POSITIVE_INFINITY));
		assertThrows(IllegalArgumentException.class, () -> o.contrastPair("--jc-text", "--jc-card-bg", -1));
		assertTrue(o.pairs().isEmpty());
	}
}
