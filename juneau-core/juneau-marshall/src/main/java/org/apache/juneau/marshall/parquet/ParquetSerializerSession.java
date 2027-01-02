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
import static org.apache.juneau.marshall.parquet.ParquetSchemaElement.*;

import java.io.*;
import java.lang.reflect.*;
import java.nio.charset.*;
import java.time.*;
import java.time.temporal.*;
import java.util.*;

import org.apache.juneau.commons.bean.*;
import org.apache.juneau.marshall.*;
import org.apache.juneau.marshall.annotated.*;
import org.apache.juneau.marshall.serializer.*;
import org.apache.juneau.marshall.stream.*;

/**
 * Session for {@link ParquetSerializer}.
 */
@SuppressWarnings({
	"java:S107", // Recursive list flattening requires path/index/def/rep context; refactor would obscure
	"java:S110", // Deep chain comes from the Serializer/OutputStreamSerializerSession session base classes
	"java:S1192", // Duplicated "value" is ValueHolder/Optional schema key; constant would obscure
	"java:S3776", // collectBeans/flattenListValuesImpl/writeValue branch on many value shapes (Map, List, array, Optional, swaps, logical types)
	"java:S6541", // Brain Method: Parquet bean collection and list flattening are inherently branchy
	"java:S9391", // Row/column loops stay imperative because their bodies call methods that throw checked SerializeException/IOException
	"resource" // Output streams managed by calling code
})
public class ParquetSerializerSession extends OutputStreamSerializerSession implements RecordWritable, ArrayRecordWritable, BinaryAnnotatable {

	private static final byte[] MAGIC = "PAR1".getBytes(StandardCharsets.UTF_8);

	/**
	 * Builder for serializer sessions.
	 */
	public static class Builder extends OutputStreamSerializerSession.Builder<Builder> {

		private final ParquetSerializer ctx;

		protected Builder(ParquetSerializer ctx) {
			super(reqnn("ctx", ctx));
			this.ctx = ctx;
		}

		@Override
		public ParquetSerializerSession build() {
			return new ParquetSerializerSession(this);
		}
	}

	/**
	 * Creates a new session builder.
	 *
	 * @param ctx The serializer context.
	 * 	<br>Cannot be <jk>null</jk>.
	 * @return A new builder.
	 */
	public static Builder create(ParquetSerializer ctx) {
		return new Builder(reqnn("ctx", ctx));
	}

	private final ParquetSerializer ctx;
	private BinaryTracer tracer;      // null when tracing is off.
	private int traceRowGroup;        // Row group being written, for the trace labels.
	private int tracePage;            // Page within the current column chunk, for the trace labels.

	protected ParquetSerializerSession(Builder builder) {
		super(builder);
		ctx = builder.ctx;
	}

	/**
	 * Serializes the specified object and reports what each byte range of the output means.
	 *
	 * <p>
	 * Parquet is columnar and compressed, so the trace follows its structure rather than individual values: the
	 * opening magic, then for each row group and column chunk a page header (Thrift compact) and its page data (opaque),
	 * then the Thrift file metadata, the footer length and the closing magic.  The schema and row group summary are
	 * carried in the detail text of the file metadata segment.
	 *
	 * <p>
	 * The bytes are identical to those written by {@link #write(Object, Object)}.
	 *
	 * @param o The object to serialize.
	 * @return The bytes together with their segments.  Never <jk>null</jk>.
	 * @throws SerializeException If a problem occurred trying to convert the output.
	 */
	@Override /* BinaryAnnotatable */
	public AnnotatedBinary annotate(Object o) throws SerializeException {
		var segments = new ArrayList<BinarySegment>();
		var baos = new ByteArrayOutputStream();
		tracer = new BinaryTracer(segments::add);
		try {
			write(o, baos);
		} catch (IOException e) {
			throw new SerializeException(this, e);
		} finally {
			tracer.finish();
			tracer = null;
		}
		return new AnnotatedBinary("parquet", baos.toByteArray(), segments);
	}

	/**
	 * Opens a whole-value push generator targeting Parquet output, bound to this live session.
	 * {@link RecordWriter#write(Object) write(Object)} delegates to
	 * {@link SerializerSession#write(Object, Object)}.
	 *
	 * @param output The output.
	 * @return A new {@link RecordWriter}.
	 * @throws IOException If a problem occurred opening the underlying output.
	 */
	@Override /* RecordWritable */
	public RecordWriter writeRecords(Object output) throws IOException {
		return RecordAdapter.writer(this, output);
	}

	/**
	 * Buffered array-element {@link RecordWriter} for Parquet, bound to this live session.  Buffers
	 * each {@code write(...)} and emits the whole list on {@code close()}.
	 *
	 * @param output The output.
	 * @return A new {@link RecordWriter}.
	 * @throws IOException If a problem occurred opening the underlying output.
	 */
	@Override /* ArrayRecordWritable */
	public RecordWriter writeArrayRecords(Object output) throws IOException {
		return RecordAdapter.arrayWriter(this, output);
	}

	/**
	 * The Parquet record writer is buffered/{@link RecordAdapter}-backed, not O(1) streaming.
	 *
	 * @return Always <jk>false</jk>.
	 */
	@Override /* RecordWritable */
	public boolean isRecordStreaming() { return false; }

	/**
	 * The Parquet array-record writer is buffered/{@link RecordAdapter}-backed, not O(1) streaming.
	 *
	 * @return Always <jk>false</jk>.
	 */
	@Override /* ArrayRecordWritable */
	public boolean isArrayRecordStreaming() { return false; }

	@Override /* OutputStreamSerializerSession */
	public boolean hasNativeBytes() {
		// Parquet's column writer has no native byte-array primitive type — it stores byte[] as a raw
		// BYTE_ARRAY column (at BinaryFormat.NOT_SET) or as a UTF-8 string column
		// (at any other BinaryFormat, after the BinarySwap fires and emits the configured text wire form).
		return false;
	}

	@Override
	protected void doWrite(SerializerPipe pipe, Object o) throws IOException, SerializeException {
		var out = nn(tracer) ? tracer.wrap(pipe.getOutputStream()) : pipe.getOutputStream();
		rowTypes.clear();
		typeColumn = null;
		nullRows = false;
		var rows = collectBeans(o);
		if (rows.isEmpty()) {
			writeEmptyFile(out);
			return;
		}
		// A leading null element is written as an empty wrapper row; take the schema from the first real row instead,
		// so that the bean rows that follow keep their columns.
		Object first = rows.get(0);
		for (Object r : rows) {
			if (! isNullPlaceholder(r)) {
				first = r;
				break;
			}
		}
		List<ParquetSchemaElement> schema;
		// collectBeans() always returns rows whose first element is a BeanMap (bean / collection / array /
		// single-value roots, all BeanMap-wrapped) or a Map (string-keyed and non-string-keyed map roots),
		// so those are the only two cases.
		if (! rowTypes.isEmpty()) {
			// Rows that carry a bean type name share one schema: the type column plus the union of the columns of every row type.
			var types = new ArrayList<ClassMeta<?>>();
			var samples = new ArrayList<Object>();
			var seen = new HashSet<Class<?>>();
			for (var r : rows) {
				if (isNullPlaceholder(r))
					continue;
				var bean = ((BeanMap<?>)r).getBean();
				if (seen.add(bean.getClass())) {
					types.add(getClassMetaForObject(bean));
					samples.add(r);
				}
			}
			schema = new ParquetSchemaBuilder(ctx.getMarshallingContext(), ctx.writeDatesAsTimestamp, ctx.cycleHandling, ctx.maxRecursionDepth, ctx.nativeLogicalTypes).session(this).buildUnionSchema(typeColumn, types, samples);
			// A null element has no bean type, so a marker column tells it apart from a row whose columns are all null.
			nullRows = rows.stream().anyMatch(ParquetSerializerSession::isNullPlaceholder);
			if (nullRows)
				schema = ParquetSchemaBuilder.withNullRowColumn(schema);
		} else if (first instanceof BeanMap<?> first2) {
			var elementType = getClassMetaForObject(first2.getBean());
			// For collection root: use element type for flat row schema (root.name, root.age).
			// Each collection element becomes one Parquet row. Avoids list column format issues.
			schema = new ParquetSchemaBuilder(ctx.getMarshallingContext(), ctx.writeDatesAsTimestamp, ctx.cycleHandling, ctx.maxRecursionDepth, ctx.nativeLogicalTypes).session(this).buildSchema(elementType, first);
			// A null element leaves every bean column null, so a marker column tells it apart from a bean whose properties are all null.
			nullRows = ! (first2.getBean() instanceof ValueHolder) && rows.stream().anyMatch(ParquetSerializerSession::isNullPlaceholder);
			if (nullRows)
				schema = ParquetSchemaBuilder.withNullRowColumn(schema);
		} else {
			var mapFirst = (Map<?,?>) first;
			if (!(((Map<?,?>) o).keySet().iterator().next() instanceof String)) {
				schema = new ParquetSchemaBuilder(ctx.getMarshallingContext(), ctx.writeDatesAsTimestamp, ctx.cycleHandling, ctx.maxRecursionDepth, ctx.nativeLogicalTypes).session(this)
					.buildSchemaForKeyValuePairs(firstNonNull(rows, "key"), firstNonNull(rows, "value"));
			} else {
				schema = new ParquetSchemaBuilder(ctx.getMarshallingContext(), ctx.writeDatesAsTimestamp, ctx.cycleHandling, ctx.maxRecursionDepth, ctx.nativeLogicalTypes).session(this).buildSchemaFromMap(mapFirst);
			}
		}
		var leafColumns = ParquetSchemaBuilder.getLeafColumns(schema);
		mapListProps = mapListProperties(leafColumns);
		writeMagic(out, BinaryKind.HEADER, "opening magic");
		long dataStart = 4;
		var rowGroups = new ArrayList<RowGroupMeta>();
		long fileOffset = dataStart;
		// Multi-row-group write (round-trip): split rows into batches of rowsPerRowGroup and emit one
		// row group per batch.  Defaults keep the historical single-row-group output (the cap is huge), but a
		// small rowGroupSize produces multiple groups for interop/round-trip coverage.
		int rowsPerRowGroup = rowsPerRowGroup(leafColumns.size());
		for (int start = 0; start < rows.size(); start += rowsPerRowGroup) {
			var batch = rows.subList(start, Math.min(start + rowsPerRowGroup, rows.size()));
			long groupStart = fileOffset;
			var columnChunks = new ArrayList<ColumnChunkMeta>();
			traceRowGroup = rowGroups.size();
			for (var col : leafColumns) {
				tracePage = 0;
				var chunk = writeColumnChunk(out, batch, col, fileOffset);
				columnChunks.add(chunk);
				fileOffset += chunk.totalCompressedSize;
			}
			long totalByteSize = 0;
			long totalCompressedSize = 0;
			for (var c : columnChunks) {
				totalByteSize += c.totalUncompressedSize;
				totalCompressedSize += c.totalCompressedSize;
			}
			rowGroups.add(new RowGroupMeta(columnChunks, totalByteSize, batch.size(), groupStart, totalCompressedSize));
		}
		writeFooter(out, schema, rows.size(), rowGroups);
	}

	/** Returns the first non-null value of the named entry across the key/value rows, so a leading null does not hide the column type. */
	private static Object firstNonNull(List<?> rows, String name) {
		for (var row : rows) {
			var v = ((Map<?,?>) row).get(name);
			if (v != null)
				return v;
		}
		return null;
	}

	/**
	 * Rows per row group, derived from the {@code rowGroupSize} byte budget via a coarse per-row estimate.
	 *
	 * <p>
	 * Real writers flush a group once its accumulated byte size crosses the budget; Juneau's column-oriented
	 * writer materializes whole columns at once, so we instead translate the byte budget into a row count
	 * using a nominal {@code BYTES_PER_ROW_ESTIMATE} per leaf column.  With the default 128&nbsp;MB budget this
	 * yields an effectively unbounded count (single group, unchanged output); a small {@code rowGroupSize}
	 * (e.g. set in a test) produces several groups.
	 */
	private int rowsPerRowGroup(int leafColumnCount) {
		long perRow = (long) Math.max(1, leafColumnCount) * BYTES_PER_ROW_ESTIMATE;
		long n = Math.max(1, ctx.rowGroupSize / perRow);
		return (int) Math.min(n, Integer.MAX_VALUE);
	}

	private static final int BYTES_PER_ROW_ESTIMATE = 32;

	private void writeEmptyFile(OutputStream out) throws IOException {
		writeMagic(out, BinaryKind.HEADER, "opening magic");
		var schema = List.of(
			new ParquetSchemaElement("root", null, null, null, 0, null, null, null, null, null));
		writeFooter(out, schema, 0L, List.of());
	}

	private void writeMagic(OutputStream out, BinaryKind kind, String what) throws IOException {
		if (tracer == null) {
			out.write(MAGIC);
			return;
		}
		var start = tracer.begin();
		out.write(MAGIC);
		tracer.end(start, kind, what, "\"PAR1\"");
	}

	/** Writes the Thrift file metadata, the footer length and the closing magic. */
	private void writeFooter(OutputStream out, List<ParquetSchemaElement> schema, long numRows, List<RowGroupMeta> rowGroups) throws IOException {
		var footerBytes = writeFileMetaData(schema, numRows, rowGroups);
		if (tracer == null) {
			out.write(footerBytes);
			writeLe4(out, footerBytes.length);
			out.write(MAGIC);
			return;
		}
		tracer.label(BinaryRole.STRUCTURE, "FileMetaData");
		var start = tracer.begin();
		out.write(footerBytes);
		tracer.end(start, BinaryKind.FOOTER, describeFooter(schema, numRows, rowGroups), null);
		start = tracer.begin();
		writeLe4(out, footerBytes.length);
		tracer.end(start, BinaryKind.LENGTH, "footer length " + footerBytes.length, null);
		writeMagic(out, BinaryKind.FOOTER, "closing magic");
	}

	/** Summarises the schema and the row groups for the detail text of the file metadata segment. */
	private String describeFooter(List<ParquetSchemaElement> schema, long numRows, List<RowGroupMeta> rowGroups) {
		var sb = new StringBuilder("thrift FileMetaData: ").append(numRows).append(" rows, ").append(schema.size()).append(" schema elements, ")
			.append(rowGroups.size()).append(" row groups, codec ").append(ctx.compressionCodec.name()).append("; schema [");
		var first = true;
		for (var e : ParquetSchemaBuilder.getLeafColumns(schema)) {
			sb.append(first ? "" : ", ").append(e.path).append(':').append(typeName(e.type));
			first = false;
		}
		sb.append(']');
		for (var i = 0; i < rowGroups.size(); i++) {
			var rg = rowGroups.get(i);
			sb.append("; row group ").append(i).append(": ").append(rg.numRows).append(" rows, ").append(rg.columns.size()).append(" column chunks, ")
				.append(rg.totalByteSize).append(" bytes uncompressed, ").append(rg.totalCompressedSize).append(" stored, at ").append(rg.fileOffset);
		}
		return sb.toString();
	}

	private static String typeName(int type) {
		return switch (type) {
			case TYPE_BOOLEAN -> "BOOLEAN";
			case TYPE_INT32 -> "INT32";
			case TYPE_INT64 -> "INT64";
			case TYPE_INT96 -> "INT96";
			case TYPE_FLOAT -> "FLOAT";
			case TYPE_DOUBLE -> "DOUBLE";
			case TYPE_BYTE_ARRAY -> "BYTE_ARRAY";
			case TYPE_FIXED_LEN_BYTE_ARRAY -> "FIXED_LEN_BYTE_ARRAY";
			default -> "type " + type;
		};
	}

	/**
	 * Writes one data page: its Thrift page header and its (possibly compressed) data.
	 *
	 * <p>
	 * The columns are assembled into a file here, so this is the one place that knows where each page lands;
	 * the tracer counts the bytes written through the wrapped stream.
	 */
	private void writePage(OutputStream out, String column, byte[] pageHeader, byte[] data, int numValues, int uncompressedSize) throws IOException {
		if (tracer == null) {
			out.write(pageHeader);
			out.write(data);
			return;
		}
		var where = "row group " + traceRowGroup + " page " + tracePage++;
		tracer.label(BinaryRole.VALUE, column);
		var start = tracer.begin();
		out.write(pageHeader);
		tracer.end(start, BinaryKind.HEADER, "thrift page header: " + where + ", DATA_PAGE, " + numValues + " values, " + uncompressedSize + " bytes (" + data.length + " stored)", null);
		if (data.length > 0) {
			tracer.label(BinaryRole.VALUE, column);
			start = tracer.begin();
			out.write(data);
			tracer.end(start, BinaryKind.BINARY, "page data: " + where + ", " + ctx.compressionCodec.name() + ", PLAIN values, RLE levels", BinaryTracer.bytes(data));
		}
	}

	private static void writeLe4(OutputStream out, int v) throws IOException {
		out.write(v & 0xFF);
		out.write((v >> 8) & 0xFF);
		out.write((v >> 16) & 0xFF);
		out.write((v >> 24) & 0xFF);
	}

	private List<?> collectBeans(Object o) throws SerializeException {
		if (o == null)
			return List.of();
		// Unwrap Optional at root so we serialize the inner value, not Optional as a bean
		if (o instanceof Optional<?> o2) {
			var inner = o2.orElse(null);
			if (inner == null)
				return List.of();
			return collectBeans(inner);
		}
		// addRootType must not hide the root's real shape (map, collection or array).
		var sType = getClassMetaForObject(o);
		if (sType.isMap()) {
			var m = (Map<?,?>) o;
			if (m.isEmpty())
				return List.of();
			var firstKey = m.keySet().iterator().next();
			if (firstKey instanceof String || firstKey == null) {
				// Apply POJO swaps to map values so types like A (with swap to JsonMap) use their swapped schema/encoding.
				// Replace null keys with the null-key sentinel so they survive as a named column in the schema.
				var swappedMap = m();
				for (var e : m.entrySet()) {
					var key = e.getKey() == null ? ctx.nullKeyString : trim(e.getKey());
					var val = e.getValue();
					if (val != null)
						val = applySwap(val, getClassMetaForObject(val));
					swappedMap.put(key, val);
				}
				return List.of(swappedMap);
			}
			var result = new ArrayList<Map<String,Object>>(m.size());
			for (var e : m.entrySet()) {
				var row = new LinkedHashMap<String,Object>();
				row.put("key", e.getKey());
				row.put("value", e.getValue());
				result.add(row);
			}
			return result;
		}
		if (sType.isCollection() || sType.isArray()) {
			Collection<?> list = sType.isArray() ? toList(sType.inner(), o) : (Collection<?>)o;
			if (cn(list).startsWith("java.util.ImmutableCollections"))
				list = new ArrayList<>(list);
			var result = new ArrayList<BeanMap<?>>(list.size());
			Class<?> rowClass = null;
			for (var e : list) {
				if (e == null) {
					result.add(toBeanMap(createWrapperBean(null)));
					continue;
				}
				var swapped = applySwap(e, getClassMetaForObject(e));
				var swappedType = getClassMetaForObject(swapped);
				var origType = getClassMetaForObject(e);
				Object toUse;
				if (swappedType.isBean())
					toUse = swapped;
				else if (origType.isBean() && !ParquetSchemaBuilder.isScalarForm(swappedType))
					toUse = e;
				else
					toUse = swapped;
				var useType = getClassMetaForObject(toUse);
				var rowTypeName = useType.isBean() && ! (toUse instanceof ValueHolder) ? getBeanTypeName(this, sType.getElementType(), useType, null) : null;
				if (useType.isBean() && ! (toUse instanceof ValueHolder)) {
					// Every row shares the first row's schema, so rows of another bean class would silently lose their own columns,
					// unless each row names its own type.
					if (rowTypeName == null && rowClass != null && rowClass != useType.inner())
						throw new SerializeException("Parquet rows must all be of the same bean type, but found %s and %s", rowClass.getName(), useType.inner().getName());
					rowClass = useType.inner();
				}
				if (useType.isBean()) {
					var row = toBeanMap(toUse);
					if (nn(rowTypeName))
						nameRowType(row, rowTypeName, useType);
					result.add(row);
				} else
					result.add(toBeanMap(createWrapperBean(toUse)));
			}
			return result;
		}
		if (sType.isStreamable()) {
			return collectBeans(toListFromStreamable(o, sType));
		}
		var swapped = applySwap(o, sType);
		var aType = getClassMetaForObject(swapped);
		if (aType.isBean()) {
			var row = toBeanMap(swapped);
			var rowTypeName = getBeanTypeName(this, getExpectedRootType(o), aType, null);
			if (nn(rowTypeName))
				nameRowType(row, rowTypeName, aType);
			return List.of(row);
		}
		return List.of(toBeanMap(createWrapperBean(swapped)));
	}

	/** Records the bean type name to write in the type column of a row.  The column is named as the row's own type names it. */
	private void nameRowType(BeanMap<?> row, String typeName, ClassMeta<?> rowType) throws SerializeException {
		var column = getBeanTypePropertyName(rowType);
		if (nn(typeColumn) && ! eq(typeColumn, column))
			throw new SerializeException("Parquet rows must name their bean type in one column, but '%s' uses '%s' and the other rows use '%s'", rowType.inner().getName(), column, typeColumn);
		typeColumn = column;
		rowTypes.put(row, typeName);
	}

	/** Simple bean for wrapping non-bean values (Map is not convertible to BeanMap). */
	@SuppressWarnings({
		"java:S1104" // Public field required for Parquet schema
	})
	public static class ValueHolder {
		/** The wrapped value. */
		public Object value;
	}

	private static boolean isNullPlaceholder(Object row) {
		return row instanceof BeanMap<?> bm && bm.getBean() instanceof ValueHolder h && h.value == null;
	}

	private static Object createWrapperBean(Object value) throws SerializeException {
		var h = new ValueHolder();
		h.value = value;
		return h;
	}

	private Object applySwap(Object value, ClassMeta<?> type) throws SerializeException {
		var swap = type.getSwap(this);
		if (nn(swap))
			return swap(swap, value);
		return value;
	}

	/**
	 * Applies any class-level swap registered via {@link org.apache.juneau.marshall.swap.spi.DefaultSwaps}
	 * (or context-registered swaps) to a leaf value just before it is written to a Parquet column.
	 *
	 * <p>
	 * Necessary because bean-property values pass through {@link BeanMap#get(Object)}, which only
	 * applies the per-property {@code readTransform} installed by
	 * {@code MarshalledPropertyPostProcessor}.  At {@code NOT_SET} / unconfigured formats no
	 * per-property swap is installed for {@code Class<?>} (and other types whose default swap lives
	 * in {@code DefaultSwaps}); without this hook the raw value would fall through to
	 * {@link String#valueOf(Object)} and produce wires like {@code "class java.lang.String"}.
	 *
	 * <p>
	 * Mirrors the {@code aType.getSwap(session)} layer applied by every other serializer
	 * ({@link org.apache.juneau.marshall.json.JsonSerializerSession},
	 * {@link org.apache.juneau.marshall.msgpack.MsgPackSerializerSession}, etc.) in their {@code
	 * writeAnything} dispatcher.  No-op for values whose runtime type has no registered swap.
	 */
	private Object applyDefaultSwap(Object value) throws SerializeException {
		if (value == null)
			return null;
		var cm = getClassMetaForObject(value);
		var swap = cm.getSwap(this);
		if (nn(swap))
			return swap(swap, value);
		return value;
	}

	private ColumnChunkMeta writeColumnChunk(OutputStream out, List<?> rows, ParquetSchemaElement col, long chunkStart) throws IOException, SerializeException {
		var path = rowRelativePath(col.path);
		if (isMapListValuePath(path))
			return writeMapListColumnChunk(out, rows, col, path, true, chunkStart);
		if (path.endsWith(".key_value.key") && mapListProps.contains(mapPropertyPath(path)))
			return writeMapListColumnChunk(out, rows, col, path, false, chunkStart);
		if (isListMapColumnPath(path))
			return writeListMapColumnChunk(out, rows, col, path, chunkStart);
		if (path.contains(".list.element"))
			return writeListColumnChunk(out, rows, col, path, chunkStart);
		if (isMapKeyValueColumnPath(path) || isMapValueSubColumn(path))
			return writeMapColumnChunk(out, rows, col, path, chunkStart);
		// Definition-level handling for non-list/non-map columns.
		// A leaf nested under N OPTIONAL groups needs a max def level of N so the reader can tell
		// a null intermediate group apart from a present group with a null leaf.  Single-segment columns
		// (maxDef==1) use the original 1-bit scheme unchanged.
		int maxDef = path.split("\\.").length;
		int numRows = rows.size();

		// Multi-page write (round-trip): split the column's rows into page batches of rowsPerPage.
		// Defaults keep a single page (huge cap); a small pageSize produces several data pages in one chunk,
		// which the page-loop reader concatenates.
		int rowsPerPage = rowsPerPage();
		var pathParts = List.of(col.path.split("\\."));
		long totalUncompressed = 0;
		long totalStored = 0;
		int firstHeaderSize = 0;
		boolean firstPage = true;
		for (int start = 0; start < numRows; start += rowsPerPage) {
			var pageRows = rows.subList(start, Math.min(start + rowsPerPage, numRows));
			byte[] pageData = encodeColumnPage(pageRows, col, path, maxDef);
			int uncompressedSize = pageData.length;
			byte[] compressedData = ctx.compressionCodec.compress(pageData);
			int compressedSize = compressedData.length;
			var pageHeader = ParquetColumnWriter.createPageHeader(pageRows.size(), uncompressedSize, compressedSize);
			writePage(out, col.path, pageHeader, compressedData, pageRows.size(), uncompressedSize);
			totalUncompressed += uncompressedSize;
			totalStored += compressedSize + (long) pageHeader.length;
			if (firstPage) {
				firstHeaderSize = pageHeader.length;
				firstPage = false;
			}
		}
		return new ColumnChunkMeta(col.path, pathParts, col.type, numRows, totalUncompressed, totalStored, chunkStart, firstHeaderSize);
	}

	private int rowsPerPage() {
		long n = Math.max(1, ctx.pageSize / BYTES_PER_ROW_ESTIMATE);
		return (int) Math.min(n, Integer.MAX_VALUE);
	}

	/** Encodes one data page (def levels + PLAIN values) for a batch of rows of a non-list/non-map column. */
	private byte[] encodeColumnPage(List<?> rows, ParquetSchemaElement col, String path, int maxDef) throws IOException, SerializeException {
		var writer = new ParquetColumnWriter(col);
		byte[] defLevelBytes;
		if (maxDef >= 2) {
			var defLevels = new RleBitPackingEncoder(defRepBitWidth(maxDef));
			for (var row : rows) {
				var dv = computeDefValue(row, path, maxDef);
				defLevels.writeInt(dv.def());
				if (dv.def() == maxDef)
					writeValue(writer, col, dv.value());
			}
			defLevelBytes = defLevels.toByteArrayWithLength();
		} else {
			var values = extractColumnValues(rows, path);
			// Root key_value format uses root.key/root.value - convert keys to stored strings (ISO8601, etc.)
			boolean isRootKeyColumn = "root.key".equals(col.path);
			if (isRootKeyColumn) {
				var converted = new ArrayList<>(values.size());
				for (var val : values) {
					converted.add(val == null ? null : mapKeyToStoredString(unwrapOptional(val)));
				}
				values = converted;
			}
			var defLevels = new RleBitPackingEncoder(1);
			for (var i = 0; i < values.size(); i++) {
				var v = unwrapOptional(values.get(i));
				defLevels.writeInt(v == null ? 0 : 1);
				if (v != null)
					writeValue(writer, col, v);
			}
			defLevelBytes = defLevels.toByteArrayWithLength();
		}
		byte[] valueBytes = writer.finalizePage();
		byte[] pageData = new byte[defLevelBytes.length + valueBytes.length];
		System.arraycopy(defLevelBytes, 0, pageData, 0, defLevelBytes.length);
		System.arraycopy(valueBytes, 0, pageData, defLevelBytes.length, valueBytes.length);
		return pageData;
	}

	private record DefValue(int def, Object value) {}

	/**
	 * Walks {@code path} from {@code row}, returning the definition level (count of leading present OPTIONAL
	 * nodes) and the leaf value.  Used by multi-level OPTIONAL columns: {@code def == maxDef} means
	 * the leaf is present; {@code def == maxDef-1} means the deepest group is present but the leaf is null;
	 * {@code def < maxDef-1} means an intermediate group is null at level {@code def}.
	 */
	private DefValue computeDefValue(Object row, String path, int maxDef) throws SerializeException {
		var parts = path.split("\\.");
		var seen = Collections.newSetFromMap(new IdentityHashMap<Object,Boolean>());
		seen.add(row);
		// Map-root rows (string-keyed single row or key/value pair rows) are plain Maps, not BeanMaps.
		if (row instanceof BeanMap<?> row2)
			seen.add(row2.getBean());
		Object current = row;
		int def = 0;
		for (var i = 0; i < parts.length; i++) {
			var part = parts[i];
			if (current instanceof Optional<?> current2)
				current = current2.orElse(null);
			else if (current instanceof BeanMap<?> current2)
				current = current2.get(part);
			else if (current instanceof Map<?,?> current2)
				current = current2.get(part);
			else
				current = toBeanMap(current).get(part);
			if (current != null && seen.contains(current))
				current = handleCycle(path);
			if (current == null)
				return new DefValue(def, null);
			seen.add(current);
			def = i + 1;
		}
		return new DefValue(maxDef, unwrapOptional(current));
	}

	/** Returns true if path is a map key_value leaf (e.g. f9.key_value.key or f9.key_value.value). */
	private static boolean isMapKeyValueColumnPath(String path) {
		return path.endsWith(".key_value.key") || path.endsWith(".key_value.value");
	}

	/**
	 * Returns true if path is a column of a bean-valued map's value (e.g. f9.key_value.value.name).
	 *
	 * <p>
	 * Bean values of a map property are stored as one column per bean property, sharing the repetition of the
	 * map's key column.
	 */
	private static boolean isMapValueSubColumn(String path) {
		return path.contains(".key_value.value.") && !path.contains(".list.element");
	}

	/** For map key_value path like "f9.key_value.key", returns the map property name ("f9"). */
	private static String mapPropertyPath(String mapKeyValuePath) {
		return mapKeyValuePath.substring(0, mapKeyValuePath.indexOf(".key_value."));
	}

	/** Path relative to the row (bean) for extraction. All schema leaf paths start with "root.". */
	private static String rowRelativePath(String fullPath) {
		return fullPath.substring("root.".length());
	}

	private static int listDepth(String path) {
		int depth = 0;
		for (int idx = 0; (idx = path.indexOf(".list.element", idx)) >= 0; idx += 13)
			depth++;
		return depth;
	}

	private static int maxDefLevelForListPath(String path) {
		return 3 * listDepth(path);
	}

	private static int defRepBitWidth(int maxLevel) {
		return 32 - Integer.numberOfLeadingZeros(maxLevel);
	}

	private ColumnChunkMeta writeListColumnChunk(OutputStream out, List<?> rows, ParquetSchemaElement col, String path, long chunkStart) throws IOException, SerializeException {
		var flattened = extractFlattenedListValues(rows, path);
		int maxDef = maxDefLevelForListPath(path);
		int maxRep = listDepth(path);
		int defBitWidth = defRepBitWidth(maxDef);
		int repBitWidth = defRepBitWidth(maxRep);
		var defLevels = new RleBitPackingEncoder(defBitWidth);
		var repLevels = new RleBitPackingEncoder(repBitWidth);
		var writer = new ParquetColumnWriter(col);
		for (var e : flattened) {
			repLevels.writeInt(e.repLevel);
			defLevels.writeInt(e.defLevel);
			var v = unwrapOptional(e.value);
			if (e.defLevel >= maxDef)
				writeValue(writer, col, v);
		}
		byte[] valueBytes = writer.finalizePage();
		byte[] defLevelBytes = defLevels.toByteArrayWithLength();
		byte[] repLevelBytes = repLevels.toByteArrayWithLength();
		byte[] pageData = new byte[repLevelBytes.length + defLevelBytes.length + valueBytes.length];
		int off = 0;
		System.arraycopy(repLevelBytes, 0, pageData, off, repLevelBytes.length);
		off += repLevelBytes.length;
		System.arraycopy(defLevelBytes, 0, pageData, off, defLevelBytes.length);
		off += defLevelBytes.length;
		System.arraycopy(valueBytes, 0, pageData, off, valueBytes.length);
		int uncompressedSize = pageData.length;
		byte[] compressedData = ctx.compressionCodec.compress(pageData);
		int compressedSize = compressedData.length;
		var pageHeader = ParquetColumnWriter.createPageHeader(flattened.size(), uncompressedSize, compressedSize);
		int headerSize = pageHeader.length;
		writePage(out, col.path, pageHeader, compressedData, flattened.size(), uncompressedSize);
		var pathParts = List.of(col.path.split("\\."));
		return new ColumnChunkMeta(col.path, pathParts, col.type, flattened.size(), uncompressedSize, compressedSize + (long) headerSize, chunkStart, headerSize);
	}

	private ColumnChunkMeta writeMapColumnChunk(OutputStream out, List<?> rows, ParquetSchemaElement col, String path, long chunkStart) throws IOException, SerializeException {
		boolean isKeyColumn = path.endsWith(".key_value.key");
		var flattened = extractFlattenedMapValues(rows, path, isKeyColumn);
		int defBitWidth = defRepBitWidth(MAP_MAX_DEF);
		int repBitWidth = defRepBitWidth(MAP_MAX_REP);
		var defLevels = new RleBitPackingEncoder(defBitWidth);
		var repLevels = new RleBitPackingEncoder(repBitWidth);
		var writer = new ParquetColumnWriter(col);
		for (var e : flattened) {
			repLevels.writeInt(e.repLevel);
			defLevels.writeInt(e.defLevel);
			var v = unwrapOptional(e.value);
			if (e.defLevel >= MAP_MAX_DEF)
				writeValue(writer, col, v);
		}
		byte[] valueBytes = writer.finalizePage();
		byte[] defLevelBytes = defLevels.toByteArrayWithLength();
		byte[] repLevelBytes = repLevels.toByteArrayWithLength();
		byte[] pageData = new byte[repLevelBytes.length + defLevelBytes.length + valueBytes.length];
		int off = 0;
		System.arraycopy(repLevelBytes, 0, pageData, off, repLevelBytes.length);
		off += repLevelBytes.length;
		System.arraycopy(defLevelBytes, 0, pageData, off, defLevelBytes.length);
		off += defLevelBytes.length;
		System.arraycopy(valueBytes, 0, pageData, off, valueBytes.length);
		int uncompressedSize = pageData.length;
		byte[] compressedData = ctx.compressionCodec.compress(pageData);
		int compressedSize = compressedData.length;
		var pageHeader = ParquetColumnWriter.createPageHeader(flattened.size(), uncompressedSize, compressedSize);
		int headerSize = pageHeader.length;
		writePage(out, col.path, pageHeader, compressedData, flattened.size(), uncompressedSize);
		var pathParts = List.of(col.path.split("\\."));
		return new ColumnChunkMeta(col.path, pathParts, col.type, flattened.size(), uncompressedSize, compressedSize + (long) headerSize, chunkStart, headerSize);
	}

	private record FlattenedEntry(Object value, int defLevel, int repLevel) {}

	// A map property whose values are lists uses two repetition levels: 1 for the map entries and 2 for the
	// list elements.  Definition levels: 0=map null, 1=map empty, 2=entry with null list, 3=entry with empty
	// list, 4=null element, 5=element present.  The key column shares levels 0..2 and repetition level 1.
	private static final int MAP_LIST_VALUE_MAX_DEF = 5;
	private static final int MAP_LIST_VALUE_MAX_REP = 2;
	private static final int MAP_LIST_KEY_MAX_DEF = 2;
	private static final int MAP_LIST_KEY_MAX_REP = 1;

	/** Names of the map properties (row-relative) whose values are lists; see {@link #writeMapListColumnChunk}. */
	private Set<String> mapListProps = Set.of();
	private String typeColumn;
	private boolean nullRows;
	private final Map<Object,String> rowTypes = new IdentityHashMap<>();

	private static boolean isMapListValuePath(String path) {
		return path.endsWith(".key_value.value.list.element");
	}

	private static Set<String> mapListProperties(List<ParquetSchemaElement> leafColumns) {
		var result = new HashSet<String>();
		for (var col : leafColumns) {
			var path = rowRelativePath(col.path);
			if (isMapListValuePath(path))
				result.add(mapPropertyPath(path));
		}
		return result;
	}

	// A map held by a list element (a list of maps, or a list of beans with a map property) uses two repetition levels:
	// 1 for the list elements and 2 for the map entries.  The definition levels follow the schema, where every group on the
	// path adds one level: with L property groups above the list and N property groups between the element and the map
	// (N is 0 when the element is the map itself), a null group above the list is its index (0..L-1), then L=list empty,
	// L+1=element null, L+2+j=null property j of the element (the last one is the map), L+2+N=map empty,
	// L+3+N=entry present (key column) or entry with a null value, L+4+N=entry with a value.
	private static final int LIST_MAP_MAX_REP = 2;

	/**
	 * Returns true if the row-relative path is a key or value column of a map held by a list element.
	 *
	 * <p>
	 * Only one list level and one map level are supported, and the map must come after the list
	 * (for example <c>items.list.element.tags.key_value.key</c> or <c>maps.list.element.key_value.value</c>).
	 *
	 * @param path The row-relative column path.
	 * @return <jk>true</jk> if the column belongs to a map inside a list element.
	 */
	static boolean isListMapColumnPath(String path) {
		if (! (path.endsWith(".key_value.key") || path.endsWith(".key_value.value")))
			return false;
		var listIdx = path.indexOf(".list.element");
		var mapIdx = path.indexOf(".key_value.");
		return listIdx >= 0 && listDepth(path) == 1 && mapIdx == path.lastIndexOf(".key_value.");
	}

	/**
	 * Returns the maximum definition level of the key column of a map held by a list element (one more for the value column).
	 *
	 * <p>
	 * Every group and the leaf-side <c>key_value</c> group on the path adds one level, so the level is the number of path segments minus one.
	 *
	 * @param path The row-relative path of a key or value column, as accepted by {@link #isListMapColumnPath(String)}.
	 * @return The key column's maximum definition level.
	 */
	static int listMapKeyMaxDef(String path) {
		return path.split("\\.").length - 1;
	}

	/**
	 * Returns the number of property groups above the list of a column accepted by {@link #isListMapColumnPath(String)}.
	 *
	 * @param path The row-relative path of a key or value column.
	 * @return The number of property groups above the list.
	 */
	static int listMapPrefixLength(String path) {
		return path.substring(0, path.indexOf(".list.element")).split("\\.").length;
	}

	private ColumnChunkMeta writeListMapColumnChunk(OutputStream out, List<?> rows, ParquetSchemaElement col, String path, long chunkStart) throws IOException, SerializeException {
		var valueColumn = path.endsWith(".key_value.value");
		var listIdx = path.indexOf(".list.element");
		var listProp = path.substring(0, listIdx).split("\\.");
		var mapIdx = path.indexOf(".key_value.");
		var elementProps = path.substring(listIdx + ".list.element".length(), mapIdx);
		var elementPath = elementProps.isEmpty() ? new String[0] : elementProps.substring(1).split("\\.");
		var listDef = listProp.length;
		var entryDef = listMapKeyMaxDef(path);
		var mapDef = entryDef - 1;
		var flattened = new ArrayList<FlattenedEntry>();
		for (var row : rows) {
			var list = stepPath(row, listProp);
			var elements = list == null ? List.of() : toList(list);
			if (list == null) {
				flattened.add(new FlattenedEntry(null, firstNullStep(row, listProp), 0));
			} else if (elements.isEmpty()) {
				flattened.add(new FlattenedEntry(null, listDef, 0));
			} else {
				var elementIdx = 0;
				for (var element : elements) {
					var elementRep = elementIdx++ == 0 ? 0 : 1;
					var unwrapped = unwrapOptional(element);
					if (unwrapped == null) {
						flattened.add(new FlattenedEntry(null, listDef + 1, elementRep));
						continue;
					}
					var map = (Map<?,?>)stepPath(unwrapped, elementPath);
					if (map == null) {
						flattened.add(new FlattenedEntry(null, listDef + 2 + firstNullStep(unwrapped, elementPath), elementRep));
					} else if (map.isEmpty()) {
						flattened.add(new FlattenedEntry(null, mapDef, elementRep));
					} else {
						var entryIdx = 0;
						for (var e : map.entrySet()) {
							var entryRep = entryIdx++ == 0 ? elementRep : 2;
							if (! valueColumn) {
								flattened.add(new FlattenedEntry(mapKeyToStoredString(e.getKey()), entryDef, entryRep));
							} else {
								var v = unwrapOptional(e.getValue());
								flattened.add(new FlattenedEntry(v, v == null ? entryDef : entryDef + 1, entryRep));
							}
						}
					}
				}
			}
		}
		return writeLeveledColumnChunk(out, col, flattened, valueColumn ? entryDef + 1 : entryDef, LIST_MAP_MAX_REP, chunkStart);
	}

	/** Returns the index of the first property in {@code parts} whose value is null; the caller has already found that {@link #stepPath} yields null. */
	private int firstNullStep(Object start, String[] parts) throws SerializeException {
		var i = 0;
		var current = unwrapOptional(toBeanMap(start).get(parts[0]));
		while (current != null)
			current = unwrapOptional(toBeanMap(current).get(parts[++i]));
		return i;
	}

	/** Follows the property names in {@code parts} from {@code start}, returning null as soon as a value on the way is null. */
	private Object stepPath(Object start, String[] parts) throws SerializeException {
		Object current = start;
		for (var i = 0; i < parts.length; i++) {
			if (current == null)
				return null;
			current = toBeanMap(current).get(parts[i]);
		}
		return unwrapOptional(current);
	}

	private ColumnChunkMeta writeMapListColumnChunk(OutputStream out, List<?> rows, ParquetSchemaElement col, String path, boolean valueColumn, long chunkStart) throws IOException, SerializeException {
		var mapProp = mapPropertyPath(path);
		var flattened = new ArrayList<FlattenedEntry>();
		for (var row : rows) {
			var map = (Map<?,?>) getValueByPath(row, mapProp);
			if (map == null) {
				flattened.add(new FlattenedEntry(null, 0, 0));
			} else if (map.isEmpty()) {
				flattened.add(new FlattenedEntry(null, 1, 0));
			} else {
				int entryIdx = 0;
				for (var e : map.entrySet()) {
					int entryRep = entryIdx == 0 ? 0 : 1;
					entryIdx++;
					if (valueColumn)
						addMapListValueEntries(flattened, unwrapOptional(e.getValue()), entryRep);
					else
						flattened.add(new FlattenedEntry(mapKeyToStoredString(e.getKey()), 2, entryRep));
				}
			}
		}
		return writeLeveledColumnChunk(out, col, flattened, valueColumn ? MAP_LIST_VALUE_MAX_DEF : MAP_LIST_KEY_MAX_DEF, valueColumn ? MAP_LIST_VALUE_MAX_REP : MAP_LIST_KEY_MAX_REP, chunkStart);
	}

	/** Adds the flattened entries for one map entry whose value is a list (def level 2 = null list, 3 = empty list, 4/5 = null/non-null element). */
	private static void addMapListValueEntries(List<FlattenedEntry> flattened, Object value, int entryRep) {
		if (value == null) {
			flattened.add(new FlattenedEntry(null, 2, entryRep));
			return;
		}
		var list = toList(value);
		if (list.isEmpty()) {
			flattened.add(new FlattenedEntry(null, 3, entryRep));
			return;
		}
		int elemIdx = 0;
		for (var item : list) {
			var val = unwrapOptional(item);
			flattened.add(new FlattenedEntry(val, val == null ? 4 : 5, elemIdx == 0 ? entryRep : 2));
			elemIdx++;
		}
	}

	/** Returns the non-null collection or array as a list (boxing primitive arrays); any other value becomes a singleton list. */
	private static List<?> toList(Object o) {
		if (o instanceof Collection<?> o2)
			return o2 instanceof List<?> o3 ? o3 : new ArrayList<>(o2);
		if (o instanceof Object[] o2)
			return Arrays.asList(o2);
		if (o.getClass().isArray()) {
			int len = Array.getLength(o);
			var al = new ArrayList<>(len);
			for (int i = 0; i < len; i++)
				al.add(Array.get(o, i));
			return al;
		}
		return Collections.singletonList(o);
	}

	/** Writes a single-page repeated column chunk from already-flattened (value, definition level, repetition level) entries. */
	private ColumnChunkMeta writeLeveledColumnChunk(OutputStream out, ParquetSchemaElement col, List<FlattenedEntry> flattened, int maxDef, int maxRep, long chunkStart) throws IOException, SerializeException {
		var defLevels = new RleBitPackingEncoder(defRepBitWidth(maxDef));
		var repLevels = new RleBitPackingEncoder(defRepBitWidth(maxRep));
		var writer = new ParquetColumnWriter(col);
		for (var e : flattened) {
			repLevels.writeInt(e.repLevel);
			defLevels.writeInt(e.defLevel);
			if (e.defLevel >= maxDef)
				writeValue(writer, col, e.value);
		}
		byte[] valueBytes = writer.finalizePage();
		byte[] defLevelBytes = defLevels.toByteArrayWithLength();
		byte[] repLevelBytes = repLevels.toByteArrayWithLength();
		byte[] pageData = new byte[repLevelBytes.length + defLevelBytes.length + valueBytes.length];
		System.arraycopy(repLevelBytes, 0, pageData, 0, repLevelBytes.length);
		System.arraycopy(defLevelBytes, 0, pageData, repLevelBytes.length, defLevelBytes.length);
		System.arraycopy(valueBytes, 0, pageData, repLevelBytes.length + defLevelBytes.length, valueBytes.length);
		int uncompressedSize = pageData.length;
		byte[] compressedData = ctx.compressionCodec.compress(pageData);
		int compressedSize = compressedData.length;
		var pageHeader = ParquetColumnWriter.createPageHeader(flattened.size(), uncompressedSize, compressedSize);
		out.write(pageHeader);
		out.write(compressedData);
		var pathParts = List.of(col.path.split("\\."));
		return new ColumnChunkMeta(col.path, pathParts, col.type, flattened.size(), uncompressedSize, compressedSize + (long) pageHeader.length, chunkStart, pageHeader.length);
	}

	/** Converts a map key to the string stored in Parquet (UTF8). Handles null, Date, Enum like other formats. */
	private Object mapKeyToStoredString(Object key) throws SerializeException {
		if (key == null)
			return ctx.nullKeyString;
		if (key instanceof Date key2) {
			var cm = getClassMetaForObject(key2);
			return writeDate(key2, cm);
		}
		if (key instanceof Calendar) {
			var cm = getClassMetaForObject(key);
			return writeCalendar(key, cm);
		}
		if (key instanceof TemporalAccessor key2) {
			var cm = getClassMetaForObject(key2);
			return writeTemporal(key2, cm);
		}
		if (key instanceof Enum<?> key2)
			return ctx.getMarshallingContext().getEnumFormat().format(key2);
		return trim(String.valueOf(generalize(key, getClassMetaForObject(key))));
	}

	private List<FlattenedEntry> extractFlattenedListValues(List<?> rows, String path) throws SerializeException {
		var result = new ArrayList<FlattenedEntry>();
		int maxDef = maxDefLevelForListPath(path);
		int depth = listDepth(path);
		for (var row : rows) {
			var seen = Collections.newSetFromMap(new IdentityHashMap<Object,Boolean>());
			flattenListValues(row, path, 0, true, 0, depth, maxDef, result, seen);
		}
		return result;
	}

	private static final int MAP_MAX_DEF = 2;
	private static final int MAP_MAX_REP = 1;

	private List<FlattenedEntry> extractFlattenedMapValues(List<?> rows, String path, boolean isKeyColumn) throws SerializeException {
		var result = new ArrayList<FlattenedEntry>();
		var mapProp = mapPropertyPath(path);
		// Bean-valued maps: the column holds one property of each value (e.g. "name" for f9.key_value.value.name).
		var subPath = isMapValueSubColumn(path) ? path.substring(path.indexOf(".key_value.value.") + ".key_value.value.".length()) : null;
		for (var row : rows) {
			var map = getMapAtPath(row, mapProp);
			// A null or empty map still takes one level entry (definition level 0) so the row keeps its slot in the column.
			if (map.isEmpty())
				result.add(new FlattenedEntry(null, 0, 0));
			else {
				int idx = 0;
				for (var e : map.entrySet()) {
					int rep = idx == 0 ? 0 : MAP_MAX_REP;
					Object val = isKeyColumn ? e.getKey() : e.getValue();
					if (nn(subPath)) {
						// Each Optional layer maps to one "value" segment in the schema path; peel both together.
						var sub = subPath;
						while (val instanceof Optional<?> val2) {
							val = val2.orElse(null);
							sub = stripValueSegment(sub);
						}
						if (nn(val) && ! sub.isEmpty())
							val = getValueByPath(val, sub);
					}
					val = unwrapOptional(val);
					if (isKeyColumn)
						val = mapKeyToStoredString(val);
					int def = val != null ? MAP_MAX_DEF : 1;
					result.add(new FlattenedEntry(val, def, rep));
					idx++;
				}
			}
		}
		return result;
	}

	private static String stripValueSegment(String sub) {
		if (sub.equals("value"))
			return "";
		return sub.startsWith("value.") ? sub.substring(6) : sub;
	}

	private Map<?,?> getMapAtPath(Object row, String mapProp) throws SerializeException {
		var obj = getValueByPath(row, mapProp);
		if (obj == null)
			return Collections.emptyMap();
		return (Map<?,?>) obj;
	}

	private void flattenListValues(Object obj, String path, int partIndex, boolean firstInRow, int currentRep, int listDepth, int maxDef, List<FlattenedEntry> out, Set<Object> seen) throws SerializeException {
		if (obj != null && seen.contains(obj)) {
			if (throwOnCycle())
				throw cycleException(path);
			out.add(new FlattenedEntry(null, Math.max(0, maxDef - 1), currentRep));
			return;
		}
		if (obj != null)
			seen.add(obj);
		try {
			flattenListValuesImpl(obj, path, partIndex, firstInRow, currentRep, listDepth, maxDef, out, seen);
		} finally {
			if (obj != null)
				seen.remove(obj);
		}
	}

	private void flattenListValuesImpl(Object obj, String path, int partIndex, boolean firstInRow, int currentRep, int listDepth, int maxDef, List<FlattenedEntry> out, Set<Object> seen) throws SerializeException {
		var parts = path.split("\\.");
		if (partIndex >= parts.length) {
			var val = unwrapOptional(obj);
			out.add(new FlattenedEntry(val, val != null ? maxDef : Math.max(0, maxDef - 1), currentRep));
			return;
		}
		if (partIndex + 1 < parts.length && "list".equals(parts[partIndex]) && "element".equals(parts[partIndex + 1])) {
			Collection<?> list = null;
			if (obj != null) {
			if (obj instanceof Collection<?> obj2)
				list = obj2;
			else if (obj instanceof Object[] obj2) {
				list = Arrays.asList(obj2);
			} else if (obj.getClass().isArray()) {
				// Primitive arrays (boolean[], int[], char[], etc.) — box each element
				int len = Array.getLength(obj);
				var al = new ArrayList<>(len);
				for (int ai = 0; ai < len; ai++)
					al.add(Array.get(obj, ai));
				list = al;
			} else
				list = Collections.singletonList(obj);
			}
		// Count how many "list" segments have appeared up to and including partIndex.
		// This gives the true nesting depth regardless of non-list path segments (e.g. "value" for Optional).
		int listDepthHere = 0;
		// Only a "list" segment directly followed by "element" is a list level; a bean property can itself be named "list".
		for (int di = 0; di <= partIndex; di++)
			if ("list".equals(parts[di]) && di + 1 < parts.length && "element".equals(parts[di + 1]))
				listDepthHere++;
		// def levels for null/empty: 2*(depth-1) and 2*(depth-1)+1, so depth=1 → 0,1; depth=2 → 2,3.
		int nullDef  = 2 * (listDepthHere - 1);
		int emptyDef = 2 * (listDepthHere - 1) + 1;
		if (list == null) {
			out.add(new FlattenedEntry(null, nullDef, firstInRow ? 0 : currentRep));
			return;
		}
		if (list.isEmpty()) {
			out.add(new FlattenedEntry(null, emptyDef, firstInRow ? 0 : currentRep));
			return;
		}
		int level = partIndex / 2 + 1;
		// Use currentRep for the first-element rep level so nested lists carry the correct rep from their parent.
		int repLevel = firstInRow ? 0 : currentRep;
			int idx = 0;
			for (var item : list) {
				int r = idx == 0 ? repLevel : level;
				var val = unwrapOptional(item);
				int def = val == null ? Math.max(0, maxDef - 1) : maxDef;
				if (partIndex + 2 >= parts.length) {
					out.add(new FlattenedEntry(val, def, r));
				} else {
					flattenListValues(item, path, partIndex + 2, firstInRow, r, listDepth, maxDef, out, seen);
				}
				firstInRow = false;
				idx++;
			}
			return;
		}
		Object next = obj;
		if (next != null) {
			if (next instanceof Optional<?> next2)
				next = next2.orElse(null);
			else if (next instanceof BeanMap<?> next2)
				next = next2.get(parts[partIndex]);
			else if (next instanceof Map<?,?> next2)
				next = next2.get(parts[partIndex]);
			else
				next = toBeanMap(next).get(parts[partIndex]);
		}
		flattenListValues(next, path, partIndex + 1, firstInRow, currentRep, listDepth, maxDef, out, seen);
	}

	private List<Object> extractColumnValues(List<?> rows, String path) throws SerializeException {
		var result = new ArrayList<>(rows.size());
		for (var row : rows)
			result.add(getValueByPath(row, path));
		return result;
	}

	private Object getValueByPath(Object row, String path) throws SerializeException {
		if (nn(typeColumn) && eq(path, typeColumn))
			return rowTypes.get(row);
		if (nullRows && eq(path, ParquetSchemaBuilder.NULL_ROW_COLUMN))
			return isNullPlaceholder(row) ? Boolean.TRUE : null;
		var parts = path.split("\\.");
		var seen = Collections.newSetFromMap(new IdentityHashMap<Object,Boolean>());
		seen.add(row);
		if (row instanceof BeanMap<?> row2)
			seen.add(row2.getBean());
		Object current = row;
		for (var part : parts) {
			if (current == null)
				return null;
			if (current instanceof BeanMap<?> current2)
				current = current2.get(part);
			else if (current instanceof Map<?,?> current2)
				current = current2.get(part);
			else
				current = toBeanMap(current).get(part);
			if (current != null && seen.contains(current))
				return handleCycle(path);
			if (current != null)
				seen.add(current);
		}
		return current;
	}

	private Object handleCycle(String path) throws SerializeException {
		if (throwOnCycle())
			throw cycleException(path);
		return null;
	}

	/**
	 * Returns <jk>true</jk> if an instance cycle must raise an exception.
	 *
	 * <p>
	 * That is the case when {@link ParquetCycleHandling#THROW} is set, or when the common
	 * <c>detectRecursions</c> setting is enabled (and <c>ignoreRecursions</c> is not).
	 */
	private boolean throwOnCycle() {
		return ctx.cycleHandling == ParquetCycleHandling.THROW || (isDetectRecursions() && !isIgnoreRecursions());
	}

	private SerializeException cycleException(String path) {
		if (ctx.cycleHandling == ParquetCycleHandling.THROW)
			return new SerializeException("Cyclic reference at path '%s'. Set cycleHandling(NULL) to serialize as null.", path);
		return new SerializeException("Recursion occurred at path '%s'.  Enable ignoreRecursions to serialize the cycle as null.", path);
	}

	/** Unwraps Optional (including nested Optional<Optional<T>>) to inner value or null. */
	private static Object unwrapOptional(Object v) {
		while (v instanceof Optional<?> v2) {
			v = v2.orElse(null);
		}
		return v;
	}

	private void writeValue(ParquetColumnWriter w, ParquetSchemaElement col, Object v) throws IOException, SerializeException {
		// Unwrap handled by callers (writeColumnChunk, writeListColumnChunk) for correct def levels
		v = unwrapOptional(v);
		v = applyDefaultSwap(v);
		switch (col.type) {
			case TYPE_BOOLEAN:
				w.writeBoolean(v instanceof Boolean v2 ? v2 : Boolean.parseBoolean(String.valueOf(v)));
				break;
			case TYPE_INT32:
				// Native DATE: days since epoch.
				if (col.convertedType == CONVERTED_DATE)
					w.writeInt32((int) toEpochDay(v));
				else
					w.writeInt32(toInt32(v));
				break;
			case TYPE_INT64:
				// Native logical INT64 encodings: DECIMAL unscaled, TIME/TIMESTAMP in micros.
				if (col.convertedType == CONVERTED_DECIMAL)
					w.writeInt64(toDecimalUnscaled(v));
				else if (col.convertedType == CONVERTED_TIME_MICROS)
					w.writeInt64(toTimeMicros(v));
				else if (col.convertedType == CONVERTED_TIMESTAMP_MICROS)
					w.writeInt64(toTimestampMicros(v));
				else
					w.writeInt64(toInt64(v));
				break;
			case TYPE_FLOAT:
				w.writeFloat(v instanceof Number v2 ? v2.floatValue() : Float.parseFloat(String.valueOf(v)));
				break;
			case TYPE_DOUBLE:
				w.writeDouble(v instanceof Number v2 ? v2.doubleValue() : Double.parseDouble(String.valueOf(v)));
				break;
			case TYPE_BYTE_ARRAY:
				w.writeByteArray(toByteArray(v));
				break;
			case TYPE_FIXED_LEN_BYTE_ARRAY:
				w.writeFixedLenByteArray(toFixedLenByteArray(v));
				break;
			default:
				throw new SerializeException("Unsupported Parquet physical type: %s", col.type);
		}
	}

	private static int toInt32(Object v) {
		if (v instanceof Number v2)
			return v2.intValue();
		return Integer.parseInt(String.valueOf(v));
	}

	private static long toInt64(Object v) throws SerializeException {
		if (v instanceof Date v2)
			return v2.getTime();
		if (v instanceof Calendar v2)
			return v2.getTimeInMillis();
		if (v instanceof Instant v2)
			return v2.toEpochMilli();
		if (v instanceof LocalDate v2)
			return v2.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli();
		if (v instanceof LocalDateTime v2)
			return v2.atZone(ZoneOffset.UTC).toInstant().toEpochMilli();
		if (v instanceof LocalTime v2)
			return Duration.ofNanos(v2.toNanoOfDay()).toMillis();
		if (v instanceof ZonedDateTime v2)
			return v2.toInstant().toEpochMilli();
		if (v instanceof OffsetDateTime v2)
			return v2.toInstant().toEpochMilli();
		if (v instanceof OffsetTime v2)
			return Duration.ofNanos(v2.toLocalTime().toNanoOfDay()).toMillis();
		if (v instanceof Year v2)
			return v2.atDay(1).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli();
		if (v instanceof YearMonth v2)
			return v2.atDay(1).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli();
		if (v instanceof TemporalAccessor v2) {
			try {
				return Instant.from(v2).toEpochMilli();
			} catch (@SuppressWarnings("unused") Exception e) {
				return Long.parseLong(String.valueOf(v));
			}
		}
		if (v instanceof Number v2)
			return v2.longValue();
		return Long.parseLong(String.valueOf(v));
	}

	/** Native DATE: epoch-day from a date-like temporal. */
	private static long toEpochDay(Object v) throws SerializeException {
		if (v instanceof LocalDate v2)
			return v2.toEpochDay();
		if (v instanceof LocalDateTime v2)
			return v2.toLocalDate().toEpochDay();
		if (v instanceof Instant v2)
			return v2.atZone(ZoneOffset.UTC).toLocalDate().toEpochDay();
		if (v instanceof ZonedDateTime v2)
			return v2.toLocalDate().toEpochDay();
		if (v instanceof OffsetDateTime v2)
			return v2.toLocalDate().toEpochDay();
		if (v instanceof Number v2)
			return v2.longValue();
		return LocalDate.parse(String.valueOf(v)).toEpochDay();
	}

	/** Native TIME_MICROS: micros since midnight. */
	private static long toTimeMicros(Object v) {
		if (v instanceof LocalTime v2)
			return v2.toNanoOfDay() / 1_000L;
		if (v instanceof OffsetTime v2)
			return v2.toLocalTime().toNanoOfDay() / 1_000L;
		if (v instanceof Number v2)
			return v2.longValue();
		return LocalTime.parse(String.valueOf(v)).toNanoOfDay() / 1_000L;
	}

	/** Native TIMESTAMP_MICROS: micros since epoch, sub-millisecond precise. */
	private static long toTimestampMicros(Object v) throws SerializeException {
		Instant i = toInstant(v);
		return Math.multiplyExact(i.getEpochSecond(), 1_000_000L) + i.getNano() / 1_000L;
	}

	private static Instant toInstant(Object v) throws SerializeException {
		if (v instanceof Instant v2)
			return v2;
		if (v instanceof Date v2)
			return v2.toInstant();
		if (v instanceof Calendar v2)
			return v2.toInstant();
		if (v instanceof LocalDateTime v2)
			return v2.toInstant(ZoneOffset.UTC);
		if (v instanceof LocalDate v2)
			return v2.atStartOfDay(ZoneOffset.UTC).toInstant();
		if (v instanceof ZonedDateTime v2)
			return v2.toInstant();
		if (v instanceof OffsetDateTime v2)
			return v2.toInstant();
		if (v instanceof TemporalAccessor v2) {
			try {
				return Instant.from(v2);
			} catch (@SuppressWarnings("unused") Exception e) {
				// fall through to string parse
			}
		}
		try {
			return Instant.parse(String.valueOf(v));
		} catch (@SuppressWarnings("unused") Exception e) {
			throw new SerializeException("Cannot convert value of type %s to a TIMESTAMP", v.getClass().getName());
		}
	}

	/** Native DECIMAL: unscaled INT64 at the fixed schema scale; over-precise values are rounded. */
	private static long toDecimalUnscaled(Object v) throws SerializeException {
		java.math.BigDecimal bd;
		if (v instanceof java.math.BigDecimal v2)
			bd = v2;
		else if (v instanceof Number v2)
			bd = new java.math.BigDecimal(v2.toString());
		else
			bd = new java.math.BigDecimal(String.valueOf(v));
		// Scale to the fixed schema scale (round half-up), then take the unscaled long.
		return bd.setScale(ParquetSchemaBuilder.DECIMAL_SCALE, java.math.RoundingMode.HALF_UP).unscaledValue().longValueExact();
	}

	private byte[] toByteArray(Object v) throws SerializeException {
		if (v instanceof byte[] v2)
			return v2;
		if (v instanceof String v2)
			return trim(v2).getBytes(StandardCharsets.UTF_8);
		if (v instanceof Enum<?> v2)
			return ctx.getMarshallingContext().getEnumFormat().format(v2).getBytes(StandardCharsets.UTF_8);
		if (v instanceof Duration v2)
			return v2.toString().getBytes(StandardCharsets.UTF_8);
		// BigDecimal and all other types stored as UTF-8 string.
		return String.valueOf(v).getBytes(StandardCharsets.UTF_8);
	}

	private static byte[] toFixedLenByteArray(Object v) {
		if (v instanceof UUID v2) {
			byte[] b = new byte[16];
			var msb = v2.getMostSignificantBits();
			var lsb = v2.getLeastSignificantBits();
			for (int i = 0; i < 8; i++)
				b[i] = (byte)((msb >> (56 - i * 8)) & 0xFF);
			for (int i = 0; i < 8; i++)
				b[8 + i] = (byte)((lsb >> (56 - i * 8)) & 0xFF);
			return b;
		}
		return new byte[16];
	}

	private byte[] writeFileMetaData(List<ParquetSchemaElement> schema, long numRows, List<RowGroupMeta> rowGroups) throws IOException {
		return ThriftCompactEncoder.encodeToBytes(enc -> {
			enc.writeStructBegin();
			enc.writeFieldBegin(ThriftCompactEncoder.I32, 1);
			enc.writeI32(1);
			enc.writeFieldBegin(ThriftCompactEncoder.LIST, 2);
			enc.writeListBegin(ThriftCompactEncoder.STRUCT, schema.size());
			for (var e : schema)
				e.writeTo(enc, ctx.emitLogicalTypes);
			enc.writeFieldBegin(ThriftCompactEncoder.I64, 3);
			enc.writeI64(numRows);
			enc.writeFieldBegin(ThriftCompactEncoder.LIST, 4);
			enc.writeListBegin(ThriftCompactEncoder.STRUCT, rowGroups.size());
			for (var rg : rowGroups) {
				enc.writeStructBegin();
				enc.writeFieldBegin(ThriftCompactEncoder.LIST, 1);
				enc.writeListBegin(ThriftCompactEncoder.STRUCT, rg.columns.size());
				for (var cc : rg.columns) {
					enc.writeStructBegin();
					enc.writeFieldBegin(ThriftCompactEncoder.I64, 2);
					enc.writeI64(cc.fileOffset);
					enc.writeFieldBegin(ThriftCompactEncoder.STRUCT, 3);
					writeColumnMetaData(enc, cc);
					enc.writeStructEnd();
				}
				enc.writeFieldBegin(ThriftCompactEncoder.I64, 2);
				enc.writeI64(rg.totalByteSize);
				enc.writeFieldBegin(ThriftCompactEncoder.I64, 3);
				enc.writeI64(rg.numRows);
				enc.writeFieldBegin(ThriftCompactEncoder.I64, 5);
				enc.writeI64(rg.fileOffset);
				enc.writeFieldBegin(ThriftCompactEncoder.I64, 6);
				enc.writeI64(rg.totalCompressedSize);
				enc.writeStructEnd();
			}
			enc.writeFieldBegin(ThriftCompactEncoder.BINARY, 6);
			enc.writeString("Apache Juneau");
			enc.writeStructEnd();
		});
	}

	private void writeColumnMetaData(ThriftCompactEncoder enc, ColumnChunkMeta cc) throws IOException {
		enc.writeStructBegin();
		enc.writeFieldBegin(ThriftCompactEncoder.I32, 1);
		enc.writeI32(cc.parquetType);
		enc.writeFieldBegin(ThriftCompactEncoder.LIST, 2);
		enc.writeListBegin(ThriftCompactEncoder.I32, 2);
		enc.writeI32(0);
		enc.writeI32(3);
		enc.writeFieldBegin(ThriftCompactEncoder.LIST, 3);
		enc.writeListBegin(ThriftCompactEncoder.BINARY, cc.pathInSchema.size());
		for (var p : cc.pathInSchema)
			enc.writeString(p);
		enc.writeFieldBegin(ThriftCompactEncoder.I32, 4);
		enc.writeI32(ctx.compressionCodec.thriftValue);
		enc.writeFieldBegin(ThriftCompactEncoder.I64, 5);
		enc.writeI64(cc.numValues);
		enc.writeFieldBegin(ThriftCompactEncoder.I64, 6);
		enc.writeI64(cc.totalUncompressedSize);
		enc.writeFieldBegin(ThriftCompactEncoder.I64, 7);
		enc.writeI64(cc.totalCompressedSize);
		enc.writeFieldBegin(ThriftCompactEncoder.I64, 9);
		enc.writeI64(cc.fileOffset);
		enc.writeStructEnd();
	}

	private record RowGroupMeta(List<ColumnChunkMeta> columns, long totalByteSize, long numRows, long fileOffset, long totalCompressedSize) {}
	private record ColumnChunkMeta(String path, List<String> pathInSchema, int parquetType, long numValues, long totalUncompressedSize, long totalCompressedSize, long fileOffset, int headerSize) {}
}
