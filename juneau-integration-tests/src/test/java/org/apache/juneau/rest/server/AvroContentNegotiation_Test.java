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

import java.io.*;

import org.apache.juneau.*;
import org.apache.juneau.http.*;
import org.apache.juneau.marshall.marshaller.*;
import org.apache.juneau.rest.mock.classic.*;
import org.apache.juneau.rest.server.servlet.*;
import org.junit.jupiter.api.*;

/**
 * End-to-end content negotiation for the Avro format through {@code BasicUniversalConfig}.
 */
class AvroContentNegotiation_Test extends TestBase {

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

	@Test void a01_acceptAvro() throws Exception {
		var bytes = a.get("/item").accept("application/avro").run()
			.assertStatus(200)
			.assertHeader("Content-Type").isContains("application/avro")
			.getContent().asBytes();
		assertEquals('O', bytes[0]);
		assertEquals('b', bytes[1]);
		assertEquals('j', bytes[2]);
		assertEquals(1, bytes[3]);
		var item = Avro.to(bytes, Item.class);
		assertEquals("x", item.name);
		assertEquals(3, item.count);
	}

	@Test void a02_acceptAlias() throws Exception {
		a.get("/item").accept("avro/binary").run().assertStatus(200);
	}

	@Test void a03_postAvro() throws Exception {
		var item = new Item();
		item.name = "y";
		item.count = 7;
		a.post("/item", new ByteArrayInputStream(Avro.of(item))).contentType("application/avro").run()
			.assertStatus(200)
			.assertContent().isContains("y:7");
	}
}
