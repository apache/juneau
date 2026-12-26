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

import java.util.*;

import org.apache.juneau.*;
import org.apache.juneau.console.*;
import org.junit.jupiter.api.*;

@SuppressWarnings({
	"java:S1192" // Page, contract and markup fixtures repeat across tests and read more clearly inline than as constants.
})
class PageContractAssert_A11y_Test extends TestBase {

	// ---------------------------------------------------------------------------------------------------------------
	// Fixture helpers
	// ---------------------------------------------------------------------------------------------------------------

	static final String CONTRACT = "{\"contractVersion\":\"1\",\"title\":\"T\",\"nav\":[],\"cards\":[]}";

	static String tpl(String kind, String id, String body) {
		return "<template data-" + kind + "=\"" + id + "\">" + body + "</template>";
	}

	static String pageOf(String htmlOpen, String head, String contract, String...templates) {
		return "<!DOCTYPE html>" + htmlOpen + "<head>" + head + "</head><body>"
			+ "<script type=\"application/json\" id=\"juneau-page\">" + contract + "</script>"
			+ String.join("", templates) + "</body></html>";
	}

	/** A complete page that passes DOCUMENT: lang and title present. */
	static String page(String contract, String...templates) {
		return pageOf("<html lang=\"en\">", "<title>T</title>", contract, templates);
	}

	static String fail(Runnable r) {
		return assertThrows(AssertionError.class, r::run).getMessage();
	}

	static PageContractAssert a(String html) {
		return PageContractAssert.assertPage(html);
	}

	// ---------------------------------------------------------------------------------------------------------------
	// Collection, skip, exempt
	// ---------------------------------------------------------------------------------------------------------------

	@Test void a01_cleanPagePasses() {
		a(page(CONTRACT)).hasNoA11yViolations();
	}

	@Test void a02_documentMissingLang() {
		var m = fail(() -> a(pageOf("<html>", "<title>T</title>", CONTRACT)).hasNoA11yViolations());
		assertTrue(m.startsWith("[DOCUMENT] path:html/lang "), m);
		assertTrue(m.contains("lang"), m);
		assertTrue(m.contains("exempt(DOCUMENT, \"path:html/lang\", reason)"), m);
	}

	@Test void a03_documentBlankLang() {
		var m = fail(() -> a(pageOf("<html lang=\" \">", "<title>T</title>", CONTRACT)).hasNoA11yViolations());
		assertTrue(m.contains("[DOCUMENT] path:html/lang"), m);
	}

	@Test void a04_documentMissingOrEmptyTitle() {
		var m1 = fail(() -> a(pageOf("<html lang=\"en\">", "", CONTRACT)).hasNoA11yViolations());
		assertTrue(m1.contains("[DOCUMENT] path:title "), m1);
		var m2 = fail(() -> a(pageOf("<html lang=\"en\">", "<title>  </title>", CONTRACT)).hasNoA11yViolations());
		assertTrue(m2.contains("[DOCUMENT] path:title "), m2);
	}

	@Test void a05_svgTitleInTemplateDoesNotSatisfyDocumentTitle() {
		var html = pageOf("<html lang=\"en\">", "", CONTRACT, tpl("card", "x", "<svg role=\"img\"><title>Chart</title></svg>"));
		var m = fail(() -> a(html).hasNoA11yViolations());
		assertTrue(m.contains("[DOCUMENT] path:title "), m);
	}

	@Test void a06_allViolationsAreCollectedOnePerLine() {
		var m = fail(() -> a(pageOf("<html>", "", CONTRACT)).hasNoA11yViolations());
		var lines = m.split("\n");
		assertEquals(2, lines.length, m);
		assertTrue(lines[0].startsWith("[DOCUMENT] "), m);
		assertTrue(lines[1].startsWith("[DOCUMENT] "), m);
	}

	@Test void a07_skipDisablesARule() {
		a(pageOf("<html>", "", CONTRACT)).hasNoA11yViolations(A11yOptions.create().skip(A11yRule.DOCUMENT));
	}

	@Test void a08_exemptSilencesOneTarget() {
		var o = A11yOptions.create().exempt(A11yRule.DOCUMENT, "path:html/lang", "fragment under test");
		var m = fail(() -> a(pageOf("<html>", "", CONTRACT)).hasNoA11yViolations(o));
		assertFalse(m.contains("path:html/lang"), m);
		assertTrue(m.contains("path:title"), m);
	}

	@Test void a09_unusedExemptionFails() {
		var o = A11yOptions.create().exempt(A11yRule.DOCUMENT, "path:html/lang", "stale");
		var m = fail(() -> a(page(CONTRACT)).hasNoA11yViolations(o));
		assertTrue(m.startsWith("[EXEMPT] unused exemption DOCUMENT path:html/lang"), m);
		assertTrue(m.contains("stale"), m);
	}

	@Test void a10_exemptionOfSkippedRuleIsNotReportedUnused() {
		var o = A11yOptions.create().skip(A11yRule.DOCUMENT).exempt(A11yRule.DOCUMENT, "path:html/lang", "skipped anyway");
		a(pageOf("<html>", "", CONTRACT)).hasNoA11yViolations(o);
	}

	@Test void a11_blankReasonIsRejectedAtBuildTime() {
		var bare = A11yOptions.create();
		assertThrows(IllegalArgumentException.class, () -> bare.exempt(A11yRule.DOCUMENT, "path:title", " "));
	}

	// ---------------------------------------------------------------------------------------------------------------
	// CONTROL_NAME
	// ---------------------------------------------------------------------------------------------------------------

	static String withCard(String body) {
		return page("{\"contractVersion\":\"1\",\"title\":\"T\",\"nav\":[],\"cards\":[{\"id\":\"orders\",\"type\":\"html\",\"template\":\"orders\",\"bare\":true}]}",
			tpl("card", "orders", body));
	}

	@Test void b01_namedControlsPass() {
		a(withCard("<button>Save</button><a href=\"/x\">Go</a><button aria-label=\"Close\"><i></i></button>"
			+ "<input id=\"q\" type=\"text\"><label for=\"q\">Query</label>"
			+ "<label>Name <input type=\"text\"></label>"
			+ "<input type=\"image\" alt=\"Send\" src=\"s.png\"><input type=\"button\" value=\"Run\">"
			+ "<input type=\"submit\"><input type=\"hidden\" name=\"token\">"
			+ "<select id=\"s\"><option>A</option></select><label for=\"s\">Pick</label>"
			+ "<span id=\"lbl\">Label</span><div role=\"switch\" aria-labelledby=\"lbl\"></div>"
			+ "<a href=\"/i\"><img alt=\"Home\" src=\"h.png\"></a>")).hasNamedControls();
	}

	@Test void b02_iconButtonWithoutNameFails() {
		var m = fail(() -> a(withCard("<button class=\"x\"><i></i></button>")).hasNamedControls());
		assertTrue(m.startsWith("[CONTROL_NAME] card:orders template:<button class=\"x\"> has no accessible name; add text, aria-label or aria-labelledby"), m);
		assertTrue(m.contains("(opt out with exempt(CONTROL_NAME, \"card:orders\", reason))"), m);
	}

	@Test void b03_titleAloneIsNotAName() {
		var m = fail(() -> a(withCard("<button title=\"Delete\"><i></i></button>")).hasNamedControls());
		assertTrue(m.contains("[CONTROL_NAME] card:orders"), m);
	}

	@Test void b04_missingLabelledbyIdFails() {
		var m = fail(() -> a(withCard("<div role=\"button\" aria-labelledby=\"nope\"></div>")).hasNamedControls());
		assertTrue(m.contains("aria-labelledby references missing id 'nope'"), m);
	}

	@Test void b05_labelledbyIdMayLiveElsewhereOnThePage() {
		var html = page(CONTRACT.replace("\"cards\":[]", "\"cards\":[{\"id\":\"orders\",\"type\":\"html\",\"template\":\"orders\",\"bare\":true}]"),
			tpl("card", "orders", "<div role=\"tab\" aria-labelledby=\"elsewhere\"></div>"), "<h1 id=\"elsewhere\">Page</h1>");
		a(html).hasNamedControls();
	}

	@Test void b06_unlabelledInputFails() {
		var m = fail(() -> a(withCard("<input type=\"text\" name=\"q\">")).hasNamedControls());
		assertTrue(m.contains("[CONTROL_NAME] card:orders template:<input"), m);
	}

	@Test void b07_roleControlsAreChecked() {
		for (var role : new String[]{"button", "link", "checkbox", "radio", "switch", "tab", "menuitem", "combobox", "textbox", "slider", "spinbutton"}) {
			var m = fail(() -> a(withCard("<div role=\"" + role + "\"></div>")).hasNamedControls());
			assertTrue(m.contains("[CONTROL_NAME]"), role + ": " + m);
		}
	}

	@Test void b08_hiddenControlsAreSkipped() {
		a(withCard("<div aria-hidden=\"true\"><button><i></i></button></div><button hidden><i></i></button>")).hasNamedControls();
	}

	@Test void b14_moreAriaWidgetRolesAreControls() {
		for (var role : new String[]{"option", "menuitemcheckbox", "menuitemradio", "searchbox", "treeitem", "scrollbar"}) {
			var m = fail(() -> a(withCard("<div role=\"" + role + "\"></div>")).hasNamedControls());
			assertTrue(m.contains("[CONTROL_NAME]"), role + ": " + m);
			a(withCard("<div role=\"" + role + "\" aria-label=\"L\"></div>")).hasNamedControls();
		}
	}

	@Test void b15_summaryAndContenteditableAreControls() {
		var m = fail(() -> a(withCard("<details><summary></summary></details><div contenteditable=\"true\"></div><div contenteditable></div>")).hasNamedControls());
		assertEquals(3, m.split("\n").length, m);
		a(withCard("<details><summary>More</summary></details><div contenteditable=\"true\" aria-label=\"Notes\"></div><div contenteditable=\"false\"></div>")).hasNamedControls();
	}

	@Test void b16_focusableElementNeedsAWidgetRole() {
		var m = fail(() -> a(withCard("<div tabindex=\"0\">x</div><span tabindex=\"3\">y</span><div tabindex=\"0\" role=\"presentation\">z</div>")).hasNamedControls());
		assertEquals(3, m.split("\n").length, m);
		assertTrue(m.contains("is focusable (tabindex) but has no widget role"), m);
		a(withCard("<div tabindex=\"-1\">x</div><div tabindex=\"0\" role=\"button\">Go</div><a tabindex=\"0\">x</a><button tabindex=\"0\">B</button>"
			+ "<div tabindex=\"0\" role=\"region\" aria-label=\"Scroll\">r</div><div tabindex=\"0\" hidden>h</div>")).hasNamedControls();
	}

	@Test void b09_slotTemplatesAreScannedAndLabelledAsSlots() {
		var html = page(CONTRACT, tpl("slot", "header.actions", "<button><i></i></button>"));
		var m = fail(() -> a(html).hasNamedControls());
		assertTrue(m.contains("[CONTROL_NAME] slot:header.actions"), m);
	}

	@Test void b10_logoNeedsAltOrHeaderTitle() {
		var bad = "{\"contractVersion\":\"1\",\"title\":\"T\",\"header\":{\"logo\":{\"src\":\"/l.png\"}},\"nav\":[],\"cards\":[]}";
		var m = fail(() -> a(page(bad)).hasNamedControls());
		assertTrue(m.contains("[CONTROL_NAME] path:header.logo"), m);
		a(page(bad.replace("\"src\":\"/l.png\"", "\"src\":\"/l.png\",\"alt\":\"Acme\""))).hasNamedControls();
		a(page(bad.replace("\"header\":{", "\"header\":{\"title\":\"Acme\","))).hasNamedControls();
	}

	@Test void b11_emptyContractTitleFails() {
		var m = fail(() -> a(page("{\"contractVersion\":\"1\",\"title\":\"\",\"nav\":[],\"cards\":[]}")).hasNamedControls());
		assertTrue(m.contains("[CONTROL_NAME] path:title " + A11yContext.PAGE_TITLE_DETAIL), m);
	}

	@Test void b12_pageTitleReportedOnceAcrossRules() {
		var html = pageOf("<html lang=\"en\">", "", "{\"contractVersion\":\"1\",\"title\":\"\",\"nav\":[],\"cards\":[]}");
		var m = fail(() -> a(html).hasNoA11yViolations());
		assertEquals(1, m.split("path:title ").length - 1, m);
		assertTrue(m.startsWith("[DOCUMENT] path:title"), m);
	}

	@Test void b13_actionsNeedLabelOrId() {
		var c = "{\"contractVersion\":\"1\",\"title\":\"T\",\"nav\":[],\"cards\":[{\"id\":\"ch\",\"type\":\"chart\",\"title\":\"C\","
			+ "\"actions\":[{\"endpoint\":\"/a\",\"method\":\"POST\"}],"
			+ "\"table\":{\"rowActions\":[{\"endpoint\":\"/b\"}]}}]}";
		var m = fail(() -> a(page(c)).hasNamedControls());
		assertTrue(m.contains("[CONTROL_NAME] path:/cards/ch/actions[0]"), m);
		assertTrue(m.contains("[CONTROL_NAME] path:/cards/ch/table/rowActions[0]"), m);
		a(page(c.replace("{\"endpoint\":\"/a\"", "{\"id\":\"a\",\"endpoint\":\"/a\"").replace("{\"endpoint\":\"/b\"", "{\"label\":\"B\",\"endpoint\":\"/b\""))).hasNamedControls();
	}

	// ---------------------------------------------------------------------------------------------------------------
	// LANDMARKS
	// ---------------------------------------------------------------------------------------------------------------

	static String contract(String extra) {
		return "{\"contractVersion\":\"1\",\"title\":\"T\"," + extra + "\"cards\":[]}";
	}

	@Test void c01_predictionTable() {
		assertEquals(List.of("main"), a(page(contract("\"nav\":[],"))).predictedLandmarks());
		assertEquals(List.of("banner", "main"), a(page(contract("\"header\":{\"title\":\"H\"},\"nav\":[],"))).predictedLandmarks());
		assertEquals(List.of("main"), a(page(contract("\"header\":{\"slots\":{\"banner\":\"header.banner\"}},\"nav\":[],"))).predictedLandmarks());
		assertEquals(List.of("banner", "main"), a(page(contract("\"header\":{\"slots\":{\"replace\":\"header.replace\"}},\"nav\":[],"))).predictedLandmarks());
		assertEquals(List.of("navigation:T", "main"), a(page(contract("\"header\":{},\"nav\":[{\"id\":\"a\",\"label\":\"A\",\"href\":\"/a\"}],"))).predictedLandmarks());
		assertEquals(List.of("navigation:T", "main", "contentinfo"), a(page(contract("\"nav\":[{\"id\":\"a\",\"label\":\"A\",\"href\":\"/a\"}],\"footer\":{\"text\":\"F\"},"))).predictedLandmarks());
		assertEquals(List.of("banner", "navigation:H", "main", "contentinfo"),
			a(page(contract("\"header\":{\"title\":\"H\"},\"nav\":[{\"id\":\"a\",\"label\":\"A\",\"href\":\"/a\"}],\"footer\":{},"))).predictedLandmarks());
	}


	@Test void c02_footerWithEmptyObjectIsStillContentinfo() {
		assertTrue(a(page(contract("\"nav\":[],\"footer\":{},"))).predictedLandmarks().contains("contentinfo"));
	}

	@Test void c03_navWithNoNameFails() {
		var m = fail(() -> a(page("{\"contractVersion\":\"1\",\"title\":\"\",\"nav\":[{\"id\":\"a\",\"label\":\"A\",\"href\":\"/a\"}],\"cards\":[]}")).hasLandmarks());
		assertTrue(m.contains("[LANDMARKS] path:nav "), m);
	}

	@Test void c04_replaceSlotMustSupplyBanner() {
		var c = contract("\"header\":{\"slots\":{\"replace\":\"header.replace\"}},\"nav\":[],");
		var m = fail(() -> a(page(c, tpl("slot", "header.replace", "<div>x</div>"))).hasLandmarks());
		assertTrue(m.contains("[LANDMARKS] slot:header.replace "), m);
		a(page(c, tpl("slot", "header.replace", "<header>x</header>"))).hasLandmarks();
		a(page(c, tpl("slot", "header.replace", "<div role=\"banner\">x</div>"))).hasLandmarks();
	}

	@Test void c05_mainInTemplateIsDuplicateMain() {
		var c = CONTRACT.replace("\"cards\":[]", "\"cards\":[{\"id\":\"x\",\"type\":\"html\"}]");
		var m1 = fail(() -> a(page(c, tpl("card", "x", "<main>x</main>"))).hasLandmarks());
		assertTrue(m1.contains("[LANDMARKS] card:x ") && m1.contains("duplicate main"), m1);
		var m2 = fail(() -> a(page(c, tpl("card", "x", "<div role=\"main\">x</div>"))).hasLandmarks());
		assertTrue(m2.contains("duplicate main"), m2);
	}

	@Test void c06_templateNavNeedsALabel() {
		var m = fail(() -> a(page(CONTRACT, tpl("card", "x", "<nav><a href=\"/a\">A</a></nav>"))).hasLandmarks());
		assertTrue(m.contains("[LANDMARKS] card:x ") && m.contains("navigation landmark has no label"), m);
		a(page(CONTRACT, tpl("card", "x", "<nav aria-label=\"Local\"><a href=\"/a\">A</a></nav>"))).hasLandmarks();
		var m2 = fail(() -> a(page(CONTRACT, tpl("card", "x", "<div role=\"navigation\"></div>"))).hasLandmarks());
		assertTrue(m2.contains("navigation landmark has no label"), m2);
	}

	@Test void c07_navLabelsMustBeUniqueIncludingTheShellNav() {
		var two = tpl("card", "x", "<nav aria-label=\"Local\"></nav><nav aria-label=\"local\"></nav>");
		var m = fail(() -> a(page(CONTRACT, two)).hasLandmarks());
		assertTrue(m.contains("navigation label 'local' is already used"), m);
		var shell = contract("\"nav\":[{\"id\":\"a\",\"label\":\"A\",\"href\":\"/a\"}],");
		var m2 = fail(() -> a(page(shell, tpl("card", "x", "<nav aria-label=\"T\"></nav>"))).hasLandmarks());
		assertTrue(m2.contains("navigation label 'T' is already used by path:nav"), m2);
	}

	@Test void c08_nestedLandmarksFail() {
		var m = fail(() -> a(page(CONTRACT, tpl("card", "x", "<nav aria-label=\"N\"><header>h</header></nav>"))).hasLandmarks());
		assertTrue(m.contains("[LANDMARKS] card:x ") && m.contains("nested"), m);
		var m2 = fail(() -> a(page(CONTRACT, tpl("card", "x", "<aside><nav aria-label=\"N\"></nav></aside>"))).hasLandmarks());
		assertTrue(m2.contains("nested"), m2);
	}

	@Test void c09_headerAndFooterUnderSectioningElementsAreNotLandmarks() {
		a(page(CONTRACT, tpl("card", "x", "<article><header>h</header><footer>f</footer></article><section><header>h</header></section>"))).hasLandmarks();
	}

	@Test void c10_secondBannerOrContentinfoFails() {
		var shell = contract("\"header\":{\"title\":\"H\"},\"nav\":[],\"footer\":{},");
		var m = fail(() -> a(page(shell, tpl("card", "x", "<header>h</header><footer>f</footer>"))).hasLandmarks());
		assertTrue(m.contains("[LANDMARKS] card:x ") && m.contains("is a second banner landmark; the shell header already provides one"), m);
		assertTrue(m.contains("is a second contentinfo landmark; the shell footer already provides one"), m);
		a(page(shell, tpl("card", "x", "<article><header>h</header><footer>f</footer></article>"))).hasLandmarks();
		// Without a shell banner or footer the first template one is allowed, and a repeat is not.
		var bare = contract("\"nav\":[],");
		a(page(bare, tpl("card", "x", "<header>h</header><footer>f</footer>"))).hasLandmarks();
		var m2 = fail(() -> a(page(bare, tpl("card", "x", "<header>h</header>"), tpl("card", "y", "<div role=\"banner\">h</div>"))).hasLandmarks());
		assertTrue(m2.contains("[LANDMARKS] card:y ") && m2.contains("second banner"), m2);
	}

	@Test void c11_replaceSlotBannerIsTheOneBannerAllowed() {
		var c = contract("\"header\":{\"slots\":{\"replace\":\"header.replace\"}},\"nav\":[],");
		a(page(c, tpl("slot", "header.replace", "<header>x</header>"))).hasLandmarks();
		var m = fail(() -> a(page(c, tpl("slot", "header.replace", "<header>x</header><div role=\"banner\">y</div>"))).hasLandmarks());
		assertTrue(m.contains("[LANDMARKS] slot:header.replace ") && m.contains("second banner"), m);
	}

	@Test void c12_searchAndComplementaryNeedALabel() {
		var m = fail(() -> a(page(CONTRACT, tpl("card", "x", "<div role=\"search\"></div><aside></aside><search></search>"))).hasLandmarks());
		assertEquals(3, m.split("\n").length, m);
		assertTrue(m.contains("search landmark has no label") && m.contains("complementary landmark has no label"), m);
		a(page(CONTRACT, tpl("card", "x", "<div role=\"search\" aria-label=\"Find\"></div><div id=\"l\">Notes</div><div role=\"complementary\" aria-labelledby=\"l\"></div>"))).hasLandmarks();
	}

	// ---------------------------------------------------------------------------------------------------------------
	// HEADING_ORDER
	// ---------------------------------------------------------------------------------------------------------------

	static String cardsPage(String cardsJson, String...templates) {
		return page("{\"contractVersion\":\"1\",\"title\":\"T\",\"nav\":[],\"cards\":" + cardsJson + "}", templates);
	}

	@Test void d01_orderedHeadingsPass() {
		a(cardsPage("[{\"id\":\"a\",\"type\":\"html\",\"title\":\"A\"},{\"id\":\"b\",\"type\":\"html\",\"title\":\"B\"}]",
			tpl("card", "a", "<h3>Sub</h3><h3>Sub2</h3><h4>Deep</h4>"), tpl("card", "b", "<h3>Sub</h3>"))).hasHeadingOrder();
	}

	@Test void d02_jumpAfterCardTitleFails() {
		var m = fail(() -> a(cardsPage("[{\"id\":\"a\",\"type\":\"html\",\"title\":\"A\"}]", tpl("card", "a", "<h4>Deep</h4>"))).hasHeadingOrder());
		assertTrue(m.contains("[HEADING_ORDER] card:a ") && m.contains("jumps from h2 to h4"), m);
	}

	@Test void d03_bareCardHasNoTitleHeading() {
		a(cardsPage("[{\"id\":\"a\",\"type\":\"html\",\"title\":\"A\",\"bare\":true}]", tpl("card", "a", "<h4>First</h4>"))).hasHeadingOrder();
	}

	@Test void d04_firstHeadingMayBeAnyLevel() {
		a(cardsPage("[{\"id\":\"a\",\"type\":\"html\"}]", tpl("card", "a", "<h3>x</h3>"))).hasHeadingOrder();
	}

	@Test void d05_noH1IsFineButSecondH1Fails() {
		a(cardsPage("[{\"id\":\"a\",\"type\":\"html\"}]", tpl("card", "a", "<h1>Page</h1>"))).hasHeadingOrder();
		var m = fail(() -> a(cardsPage("[{\"id\":\"a\",\"type\":\"html\"},{\"id\":\"b\",\"type\":\"html\"}]",
			tpl("card", "a", "<h1>One</h1>"), tpl("card", "b", "<h1>Two</h1>"))).hasHeadingOrder());
		assertTrue(m.contains("[HEADING_ORDER] card:b ") && m.contains("second h1"), m);
	}

	@Test void d06_emptyHeadingFailsUnlessLabelled() {
		var m = fail(() -> a(cardsPage("[{\"id\":\"a\",\"type\":\"html\"}]", tpl("card", "a", "<h3></h3>"))).hasHeadingOrder());
		assertTrue(m.contains("[HEADING_ORDER] card:a ") && m.contains("empty heading"), m);
		a(cardsPage("[{\"id\":\"a\",\"type\":\"html\"}]", tpl("card", "a", "<h3 aria-label=\"L\"></h3>"))).hasHeadingOrder();
	}

	@Test void d08_roleHeadingCountsAtItsAriaLevel() {
		var one = "[{\"id\":\"a\",\"type\":\"html\"}]";
		var m = fail(() -> a(cardsPage(one, tpl("card", "a", "<h2>t</h2><div role=\"heading\" aria-level=\"5\">x</div>"))).hasHeadingOrder());
		assertTrue(m.contains("[HEADING_ORDER] card:a ") && m.contains("jumps from h2 to h5"), m);
		a(cardsPage(one, tpl("card", "a", "<h2>t</h2><div role=\"heading\" aria-level=\"3\">x</div><div role=\"heading\">y</div>"))).hasHeadingOrder();
		var m2 = fail(() -> a(cardsPage(one, tpl("card", "a", "<div role=\"heading\" aria-level=\"1\"></div>"))).hasHeadingOrder());
		assertTrue(m2.contains("empty heading"), m2);
		var m3 = fail(() -> a(cardsPage("[{\"id\":\"a\",\"type\":\"html\"},{\"id\":\"b\",\"type\":\"html\"}]",
			tpl("card", "a", "<h1>One</h1>"), tpl("card", "b", "<div role=\"heading\" aria-level=\"1\">Two</div>"))).hasHeadingOrder());
		assertTrue(m3.contains("second h1"), m3);
		a(cardsPage(one, tpl("card", "a", "<div role=\"heading\" aria-level=\"9\">x</div>"))).hasHeadingOrder();
	}

	@Test void d07_dashboardTitleIsAnH2BeforeItsFirstPanelCard() {
		var c = "{\"contractVersion\":\"1\",\"title\":\"T\",\"nav\":[],\"dashboard\":{\"id\":\"d\",\"title\":\"Dash\",\"panels\":[{\"card\":\"a\"}]},"
			+ "\"cards\":[{\"id\":\"a\",\"type\":\"html\",\"bare\":true}]}";
		var m = fail(() -> a(page(c, tpl("card", "a", "<h4>x</h4>"))).hasHeadingOrder());
		assertTrue(m.contains("jumps from h2 to h4"), m);
		a(page(c, tpl("card", "a", "<h3>x</h3>"))).hasHeadingOrder();
	}

	@Test void d08_nestedCardTitlesAreH2InDocumentOrder() {
		var cards = "[{\"id\":\"sw\",\"type\":\"switcher\",\"title\":\"S\",\"views\":[{\"card\":{\"id\":\"n\",\"type\":\"html\",\"title\":\"N\",\"template\":\"n\"}}]}]";
		var m = fail(() -> a(cardsPage(cards, tpl("card", "n", "<h4>x</h4>"))).hasHeadingOrder());
		assertTrue(m.contains("[HEADING_ORDER] card:n ") && m.contains("jumps from h2 to h4"), m);
	}

	@Test void d09_slotHeadingsOnlyCountForH1AndEmpty() {
		a(page(CONTRACT, tpl("slot", "footer.content", "<h6>tiny</h6>"))).hasHeadingOrder();
		var m = fail(() -> a(page(CONTRACT, tpl("slot", "footer.content", "<h2></h2>"))).hasHeadingOrder());
		assertTrue(m.contains("[HEADING_ORDER] slot:footer.content "), m);
	}

	// ---------------------------------------------------------------------------------------------------------------
	// TEXT_ALTERNATIVE
	// ---------------------------------------------------------------------------------------------------------------

	@Test void e01_chartNeedsTitleOrSummary() {
		var m = fail(() -> a(cardsPage("[{\"id\":\"ch\",\"type\":\"chart\"}]")).hasTextAlternatives());
		assertTrue(m.contains("[TEXT_ALTERNATIVE] card:ch ") && m.contains("title or a11y.summary"), m);
		a(cardsPage("[{\"id\":\"ch\",\"type\":\"chart\",\"title\":\"Revenue\"}]")).hasTextAlternatives();
		a(cardsPage("[{\"id\":\"ch\",\"type\":\"chart\",\"a11y\":{\"summary\":\"Up 5%\"}}]")).hasTextAlternatives();
	}

	@Test void e02_chartWithTableAndDataTabOffAndNoSummaryFails() {
		var m = fail(() -> a(cardsPage("[{\"id\":\"ch\",\"type\":\"chart\",\"title\":\"R\",\"a11y\":{\"table\":false}}]")).hasTextAlternatives());
		assertTrue(m.contains("[TEXT_ALTERNATIVE] card:ch ") && m.contains("a11y.table=false"), m);
		a(cardsPage("[{\"id\":\"ch\",\"type\":\"chart\",\"title\":\"R\",\"dataTab\":true,\"a11y\":{\"table\":false}}]")).hasTextAlternatives();
		a(cardsPage("[{\"id\":\"ch\",\"type\":\"chart\",\"title\":\"R\",\"a11y\":{\"table\":false,\"summary\":\"s\"}}]")).hasTextAlternatives();
	}

	@Test void e03_terminalAndJobLogNeedTitle() {
		for (var type : new String[]{"terminal", "job-log"}) {
			var m = fail(() -> a(cardsPage("[{\"id\":\"t\",\"type\":\"" + type + "\"}]")).hasTextAlternatives());
			assertTrue(m.contains("[TEXT_ALTERNATIVE] card:t "), type + ": " + m);
			a(cardsPage("[{\"id\":\"t\",\"type\":\"" + type + "\",\"title\":\"Console\"}]")).hasTextAlternatives();
		}
	}

	@Test void e04_imgNeedsAltAttributeButEmptyIsFine() {
		var m = fail(() -> a(page(CONTRACT, tpl("card", "x", "<img src=\"a.png\">"))).hasTextAlternatives());
		assertTrue(m.contains("[TEXT_ALTERNATIVE] card:x template:<img src=\"a.png\"> "), m);
		a(page(CONTRACT, tpl("card", "x", "<img src=\"a.png\" alt=\"\"><img src=\"b.png\" alt=\"B\">"))).hasTextAlternatives();
	}

	@Test void e05_svgNeedsAName() {
		var bad = fail(() -> a(page(CONTRACT, tpl("card", "x", "<svg viewBox=\"0 0 1 1\"></svg>"))).hasTextAlternatives());
		assertTrue(bad.contains("[TEXT_ALTERNATIVE] card:x template:<svg"), bad);
		a(page(CONTRACT, tpl("card", "x", "<svg aria-label=\"S\"></svg><svg><title>T</title></svg><svg role=\"presentation\"></svg><svg role=\"none\"></svg>"
			+ "<svg aria-hidden=\"true\"></svg>"))).hasTextAlternatives();
	}

	@Test void e06_canvasNeedsAName() {
		var m = fail(() -> a(page(CONTRACT, tpl("card", "x", "<canvas></canvas>"))).hasTextAlternatives());
		assertTrue(m.contains("[TEXT_ALTERNATIVE] card:x template:<canvas>"), m);
		a(page(CONTRACT, tpl("card", "x", "<canvas aria-label=\"C\"></canvas><canvas role=\"presentation\"></canvas>"))).hasTextAlternatives();
	}

	@Test void e07_progressAndMeterNeedAName() {
		var m = fail(() -> a(page(CONTRACT, tpl("card", "x", "<progress value=\"1\"></progress><meter></meter><div role=\"progressbar\"></div><div role=\"meter\"></div>"))).hasTextAlternatives());
		assertEquals(4, m.split("\n").length, m);
		a(page(CONTRACT, tpl("card", "x", "<progress aria-label=\"P\"></progress><meter aria-label=\"M\"></meter>"
			+ "<div role=\"progressbar\" aria-label=\"B\"></div><div role=\"meter\" aria-label=\"R\"></div>"))).hasTextAlternatives();
	}

	@Test void e08_embeddedContentNeedsATextAlternative() {
		var bad = "<area href=\"/a\"><iframe src=\"x\"></iframe><object data=\"o\"></object><embed src=\"e\"><video src=\"v\"></video><audio src=\"a\"></audio>"
			+ "<input type=\"image\" src=\"i.png\"><div role=\"img\"></div>";
		var m = fail(() -> a(page(CONTRACT, tpl("card", "x", bad))).hasTextAlternatives());
		assertEquals(8, m.split("\n").length, m);
		for (var w : new String[]{"area has no alt", "iframe has no title", "object has no text alternative", "embed has no text alternative",
			"video has no text alternative", "audio has no text alternative", "image button has no alt", "role=img has no text alternative"})
			assertTrue(m.contains(w), w + ": " + m);
	}

	@Test void e09_embeddedContentWithAlternativesPasses() {
		a(page(CONTRACT, tpl("card", "x", "<map><area href=\"/a\" alt=\"A\"><area href=\"/b\" aria-label=\"B\"><area></map>"
			+ "<iframe src=\"x\" title=\"Frame\"></iframe><object data=\"o\">Fallback</object><embed src=\"e\" aria-label=\"E\">"
			+ "<video src=\"v\"><track kind=\"captions\" src=\"c.vtt\"></video><audio src=\"a\" aria-label=\"Clip\"></audio>"
			+ "<input type=\"image\" alt=\"Go\" src=\"i.png\"><div role=\"img\" aria-label=\"Chart\"></div><iframe hidden></iframe>"))).hasTextAlternatives();
		var m = fail(() -> a(page(CONTRACT, tpl("card", "x", "<video src=\"v\"><track kind=\"metadata\" src=\"m.vtt\"></video>"))).hasTextAlternatives());
		assertTrue(m.contains("video has no text alternative"), m);
	}

	// ---------------------------------------------------------------------------------------------------------------
	// THEME_CONTRAST
	// ---------------------------------------------------------------------------------------------------------------

	static String themed(String name) {
		return "{\"contractVersion\":\"1\",\"title\":\"T\",\"theme\":{\"name\":\"" + name + "\"},\"nav\":[],\"cards\":[]}";
	}

	@Test void f01_allStockThemesPassBothSchemes() {
		for (var name : new String[]{"open", "gray", "light-brown", "light-red", "red"})
			a(page(themed(name))).hasThemeContrast();
	}

	@Test void f02_noThemeInContractMeansOpen() {
		a(page(CONTRACT)).hasThemeContrast();
	}

	@Test void f03_unknownThemeNameFailsWithHint() {
		var m = fail(() -> a(page(themed("acme"))).hasThemeContrast());
		assertTrue(m.startsWith("[THEME_CONTRAST] path:theme theme 'acme' is not a stock theme; pass the Theme to hasThemeContrast(theme)"), m);
	}

	@Test void f04_customThemeIsCheckedAndFailuresNameTokenAndScheme() {
		var bad = Theme.create("acme").token("--jc-card-bg", "#ffffff").token("--jc-text", "#cccccc").token("--jc-text-soft", "#222222")
			.token("--jc-text-muted", "#222222").token("--jc-link", "#222222").token("--jc-chrome-bg", "#ffffff")
			.token("--jc-accent", "#222222").build();
		var m = fail(() -> a(page(themed("acme"))).hasThemeContrast(bad));
		assertTrue(m.contains("[THEME_CONTRAST] path:theme/--jc-text/--jc-card-bg/light --jc-text on --jc-card-bg (light) is "), m);
		assertTrue(m.contains(":1, below 4.5:1"), m);
	}

	@Test void f05_hasNoA11yViolationsUsesOptionsTheme() {
		var bad = Theme.create("acme").token("--jc-card-bg", "#ffffff").token("--jc-text", "#cccccc").build();
		var m = fail(() -> a(page(themed("acme"))).hasNoA11yViolations(A11yOptions.create().theme(bad)));
		assertTrue(m.contains("[THEME_CONTRAST] path:theme/--jc-text"), m);
	}

	@Test void f06_contrastPairAddsACheck() {
		var o = A11yOptions.create().contrastPair("--jc-text-muted", "--jc-chrome-bg", 7);
		var m = fail(() -> a(page(themed("red"))).hasNoA11yViolations(o));
		assertTrue(m.contains("[THEME_CONTRAST] path:theme/--jc-text-muted/--jc-chrome-bg/light --jc-text-muted on --jc-chrome-bg"), m);
	}

	@Test void f07_exemptionOnTokenTarget() {
		var o = A11yOptions.create().contrastPair("--jc-text-muted", "--jc-chrome-bg", 7)
			.exempt(A11yRule.THEME_CONTRAST, "path:theme/--jc-text-muted/--jc-chrome-bg/light", "known theme finding")
			.exempt(A11yRule.THEME_CONTRAST, "path:theme/--jc-text-muted/--jc-chrome-bg/dark", "known theme finding");
		a(page(themed("red"))).hasNoA11yViolations(o);
	}

	@Test void f07b_anExemptionNamesOnePairAndSchemeNotEveryUseOfAToken() {
		var o = A11yOptions.create().contrastPair("--jc-text-muted", "--jc-chrome-bg", 7)
			.exempt(A11yRule.THEME_CONTRAST, "path:theme/--jc-text-muted/--jc-card-bg/light", "a different pair");
		var m = fail(() -> a(page(themed("red"))).hasNoA11yViolations(o));
		assertTrue(m.contains("path:theme/--jc-text-muted/--jc-chrome-bg/light"), m);
	}

	@Test void f08_defaultTableIsNotVacuousOnStockThemes() {
		for (var t : new Theme[]{Theme.OPEN, Theme.GRAY, Theme.LIGHT_BROWN, Theme.LIGHT_RED, Theme.RED})
			for (var dark : new boolean[]{false, true})
				assertTrue(A11yContrastRule.defaultPairs(ContrastMath.scheme(t, dark)).size() >= 12,
					t.getName() + (dark ? " dark" : " light") + ": " + A11yContrastRule.defaultPairs(ContrastMath.scheme(t, dark)).size());
	}

	@Test void f10_mutedTextOnChromeIsInTheDefaultTable() {
		var bad = Theme.create("acme").token("--jc-card-bg", "#ffffff").token("--jc-chrome-bg", "#eeeeee")
			.token("--jc-text-muted", "#aaaaaa").build();
		var m = fail(() -> a(page(themed("acme"))).hasThemeContrast(bad));
		assertTrue(m.contains("[THEME_CONTRAST] path:theme/--jc-text-muted/--jc-chrome-bg/light --jc-text-muted on --jc-chrome-bg"), m);
		for (var t : new Theme[]{Theme.OPEN, Theme.GRAY, Theme.LIGHT_BROWN, Theme.LIGHT_RED, Theme.RED})
			a(page(themed(t.getName()))).hasThemeContrast(t);
	}

	@Test void f09_missingDefaultTokensAreSkippedButExplicitPairsReport() {
		var sparse = Theme.create("acme").token("--jc-card-bg", "#ffffff").token("--jc-text", "#000000").build();
		a(page(themed("acme"))).hasThemeContrast(sparse);
		var m = fail(() -> a(page(themed("acme"))).hasNoA11yViolations(A11yOptions.create().theme(sparse).contrastPair("--jc-nope", "--jc-card-bg", 3)));
		assertTrue(m.contains("[THEME_CONTRAST] path:theme/--jc-nope/--jc-card-bg/light --jc-nope is not defined"), m);
	}

	// ---------------------------------------------------------------------------------------------------------------
	// Checker hardening: document, names, landmarks, headings, contrast
	// ---------------------------------------------------------------------------------------------------------------

	@Test void g01_dataLangIsNotLang() {
		var m = fail(() -> a(pageOf("<html data-lang=\"fr\">", "<title>T</title>", CONTRACT)).hasNoA11yViolations());
		assertTrue(m.startsWith("[DOCUMENT] path:html/lang "), m);
		a(pageOf("<html data-lang=\"fr\" lang=\"en\">", "<title>T</title>", CONTRACT)).hasNoA11yViolations();
		a(pageOf("<html lang=en>", "<title>T</title>", CONTRACT)).hasNoA11yViolations();
	}

	@Test void g02_commentedTitleIsNotATitle() {
		var m = fail(() -> a(pageOf("<html lang=\"en\">", "<!-- <title>T</title> -->", CONTRACT)).hasNoA11yViolations());
		assertTrue(m.contains("[DOCUMENT] path:title "), m);
		a(pageOf("<html lang=\"en\">", "<!-- old --><title>T</title>", CONTRACT)).hasNoA11yViolations();
	}

	@Test void g03_commentedHtmlTagIsIgnored() {
		var m = fail(() -> a("<!DOCTYPE html><!-- <html lang=\"en\"> --><html><head><title>T</title></head><body>"
			+ "<script type=\"application/json\" id=\"juneau-page\">" + CONTRACT + "</script></body></html>").hasNoA11yViolations());
		assertTrue(m.contains("[DOCUMENT] path:html/lang "), m);
	}

	@Test void g04_outOfRangeCharacterReferenceDoesNotAbortTheRun() {
		a(withCard("<button>&#99999999999;</button><button>&#x110000;</button>")).hasNamedControls();
	}

	@Test void g05_labelledbyMustResolveToText() {
		var m = fail(() -> a(withCard("<div role=\"button\" aria-labelledby=\"e\"></div><span id=\"e\"></span>")).hasNamedControls());
		assertTrue(m.contains("aria-labelledby references only elements with no text"), m);
		a(withCard("<div role=\"button\" aria-labelledby=\"e\"></div><span id=\"e\" aria-label=\"Named\"></span>")).hasNamedControls();
		a(withCard("<div role=\"button\" aria-labelledby=\"e f\"></div><span id=\"e\"></span><span id=f>Text</span>")).hasNamedControls();
	}

	@Test void g06_idLookupReadsRealIdAttributesOnly() {
		var m = fail(() -> a(withCard("<div role=\"button\" aria-labelledby=\"t\"></div><span data-id=\"t\">Text</span>")).hasNamedControls());
		assertTrue(m.contains("aria-labelledby references missing id 't'"), m);
		a(withCard("<div role=\"button\" aria-labelledby=\"t\"></div><span id=t>Text</span>")).hasNamedControls();
	}

	@Test void g07_svgAndCanvasLabelledbyMustResolve() {
		var m = fail(() -> a(page(CONTRACT, tpl("card", "x", "<svg aria-labelledby=\"none\"></svg><canvas aria-labelledby=\"e\"></canvas><i id=\"e\"></i>"))).hasTextAlternatives());
		assertEquals(2, m.split("\n").length, m);
		a(page(CONTRACT, tpl("card", "x", "<svg aria-labelledby=\"e\"></svg><canvas aria-labelledby=\"e\"></canvas><i id=\"e\">Plot</i>"))).hasTextAlternatives();
	}

	@Test void g08_navigationNamesAreResolvedBeforeComparison() {
		var two = tpl("card", "x", "<nav aria-labelledby=\"h\"></nav><nav aria-label=\"local\"></nav><h3 id=\"h\">Local</h3>");
		var m = fail(() -> a(page(CONTRACT, two)).hasLandmarks());
		assertTrue(m.contains("navigation label 'local' is already used"), m);
		var empty = tpl("card", "x", "<nav aria-labelledby=\"h\"></nav><h3 id=\"h\"></h3>");
		var m2 = fail(() -> a(page(CONTRACT, empty)).hasLandmarks());
		assertTrue(m2.contains("navigation landmark has no label"), m2);
		a(page(CONTRACT, tpl("card", "x", "<nav aria-labelledby=\"h\"></nav><h3 id=\"h\">Local</h3>"))).hasLandmarks();
	}

	@Test void g09_replaceSlotIsResolvedByItsDeclaredId() {
		var c = contract("\"header\":{\"slots\":{\"replace\":\"brand-bar\"}},\"nav\":[],");
		var m = fail(() -> a(page(c, tpl("slot", "brand-bar", "<div>x</div>"))).hasLandmarks());
		assertTrue(m.contains("[LANDMARKS] slot:brand-bar "), m);
		a(page(c, tpl("slot", "brand-bar", "<header>x</header>"))).hasLandmarks();
		// A template named header.replace that no header slot points at is not the replacement.
		a(page(CONTRACT, tpl("slot", "header.replace", "<div>x</div>"))).hasLandmarks();
	}

	@Test void g10_replaceSlotBannerMustBeAVisibleLandmark() {
		var c = contract("\"header\":{\"slots\":{\"replace\":\"header.replace\"}},\"nav\":[],");
		for (var body : new String[]{"<header hidden>x</header>", "<div aria-hidden=\"true\"><header>x</header></div>", "<article><header>x</header></article>"}) {
			var m = fail(() -> a(page(c, tpl("slot", "header.replace", body))).hasLandmarks());
			assertTrue(m.contains("[LANDMARKS] slot:header.replace "), body + ": " + m);
		}
	}

	@Test void g11_predictionFollowsTheReplaceTemplate() {
		var c = contract("\"header\":{\"slots\":{\"replace\":\"brand-bar\"}},\"nav\":[],");
		assertEquals(List.of("banner", "main"), a(page(c, tpl("slot", "brand-bar", "<header>x</header>"))).predictedLandmarks());
		assertEquals(List.of("main"), a(page(c, tpl("slot", "brand-bar", "<div>x</div>"))).predictedLandmarks());
	}

	@Test void g12_hiddenCardsContributeNoHeadings() {
		var cards = "[{\"id\":\"a\",\"type\":\"html\",\"title\":\"A\",\"template\":\"a\",\"visibleWhen\":{\"field\":\"on\",\"op\":\"eq\",\"value\":true}},"
			+ "{\"id\":\"b\",\"type\":\"html\",\"title\":\"B\",\"template\":\"b\"}]";
		var tplA = tpl("card", "a", "<h1>One</h1><h5>Deep</h5>");
		var tplB = tpl("card", "b", "<h3>Sub</h3><h1>Two</h1>");
		String off = "{\"contractVersion\":\"1\",\"title\":\"T\",\"nav\":[],\"facts\":{\"on\":false},\"cards\":" + cards + "}";
		String on = off.replace("\"on\":false", "\"on\":true");
		a(page(off, tplA, tplB.replace("<h1>Two</h1>", ""))).hasHeadingOrder();
		var m = fail(() -> a(page(on, tplA, tplB.replace("<h1>Two</h1>", ""))).hasHeadingOrder());
		assertTrue(m.contains("jumps from h1 to h5") || m.contains("jumps from h2 to h5"), m);
		var m2 = fail(() -> a(page(off.replace("\"visibleWhen\"", "\"x\""), tplA, tplB)).hasHeadingOrder());
		assertTrue(m2.contains("second h1"), m2);
		a(page(off, tpl("card", "a", "<h1>One</h1>"), tplB)).hasHeadingOrder();
	}

	@Test void g13_visibleWhenOperators() {
		var facts = Map.<String,Object>of("n", 3, "tags", List.of("x", "y"), "name", "  ", "o", Map.of("k", "v"));
		assertTrue(A11yContext.cardVisible(Map.of(), facts));
		assertTrue(A11yContext.cardVisible(Map.of("visibleWhen", Map.of("field", "n", "op", "eq", "value", 3.0)), facts));
		assertTrue(A11yContext.cardVisible(Map.of("visibleWhen", Map.of("field", "n", "op", "ne", "value", 4)), facts));
		assertTrue(A11yContext.cardVisible(Map.of("visibleWhen", Map.of("field", "o.k", "op", "present")), facts));
		assertFalse(A11yContext.cardVisible(Map.of("visibleWhen", Map.of("field", "name", "op", "present")), facts));
		assertTrue(A11yContext.cardVisible(Map.of("visibleWhen", Map.of("field", "name", "op", "absent")), facts));
		assertTrue(A11yContext.cardVisible(Map.of("visibleWhen", Map.of("field", "missing", "op", "absent")), facts));
		assertFalse(A11yContext.cardVisible(Map.of("visibleWhen", Map.of("field", "missing", "op", "ne", "value", 1)), facts));
		assertTrue(A11yContext.cardVisible(Map.of("visibleWhen", Map.of("field", "n", "op", "in", "value", List.of(1, 3))), facts));
		assertTrue(A11yContext.cardVisible(Map.of("visibleWhen", Map.of("field", "tags", "op", "contains", "value", "y")), facts));
		assertFalse(A11yContext.cardVisible(Map.of("visibleWhen", Map.of("field", "n", "op", "unknown")), facts));
		assertFalse(A11yContext.cardVisible(Map.of("visibleWhen", List.of(Map.of("field", "n", "op", "eq", "value", 3), Map.of("field", "n", "op", "eq", "value", 4))), facts));
	}

	@Test void g14_bareMeansExactlyTrueAndWhitespaceTitlesAreEmptyHeadings() {
		var yes = fail(() -> a(cardsPage("[{\"id\":\"a\",\"type\":\"html\",\"title\":\"A\",\"bare\":\"yes\"}]", tpl("card", "a", "<h4>x</h4>"))).hasHeadingOrder());
		assertTrue(yes.contains("jumps from h2 to h4"), yes);
		var m = fail(() -> a(cardsPage("[{\"id\":\"a\",\"type\":\"html\",\"title\":\"  \"}]", tpl("card", "a", "<h3>x</h3>"))).hasHeadingOrder());
		assertTrue(m.contains("[HEADING_ORDER] card:a card title is blank"), m);
		a(cardsPage("[{\"id\":\"a\",\"type\":\"html\",\"title\":\"  \",\"bare\":true}]", tpl("card", "a", "<h3>x</h3>"))).hasHeadingOrder();
	}

	@Test void g15_headerSlotHeadingsPrecedeTheCards() {
		var c = "{\"contractVersion\":\"1\",\"title\":\"T\",\"header\":{\"slots\":{\"brand\":\"brand-slot\"}},\"nav\":[],"
			+ "\"cards\":[{\"id\":\"a\",\"type\":\"html\",\"bare\":true}]}";
		var m = fail(() -> a(page(c, tpl("slot", "brand-slot", "<h1>Brand</h1>"), tpl("card", "a", "<h4>x</h4>"))).hasHeadingOrder());
		assertTrue(m.contains("[HEADING_ORDER] card:a ") && m.contains("jumps from h1 to h4"), m);
		a(page(c, tpl("slot", "brand-slot", "<div>Brand</div>"), tpl("card", "a", "<h4>x</h4>"))).hasHeadingOrder();
	}

	@Test void g16_unsupportedForegroundIsAViolationNotAFailureOfTheRun() {
		var bad = Theme.create("acme").token("--jc-card-bg", "#ffffff").token("--jc-text", "red").token("--jc-text-soft", "hsl(0, 0%, 0%)")
			.token("--jc-text-muted", "#222222").build();
		var m = fail(() -> a(page(themed("acme"))).hasThemeContrast(bad));
		assertTrue(m.contains("[THEME_CONTRAST] path:theme/--jc-text/--jc-card-bg/light --jc-text (light) is 'red', which is not a supported color"), m);
		assertTrue(m.contains("--jc-text-soft (dark) is 'hsl(0, 0%, 0%)'") || m.contains("--jc-text-soft (light) is 'hsl(0, 0%, 0%)'"), m);
		assertFalse(m.contains("--jc-text-muted"), m);
	}

	@Test void g17_fourDigitHexForegroundIsSupported() {
		var ok = Theme.create("acme").token("--jc-card-bg", "#ffffff").token("--jc-text", "#000f").build();
		a(page(themed("acme"))).hasThemeContrast(ok);
	}
}
