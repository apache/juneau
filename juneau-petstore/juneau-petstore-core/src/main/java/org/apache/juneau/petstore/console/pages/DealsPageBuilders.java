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
package org.apache.juneau.petstore.console.pages;

import static org.apache.juneau.commons.utils.Shorts.*;
import static org.apache.juneau.commons.utils.StringUtils.*;
import static org.apache.juneau.console.freemarker.FreemarkerDsl.*;
import static org.apache.juneau.petstore.auth.PetstoreRoles.*;

import java.time.*;
import java.util.*;

import org.apache.juneau.commons.beanquery.*;
import org.apache.juneau.console.*;
import org.apache.juneau.console.TopicDecl.*;
import org.apache.juneau.console.freemarker.*;
import org.apache.juneau.console.views.*;
import org.apache.juneau.console.views.RowAction.*;
import org.apache.juneau.console.views.TableSpec.*;
import org.apache.juneau.petstore.console.data.*;
import org.apache.juneau.petstore.console.activities.*;
import org.apache.juneau.petstore.dto.*;

/**
 * Builder-only Deals page ({@code /console/deals}): a server-mode table of the sales deals, grouped by stage with the
 * amounts totalled, and the page of one deal.
 *
 * <p>
 * The browser asks the server for each page of rows and patches them from live-row frames on {@link #ROWS_TOPIC}.  A
 * rep gets the new-deal dialog and the edit and stage actions on its own deals; a manager also gets the bulk bar, the
 * reassign and delete actions and the "Needs approval" view; a viewer gets the read-only table.
 *
 * <h2 class='section'>Example:</h2>
 * <p class='bjava'>
 * 	<jk>return</jk> <jsm>twin</jsm>(<jv>req</jv>, DealsPageBuilders.<jsm>deals</jsm>(ConsoleWrites.<jsm>roles</jsm>(<jv>req</jv>)));
 * </p>
 */
@SuppressWarnings({
	"java:S1192" // Page-definition ids and labels repeat as inline literals by design.
})
public final class DealsPageBuilders {

	/** The topic that carries live row frames to the Deals table. */
	public static final String ROWS_TOPIC = Topics.custom("petstore", "deals");

	/** The number of rows above which an export runs as a background job. */
	public static final long EXPORT_ASYNC_ABOVE = 5000;

	private DealsPageBuilders() {}

	/**
	 * The Deals page.
	 *
	 * @param roles The viewer's roles.
	 * @param user The viewer's principal name, or <jk>null</jk> when nobody is signed in; it is the {@code viewer} fact the {@code $me} token resolves against.
	 * @param labels The label lookup for the request language.
	 * @return The page spec.
	 */
	public static PageSpec deals(List<String> roles, String user, Labels labels) {
		return pageSpec().tab("deals").toolkit("views", "datatables-buttons", "datatables-export")
			.html("view-toggle", labels.text("petstore.deals.view.label"), viewToggle(labels, false))
			.facts(Map.of("viewer", ViewerFacts.of(roles, user)))
			.topic(topicDecl(ROWS_TOPIC).retain(false).publisher(Publisher.SERVER))
			.bridge(BridgeDecl.sse("deals-feed", "servlet:/juneau-bus/session").downstream(ROWS_TOPIC))
			.table(dealsTable(roles, user, labels), c -> c.title(labels.text("petstore.deals.title")).subscribes(Subscription.to(ROWS_TOPIC).as("rows")));
	}

	/** The table and board links; the current view is plain text, the other one a link. */
	private static String viewToggle(Labels labels, boolean board) {
		var label = escapeHtml(labels.text("petstore.deals.view.label"));
		var table = escapeHtml(labels.text("petstore.deals.view.table"));
		var cards = escapeHtml(labels.text("petstore.deals.view.board"));
		var links = board ? "<a href=\"/console/deals\">" + table + "</a> | <strong>" + cards + "</strong>"
			: "<strong>" + table + "</strong> | <a href=\"/console/deals/board\">" + cards + "</a>";
		return "<nav aria-label=\"" + label + "\">" + links + "</nav>";
	}

	/**
	 * The Deals board page: the table's deals as cards, a column per stage and (by default) a row per owner.
	 *
	 * <p>
	 * The page carries one {@code board} card.  Its body names the deal fields, the stage columns, the endpoint that
	 * answers the grid and the two calls a move makes (the stage call and, for managers, the owner call); the script
	 * that draws it ({@code petstore-board.js}) knows none of those names.  The card-level flags {@code canChangeStage}
	 * and {@code canReassign} on every deal come from the server, so a rep and a viewer see the same page with fewer drop
	 * targets.
	 *
	 * @param roles The viewer's roles.
	 * @param user The viewer's principal name, or <jk>null</jk> when nobody is signed in.
	 * @param labels The label lookup for the request language.
	 * @return The page spec.
	 */
	public static PageSpec board(List<String> roles, String user, Labels labels) {
		var stages = Arrays.stream(DealStage.values()).map(Enum::name).toList();
		var text = new LinkedHashMap<String,Object>();
		var stageLabels = new LinkedHashMap<String,Object>();
		for (var st : stages)
			stageLabels.put(st, labels.text("petstore.deals.stage." + st.toLowerCase(Locale.ROOT)));
		text.put("lanes", stageLabels);
		for (var k : BOARD_LABELS)
			text.put(k, labels.text("petstore.deals.board." + k));
		var presets = new ArrayList<Map<String,Object>>();
		for (var id : List.of("all", "open", "mine", "closing-this-month", "needs-approval")) {
			if (eq(id, "mine") && (user == null || user.isBlank()))
				continue;
			if (eq(id, "needs-approval") && ! isManager(roles))
				continue;
			presets.add(Map.of("id", id, "label", labels.text("petstore.deals.board.preset." + id)));
		}
		var swimlanes = List.of(Map.of("id", "owner", "label", labels.text("petstore.deals.board.swimlane.owner")),
			Map.of("id", "none", "label", labels.text("petstore.deals.board.swimlane.none")));
		var move = new LinkedHashMap<String,Object>();
		move.put("endpoint", "/console/deals/{id}/stage");
		move.put("method", "PUT");
		move.put("body", Map.of("stage", "{lane}"));
		move.put("confirmForm", Map.of("LOST", "lostReason"));
		var card = new LinkedHashMap<String,Object>();
		card.put("id", "id");
		card.put("title", "name");
		card.put("subtitle", "accountName");
		card.put("amount", "amount");
		card.put("date", "expectedClose");
		card.put("owner", "owner");
		card.put("priority", "priority");
		card.put("badge", "pendingApprovals");
		card.put("href", "/console/deals/{id}/summary");
		card.put("canMove", "canChangeStage");
		card.put("canSwimlane", "canReassign");
		var board = cardSpec("board", "deals-board").title(labels.text("petstore.deals.title"))
			.body("lane", "stage").body("lanes", stages).body("laneAggregate", Map.of("fn", "SUM", "field", "amount"))
			.body("swimlane", "owner").body("card", card).body("dataUrl", "/console/deals/board/data")
			.body("move", move).body("swimlaneMove", Map.of("endpoint", "/console/deals/{id}/owner", "method", "PUT", "body", Map.of("owner", "{swimlane}")))
			.body("bodyWrap", "fields").body("moreUrl", "/console/deals").body("presets", presets).body("swimlaneOptions", swimlanes).body("labels", text);
		return pageSpec().tab("deals").toolkit("views")
			.init("/console/deals/board/petstore-board.js").css("/console/deals/board/petstore-board.css")
			.html("view-toggle", labels.text("petstore.deals.view.label"), viewToggle(labels, true))
			.card(board);
	}

	/** The board's interface strings, under {@code petstore.deals.board.}. */
	private static final List<String> BOARD_LABELS = List.of("swimlane", "preset", "refresh", "empty", "other", "unassigned", "allDeals", "more",
		"moveTo", "stage", "owner", "pickedUp", "droppedOn", "cancelled", "moved", "failed", "approvals", "priority", "collapse", "expand", "locked",
		"loading", "column", "row", "total", "lostReason", "confirm", "cancel");

	/**
	 * The Deals table: the page builds it, and the query, row and export endpoints reuse it so all of them agree on
	 * columns, labels and limits.
	 *
	 * @param roles The viewer's roles.
	 * @param labels The label lookup for the request language.
	 * @return A new table spec.
	 */
	public static TableSpec dealsTable(List<String> roles, Labels labels) {
		return dealsTable(roles, null, labels);
	}

	/**
	 * The Deals table for a known viewer: as {@link #dealsTable(List, Labels)}, plus the "mine" preset when a user is signed in,
	 * because its {@code $me} filter means nothing without one.
	 *
	 * @param roles The viewer's roles.
	 * @param user The viewer's principal name, or <jk>null</jk> when nobody is signed in.
	 * @param labels The label lookup for the request language.
	 * @return A new table spec.
	 */
	public static TableSpec dealsTable(List<String> roles, String user, Labels labels) {
		var manager = isManager(roles);
		var writer = manager || roles.contains(REP);
		var ribbon = Ribbons.standard();
		if (writer)
			ribbon.create(RibbonItem.dialog("add-deal").title(labels.text("petstore.deals.add")).symbol("plus")
				.form("/console/deals/new-form").endpoint("/console/deals").method(Method.POST).onSuccess(OnSuccess.REDRAW));
		var t = tableSpec("deals").labels(labels, "petstore.deals").rowType("Deal").dataMode(DataMode.SERVER).dataUrl("/console/deals/query").rowIdField("id")
			.exportUrl("/console/deals/export").exportAsyncAbove(EXPORT_ASYNC_ABOVE).urlState("day", "window")
			.columnConfig(Map.of("tabs", List.of("columns", "sort")))
			.operators(SearchOperatorSet.standard())
			.groupBy("stage")
			.defaultOrder("expectedClose", Sort.ASC)
			.filterPreset(filterPreset("open").filter("stage", "$in(LEAD,QUALIFIED,PROPOSAL,NEGOTIATION)").sort("expectedClose", Sort.ASC))
			.filterPreset(filterPreset("closing-this-month").labelKey("closing").filter("expectedClose", closingThisMonth()).sort("expectedClose", Sort.ASC))
			.filterPreset(filterPreset("negotiation").filter("stage", "$eq(NEGOTIATION)").sort("expectedClose", Sort.ASC))
			.filterPreset(filterPreset("won").filter("stage", "$eq(WON)").sort("expectedClose", Sort.DESC))
			.filterPreset(filterPreset("lost").filter("stage", "$eq(LOST)").sort("expectedClose", Sort.DESC));
		if (user != null && ! user.isBlank())
			t.filterPreset(filterPreset("mine").filter("owner", "$eq($me)").filter("stage", "$in(LEAD,QUALIFIED,PROPOSAL,NEGOTIATION)").sort("expectedClose", Sort.ASC));
		if (manager)
			t.filterPreset(filterPreset("needs-approval").labelKey("needsApproval").filter("pendingApprovals", "$gt(0)").sort("expectedClose", Sort.ASC));
		var owner = column("owner").searchType(SearchType.TEXT);
		if (canReassign(roles))
			owner.render(Render.editSelect("edit-owner", "owner").options(PetstoreSeed.OWNERS.toArray(String[]::new)));
		t.defaultFilter("open")
			.detail(RowDetails.deal(roles, labels))
			.columns(
				column("id").searchType(SearchType.NUMERIC).defaultVisible(false),
				column("accountId").searchType(SearchType.NUMERIC).defaultVisible(false),
				column("contactId").searchType(SearchType.NUMERIC).defaultVisible(false),
				column("name").href("/console/deals/{id}/summary").searchType(SearchType.TEXT),
				column("accountName").labelKey("account").searchType(SearchType.TEXT),
				column("contactName").labelKey("contact").searchType(SearchType.TEXT),
				column("stage").render(stageRender(roles, labels)).searchType(SearchType.ENUM).groupable(true),
				column("amount").render(render("decimal").meta("places", 2)).searchType(SearchType.NUMERIC)
					.aggregate(Aggregate.SUM).aggregateFormat("currency:USD"),
				column("lineCount").labelKey("lines").searchType(SearchType.NUMERIC),
				column("probability").searchType(SearchType.NUMERIC),
				column("approval").render(PillRenders.lineApproval(labels)).searchType(SearchType.TEXT),
				column("pendingApprovals").searchType(SearchType.NUMERIC).defaultVisible(false),
				owner,
				column("expectedClose").render("date").searchType(SearchType.TIMESTAMP),
				column("priority").searchType(SearchType.BOOLEAN))
			.ribbon(ribbon.export().copy().build());
		if (writer)
			t.rowActions(rowActions(manager, labels));
		if (manager) {
			var selection = selectionDef("id").selectAll(true).scope(SelectionDef.Scope.PERSISTENT).labelField("name");
			t.selection(selection)
				.bulk(bulkMutateDef(WritePermit.forCapability("deals.reassign"), selection).actions(
					rowAction("reassign").endpoint("/console/deals/bulk/owner").method(Method.POST)
						.bulkMode(BulkMode.AGGREGATE).form("/console/deals/bulk/owner-form"),
					rowAction("move-stage").labelKey("moveStage").endpoint("/console/deals/bulk/stage").method(Method.POST)
						.bulkMode(BulkMode.AGGREGATE).form("/console/deals/bulk/stage-form")));
		}
		return t;
	}

	/** The stage cell: a select edit for a writer (the open stages the row offers), the status pill for everyone else. */
	private static Render stageRender(List<String> roles, Labels labels) {
		return isManager(roles) || roles.contains(REP) ? Render.editSelect("edit-stage", "stage").optionsField("stageOptions") : PillRenders.dealStage(labels);
	}

	/** The "Closing this month" filter: the clock's month, both ends included. */
	private static String closingThisMonth() {
		var month = YearMonth.from(PetstoreSeed.now().atOffset(ZoneOffset.UTC));
		return f("$between(%s,%s)", month.atDay(1), month.atEndOfMonth());
	}

	private static RowAction[] rowActions(boolean manager, Labels labels) {
		var edit = rowAction("edit").form("/console/deals/{id}/edit-form").present(Present.DIALOG)
			.endpoint("/console/deals/{id}").method(Method.PUT).onSuccess(OnSuccess.MERGE_ROW)
			.visibleWhen(VisibilityRule.when("canEdit").eq(true));
		var editStage = rowAction("edit-stage").labelKey("stage").endpoint("/console/deals/{id}/stage").method(Method.PUT).noConfirm()
			.present(Present.INLINE).onSuccess(OnSuccess.MERGE_ROW).visibleWhen(VisibilityRule.when("canChangeStage").eq(true));
		var editOwner = rowAction("edit-owner").labelKey("reassign").endpoint("/console/deals/{id}/owner").method(Method.PUT).noConfirm()
			.present(Present.INLINE).onSuccess(OnSuccess.MERGE_ROW).visibleWhen(VisibilityRule.when("canReassign").eq(true));
		var stage = rowAction("stage").form("/console/deals/{id}/stage-form").present(Present.DIALOG)
			.endpoint("/console/deals/{id}/stage").method(Method.PUT).onSuccess(OnSuccess.REDRAW)
			.visibleWhen(VisibilityRule.when("canChangeStage").eq(true));
		if (! manager)
			return new RowAction[] {edit, stage, editStage};
		var delete = rowAction("delete").endpoint("/console/deals/{id}").method(Method.DELETE)
			.confirm(labels.text("petstore.deals.action.deleteConfirm")).confirmLabel(labels.text("petstore.deals.action.delete")).tone(Tone.DANGER).confirmRenderer("typed").onSuccess(OnSuccess.REDRAW);
		return new RowAction[] {edit, stage, editStage, editOwner, delete};
	}

	/**
	 * The Lines table of the row detail: the lines of the deal the detail opened from.
	 *
	 * <p>
	 * The detail scopes it with {@code dealId}, so it reads {@code /console/deals/lines/rows}.  A line may be edited in
	 * its cells, approved or removed; every action is shown only on the lines the caller may change, and the approve
	 * action only to managers.  Each action refreshes the enclosing deal row, so its amount follows the lines.
	 *
	 * @param roles The viewer's roles.
	 * @param labels The label lookup for the request language.
	 * @return A new table spec.
	 */
	public static TableSpec linesTable(List<String> roles, Labels labels) {
		return linesTable(roles, null, labels);
	}

	/**
	 * The Lines table, for the row detail or for the page of one deal.
	 *
	 * <p>
	 * With a deal it reads that deal's own feed and adds the add-line dialog to its ribbon, which needs the deal in its
	 * URLs.  Without one the lines of a row detail carry an "Add another line" action instead.
	 *
	 * @param roles The viewer's roles.
	 * @param dealId The deal the page shows, or <jk>null</jk> for the row detail's scoped table.
	 * @param labels The label lookup for the request language.
	 * @return A new table spec.
	 */
	public static TableSpec linesTable(List<String> roles, Long dealId, Labels labels) {
		var manager = isManager(roles);
		var writer = manager || roles.contains(REP);
		var dataUrl = dealId == null ? "/console/deals/lines/rows" : "/console/deals/" + dealId + "/lines/rows";
		Render quantity = render("decimal").meta("places", 0);
		Render price = render("decimal").meta("places", 2);
		Render discount = render("decimal").meta("places", 2);
		if (writer) {
			quantity = render("edit").meta("action", "edit-quantity").meta("column", "quantity").meta("input", "number");
			price = render("edit").meta("action", "edit-price").meta("column", "unitPrice").meta("input", "number");
			discount = render("edit").meta("action", "edit-discount").meta("column", "discountPct").meta("input", "number");
		}
		var t = tableSpec("deal-lines").labels(labels, "petstore.lines").rowType("DealLine").dataMode(DataMode.CLIENT).dataUrl(dataUrl).rowIdField("id")
			.columns(
				column("id").searchType(SearchType.NUMERIC).defaultVisible(false),
				column("petName").labelKey("pet").href("/console/pets/{petId}/summary").searchType(SearchType.TEXT),
				column("species").render(PillRenders.species()).searchType(SearchType.ENUM),
				column("quantity").render(quantity).searchType(SearchType.NUMERIC),
				column("unitPrice").render(price).searchType(SearchType.NUMERIC),
				column("discountPct").labelKey("discount").render(discount).searchType(SearchType.NUMERIC),
				column("approval").render(PillRenders.lineApproval(labels)).searchType(SearchType.TEXT),
				column("lineTotal").labelKey("total").render(render("decimal").meta("places", 2)).searchType(SearchType.NUMERIC)
					.aggregate(Aggregate.SUM).aggregateFormat("currency:USD"));
		if (! writer)
			return t;
		var actions = new ArrayList<RowAction>();
		actions.add(inlineLineEdit("edit-quantity"));
		actions.add(inlineLineEdit("edit-price"));
		actions.add(inlineLineEdit("edit-discount"));
		if (manager)
			actions.add(rowAction("approve").endpoint("/console/deals/{dealId}/lines/{id}/approve").method(Method.PUT)
				.confirm(labels.text("petstore.lines.action.approveConfirm")).confirmLabel(labels.text("petstore.lines.action.confirmApprove")).onSuccess(OnSuccess.REFRESH_DETAIL)
				.visibleWhen(VisibilityRule.when("canApprove").eq(true)));
		actions.add(rowAction("remove").endpoint("/console/deals/{dealId}/lines/{id}").method(Method.DELETE)
			.confirm(labels.text("petstore.lines.action.removeConfirm")).confirmLabel(labels.text("petstore.lines.action.confirmRemove")).tone(Tone.DANGER).onSuccess(OnSuccess.REFRESH_DETAIL)
			.visibleWhen(VisibilityRule.when("canEdit").eq(true)));
		if (dealId == null)
			actions.add(rowAction("add-line").labelKey("addAnother").form("/console/deals/{dealId}/lines/add-form").present(Present.DIALOG)
				.endpoint("/console/deals/{dealId}/lines").method(Method.POST).onSuccess(OnSuccess.REFRESH_DETAIL)
				.visibleWhen(VisibilityRule.when("canEdit").eq(true)));
		else
			t.ribbon(RibbonItem.refresh(), RibbonItem.dialog("add-line").title(labels.text("petstore.lines.add")).symbol("plus")
				.form("/console/deals/" + dealId + "/lines/add-form").endpoint("/console/deals/" + dealId + "/lines").method(Method.POST).onSuccess(OnSuccess.REFRESH_DETAIL));
		return t.rowActions(actions);
	}

	private static RowAction inlineLineEdit(String id) {
		return rowAction(id).labelKey("edit").endpoint("/console/deals/{dealId}/lines/{id}").method(Method.PUT).noConfirm().present(Present.INLINE)
			.onSuccess(OnSuccess.REFRESH_DETAIL).visibleWhen(VisibilityRule.when("canEdit").eq(true));
	}

	/**
	 * One deal, on one tab: the summary, the lines or the activity.
	 *
	 * @param d The deal.
	 * @param tab The tab: {@code summary}, {@code lines} or {@code activity}.
	 * @param roles The viewer's roles.
	 * @param labels The label lookup for the request language.
	 * @return The page spec.
	 */
	public static PageSpec deal(Deal d, String tab, List<String> roles, Labels labels) {
		var href = "/console/deals/" + d.getId();
		var nav = f("deals/d%s/%s", d.getId(), tab);
		var p = pageSpec().tab(nav).toolkit("views").title(d.getName())
			.facts(Map.of("viewer", Map.of("roles", roles)))
			.navUnder("deals", n -> {
				var node = n.add("d" + d.getId(), d.getName(), href + "/summary");
				node.add("summary", labels.text("petstore.deals.tab.summary"), href + "/summary");
				node.add("lines", labels.text("petstore.deals.tab.lines"), href + "/lines");
				node.add("activity", labels.text("petstore.deals.tab.activity"), href + "/activity");
			});
		var writer = isManager(roles) || roles.contains(REP);
		switch (tab) {
			case "lines" -> p.table(linesTable(roles, d.getId(), labels), labels.text("petstore.deals.tab.lines"));
			case "activity" -> p.timeline("deal-activity", labels.text("petstore.deals.tab.activity"),
				ActivityTimeline.def(labels, ActivityTimeline.Scope.DEAL, String.valueOf(d.getId()), href + "/activities/timeline", roles));
			default -> {
				var t = tableSpec("deal").labels(labels, "petstore.deals").rowType("Deal").dataMode(DataMode.CLIENT).dataUrl(href + "/row")
					.columns(
						column("name"),
						column("accountName").labelKey("account"),
						column("contactName").labelKey("contact"),
						column("stage").render(PillRenders.dealStage(labels)),
						column("amount").render(render("decimal").meta("places", 2)),
						column("lineCount").labelKey("lines"),
						column("probability"),
						column("approval").render(PillRenders.lineApproval(labels)),
						column("owner"),
						column("expectedClose").render("date"))
					.ribbon(RibbonItem.refresh());
				if (writer)
					t.rowActions(rowActions(false, labels));
				p.table(t, d.getName());
			}
		}
		return p;
	}
}
