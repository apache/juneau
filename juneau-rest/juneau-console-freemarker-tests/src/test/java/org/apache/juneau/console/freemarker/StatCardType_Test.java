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
package org.apache.juneau.console.freemarker;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;

import org.apache.juneau.*;
import org.apache.juneau.console.*;
import org.junit.jupiter.api.*;

class StatCardType_Test extends TestBase {

	private static final CardTypeRegistry REG = CardTypeRegistry.standard();

	private static CardSource src(String body) {
		return CardSource.create("stat", "st").body(body).build();
	}

	private static String msg(String body) {
		var s = src(body);
		return assertThrows(IllegalArgumentException.class, () -> REG.toCard(s)).getMessage();
	}

	@Test void a01_type() {
		assertEquals("stat", new StatCardType().type());
	}

	@Test void a02_registeredAndReserved() {
		assertTrue(REG.isRegistered("stat"));
		assertTrue(CardTypeRegistry.RESERVED.contains("stat"));
	}

	@Test void a03_customHandlerCannotClaimStat() {
		var b = REG.copy();
		var imposter = new CardTypeHandler() {
			@Override public String type() { return "stat"; }
			@Override public org.apache.juneau.marshall.collections.JsonMap toFragment(CardSource s) { return new org.apache.juneau.marshall.collections.JsonMap(); }
		};
		var e = assertThrows(IllegalArgumentException.class, () -> b.add(imposter));
		assertTrue(e.getMessage().startsWith("Card type 'stat' is reserved"), e.getMessage());
	}

	@Test void a04_toCard_keepsBody() {
		var card = REG.toCard(src("{series:[1,2,3], polarity:'higher', prior:2}"));
		assertEquals("stat", card.get("type"));
		assertEquals(3, ((List<?>)card.get("series")).size());
		assertEquals("higher", card.get("polarity"));
	}

	@Test void a05_visibleWhenDroppedFromFragment() {
		var frag = new StatCardType().toFragment(src("{value:4, visibleWhen:'x'}"));
		assertFalse(frag.containsKey("visibleWhen"));
		assertEquals(4, ((Number)frag.get("value")).intValue());
	}

	@Test void a06_requiresJsonBody() {
		assertTrue(msg("plain").contains("E-79: type='stat' requires a JSON5 body."));
	}

	@Test void a07_badPolarity() {
		var m = msg("{series:[1,2], polarity:'sideways'}");
		assertTrue(m.contains("E-79: type='stat': "), m);
		assertTrue(m.contains("polarity"), m);
	}

	@Test void a08_noData() {
		assertTrue(msg("{polarity:'higher'}").contains("E-79: type='stat' needs a value, a series or a src."));
	}

	@Test void a09_srcSuppliesData() {
		var s = CardSource.create("stat", "st").src("/x/s").body("{polarity:'higher'}").build();
		assertEquals("higher", REG.toCard(s).get("polarity"));
	}

	@Test void a10_serviceLoaderDiscovery() {
		var found = false;
		for (var h : ServiceLoader.load(CardTypeHandler.class))
			found |= h instanceof StatCardType;
		assertTrue(found);
	}
}
