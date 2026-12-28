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
package org.apache.juneau.marshall.javaprops;

/**
 * Controls whether {@link JavaPropsSerializer} writes an array, collection, map or bean as one collapsed
 * <c>key=<jv>json5</jv></c> line instead of one line per scalar leaf.
 *
 * <p>
 * Used by {@link JavaProps#collapseValues() @JavaProps(collapseValues)}.
 * The builder setting {@link JavaPropsSerializer.Builder#collapseValues(boolean) collapseValues(boolean)} supplies the
 * default for values that have no annotation.
 *
 * <h2 class='topic'>Precedence (highest to lowest)</h2>
 * <ol>
 * 	<li>{@link JavaProps#collapseValues() @JavaProps(collapseValues=…)} on the bean property (field, getter or setter).
 * 	<li>{@link JavaProps#collapseValues() @JavaProps(collapseValues=…)} on the class of the value.
 * 	<li>The setting inherited from the enclosing value, so a setting made on a property applies to everything below it.
 * 	<li>The builder setting {@link JavaPropsSerializer.Builder#collapseValues(boolean) collapseValues(boolean)}.
 * </ol>
 *
 * <p>
 * The annotation wins in both directions: {@link #ALWAYS} collapses a value even when the builder setting is off, and
 * {@link #NEVER} keeps a value expanded even when the builder setting is on.
 * A value below a collapsed value is part of that value's JSON5 text, so a {@link #NEVER} found there has no effect.
 * The root of the document is never collapsed.
 *
 * <h2 class='section'>See Also:</h2><ul>
 * 	<li class='link'><a class="doclink" href="https://juneau.apache.org/docs/topics/JavaProps">Java Properties</a>
 * </ul>
 */
public enum JavaPropsCollapse {

	/** No value configured; falls through to the next-lower precedence level. */
	NOT_SET,

	/** Always write the value as one collapsed line. */
	ALWAYS,

	/** Never collapse the value; write it as one line per scalar leaf. */
	NEVER
}
