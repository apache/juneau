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

import java.time.*;
import java.util.*;

import org.apache.juneau.marshall.collections.*;
import org.apache.juneau.console.widgets.*;

/**
 * One item in a table's quick-stats strip ({@code quickStats.items[]}): a plain tile, a meter (one value against a
 * maximum), a segmented tile (a proportional bar of labelled counts) or a trend tile (a KPI value with a delta
 * against a prior value and an optional sparkline).
 *
 * <h2 class='section'>Example:</h2>
 * <p class='bjava'>
 * 	<jv>table</jv>.quickStats(<js>"work-unavailable"</js>,
 * 		QuickStat.<jsm>of</jsm>(<js>"unavailable"</js>, <js>"Work data"</js>, <js>"unavailable"</js>).tone(QuickStat.Tone.<jsf>ERROR</jsf>),
 * 		QuickStat.<jsm>meter</jsm>(<js>"inventory"</js>, <js>"Inventory"</js>, 12, 40).text(<js>"12 of 40"</js>).statusTone(StatusTone.<jsf>SUCCESS</jsf>),
 * 		QuickStat.<jsm>segmented</jsm>(<js>"orders"</js>, <js>"Orders"</js>).segment(<js>"Placed"</js>, 3).segment(<js>"Delivered"</js>, 9, StatusTone.<jsf>SUCCESS</jsf>),
 * 		QuickStat.<jsm>trend</jsm>(<js>"rev"</js>, <js>"Revenue"</js>).value(1280).series(1100, 1140, 1180, 1250, 1280));
 * </p>
 */
@SuppressWarnings({
	"java:S1192" // Repeated literals are contract wire keys; named constants would obscure the contract shape.
})
public final class QuickStat {

	/** The tile's visual tone. */
	public enum Tone {

		/** No particular emphasis. */
		NEUTRAL,

		/** A positive/healthy value. */
		SUCCESS,

		/** An informational value. */
		INFO,

		/** A value that deserves attention. */
		WARNING,

		/** A value that signals a problem. */
		ERROR;

		String wire() {
			return name().toLowerCase(Locale.ROOT);
		}
	}

	/** The most segments one segmented item may carry (one per chart palette colour). */
	public static final int MAX_SEGMENTS = 8;

	/** The most points one trend series may carry. */
	public static final int MAX_SERIES_POINTS = 200;

	/** How a rise or fall of a trend value is judged. */
	public enum Polarity {

		/** A rise is good (the default). */
		HIGHER_IS_BETTER("higher"),

		/** A rise is bad. */
		LOWER_IS_BETTER("lower"),

		/** Direction only, with no good or bad. */
		NEUTRAL("neutral");

		private final String wire;

		Polarity(String wire) {
			this.wire = wire;
		}

		/** @return The wire token. */
		public String wire() {
			return wire;
		}
	}

	private enum Kind { TILE, METER, SEGMENTED, TREND }

	private record Segment(String label, long count, String tone) {}

	private final String id;
	private final String label;
	private final Object value;
	private final Kind kind;
	private Number max;
	private String text;
	private String tone;  // wire token, or null when unset
	private final List<Segment> segments = new ArrayList<>();
	private Number trendValue;
	private final List<Object> series = new ArrayList<>();
	private Boolean timed;  // null until the first series point is added
	private Number prior;
	private boolean noPrior;
	private Polarity polarity;
	private Boolean sparkline;

	private QuickStat(String id, String label, Object value, Kind kind) {
		this.id = id;
		this.label = label;
		this.value = value;
		this.kind = kind;
	}

	private static String checkId(String id) {
		if (ib(id))
			throw iaex("QuickStat id must not be null or blank.");
		return id;
	}

	private IllegalArgumentException fail(String reason) {
		return iaex("QuickStat '%s': %s", id, reason);
	}

	private void requireKind(Kind k, String method) {
		if (kind != k)
			throw fail(method + "(...) is only valid on a " + k.name().toLowerCase(Locale.ROOT) + " item.");
	}

	/**
	 * Creates a quick-stat tile.
	 *
	 * @param id This tile's own id, unique within its table.  Must not be <jk>null</jk> or blank.
	 * @param label The tile's label text.
	 * @param value The tile's value, serialized as-is.
	 * @return A new {@link QuickStat}.
	 * @throws IllegalArgumentException If {@code id} is <jk>null</jk> or blank.
	 */
	public static QuickStat of(String id, String label, Object value) {
		return new QuickStat(checkId(id), label, value, Kind.TILE);
	}

	/**
	 * Creates a meter item: one value drawn against a maximum.
	 *
	 * <p>
	 * A value above the maximum is allowed; it paints a full bar with an over-limit cue.
	 *
	 * @param id This item's own id, unique within its table.  Must not be <jk>null</jk> or blank.
	 * @param label The item's label text; it names the meter for assistive technology.  Must not be <jk>null</jk> or blank.
	 * @param value The current value.  Must be finite and {@code >= 0}.
	 * @param max The maximum.  Must be finite and {@code > 0}.
	 * @return A new {@link QuickStat}.
	 * @throws IllegalArgumentException If {@code id} or {@code label} is blank, or {@code value} or {@code max} is <jk>null</jk> or out of range.
	 */
	public static QuickStat meter(String id, String label, Number value, Number max) {
		var q = new QuickStat(checkId(id), label, value, Kind.METER);
		q.checkLabel();
		if (value == null || max == null)
			throw q.fail("meter value and max must not be null.");
		var v = value.doubleValue();
		var mx = max.doubleValue();
		if (! Double.isFinite(v) || v < 0)
			throw q.fail("meter value must be a finite number >= 0.");
		if (! Double.isFinite(mx) || mx <= 0)
			throw q.fail("meter max must be a finite number > 0.");
		q.max = max;
		return q;
	}

	/**
	 * Creates a segmented item: a proportional bar plus a legend of labelled counts.
	 *
	 * <p>
	 * Add the segments with {@link #segment(String, long)}; at least one is required by the time the item is built.
	 *
	 * @param id This item's own id, unique within its table.  Must not be <jk>null</jk> or blank.
	 * @param label The item's label text; it names the group for assistive technology.  Must not be <jk>null</jk> or blank.
	 * @return A new {@link QuickStat}.
	 * @throws IllegalArgumentException If {@code id} or {@code label} is <jk>null</jk> or blank.
	 */
	public static QuickStat segmented(String id, String label) {
		var q = new QuickStat(checkId(id), label, null, Kind.SEGMENTED);
		q.checkLabel();
		return q;
	}

	/**
	 * Creates a trend item: a KPI value with a delta against a prior value and an optional sparkline.
	 *
	 * <p>
	 * Add the data with {@link #value(Number)} and/or {@link #series(Number...)}; at least one is required by the time
	 * the item is built.  With no {@link #prior(Number)} the delta is taken against the first valid point of the series.
	 *
	 * @param id This item's own id, unique within its table.  Must not be <jk>null</jk> or blank.
	 * @param label The item's label text; it names the tile for assistive technology.  Must not be <jk>null</jk> or blank.
	 * @return A new {@link QuickStat}.
	 * @throws IllegalArgumentException If {@code id} or {@code label} is <jk>null</jk> or blank.
	 */
	public static QuickStat trend(String id, String label) {
		var q = new QuickStat(checkId(id), label, null, Kind.TREND);
		q.checkLabel();
		return q;
	}

	private void checkLabel() {
		if (ib(label))
			throw fail("label must not be null or blank.");
	}

	/**
	 * Adds an untoned segment to a segmented item.
	 *
	 * @param label The segment label.  Must not be <jk>null</jk> or blank.
	 * @param count The segment count.  Must be {@code >= 0}.
	 * @return This object.
	 * @throws IllegalArgumentException If this is not a segmented item, the label is blank, the count is negative,
	 * 	or the item already has {@link #MAX_SEGMENTS} segments.
	 */
	public QuickStat segment(String label, long count) {
		return segment(label, count, null);
	}

	/**
	 * Adds a segment to a segmented item.
	 *
	 * @param label The segment label.  Must not be <jk>null</jk> or blank.
	 * @param count The segment count.  Must be {@code >= 0}.
	 * @param tone The segment tone.  Can be <jk>null</jk> for an untoned segment.
	 * @return This object.
	 * @throws IllegalArgumentException If this is not a segmented item, the label is blank, the count is negative,
	 * 	or the item already has {@link #MAX_SEGMENTS} segments.
	 */
	public QuickStat segment(String label, long count, StatusTone tone) {
		requireKind(Kind.SEGMENTED, "segment");
		if (ib(label))
			throw fail("segment label must not be null or blank.");
		if (count < 0)
			throw fail("segment count must be >= 0.");
		if (segments.size() == MAX_SEGMENTS)
			throw fail("a segmented item takes at most " + MAX_SEGMENTS + " segments.");
		segments.add(new Segment(label, count, tone == null ? null : tone.wire()));
		return this;
	}

	/**
	 * Sets a meter's or trend's display text, which replaces the default formatted value ("value / max" for a meter).
	 *
	 * @param text The text.  Must not be <jk>null</jk>; blank means the default text is used.
	 * @return This object.
	 * @throws IllegalArgumentException If this is not a meter or trend item, or {@code text} is <jk>null</jk>.
	 */
	public QuickStat text(String text) {
		if (kind != Kind.METER && kind != Kind.TREND)
			throw fail("text(...) is only valid on a meter or trend item.");
		if (text == null)
			throw fail("text must not be null.");
		this.text = text;
		return this;
	}

	/**
	 * Sets the tone of a tile or meter.
	 *
	 * <p>
	 * Writes the same tone as {@link #tone(Tone)}; the last call wins.
	 *
	 * @param t The tone.  Can be <jk>null</jk> to unset.
	 * @return This object.
	 * @throws IllegalArgumentException If this is a segmented item (tone each segment instead).
	 */
	public QuickStat statusTone(StatusTone t) {
		if (kind == Kind.SEGMENTED)
			throw fail("statusTone(...) is not valid on a segmented item; tone each segment instead.");
		tone = t == null ? null : t.wire();
		return this;
	}

	/**
	 * Sets this tile's visual tone.
	 *
	 * @param t The tone.  Can be <jk>null</jk> to unset.
	 * @return This object.
	 * @throws IllegalArgumentException If this is a segmented item (tone each segment instead).
	 */
	public QuickStat tone(Tone t) {
		if (kind == Kind.SEGMENTED)
			throw fail("tone(...) is not valid on a segmented item; tone each segment instead.");
		tone = t == null ? null : t.wire();
		return this;
	}

	/**
	 * Sets a trend's current value.
	 *
	 * @param value The value.  Must be finite.  Without it the last valid series point is the value.
	 * @return This object.
	 * @throws IllegalArgumentException If this is not a trend item, or {@code value} is <jk>null</jk>, NaN or infinite.
	 */
	public QuickStat value(Number value) {
		requireKind(Kind.TREND, "value");
		if (value == null || ! Double.isFinite(value.doubleValue()))
			throw fail("value must be a finite number.");
		trendValue = value;
		return this;
	}

	/**
	 * Sets a trend's series of plain values, replacing any earlier series.
	 *
	 * @param values The values, oldest first.
	 * @return This object.
	 * @throws IllegalArgumentException If this is not a trend item, a value is NaN or infinite, or there are more
	 * 	than {@link #MAX_SERIES_POINTS}.
	 */
	public QuickStat series(Number...values) {
		return series(values == null ? null : Arrays.asList(values));
	}

	/**
	 * Sets a trend's series of plain values, replacing any earlier series.
	 *
	 * @param values The values, oldest first.  A <jk>null</jk> element is a missing value (a gap in the sparkline).
	 * @return This object.
	 * @throws IllegalArgumentException If this is not a trend item, a value is NaN or infinite, or there are more
	 * 	than {@link #MAX_SERIES_POINTS}.
	 */
	public QuickStat series(List<? extends Number> values) {
		requireKind(Kind.TREND, "series");
		if (values == null)
			throw fail("series must not be null.");
		if (values.size() > MAX_SERIES_POINTS)
			throw fail("a series takes at most " + MAX_SERIES_POINTS + " points.");
		for (var v : values)
			if (v != null && ! Double.isFinite(v.doubleValue()))
				throw fail("series values must be finite numbers or null.");
		series.clear();
		series.addAll(values);
		timed = values.isEmpty() ? null : Boolean.FALSE;
		return this;
	}

	/**
	 * Appends one time-stamped point to a trend's series.
	 *
	 * @param t The point's time.  Must not be <jk>null</jk>.
	 * @param v The value, or <jk>null</jk> for a missing value (a gap).
	 * @return This object.
	 * @throws IllegalArgumentException If this is not a trend item, {@code t} is <jk>null</jk>, {@code v} is NaN or
	 * 	infinite, the series already holds untimed values, or it already has {@link #MAX_SERIES_POINTS} points.
	 */
	public QuickStat point(Instant t, Number v) {
		requireKind(Kind.TREND, "point");
		if (t == null)
			throw fail("point time must not be null.");
		if (v != null && ! Double.isFinite(v.doubleValue()))
			throw fail("point value must be a finite number or null.");
		if (eq(Boolean.FALSE, timed))
			throw fail("a series cannot mix timed points with plain values.");
		if (series.size() >= MAX_SERIES_POINTS)
			throw fail("a series takes at most " + MAX_SERIES_POINTS + " points.");
		var pt = new LinkedHashMap<String,Object>();
		pt.put("t", t.toEpochMilli());
		pt.put("v", v);
		series.add(pt);
		timed = Boolean.TRUE;
		return this;
	}

	/**
	 * Sets the prior value the trend's delta is measured against, overriding the series.
	 *
	 * @param prior The prior value.  Must be finite; use {@link #noPrior()} for no delta.
	 * @return This object.
	 * @throws IllegalArgumentException If this is not a trend item, or {@code prior} is <jk>null</jk>, NaN or infinite.
	 */
	public QuickStat prior(Number prior) {
		requireKind(Kind.TREND, "prior");
		if (prior == null || ! Double.isFinite(prior.doubleValue()))
			throw fail("prior must be a finite number; use noPrior() for no delta.");
		this.prior = prior;
		noPrior = false;
		return this;
	}

	/**
	 * Declares that a trend has no prior, so it shows no delta even when it has a series.
	 *
	 * @return This object.
	 * @throws IllegalArgumentException If this is not a trend item.
	 */
	public QuickStat noPrior() {
		requireKind(Kind.TREND, "noPrior");
		prior = null;
		noPrior = true;
		return this;
	}

	/**
	 * Sets how a trend's rise or fall is judged (default {@link Polarity#HIGHER_IS_BETTER}).
	 *
	 * @param polarity The polarity.  Must not be <jk>null</jk>.
	 * @return This object.
	 * @throws IllegalArgumentException If this is not a trend item, or {@code polarity} is <jk>null</jk>.
	 */
	public QuickStat polarity(Polarity polarity) {
		requireKind(Kind.TREND, "polarity");
		if (polarity == null)
			throw fail("polarity must not be null.");
		this.polarity = polarity;
		return this;
	}

	/**
	 * Shows or hides a trend's sparkline (default: shown when the series has two or more valid points).
	 *
	 * @param show Whether to draw the sparkline.
	 * @return This object.
	 * @throws IllegalArgumentException If this is not a trend item.
	 */
	public QuickStat sparkline(boolean show) {
		requireKind(Kind.TREND, "sparkline");
		sparkline = show;
		return this;
	}

	/**
	 * Builds the value-model fields of a trend item: {@code value}, {@code series}, {@code prior}, {@code polarity},
	 * {@code text}, {@code sparkline} and {@code tone}, without {@code id}, {@code type} or {@code label}.
	 *
	 * <p>
	 * Unlike {@link #toMap()} this does not require a value or series, so a dashboard card whose data arrives later
	 * can reuse it.
	 *
	 * @return The fields that were set, in wire order.
	 * @throws IllegalArgumentException If this is not a trend item.
	 */
	@SuppressWarnings({
		"java:S3776" // One flat run of independent "emit if set" checks in wire order; splitting it would scatter the wire format.
	})
	public JsonMap toTrendBody() {
		requireKind(Kind.TREND, "toTrendBody");
		var m = new JsonMap();
		if (trendValue != null)
			m.put("value", trendValue);
		if (! series.isEmpty())
			m.put("series", new ArrayList<>(series));
		if (noPrior)
			m.put("prior", null);
		else if (prior != null)
			m.put("prior", prior);
		if (polarity != null && polarity != Polarity.HIGHER_IS_BETTER)
			m.put("polarity", polarity.wire());
		if (inb(text))
			m.put("text", text);
		if (sparkline != null)
			m.put("sparkline", sparkline);
		if (tone != null)
			m.put("tone", tone);
		return m;
	}

	/**
	 * Builds this item's {@code quickStats.items[]} entry.
	 *
	 * @return A tile {@code {id, label, value, tone?}} (no {@code type}); a meter
	 * 	{@code {id, type, label, value, max, text?, tone?}}; or a segmented item
	 * 	{@code {id, type, label, segments[{label, count, tone?}]}}; or a trend item
	 * 	{@code {id, type, label, value?, series?, prior?, polarity?, text?, sparkline?, tone?}}.
	 * @throws IllegalArgumentException If this is a segmented item with no segments.
	 * @throws IllegalStateException If this is a trend item with neither a value nor a series.
	 */
	public JsonMap toMap() {
		var m = new JsonMap();
		m.put("id", id);
		if (kind == Kind.TREND) {
			m.put("type", "trend");
			m.put("label", label);
			m.putAll(toTrendBody());
			var problem = TrendWire.problem(m, false);
			if (problem != null)
				throw new IllegalStateException("QuickStat '" + id + "': " + problem);
			return m;
		}
		if (kind == Kind.TILE) {
			m.put("label", label);
			m.put("value", value);
			if (tone != null)
				m.put("tone", tone);
			return m;
		}
		m.put("type", kind == Kind.METER ? "meter" : "segmented");
		m.put("label", label);
		if (kind == Kind.METER) {
			m.put("value", value);
			m.put("max", max);
			if (inb(text))
				m.put("text", text);
			if (tone != null)
				m.put("tone", tone);
			return m;
		}
		if (segments.isEmpty())
			throw fail("a segmented item needs at least one segment.");
		var list = new ArrayList<JsonMap>(segments.size());
		for (var s : segments) {
			var sm = new JsonMap();
			sm.put("label", s.label());
			sm.put("count", s.count());
			if (s.tone() != null)
				sm.put("tone", s.tone());
			list.add(sm);
		}
		m.put("segments", list);
		return m;
	}
}
