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

import static org.apache.juneau.commons.utils.CollectionUtils.*;
import static org.apache.juneau.commons.utils.Shorts.*;
import static org.apache.juneau.commons.utils.StringUtils.*;
import static org.apache.juneau.marshall.jena.Constants.*;

import java.io.*;
import java.util.*;
import java.util.concurrent.atomic.*;

import org.apache.jena.rdf.model.*;
import org.apache.jena.rdf.model.Property;
import org.apache.jena.riot.*;
import org.apache.jena.riot.lang.*;
import org.apache.jena.sparql.util.Context;
import org.apache.juneau.commons.bean.*;
import org.apache.juneau.commons.reflect.*;
import org.apache.juneau.marshall.*;
import org.apache.juneau.marshall.collections.*;
import org.apache.juneau.marshall.parser.*;
import org.apache.juneau.marshall.swap.spi.*;
import org.apache.juneau.marshall.xml.*;

import com.apicatalog.jsonld.JsonLdOptions;

/**
 * Session object that lives for the duration of a single use of {@link RdfParser}.
 *
 * <h2 class='section'>Notes:</h2><ul>
 * 	<li class='warn'>This class is not thread safe and is typically discarded after one use.
 * </ul>
 *
 * <h2 class='section'>See Also:</h2><ul>
 * 	<li class='link'>{doc jmr.RdfDetails}

 * </ul>
 */
@SuppressWarnings({
	"java:S138", // RDF parsing requires complex dispatch logic
	"java:S3776", // Cognitive complexity - RDF graph traversal is inherently complex
	"java:S6541", // Brain method - RDF graph-to-POJO conversion requires complex dispatch
	"rawtypes", // Raw types necessary for generic type handling
	"unchecked" // Type erasure requires unchecked casts
})
public class RdfParserSession extends ReaderParserSession {

	/**
	 * Builder class.
	 */
	public static class Builder extends ReaderParserSession.Builder<Builder> {

		private final RdfParser ctx;

		/**
		 * Constructor
		 *
		 * @param ctx The context creating this session.
		 * 	<br>Cannot be <jk>null</jk>.
		 */
		protected Builder(RdfParser ctx) {
			super(ctx);
			this.ctx = ctx;
		}

		@Override
		public RdfParserSession build() {
			return new RdfParserSession(this);
		}

	}

	/**
	 * Creates a new builder for this object.
	 *
	 * @param ctx The context creating this session.
	 * 	<br>Cannot be <jk>null</jk>.
	 * @return A new builder.
	 */
	public static Builder create(RdfParser ctx) {
		return new Builder(ctx);
	}

	private final Model model;
	private final Property pRoot;
	private final Property pValue;
	private final Property pType;
	private final Property pRdfType;
	private final Lang lang;
	private final RdfParser ctx;
	private final Set<Resource> urisVisited = st();

	/**
	 * Constructor.
	 *
	 * @param builder The builder for this object.
	 * 	<br>Cannot be <jk>null</jk>.
	 */
	protected RdfParserSession(Builder builder) {
		super(builder);
		ctx = builder.ctx;
		model = ModelFactory.createDefaultModel();
		addModelPrefix(ctx.getJuneauNs());
		addModelPrefix(ctx.getJuneauBpNs());
		pRdfType = model.createProperty("http://www.w3.org/1999/02/22-rdf-syntax-ns#type");
		pRoot = model.createProperty(ctx.getJuneauNs().getUri(), "root");
		pType = model.createProperty(ctx.getJuneauBpNs().getUri(), "_type");
		pValue = model.createProperty(ctx.getJuneauNs().getUri(), "value");

		// Map legacy language names to RIOT Lang
		var langName = ctx.getLanguage();
		lang = toLang(langName);
		if (lang == null)
			throw isex("Unknown RDF language: %s", langName);
	}

	/**
	 * Creates the RIOT context used for parsing, restricting JSON-LD to local documents unless remote contexts are allowed.
	 */
	static Context parserContext(boolean allowRemoteContexts) {
		var c = Context.create();
		if (! allowRemoteContexts) {
			var o = new JsonLdOptions();
			o.setDocumentLoader(RdfNoNetworkDocumentLoader.INSTANCE);
			c.set(LangJSONLD11.JSONLD_OPTIONS, o);
		}
		return c;
	}

	/**
	 * Returns <jk>true</jk> if the XML document's type declaration names an external DTD or declares an external entity.
	 *
	 * <p>
	 * Only the prolog is scanned.  The XML declaration, comments, processing instructions and internal entity
	 * declarations are allowed, and scanning stops at the root element, so markup inside comments, CDATA sections or
	 * the document body is never treated as a type declaration.
	 *
	 * @param s The XML document.  Must not be <jk>null</jk>.
	 * @return <jk>true</jk> if the prolog contains an external DTD or entity declaration.
	 */
	// Package-private (not private) for white-box testing.
	static boolean hasExternalDoctype(String s) {
		var n = s.length();
		var i = s.startsWith("\uFEFF") ? 1 : 0;
		while (i < n) {
			i = skipXmlWs(s, i);
			if (s.startsWith("<?", i))
				i = indexAfter(s, "?>", i + 2);
			else if (s.startsWith("<!--", i))
				i = indexAfter(s, "-->", i + 4);
			else if (s.startsWith("<!DOCTYPE", i))
				return isExternalDoctype(s, i + 9);
			else
				return false;
		}
		return false;
	}

	// Scans a DOCTYPE starting just after "<!DOCTYPE": its external id, then each declaration in the internal subset.
	private static boolean isExternalDoctype(String s, int start) {
		var n = s.length();
		var i = skipXmlWs(s, skipXmlName(s, skipXmlWs(s, start)));
		if (isExternalId(s, i))
			return true;
		if (i >= n || s.charAt(i) != '[')
			return false;
		return hasExternalDeclaration(s, i + 1);
	}

	// Scans a sequence of markup declarations (an internal subset, or the replacement text of a parameter entity).
	private static boolean hasExternalDeclaration(String s, int start) {
		var n = s.length();
		var i = start;
		while (i < n) {
			i = skipXmlWs(s, i);
			if (i >= n || s.charAt(i) == ']')
				return false;
			if (s.startsWith("<!--", i)) {
				i = indexAfter(s, "-->", i + 4);
			} else if (s.startsWith("<?", i)) {
				i = indexAfter(s, "?>", i + 2);
			} else if (s.startsWith("<!ENTITY", i)) {
				var j = skipXmlWs(s, i + 8);
				var parameter = j < n && s.charAt(j) == '%';
				if (parameter)
					j = skipXmlWs(s, j + 1);
				j = skipXmlWs(s, skipXmlName(s, j));
				if (isExternalId(s, j))
					return true;
				// The replacement text of a parameter entity is itself parsed as declarations when the entity is referenced.
				if (parameter && j < n && (s.charAt(j) == '"' || s.charAt(j) == '\'')) {
					var end = s.indexOf(s.charAt(j), j + 1);
					if (end > 0 && hasExternalDeclaration(decodeCharRefs(s.substring(j + 1, end)), 0))
						return true;
				}
				i = indexAfterDecl(s, j);
			} else if (s.charAt(i) == '<') {
				i = indexAfterDecl(s, i + 1);
			} else {
				i++;  // Parameter-entity reference.
			}
		}
		return false;
	}

	// Expands numeric character references, which are resolved when an entity value is declared.
	private static String decodeCharRefs(String s) {
		if (s.indexOf("&#") < 0)
			return s;
		var sb = new StringBuilder();
		var n = s.length();
		var i = 0;
		while (i < n) {
			var semi = s.startsWith("&#", i) ? s.indexOf(';', i) : -1;
			if (semi > 0) {
				var hex = s.startsWith("&#x", i);
				var cp = parseCodePoint(s.substring(i + (hex ? 3 : 2), semi), hex ? 16 : 10);
				if (cp >= 0) {
					sb.appendCodePoint(cp);
					i = semi + 1;
					continue;
				}
			}
			sb.append(s.charAt(i++));
		}
		return sb.toString();
	}

	private static int parseCodePoint(String digits, int radix) {
		try {
			var cp = Integer.parseInt(digits, radix);
			return Character.isValidCodePoint(cp) ? cp : -1;
		} catch (@SuppressWarnings("unused") NumberFormatException e) {
			return -1;
		}
	}

	private static boolean isExternalId(String s, int i) {
		return isXmlKeyword(s, i, "SYSTEM") || isXmlKeyword(s, i, "PUBLIC");
	}

	private static boolean isXmlKeyword(String s, int i, String keyword) {
		if (! s.startsWith(keyword, i))
			return false;
		var j = i + keyword.length();
		return j >= s.length() || isXmlWs(s.charAt(j)) || s.charAt(j) == '"' || s.charAt(j) == '\'';
	}

	// Index just past the '>' closing a markup declaration, skipping quoted literals.
	private static int indexAfterDecl(String s, int i) {
		var n = s.length();
		while (i < n) {
			var c = s.charAt(i);
			if (c == '"' || c == '\'') {
				var end = s.indexOf(c, i + 1);
				i = end < 0 ? n : end + 1;
			} else if (c == '>') {
				return i + 1;
			} else {
				i++;
			}
		}
		return n;
	}

	private static int indexAfter(String s, String terminator, int i) {
		var end = s.indexOf(terminator, i);
		return end < 0 ? s.length() : end + terminator.length();
	}

	private static int skipXmlName(String s, int i) {
		var n = s.length();
		while (i < n) {
			var c = s.charAt(i);
			if (isXmlWs(c) || c == '[' || c == '>' || c == '"' || c == '\'' || c == '%')
				break;
			i++;
		}
		return i;
	}

	private static int skipXmlWs(String s, int i) {
		var n = s.length();
		while (i < n && isXmlWs(s.charAt(i)))
			i++;
		return i;
	}

	private static boolean isXmlWs(char c) {
		return c == ' ' || c == '\t' || c == '\r' || c == '\n';
	}

	// Package-private (not private) for white-box testing.
	static Lang toLang(String langName) {
		var lang = RDFLanguages.nameToLang(langName);
		if (lang != null)
			return lang;
		if (eq(langName, "RDF/PROTO"))
			return Lang.RDFPROTO;
		return null;
	}

	private final void addModelPrefix(Namespace ns) {
		model.setNsPrefix(ns.getName(), ns.getUri());
	}

	/**
	 * Decodes the specified string.
	 * If {@link RdfParser#RDF_trimWhitespace} is <jk>true</jk>, the resulting string is trimmed before decoding.
	 * If {@link #isTrimStrings()} is <jk>true</jk>, the resulting string is trimmed after decoding.
	 */
	// Package-private (not private) for white-box testing.
	String decodeString(Object o) {
		if (o == null)
			return null;
		var s = o.toString();
		if (s.isEmpty())
			return s;
		if (isTrimWhitespace())
			s = s.trim();
		s = XmlUtils.decode(s, null);
		if (isTrimStrings())
			s = s.trim();
		return s;
	}

	/*
	 * Finds the roots in the model using either the "root" property to identify it,
	 * 	or by resorting to scanning the model for all nodes with no incoming predicates.
	 */
	// Package-private (not private) for white-box testing.
	List<Resource> getRoots(Model m) {
		var l = new LinkedList<Resource>();

		// First try to find the root using the "http://www.apache.org/juneau/root" property.
		var root = m.createProperty(getJuneauNs().getUri(), "root");
		for (ResIterator i = m.listResourcesWithProperty(root); i.hasNext();)
			l.add(i.next());

		if (! l.isEmpty())
			return l;

		// Otherwise, we need to find all resources that aren't objects.
		// We want to explicitly ignore statements where the subject
		// and object are the same node.
		var objects = new HashSet<RDFNode>();
		for (StmtIterator i = m.listStatements(); i.hasNext();) {
			var st = i.next();
			var subject = st.getSubject();
			var object = st.getObject();
			if (object.isResource() && neq(object, subject))
				objects.add(object);
		}
		for (ResIterator i = m.listSubjects(); i.hasNext();) {
			var r = i.next();
			if (! objects.contains(r))
				l.add(r);
		}
		return l;
	}

	// Package-private (not private) for white-box testing.
	Object getValue(RDFNode n, Object outer) throws ParseException {
		if (n.isLiteral())
			return n.asLiteral().getValue();
		if (n.isResource()) { // HTT: RDFNode has only two concrete kinds (Literal, Resource); this is always true once isLiteral() is false.
			var st = n.asResource().getProperty(pValue);
			if (nn(st)) {
				n = st.getObject();
				if (n.isLiteral())
					return n.asLiteral().getValue();
				return readAnything(object(), st.getObject(), outer, null);
			}
		}
		throw new ParseException(this, "Unknown value type for node '%s'", n);
	}

	// Package-private (not private) for white-box testing.
	boolean isBag(RDFNode n) {
		if (n.isResource()) {
			var st = n.asResource().getProperty(pRdfType);
			if (nn(st))
				return eq(RDF_BAG, st.getResource().getURI());
		}
		return false;
	}

	// Package-private (not private) for white-box testing.
	boolean isMultiValuedCollections(BeanPropertyMeta pMeta) {
		var bpRdf = getRdfBeanPropertyMeta(pMeta);

		if (bpRdf.getCollectionFormat() != RdfCollectionFormat.DEFAULT)
			return bpRdf.getCollectionFormat() == RdfCollectionFormat.MULTI_VALUED;

		return getCollectionFormat() == RdfCollectionFormat.MULTI_VALUED;
	}

	// Package-private (not private) for white-box testing.
	boolean isSeq(RDFNode n) {
		if (n.isResource()) {
			var st = n.asResource().getProperty(pRdfType);
			if (nn(st))
				return eq(RDF_SEQ, st.getResource().getURI());
		}
		return false;
	}

	// Package-private (not private) for white-box testing.
	<T> T readAnything(ClassMeta<?> eType, RDFNode n, Object outer, BeanPropertyMeta pMeta) throws ParseException {
		enterParseDepth();
		try {
			return readAnythingImpl(eType, n, outer, pMeta);
		} finally {
			exitParseDepth();
		}
	}

	private <T> T readAnythingImpl(ClassMeta<?> eType, RDFNode n, Object outer, BeanPropertyMeta pMeta) throws ParseException {

		if (eType == null)
			eType = object();
		var swap = (ObjectSwap<T,Object>)eType.getSwap(this);
		var builder = (BuilderSwap<T,Object>)eType.getBuilderSwap(this);
		ClassMeta<?> sType;
		if (nn(builder))
			sType = builder.getBuilderClassMeta(this);
		else if (nn(swap))
			sType = swap.getSwapClassMeta(this);
		else
			sType = eType;

		if (sType.isOptional())
			return (T)o(readAnything(eType.getElementType(), n, outer, pMeta));

		setCurrentClass(sType);

		if (! sType.canCreateNewInstance(outer) && n.isResource()) {
			var st = n.asResource().getProperty(pType);
			if (nn(st)) {
				var c = st.getLiteral().getString();
				var tcm = getClassMeta(c, pMeta, eType);
				if (nn(tcm))
					sType = eType = tcm;
			}
		}

		Object o = null;
		if (n.isResource() && eq(n.asResource().getURI(), RDF_NIL)) {
			// Do nothing.  Leave o == null.
		} else if (sType.isObject()) {
			if (n.isLiteral()) {
				o = n.asLiteral().getValue();
				if (o instanceof String o2) {
					o = decodeString(o2);
				}
			} else if (n.isResource()) { // HTT: RDFNode has only two concrete kinds (Literal, Resource); this is always true once isLiteral() (above) is false -- the else below is defensive dead code.
				var r = n.asResource();
				if (! urisVisited.add(r))
					o = r.getURI();
				else if (nn(r.getProperty(pValue))) {
					o = readAnything(object(), n.asResource().getProperty(pValue).getObject(), outer, null);
				} else if (isSeq(r)) {
					o = new JsonList(this);
					readIntoCollection(r.as(Seq.class), (Collection)o, sType, pMeta);
				} else if (isBag(r)) {
					o = new JsonList(this);
					readIntoCollection(r.as(Bag.class), (Collection)o, sType, pMeta);
				} else if (r.canAs(RDFList.class)) {
					o = new JsonList(this);
					readIntoCollection(r.as(RDFList.class), (Collection)o, sType, pMeta);
				} else {
					// If it has a URI and no child properties, we interpret this as an
					// external resource, and convert it to just a URL.
					var uri = r.getURI();
					if (nn(uri) && ! r.listProperties().hasNext()) {
						o = r.getURI();
					} else {
						var m2 = new JsonMap(this);
						readIntoMap(r, m2, null, null, pMeta);
						o = cast(m2, pMeta, eType);
					}
				}
			} else { // HTT: unreachable -- n is always Literal or Resource; see guard above.
				throw new ParseException(this, "Unrecognized node type '%s' for object", n); // HTT: unreachable -- see guard above.
			}
		} else if (nn(builder)) {
			var r = n.asResource();
			if (! urisVisited.add(r))
				return null;
			var bm = toBeanMap(builder.create(this, eType));
			o = builder.build(this, checkRequired(readIntoBeanMap(r, bm)).getBean(), eType);
		} else if (sType.canCreateNewBean(outer)) {
			var r = n.asResource();
			if (! urisVisited.add(r))
				return null;
			var bm = newBeanMap(outer, sType.inner());
			o = checkRequired(readIntoBeanMap(r, bm)).getBean();
		} else if (sType.isMap()) {
			var r = n.asResource();
			if (! urisVisited.add(r))
				return null;
			var m = (sType.canCreateNewInstance(outer) ? (Map)sType.newInstance(outer) : newGenericMap(sType));
			o = readIntoMap(r, m, eType.getKeyType(), eType.getValueType(), pMeta);
		} else if (sType.isCollectionOrArray() || sType.isArgs()) { // HTT: isArgs() requires method-argument list ClassMeta; not reachable through public parse() API -- always false here.
			if (sType.isArray() || sType.isArgs()) // HTT: isArgs() requires method-argument list ClassMeta; not reachable through public parse() API -- always false here.
				o = list();
			else
				o = (sType.canCreateNewInstance(outer) ? (Collection<?>)sType.newInstance(outer) : new JsonList(this));
			var r = n.asResource();
			if (! urisVisited.add(r))
				return null;
			if (isSeq(r)) {
				readIntoCollection(r.as(Seq.class), (Collection)o, sType, pMeta);
			} else if (isBag(r)) {
				readIntoCollection(r.as(Bag.class), (Collection)o, sType, pMeta);
			} else if (r.canAs(RDFList.class)) {
				readIntoCollection(r.as(RDFList.class), (Collection)o, sType, pMeta);
			} else {
				throw new ParseException(this, "Unrecognized node type '%s' for collection", n);
			}
			if (sType.isArray() || sType.isArgs()) // HTT: isArgs() requires method-argument list ClassMeta; not reachable through public parse() API -- always false here.
				o = toArray(sType, (Collection)o);
		} else if (sType.isCharSequence()) {
			o = decodeString(getValue(n, outer));
		} else if (sType.isChar()) {
			o = parseCharacter(decodeString(getValue(n, outer)));
		} else if (sType.isNumber()) {
			o = parseNumber(getValue(n, outer).toString(), (Class<? extends Number>)sType.inner());
		} else if (sType.isBoolean()) {
			o = convertToType(getValue(n, outer), boolean.class);
		} else if (sType.isUri() && n.isResource()) {
			// RDF URIs must be reconstructed from the resource's URI string (not from a literal),
			// so this branch is kept here to fire before the temporal/scalar coercion fallbacks.
			o = sType.newInstanceFromString(outer, decodeString(n.asResource().getURI()));
		} else if (sType.isDate()) {
			o = readDate(getValue(n, outer).toString(), sType);
		} else if (sType.isCalendar()) {
			o = readCalendar(getValue(n, outer).toString(), sType);
		} else if (sType.isTemporal()) {
			o = readTemporal(getValue(n, outer).toString(), sType);
		} else if (sType.isDuration()) {
			o = readDuration(getValue(n, outer).toString());
		} else if (sType.isPeriod()) {
			o = readPeriod(getValue(n, outer).toString());
		} else if (sType.canCreateNewInstanceFromString(outer)) {
			o = sType.newInstanceFromString(outer, decodeString(getValue(n, outer)));
		} else if (n.isResource()) {
			var r = n.asResource();
			var m = newGenericMap(sType);
			readIntoMap(r, m, sType.getKeyType(), sType.getValueType(), pMeta);
			if (m.containsKey(getBeanTypePropertyName(eType)))
				o = cast((MarshalledMap)m, pMeta, eType);
			else if (nn(sType.getProxyInvocationHandler()))
				o = checkRequired(newBeanMap(outer, sType.inner()).load(m)).getBean();
			else
				throw new ParseException(this, "Class '%s' could not be instantiated.  Reason: '%s'", cn(sType), sType.getNotABeanReason());
		} else {
			throw new ParseException(this, "Class '%s' could not be instantiated.  Reason: '%s'", cn(sType), sType.getNotABeanReason());
		}

		if (nn(swap) && nn(o))
			o = unswap(swap, o, eType);

		if (nn(outer))
			setParent(eType, o, outer);

		return (T)o;
	}

	// Package-private (not private) for white-box testing.
	<T> BeanMap<T> readIntoBeanMap(Resource r2, BeanMap<T> m) throws ParseException {
		var bm = m.getMeta();
		var rbm = getRdfBeanMeta(bm);
		if (rbm.hasBeanUri() && nn(r2.getURI()))
			rbm.getBeanUriProperty().set(m, null, r2.getURI());
		for (StmtIterator i = r2.listProperties(); i.hasNext();) {
			var st = i.next();
			var p = st.getPredicate();
			var key = decodeString(p.getLocalName());
			var pMeta = m.getPropertyMeta(key);
			setCurrentProperty(pMeta);
			if (nn(pMeta)) {
				var o = st.getObject();
				var cm = (ClassMeta<?>) pMeta.getBeanInfo();
				if (cm.isCollectionOrArray() && isMultiValuedCollections(pMeta)) {
					var et = cm.getElementType();
					var value = readAnything(et, o, m.getBean(false), pMeta);
					setName(et, value, key);
					try {
						pMeta.add(m, key, value);
					} catch (BeanRuntimeException e) {
						onBeanSetterException(pMeta, e);
						throw e;
					}
				} else {
					var value = readAnything(cm, o, m.getBean(false), pMeta);
					setName(cm, value, key);
					try {
						pMeta.set(m, key, value);
					} catch (BeanRuntimeException e) {
						onBeanSetterException(pMeta, e);
						throw e;
					}
				}
			} else if (neq(p, pRoot) && neq(p, pType)) {
				var o = st.getObject();
				var value = readAnything(object(), o, m.getBean(false), null);
				onUnknownProperty(key, m, value);
			}
			setCurrentProperty(null);
		}
		return m;
	}

	// Package-private (not private) for white-box testing.
	<E> Collection<E> readIntoCollection(Container c, Collection<E> l, ClassMeta<?> type, BeanPropertyMeta pMeta) throws ParseException {
		int argIndex = 0;
		for (NodeIterator ni = c.iterator(); ni.hasNext();) {
			E e = (E)readAnything(type.isArgs() ? type.getArg(argIndex++) : type.getElementType(), ni.next(), l, pMeta); // HTT: isArgs() requires method-argument list ClassMeta; not reachable through public parse() API.
			l.add(e);
		}
		return l;
	}

	// Package-private (not private) for white-box testing.
	<E> Collection<E> readIntoCollection(RDFList list, Collection<E> l, ClassMeta<?> type, BeanPropertyMeta pMeta) throws ParseException {
		int argIndex = 0;
		var visited = new HashSet<RDFNode>();
		var current = list;
		while (nn(current) && ! current.isEmpty()) {
			if (! visited.add(current))
				throw new ParseException(this, "Circular list reference encountered.");
			E e = (E)readAnything(type.isArgs() ? type.getArg(argIndex++) : type.getElementType(), current.getHead(), l, pMeta); // HTT: isArgs() requires method-argument list ClassMeta; not reachable through public parse() API.
			l.add(e);
			current = current.getTail();
		}
		return l;
	}

	// Package-private (not private) for white-box testing.
	<K,V> Map<K,V> readIntoMap(Resource r, Map<K,V> m, ClassMeta<K> keyType, ClassMeta<V> valueType, BeanPropertyMeta pMeta) throws ParseException {
		// Add URI as "uri" to generic maps.
		if (nn(r.getURI())) {
			var uri = convertAttrToType(m, "uri", keyType);
			var value = convertAttrToType(m, r.getURI(), valueType);
			m.put(uri, value);
		}
		// RDF statements are unordered, so give unsorted maps a repeatable entry order by reading the statements in key order.
		var statements = r.listProperties().toList();
		if (! (m instanceof SortedMap))
			statements.sort(Comparator.comparing(st -> st.getPredicate().getLocalName()));
		for (var st : statements) {
			var p = st.getPredicate();
			var key = p.getLocalName();
			if (! (eq(key, "root") && eq(p.getNameSpace(), getJuneauNs().getUri()))) {
				key = decodeString(key);
				var o = st.getObject();
				var key2 = convertAttrToType(m, key, keyType);
				V value = readAnything(valueType, o, m, pMeta);
				setName(valueType, value, key);
				m.put(key2, value);
			}

		}
		return m;
	}

	@Override /* Overridden from ReaderParserSession */
	protected <T> T doRead(ParserPipe pipe, ClassMeta<T> type) throws IOException, ParseException, ExecutableException {

		// RDFDataMgr.read accepts StringReader; use RDFParser for Reader input
		var content = pipe.asString();
		if ((lang == Lang.RDFXML || lang == Lang.TRIX) && hasExternalDoctype(content))
			throw new ParseException(this, "External DTD and entity declarations are not supported.");
		RDFParser.fromString(content, lang)
			.base("http://unknown/")
			.context(parserContext(ctx.allowRemoteContexts))
			.parse(model);

		var roots = getRoots(model);

		// Special case where we're parsing a loose collection of resources.
		if (isLooseCollections() && type.isCollectionOrArray()) {
			Collection c;
			if (type.isArray() || type.isArgs()) // HTT: isArgs() requires method-argument list ClassMeta; not reachable through public parse() API.
				c = list();
			else
				c = (type.canCreateNewInstance(getOuter()) ? (Collection<?>)type.newInstance(getOuter()) : new JsonList(this));

			var argIndex = new AtomicInteger(0);
			var c2 = c;
			roots.forEach(x -> c2.add(readAnything(type.isArgs() ? type.getArg(argIndex.getAndIncrement()) : type.getElementType(), x, getOuter(), null))); // HTT: isArgs() guard -- same constraint as above.

			if (type.isArray() || type.isArgs()) // HTT: isArgs() guard -- same constraint as above.
				return (T)toArray(type, c);
			return (T)c;
		}

		if (roots.isEmpty())
			return type.isOptional() ? (T)oe() : null;

		if (roots.size() > 1)
			throw new ParseException(this, "Too many root nodes found in model:  %s", roots.size());
		var resource = roots.get(0);

		return readAnything(type, resource, getOuter(), null);
	}

	/**
	 * RDF format for representing collections and arrays.
	 *
	 * @see RdfParser.Builder#collectionFormat(RdfCollectionFormat)
	 * @return
	 * 	RDF format for representing collections and arrays.
	 */
	protected final RdfCollectionFormat getCollectionFormat() { return ctx.getCollectionFormat(); }

	/**
	 * All Jena-related configuration properties.
	 *
	 * @return
	 * 	A map of all Jena-related configuration properties.
	 */
	protected final Map<String,Object> getJenaSettings() { return ctx.getJenaSettings(); }

	/**
	 * Default XML namespace for bean properties.
	 *
	 * @see RdfParser.Builder#juneauBpNs(Namespace)
	 * @return
	 * 	Default XML namespace for bean properties.
	 */
	protected final Namespace getJuneauBpNs() { return ctx.getJuneauBpNs(); }

	/**
	 * XML namespace for Juneau properties.
	 *
	 * @see RdfParser.Builder#juneauNs(Namespace)
	 * @return
	 * 	XML namespace for Juneau properties.
	 */
	protected final Namespace getJuneauNs() { return ctx.getJuneauNs(); }

	/**
	 * RDF language.
	 *
	 * @see RdfParser.Builder#language(String)
	 * @return
	 * 	The RDF language to use.
	 */
	protected final String getLanguage() { return ctx.getLanguage(); }

	/**
	 * Returns the language-specific metadata on the specified bean.
	 *
	 * @param bm The bean to return the metadata on.
	 * @return The metadata.
	 */
	protected RdfBeanMeta getRdfBeanMeta(BeanMeta<?> bm) {
		return ctx.getRdfBeanMeta(bm);
	}

	/**
	 * Returns the language-specific metadata on the specified bean property.
	 *
	 * @param bpm The bean property to return the metadata on.
	 * @return The metadata.
	 */
	protected RdfBeanPropertyMeta getRdfBeanPropertyMeta(BeanPropertyMeta bpm) {
		return ctx.getRdfBeanPropertyMeta(bpm);
	}

	/**
	 * Returns the language-specific metadata on the specified class.
	 *
	 * @param cm The class to return the metadata on.
	 * @return The metadata.
	 */
	protected RdfClassMeta getRdfClassMeta(ClassMeta<?> cm) {
		return ctx.getRdfClassMeta(cm);
	}

	/**
	 * Returns the language-specific metadata on the specified bean property.
	 *
	 * @param bpm The bean property to return the metadata on.
	 * @return The metadata.
	 */
	protected XmlBeanPropertyMeta getXmlBeanPropertyMeta(BeanPropertyMeta bpm) {
		return ctx.getXmlBeanPropertyMeta(bpm);
	}

	/**
	 * Collections should be serialized and parsed as loose collections.
	 *
	 * @see RdfParser.Builder#looseCollections()
	 * @return
	 * 	<jk>true</jk> if collections of resources are handled as loose collections of resources in RDF instead of
	 * 	resources that are children of an RDF collection (e.g. Sequence, Bag).
	 */
	protected final boolean isLooseCollections() { return ctx.isLooseCollections(); }

	/**
	 * Trim whitespace from text elements.
	 *
	 * @see RdfParser.Builder#trimWhitespace()
	 * @return
	 * 	<jk>true</jk> if whitespace in text elements will be automatically trimmed.
	 */
	protected final boolean isTrimWhitespace() { return ctx.isTrimWhitespace(); }
}
