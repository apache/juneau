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
package org.apache.juneau.marshall.httppart;

import static org.apache.juneau.marshall.httppart.HttpPartSchema.*;
import static org.junit.jupiter.api.Assertions.*;

import java.util.*;

import org.apache.juneau.marshall.oapi.*;
import org.junit.jupiter.api.*;

/**
 * List elements that contain the list delimiter must read back as the same elements.
 */
class OpenApiPart_DelimiterInElement_Test {

	private static final OpenApiSerializerSession S = OpenApiSerializer.DEFAULT.getSession();
	private static final OpenApiParserSession P = OpenApiParser.DEFAULT.getSession();

	private static void roundTrip(HttpPartSchema schema, List<String> in) throws Exception {
		var text = S.write(null, schema, in);
		var out = P.read(null, schema, text, P.getClassMeta(List.class, String.class));
		assertEquals(in, out, text);
	}

	@Test void a01_spaceSeparated() throws Exception {
		roundTrip(T_ARRAY_SSV, List.of("a b", "c", "d\"e", "f'g", "h\\i"));
	}

	@Test void a02_tabSeparated() throws Exception {
		roundTrip(T_ARRAY_TSV, List.of("a\tb", "c", "d\\e"));
	}

	@Test void a03_plainElementsUnchanged() throws Exception {
		assertEquals("foo bar", S.write(null, T_ARRAY_SSV, List.of("foo", "bar")));
		assertEquals("foo\tbar", S.write(null, T_ARRAY_TSV, List.of("foo", "bar")));
	}
}
