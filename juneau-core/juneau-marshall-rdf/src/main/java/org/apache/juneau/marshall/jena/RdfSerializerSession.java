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
import static org.apache.juneau.commons.utils.IoUtils.*;
import static org.apache.juneau.commons.utils.Shorts.*;
import static org.apache.juneau.commons.utils.StringUtils.*;
import static org.apache.juneau.marshall.jena.Constants.*;

import java.io.*;
import java.util.*;
import java.util.function.*;

import org.apache.jena.rdf.model.*;
import org.apache.jena.riot.*;
import org.apache.jena.vocabulary.*;
import org.apache.juneau.commons.bean.*;
import org.apache.juneau.commons.utils.*;
import org.apache.juneau.marshall.*;
import org.apache.juneau.marshall.html.*;
import org.apache.juneau.marshall.serializer.*;
import org.apache.juneau.marshall.xml.*;

/**
 * Session object that lives for the duration of a single use of {@link RdfSerializer}.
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
	"java:S110", // Deep inheritance inherent to the RDF serializer session hierarchy.
	"java:S1192", // Duplicated literals (argument/property names) read more clearly inline than as constants
	"java:S2176", // Inheritance depth exceeds 5; necessary to participate in the serializer session hierarchy
	"java:S3776", // Cognitive complexity acceptable for RDF serializer session methods
	"java:S6541", // Brain Method complexity acceptable for core RDF serializer dispatch logic
	"rawtypes", // Raw types necessary for generic type handling
	"unchecked" // Type erasure requires unchecked casts
})
public class RdfSerializerSession extends WriterSerializerSession {

	/**
	 * Builder class.
	 */
	public static class Builder extends WriterSerializerSession.Builder<Builder> {

		private final RdfSerializer ctx;

		/**
		 * Constructor
		 *
		 * @param ctx The context creating this session.
		 * 	<br>Cannot be <jk>null</jk>.
		 */
		protected Builder(RdfSerializer ctx) {
			super(reqnn("ctx", ctx));
			this.ctx = ctx;
		}

		@Override
		public RdfSerializerSession build() {
			return new RdfSerializerSession(this);
		}

	}

	/**
	 * Maps RDF writer names to property prefixes that apply to them.
	 */
	// @formatter:off
	static final Map<String,String> LANG_PROP_MAP = mb(String.class, String.class)
		.unmodifiable()
		.add("RDF/XML", "rdfXml.")
		.add("RDF/XML-ABBREV", "rdfXml.")
		.add("N3", "n3.")
		.add("N3-PP", "n3.")
		.add("N3-PLAIN", "n3.")
		.add("N3-TRIPLES", "n3.")
		.add("TURTLE", "n3.")
		.add("N-TRIPLE", "ntriple.")
		.add("JSON-LD", "jsonLd.")
		.add("N-QUADS", "nquads.")
		.add("TRIG", "trig.")
		.add("TRIX", "trix.")
		.add("RDF/JSON", "rdfJson.")
		.build();
	// @formatter:on

	/**
	 * Creates a new builder for this object.
	 *
	 * @param ctx The context creating this session.
	 * 	<br>Cannot be <jk>null</jk>.
	 * @return A new builder.
	 */
	public static Builder create(RdfSerializer ctx) {
		return new Builder(reqnn("ctx", ctx));
	}

	private final Model model;
	private int anonCount;
	private final Property pRoot;
	private final Property pValue;
	private final Lang lang;
	private final RdfSerializer ctx;
	private final Namespace[] namespaces;

	/**
	 * Constructor.
	 *
	 * @param builder The builder for this object.
	 * 	<br>Cannot be <jk>null</jk>.
	 */
	protected RdfSerializerSession(Builder builder) {
		super(builder);
		ctx = builder.ctx;

		model = ModelFactory.createDefaultModel();
		namespaces = ctx.namespaces;
		addModelPrefix(ctx.getJuneauNs());
		addModelPrefix(ctx.getJuneauBpNs());
		for (var ns : this.namespaces)
			addModelPrefix(ns);
		pRoot = model.createProperty(ctx.getJuneauNs().getUri(), "root");
		pValue = model.createProperty(ctx.getJuneauNs().getUri(), "value");

		// Map legacy language names to RIOT Lang (e.g. "N-TRIPLE" -> NTRIPLES)
		var langName = ctx.getLanguage();
		lang = toLang(langName);
		if (lang == null)
			throw rex("Unknown RDF language encountered: '%s'", langName);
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

	/*
	 * Adds the specified namespace as a model prefix.
	 */
	private void addModelPrefix(Namespace ns) {
		model.setNsPrefix(ns.getName(), ns.getUri());
	}

	/**
	 * XML-encoded the specified element name using the {@link XmlUtils#encodeElementName(Object)} method.
	 */
	private String encodeElementName(Object o) {
		return XmlUtils.encodeElementName(toString(o));
	}

	/**
	 * XML-encodes the specified string using the {@link XmlUtils#escapeText(Object)} method.
	 */
	// Package-private (not private) for white-box testing.
	String encodeTextInvalidChars(Object o) {
		if (o == null)
			return null;
		var s = toString(o);
		return XmlUtils.escapeText(s);
	}

	// Only URIs whose scheme is on the same allow-list used by the HTML serializer are written as resources; others are written as plain text.
	static boolean isAllowedUriScheme(String uri) {
		var i = uri.indexOf(':');
		return i > 0 && HtmlSerializer.Builder.DEFAULT_URI_SCHEMES.contains(uri.substring(0, i).toLowerCase(Locale.ROOT));
	}

	private String getUri(Object uri) {
		if (! nn(uri))
			return null;
		return getUriResolver().resolve(uri.toString());
	}

	@SuppressWarnings({
		"null" // Null analysis not applicable to RDF serialization
	})
	private RDFNode writeAnything(Object o, boolean isURI, ClassMeta<?> eType, String attrName, BeanPropertyMeta bpm, Resource parentResource) throws SerializeException {
		var m = model;

		ClassMeta<?> wType = null;            // The wrapped type
		ClassMeta<?> sType;                   // The serialized type

		var aType = push2(attrName, o, eType);  // The actual type

		if (eType == null)
			eType = object();

		// Handle recursion
		if (aType == null) {
			o = null;
			aType = object();
		}

		// Handle Optional values
		if (isOptional(aType)) {
			o = getOptionalValue(o);
			eType = getOptionalType(eType);
			aType = getClassMetaForObject(o, object());
		}

		if (nn(o)) {

			if (aType.isDelegate()) {
				wType = aType;
				aType = (ClassMeta)((Delegate)o).getBeanInfo();
			}

			sType = aType;

			// Swap if necessary
			var swap = aType.getSwap(this);
			if (nn(swap)) {
				o = swap(swap, o);
				sType = swap.getSwapClassMeta(this);

				// If the getSwapClass() method returns Object, we need to figure out
				// the actual type now.
				if (sType.isObject())
					sType = getClassMetaForObject(o);
			}
		} else {
			sType = eType.getSerializedClassMeta(this);
		}

		var typeName = getBeanTypeName(this, eType, aType, bpm);

		RDFNode n = null;

		if (o == null || sType.isChar() && ((Character)o).charValue() == 0) {
			if (nn(bpm)) {
				if (isKeepNullProperties()) // HTT: bpm!=null only reaches this branch via writeBeanMap's checkNull-filtered call site, which only lets a null/NUL value through when isKeepNullProperties() is already true. So whenever this line executes, isKeepNullProperties() is structurally guaranteed true; the false side (leaving n unset) is dead in this call path.
					n = m.createResource(RDF_NIL);
			} else {
				n = m.createResource(RDF_NIL);
			}

		} else if (sType.isUri() || isURI) {
			// RDF URI gate must come before isBean/isMap/isCharSequence: values annotated with Uri (where sType could be String or a bean) need to route through the Resource emission path.  RDF URIs must be absolute to be valid.
			var uri = getUri(o);
			if (isAbsoluteUri(uri) && isAllowedUriScheme(uri))
				n = m.createResource(uri);
			else
				n = m.createLiteral(encodeTextInvalidChars(uri));

		} else if (sType.isBean()) {
			var bm = toBeanMap(o);
			Object uri = null;
			RdfBeanMeta rbm = getRdfBeanMeta(bm.getMeta());
			if (rbm.hasBeanUri())
				uri = rbm.getBeanUriProperty().get(bm, null);
			String uri2 = getUri(uri);
			n = nn(uri2) ? m.createResource(uri2) : anon();
			writeBeanMap(bm, (Resource)n, typeName);

		} else if (sType.isMap() || (nn(wType) && wType.isMap())) { // HTT: 1 residual branch -- the "wType.isMap()" right-hand sub-check is evaluated only when sType.isMap()==false AND nn(wType)==true, but the only concrete Delegate wrapper reaching this far, DelegateMap (internal.DelegateMap#getBeanInfo()), always returns a MAP-category ClassMeta, so sType.isMap() is already true before wType is even consulted; the sub-check's own "true" outcome is therefore never separately exercised (short-circuited away every time). Same root cause as the isCollectionOrArray() check below.
			if (o instanceof BeanMap o2) { // HTT: suspected structurally dead. The only way to reach this else-if with wType!=null is via a Delegate: for BeanMap specifically (which IS a Delegate, and IS a java.util.Map), aType gets reassigned to the WRAPPED bean's own BEAN-category ClassMeta, so sType ends up isBean()==true and dispatches through the EARLIER sType.isBean() branch instead -- this else-if is never reached for a real BeanMap. For the OTHER disjunct (sType.isMap() directly true, e.g. an ordinary Map/JsonMap), `o` is never itself a BeanMap. Flagged, not deleted -- see also RdfStreamSerializerSession, which has the identical pattern (and an empirical confirmation via its o10_stream_serialize_rawBeanMap_direct test).
				Object uri = null; // HTT: unreachable -- see guard above.
				var rbm = getRdfBeanMeta(o2.getMeta()); // HTT: unreachable -- see guard above.
				if (rbm.hasBeanUri()) // HTT: unreachable -- see guard above.
					uri = rbm.getBeanUriProperty().get(o2, null); // HTT: unreachable -- see guard above.
				var uri2 = getUri(uri); // HTT: unreachable -- see guard above.
				n = m.createResource(uri2); // HTT: unreachable -- see guard above.
				writeBeanMap(o2, (Resource)n, typeName); // HTT: unreachable -- see guard above.
			} else { // HTT: the residual "goto" jump instruction that would exit the if-block above is unreachable -- see guard above; every actual invocation takes this else branch directly.
				var m2 = (Map)o;
				n = anon();
				writeMap(m2, (Resource)n, sType);
			}

		} else if (sType.isCollectionOrArray() || (nn(wType) && wType.isCollection())) { // HTT: the "nn(wType) && wType.isCollection()" fallback is suspected structurally dead for the same reason as the isMap() fallback above -- the only concrete Delegate collection wrapper in the codebase, DelegateList (internal.DelegateList#getBeanInfo()), always returns a COLLECTION-category ClassMeta from getBeanInfo(), so sType stays isCollectionOrArray()==true and the left disjunct is always what's satisfied; nn(wType)==true is therefore never actually evaluated at this specific check (short-circuited away). Flagged, not deleted.

			var c = sort(sType.isCollection() ? (Collection)o : toList(sType.inner(), o));
			var f = getCollectionFormat();
			var cRdf = getRdfClassMeta(sType);
			var bpRdf = getRdfBeanPropertyMeta(bpm);

			if (cRdf.getCollectionFormat() != RdfCollectionFormat.DEFAULT)
				f = cRdf.getCollectionFormat();
			if (bpRdf.getCollectionFormat() != RdfCollectionFormat.DEFAULT)
				f = bpRdf.getCollectionFormat();

			if (f == RdfCollectionFormat.MULTI_VALUED) {
				writeToMultiProperties(c, eType, bpm, attrName, parentResource);
			} else {
				n = switch (f) {
					case BAG -> writeToContainer(c, eType, anonContainer(RDF.Bag));
					case LIST -> writeToList(c, eType);
					default -> writeToContainer(c, eType, anonContainer(RDF.Seq));
				};
			}

		} else if (sType.isCharSequence() || sType.isChar()) {
			n = m.createLiteral(encodeTextInvalidChars(o));

		} else if (sType.isNumber() || sType.isBoolean()) {
			if (! isAddLiteralTypes())
				n = m.createLiteral(o.toString());
			else
				n = m.createTypedLiteral(o);

		} else if (sType.isReader()) {
			n = m.createLiteral(encodeTextInvalidChars(read((Reader)o, SerializerSession::handleThrown)));
		} else if (sType.isInputStream()) {
			n = m.createLiteral(encodeTextInvalidChars(read((InputStream)o, SerializerSession::handleThrown)));

		} else {
			n = m.createLiteral(encodeTextInvalidChars(toString(o)));
		}

		pop();

		return n;
	}

	private void writeBeanMap(BeanMap<?> m, Resource r, String typeName) throws SerializeException {
		var l = new ArrayList<BeanPropertyValue>();

		if (nn(typeName)) {
			var pm = m.getMeta().getTypeProperty();
			l.add(new BeanPropertyValue(pm, pm.getName(), typeName, null));
		}

		var checkNull = (Predicate<Object>)(x -> isKeepNullProperties() || nn(x));
		m.forEachValue(checkNull, (pMeta, key, value, thrown) -> l.add(new BeanPropertyValue(pMeta, key, value, thrown)));

		Collections.reverse(l);
		l.forEach(x -> {
			var bpMeta = x.getMeta();
			var cMeta = (ClassMeta<?>) bpMeta.getBeanInfo();
			var bpRdf = getRdfBeanPropertyMeta(bpMeta);
			var bpXml = getXmlBeanPropertyMeta(bpMeta);

			if (bpRdf.isBeanUri())
				return;

			var key = x.getName();
			var value = x.getValue();
			var t = x.getThrown();
			if (nn(t))
				onBeanGetterException(bpMeta, t); // HTT: onBeanGetterException always throws when reached (isIgnoreInvocationExceptionsOnGetters() is false whenever thrown is actually populated), so JaCoCo cannot register full instruction coverage past a call that never returns; same pattern as CborSerializerSession/HjsonSerializerSession.

			if (canIgnoreValue(bpMeta, key, value))
				return;

			var ns = bpRdf.getNamespace();
			if (ns == null && isUseXmlNamespaces())
				ns = bpXml.getNamespace();
			if (ns == null)
				ns = getJuneauBpNs();
			else if (isAutoDetectNamespaces())
				addModelPrefix(ns);

			var p = model.createProperty(ns.getUri(), encodeElementName(key));
			var n = writeAnything(value, bpMeta.isUri(), cMeta, key, bpMeta, r);
			if (nn(n))
				r.addProperty(p, n);
		});
	}

	private void writeMap(Map m, Resource r, ClassMeta<?> type) throws SerializeException {

		m = sort(m);

		var keyType = type.getKeyType();
		var valueType = type.getValueType();

		List<Map.Entry<Object,Object>> l = CollectionUtils.toList(m.entrySet());
		Collections.reverse(l);
		l.forEach(x -> {
			Object value = x.getValue();
			Object key = generalize(x.getKey(), keyType);
			Namespace ns = getJuneauBpNs();
			Property p = model.createProperty(ns.getUri(), encodeElementName(toString(key)));
			RDFNode n = writeAnything(value, false, valueType, toString(key), null, r);
			if (nn(n)) // HTT: writeMap always passes bpm=null to writeAnything, and writeAnything's null-value branch unconditionally assigns n=RDF_NIL when bpm is null (regardless of keepNullProperties) -- so n is never null here; the false side is only reachable when bpm != null (see writeBeanMap's equivalent check). Flagged as suspected structurally-dead code in this call path, not fixed.
				r.addProperty(p, n);
		});
	}

	/**
	 * Creates a blank node with a label that is unique within this session and repeatable between runs, so the order
	 * in which the statements are emitted does not vary from run to run.
	 */
	private Resource anon() {
		return model.createResource(new AnonId("b" + anonCount++));
	}

	private Container anonContainer(Resource type) {
		var r = anon();
		r.addProperty(RDF.type, type);
		return type.equals(RDF.Bag) ? model.getBag(r) : model.getSeq(r);
	}

	private RDFList anonList(List<RDFNode> l) {
		if (l.isEmpty())
			return model.createList();
		RDFNode rest = RDF.nil.inModel(model);
		for (var i = l.size() - 1; i >= 0; i--) {
			var cell = anon();
			cell.addProperty(RDF.first, l.get(i));
			cell.addProperty(RDF.rest, rest);
			rest = cell;
		}
		return rest.as(RDFList.class);
	}

	private Container writeToContainer(Collection c, ClassMeta<?> type, Container list) throws SerializeException {
		var elementType = type.getElementType();
		c.forEach(x -> list.add(writeAnything(x, false, elementType, null, null, null)));
		return list;
	}

	private RDFList writeToList(Collection c, ClassMeta<?> type) throws SerializeException {
		var elementType = type.getElementType();
		List<RDFNode> l = listOfSize(c.size());
		c.forEach(x -> l.add(writeAnything(x, false, elementType, null, null, null)));
		return anonList(l);
	}

	private void writeToMultiProperties(Collection c, ClassMeta<?> sType, BeanPropertyMeta bpm, String attrName, Resource parentResource) throws SerializeException {

		var elementType = sType.getElementType();
		RdfBeanPropertyMeta bpRdf = getRdfBeanPropertyMeta(bpm);
		XmlBeanPropertyMeta bpXml = getXmlBeanPropertyMeta(bpm);

		c.forEach(x -> {
			var ns = bpRdf.getNamespace();
			if (ns == null && isUseXmlNamespaces())
				ns = bpXml.getNamespace();
			if (ns == null)
				ns = getJuneauBpNs();
			else if (isAutoDetectNamespaces())
				addModelPrefix(ns);
			RDFNode n2 = writeAnything(x, false, elementType, null, null, null);
			Property p = model.createProperty(ns.getUri(), encodeElementName(attrName));
			parentResource.addProperty(p, n2);
		});
	}

	@SuppressWarnings({
		"deprecation", // RDFWriter.output(Writer) - RDF uses UTF-8
		"resource" // Resource management handled by Serializer
	})
	@Override /* Overridden from Serializer */
	protected void doWrite(SerializerPipe out, Object o) throws SerializeException {

		var cm = getClassMetaForObject(o);
		if (isLooseCollections() && nn(cm) && cm.isCollectionOrArray()) {
			Collection c = cm.isCollection() ? (Collection)o : toList(cm.inner(), o);
			forEachEntry(c, x -> writeAnything(x, false, object(), "root", null, null));
		} else {
			RDFNode n = writeAnything(o, false, getExpectedRootType(o), "root", null, null);
			// A null node means nothing was produced for the root value; the (empty) model is written as-is.
			if (nn(n)) {
				Resource r;
				if (n.isLiteral()) {
					r = anon();
					r.addProperty(pValue, n);
				} else {
					r = n.asResource();
				}

				if (isAddRootProp())
					r.addProperty(pRoot, "true");
			}
		}

		// Use RDFWriter - build() returns RDFWriter which has output(Writer)
		org.apache.jena.riot.RDFWriter.create()
			.source(model)
			.lang(lang)
			.build()
			.output(out.getWriter());
	}

	/**
	 * RDF format for representing collections and arrays.
	 *
	 * @see RdfSerializer.Builder#collectionFormat(RdfCollectionFormat)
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
	 * @see RdfSerializer.Builder#juneauBpNs(Namespace)
	 * @return
	 * 	The XML namespace to use for bean properties.
	 */
	protected final Namespace getJuneauBpNs() { return ctx.getJuneauBpNs(); }

	/**
	 * XML namespace for Juneau properties.
	 *
	 * @see RdfSerializer.Builder#juneauNs(Namespace)
	 * @return
	 * 	The XML namespace to use for Juneau properties.
	 */
	protected final Namespace getJuneauNs() { return ctx.getJuneauNs(); }

	/**
	 * RDF language.
	 *
	 * @see RdfSerializer.Builder#language(String)
	 * @return
	 * 	The RDF language to use.
	 */
	protected final String getLanguage() { return ctx.getLanguage(); }

	/**
	 * Default namespaces.
	 *
	 * @see RdfSerializer.Builder#namespaces(Namespace...)
	 * @return
	 * 	The default list of namespaces associated with this serializer.
	 */
	protected final Namespace[] getNamespaces() { return ctx.getNamespaces(); }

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
		return bpm == null ? RdfBeanPropertyMeta.DEFAULT : ctx.getRdfBeanPropertyMeta(bpm);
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
		return bpm == null ? XmlBeanPropertyMeta.DEFAULT : ctx.getXmlBeanPropertyMeta(bpm);
	}

	/**
	 * Add XSI data types to non-<c>String</c> literals.
	 *
	 * @see RdfSerializer.Builder#addLiteralTypes()
	 * @return
	 * 	<jk>true</jk> if XSI data types should be added to string literals.
	 */
	protected final boolean isAddLiteralTypes() { return ctx.isAddLiteralTypes(); }

	/**
	 * Add RDF root identifier property to root node.
	 *
	 * @see RdfSerializer.Builder#addRootProperty()
	 * @return
	 * 	<jk>true</jk> if RDF property <c>http://www.apache.org/juneau/root</c> is added with a value of <js>"true"</js>
	 * 	to identify the root node in the graph.
	 */
	protected final boolean isAddRootProp() { return ctx.isAddRootProp(); }

	/**
	 * Auto-detect namespace usage.
	 *
	 * @see RdfSerializer.Builder#disableAutoDetectNamespaces()
	 * @return
	 * 	<jk>true</jk> if namespaces usage should be detected before serialization.
	 */
	protected final boolean isAutoDetectNamespaces() { return ctx.isAutoDetectNamespaces(); }

	/**
	 * Collections should be serialized and parsed as loose collections.
	 *
	 * @see RdfSerializer.Builder#looseCollections()
	 * @return
	 * 	<jk>true</jk> if collections of resources are handled as loose collections of resources in RDF instead of
	 * 	resources that are children of an RDF collection (e.g. Sequence, Bag).
	 */
	protected final boolean isLooseCollections() { return ctx.isLooseCollections(); }

	/**
	 * Reuse XML namespaces when RDF namespaces not specified.
	 *
	 * @see RdfSerializer.Builder#disableUseXmlNamespaces()
	 * @return
	 * 	<jk>true</jk> if namespaces defined using {@link XmlNs @XmlNs} and {@link Xml @Xml} will be inherited by the RDF serializers.
	 * 	<br>Otherwise, namespaces will be defined using {@link RdfNs @RdfNs} and {@link Rdf @Rdf}.
	 */
	protected final boolean isUseXmlNamespaces() { return ctx.isUseXmlNamespaces(); }
}
