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

import static org.apache.juneau.commons.utils.Shorts.*;

/**
 * Ion test vectors.
 *
 * <p>
 * Every constant is derived by hand from the Amazon Ion 1.0 specification (binary encoding: type descriptor byte, length
 * field, VarUInt/VarInt/Int/UInt fields) and kept as uppercase hex.  No library is used or required.
 * <c>BODY_*</c> constants are the value bytes only; {@link #doc(String)} prepends the Ion 1.0 version marker
 * (<c>E0 01 00 EA</c>).
 *
 * <h2 class='section'>Regeneration recipe:</h2>
 * <p>
 * Per value: pick the type nibble (<c>0</c> null/pad, <c>1</c> bool, <c>2</c> positive int, <c>3</c> negative int,
 * <c>4</c> float, <c>5</c> decimal, <c>6</c> timestamp, <c>7</c> symbol, <c>8</c> string, <c>9</c> clob, <c>A</c> blob,
 * <c>B</c> list, <c>C</c> sexp, <c>D</c> struct, <c>E</c> annotation) and the length nibble (<c>0-D</c> inline, <c>E</c>
 * followed by a VarUInt length, <c>F</c> null); append the body.  VarUInt writes seven bits per byte, most significant
 * group first, with the high bit set on the last byte.  Decimals are a VarInt exponent followed by a sign-magnitude
 * coefficient.  Floats are IEEE 754 big-endian (4 or 8 bytes).
 */
final class IonVectors {

	private IonVectors() {}

	/** Ion 1.0 binary version marker. */
	static final String IVM = "E00100EA";

	static final String BODY_NULL = "0F";
	static final String BODY_FALSE = "10";
	static final String BODY_TRUE = "11";
	static final String BODY_INT_0 = "20";
	static final String BODY_INT_1 = "2101";
	static final String BODY_INT_NEG1 = "3101";
	static final String BODY_INT_255 = "21FF";
	static final String BODY_INT_256 = "220100";
	static final String BODY_INT_NEG300 = "32012C";
	static final String BODY_FLOAT_1_5 = "483FF8000000000000";
	static final String BODY_FLOAT_0 = "40";
	static final String BODY_DECIMAL_12345_6789 = "55C4075BCD15";
	static final String BODY_STR_EMPTY = "80";
	static final String BODY_STR_A = "8161";
	static final String BODY_STR_14 = "8E8E" + "61".repeat(14);
	static final String BODY_BLOB_0102 = "A20102";
	static final String BODY_LIST_EMPTY = "B0";
	static final String BODY_LIST_1_2 = "B421012102";
	static final String BODY_STRUCT_EMPTY = "D0";

	/** <c>{a:1}</c> as a whole stream with a local symbol table declaring <c>a</c> as symbol 10. */
	static final String DOC_STRUCT_A_1 = "E00100EA" + "E7" + "81" + "83" + "D4" + "87" + "B2" + "8161" + "D3" + "8A" + "2101";

	/** A sorted struct (length nibble 1 means the VarUInt length follows): <c>{name:1}</c> with symbol 4 (<c>name</c>). */
	static final String BODY_SORTED_STRUCT = "D1" + "83" + "84" + "2101";

	/** An annotated integer: annotation symbol 4 wrapping <c>1</c>. */
	static final String BODY_ANNOTATED_INT = "E4" + "81" + "84" + "2101";

	/** Prepends the version marker. */
	static String doc(String body) {
		return IVM + body;
	}

	/** Hex string to bytes. */
	static byte[] bytes(String hex) {
		var h = hex.replace(" ", "");
		var b = new byte[h.length() / 2];
		for (var i = 0; i < b.length; i++)
			b[i] = (byte)Integer.parseInt(h.substring(i * 2, i * 2 + 2), 16);
		return b;
	}

	/** Bytes to uppercase hex. */
	static String hex(byte[] b) {
		var sb = new StringBuilder();
		for (var x : b)
			sb.append(f("%02X", x & 0xFF));
		return sb.toString();
	}
}
