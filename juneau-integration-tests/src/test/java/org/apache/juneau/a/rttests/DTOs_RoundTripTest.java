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
package org.apache.juneau.a.rttests;

import static org.apache.juneau.TestUtils.*;
import static org.junit.jupiter.api.Assertions.*;

import org.apache.juneau.bean.jsonschema.*;
import org.apache.juneau.marshall.avro.*;
import org.apache.juneau.marshall.jena.*;
import org.junit.jupiter.params.*;
import org.junit.jupiter.params.provider.*;

/**
 * Tests designed to serialize and parse objects to make sure we end up
 * with the same objects for all serializers and parsers.
 */
class DTOs_RoundTripTest extends RoundTripTest_Base {

	@ParameterizedTest
	@MethodSource("testers")
	void a01_jsonSchema1(RoundTrip_Tester t) throws Exception {
		// Avro field names must match [A-Za-z_][A-Za-z0-9_]*, and JsonSchema has properties named '$ref' and '$comment'.
		if (t.getSerializer() instanceof AvroSerializer)
			return;

		var x1 = JsonSchema_Test.getTest1();
		var x2 = t.roundTrip(x1, JsonSchema.class);
		assertEquals(json(x2), json(x1));
	}

	@ParameterizedTest
	@MethodSource("testers")
	void a02_jsonSchema2(RoundTrip_Tester t) throws Exception {
		// Avro field names must match [A-Za-z_][A-Za-z0-9_]*, and JsonSchema has properties named '$ref' and '$comment'.
		if (t.getSerializer() instanceof AvroSerializer)
			return;

		// JSON Schema boolean-or-object fields are represented as bare literals in RDF.
		// RDF parsers currently cannot reconstruct that shape for JsonSchema additionalProperties.
		if (t.getParser() instanceof RdfParser || t.getParser() instanceof RdfStreamParser)
			return;

		var x1 = JsonSchema_Test.getTest2();
		var x2 = t.roundTrip(x1, JsonSchema.class);
		assertEquals(json(x2), json(x1));
	}
}