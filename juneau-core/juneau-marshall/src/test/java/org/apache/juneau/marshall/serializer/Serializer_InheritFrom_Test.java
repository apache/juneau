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
package org.apache.juneau.marshall.serializer;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;

import org.apache.juneau.*;
import org.apache.juneau.marshall.*;
import org.apache.juneau.marshall.json.*;
import org.apache.juneau.marshall.json5.*;
import org.apache.juneau.marshall.swap.spi.*;
import org.junit.jupiter.api.*;

class Serializer_InheritFrom_Test {

	public static class Wrapped {
		public String v = "q";
	}

	public static class WrappedSwap extends ObjectSwap<Wrapped,String> {
		@Override
		public String swap(MarshallingSession session, Wrapped o) {
			return "SW:" + o.v;
		}
	}

	public static class Bean {
		public String a = "x";
		public String n = null;
		public String t = " t ";
	}

	@Test void a01_copiesSerializerFlags() {
		var from = Json5Serializer.create()
			.addBeanTypes().addRootType().keepNullProperties().nonDefault().sortCollections().sortMaps()
			.trimEmptyCollections().trimEmptyMaps().trimStrings()
			.uriResolution(UriResolution.ABSOLUTE).uriRelativity(UriRelativity.PATH_INFO)
			.build();
		Serializer s = Json5Serializer.create().inheritFrom(from).build();
		assertTrue(s.isAddBeanTypes());
		assertTrue(s.isAddRootType());
		assertTrue(s.isKeepNullProperties());
		assertTrue(s.isNonDefault());
		assertTrue(s.isSortCollections());
		assertTrue(s.isSortMaps());
		assertTrue(s.isTrimEmptyCollections());
		assertTrue(s.isTrimEmptyMaps());
		assertTrue(s.isTrimStrings());
		assertEquals(UriResolution.ABSOLUTE, s.getUriResolution());
		assertEquals(UriRelativity.PATH_INFO, s.getUriRelativity());
		assertSame(from.getUriContext(), s.getUriContext());
	}

	@Test void a02_copiesDefaultsToo() {
		Serializer s = Json5Serializer.create().addBeanTypes().keepNullProperties().inheritFrom(Json5Serializer.DEFAULT).build();
		assertFalse(s.isAddBeanTypes());
		assertFalse(s.isKeepNullProperties());
	}

	@Test void a03_copiesTraversalSettings() {
		var from = Json5Serializer.create().maxDepth(7).initialDepth(2).ignoreRecursions().build();
		var s = Json5Serializer.create().inheritFrom(from).build();
		assertEquals(7, s.getMaxDepth());
		assertEquals(2, s.getInitialDepth());
		assertTrue(s.isIgnoreRecursions());
	}

	@Test void a04_copiesDetectRecursions() {
		var m = new LinkedHashMap<String,Object>();
		m.put("self", m);
		var s = Json5Serializer.create().inheritFrom(Json5Serializer.create().detectRecursions().build()).build();
		assertThrows(SerializeException.class, () -> s.write(m));
	}

	@Test void a05_sharesMarshallingContext() throws Exception {
		var from = Json5Serializer.create().swaps(WrappedSwap.class).build();
		var s = Json5Serializer.create().inheritFrom(from).build();
		assertSame(from.getMarshallingContext(), s.getMarshallingContext());
		assertEquals("'SW:q'", s.write(new Wrapped()));
	}

	@Test void a06_appliedFlagsChangeOutput() throws Exception {
		var from = Json5Serializer.create().keepNullProperties().trimStrings().build();
		assertEquals("{a:'x',n:null,t:'t'}", Json5Serializer.create().inheritFrom(from).build().write(new Bean()));
		assertEquals("{a:'x',t:' t '}", Json5Serializer.DEFAULT.write(new Bean()));
	}

	@Test void a07_doesNotCopyMediaTypesOrFormatSettings() throws Exception {
		var from = JsonSerializer.create().produces("x/y").useWhitespace().build();
		var s = Json5Serializer.create().inheritFrom(from).build();
		assertEquals(Json5Serializer.DEFAULT.getResponseContentType(), s.getResponseContentType());
		assertEquals("{a:'x',t:' t '}", s.write(new Bean()));
	}

	@Test void a08_nullRejected() {
		var b = Json5Serializer.create();
		var e = assertThrows(IllegalArgumentException.class, () -> b.inheritFrom(null));
		assertEquals("Argument 'from' cannot be null.", e.getMessage());
	}
}
