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
 * build-action-body.cjs - always-on Node harness for the `body` templates of buildActionRequest: flat members resolved
 * from the caller's context or the row, a blank token refusing, a dialog's `fields` map riding next to flat members,
 * the reserved `action` key, and an action without `body` producing the same payload as before.  Every assertion lives
 * in the Java test.
 *
 *   Usage: node build-action-body.cjs <juneau-renders.js> <juneau-views.js>
 */
'use strict';

const path = require('node:path');
const { loadViews } = require(path.join(__dirname, 'views-dom-shim.cjs'));

const rendersJsPath = process.argv[2];
const viewsJsPath = process.argv[3];
if (!rendersJsPath || !viewsJsPath) {
	console.error('usage: node build-action-body.cjs <juneau-renders.js> <juneau-views.js>');
	process.exit(2);
}

const { NS } = loadViews(rendersJsPath, viewsJsPath);
const build = NS.init.buildActionRequest;

function run(action, extra, row, context) {
	const r = build(action, 'tok', 'X-CSRF', extra, row, context);
	return r.refuse ? { refuse: r.reason } : { url: r.url, method: r.method, body: JSON.parse(r.body) };
}

const base = { id: 'move', method: 'PUT', endpoint: '/deals/{id}/stage' };
const out = {};
out.flatTokens = run({ body: { stage: '{lane}' }, ...base }, null, { id: 7 }, { lane: 'PROPOSAL' });
out.rowToken = run({ body: { owner: '{owner}' }, ...base }, null, { id: 7, owner: 'riley' }, { lane: 'PROPOSAL' });
out.blankRefuses = run({ body: { stage: '{lane}' }, ...base }, null, { id: 7 }, { lane: '' });
out.missingContextRefuses = run({ body: { stage: '{lane}' }, ...base }, null, { id: 7 }, null);
out.dialogFieldsAlongsideFlat = run({ body: { stage: 'LOST' }, ...base }, { fields: { lostReason: 'Budget' } }, { id: 7 }, null);
out.actionKeyStillReserved = run({ body: { action: 'other', stage: 'X' }, ...base }, { action: 'other2' }, { id: 7 }, null);
out.noBody = run(base, { targetId: '7' }, { id: 7 }, { lane: 'PROPOSAL' });
out.noBodyNoContext = run(base, null, { id: 7 });
out.fromTokens = run({ body: { from: '{fromLane}', a: '{swimlane}', b: '{fromSwimlane}' }, ...base }, null, { id: 7 }, { fromLane: 'LEAD', swimlane: 'riley', fromSwimlane: 'sam' });
out.noUrlEscape = run({ body: { stage: '{lane}' }, ...base }, null, { id: 7 }, { lane: 'A B/C' });

process.stdout.write(JSON.stringify(out));
