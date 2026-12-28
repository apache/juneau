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
package org.apache.juneau.marshall.javaprops;

import org.apache.juneau.commons.lang.*;
import org.apache.juneau.marshall.*;

/**
 * Metadata on classes specific to the Java properties serializers and parsers pulled from the {@link JavaProps @JavaProps} annotation on
 * the class.
 *
 * <h2 class='section'>See Also:</h2><ul>
 * 	<li class='link'><a class="doclink" href="https://juneau.apache.org/docs/topics/JavaProps">Java Properties</a>
 * </ul>
 */
public class JavaPropsClassMeta extends ExtendedClassMeta {

	private final JavaPropsCollapse collapseValues;

	/**
	 * Constructor.
	 *
	 * @param cm The class that this annotation is defined on.
	 * @param cp Java properties metadata provider (for finding information about other artifacts).
	 */
	public JavaPropsClassMeta(ClassMeta<?> cm, JavaPropsMetaProvider cp) {
		super(cm);

		// Annotations are visited closest declaration first, so the first configured value wins.
		var found = Holder.<JavaPropsCollapse>empty();
		cm.forEachAnnotation(JavaProps.class, x -> true, x -> {
			if (found.isEmpty() && x.collapseValues() != JavaPropsCollapse.NOT_SET)
				found.set(x.collapseValues());
		});
		collapseValues = found.orElse(JavaPropsCollapse.NOT_SET);
	}

	/**
	 * Returns the {@link JavaProps#collapseValues() @JavaProps(collapseValues)} setting on this class.
	 *
	 * <p>
	 * When the class and its parents declare the annotation, the closest declaration that is not
	 * {@link JavaPropsCollapse#NOT_SET} wins.
	 *
	 * @return The collapse setting, or {@link JavaPropsCollapse#NOT_SET} if none is declared.
	 */
	public JavaPropsCollapse getCollapseValues() {
		return collapseValues;
	}
}
