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
package org.apache.juneau.marshall.hjson;


import static org.apache.juneau.commons.utils.StringUtils.isEmpty;

import java.io.*;

import org.apache.juneau.commons.lang.*;
import org.apache.juneau.marshall.*;
import org.apache.juneau.marshall.serializer.*;

/**
 * Specialized writer for serializing Hjson format.
 *
 * <p>
 * Extends {@link SerializerWriter} with Hjson-specific methods for quoteless strings,
 * multiline strings, and formatting options.
 *
 * <h2 class='section'>See Also:</h2><ul>
 * 	<li class='link'><a class="doclink" href="https://hjson.github.io/syntax.html">Hjson Specification</a>
 * </ul>
 */
@SuppressWarnings({
	"java:S135", // Multiple break/continue necessary for isNumber char validation loop
	"resource" // Writer resource managed by calling code
})
public class HjsonWriter extends SerializerWriter<HjsonWriter> {

	private static final AsciiSet QUOTE_KEY_CHARS = AsciiSet.of(" \t\n\r{},:[]\"'#/");
	private static final AsciiSet QUOTE_VALUE_CHARS = AsciiSet.of("\n\r{},:\"'#");
	private static final AsciiSet ENCODED_CHARS = AsciiSet.of("\n\t\b\f\r\"\\");

	/** Use newlines instead of commas between members. */
	protected final boolean useNewlineSeparators;

	/** Use quoteless strings for simple values. */
	protected final boolean useQuotelessStrings;

	/** Use quoteless keys when safe. */
	protected final boolean useQuotelessKeys;

	/** Omit root braces. */
	protected final boolean omitRootBraces;

	/** Use multiline ''' for strings with newlines. */
	protected final boolean useMultilineStrings;

	/** Whether to add space after colon. */
	protected final boolean spacedKeyValueSeparator;

	/**
	 * Constructor.
	 *
	 * @param out The writer being wrapped.
	 * @param useWhitespace If <jk>true</jk>, use indentation and newlines.
	 * @param maxIndent The maximum indentation level.
	 * @param trimStrings If <jk>true</jk>, trim strings before serialization.
	 * @param useNewlineSeparators Use newlines instead of commas.
	 * @param useQuotelessStrings Use quoteless strings for simple values.
	 * @param useQuotelessKeys Use quoteless keys when safe.
	 * @param omitRootBraces Omit root object braces.
	 * @param useMultilineStrings Use ''' for multiline strings.
	 * @param spacedKeyValueSeparator Add space after colon.
	 * @param uriResolver The URI resolver.
	 */
	@SuppressWarnings({
		"java:S107" // Constructor requires many parameters for Hjson writer configuration
	})
	protected HjsonWriter(Writer out, boolean useWhitespace, int maxIndent, boolean trimStrings,
			boolean useNewlineSeparators, boolean useQuotelessStrings, boolean useQuotelessKeys,
			boolean omitRootBraces, boolean useMultilineStrings, boolean spacedKeyValueSeparator,
			UriResolver uriResolver) {
		super(out, useWhitespace, maxIndent, trimStrings, '"', uriResolver);
		this.useNewlineSeparators = useNewlineSeparators;
		this.useQuotelessStrings = useQuotelessStrings;
		this.useQuotelessKeys = useQuotelessKeys;
		this.omitRootBraces = omitRootBraces;
		this.useMultilineStrings = useMultilineStrings;
		this.spacedKeyValueSeparator = spacedKeyValueSeparator;
	}

	/**
	 * Writes member separator (newline or comma).
	 *
	 * @param depth The current indentation depth.
	 * @return This object.
	 */
	public HjsonWriter memberSeparator(int depth) {
		if (useNewlineSeparators) {
			nl(depth);
		} else {
			w(',');
		}
		return this;
	}

	/**
	 * Writes key-value separator (: or : ).
	 *
	 * @return This object.
	 */
	public HjsonWriter keyValueSeparator() {
		if (spacedKeyValueSeparator)
			w(": ");
		else
			w(':');
		return this;
	}

	/**
	 * Writes object start, optionally omitting braces.
	 *
	 * @param omitBraces If <jk>true</jk>, omit the opening brace.
	 * @param depth The current indentation depth.
	 * @return This object.
	 */
	public HjsonWriter objectStart(boolean omitBraces, int depth) {
		if (!omitBraces)
			w('{');
		return this;
	}

	/**
	 * Writes object end, optionally omitting braces.
	 *
	 * @param omitBraces If <jk>true</jk>, omit the closing brace.
	 * @param depth The current indentation depth.
	 * @return This object.
	 */
	public HjsonWriter objectEnd(boolean omitBraces, int depth) {
		if (!omitBraces)
			w('}');
		return this;
	}

	/**
	 * Writes array start.
	 *
	 * @return This object.
	 */
	public HjsonWriter arrayStart() {
		w('[');
		return this;
	}

	/**
	 * Writes array end.
	 *
	 * @return This object.
	 */
	public HjsonWriter arrayEnd() {
		w(']');
		return this;
	}

	/**
	 * Returns whether the key needs quoting.
	 *
	 * @param key The key to check.
	 * 	<br>Can be <jk>null</jk> (returns <jk>true</jk>).
	 * @return <jk>true</jk> if the key must be quoted.
	 */
	public boolean needsQuoting(String key) {
		if (isEmpty(key))
			return true;
		if (!useQuotelessKeys)
			return true;
		for (var i = 0; i < key.length(); i++) {
			if (QUOTE_KEY_CHARS.contains(key.charAt(i)))
				return true;
		}
		return "true".equals(key) || "false".equals(key) || "null".equals(key) || isNumber(key);
	}

	/**
	 * Returns whether the value can be written as quoteless.
	 *
	 * @param value The value to check.
	 * 	<br>Can be <jk>null</jk> (returns <jk>false</jk>).
	 * @return <jk>true</jk> if the value can be quoteless.
	 */
	public boolean isSimpleValue(String value) {
		if (isEmpty(value))
			return false;
		if (!useQuotelessStrings)
			return false;
		if (value.startsWith("{") || value.startsWith("[") || value.startsWith("\"") || value.startsWith("'"))
			return false;
		if (value.startsWith("#") || value.startsWith("//") || value.startsWith("/*"))
			return false;
		if (value.contains("\n") || value.contains("\r"))
			return false;
		if (Character.isWhitespace(value.charAt(0)) || Character.isWhitespace(value.charAt(value.length() - 1)))
			return false;
		for (var i = 0; i < value.length(); i++) {
			if (QUOTE_VALUE_CHARS.contains(value.charAt(i)))
				return false;
		}
		if ("true".equals(value) || "false".equals(value) || "null".equals(value))
			return false;
		return !isNumber(value);
	}

	private static boolean isNumber(String s) {
		if (isEmpty(s))
			return false;
		var i = s.startsWith("-") ? 1 : 0;
		if (i >= s.length())
			return false;
		if (s.charAt(i) == '0' && s.length() > i + 1 && s.charAt(i + 1) != '.')
			return false;
		for (; i < s.length(); i++) {
			var c = s.charAt(i);
			if (c >= '0' && c <= '9')
				continue;
			if (c == '.' || c == 'e' || c == 'E' || c == '+' || c == '-')
				continue;
			return false;
		}
		try {
			Double.parseDouble(s);
			return true;
		} catch (@SuppressWarnings("unused") NumberFormatException e) {
			return false;
		}
	}

	/**
	 * Writes a quoteless string value.
	 *
	 * @param value The value to write.
	 * 	<br>Can be <jk>null</jk> (nothing is written).
	 * @return This object.
	 */
	public HjsonWriter quotelessString(String value) {
		if (value != null)
			w(value);
		return this;
	}

	/**
	 * Writes a quoted string with JSON escaping.
	 *
	 * @param value The value to write.
	 * 	<br>Can be <jk>null</jk> (emitted as the literal <js>"null"</js>).
	 * @return This object.
	 */
	public HjsonWriter quotedString(String value) {
		if (value == null) {
			w("null");
			return this;
		}
		w('"');
		for (var i = 0; i < value.length(); i++) {
			var c = value.charAt(i);
			if (ENCODED_CHARS.contains(c)) {
				w('\\');
				w(switch (c) {
					case '\n' -> 'n';
					case '\t' -> 't';
					case '\b' -> 'b';
					case '\f' -> 'f';
					case '\r' -> 'r';
					case '"' -> '"';
					case '\\' -> '\\';
					default -> c;
				});
			} else {
				w(c);
			}
		}
		w('"');
		return this;
	}

	/**
	 * Writes a multiline string using ''' syntax.
	 *
	 * @param value The value to write.
	 * 	<br>Can be <jk>null</jk> (emitted as the literal <js>"null"</js>).
	 * @return This object.
	 */
	public HjsonWriter multilineString(String value) {
		if (value == null) {
			w("null");
			return this;
		}
		// Multiline text has no escapes, so a closing delimiter or a carriage return cannot be represented.
		// The parser also strips the opening-quote indentation from every continuation line, so a line that starts
		// with whitespace would come back changed.  Those values use the escaped form instead.
		if (value.contains("'''") || value.indexOf('\r') >= 0 || hasIndentedContinuationLine(value))
			return quotedString(value);
		w("'''");
		w(value);
		w("'''");
		return this;
	}

	private static boolean hasIndentedContinuationLine(String value) {
		for (var i = value.indexOf('\n'); i >= 0 && i + 1 < value.length(); i = value.indexOf('\n', i + 1)) {
			var c = value.charAt(i + 1);
			if (c == ' ' || c == '\t')
				return true;
		}
		return false;
	}
}
