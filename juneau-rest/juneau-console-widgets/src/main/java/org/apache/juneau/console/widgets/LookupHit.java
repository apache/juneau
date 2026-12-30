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
package org.apache.juneau.console.widgets;

import static org.apache.juneau.commons.utils.Shorts.*;

import org.apache.juneau.commons.bean.*;

/**
 * One match returned by the search endpoint of a {@code lookup} {@link FormDef.Input}.
 *
 * <p>
 * The endpoint named by {@link FormDef.Input#lookupUrl} answers {@code GET <lookupUrl>?q=<text>&limit=<n>} with a JSON
 * array of these.  The client paints {@link #label} (and {@link #detail}, when present) with {@code textContent} and
 * submits {@link #value} when the user picks the row.
 *
 * <h2 class='section'>Example:</h2>
 * <p class='bjava'>
 * 	LookupHit <jv>hit</jv> = LookupHit.<jsm>of</jsm>(<js>"42"</js>, <js>"Acme Pet Supply"</js>).withDetail(<js>"Retail, Austin"</js>);
 * </p>
 *
 * <h2 class='section'>See Also:</h2>
 * <ul>
 * 	<li class='jc'>{@link FormDef}
 * </ul>
 */
@BeanType(properties="value,label,detail")
public class LookupHit {

	/** The submit value for this match (for example an id).  Must not be <jk>null</jk>. */
	public String value;

	/** The visible text for this match, painted with {@code textContent}.  Must not be blank. */
	public String label;

	/** An optional secondary line painted under the label; omitted from the wire when <jk>null</jk>. */
	public String detail;

	/**
	 * Creates a lookup match.
	 *
	 * @param value The submit value.  Must not be <jk>null</jk>.
	 * @param label The visible text.  Must not be <jk>null</jk> or blank.
	 * @return A new {@link LookupHit}.
	 * @throws IllegalArgumentException If {@code value} is <jk>null</jk> or {@code label} is blank.
	 */
	public static LookupHit of(String value, String label) {
		if (value == null)
			throw iaex("LookupHit value must not be null.");
		if (ib(label))
			throw iaex("LookupHit label must not be null or blank.");
		var h = new LookupHit();
		h.value = value;
		h.label = label;
		return h;
	}

	/**
	 * Sets the optional secondary line.
	 *
	 * @param value The detail text.  Can be <jk>null</jk> to unset.
	 * @return This object.
	 */
	public LookupHit withDetail(String value) {
		detail = value;
		return this;
	}
}
