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
import static org.junit.jupiter.api.Assumptions.*;

import java.util.*;

import org.apache.juneau.*;
import org.apache.juneau.console.*;
import org.apache.juneau.console.test.*;
import org.apache.juneau.marshall.marshaller.*;
import org.junit.jupiter.api.*;

/**
 * The server-side landmark prediction ({@link PageContractAssert#predictedLandmarks()}) must agree with what
 * {@code juneau-console.js} renders for the same contract. Runs when node is on PATH.
 */
class A11yLandmarkPrediction_Test extends TestBase {

	private static final String NAV = "\"nav\":[{\"id\":\"a\",\"label\":\"A\",\"href\":\"/a\"}]";

	// name -> contract JSON. Header slots are left out: a slot value must name an existing template or the mount fails.
	private static final Map<String,String> FIXTURES = new LinkedHashMap<>();
	static {
		FIXTURES.put("bare", "{\"contractVersion\":\"1\",\"title\":\"T\",\"nav\":[],\"cards\":[]}");
		FIXTURES.put("header-title", "{\"contractVersion\":\"1\",\"title\":\"T\",\"header\":{\"title\":\"H\"},\"nav\":[],\"cards\":[]}");
		FIXTURES.put("header-subtitle", "{\"contractVersion\":\"1\",\"title\":\"T\",\"header\":{\"subtitle\":\"S\"},\"nav\":[],\"cards\":[]}");
		FIXTURES.put("header-empty", "{\"contractVersion\":\"1\",\"title\":\"T\",\"header\":{},\"nav\":[],\"cards\":[]}");
		FIXTURES.put("header-logo", "{\"contractVersion\":\"1\",\"title\":\"T\",\"header\":{\"logo\":{\"src\":\"/l.png\",\"alt\":\"L\"}},\"nav\":[],\"cards\":[]}");
		FIXTURES.put("nav-page-title", "{\"contractVersion\":\"1\",\"title\":\"T\"," + NAV + ",\"cards\":[]}");
		FIXTURES.put("nav-header-title", "{\"contractVersion\":\"1\",\"title\":\"T\",\"header\":{\"title\":\"H\"}," + NAV + ",\"cards\":[]}");
		FIXTURES.put("footer-text", "{\"contractVersion\":\"1\",\"title\":\"T\",\"nav\":[],\"footer\":{\"text\":\"F\"},\"cards\":[]}");
		FIXTURES.put("everything", "{\"contractVersion\":\"1\",\"title\":\"T\",\"header\":{\"title\":\"H\"}," + NAV + ",\"footer\":{\"text\":\"F\"},\"cards\":[]}");
	}

	private static final String REPLACE_HEADER = "\"header\":{\"slots\":{\"replace\":\"brand-bar\"}}";

	// name -> templates (slot id, markup) that go with the fixture of the same name.
	private static final Map<String,Map<String,String>> TEMPLATES = new LinkedHashMap<>();
	static {
		FIXTURES.put("replace-with-banner", "{\"contractVersion\":\"1\",\"title\":\"T\"," + REPLACE_HEADER + ",\"nav\":[],\"cards\":[]}");
		TEMPLATES.put("replace-with-banner", Map.of("brand-bar", "<header>Brand</header>"));
		FIXTURES.put("replace-without-banner", "{\"contractVersion\":\"1\",\"title\":\"T\"," + REPLACE_HEADER + ",\"nav\":[],\"cards\":[]}");
		TEMPLATES.put("replace-without-banner", Map.of("brand-bar", "<div>Brand</div>"));
		FIXTURES.put("replace-header-in-article", "{\"contractVersion\":\"1\",\"title\":\"T\"," + REPLACE_HEADER + ",\"nav\":[],\"cards\":[]}");
		TEMPLATES.put("replace-header-in-article", Map.of("brand-bar", "<article><header>Brand</header></article>"));
	}

	private static String html(String contract, Map<String,String> templates) {
		var t = new StringBuilder();
		templates.forEach((id, markup) -> t.append("<template data-slot=\"").append(id).append("\">").append(markup).append("</template>"));
		return "<!DOCTYPE html><html lang=\"en\"><head><title>T</title></head><body>"
			+ "<script type=\"application/json\" id=\"juneau-page\">" + contract + "</script>" + t + "</body></html>";
	}

	@Test void a01_shellRendersWhatTheServerPredicts() {
		var fixtures = new ArrayList<Map<String,Object>>();
		FIXTURES.forEach((name, contract) -> {
			var templates = new ArrayList<Map<String,Object>>();
			TEMPLATES.getOrDefault(name, Map.of()).forEach((id, markup) -> templates.add(Map.of("kind", "slot", "id", id, "html", markup)));
			fixtures.add(Map.of("name", name, "contract", Json.to(contract, Map.class), "templates", templates));
		});
		var r = NodeHarness.report(Map.of("A11Y_FIXTURES", Json.of(fixtures)), "a11y-landmarks.cjs", ConsoleChromeMixin.CONSOLE_JS_RESOURCE);
		assumeTrue(r != null, "node (or a11y-landmarks.cjs) not available - JS layer skipped");
		var results = (List<?>)r.get("results");
		assertEquals(FIXTURES.size(), results.size());
		for (var o : results) {
			var m = (Map<?,?>)o;
			var name = String.valueOf(m.get("name"));
			assertNull(m.get("threw"), name + " threw: " + m.get("threw"));
			assertEquals(PageContractAssert.assertPage(html(FIXTURES.get(name), TEMPLATES.getOrDefault(name, Map.of()))).predictedLandmarks(), m.get("landmarks"), name);
		}
	}
}
