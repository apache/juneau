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
package org.apache.juneau.marshall.soap;

import static org.junit.jupiter.api.Assertions.*;

import org.apache.juneau.*;
import org.junit.jupiter.api.*;

/**
 * Tests {@link SoapXmlSerializer.Builder#soapAction(String)} value validation.
 */
class SoapXmlSerializer_Test extends TestBase {

	@Test void a01_plainValueAccepted() {
		var s = SoapXmlSerializer.create().soapAction("urn:my-action").build();
		assertEquals("urn:my-action", s.getSoapAction());
	}

	@Test void a02_lineBreakInValueRejected() {
		var b = SoapXmlSerializer.create();
		assertThrows(IllegalArgumentException.class, () -> b.soapAction("a\r\nb: c"));
		assertThrows(IllegalArgumentException.class, () -> b.soapAction("a\nb"));
		assertThrows(IllegalArgumentException.class, () -> b.soapAction("a\rb"));
	}
}
