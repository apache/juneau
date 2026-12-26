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
package org.apache.juneau.marshaller;

import static org.apache.juneau.bct.BctAssertions.*;
import static org.junit.jupiter.api.Assertions.*;

import java.io.*;
import java.util.*;

import org.apache.juneau.*;
import org.apache.juneau.marshall.marshaller.*;
import org.junit.jupiter.api.*;

@SuppressWarnings({
	"unchecked" // Parser returns Object; cast to Map in tests
})
class JavaProps_Test extends TestBase {

	@Test
	void a01_of() throws Exception {
		var a = new LinkedHashMap<String,Object>();
		a.put("name", "test");
		a.put("count", 42);
		assertEquals("name=test\ncount=42\n", JavaProps.of(a));
	}

	@Test
	void a02_to() throws Exception {
		var m = (Map<String,Object>)JavaProps.to("name = Alice\nage = 30", Map.class, String.class, Object.class);
		assertBean(m, "name,age", "Alice,30");
	}

	@Test
	void a03_toClass() throws Exception {
		assertEquals("hello", JavaProps.to("=hello", String.class));
	}

	@Test
	void a04_toReader() throws Exception {
		var m = (Map<String,Object>)JavaProps.to(new StringReader("a=1"), Map.class, String.class, Object.class);
		assertBean(m, "a", "1");
		assertEquals("1", JavaProps.to(new StringReader("=1"), String.class));
	}

	@Test
	void a05_ofWriter() throws Exception {
		var w = new StringWriter();
		JavaProps.of(Map.of("k", "v"), w);
		assertEquals("k=v\n", w.toString());
	}

	@Test
	void a06_readable() throws Exception {
		assertEquals("k = v\n", JavaPropsR.of(Map.of("k", "v")));
		var m = (Map<String,Object>)JavaPropsR.to("k = v", Map.class, String.class, Object.class);
		assertBean(m, "k", "v");
		assertEquals("v", JavaPropsR.to("=v", String.class));
	}

	@Test
	void a07_readFailure() {
		assertThrows(org.apache.juneau.marshall.parser.ParseException.class, () -> JavaProps.to(new Reader() {
			@Override public int read(char[] b, int o, int l) throws IOException { throw new IOException("boom"); }
			@Override public void close() { /* no-op */ }
		}, String.class));
	}

	@Test
	void a08_writeFailure() {
		assertThrows(org.apache.juneau.marshall.serializer.SerializeException.class, () -> JavaProps.of("x", new Writer() {
			@Override public void write(char[] b, int o, int l) throws IOException { throw new IOException("boom"); }
			@Override public void flush() throws IOException { throw new IOException("boom"); }
			@Override public void close() { /* no-op */ }
		}));
	}
}
