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

/**
 * The summary a footer total computes for a column.  Wire tokens are lowercase.
 *
 * <p>
 * Null and blank values never count: {@link #COUNT} counts non-null values, and a {@link #SUM} of nothing is
 * <jk>null</jk>, which the table shows as a dash.
 *
 * <h2 class='section'>See Also:</h2><ul>
 * 	<li class='jm'>{@link Column#aggregate(Aggregate)}
 * </ul>
 */
public enum Aggregate {

	/** The sum of the numeric values. */
	SUM("sum"),

	/** The mean of the numeric values. */
	AVG("avg"),

	/** The smallest value. */
	MIN("min"),

	/** The largest value. */
	MAX("max"),

	/** The number of non-null values. */
	COUNT("count");

	private final String wire;

	Aggregate(String wire) {
		this.wire = wire;
	}

	/** @return The lowercase wire token. */
	public String wire() {
		return wire;
	}

	/**
	 * Parses a wire token.
	 *
	 * @param wire The token, e.g. <js>"sum"</js>.
	 * @return The aggregate.
	 * @throws IllegalArgumentException If the token is unknown.
	 */
	public static Aggregate fromWire(String wire) {
		for (var a : values())
			if (eq(a.wire, wire))
				return a;
		throw iaex("Unknown aggregate '%s'.", wire);
	}
}
