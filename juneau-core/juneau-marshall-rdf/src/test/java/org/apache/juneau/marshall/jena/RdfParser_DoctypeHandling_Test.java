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

import org.apache.juneau.marshall.parser.*;
import org.junit.jupiter.api.*;

/**
 * Document type declaration handling for the RDF/XML text and stream parsers.
 */
class RdfParser_DoctypeHandling_Test {

	private static final String OTHER = "http://other.example/doc.dtd";

	private static final String BODY = "<rdf:RDF xmlns:rdf=\"http://www.w3.org/1999/02/22-rdf-syntax-ns#\" xmlns:e=\"http://example.com/\">"
		+ "<rdf:Description rdf:about=\"http://example.com/a\"><e:name>x</e:name></rdf:Description></rdf:RDF>";

	private static String doc(String subset) {
		return "<?xml version=\"1.0\"?><!DOCTYPE rdf:RDF [" + subset + "]>" + BODY;
	}

	private static void assertRejectedByBoth(String in) {
		var parser = RdfParser.create().xml().build();
		assertThrows(ParseException.class, () -> parser.read(in, Object.class));
		var streamParser = RdfStreamParser.create().language("RDF/XML").build();
		assertThrows(ParseException.class, () -> streamParser.read(in, Object.class));
	}

	@Test void a01_parameterEntityDeclaringExternalEntity_rejected() {
		assertRejectedByBoth(doc("<!ENTITY % a '<!ENTITY b SYSTEM \"" + OTHER + "\">'> %a;"));
		assertRejectedByBoth(doc("<!ENTITY % a \"<!ENTITY b PUBLIC 'p' '" + OTHER + "'>\"> %a;"));
	}

	@Test void a02_parameterEntityWithCharacterReferences_rejected() {
		assertRejectedByBoth(doc("<!ENTITY % a '&#60;!ENTITY b SYSTEM \"" + OTHER + "\">'> %a;"));
		assertRejectedByBoth(doc("<!ENTITY % a '&#x3C;!ENTITY b SYSTEM \"" + OTHER + "\">'> %a;"));
	}

	@Test void a03_directExternalDeclarations_rejectedByBoth() {
		assertRejectedByBoth("<!DOCTYPE rdf:RDF SYSTEM \"" + OTHER + "\">" + BODY);
		assertRejectedByBoth(doc("<!ENTITY b SYSTEM \"" + OTHER + "\">"));
	}

	@Test void a04_internalDeclarations_accepted() {
		assertFalse(RdfParserSession.hasExternalDoctype(doc("<!ENTITY a 'v'>")));
		assertFalse(RdfParserSession.hasExternalDoctype(doc("<!ENTITY % a '<!ENTITY b \"v\">'> %a;")));
		assertFalse(RdfParserSession.hasExternalDoctype(doc("<!ENTITY % a 'text &#38; more &#zz; &#99999999;'> %a;")));
		assertFalse(RdfParserSession.hasExternalDoctype(doc("<!ENTITY a '<!ENTITY b SYSTEM \"" + OTHER + "\">'>")));
	}

	@Test void a05_internalEntity_parsedByBoth() throws Exception {
		var in = doc("<!ENTITY % a '<!ENTITY b \"v\">'> %a;");
		assertNotNull(RdfParser.create().xml().build().read(in, Object.class));
		assertNotNull(RdfStreamParser.create().language("RDF/XML").build().read(in, Object.class));
	}
}
