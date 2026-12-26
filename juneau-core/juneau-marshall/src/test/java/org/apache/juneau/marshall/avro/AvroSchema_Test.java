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
package org.apache.juneau.marshall.avro;

import static org.apache.juneau.BasicTestUtils.*;
import static org.junit.jupiter.api.Assertions.*;

import java.io.*;

import org.apache.juneau.*;
import org.apache.juneau.marshall.avro.AvroSchema.*;
import org.junit.jupiter.api.*;

/**
 * Tests for parsing and emitting Avro schema JSON.
 */
class AvroSchema_Test extends TestBase {

	private static void bad(String msg, String json) {
		assertThrowsWithMessage(IOException.class, msg, () -> AvroSchema.parse(json));
	}

	@Test void a01_primitives() throws Exception {
		for (var n : new String[]{"null", "boolean", "int", "long", "float", "double", "bytes", "string"}) {
			var s = AvroSchema.parse("\"" + n + "\"");
			assertInstanceOf(Prim.class, s.root());
			assertEquals("\"" + n + "\"", s.toJson());
		}
		assertEquals(AvroSchema.Kind.LONG, ((Prim)AvroSchema.parse("{\"type\":\"long\"}").root()).kind());
	}

	@Test void a02_complex() throws Exception {
		var json = "{\"type\":\"record\",\"name\":\"R\",\"namespace\":\"a.b\",\"fields\":["
			+ "{\"name\":\"x\",\"type\":[\"null\",\"int\"]},"
			+ "{\"name\":\"l\",\"type\":{\"type\":\"array\",\"items\":\"string\"}},"
			+ "{\"name\":\"m\",\"type\":{\"type\":\"map\",\"values\":\"long\"}},"
			+ "{\"name\":\"e\",\"type\":{\"type\":\"enum\",\"name\":\"E\",\"symbols\":[\"A\",\"B\"]}},"
			+ "{\"name\":\"f\",\"type\":{\"type\":\"fixed\",\"name\":\"F\",\"size\":4}},"
			+ "{\"name\":\"e2\",\"type\":\"E\"},"
			+ "{\"name\":\"self\",\"type\":[\"null\",\"R\"]}]}";
		var s = AvroSchema.parse(json);
		assertEquals(3, s.names().size());
		assertNotNull(s.named("a.b.R"));
		assertNotNull(s.named("a.b.E"));
		assertNotNull(s.named("a.b.F"));
		assertNull(s.named("nope"));
		// re-emitted JSON parses to the same names and re-emits identically
		var out = s.toJson();
		var s2 = AvroSchema.parse(out);
		assertEquals(out, s2.toJson());
		assertEquals(s.names().keySet(), s2.names().keySet());
		assertEquals(10, s.minBytes(new Ref("a.b.R")));
	}

	@Test void a03_minBytes() throws Exception {
		var s = AvroSchema.parse("{\"type\":\"record\",\"name\":\"R\",\"fields\":["
			+ "{\"name\":\"a\",\"type\":\"null\"},{\"name\":\"b\",\"type\":\"float\"},{\"name\":\"c\",\"type\":\"double\"},"
			+ "{\"name\":\"d\",\"type\":{\"type\":\"fixed\",\"name\":\"F\",\"size\":3}},{\"name\":\"e\",\"type\":{\"type\":\"enum\",\"name\":\"E\",\"symbols\":[\"A\"]}},"
			+ "{\"name\":\"s\",\"type\":\"string\"},{\"name\":\"r\",\"type\":[\"null\",\"R\"]}]}");
		assertEquals(0 + 4 + 8 + 3 + 1 + 1 + 1, s.minBytes(s.root()));
		assertEquals(0, s.minBytes(AvroSchema.NULL));
		assertEquals(1, s.minBytes(new Arr(AvroSchema.NULL)));
		var rec = AvroSchema.parse("{\"type\":\"record\",\"name\":\"N\",\"fields\":[{\"name\":\"n\",\"type\":\"N\"}]}");
		assertEquals(1, rec.minBytes(rec.root()));
	}

	@Test void a04_names() {
		assertTrue(AvroSchema.isValidName("a_B1"));
		assertFalse(AvroSchema.isValidName(""));
		assertFalse(AvroSchema.isValidName("1a"));
		assertFalse(AvroSchema.isValidName("a-b"));
		assertTrue(AvroSchema.isValidNamespace(""));
		assertTrue(AvroSchema.isValidNamespace("a.b"));
		assertFalse(AvroSchema.isValidNamespace("a..b"));
	}

	@Test void a05_namespaceResolution() throws Exception {
		var s = AvroSchema.parse("{\"type\":\"record\",\"name\":\"x.y.Outer\",\"fields\":["
			+ "{\"name\":\"e\",\"type\":{\"type\":\"enum\",\"name\":\"E\",\"symbols\":[\"A\"]}},"
			+ "{\"name\":\"e2\",\"type\":\"x.y.E\"},{\"name\":\"e3\",\"type\":\"E\"}]}");
		assertNotNull(s.named("x.y.E"));
		var t = AvroSchema.parse("[{\"type\":\"enum\",\"name\":\"E\",\"symbols\":[\"A\"]},{\"type\":\"record\",\"name\":\"R\",\"fields\":[]}]");
		assertInstanceOf(Union.class, t.root());
		var u = AvroSchema.parse("{\"type\":\"record\",\"name\":\"R\",\"fields\":[{\"name\":\"a\",\"type\":{\"type\":\"enum\",\"name\":\"E\",\"namespace\":\"n\",\"symbols\":[\"A\"]}},{\"name\":\"b\",\"type\":\"n.E\"}]}");
		assertNotNull(u.named("n.E"));
		// resolve with a dotted name that is not defined
		bad("Undefined", "{\"type\":\"record\",\"name\":\"R\",\"fields\":[{\"name\":\"a\",\"type\":\"p.Q\"}]}");
		// namespace-qualified lookup that falls back to the global name
		var g = AvroSchema.parse("[{\"type\":\"enum\",\"name\":\"G\",\"symbols\":[\"A\"]},{\"type\":\"record\",\"name\":\"R\",\"namespace\":\"ns\",\"fields\":[{\"name\":\"a\",\"type\":\"G\"}]}]");
		assertNotNull(g.named("G"));
	}

	@Test void b01_errors() {
		bad("Invalid Avro schema JSON", "{");
		bad("expected string, array or object", "5");
		bad("at least one branch", "[]");
		bad("directly contain a union", "[[\"int\"],\"string\"]");
		bad("duplicate branch type", "[\"int\",\"int\"]");
		bad("duplicate branch type", "[{\"type\":\"array\",\"items\":\"int\"},{\"type\":\"array\",\"items\":\"long\"}]");
		bad("duplicate branch type", "[{\"type\":\"map\",\"values\":\"int\"},{\"type\":\"map\",\"values\":\"long\"}]");
		bad("duplicate branch type", "[{\"type\":\"enum\",\"name\":\"E\",\"symbols\":[\"A\"]},\"E\"]");
		bad("missing a string 'type'", "{}");
		bad("missing 'items'", "{\"type\":\"array\"}");
		bad("missing 'values'", "{\"type\":\"map\"}");
		bad("missing a string 'name'", "{\"type\":\"enum\",\"symbols\":[]}");
		bad("must be a string", "{\"type\":\"enum\",\"name\":\"E\",\"namespace\":5,\"symbols\":[]}");
		bad("Invalid Avro name", "{\"type\":\"enum\",\"name\":\"1E\",\"symbols\":[]}");
		bad("Invalid Avro namespace", "{\"type\":\"enum\",\"name\":\"E\",\"namespace\":\"a..b\",\"symbols\":[]}");
		bad("Cannot redefine", "{\"type\":\"enum\",\"name\":\"int\",\"symbols\":[]}");
		bad("Duplicate Avro named type", "[{\"type\":\"enum\",\"name\":\"E\",\"symbols\":[]},{\"type\":\"enum\",\"name\":\"E\",\"symbols\":[]}]");
	}

	@Test void b01b_errorsStructure() {
		bad("missing 'fields'", "{\"type\":\"record\",\"name\":\"R\"}");
		bad("field must be an object", "{\"type\":\"record\",\"name\":\"R\",\"fields\":[1]}");
		bad("Invalid Avro field name", "{\"type\":\"record\",\"name\":\"R\",\"fields\":[{\"name\":\"a-b\",\"type\":\"int\"}]}");
		bad("Invalid Avro field name", "{\"type\":\"record\",\"name\":\"R\",\"fields\":[{\"name\":5,\"type\":\"int\"}]}");
		bad("Duplicate Avro field", "{\"type\":\"record\",\"name\":\"R\",\"fields\":[{\"name\":\"a\",\"type\":\"int\"},{\"name\":\"a\",\"type\":\"int\"}]}");
		bad("missing 'type'", "{\"type\":\"record\",\"name\":\"R\",\"fields\":[{\"name\":\"a\"}]}");
		bad("missing 'symbols'", "{\"type\":\"enum\",\"name\":\"E\"}");
		bad("Invalid Avro enum symbol", "{\"type\":\"enum\",\"name\":\"E\",\"symbols\":[\"a-b\"]}");
		bad("Invalid Avro enum symbol", "{\"type\":\"enum\",\"name\":\"E\",\"symbols\":[1]}");
		bad("Duplicate Avro enum symbol", "{\"type\":\"enum\",\"name\":\"E\",\"symbols\":[\"A\",\"A\"]}");
		bad("integer 'size'", "{\"type\":\"fixed\",\"name\":\"F\"}");
		bad("integer 'size'", "{\"type\":\"fixed\",\"name\":\"F\",\"size\":1.5}");
		bad("Invalid Avro fixed size", "{\"type\":\"fixed\",\"name\":\"F\",\"size\":-1}");
		bad("Invalid Avro fixed size", "{\"type\":\"fixed\",\"name\":\"F\",\"size\":999999999}");
		bad("Undefined Avro schema name", "{\"type\":\"nope\"}");
	}

	@Test void b02_depthLimit() throws Exception {
		var sb = new StringBuilder();
		for (var i = 0; i < 70; i++)
			sb.append("{\"type\":\"array\",\"items\":");
		sb.append("\"int\"");
		for (var i = 0; i < 70; i++)
			sb.append('}');
		bad("nesting exceeds", sb.toString());
		var ok = new StringBuilder();
		for (var i = 0; i < 20; i++)
			ok.append("{\"type\":\"array\",\"items\":");
		ok.append("\"int\"");
		for (var i = 0; i < 20; i++)
			ok.append('}');
		assertNotNull(AvroSchema.parse(ok.toString()));
	}

	@Test void b03_namedTypeLimit() {
		var sb = new StringBuilder("[");
		for (var i = 0; i <= AvroSchema.MAX_NAMED_TYPES; i++) {
			if (i > 0)
				sb.append(',');
			sb.append("{\"type\":\"fixed\",\"name\":\"F").append(i).append("\",\"size\":0}");
		}
		sb.append(']');
		bad("more than", sb.toString());
	}
}
