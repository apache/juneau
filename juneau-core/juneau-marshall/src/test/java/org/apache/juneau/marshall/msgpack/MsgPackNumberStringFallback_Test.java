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
package org.apache.juneau.marshall.msgpack;

import static org.junit.jupiter.api.Assertions.*;

import java.math.*;

import org.apache.juneau.*;
import org.apache.juneau.marshall.serializer.*;
import org.junit.jupiter.api.*;

/**
 * Tests the opt-in string fallback for numbers that MessagePack cannot hold.
 */
class MsgPackNumberStringFallback_Test extends TestBase {

	public static class Big {
		public BigDecimal dec;
		public BigInteger num;
	}

	private static Big big(String dec, String num) {
		var b = new Big();
		b.dec = dec == null ? null : new BigDecimal(dec);
		b.num = num == null ? null : new BigInteger(num);
		return b;
	}

	private static final MsgPackSerializer ON = MsgPackSerializer.create().numberStringFallback().build();

	@Test void a01_outOfRangeValuesRoundTrip() throws Exception {
		var in = big("12345678901234567890.123456789", "123456789012345678901234567890");
		var out = MsgPackParser.DEFAULT.read(ON.write(in), Big.class);
		assertEquals(in.dec, out.dec);
		assertEquals(in.num, out.num);
	}

	@Test void a02_negativeBeyondLongAndHugeExponent() throws Exception {
		var in = big("1E+400", "-9223372036854775809");
		var out = MsgPackParser.DEFAULT.read(ON.write(in), Big.class);
		assertEquals(0, in.dec.compareTo(out.dec));
		assertEquals(in.num, out.num);
	}

	@Test void a03_valuesThatFitKeepNumericBytes() throws Exception {
		var off = MsgPackSerializer.DEFAULT;
		for (var in : new Big[] { big("1.5", "42"), big("0.1", "9223372036854775807"), big("-2", "18446744073709551615"), big("3", "-9223372036854775808") })
			assertArrayEquals(off.write(in), ON.write(in));
	}

	@Test void a04_otherNumbersUnchanged() throws Exception {
		assertArrayEquals(MsgPackSerializer.DEFAULT.write(7L), ON.write(7L));
		assertArrayEquals(MsgPackSerializer.DEFAULT.write(7.5d), ON.write(7.5d));
	}

	@Test void a05_writtenAsString() throws Exception {
		var bytes = ON.write(new BigInteger("18446744073709551616"));
		assertEquals("18446744073709551616", MsgPackParser.DEFAULT.read(bytes, String.class));
		assertEquals(new BigInteger("18446744073709551616"), MsgPackParser.DEFAULT.read(bytes, BigInteger.class));
	}

	@Test void a06_defaultStillThrows() {
		var bigInt = big(null, "18446744073709551616");
		var bigDec = big("12345678901234567890.123456789", null);
		var off = MsgPackSerializer.create().numberStringFallback(false).build();
		var value = new BigInteger("18446744073709551616");
		assertThrows(SerializeException.class, () -> MsgPackSerializer.DEFAULT.write(bigInt));
		assertThrows(SerializeException.class, () -> MsgPackSerializer.DEFAULT.write(bigDec));
		assertThrows(SerializeException.class, () -> off.write(value));
	}

	@Test void a07_copyKeepsSetting() throws Exception {
		var s = ON.copy().build();
		assertEquals("18446744073709551616", MsgPackParser.DEFAULT.read(s.write(new BigInteger("18446744073709551616")), String.class));
	}

	@Test void a08_builderCopyKeepsSetting() throws Exception {
		var s = MsgPackSerializer.create().numberStringFallback().copy().build();
		assertEquals("18446744073709551616", MsgPackParser.DEFAULT.read(s.write(new BigInteger("18446744073709551616")), String.class));
	}
}
