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
 * strings-browser.cjs - real-browser prober for the client string catalog (juneau-strings.js).  It loads a
 * self-contained fixture page whose #juneau-page island carries a French delta, and reports what JuneauStrings.t / tn
 * return in Chromium (real Intl.PluralRules).  Every assertion lives in StringsLocale_BrowserTest.
 *
 * Never runs in a default build.  Driven by StringsLocale_BrowserTest under `mvn -Pjs-tests`.
 *
 *   Usage:  node strings-browser.cjs <page.html>
 */
'use strict';

const fs = require('node:fs');
const path = require('node:path');
const { chromium } = require('playwright');

(async () => {
	const fixture = process.argv[2];
	if (!fixture) { process.stderr.write('usage: node strings-browser.cjs <page.html>\n'); process.exit(2); }
	if (!fs.existsSync(fixture)) { throw new Error('fixture not found: ' + fixture); }
	const browser = await chromium.launch();
	try {
		const page = await browser.newPage();
		const out = { errors: [] };
		page.on('pageerror', e => out.errors.push(String(e)));
		page.on('console', m => { if (m.type() === 'error') out.errors.push(m.text()); });
		await page.goto('file://' + path.resolve(fixture));
		Object.assign(out, await page.evaluate(() => {
			const S = window.JuneauStrings;
			return {
				present: typeof S === 'object',
				locale: S.locale(),
				isDefault: S.isDefaultLocale(),
				translated: S.t('juneau.x.y', 'English'),
				param: S.t('juneau.x.greet', 'Hello {name}', { name: 'Zoe' }),
				one: S.tn('juneau.x.rows', 1, { one: '{count} row', other: '{count} rows' }),
				other: S.tn('juneau.x.rows', 2, { one: '{count} row', other: '{count} rows' }),
				categories: [new Intl.PluralRules('fr').select(1), new Intl.PluralRules('fr').select(2)].join(','),
				missing: S.t('juneau.not.there', 'English only'),
				missingPlural: S.tn('juneau.not.rows', 1, { one: '{count} thing', other: '{count} things' }),
				escaped: S.t('juneau.x.escaped', 'fallback'),
				lang: document.documentElement.lang
			};
		}));
		process.stdout.write(JSON.stringify(out));
	} finally {
		await browser.close();
	}
})().catch(e => { process.stderr.write(String(e?.stack || e) + '\n'); process.exit(1); });
