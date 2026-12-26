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
package org.apache.juneau.marshall.jena;

import static org.junit.jupiter.api.Assertions.*;

import java.net.*;

import org.junit.jupiter.api.*;

/**
 * Tests URI scheme handling and null root handling in the RDF serializers.
 */
class RdfSerializer_UriScheme_Test {

	public static class A {
		public URI link;

		public A(URI link) {
			this.link = link;
		}
	}

	@Test void a01_allowedSchemes() {
		assertTrue(RdfSerializerSession.isAllowedUriScheme("http://example.com/a"));
		assertTrue(RdfSerializerSession.isAllowedUriScheme("HTTPS://example.com/a"));
		assertTrue(RdfSerializerSession.isAllowedUriScheme("mailto:a@example.com"));
	}

	@Test void a02_disallowedSchemes() {
		assertFalse(RdfSerializerSession.isAllowedUriScheme("file:///etc/hosts"));
		assertFalse(RdfSerializerSession.isAllowedUriScheme("jar:file:///a.jar!/x"));
		assertFalse(RdfSerializerSession.isAllowedUriScheme("javascript:run()"));
		assertFalse(RdfSerializerSession.isAllowedUriScheme("noscheme"));
	}

	@Test void a03_disallowedSchemeWrittenAsLiteral() throws Exception {
		var s = RdfSerializer.create().xml().build();
		var out = s.write(new A(URI.create("file:///etc/hosts")));
		assertFalse(out.contains("rdf:resource=\"file:"), out);
		assertTrue(out.contains("file:///etc/hosts"), out);
		var ok = s.write(new A(URI.create("http://example.com/a")));
		assertTrue(ok.contains("rdf:resource=\"http://example.com/a"), ok);
	}

	@Test void a04_nullRoot() {
		assertDoesNotThrow(() -> RdfSerializer.create().xml().build().write(null));
		assertDoesNotThrow(() -> RdfSerializer.create().turtle().build().write(null));
	}
}
