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
package org.apache.juneau.console.freemarker;

import static org.apache.juneau.commons.utils.Shorts.*;

import java.util.*;

import org.apache.juneau.console.*;
import org.apache.juneau.console.views.*;
import org.apache.juneau.marshall.collections.*;

/**
 * The built-in {@code stat} card type: a JSON5 body holding one KPI trend (a {@code value}, a {@code series}, a
 * {@code prior}, a {@code polarity} and so on), or a {@code src} that supplies them.  {@code juneau-stat.js} renders it.
 * The body is validated with {@link TrendWire#problem(Map, boolean)}, the check {@link StatDef} also runs.
 *
 * <h2 class='section'>Example:</h2>
 * <p class='bcode'>
 * 	&lt;@card type="stat" id="orders" title="Orders"&gt;
 * 	{ series: [ 10, 12, 15, 18 ], polarity: 'higher' }
 * 	&lt;/@card&gt;
 * </p>
 */
public final class StatCardType implements CardTypeHandler {

	/** Public no-arg constructor, required by {@link java.util.ServiceLoader}. */
	public StatCardType() {
		// No state; instantiated by ServiceLoader.
	}

	@Override
	public String type() {
		return "stat";
	}

	@Override
	public JsonMap toFragment(CardSource source) {
		if (! source.hasJsonBody())
			throw source.error("E-79: type='stat' requires a JSON5 body.");
		var body = source.json();
		var problem = TrendWire.problem(body, true);
		if (nn(problem))
			throw source.error("E-79: type='stat': %s", problem);
		if (! TrendWire.hasData(body) && ib(source.src()))
			throw source.error("E-79: type='stat' needs a value, a series or a src.");
		var frag = new JsonMap();
		for (var e : body.entrySet())
			if (! eq("visibleWhen", e.getKey()))
				frag.put(e.getKey(), e.getValue());
		return frag;
	}
}
