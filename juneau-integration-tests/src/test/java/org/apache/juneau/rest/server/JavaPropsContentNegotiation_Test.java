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
package org.apache.juneau.rest.server;

import static org.junit.jupiter.api.Assertions.*;

import org.apache.juneau.*;
import org.apache.juneau.http.*;
import org.apache.juneau.rest.mock.classic.*;
import org.apache.juneau.rest.server.servlet.*;
import org.junit.jupiter.api.*;

/**
 * End-to-end content negotiation for the Java properties format through {@code BasicUniversalConfig}.
 */
class JavaPropsContentNegotiation_Test extends TestBase {

	public static class Item {
		public String name;
		public int count;
	}

	@Rest
	public static class A extends BasicRestServlet {
		private static final long serialVersionUID = 1L;

		@RestGet(path="/item") public Item get() {
			var i = new Item();
			i.name = "x";
			i.count = 3;
			return i;
		}

		@RestPost(path="/item") public String post(@Content Item i) { return i.name + ":" + i.count; }
	}

	private static final MockRestClient a = MockRestClient.buildLax(A.class);

	@Test void a01_acceptJavaProps() throws Exception {
		var body = a.get("/item").accept("text/x-java-properties").run()
			.assertStatus(200)
			.assertHeader("Content-Type").isContains("text/x-java-properties")
			.getContent().asString();
		assertTrue(body.contains("name=x"), body);
		assertTrue(body.contains("count=3"), body);
	}

	@Test void a02_acceptAlias() throws Exception {
		a.get("/item").accept("text/properties").run().assertStatus(200);
	}

	@Test void a03_postJavaProps() throws Exception {
		a.post("/item", "name=y\ncount=7\n").contentType("text/x-java-properties").run()
			.assertStatus(200)
			.assertContent().isContains("y:7");
	}
}
