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

import static org.apache.juneau.petstore.auth.PetstoreRoles.*;
import static org.apache.juneau.commons.utils.Shorts.*;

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
		return PageSpec.create().tab("deals").toolkit("views", "datatables-buttons", "datatables-export")
			.facts(Map.of("viewer", ViewerFacts.of(roles, user)))
			.topic(TopicDecl.of(ROWS_TOPIC).retain(false).publisher(Publisher.SERVER))
			.bridge(BridgeDecl.sse("deals-feed", "servlet:/juneau-bus/session").downstream(ROWS_TOPIC))
			.table(dealsTable(roles, user, labels), c -> c.title(labels.text("petstore.deals.title")).subscribes(Subscription.to(ROWS_TOPIC).as("rows")));
	}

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
		var t = TableSpec.create("deals").rowType("Deal").dataMode(DataMode.SERVER).dataUrl("/console/deals/query").rowIdField("id")
			.exportUrl("/console/deals/export").exportAsyncAbove(EXPORT_ASYNC_ABOVE).urlState("day", "window")
			.columnConfig(Map.of("tabs", List.of("columns", "sort")))
			.operators(SearchOperatorSet.standard())
			.groupBy("stage")
			.defaultOrder("expectedClose", Sort.ASC)
			.filterPreset(FilterPreset.create("open").label(labels.text("petstore.deals.preset.open")).filter("stage", "$in(LEAD,QUALIFIED,PROPOSAL,NEGOTIATION)").sort("expectedClose", Sort.ASC))
			.filterPreset(FilterPreset.create("closing-this-month").label(labels.text("petstore.deals.preset.closing")).filter("expectedClose", closingThisMonth()).sort("expectedClose", Sort.ASC))
			.filterPreset(FilterPreset.create("negotiation").label(labels.text("petstore.deals.preset.negotiation")).filter("stage", "$eq(NEGOTIATION)").sort("expectedClose", Sort.ASC))
			.filterPreset(FilterPreset.create("won").label(labels.text("petstore.deals.preset.won")).filter("stage", "$eq(WON)").sort("expectedClose", Sort.DESC))
			.filterPreset(FilterPreset.create("lost").label(labels.text("petstore.deals.preset.lost")).filter("stage", "$eq(LOST)").sort("expectedClose", Sort.DESC));
		if (user != null && ! user.isBlank())
			t.filterPreset(FilterPreset.create("mine").label(labels.text("petstore.deals.preset.mine")).filter("owner", "$eq($me)").filter("stage", "$in(LEAD,QUALIFIED,PROPOSAL,NEGOTIATION)").sort("expectedClose", Sort.ASC));
		if (manager)
			t.filterPreset(FilterPreset.create("needs-approval").label(labels.text("petstore.deals.preset.needsApproval")).filter("pendingApprovals", "$gt(0)").sort("expectedClose", Sort.ASC));
		var owner = Column.create("owner").label(labels.text("petstore.deals.col.owner")).searchType(SearchType.TEXT);
		if (canReassign(roles))
			owner.render(Render.editSelect("edit-owner", "owner").options(PetstoreSeed.OWNERS.toArray(String[]::new)));
		t.defaultFilter("open")
			.detail(RowDetails.deal(roles, labels))
			.columns(
				Column.create("id").label(labels.text("petstore.deals.col.id")).searchType(SearchType.NUMERIC).defaultVisible(false),
				Column.create("name").label(labels.text("petstore.deals.col.name")).href("/console/deals/{id}/summary").searchType(SearchType.TEXT),
				Column.create("accountName").label(labels.text("petstore.deals.col.account")).searchType(SearchType.TEXT),
				Column.create("contactName").label(labels.text("petstore.deals.col.contact")).searchType(SearchType.TEXT),
				Column.create("stage").label(labels.text("petstore.deals.col.stage")).render(stageRender(roles)).searchType(SearchType.ENUM).groupable(true),
				Column.create("amount").label(labels.text("petstore.deals.col.amount")).render(Render.of("decimal").meta("places", 2)).searchType(SearchType.NUMERIC)
					.aggregate(Aggregate.SUM).aggregateFormat("currency:USD"),
				Column.create("lineCount").label(labels.text("petstore.deals.col.lines")).searchType(SearchType.NUMERIC),
				Column.create("probability").label(labels.text("petstore.deals.col.probability")).searchType(SearchType.NUMERIC),
				Column.create("approval").label(labels.text("petstore.deals.col.approval")).render(PillRenders.lineApproval()).searchType(SearchType.TEXT),
				Column.create("pendingApprovals").label(labels.text("petstore.deals.col.pendingApprovals")).searchType(SearchType.NUMERIC).defaultVisible(false),
				owner,
				Column.create("expectedClose").label(labels.text("petstore.deals.col.expectedClose")).render("date").searchType(SearchType.TIMESTAMP),
				Column.create("priority").label(labels.text("petstore.deals.col.priority")).searchType(SearchType.BOOLEAN))
			.ribbon(ribbon.export().copy().build());
		if (writer)
			t.rowActions(rowActions(manager, labels));
		if (manager) {
			var selection = SelectionDef.create("id").selectAll(true).scope(SelectionDef.Scope.PERSISTENT).labelField("name");
			t.selection(selection)
				.bulk(BulkMutateDef.create(WritePermit.forCapability("deals.reassign"), selection).actions(
					RowAction.create("reassign").label(labels.text("petstore.deals.action.reassign")).endpoint("/console/deals/bulk/owner").method(Method.POST)
						.bulkMode(BulkMode.AGGREGATE).form("/console/deals/bulk/owner-form"),
					RowAction.create("move-stage").label(labels.text("petstore.deals.action.moveStage")).endpoint("/console/deals/bulk/stage").method(Method.POST)
						.bulkMode(BulkMode.AGGREGATE).form("/console/deals/bulk/stage-form")));
		}
		return t;
	}

	/** The stage cell: a select edit for a writer (the open stages the row offers), the status pill for everyone else. */
	private static Render stageRender(List<String> roles) {
		return isManager(roles) || roles.contains(REP) ? Render.editSelect("edit-stage", "stage").optionsField("stageOptions") : PillRenders.dealStage();
	}

	/** The "Closing this month" filter: the clock's month, both ends included. */
	private static String closingThisMonth() {
		var month = YearMonth.from(PetstoreSeed.now().atOffset(ZoneOffset.UTC));
		return f("$between(%s,%s)", month.atDay(1), month.atEndOfMonth());
	}

	private static RowAction[] rowActions(boolean manager, Labels labels) {
		var edit = RowAction.create("edit").label(labels.text("petstore.deals.action.edit")).form("/console/deals/{id}/edit-form").present(Present.DIALOG)
			.endpoint("/console/deals/{id}").method(Method.PUT).onSuccess(OnSuccess.MERGE_ROW)
			.visibleWhen(VisibilityRule.when("canEdit").eq(true));
		var editStage = RowAction.create("edit-stage").label(labels.text("petstore.deals.action.stage")).endpoint("/console/deals/{id}/stage").method(Method.PUT).noConfirm()
			.present(Present.INLINE).onSuccess(OnSuccess.MERGE_ROW).visibleWhen(VisibilityRule.when("canChangeStage").eq(true));
		var editOwner = RowAction.create("edit-owner").label(labels.text("petstore.deals.action.reassign")).endpoint("/console/deals/{id}/owner").method(Method.PUT).noConfirm()
			.present(Present.INLINE).onSuccess(OnSuccess.MERGE_ROW).visibleWhen(VisibilityRule.when("canReassign").eq(true));
		var stage = RowAction.create("stage").label(labels.text("petstore.deals.action.stage")).form("/console/deals/{id}/stage-form").present(Present.DIALOG)
			.endpoint("/console/deals/{id}/stage").method(Method.PUT).onSuccess(OnSuccess.REDRAW)
			.visibleWhen(VisibilityRule.when("canChangeStage").eq(true));
		if (! manager)
			return new RowAction[] {edit, stage, editStage};
		var delete = RowAction.create("delete").label(labels.text("petstore.deals.action.delete")).endpoint("/console/deals/{id}").method(Method.DELETE)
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
		Render quantity = Render.of("decimal").meta("places", 0);
		Render price = Render.of("decimal").meta("places", 2);
		Render discount = Render.of("decimal").meta("places", 2);
		if (writer) {
			quantity = Render.of("edit").meta("action", "edit-quantity").meta("column", "quantity").meta("input", "number");
			price = Render.of("edit").meta("action", "edit-price").meta("column", "unitPrice").meta("input", "number");
			discount = Render.of("edit").meta("action", "edit-discount").meta("column", "discountPct").meta("input", "number");
		}
		var t = TableSpec.create("deal-lines").rowType("DealLine").dataMode(DataMode.CLIENT).dataUrl(dataUrl).rowIdField("id")
			.columns(
				Column.create("id").label(labels.text("petstore.lines.col.id")).searchType(SearchType.NUMERIC).defaultVisible(false),
				Column.create("petName").label(labels.text("petstore.lines.col.pet")).href("/console/pets/{petId}/summary").searchType(SearchType.TEXT),
				Column.create("species").label(labels.text("petstore.lines.col.species")).render(PillRenders.species()).searchType(SearchType.ENUM),
				Column.create("quantity").label(labels.text("petstore.lines.col.quantity")).render(quantity).searchType(SearchType.NUMERIC),
				Column.create("unitPrice").label(labels.text("petstore.lines.col.unitPrice")).render(price).searchType(SearchType.NUMERIC),
				Column.create("discountPct").label(labels.text("petstore.lines.col.discount")).render(discount).searchType(SearchType.NUMERIC),
				Column.create("approval").label(labels.text("petstore.lines.col.approval")).render(PillRenders.lineApproval()).searchType(SearchType.TEXT),
				Column.create("lineTotal").label(labels.text("petstore.lines.col.total")).render(Render.of("decimal").meta("places", 2)).searchType(SearchType.NUMERIC)
					.aggregate(Aggregate.SUM).aggregateFormat("currency:USD"));
		if (! writer)
			return t;
		var actions = new ArrayList<RowAction>();
		actions.add(inlineLineEdit("edit-quantity", labels));
		actions.add(inlineLineEdit("edit-price", labels));
		actions.add(inlineLineEdit("edit-discount", labels));
		if (manager)
			actions.add(RowAction.create("approve").label(labels.text("petstore.lines.action.approve")).endpoint("/console/deals/{dealId}/lines/{id}/approve").method(Method.PUT)
				.confirm(labels.text("petstore.lines.action.approveConfirm")).confirmLabel(labels.text("petstore.lines.action.confirmApprove")).onSuccess(OnSuccess.REFRESH_DETAIL)
				.visibleWhen(VisibilityRule.when("canApprove").eq(true)));
		actions.add(RowAction.create("remove").label(labels.text("petstore.lines.action.remove")).endpoint("/console/deals/{dealId}/lines/{id}").method(Method.DELETE)
			.confirm(labels.text("petstore.lines.action.removeConfirm")).confirmLabel(labels.text("petstore.lines.action.confirmRemove")).tone(Tone.DANGER).onSuccess(OnSuccess.REFRESH_DETAIL)
			.visibleWhen(VisibilityRule.when("canEdit").eq(true)));
		if (dealId == null)
			actions.add(RowAction.create("add-line").label(labels.text("petstore.lines.action.addAnother")).form("/console/deals/{dealId}/lines/add-form").present(Present.DIALOG)
				.endpoint("/console/deals/{dealId}/lines").method(Method.POST).onSuccess(OnSuccess.REFRESH_DETAIL)
				.visibleWhen(VisibilityRule.when("canEdit").eq(true)));
		else
			t.ribbon(RibbonItem.refresh(), RibbonItem.dialog("add-line").title(labels.text("petstore.lines.add")).symbol("plus")
				.form("/console/deals/" + dealId + "/lines/add-form").endpoint("/console/deals/" + dealId + "/lines").method(Method.POST).onSuccess(OnSuccess.REFRESH_DETAIL));
		return t.rowActions(actions);
	}

	private static RowAction inlineLineEdit(String id, Labels labels) {
		return RowAction.create(id).label(labels.text("petstore.lines.action.edit")).endpoint("/console/deals/{dealId}/lines/{id}").method(Method.PUT).noConfirm().present(Present.INLINE)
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
		var p = PageSpec.create().tab(nav).toolkit("views").title(d.getName())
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
			case "activity" -> p.table(RowDetails.activityView("deal-activity", href + "/activities/rows", labels), labels.text("petstore.deals.tab.activity"));
			default -> {
				var t = TableSpec.create("deal").rowType("Deal").dataMode(DataMode.CLIENT).dataUrl(href + "/row")
					.columns(
						Column.create("name").label(labels.text("petstore.deals.col.name")),
						Column.create("accountName").label(labels.text("petstore.deals.col.account")),
						Column.create("contactName").label(labels.text("petstore.deals.col.contact")),
						Column.create("stage").label(labels.text("petstore.deals.col.stage")).render(PillRenders.dealStage()),
						Column.create("amount").label(labels.text("petstore.deals.col.amount")).render(Render.of("decimal").meta("places", 2)),
						Column.create("lineCount").label(labels.text("petstore.deals.col.lines")),
						Column.create("probability").label(labels.text("petstore.deals.col.probability")),
						Column.create("approval").label(labels.text("petstore.deals.col.approval")).render(PillRenders.lineApproval()),
						Column.create("owner").label(labels.text("petstore.deals.col.owner")),
						Column.create("expectedClose").label(labels.text("petstore.deals.col.expectedClose")).render("date"))
					.ribbon(RibbonItem.refresh());
				if (writer)
					t.rowActions(rowActions(false, labels));
				p.table(t, d.getName());
			}
		}
		return p;
	}
}
