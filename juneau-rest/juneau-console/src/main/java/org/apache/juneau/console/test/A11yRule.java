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
package org.apache.juneau.console.test;

/**
 * The accessibility rules {@link PageContractAssert#hasNoA11yViolations()} runs.
 */
public enum A11yRule {
	/** Landmark structure predicted from the contract and found in templates. */
	LANDMARKS,
	/** Every interactive control has an accessible name. */
	CONTROL_NAME,
	/** Heading levels do not jump, no heading is empty, at most one {@code h1}. */
	HEADING_ORDER,
	/** Theme token pairs meet WCAG contrast in the light and dark schemes. */
	THEME_CONTRAST,
	/** Charts, terminals, images, svg and canvas have a text alternative. */
	TEXT_ALTERNATIVE,
	/** The document has a {@code lang} and a non-empty {@code title}. */
	DOCUMENT
}
