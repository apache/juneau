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
 * Amazon Ion marshalling support (text and binary).
 *
 * <p>
 * Ion is a richly typed superset of the JSON data model with a text form and a compact binary form.
 * This package provides both representations with separate classes:
 * <ul>
 * 	<li>{@link org.apache.juneau.marshall.ion.IonSerializer IonSerializer} and {@link org.apache.juneau.marshall.ion.IonParser IonParser}
 * 		read and write Ion text using the <code>text/ion</code> media type.
 * 	<li>{@link org.apache.juneau.marshall.ion.IonBinarySerializer IonBinarySerializer} and {@link org.apache.juneau.marshall.ion.IonBinaryParser IonBinaryParser}
 * 		read and write Ion 1.0 binary using the <code>application/ion</code> media type.
 * </ul>
 *
 * <p>
 * Type mapping:
 * <ul>
 * 	<li>Java beans / Map → Ion struct
 * 	<li>Collection / array → Ion list
 * 	<li>String / Enum / swapped types → Ion string
 * 	<li>Integer types → Ion int
 * 	<li>Float / Double → Ion float
 * 	<li>BigDecimal → Ion decimal
 * 	<li>Boolean / null → Ion bool / null
 * 	<li>byte[] → Ion blob (text: <code>{{ base64 }}</code>)
 * </ul>
 *
 * <p>
 * Parsers also accept symbols (read as strings), s-expressions (read as lists), clobs (read as byte arrays),
 * timestamps (read as ISO text), typed nulls (read as null), and annotations (read and discarded).
 *
 * <h2 class='section'>See Also:</h2><ul>
 * 	<li class='link'><a class="doclink" href="https://juneau.apache.org/docs/topics/Ion">Ion</a>
 * </ul>
 */
package org.apache.juneau.marshall.ion;
