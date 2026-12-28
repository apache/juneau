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

import org.apache.juneau.marshall.*;

/**
 * Annotation for specifying config properties defined in {@link JavaPropsSerializer} and {@link JavaPropsParser}.
 *
 * <p>
 * Used primarily for specifying bean configuration properties on REST classes and methods.
 *
 * <h2 class='section'>See Also:</h2><ul>
 * 	<li class='link'><a class="doclink" href="https://juneau.apache.org/docs/topics/JavaProps">Java Properties</a>
 * </ul>
 */
@Target({ TYPE, METHOD })
@Retention(RUNTIME)
@Inherited
@ContextApply({ JavaPropsConfigAnnotation.SerializerApply.class, JavaPropsConfigAnnotation.ParserApply.class })
public @interface JavaPropsConfig {

	/**
	 * Write every character above <c>0x7E</c> as a <c>&#92;uXXXX</c> escape so the output is plain ASCII.
	 *
	 * <ul class='values'>
	 * 	<li><js>"true"</js>
	 * 	<li><js>"false"</js> (default)
	 * </ul>
	 *
	 * @return The annotation value.
	 */
	String asciiEscape() default "";

	/**
	 * Write <c>key = value</c> instead of <c>key=value</c>.
	 *
	 * <ul class='values'>
	 * 	<li><js>"true"</js>
	 * 	<li><js>"false"</js> (default)
	 * </ul>
	 *
	 * @return The annotation value.
	 */
	String spacedSeparator() default "";

	/**
	 * Write every array, collection, map and bean below the root as one collapsed <c>key=json5</c> line.
	 *
	 * <p>
	 * See {@link JavaPropsSerializer.Builder#collapseValues(boolean)}.
	 *
	 * <ul class='values'>
	 * 	<li><js>"true"</js>
	 * 	<li><js>"false"</js> (default)
	 * </ul>
	 *
	 * @return The annotation value.
	 */
	String collapseValues() default "";

	/**
	 * Maximum allowed length of one logical line (after joining continuation lines) when parsing.
	 *
	 * <p>
	 * Default is <js>"1048576"</js>.  A value of <js>"0"</js> or less disables the cap.
	 *
	 * @return The annotation value.
	 */
	String maxLineLength() default "";

	/**
	 * Maximum allowed length of a decoded key when parsing.
	 *
	 * <p>
	 * Default is <js>"4096"</js>.  A value of <js>"0"</js> or less disables the cap.
	 *
	 * @return The annotation value.
	 */
	String maxKeyLength() default "";

	/**
	 * Optional rank for this config.
	 *
	 * @return The annotation value.
	 */
	int rank() default 0;
}
