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
package org.apache.juneau.marshall.javaprops;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;
import java.util.stream.*;

import org.apache.juneau.*;
import org.apache.juneau.marshall.parser.*;
import org.junit.jupiter.api.*;

class JavaPropsParser_ParseDepth_Test extends TestBase {
@Test void a01_deepKeyRejected() {
	var key = IntStream.range(0, 1100).mapToObj(i -> "a").collect(Collectors.joining("."));
	var e = assertThrows(ParseException.class, () -> JavaPropsParser.DEFAULT.read(key + "=1", Map.class));
	assertTrue(e.getMessage().contains("Maximum parse depth exceeded"), e.getMessage());
}
@Test void a02_deepIndexKeyRejected() {
	var key = "[0]".repeat(1100);
	assertThrows(ParseException.class, () -> JavaPropsParser.DEFAULT.read(key + "=1", List.class));
}
@Test void a03_moderateDepthAccepted() {
	var key = IntStream.range(0, 10).mapToObj(i -> "a").collect(Collectors.joining("."));
	assertDoesNotThrow(() -> JavaPropsParser.DEFAULT.read(key + "=1", Map.class));
}
@Test void a04_configuredDepth() {
	var p = JavaPropsParser.DEFAULT.createSession().maxParseDepth(3).build();
	assertThrows(ParseException.class, () -> p.read("a.b.c.d=1", Map.class));
	assertDoesNotThrow(() -> p.read("a.b.c=1", Map.class));
}
}
