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
package org.apache.juneau.marshall.ini;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;

import org.apache.juneau.*;
import org.junit.jupiter.api.*;

/**
 * Tests that INI section names and keys that cannot be written unquoted are rejected.
 */
class IniWriter_Names_Test extends TestBase {

	@Test void a01_plainNamesWritten() throws Exception {
		var m = new LinkedHashMap<String,Object>();
		m.put("a", "1");
		m.put("sec", new LinkedHashMap<>(Map.of("k", "v")));
		var s = IniSerializer.DEFAULT.write(m);
		assertTrue(s.contains("[sec]"));
		assertTrue(s.contains("k"));
	}

	@Test void a02_keyWithLineBreakRejected() {
		var m = new LinkedHashMap<String,Object>();
		m.put("a\n[forged]", "1");
		assertThrows(Exception.class, () -> IniSerializer.DEFAULT.write(m));
	}

	@Test void a03_keyWithSeparatorRejected() {
		var m = new LinkedHashMap<String,Object>();
		m.put("a=b", "1");
		assertThrows(Exception.class, () -> IniSerializer.DEFAULT.write(m));
	}

	@Test void a04_sectionNameWithBracketRejected() {
		var inner = new LinkedHashMap<String,Object>();
		inner.put("k", "v");
		var m = new LinkedHashMap<String,Object>();
		m.put("x]\n[y", inner);
		assertThrows(Exception.class, () -> IniSerializer.DEFAULT.write(m));
	}

	@Test void a05_sectionKeyWithCommentCharRejected() {
		var inner = new LinkedHashMap<String,Object>();
		inner.put("k#x", "v");
		var m = new LinkedHashMap<String,Object>();
		m.put("sec", inner);
		assertThrows(Exception.class, () -> IniSerializer.DEFAULT.write(m));
	}
}
