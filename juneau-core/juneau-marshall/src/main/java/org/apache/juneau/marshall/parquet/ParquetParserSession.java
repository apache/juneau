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
package org.apache.juneau.marshall.parquet;

import static org.apache.juneau.commons.utils.Shorts.*;
import static org.apache.juneau.commons.utils.SystemUtils.*;
import static org.apache.juneau.marshall.parquet.ParquetSchemaElement.*;

import java.io.*;
import java.lang.reflect.*;
import java.nio.charset.*;
import java.nio.file.*;
import java.util.*;

import org.apache.juneau.marshall.*;
import org.apache.juneau.marshall.collections.*;
import org.apache.juneau.marshall.parser.*;
import org.apache.juneau.marshall.stream.*;

/**
 * Session for {@link ParquetParser}.
 */
@SuppressWarnings({
	"java:S107", // readAllRows(), readRowGroupRows() and the FileMeta record carry the fixed per-file schema maps (repetition, raw-byte-array paths, UUID paths, logical types) through the column decode
	"java:S110", // Extends the shared InputStreamParserSession > ParserSession hierarchy used by every binary format parser session
	"java:S1192", // Duplicated literals (.list.element, root.list.element., value) are schema keys; constants would obscure
	"java:S2583", // parquetDebug() is runtime-configurable via setDebugEnabled/-Djuneau.parquet.debug
	"java:S3776", // doRead(), readSchema() and reconstructNestedListColumn() each walk the Parquet structure (schema tree, scalar-vs-bean-vs-collection targets, repetition/definition levels) in one pass
	"java:S6539", // Monster class; ParquetParserSession is intentionally a single cohesive Parquet codec session
	"java:S6541", // Brain Method: Parquet parsing/serialization flows are inherently branchy
	"resource", // RecordReader returned by RecordAdapter is a Closeable owned by the caller; Eclipse JDT @Owning warning is by design.
	"unchecked" // doRead() casts the converted row/array/collection result to T, and Collection<Object> for the target collection type, both guaranteed by the requested ClassMeta
})
public class ParquetParserSession extends InputStreamParserSession implements RecordReadable, ArrayRecordReadable {

	private static final byte[] MAGIC = "PAR1".getBytes(StandardCharsets.UTF_8);

	/**
	 * Explicit override set via {@link #setDebugEnabled}.  When {@code null}, the debug state is read
	 * from the {@code juneau.parquet.debug} setting through the settings lookup chain (via {@code env(...)}),
	 * making it test-overridable via {@code Settings.setLocal}/{@code setGlobal}.
	 */
	private static Boolean parquetDebugOverride;

	/**
	 * Enable debug output for schema/column tracing.
	 *
	 * <p>
	 * Diagnostic use only.  The trace includes decoded column values and is written to a temporary file, so it
	 * should be left disabled (the default) outside of local troubleshooting.
	 *
	 * @param enabled <jk>true</jk> to enable debug logging to temp file.
	 */
	public static void setDebugEnabled(boolean enabled) {
		parquetDebugOverride = enabled;
	}

	private static boolean parquetDebug() {
		return parquetDebugOverride != null ? parquetDebugOverride : env("juneau.parquet.debug", false);
	}

	private static Path debugLogFile;

	@SuppressWarnings({
		"java:S5443" // Files.createTempFile creates the file readable and writable by the owner only; used only for opt-in debug logging.
	})
	private static synchronized Path debugLogFile() throws IOException {
		if (debugLogFile == null)
			debugLogFile = Files.createTempFile("juneau-parquet-debug-", ".log");
		return debugLogFile;
	}

	private static void parquetDebugLog(String msg) {
		try {
			Files.writeString(debugLogFile(), "[Parquet DEBUG] " + msg + "\n",
				StandardOpenOption.APPEND);
		} catch (@SuppressWarnings("unused") IOException ignored) {
			// ignore
		}
	}

	/**
	 * Builder for parser sessions.
	 */
	public static class Builder extends InputStreamParserSession.Builder<Builder> {

		private final ParquetParser ctx;

		/**
		 * Constructor.
		 *
		 * @param ctx The parser context.
		 * 	<br>Cannot be <jk>null</jk>.
		 */
		protected Builder(ParquetParser ctx) {
			super(reqnn("ctx", ctx));
			this.ctx = ctx;
		}

		@Override
		public ParquetParserSession build() {
			return new ParquetParserSession(this);
		}
	}

	/**
	 * Creates a new session builder.
	 *
	 * @param ctx The parser context.
	 * 	<br>Cannot be <jk>null</jk>.
	 * @return A new builder.
	 */
	public static Builder create(ParquetParser ctx) {
		return new Builder(reqnn("ctx", ctx));
	}

	private final ParquetParser ctx;

	protected ParquetParserSession(Builder builder) {
		super(builder);
		ctx = builder.ctx;
	}

	/**
	 * Resolves the configured {@link ParquetParser#getMaxLength()} to an effective bound, translating
	 * the "disabled" sentinel (values &le; 0) to {@link Integer#MAX_VALUE}.
	 */
	private int effectiveMaxLength() {
		var v = ctx.getMaxLength();
		return v <= 0 ? Integer.MAX_VALUE : v;
	}

	/**
	 * Resolves the configured {@link ParquetParser#getMaxCount()} to an effective bound, translating
	 * the "disabled" sentinel (values &le; 0) to {@link Long#MAX_VALUE}.
	 */
	private long effectiveMaxCount() {
		var v = ctx.getMaxCount();
		return v <= 0 ? Long.MAX_VALUE : v;
	}

	/**
	 * Resolves the configured {@link ParquetParser#getMaxInputLength()} to an effective bound, translating
	 * the {@code <= 0} "disabled" sentinel to {@link Long#MAX_VALUE}.
	 *
	 * @return The effective whole-input byte cap.
	 */
	private long effectiveMaxInputLength() {
		var v = ctx.getMaxInputLength();
		return v <= 0 ? Long.MAX_VALUE : v;
	}

	/**
	 * Resolves the configured {@link ParquetParser#getMaxDecompressedBytes()} to an effective bound,
	 * translating the {@code <= 0} "disabled" sentinel to {@link Long#MAX_VALUE}.
	 *
	 * @return The effective aggregate decompressed-byte budget.
	 */
	private long effectiveMaxDecompressedBytes() {
		var v = ctx.getMaxDecompressedBytes();
		return v <= 0 ? Long.MAX_VALUE : v;
	}

	/**
	 * Opens a whole-value pull-parser cursor over a Parquet document, bound to this live session.
	 * {@link RecordReader#read(Class) read(...)} delegates to the polymorphic
	 * {@link ParserSession#read(Object, Class)} entry point.
	 *
	 * @param input The input.
	 * @return A new {@link RecordReader} cursor.
	 * @throws IOException If a problem occurred opening the underlying input.
	 */
	@Override /* RecordReadable */
	public RecordReader readRecords(Object input) throws IOException {
		return RecordAdapter.reader(this, input);
	}

	/**
	 * Buffered array-element {@link RecordReader} for Parquet, bound to this live session.  Calls
	 * {@code parse(input, List.class, Object.class)} once and iterates the result.
	 *
	 * <h4 class='section'>Why this stays buffered (not O(1) streaming):</h4>
	 * <p>
	 * Although a Parquet file is logically row-shaped, it is <b>not</b> a forward, element-at-a-time
	 * wire format.  Its metadata footer (schema + row-group/column-chunk offsets) lives at the
	 * <b>end</b> of the file, so a reader must seek to the tail before it can interpret any row, and
	 * values are stored <b>column-major</b> &mdash; reconstructing one logical record requires
	 * reading one page from every column chunk.  Both properties force whole-file (or at minimum
	 * whole-row-group) buffering; a true O(1)-in-rows cursor is not achievable over the current
	 * single-row-group in-memory decoder.  Left buffered by design.
	 *
	 * @param input The input.
	 * @return A buffered {@link RecordReader}.
	 * @throws IOException If a problem occurred reading the input.
	 */
	@Override /* ArrayRecordReadable */
	public RecordReader readArrayRecords(Object input) throws IOException {
		return RecordAdapter.arrayReader(this, input);
	}

	/**
	 * The Parquet record cursor is buffered/{@link RecordAdapter}-backed, not O(1) streaming.
	 *
	 * @return Always <jk>false</jk>.
	 */
	@Override /* RecordReadable */
	public boolean isRecordStreaming() { return false; }

	/**
	 * The Parquet array-record cursor is buffered/{@link RecordAdapter}-backed, not O(1) streaming.
	 *
	 * <p>
	 * Parquet's end-of-file metadata footer and column-major value layout require whole-file
	 * buffering before any record can be reconstructed, so genuine element-at-a-time streaming is
	 * not feasible here; see {@link #readArrayRecords(Object)} for the full rationale.
	 *
	 * @return Always <jk>false</jk>.
	 */
	@Override /* ArrayRecordReadable */
	public boolean isArrayRecordStreaming() { return false; }

	@Override /* InputStreamParserSession */
	public boolean hasNativeBytes() {
		// Parquet's column reader has no native byte-array primitive type — it surfaces byte[] as a raw
		// BYTE_ARRAY column (at BinaryFormat.NOT_SET) or as a UTF-8 string column
		// (at any other BinaryFormat, after the BinarySwap reverses the configured text wire form).
		return false;
	}

	@Override
	@SuppressWarnings({
		"java:S9391" // Hot path; avoids stream allocation (and loop bodies throw checked ParseException).
	})
	protected <T> T doRead(ParserPipe pipe, ClassMeta<T> type) throws IOException, ParseException {
		var bytes = readAllBytes(pipe, effectiveMaxInputLength());
		if (bytes.length < 12)
			throw new ParseException("Parquet file too small");
		if (!startsWith(bytes, MAGIC, 0) || !startsWith(bytes, MAGIC, bytes.length - 4))
			throw new ParseException("Invalid Parquet magic");
		int footerLen = readLe4(bytes, bytes.length - 8);
		int footerStart = bytes.length - 8 - footerLen;
		if (footerLen < 0 || footerStart < 4)
			throw new ParseException("Invalid footer length");
		var footer = Arrays.copyOfRange(bytes, footerStart, bytes.length - 8);
		FileMeta meta;
		try {
			meta = readFileMetaData(footer);
		} catch (IndexOutOfBoundsException | NegativeArraySizeException | ArithmeticException | IllegalArgumentException | ClassCastException | NullPointerException e) {
			throw new ParseException(e, "Malformed Parquet footer");
		}
		if (meta.numRows() < 0 || meta.numRows() > effectiveMaxCount())
			throw new ParseException("Invalid numRows: %s", meta.numRows());
		ClassMeta<?> effectiveType = type;
		if (type.isOptional())
			effectiveType = type.getElementType();
		var elementType = effectiveType.isCollection() ? effectiveType.getElementType() : effectiveType;
		if (elementType == null || elementType.isObject())
			elementType = ctx.getMarshallingContext().getClassMeta(Map.class);
		// For scalar types, use Map so reassembleRows keeps raw map rows for unwrap logic
		if (!effectiveType.isMap() && !effectiveType.isCollection() && !effectiveType.isArray()) {
			var inner = effectiveType.inner();
			if (inner != null && (inner.isPrimitive() || inner == String.class || inner == Boolean.class
				|| inner == Character.class || Number.class.isAssignableFrom(inner)))
				elementType = ctx.getMarshallingContext().getClassMeta(Map.class);
		}
		// A root bean with a scalar-form swap (e.g. swapped to a String) was written as a single wrapped value, so keep raw rows.
		if (effectiveType.isBean()) {
			var swap = effectiveType.getSwap(this);
			if (nn(swap) && ParquetSchemaBuilder.isScalarForm(swap.getSwapClassMeta(this)))
				elementType = ctx.getMarshallingContext().getClassMeta(Map.class);
		}
		List<?> rows;
		try {
			rows = readAllRows(bytes, meta, elementType, meta.schemaRepetition(), meta.rawByteArrayPaths(), meta.uuidPaths(), meta.columnLogical());
		} catch (IndexOutOfBoundsException | NegativeArraySizeException | ArithmeticException | IllegalArgumentException | ClassCastException | NullPointerException e) {
			throw new ParseException(e, "Malformed Parquet data");
		}
		// Unwrap ValueHolder {value: X} when single row has "value" key and target expects scalar (not Map/List<Map>)
		boolean targetWantsScalar = !type.isMap()
			&& !(type.isCollection() && type.getElementType() != null && type.getElementType().isMap())
			&& !(type.isArray() && type.getElementType() != null && type.getElementType().isMap());
		if (rows.size() == 1 && rows.get(0) instanceof Map<?,?> m && m.containsKey("value") && targetWantsScalar) {
			var inner = m.get("value");
			if (type.isOptional())
				return (T)o(convertToType(inner, type.getElementType()));
			if (type.isArray()) {
				var list = new ArrayList<>(List.of(inner));
				return (T)convertToType(list, type);
			}
			if (type.isCollection()) {
				Object coll = type.newInstance();
				if (coll == null)
					coll = l();
				((Collection<Object>)coll).add(convertToType(prepareMapForBean(inner, type.getElementType()), type.getElementType()));
				return (T)coll;
			}
			if (!(inner instanceof Map<?,?>)) {
				// A root bean with a scalar-form swap was written as a single wrapped value; reverse the swap.
				var swap = type.getSwap(this);
				if (nn(swap) && nn(inner))
					return (T)unswap(swap, inner, type);
			}
			return (T)convertToType(prepareMapForBean(inner, type), type);
		}
		if (type.isMap()) {
			// Unwrap ValueHolder {value: Map} when addRootType wrapped root Map (2.2)
			if (rows.size() == 1 && rows.get(0) instanceof Map<?,?> m && m.containsKey("value") && m.size() == 1) {
				var inner = m.get("value");
				if (inner instanceof Map<?,?>)
					return (T)convertMapValue(inner, type);
			}
			var keyType = type.getKeyType();
			if (keyType != null && !keyType.isAssignableTo(String.class) && isKeyValuePairFormat(rows)) {
				var valueType = type.getValueType();
				if (valueType == null) valueType = ctx.getMarshallingContext().getClassMeta(Object.class);
				var result = m();
				for (var row : rows) {
					var rowMap = (Map<?,?>)row;
					var rawKey = rowMap.get("key");
					var k = (rawKey != null && ctx.nullKeyString.equals(String.valueOf(rawKey)))
						? null
							: convertToType(rawKey, keyType);
					var v = convertToType(rowMap.get("value"), valueType);
					result.put(k, v);
				}
				return (T)convertToType(result, type);
			}
			if (rows.size() == 1 && rows.get(0) instanceof Map<?,?> m) {
				// Unwrap {root: {...}} from buildSchemaFromMap flat format
				if (m.size() == 1 && m.containsKey("root") && m.get("root") instanceof Map<?,?> inner)
					return (T)convertToType(prepareMapForBean(inner, type), type);
				return (T)convertMapValue(prepareMapForBean(m, type), type);
			}
		}
		if (type.isOptional()) {
			if (rows.isEmpty())
				return (T)oe();
			var inner = unwrapValueHolder(rows.get(0), type.getElementType());
			return (T)o(inner);
		}
		if (type.isArray()) {
			var componentMeta = type.getElementType();
			var unwrapped = l();
			for (var row : rows) {
				var v = unwrapValueHolder(row, componentMeta);
				unwrapped.add(v);
			}
			return (T)toArray(unwrapped, componentMeta);
		}
		if (type.isCollection()) {
			var collElemType = type.getElementType();
			var unwrapped = l();
			for (var row : rows) {
				var v = unwrapValueHolder(row, collElemType);
				unwrapped.add(v);
			}
			return (T)toCollection(unwrapped, type);
		}
		if (rows.size() == 1) {
			var row0 = rows.get(0);
			var unwrapped = unwrapValueHolder(row0, type);
			return (T)unwrapped;
		}
		if (rows.isEmpty())
			return null;
		return (T)rows;
	}

	/**
	 * Converts a parsed map to the target map type.
	 *
	 * <p>
	 * The generic conversion leaves the elements of a collection value unconverted when they are themselves arrays or
	 * collections (for example a <c>Map&lt;String,List&lt;A[][]&gt;&gt;</c>), so those values are converted here element by element.
	 */
	private Object convertMapValue(Object value, ClassMeta<?> mapType) throws ParseException {
		var valueType = mapType.getValueType();
		var elementType = valueType == null || ! valueType.isCollection() ? null : valueType.getElementType();
		if (! (value instanceof Map<?,?> source) || elementType == null || ! (elementType.isArray() || elementType.isCollection()))
			return convertToType(value, mapType);
		var keyType = mapType.getKeyType();
		var result = new LinkedHashMap<Object,Object>();
		for (var e : source.entrySet()) {
			var key = keyType == null ? e.getKey() : convertToType(e.getKey(), keyType);
			result.put(key, e.getValue() instanceof List<?> list ? toCollection(new ArrayList<Object>(list), valueType) : convertToType(e.getValue(), valueType));
		}
		return mapType.inner().isInstance(result) ? result : convertToType(result, mapType);
	}

	private static byte[] readAllBytes(ParserPipe pipe, long maxInputLength) throws IOException, ParseException {
		var cap = maxInputLength <= 0 ? Long.MAX_VALUE : maxInputLength;
		try (var is = pipe.getInputStream()) {
			var baos = new ByteArrayOutputStream();
			var buf = new byte[8192];
			int n;
			long total = 0;
			while ((n = is.read(buf)) >= 0) {
				total += n;
				if (total > cap)
					throw new ParseException("Parquet input length exceeds maximum allowed %s bytes", cap);
				baos.write(buf, 0, n);
			}
			return baos.toByteArray();
		}
	}

	private static boolean startsWith(byte[] a, byte[] b, int off) {
		for (int i = 0; i < b.length; i++)
			if (a[off + i] != b[i]) return false;
		return true;
	}

	private static int readLe4(byte[] b, int off) {
		return (b[off] & 0xFF) | ((b[off + 1] & 0xFF) << 8) | ((b[off + 2] & 0xFF) << 16) | ((b[off + 3] & 0xFF) << 24);
	}

	/**
	 * Default cap on wire-declared row/element counts (file/row-group row counts, column-chunk value
	 * counts), used when {@link ParquetParser#getMaxCount()} has not been explicitly configured.
	 */
	static final int DEFAULT_MAX_COUNT = 10_000_000;

	/**
	 * Default cap (256 MiB) on the whole Parquet input buffered into memory before parsing, used when
	 * {@link ParquetParser#getMaxInputLength()} has not been explicitly configured.
	 */
	static final int DEFAULT_MAX_INPUT_LENGTH = 256 * 1024 * 1024;

	/**
	 * Default cap (64 MiB) on the aggregate decompressed-byte total across every page read during a
	 * single parse, used when {@link ParquetParser#getMaxDecompressedBytes()} has not been explicitly
	 * configured.
	 */
	static final int DEFAULT_MAX_DECOMPRESSED_BYTES = 64 * 1024 * 1024;

	/**
	 * Verifies that a row group declaring rows also carries column data.
	 *
	 * <p>
	 * Rows are materialised from column data, so a row group that declares a positive row count but has no
	 * columns would otherwise allocate one empty row per declared row without any backing data.
	 *
	 * @param numRows The declared row count of the row group.
	 * @param columnCount The number of column chunks in the row group.
	 * @throws ParseException If rows are declared but no columns are present.
	 */
	static void checkRowGroupHasColumns(long numRows, int columnCount) throws ParseException {
		if (numRows > 0 && columnCount == 0)
			throw new ParseException("Row group declares %s rows but contains no columns", numRows);
	}

	/**
	 * Verifies that a column carries at least as many values as its row group declares rows.
	 *
	 * @param valueCount The number of values decoded for the column.
	 * @param numRows The declared row count of the row group.
	 * @throws ParseException If the column is shorter than the row group.
	 */
	static void checkColumnLength(int valueCount, long numRows) throws ParseException {
		if (valueCount < numRows)
			throw new ParseException("Column holds %s values but the row group declares %s rows", valueCount, numRows);
	}

	/**
	 * Clamps an untrusted row-count to a sane initial-capacity ceiling before it is handed to an
	 * {@link ArrayList} constructor.  Defense in depth: the count is already bounded upstream (see
	 * {@link #readAllRows}), but sizing every reassembly buffer through this guard keeps a stray value
	 * from ever driving a huge pre-allocation.
	 *
	 * @param numRows The row count.
	 * @param maxCount The configured maximum count (see {@link ParquetParser.Builder#maxCount(int)}).
	 * @return {@code numRows} clamped to {@code [0, maxCount]}.
	 */
	// Package-private for focused unit testing of the capacity clamp.
	static int clampCapacity(int numRows, long maxCount) {
		return (int)Math.max(0L, Math.min(numRows, maxCount));
	}

	/**
	 * Validates a length prefix read from a (decompressed) page body before it is used to size an
	 * allocation.
	 *
	 * <p>
	 * Guards against malformed/adversarial pages where a tiny page body declares a huge rep/def-level
	 * length that would otherwise drive {@link Arrays#copyOfRange} to allocate far beyond the actual page
	 * size.  Mirrors {@code BsonInputStream.checkLength} semantics (reject negative, reject beyond the
	 * bytes actually available).
	 *
	 * @param len The declared length read from the page body.
	 * @param available The number of bytes actually available for this length's payload.
	 * @param what A short description of the field being read (for the error message).
	 * @param columnPath The column path (for the error message only).
	 * @return The validated length.
	 * @throws ParseException If the length is negative or exceeds the available bytes.
	 */
	// Package-private for focused unit testing of the page-length bound.
	static int checkPageLength(int len, int available, String what, String columnPath) throws ParseException {
		if (len < 0 || len > available)
			throw new ParseException("Invalid Parquet %s length for column '%s': %s (available: %s)", what, columnPath, len, available);
		return len;
	}

	/** Sentinel for a null intermediate OPTIONAL group at the given def level (multi-level nesting). */
	private record GroupNull(int defLevel) {}

	/**
	 * Mutable per-parse aggregate decompressed-byte budget, threaded through every {@code codec.decompress}
	 * call site (plain, list, and map column-chunk page reads) so many pages that each individually pass
	 * the per-page {@code maxLength} cap cannot together accumulate into an unbounded decompression bomb.
	 */
	private static final class DecompressionBudget {

		private long remaining;
		private long remainingCells;

		DecompressionBudget(long remaining, long remainingCells) {
			this.remaining = remaining;
			this.remainingCells = remainingCells;
		}

		/**
		 * Charges {@code cells} decoded level entries or dictionary entries against the aggregate cell budget.
		 *
		 * @throws ParseException If the charge would drive the remaining budget negative.
		 */
		void chargeCells(long cells, String columnPath) throws ParseException {
			remainingCells -= cells;
			if (remainingCells < 0)
				throw new ParseException("Column '%s' exceeds the aggregate decoded value budget", columnPath);
		}

		/**
		 * Charges {@code uncompressedSize} bytes against the running budget before the page is actually
		 * decompressed, so an over-budget page fails fast without performing the decompression work.
		 *
		 * @throws ParseException If the charge would drive the remaining budget negative.
		 */
		void charge(long uncompressedSize, String columnPath) throws ParseException {
			remaining -= uncompressedSize;
			if (remaining < 0)
				throw new ParseException("Column '%s' exceeds the aggregate decompressed-byte budget", columnPath);
		}
	}

	private record FileMeta(long numRows, List<RowGroupMeta> rowGroups, Map<String,Integer> schemaRepetition, Set<String> rawByteArrayPaths, Set<String> uuidPaths, Map<String,ColumnLogical> columnLogical) {}
	private record RowGroupMeta(long numRows, List<ColumnChunkMeta> columns) {}
	private record ColumnChunkMeta(int type, List<String> pathInSchema, int codec, long numValues, long dataPageOffset, long totalCompressedSize) {}

	// Parquet page types (PageHeader.type).
	private static final int PAGE_DATA = 0;
	private static final int PAGE_DICTIONARY = 2;

	// Parquet encodings (DataPageHeader.encoding).
	private static final int ENCODING_PLAIN = 0;
	private static final int ENCODING_PLAIN_DICTIONARY = 2;
	private static final int ENCODING_RLE_DICTIONARY = 8;

	/**
	 * One decoded Parquet page header plus the file offset at which its (possibly compressed) page
	 * body begins.  Covers both {@code DataPageHeader} (field 5) and {@code DictionaryPageHeader}
	 * (field 7); the unused sub-header's fields are left at their defaults.
	 *
	 * @param pageType {@code PageHeader.type} — {@link #PAGE_DATA}, {@link #PAGE_DICTIONARY}, etc.
	 * @param uncompressedSize Uncompressed page-body size in bytes.
	 * @param compressedSize Compressed page-body size in bytes (equals uncompressedSize when UNCOMPRESSED).
	 * @param numValues Value count carried by the page's own sub-header.
	 * @param encoding Data/dictionary page encoding ({@link #ENCODING_PLAIN}, {@link #ENCODING_RLE_DICTIONARY}, …).
	 * @param bodyStart File offset where the page body (compressed bytes) starts.
	 */
	private record PageHeaderInfo(int pageType, int uncompressedSize, int compressedSize, int numValues, int encoding, int bodyStart) {}

	/**
	 * Default cap (256 MiB) on a single Parquet page's declared byte size (compressed or uncompressed),
	 * used when {@link ParquetParser#getMaxLength()} has not been explicitly configured.
	 */
	static final int DEFAULT_MAX_LENGTH = 256 * 1024 * 1024;

	/**
	 * Reads a single Parquet {@code PageHeader} Thrift struct starting at {@code off} in {@code fileBytes}.
	 *
	 * @param fileBytes The whole file.
	 * @param off Offset of the page header.
	 * @param columnPath Column path (for error messages only).
	 * @param maxLength The configured maximum page byte size (see {@link ParquetParser.Builder#maxLength(int)}).
	 * @param maxCount The configured maximum count, applied to the page's own {@code num_values} sub-header field
	 * 	(see {@link ParquetParser.Builder#maxCount(int)}).
	 * @return The decoded header plus the offset where the page body begins.
	 * @throws ParseException If the header is malformed or declares out-of-range sizes.
	 * @throws IOException If the underlying Thrift decode fails.
	 */
	private static PageHeaderInfo readPageHeader(byte[] fileBytes, int off, String columnPath, int maxLength, long maxCount) throws ParseException, IOException {
		var bais = new ByteArrayInputStream(fileBytes, off, fileBytes.length - off);
		var dec = new ThriftCompactDecoder(bais);
		dec.readStructBegin();
		int pageType = PAGE_DATA;
		int uncompressedSize = 0;
		int compressedSize = 0;
		int numValues = 0;
		int encoding = ENCODING_PLAIN;
		ThriftCompactDecoder.FieldHeader fh;
		while (!(fh = dec.readFieldHeader()).isStop) {
			switch (fh.fieldId) {
				case 1 -> pageType = dec.readI32();
				case 2 -> uncompressedSize = dec.readI32();
				case 3 -> compressedSize = dec.readI32();
				case 5, 7 -> { // DataPageHeader (5) or DictionaryPageHeader (7): both carry num_values(1)+encoding(2).
					dec.readStructBegin();
					ThriftCompactDecoder.FieldHeader sub;
					while (!(sub = dec.readFieldHeader()).isStop) {
						if (sub.fieldId == 1)
							numValues = dec.readI32();
						else if (sub.fieldId == 2)
							encoding = dec.readI32();
						else
							dec.skipField(sub.type);
					}
					dec.readStructEnd();
				}
				default -> dec.skipField(fh.type);
			}
		}
		dec.readStructEnd();
		int headerConsumed = (fileBytes.length - off) - bais.available();
		int bodyStart = off + headerConsumed;
		if (uncompressedSize < 0 || uncompressedSize > maxLength
			|| compressedSize < 0 || compressedSize > maxLength
			|| bodyStart + compressedSize > fileBytes.length)
			throw new ParseException("Invalid page header for column '%s': uncompressed='%s', compressed='%s'",
				columnPath, uncompressedSize, compressedSize);
		if (numValues < 0 || numValues > maxCount)
			throw new ParseException("Invalid page num_values for column '%s': %s", columnPath, numValues);
		return new PageHeaderInfo(pageType, uncompressedSize, compressedSize, numValues, encoding, bodyStart);
	}

	/**
	 * Returns the offset of the first {@code DATA_PAGE} at or after {@code off}, skipping a leading
	 * {@code DICTIONARY_PAGE} if one is present.  Used by the repeated (list/map) chunk readers, which
	 * decode a single data page but must still tolerate a dictionary page in front of it.
	 */
	private static int skipToDataPage(byte[] fileBytes, int off, String columnPath, int maxLength, long maxCount) throws ParseException, IOException {
		var ph = readPageHeader(fileBytes, off, columnPath, maxLength, maxCount);
		if (ph.pageType() == PAGE_DICTIONARY)
			return ph.bodyStart() + ph.compressedSize();
		return off;
	}

	/**
	 * Result of {@link #readSchema(ThriftCompactDecoder)}: the per-leaf repetition map plus the set of
	 * leaf paths whose physical type is {@code TYPE_BYTE_ARRAY} with no {@code convertedType} —
	 * i.e. raw {@code byte[]} columns emitted by {@code ParquetSchemaBuilder.addLeafSchema}'s
	 * {@code cm.isByteArray()} branch.  The Parquet file footer drops the
	 * {@code logicalType} discriminant ({@code ParquetSchemaElement.writeTo} omits field 7), so the
	 * parser uses "{@code TYPE_BYTE_ARRAY} with no {@code convertedType}" as the unique signal that a
	 * column should be reassembled back into {@code byte[]} instead of decoded as UTF-8 text.
	 *
	 * <p>
	 * {@code uuidPaths} carries the set of leaf paths that should be decoded as {@link UUID}. The decision
	 * prefers the explicit {@code LogicalType} discriminant (field 10) when present — a column is a UUID iff
	 * its logical type is UUID — and falls back to the legacy "{@code FIXED_LEN_BYTE_ARRAY} == UUID"
	 * physical-type heuristic when no logical type is recorded (backward compatibility with files written
	 * without the opt-in discriminator).
	 */
	private record SchemaReadResult(Map<String,Integer> repetitions, Set<String> rawByteArrayPaths, Set<String> uuidPaths, Map<String,ColumnLogical> columnLogical) {}

	/**
	 * Per-leaf logical-type metadata captured from the schema, used to decode native logical-type columns
	 * (native logical types): the {@code convertedType} (parquet.thrift ConvertedType), DECIMAL {@code scale}/{@code precision},
	 * and the physical {@code type}.  All fields are best-effort: {@code convertedType} is null when absent.
	 */
	record ColumnLogical(Integer convertedType, int scale, int precision) {}

	private static FileMeta readFileMetaData(byte[] footer) throws ParseException {
		try {
			var dec = new ThriftCompactDecoder(footer);
			dec.readStructBegin();
			long numRows = 0;
			List<RowGroupMeta> rowGroups = null;
			Map<String,Integer> schemaRepetition = Map.of();
			Set<String> rawByteArrayPaths = Set.of();
			Set<String> uuidPaths = Set.of();
			Map<String,ColumnLogical> columnLogical = Map.of();
			ThriftCompactDecoder.FieldHeader fh;
			while (!(fh = dec.readFieldHeader()).isStop) {
				switch (fh.fieldId) {
					case 1 -> dec.readI32(); // version - consumed but not used
					case 2 -> {
						var sr = readSchema(dec);
						schemaRepetition = sr.repetitions();
						rawByteArrayPaths = sr.rawByteArrayPaths();
						uuidPaths = sr.uuidPaths();
						columnLogical = sr.columnLogical();
					}
					case 3 -> numRows = dec.readI64();
					case 4 -> rowGroups = readRowGroups(dec);
					default -> dec.skipField(fh.type);
				}
			}
			dec.readStructEnd();
			return new FileMeta(numRows, rowGroups != null ? rowGroups : List.of(), schemaRepetition, rawByteArrayPaths, uuidPaths, columnLogical);
		} catch (IOException e) {
			throw new ParseException(e);
		}
	}

	private record SchemaStackFrame(String name, int remaining) {}

	private static SchemaReadResult readSchema(ThriftCompactDecoder dec) throws IOException {
		var lh = dec.readListHeader();
		var pathStack = new ArrayList<SchemaStackFrame>();
		var result = new LinkedHashMap<String,Integer>();
		var rawByteArrayPaths = new LinkedHashSet<String>();
		var uuidPaths = new LinkedHashSet<String>();
		var columnLogical = new LinkedHashMap<String,ColumnLogical>();
		for (int i = 0; i < lh.size; i++) {
			dec.readStructBegin();
			Integer type = null;
			Integer repetitionType = null;
			String name = null;
			Integer numChildren = null;
			Integer convertedType = null;
			Integer logicalType = null;
			int scale = 0;
			int precision = 0;
			ThriftCompactDecoder.FieldHeader fh;
			while (!(fh = dec.readFieldHeader()).isStop) {
				switch (fh.fieldId) {
					case 1 -> type = dec.readI32();
					case 2 -> dec.readI32();
					case 3 -> repetitionType = dec.readI32();
					case 4 -> name = dec.readString();
					case 5 -> numChildren = dec.readI32();
					case 6 -> convertedType = dec.readI32();
					case 7 -> scale = dec.readI32();      // SchemaElement.scale (DECIMAL)
					case 8 -> precision = dec.readI32();  // SchemaElement.precision (DECIMAL)
					case 10 -> logicalType = readLogicalTypeUnion(dec);
					default -> dec.skipField(fh.type);
				}
			}
			dec.readStructEnd();
			if (name == null)
				continue;
			var parts = new ArrayList<>(pathStack.stream().map(f -> f.name).toList());
			parts.add(name);
			var path = String.join(".", parts);
			if (numChildren != null && numChildren > 0) {
				pathStack.add(new SchemaStackFrame(name, numChildren));
			} else if (type != null) {
				// Leaf element: record it and decrement parent's child count
				int rep = or(repetitionType, OPTIONAL);
				result.put(path, rep);
				// Capture logical-type metadata for native-type decode.  Only the DECIMAL and
				// temporal converted types matter to the decoder; the UUID/string paths are handled separately.
				if (convertedType != null)
					columnLogical.put(path, new ColumnLogical(convertedType, scale, precision));
				// A TYPE_BYTE_ARRAY column with no convertedType uniquely identifies a
				// raw byte[] column emitted by ParquetSchemaBuilder.addLeafSchema's cm.isByteArray()
				// branch.  Every other writer site that emits TYPE_BYTE_ARRAY sets a discriminator
				// (CONVERTED_UTF8 for strings/dates/durations/decimals, CONVERTED_ENUM for enums, or
				// CONVERTED_TIMESTAMP_MILLIS).  Mirrors the UUID parse-back assumption
				// (TYPE_FIXED_LEN_BYTE_ARRAY uniquely identifies UUIDs) at a different physical type.
				if (type == TYPE_BYTE_ARRAY && convertedType == null)
					rawByteArrayPaths.add(path);
				// Prefer the explicit LogicalType discriminant (field 10) when present; otherwise fall back to
				// the legacy "FIXED_LEN_BYTE_ARRAY == UUID" physical-type heuristic for backward compatibility
				// with files written without the opt-in discriminator.
				if (type == TYPE_FIXED_LEN_BYTE_ARRAY)
					uuidPaths.add(path);
				if (parquetDebug())
					parquetDebugLog("readSchema leaf: path=" + path + " name=" + name + " rep=" + rep
						+ " convertedType=" + convertedType + " logicalType=" + logicalType + " pathStack=" + pathStack);
				boolean moreToDecrement = true;
				while (!pathStack.isEmpty() && moreToDecrement) {
					var top = pathStack.get(pathStack.size() - 1);
					var newRemaining = top.remaining - 1;
					if (newRemaining <= 0)
						pathStack.remove(pathStack.size() - 1);
					else {
						pathStack.set(pathStack.size() - 1, new SchemaStackFrame(top.name, newRemaining));
						moreToDecrement = false;
					}
				}
			}
		}
		if (parquetDebug())
			parquetDebugLog("readSchema result: " + result + " rawByteArrayPaths=" + rawByteArrayPaths + " uuidPaths=" + uuidPaths);
		return new SchemaReadResult(result, rawByteArrayPaths, uuidPaths, columnLogical);
	}

	/**
	 * Reads a Parquet {@code LogicalType} union (parquet.thrift field 10) and returns the discriminant of
	 * the set union member (e.g. {@link ParquetSchemaElement#LOGICAL_TYPE_UUID} for {@code UUIDType}).
	 *
	 * <p>
	 * A Thrift union is encoded like a struct with exactly one field set; the field id is the union
	 * discriminant. Returns <jk>null</jk> if the union is empty (no member set).
	 */
	private static Integer readLogicalTypeUnion(ThriftCompactDecoder dec) throws IOException {
		dec.readStructBegin();
		Integer discriminant = null;
		ThriftCompactDecoder.FieldHeader fh;
		while (!(fh = dec.readFieldHeader()).isStop) {
			if (discriminant == null)
				discriminant = fh.fieldId;
			dec.skipField(fh.type);
		}
		dec.readStructEnd();
		return discriminant;
	}

	private static void skipList(ThriftCompactDecoder dec) throws IOException {
		var lh = dec.readListHeader();
		for (int i = 0; i < lh.size; i++)
			dec.skipField(lh.elemType);
	}

	private static List<RowGroupMeta> readRowGroups(ThriftCompactDecoder dec) throws IOException {
		var lh = dec.readListHeader();
		var list = new ArrayList<RowGroupMeta>(lh.size);
		for (int i = 0; i < lh.size; i++) {
			dec.readStructBegin();
			List<ColumnChunkMeta> columns = null;
			long groupNumRows = 0;
			ThriftCompactDecoder.FieldHeader fh;
			while (!(fh = dec.readFieldHeader()).isStop) {
				if (fh.fieldId == 1)
					columns = readColumnChunks(dec);
				else if (fh.fieldId == 3)
					groupNumRows = dec.readI64(); // RowGroup.num_rows
				else
					dec.skipField(fh.type);
			}
			dec.readStructEnd();
			list.add(new RowGroupMeta(groupNumRows, columns != null ? columns : List.of()));
		}
		return list;
	}

	private static List<ColumnChunkMeta> readColumnChunks(ThriftCompactDecoder dec) throws IOException {
		var lh = dec.readListHeader();
		var list = new ArrayList<ColumnChunkMeta>(lh.size);
		for (int i = 0; i < lh.size; i++) {
			dec.readStructBegin();
			ColumnChunkMeta meta = null;
			ThriftCompactDecoder.FieldHeader fh;
			while (!(fh = dec.readFieldHeader()).isStop) {
				if (fh.fieldId == 2)
					dec.readI64(); // file offset - consumed but not used
				else if (fh.fieldId == 3)
					meta = readColumnMetaData(dec);
				else
					dec.skipField(fh.type);
			}
			dec.readStructEnd();
			if (meta != null)
				list.add(new ColumnChunkMeta(meta.type(), meta.pathInSchema(), meta.codec(), meta.numValues(), meta.dataPageOffset(), meta.totalCompressedSize()));
		}
		return list;
	}

	private static ColumnChunkMeta readColumnMetaData(ThriftCompactDecoder dec) throws IOException {
		dec.readStructBegin();
		int type = 6;
		List<String> pathInSchema = List.of();
		int codec = 0;
		long numValues = 0;
		long totalCompressedSize = 0;
		long dataPageOffset = 0;
		ThriftCompactDecoder.FieldHeader fh;
		while (!(fh = dec.readFieldHeader()).isStop) {
			switch (fh.fieldId) {
				case 1 -> type = dec.readI32();
				case 2 -> skipList(dec);
				case 3 -> pathInSchema = readStringList(dec);
				case 4 -> codec = dec.readI32();
				case 5 -> numValues = dec.readI64();
				case 6 -> dec.readI64();
				case 7 -> totalCompressedSize = dec.readI64();
				case 9 -> dataPageOffset = dec.readI64();
				default -> dec.skipField(fh.type);
			}
		}
		dec.readStructEnd();
		return new ColumnChunkMeta(type, pathInSchema, codec, numValues, dataPageOffset, totalCompressedSize);
	}

	private static List<String> readStringList(ThriftCompactDecoder dec) throws IOException {
		var lh = dec.readListHeader();
		var list = new ArrayList<String>(lh.size);
		for (int i = 0; i < lh.size; i++)
			list.add(dec.readString());
		return list;
	}

	private List<?> readAllRows(byte[] fileBytes, FileMeta meta, ClassMeta<?> elementType, Map<String,Integer> schemaRepetition, Set<String> rawByteArrayPaths, Set<String> uuidPaths, Map<String,ColumnLogical> columnLogical) throws ParseException {
		if (meta.numRows() == 0 || meta.rowGroups().isEmpty())
			return List.of();
		// Multi-row-group files: read every row group and concatenate its reassembled rows in order.
		// Each group declares its own num_rows; fall back to the file total only for a lone group whose
		// per-group count wasn't recorded (older Juneau-written files).
		var maxCount = effectiveMaxCount();
		var allRows = new ArrayList<Object>((int)Math.min(meta.numRows(), maxCount));
		// Shared across every row group/column in this parse (see DecompressionBudget): per-page maxLength
		// alone can't stop many individually-valid pages from summing to a decompression bomb.
		// Each per-row-group num_rows is untrusted and drives ArrayList pre-allocation and reassembly loops
		// downstream.  Bound every group count (and the running total) against the same configured ceiling
		// used for the file-level total above, before it is used to size anything, so a tiny footer
		// declaring a huge per-group count cannot force a giant allocation.
		long totalGroupRows = 0;
		// Aggregate bound on decoded cells (rows x columns): run-length encoded levels and dictionary indices expand
		// a few input bytes into many values, so the per-column count cap alone does not bound total memory.
		var cellBudget = maxCount == Long.MAX_VALUE ? Long.MAX_VALUE : maxCount * 2;
		var budget = new DecompressionBudget(effectiveMaxDecompressedBytes(), cellBudget);
		long totalCells = 0;
		for (var group : meta.rowGroups()) {
			if (group.numRows() < 0 || group.numRows() > maxCount)
				throw new ParseException("Invalid row group numRows: %s", group.numRows());
			totalGroupRows += group.numRows();
			if (totalGroupRows > maxCount)
				throw new ParseException("Total row group numRows %s exceeds maximum allowed %s", totalGroupRows, maxCount);
			int groupRows = (int)group.numRows();
			totalCells += group.numRows() * Math.max(1, group.columns().size());
			if (totalCells > cellBudget)
				throw new ParseException("Decoded value count %s exceeds maximum allowed %s", totalCells, cellBudget);
			checkColumnChunksDistinct(group.columns());
			allRows.addAll(readRowGroupRows(fileBytes, group, groupRows, elementType, schemaRepetition, rawByteArrayPaths, uuidPaths, columnLogical, budget));
		}
		return allRows;
	}

	/**
	 * Verifies that column chunks of one row group do not share page byte ranges.
	 *
	 * <p>
	 * Chunks that point at the same bytes would let one small page back many columns.
	 */
	private static void checkColumnChunksDistinct(List<ColumnChunkMeta> columns) throws ParseException {
		if (columns.size() < 2)
			return;
		var sorted = new ArrayList<>(columns);
		sorted.removeIf(c -> c.totalCompressedSize() <= 0);
		sorted.sort(Comparator.comparingLong(ColumnChunkMeta::dataPageOffset));
		long prevEnd = Long.MIN_VALUE;
		for (var c : sorted) {
			if (c.dataPageOffset() < prevEnd)
				throw new ParseException("Column chunks of a row group overlap");
			prevEnd = c.dataPageOffset() + c.totalCompressedSize();
		}
	}

	private List<?> readRowGroupRows(byte[] fileBytes, RowGroupMeta group, int numRows, ClassMeta<?> elementType, Map<String,Integer> schemaRepetition, Set<String> rawByteArrayPaths, Set<String> uuidPaths, Map<String,ColumnLogical> columnLogical, DecompressionBudget budget) throws ParseException {
		// A schema with no leaf columns (e.g. a bean with no properties) legitimately has rows and no column chunks.
		if (!schemaRepetition.isEmpty())
			checkRowGroupHasColumns(numRows, group.columns().size());
		var columnData = new LinkedHashMap<String,List<Object>>();
		var mapListProps = new HashSet<String>();
		for (var cc : group.columns()) {
			var path = String.join(".", cc.pathInSchema());
			if (isMapListValueColumnPath(path))
				mapListProps.add(mapPropertyPath(rowRelativePath(path)));
		}
		var maxLength = effectiveMaxLength();
		var maxCount = effectiveMaxCount();
		for (var cc : group.columns()) {
			var path = String.join(".", cc.pathInSchema());
			List<Object> values;
			var trim = isTrimStrings();
			if (ParquetSerializerSession.isListMapColumnPath(rowRelativePath(path)))
				values = readListMapColumnChunk(fileBytes, cc, rowRelativePath(path), numRows, trim, maxLength, maxCount, budget);
			else if (isMapListValueColumnPath(path))
				values = readMapListColumnChunk(fileBytes, cc, true, numRows, trim, maxLength, maxCount, budget);
			else if (path.endsWith(".key_value.key") && mapListProps.contains(mapPropertyPath(rowRelativePath(path))))
				values = readMapListColumnChunk(fileBytes, cc, false, numRows, trim, maxLength, maxCount, budget);
			else if (isListColumnPath(path))
				values = readListColumnChunk(fileBytes, cc, numRows, trim, maxLength, maxCount, budget);
			else if (isMapKeyValueColumnPath(path))
				values = readMapKeyValueColumnChunk(fileBytes, cc, numRows, trim, maxLength, maxCount, budget);
			else {
				values = readColumnChunk(fileBytes, cc, numRows, schemaRepetition, rawByteArrayPaths, uuidPaths, columnLogical, trim, maxLength, maxCount, budget);
				checkColumnLength(values.size(), numRows);
			}
			columnData.put(path, values);
		}
		if (parquetDebug()) {
			var summary = columnData.entrySet().stream()
				.map(e -> e.getKey() + "->" + e.getValue())
				.toList();
			parquetDebugLog("readRowGroupRows: numRows=" + numRows + " columnData=" + summary);
		}
		return reassembleRows(columnData, numRows, elementType);
	}

	private static boolean isListColumnPath(String path) {
		return path.endsWith(".list.element") || path.contains(".list.element.");
	}

	/** Returns true for the element column of a map property whose values are lists (e.g. root.m.key_value.value.list.element). */
	private static boolean isMapListValueColumnPath(String path) {
		return path.endsWith(".key_value.value.list.element");
	}

	private static boolean isMapKeyValueColumnPath(String path) {
		return path.contains(".key_value.key") || path.contains(".key_value.value");
	}

	private static String mapPropertyPath(String mapKeyValuePath) {
		return mapKeyValuePath.substring(0, mapKeyValuePath.indexOf(".key_value."));
	}

	/** Returns true if rows are key-value pairs (Map with non-String keys format). */
	private static boolean isKeyValuePairFormat(List<?> rows) {
		if (ie(rows))
			return false;
		var first = (Map<?,?>) rows.get(0);
		return first.containsKey("key") && first.containsKey("value") && first.size() == 2;
	}

	/** Path relative to the row (bean). All schema leaf paths start with "root.". */
	private static String rowRelativePath(String fullPath) {
		return fullPath.substring("root.".length());
	}

	/** For list column path like "tags.list.element" or "members.list.element.name", returns the bean property name ("tags" or "members"). */
	private static String listPropertyPath(String listColumnPath) {
		int idx = listColumnPath.indexOf(".list.element");
		return idx < 0 ? listColumnPath : listColumnPath.substring(0, idx);
	}

	private static List<Object> readListColumnChunk(byte[] fileBytes, ColumnChunkMeta cc, int numRows, boolean trimStrings, int maxLength, long maxCount, DecompressionBudget budget) throws ParseException {
		try {
			var path = String.join(".", cc.pathInSchema());
			var rowRelPath = rowRelativePath(path);
			int listDepth = listDepth(rowRelPath);
			int maxDef = 3 * listDepth;
			int maxRep = listDepth;
			int defBitWidth = 32 - Integer.numberOfLeadingZeros(maxDef);
			int repBitWidth = 32 - Integer.numberOfLeadingZeros(maxRep);

			if (cc.numValues() < 0 || cc.numValues() > maxCount)
				throw new ParseException("Invalid numValues for column '%s': %s", String.join(".", cc.pathInSchema()), cc.numValues());
			var codec = CompressionCodec.fromThrift(cc.codec());
			// Skip a leading dictionary page if present, then read the single data page.  Repeated
			// (list/map) columns carry rep+def levels with cross-page state; Juneau emits them as a single
			// data page, and dictionary-encoded repeated columns are not produced here, so a single-data-page
			// decode (via the shared page-header reader for Snappy + validation) is sufficient.
			var chunkPath = String.join(".", cc.pathInSchema());
			int dataPageOff = skipToDataPage(fileBytes, (int)cc.dataPageOffset(), chunkPath, maxLength, maxCount);
			var ph = readPageHeader(fileBytes, dataPageOff, chunkPath, maxLength, maxCount);
			budget.charge(ph.uncompressedSize(), chunkPath);
			var compressedData = Arrays.copyOfRange(fileBytes, ph.bodyStart(), ph.bodyStart() + ph.compressedSize());
			var decompressed = codec.decompress(compressedData, ph.uncompressedSize());

			int numValues = (int)cc.numValues();
			// The rep-level and def-level length prefixes are untrusted LE4 values read from the (decompressed)
			// page body; bound each against the bytes actually available before it is used to size an
			// Arrays.copyOfRange allocation, so a tiny page cannot declare a huge length and force a giant
			// buffer.
			if (decompressed.length < 4)
				throw new ParseException("Invalid Parquet list page for column '%s': too small for rep-level length", chunkPath);
			int off2 = 0;
			int repLen = checkPageLength(readLe4(decompressed, off2), decompressed.length - 4, "list rep-level", chunkPath);
			off2 += 4 + repLen;
			int defStart = off2;
			if (defStart + 4 > decompressed.length)
				throw new ParseException("Invalid Parquet list page for column '%s': truncated def-level length", chunkPath);
			int defLen = checkPageLength(readLe4(decompressed, defStart), decompressed.length - defStart - 4, "list def-level", chunkPath);
			off2 += 4 + defLen;
			var valueBytes = Arrays.copyOfRange(decompressed, off2, decompressed.length);
			var repBytes = Arrays.copyOfRange(decompressed, 4, 4 + repLen);
			var defBytes = Arrays.copyOfRange(decompressed, defStart + 4, defStart + 4 + defLen);
			var repDecoder = new RleBitPackingDecoder(repBytes, repBitWidth);
			var defDecoder = new RleBitPackingDecoder(defBytes, defBitWidth);
			var valueReader = new ParquetColumnReader(valueBytes, numValues, 0);

			budget.chargeCells(numValues, chunkPath);
			var flattened = new ArrayList<Object[]>();
			for (int i = 0; i < numValues; i++) {
				int rep = repDecoder.readInt();
				int def = defDecoder.readInt();
				Object val = def >= maxDef ? readValue(valueReader, cc.type(), trimStrings) : null;
				flattened.add(new Object[] { val, rep, def });
			}

			if (listDepth == 1)
				return reconstructRowsFromListColumn(flattened, numRows, maxDef, maxCount);
			return reconstructNestedListColumn(flattened, numRows, listDepth, maxDef, maxCount);
		} catch (IOException e) {
			throw new ParseException(e);
		}
	}

	/**
	 * Reconstructs depth-N nested list columns (depth &ge; 2), replacing the former depth-2-only method.
	 *
	 * <p>This unified algorithm supports arbitrarily deep nesting (e.g. {@code boolean[][]},
	 * {@code List<boolean[]>}, {@code List<Long>[][]}, {@code List<Long[][]>}).
	 *
	 * <h5>Rep level semantics (depth=N, maxRep=N):</h5>
	 * <ul>
	 *   <li>rep=0 — new row; flush the entire stack and start fresh
	 *   <li>rep=k (0 &lt; k &lt; N) — new element at nesting level k; flush inner levels k+1..N
	 *   <li>rep=N — continue the innermost list (append another element)
	 * </ul>
	 *
	 * <h5>Def level semantics (maxDef = 3*N):</h5>
	 * <ul>
	 *   <li>def=2*(k-1) — null list at level k (1 &le; k &le; N)
	 *   <li>def=2*(k-1)+1 — empty list at level k (1 &le; k &le; N)
	 *   <li>def=maxDef-1 — leaf element is null
	 *   <li>def=maxDef — leaf element is present
	 * </ul>
	 *
	 * <p>The "stacks" array tracks the currently open list at each nesting level.
	 * {@code stacks[0]} is the outermost list (what will be placed in the row),
	 * {@code stacks[N-1]} is the innermost list being appended to.
	 */
	private static List<Object> reconstructNestedListColumn(List<Object[]> flattened, int numRows, int depth, int maxDef, long maxCount) {
		var result = new ArrayList<>(clampCapacity(numRows, maxCount));
		var stacks = new ArrayList[depth];

		for (var e : flattened) {
			Object val = e[0];
			int rep = (Integer)e[1];
			int def = (Integer)e[2];

			// Flush: close inner lists from the deepest level down to `rep`, adding each to its parent.
			// For rep=0 this flushes everything including stacks[0] into result.
			for (int k = depth - 1; k >= rep; k--) {
				if (stacks[k] != null) {
					if (k > 0)
						stacks[k - 1].add(stacks[k]);
					else
						result.add(stacks[k]);
					stacks[k] = null;
				}
			}

			// Null at level 1 is the only case where def==0 AND rep==0; it was flushed above.
			if (rep == 0 && def == 0) {
				result.add(null);   // whole field is null
			} else if (def <= 2 * (depth - 1) + 1) {
				// Null or empty list at nesting level k (1-indexed): def=2*(k-1) → null; def=2*(k-1)+1 → empty.
				int level = def / 2 + 1;
				boolean isNull = (def % 2 == 0);
				// Ensure stacks[start..level-2] exist (parents of the null/empty list).
				int startK = (rep == 0) ? 0 : rep;
				for (int k = startK; k < level - 1; k++)
					if (stacks[k] == null) stacks[k] = new ArrayList<>();
				if (level == 1) {
					// Level-1 null is handled above (def==0); level-1 empty reaches here (def==1).
					result.add(l());
				} else if (isNull) {
					stacks[level - 2].add(null);   // null list at level k → parent gets null slot
				} else {
					stacks[level - 2].add(l());  // empty list at level k
				}
			} else {
				// Element (null if def < maxDef, present if def == maxDef).
				if (rep < depth) {
					// Initialize stacks from the first missing level down to the innermost.
					int startK = (rep == 0) ? 0 : rep;
					for (int k = startK; k < depth; k++)
						if (stacks[k] == null) stacks[k] = new ArrayList<>();
				} else {
					// rep == depth: continue innermost list (defensive init in case it's missing).
					if (stacks[depth - 1] == null) stacks[depth - 1] = new ArrayList<>();
				}
				stacks[depth - 1].add(def >= maxDef ? val : null);
			}
		}

		// Flush the final row's stacks.
		for (int k = depth - 1; k >= 0; k--) {
			if (stacks[k] != null) {
				if (k > 0)
					stacks[k - 1].add(stacks[k]);
				else
					result.add(stacks[k]);
				stacks[k] = null;
			}
		}
		while (result.size() < numRows)
			result.add(l());
		return result;
	}

	private static int listDepth(String path) {
		int depth = 0;
		for (int idx = 0; (idx = path.indexOf(".list.element", idx)) >= 0; idx += 13)
			depth++;
		return depth;
	}

	private static final int MAP_MAX_DEF = 2;
	private static final int MAP_MAX_REP = 1;

	private static List<Object> readMapKeyValueColumnChunk(byte[] fileBytes, ColumnChunkMeta cc, int numRows, boolean trimStrings, int maxLength, long maxCount, DecompressionBudget budget) throws ParseException {
		var flattened = readLeveledEntries(fileBytes, cc, MAP_MAX_DEF, MAP_MAX_REP, trimStrings, maxLength, maxCount, budget);
		var rows = reconstructRowsFromListColumn(flattened, numRows, MAP_MAX_DEF, maxCount);
		// A row written with definition level 0 had no entries; it reads back as an empty entry list.
		rows.replaceAll(r -> r == null ? l() : r);
		return rows;
	}

	/**
	 * Reads one column of a map property whose values are lists.
	 *
	 * <p>
	 * The key column has levels 0 (map null), 1 (map empty) and 2 (key); each row is <jk>null</jk> or the list of keys.
	 * The value column also has levels 3 (empty list), 4 (null element) and 5 (element); each row is <jk>null</jk>
	 * or a list holding, per entry, <jk>null</jk> or the list of elements.
	 */
	private static List<Object> readMapListColumnChunk(byte[] fileBytes, ColumnChunkMeta cc, boolean valueColumn, int numRows, boolean trimStrings, int maxLength, long maxCount, DecompressionBudget budget) throws ParseException {
		int maxDef = valueColumn ? 5 : 2;
		int maxRep = valueColumn ? 2 : 1;
		var entries = readLeveledEntries(fileBytes, cc, maxDef, maxRep, trimStrings, maxLength, maxCount, budget);
		var result = new ArrayList<>(clampCapacity(numRows, maxCount));
		List<Object> row = null;
		List<Object> inner = null;
		for (var e : entries) {
			var val = e[0];
			int rep = (Integer)e[1];
			int def = (Integer)e[2];
			if (rep == 0) {
				row = def == 0 ? null : new ArrayList<>();
				result.add(row);
			}
			if (def > 1) {
				if (row == null)
					throw new ParseException("Invalid repetition levels in column '%s'", String.join(".", cc.pathInSchema()));
				if (! valueColumn) {
					row.add(val);
				} else {
					if (rep < 2) {
						inner = def == 2 ? null : new ArrayList<>();
						row.add(inner);
					}
					if (def >= 4) {
						if (inner == null)
							throw new ParseException("Invalid repetition levels in column '%s'", String.join(".", cc.pathInSchema()));
						inner.add(val);
					}
				}
			}
		}
		while (result.size() < numRows)
			result.add(null);
		return result;
	}

	/**
	 * Reads one column of a map held by a list element.
	 *
	 * <p>
	 * Each row is <jk>null</jk> (null list) or a list with one slot per list element.  A slot is <jk>null</jk> for a null
	 * element or a null map, and otherwise the list of the keys (or values) of the map.
	 */
	private static List<Object> readListMapColumnChunk(byte[] fileBytes, ColumnChunkMeta cc, String relPath, int numRows, boolean trimStrings, int maxLength, long maxCount, DecompressionBudget budget) throws ParseException {
		var listDef = ParquetSerializerSession.listMapPrefixLength(relPath);
		var entryDef = ParquetSerializerSession.listMapKeyMaxDef(relPath);
		var entries = readLeveledEntries(fileBytes, cc, relPath.endsWith(".key_value.value") ? entryDef + 1 : entryDef, 2, trimStrings, maxLength, maxCount, budget);
		return foldListMapEntries(entries, listDef, entryDef, numRows, maxCount, String.join(".", cc.pathInSchema()));
	}

	/**
	 * Folds the (value, repetition level, definition level) entries of a list-map column into one list per row.
	 *
	 * <p>
	 * Each row is null (no list) or holds one slot per element, and a slot is null (no element or no map) or the list of keys or values.
	 * The definition levels come from the schema: the list is present from <c>listDef</c> (the number of groups above it), an element
	 * from <c>listDef + 2</c>, an empty map at <c>entryDef - 1</c> and an entry at <c>entryDef</c>.
	 */
	static List<Object> foldListMapEntries(List<Object[]> entries, int listDef, int entryDef, int numRows, long maxCount, String column) throws ParseException {
		var result = new ArrayList<>(clampCapacity(numRows, maxCount));
		List<Object> row = null;
		List<Object> inner = null;
		for (var e : entries) {
			var val = e[0];
			int rep = (Integer)e[1];
			int def = (Integer)e[2];
			if (rep == 0) {
				row = def < listDef ? null : new ArrayList<>();
				result.add(row);
			}
			if (def <= listDef)
				continue;
			if (row == null || (rep == 2 && inner == null))
				throw new ParseException("Invalid repetition levels in column '%s'", column);
			if (rep < 2) {
				inner = def < entryDef - 1 ? null : new ArrayList<>();
				row.add(inner);
			}
			if (def >= entryDef)
				inner.add(val);
		}
		while (result.size() < numRows)
			result.add(null);
		return result;
	}

	/** Decodes the single data page of a repeated column into (value, repetition level, definition level) triples. */
	private static List<Object[]> readLeveledEntries(byte[] fileBytes, ColumnChunkMeta cc, int maxDef, int maxRep, boolean trimStrings, int maxLength, long maxCount, DecompressionBudget budget) throws ParseException {
		try {
			int defBitWidth = 32 - Integer.numberOfLeadingZeros(maxDef);
			int repBitWidth = 32 - Integer.numberOfLeadingZeros(maxRep);

			if (cc.numValues() < 0 || cc.numValues() > maxCount)
				throw new ParseException("Invalid numValues for column '%s': %s", String.join(".", cc.pathInSchema()), cc.numValues());
			var codec = CompressionCodec.fromThrift(cc.codec());
			// Skip a leading dictionary page if present, then read the single data page.  Repeated
			// (list/map) columns carry rep+def levels with cross-page state; Juneau emits them as a single
			// data page, and dictionary-encoded repeated columns are not produced here, so a single-data-page
			// decode (via the shared page-header reader for Snappy + validation) is sufficient.
			var chunkPath = String.join(".", cc.pathInSchema());
			int dataPageOff = skipToDataPage(fileBytes, (int)cc.dataPageOffset(), chunkPath, maxLength, maxCount);
			var ph = readPageHeader(fileBytes, dataPageOff, chunkPath, maxLength, maxCount);
			budget.charge(ph.uncompressedSize(), chunkPath);
			var compressedData = Arrays.copyOfRange(fileBytes, ph.bodyStart(), ph.bodyStart() + ph.compressedSize());
			var decompressed = codec.decompress(compressedData, ph.uncompressedSize());

			int numValues = (int)cc.numValues();
			// The rep-level and def-level length prefixes are untrusted LE4 values read from the (decompressed)
			// page body; bound each against the bytes actually available before it is used to size an
			// Arrays.copyOfRange allocation, so a tiny page cannot declare a huge length and force a giant
			// buffer.
			if (decompressed.length < 4)
				throw new ParseException("Invalid Parquet map page for column '%s': too small for rep-level length", chunkPath);
			int off2 = 0;
			int repLen = checkPageLength(readLe4(decompressed, off2), decompressed.length - 4, "map rep-level", chunkPath);
			off2 += 4 + repLen;
			int defStart = off2;
			if (defStart + 4 > decompressed.length)
				throw new ParseException("Invalid Parquet map page for column '%s': truncated def-level length", chunkPath);
			int defLen = checkPageLength(readLe4(decompressed, defStart), decompressed.length - defStart - 4, "map def-level", chunkPath);
			off2 += 4 + defLen;
			var repBytes = Arrays.copyOfRange(decompressed, 4, 4 + repLen);
			var defBytes = Arrays.copyOfRange(decompressed, defStart + 4, defStart + 4 + defLen);
			var repDecoder = new RleBitPackingDecoder(repBytes, repBitWidth);
			var defDecoder = new RleBitPackingDecoder(defBytes, defBitWidth);
			var valueBytes = Arrays.copyOfRange(decompressed, off2, decompressed.length);
			var valueReader = new ParquetColumnReader(valueBytes, numValues, 0);

			budget.chargeCells(numValues, chunkPath);
			var flattened = new ArrayList<Object[]>();
			for (int i = 0; i < numValues; i++) {
				int rep = repDecoder.readInt();
				int def = defDecoder.readInt();
				Object val = def >= maxDef ? readValue(valueReader, cc.type(), trimStrings) : null;
				flattened.add(new Object[] { val, rep, def });
			}

			return flattened;
		} catch (IOException e) {
			throw new ParseException(e);
		}
	}

	private static List<Object> reconstructRowsFromListColumn(List<Object[]> flattened, int numRows, int maxDef, long maxCount) {
		var result = new ArrayList<>(clampCapacity(numRows, maxCount));
		var current = l();
		// def=0: list null; def=1: list present empty; def>=maxDef-1: element slot (value can be null)
		int elemPresentDef = Math.max(0, maxDef - 1);
		for (var e : flattened) {
			Object val = e[0];
			int rep = (Integer)e[1];
			int def = (Integer)e[2];
			if (rep == 0) {
				if (!current.isEmpty()) {
					result.add(new ArrayList<>(current));
					current.clear();
				}
				if (def == 0)
					result.add(null);
				else if (def < elemPresentDef)
					result.add(l());
				else if (def >= elemPresentDef)
					current.add(val);
			} else if (def >= elemPresentDef) {
				current.add(val);
			}
		}
		if (!current.isEmpty())
			result.add(current);
		while (result.size() < numRows)
			result.add(List.of());
		return result;
	}

	private static List<Object> readColumnChunk(byte[] fileBytes, ColumnChunkMeta cc, int numRows, Map<String,Integer> schemaRepetition, Set<String> rawByteArrayPaths, Set<String> uuidPaths, Map<String,ColumnLogical> columnLogical, boolean trimStrings, int maxLength, long maxCount, DecompressionBudget budget) throws ParseException {
		try {
			if (cc.numValues() < 0 || cc.numValues() > maxCount)
				throw new ParseException("Invalid numValues for column '%s': %s", String.join(".", cc.pathInSchema()), cc.numValues());
			var codec = CompressionCodec.fromThrift(cc.codec());
			var path = String.join(".", cc.pathInSchema());
			int rep = schemaRepetition.getOrDefault(path, OPTIONAL);
			boolean isUnderListRoot = path.startsWith("root.list.element.");
			boolean isPrimitiveType = cc.type() == TYPE_INT32 || cc.type() == TYPE_INT64 || cc.type() == TYPE_FLOAT || cc.type() == TYPE_DOUBLE || cc.type() == TYPE_BOOLEAN;
			// Max def level for a non-list/non-map leaf is the number of OPTIONAL groups enclosing it, i.e. the
			// rowRelative path segment count for multi-level nesting.  Single-segment columns keep the historical max=1.
			int rowRelSeg = rowRelativePath(path).split("\\.").length;
			int maxDefLevel = (rep == REQUIRED || (isUnderListRoot && isPrimitiveType)) ? 0 : rowRelSeg;
			int defBitWidth = maxDefLevel <= 0 ? 1 : 32 - Integer.numberOfLeadingZeros(maxDefLevel);
			boolean isRawByteArrayColumn = rawByteArrayPaths.contains(path);
			boolean isUuidColumn = uuidPaths.contains(path);
			var logical = columnLogical.get(path);
			if (parquetDebug())
				parquetDebugLog("readColumnChunk: path=" + path + " pathInSchema=" + cc.pathInSchema()
				+ " rep=" + rep + " (REQ=" + REQUIRED + ") maxDefLevel=" + maxDefLevel + " type=" + cc.type()
				+ " isPrimitive=" + isPrimitiveType + " isRawByteArrayColumn=" + isRawByteArrayColumn
				+ " isUuidColumn=" + isUuidColumn + " logical=" + logical);

			// Page loop (multi-page columns): a column chunk may hold a leading dictionary page followed by
			// one or more data pages.  Walk pages from dataPageOffset until the chunk's numValues
			// level/value entries are consumed.
			int valuesToRead = (int)Math.min(cc.numValues(), numRows);
			var values = l();
			List<Object> dictionary = null;
			int pageOff = (int)cc.dataPageOffset();
			int consumed = 0;
			int pageGuard = 0;
			while (consumed < valuesToRead && pageOff < fileBytes.length) {
				if (++pageGuard > MAX_PAGES_PER_CHUNK)
					throw new ParseException("Column '%s' exceeds the maximum of %s pages per chunk", path, MAX_PAGES_PER_CHUNK);
				var ph = readPageHeader(fileBytes, pageOff, path, maxLength, maxCount);
				budget.charge(ph.uncompressedSize(), path);
				var compressedData = Arrays.copyOfRange(fileBytes, ph.bodyStart(), ph.bodyStart() + ph.compressedSize());
				var decompressed = codec.decompress(compressedData, ph.uncompressedSize());
				if (ph.pageType() == PAGE_DICTIONARY) {
					budget.chargeCells(ph.numValues(), path);
					dictionary = readDictionaryPage(decompressed, ph.numValues(), cc.type(), trimStrings, isRawByteArrayColumn, isUuidColumn, logical);
				} else {
					int pageValues = Math.min(ph.numValues(), valuesToRead - consumed);
					boolean dictEncoded = ph.encoding() == ENCODING_PLAIN_DICTIONARY || ph.encoding() == ENCODING_RLE_DICTIONARY;
					readDataPageValues(decompressed, pageValues, maxDefLevel, defBitWidth, cc.type(), trimStrings,
						isRawByteArrayColumn, isUuidColumn, logical, dictEncoded, dictionary, values);
					consumed += pageValues;
				}
				pageOff = ph.bodyStart() + ph.compressedSize();
			}
			if (parquetDebug())
				parquetDebugLog("readColumnChunk values: path=" + path + " values=" + values);
			return values;
		} catch (IOException e) {
			throw new ParseException(e);
		}
	}

	private static final int MAX_PAGES_PER_CHUNK = 1_000_000;

	/**
	 * Decodes one PLAIN-or-dictionary-encoded data page into {@code values}, appending {@link GroupNull}
	 * sentinels for null intermediate OPTIONAL groups.
	 */
	static void readDataPageValues(byte[] decompressed, int pageValues, int maxDefLevel, int defBitWidth,
			int type, boolean trimStrings, boolean isRawByteArrayColumn, boolean isUuidColumn, ColumnLogical logical,
			boolean dictEncoded, List<Object> dictionary, List<Object> values) throws IOException, ParseException {
		if (dictEncoded) {
			// Dictionary-encoded data page: def levels (if any) then a 1-byte bit-width followed by
			// RLE/bit-packed dictionary indices.  Nulls consume a def level but no index.
			readDictionaryEncodedPage(decompressed, pageValues, maxDefLevel, defBitWidth, dictionary, values);
			return;
		}
		var reader = new ParquetColumnReader(decompressed, pageValues, maxDefLevel, defBitWidth);
		while (reader.hasNext()) {
			var v = readValue(reader, type, trimStrings, isRawByteArrayColumn, isUuidColumn, logical);
			if (maxDefLevel >= 2 && reader.getDefLevel() < maxDefLevel - 1)
				values.add(new GroupNull(reader.getDefLevel()));
			else
				values.add(v);
		}
	}

	/**
	 * Decodes a {@code DICTIONARY_PAGE} body (PLAIN-encoded values, no def/rep levels) into an indexable
	 * dictionary.
	 *
	 * @return The dictionary entries in index order.
	 */
	static List<Object> readDictionaryPage(byte[] decompressed, int numDictValues, int type,
			boolean trimStrings, boolean isRawByteArrayColumn, boolean isUuidColumn, ColumnLogical logical) throws IOException {
		// A dictionary page is PLAIN-encoded with no definition levels (every entry present): maxDefLevel=0.
		var reader = new ParquetColumnReader(decompressed, numDictValues, 0);
		var dict = new ArrayList<>(Math.max(0, Math.min(numDictValues, 1024)));
		while (reader.hasNext())
			dict.add(readValue(reader, type, trimStrings, isRawByteArrayColumn, isUuidColumn, logical));
		return dict;
	}

	/**
	 * Decodes a dictionary-encoded data page: optional RLE definition levels, then a leading
	 * 1-byte bit-width followed by RLE/bit-packed dictionary indices.  Present values map their index
	 * back through {@code dictionary}; nulls consume a definition level but no index.
	 */
	// Package-private for focused unit testing of the dictionary-index decode path.
	static void readDictionaryEncodedPage(byte[] decompressed, int pageValues, int maxDefLevel, int defBitWidth,
			List<Object> dictionary, List<Object> values) throws ParseException {
		if (dictionary == null)
			throw new ParseException("Dictionary-encoded data page encountered with no preceding dictionary page");
		try {
			int off = 0;
			RleBitPackingDecoder defDecoder = null;
			if (maxDefLevel > 0 && decompressed.length >= 4) {
				int defLen = (decompressed[0] & 0xFF) | ((decompressed[1] & 0xFF) << 8)
					| ((decompressed[2] & 0xFF) << 16) | ((decompressed[3] & 0xFF) << 24);
				if (defLen >= 0 && defLen <= decompressed.length - 4) {
					off = 4;
					defDecoder = new RleBitPackingDecoder(decompressed, off, defLen, defBitWidth);
					off += defLen;
				}
			}
			// Dictionary indices section: 1-byte bit width, then RLE/bit-packed hybrid indices.
			int indexBitWidth = decompressed[off] & 0xFF;
			off++;
			var idxDecoder = new RleBitPackingDecoder(decompressed, off, decompressed.length - off, indexBitWidth);
			for (int i = 0; i < pageValues; i++) {
				int def = defDecoder != null ? defDecoder.readInt() : maxDefLevel;
				if (def < maxDefLevel) {
					if (maxDefLevel >= 2 && def < maxDefLevel - 1)
						values.add(new GroupNull(def));
					else
						values.add(null);
				} else {
					int idx = idxDecoder.readInt();
					if (idx < 0 || idx >= dictionary.size())
						throw new ParseException("Dictionary index %s out of range [0,%s)", idx, dictionary.size());
					values.add(dictionary.get(idx));
				}
			}
		} catch (IOException e) {
			throw new ParseException(e);
		}
	}

	private static Object readValue(ParquetColumnReader reader, int type, boolean trimStrings) throws IOException {
		// List/map element columns: no per-path discriminator is threaded, so keep the legacy
		// "FIXED_LEN_BYTE_ARRAY == UUID" assumption (isUuidColumn=true) to preserve existing round trips.
		return readValue(reader, type, trimStrings, false, true, null);
	}

	// Package-private for focused unit testing of the external-read value-decode paths (INT96/DECIMAL/TIME/etc.).
	static Object readValue(ParquetColumnReader reader, int type, boolean trimStrings, boolean isRawByteArrayColumn, boolean isUuidColumn, ColumnLogical logical) throws IOException {
		reader.advance();
		if (reader.isNull())
			return null;
		// Native logical-type decode: when a column carries a DECIMAL/DATE/TIME/TIMESTAMP-micros
		// convertedType, decode to the matching value and surface a form the framework's coercion understands.
		// Read-side decode is always on; absent a logical convertedType the physical-type switch below applies.
		if (logical != null) {
			var nativeValue = readLogicalValue(reader, type, logical);
			if (nativeValue != NOT_LOGICAL)
				return nativeValue;
		}
		return switch (type) {
			case TYPE_BOOLEAN -> reader.readBoolean();
			case TYPE_INT32 -> reader.readInt32();
			case TYPE_INT64 -> reader.readInt64();
			// INT96: legacy 12-byte timestamp (Impala/Hive/older Spark).  Decode to an Instant and
			// surface its ISO-8601 string so the framework's temporal coercion reconstructs the target type.
			// Read-only — Juneau never writes INT96.
			case TYPE_INT96 -> reader.readInt96AsInstant().toString();
			case TYPE_FLOAT -> reader.readFloat();
			case TYPE_DOUBLE -> reader.readDouble();
			case TYPE_BYTE_ARRAY -> {
				// When the schema marks this column as a raw byte[] column
				// (TYPE_BYTE_ARRAY with no convertedType — see SchemaReadResult), surface the bytes
				// as a byte[] so the framework can hand them straight to the bean-property setter.
				// Otherwise read the bytes as UTF-8 for string / enum / date / duration / decimal
				// columns (which carry CONVERTED_UTF8 / CONVERTED_ENUM / CONVERTED_TIMESTAMP_MILLIS).
				if (isRawByteArrayColumn) {
					yield reader.readByteArray();
				}
				var s = reader.readByteArrayAsString();
				yield trimStrings ? s.trim() : s;
			}
			// TYPE_FIXED_LEN_BYTE_ARRAY is emitted by ParquetSchemaBuilder for UUID columns
			// (TYPE_FIXED_LEN_BYTE_ARRAY(16) / LOGICAL_TYPE_UUID).  Routing prefers the explicit
			// LogicalType discriminant when the writer emitted it (opt-in mode), and otherwise falls
			// back to the legacy "FLBA == UUID" physical-type assumption — both resolve to isUuidColumn
			// upstream (see readSchema).  Without the UUID conversion the parser would surface a raw
			// byte[16] into the row JsonMap and the framework's generic String/byte[]→UUID coercion
			// path can't reassemble it back to a UUID.
			case TYPE_FIXED_LEN_BYTE_ARRAY -> {
				var bytes = reader.readFixedLenByteArray(16);
				// A FLBA column with an explicit non-UUID logical type is surfaced as raw bytes rather than
				// misread as a UUID. Juneau's own writer never emits such a column today, so this is a
				// forward-compat guard for future FLBA logical types. // HTT
				yield isUuidColumn ? uuidFromFixedLenBytes(bytes) : bytes;
			}
			default -> {
				var s = reader.readByteArrayAsString();
				yield trimStrings ? s.trim() : s;
			}
		};
	}

	/** Sentinel returned by {@link #readLogicalValue} when the column is not a recognized native logical type. */
	private static final Object NOT_LOGICAL = new Object();

	/**
	 * Decodes a native logical-type value based on the column's {@code convertedType} and physical
	 * type.  Returns {@link #NOT_LOGICAL} if the convertedType is not one this decoder handles (so the caller
	 * falls back to the physical-type switch).  The reader has already been advanced and confirmed non-null.
	 *
	 * <ul>
	 * 	<li>DECIMAL (INT32/INT64) → {@link java.math.BigDecimal} with the schema scale.
	 * 	<li>DATE (INT32 days-since-epoch) → {@link java.time.LocalDate} ISO string.
	 * 	<li>TIME_MILLIS / TIME_MICROS → {@link java.time.LocalTime} ISO string.
	 * 	<li>TIMESTAMP_MICROS (INT64 micros-since-epoch) → {@link java.time.Instant} ISO string.
	 * </ul>
	 */
	// Package-private for focused unit testing of the native logical-type decode paths.
	static Object readLogicalValue(ParquetColumnReader reader, int type, ColumnLogical logical) throws IOException {
		int ct = logical.convertedType();
		switch (ct) {
			case CONVERTED_DECIMAL -> {
				// DECIMAL backed by INT32 or INT64: unscaled integer * 10^-scale.  BYTE_ARRAY/FLBA-backed
				// DECIMAL is left to the string path (not commonly emitted by Juneau).
				long unscaled;
				if (type == TYPE_INT32)
					unscaled = reader.readInt32();
				else if (type == TYPE_INT64)
					unscaled = reader.readInt64();
				else
					return NOT_LOGICAL;
				return java.math.BigDecimal.valueOf(unscaled, logical.scale());
			}
			case CONVERTED_DATE -> {
				if (type != TYPE_INT32)
					return NOT_LOGICAL;
				return java.time.LocalDate.ofEpochDay(reader.readInt32()).toString();
			}
			case CONVERTED_TIME_MILLIS -> {
				if (type != TYPE_INT32)
					return NOT_LOGICAL;
				return java.time.LocalTime.ofNanoOfDay(reader.readInt32() * 1_000_000L).toString();
			}
			case CONVERTED_TIME_MICROS -> {
				if (type != TYPE_INT64)
					return NOT_LOGICAL;
				return java.time.LocalTime.ofNanoOfDay(reader.readInt64() * 1_000L).toString();
			}
			case CONVERTED_TIMESTAMP_MICROS -> {
				if (type != TYPE_INT64)
					return NOT_LOGICAL;
				long micros = reader.readInt64();
				long secs = Math.floorDiv(micros, 1_000_000L);
				long microOfSec = Math.floorMod(micros, 1_000_000L);
				return java.time.Instant.ofEpochSecond(secs, microOfSec * 1_000L).toString();
			}
			default -> {
				return NOT_LOGICAL;
			}
		}
	}

	/**
	 * Reassembles a {@link UUID} from the 16-byte big-endian wire form written by
	 * {@code ParquetSerializerSession#toFixedLenByteArray(UUID)}.
	 *
	 * <p>
	 * Mirrors the serializer's write loop (most-significant 8 bytes then least-significant 8 bytes,
	 * both big-endian) so the round-trip is bit-exact.  Falls back to {@code new UUID(0L, 0L)} when
	 * the buffer is the wrong length — defensive guard for fuzzed input.
	 */
	// Package-private for focused unit testing of the null/wrong-length guard.
	static UUID uuidFromFixedLenBytesForTest(byte[] b) {
		return uuidFromFixedLenBytes(b);
	}

	private static UUID uuidFromFixedLenBytes(byte[] b) {
		if (b == null || b.length != 16)
			return new UUID(0L, 0L);
		long msb = 0L;
		long lsb = 0L;
		for (int i = 0; i < 8; i++)
			msb = (msb << 8) | (b[i] & 0xFFL);
		for (int i = 0; i < 8; i++)
			lsb = (lsb << 8) | (b[8 + i] & 0xFFL);
		return new UUID(msb, lsb);
	}

	private List<Object> reassembleRows(Map<String,List<Object>> columnData, int numRows, ClassMeta<?> elementType) throws ParseException {
		var result = new ArrayList<>(clampCapacity(numRows, effectiveMaxCount()));
		var listBeanColumns = groupListBeanColumns(columnData.keySet(), elementType);
		var nestedListGroups = groupNestedListColumns(columnData.keySet(), elementType, listBeanColumns.keySet());
		var nestedListColumnPaths = new HashSet<String>();
		nestedListGroups.values().forEach(nestedListColumnPaths::addAll);
		var mapColumns = groupMapColumns(columnData.keySet());
		for (int i = 0; i < numRows; i++) {
			var row = new JsonMap();
			for (var e : columnData.entrySet()) {
				var fullPath = e.getKey();
				var rowRelPath = rowRelativePath(fullPath);
				var listProp = listPropertyPath(rowRelPath);
				if (listBeanColumns.containsKey(listProp) || nestedListColumnPaths.contains(fullPath) || isMapKeyValueColumnPath(rowRelPath))
					continue;
				var values = e.getValue();
				var v = values.get(i);
				if (v instanceof GroupNull v2) {
					// Null intermediate group: set the prefix path (up to the null level) to null without
					// synthesizing the deeper map structure.
					var parts = rowRelPath.split("\\.");
					var lvl = Math.min(v2.defLevel(), parts.length - 1);
					var prefix = String.join(".", Arrays.copyOfRange(parts, 0, lvl + 1));
					if (isTrimStrings())
						prefix = prefix.trim();
					setByPath(row, prefix, null);
				} else {
					var path = isListColumnPath(fullPath) ? listProp : rowRelPath;
					if (isTrimStrings())
						path = path.trim();
					setByPath(row, path, v);
				}
			}
			for (var e : listBeanColumns.entrySet()) {
				var listProp = e.getKey();
				var columnsInGroup = e.getValue();
				var mergedList = mergeListBeanColumns(columnsInGroup, columnData, i);
				setByPath(row, listProp, mergedList);
			}
			for (var e : nestedListGroups.entrySet())
				setByPath(row, e.getKey(), assembleNestedList(e.getValue(), columnData, i));
			for (var e : mapColumns.entrySet()) {
				var mapProp = e.getKey();
				var columnsInGroup = e.getValue();
				// A null key list means the whole map is null (as opposed to empty).
				var mergedMap = isNullMapRow(columnsInGroup, columnData, i) ? null : mergeMapColumns(columnsInGroup, columnData, i);
				setByPath(row, mapProp, mergedMap);
			}
			replaceNullKeySentinel(row);
			// The marker column is only there when the row is a null element; it is never a property of the row.
			if (isNullTypedRow(row, elementType) || nn(row.remove(ParquetSchemaBuilder.NULL_ROW_COLUMN))) {
				result.add(null);
				continue;
			}
			pruneSiblingTypeColumns(row, elementType);
			if (elementType.isBean()) {
				collapseOptionalWrappers(row, elementType);
				readSwappedBeanProperties(row, elementType);
			}
			Object rowOrBean = elementType.isBean() ? convertToType(prepareMapForBean(row, elementType), elementType) : row;
			result.add(rowOrBean);
		}
		return result;
	}

	private static Map<String,List<ListColumnInfo>> groupListBeanColumns(Set<String> columnPaths, ClassMeta<?> elementType) {
		var groups = new LinkedHashMap<String,List<ListColumnInfo>>();
		if (!elementType.isBean())
			return groups;
		var bm = elementType.getBeanMeta();
		// A list whose elements hold a map is rebuilt by the nested-list assembly, which knows about the map columns.
		var listMapProps = new HashSet<String>();
		for (var fullPath : columnPaths) {
			if (ParquetSerializerSession.isListMapColumnPath(rowRelativePath(fullPath)))
				listMapProps.add(listPropertyPath(rowRelativePath(fullPath)));
		}
		for (var fullPath : columnPaths) {
			var rowRelPath = rowRelativePath(fullPath);
			var listProp = isListColumnPath(fullPath) ? listPropertyPath(rowRelPath) : null;
			if (listProp == null || listMapProps.contains(listProp))
				continue;
			var suffix = ".list.element.";
			var suffixStart = listProp.length() + suffix.length();
			var pMeta = rowRelPath.length() > suffixStart ? bm.getPropertyMeta(listProp) : null;
			var propClassMeta = pMeta != null ? (ClassMeta<?>) pMeta.getBeanInfo() : null;
			var elemType = propClassMeta != null && (propClassMeta.isCollection() || propClassMeta.isArray()) ? propClassMeta.getElementType() : null;
			if (elemType != null && elemType.isBean() && ! rowRelPath.substring(listProp.length() + 1).substring(LIST_ELEMENT.length()).contains(LIST_ELEMENT)) {
				var elementProp = rowRelPath.substring(suffixStart);
				groups.computeIfAbsent(listProp, k -> l()).add(new ListColumnInfo(fullPath, elementProp, elemType));
			}
		}
		return groups;
	}

	private static final String LIST_ELEMENT = "list.element";

	/**
	 * Groups the columns of list properties whose elements are structs nested in lists the legacy merge cannot handle.
	 *
	 * <p>
	 * That is a struct element of a list inside a list (for example <c>A[][]</c>), or a struct element whose own properties
	 * include a list.  The result maps the row-relative property path to the full paths of all of its columns.
	 * Lists of scalars, lists of <c>Optional</c> values and lists of structs handled by {@link #groupListBeanColumns} are left out.
	 */
	private static Map<String,List<String>> groupNestedListColumns(Set<String> columnPaths, ClassMeta<?> elementType, Set<String> legacyProps) {
		var byProp = new LinkedHashMap<String,List<String>>();
		for (var fullPath : columnPaths) {
			var isListMap = ParquetSerializerSession.isListMapColumnPath(rowRelativePath(fullPath));
			if (! isListColumnPath(fullPath) || (isMapKeyValueColumnPath(fullPath) && ! isListMap))
				continue;
			var prop = listPropertyPath(rowRelativePath(fullPath));
			if (! legacyProps.contains(prop))
				byProp.computeIfAbsent(prop, k -> l()).add(fullPath);
		}
		var result = new LinkedHashMap<String,List<String>>();
		for (var e : byProp.entrySet()) {
			var prop = e.getKey();
			var structSegments = new LinkedHashSet<String>();
			var hasStruct = false;
			for (var fullPath : e.getValue()) {
				var tail = structTail(rowRelativePath(fullPath).substring(prop.length() + 1));
				if (! tail.isEmpty()) {
					hasStruct = true;
					structSegments.add(tail.contains(".") ? tail.substring(0, tail.indexOf('.')) : tail);
				}
			}
			// With no type information, a lone "value" segment is an Optional wrapper, which the plain path already handles.
			var loneValueWrapper = ! resolvesToBean(elementType, prop) && structSegments.size() == 1 && structSegments.contains("value");
			if (hasStruct && ! isOptionalElement(elementType, prop, e.getValue().get(0)) && ! loneValueWrapper)
				result.put(prop, e.getValue());
		}
		return result;
	}

	/** Strips the leading <c>list.element</c> segments from a tail, returning the struct part that remains. */
	private static String structTail(String listTail) {
		var t = listTail;
		while (t.startsWith(LIST_ELEMENT)) {
			t = t.substring(LIST_ELEMENT.length());
			if (t.startsWith("."))
				t = t.substring(1);
		}
		return t;
	}

	private static ClassMeta<?> propertyType(ClassMeta<?> rowType, String prop) {
		if (rowType == null || ! rowType.isBean())
			return null;
		var type = rowType;
		for (var part : prop.split("\\.")) {
			if (type == null || ! type.isBean())
				return null;
			var pMeta = type.getBeanMeta().getPropertyMeta(part);
			if (pMeta == null)
				return null;
			type = (ClassMeta<?>) pMeta.getBeanInfo();
		}
		return type;
	}

	private static boolean resolvesToBean(ClassMeta<?> rowType, String prop) {
		var t = propertyType(rowType, prop);
		while (t != null && (t.isCollection() || t.isArray()))
			t = t.getElementType();
		return t != null && t.isBean();
	}

	private static boolean isOptionalElement(ClassMeta<?> rowType, String prop, String sampleColumn) {
		var t = propertyType(rowType, prop);
		var depth = 0;
		var rel = rowRelativePath(sampleColumn).substring(prop.length() + 1);
		while (rel.startsWith(LIST_ELEMENT)) {
			depth++;
			rel = rel.substring(LIST_ELEMENT.length());
			if (rel.startsWith("."))
				rel = rel.substring(1);
		}
		while (t != null && depth-- > 0 && (t.isCollection() || t.isArray()))
			t = t.getElementType();
		return t != null && t.isOptional();
	}

	/**
	 * Rebuilds the value of a list property from the columns of its elements.
	 *
	 * <p>
	 * Every column of the property holds the same list shape, with one leaf per element.  The shapes are walked together, and at each
	 * element the leaves are gathered into a struct keyed by property name.  A struct whose leaves are all null, inside
	 * a list nested in another list, reads back as null, since a null element and an all-null struct write the same levels.
	 */
	private Object assembleNestedList(List<String> columnPaths, Map<String,List<Object>> columnData, int rowIndex) throws ParseException {
		var cols = new LinkedHashMap<String,Object>();
		for (var fullPath : columnPaths) {
			var rel = rowRelativePath(fullPath);
			var prop = listPropertyPath(rel);
			cols.put(rel.substring(prop.length() + 1), columnData.get(fullPath).get(rowIndex));
		}
		// When the elements hold maps, a struct of null leaves is a null element even in a list that is not nested in another list.
		var hasListMap = columnPaths.stream().anyMatch(p -> ParquetSerializerSession.isListMapColumnPath(rowRelativePath(p)));
		return assembleListNode(cols, 0, hasListMap ? 1 : 2);
	}

	private Object assembleListNode(Map<String,Object> cols, int listLevels, int nullStructLevels) throws ParseException {
		if (cols.size() == 1 && cols.containsKey(""))
			return cols.get("");
		if (cols.containsKey("key_value.key"))
			return assembleListMap((List<?>)cols.get("key_value.key"), (List<?>)cols.get("key_value.value"));
		var first = cols.keySet().iterator().next();
		if (first.startsWith(LIST_ELEMENT)) {
			var lists = new LinkedHashMap<String,List<?>>();
			int size = -1;
			for (var e : cols.entrySet()) {
				if (e.getValue() == null)
					return null;
				if (! (e.getValue() instanceof List<?> list) || (size >= 0 && size != list.size()))
					throw new ParseException("Malformed Parquet list columns: shapes of '%s' differ", e.getKey());
				size = list.size();
				lists.put(e.getKey(), list);
			}
			var result = new ArrayList<>(size);
			for (int j = 0; j < size; j++) {
				var sub = new LinkedHashMap<String,Object>();
				for (var e : lists.entrySet()) {
					var rest = e.getKey().substring(LIST_ELEMENT.length());
					sub.put(rest.startsWith(".") ? rest.substring(1) : rest, e.getValue().get(j));
				}
				result.add(assembleListNode(sub, listLevels + 1, nullStructLevels));
			}
			return result;
		}
		var groups = new LinkedHashMap<String,Map<String,Object>>();
		for (var e : cols.entrySet()) {
			var tail = e.getKey();
			int dot = tail.indexOf('.');
			groups.computeIfAbsent(dot < 0 ? tail : tail.substring(0, dot), k -> new LinkedHashMap<>()).put(dot < 0 ? "" : tail.substring(dot + 1), e.getValue());
		}
		var struct = new JsonMap();
		for (var e : groups.entrySet())
			struct.put(e.getKey(), assembleListNode(e.getValue(), listLevels, nullStructLevels));
		return listLevels >= nullStructLevels && allNullStructLeaves(struct) ? null : struct;
	}

	/** Builds the map of one list element from the lists of its keys and values, or null when the element has no map. */
	@SuppressWarnings("java:S1168") // Null means the element has no map, which is different from an empty map.
	private Map<Object,Object> assembleListMap(List<?> keys, List<?> values) throws ParseException {
		if (keys == null)
			return null;
		if (values == null || values.size() != keys.size())
			throw new ParseException("Map key and value columns have different entry counts");
		var result = new LinkedHashMap<Object,Object>();
		for (var i = 0; i < keys.size(); i++) {
			var k = keys.get(i);
			result.put(ctx.nullKeyString.equals(String.valueOf(k)) ? null : k, values.get(i));
		}
		return result;
	}

	/** Returns true if every leaf of the struct is null; a map read from a list element (even an empty one) is a value, not a struct. */
	private static boolean allNullStructLeaves(Object obj) {
		if (obj == null)
			return true;
		return obj instanceof JsonMap obj2 && obj2.values().stream().allMatch(ParquetParserSession::allNullStructLeaves);
	}

	private record ListColumnInfo(String fullPath, String elementProp, ClassMeta<?> elementType) {}

	/**
	 * The columns of one map property.
	 *
	 * <p>
	 * A bean-valued map has no single value column.  Instead it has one column per value property, keyed here by
	 * the property path relative to the value.
	 */
	private static final class MapColumnInfo {
		String keyColumnPath;
		String valueColumnPath;
		String valueListColumnPath;
		final Map<String,String> valuePropColumnPaths = new LinkedHashMap<>();
	}

	private static Map<String,MapColumnInfo> groupMapColumns(Set<String> columnPaths) {
		var groups = new LinkedHashMap<String,MapColumnInfo>();
		for (var fullPath : columnPaths) {
			var rowRelPath = rowRelativePath(fullPath);
			if (!isMapKeyValueColumnPath(rowRelPath) || ParquetSerializerSession.isListMapColumnPath(rowRelPath))
				continue;
			var prop = mapPropertyPath(rowRelPath);
			var info = groups.computeIfAbsent(prop, k -> new MapColumnInfo());
			var valuePropMarker = ".key_value.value.";
			var markerIdx = rowRelPath.indexOf(valuePropMarker);
			if (rowRelPath.endsWith(".key_value.key"))
				info.keyColumnPath = fullPath;
			else if (rowRelPath.endsWith(".key_value.value"))
				info.valueColumnPath = fullPath;
			else if (isMapListValueColumnPath(rowRelPath))
				info.valueListColumnPath = fullPath;
			else if (markerIdx >= 0)
				info.valuePropColumnPaths.put(rowRelPath.substring(markerIdx + valuePropMarker.length()), fullPath);
		}
		return groups;
	}

	private static boolean isNullMapRow(MapColumnInfo info, Map<String,List<Object>> columnData, int rowIndex) {
		return info.valueListColumnPath != null && columnData.get(info.keyColumnPath).get(rowIndex) == null;
	}

	private Map<Object,Object> mergeMapColumns(MapColumnInfo info, Map<String,List<Object>> columnData, int rowIndex) throws ParseException {
		var keyList = (List<?>) columnData.get(info.keyColumnPath).get(rowIndex);
		if (info.valueListColumnPath != null) {
			var valueList = (List<?>) columnData.get(info.valueListColumnPath).get(rowIndex);
			if (valueList == null || valueList.size() != keyList.size())
				throw new ParseException("Map key and value columns have different entry counts");
			var mapResult = m();
			int entryIdx = 0;
			for (var k : keyList)
				mapResult.put(ctx.nullKeyString.equals(String.valueOf(k)) ? null : k, valueList.get(entryIdx++));
			return mapResult;
		}
		if (keyList.isEmpty())
			return m();
		var result = m();
		if (info.valueColumnPath != null) {
			var valueList = (List<?>) columnData.get(info.valueColumnPath).get(rowIndex);
			var valueIter = valueList.iterator();
			for (var k : keyList) {
				var v = valueIter.next();
				Object key = ctx.nullKeyString.equals(String.valueOf(k)) ? null : k;
				result.put(key, v);
			}
			return result;
		}
		// Bean-valued map: rebuild each value from its property columns.  A value whose properties are all null
		// is read back as null (a null bean and an all-null bean are not distinguishable in this layout).
		int idx = 0;
		for (var k : keyList) {
			var valueMap = new JsonMap();
			var allNull = true;
			for (var pe : info.valuePropColumnPaths.entrySet()) {
				var v = ((List<?>) columnData.get(pe.getValue()).get(rowIndex)).get(idx);
				if (nn(v))
					allNull = false;
				setByPath(valueMap, pe.getKey(), v);
			}
			Object key = ctx.nullKeyString.equals(String.valueOf(k)) ? null : k;
			result.put(key, allNull ? null : valueMap);
			idx++;
		}
		return result;
	}

	private List<Object> mergeListBeanColumns(List<ListColumnInfo> columnsInGroup, Map<String,List<Object>> columnData,
		int rowIndex) throws ParseException {
		var elemType = columnsInGroup.get(0).elementType();
		var firstList = (List<?>) columnData.get(columnsInGroup.get(0).fullPath()).get(rowIndex);
		int listSize = firstList.size();
		var result = new ArrayList<>(listSize);
		for (int j = 0; j < listSize; j++) {
			var elemMap = new JsonMap();
			for (var col : columnsInGroup) {
				var rowList = (List<?>) columnData.get(col.fullPath()).get(rowIndex);
				elemMap.put(col.elementProp(), rowList.get(j));
			}
			// A null element and a bean whose properties are all null write the same levels, so both read back as null.
			if (allNullLeaves(elemMap)) {
				result.add(null);
				continue;
			}
			result.add(convertToType(prepareMapForBean(elemMap, elemType), elemType));
		}
		return result;
	}

	/**
	 * Replaces keys equal to {@link ParquetParser#nullKeyString} (default <js>"&lt;NULL&gt;"</js>)
	 * with actual <jk>null</jk> in maps. Enables round-trip of maps with null keys in flat (column-per-key) format.
	 */
	private void replaceNullKeySentinel(Object obj) {
		if (obj == null)
			return;
		if (obj instanceof Map<?,?> obj2) {
			if (obj2.containsKey(ctx.nullKeyString)) {
				var val = obj2.get(ctx.nullKeyString);
				((Map<Object,Object>)obj2).remove(ctx.nullKeyString);
				((Map<Object,Object>)obj2).put(null, val);
			}
			for (var v : obj2.values())
				replaceNullKeySentinel(v);
		} else if (obj instanceof List<?> obj2) {
			for (var e : obj2)
				replaceNullKeySentinel(e);
		}
	}

	/** Collapses Parquet optional-group {value: X} wrappers so MarshallingSession receives unwrapped values for Optional properties. */
	private void collapseOptionalWrappers(Map<?,?> row, ClassMeta<?> elementType) {
		var bm = elementType.getBeanMeta();
		boolean hasOptional = bm.getProperties().values().stream().anyMatch(p -> p.getBeanInfo() != null && (p.getBeanInfo().isOptional() || isOptionalValuedMap((ClassMeta<?>)p.getBeanInfo())));
		if (!hasOptional)
			return;
		for (var pMeta : bm.getProperties().values()) {
			var name = pMeta.getName();
			var val = row.get(name);
			var propType = (ClassMeta<?>) pMeta.getBeanInfo();
			if (val == null)
				continue;
			if (propType.isOptional() && val instanceof Map<?,?> val2) {
				var elemType = propType.getElementType();
				boolean absent = isAbsentOptionalMap(val2, elemType);
				// Detect absent inner Optional: all-null map, empty map, or nested {value:{all-null}} structure.
				// Use null so MarshallingSession's null→Optional<Optional<X>> conversion produces Optional.of(Optional.empty()).
				if (absent) {
					((Map<String,Object>)row).put(name, null);
				} else {
					var inner = val2.get("value");
					var collapsed = collapseOptionalValue(inner, elemType);
					((Map<String,Object>)row).put(name, collapsed);
				}
			} else if (isOptionalValuedMap(propType) && val instanceof Map<?,?> val2) {
				var valueType = propType.getValueType();
				for (var entry : ((Map<Object,Object>)val2).entrySet())
					entry.setValue(collapseOptionalValue(entry.getValue(), valueType));
			} else if (propType.isBean() && val instanceof Map<?,?> val2)
				collapseOptionalWrappers(val2, propType);
		}
	}

	private static boolean isOptionalValuedMap(ClassMeta<?> type) {
		return type.isMap() && nn(type.getValueType()) && type.getValueType().isOptional();
	}

	/**
	 * Reads a property whose class swaps to a bean (a group of columns) as the swapped bean, so the conversion that follows can reverse the swap.
	 *
	 * <p>
	 * Nested bean properties are walked too.  Properties swapped to a scalar are left alone; they are plain column values.
	 */
	private void readSwappedBeanProperties(Map<?,?> row, ClassMeta<?> beanType) throws ParseException {
		for (var pMeta : beanType.getBeanMeta().getProperties().values()) {
			var name = pMeta.getName();
			var val = row.get(name);
			if (! (val instanceof Map<?,?> val2))
				continue;
			var propType = (ClassMeta<?>) pMeta.getBeanInfo();
			var swap = propType.getSwap(this);
			if (nn(swap) && swap.getSwapClassMeta(this).isBean())
				((Map<String,Object>)row).put(name, convertToType(prepareMapForBean(val2, swap.getSwapClassMeta(this)), swap.getSwapClassMeta(this)));
			else if (propType.isBean())
				readSwappedBeanProperties(val2, propType);
		}
	}

	/**
	 * Returns true if the map represents an absent Optional value that should be treated as null,
	 * allowing MarshallingSession's null→Optional<Optional<X>> conversion to produce Optional.of(Optional.empty()).
	 *
	 * <p>Absent patterns:
	 * <ul>
	 *   <li>Empty map {}
	 *   <li>Map whose values are all null (e.g. {value: null})
	 *   <li>Map {value: M} where M is itself absent (recursively): handles Optional<Optional<X>>
	 *   <li>Map {value: M} where M has all null leaves (bean group for absent inner type)
	 * </ul>
	 */
	private boolean isAbsentOptionalMap(Map<?,?> m, ClassMeta<?> elemType) {
		if (m.values().stream().allMatch(v -> v == null))
			return true;
		var inner = m.get("value");
		if (inner instanceof Map<?,?> inner2) {
			if (elemType.isOptional())
				return isAbsentOptionalMap(inner2, elemType.getElementType());
			// For bean (non-Optional) inner type: check if all nested leaf values are null (absent bean group)
			return allNullLeaves(inner2);
		}
		return false;
	}

	/** Returns true if all leaf values in the nested map structure are null. */
	private boolean allNullLeaves(Object obj) {
		if (obj == null)
			return true;
		if (!(obj instanceof Map<?,?> obj2))
			return false;
		return obj2.values().stream().allMatch(this::allNullLeaves);
	}

	/** Recursively unwraps {value: X} when target is Optional; collapses nested beans. */
	private Object collapseOptionalValue(Object val, ClassMeta<?> targetType) {
		if (targetType.isOptional() && val instanceof Map<?,?> val2) {
			if (isAbsentOptionalMap(val2, targetType))
				return null;  // Let MarshallingSession convert null to Optional.of(Optional.empty())
			return collapseOptionalValue(val2.get("value"), targetType.getElementType());
		}
		if (targetType.isBean() && val instanceof Map<?,?> val2) {
			collapseOptionalWrappers(val2, targetType);
			return val2;
		}
		return val;
	}

	private static void setByPath(Map<String,Object> target, String path, Object value) throws ParseException {
		var parts = path.split("\\.");
		if (parts.length == 1) {
			target.put(path, value);
			return;
		}
		Object current = target;
		for (int i = 0; i < parts.length - 1; i++) {
			var key = parts[i];
			var currentMap = (Map<?,?>) current;
			current = ((Map<String,Object>)currentMap).computeIfAbsent(key, k -> new JsonMap());
		}
		((Map<String,Object>)current).put(parts[parts.length - 1], value);
	}

	/** Returns true when a row of a typed file has a null type column and nothing else, which is how a null element is stored. */
	private boolean isNullTypedRow(Map<String,Object> row, ClassMeta<?> elementType) {
		if (elementType.getBeanRegistry() == null)
			return false;
		var typeProperty = getBeanTypePropertyName(elementType);
		return row.containsKey(typeProperty) && row.values().stream().allMatch(Objects::isNull);
	}

	/**
	 * Drops the null columns a row inherits from sibling bean types when its type column names a concrete bean.
	 *
	 * <p>
	 * Rows of different bean types share one schema, so a row of one type carries null columns belonging to the others.
	 */
	private void pruneSiblingTypeColumns(Map<String,Object> row, ClassMeta<?> elementType) {
		var registry = elementType.getBeanRegistry();
		if (registry == null)
			return;
		var typeProperty = getBeanTypePropertyName(elementType);
		if (! (row.get(typeProperty) instanceof String typeName))
			return;
		var actual = registry.getClassMeta(typeName);
		if (actual == null || ! actual.isBean())
			return;
		var beanMeta = actual.getBeanMeta();
		row.entrySet().removeIf(e -> e.getValue() == null && ! e.getKey().equals(typeProperty) && beanMeta.getPropertyMeta(e.getKey()) == null);
	}

	/** Wraps Map in JsonMap when target expects JsonMap (e.g. bean with constructor A(JsonMap)). */
	private Object prepareMapForBean(Object value, ClassMeta<?> type) throws ParseException {
		if (value == null)
			return value;
		value = decodeBinary(value, type);
		if (value instanceof JsonMap)
			return value;
		if (value instanceof Map<?,?> value2 && !type.isMap())
			return new JsonMap(value2);
		return value;
	}

	/**
	 * Reverses the configured binary text form of every <c>byte[]</c> found in a parsed value, following the target type.
	 *
	 * <p>
	 * A <c>byte[]</c> written at any binary format other than the default is a text column, and the generic conversion
	 * to <c>byte[]</c> would take the characters as the bytes.  The walk covers bean properties, collection and array
	 * elements and map values, and changes the parsed containers in place.  Without a binary swap it returns the value as is.
	 */
	@SuppressWarnings("unchecked")
	private Object decodeBinary(Object value, ClassMeta<?> type) throws ParseException {
		if (value == null)
			return value;
		if (type.isByteArray()) {
			var swap = type.getSwap(this);
			return value instanceof String && nn(swap) ? unswap(swap, value, type) : value;
		}
		if (type.isOptional()) {
			var elementType = type.getElementType();
			// The column of an Optional<byte[]> holds the text form as raw bytes, so the text is read back from them first.
			var swap = elementType.isByteArray() ? elementType.getSwap(this) : null;
			if (value instanceof byte[] raw && nn(swap))
				return decodeBinary(new String(raw, StandardCharsets.UTF_8), elementType);
			return decodeBinary(value, elementType);
		}
		if (type.isBean() && value instanceof Map<?,?> map) {
			var bm = type.getBeanMeta();
			for (var e : ((Map<String,Object>)map).entrySet()) {
				var pm = bm.getPropertyMeta(e.getKey());
				if (nn(pm))
					e.setValue(decodeBinary(e.getValue(), (ClassMeta<?>)pm.getBeanInfo()));
			}
		} else if ((type.isCollection() || type.isArray()) && value instanceof List<?> list) {
			var elementType = type.getElementType();
			for (int i = 0; i < list.size(); i++)
				((List<Object>)list).set(i, decodeBinary(list.get(i), elementType));
		} else if (type.isMap() && value instanceof Map<?,?> map) {
			var valueType = type.getValueType();
			for (var e : ((Map<Object,Object>)map).entrySet())
				e.setValue(decodeBinary(e.getValue(), valueType));
		}
		return value;
	}

	/** Unwraps ValueHolder map {value: X} to X when target is scalar; else converts via MarshallingSession. */
	@SuppressWarnings("java:S3358") // The shape test reads clearest as one chained conditional.
	private Object unwrapValueHolder(Object row, ClassMeta<?> targetType) throws ParseException {
		if (!(row instanceof Map<?,?> row2))
			return convertToType(row, targetType);
		// Unwrap {value: X} when target is scalar (or Object) - allow maps with extra keys (e.g. _type)
		if (row2.containsKey("value") && (targetType.isObject()
			|| (!targetType.isMap() && !targetType.isCollection() && !targetType.isArray()))) {
			var v = row2.get("value");
			if (targetType.isObject())
				return v;
			return convertToType(prepareMapForBean(v, targetType), targetType);
		}
		// A Map, collection or array element is always written inside a single-column {value: X} wrapper row.
		if (row2.size() == 1 && row2.containsKey("value") && (targetType.isMap() || targetType.isCollection() || targetType.isArray())) {
			var v = row2.get("value");
			if (v == null)
				return null;
			// An array may also arrive as a single value, such as a byte[] or its swapped string form.
			if (targetType.isMap() ? v instanceof Map<?,?> : targetType.isArray() ? ! (v instanceof Map<?,?>) : v instanceof Collection<?>)
				return convertToType(prepareMapForBean(v, targetType), targetType);
		}
		return convertToType(prepareMapForBean(row, targetType), targetType);
	}

	private Object toArray(List<Object> values, ClassMeta<?> componentType) throws ParseException {
		var ct = componentType.inner();
		var arr = Array.newInstance(ct, values.size());
		for (int i = 0; i < values.size(); i++)
			Array.set(arr, i, convertToType(values.get(i), componentType));
		return arr;
	}

	private Object toCollection(List<Object> values, ClassMeta<?> collectionType) throws ParseException {
		var elemType = collectionType.getElementType();
		Collection<Object> result;
		try {
			result = collectionType.canCreateNewInstance() ? (Collection<Object>)collectionType.newInstance() : null;
		} catch (@SuppressWarnings("unused") Exception ignored) {
			result = null;
		}
		if (result == null)
			result = l();
		for (var v : values)
			result.add((Object)convertToType(v, elemType));
		return result;
	}
}

