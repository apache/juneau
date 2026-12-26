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
package org.apache.juneau.marshall.ion;

import static org.apache.juneau.bct.BctAssertions.assertSize;
import static org.junit.jupiter.api.Assertions.*;

import java.io.*;
import java.util.*;

import org.apache.juneau.*;
import org.apache.juneau.marshall.collections.*;
import org.apache.juneau.marshall.parser.*;
import org.junit.jupiter.api.*;

/**
 * Builder, copy, cache and limit configuration tests for the Ion serializers and parsers.
 */
@SuppressWarnings({
	"java:S1192" // Duplicated literals read more clearly inline than as constants.
})
class IonConfig_Test extends TestBase {

	public static class Bean {
		public String a = "x";
		public byte[] data = {1, 2};
	}

	//------------------------------------------------------------------------------------------------------------------
	// Serializers
	//------------------------------------------------------------------------------------------------------------------

	@Test void a01_textSerializerBuilder() {
		var s = IonSerializer.create().addBeanTypesIon().nullKeyString("~").build();
		var copy = s.copy().build();
		assertNotNull(copy);
		var copy2 = IonSerializer.create().addBeanTypesIon(true).nullKeyString("~").copy().build();
		assertSame(s, copy2);
		assertNotSame(s, IonSerializer.create().addBeanTypesIon().nullKeyString("~~").build());
		var m = new HashMap<String,Object>();
		m.put(null, 1);
		assertEquals("{\"~\":1}", s.write(m));
		assertTrue(IonSerializer.create().nullKeyString(null).build().write(m).contains("<NULL>"));
		assertTrue(s.toString().contains("addBeanTypesIon"), s.toString());
		assertNotNull(s.getIonBeanPropertyMeta(null));
		assertNotNull(s.getIonClassMeta(s.getMarshallingContext().getClassMeta(Bean.class)));
		var cm = s.getMarshallingContext().getClassMeta(Bean.class);
		var pm = cm.getBeanMeta().getPropertyMeta("a");
		assertNotNull(s.getIonBeanPropertyMeta(pm));
		assertSame(s.getIonBeanPropertyMeta(pm), s.getIonBeanPropertyMeta(pm));
		assertNotNull(s.getSession());
	}

	@Test void a02_binarySerializerBuilder() throws Exception {
		var s = IonBinarySerializer.create().addBeanTypesIon().nullKeyString("~").build();
		assertNotNull(s.copy().build());
		assertSame(s, IonBinarySerializer.create().addBeanTypesIon(true).nullKeyString("~").copy().build());
		assertNotSame(s, IonBinarySerializer.create().nullKeyString("~").build());
		var m = new HashMap<String,Object>();
		m.put(null, 1);
		var back = IonBinaryParser.create().nullKeyString("~").build().read(s.write(m), JsonMap.class);
		assertEquals(1, back.get(null));
		assertEquals(1, IonBinaryParser.DEFAULT.read(IonBinarySerializer.create().nullKeyString(null).build().write(m), JsonMap.class).get(null));
		assertTrue(s.toString().contains("addBeanTypesIon"), s.toString());
		assertNotNull(s.getIonBeanPropertyMeta(null));
		var cm = s.getMarshallingContext().getClassMeta(Bean.class);
		assertNotNull(s.getIonClassMeta(cm));
		var pm = cm.getBeanMeta().getPropertyMeta("a");
		assertNotNull(s.getIonBeanPropertyMeta(pm));
		assertNotNull(s.getSession());
	}

	@Test void a03_binaryStringForms() throws Exception {
		var bean = new Bean();
		var spaced = IonBinarySerializer.DEFAULT_SPACED_HEX.write(bean);
		var b64 = IonBinarySerializer.DEFAULT_BASE64.write(bean);
		assertNotEquals(spaced, b64);
		assertEquals("x", IonBinaryParser.DEFAULT_SPACED_HEX.read(spaced, JsonMap.class).get("a"));
		assertEquals("x", IonBinaryParser.DEFAULT_BASE64.read(b64, JsonMap.class).get("a"));
	}

	//------------------------------------------------------------------------------------------------------------------
	// Parsers
	//------------------------------------------------------------------------------------------------------------------

	@Test void b01_textParserBuilder() {
		var p = IonParser.create().maxLength(1234).nullKeyString("~").build();
		assertEquals(1234, p.getMaxLength());
		assertEquals("~", p.getNullKeyString());
		assertEquals(p.getMaxLength(), p.copy().build().getMaxLength());
		assertSame(p, IonParser.create().maxLength(1234).nullKeyString("~").copy().build());
		assertNotSame(p, IonParser.create().maxLength(1235).nullKeyString("~").build());
		assertEquals("<NULL>", IonParser.create().nullKeyString(null).build().getNullKeyString());
		assertEquals(16 * 1024 * 1024, IonParser.DEFAULT.getMaxLength());
		assertEquals(1, p.read("{\"~\":1}", JsonMap.class).get(null));
		assertNotNull(p.getIonBeanPropertyMeta(null));
		var cm = p.getMarshallingContext().getClassMeta(Bean.class);
		assertNotNull(p.getIonClassMeta(cm));
		var pm = cm.getBeanMeta().getPropertyMeta("a");
		assertNotNull(p.getIonBeanPropertyMeta(pm));
		assertSame(p.getIonBeanPropertyMeta(pm), p.getIonBeanPropertyMeta(pm));
		assertNotNull(p.getSession());
	}

	@Test void b02_binaryParserBuilder() {
		var p = IonBinaryParser.create().maxLength(1234).maxSymbols(55).nullKeyString("~").build();
		assertEquals(1234, p.getMaxLength());
		assertEquals(55, p.getMaxSymbols());
		assertEquals("~", p.getNullKeyString());
		var copy = p.copy().build();
		assertNotNull(copy);
		assertEquals(55, copy.getMaxSymbols());
		assertSame(p, IonBinaryParser.create().maxLength(1234).maxSymbols(55).nullKeyString("~").copy().build());
		assertNotSame(p, IonBinaryParser.create().maxLength(1234).maxSymbols(56).nullKeyString("~").build());
		assertEquals("<NULL>", IonBinaryParser.create().nullKeyString(null).build().getNullKeyString());
		assertNotNull(p.getIonBeanPropertyMeta(null));
		var cm = p.getMarshallingContext().getClassMeta(Bean.class);
		assertNotNull(p.getIonClassMeta(cm));
		var pm = cm.getBeanMeta().getPropertyMeta("a");
		assertNotNull(p.getIonBeanPropertyMeta(pm));
		assertNotNull(p.getSession());
	}

	//------------------------------------------------------------------------------------------------------------------
	// Limits, end to end
	//------------------------------------------------------------------------------------------------------------------

	@Test void c01_textMaxLength() {
		var p = IonParser.create().maxLength(10).build();
		assertThrows(ParseException.class, () -> p.read("\"01234567890\"", String.class));
		assertThrows(ParseException.class, () -> p.read("{{ AAAAAAAAAAAAAAAA }}", Object.class));
		assertThrows(ParseException.class, () -> p.read("0123456789012", Object.class));
	}

	@Test void c02_textMaxLengthDisabled() {
		var p = IonParser.create().maxLength(0).build();
		assertEquals(30, ((String)p.read("\"" + "x".repeat(30) + "\"", String.class)).length());
	}

	@Test void c03_binaryMaxLength() throws Exception {
		var p = IonBinaryParser.create().maxLength(10).build();
		var s = IonBinarySerializer.DEFAULT;
		var longString = s.write("01234567890");
		assertThrows(IOException.class, () -> p.read(longString, String.class));
		var longBytes = s.write(new byte[11]);
		assertThrows(IOException.class, () -> p.read(longBytes, byte[].class));
		var list = new ArrayList<Integer>();
		for (var i = 0; i < 20; i++)
			list.add(i);
		var listBytes = s.write(list);
		assertThrows(IOException.class, () -> p.read(listBytes, Object.class));
		var map = new LinkedHashMap<String,Object>();
		for (var i = 0; i < 20; i++)
			map.put("k" + i, i);
		var mapBytes = s.write(map);
		assertThrows(IOException.class, () -> p.read(mapBytes, Object.class));
		assertEquals("0123456789", p.read(s.write("0123456789"), String.class));
	}

	@Test void c04_binaryMaxLengthDisabled() throws Exception {
		var p = IonBinaryParser.create().maxLength(0).build();
		assertEquals(30, p.read(IonBinarySerializer.DEFAULT.write("x".repeat(30)), String.class).length());
	}

	@Test void c05_binaryMaxSymbols() throws Exception {
		var map = new LinkedHashMap<String,Object>();
		for (var i = 0; i < 20; i++)
			map.put("k" + i, i);
		var bytes = IonBinarySerializer.DEFAULT.write(map);
		var capped = IonBinaryParser.create().maxSymbols(5).build();
		assertThrows(IOException.class, () -> capped.read(bytes, Object.class));
		assertSize(20, IonBinaryParser.create().maxSymbols(20).build().read(bytes, Object.class));
	}

	@Test void c06_streamInput() throws Exception {
		var bytes = IonBinarySerializer.DEFAULT.write(JsonMap.of("a", 1));
		assertEquals(1, IonBinaryParser.DEFAULT.read(new ByteArrayInputStream(bytes), JsonMap.class).getInt("a"));
	}

	@Test void c07_serializeToIonWriter() throws Exception {
		var sw = new StringWriter();
		try (var w = new IonWriter(sw, false, 100, false, null)) {
			IonSerializer.DEFAULT.write(JsonMap.of("a", 1), w);
			w.flush();
		}
		assertEquals("{a:1}", sw.toString().replace(" ", ""));
	}
}
