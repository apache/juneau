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
package org.apache.juneau.marshall.xml;

import static org.apache.juneau.commons.utils.Shorts.*;
import static org.apache.juneau.commons.utils.ThrowableUtils.*;

import java.io.*;

import java.util.concurrent.atomic.AtomicReference;
import javax.xml.namespace.*;
import javax.xml.stream.*;
import javax.xml.stream.util.*;

import org.apache.commons.xml.secure.SecureXMLInputFactory;
import org.apache.juneau.marshall.parser.*;

/**
 * Wrapper class around a {@link XMLStreamReader}.
 *
 * <p>
 * The purpose is to encapsulate the reader with the {@link ParserPipe} object so that it can be retrieved for
 * debugging purposes.
 *
 * <h2 class='section'>See Also:</h2><ul>
 * 	<li class='link'><a class="doclink" href="https://juneau.apache.org/docs/topics/XmlSupport">XML</a>
 * </ul>
 */
@SuppressWarnings({
	"resource" // pipe field is owned by the caller's parser session; the Reader it supplies is consumed by XMLInputFactory and not owned here.
})
public class XmlReader implements XMLStreamReader, Positionable {

	private static final AtomicReference<Boolean> shareable = new AtomicReference<>();

	private final ParserPipe pipe;
	private final XMLStreamReader sr;

	/**
	 * Constructor.
	 *
	 * @param pipe The parser input.
	 * 	<br>Must not be <jk>null</jk>.
	 * @param validating The value for the {@link XMLInputFactory#IS_VALIDATING} setting.
	 * @param reporter The value for the {@link XMLInputFactory#REPORTER} setting.
	 * 	<br>Can be <jk>null</jk> (the factory's default reporter is used).
	 * @param resolver The value for the {@link XMLInputFactory#RESOLVER} setting.
	 * 	<br>Can be <jk>null</jk> (the factory's default resolver is used).
	 * @param eventAllocator The value for the {@link XMLInputFactory#ALLOCATOR} setting.
	 * 	<br>Can be <jk>null</jk> (the factory's default event allocator is used).
	 * @throws IOException Thrown by underlying I/O.
	 * @throws XMLStreamException Thrown by underlying XML stream.
	 */
	protected XmlReader(ParserPipe pipe, boolean validating, XMLReporter reporter, XMLResolver resolver, XMLEventAllocator eventAllocator) throws IOException, XMLStreamException {
		this(pipe, () -> newFactory(validating, reporter, resolver, eventAllocator));
	}

	/**
	 * Constructor that obtains a configured factory from the specified supplier.
	 *
	 * <p>
	 * The supplier is called inside the same exception handling as the stream creation, so a failure to build the
	 * factory is reported exactly as a failure to create the reader.  A shared factory must not be modified.
	 *
	 * @param pipe The parser input.
	 * 	<br>Must not be <jk>null</jk>.
	 * @param factory Supplies the fully-configured factory used to create the underlying stream reader.
	 * 	<br>Must not be <jk>null</jk>.
	 * @throws IOException Thrown by underlying I/O.
	 * @throws XMLStreamException Thrown by underlying XML stream.
	 */
	XmlReader(ParserPipe pipe, java.util.function.Supplier<XMLInputFactory> factory) throws IOException, XMLStreamException {
		this.pipe = pipe;
		try {
			Reader r = pipe.getBufferedReader();
			sr = factory.get().createXMLStreamReader(r);
			sr.nextTag();
			pipe.setPositionable(this);
		} catch (Exception e) {
			throw castException(IOException.class, e);
		}
	}

	private static final String MAX_ELEMENT_DEPTH_PROPERTY = "http://www.oracle.com/xml/jaxp/properties/maxElementDepth";

	// Finite bound well above the default shared maxParseDepth (500).
	private static final int MAX_ELEMENT_DEPTH = 10_000;

	/**
	 * Creates and configures a hardened input factory.
	 *
	 * @param validating The value for the {@link XMLInputFactory#IS_VALIDATING} setting.
	 * @param reporter The value for the {@link XMLInputFactory#REPORTER} setting.  Can be <jk>null</jk>.
	 * @param resolver The value for the {@link XMLInputFactory#RESOLVER} setting.  Can be <jk>null</jk>.
	 * @param eventAllocator The value for the {@link XMLInputFactory#ALLOCATOR} setting.  Can be <jk>null</jk>.
	 * @return A new factory.
	 */
	static XMLInputFactory newFactory(boolean validating, XMLReporter reporter, XMLResolver resolver, XMLEventAllocator eventAllocator) {
		var factory = SecureXMLInputFactory.newInstance();
		factory.setProperty(XMLInputFactory.IS_VALIDATING, validating);
		factory.setProperty(XMLInputFactory.IS_COALESCING, true);
		if (factory.isPropertySupported(XMLInputFactory.REPORTER) && nn(reporter))
			factory.setProperty(XMLInputFactory.REPORTER, reporter);
		if (factory.isPropertySupported(XMLInputFactory.RESOLVER) && nn(resolver))
			factory.setProperty(XMLInputFactory.RESOLVER, resolver);
		if (factory.isPropertySupported(XMLInputFactory.ALLOCATOR) && nn(eventAllocator))
			factory.setProperty(XMLInputFactory.ALLOCATOR, eventAllocator);
		raiseMaxElementDepth(factory);
		return factory;
	}

	/**
	 * Raises the JAXP element-depth limit so that the shared parse-depth guard in {@link ParserSession} fires first.
	 *
	 * <p>
	 * Newer JDKs cap element depth at 100 by default, which is below the shared limit and would otherwise surface a
	 * JDK-specific error.  Implementations that don't support the property (e.g. Woodstox) are left alone; the shared
	 * guard still applies to them.
	 */
	private static void raiseMaxElementDepth(XMLInputFactory factory) {
		try {
			factory.setProperty(MAX_ELEMENT_DEPTH_PROPERTY, MAX_ELEMENT_DEPTH);
		} catch (IllegalArgumentException e) {
			// Property not supported by this StAX implementation.
		}
	}

	/**
	 * Returns <jk>true</jk> if the StAX implementation that {@link SecureXMLInputFactory} wraps is known to allow
	 * concurrent calls to <c>createXMLStreamReader</c> once the factory has been configured.
	 *
	 * <p>
	 * The secure factory hides the implementation behind a wrapper, so the check is made against the factory that
	 * {@link XMLInputFactory#newInstance()} returns, which is the one being wrapped.  The answer is computed once.
	 *
	 * @return <jk>true</jk> if the factory can be shared between threads.
	 */
	static boolean isShareable() {
		var b = shareable.get();
		if (b == null) {
			b = isShareable(XMLInputFactory.newInstance());
			shareable.set(b);
		}
		return b;
	}

	/**
	 * Returns <jk>true</jk> if the specified factory is a known thread-safe implementation.
	 *
	 * <p>
	 * Only the JDK's built-in implementation and Woodstox are known to be safe; any other StAX implementation is
	 * assumed not to be and gets a fresh factory per parse.
	 *
	 * @param factory The factory to check.
	 * @return <jk>true</jk> if the factory can be shared between threads.
	 */
	static boolean isShareable(XMLInputFactory factory) {
		var n = factory.getClass().getName();
		return n.startsWith("com.sun.xml.internal.stream.") || n.startsWith("com.ctc.wstx.");
	}

	@Override /* Overridden from XMLStreamReader */
	public void close() throws XMLStreamException {
		sr.close();
	}

	@Override /* Overridden from XMLStreamReader */
	public int getAttributeCount() { return sr.getAttributeCount(); }

	@Override /* Overridden from XMLStreamReader */
	public String getAttributeLocalName(int index) {
		return sr.getAttributeLocalName(index);
	}

	@Override /* Overridden from XMLStreamReader */
	public QName getAttributeName(int index) {
		return sr.getAttributeName(index);
	}

	@Override /* Overridden from XMLStreamReader */
	public String getAttributeNamespace(int index) {
		return sr.getAttributeNamespace(index);
	}

	@Override /* Overridden from XMLStreamReader */
	public String getAttributePrefix(int index) {
		return sr.getAttributePrefix(index);
	}

	@Override /* Overridden from XMLStreamReader */
	public String getAttributeType(int index) {
		return sr.getAttributeType(index);
	}

	@Override /* Overridden from XMLStreamReader */
	public String getAttributeValue(int index) {
		return sr.getAttributeValue(index);
	}

	@Override /* Overridden from XMLStreamReader */
	public String getAttributeValue(String namespaceURI, String localName) {
		return sr.getAttributeValue(namespaceURI, localName);
	}

	@Override /* Overridden from XMLStreamReader */
	public String getCharacterEncodingScheme() { return sr.getCharacterEncodingScheme(); }

	@Override /* Overridden from XMLStreamReader */
	public String getElementText() throws XMLStreamException { return sr.getElementText(); }

	@Override /* Overridden from XMLStreamReader */
	public String getEncoding() { return sr.getEncoding(); }

	@Override /* Overridden from XMLStreamReader */
	public int getEventType() { return sr.getEventType(); }

	@Override /* Overridden from XMLStreamReader */
	public String getLocalName() { return sr.getLocalName(); }

	@Override /* Overridden from XMLStreamReader */
	public Location getLocation() { return sr.getLocation(); }

	@Override /* Overridden from XMLStreamReader */
	public QName getName() { return sr.getName(); }

	@Override /* Overridden from XMLStreamReader */
	public NamespaceContext getNamespaceContext() { return sr.getNamespaceContext(); }

	@Override /* Overridden from XMLStreamReader */
	public int getNamespaceCount() { return sr.getNamespaceCount(); }

	@Override /* Overridden from XMLStreamReader */
	public String getNamespacePrefix(int index) {
		return sr.getNamespacePrefix(index);
	}

	@Override /* Overridden from XMLStreamReader */
	public String getNamespaceURI() { return sr.getNamespaceURI(); }

	@Override /* Overridden from XMLStreamReader */
	public String getNamespaceURI(int index) {
		return sr.getNamespaceURI(index);
	}

	@Override /* Overridden from XMLStreamReader */
	public String getNamespaceURI(String prefix) {
		return sr.getNamespaceURI(prefix);
	}

	@Override /* Overridden from XMLStreamReader */
	public String getPIData() { return sr.getPIData(); }

	/**
	 * Returns the pipe passed into the constructor.
	 *
	 * @return The pipe passed into the constructor.
	 */
	public ParserPipe getPipe() { return pipe; }

	@Override /* Overridden from XMLStreamReader */
	public String getPITarget() { return sr.getPITarget(); }

	@Override /* Overridden from Positionable */
	public Position getPosition() {
		var l = getLocation();
		return new Position(l.getLineNumber(), l.getColumnNumber());
	}

	@Override /* Overridden from XMLStreamReader */
	public String getPrefix() { return sr.getPrefix(); }

	@Override /* Overridden from XMLStreamReader */
	public Object getProperty(String name) throws IllegalArgumentException {
		return sr.getProperty(name);
	}

	@Override /* Overridden from XMLStreamReader */
	public String getText() { return sr.getText(); }

	@Override /* Overridden from XMLStreamReader */
	public char[] getTextCharacters() { return sr.getTextCharacters(); }

	@Override /* Overridden from XMLStreamReader */
	public int getTextCharacters(int sourceStart, char[] target, int targetStart, int length) throws XMLStreamException {
		return sr.getTextCharacters(sourceStart, target, targetStart, length);
	}

	@Override /* Overridden from XMLStreamReader */
	public int getTextLength() { return sr.getTextLength(); }

	@Override /* Overridden from XMLStreamReader */
	public int getTextStart() { return sr.getTextStart(); }

	@Override /* Overridden from XMLStreamReader */
	public String getVersion() { return sr.getVersion(); }

	@Override /* Overridden from XMLStreamReader */
	public boolean hasName() {
		return sr.hasName();
	}

	@Override /* Overridden from XMLStreamReader */
	public boolean hasNext() throws XMLStreamException {
		return sr.hasNext();
	}

	@Override /* Overridden from XMLStreamReader */
	public boolean hasText() {
		return sr.hasText();
	}

	@Override /* Overridden from XMLStreamReader */
	public boolean isAttributeSpecified(int index) {
		return sr.isAttributeSpecified(index);
	}

	@Override /* Overridden from XMLStreamReader */
	public boolean isCharacters() { return sr.isCharacters(); }

	@Override /* Overridden from XMLStreamReader */
	public boolean isEndElement() { return sr.isEndElement(); }

	@Override /* Overridden from XMLStreamReader */
	public boolean isStandalone() { return sr.isStandalone(); }

	@Override /* Overridden from XMLStreamReader */
	public boolean isStartElement() { return sr.isStartElement(); }

	@Override /* Overridden from XMLStreamReader */
	public boolean isWhiteSpace() { return sr.isWhiteSpace(); }

	@Override /* Overridden from XMLStreamReader */
	public int next() throws XMLStreamException {
		return sr.next();
	}

	@Override /* Overridden from XMLStreamReader */
	public int nextTag() throws XMLStreamException {
		return sr.nextTag();
	}

	@Override /* Overridden from XMLStreamReader */
	public void require(int type, String namespaceURI, String localName) throws XMLStreamException {
		sr.require(type, namespaceURI, localName);
	}

	@Override /* Overridden from XMLStreamReader */
	public boolean standaloneSet() {
		return sr.standaloneSet();
	}
}