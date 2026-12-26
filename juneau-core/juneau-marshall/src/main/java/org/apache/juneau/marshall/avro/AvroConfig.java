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
package org.apache.juneau.marshall.avro;

import static java.lang.annotation.ElementType.*;
import static java.lang.annotation.RetentionPolicy.*;

import java.lang.annotation.*;

import org.apache.juneau.marshall.*;

/**
 * Annotation for specifying config properties defined in {@link AvroSerializer} and {@link AvroParser}.
 *
 * <p>
 * Used primarily for specifying bean configuration properties on REST classes and methods.
 *
 * <h2 class='section'>See Also:</h2><ul>
 * 	<li class='link'><a class="doclink" href="https://juneau.apache.org/docs/topics/Avro">Avro</a>
 * </ul>
 */
@Target({ TYPE, METHOD })
@Retention(RUNTIME)
@Inherited
@ContextApply({ AvroConfigAnnotation.SerializerApply.class, AvroConfigAnnotation.ParserApply.class })
public @interface AvroConfig {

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
	 * Block compression codec used by the serializer.
	 *
	 * <ul class='values'>
	 * 	<li><js>"NULL"</js> (default)
	 * 	<li><js>"DEFLATE"</js>
	 * </ul>
	 *
	 * @return The annotation value.
	 */
	String codec() default "";

	/**
	 * Uncompressed size, in bytes, at which the serializer writes a data block.
	 *
	 * <p>
	 * Default is <js>"65536"</js>.
	 *
	 * @return The annotation value.
	 */
	String blockSize() default "";

	/**
	 * Placeholder written (and read) for a <jk>null</jk> map key.
	 *
	 * <p>
	 * Default is <js>"&lt;NULL&gt;"</js>.
	 *
	 * @return The annotation value.
	 */
	String nullKeyString() default "";

	/**
	 * Maximum allowed number of elements in a block, array or map when parsing.
	 *
	 * <p>
	 * Default is <js>"1000000"</js>.  A value of <js>"0"</js> or less disables the cap.
	 *
	 * @return The annotation value.
	 */
	String maxElements() default "";

	/**
	 * Maximum allowed length of the schema JSON in the file header when parsing.
	 *
	 * <p>
	 * Default is <js>"1048576"</js> (1 MiB).  A value of <js>"0"</js> or less disables the cap.
	 *
	 * @return The annotation value.
	 */
	String maxSchemaLength() default "";

	/**
	 * Maximum allowed length of an Avro block, string or byte sequence when parsing.
	 *
	 * <p>
	 * Guards against input where a small payload declares a huge length.
	 * Default is <js>"16777216"</js> (16 MiB). A value of <js>"0"</js> or less disables the cap.
	 *
	 * @return The annotation value.
	 */
	String maxLength() default "";

	/**
	 * Optional rank for this config.
	 *
	 * @return The annotation value.
	 */
	int rank() default 0;
}
