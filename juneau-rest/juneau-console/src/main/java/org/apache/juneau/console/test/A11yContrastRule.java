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

import static org.apache.juneau.console.test.A11yContext.*;

import java.util.*;
import java.util.regex.*;
import java.util.stream.*;

import org.apache.juneau.console.*;

/**
 * THEME_CONTRAST: the default pair table (and any {@link A11yOptions#contrastPair} pairs) checked in the light and the
 * dark scheme of the contract's stock theme or of the theme given to {@link A11yOptions#theme(Theme)}.
 *
 * <p>
 * Foregrounds with alpha are composited over the background. Backgrounds must be opaque. Default pairs whose tokens a
 * scheme does not define are skipped; explicit pairs report an undefined token.
 */
final class A11yContrastRule {

	private static final Pattern PILL_BG = Pattern.compile("^--jc-pill-(.+)-bg$");
	private static final String CARD_BG = "--jc-card-bg";

	private A11yContrastRule() {}

	/** One pair to test. */
	record P(String fg, String bg, double min) {}

	static void run(A11yContext c) {
		var theme = c.options.theme();
		if (theme == null) {
			var name = str(map(c.contract.get("theme")).get("name"));
			if (name.isEmpty())
				name = "open";
			try {
				theme = ConsoleChromeMixin.stockTheme(name);
			} catch (IllegalArgumentException e) {
				c.report(A11yRule.THEME_CONTRAST, "path:theme", "theme '" + name + "' is not a stock theme; pass the Theme to hasThemeContrast(theme)");
				return;
			}
		}
		for (var dark : new boolean[]{false, true}) {
			var tokens = ContrastMath.scheme(theme, dark);
			var scheme = dark ? "dark" : "light";
			for (var p : defaultPairs(tokens))
				test(c, tokens, scheme, p, false);
			for (var p : c.options.pairs())
				test(c, tokens, scheme, new P(p.fg(), p.bg(), p.min()), true);
		}
	}

	/** The default table (spec 5.5) restricted to pairs whose two tokens resolve in this scheme. */
	static List<P> defaultPairs(Map<String,String> tokens) {
		var all = new ArrayList<P>();
		Stream.of("--jc-text", "--jc-text-soft", "--jc-text-muted", "--jc-link").map(fg -> new P(fg, CARD_BG, 4.5)).forEach(all::add);
		all.add(new P("--jc-text", "--jc-chrome-bg", 4.5));
		all.add(new P("--jc-text-muted", "--jc-chrome-bg", 4.5));
		for (var bg : List.of("--jc-btn-primary", "--jc-btn-primary-hover"))
			all.add(new P("--jc-white", bg, 4.5));
		all.add(new P(tokens.containsKey("--jc-danger-text") ? "--jc-danger-text" : "--jc-danger", CARD_BG, 4.5));
		all.add(new P(tokens.containsKey("--jc-success-text") ? "--jc-success-text" : "--jc-success", CARD_BG, 4.5));
		for (var k : tokens.keySet()) {
			var m = PILL_BG.matcher(k);
			if (m.matches())
				all.add(new P("--jc-pill-" + m.group(1) + "-text", k, 4.5));
		}
		all.add(new P("--jc-accent", CARD_BG, 3.0));
		return all.stream()
			.filter(p -> ContrastMath.resolve(tokens, p.fg()) != null && ContrastMath.resolve(tokens, p.bg()) != null)
			.toList();
	}

	private static void test(A11yContext c, Map<String,String> tokens, String scheme, P p, boolean explicit) {
		// The target names the whole pair and scheme, so an exemption for one pair never silences another that shares a color token.
		var target = "path:theme/" + p.fg() + "/" + p.bg() + "/" + scheme;
		var fg = ContrastMath.resolve(tokens, p.fg());
		var bg = ContrastMath.resolve(tokens, p.bg());
		if (fg == null || bg == null) {
			if (explicit)
				c.report(A11yRule.THEME_CONTRAST, target, (fg == null ? p.fg() : p.bg()) + " is not defined in the " + scheme + " scheme; define it or drop the pair");
			return;
		}
		double[] bgRgb;
		try {
			bgRgb = ContrastMath.rgb(bg);
		} catch (IllegalArgumentException e) {
			c.report(A11yRule.THEME_CONTRAST, target, p.bg() + " (" + scheme + ") is '" + bg + "', which is not an opaque color; use an opaque background");
			return;
		}
		double[] fgRgb;
		try {
			fgRgb = ContrastMath.over(fg, bgRgb);
		} catch (IllegalArgumentException e) {
			c.report(A11yRule.THEME_CONTRAST, target, p.fg() + " (" + scheme + ") is '" + fg + "', which is not a supported color; use #rgb, #rrggbb, rgb() or rgba()");
			return;
		}
		var ratio = ContrastMath.ratio(fgRgb, bgRgb);
		if (ratio < p.min())
			c.report(A11yRule.THEME_CONTRAST, target, p.fg() + " on " + p.bg() + " (" + scheme + ") is "
				+ String.format(Locale.ROOT, "%.2f", ratio) + ":1, below " + p.min() + ":1; adjust the theme token");
	}
}
