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
package org.apache.juneau.marshall.soap;

import static org.apache.juneau.commons.utils.Shorts.*;

import java.util.*;
import java.util.concurrent.*;

import org.apache.juneau.commons.bean.*;
import org.apache.juneau.commons.collections.*;
import org.apache.juneau.marshall.*;
import org.apache.juneau.marshall.xml.*;

/**
 * Serializes POJOs to HTTP responses as XML+SOAP.
 *
 * <h2 class='topic'>Media types</h2>
 *
 * Handles <c>Accept</c> types:  <bc>text/xml+soap</bc>
 * <p>
 * Produces <c>Content-Type</c> types:  <bc>text/xml+soap</bc>
 *
 * <h2 class='topic'>Description</h2>
 *
 * Essentially the same output as {@link XmlDocSerializer}, except wrapped in a standard SOAP envelope.
 *
 * <h2 class='section'>Notes:</h2><ul>
 * 	<li class='note'>This class is thread safe and reusable.
 * </ul>
 *
 */
@SuppressWarnings({
	"java:S110", // Inheritance depth acceptable for this class hierarchy
	"java:S1192", // Duplicated literals (argument/property names) read more clearly inline than as constants
	"java:S9149" // Per-format static factories intentionally shadow the parent's.
})
public class SoapXmlSerializer extends XmlSerializer implements SoapXmlMetaProvider {

	/**
	 * Builder class.
	 */
	public static class Builder extends XmlSerializer.Builder<Builder> {

		private static final Cache<HashKey,SoapXmlSerializer> CACHE = Cache.of(HashKey.class, SoapXmlSerializer.class).build();

		private String soapAction;

		/**
		 * Constructor, default settings.
		 */
		protected Builder() {
			produces("text/xml");
			accept("text/xml+soap");
			soapAction = "http://www.w3.org/2003/05/soap-envelope";
		}

		/**
		 * Copy constructor.
		 *
		 * @param copyFrom The builder to copy from.
		 * 	<br>Cannot be <jk>null</jk>.
		 */
		protected Builder(Builder copyFrom) {
			super(reqnn("copyFrom", copyFrom));
			soapAction = copyFrom.soapAction;
		}

		/**
		 * Copy constructor.
		 *
		 * @param copyFrom The bean to copy from.
		 * 	<br>Cannot be <jk>null</jk>.
		 */
		protected Builder(SoapXmlSerializer copyFrom) {
			super(reqnn("copyFrom", copyFrom));
			soapAction = copyFrom.soapAction;
		}

		@Override /* Overridden from Context.Builder<?> */
		public SoapXmlSerializer build() {
			return cache(CACHE).build(SoapXmlSerializer.class);
		}

		@Override /* Overridden from Context.Builder<?> */
		public Builder copy() {
			return new Builder(this);
		}

		@Override /* Overridden from Context.Builder<?> */
		public HashKey hashKey() {
			// @formatter:off
			return HashKey.of(
				super.hashKey(),
				soapAction
			);
			// @formatter:on
		}

		/**
		 * The <c>SOAPAction</c> HTTP header value to set on responses.
		 *
		 * @param value
		 * 	The new value for this property.
		 * 	<br>The default is <js>"http://www.w3.org/2003/05/soap-envelope"</js>.
		 * 	<br>Cannot be <jk>null</jk>.
		 * 	<br>Cannot contain carriage-return or line-feed characters.
		 * @return This object.
		 * @throws IllegalArgumentException If the value contains a carriage-return or line-feed character.
		 */
		public Builder soapAction(String value) {
			reqnn("value", value);
			if (value.indexOf('\r') != -1 || value.indexOf('\n') != -1)
				throw iaex("SOAPAction value must not contain line-break characters.");
			soapAction = value;
			return this;
		}


	}

	/**
	 * Creates a new builder for this object.
	 *
	 * @return A new builder.
	 */
	public static Builder create() {
		return new Builder();
	}

	final String soapAction;

	private final Map<ClassMeta<?>,SoapXmlClassMeta> soapXmlClassMetas = new ConcurrentHashMap<>();
	private final Map<BeanPropertyMeta,SoapXmlBeanPropertyMeta> soapXmlBeanPropertyMetas = new ConcurrentHashMap<>();

	/**
	 * Constructor.
	 *
	 * @param builder The builder for this object.
	 */
	public SoapXmlSerializer(Builder builder) {
		super(builder);
		soapAction = builder.soapAction;
	}

	@Override /* Overridden from Context */
	public Builder copy() {
		return new Builder(this);
	}

	@Override /* Overridden from Context */
	public SoapXmlSerializerSession.Builder createSession() {
		return SoapXmlSerializerSession.create(this);
	}

	@Override /* Overridden from Context */
	public SoapXmlSerializerSession getSession() { return createSession().build(); }

	/**
	 * The SOAPAction HTTP header value to set on responses.
	 *
	 * @see Builder#soapAction(String)
	 * @return
	 * 	The SOAPAction HTTP header value to set on responses.
	 */
	public String getSoapAction() { return soapAction; }

	@Override /* Overridden from SoapXmlMetaProvider */
	public SoapXmlBeanPropertyMeta getSoapXmlBeanPropertyMeta(BeanPropertyMeta bpm) {
		if (bpm == null)
			return SoapXmlBeanPropertyMeta.DEFAULT;
		return soapXmlBeanPropertyMetas.computeIfAbsent(bpm, k -> new SoapXmlBeanPropertyMeta(k.getDelegateFor(), this));
	}

	@Override /* Overridden from SoapXmlMetaProvider */
	public SoapXmlClassMeta getSoapXmlClassMeta(ClassMeta<?> cm) {
		return soapXmlClassMetas.computeIfAbsent(cm, k -> new SoapXmlClassMeta(k, this));
	}

	@Override /* Overridden from XmlSerializer */
	protected FluentMap<String,Object> properties() {
		return super.properties()
			.a("soapAction", soapAction);
	}
}