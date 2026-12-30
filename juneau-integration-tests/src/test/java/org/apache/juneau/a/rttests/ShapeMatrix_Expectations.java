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

import java.util.*;

/**
 * The one expected-unsupported table for {@link ShapeMatrix_Test}.
 *
 * <h2 class='topic'>Description</h2>
 * <p>
 * A cell that is not listed here must serialize with no identity-hash leak and, when the format allows it, round trip.
 * A cell that is listed must fail in exactly the declared way, so a row that starts passing fails the test
 * and has to be deleted.
 * Two kinds of row exist:
 * <ul>
 * 	<li><c>unsupported</c> - the format cannot hold the shape and says so with a {@code SerializeException} whose
 * 		message contains the declared fragment.
 * 	<li><c>broken</c> - the cell fails in some other way (a crash, a leaked <c>toString</c>, a failed parse or a lossy
 * 		round trip).  Each row carries a short neutral reason, and is removed when the cause is fixed.
 * </ul>
 */
public final class ShapeMatrix_Expectations {

	private ShapeMatrix_Expectations() {}

	/** How a cell ended up. */
	public enum Outcome {
		/** Serialized cleanly and, when applicable, round tripped. */
		OK,
		/** A {@code SerializeException} with a message naming the limitation. */
		SERIALIZE_ERROR,
		/** Any other failure while serializing, including a {@code SerializeException} wrapping a crash. */
		CRASH,
		/** The output contains an identity hash or a default <c>toString</c> form. */
		LEAK,
		/** The output could not be parsed back. */
		PARSE_ERROR,
		/** The output parsed back to a different value. */
		MISMATCH
	}

	/**
	 * One row of the table.
	 *
	 * @param kind The outcome the cell must have.
	 * @param fragment For {@link Outcome#SERIALIZE_ERROR}, the text the exception message must contain.
	 * @param reason A short neutral description.
	 */
	public record Entry(Outcome kind, String fragment, String reason) {}

	private static final Map<String,Entry> TABLE = new LinkedHashMap<>();

	/**
	 * Returns the expected entry for a cell.
	 *
	 * @param format The format name.
	 * @param shape The shape name.
	 * @return The entry, or <jk>null</jk> if the cell must pass cleanly.
	 */
	public static Entry get(String format, String shape) {
		return TABLE.get(key(format, shape));
	}

	/**
	 * Returns the number of rows.
	 *
	 * @return The number of rows in the table.
	 */
	public static int size() {
		return TABLE.size();
	}

	/**
	 * Returns every key in the table, as <c>format|shape</c>.
	 *
	 * @return An unmodifiable key set.
	 */
	public static Set<String> keys() {
		return Collections.unmodifiableSet(TABLE.keySet());
	}

	private static String key(String format, String shape) {
		return format + "|" + shape;
	}

	private static void put(String format, Entry e, String...shapes) {
		for (var s : shapes)
			if (TABLE.put(key(format, s), e) != null)
				throw new IllegalStateException("Duplicate expectation: " + key(format, s));
	}

	private static void unsupported(String format, String fragment, String...shapes) {
		put(format, new Entry(Outcome.SERIALIZE_ERROR, fragment, fragment), shapes);
	}

	private static void broken(String format, Outcome kind, String reason, String...shapes) {
		put(format, new Entry(kind, null, reason), shapes);
	}

	private static void unsupportedAll(String format, String fragment) {
		unsupported(format, fragment, ShapeMatrix_Shapes.all().stream().map(ShapeMatrix_Shapes.Shape::name).toArray(String[]::new));
	}

	static {
		broken("Json", Outcome.MISMATCH, "non-finite doubles read back as zero", "propSpecialDoubles");
		broken("Jsonl", Outcome.MISMATCH, "non-finite doubles read back as zero", "propSpecialDoubles");
		broken("Json5l", Outcome.MISMATCH, "non-finite doubles read back as zero", "propSpecialDoubles");
		broken("Jcs", Outcome.MISMATCH, "big number loses precision or wraps on read back", "propBigDecimal");
		unsupported("Jcs", "BigInteger value exceeds", "propBigIntegerBeyondLong");
		unsupported("Jcs", "NaN is not permitted", "propSpecialDoubles");
		broken("Hjson", Outcome.MISMATCH, "swapped bean value reads back as null", "swapSurrogateProp");
		broken("Hjson", Outcome.MISMATCH, "big number loses precision or wraps on read back", "propBigDecimal");
		broken("Hocon", Outcome.PARSE_ERROR, "parsing crashes with a ClassCastException", "rootMapStringBean", "rootMapIntBean", "swapStringMapValue");
		broken("Hocon", Outcome.PARSE_ERROR, "root list or array is written but cannot be parsed back", "rootListOfBeans", "rootListMixedSubclasses", "rootListOfMaps", "rootListOfLists", "rootByteArray", "rootIntArray", "rootStringArray", "rootObjectArray", "rootIntArray2d", "rootEmptyIntArray", "swapStringListElement", "rootOptionalString", "rootListWithNullElement");
		broken("Hocon", Outcome.MISMATCH, "swapped bean value reads back as null", "swapSurrogateProp");
		broken("Hocon", Outcome.MISMATCH, "value reads back differently (null or extra null entries)", "rootOptionalEmpty");
		broken("Hocon", Outcome.MISMATCH, "big number loses precision or wraps on read back", "propBigDecimal");
		broken("Yaml", Outcome.PARSE_ERROR, "rows of mixed subclasses or wrapped values cannot be parsed back", "propOptionals");
		broken("Toml", Outcome.PARSE_ERROR, "parsing crashes with an IllegalArgumentException", "rootListMixedSubclasses");
		broken("Toml", Outcome.MISMATCH, "swapped bean value reads back as null", "swapSurrogateProp");
		broken("Toml", Outcome.MISMATCH, "big number loses precision or wraps on read back", "propBigDecimal", "propBigIntegerBeyondLong");
		broken("Toml", Outcome.MISMATCH, "negative zero reads back as positive zero", "propSpecialDoubles");
		unsupported("Ini", "INI format requires a bean or Map", "rootListOfBeans", "rootListMixedSubclasses", "rootListMixedSubclassesNoTypes", "rootListOfMaps", "rootListOfLists", "rootByteArray", "rootIntArray", "rootStringArray", "rootObjectArray", "rootIntArray2d", "rootEmptyIntArray", "swapStringListElement", "rootOptionalBean", "rootOptionalString", "rootOptionalEmpty", "rootListWithNullElement");
		broken("Ini", Outcome.LEAK, "Optional property is written with its toString form", "propOptionals");
		unsupported("Csv", "CSV rows must all be of the same bean type", "rootListMixedSubclasses", "rootListMixedSubclassesNoTypes");
		broken("Csv", Outcome.LEAK, "Optional property is written with its toString form", "rootOptionalBean", "rootOptionalString", "propOptionals");
		broken("Markdown", Outcome.PARSE_ERROR, "parsing crashes with a ClassCastException", "rootMapIntBean");
		broken("Markdown", Outcome.PARSE_ERROR, "rows of mixed subclasses or wrapped values cannot be parsed back", "rootListMixedSubclasses");
		broken("Markdown", Outcome.MISMATCH, "value reads back differently (null or extra null entries)", "rootListOfMaps");
		broken("Markdown", Outcome.MISMATCH, "value reads back differently (null or extra null entries)", "rootEmptyIntArray");
		broken("MarkdownDoc", Outcome.PARSE_ERROR, "output cannot be parsed back", "rootMapIntBean");
		broken("MarkdownDoc", Outcome.PARSE_ERROR, "parsing crashes with a ClassCastException", "propMapIntBean");
		broken("MarkdownDoc", Outcome.PARSE_ERROR, "rows of mixed subclasses or wrapped values cannot be parsed back", "rootListMixedSubclasses");
		broken("MarkdownDoc", Outcome.MISMATCH, "value reads back differently (null or extra null entries)", "rootListOfMaps");
		broken("MarkdownDoc", Outcome.MISMATCH, "value reads back differently (null or extra null entries)", "rootEmptyIntArray");
		broken("MarkdownDoc", Outcome.MISMATCH, "value reads back differently (null or extra null entries)", "propEmptyArrays");
		broken("MarkdownDoc", Outcome.MISMATCH, "value reads back differently (null or extra null entries)", "emptyValues");
		broken("Html", Outcome.MISMATCH, "value reads back differently (null or extra null entries)", "rootListOfMaps");
		broken("HtmlDoc", Outcome.MISMATCH, "value reads back differently (null or extra null entries)", "rootListOfMaps");
		broken("HtmlDoc", Outcome.PARSE_ERROR, "output cannot be parsed back", "rootEmptyIntArray");
		broken("HtmlStrippedDoc", Outcome.MISMATCH, "value reads back differently (null or extra null entries)", "rootListOfMaps");
		broken("HtmlStrippedDoc", Outcome.MISMATCH, "value reads back differently (null or extra null entries)", "rootEmptyIntArray");
		broken("UrlEncoding", Outcome.PARSE_ERROR, "rows of mixed subclasses or wrapped values cannot be parsed back", "rootOptionalBean");
		broken("MsgPack", Outcome.MISMATCH, "big number loses precision or wraps on read back", "propBigDecimal");
		unsupported("MsgPack", "outside the range supported by MessagePack", "propBigIntegerBeyondLong");
		broken("Parquet", Outcome.LEAK, "bean value is written with its toString form", "rootMapStringBean", "rootMapIntBean", "swapSurrogateProp");
		broken("Parquet", Outcome.PARSE_ERROR, "value is read back as a different type", "rootListOfBeans", "rootListMixedSubclasses", "rootByteArray", "rootIntArray", "rootIntArray2d", "rootEmptyIntArray", "swapStringListElement");
		broken("Parquet", Outcome.MISMATCH, "value reads back differently (null or extra null entries)", "rootListOfMaps");
		broken("Parquet", Outcome.MISMATCH, "value reads back differently from what was written", "rootListOfLists");
		broken("Parquet", Outcome.MISMATCH, "value reads back differently from what was written", "rootStringArray");
		broken("Parquet", Outcome.MISMATCH, "value reads back differently from what was written", "rootObjectArray");
		broken("Parquet", Outcome.MISMATCH, "value reads back differently (null or extra null entries)", "nullProps");
		broken("Parquet", Outcome.CRASH, "serializer throws a NullPointerException on empty values", "emptyValues");
		broken("Parquet", Outcome.MISMATCH, "value reads back differently (null or extra null entries)", "rootListWithNullElement");
		unsupported("Protobuf", "requires a bean root type", "rootMapStringBean", "rootMapIntBean", "rootListOfBeans", "rootListMixedSubclasses", "rootListMixedSubclassesNoTypes", "rootListOfMaps", "rootListOfLists", "rootByteArray", "rootIntArray", "rootStringArray", "rootObjectArray", "rootIntArray2d", "rootEmptyIntArray", "swapStringListElement", "swapStringMapValue", "rootOptionalBean", "rootOptionalString", "rootOptionalEmpty", "rootListWithNullElement");
		broken("Protobuf", Outcome.LEAK, "Optional property is written with its toString form", "propOptionals");
		broken("Prototext", Outcome.PARSE_ERROR, "parsing crashes with an IllegalArgumentException", "rootListMixedSubclasses", "rootOptionalBean");
		broken("Prototext", Outcome.MISMATCH, "swapped bean value reads back as null", "swapSurrogateProp");
		broken("Prototext", Outcome.LEAK, "Optional property is written with its toString form", "propOptionals");
		broken("Prototext", Outcome.PARSE_ERROR, "output cannot be parsed back", "rootListWithNullElement");
		broken("Prototext", Outcome.MISMATCH, "big number loses precision or wraps on read back", "propBigDecimal", "propBigIntegerBeyondLong");
		broken("Prototext", Outcome.MISMATCH, "negative zero reads back as positive zero", "propSpecialDoubles");
		unsupportedAll("Sse", "SseSerializer");
	}
}
