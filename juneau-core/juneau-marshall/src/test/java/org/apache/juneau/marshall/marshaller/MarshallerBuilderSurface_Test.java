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
package org.apache.juneau.marshall.marshaller;

import static org.apache.juneau.commons.utils.Shorts.*;
import static org.junit.jupiter.api.Assertions.*;

import java.lang.reflect.*;
import java.util.*;
import java.util.function.*;
import java.util.stream.*;

import org.apache.juneau.*;
import org.apache.juneau.marshall.parser.*;
import org.apache.juneau.marshall.serializer.*;
import org.junit.jupiter.api.*;

/**
 * Drift guard for the marshaller facade builders.
 *
 * <p>
 * Every public chained method of the serializer and parser builders is either delegated by the facade builders or
 * carries a written reason for being left out.
 * A setting added later to one of those builders fails {@link #a01_everySerializerAndParserBuilderMethodIsClassified()}
 * until it is classified here.
 */
class MarshallerBuilderSurface_Test extends TestBase {

	/** The methods the facade builders expose directly, as <c>name(parameter types)</c>. */
	private static final Set<String> DELEGATED = Set.of(
		"addBeanTypes()", "addBeanTypes(boolean)",
		"keepNullProperties()", "keepNullProperties(boolean)",
		"sortCollections()", "sortCollections(boolean)",
		"sortMaps()", "sortMaps(boolean)",
		"trimEmptyCollections()", "trimEmptyCollections(boolean)",
		"trimEmptyMaps()", "trimEmptyMaps(boolean)",
		"trimStrings()", "trimStrings(boolean)",
		"streamCharset(Charset)",
		"ws()", "useWhitespace()", "useWhitespace(boolean)", "sq()",
		"quoteChar(char)", "quoteCharOverride(char)", "maxIndent(int)");

	/** The method names left off the facade builders, with the reason. */
	private static final Map<String,String> EXCLUDED = Map.ofEntries(
		Map.entry("copy", "copies the builder itself, not a setting; the facade offers its own copy()"),
		Map.entry("inheritFrom", "replaces the facade's own setup; reachable through serializer(...) or parser(...)"),
		Map.entry("accept", "content-type setup has no purpose on a facade"),
		Map.entry("produces", "content-type setup has no purpose on a facade"),
		Map.entry("consumes", "content-type setup has no purpose on a facade"),
		Map.entry("listener", "request-pipeline concern; reachable through serializer(...) or parser(...)"),
		Map.entry("addRootType", "rarely combined with other options; reachable through serializer(...)"),
		Map.entry("nonDefault", "rarely combined with other options; reachable through serializer(...)"),
		Map.entry("uriContext", "request-pipeline concern; reachable through serializer(...)"),
		Map.entry("uriRelativity", "request-pipeline concern; reachable through serializer(...)"),
		Map.entry("uriResolution", "request-pipeline concern; reachable through serializer(...)"),
		Map.entry("autoCloseStreams", "parser only; reachable through parser(...)"),
		Map.entry("debugOutputLines", "parser only; reachable through parser(...)"),
		Map.entry("nulls", "parser only; reachable through parser(...)"),
		Map.entry("includeInputInErrors", "parser only; reachable through parser(...)"),
		Map.entry("unbuffered", "parser only; reachable through parser(...)"),
		Map.entry("maxInput", "parser only; reachable through parser(...)"));

	private static String key(Method m) {
		return m.getName() + Arrays.stream(m.getParameterTypes()).map(Class::getSimpleName).collect(Collectors.joining(",", "(", ")"));
	}

	private static Set<String> chained(Class<?> c) {
		return Arrays.stream(c.getDeclaredMethods())
			.filter(m -> Modifier.isPublic(m.getModifiers()) && !m.isSynthetic() && !m.isBridge() && !Modifier.isStatic(m.getModifiers()))
			.filter(m -> c.isAssignableFrom(m.getReturnType()))
			.map(MarshallerBuilderSurface_Test::key)
			.collect(Collectors.toCollection(TreeSet::new));
	}

	private static Set<String> declared(Class<?> c) {
		return Arrays.stream(c.getDeclaredMethods())
			.filter(m -> Modifier.isPublic(m.getModifiers()) && !m.isSynthetic())
			.map(MarshallerBuilderSurface_Test::key)
			.collect(Collectors.toCollection(TreeSet::new));
	}

	@Test void a01_everySerializerAndParserBuilderMethodIsClassified() {
		var unclassified = new TreeSet<String>();
		for (var c : List.<Class<?>>of(Serializer.Builder.class, WriterSerializer.Builder.class, Parser.Builder.class, ReaderParser.Builder.class)) {
			for (var k : chained(c)) {
				var name = k.substring(0, k.indexOf('('));
				if (! (DELEGATED.contains(k) || EXCLUDED.containsKey(name)))
					unclassified.add(c.getSimpleName() + " in " + c.getEnclosingClass().getSimpleName() + ": " + k);
			}
		}
		assertTrue(unclassified.isEmpty(), () -> "Unclassified builder methods (add each to DELEGATED or EXCLUDED): " + unclassified);
	}

	@Test void a02_hooksExist() throws Exception {
		assertNotNull(Marshaller.Builder.class.getDeclaredMethod("serializer", Consumer.class));
		assertNotNull(Marshaller.Builder.class.getDeclaredMethod("parser", Consumer.class));
		assertNotNull(Marshaller.Builder.class.getDeclaredMethod("shared", Consumer.class));
	}

	@Test void a03_directMethodsAreDeclaredOnTheRightLayer() {
		var common = declared(Marshaller.Builder.class);
		var chr = declared(CharMarshaller.Builder.class);
		var fmt = declared(CharMarshaller.FormattedBuilder.class);
		var stream = declared(StreamMarshaller.Builder.class);

		for (var k : List.of("ws()", "useWhitespace()", "useWhitespace(boolean)", "sq()", "quoteChar(char)", "quoteCharOverride(char)", "maxIndent(int)")) {
			assertTrue(fmt.contains(k), () -> k + " must be declared on FormattedBuilder");
			assertFalse(common.contains(k) || chr.contains(k) || stream.contains(k), () -> k + " must only be declared on FormattedBuilder");
		}
		assertTrue(chr.contains("streamCharset(Charset)"));
		assertFalse(common.contains("streamCharset(Charset)") || fmt.contains("streamCharset(Charset)") || stream.contains("streamCharset(Charset)"));
		assertTrue(stream.contains("binaryFormat(BinaryFormat)"));
		assertFalse(common.contains("binaryFormat(BinaryFormat)") || chr.contains("binaryFormat(BinaryFormat)") || fmt.contains("binaryFormat(BinaryFormat)"));
		assertTrue(common.contains("unsortedProperties()"));
		for (var k : DELEGATED.stream().filter(s -> !s.startsWith("streamCharset") && !s.equals("ws()") && !s.startsWith("useWhitespace") && !s.equals("sq()") && !s.startsWith("quoteChar") && !s.startsWith("maxIndent")).toList())
			assertTrue(common.contains(k), () -> k + " must be declared on Marshaller.Builder");
	}

	/** The base facades; each declares its own builder and shortcuts. */
	static final List<String> BASES = List.of(
		"Avro", "Bson", "Cbor", "Csv", "Hjson", "Hocon",
		"Html", "Ini", "Ion", "IonBinary", "JavaProps", "Jcs",
		"Json", "Json5", "Json5l", "Jsonl", "Markdown", "MarkdownDoc",
		"MsgPack", "OpenApi", "Parquet", "PlainText", "Protobuf", "Prototext",
		"Smile", "Sse", "Toml", "Uon", "UrlEncoding", "Xml",
		"Yaml");

	/** The variant facades, mapped to the base facade each one extends. */
	static final Map<String,String> VARIANTS = Map.ofEntries(
		Map.entry("AvroBase64", "Avro"),
		Map.entry("AvroSpacedHex", "Avro"),
		Map.entry("BsonBase64", "Bson"),
		Map.entry("BsonSpacedHex", "Bson"),
		Map.entry("CborBase64", "Cbor"),
		Map.entry("CborNative", "Cbor"),
		Map.entry("CborSpacedHex", "Cbor"),
		Map.entry("HjsonC", "Hjson"),
		Map.entry("HoconBraces", "Hocon"),
		Map.entry("HoconC", "Hocon"),
		Map.entry("HtmlSimpleSq", "Html"),
		Map.entry("HtmlSq", "Html"),
		Map.entry("HtmlSqR", "Html"),
		Map.entry("IniR", "Ini"),
		Map.entry("IonBinaryBase64", "IonBinary"),
		Map.entry("IonBinarySpacedHex", "IonBinary"),
		Map.entry("IonR", "Ion"),
		Map.entry("JavaPropsR", "JavaProps"),
		Map.entry("Json5R", "Json5"),
		Map.entry("JsonR", "Json"),
		Map.entry("MsgPackBase64", "MsgPack"),
		Map.entry("MsgPackNative", "MsgPack"),
		Map.entry("MsgPackSpacedHex", "MsgPack"),
		Map.entry("PrototextR", "Prototext"),
		Map.entry("SmileBase64", "Smile"),
		Map.entry("SmileSpacedHex", "Smile"),
		Map.entry("TomlR", "Toml"),
		Map.entry("UonE", "Uon"),
		Map.entry("UonR", "Uon"),
		Map.entry("UrlEncodingExpanded", "UrlEncoding"),
		Map.entry("UrlEncodingPlain", "UrlEncoding"),
		Map.entry("UrlEncodingR", "UrlEncoding"),
		Map.entry("XmlNs", "Xml"),
		Map.entry("XmlNsSq", "Xml"),
		Map.entry("XmlNsSqR", "Xml"),
		Map.entry("XmlSq", "Xml"),
		Map.entry("XmlSqR", "Xml"),
		Map.entry("YamlR", "Yaml"));

	/** The curated shortcuts each base facade's builder declares beyond the layer methods. */
	private static final Map<String,Set<String>> SHORTCUTS = Map.of(
		"Xml", Set.of("ns()"),
		"Hocon", Set.of("useUnquotedKeys(boolean)", "useUnquotedStrings(boolean)", "compact()"),
		"Hjson", Set.of("useQuotelessKeys(boolean)", "useQuotelessStrings(boolean)", "compact()"),
		"Uon", Set.of("quoteCharUon(char)"),
		"Jsonl", Set.of("sq()"),
		"Json5l", Set.of("sq()"));

	static Class<?> facade(String name) throws ClassNotFoundException {
		return Class.forName("org.apache.juneau.marshall.marshaller." + name);
	}

	private static Class<?> builderOf(Class<?> facade) {
		return Arrays.stream(facade.getDeclaredClasses()).filter(c -> eq(c.getSimpleName(), "Builder")).findFirst().orElse(null);
	}

	private static List<String> all() {
		var l = new ArrayList<>(BASES);
		l.addAll(VARIANTS.keySet());
		return l;
	}

	@Test void a04_everyFacadeDeclaresCreateBuilderBuildAndCopy() throws Exception {
		assertEquals(31, BASES.size());
		assertEquals(38, VARIANTS.size());
		var problems = new TreeSet<String>();
		for (var n : all()) {
			var f = facade(n);
			var b = builderOf(f);
			if (b == null) {
				problems.add(n + ": no nested Builder");
				continue;
			}
			try {
				var create = f.getDeclaredMethod("create");
				if (! (Modifier.isStatic(create.getModifiers()) && create.getReturnType() == b))
					problems.add(n + ": create() must be static and return its own Builder");
				var copy = f.getDeclaredMethod("copy");
				if (copy.getReturnType() != b)
					problems.add(n + ": copy() must return its own Builder");
				var build = b.getDeclaredMethod("build");
				if (build.getReturnType() != f)
					problems.add(n + ": Builder.build() must return " + n);
			} catch (NoSuchMethodException e) {
				problems.add(n + ": missing " + e.getMessage());
			}
		}
		assertTrue(problems.isEmpty(), () -> "Facade builder problems: " + problems);
	}

	@Test void a05_curatedShortcutsMatchTheAllowlist() throws Exception {
		var problems = new TreeSet<String>();
		for (var n : BASES) {
			var b = builderOf(facade(n));
			var declared = declared(b);
			declared.removeAll(Set.of("build()"));
			var expected = SHORTCUTS.getOrDefault(n, Set.of());
			if (! declared.equals(expected))
				problems.add(n + ": declares " + declared + ", expected " + expected);
		}
		assertTrue(problems.isEmpty(), () -> "Shortcut drift: " + problems);
	}

	/**
	 * A variant's builder extends its base facade's builder, because a static <c>create()</c> cannot hide the base's
	 * <c>create()</c> with an unrelated return type; the variant redeclares every chained method so a chain still ends
	 * in the variant.
	 */
	@Test void a06_variantBuilderExtendsTheBaseBuilder() throws Exception {
		var problems = new TreeSet<String>();
		for (var e : VARIANTS.entrySet()) {
			var vb = builderOf(facade(e.getKey()));
			var bb = builderOf(facade(e.getValue()));
			if (! bb.isAssignableFrom(vb))
				problems.add(e.getKey() + ": Builder does not extend " + e.getValue() + ".Builder");
			for (var m : bb.getMethods()) {
				if (m.getDeclaringClass() == Object.class || Modifier.isStatic(m.getModifiers()) || m.isBridge() || m.isSynthetic())
					continue;
				if (m.getReturnType() == bb || m.getGenericReturnType() instanceof TypeVariable<?> tv && tv.getName().equals("SELF")) {
					try {
						var vm = vb.getDeclaredMethod(m.getName(), m.getParameterTypes());
						if (vm.getReturnType() != vb)
							problems.add(e.getKey() + ": " + m.getName() + " does not return the variant builder");
					} catch (NoSuchMethodException ex) {
						problems.add(e.getKey() + ": missing covariant override of " + m.getName());
					}
				}
			}
		}
		assertTrue(problems.isEmpty(), () -> "Variant builder problems: " + problems);
	}
}
