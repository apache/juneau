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
"""Decoded text for the Examples page's binary formats: RFC 8949 diagnostic notation for CBOR (read from the bytes) and a
JSON-like rendering of the other self-describing formats (built from the serializer's own segments)."""

import base64
import json
import math
import struct

# Segment rows are [offset, length, depth, kind, role, detail, label, value] (see capture-hero-samples.md).
OFFSET, LENGTH, DEPTH, KIND, ROLE, DETAIL, LABEL, VALUE = range(8)

# Formats whose segments nest as a tree of maps and arrays, so a JSON-like text can be built from them.
TREE_FORMATS = ('msgpack', 'smile', 'ion', 'bson')
CONTAINER_LENGTHS = {'document length': 'obj', 'array length': 'arr'}
INLINE_LIMIT = 60


def decoded_text(fmt, raw, segments):
    """The decoded value of one binary payload, or None when the format has no readable decoded form here."""
    if fmt == 'cbor':
        return pretty(cbor_tree(raw))
    if fmt in TREE_FORMATS:
        return pretty(segment_tree(segments))
    return None


# ----- pretty printing: a node is ('obj', [(key, node)]), ('arr', [node]) or ('lit', text) -----

def pretty(node, indent=0):
    kind, body = node
    if kind == 'lit':
        return body
    if not body:
        return '{}' if kind == 'obj' else '[]'
    pad, inner = '  ' * indent, '  ' * (indent + 1)
    if kind == 'obj':
        parts = [(k, pretty(v, indent + 1)) for k, v in body]
        flat = '{' + ', '.join(f'{k}: {v}' for k, v in parts) + '}'
        if '\n' not in flat and len(flat) <= INLINE_LIMIT:
            return flat
        return '{\n' + ',\n'.join(f'{inner}{k}: {v}' for k, v in parts) + '\n' + pad + '}'
    parts = [pretty(v, indent + 1) for v in body]
    flat = '[' + ', '.join(parts) + ']'
    if '\n' not in flat and len(flat) <= INLINE_LIMIT:
        return flat
    return '[\n' + ',\n'.join(inner + p for p in parts) + '\n' + pad + ']'


# ----- CBOR (RFC 8949) read from the bytes -----

def cbor_tree(raw):
    node, end = cbor_item(raw, 0)
    if end != len(raw):
        raise ValueError(f'CBOR: {len(raw) - end} trailing bytes')
    return node


def cbor_head(raw, i):
    """(major type, additional info, argument or None when indefinite, next index)."""
    b = raw[i]
    major, info = b >> 5, b & 0x1F
    i += 1
    if info < 24:
        return major, info, info, i
    if 24 <= info <= 27:
        n = 1 << (info - 24)
        return major, info, int.from_bytes(raw[i:i + n], 'big'), i + n
    if info == 31:
        return major, info, None, i
    raise ValueError(f'CBOR: reserved additional info {info}')


def cbor_item(raw, i):
    major, info, arg, i = cbor_head(raw, i)
    if major in (0, 1):
        return ('lit', str(arg if major == 0 else -1 - arg)), i
    if major in (2, 3):
        if arg is None:
            chunks = []
            while raw[i] != 0xFF:
                chunk, i = cbor_item(raw, i)
                chunks.append(chunk[1])
            return ('lit', '(_ ' + ', '.join(chunks) + ')'), i + 1
        data = raw[i:i + arg]
        return ('lit', cbor_text(data) if major == 3 else "h'" + data.hex() + "'"), i + arg
    if major == 4:
        items = []
        if arg is None:
            while raw[i] != 0xFF:
                n, i = cbor_item(raw, i)
                items.append(n)
            i += 1
        else:
            for _ in range(arg):
                n, i = cbor_item(raw, i)
                items.append(n)
        return ('arr', items), i
    if major == 5:
        pairs = []
        count = None if arg is None else arg
        while (raw[i] != 0xFF) if count is None else len(pairs) < count:
            k, i = cbor_item(raw, i)
            v, i = cbor_item(raw, i)
            pairs.append((k[1] if k[0] == 'lit' else json.dumps(pretty(k)), v))
        return ('obj', pairs), (i + 1 if count is None else i)
    if major == 6:
        inner, i = cbor_item(raw, i)
        return ('lit', f'{arg}({pretty(inner)})'), i
    return cbor_simple(info, arg), i


def cbor_text(data):
    return json.dumps(data.decode('utf-8'), ensure_ascii=False)


def cbor_simple(info, arg):
    if info == 20:
        return ('lit', 'false')
    if info == 21:
        return ('lit', 'true')
    if info == 22:
        return ('lit', 'null')
    if info == 23:
        return ('lit', 'undefined')
    if info in (25, 26, 27):
        size = {25: 2, 26: 4, 27: 8}[info]
        bits = arg.to_bytes(size, 'big')
        x = struct.unpack({2: '>e', 4: '>f', 8: '>d'}[size], bits)[0]
        return ('lit', float_text(x))
    return ('lit', f'simple({arg})')


def float_text(x):
    if math.isnan(x):
        return 'NaN'
    if math.isinf(x):
        return 'Infinity' if x > 0 else '-Infinity'
    return repr(x)


# ----- JSON-like text built from the serializer's own segments -----

def is_container(seg):
    if seg[KIND] in ('MAP', 'ARRAY') and seg[ROLE] != 'STRUCTURE':
        return 'obj' if seg[KIND] == 'MAP' else 'arr'
    if seg[KIND] == 'LENGTH' and seg[DETAIL] in CONTAINER_LENGTHS:
        return CONTAINER_LENGTHS[seg[DETAIL]]
    return None


def segment_tree(segments):
    start = next((i for i, s in enumerate(segments) if s[ROLE] == 'ROOT'), None)
    if start is None:
        raise ValueError('no root segment')
    node, _ = segment_node(segments, start)
    return node


def segment_node(segs, i):
    seg = segs[i]
    kind = is_container(seg)
    if kind is None:
        return scalar_node(seg), i + 1
    i += 1
    items, key = [], None
    while i < len(segs) and segs[i][DEPTH] > seg[DEPTH]:
        child = segs[i]
        if child[ROLE] == 'STRUCTURE' or (child[KIND] == 'FIELD_HEADER' and child[ROLE] != 'FIELD_NAME'):
            i += 1
        elif child[ROLE] == 'FIELD_NAME':
            key = json.dumps(child[LABEL], ensure_ascii=False)
            i += 1
        else:
            node, i = segment_node(segs, i)
            items.append((key, node) if kind == 'obj' else node)
            key = None
    return (kind, items), i


def scalar_node(seg):
    kind, value, detail = seg[KIND], seg[VALUE], seg[DETAIL]
    if kind == 'NULL':
        return ('lit', 'null')
    if kind == 'BOOLEAN':
        return ('lit', value if value in ('true', 'false') else detail.split()[-1])
    if kind == 'BINARY':
        try:
            return ('lit', json.dumps(base64.b64encode(bytes.fromhex(value or '')).decode()))
        except ValueError:
            # Long values are cut with an ellipsis in the trace, so the hex is incomplete:
            # show the text as captured instead of failing the whole capture.
            return ('lit', json.dumps(value, ensure_ascii=False))
    if value is None:
        return ('lit', 'null')
    return ('lit', value)


# ----- Parquet: a plain-language structure summary -----

def parquet_summary(segments):
    """[[heading, text], ...] from the footer and page-header segments of a Parquet trace."""
    rows, pages = [], []
    for s in segments:
        detail = s[DETAIL]
        if s[KIND] == 'FOOTER' and detail.startswith('thrift FileMetaData: '):
            for part in detail[len('thrift FileMetaData: '):].split('; '):
                if part.startswith('schema ['):
                    rows.append(['Schema', ', '.join(c.strip() for c in part[len('schema ['):].rstrip(']').split(','))])
                elif part.startswith('row group '):
                    head, _, rest = part.partition(': ')
                    rows.append([head[0].upper() + head[1:], rest])
                else:
                    rows.insert(0, ['File', part])
        elif s[KIND] == 'HEADER' and detail.startswith('thrift page header: '):
            pages.append([f'Page of {s[LABEL]}', detail[len('thrift page header: '):]])
    return rows + pages
