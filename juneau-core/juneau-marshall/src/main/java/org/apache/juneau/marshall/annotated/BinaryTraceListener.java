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
 * Receives the {@link BinarySegment segments} a binary writer reports as it writes.
 *
 * <h2 class='section'>Contract:</h2>
 * <ul>
 * 	<li>Segments arrive in strictly increasing offset order and never overlap.
 * 	<li>The first segment starts at offset 0 and each segment starts where the previous one ended.
 * 	<li>When the writer has finished, the last segment ends at the length of the output.
 * </ul>
 *
 * <p>
 * A writer that learns a prefix late, such as a length header, still delivers in offset order.
 * Listeners are not required to be thread-safe; one serialization uses one listener.
 */
@FunctionalInterface
public interface BinaryTraceListener {

	/**
	 * Called once per token, in increasing offset order.
	 *
	 * @param segment The segment that was just written.  Never <jk>null</jk>.
	 */
	void segment(BinarySegment segment);
}
