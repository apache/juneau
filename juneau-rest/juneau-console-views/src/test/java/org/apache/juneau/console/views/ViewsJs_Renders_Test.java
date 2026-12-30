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

import static java.nio.charset.StandardCharsets.*;
import static org.apache.juneau.bct.BctAssertions.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.*;

import java.io.*;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;

import org.apache.juneau.*;
import org.apache.juneau.marshall.marshaller.*;
import org.junit.jupiter.api.*;

/**
 * Timestamp renderer coverage: source-shape always runs; Node behavioral harness (local + California
 * formatting for a fixed Instant) runs when {@code node} is on {@code PATH}.
 */
class ViewsJs_Renders_Test extends TestBase {

	/** Fixed Instant matching a reference screenshot: cell {@code 08/20/2026 20:11Z}. */
	static final Instant INSTANT = Instant.parse("2026-08-20T20:11:00Z");

	/** Zone used for California popup lines. */
	static final ZoneId CALIFORNIA = ZoneId.of("America/Los_Angeles");

	/** Zone the Node harness is launched under so local-time assertions are deterministic. */
	static final String LOCAL_TZ = "America/New_York";

	private static String rendersJs() throws IOException {
		try (var in = ViewsMixin.class.getResourceAsStream(ViewsMixin.RENDERS_JS_RESOURCE)) {
			assertNotNull(in, () -> "missing classpath resource: " + ViewsMixin.RENDERS_JS_RESOURCE);
			return new String(in.readAllBytes(), UTF_8);
		}
	}

	@Test void a01_formattersExportedOnNs() throws Exception {
		var body = rendersJs();
		for (var name : new String[]{
			"formatUtcZulu", "formatLocalTime", "formatCalifornia", "popupLines", "data-juneau-ts"
		})
			assertTrue(body.contains(name), () -> "missing '" + name + "'");
		assertTrue(body.contains("America/Los_Angeles"), body);
		assertTrue(body.contains("local.textContent"), body);
		assertTrue(body.contains("california.textContent"), body);
	}

	@Test void a02_javaZoneContract_californiaIsLosAngeles() {
		var zdt = INSTANT.atZone(CALIFORNIA);
		assertEquals("America/Los_Angeles", CALIFORNIA.getId());
		assertEquals(13, zdt.getHour());  // 20:11Z in August PDT (UTC-7) is 13:11
		assertEquals(11, zdt.getMinute());
		assertTrue(zdt.getZone().getRules().isDaylightSavings(INSTANT));
		assertFalse(Instant.parse("2026-01-15T20:11:00Z").atZone(CALIFORNIA).getZone().getRules()
			.isDaylightSavings(Instant.parse("2026-01-15T20:11:00Z")));
	}

	private static Map<?,?> report;

	@BeforeAll
	static void probeIfNodeAvailable() throws Exception {
		if (!nodeAvailable())
			return;
		var harness = locateHarness();
		if (harness == null)
			return;
		var rendersFile = Files.createTempFile("juneau-renders-", ".js");
		try {
			Files.writeString(rendersFile, rendersJs(), UTF_8);
			report = Json.to(runNode(harness, rendersFile), Map.class);
		} finally {
			Files.deleteIfExists(rendersFile);
		}
	}

	private static boolean nodeAvailable() {
		try {
			var p = new ProcessBuilder("node", "--version").redirectErrorStream(true).start();
			if (!p.waitFor(5, TimeUnit.SECONDS)) {
				p.destroyForcibly();
				return false;
			}
			return p.exitValue() == 0;
		} catch (Exception e) {
			return false;
		}
	}

	private static Path locateHarness() {
		var basedir = System.getProperty("basedir");
		if (basedir != null) {
			var p = Path.of(basedir, "src/test/js/renders.cjs");
			if (Files.isRegularFile(p)) return p.toAbsolutePath().normalize();
		}
		for (var rel : List.of(
			"src/test/js/renders.cjs",
			"juneau-rest/juneau-console-views/src/test/js/renders.cjs"
		)) {
			var p = Path.of(rel);
			if (Files.isRegularFile(p)) return p.toAbsolutePath().normalize();
		}
		return null;
	}

	private static String runNode(Path harness, Path rendersJs) throws Exception {
		var stdout = Files.createTempFile("renders-stdout-", ".json");
		var stderr = Files.createTempFile("renders-stderr-", ".txt");
		try {
			var pb = new ProcessBuilder(List.of("node", harness.toString(), rendersJs.toString()))
				.redirectOutput(stdout.toFile())
				.redirectError(stderr.toFile());
			pb.environment().put("TZ", LOCAL_TZ);
			var p = pb.start();
			if (!p.waitFor(30, TimeUnit.SECONDS)) {
				p.destroyForcibly();
				fail("renders.cjs did not finish within 30s; stderr:\n" + quietRead(stderr));
			}
			if (p.exitValue() != 0)
				fail("renders.cjs exited " + p.exitValue() + "; stderr:\n" + quietRead(stderr)
					+ "\nstdout:\n" + quietRead(stdout));
			return Files.readString(stdout, UTF_8);
		} finally {
			Files.deleteIfExists(stdout);
			Files.deleteIfExists(stderr);
		}
	}

	private static String quietRead(Path p) {
		try { return Files.readString(p, UTF_8); }
		catch (IOException e) { return "(unreadable: " + e.getMessage() + ")"; }
	}

	private static Map<?,?> report() {
		assumeTrue(report != null, "node not available or renders.cjs not found — behavioral layer skipped");
		return report;
	}

	@Test void b01_utcCell_matchesZuluFormat() {
		assertEquals("08/20/2026\u00a020:11Z", report().get("utc"));
	}

	@Test void b02_localTime_sameDayIsBareTime() {
		assertEquals("4:11 pm", report().get("local"));
		assertEquals("Local time: 4:11 pm", report().get("popupLocal"));
	}

	@Test void b03_california_pdtForAugustInstant() {
		assertEquals("08/20/2026\u00a001:11 pm\u00a0PDT", report().get("california"));
		assertEquals("California: 08/20/2026\u00a001:11 pm\u00a0PDT", report().get("popupCalifornia"));
	}

	@Test void b04_california_pstInJanuary() {
		assertEquals("01/15/2026\u00a012:11 pm\u00a0PST", report().get("janCalifornia"));
	}

	@Test void b05_localTime_prefixesDateOnDayRollover() {
		assertEquals("08/19/2026 11:11 pm", report().get("rolloverLocal"));
	}

	@Test void b06_tsZuluDisplay_wrapsIsoForPopup_unlessMetaOff() {
		var r = report();
		assertEquals(true, r.get("displayHasSpan"));
		assertEquals(true, r.get("displayIsoAttr"));
		assertEquals(true, r.get("displayOffIsPlain"));
		assertEquals("08/20/2026\u00a020:11Z", r.get("displayOffUtc"));
	}

	@Test void b07_datetime_popupIsOptIn() {
		var r = report();
		assertEquals(false, r.get("datetimeDefaultHasSpan"));
		assertEquals(true, r.get("datetimePopupHasSpan"));
	}

	@Test void b08_unparseableValue_isHtmlEscaped() {
		assertEquals("&lt;img src=x onerror=alert(1)&gt;", report().get("script"));
		assertEquals("", report().get("blank"));
	}

	private static Map<?,?> dateReport(String tz) {
		var r = NodeHarness.report(Map.of("TZ", tz, "LC_ALL", "en_US.UTF-8"), "renders-date.cjs", ViewsMixin.RENDERS_JS_RESOURCE);
		assumeTrue(r != null, "node not available or renders-date.cjs not found — behavioral layer skipped");
		return r;
	}

	@Test void d01_dateOnly_rendersNamedCalendarDay_inEveryZone() {
		for (var tz : new String[]{"America/Los_Angeles", "Pacific/Auckland", "UTC"}) {
			var r = dateReport(tz);
			assertEquals(tz, r.get("tz"), "TZ must take effect in the node process");
			assertEquals("Mar 14, 2031", r.get("dateOnly"), tz);
			assertEquals("Mar 14, 2031", r.get("dateOnlyPadded"), tz);
		}
	}

	@Test void d02_dateTime_stillRendersAsInstantInLocalTime() {
		// 2031-03-14T03:00:00Z is Mar 13 in Los Angeles and Mar 14 in Auckland and UTC; proves TZ is honored.
		var expected = Map.of("America/Los_Angeles", "Mar 13, 2031", "Pacific/Auckland", "Mar 14, 2031", "UTC", "Mar 14, 2031");
		expected.forEach((tz, day) -> {
			var r = dateReport(tz);
			assertEquals(day, r.get("dateTime"), tz);
			assertEquals(day, r.get("dateObject"), tz);
			assertEquals(day, r.get("epoch"), tz);
		});
	}

	@Test void c01_progress_unknownIsEmptyTrack_notZero() {
		var r = report();
		assertEquals(true, r.get("progress_null"));
		assertEquals(true, r.get("progress_empty"));
		assertEquals(true, r.get("progress_ws"));
		assertEquals(true, r.get("progress_arr"));
		assertEquals(true, r.get("progress_obj"));
		assertEquals(true, r.get("progress_true"));
		assertEquals(true, r.get("progress_false"));
		assertEquals(true, r.get("progress_inf"));
		assertEquals(true, r.get("progress_ninf"));
		assertEquals(true, r.get("progress_foo"));
		assertEquals(true, r.get("progress_badMax"));
		assertEquals(true, r.get("progress_emptyMax"));
	}

	@Test void c02_progress_zeroAndRatioAndClamp() {
		var r = report();
		assertEquals("0", r.get("progress_zeroWidth"));
		assertEquals(true, r.get("progress_zeroLabel"));
		assertEquals("0", r.get("progress_strZeroWidth"));
		assertEquals("50", r.get("progress_mid"));
		assertEquals("100", r.get("progress_eqMax"));
		assertEquals(true, r.get("progress_eqMaxOk"));
		assertEquals("100", r.get("progress_overWidth"));
		assertEquals(true, r.get("progress_overLabel"));
		assertEquals(true, r.get("progress_overExceeds"));
		assertEquals("0", r.get("progress_negWidth"));
		assertEquals(true, r.get("progress_negLabel"));
		assertEquals("67", r.get("progress_round"));
		assertEquals(true, r.get("progress_roundLabel"));
	}

	@Test void c03_progress_stateClassBoundaries() {
		var r = report();
		assertEquals(true, r.get("progress_warnEq"));
		assertEquals(true, r.get("progress_exceedsEq"));
		assertEquals(true, r.get("progress_warnEqExceeds"));
		assertEquals(true, r.get("progress_exceedsBelowWarn"));
		assertEquals(true, r.get("progress_units"));
	}

	@Test void c04_progress_labelAndField() {
		var r = report();
		assertEquals(true, r.get("progress_labelNone"));
		assertEquals(true, r.get("progress_labelValue"));
		assertEquals(true, r.get("progress_labelBogus"));
		assertEquals(true, r.get("progress_fieldHasProgress"));
		assertEquals(true, r.get("progress_fieldHasCpu"));
		assertEquals(true, r.get("progress_noField"));
		assertEquals(true, r.get("progress_columnIgnored"));
		assertEquals(42, ((Number) r.get("progress_sort")).intValue());
	}

	@Test void c05_progress_specialInputCanary() {
		var r = report();
		assertEquals(false, r.get("progress_script"));
		assertEquals(false, r.get("progress_onerror"));
		assertEquals(false, r.get("progress_onmouse"));
		assertEquals(true, r.get("progress_specialEmpty"));
		assertEquals(true, r.get("progress_widthCanary"));
	}

	@Test void c06_sinkFreeze_ignoresRegisterRendererOverride() {
		var r = report();
		assertEquals(true, r.get("freeze_cellHonorsOverride"));
		assertEquals(true, r.get("freeze_sinkStillBuiltin"));
		assertEquals(true, r.get("freeze_sinkDisplaySafe"));
		// 13 ids, lockstep with SinkRenderAllowlist.BUILTIN_IDS.  `pill` is the hand-registered display-only
		// variant; `code` and `spark` are snapshot-pass ids.
		assertEquals(
			"bool,code,date,datetime,decimal,json,linked,pill,progress,spark,tag,truncate,ts-zulu", r.get("freeze_ids"));
	}

	// -----------------------------------------------------------------------------------------------------------
	// `code` renderer - minimal monospace,
	// whitespace-preserving, HTML-escaped source-text fill-sink built-in.
	// -----------------------------------------------------------------------------------------------------------

	@Test void c07_code_escapesHtml() {
		var r = report();
		assertEquals("<pre class=\"juneau-code\"><code>&lt;script&gt;alert(1)&lt;/script&gt;</code></pre>",
			r.get("code_escapesHtml"));
	}

	@Test void c08_code_preservesWhitespaceAndNewlines() {
		var r = report();
		// The renderer does not collapse/escape whitespace itself - preservation is delegated to the `.juneau-code`
		// CSS class's `white-space: pre` (juneau-views.css), so the raw text (tab, newline, spaces) passes through
		// verbatim into the escaped <code> body.
		assertEquals("<pre class=\"juneau-code\"><code>line1\n  line2\tindented</code></pre>",
			r.get("code_preservesWhitespaceAndNewlines"));
	}

	@Test void c09_code_nullIsEmpty() {
		var r = report();
		assertEquals("", r.get("code_nullIsEmpty"));
	}

	@Test void c10_code_sinkRendererMatchesCellOutput() {
		var r = report();
		assertEquals(true, r.get("code_sinkRendererExists"));
		assertEquals(true, r.get("code_sinkMatchesCellOutput"),
			() -> "code has no distinct sink variant (unlike pill) - the frozen snapshot must render identically "
				+ "to the live cell renderer: " + r);
	}

	// -----------------------------------------------------------------------------------------------------------
	// Pill cell renderer (display-only by default; opt-in action-binding on the cell host only)
	// -----------------------------------------------------------------------------------------------------------

	@Test void d01_pill_displayOnlyChip_dotAndRawValue() {
		var r = report();
		// Raw textContent "ok" (NOT uppercased), themed via .tag.state.ok, dot has no tone class, data-juneau-pill.
		assertEquals(
			"<span class=\"jc-pill tag state ok\" data-juneau-pill>"
				+ "<span class=\"jc-pill-dot\" aria-hidden=\"true\"></span>ok</span>",
			r.get("pill_display"));
		// `juneau-cell-wrap` is the table's clip/ellipsis opt-out: a pill is a chip affordance, never ellipsised text.
		assertEquals("pill-cell juneau-cell-wrap", r.get("pill_class"));
	}

	@Test void d02_pill_dotOffDropsTheDot() {
		var r = report();
		assertEquals(
			"<span class=\"jc-pill tag state ok\" data-juneau-pill>ok</span>",
			r.get("pill_dotOff"));
	}

	/**
	 * The client half of the closed five-value status palette: the map holds exactly
	 * {@code info|success|warning|error|neutral} and the retired v1 names emit nothing.
	 */
	@Test void d03_pill_toneClassIsTheFiveValuePalette() {
		var r = report();
		assertEquals("error,info,neutral,success,warning", r.get("pill_tones"));
		assertBean(r, "pill_toneInfo,pill_toneSuccess,pill_toneWarning,pill_toneError", "true,true,true,true");
		// `neutral` is in-palette but deliberately classless: no semantic colour is the absence of a modifier.
		assertBean(r, "pill_toneNeutralNoClass,pill_toneAbsentNoClass", "true,true");
		// ok/warn/exceeds/accent were the v1 palette; they are off-palette now and must not paint anything.
		assertBean(r, "pill_toneV1NoClass", "true");
	}

	@Test void d03b_pill_perValueTones() {
		var r = report();
		assertEquals("jc-pill tag status available is-success", r.get("pill_t_success"));
		assertEquals("jc-pill tag status sold is-neutral", r.get("pill_t_neutralExplicit"));
		assertEquals("jc-pill tag status other is-neutral", r.get("pill_t_unmappedNeutral"));
		// An off-palette tone name is ignored; the column uses tones, so the value is the neutral chip.
		assertEquals("jc-pill tag status bad is-neutral", r.get("pill_t_offPaletteToneIsNeutral"));
		// Pure legacy pills paint nothing; the column-wide tone now paints the pill; the dot keeps its class.
		assertEquals("jc-pill tag status whatever", r.get("pill_legacyNoNewKeys"));
		assertEquals("jc-pill tag status whatever is-warning", r.get("pill_legacyColumnTone"));
		assertEquals(true, r.get("pill_dotKeepsColumnTone"));
	}

	@Test void d03c_pill_categoricalPrecedence() {
		var r = report();
		assertEquals("jc-pill tag status dog is-cat-1", r.get("pill_c_pin"));
		assertEquals("jc-pill tag status dog is-cat-10", r.get("pill_c_pinBadSlotFallsToHash"));
		assertEquals("jc-pill tag status dog is-cat-10", r.get("pill_c_pinNonIntFallsToHash"));
		assertEquals("jc-pill tag status bird is-cat-3", r.get("pill_c_hash"));
		assertEquals("jc-pill tag status dog is-error", r.get("pill_c_tonesBeatCategorical"));
		assertEquals("jc-pill tag status bird is-cat-4", r.get("pill_c_categoriesBeatHash"));
		assertEquals("jc-pill tag status bird is-cat-3", r.get("pill_c_categoricalBeatsColumnTone"));
		assertEquals("jc-pill tag status zzz is-neutral", r.get("pill_c_pinOnlyNoCategoricalUnmapped"));
	}

	@Test void d03f_pill_labelsReplaceTheVisibleTextOnly() {
		var r = report();
		assertEquals(
			"<span class=\"jc-pill tag stage won is-success\" data-juneau-pill>"
				+ "<span class=\"jc-pill-dot\" aria-hidden=\"true\"></span>Gagn\u00e9e</span>",
			r.get("pill_lbl"));
		assertTrue(String.valueOf(r.get("pill_lblEscaped")).endsWith("&lt;b&gt;x&lt;/b&gt;</span>"), () -> String.valueOf(r.get("pill_lblEscaped")));
		assertTrue(String.valueOf(r.get("pill_lblUnlabelled")).endsWith("LOST</span>"));
		assertTrue(String.valueOf(r.get("pill_lblProto")).endsWith("constructor</span>"));
		var bad = String.valueOf(r.get("pill_lblBadEntries")).split("\\|");
		assertTrue(bad[0].endsWith("A</span>") && bad[1].endsWith("B</span>"), () -> String.valueOf(r.get("pill_lblBadEntries")));
		assertTrue(String.valueOf(r.get("sinkPill_lbl")).endsWith("Gagn\u00e9e</span>"));
	}

	@Test void d03g_pill_filterFacetCarriesRawAndLabel() {
		var r = report();
		assertEquals("WON Gagn\u00e9e", r.get("pill_lblFilter"));
		assertEquals("WON", r.get("pill_lblFilterPlain"));
	}

	@Test void d03d_pill_prototypeKeysAreInert() {
		var r = report();
		// Each key is a plain value (neutral chip, because the column declares tones/categories), never a lookup hit.
		assertEquals(
			"jc-pill tag status __proto__ is-neutral|jc-pill tag status constructor is-neutral|jc-pill tag status tostring is-neutral|jc-pill tag status hasownproperty is-neutral",
			r.get("pill_proto"));
	}

	@Test void d03e_pill_hashVectorsAndPalette() {
		var r = report();
		assertEquals("2,10,6,3,6,3,10,4,1,6,1", r.get("pill_slotVectors"));
		assertEquals(10, ((Number)r.get("pill_slotCount")).intValue());
		assertEquals("error,info,neutral,success,warning", r.get("pill_tones"));
	}

	@Test void d03f_pill_hashParityWithJava() {
		var r = report();
		var values = new String[] {"BIRD", "Pet", "caf\u00e9", "\ud83d\udc36", "DOG"};
		var java = new StringJoiner(",");
		for (var v : values)
			java.add(String.valueOf(PillPalette.slot(v)));
		assertEquals(java.toString(), r.get("pill_slotParity"));
	}

	/**
	 * The {@code progress} renderer's {@code warn}/{@code exceeds} meta are numeric THRESHOLDS that happen to share two
	 * spellings with the retired tone names; they stay thresholds.  The bar STATE they drive is painted with the
	 * status-tone names: {@code is-success} (below warn), {@code is-warning} (at/above warn) and {@code is-error}
	 * (at/above exceeds, or over max).
	 */
	@Test void d03b_progressThresholdsDriveStatusToneStates() {
		var r = report();
		// The warn meta value drives the is-warning class and the exceeds meta value drives is-error; when both are equal, exceeds wins the tie.
		// The in-range progress state class is `is-success`.
		assertBean(r, "progress_warnEq,progress_exceedsEq,progress_warnEqExceeds,progress_exceedsBelowWarn,progress_units,progress_eqMaxOk,progress_overExceeds",
			"true,true,true,true,true,true,true");
	}

	@Test void d04_pill_actionAddsRoleTabindexAndId_onlyWhenSet() {
		var r = report();
		assertEquals(true, r.get("pill_actionHasRole"));
		assertEquals(true, r.get("pill_actionHasTabindex"));
		assertEquals(true, r.get("pill_actionHasId"));
		assertEquals(true, r.get("pill_noActionNoRole"));
		assertEquals(true, r.get("pill_noSelect"));   // no aria-pressed / select toggle ever
	}

	@Test void d05_pill_blankValueIsEmpty() {
		var r = report();
		assertEquals("", r.get("pill_blank"));
		assertEquals("", r.get("pill_empty"));
	}

	@Test void d06_pill_specialInputEscaped() {
		var r = report();
		assertEquals(false, r.get("pill_specialScript"));
		assertEquals(true, r.get("pill_specialEscaped"));
	}

	// -----------------------------------------------------------------------------------------------------------
	// Fill-sink pill: `pill` resolves on the sink path as a distinct, display-only variant of the cell renderer.
	// -----------------------------------------------------------------------------------------------------------

	@Test void d07_sinkPill_resolvesAndIsPartOfTheFrozenIdSet() {
		var r = report();
		assertEquals(true, r.get("sinkPill_resolves"));       // resolveSinkRenderer("pill") != null
		assertEquals(true, r.get("sinkPill_inFrozenIds"));    // "pill" is the 11th frozen id
		// The sink variant carries the same clip/ellipsis opt-out as the cell variant.
		assertEquals("pill-cell juneau-cell-wrap", r.get("sinkPill_class"));
	}

	@Test void d08_sinkPill_rendersTheSameChipAsADisplayOnlyCellPill() {
		var r = report();
		assertEquals(
			"<span class=\"jc-pill tag state ok\" data-juneau-pill>"
				+ "<span class=\"jc-pill-dot\" aria-hidden=\"true\"></span>ok</span>",
			r.get("sinkPill_display"));
		assertEquals(true, r.get("sinkPill_sameAsCellWhenDisplayOnly"));
		assertEquals(true, r.get("sinkPill_keepsTone"));
	}

	/**
	 * A fill sink has no {@code rowActions} in scope, so a sink pill can never be action-bound.  The server rejects
	 * {@code meta["action"]} on the sink host outright; this pins the client's independent half - even a smuggled
	 * action yields no {@code role}, no {@code tabindex} and no {@code data-juneau-action}, so the chip is not
	 * keyboard-actionable and the table-level row-action handler has nothing to dispatch on.
	 */
	@Test void d09_sinkPill_hasNoActionAffordanceEvenWithASmuggledAction() {
		var r = report();
		assertEquals(true, r.get("sinkPill_noRole"));
		assertEquals(true, r.get("sinkPill_noTabindex"));
		assertEquals(true, r.get("sinkPill_noActionAttr"));
		assertEquals(true, r.get("sinkPill_noHandlerAttrs"));
	}

	@Test void d10_sinkPill_isFrozenAgainstRegisterRendererOverride() {
		var r = report();
		assertEquals(true, r.get("sinkPill_frozenAgainstOverride"));
	}

	// -----------------------------------------------------------------------------------------------------------
	// normalizeTagToken: the `.tag.<domain>.<value>` token algorithm mirrored from Tag#normalize.
	// -----------------------------------------------------------------------------------------------------------

	@Test void e01_normalizeTagToken_lowercasesAndCollapsesDisallowedRuns() {
		var r = report();
		assertEquals("released", r.get("tagToken_plain"));
		assertEquals("in-progress", r.get("tagToken_spaceRun"));
		assertEquals("ready", r.get("tagToken_punctCollapses"));   // leading/trailing runs collapse then trim away
		assertEquals("a-b_c9", r.get("tagToken_keepsInnerSeparators"));
	}

	@Test void e02_normalizeTagToken_trimsOnlyTheOuterDashes() {
		var r = report();
		assertEquals("in---progress", r.get("tagToken_edgeDashesTrimmed"));   // inner dash run is preserved verbatim
		assertEquals("", r.get("tagToken_allDashes"));
		assertEquals("", r.get("tagToken_empty"));
	}

	/**
	 * Pins the fix for {@code javascript:S5852} in {@code normalizeTagToken}.  The original trim,
	 * {@code .replace(/^-+|-+$/g, "")}, retried its {@code -+$} alternative at every offset inside a dash run,
	 * which is quadratic as soon as the run is bracketed by non-dashes - a shape an all-dash probe cannot expose,
	 * because {@code ^-+} swallows an all-dash string in one bite.  A 160,000-dash cell value took ~8.8s before
	 * the fix and ~0.1ms after, so the threshold here is three orders of magnitude clear of both.
	 */
	@Test void e03_normalizeTagToken_isLinearAgainstABracketedDashRun() {
		var r = report();
		assertEquals(true, r.get("tagToken_adversarialUnchanged"));   // nothing to trim: both ends are non-dashes
		var ms = ((Number) r.get("tagToken_adversarialMs")).longValue();
		assertTrue(ms < 2000, () -> "normalizeTagToken took " + ms + "ms on a 160,000-dash value; expected linear");
	}
}
