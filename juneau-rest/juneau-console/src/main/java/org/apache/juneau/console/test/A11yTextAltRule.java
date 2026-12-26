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

/**
 * TEXT_ALTERNATIVE: contract-level chart, terminal and job-log text alternatives, and template-level {@code img},
 * {@code svg}, {@code canvas}, {@code progress} and {@code meter} names, plus {@code area}, {@code iframe}, {@code object},
 * {@code embed}, {@code video}, {@code audio}, {@code input type=image} and {@code role=img} elements. Charts drawn at runtime are invisible here; only
 * the contract-level definition is checked.
 */
@SuppressWarnings({
	"java:S1192", // Element and card keys repeat across the checks by design; constants would obscure the report text.
	"java:S3776" // Branching is inherent to the accessibility rule checks
})
final class A11yTextAltRule {

	private A11yTextAltRule() {}

	static void run(A11yContext c) {
		for (var ref : c.cards())
			card(c, ref);
		var unmounted = c.unmountedTemplates();
		for (var id : c.templates.keySet())
			if (! unmounted.contains(id))
				template(c, id);
	}

	private static void card(A11yContext c, A11yContext.CardRef ref) {
		var card = ref.card();
		var type = lcr(str(card.get("type")));
		var target = "card:" + ref.id();
		var title = str(card.get("title"));
		switch (type) {
			case "chart" -> {
				var a11y = map(card.get("a11y"));
				var summary = str(a11y.get("summary"));
				if (blank(title) && blank(summary))
					c.report(A11yRule.TEXT_ALTERNATIVE, target, "chart has no text alternative; set title or a11y.summary");
				if (eq(Boolean.FALSE, a11y.get("table")) && ! jsTruthy(card.get("dataTab")) && blank(summary))
					c.report(A11yRule.TEXT_ALTERNATIVE, target, "chart has the data table off (a11y.table=false) and dataTab off with no a11y.summary, so the plot is unreadable; enable one of them");
			}
			case "terminal", "job-log" -> {
				if (blank(title))
					c.report(A11yRule.TEXT_ALTERNATIVE, target, type + " card has no title; set title so it has a name");
			}
			default -> { /* other card types have no contract-level text-alternative rule */ }
		}
	}

	private static void template(A11yContext c, String id) {
		var target = c.target(id);
		var root = c.dom(id);
		for (var e : root.descendants()) {
			if (e.hidden())
				continue;
			var role = e.role();
			var inputType = ein(lcr(e.attr("type")));
			var problem = switch (e.tag) {
				case "img" -> e.has("alt") ? null : "has no alt attribute; add alt (alt=\"\" marks it decorative)";
				case "svg" -> svgNamed(c, e) ? null : "svg has no text alternative; add aria-label, aria-labelledby, a <title> child or role=presentation";
				case "canvas" -> canvasNamed(c, e) ? null : "canvas has no text alternative; add aria-label, aria-labelledby or role=presentation";
				case "area" -> ! e.has("href") || named(c, e) || ! blank(e.attr("alt")) ? null : "area has no alt text; add alt or aria-label";
				case "iframe" -> named(c, e) || ! blank(e.attr("title")) || decorative(e) ? null : "iframe has no title; add title, aria-label or aria-labelledby";
				case "object" -> named(c, e) || ! blank(e.text()) || decorative(e) ? null : "object has no text alternative; add aria-label, aria-labelledby or fallback text";
				case "embed" -> named(c, e) || decorative(e) ? null : "embed has no text alternative; add aria-label or aria-labelledby";
				case "video" -> named(c, e) || hasTrack(e) || ! blank(e.text()) ? null : "video has no text alternative; add a <track kind=\"captions\">, aria-label or fallback text";
				case "audio" -> named(c, e) || ! blank(e.text()) ? null : "audio has no text alternative; add aria-label, aria-labelledby or a fallback transcript link";
				case "input" -> eq(inputType, "image") && blank(e.attr("alt")) && ! named(c, e)
					? "image button has no alt text; add alt or aria-label" : null;
				default -> eq(role, "img") && ! named(c, e) ? "role=img has no text alternative; add aria-label or aria-labelledby" : null;
			};
			if (problem == null && (eq(e.tag, "progress") || eq(e.tag, "meter") || eq(role, "progressbar") || eq(role, "meter")))
				problem = A11yNames.problem(e, root, c);
			if (problem != null)
				c.report(A11yRule.TEXT_ALTERNATIVE, target, "template:" + e.snippet() + " " + problem);
		}
	}

	private static boolean hasTrack(A11yDom.El e) {
		for (var k : e.kids)
			if (k instanceof A11yDom.El t && eq(t.tag, "track") && ! eq(t.attr("kind"), "chapters") && ! eq(t.attr("kind"), "metadata"))
				return true;
		return false;
	}

	private static boolean decorative(A11yDom.El e) {
		return eq(e.role(), "presentation") || eq(e.role(), "none");
	}

	private static boolean named(A11yContext c, A11yDom.El e) {
		return ! blank(e.attr("aria-label")) || ! blank(c.labelledbyText(e.attr("aria-labelledby")));
	}

	private static boolean svgNamed(A11yContext c, A11yDom.El e) {
		if (named(c, e) || decorative(e))
			return true;
		for (var k : e.kids)
			if (k instanceof A11yDom.El t && eq(t.tag, "title") && ! blank(t.text()))
				return true;
		return false;
	}

	private static boolean canvasNamed(A11yContext c, A11yDom.El e) {
		return named(c, e) || decorative(e);
	}
}
