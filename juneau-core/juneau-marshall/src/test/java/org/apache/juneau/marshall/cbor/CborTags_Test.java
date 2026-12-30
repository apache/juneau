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
package org.apache.juneau.marshall.cbor;

import static org.apache.juneau.commons.utils.StringUtils.*;
import static org.junit.jupiter.api.Assertions.*;

import java.math.*;
import java.net.*;
import java.time.*;
import java.util.*;

import org.apache.juneau.*;
import org.apache.juneau.marshall.*;
import org.apache.juneau.marshall.marshaller.*;
import org.apache.juneau.marshall.parser.*;
import org.junit.jupiter.api.*;

/**
 * Tests for CBOR semantic tags emitted by {@link CborSerializer.Builder#useTags()} and decoded by {@link CborParser}.
 */
class CborTags_Test extends TestBase {

	private static final CborSerializer TAGS = CborSerializer.create().useTags().build();

	private static String enc(CborSerializer s, Object o) throws Exception {
		return toSpacedHex(s.write(o));
	}

	private static String tags(Object o) throws Exception {
		return enc(TAGS, o);
	}

	private static <T> T parse(String hex, Class<T> type) throws Exception {
		return CborParser.DEFAULT.read(fromHex(hex.replace(" ", "")), type);
	}

	//------------------------------------------------------------------------------------------------
	// Serializer golden bytes.
	//------------------------------------------------------------------------------------------------

	@Test
	void a01_bigInteger_beyondUint64_positive() throws Exception {
		assertEquals("C2 49 01 00 00 00 00 00 00 00 00", tags(BigInteger.TWO.pow(64)));
	}

	@Test
	void a02_bigInteger_beyondNint64_negative() throws Exception {
		assertEquals("C3 49 01 00 00 00 00 00 00 00 00", tags(BigInteger.TWO.pow(64).negate().subtract(BigInteger.ONE)));
	}

	@Test
	void a03_bigInteger_withinUint64_staysNative() throws Exception {
		assertEquals("1B FF FF FF FF FF FF FF FF", tags(BigInteger.TWO.pow(64).subtract(BigInteger.ONE)));
		assertEquals("3B FF FF FF FF FF FF FF FF", tags(BigInteger.TWO.pow(64).negate()));
	}

	@Test
	void a04_bigDecimal() throws Exception {
		assertEquals("C4 82 21 19 6A B3", tags(new BigDecimal("273.15")));
	}

	@Test
	void a05_bigDecimal_bignumMantissa() throws Exception {
		// 2^64 with scale 0: exponent 0, mantissa is a bignum.
		assertEquals("C4 82 00 C2 49 01 00 00 00 00 00 00 00 00", tags(new BigDecimal(BigInteger.TWO.pow(64))));
	}

	@Test
	void a06_uuid() throws Exception {
		assertEquals("D8 25 50 12 3E 45 67 E8 9B 12 D3 A4 56 42 66 14 17 40 00", tags(UUID.fromString("123e4567-e89b-12d3-a456-426614174000")));
	}

	@Test
	void a07_uri() throws Exception {
		assertEquals("D8 20 6B 68 74 74 70 3A 2F 2F 61 2E 62 2F", tags(URI.create("http://a.b/")));
	}

	@Test
	void a08_dates_tag0() throws Exception {
		var text = "2013-03-21T20:04:00Z";
		var expected = "C0 74 " + toSpacedHex(text.getBytes());
		assertEquals(expected, tags(Instant.parse(text)));
		// A Date is tagged when its configured format carries an offset (the default local format does not, so it stays untagged).
		var iso = CborSerializer.create().useTags().dateFormat(DateFormat.ISO_INSTANT).build();
		assertEquals(expected, enc(iso, Date.from(Instant.parse(text))));
		var d = Date.from(Instant.parse(text));
		assertEquals(enc(CborSerializer.DEFAULT, d), tags(d));
		assertTrue(tags(OffsetDateTime.parse("2013-03-21T20:04:00+00:00")).startsWith("C0 "));
		assertTrue(tags(ZonedDateTime.parse("2013-03-21T20:04:00Z")).startsWith("C0 "));
		var cal = new GregorianCalendar(TimeZone.getTimeZone("UTC"));
		cal.setTimeInMillis(1363896240000L);
		assertTrue(tags(cal).startsWith("C0 "));
	}

	@Test
	void a09_localTypesAndDuration_untagged() throws Exception {
		assertEquals(enc(CborSerializer.DEFAULT, LocalDateTime.parse("2013-03-21T20:04:00")), tags(LocalDateTime.parse("2013-03-21T20:04:00")));
		assertEquals(enc(CborSerializer.DEFAULT, Duration.ofSeconds(5)), tags(Duration.ofSeconds(5)));
		assertEquals(enc(CborSerializer.DEFAULT, LocalDate.parse("2013-03-21")), tags(LocalDate.parse("2013-03-21")));
	}

	@Test
	void a10_nonRfc3339DateFormat_untagged() throws Exception {
		var s = CborSerializer.create().useTags().dateFormat(DateFormat.MILLIS).build();
		var plain = CborSerializer.create().dateFormat(DateFormat.MILLIS).build();
		var d = new Date(1363896240000L);
		assertEquals(enc(plain, d), enc(s, d));
	}

	@Test
	void a11_defaultBytesUnchanged() throws Exception {
		var big = BigInteger.TWO.pow(64);
		assertEquals(enc(CborSerializer.DEFAULT, big), enc(CborSerializer.create().useTags(false).build(), big));
		assertTrue(enc(CborSerializer.DEFAULT, big).startsWith("74 "), "decimal string by default");
		assertTrue(enc(CborSerializer.DEFAULT, new BigDecimal("273.15")).startsWith("66 "));
		assertTrue(enc(CborSerializer.DEFAULT, UUID.randomUUID()).startsWith("78 24 "));
		assertTrue(enc(CborSerializer.DEFAULT, URI.create("http://a.b/")).startsWith("6B "));
		assertTrue(enc(CborSerializer.DEFAULT, Instant.parse("2013-03-21T20:04:00Z")).startsWith("74 "));
	}

	@Test
	void a12_tagsInsideBean() throws Exception {
		var b = new Bean();
		b.id = UUID.fromString("123e4567-e89b-12d3-a456-426614174000");
		b.amount = new BigDecimal("273.15");
		var out = CborParser.DEFAULT.read(TAGS.write(b), Bean.class);
		assertEquals(b.id, out.id);
		assertEquals(b.amount, out.amount);
	}

	public static class Bean {
		public UUID id;
		public BigDecimal amount;
	}

	@Test
	void a13_configAnnotation() throws Exception {
		var s = CborSerializer.create().applyAnnotations(Config.class).build();
		assertEquals("C4 82 21 19 6A B3", enc(s, new BigDecimal("273.15")));
	}

	@CborConfig(useTags="true")
	public static class Config {}

	//------------------------------------------------------------------------------------------------
	// Round trips.
	//------------------------------------------------------------------------------------------------

	@Test
	void b01_roundTrips() throws Exception {
		for (var o : new Object[] { BigInteger.TWO.pow(64), BigInteger.TWO.pow(200).negate(), new BigInteger("123456789012345678901234567890"), BigInteger.TEN }) {
			assertEquals(o, CborParser.DEFAULT.read(TAGS.write(o), BigInteger.class));
		}
		for (var o : new BigDecimal[] { new BigDecimal("273.15"), new BigDecimal("-1.5E+30"), new BigDecimal("1E-400"), new BigDecimal(BigInteger.TWO.pow(70), 5), BigDecimal.ZERO }) {
			assertEquals(o, CborParser.DEFAULT.read(TAGS.write(o), BigDecimal.class));
		}
		var u = UUID.randomUUID();
		assertEquals(u, CborParser.DEFAULT.read(TAGS.write(u), UUID.class));
		assertEquals(u.toString(), CborParser.DEFAULT.read(TAGS.write(u), String.class));
		var uri = URI.create("http://a.b/c?d=e");
		assertEquals(uri, CborParser.DEFAULT.read(TAGS.write(uri), URI.class));
		var i = Instant.parse("2013-03-21T20:04:00Z");
		assertEquals(i, CborParser.DEFAULT.read(TAGS.write(i), Instant.class));
		var d = new Date(1363896240000L);
		var iso = CborSerializer.create().useTags().dateFormat(DateFormat.ISO_INSTANT).build();
		assertEquals(d, CborParser.DEFAULT.read(iso.write(d), Date.class));
	}

	@Test
	void b02_objectTarget() throws Exception {
		var u = UUID.randomUUID();
		assertEquals(u, CborParser.DEFAULT.read(TAGS.write(u), Object.class));
		assertEquals(new BigDecimal("273.15"), CborParser.DEFAULT.read(TAGS.write(new BigDecimal("273.15")), Object.class));
		assertEquals(BigInteger.TWO.pow(64), CborParser.DEFAULT.read(TAGS.write(BigInteger.TWO.pow(64)), Object.class));
	}

	//------------------------------------------------------------------------------------------------
	// Parser vectors.
	//------------------------------------------------------------------------------------------------

	@Test
	void c01_rfc8949_vectors() throws Exception {
		// Tag 2 and 3 bignums (RFC 8949 appendix A).
		assertEquals(new BigInteger("18446744073709551616"), parse("C2 49 01 00 00 00 00 00 00 00 00", BigInteger.class));
		assertEquals(new BigInteger("-18446744073709551617"), parse("C3 49 01 00 00 00 00 00 00 00 00", BigInteger.class));
		// Tag 4 decimal fraction.
		assertEquals(new BigDecimal("273.15"), parse("C4 82 21 19 6A B3", BigDecimal.class));
		// Tag 0 date and tag 32 URI.
		assertEquals(Instant.parse("2013-03-21T20:04:00Z"), parse("C0 74 32 30 31 33 2D 30 33 2D 32 31 54 32 30 3A 30 34 3A 30 30 5A", Instant.class));
		assertEquals(URI.create("http://www.example.com"), parse("D8 20 76 68 74 74 70 3A 2F 2F 77 77 77 2E 65 78 61 6D 70 6C 65 2E 63 6F 6D", URI.class));
	}

	@Test
	void c02_unknownTagIgnored() throws Exception {
		assertEquals("abc", parse("D9 FF FF 63 61 62 63", String.class));
		assertEquals(5, parse("C1 05", Integer.class));
		assertEquals(Integer.valueOf(1363896240), parse("C1 1A 51 4B 67 B0", Integer.class));
	}

	@Test
	void c03_tag4_overString_throws() {
		assertThrows(ParseException.class, () -> parse("C4 63 61 62 63", BigDecimal.class));
		assertThrows(ParseException.class, () -> parse("C4 81 01", BigDecimal.class));
	}

	@Test
	void c04_knownTags_wrongShape_throw() {
		assertThrows(ParseException.class, () -> parse("C2 63 61 62 63", BigInteger.class));
		assertThrows(ParseException.class, () -> parse("C3 01", BigInteger.class));
		assertThrows(ParseException.class, () -> parse("D8 25 43 01 02 03", UUID.class));
		assertThrows(ParseException.class, () -> parse("D8 25 63 61 62 63", UUID.class));
		assertThrows(ParseException.class, () -> parse("D8 20 01", URI.class));
		assertThrows(ParseException.class, () -> parse("C0 01", Instant.class));
	}

	@Test
	void c04b_bignumDecimalUuidTags_overNull_throw() {
		assertThrows(ParseException.class, () -> parse("C2 F6", BigInteger.class));
		assertThrows(ParseException.class, () -> parse("C3 F6", BigInteger.class));
		assertThrows(ParseException.class, () -> parse("C4 F6", BigDecimal.class));
		assertThrows(ParseException.class, () -> parse("D8 25 F6", UUID.class));
	}

	@Test
	void c04c_unrelatedTag_overNull_isNull() throws Exception {
		assertNull(parse("D9 D9 F7 F6", String.class));
		assertNull(parse("D8 63 F6", String.class));
	}

	@Test
	void c05_tagChain_bounded() throws Exception {
		var sb = new StringBuilder();
		for (var i = 0; i < 64; i++)
			sb.append("C0 ");
		assertEquals("a", parse(sb + "61 61", String.class));
		assertThrows(ParseException.class, () -> parse(sb + "C0 61 61", String.class));
	}

	@Test
	void c06_legacyStringForms_stillParse() throws Exception {
		var big = BigInteger.TWO.pow(70);
		assertEquals(big, CborParser.DEFAULT.read(CborSerializer.DEFAULT.write(big), BigInteger.class));
		assertEquals(new BigDecimal("273.15"), CborParser.DEFAULT.read(CborSerializer.DEFAULT.write(new BigDecimal("273.15")), BigDecimal.class));
	}

	//------------------------------------------------------------------------------------------------
	// Annotate / trace.
	//------------------------------------------------------------------------------------------------

	@Test
	void d01_annotate_showsTag() throws Exception {
		var ab = TAGS.annotate(new BigDecimal("273.15"));
		var text = ab.toText();
		assertTrue(text.contains("tag(4)"), text);
		assertTrue(text.contains("array(2)"), text);
		assertEquals("C48221196AB3", HexFormat.of().withUpperCase().formatHex(ab.bytes()));
	}
}
