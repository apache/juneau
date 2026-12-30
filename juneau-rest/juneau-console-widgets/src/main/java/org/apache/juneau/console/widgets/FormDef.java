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
package org.apache.juneau.console.widgets;

import static org.apache.juneau.commons.utils.Shorts.*;

import java.time.*;
import java.time.format.*;
import java.util.*;
import java.util.regex.*;

import org.apache.juneau.commons.bean.*;

/**
 * The declarative source of a row-action modal's input form (the form half of a {@code present=dialog} action).
 *
 * <h2 class='section'>A widget contract driven by a view-module runtime</h2>
 * <p>
 * Like {@link ModalDef}, this is a general widget contract that lives in this module while the browser runtime that
 * paints it ships with the rich-view module.  Nothing here depends on that module.
 *
 * <h2 class='section'>Flat or sectioned</h2>
 * <p>
 * A form declares either a flat {@link #fields} list or an ordered list of {@link Section}s, never both: the flat list
 * <i>is</i> the single-section case.  Sections render as a ribbon-format strip above one visible pane; they are a
 * layout of one dialog, not a stack of dialogs, so they cost nothing against the runtime's modal-depth cap.
 *
 * <h2 class='section'>Typed inputs, not markup</h2>
 * <p>
 * The client paints {@link #fields} as native {@code <input>} / {@code <textarea>} / {@code <select>} /
 * {@code <button>} elements via {@code createElement}.  Labels and option text use {@code textContent}; prefills use
 * {@code .value} / {@code .checked}.  The runtime never assigns {@code innerHTML} from this payload.  Only the
 * types on the allowlist ({@code text}, {@code textarea}, {@code password}, {@code checkbox}, {@code toggle}, {@code select},
 * {@code date}, {@code lookup}, {@code action}) are legal &mdash; that is the XSS bound: hostile prefill cannot become an element.
 * </p>
 * <p>
 * {@link #template} may name a server-side template for authors.  It is <b>not</b> a client HTML sink; the
 * shipped {@code juneau-views.js} ignores it.
 * </p>
 *
 * <h2 class='section'>Per-widget contract version (fail-loud when a form is present)</h2>
 * <p>
 * This bean {@link Widget#validate() validates} fail-closed and carries an instance {@link #contractVersion}.  The
 * version defaults to {@link #CONTRACT_VERSION} from the instant the form is constructed &mdash; a raw
 * builder no longer leaks an unversioned form regardless of whether {@link #checked()} is invoked.  The client
 * refuses to open a form-bearing dialog whose version does not match the one its runtime bakes in.
 * </p>
 * <p>
 * This constant moves in <b>lockstep</b> with {@link ModalDef#CONTRACT_VERSION} and the runtime's baked-in literal,
 * because the runtime compares one literal against both the modal's and the form's version.  Bumping any two of the
 * three makes every form-bearing dialog refuse to open.
 * </p>
 *
 * <h2 class='section'>Example:</h2>
 * <p class='bjava'>
 * 	FormDef <jv>form</jv> = FormDef.<jsm>create</jsm>()
 * 		.field(FormDef.Input.<jsm>of</jsm>(<js>"resolution"</js>, <js>"Resolution comment"</js>, <js>"textarea"</js>)
 * 			.required()
 * 			.value(<js>""</js>));
 * </p>
 *
 * <h2 class='section'>See Also:</h2>
 * <ul>
 * 	<li class='jc'>{@link ModalDef}
 * 	<li class='jc'>{@link ActionRef}
 * </ul>
 */
@BeanType(properties="contractVersion,template,fields,sections")
@SuppressWarnings({
	"java:S1845" // Fluent-builder setters intentionally mirror field names (Juneau DSL convention).
})
public class FormDef implements Widget {

	/**
	 * The frozen form contract version.  Bumped only on a breaking wire change to this form contract.
	 *
	 * <p>
	 * Bumped to 3 when the date input type joined the allowlist, and to 4 when the lookup input type joined it.
	 */
	public static final String CONTRACT_VERSION = "4";

	/** The cap on the length of an author-supplied {@link Input#pattern} (ReDoS defense-in-depth). */
	static final int PATTERN_MAX_LENGTH = 256;

	/** The complete set of legal {@link Input#type} tokens. */
	static final Set<String> INPUT_TYPES = Set.of("text", "textarea", "password", "checkbox", "toggle", "select", "date", "lookup", "action");

	/**
	 * A single typed form input painted client-side with {@code createElement} (never {@code innerHTML}).
	 */
	@BeanType(properties="name,label,type,required,value,valueLabel,options,lookupUrl,pattern,maxLength,help,actionId")
	public static class Input {

		/**
		 * A single {@code select} option: a submit value and its visible label.
		 */
		@BeanType(properties="value,label")
		public static class Option {

			/** The submit value for this option.  Must not be <jk>null</jk>. */
			public String value;

			/** The visible option text, painted with {@code textContent}.  Must not be blank. */
			public String label;

			/**
			 * Creates a select option.
			 *
			 * @param value The submit value.  Must not be <jk>null</jk>.
			 * @param label The visible option text.  Must not be <jk>null</jk> or blank.
			 * @return A new {@link Option}.
			 * @throws IllegalArgumentException If {@code value} is <jk>null</jk> or {@code label} is blank.
			 */
			public static Option of(String value, String label) {
				if (value == null)
					throw iaex("FormDef.Input.Option value must not be null.");
				if (ib(label))
					throw iaex("FormDef.Input.Option label must not be null or blank.");
				var o = new Option();
				o.value = value;
				o.label = label;
				return o;
			}
		}

		/** The submit-body key for this field (e.g. {@code resolution}). */
		public String name;

		/** The label shown next to the control. */
		public String label;

		/** One of {@code text}, {@code textarea}, {@code password}, {@code checkbox}, {@code toggle}, {@code select}, {@code date}, {@code lookup}, {@code action}. */
		public String type;

		/** When {@link Boolean#TRUE}, the control is required.  Omitted from the wire otherwise. */
		public Boolean required;

		/** Optional prefill, applied via {@code .value} / {@code .checked} (never {@code innerHTML}). */
		public String value;

		/**
		 * The display text for the prefilled {@link #value} of a {@code lookup} field (so an edit dialog shows a name, not
		 * an id); omitted from the wire otherwise.
		 */
		public String valueLabel;

		/** The options for a {@code select} field, in display order; omitted from the wire otherwise. */
		public List<Option> options;

		/**
		 * The search endpoint of a {@code lookup} field; omitted from the wire otherwise.
		 *
		 * <p>
		 * The client issues {@code GET <lookupUrl>?q=<text>&limit=<n>}; the endpoint answers a JSON array of
		 * {@link LookupHit}.
		 */
		public String lookupUrl;

		/** An optional client validation regexp for {@code text}/{@code textarea}; omitted from the wire otherwise. */
		public String pattern;

		/** An optional client max-length for {@code text}/{@code textarea}; omitted from the wire otherwise. */
		public Integer maxLength;

		/** An optional help hint painted with {@code textContent}; omitted from the wire otherwise. */
		public String help;

		/**
		 * The enclosing view's row-action id an {@code action} button opens; omitted from the wire otherwise.  See
		 * {@link ActionRef} for the typed reference the builder accepts.
		 */
		public String actionId;

		/**
		 * Creates a typed form input.
		 *
		 * @param name The submit-body key (also the DOM identity for an {@code action} field).  Must not be
		 * 	<jk>null</jk> or blank.
		 * @param label The visible label.  Must not be <jk>null</jk> or blank.
		 * @param type One of {@code text}, {@code textarea}, {@code password}, {@code checkbox}, {@code toggle}, {@code select},
		 * 	{@code date}, {@code lookup}, {@code action}.  <jk>null</jk> or blank defaults to {@code text}.
		 * @return A new {@link Input}.
		 * @throws IllegalArgumentException If {@code name} or {@code label} is blank, or {@code type} is not an
		 * 	allowed token.
		 */
		public static Input of(String name, String label, String type) {
			if (ib(name))
				throw iaex("FormDef.Input name must not be null or blank.");
			if (ib(label))
				throw iaex("FormDef.Input label must not be null or blank.");
			var t = (ib(type)) ? "text" : type;
			if (! INPUT_TYPES.contains(t))
				throw iaex("FormDef.Input type must be one of text, textarea, password, checkbox, toggle, select, date, lookup, action, not '%s'.", t);
			var i = new Input();
			i.name = name;
			i.label = label;
			i.type = t;
			return i;
		}

		/**
		 * Marks this input required.
		 *
		 * @return This object.
		 */
		public Input required() {
			required = Boolean.TRUE;
			return this;
		}

		/**
		 * Sets whether this input is required.
		 *
		 * @param value <jk>true</jk> to require a value; <jk>false</jk> omits the flag from the wire.
		 * @return This object.
		 */
		public Input required(boolean value) {
			required = value ? Boolean.TRUE : null;
			return this;
		}

		/**
		 * Sets the optional prefill.
		 *
		 * @param value The prefill.  Can be <jk>null</jk> to unset.
		 * @return This object.
		 */
		public Input value(String value) {
			this.value = value;
			return this;
		}

		/**
		 * Sets the {@code select} options (replacing any existing).
		 *
		 * @param value The options.  Must not be <jk>null</jk>.
		 * @return This object.
		 * @throws IllegalArgumentException If {@code value} is <jk>null</jk> or contains a <jk>null</jk> entry.
		 */
		public Input options(Option... value) {
			if (value == null)
				throw iaex("FormDef.Input options must not be null.");
			var l = new ArrayList<Option>();
			for (var o : value) {
				if (o == null)
					throw iaex("FormDef.Input option must not be null.");
				l.add(o);
			}
			options = l;
			return this;
		}

		/**
		 * Adds one {@code select} option.
		 *
		 * @param value The submit value.  Must not be <jk>null</jk>.
		 * @param label The visible option text.  Must not be <jk>null</jk> or blank.
		 * @return This object.
		 * @throws IllegalArgumentException If {@code value} is <jk>null</jk> or {@code label} is blank.
		 */
		public Input option(String value, String label) {
			if (options == null)
				options = new ArrayList<>();
			options.add(Option.of(value, label));
			return this;
		}

		/**
		 * Sets the display text for the prefilled value of a {@code lookup} field.
		 *
		 * @param value The display text.  Can be <jk>null</jk> to unset.
		 * @return This object.
		 */
		public Input valueLabel(String value) {
			valueLabel = value;
			return this;
		}

		/**
		 * Sets the search endpoint of a {@code lookup} field.
		 *
		 * @param value The endpoint URL.  Can be <jk>null</jk> to unset.
		 * @return This object.
		 */
		public Input lookupUrl(String value) {
			lookupUrl = value;
			return this;
		}

		/**
		 * Sets the client validation regexp ({@code text}/{@code textarea} only).
		 *
		 * @param value The pattern.  Can be <jk>null</jk> to unset.
		 * @return This object.
		 */
		public Input pattern(String value) {
			pattern = value;
			return this;
		}

		/**
		 * Sets the client max-length ({@code text}/{@code textarea} only).
		 *
		 * @param value The max length.  Must be {@code > 0}.
		 * @return This object.
		 */
		public Input maxLength(int value) {
			maxLength = value;
			return this;
		}

		/**
		 * Sets the help hint (painted with {@code textContent}).
		 *
		 * @param value The hint.  Can be <jk>null</jk> to unset.
		 * @return This object.
		 */
		public Input help(String value) {
			help = value;
			return this;
		}

		/**
		 * Sets the enclosing view's row-action id this {@code action} button opens.
		 *
		 * @param value The action id.  Can be <jk>null</jk> to unset.
		 * @return This object.
		 */
		public Input actionId(String value) {
			actionId = value;
			return this;
		}

		/**
		 * Sets the {@code action} target from an {@link ActionRef} (stores {@link ActionRef#id}).
		 *
		 * @param value The action reference.  Must not be <jk>null</jk>.
		 * @return This object.
		 * @throws IllegalArgumentException If {@code value} is <jk>null</jk>.
		 */
		public Input action(ActionRef value) {
			if (value == null)
				throw iaex("FormDef.Input action must not be null.");
			actionId = value.id;
			return this;
		}

		/**
		 * Fail-closed per-input validation (called from {@link FormDef#validate()}).
		 *
		 * @throws IllegalArgumentException If this input is not well-formed.
		 */
		void validate() {
			if (ib(name))
				throw iaex("FormDef.Input name must not be null or blank.");
			var t = resolveType();
			var isAction = eq(t, "action");
			var isTextual = eqa(t, "text", "textarea");

			validateOptions(eq(t, "select"));
			validateTextualOnlyFields(isTextual);
			validatePattern();
			validatePasswordValue();
			validateDateValue(eq(t, "date"));
			validateLookupFields(eq(t, "lookup"));
			validateActionField(isAction);
		}

		/** Resolves and validates {@link #type} (blank defaults to {@code text}). */
		private String resolveType() {
			var t = (ib(type)) ? "text" : type;
			if (! INPUT_TYPES.contains(t))
				throw iaex("FormDef.Input '%s' type must be one of text, textarea, password, checkbox, toggle, select, date, lookup, action, not '%s'.", name, t);
			return t;
		}

		/** Validates the {@code select}-only {@link #options}/{@link #value} pairing. */
		private void validateOptions(boolean isSelect) {
			if (! isSelect) {
				if (options != null)
					throw iaex("FormDef.Input '%s' options are only allowed on a select field.", name);
				return;
			}
			if (ie(options))
				throw iaex("FormDef.Input '%s' select must declare at least one option.", name);
			var values = new HashSet<String>();
			for (var o : options) {
				if (o == null)
					throw iaex("FormDef.Input '%s' select option must not be null.", name);
				if (o.value == null)
					throw iaex("FormDef.Input '%s' select option value must not be null.", name);
				if (o.label == null || o.label.isBlank())
					throw iaex("FormDef.Input '%s' select option label must not be null or blank.", name);
				values.add(o.value);
			}
			if (value != null && ! values.contains(value))
				throw iaex("FormDef.Input '%s' select value '%s' does not match any option.", name, value);
		}

		/** Validates that {@link #pattern}/{@link #maxLength} are only declared on a textual field. */
		private void validateTextualOnlyFields(boolean isTextual) {
			if (isTextual)
				return;
			if (pattern != null)
				throw iaex("FormDef.Input '%s' pattern is only allowed on a text/textarea field.", name);
			if (maxLength != null)
				throw iaex("FormDef.Input '%s' maxLength is only allowed on a text/textarea field.", name);
		}

		/** A {@code password} field is write-only: a {@link #value} would be sent to the client, so it is rejected. */
		private void validatePasswordValue() {
			if (eq(type, "password") && value != null)
				throw iaex("FormDef.Input '%s' value is not allowed on a password field.", name);
		}

		/** A {@code date} field's value, when present, is an ISO calendar date. */
		private void validateDateValue(boolean isDate) {
			if (! isDate || value == null)
				return;
			try {
				LocalDate.parse(value);
			} catch (DateTimeParseException e) {
				throw iaex("FormDef.Input '%s' value '%s' must be an ISO date (yyyy-MM-dd).", name, value);
			}
		}

		/** Validates the {@code lookup}-only {@link #lookupUrl}/{@link #valueLabel} pairing. */
		private void validateLookupFields(boolean isLookup) {
			if (! isLookup) {
				if (lookupUrl != null)
					throw iaex("FormDef.Input '%s' lookupUrl is only allowed on a lookup field.", name);
				if (valueLabel != null)
					throw iaex("FormDef.Input '%s' valueLabel is only allowed on a lookup field.", name);
				return;
			}
			if (ib(lookupUrl))
				throw iaex("FormDef.Input '%s' lookup must declare a lookupUrl.", name);
		}

		/** Validates {@link #pattern} compiles and {@link #maxLength} is positive. */
		private void validatePattern() {
			if (pattern != null) {
				if (pattern.length() > PATTERN_MAX_LENGTH)
					throw iaex("FormDef.Input '%s' pattern must be at most %s characters.", name, PATTERN_MAX_LENGTH);
				try {
					Pattern.compile(pattern);
				} catch (PatternSyntaxException e) {
					throw iaex("FormDef.Input '%s' pattern does not compile: %s", name, e.getMessage());
				}
			}
			if (maxLength != null && maxLength <= 0)
				throw iaex("FormDef.Input '%s' maxLength must be > 0.", name);
		}

		/** Validates the {@code action}-only {@link #actionId}. */
		private void validateActionField(boolean isAction) {
			if (isAction && (ib(actionId)))
				throw iaex("FormDef.Input '%s' action must declare an actionId.", name);
			if (! isAction && actionId != null)
				throw iaex("FormDef.Input '%s' actionId is only allowed on an action field.", name);
		}
	}

	/**
	 * One labelled group of inputs inside a sectioned form: the multi-page dialog shape.
	 *
	 * <p>
	 * The client paints an ordered list of these as a <b>ribbon</b>-format strip above the form body, one visible pane
	 * at a time.  Switching sections is visibility only &mdash; nothing is refetched and nothing is re-created, which
	 * is why a value typed into one section survives a trip through another, and why an inline validation error stays
	 * attached to the control that owns it rather than to whichever section happens to be showing.
	 *
	 * <p>
	 * A sectioned form is <b>not</b> a stack of dialogs.  The strip opens no layer of its own, so a sectioned dialog
	 * consumes exactly one entry of the runtime's modal-depth budget, the same as a flat one.
	 */
	@BeanType(properties="id,label,fields")
	public static class Section {

		/** The section's stable id, used as the strip tab's identity.  Must not be blank, and must be unique in the form. */
		public String id;

		/** The visible tab label, painted with {@code textContent}.  Must not be blank. */
		public String label;

		/** This section's typed inputs in display order.  Must declare at least one. */
		public List<Input> fields;

		/**
		 * Creates an empty section (add {@link #field(Input) fields}).
		 *
		 * @param id The section's stable id.  Must not be <jk>null</jk> or blank.
		 * @param label The visible tab label.  Must not be <jk>null</jk> or blank.
		 * @return A new {@link Section}.
		 * @throws IllegalArgumentException If {@code id} or {@code label} is <jk>null</jk> or blank.
		 */
		public static Section of(String id, String label) {
			if (ib(id))
				throw iaex("FormDef.Section id must not be null or blank.");
			if (ib(label))
				throw iaex("FormDef.Section label must not be null or blank.");
			var s = new Section();
			s.id = id;
			s.label = label;
			return s;
		}

		/**
		 * Adds one typed input to this section.
		 *
		 * @param value The input.  Must not be <jk>null</jk>.
		 * @return This object.
		 * @throws IllegalArgumentException If {@code value} is <jk>null</jk>.
		 */
		public Section field(Input value) {
			if (value == null)
				throw iaex("FormDef.Section field must not be null.");
			if (fields == null)
				fields = l();
			fields.add(value);
			return this;
		}

		/**
		 * Fail-closed per-section validation (called from {@link FormDef#validate()}).
		 *
		 * @throws IllegalArgumentException If this section is not well-formed.
		 */
		void validate() {
			if (ib(id))
				throw iaex("FormDef.Section id must not be null or blank.");
			if (ib(label))
				throw iaex("FormDef.Section '%s' label must not be null or blank.", id);
			if (ie(fields))
				throw iaex("FormDef.Section '%s' must declare at least one field.", id);
			for (var f : fields) {
				if (f == null)
					throw iaex("FormDef.Section '%s' field must not be null.", id);
				f.validate();
			}
		}
	}

	/**
	 * The frozen form contract version discriminator.
	 *
	 * <p>
	 * Defaults to {@link #CONTRACT_VERSION} from the instant this form is constructed, independent of
	 * {@link #checked()}.  Guaranteed <b>present</b> is not the same as guaranteed <b>valid</b>: presence
	 * is this field's whole job, structural well-formedness is {@link #validate()}'s (see {@link #checked()}).
	 */
	public String contractVersion = CONTRACT_VERSION;

	/** Optional FreeMarker template reference for server authors; ignored by the client. */
	public String template;

	/**
	 * Typed inputs in display order for a flat, single-section form; omitted from the wire when none are declared.
	 *
	 * <p>
	 * Mutually exclusive with {@link #sections} &mdash; a flat {@code fields} list <i>is</i> the single-section case,
	 * so declaring both is an authoring error {@link #validate()} rejects rather than silently picking one.
	 */
	public List<Input> fields;

	/**
	 * Optional ordered sections for a multi-section form; omitted from the wire when none are declared.
	 *
	 * <p>
	 * Mutually exclusive with {@link #fields} (see that field).  A single-element {@code sections} list is legal but
	 * pointless: it renders a one-tab strip where a flat {@code fields} list would render none.
	 */
	public List<Section> sections;

	/**
	 * Starts an empty form (add {@link #field(Input) fields} and/or a {@link #template(String) template}).
	 *
	 * @return A new {@link FormDef}.
	 */
	public static FormDef create() {
		return new FormDef();
	}

	/**
	 * Creates a form sourced from the specified FreeMarker template reference.
	 *
	 * @param template The template reference (a resolvable URL/name).  Must not be <jk>null</jk> or blank.
	 * @return A new {@link FormDef}.
	 * @throws IllegalArgumentException If {@code template} is <jk>null</jk> or blank.
	 */
	public static FormDef ofTemplate(String template) {
		return create().template(template);
	}

	/**
	 * Sets the optional server-author template reference.  The client never treats this as HTML.
	 *
	 * @param value The template reference.  Must not be <jk>null</jk> or blank.
	 * @return This object.
	 * @throws IllegalArgumentException If {@code value} is <jk>null</jk> or blank.
	 */
	public FormDef template(String value) {
		if (ib(value))
			throw iaex("FormDef template must not be null or blank.");
		template = value;
		return this;
	}

	/**
	 * Adds one typed input field.
	 *
	 * @param value The input.  Must not be <jk>null</jk>.
	 * @return This object.
	 * @throws IllegalArgumentException If {@code value} is <jk>null</jk>.
	 */
	public FormDef field(Input value) {
		if (value == null)
			throw iaex("FormDef field must not be null.");
		if (fields == null)
			fields = l();
		fields.add(value);
		return this;
	}

	/**
	 * Adds one section, making this a multi-section form.
	 *
	 * @param value The section.  Must not be <jk>null</jk>.
	 * @return This object.
	 * @throws IllegalArgumentException If {@code value} is <jk>null</jk>.
	 */
	public FormDef section(Section value) {
		if (value == null)
			throw iaex("FormDef section must not be null.");
		if (sections == null)
			sections = l();
		sections.add(value);
		return this;
	}

	/**
	 * Fail-closed bean validation.
	 *
	 * <p>
	 * Does <b>not</b> require {@link #contractVersion} to already be set &mdash; a raw-built form validated directly
	 * must not false-refuse on a null version.  A form with neither {@link #fields} nor {@link #sections} is a no-op
	 * (a template-only / fieldless form is a shipped shape).
	 *
	 * <p>
	 * Field names are unique across the <b>whole</b> form, not per section: every control shares one submit body and
	 * one dialog-scoped element-id namespace, so two sections declaring the same name would collide in both.
	 *
	 * @throws IllegalArgumentException If both {@link #fields} and {@link #sections} are declared, if {@link #sections}
	 * 	is declared but empty, if two sections share an {@code id}, or if any field is not well-formed or two fields
	 * 	share a {@code name}.
	 */
	@Override
	public void validate() {
		if (fields != null && sections != null)
			throw iaex("FormDef declares both fields and sections; they are mutually exclusive (a flat fields list is the single-section case).");
		if (sections != null) {
			validateSections();
			return;
		}
		validateFlatFields();
	}

	/** Validates the sectioned-form shape: at least one section, unique section ids, unique field names overall. */
	private void validateSections() {
		if (sections.isEmpty())
			throw iaex("FormDef sections must declare at least one section.");
		var ids = new HashSet<String>();
		var names = new HashSet<String>();
		for (var s : sections) {
			if (s == null)
				throw iaex("FormDef section must not be null.");
			s.validate();
			if (! ids.add(s.id))
				throw iaex("FormDef duplicate section id '%s'.", s.id);
			for (var f : s.fields)
				if (! names.add(f.name))
					throw iaex("FormDef duplicate field name '%s'.", f.name);
		}
	}

	/** Validates the flat-form shape: each field is well-formed, and field names are unique. */
	private void validateFlatFields() {
		if (fields == null)
			return;
		var names = new HashSet<String>();
		for (var f : fields) {
			if (f == null)
				throw iaex("FormDef field must not be null.");
			f.validate();
			if (! names.add(f.name))
				throw iaex("FormDef duplicate field name '%s'.", f.name);
		}
	}

	/**
	 * The serving-path hook: re-stamps {@link #CONTRACT_VERSION} (already set by construction; this
	 * repairs a version a caller explicitly cleared) then {@link #validate() validates}.
	 *
	 * <p>
	 * {@link #contractVersion} no longer depends on this being called. Structural validation
	 * no longer depends on it either for a form served over REST: nested inside a returned {@link ModalDef},
	 * this form is reached by
	 * {@link WidgetsMixin.WidgetValidationProcessor
	 * WidgetsMixin.WidgetValidationProcessor}'s call to {@link ModalDef#validate()}, which recurses into this
	 * bean's own {@link #validate()}, fail-closed with a 500, whether or not the producing endpoint called
	 * {@link ModalDef#checked()}. This method (via {@link ModalDef#checked()}) remains the only fail-closed
	 * structural {@link #validate() validation} a <b>non-REST</b> producer has &mdash; a direct
	 * {@code Json.of(...)} serialization, for instance &mdash; and calling it for a REST-bound form stays safe
	 * (validation is idempotent) even though it is no longer strictly required there.
	 *
	 * @return This object.
	 * @throws IllegalArgumentException If this form is not well-formed.
	 */
	public FormDef checked() {
		contractVersion = CONTRACT_VERSION;
		validate();
		return this;
	}
}
