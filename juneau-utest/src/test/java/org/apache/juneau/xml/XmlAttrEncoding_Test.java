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
package org.apache.juneau.xml;

import static org.apache.juneau.xml.annotation.XmlFormat.*;
import static org.junit.jupiter.api.Assertions.*;

import java.io.*;
import java.util.*;

import org.apache.juneau.*;
import org.apache.juneau.xml.annotation.*;
import org.junit.jupiter.api.*;

class XmlAttrEncoding_Test extends TestBase {

	public static class A {
		@Xml(format=ATTR) public String a = "x\"y'z<w&";
	}

	public static class B {
		@Xml(format=ATTRS) public Map<String,String> m = new LinkedHashMap<>();
	}

	@Test void a01_attrValueIsEncoded() throws Exception {
		var s = XmlSerializer.create().sq().build().serialize(new A());
		assertTrue(s.contains("a='x&quot;y&apos;z&lt;w&amp;'"), s);
	}

	@Test void a02_attrsMapKeysAndValuesAreEncoded() throws Exception {
		var b = new B();
		b.m.put("k\" q='1", "v'<&");
		var s = XmlSerializer.create().sq().build().serialize(b);
		assertFalse(s.contains("k\" q='1"), s);
		assertTrue(s.contains("v&apos;&lt;&amp;"), s);
	}

	@Test void a03_attrUriNamespaceOverloadIsEncoded() throws Exception {
		var w = new StringWriter();
		var xw = new XmlWriter(w, false, 100, false, '\'', UriResolver.of(UriResolution.NONE, UriRelativity.RESOURCE, UriContext.DEFAULT), false, null);
		xw.attrUri((org.apache.juneau.xml.Namespace)null, "u", "http://a/b?x=1&y='2'<");
		xw.flush();
		assertEquals(" u='http://a/b?x=1&amp;y=&apos;2&apos;&lt;'", w.toString());
	}
}
