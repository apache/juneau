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
package org.apache.juneau.marshall.msgpack;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;

import org.apache.juneau.marshall.cbor.*;
import org.junit.jupiter.api.*;

/**
 * Tests that MessagePack and CBOR parsers consume array and map values of ignored properties completely,
 * so the properties that follow are still read from the right position.
 */
class BinaryParser_UnknownContainerSkip_Test {

	public static class Bean {
		public String name;
		public String after;
	}

	private static Map<String,Object> input() {
		var m = new LinkedHashMap<String,Object>();
		m.put("name", "n");
		m.put("skipList", List.of(1, 2, List.of("a", "b"), Map.of("k", "v")));
		m.put("skipMap", Map.of("x", List.of(1, 2), "y", Map.of("z", "w")));
		m.put("skipScalar", "s");
		m.put("after", "done");
		return m;
	}

	@Test void a01_msgpack_unknownContainers_consumed() throws Exception {
		var b = MsgPackSerializer.DEFAULT.write(input());
		var p = MsgPackParser.create().ignoreUnknownBeanProperties().build();
		var r = p.read(b, Bean.class);
		assertEquals("n", r.name);
		assertEquals("done", r.after);
	}

	@Test void a02_cbor_unknownContainers_consumed() throws Exception {
		var b = CborSerializer.DEFAULT.write(input());
		var p = CborParser.create().ignoreUnknownBeanProperties().build();
		var r = p.read(b, Bean.class);
		assertEquals("n", r.name);
		assertEquals("done", r.after);
	}
}
