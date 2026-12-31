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

import java.util.*;
import java.util.regex.*;

/**
 * Test-only syntactic scanner that classifies every English-looking string literal in a shipped JavaScript file.
 *
 * <p>
 * The classification is purely syntactic (no wording heuristics), so rewording a literal cannot dodge it:
 * <ul>
 * 	<li>{@link Group#SINK}: the literal reaches a user-visible sink (a text/title/placeholder assignment, an
 * 		accessible-name attribute, a {@code createTextNode}/{@code announce}/{@code confirm} argument, a label-like
 * 		object property, or attribute/text content inside an HTML string), directly or through a {@code const}/{@code let}/
 * 		{@code var} binding that is used in such a position.
 * 	<li>{@link Group#DEVELOPER}: the literal is an argument of {@code throw new Error(..)}, {@code console.*(..)} or
 * 		{@code fail(..)}, directly or through a bound constant.
 * 	<li>{@link Group#PROSE}: any other multi-word literal that is not a selector, class list, URL or similar token.
 * </ul>
 * A literal inside a {@code t(..)} or {@code tn(..)} call (id, fallback or parameters) is never counted.
 * Comments and regular-expression literals are skipped.
 */
final class StringLiteralScanner {

	private StringLiteralScanner() { /* static utility */ }

	/** The three counted groups. */
	enum Group { SINK, DEVELOPER, PROSE }

	/** One counted literal. */
	record Hit(Group group, int line, String literal) {}

	private enum Kind { STR, TPL, ID, NUM, PUNCT, REGEX }

	private record Tok(Kind kind, String text, int line) {}

	private static final Set<String> SINK_PROPS = Set.of("textContent", "innerText", "title", "placeholder", "ariaLabel", "alt");

	private static final Set<String> EXCLUDE_PROPS = Set.of("className", "href", "src", "id", "type", "htmlFor", "rel", "target", "action", "method", "role", "name");

	private static final Set<String> SINK_KEYS = Set.of("label", "title", "text", "description", "placeholder", "emptyText", "ariaLabel", "tooltip", "message", "summary");

	private static final Set<String> EXCLUDE_KEYS = Set.of("className", "class", "cls", "selector", "href", "src", "url", "css", "icon", "role");

	private static final Set<String> SINK_CALLS = Set.of("createTextNode", "announce", "confirm", "alert", "prompt");

	private static final Set<String> EXCLUDE_CALLS = Set.of(
		"querySelector", "querySelectorAll", "matches", "closest", "getAttribute", "hasAttribute", "removeAttribute",
		"addEventListener", "removeEventListener", "fetch", "open", "RegExp", "getElementById", "createElement",
		"createElementNS", "dispatchEvent", "CustomEvent", "getElementsByClassName", "getElementsByTagName");

	private static final Set<String> CONSOLE_METHODS = Set.of("log", "warn", "error", "info", "debug");

	private static final Set<String> CLASSLIST_METHODS = Set.of("add", "remove", "toggle", "contains", "replace");

	private static final Set<String> ARIA_ATTRS = Set.of("aria-label", "aria-description", "aria-roledescription", "title", "placeholder", "alt");

	private static final Set<String> NOT_CALLS = Set.of("if", "for", "while", "switch", "catch", "function", "return", "typeof", "void", "delete", "in", "of", "case", "else", "do", "throw", "new", "await", "yield");

	private static final Set<String> REGEX_AFTER_WORD = Set.of("return", "typeof", "case", "in", "of", "delete", "void", "throw", "new", "else", "do", "yield", "await");

	private static final String[] OPERATORS = {
		">>>=", "===", "!==", "...", "**=", "<<=", ">>=", ">>>", "&&=", "||=", "??=", "=>", "==", "!=", "<=", ">=", "&&", "||", "??",
		"?.", "++", "--", "+=", "-=", "*=", "/=", "%=", "&=", "|=", "^=", "<<", ">>", "**"};

	private static final Pattern HTML_ATTR = Pattern.compile("(?:aria-label|aria-description|aria-roledescription|title|placeholder|alt)=\"([^\"]*+)\"");

	private static final Pattern HTML_TEXT = Pattern.compile(">([^<>\\u0000]*+)<");

	private static final Pattern LETTERS = Pattern.compile("[A-Za-z]{2,}");

	private static final Pattern ERROR_CODE = Pattern.compile("E-[A-Z]++-\\d++.*+");

	private static final Pattern CLASSISH_MARK = Pattern.compile("[-_.#\\[:]");

	private static final Pattern CLASSISH_WORD = Pattern.compile("[.#\\[>*~+:]?+[a-z][\\w\\-]*+(\\[[^\\]]*+\\])?+,?+");

	// ---------------------------------------------------------------------------------------------------------------
	// Lexer
	// ---------------------------------------------------------------------------------------------------------------

	private static final class Lexer {
		private final String s;
		private int pos;
		private int line = 1;
		private final List<Tok> out = new ArrayList<>();

		Lexer(String s) { this.s = s; }

		List<Tok> lex() {
			lexUntil(false);
			return out;
		}

		private Tok prev() {
			return out.isEmpty() ? null : out.get(out.size() - 1);
		}

		private boolean regexAllowed() {
			var p = prev();
			if (p == null)
				return true;
			return switch (p.kind()) {
				case PUNCT -> ! (p.text().equals(")") || p.text().equals("]"));
				case ID -> REGEX_AFTER_WORD.contains(p.text());
				default -> false;
			};
		}

		/** Lexes until end of input, or (when in a template expression) the unmatched closing brace. */
		private void lexUntil(boolean inTemplateExpr) {
			var depth = 0;
			while (pos < s.length()) {
				var c = s.charAt(pos);
				if (c == '\n') { line++; pos++; continue; }
				if (Character.isWhitespace(c)) { pos++; continue; }
				if (c == '/' && pos + 1 < s.length() && s.charAt(pos + 1) == '/') {
					while (pos < s.length() && s.charAt(pos) != '\n') pos++;
					continue;
				}
				if (c == '/' && pos + 1 < s.length() && s.charAt(pos + 1) == '*') {
					var end = s.indexOf("*/", pos + 2);
					end = end < 0 ? s.length() : end + 2;
					for (var i = pos; i < end; i++) if (s.charAt(i) == '\n') line++;
					pos = end;
					continue;
				}
				if (c == '"' || c == '\'') { lexString(c); continue; }
				if (c == '`') { lexTemplate(); continue; }
				if (c == '/' && regexAllowed()) { lexRegex(); continue; }
				if (Character.isLetter(c) || c == '_' || c == '$') {
					var st = pos;
					while (pos < s.length() && (Character.isLetterOrDigit(s.charAt(pos)) || s.charAt(pos) == '_' || s.charAt(pos) == '$')) pos++;
					out.add(new Tok(Kind.ID, s.substring(st, pos), line));
					continue;
				}
				if (Character.isDigit(c)) {
					var st = pos;
					while (pos < s.length() && (Character.isLetterOrDigit(s.charAt(pos)) || s.charAt(pos) == '.' || s.charAt(pos) == '_')) pos++;
					out.add(new Tok(Kind.NUM, s.substring(st, pos), line));
					continue;
				}
				if (inTemplateExpr) {
					if (c == '{') depth++;
					if (c == '}') {
						if (depth == 0) { pos++; return; }
						depth--;
					}
				}
				String op = null;
				for (var o : OPERATORS)
					if (s.startsWith(o, pos)) { op = o; break; }
				if (op == null) op = String.valueOf(c);
				out.add(new Tok(Kind.PUNCT, op, line));
				pos += op.length();
			}
		}

		private void lexString(char quote) {
			var startLine = line;
			var sb = new StringBuilder();
			pos++;
			while (pos < s.length()) {
				var c = s.charAt(pos);
				if (c == '\\' && pos + 1 < s.length()) {
					var n = s.charAt(pos + 1);
					if (n == '\n') line++;
					sb.append(n == 'n' ? '\n' : n == 't' ? '\t' : n);
					pos += 2;
					continue;
				}
				if (c == quote) { pos++; break; }
				if (c == '\n') break;
				sb.append(c);
				pos++;
			}
			out.add(new Tok(Kind.STR, sb.toString(), startLine));
		}

		private void lexTemplate() {
			var startLine = line;
			var sb = new StringBuilder();
			var exprs = new ArrayList<Lexer>();
			pos++;
			while (pos < s.length()) {
				var c = s.charAt(pos);
				if (c == '\\' && pos + 1 < s.length()) {
					sb.append(s.charAt(pos + 1));
					pos += 2;
					continue;
				}
				if (c == '`') { pos++; break; }
				if (c == '$' && pos + 1 < s.length() && s.charAt(pos + 1) == '{') {
					pos += 2;
					var sub = new Lexer(s);
					sub.pos = pos;
					sub.line = line;
					sub.lexUntil(true);
					pos = sub.pos;
					line = sub.line;
					sb.append('\u0000');
					exprs.add(sub);
					continue;
				}
				if (c == '\n') line++;
				sb.append(c);
				pos++;
			}
			out.add(new Tok(Kind.TPL, sb.toString(), startLine));
			for (var e : exprs) {
				out.add(new Tok(Kind.PUNCT, "(", startLine));
				out.addAll(e.out);
				out.add(new Tok(Kind.PUNCT, ")", line));
			}
		}

		private void lexRegex() {
			var inClass = false;
			pos++;
			while (pos < s.length()) {
				var c = s.charAt(pos);
				if (c == '\\') { pos += 2; continue; }
				if (c == '\n') break;
				if (c == '[') inClass = true;
				else if (c == ']') inClass = false;
				else if (c == '/' && ! inClass) { pos++; break; }
				pos++;
			}
			while (pos < s.length() && Character.isLetter(s.charAt(pos))) pos++;
			out.add(new Tok(Kind.REGEX, "", line));
		}
	}

	// ---------------------------------------------------------------------------------------------------------------
	// Analysis
	// ---------------------------------------------------------------------------------------------------------------

	private enum FrameKind { BLOCK, OBJ, CALL, GROUP, ARR }

	private static final class Binding {
		final String name;
		final List<Tok> literals = new ArrayList<>();
		Group group;
		Binding(String name) { this.name = name; }
	}

	private static final class Frame {
		final FrameKind kind;
		String callee;
		boolean member;
		String receiver;
		String arg0;
		int argIndex;
		String key;
		boolean assignSink;
		boolean exclude;
		boolean inDecl;
		Binding binding;
		Frame(FrameKind kind) { this.kind = kind; }
	}

	private enum Ctx { NONE, EXCLUDE, CATALOG, SINK, DEV, BOUND }

	private record Decision(Ctx ctx, Binding binding) {
		static final Decision NONE = new Decision(Ctx.NONE, null);
	}

	/**
	 * Scans one JavaScript source.
	 *
	 * @param source The file text.
	 * @return The counted literals in source order (bound constants are reported at each literal's own line).
	 */
	static List<Hit> scan(String source) {
		var toks = new Lexer(source).lex();
		var hits = new ArrayList<Hit>();
		var bindings = new ArrayList<Binding>();
		var usages = new ArrayList<Object[]>();   // pairs of binding name and Group
		var pendingProse = new ArrayList<Object[]>();   // pairs of Binding and Tok: literals bound to a constant (resolved at the end)
		var stack = new ArrayList<Frame>();
		stack.add(new Frame(FrameKind.BLOCK));

		for (var i = 0; i < toks.size(); i++) {
			var t = toks.get(i);
			var top = stack.get(stack.size() - 1);
			var prev = i > 0 ? toks.get(i - 1) : null;
			var next = i + 1 < toks.size() ? toks.get(i + 1) : null;

			switch (t.kind()) {
				case PUNCT -> {
					switch (t.text()) {
						case "(" -> {
							var f = new Frame(prev != null && prev.kind() == Kind.ID && ! NOT_CALLS.contains(prev.text()) ? FrameKind.CALL : FrameKind.GROUP);
							if (f.kind == FrameKind.CALL) {
								f.callee = prev.text();
								var before = i >= 2 ? toks.get(i - 2) : null;
								f.member = before != null && before.kind() == Kind.PUNCT && (before.text().equals(".") || before.text().equals("?."));
								if (f.member && i >= 3 && toks.get(i - 3).kind() == Kind.ID)
									f.receiver = toks.get(i - 3).text();
							}
							stack.add(f);
						}
						case "[" -> stack.add(new Frame(FrameKind.ARR));
						case "{" -> {
							var obj = prev != null && (prev.kind() == Kind.PUNCT && Set.of("(", ",", ":", "=", "[", "?", "||", "&&", "??", "+=").contains(prev.text()) || prev.kind() == Kind.ID && prev.text().equals("return"));
							stack.add(new Frame(obj ? FrameKind.OBJ : FrameKind.BLOCK));
						}
						case ")", "]", "}" -> {
							if (stack.size() > 1) stack.remove(stack.size() - 1);
						}
						case "," -> {
							top.argIndex++;
							if (top.kind == FrameKind.OBJ) top.key = null;
						}
						case ";" -> {
							top.assignSink = false;
							top.exclude = false;
							top.inDecl = false;
							top.binding = null;
						}
						case "=", "+=" -> {
							if (prev != null && prev.kind() == Kind.ID) {
								var before = i >= 2 ? toks.get(i - 2) : null;
								var viaDot = before != null && before.kind() == Kind.PUNCT && before.text().equals(".");
								if (viaDot && SINK_PROPS.contains(prev.text())) top.assignSink = true;
								else if (viaDot && EXCLUDE_PROPS.contains(prev.text())) top.exclude = true;
								else if (! viaDot && t.text().equals("=") && before != null && (before.kind() == Kind.ID && Set.of("const", "let", "var").contains(before.text()) || before.kind() == Kind.PUNCT && before.text().equals(",") && top.inDecl)) {
									var b = new Binding(prev.text());
									bindings.add(b);
									top.binding = b;
								}
							}
						}
						default -> { /* other punctuation is not tracked */ }
					}
				}
				case ID -> {
					if (Set.of("const", "let", "var").contains(t.text())) top.inDecl = true;
					if (top.kind == FrameKind.OBJ && next != null && next.text().equals(":") && next.kind() == Kind.PUNCT && prev != null && (prev.text().equals("{") || prev.text().equals(",")) && prev.kind() == Kind.PUNCT)
						top.key = t.text();
					else if (! (prev != null && prev.kind() == Kind.PUNCT && prev.text().equals(".")) && ! (next != null && next.kind() == Kind.PUNCT && next.text().equals("=") && prev != null && prev.kind() == Kind.ID && Set.of("const", "let", "var").contains(prev.text()))) {
						var d = decide(stack);
						if (d.ctx() == Ctx.SINK) usages.add(new Object[] {t.text(), Group.SINK});
						else if (d.ctx() == Ctx.DEV) usages.add(new Object[] {t.text(), Group.DEVELOPER});
					}
				}
				case STR, TPL -> {
					if (t.kind() == Kind.STR && top.kind == FrameKind.OBJ && next != null && next.kind() == Kind.PUNCT && next.text().equals(":") && prev != null && prev.kind() == Kind.PUNCT && (prev.text().equals("{") || prev.text().equals(","))) {
						top.key = t.text();
						break;
					}
					if (t.kind() == Kind.STR && top.kind == FrameKind.CALL && top.argIndex == 0 && top.arg0 == null)
						top.arg0 = t.text();
					classifyLiteral(t, stack, hits, pendingProse);
				}
				default -> { /* other token kinds are not tracked */ }
			}
		}

		for (var u : usages) {
			for (var b : bindings) {
				if (b.name.equals(u[0]) && (b.group == null || b.group == Group.DEVELOPER && u[1] == Group.SINK))
					b.group = (Group)u[1];
			}
		}
		for (var p : pendingProse) {
			var b = (Binding)p[0];
			var t = (Tok)p[1];
			if (b.group != null) {
				if (LETTERS.matcher(t.text()).find() && ! (b.group == Group.DEVELOPER && ERROR_CODE.matcher(t.text()).matches()))
					hits.add(new Hit(b.group, t.line(), t.text()));
			} else if (isProse(t.text())) {
				hits.add(new Hit(Group.PROSE, t.line(), t.text()));
			}
		}
		hits.sort(Comparator.comparingInt(Hit::line));
		return hits;
	}

	private static void classifyLiteral(Tok t, List<Frame> stack, List<Hit> hits, List<Object[]> pendingProse) {
		var text = t.text();
		if (text.equals("use strict"))
			return;
		var d = decide(stack);
		if (d.ctx() == Ctx.CATALOG || d.ctx() == Ctx.EXCLUDE)
			return;
		var htmlHits = 0;
		if (text.indexOf('<') >= 0) {
			for (var m = HTML_ATTR.matcher(text); m.find();)
				if (LETTERS.matcher(m.group(1)).find()) { hits.add(new Hit(Group.SINK, t.line(), m.group(1))); htmlHits++; }
			if (text.indexOf('>') >= 0)
				for (var m = HTML_TEXT.matcher(text); m.find();)
					if (LETTERS.matcher(m.group(1)).find()) { hits.add(new Hit(Group.SINK, t.line(), m.group(1))); htmlHits++; }
			if (htmlHits > 0 || text.startsWith("<"))
				return;
		}
		switch (d.ctx()) {
			case SINK -> { if (LETTERS.matcher(text).find()) hits.add(new Hit(Group.SINK, t.line(), text)); }
			case DEV -> { if (LETTERS.matcher(text).find() && ! ERROR_CODE.matcher(text).matches()) hits.add(new Hit(Group.DEVELOPER, t.line(), text)); }
			case BOUND -> pendingProse.add(new Object[] {d.binding(), t});
			default -> { if (isProse(text)) hits.add(new Hit(Group.PROSE, t.line(), text)); }
		}
	}

	private static boolean isAsciiLetter(char c) {
		return c >= 'A' && c <= 'Z' || c >= 'a' && c <= 'z';
	}

	private static boolean isRegexSpace(char c) {
		return c == ' ' || c == '\t' || c == '\n' || c == '\u000B' || c == '\f' || c == '\r';
	}

	/**
	 * True when a word is followed, after whitespace, by another word, and at least one of the two has two or more letters.
	 *
	 * <p>
	 * A linear scan: it replaces a regular expression whose alternatives could backtrack over long runs.
	 */
	private static boolean hasTwoWords(String text) {
		var n = text.length();
		var i = 0;
		while (i < n) {
			if (! isAsciiLetter(text.charAt(i))) {
				i++;
				continue;
			}
			var runEnd = i;
			while (runEnd < n && isAsciiLetter(text.charAt(runEnd)))
				runEnd++;
			var next = runEnd;
			while (next < n && isRegexSpace(text.charAt(next)))
				next++;
			if (next > runEnd && next < n && isAsciiLetter(text.charAt(next))) {
				var nextEnd = next;
				while (nextEnd < n && isAsciiLetter(text.charAt(nextEnd)))
					nextEnd++;
				if (runEnd - i >= 2 || nextEnd - next >= 2)
					return true;
			}
			i = runEnd;
		}
		return false;
	}

	private static boolean isProse(String text) {
		if (! hasTwoWords(text) || text.startsWith("<"))
			return false;
		var classish = false;
		var all = true;
		for (var w : text.trim().split("\\s++")) {
			if (! CLASSISH_WORD.matcher(w).matches()) { all = false; break; }
			if (CLASSISH_MARK.matcher(w).find() || w.startsWith("juneau")) classish = true;
		}
		return ! (all && classish);
	}

	/** Walks the frames from innermost to outermost and returns the first decisive context. */
	private static Decision decide(List<Frame> stack) {
		for (var k = stack.size() - 1; k >= 0; k--) {
			var f = stack.get(k);
			if (f.kind == FrameKind.CALL) {
				var name = f.callee;
				if (! f.member && (name.equals("t") || name.equals("tn") || name.equals("subst")))
					return new Decision(Ctx.CATALOG, null);
				if (name.equals("fail") || name.endsWith("Error") || f.member && "console".equals(f.receiver) && CONSOLE_METHODS.contains(name))
					return new Decision(Ctx.DEV, null);
				if (SINK_CALLS.contains(name) || name.equals("insertAdjacentText") && f.argIndex == 1 || name.equals("setAttribute") && f.argIndex == 1 && f.arg0 != null && ARIA_ATTRS.contains(f.arg0))
					return new Decision(Ctx.SINK, null);
				if (EXCLUDE_CALLS.contains(name) || name.equals("setAttribute") || f.member && "classList".equals(f.receiver) && CLASSLIST_METHODS.contains(name))
					return new Decision(Ctx.EXCLUDE, null);
			} else if (f.kind == FrameKind.OBJ && f.key != null) {
				if (SINK_KEYS.contains(f.key)) return new Decision(Ctx.SINK, null);
				if (EXCLUDE_KEYS.contains(f.key)) return new Decision(Ctx.EXCLUDE, null);
			}
			if (f.assignSink) return new Decision(Ctx.SINK, null);
			if (f.exclude) return new Decision(Ctx.EXCLUDE, null);
			if (f.binding != null) return new Decision(Ctx.BOUND, f.binding);
		}
		return Decision.NONE;
	}
}
