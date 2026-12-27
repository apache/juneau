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
package org.apache.juneau.console;

import static org.apache.juneau.commons.utils.Shorts.*;

import java.util.*;

import org.apache.juneau.rest.server.*;

/**
 * Resolves the locale a console page is rendered for from the {@code Accept-Language} request header.
 *
 * <p>
 * An absent, malformed or unusable header resolves to {@code en}, never to the JVM default locale: the same request
 * must produce the same page on every server.  {@link RestRequest#getLocale()} is deliberately not used because it
 * starts from the servlet container's default.
 */
public final class ConsoleLocale {

	/** The locale used when the request names none that can be honored. */
	public static final String DEFAULT = "en";

	private static final Set<String> RTL = Set.of("ar", "he", "iw", "fa", "ur");
	private static final int MAX_TAG = 35;
	private static final int MAX_HEADER = 1024;

	private ConsoleLocale() {}

	/**
	 * Resolves the page locale of a request.
	 *
	 * @param req The request.
	 * @return A valid BCP 47 tag, {@code en} when the request names none.
	 */
	public static String resolve(RestRequest req) {
		var hdr = new StringBuilder();
		for (var e = req.getHttpServletRequest().getHeaders("Accept-Language"); e != null && e.hasMoreElements();) {
			if (! hdr.isEmpty())
				hdr.append(',');
			hdr.append(e.nextElement());
		}
		return resolve(hdr.toString());
	}

	/**
	 * Resolves the page locale from a raw {@code Accept-Language} header value.
	 *
	 * @param header The header value.  May be <jk>null</jk>.
	 * @return A valid BCP 47 tag, {@code en} when the header names none that can be honored.
	 */
	@SuppressWarnings({
		"java:S3776" // One pass over the header items and their q parameters; splitting it would scatter the weighting rule.
	})
	public static String resolve(String header) {
		if (header == null || header.isBlank())
			return DEFAULT;
		var h = header;
		if (h.length() > MAX_HEADER) {
			var cut = h.lastIndexOf(',', MAX_HEADER);
			h = cut < 0 ? "" : h.substring(0, cut);
		}
		var best = DEFAULT;
		var bestQ = 0d;
		for (var item : h.split(",")) {
			var parts = item.split(";");
			var tag = parts[0].trim();
			if (! isValidTag(tag) || eqic(tag, "und"))
				continue;
			var q = 1d;
			for (var i = 1; i < parts.length; i++) {
				var p = parts[i].trim();
				if (p.length() > 2 && p.regionMatches(true, 0, "q=", 0, 2)) {
					try {
						q = Math.min(1d, Double.parseDouble(p.substring(2).trim()));
					} catch (@SuppressWarnings("unused") NumberFormatException ex) {
						q = 0d;
					}
				}
			}
			if (q > bestQ) {
				var norm = Locale.forLanguageTag(tag).toLanguageTag();
				if (isValidTag(norm) && ! eqic(norm, "und")) {
					best = norm;
					bestQ = q;
				}
			}
		}
		return best;
	}

	/**
	 * Returns whether a string is a well-formed language tag this console will emit.
	 *
	 * @param tag The tag.
	 * @return <jk>true</jk> if valid.
	 */
	public static boolean isValidTag(String tag) {
		if (tag == null || tag.length() > MAX_TAG)
			return false;
		var parts = tag.split("-", -1);
		if (parts[0].length() < 2 || parts[0].length() > 3 || ! isAsciiAlnum(parts[0], true))
			return false;
		for (var i = 1; i < parts.length; i++)
			if (parts[i].length() < 2 || parts[i].length() > 8 || ! isAsciiAlnum(parts[i], false))
				return false;
		return true;
	}

	private static boolean isAsciiAlnum(String s, boolean lettersOnly) {
		for (var i = 0; i < s.length(); i++) {
			var c = s.charAt(i);
			var letter = c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z';
			if (! (letter || ! lettersOnly && c >= '0' && c <= '9'))
				return false;
		}
		return true;
	}

	/**
	 * Returns whether a language tag is written right to left.
	 *
	 * <p>
	 * True for the Arabic, Hebrew (including the legacy {@code iw}), Persian and Urdu primary languages, whatever the
	 * region or script subtags.
	 *
	 * @param tag The tag from {@link #resolve(String)}.  May be <jk>null</jk>.
	 * @return <jk>true</jk> if the page should render right to left.
	 */
	public static boolean isRtl(String tag) {
		if (tag == null)
			return false;
		var dash = tag.indexOf('-');
		var lang = (dash < 0 ? tag : tag.substring(0, dash)).toLowerCase(Locale.ROOT);
		return RTL.contains(lang);
	}

	/**
	 * Returns the locale to use for bundle lookups of a resolved tag.
	 *
	 * <p>
	 * English maps to the root locale so that a lookup never falls back to a JVM-default-language bundle.
	 * Traditional Chinese (the {@code Hant} script, or Taiwan, Hong Kong or Macao without a script) maps to
	 * {@code zh_TW} so that it is served by {@code Console_zh_TW.properties}; any other Chinese tag maps to {@code zh}.
	 *
	 * @param tag The tag from {@link #resolve(String)}.
	 * @return The locale.
	 */
	public static Locale bundleLocale(String tag) {
		if (eqic(DEFAULT, tag))
			return Locale.ROOT;
		var loc = Locale.forLanguageTag(tag);
		if (eq("zh", loc.getLanguage()))
			return Locale.forLanguageTag(isTraditionalChinese(loc) ? "zh-TW" : "zh");
		return loc;
	}

	private static boolean isTraditionalChinese(Locale loc) {
		var script = loc.getScript();
		if (! script.isEmpty())
			return eq("Hant", script);
		return Set.of("TW", "HK", "MO").contains(loc.getCountry());
	}
}
