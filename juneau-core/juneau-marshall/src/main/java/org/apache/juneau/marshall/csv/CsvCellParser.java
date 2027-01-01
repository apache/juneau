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
package org.apache.juneau.marshall.csv;

import static org.apache.juneau.commons.utils.Shorts.*;

import java.util.*;

import org.apache.juneau.marshall.parser.*;

/**
 * Parses CSV cell inline notation: {@code {key:val;key2:val2}} and {@code [val1;val2;val3]}.
 *
 * <p>
 * Grammar (CSV-specific, semicolon-separated):
 * <ul>
 *   <li>Object: {@code \{ (key ':' value (';' key ':' value)*)? \}}
 *   <li>Array: {@code \[ (value (';' value)*)? \]}
 *   <li>Values: object | array | quoted string | number | identifier | null
 * </ul>
 *
 * <h2 class='section'>Notes:</h2><ul>
 * 	<li class='note'>Reserved characters: {@code ; : \{ \} [ ] " \}
 * </ul>
 */
public final class CsvCellParser {

	private static final int DEFAULT_MAX_DEPTH = 500;

	private final String input;
	private final String nullMarker;
	private int pos;
	private final int length;
	private static final String DEPTH_EXCEEDED_PREFIX = "Maximum cell nesting depth";
	private static final String DEPTH_EXCEEDED_MSG = DEPTH_EXCEEDED_PREFIX + " exceeded ({0}).";

	private final int maxDepth;
	private int depth;

	private CsvCellParser(String input, String nullMarker, int maxDepth) {
		this.maxDepth = maxDepth;
		this.input = input != null ? input.trim() : "";
		this.nullMarker = or(nullMarker, "null");
		this.length = this.input.length();
	}

	/**
	 * Parses a cell value string into a Map, List, or scalar.
	 *
	 * @param cell The cell string (e.g. {@code {a:1;b:2}} or {@code [1;2;3]}).
	 * 	<br>Can be <jk>null</jk> (returns <jk>null</jk>).
	 * @param nullMarker The string that denotes null (e.g. {@code <NULL>} or {@code null}).
	 * 	<br>Can be <jk>null</jk> (defaults to {@code null}).
	 * @return Parsed object: Map, List, String, Number, Boolean, or null.
	 * @throws ParseException If the input is invalid.
	 */
	public static Object read(String cell, String nullMarker) throws ParseException {
		return read(cell, nullMarker, DEFAULT_MAX_DEPTH);
	}

	/**
	 * Parses a cell value string with an explicit nesting limit.
	 *
	 * @param cell The cell string.
	 * 	<br>Can be <jk>null</jk> (returns <jk>null</jk>).
	 * @param nullMarker The string that denotes null.
	 * 	<br>Can be <jk>null</jk> (defaults to {@code null}).
	 * @param maxDepth The maximum object/array nesting depth.
	 * @return Parsed object: Map, List, String, Number, Boolean, or null.
	 * @throws ParseException If the input is invalid or nested more deeply than <c>maxDepth</c>.
	 */
	static Object read(String cell, String nullMarker, int maxDepth) throws ParseException {
		if (ie(cell))
			return null;
		var p = new CsvCellParser(cell, nullMarker, maxDepth);
		try {
			return p.readValue();
		} catch (Exception e) {
			throw new ParseException(e, "Invalid CSV cell notation at position %s: '%s'", p.pos, cell);
		}
	}

	/**
	 * Returns <jk>true</jk> if the specified exception (or one of its causes) reports a nesting depth violation.
	 *
	 * @param e The exception thrown by {@link #read(String, String, int)}.
	 * @return <jk>true</jk> if the nesting limit was exceeded.
	 */
	static boolean isDepthViolation(Throwable e) {
		for (var t = e; t != null; t = t.getCause())
			if (t.getMessage() != null && t.getMessage().startsWith(DEPTH_EXCEEDED_PREFIX))
				return true;
		return false;
	}

	private void skipWhitespace() {
		while (pos < length && Character.isWhitespace(input.charAt(pos)))
			pos++;
	}

	private boolean hasMore() {
		skipWhitespace();
		return pos < length;
	}

	private char peek() {
		return pos < length ? input.charAt(pos) : '\0';
	}

	private char consume() {
		return pos < length ? input.charAt(pos++) : '\0';
	}

	private Object readValue() throws ParseException {
		skipWhitespace();
		if (pos >= length)
			return null;
		var c = peek();
		if (c == '{' || c == '[') {
			if (++depth > maxDepth)
				throw new ParseException(DEPTH_EXCEEDED_MSG, maxDepth);
			try {
				return c == '{' ? readObject() : readArray();
			} finally {
				depth--;
			}
		}
		if (c == '"')
			return readQuotedString();
		return readSimpleValue();
	}

	private Map<String,Object> readObject() throws ParseException {
		if (consume() != '{')
			throw new ParseException("Expected opening brace");
		var m = new LinkedHashMap<String,Object>();
		skipWhitespace();
		if (peek() == '}') {
			consume();
			return m;
		}
		while (hasMore()) {
			var key = readKey();
			skipWhitespace();
			if (consume() != ':')
				throw new ParseException("Expected ':' after key at position " + pos);
			var value = readValue();
			m.put(key, value);
			skipWhitespace();
			var c = peek();
			if (c == '}') {
				consume();
				break;
			}
			if (c != ';')
				throw new ParseException("Expected ';' or '}' at position " + pos);
			consume(); // skip ';'
		}
		return m;
	}

	private String readKey() throws ParseException {
		skipWhitespace();
		if (pos >= length)
			throw new ParseException("Unexpected end of input in key");
		if (peek() == '"')
			return readQuotedString();
		return readIdentifier();
	}

	private List<Object> readArray() throws ParseException {
		if (consume() != '[')
			throw new ParseException("Expected opening bracket");
		var list = l();
		skipWhitespace();
		if (peek() == ']') {
			consume();
			return list;
		}
		while (hasMore()) {
			list.add(readValue());
			skipWhitespace();
			var c = peek();
			if (c == ']') {
				consume();
				break;
			}
			if (c != ';')
				throw new ParseException("Expected ';' or ']' at position " + pos);
			consume(); // skip ';'
		}
		return list;
	}

	private String readQuotedString() throws ParseException {
		if (consume() != '"')
			throw new ParseException("Expected quote");
		var sb = new StringBuilder();
		while (pos < length) {
			var c = consume();
			if (c == '"')
				return sb.toString();
			if (c == '\\' && pos < length)
				sb.append(consume()); // escaped char
			else
				sb.append(c);
		}
		throw new ParseException("Unterminated quoted string");
	}

	private String readIdentifier() {
		var start = pos;
		while (pos < length) {
			var c = input.charAt(pos);
			if (c == ';' || c == ':' || c == '{' || c == '}' || c == '[' || c == ']' || c == '"')
				break;
			pos++;
		}
		// Interior whitespace belongs to the identifier; whitespace before the next delimiter does not.
		var end = pos;
		while (end > start && Character.isWhitespace(input.charAt(end - 1)))
			end--;
		return input.substring(start, end);
	}

	private Object readSimpleValue() throws ParseException {
		skipWhitespace();
		if (pos >= length || peek() == ';' || peek() == '}' || peek() == ']')
			return "";
		var id = readIdentifier();
		if (id.isEmpty())
			throw new ParseException("Expected value at position " + pos);
		if (eqic(id, nullMarker))
			return null;
		if (eq(id, "true"))
			return Boolean.TRUE;
		if (eq(id, "false"))
			return Boolean.FALSE;
		// Try number
		try {
			if (id.contains(".")) {
				var d = Double.parseDouble(id);
				if (d == (long) d)
					return Long.valueOf((long) d);
				return Double.valueOf(d);
			}
			return Long.valueOf(id);
		} catch (@SuppressWarnings("unused") NumberFormatException e) {
			// Not a number, treat as string
			return id;
		}
	}
}
