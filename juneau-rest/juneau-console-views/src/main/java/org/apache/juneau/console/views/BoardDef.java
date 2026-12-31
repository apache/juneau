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

import org.apache.juneau.commons.beanquery.*;
import org.apache.juneau.marshall.marshaller.Json;

/**
 * A board view of a {@link TableSpec table}: the table's rows shown as cards in lanes, with optional swimlanes.
 *
 * <h2 class='section'>What it is</h2>
 * <p>
 * A board is a second way to look at the rows of one table.  It reads the table's own data, filters, presets, search
 * and URL state, and opens the table's row detail.  A card's lane is the value of one groupable column
 * ({@link #create(String) lane}); a row whose value is not one of the declared {@link #lanes(String...) lanes} appears
 * in a trailing read-only lane.  Optional {@link #swimlanes(String) swimlanes} split every lane by a second groupable
 * column.
 *
 * <h2 class='section'>Moves</h2>
 * <p>
 * Dragging a card to another lane runs the {@link #move(RowAction) move} action; dragging it to another swimlane runs
 * the {@link #swimlaneMove(RowAction) swimlaneMove} action.  Each is an ordinary {@link RowAction}: its
 * {@link RowAction#body(String,String) body} names the new value with the {@code {lane}} or {@code {swimlane}} token,
 * its {@code enabledWhen} rules say when a card may move, and its endpoint stays the authority on who may move it.  A
 * board with no move action is read-only.  {@link #moveConfirm(String,RowAction) moveConfirm} runs another action
 * (usually one that asks for a reason) when a card is dropped on a particular lane.
 *
 * <h2 class='section'>Example:</h2>
 * <p class='bjava'>
 * 	BoardDef <jv>board</jv> = BoardDef.<jsm>create</jsm>(<js>"stage"</js>)
 * 		.lanes(<js>"LEAD"</js>, <js>"WON"</js>, <js>"LOST"</js>)
 * 		.laneAggregate(Aggregate.<jsf>SUM</jsf>, <js>"amount"</js>)
 * 		.lockedLanes(<js>"WON"</js>)
 * 		.card(BoardCard.<jsm>create</jsm>().title(<js>"{name}"</js>))
 * 		.move(RowAction.<jsm>create</jsm>(<js>"move-stage"</js>)
 * 			.method(RowAction.Method.<jsf>PUT</jsf>).endpoint(<js>"/deals/{id}/stage"</js>)
 * 			.body(<js>"stage"</js>, <js>"{lane}"</js>));
 * </p>
 */
public final class BoardDef {

	/** The default most cards shown in one cell. */
	public static final int DEFAULT_LANE_LIMIT = 50;

	/** The default most swimlanes drawn. */
	public static final int DEFAULT_SWIMLANE_LIMIT = 12;

	/** The greatest {@link #laneLimit(int)}. */
	public static final int MAX_LANE_LIMIT = 500;

	/** The greatest {@link #swimlaneLimit(int)}. */
	public static final int MAX_SWIMLANE_LIMIT = 100;

	/** How the swimlanes are ordered. */
	public enum SwimlaneOrder {

		/** Most cards first. */
		COUNT_DESC("countDesc"),

		/** By key, ascending. */
		KEY_ASC("keyAsc"),

		/** As listed by {@link BoardDef#swimlaneValues(String...)}, then the rest by count. */
		DECLARED("declared");

		private final String wire;

		SwimlaneOrder(String wire) {
			this.wire = wire;
		}

		/** @return The wire token. */
		public String wire() {
			return wire;
		}
	}

	private final String lane;
	private final List<String> lanes = new ArrayList<>();
	private final Map<String,String> laneLabels = new LinkedHashMap<>();
	private Aggregate laneAggregate;
	private String laneAggregateColumn;
	private int laneLimit = DEFAULT_LANE_LIMIT;
	private final List<String> lockedLanes = new ArrayList<>();
	private String swimlanes;
	private int swimlaneLimit = DEFAULT_SWIMLANE_LIMIT;
	private boolean swimlaneCollapsed;
	private SwimlaneOrder swimlaneOrder = SwimlaneOrder.COUNT_DESC;
	private final List<String> swimlaneValues = new ArrayList<>();
	private BoardCard card;
	private RowAction move;
	private final Map<String,RowAction> moveConfirm = new LinkedHashMap<>();
	private RowAction swimlaneMove;

	private BoardDef(String lane) {
		this.lane = lane;
	}

	/**
	 * Starts a board whose lanes are the values of a column.
	 *
	 * @param lane The lane column.  Must be a groupable column of the table; checked by {@link #validate(TableSpec)}.
	 * @return A new board.
	 * @throws IllegalArgumentException If the name is blank.
	 */
	public static BoardDef create(String lane) {
		if (ib(lane))
			throw iaex("BoardDef.lane must not be null or blank.");
		return new BoardDef(lane);
	}

	/**
	 * Sets the lane values in display order.
	 *
	 * @param values The values.  At least one, no duplicates.
	 * @return This object.
	 */
	public BoardDef lanes(String...values) {
		lanes.clear();
		lanes.addAll(Arrays.asList(values));
		return this;
	}

	/**
	 * Sets explicit lane labels; a lane without one takes the column's pill label, else its raw value.
	 *
	 * @param labels Lane value to label.
	 * @return This object.
	 */
	public BoardDef laneLabels(Map<String,String> labels) {
		laneLabels.clear();
		if (labels != null)
			laneLabels.putAll(labels);
		return this;
	}

	/**
	 * Sets the total shown in each lane and cell header.  Without it the header shows the card count.
	 *
	 * @param fn The function.
	 * @param column The column folded.  Must be numeric for {@code SUM} and {@code AVG}, and numeric, timestamp or
	 * 	version for {@code MIN} and {@code MAX}.
	 * @return This object.
	 */
	public BoardDef laneAggregate(Aggregate fn, String column) {
		laneAggregate = reqnn("fn", fn);
		laneAggregateColumn = column;
		return this;
	}

	/**
	 * Sets the most cards shown in one cell; the rest sit behind a "show more" control.
	 *
	 * @param n From 1 to {@value #MAX_LANE_LIMIT}.  Default {@value #DEFAULT_LANE_LIMIT}.
	 * @return This object.
	 */
	public BoardDef laneLimit(int n) {
		laneLimit = n;
		return this;
	}

	/**
	 * Names lanes a card cannot leave or enter.
	 *
	 * @param values The lane values.
	 * @return This object.
	 */
	public BoardDef lockedLanes(String...values) {
		lockedLanes.clear();
		lockedLanes.addAll(Arrays.asList(values));
		return this;
	}

	/**
	 * Splits every lane by the values of a second column.
	 *
	 * @param column A groupable column other than the lane column, or <jk>null</jk> for a flat board.
	 * @return This object.
	 */
	public BoardDef swimlanes(String column) {
		swimlanes = column;
		return this;
	}

	/**
	 * Sets the most swimlanes drawn; the rest fold into one "Other" row that shows counts and totals but no cards.
	 *
	 * @param n From 1 to {@value #MAX_SWIMLANE_LIMIT}.  Default {@value #DEFAULT_SWIMLANE_LIMIT}.
	 * @return This object.
	 */
	public BoardDef swimlaneLimit(int n) {
		swimlaneLimit = n;
		return this;
	}

	/**
	 * Sets whether the swimlane rows start collapsed.
	 *
	 * @param value The initial state.  Default <jk>false</jk>.
	 * @return This object.
	 */
	public BoardDef swimlaneCollapsed(boolean value) {
		swimlaneCollapsed = value;
		return this;
	}

	/**
	 * Sets the swimlane order.
	 *
	 * @param order The order.  Default {@link SwimlaneOrder#COUNT_DESC}.
	 * @return This object.
	 */
	public BoardDef swimlaneOrder(SwimlaneOrder order) {
		swimlaneOrder = reqnn("order", order);
		return this;
	}

	/**
	 * Lists swimlane values that always show, even with no cards.
	 *
	 * @param values The values.
	 * @return This object.
	 */
	public BoardDef swimlaneValues(String...values) {
		swimlaneValues.clear();
		swimlaneValues.addAll(Arrays.asList(values));
		return this;
	}

	/**
	 * Sets the card template.  Required.
	 *
	 * @param value The template.
	 * @return This object.
	 */
	public BoardDef card(BoardCard value) {
		card = value == null ? null : value.copy();
		return this;
	}

	/**
	 * Sets the lane move action.  Its body must use the {@code {lane}} token.
	 *
	 * @param action The action, or <jk>null</jk> for none.
	 * @return This object.
	 */
	public BoardDef move(RowAction action) {
		move = action;
		return this;
	}

	/**
	 * Runs another action when a card is dropped on one lane (for example one that asks for a reason).
	 *
	 * @param lane A declared lane value.
	 * @param action The action.
	 * @return This object.
	 */
	public BoardDef moveConfirm(String lane, RowAction action) {
		moveConfirm.put(reqnn("lane", lane), reqnn("action", action));
		return this;
	}

	/**
	 * Sets the swimlane move action.  Its body must use the {@code {swimlane}} token.
	 *
	 * @param action The action, or <jk>null</jk> for none.
	 * @return This object.
	 */
	public BoardDef swimlaneMove(RowAction action) {
		swimlaneMove = action;
		return this;
	}

	/**
	 * Returns an independent copy.
	 *
	 * @return The copy.
	 */
	public BoardDef copy() {
		var c = new BoardDef(lane);
		c.lanes.addAll(lanes);
		c.laneLabels.putAll(laneLabels);
		c.laneAggregate = laneAggregate;
		c.laneAggregateColumn = laneAggregateColumn;
		c.laneLimit = laneLimit;
		c.lockedLanes.addAll(lockedLanes);
		c.swimlanes = swimlanes;
		c.swimlaneLimit = swimlaneLimit;
		c.swimlaneCollapsed = swimlaneCollapsed;
		c.swimlaneOrder = swimlaneOrder;
		c.swimlaneValues.addAll(swimlaneValues);
		c.card = card == null ? null : card.copy();
		c.move = move == null ? null : move.copy();
		moveConfirm.forEach((k, v) -> c.moveConfirm.put(k, v.copy()));
		c.swimlaneMove = swimlaneMove == null ? null : swimlaneMove.copy();
		return c;
	}

	/** @return The lane column. */
	public String lane() {
		return lane;
	}

	/** @return The lane limit. */
	public int laneLimit() {
		return laneLimit;
	}

	/** @return The swimlane limit. */
	public int swimlaneLimit() {
		return swimlaneLimit;
	}

	/** @return The swimlane order. */
	public SwimlaneOrder swimlaneOrder() {
		return swimlaneOrder;
	}

	/** @return Whether the swimlane rows start collapsed. */
	public boolean swimlaneCollapsed() {
		return swimlaneCollapsed;
	}

	/** Every action this board carries, in a stable order; used to resolve and check labels. */
	List<RowAction> actions() {
		var out = new ArrayList<RowAction>();
		if (move != null)
			out.add(move);
		out.addAll(moveConfirm.values());
		if (swimlaneMove != null)
			out.add(swimlaneMove);
		if (card != null)
			out.addAll(card.actions());
		return out;
	}

	/**
	 * Checks this board against its table.
	 *
	 * @param table The table that carries it.
	 * @throws IllegalArgumentException If a rule is broken; the message names the property.
	 */
	@SuppressWarnings({
		"java:S3776" // Validation is a flat list of independent rule checks.
	})
	public void validate(TableSpec table) {
		var tid = table.id();
		var groupable = new HashMap<String,Column>();
		var named = new HashMap<String,Column>();
		for (var c : table.columns()) {
			named.put(c.name(), c);
			if (c.groupable())
				groupable.put(c.name(), c);
		}
		if (! named.containsKey(lane))
			throw iaex("BoardDef.lane '%s' is not a column of TableSpec '%s'.", lane, tid);
		if (! groupable.containsKey(lane))
			throw iaex("BoardDef.lane '%s' is not groupable; call groupable(true) on that column of TableSpec '%s'.", lane, tid);
		if (swimlanes != null) {
			if (eq(swimlanes, lane))
				throw iaex("BoardDef.swimlanes must differ from BoardDef.lane ('%s').", lane);
			if (! named.containsKey(swimlanes))
				throw iaex("BoardDef.swimlanes '%s' is not a column of TableSpec '%s'.", swimlanes, tid);
			if (! groupable.containsKey(swimlanes))
				throw iaex("BoardDef.swimlanes '%s' is not groupable; call groupable(true) on that column of TableSpec '%s'.", swimlanes, tid);
		} else {
			if (! swimlaneValues.isEmpty())
				throw iaex("BoardDef.swimlaneValues needs BoardDef.swimlanes.");
			if (swimlaneMove != null)
				throw iaex("BoardDef.swimlaneMove needs BoardDef.swimlanes.");
		}
		if (table.effectiveRowIdField() == null)
			throw iaex("BoardDef needs TableSpec '%s' to set rowIdField (the identity of a card).", tid);
		if (lanes.isEmpty())
			throw iaex("BoardDef.lanes must name at least one lane.");
		var seen = new HashSet<String>();
		for (var l : lanes) {
			if (ib(l))
				throw iaex("BoardDef.lanes must not contain a blank lane.");
			if (! seen.add(l))
				throw iaex("BoardDef.lanes names lane '%s' twice.", l);
		}
		for (var l : lockedLanes)
			if (! seen.contains(l))
				throw iaex("BoardDef.lockedLanes names '%s', which is not in BoardDef.lanes.", l);
		for (var l : laneLabels.keySet())
			if (! seen.contains(l))
				throw iaex("BoardDef.laneLabels names '%s', which is not in BoardDef.lanes.", l);
		if (laneLimit < 1 || laneLimit > MAX_LANE_LIMIT)
			throw iaex("BoardDef.laneLimit must be from 1 to %s (was %s).", MAX_LANE_LIMIT, laneLimit);
		if (swimlaneLimit < 1 || swimlaneLimit > MAX_SWIMLANE_LIMIT)
			throw iaex("BoardDef.swimlaneLimit must be from 1 to %s (was %s).", MAX_SWIMLANE_LIMIT, swimlaneLimit);
		if (swimlaneOrder == SwimlaneOrder.DECLARED && swimlaneValues.isEmpty())
			throw iaex("BoardDef.swimlaneOrder DECLARED needs BoardDef.swimlaneValues.");
		if (laneAggregate != null && laneAggregate != Aggregate.COUNT) {
			var col = laneAggregateColumn == null ? null : named.get(laneAggregateColumn);
			if (col == null)
				throw iaex("BoardDef.laneAggregate column '%s' is not a column of TableSpec '%s'.", laneAggregateColumn, tid);
			var type = col.searchType();
			var numeric = type == SearchType.NUMERIC;
			var ordered = numeric || type == SearchType.TIMESTAMP || type == SearchType.VERSION;
			if ((laneAggregate == Aggregate.SUM || laneAggregate == Aggregate.AVG) && ! numeric)
				throw iaex("BoardDef.laneAggregate %s needs a numeric column (searchType NUMERIC); '%s' is not.", laneAggregate.wire(), laneAggregateColumn);
			if ((laneAggregate == Aggregate.MIN || laneAggregate == Aggregate.MAX) && ! ordered)
				throw iaex("BoardDef.laneAggregate %s needs a numeric, timestamp or version column; '%s' is not.", laneAggregate.wire(), laneAggregateColumn);
		}
		if (card == null)
			throw iaex("BoardDef.card is required.");
		if (ib(card.title()))
			throw iaex("BoardCard.title is required.");
		for (var c : card.columnNames())
			if (! named.containsKey(c))
				throw iaex("BoardCard names column '%s', which is not a column of TableSpec '%s'.", c, tid);
		checkMove("move", move, "{lane}");
		checkMove("swimlaneMove", swimlaneMove, "{swimlane}");
		for (var e : moveConfirm.entrySet()) {
			if (! seen.contains(e.getKey()))
				throw iaex("BoardDef.moveConfirm names lane '%s', which is not in BoardDef.lanes.", e.getKey());
			checkMove("moveConfirm[" + e.getKey() + "]", e.getValue(), null);
		}
		for (var a : card.actions())
			if ((ib(a.method) || ib(a.endpoint)) && a.href == null)
				throw iaex("BoardCard.menu action '%s' needs a method and an endpoint.", a.id);
		if (table.serverQueried() && table.maxSortKeys() < TableSpec.GROUP_COLUMNS_LIMIT + 1)
			throw iaex("BoardDef in server mode needs TableSpec '%s' maxSortKeys of at least %s (was %s).", tid, TableSpec.GROUP_COLUMNS_LIMIT + 1, table.maxSortKeys());
	}

	private static void checkMove(String property, RowAction a, String token) {
		if (a == null)
			return;
		if (ib(a.method))
			throw iaex("BoardDef.%s action '%s' needs a non-safe method.", property, a.id);
		if (ib(a.endpoint))
			throw iaex("BoardDef.%s action '%s' needs an endpoint.", property, a.id);
		if (token != null) {
			var ok = false;
			if (a.body != null)
				for (var v : a.body.values())
					ok |= v.contains(token);
			if (! ok)
				throw iaex("BoardDef.%s action '%s' needs a body member that uses %s.", property, a.id, token);
		}
	}

	/**
	 * Returns the wire form of this board.
	 *
	 * <p>
	 * Keys: {@code lane}, {@code lanes}, {@code laneLabels}, {@code laneAggregate} ({@code fn} and {@code column}),
	 * {@code laneLimit}, {@code lockedLanes}, {@code swimlanes}, {@code swimlaneLimit}, {@code swimlaneCollapsed},
	 * {@code swimlaneOrder}, {@code swimlaneValues}, {@code card}, {@code move}, {@code moveConfirm} and
	 * {@code swimlaneMove}.  Optional keys are omitted when unset.
	 *
	 * @return The map.
	 */
	public Map<String,Object> toCardBody() {
		var m = new LinkedHashMap<String,Object>();
		m.put("lane", lane);
		m.put("lanes", List.copyOf(lanes));
		if (! laneLabels.isEmpty())
			m.put("laneLabels", new LinkedHashMap<>(laneLabels));
		if (laneAggregate != null) {
			var a = new LinkedHashMap<String,Object>();
			a.put("fn", laneAggregate.wire());
			if (laneAggregateColumn != null)
				a.put("column", laneAggregateColumn);
			m.put("laneAggregate", a);
		}
		m.put("laneLimit", laneLimit);
		if (! lockedLanes.isEmpty())
			m.put("lockedLanes", List.copyOf(lockedLanes));
		if (swimlanes != null)
			m.put("swimlanes", swimlanes);
		m.put("swimlaneLimit", swimlaneLimit);
		m.put("swimlaneCollapsed", swimlaneCollapsed);
		m.put("swimlaneOrder", swimlaneOrder.wire());
		if (! swimlaneValues.isEmpty())
			m.put("swimlaneValues", List.copyOf(swimlaneValues));
		m.put("card", card == null ? null : card.toCardBody());
		if (move != null)
			m.put("move", plain(move));
		if (! moveConfirm.isEmpty()) {
			var mc = new LinkedHashMap<String,Object>();
			moveConfirm.forEach((k, v) -> mc.put(k, plain(v)));
			m.put("moveConfirm", mc);
		}
		if (swimlaneMove != null)
			m.put("swimlaneMove", plain(swimlaneMove));
		return m;
	}

	/** Converts a bean (or list of beans) to the plain maps, lists and scalars a parsed JSON body would hold. */
	static Object plain(Object bean) {
		return Json.to(Json.of(bean), Object.class);
	}
}
