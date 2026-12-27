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
package org.apache.juneau.console.freemarker;

import static org.apache.juneau.commons.utils.Shorts.*;

import java.time.*;
import java.util.*;

import org.apache.juneau.console.views.*;
import org.apache.juneau.console.widgets.*;

/**
 * Builder for a {@code stat} card: one KPI value with an optional sparkline and a delta against a prior value.
 *
 * <p>
 * It carries the same value model as {@link QuickStat#trend(String, String)} and emits the same body, key for key, so
 * a card and a quick-stats tile built from the same data cannot drift.  Validation runs in {@link #toCardSpec()}
 * through {@link TrendWire#problem(Map, boolean)}.  A card needs {@code value}, {@code series} or a
 * {@link #src(String)} that supplies them later.
 *
 * <h2 class='section'>Example:</h2>
 * <p class='bjava'>
 * 	CardSpec <jv>c</jv> = StatDef.<jsm>create</jsm>(<js>"orders"</js>).title(<js>"Orders"</js>)
 * 		.series(10, 12, 15, 18).polarity(QuickStat.Polarity.<jsf>HIGHER_IS_BETTER</jsf>)
 * 		.toCardSpec();
 * </p>
 */
public final class StatDef {

	private final String id;
	private String title;
	private String src;
	private final QuickStat stat;

	private StatDef(String id) {
		if (ib(id))
			throw iaex("StatDef requires a non-blank id.");
		this.id = id;
		this.stat = QuickStat.trend(id, id);
	}

	/** @param id The card id. @return A new stat card. */
	public static StatDef create(String id) { return new StatDef(id); }

	/** @param v The card title. @return This object. */
	public StatDef title(String v) { title = v; return this; }

	/** @param v A same-origin URL the card loads its trend data from. @return This object. */
	public StatDef src(String v) { src = v; return this; }

	/** @param v The headline value. @return This object. */
	public StatDef value(Number v) { stat.value(v); return this; }

	/** @param v The series values, oldest first. @return This object. */
	public StatDef series(Number...v) { stat.series(v); return this; }

	/** @param v The series values, oldest first. @return This object. */
	public StatDef series(List<? extends Number> v) { stat.series(v); return this; }

	/** @param t The point's time. @param v Its value. @return This object. */
	public StatDef point(Instant t, Number v) { stat.point(t, v); return this; }

	/** @param v The explicit prior value the delta is measured against. @return This object. */
	public StatDef prior(Number v) { stat.prior(v); return this; }

	/** @return This object, with no prior and so no delta. */
	public StatDef noPrior() { stat.noPrior(); return this; }

	/** @param v Which direction is better. @return This object. */
	public StatDef polarity(QuickStat.Polarity v) { stat.polarity(v); return this; }

	/** @param v The caption shown with the value. @return This object. */
	public StatDef text(String v) { stat.text(v); return this; }

	/** @param v Whether the sparkline is drawn. @return This object. */
	public StatDef sparkline(boolean v) { stat.sparkline(v); return this; }

	/** @param v The tone of the value. @return This object. */
	public StatDef statusTone(StatusTone v) { stat.statusTone(v); return this; }

	/** @param v The tone of the value. @return This object. */
	public StatDef tone(QuickStat.Tone v) { stat.tone(v); return this; }

	/**
	 * Validates the definition and builds the card.
	 *
	 * @return The card.
	 * @throws IllegalStateException If the trend data is invalid, or there is neither data nor a {@code src}.
	 */
	public CardSpec toCardSpec() {
		var body = stat.toTrendBody();
		var problem = TrendWire.problem(body, true);
		if (nn(problem))
			throw new IllegalStateException("StatDef '" + id + "': " + problem);
		if (! TrendWire.hasData(body) && ib(src))
			throw new IllegalStateException("StatDef '" + id + "': needs a value, a series or a src.");
		var c = CardSpec.of("stat", id);
		if (nn(title)) c.title(title);
		if (nn(src)) c.src(src);
		body.forEach(c::body);
		return c;
	}
}
