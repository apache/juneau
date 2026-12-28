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

import static java.lang.annotation.ElementType.*;
import static java.lang.annotation.RetentionPolicy.*;

import java.lang.annotation.*;

/**
 * Annotation that can be applied to classes, fields, and methods to tweak how they are handled by {@link JavaPropsSerializer} and {@link JavaPropsParser}.
 *
 * <p>
 * Can be used in the following locations:
 * <ul>
 * 	<li>Marshalled classes/methods/fields.
 * </ul>
 *
 * <h2 class='section'>See Also:</h2><ul>
 * 	<li class='link'><a class="doclink" href="https://juneau.apache.org/docs/topics/JavaProps">Java Properties</a>
 * </ul>
 */
@Documented
@Target({ TYPE, FIELD, METHOD })
@Retention(RUNTIME)
@Inherited
public @interface JavaProps {

	/**
	 * Optional description for the exposed API.
	 *
	 * @return The annotation value.
	 */
	String[] description() default {};

	/**
	 * Collapse option.
	 *
	 * <p>
	 * Specifies whether {@link JavaPropsSerializer} writes the annotated value as one collapsed
	 * <c>key=<jv>json5</jv></c> line, or as one line per scalar leaf.
	 *
	 * <p>
	 * On a class, applies to every value of that class.
	 * On a field, getter or setter, applies to that property's value and, unless a lower annotation says otherwise, to
	 * everything below it.
	 * A property annotation wins over a class annotation, and either wins over the builder setting
	 * {@link JavaPropsSerializer.Builder#collapseValues(boolean) collapseValues(boolean)}.
	 *
	 * <p>
	 * Only arrays, collections, maps and beans can be collapsed.
	 * The root of the document is never collapsed.
	 * An annotation on a value that sits below a collapsed value has no effect, because the whole subtree is written as
	 * the collapsed value's JSON5 text.
	 *
	 * <h4 class='section'>Example:</h4>
	 * <p class='bjava'>
	 * 	<jk>public class</jk> Matrix {
	 *
	 * 		<jc>// Written as: cells=[[1,2],[3,4]]</jc>
	 * 		<ja>@JavaProps</ja>(collapseValues=JavaPropsCollapse.<jsf>ALWAYS</jsf>)
	 * 		<jk>public int</jk>[][] <jf>cells</jf> = {{1,2},{3,4}};
	 * 	}
	 * </p>
	 *
	 * @return The annotation value.
	 */
	JavaPropsCollapse collapseValues() default JavaPropsCollapse.NOT_SET;
}
