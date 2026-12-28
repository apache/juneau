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

import static org.apache.juneau.petstore.console.PetstoreConsoleFixture.*;

import org.apache.juneau.*;
import org.apache.juneau.marshall.collections.*;
import org.apache.juneau.rest.mock.classic.*;
import org.junit.jupiter.api.*;

/**
 * Writes made on the console are visible to the {@code /petstore} API and the other way round: one shared store.
 */
@SuppressWarnings({
	"resource" // MockRestClient is a no-op close.
})
class PetstoreConsoleCrud_Test extends TestBase {

	private static MockRestClient json() {
		return MockRestClient.create(Host.class).noTrace().ignoreErrors().header("Accept", "application/json").build();
	}

	@Test void a01_consolePetIsOnTheApi() throws Exception {
		var c = json();
		var id = new JsonMap(c.post("/console/pets", "{\"name\":\"Crudpet\",\"price\":3}").contentType("application/json").run().assertStatus(200).getContent().asString()).getMap("row").getLong("id");
		c.get("/petstore/pets/" + id).run().assertStatus(200).assertContent().isContains("Crudpet");
		c.delete("/petstore/pets/" + id).run().assertStatus(200);
		c.get("/console/pets/" + id + "/row").run().assertStatus(404);
	}
}
