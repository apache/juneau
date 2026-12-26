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
package org.apache.juneau.marshall.hocon;

import static org.apache.juneau.commons.utils.StringUtils.*;

import java.io.*;

import org.apache.juneau.commons.lang.*;
import org.apache.juneau.marshall.*;
import org.apache.juneau.marshall.serializer.*;

/**
 * Specialized writer for serializing HOCON format.
 *
 * <p>
 * Extends {@link SerializerWriter} with HOCON-specific methods for unquoted strings,
 * triple-quoted strings ("""), equals sign separator, and formatting options.
 *
 * <h2 class='section'>See Also:</h2><ul>
 * 	<li class='link'><a class="doclink" href="https://github.com/lightbend/config/blob/main/HOCON.md">HOCON Specification</a>
 * </ul>
 */
@SuppressWarnings({
	"java:S1192", // The triple-quote literal reads more clearly inline than as a constant
	"java:S135", // Multiple break/continue necessary for isNumber char validation loop
	"resource" // Writer resource managed by calling code
})
public class HoconWriter extends SerializerWriter<HoconWriter> {

	private static final AsciiSet QUOTE_KEY_CHARS = AsciiSet.of(" \t\n\r{},:[]=\"'#/.");
	// HOCON parser-meaningful chars that must be quoted in a value to avoid mis-tokenization:
	//   `=` — alternate key-value assignment operator (also BASE64 padding).
	//   `+` — first half of PLUS_EQUALS, and forbidden in unquoted strings (also Calendar
	//         BASIC_ISO_DATE timezone offset, e.g. `20240615+0900`).
	//   `$` — first half of `${...}` substitution, and forbidden in unquoted strings (also
	//         ClassFormat.BINARY_NAME inner-class delimiter, e.g. `java.util.Map$Entry`).
	//   `^ \ ? ! @ * &` — forbidden in unquoted strings by the HOCON tokenizer/spec, so values
	//         containing them must be quoted for serializer->parser round-trip fidelity.
	private static final AsciiSet QUOTE_VALUE_CHARS = AsciiSet.of(" \t\n\r{}[],:=+$\"'#^\\?!@*&");
	private static final AsciiSet ENCODED_CHARS = AsciiSet.of("\n\t\b\f\r\"\\");

	/** Use newlines instead of commas between members. */
	protected final boolean useNewlineSeparators;

	/** Use unquoted strings for simple values. */
	protected final boolean useUnquotedStrings;

	/** Use unquoted keys when safe. */
	protected final boolean useUnquotedKeys;

	/** Omit root braces. */
	protected final boolean omitRootBraces;

	/** Use triple-quoted """ for strings with newlines. */
	protected final boolean useMultilineStrings;

	/** Use = (not :) for key-value separator. */
	protected final boolean useEqualsSign;

	/**
	 * Constructor.
	 *
	 * @param out The writer being wrapped.
	 * @param useWhitespace If <jk>true</jk>, use indentation and newlines.
	 * @param maxIndent The maximum indentation level.
	 * @param trimStrings If <jk>true</jk>, trim strings before serialization.
	 * @param useNewlineSeparators Use newlines instead of commas.
	 * @param useUnquotedStrings Use unquoted strings for simple values.
	 * @param useUnquotedKeys Use unquoted keys when safe.
	 * @param omitRootBraces Omit root object braces.
	 * @param useMultilineStrings Use """ for multiline strings.
	 * @param useEqualsSign Use = for key-value separator.
	 * @param uriResolver The URI resolver.
	 */
	@SuppressWarnings({
		"java:S107" // Constructor requires many parameters for HOCON writer configuration
	})
	protected HoconWriter(Writer out, boolean useWhitespace, int maxIndent, boolean trimStrings,
			boolean useNewlineSeparators, boolean useUnquotedStrings, boolean useUnquotedKeys,
			boolean omitRootBraces, boolean useMultilineStrings, boolean useEqualsSign,
			UriResolver uriResolver) {
		super(out, useWhitespace, maxIndent, trimStrings, '"', uriResolver);
		this.useNewlineSeparators = useNewlineSeparators;
		this.useUnquotedStrings = useUnquotedStrings;
		this.useUnquotedKeys = useUnquotedKeys;
		this.omitRootBraces = omitRootBraces;
		this.useMultilineStrings = useMultilineStrings;
		this.useEqualsSign = useEqualsSign;
	}

	/**
	 * Writes the key (unquoted or quoted).
	 *
	 * @param key The key to write.
	 * 	<br>Can be <jk>null</jk> (treated as an empty string).
	 * @return This object.
	 */
	public HoconWriter key(String key) {
		if (key == null)
			key = "";
		if (needsQuoting(key))
			quotedString(key);
		else
			unquotedString(key);
		return this;
	}

	/**
	 * Writes the key-value separator (= or :).
	 *
	 * @return This object.
	 */
	public HoconWriter equalsSign() {
		if (useEqualsSign)
			w(" = ");
		else
			w(": ");
		return this;
	}

	/**
	 * Writes object start.
	 *
	 * @param depth The current indentation depth.
	 * @return This object.
	 */
	public HoconWriter objectStart(int depth) {
		w('{');
		if (useWhitespace)
			nl(depth + 1);
		return this;
	}

	/**
	 * Writes object end.
	 *
	 * @param depth The current indentation depth.
	 * @return This object.
	 */
	public HoconWriter objectEnd(int depth) {
		if (useWhitespace)
			nl(depth);
		w('}');
		return this;
	}

	/**
	 * Writes array start.
	 *
	 * @return This object.
	 */
	public HoconWriter arrayStart() {
		w('[');
		return this;
	}

	/**
	 * Writes array end.
	 *
	 * @return This object.
	 */
	public HoconWriter arrayEnd() {
		w(']');
		return this;
	}

	/**
	 * Writes member separator (newline, or comma when newlines are not used or whitespace is off).
	 *
	 * @param depth The current indentation depth.
	 * @return This object.
	 */
	public HoconWriter separator(int depth) {
		if (useNewlineSeparators && useWhitespace)
			nl(depth);
		else
			w(',');  // Compact output has no newlines, so a comma keeps the members apart.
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
		if (!useUnquotedKeys)
			return true;
		for (var i = 0; i < key.length(); i++) {
			if (QUOTE_KEY_CHARS.contains(key.charAt(i)))
				return true;
		}
		return "true".equals(key) || "false".equals(key) || "null".equals(key) || isNumber(key);
	}

	/**
	 * Returns whether the value can be written as unquoted.
	 *
	 * @param value The value to check.
	 * 	<br>Can be <jk>null</jk> (returns <jk>false</jk>).
	 * @return <jk>true</jk> if the value can be unquoted.
	 */
	public boolean isSimpleValue(String value) {
		if (isEmpty(value))
			return false;
		if (!useUnquotedStrings)
			return false;
		if (value.startsWith("{") || value.startsWith("[") || value.startsWith("\"") || value.startsWith("'"))
			return false;
		if (value.startsWith("#") || value.startsWith("//") || value.startsWith("$"))
			return false;
		if (value.contains("//"))
			return false;
		if (value.contains("\n") || value.contains("\r"))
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
	 * Writes an unquoted string value.
	 *
	 * @param value The value to write.
	 * 	<br>Can be <jk>null</jk> (nothing is written).
	 * @return This object.
	 */
	public HoconWriter unquotedString(String value) {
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
	public HoconWriter quotedString(String value) {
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
	 * Writes a triple-quoted string using """ syntax.
	 *
	 * @param value The value to write.
	 * 	<br>Can be <jk>null</jk> (emitted as the literal <js>"null"</js>).
	 * @return This object.
	 */
	public HoconWriter tripleQuotedString(String value) {
		if (value == null) {
			w("null");
			return this;
		}
		// Triple-quoted text has no escapes, so a closing delimiter, a trailing quote or a carriage return
		// cannot be represented; use the escaped form for those.
		if (value.contains("\"\"\"") || value.endsWith("\"") || value.indexOf('\r') >= 0)
			return quotedString(value);
		w("\"\"\"");
		w(value);
		w("\"\"\"");
		return this;
	}
}
