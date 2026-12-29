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
    page = (cap.DOCS / 'src/components/ExamplesExplorer/index.tsx').read_text()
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


# ---- options: toggle table, call template, per-format table ----

def test_toggle_table_ids_are_unique_and_in_the_documented_order():
    ids = [t['id'] for t in cap.TOGGLES]
    assert ids == ['ws', 'sq', 'keys', 'strings', 'types', 'ns', 'nulls', 'trim', 'sort', 'sortcm']
    assert len(set(ids)) == len(ids)
    assert {t['group'] for t in cap.TOGGLES} == set(cap.OPTION_GROUPS)
    assert cap.OPTION_GROUPS == ['Layout', 'Quotes', 'Types and namespaces', 'Nulls and sorting']


def test_create_entry_is_the_one_place_that_knows_the_entry_point(monkeypatch):
    monkeypatch.setattr(cap, 'ENTRY_STYLE', 'facade')
    assert cap.create_entry('Json', 'org.apache.juneau.marshall.json.JsonSerializer') == 'Json.create()'
    assert cap.create_entry('Json', 'org.apache.juneau.marshall.json.JsonSerializer', qualified=True) == \
        'org.apache.juneau.marshall.marshaller.Json.create()'
    monkeypatch.setattr(cap, 'ENTRY_STYLE', 'serializer')
    assert cap.create_entry('Json', 'org.apache.juneau.marshall.json.JsonSerializer') == 'JsonSerializer.create()'
    assert cap.create_entry('Json', 'org.apache.juneau.marshall.json.JsonSerializer', qualified=True) == \
        'org.apache.juneau.marshall.json.JsonSerializer.create()'


def test_builder_call_wraps_fragments_and_the_value_expression(monkeypatch):
    monkeypatch.setattr(cap, 'ENTRY_STYLE', 'facade')
    assert cap.builder_call('Json', 'org.apache.juneau.marshall.json.JsonSerializer', ['.ws()', '.sq()'], 'frame') == \
        'Json.create().ws().sq().build().write(frame)'
    assert cap.builder_call('Json', 'org.apache.juneau.marshall.json.JsonSerializer', [], 'frame') == \
        'Json.create().build().write(frame)'


def test_every_option_format_is_a_real_badge_with_known_toggles_in_table_order():
    order = [t['id'] for t in cap.TOGGLES]
    assert len(cap.FORMAT_OPTIONS) == 17
    for label, spec in cap.FORMAT_OPTIONS.items():
        assert label in cap.FACADES and cap.FACADES[label][0] in spec['ser']
        assert spec['toggles'] == [i for i in order if i in spec['toggles']], label
        assert set(spec.get('default', ())) <= set(spec['toggles']), label


def test_formats_outside_the_option_scope_have_no_options():
    for label in ('CBOR', 'BSON', 'MessagePack', 'Protobuf', 'Avro', 'Parquet', 'JavaProps', 'Ion', 'SSE', 'PlainText',
                  'OpenAPI', 'RDF/XML', 'Turtle'):
        assert label not in cap.FORMAT_OPTIONS


def test_candidate_lists_follow_the_spec_table():
    f = cap.FORMAT_OPTIONS
    assert f['JSON']['toggles'] == ['ws', 'sq', 'types', 'nulls', 'trim', 'sort', 'sortcm']
    assert f['JSONL']['toggles'] == ['sq', 'types', 'nulls', 'trim', 'sort', 'sortcm']
    assert f['JCS']['toggles'] == ['nulls', 'trim', 'sortcm']
    assert f['XML']['toggles'] == ['ws', 'sq', 'types', 'ns', 'nulls', 'trim', 'sort', 'sortcm']
    assert f['HOCON']['toggles'] == ['ws', 'keys', 'strings', 'types', 'nulls', 'trim', 'sort', 'sortcm']
    assert f['HJSON']['toggles'] == f['HOCON']['toggles']
    assert f['YAML']['toggles'] == ['ws', 'types', 'nulls', 'trim', 'sort', 'sortcm']
    assert f['CSV']['toggles'] == ['ws', 'nulls', 'trim', 'sort', 'sortcm']
    assert f['UON']['toggles'] == ['ws', 'sq', 'types', 'nulls', 'trim', 'sort', 'sortcm']


def test_every_candidate_has_a_fragment_for_both_states_or_is_the_facade_default():
    for label, spec in cap.FORMAT_OPTIONS.items():
        for tid in spec['toggles']:
            for state in (False, True):
                cap.fragment(label, tid, state)   # raises when the format needs a fragment it does not have


def test_fragment_examples():
    assert cap.fragment('JSON', 'ws', True) == '.ws()'
    assert cap.fragment('JSON', 'ws', False) == ''
    assert cap.fragment('JSON', 'sort', False) == '.unsortedProperties()'
    assert cap.fragment('JSON', 'sort', True) == ''
    assert cap.fragment('JSON5', 'sq', True) == ''                       # Json5.create() starts single-quoted
    assert cap.fragment('JSON5', 'sq', False) == ".quoteCharOverride('\"')"
    assert cap.fragment('HOCON', 'ws', True) == ''                       # Hocon.create() already starts with whitespace on
    assert cap.fragment('HOCON', 'ws', False) == '.useWhitespace(false).compact()'
    assert cap.fragment('HOCON', 'keys', False) == '.useUnquotedKeys(false)'
    assert cap.fragment('HJSON', 'strings', False) == '.useQuotelessStrings(false)'
    assert cap.fragment('UON', 'sq', False) == ".quoteCharUon('\"')"
    assert cap.fragment('XML', 'ns', True) == '.ns()'


def test_fragment_raises_for_a_toggle_the_format_does_not_offer_a_state_for():
    with pytest.raises(ValueError):
        cap.fragment('JSON', 'keys', False)


def test_default_mask_sets_the_bits_of_the_default_on_toggles():
    sort = 1 << 5                                                          # JSON: sort is the 6th candidate and is ON in the facade
    assert cap.default_mask('JSON') == sort
    assert cap.default_mask('JSON5') == 0b10 | sort                        # sq is the 2nd JSON5 candidate
    assert cap.default_mask('HOCON') == 0b111 | (1 << 6)                   # ws, keys, strings, and sort
    assert cap.default_mask('JSON') == cap.mask_of('JSON', {})
    assert cap.mask_of('JSON', {'ws': True, 'sq': True}) == 0b11 | sort


def test_variant_call_is_the_facade_call_at_the_defaults(monkeypatch):
    monkeypatch.setattr(cap, 'ENTRY_STYLE', 'facade')
    assert cap.variant_call('JSON', {}, 'Json.of(frame)', 'frame') == 'Json.of(frame)'
    assert cap.variant_call('JSON', {'sq': True, 'ws': True}, 'Json.of(frame)', 'frame') == \
        'Json.create().ws().sq().build().write(frame)'
    # HOCON: Hocon.create() starts from the facade default (whitespace on), so only the differences are shown
    assert cap.variant_call('HOCON', {'nulls': True}, 'Hocon.of(p)', 'p') == 'Hocon.create().keepNullProperties().build().write(p)'
    assert cap.variant_call('HOCON', {'ws': False}, 'Hocon.of(p)', 'p') == \
        'Hocon.create().useWhitespace(false).compact().build().write(p)'


# ---- options: relevance, variants and the cap ----

def T(s):
    return ('T', s.encode())


def test_probe_masks_are_the_default_and_each_single_switch():
    d = cap.default_mask('JSON')
    masks = cap.probe_masks('JSON')
    assert masks[0] == d and len(masks) == 1 + len(cap.FORMAT_OPTIONS['JSON']['toggles'])
    assert {m ^ d for m in masks[1:]} == {1 << i for i in range(len(cap.FORMAT_OPTIONS['JSON']['toggles']))}


def test_relevant_toggles_are_those_whose_single_switch_changes_the_result():
    d = cap.default_mask('JSON')                      # toggles: ws sq types nulls trim sort sortcm
    results = {d: T('{"a":1}')}
    for i in range(7):
        results[d ^ (1 << i)] = T('{"a":1}')
    results[d ^ 0b1] = T('{\n "a":1\n}')              # ws changes the output
    results[d ^ 0b100000] = ('E', b'Boom: x')          # sort: an error also counts as a change
    assert cap.relevant_toggles('JSON', results) == ['ws', 'sort']


def test_a_toggle_with_identical_output_is_dropped():
    d = cap.default_mask('JSON')
    results = {d: T('x')}
    results.update({d ^ (1 << i): T('x') for i in range(7)})
    assert cap.relevant_toggles('JSON', results) == []


def test_variant_key_has_one_char_per_relevant_option_and_the_baseline_is_the_defaults():
    assert cap.variant_key('HOCON', ['ws', 'nulls'], {'ws': True, 'nulls': False}) == '10'
    assert cap.baseline_key('HOCON', ['ws', 'nulls']) == '10'
    assert cap.baseline_key('JSON', ['ws', 'sq']) == '00'


def test_variant_masks_are_the_cross_product_of_the_relevant_toggles_only():
    pairs = cap.variant_masks('JSON', ['ws', 'sq'])
    assert [k for k, _ in pairs] == ['00', '01', '10', '11']
    assert dict(pairs)['11'] == cap.mask_of('JSON', {'ws': True, 'sq': True})
    assert dict(pairs)['00'] == cap.default_mask('JSON')


def test_more_than_six_relevant_toggles_exit_naming_the_cell():
    with pytest.raises(SystemExit) as e:
        cap.check_cap('nulls', 'XML', ['ws', 'sq', 'types', 'ns', 'nulls', 'trim', 'sort'])
    assert 'nulls/XML' in str(e.value)
    cap.check_cap('nulls', 'XML', ['ws', 'sq', 'types', 'ns', 'nulls', 'trim'])   # six is allowed


# ---- options: the data shape, validation and the size budget ----

def option_block(label='JSON', relevant=('ws', 'sq'), outputs=None, facade_call='Json.of(x)', expr='x'):
    outputs = outputs or {'00': 'x', '01': 'b', '10': 'c', '11': 'd'}
    results = {m: ('T', outputs[k].encode()) for k, m in cap.variant_masks(label, list(relevant))}
    return cap.build_option_block(label, list(relevant), results, facade_call, expr)


def test_option_block_has_options_variants_and_a_pool_whose_baseline_is_the_facade_call(monkeypatch):
    monkeypatch.setattr(cap, 'ENTRY_STYLE', 'facade')
    blk = option_block()
    assert [o['id'] for o in blk['options']] == ['ws', 'sq']
    assert blk['options'][0] == {'id': 'ws', 'label': 'Pretty print', 'group': 'Layout', 'default': False}
    assert set(blk['variants']) == {'00', '01', '10', '11'}
    base = blk['results'][blk['variants']['00']]
    assert base == {'call': 'Json.of(x)', 'output': 'x', 'error': None}
    assert blk['results'][blk['variants']['11']]['call'].endswith('.ws().sq().build().write(x)')


def test_option_block_stores_identical_results_once():
    blk = option_block(outputs={'00': 'x', '01': 'x', '10': 'c', '11': 'c'})
    # the calls differ per key, so the full triples stay distinct; an exact repeat (same call, output, error) is shared
    assert len(blk['results']) == len(set(blk['variants'].values()))
    pool = cap.pool_results([{'call': 'c', 'output': 'o', 'error': None}] * 2)
    assert len(pool[0]) == 1 and pool[1] == [0, 0]


def test_option_block_keeps_errors_as_errors():
    results = {m: ('E', b'Boom: no') if k == '11' else ('T', b'a') for k, m in cap.variant_masks('JSON', ['ws', 'sq'])}
    blk = cap.build_option_block('JSON', ['ws', 'sq'], results, 'Json.of(x)', 'x')
    r = blk['results'][blk['variants']['11']]
    assert r['error'] == 'Boom: no' and r['output'] == ''


def valid_example(blk):
    e = entry('Json')
    e.update(blk)
    return {'id': 'bean', 'label': 'B', 'input': 'i', 'formats': [e]}


def test_validate_accepts_a_good_option_block():
    assert cap.validate_example(valid_example(option_block()), ['Json']) == []


def test_validate_flags_a_key_of_the_wrong_length():
    blk = option_block()
    blk['variants']['0'] = 0
    assert any('key' in p for p in cap.validate_example(valid_example(blk), ['Json']))


def test_validate_flags_a_missing_baseline_key():
    blk = option_block()
    del blk['variants']['00']
    assert cap.validate_example(valid_example(blk), ['Json'])


def test_validate_flags_a_baseline_that_is_not_the_entry_itself():
    blk = option_block()
    blk['results'][blk['variants']['00']]['output'] = 'other'
    assert any('baseline' in p for p in cap.validate_example(valid_example(blk), ['Json']))


def test_validate_flags_an_option_without_a_differing_pair():
    blk = option_block(outputs={'00': 'x', '01': 'x', '10': 'c', '11': 'c'})   # sq never changes anything
    assert any('sq' in p for p in cap.validate_example(valid_example(blk), ['Json']))


def test_validate_flags_a_variant_index_out_of_range():
    blk = option_block()
    blk['variants']['11'] = 99
    assert cap.validate_example(valid_example(blk), ['Json'])


def test_validate_flags_a_result_with_both_or_neither_of_output_and_error():
    blk = option_block()
    blk['results'][0]['error'] = 'x'
    assert cap.validate_example(valid_example(blk), ['Json'])


def test_size_budget_warns_above_150kb_and_fails_above_300kb():
    assert cap.size_status(100 * 1024) == 'ok'
    assert cap.size_status(200 * 1024) == 'warn'
    assert cap.size_status(300 * 1024 + 1) == 'fail'


def test_write_outputs_fails_on_an_oversized_example_and_writes_nothing(tmp_path, monkeypatch):
    monkeypatch.setattr(cap, 'MAX_FILE_BYTES', 10)
    with pytest.raises(SystemExit):
        cap.write_outputs(all_rows(), LABELS, tmp_path / 'examples', tmp_path / 'hero.json')
    assert not (tmp_path / 'hero.json').exists()


def _option_data_for_json_record():
    block = option_block(outputs={'00': '{"x":1}', '01': "{'x':1}", '10': '{\n "x":1\n}', '11': "{\n 'x':1\n}"},
                         facade_call='Json.of(new Person("Ada", 36))', expr='new Person("Ada", 36)')
    return {'record': {'JSON': block}}


def test_hero_file_is_unchanged_by_option_data(tmp_path):
    plain_hero, plain_out = tmp_path / 'a.json', tmp_path / 'ea'
    cap.write_outputs(all_rows(), LABELS, plain_out, plain_hero)
    opt_hero, opt_out = tmp_path / 'b.json', tmp_path / 'eb'
    cap.write_outputs(all_rows(), LABELS, opt_out, opt_hero, option_data=_option_data_for_json_record())
    assert plain_hero.read_bytes() == opt_hero.read_bytes()
    assert 'options' in json.loads((opt_out / 'record.json').read_text())['formats'][0]


# ---- options: the capture program and the two-pass run ----

def test_generated_program_has_one_option_case_per_option_format_and_applies_fragments(monkeypatch):
    monkeypatch.setattr(cap, 'ENTRY_STYLE', 'serializer')
    java = cap.build_java()
    assert java.count('case "') == len(cap.FORMAT_OPTIONS)
    assert 'var b = org.apache.juneau.marshall.json.JsonSerializer.create();' in java
    assert 'if ((m & 1) != 0) { b.ws(); }' in java                       # JSON: ws is candidate 0, on-fragment only
    assert 'if ((m & 32) == 0) { b.unsortedProperties(); }' in java       # JSON: sort is candidate 5, off-fragment only
    assert 'b.useWhitespace(false).compact();' in java                    # HOCON ws off
    assert 'b.build().write(v)' in java
    assert 'hero.requests' in java


def test_generated_program_uses_the_facade_entry_when_the_style_is_facade(monkeypatch):
    monkeypatch.setattr(cap, 'ENTRY_STYLE', 'facade')
    assert 'var b = org.apache.juneau.marshall.marshaller.Json.create();' in cap.build_java()


def test_parse_lines_ignores_option_rows_and_parse_option_rows_reads_only_them():
    out = '\n'.join(['record\tJSON\tT\t' + b64('x'), 'record\tJSON\t5\tT\t' + b64('y'), 'record\tJSON\t0\tE\t' + b64('Boom: z')]) + '\n'
    assert cap.parse_lines(out) == {'record': {'JSON': ('T', b'x')}}
    assert cap.parse_option_rows(out) == {'record': {'JSON': {5: ('T', b'y'), 0: ('E', b'Boom: z')}}}


def test_parse_option_rows_rejects_a_bad_mask_or_kind():
    with pytest.raises(ValueError):
        cap.parse_option_rows('record\tJSON\tq\tT\t' + b64('y') + '\n')
    with pytest.raises(ValueError):
        cap.parse_option_rows('record\tJSON\t1\tB\t' + b64('y') + '\n')    # binary has no options


def test_request_lines_list_every_probe_mask_of_every_option_cell():
    lines = cap.request_lines({'JSON': cap.probe_masks('JSON')}, ['record', 'bean'])
    assert lines.count('\n') == 2 * len(cap.probe_masks('JSON'))
    assert lines.splitlines()[0] == f'record\tJSON\t{cap.default_mask("JSON")}'


def test_variant_request_lines_list_the_cross_product_of_each_cells_relevant_toggles():
    lines = cap.variant_request_lines({('record', 'JSON'): ['ws', 'sq']})
    assert lines.splitlines() == [f'record\tJSON\t{m}' for _, m in cap.variant_masks('JSON', ['ws', 'sq'])]


def test_self_check_fails_when_the_default_variant_differs_from_the_facade_output():
    rows = {'bean': {'JSON': ('T', b'{"a":1}\n')}}
    probe = {'bean': {'JSON': {cap.default_mask('JSON'): ('T', b'{"a": 1}')}}}
    with pytest.raises(SystemExit) as e:
        cap.check_defaults(rows, probe)
    assert 'bean/JSON' in str(e.value)
    probe['bean']['JSON'][cap.default_mask('JSON')] = ('T', b'{"a":1}\n')
    cap.check_defaults(rows, probe)    # equal: passes


def test_the_baseline_is_the_facade_default_and_the_old_serializer_overrides_are_gone():
    assert not hasattr(cap, '_WS_ON_BY_DEFAULT')
    assert all('create' not in t for t in cap.TOGGLES)
    assert all('create' not in spec for spec in cap.FORMAT_OPTIONS.values())
    for label in cap.FORMAT_OPTIONS:
        for tid in cap.FORMAT_OPTIONS[label]['toggles']:
            assert cap.fragment(label, tid, cap.default_state(label, tid)) == ''


def test_the_entry_style_is_the_facade():
    assert cap.ENTRY_STYLE == 'facade'
