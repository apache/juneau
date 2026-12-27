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

import java.math.*;
import java.sql.Time;
import java.sql.Timestamp;
import java.time.*;
import java.time.format.*;
import java.time.temporal.*;
import java.util.*;
import java.util.function.*;

import org.apache.juneau.marshall.marshaller.Json;

/**
 * Per-column cell conversion for server export.
 *
 * <p>
 * A format turns a bean property value into one of four cell types: <jk>null</jk>, {@link Boolean}, {@link Number}
 * or {@link String}.  The CSV writer prefixes a single quote only on {@link String} cells that start with a formula
 * character; {@link Number} and {@link Boolean} cells are never touched.
 */
@SuppressWarnings({
	"java:S2143" // The export must recognise the legacy java.util and java.sql temporal types that bean properties still carry.
})
public final class ExportFormat {

	/** {@code String.valueOf} of the value, or compact JSON for a map, collection or array; empty (null) for null. */
	public static final ExportFormat RAW = new ExportFormat("raw", ExportFormat::plainText, true);

	/** ISO-8601 for temporal values. */
	public static final ExportFormat ISO = new ExportFormat("iso", ExportFormat::iso, true);

	/** Plain decimal, locale independent; stays a {@link Number}. */
	public static final ExportFormat NUMBER = new ExportFormat("number", ExportFormat::number, true);

	/** {@code true} or {@code false}. */
	public static final ExportFormat BOOL = new ExportFormat("bool", ExportFormat::bool, true);

	/** Like {@link #RAW} but exempt from the CSV formula guard, for text the author knows is numeric. */
	public static final ExportFormat UNSAFE_RAW = new ExportFormat("unsafe-raw", ExportFormat::plainText, false);

	private final String id;
	private final UnaryOperator<Object> fn;
	private final boolean guard;

	private ExportFormat(String id, UnaryOperator<Object> fn, boolean guard) {
		this.id = id;
		this.fn = fn;
		this.guard = guard;
	}

	/**
	 * A custom conversion.  The result is normalized: null, {@link Boolean} and {@link Number} pass through, anything else becomes its string.
	 *
	 * @param fn The conversion.  Must not be <jk>null</jk>.
	 * @return A format that keeps the CSV formula guard on.
	 */
	public static ExportFormat custom(UnaryOperator<Object> fn) {
		if (fn == null)
			throw iaex("fn must not be null");
		return new ExportFormat("custom", fn, true);
	}

	/**
	 * Applies the conversion.
	 *
	 * @param value The property value; may be <jk>null</jk>.
	 * @return null, a {@link Boolean}, a {@link Number} or a {@link String}.
	 */
	public Object apply(Object value) {
		var r = fn.apply(value);
		if (r == null || r instanceof Boolean || r instanceof Number || r instanceof String)
			return r;
		return String.valueOf(r);
	}

	/**
	 * Returns the wire id: {@code raw}, {@code iso}, {@code number}, {@code bool}, {@code unsafe-raw} or {@code custom}.
	 *
	 * @return The id.
	 */
	public String id() { return id; }

	/** @return <jk>false</jk> only for {@link #UNSAFE_RAW}. */
	public boolean guardsFormulas() { return guard; }

	/**
	 * Picks the default for a property type: temporal to {@link #ISO}, numbers to {@link #NUMBER}, booleans to {@link #BOOL}, else {@link #RAW}.
	 *
	 * @param type The property type; may be <jk>null</jk>.
	 * @return A built-in format.
	 */
	@SuppressWarnings({
		"java:S2143" // Legacy java.util.Date values are exported as ISO text, so the type must be named here.
	})
	public static ExportFormat defaultFor(Class<?> type) {
		if (type == null)
			return RAW;
		if (type == boolean.class || type == Boolean.class)
			return BOOL;
		if (type.isPrimitive() && type != char.class || Number.class.isAssignableFrom(type))
			return NUMBER;
		if (Date.class.isAssignableFrom(type) || TemporalAccessor.class.isAssignableFrom(type))
			return ISO;
		return RAW;
	}

	@Override public String toString() { return id; }

	/** The text of a value: compact JSON for a map, collection or array (the form the browser copy writes), else {@code String.valueOf}. */
	private static Object plainText(Object v) {
		if (v == null)
			return null;
		if (v instanceof Map || v instanceof Collection || v.getClass().isArray())
			return Json.of(v);
		return String.valueOf(v);
	}

	@SuppressWarnings({
		"java:S2143" // Legacy java.util.Date values are exported as ISO text, so the type must be named here.
	})
	private static Object iso(Object v) {
		if (v == null)
			return null;
		if (v instanceof Timestamp v2)
			return v2.toInstant().toString();   // Keeps the sub-millisecond part a JDBC timestamp carries.
		if (v instanceof java.sql.Date v2)   // Fully qualified: the simple name Date is taken by java.util.Date below.
			return v2.toLocalDate().toString();   // A calendar date: going through UTC milliseconds can land on the day before.
		if (v instanceof Time v2)
			return v2.toLocalTime().toString();
		if (v instanceof Date v2)
			return Instant.ofEpochMilli(v2.getTime()).toString();   // not toInstant(): other java.sql types throw there: other java.sql types throw there
		if (v instanceof Instant v2)
			return v2.toString();
		if (v instanceof OffsetDateTime v2)
			return DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(v2);
		if (v instanceof ZonedDateTime v2)
			return DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(v2);
		return String.valueOf(v);
	}

	private static Object number(Object v) {
		if (v == null)
			return null;
		if (v instanceof BigDecimal v2)
			return new PlainNumber(v2.toPlainString());
		if (v instanceof Double v2)
			return v2.isNaN() || v2.isInfinite() ? null : new PlainNumber(new BigDecimal(v2.toString()).toPlainString());
		if (v instanceof Float v2)
			return v2.isNaN() || v2.isInfinite() ? null : new PlainNumber(new BigDecimal(v2.toString()).toPlainString());
		if (v instanceof Number v2)
			return plain(v2);
		return String.valueOf(v);
	}

	/** Any other {@link Number}: kept only when its text is a plain decimal; otherwise there is no valid number to write, so <jk>null</jk>. */
	private static Object plain(Number n) {
		try {
			return new PlainNumber(new BigDecimal(n.toString()).toPlainString());
		} catch (NumberFormatException e) {
			return null;
		}
	}

	private static Object bool(Object v) {
		if (v == null)
			return null;
		if (v instanceof Boolean v2)
			return v2;
		return Boolean.valueOf(String.valueOf(v));
	}

	/** A {@link Number} whose {@code toString()} is already the plain decimal text the writers emit. */
	static final class PlainNumber extends Number {
		private static final long serialVersionUID = 1L;
		private final String text;
		PlainNumber(String text) { this.text = text; }
		@Override public int intValue() { return new BigDecimal(text).intValue(); }
		@Override public long longValue() { return new BigDecimal(text).longValue(); }
		@Override public float floatValue() { return new BigDecimal(text).floatValue(); }
		@Override public double doubleValue() { return new BigDecimal(text).doubleValue(); }
		@Override public String toString() { return text; }
	}
}
