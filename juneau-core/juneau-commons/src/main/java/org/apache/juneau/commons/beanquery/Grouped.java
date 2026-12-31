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
package org.apache.juneau.commons.beanquery;

import static org.apache.juneau.commons.utils.Shorts.*;

import java.util.*;

/**
 * The result of {@link BeanQuerySession#group(BeanQuery, GroupBy)}.
 *
 * <h2 class='section'>Details</h2>
 * <ul>
 * 	<li>{@code groups} come in the order each key was first met in the query's sort order, after any keys {@link GroupBy#complete(int, List)} seeded.
 * 	<li>{@code rowsScanned} is the number of matching rows read.
 * 	<li>{@code truncated} is <jk>true</jk> when the scan stopped at {@link GroupBy#maxRows(long)} with rows left.
 * 	<li>{@code overflow} is <jk>true</jk> when a new key was dropped because {@link GroupBy#maxGroups(int)} was reached.
 * </ul>
 *
 * @param <A> The accumulator type.
 * @param groups The groups.
 * @param rowsScanned The number of rows read.
 * @param truncated Whether the scan stopped early.
 * @param overflow Whether keys were dropped.
 */
public record Grouped<A>(List<Group<A>> groups, long rowsScanned, boolean truncated, boolean overflow) {

	/**
	 * Constructor.
	 *
	 * @param groups The groups.  Must not be <jk>null</jk>.
	 * @param rowsScanned The number of rows read.
	 * @param truncated Whether the scan stopped early.
	 * @param overflow Whether keys were dropped.
	 */
	public Grouped {
		reqnn("groups", groups);
	}
}
