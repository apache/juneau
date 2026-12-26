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

import org.apache.juneau.console.datatables.*;

/**
 * The JSON envelope a server export is requested with: the file format, the columns to write and the table's own
 * DataTables request (so the export applies the same search, column filters and sort as the table on screen).
 *
 * <p>
 * Shape:
 * <p class='bjson'>
 * 	{
 * 		<jf>format</jf>: <js>"csv"</js>,
 * 		<jf>columns</jf>: [<js>"id"</js>, <js>"name"</js>],
 * 		<jf>request</jf>: { <jf>draw</jf>: 1, <jf>search</jf>: { <jf>value</jf>: <js>"x"</js> }, <jf>order</jf>: [ { <jf>column</jf>: 0, <jf>dir</jf>: <js>"asc"</js> } ] }
 * 	}
 * </p>
 */
public class ExportRequest {

	private String format;
	private List<String> columns;
	private DataTablesRequest request;

	/**
	 * Returns the file format id ({@code csv}, {@code ndjson} or {@code json}).
	 *
	 * @return The format id, or <jk>null</jk> if not set.
	 */
	public String getFormat() {
		return format;
	}

	/**
	 * Sets the file format id.
	 *
	 * @param value The format id.
	 * @return This object.
	 */
	public ExportRequest setFormat(String value) {
		this.format = value;
		return this;
	}

	/**
	 * Returns the keys of the columns to write, in file order.
	 *
	 * @return The column keys, or <jk>null</jk> if not set.
	 */
	public List<String> getColumns() {
		return columns;
	}

	/**
	 * Sets the keys of the columns to write.
	 *
	 * @param value The column keys.
	 * @return This object.
	 */
	public ExportRequest setColumns(List<String> value) {
		this.columns = value;
		return this;
	}

	/**
	 * Returns the table's DataTables request.
	 *
	 * @return The request, or <jk>null</jk> if not set.
	 */
	public DataTablesRequest getRequest() {
		return request;
	}

	/**
	 * Sets the table's DataTables request.
	 *
	 * @param value The request.
	 * @return This object.
	 */
	public ExportRequest setRequest(DataTablesRequest value) {
		this.request = value;
		return this;
	}
}
