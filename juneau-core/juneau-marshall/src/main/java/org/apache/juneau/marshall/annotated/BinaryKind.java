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

/**
 * Format-neutral class of a token reported in a {@link BinarySegment}.
 *
 * <p>
 * The vocabulary is fixed so that every binary format reports into the same set.  Format-specific information,
 * such as the exact encoding chosen for a string length, is carried in {@link BinarySegment#detail()}.
 */
public enum BinaryKind {

	/** A map or object head (the token that announces the number of entries). */
	MAP,

	/** An array or list head. */
	ARRAY,

	/** A text string, head and content. */
	STRING,

	/** A byte string, head and content. */
	BINARY,

	/** An integer value. */
	INTEGER,

	/** A floating point value. */
	FLOAT,

	/** A boolean value. */
	BOOLEAN,

	/** A null value. */
	NULL,

	/** A semantic tag that prefixes the value that follows it. */
	TAG,

	/** A simple value that has no other kind. */
	SIMPLE,

	/** An application-defined extension value. */
	EXTENSION,

	/** The end marker of an indefinite-length container. */
	BREAK,

	/** Bytes written to the output that were not reported as a token. */
	RAW,

	/** A header that precedes the payload. */
	HEADER,

	/** A length prefix that is separate from the token it describes. */
	LENGTH,

	/** A field key that combines a field number and a type. */
	FIELD_HEADER,

	/** A back-reference to a value that was written earlier. */
	REFERENCE,

	/** Padding bytes. */
	PADDING,

	/** A footer that follows the payload. */
	FOOTER
}
