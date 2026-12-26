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
package org.apache.juneau.console.test;

import static org.apache.juneau.commons.utils.Shorts.*;

import java.util.*;

import org.apache.juneau.console.*;

/**
 * Opt-outs and extra pairs for {@link PageContractAssert#hasNoA11yViolations(A11yOptions)}.
 *
 * <p>
 * An exemption silences one rule for one target (<c>card:&lt;id&gt;</c>, <c>slot:&lt;id&gt;</c> or
 * <c>path:&lt;contract path&gt;</c>, matched exactly as printed in the violation line). The reason is required, and an
 * exemption that matches no violation fails the assertion so stale opt-outs do not pile up.
 *
 * <p>
 * The checks read server-rendered HTML and the contract only, so they are a floor, not proof of conformance.
 *
 * <h2 class='section'>Example:</h2>
 * <p class='bjava'>
 * 	A11yOptions.<jsm>create</jsm>()
 * 		.skip(A11yRule.<jsf>THEME_CONTRAST</jsf>)
 * 		.exempt(A11yRule.<jsf>CONTROL_NAME</jsf>, <js>"card:legacy-map"</js>, <js>"third-party widget"</js>);
 * </p>
 */
public final class A11yOptions {

	/** One exemption. */
	record Exemption(A11yRule rule, String target, String reason) {}

	/** One extra contrast pair. */
	record Pair(String fg, String bg, double min) {}

	private final EnumSet<A11yRule> skipped = EnumSet.noneOf(A11yRule.class);
	private final List<Exemption> exemptions = new ArrayList<>();
	private final List<Pair> pairs = new ArrayList<>();
	private Theme theme;

	private A11yOptions() {}

	/**
	 * Creates options with every rule on and no exemptions.
	 *
	 * @return A new instance.
	 */
	public static A11yOptions create() {
		return new A11yOptions();
	}

	/**
	 * Disables rules for the whole page.
	 *
	 * @param rules The rules to disable.
	 * @return This object.
	 */
	public A11yOptions skip(A11yRule...rules) {
		skipped.addAll(Arrays.asList(rules));
		return this;
	}

	/**
	 * Exempts one target from one rule.
	 *
	 * @param rule The rule.
	 * @param target The target, as printed in the violation line.
	 * @param reason Why the exemption is acceptable. Required and non-blank.
	 * @return This object.
	 * @throws IllegalArgumentException If any argument is null or blank.
	 */
	public A11yOptions exempt(A11yRule rule, String target, String reason) {
		if (rule == null)
			throw iaex("exempt() requires a rule.");
		if (ib(target))
			throw iaex("exempt() requires a target for %s.", rule);
		if (ib(reason))
			throw iaex("exempt() requires a non-blank reason for %s on %s.", rule, target);
		exemptions.add(new Exemption(rule, target, reason));
		return this;
	}

	/**
	 * Adds a contrast pair checked in both schemes in addition to the default table.
	 *
	 * @param fg Foreground token name, for example <js>"--jc-text-muted"</js>.
	 * @param bg Background token name (must resolve to an opaque color).
	 * @param min Minimum ratio, greater than zero.
	 * @return This object.
	 * @throws IllegalArgumentException If a token name is blank or the minimum is not a finite positive number.
	 */
	public A11yOptions contrastPair(String fg, String bg, double min) {
		if (ib(fg) || ib(bg))
			throw iaex("contrastPair() requires two token names.");
		if (! Double.isFinite(min) || min <= 0)
			throw iaex("contrastPair() minimum must be a finite number greater than zero: %s.", min);
		pairs.add(new Pair(fg, bg, min));
		return this;
	}

	/**
	 * Supplies the theme for THEME_CONTRAST instead of resolving the contract's stock theme name.
	 *
	 * @param theme The theme, for example a custom {@link Theme}.
	 * @return This object.
	 */
	public A11yOptions theme(Theme theme) {
		this.theme = theme;
		return this;
	}

	boolean isSkipped(A11yRule rule) {
		return skipped.contains(rule);
	}

	Exemption match(A11yRule rule, String target) {
		for (var e : exemptions)
			if (e.rule() == rule && eq(e.target(), target))
				return e;
		return null;
	}

	List<Exemption> exemptions() {
		return exemptions;
	}

	List<Pair> pairs() {
		return pairs;
	}

	Theme theme() {
		return theme;
	}

	@Override
	public String toString() {
		var sb = new StringBuilder("A11yOptions[skip=").append(skipped);
		sb.append(", exempt=[");
		for (var i = 0; i < exemptions.size(); i++) {
			var e = exemptions.get(i);
			sb.append(i == 0 ? "" : ", ").append(e.rule()).append(' ').append(e.target()).append(" (").append(e.reason()).append(')');
		}
		return sb.append("], pairs=").append(pairs).append(']').toString();
	}
}
