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
package org.apache.juneau.console.views;

import static org.apache.juneau.bct.BctAssertions.*;
import static org.junit.jupiter.api.Assumptions.*;

import java.util.*;

import org.apache.juneau.*;
import org.junit.jupiter.api.*;

/** Node behavioral checks of the optional width and frozen facets of the View Settings blob. */
class ViewsJs_ColayoutConfigBlob_Test extends TestBase {

	private static Map<?,?> report() {
		var r = NodeHarness.report("colayout-config-blob.cjs", ViewsMixin.CONFIG_JS_RESOURCE);
		assumeTrue(r != null, "node (or colayout-config-blob.cjs) not available - behavioral layer skipped");
		return r;
	}

	@Test void a01_defaultsHaveNoLayout() {
		assertBean(report(), "defaults", "{}|null");
	}

	@Test void a02_roundTripKeepsWidthsAndFrozen() {
		assertBean(report(), "blob", "{\"a\":120,\"b\":200}|2|2");
		assertBean(report(), "roundTrip", "{\"a\":120,\"b\":200}|2");
		assertBean(report(), "deserialize", "{\"a\":50}|1");
	}

	@Test void a03_blobWithoutFacetsStillReads() {
		assertBean(report(), "legacy", "{}|null|a+b");
	}

	@Test void a04_invalidValuesAreDropped() {
		assertBean(report(), "invalid", "{\"c\":90}|null");
		assertBean(report(), "invalidShape", "{}|null");
		assertBean(report(), "fractionalFrozen", "<null>");
		assertBean(report(), "frozenZero", "0");
	}

	@Test void a05_widthsForHiddenOrUnknownKeysAreKept() {
		assertBean(report(), "hiddenKeysKept", "{\"b\":150,\"zz\":77}");
	}

	@Test void a06_dirtyTrackingSeesTheFacets() {
		assertBean(report(), "dirtyDistinguishes", "true,true,true");
	}

	@Test void a07_savedFilterEntryEmbedsTheFacets() {
		assertBean(report(), "entryEmbeds", "{\"a\":120,\"b\":200}|2");
	}

	@Test void a08_blobStaysUnderTheSizeCap() {
		assertBean(report(), "blobBytes", "true");
	}
}
