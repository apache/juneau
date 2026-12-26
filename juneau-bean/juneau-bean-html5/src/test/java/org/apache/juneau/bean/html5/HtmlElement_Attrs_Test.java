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
package org.apache.juneau.bean.html5;

import static org.apache.juneau.bean.html5.HtmlBuilder.*;
import static org.junit.jupiter.api.Assertions.*;

import java.net.*;
import java.util.LinkedHashMap;
import java.util.HashMap;

import org.junit.jupiter.api.*;

/**
 * Tests for URI attribute handling and {@link HtmlElement#setAttrs}.
 */
class HtmlElement_Attrs_Test {

	@Test void a01_inputSrcIsStoredAsUri() {
		var x = input().src("foo/bar.png");
		assertInstanceOf(URI.class, x.getAttr(Object.class, "src"));
	}

	@Test void a02_setAttrsDoesNotMutatePassedMap() {
		var in = new LinkedHashMap<String,Object>();
		in.put("href", "foo/bar");
		in.put("title", "t");
		a().setAttrs(in);
		assertEquals("foo/bar", in.get("href"));
		assertInstanceOf(String.class, in.get("href"));
	}

	@Test void a03_setAttrsConvertsUriValuesInCopy() {
		var in = new LinkedHashMap<String,Object>();
		in.put("href", "foo/bar");
		var x = a().setAttrs(in);
		assertInstanceOf(URI.class, x.getAttr(Object.class, "href"));
	}

	@Test void a04_setAttrsLaterChangesToPassedMapAreNotVisible() {
		var in = new LinkedHashMap<String,Object>();
		in.put("title", "t");
		var x = a().setAttrs(in);
		in.put("title", "changed");
		assertEquals("t", x.getAttr(String.class, "title"));
	}

	@Test void a05_setAttrsNullKeyDoesNotThrow() {
		var in = new HashMap<String,Object>();
		in.put(null, "v");
		in.put("title", "t");
		assertDoesNotThrow(() -> a().setAttrs(in));
	}

	@Test void a06_setAttrsNullClears() {
		var in = new HashMap<String,Object>();
		in.put("title", "t");
		var x = a().setAttrs(in).setAttrs(null);
		assertNull(x.getAttr(String.class, "title"));
	}
}
