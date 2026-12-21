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
package org.apache.juneau.svl;

import static org.junit.jupiter.api.Assertions.*;

import java.io.*;
import java.util.*;

import org.apache.juneau.*;
import org.apache.juneau.svl.vars.*;
import org.junit.jupiter.api.*;

/**
 * Tests that output of vars that are not recursively resolved stays literal text when passed through other vars,
 * and that the resolution nesting depth is limited.
 */
class VarResolverLiteralText_Test extends TestBase {

	private static final Map<String,String> DATA = new HashMap<>();
	private static final Map<String,String> PROPS = new HashMap<>();

	static {
		DATA.put("dollar", "$P{secret}");
		DATA.put("lowerDollar", "$p{secret}");
		DATA.put("comma", "x,x:C");
		DATA.put("ifComma", "true,Z");
		DATA.put("keyComma", "missing,custom");
		DATA.put("leadingComma", ",y");
		DATA.put("backslash", "x\\");
		DATA.put("key", "p1");
		DATA.put("plain", "foo");

		PROPS.put("secret", "SECRET");
		PROPS.put("SECRET", "SECRET");
		PROPS.put("p1", "$P{p2}");
		PROPS.put("p2", "v");
		PROPS.put("list", "first,second");
		PROPS.put("loop", "$P{loop}");
	}

	/** Var whose output is not recursively resolved (similar to the request vars). */
	public static class DVar extends MultipartResolvingVar {
		public DVar() {
			super("D");
		}

		@Override
		public String resolve(VarResolverSession session, String key) {
			return DATA.get(key);
		}

		@Override
		protected boolean allowNested() {
			return false;
		}

		@Override
		protected boolean allowRecurse() {
			return false;
		}
	}

	/** Recursively-resolved map var. */
	public static class PVar extends MapVar {
		public PVar() {
			super("P", PROPS);
		}
	}

	private static final VarResolver VR = VarResolver.create().vars(DVar.class, PVar.class, CoalesceVar.class, UpperCaseVar.class, SwitchVar.class, IfVar.class, PatternExtractVar.class).build();

	private static String resolve(String s) throws IOException {
		var s1 = VR.resolve(s);
		var sw = new StringWriter();
		VR.resolveTo(s, sw);
		assertEquals(s1, sw.toString());
		return s1;
	}

	//-----------------------------------------------------------------------------------------------------------------
	// Output of non-recursive vars is not re-resolved when passed through other vars.
	//-----------------------------------------------------------------------------------------------------------------

	@Test void a01_directOutputNotResolved() throws Exception {
		assertEquals("$P{secret}", resolve("$D{dollar}"));
		assertEquals("[$P{secret}]", resolve("[$D{dollar}]"));
	}

	@Test void a02_passedThroughCoalesce() throws Exception {
		assertEquals("$P{secret}", resolve("$CO{$D{dollar}}"));
		assertEquals("[$P{secret}]", resolve("[$CO{$D{dollar}}]"));
		assertEquals("$P{secret}", resolve("$CO{$D{dollar},x}"));
	}

	@Test void a03_passedThroughTransform() throws Exception {
		assertEquals("$P{SECRET}", resolve("$UC{$D{lowerDollar}}"));
	}

	@Test void a04_passedThroughSeveralVars() throws Exception {
		assertEquals("$P{SECRET}", resolve("$CO{$UC{$D{lowerDollar}}}"));
		assertEquals("$P{secret}", resolve("$IF{true,$CO{$D{dollar}}}"));
		assertEquals("$P{secret}", resolve("$SW{a,a:$D{dollar}}"));
	}

	//-----------------------------------------------------------------------------------------------------------------
	// Commas and backslashes in output of non-recursive vars do not add or shift arguments.
	//-----------------------------------------------------------------------------------------------------------------

	@Test void b01_switchVar() throws Exception {
		assertEquals("B", resolve("$SW{$D{comma},foo:A,*:B}"));
	}

	@Test void b02_ifVar() throws Exception {
		assertEquals("N", resolve("$IF{$D{ifComma},Y,N}"));
	}

	@Test void b03_defaultingVar() throws Exception {
		assertEquals("def", resolve("$P{$D{keyComma},def}"));
	}

	@Test void b04_multipartResolvingVar() throws Exception {
		assertEquals(",y", resolve("$CO{$D{leadingComma},z}"));
	}

	@Test void b05_backslash() throws Exception {
		assertEquals("x\\", resolve("$CO{$D{backslash},alt}"));
		assertEquals("x\\", resolve("$PE{$D{backslash},(.*),1}"));
	}

	@Test void b06_patternExtractVar() throws Exception {
		assertEquals("x", resolve("$PE{$D{comma},(x).*,1}"));
	}

	//-----------------------------------------------------------------------------------------------------------------
	// Unchanged behavior for developer-supplied values.
	//-----------------------------------------------------------------------------------------------------------------

	@Test void c01_recursiveValues() throws Exception {
		assertEquals("v", resolve("$P{p1}"));
		assertEquals("v", resolve("$CO{$P{p1}}"));
		assertEquals("v", resolve("$P{$D{key}}"));
		assertEquals("FOO", resolve("$UC{$D{plain}}"));
	}

	@Test void c02_commasInRecursiveValues() throws Exception {
		assertEquals("first", resolve("$CO{$P{list}}"));
	}

	@Test void c03_escapedCommas() throws Exception {
		assertEquals("a,b", resolve("$CO{a\\,b,c}"));
		assertEquals("B", resolve("$SW{$D{plain},a\\,b:A,*:B}"));
	}

	//-----------------------------------------------------------------------------------------------------------------
	// Nesting depth limit.
	//-----------------------------------------------------------------------------------------------------------------

	@Test void d01_selfReference() {
		var e = assertThrows(VarResolverException.class, () -> VR.resolve("$P{loop}"));
		assertTrue(e.getMessage().contains("depth"), e.getMessage());
	}

	@Test void d02_deepNesting() throws Exception {
		assertEquals("FOO", resolve(nest(50)));
		assertThrows(VarResolverException.class, () -> VR.resolve(nest(VarResolverSession.MAX_DEPTH + 10)));
	}

	private static String nest(int levels) {
		var sb = new StringBuilder();
		for (var i = 0; i < levels; i++)
			sb.append("$UC{");
		sb.append("foo");
		for (var i = 0; i < levels; i++)
			sb.append('}');
		return sb.toString();
	}
}
