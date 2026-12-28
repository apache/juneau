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

import static org.apache.juneau.commons.utils.Shorts.*;

import java.lang.annotation.*;

import org.apache.juneau.commons.*;

/**
 * Utility classes and methods for the {@link JavaProps @JavaProps} annotation.
 *
 * <h2 class='section'>See Also:</h2><ul>
 * 	<li class='link'><a class="doclink" href="https://juneau.apache.org/docs/topics/JavaProps">Java Properties</a>
 * </ul>
 */
public class JavaPropsAnnotation {

	/**
	 * Prevents instantiation.
	 */
	private JavaPropsAnnotation() {}

	/**
	 * Builder class.
	 *
	 * <h2 class='section'>See Also:</h2><ul>
	 * 	<li class='jm'>{@link org.apache.juneau.marshall.MarshallingContext.Builder#annotations(Annotation...)}
	 * </ul>
	 */
	public static class Builder extends AnnotationObject.Builder {

		private String[] description = {};
		private JavaPropsCollapse collapseValues = JavaPropsCollapse.NOT_SET;

		/**
		 * Constructor.
		 */
		protected Builder() {
			super(JavaProps.class);
		}

		/**
		 * Instantiates a new {@link JavaProps @JavaProps} object initialized with this builder.
		 *
		 * @return A new {@link JavaProps @JavaProps} object.
		 */
		public JavaProps build() {
			return new Object(this);
		}

		/**
		 * Sets the description property on this annotation.
		 *
		 * @param value The new value for this property.
		 * @return This object.
		 */
		public Builder description(String...value) {
			description = value;
			return this;
		}

		/**
		 * Sets the {@link JavaProps#collapseValues() collapseValues} property on this annotation.
		 *
		 * @param value The new value for this property.
		 * @return This object.
		 */
		public Builder collapseValues(JavaPropsCollapse value) {
			collapseValues = value;
			return this;
		}
	}

	@SuppressWarnings({
		"java:S2160" // equals() inherited from AnnotationObject compares all annotation interface methods; subclass fields are accessed via those methods
	})
	private static class Object extends AnnotationObject implements JavaProps {

		private final String[] description;
		private final JavaPropsCollapse collapseValues;

		Object(JavaPropsAnnotation.Builder b) {
			super(b);
			this.description = cp(b.description);
			this.collapseValues = b.collapseValues;
		}

		@Override /* Overridden from annotation */
		public String[] description() {
			return description;
		}

		@Override /* Overridden from annotation */
		public JavaPropsCollapse collapseValues() {
			return collapseValues;
		}
	}

	/** Default value */
	public static final JavaProps DEFAULT = create().build();

	/**
	 * Instantiates a new builder for this class.
	 *
	 * @return A new builder object.
	 */
	public static Builder create() {
		return new Builder();
	}
}
