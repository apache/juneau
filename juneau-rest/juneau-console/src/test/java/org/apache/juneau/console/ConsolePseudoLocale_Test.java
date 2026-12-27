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
package org.apache.juneau.console;

import static java.nio.charset.StandardCharsets.*;
import static org.junit.jupiter.api.Assertions.*;

import java.io.*;
import java.nio.file.*;
import java.util.*;

import org.apache.juneau.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.*;

/**
 * The test-only pseudo-locale bundle {@code Console_xx.properties}: every value of {@code Console.properties} wrapped in
 * brackets and lengthened by 40%, with {@code {name}} tokens and {@code {{}/{@code }}} escapes untouched so substitution
 * still works.  The file is generated, never hand-edited: after adding or changing an id in {@code Console.properties},
 * re-run with {@code -Djuneau.pseudo.write=true} (the {@link #a03_generate()} method) to rewrite both copies.
 */
class ConsolePseudoLocale_Test extends TestBase {

	private static final Path ENGLISH = Path.of("src/main/resources/org/apache/juneau/console/Console.properties");
	private static final Path PSEUDO = Path.of("src/test/resources/org/apache/juneau/console/Console_xx.properties");

	/** Copy on the Petstore test classpath, so the Petstore server can serve the {@code xx} locale. */
	private static final Path PSEUDO_PETSTORE = Path.of("../../juneau-petstore/juneau-petstore-core/src/test/resources/org/apache/juneau/console/Console_xx.properties");

	/**
	 * Returns the pseudo-locale form of an English catalog value: {@code "[" + lengthen(english) + "]"}.
	 *
	 * @param english The English value.
	 * @return The bracketed, lengthened value.
	 */
	public static String pseudo(String english) {
		return "[" + lengthen(english) + "]";
	}

	/** Pads with {@code ~} to 140% of the English length, rounded up.  The English text (tokens included) is kept verbatim. */
	private static String lengthen(String english) {
		var target = (int)Math.ceil(english.length() * 1.4);
		var sb = new StringBuilder(english);
		while (sb.length() < target)
			sb.append('~');
		return sb.toString();
	}

	private static Properties load(Path p) throws IOException {
		var props = new Properties();
		try (var r = Files.newBufferedReader(p, UTF_8)) {
			props.load(r);
		}
		return props;
	}

	/** Escapes a value for a {@code .properties} file read as UTF-8. */
	private static String escape(String v) {
		var sb = new StringBuilder();
		for (var i = 0; i < v.length(); i++) {
			var c = v.charAt(i);
			switch (c) {
				case '\\' -> sb.append("\\\\");
				case '\n' -> sb.append("\\n");
				case '\r' -> sb.append("\\r");
				case '\t' -> sb.append("\\t");
				default -> sb.append(c);
			}
		}
		return sb.toString();
	}

	private static String generated() throws IOException {
		var english = load(ENGLISH);
		var sb = new StringBuilder();
		// The license header (comment lines plus the blank line after it) is copied from the English bundle.
		var lic = Files.readAllLines(ENGLISH, UTF_8);
		var n = 0;
		while (n < lic.size() && lic.get(n).startsWith("# *"))
			n++;
		for (var i = 0; i <= n && i < lic.size(); i++)
			sb.append(lic.get(i)).append('\n');
		sb.append("# Generated from Console.properties by ConsolePseudoLocale_Test (-Djuneau.pseudo.write=true); do not edit.\n");
		for (var k : new TreeSet<>(english.stringPropertyNames()))
			sb.append(k).append(" = ").append(escape(pseudo(english.getProperty(k)))).append('\n');
		return sb.toString();
	}

	@Test void a01_pseudoRule() {
		assertEquals("[abc~~]", pseudo("abc"));
		assertEquals("[]", pseudo(""));
		assertEquals("[{count} rows~~~~~]", pseudo("{count} rows"));
		assertEquals("[Use {{ and }} {name}~~~~~~~~]", pseudo("Use {{ and }} {name}"));
	}

	@Test void a02_bundlesMatchGenerator() throws IOException {
		var english = load(ENGLISH);
		var xx = load(PSEUDO);
		assertEquals(new TreeSet<>(english.stringPropertyNames()), new TreeSet<>(xx.stringPropertyNames()), "xx must have exactly the English ids; re-run with -Djuneau.pseudo.write=true");
		for (var k : english.stringPropertyNames())
			assertEquals(pseudo(english.getProperty(k)), xx.getProperty(k), k);
		assertEquals(generated(), Files.readString(PSEUDO, UTF_8), "Console_xx.properties is stale; re-run with -Djuneau.pseudo.write=true");
		assertEquals(Files.readString(PSEUDO, UTF_8), Files.readString(PSEUDO_PETSTORE, UTF_8), "the Petstore copy must be identical");
	}

	/** Generator: rewrites both copies of {@code Console_xx.properties}.  Adding an id to {@code Console.properties} requires re-running this with the flag. */
	@Test @EnabledIfSystemProperty(named="juneau.pseudo.write", matches="true")
	void a03_generate() throws IOException {
		var text = generated();
		for (var p : List.of(PSEUDO, PSEUDO_PETSTORE)) {
			Files.createDirectories(p.getParent());
			Files.writeString(p, text, UTF_8);
			assertEquals(text, Files.readString(p, UTF_8));
		}
	}
}
