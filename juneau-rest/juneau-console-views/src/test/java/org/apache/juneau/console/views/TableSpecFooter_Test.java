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

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;

import org.apache.juneau.*;
import org.apache.juneau.commons.beanquery.*;
import org.apache.juneau.console.datatables.*;
import org.apache.juneau.console.views.TableSpec.*;
import org.apache.juneau.marshall.marshaller.*;
import org.junit.jupiter.api.*;

/** Footer totals on {@link TableSpec} and {@link Column}: the card body, the catalog and the {@link TableSpec#validate()} rules. */
class TableSpecFooter_Test extends TestBase {

	private static TableSpec base(Column...cols) {
		return TableSpec.create("orders").dataUrl("/orders/query").dataMode(DataMode.CLIENT).columns(cols);
	}

	private static Column qty() { return Column.create("qty").searchType(SearchType.NUMERIC).aggregate(Aggregate.SUM); }

	private static String message(TableSpec t) {
		return assertThrows(IllegalStateException.class, t::validate).getMessage();
	}

	@Test void a01_noAggregateEmitsNoFooter() {
		var b = base(Column.create("id")).toCardBody();
		assertFalse(b.containsKey("footer"));
		assertFalse(base(Column.create("id")).hasFooter());
	}

	@Test void a02_footerDefaults() {
		var b = base(Column.create("id"), qty()).toCardBody();
		var f = (Map<?,?>)b.get("footer");
		assertEquals("Total", f.get("label"));
		assertEquals("filtered", f.get("scope"));
		assertEquals(100_000, f.get("maxRows"));
	}

	@Test void a03_footerSettingsTravel() {
		var f = (Map<?,?>)base(qty()).footerLabel("Sum").footerScope(FooterScope.BOTH).aggregateMaxRows(500).toCardBody().get("footer");
		assertEquals("Sum", f.get("label"));
		assertEquals("both", f.get("scope"));
		assertEquals(500, f.get("maxRows"));
	}

	@Test void a04_columnCatalogCarriesAggregate() {
		var cols = (List<?>)base(Column.create("id"), qty().aggregateFormat("integer")).toCardBody().get("columns");
		var first = (Map<?,?>)cols.get(0);
		var second = (Map<?,?>)cols.get(1);
		assertFalse(first.containsKey("aggregate"));
		assertEquals("sum", second.get("aggregate"));
		assertEquals("integer", second.get("aggregateFormat"));
	}

	@Test void a05_wireTokens() {
		assertEquals(Aggregate.AVG, Aggregate.fromWire("avg"));
		assertEquals("count", Aggregate.COUNT.wire());
		assertThrows(IllegalArgumentException.class, () -> Aggregate.fromWire("median"));
		assertEquals("page", FooterScope.PAGE.wire());
	}

	@Test void b01_validFooterPasses() {
		assertDoesNotThrow(() -> base(qty(),
			Column.create("placed").searchType(SearchType.TIMESTAMP).aggregate(Aggregate.MAX),
			Column.create("ver").searchType(SearchType.VERSION).aggregate(Aggregate.MIN),
			Column.create("name").aggregate(Aggregate.COUNT)).validate());
	}

	@Test void b02_sumNeedsNumeric() {
		assertTrue(message(base(Column.create("name").searchType(SearchType.TEXT).aggregate(Aggregate.SUM))).contains("numeric"));
		assertTrue(message(base(Column.create("name").aggregate(Aggregate.AVG))).contains("numeric"));
	}

	@Test void b03_minMaxNeedOrdered() {
		assertTrue(message(base(Column.create("name").searchType(SearchType.TEXT).aggregate(Aggregate.MIN))).contains("timestamp"));
	}

	@Test void b04_blankLabelRejected() {
		assertTrue(message(base(qty()).footerLabel(" ")).contains("footerLabel"));
	}

	@Test void b05_maxRowsBelowOneRejected() {
		assertTrue(message(base(qty()).aggregateMaxRows(0)).contains("aggregateMaxRows"));
	}

	@Test void b06_serverModeNeedsRowId() {
		var server = base(qty()).dataMode(DataMode.SERVER).operators(SearchOperatorSet.standard());
		assertTrue(message(server).contains("rowIdField"));
		assertDoesNotThrow(() -> base(qty()).dataMode(DataMode.SERVER).operators(SearchOperatorSet.standard()).rowIdField("id").validate());
	}

	@Test void c01_engineAllowsDeclaredTotalsOnly() {
		var engine = base(Column.create("id"), qty()).rowIdField("id").aggregateEngine().build();
		var req = Json5.to("{draw:1,columns:[{data:'qty'}],juneau:{aggregates:[{column:'id',fn:'sum'}]}}", DataTablesRequest.class);
		assertThrows(BeanQuerySyntaxException.class, () -> engine.requested(req));
	}
}
