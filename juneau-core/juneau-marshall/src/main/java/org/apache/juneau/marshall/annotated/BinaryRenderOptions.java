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
 * Rendering choices for {@link AnnotatedBinary}.
 *
 * @param bytesPerRow The number of bytes on each row of the hex dump.  Must be greater than zero.
 * @param indentWidth The number of spaces each nesting level indents the text rows.  Must not be negative.
 */
public record BinaryRenderOptions(int bytesPerRow, int indentWidth) {

	/** The default options: 16 bytes per hex-dump row and 2 spaces of indentation per nesting level. */
	public static final BinaryRenderOptions DEFAULT = new BinaryRenderOptions(16, 2);

	/**
	 * Canonical constructor.
	 *
	 * @param bytesPerRow The number of bytes on each row of the hex dump.  Must be greater than zero.
	 * @param indentWidth The number of spaces each nesting level indents the text rows.  Must not be negative.
	 */
	public BinaryRenderOptions {
		if (bytesPerRow < 1)
			throw new IllegalArgumentException("Argument 'bytesPerRow' must be greater than zero: " + bytesPerRow);
		if (indentWidth < 0)
			throw new IllegalArgumentException("Argument 'indentWidth' cannot be negative: " + indentWidth);
	}

	/**
	 * Returns a copy of these options with a different number of bytes per hex-dump row.
	 *
	 * @param value The new value.  Must be greater than zero.
	 * @return A new options object.
	 */
	public BinaryRenderOptions withBytesPerRow(int value) {
		return new BinaryRenderOptions(value, indentWidth);
	}

	/**
	 * Returns a copy of these options with a different indentation width.
	 *
	 * @param value The new value.  Must not be negative.
	 * @return A new options object.
	 */
	public BinaryRenderOptions withIndentWidth(int value) {
		return new BinaryRenderOptions(bytesPerRow, value);
	}
}
