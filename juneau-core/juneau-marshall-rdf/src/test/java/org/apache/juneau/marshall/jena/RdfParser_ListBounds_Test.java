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
package org.apache.juneau.marshall.jena;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;

import org.apache.jena.rdf.model.*;
import org.apache.jena.vocabulary.*;
import org.apache.juneau.marshall.parser.*;
import org.junit.jupiter.api.*;

/**
 * Tests that RDF list reading terminates on lists whose tail refers back to an earlier node.
 */
class RdfParser_ListBounds_Test {

	private static RDFList cyclic(Model m, int size) {
		var nodes = new ArrayList<Resource>();
		for (var i = 0; i < size; i++)
			nodes.add(m.createResource());
		for (var i = 0; i < size; i++) {
			nodes.get(i).addProperty(RDF.first, "v" + i);
			nodes.get(i).addProperty(RDF.rest, nodes.get((i + 1) % size));
		}
		return nodes.get(0).as(RDFList.class);
	}

	private static RDFList linear(Model m, int size) {
		return m.createList(java.util.stream.IntStream.range(0, size).mapToObj(i -> m.createLiteral("v" + i)).iterator());
	}

	@Test void a01_readerSession_cyclicList_rejected() {
		var session = RdfParser.create().ntriple().build().getSession();
		var list = cyclic(ModelFactory.createDefaultModel(), 3);
		var cm = session.getClassMeta(List.class, String.class);
		assertThrows(ParseException.class, () -> session.readIntoCollection(list, new ArrayList<String>(), cm, null));
	}

	@Test void a02_readerSession_linearList_reads() throws Exception {
		var session = RdfParser.create().ntriple().build().getSession();
		var list = linear(ModelFactory.createDefaultModel(), 3);
		var cm = session.getClassMeta(List.class, String.class);
		assertEquals(3, session.readIntoCollection(list, new ArrayList<String>(), cm, null).size());
	}

	@Test void a03_streamSession_cyclicList_rejected() {
		var session = RdfStreamParserSession.create(RdfStreamParser.create().language(Constants.LANG_RDFTHRIFT).build()).build();
		var list = cyclic(ModelFactory.createDefaultModel(), 3);
		var cm = session.getClassMeta(List.class, String.class);
		assertThrows(ParseException.class, () -> session.readIntoCollection(list, new ArrayList<String>(), cm, null));
	}

	@Test void a04_streamSession_linearList_reads() throws Exception {
		var session = RdfStreamParserSession.create(RdfStreamParser.create().language(Constants.LANG_RDFTHRIFT).build()).build();
		var list = linear(ModelFactory.createDefaultModel(), 3);
		var cm = session.getClassMeta(List.class, String.class);
		assertEquals(3, session.readIntoCollection(list, new ArrayList<String>(), cm, null).size());
	}
}
