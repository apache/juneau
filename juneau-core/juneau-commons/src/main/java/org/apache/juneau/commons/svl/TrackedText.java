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
package org.apache.juneau.commons.svl;

import java.util.*;

/**
 * Resolved text that records which of its characters are literal text.
 *
 * <p>
 * Literal text is the output of a var whose {@link Var#allowRecurse()} returns <jk>false</jk>, the output of a
 * <c>#{...}</c> expression, or the output of a var that was given literal text in its argument.  When literal text is
 * part of a var's argument, the var's result is not re-resolved if the literal text contains <js>'$'</js>, and its
 * commas and backslashes are never argument separators or escapes.
 */
final class TrackedText {

	private final StringBuilder sb = new StringBuilder();
	private BitSet literal;
	private boolean literalDollar;

	/**
	 * Appends text.
	 *
	 * @param s The text.  Must not be <jk>null</jk>.
	 * @param isLiteral Whether the text is literal text.
	 */
	void append(String s, boolean isLiteral) {
		if (isLiteral && ! s.isEmpty()) {
			if (literal == null)
				literal = new BitSet();
			literal.set(sb.length(), sb.length() + s.length());
			if (s.indexOf('$') != -1)
				literalDollar = true;
		}
		sb.append(s);
	}

	/**
	 * Returns the positions of the literal text.
	 *
	 * @return The positions, or <jk>null</jk> if the text contains no literal text.
	 */
	BitSet literal() {
		return literal;
	}

	/**
	 * Returns whether some of the text is literal text.
	 *
	 * @return <jk>true</jk> if some of the text is literal text.
	 */
	boolean hasLiteral() {
		return literal != null;
	}

	/**
	 * Returns whether the literal text contains <js>'$'</js>.
	 *
	 * @return <jk>true</jk> if the literal text contains <js>'$'</js>.
	 */
	boolean hasLiteralDollar() {
		return literalDollar;
	}

	@Override /* Overridden from Object */
	public String toString() {
		return sb.toString();
	}
}
