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
package org.apache.juneau.commons.http;

import static org.apache.juneau.commons.utils.CollectionUtils.*;
import static org.apache.juneau.commons.utils.Shorts.*;

import java.util.*;
import java.util.function.*;

/**
 * Describes a single type used in content negotiation between an HTTP client and server, as described in
 * Section 14.1 and 14.7 of RFC2616 (the HTTP/1.1 specification).
 *
 * <h2 class='section'>See Also:</h2><ul>
 * 	<li class='link'><a class="doclink" href="https://juneau.apache.org/docs/topics/JuneauRestCommon">juneau-rest-common</a>
 * 	<li class='extlink'><a class="doclink" href="https://www.w3.org/Protocols/rfc2616/rfc2616.html">Hypertext Transfer Protocol -- HTTP/1.1</a>
 * </ul>
 */
public class MediaRange extends MediaType {

	private final NameValuePair[] extensions;
	private final Float qValue;
	private final String string;

	/**
	 * Constructor.
	 *
	 * @param e The parsed media range element.
	 */
	public MediaRange(HeaderElement e) {
		super(e);

		Float qValue2 = 1f;

		// The media type consists of everything up to the q parameter.
		// The q parameter and stuff after is part of the range.
		List<NameValuePair> extensions2 = list();
		boolean foundQ = false;
		for (var p : e.getParameters()) {
			if (eq(p.getName(), "q")) {
				qValue2 = parseQValue(p.getValue());
				foundQ = true;
			} else if (foundQ) {
				extensions2.add(new BasicNameValuePair(p.getName(), p.getValue()));
			}
		}

		this.qValue = qValue2;
		this.extensions = extensions2.toArray(NameValuePair.EMPTY_ARRAY);

		var sb = new StringBuilder().append(super.toString());

		// '1' is equivalent to specifying no qValue. If there's no extensions, then we won't include a qValue.
		if (qValue2.floatValue() == 1.0) {
			if (this.extensions.length > 0) {
				sb.append(";q=").append(qValue);
				Arrays.stream(extensions).forEach(x -> sb.append(';').append(x.getName()).append('=').append(x.getValue()));
			}
		} else {
			sb.append(";q=").append(qValue);
			Arrays.stream(extensions).forEach(x -> sb.append(';').append(x.getName()).append('=').append(x.getValue()));
		}
		string = sb.toString();
	}

	/**
	 * Performs an action on the optional set of custom extensions defined for this type.
	 *
	 * <p>
	 * Values are lowercase and never <jk>null</jk>.
	 *
	 * @param action The action to perform.
	 * @return This object.
	 */
	public MediaRange forEachExtension(Consumer<NameValuePair> action) {
		for (var r : extensions)
			action.accept(r);
		return this;
	}

	@Override /* Overridden from MediaType */
	public MediaRange forEachParameter(Consumer<NameValuePair> action) {
		super.forEachParameter(action);
		return this;
	}

	/**
	 * Returns the optional set of custom extensions defined for this type.
	 *
	 * <p>
	 * Values are lowercase and never <jk>null</jk>.
	 *
	 * @return The optional list of extensions, never <jk>null</jk>.
	 */
	public List<NameValuePair> getExtensions() { return u(l(extensions)); }

	/**
	 * Returns the <js>'q'</js> (quality) value for this type, as described in Section 3.9 of RFC2616.
	 *
	 * <p>
	 * The quality value is a float between <c>0.0</c> (unacceptable) and <c>1.0</c> (most acceptable).
	 *
	 * <p>
	 * If 'q' value doesn't make sense for the context (e.g. this range was extracted from a <js>"content-*"</js>
	 * header, as opposed to <js>"accept-*"</js> header, its value will always be <js>"1"</js>.
	 *
	 * @return The 'q' value for this type, never <jk>null</jk>.
	 */
	public Float getQValue() { return qValue; }

	@Override /* Overridden from Object */
	public String toString() {
		return string;
	}

	@Override /* Overridden from Object */
	public boolean equals(Object o) {
		return o instanceof MediaRange o2 && eq(this, o2, (x, y) -> eq(x.string, y.string));
	}

	@Override /* Overridden from Object */
	public int hashCode() {
		return Objects.hashCode(string);
	}

	// Malformed or non-finite q values fall back to the default weight of 1.
	private static float parseQValue(String value) {
		try {
			var f = Float.parseFloat(value);
			return Float.isNaN(f) || Float.isInfinite(f) ? 1f : f;
		} catch (@SuppressWarnings("unused") NumberFormatException e) {
			return 1f;
		}
	}
}
