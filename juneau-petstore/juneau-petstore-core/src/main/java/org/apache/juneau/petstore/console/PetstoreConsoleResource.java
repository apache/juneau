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

import static java.nio.charset.StandardCharsets.*;

import java.io.*;

import org.apache.juneau.console.views.*;
import org.apache.juneau.http.*;
import org.apache.juneau.http.response.*;
import org.apache.juneau.petstore.console.accounts.*;
import org.apache.juneau.petstore.console.activities.*;
import org.apache.juneau.petstore.console.contacts.*;
import org.apache.juneau.petstore.console.deals.*;
import org.apache.juneau.petstore.console.dev.*;
import org.apache.juneau.petstore.console.ops.*;
import org.apache.juneau.petstore.console.pets.*;
import org.apache.juneau.petstore.console.search.*;
import org.apache.juneau.rest.server.*;

/**
 * Root of the petstore admin console, mounted at {@code /console} beside the {@code /petstore} API and sharing its
 * {@link org.apache.juneau.petstore.service.PetStore}.
 *
 * <p>
 * It also serves the header search, {@code GET /console/search}, through {@link SearchMixin}; see {@link PetstoreSearch}.
 *
 * <p>
 * Every page renders through {@code base.ftlh} (the {@code <@console>} chrome and nav tree).
 *
 * <h2 class='section'>Example:</h2>
 * <p class='bjava'>
 * 	<jc>// Mount it in a runner beside the API; both see the same @Bean PetStore.</jc>
 * 	<ja>@Rest</ja>(children={PetStoreResource.<jk>class</jk>, PetstoreConsoleResource.<jk>class</jk>})
 * 	<jk>public class</jk> RootResources <jk>extends</jk> BasicRestServletGroup {
 * 		<ja>@Bean</ja> <jk>public</jk> PetStore petStore() { <jk>return</jk> PetstoreSeed.<jsm>create</jsm>().populate(<jk>new</jk> PetStore()); }
 * 	}
 * </p>
 * <p class='bcode'>
 * 	&lt;#-- base.ftlh --&gt;
 * 	&lt;@console brand="Juneau Petstore"&gt;
 * 	  &lt;@navigation&gt;&lt;@node id="store" label="Store" href="/console/store"/&gt; ... &lt;/@navigation&gt;
 * 	  &lt;@main/&gt;
 * 	&lt;/@console&gt;
 * </p>
 */
@Rest(
	path="/console",
	title="Juneau Petstore console",
	children={
		StoreRest.class,
		PetsRest.class,
		DealsRest.class,
		AccountsRest.class,
		ContactsRest.class,
		ActivitiesRest.class,
		OpsRest.class,
		DevRest.class,
		AboutRest.class
	}
)
@SuppressWarnings({
	"java:S110", // Inheritance depth comes from the BasicRestServlet hierarchy, not this page.
	"resource" // The response writer is owned by the servlet container; Eclipse JDT @Owning warning is by design.
})
public class PetstoreConsoleResource extends PetstoreConsolePage implements SearchMixin {

	private static final long serialVersionUID = 1L;

	private final transient SearchDef searchDef = PetstoreSearch.def(this::store);

	@Override /* Overridden from SearchMixin */
	public SearchDef searchDef() {
		return searchDef;
	}

	/**
	 * {@code GET /console} redirects to the store dashboard.
	 *
	 * @param req The request.
	 * @return A 303 to {@code /console/store}.
	 */
	@RestGet(path="/")
	public SeeOther index(RestRequest req) {
		return new SeeOther().setLocation(req.getUriResolver().resolve("servlet:/store"));
	}

	/**
	 * Serves {@code petstore.js}, the shared page script {@code base.ftlh} loads after the toolkit on every page.
	 *
	 * @param res The response.
	 * @throws IOException If the bundled script can't be read.
	 */
	@RestGet(path="/petstore.js")
	public void script(RestResponse res) throws IOException {
		try (var in = PetstoreConsoleResource.class.getResourceAsStream("petstore.js")) {
			if (in == null)
				throw new IllegalStateException("Missing classpath resource 'petstore.js' beside " + PetstoreConsoleResource.class.getName());
			res.setContentType("text/javascript;charset=utf-8");
			res.getWriter().write(new String(in.readAllBytes(), UTF_8));
		}
	}

	/**
	 * Serves one of the vendored export libraries ({@code jszip.min.js}, {@code pdfmake.min.js}, {@code vfs_fonts.js})
	 * that the {@code datatables-export} toolkit pack loads.
	 *
	 * @param res The response.
	 * @param name The library file name; anything outside the fixed list is a 404.
	 * @throws IOException If the bundled library can't be read.
	 */
	@RestGet(path="/export/{name}")
	public void exportLib(RestResponse res, @Path("name") String name) throws IOException {
		if (!EXPORT_LIBS.contains(name))
			throw new NotFound("No such export library");
		try (var in = PetstoreConsoleResource.class.getResourceAsStream("/htdocs/vendor/" + name)) {
			if (in == null)
				throw new IllegalStateException("Missing classpath resource 'htdocs/vendor/" + name + "'");
			res.setContentType("text/javascript;charset=utf-8");
			res.getWriter().write(new String(in.readAllBytes(), UTF_8));
		}
	}
}
