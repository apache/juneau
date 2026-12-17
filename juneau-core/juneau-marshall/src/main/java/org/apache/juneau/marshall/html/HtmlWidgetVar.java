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
package org.apache.juneau.marshall.html;

import static org.apache.juneau.commons.utils.StringUtils.*;

import org.apache.juneau.commons.svl.*;

/**
 * HTML widget variable resolver.
 *
 * <p>
 * The format for this var is <js>"${W:widgetName}"</js>.
 *
 * <p>
 * Widgets are simple class that produce some sort of string based on a passed-in HTTP request.
 *
 * <p>
 * They're registered via the following mechanisms:
 * <ul>
 * 	<li>{@link HtmlDocConfig#widgets() @HtmlDocConfig(widgets)}
 * </ul>
 *
 * <h2 class='section'>See Also:</h2><ul>
 * 	<li class='link'><a class="doclink" href="https://juneau.apache.org/docs/topics/HtmlWidgets">Widgets</a>
 * 	<li class='link'><a class="doclink" href="https://juneau.apache.org/docs/topics/HtmlSupport">HTML</a>
 * </ul>
 */
public class HtmlWidgetVar extends SimpleVar {

	/**
	 * The name of this variable.
	 */
	public static final String NAME = "W";

	/**
	 * Constructor.
	 */
	public HtmlWidgetVar() {
		super(NAME);
	}

	@Override
	public boolean canResolve(VarResolverSession session) {
		return session.getBean(HtmlWidgetMap.class).isPresent();
	}

	@Override /* Overridden from Parameter */
	public String resolve(VarResolverSession session, String key) throws Exception {
		HtmlWidgetMap m = session.getBean(HtmlWidgetMap.class).orElseThrow(RuntimeException::new);

		HtmlWidget w = m.get(key);
		if (w == null)
			return "unknown-widget-" + escapeHtml(key);

		try {
			return w.getHtml(session);
		} catch (@SuppressWarnings("unused") Exception e) {
			// Defensive per-widget degradation: an individual widget's render failure must not propagate out of
			// var resolution, since that would abort the whole enclosing string and blank the surrounding page.
			// Degrade to an empty fragment so the navlink renders empty and the rest of the page is unaffected.
			// Only Exception is caught so JVM Errors (OOM, etc.) still propagate.
			return "";
		}
	}
}