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

/**
 * Which rows a table's footer totals cover.  Wire tokens are lowercase.
 *
 * <h2 class='section'>See Also:</h2><ul>
 * 	<li class='jm'>{@link TableSpec#footerScope(FooterScope)}
 * </ul>
 */
public enum FooterScope {

	/** Every row that matches the current filter, across all pages. */
	FILTERED("filtered"),

	/** The rows on the current page. */
	PAGE("page"),

	/** Two footer rows: the current page, then every matching row. */
	BOTH("both");

	private final String wire;

	FooterScope(String wire) {
		this.wire = wire;
	}

	/** @return The lowercase wire token. */
	public String wire() {
		return wire;
	}
}
