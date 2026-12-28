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
		}
	}

	static String describe(Throwable t) {
		String m = String.valueOf(t.getMessage()).split("\\R")[0];
		String s = t.getClass().getSimpleName() + ": " + m;
		return s.length() > 200 ? s.substring(0, 200) : s;
	}

	public static void main(String[] a) throws Exception {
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
    return JAVA.replace('@HOLDERS@', '\n'.join(holders)).replace('@CALLS@', '\n'.join(calls))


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
    """Parse the Java program's output into {example id: {badge label: (kind, bytes)}}; raise ValueError on a bad line."""
    rows = {}
    for n, line in enumerate(stdout.splitlines(), 1):
        parts = line.split('\t')
        if len(parts) != 4 or parts[2] not in ('T', 'B', 'E'):
            raise ValueError(f'malformed capture line {n}: {line[:80]!r}')
        ex_id, label, kind, b64 = parts
        rows.setdefault(ex_id, {})[label] = (kind, base64.b64decode(b64))
    return rows


def build_example(ex, rows, labels):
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
        else:
            entry['error'] = raw.decode('utf-8')
        formats.append(entry)
    return {'id': ex['id'], 'label': ex['label'], 'input': ex['input'], 'formats': formats}


def write_outputs(rows, labels, out_dir, hero_path):
    """Validate every Example, then write the Example files and the hero file; write nothing if anything is wrong.

    Returns {example id: (format count, error count)}."""
    built = [build_example(ex, rows, labels) for ex in EXAMPLES]
    ids = [FACADES[l][0] for l in labels]
    problems = [p for b in built for p in validate_example(b, ids)]
    record = next(b for b in built if b['id'] == 'record')
    problems += [f"record/{f['id']}: the hero cannot show an error ({f['error']})" for f in record['formats'] if f['error']]
    if problems:
        sys.exit('capture failed:\n  ' + '\n  '.join(problems))
    # The hero keeps its original keys (no 'error') so hero-samples.json stays byte-identical.
    hero = [{k: f[k] for k in ('id', 'label', 'group', 'call', 'language', 'binary', 'output')} for f in record['formats']]
    out_dir.mkdir(parents=True, exist_ok=True)
    for b in built:
        (out_dir / f"{b['id']}.json").write_text(json.dumps(b, indent=2, ensure_ascii=False) + '\n', encoding='utf-8')
    hero_path.write_text(json.dumps(hero, indent=2, ensure_ascii=False) + '\n', encoding='utf-8')
    return {b['id']: (len(b['formats']), sum(1 for f in b['formats'] if f['error'])) for b in built}


def main():
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument('--juneau-root', default=os.environ.get('JUNEAU_ROOT', str(Path.home() / 'git/apache/juneau')))
    ap.add_argument('--classpath-file', help='file holding the classpath; default: build it with Maven')
    args = ap.parse_args()
    labels = BADGE_RE.findall(MARSHALL_PAGE.read_text(encoding='utf-8'))
    unknown = [l for l in labels if l not in FACADES]
    if unknown or len(labels) != len(FACADES):
        sys.exit(f'badge labels and FACADES disagree: unknown={unknown}, badges={len(labels)}, facades={len(FACADES)}')
    cp = classpath(args)
    jars = [str(j) for j in Path.home().glob('.m2/repository/org/apache/juneau/juneau-marshall*/10.0.0-SNAPSHOT/*-10.0.0-SNAPSHOT.jar')]
    cp = ':'.join([cp] + jars)
    specs = [f"{(CORE_PKG if i < CORE_COUNT else RDF_PKG)}.{FACADES[l][0]}:{l}" for i, l in enumerate(labels)]
    with tempfile.TemporaryDirectory() as d:
        src = Path(d, 'HeroCapture.java')
        src.write_text(build_java())
        java = Path.home() / 'jdk/default/bin/java'
        res = subprocess.run([str(java), '-cp', cp, str(src), *specs], capture_output=True, text=True, cwd=d)
    if res.returncode:
        sys.exit(res.stderr)
    try:
        rows = parse_lines(res.stdout)
    except ValueError as e:
        sys.exit(str(e))
    summary = write_outputs(rows, labels, EXAMPLES_DIR, OUT)
    print(f'wrote {len(rows["record"])} samples to {OUT.relative_to(DOCS)}')
    for ex_id, (n, errs) in summary.items():
        print(f'wrote {ex_id}.json ({n} formats, {errs} errors)')


if __name__ == '__main__':
    main()
