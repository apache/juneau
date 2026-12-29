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
package org.apache.juneau.console.views;

import static org.apache.juneau.commons.utils.Shorts.*;

import java.util.*;

/**
 * One entry of an activity timeline: a dated, attributed event with an optional Markdown-rendered body.
 *
 * <p>
 * A service builds entries (usually through {@link TimelineEntries}) and returns them inside a {@link TimelinePage}.
 * The browser paints {@link #title}, {@link #actor} and every label through {@code textContent}; the only markup it
 * accepts is {@link #bodyHtml}, which it copies through an element/attribute allowlist.  The server should still emit
 * only already-sanitised HTML there (for example from the {@code NOTES} Markdown profile).
 *
 * <h2 class='topic'>Wire shape:</h2>
 * <p>
 * {@code {id, at, actor, kind, title, bodyHtml, href, tone, source:{label,href}, dueAt, done, actions:[{id,label,endpoint,method}]}};
 * absent values are omitted.
 */
@SuppressWarnings({
	"java:S1845" // Fluent-builder setters intentionally mirror field names (Juneau DSL convention).
})
public class TimelineEntry {

	/** The entry id.  Unique within one feed; the tie-break for entries with the same time. */
	public String id;

	/** The event time as an ISO-8601 instant. */
	public String at;

	/** The display name of whoever caused the event.  Optional. */
	public String actor;

	/** The kind token; selects the icon and tone declared by {@link TimelineDef#kind(String, String, org.apache.juneau.console.widgets.StatusTone)}. */
	public String kind;

	/** The one-line headline.  Plain text. */
	public String title;

	/** The optional detail body as sanitised HTML. */
	public String bodyHtml;

	/** An optional same-origin link for the headline. */
	public String href;

	/** An optional tone token overriding the kind's tone (one of {@code info}, {@code success}, {@code warning}, {@code error}, {@code neutral}). */
	public String tone;

	/** An optional origin tag, for feeds that merge several parents. */
	public Source source;

	/** The optional due time of an open task, as an ISO-8601 instant. */
	public String dueAt;

	/** Whether an entry that carries a due time has been completed. */
	public Boolean done;

	/** The per-entry actions (for example "Mark done").  Empty means none. */
	public List<EntryAction> actions;

	/** The origin tag of an entry: a label and an optional same-origin link. */
	public static class Source {

		/** The tag text.  Plain text. */
		public String label;

		/** An optional same-origin link. */
		public String href;

		/**
		 * Creates an origin tag.
		 *
		 * @param label The tag text.
		 * @param href The optional link.  Can be <jk>null</jk>.
		 * @return A new tag.
		 */
		public static Source of(String label, String href) {
			var s = new Source();
			s.label = label;
			s.href = href;
			return s;
		}
	}

	/** One per-entry action: a labelled non-safe request the browser sends for this entry. */
	public static class EntryAction {

		/** The stable action id. */
		public String id;

		/** The button text.  Plain text. */
		public String label;

		/** The same-origin URL the request goes to. */
		public String endpoint;

		/** The non-safe HTTP method token ({@code POST}, {@code PUT}, {@code PATCH} or {@code DELETE}). */
		public String method;

		/**
		 * Creates an entry action.
		 *
		 * @param id The stable action id.
		 * @param label The button text.
		 * @param endpoint The same-origin URL.
		 * @param method The HTTP method token.
		 * @return A new action.
		 */
		public static EntryAction of(String id, String label, String endpoint, String method) {
			var a = new EntryAction();
			a.id = id;
			a.label = label;
			a.endpoint = endpoint;
			a.method = method;
			return a;
		}
	}

	/**
	 * Starts an entry.
	 *
	 * @param id The entry id.  Must not be blank.
	 * @param at The event time as an ISO-8601 instant.  Must not be blank.
	 * @param kind The kind token.  Must not be blank.
	 * @param title The headline.  Must not be blank.
	 * @return A new entry.
	 * @throws IllegalArgumentException If a required argument is blank.
	 */
	public static TimelineEntry of(String id, String at, String kind, String title) {
		if (ib(id) || ib(at) || ib(kind) || ib(title))
			throw iaex("TimelineEntry id, at, kind and title must not be blank.");
		var e = new TimelineEntry();
		e.id = id;
		e.at = at;
		e.kind = kind;
		e.title = title;
		return e;
	}

	/**
	 * Sets the actor.
	 *
	 * @param value The actor display name.  Can be <jk>null</jk>.
	 * @return This object.
	 */
	public TimelineEntry actor(String value) {
		actor = value;
		return this;
	}

	/**
	 * Sets the sanitised HTML body.
	 *
	 * @param value The HTML.  Can be <jk>null</jk>.
	 * @return This object.
	 */
	public TimelineEntry bodyHtml(String value) {
		bodyHtml = value;
		return this;
	}

	/**
	 * Sets the headline link.
	 *
	 * @param value A same-origin path.  Can be <jk>null</jk>.
	 * @return This object.
	 */
	public TimelineEntry href(String value) {
		href = value;
		return this;
	}

	/**
	 * Sets the tone override.
	 *
	 * @param value A status-tone wire token.  Can be <jk>null</jk>.
	 * @return This object.
	 */
	public TimelineEntry tone(String value) {
		tone = value;
		return this;
	}

	/**
	 * Sets the origin tag.
	 *
	 * @param label The tag text.
	 * @param href The optional link.  Can be <jk>null</jk>.
	 * @return This object.
	 */
	public TimelineEntry source(String label, String href) {
		source = Source.of(label, href);
		return this;
	}

	/**
	 * Marks the entry as a task with a due time.
	 *
	 * @param due The due time as an ISO-8601 instant.  Can be <jk>null</jk>.
	 * @param isDone Whether the task is complete.
	 * @return This object.
	 */
	public TimelineEntry due(String due, boolean isDone) {
		dueAt = due;
		done = isDone;
		return this;
	}

	/**
	 * Adds a per-entry action.
	 *
	 * @param action The action.  Must not be <jk>null</jk>.
	 * @return This object.
	 */
	public TimelineEntry action(EntryAction action) {
		if (actions == null)
			actions = new ArrayList<>();
		actions.add(action);
		return this;
	}
}
