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

export interface Option {
  id: string;
  label: string;
  group: string;
  default: boolean;
}

export interface Result {
  call: string;
  output: string;
  error: string | null;
}

export const GROUP_ORDER = ['Layout', 'Quotes', 'Types and namespaces', 'Nulls and sorting'];

// "ws,-sort" becomes {ws: true, sort: false}. Malformed tokens are dropped; unknown ids are kept
// (the page ignores ids that a format does not offer).
export function parseOpts(raw: string | null): Record<string, boolean> {
  const out: Record<string, boolean> = {};
  for (const token of (raw ?? '').split(',')) {
    const m = /^(-?)([a-z]{1,16})$/.exec(token);
    if (m) {
      out[m[2]] = m[1] === '';
    }
  }
  return out;
}

// Only the format's own options, in table order, and only those whose state differs from the default.
export function formatOpts(options: Option[], state: Record<string, boolean>): string {
  return options
    .filter((o) => (state[o.id] ?? o.default) !== o.default)
    .map((o) => (state[o.id] ? o.id : `-${o.id}`))
    .join(',');
}

// One 0/1 character per option, in order; the key into a format's `variants` map.
export function variantKey(options: Option[], state: Record<string, boolean>): string {
  return options.map((o) => ((state[o.id] ?? o.default) ? '1' : '0')).join('');
}

export function groupedOptions(options: Option[]): {group: string; options: Option[]}[] {
  return GROUP_ORDER.map((g) => ({group: g, options: options.filter((o) => o.group === g)})).filter(
    (g) => g.options.length > 0,
  );
}
