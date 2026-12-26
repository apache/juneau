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
 * CONTROL_NAME: every interactive control in every template (native controls, {@code summary}, {@code contenteditable}
 * regions and ARIA widget roles) has an accessible name, a focusable element ({@code tabindex >= 0}) is a control or carries
 * a role, and the contract's logo, page title
 * and actions resolve to a non-empty label.
 */
@SuppressWarnings({
	"java:S3776" // Branching is inherent to the accessibility rule checks
})
final class A11yControlRule {

	static final Set<String> ROLES = Set.of("button", "link", "checkbox", "radio", "switch", "tab", "menuitem", "combobox", "textbox", "slider", "spinbutton",
		"option", "menuitemcheckbox", "menuitemradio", "searchbox", "treeitem", "scrollbar");
	private static final Set<String> NATIVE_FOCUS = Set.of("a", "iframe", "object", "embed", "video", "audio", "details", "area");
	private static final Set<String> NO_ROLE = Set.of("presentation", "none", "generic");

	private A11yControlRule() {}

	static void run(A11yContext c) {
		for (var id : c.templates.keySet()) {
			var root = c.dom(id);
			for (var e : root.descendants()) {
				if (e.hidden())
					continue;
				if (isControl(e)) {
					var problem = A11yNames.problem(e, root, c);
					if (problem != null)
						c.report(A11yRule.CONTROL_NAME, c.target(id), "template:" + e.snippet() + " " + problem);
				} else if (focusableWithoutRole(e)) {
					c.report(A11yRule.CONTROL_NAME, c.target(id), "template:" + e.snippet() + " is focusable (tabindex) but has no widget role; use a button or link, add a role such as button, or remove tabindex");
				}
			}
		}
		logo(c);
		if (blank(str(c.contract.get("title"))))
			c.reportOnce(A11yRule.CONTROL_NAME, "path:title", A11yContext.PAGE_TITLE_DETAIL);
		actions(c);
	}

	static boolean isControl(A11yDom.El e) {
		var role = e.role();
		if (role != null && ROLES.contains(role))
			return true;
		if (editable(e))
			return true;
		return switch (e.tag) {
			case "button", "select", "textarea", "summary" -> true;
			case "a" -> e.has("href");
			case "input" -> ! eqic(e.attr("type"), "hidden");
			default -> false;
		};
	}

	// contenteditable="" and "true" (and "plaintext-only") make a region editable; "false" does not.
	private static boolean editable(A11yDom.El e) {
		var v = e.attr("contenteditable");
		return v != null && ! eqic(v.trim(), "false");
	}

	// tabindex >= 0 on an element that is neither a native control nor carrying a role puts an unnamed, role-less stop in the tab order.
	private static boolean focusableWithoutRole(A11yDom.El e) {
		var t = e.attr("tabindex");
		if (t == null)
			return false;
		int n;
		try {
			n = Integer.parseInt(t.trim());
		} catch (NumberFormatException x) {
			return false;
		}
		if (NATIVE_FOCUS.contains(e.tag))
			return false;
		var role = e.role();
		return n >= 0 && (role == null || NO_ROLE.contains(role));
	}

	private static void logo(A11yContext c) {
		var header = map(c.contract.get("header"));
		var logo = header.get("logo");
		if (logo == null)
			return;
		var alt = str(map(logo).get("alt"));
		if (blank(alt) && blank(str(header.get("title"))))
			c.report(A11yRule.CONTROL_NAME, "path:header.logo", "logo has no accessible name; set logo.alt or header.title");
	}

	private static void actions(A11yContext c) {
		for (var ref : c.cards()) {
			var base = "path:/cards/" + ref.id();
			var card = ref.card();
			var actions = list(card.get("actions"));
			for (var i = 0; i < actions.size(); i++)
				action(c, actions.get(i), base + "/actions[" + i + "]");
			var topic = list(card.get("topicActions"));
			for (var i = 0; i < topic.size(); i++)
				action(c, map(topic.get(i)).get("action"), base + "/topicActions[" + i + "]/action");
			action(c, map(card.get("onClick")).get("action"), base + "/onClick/action");
			var rows = list(map(card.get("table")).get("rowActions"));
			for (var i = 0; i < rows.size(); i++)
				action(c, rows.get(i), base + "/table/rowActions[" + i + "]");
		}
	}

	// An action is an object with label/id (client label is label || id) or, for onClick/topicActions, a bare id string.
	private static void action(A11yContext c, Object a, String target) {
		if (a == null)
			return;
		var label = a instanceof Map<?,?> ? str(map(a).get("label")) : "";
		var id = str(a instanceof Map<?,?> ? map(a).get("id") : a);
		if (blank(label) && blank(id))
			c.report(A11yRule.CONTROL_NAME, target, "action has neither label nor id, so its control has no accessible name; set label (or id)");
	}
}
