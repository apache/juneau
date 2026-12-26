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

import static org.apache.juneau.commons.utils.Shorts.*;
import static org.apache.juneau.console.test.A11yContext.*;

import java.util.*;
import java.util.regex.*;

import org.apache.juneau.console.test.A11yContext.CardRef;

/**
 * HEADING_ORDER: predicts the heading sequence in contract order (dashboard title as h2 before its first panel card, each
 * card's title as h2 unless bare, then the headings in its template) and reports level jumps greater than one,
 * empty headings and a second h1. Elements with {@code role=heading} count at their {@code aria-level} (2 when absent). The shell emits no h1 and the first heading may be any level. Cards whose
 * {@code visibleWhen} rule does not match the page facts are not mounted, so they contribute no headings; header and
 * banner slot templates come before the cards.
 *
 * <p>
 * Not modelled: the client moving cards into dashboard panels.
 */
@SuppressWarnings({
	"java:S1192", // Template-target prefixes repeat across messages by design; constants would obscure the report text.
	"java:S3776" // The predicted heading walk mirrors the client branch for branch; splitting it would break that mapping.
})
final class A11yHeadingRule {

	private static final Pattern HEADING = Pattern.compile("^h([1-6])$");

	private A11yHeadingRule() {}

	private static final class State {
		int prev;
	}

	static void run(A11yContext c) {
		emptyAndH1(c);
		sequence(c);
	}

	// Pass 1: every template once, for empty headings and the one-h1 rule. Templates only hidden cards use are never mounted.
	private static void emptyAndH1(A11yContext c) {
		String firstH1 = null;
		var unmounted = c.unmountedTemplates();
		for (var id : c.templates.keySet()) {
			if (unmounted.contains(id))
				continue;
			var target = c.target(id);
			for (var e : c.dom(id).descendants()) {
				var level = level(e);
				if (level == 0 || e.hidden())
					continue;
				if (e.text().isEmpty() && blank(e.attr("aria-label")))
					c.report(A11yRule.HEADING_ORDER, target, "template:" + e.snippet() + " is an empty heading; add text or aria-label");
				if (level == 1) {
					if (firstH1 == null)
						firstH1 = target;
					else
						c.report(A11yRule.HEADING_ORDER, target, "template:" + e.snippet() + " is a second h1 (the first is in " + firstH1 + "); keep one h1 per page");
				}
			}
		}
	}

	// Pass 2: predicted document order for level jumps.
	private static void sequence(A11yContext c) {
		var st = new State();
		var dashTitle = map(c.contract.get("dashboard")).get("title");
		var cards = c.visibleCards();
		var slots = map(map(c.contract.get("header")).get("slots"));
		if (! blank(str(slots.get("replace"))))
			slotHeadings(c, st, str(slots.get("replace")));
		else {
			slotHeadings(c, st, str(slots.get("brand")));
			slotHeadings(c, st, str(slots.get("actions")));
		}
		slotHeadings(c, st, str(slots.get("banner")));
		var dashAt = firstPanelCard(c, cards);
		var dashEmitted = ! jsTruthy(dashTitle);
		if (! dashEmitted && dashAt == null) {
			dashboardTitle(c, st, dashTitle);
			dashEmitted = true;
		}
		for (var ref : cards) {
			if (! dashEmitted && eq(ref.id(), dashAt)) {
				dashboardTitle(c, st, dashTitle);
				dashEmitted = true;
			}
			var target = "card:" + ref.id();
			// The shell draws a title h2 for any non-empty title (whitespace included) unless the card is bare (== true).
			var title = ref.card().get("title");
			if (jsTruthy(title) && ! eq(Boolean.TRUE, ref.card().get("bare"))) {
				if (str(title).isBlank())
					c.report(A11yRule.HEADING_ORDER, target, "card title is blank, so its heading is empty; set a title with text or remove it");
				step(c, st, 2, target, "card title (h2)");
			}
			if (! c.templates.containsKey(ref.templateId()))
				continue;
			for (var e : c.dom(ref.templateId()).descendants()) {
				var level = level(e);
				if (level > 0 && ! e.hidden())
					step(c, st, level, target, "template:" + e.snippet());
			}
		}
	}

	// The shell draws the dashboard title as an h2 whenever it is truthy (whitespace included), so a blank one is an empty heading.
	private static void dashboardTitle(A11yContext c, State st, Object title) {
		if (str(title).isBlank())
			c.report(A11yRule.HEADING_ORDER, "path:/dashboard", "dashboard title is blank, so its heading is empty; set a title with text or remove it");
		step(c, st, 2, "path:/dashboard", "dashboard title (h2)");
	}

	// A header or banner slot renders before the cards, in document order.
	private static void slotHeadings(A11yContext c, State st, String id) {
		if (blank(id) || ! c.templates.containsKey(id))
			return;
		for (var e : c.dom(id).descendants()) {
			var level = level(e);
			if (level > 0 && ! e.hidden())
				step(c, st, level, c.target(id), "template:" + e.snippet());
		}
	}

	private static String firstPanelCard(A11yContext c, List<CardRef> cards) {
		for (var p : list(map(c.contract.get("dashboard")).get("panels"))) {
			var id = str(map(p).get("card"));
			if (cards.stream().anyMatch(r -> eq(r.id(), id)))
				return id;
		}
		return null;
	}

	private static void step(A11yContext c, State st, int level, String target, String what) {
		if (st.prev != 0 && level - st.prev > 1)
			c.report(A11yRule.HEADING_ORDER, target, what + " jumps from h" + st.prev + " to h" + level + "; use h" + (st.prev + 1) + " or restructure the headings");
		st.prev = level;
	}

	// A native h1-h6, or role=heading whose aria-level (default 2, per the ARIA spec) gives the level; an out-of-range level is not a heading step.
	private static int level(A11yDom.El e) {
		if (eq(e.role(), "heading")) {
			var raw = e.attr("aria-level");
			if (ib(raw))
				return 2;
			try {
				var n = Integer.parseInt(raw.trim());
				return n >= 1 && n <= 6 ? n : 0;
			} catch (NumberFormatException x) {
				return 0;
			}
		}
		var m = HEADING.matcher(e.tag);
		return m.matches() ? Integer.parseInt(m.group(1)) : 0;
	}
}
