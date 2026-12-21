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

import static org.apache.juneau.commons.utils.AssertionUtils.*;
import static org.apache.juneau.commons.utils.ThrowableUtils.*;
import static org.apache.juneau.commons.utils.Utils.*;

import java.io.*;
import java.util.*;

/**
 * Abstract superclass of all Simple Var Language variables.
 *
 * <p>
 * Vars are used to convert simple variables of the form <js>"$varName{varKey}"</js> into something else by the
 * {@link VarResolver} class.
 *
 * <p>
 * Subclasses must implement one of the following two methods:
 * <ul class='javatree'>
 * 	<li class='jm'>{@link #resolve(VarResolverSession,String)} - For simple vars.
 * 	<li class='jm'>{@link #resolveTo(VarResolverSession,Writer,String)} - For streamed vars.
 * </ul>
 *
 * <p>
 * Subclasses MUST implement a no-arg constructor so that class names can be passed to the
 * {@link VarResolver.Builder#vars(Class...)} method.
 * <br><b>They must also be thread safe!</b>
 *
 * <p>
 * Two direct abstract subclasses are provided to differentiated between simple and streamed vars:
 * <ul class='javatree'>
 * 	<li class='jac'>{@link SimpleVar}
 * 	<li class='jac'>{@link StreamedVar}
 * </ul>
 *
 * <h5 class='section'>See Also:</h5><ul>
 * 	<li class='link'><a class="doclink" href="https://juneau.apache.org/docs/topics/SimpleVariableLanguageBasics">Simple Variable Language Basics</a>

 * </ul>
 */
public abstract class Var {

	private final String name;
	final boolean streamed;

	/**
	 * Constructor.
	 *
	 * @param name The name of this variable.
	 * @param streamed
	 * 	Whether this variable is 'streamed', meaning the {@link #resolveTo(VarResolverSession, Writer, String)} method
	 * 	is implemented.
	 * 	If <jk>false</jk>, then the {@link #resolve(VarResolverSession, String)} method is implemented.
	 */
	public Var(String name, boolean streamed) {
		assertArgNotNull("name", name);
		this.name = name;
		this.streamed = streamed;

		for (var i = 0; i < name.length(); i++) {
			// Need to make sure only ASCII characters are used.
			var c = name.charAt(i);
			if (c < 'A' || c > 'z' || (c > 'Z' && c < 'a'))
				throw illegalArg("Invalid var name.  Must consist of only uppercase and lowercase ASCII letters.");
		}
	}

	/**
	 * The interface that needs to be implemented for subclasses of {@link SimpleVar}.
	 *
	 * @param session The session object used for a single instance of a var resolution.
	 * @param arg The inside argument of the variable.
	 * @return The resolved value.
	 * @throws Exception Any exception can be thrown.
	 */
	public abstract String resolve(VarResolverSession session, String arg) throws Exception;

	/**
	 * The interface that needs to be implemented for subclasses of {@link StreamedVar}.
	 *
	 * @param session The session object used for a single instance of a var resolution.
	 * @param w The writer to send the resolved value to.
	 * @param arg The inside argument of the variable.
	 * @throws Exception Any exception can be thrown.
	 */
	public abstract void resolveTo(VarResolverSession session, Writer w, String arg) throws Exception;

	/**
	 * Returns whether nested variables are supported by this variable.
	 *
	 * <p>
	 * For example, in <js>"$X{$Y{xxx}}"</js>, $Y is a nested variable that will be resolved if this method returns
	 * <jk>true</jk>.
	 *
	 * <p>
	 * The default implementation of this method always returns <jk>true</jk>.
	 * Subclasses can override this method to override the default behavior.
	 *
	 * @return <jk>true</jk> if nested variables are supported by this variable.
	 */
	protected boolean allowNested() {
		return true;
	}

	/**
	 * Returns whether variables in the resolved contents of this variable should also be resolved.
	 *
	 * <p>
	 * For example, if <js>"$X{xxx}"</js> resolves to <js>"$Y{xxx}"</js>, then the $Y variable will be recursively
	 * resolved if this method returns <jk>true</jk>.
	 *
	 * <p>
	 * The default implementation of this method always returns <jk>true</jk>.
	 * <br>Subclasses can override this method to override the default behavior.
	 *
	 * <div class='warn'>
	 * As a general rule, variables that resolve user-entered data should not be recursively resolved as this may
	 * cause a security hole.
	 * </div>
	 *
	 * <p>
	 * When this method returns <jk>false</jk>, the resolved value is treated as literal text wherever it ends up:
	 * <ul>
	 * 	<li>If it is passed as an argument to another variable (e.g. <js>"$X{$Y{xxx}}"</js>), the value returned by the
	 * 		outer variable is not recursively resolved either when the literal text contains <js>'$'</js>.
	 * 	<li>Commas and backslashes in the literal text are not treated as argument separators or escapes by
	 * 		{@link MultipartVar}, {@link MultipartResolvingVar}, and {@link DefaultingVar} variables.
	 * </ul>
	 *
	 * @return <jk>true</jk> if resolved variables should be recursively resolved.
	 */
	protected boolean allowRecurse() {
		return true;
	}

	/**
	 * Returns <jk>true</jk> if this variable can be resolved in the specified session.
	 *
	 * <p>
	 * For example, some variable cannot resolve unless specific context or session objects are available.
	 *
	 * @param session The current session.
	 * @return <jk>true</jk> if this variable can be resolved in the specified session.
	 */
	protected boolean canResolve(VarResolverSession session) {
		return true;
	}

	/**
	 * The method called from {@link VarResolver}.
	 *
	 * <p>
	 * Can be overridden to intercept the request and do special handling.
	 * <br>Default implementation simply calls resolve(String).
	 *
	 * @param session The session object used for a single instance of a string resolution.
	 * @param arg The inside argument of the variable.
	 * @return The resolved value.
	 * @throws Exception Any exception can be thrown.
	 */
	protected String doResolve(VarResolverSession session, String arg) throws Exception {
		return resolve(session, arg);
	}

	/*
	 * Called instead of doResolve(VarResolverSession,String) when the argument contains literal text (output of
	 * variables that are not recursively resolved).
	 * The literal set contains the character positions of that text in the argument.
	 * Vars that split their argument override this so that literal text never adds or shifts arguments.
	 */
	String doResolve(VarResolverSession session, String arg, BitSet literal) throws Exception {
		return doResolve(session, arg);
	}

	/*
	 * Returns true if the closest declaration of the specified (VarResolverSession,String) method in this var's class
	 * hierarchy is in the specified class (i.e. a subclass has not overridden it).
	 */
	final boolean isDeclaredBy(Class<?> c, String methodName) {
		for (Class<?> k = getClass(); nn(k); k = k.getSuperclass()) {
			try {
				k.getDeclaredMethod(methodName, VarResolverSession.class, String.class);
				return k == c;
			} catch (@SuppressWarnings("unused") NoSuchMethodException e) {
				// Not declared at this level.
			}
		}
		return false;
	}

	/*
	 * Returns the position of the first comma in the string that is not part of the literal text, or -1.
	 */
	static int indexOfSeparator(String s, BitSet literal) {
		for (var i = s.indexOf(','); i != -1; i = s.indexOf(',', i + 1))
			if (! literal.get(i))
				return i;
		return -1;
	}

	/*
	 * Splits a comma-delimited argument the same way as StringUtils.splita(String), except that characters in
	 * the literal text are never treated as separators or escape characters.
	 * Returns null if the argument has no separator outside the literal text.
	 */
	static String[] splitArgs(String s, BitSet literal) {
		if (indexOfSeparator(s, literal) == -1)
			return null;
		var l = new ArrayList<String>();
		var sb = new StringBuilder();
		var escapeCount = 0;
		var len = s.length();
		for (var i = 0; i < len; i++) {
			var c = s.charAt(i);
			var lit = literal.get(i);
			if (! lit && c == ',' && escapeCount % 2 == 0) {
				l.add(sb.toString().trim());
				sb.setLength(0);
				escapeCount = 0;
				continue;
			}
			if (! lit && c == '\\' && i + 1 < len && ! literal.get(i + 1) && (s.charAt(i + 1) == '\\' || s.charAt(i + 1) == ',')) {
				// Unescape the next character, but count both characters for the separator check.
				sb.append(s.charAt(i + 1));
				if (s.charAt(i + 1) == '\\') {
					escapeCount += 2;
					i++;
					continue;
				}
				// An escaped comma is never a separator.
				escapeCount = 0;
				i++;
				continue;
			}
			sb.append(c);
			escapeCount = (! lit && c == '\\') ? escapeCount + 1 : 0;
		}
		l.add(sb.toString().trim());
		return l.toArray(new String[l.size()]);
	}

	/**
	 * Return the name of this variable.
	 *
	 * <p>
	 * For example, the system property variable returns <js>"S"</js> since the format of the variable is
	 * <js>"$S{system.property}"</js>.
	 *
	 * @return The name of this variable.
	 */
	protected String getName() { return name; }
}