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

import static org.junit.jupiter.api.Assertions.*;

import org.apache.juneau.*;
import org.junit.jupiter.api.*;

/**
 * Tests for {@link AvroDatum} value semantics.
 */
class AvroDatum_Test extends TestBase {

	@Test void a01_bytesCompareByContent() {
		var a1 = new AvroDatum.DBytes(new byte[]{1, 2, 3});
		var a2 = new AvroDatum.DBytes(new byte[]{1, 2, 3});
		var b = new AvroDatum.DBytes(new byte[]{1, 2, 4});
		assertEquals(a1, a2);
		assertEquals(a1.hashCode(), a2.hashCode());
		assertNotEquals(a1, b);
		assertEquals("DBytes[value=[1, 2, 3]]", a1.toString());
	}
}
