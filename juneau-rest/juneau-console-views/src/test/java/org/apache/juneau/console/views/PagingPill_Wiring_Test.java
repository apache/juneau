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
 * Unified paging-pill construction/wiring function assertions for {@code juneau-views.js} (DataTables ribbon
 * paging pill). Option-A (content-substring + function-body-extraction)
 * coverage, mirroring {@code ViewsMixin_Serving_Test}'s established idiom - the pill's DataTables-API-surface
 * wiring (`page.len`, `page(...)`, `draw.dt`) and the cross-version native-control-hide CSS selector list.
 */
@SuppressWarnings({
	"resource" // Closeable test fixtures held in static fields; lifecycle managed by the test/framework, not a real leak.
})
class PagingPill_Wiring_Test extends TestBase {

	@Rest(mixins=ViewsMixin.class)
	public static class WithMixin extends BasicRestServlet {
		private static final long serialVersionUID = 1L;
	}

	private static final MockRestClient cWithMixin = MockRestClient.buildLax(WithMixin.class);

	/** Extracts a named function's body: from `function <name>(` to the next top-level `\n\t}`. */
	private static String functionBody(String body, String signature) {
		var start = body.indexOf(signature);
		assertTrue(start >= 0, () -> "'" + signature + "' not found:\n" + body);
		var end = body.indexOf("\n\t}", start);
		return body.substring(start, end < 0 ? body.length() : end);
	}

	//------------------------------------------------------------------------------------------------------------------
	// Pure pillState(pageInfo, pageLength)
	//------------------------------------------------------------------------------------------------------------------

	@Test void a01_pillState_firstAndLastPageDisabledConditions() throws Exception {
		var body = cWithMixin.get(ViewsMixin.VIEWS_JS_PATH).run().assertStatus(200).getContent().asString();
		var fnBody = functionBody(body, "function pillState(");
		assertTrue(fnBody.contains("page === 0"), fnBody);
		assertTrue(fnBody.contains("page === pages - 1"), fnBody);
	}

	//------------------------------------------------------------------------------------------------------------------
	// buildPagingPill(viewDef, ctx) DOM construction + wiring
	//------------------------------------------------------------------------------------------------------------------

	@Test void b01_buildPagingPill_wiresDataTablesPagingApiSurface() throws Exception {
		var body = cWithMixin.get(ViewsMixin.VIEWS_JS_PATH).run().assertStatus(200).getContent().asString();
		assertTrue(body.contains("function buildPagingPill("), body);
		assertTrue(body.contains(".page.len("), body);
		assertTrue(body.contains(".page(\"first\")"), body);
		assertTrue(body.contains(".page(\"previous\")"), body);
		assertTrue(body.contains(".page(\"next\")"), body);
		assertTrue(body.contains(".page(\"last\")"), body);
		assertTrue(body.contains("\"draw.dt\""), body);
		assertTrue(body.contains("juneau-view-pagingpill"), body);
		assertTrue(body.contains("juneau-view-pagingpill-btn"), body);
		// The unified paging ribbon's central segment is a page-size MENU BUTTON now - the old standalone
		// <select> is gone.
		assertFalse(body.contains("juneau-view-pagingpill-select"), body);
		assertTrue(body.contains("juneau-view-pagingpill-menubtn"), body);
		assertTrue(body.contains("juneau-view-pagingpill-menu"), body);
		// buildPagingPill returns the bare pill element - it no longer inserts its own row/moves the native info
		// node (that node doesn't exist any more: buildOptions() now sets `info: false`); buildToolbarRow(...)
		// owns all toolbar-row DOM insertion (paging pill placement regression, top-toolbar-row fix).
		var fnBody = functionBody(body, "function buildPagingPill(");
		assertTrue(fnBody.trim().endsWith("return pill;"), fnBody);
		assertFalse(fnBody.contains("juneau-view-pagingpill-row"), fnBody);
		assertFalse(fnBody.contains(".dataTables_info"), fnBody);
		// Segment order: First, Prev, the page-size menu, Next, Last - a SINGLE unified segmented control.
		var firstIdx = fnBody.indexOf("pill.appendChild(firstBtn)");
		var prevIdx = fnBody.indexOf("pill.appendChild(prevBtn)");
		var menuIdx = fnBody.indexOf("pill.appendChild(sizeMenu.el)");
		var nextIdx = fnBody.indexOf("pill.appendChild(nextBtn)");
		var lastIdx = fnBody.indexOf("pill.appendChild(lastBtn)");
		assertTrue(firstIdx >= 0 && prevIdx > firstIdx && menuIdx > prevIdx && nextIdx > menuIdx && lastIdx > nextIdx, fnBody);
	}

	/**
	 * The four nav buttons reference the standard sprite names (spec section 4): single chevrons for previous/next,
	 * the doubled-chevron {@code first_page}/{@code last_page} art for the ends.  No glyph text is asserted (none
	 * exists in source; the art is the sprite's).
	 */
	@Test void b06_buildPagingPill_navButtonsReferenceTheFourPagingSymbols() throws Exception {
		var body = cWithMixin.get(ViewsMixin.VIEWS_JS_PATH).run().assertStatus(200).getContent().asString();
		var fnBody = functionBody(body, "function buildPagingPill(");
		assertTrue(fnBody.contains("pagingPillButton(t(\"juneau.views.firstPage\", \"First page\"), \"first_page_thin\","), fnBody);
		assertTrue(fnBody.contains("pagingPillButton(t(\"juneau.views.previousPage\", \"Previous page\"), \"chevron_left_thin\","), fnBody);
		assertTrue(fnBody.contains("pagingPillButton(t(\"juneau.views.nextPage\", \"Next page\"), \"chevron_right_thin\","), fnBody);
		assertTrue(fnBody.contains("pagingPillButton(t(\"juneau.views.lastPage\", \"Last page\"), \"last_page_thin\","), fnBody);
	}

	/** The page-size caret is the thin chevron too, so it matches the stroke weight of the four nav buttons. */
	@Test void b07_pageSizeCaret_usesTheThinChevron() throws Exception {
		var body = cWithMixin.get(ViewsMixin.VIEWS_JS_PATH).run().assertStatus(200).getContent().asString();
		assertTrue(body.contains("icons.resolveIcon(\"expand_more_thin\")"), "caret must resolve expand_more_thin");
		assertFalse(body.contains("caretMarkup = icons?.resolveIcon ? icons.resolveIcon(\"expand_more\")"), "heavy caret still used");
	}

	@Test void b03_buildPagingPill_carriesPagingDataTestId() throws Exception {
		var body = cWithMixin.get(ViewsMixin.VIEWS_JS_PATH).run().assertStatus(200).getContent().asString();
		var fnBody = functionBody(body, "function buildPagingPill(");
		assertTrue(fnBody.contains("pill.dataset.testid = \"paging\""), fnBody);
	}

	/**
	 * The page-size menu (formerly a standalone {@code <select>}) is a proper WAI-ARIA menu button: {@code
	 * aria-haspopup="listbox"}/{@code aria-expanded} on the button, {@code role="option"} entries with {@code
	 * aria-selected} reflecting the current DataTables page length, keyboard-operable (Enter/Space/ArrowDown
	 * opens; ArrowUp/ArrowDown move; Enter/Space selects; Escape closes and returns focus to the button), and
	 * selecting an option drives the SAME {@code page.len(n).draw()} API the old {@code <select>} used.
	 */
	@Test void b04_buildPageSizeMenu_isAnAccessibleKeyboardOperableMenuButton() throws Exception {
		var body = cWithMixin.get(ViewsMixin.VIEWS_JS_PATH).run().assertStatus(200).getContent().asString();
		assertTrue(body.contains("function buildPageSizeMenu("), body);
		var fnBody = functionBody(body, "function buildPageSizeMenu(");
		assertTrue(fnBody.contains("\"aria-haspopup\", \"listbox\""), fnBody);
		assertTrue(fnBody.contains("\"aria-expanded\""), fnBody);
		assertTrue(fnBody.contains("\"role\", \"option\""), fnBody);
		assertTrue(fnBody.contains("\"aria-selected\""), fnBody);
		assertTrue(fnBody.contains("\"ArrowDown\""), fnBody);
		assertTrue(fnBody.contains("\"ArrowUp\""), fnBody);
		assertTrue(fnBody.contains("\"Escape\""), fnBody);
		assertTrue(fnBody.contains("ctx.dataTable.page.len("), fnBody);
		assertTrue(fnBody.contains(".focus()"), fnBody);
		assertTrue(fnBody.contains("stampChromeTip(btn, t(\"juneau.views.rowsPerPage\", \"Rows per page\"))"), fnBody);
		assertFalse(fnBody.contains("btn.title"), fnBody);
	}

	/**
	 * DataTables 2.1.8 {@code draw()} defaults to {@code resetPaging=true}, which jumps {@code _iDisplayStart}
	 * back to 0 after an explicit {@code page("next")} (and first/previous/last).  The four nav handlers must
	 * hold the current page with {@code draw(false)}.  Page-size changes keep the default {@code draw()} so a
	 * length change still returns to page 0.
	 */
	@Test void b05_buildPagingPill_navDrawHoldsCurrentPage_pageSizeDrawResets() throws Exception {
		var body = cWithMixin.get(ViewsMixin.VIEWS_JS_PATH).run().assertStatus(200).getContent().asString();
		var pillFnBody = functionBody(body, "function buildPagingPill(");
		assertTrue(pillFnBody.contains(".page(\"first\").draw(false)"), pillFnBody);
		assertTrue(pillFnBody.contains(".page(\"previous\").draw(false)"), pillFnBody);
		assertTrue(pillFnBody.contains(".page(\"next\").draw(false)"), pillFnBody);
		assertTrue(pillFnBody.contains(".page(\"last\").draw(false)"), pillFnBody);
		// The no-arg form ends `draw();` — `draw(false);` must not satisfy these.
		assertFalse(pillFnBody.contains(".page(\"first\").draw();"), pillFnBody);
		assertFalse(pillFnBody.contains(".page(\"previous\").draw();"), pillFnBody);
		assertFalse(pillFnBody.contains(".page(\"next\").draw();"), pillFnBody);
		assertFalse(pillFnBody.contains(".page(\"last\").draw();"), pillFnBody);

		var menuFnBody = functionBody(body, "function buildPageSizeMenu(");
		assertTrue(menuFnBody.contains("ctx.dataTable.page.len(value).draw();"), menuFnBody);
		assertFalse(menuFnBody.contains("ctx.dataTable.page.len(value).draw(false)"), menuFnBody);
	}

	//------------------------------------------------------------------------------------------------------------------
	// Top-toolbar-row regression (paging pill must sit ABOVE the table, in the SAME row as search + ribbon)
	//------------------------------------------------------------------------------------------------------------------

	/**
	 * Regression: the pill previously inserted its own ".juneau-view-pagingpill-row" next to DataTables' native
	 * info node, which (a) put it at the BOTTOM of the table by default, and (b) broke once `info:false` removed
	 * that info node entirely (the pill's insertion fallback appended to the END of the wrapper - still the
	 * bottom). buildToolbarRow(...) now owns ALL toolbar placement: pill + native search + ribbon assembled into
	 * ONE row and inserted as the wrapper's first child, i.e. above the table.  The wrapper is the real DT
	 * container ({@code findViewWrapper} → {@code .dt-container} / {@code .dataTables_wrapper}), not
	 * {@code table.parentNode}, which under DT2 is a nested layout cell that cannot see {@code .dt-search}.
	 */
	@Test void b02_buildToolbarRow_assemblesPillSearchAndRibbonAboveTheTable() throws Exception {
		var body = cWithMixin.get(ViewsMixin.VIEWS_JS_PATH).run().assertStatus(200).getContent().asString();
		var fnBody = functionBody(body, "function buildToolbarRow(");
		assertTrue(fnBody.contains("pill"), fnBody);
		assertTrue(fnBody.contains("bar"), fnBody);
		assertTrue(fnBody.contains(".querySelector(\".dataTables_filter, .dt-search\")"), fnBody);
		assertTrue(fnBody.contains("insertBefore(row, wrapper.firstChild)"), fnBody);
		// Control-row layout: a LEFT cluster (pill only) and a RIGHT cluster (search + ribbon + extras).
		assertTrue(fnBody.contains("juneau-view-toolbar-left"), fnBody);
		assertTrue(fnBody.contains("juneau-view-toolbar-right"), fnBody);
		assertTrue(fnBody.contains("left.appendChild(pill)"), fnBody);

		var findBody = functionBody(body, "function findViewWrapper(");
		assertTrue(findBody.contains(".dt-container, .dataTables_wrapper"), findBody);
		assertTrue(findBody.contains("table.closest("), findBody);

		var initBody = functionBody(body, "function constructTable(");
		assertTrue(initBody.contains("buildPagingPill("), initBody);
		assertTrue(initBody.contains("findViewWrapper(table)"), initBody);
		assertTrue(initBody.contains("buildToolbarRow(wrapper, pill, bar)"), initBody);
	}

	//------------------------------------------------------------------------------------------------------------------
	// Paging-pill shape CSS + native-control-hide selectors (DT1+DT2)
	//------------------------------------------------------------------------------------------------------------------

	@Test void c01_viewsCss_hidesNativeLengthAndPaginationControlsBothDtGenerations() throws Exception {
		var body = cWithMixin.get(ViewsMixin.VIEWS_CSS_PATH).run().assertStatus(200).getContent().asString();
		assertTrue(body.contains(".dataTables_length, .dt-length, .dataTables_paginate, .dt-paging {"), body);
		var hideStart = body.indexOf(".dataTables_length, .dt-length, .dataTables_paginate, .dt-paging {");
		var hideEnd = body.indexOf("}", hideStart);
		assertTrue(body.substring(hideStart, hideEnd).contains("display: none"), body);
		// DT2 leftover feature rows (search/length/paging) after the unified toolbar relocates those controls.
		assertTrue(body.contains(".dt-container > .dt-layout-row:not(.dt-layout-table) { display: none; }"), body);
	}

	/**
	 * Disabled First/Prev/Next/Last spend the grey-canvas solids, not the white-canvas composite
	 * ({@code #a3a3a3}/{@code #ffffff}) and not {@code opacity: 0.6}. The reference look is
	 * {@code #666}/{@code #fff}/{@code #ced4da} plus {@code :disabled}
	 * {@code opacity: 0.6}; those values over the {@code #f6f6f9} toolbar canvas
	 * are {@code #a0a0a1}/{@code #f6f6f9}; pager/ribbon/search share
	 * {@code --jc-chrome-control-border} ({@code var(--jc-control-border, #ced4da)}) enabled
	 * and disabled (not a second measured grey, not the faded {@code #dfe2e6} composite). Selectors include
	 * {@code div.dt-container .juneau-view-pagingpill} plus {@code svg} so they beat DataTables
	 * {@code .dt-paging-button} and so fill/border cannot stick on the wrong node.
	 */
	@SuppressWarnings({
		"java:S5961" // One CSS rule shape is asserted property-by-property; splitting would duplicate the fetch.
	})
	@Test void c02_viewsCss_hasPagingPillShapeAndDisabledGrey() throws Exception {
		var body = cWithMixin.get(ViewsMixin.VIEWS_CSS_PATH).run().assertStatus(200).getContent().asString();
		var start = body.indexOf(".juneau-view-pagingpill {");
		assertTrue(start >= 0, body);
		var end = body.indexOf("}", start);
		var region = body.substring(start, end);
		assertTrue(region.contains("border: none"), region);
		assertFalse(region.contains("border: 1px solid"), region);
		assertTrue(body.contains(".juneau-view-pagingpill-btn {"), body);
		assertTrue(body.contains("div.dt-container .juneau-view-pagingpill .juneau-view-pagingpill-btn:disabled"), body);
		assertTrue(body.contains("div.dt-container .juneau-view-pagingpill .juneau-view-pagingpill-btn:disabled svg"), body);
		assertTrue(body.contains("div.dt-container .juneau-view-pagingpill .juneau-view-pagingpill-btn:not(:disabled) svg"), body);
		assertTrue(body.contains("background-color: var(--jc-chrome-disabled-bg)"), body);
		assertTrue(body.contains("border-color: var(--jc-chrome-disabled-border)"), body);
		assertTrue(body.contains("color: var(--jc-chrome-icon)"), body);
		assertTrue(body.contains("--jc-chrome-icon: #666666;"), body);
		assertTrue(body.contains("--jc-chrome-disabled-bg: #f6f6f9;"), body);
		assertTrue(body.contains("--jc-chrome-disabled-color: #a0a0a1;"), body);
		assertTrue(body.contains("--jc-chrome-control-border: var(--jc-control-border, #ced4da);"), body);
		assertTrue(body.contains("--jc-chrome-button-border: var(--jc-chrome-control-border);"), body);
		assertTrue(body.contains("--jc-chrome-disabled-border: var(--jc-chrome-control-border);"), body);
		assertFalse(body.contains("--jc-chrome-button-border: #cfd4d9;"), body);
		assertFalse(body.contains("--jc-chrome-disabled-border: #cfd4d9;"), body);
		assertFalse(body.contains("--jc-chrome-disabled-border: #dfe2e6;"), body);
		assertFalse(body.contains("--jc-chrome-disabled-bg: #ffffff;"), body);
		assertFalse(body.contains("--jc-chrome-disabled-color: #a3a3a3;"), body);
		var disabledStart = body.indexOf("div.dt-container .juneau-view-pagingpill .juneau-view-pagingpill-btn:disabled,");
		assertTrue(disabledStart >= 0, body);
		var disabledBlock = body.substring(disabledStart, body.indexOf("}", disabledStart));
		assertTrue(disabledBlock.contains("opacity: 1"), disabledBlock);
		assertFalse(disabledBlock.contains("opacity: 0.6"), disabledBlock);
		assertTrue(body.contains("font-family: inherit"), body);
	}

	/**
	 * Regression: no inner vertical
	 * border between the four nav buttons (First/Prev/Next/Last) - the ribbon group dropped this same inner-border pattern
	 * but never reached the paging pill's own nav buttons, which kept a per-button
	 * "border-inline-end" segment divider.
	 *
	 * <p>The menu-button segment ({@code .juneau-view-pagingpill-menuwrap}) USED to keep its own divider on the
	 * theory that a different widget riding the same pill warranted a visible seam - but the reference center range
	 * segment has no side border at all, seamless against its neighbours exactly
	 * like the four nav buttons. That divider was the real root cause of a styling defect that repeated
	 * console-side band-aids never fixed (a color/override in the CONSUMING app cannot zero out a width+style
	 * pair the FRAMEWORK's own shipped rule re-asserts): it is now removed here too, so the whole pill - all five
	 * segments - is one seamless control.
	 */
	@Test void c08_viewsCss_pagingPillNavButtonsHaveNoInnerDivider() throws Exception {
		var body = cWithMixin.get(ViewsMixin.VIEWS_CSS_PATH).run().assertStatus(200).getContent().asString();
		var start = body.indexOf(".juneau-view-pagingpill-btn {");
		assertTrue(start >= 0, body);
		var end = body.indexOf("}", start);
		var region = body.substring(start, end);
		assertFalse(region.contains("border: none"), region);
		assertTrue(region.contains("border-top-width"), region);
		assertTrue(region.contains("border-inline-end-width: 0"), region);
		assertFalse(body.contains(".juneau-view-pagingpill-btn:last-child"), body);
		// The menu-button segment's own former divider is gone too - the whole
		// pill is now seamless, matching the borderless center range segment.
		assertTrue(body.contains(".juneau-view-pagingpill-menuwrap {"), body);
		var wrapStart = body.indexOf(".juneau-view-pagingpill-menuwrap {");
		var wrapEnd = body.indexOf("}", wrapStart);
		var wrapRegion = body.substring(wrapStart, wrapEnd);
		assertFalse(wrapRegion.contains("border-inline-end"), wrapRegion);
		assertFalse(wrapRegion.contains("border-inline-start"), wrapRegion);
	}

	/** Skip-glyph correction: the doubled chevron pulls its second host left to close the gap. */
	@Test void c09_viewsCss_pagingDoubleGlyphsAreTightened() throws Exception {
		var body = cWithMixin.get(ViewsMixin.VIEWS_CSS_PATH).run().assertStatus(200).getContent().asString();
		assertTrue(body.contains(".juneau-view-paging-double svg + svg {"), body);
		var start = body.indexOf(".juneau-view-paging-double svg + svg {");
		var end = body.indexOf("}", start);
		assertTrue(body.substring(start, end).contains("margin-inline-start: -"), body);
	}

	/**
	 * Regression: the DataTables info line ("Showing 0 to 0 of 0 entries...") must be disabled AT THE SOURCE
	 * (`info: false` in buildOptions(), juneau-views.js) rather than CSS-hidden - so there must be no
	 * ".dataTables_info"/".dt-info" hide rule left over in the CSS (a leftover rule would be dead code masking the
	 * fact the node no longer exists at all).
	 */
	@Test void c03_viewsCss_hasNoDeadInfoLineHideRule() throws Exception {
		var body = cWithMixin.get(ViewsMixin.VIEWS_CSS_PATH).run().assertStatus(200).getContent().asString();
		assertFalse(body.contains(".dataTables_info, .dt-info {"), body);
	}

	//------------------------------------------------------------------------------------------------------------------
	// Item 2 - ribbon container must lay its buttons out horizontally
	//------------------------------------------------------------------------------------------------------------------

	/**
	 * Regression: the ribbon CONTAINER (the div buildRibbon(...) in juneau-ribbon.js creates with class
	 * "juneau-view-ribbon") shipped with no CSS rule of its own - only ".juneau-view-ribbon-btn" was styled, which
	 * only centers a button's OWN icon and does nothing for its siblings - so buttons rendered one per line
	 * instead of as a horizontal ribbon. Asserts the CSS selector for the container that juneau-ribbon.js actually
	 * emits is present and lays out as a horizontal flex row.
	 */
	@Test void c04_viewsCss_ribbonContainerIsHorizontalFlexAndMatchesEmittedClassName() throws Exception {
		var css = cWithMixin.get(ViewsMixin.VIEWS_CSS_PATH).run().assertStatus(200).getContent().asString();
		var js = cWithMixin.get(ViewsMixin.RIBBON_JS_PATH).run().assertStatus(200).getContent().asString();
		assertTrue(js.contains("bar.className = \"juneau-view-ribbon\";"), js);
		assertTrue(css.contains(".juneau-view-ribbon {"), css);
		var start = css.indexOf(".juneau-view-ribbon {");
		var end = css.indexOf("}", start);
		var rule = css.substring(start, end);
		assertTrue(rule.contains("display: flex"), rule);
	}

	/**
	 * Regression (item 5's visual-feedback fix): a persisted `option`/`optionGroup` toggle (e.g. the release-manager
	 * "dropped-only" filter, `persist(true)`) can be active with NO visible affordance on the button - so a
	 * still-active filter left over from a prior session silently keeps filtering out every row, and looks
	 * identical to a bug.  The affordance is chrome.css's accent edge + wash on the `aria-pressed="true"` selector
	 * (selected = hover, spec section 4); the old neutral 2px border here made a pressed button wider than its
	 * hovered twin and is gone.
	 */
	@Test void c05_viewsCss_hasNoAriaPressedBorderWidthRule() throws Exception {
		var body = cWithMixin.get(ViewsMixin.VIEWS_CSS_PATH).run().assertStatus(200).getContent().asString();
		assertFalse(body.contains(".juneau-view-ribbon-btn[aria-pressed=\"true\"] {"), body);
	}

	/**
	 * Unified paging ribbon: the old standalone page-size {@code <select>} rule is gone; the central segment's
	 * menu-button/popup/option shapes exist instead.
	 */
	@Test void c06_viewsCss_hasPageSizeMenuShapeAndNoStandaloneSelect() throws Exception {
		var body = cWithMixin.get(ViewsMixin.VIEWS_CSS_PATH).run().assertStatus(200).getContent().asString();
		assertFalse(body.contains(".juneau-view-pagingpill-select"), body);
		assertTrue(body.contains(".juneau-view-pagingpill-menubtn {"), body);
		assertTrue(body.contains(".juneau-view-pagingpill-menu {"), body);
		assertTrue(body.contains(".juneau-view-pagingpill-menu-option {"), body);
		assertTrue(body.contains(".juneau-view-pagingpill-menu-option[aria-selected=\"true\"]"), body);
		// Selected-item check lives in a left-side ::before gutter, not a far-right ::after float.
		assertTrue(body.contains(".juneau-view-pagingpill-menu-option[aria-selected=\"true\"]::before"), body);
		assertFalse(body.contains(".juneau-view-pagingpill-menu-option[aria-selected=\"true\"]::after"), body);
	}

	/** data-testid hooks (selector-ambiguity removal): the unified paging ribbon and the right actions ribbon. */
	@Test void c07_pagingAndRibbonContainers_carryDataTestIdHooks() throws Exception {
		var viewsBody = cWithMixin.get(ViewsMixin.VIEWS_JS_PATH).run().assertStatus(200).getContent().asString();
		var pillFnBody = functionBody(viewsBody, "function buildPagingPill(");
		assertTrue(pillFnBody.contains("pill.dataset.testid = \"paging\""), pillFnBody);

		var ribbonBody = cWithMixin.get(ViewsMixin.RIBBON_JS_PATH).run().assertStatus(200).getContent().asString();
		var ribbonFnBody = functionBody(ribbonBody, "function buildRibbon(");
		assertTrue(ribbonFnBody.contains("bar.dataset.testid = \"ribbon\""), ribbonFnBody);
	}

	//------------------------------------------------------------------------------------------------------------------
	// Control-row layout item 3 - the "n-n of n" paging summary (pure formatThousands/pagingSummaryText + wiring)
	//------------------------------------------------------------------------------------------------------------------

	@Test void e01_formatThousands_insertsSeparatorsEveryThreeDigits() throws Exception {
		var body = cWithMixin.get(ViewsMixin.VIEWS_JS_PATH).run().assertStatus(200).getContent().asString();
		var fnBody = functionBody(body, "function formatThousands(");
		assertTrue(fnBody.contains("% 3 === 0"), fnBody);
	}

	@Test void e02_pagingSummaryText_matchesOneBasedInclusiveRangeAndEmptyCase() throws Exception {
		var body = cWithMixin.get(ViewsMixin.VIEWS_JS_PATH).run().assertStatus(200).getContent().asString();
		var fnBody = functionBody(body, "function pagingSummaryText(");
		assertTrue(fnBody.contains("pageInfo.start + 1"), fnBody);
		assertTrue(fnBody.contains("pageInfo.end"), fnBody);
		assertTrue(fnBody.contains("formatThousands(total)"), fnBody);
		assertTrue(fnBody.contains("\"0-0 of 0\""), fnBody);
	}

	@Test void e03_buildPagingPill_rendersSummaryTextInsideThePageSizeMenu() throws Exception {
		var body = cWithMixin.get(ViewsMixin.VIEWS_JS_PATH).run().assertStatus(200).getContent().asString();
		var pillFnBody = functionBody(body, "function buildPagingPill(");
		assertTrue(pillFnBody.contains("sizeMenu.refresh(pagingSummaryText(info)"), pillFnBody);
		var menuFnBody = functionBody(body, "function buildPageSizeMenu(");
		assertTrue(menuFnBody.contains("juneau-view-pagingpill-info"), menuFnBody);
	}

	//------------------------------------------------------------------------------------------------------------------
	// Unified paging ribbon regression - the old right-hand "page-controls-ribbon" (compact, ribbon-styled
	// prev/next duplicate) is GONE; paging exists in exactly ONE place.
	//------------------------------------------------------------------------------------------------------------------

	@Test void e04_buildCompactPagingRibbon_wasRemoved_pagingExistsInExactlyOnePlace() throws Exception {
		var body = cWithMixin.get(ViewsMixin.VIEWS_JS_PATH).run().assertStatus(200).getContent().asString();
		assertFalse(body.contains("function buildCompactPagingRibbon("), body);
		assertFalse(body.contains("juneau-view-pagingribbon"), body);
		var initBody = functionBody(body, "function constructTable(");
		assertFalse(initBody.contains("pagingRibbon"), initBody);
	}

	//------------------------------------------------------------------------------------------------------------------
	// Control-row layout item 4 - the legacy hidden per-column search row is gone
	//------------------------------------------------------------------------------------------------------------------

	@Test void e05_legacyColumnSearchRow_isNoLongerBuiltOrWired() throws Exception {
		var body = cWithMixin.get(ViewsMixin.VIEWS_JS_PATH).run().assertStatus(200).getContent().asString();
		assertFalse(body.contains("buildColumnSearchRow"), body);
		assertFalse(body.contains("buildColumnSearchToggleHandler"), body);
		assertFalse(body.contains("juneau-view-columnsearch"), body);
		var initBody = functionBody(body, "function constructTable(");
		assertFalse(initBody.contains("onColumnSearchToggle"), initBody);
	}
}
