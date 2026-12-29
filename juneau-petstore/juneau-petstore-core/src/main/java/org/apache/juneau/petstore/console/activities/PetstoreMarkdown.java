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
package org.apache.juneau.petstore.console.activities;

import org.apache.juneau.console.views.markdown.*;

/**
 * Renders the body of a note, call, email, meeting or task to safe HTML for the timeline.
 *
 * <p>
 * Uses the restricted notes profile of the Markdown renderer: paragraphs, lists, emphasis, links and code spans, with raw
 * HTML escaped.  The Markdown module is an optional dependency; when it is not on the classpath (or the renderer cannot
 * be loaded, or the body is over its length cap) the text is escaped and its line breaks are kept, so the body still reads correctly.
 *
 * <h2 class='section'>Example:</h2>
 * <p class='bjava'>
 * 	String <jv>html</jv> = PetstoreMarkdown.<jsm>toHtml</jsm>(<js>"Called **Dana**"</js>);
 * </p>
 */
public final class PetstoreMarkdown {

	/** Loads the renderer on first use, so a missing Markdown module surfaces as a catchable link error. */
	private static final class Holder {
		static final MarkdownRenderer RENDERER = new CommonmarkMarkdownRenderer(MarkdownProfile.NOTES);
	}

	private PetstoreMarkdown() {}

	/**
	 * Renders a note body.
	 *
	 * @param text The body text.  Can be <jk>null</jk>.
	 * @return The HTML, or <jk>null</jk> for a blank body.
	 */
	public static String toHtml(String text) {
		if (text == null || text.isBlank())
			return null;
		try {
			return Holder.RENDERER.toHtml(text);
		} catch (@SuppressWarnings("unused") LinkageError | IllegalArgumentException e) {
			return plain(text);
		}
	}

	/**
	 * Escapes text and keeps its line breaks.  The rendering used when the Markdown module is absent.
	 *
	 * @param text The body text.  Can be <jk>null</jk>.
	 * @return The HTML, or <jk>null</jk> for a blank body.
	 */
	public static String plain(String text) {
		if (text == null || text.isBlank())
			return null;
		var sb = new StringBuilder("<p>");
		for (var i = 0; i < text.length(); i++) {
			var c = text.charAt(i);
			switch (c) {
				case '<' -> sb.append("&lt;");
				case '>' -> sb.append("&gt;");
				case '&' -> sb.append("&amp;");
				case '"' -> sb.append("&quot;");
				case '\'' -> sb.append("&#39;");
				case '\r' -> { /* dropped; the \n carries the break */ }
				case '\n' -> sb.append("<br>");
				default -> sb.append(c);
			}
		}
		return sb.append("</p>").toString();
	}
}
