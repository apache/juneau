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
package org.apache.juneau.a.rttests;

import static org.apache.juneau.a.rttests.ShapeMatrix_Expectations.Outcome.*;
import static org.apache.juneau.commons.utils.Shorts.*;
import static org.junit.jupiter.api.Assertions.*;

import java.lang.reflect.Type;
import java.nio.charset.*;
import java.util.*;
import java.util.regex.*;
import java.util.stream.*;

import org.apache.juneau.*;
import org.apache.juneau.a.rttests.ShapeMatrix_Expectations.*;
import org.apache.juneau.a.rttests.ShapeMatrix_Formats.*;
import org.apache.juneau.a.rttests.ShapeMatrix_Shapes.*;
import org.apache.juneau.marshall.json.*;
import org.apache.juneau.marshall.json5.*;
import org.apache.juneau.marshall.serializer.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.*;
import org.junit.jupiter.params.provider.*;

/**
 * Serializes every shape with every format and checks the result against the single expectations table.
 *
 * <h2 class='topic'>Description</h2>
 * <p>
 * Each cell must do one of two things:
 * <ol>
 * 	<li>Serialize with no identity-hash leak and, when the format has a parser and keeps types, round trip to an
 * 		equal value.
 * 	<li>Appear in {@link ShapeMatrix_Expectations} and fail in exactly the way the table declares.
 * </ol>
 * <p>
 * A {@code ClassCastException}, {@code NullPointerException}, {@code IllegalArgumentException} or a
 * "Class is not a bean" message never counts as a clear error.
 * A cell on the table that passes is a failure, so the table cannot go stale.
 */
class ShapeMatrix_Test extends TestBase {

	// Identity hashes, default array toString forms and Optional.toString output.
	private static final Pattern LEAK_PATTERN = Pattern.compile("@[0-9a-f]{5,}|\\[[BIJDLC]@|\\[L[^;]+;@|Optional\\[");

	// JSON5 keeps NaN/Infinity literals, so non-finite values compare instead of failing the normalizer.
	private static final JsonSerializer NORMALIZER = Json5Serializer.create().keepNullProperties().sortMaps().swaps(ShapeMatrix_Formats.SWAPS).build();

	private static final List<Format> FORMATS = ShapeMatrix_Formats.all();
	private static final List<Shape> SHAPES = ShapeMatrix_Shapes.all();

	static Stream<Arguments> cells() {
		return FORMATS.stream().flatMap(f -> SHAPES.stream().map(s -> Arguments.of(f, s)));
	}

	/** The result of running one cell. */
	private record Result(Outcome kind, String message) {}

	@ParameterizedTest(name="{0} x {1}")
	@MethodSource("cells")
	void a01_cell(Format format, Shape shape) {
		var actual = run(format, shape);
		var expected = ShapeMatrix_Expectations.get(format.name(), shape.name());
		var id = "CELL " + format.name() + "|" + shape.name() + "|" + actual.kind() + "|" + actual.message();

		if (expected == null) {
			assertEquals(OK, actual.kind(), id);
			return;
		}

		assertEquals(expected.kind(), actual.kind(), "Expected " + expected.kind() + " (" + expected.reason() + ") but got: " + id);
		if (expected.kind() == SERIALIZE_ERROR)
			assertTrue(actual.message().contains(expected.fragment()), "Expected message to contain [" + expected.fragment() + "] but got: " + id);
	}

	@Test void a02_tableOnlyNamesKnownCells() {
		var known = new HashSet<String>();
		for (var f : FORMATS)
			for (var s : SHAPES)
				known.add(f.name() + "|" + s.name());
		var unknown = ShapeMatrix_Expectations.keys().stream().filter(k -> ! known.contains(k)).toList();
		assertTrue(unknown.isEmpty(), "Expectations name cells that do not exist: " + unknown);
	}

	@Test void a03_matrixIsLargeEnough() {
		assertTrue(FORMATS.size() >= 40, "formats: " + FORMATS.size());
		assertTrue(SHAPES.size() >= 30, "shapes: " + SHAPES.size());
	}

	private static Result run(Format format, Shape shape) {
		Object out;
		try {
			var s = format.buildSerializer(shape);
			out = s.isWriterSerializer() ? ((WriterSerializer)s).write(shape.value()) : ((OutputStreamSerializer)s).write(shape.value());
		} catch (Throwable e) {
			return new Result(isClearError(e) ? SERIALIZE_ERROR : CRASH, describe(e));
		}

		var text = out instanceof byte[] b ? new String(b, StandardCharsets.ISO_8859_1) : out.toString();
		var m = LEAK_PATTERN.matcher(text);
		if (m.find())
			return new Result(LEAK, "found [" + m.group() + "] near [" + near(text, m.start()) + "]");

		if (shape.serializeOnly() || ! format.roundTrips())
			return new Result(OK, "");

		try {
			var parsed = format.buildParser().read(out, shape.type(), (Type[])shape.args());
			var expected = NORMALIZER.write(shape.value());
			var actual = NORMALIZER.write(parsed);
			if (! eq(expected, actual))
				return new Result(MISMATCH, "expected [" + expected + "] but got [" + actual + "]");
		} catch (Throwable e) {
			return new Result(PARSE_ERROR, describe(e));
		}
		return new Result(OK, "");
	}

	private static boolean isClearError(Throwable e) {
		if (! (e instanceof SerializeException))
			return false;
		for (var t = e; t != null; t = t.getCause()) {
			if (t instanceof ClassCastException || t instanceof NullPointerException || t instanceof IllegalArgumentException)
				return false;
			var msg = t.getMessage();
			if (msg != null && msg.contains("Class is not a bean"))
				return false;
		}
		return true;
	}

	private static String describe(Throwable e) {
		var root = e;
		while (root.getCause() != null && root.getCause() != root)
			root = root.getCause();
		var top = e.getClass().getSimpleName() + ": " + e.getMessage();
		if (root != e)
			top += " <- " + root.getClass().getSimpleName() + ": " + root.getMessage();
		return top.replaceAll("\\s+", " ");
	}

	private static String near(String text, int pos) {
		return text.substring(Math.max(0, pos - 30), Math.min(text.length(), pos + 30)).replaceAll("\\s+", " ");
	}
}
