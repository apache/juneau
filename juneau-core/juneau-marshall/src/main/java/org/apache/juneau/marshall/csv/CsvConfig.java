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
package org.apache.juneau.marshall.csv;

import static java.lang.annotation.ElementType.*;
import static java.lang.annotation.RetentionPolicy.*;

import java.lang.annotation.*;

import org.apache.juneau.marshall.*;

/**
 * Annotation for specifying config properties defined in {@link CsvSerializer} and {@link CsvParser}.
 *
 * <p>
 * Used primarily for specifying bean configuration properties on REST classes and methods.
 *
 */
@Target({ TYPE, METHOD })
@Retention(RUNTIME)
@Inherited
@ContextApply({ CsvConfigAnnotation.SerializerApply.class, CsvConfigAnnotation.ParserApply.class })
public @interface CsvConfig {

	/**
	 * Optional rank for this config.
	 *
	 * <p>
	 * Can be used to override default ordering and application of config annotations.
	 *
	 * @return The annotation value.
	 */
	int rank() default 0;

	/**
	 * Comment line prefix.
	 *
	 * <p>
	 * When set, any physical line that begins with this prefix at the first column of a record is skipped by the parser.
	 *
	 * <ul class='values'>
	 * 	<li>A prefix such as <js>"#"</js>.
	 * 	<li>An empty string (default) disables comment lines.
	 * </ul>
	 *
	 * <h4 class='section'>Notes:</h4><ul>
	 * 	<li class='note'>
	 * 		Supports <a class="doclink" href="https://juneau.apache.org/docs/topics/DefaultVarResolver">VarResolver.DEFAULT</a> (e.g. <js>"${C:myConfigVar}"</js>).
	 * </ul>
	 *
	 * <h4 class='section'>See Also:</h4><ul>
	 * 	<li class='jm'>{@link CsvParser.Builder#commentPrefix(String)}
	 * </ul>
	 *
	 * @return The annotation value.
	 */
	String commentPrefix() default "";
}