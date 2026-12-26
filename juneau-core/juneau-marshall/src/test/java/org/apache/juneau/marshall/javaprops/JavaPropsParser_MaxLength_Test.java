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
import org.apache.juneau.*;
import org.apache.juneau.marshall.parser.*;
import org.junit.jupiter.api.*;

class JavaPropsParser_MaxLength_Test extends TestBase {
@Test void a01_longLineRejected() {
	var p = JavaPropsParser.create().maxLineLength(100).build();
	var longLine = "a=" + "x".repeat(200);
	var e = assertThrows(ParseException.class, () -> p.read(longLine, Map.class));
	assertTrue(e.getMessage().contains("exceeds maximum"), e.getMessage());
}
@Test void a02_longLogicalLineViaContinuationRejected() {
	var p = JavaPropsParser.create().maxLineLength(100).build();
	var in = ("a=" + "x".repeat(60) + "\\\n").repeat(5) + "b";
	assertThrows(ParseException.class, () -> p.read(in, Map.class));
}
@Test void a03_longKeyRejected() {
	var p = JavaPropsParser.create().maxKeyLength(10).build();
	var longKey = "k".repeat(11) + "=1";
	var e = assertThrows(ParseException.class, () -> p.read(longKey, Map.class));
	assertTrue(e.getMessage().contains("exceeds maximum"), e.getMessage());
	assertDoesNotThrow(() -> p.read("k".repeat(10) + "=1", Map.class));
}
@Test void a04_defaults() {
	assertDoesNotThrow(() -> JavaPropsParser.DEFAULT.read("a=" + "x".repeat(100_000), Map.class));
	var hugeKey = "k".repeat(5000) + "=1";
	assertThrows(ParseException.class, () -> JavaPropsParser.DEFAULT.read(hugeKey, Map.class));
}
@Test void a05_zeroDisablesCaps() {
	var p = JavaPropsParser.create().maxLineLength(0).maxKeyLength(0).build();
	assertDoesNotThrow(() -> p.read("k".repeat(5000) + "=" + "v".repeat(2_000_000), Map.class));
}
@Test void a06_defaultsMatchConstants() {
	assertEquals(JavaPropsParser.DEFAULT_MAX_LINE_LENGTH, JavaPropsParser.DEFAULT.getMaxLineLength());
	assertEquals(JavaPropsParser.DEFAULT_MAX_KEY_LENGTH, JavaPropsParser.DEFAULT.getMaxKeyLength());
}
}
