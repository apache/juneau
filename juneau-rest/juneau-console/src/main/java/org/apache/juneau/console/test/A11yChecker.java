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

import static org.apache.juneau.console.test.A11yRule.*;

import java.util.*;

/**
 * Runs the enabled rules in a fixed order, then the unused-exemption pass, then throws one {@link AssertionError}.
 */
final class A11yChecker {

	private static final List<A11yRule> ORDER = List.of(DOCUMENT, LANDMARKS, CONTROL_NAME, HEADING_ORDER, TEXT_ALTERNATIVE, THEME_CONTRAST);

	private A11yChecker() {}

	static void run(PageContractAssert page, A11yOptions options, Set<A11yRule> only) {
		var c = new A11yContext(page.html(), page.contract(), page.templates(), page.templateKinds(), options);
		var ran = EnumSet.noneOf(A11yRule.class);
		for (var rule : ORDER) {
			if (! only.contains(rule) || options.isSkipped(rule))
				continue;
			ran.add(rule);
			switch (rule) {
				case DOCUMENT -> A11yDocumentRule.run(c);
				case CONTROL_NAME -> A11yControlRule.run(c);
				case LANDMARKS -> A11yLandmarkRule.run(c);
				case HEADING_ORDER -> A11yHeadingRule.run(c);
				case TEXT_ALTERNATIVE -> A11yTextAltRule.run(c);
				case THEME_CONTRAST -> A11yContrastRule.run(c);
				default -> throw new IllegalStateException("No checker for rule " + rule);
			}
		}
		c.reportUnusedExemptions(ran);
		c.throwIfAny();
	}
}
