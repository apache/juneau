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
package org.apache.juneau.rest.server.auth.saml;

import static org.apache.juneau.commons.utils.IoUtils.inflate;
import static org.apache.juneau.commons.utils.Shorts.*;
import static org.apache.juneau.commons.utils.StringUtils.*;

import java.io.*;
import java.nio.charset.*;
import java.security.*;
import java.util.*;
import java.util.stream.*;

import org.apache.juneau.rest.server.auth.*;

import jakarta.servlet.http.*;

/**
 * {@link AuthFilter} that authenticates requests carrying a SAML 2.0 {@code <samlp:Response>} delivered via
 * the {@link SamlBinding#POST} or {@link SamlBinding#REDIRECT} HTTP binding.
 *
 * <p>
 * The {@link SamlBinding#POST} binding is accepted only on a {@code POST} request and {@link SamlBinding#REDIRECT} only
 * on a {@code GET}.  A response to a request this SP sent must also present the binding cookie (see
 * {@link Builder#bindingCookieName(String)}).
 *
 * <p>
 * On each request this filter:
 * <ol>
 * 	<li>Inspects the URL path against the configured {@code consumerPath} (default {@code /saml/acs}).  If the
 * 		request path does not match, returns {@link Optional#empty()} (filter does not apply).
 * 	<li>For the {@link SamlBinding#POST} binding: reads the {@code SAMLResponse} form parameter and
 * 		base64-decodes it.  For {@link SamlBinding#REDIRECT}: reads the {@code SAMLResponse} query parameter,
 * 		base64-decodes it, and then DEFLATE-inflates (RFC 1951) per OASIS SAML 2.0 Redirect binding rules.
 * 	<li>Delegates to {@link SamlAssertionValidator#validate(String)}, which binds the assertion's bearer
 * 		{@code <SubjectConfirmation>} to the ACS URL configured on the validator.  On success,
 * 		builds an {@link AuthResult} carrying the resolved {@link ClaimsPrincipal}.  On failure, re-throws as
 * 		an {@link AuthenticationException} with a {@code WWW-Authenticate: SAML ...} challenge.
 * </ol>
 *
 * <h2 class='topic'>Roles</h2>
 * <p>
 * If the resolved {@link ClaimsPrincipal} contains a claim whose name equals the configured
 * {@code rolesClaim} (default {@code "roles"}) and whose value is a {@link List} of {@link String}, those role
 * names are populated on the {@link AuthResult}.  Otherwise the role set is empty.
 *
 * <h2 class='topic'>Usage</h2>
 *
 * <p>
 * The validator carries the ACS URL; the request's own URL is never used to decide the expected recipient.
 *
 * <p class='bjava'>
 * 	<jk>var</jk> validator = SamlAssertionValidator.<jsm>create</jsm>()
 * 		.metadataResolver(SamlMetadataResolvers.<jsm>url</jsm>(<js>"https://idp.example.com/metadata"</js>))
 * 		.spEntityId(<js>"https://sp.example.com"</js>)
 * 		.expectedIssuer(<js>"https://idp.example.com"</js>)
 * 		.recipient(<js>"https://sp.example.com/saml/acs"</js>)
 * 		.build();
 *
 * 	AuthFilterChain.<jsm>create</jsm>(<jv>bs</jv>)
 * 		.append(SamlAuthFilter.<jsm>create</jsm>()
 * 			.consumerPath(<js>"/saml/acs"</js>)
 * 			.binding(SamlBinding.<jsf>POST</jsf>)
 * 			.validator(<jv>validator</jv>)
 * 			.build())
 * 		.build();
 * </p>
 *
 * <h2 class='section'>See Also:</h2>
 * <ul>
 * 	<li class='jc'>{@link SamlAssertionValidator}
 * 	<li class='jc'>{@link SamlBinding}
 * 	<li class='link'><a class="doclink" href="https://docs.oasis-open.org/security/saml/v2.0/saml-bindings-2.0-os.pdf">SAML 2.0 Bindings (OASIS)</a>
 * 	<li class='link'><a class="doclink" href="https://juneau.apache.org/docs/topics/AuthFilterFramework">AuthN Filter Framework — Servlet-Layer Authentication</a>
 * </ul>
 *
 * @since 10.0.0
 */
@SuppressWarnings({
	"java:S1192" // Duplicate string literals are SAML attribute names and HTTP header values; intentional
})
public class SamlAuthFilter extends AuthFilter {

	private static final String DEFAULT_CONSUMER_PATH = "/saml/acs";
	private static final String DEFAULT_ROLES_CLAIM = "roles";
	private static final String DEFAULT_BINDING_COOKIE = "SAML_LOGIN";
	private static final String SAML_RESPONSE_PARAM = "SAMLResponse";

	/**
	 * Default ceiling on the number of decompressed bytes accepted from a REDIRECT-binding
	 * {@code SAMLResponse} (1 MiB).
	 */
	public static final long DEFAULT_MAX_INFLATED_BYTES = 1L * 1024 * 1024;

	/**
	 * Default ceiling on the decompressed-to-compressed size ratio accepted from a REDIRECT-binding
	 * {@code SAMLResponse}.
	 */
	public static final int DEFAULT_MAX_INFLATE_RATIO = 100;

	/**
	 * Static creator.
	 *
	 * @return A new builder.
	 */
	public static Builder create() {
		return new Builder();
	}

	/**
	 * Builder for {@link SamlAuthFilter}.
	 */
	public static class Builder {
		private SamlAssertionValidator validator;
		private SamlBinding binding = SamlBinding.POST;
		private String consumerPath = DEFAULT_CONSUMER_PATH;
		private String rolesClaim = DEFAULT_ROLES_CLAIM;
		private String realm = "saml";
		private String bindingCookieName = DEFAULT_BINDING_COOKIE;
		private long maxInflatedBytes = DEFAULT_MAX_INFLATED_BYTES;
		private int maxInflateRatio = DEFAULT_MAX_INFLATE_RATIO;

		/** Constructor. */
		protected Builder() {}

		/**
		 * Sets the SAML assertion validator.
		 *
		 * @param value The validator.  Must not be <jk>null</jk>.
		 * @return This object.
		 */
		public Builder validator(SamlAssertionValidator value) {
			validator = reqnn("value", value);
			return this;
		}

		/**
		 * Sets the SAML binding the filter listens for.  Defaults to {@link SamlBinding#POST}.
		 *
		 * @param value The binding.  Must not be <jk>null</jk>.
		 * @return This object.
		 */
		public Builder binding(SamlBinding value) {
			binding = reqnn("value", value);
			return this;
		}

		/**
		 * Sets the request path that carries the SAML assertion.  Defaults to {@code /saml/acs}.
		 *
		 * @param value The request path.  Must not be <jk>null</jk> or blank.
		 * @return This object.
		 */
		public Builder consumerPath(String value) {
			consumerPath = reqnb("value", value);
			return this;
		}

		/**
		 * Sets the claim name used to extract roles from the resolved {@link ClaimsPrincipal}.
		 *
		 * @param value The claim name.  Must not be <jk>null</jk> or blank.
		 * @return This object.
		 */
		public Builder rolesClaim(String value) {
			rolesClaim = reqnb("value", value);
			return this;
		}

		/**
		 * Sets the {@code WWW-Authenticate: SAML realm="<value>"} challenge realm.
		 *
		 * @param value The realm.  Must not be <jk>null</jk> or blank.
		 * @return This object.
		 */
		public Builder realm(String value) {
			realm = reqnb("value", value);
			return this;
		}

		/**
		 * Sets the name of the cookie that carries the browser-binding secret returned by
		 * {@link SamlAssertionValidator#rememberAuthnRequest(String)}.  Defaults to {@code SAML_LOGIN}.
		 *
		 * <p>
		 * The application sets this cookie (see {@link SamlAuthFilter#startLogin(HttpServletResponse, String)}) when it
		 * starts a login, and the filter passes its value to the validator along with the response.
		 *
		 * @param value The cookie name.  Must not be <jk>null</jk> or blank.
		 * @return This object.
		 */
		public Builder bindingCookieName(String value) {
			bindingCookieName = reqnb("value", value);
			return this;
		}

		/**
		 * Sets the ceiling on the number of decompressed bytes accepted from a {@link SamlBinding#REDIRECT}
		 * {@code SAMLResponse}.  Defaults to {@link SamlAuthFilter#DEFAULT_MAX_INFLATED_BYTES}.
		 *
		 * <p>
		 * A REDIRECT-binding {@code SAMLResponse} is DEFLATE-compressed in transit, so a small query-string
		 * payload can expand to a much larger document.  Decompression stops and the request is rejected once
		 * the running output exceeds this cap, so a highly-compressible payload cannot drive an unbounded
		 * allocation.  A value {@code <= 0} disables the absolute cap (the ratio guard still applies).
		 *
		 * @param value The maximum decompressed size in bytes.
		 * @return This object.
		 */
		public Builder maxInflatedBytes(long value) {
			maxInflatedBytes = value;
			return this;
		}

		/**
		 * Sets the ceiling on the decompressed-to-compressed size ratio accepted from a
		 * {@link SamlBinding#REDIRECT} {@code SAMLResponse}.  Defaults to
		 * {@link SamlAuthFilter#DEFAULT_MAX_INFLATE_RATIO}.
		 *
		 * <p>
		 * This guard catches a highly-compressible payload even when the absolute
		 * {@link #maxInflatedBytes(long) byte cap} is generous.  A value {@code <= 0} disables the ratio guard.
		 *
		 * @param value The maximum output-to-input ratio.
		 * @return This object.
		 */
		public Builder maxInflateRatio(int value) {
			maxInflateRatio = value;
			return this;
		}

		/**
		 * Builds the filter.
		 *
		 * @return A new {@link SamlAuthFilter}.
		 */
		public SamlAuthFilter build() {
			if (validator == null)
				throw new IllegalStateException("SamlAuthFilter requires a SamlAssertionValidator");
			return new SamlAuthFilter(this);
		}
	}

	private final SamlAssertionValidator validator;
	private final SamlBinding binding;
	private final String consumerPath;
	private final String rolesClaim;
	private final String challenge;
	private final String bindingCookieName;
	private final long maxInflatedBytes;
	private final int maxInflateRatio;

	/**
	 * Constructor.
	 *
	 * @param b The builder to read configuration from.
	 */
	protected SamlAuthFilter(Builder b) {
		this.validator = b.validator;
		this.binding = b.binding;
		this.consumerPath = b.consumerPath;
		this.rolesClaim = b.rolesClaim;
		this.bindingCookieName = b.bindingCookieName;
		this.challenge = "SAML realm=\"" + b.realm + "\"";
		this.maxInflatedBytes = b.maxInflatedBytes;
		this.maxInflateRatio = b.maxInflateRatio;
	}

	@Override /* Overridden from AuthFilter */
	public Optional<AuthResult> authenticate(HttpServletRequest req) throws AuthenticationException {
		if (!matchesPath(req) || !matchesMethod(req))
			return oe();
		var raw = req.getParameter(SAML_RESPONSE_PARAM);
		if (isEmpty(raw))
			return oe();
		var xml = decodeSamlResponse(raw);
		var principal = runValidator(xml, bindingCookie(req));
		return o(AuthResult.of(principal, extractRoles(principal)));
	}

	/**
	 * Registers an outgoing authentication request and sends the browser-binding cookie that this filter checks on
	 * the response.
	 *
	 * <p>
	 * Call this when redirecting the browser to the identity provider, passing the {@code ID} attribute of the
	 * {@code <AuthnRequest>} being sent.  The method calls {@link SamlAssertionValidator#rememberAuthnRequest(String)}
	 * and adds a cookie named by {@link Builder#bindingCookieName(String)} carrying the returned secret.
	 *
	 * <p>
	 * Cookie attributes:
	 * <ul>
	 * 	<li>{@code Secure} and {@code HttpOnly}: the value is never needed by page scripts and is sent only over HTTPS.
	 * 	<li>{@code SameSite=None}: the POST binding delivers the response as a cross-site form post from the identity
	 * 		provider, and browsers omit {@code Lax} and {@code Strict} cookies on that request.  {@code None} requires
	 * 		{@code Secure}.
	 * 	<li>{@code Path=/}: the ACS URL as seen by the browser includes the context and servlet paths, which this filter
	 * 		does not know, so the cookie is scoped to the whole site.
	 * 	<li>{@code Max-Age}: the validator's request lifetime, see {@link SamlAssertionValidator.Builder#authnRequestTtl(java.time.Duration)}.
	 * </ul>
	 *
	 * <p class='bjava'>
	 * 	<jv>filter</jv>.startLogin(<jv>res</jv>, <jv>authnRequestId</jv>);
	 * 	<jv>res</jv>.sendRedirect(<jv>idpUrlCarryingTheRequest</jv>);
	 * </p>
	 *
	 * @param res The response being sent to the browser.  Must not be <jk>null</jk>.
	 * @param requestId The {@code ID} attribute of the outgoing {@code <AuthnRequest>}.  Must not be <jk>null</jk> or blank.
	 * @throws IllegalStateException If the validator's store cannot accept more outstanding requests.
	 */
	public void startLogin(HttpServletResponse res, String requestId) {
		var secret = validator.rememberAuthnRequest(requestId);
		var c = new Cookie(bindingCookieName, secret);
		c.setSecure(true);
		c.setHttpOnly(true);
		c.setPath("/");
		c.setMaxAge((int)Math.min(Integer.MAX_VALUE, validator.getAuthnRequestTtl().toSeconds()));
		c.setAttribute("SameSite", "None");
		res.addCookie(c);
	}

	// The POST binding is delivered by a form post and the REDIRECT binding by a GET; other methods are not accepted.
	private boolean matchesMethod(HttpServletRequest req) {
		return eq(binding == SamlBinding.POST ? "POST" : "GET", req.getMethod());
	}

	private String bindingCookie(HttpServletRequest req) {
		var cookies = req.getCookies();
		if (cookies != null)
			for (var c : cookies)
				if (eq(bindingCookieName, c.getName()))
					return c.getValue();
		return null;
	}

	private boolean matchesPath(HttpServletRequest req) {
		var p = req.getPathInfo();
		var s = p != null ? p : req.getServletPath();
		return s != null && eq(s, consumerPath);
	}

	private String decodeSamlResponse(String raw) throws AuthenticationException {
		try {
			byte[] decoded = Base64.getMimeDecoder().decode(raw);
			return switch (binding) {
				// Per SAML 2.0 Redirect binding: raw DEFLATE (no zlib wrapper), decompressed under a hard
				// output-size cap and ratio guard so a compressible payload cannot force an unbounded allocation.
				case REDIRECT -> new String(inflate(decoded, true, maxInflatedBytes, maxInflateRatio), StandardCharsets.UTF_8);
				// Per SAML 2.0 POST binding: the base64-decoded bytes are the raw XML document.
				case POST -> new String(decoded, StandardCharsets.UTF_8);
			};
		} catch (IllegalArgumentException e) {
			throw new AuthenticationException(e, "SAMLResponse parameter is not valid base64")
				.wwwAuthenticate(challenge);
		} catch (IOException e) {
			throw new AuthenticationException(e, "SAMLResponse parameter could not be inflated (REDIRECT binding)")
				.wwwAuthenticate(challenge);
		}
	}

	private Principal runValidator(String xml, String browserBinding) throws AuthenticationException {
		try {
			var p = validator.validate(xml, browserBinding);
			if (p == null)
				throw new AuthenticationException("SAML validator returned null").wwwAuthenticate(challenge);
			return p;
		} catch (AuthenticationException e) {
			var hasChallenge = e.getHeaders().stream()
				.anyMatch(h -> eqic("WWW-Authenticate", h.getName()));
			if (!hasChallenge)
				e.wwwAuthenticate(challenge);
			throw e;
		} catch (RuntimeException e) {
			throw new AuthenticationException(e, "SAML validation failed").wwwAuthenticate(challenge);
		}
	}

	@SuppressWarnings({
		"unchecked" // Type erasure on reflective/generic cast; element type is verified at call site
	})
	private Set<String> extractRoles(Principal principal) {
		if (principal instanceof ClaimsPrincipal principal2) {
			var v = principal2.getClaims().get(rolesClaim);
			if (v instanceof String v1)
				return new HashSet<>(Set.of(v1));
			if (v instanceof List<?> v2) {
				return ((List<Object>) v2).stream()
					.filter(String.class::isInstance)
					.map(String.class::cast)
					.collect(Collectors.toCollection(HashSet::new));
			}
		}
		return Collections.emptySet();
	}
}
