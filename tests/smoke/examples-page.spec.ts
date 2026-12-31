/*
 * Licensed to the Apache Software Foundation (ASF) under one or more contributor license agreements.  See the NOTICE file
 * distributed with this work for additional information regarding copyright ownership.  The ASF licenses this file
 * to you under the Apache License, Version 2.0 (the "License"); you may not use this file except in compliance
 * with the License.  You may obtain a copy of the License at
 *
 *  http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software distributed under the License is distributed on an
 * "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.  See the License for the
 * specific language governing permissions and limitations under the License.
 */

import {expect, test} from '@playwright/test';

// The explorer lives at /docs/topics/Examples (deep links use the trailing-slash URL: the static server's redirect from the bare path drops the query string); /examples is a client redirect that forwards the query string.
test.use({viewport: {width: 1280, height: 800}});

test('the examples page opens on the JSON record sample', async ({page}) => {
  await page.goto('/docs/topics/Examples');
  await expect(page.locator('#ex-format')).toHaveValue('Json');
  await expect(page.locator('#ex-example')).toHaveValue('record');
  await expect(page.locator('main pre').last()).toContainText('"name"');
});

test('the Example drop-down changes the input and keeps the format', async ({page}) => {
  await page.goto('/docs/topics/Examples');
  await page.locator('#ex-example').selectOption('bean');
  await expect(page.locator('#ex-format')).toHaveValue('Json');
  await expect(page.locator('main pre').first()).toContainText('class Address');
  await expect(page.locator('main pre').last()).toContainText('12 Analytical Way');
});

test('a deep link selects the format and example', async ({page}) => {
  await page.goto('/docs/topics/Examples/?format=Xml&example=bean');
  await expect(page.locator('#ex-example')).toHaveValue('bean');
  await expect(page.locator('#ex-format')).toHaveValue('Xml');
  await expect(page.locator('main pre').last()).toContainText('<city>London</city>');
});

test('unknown query values fall back to the defaults', async ({page}) => {
  await page.goto('/docs/topics/Examples/?format=bogus&example=nope');
  await expect(page.locator('#ex-format')).toHaveValue('Json');
  await expect(page.locator('#ex-example')).toHaveValue('record');
});

test('an unsupported shape shows the framework message', async ({page}) => {
  await page.goto('/docs/topics/Examples/?format=Protobuf&example=map');
  await expect(page.getByText('Not supported for this shape.')).toBeVisible();
  await expect(page.locator('main pre').last()).toContainText('requires a bean root type');
});

test('a binary format opens on a wrapped hex dump with a Hex, Annotated and Decoded switch', async ({page}) => {
  await page.goto('/docs/topics/Examples/?format=Cbor&example=record');
  await expect(page.getByText('Output (binary)')).toBeVisible();
  await expect(page.getByRole('tab')).toHaveText(['Hex', 'Annotated', 'Decoded']);
  await expect(page.getByRole('tab', {name: 'Hex'})).toHaveAttribute('aria-selected', 'true');
  const dump = page.getByLabel(/^Hex dump/);
  await expect(dump).toContainText('00000000');
  await expect(dump).toContainText('a2 63 61 67 65 18 24 64');
  await expect(dump).toContainText('.cage');
});

test('the Annotated view lists one row per segment and hovering a row highlights its bytes', async ({page}) => {
  await page.goto('/docs/topics/Examples/?format=Cbor&example=record');
  await page.getByRole('tab', {name: 'Annotated'}).click();
  const rows = page.getByRole('row').filter({hasText: 'text('});
  await expect(rows.first()).toContainText('"age"');
  const dump = page.getByLabel(/^Hex dump/);
  await expect(dump.locator('[class*=hot]')).toHaveCount(0);
  await rows.first().hover();
  // The "age" field name is bytes 1 to 4: four bytes in the byte column and four characters in the ASCII gutter.
  await expect(dump.locator('[class*=hot]')).toHaveCount(8);
});

test('the view switch works from the keyboard', async ({page}) => {
  await page.goto('/docs/topics/Examples/?format=Cbor&example=record');
  await page.getByRole('tab', {name: 'Hex'}).focus();
  await page.keyboard.press('ArrowRight');
  await expect(page.getByRole('tab', {name: 'Annotated'})).toHaveAttribute('aria-selected', 'true');
  await page.keyboard.press('ArrowRight');
  await expect(page.getByRole('tab', {name: 'Decoded'})).toHaveAttribute('aria-selected', 'true');
  await expect(page.locator('main pre').last()).toContainText('"age": 36');
});

test('a binary format with no trace shows the hex dump only', async ({page}) => {
  await page.goto('/docs/topics/Examples/?format=RdfProto&example=record');
  await expect(page.getByRole('tab')).toHaveCount(0);
  await expect(page.getByLabel(/^Hex dump/)).toBeVisible();
});

test('Parquet shows its structure summary beside the hex dump', async ({page}) => {
  await page.goto('/docs/topics/Examples/?format=Parquet&example=record');
  await expect(page.getByLabel('Structure summary')).toContainText('row group');
  await expect(page.getByLabel(/^Hex dump/)).toContainText('50 41 52 31');
});

const ALL_EXAMPLES = ['record', 'bean', 'list', 'beanlist', 'map', 'beanmap', 'nulls', 'misc', 'numbers', 'arrays',
  'annotated', 'polymorphic', 'swaps'];

test('every Example in the drop-down loads and shows its input', async ({page}) => {
  await page.goto('/docs/topics/Examples');
  await expect(page.locator('#ex-example option')).toHaveCount(ALL_EXAMPLES.length);
  let previous = '';
  for (const id of ALL_EXAMPLES) {
    await page.locator('#ex-example').selectOption(id);
    await expect(page.locator('#ex-example')).toHaveValue(id);
    const input = page.locator('main pre').first();
    await expect(input).not.toHaveText(previous);
    await expect(page.locator('main pre').last()).not.toBeEmpty();
    previous = (await input.textContent()) ?? '';
  }
});

test('the nulls Example omits the null property but keeps the empty values', async ({page}) => {
  await page.goto('/docs/topics/Examples/?format=Json&example=nulls');
  const out = page.locator('main pre').last();
  await expect(out).toContainText('"tags":[]');
  await expect(out).not.toContainText('email');
});

test('the polymorphic Example shows the type names in XML', async ({page}) => {
  await page.goto('/docs/topics/Examples/?format=Xml&example=polymorphic');
  await expect(page.locator('main pre').last()).toContainText('<cat>');
});

test('the annotated Example renames, orders and hides properties', async ({page}) => {
  await page.goto('/docs/topics/Examples/?format=Json&example=annotated');
  const out = page.locator('main pre').last();
  await expect(out).toContainText('{"id":7,"title":"Write the docs","done":false}');
  await expect(out).not.toContainText('internalNote');
});

test('the swaps Example shows the swapped value', async ({page}) => {
  await page.goto('/docs/topics/Examples/?format=Json&example=swaps');
  await expect(page.locator('main pre').last()).toContainText('"price":"$19.99"');
});

test('an unsupported shape in a new Example shows the real error', async ({page}) => {
  await page.goto('/docs/topics/Examples/?format=Jcs&example=numbers');
  await expect(page.getByText('Not supported for this shape.')).toBeVisible();
  await expect(page.locator('main pre').last()).toContainText('IEEE 754 safe integer range');
});

test('the home page links to the examples page and the old /examples URL redirects with its query string', async ({page}) => {
  await page.goto('/');
  await expect(page.locator('main').getByRole('link', {name: 'More examples'})).toHaveAttribute('href', /^\/docs\/topics\/Examples\/?$/);
  await expect(page.locator('nav.navbar').getByRole('link', {name: 'Examples', exact: true})).toHaveCount(0);
  await page.goto('/examples/?format=Xml&example=bean');
  await expect(page).toHaveURL(/\/docs\/topics\/Examples\/?\?format=Xml&example=bean/);
  await expect(page.locator('#ex-format')).toHaveValue('Xml');
});

test('the Example drop-down comes before the Format drop-down', async ({page}) => {
  await page.goto('/docs/topics/Examples');
  const order = await page.evaluate(() => {
    const ex = document.getElementById('ex-example');
    const fm = document.getElementById('ex-format');
    return !!ex && !!fm && !!(ex.compareDocumentPosition(fm) & Node.DOCUMENT_POSITION_FOLLOWING);
  });
  expect(order).toBe(true);
});

test('pretty print adds line breaks and .ws() to the code line, and unchecking restores the facade call', async ({page}) => {
  await page.goto('/docs/topics/Examples/?format=Json&example=bean');
  const code = page.locator('main pre').nth(1);
  const out = page.locator('main pre').last();
  await expect(code).toContainText('Json.of(');
  await page.getByRole('checkbox', {name: 'Pretty print'}).check();
  await expect(code).toContainText('.ws()');
  await expect(code).toContainText('Json.create().ws().build().write(person)');
  await expect(out).toContainText('\n');
  await page.getByRole('checkbox', {name: 'Pretty print'}).uncheck();
  await expect(code).toContainText('Json.of(');
});

test('single quotes change the quote character and both options land in one code line', async ({page}) => {
  await page.goto('/docs/topics/Examples/?format=Json&example=bean');
  const out = page.locator('main pre').last();
  await expect(out).toContainText('"name"');
  await page.getByRole('checkbox', {name: 'Single quotes'}).check();
  await expect(out).toContainText("'name'");
  await page.getByRole('checkbox', {name: 'Pretty print'}).check();
  await expect(page.locator('main pre').nth(1)).toContainText('.ws().sq()');
});

test('opts in the URL turns on keep-null and a bogus token is ignored', async ({page}) => {
  await page.goto('/docs/topics/Examples/?format=Json&example=nulls&opts=nulls');
  await expect(page.getByRole('checkbox', {name: 'Keep null properties'})).toBeChecked();
  await expect(page.locator('main pre').last()).toContainText('email');
  await page.goto('/docs/topics/Examples/?format=Json&example=nulls&opts=bogus,-ws');
  await expect(page.getByRole('checkbox', {name: 'Keep null properties'})).not.toBeChecked();
  await expect(page.locator('main pre').last()).not.toContainText('email');
});

test('a binary format and a format with no relevant toggle show no options area', async ({page}) => {
  await page.goto('/docs/topics/Examples/?format=Cbor&example=record');
  await expect(page.locator('#ex-options')).toHaveCount(0);
  await page.goto('/docs/topics/Examples/?format=Jcs&example=numbers');
  await expect(page.locator('#ex-options')).toHaveCount(0);
});

test('HOCON starts pretty-printed; unchecking compacts the output and puts -ws in the URL', async ({page}) => {
  await page.goto('/docs/topics/Examples/?format=Hocon&example=bean');
  const box = page.getByRole('checkbox', {name: 'Pretty print'});
  await expect(box).toBeChecked();
  await expect(page.locator('main pre').last()).toContainText('address {\n');
  await box.uncheck();
  await expect.poll(() => page.url()).toContain('opts=-ws');
  await expect(page.locator('main pre').last()).toContainText('address {city = London,');
});

test('toggle state survives an Example change and a format change, and checking a box updates the URL', async ({page}) => {
  await page.goto('/docs/topics/Examples/?format=Json&example=bean');
  await page.getByRole('checkbox', {name: 'Pretty print'}).check();
  await expect.poll(() => page.url()).toContain('opts=ws');
  await page.locator('#ex-example').selectOption('beanlist');
  await expect(page.getByRole('checkbox', {name: 'Pretty print'})).toBeChecked();
  await page.locator('#ex-format').selectOption('Xml');
  await expect(page.getByRole('checkbox', {name: 'Pretty print'})).toBeChecked();
  await expect.poll(() => page.url()).toContain('format=Xml');
  await expect.poll(() => page.url()).toContain('example=beanlist');
});

test('a format that cannot serialize the shape shows the Not supported note with the framework message', async ({page}) => {
  // Protobuf needs a bean root, so the Map example throws for it. No option variant throws any more.
  await page.goto('/docs/topics/Examples/?format=Protobuf&example=map');
  await expect(page.getByText('Not supported for this shape.')).toBeVisible();
  await expect(page.locator('main pre').last()).toContainText('SerializeException');
});

test('the option checkboxes are reachable by keyboard', async ({page}) => {
  await page.goto('/docs/topics/Examples/?format=Json&example=bean');
  const box = page.getByRole('checkbox', {name: 'Pretty print'});
  await box.focus();
  await expect(box).toBeFocused();
  await page.keyboard.press('Space');
  await expect(box).toBeChecked();
});
