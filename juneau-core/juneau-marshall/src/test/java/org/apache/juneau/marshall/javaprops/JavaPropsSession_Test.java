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
package org.apache.juneau.marshall.javaprops;

import static org.apache.juneau.bct.BctAssertions.assertSize;
import static org.junit.jupiter.api.Assertions.*;

import java.io.*;
import java.net.*;
import java.time.*;
import java.util.*;
import java.util.stream.*;

import org.apache.juneau.*;
import org.apache.juneau.marshall.*;
import org.apache.juneau.marshall.parser.*;
import org.apache.juneau.marshall.swap.spi.*;
import org.apache.juneau.marshall.serializer.*;
import org.junit.jupiter.api.*;

/**
 * Exercises the less common serializer and parser session paths of the Java properties format.
 */
@SuppressWarnings({
	"java:S1192", // Duplicated literals read more clearly inline than as constants.
	"resource" // The failing readers and writers are closed by the parser or serializer; the tests only observe the wrapped failure.
})
class JavaPropsSession_Test extends TestBase {

	public static class Typed {
		public Optional<String> opt = Optional.of("v");
		public Optional<String> none = Optional.empty();
		public URI uri = URI.create("http://example.com/a");
		public Date date = new Date(0);
		public Calendar cal = new GregorianCalendar(2020, Calendar.JANUARY, 2);
		public LocalDate ld = LocalDate.of(2020, 1, 2);
		public Duration dur = Duration.ofSeconds(5);
		public Period per = Period.ofDays(3);
		public char nul = 0;
		public boolean flag = true;
		public int[] ints = {1, 2};
		public byte[] bytes = {1, 2, 3};
	}

	@Test void a01_typedValuesWritten() throws Exception {
		var out = JavaPropsSerializer.DEFAULT.write(new Typed());
		assertTrue(out.contains("opt=v"), out);
		assertTrue(out.contains("uri="), out);
		assertTrue(out.contains("ld=2020-01-02"), out);
		assertTrue(out.contains("ints[1]=2"), out);
		assertTrue(out.contains("flag=true"), out);
		assertTrue(out.contains("bytes="), out);
		assertTrue(out.contains("dur="), out);
		assertTrue(out.contains("per="), out);
		assertTrue(out.contains("date="), out);
		assertTrue(out.contains("cal="), out);
	}

	@Test void a02_nullRootWritesNothing() throws Exception {
		assertEquals("", JavaPropsSerializer.DEFAULT.write(null));
	}

	@Test void a03_streamWritten() throws Exception {
		var out = JavaPropsSerializer.DEFAULT.write(Stream.of("a", "b"));
		assertTrue(out.contains("[0]=a") && out.contains("[1]=b"), out);
	}

	@Test void a04_emptyKeyRejected() {
		var m = new LinkedHashMap<String,Object>();
		m.put("", Map.of("a", 1));
		assertThrows(SerializeException.class, () -> JavaPropsSerializer.DEFAULT.write(m));
	}

	@Test
	void a05_writerFailureWrapped() {
		var w = new Writer() {
			@Override public void write(char[] c, int o, int l) throws IOException { throw new IOException("boom"); }
			@Override public void flush() throws IOException { throw new IOException("boom"); }
			@Override public void close() { /* nothing to release */ }
		};
		var ab = Map.of("a", "b");
		assertThrows(SerializeException.class, () -> JavaPropsSerializer.DEFAULT.write(ab, w));
	}

	@Test void a06_nullKeepNullElementsAndMapValues() throws Exception {
		var m = new LinkedHashMap<String,Object>();
		m.put("a", null);
		m.put("l", Arrays.asList("x", null));
		var out = JavaPropsSerializer.create().keepNullProperties().build().write(m);
		assertTrue(out.contains("a\n") || out.contains("a="), out);
		assertTrue(out.contains("l[1]"), out);
		var out2 = JavaPropsSerializer.DEFAULT.write(m);
		assertFalse(out2.contains("a\n"), out2);
	}

	@Test void a07_sortedMapsAndCollections() throws Exception {
		var out = JavaPropsSerializer.create().sortMaps().sortCollections().build().write(Map.of("b", 1, "a", List.of(3, 1, 2)));
		assertTrue(out.indexOf("a[0]=1") < out.indexOf("b=1"), out);
	}

	//-----------------------------------------------------------------------------------------------------------------
	// Parser
	//-----------------------------------------------------------------------------------------------------------------

	@Test
	void b01_readerFailureWrapped() {
		var r = new Reader() {
			@Override public int read(char[] c, int o, int l) throws IOException { throw new IOException("boom"); }
			@Override public void close() { /* nothing to release */ }
		};
		assertThrows(ParseException.class, () -> JavaPropsParser.DEFAULT.read(r, Map.class));
	}

	@Test void b02_keyTooLong() {
		var p = JavaPropsParser.create().maxKeyLength(5).build();
		assertThrows(ParseException.class, () -> p.read("abcdefgh=1", Map.class));
		assertDoesNotThrow(() -> p.read("abc=1", Map.class));
	}

	@Test void b03_trimStrings() throws Exception {
		var p = JavaPropsParser.create().trimStrings().build();
		var m = p.read("a = x  \n", Map.class);
		assertEquals("x", m.get("a"));
		var n = p.read("a\n", Map.class);
		assertTrue(n.containsKey("a"));
	}

	@Test void b04_invalidBase64() {
		assertThrows(ParseException.class, () -> JavaPropsParser.DEFAULT.read("bytes=@@@", Typed.class));
	}

	@Test void b05_optionalAndTypedRoundTrip() throws Exception {
		var in = new Typed();
		var out = JavaPropsSerializer.DEFAULT.write(in);
		var back = JavaPropsParser.DEFAULT.read(out, Typed.class);
		assertEquals(Optional.of("v"), back.opt);
		assertEquals(in.uri, back.uri);
		assertArrayEquals(in.bytes, back.bytes);
		assertArrayEquals(in.ints, back.ints);
		assertEquals(in.dur, back.dur);
		assertEquals(in.per, back.per);
		assertEquals(in.ld, back.ld);
	}

	@Test void b06_emptyDocumentPerTargetType() throws Exception {
		assertEquals(List.of(), JavaPropsParser.DEFAULT.read("", List.class));
		assertEquals(0, JavaPropsParser.DEFAULT.read("# c\n", String[].class).length);
		assertEquals(Map.of(), JavaPropsParser.DEFAULT.read("", Map.class));
		assertNotNull(JavaPropsParser.DEFAULT.read("", Typed.class));
		assertNull(JavaPropsParser.DEFAULT.read("", String.class));
	}

	@Test void b07_listIntoObject() throws Exception {
		var o = JavaPropsParser.DEFAULT.read("[0]=a\n[1]=b\n", Object.class);
		assertEquals(List.of("a", "b"), o);
	}

	@Test void b08_nullElementsInList() throws Exception {
		var l = JavaPropsParser.DEFAULT.read("[0]=a\n[1]\n", List.class);
		assertSize(2, l);
		assertNull(l.get(1));
	}

	@Test void c01_copiesKeepSettings() {
		var p = JavaPropsParser.create().maxKeyLength(7).maxLineLength(99).build();
		assertEquals(7, p.copy().build().getMaxKeyLength());
		assertEquals(7, JavaPropsParser.create().maxKeyLength(7).build().copy().build().getMaxKeyLength());
		var s = JavaPropsSerializer.create().asciiEscape().spacedSeparator().build();
		var s2 = s.copy().build();
		assertEquals(s.write(Map.of("a", "\u00e9")), s2.write(Map.of("a", "\u00e9")));
		assertNotNull(s.getSession());
		assertNotNull(p.getSession());
		assertNotNull(JavaPropsParser.create().build().copy());
		assertNotNull(JavaPropsSerializer.create().copy());
		assertNotNull(JavaPropsParser.create().copy());
	}

	@Test void c02_metaProviders() {
		assertSame(JavaPropsBeanPropertyMeta.DEFAULT, JavaPropsParser.DEFAULT.getJavaPropsBeanPropertyMeta(null));
		assertSame(JavaPropsBeanPropertyMeta.DEFAULT, JavaPropsSerializer.DEFAULT.getJavaPropsBeanPropertyMeta(null));
	}

	//-----------------------------------------------------------------------------------------------------------------
	// Recursion, getters, type names, swaps
	//-----------------------------------------------------------------------------------------------------------------

	public static class Node {
		public String name = "n";
		public Node self;
	}

	@Test void d01_ignoredRecursionOmitted() throws Exception {
		var n = new Node();
		n.self = n;
		var out = JavaPropsSerializer.create().detectRecursions().ignoreRecursions().build().write(n);
		assertTrue(out.contains("name=n"), out);
		assertFalse(out.contains("self"), out);
	}

	@Test void d02_ignoredRecursionKeptAsNullWhenKeepingNulls() throws Exception {
		var n = new Node();
		n.self = n;
		var out = JavaPropsSerializer.create().detectRecursions().ignoreRecursions().keepNullProperties().build().write(n);
		assertEquals("name=n\nself\n", out);
	}

	public static class Thrower {
		public String ok = "fine";
		public String getBad() { throw new IllegalStateException("no"); }
		public void setBad(@SuppressWarnings("unused") String s) { /* the getter throws; the setter is never reached */ }
	}

	@Test void d03_getterExceptionIgnoredWhenConfigured() throws Exception {
		var out = JavaPropsSerializer.create().ignoreInvocationExceptionsOnGetters().build().write(new Thrower());
		assertTrue(out.contains("ok=fine"), out);
		var thrower = new Thrower();
		assertThrows(SerializeException.class, () -> JavaPropsSerializer.DEFAULT.write(thrower));
	}

	public static class WriteOnly {
		public String shown = "s";
		private String hidden;
		public void setHidden(String h) { hidden = h; }
		@Override public String toString() { return hidden; }
	}

	@Test void d04_writeOnlyPropertySkipped() throws Exception {
		var out = JavaPropsSerializer.DEFAULT.write(new WriteOnly());
		assertEquals("shown=s\n", out);
	}

	public interface Animal {}

	@Marshalled(typeName="dog")
	public static class Dog implements Animal {
		public String name = "rex";
	}

	@Marshalled(dictionary={Dog.class})
	public static class Owner {
		public Animal pet = new Dog();
	}

	@Test void d05_beanTypeNameRoundTrip() throws Exception {
		var s = JavaPropsSerializer.create().addBeanTypes().addRootType().build();
		var out = s.write(new Owner());
		assertTrue(out.contains("_type=dog"), out);
		var back = JavaPropsParser.DEFAULT.read(out, Owner.class);
		assertInstanceOf(Dog.class, back.pet);
		assertEquals("rex", ((Dog)back.pet).name);
	}

	@Test void d06_rootBeanTypeNameResolvesSubclass() throws Exception {
		var s = JavaPropsSerializer.create().addBeanTypes().addRootType().build();
		var out = s.write(new Dog());
		var p = JavaPropsParser.create().beanDictionary(Dog.class).build();
		var back = p.read(out, Animal.class);
		assertInstanceOf(Dog.class, back);
	}

	@Test void d07_nullInputReadsNull() throws Exception {
		assertNull(JavaPropsParser.DEFAULT.read((String)null, Map.class));
	}

	@Test void d08_trimmedMapKeysWritten() throws Exception {
		var out = JavaPropsSerializer.create().trimStrings().build().write(Map.of(" a ", " b "));
		assertEquals("a=b\n", out);
	}

	public static class Pt {
		public int x;
		public int y;
	}

	public static class PtSwap extends ObjectSwap<Pt,Map<String,Object>> {
		@Override public Map<String,Object> swap(MarshallingSession session, Pt p) { return new LinkedHashMap<>(Map.of("x", p.x, "y", p.y)); }
		@Override public Pt unswap(MarshallingSession session, Map<String,Object> m, ClassMeta<?> hint) {
			var p = new Pt();
			p.x = Integer.parseInt(m.get("x").toString());
			p.y = Integer.parseInt(m.get("y").toString());
			return p;
		}
	}

	public static class Holder {
		@Swap(PtSwap.class) public Pt pt;
	}

	@Test void e01_mapSwapRoundTrip() throws Exception {
		var h = new Holder();
		h.pt = new Pt();
		h.pt.x = 3;
		h.pt.y = 4;
		var out = JavaPropsSerializer.DEFAULT.write(h);
		assertTrue(out.contains("pt.x=3"), out);
		var back = JavaPropsParser.DEFAULT.read(out, Holder.class);
		assertEquals(4, back.pt.y);
	}

	@Test void e02_beanMapRoot() throws Exception {
		var bm = MarshallingContext.DEFAULT.getSession().toBeanMap(new Pt());
		assertEquals("x=0\ny=0\n", JavaPropsSerializer.DEFAULT.write(bm));
	}

	@Test void e03_metaProvidersResolve() {
		var cm = MarshallingContext.DEFAULT.getClassMeta(Pt.class);
		assertNotNull(JavaPropsParser.DEFAULT.getJavaPropsClassMeta(cm));
		assertNotNull(JavaPropsSerializer.DEFAULT.getJavaPropsClassMeta(cm));
		var bpm = cm.getBeanMeta().getPropertyMeta("x");
		assertNotNull(JavaPropsParser.DEFAULT.getJavaPropsBeanPropertyMeta(bpm));
		assertNotNull(JavaPropsSerializer.DEFAULT.getJavaPropsBeanPropertyMeta(bpm));
	}

	public static class SwappedPtSwap extends ObjectSwap<SwappedPt,Map<String,Object>> {
		@Override public Map<String,Object> swap(MarshallingSession session, SwappedPt p) { return new LinkedHashMap<>(Map.of("x", p.x, "y", p.y)); }
		@Override public SwappedPt unswap(MarshallingSession session, Map<String,Object> m, ClassMeta<?> hint) {
			var p = new SwappedPt();
			p.x = Integer.parseInt(m.get("x").toString());
			p.y = Integer.parseInt(m.get("y").toString());
			return p;
		}
	}

	@Swap(SwappedPtSwap.class)
	public static class SwappedPt {
		public int x;
		public int y;
	}

	@Swap(ObjSwap.class)
	public static class ObjSwapped {
		public int n;
		public ObjSwapped(int n) { this.n = n; }
	}

	public static class ObjSwap extends ObjectSwap<ObjSwapped,Object> {
		@Override public Object swap(MarshallingSession session, ObjSwapped o) {
			if (o.n == 0)
				return null;
			if (o.n == 1)
				return "text";
			return Map.of("k", o.n);
		}
	}

	@Test void f01_rootClassLevelSwapNotPrepared() throws Exception {
		var p = JavaPropsParser.DEFAULT.read("x=1\ny=2\n", SwappedPt.class);
		assertEquals(2, p.y);
	}

	@Test void f02_unknownTypeNameKeptAsEntry() throws Exception {
		var m = JavaPropsParser.DEFAULT.read("_type=nope\nx=1\n", Map.class);
		assertEquals("nope", m.get("_type"));
	}

	@Test void f03_typeNameSameAsTarget() throws Exception {
		var p = JavaPropsParser.create().beanDictionary(Dog.class).build();
		var d = p.read("_type=dog\nname=fido\n", Dog.class);
		assertEquals("fido", d.name);
	}

	@Test void f04_trimStringsWithIndexSegment() throws Exception {
		var p = JavaPropsParser.create().trimStrings().build();
		var m = p.read("l[0]= x \n", Map.class);
		assertEquals(List.of("x"), m.get("l"));
	}

	@Test void f06_swapToObject() throws Exception {
		var out = JavaPropsSerializer.DEFAULT.write(List.of(new ObjSwapped(0), new ObjSwapped(1), new ObjSwapped(2)));
		assertTrue(out.contains("[1]=text"), out);
		assertTrue(out.contains("[2].k=2"), out);
	}

	public static class CharAndUri {
		public char c = 'x';
		@Uri public String u = "/a/b";
	}

	@Test void f07_nonZeroCharAndUriProperty() throws Exception {
		var out = JavaPropsSerializer.DEFAULT.write(new CharAndUri());
		assertTrue(out.contains("c=x"), out);
		assertTrue(out.contains("u=/a/b"), out);
	}

	@Test
	void f08_closeFailureAfterReadFailure() {
		var r = new Reader() {
			@Override public int read(char[] b, int o, int l) throws IOException { throw new IOException("read"); }
			@Override public void close() throws IOException { throw new IOException("close"); }
		};
		assertThrows(ParseException.class, () -> JavaPropsParser.DEFAULT.read(r, Map.class));
	}

	@Test void f09_nullReaderReadsNull() throws Exception {
		assertNull(JavaPropsParser.DEFAULT.read((Reader)null, Map.class));
	}

	@Marshalled(typeName="pt2")
	public static class Pt2 {
		public int x = 5;
	}

	@Marshalled(typeName="kennel")
	public static class Kennel implements Animal {
		public Object child = new Pt2();
		public Pt pt = new Pt();
		public List<Pt> pts = new ArrayList<>(List.of(new Pt()));
	}

	@Test void f10_subtypeWithBeanChildrenReadAsInterface() throws Exception {
		var out = JavaPropsSerializer.create().addBeanTypes().addRootType().build().write(new Kennel());
		var back = JavaPropsParser.create().beanDictionary(Kennel.class, Pt2.class).build().read(out, Animal.class);
		assertInstanceOf(Kennel.class, back);
		assertSize(1, ((Kennel)back).pts);
		assertInstanceOf(Pt2.class, ((Kennel)back).child);
	}

	public static class HasMember {
		public Member m;
		public class Member {
			int v;
			public Member(String s) { v = Integer.parseInt(s); }
			@Override public String toString() { return String.valueOf(v); }
		}
	}

	@Test void f11_memberClassFromStringNeedsEnclosingBean() throws Exception {
		var b = JavaPropsParser.DEFAULT.read("m=7\n", HasMember.class);
		assertEquals("7", b.m.toString());
	}
}
