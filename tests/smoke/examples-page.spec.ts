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

// Use the canonical /examples/ URL: the static server's redirect from /examples drops the query string.
test.use({viewport: {width: 1280, height: 800}});

test('the examples page opens on the JSON record sample', async ({page}) => {
  await page.goto('/examples');
  await expect(page.locator('#ex-format')).toHaveValue('Json');
  await expect(page.locator('#ex-example')).toHaveValue('record');
  await expect(page.locator('main pre').last()).toContainText('"name"');
});

test('the Example drop-down changes the input and keeps the format', async ({page}) => {
  await page.goto('/examples');
  await page.locator('#ex-example').selectOption('bean');
  await expect(page.locator('#ex-format')).toHaveValue('Json');
  await expect(page.locator('main pre').first()).toContainText('class Address');
  await expect(page.locator('main pre').last()).toContainText('12 Analytical Way');
});

test('a deep link selects the format and example', async ({page}) => {
  await page.goto('/examples/?format=Xml&example=bean');
  await expect(page.locator('#ex-example')).toHaveValue('bean');
  await expect(page.locator('#ex-format')).toHaveValue('Xml');
  await expect(page.locator('main pre').last()).toContainText('<city>London</city>');
});

test('unknown query values fall back to the defaults', async ({page}) => {
  await page.goto('/examples/?format=bogus&example=nope');
  await expect(page.locator('#ex-format')).toHaveValue('Json');
  await expect(page.locator('#ex-example')).toHaveValue('record');
});

test('an unsupported shape shows the framework message', async ({page}) => {
  await page.goto('/examples/?format=Protobuf&example=map');
  await expect(page.getByText('Not supported for this shape.')).toBeVisible();
  await expect(page.locator('main pre').last()).toContainText('requires a bean root type');
});

test('a binary format is shown as hex', async ({page}) => {
  await page.goto('/examples/?format=Cbor&example=record');
  await expect(page.getByText('Output (binary, shown as hex)')).toBeVisible();
});

const ALL_EXAMPLES = ['record', 'bean', 'list', 'beanlist', 'map', 'beanmap', 'nulls', 'misc', 'numbers', 'arrays',
  'annotated', 'polymorphic', 'swaps'];

test('every Example in the drop-down loads and shows its input', async ({page}) => {
  await page.goto('/examples');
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
  await page.goto('/examples/?format=Json&example=nulls');
  const out = page.locator('main pre').last();
  await expect(out).toContainText('"tags":[]');
  await expect(out).not.toContainText('email');
});

test('the polymorphic Example shows the type names in XML', async ({page}) => {
  await page.goto('/examples/?format=Xml&example=polymorphic');
  await expect(page.locator('main pre').last()).toContainText('<cat>');
});

test('the annotated Example renames, orders and hides properties', async ({page}) => {
  await page.goto('/examples/?format=Json&example=annotated');
  const out = page.locator('main pre').last();
  await expect(out).toContainText('{"id":7,"title":"Write the docs","done":false}');
  await expect(out).not.toContainText('internalNote');
});

test('the swaps Example shows the swapped value', async ({page}) => {
  await page.goto('/examples/?format=Json&example=swaps');
  await expect(page.locator('main pre').last()).toContainText('"price":"$19.99"');
});

test('an unsupported shape in a new Example shows the real error', async ({page}) => {
  await page.goto('/examples/?format=Jcs&example=numbers');
  await expect(page.getByText('Not supported for this shape.')).toBeVisible();
  await expect(page.locator('main pre').last()).toContainText('IEEE 754 safe integer range');
});

test('the home page links to the examples page and the navbar has an Examples link', async ({page}) => {
  await page.goto('/');
  await expect(page.locator('main').getByRole('link', {name: 'More examples'})).toHaveAttribute('href', /^\/examples\/?$/);
  await expect(page.locator('nav.navbar').getByRole('link', {name: 'Examples', exact: true})).toHaveAttribute('href', /^\/examples\/?$/);
});
