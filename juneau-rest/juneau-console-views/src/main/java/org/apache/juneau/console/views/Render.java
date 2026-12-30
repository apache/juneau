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

import java.util.*;

import org.apache.juneau.commons.bean.*;
import org.apache.juneau.console.widgets.*;

/**
 * A named cell-renderer reference in the {@code VIEW_META} wire contract.
 *
 * <p>
 * Serializes to the canonical object form <c>{"id":"tag","meta":{"field":"status"}}</c>; the optional
 * {@link #meta} and {@link #popover} members are omitted from the wire when unset.  The client
 * {@code juneau-renders.js} registry looks up {@link #id} and invokes the matching renderer, passing the
 * {@link #meta} map through as per-column context (and painting {@link #popover}, when present, from row data
 * already on the client).  Typed factories exist for the renderers that take structured metadata:
 * {@link #progress(int)}, {@link #pill(String)}, {@link #spark()} and {@link #editSelect(String,String)}.  Timestamp renderers ({@code ts-zulu}, {@code datetime})
 * honor {@code meta.popup}: {@code off} disables the local/California hover popup; {@code ts-zulu} defaults
 * the popup on, {@code datetime} defaults it off.
 *
 * <p>
 * A compact string sugar is supported via {@link #parse(String)}: everything after the <b>first</b> colon becomes
 * <c>meta.field</c> &mdash; e.g. <c>"tag:status"</c> &rarr; <c>{id:"tag", meta:{field:"status"}}</c> and
 * <c>"date"</c> &rarr; <c>{id:"date"}</c>.
 *
 * <h2 class='section'>See Also:</h2>
 * <ul>
 * 	<li class='jc'>{@link ViewTable}
 * </ul>
 */
@BeanType(properties="id,meta,popover")
@SuppressWarnings({
	"java:S1192", // Repeated literals are wire-format property names; constants would obscure the shapes.
	"java:S1845" // Fluent-builder setters intentionally mirror field names (Juneau DSL convention).
})
public class Render {

	/** The renderer id (registry key in {@code juneau-renders.js}). */
	public String id;

	/** Optional per-column renderer metadata.  Omitted from the wire when absent. */
	public Map<String,Object> meta;

	/**
	 * Creates a renderer reference with the specified id and no metadata.
	 *
	 * @param id The renderer id.  Must not be <jk>null</jk>.
	 * @return A new {@link Render}.
	 */
	public static Render of(String id) {
		var r = new Render();
		r.id = id;
		return r;
	}

	/**
	 * Parses a render-id string into a {@link Render}, applying the <c>"id:field"</c> string sugar.
	 *
	 * <p>
	 * Everything after the <b>first</b> colon becomes <c>meta.field</c>; a bare id (no colon) yields a
	 * metadata-free renderer.
	 *
	 * @param s The render-id string.  Must not be <jk>null</jk> or blank.
	 * @return A new {@link Render}.
	 */
	public static Render parse(String s) {
		if (ib(s))
			throw iaex("Render id must not be null or blank.");
		var i = s.indexOf(':');
		if (i < 0)
			return of(s);
		return of(s.substring(0, i)).meta("field", s.substring(i + 1));
	}

	/**
	 * Adds a metadata key/value pair to this renderer reference.
	 *
	 * @param key The metadata key.  Must not be <jk>null</jk>.
	 * @param value The metadata value.  Serialized as given, so a {@link Number} or {@link Boolean} stays a JSON
	 * 	number or boolean (for example {@code meta("places", 2)}).
	 * @return This object.
	 */
	public Render meta(String key, Object value) {
		if (meta == null)
			meta = m();
		meta.put(key, value);
		return this;
	}

	/**
	 * Maps one cell value to a status tone on a {@code pill} renderer.
	 *
	 * <p>
	 * Emits {@code meta.tones[value] = tone.wire()}.  Value matching is exact and case-sensitive against the string
	 * the chip displays.  Re-adding a value replaces its tone and keeps its position.
	 *
	 * <h4 class='section'>Precedence (first hit wins):</h4>
	 * <ol>
	 * 	<li>An entry added here.
	 * 	<li>A slot pinned with {@link #category(String,int)}.
	 * 	<li>{@link #categorical()}: the value's hashed palette slot.
	 * 	<li>The column-wide tone from {@link #pill(StatusTone)}.
	 * 	<li>Otherwise no colour class; but in a column that uses {@code tone(...)} or {@code category(...)} an
	 * 		unmapped value renders as a neutral (grey) chip.
	 * </ol>
	 *
	 * <h4 class='section'>Example:</h4>
	 * <p class='bjava'>
	 * 	<jc>// Renders as {id:"pill",meta:{tones:{AVAILABLE:"success",SOLD:"neutral"}}}.</jc>
	 * 	Render <jv>r</jv> = Render.<jsm>pill</jsm>()
	 * 		.tone(<js>"AVAILABLE"</js>, StatusTone.<jsf>SUCCESS</jsf>)
	 * 		.tone(<js>"SOLD"</js>, StatusTone.<jsf>NEUTRAL</jsf>);
	 * </p>
	 *
	 * @param value The cell value, case-sensitive.  Must not be <jk>null</jk> or blank.
	 * @param tone The status tone.  Must not be <jk>null</jk>.
	 * @return This object.
	 * @throws IllegalStateException If this is not a {@code pill} renderer.
	 * @throws IllegalArgumentException If {@code value} is <jk>null</jk> or blank, or {@code tone} is <jk>null</jk>.
	 */
	public Render tone(String value, StatusTone tone) {
		requirePill("tone");
		if (! inb(value) || tone == null)
			throw new IllegalArgumentException("tone(value, tone) requires a non-blank value and a non-null tone");
		nested("tones").put(value, tone.wire());
		return this;
	}

	/**
	 * Colours every distinct value of a {@code pill} column from the categorical palette.
	 *
	 * <p>
	 * Emits {@code meta.categorical = true}.  A value without an explicit {@link #tone(String,StatusTone)} or
	 * {@link #category(String,int)} entry gets a stable colour from {@link PillPalette#slot(String)}: the same value
	 * has the same colour on every page.  Hashing is case-sensitive, and hashing {@code N} values into
	 * {@link PillPalette#SIZE} slots can collide; pin a closed set with {@link #category(String,int)}.
	 * See {@link #tone(String,StatusTone)} for the full precedence.
	 *
	 * @return This object.
	 * @throws IllegalStateException If this is not a {@code pill} renderer.
	 */
	public Render categorical() {
		requirePill("categorical");
		meta("categorical", true);
		return this;
	}

	/**
	 * Pins one cell value of a {@code pill} column to a categorical palette slot.
	 *
	 * <p>
	 * Emits {@code meta.categories[value] = slot}.  Use it for a closed value set so the values get distinct colours
	 * instead of a hash collision.  Value matching is exact and case-sensitive.  See
	 * {@link #tone(String,StatusTone)} for the full precedence.
	 *
	 * @param value The cell value, case-sensitive.  Must not be <jk>null</jk> or blank.
	 * @param slot The palette slot, 1 through {@link PillPalette#SIZE}.
	 * @return This object.
	 * @throws IllegalStateException If this is not a {@code pill} renderer.
	 * @throws IllegalArgumentException If {@code value} is <jk>null</jk> or blank, or {@code slot} is out of range.
	 */
	public Render category(String value, int slot) {
		requirePill("category");
		if (! inb(value) || slot < 1 || slot > PillPalette.SIZE)
			throw new IllegalArgumentException("category(value, slot) requires a non-blank value and a slot from 1 to " + PillPalette.SIZE);
		nested("categories").put(value, slot);
		return this;
	}

	/**
	 * Gives one cell value of a {@code pill} column its display text.
	 *
	 * <p>
	 * Emits {@code meta.labels[value] = text}.  The chip shows the text instead of the stored value; the CSS class
	 * tokens, the tone and category lookups, sorting, export and the row data keep using the stored value, so colours
	 * and exports do not depend on the language.  A value without an entry shows itself.  Value matching is exact and
	 * case-sensitive, and re-adding a value replaces its text and keeps its position.
	 *
	 * <p>
	 * Resolve the text on the server, for the request's language, as the other labels are.
	 *
	 * <h4 class='section'>Filters and search:</h4>
	 * <p>
	 * On a column with labels, a column filter or search term typed in the shown language is mapped back to the stored
	 * value: a label inside a column filter expression, a label that is the whole global search term, and (on a
	 * client-filtered table) the shown text in a global search.  Exports still write the stored value.
	 *
	 * <h4 class='section'>Example:</h4>
	 * <p class='bjava'>
	 * 	<jc>// Renders as {id:"pill",meta:{labels:{WON:"Gagn&eacute;e"}}}.</jc>
	 * 	Render <jv>r</jv> = Render.<jsm>pill</jsm>().label(<js>"WON"</js>, <js>"Gagn&eacute;e"</js>);
	 * </p>
	 *
	 * @param value The cell value, case-sensitive.  Must not be <jk>null</jk> or blank.
	 * @param text The display text.  Must not be <jk>null</jk> or blank.
	 * @return This object.
	 * @throws IllegalStateException If this is not a {@code pill} renderer.
	 * @throws IllegalArgumentException If {@code value} or {@code text} is <jk>null</jk> or blank.
	 */
	public Render label(String value, String text) {
		requirePill("label");
		if (! inb(value) || ! inb(text))
			throw new IllegalArgumentException("label(value, text) requires a non-blank value and a non-blank text");
		nested("labels").put(value, text);
		return this;
	}

	/**
	 * Gives several values of a {@code pill} column their display text from a label source.
	 *
	 * <p>
	 * For each value, looks up {@code keyPrefix + value.toLowerCase()} in the source and calls
	 * {@link #label(String,String)} with the result.  A value whose key is missing is skipped and shows itself.
	 *
	 * @param source The label source, usually for the request's language.  Must not be <jk>null</jk>.
	 * @param keyPrefix The key prefix, such as <js>"app.pill.status."</js>.
	 * @param values The stored values to label.  Must not be <jk>null</jk>, and no value may be <jk>null</jk>.
	 * @return This object.
	 * @throws IllegalStateException If this is not a {@code pill} renderer.
	 * @throws IllegalArgumentException If {@code source}, {@code keyPrefix} or {@code values} is <jk>null</jk>, or a value is <jk>null</jk>.
	 */
	public Render labels(LabelSource source, String keyPrefix, String...values) {
		requirePill("labels");
		if (source == null || keyPrefix == null || values == null)
			throw new IllegalArgumentException("labels(source, keyPrefix, values) requires a non-null source, key prefix and values");
		for (var v : values) {
			if (v == null)
				throw new IllegalArgumentException("labels(source, keyPrefix, values) does not accept a null value");
			var text = source.find(keyPrefix + v.toLowerCase(Locale.ROOT));
			if (inb(text))
				label(v, text);
		}
		return this;
	}

	private void requirePill(String method) {
		if (! "pill".equals(id))
			throw new IllegalStateException(method + "(...) is only valid on a pill renderer, not '" + id + "'");
	}

	@SuppressWarnings("unchecked")
	private Map<String,Object> nested(String key) {
		if (meta == null)
			meta = m();
		return (Map<String,Object>)meta.computeIfAbsent(key, k -> new LinkedHashMap<String,Object>());
	}

	/**
	 * Optional per-cell popover, omitted from the wire when unset.
	 *
	 * <p>
	 * The runtime appends a sibling trigger next to the rendered cell and paints the popover from row data
	 * already on the client.  Never assigned {@code innerHTML}.
	 */
	public CellPopover popover;

	/**
	 * Sets the optional per-cell popover.
	 *
	 * @param value The popover definition.  Can be <jk>null</jk> to unset.
	 * @return This object.
	 */
	public Render popover(CellPopover value) {
		popover = value;
		return this;
	}

	/**
	 * Creates a {@code progress} renderer with the given maximum (denominator).
	 *
	 * <p>
	 * Equivalent to {@code Render.of("progress").meta("max", String.valueOf(max))}.  Chain
	 * {@link #meta(String,Object)} for {@code label} / {@code field}.
	 *
	 * @param max The ratio denominator.  Serialized as the string {@code meta.max}.
	 * @return A new {@link Render}.
	 */
	public static Render progress(int max) {
		return of("progress").meta("max", String.valueOf(max));
	}

	/**
	 * Creates a {@code progress} renderer with maximum and optional warn/exceeds thresholds.
	 *
	 * <p>
	 * {@code warn} and {@code exceeds} are omitted from {@code meta} when <jk>null</jk>.  A boxed {@code 0} is a
	 * real threshold ({@code "0"}), not omitted.
	 *
	 * @param max The ratio denominator.
	 * @param warn Warn threshold in the same units as the cell value.  Can be <jk>null</jk>.
	 * @param exceeds Exceeds threshold in the same units as the cell value.  Can be <jk>null</jk>.
	 * @return A new {@link Render}.
	 */
	public static Render progress(int max, Integer warn, Integer exceeds) {
		var r = progress(max);
		if (warn != null)
			r.meta("warn", String.valueOf(warn));
		if (exceeds != null)
			r.meta("exceeds", String.valueOf(exceeds));
		return r;
	}

	/**
	 * Creates a {@code pill} renderer with the leading dot on and the tone inherited from the chip theme.
	 *
	 * <p>
	 * Equivalent to {@code Render.of("pill")}.  The dot color follows the {@code .tag.<field>.<value>} theme
	 * ({@code currentColor}) until an explicit {@code tone} is chosen.  Chain {@link #meta(String,Object)} for
	 * {@code field}, {@code dot} ({@code on}|{@code off}) and {@code action} (a {@code rowActions} id).
	 *
	 * <p>
	 * {@code action} is optional and only meaningful on a table column: a pill named on a field-grid fill
	 * sink is unconditionally display-only and rejects an {@code action} outright.
	 *
	 * @return A new {@link Render}.
	 */
	public static Render pill() {
		return of("pill");
	}

	/**
	 * Creates a {@code pill} renderer with an explicit dot tone.
	 *
	 * <p>
	 * {@code tone} is one of the five status tones
	 * {@code info}|{@code success}|{@code warning}|{@code error}|{@code neutral} (see
	 * {@link StatusTone}).  A <jk>null</jk> or blank {@code tone} is omitted
	 * from {@code meta} (identical to {@link #pill()}); {@code neutral} is emitted verbatim and, like an absent tone,
	 * leaves the dot inheriting {@code currentColor}.  The tone is not validated server-side: the client
	 * (<c>NS._render.pillTones</c>) ignores an off-palette token, so the dot gets no tone class.  Prefer
	 * {@link #pill(StatusTone)} to stay on the palette.
	 *
	 * <p>
	 * Not to be confused with {@link #progress(int, Integer, Integer)}'s {@code warn}/{@code exceeds} meta, which are
	 * numeric thresholds rather than tone names and share no vocabulary with this palette.
	 *
	 * @param tone The explicit dot tone.  Can be <jk>null</jk> or blank to inherit.
	 * @return A new {@link Render}.
	 */
	public static Render pill(String tone) {
		var r = pill();
		if (inb(tone))
			r.meta("tone", tone);
		return r;
	}

	/**
	 * Creates a {@code pill} renderer with an explicit dot tone taken from the {@link StatusTone} palette.
	 *
	 * <p>
	 * Equivalent to <c>pill(tone == <jk>null</jk> ? <jk>null</jk> : tone.wire())</c>; a <jk>null</jk> tone is
	 * omitted from {@code meta}, identical to {@link #pill()}.
	 *
	 * <h4 class='section'>Example:</h4>
	 * <p class='bjava'>
	 * 	<jc>// Renders as {id:"pill",meta:{tone:"warning"}}.</jc>
	 * 	Render <jv>r</jv> = Render.<jsm>pill</jsm>(StatusTone.<jsf>WARNING</jsf>);
	 * </p>
	 *
	 * @param tone The explicit dot tone.  Can be <jk>null</jk> to inherit.
	 * @return A new {@link Render}.
	 */
	public static Render pill(StatusTone tone) {
		return pill(tone == null ? null : tone.wire());
	}

	/**
	 * Creates a {@code spark} renderer: a sparkline drawn from a series cell.
	 *
	 * <p>
	 * The cell value is an array of numbers, a comma- or space-separated string of numbers, or an array of
	 * <c>{t,v}</c> points.  Chain {@link #kind(String)}, {@link #dots(boolean)}, {@link #lastDot(boolean)},
	 * {@link #width(int)}, {@link #height(int)}, {@link #label(String)}, {@link #min(double)}, {@link #max(double)}
	 * and {@link #maxPoints(int)} to shape it; every one is omitted from the wire until set.
	 *
	 * <p>
	 * A spark column sorts and filters by the series' last value on a client-side table.  The server cannot sort or
	 * search a series, so the client turns both off on a server-side table.
	 *
	 * <h4>Example:</h4>
	 * <p class='bjava'>
	 * 	<jc>// Renders as {id:"spark",meta:{kind:"area",lastDot:true}}.</jc>
	 * 	Render <jv>r</jv> = Render.<jsm>spark</jsm>().kind(<js>"area"</js>).lastDot(<jk>true</jk>);
	 * </p>
	 *
	 * @return A new {@link Render}.
	 */
	public static Render spark() {
		return of("spark");
	}

	/**
	 * Sets the sparkline shape of a {@code spark} renderer.
	 *
	 * @param value One of {@code line} (default), {@code area} or {@code bar}.
	 * @return This object.
	 * @throws IllegalStateException If this is not a {@code spark} renderer.
	 * @throws IllegalArgumentException If the value is not one of the three kinds.
	 */
	public Render kind(String value) {
		requireSpark("kind");
		if (! SPARK_KINDS.contains(value))
			throw iaex("kind(value) must be one of %s, not '%s'", SPARK_KINDS, value);
		return meta("kind", value);
	}

	/**
	 * Marks the minimum and maximum points of a {@code spark} renderer with a dot.
	 *
	 * @param value Whether to draw the dots.
	 * @return This object.
	 * @throws IllegalStateException If this is not a {@code spark} renderer.
	 */
	public Render dots(boolean value) {
		requireSpark("dots");
		return meta("dots", value);
	}

	/**
	 * Draws a dot on the last point of a {@code spark} renderer and shows the last value beside it.
	 *
	 * @param value Whether to draw the last-value dot.
	 * @return This object.
	 * @throws IllegalStateException If this is not a {@code spark} renderer.
	 */
	public Render lastDot(boolean value) {
		requireSpark("lastDot");
		return meta("lastDot", value);
	}

	/**
	 * Sets the width of a {@code spark} renderer.
	 *
	 * @param value The width in pixels, from 16 to 400 (the client default is 80).
	 * @return This object.
	 * @throws IllegalStateException If this is not a {@code spark} renderer.
	 * @throws IllegalArgumentException If the value is outside 16 to 400.
	 */
	public Render width(int value) {
		requireSpark("width");
		if (value < 16 || value > 400)
			throw iaex("width(value) must be from 16 to 400, not %s", value);
		return meta("width", value);
	}

	/**
	 * Sets the height of a {@code spark} renderer.
	 *
	 * @param value The height in pixels, from 8 to 80 (the client default is 20).
	 * @return This object.
	 * @throws IllegalStateException If this is not a {@code spark} renderer.
	 * @throws IllegalArgumentException If the value is outside 8 to 80.
	 */
	public Render height(int value) {
		requireSpark("height");
		if (value < 8 || value > 80)
			throw iaex("height(value) must be from 8 to 80, not %s", value);
		return meta("height", value);
	}

	/**
	 * Sets the accessible name that starts the summary of a {@code spark} renderer (the default is {@code Trend}).
	 *
	 * @param value The label.  Must not be <jk>null</jk> or blank.
	 * @return This object.
	 * @throws IllegalStateException If this is not a {@code spark} renderer.
	 * @throws IllegalArgumentException If the label is blank.
	 */
	public Render label(String value) {
		requireSpark("label");
		if (ib(value))
			throw iaex("label(value) must not be null or blank.");
		return meta("label", value);
	}

	/**
	 * Pins the lower bound of the value axis of a {@code spark} renderer (the default is the series minimum).
	 *
	 * @param value The lower bound.  Must be finite, and below {@link #max(double)} when both are set.
	 * @return This object.
	 * @throws IllegalStateException If this is not a {@code spark} renderer.
	 * @throws IllegalArgumentException If the value is not finite, or is not below an already-set maximum.
	 */
	public Render min(double value) {
		requireSpark("min");
		var hi = meta == null ? null : meta.get("max");
		if (! Double.isFinite(value) || (hi instanceof Number n && value >= n.doubleValue()))
			throw iaex("min(value) must be finite and below max, not %s", value);
		return meta("min", bound(value));
	}

	/**
	 * Pins the upper bound of the value axis of a {@code spark} renderer (the default is the series maximum).
	 *
	 * @param value The upper bound.  Must be finite, and above {@link #min(double)} when both are set.
	 * @return This object.
	 * @throws IllegalStateException If this is not a {@code spark} renderer.
	 * @throws IllegalArgumentException If the value is not finite, or is not above an already-set minimum.
	 */
	public Render max(double value) {
		requireSpark("max");
		var lo = meta == null ? null : meta.get("min");
		if (! Double.isFinite(value) || (lo instanceof Number n && value <= n.doubleValue()))
			throw iaex("max(value) must be finite and above min, not %s", value);
		return meta("max", bound(value));
	}

	/**
	 * Caps the number of points a {@code spark} renderer draws; the client draws no more than that.
	 *
	 * @param value The cap, from 2 to 500 (the client default is 200).
	 * @return This object.
	 * @throws IllegalStateException If this is not a {@code spark} renderer.
	 * @throws IllegalArgumentException If the value is outside 2 to 500.
	 */
	public Render maxPoints(int value) {
		requireSpark("maxPoints");
		if (value < 2 || value > 500)
			throw iaex("maxPoints(value) must be from 2 to 500, not %s", value);
		return meta("maxPoints", value);
	}

	/**
	 * Creates an {@code edit} renderer whose pencil swaps the cell for a drop-down and commits through a row action.
	 *
	 * <p>
	 * Emits {@code {id:"edit", meta:{action, column, input:"select"}}}.  The pencil shows only on rows where the action's
	 * {@code visibleWhen} passes, and is disabled with the reason when its {@code enabledWhen} fails; the commit sends
	 * {@code {fields:{<column>:<chosen value>}}} through the action, and a server refusal stays in the editor.  Chain
	 * {@link #options(String...)} or {@link #options(Map)} for one list shared by every row, and
	 * {@link #optionsField(String)} for a list that comes from each row.
	 *
	 * <h4 class='section'>Example:</h4>
	 * <p class='bjava'>
	 * 	<jc>// Renders as {id:"edit",meta:{action:"set-stage",column:"stage",input:"select",optionsField:"stageOptions"}}.</jc>
	 * 	Render <jv>r</jv> = Render.<jsm>editSelect</jsm>(<js>"set-stage"</js>, <js>"stage"</js>).optionsField(<js>"stageOptions"</js>);
	 * </p>
	 *
	 * @param action The {@code rowActions} id the edit commits through.  Must not be <jk>null</jk> or blank.
	 * @param column The row field the chosen value is sent as.  Must not be <jk>null</jk> or blank.
	 * @return A new {@link Render}.
	 */
	public static Render editSelect(String action, String column) {
		if (ib(action) || ib(column))
			throw iaex("editSelect(action, column) requires a non-blank action and column");
		return of("edit").meta("action", action).meta("column", column).meta("input", "select");
	}

	/**
	 * Sets the list every row of an {@code edit} select offers; each value is also its label.
	 *
	 * <p>
	 * Emits {@code meta.options} as an array of strings.  A row's own list (see {@link #optionsField(String)}) wins over
	 * this one.
	 *
	 * @param values The values, in display order.  Must not be empty, and must not hold a <jk>null</jk>.
	 * @return This object.
	 * @throws IllegalStateException If this is not an {@code edit} renderer.
	 * @throws IllegalArgumentException If {@code values} is empty or holds a <jk>null</jk>.
	 */
	public Render options(String...values) {
		requireEdit("options");
		if (values == null || values.length == 0 || Arrays.stream(values).anyMatch(Objects::isNull))
			throw iaex("options(values) requires at least one value and no nulls");
		return meta("options", List.of(values));
	}

	/**
	 * Sets the list every row of an {@code edit} select offers, with a label for each value.
	 *
	 * <p>
	 * Emits {@code meta.options} as an array of {@code {value, label}} pairs, in the map's iteration order: the editor
	 * shows the label and sends the value.  Use a {@link LinkedHashMap} to keep an order.
	 *
	 * @param valuesToLabels The value-to-label pairs.  Must not be empty, and must not hold a <jk>null</jk> value or label.
	 * @return This object.
	 * @throws IllegalStateException If this is not an {@code edit} renderer.
	 * @throws IllegalArgumentException If the map is empty or holds a <jk>null</jk>.
	 */
	public Render options(Map<String,String> valuesToLabels) {
		requireEdit("options");
		if (valuesToLabels == null || valuesToLabels.isEmpty())
			throw iaex("options(map) requires at least one value");
		var list = new ArrayList<Map<String,Object>>();
		for (var e : valuesToLabels.entrySet()) {
			if (e.getKey() == null || e.getValue() == null)
				throw iaex("options(map) must not hold a null value or label");
			var pair = new LinkedHashMap<String,Object>();
			pair.put("value", e.getKey());
			pair.put("label", e.getValue());
			list.add(pair);
		}
		return meta("options", list);
	}

	/**
	 * Names the row field that holds the list this row's {@code edit} select offers.
	 *
	 * <p>
	 * Emits {@code meta.optionsField}.  The field holds an array of strings or {@code {value, label}} pairs, so each row
	 * can offer its own choices.  A row whose field holds an empty array shows no pencil at all, and a row without the
	 * field falls back to the shared {@link #options(String...) options}.
	 *
	 * @param rowField The row field name.  Must not be <jk>null</jk> or blank.
	 * @return This object.
	 * @throws IllegalStateException If this is not an {@code edit} renderer.
	 * @throws IllegalArgumentException If {@code rowField} is <jk>null</jk> or blank.
	 */
	public Render optionsField(String rowField) {
		requireEdit("optionsField");
		if (ib(rowField))
			throw iaex("optionsField(rowField) requires a non-blank row field");
		return meta("optionsField", rowField);
	}

	private void requireEdit(String method) {
		if (! eq(id, "edit"))
			throw new IllegalStateException(method + "(...) is only valid on an edit renderer, not '" + id + "'");
	}

	private static final Set<String> SPARK_KINDS = new LinkedHashSet<>(List.of("line", "area", "bar"));

	/** A whole-number bound goes on the wire as an integer ({@code 0}, not {@code 0.0}). */
	private static Number bound(double value) {
		return value == Math.rint(value) && Math.abs(value) < 1e15 ? (Number)Long.valueOf((long)value) : (Number)Double.valueOf(value);
	}

	private void requireSpark(String method) {
		if (! eq(id, "spark"))
			throw new IllegalStateException(method + "(...) is only valid on a spark renderer, not '" + id + "'");
	}
}
