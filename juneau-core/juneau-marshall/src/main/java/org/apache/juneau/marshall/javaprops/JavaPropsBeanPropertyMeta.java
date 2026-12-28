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

import org.apache.juneau.commons.bean.*;
import org.apache.juneau.marshall.*;

/**
 * Metadata on bean properties specific to the Java properties serializers and parsers pulled from the {@link JavaProps @JavaProps}
 * annotation on the bean property.
 *
 * <h2 class='section'>See Also:</h2><ul>
 * 	<li class='link'><a class="doclink" href="https://juneau.apache.org/docs/topics/JavaProps">Java Properties</a>
 * </ul>
 */
public class JavaPropsBeanPropertyMeta extends ExtendedBeanPropertyMeta {

	private final JavaPropsCollapse collapseValues;

	/**
	 * Default instance.
	 */
	public static final JavaPropsBeanPropertyMeta DEFAULT = new JavaPropsBeanPropertyMeta();

	/**
	 * Constructor.
	 *
	 * @param bpm The metadata of the bean property of this additional metadata.
	 * @param cp Java properties metadata provider (for finding information about other artifacts).
	 */
	public JavaPropsBeanPropertyMeta(BeanPropertyMeta bpm, JavaPropsMetaProvider cp) {
		super(bpm);

		// The stream covers the field, getter and setter, closest declaration first; the first configured value wins.
		collapseValues = bpm.getAnnotations(JavaProps.class)
			.map(x -> x.inner().collapseValues())
			.filter(x -> x != JavaPropsCollapse.NOT_SET)
			.findFirst()
			.orElse(JavaPropsCollapse.NOT_SET);
	}

	private JavaPropsBeanPropertyMeta() {
		super(null);
		collapseValues = JavaPropsCollapse.NOT_SET;
	}

	/**
	 * Returns the {@link JavaProps#collapseValues() @JavaProps(collapseValues)} setting on this bean property.
	 *
	 * <p>
	 * The annotation is looked up on the field, getter and setter of the property.
	 *
	 * @return The collapse setting, or {@link JavaPropsCollapse#NOT_SET} if none is declared.
	 */
	public JavaPropsCollapse getCollapseValues() {
		return collapseValues;
	}
}
