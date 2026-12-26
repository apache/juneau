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
package org.apache.juneau.marshall.javaprops;

import static org.apache.juneau.commons.utils.Shorts.*;

import java.io.*;

/**
 * Reads logical lines from a <c>.properties</c> document using the <c>java.util.Properties.load</c> rules.
 *
 * <p>
 * Natural lines end at <c>\n</c>, <c>\r</c> or <c>\r\n</c>.  Blank lines and lines whose first non-blank character is
 * <c>#</c> or <c>!</c> are skipped.  A line ending in an odd number of backslashes continues on the next line.  The key
 * ends at the first unescaped <c>=</c>, <c>:</c> or white space character.  The escapes <c>\t \n \r \f</c> and
 * four-digit hexadecimal unicode escapes are decoded and any other escaped character stands for itself.
 *
 * <p>
 * Differences from <c>java.util.Properties</c>: a key with neither a separator nor a value is reported with
 * {@link Entry#hasValue()} <jk>false</jk> (the JDK reads an empty string), and physical and logical lines are capped.
 */
@SuppressWarnings({
	"java:S3776" // Branching is inherent to properties line parsing
})
final class JavaPropsLineReader {

	/**
	 * One decoded entry.
	 *
	 * @param key The decoded key.
	 * @param value The decoded value (empty when there is none).
	 * @param hasValue <jk>false</jk> when the line had a key and neither a separator nor a value.
	 * @param line The line number (1-based) on which the entry starts.
	 */
	record Entry(String key, String value, boolean hasValue, int line) {}

	@SuppressWarnings({
		"resource" // The reader is owned by the caller; this class only reads from it.
	})
	private final Reader in;
	private final int maxLine;
	private int pushback = -1;
	private boolean eof;
	private int lineNo;

	/**
	 * Constructor.
	 *
	 * @param in The reader.
	 * @param maxLine The maximum length of a physical or logical line.  A value of <c>0</c> or less means no limit.
	 */
	JavaPropsLineReader(Reader in, int maxLine) {
		this.in = in;
		this.maxLine = maxLine <= 0 ? Integer.MAX_VALUE : maxLine;
	}

	/**
	 * Returns the next entry.
	 *
	 * @return The next entry, or <jk>null</jk> at the end of the input.
	 * @throws IOException On a read problem, a malformed unicode escape or an over-long line.
	 */
	Entry next() throws IOException {
		for (;;) {
			var line = nextNatural();
			if (line == null)
				return null;
			var start = lineNo;
			var i = skipWs(line, 0);
			if (i == line.length() || line.charAt(i) == '#' || line.charAt(i) == '!')
				continue;
			var logical = new StringBuilder(line.substring(i));
			while (oddTrailingBackslashes(logical)) {
				logical.setLength(logical.length() - 1);
				var more = nextNatural();
				// A null 'more' leaves no trailing backslash (the count was odd, minus one is even), so the loop ends on its own.
				if (nn(more)) {
					logical.append(more, skipWs(more, 0), more.length());
					if (logical.length() > maxLine)
						throw ioex("Logical line starting at line %s exceeds maximum allowed length %s", start, maxLine);
				}
			}
			return split(logical.toString(), start);
		}
	}

	private int read() throws IOException {
		if (pushback >= 0) {
			var p = pushback;
			pushback = -1;
			return p;
		}
		return in.read();
	}

	private String nextNatural() throws IOException {
		if (eof)
			return null;
		var sb = new StringBuilder();
		int ch;
		while ((ch = read()) >= 0) {
			if (ch == '\n') {
				lineNo++;
				return sb.toString();
			}
			if (ch == '\r') {
				var n = read();
				if (n != '\n' && n >= 0)
					pushback = n;
				lineNo++;
				return sb.toString();
			}
			sb.append((char)ch);
			if (sb.length() > maxLine)
				throw ioex("Line %s exceeds maximum allowed length %s", lineNo + 1, maxLine);
		}
		eof = true;
		if (sb.isEmpty())
			return null;
		lineNo++;
		return sb.toString();
	}

	private static boolean isWs(char c) {
		return c == ' ' || c == '\t' || c == '\f';
	}

	private static int skipWs(CharSequence s, int i) {
		while (i < s.length() && isWs(s.charAt(i)))
			i++;
		return i;
	}

	private static boolean oddTrailingBackslashes(CharSequence s) {
		var n = 0;
		for (var i = s.length() - 1; i >= 0 && s.charAt(i) == '\\'; i--)
			n++;
		return (n & 1) == 1;
	}

	private static boolean isKeyEnd(char c) {
		return c == '=' || c == ':' || isWs(c);
	}

	private static Entry split(String s, int line) throws IOException {
		var n = s.length();
		var key = new StringBuilder();
		var k = 0;
		while (k < n && ! isKeyEnd(s.charAt(k))) {
			var c = s.charAt(k);
			if (c == '\\') {
				k = unescape(s, k, key, line);
			} else {
				key.append(c);
				k++;
			}
		}
		var v = skipWs(s, k);
		var has = false;
		if (v < n && (s.charAt(v) == '=' || s.charAt(v) == ':')) {
			has = true;
			v = skipWs(s, v + 1);
		} else if (v < n) {
			has = true;
		}
		var val = new StringBuilder();
		while (v < n) {
			if (s.charAt(v) == '\\')
				v = unescape(s, v, val, line);
			else
				val.append(s.charAt(v++));
		}
		return new Entry(key.toString(), val.toString(), has, line);
	}

	private static int unescape(String s, int i, StringBuilder out, int line) throws IOException {
		var n = s.length();
		var e = s.charAt(i + 1);   // A trailing lone backslash never reaches here: continuation handling removes it.
		switch (e) {
			case 't':
				out.append('\t');
				return i + 2;
			case 'n':
				out.append('\n');
				return i + 2;
			case 'r':
				out.append('\r');
				return i + 2;
			case 'f':
				out.append('\f');
				return i + 2;
			case 'u':
				if (i + 6 > n)
					throw ioex("Malformed unicode escape at line %s", line);
				var cp = 0;
				for (var j = i + 2; j < i + 6; j++) {
					var d = Character.digit(s.charAt(j), 16);
					if (d < 0)
						throw ioex("Malformed unicode escape at line %s", line);
					cp = (cp << 4) | d;
				}
				out.append((char)cp);
				return i + 6;
			default:
				out.append(e);
				return i + 2;
		}
	}
}
