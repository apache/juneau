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
import org.apache.juneau.console.datatables.*;
import org.apache.juneau.marshall.marshaller.*;
import org.junit.jupiter.api.*;

/** The export request envelope. */
class ExportRequest_Test extends TestBase {

	@Test void a01_parsesTheEnvelopeWithTheTablesOwnRequest() throws Exception {
		var json = "{\"format\":\"csv\",\"columns\":[\"id\",\"name\"],\"request\":{\"draw\":3,\"start\":0,\"length\":25,\"search\":{\"value\":\"x\",\"regex\":false}}}";
		var req = Json.to(json, ExportRequest.class);
		assertEquals("csv", req.getFormat());
		assertEquals(List.of("id", "name"), req.getColumns());
		assertEquals(3, req.getRequest().getDraw());
		assertEquals("x", req.getRequest().getSearch().getValue());
	}

	@Test void a02_settersAreFluent() {
		var dt = new DataTablesRequest();
		var req = new ExportRequest().setFormat("json").setColumns(List.of("id")).setRequest(dt);
		assertEquals("json", req.getFormat());
		assertEquals(List.of("id"), req.getColumns());
		assertSame(dt, req.getRequest());
	}

	@Test void a03_absentFieldsAreNull() throws Exception {
		var req = Json.to("{}", ExportRequest.class);
		assertNull(req.getFormat());
		assertNull(req.getColumns());
		assertNull(req.getRequest());
	}

	@Test void a04_roundTripsThroughJson() throws Exception {
		var req = new ExportRequest().setFormat("ndjson").setColumns(List.of("a", "b")).setRequest(new DataTablesRequest().setLength(10));
		var back = Json.to(Json.of(req), ExportRequest.class);
		assertEquals("ndjson", back.getFormat());
		assertEquals(List.of("a", "b"), back.getColumns());
		assertEquals(10, back.getRequest().getLength());
	}
}
