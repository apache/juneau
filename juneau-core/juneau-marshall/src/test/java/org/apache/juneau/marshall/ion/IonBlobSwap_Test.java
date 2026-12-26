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
package org.apache.juneau.marshall.ion;

import static org.junit.jupiter.api.Assertions.*;

import org.apache.juneau.*;
import org.apache.juneau.marshall.*;
import org.apache.juneau.marshall.swap.spi.*;
import org.junit.jupiter.api.*;

/**
 * Blob handling together with swaps and non-binary target types.
 */
@SuppressWarnings({
	"java:S1192" // Duplicated literals read more clearly inline than as constants.
})
class IonBlobSwap_Test extends TestBase {

	public static class Wrapper {
		public byte[] bytes;
		public Wrapper() {}
		public Wrapper(byte[] b) { bytes = b; }
	}

	public static class WrapperSwap extends ObjectSwap<Wrapper,byte[]> {
		@Override
		public byte[] swap(MarshallingSession session, Wrapper o) { return o.bytes; }
		@Override
		public Wrapper unswap(MarshallingSession session, byte[] o, ClassMeta<?> hint, String attrName) { return new Wrapper(o); }
	}

	public static class BytesToStringSwap extends ObjectSwap<byte[],String> {
		@Override
		public String swap(MarshallingSession session, byte[] o) { return "swapped"; }
		@Override
		public byte[] unswap(MarshallingSession session, String o, ClassMeta<?> hint, String attrName) { return new byte[] {9}; }
	}

	//------------------------------------------------------------------------------------------------------------------
	// Text
	//------------------------------------------------------------------------------------------------------------------

	@Test void a01_textBlobToSwappedType() throws Exception {
		var s = IonSerializer.create().swaps(WrapperSwap.class).build();
		var p = IonParser.create().swaps(WrapperSwap.class).build();
		var text = s.write(new Wrapper(new byte[] {1, 2, 3}));
		assertEquals("{{ AQID }}", text);
		assertArrayEquals(new byte[] {1, 2, 3}, p.read(text, Wrapper.class).bytes);
	}

	@Test void a02_textBlobIgnoresByteArraySwap() throws Exception {
		var p = IonParser.create().swaps(BytesToStringSwap.class).build();
		assertArrayEquals(new byte[] {1, 2, 3}, p.read("{{ AQID }}", byte[].class));
	}

	@Test void a03_textBlobToString() throws Exception {
		assertNotNull(IonParser.DEFAULT.read("{{ AQID }}", String.class));
	}

	//------------------------------------------------------------------------------------------------------------------
	// Binary
	//------------------------------------------------------------------------------------------------------------------

	@Test void b01_binaryBlobToSwappedType() throws Exception {
		var s = IonBinarySerializer.create().swaps(WrapperSwap.class).build();
		var p = IonBinaryParser.create().swaps(WrapperSwap.class).build();
		var bytes = s.write(new Wrapper(new byte[] {1, 2, 3}));
		assertArrayEquals(new byte[] {1, 2, 3}, p.read(bytes, Wrapper.class).bytes);
	}

	@Test void b02_binaryBlobIgnoresByteArraySwap() throws Exception {
		var p = IonBinaryParser.create().swaps(BytesToStringSwap.class).build();
		assertArrayEquals(new byte[] {1, 2, 3}, p.read(IonBinarySerializer.DEFAULT.write(new byte[] {1, 2, 3}), byte[].class));
	}

	@Test void b03_binaryBlobToString() throws Exception {
		assertNotNull(IonBinaryParser.DEFAULT.read(IonBinarySerializer.DEFAULT.write(new byte[] {1, 2, 3}), String.class));
	}

	@Test void b04_binaryStringToByteArrayNotSet() throws Exception {
		// A string value read into byte[] with no BinaryFormat configured goes through the generic conversion.
		assertNotNull(IonBinaryParser.DEFAULT.read(IonBinarySerializer.DEFAULT.write("abc"), byte[].class));
	}

	@Test void b05_binaryStringToByteArrayBase64() throws Exception {
		var b = IonBinaryParser.DEFAULT_BASE64.read(IonBinarySerializer.DEFAULT.write("AQID"), byte[].class);
		assertArrayEquals(new byte[] {1, 2, 3}, b);
	}
}
