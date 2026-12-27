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

/**
 * The toolkit packs each card type requires, plus the per-card {@code requires=} check.
 *
 * <p>
 * Built-in mappings: {@code datatables} &rarr; {@code "datatables-glue"}, {@code terminal} &rarr; {@code "terminal"}, {@code chart} &rarr; {@code "charts"}, {@code job-log} &rarr; {@code "joblog"}, {@code switcher} &rarr; {@code "switcher"}, {@code stat} &rarr; {@code "stat"}.  Apps append more through
 * {@code ConsoleFreemarkerMixin.Builder.cardRequires(...)}.
 */
final class CardRequirements {

	private final Map<String,List<String>> byType;
	private final ToolkitPackRegistry packs;

	private CardRequirements(Builder b, ToolkitPackRegistry packs) {
		var m = new LinkedHashMap<String,List<String>>();
		b.byType.forEach((type, names) -> m.put(type, List.copyOf(names)));
		byType = Map.copyOf(m);
		this.packs = packs;
	}

	static Builder create() {
		return new Builder();
	}

	/**
	 * @param type The card type ({@code html}, {@code datatables}, {@code terminal-view}, {@code terminal}, {@code switcher}).
	 * @return The packs the type requires, in order.
	 */
	List<String> forType(String type) {
		return byType.getOrDefault(type, List.of());
	}

	/**
	 * The packs one card requires: its type's packs, then its {@code requires=} packs, each once.
	 *
	 * @param type The card type.
	 * @param id The card id, for the message.
	 * @param requires The card's {@code requires=} pack names.
	 * @return The pack names, in order.
	 * @throws IllegalArgumentException If a {@code requires=} name is not a registered pack.
	 */
	List<String> forCard(String type, String id, List<String> requires) {
		return forCard(type, id, requires, List.of());
	}

	/**
	 * The packs one card requires: its type's packs, then the packs its handler derives from its body
	 * ({@code CardTypeHandler.requiredPacks}), then its {@code requires=} packs, each once.
	 *
	 * @param type The card type.
	 * @param id The card id, for the message.
	 * @param requires The card's {@code requires=} pack names.
	 * @param bodyPacks The packs the card's handler requires for this card's body.
	 * @return The pack names, in order.
	 * @throws IllegalArgumentException If a {@code requires=} or body pack name is not a registered pack.
	 */
	List<String> forCard(String type, String id, List<String> requires, List<String> bodyPacks) {
		for (var name : requires)
			if (! packs.contains(name))
				throw iaex("Unknown toolkit pack '%s' (<@card id='%s'> requires=).", name, id);
		for (var name : bodyPacks)
			if (! packs.contains(name))
				throw iaex("Unknown toolkit pack '%s' (<@card id='%s'> type '%s' requiredPacks).", name, id, type);
		var out = new LinkedHashSet<>(forType(type));
		out.addAll(bodyPacks);
		out.addAll(requires);
		return List.copyOf(out);
	}

	static final class Builder {

		final Map<String,List<String>> byType = new LinkedHashMap<>();

		Builder() {
			add("datatables", ToolkitPackRegistry.PACK_DATATABLES_GLUE);
			add("terminal", ToolkitPackRegistry.PACK_TERMINAL);
			add("chart", ToolkitPackRegistry.PACK_CHARTS);
			add("job-log", ToolkitPackRegistry.PACK_JOBLOG);
			add("switcher", ToolkitPackRegistry.PACK_SWITCHER);
			add("stat", ToolkitPackRegistry.PACK_STAT);
		}

		Builder add(String type, String...names) {
			byType.computeIfAbsent(type, k -> new ArrayList<>()).addAll(Arrays.asList(names));
			return this;
		}

		CardRequirements build(ToolkitPackRegistry packs) {
			byType.forEach((type, names) -> {
				for (var name : names)
					if (! packs.contains(name))
						throw iaex("Unknown toolkit pack '%s' (cardRequires for type '%s').", name, type);
			});
			return new CardRequirements(this, packs);
		}
	}
}
