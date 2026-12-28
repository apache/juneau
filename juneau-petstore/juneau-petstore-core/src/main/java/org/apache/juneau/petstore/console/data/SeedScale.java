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
package org.apache.juneau.petstore.console.data;

import static java.util.stream.Collectors.*;
import static org.apache.juneau.commons.utils.Shorts.*;

import java.util.*;
import java.util.logging.*;

/**
 * How much demo data {@link PetstoreSeed} generates.
 *
 * <p>
 * Every count is a total that includes the classic rows a {@code new PetStore()} loads, so {@link #FULL} holds 500 pets
 * in all, of which 9 are classic.  {@link #SMALL} is one tenth of every count and keeps the classic rows and their ids.
 *
 * <h2 class='section'>Example:</h2>
 * <p class='bjava'>
 * 	<jc>// Honours the PETSTORE_SEED_SCALE environment variable; unset means FULL.</jc>
 * 	PetStore <jv>store</jv> = PetstoreSeed.<jsm>create</jsm>().scale(SeedScale.<jsm>fromEnv</jsm>()).populate(<jk>new</jk> PetStore());
 * </p>
 */
public enum SeedScale {

	/** The full demo data set: about 3,000 deals and 15,000 activities. */
	FULL(1200, 4000, 3000, 7500, 15000, 500, 300),

	/** One tenth of {@link #FULL}, for fast tests. */
	SMALL(120, 400, 300, 750, 1500, 50, 30);

	/** Environment variable that overrides the scale the runners seed with. */
	public static final String ENV = "PETSTORE_SEED_SCALE";

	private static final Logger LOG = Logger.getLogger(SeedScale.class.getName());

	private final int accounts;
	private final int contacts;
	private final int deals;
	private final int lines;
	private final int activities;
	private final int pets;
	private final int audit;

	SeedScale(int accounts, int contacts, int deals, int lines, int activities, int pets, int audit) {
		this.accounts = accounts;
		this.contacts = contacts;
		this.deals = deals;
		this.lines = lines;
		this.activities = activities;
		this.pets = pets;
		this.audit = audit;
	}

	/** @return The total number of accounts, classic rows included. */
	public int accounts() { return accounts; }

	/** @return The total number of contacts, classic rows included. */
	public int contacts() { return contacts; }

	/** @return The total number of deals, classic rows included. */
	public int deals() { return deals; }

	/** @return The target total number of deal lines, classic rows included.  The generated total varies by about 10%. */
	public int lines() { return lines; }

	/** @return The total number of activities, classic rows included. */
	public int activities() { return activities; }

	/** @return The total number of pets, classic rows included. */
	public int pets() { return pets; }

	/** @return The number of audit rows. */
	public int audit() { return audit; }

	/**
	 * Parses a scale name.
	 *
	 * @param value The name, in any case.
	 * @return The matching scale.  A <jk>null</jk>, blank or unknown value gives {@link #FULL}; an unknown value also logs one warning.
	 */
	public static SeedScale parse(String value) {
		if (value == null || value.isBlank())
			return FULL;
		var v = value.trim();
		for (var s : values())
			if (eqic(s.name(), v))
				return s;
		LOG.warning(() -> "Unknown " + ENV + " value '" + v + "'; using FULL.  Known values: "
			+ Arrays.stream(values()).map(Enum::name).collect(joining(", ")) + ".");
		return FULL;
	}

	/** @return The scale named by the {@value #ENV} environment variable, or {@link #FULL} when it is unset. */
	public static SeedScale fromEnv() {
		return parse(System.getenv(ENV));
	}
}
