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
/*
 * board-model.cjs - always-on Node harness for the pure board functions: the model (lanes, swimlanes, cells), the
 * group request, the "show more" filters, local grouping, drop planning and the count/total adjustment.  Every
 * assertion lives in the Java test.
 *
 *   Usage: node board-model.cjs <juneau-renders.js> <juneau-views.js>
 */
'use strict';

const path = require('node:path');
const { loadViews } = require(path.join(__dirname, 'views-dom-shim.cjs'));

const rendersJsPath = process.argv[2];
const viewsJsPath = process.argv[3];
if (!rendersJsPath || !viewsJsPath) {
	console.error('usage: node board-model.cjs <juneau-renders.js> <juneau-views.js>');
	process.exit(2);
}

const I = loadViews(rendersJsPath, viewsJsPath).NS.init;

function plain(model) {
	const cells = {};
	model.cells.forEach(function (c, k) { cells[k.replace('\u0000', '|').replace('\u0001', '~')] = c; });
	return { lanes: model.lanes, swimlanes: model.swimlanes, cells: cells, partial: model.partial, totalsStale: !!model.totalsStale };
}

function g(lane, swim, count, qty, rows) {
	const key = swim === undefined ? [lane] : [lane, swim];
	return { key: key, count: count, aggregates: qty === undefined ? undefined : { amount: qty }, rows: rows || [], rowsTruncated: false };
}

const base = { lane: 'stage', lanes: ['LEAD', 'WON', 'LOST'], laneLimit: 50, lockedLanes: ['WON'], swimlaneLimit: 12, swimlaneOrder: 'countDesc', swimlaneCollapsed: false,
	move: { id: 'move', method: 'PUT', endpoint: '/x' }, moveConfirm: { LOST: { id: 'lose', method: 'PUT', endpoint: '/y' } } };
const sw = { ...base, swimlanes: 'owner', swimlaneMove: { id: 'reassign', method: 'PUT', endpoint: '/z' } };

const out = {};

out.laneOrderAndOther = plain(I.boardModel(base, [g('LOST', undefined, 1), g('LEAD', undefined, 2), g('ZZZ', undefined, 4), g(null, undefined, 1)]));

const swimGroups = [g('LEAD', 'a', 1), g('LEAD', 'b', 5), g('LEAD', 'c', 3), g('LEAD', null, 2)];
out.swimCountDesc = plain(I.boardModel(sw, swimGroups)).swimlanes.map(function (r) { return r.label; });
out.swimKeyAsc = plain(I.boardModel({ ...sw, swimlaneOrder: 'keyAsc' }, swimGroups)).swimlanes.map(function (r) { return r.label; });
out.swimDeclared = plain(I.boardModel({ ...sw, swimlaneOrder: 'declared', swimlaneValues: ['c', 'zed'] }, swimGroups)).swimlanes.map(function (r) { return r.label + ':' + r.count; });

const many = [];
for (let i = 0; i < 5; i++) many.push(g('LEAD', 's' + i, 10 - i, undefined, [{ id: i }]));
const folded = plain(I.boardModel({ ...sw, swimlaneLimit: 3 }, many));
out.foldPastLimit = { swimlanes: folded.swimlanes, cellKeys: Object.keys(folded.cells).sort((a, b) => a.localeCompare(b)), laneCount: folded.lanes[0].count };

out.unassigned = plain(I.boardModel(sw, [g('LEAD', null, 2)])).swimlanes[0];

const agg = { ...base, laneAggregate: { fn: 'sum', column: 'amount' } };
out.totalsFromAggregates = plain(I.boardModel(agg, [g('LEAD', undefined, 2, 150.5), g('WON', undefined, 1, 10)])).lanes.map(function (l) { return l.id + ':' + l.count + ':' + l.total; });
out.totalsWithoutAggregate = plain(I.boardModel(base, [g('LEAD', undefined, 2)])).lanes.map(function (l) { return l.id + ':' + l.total; });

out.emptyBoard = plain(I.boardModel(base, [])).lanes.map(function (l) { return l.id + ':' + l.count; });
out.partialFlag = [I.boardModel(base, [], { truncated: true }).partial, I.boardModel(base, [], { overflow: true }).partial, I.boardModel(base, [], { partial: true }).partial, I.boardModel(base, [], { truncated: false, overflow: false, partial: false }).partial];

const rows = [
	{ id: 1, stage: 'LEAD', owner: 'a', amount: 10 }, { id: 2, stage: 'LEAD', owner: 'a', amount: 5 },
	{ id: 3, stage: 'WON', owner: null, amount: 7 }, { id: 4, stage: 'LEAD', owner: 'b', amount: 1 }];
const localDef = { ...sw, laneAggregate: { fn: 'sum', column: 'amount' }, laneLimit: 1 };
out.localGroups = I.boardLocalGroups(localDef, rows);
out.localGroupsModel = plain(I.boardModel(localDef, I.boardLocalGroups(localDef, rows)));

out.groupRequest = I.boardGroupRequest({ ...agg, swimlanes: 'owner', swimlaneValues: ['a'], laneLimit: 25 }, { offset: 25 });
out.groupRequestFlat = I.boardGroupRequest(base, null);
out.cellFilter = I.boardCellFilter(sw, 'LEAD', null);
out.cellFilterFlat = I.boardCellFilter(base, 'LEAD');

const open = function () { return { ok: true }; };
const deny = function (a) { return a.id === 'lose' ? { ok: false, reason: 'Needs approval' } : { ok: true }; };
const cell = function (lane, swimlane, other) { return { lane: lane, swimlane: swimlane, other: other }; };
out.lockedFrom = I.dropPlan(base, {}, cell('WON'), cell('LEAD'), open);
out.lockedTo = I.dropPlan(base, {}, cell('LEAD'), cell('WON'), open);
out.fromOther = I.dropPlan(base, {}, cell(null), cell('LEAD'), open);
out.disabledWithReason = I.dropPlan(base, {}, cell('LEAD'), cell('LOST'), deny);
out.swimMoveMissing = I.dropPlan({ ...sw, swimlaneMove: null }, {}, cell('LEAD', 'a'), cell('LEAD', 'b'), open);
out.sameCell = I.dropPlan(sw, {}, cell('LEAD', 'a'), cell('LEAD', 'a'), open);
const two = I.dropPlan(sw, {}, cell('LEAD', 'a'), cell('LOST', 'b'), open);
out.twoStep = { ok: two.ok, kinds: two.steps.map(function (s) { return s.kind + ':' + s.action.id; }), ctx: two.steps.map(function (s) { return s.context; }) };
const plainMove = I.dropPlan(base, {}, cell('LEAD'), cell('WON'.toLowerCase()), open);
out.confirmChosen = { ok: plainMove.ok, action: plainMove.steps[0].action.id, confirm: plainMove.steps[0].confirm };
const toLost = I.dropPlan(base, {}, cell('LEAD'), cell('LOST'), open);
out.confirmChosenLost = { action: toLost.steps[0].action.id, confirm: toLost.steps[0].confirm };
out.swimToUnassigned = I.dropPlan(sw, {}, cell('LEAD', 'a'), cell('LEAD', null), open);

const m = I.boardModel(agg, [g('LEAD', undefined, 2, 150, [{ id: 1, amount: 100 }, { id: 2, amount: 50 }]), g('LOST', undefined, 1, 5, [{ id: 3, amount: 5 }])]);
out.cellOf = [I.boardCellOf(m, 'id', 2), I.boardCellOf(m, 'id', 3), I.boardCellOf(m, 'id', 99)];
I.boardAdjust(m, agg, cell('LEAD'), cell('LOST'), 50);
out.adjusted = plain(m).lanes.map(function (l) { return l.id + ':' + l.count + ':' + l.total; });
out.adjustedCells = Object.keys(plain(m).cells).map(function (k) { const c = plain(m).cells[k]; return k + ':' + c.count + ':' + c.total; }).sort((a, b) => a.localeCompare(b));
const avg = I.boardModel({ ...base, laneAggregate: { fn: 'avg', column: 'amount' } }, [g('LEAD', undefined, 2, 10), g('LOST', undefined, 1, 4)]);
I.boardAdjust(avg, { ...base, laneAggregate: { fn: 'avg', column: 'amount' } }, cell('LEAD'), cell('LOST'), 1);
out.adjustAvgStale = avg.totalsStale === true;

process.stdout.write(JSON.stringify(out));
