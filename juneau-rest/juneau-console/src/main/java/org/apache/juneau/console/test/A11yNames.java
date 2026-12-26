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
 * Accessible-name rules shared by CONTROL_NAME and TEXT_ALTERNATIVE. A {@code title} attribute is deliberately not a name source.
 */
final class A11yNames {

	static final String NO_NAME = "has no accessible name; add text, aria-label or aria-labelledby";
	private static final Set<String> CONTROL_TAGS_IN_LABEL = Set.of("input", "select", "textarea", "option");

	private A11yNames() {}

	/**
	 * Checks one element's name.
	 *
	 * @param e The element.
	 * @param root The template root (for {@code label[for]}).
	 * @param c The run context (for page-wide id lookup).
	 * @return Null when the element is named, otherwise the problem text (the part after {@code template:<snippet> }).
	 */
	@SuppressWarnings("java:S3776") // Accessible-name computation follows the spec order step by step; one method keeps that order visible.
	static String problem(A11yDom.El e, A11yDom.El root, A11yContext c) {
		var lb = e.attr("aria-labelledby");
		if (! blank(lb)) {
			for (var id : lb.trim().split("\\s+"))
				if (! c.idExists(id))
					return "aria-labelledby references missing id '" + id + "'; reference an id that exists on the page";
			return blank(c.labelledbyText(lb)) ? "aria-labelledby references only elements with no text; reference an element that has text or aria-label" : null;
		}
		if (! blank(e.attr("aria-label")))
			return null;
		var type = ein(lcr(e.attr("type")));
		switch (e.tag) {
			case "input" -> {
				if (eq(type, "image"))
					return blank(e.attr("alt")) ? NO_NAME + " (add alt)" : null;
				if (eq(type, "submit") || eq(type, "reset"))
					return null;
				if (eq(type, "button"))
					return blank(e.attr("value")) ? NO_NAME + " (add value)" : null;
				return labelled(e, root) ? null : NO_NAME + " (add a <label for> or wrapping <label>)";
			}
			case "select", "textarea" -> {
				return labelled(e, root) ? null : NO_NAME + " (add a <label for> or wrapping <label>)";
			}
			default -> {
				return ! blank(e.text()) || labelled(e, root) ? null : NO_NAME;
			}
		}
	}

	/** True if a {@code label[for=id]} in the template, or a wrapping label, has text besides the control itself. */
	static boolean labelled(A11yDom.El e, A11yDom.El root) {
		var id = e.attr("id");
		if (! blank(id))
			for (var l : root.descendants())
				if (eq(l.tag, "label") && eq(l.attr("for"), id) && ! blank(l.text(CONTROL_TAGS_IN_LABEL)))
					return true;
		for (var p = e.parent; p != null; p = p.parent)
			if (eq(p.tag, "label") && ! blank(p.text(CONTROL_TAGS_IN_LABEL)))
				return true;
		return false;
	}
}
