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

/**
 * LANDMARKS: predicts the shell's landmarks from the contract (mirroring {@code hasHeader}, {@code renderNav} and the
 * footer condition in {@code juneau-console.js}) and scans templates for duplicate main, unlabelled or repeated
 * navigation, a replace slot without a banner, a second banner or contentinfo beside the shell's own, unlabelled search
 * and complementary landmarks, and nested landmarks. Absence of a banner, nav or footer is not a violation.
 */
@SuppressWarnings({
	"java:S1192", // Landmark role names and target prefixes repeat across the prediction and the reports by design.
	"java:S3776" // The prediction mirrors the client chrome conditions branch for branch; splitting it would break that mapping.
})
final class A11yLandmarkRule {

	private static final Set<String> ROLES = Set.of("banner", "navigation", "main", "contentinfo", "complementary", "search");
	private static final Set<String> SECTIONING = Set.of("main", "article", "section", "aside");

	private A11yLandmarkRule() {}

	/**
	 * The landmarks the shell renders for a contract, in document order: {@code banner}, {@code navigation:<label>},
	 * {@code main}, {@code contentinfo}. A navigation with no usable label is {@code navigation:} (empty label).
	 *
	 * @param contract The parsed contract.
	 * @param templates The page's templates by id; a header replace slot whose template has no banner landmark renders none.
	 * @return The landmark tokens.
	 */
	static List<String> predict(Map<String,Object> contract, Map<String,String> templates) {
		var out = new ArrayList<String>();
		var h = map(contract.get("header"));
		if (hasHeader(h) && replaceBanner(h, templates))
			out.add("banner");
		if (navCount(contract.get("nav")) > 0)
			out.add("navigation:" + navLabel(contract));
		out.add("main");
		if (jsTruthy(contract.get("footer")))
			out.add("contentinfo");
		return out;
	}

	// Mirrors hasHeader() in juneau-console.js.
	private static boolean hasHeader(Map<String,Object> h) {
		var s = map(h.get("slots"));
		return jsTruthy(h.get("title")) || jsTruthy(h.get("subtitle")) || jsTruthy(h.get("logo")) || ! list(h.get("links")).isEmpty()
			|| jsTruthy(h.get("userMenu")) || jsTruthy(s.get("brand")) || jsTruthy(s.get("actions")) || jsTruthy(s.get("replace"));
	}

	// A replace slot stands in for the whole header, so the banner is whatever its template contains; an unknown template is not second-guessed here.
	private static boolean replaceBanner(Map<String,Object> h, Map<String,String> templates) {
		var id = replaceId(h);
		return id.isEmpty() || ! templates.containsKey(id) || hasBanner(A11yDom.parse(templates.get(id)));
	}

	private static String replaceId(Map<String,Object> h) {
		return str(map(h.get("slots")).get("replace"));
	}

	private static int navCount(Object nav) {
		return list(nav).size();
	}

	// Mirrors the client: the header title when present, else the page title.
	private static String navLabel(Map<String,Object> contract) {
		var t = str(map(contract.get("header")).get("title"));
		return t.isEmpty() ? str(contract.get("title")) : t;
	}

	static void run(A11yContext c) {
		var predicted = predict(c.contract, c.templates);
		var replaceId = replaceId(map(c.contract.get("header")));
		var labels = new LinkedHashMap<String,String>();
		var owners = new HashMap<String,String>();
		var reserved = new HashSet<String>();
		if (predicted.contains("banner")) {
			var own = ! replaceId.isEmpty() && c.templates.containsKey(replaceId);
			owners.put("banner", own ? c.target(replaceId) : "the shell header");
			if (own)
				reserved.add("banner|" + c.target(replaceId));
		}
		if (predicted.contains("contentinfo"))
			owners.put("contentinfo", "the shell footer");
		for (var p : predicted)
			if (p.startsWith("navigation:")) {
				var label = p.substring("navigation:".length());
				if (label.isEmpty())
					c.report(A11yRule.LANDMARKS, "path:nav", "the navigation landmark has no accessible name; set header.title or title (the shell uses header.title || title)");
				else
					labels.put(lcr(label), "path:nav");
			}
		var unmounted = c.unmountedTemplates();
		for (var id : c.templates.keySet()) {
			if (unmounted.contains(id))
				continue;
			var target = c.target(id);
			var root = c.dom(id);
			if (! replaceId.isEmpty() && eq(id, replaceId) && ! hasBanner(root))
				c.report(A11yRule.LANDMARKS, target, "is the header replace slot but has no visible <header> or role=banner outside a main, article, section or aside; the shell renders nothing else, so supply the banner");
			for (var e : root.descendants()) {
				var lm = landmark(e);
				if (lm == null)
					continue;
				if (eq(lm, "main"))
					c.report(A11yRule.LANDMARKS, target, "template:" + e.snippet() + " is a duplicate main landmark; the shell already renders <main>, use a div or section");
				if (eq(lm, "navigation"))
					navigation(c, e, target, labels);
				if ((eq(lm, "search") || eq(lm, "complementary")) && label(c, e).isEmpty())
					c.report(A11yRule.LANDMARKS, target, "template:" + e.snippet() + " " + lm + " landmark has no label; add aria-label, or aria-labelledby that references an element with text");
				if ((eq(lm, "banner") || eq(lm, "contentinfo")) && ! e.hidden())
					single(c, lm, e, target, owners, reserved);
				for (var p = e.parent; p != null; p = p.parent) {
					var outer = landmark(p);
					if (outer != null) {
						c.report(A11yRule.LANDMARKS, target, "template:" + e.snippet() + " (" + lm + ") is nested inside a " + outer + " landmark; move it out");
						break;
					}
				}
			}
		}
	}

	// The page has one banner and one contentinfo: the shell's (or the replace slot's) claims it, and a template may not add another.
	private static void single(A11yContext c, String lm, A11yDom.El e, String target, Map<String,String> owners, Set<String> reserved) {
		var owner = owners.get(lm);
		if (owner == null)
			owners.put(lm, target);
		else if (! reserved.remove(lm + "|" + target))
			c.report(A11yRule.LANDMARKS, target, "template:" + e.snippet() + " is a second " + lm + " landmark; " + owner + " already provides one, so use a div or place it inside a section");
	}

	private static String label(A11yContext c, A11yDom.El e) {
		return blank(e.attr("aria-label")) ? c.labelledbyText(e.attr("aria-labelledby")) : e.attr("aria-label").trim();
	}

	private static void navigation(A11yContext c, A11yDom.El e, String target, Map<String,String> labels) {
		var label = label(c, e);
		if (label.isEmpty()) {
			c.report(A11yRule.LANDMARKS, target, "template:" + e.snippet() + " navigation landmark has no label; add aria-label, or aria-labelledby that references an element with text");
			return;
		}
		var key = lcr(label);
		var first = labels.putIfAbsent(key, target);
		if (first != null)
			c.report(A11yRule.LANDMARKS, target, "template:" + e.snippet() + " navigation label '" + label + "' is already used by " + first + "; give each navigation a unique label");
	}

	private static boolean hasBanner(A11yDom.El root) {
		for (var e : root.descendants())
			if (eq(landmark(e), "banner") && ! e.hidden())
				return true;
		return false;
	}

	/** The landmark an element is, or null. An explicit role wins; header/footer under main/article/section/aside are not landmarks. */
	static String landmark(A11yDom.El e) {
		var r = e.role();
		if (r != null)
			return ROLES.contains(r) ? r : null;
		return switch (e.tag) {
			case "main" -> "main";
			case "nav" -> "navigation";
			case "aside" -> "complementary";
			case "search" -> "search";
			case "header" -> sectioned(e) ? null : "banner";
			case "footer" -> sectioned(e) ? null : "contentinfo";
			default -> null;
		};
	}

	private static boolean sectioned(A11yDom.El e) {
		for (var p = e.parent; p != null; p = p.parent)
			if (SECTIONING.contains(p.tag))
				return true;
		return false;
	}
}
