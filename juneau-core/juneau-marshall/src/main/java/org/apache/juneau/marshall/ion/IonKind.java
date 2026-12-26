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

/**
 * The kinds of value reported by the Ion readers.
 *
 * <h2 class='section'>Notes:</h2><ul>
 * 	<li class='note'>This type is not intended for external use.
 * </ul>
 */
enum IonKind {
	/** Any typed or untyped null. */
	NULL,
	/** A boolean. */
	BOOL,
	/** An integer (an {@link Integer}, {@link Long} or {@link java.math.BigInteger}, whichever is smallest). */
	INT,
	/** A decimal ({@link java.math.BigDecimal}). */
	DECIMAL,
	/** A float ({@link Double}). */
	FLOAT,
	/** A string, symbol or timestamp (as text). */
	STRING,
	/** A blob or clob ({@code byte[]}). */
	BLOB,
	/** The start of a list or s-expression. */
	START_LIST,
	/** The start of a struct. */
	START_STRUCT
}
