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

import static org.junit.jupiter.api.Assertions.*;

import org.apache.juneau.*;
import org.apache.juneau.marshall.marshaller.*;
import org.junit.jupiter.api.*;

/** The {@code onSuccess} wire values of {@link RowAction}. */
class RowAction_Test extends TestBase {

	@Test void a01_refreshDetail_serializesAsRefreshDetail() {
		var a = RowAction.create("x").label("X").endpoint("/a/{id}").method(RowAction.Method.POST)
			.onSuccess(RowAction.OnSuccess.REFRESH_DETAIL);
		assertEquals("refreshDetail", RowAction.OnSuccess.REFRESH_DETAIL.wire());
		assertEquals("refreshDetail", a.onSuccess);
		var json = Json.of(a);
		assertTrue(json.contains("\"onSuccess\":\"refreshDetail\""), json);
	}

	@Test void a02_existingWireValuesAreUnchanged() {
		assertEquals("redraw", RowAction.OnSuccess.REDRAW.wire());
		assertEquals("mergeRow", RowAction.OnSuccess.MERGE_ROW.wire());
		assertEquals("navigate", RowAction.OnSuccess.NAVIGATE.wire());
	}
}
