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

/**
 * Looks up display labels by key, for {@link TableSpec#labels(LabelSource, String)}.
 *
 * <p>
 * Unlike a plain bundle lookup, a key that is not present reports <jk>null</jk> instead of a placeholder string, so
 * the caller can tell a missing key from a label and fall back to the element id.  It is usually backed by a
 * resource bundle for the request's language.
 *
 * <h2 class='section'>Example:</h2>
 * <p class='bjava'>
 * 	LabelSource <jv>source</jv> = <jv>key</jv> -&gt; <jv>bundle</jv>.containsKey(<jv>key</jv>) ? <jv>bundle</jv>.getString(<jv>key</jv>) : <jk>null</jk>;
 * </p>
 */
@FunctionalInterface
public interface LabelSource {

	/**
	 * Returns the label for a key.
	 *
	 * @param key The full label key.
	 * @return The label, or <jk>null</jk> when no label exists for the key.
	 */
	String find(String key);
}
