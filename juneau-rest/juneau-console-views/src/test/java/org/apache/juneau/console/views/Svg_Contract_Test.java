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
package org.apache.juneau.console.views;

import static java.nio.charset.StandardCharsets.*;
import static org.junit.jupiter.api.Assertions.*;

import java.io.*;
import java.util.*;
import java.util.regex.*;

import org.apache.juneau.*;
import org.junit.jupiter.api.*;

/** Source-level contracts of the SVG drawing kit that need no Node: token parity with the charts runtime and sink-free source. */
class Svg_Contract_Test extends TestBase {

	private static final String CHARTS_JS = "/org/apache/juneau/console/juneau-charts.js";
	private static final Pattern ENTRY = Pattern.compile("\"(--[a-z0-9-]+)\":\\s*\"([^\"]+)\"");

	private static String read(String resource) throws IOException {
		try (var in = Svg_Contract_Test.class.getResourceAsStream(resource)) {
			assertNotNull(in, resource);
			return new String(in.readAllBytes(), UTF_8);
		}
	}

	private static Map<String,String> block(String source, String opener) {
		var start = source.indexOf(opener);
		assertTrue(start >= 0, "missing " + opener);
		var end = source.indexOf("});", start);
		assertTrue(end > start, "unterminated " + opener);
		var m = ENTRY.matcher(source.substring(start, end));
		var out = new TreeMap<String,String>();
		while (m.find())
			out.put(m.group(1), m.group(2));
		return out;
	}

	@Test void a01_tokensEqualChartsTokenFallbacks() throws Exception {
		var charts = block(read(CHARTS_JS), "const TOKEN_FALLBACKS = Object.freeze({");
		var svg = block(read(ViewsMixin.SVG_JS_RESOURCE), "const TOKENS = Object.freeze({");
		assertFalse(charts.isEmpty());
		assertEquals(charts, svg);
	}

	@Test void b01_sourceHasNoMarkupSinks() throws Exception {
		var js = read(ViewsMixin.SVG_JS_RESOURCE);
		for (var sink : List.of("innerHTML", "outerHTML", "insertAdjacentHTML", "document.write"))
			assertFalse(js.contains(sink), sink);
	}

	@Test void c01_kitCarriesALoadTwiceGuard() throws Exception {
		var js = read(ViewsMixin.SVG_JS_RESOURCE);
		assertTrue(js.contains("if (G.JuneauSvg) {"));
		assertTrue(js.contains("return;   // load-twice guard"));
	}
}
