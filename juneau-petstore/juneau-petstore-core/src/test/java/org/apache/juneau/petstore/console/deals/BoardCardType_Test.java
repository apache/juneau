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

import static org.apache.juneau.bct.BctAssertions.*;
import static org.junit.jupiter.api.Assertions.*;

import java.util.*;

import org.apache.juneau.*;
import org.apache.juneau.console.*;
import org.junit.jupiter.api.*;

/**
 * The server half of the board card: body validation and fragment shaping.
 */
class BoardCardType_Test extends TestBase {

	private static final BoardCardType H = new BoardCardType();

	private static CardSource board(String body) {
		return CardSource.create(BoardCardType.TYPE, "board").body(body).build();
	}

	/** The good body, with each of the given keys replaced (a null value removes the key). */
	private static String with(String... keyValues) {
		var parts = new LinkedHashMap<String,String>();
		parts.put("lane", "'stage'");
		parts.put("lanes", "['LEAD','WON']");
		parts.put("dataUrl", "'/data'");
		parts.put("card", "{title:'name'}");
		parts.put("move", "{endpoint:'/{id}/stage', body:{stage:'{lane}'}}");
		for (var i = 0; i < keyValues.length; i += 2) {
			if (keyValues[i + 1] == null)
				parts.remove(keyValues[i]);
			else
				parts.put(keyValues[i], keyValues[i + 1]);
		}
		var sb = new StringJoiner(", ", "{", "}");
		parts.forEach((k, v) -> sb.add(k + ":" + v));
		return sb.toString();
	}

	private static String rejected(String body) {
		var source = board(body);
		return assertThrows(IllegalArgumentException.class, () -> H.toFragment(source)).getMessage();
	}

	//-----------------------------------------------------------------------------------------------------------------
	// a - shape
	//-----------------------------------------------------------------------------------------------------------------

	@Test void a01_type() {
		assertString("board", H.type());
	}

	@Test void a02_opsAndRoles() {
		assertList(new TreeSet<>(H.acceptedOps()), "refresh", "set-swimlane");
		assertList(H.acceptedRoles(), "refresh");
	}

	@Test void a03_fragmentFillsDefaults() {
		assertBean(H.toFragment(board(with())), "board{lane,lanes,laneLimit,swimlaneLimit,swimlaneCollapsed,dataUrl,move{method}}",
			"{stage,[LEAD,WON],50,12,false,/data,{PUT}}");
	}

	@Test void a04_fragmentIsOnlyTheBoardKey() {
		assertList(H.toFragment(board(with())).keySet(), "board");
	}

	@Test void a05_optionsPassThrough() {
		var f = H.toFragment(board(with("swimlane", "'owner'", "laneLimit", "5", "swimlaneLimit", "3", "laneAggregate", "{fn:'sum',field:'amount'}", "bodyWrap", "'fields'",
			"swimlaneMove", "{endpoint:'/{id}/owner', body:{owner:'{swimlane}'}}")));
		assertBean(f, "board{swimlane,laneLimit,swimlaneLimit,laneAggregate{fn,field},bodyWrap,swimlaneMove{endpoint}}",
			"{owner,5,3,{SUM,amount},fields,{/{id}/owner}}");
	}

	@Test void a06_noSwimlaneByDefault() {
		assertNull(H.toFragment(board(with())).getMap("board").get("swimlane"));
	}

	//-----------------------------------------------------------------------------------------------------------------
	// b - validation
	//-----------------------------------------------------------------------------------------------------------------

	@Test void b01_missingLane() {
		assertString("<@card id='board'> type='board' requires 'lane'.", rejected(with("lane", null)));
	}

	@Test void b02_missingLanes() {
		assertString("<@card id='board'> type='board' requires 'lanes'.", rejected(with("lanes", null)));
	}

	@Test void b03_emptyLanes() {
		assertString("<@card id='board'> lanes '[]' must be a non-empty list.", rejected(with("lanes", "[]")));
	}

	@Test void b04_duplicateLane() {
		assertString("<@card id='board'> lanes entry 'LEAD' is listed twice.", rejected(with("lanes", "['LEAD','LEAD']")));
	}

	@Test void b05_blankLane() {
		assertString("<@card id='board'> lanes entry ' ' must be a non-empty string.", rejected(with("lanes", "['LEAD',' ']")));
	}

	@Test void b06_missingDataUrl() {
		assertString("<@card id='board'> type='board' requires 'dataUrl'.", rejected(with("dataUrl", null)));
	}

	@Test void b07_missingCard() {
		assertString("<@card id='board'> type='board' requires 'card' (an object with at least 'title').", rejected(with("card", null)));
	}

	@Test void b08_cardWithoutTitle() {
		assertString("<@card id='board'> card.title 'null' must be a field name.", rejected(with("card", "{subtitle:'x'}")));
	}

	@Test void b09_missingMove() {
		assertString("<@card id='board'> type='board' requires 'move'.", rejected(with("move", null)));
	}

	@Test void b10_moveWithoutLaneToken() {
		assertString("<@card id='board'> move.body must carry the {lane} token in one of its values.",
			rejected(with("move", "{endpoint:'/{id}/stage', body:{stage:'x'}}")));
	}

	@Test void b11_moveWithoutEndpoint() {
		assertString("<@card id='board'> move.endpoint 'null' must be a URL.", rejected(with("move", "{body:{stage:'{lane}'}}")));
	}

	@Test void b12_swimlaneMoveWithoutToken() {
		assertString("<@card id='board'> swimlaneMove.body must carry the {swimlane} token in one of its values.",
			rejected(with("swimlaneMove", "{endpoint:'/{id}/owner', body:{owner:'x'}}")));
	}

	@Test void b13_badAggregateFunction() {
		assertString("<@card id='board'> laneAggregate.fn 'AVG' must be one of: 'COUNT, SUM'.", rejected(with("laneAggregate", "{fn:'AVG'}")));
	}

	@Test void b14_sumNeedsField() {
		assertString("<@card id='board'> laneAggregate.fn 'SUM' requires 'field'.", rejected(with("laneAggregate", "{fn:'SUM'}")));
	}

	@Test void b15_badLimit() {
		assertString("<@card id='board'> laneLimit '0' must be a whole number of at least 1.", rejected(with("laneLimit", "0")));
		assertString("<@card id='board'> swimlaneLimit '1.5' must be a whole number of at least 1.", rejected(with("swimlaneLimit", "1.5")));
	}

	@Test void b16_blankSwimlane() {
		assertString("<@card id='board'> swimlane ' ' must be a field name.", rejected(with("swimlane", "' '")));
	}

	@Test void b17_markupBodyIsRejected() {
		assertContains("requires a JSON5 object body", rejected("<p>board</p>"));
	}
}
