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

import org.apache.juneau.console.views.*;
import org.apache.juneau.console.widgets.*;
import org.apache.juneau.petstore.dto.*;

/**
 * One pill renderer per enum column, so a value has the same colour on every page.
 */
public final class PillRenders {

	/** The {@link #lineApproval()} cell value of a line whose discount awaits a manager. */
	public static final String APPROVAL_PENDING = "PENDING";

	private static final String ACTIVE = "ACTIVE";

	/** The {@link #lineApproval()} cell value of a discounted line a manager has approved. */
	public static final String APPROVAL_APPROVED = "APPROVED";

	/** Pet status: AVAILABLE / PENDING / SOLD. */
	static Render petStatus() {
		return Render.pill()
			.tone("AVAILABLE", StatusTone.SUCCESS)
			.tone(APPROVAL_PENDING, StatusTone.WARNING)
			.tone("SOLD", StatusTone.NEUTRAL);
	}

	/** Pending change state: PENDING / APPLIED / FAILED. */
	static Render changeState() {
		return Render.pill()
			.tone(APPROVAL_PENDING, StatusTone.WARNING)
			.tone("APPLIED", StatusTone.SUCCESS)
			.tone("FAILED", StatusTone.ERROR);
	}

	/** Ops job state: RUNNING / DONE / EXPIRED. */
	static Render jobState() {
		return Render.pill()
			.tone("RUNNING", StatusTone.INFO)
			.tone("DONE", StatusTone.SUCCESS)
			.tone("EXPIRED", StatusTone.NEUTRAL);
	}

	/** Audit action: CREATE / UPDATE / DELETE, plus the change-discard and restock-job actions the store records. */
	static Render auditAction() {
		return Render.pill()
			.tone("CREATE", StatusTone.SUCCESS)
			.tone("UPDATE", StatusTone.INFO)
			.tone("DELETE", StatusTone.ERROR)
			.tone("DISCARD", StatusTone.WARNING)
			.tone("RESTOCK", StatusTone.INFO);
	}

	/** Species: categorical, pinned to collision-free palette slots (values are case-sensitive). */
	static Render species() {
		return Render.pill()
			.categorical()
			.category("DOG", 1)
			.category("CAT", 2)
			.category("BIRD", 4)
			.category("FISH", 6)
			.category("SNAKE", 7)
			.category("RABBIT", 9)
			.category("MOUSE", 10);
	}

	/** Audit entity: categorical, pinned. */
	static Render entity() {
		return Render.pill()
			.categorical()
			.category("Pet", 1)
			.category("Account", 2)
			.category("Contact", 4)
			.category("Deal", 6)
			.category("Activity", 7)
			.category("Change", 9)
			.category("Job", 10);
	}

	/** Deal stage: LEAD / QUALIFIED / PROPOSAL / NEGOTIATION / WON / LOST. */
	static Render dealStage() {
		return Render.pill()
			.tone("LEAD", StatusTone.NEUTRAL)
			.tone("QUALIFIED", StatusTone.INFO)
			.tone("PROPOSAL", StatusTone.INFO)
			.tone("NEGOTIATION", StatusTone.WARNING)
			.tone("WON", StatusTone.SUCCESS)
			.tone("LOST", StatusTone.ERROR);
	}

	/** Contact status: ACTIVE / INACTIVE. */
	static Render contactStatus() {
		return Render.pill()
			.tone(ACTIVE, StatusTone.SUCCESS)
			.tone("INACTIVE", StatusTone.NEUTRAL);
	}

	/** Activity kind: CALL / EMAIL / MEETING / NOTE / TASK / CHANGE. */
	static Render activityKind() {
		return Render.pill()
			.tone("CALL", StatusTone.INFO)
			.tone("EMAIL", StatusTone.INFO)
			.tone("MEETING", StatusTone.SUCCESS)
			.tone("NOTE", StatusTone.NEUTRAL)
			.tone("TASK", StatusTone.WARNING)
			.tone("CHANGE", StatusTone.NEUTRAL);
	}

	/** Account tier: GOLD / SILVER / BRONZE. */
	static Render accountTier() {
		return Render.pill()
			.tone("GOLD", StatusTone.WARNING)
			.tone("SILVER", StatusTone.NEUTRAL)
			.tone("BRONZE", StatusTone.INFO);
	}

	/** Account status: PROSPECT / ACTIVE / DORMANT. */
	static Render accountStatus() {
		return Render.pill()
			.tone("PROSPECT", StatusTone.INFO)
			.tone(ACTIVE, StatusTone.SUCCESS)
			.tone("DORMANT", StatusTone.NEUTRAL);
	}

	/**
	 * Line discount approval: {@link #APPROVAL_PENDING} (warning) or {@link #APPROVAL_APPROVED} (neutral); a blank value
	 * (a line with no discount) renders no chip.
	 *
	 * @return A new renderer.
	 * @see #lineApprovalValue(DealLine)
	 */
	static Render lineApproval() {
		return Render.pill()
			.tone(APPROVAL_PENDING, StatusTone.WARNING)
			.tone(APPROVAL_APPROVED, StatusTone.NEUTRAL);
	}

	/**
	 * The cell value a {@link #lineApproval()} column shows for a line.
	 *
	 * @param line The line.
	 * @return {@link #APPROVAL_PENDING} while the discount awaits approval, {@link #APPROVAL_APPROVED} for any other
	 * 	discounted line, and the empty string for a line with no discount.
	 */
	public static String lineApprovalValue(DealLine line) {
		if (line.isPendingApproval())
			return APPROVAL_PENDING;
		return line.getDiscountPct() > 0 ? APPROVAL_APPROVED : "";
	}


	/**
	 * The petStatus pill with its chip text from a label source.
	 *
	 * @param labels The labels for the request's language, or <jk>null</jk> to show the stored values.
	 * @return A new renderer.
	 */
	static Render petStatus(LabelSource labels) {
		return labelled(petStatus(), labels, "petstore.pill.petStatus.", "AVAILABLE", APPROVAL_PENDING, "SOLD");
	}

	/**
	 * The changeState pill with its chip text from a label source.
	 *
	 * @param labels The labels for the request's language, or <jk>null</jk> to show the stored values.
	 * @return A new renderer.
	 */
	static Render changeState(LabelSource labels) {
		return labelled(changeState(), labels, "petstore.pill.changeState.", APPROVAL_PENDING, "APPLIED", "FAILED");
	}

	/**
	 * The jobState pill with its chip text from a label source.
	 *
	 * @param labels The labels for the request's language, or <jk>null</jk> to show the stored values.
	 * @return A new renderer.
	 */
	static Render jobState(LabelSource labels) {
		return labelled(jobState(), labels, "petstore.pill.jobState.", "RUNNING", "DONE", "EXPIRED");
	}

	/**
	 * The auditAction pill with its chip text from a label source.
	 *
	 * @param labels The labels for the request's language, or <jk>null</jk> to show the stored values.
	 * @return A new renderer.
	 */
	static Render auditAction(LabelSource labels) {
		return labelled(auditAction(), labels, "petstore.pill.auditAction.", "CREATE", "UPDATE", "DELETE", "DISCARD", "RESTOCK");
	}

	/**
	 * The dealStage pill with its chip text from a label source.
	 *
	 * @param labels The labels for the request's language, or <jk>null</jk> to show the stored values.
	 * @return A new renderer.
	 */
	static Render dealStage(LabelSource labels) {
		return labelled(dealStage(), labels, "petstore.deals.stage.", "LEAD", "QUALIFIED", "PROPOSAL", "NEGOTIATION", "WON", "LOST");
	}

	/**
	 * The contactStatus pill with its chip text from a label source.
	 *
	 * @param labels The labels for the request's language, or <jk>null</jk> to show the stored values.
	 * @return A new renderer.
	 */
	static Render contactStatus(LabelSource labels) {
		return labelled(contactStatus(), labels, "petstore.pill.contactStatus.", ACTIVE, "INACTIVE");
	}

	/**
	 * The activityKind pill with its chip text from a label source.
	 *
	 * @param labels The labels for the request's language, or <jk>null</jk> to show the stored values.
	 * @return A new renderer.
	 */
	static Render activityKind(LabelSource labels) {
		return labelled(activityKind(), labels, "petstore.pill.activityKind.", "CALL", "EMAIL", "MEETING", "NOTE", "TASK", "CHANGE");
	}

	/**
	 * The accountTier pill with its chip text from a label source.
	 *
	 * @param labels The labels for the request's language, or <jk>null</jk> to show the stored values.
	 * @return A new renderer.
	 */
	static Render accountTier(LabelSource labels) {
		return labelled(accountTier(), labels, "petstore.pill.accountTier.", "GOLD", "SILVER", "BRONZE");
	}

	/**
	 * The accountStatus pill with its chip text from a label source.
	 *
	 * @param labels The labels for the request's language, or <jk>null</jk> to show the stored values.
	 * @return A new renderer.
	 */
	static Render accountStatus(LabelSource labels) {
		return labelled(accountStatus(), labels, "petstore.pill.accountStatus.", "PROSPECT", ACTIVE, "DORMANT");
	}

	/**
	 * The lineApproval pill with its chip text from a label source.
	 *
	 * @param labels The labels for the request's language, or <jk>null</jk> to show the stored values.
	 * @return A new renderer.
	 */
	static Render lineApproval(LabelSource labels) {
		return labelled(lineApproval(), labels, "petstore.pill.lineApproval.", APPROVAL_PENDING, APPROVAL_APPROVED);
	}

	/** Applies the labels found under {@code keyPrefix}; a null source leaves the chip raw. */
	private static Render labelled(Render r, LabelSource labels, String keyPrefix, String...values) {
		return labels == null ? r : r.labels(labels, keyPrefix, values);
	}

	private PillRenders() {}
}
