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
package org.apache.juneau.marshall.xml;

import static org.junit.jupiter.api.Assertions.*;

import org.apache.juneau.*;
import org.junit.jupiter.api.*;

/**
 * Tests that markup reconstructed by the parser uses local attribute names and escaped text.
 */
class XmlParser_ReconstructedMarkup_Test extends TestBase {

	public static class A {
		@Xml(format=XmlFormat.XMLTEXT)
		public String b;
	}

	public static class T {
		@Xml(format=XmlFormat.TEXT)
		public String b;
	}

	@Test void a01_namespacedAttribute_usesLocalName() throws Exception {
		var a = XmlParser.DEFAULT.read("<A xmlns:p=\"http://other.example/ns\"><e p:k=\"1\">w</e></A>", A.class);
		assertEquals("<e k='1'>w</e>", a.b);
	}

	@Test void a02_nestedTextIsEscaped() throws Exception {
		var t = XmlParser.DEFAULT.read("<T><e>1 &lt; 2 &amp; 3</e></T>", T.class);
		assertEquals("<e>1 &lt; 2 &amp; 3</e>", t.b);
	}
}
