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
package org.apache.juneau.marshall;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;

import org.apache.juneau.marshall.avro.*;
import org.apache.juneau.marshall.bson.*;
import org.apache.juneau.marshall.hjson.*;
import org.apache.juneau.marshall.hocon.*;
import org.apache.juneau.marshall.ini.*;
import org.apache.juneau.marshall.ion.*;
import org.apache.juneau.marshall.javaprops.*;
import org.apache.juneau.marshall.prototext.*;
import org.apache.juneau.marshall.smile.*;
import org.apache.juneau.marshall.toml.*;
import org.apache.juneau.marshall.yaml.*;
import org.junit.jupiter.api.*;

/**
 * Text written by the format writers must read back as the same value.
 */
class Writer_RoundTrip_Test {

	private static final String TRIPLE_DQ = "a\"\"\"b\nc";
	private static final String TRIPLE_SQ = "a'''b\nc";

	private static Map<String,Object> m(Object...kv) {
		var m = new LinkedHashMap<String,Object>();
		for (var i = 0; i < kv.length; i += 2)
			m.put((String)kv[i], kv[i + 1]);
		return m;
	}

	//-----------------------------------------------------------------------------------------------------------------
	// HOCON
	//-----------------------------------------------------------------------------------------------------------------

	@Test void hocon01_commentMarkerInsideValue() throws Exception {
		var in = m("a", "http://x/y", "b", "p//q");
		assertEquals(in, HoconParser.DEFAULT.read(HoconSerializer.DEFAULT.write(in), Map.class));
	}

	@Test void hocon02_dottedKey() throws Exception {
		var in = m("a.b", "v", "c", "w");
		assertEquals(in, HoconParser.DEFAULT.read(HoconSerializer.DEFAULT.write(in), Map.class));
	}

	@Test void hocon04_compactOutputKeepsMembersApart() throws Exception {
		var in = m("a", "x", "b", "y z", "c", 3);
		var out = HoconSerializer.DEFAULT.write(in);
		assertEquals(in, HoconParser.DEFAULT.read(out, Map.class));
	}

	@Test void hocon03_tripleQuoteInsideMultilineValue() throws Exception {
		var s = HoconSerializer.create().useMultilineStrings(true).useWhitespace(true).build();
		var in = m("a", TRIPLE_DQ, "b", "x\"", "c", "l1\nl2");
		assertEquals(in, HoconParser.DEFAULT.read(s.write(in), Map.class));
	}

	//-----------------------------------------------------------------------------------------------------------------
	// HJSON
	//-----------------------------------------------------------------------------------------------------------------

	@Test void hjson01_tripleQuoteInsideMultilineValue() throws Exception {
		var s = HjsonSerializer.create().useMultilineStrings(true).build();
		var in = m("a", TRIPLE_SQ, "b", "l1\nl2");
		assertEquals(in, HjsonParser.DEFAULT.read(s.write(in), Map.class));
	}

	@Test void hjson02_edgeWhitespace() throws Exception {
		var in = m("a", " lead", "b", "trail ", "c", "mid dle");
		assertEquals(in, HjsonParser.DEFAULT.read(HjsonSerializer.DEFAULT.write(in), Map.class));
	}

	//-----------------------------------------------------------------------------------------------------------------
	// TOML
	//-----------------------------------------------------------------------------------------------------------------

	@Test void toml01_tablePathSegmentsAreQuoted() throws Exception {
		var in = m("t", m("a.b", m("c", "v"), "x y", m("d", "w")));
		var out = TomlSerializer.DEFAULT.write(in);
		assertEquals(in, TomlParser.DEFAULT.read(out, Map.class), out);
	}

	@Test void toml02_tableKeyWithBracket() throws Exception {
		var in = m("t", m("a]b", m("c", "v")));
		var out = TomlSerializer.DEFAULT.write(in);
		assertEquals(in, TomlParser.DEFAULT.read(out, Map.class), out);
	}

	//-----------------------------------------------------------------------------------------------------------------
	// INI
	//-----------------------------------------------------------------------------------------------------------------

	@Test void ini01_valueWithLineBreaks() throws Exception {
		var in = m("a", "l1\nl2", "b", "c\r\nd", "c", "plain");
		var out = IniSerializer.DEFAULT.write(in);
		assertEquals(in, IniParser.DEFAULT.read(out, Map.class), out);
	}

	@Test void ini02_valueStartingWithDoubleQuote() throws Exception {
		var in = m("a", "\"x\" # y", "b", "ok");
		var out = IniSerializer.DEFAULT.write(in);
		assertEquals(in, IniParser.DEFAULT.read(out, Map.class), out);
	}

	//-----------------------------------------------------------------------------------------------------------------
	// JAVA PROPERTIES
	//-----------------------------------------------------------------------------------------------------------------

	@Test void javaprops01_valueWithLineBreaks() throws Exception {
		var in = m("a", "l1\nl2", "b", "c\r\nd", "c", "plain");
		var out = JavaPropsSerializer.DEFAULT.write(in);
		assertEquals(in, JavaPropsParser.DEFAULT.read(out, Map.class), out);
	}

	@Test void javaprops02_separatorsBackslashesAndLeadingSpaces() throws Exception {
		var in = m("a", "x=y:z", "b", "  padded  ", "c", "back\\slash", "d", "#not a comment", "e", "!bang");
		var out = JavaPropsSerializer.DEFAULT.write(in);
		assertEquals(in, JavaPropsParser.DEFAULT.read(out, Map.class), out);
	}

	//-----------------------------------------------------------------------------------------------------------------
	// ION
	//-----------------------------------------------------------------------------------------------------------------

	@Test void ion01_valueWithLineBreaksAndSeparators() throws Exception {
		var in = m("a", "l1\nl2", "b", "c\r\nd", "c", "x=y:z", "d", "  padded  ", "e", "back\\slash");
		var out = IonSerializer.DEFAULT.write(in);
		assertEquals(in, IonParser.DEFAULT.read(out, Map.class), out);
	}

	@Test void ionBinary01_valueWithLineBreaksAndSeparators() throws Exception {
		var in = m("a", "l1\nl2", "b", "c\r\nd", "c", "x=y:z", "d", "  padded  ", "e", "back\\slash");
		var out = IonBinarySerializer.DEFAULT.write(in);
		assertEquals(in, IonBinaryParser.DEFAULT.read(out, Map.class));
	}

	//-----------------------------------------------------------------------------------------------------------------
	// SMILE
	//-----------------------------------------------------------------------------------------------------------------

	@Test void smile01_valueWithLineBreaksAndSeparators() throws Exception {
		var in = m("a", "l1\nl2", "b", "c\r\nd", "c", "x=y:z", "d", "  padded  ", "e", "back\\slash");
		var out = SmileSerializer.DEFAULT.write(in);
		assertEquals(in, SmileParser.DEFAULT.read(out, Map.class));
	}

	//-----------------------------------------------------------------------------------------------------------------
	// AVRO
	//-----------------------------------------------------------------------------------------------------------------

	@Test void avro01_valueWithLineBreaksAndSeparators() throws Exception {
		var in = m("a", "l1\nl2", "b", "c\r\nd", "c", "x=y:z", "d", "  padded  ", "e", "back\\slash");
		var out = AvroSerializer.DEFAULT.write(in);
		assertEquals(in, AvroParser.DEFAULT.read(out, Map.class));
	}

	//-----------------------------------------------------------------------------------------------------------------
	// YAML
	//-----------------------------------------------------------------------------------------------------------------

	@Test void yaml01_leadingIndicators() throws Exception {
		var in = m("a", "- x", "b", "? y", "c", "---", "d", "...z", "-", "e");
		var out = YamlSerializer.DEFAULT.write(in);
		assertEquals(in, YamlParser.DEFAULT.read(out, Map.class), out);
	}

	@Test void yaml02_lineSeparatorsAndControls() throws Exception {
		var in = m("a", "x y", "b", "p\u0085q", "c", "r\u0001s");
		var out = YamlSerializer.DEFAULT.write(in);
		assertEquals(in, YamlParser.DEFAULT.read(out, Map.class), out);
	}

	//-----------------------------------------------------------------------------------------------------------------
	// PROTOTEXT / BSON
	//-----------------------------------------------------------------------------------------------------------------

	@Test void prototext01_oddFieldNamesAreQuoted() throws Exception {
		var in = m("a b", "v", "c:d\ne", "w");
		var out = PrototextSerializer.DEFAULT.write(in);
		assertEquals("\"a b\": \"v\"\n\"c:d\\ne\": \"w\"\n", out);
		assertEquals(in, PrototextParser.DEFAULT.read(out, Map.class));
	}

	@Test void prototext02_adjacentStringLiteralsStillConcatenate() throws Exception {
		var r = PrototextParser.DEFAULT.read("a: \"x\" \"y\"\nb: \"z\"\n", Map.class);
		assertEquals(m("a", "xy", "b", "z"), r);
	}

	@Test void bson01_keyWithNulIsRejected() {
		var in = m("a\0b", "v");
		assertThrows(Exception.class, () -> BsonSerializer.DEFAULT.write(in));
	}
}
