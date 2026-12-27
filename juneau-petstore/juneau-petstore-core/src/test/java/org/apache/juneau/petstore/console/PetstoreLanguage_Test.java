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

import static org.apache.juneau.bct.BctAssertions.*;
import static org.junit.jupiter.api.Assertions.*;

import java.lang.reflect.*;
import java.util.*;

import org.apache.juneau.*;
import org.apache.juneau.console.*;
import org.junit.jupiter.api.*;

import jakarta.servlet.http.*;

/**
 * The language switcher: which language a request picks, and what the console then reads from the wrapped request.
 */
class PetstoreLanguage_Test extends TestBase {

	/** A request with the given query parameter, cookie and Accept-Language header. */
	private static HttpServletRequest request(String lang, String cookie, String acceptLanguage) {
		return (HttpServletRequest)Proxy.newProxyInstance(PetstoreLanguage_Test.class.getClassLoader(), new Class<?>[]{HttpServletRequest.class}, (proxy, m, args) -> {
			switch (m.getName()) {
				case "getParameter": return "lang".equals(args[0]) ? lang : null;
				case "getCookies": return cookie == null ? null : new Cookie[]{new Cookie(PetstoreLanguage.COOKIE, cookie)};
				case "getHeader": return "Accept-Language".equalsIgnoreCase((String)args[0]) ? acceptLanguage : null;
				case "getHeaders": return Collections.enumeration("Accept-Language".equalsIgnoreCase((String)args[0]) && acceptLanguage != null ? List.of(acceptLanguage) : List.of());
				default: return null;
			}
		});
	}

	@Test void a01_theQueryParameterPicksTheLanguage() {
		assertEquals("fr", PetstoreLanguage.requested(request("fr", null, null)));
	}

	@Test void a02_theCookieKeepsIt() {
		assertEquals("de", PetstoreLanguage.requested(request(null, "de", null)));
	}

	@Test void a03_theParameterBeatsTheCookie() {
		assertEquals("ja", PetstoreLanguage.requested(request("ja", "de", null)));
	}

	@Test void a04_anUnofferedLanguageIsIgnored() {
		assertNull(PetstoreLanguage.requested(request("xx", "yy", null)));
	}

	@Test void a05_everyOfferedLanguageHasAConsoleBundleOrIsEnglishOrFrench() {
		for (var tag : PetstoreLanguage.CHOICES.keySet())
			assertEquals(tag, ConsoleLocale.resolve(tag));
	}

	@Test void a06_theWrappedRequestAnswersTheConsoleLanguage() {
		var wrapped = PetstoreLanguage.wrap(request(null, null, "en-US"), "he");
		assertEquals("he", wrapped.getHeader("accept-language"));
		assertEquals("he", ConsoleLocale.resolve(wrapped.getHeaders("Accept-Language").nextElement()));
		assertTrue(ConsoleLocale.isRtl("he"));
	}

	@Test void a07_otherHeadersPassThrough() {
		var wrapped = PetstoreLanguage.wrap(request(null, null, "en-US"), "fr");
		assertNull(wrapped.getHeader("X-Other"));
	}
}
