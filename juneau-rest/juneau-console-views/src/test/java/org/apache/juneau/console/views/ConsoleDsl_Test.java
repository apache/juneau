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

import java.lang.reflect.*;
import java.util.*;
import java.util.stream.*;

import org.apache.juneau.*;
import org.apache.juneau.bean.html5.*;
import org.apache.juneau.commons.utils.*;
import org.apache.juneau.console.*;
import org.apache.juneau.console.bus.*;
import org.apache.juneau.console.widgets.*;
import org.junit.jupiter.api.*;

/** The {@link ConsoleDsl} facade: delegation, naming and collisions. */
class ConsoleDsl_Test extends TestBase {

	/** Facade classes whose public static names no console alias may reuse. */
	private static final List<Class<?>> FACADES = List.of(Shorts.class, HtmlDsl.class);

	/** Aliases whose name is not the lower-camel form of their return type, with the reason. */
	private static final Set<String> NAME_EXCEPTIONS = Set.of(
		"monthLayout",                 // Returns the nested CalendarLayout.MonthLayout.
		"regionTable",                 // Returns an html5 Div.
		"calendarEmitter",             // Returns an html5 Div.
		"fileLineIndexBuilder",        // Builder form of FileLineIndex.create.
		"changeLog",                   // Returns ChangeLog.Builder.
		"bulkResult",                  // Returns BulkResult.Builder.
		"tempFileExportArtifactStore", // Returns TempFileExportArtifactStore.Builder.
		"fileTerminalViewSource",      // Returns FileTerminalViewSource.Builder.
		"regionField",                 // Returns RegionDef.Field.
		"jobLogSubmit",                // Returns JobLogRegion.Submit.
		"jobLogField",                 // Returns JobLogRegion.Field.
		"jobLogDetail",                // Returns JobLogRegion.Detail.
		"formInput",                   // Returns FormDef.Input.
		"formSection",                 // Returns FormDef.Section.
		"formOption",                  // Returns FormDef.Input.Option.
		"formDefTemplate",             // Template form of FormDef.
		"modalStep",                   // Returns ModalDef.Step.
		"modalField",                  // Returns ModalDef.Field.
		"modalChildAction",            // Returns ModalDef.ChildAction.
		"timelineEntryAction",         // Returns TimelineEntry.EntryAction.
		"timelineSource",              // Returns TimelineEntry.Source.
		"busPolicy");                  // Returns BusPolicy.Builder.

	private static List<Method> aliases() {
		return Arrays.stream(ConsoleDsl.class.getDeclaredMethods())
			.filter(m -> Modifier.isPublic(m.getModifiers()) && Modifier.isStatic(m.getModifiers()))
			.toList();
	}

	private static String lowerCamel(Class<?> type) {
		var chain = new ArrayList<String>();
		for (var c = type; c != null; c = c.getEnclosingClass())
			chain.add(0, c.getSimpleName());
		var s = String.join("", chain);
		return Character.toLowerCase(s.charAt(0)) + s.substring(1);
	}

	@Test void a01_smoke() {
		assertInstanceOf(Column.class, ConsoleDsl.column("a"));
		assertEquals(Column.create("a").toCatalogMap(), ConsoleDsl.column("a").toCatalogMap());
		assertEquals("x", ConsoleDsl.filterPreset("x").id());
		assertEquals("e", ConsoleDsl.rowAction("e").id);
		assertInstanceOf(TableSpec.class, ConsoleDsl.tableSpec("t"));
		assertInstanceOf(Render.class, ConsoleDsl.render("timestamp"));
		assertEquals("id", ConsoleDsl.selectionDef("id").rowIdField());
		assertInstanceOf(TopicDecl.class, ConsoleDsl.topicDecl("app.topic"));
		assertInstanceOf(QuickStat.class, ConsoleDsl.quickStat("q", "Q", 1));
		assertInstanceOf(CacheDef.class, ConsoleDsl.cacheDef());
		assertInstanceOf(BadgeDef.class, ConsoleDsl.badgeDef("b"));
		assertInstanceOf(RegionDef.class, ConsoleDsl.regionDef("r"));
		assertInstanceOf(RegionDef.Field.class, ConsoleDsl.regionField("f"));
		assertInstanceOf(JobKeyLedger.class, ConsoleDsl.jobKeyLedger());
		assertInstanceOf(TerminalViewLog.class, ConsoleDsl.terminalViewLog());
		assertInstanceOf(ChangeLog.Builder.class, ConsoleDsl.changeLog());
	}

	@Test void a01b_widgetFactories() {
		assertEquals("n", ConsoleDsl.formInput("n", "N", "text").name);
		assertInstanceOf(FormDef.class, ConsoleDsl.formDef());
		assertEquals("s", ConsoleDsl.formSection("s", "S").id);
		assertEquals("v", ConsoleDsl.formOption("v", "V").value);
		assertEquals("t", ConsoleDsl.formDefTemplate("t").template);
		assertEquals("T", ConsoleDsl.modalDef("T").title);
		assertEquals("st", ConsoleDsl.modalStep("st").id);
		assertEquals("l", ConsoleDsl.modalField("l", "v").label);
		assertEquals("c", ConsoleDsl.modalChildAction("c", "C").id);
		assertInstanceOf(CalendarDef.class, ConsoleDsl.calendarDef());
		assertInstanceOf(CalendarEvent.class, ConsoleDsl.calendarEvent());
	}

	@Test void a01c_timelineFactories() {
		assertInstanceOf(TimelineDef.class, ConsoleDsl.timelineDef("/e"));
		var entry = ConsoleDsl.timelineEntry("i", "2026-01-01", "k", "t");
		assertEquals("i", entry.id);
		assertInstanceOf(TimelineEntries.class, ConsoleDsl.timelineEntries(List.of("a")));
		assertEquals(1, ConsoleDsl.timelinePage(List.of(entry), false, 1).total);
		assertEquals("a", ConsoleDsl.timelineEntryAction("a", "A", "/x", "POST").id);
		assertEquals("L", ConsoleDsl.timelineSource("L", "/h").label);
	}

	@Test void a01d_busFactories() throws Exception {
		var policy = ConsoleDsl.busPolicy().downstream("app.rows", false).build();
		try (var bus = ConsoleDsl.serverBus(policy)) {
			assertInstanceOf(RowFrames.class, ConsoleDsl.rowFrames(bus, "app.rows"));
		}
	}

	@Test void a02_aliasNamesMatchReturnTypes() {
		for (var m : aliases()) {
			var name = m.getName();
			if (NAME_EXCEPTIONS.contains(name))
				continue;
			assertEquals(lowerCamel(m.getReturnType()), name, "alias " + name);
		}
	}

	@Test void a03_noCollisions() {
		var taken = new HashSet<String>();
		for (var f : FACADES)
			for (var m : f.getDeclaredMethods())
				if (Modifier.isPublic(m.getModifiers()) && Modifier.isStatic(m.getModifiers()))
					taken.add(m.getName());
		var clashes = aliases().stream().map(Method::getName).filter(taken::contains).collect(Collectors.toSet());
		assertTrue(clashes.isEmpty(), "aliases that collide with a facade: " + clashes);
	}

	@Test void a04_noDuplicateSignatures() {
		var seen = new HashSet<String>();
		for (var m : aliases()) {
			var sig = m.getName() + Arrays.toString(m.getParameterTypes());
			assertTrue(seen.add(sig), "duplicate alias " + sig);
		}
		assertFalse(seen.isEmpty());
	}
}
