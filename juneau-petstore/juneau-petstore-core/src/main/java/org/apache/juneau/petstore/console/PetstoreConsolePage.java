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

import java.util.*;

import org.apache.juneau.commons.inject.*;
import org.apache.juneau.marshall.cp.*;
import org.apache.juneau.petstore.console.dev.*;
import org.apache.juneau.petstore.service.*;
import org.apache.juneau.rest.server.*;
import org.apache.juneau.console.datatables.*;
import org.apache.juneau.rest.server.servlet.*;
import org.apache.juneau.rest.server.staticfile.*;
import org.apache.juneau.rest.server.view.*;
import org.apache.juneau.rest.server.view.freemarker.*;
import org.apache.juneau.console.freemarker.*;
import org.apache.juneau.console.views.*;

/**
 * Base class for every petstore console page resource: registers the console FreeMarker mixin with
 * {@code base.ftlh} as chrome, and injects the shared {@link PetStore}.
 *
 * <p>
 * Children don't inherit the parent's mixins, so every page class extends this one instead of re-declaring the
 * mixin, which E-B12 would reject.
 *
 * <p>
 * The views and DataTables toolkit packs link their assets page-relative (e.g. {@code /console/store/juneau-views.js}),
 * so every page also composes {@link ViewsMixin} and {@link DataTablesMixin} to serve them from its own mount.
 *
 * <h2 class='section'>Example:</h2>
 * <p class='bjava'>
 * 	<ja>@Rest</ja>(path=<js>"/ops/audit"</js>)
 * 	<jk>public class</jk> AuditRest <jk>extends</jk> PetstoreConsolePage {
 * 		<ja>@RestGet</ja>(path=<js>"/"</js>)
 * 		<jk>public</jk> View page() { <jk>return</jk> FreemarkerView.<jsm>of</jsm>(<js>"audit.ftlh"</js>); }
 * 	}
 * </p>
 */
@Rest(mixins={FreemarkerMixin.class, ViewsMixin.class, DataTablesMixin.class, WebJarsMixin.class}, responseProcessors=FreemarkerViewRenderer.class)
public abstract class PetstoreConsolePage extends BasicRestServlet {

	private static final long serialVersionUID = 1L;

	/** Classpath folder holding the console templates. */
	public static final String TEMPLATES = "/org/apache/juneau/petstore/console/templates/";

	/** Response header naming the render path of a builder-twin page, so a twin test can tell the two paths apart. */
	public static final String PAGE_HEADER = "X-Petstore-Page";

	/**
	 * Whether this request asks for the builder twin of a page ({@code ?builder}, with or without a value).
	 *
	 * @param req The request.
	 * @return <jk>true</jk> if the page should render from its {@link PageSpec}.
	 */
	public static boolean builder(RestRequest req) {
		return req.containsQueryParam("builder");
	}

	/**
	 * Renders a builder-twin page, marked with {@link #PAGE_HEADER}.
	 *
	 * @param req The request.
	 * @param spec The page spec.
	 * @return The view.
	 */
	public static View twin(RestRequest req, PageSpec spec) {
		return spec.stringPrefixes("petstore.").header(PAGE_HEADER, "builder").view(req);
	}

	@SuppressWarnings({
		"java:S2226" // the field is set by the framework's @Bean injection after construction, so it cannot be final.
	})
	@Bean
	private transient PetStore store;

	/**
	 * The adopter strings every console page shares ({@code PetstoreConsoleResource*.properties}).
	 *
	 * <p>
	 * Without this the default bundle is named after each page's own class, in that page's own package, so only a page
	 * with a bundle of its own would see translated strings.
	 *
	 * @return The shared bundle.
	 */
	@Bean
	public Messages messages() {
		return Messages.of(PetstoreConsoleResource.class);
	}

	/**
	 * The console FreeMarker mixin: petstore templates, {@code base.ftlh} chrome, {@code assetUrl(..)} over this
	 * package's bundled scripts, and the {@link InventoryGaugeCardType} custom card type.
	 *
	 * @return The mixin.
	 */
	@Bean
	public FreemarkerMixin freemarker() {
		// assetUrl('/console/petstore.js') versions the shared page script served by PetstoreConsoleResource.
		return ConsoleFreemarkerMixin.create().basePath(TEMPLATES).chromeTemplate("base.ftlh")
			.adopterAssets(PetstoreConsolePage.class.getClassLoader(), "org/apache/juneau/petstore")
			.cardType(new InventoryGaugeCardType()).requirePacks("charts")
			.registerToolkitPack(exportPack()).build();
	}

	/** Vendored export libraries behind the {@code datatables-export} pack, in load order. */
	static final List<String> EXPORT_LIBS = List.of("jszip.min.js", "pdfmake.min.js", "vfs_fonts.js");

	/** Mount of the vendored export libraries, under the console root. */
	static final String EXPORT_MOUNT = "/console/export/";

	/**
	 * The {@code datatables-export} pack: the JSZip and pdfMake libraries (with fonts) that the DataTables Excel and PDF
	 * buttons need, served from this console's own {@code /export/*} route.
	 */
	private static ToolkitPack exportPack() {
		return ToolkitPack.create("datatables-export")
			.js(EXPORT_LIBS)
			.dependsOn("datatables-buttons")
			.kind(ToolkitPack.Kind.VENDOR)
			.resolver((req, path) -> req.getUriResolver().resolve("context:" + EXPORT_MOUNT + path))
			.build();
	}

	/**
	 * @return The shared store.
	 * @throws IllegalStateException If no {@link PetStore} {@code @Bean} was wired into the host.
	 */
	protected PetStore store() {
		if (store == null)
			throw new IllegalStateException("No PetStore bean is wired: declare a @Bean PetStore on the host that mounts " + getClass().getSimpleName());
		return store;
	}
}
