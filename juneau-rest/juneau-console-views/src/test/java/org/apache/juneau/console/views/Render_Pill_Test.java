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
import static org.junit.jupiter.api.Assertions.*;

import java.io.*;
import java.nio.charset.*;
import java.nio.file.*;
import java.util.*;
import java.util.regex.*;

import org.apache.juneau.*;
import org.apache.juneau.marshall.marshaller.*;
import org.apache.juneau.console.widgets.*;
import org.junit.jupiter.api.*;

/**
 * {@link Render#pill()} / {@link Render#pill(String)} factory sugar: canonical {@code {id:"pill",meta:…}} wire form
 * and boxed-omission rules (dot default on, absent/blank tone omitted).  These factories are pure sugar over
 * {@link Render#of(String)} &mdash; they carry no host-specific behavior of their own; they are not tied to any host or sink.
 */
class Render_Pill_Test extends TestBase {

	private static Map<?,?> wire(Render r) {
		return Json.to(Json.of(r), Map.class);
	}

	@Test void a01_pill_noArgs_isBareIdWithNoMeta() {
		var r = Render.pill();
		assertEquals("pill", r.id);
		assertNull(r.meta, "dot default is on in JS; the factory must not emit a dot key");
		assertEquals(Map.of("id", "pill"), wire(r));
	}

	@Test void a02_pill_withTone_emitsToneMetaOnly() {
		for (var tone : new String[]{"info", "success", "warning", "error", "neutral"}) {
			var r = Render.pill(tone);
			assertEquals("pill", r.id);
			assertEquals(Map.of("tone", tone), r.meta, tone);
			assertEquals(Map.of("id", "pill", "meta", Map.of("tone", tone)), wire(r), tone);
		}
	}

	@Test void a03_pill_nullOrBlankTone_omitsToneMeta() {
		for (var tone : new String[]{null, "", "   "}) {
			var r = Render.pill(tone);
			assertEquals("pill", r.id);
			assertNull(r.meta, () -> "blank tone must be omitted, identical to pill(): " + Json.of(r));
			assertEquals(Map.of("id", "pill"), wire(r));
		}
	}

	@Test void a03b_pill_typedTone_matchesWireToken() {
		for (var tone : StatusTone.values()) {
			var r = Render.pill(tone);
			assertBean(r, "id,meta", "pill,{tone=" + tone.wire() + "}");
			assertBean(wire(r), "id,meta", "pill,{tone=" + tone.wire() + "}");
		}
		var n = Render.pill((StatusTone)null);
		assertNull(n.meta);
		assertEquals(Map.of("id", "pill"), wire(n));
	}

	@Test void a04_chainedMeta_carriesFieldDotAction() {
		var r = Render.pill("success").meta("field", "state").meta("dot", "off").meta("action", "ack");
		assertEquals(Map.of("tone", "success", "field", "state", "dot", "off", "action", "ack"), r.meta);
		assertEquals(
			Map.of("id", "pill", "meta", Map.of("tone", "success", "field", "state", "dot", "off", "action", "ack")),
			wire(r));
	}

	@Test void a05_stringSugarUnaffected_bareIdAndColonField() {
		// Render.parse still treats "id:field" the same; "pill" gains no special parsing.
		assertEquals("pill", Render.parse("pill").id);
		assertNull(Render.parse("pill").meta);
		var withField = Render.parse("pill:state");
		assertEquals("pill", withField.id);
		assertEquals(Map.of("field", "state"), withField.meta);
	}

	/**
	 * Companion pin: the {@code pill} block of the shipped {@code juneau-renders.js} must carry NO hardcoded
	 * hex colour.  A pill chip's colour comes exclusively from the console-ui {@code --jc-pill-*} palette classes
	 * (via {@code chrome.css}); the renderer only stamps the palette classes, never a literal colour.  This is the
	 * source-scan pin; the shipped renderer must never stamp a literal colour.
	 */
	@Test void a06_pillBlockOfRendersJs_carriesNoHardcodedHex() throws IOException {
		// The test CWD is the module root; the shipped renderer lives under src/main/resources.
		var src = Paths.get("src/main/resources/org/apache/juneau/views/juneau-renders.js");
		assertTrue(Files.exists(src), () -> "shipped juneau-renders.js not found at " + src.toAbsolutePath());
		var js = Files.readString(src, StandardCharsets.UTF_8);

		// Isolate the pill renderer block: from its banner comment to the next renderer section (TIMESTAMP POPUP).
		var start = js.indexOf("--- pill renderer");
		assertTrue(start >= 0, "could not locate the pill renderer block banner in juneau-renders.js");
		var end = js.indexOf("TIMESTAMP POPUP", start);
		assertTrue(end > start, "could not locate the end of the pill renderer block in juneau-renders.js");
		var block = js.substring(start, end);

		var hex = Pattern.compile("#[0-9a-fA-F]{3,8}\\b").matcher(block);
		assertFalse(hex.find(),
			() -> "pill block of juneau-renders.js must contain no hardcoded hex colour; found '"
				+ hex.group() + "' - colour must come from the --jc-pill-* palette classes only.");
	}

	@Test void a20_meta_numericValue_serializesAsNumber() {
		var r = Render.of("decimal").meta("places", 2).meta("field", "price");
		assertEquals("{\"id\":\"decimal\",\"meta\":{\"places\":2,\"field\":\"price\"}}", Json.of(r));
		assertEquals(2, ((Map<?,?>)wire(r).get("meta")).get("places"));
	}

	@Test void b01_tone_wireShapeAndCallOrder() {
		var r = Render.pill().tone("AVAILABLE", StatusTone.SUCCESS).tone("PENDING", StatusTone.WARNING).tone("SOLD", StatusTone.NEUTRAL);
		assertEquals("{\"id\":\"pill\",\"meta\":{\"tones\":{\"AVAILABLE\":\"success\",\"PENDING\":\"warning\",\"SOLD\":\"neutral\"}}}", Json.of(r));
	}

	@Test void b02_tone_reAddReplacesInPlace() {
		var r = Render.pill().tone("A", StatusTone.INFO).tone("B", StatusTone.ERROR).tone("A", StatusTone.SUCCESS);
		assertEquals("{\"id\":\"pill\",\"meta\":{\"tones\":{\"A\":\"success\",\"B\":\"error\"}}}", Json.of(r));
	}

	@Test void b03_tone_rejectsNullAndBlank() {
		var sut1 = Render.pill();
		assertThrows(IllegalArgumentException.class, () -> sut1.tone(null, StatusTone.INFO));
		var sut2 = Render.pill();
		assertThrows(IllegalArgumentException.class, () -> sut2.tone("  ", StatusTone.INFO));
		var sut3 = Render.pill();
		assertThrows(IllegalArgumentException.class, () -> sut3.tone("A", null));
	}

	@Test void b04_categorical_wireShape() {
		assertEquals("{\"id\":\"pill\",\"meta\":{\"categorical\":true}}", Json.of(Render.pill().categorical()));
	}

	@Test void b05_category_wireShapeAndBounds() {
		var r = Render.pill().categorical().category("DOG", 1).category("CAT", 10);
		assertEquals("{\"id\":\"pill\",\"meta\":{\"categorical\":true,\"categories\":{\"DOG\":1,\"CAT\":10}}}", Json.of(r));
		var sut4 = Render.pill();
		assertThrows(IllegalArgumentException.class, () -> sut4.category("X", 0));
		var sut5 = Render.pill();
		assertThrows(IllegalArgumentException.class, () -> sut5.category("X", 11));
		var sut6 = Render.pill();
		assertThrows(IllegalArgumentException.class, () -> sut6.category(null, 1));
		var sut7 = Render.pill();
		assertThrows(IllegalArgumentException.class, () -> sut7.category(" ", 1));
	}

	@Test void b06_wrongRenderer_throwsIllegalState() {
		var sut8 = Render.of("tag");
		assertThrows(IllegalStateException.class, () -> sut8.tone("A", StatusTone.INFO));
		var sut9 = Render.of("tag");
		assertThrows(IllegalStateException.class, sut9::categorical);
		var sut10 = Render.of("tag");
		assertThrows(IllegalStateException.class, () -> sut10.category("A", 1));
	}

	@Test void b07_combinesWithColumnWideTone() {
		var r = Render.pill(StatusTone.INFO).tone("X", StatusTone.ERROR);
		assertEquals("{\"id\":\"pill\",\"meta\":{\"tone\":\"info\",\"tones\":{\"X\":\"error\"}}}", Json.of(r));
	}

	@Test void b08_label_wireShapeAndCallOrder() {
		var r = Render.pill().tone("WON", StatusTone.SUCCESS).label("WON", "Gagn\u00e9e").label("LOST", "Perdue");
		assertEquals("{\"id\":\"pill\",\"meta\":{\"tones\":{\"WON\":\"success\"},\"labels\":{\"WON\":\"Gagn\u00e9e\",\"LOST\":\"Perdue\"}}}", Json.of(r));
		var first = Render.pill().label("A", "a").tone("A", StatusTone.INFO);
		assertEquals("{\"id\":\"pill\",\"meta\":{\"labels\":{\"A\":\"a\"},\"tones\":{\"A\":\"info\"}}}", Json.of(first));
	}

	@Test void b09_label_reAddReplacesInPlace() {
		var r = Render.pill().label("A", "one").label("B", "two").label("A", "uno");
		assertEquals("{\"id\":\"pill\",\"meta\":{\"labels\":{\"A\":\"uno\",\"B\":\"two\"}}}", Json.of(r));
	}

	@Test void b10_label_rejectsNullAndBlankAndWrongRenderer() {
		var sut1 = Render.pill();
		assertThrows(IllegalArgumentException.class, () -> sut1.label(null, "x"));
		var sut2 = Render.pill();
		assertThrows(IllegalArgumentException.class, () -> sut2.label(" ", "x"));
		var sut3 = Render.pill();
		assertThrows(IllegalArgumentException.class, () -> sut3.label("A", null));
		var sut4 = Render.pill();
		assertThrows(IllegalArgumentException.class, () -> sut4.label("A", " "));
		var sut5 = Render.of("tag");
		assertThrows(IllegalStateException.class, () -> sut5.label("A", "a"));
		var sut6 = Render.of("tag");
		assertThrows(IllegalStateException.class, () -> sut6.labels(k -> "x", "p.", "A"));
	}

	@Test void b11_labels_fromSource_skipsMissingKeysAndLowercasesValue() {
		LabelSource src = k -> switch (k) {
			case "p.won" -> "Gagn\u00e9e";
			case "p.lost" -> "Perdue";
			default -> null;
		};
		var r = Render.pill().labels(src, "p.", "WON", "OPEN", "LOST");
		assertEquals("{\"id\":\"pill\",\"meta\":{\"labels\":{\"WON\":\"Gagn\u00e9e\",\"LOST\":\"Perdue\"}}}", Json.of(r));
		assertNull(Render.pill().labels(src, "p.", "OPEN").meta, "no key found, no meta emitted");
	}

	@Test void d03_labels_rejectsNullArguments() {
		var sut1 = Render.pill();
		assertThrows(IllegalArgumentException.class, () -> sut1.labels(null, "p.", "A"));
		var sut2 = Render.pill();
		assertThrows(IllegalArgumentException.class, () -> sut2.labels(k -> "x", null, "A"));
		var sut3 = Render.pill();
		assertThrows(IllegalArgumentException.class, () -> sut3.labels(k -> "x", "p.", (String[])null));
		var sut4 = Render.pill();
		assertThrows(IllegalArgumentException.class, () -> sut4.labels(k -> "x", "p.", "A", null));
	}
}
