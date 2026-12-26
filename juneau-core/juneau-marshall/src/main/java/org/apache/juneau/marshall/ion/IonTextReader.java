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
package org.apache.juneau.marshall.ion;

import static org.apache.juneau.commons.utils.Shorts.*;

import java.io.*;
import java.math.*;
import java.time.*;
import java.util.*;
import java.util.regex.*;

import org.apache.juneau.marshall.parser.*;

/**
 * Low-level Ion 1.0 text reader.
 *
 * <p>
 * Exposes the same pull API as {@link IonBinaryReader} ({@link #next()}, {@link #value()}, {@link #nextName()},
 * {@link #hasNextElement()}, {@link #readEnd()}) so the parser session can share its structure between the two forms.
 *
 * <h2 class='section'>Notes:</h2><ul>
 * 	<li class='note'>This class is not intended for external use.
 * 	<li class='note'>Annotations are read and discarded, timestamps are returned as their verbatim text, symbols are
 * 		returned as strings, and s-expressions are returned as lists.
 * 	<li class='note'>The length of every token (string, symbol, blob, clob) is bounded by the configured maximum length.
 * </ul>
 *
 * <h2 class='section'>See Also:</h2><ul>
 * 	<li class='link'><a class="doclink" href="https://juneau.apache.org/docs/topics/Ion">Ion</a>
 * </ul>
 */
@SuppressWarnings({
	"java:S1192", // Duplicated literals read more clearly inline
	"java:S3776", // Cognitive complexity acceptable for a lexer
	"resource" // The ParserReader is owned by the caller
})
final class IonTextReader implements Closeable {

	private static final String[] SYSTEM_SYMBOLS = {
		null, "$ion", "$ion_1_0", "$ion_symbol_table", "name", "version", "imports", "symbols", "max_id", "$ion_shared_symbol_table"
	};

	private static final Set<String> NULL_TYPES = Set.of(
		"null", "bool", "int", "float", "decimal", "timestamp", "symbol", "string", "clob", "blob", "list", "sexp", "struct");

	private static final int MAX_ANNOTATIONS = 256;
	private static final int MAX_FRACTION_DIGITS = 100;
	private static final String OPERATOR_CHARS = "!#%&*+-./;<=>?@^`|~";
	private static final String WHAT_STRING = "string";

	// Digit groups are matched loosely here; underscore placement is validated in readNumber().
	private static final Pattern NUMBER = Pattern.compile(
		"(-?)(0|[1-9][\\d_]*)(?:\\.([\\d_]*))?(?:([dDeE])([+-]?\\d+))?");
	@SuppressWarnings({
		"java:S5843" // The timestamp grammar reads more clearly as a single expression than as split patterns.
	})
	private static final Pattern TIMESTAMP = Pattern.compile(
		"(\\d{4})(?:T|-(\\d{2})(?:T|-(\\d{2})(?:T(?:(\\d{2}):(\\d{2})(?::(\\d{2})(?:\\.(\\d+))?)?(Z|[+-]\\d{2}:\\d{2}))?)?)?)");

	/** An open container. */
	private static final class Frame {
		final boolean sexp;
		int count;

		Frame(boolean sexp) {
			this.sexp = sexp;
		}
	}

	private final ParserReader r;
	private final int maxLength;
	private final ArrayDeque<Frame> frames = new ArrayDeque<>();
	private Object value;

	/**
	 * Constructor.
	 *
	 * @param r The reader to read from.
	 * @param maxLength The maximum token length in characters.  Values &le; 0 disable the limit.
	 * @throws IOException Reader failure.
	 */
	IonTextReader(ParserReader r, int maxLength) throws IOException {
		this.r = r;
		this.maxLength = maxLength;
		var c = r.read();
		if (c != 0xFEFF && c != -1)
			r.unread();
	}

	@Override /* Overridden from Closeable */
	public void close() {
		// The caller owns the underlying reader.
	}

	/**
	 * Returns the value of the last scalar read by {@link #next()}.
	 *
	 * @return The value, or <jk>null</jk> for null values and containers.
	 */
	Object value() {
		return value;
	}

	/**
	 * Reads the next value header.
	 *
	 * @return The kind of value read.  For containers, the container frame is opened.
	 * @throws IOException Malformed input.
	 */
	IonKind next() throws IOException {
		while (true) {
			skipWs();
			var c = r.read();
			if (c == -1)
				throw ioex("Unexpected end of Ion input");
			var k = readValue(c);
			if (k != null)
				return k;
		}
	}

	/**
	 * Reads the next struct field name.
	 *
	 * @return The field name, or <jk>null</jk> at the end of the struct (the struct frame is closed).
	 * @throws IOException Malformed input.
	 */
	String nextName() throws IOException {
		var f = frames.peek();
		skipWs();
		var c = r.read();
		if (c == '}') {
			frames.pop();
			return null;
		}
		if (c == -1)
			throw ioex("Unterminated struct");
		if (f.count > 0) {
			if (c != ',')
				throw ioex("Expected ',' or '}' but found %s", describe(c));
			skipWs();
			c = r.read();
			if (c == '}')
				throw ioex("Trailing comma in struct");
			if (c == -1)
				throw ioex("Unterminated struct");
		} else if (c == ',') {
			throw ioex("Unexpected ',' in struct");
		}
		f.count++;
		var name = readFieldName(c);
		skipWs();
		var d = r.read();
		if (d != ':')
			throw ioex("Expected ':' after field name but found %s", describe(d));
		if (r.peek() == ':')
			throw ioex("Unexpected '::' after field name");
		return name;
	}

	/**
	 * Returns <jk>true</jk> if there is another element in the current list or s-expression.
	 *
	 * @return <jk>false</jk> at the end of the container (the frame is closed).
	 * @throws IOException Malformed input.
	 */
	boolean hasNextElement() throws IOException {
		var f = frames.peek();
		var close = f.sexp ? ')' : ']';
		skipWs();
		var c = r.read();
		if (c == close) {
			frames.pop();
			return false;
		}
		if (c == -1)
			throw ioex("Unterminated %s", f.sexp ? "s-expression" : "list");
		if (! f.sexp) {
			if (f.count > 0) {
				if (c != ',')
					throw ioex("Expected ',' or ']' but found %s", describe(c));
				skipWs();
				c = r.read();
				if (c == ']')
					throw ioex("Trailing comma in list");
				if (c == -1)
					throw ioex("Unterminated list");
			} else if (c == ',') {
				throw ioex("Unexpected ',' in list");
			}
		}
		r.unread();
		f.count++;
		return true;
	}

	/**
	 * Verifies that nothing but whitespace and comments follows the root value.
	 *
	 * @throws IOException If trailing data is present.
	 */
	void readEnd() throws IOException {
		skipWs();
		if (r.peek() != -1)
			throw ioex("Unexpected data after Ion root value");
	}

	//-----------------------------------------------------------------------------------------------------------------
	// Values
	//-----------------------------------------------------------------------------------------------------------------

	// Returns null if a version marker was consumed instead of a value.
	private IonKind readValue(int c) throws IOException {
		var annotations = 0;
		while (true) {
			String sym = null;
			var bare = false;
			if (c == '\'') {
				r.unread();
				if (tripleQuote()) {
					value = readLongString();
					return IonKind.STRING;
				}
				readChar();
				sym = readQuoted('\'');
			} else if (isIdentStart(c)) {
				sym = readIdent(c);
				bare = true;
			}
			if (sym == null)
				return readNonSymbol(c);

			skipWs();
			if (r.peek() == ':') {
				readChar();
				if (r.read() != ':')
					throw ioex("Unexpected ':'");
				if (++annotations > MAX_ANNOTATIONS)
					throw ioex("Too many annotations (maximum is %s)", MAX_ANNOTATIONS);
				skipWs();
				c = r.read();
				if (c == -1 || c == ']' || c == '}' || c == ')' || c == ',')
					throw ioex("Annotation without a value");
				continue;
			}
			if (! bare) {
				value = sym;
				return IonKind.STRING;
			}
			return readBare(sym, annotations);
		}
	}

	private IonKind readBare(String sym, int annotations) throws IOException {
		switch (sym) {
			case "null":
				if (r.peek() == '.') {
					readChar();
					var t = readIdent(r.read());
					if (! NULL_TYPES.contains(t))
						throw ioex("Invalid null type 'null.%s'", t);
				}
				value = null;
				return IonKind.NULL;
			case "true":
				value = Boolean.TRUE;
				return IonKind.BOOL;
			case "false":
				value = Boolean.FALSE;
				return IonKind.BOOL;
			case "nan":
				value = Double.NaN;
				return IonKind.FLOAT;
			default:
				break;
		}
		if (frames.isEmpty() && annotations == 0 && sym.startsWith("$ion_") && VERSION_MARKER.matcher(sym).matches()) {
			if (eq(sym, "$ion_1_0"))
				return null;
			throw ioex("Unsupported Ion version marker '%s'", sym);
		}
		value = resolveSymbol(sym);
		return IonKind.STRING;
	}

	private static final Pattern VERSION_MARKER = Pattern.compile("\\$ion_\\d+_\\d+");
	private static final Pattern SYMBOL_ID = Pattern.compile("\\$\\d+");

	private static String resolveSymbol(String sym) throws IOException {
		if (! SYMBOL_ID.matcher(sym).matches())
			return sym;
		if (sym.length() > 3)
			throw ioex("Unsupported symbol id '%s'", sym);
		var id = Integer.parseInt(sym.substring(1));
		if (id == 0)
			throw ioex("Symbol id $0 is not supported");
		if (id >= SYSTEM_SYMBOLS.length)
			throw ioex("Unsupported symbol id '%s'", sym);
		return SYSTEM_SYMBOLS[id];
	}

	private IonKind readNonSymbol(int c) throws IOException {
		if (c == '"') {
			value = readQuoted('"');
			return IonKind.STRING;
		}
		if (c == '[') {
			frames.push(new Frame(false));
			return IonKind.START_LIST;
		}
		if (c == '(') {
			frames.push(new Frame(true));
			return IonKind.START_LIST;
		}
		if (c == '{') {
			if (r.peek() == '{') {
				readChar();
				value = readLob();
				return IonKind.BLOB;
			}
			frames.push(new Frame(false));
			return IonKind.START_STRUCT;
		}
		if (c >= '0' && c <= '9')
			return readNumber(c);
		if (c == '+' || c == '-') {
			var n = r.peek();
			if (n >= '0' && n <= '9' && c == '-')
				return readNumber(c);
			if (n == 'i') {
				var s = r.read(3);
				if (eq(s, "inf") && ! isIdentPart(r.peek())) {
					value = c == '-' ? Double.NEGATIVE_INFINITY : Double.POSITIVE_INFINITY;
					return IonKind.FLOAT;
				}
				for (var i = 0; i < s.length(); i++)
					r.unread();
			}
		}
		if (! frames.isEmpty() && frames.peek().sexp && OPERATOR_CHARS.indexOf(c) >= 0) {
			var sb = new StringBuilder().append((char)c);
			while (OPERATOR_CHARS.indexOf(r.peek()) >= 0) {
				sb.append(readChar());
				checkLength(sb.length(), maxLength, "operator");
			}
			value = sb.toString();
			return IonKind.STRING;
		}
		throw ioex("Unexpected character %s", describe(c));
	}

	//-----------------------------------------------------------------------------------------------------------------
	// Numbers and timestamps
	//-----------------------------------------------------------------------------------------------------------------

	private IonKind readNumber(int first) throws IOException {
		var sb = new StringBuilder().append((char)first);
		while (isNumberChar(r.peek())) {
			sb.append(readChar());
			checkLength(sb.length(), maxLength, "number");
		}
		var t = sb.toString();
		if (first != '-' && t.length() > 4 && (t.charAt(4) == 'T' || t.charAt(4) == '-') && isDigits(t, 4)) {
			value = checkTimestamp(t);
			return IonKind.STRING;
		}
		if (t.length() > 2 && t.charAt(0) == '0' || t.length() > 3 && t.charAt(0) == '-' && t.charAt(1) == '0') {
			var neg = t.charAt(0) == '-';
			var p = neg ? 1 : 0;
			var marker = Character.toLowerCase(t.charAt(p + 1));
			var radix = 0;
			if (marker == 'x')
				radix = 16;
			else if (marker == 'b')
				radix = 2;
			if (radix != 0) {
				value = radixInt(t, p + 2, radix, neg);
				return IonKind.INT;
			}
		}
		var m = NUMBER.matcher(t);
		if (! m.matches())
			throw ioex("Invalid number '%s'", t);
		var neg = m.group(1);
		var wholeText = m.group(2);
		var frac = m.group(3);
		if (! validUnderscores(wholeText) || nn(frac) && ! frac.isEmpty() && ! validUnderscores(frac))
			throw ioex("Invalid number '%s'", t);
		var whole = wholeText.replace("_", "");
		var expMark = m.group(4);
		var exp = m.group(5);
		if (nn(expMark) && (expMark.charAt(0) == 'e' || expMark.charAt(0) == 'E')) {
			value = Double.parseDouble(neg + whole + (nn(frac) ? "." + frac.replace("_", "") : "") + "e" + exp);
			return IonKind.FLOAT;
		}
		if (nn(frac) || nn(expMark)) {
			try {
				value = new BigDecimal(neg + whole + (nn(frac) ? "." + frac.replace("_", "") : "") + (nn(exp) ? "e" + exp : ""));
			} catch (@SuppressWarnings("unused") NumberFormatException e) {
				throw ioex("Invalid decimal '%s'", t);
			}
			return IonKind.DECIMAL;
		}
		value = normalize(new BigInteger(neg + whole));
		return IonKind.INT;
	}

	// Underscores may only separate digits: not leading, not trailing and not doubled.
	private static boolean validUnderscores(String digits) {
		return ! digits.startsWith("_") && ! digits.endsWith("_") && ! digits.contains("__");
	}

	private static Number radixInt(String t, int start, int radix, boolean neg) throws IOException {
		var digits = t.substring(start);
		if (digits.startsWith("_") || digits.endsWith("_") || digits.contains("__"))
			throw ioex("Invalid number '%s'", t);
		try {
			var big = new BigInteger(digits.replace("_", ""), radix);
			return normalize(neg ? big.negate() : big);
		} catch (@SuppressWarnings("unused") NumberFormatException e) {
			throw ioex("Invalid number '%s'", t);
		}
	}

	private static Number normalize(BigInteger big) {
		if (big.bitLength() < 32)
			return big.intValue();
		if (big.bitLength() < 64)
			return big.longValue();
		return big;
	}

	private static String checkTimestamp(String t) throws IOException {
		var m = TIMESTAMP.matcher(t);
		if (! m.matches())
			throw ioex("Invalid timestamp '%s'", t);
		var year = Integer.parseInt(m.group(1));
		if (year < 1)
			throw ioex("Invalid timestamp '%s'", t);
		if (nn(m.group(2))) {
			var month = Integer.parseInt(m.group(2));
			if (month < 1 || month > 12)
				throw ioex("Invalid timestamp '%s'", t);
			if (nn(m.group(3))) {
				var day = Integer.parseInt(m.group(3));
				if (day < 1 || day > YearMonth.of(year, month).lengthOfMonth())
					throw ioex("Invalid timestamp '%s'", t);
			}
		}
		if (nn(m.group(4)) && (Integer.parseInt(m.group(4)) > 23 || Integer.parseInt(m.group(5)) > 59))
			throw ioex("Invalid timestamp '%s'", t);
		if (nn(m.group(6)) && Integer.parseInt(m.group(6)) > 59)
			throw ioex("Invalid timestamp '%s'", t);
		if (nn(m.group(7)) && m.group(7).length() > MAX_FRACTION_DIGITS)
			throw ioex("Invalid timestamp '%s'", t);
		var off = m.group(8);
		if (nn(off) && off.length() == 6 && (Integer.parseInt(off.substring(1, 3)) > 23 || Integer.parseInt(off.substring(4)) > 59))
			throw ioex("Invalid timestamp '%s'", t);
		return t;
	}

	private static boolean isDigits(String t, int len) {
		for (var i = 0; i < len; i++)
			if (t.charAt(i) < '0' || t.charAt(i) > '9')
				return false;
		return true;
	}

	private static boolean isNumberChar(int c) {
		return c >= '0' && c <= '9' || c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || c == '_' || c == '.' || c == ':' || c == '+' || c == '-';
	}

	//-----------------------------------------------------------------------------------------------------------------
	// Strings, symbols and lobs
	//-----------------------------------------------------------------------------------------------------------------

	// Consumes a character already confirmed present through peek().
	private char readChar() throws IOException {
		var c = r.read();
		if (c == -1)
			throw ioex("Unexpected end of Ion input");
		return (char)c;
	}

	private static boolean isIdentStart(int c) {
		return c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || c == '_' || c == '$';
	}

	private static boolean isIdentPart(int c) {
		return isIdentStart(c) || c >= '0' && c <= '9';
	}

	private String readIdent(int first) throws IOException {
		if (! isIdentStart(first))
			throw ioex("Invalid identifier start %s", describe(first));
		var sb = new StringBuilder().append((char)first);
		while (isIdentPart(r.peek())) {
			sb.append(readChar());
			checkLength(sb.length(), maxLength, "symbol");
		}
		return sb.toString();
	}

	private String readFieldName(int c) throws IOException {
		if (c == '"')
			return readQuoted('"');
		if (c == '\'') {
			r.unread();
			if (tripleQuote())
				return readLongString();
			readChar();
			return readQuoted('\'');
		}
		if (isIdentStart(c))
			return resolveSymbol(readIdent(c));
		throw ioex("Invalid field name start %s", describe(c));
	}

	// Looks for ''' at the current position; consumes it and returns true if present, otherwise consumes nothing.
	private boolean tripleQuote() throws IOException {
		var q1 = r.read();
		if (q1 != '\'') {
			if (q1 != -1)
				r.unread();
			return false;
		}
		var q2 = r.read();
		if (q2 != '\'') {
			if (q2 != -1)
				r.unread();
			r.unread();
			return false;
		}
		var q3 = r.read();
		if (q3 != '\'') {
			if (q3 != -1)
				r.unread();
			r.unread();
			r.unread();
			return false;
		}
		return true;
	}

	// Reads a short string or quoted symbol body (the opening quote is already consumed).
	private String readQuoted(char quote) throws IOException {
		var sb = new StringBuilder();
		while (true) {
			var c = r.read();
			if (c == quote)
				return sb.toString();
			if (c == -1)
				throw ioex("Unterminated string");
			if (c < 0x20)
				throw ioex("Unescaped control character %s in string", describe(c));
			if (c == '\\')
				readEscape(sb);
			else
				sb.append((char)c);
			checkLength(sb.length(), maxLength, WHAT_STRING);
		}
	}

	// Reads one or more adjacent ''' segments (the first opening ''' is already consumed).
	private String readLongString() throws IOException {
		var sb = new StringBuilder();
		while (true) {
			var c = r.read();
			if (c == -1)
				throw ioex("Unterminated string");
			if (c == '\'') {
				var c2 = r.read();
				if (c2 == '\'') {
					var c3 = r.read();
					if (c3 == '\'') {
						// Closing quotes: another adjacent segment continues the string, otherwise it is complete.
						skipWs();
						if (! tripleQuote())
							return sb.toString();
					} else {
						sb.append("''");
						if (c3 != -1)
							r.unread();
					}
				} else {
					sb.append('\'');
					if (c2 != -1)
						r.unread();
				}
			} else if (c == '\\') {
				readEscape(sb);
			} else if (c == '\r') {
				if (r.peek() == '\n')
					readChar();
				sb.append('\n');
			} else if (c < 0x20 && c != '\n' && c != '\t') {
				throw ioex("Unescaped control character %s in string", describe(c));
			} else {
				sb.append((char)c);
			}
			checkLength(sb.length(), maxLength, WHAT_STRING);
		}
	}

	private void readEscape(StringBuilder sb) throws IOException {
		var e = r.read();
		switch (e) {
			case '0' -> sb.append('\0');
			case 'a' -> sb.append((char)7);
			case 'b' -> sb.append('\b');
			case 't' -> sb.append('\t');
			case 'n' -> sb.append('\n');
			case 'f' -> sb.append('\f');
			case 'r' -> sb.append('\r');
			case 'v' -> sb.append((char)11);
			case '"', '\'', '?', '\\', '/' -> sb.append((char)e);
			case '\n' -> { /* Line continuation */ }
			case '\r' -> {
				if (r.peek() == '\n')
					readChar();
			}
			case 'x' -> appendScalar(sb, hex(2));
			case 'u' -> {
				var hi = hex(4);
				if (hi >= 0xDC00 && hi <= 0xDFFF)
					throw ioex("Invalid surrogate escape");
				if (hi >= 0xD800 && hi <= 0xDBFF) {
					if (r.read() != '\\' || r.read() != 'u')
						throw ioex("Invalid surrogate escape");
					var lo = hex(4);
					if (lo < 0xDC00 || lo > 0xDFFF)
						throw ioex("Invalid surrogate escape");
					sb.append((char)hi).append((char)lo);
				} else {
					sb.append((char)hi);
				}
			}
			case 'U' -> appendScalar(sb, hex(8));
			default -> throw ioex("Invalid escape %s", describe(e));
		}
	}

	private static void appendScalar(StringBuilder sb, long cp) throws IOException {
		if (cp > 0x10FFFFL || cp >= 0xD800 && cp <= 0xDFFF)
			throw ioex("Invalid code point in escape");
		sb.appendCodePoint((int)cp);
	}

	private long hex(int digits) throws IOException {
		long v = 0;
		for (var i = 0; i < digits; i++) {
			var c = r.read();
			var d = Character.digit(c, 16);
			if (c < 0 || c > 0x7F || d < 0)
				throw ioex("Invalid hex digit %s in escape", describe(c));
			v = v * 16 + d;
		}
		return v;
	}

	// Reads a blob or clob (the opening {{ is already consumed) and the closing }}.
	private byte[] readLob() throws IOException {
		skipLobWs();
		var c = r.read();
		byte[] result;
		if (c == '"' || c == '\'') {
			String s;
			if (c == '"') {
				s = readQuoted('"');
			} else {
				r.unread();
				if (! tripleQuote())
					throw ioex("Invalid clob");
				s = readLongString();
			}
			result = new byte[s.length()];
			for (var i = 0; i < result.length; i++) {
				if (s.charAt(i) > 0xFF)
					throw ioex("Invalid character in clob");
				result[i] = (byte)s.charAt(i);
			}
			skipLobWs();
			c = r.read();
		} else {
			var sb = new StringBuilder();
			while (c != '}') {
				if (c == -1)
					throw ioex("Unterminated blob");
				var ok = c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || c >= '0' && c <= '9' || c == '+' || c == '/' || c == '=';
				if (! ok)
					throw ioex("Invalid base64 character %s in blob", describe(c));
				sb.append((char)c);
				checkLength(sb.length(), maxLength, "blob");
				skipLobWs();
				c = r.read();
			}
			try {
				result = Base64.getDecoder().decode(sb.toString());
			} catch (@SuppressWarnings("unused") IllegalArgumentException e) {
				throw ioex("Invalid base64 in blob");
			}
		}
		if (c != '}' || r.read() != '}')
			throw ioex("Expected '}}' to end blob");
		return result;
	}

	private void skipLobWs() throws IOException {
		while (isWs(r.peek()))
			readChar();
	}

	//-----------------------------------------------------------------------------------------------------------------
	// Whitespace and comments
	//-----------------------------------------------------------------------------------------------------------------

	private static boolean isWs(int c) {
		return c == ' ' || c == '\t' || c == '\n' || c == '\r' || c == '\f' || c == 0x0B;
	}

	private void skipWs() throws IOException {
		while (true) {
			var c = r.read();
			if (isWs(c))
				continue;
			if (c != '/') {
				if (c != -1)
					r.unread();
				return;
			}
			var n = r.read();
			if (n == '/') {
				var x = r.read();
				while (x != -1 && x != '\n' && x != '\r')
					x = r.read();
			} else if (n == '*') {
				var prev = 0;
				while (true) {
					var x = r.read();
					if (x == -1)
						throw ioex("Unterminated comment");
					if (prev == '*' && x == '/')
						break;
					prev = x;
				}
			} else {
				if (n != -1)
					r.unread();
				r.unread();
				return;
			}
		}
	}

	private static String describe(int c) {
		if (c == -1)
			return "end of input";
		if (c < 0x20 || c > 0x7E)
			return f("U+%04X", c);
		return "'" + (char)c + "'";
	}

	private static int checkLength(int len, int max, String what) throws IOException {
		return ParserInputStream.checkLength(len, max, what);
	}
}
