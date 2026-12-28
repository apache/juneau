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

import static org.apache.juneau.console.freemarker.FreemarkerDsl.*;
import static org.junit.jupiter.api.Assertions.*;

import java.lang.reflect.*;
import java.util.*;

import org.apache.juneau.*;
import org.apache.juneau.bean.html5.*;
import org.apache.juneau.commons.utils.*;
import org.apache.juneau.console.views.*;
import org.junit.jupiter.api.*;

/** The {@link FreemarkerDsl} facade. */
class FreemarkerDsl_Test extends TestBase {

	private static Set<String> staticNames(Class<?> c, boolean declaredOnly) {
		var names = new HashSet<String>();
		for (var m : declaredOnly ? c.getDeclaredMethods() : c.getMethods())
			if (Modifier.isPublic(m.getModifiers()) && Modifier.isStatic(m.getModifiers()))
				names.add(m.getName());
		return names;
	}

	@Test void a01_smoke() {
		assertInstanceOf(PageSpec.class, pageSpec());
		assertInstanceOf(CardSpec.class, cardSpec("datatables", "c"));
		assertInstanceOf(SwitcherDef.class, switcherDef("s"));
		assertInstanceOf(StatDef.class, statDef("s"));
		assertInstanceOf(DashboardSpec.class, dashboardSpec("d"));
		assertInstanceOf(DataSourceDef.class, dataSourceDef("d"));
		assertInstanceOf(SearchSection.class, searchSection());
		assertInstanceOf(CardSection.class, cardSection(cardSpec("datatables", "c")));
	}

	@Test void a02_inheritsConsoleDsl() {
		assertInstanceOf(Column.class, column("a"));
		assertInstanceOf(TableSpec.class, tableSpec("t"));
	}

	@Test void a03_noCollisions() {
		var own = staticNames(FreemarkerDsl.class, true);
		assertFalse(own.isEmpty());
		for (var f : List.of(Shorts.class, HtmlBuilder.class, ConsoleDsl.class)) {
			var clash = new HashSet<>(own);
			clash.retainAll(staticNames(f, true));
			assertTrue(clash.isEmpty(), "aliases that collide with " + f.getSimpleName() + ": " + clash);
		}
	}
}
