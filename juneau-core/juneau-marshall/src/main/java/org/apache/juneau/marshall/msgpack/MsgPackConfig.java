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
package org.apache.juneau.marshall.msgpack;

import static java.lang.annotation.ElementType.*;
import static java.lang.annotation.RetentionPolicy.*;

import java.lang.annotation.*;

import org.apache.juneau.marshall.*;
import org.apache.juneau.marshall.serializer.*;

/**
 * Annotation for specifying config properties defined in {@link MsgPackSerializer} and {@link MsgPackParser}.
 *
 * <p>
 * Used primarily for specifying bean configuration properties on REST classes and methods.
 *
 * <h2 class='section'>See Also:</h2><ul>
 * 	<li class='link'><a class="doclink" href="https://juneau.apache.org/docs/topics/MessagePackSupport">MessagePack</a>
 * </ul>
 */
@Target({ TYPE, METHOD })
@Retention(RUNTIME)
@Inherited
@ContextApply({ MsgPackConfigAnnotation.SerializerApply.class, MsgPackConfigAnnotation.ParserApply.class })
public @interface MsgPackConfig {

	/**
	 * Add <js>"_type"</js> properties when needed.
	 *
	 * <p>
	 * If <js>"true"</js>, then <js>"_type"</js> properties will be added to beans if their type cannot be inferred
	 * through reflection.
	 *
	 * <p>
	 * When present, this value overrides the {@link org.apache.juneau.marshall.serializer.Serializer.Builder#addBeanTypes() Serializer.Builder#addBeanTypes()} setting and is
	 * provided to customize the behavior of specific serializers in a {@link SerializerSet}.
	 *
	 * <ul class='values'>
	 * 	<li><js>"true"</js>
	 * 	<li><js>"false"</js> (default)
	 * </ul>
	 *
	 * <h4 class='section'>Notes:</h4><ul>
	 * 	<li class='note'>
	 * 		Supports <a class="doclink" href="https://juneau.apache.org/docs/topics/DefaultVarResolver">VarResolver.DEFAULT</a> (e.g. <js>"${C:myConfigVar}"</js>).
	 * </ul>
	 *
	 * <h4 class='section'>See Also:</h4><ul>
	 * 	<li class='jm'>{@link MsgPackSerializer.Builder#addBeanTypesMsgPack()}
	 * </ul>
	 *
	 * @return The annotation value.
	 */
	String addBeanTypes() default "";

	/**
	 * Maximum allowed wire-declared length (in bytes) for MessagePack binary and string payloads when parsing.
	 *
	 * <p>
	 * Guards against malformed or adversarial input where a small payload declares a huge length.
	 * Default is <js>"16777216"</js> (16 MiB). A value of <js>"0"</js> or less disables the cap.
	 *
	 * @return The annotation value.
	 */
	String maxLength() default "";

	/**
	 * Write numbers that MessagePack cannot hold as strings.
	 *
	 * <p>
	 * If <js>"true"</js>, a {@link java.math.BigDecimal} that a 64-bit float cannot hold exactly and a
	 * {@link java.math.BigInteger} outside the 64-bit integer range are written as strings instead of throwing an exception.
	 *
	 * <ul class='values'>
	 * 	<li><js>"true"</js>
	 * 	<li><js>"false"</js> (default)
	 * </ul>
	 *
	 * <h4 class='section'>See Also:</h4><ul>
	 * 	<li class='jm'>{@link MsgPackSerializer.Builder#numberStringFallback()}
	 * </ul>
	 *
	 * @return The annotation value.
	 */
	String numberStringFallback() default "";

	/**
	 * Optional rank for this config.
	 *
	 * <p>
	 * Can be used to override default ordering and application of config annotations.
	 *
	 * @return The annotation value.
	 */
	int rank() default 0;
}