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
package org.apache.juneau.marshall.ion;

import static java.lang.annotation.ElementType.*;
import static java.lang.annotation.RetentionPolicy.*;

import java.lang.annotation.*;

import org.apache.juneau.marshall.*;

/**
 * Annotation for specifying config properties defined in the Ion serializers and parsers.
 *
 * <p>
 * Applies to {@link IonSerializer}, {@link IonBinarySerializer}, {@link IonParser} and {@link IonBinaryParser}.
 * Used primarily for specifying bean configuration properties on REST classes and methods.
 *
 * <h2 class='section'>See Also:</h2><ul>
 * 	<li class='link'><a class="doclink" href="https://juneau.apache.org/docs/topics/Ion">Ion</a>
 * </ul>
 */
@Target({ TYPE, METHOD })
@Retention(RUNTIME)
@Inherited
@ContextApply({
	IonConfigAnnotation.SerializerApply.class,
	IonConfigAnnotation.BinarySerializerApply.class,
	IonConfigAnnotation.ParserApply.class,
	IonConfigAnnotation.BinaryParserApply.class
})
public @interface IonConfig {

	/**
	 * Add <js>"_type"</js> properties when needed.
	 *
	 * <ul class='values'>
	 * 	<li><js>"true"</js>
	 * 	<li><js>"false"</js> (default)
	 * </ul>
	 *
	 * @return The annotation value.
	 */
	String addBeanTypes() default "";

	/**
	 * Maximum allowed length when parsing.
	 *
	 * <p>
	 * For the binary parser this caps wire-declared string, blob and number lengths (in bytes) and element counts.
	 * For the text parser it caps the length (in characters) of any single token.
	 * Default is <js>"16777216"</js> (16 Mi). A value of <js>"0"</js> or less disables the cap.
	 *
	 * @return The annotation value.
	 */
	String maxLength() default "";

	/**
	 * Maximum number of symbols a binary document may declare in its local symbol table.
	 *
	 * <p>
	 * Default is <js>"1000000"</js>. A value of <js>"0"</js> or less disables the cap.
	 * Applies to {@link IonBinaryParser} only.
	 *
	 * @return The annotation value.
	 */
	String maxSymbols() default "";

	/**
	 * Optional rank for this config.
	 *
	 * @return The annotation value.
	 */
	int rank() default 0;
}
