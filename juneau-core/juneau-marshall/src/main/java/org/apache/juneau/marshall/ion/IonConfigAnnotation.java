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
package org.apache.juneau.marshall.ion;

import org.apache.juneau.commons.reflect.*;
import org.apache.juneau.commons.svl.*;
import org.apache.juneau.marshall.*;

/**
 * Utility classes and methods for the {@link IonConfig @IonConfig} annotation.
 *
 * <h2 class='section'>See Also:</h2><ul>
 * 	<li class='link'><a class="doclink" href="https://juneau.apache.org/docs/topics/Ion">Ion</a>
 * </ul>
 */
public class IonConfigAnnotation {

	/**
	 * Prevents instantiation.
	 */
	private IonConfigAnnotation() {}

	/**
	 * Applies {@link IonConfig} annotations to an {@link IonParser.Builder}.
	 */
	public static class ParserApply extends AnnotationApplier<IonConfig,IonParser.Builder> {

		/**
		 * Constructor.
		 *
		 * @param vr The resolver for resolving values in annotations.
		 * 	<br>Must not be <jk>null</jk>.
		 */
		public ParserApply(VarResolverSession vr) {
			super(IonConfig.class, IonParser.Builder.class, vr);
		}

		@Override
		public void apply(AnnotationInfo<IonConfig> ai, IonParser.Builder b) {
			IonConfig a = ai.inner();

			integer(a.maxLength(), "maxLength").ifPresent(b::maxLength);
		}
	}

	/**
	 * Applies {@link IonConfig} annotations to an {@link IonBinaryParser.Builder}.
	 */
	public static class BinaryParserApply extends AnnotationApplier<IonConfig,IonBinaryParser.Builder> {

		/**
		 * Constructor.
		 *
		 * @param vr The resolver for resolving values in annotations.
		 * 	<br>Must not be <jk>null</jk>.
		 */
		public BinaryParserApply(VarResolverSession vr) {
			super(IonConfig.class, IonBinaryParser.Builder.class, vr);
		}

		@Override
		public void apply(AnnotationInfo<IonConfig> ai, IonBinaryParser.Builder b) {
			IonConfig a = ai.inner();

			integer(a.maxLength(), "maxLength").ifPresent(b::maxLength);
			integer(a.maxSymbols(), "maxSymbols").ifPresent(b::maxSymbols);
		}
	}

	/**
	 * Applies {@link IonConfig} annotations to an {@link IonSerializer.Builder}.
	 */
	public static class SerializerApply extends AnnotationApplier<IonConfig,IonSerializer.Builder> {

		/**
		 * Constructor.
		 *
		 * @param vr The resolver for resolving values in annotations.
		 * 	<br>Must not be <jk>null</jk>.
		 */
		public SerializerApply(VarResolverSession vr) {
			super(IonConfig.class, IonSerializer.Builder.class, vr);
		}

		@Override
		public void apply(AnnotationInfo<IonConfig> ai, IonSerializer.Builder b) {
			IonConfig a = ai.inner();

			bool(a.addBeanTypes()).ifPresent(b::addBeanTypesIon);
		}
	}

	/**
	 * Applies {@link IonConfig} annotations to an {@link IonBinarySerializer.Builder}.
	 */
	public static class BinarySerializerApply extends AnnotationApplier<IonConfig,IonBinarySerializer.Builder> {

		/**
		 * Constructor.
		 *
		 * @param vr The resolver for resolving values in annotations.
		 * 	<br>Must not be <jk>null</jk>.
		 */
		public BinarySerializerApply(VarResolverSession vr) {
			super(IonConfig.class, IonBinarySerializer.Builder.class, vr);
		}

		@Override
		public void apply(AnnotationInfo<IonConfig> ai, IonBinarySerializer.Builder b) {
			IonConfig a = ai.inner();

			bool(a.addBeanTypes()).ifPresent(b::addBeanTypesIon);
		}
	}
}
