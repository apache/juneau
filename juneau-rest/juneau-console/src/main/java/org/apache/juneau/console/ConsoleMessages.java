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
package org.apache.juneau.console;

import java.util.*;

/**
 * Loads the console's bundled client strings ({@code Console.properties} and its translations).
 *
 * <p>
 * Unlike a plain {@link ResourceBundle#getBundle(String, Locale)} lookup, this loader never falls back to the JVM
 * default locale: a request for a language with no bundle resolves to the root (English) bundle, whatever the server's
 * own locale is.  Values are returned raw, with no {@code MessageFormat} processing, because the client substitutes
 * its own {@code {name}} placeholders.
 */
public final class ConsoleMessages {

	/** Base name of the bundled console strings. */
	public static final String BUNDLE = "org.apache.juneau.console.Console";

	private static final ResourceBundle.Control NO_FALLBACK = ResourceBundle.Control.getNoFallbackControl(ResourceBundle.Control.FORMAT_PROPERTIES);

	private final ResourceBundle rb;

	private ConsoleMessages(ResourceBundle rb) {
		this.rb = rb;
	}

	/**
	 * Loads the bundled console strings for a locale.
	 *
	 * @param locale The locale.  <jk>null</jk> means the root (English) bundle.
	 * @return The strings.
	 */
	public static ConsoleMessages bundled(Locale locale) {
		return load(BUNDLE, locale);
	}

	/**
	 * Loads any properties bundle without falling back to the JVM default locale.
	 *
	 * @param baseName The bundle base name.
	 * @param locale The locale.  <jk>null</jk> means the root bundle.
	 * @return The strings.
	 */
	public static ConsoleMessages load(String baseName, Locale locale) {
		return new ConsoleMessages(ResourceBundle.getBundle(baseName, locale == null ? Locale.ROOT : locale, ConsoleMessages.class.getClassLoader(), NO_FALLBACK));
	}

	/**
	 * Returns whether the bundle defines a key.
	 *
	 * @param key The key.
	 * @return <jk>true</jk> if defined.
	 */
	public boolean containsKey(String key) {
		return rb.containsKey(key);
	}

	/**
	 * Returns the raw value of a key.
	 *
	 * @param key The key.
	 * @return The value.
	 * @throws MissingResourceException If the key is not defined.
	 */
	public String getString(String key) {
		return rb.getString(key);
	}

	/**
	 * Returns every key defined by the bundle, including inherited ones.
	 *
	 * @return The keys.
	 */
	public Set<String> keySet() {
		return rb.keySet();
	}
}
