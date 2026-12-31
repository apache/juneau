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
/**
 * Annotated binary output: a trace of what a binary serializer wrote, byte range by byte range.
 *
 * <p>
 * A binary payload is opaque to the person who produced it.  The serializers that support this package
 * report each token as they write it, so the trace is correct by construction and cannot drift from the encoder.
 * The result is an {@link org.apache.juneau.marshall.annotated.AnnotatedBinary AnnotatedBinary}: the bytes plus an ordered
 * list of {@link org.apache.juneau.marshall.annotated.BinarySegment BinarySegment} entries that tile those bytes exactly.
 *
 * <h2 class='topic'>Entry points</h2>
 * <ul class='spaced-list'>
 * 	<li>{@link org.apache.juneau.marshall.annotated.BinaryAnnotatable#annotate(Object)} on a serializer or session.
 * 	<li>The <c>annotate</c> shortcut on the marshaller facades (for example {@link org.apache.juneau.marshall.marshaller.Cbor#annotate(Object)}).
 * 	<li>The <c>trace</c> setting on the token writer settings, which delivers segments to a
 * 		{@link org.apache.juneau.marshall.annotated.BinaryTraceListener BinaryTraceListener} as tokens are written.
 * </ul>
 *
 * <h2 class='topic'>Segments</h2>
 * <p>
 * Each {@link org.apache.juneau.marshall.annotated.BinarySegment BinarySegment} describes one reported token with these components:
 * <ul class='spaced-list'>
 * 	<li><c>offset</c> and <c>length</c> - the byte range, relative to the start of the payload.  The length is always greater than zero.
 * 	<li><c>depth</c> - the nesting depth.  0 is the top level; the children of a container are one deeper than the container.
 * 	<li><c>kind</c> - a {@link org.apache.juneau.marshall.annotated.BinaryKind BinaryKind}, the format-neutral class of the token.
 * 	<li><c>role</c> - a {@link org.apache.juneau.marshall.annotated.BinaryRole BinaryRole}, the position of the token in the enclosing structure.
 * 	<li><c>label</c> - the Java-side name of the slot the token fills.  May be <jk>null</jk>.
 * 	<li><c>detail</c> - the format-specific description of the token, such as <js>"text(4)"</js> or <js>"fixmap(2)"</js>.
 * 	<li><c>value</c> - the display form of the written value.  May be <jk>null</jk>.
 * </ul>
 *
 * <h2 class='topic'>Kinds and roles</h2>
 * <p>
 * The kinds are fixed so that every binary format reports into the same vocabulary:
 * <c>MAP</c>, <c>ARRAY</c>, <c>STRING</c>, <c>BINARY</c>, <c>INTEGER</c>, <c>FLOAT</c>, <c>BOOLEAN</c>, <c>NULL</c>,
 * <c>TAG</c>, <c>SIMPLE</c>, <c>EXTENSION</c>, <c>BREAK</c>, <c>RAW</c>, <c>HEADER</c>, <c>LENGTH</c>,
 * <c>FIELD_HEADER</c>, <c>REFERENCE</c>, <c>PADDING</c> and <c>FOOTER</c>.
 * Anything format-specific, such as the exact encoding chosen for a length, goes in <c>detail</c>.
 * A <c>RAW</c> segment covers bytes that were written between tokens without being reported as a token.
 *
 * <p>
 * The roles are <c>ROOT</c> (the top-level value), <c>FIELD_NAME</c> (the name of a bean property),
 * <c>MAP_KEY</c> (the key of a map entry), <c>VALUE</c> (the value of a bean property or map entry),
 * <c>ELEMENT</c> (an element of an array or collection) and <c>STRUCTURE</c> (a head or break that belongs to no named slot).
 *
 * <h2 class='topic'>Tiling contract</h2>
 * <p>
 * The segments of an {@link org.apache.juneau.marshall.annotated.AnnotatedBinary AnnotatedBinary} tile its bytes exactly:
 * the first starts at offset 0, each starts where the previous one ended, and the last ends at the length of the output.
 * The constructor of <c>AnnotatedBinary</c> rejects a list of segments that does not tile the bytes.
 * Listeners see the same contract: segments arrive in strictly increasing offset order and never overlap, even when a writer
 * learns a length prefix late.  Any byte the writer produced without reporting it is surfaced as a <c>RAW</c> segment so that no gap is left.
 *
 * <h2 class='topic'>Labels</h2>
 * <p>
 * A label names the slot a token fills, and what it contains depends on the role:
 * <ul class='spaced-list'>
 * 	<li><c>FIELD_NAME</c> - the bean property name (CBOR, MessagePack, Smile, Ion, BSON, Protobuf).
 * 	<li><c>MAP_KEY</c> - the string form of the map key (CBOR, MessagePack, Smile, Ion, Avro, BSON, Protobuf).
 * 	<li><c>VALUE</c> - the property name or map key whose value this is.
 * 	<li><c>ELEMENT</c> - the position in the array, written as <js>"[3]"</js>.
 * 	<li><c>ROOT</c> - none.
 * </ul>
 *
 * <p>
 * The formats that carry the property name inside a combined header report differently:
 * <ul class='spaced-list'>
 * 	<li>Avro has no field names on the wire, so the property or key is the label of the <c>VALUE</c> token; the container file metadata is labeled <js>"metadata"</js>.
 * 	<li>BSON reports each element header as a <c>FIELD_HEADER</c> segment whose label is the element name, followed by the value.
 * 	<li>Protobuf labels the field tag and the value that follows it with the same slot, except in a repeated field, where the tag carries the field name and each value is an <c>ELEMENT</c> labeled <js>"[3]"</js>.
 * 	<li>Parquet labels page headers and page data with the column name, and the footer with <js>"FileMetaData"</js>.
 * </ul>
 *
 * <h2 class='topic'>Value display</h2>
 * <p>
 * The <c>value</c> of a segment is a display string, not the raw value.  It is capped at
 * {@link org.apache.juneau.marshall.annotated.BinaryTracer#MAX_VALUE_LENGTH BinaryTracer.MAX_VALUE_LENGTH} (64) characters,
 * and a longer value is cut and ends with an ellipsis.  Text is quoted and escaped; byte strings are shown as upper-case hex.
 *
 * <h2 class='topic'>Renderers</h2>
 * <p>
 * {@link org.apache.juneau.marshall.annotated.AnnotatedBinary AnnotatedBinary} renders to annotated text rows, JSON, an HTML table and a hex dump.
 * Rendering choices are held in {@link org.apache.juneau.marshall.annotated.BinaryRenderOptions BinaryRenderOptions}.
 *
 * <h2 class='topic'>See Also</h2>
 * <ul class='seealso'>
 * 	<li class='extlink'><a class="doclink" href="https://juneau.apache.org/docs/topics/AnnotatedBinaryOutput">Annotated Binary Output</a>
 * </ul>
 */
package org.apache.juneau.marshall.annotated;
