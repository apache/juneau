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
# ***************************************************************************************************************************
"""Tests for capture-hero-samples.py: Example definitions, result parsing and the file writer (no Maven or Java needed)."""

import base64
import json
import re

import pytest
from conftest import load_script

cap = load_script('capture-hero-samples.py')


def entry(fid='Json', output='x', error=None):
    return {'id': fid, 'label': fid.upper(), 'group': 'core', 'call': 'Json.of(x)',
            'language': 'json', 'binary': False, 'output': output, 'error': error}


def b64(s):
    return base64.b64encode(s.encode('utf-8') if isinstance(s, str) else s).decode()


IDS = ['record', 'bean', 'list', 'beanlist', 'map', 'beanmap', 'nulls', 'misc', 'numbers', 'arrays', 'annotated',
       'polymorphic', 'swaps']


def test_example_ids_are_the_thirteen_in_drop_down_order():
    assert [e['id'] for e in cap.EXAMPLES] == IDS


def test_examples_page_lists_the_same_examples_in_the_same_order():
    page = (cap.DOCS / 'src/pages/examples.tsx').read_text()
    listed = re.findall(r"\{id: '(\w+)', label: '([^']+)'\}", page)
    assert listed == [(e['id'], e['label']) for e in cap.EXAMPLES]
    assert all(f"import('@site/src/data/examples/{i}.json')" in page for i in IDS)


def test_misc_label_no_longer_claims_null_and_list_avoids_immutable_collections():
    by_id = {e['id']: e for e in cap.EXAMPLES}
    assert 'null' not in by_id['misc']['label'].lower()
    assert 'List.of' not in by_id['list']['input'] and 'new ArrayList<>()' in by_id['list']['input']


def test_java_decls_makes_abstract_and_plain_classes_static():
    out = cap.java_decls('abstract class A {}\n\nclass B {\n\tclass Inner {}\n}\n\nrecord R() {}\n\nenum E { X }')
    assert 'public static abstract class A' in out and 'public static class B' in out
    assert '\tclass Inner' in out and 'public static record R' in out and 'public static enum E' in out


def test_generated_program_imports_what_the_examples_use():
    java = cap.build_java()
    for imp in ('java.math.*', 'org.apache.juneau.commons.bean.BeanProp', 'org.apache.juneau.marshall.Marshalled',
                'org.apache.juneau.marshall.swap.spi.StringSwap'):
        assert f'import {imp};' in java
    assert java.count('Ex_') >= 2 * (len(IDS) - 1)


def test_each_example_has_label_and_java_input():
    for e in cap.EXAMPLES:
        assert e['label'] and e['input'].strip() and e['expr'] and e['event']


def test_input_contains_the_declarations_and_the_setup():
    for e in cap.EXAMPLES:
        for line in (e['decls'] + '\n' + e['setup']).splitlines():
            if line.strip():
                assert line in e['input']


def test_record_example_keeps_the_hero_call():
    rec = cap.EXAMPLES[0]
    assert rec['input'] == 'record Person(String name, int age) {}'
    assert cap.call_text('Json', rec['expr'], None) == 'Json.of(new Person("Ada", 36))'


def test_validate_accepts_output_xor_error():
    ex = {'id': 'bean', 'label': 'B', 'input': 'class A {}', 'formats': [entry('Json'), entry('Xml', output='', error='boom')]}
    assert cap.validate_example(ex, ['Json', 'Xml']) == []


def test_validate_flags_missing_format():
    ex = {'id': 'bean', 'label': 'B', 'input': 'i', 'formats': [entry('Json')]}
    assert any('Xml' in p for p in cap.validate_example(ex, ['Json', 'Xml']))


def test_validate_flags_output_and_error_together():
    ex = {'id': 'bean', 'label': 'B', 'input': 'i', 'formats': [entry('Json', output='x', error='boom')]}
    assert cap.validate_example(ex, ['Json'])


def test_validate_flags_neither_output_nor_error():
    ex = {'id': 'bean', 'label': 'B', 'input': 'i', 'formats': [entry('Json', output='')]}
    assert cap.validate_example(ex, ['Json'])


def test_validate_flags_blank_example_fields():
    ex = {'id': '', 'label': '', 'input': ' ', 'formats': [entry('Json')]}
    assert len(cap.validate_example(ex, ['Json'])) >= 3


def test_call_text_uses_the_example_expression():
    assert cap.call_text('Json', 'new Person("Ada", 36)', None) == 'Json.of(new Person("Ada", 36))'
    assert cap.call_text('SSE', 'p', 'override') == 'override'


def test_sse_call_wraps_the_json_of_the_example():
    assert cap.sse_call('person', 'person') == 'Sse.of(new SseEvent("person", Json.of(person)))'


def test_parse_lines_reads_text_binary_and_error_rows():
    out = '\n'.join([
        'record\tJSON\tT\t' + b64('{"a":1}\n'),
        'record\tCBOR\tB\t' + b64(b'\xa1\x61'),
        'record\tXML\tE\t' + b64('IllegalStateException: nope'),
    ]) + '\n'
    rows = cap.parse_lines(out)
    assert rows['record']['JSON'] == ('T', b'{"a":1}\n')
    assert rows['record']['CBOR'] == ('B', b'\xa1\x61')
    assert rows['record']['XML'] == ('E', b'IllegalStateException: nope')


def test_parse_lines_rejects_a_malformed_line():
    with pytest.raises(ValueError):
        cap.parse_lines('record\tJSON\tT\n')
    with pytest.raises(ValueError):
        cap.parse_lines('record\tJSON\tQ\t' + b64('x') + '\n')


LABELS = ['JSON', 'XML']


def all_rows(overrides=None):
    rows = {e['id']: {'JSON': ('T', b'{"x":1}\n'), 'XML': ('T', b'<x>1</x>\n')} for e in cap.EXAMPLES}
    for (ex, label), v in (overrides or {}).items():
        rows[ex][label] = v
    return rows


def test_write_outputs_writes_one_file_per_example_and_a_hero_without_error_key(tmp_path):
    hero = tmp_path / 'hero.json'
    out = tmp_path / 'examples'
    rows = all_rows({('bean', 'XML'): ('E', b'Boom: no')})
    summary = cap.write_outputs(rows, LABELS, out, hero)
    assert sorted(p.name for p in out.iterdir()) == sorted(f'{i}.json' for i in IDS)
    heroes = json.loads(hero.read_text())
    assert [h['id'] for h in heroes] == ['Json', 'Xml']
    assert all('error' not in h for h in heroes)
    assert list(heroes[0].keys()) == ['id', 'label', 'group', 'call', 'language', 'binary', 'output']
    bean = json.loads((out / 'bean.json').read_text())
    xml = bean['formats'][1]
    assert xml['error'] == 'Boom: no' and xml['output'] == '' and xml['language'] == 'text'
    assert bean['formats'][0]['error'] is None and bean['formats'][0]['output'] == '{"x":1}'
    assert summary['bean'] == (2, 1)


def test_write_outputs_aborts_on_a_record_error(tmp_path):
    hero, out = tmp_path / 'hero.json', tmp_path / 'examples'
    with pytest.raises(SystemExit):
        cap.write_outputs(all_rows({('record', 'XML'): ('E', b'Boom: no')}), LABELS, out, hero)
    assert not hero.exists() and not out.exists()


def test_write_outputs_aborts_on_a_missing_badge_format(tmp_path):
    hero, out = tmp_path / 'hero.json', tmp_path / 'examples'
    rows = all_rows()
    del rows['list']['XML']
    with pytest.raises(SystemExit):
        cap.write_outputs(rows, LABELS, out, hero)
    assert not hero.exists() and not out.exists()


def test_write_outputs_hexdumps_binary(tmp_path):
    hero, out = tmp_path / 'hero.json', tmp_path / 'examples'
    cap.write_outputs(all_rows({('map', 'JSON'): ('B', bytes(range(100)))}), LABELS, out, hero)
    f = json.loads((out / 'map.json').read_text())['formats'][0]
    assert f['binary'] is True and f['language'] == 'text' and f['output'].endswith(' ...')
