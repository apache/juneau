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
package org.apache.juneau.console.freemarker;

import java.io.*;
import java.util.*;

import org.apache.juneau.console.views.*;

import freemarker.core.*;
import freemarker.template.*;

/**
 * The {@code <@search>} directive: declares the global search the command palette queries, as the contract's
 * {@code header.search} member.
 *
 * <p>
 * {@code endpoint} is required and must be a same-origin path starting with {@code /} (the path a
 * {@link SearchMixin} is mounted at).  {@code minChars} (characters before a query is sent) and {@code limit} (hits
 * per group) are optional whole numbers from 1 to 10; the client applies its own defaults when they are left out.
 * The directive has no body and may appear once per page, nested in {@code <@console>}.  A page without it has no
 * search trigger in its header.
 *
 * <h2 class='section'>Example:</h2>
 * <p class='bcode'>
 * 	&lt;@search endpoint="/console/search" minChars=2 limit=5/&gt;
 * </p>
 */
public final class SearchDirectiveModel implements TemplateDirectiveModel {

	/** The shared-variable name this directive registers under. */
	public static final String NAME = "search";

	static final Set<String> ATTRS = Set.of("endpoint", "minChars", "limit");

	SearchDirectiveModel() {}

	@Override
	public void execute(Environment env, @SuppressWarnings("rawtypes") Map params, TemplateModel[] loopVars,
			TemplateDirectiveBody body) throws TemplateException, IOException {
		@SuppressWarnings("unchecked") // FreeMarker's raw params Map is String-keyed by contract.
		Map<String, TemplateModel> p = params;
		FtlAttrLists.rejectUnknown(p, NAME, ATTRS);

		var cap = PageCapture.get(env);
		if (cap == null || ! cap.consoleOpen)
			throw FtlAttrLists.reject("<@search> must be nested inside <@console>.");
		if (cap.hasSearch())
			throw FtlAttrLists.reject("<@search> may appear only once per page.");

		var endpoint = FtlAttrLists.scalar(p, "endpoint");
		if (endpoint.isEmpty())
			throw FtlAttrLists.reject("<@search> requires endpoint=.");
		var minChars = intOf(p, "minChars");
		var limit = intOf(p, "limit");
		try {
			cap.header(h -> h.search(endpoint, minChars, limit));
		} catch (IllegalArgumentException e) {
			throw FtlAttrLists.reject("<@search> " + e.getMessage());
		}
	}

	private static Integer intOf(Map<String, TemplateModel> p, String name) throws TemplateModelException {
		var v = FtlAttrLists.scalar(p, name);
		if (v.isEmpty())
			return null;
		try {
			return Integer.valueOf(v);
		} catch (NumberFormatException e) {
			throw FtlAttrLists.reject("<@search> " + name + "= must be a whole number from 1 to 10.");
		}
	}
}
