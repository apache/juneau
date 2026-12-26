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
package org.apache.juneau.marshall.markdown;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;

import org.junit.jupiter.api.*;

/**
 * Backtick and pipe characters inside cells and code spans must round-trip.
 */
class Markdown_CodeSpanEscape_Test {

	@Test void a01_complexValueWithBacktickAndPipe() {
		var inner = new LinkedHashMap<String,Object>();
		inner.put("k", "a`b|c");
		var bean = new LinkedHashMap<String,Object>();
		bean.put("v", inner);
		var md = toMarkdown(bean);
		assertFalse(md.contains("a`b"), md);
		assertFalse(md.contains("b|c"), md);
		var parsed = fromMarkdown(md, Map.class);
		assertEquals(inner, parsed.get("v"));
	}

	@Test void a02_listValueWithBacktickAndPipe() {
		var bean = new LinkedHashMap<String,Object>();
		bean.put("v", List.of("x|y", "p`q"));
		var md = toMarkdown(bean);
		var parsed = fromMarkdown(md, Map.class);
		assertEquals(List.of("x|y", "p`q"), parsed.get("v"));
	}

	private static String toMarkdown(Object o) {
		return org.apache.juneau.marshall.marshaller.Markdown.of(o);
	}

	private static <T> T fromMarkdown(String input, Class<T> type) {
		return org.apache.juneau.marshall.marshaller.Markdown.to(input, type);
	}
}
