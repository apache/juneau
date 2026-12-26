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
package org.apache.juneau.commons.svl;

import static org.junit.jupiter.api.Assertions.*;

import java.io.*;
import java.util.*;

import org.apache.juneau.commons.TestBase;
import org.junit.jupiter.api.*;

/**
 * Tests that the output of vars whose {@link Var#allowRecurse()} is <jk>false</jk> stays literal text when it is passed
 * through other vars: it is not re-resolved by an outer var, and its commas and backslashes are never argument
 * separators or escapes.
 */
class VarResolver_LiteralText_Test extends TestBase {

	private static final Map<String,String> LITERAL_VALUES = Map.of(
		"dollar", "${E:x}",
		"comma", "k1,k2",
		"bs", "a\\,b",
		"pua", "a" + VarSplit.COMMA + "b",
		"plain", "v"
	);

	private static final Map<String,String> RECURSING_VALUES = Map.of(
		"dollar", "${E:y}",
		"comma", "k1,k2",
		"lit", "${L:dollar}"
	);

	private static final Map<String,String> KEYS = Map.of(
		"k1", "one",
		"k2", "two",
		"k1,k2", "both"
	);

	/** Returns fixed text that is never recursively resolved. */
	public static class LiteralVar extends SimpleVar {
		public LiteralVar() {
			super("L");
		}

		@Override
		public String resolve(VarResolverSession session, String key) {
			return LITERAL_VALUES.get(key);
		}

		@Override
		protected boolean allowRecurse() {
			return false;
		}
	}

	/** Returns fixed text that is recursively resolved (the default). */
	public static class RecursingVar extends SimpleVar {
		public RecursingVar() {
			super("RV");
		}

		@Override
		public String resolve(VarResolverSession session, String key) {
			return RECURSING_VALUES.get(key);
		}
	}

	/** Wraps its argument in brackets. */
	public static class EchoVar extends SimpleVar {
		public EchoVar() {
			super("E");
		}

		@Override
		public String resolve(VarResolverSession session, String arg) {
			return "[" + arg + "]";
		}
	}

	public static class DefVar extends DefaultingVar {
		public DefVar() {
			super("D");
		}

		@Override
		public String resolve(VarResolverSession session, String key) {
			return KEYS.get(key);
		}
	}

	public static class MultiResVar extends MultipartResolvingVar {
		public MultiResVar() {
			super("M");
		}

		@Override
		public String resolve(VarResolverSession session, String key) {
			return KEYS.get(key);
		}
	}

	public static class JoinVar extends MultipartVar {
		public JoinVar() {
			super("J");
		}

		@Override
		public String resolve(VarResolverSession session, String[] args) {
			return String.join("|", args);
		}
	}

	/** A defaulting var that replaces the argument handling. */
	public static class CustomDefVar extends DefaultingVar {
		public CustomDefVar() {
			super("CD");
		}

		@Override
		public String doResolve(VarResolverSession session, String s) {
			return "custom:" + s;
		}

		@Override
		public String resolve(VarResolverSession session, String key) {
			return KEYS.get(key);
		}
	}

	/** A multipart var that replaces the argument handling. */
	public static class CustomJoinVar extends MultipartVar {
		public CustomJoinVar() {
			super("CJ");
		}

		@Override
		public String resolve(VarResolverSession session, String s) {
			return "custom:" + s;
		}

		@Override
		public String resolve(VarResolverSession session, String[] args) {
			return String.join("|", args);
		}
	}

	private static final VarResolver VR = VarResolver.create()
		.vars(LiteralVar.class, RecursingVar.class, EchoVar.class, DefVar.class, MultiResVar.class, JoinVar.class, CustomDefVar.class, CustomJoinVar.class)
		.build();

	private static String resolve(String s) {
		return VR.resolve(s);
	}

	//-----------------------------------------------------------------------------------------------------------------
	// Literal text is not re-resolved by outer vars.
	//-----------------------------------------------------------------------------------------------------------------

	@Test void a01_topLevelLiteralNotResolved() {
		assertEquals("${E:x}", resolve("${L:dollar}"));
	}

	@Test void a02_outerVarDoesNotResolveLiteralArgument() {
		assertEquals("[${E:x}]", resolve("${E:${L:dollar}}"));
	}

	@Test void a03_defaultValueFromLiteralNotResolved() {
		assertEquals("${E:x}", resolve("${D:missing:${L:dollar}}"));
	}

	@Test void a04_literalPropagatesThroughNesting() {
		assertEquals("[[${E:x}]]", resolve("${E:${E:${L:dollar}}}"));
	}

	@Test void a05_literalPropagatesThroughRecursion() {
		// RV's output is re-resolved, producing literal text that is then passed to E.
		assertEquals("[${E:x}]", resolve("${E:${RV:lit}}"));
	}

	@Test void a06_recursingOutputStillResolved() {
		assertEquals("[[y]]", resolve("${E:${RV:dollar}}"));
	}

	@Test void a07_literalWithoutDollarStillAllowsRecursion() {
		// Literal text without '$' cannot be re-resolved, so the developer-written part of the result still is.
		assertEquals("[v]", resolve("${E:${L:plain}}"));
	}

	@Test void a08_htmlDoc() {
		assertEquals("[${E:x}]", VR.createSession().resolveHtmlDoc("${E:${L:dollar}}"));
	}

	@Test void a09_expressionOutputNotResolved() {
		// Expression output is never re-parsed, also when it is passed through a var.
		var session = VR.createSession().scope(Map.<String,Object>of("name", "${E:x}")::get);
		assertEquals("[${E:x}]", session.resolve("${E:#{name}}"));
	}

	@SuppressWarnings({
		"resource" // StringWriter is in-memory; closing it is a no-op
	})
	@Test void a10_resolveTo() throws Exception {
		var sw = new StringWriter();
		VR.createSession().resolveTo("${E:${L:dollar}}", sw);
		assertEquals("[${E:x}]", sw.toString());
	}

	//-----------------------------------------------------------------------------------------------------------------
	// Commas and backslashes in literal text are not separators or escapes.
	//-----------------------------------------------------------------------------------------------------------------

	@Test void b01_multipartResolvingKey() {
		assertEquals("both", resolve("${M:${L:comma}:k2}"));
	}

	@Test void b02_defaultingKey() {
		assertEquals("both", resolve("${D:${L:comma}:dflt}"));
	}

	@Test void b03_defaultingDefault() {
		assertEquals("k1,k2", resolve("${D:missing:${L:comma}}"));
	}

	@Test void b04_multipartArgs() {
		assertEquals("k1,k2|z", resolve("${J:${L:comma}:z}"));
	}

	@Test void b05_backslashInLiteral() {
		assertEquals("a\\,b|z", resolve("${J:${L:bs}:z}"));
	}

	@Test void b06_internalCommaCharInLiteral() {
		assertEquals("a" + VarSplit.COMMA + "b|z", resolve("${J:${L:pua}:z}"));
	}

	@Test void b07_mixedLiteralAndRecursingOutput() {
		// Output of a recursing var keeps its commas as separators.
		assertEquals("k1,k2|k1|k2", resolve("${J:${L:comma}:${RV:comma}}"));
	}

	@Test void b08_expressionPath() {
		assertEquals("both", resolve("#{${D:${L:comma}:dflt}}"));
		assertEquals("both", resolve("#{${M:${L:comma}:k2}}"));
	}

	@Test void b09_literalWithoutSeparatorIsWholeKey() {
		assertEquals("v", resolve("${J:${L:plain}}"));
		assertEquals("dflt", resolve("${D:${L:plain}:dflt}"));
	}

	//-----------------------------------------------------------------------------------------------------------------
	// Developer-written separators and escapes are unchanged.
	//-----------------------------------------------------------------------------------------------------------------

	@Test void c01_developerSeparators() {
		assertEquals("a|b|c", resolve("${J:a:b:c}"));
		assertEquals("a,b|c", resolve("${J:a\\,b:c}"));
		assertEquals("two", resolve("${M:missing:k2}"));
		assertEquals("dflt", resolve("${D:missing:dflt}"));
		assertEquals("a,b", resolve("${D:missing:a,b}"));
	}

	@Test void c02_developerSeparatorsAroundLiteral() {
		assertEquals("x|k1,k2|y", resolve("${J:x:${L:comma}:y}"));
		assertEquals("two", resolve("${M:missing:${L:comma}x:k2}"));
	}

	@Test void c03_recursingOutputSplits() {
		assertEquals("k1|k2|z", resolve("${J:${RV:comma}:z}"));
		assertEquals("one", resolve("${M:${RV:comma}}"));
	}

	//-----------------------------------------------------------------------------------------------------------------
	// Subclasses that replace the argument handling keep it.
	//-----------------------------------------------------------------------------------------------------------------

	@Test void d01_customDoResolve() {
		assertEquals("custom:k1,k2", resolve("${CD:${L:comma}}"));
	}

	@Test void d02_customMultipartResolve() {
		assertEquals("custom:k1,k2,z", resolve("${CJ:${L:comma}:z}"));
	}
}
