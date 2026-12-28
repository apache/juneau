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
package org.apache.juneau.petstore.console;

import static org.apache.juneau.commons.utils.Shorts.*;

import java.util.*;

import jakarta.servlet.http.*;

/**
 * The petstore's language switcher: {@code ?lang=fr} on any console page picks the page language, and a cookie keeps
 * it for the pages after.
 *
 * <p>
 * The console reads the language only from the {@code Accept-Language} request header, so the switcher is a request
 * wrapper (see {@link PetstoreConsoleBoundary}) that answers that header with the chosen tag.  The petstore ships its
 * own strings in English and French only; the console chrome has a bundle for each of the other tags, and the
 * petstore's own text falls back to English for them.
 *
 * <h2 class='section'>Example:</h2>
 * <p class='bjava'>
 * 	<jc>// GET /console/dev/themes?lang=fr  - the page is drawn in French.</jc>
 * 	String <jv>tag</jv> = PetstoreLanguage.<jsm>requested</jsm>(<jv>request</jv>);
 * </p>
 */
public final class PetstoreLanguage {

	/** The cookie that keeps the chosen language. */
	public static final String COOKIE = "petstore-lang";

	/** The query parameter that picks a language. */
	public static final String PARAM = "lang";

	/** The languages offered, keyed by BCP 47 tag, in the order the switcher lists them. */
	public static final Map<String,String> CHOICES = Collections.unmodifiableMap(choices());

	private PetstoreLanguage() {}

	private static Map<String,String> choices() {
		var m = new LinkedHashMap<String,String>();
		m.put("en", "English");
		m.put("fr", "French");
		m.put("es", "Spanish");
		m.put("de", "German");
		m.put("pt", "Portuguese");
		m.put("ja", "Japanese");
		m.put("zh", "Chinese");
		m.put("ko", "Korean");
		m.put("ru", "Russian");
		m.put("ar", "Arabic");
		m.put("he", "Hebrew");
		return m;
	}

	/**
	 * Returns the language a request asks for.
	 *
	 * <p>
	 * The {@code lang} query parameter wins over the cookie.  A value that is not one of {@link #CHOICES} is ignored.
	 *
	 * @param req The request.
	 * @return The tag, or <jk>null</jk> if the request names none of the offered languages.
	 */
	public static String requested(HttpServletRequest req) {
		var p = req.getParameter(PARAM);
		if (nn(p) && CHOICES.containsKey(p))
			return p;
		var cookies = req.getCookies();
		if (nn(cookies))
			for (var c : cookies)
				if (eq(COOKIE, c.getName()) && CHOICES.containsKey(c.getValue()))
					return c.getValue();
		return null;
	}

	/**
	 * Wraps a request so its {@code Accept-Language} header is the given tag.
	 *
	 * @param req The request.
	 * @param tag The tag from {@link #requested(HttpServletRequest)}.
	 * @return The wrapped request.
	 */
	public static HttpServletRequest wrap(HttpServletRequest req, String tag) {
		return new HttpServletRequestWrapper(req) {
			@Override /* HttpServletRequest */
			public String getHeader(String name) {
				return eqic("Accept-Language", name) ? tag : super.getHeader(name);
			}

			@Override /* HttpServletRequest */
			public Enumeration<String> getHeaders(String name) {
				return eqic("Accept-Language", name) ? Collections.enumeration(List.of(tag)) : super.getHeaders(name);
			}
		};
	}

	/**
	 * Remembers a language chosen with the query parameter.
	 *
	 * @param req The request.
	 * @param res The response.
	 * @param tag The tag from {@link #requested(HttpServletRequest)}.
	 */
	public static void remember(HttpServletRequest req, HttpServletResponse res, String tag) {
		var p = req.getParameter(PARAM);
		if (eq(p, tag)) {
			var c = new Cookie(COOKIE, tag);
			c.setPath(PetstoreConsoleBoundary.PATH);
			c.setHttpOnly(true);
			c.setSecure(req.isSecure());
			res.addCookie(c);
		}
	}
}
