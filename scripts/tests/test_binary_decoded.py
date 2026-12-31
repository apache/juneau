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
"""Tests for binary_decoded.py and the binary-view helpers of capture-hero-samples.py (no Maven or Java needed)."""

import json

import binary_decoded as bd
from conftest import load_script

cap = load_script('capture-hero-samples.py')


def test_cbor_map_is_diagnostic_notation():
    assert bd.decoded_text('cbor', bytes.fromhex('a2616101626869f5'), []) == '{"a": 1, "hi": true}'


def test_cbor_array_with_byte_string():
    assert bd.decoded_text('cbor', bytes.fromhex('83010243aabbcc'), []) == "[1, 2, h'aabbcc']"


def test_truncated_binary_value_is_shown_as_captured():
    seg = [0, 40, 0, 'BINARY', 'VALUE', 'bytes', None, 'aabbcc\u2026']
    assert bd.scalar_node(seg) == ('lit', json.dumps('aabbcc\u2026', ensure_ascii=False))


def test_formats_without_a_tree_have_no_decoded_text():
    for fmt in ('protobuf', 'avro', 'parquet'):
        assert bd.decoded_text(fmt, b'', []) is None


def test_binary_views_without_trace_is_hex_only():
    assert cap.binary_views(bytes([1, 255]), None) == {'hex': '01ff'}


def test_validate_binary_accepts_a_tiling_trace():
    f = {'id': 'Cbor', 'hex': 'a10102', 'trace': {'segments': [[0, 1, 0, 'MAP', 'ROOT', '', '', ''],
                                                               [1, 2, 1, 'INTEGER', 'VALUE', '', '', '']]}}
    assert cap.validate_binary('x', f) == []


def test_validate_binary_rejects_gaps_and_bad_hex():
    f = {'id': 'Cbor', 'hex': 'a10102', 'trace': {'segments': [[0, 1, 0, 'MAP', 'ROOT', '', '', '']]}}
    assert cap.validate_binary('x', f)
    assert cap.validate_binary('x', {'id': 'Cbor', 'hex': 'XYZ'})


def test_dump_example_puts_each_segment_on_one_line_and_round_trips():
    ex = {'formats': [{'id': 'Cbor', 'trace': {'format': 'cbor', 'segments': [[0, 1, 0, 'MAP', 'ROOT', '', '', '']]}}]}
    text = cap.dump_example(ex)
    assert '[0, 1, 0, "MAP", "ROOT", "", "", ""]' in text
    assert json.loads(text) == ex
