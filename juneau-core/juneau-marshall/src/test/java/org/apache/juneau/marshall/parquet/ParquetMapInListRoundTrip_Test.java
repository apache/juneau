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
package org.apache.juneau.marshall.parquet;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;

import org.apache.juneau.*;
import org.apache.juneau.marshall.*;
import org.apache.juneau.marshall.parser.*;
import org.apache.juneau.marshall.serializer.*;
import org.junit.jupiter.api.*;

/**
 * Round-trip tests for maps held by list elements in the Parquet format.
 */
class ParquetMapInListRoundTrip_Test extends TestBase {

	public static class Item {
		public String name;
		public Map<String,String> attrs;
		public List<String> tags;
	}

	public static class Holder {
		public List<Item> items;
	}

	public static class MapList {
		public List<Map<String,String>> maps;
	}

	public static class ObjectMapList {
		public List<Map<String,Object>> maps;
	}

	public static class IntMapList {
		public List<Map<String,Integer>> maps;

	}
	public static class Doubly {
		public List<List<Map<String,String>>> maps;
	}

	public static class ListValued {
		public List<Map<String,List<String>>> maps;
	}

	public static class MapOfMaps {
		public List<Map<String,Map<String,String>>> maps;
	}

	public static class MapInMap {
		public Map<String,List<Item>> byKey;
	}

	public static class Nested {
		public Map<String,String> attrs;
	}

	public static class Wrapper {
		public Nested inner;
		public Nested inner2;
	}

	public static class WrapperList {
		public List<Wrapper> wrappers;
	}

	public static class OptionalMapItem {
		public Optional<Map<String,String>> attrs = Optional.of(new LinkedHashMap<>());
	}

	public static class BeanMapHolder {
		public Map<String,Holder> byKey;
	}

	public static class OptionalBeanItem {
		public Optional<Nested> nested = Optional.of(new Nested());
	}

	public static class OptionalBeanList {
		public List<OptionalBeanItem> items;
	}

	public static class OptionalMapList {
		public List<OptionalMapItem> items;
	}

	public static class ByteValues {
		public List<Map<String,byte[]>> maps;
	}

	public static class OptionalValues {
		public List<Map<String,Optional<String>>> maps;
	}

	private static Map<String,String> m(String...kv) {
		var r = new LinkedHashMap<String,String>();
		for (var i = 0; i < kv.length; i += 2)
			r.put(kv[i], kv[i + 1]);
		return r;
	}

	private static Item item(String name, Map<String,String> attrs, String...tags) {
		var i = new Item();
		i.name = name;
		i.attrs = attrs;
		i.tags = tags.length == 0 ? null : List.of(tags);
		return i;
	}

	private static <T> T roundTrip(T value, Class<T> type) throws Exception {
		var bytes = ParquetSerializer.DEFAULT.write(value);
		T parsed = ParquetParser.DEFAULT.read(bytes, type);
		assertArrayEquals(bytes, ParquetSerializer.DEFAULT.write(parsed));
		return parsed;
	}

	@Test void a01_beanListWithMapProperty() throws Exception {
		var h = new Holder();
		h.items = new ArrayList<>(List.of(item("a", m("k", "v", "k2", "v2"), "x", "y"), item("b", m()), item("c", null), item("d", m("z", null))));
		var p = roundTrip(h, Holder.class);
		assertEquals(4, p.items.size());
		assertEquals(m("k", "v", "k2", "v2"), p.items.get(0).attrs);
		assertEquals(List.of("x", "y"), p.items.get(0).tags);
		assertEquals(m(), p.items.get(1).attrs);
		assertNull(p.items.get(2).attrs);
		assertEquals(m("z", null), p.items.get(3).attrs);
	}

	@Test void a02_nullElementAndNullAndEmptyList() throws Exception {
		var h = new Holder();
		h.items = new ArrayList<>(Arrays.asList(item("a", m("k", "v")), null, item("b", m("q", "r"))));
		var p = roundTrip(h, Holder.class);
		assertEquals(3, p.items.size());
		assertNull(p.items.get(1));
		assertEquals(m("q", "r"), p.items.get(2).attrs);

		h.items = null;
		assertNull(roundTrip(h, Holder.class).items);

		h.items = new ArrayList<>();
		assertEquals(0, roundTrip(h, Holder.class).items.size());
	}

	@Test void a03_listOfMaps() throws Exception {
		var h = new MapList();
		h.maps = new ArrayList<>(Arrays.asList(m("k", "v"), m(), null, m("a", "b", "c", "d")));
		var p = roundTrip(h, MapList.class);
		assertEquals(m("k", "v"), p.maps.get(0));
		assertEquals(m(), p.maps.get(1));
		assertNull(p.maps.get(2));
		assertEquals(m("a", "b", "c", "d"), p.maps.get(3));
	}

	@Test void a04_nullKey() throws Exception {
		var h = new MapList();
		var mm = new LinkedHashMap<String,String>();
		mm.put(null, "v");
		mm.put("k", "w");
		h.maps = new ArrayList<>(List.of(mm));
		var p = roundTrip(h, MapList.class);
		assertEquals("v", p.maps.get(0).get(null));
		assertEquals("w", p.maps.get(0).get("k"));
	}

	@Test void a05_integerValues() throws Exception {
		var h = new IntMapList();
		h.maps = new ArrayList<>(List.of(new LinkedHashMap<>(Map.of("k", 7))));
		assertEquals(7, roundTrip(h, IntMapList.class).maps.get(0).get("k"));
	}

	@Test void a06_untypedValuesAreStoredAsText() throws Exception {
		var h = new ObjectMapList();
		h.maps = new ArrayList<>(List.of(new LinkedHashMap<>(Map.of("k", "v"))));
		var p = roundTrip(h, ObjectMapList.class);
		assertEquals("v", p.maps.get(0).get("k"));
	}

	@Test void a07_manyRows() throws Exception {
		var rows = new ArrayList<Holder>();
		for (var i = 0; i < 3; i++) {
			var h = new Holder();
			h.items = i == 1 ? null : new ArrayList<>(List.of(item("n" + i, m("k" + i, "v" + i)), item("o" + i, m())));
			rows.add(h);
		}
		var bytes = ParquetSerializer.DEFAULT.write(rows);
		List<Holder> p = ParquetParser.DEFAULT.read(bytes, List.class, Holder.class);
		assertEquals(3, p.size());
		assertEquals(m("k0", "v0"), p.get(0).items.get(0).attrs);
		assertNull(p.get(1).items);
		assertEquals(m("k2", "v2"), p.get(2).items.get(0).attrs);
	}

	@Test void b01_unsupportedShapesFail() {
		var ex = "Parquet does not support a map inside a list element";
		var d = new Doubly();
		d.maps = new ArrayList<>(List.of(new ArrayList<>(List.of(m("k", "v")))));
		assertThrows(SerializeException.class, () -> ParquetSerializer.DEFAULT.write(d), ex);

		var lv = new ListValued();
		lv.maps = new ArrayList<>(List.of(new LinkedHashMap<>(Map.of("k", List.of("v")))));
		assertThrows(SerializeException.class, () -> ParquetSerializer.DEFAULT.write(lv));

		var mm = new MapOfMaps();
		mm.maps = new ArrayList<>(List.of(new LinkedHashMap<>(Map.of("k", m("a", "b")))));
		assertThrows(SerializeException.class, () -> ParquetSerializer.DEFAULT.write(mm));

		var bm = new MapInMap();
		bm.byKey = new LinkedHashMap<>(Map.of("q", List.of(item("a", m("k", "v")))));
		assertThrows(SerializeException.class, () -> ParquetSerializer.DEFAULT.write(bm));
	}

	@Test void a08_nestedBeanAndOptionalMapProperties() throws Exception {
		var w1 = new Wrapper();
		w1.inner = new Nested();
		w1.inner.attrs = m("a", "b");
		w1.inner2 = new Nested();
		w1.inner2.attrs = m("c", "d");
		var w2 = new Wrapper();
		var w3 = new Wrapper();
		w3.inner = new Nested();
		var l = new WrapperList();
		l.wrappers = new ArrayList<>(List.of(w1, w2, w3));
		WrapperList p = ParquetParser.DEFAULT.read(ParquetSerializer.DEFAULT.write(l), WrapperList.class);
		assertEquals(m("a", "b"), p.wrappers.get(0).inner.attrs);
		assertEquals(m("c", "d"), p.wrappers.get(0).inner2.attrs);
	}

	@Test void a09_byteArrayValuesAreWritten() throws Exception {
		var h = new ByteValues();
		h.maps = new ArrayList<>(List.of(new LinkedHashMap<>(Map.of("k", new byte[]{1, 2}))));
		assertNotNull(ParquetSerializer.DEFAULT.write(h));
	}

	@Test void b03_optionalMapPropertyFails() {
		var n = new OptionalBeanList();
		n.items = new ArrayList<>(List.of(new OptionalBeanItem()));
		assertThrows(SerializeException.class, () -> ParquetSerializer.DEFAULT.write(n));
		var h = new OptionalMapList();
		h.items = new ArrayList<>(List.of(new OptionalMapItem()));
		assertThrows(SerializeException.class, () -> ParquetSerializer.DEFAULT.write(h));
	}

	@Test void b04_mapOfBeansWithMapsInListsFails() {
		var h = new Holder();
		h.items = new ArrayList<>(List.of(item("a", m("k", "v"))));
		var outer = new LinkedHashMap<String,Holder>();
		outer.put("q", h);
		var bean = new BeanMapHolder();
		bean.byKey = outer;
		assertThrows(SerializeException.class, () -> ParquetSerializer.DEFAULT.write(bean));
	}

	@Test void b02_optionalValuesFail() {
		var h = new OptionalValues();
		h.maps = new ArrayList<>(List.of(new LinkedHashMap<>(Map.of("k", Optional.of("v")))));
		assertThrows(SerializeException.class, () -> ParquetSerializer.DEFAULT.write(h));
	}

	public static class Outer {
		public MapList inner;
	}

	public static class OptionalListMap {
		public Optional<List<Map<String,String>>> maps = Optional.of(new ArrayList<>(List.of(m("k", "v"))));
	}

	public static class OptionalListItems {
		public Optional<List<Item>> items = Optional.of(new ArrayList<>(List.of(item("a", m("k", "v")))));
	}

	public static class OptionalHolder {
		public Optional<Holder> holder;

		OptionalHolder(Holder h) {
			holder = Optional.of(h);
		}
	}

	/** Returns {maxDef, maxRep} of the leaf column with the given path, computed from the written schema. */
	private static int[] levels(Class<?> type, String leafPath) {
		var schema = new ParquetSchemaBuilder(MarshallingContext.DEFAULT, true, ParquetCycleHandling.NULL).buildSchema(MarshallingContext.DEFAULT.getClassMeta(type));
		var pos = new int[]{0};
		var found = new int[][]{null};
		walkLevels(schema, pos, 0, 0, leafPath, found);
		assertNotNull(found[0], "leaf not found: " + leafPath);
		return found[0];
	}

	private static void walkLevels(List<ParquetSchemaElement> schema, int[] pos, int def, int rep, String leafPath, int[][] found) {
		var e = schema.get(pos[0]++);
		var r = e.repetitionType;
		var d = def + (r != null && r != ParquetSchemaElement.REQUIRED ? 1 : 0);
		var p = rep + (r != null && r == ParquetSchemaElement.REPEATED ? 1 : 0);
		if (e.numChildren == null) {
			if (leafPath.equals(e.path))
				found[0] = new int[]{d, p};
			return;
		}
		for (var i = 0; i < e.numChildren; i++)
			walkLevels(schema, pos, d, p, leafPath, found);
	}

	@Test void d01_schemaLevelsMatchWrittenLevelsForBeanElementMap() {
		assertArrayEquals(new int[]{5, 2}, levels(Holder.class, "root.items.list.element.attrs.key_value.key"));
		assertArrayEquals(new int[]{6, 2}, levels(Holder.class, "root.items.list.element.attrs.key_value.value"));
	}

	@Test void d02_schemaLevelsMatchWrittenLevelsForDirectMap() {
		assertArrayEquals(new int[]{4, 2}, levels(MapList.class, "root.maps.list.element.key_value.key"));
		assertArrayEquals(new int[]{5, 2}, levels(MapList.class, "root.maps.list.element.key_value.value"));
	}

	@Test void d03_directMapNullVsEmptyVsNullElementRoundTripDistinctly() throws Exception {
		var h = new MapList();
		h.maps = new ArrayList<>(Arrays.asList(m(), null, m("k", null), m("a", "b")));
		var p = roundTrip(h, MapList.class);
		assertEquals(4, p.maps.size());
		assertEquals(m(), p.maps.get(0));
		assertNull(p.maps.get(1));
		assertEquals(m("k", null), p.maps.get(2));
		assertEquals(m("a", "b"), p.maps.get(3));
	}

	@Test void d05_schemaLevelsFollowPrefixAndElementDepth() throws Exception {
		// Nested list property (L=2) with a direct map element, and a nested bean property (N=2) inside the element.
		var key = "root.inner.maps.list.element.key_value.key";
		assertArrayEquals(new int[]{5, 2}, levels(Outer.class, key));
		assertEquals(5, ParquetSerializerSession.listMapKeyMaxDef(key.substring(5)));
		assertEquals(2, ParquetSerializerSession.listMapPrefixLength(key.substring(5)));
		var wkey = "root.wrappers.list.element.inner.attrs.key_value.key";
		assertArrayEquals(new int[]{6, 2}, levels(WrapperList.class, wkey));
		assertEquals(6, ParquetSerializerSession.listMapKeyMaxDef(wkey.substring(5)));

		var o = new Outer();
		o.inner = new MapList();
		o.inner.maps = new ArrayList<>(Arrays.asList(m(), null, m("k", null), m("a", "b")));
		var p = roundTrip(o, Outer.class);
		assertEquals(Arrays.asList(m(), null, m("k", null), m("a", "b")), p.inner.maps);
		assertNull(ParquetParser.DEFAULT.read(ParquetSerializer.DEFAULT.write(new Outer()), Outer.class).inner.maps);
		o.inner.maps = null;
		assertNull(roundTrip(o, Outer.class).inner.maps);
		o.inner.maps = new ArrayList<>();
		assertEquals(0, roundTrip(o, Outer.class).inner.maps.size());

		var w1 = new Wrapper();
		w1.inner = new Nested();
		w1.inner.attrs = m();
		var w2 = new Wrapper();
		var w3 = new Wrapper();
		w3.inner = new Nested();
		var l = new WrapperList();
		l.wrappers = new ArrayList<>(Arrays.asList(w1, w2, w3, null));
		WrapperList q = ParquetParser.DEFAULT.read(ParquetSerializer.DEFAULT.write(l), WrapperList.class);
		assertEquals(m(), q.wrappers.get(0).inner.attrs);
		assertNull(q.wrappers.get(3));
	}

	@Test void d04_optionalAroundListOfMapsFailsLoudly() {
		for (var v : new Object[]{new OptionalListMap(), new OptionalListItems(), new OptionalHolder(holderValue())}) {
			var ex = assertThrows(SerializeException.class, () -> ParquetSerializer.DEFAULT.write(v));
			assertTrue(ex.getMessage().contains("map inside a list element"), ex.getMessage());
		}
	}

	private static Holder holderValue() {
		var h = new Holder();
		h.items = new ArrayList<>(List.of(item("a", m("k", "v"))));
		return h;
	}

	@Test void c01_foldRowsAndPadding() throws Exception {
		var entries = new ArrayList<Object[]>();
		entries.add(new Object[]{null, 0, 0});
		entries.add(new Object[]{null, 0, 2});
		entries.add(new Object[]{"k", 1, 5});
		var rows = ParquetParserSession.foldListMapEntries(entries, 1, 5, 3, 100, "c");
		assertEquals(3, rows.size());
		assertNull(rows.get(0));
		assertEquals(Arrays.asList(null, List.of("k")), rows.get(1));
		assertNull(rows.get(2));
	}

	@Test void c02_foldRejectsBadLevels() {
		var noRow = new ArrayList<Object[]>();
		noRow.add(new Object[]{"k", 1, 5});
		assertThrows(ParseException.class, () -> ParquetParserSession.foldListMapEntries(noRow, 1, 5, 1, 100, "c"));
		var noMap = new ArrayList<Object[]>();
		noMap.add(new Object[]{null, 0, 2});
		noMap.add(new Object[]{"k", 2, 5});
		assertThrows(ParseException.class, () -> ParquetParserSession.foldListMapEntries(noMap, 1, 5, 1, 100, "c"));
	}

	@Test void c03_entryCountMismatchFails() throws Exception {
		var session = ParquetParser.DEFAULT.createSession().build();
		var method = ParquetParserSession.class.getDeclaredMethod("assembleListMap", List.class, List.class);
		method.setAccessible(true);
		var e1 = assertThrows(java.lang.reflect.InvocationTargetException.class, () -> method.invoke(session, List.of("a", "b"), List.of("x")));
		assertTrue(e1.getCause() instanceof ParseException);
		var e2 = assertThrows(java.lang.reflect.InvocationTargetException.class, () -> method.invoke(session, List.of("a"), null));
		assertTrue(e2.getCause() instanceof ParseException);
		assertNull(method.invoke(session, null, null));
	}

	@Test void c05_structsInSingleListKeepNullLeaves() throws Exception {
		var cols = new LinkedHashMap<String,Object>();
		cols.put("list.element.a", new ArrayList<>(Arrays.asList("x", null)));
		var session = ParquetParser.DEFAULT.createSession().build();
		var method = ParquetParserSession.class.getDeclaredMethod("assembleListNode", Map.class, int.class, int.class);
		method.setAccessible(true);
		var kept = (List<?>)method.invoke(session, cols, 0, 2);
		assertEquals(2, kept.size());
		assertNotNull(kept.get(1));
		var dropped = (List<?>)method.invoke(session, cols, 0, 1);
		assertNull(dropped.get(1));
	}

	@Test void c04_listMapColumnPathClassification() {
		assertTrue(ParquetSerializerSession.isListMapColumnPath("a.list.element.key_value.key"));
		assertTrue(ParquetSerializerSession.isListMapColumnPath("a.list.element.b.key_value.value"));
		assertFalse(ParquetSerializerSession.isListMapColumnPath("a.list.element.b"));
		assertFalse(ParquetSerializerSession.isListMapColumnPath("a.key_value.key"));
		assertFalse(ParquetSerializerSession.isListMapColumnPath("a"));
		assertFalse(ParquetSerializerSession.isListMapColumnPath("a.key_value.value.list.element"));
		assertFalse(ParquetSerializerSession.isListMapColumnPath("a.list.element.list.element.key_value.key"));
		assertFalse(ParquetSerializerSession.isListMapColumnPath("a.list.element.key_value.value.key_value.key"));
	}
}
