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
package org.apache.juneau.marshall.swaps;

import static org.apache.juneau.commons.utils.Shorts.*;

import java.io.*;

import org.apache.juneau.marshall.*;
import org.apache.juneau.marshall.swap.spi.*;

/**
 * Transforms <code>Readers</code> to {@link String Strings}.
 *
 * <h2 class='section'>See Also:</h2><ul>
 * 	<li class='link'><a class="doclink" href="https://juneau.apache.org/docs/topics/Swaps">Swap</a>

 * </ul>
 */
public class ReaderSwap extends StringSwap<Reader> {

	/**
	 * Converts the specified {@link InputStream} to a {@link String}.
	 */
	@Override /* Overridden from ObjectSwap */
	public String swap(MarshallingSession session, Reader r) throws Exception {
		return read(r, DEFAULT_MAX_CHARS);
	}

	/** The default cap, in characters, on a reader read fully into a string. */
	static final long DEFAULT_MAX_CHARS = 256L * 1024 * 1024;

	/*
	 * Reads and closes the reader, failing when it holds more than the given number of characters.
	 * A limit of 0 or less means unlimited.
	 */
	static String read(Reader r, long maxChars) throws IOException {
		if (r == null)
			return null;
		try (var in = r) {
			var sb = new StringBuilder();
			var buf = new char[8192];
			long total = 0;
			int n;
			while ((n = in.read(buf)) != -1) {
				total += n;
				if (maxChars > 0 && total > maxChars)
					throw ioex("Reader content exceeds the maximum allowed length of %s characters.", maxChars);
				sb.append(buf, 0, n);
			}
			return sb.toString();
		}
	}
}