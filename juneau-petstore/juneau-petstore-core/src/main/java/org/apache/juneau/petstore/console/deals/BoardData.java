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
package org.apache.juneau.petstore.console.deals;

import static org.apache.juneau.commons.utils.Shorts.*;

import java.time.*;
import java.util.*;
import java.util.function.*;

import org.apache.juneau.console.views.*;
import org.apache.juneau.http.response.*;
import org.apache.juneau.marshall.collections.*;
import org.apache.juneau.petstore.console.data.*;
import org.apache.juneau.petstore.console.pages.*;
import org.apache.juneau.petstore.dto.*;

/**
 * The grid the Deals board draws: deals grouped by stage (the board's columns) and owner (its swimlanes), with counts
 * and totals for every column, swimlane and cell.
 *
 * <p>
 * Grouping happens here, in Java, over the rows the caller may see.  Each card is the row's own
 * {@link DealView#frame() frame}, which already carries the per-caller flags {@code canEdit}, {@code canChangeStage}
 * and {@code canReassign}, so the browser never applies a role rule of its own.  The swimlane entries add one more
 * server decision, {@code droppable}: whether the caller may drop a card into that row at all.
 *
 * <h2 class='section'>Example:</h2>
 * <p class='bjava'>
 * 	<jk>var</jk> <jv>grid</jv> = BoardData.<jsm>build</jsm>(<jv>views</jv>, BoardData.Options.<jsm>of</jsm>(<js>"owner"</js>, <jk>true</jk>, <jk>true</jk>, <js>"mgr01"</js>), <jv>labels</jv>);
 * </p>
 */
public final class BoardData {

	/** The ids of the filters the board offers, in menu order. */
	public static final List<String> PRESETS = List.of("all", "open", "mine", "closing-this-month", "needs-approval");

	/** The id of the swimlane that holds the owners past the limit. */
	public static final String OTHER = "Other";

	private static final String COUNT = "count";
	private static final String TOTAL = "total";

	/** The id of the swimlane that holds deals with no owner. */
	public static final String UNASSIGNED = "Unassigned";

	/** The id of the one swimlane of a flat board. */
	public static final String ALL = "All";

	private BoardData() {}

	/**
	 * What shapes one answer.
	 *
	 * @param flat Whether the board has one swimlane for every deal.
	 * @param laneLimit The most cards one cell returns.
	 * @param swimlaneLimit The most owners drawn before the rest fold into {@value BoardData#OTHER}.
	 * @param manager Whether the caller is a manager.
	 * @param writer Whether the caller may write deals (a rep or a manager).
	 * @param user The caller's principal name, or <jk>null</jk>.
	 */
	public record Options(boolean flat, int laneLimit, int swimlaneLimit, boolean manager, boolean writer, String user) {

		/**
		 * Options with the default limits.
		 *
		 * @param swimlane {@code owner} or {@code none}.
		 * @param manager Whether the caller is a manager.
		 * @param writer Whether the caller may write deals.
		 * @param user The caller's principal name, or <jk>null</jk>.
		 * @return The options.
		 * @throws BadRequest If the swimlane is neither {@code owner} nor {@code none}.
		 */
		public static Options of(String swimlane, boolean manager, boolean writer, String user) {
			return of(swimlane, BoardCardType.DEFAULT_LANE_LIMIT, BoardCardType.DEFAULT_SWIMLANE_LIMIT, manager, writer, user);
		}

		/**
		 * Options with explicit limits.
		 *
		 * @param swimlane {@code owner} or {@code none}.
		 * @param laneLimit The most cards one cell returns; at least 1.
		 * @param swimlaneLimit The most owners drawn before the rest fold into {@value BoardData#OTHER}; at least 1.
		 * @param manager Whether the caller is a manager.
		 * @param writer Whether the caller may write deals.
		 * @param user The caller's principal name, or <jk>null</jk>.
		 * @return The options.
		 * @throws BadRequest If the swimlane is neither {@code owner} nor {@code none}, or a limit is below 1.
		 */
		public static Options of(String swimlane, int laneLimit, int swimlaneLimit, boolean manager, boolean writer, String user) {
			var s = swimlane == null || swimlane.isBlank() ? "owner" : swimlane;
			if (! (eq(s, "owner") || eq(s, "none")))
				throw new BadRequest("Unknown swimlane '%s'; choose 'owner' or 'none'", swimlane);
			if (laneLimit < 1 || swimlaneLimit < 1)
				throw new BadRequest("laneLimit and swimlaneLimit must be at least 1");
			return new Options(eq(s, "none"), laneLimit, swimlaneLimit, manager, writer, user);
		}
	}

	/**
	 * The test that keeps the deals a preset names.
	 *
	 * @param preset One of {@link #PRESETS}, or <jk>null</jk> for {@code all}.
	 * @param manager Whether the caller is a manager.
	 * @param user The caller's principal name, or <jk>null</jk> when nobody is signed in.
	 * @return The test.
	 * @throws BadRequest If the preset is unknown, or {@code mine} is asked for with nobody signed in.
	 * @throws Forbidden If {@code needs-approval} is asked for by a caller who is not a manager.
	 */
	public static Predicate<DealView> preset(String preset, boolean manager, String user) {
		var id = preset == null || preset.isBlank() ? "all" : preset;
		return switch (id) {
			case "all" -> d -> true;
			case "open" -> d -> d.stage().isOpen();
			case "mine" -> {
				if (user == null || user.isBlank())
					throw new BadRequest("The 'mine' preset needs a signed-in user");
				yield d -> eq(user, d.owner());
			}
			case "closing-this-month" -> {
				var month = YearMonth.from(PetstoreSeed.now().atOffset(ZoneOffset.UTC));
				yield d -> d.expectedClose() != null && YearMonth.from(d.expectedClose()).equals(month);
			}
			case "needs-approval" -> {
				if (! manager)
					throw new Forbidden("Only a manager may see the deals that need approval");
				yield d -> d.pendingApprovals() > 0;
			}
			default -> throw new BadRequest("Unknown preset '%s'; choose one of: %s", preset, PRESETS);
		};
	}

	/**
	 * Groups the deals into the board's columns, swimlanes and cells.
	 *
	 * @param views The deals to draw, already as the caller may see them.
	 * @param o What shapes the answer.
	 * @param labels The label lookup for the request language.
	 * @return {@code {lanes, swimlanes, cells}}; every column and swimlane appears, and so does every cell, empty or not.
	 */
	public static JsonMap build(List<DealView> views, Options o, Labels labels) {
		var swimlanes = swimlaneIds(views, o);
		var folded = new HashSet<String>();
		var known = new LinkedHashSet<String>();
		swimlanes.forEach(s -> (s.folded ? folded : known).add(s.id));

		var order = Comparator.comparing(DealView::expectedClose, Comparator.nullsLast(LocalDate::compareTo)).thenComparingLong(DealView::id);
		var grouped = new LinkedHashMap<String,List<DealView>>();
		for (var d : views.stream().sorted(order).toList())
			grouped.computeIfAbsent(d.stage().name() + "\u0000" + swimlaneOf(d, o, folded), k -> new ArrayList<>()).add(d);

		var lanes = new ArrayList<JsonMap>();
		var cells = new ArrayList<JsonMap>();
		var laneStats = new LinkedHashMap<String,double[]>();
		var swimlaneStats = new LinkedHashMap<String,double[]>();
		for (var stage : DealStage.values()) {
			for (var s : swimlanes) {
				if (s.folded)
					continue;
				var members = grouped.getOrDefault(stage.name() + "\u0000" + s.id, List.of());
				cells.add(cell(stage, s.id, members, o.laneLimit()));
				add(laneStats, stage.name(), members);
				add(swimlaneStats, s.id, members);
			}
		}
		for (var stage : DealStage.values())
			lanes.add(new JsonMap().append("id", stage.name()).append(COUNT, (int)laneStats.getOrDefault(stage.name(), new double[2])[0])
				.append(TOTAL, laneStats.getOrDefault(stage.name(), new double[2])[1]).append("locked", stage == DealStage.WON));

		var out = new ArrayList<JsonMap>();
		for (var s : swimlanes) {
			if (s.folded)
				continue;
			var st = swimlaneStats.getOrDefault(s.id, new double[2]);
			out.add(new JsonMap().append("id", s.id).append("label", s.label(labels)).append(COUNT, (int)st[0]).append(TOTAL, st[1])
				.append("collapsed", false).append("droppable", droppable(s, o)).append("assignable", s.assignable())
				.append("other", s.other).append("unassigned", s.unassigned));
		}
		return new JsonMap().append("lanes", lanes).append("swimlanes", out).append("cells", cells);
	}

	// Swimlanes

	private record Swimlane(String id, boolean other, boolean unassigned, boolean folded, boolean flat) {

		boolean assignable() {
			return ! other && ! unassigned && ! flat;
		}

		String label(Labels labels) {
			if (other)
				return labels.text("petstore.deals.board.other");
			if (unassigned)
				return labels.text("petstore.deals.board.unassigned");
			if (flat)
				return labels.text("petstore.deals.board.allDeals");
			return id;
		}
	}

	private static List<Swimlane> swimlaneIds(List<DealView> views, Options o) {
		if (o.flat())
			return List.of(new Swimlane(ALL, false, false, false, true));
		var owners = new LinkedHashSet<>(PetstoreSeed.OWNERS);
		var extra = new TreeSet<String>();
		var unassigned = false;
		for (var d : views) {
			if (d.owner() == null || d.owner().isBlank())
				unassigned = true;
			else if (! owners.contains(d.owner()))
				extra.add(d.owner());
		}
		owners.addAll(extra);
		var out = new ArrayList<Swimlane>();
		var overflow = false;
		var n = 0;
		for (var id : owners) {
			if (n++ < o.swimlaneLimit()) {
				out.add(new Swimlane(id, false, false, false, false));
			} else {
				out.add(new Swimlane(id, false, false, true, false));
				overflow = true;
			}
		}
		var result = new ArrayList<Swimlane>(out);
		if (overflow)
			result.add(new Swimlane(OTHER, true, false, false, false));
		if (unassigned)
			result.add(new Swimlane(UNASSIGNED, false, true, false, false));
		return result;
	}

	private static String swimlaneOf(DealView d, Options o, Set<String> folded) {
		if (o.flat())
			return ALL;
		if (d.owner() == null || d.owner().isBlank())
			return UNASSIGNED;
		return folded.contains(d.owner()) ? OTHER : d.owner();
	}

	/** Whether the caller may drop a card into the swimlane: a manager anywhere, a writer into their own row (or the one flat row), nobody else. */
	private static boolean droppable(Swimlane s, Options o) {
		if (o.manager())
			return s.assignable() || s.flat();
		if (! o.writer())
			return false;
		return s.flat() || eq(s.id, o.user());
	}

	// Cells

	private static JsonMap cell(DealStage stage, String swimlane, List<DealView> members, int limit) {
		var cards = new ArrayList<Map<String,Object>>();
		for (var d : members) {
			if (cards.size() >= limit)
				break;
			cards.add(d.frame());
		}
		var total = members.stream().mapToDouble(DealView::amount).sum();
		return new JsonMap().append("lane", stage.name()).append("swimlane", swimlane).append(COUNT, members.size()).append(TOTAL, total)
			.append("truncated", members.size() > cards.size()).append("cards", cards);
	}

	private static void add(Map<String,double[]> stats, String key, List<DealView> members) {
		var s = stats.computeIfAbsent(key, k -> new double[2]);
		s[0] += members.size();
		s[1] += members.stream().mapToDouble(DealView::amount).sum();
	}
}
