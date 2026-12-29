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
 * One page of a timeline feed: the entries, whether older ones remain, and (on the first page only) the total count.
 *
 * <p>
 * Wire shape: {@code {entries, hasMore, total}}.  {@link #total} is omitted on later pages, so the client reads the
 * tab count from the first response only.
 */
public class TimelinePage {

	/** The entries of this page, newest first. */
	public List<TimelineEntry> entries;

	/** Whether older entries remain after this page. */
	public boolean hasMore;

	/** The count of all entries matching the filter.  Set on the first page only. */
	public Integer total;

	/**
	 * Creates a page.
	 *
	 * @param entries The entries.  Must not be <jk>null</jk>.
	 * @param hasMore Whether older entries remain.
	 * @param total The total count, or <jk>null</jk> on a later page.
	 * @return A new page.
	 */
	public static TimelinePage of(List<TimelineEntry> entries, boolean hasMore, Integer total) {
		var p = new TimelinePage();
		p.entries = entries;
		p.hasMore = hasMore;
		p.total = total;
		return p;
	}
}
