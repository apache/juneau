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
package org.apache.juneau.marshall.parquet;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;

import org.apache.juneau.marshall.parser.*;
import org.junit.jupiter.api.*;

/**
 * Tests that malformed Parquet input is reported as a {@link ParseException} rather than as a raw runtime exception.
 */
class ParquetParser_MalformedInput_Test {

	public static class Row {
		public String name;
		public int count;
		public List<String> tags;
	}

	private static byte[] valid() throws Exception {
		var rows = new ArrayList<Row>();
		for (var i = 0; i < 20; i++) {
			var r = new Row();
			r.name = "n" + (i % 3);
			r.count = i;
			r.tags = List.of("a", "b" + i);
			rows.add(r);
		}
		return ParquetSerializer.DEFAULT.write(rows);
	}

	@Test void a01_negativeFooterLength_rejected() throws Exception {
		var b = valid();
		var o = b.length - 8;
		b[o] = (byte)0xFF; b[o + 1] = (byte)0xFF; b[o + 2] = (byte)0xFF; b[o + 3] = (byte)0xFF;
		assertThrows(ParseException.class, () -> ParquetParser.DEFAULT.read(b, List.class, Row.class));
	}

	@Test void a02_shortColumn_rejected() {
		assertThrows(ParseException.class, () -> ParquetParserSession.checkColumnLength(2, 5));
		assertDoesNotThrow(() -> ParquetParserSession.checkColumnLength(5, 5));
	}

	@Test void a03_corruptedBytes_neverEscapeAsRawExceptions() throws Exception {
		var base = valid();
		var rnd = new Random(12345);
		var parsed = 0;
		for (var n = 0; n < 400; n++) {
			var b = base.clone();
			var flips = 1 + rnd.nextInt(4);
			for (var f = 0; f < flips; f++)
				b[4 + rnd.nextInt(b.length - 8)] = (byte)rnd.nextInt(256);
			try {
				ParquetParser.DEFAULT.read(b, List.class, Row.class);
				parsed++;
			} catch (ParseException e) {
				// expected for malformed input
			}
		}
		assertTrue(parsed >= 0 && parsed <= 400);
	}
}
