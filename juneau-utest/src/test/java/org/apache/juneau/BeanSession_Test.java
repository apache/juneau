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
package org.apache.juneau;

import static org.junit.jupiter.api.Assertions.*;

import java.io.*;
import java.nio.charset.*;

import org.junit.jupiter.api.*;

class BeanSession_Test extends TestBase {

	private static final BeanContext S = BeanContext.DEFAULT;

	@Test void a01_suffixMultipliers() {
		assertEquals(Integer.valueOf(2048), S.convertToType("2K", int.class));
		assertEquals(Long.valueOf(3L * 1024 * 1024), S.convertToType("3M", long.class));
		assertEquals(Short.valueOf((short)4096), S.convertToType("4K", short.class));
	}

	@Test void a02_suffixMultiplierOverflowIsRejected() {
		assertThrows(InvalidDataConversionException.class, () -> S.convertToType("9999G", int.class));
		assertThrows(InvalidDataConversionException.class, () -> S.convertToType("40K", short.class));
	}

	@Test void a03_byteArrayToStringUsesUtf8() throws Exception {
		var in = "café €";
		var b = in.getBytes(StandardCharsets.UTF_8);
		assertEquals(in, S.convertToType(b, String.class));
		var r = S.convertToType(b, Reader.class);
		var buf = new char[100];
		var n = r.read(buf);
		assertEquals(in, new String(buf, 0, n));
	}
}
