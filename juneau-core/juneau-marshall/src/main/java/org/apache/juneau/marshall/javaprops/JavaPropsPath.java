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
import java.util.*;

/**
 * Converts between property key text (<c>a.b[0].c</c>) and path segments.
 *
 * <p>
 * A path is a list of segments.  A {@link String} segment is a map key or bean property name and an {@link Integer}
 * segment is a list position.  In the text form names are joined with <c>.</c>, positions are written as <c>[n]</c>,
 * and the characters <c>\ . [ ]</c> inside a name are escaped with a backslash.  The empty key is the root value.
 */
@SuppressWarnings({
	"java:S3776" // Branching is inherent to key-path tokenizing
})
final class JavaPropsPath {

	private static final int MAX_INDEX_DIGITS = 9;

	private JavaPropsPath() {}

	/**
	 * Escapes a map key or bean property name so that it can be embedded in a key path.
	 *
	 * @param name The name.
	 * @return The escaped name.
	 */
	static String escapeName(String name) {
		var sb = new StringBuilder(name.length() + 4);
		for (var i = 0; i < name.length(); i++) {
			var c = name.charAt(i);
			if (c == '\\' || c == '.' || c == '[' || c == ']')
				sb.append('\\');
			sb.append(c);
		}
		return sb.toString();
	}

	/**
	 * Joins segments into key path text.
	 *
	 * @param segments The segments ({@link String} or {@link Integer}).
	 * @return The key path text.
	 * @throws IllegalArgumentException If a name segment is empty.
	 */
	static String join(List<?> segments) {
		var sb = new StringBuilder();
		for (var s : segments) {
			if (s instanceof Integer i) {
				sb.append('[').append(i).append(']');
			} else {
				var n = (String)s;
				if (n.isEmpty())
					throw iaex("Empty property name");
				if (! sb.isEmpty())
					sb.append('.');
				sb.append(escapeName(n));
			}
		}
		return sb.toString();
	}

	/**
	 * Splits key path text into segments.
	 *
	 * @param key The decoded key (after properties unescaping).
	 * @param maxDepth Maximum number of segments allowed.
	 * @return Segments; {@link String} for names, {@link Integer} for list positions.  Empty for the root.
	 * @throws IOException On malformed paths or when more than <c>maxDepth</c> segments are present.
	 */
	static List<Object> split(String key, int maxDepth) throws IOException {
		var out = new ArrayList<Object>();
		var n = key.length();
		var i = 0;
		var needName = false;   // true after a '.' separator: a name must follow
		while (i < n) {
			if (key.charAt(i) == '[') {
				if (needName)
					throw ioex("Empty name in key '%s'", key);
				var close = key.indexOf(']', i);
				if (close < 0)
					throw ioex("Unterminated index in key '%s'", key);
				var digits = key.substring(i + 1, close);
				if (digits.isEmpty() || digits.length() > MAX_INDEX_DIGITS || !digits.chars().allMatch(d -> d >= '0' && d <= '9'))
					throw ioex("Invalid index '[%s]' in key '%s'", digits, key);
				add(out, Integer.valueOf(digits), maxDepth, key);
				i = close + 1;
				needName = false;
				if (i < n && key.charAt(i) != '.' && key.charAt(i) != '[')
					throw ioex("Unexpected character after index in key '%s'", key);
			} else {
				var sb = new StringBuilder();
				while (i < n) {
					var c = key.charAt(i);
					if (c == '\\') {
						if (i + 1 >= n)
							throw ioex("Dangling escape in key '%s'", key);
						sb.append(key.charAt(i + 1));
						i += 2;
					} else if (c == '.' || c == '[') {
						break;
					} else if (c == ']') {
						throw ioex("Unexpected ']' in key '%s'", key);
					} else {
						sb.append(c);
						i++;
					}
				}
				if (sb.isEmpty())
					throw ioex("Empty name in key '%s'", key);
				add(out, sb.toString(), maxDepth, key);
				needName = false;
			}
			if (i < n && key.charAt(i) == '.') {
				i++;
				needName = true;
			}
		}
		if (needName)
			throw ioex("Key ends with '.': '%s'", key);
		return out;
	}

	private static void add(List<Object> out, Object seg, int maxDepth, String key) throws IOException {
		if (out.size() >= maxDepth)
			throw ioex("Maximum parse depth exceeded in key '%s'", key);
		out.add(seg);
	}
}
