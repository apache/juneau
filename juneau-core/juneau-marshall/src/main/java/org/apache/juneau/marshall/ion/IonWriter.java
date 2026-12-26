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
import java.util.*;

import org.apache.juneau.marshall.*;
import org.apache.juneau.marshall.serializer.*;

/**
 * Specialized writer for serializing Ion text.
 *
 * <p>
 * Output is compact unless whitespace is enabled, in which case each container member is written on its own line
 * with a two-space indent.
 *
 * <h2 class='section'>Notes:</h2><ul>
 * 	<li class='note'>This class is not intended for external use.
 * </ul>
 *
 * <h2 class='section'>See Also:</h2><ul>
 * 	<li class='link'><a class="doclink" href="https://juneau.apache.org/docs/topics/Ion">Ion</a>
 * </ul>
 */
@SuppressWarnings({
	"resource" // Writer resource managed by calling code
})
public class IonWriter extends SerializerWriter<IonWriter> {

	private static final char[] HEX = "0123456789ABCDEF".toCharArray();

	/** An open container. */
	private static final class Frame {
		final boolean struct;
		int count;

		Frame(boolean struct) {
			this.struct = struct;
		}
	}

	private final Deque<Frame> stack = new ArrayDeque<>();

	/**
	 * Constructor.
	 *
	 * @param out The writer being wrapped.
	 * @param useWhitespace If <jk>true</jk>, each container member is written on its own indented line.
	 * @param maxIndent The maximum indentation level.
	 * @param trimStrings If <jk>true</jk>, strings should be trimmed before they're serialized.
	 * @param uriResolver The URI resolver for resolving URIs to absolute form.
	 */
	public IonWriter(Writer out, boolean useWhitespace, int maxIndent, boolean trimStrings, UriResolver uriResolver) {
		super(out, useWhitespace, maxIndent, trimStrings, '"', uriResolver);
	}

	private void newline() {
		var depth = Math.min(stack.size(), maxIndent);
		append('\n');
		for (var i = 0; i < depth; i++)
			append("  ");
	}

	private void beforeValue() {
		var f = stack.peek();
		if (f != null && ! f.struct) {
			if (f.count > 0)
				append(',');
			if (useWhitespace)
				newline();
			f.count++;
		}
	}

	/**
	 * Writes a null.
	 *
	 * @return This object.
	 */
	public IonWriter writeNull() {
		beforeValue();
		return append("null");
	}

	/**
	 * Writes a boolean.
	 *
	 * @param v The value.
	 * @return This object.
	 */
	public IonWriter writeBoolean(boolean v) {
		beforeValue();
		return append(v ? "true" : "false");
	}

	/**
	 * Writes an integer.
	 *
	 * @param v The value.
	 * @return This object.
	 */
	public IonWriter writeLong(long v) {
		beforeValue();
		return append(Long.toString(v));
	}

	/**
	 * Writes an arbitrary-size integer.
	 *
	 * @param v The value.
	 * @return This object.
	 */
	public IonWriter writeBigInteger(BigInteger v) {
		beforeValue();
		return append(v.toString());
	}

	/**
	 * Writes a float.
	 *
	 * @param v The value.
	 * @return This object.
	 */
	public IonWriter writeDouble(double v) {
		beforeValue();
		if (Double.isNaN(v))
			return append("nan");
		if (Double.isInfinite(v))
			return append(v > 0 ? "+inf" : "-inf");
		var s = Double.toString(v);
		// Without an exponent Ion reads the number as a decimal.
		return append(s.indexOf('E') < 0 ? s + "e0" : s);
	}

	/**
	 * Writes a decimal.
	 *
	 * @param v The value.
	 * @return This object.
	 */
	public IonWriter writeBigDecimal(BigDecimal v) {
		beforeValue();
		if (v.scale() > 0)
			return append(v.toPlainString());
		return append(v.unscaledValue().toString()).append('d').append(Integer.toString(-v.scale()));
	}

	/**
	 * Writes a string.
	 *
	 * @param v The value.
	 * @return This object.
	 */
	public IonWriter writeString(String v) {
		beforeValue();
		return quoted(v);
	}

	/**
	 * Writes a blob.
	 *
	 * @param v The value.
	 * @return This object.
	 */
	public IonWriter writeBlob(byte[] v) {
		beforeValue();
		if (v.length == 0)
			return append("{{ }}");
		return append("{{ ").append(Base64.getEncoder().encodeToString(v)).append(" }}");
	}

	/**
	 * Starts a list.
	 *
	 * @return This object.
	 */
	public IonWriter startList() {
		beforeValue();
		stack.push(new Frame(false));
		return append('[');
	}

	/**
	 * Ends a list.
	 *
	 * @return This object.
	 */
	public IonWriter endList() {
		return end(']');
	}

	/**
	 * Starts a struct.
	 *
	 * @return This object.
	 */
	public IonWriter startStruct() {
		beforeValue();
		stack.push(new Frame(true));
		return append('{');
	}

	/**
	 * Ends a struct.
	 *
	 * @return This object.
	 */
	public IonWriter endStruct() {
		return end('}');
	}

	private IonWriter end(char close) {
		var f = stack.pop();
		if (f.count > 0 && useWhitespace)
			newline();
		return append(close);
	}

	/**
	 * Writes a struct field name.
	 *
	 * @param name The name.
	 * @return This object.
	 */
	public IonWriter writeName(String name) {
		var f = stack.peek();
		if (f.count > 0)
			append(',');
		if (useWhitespace)
			newline();
		f.count++;
		if (isIdentifier(name))
			append(name);
		else
			quoted(name);
		return append(useWhitespace ? ": " : ":");
	}

	private static boolean isIdentifier(String s) {
		if (s.isEmpty() || eq(s, "null") || eq(s, "true") || eq(s, "false") || eq(s, "nan"))
			return false;
		var dollarDigits = s.charAt(0) == '$' && s.length() > 1;
		for (var i = 0; i < s.length(); i++) {
			var c = s.charAt(i);
			var digit = c >= '0' && c <= '9';
			if (! (c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || c == '_' || c == '$' || (digit && i > 0)))
				return false;
			if (i > 0 && ! digit)
				dollarDigits = false;
		}
		// $ followed only by digits is a symbol id.
		return ! dollarDigits;
	}

	private IonWriter quoted(String s) {
		var sb = new StringBuilder(s.length() + 2).append('"');
		var i = 0;
		while (i < s.length()) {
			var c = s.charAt(i++);
			switch (c) {
				case '"' -> sb.append("\\\"");
				case '\\' -> sb.append("\\\\");
				case '\n' -> sb.append("\\n");
				case '\r' -> sb.append("\\r");
				case '\t' -> sb.append("\\t");
				case 0 -> sb.append("\\0");
				case 7 -> sb.append("\\a");
				case '\b' -> sb.append("\\b");
				case '\f' -> sb.append("\\f");
				case 11 -> sb.append("\\v");
				case 0x2028, 0x2029 -> sb.append("\\u").append(HEX[c >> 12]).append(HEX[(c >> 8) & 15]).append(HEX[(c >> 4) & 15]).append(HEX[c & 15]);
				default -> {
					if (c < 0x20 || (c >= 0x7F && c <= 0x9F))
						sb.append("\\x").append(HEX[c >> 4]).append(HEX[c & 15]);
					else if (Character.isHighSurrogate(c) && i < s.length() && Character.isLowSurrogate(s.charAt(i)))
						sb.append(c).append(s.charAt(i++));
					else if (Character.isSurrogate(c))
						sb.append('?');
					else
						sb.append(c);
				}
			}
		}
		return append(sb.append('"').toString());
	}
}
