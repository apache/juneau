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

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;

import org.apache.juneau.*;
import org.apache.juneau.console.views.*;
import org.apache.juneau.marshall.cp.*;
import org.apache.juneau.marshall.marshaller.*;
import org.apache.juneau.petstore.console.*;
import org.apache.juneau.petstore.dto.*;
import org.apache.juneau.petstore.service.*;
import org.junit.jupiter.api.*;

/**
 * The per-column pill renderers: one definition per enum column, so a value has the same colour on every page.
 */
class PillRenders_Test extends TestBase {

	private static String json(Render r) {
		return Json.of(r);
	}

	@Test void a01_petStatus() {
		assertEquals("{\"id\":\"pill\",\"meta\":{\"tones\":{\"AVAILABLE\":\"success\",\"PENDING\":\"warning\",\"SOLD\":\"neutral\"}}}", json(PillRenders.petStatus()));
	}

	@Test void a04_changeState() {
		assertEquals("{\"id\":\"pill\",\"meta\":{\"tones\":{\"PENDING\":\"warning\",\"APPLIED\":\"success\",\"FAILED\":\"error\"}}}", json(PillRenders.changeState()));
	}

	@Test void a05_jobState() {
		assertEquals("{\"id\":\"pill\",\"meta\":{\"tones\":{\"RUNNING\":\"info\",\"DONE\":\"success\",\"EXPIRED\":\"neutral\"}}}", json(PillRenders.jobState()));
	}

	@Test void a06_auditAction() {
		assertEquals("{\"id\":\"pill\",\"meta\":{\"tones\":{\"CREATE\":\"success\",\"UPDATE\":\"info\",\"DELETE\":\"error\",\"DISCARD\":\"warning\",\"RESTOCK\":\"info\"}}}", json(PillRenders.auditAction()));
	}

	@Test void a07_species_pinsAreDistinctAndOffPaletteFree() {
		var meta = (Map<?,?>)Json.to(json(PillRenders.species()), Map.class).get("meta");
		assertEquals(true, meta.get("categorical"));
		var cats = (Map<?,?>)meta.get("categories");
		assertEquals(7, cats.size());
		assertEquals(7, new HashSet<>(cats.values()).size(), "pinned species slots must be collision-free");
		assertFalse(cats.containsValue(3) || cats.containsValue(5), "slots 3 and 5 are reserved from petstore pins");
	}

	@Test void a08_entity_pinsAreDistinct() {
		var meta = (Map<?,?>)Json.to(json(PillRenders.entity()), Map.class).get("meta");
		var cats = (Map<?,?>)meta.get("categories");
		assertEquals(7, cats.size());
		assertEquals(7, new HashSet<>(cats.values()).size());
		assertFalse(cats.containsValue(3) || cats.containsValue(5));
	}

	private static Map<?,?> tones(Render r) {
		return (Map<?,?>)((Map<?,?>)Json.to(json(r), Map.class).get("meta")).get("tones");
	}

	private static void assertCovers(Enum<?>[] values, Map<?,?> tones) {
		assertEquals(values.length, tones.size());
		for (var v : values)
			assertTrue(tones.containsKey(v.name()), "no tone for " + v.name());
	}

	@Test void b01_dealStage() {
		assertCovers(DealStage.values(), tones(PillRenders.dealStage()));
		assertEquals("success", tones(PillRenders.dealStage()).get("WON"));
		assertEquals("error", tones(PillRenders.dealStage()).get("LOST"));
	}

	@Test void b02_contactStatus() {
		assertCovers(ContactStatus.values(), tones(PillRenders.contactStatus()));
	}

	@Test void b03_activityKind() {
		assertCovers(ActivityKind.values(), tones(PillRenders.activityKind()));
	}

	@Test void b04_accountTier() {
		assertCovers(AccountTier.values(), tones(PillRenders.accountTier()));
	}

	@Test void b05_accountStatus() {
		assertCovers(AccountStatus.values(), tones(PillRenders.accountStatus()));
	}

	@Test void b06_lineApproval() {
		var t = tones(PillRenders.lineApproval());
		assertEquals("warning", t.get(PillRenders.APPROVAL_PENDING));
		assertEquals("neutral", t.get(PillRenders.APPROVAL_APPROVED));
	}

	@Test void b07_lineApprovalValue_pendingApprovedAndNone() {
		var pending = new DealLine().setDiscountPct(30).setDiscountApproved(false);
		var approved = new DealLine().setDiscountPct(5).setDiscountApproved(true);
		var none = new DealLine().setDiscountPct(0);
		assertEquals("PENDING", PillRenders.lineApprovalValue(pending));
		assertEquals("APPROVED", PillRenders.lineApprovalValue(approved));
		assertEquals("", PillRenders.lineApprovalValue(none));
		var atLimit = new DealLine().setDiscountPct(DealRules.DISCOUNT_LIMIT).setDiscountApproved(false);
		var aboveLimit = new DealLine().setDiscountPct(DealRules.DISCOUNT_LIMIT + 0.1).setDiscountApproved(false);
		assertEquals("APPROVED", PillRenders.lineApprovalValue(atLimit), "exactly the limit is not pending");
		assertEquals("PENDING", PillRenders.lineApprovalValue(aboveLimit), "just above the limit is pending");
	}

	private static final Labels EN = Labels.root();
	private static final Labels FR = Labels.of(Messages.of(PetstoreConsoleResource.class).forLocale(Locale.FRENCH));

	private static Map<?,?> labels(Render r) {
		return (Map<?,?>)((Map<?,?>)Json.to(json(r), Map.class).get("meta")).get("labels");
	}

	@Test void c01_dealStage_labelsFollowTheLanguage() {
		assertEquals("Gagn\u00e9e", labels(PillRenders.dealStage(FR)).get("WON"));
		assertEquals("Won", labels(PillRenders.dealStage(EN)).get("WON"));
		assertEquals("success", tones(PillRenders.dealStage(FR)).get("WON"), "tones stay keyed by the stored value");
	}

	@Test void c02_noLabelSource_showsStoredValues() {
		assertNull(((Map<?,?>)Json.to(json(PillRenders.dealStage((LabelSource)null)), Map.class).get("meta")).get("labels"));
		assertNull(((Map<?,?>)Json.to(json(PillRenders.dealStage()), Map.class).get("meta")).get("labels"));
	}

	@Test void c03_everyStatusPillValueHasALabelInBothLanguages() {
		var all = new LinkedHashMap<String,Render[]>();
		all.put("petStatus", new Render[]{PillRenders.petStatus(EN), PillRenders.petStatus(FR)});
		all.put("changeState", new Render[]{PillRenders.changeState(EN), PillRenders.changeState(FR)});
		all.put("jobState", new Render[]{PillRenders.jobState(EN), PillRenders.jobState(FR)});
		all.put("auditAction", new Render[]{PillRenders.auditAction(EN), PillRenders.auditAction(FR)});
		all.put("dealStage", new Render[]{PillRenders.dealStage(EN), PillRenders.dealStage(FR)});
		all.put("contactStatus", new Render[]{PillRenders.contactStatus(EN), PillRenders.contactStatus(FR)});
		all.put("activityKind", new Render[]{PillRenders.activityKind(EN), PillRenders.activityKind(FR)});
		all.put("accountTier", new Render[]{PillRenders.accountTier(EN), PillRenders.accountTier(FR)});
		all.put("accountStatus", new Render[]{PillRenders.accountStatus(EN), PillRenders.accountStatus(FR)});
		all.put("lineApproval", new Render[]{PillRenders.lineApproval(EN), PillRenders.lineApproval(FR)});
		for (var e : all.entrySet())
			for (var r : e.getValue()) {
				var toneKeys = tones(r).keySet();
				assertEquals(toneKeys, labels(r).keySet(), () -> e.getKey() + ": every toned value needs a label");
			}
	}

	@Test void c04_speciesAndEntityStayRaw() {
		assertNull(((Map<?,?>)Json.to(json(PillRenders.species()), Map.class).get("meta")).get("labels"));
		assertNull(((Map<?,?>)Json.to(json(PillRenders.entity()), Map.class).get("meta")).get("labels"));
	}

	private static Set<String> pillKeys(String resource) throws Exception {
		var props = new Properties();
		try (var in = PetstoreConsoleResource.class.getResourceAsStream(resource)) {
			assertNotNull(in, resource);
			props.load(in);
		}
		var keys = new TreeSet<String>();
		for (var k : props.stringPropertyNames())
			if (k.startsWith("petstore.pill.") || k.startsWith("petstore.deals.stage."))
				keys.add(k);
		return keys;
	}

	@Test void d01_pillLabelKeysMatchInBothBundles() throws Exception {
		var en = pillKeys("PetstoreConsoleResource.properties");
		assertFalse(en.isEmpty());
		assertEquals(en, pillKeys("PetstoreConsoleResource_fr.properties"));
	}
}
