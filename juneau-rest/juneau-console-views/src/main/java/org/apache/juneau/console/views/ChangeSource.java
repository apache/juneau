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

import java.util.*;

/**
 * Supplies the row changes behind {@link CachedRows#since}, so a browser that already holds a copy of a table can catch up
 * without downloading it again.
 *
 * <p>
 * A source hands out opaque <i>watermarks</i>.  {@link #watermark()} is the position right now; {@link #since} returns what
 * changed after an earlier one.  A source that cannot answer (the watermark is older than it remembers, or from before a
 * restart) returns an empty {@link Optional}, and the browser reloads the whole table.
 *
 * <p>
 * {@link ChangeLog} is the ready-made bounded implementation.
 *
 * <h2 class='section'>See Also:</h2>
 * <ul>
 * 	<li class='jc'>{@link ChangeLog}
 * 	<li class='jc'>{@link CachedRows}
 * </ul>
 */
public interface ChangeSource {

	/**
	 * One row change.
	 *
	 * @param remove <jk>true</jk> for a deletion, <jk>false</jk> for an insert or update.
	 * @param key The row's id, as text (the value of the table's row-id field).
	 * @param row The new row for an upsert (a bean or a map shaped like the table's rows), or <jk>null</jk> for a removal.
	 */
	record Change(boolean remove, String key, Object row) {

		/**
		 * Creates an upsert.
		 *
		 * @param key The row id.
		 * @param row The row.
		 * @return The change.
		 */
		public static Change upsert(String key, Object row) {
			return new Change(false, key, row);
		}

		/**
		 * Creates a removal.
		 *
		 * @param key The row id.
		 * @return The change.
		 */
		public static Change remove(String key) {
			return new Change(true, key, null);
		}
	}

	/**
	 * Returns the current position.
	 *
	 * @return An opaque watermark.  Never <jk>null</jk>.
	 */
	String watermark();

	/**
	 * Returns the changes made after a watermark that the given principal may see.
	 *
	 * @param watermark A watermark this source handed out earlier.
	 * @param principal The principal's name, or <jk>null</jk> when unauthenticated.
	 * @return The changes in order, or empty when the watermark is unknown or older than this source remembers.
	 */
	Optional<List<Change>> since(String watermark, String principal);
}
