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

import static org.apache.juneau.commons.utils.Shorts.*;

import java.io.*;

/**
 * The four renderers behind {@link AnnotatedBinary}.
 */
@SuppressWarnings({
	"java:S1192" // Repeated HTML fragments are clearer inline than as constants.
})
final class BinaryRenderers {

	private static final char[] HEX = "0123456789ABCDEF".toCharArray();

	/** The number of bytes after the first that a text row shows before it abbreviates. */
	private static final int MAX_ROW_TAIL = 12;

	private static final int COLUMN_GAP = 3;

	private BinaryRenderers() {}

	//-----------------------------------------------------------------------------------------------------------------
	// Text rows
	//-----------------------------------------------------------------------------------------------------------------

	static void text(AnnotatedBinary ab, Appendable out, BinaryRenderOptions o) throws IOException {
		var segs = ab.segments();
		var n = segs.size();
		var bytes = ab.rawBytes();
		var offsetWidth = Math.max(4, Long.toHexString(Math.max(0, bytes.length - 1L)).length());

		var hex = new String[n];
		var mid = new String[n];
		var trailer = new String[n];
		var hexWidth = 0;
		var midWidth = 0;
		for (var i = 0; i < n; i++) {
			var s = segs.get(i);
			hex[i] = " ".repeat(s.depth() * o.indentWidth()) + rowHex(bytes, s);
			mid[i] = s.value() == null ? s.detail() : s.detail() + " " + s.value();
			trailer[i] = trailer(s);
			hexWidth = Math.max(hexWidth, hex[i].length());
			midWidth = Math.max(midWidth, mid[i].length());
		}

		for (var i = 0; i < n; i++) {
			var line = new StringBuilder();
			line.append(hexOf(segs.get(i).offset(), offsetWidth)).append("  ");
			pad(line, hex[i], hexWidth + COLUMN_GAP);
			if (trailer[i].isEmpty())
				line.append(mid[i]);
			else {
				pad(line, mid[i], midWidth + COLUMN_GAP);
				line.append(trailer[i]);
			}
			out.append(line).append('\n');
		}
	}

	private static String rowHex(byte[] bytes, BinarySegment s) {
		var start = (int)s.offset();
		if (s.length() <= 0 || start < 0 || start >= bytes.length)
			return "";
		var sb = new StringBuilder();
		appendByte(sb, bytes[start]);
		var tail = Math.min(s.length() - 1, MAX_ROW_TAIL);
		if (tail > 0)
			sb.append(' ');
		for (var i = 1; i <= tail; i++)
			appendByte(sb, bytes[start + i]);
		if (s.length() - 1 > tail)
			sb.append('\u2026');
		return sb.toString();
	}

	private static String trailer(BinarySegment s) {
		return switch (s.role()) {
			case FIELD_NAME -> "field name";
			case MAP_KEY -> "map key";
			case VALUE, ELEMENT -> s.label() == null ? "" : s.label();
			case ROOT, STRUCTURE -> "";
		};
	}

	private static void pad(StringBuilder sb, String s, int width) {
		sb.append(s);
		for (var i = s.length(); i < width; i++)
			sb.append(' ');
	}

	//-----------------------------------------------------------------------------------------------------------------
	// Hex dump
	//-----------------------------------------------------------------------------------------------------------------

	@SuppressWarnings({
		"java:S3776" // Row layout branching is inherent to the hex dump.
	})
	static void hexDump(AnnotatedBinary ab, Appendable out, BinaryRenderOptions o) throws IOException {
		var bytes = ab.rawBytes();
		var perRow = o.bytesPerRow();
		for (var row = 0; row < bytes.length; row += perRow) {
			var sb = new StringBuilder();
			sb.append(hexOf(row, 8)).append("  ");
			for (var i = 0; i < perRow; i++) {
				if (i > 0) {
					sb.append(' ');
					if (i % 8 == 0)
						sb.append(' ');
				}
				if (row + i < bytes.length)
					appendByte(sb, bytes[row + i]);
				else
					sb.append("  ");
			}
			sb.append("  |");
			for (var i = 0; i < perRow && row + i < bytes.length; i++) {
				var b = bytes[row + i] & 0xFF;
				sb.append(b >= 0x20 && b < 0x7F ? (char)b : '.');
			}
			sb.append('|');
			out.append(sb).append('\n');
		}
	}

	//-----------------------------------------------------------------------------------------------------------------
	// JSON
	//-----------------------------------------------------------------------------------------------------------------

	static void json(AnnotatedBinary ab, Appendable out) throws IOException {
		var bytes = ab.rawBytes();
		var sb = new StringBuilder();
		sb.append("{\"format\":").append(jsonString(ab.format()));
		sb.append(",\"length\":").append(bytes.length);
		sb.append(",\"hex\":\"");
		for (var b : bytes)
			appendByte(sb, b);
		sb.append("\",\"segments\":[");
		var first = true;
		for (var s : ab.segments()) {
			sb.append(first ? "\n  " : ",\n  ");
			first = false;
			sb.append("{\"offset\":").append(s.offset());
			sb.append(",\"length\":").append(s.length());
			sb.append(",\"depth\":").append(s.depth());
			sb.append(",\"kind\":\"").append(s.kind().name()).append('"');
			sb.append(",\"role\":\"").append(s.role().name()).append('"');
			if (nn(s.label()))
				sb.append(",\"label\":").append(jsonString(s.label()));
			sb.append(",\"detail\":").append(jsonString(s.detail()));
			if (nn(s.value()))
				sb.append(",\"value\":").append(jsonString(s.value()));
			sb.append('}');
		}
		sb.append(first ? "]}" : "\n]}");
		out.append(sb);
	}

	private static String jsonString(String s) {
		var sb = new StringBuilder(s.length() + 2).append('"');
		for (var i = 0; i < s.length(); i++) {
			var c = s.charAt(i);
			switch (c) {
				case '"' -> sb.append("\\\"");
				case '\\' -> sb.append("\\\\");
				case '\n' -> sb.append("\\n");
				case '\r' -> sb.append("\\r");
				case '\t' -> sb.append("\\t");
				default -> {
					if (c < 0x20)
						sb.append("\\u00").append(HEX[c >> 4]).append(HEX[c & 15]);
					else
						sb.append(c);
				}
			}
		}
		return sb.append('"').toString();
	}

	//-----------------------------------------------------------------------------------------------------------------
	// HTML
	//-----------------------------------------------------------------------------------------------------------------

	static void html(AnnotatedBinary ab, Appendable out) throws IOException {
		var bytes = ab.rawBytes();
		var sb = new StringBuilder();
		sb.append("<table class=\"annotated-binary\" data-format=\"").append(escape(ab.format())).append("\">\n");
		sb.append("<thead><tr><th>Offset</th><th>Bytes</th><th>Detail</th><th>Slot</th></tr></thead>\n<tbody>\n");
		for (var s : ab.segments()) {
			sb.append("<tr class=\"kind-").append(s.kind().name().toLowerCase().replace('_', '-'));
			sb.append(" role-").append(s.role().name().toLowerCase().replace('_', '-'));
			sb.append("\" data-offset=\"").append(s.offset());
			sb.append("\" data-length=\"").append(s.length());
			sb.append("\" data-depth=\"").append(s.depth()).append("\">");
			sb.append("<td class=\"offset\">").append(hexOf(s.offset(), 4)).append("</td>");
			sb.append("<td class=\"bytes\">").append(escape(rowHex(bytes, s))).append("</td>");
			sb.append("<td class=\"detail depth-").append(s.depth()).append("\">").append(escape(s.detail()));
			if (nn(s.value()))
				sb.append(' ').append("<span class=\"value\">").append(escape(s.value())).append("</span>");
			sb.append("</td>");
			sb.append("<td class=\"slot\">").append(escape(trailer(s))).append("</td>");
			sb.append("</tr>\n");
		}
		sb.append("</tbody>\n</table>\n");
		out.append(sb);
	}

	private static String escape(String s) {
		var sb = new StringBuilder(s.length());
		for (var i = 0; i < s.length(); i++) {
			var c = s.charAt(i);
			switch (c) {
				case '&' -> sb.append("&amp;");
				case '<' -> sb.append("&lt;");
				case '>' -> sb.append("&gt;");
				case '"' -> sb.append("&quot;");
				case '\'' -> sb.append("&#39;");
				default -> sb.append(c);
			}
		}
		return sb.toString();
	}

	//-----------------------------------------------------------------------------------------------------------------
	// Helpers
	//-----------------------------------------------------------------------------------------------------------------

	private static void appendByte(StringBuilder sb, byte b) {
		sb.append(HEX[(b >> 4) & 15]).append(HEX[b & 15]);
	}

	private static String hexOf(long value, int width) {
		var s = Long.toHexString(value).toUpperCase();
		return s.length() >= width ? s : "0".repeat(width - s.length()) + s;
	}
}
