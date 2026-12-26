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
package org.apache.juneau.rest.server.auth.oidc.rp;

import static org.apache.juneau.commons.utils.Shorts.*;
import static org.apache.juneau.commons.utils.StringUtils.*;
import static org.apache.juneau.commons.utils.UriUtils.assertSecureOrLoopback;

import java.io.*;
import java.net.*;
import java.nio.charset.*;
import java.security.*;
import java.text.ParseException;
import java.time.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.*;

import org.apache.juneau.rest.server.auth.*;
import org.apache.juneau.rest.auth.oauth.flow.*;
import org.apache.juneau.rest.auth.oauth.oidc.*;

import com.nimbusds.jose.*;
import com.nimbusds.jose.jwk.*;
import com.nimbusds.jose.jwk.source.*;
import com.nimbusds.jose.proc.*;
import com.nimbusds.jwt.*;
import com.nimbusds.jwt.proc.*;
import com.nimbusds.oauth2.sdk.http.*;
import com.nimbusds.oauth2.sdk.id.*;
import com.nimbusds.oauth2.sdk.pkce.*;
import com.nimbusds.oauth2.sdk.token.*;
import com.nimbusds.openid.connect.sdk.*;
import com.nimbusds.openid.connect.sdk.claims.*;
import com.nimbusds.openid.connect.sdk.validators.*;

import jakarta.servlet.http.*;

/**
 * Facade orchestrating an OpenID Connect Authorization-Code-with-PKCE <i>Relying Party</i> login flow on
 * top of the {@code juneau-rest-server-auth-oauth} building blocks.
 *
 * <p>
 * A single instance wires the login / callback / logout endpoints plus the session SPI for one IdP.  The
 * application mounts the three endpoints as explicit {@code @RestGet} methods that delegate to this
 * facade &mdash; there are no auto-mounted servlet routes (URL ownership stays with the app):
 *
 * <p class='bjava'>
 * 	<ja>@Rest</ja>(path=<js>"/auth"</js>)
 * 	<jk>public class</jk> LoginResource <jk>extends</jk> BasicRestServlet {
 *
 * 		<jk>private final</jk> OidcRelyingParty <jf>rp</jf> = OidcRelyingParty.<jsm>create</jsm>()
 * 			.issuer(URI.<jsm>create</jsm>(<js>"https://accounts.google.com"</js>))
 * 			.clientId(<js>"web-app"</js>)
 * 			.clientSecret(<jv>env</jv>(<js>"OIDC_CLIENT_SECRET"</js>))
 * 			.redirectUri(URI.<jsm>create</jsm>(<js>"https://app.example.com/auth/callback"</js>))
 * 			.scope(<js>"openid"</js>, <js>"profile"</js>, <js>"email"</js>)
 * 			.sessionStore(SignedCookieSessionStore.<jsm>create</jsm>().signingKey(<jv>env</jv>(<js>"SESSION_KEY"</js>)).build())
 * 			.build();
 *
 * 		<ja>@RestGet</ja>(path=<js>"/login"</js>)
 * 		<jk>public void</jk> login(RestRequest <jv>req</jv>, RestResponse <jv>res</jv>) <jk>throws</jk> Exception {
 * 			<jf>rp</jf>.startLogin(<jv>req</jv>, <jv>res</jv>);
 * 		}
 *
 * 		<ja>@RestGet</ja>(path=<js>"/callback"</js>)
 * 		<jk>public void</jk> callback(RestRequest <jv>req</jv>, RestResponse <jv>res</jv>) <jk>throws</jk> Exception {
 * 			<jf>rp</jf>.completeLogin(<jv>req</jv>, <jv>res</jv>);
 * 		}
 *
 * 		<ja>@RestGet</ja>(path=<js>"/logout"</js>)
 * 		<jk>public void</jk> logout(RestRequest <jv>req</jv>, RestResponse <jv>res</jv>) <jk>throws</jk> Exception {
 * 			<jf>rp</jf>.logout(<jv>req</jv>, <jv>res</jv>);
 * 		}
 * 	}
 * </p>
 *
 * <p>
 * Register {@link #authFilter()} in the servlet filter chain (or {@code AuthFilterChain}) so each request
 * resolves the session cookie into a {@link ClaimsPrincipal} for {@code RoleBasedRestGuard} /
 * {@code @Auth Principal}.
 *
 * <h2 class='section'>Security</h2>
 * <ul>
 * 	<li>{@code state} and {@code nonce} are single-use and TTL-bounded (default 5&nbsp;min); a
 * 		missing / replayed value fails the callback.
 * 	<li>PKCE S256 is enforced end-to-end.
 * 	<li>The ID token is validated for signature, {@code iss}, {@code aud}/{@code azp}, {@code exp}, and
 * 		{@code nonce} (see {@link IdTokenValidatorAdapter}).
 * 	<li>The session id is freshly generated on login (no pre-auth fixation).
 * 	<li>Auth responses set {@code Cache-Control: no-store}; tokens are never logged.
 * 	<li>The session cookie is {@code HttpOnly} + {@code Secure} + {@code SameSite} by default.
 * </ul>
 *
 * <h2 class='section'>See Also:</h2><ul>
 * 	<li class='jc'>{@link SessionStore}
 * 	<li class='jc'>{@link OidcSessionAuthFilter}
 * 	<li class='link'><a class="doclink" href="https://juneau.apache.org/docs/topics/OidcRelyingParty">OIDC Relying Party Login (juneau-rest-server-auth-oidc-rp)</a>
 * 	<li class='link'><a class="doclink" href="https://openid.net/specs/openid-connect-core-1_0.html">OpenID Connect Core 1.0</a>
 * </ul>
 */
@SuppressWarnings({
	"java:S1192", // Duplicate string literals are OIDC protocol parameter names and claim names; intentional
	"java:S9358" // Ternary chooses a different constructor/null vs value; moving it inside one call is not equivalent.
})
public class OidcRelyingParty {

	private static final String DEFAULT_COOKIE_NAME = "JUNEAU_OIDC_SESSION";
	private static final String DEFAULT_ROLES_CLAIM = "scope";
	private static final Duration DEFAULT_SESSION_TTL = Duration.ofHours(8);
	private static final int USERINFO_TIMEOUT_MS = 5_000;

	/**
	 * Static creator.
	 *
	 * @return A new builder.
	 */
	public static Builder create() {
		return new Builder();
	}

	/**
	 * Builder.
	 */
	public static class Builder {
		URI issuer;
		OidcMetadata metadata;
		String clientId;
		Supplier<String> clientSecretSupplier;
		URI redirectUri;
		URI postLogoutRedirectUri;
		String postLoginRedirect = "/";
		Set<String> scopes = st();
		SessionStore sessionStore;
		LoginStateStore loginStateStore;
		String rolesClaim = DEFAULT_ROLES_CLAIM;
		Duration stateNonceTtl = InMemoryLoginStateStore.DEFAULT_TTL;
		int ephemeralMaxEntries = InMemoryLoginStateStore.DEFAULT_MAX_ENTRIES;
		Duration sessionTtl = DEFAULT_SESSION_TTL;
		String cookieName = DEFAULT_COOKIE_NAME;
		boolean cookieSecure = true;
		boolean cookieHttpOnly = true;
		String cookieSameSite = "Lax";
		Consumer<HTTPRequest> httpRequestConfigurator;
		Consumer<AuthenticationRequest.Builder> authenticationRequestCustomizer;
		JWSAlgorithm[] idTokenAlgorithms;
		int clockSkewSeconds = 60;
		JWKSet jwkSet;
		JWKSource<SecurityContext> jwkSource;
		Set<String> userInfoClaims = st();
		Clock clock = Clock.systemUTC();

		/** Constructor. */
		protected Builder() {}

		/**
		 * Sets the IdP issuer URL.  OIDC discovery resolves the endpoints + JWKS URI lazily.  Either
		 * this or {@link #metadata(OidcMetadata)} is required.
		 *
		 * <p>
		 * The issuer (and every endpoint discovered from it) must use <js>"https"</js> or target a loopback
		 * host; discovery, JWKS, and token exchanges carry trust-anchor key material and client credentials, so
		 * a plaintext transport to a non-loopback host is rejected.
		 *
		 * @param value The issuer URL.  Must not be <jk>null</jk> and must use HTTPS or target a loopback host.
		 * @return This object.
		 */
		public Builder issuer(URI value) {
			issuer = assertSecureOrLoopback(reqnn("value", value));
			return this;
		}

		/**
		 * Sets the IdP metadata explicitly, bypassing discovery.  Either this or {@link #issuer(URI)}
		 * is required.
		 *
		 * @param value The metadata.  Must not be <jk>null</jk>.
		 * @return This object.
		 */
		public Builder metadata(OidcMetadata value) {
			metadata = reqnn("value", value);
			return this;
		}

		/**
		 * Sets the OAuth client id.  Required.
		 *
		 * @param value The client id.  Must not be <jk>null</jk> or blank.
		 * @return This object.
		 */
		public Builder clientId(String value) {
			clientId = reqnb("value", value);
			return this;
		}

		/**
		 * Sets the client secret.  May be omitted for public clients (PKCE-only).
		 *
		 * @param value The client secret.  Must not be <jk>null</jk> or blank.
		 * @return This object.
		 */
		public Builder clientSecret(String value) {
			reqnb("value", value);
			clientSecretSupplier = () -> value;
			return this;
		}

		/**
		 * Sets the client secret via a supplier.
		 *
		 * @param value The supplier.  Must not be <jk>null</jk>.
		 * @return This object.
		 */
		public Builder clientSecretSupplier(Supplier<String> value) {
			clientSecretSupplier = reqnn("value", value);
			return this;
		}

		/**
		 * Sets the redirect URI registered with the IdP.  Required.
		 *
		 * @param value The redirect URI.  Must not be <jk>null</jk>.
		 * @return This object.
		 */
		public Builder redirectUri(URI value) {
			redirectUri = reqnn("value", value);
			return this;
		}

		/**
		 * Sets the post-logout redirect URI passed to the IdP end-session endpoint.
		 *
		 * @param value The post-logout redirect URI.  Must not be <jk>null</jk>.
		 * @return This object.
		 */
		public Builder postLogoutRedirectUri(URI value) {
			postLogoutRedirectUri = reqnn("value", value);
			return this;
		}

		/**
		 * Sets the default post-login redirect target (when the login request supplied no safe
		 * {@code redirect} parameter).  Defaults to {@code "/"}.
		 *
		 * @param value The default redirect path.  Must not be <jk>null</jk> or blank.
		 * @return This object.
		 */
		public Builder postLoginRedirect(String value) {
			postLoginRedirect = reqnb("value", value);
			return this;
		}

		/**
		 * Adds requested scopes.  {@code openid} is always included.
		 *
		 * @param values The scopes.
		 * @return This object.
		 */
		public Builder scope(String...values) {
			reqnn("values", values);
			for (var v : values) {
				reqnb("scope", v);
				scopes.add(v);
			}
			return this;
		}

		/**
		 * Sets the session store.  Required.
		 *
		 * @param value The session store.  Must not be <jk>null</jk>.
		 * @return This object.
		 */
		public Builder sessionStore(SessionStore value) {
			sessionStore = reqnn("value", value);
			return this;
		}

		/**
		 * Sets the claim roles are extracted from.  Defaults to {@code "scope"} (whitespace-split);
		 * array claims are also accepted.  Mirrors the {@code OAuthFilter} convention.
		 *
		 * @param value The claim name.  Must not be <jk>null</jk> or blank.
		 * @return This object.
		 */
		public Builder rolesClaim(String value) {
			rolesClaim = reqnb("value", value);
			return this;
		}

		/**
		 * Sets the single-use TTL the framework enforces for the login-state ({@code state} / {@code nonce} /
		 * PKCE {@code code_verifier}) association.  Defaults to 5 minutes.
		 *
		 * <p>
		 * This is the RP-enforced policy applied to <b>every</b> consumed record &mdash; both the default
		 * {@link InMemoryLoginStateStore} and any custom {@link #loginStateStore(LoginStateStore) injected store}.
		 * The framework mints {@code expiresAt = createdAt + stateNonceTtl} on the record and re-checks it on
		 * consume, so the ceiling holds even for a shared store that fails to expire an entry.  The
		 * {@code (0, }{@link LoginStateStore#MAX_TTL}{@code ]} cap is enforced here (not only in the default
		 * impl's constructor, which is skipped when a custom store is injected).
		 *
		 * @param value The TTL.  Must be positive and not exceed {@link LoginStateStore#MAX_TTL} (30 minutes).
		 * @return This object.
		 */
		public Builder stateNonceTtl(Duration value) {
			reqnn("value", value);
			req(!value.isZero() && !value.isNegative(), "stateNonceTtl must be positive");
			req(value.compareTo(LoginStateStore.MAX_TTL) <= 0, "stateNonceTtl must not exceed 30 minutes (was %s)", value);
			stateNonceTtl = value;
			return this;
		}

		/**
		 * Sets an optional custom {@link LoginStateStore} for the pending-login ({@code state} &rarr;
		 * {@code nonce} / PKCE {@code code_verifier} / redirect) association.
		 *
		 * <p>
		 * Optional (unlike {@link #sessionStore(SessionStore)}): when omitted the RP uses the shipped per-JVM
		 * {@link InMemoryLoginStateStore}, and behavior is identical to a single-node deployment.  Supply a
		 * shared (Redis / JDBC) implementation to support a clustered deployment where {@code /login} and
		 * {@code /callback} may land on different nodes without sticky sessions &mdash; the same motivation as a
		 * distributed {@link SessionStore}.
		 *
		 * <p>
		 * <b>The store is secret-bearing</b> ({@code code_verifier} + {@code nonce}); read the
		 * {@link LoginStateStore} security contract before implementing one (TLS + locked-down ACL floor,
		 * encryption-at-rest recommended, never log the payload, atomic {@code GETDEL}/Lua single-use consume).
		 * The framework retains authority over the security-critical decisions regardless of the store: it
		 * re-validates {@code redirectTarget} via {@code safeRelativePath} and re-checks {@code expiresAt}
		 * against its own {@link #clock(Clock) clock} on consume, and enforces the
		 * {@link #stateNonceTtl(Duration)} ceiling &mdash; the store persists the record and enforces single-use,
		 * but is treated as a blob store, not a trusted oracle.
		 *
		 * @param value The login-state store.  Must not be <jk>null</jk>.
		 * @return This object.
		 */
		public Builder loginStateStore(LoginStateStore value) {
			loginStateStore = reqnn("value", value);
			return this;
		}

		/**
		 * Sets the session lifetime (bounded independently of token lifetime).  Defaults to 8 hours.
		 *
		 * @param value The session TTL.  Must be positive.
		 * @return This object.
		 */
		public Builder sessionTtl(Duration value) {
			reqnn("value", value);
			req(!value.isZero() && !value.isNegative(), "sessionTtl must be positive"); // HTT: JaCoCo bytecode artifact; zero and negative are tested by m01/m02 but one short-circuit branch edge remains instrumented
			sessionTtl = value;
			return this;
		}

		/**
		 * Sets the session cookie name.  Defaults to {@code JUNEAU_OIDC_SESSION}.
		 *
		 * @param value The cookie name.  Must not be <jk>null</jk> or blank.
		 * @return This object.
		 */
		public Builder cookieName(String value) {
			cookieName = reqnb("value", value);
			return this;
		}

		/**
		 * Sets the cookie {@code Secure} flag.  Defaults to <jk>true</jk> (fail-closed).
		 *
		 * @param value The flag.
		 * @return This object.
		 */
		public Builder cookieSecure(boolean value) {
			cookieSecure = value;
			return this;
		}

		/**
		 * Sets the cookie {@code HttpOnly} flag.  Defaults to <jk>true</jk> (fail-closed).
		 *
		 * @param value The flag.
		 * @return This object.
		 */
		public Builder cookieHttpOnly(boolean value) {
			cookieHttpOnly = value;
			return this;
		}

		/**
		 * Sets the cookie {@code SameSite} attribute.  Defaults to {@code "Lax"}.
		 *
		 * @param value The SameSite value (e.g. {@code "Lax"} or {@code "Strict"}).  Must not be
		 * 	<jk>null</jk> or blank.
		 * @return This object.
		 */
		public Builder cookieSameSite(String value) {
			cookieSameSite = reqnb("value", value);
			return this;
		}

		/**
		 * Sets a Nimbus {@link HTTPRequest} configurator escape hatch (proxy / TLS / timeouts) applied
		 * to discovery + token + userinfo calls.
		 *
		 * @param value The callback.  Must not be <jk>null</jk>.
		 * @return This object.
		 */
		public Builder httpRequestConfigurator(Consumer<HTTPRequest> value) {
			httpRequestConfigurator = reqnn("value", value);
			return this;
		}

		/**
		 * Sets a Nimbus {@link com.nimbusds.openid.connect.sdk.AuthenticationRequest.Builder} customizer escape hatch (e.g. {@code prompt},
		 * {@code max_age}, {@code acr_values}) applied to the authorization redirect.
		 *
		 * @param value The callback.  Must not be <jk>null</jk>.
		 * @return This object.
		 */
		public Builder authenticationRequestCustomizer(Consumer<AuthenticationRequest.Builder> value) {
			authenticationRequestCustomizer = reqnn("value", value);
			return this;
		}

		/**
		 * Sets the ID-token signing-algorithm allowlist.  Defaults to {@code [RS256, ES256]}.
		 *
		 * @param values The allowed algorithms.
		 * @return This object.
		 */
		public Builder idTokenAlgorithms(JWSAlgorithm...values) {
			idTokenAlgorithms = reqnn("values", values);
			return this;
		}

		/**
		 * Sets the clock-skew tolerance (seconds) for ID-token validation.  Defaults to 60.
		 *
		 * @param value The tolerance in seconds.  Must be non-negative.
		 * @return This object.
		 */
		public Builder clockSkewSeconds(int value) {
			req(value >= 0, "clockSkewSeconds must be non-negative (was %s)", value);
			clockSkewSeconds = value;
			return this;
		}

		/**
		 * Injects a fixed JWK set for ID-token / logout-token signature verification, bypassing the
		 * JWKS endpoint.  Useful for tests and static-key deployments.
		 *
		 * @param value The JWK set.  Must not be <jk>null</jk>.
		 * @return This object.
		 */
		public Builder jwkSet(JWKSet value) {
			jwkSet = reqnn("value", value);
			return this;
		}

		/**
		 * Injects a custom JWK source for ID-token / logout-token signature verification.
		 *
		 * @param value The JWK source.  Must not be <jk>null</jk>.
		 * @return This object.
		 */
		public Builder jwkSource(JWKSource<SecurityContext> value) {
			jwkSource = reqnn("value", value);
			return this;
		}

		/**
		 * Adds claim names to backfill from the UserInfo endpoint when absent from the ID token.
		 *
		 * <p>
		 * When empty (the default) the UserInfo endpoint is never called &mdash; the {@link Principal}
		 * is built from ID-token claims only.
		 *
		 * @param values The claim names to backfill.
		 * @return This object.
		 */
		public Builder userInfoClaims(String...values) {
			reqnn("values", values);
			for (var v : values) {
				reqnb("claim", v);
				userInfoClaims.add(v);
			}
			return this;
		}

		/**
		 * Overrides the clock used for session expiry and the login-state store.  Useful in tests.
		 *
		 * <p>
		 * The login-state {@code expiresAt} is both minted (on {@code startLogin}) and re-checked (on
		 * {@code completeLogin}) against this clock.  In a clustered deployment with a shared
		 * {@link #loginStateStore(LoginStateStore) LoginStateStore}, the ceiling is therefore only as
		 * trustworthy as clock synchronization across nodes; a backend {@code EXPIRE}/TTL is a GC hint, not the
		 * authoritative expiry decision.
		 *
		 * @param value The clock.  Must not be <jk>null</jk>.
		 * @return This object.
		 */
		public Builder clock(Clock value) {
			clock = reqnn("value", value);
			return this;
		}

		/**
		 * Builds the relying party.
		 *
		 * @return A new {@link OidcRelyingParty}.
		 */
		public OidcRelyingParty build() {
			if (issuer == null && metadata == null)
				throw new IllegalStateException("OidcRelyingParty requires issuer(...) or metadata(...)");
			if (clientId == null)
				throw new IllegalStateException("OidcRelyingParty requires clientId(...)");
			if (redirectUri == null)
				throw new IllegalStateException("OidcRelyingParty requires redirectUri(...)");
			if (sessionStore == null)
				throw new IllegalStateException("OidcRelyingParty requires sessionStore(...)");
			return new OidcRelyingParty(this);
		}
	}

	private final URI issuer;
	private final String clientId;
	private final Supplier<String> clientSecretSupplier;
	private final URI redirectUri;
	private final URI postLogoutRedirectUri;
	private final String postLoginRedirect;
	private final Set<String> scopes;
	private final SessionStore sessionStore;
	private final String rolesClaim;
	private final Duration sessionTtl;
	private final String cookieName;
	private final boolean cookieSecure;
	private final boolean cookieHttpOnly;
	private final String cookieSameSite;
	private final Consumer<HTTPRequest> httpRequestConfigurator;
	private final Consumer<AuthenticationRequest.Builder> authenticationRequestCustomizer;
	private final JWSAlgorithm[] idTokenAlgorithms;
	private final int clockSkewSeconds;
	private final JWKSet jwkSet;
	private final JWKSource<SecurityContext> injectedJwkSource;
	private final Set<String> userInfoClaims;
	private final Clock clock;
	private final Duration stateNonceTtl;
	private final LoginStateStore loginStateStore;

	private final AtomicReference<OidcMetadata> metadataCache = new AtomicReference<>();
	private final OidcMetadata explicitMetadata;
	private final AtomicReference<OAuthAuthorizationCodeFlow> codeFlowCache = new AtomicReference<>();
	private final AtomicReference<IdTokenValidatorAdapter> idTokenValidatorCache = new AtomicReference<>();
	private final AtomicReference<JWKSource<SecurityContext>> jwkSourceCache = new AtomicReference<>();
	private final AtomicReference<ConfigurableJWTProcessor<SecurityContext>> logoutTokenProcessorCache = new AtomicReference<>();

	/**
	 * Constructor.
	 *
	 * @param b The builder.
	 */
	protected OidcRelyingParty(Builder b) {
		this.issuer = b.issuer;
		this.explicitMetadata = b.metadata;
		this.clientId = b.clientId;
		this.clientSecretSupplier = b.clientSecretSupplier;
		this.redirectUri = b.redirectUri;
		this.postLogoutRedirectUri = b.postLogoutRedirectUri;
		this.postLoginRedirect = b.postLoginRedirect;
		var s = new LinkedHashSet<String>();
		s.add("openid");
		s.addAll(b.scopes);
		this.scopes = u(s);
		this.sessionStore = b.sessionStore;
		this.rolesClaim = b.rolesClaim;
		this.sessionTtl = b.sessionTtl;
		this.cookieName = b.cookieName;
		this.cookieSecure = b.cookieSecure;
		this.cookieHttpOnly = b.cookieHttpOnly;
		this.cookieSameSite = b.cookieSameSite;
		this.httpRequestConfigurator = b.httpRequestConfigurator;
		this.authenticationRequestCustomizer = b.authenticationRequestCustomizer;
		this.idTokenAlgorithms = b.idTokenAlgorithms;
		this.clockSkewSeconds = b.clockSkewSeconds;
		this.jwkSet = b.jwkSet;
		this.injectedJwkSource = b.jwkSource;
		this.userInfoClaims = u(cp(b.userInfoClaims));
		this.clock = b.clock;
		this.stateNonceTtl = b.stateNonceTtl;
		this.loginStateStore = b.loginStateStore != null
			? b.loginStateStore
			: new InMemoryLoginStateStore(b.stateNonceTtl, b.ephemeralMaxEntries, b.clock);
	}

	//-----------------------------------------------------------------------------------------------------------------
	// Public flow methods
	//-----------------------------------------------------------------------------------------------------------------

	/**
	 * Begins the login flow: generates {@code state} + {@code nonce} + PKCE verifier, stores them
	 * single-use, and redirects the user-agent to the IdP authorization endpoint.
	 *
	 * @param req The HTTP request.  An optional {@code redirect} query parameter (a safe relative path)
	 * 	is remembered as the post-login target.
	 * @param res The HTTP response.
	 * @throws IOException If the redirect cannot be written.
	 */
	public void startLogin(HttpServletRequest req, HttpServletResponse res) throws IOException {
		reqnn("req", req);
		reqnn("res", res);
		var state = new State().getValue();
		var nonce = new Nonce().getValue();
		var verifier = new CodeVerifier();
		var challenge = CodeChallenge.compute(CodeChallengeMethod.S256, verifier);
		var redirectTarget = safeRelativePath(req.getParameter("redirect"));
		var createdAt = clock.instant();
		var binding = new State().getValue();
		var pending = new LoginStateStore.PendingLogin(nonce, verifier.getValue(), redirectTarget, createdAt, createdAt.plus(stateNonceTtl), hashBinding(binding));
		try {
			loginStateStore.store(state, pending);
		} catch (RuntimeException e) {
			// Fail closed before any authorization URL is issued.  Do NOT chain the raw backend exception as the
			// cause: a shared-store backend may echo the state/code_verifier into its own message, and
			// AuthenticationException publishes the cause via getCause(), so a raw chain would re-expose the secret.
			throw new AuthenticationException("OIDC login-state store unavailable");
		}
		var authUrl = codeFlow().buildAuthenticationUrl(state, challenge, nonce, authenticationRequestCustomizer);
		noStore(res);
		res.addHeader("Set-Cookie", buildLoginBindingCookie(binding, stateNonceTtl.toSeconds()));
		res.sendRedirect(authUrl.toString());
	}

	/**
	 * Completes the login flow: parses the callback, verifies + consumes {@code state}, exchanges the
	 * code (PKCE), validates the ID token (signature / {@code iss} / {@code aud} / {@code exp} /
	 * {@code nonce}), creates a session, sets the session cookie, and redirects to the application.
	 *
	 * @param req The callback HTTP request (carrying {@code code} + {@code state}).
	 * @param res The HTTP response.
	 * @throws IOException If the redirect cannot be written.
	 * @throws AuthenticationException If the callback is an error, the state is missing / replayed, or
	 * 	ID-token validation fails.
	 */
	public void completeLogin(HttpServletRequest req, HttpServletResponse res) throws IOException, AuthenticationException {
		reqnn("req", req);
		reqnn("res", res);

		var callbackUri = fullRequestUri(req);
		AuthenticationResponse parsed;
		try {
			parsed = AuthenticationResponseParser.parse(callbackUri);
		} catch (com.nimbusds.oauth2.sdk.ParseException e) {
			throw new AuthenticationException(e, "OIDC callback could not be parsed");
		}
		if (! parsed.indicatesSuccess()) {
			var err = parsed.toErrorResponse().getErrorObject();
			throw new AuthenticationException("OIDC callback returned an error: %s", err == null ? "unknown" : err.getCode()); // HTT: err==null branch requires an error response with no error object, which Nimbus never produces
		}
		var success = parsed.toSuccessResponse();
		if (success.getAuthorizationCode() == null)
			throw new AuthenticationException("OIDC callback contained no authorization code");
		var code = success.getAuthorizationCode().getValue();
		var state = success.getState() == null ? null : success.getState().getValue(); // HTT: null state branch: AuthCode response always carries state per PKCE flow; null branch is defensive dead code

		// The binding cookie must be present before the pending login is consumed, so a callback that cannot
		// complete does not use up the stored state.
		var bindingValue = readSingleCookie(req, loginBindingCookieName());
		if (bindingValue == null)
			throw new AuthenticationException("OIDC callback is not bound to the browser that started the login");

		Optional<LoginStateStore.PendingLogin> consumed;
		try {
			consumed = loginStateStore.consume(state);
		} catch (RuntimeException e) {
			// Infra failure (backend unreachable) is distinct from a forged/replayed state; reject as unavailable
			// without leaking the payload (do not chain the raw backend exception as cause).
			throw new AuthenticationException("OIDC login-state store unavailable");
		}
		var pending = consumed.orElseThrow(
			() -> new AuthenticationException("OIDC callback state is missing, expired, or already used"));

		// The login must complete in the same browser that started it: the callback must present the binding cookie
		// whose hash was stored with the state.
		if (! bindingMatches(bindingValue, pending.bindingHash()))
			throw new AuthenticationException("OIDC callback is not bound to the browser that started the login");

		// Fail-closed expiry re-check BEFORE the token exchange: the framework owns the TTL ceiling independently
		// of the store, so an honest store that failed to expire an over-age record cannot extend usability.  Null
		// createdAt/expiresAt (a foreign/deserialized blob) is treated as expired, not an NPE->500.
		if (pending.createdAt() == null || pending.expiresAt() == null || ! clock.instant().isBefore(pending.expiresAt()))
			throw new AuthenticationException("OIDC callback state is missing, expired, or already used");

		OAuthToken token;
		try {
			token = codeFlow().exchange(code, new CodeVerifier(pending.codeVerifier()));
		} catch (OAuthFlowException e) {
			throw new AuthenticationException(e, "OIDC token exchange failed");
		}
		var idToken = token.idToken().orElseThrow(
			() -> new AuthenticationException("IdP token response contained no id_token"));

		var principal = idTokenValidator().validate(idToken, pending.nonce());
		principal = maybeBackfillUserInfo(principal, token);

		var subject = principal.getName();
		var sid = principal.getClaim("sid", String.class);
		var roles = extractRoles(principal);
		var now = clock.instant();
		var session = new OidcSession(
			new State().getValue(),
			subject,
			sid,
			principal,
			roles,
			o(token),
			now,
			now.plus(sessionTtl));

		var cookieValue = sessionStore.createSessionCookieValue(session);
		noStore(res);
		// The binding cookie is single-use: expire it once the login has completed.
		res.addHeader("Set-Cookie", buildLoginBindingCookie("", 0));
		res.addHeader("Set-Cookie", buildSetCookie(cookieValue, sessionTtl.toSeconds()));
		// Re-validate the redirect target on consume: a writable/compromised shared store cannot inject an open
		// redirect.  A failing re-validation falls back to the operator-configured default (not itself re-sanitized).
		res.sendRedirect(or(safeRelativePath(pending.redirectTarget()), postLoginRedirect));
	}

	/**
	 * Logs the user out: invalidates the session, clears the session cookie, and (when the IdP
	 * advertises an end-session endpoint) redirects through it; otherwise redirects to the
	 * post-logout target.
	 *
	 * @param req The HTTP request.
	 * @param res The HTTP response.
	 * @throws IOException If the redirect cannot be written.
	 */
	public void logout(HttpServletRequest req, HttpServletResponse res) throws IOException {
		reqnn("req", req);
		reqnn("res", res);
		if (neq("POST", req.getMethod())) {
			res.setStatus(HttpServletResponse.SC_METHOD_NOT_ALLOWED);
			res.setHeader("Allow", "POST");
			return;
		}
		var cookieValue = readCookie(req);
		JWT idTokenHint = null;
		if (cookieValue != null) {
			idTokenHint = idTokenHintFromSession(cookieValue);
			sessionStore.invalidate(cookieValue);
		}
		noStore(res);
		res.addHeader("Set-Cookie", buildSetCookie("", 0));

		var endSession = metadata().endSessionEndpoint();
		if (endSession != null) {
			var logoutReq = new LogoutRequest(endSession, idTokenHint, postLogoutRedirectUri, null);
			res.sendRedirect(logoutReq.toURI().toString());
		} else {
			res.sendRedirect(postLogoutRedirectUri != null ? postLogoutRedirectUri.toString() : postLoginRedirect);
		}
	}

	/**
	 * Refreshes the current session's access token using the rotating-refresh-token grant.
	 *
	 * <p>
	 * Replaces the stored refresh token with the one the IdP returns; if the IdP rejects the refresh
	 * (e.g. a rotated token was reused / revoked), the session is invalidated.  Only applies to stores
	 * that retain tokens (server-side); {@link SignedCookieSessionStore} sessions carry no tokens and
	 * yield {@link Optional#empty()}.
	 *
	 * @param req The HTTP request.
	 * @param res The HTTP response (a refreshed session resets the cookie).
	 * @return The refreshed session, or {@link Optional#empty()} if there was nothing to refresh.
	 */
	public Optional<OidcSession> refresh(HttpServletRequest req, HttpServletResponse res) {
		reqnn("req", req);
		reqnn("res", res);
		var cookieValue = readCookie(req);
		if (cookieValue == null)
			return oe();
		var existing = sessionStore.lookup(cookieValue);
		if (existing.isEmpty())
			return oe();
		var tokenOpt = existing.get().token();
		if (tokenOpt.isEmpty())
			return oe();
		var oldToken = tokenOpt.get();
		var refreshTokenOpt = oldToken.refreshToken();
		if (refreshTokenOpt.isEmpty())
			return oe();

		OAuthToken refreshed;
		try {
			var flowBuilder = OAuthRefreshTokenFlow.create()
				.tokenEndpoint(metadata().tokenEndpoint())
				.clientId(clientId)
				.refreshToken(refreshTokenOpt.get());
			if (clientSecretSupplier != null) // HTT: false branch (null secret = public client) reachable via refresh path only; no dedicated public-client refresh test
				flowBuilder.clientSecretSupplier(clientSecretSupplier);
			if (httpRequestConfigurator != null) // HTT: false branch (no configurator) unreachable in current refresh tests because the test RP always omits a configurator, so this block is never entered in tests
				flowBuilder.httpRequestConfigurator(httpRequestConfigurator);
			refreshed = flowBuilder.build().acquire();
		} catch (OAuthFlowException e) {
			// Rotating-refresh-token reuse / revocation -> invalidate the session (fail-closed).
			sessionStore.invalidate(cookieValue);
			res.addHeader("Set-Cookie", buildSetCookie("", 0));
			return oe();
		}

		var old = existing.get();
		var now = clock.instant();
		var newSession = new OidcSession(
			new State().getValue(),
			old.subject(),
			old.sid(),
			old.principal(),
			old.roles(),
			o(refreshed),
			old.createdAt(),
			now.plus(sessionTtl));
		sessionStore.invalidate(cookieValue);
		var newCookie = sessionStore.createSessionCookieValue(newSession);
		noStore(res);
		res.addHeader("Set-Cookie", buildSetCookie(newCookie, sessionTtl.toSeconds()));
		return o(newSession);
	}

	/**
	 * Processes an IdP-pushed OpenID Connect back-channel logout token, invalidating the matching
	 * server-side session(s).
	 *
	 * <p>
	 * The logout token is validated via Nimbus's {@link LogoutTokenValidator} (signature against the
	 * JWKS, {@code iss}, {@code aud}, the back-channel {@code events} claim, and the {@code sub} /
	 * {@code sid} presence rule).  Sessions are then revoked by {@code sid} (preferred, single-session)
	 * or {@code sub} (all of a subject's sessions).
	 *
	 * <p>
	 * Requires a {@link SessionStore#supportsServerSideRevocation() server-side-revocable} store
	 * &mdash; the default {@link SignedCookieSessionStore} cannot satisfy back-channel logout because a
	 * stateless cookie is not server-revocable.
	 *
	 * @param logoutToken The raw {@code logout_token} JWT pushed by the IdP.  Must not be <jk>null</jk>
	 * 	or blank.
	 * @return The number of sessions invalidated.
	 * @throws AuthenticationException If the logout token fails validation.
	 * @throws IllegalStateException If the configured session store does not support server-side
	 * 	revocation.
	 */
	public int backChannelLogout(String logoutToken) throws AuthenticationException {
		reqnb("logoutToken", logoutToken);
		if (! sessionStore.supportsServerSideRevocation())
			throw new IllegalStateException("Back-channel logout requires a server-side-revocable SessionStore (InMemorySessionStore or a distributed store); the configured store is stateless.");
		JWT jwt;
		try {
			jwt = JWTParser.parse(logoutToken);
		} catch (ParseException e) {
			throw new AuthenticationException(e, "Logout token could not be parsed");
		}
		LogoutTokenClaimsSet claims;
		try {
			var verified = logoutTokenProcessor().process(jwt, null);
			claims = new LogoutTokenClaimsSet(verified);
		} catch (com.nimbusds.jose.proc.BadJOSEException | com.nimbusds.jose.JOSEException e) {
			// Fixed text; the validator's detail stays on the cause for logging and is not sent to the caller.
			throw new AuthenticationException(e, "Logout token validation failed");
		} catch (com.nimbusds.oauth2.sdk.ParseException e) {
			throw new AuthenticationException(e, "Logout token claims could not be parsed");
		}
		var sid = claims.getSessionID();
		if (sid != null)
			return sessionStore.invalidateBySessionId(sid.getValue());
		var sub = claims.getSubject();
		if (sub != null) // HTT: false branch (sub==null with sid==null) rejected by LogoutTokenClaimsVerifier which requires at least one of sub or sid; defensive dead code
			return sessionStore.invalidateBySubject(sub.getValue());
		return 0;
	}

	/**
	 * Returns a request-time {@link AuthFilter} that resolves this RP's session cookie into a
	 * {@link ClaimsPrincipal}.
	 *
	 * @return A new {@link OidcSessionAuthFilter} bound to this RP's session store + cookie name.
	 */
	public OidcSessionAuthFilter authFilter() {
		return new OidcSessionAuthFilter(sessionStore, cookieName, clock);
	}

	/**
	 * Returns the configured session store.
	 *
	 * @return The session store.
	 */
	public SessionStore sessionStore() {
		return sessionStore;
	}

	/**
	 * Returns the session cookie name.
	 *
	 * @return The cookie name.
	 */
	public String cookieName() {
		return cookieName;
	}

	//-----------------------------------------------------------------------------------------------------------------
	// Internals
	//-----------------------------------------------------------------------------------------------------------------

	private OidcMetadata metadata() {
		var m = metadataCache.get();
		if (m != null)
			return m;
		synchronized (this) {
			if (metadataCache.get() != null) // HTT: DCL second-check; true branch requires concurrent initialization race
				return metadataCache.get();
			if (explicitMetadata != null) { // HTT: false branch = discovery path; all tests inject .metadata(...) directly so explicitMetadata is always non-null
				metadataCache.set(validateEndpoints(explicitMetadata));
				return metadataCache.get();
			}
			try {
				var clientBuilder = OidcDiscoveryClient.create().issuer(issuer);
				if (httpRequestConfigurator != null) // HTT: true branch requires discovery path (no explicit metadata) plus httpRequestConfigurator; all tests inject metadata directly
					clientBuilder.httpRequestConfigurator(httpRequestConfigurator);
				metadataCache.set(validateEndpoints(clientBuilder.build().discover()));
			} catch (IOException | OidcDiscoveryException e) {
				throw isex(e, "OIDC discovery failed for issuer %s", issuer);
			}
			return metadataCache.get();
		}
	}

	/**
	 * Requires the token-bearing endpoints resolved from metadata (issuer, token, JWKS, authorization, UserInfo, end-session) to use https or a
	 * loopback host, so key material and client credentials are never exchanged over plaintext to a remote host.
	 */
	private static OidcMetadata validateEndpoints(OidcMetadata m) {
		if (m.issuer() != null) // HTT: null issuer unreachable; OIDC metadata always carries an issuer
			assertSecureOrLoopback(m.issuer());
		if (m.tokenEndpoint() != null)
			assertSecureOrLoopback(m.tokenEndpoint());
		if (m.jwksUri() != null)
			assertSecureOrLoopback(m.jwksUri());
		if (m.authorizationEndpoint() != null)
			assertSecureOrLoopback(m.authorizationEndpoint());
		if (m.userinfoEndpoint() != null)
			assertSecureOrLoopback(m.userinfoEndpoint());
		if (m.endSessionEndpoint() != null)
			assertSecureOrLoopback(m.endSessionEndpoint());
		return m;
	}

	private OAuthAuthorizationCodeFlow codeFlow() {
		var f = codeFlowCache.get();
		if (f != null)
			return f;
		synchronized (this) {
			if (codeFlowCache.get() != null) // HTT: DCL second-check; true branch requires concurrent initialization race
				return codeFlowCache.get();
			var md = metadata();
			var b = OAuthAuthorizationCodeFlow.create()
				.authorizationEndpoint(md.authorizationEndpoint())
				.tokenEndpoint(md.tokenEndpoint())
				.clientId(clientId)
				.redirectUri(redirectUri)
				.scope(scopes.toArray(new String[0]));
			if (clientSecretSupplier != null) // HTT: false branch (public client with no secret) not covered; all test RPs set a client secret
				b.clientSecretSupplier(clientSecretSupplier);
			if (httpRequestConfigurator != null) // HTT: false branch not hit in codeFlow init; test RPs don't set an httpRequestConfigurator
				b.httpRequestConfigurator(httpRequestConfigurator);
			codeFlowCache.set(b.build());
			return codeFlowCache.get();
		}
	}

	private IdTokenValidatorAdapter idTokenValidator() {
		var v = idTokenValidatorCache.get();
		if (v != null)
			return v;
		synchronized (this) {
			if (idTokenValidatorCache.get() != null) // HTT: DCL second-check; true branch requires concurrent initialization race
				return idTokenValidatorCache.get();
			var b = IdTokenValidatorAdapter.create()
				.issuer(metadata().issuer().toString())
				.clientId(clientId)
				.jwkSource(jwkSource())
				.maxClockSkewSeconds(clockSkewSeconds);
			if (idTokenAlgorithms != null) // HTT: false branch (custom algorithm list) not covered; test RPs use default RS256/ES256
				b.algorithms(idTokenAlgorithms);
			idTokenValidatorCache.set(b.build());
			return idTokenValidatorCache.get();
		}
	}

	private JWKSource<SecurityContext> jwkSource() {
		var s = jwkSourceCache.get();
		if (s != null)
			return s;
		synchronized (this) {
			if (jwkSourceCache.get() != null) // HTT: DCL second-check; true branch requires concurrent initialization race
				return jwkSourceCache.get();
			if (injectedJwkSource != null) { // HTT: true branch requires jwkSource(JWKSource) builder call, which no current test uses (tests inject jwkSet instead)
				jwkSourceCache.set(injectedJwkSource);
			} else if (jwkSet != null) { // HTT: false branch (no jwkSet → use JWKS URI from discovery) requires a live IdP and no injected jwkSet; all tests inject jwkSet
				jwkSourceCache.set(new ImmutableJWKSet<>(jwkSet));
			} else {
				try {
					jwkSourceCache.set(JWKSourceBuilder.<SecurityContext>create(metadata().jwksUri().toURL(), new JwksResourceRetriever()).outageTolerant(false).build());
				} catch (MalformedURLException e) {
					throw isex(e, "Invalid JWKS URI: %s", metadata().jwksUri());
				}
			}
			return jwkSourceCache.get();
		}
	}

	/**
	 * Builds (and caches) the JWT processor used to validate back-channel logout tokens.
	 *
	 * <p>
	 * Nimbus's {@link LogoutTokenValidator} hardcodes a {@link LogoutTokenClaimsVerifier} internally and
	 * exposes no clock hook, so we drive an equivalent {@link DefaultJWTProcessor} directly: the JWS type
	 * verifier replicates {@code LogoutTokenValidator}'s default (accept untyped, {@code logout+jwt}, or
	 * {@code JWT}), and the claims verifier is a {@link ClockAwareLogoutTokenClaimsVerifier} that sources
	 * "now" from {@link #clock}.  With {@link Clock#systemUTC()} the behavior is identical to stock
	 * {@code LogoutTokenValidator}.
	 */
	private ConfigurableJWTProcessor<SecurityContext> logoutTokenProcessor() {
		var p = logoutTokenProcessorCache.get();
		if (p != null)
			return p;
		synchronized (this) {
			if (logoutTokenProcessorCache.get() != null) // HTT: DCL second-check; true branch requires concurrent initialization race
				return logoutTokenProcessorCache.get();
			Set<JWSAlgorithm> algs = idTokenAlgorithms != null
				? new LinkedHashSet<>(Arrays.asList(idTokenAlgorithms))
				: new LinkedHashSet<>(Arrays.asList(JWSAlgorithm.RS256, JWSAlgorithm.ES256));
			var keySelector = new JWSVerificationKeySelector<SecurityContext>(algs, jwkSource());
			var expectedIssuer = new Issuer(metadata().issuer().toString());
			var processor = new DefaultJWTProcessor<SecurityContext>();
			processor.setJWSTypeVerifier(new DefaultJOSEObjectTypeVerifier<>(LogoutTokenValidator.TYPE, JOSEObjectType.JWT, null));
			processor.setJWSKeySelector(keySelector);
			@SuppressWarnings({
				"unchecked" // ClockAwareLogoutTokenClaimsVerifier conforms to JWTClaimsSetVerifier<SecurityContext>; Nimbus's raw type forces an unchecked conversion here.
			})
			JWTClaimsSetVerifier<SecurityContext> claimsVerifier = new ClockAwareLogoutTokenClaimsVerifier(expectedIssuer, new ClientID(clientId), clock);
			processor.setJWTClaimsSetVerifier(claimsVerifier);
			logoutTokenProcessorCache.set(processor);
			return logoutTokenProcessorCache.get();
		}
	}

	private ClaimsPrincipal maybeBackfillUserInfo(ClaimsPrincipal principal, OAuthToken token) {
		if (userInfoClaims.isEmpty())
			return principal;
		var endpoint = metadata().userinfoEndpoint();
		if (endpoint == null)
			return principal;
		var missing = userInfoClaims.stream().anyMatch(c -> ! principal.hasClaim(c));
		if (! missing)
			return principal;
		try {
			var http = new UserInfoRequest(endpoint, new BearerAccessToken(token.accessToken())).toHTTPRequest();
			http.setConnectTimeout(USERINFO_TIMEOUT_MS);
			http.setReadTimeout(USERINFO_TIMEOUT_MS);
			http.setFollowRedirects(false);
			if (httpRequestConfigurator != null)
				httpRequestConfigurator.accept(http);
			var resp = UserInfoResponse.parse(http.send());
			if (! resp.indicatesSuccess())
				return principal;
			var ui = resp.toSuccessResponse().getUserInfo().toJSONObject();
			if (neq(principal.getName(), ui.get("sub")))
				return principal;  // The UserInfo subject must match the ID-token subject.
			var merged = new LinkedHashMap<String,Object>(principal.getClaims());
			for (var c : userInfoClaims)
				if (! merged.containsKey(c) && ui.containsKey(c))
					merged.put(c, ui.get(c));
			return new ClaimsPrincipal(principal.getName(), merged);
		} catch (IOException | com.nimbusds.oauth2.sdk.ParseException | RuntimeException e) {
			return principal;  // UserInfo backfill is best-effort; never fail the login on it.
		}
	}

	private Set<String> extractRoles(ClaimsPrincipal principal) {
		var v = principal.getClaims().get(rolesClaim);
		if (v == null)
			return Collections.emptySet();
		var out = new LinkedHashSet<String>();
		if (v instanceof String v2) {
			for (var piece : v2.split("\\s+"))
				if (! piece.isBlank())
					out.add(piece);
		} else if (v instanceof Collection<?> v2) {
			for (var item : v2)
				if (item instanceof String item2)
					out.add(item2);
		}
		return out;
	}

	private String buildSetCookie(String value, long maxAgeSeconds) {
		var sb = new StringBuilder();
		sb.append(cookieName).append('=').append(value);
		sb.append("; Path=/");
		sb.append("; Max-Age=").append(maxAgeSeconds);
		if (cookieHttpOnly)
			sb.append("; HttpOnly");
		if (cookieSecure)
			sb.append("; Secure");
		if (cookieSameSite != null) // HTT: false branch requires null cookieSameSite, which the builder's reqnb guard prevents
			sb.append("; SameSite=").append(cookieSameSite);
		return sb.toString();
	}

	/**
	 * Best-effort extraction of the {@code id_token_hint} for the RP-initiated logout request from the
	 * session referenced by the given cookie value.  Returns <jk>null</jk> when the session, its token,
	 * or its id_token is absent, or when the id_token cannot be parsed.
	 */
	private JWT idTokenHintFromSession(String cookieValue) {
		var session = sessionStore.lookup(cookieValue);
		if (session.isEmpty())
			return null;
		var token = session.get().token();
		if (token.isEmpty())
			return null;
		var idt = token.get().idToken();
		if (idt.isEmpty()) // HTT: requires OAuthToken with no id_token; code-exchange always produces one when idToken is set on the stub, and the field is final
			return null;
		try {
			return JWTParser.parse(idt.get());
		} catch (ParseException e) {
			return null;  // HTT - best-effort hint only
		}
	}

	private String readCookie(HttpServletRequest req) {
		return readCookie(req, cookieName);
	}

	private String loginBindingCookieName() {
		// The __Host- prefix makes browsers refuse a cookie set by a sibling host or with a Domain attribute.
		return (cookieSecure ? "__Host-" : "") + cookieName + "_LOGIN";
	}

	private String buildLoginBindingCookie(String value, long maxAgeSeconds) {
		// SameSite=Lax regardless of the session-cookie setting: the IdP callback is a cross-site top-level navigation.
		var sb = new StringBuilder();
		sb.append(loginBindingCookieName()).append('=').append(value);
		sb.append("; Path=/; Max-Age=").append(maxAgeSeconds).append("; HttpOnly");
		if (cookieSecure)
			sb.append("; Secure");
		sb.append("; SameSite=Lax");
		return sb.toString();
	}

	private static String hashBinding(String value) {
		try {
			return Base64.getUrlEncoder().withoutPadding().encodeToString(
				MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);  // HTT: SHA-256 is always available
		}
	}

	private static boolean bindingMatches(String cookieValue, String expectedHash) {
		if (cookieValue == null || expectedHash == null)
			return false;
		return MessageDigest.isEqual(
			hashBinding(cookieValue).getBytes(StandardCharsets.UTF_8),
			expectedHash.getBytes(StandardCharsets.UTF_8));
	}

	private static String readCookie(HttpServletRequest req, String name) {
		var cookies = req.getCookies();
		if (cookies == null)
			return null;
		for (var c : cookies)
			if (eq(name, c.getName()) && c.getValue() != null && ! c.getValue().isBlank())
				return c.getValue();
		return null;
	}

	/** Returns the cookie value only when exactly one cookie of that name is present; otherwise <jk>null</jk>. */
	private static String readSingleCookie(HttpServletRequest req, String name) {
		var cookies = req.getCookies();
		if (cookies == null)
			return null;
		String found = null;
		for (var c : cookies) {
			if (! eq(name, c.getName()))
				continue;
			if (found != null)
				return null;
			found = c.getValue() == null || c.getValue().isBlank() ? "" : c.getValue();
		}
		return isEmpty(found) ? null : found;
	}

	private static void noStore(HttpServletResponse res) {
		res.setHeader("Cache-Control", "no-store");
		res.setHeader("Pragma", "no-cache");
	}

	private static URI fullRequestUri(HttpServletRequest req) {
		var url = new StringBuilder(req.getRequestURL());
		var qs = req.getQueryString();
		if (qs != null) // HTT: false branch (no QS) would cause Nimbus to fail to parse the callback; all test callbacks include query params
			url.append('?').append(qs);
		return URI.create(url.toString());
	}

	/**
	 * Returns the value only if it is a safe app-relative path (defeats open-redirect via the
	 * {@code redirect} parameter).
	 */
	private static String safeRelativePath(String value) {
		if (isBlank(value))
			return null;
		if (! value.startsWith("/"))
			return null;
		if (value.startsWith("//") || value.contains("\\") || value.contains("://"))
			return null;
		for (var i = 0; i < value.length(); i++) {
			var ch = value.charAt(i);
			if (ch <= 0x20 || ch == 0x7f)
				return null;
		}
		return value;
	}

	/**
	 * A {@link LogoutTokenClaimsVerifier} whose {@code exp} window is evaluated against an injected
	 * {@link Clock} instead of {@code new Date()}.
	 *
	 * <p>
	 * {@link LogoutTokenClaimsVerifier} extends Nimbus's {@link DefaultJWTClaimsVerifier}, which exposes
	 * an overridable {@link DefaultJWTClaimsVerifier#currentTime() currentTime()} hook &mdash; so this is
	 * a one-method override that injects the clock without cloning any Nimbus claim-checking logic.  With
	 * {@link Clock#systemUTC()} the behavior is identical to stock Nimbus.
	 */
	private static final class ClockAwareLogoutTokenClaimsVerifier extends LogoutTokenClaimsVerifier {

		private final Clock clock;

		ClockAwareLogoutTokenClaimsVerifier(Issuer issuer, ClientID clientId, Clock clock) {
			super(issuer, clientId);
			this.clock = clock;
		}

		@Override /* DefaultJWTClaimsVerifier */
		protected Date currentTime() {
			return Date.from(clock.instant());
		}
	}
}
