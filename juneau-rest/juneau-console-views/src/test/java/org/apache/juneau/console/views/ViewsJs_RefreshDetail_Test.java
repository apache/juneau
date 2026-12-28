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
 * Always-on source-shape coverage for the {@code refreshDetail} success behavior in {@code juneau-views.js}: proves the
 * dispatcher and the owning-detail helper are present in the shipped asset without booting a browser (the behavioral
 * proof lives in the opt-in {@code RefreshDetail_BrowserTest}).
 */
@SuppressWarnings({
	"resource" // Closeable test fixture held in a static field; lifecycle managed by the test/framework, not a real leak.
})
class ViewsJs_RefreshDetail_Test extends TestBase {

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

	@Test void a01_applySuccessHandlesRefreshDetail() throws Exception {
		var apply = fn(viewsJs(), "function applySuccessBehavior(");
		assertTrue(apply.contains("\"refreshDetail\""), apply);
		assertTrue(apply.contains("refreshOwningDetail("), apply);
		assertTrue(apply.contains("handled"), apply);
	}

	@Test void a04_inlineEditorTrustsTheHandledFlag() throws Exception {
		var editor = fn(viewsJs(), "function startInlineEdit(");
		assertTrue(editor.contains("applied.handled"), editor);
		assertFalse(editor.contains("action.onSuccess === \"redraw\""), editor);
	}

	@Test void a05_refreshChecksTheParentContextIndependently() throws Exception {
		var apply = fn(viewsJs(), "function applySuccessBehavior(");
		assertFalse(apply.contains("\"refreshDetail\" && live"), apply);
		var refresh = fn(viewsJs(), "function refreshOwningDetail(");
		assertTrue(refresh.contains("pctx._released"), refresh);
	}

	@Test void a02_refreshUsesParentRedraw() throws Exception {
		var refresh = fn(viewsJs(), "function refreshOwningDetail(");
		assertTrue(refresh.contains(".juneau-view-detail-panel"), refresh);
		assertTrue(refresh.contains("owningViewTable("), refresh);
		assertTrue(refresh.contains("__juneauCtx"), refresh);
		assertTrue(refresh.contains(".redraw()"), refresh);
	}

	@Test void a03_outsidePanelFallsBackToRedraw() throws Exception {
		var refresh = fn(viewsJs(), "function refreshOwningDetail(");
		assertTrue(refresh.contains("ctx.redraw()"), refresh);
	}
}
