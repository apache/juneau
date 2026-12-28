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

import org.apache.juneau.commons.reflect.*;
import org.apache.juneau.commons.svl.*;
import org.apache.juneau.marshall.*;

/**
 * Utility classes and methods for the {@link JavaPropsConfig @JavaPropsConfig} annotation.
 *
 * <h2 class='section'>See Also:</h2><ul>
 * 	<li class='link'><a class="doclink" href="https://juneau.apache.org/docs/topics/JavaProps">Java Properties</a>
 * </ul>
 */
public class JavaPropsConfigAnnotation {

	/**
	 * Prevents instantiation.
	 */
	private JavaPropsConfigAnnotation() {}

	/**
	 * Applies {@link JavaPropsConfig} annotations to a {@link JavaPropsParser.Builder}.
	 */
	public static class ParserApply extends AnnotationApplier<JavaPropsConfig,JavaPropsParser.Builder> {

		/**
		 * Constructor.
		 *
		 * @param vr The resolver for resolving values in annotations.
		 * 	<br>Must not be <jk>null</jk>.
		 */
		public ParserApply(VarResolverSession vr) {
			super(JavaPropsConfig.class, JavaPropsParser.Builder.class, vr);
		}

		@Override
		public void apply(AnnotationInfo<JavaPropsConfig> ai, JavaPropsParser.Builder b) {
			JavaPropsConfig a = ai.inner();

			integer(a.maxLineLength(), "maxLineLength").ifPresent(b::maxLineLength);
			integer(a.maxKeyLength(), "maxKeyLength").ifPresent(b::maxKeyLength);
		}
	}

	/**
	 * Applies {@link JavaPropsConfig} annotations to a {@link JavaPropsSerializer.Builder}.
	 */
	public static class SerializerApply extends AnnotationApplier<JavaPropsConfig,JavaPropsSerializer.Builder> {

		/**
		 * Constructor.
		 *
		 * @param vr The resolver for resolving values in annotations.
		 * 	<br>Must not be <jk>null</jk>.
		 */
		public SerializerApply(VarResolverSession vr) {
			super(JavaPropsConfig.class, JavaPropsSerializer.Builder.class, vr);
		}

		@Override
		public void apply(AnnotationInfo<JavaPropsConfig> ai, JavaPropsSerializer.Builder b) {
			JavaPropsConfig a = ai.inner();

			bool(a.asciiEscape()).ifPresent(b::asciiEscape);
			bool(a.spacedSeparator()).ifPresent(b::spacedSeparator);
			bool(a.collapseValues()).ifPresent(b::collapseValues);
		}
	}
}
