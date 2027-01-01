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
package org.apache.juneau.marshall.json;

import org.apache.juneau.commons.reflect.*;
import org.apache.juneau.commons.svl.*;
import org.apache.juneau.marshall.*;

/**
 * Utility classes and methods for the {@link JsonConfig @JsonConfig} annotation.
 *
 * <h2 class='section'>See Also:</h2><ul>
 * 	<li class='link'><a class="doclink" href="https://juneau.apache.org/docs/topics/JsonSupport">JSON</a>
 * </ul>
 */
@SuppressWarnings({
	"rawtypes" // Raw types required for reflective annotation application.
})
public class JsonConfigAnnotation {

	/**
	 * Prevents instantiation.
	 */
	private JsonConfigAnnotation() {}

	/**
	 * Applies {@link JsonConfig} annotations to a {@link JsonParser.Builder}.
	 */
	public static class ParserApply extends AnnotationApplier<JsonConfig,JsonParser.Builder> {

		/**
		 * Constructor.
		 *
		 * @param vr The resolver for resolving values in annotations.
		 * 	<br>Must not be <jk>null</jk>.
		 */
		public ParserApply(VarResolverSession vr) {
			super(JsonConfig.class, JsonParser.Builder.class, vr);
		}

		@Override
		public void apply(AnnotationInfo<JsonConfig> ai, JsonParser.Builder b) {
			JsonConfig a = ai.inner();

			bool(a.validateEnd()).ifPresent(b::validateEnd);
			bool(a.allowComments()).ifPresent(b::allowComments);
		}
	}

	/**
	 * Applies {@link JsonConfig} annotations to a {@link JsonSerializer.Builder}.
	 */
	public static class SerializerApply extends AnnotationApplier<JsonConfig,JsonSerializer.Builder> {

		/**
		 * Constructor.
		 *
		 * @param vr The resolver for resolving values in annotations.
		 * 	<br>Must not be <jk>null</jk>.
		 */
		public SerializerApply(VarResolverSession vr) {
			super(JsonConfig.class, JsonSerializer.Builder.class, vr);
		}

		@Override
		public void apply(AnnotationInfo<JsonConfig> ai, JsonSerializer.Builder b) {
			JsonConfig a = ai.inner();

			bool(a.addBeanTypes()).ifPresent(b::addBeanTypesJson);
			bool(a.escapeSolidus()).ifPresent(b::escapeSolidus);
			bool(a.numberStringFallback()).ifPresent(b::numberStringFallback);
		}
	}
}