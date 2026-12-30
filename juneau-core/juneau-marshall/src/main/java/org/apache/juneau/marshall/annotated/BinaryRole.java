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

/**
 * The position of a token in the structure that encloses it.
 */
public enum BinaryRole {

	/** The top-level value. */
	ROOT,

	/** The name of a bean property. */
	FIELD_NAME,

	/** The key of a map entry. */
	MAP_KEY,

	/** The value of a bean property or map entry. */
	VALUE,

	/** An element of an array or collection. */
	ELEMENT,

	/** A head or break that belongs to no named slot. */
	STRUCTURE
}
