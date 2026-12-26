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
package org.apache.juneau.marshall.ini;

import static org.apache.juneau.commons.utils.Shorts.*;

import java.io.*;

import org.apache.juneau.marshall.*;
import org.apache.juneau.marshall.serializer.*;

/**
 * Specialized writer for serializing INI format.
 *
 * <p>
 * Extends {@link SerializerWriter} with INI-specific methods for sections, key-value pairs,
 * comments, and quoted strings.
 *
 * <h2 class='section'>Notes:</h2><ul>
 * 	<li class='note'>This class is not intended for external use.
 * </ul>
 *
 * <h2 class='section'>See Also:</h2><ul>
 * 	<li class='link'><a class="doclink" href="https://juneau.apache.org/docs/topics/Ini">INI Basics</a>
 * </ul>
 */
@SuppressWarnings({
	"resource" // Writer resource managed by calling code
})
public class IniWriter extends SerializerWriter<IniWriter> {

	/** Key-value separator character. */
	protected final char kvSeparator;

	/** Whether to add spaces around the separator. */
	protected final boolean spacedSeparator;

	/**
	 * Constructor.
	 *
	 * @param out The writer being wrapped.
	 * @param useWhitespace If <jk>true</jk>, use blank lines between sections.
	 * @param maxIndent The maximum indentation level (unused for INI).
	 * @param trimStrings If <jk>true</jk>, trim strings before serialization.
	 * @param kvSeparator The key-value separator ('=' or ':').
	 * @param spacedSeparator If <jk>true</jk>, add spaces around separator.
	 * @param uriResolver The URI resolver.
	 */
	protected IniWriter(Writer out, boolean useWhitespace, int maxIndent, boolean trimStrings, char kvSeparator, boolean spacedSeparator, UriResolver uriResolver) {
		super(out, useWhitespace, maxIndent, trimStrings, '\'', uriResolver);
		this.kvSeparator = kvSeparator;
		this.spacedSeparator = spacedSeparator;
	}

	/**
	 * Writes a section header with optional preceding blank line.
	 *
	 * @param name The section name or path (e.g. "address" or "employment/company").
	 * 	<br>Must not be <jk>null</jk>.
	 * 	<br>Must not contain line breaks or any of <c>=</c>, <c>[</c>, <c>]</c> or <c>#</c>.
	 * @return This object.
	 * @throws IllegalArgumentException If the name contains a character that cannot be written.
	 */
	public IniWriter section(String name) {
		checkName(name, "section name");
		w('\n');
		w('[').w(name).w(']').w('\n');
		return this;
	}

	/**
	 * Writes a comment line.
	 *
	 * @param text The comment text.
	 * 	<br>Can be <jk>null</jk> (writes an empty comment).
	 * @return This object.
	 */
	public IniWriter comment(String text) {
		w("# ");
		if (ine(text)) {
			var lines = text.split("\n");
			for (var i = 0; i < lines.length; i++) {
				if (i > 0)
					w("\n# ");
				w(lines[i]);
			}
		}
		w('\n');
		return this;
	}

	/**
	 * Writes a key-value pair.
	 *
	 * @param key The key name.
	 * 	<br>Must not be <jk>null</jk>.
	 * 	<br>Must not contain line breaks or any of <c>=</c>, <c>[</c>, <c>]</c> or <c>#</c>.
	 * @param value The value (already formatted as string).
	 * 	<br>Can be <jk>null</jk> (written as the literal <js>"null"</js>).
	 * 	<br>Must not contain line breaks.
	 * @return This object.
	 * @throws IllegalArgumentException If the key or value contains a character that cannot be written.
	 */
	public IniWriter keyValue(String key, String value) {
		checkName(key, "key");
		if (value != null && (value.indexOf('\n') >= 0 || value.indexOf('\r') >= 0))
			throw new IllegalArgumentException("INI value cannot contain line breaks.");
		w(key);
		if (spacedSeparator)
			w(" ").w(kvSeparator).w(" ");
		else
			w(kvSeparator);
		w(or(value, "null"));
		w('\n');
		return this;
	}

	private static void checkName(String name, String what) {
		if (name == null)
			return;
		for (var i = 0; i < name.length(); i++) {
			var c = name.charAt(i);
			if (c == '\n' || c == '\r' || c == '=' || c == '[' || c == ']' || c == '#')
				throw new IllegalArgumentException("INI " + what + " contains a character that cannot be written unquoted: " + name.replace("\n", "\\n").replace("\r", "\\r"));
		}
	}

	/**
	 * Writes a single-quoted string value with escaping.
	 *
	 * <p>
	 * Single quotes within the value are escaped as <c>''</c>.
	 *
	 * @param value The raw string value.
	 * 	<br>Can be <jk>null</jk> (emitted as the literal <js>"null"</js>).
	 * @return This object.
	 */
	public IniWriter quotedString(String value) {
		if (value == null) {
			w("null");
			return this;
		}
		w('\'').w(value.replace("'", "''")).w('\'');
		return this;
	}

	/**
	 * Writes a blank line.
	 *
	 * @return This object.
	 */
	public IniWriter blankLine() {
		w('\n');
		return this;
	}
}
