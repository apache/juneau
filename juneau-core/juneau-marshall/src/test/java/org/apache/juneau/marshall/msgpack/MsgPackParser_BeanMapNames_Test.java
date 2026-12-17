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

import org.apache.juneau.marshall.parser.*;
import org.junit.jupiter.api.*;

/**
 * Tests property-name and setter failure handling when MessagePack maps are read into beans.
 */
class MsgPackParser_BeanMapNames_Test {

	public static class A {
		public String a;
	}

	public static class B {
		private int a;
		public int getA() { return a; }
		public void setA(int value) { throw new IllegalStateException("rejected"); }
	}

	@Test void a01_nullKeyRejectedWithParseException() {
		var in = new byte[]{(byte)0x81, (byte)0xC0, 0x01};
		assertThrows(ParseException.class, () -> MsgPackParser.DEFAULT.read(in, A.class));
	}

	@Test void a02_setterFailureIsNotMaskedAtTopLevel() {
		var in = new byte[]{(byte)0x81, (byte)0xA1, 'a', 0x01};
		var e = assertThrows(Exception.class, () -> MsgPackParser.DEFAULT.read(in, B.class));
		assertFalse(e instanceof NullPointerException, String.valueOf(e));
	}
}
