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

import java.io.*;
import java.util.function.*;

/**
 * Compiled element of a {@link VarTemplate}.
 *
 * <p>
 * Three concrete subclasses cover the three top-level token types produced by the unified
 * tokenizer in {@link VarTemplateCompiler}:
 * <ul>
 * 	<li>{@link LiteralSegment} — fixed text appended verbatim.
 * 	<li>{@link VarRefSegment} — a {@code ${...}} reference; resolves the
 * 		captured {@link Var} (cached at compile time) against the session.
 * 	<li>{@link ExprSegment} — a {@code #{expression}}. Function dispatch
 * 		is wired by {@link VarTemplate}; bare segments are constructed by the compiler.
 * </ul>
 *
 * <p>
 * Segments are immutable and threadsafe. The compile-binding contract documented on
 * {@link VarTemplate} applies to the captured {@link Var} references in {@link VarRefSegment}.
 */
abstract sealed class TemplateSegment permits LiteralSegment, VarRefSegment, ExprSegment {

	/**
	 * Resolves this segment and appends the result to {@code out}.
	 *
	 * <p>
	 * Subclasses implement either this method or {@link #resolveTo(VarResolverSession, Writer)}
	 * — the default implementation of the other delegates here. Streamed-Var-bearing segments
	 * (only {@link VarRefSegment} for now) override the writer-based path to preserve the
	 * direct-streaming optimization that pre-existing in-place tokenization relied on.
	 *
	 * @param session The session to resolve against. Must not be {@code null}.
	 * @param out The buffer to append to. Must not be {@code null}.
	 */
	abstract void resolve(VarResolverSession session, StringBuilder out);

	/**
	 * Resolves this segment, passing value-bearing output through {@code encoder}.
	 *
	 * <p>
	 * Author text (literals, fall-through text) is appended unencoded.  The default implementation ignores the encoder.
	 *
	 * @param session The session to resolve against. Must not be {@code null}.
	 * @param out The buffer to append to. Must not be {@code null}.
	 * @param encoder The value encoder. Must not be {@code null}.
	 */
	void resolve(VarResolverSession session, StringBuilder out, UnaryOperator<String> encoder) {
		resolve(session, out);
	}

	/**
	 * Resolves this segment and writes the result directly to {@code w}.
	 *
	 * <p>
	 * Default implementation buffers via {@link #resolve(VarResolverSession, StringBuilder)};
	 * segments that wrap a streamed {@link Var} should override to write directly.
	 *
	 * @param session The session to resolve against.
	 * @param w The writer to append to.
	 * @throws IOException Thrown by the underlying stream.
	 */
	void resolveTo(VarResolverSession session, Writer w) throws IOException {
		var sb = new StringBuilder();
		resolve(session, sb);
		w.append(sb);
	}

	/**
	 * Resolves this segment as part of a var argument, recording which output is literal text.
	 *
	 * <p>
	 * Default implementation appends the output of {@link #resolve(VarResolverSession, StringBuilder)} as
	 * non-literal text.
	 *
	 * @param session The session to resolve against.  Must not be {@code null}.
	 * @param out The text to append to.  Must not be {@code null}.
	 */
	void resolveTracked(VarResolverSession session, TrackedText out) {
		var sb = new StringBuilder();
		resolve(session, sb);
		out.append(sb.toString(), false);
	}

	/**
	 * @return {@code true} if this segment contributes only fixed text (i.e. is a
	 *	 {@link LiteralSegment}).
	 */
	boolean isLiteral() { return false; }

	/**
	 * Helper used by {@link VarRefSegment} and {@link ExprSegment} to wrap arbitrary
	 * checked exceptions raised during dispatch in a {@link VarResolverException} carrying
	 * the failing var/function name and the surrounding template source for diagnostics.
	 *
	 * @param e The original exception.
	 * @param sourceFragment A short representation of the failing token (e.g. {@code "${X:...}"}).
	 * @param identifier The var prefix or function name.
	 * @return The wrapped exception (never returns; always throws).
	 */
	static VarResolverException wrapDispatchFailure(Exception e, String identifier, String sourceFragment) {
		if (e instanceof VarResolverException e2)
			return e2;
		throw new VarResolverException(e, "Problem occurred resolving variable '%s' in string '%s'", identifier, sourceFragment);
	}
}
