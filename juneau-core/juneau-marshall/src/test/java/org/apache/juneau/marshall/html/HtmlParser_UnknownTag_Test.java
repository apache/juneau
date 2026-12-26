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
package org.apache.juneau.marshall.html;

import static org.junit.jupiter.api.Assertions.*;

import org.apache.juneau.*;
import org.apache.juneau.marshall.parser.*;
import org.junit.jupiter.api.*;

/**
 * Tests parsing of elements that are not known HTML tags.
 */
class HtmlParser_UnknownTag_Test extends TestBase {

	@Test void a01_unknownTagInsideText() {
		assertDoesNotThrow(() -> HtmlParser.DEFAULT.read("<string>a<b>x</b>c</string>", String.class));
	}

	@Test void a02_unknownTagInsideObject() {
		assertThrows(ParseException.class, () -> HtmlParser.DEFAULT.read("<ul><x>1</x></ul>", Object.class));
	}

	@Test void a03_unknownEndTagInArray() {
		assertThrows(ParseException.class, () -> HtmlParser.DEFAULT.read("<table _type='array'><tr><th>a</th></tr><zz/></table>", Object.class));
	}
}
