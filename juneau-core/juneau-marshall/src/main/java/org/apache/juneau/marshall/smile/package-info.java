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
 * Smile binary JSON marshalling support.
 *
 * <p>
 * Smile is a binary encoding of the JSON data model with optional back-references for repeated
 * property names and short string values, and a compact encoding for small integers.
 * The {@link org.apache.juneau.marshall.smile.SmileSerializer SmileSerializer} and {@link org.apache.juneau.marshall.smile.SmileParser SmileParser}
 * provide the binary encoding/decoding using the <code>application/x-jackson-smile</code> media type
 * (<code>application/smile</code> is also accepted).
 *
 * <p>
 * Type mapping:
 * <ul>
 * 	<li>Java beans / Map → Smile object
 * 	<li>Collection / array → Smile array
 * 	<li>String / Enum → Smile string (ASCII or Unicode form)
 * 	<li>Integer types → Smile small int, 32-bit int, 64-bit long or big integer
 * 	<li>Float / Double → Smile 32-bit or 64-bit float
 * 	<li>BigDecimal → Smile big decimal
 * 	<li>Boolean / null → Smile literal tokens
 * 	<li>byte[] → Smile binary (7-bit safe or raw)
 * </ul>
 *
 * <h2 class='section'>See Also:</h2><ul>
 * 	<li class='link'><a class="doclink" href="https://juneau.apache.org/docs/topics/Smile">Smile</a>
 * </ul>
 */
package org.apache.juneau.marshall.smile;
