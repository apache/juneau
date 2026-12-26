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
package org.apache.juneau.console.test;

import static org.apache.juneau.console.test.A11yContext.*;

import java.util.regex.*;

/**
 * DOCUMENT: {@code <html>} has a non-empty {@code lang} and the head has a non-empty {@code <title>}.
 */
final class A11yDocumentRule {

	@SuppressWarnings({
		"java:S5998" // Quoted-attribute alternation is bounded by the size of one start tag.
	})
	private static final Pattern HTML_TAG = Pattern.compile("<html\\b((?:\"[^\"]*\"|'[^']*'|[^'\">])*)>", Pattern.CASE_INSENSITIVE);
	private static final Pattern COMMENT = Pattern.compile("<!--.*?-->", Pattern.DOTALL);
	private static final Pattern TITLE = Pattern.compile("<title\\b[^>]*>(.*?)</title>", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
	private static final Pattern HEAD_END = Pattern.compile("</head\\s*>", Pattern.CASE_INSENSITIVE);

	private A11yDocumentRule() {}

	static void run(A11yContext c) {
		var html = COMMENT.matcher(c.html).replaceAll("");
		var tag = HTML_TAG.matcher(html);
		var value = tag.find() ? A11yDom.attrs(tag.group(1)).get("lang") : null;
		if (blank(value))
			c.report(A11yRule.DOCUMENT, "path:html/lang", "<html> has no non-empty lang attribute; set lang (for example lang=\"en\")");

		var end = HEAD_END.matcher(html);
		var head = end.find() ? html.substring(0, end.start()) : html;
		var title = TITLE.matcher(head);
		if (! title.find() || blank(title.group(1).replaceAll("<[^>]*>", "")))
			c.reportOnce(A11yRule.DOCUMENT, "path:title", PAGE_TITLE_DETAIL);
	}
}
