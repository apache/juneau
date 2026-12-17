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
package org.apache.juneau.marshall.json5;

import static org.apache.juneau.commons.utils.Shorts.*;

import java.io.*;

import org.apache.juneau.commons.lang.*;
import org.apache.juneau.commons.utils.*;
import org.apache.juneau.marshall.collections.*;
import org.apache.juneau.marshall.json.*;
import org.apache.juneau.marshall.parser.*;
import org.apache.juneau.marshall.stream.*;

/**
 * Session object that lives for the duration of a single use of {@link Json5Parser}.
 *
 * <p>
 * Extends {@link JsonParserSession} to support JSON5 syntax including unquoted attribute names,
 * single-quoted strings, string concatenation, JavaScript comments, and relaxed number formats.
 *
 * <h2 class='section'>Notes:</h2><ul>
 * 	<li class='warn'>This class is not thread safe and is typically discarded after one use.
 * </ul>
 *
 * <h2 class='section'>See Also:</h2><ul>
 * 	<li class='link'><a class="doclink" href="https://juneau.apache.org/docs/topics/JsonSupport">JSON</a>
 * </ul>
 */
@SuppressWarnings({
	"java:S110", // Inheritance depth is intentional to reuse parser-session behavior layers
	"java:S125", // State-machine comments are documentation, not commented-out code
	"java:S135", // Multiple break statements necessary for state machine error handling
	"java:S2677", // r.read() calls that consume an already-peeked character ignore the result
	"java:S3776", // Cognitive complexity acceptable for parser state machine
	"resource" // ParserReader is managed by caller
})
public class Json5ParserSession extends JsonParserSession {

	private static final AsciiSet VALID_BARE_CHARS = AsciiSet.create().range('A', 'Z').range('a', 'z').range('0', '9').chars("$_-.").build();

	/**
	 * Builder class.
	 */
	public static class Builder extends JsonParserSession.Builder<Builder> {

		/**
		 * Constructor
		 *
		 * @param ctx The context creating this session.
		 */
		protected Builder(Json5Parser ctx) {
			super(ctx);
		}

		@Override
		public Json5ParserSession build() {
			return new Json5ParserSession(this);
		}
	}

	/**
	 * Creates a new builder for this object.
	 *
	 * @param ctx The context creating this session.
	 * @return A new builder.
	 */
	public static Builder create(Json5Parser ctx) {
		return new Builder(ctx);
	}

	/**
	 * Constructor.
	 *
	 * @param builder The builder for this object.
	 */
	protected Json5ParserSession(Builder builder) {
		super(builder);
	}

	/**
	 * Opens a low-level pull-parser cursor over a JSON5 document, bound to this live session.
	 *
	 * <p>
	 * Same honored/ignored builder properties as {@link JsonParserSession#readTokens(Object)};
	 * the JSON5 dialect relaxations (single-quoted strings, bare identifiers, trailing commas,
	 * missing values) are applied unconditionally as part of the format.
	 *
	 * @param input The input.  Accepts {@link Reader}, {@link CharSequence}, {@link InputStream},
	 * 	or <code><jk>byte</jk>[]</code>.
	 * @return A new {@link Json5TokenReader}.
	 * @throws IOException If a problem occurred opening the underlying input.
	 */
	@SuppressWarnings({
		"java:S2095" // ParserPipe lifecycle is transferred to the returned Json5TokenReader, which closes it via its own close(); the caller owns the cursor via try-with-resources.
	})
	@Override /* JsonParserSession */
	public TokenReader readTokens(Object input) throws IOException {
		var pipe = new ParserPipe(
			input,
			isDebug(),
			true /* strict */,
			isAutoCloseStreams(),
			isUnbuffered(),
			getStreamCharset());
		return new Json5TokenReader(pipe, new JsonTokenReader.Settings(isTrimStrings()), this);
	}

	@Override
	protected String readFieldName(ParserReader r) throws IOException, ParseException {
		int c = r.peek();
		if (c == '\'' || c == '"')
			return readString(r);
		if (! VALID_BARE_CHARS.contains(c))
			throw new ParseException(this, "Could not find the start of the field name.");
		r.mark();
		while (c != -1) {
			c = r.read();
			if (! VALID_BARE_CHARS.contains(c)) {
				r.unread();
				var s = r.getMarked();
				return eq(s, "null") ? null : s;
			}
		}
		throw new ParseException(this, "Could not find the end of the field name.");
	}

	@Override
	protected String readString(ParserReader r) throws IOException, ParseException {
		r.mark();
		int qc = r.read();
		final boolean isQuoted = (qc == '\'' || qc == '"');
		String s = null;
		boolean isInEscape = false;
		int c = 0;
		while (c != -1) {
			c = r.read();
			if (isInEscape) {
				// @formatter:off
				switch (c) {
					case 'n': r.replace('\n'); break;
					case 'r': r.replace('\r'); break;
					case 't': r.replace('\t'); break;
					case 'f': r.replace('\f'); break;
					case 'b': r.replace('\b'); break;
					case '\\': r.replace('\\'); break;
					case '/': r.replace('/'); break;
					case '\'': r.replace('\''); break;
					case '"': r.replace('"'); break;
					case 'u': {
						String n = r.read(4);
						if (n == null || n.length() != 4 || ! n.chars().allMatch(ch -> Character.digit(ch, 16) >= 0 && ch < 128))
							throw new ParseException(this, "Invalid Unicode escape sequence in string.");
						r.replace(Integer.parseInt(n, 16), 6);
						break;
					}
					case '\n':
						r.delete();
						break;
					case '\r':
						r.delete();
						if (r.peek() == '\n') {
							r.read();
							r.delete();
						}
						break;
					default:
						throw new ParseException(this, "Invalid escape sequence in string.");
				}
				// @formatter:on
				isInEscape = false;
			} else {
				if (c == '\\') {
					isInEscape = true;
					r.delete();
				} else if (isQuoted) {
					if (c == qc) {
						s = r.getMarked(1, -1);
						break;
					}
				} else {
					if (c == ',' || c == '}' || c == ']' || isWhitespace(c) || c == -1) {
						s = r.getMarked(0, c == -1 ? 0 : -1);
						if (c != -1)
							r.unread();
						break;
					}
				}
			}
		}
		if (s == null)
			throw new ParseException(this, "Could not find expected end character '%s'.", (char)qc);

		skipCommentsAndSpace(r);
		if (r.peek() == '+') {
			@SuppressWarnings({
				"unused" // Intentionally unused; variable/parameter is required by the interface contract
			})
			int ignored = r.read();
			skipCommentsAndSpace(r);
			enterParseDepth();
			try {
				s += readString(r);
			} finally {
				exitParseDepth();
			}
		}
		return trim(s);
	}

	@Override
	protected boolean isNumberStartChar(int c) {
		return super.isNumberStartChar(c) || c == '+' || c == 'I' || c == 'N';
	}

	@Override
	protected Number readNumber(ParserReader r, Class<? extends Number> type) throws IOException, ParseException {
		int c = r.peek();
		if (c == '\'' || c == '"')
			return parseJson5Number(readString(r), type);
		return parseJson5Number(readJson5NumberLexeme(r), type);
	}

	@Override
	protected Number readNumber(ParserReader r, String s, Class<? extends Number> type) throws ParseException {
		return parseJson5Number(s, type);
	}

	/**
	 * Collects a JSON5 number lexeme: optional sign, then {@code Infinity}/{@code NaN}, {@code 0x}
	 * hex, or a decimal (including leading/trailing {@code .}).
	 *
	 * @param r The parser reader, positioned at the first number character.
	 * @return The number lexeme.
	 * @throws IOException If a problem occurred reading from the underlying stream.
	 */
	static String readJson5NumberLexeme(ParserReader r) throws IOException {
		r.mark();
		var c = r.peek();
		if (c == '+' || c == '-') {
			r.read();
			c = r.peek();
		}
		if (c == 'I' || c == 'N') {
			while (true) {
				c = r.read();
				if (c == -1 || ! Character.isLetter(c)) {
					if (c != -1)
						r.unread();
					break;
				}
			}
			return r.getMarked();
		}
		while (true) {
			c = r.read();
			if (c == -1 || ! StringUtils.isNumberChar((char)c)) {
				if (c != -1)
					r.unread();
				break;
			}
		}
		return r.getMarked();
	}

	/**
	 * Parses a JSON5 number lexeme (hex, signed {@code Infinity}/{@code NaN}, leading {@code +},
	 * leading/trailing decimal point).
	 *
	 * @param s The lexeme. Must not be <jk>null</jk>.
	 * @param type The target number type, or <jk>null</jk> / {@link Number} for auto-detect.
	 * @return The parsed number.
	 * @throws ParseException If the lexeme is not a JSON5 number.
	 */
	static Number parseJson5Number(String s, Class<? extends Number> type) throws ParseException {
		if (s == null)
			throw new ParseException("Invalid JSON5 number: '%s'", s);
		// Empty quoted strings coerce to 0 via StringUtils.parseNumber (existing Json5 bean databind).
		if (! s.isEmpty()) {
			var signed = s.charAt(0) == '+' ? s.substring(1) : s;
			if (eq(signed, "Infinity"))
				return Double.POSITIVE_INFINITY;
			if (eq(signed, "-Infinity"))
				return Double.NEGATIVE_INFINITY;
			if (eqa(signed, "NaN", "-NaN"))
				return Double.NaN;
		}
		try {
			return StringUtils.parseNumber(s, type);
		} catch (NumberFormatException e) {
			throw new ParseException(e);
		}
	}

	@Override
	protected void skipCommentsAndSpace(ParserReader r) throws IOException, ParseException {
		int c = 0;
		while ((c = r.read()) != -1) {
			if (! isWhitespace(c)) {
				if (c == '/') {
					skipComments(r);
				} else {
					r.unread();
					return;
				}
			}
		}
	}

	@Override
	protected boolean isCommentOrWhitespace(int cp) {
		if (cp == '/')
			return true;
		return Character.isWhitespace(cp);
	}

	@Override
	protected boolean isWhitespace(int cp) {
		return Character.isWhitespace(cp);
	}

	@Override
	protected void onEmptyInput() {
		// JSON5 allows empty input, returning null.
	}

	@Override
	protected void onMissingValue() {
		// JSON5 allows missing values, returning null.
	}

	@Override
	protected boolean allowsTrailingComma() {
		return true;
	}

	@Override
	protected boolean canCoerceNonStringToString() {
		return true;
	}

	@Override /* Overridden from JsonParserSession */
	protected MarshalledMap newGenericMap() {
		return new Json5Map(this);
	}

	@Override /* Overridden from JsonParserSession */
	protected MarshalledList newGenericList() {
		return new Json5List(this);
	}
}
