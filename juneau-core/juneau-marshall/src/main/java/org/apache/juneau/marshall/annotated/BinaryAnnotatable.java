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
package org.apache.juneau.marshall.annotated;

import org.apache.juneau.marshall.serializer.*;

/**
 * Implemented by binary serializers and their sessions that can report what they wrote, byte range by byte range.
 *
 * <h2 class='section'>Examples:</h2>
 * <p class='bjava'>
 * 	<jc>// Show what each byte of a payload means.</jc>
 * 	AnnotatedBinary <jv>trace</jv> = CborSerializer.<jsf>DEFAULT</jsf>.annotate(<jv>myBean</jv>);
 * 	System.<jsf>out</jsf>.println(<jv>trace</jv>.toText());
 * </p>
 *
 * <h2 class='section'>See Also:</h2><ul>
 * 	<li class='jc'>{@link AnnotatedBinary}
 * </ul>
 */
public interface BinaryAnnotatable {

	/**
	 * Serializes the specified object and returns the bytes together with a trace of what each byte range means.
	 *
	 * <p>
	 * The bytes are identical to the ones the serializer writes when tracing is not requested.
	 *
	 * @param o The object to serialize.
	 * @return The bytes and their segments.  Never <jk>null</jk>.
	 * @throws SerializeException If a problem occurred trying to convert the output.
	 */
	AnnotatedBinary annotate(Object o) throws SerializeException;
}
