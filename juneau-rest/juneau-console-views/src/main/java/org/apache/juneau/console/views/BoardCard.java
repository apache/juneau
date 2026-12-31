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
 * The card template of a {@link BoardDef board}: what each card shows.
 *
 * <h2 class='section'>Templates</h2>
 * <p>
 * {@link #title(String) title} and {@link #subtitle(String) subtitle} are text with {@code {property}} tokens, filled
 * from the row.  The values are shown as text, never as markup.  {@link #fields(String...) fields}, {@link #chip(String)
 * chips} and the {@link #badge(String) badge} name columns of the table and are shown with that column's own render and
 * format.
 *
 * <h2 class='section'>Example:</h2>
 * <p class='bjava'>
 * 	BoardCard <jv>card</jv> = BoardCard.<jsm>create</jsm>()
 * 		.title(<js>"{name}"</js>)
 * 		.subtitle(<js>"{accountName}"</js>)
 * 		.fields(<js>"amount"</js>, <js>"expectedClose"</js>)
 * 		.chip(<js>"owner"</js>)
 * 		.badge(<js>"pendingApprovals"</js>);
 * </p>
 */
public final class BoardCard {

	private String title;
	private String subtitle;
	private final List<String> fields = new ArrayList<>();
	private final List<String> chips = new ArrayList<>();
	private String badge;
	private final List<RowAction> menu = new ArrayList<>();

	private BoardCard() {}

	/**
	 * Starts an empty card template.
	 *
	 * @return A new card template.
	 */
	public static BoardCard create() {
		return new BoardCard();
	}

	/**
	 * Sets the title template.  Required.
	 *
	 * @param template Text with optional {@code {property}} tokens.  Must not be blank.
	 * @return This object.
	 * @throws IllegalArgumentException If the template is blank.
	 */
	public BoardCard title(String template) {
		if (ib(template))
			throw iaex("BoardCard.title must not be null or blank.");
		title = template;
		return this;
	}

	/**
	 * Sets the subtitle template.
	 *
	 * @param template Text with optional {@code {property}} tokens, or <jk>null</jk> for none.
	 * @return This object.
	 */
	public BoardCard subtitle(String template) {
		subtitle = template;
		return this;
	}

	/**
	 * Adds columns shown as label and value lines.
	 *
	 * @param columns The column names.  Must not be blank.
	 * @return This object.
	 * @throws IllegalArgumentException If a name is blank.
	 */
	public BoardCard fields(String...columns) {
		for (var c : columns) {
			if (ib(c))
				throw iaex("BoardCard.fields must not contain a blank column name.");
			fields.add(c);
		}
		return this;
	}

	/**
	 * Adds a chip: a column shown with its render (a pill or text).  Repeatable.
	 *
	 * @param column The column name.  Must not be blank.
	 * @return This object.
	 * @throws IllegalArgumentException If the name is blank.
	 */
	public BoardCard chip(String column) {
		if (ib(column))
			throw iaex("BoardCard.chip must not be null or blank.");
		chips.add(column);
		return this;
	}

	/**
	 * Sets the badge: a numeric column shown on the card when its value is greater than zero.
	 *
	 * @param column The column name, or <jk>null</jk> for none.
	 * @return This object.
	 */
	public BoardCard badge(String column) {
		badge = column;
		return this;
	}

	/**
	 * Adds actions to the card's overflow menu, after the generated open and move entries.
	 *
	 * @param actions The actions.
	 * @return This object.
	 */
	public BoardCard menu(RowAction...actions) {
		for (var a : actions)
			menu.add(reqnn("action", a));
		return this;
	}

	/**
	 * Returns an independent copy of this template.
	 *
	 * @return The copy.
	 */
	public BoardCard copy() {
		var c = new BoardCard();
		c.title = title;
		c.subtitle = subtitle;
		c.fields.addAll(fields);
		c.chips.addAll(chips);
		c.badge = badge;
		for (var a : menu)
			c.menu.add(a.copy());
		return c;
	}

	String title() {
		return title;
	}

	List<String> columnNames() {
		var out = new ArrayList<String>(fields);
		out.addAll(chips);
		if (badge != null)
			out.add(badge);
		return out;
	}

	List<RowAction> actions() {
		return menu;
	}

	/**
	 * Returns the wire form: {@code title}, {@code subtitle}, {@code fields}, {@code chips}, {@code badge} and
	 * {@code menu}, each omitted when unset.
	 *
	 * @return The map.
	 */
	public Map<String,Object> toCardBody() {
		var m = new LinkedHashMap<String,Object>();
		m.put("title", title);
		if (subtitle != null)
			m.put("subtitle", subtitle);
		if (! fields.isEmpty())
			m.put("fields", List.copyOf(fields));
		if (! chips.isEmpty())
			m.put("chips", List.copyOf(chips));
		if (badge != null)
			m.put("badge", badge);
		if (! menu.isEmpty())
			m.put("menu", BoardDef.plain(menu));
		return m;
	}
}
