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
 * connection-chip-browser.cjs - real-browser prober for the connection chip (juneau-connection.js).  It drives a
 * self-contained fixture page with Chromium: a scripted bridge goes open, reconnecting and failed, the chip text and
 * countdown, the Retry button reached by keyboard, the stale marker on the fed card, the no-header strip and the
 * reduced-motion setting.  Every assertion lives in ConnectionChip_BrowserTest.
 *
 * Never runs in a default build.  Driven by ConnectionChip_BrowserTest under `mvn -Pjs-tests`.
 *
 *   Usage:  node connection-chip-browser.cjs <page.html> [header|noheader|reduced]
 */
'use strict';

const fs = require('node:fs');
const path = require('node:path');
const { chromium } = require('playwright');

(async () => {
	const fixture = process.argv[2];
	const mode = process.argv[3] || 'header';
	if (!fixture) { process.stderr.write('usage: node connection-chip-browser.cjs <page.html> [mode]\n'); process.exit(2); }
	if (!fs.existsSync(fixture)) { throw new Error('fixture not found: ' + fixture); }
	const url = 'file://' + path.resolve(fixture);
	const browser = await chromium.launch();
	try {
		const ctx = await browser.newContext({ viewport: { width: 1280, height: 900 }, reducedMotion: mode === 'reduced' ? 'reduce' : 'no-preference' });
		const page = await ctx.newPage();
		const out = { mode: mode, errors: [] };
		page.on('pageerror', e => out.errors.push(String(e)));
		page.on('console', m => { if (m.type() === 'error' && !m.text().startsWith('[juneau-bus]')) out.errors.push(m.text()); });

		const drop = (info) => page.evaluate(i => window.__conn.ctx.state('closed', i), info);
		const chipText = () => page.evaluate(() => { const c = document.querySelector('.jc-conn'); return c ? c.textContent : null; });
		const stale = () => page.evaluate(() => { const s = document.querySelector('#t1 .jc-stale'); return s ? s.textContent : null; });
		const countdown = () => page.evaluate(() => { const n = document.querySelector('.jc-conn-count'); return n ? Number.parseInt(n.textContent, 10) : null; });
		const stripState = () => page.evaluate(() => {
			const s = document.querySelector('.jc-conn-strip');
			if (!s) { return 'absent'; }
			return getComputedStyle(s).display === 'none' ? 'hidden' : 'shown';
		});

		await page.goto(url);
		await page.waitForTimeout(300);

		if (mode === 'header') {
			out.chipLiveHidden = !(await page.locator('.jc-conn').isVisible());
			out.liveBg = await page.evaluate(() => getComputedStyle(document.querySelector('.jc-conn')).backgroundColor);

			await drop({ retryable: true, retryAfterMs: 3000 });
			await page.waitForSelector('.jc-conn--reconnecting', { state: 'visible' });
			out.reconnectingText = await page.evaluate(() => document.querySelector('.jc-conn').innerText.replaceAll(/\s+/g, ' ').trim());
			out.reconnectingBg = await page.evaluate(() => getComputedStyle(document.querySelector('.jc-conn')).backgroundColor);
			out.statusRole = await page.getAttribute('.jc-conn', 'role');
			out.ariaHiddenCount = await page.locator('.jc-conn [aria-hidden=true]').count();
			out.tooltip = await page.evaluate(() => {
				const c = document.querySelector('.jc-conn');
				const t = document.getElementById(c.getAttribute('aria-describedby'));
				return t ? t.textContent : null;
			});
			out.staleDuring = await stale();
			const n1 = await countdown();
			await page.waitForTimeout(1300);
			const n2 = await countdown();
			out.countdown = [n1, n2];

			await page.waitForFunction(() => window.__conn.connects >= 2, null, { timeout: 8000 });
			await page.waitForSelector('.jc-conn', { state: 'hidden' });
			await drop({ retryable: false, error: { code: 'E-JS-56', message: 'connection lost' } });
			await page.waitForSelector('.jc-conn--offline', { state: 'visible' });
			out.offlineText = await page.evaluate(() => document.querySelector('.jc-conn').innerText.replaceAll(/\s+/g, ' ').trim());
			out.offlineColor = await page.evaluate(() => getComputedStyle(document.querySelector('.jc-conn')).color);

			await page.evaluate(() => { window.__conn.auto = false; });
			let focused = false;
			for (let i = 0; i < 12 && !focused; i++) {
				await page.keyboard.press('Tab');
				focused = await page.evaluate(() => document.activeElement?.classList.contains('jc-conn-retry'));
			}
			out.retryFocusable = focused;
			out.retryFocusOutline = await page.evaluate(() => { const s = getComputedStyle(document.activeElement); return s.outlineStyle + ' ' + s.outlineWidth; });
			const before = await page.evaluate(() => window.__conn.connects);
			await page.keyboard.press('Enter');
			await page.waitForTimeout(100);
			out.connectsAfterRetry = [before, await page.evaluate(() => window.__conn.connects)];
			await page.waitForTimeout(1700);
			out.connectingText = await chipText();
			out.staleWhileConnecting = await stale();

			await page.evaluate(() => window.__conn.ctx.state('open'));
			await page.waitForTimeout(100);
			out.chipAfterOpenHidden = !(await page.locator('.jc-conn').isVisible());
			out.staleAfterOpen = await stale();
		}

		if (mode === 'noheader') {
			out.liveStrip = await stripState();
			out.noChip = (await page.locator('.jc-conn').count()) === 0;
			await drop({ retryable: false, error: { code: 'E-JS-56', message: 'connection lost' } });
			await page.waitForTimeout(100);
			out.offlineStrip = await stripState();
			out.stripText = await page.evaluate(() => document.querySelector('.jc-conn-strip').innerText.replaceAll(/\s+/g, ' ').trim());
			out.stripBeforeNav = await page.evaluate(() => {
				const s = document.querySelector('.jc-conn-strip'), n = document.querySelector('.jc-nav');
				return !!(s.compareDocumentPosition(n) & Node.DOCUMENT_POSITION_FOLLOWING);
			});
			await page.evaluate(() => { window.__conn.auto = true; document.querySelector('.jc-conn-retry').click(); });
			await page.waitForTimeout(100);
			out.reopenedStrip = await stripState();
		}

		if (mode === 'reduced') {
			await drop({ retryable: true, retryAfterMs: 8000 });
			await page.waitForSelector('.jc-conn--reconnecting', { state: 'visible' });
			out.animations = await page.evaluate(() => document.querySelector('.jc-conn').getAnimations({ subtree: true }).length);
		}

		process.stdout.write(JSON.stringify(out) + '\n');
	} finally {
		await browser.close();
	}
})().catch(error => { process.stderr.write(String(error?.stack || error) + '\n'); process.exit(1); });
