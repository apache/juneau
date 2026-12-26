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
/**
 * Apache Avro marshalling support.
 *
 * <p>
 * The {@link org.apache.juneau.marshall.avro.AvroSerializer AvroSerializer} and {@link org.apache.juneau.marshall.avro.AvroParser AvroParser}
 * read and write Avro Object Container Files (schema embedded in the file header) using the <code>application/avro</code>
 * media type (<code>avro/binary</code> is also accepted).
 * The Avro schema is derived from the objects being serialized; no schema needs to be supplied.
 *
 * <p>
 * Type mapping:
 * <ul>
 * 	<li>Java beans → Avro record
 * 	<li>Map → Avro map (keys are strings)
 * 	<li>Collection / array → Avro array
 * 	<li>String / swapped types (e.g. dates) → Avro string
 * 	<li>Enum → Avro enum (or string when the constants are not valid Avro names)
 * 	<li>byte, short, int → Avro int; long → Avro long; float → Avro float; double → Avro double
 * 	<li>BigInteger / BigDecimal → Avro string (exact decimal text)
 * 	<li>Boolean → Avro boolean
 * 	<li>byte[] → Avro bytes
 * 	<li>Any reference type → union of <c>null</c> and the type
 * </ul>
 *
 * <h2 class='section'>See Also:</h2><ul>
 * 	<li class='link'><a class="doclink" href="https://juneau.apache.org/docs/topics/Avro">Avro</a>
 * </ul>
 */
package org.apache.juneau.marshall.avro;
