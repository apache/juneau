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

import org.apache.juneau.*;
import org.apache.juneau.marshall.marshaller.*;
import org.junit.jupiter.api.*;

/** The 202 body for a background export. */
class ExportJobRef_Test extends TestBase {

	@Test void a01_serializesTheThreeJobUrlsPlusRowsExpected() throws Exception {
		var ref = ExportJobRef.of("j1", "servlet:/juneau-jobs/j1/stream", "servlet:/juneau-jobs/j1/cancel", 120431L);
		var json = Json.of(ref);
		assertTrue(json.contains("\"jobId\":\"j1\""), json);
		assertTrue(json.contains("\"streamUrl\""), json);
		assertTrue(json.contains("\"cancelUrl\""), json);
		assertTrue(json.contains("\"rowsExpected\":120431"), json);
	}

	@Test void a02_isAnAsyncJobRef() {
		assertTrue(AsyncJobRef.class.isAssignableFrom(ExportJobRef.class));
	}

	@Test void a03_ofAJobUsesTheServletRelativeUrls() {
		try (var registry = new AsyncJobRegistry()) {
			var job = registry.create();
			var ref = ExportJobRef.of(job, 7L);
			assertEquals(job.id(), ref.jobId);
			assertEquals("servlet:" + AsyncJobsMixin.streamPath(job.id()), ref.streamUrl);
			assertEquals("servlet:" + AsyncJobsMixin.cancelPath(job.id()), ref.cancelUrl);
			assertEquals(7L, ref.rowsExpected);
		}
	}
}
