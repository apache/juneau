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
package org.apache.juneau.console.views;

import static org.apache.juneau.bct.BctAssertions.*;
import static org.junit.jupiter.api.Assertions.*;

import org.apache.juneau.*;
import org.apache.juneau.console.views.TableSpec.*;
import org.junit.jupiter.api.*;

class FilterPreset_Test extends TestBase {

	@Test void a01_minimal() {
		var p = FilterPreset.create("open").label("Open orders").toMap();
		assertBean(p, "id,label", "open,Open orders");
		assertFalse(p.containsKey("filter"));
		assertFalse(p.containsKey("sort"));
		assertFalse(p.containsKey("view"));
		assertFalse(p.containsKey("revision"));
	}

	@Test void a02_full() {
		var p = FilterPreset.create("late").label("Late")
			.search("urgent")
			.filter("status", "placed")
			.sort("shipDate", Sort.DESC).sort("id", Sort.ASC)
			.option("onlyMine", true)
			.visibleColumns("id", "status")
			.revision(3)
			.toMap();
		assertBean(p, "revision,filter{search,columns,options}", "3,{urgent,{status=placed},{onlyMine=true}}");
		assertBean(p, "sort{length,0{column,dir},1{column,dir}}", "{2,{shipDate,desc},{id,asc}}");
		assertBean(p, "view{visible,order}", "{[id,status],[id,status]}");
	}

	@Test void a03_idMustBeSimple() {
		assertThrows(IllegalArgumentException.class, () -> FilterPreset.create("has space"));
		assertThrows(IllegalArgumentException.class, () -> FilterPreset.create(""));
		assertThrows(IllegalArgumentException.class, () -> FilterPreset.create(null));
		assertThrows(IllegalArgumentException.class, () -> FilterPreset.create("@preset/x"));
		assertThrows(IllegalArgumentException.class, () -> FilterPreset.create("Upper"));
	}

	@Test void a04_labelRequired() {
		var noLabel = FilterPreset.create("x");
		assertThrows(IllegalStateException.class, noLabel::toMap);
		var blankLabel = FilterPreset.create("x");
		assertThrows(IllegalArgumentException.class, () -> blankLabel.label(" "));
	}

	@Test void a05_argumentChecks() {
		var p = FilterPreset.create("x");
		assertThrows(IllegalArgumentException.class, () -> p.filter("", "a"));
		assertThrows(IllegalArgumentException.class, () -> p.filter("c", ""));
		assertThrows(IllegalArgumentException.class, () -> p.sort("c", null));
		assertThrows(IllegalArgumentException.class, () -> p.option("", 1));
		assertThrows(IllegalArgumentException.class, () -> p.option("o", null));
		assertThrows(IllegalArgumentException.class, () -> p.revision(0));
		assertEquals("x", p.id());
	}
}
