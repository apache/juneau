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

import static java.nio.charset.StandardCharsets.*;
import static org.junit.jupiter.api.Assertions.*;

import java.io.*;
import java.math.BigDecimal;
import java.util.*;

import org.apache.juneau.*;
import org.junit.jupiter.api.*;

/** Streaming writers: framing, escaping and the CSV formula guard. */
@SuppressWarnings({
	"resource" // Writers wrap in-memory buffers and deliberately-failing streams; nothing external is held open.
})
class ExportWriters_Test extends TestBase {

	private static final List<Boolean> GUARD = List.of(true, true);

	private static String write(ExportFileFormat f, List<Boolean> guard, List<List<Object>> rows) {
		var out = new ByteArrayOutputStream();
		try (var w = ExportWriters.of(f, out, guard)) {
			w.header(List.of("id", "note"), List.of("ID", "Note, with \"comma\""));
			for (var r : rows)
				w.row(r);
		}
		return out.toString(UTF_8);
	}

	@Test void a01b_nonFiniteNumbersAreEmptyInCsvAndNullInJson() {
		var csv = write(ExportFileFormat.CSV, GUARD, List.of(Arrays.asList(Double.NaN, Double.POSITIVE_INFINITY)));
		assertEquals("ID,\"Note, with \"\"comma\"\"\"\r\n,\r\n", csv);
		var json = write(ExportFileFormat.JSON, GUARD, List.of(Arrays.asList(Double.NEGATIVE_INFINITY, Float.NaN)));
		assertFalse(json.contains("Infinity"));
		assertFalse(json.contains("NaN"));
		assertTrue(json.contains("null"));
	}

	@Test void a01c_bigDecimalKeepsDecimalFormInsteadOfGrowingDigits() {
		var csv = write(ExportFileFormat.CSV, GUARD, List.of(Arrays.asList(new BigDecimal("1E+3"), "x")));
		assertTrue(csv.contains("\r\n1E+3,x\r\n"), csv);
	}

	@Test void a01_csvUsesCrlfQuotesAndNoBom() {
		var s = write(ExportFileFormat.CSV, GUARD, List.of(Arrays.asList(1L, "a\nb"), Arrays.asList(2L, "say \"hi\"")));
		assertEquals("ID,\"Note, with \"\"comma\"\"\"\r\n1,\"a\nb\"\r\n2,\"say \"\"hi\"\"\"\r\n", s);
		assertFalse(s.startsWith("﻿"));
	}

	@Test void a02_csvNullIsEmptyAndUnicodeSurvives() {
		var s = write(ExportFileFormat.CSV, GUARD, List.of(Arrays.asList(null, "café ☃ 😀")));
		assertEquals("ID,\"Note, with \"\"comma\"\"\"\r\n,café ☃ 😀\r\n", s);
	}

	@Test void a03_csvCellsBeyondTheGuardListAreNotGuarded() {
		var out = new ByteArrayOutputStream();
		try (var w = ExportWriters.of(ExportFileFormat.CSV, out, List.of(true))) {
			w.header(List.of("a", "b"), List.of("A", "B"));
			w.row(Arrays.asList("=x", "=y"));
		}
		assertEquals("A,B\r\n'=x,=y\r\n", out.toString(UTF_8));
	}

	@Test void a04_csvCarriageReturnAloneForcesQuoting() {
		var s = write(ExportFileFormat.CSV, GUARD, List.of(Arrays.asList(1L, "a\rb")));
		assertTrue(s.endsWith("1,\"a\rb\"\r\n"), s);
	}

	@Test void b01_ndjsonOneObjectPerLineKeyedByName() {
		var s = write(ExportFileFormat.NDJSON, GUARD, List.of(Arrays.asList(1L, "x"), Arrays.asList(2L, null)));
		assertEquals("{\"id\":1,\"note\":\"x\"}\n{\"id\":2,\"note\":null}\n", s);
	}

	@Test void b02_ndjsonEscapesControlCharactersQuotesAndSeparators() {
		var s = write(ExportFileFormat.NDJSON, GUARD, List.of(Arrays.asList(1L, "a\"b\\c\n\t\u0001\r\b\f" + (char)0x2028 + (char)0x2029)));
		assertEquals("{\"id\":1,\"note\":\"a\\\"b\\\\c\\n\\t\\u0001\\r\\b\\f\\u2028\\u2029\"}\n", s);
	}

	@Test void b03_ndjsonNonFiniteNumbersBecomeNull() {
		var s = write(ExportFileFormat.NDJSON, GUARD, List.of(Arrays.asList(Double.NaN, Float.POSITIVE_INFINITY)));
		assertEquals("{\"id\":null,\"note\":null}\n", s);
	}

	@Test void c01_jsonIsAValidArrayForZeroOneAndManyRows() {
		assertEquals("[]", write(ExportFileFormat.JSON, GUARD, List.of()));
		assertEquals("[{\"id\":1,\"note\":\"x\"}]", write(ExportFileFormat.JSON, GUARD, List.of(Arrays.asList(1L, "x"))));
		assertEquals("[{\"id\":1,\"note\":\"x\"},{\"id\":2,\"note\":\"y\"}]",
			write(ExportFileFormat.JSON, GUARD, List.of(Arrays.asList(1L, "x"), Arrays.asList(2L, "y"))));
	}

	@Test void c02_jsonBooleansAndNumbersAreTyped() {
		var s = write(ExportFileFormat.JSON, GUARD, List.of(Arrays.asList(new ExportFormat.PlainNumber("1.50"), Boolean.TRUE)));
		assertEquals("[{\"id\":1.50,\"note\":true}]", s);
	}

	@Test void d01_formulaGuardPrefixesStringsThatStartWithAFormulaTriggerTabLineFeedOrCarriageReturn() {
		for (var c : List.of("=1+1", "+1", "-1", "@SUM(A1)", "\t=1", "\r=1", "\n=1", "\tplain"))
			assertEquals("'" + c, ExportWriters.guardCsv(c), c);
		for (var c : List.of("", "a=1", "1", " =1", "'=1", "x-1", "é", "a\t=1"))   // leading space is not trimmed; only the first character counts
			assertEquals(c, ExportWriters.guardCsv(c), c);
	}

	@Test void d02_numericAndBooleanCellsAreNeverTouched() {
		var s = write(ExportFileFormat.CSV, GUARD, List.of(Arrays.asList(-5L, Boolean.TRUE), Arrays.asList(new ExportFormat.PlainNumber("-0.5"), "+x")));
		assertEquals("ID,\"Note, with \"\"comma\"\"\"\r\n-5,true\r\n-0.5,'+x\r\n", s);
	}

	@Test void d03_perColumnOptOutKeepsRawText() {
		var s = write(ExportFileFormat.CSV, List.of(true, false), List.of(Arrays.asList("=a", "-7")));
		assertEquals("ID,\"Note, with \"\"comma\"\"\"\r\n'=a,-7\r\n", s);
	}

	@Test void d04_guardAppliesBeforeQuoting() {
		var s = write(ExportFileFormat.CSV, GUARD, List.of(Arrays.asList(1L, "=a,b")));
		assertTrue(s.endsWith("1,\"'=a,b\"\r\n"), s);
	}

	@Test void d05_guardDoesNotAffectJsonFormats() {
		assertEquals("{\"id\":1,\"note\":\"=a\"}\n", write(ExportFileFormat.NDJSON, GUARD, List.of(Arrays.asList(1L, "=a"))));
	}

	@Test void d06_aGuardedCellThatStartsWithCarriageReturnIsQuotedAfterTheGuard() {
		var s = write(ExportFileFormat.CSV, GUARD, List.of(Arrays.asList(1L, "\r=a")));
		assertTrue(s.endsWith("1,\"'\r=a\"\r\n"), s);
	}

	@Test void e01_headerNamesCannotBreakFraming() {
		var out = new ByteArrayOutputStream();
		try (var w = ExportWriters.of(ExportFileFormat.CSV, out, List.of(true))) {
			w.header(List.of("a"), List.of("x\r\ny"));
		}
		assertEquals("\"x\r\ny\"\r\n", out.toString(UTF_8));
	}

	@Test void e02_headerLabelsAreGuardedToo() {
		var out = new ByteArrayOutputStream();
		try (var w = ExportWriters.of(ExportFileFormat.CSV, out, List.of(true))) {
			w.header(List.of("a"), List.of("=cmd"));
		}
		assertEquals("'=cmd\r\n", out.toString(UTF_8));
	}

	@SuppressWarnings({
		"java:S5778" // Which of header/row/close throws depends on the format's buffering, so all three stay in the lambda.
	})
	@Test void f01_ioFailuresSurfaceAsUncheckedIoException() {
		var broken = new OutputStream() {
			@Override public void write(int b) throws IOException { throw new IOException("boom"); }
			@Override public void write(byte[] b, int off, int len) throws IOException { throw new IOException("boom"); }
		};
		for (var f : ExportFileFormat.values()) {
			var w = ExportWriters.of(f, broken, GUARD);
			assertThrows(UncheckedIOException.class, () -> {
				w.header(List.of("id", "note"), List.of("ID", "Note"));
				w.row(Arrays.asList(1L, "x"));
				w.close();
			}, f.name());
		}
	}

	@Test void f02_ioFailureWhileWritingARowSurfaces() {
		for (var f : ExportFileFormat.values()) {
			var out = new FailAfter();
			var w = ExportWriters.of(f, out, GUARD);
			w.header(List.of("id", "note"), List.of("ID", "Note"));
			out.armed = true;
			var big = Arrays.<Object>asList(1L, "x".repeat(20000));
			assertThrows(UncheckedIOException.class, () -> w.row(big), f.name());
		}
	}

	@Test void b04_ndjsonFiniteAndNonFiniteFloatingPointCells() {
		var s = write(ExportFileFormat.NDJSON, GUARD, List.of(
			Arrays.asList(1.5d, 2.5f),
			Arrays.asList(Double.NEGATIVE_INFINITY, Float.NaN)));
		assertEquals("{\"id\":1.5,\"note\":2.5}\n{\"id\":null,\"note\":null}\n", s);
	}

	@Test void f03_ioFailureWhileWritingALargeCsvHeaderSurfaces() {
		var out = new FailAfter();
		out.armed = true;
		var w = ExportWriters.of(ExportFileFormat.CSV, out, GUARD);
		var label = "x".repeat(20000);
		var ids = List.of("id", "note");
		var labels = List.of(label, "Note");
		assertThrows(UncheckedIOException.class, () -> w.header(ids, labels));
	}

	private static final class FailAfter extends OutputStream {
		boolean armed;
		FailAfter() {}
		@Override public void write(int b) throws IOException { if (armed) throw new IOException("boom"); }
		@Override public void write(byte[] b, int off, int len) throws IOException { if (armed) throw new IOException("boom"); }
	}
}
