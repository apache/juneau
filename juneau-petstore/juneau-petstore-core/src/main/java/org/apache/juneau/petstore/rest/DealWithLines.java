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
package org.apache.juneau.petstore.rest;

import java.util.*;

import org.apache.juneau.petstore.dto.*;

/**
 * <h2 class='section'>DealWithLines</h2>
 * <p>
 * The API representation of a {@link Deal}: the deal plus its {@link DealLine}s.
 * <p>
 * It is returned by the deal endpoints, and accepted when a deal is created together with its first lines.  The
 * lines of a returned deal are read-only; change them through the line endpoints.
 *
 * <h2 class='section'>Example:</h2>
 * <p class='bjava'>
 * 	<jk>var</jk> <jv>deal</jv> = DealWithLines.<jsm>of</jsm>(<jv>store</jv>.getDeal(101), <jv>store</jv>.linesByDeal(101));
 * </p>
 */
public class DealWithLines extends Deal {

	private List<DealLine> lines = new ArrayList<>();

	/**
	 * Creates a representation of a deal with its lines.
	 *
	 * @param d The deal.
	 * @param lines The deal's lines.
	 * @return A new object holding copies of the deal's properties and the given lines.
	 */
	public static DealWithLines of(Deal d, List<DealLine> lines) {
		var r = new DealWithLines();
		r.setId(d.getId()).setAccountId(d.getAccountId()).setContactId(d.getContactId()).setName(d.getName()).setStage(d.getStage())
			.setAmount(d.getAmount()).setLineCount(d.getLineCount()).setProbability(d.getProbability()).setPendingApprovals(d.getPendingApprovals())
			.setExpectedClose(d.getExpectedClose()).setOwner(d.getOwner()).setPriority(d.isPriority()).setLostReason(d.getLostReason())
			.setCreatedAt(d.getCreatedAt()).setStageChangedAt(d.getStageChangedAt());
		r.setLines(lines);
		return r;
	}

	/**
	 * Returns the lines.
	 *
	 * @return The lines; never <jk>null</jk>.
	 */
	public List<DealLine> getLines() {
		return lines;
	}

	/**
	 * Sets the lines.
	 *
	 * @param value The new value.  A <jk>null</jk> value means no lines.
	 * @return This object.
	 */
	public DealWithLines setLines(List<DealLine> value) {
		lines = value == null ? new ArrayList<>() : new ArrayList<>(value);
		return this;
	}
}
