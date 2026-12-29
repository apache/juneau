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

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;

import org.apache.juneau.*;
import org.apache.juneau.marshall.marshaller.*;
import org.apache.juneau.rest.mock.classic.*;
import org.apache.juneau.rest.server.*;
import org.apache.juneau.rest.server.servlet.*;
import org.junit.jupiter.api.*;

/** Serving test for {@link SearchMixin}. */
@SuppressWarnings({
	"unchecked", // JSON maps
	"resource" // Mock client held in a static field
})
class SearchMixin_Test extends TestBase {

	private static final List<String> NAMES = List.of("Acme", "Acme East", "Apex");

	@Rest
	public static class R extends BasicRestServlet implements SearchMixin {
		private static final long serialVersionUID = 1L;

		@Override public SearchDef searchDef() {
			return SearchDef.create().minChars(1).limit(2).source(SearchSource.of("accounts", "Accounts", (req, q, limit) -> {
				var out = new ArrayList<SearchHit>();
				for (var n : NAMES) {
					if (n.toLowerCase().contains(q.toLowerCase()))
						out.add(new SearchHit(n, n, null, "/accounts/" + n.replace(' ', '-')));
				}
				return out;
			})).build();
		}
	}

	private static final MockRestClient c = MockRestClient.buildLax(R.class);

	private static Map<String,Object> get(String path, int status) throws Exception {
		var r = c.get(path).header("Accept", "application/json").run().assertStatus(status);
		assertEquals("private, no-store", r.getStringHeader("Cache-Control").orElse(null));
		return Json.to(r.getContent().asString(), Map.class);
	}

	@Test void a01_groupsShape() throws Exception {
		var m = get("/search?q=ac", 200);
		var g = ((List<Map<String,Object>>) m.get("groups")).get(0);
		assertEquals("accounts", g.get("id"));
		assertEquals("Accounts", g.get("label"));
		assertEquals(2, ((List<?>) g.get("hits")).size());
		assertNull(g.get("more"));
		var h = ((List<Map<String,Object>>) g.get("hits")).get(0);
		assertEquals("/accounts/Acme", h.get("href"));
	}

	@Test void a02_moreFlag() throws Exception {
		var g = ((List<Map<String,Object>>) get("/search?q=a", 200).get("groups")).get(0);
		assertEquals(2, ((List<?>) g.get("hits")).size());
		assertEquals(true, g.get("more"));
	}

	@Test void a03_limitParam() throws Exception {
		var g = ((List<Map<String,Object>>) get("/search?q=a&limit=1", 200).get("groups")).get(0);
		assertEquals(1, ((List<?>) g.get("hits")).size());
	}

	@Test void a04_blankQueryEmpty() throws Exception {
		assertEquals(0, ((List<?>) get("/search?q=", 200).get("groups")).size());
		assertEquals(0, ((List<?>) get("/search", 200).get("groups")).size());
	}

	@Test void a06_badLimitUsesDefault() throws Exception {
		var g = ((List<Map<String,Object>>) get("/search?q=a&limit=zz", 200).get("groups")).get(0);
		assertEquals(2, ((List<?>) g.get("hits")).size());
	}

	@Test void a05_tooLongIs400() throws Exception {
		c.get("/search?q=" + "a".repeat(101)).header("Accept", "application/json").run().assertStatus(400);
	}
}
