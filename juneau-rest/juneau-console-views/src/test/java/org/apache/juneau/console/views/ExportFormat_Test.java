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

import static org.junit.jupiter.api.Assertions.*;

import java.math.*;
import java.sql.Time;
import java.sql.Timestamp;
import java.time.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;

import org.apache.juneau.*;
import org.junit.jupiter.api.*;

/** Cell conversion and file-format ids for server export. */
class ExportFormat_Test extends TestBase {

	@Test void a01_fileFormatIdsAndTypes() {
		assertEquals("text/csv; charset=UTF-8", ExportFileFormat.CSV.contentType());
		assertEquals("application/x-ndjson", ExportFileFormat.NDJSON.contentType());
		assertEquals("application/json", ExportFileFormat.JSON.contentType());
		assertEquals("ndjson", ExportFileFormat.NDJSON.extension());
		assertSame(ExportFileFormat.JSON, ExportFileFormat.parse("json"));
		assertThrows(RuntimeException.class, () -> ExportFileFormat.parse("xlsx"));
		assertThrows(RuntimeException.class, () -> ExportFileFormat.parse(null));
	}

	@Test void b01_rawIsStringValueOfAndNullStaysNull() {
		assertNull(ExportFormat.RAW.apply(null));
		assertEquals("PLACED", ExportFormat.RAW.apply(Status.PLACED));
		assertEquals("12", ExportFormat.RAW.apply(12));          // raw is a string cell, by design
	}

	@Test void b02_isoCoversInstantDateAndLocalTypes() {
		assertEquals("2026-12-20T10:15:30Z", ExportFormat.ISO.apply(Instant.parse("2026-12-20T10:15:30Z")));
		assertEquals("2026-12-20T10:15:30Z", ExportFormat.ISO.apply(Date.from(Instant.parse("2026-12-20T10:15:30Z"))));
		assertEquals("2026-12-20", ExportFormat.ISO.apply(LocalDate.of(2026, 12, 20)));
		assertEquals("2026-12-20T10:15:30+01:00", ExportFormat.ISO.apply(OffsetDateTime.parse("2026-12-20T10:15:30+01:00")));
	}

	@Test void b02b_isoKeepsSqlTimestampPrecisionAndSqlDateAndTimeKeepTheirOwnShape() {
		var ts = Timestamp.from(Instant.parse("2026-12-20T10:15:30.123456789Z"));
		assertEquals("2026-12-20T10:15:30.123456789Z", ExportFormat.ISO.apply(ts));
		assertEquals("2026-12-20", ExportFormat.ISO.apply(java.sql.Date.valueOf("2026-12-20")));
		assertEquals("10:15:30", ExportFormat.ISO.apply(Time.valueOf("10:15:30")));
	}

	@Test void b03b_numberHandlesOtherNumberTypesAndRefusesUnparseableOnes() {
		assertEquals("5", ExportFormat.NUMBER.apply(new AtomicInteger(5)).toString());
		assertEquals("123456789012345678901234567890", ExportFormat.NUMBER.apply(new BigInteger("123456789012345678901234567890")).toString());
		var odd = new Number() {
			@Override public int intValue() { return 0; }
			@Override public long longValue() { return 0; }
			@Override public float floatValue() { return 0; }
			@Override public double doubleValue() { return 0; }
			@Override public String toString() { return "not-a-number"; }
		};
		assertNull(ExportFormat.NUMBER.apply(odd));
	}

	@Test void b03_numberIsPlainDecimalWithADotRegardlessOfLocale() {
		var saved = Locale.getDefault();
		try {
			Locale.setDefault(Locale.GERMANY);
			assertEquals("1234567.5", ExportFormat.NUMBER.apply(1234567.5d).toString());
			assertEquals("100000000000000000000", ExportFormat.NUMBER.apply(new BigDecimal("1E+20")).toString());
			assertEquals("-3", ExportFormat.NUMBER.apply(-3L).toString());
		} finally {
			Locale.setDefault(saved);
		}
		assertTrue(ExportFormat.NUMBER.apply(-3L) instanceof Number, "numeric cells stay Number so the CSV guard skips them");
		assertNull(ExportFormat.NUMBER.apply(Double.NaN));
		assertNull(ExportFormat.NUMBER.apply(Double.POSITIVE_INFINITY));
	}

	@Test void b04_boolIsTrueOrFalse() {
		assertEquals(Boolean.TRUE, ExportFormat.BOOL.apply(true));
		assertEquals(Boolean.FALSE, ExportFormat.BOOL.apply("false"));
		assertNull(ExportFormat.BOOL.apply(null));
	}

	@Test void c01_customFunctionResultIsNormalizedToTheCellTypes() {
		var f = ExportFormat.custom(v -> "x" + v);
		assertEquals("x1", f.apply(1));
		assertTrue(f.guardsFormulas());
	}

	@Test void c02_unsafeRawDisablesTheGuardOnly() {
		assertFalse(ExportFormat.UNSAFE_RAW.guardsFormulas());
		assertEquals("-5", ExportFormat.UNSAFE_RAW.apply("-5"));
	}

	@Test void d01_defaultsComeFromThePropertyType() {
		assertSame(ExportFormat.ISO, ExportFormat.defaultFor(Instant.class));
		assertSame(ExportFormat.ISO, ExportFormat.defaultFor(Date.class));
		assertSame(ExportFormat.ISO, ExportFormat.defaultFor(LocalDate.class));
		assertSame(ExportFormat.NUMBER, ExportFormat.defaultFor(long.class));
		assertSame(ExportFormat.NUMBER, ExportFormat.defaultFor(BigDecimal.class));
		assertSame(ExportFormat.BOOL, ExportFormat.defaultFor(boolean.class));
		assertSame(ExportFormat.BOOL, ExportFormat.defaultFor(Boolean.class));
		assertSame(ExportFormat.RAW, ExportFormat.defaultFor(String.class));
		assertSame(ExportFormat.RAW, ExportFormat.defaultFor(Status.class));
	}

	@Test void e01_columnCarriesTheFormatAndIgnoresRenderers() {
		var col = Column.create("shipDate").label("Ship date").render("date").exportFormat(ExportFormat.ISO);
		assertSame(ExportFormat.ISO, col.exportFormat());
		assertNull(Column.create("x").exportFormat(), "unset means 'choose from the property type'");
	}

	@Test void e02_catalogMapCarriesOnlyTheFormatId() {
		assertEquals("iso", Column.create("x").exportFormat(ExportFormat.ISO).toCatalogMap().get("exportFormat"));
		assertFalse(Column.create("x").toCatalogMap().containsKey("exportFormat"));
	}

	@Test void f01_nullsAndFallbacksOfTheBuiltInConversions() {
		assertNull(ExportFormat.ISO.apply(null));
		assertNull(ExportFormat.NUMBER.apply(null));
		assertEquals("2026-12-20T10:15:30+01:00", ExportFormat.ISO.apply(ZonedDateTime.parse("2026-12-20T10:15:30+01:00[Europe/Paris]")));
		assertEquals("2.5", ExportFormat.NUMBER.apply(2.5f).toString());
		assertNull(ExportFormat.NUMBER.apply(Float.NaN));
		assertNull(ExportFormat.NUMBER.apply(Float.NEGATIVE_INFINITY));
		assertEquals("abc", ExportFormat.NUMBER.apply("abc"));
	}

	@Test void f02_customRejectsNullAndStringifiesOtherResults() {
		assertThrows(IllegalArgumentException.class, () -> ExportFormat.custom(null));
		assertEquals("PLACED", ExportFormat.custom(v -> Status.PLACED).apply(1));
	}

	@Test void f03_typelessDefaultToStringAndPlainNumberViews() {
		assertSame(ExportFormat.RAW, ExportFormat.defaultFor(null));
		assertEquals("number", ExportFormat.NUMBER.toString());
		var n = (Number)ExportFormat.NUMBER.apply(new BigDecimal("12.75"));
		assertEquals(12, n.intValue());
		assertEquals(12L, n.longValue());
		assertEquals(12.75f, n.floatValue());
		assertEquals(12.75d, n.doubleValue());
	}

	@Test void f04_nestedValuesWriteAsCompactJson() {
		var m = new LinkedHashMap<String,Object>();
		m.put("a", 1);
		m.put("b", List.of(2, "x"));
		assertEquals("{\"a\":1,\"b\":[2,\"x\"]}", ExportFormat.RAW.apply(m));
		assertEquals("[1,2]", ExportFormat.RAW.apply(List.of(1, 2)));
		assertEquals("[\"a\"]", ExportFormat.UNSAFE_RAW.apply(new String[] {"a"}));
		assertEquals("plain", ExportFormat.RAW.apply("plain"));
	}

	@Test void f05_wholeSecondInstantsHaveNoFraction() {
		assertEquals("1970-01-01T00:00:00Z", ExportFormat.ISO.apply(new Date(0)));
		assertEquals("1970-01-01T00:00:01.500Z", ExportFormat.ISO.apply(new Date(1500)));
	}

	enum Status { PLACED }
}
