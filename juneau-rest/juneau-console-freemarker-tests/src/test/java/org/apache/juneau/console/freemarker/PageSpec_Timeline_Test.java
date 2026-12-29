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

import java.util.*;

import org.apache.juneau.*;
import org.apache.juneau.console.views.*;
import org.apache.juneau.console.widgets.*;
import org.junit.jupiter.api.*;

/** {@link PageSpec#timeline(String, String, TimelineDef)}: the timeline card, its toolkit pack and its validation. */
class PageSpec_Timeline_Test extends TestBase {

	private static TimelineDef def() {
		return TimelineDef.of("/console/deals/12/activities/timeline").kind("NOTE", "edit").kind("TASK", "circle_check", StatusTone.WARNING);
	}

	@Test void a01_timeline_addsAnHtmlCardCarryingTheDefinition() {
		var spec = PageSpec.create().timeline("deal-activity", "Activity", def());
		assertEquals("html", spec.card("deal-activity").orElseThrow().type());
		assertEquals("Activity", spec.card("deal-activity").orElseThrow().toMap().get("title"));
		var markup = spec.cardMarkup.get("deal-activity");
		assertTrue(markup.contains("class=\"juneau-view-timeline\""), markup);
		assertTrue(markup.contains("data-juneau-timeline=\""), markup);
		assertTrue(markup.contains("/console/deals/12/activities/timeline"), markup);
	}

	@Test void a02_timeline_addsTheViewsPackOnce() {
		assertEquals(List.of("views"), PageSpec.create().timeline("a", null, def()).timeline("b", null, def()).toolkits());
		assertEquals(List.of("views"), PageSpec.create().toolkit("views").timeline("a", null, def()).toolkits());
	}

	@Test void a03_timeline_escapesTheDefinitionInTheAttribute() {
		var d = def().emptyText("Nothing \"here\" <yet>");
		var markup = PageSpec.create().timeline("a", null, d).cardMarkup.get("a");
		assertFalse(markup.contains("<yet>"), markup);
		assertTrue(markup.contains("&lt;yet&gt;"), markup);
	}

	@Test void a04_timeline_rejectsBadInput() {
		var target = PageSpec.create();
		var valid = def();
		assertThrows(IllegalArgumentException.class, () -> target.timeline(" ", null, valid));
		assertThrows(IllegalArgumentException.class, () -> target.timeline("a", null, null));
		var perRow = TimelineDef.of("/console/deals/{id}/activities/timeline");
		var ex = assertThrows(IllegalArgumentException.class, () -> target.timeline("a", null, perRow));
		assertTrue(ex.getMessage().contains("{id}"), ex.getMessage());
	}
}
