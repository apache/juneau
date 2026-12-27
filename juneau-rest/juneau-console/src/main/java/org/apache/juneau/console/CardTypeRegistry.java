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
package org.apache.juneau.console;

import static org.apache.juneau.commons.utils.Shorts.*;

import java.util.*;

import org.apache.juneau.commons.http.*;
import org.apache.juneau.marshall.collections.*;

/**
 * The open set of server-side card type handlers. {@link #standard()} holds the built-ins ({@code html}),
 * every {@link CardTypeHandler} found through {@link java.util.ServiceLoader} (this is how
 * console-ui-freemarker contributes {@code datatables} and {@code terminal}), and falls back to the
 * generic passthrough for unknown types. {@link #standard()} is immutable; a host that adds its own types
 * works on a {@link #copy()}, so one host's types never leak into another's.
 *
 * <h2 class='section'>Example:</h2>
 * <p class='bjava'>
 *   CardTypeRegistry <jv>r</jv> = CardTypeRegistry.<jsm>standard</jsm>().copy()
 *     .add(<jk>new</jk> KpiCardType())          <jc>// E-21 bad name, E-22 reserved, E-20 duplicate</jc>
 *     .build();
 *   JsonMap <jv>card</jv> = <jv>r</jv>.toCard(<jv>source</jv>);   <jc>// base keys + fragment, reserved-key check</jc>
 * </p>
 */
@SuppressWarnings({
	"java:S1192" // Repeated literals are contract wire keys; named constants would obscure the contract shape.
})
public final class CardTypeRegistry {

	/**
	 * Reserved type names: {@code html} (built in), {@code datatables}, {@code terminal-view},
	 * {@code terminal}, {@code chart}, {@code job-log}, {@code switcher} and {@code stat} (console-ui-freemarker).
	 */
	public static final Set<String> RESERVED = Set.of("html", "datatables", "terminal-view", "terminal", "chart", "job-log", "switcher", "stat");

	/** The one simple class name allowed to bind each reserved type (E-22's identity check). */
	private static final Map<String,String> RESERVED_OWNER_SIMPLE_NAMES = Map.of(
		"html", "HtmlCardType",
		"datatables", "DatatablesCardType",
		"terminal-view", "TerminalViewCardType",
		"terminal", "TerminalCardType",
		"chart", "ChartCardType",
		"job-log", "JobLogCardType",
		"switcher", "SwitcherCardType",
		"stat", "StatCardType"
	);

	/** Reserved body keys (E-23); {@code visibleWhen}, {@code subscribes} and {@code publishes} are deliberately excluded — admitted in any card's body. */
	private static final Set<String> BASE_KEYS = Set.of("id", "type", "title", "src", "template", "ref");

	/** The nested-card keys that belong to the card, not to its type's body. */
	private static final Set<String> NESTED_KEPT = Set.of("class", "bare", "model", "sanitize");

	private static final CardTypeRegistry STANDARD = buildStandard();

	private final Map<String,CardTypeHandler> handlers;
	private final CardTypeHandler generic = new GenericCardType();

	private CardTypeRegistry(Map<String,CardTypeHandler> handlers) {
		this.handlers = handlers;
	}

	private static CardTypeRegistry buildStandard() {
		var b = new Builder();
		b.add(new HtmlCardType());
		for (var h : ServiceLoader.load(CardTypeHandler.class))
			b.add(h);
		return b.build();
	}

	/** @return The standard registry: {@code html} plus every ServiceLoader-discovered handler. */
	public static CardTypeRegistry standard() {
		return STANDARD;
	}

	/** @return A {@link Builder} pre-seeded with this registry's handlers, to add more on top. */
	public Builder copy() {
		var b = new Builder();
		b.handlers.putAll(handlers);
		return b;
	}

	/**
	 * @param type The card type name.
	 * @return The registered handler for {@code type}, or the generic passthrough when none is registered.
	 */
	public CardTypeHandler handler(String type) {
		return handlers.getOrDefault(type, generic);
	}

	/**
	 * @param type The card type name.
	 * @return <jk>true</jk> if a handler is registered for {@code type} (not counting the generic fallback).
	 */
	public boolean isRegistered(String type) {
		return handlers.containsKey(type);
	}

	/** @return Every registered type name. */
	public Set<String> types() {
		return Collections.unmodifiableSet(handlers.keySet());
	}

	/**
	 * The single server path for both {@code <@card>} and C3's {@code PageSpec}: validates the body (E-23),
	 * dispatches to {@link #handler(String)}, and merges the fragment flat onto the card's base keys.
	 * A JSON body's {@code visibleWhen}, {@code subscribes} and {@code publishes} are promoted onto the card itself
	 * (the handler never sees {@code subscribes}/{@code publishes}).
	 *
	 * @param source The authored card.
	 * @return The card object: base keys plus the handler's fragment, flat.
	 * @throws IllegalArgumentException E-23 if the body sets a reserved key; if {@code src} is not a same-origin path
	 * 	(see {@link SafePathTemplate#isSameOriginPath(String)}; a {@code {token}} placeholder is allowed); or from the handler itself.
	 */
	public JsonMap toCard(CardSource source) {
		var src = source.src();
		if (src != null && ! SafePathTemplate.isSameOriginPath(src))
			throw source.error("type='%s' src must be a same-origin path (no absolute URL, '//', scheme, '..', backslash, control character, or leading/trailing space); got '%s'.",
				source.type(), src);
		Object visibleWhen = null;
		Object subscribes = null;
		Object publishes = null;
		if (source.hasJsonBody()) {
			var body = source.json();
			for (var key : body.keySet()) {
				if (BASE_KEYS.contains(key))
					throw source.error("body key '%s' is reserved; set it as an attribute.", key);
			}
			visibleWhen = body.get("visibleWhen");
			subscribes = body.remove("subscribes");
			publishes = body.remove("publishes");
		}

		var h = handler(source.type());
		var frag = h.toFragment(source);
		for (var nested : h.nestedCards(frag))
			liftNested(nested);

		var card = new JsonMap();
		card.put("id", source.id());
		card.put("type", source.type());
		if (source.title() != null)
			card.put("title", source.title());
		if (source.src() != null)
			card.put("src", source.src());
		if (source.template() != null)
			card.put("template", source.template());
		if (visibleWhen != null)
			card.put("visibleWhen", visibleWhen);
		if (subscribes != null)
			card.put("subscribes", subscribes);
		if (publishes != null)
			card.put("publishes", publishes);
		card.putAll(frag);
		return card;
	}

	// Replaces a nested card map, in place, with the card its own type's handler lifts from it (a nested datatables
	// catalog becomes a table object).  html cards, unregistered types and already-lifted tables are left alone.
	private void liftNested(Map<String,Object> m) {
		if (! (m.get("type") instanceof String type) || ! (m.get("id") instanceof String id) || "html".equals(type) || ! isRegistered(type) || m.containsKey("table"))
			return;
		var body = new LinkedHashMap<String,Object>();
		var kept = new LinkedHashMap<String,Object>();
		for (var e : m.entrySet()) {
			if (BASE_KEYS.contains(e.getKey()))
				continue;
			if (NESTED_KEPT.contains(e.getKey()))
				kept.put(e.getKey(), e.getValue());
			else
				body.put(e.getKey(), e.getValue());
		}
		// A nested terminal card takes the contract version a top-level one implies.
		if ("terminal".equals(type))
			body.putIfAbsent("contractVersion", "1");
		var publishes = body.get("publishes");
		if (publishes != null)
			body.put("publishes", publications(publishes));
		var source = CardSource.create(type, id).bodyMap(body);
		if (m.get("title") instanceof String t)
			source.title(t);
		if (m.get("src") instanceof String s)
			source.src(s);
		if (m.get("template") instanceof String t)
			source.template(t);
		var lifted = toCard(source.build());
		lifted.putAll(kept);
		m.clear();
		m.putAll(lifted);
	}

	// The string shorthand {@code "t,u!retain"} (a comma list; {@code !retain} retains that topic) becomes the
	// {topic, retain} maps the object form spells out; maps and anything else pass through untouched.
	private static Object publications(Object v) {
		var items = v instanceof Collection<?> c ? List.copyOf(c) : List.of(v);
		var out = new ArrayList<Object>();
		for (var o : items) {
			if (! (o instanceof String s)) {
				out.add(o);
				continue;
			}
			for (var part : s.split(",")) {
				var t = part.trim();
				if (t.isEmpty())
					continue;
				var retain = t.endsWith("!retain");
				var m = new LinkedHashMap<String,Object>();
				m.put("topic", retain ? t.substring(0, t.length() - 7) : t);
				m.put("retain", retain);
				out.add(m);
			}
		}
		return out;
	}

	/** Builds a {@link CardTypeRegistry} on top of an existing one, or from scratch. */
	public static final class Builder {
		private final Map<String,CardTypeHandler> handlers = new LinkedHashMap<>();

		/**
		 * Registers a handler.
		 *
		 * @param h The handler.
		 * @return This object.
		 * @throws IllegalArgumentException E-21 if {@link CardTypeHandler#type()} doesn't match the name pattern;
		 * 	E-22 if it names a reserved type this class doesn't own; E-20 if the type is already registered.
		 */
		public Builder add(CardTypeHandler h) {
			var type = h.type();
			if (type == null || ! type.matches("^[a-z][a-z0-9-]{0,31}$"))
				throw iaex("Card type '%s' must match ^[a-z][a-z0-9-]{0,31}$.", type);
			if (RESERVED.contains(type) && ! h.getClass().getSimpleName().equals(RESERVED_OWNER_SIMPLE_NAMES.get(type)))
				throw iaex("Card type '%s' is reserved and cannot be replaced; reserved: '%s'.",
					type, String.join(", ", new TreeSet<>(RESERVED)));
			if (handlers.containsKey(type))
				throw iaex("Card type '%s' is already registered by '%s'.", type, handlers.get(type).getClass().getName());
			handlers.put(type, h);
			return this;
		}

		/** @return The built, immutable {@link CardTypeRegistry}. */
		public CardTypeRegistry build() {
			return new CardTypeRegistry(Map.copyOf(handlers));
		}
	}

	/** The generic passthrough: a JSON5 body becomes the fragment verbatim; a markup body becomes a template. */
	private static final class GenericCardType implements CardTypeHandler {
		@Override public String type() { return "*"; } // never registered through Builder.add; unused as a key.
		@Override public JsonMap toFragment(CardSource source) {
			if (source.hasJsonBody())
				return source.json();
			var frag = new JsonMap();
			if (source.body() != null && ! source.body().isEmpty())
				frag.put("template", source.captureTemplate());
			return frag;
		}
	}
}
