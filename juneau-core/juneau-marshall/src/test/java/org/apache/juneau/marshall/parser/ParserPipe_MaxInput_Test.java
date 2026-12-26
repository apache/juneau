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
package org.apache.juneau.marshall.parser;

import static org.apache.juneau.bct.BctAssertions.assertSize;
import static org.junit.jupiter.api.Assertions.*;

import java.io.*;
import java.util.*;

import org.apache.juneau.*;
import org.apache.juneau.marshall.json.*;
import org.junit.jupiter.api.*;

/**
 * Tests the parser-level maximum input size.
 */
@SuppressWarnings({
	"resource" // The pipes wrap synthetic in-memory streams that hold nothing to release.
})
class ParserPipe_MaxInput_Test extends TestBase {

	private static InputStream endless() {
		return new InputStream() {
			@Override public int read() { return ' '; }
			@Override public int read(byte[] b, int off, int len) {
				Arrays.fill(b, off, off + len, (byte)' ');
				return len;
			}
		};
	}

	@Test void a01_stream_overCap() {
		var pipe = new ParserPipe(endless()).setMaxInput(1000);
		assertThrows(IOException.class, pipe::asString);
	}

	@Test void a02_reader_overCap() {
		var pipe = new ParserPipe(new InputStreamReader(endless())).setMaxInput(1000);
		assertThrows(IOException.class, pipe::asString);
	}

	@Test void a03_bytes_overCap() {
		var pipe = new ParserPipe(new byte[2000], false, false, false, false, null).setMaxInput(1000);
		assertThrows(IOException.class, pipe::getReader);
	}

	@Test void a04_underCap() throws Exception {
		var pipe = new ParserPipe(new ByteArrayInputStream("abc".getBytes()), false, false, false, false, null).setMaxInput(1000);
		assertEquals("abc", pipe.asString());
	}

	@Test void a05_noCap() throws Exception {
		var pipe = new ParserPipe(new ByteArrayInputStream(new byte[5000]), false, false, false, false, null).setMaxInput(0);
		assertEquals(5000, pipe.asString().length());
	}

	@Test void b01_parserSetting_overCap() {
		var p = JsonParser.create().maxInput(10).build();
		var in = new ByteArrayInputStream("[1,2,3,4,5,6,7,8,9,10,11,12]".getBytes());
		assertThrows(Exception.class, () -> p.read(in, Object.class));
	}

	@Test void b02_parserSetting_underCap() throws Exception {
		var p = JsonParser.create().maxInput(100).build();
		var in = new ByteArrayInputStream("[1,2,3]".getBytes());
		assertSize(3, p.read(in, Object.class));
	}
}
