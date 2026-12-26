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
package org.apache.juneau.marshall.httppart;

import static org.apache.juneau.commons.utils.Shorts.*;

import org.apache.juneau.commons.conversion.*;
import org.apache.juneau.commons.httppart.*;

/**
 * Session object that lives for the duration of a single use of {@link SimplePartSerializer}.
 *
 * <h2 class='section'>Notes:</h2><ul>
 * 	<li class='warn'>This class is not thread safe and is typically discarded after one use.
 * </ul>
 *
 * <h2 class='section'>See Also:</h2><ul>
 * 	<li class='link'><a class="doclink" href="https://juneau.apache.org/docs/topics/HttpPartSerializersParsers">HTTP Part Serializers and Parsers</a>

 * </ul>
 */
public class SimplePartSerializerSession extends BaseHttpPartSerializerSession {
	@Override /* Overridden from PartSerializer */
	public String write(HttpPartType type, HttpPartSchema schema, Object value) {
		var s = BasicConverter.INSTANCE.to(value, String.class);
		// Header values must be a single line.
		if (type == HttpPartType.HEADER && nn(s) && (s.indexOf('\r') != -1 || s.indexOf('\n') != -1))
			throw iaex("Header value cannot contain line breaks.");
		return s;
	}
}