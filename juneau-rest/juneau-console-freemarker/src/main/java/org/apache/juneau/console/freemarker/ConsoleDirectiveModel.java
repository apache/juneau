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
package org.apache.juneau.console.freemarker;

import static org.apache.juneau.commons.utils.CollectionUtils.*;
import static org.apache.juneau.commons.utils.Shorts.*;

import java.io.*;
import java.util.*;
import java.util.logging.*;
import java.util.regex.*;

import org.apache.juneau.rest.server.*;
import org.apache.juneau.console.*;
import org.apache.juneau.console.views.*;
import org.apache.juneau.rest.server.filter.*;
import org.apache.juneau.rest.server.view.freemarker.*;

import freemarker.core.*;
import freemarker.template.*;

/**
 * The {@code <@console>} document-shell FreeMarker directive.
 *
 * <p>
 * Renders its body into the per-render {@link PageCapture} (theme, navigation, header/footer slots, the banner region
 * before {@code <@main/>}), then writes the document: the server-rendered {@code <head>}, the {@code <body>} tag, the
 * {@code #juneau-page} contract island, one {@code <template>} per markup body, the {@code juneau-console.js} shell,
 * and the server-emitted scripts. The shell renders the header, nav, cards and footer from the contract.
 *
 * <h2 class='section'>Example:</h2>
 * <p class='bcode'>
 * 	&lt;@console brand="Release Manager" icon="/app/logo.svg" title="Releases"&gt;
 * 	  &lt;@navigation&gt;
 * 	    &lt;@node id="home" label="Home" href="/home"/&gt;
 * 	  &lt;/@navigation&gt;
 * 	  &lt;@main/&gt;
 * 	  &lt;@footer text="ACME"/&gt;
 * 	&lt;/@console&gt;
 * </p>
 */
@SuppressWarnings({
	"java:S1192" // Duplicated literals read more clearly inline than as constants
})
public final class ConsoleDirectiveModel implements TemplateDirectiveModel {

	/** The shared-variable name this directive registers under. */
	public static final String NAME = "console";

	private static final Logger LOG = Logger.getLogger(ConsoleDirectiveModel.class.getName());

	static final Set<String> ATTRS = Set.of("theme", "icon", "favicon", "brand", "title", "chrome", "facts", "scheme", "schemeToggle", "themeSelector");

	private final boolean devMode;
	private final CardTypeRegistry cardTypes;
	private final ToolkitPackRegistry packs;

	ConsoleDirectiveModel(boolean devMode, CardTypeRegistry cardTypes, ToolkitPackRegistry packs) {
		this.devMode = devMode;
		this.cardTypes = cardTypes;
		this.packs = packs;
	}

	@Override
	@SuppressWarnings({
		"java:S3776", // Attribute validation and document emission read best as one straight-line method.
		"resource", // FreeMarker owns env.getOut(); closing it would close the HTTP response.
		"unchecked" // FreeMarker's raw params Map is String-keyed by contract.
	})
	public void execute(Environment env, @SuppressWarnings("rawtypes") Map params, TemplateModel[] loopVars,
			TemplateDirectiveBody body) throws TemplateException, IOException {
		Map<String, TemplateModel> p = params;
		if (p.containsKey("format"))
			throw FtlAttrLists.reject("<@console> has no format= attribute.");
		FtlAttrLists.rejectUnknown(p, NAME, ATTRS);

		var req = FreemarkerRenderScope.request();
		if (n(req))
			throw FtlAttrLists.reject("<@console> needs FreemarkerRenderScope.request() (renderer wrap).");

		var cap = PageCapture.of(env);
		if (cap.consoleOpen || cap.consoleDone)
			throw FtlAttrLists.reject("<@console> cannot be nested inside another <@console>.");

		// Fail-closed validate an explicit theme= attribute up front; a nested <@theme> (or, absent both, a theme seeded
		// by a page spec) decides the final name below.
		var themeAttr = FtlAttrLists.scalar(p, "theme");
		if (! themeAttr.isEmpty() && ! ConsoleChromeMixin.BUILTIN_THEME_NAMES.contains(themeAttr))
			throw FtlAttrLists.reject("<@console> unknown theme name '" + themeAttr + "'.  Built-in themes: "
				+ String.join(", ", ConsoleChromeMixin.BUILTIN_THEME_NAMES) + ".");

		// Colour scheme: an explicit attribute wins over a page-spec value, which wins over the default.
		var schemeAttr = FtlAttrLists.scalar(p, "scheme");
		if (! schemeAttr.isEmpty() && ! ConsoleChromeMixin.SCHEMES.contains(schemeAttr))
			throw FtlAttrLists.reject("<@console> unknown scheme '" + schemeAttr + "'.  Schemes: "
				+ String.join(", ", ConsoleChromeMixin.SCHEMES) + ".");
		var capScheme = nn(cap.scheme()) ? cap.scheme() : ConsoleChromeMixin.SCHEMES.get(0);
		var scheme = schemeAttr.isEmpty() ? capScheme : schemeAttr;
		var schemeToggle = FtlAttrLists.strictBoolean(p, NAME, "schemeToggle", cap.schemeToggle());
		var themeSelector = FtlAttrLists.strictBoolean(p, NAME, "themeSelector", cap.themeSelector());

		var icon = FtlAttrLists.scalar(p, "icon");
		var favicon = FtlAttrLists.scalar(p, "favicon");
		var iconSymbol = symbolName("icon", icon);
		var faviconSymbol = symbolName("favicon", favicon);
		if (nn(faviconSymbol))
			favicon = req.getUriResolver().resolve("servlet:" + ViewsMixin.SYMBOL_SVG_PATH.replace("{file}", faviconSymbol + ".svg"));
		var faviconHref = favicon;
		var brand = FtlAttrLists.scalar(p, "brand");
		var titleAttr = FtlAttrLists.scalar(p, "title");
		var chrome = FtlAttrLists.strictBoolean(p, NAME, "chrome", false);
		var factsAttr = FtlAttrLists.map(p, NAME, "facts");

		// Document <title>: a title seeded by a page spec wins; else the title= attribute, else brand=; omitted when none.
		var docTitle = titleAttr.isEmpty() ? brand : titleAttr;
		cap.titleDefault(docTitle);
		cap.header(h -> {
			if (! brand.isEmpty())
				h.title(brand);
			if (nn(iconSymbol))
				h.logoSymbol(iconSymbol, req.getUriResolver().resolve("context:/"), brand.isEmpty() ? null : brand);
			else if (! icon.isEmpty())
				h.logo(icon, req.getUriResolver().resolve("context:/"), brand.isEmpty() ? null : brand);
			h.chrome(chrome);
		});

		// Chrome-side facts: last-wins against <@facts>; the one strict check against PageSpec.facts runs at </@console>.
		if (! factsAttr.isEmpty())
			cap.mergeChromeFacts(factsAttr);

		cap.consoleTheme = themeAttr.isEmpty() ? null : themeAttr;
		cap.consoleOpen = true;
		try {
			if (nn(body))
				body.render(cap.consoleBuffer());
		} finally {
			cap.consoleOpen = false;
		}
		cap.checkConsoleClose();
		try {
			cap.checkWiring(cardTypes);
		} catch (IllegalArgumentException e) {
			throw FtlAttrLists.reject(e.getMessage());
		}
		cap.resolveActiveNav();

		// A page that never reached <@page> (a PageSpec rendered straight through the chrome) has not had its seeded
		// toolkits and card-required packs resolved yet; <@page> does it itself, so never twice.
		// The guard is a pure optimisation: toolkitAssets overwrites, and nothing after <@page> can change its inputs
		// (<@card> is only legal inside <@page>), so a second resolve would be identical and no test can observe it.
		if (! cap.assetsResolved())
			PageDirectiveModel.resolveAssets(env, cap, packs);

		if (n(cap.themeCssUrl)) {
			// No <@theme> ran: an explicit theme= wins, else a theme seeded by a page spec is inherited, else the default.
			var themeName = themeAttr.isEmpty() ? cap.themeOrNull() : themeAttr;
			if (themeName == null)
				themeName = ConsoleChromeMixin.BUILTIN_THEME_NAMES.get(0);
			cap.themeCssUrl = ConsoleChromeMixin.themeAssetUrl(req, themeName);
			cap.theme(themeName);
		}

		// Each embed asks for its own value, so a masking boundary never repeats the same masked token in one page.
		var metaToken = csrfToken(req);
		var bodyToken = csrfToken(req);
		var csrfHeader = req.getAttribute(RequestBoundaryFilter.HEADER_ATTRIBUTE).asString().orElse(null);
		var hasCsrf = inb(metaToken) && inb(bodyToken);

		// A page that carries a token must not be cached, and the header has to be set before any of the body is
		// written.  A response that is already committed can no longer be marked, so it never carries the token: both
		// automatic embeds and any spec- or <@body>-authored csrf attributes are dropped, and the page's own writes then
		// fail visibly instead of leaking the secret.
		var bodyAttrs = cap.bodyAttrs;
		if (req.getResponse().getHttpServletResponse().isCommitted()) {
			var omitted = hasCsrf;
			hasCsrf = false;
			bodyAttrs = cap.bodyAttrsWithout("data-juneau-csrf", "data-juneau-csrf-header");
			if (bodyAttrs != null && ! bodyAttrs.equals(cap.bodyAttrs.strip()))
				omitted = true;
			if (omitted)
				LOG.fine("Response already committed; the CSRF token is not embedded in the page.");
		} else if (hasCsrf || cap.hasBodyAttr("data-juneau-csrf")) {
			RequestBoundaryFilter.markTokenBearing(req.getResponse().getHttpServletResponse());
		}

		var localeTag = ConsoleLocale.resolve(req);
		cap.locale(localeTag);
		cap.strings(ConsoleStringCatalog.delta(localeTag, cap.packs(), cap.hasBadges(), cap.stringPrefixes(), req.getContext().getMessages()));

		if (devMode) {
			var findings = PageContractSchema.get().validate(cap.toContractJson(), cap.templates().keySet());
			if (! findings.isEmpty())
				throw FtlAttrLists.reject(f("Page contract failed schema validation: '%s'.", String.join("; ", findings)));
		}

		if (cap.allowInlineHandlers())
			checkInlineCsp(req);
		addFrameAncestors(req);
		addVaryAcceptLanguage(req);

		var out = env.getOut();
		var nonce = req.getAttribute(RestRequest.CSP_NONCE_ATTR).as(String.class).orElse(null);
		var htmlAttrs = ConsoleChromeMixin.schemeHtmlAttributes(scheme, schemeToggle);
		if (themeSelector)
			htmlAttrs += (htmlAttrs.isEmpty() ? "" : " ") + ConsoleChromeMixin.themeSelectorHtmlAttributes();
		out.write("<!DOCTYPE html>\n<html lang=\"" + localeTag + "\"" + (ConsoleLocale.isRtl(localeTag) ? " dir=\"rtl\"" : "") + (htmlAttrs.isEmpty() ? "" : " " + htmlAttrs) + ">\n<head>\n");
		// The pre-paint scheme script runs before any stylesheet so the first paint already has the right scheme.
		out.write(ConsoleChromeMixin.schemeScriptElement(nonce) + "\n");
		out.write("<meta charset=\"utf-8\">\n");
		out.write("<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">\n");
		if (! cap.title().isEmpty())
			out.write("<title>" + attrEscape(cap.title()) + "</title>\n");
		if (! cap.tab().isEmpty())
			out.write("<meta name=\"page-tab\" content=\"" + attrEscape(cap.tab()) + "\">\n");
		if (hasCsrf)
			out.write("<meta name=\"csrf-token\" content=\"" + attrEscape(metaToken) + "\">\n");
		if (! faviconHref.isEmpty())
			out.write("<link rel=\"icon\" href=\"" + attrEscape(faviconHref) + "\">\n");
		out.write("<link rel=\"stylesheet\" href=\"" + attrEscape(ConsoleChromeMixin.chromeCssUrl(req)) + "\">\n");
		out.write("<link rel=\"stylesheet\" href=\"" + attrEscape(ConsoleChromeMixin.themeAssetUrl(req, "dark")) + "\">\n");
		out.write("<link rel=\"stylesheet\" href=\"" + attrEscape(cap.themeCssUrl) + "\"" + (themeSelector ? " data-jc-theme-link" : "") + ">\n");
		if (nn(cap.themeOverrideBlock))
			out.write("<style" + ConsoleChromeMixin.nonceAttr(nonce) + ">" + cap.themeOverrideBlock + "</style>\n");
		// App CSS that must lose to page-local css=: emitted BEFORE the page css so a page rule still wins.
		if (nn(cap.headBeforePageCss))
			out.write(cap.headBeforePageCss);
		for (var href : cap.vendorCss())
			out.write("<link rel=\"stylesheet\" href=\"" + attrEscape(href) + "\" data-toolkit-css>\n");
		for (var href : cap.cssHrefs())
			out.write("<link rel=\"stylesheet\" href=\"" + attrEscape(resolveAsset(req, href)) + "\">\n");
		for (var href : cap.runtimeCss())
			out.write("<link rel=\"stylesheet\" href=\"" + attrEscape(href) + "\" data-toolkit-css>\n");
		if (nn(cap.head))
			out.write(cap.head);
		out.write("\n</head>\n");

		out.write("<body");
		// A spec- or <@body>-authored csrf attribute (merged by checkConsoleClose above) wins over the auto-detection.
		// Either name suppresses both auto attributes, so a token and its header never come from different sources.
		if (hasCsrf && ! cap.hasBodyAttr("data-juneau-csrf") && ! cap.hasBodyAttr("data-juneau-csrf-header")) {
			out.write(" data-juneau-csrf=\"" + attrEscape(bodyToken) + "\"");
			if (inb(csrfHeader))
				out.write(" data-juneau-csrf-header=\"" + attrEscape(csrfHeader) + "\"");
		}
		if (inb(bodyAttrs))
			out.write(" " + bodyAttrs.trim());
		out.write(">\n");

		cap.stringsUrl(ConsoleChromeMixin.consoleStringsUrl(req));
		cap.shellUrl(ConsoleChromeMixin.consoleJsUrl(req));
		cap.writeBody(out);
		out.write("\n");

		for (var src : cap.vendorJs())
			out.write("<script src=\"" + attrEscape(src) + "\" data-toolkit-js></script>\n");
		for (var src : cap.runtimeJs())
			out.write("<script src=\"" + attrEscape(src) + "\" data-toolkit-js></script>\n");
		// The inline-handler compiler is the one script that compiles strings; it is not in any pack and is emitted
		// only for a page that opted in, after the runtime pack (which holds the model it plugs into).
		if (cap.allowInlineHandlers())
			out.write("<script" + ConsoleChromeMixin.nonceAttr(nonce) + " src=\"" + attrEscape(ViewsMixin.viewAssetUrl(req, ViewsMixin.MODEL_INLINE_JS_PATH)) + "\" data-toolkit-js></script>\n");
		// The badge runtime mounts header.badges from the contract on load.  Not a toolkit pack: a chrome-template
		// <@badge> is only known here, after the page's packs were resolved.
		if (cap.hasBadges())
			out.write("<script src=\"" + attrEscape(ConsoleChromeMixin.badgesJsUrl(req)) + "\" data-toolkit-js></script>\n");
		// App scripts that must run after the toolkit pack but before the page-local init= scripts.
		if (nn(cap.scriptsAfterToolkit))
			out.write(cap.scriptsAfterToolkit);
		for (var src : cap.initScripts())
			out.write("<script src=\"" + attrEscape(resolveAsset(req, src)) + "\"></script>\n");
		if (nn(cap.scripts))
			out.write(cap.scripts);
		out.write("\n</body>\n</html>\n");
		cap.consoleDone = true;
	}

	/**
	 * One CSRF token value for one embed, or <jk>null</jk> when the request carries none.
	 *
	 * <p>
	 * Prefers the filter's token supplier, read straight from the servlet request: converting it through the REST
	 * attribute view would stringify the supplier itself.  Only the filter's own {@link RequestBoundaryFilter.TokenSupplier}
	 * is trusted; a value of any other type under that name was set by request code, so no token is embedded.  Falls
	 * back to the single string value for a filter that publishes only that.
	 */
	private static final Pattern SYMBOL_NAME = Pattern.compile("[a-z0-9_]{1,64}");

	// Returns the symbol name when value is "symbol:<name>", null when it is not a symbol reference; rejects a bad name.
	private static String symbolName(String attr, String value) throws TemplateModelException {
		if (! value.startsWith("symbol:"))
			return null;
		var name = value.substring("symbol:".length());
		if (! SYMBOL_NAME.matcher(name).matches())
			throw FtlAttrLists.reject(f("<@console> %s='%s' needs a symbol name matching [a-z0-9_]{1,64}.", attr, value));
		return name;
	}

	// A context: / servlet: page asset resolves against the request; an absolute path passes through.
	private static String resolveAsset(RestRequest req, String url) {
		return url.startsWith("context:") || url.startsWith("servlet:") ? req.getUriResolver().resolve(url) : url;
	}

	private static String csrfToken(RestRequest req) {
		var supplier = req.getHttpServletRequest().getAttribute(RequestBoundaryFilter.TOKEN_SUPPLIER_ATTRIBUTE);
		if (supplier instanceof RequestBoundaryFilter.TokenSupplier s)
			return s.get();
		if (supplier != null)
			return null;
		return req.getAttribute(RequestBoundaryFilter.TOKEN_ATTRIBUTE).asString().orElse(null);
	}

	/** Minimal HTML-attribute escape for an author-/request-supplied value placed in a double-quoted attribute. */
	private static String attrEscape(String s) {
		return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
	}

	/**
	 * Fails fast when a page opts in to inline handlers under a CSP that would block them.  Every
	 * {@code Content-Security-Policy} value already on the response is checked: its effective script directive
	 * ({@code script-src}, else {@code default-src}) must list {@code 'unsafe-eval'}.  A header added after this point
	 * is not seen here; the client reports it as a loud failure instead.
	 */
	private static void checkInlineCsp(RestRequest req) {
		var values = req.getResponse().getHttpServletResponse().getHeaders("Content-Security-Policy");
		if (isEmpty(values))
			return;
		for (var v : values)
			if (! allowsEval(v))
				throw new IllegalStateException("allowInlineHandlers(true) needs 'unsafe-eval' in script-src; the response CSP is: " + String.join(", ", values));
	}

	/**
	 * Restricts framing of the page to its own origin unless the application already set a framing policy.
	 *
	 * <p>
	 * Adds {@code Content-Security-Policy: frame-ancestors 'self'} when the response carries neither an
	 * {@code X-Frame-Options} header nor a {@code Content-Security-Policy} value with a {@code frame-ancestors}
	 * directive, so an application keeps full control by setting its own.
	 */
	private static void addFrameAncestors(RestRequest req) {
		var res = req.getResponse().getHttpServletResponse();
		if (res.isCommitted() || res.containsHeader("X-Frame-Options"))
			return;
		var values = res.getHeaders("Content-Security-Policy");
		if (values != null)
			for (var v : values)
				if (v.toLowerCase(Locale.ROOT).contains("frame-ancestors"))
					return;
		res.addHeader("Content-Security-Policy", "frame-ancestors 'self'");
	}

	/**
	 * Marks the response as varying on {@code Accept-Language}, as one combined {@code Vary} field.
	 *
	 * <p>
	 * An existing {@code Vary: *} is left alone, and the token is not added twice.
	 */
	private static void addVaryAcceptLanguage(RestRequest req) {
		var res = req.getResponse().getHttpServletResponse();
		if (res.isCommitted())
			return;
		var tokens = new ArrayList<String>();
		var values = res.getHeaders("Vary");
		if (values != null)
			for (var v : values)
				for (var t : v.split(",")) {
					var tt = t.trim();
					if (! tt.isEmpty())
						tokens.add(tt);
				}
		for (var t : tokens)
			if (eq("*", t) || eqic("Accept-Language", t))
				return;
		tokens.add("Accept-Language");
		res.setHeader("Vary", String.join(", ", tokens));
	}

	private static boolean allowsEval(String policy) {
		String script = null;
		String dflt = null;
		for (var d : policy.split(";")) {
			var t = d.trim();
			var lower = t.toLowerCase(java.util.Locale.ROOT);
			if (lower.equals("script-src") || lower.startsWith("script-src "))
				script = t;
			else if (lower.equals("default-src") || lower.startsWith("default-src "))
				dflt = t;
		}
		var effective = script != null ? script : dflt;
		return effective == null || effective.toLowerCase(java.util.Locale.ROOT).contains(org.apache.juneau.http.header.ContentSecurityPolicy.Builder.UNSAFE_EVAL);
	}
}
