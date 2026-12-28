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
package org.apache.juneau.petstore.dto;

/**
 * Pipeline stage of a {@link Deal}.
 *
 * <p>
 * Each stage carries a fixed win probability, so the probability is a function of the stage and is never stored independently.
 */
public enum DealStage {

	/** First contact; no commitment yet. */
	LEAD(10),

	/** The buyer has a real need. */
	QUALIFIED(25),

	/** A proposal has been sent. */
	PROPOSAL(50),

	/** Terms are being negotiated. */
	NEGOTIATION(75),

	/** The deal closed and stock was drawn down; this stage is final. */
	WON(100),

	/** The deal was lost; it may be reopened. */
	LOST(0);

	private final int probability;

	DealStage(int probability) {
		this.probability = probability;
	}

	/**
	 * Returns the win probability of this stage.
	 *
	 * @return The win probability as a percentage, 0 to 100.
	 */
	public int probability() {
		return probability;
	}

	/**
	 * Returns whether the deal is still in play.
	 *
	 * @return <jk>false</jk> for {@link #WON} and {@link #LOST}, <jk>true</jk> otherwise.
	 */
	public boolean isOpen() {
		return this != WON && this != LOST;
	}

	/**
	 * Returns whether the deal has ended.
	 *
	 * @return <jk>true</jk> for {@link #WON} and {@link #LOST}.
	 */
	public boolean isClosed() {
		return ! isOpen();
	}
}
