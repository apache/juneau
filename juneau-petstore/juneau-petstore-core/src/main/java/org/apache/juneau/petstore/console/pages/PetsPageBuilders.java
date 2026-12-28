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

import static org.apache.juneau.commons.utils.StringUtils.*;
import static org.apache.juneau.console.freemarker.FreemarkerDsl.*;

import java.util.*;

import org.apache.juneau.commons.beanquery.*;
import org.apache.juneau.petstore.dto.*;
import org.apache.juneau.console.freemarker.*;
import org.apache.juneau.console.views.*;
import org.apache.juneau.console.views.RowAction.*;
import org.apache.juneau.console.views.TableSpec.*;
import org.apache.juneau.console.widgets.*;

/**
 * Builder twins of the Pets pages: P2 Pets ({@code pets.ftlh}), its {@code ?mixed} variant, P3 Sold
 * ({@code pets-sold.ftlh}) and P4 one pet ({@code pet.ftlh}).
 *
 * <h2 class='section'>Example:</h2>
 * <p class='bjava'>
 * 	<jk>return</jk> <jsm>twin</jsm>(<jv>req</jv>, PetsPageBuilders.<jsm>pets</jsm>());
 * </p>
 */
@SuppressWarnings({
	"java:S1192" // Page-definition ids and labels repeat as inline literals by design.
})
public final class PetsPageBuilders {

	/**
	 * The edit-pet dialog action, shared by the Pets table row menu and the Store page treemap so the two cannot drift.
	 *
	 * @param onSuccess What the page does after a saved edit; a table merges the row, a chart (which has no row) redraws.
	 * @return The action.
	 */
	static RowAction editPetAction(OnSuccess onSuccess) {
		return rowAction("edit").label("Edit").form("/console/pets/form?id={id}").present(Present.DIALOG)
			.endpoint("/console/pets/{id}").method(Method.PUT).onSuccess(onSuccess);
	}

	private PetsPageBuilders() {}

	/**
	 * P2 Pets.
	 *
	 * @return The page spec.
	 */
	public static PageSpec pets() {
		return pageSpec().tab("pets").toolkit("views", "datatables-buttons", "datatables-export").table(petsTable(), "Pets");
	}

	/**
	 * P2 Pets, half FTL: {@code pets-mixed.ftlh} lays out the page and places this spec's table with
	 * {@code <@card ref="pets"/>}.
	 *
	 * @return The page spec.
	 */
	public static PageSpec petsMixed() {
		return pageSpec().template("pets-mixed.ftlh").table(petsTable(), "Pets");
	}

	/**
	 * The P2 table, shared by {@link #pets()} and {@link #petsMixed()} so the two cannot drift.
	 *
	 * @return A new table spec.
	 */
	static TableSpec petsTable() {
		var selection = selectionDef("id").selectAll(true).scope(SelectionDef.Scope.PERSISTENT).labelField("name")
			.selectableWhen(rowActionEnabledRule("status", Op.NE, "SOLD", "Already sold."));
		return tableSpec("pets").rowType("Pet").dataMode(DataMode.SERVER).dataUrl("/console/pets/query")
			.columnConfig(true)
			.operators(SearchOperatorSet.standard())
			.urlState("ids")
			.defaultOrder("id", Sort.ASC)
			.pollIntervalMs(30_000)
			.pausePollingWhileEditing(true)
			.columns(
				column("id").label("Id").searchType(SearchType.NUMERIC),
				column("name").label("Name").href("/console/pets/{id}/summary").searchType(SearchType.TEXT),
				column("species").label("Species").render(PillRenders.species()).searchType(SearchType.ENUM),
				column("status").label("Status").render(PillRenders.petStatus()).searchType(SearchType.ENUM),
				column("price").label("Price (USD)").render(render("decimal").meta("places", 2)),
				column("tags").label("Tags").defaultVisible(false))
			.rowClass("status", Op.EQ, "SOLD", "is-muted")
			.detail(RowDetails.pet())
			.ribbon(Ribbons.standard().exportButtons("export-copy", "csv")
				.create(RibbonItem.dialog("add-pet").title("+ Add pet").symbol("plus")
					.form("/console/pets/form").endpoint("/console/pets").method(Method.POST).onSuccess(OnSuccess.REDRAW))
				.filter(
					RibbonItem.optionGroup("status",
						RibbonItem.option("available").title("Available").symbol("circle_check").column("status").value("$eq(AVAILABLE)"),
						RibbonItem.option("pending").title("Pending").symbol("hourglass").column("status").value("$eq(PENDING)"))
						.title("Pet status").deselectable(true).defaultOption("available"),
					RibbonItem.optionGroup("species",
						RibbonItem.option("mammals").title("Mammals").symbol("paw_print").column("species").value("$in(DOG,CAT,MOUSE,RABBIT)"),
						RibbonItem.option("others").title("Others").symbol("shapes").column("species").value("$in(BIRD,FISH,SNAKE)"))
						.title("Species").deselectable(true).defaultOption("mammals"))
				.exportOptional("excel", "pdf")
				.build())
			.rowActions(
				editPetAction(OnSuccess.MERGE_ROW),
				rowAction("delete").label("Delete").endpoint("/console/pets/{id}").method(Method.DELETE)
					.confirm("Delete '{name}'?").confirmLabel("Delete").tone(Tone.DANGER).onSuccess(OnSuccess.REDRAW))
			.selection(selection)
			.bulk(bulkMutateDef(WritePermit.forCapability("pets.sell"), selection).actions(
				rowAction("sell").label("Mark sold").endpoint("/console/pets/{id}/sell").method(Method.POST).bulkMode(BulkMode.PER_ROW)
					.confirmTitle("Mark pets sold").confirm("Mark the selected pets sold?").onSuccess(OnSuccess.REDRAW)));
	}

	/**
	 * P3 Sold.
	 *
	 * @return The page spec.
	 */
	public static PageSpec sold() {
		return pageSpec().toolkit("views", "datatables-buttons").table(soldTable(), "Sold pets");
	}

	static TableSpec soldTable() {
		return tableSpec("sold").rowType("Pet").dataMode(DataMode.CLIENT).dataUrl("/console/pets/sold/rows")
				.keyboardGrid(false) // Showcase of the opt-out: plain document tab order, no grid roles.
				.columnConfig(true)
				.detail(RowDetails.soldPet())
				.columns(
					column("id").label("Id").searchType(SearchType.NUMERIC),
					column("name").label("Name").searchType(SearchType.TEXT),
					column("species").label("Species").render(PillRenders.species()).searchType(SearchType.ENUM),
					column("price").label("Price (USD)").render(render("decimal").meta("places", 2)).searchType(SearchType.NUMERIC))
				.ribbon(Ribbons.standard().exportButtons("export-copy", "csv")
					.filter(RibbonItem.optionGroup("species",
						RibbonItem.option("dogs").title("Dogs").symbol("paw_print").column("species").value("$eq(DOG)"),
						RibbonItem.option("cats").title("Cats").symbol("shapes").column("species").value("$eq(CAT)"))
						.title("Species"))
					.build());
	}

	/**
	 * P4 one pet, on one tab.
	 *
	 * @param pet The pet.
	 * @param tab The tab: {@code summary}, {@code photo}, {@code deals} or {@code history}.
	 * @param activeNav The active nav path, {@code pets/p<id>/<tab>} or {@code pets/p<id>/deals/d<dealId>}.
	 * @param deal The selected deal on the deals tab, or <jk>null</jk>.
	 * @param roles The viewer's roles.
	 * @param apiCsrf The API's CSRF token for the photo upload form, or <jk>null</jk> to render the form without one.
	 * @return The page spec.
	 */
	public static PageSpec pet(Pet pet, String tab, String activeNav, Deal deal, List<String> roles, String apiCsrf) {
		var id = pet.getId();
		var href = "/console/pets/" + id;
		var p = pageSpec().tab(activeNav).toolkit("views").title(pet.getName())
			.facts(Map.of("viewer", Map.of("roles", roles)))
			.navUnder("pets", n -> {
				var node = n.add("p" + id, pet.getName(), href + "/summary");
				node.add("summary", "Summary", href + "/summary");
				node.add("photo", "Photo", href + "/photo");
				var deals = node.add("deals", "Deals", href + "/deals");
				if (deal != null)
					deals.add("d" + deal.getId(), deal.getName(), href + "/deals/" + deal.getId());
				node.add("history", "History", href + "/history");
			});
		var name = escapeHtml(pet.getName());
		switch (tab) {
			case "summary" -> p.table(tableSpec("pet").rowType("Pet").dataMode(DataMode.CLIENT).dataUrl(href + "/row")
				.columns(
					column("id").label("Id"),
					column("name").label("Name").render(render("edit").meta("action", "rename").meta("column", "name").meta("input", "text")),
					column("species").label("Species").render(PillRenders.species()),
					column("status").label("Status").render(PillRenders.petStatus()),
					column("price").label("Price (USD)").render(render("edit").meta("action", "reprice").meta("column", "price").meta("input", "number")),
					column("stock").label("In stock"))
				.rowActions(
					stage("rename", "Rename"),
					stage("reprice", "Reprice"),
					rowAction("sell").label("Mark sold").endpoint("/console/pets/{id}/sell").method(Method.POST).onSuccess(OnSuccess.REDRAW)
						.confirm("Mark '{name}' sold?").visibleWhen(VisibilityRule.when("status").ne("SOLD")))
				.ribbon(RibbonItem.refresh()), pet.getName());
			case "photo" -> {
				p.html("photo", "Photo", """
					<figure class="jc-figure">
					<object data="/petstore/pets/%1$s/photo" type="image/png" aria-label="Photo of %2$s"><p>No photo uploaded for %2$s yet.</p></object>
					<figcaption>Served by <code>PetPhotoSerializer</code> from <code>GET /petstore/pets/%1$s/photo</code>.</figcaption>
					</figure>""".formatted(id, name));
				if (roles.contains("admin")) {
					var csrf = apiCsrf == null ? "" : " data-petstore-csrf=\"%s\"".formatted(escapeHtml(apiCsrf));
					p.html("photo-upload", "Upload photo", """
						<form class="jc-form" data-petstore-upload="/petstore/pets/%s/photo"%s>
						<input type="file" name="photo" accept="image/png,image/jpeg" aria-label="Photo file">
						<button type="submit" class="jc-button">Upload</button>
						</form>""".formatted(id, csrf));
				}
			}
			case "deals" -> {
				p.table(tableSpec("pet-deals").rowType("Deal").dataMode(DataMode.CLIENT).dataUrl(href + "/deals/rows")
					.columns(
						column("name").label("Deal").href(href + "/deals/{id}"),
						column("stage").label("Stage").render(PillRenders.dealStage()),
						column("amount").label("Amount (USD)").render(render("decimal").meta("places", 2)),
						column("owner").label("Owner")), "Deals");
				if (deal != null)
					p.html("deal", deal.getName(),
						"<dl class=\"jc-details\"><dt>Stage</dt><dd>%s</dd><dt>Amount (USD)</dt><dd>%s</dd><dt>Owner</dt><dd>%s</dd><dt>Pet</dt><dd>%s</dd></dl>"
							.formatted(deal.getStage(), "%.2f".formatted(deal.getAmount()), escapeHtml(deal.getOwner() == null ? "" : deal.getOwner()), name));
			}
			default -> p.table(tableSpec("history").rowType("AuditEntry").dataMode(DataMode.CLIENT).dataUrl(href + "/history/rows")
				.defaultOrder("at", Sort.DESC)
				.detail(RowDetails.history())
				.columns(
					column("id").label("Id").defaultVisible(false),
					column("at").label("When").render("timestamp"),
					column("actor").label("Actor"),
					column("action").label("Action").render(PillRenders.auditAction()),
					column("detail").label("Detail")), "History");
		}
		return p;
	}

	// The pencil edit cell commits it; present=inline keeps it out of the row menu.
	private static RowAction stage(String id, String label) {
		return rowAction(id).label(label).endpoint("/console/pets/{id}/stage").method(Method.POST).noConfirm()
			.present(Present.INLINE)
			.visibleWhen(VisibilityRule.when("status").ne("SOLD"));
	}
}
