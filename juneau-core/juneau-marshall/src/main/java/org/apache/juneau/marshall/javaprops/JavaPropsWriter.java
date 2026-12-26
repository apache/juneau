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

import java.io.*;

/**
 * Writes <c>key=value</c> entries using the escape rules of <c>java.util.Properties.store</c>.
 *
 * <p>
 * Keys escape <c>\ = : # !</c> and space, plus <c>\t \n \r \f</c>.  Values escape <c>\</c>, <c>\t \n \r \f</c> and a
 * leading space.  Other control characters and the delete character are written as four-digit hexadecimal unicode
 * escapes, as is every character above <c>0x7E</c> when ASCII escaping is on.  No continuation lines are produced, so
 * no value can end its entry early or start another one.
 */
@SuppressWarnings({
	"java:S3776" // Branching is inherent to escaping and key flattening
})
final class JavaPropsWriter {

	private static final char[] HEX = "0123456789ABCDEF".toCharArray();

	@SuppressWarnings({
		"resource" // The writer is owned by the caller; this class only writes to it.
	})
	private final Writer out;
	private final boolean ascii;
	private final String sep;

	/**
	 * Constructor.
	 *
	 * @param out The output.
	 * @param asciiEscape Write every character above <c>0x7E</c> as a unicode escape.
	 * @param spacedSeparator Write <c>" = "</c> instead of <c>"="</c>.
	 */
	JavaPropsWriter(Writer out, boolean asciiEscape, boolean spacedSeparator) {
		this.out = out;
		this.ascii = asciiEscape;
		this.sep = spacedSeparator ? " = " : "=";
	}

	/**
	 * Writes one line.
	 *
	 * @param key The (already path-joined) key.
	 * @param value The value.  A <jk>null</jk> value writes the key only.
	 * @throws IOException On a write problem.
	 */
	void entry(String key, String value) throws IOException {
		escape(key, true);
		if (value != null) {
			out.write(sep);
			escape(value, false);
		}
		out.write('\n');
	}

	/**
	 * Flushes the underlying writer.
	 *
	 * @throws IOException On a write problem.
	 */
	void flush() throws IOException {
		out.flush();
	}

	private void escape(String s, boolean isKey) throws IOException {
		for (var i = 0; i < s.length(); i++) {
			var c = s.charAt(i);
			switch (c) {
				case '\\':
					out.write("\\\\");
					break;
				case '\t':
					out.write("\\t");
					break;
				case '\n':
					out.write("\\n");
					break;
				case '\r':
					out.write("\\r");
					break;
				case '\f':
					out.write("\\f");
					break;
				case ' ':
					if (isKey || i == 0)
						out.write('\\');
					out.write(' ');
					break;
				case '=', ':', '#', '!':
					if (isKey)
						out.write('\\');
					out.write(c);
					break;
				default:
					if (c < 0x20 || c == 0x7f || (ascii && c > 0x7e)) {
						out.write("\\u");
						out.write(HEX[(c >> 12) & 0xf]);
						out.write(HEX[(c >> 8) & 0xf]);
						out.write(HEX[(c >> 4) & 0xf]);
						out.write(HEX[c & 0xf]);
					} else {
						out.write(c);
					}
			}
		}
	}
}
