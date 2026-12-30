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
package org.apache.juneau.a.rttests;

import static java.util.Collections.*;
import static org.apache.juneau.XmlTestUtils.*;
import static org.apache.juneau.commons.utils.Shorts.*;
import static org.apache.juneau.commons.utils.StringUtils.*;

import java.lang.reflect.*;
import java.util.*;
import java.util.function.*;
import java.util.regex.*;

import org.apache.juneau.marshall.parser.*;
import org.apache.juneau.marshall.serializer.*;
import org.apache.juneau.marshall.xml.*;

@SuppressWarnings({
	"java:S101", // Underscore test-type naming (e.g. sibling ComboRoundTrip_Tester classes) is an established Juneau convention.
	"unchecked" // Cast from Object to T in round-trip test infra
})
public class RoundTrip_Tester {

	public static Builder create(int index, String label) {
		return new Builder().index(index).label(label);
	}

	public static class Builder {

		private int index;
		public Builder index(int value) { index = value; return this; }

		private String label;
		public Builder label(String value) { label = value; return this; }

		private Serializer.Builder<?> s;
		public Builder serializer(Serializer.Builder<?> value) { s = value; return this; }

		private Parser.Builder<?> p;
		public Builder parser(Parser.Builder<?> value) { p = value; return this; }

		private boolean validateXmlWhitespace;
		public Builder validateXmlWhitespace() { validateXmlWhitespace = true; return this; }

		private boolean returnOriginalObject;
		public Builder returnOriginalObject() { returnOriginalObject = true; return this; }

		private boolean rejectIdentityLeaks;
		/** Fails serialization when text output contains an object identity hash such as <c>Bean@1a2b3c</c>, an or array type tag. */
		public Builder rejectIdentityLeaks() { rejectIdentityLeaks = true; return this; }

		private boolean validateXml;
		public Builder validateXml() { validateXml = true; return this; }

		private boolean debug;
		public Builder debug() { debug = true; return this; }

		private Map<Class<?>,Class<?>> implClasses = emptyMap();
		public Builder implClasses(Map<Class<?>,Class<?>> value) { implClasses = value; return this; }

		private Class<?>[] pojoSwaps = a();
		public Builder pojoSwaps(Class<?>...value) { pojoSwaps = value; return this; }

		private Class<?>[] dictionary = a();
		public Builder dictionary(Class<?>...value) { dictionary = value; return this; }

		private Class<?>[] annotatedClasses = a();
		public Builder annotatedClasses(Class<?>...value) { annotatedClasses = value; return this; }

		private Predicate<Object> skipIf;
		/** Skip round-trip when the predicate returns true for the test object. */
		public Builder skipIf(Predicate<Object> value) { skipIf = value; return this; }

		private boolean ignoreErrors;
		/** If true, silently return the original object when the round-trip throws any exception. */
		public Builder ignoreErrors() { ignoreErrors = true; return this; }

		public RoundTrip_Tester build() {
			return new RoundTrip_Tester(this);
		}
	}

	protected String label;
	protected Serializer s;
	protected Parser p;
	private final boolean validateXmlWhitespace;
	protected boolean returnOriginalObject;
	private final boolean rejectIdentityLeaks;
	private static final Pattern IDENTITY_LEAK = Pattern.compile("@[0-9a-f]{5,}|\\[[BIJDLC]@|\\[L[^;]+;@");
	private final boolean validateXml;
	public boolean debug;
	private final Predicate<Object> skipIf;
	private final boolean ignoreErrors;

	private RoundTrip_Tester(Builder b) {
		label = "[" + b.index + "] " + b.label;

		var bs = b.s;
		var bp = o(b.p);

		if (! (b.implClasses.isEmpty() && b.pojoSwaps.length == 0 && b.dictionary.length == 0 && b.annotatedClasses.length == 0)) {
			bs = bs.copy();
			bp = bp.map(Parser.Builder::copy);
			for (var e : b.implClasses.entrySet()) {
				bs.implClass(e.getKey(), e.getValue());
				bp.ifPresent(x -> x.implClass(e.getKey(), e.getValue()));
			}
			bs.swaps(b.pojoSwaps).beanDictionary(b.dictionary).applyAnnotations(b.annotatedClasses);
			bp.ifPresent(x -> x.swaps(b.pojoSwaps).beanDictionary(b.dictionary).applyAnnotations(b.annotatedClasses));
		}

		s = bs.build();
		p = bp.map(Parser.Builder::build).orElse(null);
		validateXmlWhitespace = b.validateXmlWhitespace;
		validateXml = b.validateXml;
		returnOriginalObject = b.returnOriginalObject;
		rejectIdentityLeaks = b.rejectIdentityLeaks;
		debug = b.debug;
		skipIf = b.skipIf;
		ignoreErrors = b.ignoreErrors;
	}

	public <T> T roundTrip(T object, Type c, Type...args) throws Exception {
		if (skipIf != null && skipIf.test(object))
			return object;
		try {
			var out = serialize(object, s);
			if (p == null)
				return object;
			var o = (T)p.read(out, c, args);
			return (returnOriginalObject ? object : o);
		} catch (Exception e) {
			if (ignoreErrors) return object;
			throw e;
		}
	}

	public <T> T roundTrip(T object) throws Exception {
		return roundTrip(object, s, p);
	}

	public <T> T roundTrip(T object, Serializer serializer, Parser parser) throws Exception {
		if (skipIf != null && skipIf.test(object))
			return object;
		try {
			var out = serialize(object, serializer);
			if (parser == null)
				return object;
			var o = (T)parser.read(out,  object == null ? Object.class : object.getClass());
			return (returnOriginalObject ? object : o);
		} catch (Exception e) {
			if (ignoreErrors) return object;
			throw e;
		}
	}

	public Serializer getSerializer() {
		return s;
	}

	public Parser getParser() {
		return p;
	}

	public boolean isValidationOnly() {
		return returnOriginalObject;
	}

	/** Returns true if this tester would skip the given object (roundTrip returns original unchanged). */
	public boolean wouldSkip(Object o) {
		return skipIf != null && skipIf.test(o);
	}

	@SuppressWarnings({
		"java:S106" // Test harness diagnostic output, gated behind the debug flag; mirrors juneau-bct's Assertion.java precedent.
	})
	public <T> Object serialize(T object, Serializer s) throws Exception {

		Object out;
		if (s.isWriterSerializer())
			out = ((WriterSerializer)s).write(object);
		else {
			out = ((OutputStreamSerializer)s).write(object);
		}

		if (debug)
			System.err.println("Serialized contents from ["+label+"]...\n---START---\n" + (out instanceof byte[] byteArray ? toReadableBytes(byteArray) : out) + "\n---END---\n"); // NOT DEBUG

		if (rejectIdentityLeaks && out instanceof String text && IDENTITY_LEAK.matcher(text).find())
			throw new AssertionError("Serialized output from [" + label + "] contains an object identity leak: " + text);

		if (validateXmlWhitespace)
			checkXmlWhitespace(out.toString());

		if (validateXml) {
			var xs = ((XmlSerializer)s).copy().ws().ns().addNamespaceUrisToRoot().build();
			checkXmlWhitespace(xs.write(object));
		}

		return out;
	}
}