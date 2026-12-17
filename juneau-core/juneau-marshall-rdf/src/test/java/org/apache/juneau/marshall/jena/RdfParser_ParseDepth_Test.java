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

import java.nio.charset.*;

import org.apache.juneau.*;
import org.apache.juneau.marshall.parser.*;
import org.junit.jupiter.api.*;

/**
 * Nesting-depth and malformed-input tests for {@link RdfParserSession} and {@link RdfStreamParserSession}.
 *
 * @since 10.0.0
 */
class RdfParser_ParseDepth_Test extends TestBase {

	private static final String P = "<http://other.example/p>";

	private static String chain(int links) {
		var sb = new StringBuilder();
		for (var i = 0; i < links; i++)
			sb.append("_:n").append(i).append(' ').append(P).append(" _:n").append(i + 1).append(" .\n");
		sb.append("_:n").append(links).append(' ').append(P).append(" \"end\" .\n");
		return sb.toString();
	}

	@Test void a01_textParser_deepChain_failsWithParseException() {
		var parser = RdfParser.create().language("N-TRIPLE").build();
		var input = chain(1500);
		var e = assertThrows(ParseException.class, () -> parser.read(input, Object.class));
		assertTrue(String.valueOf(e.getMessage()).contains("Maximum parse depth exceeded"), e.getMessage());
	}

	@Test void a02_textParser_shallowChain_stillParses() throws Exception {
		var parser = RdfParser.create().language("N-TRIPLE").build();
		assertNotNull(parser.read(chain(10), Object.class));
	}

	@Test void a03_streamParser_deepChain_failsWithParseException() {
		var parser = RdfStreamParser.create().language("N-TRIPLES").build();
		var input = chain(1500).getBytes(StandardCharsets.UTF_8);
		var e = assertThrows(ParseException.class, () -> parser.read(input, Object.class));
		assertTrue(String.valueOf(e.getMessage()).contains("Maximum parse depth exceeded"), e.getMessage());
	}

	@Test void a04_streamParser_shallowChain_stillParses() throws Exception {
		var parser = RdfStreamParser.create().language("N-TRIPLES").build();
		assertNotNull(parser.read(chain(10).getBytes(StandardCharsets.UTF_8), Object.class));
	}

	@Test void a05_streamParser_malformedBase64_failsWithParseException() {
		var parser = RdfStreamParser.create().language("N-TRIPLES").build();
		var input = "<http://other.example/r> <http://www.w3.org/1999/02/22-rdf-syntax-ns#value> \"***\" .\n".getBytes(StandardCharsets.UTF_8);
		assertThrows(ParseException.class, () -> parser.read(input, byte[].class));
	}
}
