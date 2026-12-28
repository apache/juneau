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
package org.apache.juneau.petstore.console.pages;

import java.util.*;

import org.apache.juneau.marshall.cp.*;
import org.apache.juneau.petstore.console.*;

/**
 * Looks up a page label in the request language.
 *
 * <p>
 * Each label is a key of the {@code PetstoreConsoleResource} bundle.  The English text lives in the base bundle and
 * the other languages in the locale files beside it, so there is one source for every label.
 *
 * <h2 class='section'>Example:</h2>
 * <p class='bjava'>
 * 	String <jv>title</jv> = <jv>labels</jv>.text(<js>"petstore.accounts.title"</js>);
 * </p>
 */
@FunctionalInterface
public interface Labels {

	/**
	 * Returns the labels of a bundle.
	 *
	 * @param bundle The bundle, already narrowed to the request language.
	 * @return The label lookup.
	 */
	static Labels of(Messages bundle) {
		return bundle::getString;
	}

	/**
	 * Returns the labels in the root (English) language.
	 *
	 * <p>
	 * For pages and specs that are built once, outside any request.
	 *
	 * @return The label lookup.
	 */
	static Labels root() {
		return of(Messages.of(PetstoreConsoleResource.class).forLocale(Locale.ROOT));
	}

	/**
	 * Returns the label for a key.
	 *
	 * @param key The bundle key.
	 * @return The label text.
	 */
	String text(String key);
}
