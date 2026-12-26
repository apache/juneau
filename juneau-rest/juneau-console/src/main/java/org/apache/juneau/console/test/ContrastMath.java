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

import java.io.*;
import java.nio.charset.*;
import java.util.*;
import java.util.concurrent.atomic.*;
import java.util.regex.*;
import java.util.stream.*;

import org.apache.juneau.console.*;

/**
 * WCAG 2 contrast arithmetic over the CSS color values console themes use, plus the helpers that turn a
 * {@link Theme} into the token map a browser would compute for the light or the dark scheme.
 *
 * <p>
 * Colors are four-element arrays <c>{r, g, b, a}</c> with <c>r,g,b</c> in 0-255 and <c>a</c> in 0-1. Supported
 * syntaxes: <c>#rgb</c>, <c>#rrggbb</c>, <c>#rrggbbaa</c>, <c>rgb(r,g,b)</c> and <c>rgba(r,g,b,a)</c>.
 */
@SuppressWarnings({
	"java:S8786" // Inputs are short theme token values and declarations, so backtracking is bounded.
})
public final class ContrastMath {

	private static final Pattern HEX = Pattern.compile("^#([0-9a-fA-F]{3,4}|[0-9a-fA-F]{6}|[0-9a-fA-F]{8})$");
	@SuppressWarnings({
		"java:S5843" // Fixed CSS rgb()/rgba() grammar; splitting the pattern would hide the shape it matches.
	})
	private static final Pattern RGBA = Pattern.compile(
		"^rgba?\\(\\s*([0-9.]+)\\s*,\\s*([0-9.]+)\\s*,\\s*([0-9.]+)\\s*(?:,\\s*([0-9.]+)\\s*)?\\)$");
	private static final Pattern VAR = Pattern.compile("^var\\(\\s*(--[a-z0-9-]+)\\s*\\)$");
	private static final Pattern DECL = Pattern.compile("^\\s*(--jc-[a-z0-9-]+)\\s*:\\s*([^;]+);", Pattern.MULTILINE);
	private static final Pattern COMMENT = Pattern.compile("/\\*.*?\\*/", Pattern.DOTALL);
	private static final String DARK_LAYER = "/org/apache/juneau/console/juneau-theme-dark.css";
	private static final int MAX_HOPS = 8;

	private static final AtomicReference<Map<String,String>> DARK = new AtomicReference<>();

	private ContrastMath() {}

	/**
	 * Parses a CSS color.
	 *
	 * @param css The value: <js>"#rgb"</js>, <js>"#rgba"</js>, <js>"#rrggbb"</js>, <js>"#rrggbbaa"</js>, <js>"rgb(r,g,b)"</js> or <js>"rgba(r,g,b,a)"</js>
	 * (channels up to 255, alpha up to 1).
	 * @return <c>{r, g, b, a}</c>.
	 * @throws IllegalArgumentException If the syntax is not supported.
	 */
	public static double[] parse(String css) {
		var s = ein(tr(css));
		var m = HEX.matcher(s);
		if (m.matches()) {
			var h = m.group(1);
			if (h.length() <= 4)
				h = h.chars().mapToObj(ch -> "" + (char)ch + (char)ch).collect(Collectors.joining());
			var a = h.length() == 8 ? Integer.parseInt(h.substring(6, 8), 16) / 255.0 : 1.0;
			return new double[]{Integer.parseInt(h.substring(0, 2), 16), Integer.parseInt(h.substring(2, 4), 16), Integer.parseInt(h.substring(4, 6), 16), a};
		}
		m = RGBA.matcher(s);
		if (m.matches()) {
			double[] out;
			try {
				out = new double[]{Double.parseDouble(m.group(1)), Double.parseDouble(m.group(2)), Double.parseDouble(m.group(3)),
					m.group(4) == null ? 1.0 : Double.parseDouble(m.group(4))};
			} catch (NumberFormatException e) {
				throw iaex("Unsupported color value: '%s'.", css);
			}
			if (out[0] > 255 || out[1] > 255 || out[2] > 255 || out[3] > 1)
				throw iaex("Color channel out of range in '%s'.", css);
			return out;
		}
		throw iaex("Unsupported color value: '%s'.", css);
	}

	/**
	 * Parses an opaque color.
	 *
	 * @param css The value.
	 * @return <c>{r, g, b}</c>.
	 * @throws IllegalArgumentException If the value is unsupported or has alpha below 1.
	 */
	public static double[] rgb(String css) {
		var c = parse(css);
		if (c[3] < 1.0)
			throw iaex("Color '%s' is not opaque; composite it with over(...) first.", css);
		return new double[]{c[0], c[1], c[2]};
	}

	/**
	 * Composites a (possibly translucent) foreground over an opaque background.
	 *
	 * @param fg The foreground CSS value.
	 * @param bg The opaque background <c>{r, g, b}</c>.
	 * @return The resulting opaque <c>{r, g, b}</c>.
	 */
	public static double[] over(String fg, double[] bg) {
		var c = parse(fg);
		var a = c[3];
		return new double[]{c[0] * a + bg[0] * (1 - a), c[1] * a + bg[1] * (1 - a), c[2] * a + bg[2] * (1 - a)};
	}

	/**
	 * Relative luminance of an opaque color.
	 *
	 * @param c <c>{r, g, b}</c>.
	 * @return The WCAG relative luminance.
	 */
	public static double luminance(double[] c) {
		return 0.2126 * channel(c[0]) + 0.7152 * channel(c[1]) + 0.0722 * channel(c[2]);
	}

	private static double channel(double v) {
		var s = v / 255.0;
		return s <= 0.03928 ? s / 12.92 : Math.pow((s + 0.055) / 1.055, 2.4);
	}

	/**
	 * Contrast ratio of two opaque colors.
	 *
	 * @param a <c>{r, g, b}</c>.
	 * @param b <c>{r, g, b}</c>.
	 * @return A value from 1 to 21.
	 */
	public static double ratio(double[] a, double[] b) {
		var la = luminance(a);
		var lb = luminance(b);
		return (Math.max(la, lb) + 0.05) / (Math.min(la, lb) + 0.05);
	}

	/**
	 * Resolves a token through <c>var(--x)</c> aliases.
	 *
	 * @param tokens The scheme's token map.
	 * @param name The token name, for example <js>"--jc-link"</js>.
	 * @return The literal value, or <jk>null</jk> if the token is absent, or the alias chain cycles or exceeds eight hops.
	 */
	public static String resolve(Map<String,String> tokens, String name) {
		var cur = name;
		for (var i = 0; i <= MAX_HOPS; i++) {
			var v = tokens.get(cur);
			if (v == null)
				return null;
			var m = VAR.matcher(v.trim());
			if (! m.matches())
				return v.trim();
			cur = m.group(1);
		}
		return null;
	}

	/**
	 * The classpath dark neutral layer as a token map.
	 *
	 * @return An unmodifiable map of <c>--jc-*</c> declarations.
	 */
	public static Map<String,String> darkLayer() {
		var d = DARK.get();
		if (d == null) {
			try (var in = ContrastMath.class.getResourceAsStream(DARK_LAYER)) {
				if (in == null)
					throw new IllegalStateException("missing classpath resource " + DARK_LAYER);
				var css = COMMENT.matcher(new String(in.readAllBytes(), StandardCharsets.UTF_8)).replaceAll("");
				var out = new LinkedHashMap<String,String>();
				var m = DECL.matcher(css);
				while (m.find())
					out.put(m.group(1), m.group(2).trim());
				d = u(out);
			} catch (IOException e) {
				throw new UncheckedIOException(e);
			}
			DARK.set(d);
		}
		return d;
	}

	/**
	 * Composes the token map a browser sees for a scheme.
	 *
	 * <p>
	 * Light: the theme's tokens, then its aliases. Dark: the theme's tokens, then the dark neutral layer, then the
	 * theme's dark tokens, then its aliases.
	 *
	 * @param theme The theme.
	 * @param dark <jk>true</jk> for the dark scheme.
	 * @return A new mutable map.
	 */
	public static Map<String,String> scheme(Theme theme, boolean dark) {
		var out = new LinkedHashMap<String,String>(theme.getTokens());
		if (dark) {
			out.putAll(darkLayer());
			out.putAll(theme.getDarkTokens());
		}
		out.putAll(theme.getAliases());
		return out;
	}
}
