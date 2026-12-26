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

import static org.apache.juneau.commons.utils.Shorts.*;
import static org.apache.juneau.commons.utils.StringUtils.*;

import java.util.*;

/**
 * Interface for the resolution of vars that can have one or more keys where the first non-null resolution is returned.
 *
 * <p>
 * For example, to resolve the system property <js>"myProperty"</js> but then resolve <js>"myProperty2"</js> if the
 * property doesn't exist: <js>"${S:myProperty1:myProperty2}"</js>
 *
 * <p>
 * Subclasses must implement the following method:
 * <ul class='javatree'>
 * 	<li class='jm'>{@link #resolve(VarResolverSession, String)}
 * </ul>
 *
 * <h2 class='section'>See Also:</h2><ul>
 * 	<li class='link'><a class="doclink" href="https://juneau.apache.org/docs/topics/MarshallSimpleVariableLanguage">Marshall Simple Variable Language</a>
 * </ul>
 */
public abstract class MultipartResolvingVar extends SimpleVar {

	/**
	 * Constructor.
	 *
	 * @param name The name of this variable.  Must not be <jk>null</jk>.
	 */
	protected MultipartResolvingVar(String name) {
		super(name);
	}

	// False if a subclass replaces the argument handling, in which case the literal-aware split is not used.
	private final boolean literalAware = isDeclaredBy(getClass(), MultipartResolvingVar.class, "doResolve");

	@Override /* Overridden from Var */
	public String doResolve(VarResolverSession session, String s) throws Exception {
		var i = s.indexOf(',');
		if (i == -1)
			return resolve(session, VarSplit.restoreCommas(s.trim()));
		for (var s2 : splita(s)) {
			var v = resolve(session, VarSplit.restoreCommas(s2));
			if (nn(v))
				return v;
		}
		return null;
	}

	@Override /* Overridden from Var */
	Object doResolveValue(VarResolverSession session, String s) throws Exception {
		var i = s.indexOf(',');
		if (i == -1)
			return resolveValue(session, VarSplit.restoreCommas(s.trim()));
		for (var s2 : splita(s)) {
			var v = resolveValue(session, VarSplit.restoreCommas(s2));
			if (nn(v))
				return v;
		}
		return null;
	}

	@Override /* Overridden from Var */
	String doResolve(VarResolverSession session, String s, BitSet literal) throws Exception {
		if (! literalAware)
			return doResolve(session, s);
		var s2 = VarSplit.splitArgs(s, literal);
		if (s2 == null)
			return resolve(session, VarSplit.restoreCommas(s, literal, 0, s.length()).trim());
		for (var s3 : s2) {
			var v = resolve(session, s3);
			if (nn(v))
				return v;
		}
		return null;
	}

	@Override /* Overridden from Var */
	Object doResolveValue(VarResolverSession session, String s, BitSet literal) throws Exception {
		var s2 = VarSplit.splitArgs(s, literal);
		if (s2 == null)
			return resolveValue(session, VarSplit.restoreCommas(s, literal, 0, s.length()).trim());
		for (var s3 : s2) {
			var v = resolveValue(session, s3);
			if (nn(v))
				return v;
		}
		return null;
	}
}
