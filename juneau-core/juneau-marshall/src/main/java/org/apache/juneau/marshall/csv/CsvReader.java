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

import java.io.*;
import java.util.*;

import org.apache.juneau.marshall.parser.*;

/**
 * Specialized reader for parsing CSV input.
 *
 * <p>
 * Parses CSV data according to RFC 4180 with support for:
 * <ul>
 *   <li>Quoted fields (configurable quote character)
 *   <li>Embedded delimiter characters within quoted fields
 *   <li>Embedded newlines within quoted fields
 *   <li>Embedded quote characters escaped by doubling (RFC 4180 style)
 *   <li>Both CRLF and LF line endings
 *   <li>Optional whitespace trimming
 * </ul>
 *
 * <h2 class='section'>Notes:</h2><ul>
 * 	<li class='note'>This class is not intended for external use.
 * </ul>
 */
@SuppressWarnings({
	"resource" // CsvReader owns ParserReader; caller must close CsvReader
})
public class CsvReader implements Closeable {

	private final ParserReader r;
	private final char delimiter;
	private final char quoteChar;
	private final boolean trimStrings;
	private final int maxFieldLength;
	private final int maxFieldsPerRow;
	private final String commentPrefix;
	private boolean eof = false;

	/** Maximum number of characters in a single field. */
	static final int DEFAULT_MAX_FIELD_LENGTH = 16 * 1024 * 1024;

	/** Maximum number of fields in a single row. */
	static final int DEFAULT_MAX_FIELDS_PER_ROW = 65_536;

	/**
	 * Constructor.
	 *
	 * @param r The parser reader to wrap.
	 * 	<br>Must not be <jk>null</jk>.
	 * @param delimiter The field delimiter character (typically <js>','</js>).
	 * @param quoteChar The quote character (typically <js>'"'</js>).
	 * @param trimStrings If <jk>true</jk>, field values are trimmed of surrounding whitespace.
	 */
	public CsvReader(ParserReader r, char delimiter, char quoteChar, boolean trimStrings) {
		this(r, delimiter, quoteChar, trimStrings, DEFAULT_MAX_FIELD_LENGTH, DEFAULT_MAX_FIELDS_PER_ROW);
	}

	CsvReader(ParserReader r, char delimiter, char quoteChar, boolean trimStrings, int maxFieldLength, int maxFieldsPerRow) {
		this(r, delimiter, quoteChar, trimStrings, maxFieldLength, maxFieldsPerRow, null);
	}

	/**
	 * Constructor with a comment prefix.
	 *
	 * @param r The parser reader to wrap.
	 * 	<br>Must not be <jk>null</jk>.
	 * @param delimiter The field delimiter character (typically <js>','</js>).
	 * @param quoteChar The quote character (typically <js>'"'</js>).
	 * @param trimStrings If <jk>true</jk>, field values are trimmed of surrounding whitespace.
	 * @param commentPrefix
	 * 	Lines that start with this prefix (at the first column of a record) are skipped.
	 * 	<br>Can be <jk>null</jk> or empty to disable comment lines.
	 */
	public CsvReader(ParserReader r, char delimiter, char quoteChar, boolean trimStrings, String commentPrefix) {
		this(r, delimiter, quoteChar, trimStrings, DEFAULT_MAX_FIELD_LENGTH, DEFAULT_MAX_FIELDS_PER_ROW, commentPrefix);
	}

	CsvReader(ParserReader r, char delimiter, char quoteChar, boolean trimStrings, int maxFieldLength, int maxFieldsPerRow, String commentPrefix) {
		this.commentPrefix = commentPrefix == null || commentPrefix.isEmpty() ? null : commentPrefix;
		this.maxFieldLength = maxFieldLength;
		this.maxFieldsPerRow = maxFieldsPerRow;
		this.r = r;
		this.delimiter = delimiter;
		this.quoteChar = quoteChar;
		this.trimStrings = trimStrings;
	}

	/**
	 * Creates a {@link CsvReader} from a {@link ParserPipe}.
	 *
	 * @param pipe The parser pipe.
	 * 	<br>Must not be <jk>null</jk>.
	 * @param delimiter The delimiter character.
	 * @param quoteChar The quote character.
	 * @param trimStrings Whether to trim strings.
	 * @return A new {@link CsvReader}, or <jk>null</jk> if the pipe has no input.
	 * @throws IOException Thrown by underlying stream.
	 */
	public static CsvReader from(ParserPipe pipe, char delimiter, char quoteChar, boolean trimStrings) throws IOException {
		var pr = pipe.getParserReader();
		if (pr == null)
			return null;
		return new CsvReader(pr, delimiter, quoteChar, trimStrings);
	}

	/**
	 * Creates a {@link CsvReader} from a {@link ParserPipe} that skips comment lines.
	 *
	 * @param pipe The parser pipe.
	 * 	<br>Must not be <jk>null</jk>.
	 * @param delimiter The delimiter character.
	 * @param quoteChar The quote character.
	 * @param trimStrings Whether to trim strings.
	 * @param commentPrefix
	 * 	Lines that start with this prefix (at the first column of a record) are skipped.
	 * 	<br>Can be <jk>null</jk> or empty to disable comment lines.
	 * @return A new {@link CsvReader}, or <jk>null</jk> if the pipe has no input.
	 * @throws IOException Thrown by underlying stream.
	 */
	public static CsvReader from(ParserPipe pipe, char delimiter, char quoteChar, boolean trimStrings, String commentPrefix) throws IOException {
		var pr = pipe.getParserReader();
		if (pr == null)
			return null;
		return new CsvReader(pr, delimiter, quoteChar, trimStrings, commentPrefix);
	}

	/**
	 * Reads a single row of CSV data, returning <jk>null</jk> at end of input.
	 *
	 * <p>
	 * Each call advances past one record (terminated by LF, CRLF, or end-of-file).
	 * Quoted fields may span multiple lines.
	 *
	 * @return A list of field values for the row, or <jk>null</jk> if end of input has been reached.
	 * @throws IOException Thrown by underlying stream.
	 * @throws ParseException If the CSV is malformed (e.g. an unclosed quoted field).
	 */
	@SuppressWarnings({
		"java:S1168", // null = end of input (distinct from empty row)
		"java:S3776", // Cognitive complexity acceptable for CSV row parsing state machine
		"java:S6541" // Brain method acceptable for CSV row parsing state machine
	})
	public List<String> readRow() throws IOException, ParseException {
		if (eof)
			return null;

		// Skip blank lines and comment lines between records
		int c = r.read();
		while (true) {
			while (c == '\r' || c == '\n') {
				if (c == '\r') {
					int next = r.read();
					if (next != '\n' && next != -1)
						r.unread();
				}
				c = r.read();
			}
			if (c == -1 || ! atCommentPrefix(c))
				break;
			skipLine();
			c = r.read();
		}

		if (c == -1) {
			eof = true;
			return null;
		}

		r.unread();

		var fields = new ArrayList<String>();
		var field = new StringBuilder();

		while (true) {
			c = r.read();

			if (c == -1) {
				eof = true;
				addField(fields, field);
				return fields;
			}

			if (c == quoteChar) {
				parseQuotedField(field);
				// After a quoted field, read the next char: delimiter, newline, or EOF
				int next = r.read();
				if (next == -1) {
					eof = true;
					addField(fields, field);
					return fields;
				} else if (next == delimiter) {
					addField(fields, field);
					field = new StringBuilder();
				} else if (next == '\r') {
					int peek = r.read();
					if (peek != '\n' && peek != -1)
						r.unread();
					addField(fields, field);
					return fields;
				} else if (next == '\n') {
					addField(fields, field);
					return fields;
				} else {
					// Lenient: treat extra content after closing quote as unquoted
					appendChar(field, next);
				}
			} else if (c == delimiter) {
				addField(fields, field);
				field = new StringBuilder();
			} else if (c == '\r') {
				int next = r.read();
				if (next != '\n' && next != -1)
					r.unread();
				addField(fields, field);
				return fields;
			} else if (c == '\n') {
				addField(fields, field);
				return fields;
			} else {
				appendChar(field, c);
			}
		}
	}

	/**
	 * Returns <jk>true</jk> if the input at the current record start matches the comment prefix.
	 *
	 * <p>
	 * On a match, the prefix has been consumed.  On a mismatch, the stream is left positioned just after the first
	 * character <c>first</c> (which the caller has already read).
	 *
	 * @param first The first character of the record, already read.
	 * @return <jk>true</jk> if the prefix matched.
	 * @throws IOException Thrown by underlying stream.
	 */
	private boolean atCommentPrefix(int first) throws IOException {
		if (commentPrefix == null || first != commentPrefix.charAt(0))
			return false;
		int consumed = 0;
		for (var i = 1; i < commentPrefix.length(); i++) {
			int ch = r.read();
			if (ch == -1)
				break;
			consumed++;
			if (ch != commentPrefix.charAt(i)) {
				while (consumed-- > 0)
					r.unread();
				return false;
			}
			if (i == commentPrefix.length() - 1)
				return true;
		}
		if (commentPrefix.length() == 1)
			return true;
		while (consumed-- > 0)
			r.unread();
		return false;
	}

	/**
	 * Consumes the remainder of a comment line, including its line terminator (LF, CRLF, lone CR) if any.
	 *
	 * @throws IOException Thrown by underlying stream.
	 */
	private void skipLine() throws IOException {
		int c = r.read();
		while (c != -1 && c != '\n' && c != '\r')
			c = r.read();
		if (c == '\r') {
			int next = r.read();
			if (next != '\n' && next != -1)
				r.unread();
		}
	}

	/**
	 * Parses the contents of a quoted field.
	 *
	 * <p>
	 * The opening quote character has already been consumed.
	 * Handles RFC 4180 doubled-quote escaping: two consecutive quote characters inside a quoted field
	 * produce a single literal quote character.
	 *
	 * @param field The string builder to append field content to.
	 * @throws IOException Thrown by underlying stream.
	 * @throws ParseException If end of input is reached before the closing quote.
	 */
	private void parseQuotedField(StringBuilder field) throws IOException, ParseException {
		while (true) {
			int c = r.read();
			if (c == -1)
				throw new ParseException("Unterminated quoted field in CSV input.");
			if (c == quoteChar) {
				int next = r.read();
				if (next == quoteChar) {
					// Doubled quote → literal quote
					appendChar(field, quoteChar);
				} else {
					// Closing quote; push back the following character
					if (next != -1)
						r.unread();
					return;
				}
			} else {
				appendChar(field, c);
			}
		}
	}

	private void appendChar(StringBuilder field, int c) throws ParseException {
		if (field.length() >= maxFieldLength)
			throw new ParseException("CSV field exceeds the maximum length of {0} characters.", maxFieldLength);
		field.append((char) c);
	}

	private void addField(List<String> fields, StringBuilder field) throws ParseException {
		if (fields.size() >= maxFieldsPerRow)
			throw new ParseException("CSV row exceeds the maximum of {0} fields.", maxFieldsPerRow);
		fields.add(finishField(field));
	}

	private String finishField(StringBuilder sb) {
		var s = sb.toString();
		return trimStrings ? s.trim() : s;
	}

	/**
	 * Returns whether the end of input has been reached.
	 *
	 * @return <jk>true</jk> if end of input has been reached.
	 */
	public boolean isEof() {
		return eof;
	}

	@Override
	public void close() throws IOException {
		r.close();
	}
}
