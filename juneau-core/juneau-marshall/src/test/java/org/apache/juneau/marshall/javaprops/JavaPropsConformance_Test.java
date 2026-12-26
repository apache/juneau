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

import static java.nio.charset.StandardCharsets.*;
import static org.apache.juneau.commons.utils.Shorts.*;
import static org.junit.jupiter.api.Assertions.*;

import java.io.*;
import java.util.*;
import org.junit.jupiter.api.*;

class JavaPropsConformance_Test {

	/** Parser accepts what Properties.store writes, for a spread of tricky values. */
	@Test void a01_parserReadsPropertiesStore() throws Exception {
		var src = new Properties();
		var values = List.of("", " lead", "trail ", "a=b", "a:b", "#x", "!x", "back\\slash", "tab\tnl\ncr\rff\f", "café", "€", "😀", "\u0000");
		for (var i = 0; i < values.size(); i++)
			src.setProperty("k" + i, values.get(i));
		src.setProperty("sp ace=co:lon", "v");
		for (var useStream : new boolean[]{false, true}) {
			var text = new StringWriter();
			var bytes = new ByteArrayOutputStream();
			if (useStream) src.store(bytes, "comment"); else src.store(text, "comment");
			var in = useStream ? new String(bytes.toByteArray(), ISO_8859_1) : text.toString();
			var parsed = JavaPropsParser.DEFAULT.read(in, Map.class);
			// Properties.store writes a "#comment" and "#date" header and keys with escapes; the keys here have no dots
			for (var i = 0; i < values.size(); i++)
				assertEquals(values.get(i), parsed.get("k" + i), "value " + i);
			assertEquals("v", parsed.get("sp ace=co:lon"));
		}
	}

	/** Properties.load accepts what the serializer writes, for flat and nested data. */
	@Test void b01_propertiesLoadReadsSerializerOutput() throws Exception {
		var m = new LinkedHashMap<String,Object>();
		m.put("plain", "v");
		m.put("k e:y", "sp ace");
		m.put("uni", "café € 😀");
		m.put("ctl", "a\tb\nc");
		m.put("nest", Map.of("a", List.of("x", "y")));
		for (var ascii : new boolean[]{false, true}) {
			var out = JavaPropsSerializer.create().asciiEscape(ascii).build().write(m);
			var p = new Properties();
			p.load(new StringReader(out));
			assertEquals("v", p.getProperty("plain"));
			assertEquals("sp ace", p.getProperty("k e:y"));
			assertEquals("café € 😀", p.getProperty("uni"));
			assertEquals("a\tb\nc", p.getProperty("ctl"));
			assertEquals("x", p.getProperty("nest.a[0]"));
			assertEquals("y", p.getProperty("nest.a[1]"));
		}
	}

	/** Same text through both loaders gives the same flat map (comments, continuation, separators). */
	@Test void c01_sameFlatMapAsJdk() throws Exception {
		var text = String.join("\n",
			"# comment", "! comment", "", "   indented = value", "a:b", "c d", "e\\=f=g", "h = long \\", "      continuation",
			"i=\\u0041\\u00e9", "j=back\\\\slash", "k=trailing\\\\", "l=", "m", "");
		var jdk = new Properties();
		jdk.load(new StringReader(text));
		var mine = (Map<?,?>)JavaPropsParser.create().build().read(text, Map.class);
		for (var key : jdk.stringPropertyNames()) {
			if (key.contains("\\") || key.contains("="))
				continue;                           // keys with path metacharacters are covered by JavaPropsPath_Test
			assertEquals(jdk.getProperty(key), ein(mine.get(key)), key);
		}
	}

	@Test void d01_asciiOutputIsIso88591Safe() throws Exception {
		var out = JavaPropsSerializer.create().asciiEscape().build().write(Map.of("k", "€😀"));
		assertTrue(out.chars().allMatch(c -> c < 0x7f));
	}
}
