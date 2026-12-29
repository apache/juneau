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

import java.util.*;

import org.apache.juneau.*;
import org.apache.juneau.console.widgets.*;
import org.apache.juneau.console.widgets.EventCategory.*;
import org.junit.jupiter.api.*;

/** {@link DetailTab}: the five tab kinds, id grammar, per-kind validation and the count API. */
@SuppressWarnings("unchecked")
class DetailTab_Test extends TestBase {

	@Test void a01_slugId() {
		assertEquals("price-history", DetailTab.fields("Price history", "a").toMap().get("id"));
	}

	@Test void a02_fieldsTab_rejectsColumnsOutside1to4() {
		var sut1 = DetailTab.fields("D", "a").columns(5);
		assertThrows(IllegalArgumentException.class, sut1::toMap);
		var sut2 = DetailTab.fields("D", "a").columns(-1);
		assertThrows(IllegalArgumentException.class, sut2::toMap);
		assertEquals(4, DetailTab.fields("D", "a").columns(4).toMap().get("columns"));
	}

	@Test void a03_fieldsTab_duplicateFieldWithinTab() {
		var sut3 = DetailTab.fields("D", "a", "a");
		assertThrows(IllegalArgumentException.class, sut3::toMap);
	}

	@Test void a04_group_fieldOutsideTab_orInTwoGroups() {
		var sut4 = DetailTab.fields("D", "a").group("G", "b");
		assertThrows(IllegalArgumentException.class, sut4::toMap);
		var sut5 = DetailTab.fields("D", "a").group("G1", "a").group("G2", "a");
		assertThrows(IllegalArgumentException.class, sut5::toMap);
	}

	@Test void a05_clientRendererRegex() {
		var sut6 = DetailTab.client("C", "bad name");
		assertThrows(IllegalArgumentException.class, sut6::toMap);
		assertEquals("client", DetailTab.client("C", "pet-labels").toMap().get("kind"));
	}

	@Test void a06_countApi_rowsAndFunction() {
		var rows = TableSpec.create("o").dataUrl("/o/rows").columns(Column.create("id"));
		assertEquals("rows", DetailTab.table("D", rows).countFromRows().toMap().get("count"));
		assertNull(DetailTab.fields("D","a").count(id -> 3).toMap().get("count"));   // server counters ride `counts`, not a flag
	}

	@Test void a07_tabIdGrammar() {
		var sut7 = DetailTab.fields("D","a").id("Bad Id");
		assertThrows(IllegalArgumentException.class, sut7::toMap);
	}

	@Test void a08_fieldsTab_needsAtLeastOneField() {
		var sut8 = DetailTab.fields("D");
		assertThrows(IllegalArgumentException.class, sut8::toMap);
	}

	@Test void a09_unsafeEndpoint_rejected() {
		var sut9 = DetailTab.client("C", "r").endpoint("https://x/y");
		assertThrows(IllegalArgumentException.class, sut9::toMap);
		assertEquals("/a/{id}/labels", DetailTab.client("C", "r").endpoint("/a/{id}/labels").toMap().get("endpoint"));
	}

	@Test void a10_groups_serialise() {
		var m = DetailTab.fields("D", "a", "b", "c").group("G", "a", "b").toMap();
		assertEquals("[{title=G, fields=[a, b]}]", m.get("groups").toString());
	}

	@Test void a11_countFromRows_onlyOnTableTabs() {
		var sut10 = DetailTab.client("C", "r").countFromRows();
		assertThrows(IllegalArgumentException.class, sut10::toMap);
	}

	@Test void a12_keyOrder() {
		var m = DetailTab.fields("Details", "a").id("details").icon("link").columns(3).emptyText("none").refreshOnPoll(true).toMap();
		assertEquals("[id, kind, title, icon, columns, fields, emptyText, refreshOnPoll]", m.keySet().toString());
	}

	private static CalendarDef calendarDef() {
		return CalendarDef.create().id("visits").endpoint("/pets/{id}/visits/{year}/{month}")
			.categories(EventCategory.create().id("checkup").label("Check-up").color(CategoryColor.BLUE).description("Routine"))
			.events(CalendarEvent.create().id("e1").title("Vaccine").start("2026-08-04").categoryId("checkup"))
			.initial(2026, 8).weekStart(CalendarDef.WeekStart.MONDAY).maxPerDay(2);
	}

	@Test void c01_calendarTab_serialisesDefinition_withoutToday() {
		var m = DetailTab.calendar("Visits", calendarDef()).toMap();
		assertEquals("calendar", m.get("kind"));
		assertEquals("visits", m.get("id"));
		var c = (Map<String,Object>)m.get("calendar");
		assertEquals("visits", c.get("id"));
		assertEquals("/pets/{id}/visits/{year}/{month}", c.get("endpoint"));
		assertEquals("month", c.get("view"));
		assertEquals("monday", c.get("weekStart"));
		assertEquals(2, c.get("maxPerDay"));
		assertEquals(2026, c.get("initialYear"));
		assertEquals(8, c.get("initialMonth"));
		var cats = (List<Map<String,Object>>)c.get("categories");
		assertEquals("blue", cats.get(0).get("color"));
		assertEquals("Routine", cats.get(0).get("description"));
		var events = (List<Map<String,Object>>)c.get("events");
		assertEquals("Vaccine", events.get(0).get("title"));
		assertFalse(c.containsKey("today"));
	}

	@Test void c02_calendarTab_needsADefinition() {
		var sut = DetailTab.calendar("Visits", null);
		assertThrows(IllegalArgumentException.class, sut::toMap);
	}

	@Test void c03_calendarTab_rejectsTabLevelEndpoint() {
		var sut = DetailTab.calendar("Visits", calendarDef()).endpoint("/x/{id}");
		assertThrows(IllegalArgumentException.class, sut::toMap);
	}

	@Test void c04_calendarTab_invalidDefinitionIsRejected() {
		var sut = DetailTab.calendar("Visits", CalendarDef.create().id("bad id").endpoint("https://x/y"));
		assertThrows(IllegalArgumentException.class, sut::toMap);
	}

	@Test void c05_calendarTab_countFromRowsRejected() {
		var sut = DetailTab.calendar("Visits", calendarDef()).countFromRows();
		assertThrows(IllegalArgumentException.class, sut::toMap);
	}

	@Test void h01_detailTab_onHandler_serialisesModelBlock() {
		var m = DetailTab.fields("D", "a").id("d").on("loaded", "pets.onLoaded").toMap();
		var model = (Map<String,Object>)m.get("model");
		var on = (Map<String,Object>)model.get("on");
		assertNotNull(on.get("loaded"));
		assertTrue(String.valueOf(on.get("loaded")).contains("pets.onLoaded"));
	}

	@Test void h02_detailTab_handlerAction_inActions() {
		var m = DetailTab.fields("D", "a").id("d").action("go", "refresh-cw", "pets.go").toMap();
		var acts = (List<Map<String,Object>>)((Map<String,Object>)m.get("model")).get("actions");
		assertEquals("go", acts.get(0).get("id"));
	}

	@Test void h03_detailTab_unknownEvent_rejected() {
		var sut11 = DetailTab.fields("D", "a");
		assertThrows(IllegalArgumentException.class, () -> sut11.on("expanded", "x.y"));
	}

	@Test void h04_detailTab_noModel_noKey() {
		assertNull(DetailTab.fields("D", "a").toMap().get("model"));
	}

	@Test void h05_tableTab_modelOnTab_notOnNestedSlot() {
		var rows = TableSpec.create("o").dataUrl("/o/rows").columns(Column.create("id"));
		var m = DetailTab.table("D", rows).on("activated", "pets.act").toMap();
		assertNotNull(m.get("model"));
		assertNull(((Map<String,Object>)m.get("nested")).get("model"));
	}

	// ---- related tabs -------------------------------------------------------------------------------------------

	private static TableSpec child() {
		return TableSpec.create("kids").dataUrl("/kids/rows").columns(Column.create("id"), Column.create("name"))
			.rowActions(RowAction.create("add").label("Add").form("/kids/{parentId}/form").endpoint("/kids/{parentId}"));
	}

	@Test void i01_related_wire_scopeAndDerivedViewId() {
		var m = DetailTab.related("Kids", child(), "parentId").toMap();
		var nested = (Map<String,Object>)m.get("nested");
		assertEquals("parentId", nested.get("parentScopeParam"));
		assertEquals("kids-in-kids", ((Map<String,Object>)nested.get("view")).get("id"));
		assertEquals("rows", m.get("count"));
		assertEquals("parentId", ((Map<String,Object>)m.get("related")).get("foreignKey"));
	}

	@Test void i02_related_withCounter_noRowsFlag() {
		assertNull(DetailTab.related("Kids", child(), "parentId").count(id -> 2).toMap().get("count"));
	}

	@Test void i03_related_copyDropsHostState() {
		var sel = SelectionDef.create("id");
		var spec = child().selection(sel).bulk(BulkMutateDef.create(WritePermit.forCapability("x:bulk"), sel).actions(RowAction.create("ack").endpoint("/kids/ack")));
		var nested = (Map<String,Object>)DetailTab.related("Kids", spec, "parentId").toMap().get("nested");
		assertNull(nested.get("selection"));
		assertNull(nested.get("detail"));
		var meta = (Map<String,Object>)nested.get("meta");
		assertNull(meta.get("bulk"));
		assertNull(meta.get("ribbon"));
		assertNull(meta.get("urlState"));
		assertEquals("kids-in-kids", meta.get("id"));
		assertNotNull(meta.get("rowActions"));
	}

	@Test void i04_related_limitFiltersViewAllCreate() {
		var r = (Map<String,Object>)DetailTab.related("Kids", child(), "parentId")
			.limit(5).filter("stage", "$nin(A,B)").viewAll("/kids").create("add").toMap().get("related");
		assertEquals(5, r.get("limit"));
		assertEquals(Map.of("stage", "$nin(A,B)"), r.get("filters"));
		assertEquals("/kids", r.get("viewAll"));
		var c = (Map<String,Object>)r.get("create");
		assertEquals("add", c.get("id"));
		assertEquals("/kids/{parentId}/form", c.get("form"));
		var nested = (Map<String,Object>)DetailTab.related("Kids", child(), "parentId").limit(5).filter("stage", "$nin(A,B)").toMap().get("nested");
		var meta = (Map<String,Object>)nested.get("meta");
		assertEquals(5, meta.get("pageLength"));
		assertEquals("/kids/rows?stage=%24nin%28A%2CB%29", meta.get("dataUrl"));
	}

	@Test void i05_related_createNamesNothing_rejected() {
		var sut = DetailTab.related("Kids", child(), "parentId").create("nope");
		assertThrows(IllegalArgumentException.class, sut::toMap);
	}

	@Test void i06_relatedOptionsOnPlainTab_rejected() {
		var rows = TableSpec.create("o").dataUrl("/o/rows").columns(Column.create("id"));
		assertThrows(IllegalArgumentException.class, DetailTab.table("D", rows).limit(3)::toMap);
		assertThrows(IllegalArgumentException.class, DetailTab.table("D", rows).viewAll("/x")::toMap);
	}

	@Test void i07_related_badOptions_rejected() {
		assertThrows(IllegalArgumentException.class, DetailTab.related("K", child(), "parentId").limit(-1)::toMap);
		assertThrows(IllegalArgumentException.class, DetailTab.related("K", child(), "parentId").viewAll("https://x")::toMap);
		assertThrows(IllegalArgumentException.class, DetailTab.related("K", child(), "parentId").filter("parentId", "1")::toMap);
		assertThrows(IllegalArgumentException.class, DetailTab.related("K", child(), "parentId").filter(" ", "1")::toMap);
	}

	private static TimelineDef timelineDef() {
		return TimelineDef.of("/deals/{id}/timeline").kind("NOTE", "note").kind("CALL", "phone", StatusTone.INFO).compactKinds("NOTE").filterChips(true).pageSize(10);
	}

	@Test void t01_timelineTab_serialisesDefinition() {
		var m = DetailTab.timeline("Activity", timelineDef()).countFromRows().toMap();
		assertEquals("timeline", m.get("kind"));
		assertEquals("activity", m.get("id"));
		assertEquals("rows", m.get("count"));
		var t = (Map<String,Object>)m.get("timeline");
		assertEquals("/deals/{id}/timeline", t.get("endpoint"));
		assertEquals(10, t.get("pageSize"));
		assertEquals(true, t.get("filterChips"));
		var kinds = (List<Map<String,Object>>)t.get("kinds");
		assertEquals("NOTE", kinds.get(0).get("id"));
		assertEquals(true, kinds.get(0).get("compact"));
		assertEquals("info", kinds.get(1).get("tone"));
	}

	@Test void t02_timelineTab_needsADefinition() {
		var sut = DetailTab.timeline("Activity", null);
		assertThrows(IllegalArgumentException.class, sut::toMap);
	}

	@Test void t03_timelineTab_rejectsTabLevelEndpoint() {
		var sut = DetailTab.timeline("Activity", timelineDef()).endpoint("/x/{id}");
		assertThrows(IllegalArgumentException.class, sut::toMap);
	}

	@Test void t04_timelineTab_invalidDefinitionIsRejected() {
		var sut = DetailTab.timeline("Activity", TimelineDef.of("https://x/y"));
		assertThrows(IllegalArgumentException.class, sut::toMap);
	}
}
