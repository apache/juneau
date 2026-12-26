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

import java.util.*;

/**
 * Receives an export one row at a time.
 */
public interface ExportRowWriter extends AutoCloseable {

	/**
	 * Writes the header once, before any row.
	 *
	 * @param names Column keys, used by the JSON formats.
	 * @param labels Column labels, used by CSV.
	 */
	void header(List<String> names, List<String> labels);

	/**
	 * Writes one row; cells are null, {@link Boolean}, {@link Number} or {@link String}.
	 *
	 * @param cells One cell per column, in header order.
	 */
	void row(List<Object> cells);

	/** Finishes the output, flushes it and closes the underlying stream. */
	@Override void close();
}
