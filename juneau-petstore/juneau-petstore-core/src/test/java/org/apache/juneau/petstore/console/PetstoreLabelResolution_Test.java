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
package org.apache.juneau.petstore.console;

import static org.apache.juneau.console.views.ConsoleDsl.*;
import static org.junit.jupiter.api.Assertions.*;

import java.util.*;
import java.util.function.*;

import org.apache.juneau.*;
import org.apache.juneau.console.views.*;
import org.apache.juneau.marshall.cp.*;
import org.apache.juneau.petstore.console.pages.*;
import org.junit.jupiter.api.*;

/** Every label-bearing Petstore table resolves all of its convention keys in each bundle. */
class PetstoreLabelResolution_Test extends TestBase {

	private static final List<String> ROLES = List.of("manager", "admin", "writer");

	private static Map<String,TableSpec> tables(Labels labels) {
		var m = new LinkedHashMap<String,TableSpec>();
		m.put("contacts", ContactsPageBuilders.contactsTable(ROLES, labels));
		m.put("accounts", AccountsPageBuilders.accountsTable(ROLES, labels));
		m.put("activities", ActivitiesPageBuilders.activitiesTable(ROLES, labels));
		m.put("deals", DealsPageBuilders.dealsTable(ROLES, labels));
		m.put("lines", DealsPageBuilders.linesTable(ROLES, labels));
		return m;
	}

	private static void assertResolved(Locale locale) {
		var labels = Labels.of(Messages.of(PetstoreConsoleResource.class).forLocale(locale));
		tables(labels).forEach((name, t) -> {
			t.validate();
			assertEquals(List.of(), t.unresolvedLabelKeys(), name + " in " + locale);
		});
	}

	@Test void a01_noUnresolvedKeys_en() {
		assertResolved(Locale.ROOT);
	}

	@Test void a02_noUnresolvedKeys_fr() {
		assertResolved(Locale.FRENCH);
	}

	@Test void a03_detectsBadId() {
		var labels = Labels.root();
		var t = tableSpec("probe").labels(labels, "petstore.contacts").columns(column("nopeId"));
		assertEquals(List.of("petstore.contacts.col.nopeId"), t.unresolvedLabelKeys());
	}
}
