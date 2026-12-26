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
package org.apache.juneau.marshall.avro;

import static org.apache.juneau.commons.utils.Shorts.*;

import org.apache.juneau.commons.reflect.*;
import org.apache.juneau.commons.svl.*;
import org.apache.juneau.marshall.*;

/**
 * Utility classes and methods for the {@link AvroConfig @AvroConfig} annotation.
 *
 * <h2 class='section'>See Also:</h2><ul>
 * 	<li class='link'><a class="doclink" href="https://juneau.apache.org/docs/topics/Avro">Avro</a>
 * </ul>
 */
public class AvroConfigAnnotation {

	/**
	 * Prevents instantiation.
	 */
	private AvroConfigAnnotation() {}

	/**
	 * Applies {@link AvroConfig} annotations to a {@link AvroParser.Builder}.
	 */
	public static class ParserApply extends AnnotationApplier<AvroConfig,AvroParser.Builder> {

		/**
		 * Constructor.
		 *
		 * @param vr The resolver for resolving values in annotations.
		 * 	<br>Must not be <jk>null</jk>.
		 */
		public ParserApply(VarResolverSession vr) {
			super(AvroConfig.class, AvroParser.Builder.class, vr);
		}

		@Override
		public void apply(AnnotationInfo<AvroConfig> ai, AvroParser.Builder b) {
			AvroConfig a = ai.inner();

			integer(a.maxLength(), "maxLength").ifPresent(b::maxLength);
			integer(a.maxElements(), "maxElements").ifPresent(b::maxElements);
			integer(a.maxSchemaLength(), "maxSchemaLength").ifPresent(b::maxSchemaLength);
			string(a.nullKeyString()).ifPresent(b::nullKeyString);
		}
	}

	/**
	 * Applies {@link AvroConfig} annotations to a {@link AvroSerializer.Builder}.
	 */
	public static class SerializerApply extends AnnotationApplier<AvroConfig,AvroSerializer.Builder> {

		/**
		 * Constructor.
		 *
		 * @param vr The resolver for resolving values in annotations.
		 * 	<br>Must not be <jk>null</jk>.
		 */
		public SerializerApply(VarResolverSession vr) {
			super(AvroConfig.class, AvroSerializer.Builder.class, vr);
		}

		@Override
		public void apply(AnnotationInfo<AvroConfig> ai, AvroSerializer.Builder b) {
			AvroConfig a = ai.inner();

			bool(a.addBeanTypes()).ifPresent(b::addBeanTypesAvro);
			string(a.codec()).ifPresent(x -> b.codec(AvroCodec.valueOf(uc(x))));
			integer(a.blockSize(), "blockSize").ifPresent(b::blockSize);
			string(a.nullKeyString()).ifPresent(b::nullKeyString);
		}
	}
}
