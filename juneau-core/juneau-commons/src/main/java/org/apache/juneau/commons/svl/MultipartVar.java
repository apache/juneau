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
 * Interface for the resolution of vars that consist of a colon-delimited list.
 *
 * <h2 class='figure'>Example:</h2>
 * <p class='bjava'>
 * 	<js>"${X:foo:bar:baz}"</js>
 * </p>
 *
 * <h2 class='section'>See Also:</h2><ul>
 * 	<li class='link'><a class="doclink" href="https://juneau.apache.org/docs/topics/MarshallSimpleVariableLanguage">Marshall Simple Variable Language</a>
 * </ul>
 */
public abstract class MultipartVar extends SimpleVar {

	/**
	 * Constructor.
	 *
	 * @param name The name of this variable.  Must not be <jk>null</jk>.
	 */
	protected MultipartVar(String name) {
		super(name);
	}

	// False if a subclass replaces the argument handling, in which case the literal-aware split is not used.
	private final boolean literalAware = isDeclaredBy(getClass(), MultipartVar.class, "resolve") && isDeclaredBy(getClass(), Var.class, "doResolve");

	@Override /* Overridden from Var */
	public String resolve(VarResolverSession session, String s) {
		String[] s2 = s.indexOf(',') == -1 ? a(s.trim()) : splita(s);
		for (var k = 0; k < s2.length; k++)
			s2[k] = VarSplit.restoreCommas(s2[k]);
		return resolve(session, s2);
	}

	@Override /* Overridden from Var */
	String doResolve(VarResolverSession session, String s, BitSet literal) throws Exception {
		if (! literalAware)
			return doResolve(session, s);
		var s2 = VarSplit.splitArgs(s, literal);
		return resolve(session, s2 == null ? a(VarSplit.restoreCommas(s, literal, 0, s.length()).trim()) : s2);
	}

	/**
	 * The interface that needs to be implemented for this interface.
	 *
	 * @param session The session object used for a single instance of a string resolution.
	 * @param args The arguments inside the variable.
	 * @return The resolved variable.
	 */
	public abstract String resolve(VarResolverSession session, String[] args);
}
