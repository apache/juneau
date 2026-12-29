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
package org.apache.juneau.console.views;

import org.apache.juneau.marshall.collections.*;
import org.apache.juneau.rest.server.*;

/**
 * Mixin that serves a resource's global search.
 *
 * <p>
 * An implementing resource supplies a {@link SearchDef}; the mixin serves it at {@code GET search?q=&amp;limit=}
 * relative to the resource, and the page advertises that path with the {@code <@search>} directive.  Each source
 * applies its own row visibility (see {@link SearchSource}), so the endpoint never shows a row the owning list hides.
 *
 * <p>
 * The response is {@code Cache-Control: private, no-store}: results depend on who is asking.
 *
 * <p class='bjson'>
 * 	{"groups":[{"id":"accounts","label":"Accounts","hits":[{"id":"7","title":"Acme","subtitle":"Retail","href":"/accounts/7/summary"}],"more":true}]}
 * </p>
 */
public interface SearchMixin {

	/**
	 * Returns the search configuration.
	 *
	 * @return The definition.  Never <jk>null</jk>.
	 */
	SearchDef searchDef();

	/**
	 * [GET /search] &mdash; searches every source.
	 *
	 * @param req The request; reads {@code q} (the query) and {@code limit} (the most hits per source, default and
	 * 	maximum from the {@link SearchDef}).
	 * @param res The response.
	 * @return The grouped hits.
	 */
	@RestGet(path="search", summary="Global search", swagger=@OpSwagger(ignore=true))
	default JsonMap search(RestRequest req, RestResponse res) {
		res.setHeader("Cache-Control", "private, no-store");
		var q = req.getQueryParam("q").asString().orElse(null);
		Integer limit = null;
		try {
			limit = req.getQueryParam("limit").asInteger().orElse(null);
		} catch (@SuppressWarnings("unused") RuntimeException e) {
			// A malformed limit falls back to the default.
		}
		return searchDef().run(req, q, limit).toMap();
	}
}
