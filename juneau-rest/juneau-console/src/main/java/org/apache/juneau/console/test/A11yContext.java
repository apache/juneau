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

import java.util.*;

/**
 * Inputs and results of one accessibility run: the page, the options, the collected violation lines and the
 * exemptions that were used.
 */
@SuppressWarnings({
	"java:S3776", // Label resolution branches once per ARIA naming source; splitting it would scatter the naming order.
	"unchecked" // Contract nodes arrive as untyped maps and lists; the helpers cast once, here.
})
final class A11yContext {

	static final String PAGE_TITLE_DETAIL = "page has no non-empty <title>; set the page title in the contract";

	/** A card from the contract (top-level or nested) and the id of the template that renders its body. */
	record CardRef(String id, Map<String,Object> card) {
		String templateId() {
			var t = str(card.get("template"));
			return blank(t) ? id : t;
		}
	}

	final String html;
	final Map<String,Object> contract;
	final Map<String,String> templates;
	final Map<String,String> kinds;
	final A11yOptions options;

	private final List<String> lines = new ArrayList<>();
	private final Set<A11yOptions.Exemption> used = new HashSet<>();
	private final Set<String> seen = new HashSet<>();
	private final Map<String,A11yDom.El> doms = new HashMap<>();
	private Map<String,A11yDom.El> pageIds;

	A11yContext(String html, Map<String,Object> contract, Map<String,String> templates, Map<String,String> kinds, A11yOptions options) {
		this.html = html;
		this.contract = contract;
		this.templates = templates;
		this.kinds = kinds;
		this.options = options;
	}

	/** @return True if a line was added (false when an exemption absorbed the violation). */
	boolean report(A11yRule rule, String target, String detail) {
		var ex = options.match(rule, target);
		if (ex != null) {
			used.add(ex);
			return false;
		}
		lines.add("[" + rule + "] " + target + " " + detail + " (opt out with exempt(" + rule + ", \"" + target + "\", reason))");
		return true;
	}

	/** As {@link #report} but the same target and detail is only considered once across rules. */
	boolean reportOnce(A11yRule rule, String target, String detail) {
		var key = target + "|" + detail;
		if (seen.contains(key))
			return false;
		var added = report(rule, target, detail);
		if (added)
			seen.add(key);
		return added;
	}

	void reportUnusedExemptions(Set<A11yRule> ran) {
		for (var e : options.exemptions())
			if (ran.contains(e.rule()) && ! used.contains(e))
				lines.add("[EXEMPT] unused exemption " + e.rule() + " " + e.target() + " (reason: " + e.reason()
					+ "); nothing matches it, remove it");
	}

	void throwIfAny() {
		if (! lines.isEmpty())
			throw new AssertionError(String.join("\n", lines));
	}

	/** @return {@code slot:<id>} for slot templates, otherwise {@code card:<id>}. */
	String target(String templateId) {
		return (eq(kinds.get(templateId), "slot") ? "slot:" : "card:") + templateId;
	}

	A11yDom.El dom(String templateId) {
		return doms.computeIfAbsent(templateId, id -> A11yDom.parse(templates.get(id)));
	}

	/** @return The first element on the page whose {@code id} attribute is {@code id}, or null. */
	A11yDom.El elementById(String id) {
		if (pageIds == null) {
			pageIds = new HashMap<>();
			for (var e : A11yDom.parse(html).descendants()) {
				var v = e.attr("id");
				if (! blank(v))
					pageIds.putIfAbsent(v, e);
			}
		}
		return pageIds.get(id);
	}

	boolean idExists(String id) {
		return elementById(id) != null;
	}

	/**
	 * The text an {@code aria-labelledby} list resolves to: for each referenced element its {@code aria-label} or its
	 * text, joined by spaces. Ids that match nothing contribute nothing.
	 *
	 * @param ids The space-separated id list.
	 * @return The resolved text, or an empty string.
	 */
	String labelledbyText(String ids) {
		var out = new StringBuilder();
		if (! blank(ids))
			for (var id : ids.trim().split("\\s+")) {
				var e = elementById(id);
				if (e == null)
					continue;
				var t = blank(e.attr("aria-label")) ? e.text() : e.attr("aria-label").trim();
				if (! t.isEmpty())
					out.append(out.isEmpty() ? "" : " ").append(t);
			}
		return out.toString();
	}

	/** @return Top-level cards the shell mounts (its {@code visibleWhen} rule matches the page facts), each followed depth-first by the cards it holds. */
	List<CardRef> visibleCards() {
		var facts = map(contract.get("facts"));
		var out = new ArrayList<CardRef>();
		for (var o : list(contract.get("cards")))
			if (cardVisible(map(o), facts))
				addCard(out, map(o));
		return out;
	}

	/**
	 * @return Ids of templates used only by cards the shell never mounts (hidden by {@code visibleWhen}, directly or through a
	 * 	hidden parent), excluding any template a mounted card or a header or banner slot also uses.
	 */
	Set<String> unmountedTemplates() {
		var all = new HashSet<String>();
		for (var ref : cards())
			all.add(ref.templateId());
		for (var ref : visibleCards())
			all.remove(ref.templateId());
		var slots = map(map(contract.get("header")).get("slots"));
		for (var v : slots.values())
			all.remove(str(v));
		return all;
	}

	/** Mirrors {@code cardVisible} in juneau-console.js: one rule object, or a list that must all match. */
	static boolean cardVisible(Map<String,Object> card, Map<String,Object> facts) {
		var w = card.get("visibleWhen");
		if (w == null)
			return true;
		for (var r : w instanceof List<?> l ? l : List.of(w))
			if (! ruleMatches(map(r), facts))
				return false;
		return true;
	}

	private static final Object MISSING = new Object();

	private static Object factAt(Map<String,Object> facts, String path) {
		Object cur = facts;
		for (var part : path.split("\\.", -1)) {
			if (! (cur instanceof Map<?,?> m) || ! m.containsKey(part))
				return MISSING;
			cur = m.get(part);
		}
		return cur;
	}

	private static boolean jsEq(Object a, Object b) {
		if (a instanceof Number x && b instanceof Number y)
			return x.doubleValue() == y.doubleValue();
		return eq(a, b);
	}

	private static boolean ruleMatches(Map<String,Object> rule, Map<String,Object> facts) {
		var actual = factAt(facts, str(rule.get("field")));
		var missing = actual == MISSING;
		var value = rule.get("value");
		return switch (str(rule.get("op"))) {
			case "eq" -> ! missing && jsEq(actual, value);
			case "ne" -> ! missing && ! jsEq(actual, value);
			case "present" -> ! missing && ! (actual == null || str(actual).isBlank());
			case "absent" -> missing || actual == null || str(actual).isBlank();
			case "in" -> ! missing && value instanceof List<?> l && l.stream().anyMatch(v -> jsEq(v, actual));
			case "contains" -> ! missing && actual instanceof List<?> l && l.stream().anyMatch(v -> jsEq(v, value));
			default -> false;
		};
	}

	/** @return Top-level cards in contract order, each followed depth-first by the cards it holds. */
	List<CardRef> cards() {
		var out = new ArrayList<CardRef>();
		for (var o : list(contract.get("cards")))
			addCard(out, map(o));
		return out;
	}

	private static void addCard(List<CardRef> out, Map<String,Object> card) {
		out.add(new CardRef(str(card.get("id")), card));
		for (var n : PageContractAssert.nestedCards(card))
			addCard(out, n);
	}

	// ---------------------------------------------------------------------------------------------------------------
	// Untyped contract helpers
	// ---------------------------------------------------------------------------------------------------------------

	static Map<String,Object> map(Object o) {
		return o instanceof Map<?,?> m ? (Map<String,Object>)m : Map.of();
	}

	static List<Object> list(Object o) {
		return o instanceof List<?> l ? (List<Object>)l : List.of();
	}

	static String str(Object o) {
		return o == null ? "" : String.valueOf(o);
	}

	static boolean blank(String s) {
		return s == null || s.isBlank();
	}

	/** JavaScript truthiness: an empty object or array is truthy, an empty string, zero, false and null are not. */
	static boolean jsTruthy(Object o) {
		if (o == null)
			return false;
		if (o instanceof Boolean b)
			return b;
		if (o instanceof String s)
			return ! s.isEmpty();
		if (o instanceof Number n)
			return n.doubleValue() != 0;
		return true;
	}
}
