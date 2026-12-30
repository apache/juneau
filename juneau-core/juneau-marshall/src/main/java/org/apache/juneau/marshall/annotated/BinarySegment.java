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

/**
 * One reported token: a byte range of the output and what it means.
 *
 * <p>
 * The segments of an {@link AnnotatedBinary} tile its bytes exactly: the first starts at offset 0, each starts where
 * the previous one ended, and the last ends at the length of the output.
 *
 * @param offset The first byte of the segment, relative to the start of the payload.  Never negative.
 * @param length The number of bytes covered.  Always greater than zero.
 * @param depth The nesting depth.  0 is the top level; the children of a container are one deeper than the container.
 * @param kind The format-neutral class of token.  Never <jk>null</jk>.
 * @param role The position of the token in the enclosing structure.  Never <jk>null</jk>.
 * @param label The Java-side name of the slot, such as a bean property name or <js>"[3]"</js>.  May be <jk>null</jk>.
 * @param detail The format-specific description of the token, such as <js>"text(4)"</js> or <js>"fixmap(2)"</js>.  Never <jk>null</jk>.
 * @param value The display form of the written value, such as <js>"\"Bob\""</js> or <js>"30"</js>.
 * 	Capped at {@link BinaryTracer#MAX_VALUE_LENGTH} characters with a trailing ellipsis.  May be <jk>null</jk>.
 */
public record BinarySegment(long offset, int length, int depth, BinaryKind kind, BinaryRole role, String label, String detail, String value) {

	/**
	 * Canonical constructor.
	 *
	 * @param offset The first byte of the segment.  Never negative.
	 * @param length The number of bytes covered.  Must be greater than zero.
	 * @param depth The nesting depth.  Never negative.
	 * @param kind The format-neutral class of token.  Cannot be <jk>null</jk>.
	 * @param role The position of the token in the enclosing structure.  Cannot be <jk>null</jk>.
	 * @param label The Java-side name of the slot.  May be <jk>null</jk>.
	 * @param detail The format-specific description of the token.  Cannot be <jk>null</jk>.
	 * @param value The display form of the written value.  May be <jk>null</jk>.
	 */
	public BinarySegment {
		req(offset >= 0, "Argument 'offset' cannot be negative: %s", offset);
		req(length > 0, "Argument 'length' must be greater than zero: %s", length);
		req(depth >= 0, "Argument 'depth' cannot be negative: %s", depth);
		reqnn("kind", kind);
		reqnn("role", role);
		reqnn("detail", detail);
	}

	/**
	 * Returns the offset of the first byte after this segment.
	 *
	 * @return The end offset (exclusive).
	 */
	public long end() {
		return offset + length;
	}
}
