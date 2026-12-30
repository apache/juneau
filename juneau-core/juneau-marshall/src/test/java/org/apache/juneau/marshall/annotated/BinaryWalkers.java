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
package org.apache.juneau.marshall.annotated;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.charset.*;
import java.util.*;

import org.apache.juneau.marshall.marshaller.Json;

/**
 * Independent token walkers used as an oracle for the traced offsets, lengths, depths and kinds.
 *
 * <p>
 * Each walker decodes the wire bytes directly and has no knowledge of the tracer.
 */
final class BinaryWalkers {

	private BinaryWalkers() {}

	/** Returns <c>offset:length:depth:KIND</c> for every token in a CBOR payload (a break is a token at its container's depth). */
	static List<String> cbor(byte[] b) {
		var out = new ArrayList<String>();
		var pos = new int[] {0};
		while (pos[0] < b.length)
			cborItem(b, pos, 0, out);
		return out;
	}

	private static void cborItem(byte[] b, int[] pos, int depth, List<String> out) {
		var start = pos[0];
		var ib = b[start] & 0xFF;
		var major = ib >> 5;
		var ai = ib & 31;
		var headLen = 1;
		long arg = ai;
		if (ai == 24) { headLen = 2; arg = b[start + 1] & 0xFF; }
		else if (ai == 25) { headLen = 3; arg = ((b[start + 1] & 0xFF) << 8) | (b[start + 2] & 0xFF); }
		else if (ai == 26) { headLen = 5; arg = 0; for (var i = 1; i <= 4; i++) arg = (arg << 8) | (b[start + i] & 0xFF); }
		else if (ai == 27) { headLen = 9; arg = 0; for (var i = 1; i <= 8; i++) arg = (arg << 8) | (b[start + i] & 0xFF); }
		switch (major) {
			case 0, 1 -> { pos[0] = start + headLen; out.add(tok(start, headLen, depth, BinaryKind.INTEGER)); }
			case 2, 3 -> {
				pos[0] = start + headLen + (int)arg;
				out.add(tok(start, pos[0] - start, depth, major == 2 ? BinaryKind.BINARY : BinaryKind.STRING));
			}
			case 4, 5 -> {
				var kind = major == 4 ? BinaryKind.ARRAY : BinaryKind.MAP;
				pos[0] = start + headLen;
				out.add(tok(start, headLen, depth, kind));
				if (ai == 31) {
					while ((b[pos[0]] & 0xFF) != 0xFF)
						cborItem(b, pos, depth + 1, out);
					out.add(tok(pos[0], 1, depth, BinaryKind.BREAK));
					pos[0]++;
				} else {
					var n = arg * (major == 5 ? 2 : 1);
					for (var i = 0L; i < n; i++)
						cborItem(b, pos, depth + 1, out);
				}
			}
			case 6 -> {
				pos[0] = start + headLen;
				out.add(tok(start, headLen, depth, BinaryKind.TAG));
				cborItem(b, pos, depth, out);
			}
			default -> {
				pos[0] = start + headLen;
				BinaryKind k;
				if (ai == 20 || ai == 21)
					k = BinaryKind.BOOLEAN;
				else if (ai == 22)
					k = BinaryKind.NULL;
				else if (ai >= 25 && ai <= 27)
					k = BinaryKind.FLOAT;
				else
					k = BinaryKind.SIMPLE;
				out.add(tok(start, headLen, depth, k));
			}
		}
	}

	/** Returns <c>offset:length:depth:KIND</c> for every token in a MessagePack payload. */
	static List<String> msgpack(byte[] b) {
		var out = new ArrayList<String>();
		var pos = new int[] {0};
		while (pos[0] < b.length)
			mpItem(b, pos, 0, out);
		return out;
	}

	private static int be(byte[] b, int at, int n) {
		var v = 0;
		for (var i = 0; i < n; i++)
			v = (v << 8) | (b[at + i] & 0xFF);
		return v;
	}

	private static void mpItem(byte[] b, int[] pos, int depth, List<String> out) {
		var start = pos[0];
		var t = b[start] & 0xFF;
		int len;
		BinaryKind kind;
		var children = 0;
		if (t <= 0x7F || t >= 0xE0) { len = 1; kind = BinaryKind.INTEGER; }
		else if (t <= 0x8F) { len = 1; kind = BinaryKind.MAP; children = (t & 0x0F) * 2; }
		else if (t <= 0x9F) { len = 1; kind = BinaryKind.ARRAY; children = t & 0x0F; }
		else if (t <= 0xBF) { len = 1 + (t & 0x1F); kind = BinaryKind.STRING; }
		else switch (t) {
			case 0xC0 -> { len = 1; kind = BinaryKind.NULL; }
			case 0xC2, 0xC3 -> { len = 1; kind = BinaryKind.BOOLEAN; }
			case 0xC4 -> { len = 2 + be(b, start + 1, 1); kind = BinaryKind.BINARY; }
			case 0xC5 -> { len = 3 + be(b, start + 1, 2); kind = BinaryKind.BINARY; }
			case 0xC6 -> { len = 5 + be(b, start + 1, 4); kind = BinaryKind.BINARY; }
			case 0xC7 -> { len = 3 + be(b, start + 1, 1); kind = BinaryKind.EXTENSION; }
			case 0xC8 -> { len = 4 + be(b, start + 1, 2); kind = BinaryKind.EXTENSION; }
			case 0xC9 -> { len = 6 + be(b, start + 1, 4); kind = BinaryKind.EXTENSION; }
			case 0xCA -> { len = 5; kind = BinaryKind.FLOAT; }
			case 0xCB -> { len = 9; kind = BinaryKind.FLOAT; }
			case 0xCC, 0xD0 -> { len = 2; kind = BinaryKind.INTEGER; }
			case 0xCD, 0xD1 -> { len = 3; kind = BinaryKind.INTEGER; }
			case 0xCE, 0xD2 -> { len = 5; kind = BinaryKind.INTEGER; }
			case 0xCF, 0xD3 -> { len = 9; kind = BinaryKind.INTEGER; }
			case 0xD4 -> { len = 3; kind = BinaryKind.EXTENSION; }
			case 0xD5 -> { len = 4; kind = BinaryKind.EXTENSION; }
			case 0xD6 -> { len = 6; kind = BinaryKind.EXTENSION; }
			case 0xD7 -> { len = 10; kind = BinaryKind.EXTENSION; }
			case 0xD8 -> { len = 18; kind = BinaryKind.EXTENSION; }
			case 0xD9 -> { len = 2 + be(b, start + 1, 1); kind = BinaryKind.STRING; }
			case 0xDA -> { len = 3 + be(b, start + 1, 2); kind = BinaryKind.STRING; }
			case 0xDB -> { len = 5 + be(b, start + 1, 4); kind = BinaryKind.STRING; }
			case 0xDC -> { len = 3; kind = BinaryKind.ARRAY; children = be(b, start + 1, 2); }
			case 0xDD -> { len = 5; kind = BinaryKind.ARRAY; children = be(b, start + 1, 4); }
			case 0xDE -> { len = 3; kind = BinaryKind.MAP; children = be(b, start + 1, 2) * 2; }
			default -> { len = 5; kind = BinaryKind.MAP; children = be(b, start + 1, 4) * 2; }
		}
		pos[0] = start + len;
		out.add(tok(start, len, depth, kind));
		for (var i = 0; i < children; i++)
			mpItem(b, pos, depth + 1, out);
	}

	/**
	 * Returns <c>offset:length:depth:KIND</c> for every token in a BSON payload.
	 *
	 * <p>
	 * A document contributes its length prefix (at the depth of the document), an element header and value per element
	 * and its terminator (at the depth of its elements).  Null elements have a header only.
	 */
	static List<String> bson(byte[] b) {
		var out = new ArrayList<String>();
		bsonDoc(b, 0, 0, out);
		return out;
	}

	private static int le4(byte[] b, int at) {
		return (b[at] & 0xFF) | ((b[at + 1] & 0xFF) << 8) | ((b[at + 2] & 0xFF) << 16) | ((b[at + 3] & 0xFF) << 24);
	}

	private static int bsonDoc(byte[] b, int start, int depth, List<String> out) {
		var size = le4(b, start);
		out.add(tok(start, 4, depth, BinaryKind.LENGTH));
		var p = start + 4;
		while (b[p] != 0) {
			var type = b[p] & 0xFF;
			var nameEnd = p + 1;
			while (b[nameEnd] != 0)
				nameEnd++;
			out.add(tok(p, nameEnd + 1 - p, depth + 1, BinaryKind.FIELD_HEADER));
			p = nameEnd + 1;
			switch (type) {
				case 0x01 -> { out.add(tok(p, 8, depth + 1, BinaryKind.FLOAT)); p += 8; }
				case 0x02 -> { var n = 4 + le4(b, p); out.add(tok(p, n, depth + 1, BinaryKind.STRING)); p += n; }
				case 0x03, 0x04 -> p += bsonDoc(b, p, depth + 1, out);
				case 0x05 -> { var n = 5 + le4(b, p); out.add(tok(p, n, depth + 1, BinaryKind.BINARY)); p += n; }
				case 0x08 -> { out.add(tok(p, 1, depth + 1, BinaryKind.BOOLEAN)); p += 1; }
				case 0x09, 0x12 -> { out.add(tok(p, 8, depth + 1, BinaryKind.INTEGER)); p += 8; }
				case 0x0A -> { /* no value bytes */ }
				case 0x10 -> { out.add(tok(p, 4, depth + 1, BinaryKind.INTEGER)); p += 4; }
				case 0x13 -> { out.add(tok(p, 16, depth + 1, BinaryKind.FLOAT)); p += 16; }
				default -> throw new IllegalStateException("Unexpected BSON type " + type);
			}
		}
		out.add(tok(p, 1, depth + 1, BinaryKind.PADDING));
		assertEquals(start + size, p + 1, "document length does not reach its terminator");
		return size;
	}

	/**
	 * Returns <c>offset:length:depth:KIND</c> for every token in a Smile payload.
	 *
	 * <p>
	 * The header is a token at depth 0, an end-of-content marker is a footer, an end-array or end-object token is a break
	 * at its container's depth, and shared name or shared string back-references are reference tokens.
	 */
	static List<String> smile(byte[] b) {
		var out = new ArrayList<String>();
		out.add(tok(0, 4, 0, BinaryKind.HEADER));
		var pos = new int[] {4};
		while (pos[0] < b.length) {
			if ((b[pos[0]] & 0xFF) == 0xFF) {
				out.add(tok(pos[0], 1, 0, BinaryKind.FOOTER));
				pos[0]++;
			} else {
				smileValue(b, pos, 0, out);
			}
		}
		return out;
	}

	private static int smileVInt(byte[] b, int at) {
		var n = 1;
		while ((b[at + n - 1] & 0x80) == 0)
			n++;
		return n;
	}

	private static long smileVIntValue(byte[] b, int at) {
		var v = 0L;
		var i = at;
		while ((b[i] & 0x80) == 0)
			v = (v << 7) | b[i++];
		return (v << 6) | (b[i] & 0x3F);
	}

	private static int smile7Bit(long n) {
		return (int)((n / 7) * 8 + (n % 7 == 0 ? 0 : n % 7 + 1));
	}

	private static void smileValue(byte[] b, int[] pos, int depth, List<String> out) {
		var start = pos[0];
		var t = b[start] & 0xFF;
		int len;
		BinaryKind kind;
		if (t >= 0x01 && t <= 0x1F) { len = 1; kind = BinaryKind.REFERENCE; }
		else if (t >= 0xEC && t <= 0xEF) { len = 2; kind = BinaryKind.REFERENCE; }
		else if (t >= 0x40 && t <= 0x5F) { len = 1 + (t - 0x40 + 1); kind = BinaryKind.STRING; }
		else if (t >= 0x60 && t <= 0x7F) { len = 1 + (t - 0x60 + 33); kind = BinaryKind.STRING; }
		else if (t >= 0x80 && t <= 0x9F) { len = 1 + (t - 0x80 + 2); kind = BinaryKind.STRING; }
		else if (t >= 0xA0 && t <= 0xBF) { len = 1 + (t - 0xA0 + 34); kind = BinaryKind.STRING; }
		else if (t >= 0xC0 && t <= 0xDF) { len = 1; kind = BinaryKind.INTEGER; }
		else switch (t) {
			case 0x20 -> { len = 1; kind = BinaryKind.STRING; }
			case 0x21 -> { len = 1; kind = BinaryKind.NULL; }
			case 0x22, 0x23 -> { len = 1; kind = BinaryKind.BOOLEAN; }
			case 0x24, 0x25 -> { len = 1 + smileVInt(b, start + 1); kind = BinaryKind.INTEGER; }
			case 0x26 -> {
				var n = smileVInt(b, start + 1);
				len = 1 + n + smile7Bit(smileVIntValue(b, start + 1));
				kind = BinaryKind.INTEGER;
			}
			case 0x28 -> { len = 6; kind = BinaryKind.FLOAT; }
			case 0x29 -> { len = 11; kind = BinaryKind.FLOAT; }
			case 0x2A -> {
				var n1 = smileVInt(b, start + 1);
				var n2 = smileVInt(b, start + 1 + n1);
				len = 1 + n1 + n2 + smile7Bit(smileVIntValue(b, start + 1 + n1));
				kind = BinaryKind.FLOAT;
			}
			case 0xE0, 0xE4 -> {
				var e = start + 1;
				while ((b[e] & 0xFF) != 0xFC)
					e++;
				len = e + 1 - start;
				kind = BinaryKind.STRING;
			}
			case 0xE8 -> {
				var n = smileVInt(b, start + 1);
				len = 1 + n + smile7Bit(smileVIntValue(b, start + 1));
				kind = BinaryKind.BINARY;
			}
			case 0xFD -> {
				var n = smileVInt(b, start + 1);
				len = 1 + n + (int)smileVIntValue(b, start + 1);
				kind = BinaryKind.BINARY;
			}
			case 0xF8, 0xFA -> {
				var obj = t == 0xFA;
				out.add(tok(start, 1, depth, obj ? BinaryKind.MAP : BinaryKind.ARRAY));
				pos[0] = start + 1;
				var endToken = obj ? 0xFB : 0xF9;
				while ((b[pos[0]] & 0xFF) != endToken) {
					if (obj)
						smileName(b, pos, depth + 1, out);
					smileValue(b, pos, depth + 1, out);
				}
				out.add(tok(pos[0], 1, depth, BinaryKind.BREAK));
				pos[0]++;
				return;
			}
			default -> throw new IllegalStateException("Unexpected Smile token " + t + " at " + start);
		}
		pos[0] = start + len;
		out.add(tok(start, len, depth, kind));
	}

	private static void smileName(byte[] b, int[] pos, int depth, List<String> out) {
		var start = pos[0];
		var t = b[start] & 0xFF;
		int len;
		BinaryKind kind = BinaryKind.STRING;
		if (t == 0x20) len = 1;
		else if (t >= 0x30 && t <= 0x33) { len = 2; kind = BinaryKind.REFERENCE; }
		else if (t == 0x34) {
			var e = start + 1;
			while ((b[e] & 0xFF) != 0xFC)
				e++;
			len = e + 1 - start;
		}
		else if (t >= 0x40 && t <= 0x7F) { len = 1; kind = BinaryKind.REFERENCE; }
		else if (t >= 0x80 && t <= 0xBF) len = 1 + (t - 0x80 + 1);
		else if (t >= 0xC0 && t <= 0xF7) len = 1 + (t - 0xC0 + 2);
		else throw new IllegalStateException("Unexpected Smile name token " + t + " at " + start);
		pos[0] = start + len;
		out.add(tok(start, len, depth, kind));
	}

	/**
	 * Returns <c>offset:length:depth:KIND</c> for every token in an Ion binary payload.
	 *
	 * <p>
	 * The version marker is a header token, and the annotation wrapper is a header token followed by a reference token
	 * for the annotation, both at the depth of the value they wrap.  A container contributes its descriptor and length
	 * as one token, then its children one level deeper; each struct field name is a reference token.
	 */
	static List<String> ion(byte[] b) {
		var out = new ArrayList<String>();
		out.add(tok(0, 4, 0, BinaryKind.HEADER));
		var pos = new int[] {4};
		while (pos[0] < b.length)
			ionValue(b, pos, 0, out);
		return out;
	}

	private static int ionVarUIntLength(byte[] b, int at) {
		var n = 1;
		while ((b[at + n - 1] & 0x80) == 0)
			n++;
		return n;
	}

	private static int ionVarUIntValue(byte[] b, int at) {
		var v = 0;
		var i = at;
		while ((b[i] & 0x80) == 0)
			v = (v << 7) | b[i++];
		return (v << 7) | (b[i] & 0x7F);
	}

	private static void ionValue(byte[] b, int[] pos, int depth, List<String> out) {
		var start = pos[0];
		var t = (b[start] & 0xF0) >> 4;
		var l = b[start] & 0x0F;
		if (l == 15) {
			pos[0] = start + 1;
			out.add(tok(start, 1, depth, BinaryKind.NULL));
			return;
		}
		var headLen = 1;
		var bodyLen = l;
		if (l == 14) {
			headLen = 1 + ionVarUIntLength(b, start + 1);
			bodyLen = ionVarUIntValue(b, start + 1);
		}
		if (t == 1) {
			pos[0] = start + 1;
			out.add(tok(start, 1, depth, BinaryKind.BOOLEAN));
			return;
		}
		if (t == 14) {
			out.add(tok(start, headLen, depth, BinaryKind.HEADER));
			var annotLen = ionVarUIntLength(b, start + headLen) + ionVarUIntValue(b, start + headLen);
			out.add(tok(start + headLen, annotLen, depth, BinaryKind.REFERENCE));
			pos[0] = start + headLen + annotLen;
			ionValue(b, pos, depth, out);
			assertEquals(start + headLen + bodyLen, pos[0], "annotation wrapper length does not reach the end of its value");
			return;
		}
		if (t == 11 || t == 13) {
			out.add(tok(start, headLen, depth, t == 11 ? BinaryKind.ARRAY : BinaryKind.MAP));
			var end = start + headLen + bodyLen;
			pos[0] = start + headLen;
			while (pos[0] < end) {
				if (t == 13) {
					var n = ionVarUIntLength(b, pos[0]);
					out.add(tok(pos[0], n, depth + 1, BinaryKind.REFERENCE));
					pos[0] += n;
				}
				ionValue(b, pos, depth + 1, out);
			}
			assertEquals(end, pos[0], "container length does not match its children");
			return;
		}
		BinaryKind kind = switch (t) {
			case 2, 3 -> BinaryKind.INTEGER;
			case 4, 5 -> BinaryKind.FLOAT;
			case 8 -> BinaryKind.STRING;
			case 10 -> BinaryKind.BINARY;
			default -> throw new IllegalStateException("Unexpected Ion type " + t + " at " + start);
		};
		pos[0] = start + headLen + bodyLen;
		out.add(tok(start, headLen + bodyLen, depth, kind));
	}

	/**
	 * Returns <c>offset:length:depth:KIND</c> for every token in a Protobuf payload.
	 *
	 * <p>
	 * A field tag is a field header and a length-delimited field has a length token followed by its content one level
	 * deeper.  The wire does not say what a length-delimited field holds, so the caller describes it: the key is the
	 * path of field numbers joined by <c>/</c> (<c>"7/2"</c> is field 2 of the message in field 7) and the value is
	 * <c>msg</c> (a message), <c>str</c> (the default), <c>bytes</c>, <c>packed:v:KIND</c> or <c>packed:4:KIND</c> /
	 * <c>packed:8:KIND</c> (a packed run of varints or fixed-width values), or a {@link BinaryKind} name that overrides the
	 * kind of a varint or fixed-width field.  Varints default to integers and fixed-width values to floats.
	 *
	 * @param b The payload.
	 * @param shapes The shapes keyed by field path.
	 */
	static List<String> protobuf(byte[] b, Map<String,String> shapes) {
		var out = new ArrayList<String>();
		pbMessage(b, 0, b.length, 0, "", shapes, out);
		return out;
	}

	private static int pbVarintLen(byte[] b, int at) {
		var n = 1;
		while ((b[at + n - 1] & 0x80) != 0)
			n++;
		return n;
	}

	private static long pbVarint(byte[] b, int at) {
		var v = 0L;
		var shift = 0;
		for (var i = at; ; i++) {
			v |= (long)(b[i] & 0x7F) << shift;
			if ((b[i] & 0x80) == 0)
				return v;
			shift += 7;
		}
	}

	private static BinaryKind pbKind(Map<String,String> shapes, String path, BinaryKind dflt) {
		var v = shapes.get(path);
		return v == null ? dflt : BinaryKind.valueOf(v);
	}

	private static void pbMessage(byte[] b, int start, int end, int depth, String path, Map<String,String> shapes, List<String> out) {
		var p = start;
		while (p < end) {
			var tagLen = pbVarintLen(b, p);
			var tag = pbVarint(b, p);
			out.add(tok(p, tagLen, depth, BinaryKind.FIELD_HEADER));
			p += tagLen;
			var fieldPath = path + (path.isEmpty() ? "" : "/") + (tag >>> 3);
			switch ((int)(tag & 7)) {
				case 0 -> {
					var n = pbVarintLen(b, p);
					out.add(tok(p, n, depth, pbKind(shapes, fieldPath, BinaryKind.INTEGER)));
					p += n;
				}
				case 1 -> { out.add(tok(p, 8, depth, pbKind(shapes, fieldPath, BinaryKind.FLOAT))); p += 8; }
				case 5 -> { out.add(tok(p, 4, depth, pbKind(shapes, fieldPath, BinaryKind.FLOAT))); p += 4; }
				case 2 -> {
					var lenLen = pbVarintLen(b, p);
					var len = (int)pbVarint(b, p);
					out.add(tok(p, lenLen, depth, BinaryKind.LENGTH));
					p += lenLen;
					var shape = shapes.getOrDefault(fieldPath, "str");
					if (len > 0) {
						if (shape.equals("msg"))
							pbMessage(b, p, p + len, depth + 1, fieldPath, shapes, out);
						else if (shape.startsWith("packed:"))
							pbPacked(b, p, p + len, depth + 1, shape.split(":"), out);
						else
							out.add(tok(p, len, depth, shape.equals("bytes") ? BinaryKind.BINARY : BinaryKind.STRING));
					}
					p += len;
				}
				default -> throw new IllegalStateException("Unexpected wire type in tag " + tag);
			}
		}
		assertEquals(end, p, "message does not end where its length says");
	}

	private static void pbPacked(byte[] b, int start, int end, int depth, String[] spec, List<String> out) {
		var kind = BinaryKind.valueOf(spec[2]);
		var p = start;
		while (p < end) {
			var n = spec[1].equals("v") ? pbVarintLen(b, p) : Integer.parseInt(spec[1]);
			out.add(tok(p, n, depth, kind));
			p += n;
		}
	}

	/**
	 * Returns the tokens of an Avro object container file.
	 *
	 * <p>
	 * The header and block prefixes sit at depth 0.  A null-codec block payload is the bare datums at depth 1, with
	 * array and map items one level deeper.  A compressed block is a single opaque BINARY token.  Records add no
	 * tokens, a union adds a TAG (or a NULL for its null branch) and a null-typed value adds nothing.
	 *
	 * @param b The container file.
	 */
	static List<String> avro(byte[] b) {
		var out = new ArrayList<String>();
		var pos = new int[] {0};
		out.add(tok(0, 4, 0, BinaryKind.HEADER));
		pos[0] = 4;
		var metaCount = avLong(b, pos[0]);
		out.add(tok(pos[0], pbVarintLen(b, pos[0]), 0, BinaryKind.MAP));
		pos[0] += pbVarintLen(b, pos[0]);
		var meta = new HashMap<String,byte[]>();
		for (var i = 0; i < metaCount; i++) {
			var key = avBytes(b, pos, 1, BinaryKind.STRING, out);
			var val = avBytes(b, pos, 1, BinaryKind.BINARY, out);
			meta.put(new String(key, StandardCharsets.UTF_8), val);
		}
		assertEquals(0, b[pos[0]], "metadata map terminator");
		out.add(tok(pos[0], 1, 0, BinaryKind.BREAK));
		pos[0]++;
		var sync = Arrays.copyOfRange(b, pos[0], pos[0] + 16);
		out.add(tok(pos[0], 16, 0, BinaryKind.HEADER));
		pos[0] += 16;
		var codec = meta.containsKey("avro.codec") ? new String(meta.get("avro.codec"), StandardCharsets.UTF_8) : "null";
		var schema = avParse(new String(meta.get("avro.schema"), StandardCharsets.UTF_8));
		var names = new HashMap<String,Object>();
		avRegister(schema, "", names);
		while (pos[0] < b.length) {
			var count = avLong(b, pos[0]);
			out.add(tok(pos[0], pbVarintLen(b, pos[0]), 0, BinaryKind.INTEGER));
			pos[0] += pbVarintLen(b, pos[0]);
			var size = (int)avLong(b, pos[0]);
			out.add(tok(pos[0], pbVarintLen(b, pos[0]), 0, BinaryKind.LENGTH));
			pos[0] += pbVarintLen(b, pos[0]);
			if (codec.equals("null")) {
				var end = pos[0] + size;
				for (var i = 0; i < count; i++)
					avDatum(b, pos, schema, "", names, 1, out);
				assertEquals(end, pos[0], "block payload does not end where its size says");
			} else {
				out.add(tok(pos[0], size, 0, BinaryKind.BINARY));
				pos[0] += size;
			}
			assertArrayEquals(sync, Arrays.copyOfRange(b, pos[0], pos[0] + 16), "sync marker");
			out.add(tok(pos[0], 16, 0, BinaryKind.FOOTER));
			pos[0] += 16;
		}
		return out;
	}

	private static Object avParse(String json) {
		try {
			return Json.to(json, Object.class);
		} catch (Exception e) {
			throw new IllegalStateException(e);
		}
	}

	/** Decodes the zigzag varint at the position. */
	private static long avLong(byte[] b, int at) {
		var v = pbVarint(b, at);
		return (v >>> 1) ^ -(v & 1);
	}

	/** A length-prefixed byte string: a LENGTH token, then (when not empty) a content token. */
	private static byte[] avBytes(byte[] b, int[] pos, int depth, BinaryKind kind, List<String> out) {
		var n = pbVarintLen(b, pos[0]);
		var len = (int)avLong(b, pos[0]);
		out.add(tok(pos[0], n, depth, BinaryKind.LENGTH));
		pos[0] += n;
		if (len > 0)
			out.add(tok(pos[0], len, depth, kind));
		var r = Arrays.copyOfRange(b, pos[0], pos[0] + len);
		pos[0] += len;
		return r;
	}

	private static void avRegister(Object node, String ns, Map<String,Object> names) {
		if (node instanceof List<?> l) {
			for (var x : l)
				avRegister(x, ns, names);
		} else if (node instanceof Map<?,?> m) {
			var type = m.get("type");
			if ("record".equals(type) || "enum".equals(type)) {
				var name = (String)m.get("name");
				var space = m.containsKey("namespace") ? (String)m.get("namespace") : ns;
				var full = name.contains(".") || space.isEmpty() ? name : space + "." + name;
				names.put(full, m);
				if ("record".equals(type))
					for (var f : (List<?>)m.get("fields"))
						avRegister(((Map<?,?>)f).get("type"), name.contains(".") ? name.substring(0, name.lastIndexOf('.')) : space, names);
			} else if ("array".equals(type)) {
				avRegister(m.get("items"), ns, names);
			} else if ("map".equals(type)) {
				avRegister(m.get("values"), ns, names);
			}
		}
	}

	private static void avDatum(byte[] b, int[] pos, Object schema, String ns, Map<String,Object> names, int depth, List<String> out) {
		if (schema instanceof String s) {
			switch (s) {
				case "null" -> { /* zero bytes */ }
				case "boolean" -> { out.add(tok(pos[0], 1, depth, BinaryKind.BOOLEAN)); pos[0]++; }
				case "int", "long" -> { var n = pbVarintLen(b, pos[0]); out.add(tok(pos[0], n, depth, BinaryKind.INTEGER)); pos[0] += n; }
				case "float" -> { out.add(tok(pos[0], 4, depth, BinaryKind.FLOAT)); pos[0] += 4; }
				case "double" -> { out.add(tok(pos[0], 8, depth, BinaryKind.FLOAT)); pos[0] += 8; }
				case "bytes" -> avBytes(b, pos, depth, BinaryKind.BINARY, out);
				case "string" -> avBytes(b, pos, depth, BinaryKind.STRING, out);
				default -> {
					var ref = names.containsKey(ns.isEmpty() ? s : ns + "." + s) ? ns.isEmpty() ? s : ns + "." + s : s;
					avDatum(b, pos, names.get(ref), ref.contains(".") ? ref.substring(0, ref.lastIndexOf('.')) : "", names, depth, out);
				}
			}
		} else if (schema instanceof List<?> u) {
			var n = pbVarintLen(b, pos[0]);
			var idx = (int)avLong(b, pos[0]);
			var branch = u.get(idx);
			out.add(tok(pos[0], n, depth, "null".equals(branch) ? BinaryKind.NULL : BinaryKind.TAG));
			pos[0] += n;
			avDatum(b, pos, branch, ns, names, depth, out);
		} else {
			var m = (Map<?,?>)schema;
			var type = m.get("type");
			switch ((String)type) {
				case "record" -> {
					var name = (String)m.get("name");
					var space = m.containsKey("namespace") ? (String)m.get("namespace") : ns;
					var inner = name.contains(".") ? name.substring(0, name.lastIndexOf('.')) : space;
					for (var f : (List<?>)m.get("fields"))
						avDatum(b, pos, ((Map<?,?>)f).get("type"), inner, names, depth, out);
				}
				case "enum" -> { var n = pbVarintLen(b, pos[0]); out.add(tok(pos[0], n, depth, BinaryKind.INTEGER)); pos[0] += n; }
				case "array", "map" -> {
					var isMap = type.equals("map");
					var kind = isMap ? BinaryKind.MAP : BinaryKind.ARRAY;
					var n = pbVarintLen(b, pos[0]);
					var count = avLong(b, pos[0]);
					out.add(tok(pos[0], n, depth, kind));
					pos[0] += n;
					if (count == 0)
						return;
					for (var i = 0; i < count; i++) {
						if (isMap)
							avBytes(b, pos, depth + 1, BinaryKind.STRING, out);
						avDatum(b, pos, m.get(isMap ? "values" : "items"), ns, names, depth + 1, out);
					}
					assertEquals(0, b[pos[0]], "block terminator");
					out.add(tok(pos[0], 1, depth, BinaryKind.BREAK));
					pos[0]++;
				}
				default -> avDatum(b, pos, type, ns, names, depth, out);
			}
		}
	}

	/**
	 * Returns <c>offset:length:depth:KIND</c> for every structure in a Parquet file.
	 *
	 * <p>
	 * Reads the footer length and the Thrift compact file metadata from the end of the file, then follows each row group and
	 * column chunk to its pages.  Every page is a HEADER (Thrift compact page header) followed by a BINARY of the stored data;
	 * the file metadata is a FOOTER, the length a LENGTH and each magic a HEADER or FOOTER.  Everything is depth 0.
	 *
	 * @param b The file.
	 */
	static List<String> parquet(byte[] b) {
		var out = new ArrayList<String>();
		assertEquals("PAR1", new String(b, 0, 4, StandardCharsets.US_ASCII), "opening magic");
		assertEquals("PAR1", new String(b, b.length - 4, 4, StandardCharsets.US_ASCII), "closing magic");
		var footerLen = le4(b, b.length - 8);
		var metaStart = b.length - 8 - footerLen;
		out.add(tok(0, 4, 0, BinaryKind.HEADER));
		var meta = tcStruct(b, new int[] {metaStart});
		var cursor = 4;
		var rowGroups = tcList(meta.get(4));
		for (var rgObj : rowGroups) {
			var columns = tcList(tcMap(rgObj).get(1));
			for (var ccObj : columns) {
				var cc = tcMap(ccObj);
				var md = tcMap(cc.get(3));
				assertEquals(cursor, ((Long)cc.get(2)).intValue(), "column chunk offset");
				var chunkEnd = cursor + ((Long)md.get(7)).intValue();
				while (cursor < chunkEnd) {
					var pos = new int[] {cursor};
					var ph = tcStruct(b, pos);
					out.add(tok(cursor, pos[0] - cursor, 0, BinaryKind.HEADER));
					var stored = ((Long)ph.get(3)).intValue();
					if (stored > 0)
						out.add(tok(pos[0], stored, 0, BinaryKind.BINARY));
					cursor = pos[0] + stored;
				}
				assertEquals(chunkEnd, cursor, "column chunk end");
			}
		}
		assertEquals(metaStart, cursor, "file metadata starts where the last chunk ends");
		out.add(tok(metaStart, footerLen, 0, BinaryKind.FOOTER));
		out.add(tok(metaStart + footerLen, 4, 0, BinaryKind.LENGTH));
		out.add(tok(b.length - 4, 4, 0, BinaryKind.FOOTER));
		return out;
	}

	@SuppressWarnings("unchecked")
	private static Map<Integer,Object> tcMap(Object o) {
		return (Map<Integer,Object>)o;
	}

	@SuppressWarnings("unchecked")
	private static List<Object> tcList(Object o) {
		return (List<Object>)o;
	}

	private static long tcVarint(byte[] b, int[] pos) {
		var v = 0L;
		var shift = 0;
		while (true) {
			var x = b[pos[0]++];
			v |= (long)(x & 0x7F) << shift;
			if ((x & 0x80) == 0)
				return v;
			shift += 7;
		}
	}

	private static long tcZigzag(byte[] b, int[] pos) {
		var v = tcVarint(b, pos);
		return (v >>> 1) ^ -(v & 1);
	}

	/** Reads a Thrift compact struct into a field-id map, advancing pos past its stop byte. */
	private static Map<Integer,Object> tcStruct(byte[] b, int[] pos) {
		var m = new HashMap<Integer,Object>();
		var last = 0;
		while (true) {
			var h = b[pos[0]++] & 0xFF;
			if (h == 0)
				return m;
			var type = h & 0x0F;
			var delta = h >> 4;
			var id = delta != 0 ? last + delta : (int)tcZigzag(b, pos);
			last = id;
			m.put(id, tcValue(b, pos, type));
		}
	}

	private static Object tcValue(byte[] b, int[] pos, int type) {
		switch (type) {
			case 1: return true;
			case 2: return false;
			case 3: return (long)b[pos[0]++];
			case 4:
			case 5:
			case 6: return tcZigzag(b, pos);
			case 7:
				pos[0] += 8;
				return 0L;
			case 8:
				var n = (int)tcVarint(b, pos);
				var data = Arrays.copyOfRange(b, pos[0], pos[0] + n);
				pos[0] += n;
				return data;
			case 9:
				var h = b[pos[0]++] & 0xFF;
				var size = h >> 4;
				if (size == 15)
					size = (int)tcVarint(b, pos);
				var l = new ArrayList<Object>();
				for (var i = 0; i < size; i++)
					l.add(tcElement(h & 0x0F, b, pos));
				return l;
			case 12: return tcStruct(b, pos);
			default: throw new IllegalStateException("unsupported thrift type " + type);
		}
	}

	/** List elements are encoded without field headers; a boolean element is one byte. */
	private static Object tcElement(int elem, byte[] b, int[] pos) {
		if (elem == 1 || elem == 2)
			return b[pos[0]++] == 1;
		return tcValue(b, pos, elem);
	}

	private static String tok(int offset, int length, int depth, BinaryKind kind) {
		return offset + ":" + length + ":" + depth + ":" + kind;
	}

	/** Returns the segments, minus RAW gaps, in the same <c>offset:length:depth:KIND</c> form. */
	static List<String> of(AnnotatedBinary ab) {
		var l = new ArrayList<String>();
		for (var s : ab.segments())
			if (s.kind() != BinaryKind.RAW)
				l.add(tok((int)s.offset(), s.length(), s.depth(), s.kind()));
		return l;
	}
}
