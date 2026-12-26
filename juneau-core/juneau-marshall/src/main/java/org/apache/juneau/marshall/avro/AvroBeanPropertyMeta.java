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

import org.apache.juneau.commons.bean.*;
import org.apache.juneau.marshall.*;

/**
 * Metadata on bean properties specific to the Avro serializers and parsers pulled from the {@link Avro @Avro}
 * annotation on the bean property.
 *
 * <h2 class='section'>See Also:</h2><ul>
 * 	<li class='link'><a class="doclink" href="https://juneau.apache.org/docs/topics/Avro">Avro</a>
 * </ul>
 */
public class AvroBeanPropertyMeta extends ExtendedBeanPropertyMeta {

	/**
	 * Default instance.
	 */
	public static final AvroBeanPropertyMeta DEFAULT = new AvroBeanPropertyMeta();

	/**
	 * Constructor.
	 *
	 * @param bpm The metadata of the bean property of this additional metadata.
	 * @param cp Avro metadata provider (for finding information about other artifacts).
	 */
	@SuppressWarnings({
		"java:S1172" // The provider parameter is part of the meta-constructor signature used by the metadata factory.
	})
	public AvroBeanPropertyMeta(BeanPropertyMeta bpm, AvroMetaProvider cp) {
		super(bpm);
	}

	private AvroBeanPropertyMeta() {
		super(null);
	}
}
