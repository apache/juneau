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
package org.apache.juneau.marshall.msgpack;

import org.apache.juneau.commons.reflect.*;
import org.apache.juneau.commons.svl.*;
import org.apache.juneau.marshall.*;

/**
 * Utility classes and methods for the {@link MsgPackConfig @MsgPackConfig} annotation.
 *
 * <h2 class='section'>See Also:</h2><ul>
 * 	<li class='link'><a class="doclink" href="https://juneau.apache.org/docs/topics/MessagePackSupport">MessagePack</a>
 * </ul>
 */
public class MsgPackConfigAnnotation {

	/**
	 * Prevents instantiation.
	 */
	private MsgPackConfigAnnotation() {}

	/**
	 * Applies {@link MsgPackConfig} annotations to a {@link MsgPackParser.Builder}.
	 */
	public static class ParserApply extends AnnotationApplier<MsgPackConfig,MsgPackParser.Builder> {

		/**
		 * Constructor.
		 *
		 * @param vr The resolver for resolving values in annotations.
		 * 	<br>Must not be <jk>null</jk>.
		 */
		public ParserApply(VarResolverSession vr) {
			super(MsgPackConfig.class, MsgPackParser.Builder.class, vr);
		}

		@Override
		public void apply(AnnotationInfo<MsgPackConfig> ai, MsgPackParser.Builder b) {
			MsgPackConfig a = ai.inner();

			integer(a.maxLength(), "maxLength").ifPresent(b::maxLength);
		}
	}

	/**
	 * Applies {@link MsgPackConfig} annotations to a {@link MsgPackSerializer.Builder}.
	 */
	public static class SerializerApply extends AnnotationApplier<MsgPackConfig,MsgPackSerializer.Builder> {

		/**
		 * Constructor.
		 *
		 * @param vr The resolver for resolving values in annotations.
		 * 	<br>Must not be <jk>null</jk>.
		 */
		public SerializerApply(VarResolverSession vr) {
			super(MsgPackConfig.class, MsgPackSerializer.Builder.class, vr);
		}

		@Override
		public void apply(AnnotationInfo<MsgPackConfig> ai, MsgPackSerializer.Builder b) {
			MsgPackConfig a = ai.inner();

			bool(a.addBeanTypes()).ifPresent(b::addBeanTypesMsgPack);
			bool(a.numberStringFallback()).ifPresent(b::numberStringFallback);
		}
	}
}