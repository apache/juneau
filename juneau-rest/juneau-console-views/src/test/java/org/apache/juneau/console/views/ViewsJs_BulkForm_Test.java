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
import org.apache.juneau.rest.mock.classic.*;
import org.apache.juneau.rest.server.*;
import org.apache.juneau.rest.server.servlet.*;
import org.junit.jupiter.api.*;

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

	@Test void a01_confirmBulkActionFetchesForm() throws Exception {
		var confirm = fn(viewsJs(), "function confirmBulkAction(");
		assertTrue(confirm.contains("action.form"), confirm);
	}

	@Test void a02_aggregateBodyCarriesFields() throws Exception {
		var submit = fn(viewsJs(), "function submitAggregateBulk(");
		assertTrue(submit.contains("fields"), submit);
	}

	@Test void a03_formFailedKeyUsed() throws Exception {
		assertTrue(viewsJs().contains("juneau.views.bulk.formFailed"));
	}

	@Test void a04_fallbackModalRendersTheForm() throws Exception {
		var modal = fn(viewsJs(), "function buildFallbackConfirmModal(");
		assertTrue(modal.contains("opts.form"), modal);
	}

	@Test void a05_selectionIsReadAgainAtSubmit() throws Exception {
		var deferred = fn(viewsJs(), "function runBulkActionDeferred(");
		assertTrue(deferred.contains("selectionState.selected"), deferred);
	}

	@Test void a06_perRowActionIgnoresForm() throws Exception {
		var confirm = fn(viewsJs(), "function confirmBulkAction(");
		assertTrue(confirm.contains("action.bulkMode === \"aggregate\" && !isBlankToken(action.form)"), confirm);
	}

	@Test void a07_formBypassesCustomConfirmRenderer() throws Exception {
		var open = fn(viewsJs(), "function openBulkConfirm(");
		assertTrue(open.contains("!formEl && window.JuneauViews?.dialogs?.confirm"), open);
	}

	@Test void a08_formForcesConfirmDialog() throws Exception {
		var confirm = fn(viewsJs(), "function confirmBulkAction(");
		assertTrue(confirm.contains("action.confirm === false && !hasForm"), confirm);
	}

	@Test void a09_secondClickWhileFetchingIsIgnored() throws Exception {
		var confirm = fn(viewsJs(), "function confirmBulkAction(");
		assertTrue(confirm.contains("if (bulkFormPending) return;"), confirm);
	}

	@Test void a10_selectionReadAgainAfterFormFetch() throws Exception {
		var confirm = fn(viewsJs(), "function confirmBulkAction(");
		assertTrue(confirm.contains("current.length"), confirm);
	}
}
