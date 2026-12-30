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
package org.apache.juneau.marshall.toml;

import java.math.*;
import java.util.*;

/**
 * A decimal literal read from the wire, carrying both its numeric value and its original text.
 *
 * <h2 class='section'>Description:</h2>
 * <p>
 * The text lets a {@link BigDecimal} target be built from the literal itself, so the scale written by the
 * serializer (for example <c>1.10</c>) is preserved.  Every other target sees the same number the parser
 * produced before: a {@link Double}, or the exact {@link BigDecimal} when a double would lose digits.
 */
final class TomlDecimalLiteral extends Number {

	private static final long serialVersionUID = 1L;

	private final String text;
	private final double value;

	/**
	 * Constructor.
	 *
	 * @param text The literal text, including any sign.
	 * @throws NumberFormatException If the text is not a valid floating-point literal.
	 */
	TomlDecimalLiteral(String text) {
		this.value = Double.parseDouble(text);
		this.text = text;
	}

	/**
	 * Returns the number an untyped read produces for this literal.
	 *
	 * <p>
	 * A {@link Double} unless that would lose digits, in which case the exact {@link BigDecimal}.
	 *
	 * @return The number.
	 */
	Number exact() {
		if (Double.isInfinite(value) || Double.isNaN(value))
			return value;
		try {
			var exact = new BigDecimal(text);
			return exact.compareTo(new BigDecimal(Double.toString(value))) == 0 ? (Number)value : exact;
		} catch (@SuppressWarnings("unused") NumberFormatException e) {
			// Exponent outside the BigDecimal range.
			return value;
		}
	}

	/**
	 * Returns the number an untyped (<c>Object</c> or <c>Number</c>) target receives for this literal.
	 *
	 * <p>
	 * Same as {@link #exact()}, except that a literal whose double overflows to infinity yields the exact
	 * {@link BigDecimal} of the text, falling back to the infinite double only when the exponent is outside the
	 * {@link BigDecimal} range.
	 *
	 * @return The number.
	 */
	Number untyped() {
		if (Double.isInfinite(value)) {
			try {
				return new BigDecimal(text);
			} catch (@SuppressWarnings("unused") NumberFormatException e) {
				// Exponent outside the BigDecimal range.
				return value;
			}
		}
		return exact();
	}

	/**
	 * Returns the {@link BigDecimal} built from the literal text, preserving its scale.
	 *
	 * @return The decimal, or the exact-number fallback converted to a decimal when the exponent is out of range.
	 */
	BigDecimal toBigDecimal() {
		try {
			return new BigDecimal(text);
		} catch (@SuppressWarnings("unused") NumberFormatException e) {
			// Exponent outside the BigDecimal range; the double (possibly infinite) cannot be a BigDecimal either.
			throw new NumberFormatException("Decimal literal out of range: " + text);
		}
	}

	/**
	 * Replaces every literal nested in the specified maps and lists with the number an untyped read produces.
	 *
	 * @param o The value to normalize in place.
	 * @return The normalized value.
	 */
	@SuppressWarnings({"unchecked","rawtypes"})
	static Object unwrap(Object o) {
		if (o instanceof TomlDecimalLiteral o2)
			return o2.untyped();
		if (o instanceof Map o2) {
			for (var e : ((Map<Object,Object>)o2).entrySet())
				e.setValue(unwrap(e.getValue()));
		} else if (o instanceof List o2) {
			((List<Object>)o2).replaceAll(TomlDecimalLiteral::unwrap);
		}
		return o;
	}

	@Override /* Overridden from Number */
	public int intValue() {
		return (int)value;
	}

	@Override /* Overridden from Number */
	public long longValue() {
		return (long)value;
	}

	@Override /* Overridden from Number */
	public float floatValue() {
		return (float)value;
	}

	@Override /* Overridden from Number */
	public double doubleValue() {
		return value;
	}

	@Override /* Overridden from Object */
	public String toString() {
		return text;
	}
}
