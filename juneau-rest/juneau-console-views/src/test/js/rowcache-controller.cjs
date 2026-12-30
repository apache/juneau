/*
 * Licensed to the Apache Software Foundation (ASF) under one or more
 * contributor license agreements.  See the NOTICE file distributed with
 * this work for additional information regarding copyright ownership.
 * The ASF licenses this file to You under the Apache License, Version 2.0
 * (the "License"); you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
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
 * rowcache-controller.cjs - always-on Node scenarios for the juneau-rowcache.js controller and store.
 *
 * Drives createController() against a scripted fake of the head / snapshot / since endpoints and an in-memory store
 * backend, and prints one pass/fail flag per scenario: cold load, warm start, catch-up, too-old and epoch reloads,
 * scope isolation, sign-out clearing, size caps, expiry, per-request fallback, offline sync, live application and
 * refresh.  RowCache_Controller_Test asserts every flag.
 *
 *   Usage:  node rowcache-controller.cjs <juneau-search.js> <juneau-rowcache.js>
 */
'use strict';

const fs = require('node:fs');
const vm = require('node:vm');

const [searchPath, rowcachePath] = process.argv.slice(2);
if (!searchPath || !rowcachePath) {
	console.error('usage: node rowcache-controller.cjs <juneau-search.js> <juneau-rowcache.js>');
	process.exit(2);
}

const context = vm.createContext({ window: {} });
for (const [path, name] of [[searchPath, 'juneau-search.js'], [rowcachePath, 'juneau-rowcache.js']])
	vm.runInContext(fs.readFileSync(path, 'utf8'), context, { filename: name }); // NOSONAR javascript:S1523 -- harness evaluates the module's own bundled script, a fixed local file
const RC = context.window.JuneauViews.rowCache;

const COLUMNS = [{ key: 'id', type: 'id' }, { key: 'name', type: 'text' }, { key: 'qty', type: 'numeric' }];
const row = (id, name, qty) => ({ id, name, qty });

/** A scripted server: counts calls and lets a scenario change what the three endpoints answer. */
function fakeServer(initial) {
	const s = {
		rows: [row('a', 'alpha', 1), row('b', 'bravo', 2), row('c', 'charlie', 3)],
		scope: 'S1', epoch: 'E#1', watermark: 'w1', since: true, ttlMs: 3600000,
		headStatus: 200, snapshotStatus: 200, sinceStatus: 200, sinceNetworkError: false,
		sinceOps: [], sinceTooOld: false, sinceWatermark: 'w2', dropEnd: false,
		calls: { head: 0, snapshot: 0, since: 0 }, sinceUrls: [],
		...initial
	};
	const res = (status, text) => ({ ok: status >= 200 && status < 300, status, text: async () => text, json: async () => JSON.parse(text) });
	s.fetch = async function (url) { // NOSONAR javascript:S3776 - scripted fake server: one branch per endpoint keeps the scenarios readable
		if (url.endsWith('/head')) {
			s.calls.head++;
			if (s.headStatus !== 200) {
				return res(s.headStatus, '');
			}
			return res(200, JSON.stringify({ schemaVersion: 1, scope: s.scope, epoch: s.epoch, rows: s.rows.length, estimatedBytes: 100, watermark: s.watermark, since: s.since, ttlMs: s.ttlMs }));
		}
		if (url.endsWith('/snapshot')) {
			s.calls.snapshot++;
			if (s.snapshotStatus !== 200) {
				return res(s.snapshotStatus, '');
			}
			const lines = [JSON.stringify({ juneauCache: 1, scope: s.scope, epoch: s.epoch, watermark: s.watermark, rows: s.rows.length, offset: 0 })];
			for (const r of s.rows) {
				lines.push(JSON.stringify(r));
			}
			if (!s.dropEnd) {
				lines.push(JSON.stringify({ juneauCacheEnd: 1, rows: s.rows.length }));
			}
			return res(200, lines.join('\n') + '\n');
		}
		if (url.includes('/since?')) {
			s.calls.since++;
			s.sinceUrls.push(url);
			if (s.sinceNetworkError) {
				throw new TypeError('network down');
			}
			if (s.sinceStatus !== 200) {
				return res(s.sinceStatus, '');
			}
			const lines = [JSON.stringify({ juneauCache: 1, scope: s.scope, epoch: s.epoch, tooOld: s.sinceTooOld, watermark: s.sinceWatermark })];
			for (const o of s.sinceOps) {
				lines.push(JSON.stringify(o));
			}
			lines.push(JSON.stringify({ juneauCacheEnd: 1, ops: s.sinceOps.length }));
			return res(200, lines.join('\n') + '\n');
		}
		return res(404, '');
	};
	return s;
}

function make(server, backend, extra) {
	const log = { warns: [], fallbacks: 0, data: 0 };
	const cfg = {
		dataUrl: '/orders/data', rowIdField: 'id', columns: COLUMNS, viewSeed: 'seed',
		cache: { maxRows: 1000, maxBytes: 1000000, ttlMs: 3600000, loadChunkRows: 2, persist: true },
		fetch: server.fetch, locks: null, backend: backend || RC.createMemoryBackend(),
		warn: (code, msg) => log.warns.push(code),
		onData: () => { log.data++; },
		fallback: (d, cb) => { log.fallbacks++; cb({ fallback: true }); },
		...extra
	};
	return { c: RC.createController(cfg), log, backend: cfg.backend };
}

const req = (extra) => ({ draw: 1, start: 0, length: 10, search: { value: '' },
	columns: COLUMNS.map(c => ({ data: c.key, searchable: true, orderable: true, search: { value: '' } })),
	order: [{ column: 0, dir: 'asc' }], ...extra });

async function ask(c, d) {
	await c.start();
	await c.whenLoaded();
	return new Promise(resolve => c.ajax(d, resolve, {}));
}

const report = {};
const failures = [];
async function scenario(id, fn) {
	let pass = false;
	try {
		pass = (await fn()) === true;
	} catch (e) {
		failures.push({ id, error: String(e?.stack || e) });
	}
	report[id] = pass;
	if (!pass && !failures.some(f => f.id === id)) {
		failures.push({ id });
	}
}

(async function () {
	await scenario('t01_coldLoadPersistsAndServesLocally', async () => {
		const s = fakeServer(); const { c, log, backend } = make(s);
		const r = await ask(c, req());
		const keys = await backend.keys('rows|');
		return c.isReady() && s.calls.snapshot === 1 && log.fallbacks === 0 && r.data.length === 3 && r.recordsTotal === 3
			&& keys.some(k => k.indexOf('rows|S1|') === 0 && !k.includes('#')) && keys.filter(k => k.includes('#')).length === 2;
	});

	await scenario('t02_warmStartSkipsSnapshot', async () => {
		const s = fakeServer(); const backend = RC.createMemoryBackend();
		await ask(make(s, backend).c, req());
		const second = make(s, backend);
		const r = await ask(second.c, req());
		return s.calls.snapshot === 1 && s.calls.since === 1 && r.data.length === 3 && second.c.isReady();
	});

	await scenario('t03_warmStartCatchesUpWithSince', async () => {
		const s = fakeServer(); const backend = RC.createMemoryBackend();
		await ask(make(s, backend).c, req());
		s.watermark = 'w2';
		s.sinceOps = [{ op: 'upsert', key: 'd', row: row('d', 'delta', 4) }, { op: 'remove', key: 'a' }, { op: 'upsert', key: 'b', row: row('b', 'bravo2', 22) }];
		const second = make(s, backend);
		const r = await ask(second.c, req());
		return s.calls.since === 2 && s.sinceUrls[1].endsWith('watermark=w1') && s.calls.snapshot === 1
			&& JSON.stringify(r.data.map(x => x.id)) === '["b","c","d"]' && r.data[0].name === 'bravo2';
	});

	await scenario('t04_tooOldReloadsSnapshot', async () => {
		const s = fakeServer(); const backend = RC.createMemoryBackend();
		await ask(make(s, backend).c, req());
		s.watermark = 'w9'; s.sinceTooOld = true; s.rows = [row('z', 'zulu', 9)];
		const r = await ask(make(s, backend).c, req());
		return s.calls.snapshot === 2 && JSON.stringify(r.data.map(x => x.id)) === '["z"]';
	});

	await scenario('t05_epochChangeIgnoresStoredCopy', async () => {
		const s = fakeServer(); const backend = RC.createMemoryBackend();
		await ask(make(s, backend).c, req());
		s.epoch = 'E#2'; s.rows = [row('q', 'quebec', 5)];
		const r = await ask(make(s, backend).c, req());
		return s.calls.snapshot === 2 && s.calls.since === 2 && JSON.stringify(r.data.map(x => x.id)) === '["q"]';
	});

	await scenario('t06_otherScopesAreDeletedAndNeverRead', async () => {
		const s = fakeServer(); const backend = RC.createMemoryBackend();
		await ask(make(s, backend).c, req());
		s.scope = 'S2'; s.rows = [row('m', 'mike', 7)];
		const r = await ask(make(s, backend).c, req());
		const keys = await backend.keys('rows|');
		return s.calls.snapshot === 2 && keys.every(k => k.indexOf('rows|S2|') === 0) && keys.length > 0
			&& JSON.stringify(r.data.map(x => x.id)) === '["m"]';
	});

	await scenario('t07_unauthorizedClearsEverything', async () => {
		const s = fakeServer(); const backend = RC.createMemoryBackend();
		await ask(make(s, backend).c, req());
		s.headStatus = 401;
		const second = make(s, backend);
		const r = await ask(second.c, req());
		return (await backend.keys('rows|')).length === 0 && r.fallback === true && !second.c.isReady();
	});

	await scenario('t08_overCapServesFromServerAndWarnsOnce', async () => {
		const s = fakeServer(); const { c, log } = make(s, null, { cache: { maxRows: 2, maxBytes: 1000000, ttlMs: 3600000, persist: true } });
		const r1 = await ask(c, req()); const r2 = await ask(c, req());
		return r1.fallback && r2.fallback && s.calls.snapshot === 0 && s.calls.head === 1
			&& log.warns.filter(w => w === 'E-JS-138').length === 1;
	});

	await scenario('t09_expiredCopyIsReloaded', async () => {
		const s = fakeServer(); const backend = RC.createMemoryBackend(); let t = 1000000;
		await ask(make(s, backend, { now: () => t }).c, req());
		t += 7200000;
		await ask(make(s, backend, { now: () => t }).c, req());
		return s.calls.snapshot === 2;
	});

	await scenario('t10_unanswerableRequestsFallBackPerRequest', async () => {
		const s = fakeServer(); const { c, log } = make(s);
		await ask(c, req());
		const agg = await ask(c, req({ juneau: { aggregates: [{ column: 'qty', fn: 'sum' }] } }));
		const grp = await ask(c, req({ juneau: { groups: { by: 'name' } } }));
		const bad = req(); bad.columns[2].search.value = '$gt(';
		const incomplete = await ask(c, bad);
		const ok = await ask(c, req());
		return agg.fallback && grp.fallback && incomplete.fallback && ok.data && log.fallbacks === 3 && c.isReady();
	});

	await scenario('t11_networkFailureOnSyncKeepsServingOffline', async () => {
		const s = fakeServer(); const { c } = make(s, null, { pollIntervalMs: 1000, now: (() => { let t = 0; return () => (t += 5000); })() });
		await ask(c, req());
		s.sinceNetworkError = true;
		const r = await ask(c, req());
		return r.data.length === 3 && c.status().offline === true && c.isReady();
	});

	await scenario('t12_liveOpsChangeLocalAnswers', async () => {
		const s = fakeServer(); const { c } = make(s);
		await ask(c, req());
		c.applyOps([{ remove: false, key: 'e', row: row('e', 'echo', 5) }, { remove: true, key: 'a' }]);
		const r = await ask(c, req({ search: { value: 'echo' } }));
		const all = await ask(c, req());
		return r.data.length === 1 && r.data[0].id === 'e' && JSON.stringify(all.data.map(x => x.id)) === '["b","c","e"]';
	});

	await scenario('t20_liveUpsertKeepsOmittedFields', async () => {
		const s = fakeServer(); const { c } = make(s);
		s.rows = [{ id: 'a', name: 'alpha', qty: 1, canEdit: true }];
		await ask(c, req());
		c.applyOps([{ remove: false, key: 'a', row: { id: 'a', name: 'alpha2', qty: 5 } }]);
		const all = await ask(c, req());
		return all.data.length === 1 && all.data[0].name === 'alpha2' && all.data[0].qty === 5 && all.data[0].canEdit === true;
	});

	await scenario('t13_refreshDropsCopyAndReloads', async () => {
		const s = fakeServer(); const { c, backend } = make(s);
		await ask(c, req());
		s.rows = [row('n', 'november', 1)];
		await c.refresh();
		const r = await ask(c, req());
		return s.calls.snapshot === 2 && JSON.stringify(r.data.map(x => x.id)) === '["n"]' && (await backend.keys('rows|')).length > 0;
	});

	await scenario('t14_truncatedSnapshotIsNotUsed', async () => {
		const s = fakeServer({ dropEnd: true }); const { c, backend } = make(s);
		const r = await ask(c, req());
		return r.fallback === true && !c.isReady() && (await backend.keys('rows|')).length === 0;
	});

	await scenario('t15_persistFalseWritesNothing', async () => {
		const s = fakeServer(); const { c, backend } = make(s, null, { cache: { maxRows: 1000, maxBytes: 1000000, ttlMs: 3600000, persist: false } });
		await ask(c, req());
		return c.isReady() && (await backend.keys('rows|')).length === 0;
	});

	await scenario('t16_pollIntervalTriggersSince', async () => {
		const s = fakeServer(); let t = 0;
		const { c } = make(s, null, { pollIntervalMs: 10000, now: () => t });
		await ask(c, req());
		await ask(c, req());
		const before = s.calls.since;
		t += 20000; s.sinceOps = [{ op: 'upsert', key: 'p', row: row('p', 'papa', 8) }]; s.sinceWatermark = 'w3';
		const r = await ask(c, req());
		return before === 1 && s.calls.since === 2 && r.data.length === 4;
	});

	await scenario('t17_serverDownAtStartFallsBackWithoutClearing', async () => {
		const s = fakeServer(); const backend = RC.createMemoryBackend();
		await ask(make(s, backend).c, req());
		s.headStatus = 500;
		const r = await ask(make(s, backend).c, req());
		return r.fallback === true && (await backend.keys('rows|')).length > 0;
	});

	await scenario('t18_storeIgnoresIncompleteRecord', async () => {
		const backend = RC.createMemoryBackend(); const store = RC.createStore(backend, 2);
		await backend.put('rows|S1|k#0', { rows: [row('a', 'a', 1)] });
		const none = await store.load('rows|S1|k');
		await store.save('rows|S1|k', { scope: 'S1' }, [row('a', 'a', 1), row('b', 'b', 2), row('c', 'c', 3)]);
		const some = await store.load('rows|S1|k');
		await backend.del('rows|S1|k#1');
		const broken = await store.load('rows|S1|k');
		return none === null && some?.rows.length === 3 && broken === null;
	});

	await scenario('t19_requestsDuringColdLoadGoToServer', async () => {
		const s = fakeServer();
		let release; const gate = new Promise(r => { release = r; });
		const inner = s.fetch;
		const fetch = async (url, opts) => {
			if (url.includes('/snapshot')) await gate;
			return inner(url, opts);
		};
		const { c, log } = make(s, null, { fetch });
		await c.start();
		const during = await new Promise(resolve => c.ajax(req(), resolve, {}));
		release();
		await c.whenLoaded();
		const after = await new Promise(resolve => c.ajax(req(), resolve, {}));
		return during.fallback === true && log.fallbacks === 1 && c.isReady() && after.data.length === 3 && log.data >= 1;
	});

	// A forced sync after a gap (what a reconnect does) catches up from the watermark with no poll interval set.
	await scenario('t21_forcedSyncAfterGapAppliesOpsAndKeepsLocalCopy', async () => {
		const s = fakeServer(); const { c } = make(s);
		await ask(c, req());
		const before = s.calls.since;
		s.sinceOps = [{ op: 'upsert', key: 'd', row: row('d', 'delta', 4) }, { op: 'remove', key: 'a' }]; s.sinceWatermark = 'w7';
		await c.sync(true);
		const r = await ask(c, req());
		return s.calls.since === before + 1 && s.calls.snapshot === 1 && s.calls.head === 1
			&& JSON.stringify(r.data.map(x => x.id)) === '["b","c","d"]' && c.isReady();
	});

	await scenario('t22_tooOldAfterGapDownloadsExactlyOneSnapshot', async () => {
		const s = fakeServer(); const { c } = make(s);
		await ask(c, req());
		const before = s.calls.since;
		s.sinceTooOld = true; s.watermark = 'w9'; s.rows = [row('z', 'zulu', 9)];
		await c.sync(true);
		const r = await ask(c, req());
		return s.calls.since === before + 1 && s.calls.snapshot === 2 && JSON.stringify(r.data.map(x => x.id)) === '["z"]';
	});

	await scenario('t23_incompleteSinceFallsBackToASnapshot', async () => {
		const s = fakeServer(); const inner = s.fetch;
		const cutSince = async (url, opts) => {
			const r = await inner(url, opts);
			if (!url.includes('/since?'))
				return r;
			const text = (await r.text()).split('\n')[0] + '\n'; // meta line only: no end marker
			return { ok: true, status: 200, text: async () => text, json: async () => JSON.parse(text) };
		};
		const { c } = make(s, null, { fetch: cutSince });
		await ask(c, req());
		const snapshots = s.calls.snapshot;
		s.rows = [row('y', 'yankee', 8)]; s.watermark = 'w5';
		await c.sync(true);
		const r = await ask(c, req());
		return s.calls.snapshot === snapshots + 1 && JSON.stringify(r.data.map(x => x.id)) === '["y"]' && c.isReady();
	});

	report.caseCount = Object.keys(report).length;
	report.allPass = failures.length === 0;
	report.failures = failures;
	console.log(JSON.stringify(report));
})();
