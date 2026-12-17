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
package org.apache.juneau.marshall.csv;

import static org.junit.jupiter.api.Assertions.*;

import java.io.*;
import java.util.*;

import org.apache.juneau.*;
import org.apache.juneau.marshall.*;
import org.apache.juneau.marshall.parser.*;
import org.junit.jupiter.api.*;

/**
 * Tests the size, nesting and type-assignability limits of the CSV parser.
 */
@SuppressWarnings({
	"resource" // Readers are in-memory fixtures.
})
class CsvParser_Limits_Test extends TestBase {

	private static CsvReader reader(String s, int maxField, int maxFields) throws Exception {
		return new CsvReader(new ParserPipe(s).getParserReader(), ',', '"', false, maxField, maxFields);
	}

	@Test void a01_fieldWithinLimit_parses() throws Exception {
		var r = reader("abc,de\n", 3, 2);
		assertEquals(List.of("abc", "de"), r.readRow());
	}

	@Test void a02_fieldTooLong_rejected() throws Exception {
		var r = reader("abcd,e\n", 3, 10);
		assertThrows(ParseException.class, r::readRow);
	}

	@Test void a03_quotedFieldTooLong_rejected() throws Exception {
		var r = reader("\"abcd\",e\n", 3, 10);
		assertThrows(ParseException.class, r::readRow);
	}

	@Test void a04_tooManyFields_rejected() throws Exception {
		var r = reader("a,b,c\n", 10, 2);
		assertThrows(ParseException.class, r::readRow);
	}

	@Test void a05_defaultLimits_acceptOrdinaryInput() throws Exception {
		var r = new CsvReader(new ParserPipe("a,b,c\n1,2,3\n").getParserReader(), ',', '"', false);
		assertEquals(List.of("a", "b", "c"), r.readRow());
		assertEquals(List.of("1", "2", "3"), r.readRow());
	}

	@Test void b01_deeplyNestedCell_rejected() {
		var cell = "[".repeat(100_000) + "]".repeat(100_000);
		assertThrows(ParseException.class, () -> CsvCellParser.read(cell, null));
	}

	@Test void b02_nestedCellWithinLimit_parses() throws Exception {
		assertNotNull(CsvCellParser.read("[[[1]]]", null, 5));
		assertThrows(ParseException.class, () -> CsvCellParser.read("[[[1]]]", null, 2));
	}

	@Test void b03_deeplyNestedCell_throughParser_rejected() {
		var p = CsvParser.create().allowNestedStructures(true).build();
		var cell = "[".repeat(100_000) + "]".repeat(100_000);
		assertThrows(ParseException.class, () -> p.read("v\n" + cell + "\n", List.class, Object.class));
	}

	@Marshalled(dictionary={Cat.class, Dog.class})
	public abstract static class Pet {
		public String name;
	}

	@Marshalled(typeName="Cat")
	public static class Cat extends Pet {
		public int lives;
	}

	@Marshalled(typeName="Dog")
	public static class Dog extends Pet {
		public int tricks;
	}

	@Test void c01_typeColumn_assignable_resolves() throws Exception {
		var r = CsvParser.DEFAULT.read("name,lives,_type\nx,9,Cat\n", Pet.class);
		assertInstanceOf(Cat.class, r);
		assertEquals(9, ((Cat)r).lives);
	}

	@Test void c02_typeColumn_notAssignable_singleBean_rejected() {
		assertThrows(ParseException.class, () -> CsvParser.DEFAULT.read("name,lives,_type\nx,9,Cat\n", Dog.class));
	}

	@Test void c03_typeColumn_notAssignable_list_rejected() {
		assertThrows(ParseException.class, () -> CsvParser.DEFAULT.read("name,lives,_type\nx,9,Cat\n", List.class, Dog.class));
	}

	@Test void c04_typeColumn_listOfBase_resolves() throws Exception {
		List<?> r = CsvParser.DEFAULT.read("name,tricks,_type\nx,3,Dog\n", List.class, Pet.class);
		assertInstanceOf(Dog.class, r.get(0));
	}

	public static class ByteHolder {
		public byte[] data;
	}

	@Test void c01_shortRows_paddingIsBounded() {
		var header = String.join(",", Collections.nCopies(20_000, "h")) + "\n";
		var rows = ",\n".repeat(100);
		var p = CsvParser.create().build();
		assertThrows(ParseException.class, () -> p.read(header + rows, List.class, Object.class));
	}

	@Test void c02_shortRows_smallPaddingStillParses() throws Exception {
		var p = CsvParser.create().build();
		var l = p.read("a,b,c\n1,2\n", List.class, Map.class);
		assertEquals(1, ((List<?>)l).size());
	}

	@Test void c03_malformedNumericCell_reportsParseException() {
		var p = CsvParser.create().byteArrayFormat(CsvByteArrayCellFormat.SEMICOLON_DELIMITED).build();
		assertThrows(ParseException.class, () -> p.read("data\n1;x\n", List.class, ByteHolder.class));
		assertThrows(ParseException.class, () -> p.read("data\n1;999\n", List.class, ByteHolder.class));
	}
}
