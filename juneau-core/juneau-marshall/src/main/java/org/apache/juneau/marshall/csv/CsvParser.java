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
package org.apache.juneau.marshall.csv;

import static org.apache.juneau.commons.utils.Shorts.*;

import java.io.*;
import java.util.*;
import java.util.concurrent.*;

import org.apache.juneau.commons.bean.*;
import org.apache.juneau.commons.collections.*;
import org.apache.juneau.marshall.*;
import org.apache.juneau.marshall.parser.*;
import org.apache.juneau.marshall.stream.*;

/**
 * Parses CSV (Comma Separated Values) input into Java objects.
 *
 * <p>
 * Parses RFC 4180-compliant CSV into collections of beans, maps, or simple values. Each row becomes an
 * element; the header row defines column names.
 *
 * <h2 class='section'>JSON Parity Features (opt-in):</h2>
 * <ul>
 *   <li><b>Type discriminator</b> — Parse {@code _type} column when present; use {@link CsvParser.Builder#beanDictionary(Class[])
 *       beanDictionary()} for polymorphic types.
 *   <li><b>Byte arrays</b> — {@link CsvParser.Builder#byteArrayFormat(CsvByteArrayCellFormat) byteArrayFormat(BASE64)} or
 *       {@code SEMICOLON_DELIMITED}; primitive arrays from {@code [1;2;3]}.
 *   <li><b>Nested structures</b> — inline {@code {key:val}} and {@code [val;val]} cells are parsed by default for bean,
 *       map, collection, array and {@code Object} targets; {@link CsvParser.Builder#allowNestedStructures(boolean)
 *       allowNestedStructures(false)} reads every cell as plain text.  Text cells that are not valid notation are kept
 *       as-is when the target is {@code Object}.
 *       A type name inside a nested {@code {_type:name;...}} cell is resolved through the bean dictionary and creates the
 *       named bean; a name that does not resolve leaves the entry in a map.  A complete double-quoted string read into an
 *       {@code Object} target is the text between the quotes.
 *   <li><b>Null marker</b> — {@link CsvParser.Builder#nullValue(String) nullValue("&lt;NULL&gt;")} (default); cells
 *       matching this are parsed as null.
 * </ul>
 *
 * <h2 class='section'>Data Structures Not Supported:</h2>
 * <ul>
 *   <li><b>Parent/inherited properties</b> — Bean hierarchy cannot be reconstructed from flat columns.
 *   <li><b>Optional wrappers</b> — Round-trip may differ from tree formats.
 * </ul>
 *
 * <h2 class='section'>Best Supported:</h2>
 * <p>
 * Parsing into {@link Collection} of flat beans or maps, or single beans/maps with simple
 * property types (primitives, strings, numbers, enums, dates, byte arrays, or nested structures when enabled).
 *
 * <h2 class='figure'>Example input (list of maps with a,b):</h2>
 * <p class='bcode'>
 * 	a,b
 * 	foo,bar
 * </p>
 *
 * <h2 class='figure'>Complex (list of beans with nested address, flattened):</h2>
 * <p class='bcode'>
 * 	name,age,address_street,address_city,address_state,tags
 * 	Alice,30,123 Main St,Boston,MA,"a,b,c"
 * </p>
 *
 * <h2 class='section'>Notes:</h2><ul>
 * 	<li class='note'>This class is thread safe and reusable.
 * </ul>
 *
 */
@SuppressWarnings({
	"java:S1192", // Duplicated literals (argument/property names) read more clearly inline than as constants
	"java:S9149", // Per-format static factories intentionally shadow the parent's.
	"resource" // Closeable resources are owned by the caller's parser session; Eclipse JDT @Owning warning is by design.
})
public class CsvParser extends ReaderParser implements CsvMetaProvider, RecordReadable {

	/**
	 * Builder class.
	 */
	public static class Builder extends ReaderParser.Builder<Builder> {

		private static final Cache<HashKey,CsvParser> CACHE = Cache.of(HashKey.class, CsvParser.class).build();

		private CsvByteArrayCellFormat byteArrayFormat;
		private boolean allowNestedStructures;
		private String nullValue;
		private String commentPrefix;

		/**
		 * Constructor, default settings.
		 */
		protected Builder() {
			consumes("text/csv");
			byteArrayFormat = CsvByteArrayCellFormat.BASE64;
			allowNestedStructures = true;
			nullValue = "<NULL>";
		}

		/**
		 * Copy constructor.
		 *
		 * @param copyFrom The builder to copy from.
		 * 	<br>Cannot be <jk>null</jk>.
		 */
		protected Builder(Builder copyFrom) {
			super(reqnn("copyFrom", copyFrom));
			byteArrayFormat = copyFrom.byteArrayFormat;
			allowNestedStructures = copyFrom.allowNestedStructures;
			nullValue = copyFrom.nullValue;
			commentPrefix = copyFrom.commentPrefix;
		}

		/**
		 * Copy constructor.
		 *
		 * @param copyFrom The bean to copy from.
		 * 	<br>Cannot be <jk>null</jk>.
		 */
		protected Builder(CsvParser copyFrom) {
			super(reqnn("copyFrom", copyFrom));
			byteArrayFormat = copyFrom.byteArrayFormat;
			allowNestedStructures = copyFrom.allowNestedStructures;
			nullValue = copyFrom.nullValue;
			commentPrefix = copyFrom.commentPrefix;
		}

		/**
		 * String that denotes null when parsing. Must match the serializer's nullValue.
		 *
		 * @param value The null marker string.
		 * @return This object.
		 */
		public Builder nullValue(String value) {
			nullValue = value;
			return this;
		}

		/**
		 * Comment line prefix.
		 *
		 * <p>
		 * When set, any physical line that begins with this prefix at the first column of a record is skipped, including
		 * before the header row, between data rows, and after the last row.
		 *
		 * <h4 class='section'>Notes:</h4><ul>
		 * 	<li class='note'>
		 * 		Disabled by default.
		 * 	<li class='note'>
		 * 		The prefix must match at column 0.  Leading whitespace is not skipped, so <js>"  # x"</js> is a data row.
		 * 	<li class='note'>
		 * 		Text inside a quoted field is never treated as a comment, even if a line within a multi-line quoted field
		 * 		starts with the prefix.  A prefix that appears after the first column of a row is data.
		 * 	<li class='note'>
		 * 		A prefix that starts with the delimiter (<js>','</js>) is allowed but is ambiguous with rows whose first cell is empty.
		 * 	<li class='note'>
		 * 		Comments end at the line terminator (LF, CRLF, or CR).  Inline (end-of-row) comments are not supported.
		 * </ul>
		 *
		 * @param value
		 * 	The comment prefix.
		 * 	<br>Can be <jk>null</jk> or empty to disable comment lines (default).
		 * 	<br>Cannot contain a CR or LF character, cannot start with a double-quote character, and cannot be longer
		 * 	than 16 characters.
		 * @return This object.
		 * @throws IllegalArgumentException If the prefix is not valid.
		 */
		public Builder commentPrefix(String value) {
			if (value != null && ! value.isEmpty()) {
				if (value.indexOf('\r') >= 0 || value.indexOf('\n') >= 0)
					throw new IllegalArgumentException("CSV comment prefix cannot contain a line terminator.");
				if (value.charAt(0) == '"')
					throw new IllegalArgumentException("CSV comment prefix cannot start with the quote character.");
				if (value.length() > MAX_COMMENT_PREFIX_LENGTH)
					throw new IllegalArgumentException("CSV comment prefix cannot be longer than " + MAX_COMMENT_PREFIX_LENGTH + " characters.");
			}
			commentPrefix = value == null || value.isEmpty() ? null : value;
			return this;
		}

		/**
		 * Enables parsing of inline {@code {key:val}} and {@code [val;val]} notation in cells (default <jk>true</jk>).
		 *
		 * <p>
		 * The notation is read only for bean, map, collection, array and {@code Object} target types, never for
		 * {@link CharSequence} targets.  For an {@code Object} target, a cell that is not valid notation (for example
		 * {@code [draft} ) is kept as a string.
		 *
		 * @param value Whether to allow nested structures.
		 * @return This object.
		 */
		public Builder allowNestedStructures(boolean value) {
			allowNestedStructures = value;
			return this;
		}

		/**
		 * Format for parsing {@code byte[]} arrays from CSV cells.
		 *
		 * <p>
		 * Must match the format used by the serializer. Default is {@link CsvByteArrayCellFormat#BASE64}.
		 *
		 * @param value The format to use.
		 * @return This object.
		 */
		public Builder byteArrayFormat(CsvByteArrayCellFormat value) {
			byteArrayFormat = value;
			return this;
		}

		@Override /* Overridden from Context.Builder<?> */
		public HashKey hashKey() {
			return HashKey.of(super.hashKey(), byteArrayFormat, allowNestedStructures, nullValue, commentPrefix);
		}

		@Override /* Overridden from Context.Builder<?> */
		public CsvParser build() {
			return cache(CACHE).build(CsvParser.class);
		}

		@Override /* Overridden from Context.Builder<?> */
		public Builder copy() {
			return new Builder(this);
		}


	}

	/** Maximum length of a comment prefix. */
	static final int MAX_COMMENT_PREFIX_LENGTH = 16;

	/** Default parser, all default settings.*/
	public static final CsvParser DEFAULT = new CsvParser(create());

	/**
	 * Creates a new builder for this object.
	 *
	 * @return A new builder.
	 */
	public static Builder create() {
		return new Builder();
	}

	private final Map<ClassMeta<?>,CsvClassMeta> csvClassMetas = new ConcurrentHashMap<>();
	private final Map<BeanPropertyMeta,CsvBeanPropertyMeta> csvBeanPropertyMetas = new ConcurrentHashMap<>();
	private final CsvByteArrayCellFormat byteArrayFormat;
	private final boolean allowNestedStructures;
	private final String nullValue;
	private final String commentPrefix;

	/**
	 * Constructor.
	 *
	 * @param builder The builder for this object.
	 */
	public CsvParser(Builder builder) {
		super(builder);
		byteArrayFormat = or(builder.byteArrayFormat, CsvByteArrayCellFormat.BASE64);
		allowNestedStructures = builder.allowNestedStructures;
		nullValue = or(builder.nullValue, "<NULL>");
		commentPrefix = builder.commentPrefix;
	}

	/**
	 * Returns the format for parsing {@code byte[]} arrays from CSV cells.
	 *
	 * @return The byte array format.
	 */
	public CsvByteArrayCellFormat getByteArrayFormat() {
		return byteArrayFormat;
	}

	/**
	 * Returns whether inline {@code {key:val}} and {@code [val;val]} notation parsing is enabled.
	 *
	 * @return Whether nested structures are allowed.
	 */
	public boolean isAllowNestedStructures() {
		return allowNestedStructures;
	}

	/**
	 * Returns the string that denotes null when parsing.
	 *
	 * @return The null marker.
	 */
	public String getNullValue() {
		return nullValue;
	}

	/**
	 * Returns the comment line prefix.
	 *
	 * @return The comment prefix, or <jk>null</jk> if comment lines are not enabled.
	 */
	public String getCommentPrefix() {
		return commentPrefix;
	}

	@Override /* Overridden from Context */
	public Builder copy() {
		return new Builder(this);
	}

	@Override /* Overridden from Context */
	public CsvParserSession.Builder createSession() {
		return CsvParserSession.create(this);
	}

	@Override /* Overridden from CsvMetaProvider */
	public CsvBeanPropertyMeta getCsvBeanPropertyMeta(BeanPropertyMeta bpm) {
		if (bpm == null)
			return CsvBeanPropertyMeta.DEFAULT;
		return csvBeanPropertyMetas.computeIfAbsent(bpm, k -> new CsvBeanPropertyMeta(k.getDelegateFor(), this));
	}

	@Override /* Overridden from CsvMetaProvider */
	public CsvClassMeta getCsvClassMeta(ClassMeta<?> cm) {
		return csvClassMetas.computeIfAbsent(cm, k -> new CsvClassMeta(k, this));
	}

	@Override /* Overridden from Context */
	public CsvParserSession getSession() { return createSession().build(); }

	/**
	 * Convenience delegator that opens a {@link RecordReader} over the input using
	 * <b>default session arguments</b> (mirrors {@link #read(Object, Class)}).
	 *
	 * <p>
	 * CSV is naturally row-oriented &mdash; each row becomes one record &mdash; but the current cursor
	 * is buffered (the full row list is materialized at parse); a streaming implementation is a Phase 3b
	 * deferred item, so {@link #isRecordStreaming()} returns <jk>false</jk>.
	 *
	 * <p>
	 * The real implementation lives on {@link CsvParserSession#readRecords(Object)}.  Callers that need
	 * request-derived configuration (locale, timezone, schema, swaps) should call {@link #createSession()}
	 * and invoke {@link CsvParserSession#readRecords(Object)} on the built session instead.
	 *
	 * @param input The input.
	 * @return A new {@link RecordReader} cursor.
	 * @throws IOException If a problem occurred opening the underlying input.
	 */
	@Override /* RecordReadable */
	public RecordReader readRecords(Object input) throws IOException {
		return getSession().readRecords(input);
	}

	@Override /* RecordReadable */
	public boolean isRecordStreaming() {
		return false;
	}
}