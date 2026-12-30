#!/usr/bin/env python3
# ***************************************************************************************************************************
# * Licensed to the Apache Software Foundation (ASF) under one or more contributor license agreements.  See the NOTICE file *
# * distributed with this work for additional information regarding copyright ownership.  The ASF licenses this file        *
# * to you under the Apache License, Version 2.0 (the "License"); you may not use this file except in compliance            *
# * with the License.  You may obtain a copy of the License at                                                              *
# *                                                                                                                         *
# *  http://www.apache.org/licenses/LICENSE-2.0                                                                             *
# *                                                                                                                         *
# * Unless required by applicable law or agreed to in writing, software distributed under the License is distributed on an  *
# * "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.  See the License for the        *
# * specific language governing permissions and limitations under the License.                                              *
"""Regenerates src/data/hero-samples.json (the home-page hero) and src/data/examples/*.json (the /examples page).

See capture-hero-samples.md.
"""
import argparse
import base64
import json
import os
import re
import subprocess
import sys
import tempfile
from pathlib import Path

import binary_decoded as bd

DOCS = Path(__file__).resolve().parent.parent
MARSHALL_PAGE = DOCS / 'pages/topics/03.00.JuneauMarshall.md'
OUT = DOCS / 'src/data/hero-samples.json'
BADGE_RE = re.compile(r'<a href="[^"]+"><span className="badge\b[^>]*>([^<]+)</span></a>')
CORE_PKG, RDF_PKG = 'org.apache.juneau.marshall.marshaller', 'org.apache.juneau.marshall.jena.marshaller'

# Badge label -> (facade class, highlight language for the Output block).
FACADES = {
    'JSON': ('Json', 'json'), 'JSON5': ('Json5', 'json'), 'JSONL': ('Jsonl', 'json'), 'JSON5L': ('Json5l', 'json'),
    'JCS': ('Jcs', 'json'), 'XML': ('Xml', 'xml'), 'HTML': ('Html', 'html'), 'YAML': ('Yaml', 'yaml'),
    'TOML': ('Toml', 'toml'), 'HOCON': ('Hocon', 'text'), 'HJSON': ('Hjson', 'text'), 'INI': ('Ini', 'ini'),
    'CBOR': ('Cbor', 'text'), 'BSON': ('Bson', 'text'), 'MessagePack': ('MsgPack', 'text'),
    'Protobuf': ('Protobuf', 'text'), 'Prototext': ('Prototext', 'text'), 'UON': ('Uon', 'text'),
    'URL-Encoding': ('UrlEncoding', 'text'), 'OpenAPI': ('OpenApi', 'text'), 'CSV': ('Csv', 'text'),
    'Parquet': ('Parquet', 'text'), 'JavaProps': ('JavaProps', 'text'), 'Smile': ('Smile', 'text'),
    'Ion': ('Ion', 'text'), 'IonBinary': ('IonBinary', 'text'), 'Avro': ('Avro', 'text'), 'Markdown': ('Markdown', 'markdown'), 'MarkdownDoc': ('MarkdownDoc', 'markdown'),
    'SSE': ('Sse', 'text'), 'PlainText': ('PlainText', 'text'),
    'RDF/XML': ('RdfXml', 'xml'), 'RDF/XML-ABBREV': ('RdfXmlAbbrev', 'xml'), 'N-Triple': ('NTriple', 'text'),
    'N-Quads': ('NQuads', 'text'), 'N3': ('N3', 'text'), 'Turtle': ('Turtle', 'text'), 'TriG': ('TriG', 'text'),
    'TriX': ('TriX', 'xml'), 'JSON-LD': ('JsonLd', 'json'), 'RDF/JSON': ('RdfJson', 'json'),
    'RDF/Proto': ('RdfProto', 'text'), 'RDF/Thrift': ('RdfThrift', 'text'),
}
CORE_COUNT = 31
EXAMPLES_DIR = DOCS / 'src/data/examples'

PERSON = 'record Person(String name, int age) {}'
# Each Example: 'decls' are the Java declarations shown on the page (compiled as members of a holder class, with
# "public static" added to classes), 'setup' the statements that build the value, 'expr' the value's expression
# shown inside Format.of(...), 'event' the SSE event name.  'input' (what the page shows) is decls + setup.
# The record Example's declarations are members of HeroCapture itself (some formats, such as Avro, embed the class name
# in their output, so this keeps the hero data as it was); 'shares_decls' marks an Example that reuses them.
EXAMPLES = [
    {'id': 'record', 'label': 'Record', 'decls': PERSON, 'setup': '', 'expr': 'new Person("Ada", 36)', 'event': 'person', 'top_level': True},
    {'id': 'bean', 'label': 'Bean with nested bean',
     'decls': 'class Address {\n\tpublic String street;\n\tpublic String city;\n}\n\n'
              'class Person {\n\tpublic String name;\n\tpublic int age;\n\tpublic Address address;\n}',
     'setup': 'Address address = new Address();\naddress.street = "12 Analytical Way";\naddress.city = "London";\n'
              'Person person = new Person();\nperson.name = "Ada";\nperson.age = 36;\nperson.address = address;',
     'expr': 'person', 'event': 'person'},
    {'id': 'list', 'label': 'List of records', 'decls': PERSON, 'shares_decls': True,
     'setup': 'List<Person> people = new ArrayList<>();\npeople.add(new Person("Ada", 36));\npeople.add(new Person("Alan", 41));',
     'expr': 'people', 'event': 'people'},
    {'id': 'beanlist', 'label': 'List of beans',
     'decls': 'class Person {\n\tpublic String name;\n\tpublic int age;\n\tpublic String city;\n}',
     'setup': 'Person ada = new Person();\nada.name = "Ada";\nada.age = 36;\nada.city = "London";\n'
              'Person alan = new Person();\nalan.name = "Alan";\nalan.age = 41;\nalan.city = "Manchester";\n'
              'List<Person> people = new ArrayList<>();\npeople.add(ada);\npeople.add(alan);',
     'expr': 'people', 'event': 'people'},
    {'id': 'map', 'label': 'Map of String to Integer', 'decls': '',
     'setup': 'Map<String,Integer> scores = new LinkedHashMap<>();\nscores.put("Ada", 36);\nscores.put("Alan", 41);\nscores.put("Grace", 85);',
     'expr': 'scores', 'event': 'scores'},
    {'id': 'beanmap', 'label': 'Map of Integer to bean',
     'decls': 'class Point {\n\tpublic int x;\n\tpublic int y;\n}',
     'setup': 'Point origin = new Point();\nPoint corner = new Point();\ncorner.x = 4;\ncorner.y = 3;\n'
              'Map<Integer,Point> points = new LinkedHashMap<>();\npoints.put(1, origin);\npoints.put(2, corner);',
     'expr': 'points', 'event': 'points'},
    {'id': 'nulls', 'label': 'Nulls and empty values',
     'decls': 'class Profile {\n\tpublic String name;\n\tpublic String email;\n\tpublic String bio;\n'
              '\tpublic List<String> tags;\n\tpublic Map<String,String> attributes;\n}',
     'setup': 'Profile profile = new Profile();\nprofile.name = "Ada";\nprofile.email = null;\nprofile.bio = "";\n'
              'profile.tags = new ArrayList<>();\nprofile.attributes = new LinkedHashMap<>();',
     'expr': 'profile', 'event': 'profile'},
    {'id': 'misc', 'label': 'Dates, enum and Optional',
     'decls': 'enum Status { ACTIVE, SUSPENDED }\n\n'
              'class Item {\n\tpublic String name;\n\tpublic LocalDate created;\n\tpublic Instant updated;\n'
              '\tpublic Status status;\n\tpublic Optional<String> nickname;\n\tpublic String notes;\n}',
     'setup': 'Item item = new Item();\nitem.name = "Widget";\nitem.created = LocalDate.of(2026, 12, 28);\n'
              'item.updated = Instant.parse("2026-12-28T09:30:00Z");\nitem.status = Status.ACTIVE;\n'
              'item.nickname = Optional.of("w");\nitem.notes = null;',
     'expr': 'item', 'event': 'item'},
    {'id': 'numbers', 'label': 'Large numbers and special values',
     'decls': 'class Measurements {\n\tpublic BigDecimal price;\n\tpublic BigInteger huge;\n\tpublic long max;\n'
              '\tpublic double notANumber;\n\tpublic double infinity;\n}',
     'setup': 'Measurements m = new Measurements();\nm.price = new BigDecimal("19.99");\n'
              'm.huge = new BigInteger("123456789012345678901234567890");\nm.max = Long.MAX_VALUE;\n'
              'm.notANumber = Double.NaN;\nm.infinity = Double.POSITIVE_INFINITY;',
     'expr': 'm', 'event': 'measurements'},
    {'id': 'arrays', 'label': 'Arrays and binary',
     'decls': 'class Frame {\n\tpublic byte[] data;\n\tpublic int[][] matrix;\n\tpublic String[] names;\n}',
     'setup': 'Frame frame = new Frame();\nframe.data = new byte[] {72, 105, 33};\n'
              'frame.matrix = new int[][] {{1, 2}, {3, 4}};\nframe.names = new String[] {"Ada", "Alan"};',
     'expr': 'frame', 'event': 'frame'},
    {'id': 'annotated', 'label': 'Bean reshaped by annotations',
     'decls': '@BeanType(properties = "id,title,done")\nclass Task {\n\tpublic String title;\n'
              '\t@BeanProp(name = "id")\n\tpublic int number;\n\tpublic boolean done;\n'
              '\t@BeanIgnore\n\tpublic String internalNote;\n}',
     'setup': 'Task task = new Task();\ntask.title = "Write the docs";\ntask.number = 7;\ntask.done = false;\n'
              'task.internalNote = "not for export";',
     'expr': 'task', 'event': 'task'},
    {'id': 'polymorphic', 'label': 'Polymorphic beans',
     'decls': '@Marshalled(dictionary = {Cat.class, Dog.class})\nabstract class Pet {\n\tpublic String name;\n}\n\n'
              '@Marshalled(typeName = "cat")\nclass Cat extends Pet {\n\tpublic boolean indoor;\n}\n\n'
              '@Marshalled(typeName = "dog")\nclass Dog extends Pet {\n\tpublic int barkVolume;\n}',
     'setup': 'Cat cat = new Cat();\ncat.name = "Tom";\ncat.indoor = true;\n'
              'Dog dog = new Dog();\ndog.name = "Rex";\ndog.barkVolume = 8;\n'
              'List<Pet> pets = new ArrayList<>();\npets.add(cat);\npets.add(dog);',
     'expr': 'pets', 'event': 'pets'},
    {'id': 'swaps', 'label': 'Class with a custom swap',
     'decls': '@Swap(MoneySwap.class)\nclass Money {\n\tpublic final int cents;\n\n\tpublic Money(int cents) {\n\t\tthis.cents = cents;\n\t}\n}\n\n'
              'class MoneySwap extends StringSwap<Money> {\n\t@Override\n'
              '\tpublic String swap(MarshallingSession session, Money money) {\n'
              '\t\treturn String.format("$%d.%02d", money.cents / 100, money.cents % 100);\n\t}\n}\n\n'
              'class Order {\n\tpublic String item;\n\tpublic Money price;\n}',
     'setup': 'Order order = new Order();\norder.item = "Widget";\norder.price = new Money(1999);',
     'expr': 'order', 'event': 'order'},
]
for _e in EXAMPLES:
    _e['input'] = '\n\n'.join(x for x in (_e['decls'], _e['setup']) if x)


def call_text(facade, expr, override):
    """The one-line call shown on the page: the override when the facade needs one, else Facade.of(expr)."""
    return override if override else f'{facade}.of({expr})'


def sse_call(expr, event):
    """Sse only serializes SseEvent objects, so it gets the Json of the value as the event data."""
    return f'Sse.of(new SseEvent("{event}", Json.of({expr})))'


# 'facade': Json.create()...   'serializer': JsonSerializer.create()...   The ONE switch for the shown and run builder code.
ENTRY_STYLE = 'facade'
FACADE_PKG = CORE_PKG   # the facades of the option-capable formats are all core

OPTION_GROUPS = ['Layout', 'Quotes', 'Types and namespaces', 'Nulls and sorting']
# Table order = order of `options` in the data, of fragments in a call, and of ids in the page's opts= parameter.
# 'default' is the toggle's state in a facade's create() unless the format's `default` list adds it; 'on'/'off' are the chain
# fragments that move a toggle away from the facade default.
TOGGLES = [
    {'id': 'ws', 'label': 'Pretty print', 'group': 'Layout', 'default': False, 'on': '.ws()'},
    {'id': 'sq', 'label': 'Single quotes', 'group': 'Quotes', 'default': False, 'on': '.sq()'},
    {'id': 'keys', 'label': 'Unquoted keys', 'group': 'Quotes', 'default': True, 'off': None},
    {'id': 'strings', 'label': 'Unquoted strings', 'group': 'Quotes', 'default': True, 'off': None},
    {'id': 'types', 'label': 'Type names', 'group': 'Types and namespaces', 'default': False, 'on': '.addBeanTypes()'},
    {'id': 'ns', 'label': 'Namespaces', 'group': 'Types and namespaces', 'default': False, 'on': '.ns()'},
    {'id': 'nulls', 'label': 'Keep null properties', 'group': 'Nulls and sorting', 'default': False, 'on': '.keepNullProperties()'},
    {'id': 'trim', 'label': 'Trim empty collections and maps', 'group': 'Nulls and sorting', 'default': False,
     'on': '.trimEmptyCollections().trimEmptyMaps()'},
    {'id': 'sort', 'label': 'Sort properties', 'group': 'Nulls and sorting', 'default': True, 'off': '.unsortedProperties()'},
    {'id': 'sortcm', 'label': 'Sort collections and maps', 'group': 'Nulls and sorting', 'default': False,
     'on': '.sortCollections().sortMaps()'},
]
TOGGLE = {t['id']: t for t in TOGGLES}


def create_entry(facade, serializer, qualified=False):
    """The expression that starts a builder, as shown on the page (qualified=False) or compiled into the capture program."""
    if ENTRY_STYLE == 'facade':
        return f'{FACADE_PKG}.{facade}.create()' if qualified else f'{facade}.create()'
    return f'{serializer}.create()' if qualified else f'{serializer.rsplit(".", 1)[1]}.create()'


def builder_call(facade, serializer, fragments, expr):
    """The whole code line for a variant: the entry point, the toggle fragments, then build and write."""
    return f'{create_entry(facade, serializer)}{"".join(fragments)}.build().write({expr})'


def _fmt(ser, toggles, default=(), frag=None):
    """A format's entry. `default` adds the toggles the facade's output has ON beyond those that are ON in every facade
    (sort); create() starts from the facade default, so a fragment is only ever the difference from that default."""
    on = {t for t in toggles if TOGGLE[t]['default']}
    return {'ser': f'org.apache.juneau.marshall.{ser}', 'toggles': toggles, 'default': on | set(default), 'frag': frag or {}}


_DATA = ['types', 'nulls', 'trim', 'sort', 'sortcm']
_WS_OFF = {('ws', False): '.useWhitespace(false).compact()'}   # HOCON and HJSON are whitespace-on in the facade default
# Candidate toggles per option-capable format, keyed by badge label. 'default' lists the toggles that are ON in the facade's
# output (and so in its create()); 'frag' overrides the fragment that moves a toggle off its default. Formats not listed here have no options.
FORMAT_OPTIONS = {
    'JSON': _fmt('json.JsonSerializer', ['ws', 'sq'] + _DATA),
    'JSON5': _fmt('json5.Json5Serializer', ['ws', 'sq'] + _DATA, default=['sq'],
                  frag={('sq', False): ".quoteCharOverride('\"')"}),
    'JSONL': _fmt('jsonl.JsonlSerializer', ['sq'] + _DATA),
    # Json5l keeps double quotes unless json5Sugar() is called, so single quotes are an ordinary opt-in here.
    'JSON5L': _fmt('json5l.Json5lSerializer', ['sq'] + _DATA),
    'JCS': _fmt('jcs.JcsSerializer', ['nulls', 'trim', 'sortcm']),
    'XML': _fmt('xml.XmlSerializer', ['ws', 'sq', 'types', 'ns'] + _DATA[1:]),
    'HTML': _fmt('html.HtmlSerializer', ['ws', 'sq'] + _DATA),
    'YAML': _fmt('yaml.YamlSerializer', ['ws'] + _DATA),
    'TOML': _fmt('toml.TomlSerializer', ['ws'] + _DATA),
    'HOCON': _fmt('hocon.HoconSerializer', ['ws', 'keys', 'strings'] + _DATA, default=['ws', 'keys', 'strings'],
                  frag={**_WS_OFF, ('keys', False): '.useUnquotedKeys(false)',
                        ('strings', False): '.useUnquotedStrings(false)'}),
    'HJSON': _fmt('hjson.HjsonSerializer', ['ws', 'keys', 'strings'] + _DATA, default=['ws', 'keys', 'strings'],
                  frag={**_WS_OFF, ('keys', False): '.useQuotelessKeys(false)',
                        ('strings', False): '.useQuotelessStrings(false)'}),
    'INI': _fmt('ini.IniSerializer', ['ws'] + _DATA),
    'UON': _fmt('uon.UonSerializer', ['ws', 'sq'] + _DATA, default=['sq'],
                frag={('sq', False): ".quoteCharUon('\"')"}),
    'URL-Encoding': _fmt('urlencoding.UrlEncodingSerializer', ['ws', 'nulls', 'trim', 'sort', 'sortcm']),
    'CSV': _fmt('csv.CsvSerializer', ['ws', 'nulls', 'trim', 'sort', 'sortcm']),
    'Markdown': _fmt('markdown.MarkdownSerializer', ['ws', 'nulls', 'trim', 'sort', 'sortcm']),
    'MarkdownDoc': _fmt('markdown.MarkdownDocSerializer', ['ws', 'nulls', 'trim', 'sort', 'sortcm']),
}


def fragment(label, tid, state):
    """The builder-chain text that puts toggle `tid` into `state` for this format ('' when that is the facade's own state)."""
    spec = FORMAT_OPTIONS[label]
    if tid not in spec['toggles']:
        raise ValueError(f'{label}: {tid} is not a candidate toggle')
    if state == (tid in spec['default']):
        return ''
    if (tid, state) in spec['frag']:
        return spec['frag'][(tid, state)]
    text = TOGGLE[tid].get('on' if state else 'off')
    if not text:
        raise ValueError(f'{label}: no fragment for {tid}={state}')
    return text


def default_state(label, tid):
    return tid in FORMAT_OPTIONS[label]['default']


def mask_of(label, states):
    """Bitmask over the format's candidates (bit i = candidate i is ON); toggles missing from `states` take their default."""
    m = 0
    for i, tid in enumerate(FORMAT_OPTIONS[label]['toggles']):
        if states.get(tid, default_state(label, tid)):
            m |= 1 << i
    return m


def default_mask(label):
    return mask_of(label, {})


def variant_call(label, states, facade_call, expr):
    """The code line for a state: the facade call when every candidate is at its default, else the builder chain
    (fragments for ALL candidates in table order; those at the facade default contribute nothing)."""
    toggles = FORMAT_OPTIONS[label]['toggles']
    if all(states.get(t, default_state(label, t)) == default_state(label, t) for t in toggles):
        return facade_call
    frags = [fragment(label, t, states.get(t, default_state(label, t))) for t in toggles]
    return builder_call(FACADES[label][0], FORMAT_OPTIONS[label]['ser'], frags, expr)


MAX_RELEVANT = 6


def probe_masks(label):
    """Masks to capture first: the defaults and each candidate switched alone."""
    d = default_mask(label)
    return [d] + [d ^ (1 << i) for i in range(len(FORMAT_OPTIONS[label]['toggles']))]


def relevant_toggles(label, results):
    """Candidate ids (table order) whose single switch gives a different result (output or error) than the defaults."""
    d = default_mask(label)
    return [tid for i, tid in enumerate(FORMAT_OPTIONS[label]['toggles']) if results[d ^ (1 << i)] != results[d]]


def baseline_key(label, relevant):
    return ''.join('1' if default_state(label, t) else '0' for t in relevant)


def variant_key(label, relevant, states):
    return ''.join('1' if states.get(t, default_state(label, t)) else '0' for t in relevant)


def variant_masks(label, relevant):
    """(key, mask) for the cross product of the relevant toggles; every other candidate stays at its default."""
    out = []
    for n in range(1 << len(relevant)):
        states = {t: bool(n >> (len(relevant) - 1 - i) & 1) for i, t in enumerate(relevant)}
        out.append((variant_key(label, relevant, states), mask_of(label, states)))
    return out


def check_cap(ex_id, label, relevant):
    if len(relevant) > MAX_RELEVANT:
        sys.exit(f'capture failed: {ex_id}/{label} has {len(relevant)} relevant toggles (max {MAX_RELEVANT}); '
                 f'drop one for this format in FORMAT_OPTIONS: {relevant}')


MAX_FILE_BYTES = 300 * 1024
WARN_FILE_BYTES = 150 * 1024


def size_status(n):
    return 'fail' if n > MAX_FILE_BYTES else 'warn' if n > WARN_FILE_BYTES else 'ok'


def pool_results(items):
    """(pool, indices): identical (call, output, error) triples are stored once."""
    pool, seen, idx = [], {}, []
    for r in items:
        k = (r['call'], r['output'], r['error'])
        if k not in seen:
            seen[k] = len(pool)
            pool.append(r)
        idx.append(seen[k])
    return pool, idx


def result_entry(kind, raw, call):
    return {'call': call, 'output': raw.decode('utf-8').rstrip('\n') if kind == 'T' else '',
            'error': raw.decode('utf-8') if kind == 'E' else None}


def build_option_block(label, relevant, results, facade_call, expr):
    """options + variants + results for one cell. `results` maps each variant mask to (kind, bytes)."""
    pairs = variant_masks(label, relevant)
    items = []
    for key, mask in pairs:
        states = {t: key[i] == '1' for i, t in enumerate(relevant)}
        kind, raw = results[mask]
        items.append(result_entry(kind, raw, variant_call(label, states, facade_call, expr)))
    pool, idx = pool_results(items)
    return {'options': [{'id': t, 'label': TOGGLE[t]['label'], 'group': TOGGLE[t]['group'], 'default': default_state(label, t)}
                        for t in relevant],
            'variants': {key: idx[n] for n, (key, _) in enumerate(pairs)},
            'results': pool}


def validate_options(ex_id, f):
    """The data-shape problems of one format entry's options block (a second check of the visibility rule)."""
    where, fid = ex_id, f['id']
    opts, variants, results = f['options'], f.get('variants', {}), f.get('results', [])
    problems = []
    for key, idx in variants.items():
        if len(key) != len(opts) or set(key) - {'0', '1'}:
            problems.append(f'{where}/{fid}: variant key {key!r} does not have one 0/1 per option ({len(opts)})')
        if not isinstance(idx, int) or not 0 <= idx < len(results):
            problems.append(f'{where}/{fid}: variant {key!r} points outside the results pool')
    for n, r in enumerate(results):
        if bool(r.get('output')) == bool(r.get('error')):
            problems.append(f'{where}/{fid}: result {n} needs exactly one of output or error')
    if problems:
        return problems
    base = ''.join('1' if o['default'] else '0' for o in opts)
    if base not in variants:
        return [f'{where}/{fid}: the baseline key {base!r} is missing']
    b = results[variants[base]]
    if (b['call'], b['output'], b['error']) != (f['call'], f['output'], f['error']):
        problems.append(f'{where}/{fid}: the baseline result differs from the entry itself')
    # Every stored toggle must change the result in at least one pair of variants that differ only in that toggle.
    for i, o in enumerate(opts):
        def shows(key):
            other = key[:i] + ('0' if key[i] == '1' else '1') + key[i + 1:]
            if other not in variants:
                return False
            a, c = results[variants[key]], results[variants[other]]
            return (a['output'], a['error']) != (c['output'], c['error'])
        if not any(shows(k) for k in variants):
            problems.append(f"{where}/{fid}: option {o['id']} never changes the result")
    return problems


def validate_binary(ex_id, f):
    """Problems of a binary entry: the hex must be whole bytes and any trace must tile exactly those bytes."""
    name, hex_text, trace = f"{ex_id}/{f['id']}", f.get('hex', ''), f.get('trace')
    if not re.fullmatch(r'(?:[0-9a-f]{2})+', hex_text):
        return [f'{name}: hex is missing or not whole lowercase bytes']
    if trace is None:
        return []
    pos = 0
    for row in trace['segments']:
        if len(row) != len(SEGMENT_KEYS) or row[0] != pos or row[1] <= 0:
            return [f'{name}: trace segment {row[:3]} does not start at byte {pos}']
        pos += row[1]
    return [] if pos == len(hex_text) // 2 else [f'{name}: trace covers {pos} bytes but the hex has {len(hex_text) // 2}']


def validate_example(ex, badge_ids):
    """Return the data-shape problems of one Example file's content (empty when it is fine)."""
    problems = []
    for key in ('id', 'label', 'input'):
        if not str(ex.get(key, '')).strip():
            problems.append(f"{ex.get('id') or '?'}: empty {key}")
    by_id = {f['id']: f for f in ex.get('formats', [])}
    for fid in badge_ids:
        f = by_id.get(fid)
        if f is None:
            problems.append(f"{ex.get('id')}: no entry for format {fid}")
            continue
        has_out, has_err = bool(f.get('output')), bool(f.get('error'))
        if has_out == has_err:
            problems.append(f"{ex.get('id')}/{fid}: needs exactly one of output or error (output={has_out}, error={has_err})")
        if f.get('options'):
            problems += validate_options(ex.get('id'), f)
        if f.get('binary'):
            problems += validate_binary(ex.get('id'), f)
    return problems


JAVA = r"""
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.math.*;
import java.time.*;
import java.util.*;
import org.apache.juneau.commons.bean.BeanIgnore;
import org.apache.juneau.commons.bean.BeanProp;
import org.apache.juneau.commons.bean.BeanType;
import org.apache.juneau.marshall.Marshalled;
import org.apache.juneau.marshall.MarshallingSession;
import org.apache.juneau.marshall.Swap;
import org.apache.juneau.marshall.swap.spi.StringSwap;

public class HeroCapture {
@HOLDERS@
	static void run(String id, String event, Object value, String[] specs) throws Exception {
		for (String spec : specs) {
			String[] p = spec.split(":");
			Object arg = p[1].equals("SSE")
				? new org.apache.juneau.marshall.sse.SseEvent(event, org.apache.juneau.marshall.marshaller.Json.of(value))
				: value;
			String kind;
			byte[] b;
			try {
				Object o = Class.forName(p[0]).getMethod("of", Object.class).invoke(null, arg);
				kind = o instanceof byte[] ? "B" : "T";
				b = o instanceof byte[] ? (byte[]) o : ((String) o).getBytes("UTF-8");
			} catch (InvocationTargetException e) {
				kind = "E";
				b = describe(e.getCause() == null ? e : e.getCause()).getBytes("UTF-8");
			} catch (RuntimeException e) {
				kind = "E";
				b = describe(e).getBytes("UTF-8");
			}
			System.out.println(id + "\t" + p[1] + "\t" + kind + "\t" + Base64.getEncoder().encodeToString(b));
			if (kind.equals("B")) {
				// The serializer's own byte-by-byte report, as JSON; a format without one prints nothing here.
				try {
					Object t = Class.forName(p[0]).getMethod("annotate", Object.class).invoke(null, arg);
					String json = (String) t.getClass().getMethod("toJson").invoke(t);
					System.out.println(id + "\t" + p[1] + "\tA\t" + Base64.getEncoder().encodeToString(json.getBytes("UTF-8")));
				} catch (NoSuchMethodException | InvocationTargetException e) {
					// no annotate output for this format (or this value): Hex view only
				}
			}
		}
		for (String[] q : REQUESTS.getOrDefault(id, List.of())) {
			String kind;
			byte[] b;
			try {
				b = option(q[0], value, Integer.parseInt(q[1])).getBytes("UTF-8");
				kind = "T";
			} catch (Exception e) {
				kind = "E";
				b = describe(e).getBytes("UTF-8");
			}
			System.out.println(id + "\t" + q[0] + "\t" + q[1] + "\t" + kind + "\t" + Base64.getEncoder().encodeToString(b));
		}
	}

	static final Map<String, List<String[]>> REQUESTS = new HashMap<>();

	static void loadRequests() throws Exception {
		String f = System.getProperty("hero.requests");
		if (f == null) {
			return;
		}
		for (String line : java.nio.file.Files.readAllLines(java.nio.file.Paths.get(f))) {
			if (!line.isEmpty()) {
				String[] q = line.split("\t");
				REQUESTS.computeIfAbsent(q[0], k -> new ArrayList<>()).add(new String[] {q[1], q[2]});
			}
		}
	}

@OPTIONS@

	static String describe(Throwable t) {
		String m = String.valueOf(t.getMessage()).split("\\R")[0];
		String s = t.getClass().getSimpleName() + ": " + m;
		return s.length() > 200 ? s.substring(0, 200) : s;
	}

	public static void main(String[] a) throws Exception {
		loadRequests();
@CALLS@
	}
}
"""


def java_decls(decls):
    """The declarations as compilable members: classes become public static (records and enums are implicitly static)."""
    return re.sub(r'(?m)^((?:abstract )?)class\b', r'public static \1class', re.sub(r'(?m)^(record|enum)\b', r'public static \1', decls))


def build_java():
    holders, calls = [], []
    for e in EXAMPLES:
        indent = '\t' if e.get('top_level') else '\t\t'
        decls = '' if e.get('shares_decls') else '\n'.join(indent + l if l else l for l in java_decls(e['decls']).splitlines())
        setup = '\n'.join(indent + '\t' + l for l in e['setup'].splitlines())
        method = f"{indent}static Object value() {{\n{setup}\n{indent}\treturn {e['expr']};\n{indent}}}"
        if e.get('top_level'):
            holders.append(f"{decls}\n{method.replace('value()', 'value_' + e['id'] + '()', 1)}\n")
            calls.append(f'\t\trun("{e["id"]}", "{e["event"]}", value_{e["id"]}(), a);')
        else:
            name = 'Ex_' + e['id']
            holders.append(f"\tpublic static class {name} {{\n{decls}\n{method}\n\t}}\n")
            calls.append(f'\t\trun("{e["id"]}", "{e["event"]}", {name}.value(), a);')
    return JAVA.replace('@HOLDERS@', '\n'.join(holders)).replace('@OPTIONS@', java_options()).replace('@CALLS@', '\n'.join(calls))


def java_options():
    """The generated `option(label, value, mask)` method: one case per option-capable format, built from the same fragment
    table as the displayed calls so the Java that runs and the code line shown cannot disagree."""
    cases = []
    for label, spec in FORMAT_OPTIONS.items():
        facade, ser = FACADES[label][0], spec['ser']
        lines = [f'\t\t\tcase "{label}": {{', f'\t\t\t\tvar b = {create_entry(facade, ser, qualified=True)};']
        for i, tid in enumerate(spec['toggles']):
            on, off = fragment(label, tid, True), fragment(label, tid, False)
            bit = 1 << i
            if on and off:
                lines.append(f'\t\t\t\tif ((m & {bit}) != 0) {{ b{on}; }} else {{ b{off}; }}')
            elif on:
                lines.append(f'\t\t\t\tif ((m & {bit}) != 0) {{ b{on}; }}')
            elif off:
                lines.append(f'\t\t\t\tif ((m & {bit}) == 0) {{ b{off}; }}')
        lines += ['\t\t\t\treturn b.build().write(v);', '\t\t\t}']
        cases.append('\n'.join(lines))
    return ('\tstatic String option(String label, Object v, int m) throws Exception {\n\t\tswitch (label) {\n'
            + '\n'.join(cases) + '\n\t\t\tdefault: throw new IllegalArgumentException(label);\n\t\t}\n\t}\n')


def classpath(args):
    if args.classpath_file:
        return Path(args.classpath_file).read_text().strip()
    out = Path(tempfile.gettempdir(), 'hero-cp.txt')
    lock = Path.home() / 'agents/skills/juneau-worktrees/juneau-mvn-lock.sh'
    rdf = Path(args.juneau_root, 'juneau-core/juneau-marshall-rdf')
    env = dict(os.environ, JAVA_HOME=str(Path.home() / 'jdk/default'))
    subprocess.run([str(lock), 'mvn', '-o', '-q', 'dependency:build-classpath', f'-Dmdep.outputFile={out}'],
                   cwd=rdf, env=env, check=True)
    return out.read_text().strip()


def hexdump(b, limit=96):
    s = ' '.join(f'{x:02x}' for x in b[:limit])
    return s + (' ...' if len(b) > limit else '')


def parse_lines(stdout):
    """Parse the Java program's output into {example id: {badge label: (kind, bytes)}}; raise ValueError on a bad line.

    The 5-column option rows are read by parse_option_rows and skipped here."""
    rows = {}
    for n, line in enumerate(stdout.splitlines(), 1):
        parts = line.split('\t')
        if len(parts) == 5:
            continue
        if len(parts) != 4 or parts[2] not in ('T', 'B', 'E', 'A'):
            raise ValueError(f'malformed capture line {n}: {line[:80]!r}')
        ex_id, label, kind, b64 = parts
        if kind == 'A':
            continue
        rows.setdefault(ex_id, {})[label] = (kind, base64.b64decode(b64))
    return rows


def parse_traces(stdout):
    """{example id: {badge label: AnnotatedBinary JSON object}} from the 'A' rows (the serializers' own annotate output)."""
    out = {}
    for n, line in enumerate(stdout.splitlines(), 1):
        parts = line.split('\t')
        if len(parts) == 4 and parts[2] == 'A':
            try:
                out.setdefault(parts[0], {})[parts[1]] = json.loads(base64.b64decode(parts[3]))
            except ValueError as e:
                raise ValueError(f'malformed trace line {n}: {e}') from e
    return out


def parse_option_rows(stdout):
    """{example id: {badge label: {mask: (kind, bytes)}}} from the 5-column option rows only; ValueError on a bad one."""
    out = {}
    for n, line in enumerate(stdout.splitlines(), 1):
        parts = line.split('\t')
        if len(parts) != 5:
            continue
        ex_id, label, mask, kind, b64 = parts
        if not mask.isdigit() or kind not in ('T', 'E'):
            raise ValueError(f'malformed option line {n}: {line[:80]!r}')
        out.setdefault(ex_id, {}).setdefault(label, {})[int(mask)] = (kind, base64.b64decode(b64))
    return out


def request_lines(masks_by_label, example_ids):
    """The requests file for the first pass: every given mask of every option cell (examples outer, labels in table order)."""
    return ''.join(f'{ex}\t{label}\t{m}\n' for ex in example_ids for label in FORMAT_OPTIONS for m in masks_by_label.get(label, []))


def variant_request_lines(relevant_by_cell):
    """The requests file for the second pass: the cross product of each cell's relevant toggles."""
    return ''.join(f'{ex}\t{label}\t{m}\n' for (ex, label), relevant in relevant_by_cell.items()
                   for _, m in variant_masks(label, relevant))


def _normalized(kind, raw):
    return kind, raw.decode('utf-8').rstrip('\n') if kind == 'T' else raw.decode('utf-8')


def check_defaults(rows, probe):
    """Self-check: each cell's default-state variant must equal the facade output (catches a wrong default entry)."""
    for ex_id, cells in probe.items():
        for label, results in cells.items():
            facade, variant = rows[ex_id][label], results[default_mask(label)]
            if _normalized(*facade) != _normalized(*variant):
                sys.exit(f'capture failed: {ex_id}/{label}: the default-state variant differs from the facade output\n'
                         f'  facade : {_normalized(*facade)[1][:80]!r}\n  variant: {_normalized(*variant)[1][:80]!r}')


SEGMENT_KEYS = ('offset', 'length', 'depth', 'kind', 'role', 'detail', 'label', 'value')


def binary_views(raw, trace):
    """The extra keys of a binary entry: 'hex' (every byte, compact lowercase hex) and, when the serializer reported one,
    'trace' (its segments as [offset, length, depth, kind, role, detail, label, value] rows) and 'decoded' (value text).

    The hex comes from the trace when there is one, so the bytes and their segments always belong together (Avro writes a
    random sync marker, so two runs give different bytes)."""
    if trace is None:
        return {'hex': raw.hex()}
    segments = [[s.get(k) for k in SEGMENT_KEYS] for s in trace['segments']]
    hex_text = trace['hex'].lower()
    views = {'hex': hex_text, 'trace': {'format': trace['format'], 'segments': segments}}
    decoded = bd.decoded_text(trace['format'], bytes.fromhex(hex_text), segments)
    if decoded is not None:
        views['decoded'] = decoded
    if trace['format'] == 'parquet':
        views['summary'] = bd.parquet_summary(segments)
    return views


def dump_example(ex):
    """The Example's JSON text: indented, but with each trace segment and summary row on one line to keep the diff readable."""
    marked = json.loads(json.dumps(ex))
    for f in marked['formats']:
        if 'trace' in f:
            f['trace']['segments'] = ['\x00' + json.dumps(r, ensure_ascii=False) + '\x00' for r in f['trace']['segments']]
        if 'summary' in f:
            f['summary'] = ['\x00' + json.dumps(r, ensure_ascii=False) + '\x00' for r in f['summary']]
    text = json.dumps(marked, indent=2, ensure_ascii=False)
    return re.sub(r'"\\u0000(.*?)\\u0000"', lambda m: json.loads('"' + m.group(1) + '"'), text) + '\n'


def build_example(ex, rows, labels, option_data=None, traces=None):
    """The content of one src/data/examples/<id>.json from the captured rows (a missing row is left out and fails validation)."""
    formats = []
    for i, label in enumerate(labels):
        row = rows.get(ex['id'], {}).get(label)
        if row is None:
            continue
        kind, raw = row
        cls, lang = FACADES[label]
        override = sse_call(ex['expr'], ex['event']) if label == 'SSE' else None
        entry = {'id': cls, 'label': label, 'group': 'core' if i < CORE_COUNT else 'rdf',
                 'call': call_text(cls, ex['expr'], override), 'language': lang if kind == 'T' else 'text',
                 'binary': kind == 'B', 'output': '', 'error': None}
        if kind == 'T':
            entry['output'] = raw.decode('utf-8').rstrip('\n')
        elif kind == 'B':
            entry['output'] = hexdump(raw)
            entry.update(binary_views(raw, (traces or {}).get(ex['id'], {}).get(label)))
        else:
            entry['error'] = raw.decode('utf-8')
        entry.update((option_data or {}).get(ex['id'], {}).get(label, {}))
        formats.append(entry)
    return {'id': ex['id'], 'label': ex['label'], 'input': ex['input'], 'formats': formats}


def write_outputs(rows, labels, out_dir, hero_path, option_data=None, traces=None):
    """Validate every Example, then write the Example files and the hero file; write nothing if anything is wrong.

    Returns {example id: (format count, error count)}."""
    built = [build_example(ex, rows, labels, option_data, traces) for ex in EXAMPLES]
    ids = [FACADES[l][0] for l in labels]
    problems = [p for b in built for p in validate_example(b, ids)]
    record = next(b for b in built if b['id'] == 'record')
    problems += [f"record/{f['id']}: the hero cannot show an error ({f['error']})" for f in record['formats'] if f['error']]
    texts = {b['id']: dump_example(b) for b in built}
    for ex_id, text in texts.items():
        size = len(text.encode('utf-8'))
        status = size_status(size)
        if status == 'fail':
            problems.append(f'{ex_id}.json is {size // 1024} KB, over the {MAX_FILE_BYTES // 1024} KB limit')
        elif status == 'warn':
            print(f'warning: {ex_id}.json is {size // 1024} KB (warn above {WARN_FILE_BYTES // 1024} KB)', file=sys.stderr)
    if problems:
        sys.exit('capture failed:\n  ' + '\n  '.join(problems))
    # The hero keeps its original keys (no 'error') so hero-samples.json stays byte-identical.
    hero = [{k: f[k] for k in ('id', 'label', 'group', 'call', 'language', 'binary', 'output')} for f in record['formats']]
    out_dir.mkdir(parents=True, exist_ok=True)
    for b in built:
        (out_dir / f"{b['id']}.json").write_text(texts[b['id']], encoding='utf-8')
    hero_path.write_text(json.dumps(hero, indent=2, ensure_ascii=False) + '\n', encoding='utf-8')
    return {b['id']: (len(b['formats']), sum(1 for f in b['formats'] if f['error'])) for b in built}


def run_java(src, cp, specs, requests_text, cwd):
    """Run the capture program once; a requests file (possibly empty) selects the option rows it also prints."""
    req = Path(cwd, 'requests.tsv')
    req.write_text(requests_text)
    java = Path.home() / 'jdk/default/bin/java'
    res = subprocess.run([str(java), '-cp', cp, f'-Dhero.requests={req}', str(src), *specs], capture_output=True, text=True, cwd=cwd)
    if res.returncode:
        sys.exit(res.stderr)
    return res.stdout


def main():
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument('--juneau-root', default=os.environ.get('JUNEAU_ROOT', str(Path.home() / 'git/apache/juneau')))
    ap.add_argument('--marshall-classes', help='directory of compiled juneau-marshall classes put ahead of the installed jars '
                    '(for annotate output that is not in the installed SNAPSHOT yet)')
    ap.add_argument('--classpath-file', help='file holding the classpath; default: build it with Maven')
    args = ap.parse_args()
    labels = BADGE_RE.findall(MARSHALL_PAGE.read_text(encoding='utf-8'))
    unknown = [l for l in labels if l not in FACADES]
    if unknown or len(labels) != len(FACADES):
        sys.exit(f'badge labels and FACADES disagree: unknown={unknown}, badges={len(labels)}, facades={len(FACADES)}')
    cp = classpath(args)
    jars = [str(j) for j in Path.home().glob('.m2/repository/org/apache/juneau/juneau-marshall*/10.0.0-SNAPSHOT/*-10.0.0-SNAPSHOT.jar')]
    cp = ':'.join(([args.marshall_classes] if args.marshall_classes else []) + [cp] + jars)
    specs = [f"{(CORE_PKG if i < CORE_COUNT else RDF_PKG)}.{FACADES[l][0]}:{l}" for i, l in enumerate(labels)]
    ids = [e['id'] for e in EXAMPLES]
    option_labels = [l for l in FORMAT_OPTIONS if l in labels]
    with tempfile.TemporaryDirectory() as d:
        src = Path(d, 'HeroCapture.java')
        src.write_text(build_java())
        # Pass A: the facade rows plus the defaults and each single switch of every option cell.
        out_a = run_java(src, cp, specs, request_lines({l: probe_masks(l) for l in option_labels}, ids), d)
        try:
            probe_rows, probe = parse_lines(out_a), parse_option_rows(out_a)
        except ValueError as e:
            sys.exit(str(e))
        check_defaults(probe_rows, probe)
        relevant_by_cell = {}
        for ex in EXAMPLES:
            for label in option_labels:
                relevant = relevant_toggles(label, probe[ex['id']][label])
                if relevant:
                    check_cap(ex['id'], label, relevant)
                    relevant_by_cell[(ex['id'], label)] = relevant
        # Pass B: the cross product of the relevant toggles of each cell.
        out_b = run_java(src, cp, specs, variant_request_lines(relevant_by_cell), d)
        # The facade rows come from this run, so they and the variants share one JVM (and one set of Object.toString() hashes).
        try:
            rows, variants, traces = parse_lines(out_b), parse_option_rows(out_b), parse_traces(out_b)
        except ValueError as e:
            sys.exit(str(e))
    option_data = {}
    for (ex_id, label), relevant in relevant_by_cell.items():
        ex = next(e for e in EXAMPLES if e['id'] == ex_id)
        facade_call = call_text(FACADES[label][0], ex['expr'], None)
        option_data.setdefault(ex_id, {})[label] = build_option_block(label, relevant, variants[ex_id][label], facade_call, ex['expr'])
    # The check that every stored toggle has a differing pair runs in validate_example (called by write_outputs).
    summary = write_outputs(rows, labels, EXAMPLES_DIR, OUT, option_data, traces)
    print(f'wrote {len(rows["record"])} samples to {OUT.relative_to(DOCS)}')
    for ex_id, (n, errs) in summary.items():
        cells = len(option_data.get(ex_id, {}))
        size = (EXAMPLES_DIR / f'{ex_id}.json').stat().st_size
        print(f'wrote {ex_id}.json ({n} formats, {errs} errors, {cells} option cells, {size / 1024:.0f} KB)')


if __name__ == '__main__':
    main()
