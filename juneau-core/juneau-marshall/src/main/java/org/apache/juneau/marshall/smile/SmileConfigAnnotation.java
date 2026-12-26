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
package org.apache.juneau.marshall.smile;

import org.apache.juneau.commons.reflect.*;
import org.apache.juneau.commons.svl.*;
import org.apache.juneau.marshall.*;

/**
 * Utility classes and methods for the {@link SmileConfig @SmileConfig} annotation.
 *
 * <h2 class='section'>See Also:</h2><ul>
 * 	<li class='link'><a class="doclink" href="https://juneau.apache.org/docs/topics/Smile">Smile</a>
 * </ul>
 */
public class SmileConfigAnnotation {

	/**
	 * Prevents instantiation.
	 */
	private SmileConfigAnnotation() {}

	/**
	 * Applies {@link SmileConfig} annotations to a {@link SmileParser.Builder}.
	 */
	public static class ParserApply extends AnnotationApplier<SmileConfig,SmileParser.Builder> {

		/**
		 * Constructor.
		 *
		 * @param vr The resolver for resolving values in annotations.
		 * 	<br>Must not be <jk>null</jk>.
		 */
		public ParserApply(VarResolverSession vr) {
			super(SmileConfig.class, SmileParser.Builder.class, vr);
		}

		@Override
		public void apply(AnnotationInfo<SmileConfig> ai, SmileParser.Builder b) {
			SmileConfig a = ai.inner();

			integer(a.maxLength(), "maxLength").ifPresent(b::maxLength);
		}
	}

	/**
	 * Applies {@link SmileConfig} annotations to a {@link SmileSerializer.Builder}.
	 */
	public static class SerializerApply extends AnnotationApplier<SmileConfig,SmileSerializer.Builder> {

		/**
		 * Constructor.
		 *
		 * @param vr The resolver for resolving values in annotations.
		 * 	<br>Must not be <jk>null</jk>.
		 */
		public SerializerApply(VarResolverSession vr) {
			super(SmileConfig.class, SmileSerializer.Builder.class, vr);
		}

		@Override
		public void apply(AnnotationInfo<SmileConfig> ai, SmileSerializer.Builder b) {
			SmileConfig a = ai.inner();

			bool(a.addBeanTypes()).ifPresent(b::addBeanTypesSmile);
			bool(a.sharedNames()).ifPresent(b::sharedNames);
			bool(a.sharedStrings()).ifPresent(b::sharedStrings);
			bool(a.rawBinary()).ifPresent(b::rawBinary);
			bool(a.endMarker()).ifPresent(b::endMarker);
		}
	}
}
