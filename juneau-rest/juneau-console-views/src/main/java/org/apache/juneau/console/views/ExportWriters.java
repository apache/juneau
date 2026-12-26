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
package org.apache.juneau.console.views;

import static java.nio.charset.StandardCharsets.*;
import static org.apache.juneau.commons.utils.Shorts.*;

import java.io.*;
import java.math.*;
import java.util.*;

/**
 * Streaming CSV, NDJSON and JSON row writers.
 *
 * <p>
 * Each writer owns a buffered UTF-8 {@link Writer} over the supplied stream.  I/O failures surface as
 * {@link UncheckedIOException} so row loops stay simple.
 */
public final class ExportWriters {

	private static final char LINE_SEPARATOR = (char)0x2028;
	private static final char PARAGRAPH_SEPARATOR = (char)0x2029;

	private ExportWriters() {}

	/**
	 * Creates a writer.
	 *
	 * @param format The file format.
	 * @param out The destination; closed by {@link ExportRowWriter#close()}.
	 * @param guard One flag per column: <jk>true</jk> to apply the CSV formula guard to string cells in that column.
	 * 	Columns beyond the end of the list are not guarded.  Ignored by the JSON formats.
	 * @return A writer.
	 */
	public static ExportRowWriter of(ExportFileFormat format, OutputStream out, List<Boolean> guard) {
		var w = new BufferedWriter(new OutputStreamWriter(out, UTF_8), 8192);
		return switch (format) {
			case CSV -> new Csv(w, guard);
			case NDJSON -> new Ndjson(w);
			case JSON -> new JsonArray(w);
		};
	}

	/**
	 * Prefixes a single quote when the text starts with {@code =}, {@code +}, {@code -}, {@code @}, a tab, a line feed or a carriage return.
	 *
	 * <p>
	 * The first character alone decides; leading spaces are not trimmed first.
	 *
	 * @param s The cell text.  Must not be <jk>null</jk>.
	 * @return The guarded text.
	 */
	public static String guardCsv(String s) {
		if (s.isEmpty())
			return s;
		var c = s.charAt(0);
		return c == '=' || c == '+' || c == '-' || c == '@' || c == '\t' || c == '\n' || c == '\r' ? "'" + s : s;
	}

	static void jsonString(Writer w, String s) throws IOException {
		w.write('"');
		for (var i = 0; i < s.length(); i++) {
			var c = s.charAt(i);
			switch (c) {
				case '"' -> w.write("\\\"");
				case '\\' -> w.write("\\\\");
				case '\n' -> w.write("\\n");
				case '\r' -> w.write("\\r");
				case '\t' -> w.write("\\t");
				case '\b' -> w.write("\\b");
				case '\f' -> w.write("\\f");
				default -> {
					if (c < 0x20 || c == LINE_SEPARATOR || c == PARAGRAPH_SEPARATOR)
						w.write(f("\\u%04x", (int)c));
					else
						w.write(c);
				}
			}
		}
		w.write('"');
	}

	static void jsonValue(Writer w, Object v) throws IOException {
		if (v == null)
			w.write("null");
		else if (v instanceof Number v2)
			w.write(numberText(v2, "null"));
		else if (v instanceof Boolean)
			w.write(v.toString());
		else
			jsonString(w, v.toString());
	}

	/**
	 * The text of a number that is valid JSON and CSV, or {@code whenInvalid} for a value with no such text (NaN,
	 * infinity, or a {@link Number} whose {@code toString()} is not a decimal).
	 */
	static String numberText(Number n, String whenInvalid) {
		if (n instanceof Integer || n instanceof Long || n instanceof Short || n instanceof Byte || n instanceof BigInteger || n instanceof ExportFormat.PlainNumber)
			return n.toString();
		if (n instanceof Double n2)
			return n2.isNaN() || n2.isInfinite() ? whenInvalid : n2.toString();
		if (n instanceof Float n2)
			return n2.isNaN() || n2.isInfinite() ? whenInvalid : n2.toString();
		try {
			return new BigDecimal(n.toString()).toString();
		} catch (NumberFormatException e) {
			return whenInvalid;
		}
	}

	static void jsonObject(Writer w, List<String> names, List<Object> cells) throws IOException {
		w.write('{');
		for (var i = 0; i < names.size(); i++) {
			if (i > 0)
				w.write(',');
			jsonString(w, names.get(i));
			w.write(':');
			jsonValue(w, cells.get(i));
		}
		w.write('}');
	}

	private abstract static class Base implements ExportRowWriter {
		@SuppressWarnings({
			"resource" // The writer is closed by close() of this row writer.
		})
		final Writer w;
		List<String> names = List.of();

		Base(Writer w) {
			this.w = w;
		}

		@Override /* ExportRowWriter */
		public void close() {
			try {
				finish();
				w.flush();
				w.close();
			} catch (IOException e) {
				throw new UncheckedIOException(e);
			}
		}

		void finish() throws IOException {
			// Default: nothing to terminate.
		}
	}

	private static final class Csv extends Base {
		private final List<Boolean> guard;

		Csv(Writer w, List<Boolean> guard) {
			super(w);
			this.guard = guard;
		}

		@Override /* ExportRowWriter */
		public void header(List<String> names, List<String> labels) {
			try {
				var first = true;
				for (var label : labels) {
					if (! first)
						w.write(',');
					first = false;
					w.write(quote(guardCsv(label)));
				}
				w.write("\r\n");
			} catch (IOException e) {
				throw new UncheckedIOException(e);
			}
		}

		@Override /* ExportRowWriter */
		public void row(List<Object> cells) {
			try {
				for (var i = 0; i < cells.size(); i++) {
					if (i > 0)
						w.write(',');
					var v = cells.get(i);
					if (v == null)
						continue;
					if (v instanceof String v2)
						w.write(quote(i < guard.size() && guard.get(i).booleanValue() ? guardCsv(v2) : v2));
					else if (v instanceof Number v2)
						w.write(numberText(v2, ""));
					else
						w.write(v.toString());
				}
				w.write("\r\n");
			} catch (IOException e) {
				throw new UncheckedIOException(e);
			}
		}

		private static String quote(String s) {
			for (var i = 0; i < s.length(); i++) {
				var c = s.charAt(i);
				if (c == ',' || c == '"' || c == '\r' || c == '\n')
					return '"' + s.replace("\"", "\"\"") + '"';
			}
			return s;
		}
	}

	private static final class Ndjson extends Base {

		Ndjson(Writer w) {
			super(w);
		}

		@Override /* ExportRowWriter */
		public void header(List<String> names, List<String> labels) {
			this.names = List.copyOf(names);
		}

		@Override /* ExportRowWriter */
		public void row(List<Object> cells) {
			try {
				jsonObject(w, names, cells);
				w.write('\n');
			} catch (IOException e) {
				throw new UncheckedIOException(e);
			}
		}
	}

	private static final class JsonArray extends Base {
		private boolean started;
		private boolean first = true;

		JsonArray(Writer w) {
			super(w);
		}

		@Override /* ExportRowWriter */
		public void header(List<String> names, List<String> labels) {
			this.names = List.copyOf(names);
		}

		@Override /* ExportRowWriter */
		public void row(List<Object> cells) {
			try {
				open();
				if (! first)
					w.write(',');
				first = false;
				jsonObject(w, names, cells);
			} catch (IOException e) {
				throw new UncheckedIOException(e);
			}
		}

		private void open() throws IOException {
			if (! started) {
				w.write('[');
				started = true;
			}
		}

		@Override /* Base */
		void finish() throws IOException {
			open();
			w.write(']');
		}
	}
}
