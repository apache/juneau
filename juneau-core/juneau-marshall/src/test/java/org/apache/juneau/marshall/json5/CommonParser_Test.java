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
package org.apache.juneau.marshall.json5;

import static org.apache.juneau.BasicTestUtils.*;
import static org.apache.juneau.bct.BctAssertions.*;
import static org.junit.jupiter.api.Assertions.*;

import java.util.*;

import org.apache.juneau.*;
import org.apache.juneau.marshall.*;
import org.apache.juneau.marshall.collections.*;
import org.apache.juneau.marshall.parser.*;
import org.junit.jupiter.api.*;

@SuppressWarnings({
	"rawtypes", // Raw types necessary for test bean handling
	"serial" // Serialization not relevant
})
class CommonParser_Test extends TestBase {

	//====================================================================================================
	// testFromSerializer
	//====================================================================================================
	@Test void a01_fromSerializer() throws Exception {
		var p = Json5Parser.create().beanDictionary(A1.class).build();

		var m = (Map)p.read("{a:1}", Object.class);
		assertEquals(1, m.get("a"));
		m = (Map)p.read("{a:1,b:\"foo bar\"}", Object.class);
		assertBean(m, "a,b", "1,foo bar");
		m = (Map)p.read("{a:1,b:\"foo bar\",c:false}", Object.class);
		assertBean(m, "a,c", "1,false");
		m = (Map)p.read(" { a : 1 , b : 'foo' , c : false } ", Object.class);
		assertBean(m, "a,b,c", "1,foo,false");

		m = (Map)p.read("{x:\"org.apache.juneau.marshall.test.Person\",addresses:[{x:\"org.apache.juneau.marshall.test.Address\",city:\"city A\",state:\"state A\",street:\"street A\",zip:12345}]}", Object.class);
		assertEquals("org.apache.juneau.marshall.test.Person", m.get("x"));
		var l = (List)m.get("addresses");
		assertNotNull(l);
		m = (Map)l.get(0);
		assertNotNull(m);
		assertBean(m, "x,city,state,street,zip", "org.apache.juneau.marshall.test.Address,city A,state A,street A,12345");

		MarshalledList jl = (MarshalledList)p.read("[{attribute:'value'},{attribute:'value'}]", Object.class);
		assertEquals("value", jl.getMap(0).getString("attribute"));
		assertEquals("value", jl.getMap(1).getString("attribute"));

		// Verify that all the following return null.
		assertNull(p.read((CharSequence)null, Object.class));
		assertNull(p.read("", Object.class));
		assertNull(p.read("   ", Object.class));
		assertNull(p.read("   \t", Object.class));
		assertNull(p.read("   /*foo*/", Object.class));
		assertNull(p.read("   /*foo*/   ", Object.class));
		assertNull(p.read("   //foo   ", Object.class));

		jl = (MarshalledList)p.read("[{attribute:'value'},{attribute:'value'}]", Object.class);
		assertEquals("value", jl.getMap(0).getString("attribute"));
		assertEquals("value", jl.getMap(1).getString("attribute"));

		var b = new A1();
		var tl = new A2();
		tl.add(new A3("name0","value0"));
		tl.add(new A3("name1","value1"));
		b.list = tl;
		var json = Json5Serializer.create().addBeanTypes().addRootType().beanDictionary(A1.class).build().write(b);
		b = (A1)p.read(json, Object.class);
		assertEquals("value1", b.list.get(1).value);

		json = Json5Serializer.DEFAULT.write(b);
		b = p.read(json, A1.class);
		assertEquals("value1", b.list.get(1).value);
	}

	@Marshalled(typeName="A1")
	public static class A1 {
		public A2 list;
	}

	public static class A2 extends LinkedList<A3> {
	}

	public static class A3 {
		public String name, value;
		public A3(){}
		public A3(String name, String value) {
			this.name = name;
			this.value = value;
		}
	}

	//====================================================================================================
	// Correct handling of unknown properties.
	//====================================================================================================
	@Test void a02_correctHandlingOfUnknownProperties() throws Exception {
		var p = Json5Parser.create().ignoreUnknownBeanProperties().build();
		var in = "{a:1,unknown:3,b:2}";
		var b = p.read(in, B.class);
		assertEquals(1, b.a);
		assertEquals(2, b.b);
		assertThrows(ParseException.class, ()->Json5Parser.DEFAULT.read(in, B.class));
	}

	public static class B {
		public int a, b;
	}

	//====================================================================================================
	// Writing to Collection properties with no setters.
	//====================================================================================================
	@Test void a03_collectionPropertiesWithNoSetters() throws Exception {
		var p = Json5Parser.DEFAULT;
		var json = "{ints:[1,2,3],beans:[{a:1,b:2}]}";
		var t = p.read(json, C.class);
		assertSize(3, t.getInts());
		assertEquals(2, t.getBeans().get(0).b);
	}

	public static class C {
		private Collection<Integer> ints = new LinkedList<>();
		public Collection<Integer> getInts() { return ints; }

		private List<B> beans = new LinkedList<>();
		public List<B> getBeans() { return beans; }
	}

	//====================================================================================================
	// Parser listeners.
	//====================================================================================================
	@Test void a04_parserListeners() throws Exception {
		var p = Json5Parser.create().ignoreUnknownBeanProperties().listener(MyParserListener.class).build();
		var json = "{a:1,unknownProperty:\"/foo\",b:2}";
		p.read(json, B.class);
		assertSize(1, MyParserListener.events);
		assertEquals("unknownProperty, line 1, column 5", MyParserListener.events.get(0));
	}

	@Test void a05_longStringConcatenationBoundedByParseDepth() {
		var sb = new StringBuilder("{a:'x'");
		for (var i = 0; i < 2000; i++)
			sb.append("+'x'");
		sb.append("}");
		var json = sb.toString();
		assertThrowsWithMessage(ParseException.class, "Maximum parse depth exceeded", () -> Json5Parser.DEFAULT.read(json, Map.class, String.class, Object.class));
	}

	@Test void a06_shortStringConcatenationStillParses() throws Exception {
		var m = (Map<String,Object>) Json5Parser.DEFAULT.read("{a:'x'+'y'+'z'}", Map.class, String.class, Object.class);
		assertEquals("xyz", m.get("a"));
	}

	public static class MyParserListener extends ParserListener {
		static final List<String> events = new LinkedList<>();

		@Override /* ParserListener */
		public <T> void onUnknownBeanProperty(ParserSession session, String propertyName, Class<T> beanClass, T bean) {
			events.add(propertyName + ", " + session.getPosition());
		}
	}
}
