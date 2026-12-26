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
import java.util.regex.*;

/**
 * Tolerant HTML tree parser for template bodies: comments, doctype, void elements, raw {@code script}/{@code style},
 * quoted attributes, entities and unclosed tags. It is not a full HTML5 parser; it only has to answer the questions the
 * accessibility rules ask.
 */
final class A11yDom {

	@SuppressWarnings({
		"java:S5843", // Markup tokenizer: one pattern keeps comment, doctype, close tag and open tag alternatives readable together.
		"java:S5998", // Quoted-attribute alternation is bounded by the fixture size; the page markup is small test input.
		"java:S8786" // Alternatives are mutually exclusive on their first character, so backtracking stays bounded.
	})
	private static final Pattern TOKEN = Pattern.compile(
		"<!--.*?-->|<![A-Za-z][^>]*>|</([A-Za-z][A-Za-z0-9-]*)\\s*>|<([A-Za-z][A-Za-z0-9-]*)((?:\"[^\"]*\"|'[^']*'|[^'\">])*)>",
		Pattern.DOTALL);
	@SuppressWarnings("java:S5843") // Attribute grammar (quoted, single-quoted, bare, valueless) reads best as one pattern.
	private static final Pattern ATTR = Pattern.compile(
		"([A-Za-z_:][-A-Za-z0-9_:.]*)(?:\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)'|([^\\s\"'>]+)))?");
	private static final Pattern NUMERIC = Pattern.compile("&#(x?)([0-9a-fA-F]+);");
	private static final Set<String> VOID = Set.of("area", "base", "br", "col", "embed", "hr", "img", "input", "link", "meta", "source", "track", "wbr");
	private static final Set<String> RAW = Set.of("script", "style");
	private static final int SNIPPET_MAX = 80;

	private A11yDom() {}

	/** One element (or the synthetic {@code #root}). {@code kids} holds {@link El} and {@link String} entries in order. */
	static final class El {
		final String tag;
		final String src;
		final Map<String,String> attrs = new LinkedHashMap<>();
		final List<Object> kids = new ArrayList<>();
		El parent;

		El(String tag, String src) {
			this.tag = tag;
			this.src = src;
		}

		String attr(String name) {
			return attrs.get(name);
		}

		boolean has(String name) {
			return attrs.containsKey(name);
		}

		/** @return The first token of {@code role}, lower-cased, or null. */
		String role() {
			var r = attrs.get("role");
			return r == null || r.isBlank() ? null : lcr(r.trim().split("\\s+")[0]);
		}

		/** @return Every descendant element in document order. */
		List<El> descendants() {
			var out = new ArrayList<El>();
			gather(this, out);
			return out;
		}

		private static void gather(El e, List<El> out) {
			for (var k : e.kids)
				if (k instanceof El c) {
					out.add(c);
					gather(c, out);
				}
		}

		/** @return True if this element or an ancestor has {@code hidden} or {@code aria-hidden="true"}. */
		boolean hidden() {
			for (var e = this; e != null; e = e.parent)
				if (e.attrs.containsKey("hidden") || eq(e.attrs.get("aria-hidden"), "true"))
					return true;
			return false;
		}

		/** @return Visible text with whitespace collapsed (hidden subtrees skipped; img alt and svg title included). */
		String text() {
			return text(Set.of());
		}

		/**
		 * As {@link #text()} but skipping the given tag names (used to read a label without its control).
		 *
		 * @param excludeTags Lower-case tag names to skip.
		 * @return The collapsed text.
		 */
		String text(Set<String> excludeTags) {
			var sb = new StringBuilder();
			collect(this, sb, excludeTags);
			return sb.toString().replaceAll("\\s+", " ").trim();
		}

		private static void collect(El e, StringBuilder sb, Set<String> exclude) {
			for (var k : e.kids) {
				if (k instanceof String s)
					sb.append(s);
				else
					collectChild((El)k, sb, exclude);
			}
		}

		private static void collectChild(El c, StringBuilder sb, Set<String> exclude) {
			if (RAW.contains(c.tag) || exclude.contains(c.tag) || c.attrs.containsKey("hidden") || eq(c.attrs.get("aria-hidden"), "true"))
				return;
			if (eq(c.tag, "img")) {
				var alt = c.attrs.get("alt");
				if (alt != null)
					sb.append(' ').append(alt).append(' ');
				return;
			}
			sb.append(' ');
			collect(c, sb, exclude);
			sb.append(' ');
		}

		/** @return The opening tag text, truncated to 80 characters with a trailing {@code ...}. */
		String snippet() {
			return src.length() <= SNIPPET_MAX ? src : src.substring(0, SNIPPET_MAX - 3) + "...";
		}
	}

	/**
	 * Parses a fragment.
	 *
	 * @param html The markup (null is treated as empty).
	 * @return A synthetic {@code #root} element holding the fragment.
	 */
	@SuppressWarnings("java:S3776") // One tokenizer loop; splitting it would scatter the cursor state across helpers.
	static El parse(String html) {
		var src = html == null ? "" : html;
		var root = new El("#root", "");
		var cur = root;
		var m = TOKEN.matcher(src);
		var pos = 0;
		while (m.find(pos)) {
			if (m.start() > pos)
				cur.kids.add(decode(src.substring(pos, m.start())));
			pos = m.end();
			var close = m.group(1);
			var open = m.group(2);
			if (close != null) {
				cur = closeTo(cur, lcr(close));
			} else if (open != null) {
				var tag = lcr(open);
				var attrText = m.group(3);
				var el = new El(tag, m.group());
				parseAttrs(attrText, el.attrs);
				el.parent = cur;
				cur.kids.add(el);
				if (RAW.contains(tag)) {
					var end = indexOfIgnoreCase(src, "</" + tag, pos);
					if (end < 0)
						end = src.length();
					el.kids.add(src.substring(pos, end));
					pos = end;
				} else if (! VOID.contains(tag) && ! attrText.endsWith("/")) {
					cur = el;
				}
			}
		}
		if (pos < src.length())
			cur.kids.add(decode(src.substring(pos)));
		return root;
	}

	private static El closeTo(El cur, String tag) {
		for (var n = cur; n != null; n = n.parent) {
			var up = n.parent;
			if (up == null)
				break;
			if (eq(n.tag, tag))
				return up;
		}
		return cur;
	}

	private static int indexOfIgnoreCase(String s, String needle, int from) {
		var m = Pattern.compile(Pattern.quote(needle), Pattern.CASE_INSENSITIVE).matcher(s);
		return m.find(from) ? m.start() : -1;
	}

	private static String firstNonNull(String a, String b, String c) {
		if (a != null)
			return a;
		return b != null ? b : c;
	}

	private static void parseAttrs(String text, Map<String,String> out) {
		var m = ATTR.matcher(text);
		while (m.find()) {
			var v = firstNonNull(m.group(2), m.group(3), m.group(4));
			out.putIfAbsent(lcr(m.group(1)), v == null ? "" : decode(v));
		}
	}

	/**
	 * Parses the attributes of a start tag's attribute text.
	 *
	 * @param text The text between the tag name and the closing {@code >}.
	 * @return The attributes by lower-case name, decoded.
	 */
	static Map<String,String> attrs(String text) {
		var out = new LinkedHashMap<String,String>();
		parseAttrs(text, out);
		return out;
	}

	private static String decode(String s) {
		if (s.indexOf('&') < 0)
			return s;
		var r = s.replace("&nbsp;", " ").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&#39;", "'").replace("&apos;", "'");
		var m = NUMERIC.matcher(r);
		var sb = new StringBuilder();
		while (m.find())
			m.appendReplacement(sb, Matcher.quoteReplacement(codePoint(m.group(2), m.group(1).isEmpty() ? 10 : 16)));
		m.appendTail(sb);
		return sb.toString().replace("&amp;", "&");
	}

	// A reference that is malformed, out of range, zero or a surrogate becomes U+FFFD instead of failing the parse.
	private static String codePoint(String digits, int radix) {
		try {
			var cp = Integer.parseInt(digits, radix);
			if (cp == 0 || cp > Character.MAX_CODE_POINT || (cp >= Character.MIN_SURROGATE && cp <= Character.MAX_SURROGATE))
				return "\uFFFD";
			return new String(Character.toChars(cp));
		} catch (NumberFormatException e) {
			return "\uFFFD";
		}
	}
}
