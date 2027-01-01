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
package org.apache.juneau.marshall.yaml;

import static org.junit.jupiter.api.Assertions.*;

import java.net.*;
import java.util.*;

import org.apache.juneau.*;
import org.apache.juneau.marshall.*;
import org.junit.jupiter.api.*;

/**
 * Tests URI scalars written by {@link YamlSerializer}.
 */
class YamlWriter_Uri_Test extends TestBase {

	@Test void a01_safeUriWrittenPlain() throws Exception {
		var out = YamlSerializer.DEFAULT.write(Map.of("u", URI.create("foo/bar")));
		assertTrue(out.contains("u: foo/bar"), out);
	}

	@Test void a02_uriNeedingQuotesStaysQuoted() throws Exception {
		var out = YamlSerializer.DEFAULT.write(Map.of("u", URI.create("http://x/a#b")));
		assertTrue(out.contains("'http://x/a#b'") || out.contains("\"http://x/a#b\""), out);
	}

	@Test void a03_uriRoundTrips() throws Exception {
		var m = Map.of("u", URI.create("foo/bar"));
		var back = YamlParser.DEFAULT.read(YamlSerializer.DEFAULT.write(m), Map.class, String.class, URI.class);
		assertEquals(m, back);
	}


	@Test void b01_nullUriWrittenQuoted() throws Exception {
		var sw = new java.io.StringWriter();
		var r = UriResolver.of(UriResolution.NONE, UriRelativity.RESOURCE, UriContext.DEFAULT);
		new YamlWriter(sw, false, -1, false, r).uriValue(null);
		assertFalse(sw.toString().isEmpty());
	}
}
