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
import java.util.function.*;

/**
 * One member group of a {@link Grouped} result.
 *
 * <h2 class='section'>Details</h2>
 * <ul>
 * 	<li>{@code key} holds one entry per grouped field, in the order the fields were declared; a blank or <jk>null</jk> value is a <jk>null</jk> entry.
 * 	<li>{@code count} is every matching row in the group, whether or not its row is kept in {@code rows}.
 * 	<li>{@code rows} holds the kept member rows in the query's sort order; it is empty unless {@link GroupBy#rows(int)} asked for rows.
 * 	<li>{@code rowsTruncated} is <jk>true</jk> when the group has more rows past the kept window.
 * 	<li>{@code reduced} is the group's accumulator when {@link GroupBy#reduce(Supplier, BiConsumer)} was used, otherwise <jk>null</jk>.
 * </ul>
 *
 * @param <A> The accumulator type.
 * @param key The group key.
 * @param count The number of matching rows.
 * @param rows The kept member rows.
 * @param rowsTruncated Whether rows exist past the kept window.
 * @param reduced The accumulator, or <jk>null</jk>.
 */
public record Group<A>(List<Object> key, long count, List<Map<String,Object>> rows, boolean rowsTruncated, A reduced) {

	/**
	 * Constructor.
	 *
	 * @param key The group key.  Must not be <jk>null</jk>.
	 * @param count The number of matching rows.
	 * @param rows The kept member rows.  Must not be <jk>null</jk>.
	 * @param rowsTruncated Whether rows exist past the kept window.
	 * @param reduced The accumulator, or <jk>null</jk>.
	 */
	public Group {
		reqnn("key", key);
		reqnn("rows", rows);
	}
}
