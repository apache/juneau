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

import static org.apache.juneau.commons.utils.Shorts.*;

import org.apache.juneau.http.response.*;

/**
 * File formats a server export can produce.
 */
public enum ExportFileFormat {

	/** RFC 4180 CSV, CRLF line ends, UTF-8 without a BOM. */
	CSV("csv", "text/csv; charset=UTF-8"),
	/** One JSON object per line. */
	NDJSON("ndjson", "application/x-ndjson"),
	/** A single JSON array. */
	JSON("json", "application/json");

	private final String id;
	private final String contentType;

	ExportFileFormat(String id, String contentType) {
		this.id = id;
		this.contentType = contentType;
	}

	/** @return The wire id ({@code csv}, {@code ndjson} or {@code json}). */
	public String id() { return id; }

	/** @return The response content type. */
	public String contentType() { return contentType; }

	/** @return The filename extension, without the dot. */
	public String extension() { return id; }

	/**
	 * Resolves a wire id.
	 *
	 * @param id The id; may be <jk>null</jk>.
	 * @return The format.
	 * @throws BadRequest If the id is missing or unknown.
	 */
	public static ExportFileFormat parse(String id) {
		for (var f : values())
			if (eq(f.id, id))
				return f;
		throw new BadRequest("Unknown export format '%s'; allowed: csv, ndjson, json.", id);
	}
}
