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

import static org.apache.juneau.commons.utils.Shorts.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.nio.charset.*;
import java.security.*;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.*;
import java.util.function.Function;
import java.util.zip.*;

import org.apache.juneau.*;
import org.apache.juneau.rest.server.auth.*;
import org.junit.jupiter.api.*;
import org.mockito.ArgumentCaptor;
import org.opensaml.security.credential.*;

import jakarta.servlet.http.*;

/**
 * Tests for {@link SamlAuthFilter} &mdash; path matching, binding selection, request-parameter extraction,
 * and the REDIRECT-binding deflate path.
 *
 * @since 10.0.0
 */
@SuppressWarnings({
	"java:S5778"  // assertThrows lambdas with chained calls; intermediate invocations do not throw in practice
})
class SamlAuthFilter_Test extends TestBase {

	private static SamlAssertionValidator validator(Function<String,Principal> impl) throws Exception {
		var kp = KeyPairGenerator.getInstance("RSA");
		kp.initialize(2048);
		var pair = kp.generateKeyPair();
		return new SamlAssertionValidator(
				SamlAssertionValidator.create().recipient(SamlTestSupport.ACS).allowIdpInitiated()
					.spEntityId("https://sp.example.com")
					.expectedIssuer("https://idp.example.com")
					.signingCredential(new BasicCredential(pair.getPublic(), pair.getPrivate()))) {
			@Override public Principal validate(String xml, String binding) {
				return impl.apply(xml);
			}
		};
	}

	private static HttpServletRequest req(String path, String samlResponse) {
		return req(path, samlResponse, "POST");
	}

	private static HttpServletRequest req(String path, String samlResponse, String method) {
		var r = mock(HttpServletRequest.class);
		when(r.getMethod()).thenReturn(method);
		when(r.getPathInfo()).thenReturn(path);
		when(r.getServletPath()).thenReturn(path);
		when(r.getParameter("SAMLResponse")).thenReturn(samlResponse);
		when(r.getRequestURL()).thenReturn(new StringBuffer("https://sp.example.com" + path));
		return r;
	}

	@Test void a01_wrongPath_returnsEmpty() throws Exception {
		var f = SamlAuthFilter.create().validator(validator(x -> null)).build();
		assertTrue(f.authenticate(req("/something-else", "anything")).isEmpty());
	}

	@Test void a02_missingParameter_returnsEmpty() throws Exception {
		var f = SamlAuthFilter.create().validator(validator(x -> null)).build();
		assertTrue(f.authenticate(req("/saml/acs", null)).isEmpty());
	}

	@Test void b01_post_decodes_base64() throws Exception {
		var xml = "<dummy/>";
		var b64 = Base64.getEncoder().encodeToString(xml.getBytes(StandardCharsets.UTF_8));
		var received = new String[1];
		var v = validator(x -> { received[0] = x; return new ClaimsPrincipal("alice", Map.of()); });
		var f = SamlAuthFilter.create().validator(v).build();
		var result = f.authenticate(req("/saml/acs", b64));
		assertTrue(result.isPresent());
		assertEquals("<dummy/>", received[0]);
	}

	@Test void b02_redirect_deflateThenBase64_decodes() throws Exception {
		var xml = "<dummy>redirect-content</dummy>";
		var raw = xml.getBytes(StandardCharsets.UTF_8);
		var deflater = new Deflater(Deflater.DEFAULT_COMPRESSION, true);
		deflater.setInput(raw);
		deflater.finish();
		var buf = new byte[256];
		int n = deflater.deflate(buf);
		deflater.end();
		var compressed = Arrays.copyOf(buf, n);
		var b64 = Base64.getEncoder().encodeToString(compressed);
		var received = new String[1];
		var v = validator(x -> { received[0] = x; return new ClaimsPrincipal("alice", Map.of()); });
		var f = SamlAuthFilter.create().binding(SamlBinding.REDIRECT).validator(v).build();
		var result = f.authenticate(req("/saml/acs", b64, "GET"));
		assertTrue(result.isPresent());
		assertEquals("<dummy>redirect-content</dummy>", received[0]);
	}

	@Test void c01_validatorThrows_propagatesWithChallenge() throws Exception {
		var v = validator(x -> { throw new AuthenticationException("bad assertion"); });
		var f = SamlAuthFilter.create().validator(v).build();
		var b64 = Base64.getEncoder().encodeToString("<x/>".getBytes(StandardCharsets.UTF_8));
		var ex = assertThrows(AuthenticationException.class, () -> f.authenticate(req("/saml/acs", b64)));
		assertTrue(ex.getHeaders().stream().anyMatch(h -> eqic("WWW-Authenticate", h.getName())));
	}

	@Test void c02_validatorReturnsNull_throws() throws Exception {
		var v = validator(x -> null);
		var f = SamlAuthFilter.create().validator(v).build();
		var b64 = Base64.getEncoder().encodeToString("<x/>".getBytes(StandardCharsets.UTF_8));
		assertThrows(AuthenticationException.class, () -> f.authenticate(req("/saml/acs", b64)));
	}

	@Test void d01_builder_validatorRequired() {
		assertThrows(IllegalStateException.class, () -> SamlAuthFilter.create().build());
	}

	@Test void d02_rolesClaim_extractsList() throws Exception {
		var cp = new ClaimsPrincipal("alice", Map.of("roles", List.of("admin", "user")));
		var v = validator(x -> cp);
		var f = SamlAuthFilter.create().validator(v).build();
		var b64 = Base64.getEncoder().encodeToString("<x/>".getBytes(StandardCharsets.UTF_8));
		var result = f.authenticate(req("/saml/acs", b64));
		assertEquals(Set.of("admin", "user"), result.get().getRoles());
	}

	// -----------------------------------------------------------------------------------------------------------------
	// E: matchesPath — pathInfo null falls through to servletPath; both null → false
	// -----------------------------------------------------------------------------------------------------------------

	@Test void e01_pathInfo_null_fallsToServletPath() throws Exception {
		// pathInfo==null → use servletPath; servletPath=="/saml/acs" → matches
		var r = mock(HttpServletRequest.class);
		when(r.getMethod()).thenReturn("POST");
		when(r.getPathInfo()).thenReturn(null);
		when(r.getServletPath()).thenReturn("/saml/acs");
		var b64 = Base64.getEncoder().encodeToString("<x/>".getBytes(StandardCharsets.UTF_8));
		when(r.getParameter("SAMLResponse")).thenReturn(b64);
		when(r.getRequestURL()).thenReturn(new StringBuffer("https://sp.example.com/saml/acs"));
		var cp = new ClaimsPrincipal("bob", Map.of());
		var f = SamlAuthFilter.create().validator(validator(x -> cp)).build();
		assertTrue(f.authenticate(r).isPresent());
	}

	@Test void e02_bothPathNull_returnsEmpty() throws Exception {
		// pathInfo==null, servletPath==null → s==null → filter does not apply
		var r = mock(HttpServletRequest.class);
		when(r.getPathInfo()).thenReturn(null);
		when(r.getServletPath()).thenReturn(null);
		when(r.getParameter("SAMLResponse")).thenReturn("anything");
		var f = SamlAuthFilter.create().validator(validator(x -> new ClaimsPrincipal("x", Map.of()))).build();
		assertTrue(f.authenticate(r).isEmpty());
	}

	// -----------------------------------------------------------------------------------------------------------------
	// F: invalid base64 → AuthenticationException (decodeSamlResponse line 227)
	// -----------------------------------------------------------------------------------------------------------------

	@Test void f01_invalidBase64_throws() throws Exception {
		var f = SamlAuthFilter.create().validator(validator(x -> new ClaimsPrincipal("x", Map.of()))).build();
		assertThrows(AuthenticationException.class, () -> f.authenticate(req("/saml/acs", "!!!not-base64!!!")));
	}

	// -----------------------------------------------------------------------------------------------------------------
	// G: validator throws RuntimeException → wrapped in AuthenticationException (runValidator line 271)
	// -----------------------------------------------------------------------------------------------------------------

	@Test void g01_validatorRuntimeException_wrapped() throws Exception {
		var v = validator(x -> { throw new RuntimeException("unexpected"); });
		var f = SamlAuthFilter.create().validator(v).build();
		var b64 = Base64.getEncoder().encodeToString("<x/>".getBytes(StandardCharsets.UTF_8));
		var ex = assertThrows(AuthenticationException.class, () -> f.authenticate(req("/saml/acs", b64)));
		assertTrue(ex.getMessage().contains("SAML validation failed") || ex.getCause() instanceof RuntimeException);
	}

	// -----------------------------------------------------------------------------------------------------------------
	// H: extractRoles — non-ClaimsPrincipal → empty roles; rolesClaim single String value → one-element role set
	// -----------------------------------------------------------------------------------------------------------------

	@Test void h01_nonClaimsPrincipal_emptyRoles() throws Exception {
		// Principal is not a ClaimsPrincipal → extractRoles returns emptySet()
		var v = validator(x -> (Principal) () -> "plain-principal");
		var f = SamlAuthFilter.create().validator(v).build();
		var b64 = Base64.getEncoder().encodeToString("<x/>".getBytes(StandardCharsets.UTF_8));
		var result = f.authenticate(req("/saml/acs", b64));
		assertTrue(result.isPresent());
		assertTrue(result.get().getRoles().isEmpty());
	}

	@Test void h02_rolesClaim_singleString_oneRole() throws Exception {
		// roles claim is a single String → extractRoles returns a one-element set
		var cp = new ClaimsPrincipal("alice", Map.of("roles", "admin"));
		var v = validator(x -> cp);
		var f = SamlAuthFilter.create().validator(v).build();
		var b64 = Base64.getEncoder().encodeToString("<x/>".getBytes(StandardCharsets.UTF_8));
		var result = f.authenticate(req("/saml/acs", b64));
		assertTrue(result.isPresent());
		assertEquals(Set.of("admin"), result.get().getRoles());
	}

	@Test void h03_rolesClaim_listWithNonStringItem_skipped() throws Exception {
		// List contains a non-String element → item instanceof String is false → item skipped
		List<Object> roles = l("admin", 42 /* non-String item */, "user");
		var cp = new ClaimsPrincipal("alice", Map.of("roles", roles));
		var v = validator(x -> cp);
		var f = SamlAuthFilter.create().validator(v).build();
		var b64 = Base64.getEncoder().encodeToString("<x/>".getBytes(StandardCharsets.UTF_8));
		var result = f.authenticate(req("/saml/acs", b64));
		assertTrue(result.isPresent());
		assertEquals(Set.of("admin", "user"), result.get().getRoles());
	}

	// -----------------------------------------------------------------------------------------------------------------
	// I: inflate() — malformed/truncated DEFLATE stream paths (lines 244-247)
	// -----------------------------------------------------------------------------------------------------------------

	@Test void i01_redirect_malformedDeflate_dataFormatException() throws Exception {
		// Random bytes → Inflater.inflate() throws DataFormatException → caught → IOException → AuthenticationException
		var v = validator(x -> new ClaimsPrincipal("x", Map.of()));
		var f = SamlAuthFilter.create().binding(SamlBinding.REDIRECT).validator(v).build();
		var b64 = Base64.getEncoder().encodeToString(new byte[]{(byte)0xff, (byte)0xfe, 0x01, 0x02, 0x03, 0x04});
		assertThrows(AuthenticationException.class, () -> f.authenticate(req("/saml/acs", b64, "GET")));
	}

	// -----------------------------------------------------------------------------------------------------------------
	// Request method and browser binding
	// -----------------------------------------------------------------------------------------------------------------

	@Test void j01_post_getRequest_ignored() throws Exception {
		var f = SamlAuthFilter.create().validator(validator(x -> new ClaimsPrincipal("x", Map.of()))).build();
		assertTrue(f.authenticate(req("/saml/acs", "anything", "GET")).isEmpty());
	}

	@Test void j02_redirect_postRequest_ignored() throws Exception {
		var f = SamlAuthFilter.create().binding(SamlBinding.REDIRECT).validator(validator(x -> new ClaimsPrincipal("x", Map.of()))).build();
		assertTrue(f.authenticate(req("/saml/acs", "anything", "POST")).isEmpty());
	}

	@Test void j03_bindingCookie_passedToValidator() throws Exception {
		var received = new String[1];
		var kp = KeyPairGenerator.getInstance("RSA");
		kp.initialize(2048);
		var pair = kp.generateKeyPair();
		var v = new SamlAssertionValidator(
			SamlAssertionValidator.create().recipient(SamlTestSupport.ACS).allowIdpInitiated()
				.spEntityId("https://sp.example.com")
				.expectedIssuer("https://idp.example.com")
				.signingCredential(new BasicCredential(pair.getPublic(), pair.getPrivate()))) {
			@Override public Principal validate(String xml, String binding) {
				received[0] = binding;
				return new ClaimsPrincipal("alice", Map.of());
			}
		};
		var r = req("/saml/acs", Base64.getEncoder().encodeToString("<x/>".getBytes(StandardCharsets.UTF_8)));
		when(r.getCookies()).thenReturn(new Cookie[]{new Cookie("other", "no"), new Cookie("MY_BIND", "secret-1")});
		var f = SamlAuthFilter.create().validator(v).bindingCookieName("MY_BIND").build();
		assertTrue(f.authenticate(r).isPresent());
		assertEquals("secret-1", received[0]);
	}

	private static SamlAssertionValidator.Builder loginBase(BasicCredential cred) {
		return SamlAssertionValidator.create().recipient(SamlTestSupport.ACS)
			.spEntityId("https://sp.example.com")
			.expectedIssuer("https://idp.example.com")
			.signingCredential(cred);
	}

	private static Cookie startLogin(SamlAuthFilter f, String id) {
		var res = mock(HttpServletResponse.class);
		var captor = ArgumentCaptor.forClass(Cookie.class);
		f.startLogin(res, id);
		verify(res).addCookie(captor.capture());
		return captor.getValue();
	}

	@Test void k01_startLogin_cookieAttributes() throws Exception {
		var cred = SamlTestSupport.credential(SamlTestSupport.generateRsaKeyPair());
		var v = loginBase(cred).authnRequestTtl(Duration.ofMinutes(5)).build();
		var c = startLogin(SamlAuthFilter.create().validator(v).build(), "_req-1");
		assertEquals("SAML_LOGIN", c.getName());
		assertFalse(c.getValue().isEmpty());
		assertTrue(c.getSecure());
		assertTrue(c.isHttpOnly());
		assertEquals("None", c.getAttribute("SameSite"));
		assertEquals("/", c.getPath());
		assertEquals(300, c.getMaxAge());
	}

	@Test void k02_startLogin_customCookieName() throws Exception {
		var cred = SamlTestSupport.credential(SamlTestSupport.generateRsaKeyPair());
		var f = SamlAuthFilter.create().validator(loginBase(cred).build()).bindingCookieName("MY_BIND").build();
		assertEquals("MY_BIND", startLogin(f, "_req-2").getName());
	}

	@Test void k03_startLogin_roundTrip_filterAcceptsCookie() throws Exception {
		var now = Instant.parse("2026-01-01T00:00:00Z");
		var cred = SamlTestSupport.credential(SamlTestSupport.generateRsaKeyPair());
		var v = loginBase(cred).clock(Clock.fixed(now, ZoneOffset.UTC)).build();
		var f = SamlAuthFilter.create().validator(v).build();
		var c = startLogin(f, "_req-3");
		var sc = SamlTestSupport.bearerConfirmation(SamlTestSupport.ACS, null, now.plusSeconds(300), "_req-3", null);
		var assertion = SamlTestSupport.buildMinimalAssertionWithSubject("https://idp.example.com", "https://sp.example.com",
			SamlTestSupport.subjectWithConfirmations("alice", sc), now.minusSeconds(60), now.plusSeconds(300));
		var xml = SamlTestSupport.signAndBuildResponse(cred, "https://idp.example.com", assertion);
		var b64 = Base64.getEncoder().encodeToString(xml.getBytes(StandardCharsets.UTF_8));
		var withCookie = req("/saml/acs", b64);
		when(withCookie.getCookies()).thenReturn(new Cookie[]{c});
		assertEquals("alice", f.authenticate(withCookie).get().getPrincipal().getName());
	}
}
