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
package org.apache.juneau.marshall.protobuf;

import static java.lang.annotation.ElementType.*;
import static java.lang.annotation.RetentionPolicy.*;

import java.lang.annotation.*;

import org.apache.juneau.marshall.*;

/**
 * Annotation for specifying config properties defined in {@link ProtobufSerializer} and {@link ProtobufParser}.
 *
 * <p>
 * Used primarily for specifying bean configuration properties on REST classes and methods.
 *
 * <h2 class='section'>See Also:</h2><ul>
 * 	<li class='link'><a class="doclink" href="https://juneau.apache.org/docs/topics/Protobuf">Protobuf Binary Format Basics</a>
 * </ul>
 */
@Target({ TYPE, METHOD })
@Retention(RUNTIME)
@Inherited
@ContextApply({ ProtobufConfigAnnotation.SerializerApply.class, ProtobufConfigAnnotation.ParserApply.class })
public @interface ProtobufConfig {

	/**
	 * Add <js>"_type"</js> properties when needed.
	 *
	 * <p>
	 * If <js>"true"</js>, then <js>"_type"</js> properties will be added to beans if their type cannot be inferred
	 * through reflection.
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
	 * Opt in to native-type encodings.
	 *
	 * <p>
	 * Reserved opt-in axis for future native-type behaviors.  Currently a wired-but-documented placeholder
	 * (enum name-vs-ordinal is controlled by the explicit {@link Protobuf#type()} option instead).
	 *
	 * <ul class='values'>
	 * 	<li><js>"true"</js>
	 * 	<li><js>"false"</js> (default)
	 * </ul>
	 *
	 * @return The annotation value.
	 */
	String nativeTypes() default "";

	/**
	 * Maximum allowed wire-declared length (in bytes) for protobuf length-delimited blocks when parsing.
	 *
	 * <p>
	 * Guards against malformed or adversarial input where a small payload declares a huge length.
	 * Default is <js>"16777216"</js> (16 MiB). A value of <js>"0"</js> or less disables the cap.
	 *
	 * @return The annotation value.
	 */
	String maxLength() default "";

	/**
	 * The field number of the string field that carries the bean type name.
	 *
	 * <p>
	 * Default is <js>"536870911"</js>, the largest legal protobuf field number.  No bean property may use this number.
	 *
	 * @return The annotation value.
	 */
	String typeFieldNumber() default "";

	/**
	 * Optional rank for this config.
	 *
	 * @return The annotation value.
	 */
	int rank() default 0;
}
