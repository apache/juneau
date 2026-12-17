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
 * Tests that XMLTEXT content reconstructed by the parser keeps text and attribute values as data.
 */
class XmlParser_XmlTextEscaping_Test extends TestBase {

	public static class A {
		@Xml(format=XmlFormat.XMLTEXT)
		public String b;
	}

	@Test void a01_textEscaped() throws Exception {
		var a = XmlParser.DEFAULT.read("<A>x &lt;i&gt;y&lt;/i&gt; &amp; z<e>w</e></A>", A.class);
		assertEquals("x &lt;i&gt;y&lt;/i&gt; &amp; z<e>w</e>", a.b);
	}

	@Test void a02_attributeEscaped() throws Exception {
		var a = XmlParser.DEFAULT.read("<A><e k=\"1&apos; o=&apos;2&lt;\">w</e></A>", A.class);
		assertEquals("<e k='1&apos; o=&apos;2&lt;'>w</e>", a.b);
	}
}
