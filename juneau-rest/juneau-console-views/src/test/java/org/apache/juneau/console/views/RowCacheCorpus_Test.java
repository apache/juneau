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

import static java.nio.charset.StandardCharsets.*;
import static org.junit.jupiter.api.Assertions.*;

import java.io.*;
import java.util.*;

import org.apache.juneau.*;
import org.apache.juneau.commons.beanquery.*;
import org.apache.juneau.console.datatables.*;
import org.apache.juneau.console.datatables.DataTablesRequest.Column;
import org.apache.juneau.console.datatables.DataTablesRequest.Order;
import org.apache.juneau.console.datatables.DataTablesRequest.Search;
import org.apache.juneau.console.datatables.adapter.*;
import org.apache.juneau.marshall.marshaller.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.function.*;

/**
 * Pins the expected answers of the shared {@code rowcache-corpus.json} against the server-side in-memory engine
 * ({@link DataTablesQuery} over {@link InMemoryBeanQueryContext}).  {@code RowCache_Query_Test} runs the SAME corpus
 * through the browser engine in {@code juneau-rowcache.js}; a case that passes here and fails there names the exact
 * divergence between a cached table and its server-mode fallback.  Cases marked {@code fallback} are requests the
 * browser engine must decline (so the server answers them), and the server must reject them too.
 */
@SuppressWarnings({
	"unchecked" // The corpus is untyped parsed JSON.
})
class RowCacheCorpus_Test extends TestBase {

	@Test void a01_everyCaseMatchesTheServerEngine() {
		var corpus = loadCorpus();
		assertAll(((List<Map<?,?>>) corpus.get("cases")).stream().map(kase -> (Executable) () -> runCase(corpus, kase)));
	}

	@Test void a02_corpusHasCasesForEverySearchType() {
		var corpus = loadCorpus();
		var types = new TreeSet<String>();
		for (var c : (List<Map<?,?>>) corpus.get("columns"))
			types.add((String) c.get("type"));
		assertEquals(new TreeSet<>(List.of("ID", "TEXT", "NUMERIC", "VERSION", "TIMESTAMP", "ENUM", "BOOLEAN")), types);
	}

	private static void runCase(Map<?,?> corpus, Map<?,?> kase) {
		var id = (String) kase.get("id");
		var req = (Map<?,?>) kase.get("request");
		var ctx = context(corpus);
		var rows = (List<Map<String,Object>>) corpus.get("rows");
		var request = toRequest(corpus, req);
		try (var session = ctx.getSession(rows)) {
			if (Boolean.TRUE.equals(kase.get("fallback"))) {
				assertThrows(BeanQuerySyntaxException.class, () -> DataTablesQuery.run(request, session), id);
				return;
			}
			var result = DataTablesQuery.run(request, session);
			var rowId = (String) corpus.get("rowIdField");
			var ids = new ArrayList<String>();
			for (var r : result.getData())
				ids.add((String) ((Map<?,?>) r).get(rowId));
			assertEquals(kase.get("ids"), ids, id);
			assertEquals(((Number) kase.get("filtered")).longValue(), result.getRecordsFiltered(), id + " recordsFiltered");
			assertEquals(rows.size(), result.getRecordsTotal(), id + " recordsTotal");
		}
	}

	private static InMemoryBeanQueryContext<Map<String,Object>> context(Map<?,?> corpus) {
		var b = InMemoryBeanQueryContext.<Map<String,Object>>create();
		for (var c : (List<Map<?,?>>) corpus.get("columns"))
			b.column((String) c.get("key"), SearchType.valueOf((String) c.get("type")));
		return b.build();
	}

	/** Expands a case's request shorthand into a full DataTables request; the Node runner applies the same expansion. */
	private static DataTablesRequest toRequest(Map<?,?> corpus, Map<?,?> req) {
		var keys = new ArrayList<String>();
		for (var c : (List<Map<?,?>>) corpus.get("columns"))
			keys.add((String) c.get("key"));
		var colSearch = req.get("columns") == null ? Map.<String,String>of() : (Map<String,String>) req.get("columns");
		for (var k : colSearch.keySet())
			if (! keys.contains(k))
				keys.add(k);
		var notOrderable = req.get("notOrderable") == null ? List.<String>of() : (List<String>) req.get("notOrderable");
		var columns = new ArrayList<Column>();
		for (var k : keys) {
			var col = new Column().setData(k).setOrderable(! notOrderable.contains(k));
			if (colSearch.containsKey(k))
				col.setSearch(new Search().setValue(colSearch.get(k)));
			columns.add(col);
		}
		var order = new ArrayList<Order>();
		if (req.get("order") != null) {
			for (var o : (List<List<String>>) req.get("order"))
				order.add(new Order().setColumn(keys.indexOf(o.get(0))).setDir(o.get(1)));
		}
		var r = new DataTablesRequest().setColumns(columns).setOrder(order);
		if (req.get("global") != null)
			r.setSearch(new Search().setValue((String) req.get("global")));
		if (req.get("start") != null)
			r.setStart(((Number) req.get("start")).intValue());
		r.setLength(req.get("length") == null ? -1 : ((Number) req.get("length")).intValue());
		return r;
	}

	private static Map<?,?> loadCorpus() {
		try (var in = RowCacheCorpus_Test.class.getResourceAsStream("rowcache-corpus.json")) {
			assertNotNull(in, "rowcache-corpus.json");
			return Json.to(new String(in.readAllBytes(), UTF_8), Map.class);
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}
}
