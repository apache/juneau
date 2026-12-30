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
 * <h2 class='topic'>Renderers</h2>
 * <p>
 * {@link org.apache.juneau.marshall.annotated.AnnotatedBinary AnnotatedBinary} renders to annotated text rows, JSON, an HTML table and a hex dump.
 * Rendering choices are held in {@link org.apache.juneau.marshall.annotated.BinaryRenderOptions BinaryRenderOptions}.
 */
package org.apache.juneau.marshall.annotated;
