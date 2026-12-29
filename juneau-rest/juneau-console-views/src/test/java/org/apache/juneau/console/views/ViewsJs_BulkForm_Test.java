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

import java.util.stream.*;

import org.apache.juneau.*;
import org.apache.juneau.rest.mock.classic.*;
import org.apache.juneau.rest.server.*;
import org.apache.juneau.rest.server.servlet.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.*;
import org.junit.jupiter.params.provider.*;

/**
 * Always-on source-shape coverage for the bulk form of an {@code aggregate}-mode bulk action in
 * {@code juneau-views.js}: proves the form fetch, the {@code fields} in the aggregate body and the localized failure
 * key are present in the shipped asset without booting a browser (the behavioral proof lives in the opt-in
 * {@code BulkForm_BrowserTest}).
 */
@SuppressWarnings({
	"resource" // Closeable test fixture held in a static field; lifecycle managed by the test/framework, not a real leak.
})
class ViewsJs_BulkForm_Test extends TestBase {

	@Rest(mixins=ViewsMixin.class)
	public static class WithMixin extends BasicRestServlet {
		private static final long serialVersionUID = 1L;
		@RestGet(path="/items") public String items() { return "items"; }
	}

	private static final MockRestClient c = MockRestClient.buildLax(WithMixin.class);

	private static String viewsJs() throws Exception {
		return c.get(ViewsMixin.VIEWS_JS_PATH).run().assertStatus(200).getContent().asString();
	}

	private static String fn(String body, String signature) {
		var start = body.indexOf(signature);
		assertTrue(start >= 0, () -> signature + " not found:\n" + body);
		var end = body.indexOf("\n\t}", start);
		return body.substring(start, end < 0 ? body.length() : end);
	}

	static Stream<Arguments> a01_shippedFunctionContainsProvider() {
		return Stream.of(
			Arguments.of("confirmBulkAction fetches the form", "function confirmBulkAction(", "action.form"),
			Arguments.of("aggregate body carries the fields", "function submitAggregateBulk(", "fields"),
			Arguments.of("fallback modal renders the form", "function buildFallbackConfirmModal(", "opts.form"),
			Arguments.of("selection is read again at submit", "function runBulkActionDeferred(", "selectionState.selected"),
			Arguments.of("per-row action ignores the form", "function confirmBulkAction(", "action.bulkMode === \"aggregate\" && !isBlankToken(action.form)"),
			Arguments.of("form bypasses the custom confirm renderer", "function openBulkConfirm(", "!formEl && window.JuneauViews?.dialogs?.confirm"),
			Arguments.of("form forces the confirm dialog", "function confirmBulkAction(", "action.confirm === false && !hasForm"),
			Arguments.of("second click while fetching is ignored", "function confirmBulkAction(", "if (bulkFormPending) return;"),
			Arguments.of("selection is read again after the form fetch", "function confirmBulkAction(", "current.length"));
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("a01_shippedFunctionContainsProvider")
	void a01_shippedFunctionContains(String name, String signature, String expected) throws Exception {
		var body = fn(viewsJs(), signature);
		assertTrue(body.contains(expected), body);
	}

	@Test void a02_formFailedKeyUsed() throws Exception {
		assertTrue(viewsJs().contains("juneau.views.bulk.formFailed"));
	}
}
