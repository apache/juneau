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

import org.apache.juneau.commons.bean.*;
import org.apache.juneau.marshall.*;

/**
 * Interface for providing access to {@link ProtobufClassMeta} and {@link ProtobufBeanPropertyMeta} objects.
 *
 * <h2 class='section'>See Also:</h2><ul>
 * 	<li class='link'><a class="doclink" href="https://juneau.apache.org/docs/topics/Protobuf">Protobuf Binary Format Basics</a>
 * </ul>
 */
public interface ProtobufMetaProvider {

	/**
	 * Returns the language-specific metadata on the specified bean property.
	 *
	 * @param bpm The bean property to return the metadata on.
	 * @return The metadata.
	 */
	ProtobufBeanPropertyMeta getProtobufBeanPropertyMeta(BeanPropertyMeta bpm);

	/**
	 * Returns the language-specific metadata on the specified class.
	 *
	 * @param cm The class to return the metadata on.
	 * @return The metadata.
	 */
	ProtobufClassMeta getProtobufClassMeta(ClassMeta<?> cm);

	/**
	 * Returns the field number that carries the bean type name of a message.
	 *
	 * <p>
	 * No bean property may use this number.
	 *
	 * @return The reserved field number.
	 */
	int getTypeFieldNumber();
}
