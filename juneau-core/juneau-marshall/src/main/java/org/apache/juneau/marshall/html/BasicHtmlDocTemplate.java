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
package org.apache.juneau.marshall.html;

import static org.apache.juneau.commons.utils.ClassUtils.*;
import static org.apache.juneau.commons.utils.CollectionUtils.*;
import static org.apache.juneau.commons.utils.Shorts.*;
import static org.apache.juneau.commons.utils.StringUtils.*;
import static org.apache.juneau.marshall.html.AsideFloat.*;

import java.lang.reflect.Array;
import java.util.*;

import org.apache.juneau.commons.lang.*;
import org.apache.juneau.commons.utils.*;

/**
 * A basic template for the HTML doc serializer.
 *
 * <p>
 * This class can be subclassed to customize page rendering.
 *
 * <h2 class='section'>See Also:</h2><ul>
 * 	<li class='link'><a class="doclink" href="https://juneau.apache.org/docs/topics/HtmlSupport">HTML</a>
 * </ul>
 */
@SuppressWarnings({
	"java:S110", // Body-var-resolving anonymous writer inherits the inherent CRTP writer chain (Writer->SerializerWriter->XmlWriter->HtmlWriter->BasicHtmlWriter); depth is not reducible without unwinding CRTP.
	"java:S112", // Generic exception thrown; template methods throw Exception for subclass flexibility
	"java:S1192", // HTML tag names (e.g. aside, section) repeated in template; constants would obscure markup
	"resource" // Resource management handled externally
})
public class BasicHtmlDocTemplate implements HtmlDocTemplate {

	private static boolean exists(String s) {
		return nn(s) && neq(s, "NONE");
	}

	private static boolean isEmptyObject(Object o) {
		if (o == null)
			return true;
		if (o instanceof Collection<?> o2)
			return o2.isEmpty();
		if (o instanceof Map<?,?> o2)
			return o2.isEmpty();
		if (isArray(o))
			return (Array.getLength(o) == 0);
		return o.toString().isEmpty();
	}

	/** Lowercase marshall URI schemes recognized in bare <code>key: href</code> navlinks in {@link #nav}. */
	private static final List<String> MARSHALL_URI_NAVLINK_SCHEMES = List.of("request", "servlet", "context");

	@Override /* Overridden from HtmlDocTemplate */
	public void writeTo(HtmlDocSerializerSession session, HtmlWriter<?> w, Object o) throws Exception {
		w.sTag("html").nl(0);
		w.sTag(1, "head").nl(1);
		head(session, w, o);
		w.eTag(1, "head").nl(1);
		w.sTag(1, "body").nl(1);
		body(session, w, o);
		w.eTag(1, "body").nl(1);
		w.eTag("html").nl(0);
	}

	/**
	 * Renders the contents of the <code><xt>&lt;body&gt;</xt>/<xt>&lt;article&gt;</xt></code> element.
	 *
	 * @param session The current serializer session.
	 * @param w The writer being written to.
	 * @param o The object being serialized.
	 * @throws Exception Any exception can be thrown.
	 */
	protected void article(HtmlDocSerializerSession session, HtmlWriter<?> w, Object o) throws Exception {
		// To allow for page formatting using CSS, we encapsulate the data inside two div tags:
		// <div class='outerdata'><div class='data' id='data'>...</div></div>
		w.oTag(4, "div").attr("class", "outerdata").append('>').nl(4);
		w.oTag(5, "div").attr("class", "data").attr("id", "data").append('>').nl(5);

		if (o == null) {
			w.append(6, "<null/>").nl(6);
		} else if (isEmptyObject(o)) {
			String m = session.getNoResultsMessage();
			if (exists(m))
				w.append(6, session.resolveHtmlDoc(m)).nl(6);
		} else {
			session.indent = 6;
			w.flush();
			if (session.isResolveBodyVars()) {
				w = new BasicHtmlWriter(w) {
					@Override
					public BasicHtmlWriter text(Object value, boolean preserveWhitespace) {
						return super.text(session.resolve(Shorts.s(value)), preserveWhitespace);
					}
				};
			}
			session.parentSerialize(w, o);
		}

		w.ie(5).eTag("div").nl(5);
		w.ie(4).eTag("div").nl(4);
	}

	/**
	 * Renders the contents of the <code><xt>&lt;body&gt;</xt>/<xt>&lt;aside&gt;</xt></code> element.
	 *
	 * @param session The current serializer session.
	 * @param w The writer being written to.
	 * @param o The object being serialized.
	 * @throws Exception Any exception can be thrown.
	 */
	protected void aside(HtmlDocSerializerSession session, HtmlWriter<?> w, Object o) throws Exception {
		var aside = session.getAside();
		for (var i = 0; i < aside.length; i++)
			w.sIf(i > 0).appendln(4, session.resolveHtmlDoc(aside[i]));
	}

	/**
	 * Renders the contents of the <code><xt>&lt;body&gt;</xt></code> element.
	 *
	 * @param session The current serializer session.
	 * @param w The writer being written to.
	 * @param o The object being serialized.
	 * @throws Exception Any exception can be thrown.
	 */
	protected void body(HtmlDocSerializerSession session, HtmlWriter<?> w, Object o) throws Exception {

		AsideFloat asideFloat = session.getAsideFloat();
		boolean hasAside = hasAside(session);

		if (hasHeader(session)) {
			w.sTag(2, "header").nl(2);
			header(session, w, o);
			w.ie(2).eTag("header").nl(2);
		}

		if (hasNav(session)) {
			w.sTag(2, "nav").nl(2);
			nav(session, w, o);
			w.ie(2).eTag("nav").nl(2);
		}

		if (hasAside && asideFloat.is(TOP)) {
			w.sTag(2, "section").nl(2);
			w.sTag(3, "aside").nl(3);
			aside(session, w, o);
			w.ie(3).eTag("aside").nl(3);
			w.ie(2).eTag("section").nl(2);
		}

		w.sTag(2, "section").nl(2);

		if (hasAside && asideFloat.is(LEFT)) {
			w.sTag(3, "aside").nl(3);
			aside(session, w, o);
			w.ie(3).eTag("aside").nl(3);
		}

		w.sTag(3, "article").nl(3);
		article(session, w, o);
		w.ie(3).eTag("article").nl(3);

		if (hasAside && asideFloat.isAny(RIGHT, DEFAULT)) {
			w.sTag(3, "aside").nl(3);
			aside(session, w, o);
			w.ie(3).eTag("aside").nl(3);
		}

		w.ie(2).eTag("section").nl(2);

		if (hasAside && asideFloat.is(BOTTOM)) {
			w.sTag(2, "section").nl(2);
			w.sTag(3, "aside").nl(3);
			aside(session, w, o);
			w.ie(3).eTag("aside").nl(3);
			w.ie(2).eTag("section").nl(2);
		}

		if (hasFooter(session)) {
			w.sTag(2, "footer").nl(2);
			footer(session, w, o);
			w.ie(2).eTag("footer").nl(2);
		}
	}

	/**
	 * Renders the contents of the <code><xt>&lt;body&gt;</xt>/<xt>&lt;footer&gt;</xt></code> element.
	 *
	 * @param session The current serializer session.
	 * @param w The writer being written to.
	 * @param o The object being serialized.
	 * @throws Exception Any exception can be thrown.
	 */
	protected void footer(HtmlDocSerializerSession session, HtmlWriter<?> w, Object o) throws Exception {
		var footer = session.getFooter();
		for (var i = 0; i < footer.length; i++)
			w.sIf(i > 0).appendln(3, session.resolveHtmlDoc(footer[i]));
	}

	/**
	 * Returns <jk>true</jk> if this page should render a <code><xt>&lt;body&gt;</xt>/<xt>&lt;aside&gt;</xt></code>
	 * element.
	 *
	 * @param session The current serializer session.
	 * @return A boolean flag.
	 */
	protected boolean hasAside(HtmlDocSerializerSession session) {
		return session.getAside().length > 0;
	}

	/**
	 * Returns <jk>true</jk> if this page should render a <code><xt>&lt;body&gt;</xt>/<xt>&lt;footer&gt;</xt></code>
	 * element.
	 *
	 * @param session The current serializer session.
	 * @return A boolean flag.
	 */
	protected boolean hasFooter(HtmlDocSerializerSession session) {
		return session.getFooter().length > 0;
	}

	/**
	 * Returns <jk>true</jk> if this page should render a <code><xt>&lt;body&gt;</xt>/<xt>&lt;header&gt;</xt></code>
	 * element.
	 *
	 * @param session The current serializer session.
	 * @return A boolean flag.
	 */
	protected boolean hasHeader(HtmlDocSerializerSession session) {
		return session.getHeader().length > 0;
	}

	/**
	 * Returns <jk>true</jk> if this page should render a <code><xt>&lt;body&gt;</xt>/<xt>&lt;nav&gt;</xt></code>
	 * element.
	 *
	 * @param session The current serializer session.
	 * @return A boolean flag.
	 */
	protected boolean hasNav(HtmlDocSerializerSession session) {
		return session.getNav().length > 0 || session.getNavLinks().length > 0;
	}

	/**
	 * Returns <jk>true</jk> if this page should render a <code><xt>&lt;head&gt;</xt>/<xt>&lt;script&gt;</xt></code> element.
	 *
	 * @param session The current serializer session.
	 * @return A boolean flag.
	 */
	protected boolean hasScript(HtmlDocSerializerSession session) {
		return true;
	}

	/**
	 * Returns <jk>true</jk> if this page should render a <code><xt>&lt;head&gt;</xt>/<xt>&lt;style&gt;</xt></code> element.
	 *
	 * @param session The current serializer session.
	 * @return A boolean flag.
	 */
	protected boolean hasStyle(HtmlDocSerializerSession session) {
		return true;
	}

	/**
	 * Renders the contents of the <code><xt>&lt;head&gt;</xt></code> element.
	 *
	 * @param session The current serializer session.
	 * @param w The writer being written to.
	 * @param o The object being serialized.
	 * @throws Exception Any exception can be thrown.
	 */
	protected void head(HtmlDocSerializerSession session, HtmlWriter<?> w, Object o) throws Exception {

		var head = session.getHead();
		for (var i = 0; i < head.length; i++)
			w.sIf(i > 0).appendln(2, session.resolveHtmlDoc(head[i]));

		var nonce = session.getNonce();
		if (hasStyle(session)) {
			if (nonce != null)
				w.oTag(2, "style").attr("nonce", nonce).cTag().nl(2);
			else
				w.sTag(2, "style").nl(2);
			style(session, w, o);
			w.ie(2).eTag("style").nl(2);
		}
		if (hasScript(session)) {
			if (nonce != null)
				w.oTag(2, "script").attr("nonce", nonce).cTag().nl(2);
			else
				w.sTag(2, "script").nl(2);
			script(session, w, o);
			w.ie(2).eTag("script").nl(2);
		}
	}

	/**
	 * Renders the contents of the <code><xt>&lt;body&gt;</xt>/<xt>&lt;header&gt;</xt></code> element.
	 *
	 * @param session The current serializer session.
	 * @param w The writer being written to.
	 * @param o The object being serialized.
	 * @throws Exception Any exception can be thrown.
	 */
	protected void header(HtmlDocSerializerSession session, HtmlWriter<?> w, Object o) throws Exception {
		// Write the title of the page.
		var header = session.getHeader();
		for (var i = 0; i < header.length; i++)
			w.sIf(i > 0).appendln(3, session.resolveHtmlDoc(header[i]));
	}

	/**
	 * Renders the contents of the <code><xt>&lt;body&gt;</xt>/<xt>&lt;nav&gt;</xt></code> element.
	 *
	 * @param session The current serializer session.
	 * @param w The writer being written to.
	 * @param o The object being serialized.
	 * @throws Exception Any exception can be thrown.
	 */
	@SuppressWarnings({
		"java:S3776" // Cognitive complexity acceptable for navigation link rendering with conditional logic
	})
	protected void nav(HtmlDocSerializerSession session, HtmlWriter<?> w, Object o) throws Exception {
		String[] links = session.getNavLinks();
		if (links.length > 0 && ! contains("NONE", links)) {
			w.sTag(3, "ol").nl(3);
			for (var l : links) {
				w.sTag(4, "li");
				var original = l;
				l = session.resolve(l);
				if (l.matches("(?s)\\S+\\:.*")) {
					var i = l.indexOf(':');
					var key = l.substring(0, i);
					var val = l.substring(i + 1).trim();
					// Bare "request:/?q", "request:?q", "servlet:...", "context:..." were split so key was the scheme
					// and val lost the scheme; resolveUri then saw /? or ? only and browsers turned "request:?q" into a
					// bogus path segment. Rejoin to a full marshall URI when val is path/query/fragment only.
					var scheme = MARSHALL_URI_NAVLINK_SCHEMES.stream()
						.filter(sch -> eqic(sch, key))
						.findFirst()
						.orElse(null);
					if (scheme != null && ! val.isEmpty()) {
						var c0 = val.charAt(0);
						if (c0 == '/' || c0 == '?' || c0 == '#')
							val = scheme + ':' + val;
					}
					if (val.startsWith("<")) {
						var encoded = session.resolveHtmlDoc(original);
						var i2 = encoded.indexOf(':');
						if (i2 != -1)
							encoded = encoded.substring(i2 + 1).trim();
						w.nl(4).appendln(5, encoded);
					} else if (session.isAllowedUri(val))
						w.oTag("a").attr("href", session.resolveUri(val), true).cTag().text(key, true).eTag("a");
					else
						w.text(key, true);
					w.eTag("li").nl(4);
				} else {
					w.nl(4).appendln(5, session.resolveHtmlDoc(original));
					w.eTag(4, "li").nl(4);
				}
			}
			w.eTag(3, "ol").nl(3);
		}
		var nav = session.getNav();
		if (nav.length > 0) {
			for (var i = 0; i < nav.length; i++)
				w.sIf(i > 0).appendln(3, session.resolveHtmlDoc(nav[i]));
		}
	}

	/**
	 * Renders the contents of the <code><xt>&lt;head&gt;</xt>/<xt>&lt;script&gt;</xt></code> element.
	 *
	 * @param session The current serializer session.
	 * @param w The writer being written to.
	 * @param o The object being serialized.
	 * @throws Exception Any exception can be thrown.
	 */
	protected void script(HtmlDocSerializerSession session, HtmlWriter<?> w, Object o) throws Exception {
		var addSpace = Flag.create();
		for (var s : session.getScript())
			w.sIf(addSpace.getAndSet()).append(3, session.resolveScriptStyle(s)).append('\n'); // Must always append a newline even if whitespace disabled!
		session.forEachWidget(x -> w.sIf(addSpace.getAndSet()).append(3, session.resolveScriptStyle(x.getScript(session.getVarResolver()))).w('\n')); // Must always append a newline even if whitespace disabled!
	}

	/**
	 * Renders the contents of the <code><xt>&lt;head&gt;</xt>/<xt>&lt;style&gt;</xt></code> element.
	 *
	 * @param session The current serializer session.
	 * @param w The writer being written to.
	 * @param o The object being serialized.
	 * @throws Exception Any exception can be thrown.
	 */
	protected void style(HtmlDocSerializerSession session, HtmlWriter<?> w, Object o) throws Exception {
		var addSpace = Flag.create();
		for (var s : session.getStylesheet()) {
			// Resolved like the sibling style/script chrome (request-derived vars refused) and then checked, since the
			// value is written inside a quoted CSS string: an unsafe value is dropped rather than emitted.
			var uri = session.resolveUri(session.resolveScriptStyle(s));
			if (isSafeStylesheetUri(uri))
				w.sIf(addSpace.getAndSet()).append(3, "@import ").q().append(uri).q().appendln(";");
		}
		if (session.isNowrap())
			w.appendln(3, "div.data * {white-space:nowrap;} ");
		for (var s : session.getStyle())
			w.sIf(addSpace.getAndSet()).appendln(3, session.resolveScriptStyle(s));
		session.forEachWidget(x -> w.sIf(addSpace.getAndSet()).appendln(3, session.resolveScriptStyle(x.getStyle(session.getVarResolver()))));
	}

	// A stylesheet URI is written inside a quoted CSS string, so it must not contain a character that ends the string or the
	// element, and an absolute one must be http(s); relative and root-relative references are allowed.
	private static boolean isSafeStylesheetUri(String uri) {
		if (isEmpty(uri))
			return false;
		for (var i = 0; i < uri.length(); i++) {
			var c = uri.charAt(i);
			if (c < 0x20 || c == 0x7f || c == '"' || c == '\\' || c == '<' || c == '>' || c == '\'' || c == '(' || c == ')')
				return false;
		}
		var colon = uri.indexOf(':');
		var slash = uri.indexOf('/');
		if (colon > 0 && (slash == -1 || colon < slash)) {
			var scheme = uri.substring(0, colon);
			return eqic("http", scheme) || eqic("https", scheme);
		}
		return true;
	}
}
