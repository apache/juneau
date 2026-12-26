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
package org.apache.juneau.marshall.collections;

import static org.apache.juneau.commons.utils.CollectionUtils.*;
import static org.apache.juneau.commons.utils.Shorts.*;
import static org.apache.juneau.bct.BctAssertions.*;
import static org.junit.jupiter.api.Assertions.*;

import java.util.*;

import org.apache.juneau.*;
import org.apache.juneau.commons.svl.*;
import org.apache.juneau.marshall.*;
import org.junit.jupiter.api.*;

class ResolvingMarshalledMapTest extends TestBase {

	//====================================================================================================
	// test - Basic tests
	//====================================================================================================
	@Test void a01_basic() {
		var vr = VarResolver.create().defaultVars().vars(XVar.class).build();
		var m = new ResolvingMarshalledMap(vr.createSession());

		m.put("foo", "${X:a}");
		assertEquals("1", m.get("foo"));

		m.put("foo", a("${X:a}"));
		assertList(m.get("foo"), "1");

		m.put("foo", list("${X:a}"));
		assertList(m.get("foo"), "1");

		m.put("foo", m("k1","${X:a}"));
		assertBean(m, "foo{k1}", "{1}");
	}

	public static class XVar extends MapVar {
		public XVar() {
			super("X", JsonMap.of("a", 1, "b", 2, "c", 3));
		}
	}

	//====================================================================================================
	// testNulls
	//====================================================================================================
	@Test void a02_nulls() {
		var vr = VarResolver.create().defaultVars().vars(XVar.class).build();
		var m = new ResolvingMarshalledMap(vr.createSession());

		m.put("foo", null);
		assertNull(m.get("foo"));

		m.put("foo", a((String)null));
		assertList(m.get("foo"), (Object)null);

		m.put("foo", l((String)null));
		assertList(m.get("foo"), (Object)null);

		m.put("foo", m("k1",null));
		assertBean(m, "foo{k1}", "{<null>}");
	}

	//====================================================================================================
	// testNonStrings
	//====================================================================================================
	@Test void a03_nonStrings() {
		var vr = VarResolver.create().defaultVars().vars(XVar.class).build();
		var m = new ResolvingMarshalledMap(vr.createSession());

		m.put("foo", FooEnum.ONE);
		assertString("ONE", m.get("foo"));
		m.put("foo", ao(FooEnum.ONE));
		assertList(m.get("foo"), "ONE");

		m.put("foo", l(FooEnum.ONE));
		assertList(m.get("foo"), "ONE");

		m.put("foo", m(FooEnum.ONE,FooEnum.ONE));
		assertBean(m, "foo", "{ONE=ONE}");
	}

	public enum FooEnum {
		ONE
	}

	//====================================================================================================
	// testInner - Test inner maps
	//====================================================================================================
	@Test void a04_inner() {
		var vr = VarResolver.create().defaultVars().vars(XVar.class).build();
		var m = new ResolvingMarshalledMap(vr.createSession());
		var m2 = new JsonMap();
		var m3 = new JsonMap();
		m.inner(m2);
		m2.inner(m3);

		m3.put("foo", "${X:a}");
		assertEquals("1", m.get("foo"));

		m3.put("foo", a("${X:a}"));
		assertList(m.get("foo"), "1");

		m3.put("foo", l("${X:a}"));
		assertList(m.get("foo"), "1");

		m3.put("foo", m("k1","${X:a}"));
		assertBean(m, "foo{k1}", "{1}");
	}

	//====================================================================================================
	// testFluentSetters - Test fluent setter overrides
	//====================================================================================================
	@Test void a05_fluentSetters() {
		var vr = VarResolver.create().defaultVars().vars(XVar.class).build();
		var m = new ResolvingMarshalledMap(vr.createSession());

		// Test inner() returns same instance for fluent chaining
		var innerMap = new HashMap<String,Object>();
		innerMap.put("test", "${X:a}");
		assertSame(m, m.inner(innerMap));
		assertEquals("1", m.get("test"));

		// Test session() returns same instance
		MarshallingSession session = MarshallingContext.DEFAULT.getSession();
		assertSame(m, m.session(session));

		// Test append(String, Object) returns same instance
		assertSame(m, m.append("key1", "${X:b}"));
		assertEquals("2", m.get("key1"));

		// Test append(Map) returns same instance
		var appendMap = new HashMap<String,Object>();
		appendMap.put("key2", "${X:c}");
		assertSame(m, m.append(appendMap));
		assertEquals("3", m.get("key2"));

		// Test appendIf() returns same instance
		assertSame(m, m.appendIf(true, "key3", "value3"));
		assertEquals("value3", m.get("key3"));
		assertSame(m, m.appendIf(false, "key4", "value4"));
		assertNull(m.get("key4"));

		// Test filtered() returns same instance
		assertSame(m, m.filtered(x -> x != null));

		// Test keepAll() returns same instance
		assertSame(m, m.keepAll("key1", "key2"));

		// Test setBeanSession() returns same instance
		assertSame(m, m.setBeanSession(session));

		// Test modifiable() returns a new instance when unmodifiable
		assertSame(m, m.modifiable());

		// Test unmodifiable() returns same instance
		assertSame(m, m.unmodifiable());
	}

	@Test void a06_fluentChaining() {
		var vr = VarResolver.create().defaultVars().vars(XVar.class).build();
		// Test multiple fluent calls can be chained
		var m = new ResolvingMarshalledMap(vr.createSession())
			.append("key1", "${X:a}")
			.append("key2", "${X:b}")
			.appendIf(true, "key3", "${X:c}");

		assertEquals("1", m.get("key1"));
		assertEquals("2", m.get("key2"));
		assertEquals("3", m.get("key3"));
	}

	/** Returns a var reference as its value and does not allow its output to be re-resolved. */
	public static class LVar extends SimpleVar {
		public LVar() {
			super("L");
		}
		@Override
		public String resolve(VarResolverSession session, String arg) {
			return "${X:" + arg + "}";
		}
		@Override
		protected boolean allowRecurse() {
			return false;
		}
	}

	//====================================================================================================
	// Values read through an inner resolving map are resolved once.
	//====================================================================================================
	@Test void b01_innerResolvingMapNotResolvedTwice() {
		var vr = VarResolver.create().vars(XVar.class, LVar.class).build();
		var inner = new ResolvingMarshalledMap(vr.createSession());
		var m = new ResolvingMarshalledMap(vr.createSession()).inner(inner);

		inner.put("foo", "${L:a}");
		assertEquals("${X:a}", inner.get("foo"));
		assertEquals("${X:a}", m.get("foo"));

		inner.put("foo", l("${L:a}"));
		assertList(m.get("foo"), "${X:a}");

		inner.put("foo", m("k1", "${L:a}"));
		assertBean(m, "foo{k1}", "{${X:a}}");
	}

	@Test void b02_innerResolvingMapBehindPlainMap() {
		var vr = VarResolver.create().vars(XVar.class, LVar.class).build();
		var inner = new ResolvingMarshalledMap(vr.createSession());
		var middle = new JsonMap();
		middle.inner(inner);
		var m = new ResolvingMarshalledMap(vr.createSession()).inner(middle);

		inner.put("foo", "${L:a}");
		assertEquals("${X:a}", m.get("foo"));
		assertEquals("${X:a}", m.getString("foo"));

		middle.put("bar", "${X:b}");
		assertEquals("2", m.get("bar"));
	}

	@Test void b03_outerValueResolvedOnce() {
		var vr = VarResolver.create().vars(XVar.class, LVar.class).build();
		var m = new ResolvingMarshalledMap(vr.createSession()).inner(new JsonMap().append("foo", "${X:b}"));

		m.put("foo", "${L:a}");
		assertEquals("${X:a}", m.get("foo"));

		m.put("foo", null);
		assertEquals("2", m.get("foo"));
	}

	@Test void b04_plainInnerStillResolved() {
		var vr = VarResolver.create().vars(XVar.class).build();
		var m = new ResolvingMarshalledMap(vr.createSession()).inner(new JsonMap().append("foo", "${X:c}"));
		assertEquals("3", m.get("foo"));
		assertEquals("3", m.getString("foo"));
	}
}