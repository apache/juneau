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
package org.apache.juneau.console.freemarker;

import static org.junit.jupiter.api.Assertions.*;

import java.time.*;
import java.util.*;

import org.apache.juneau.*;
import org.apache.juneau.console.widgets.*;
import org.apache.juneau.console.widgets.EventCategory.*;
import org.junit.jupiter.api.*;

/** {@link PageSpec#calendar(CalendarDef)}: the calendar card, its toolkit packs and its option handling. */
class PageSpec_Calendar_Test extends TestBase {

	private static final Clock AUG_2026 = Clock.fixed(Instant.parse("2026-08-15T12:00:00Z"), ZoneOffset.UTC);

	private static CalendarDef def() {
		return CalendarDef.create().id("visits")
			.categories(EventCategory.create().id("checkup").label("Check-up").color(CategoryColor.BLUE))
			.events(CalendarEvent.create().id("e1").title("Vaccine").start("2026-08-04").categoryId("checkup"))
			.initial(2026, 8);
	}

	@Test void a01_calendar_addsAnHtmlCardNamedByTheDefinition() {
		var spec = PageSpec.create().calendar(def());
		assertEquals("html", spec.card("visits").orElseThrow().type());
		var markup = spec.cardMarkup.get("visits");
		assertTrue(markup.contains("data-juneau-calendar=\"visits\""), markup);
		assertTrue(markup.contains("data-juneau-calendar-grid"), markup);
		assertTrue(markup.contains("Vaccine"), markup);
	}

	@Test void a02_calendar_addsTheViewsAndCalendarPacksInOrder() {
		assertEquals(List.of("views", "calendar"), PageSpec.create().calendar(def()).toolkits());
	}

	@Test void a03_calendar_doesNotRepeatPacksThePageAlreadyLists() {
		var spec = PageSpec.create().toolkit("views", "calendar").calendar(def());
		assertEquals(List.of("views", "calendar"), spec.toolkits());
		var twice = PageSpec.create().calendar(def()).calendar(CalendarDef.create().id("other"));
		assertEquals(List.of("views", "calendar"), twice.toolkits());
	}

	@Test void a04_calendar_consumerSetsTitleAndClass() {
		var m = PageSpec.create().calendar(def(), c -> c.title("Visits").cssClass("wide")).card("visits").orElseThrow().toMap();
		assertEquals("Visits", m.get("title"));
		assertEquals("wide", m.get("class"));
	}

	@Test void a05_calendar_consumerSettingSrc_rejected() {
		var target = PageSpec.create();
		var valid = def();
		assertThrows(IllegalArgumentException.class, () -> target.calendar(valid, c -> c.src("/x")));
	}

	@Test void a06_calendar_nullDefinition_rejected() {
		var target = PageSpec.create();
		var ex = assertThrows(IllegalArgumentException.class, () -> target.calendar(null));
		assertEquals("PageSpec.calendar requires a non-null definition.", ex.getMessage());
	}

	@Test void a07_calendar_clockAndLocaleChooseTheMonthAndTitle() {
		var noInitial = CalendarDef.create().id("visits");
		var spec = PageSpec.create().calendar(noInitial, AUG_2026, Locale.FRENCH, null);
		var markup = spec.cardMarkup.get("visits");
		assertTrue(markup.contains("data-juneau-calendar-today=\"2026-08-15\""), markup);
		assertTrue(markup.contains("ao\u00fbt 2026"), markup);
	}

	@Test void a08_calendar_invalidDefinition_rejected() {
		var bad = CalendarDef.create().id("bad id");
		var target = PageSpec.create();
		assertThrows(IllegalArgumentException.class, () -> target.calendar(bad));
	}
}
