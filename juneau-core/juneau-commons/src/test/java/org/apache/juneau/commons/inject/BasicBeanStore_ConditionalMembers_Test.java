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
package org.apache.juneau.commons.inject;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.*;

/**
 * Tests that {@code @ConditionalOnClass} on {@code @Bean} fields and methods resolves classes through the declaring class's loader.
 */
class BasicBeanStore_ConditionalMembers_Test {

	public record Item(String value) {}

	@Configuration
	public static class A01_Config {
		public A01_Config() { /* intentionally empty */ }

		@Bean(name = "viaMethod")
		@ConditionalOnClass("org.apache.juneau.commons.inject.BasicBeanStore")
		public Item viaMethod() { return new Item("method"); }

		@Bean(name = "viaField")
		@ConditionalOnClass("org.apache.juneau.commons.inject.BasicBeanStore")
		public Item viaField = new Item("field");

		@Bean(name = "missing")
		@ConditionalOnClass("org.apache.juneau.commons.inject.DoesNotExist")
		public Item missing() { return new Item("missing"); }
	}

	@Test void a01_conditionalOnClassOnMembers() {
		var store = new BasicBeanStore(null);
		store.registerConfiguration(A01_Config.class);
		assertTrue(store.getBean(Item.class, "viaMethod").isPresent());
		assertTrue(store.getBean(Item.class, "viaField").isPresent());
		assertFalse(store.getBean(Item.class, "missing").isPresent());
	}
}
