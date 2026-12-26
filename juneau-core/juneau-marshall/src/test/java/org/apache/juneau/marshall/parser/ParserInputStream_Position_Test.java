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

import static org.junit.jupiter.api.Assertions.*;

import org.apache.juneau.*;
import org.junit.jupiter.api.*;

/**
 * Tests position tracking on {@link ParserInputStream}.
 */
class ParserInputStream_Position_Test extends TestBase {

	@Test void a01_zeroBytesAreCounted() throws Exception {
		try (var pipe = new ParserPipe(new byte[]{0, 0, 1, 0, 2}); var is = new ParserInputStream(pipe)) {
			while (is.read() != -1) { /* drain */ }
			assertEquals(5, is.getPosition().getPosition());
		}
	}
}
