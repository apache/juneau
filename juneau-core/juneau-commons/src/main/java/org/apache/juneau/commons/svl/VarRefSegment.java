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
import java.util.*;
import java.util.function.*;

/**
 * A {@link TemplateSegment} that resolves a {@code ${...}} reference.
 *
 * <p>
 * The captured {@link Var} reference is resolved at compile time against the bound
 * {@link VarResolver}'s var registry — one map lookup per compiled template, zero per resolve.
 * The body is itself a {@link VarTemplate}, so nested {@code ${...}} /
 * {@code #{...}} markers compose naturally.
 *
 * <h5 class='section'>Resolve-time behavior:</h5>
 * <ol>
 * 	<li>Verify the cached {@link Var} can resolve in the supplied session
 * 		({@link Var#canResolve(VarResolverSession)}). If not, emit the pre-computed
 * 		{@link #fallthrough} text and return.
 * 	<li>Resolve the body — recursively if {@link Var#allowNested()} and the body contains nested
 * 		markers; raw source otherwise.
 * 	<li>Dispatch to {@link Var#doResolve(VarResolverSession, String)} (or, for streamed
 * 		{@link Var}s, {@link Var#resolveTo(VarResolverSession, Writer, String)}).
 * 	<li>If the resolver allows recursion ({@link Var#allowRecurse()}) and the result contains
 * 		further variable markers, post-resolve via {@link VarResolverSession#resolve(String)}, unless the body
 * 		contained literal text with a {@code '$'} (see {@link TrackedText}).
 * </ol>
 *
 * <p>
 * For the {@code ${...}} shortcut, the body's source string has the first top-level {@code ':'}
 * rewritten to {@code ','} <i>at compile time</i> so the body matches {@link DefaultingVar}'s
 * {@code key,default} separator. The cached var resolves to the empty-name var if registered
 * (legacy back-compat) else falls back to {@code PropertyVar} ({@code "P"}).
 */
final class VarRefSegment extends TemplateSegment {

	/**
	 * The {@link Var} resolved at compile time. {@code null} only when the prefix did not match
	 * any registered var (in which case {@link #fallthrough} carries the verbatim original
	 * text).
	 */
	private final Var cachedVar;

	/** The raw prefix from the source (e.g. {@code "X"} for {@code ${X:...}}, {@code ""} for {@code ${...}}). */
	private final String prefix;

	/** The compiled body (nested markers pre-tokenized). */
	private final VarTemplate body;

	/**
	 * {@code true} if the body contained any {@code {}} during outer state-machine collection —
	 * equivalent to the legacy tokenizer's {@code hasInternalVar} flag. Drives whether
	 * {@link #resolve(VarResolverSession, StringBuilder)} re-resolves the body via
	 * {@link VarTemplate#resolve(VarResolverSession)} or passes the raw source verbatim. Match
	 * for the legacy {@code (hasInternalVar && r.allowNested() ? resolve(varVal) : varVal)}
	 * branch.
	 */
	private final boolean hasInternalVar;

	/**
	 * Pre-computed fallthrough text — the verbatim {@code ${X:...}} fragment, with inner
	 * {@code \\}, {@code \$}, {@code \{}, {@code \}} escapes already unescaped. Used when the
	 * cached var is {@code null} or {@link Var#canResolve(VarResolverSession)} returns false.
	 */
	private final String fallthrough;

	VarRefSegment(Var cachedVar, String prefix, VarTemplate body, boolean hasInternalVar, String fallthrough) {
		this.cachedVar = cachedVar;
		this.prefix = prefix;
		this.body = body;
		this.hasInternalVar = hasInternalVar;
		this.fallthrough = fallthrough;
	}

	/**
	 * @return The compiled body. Useful for compile-time inspection (e.g. stable-value folding
	 *	 via stable-value folding).
	 */
	VarTemplate body() { return body; }

	/** @return The cached {@link Var}, or {@code null} if unregistered at compile time. */
	Var cachedVar() { return cachedVar; }

	@Override
	void resolve(VarResolverSession session, StringBuilder out) {
		var v = effectiveVar(session);
		if (v == null || session.isScriptStyleRefused(prefix)) {
			out.append(fallthrough);
			return;
		}
		try {
			out.append(resolveReplacement(session, v).text());
		} catch (Exception e) {
			throw wrapDispatchFailure(e, prefix, sourceFragment());
		}
	}

	@Override
	void resolveTracked(VarResolverSession session, TrackedText out) {
		var v = effectiveVar(session);
		if (v == null || session.isScriptStyleRefused(prefix)) {
			out.append(fallthrough, false);
			return;
		}
		try {
			var r = resolveReplacement(session, v);
			out.append(r.text(), r.literal());
		} catch (Exception e) {
			throw wrapDispatchFailure(e, prefix, sourceFragment());
		}
	}

	@Override
	void resolve(VarResolverSession session, StringBuilder out, UnaryOperator<String> encoder) {
		var v = effectiveVar(session);
		if (v == null || session.isScriptStyleRefused(prefix)) {
			out.append(fallthrough);
			return;
		}
		try {
			out.append(encoder.apply(resolveReplacement(session, v).text()));
		} catch (Exception e) {
			throw wrapDispatchFailure(e, prefix, sourceFragment());
		}
	}

	@Override
	@SuppressWarnings({
		"resource" // The counting wrapper only counts; the caller owns and closes the underlying writer.
	})
	void resolveTo(VarResolverSession session, Writer w) throws IOException {
		var v = effectiveVar(session);
		if (v == null || session.isScriptStyleRefused(prefix)) {
			w.write(fallthrough);
			return;
		}
		try {
			if (v.streamed && ! session.isHtmlDocEncode()) {
				var varVal = (hasInternalVar && v.allowNested()) ? body.resolve(session) : body.getSource();
				var cw = new CountingWriter(w);
				v.resolveTo(session, cw, varVal);
				session.charge(cw.count);
				return;
			}
			w.write(resolveReplacement(session, v).text());
		} catch (IOException e) {
			throw e;
		} catch (Exception e) {
			throw wrapDispatchFailure(e, prefix, sourceFragment());
		}
	}

	/**
	 * A resolved replacement.
	 *
	 * @param text The replacement text.
	 * @param literal Whether the text is literal text (see {@link TrackedText}).
	 */
	private record Replacement(String text, boolean literal) {}

	/**
	 * Resolves this var's replacement text, then XML-escapes it when HTML-doc chrome encoding is on
	 * and the var is not an HTML-passthrough ({@code $W}, {@code $C}, {@code $RS}).
	 *
	 * <p>
	 * The replacement is literal text if the var does not allow recursion or its argument contained literal text.
	 * It is not re-resolved when the argument contained literal text with a {@code '$'}.
	 */
	private Replacement resolveReplacement(VarResolverSession session, Var v) throws Exception {
		String varVal;
		BitSet literal = null;
		var literalDollar = false;
		if (hasInternalVar && v.allowNested()) {
			var t = new TrackedText();
			body.resolveTracked(session, t);
			varVal = t.toString();
			literal = t.literal();
			literalDollar = t.hasLiteralDollar();
		} else {
			varVal = body.getSource();
		}
		var isLiteral = ! v.allowRecurse() || literal != null;
		String replacement;
		if (v.streamed) {
			var sw = new StringWriter();
			v.resolveTo(session, sw, varVal);
			replacement = sw.toString();
		} else {
			replacement = literal == null ? v.doResolve(session, varVal) : v.doResolve(session, varVal, literal);
			if (replacement == null)
				replacement = "";
			if (replacement.indexOf('$') != -1 && v.allowRecurse() && ! literalDollar) {
				var t = session.resolveRecursive(replacement);
				replacement = t.toString();
				isLiteral |= t.hasLiteral();
			}
		}
		session.charge(replacement.length());
		return new Replacement(session.applyHtmlDocChromeEncoding(prefix, replacement), isLiteral);
	}

	/**
	 * Returns the effective {@link Var} for this segment in the given session, or {@code null}
	 * if no var can resolve it.
	 *
	 * <p>
	 * Honors {@link Var#canResolve(VarResolverSession)} the same way the legacy in-place
	 * tokenizer's {@link VarResolverSession#getVar(String)} did — a var registered but unable
	 * to resolve in this session is treated as if not registered (fallthrough).
	 */
	private Var effectiveVar(VarResolverSession session) {
		var v = cachedVar;
		if (v == null)
			return null;
		return v.canResolve(session) ? v : null;
	}

	/** The original {@code ${...}} source fragment (escapes removed) for diagnostic messages. */
	private String sourceFragment() {
		return fallthrough;
	}

	/** Counts the characters written through it so streamed output is charged against the work budget. */
	private static final class CountingWriter extends Writer {
		@SuppressWarnings({
			"resource" // The underlying writer is owned and closed by the caller.
		})
		private final Writer w;
		int count;

		CountingWriter(Writer w) {
			this.w = w;
		}

		@Override
		public void write(char[] cbuf, int off, int len) throws IOException {
			count += len;
			if (count > VarResolverSession.MAX_OUTPUT_CHARS)
				throw new VarResolverException("Variable resolution work limit exceeded (%s characters).", VarResolverSession.MAX_OUTPUT_CHARS);
			w.write(cbuf, off, len);
		}

		@Override
		public void flush() throws IOException {
			w.flush();
		}

		@Override
		public void close() throws IOException {
			// The underlying writer is owned by the caller.
		}
	}
}
