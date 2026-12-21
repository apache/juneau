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
package org.apache.juneau.parser;

import static org.junit.jupiter.api.Assertions.*;

import java.io.*;

import org.apache.juneau.*;
import org.junit.jupiter.api.*;

class ParserInputStream_Test extends TestBase {

	@Test void a01_positionCountsZeroBytes() throws Exception {
		var is = new ParserInputStream(new ParserPipe(new ByteArrayInputStream(new byte[]{0, 1, 0, 2})));
		assertEquals(0, is.read());
		assertEquals(1, is.read());
		assertEquals(0, is.read());
		assertEquals(3, is.getPosition().getPosition());
		assertEquals(2, is.read());
		assertEquals(-1, is.read());
		assertEquals(4, is.getPosition().getPosition());
	}
}
