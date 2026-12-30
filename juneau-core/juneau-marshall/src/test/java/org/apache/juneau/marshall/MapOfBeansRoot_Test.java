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
import static org.junit.jupiter.params.provider.Arguments.*;

import java.util.*;
import java.util.stream.*;

import org.apache.juneau.marshall.hjson.*;
import org.apache.juneau.marshall.hocon.*;
import org.apache.juneau.marshall.html.*;
import org.apache.juneau.marshall.ini.*;
import org.apache.juneau.marshall.ion.*;
import org.apache.juneau.marshall.javaprops.*;
import org.apache.juneau.marshall.json.*;
import org.apache.juneau.marshall.json5.*;
import org.apache.juneau.marshall.json5l.*;
import org.apache.juneau.marshall.jsonl.*;
import org.apache.juneau.marshall.markdown.*;
import org.apache.juneau.marshall.prototext.*;
import org.apache.juneau.marshall.toml.*;
import org.apache.juneau.marshall.uon.*;
import org.apache.juneau.marshall.urlencoding.*;
import org.apache.juneau.marshall.xml.*;
import org.apache.juneau.marshall.yaml.*;
import org.apache.juneau.marshall.parser.*;
import org.apache.juneau.marshall.serializer.*;
import org.junit.jupiter.params.*;
import org.junit.jupiter.params.provider.*;

/**
 * Tests that every text format reads a root <c>Map&lt;String,Bean&gt;</c> back with its values typed as the bean.
 */
class MapOfBeansRoot_Test {

	public static class Item {
		public String name = "a";
		public int count = 1;
	}

	public static class Holder {
		public Map<String,Item> items = new LinkedHashMap<>();
	}

	static Stream<Arguments> formats() {
		return Stream.of(
			arguments("Hjson", HjsonSerializer.DEFAULT, HjsonParser.DEFAULT),
			arguments("Hocon", HoconSerializer.DEFAULT, HoconParser.DEFAULT),
			arguments("Html", HtmlSerializer.DEFAULT, HtmlParser.DEFAULT),
			arguments("Ini", IniSerializer.DEFAULT, IniParser.DEFAULT),
			arguments("Ion", IonSerializer.DEFAULT, IonParser.DEFAULT),
			arguments("JavaProps", JavaPropsSerializer.DEFAULT, JavaPropsParser.DEFAULT),
			arguments("Json", JsonSerializer.DEFAULT, JsonParser.DEFAULT),
			arguments("Json5", Json5Serializer.DEFAULT, Json5Parser.DEFAULT),
			arguments("Json5l", Json5lSerializer.DEFAULT, Json5lParser.DEFAULT),
			arguments("Jsonl", JsonlSerializer.DEFAULT, JsonlParser.DEFAULT),
			arguments("Markdown", MarkdownSerializer.DEFAULT, MarkdownParser.DEFAULT),
			arguments("Toml", TomlSerializer.DEFAULT, TomlParser.DEFAULT),
			arguments("Uon", UonSerializer.DEFAULT, UonParser.DEFAULT),
			arguments("UrlEncoding", UrlEncodingSerializer.DEFAULT, UrlEncodingParser.DEFAULT),
			arguments("Xml", XmlSerializer.DEFAULT, XmlParser.DEFAULT),
			arguments("Yaml", YamlSerializer.DEFAULT, YamlParser.DEFAULT),
			arguments("Prototext", PrototextSerializer.DEFAULT, PrototextParser.DEFAULT)
		);
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("formats")
	void a01_rootMapOfBeans(String name, WriterSerializer s, ReaderParser p) throws Exception {
		var in = new LinkedHashMap<String,Item>();
		var a = new Item();
		a.name = "x";
		a.count = 7;
		in.put("k1", a);
		in.put("k2", new Item());
		var text = s.write(in);
		Map<String,Item> out = p.read(text, Map.class, String.class, Item.class);
		assertEquals(2, out.size(), name + ": " + text);
		assertEquals(Item.class, out.get("k1").getClass(), name + ": " + text);
		assertEquals("x", out.get("k1").name, name);
		assertEquals(7, out.get("k1").count, name);
		assertEquals(1, out.get("k2").count, name);
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("formats")
	void a02_beanPropertyMapOfBeans(String name, WriterSerializer s, ReaderParser p) throws Exception {
		var in = new Holder();
		in.items.put("k", new Item());
		var text = s.write(in);
		var out = p.read(text, Holder.class);
		assertEquals(Item.class, out.items.get("k").getClass(), name + ": " + text);
		assertEquals(1, out.items.get("k").count, name);
	}
}
