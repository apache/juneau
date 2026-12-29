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
# ***************************************************************************************************************************
"""
Generates the nested Builder, create() and copy() of every marshaller facade (and the public (Serializer, Parser)
constructor of every variant) from the row table marshaller-builders.json.

Full docs: gen-marshaller-builders.md
"""

import argparse
import json
import re
import sys
from pathlib import Path

BEGIN = "// BEGIN GENERATED BUILDER"
END = "// END GENERATED BUILDER"
FACADE_DIR = Path("juneau-core/juneau-marshall/src/main/java/org/apache/juneau/marshall/marshaller")

KINDS = {
    "char-formatted": "CharMarshaller.FormattedBuilder",
    "char-plain": "CharMarshaller.Builder",
    "stream": "StreamMarshaller.Builder",
}

# (name, parameter declaration, argument names, one-line description), by the layer that declares the method.
# {SB} and {PB} are replaced with the row's serializer and parser builder types.
COMMON = [
    ("serializer", "Consumer<? super {SB}> c", "c", None),
    ("parser", "Consumer<? super {PB}> c", "c", None),
    ("shared", "Consumer<? super MarshallingContextable.Builder<?>> c", "c", None),
    ("addBeanTypes", "", "", None),
    ("addBeanTypes", "boolean value", "value", None),  # NOSONAR python:S1192 -- repeated parameter text of the shortcut table reads clearer inline
    ("keepNullProperties", "", "", None),
    ("keepNullProperties", "boolean value", "value", None),
    ("sortCollections", "", "", None),
    ("sortCollections", "boolean value", "value", None),
    ("sortMaps", "", "", None),
    ("sortMaps", "boolean value", "value", None),
    ("trimEmptyCollections", "", "", None),
    ("trimEmptyCollections", "boolean value", "value", None),
    ("trimEmptyMaps", "", "", None),
    ("trimEmptyMaps", "boolean value", "value", None),
    ("trimStrings", "", "", None),
    ("trimStrings", "boolean value", "value", None),
    ("unsortedProperties", "", "", None),
]
CHAR = [("streamCharset", "Charset value", "value", None)]
LAYOUT = [
    ("ws", "", "", None),
    ("useWhitespace", "", "", None),
    ("useWhitespace", "boolean value", "value", None),
    ("sq", "", "", None),
    ("quoteChar", "char value", "value", None),  # NOSONAR python:S1192 -- repeated parameter text of the shortcut table reads clearer inline
    ("quoteCharOverride", "char value", "value", None),
    ("maxIndent", "int value", "value", None),
]
STREAM = [("binaryFormat", "BinaryFormat value", "value", None)]

# Curated format-specific shortcuts: (name, parameter declaration, argument names, description).  Serializer only.
SHORTCUTS = {
    "ns": [("ns", "", "", "Adds XML namespaces to the output.")],
    "hocon": [
        ("useUnquotedKeys", "boolean value", "value", "Writes keys without quotes where HOCON allows it."),
        ("useUnquotedStrings", "boolean value", "value", "Writes string values without quotes where HOCON allows it."),
        ("compact", "", "", "Writes the compact single-line form."),
    ],
    "hjson": [
        ("useQuotelessKeys", "boolean value", "value", "Writes keys without quotes where Hjson allows it."),
        ("useQuotelessStrings", "boolean value", "value", "Writes string values without quotes where Hjson allows it."),
        ("compact", "", "", "Writes the compact single-line form."),
    ],
    "uonQuote": [("quoteCharUon", "char value", "value", "Sets the quote character used for UON strings.")],
    "sq": [("sq", "", "", "Uses single quotes instead of double quotes in the output.")],
}

IMPORTS_FOR_VARIANTS = {
    "common": ["java.util.function.*", "org.apache.juneau.marshall.*"],
    "char": ["java.nio.charset.*"],
}


def repo_root(start):
    """Walks up from `start` to the directory holding both juneau-core and juneau-rest."""
    for d in [start, *start.parents]:
        if (d / "juneau-core").is_dir() and (d / "juneau-rest").is_dir():
            return d
    sys.exit("could not locate the repository root (no ancestor holds both juneau-core and juneau-rest)")


def cast_type(builder_type):
    """The serializer or parser type a builder type builds, for the casts in copy() (JsonSerializer.Builder<?> -> JsonSerializer)."""
    return re.sub(r"\.Builder(<\?>)?$", "", builder_type)


def row_types(row):
    return {
        "SB": row["serializerBuilder"],
        "PB": row["parserBuilder"],
        "S": row.get("serializerType") or cast_type(row["serializerBuilder"]),
        "P": row.get("parserType") or cast_type(row["parserBuilder"]),
    }


def chain_methods(row):
    """Every chained public method a variant Builder must override covariantly: (name, params, args, description, shortcut)."""
    methods = [(*m, False) for m in COMMON]
    if row["kind"].startswith("char"):
        methods += [(*m, False) for m in CHAR]
    if row["kind"] == "char-formatted":
        methods += [(*m, False) for m in LAYOUT]
    if row["kind"] == "stream":
        methods += [(*m, False) for m in STREAM]
    for s in row.get("shortcuts", []):
        methods += [(*m, True) for m in SHORTCUTS[s]]
    return methods


def shortcut_body(name, args):
    return f"sb.{name}({args});"


def generate_region(row):  # NOSONAR python:S3776 -- one linear emitter of a source region; splitting it would only scatter the output order
    f = row["facade"]
    base = row.get("base")
    t = row_types(row)
    sb_t, pb_t = t["SB"], t["PB"]
    out = []
    w = out.append
    w("\t" + BEGIN)
    w("")

    # create()
    w("\t/**")
    w("\t * Creates a new builder for this marshaller.")
    w("\t *")
    w("\t * <p>")  # NOSONAR python:S1192 -- repeated Javadoc line of the emitted source reads clearer inline
    w("\t * The builder starts from the settings of this format's default serializer and parser, so building it unchanged")
    w("\t * behaves like the static shortcuts.")
    w("\t *")
    w("\t * <h4 class='section'>Example:</h4>")
    w("\t * <p class='bjava'>")
    w(f"\t * \t{f} <jv>marshaller</jv> = {f}.<jsm>create</jsm>().build();")
    w("\t * </p>")
    w("\t *")
    w("\t * @return A new builder.")
    w("\t */")
    if row.get("suppress"):
        ids = ", ".join(f'"{i}"' for i in row["suppress"])
        w("\t@SuppressWarnings({")
        w(f"\t\t{ids} // {row.get('suppressReason', 'Per-format static factories intentionally shadow the parent.')}")
        w("\t})")
    w("\tpublic static Builder create() {")
    w(f"\t\treturn new Builder({row['serializerStart']}, {row['parserStart']});")
    w("\t}")
    w("")

    # copy()
    w("\t/**")
    w("\t * Creates a builder seeded from this marshaller's serializer and parser.")
    w("\t *")
    w("\t * <p>")
    w("\t * Use it to derive a marshaller that is this one plus one or more changed settings.")
    w("\t *")
    w("\t * @return A new builder.")
    w("\t */")
    if base:
        w(f"\t@Override /* {base} */")
    w("\tpublic Builder copy() {")
    w(f"\t\treturn new Builder((({t['S']})getSerializer()).copy(), (({t['P']})getParser()).copy());")
    w("\t}")
    w("")

    # variant constructor
    if base:
        w("\t/**")
        w("\t * Constructor.")
        w("\t *")
        w("\t * @param s")
        w("\t * \tThe serializer to use for serializing output.")
        w("\t * \t<br>Must not be <jk>null</jk>.")
        w("\t * @param p")
        w("\t * \tThe parser to use for parsing input.")
        w("\t * \t<br>Must not be <jk>null</jk>.")
        w("\t */")
        w(f"\tpublic {f}({t['S']} s, {t['P']} p) {{")
        w("\t\tsuper(s, p);")
        w("\t}")
        w("")

    # nested Builder
    build_expr = row.get("buildExpr") or f"new {f}(sb.build(), pb.build())"
    w("\t/**")
    w(f"\t * Builder for {{@link {f}}}.")
    w("\t *")
    w("\t * <p>")
    w("\t * One builder carries both the serializer settings and the parser settings; {@link #build()} returns a reusable")
    w(f"\t * {{@link {f}}}.")
    if base:
        w("\t *")
        w("\t * <p>")
        w(f"\t * This builder is a subtype of {{@link {base}.Builder}} and re-declares every chained method so that a chain")
        w(f"\t * stays a {f}.Builder.")
    w("\t */")
    if base:
        w(f"\tpublic static class Builder extends {base}.Builder {{")
    else:
        w(f"\tpublic static class Builder extends {KINDS[row['kind']]}<Builder, {f}, {sb_t}, {pb_t}> {{")
    w("")
    w("\t\t/**")
    w("\t\t * Constructor.")
    w("\t\t *")
    w("\t\t * @param s The serializer builder to configure.  Must not be <jk>null</jk>.")
    w("\t\t * @param p The parser builder to configure.  Must not be <jk>null</jk>.")
    w("\t\t */")
    w(f"\t\tprotected Builder({sb_t} s, {pb_t} p) {{")
    w("\t\t\tsuper(s, p);")
    w("\t\t}")
    w("")
    if not base:
        for s in row.get("shortcuts", []):
            for name, params, args, desc in SHORTCUTS[s]:
                w("\t\t/**")
                w(f"\t\t * {desc}")
                w("\t\t *")
                if params:
                    w("\t\t * @param value The new value.")
                w("\t\t * @return This object.")
                w("\t\t */")
                w(f"\t\tpublic Builder {name}({params}) {{")
                w(f"\t\t\t{shortcut_body(name, args)}")
                w("\t\t\treturn self();")
                w("\t\t}")
                w("")
    w("\t\t@Override")
    w(f"\t\tpublic {f} build() {{")
    w(f"\t\t\treturn {build_expr};")
    w("\t\t}")
    if base:
        w("")
        for name, params, args, _desc, _sc in chain_methods(row):
            p = params.replace("{SB}", sb_t).replace("{PB}", pb_t)
            w(f"\t\t@Override public Builder {name}({p}) {{ super.{name}({args}); return this; }}")
    w("\t}")
    w("")
    w("\t" + END)
    return "\n".join(out) + "\n"


def ensure_imports(text, row):
    """Adds the imports a variant's covariant overrides need, after the last existing import."""
    needed = list(row.get("imports", []))
    if row.get("base"):
        needed += IMPORTS_FOR_VARIANTS["common"]
        if row["kind"].startswith("char"):
            needed += IMPORTS_FOR_VARIANTS["char"]
    if not needed:
        return text
    lines = text.split("\n")
    last = max(i for i, l in enumerate(lines) if l.startswith("import "))
    existing = {l for l in lines if l.startswith("import ")}
    add = [f"import {n};" for n in needed if f"import {n};" not in existing]
    if add:
        lines[last + 1:last + 1] = add
    return "\n".join(lines)


def render_file(text, row):
    """The facade source with its generated region (re)built, or None when the region markers are missing."""
    region = generate_region(row)
    text = ensure_imports(text, row)
    begin = text.find("\t" + BEGIN)
    end = text.find(END)
    if begin == -1 or end == -1:
        # Insert the markers and region before the closing brace of the class.
        close = text.rstrip().rfind("}")
        return text[:close].rstrip("\n") + "\n\n" + region + text[close:]
    end_line = text.find("\n", end) + 1
    return text[:begin] + region + text[end_line:]


def load_rows(table):
    rows = json.loads(Path(table).read_text())
    seen = set()
    for r in rows:
        if r["facade"] in seen:
            sys.exit(f"duplicate row for {r['facade']}")
        seen.add(r["facade"])
        if r["kind"] not in KINDS:
            sys.exit(f"{r['facade']}: unknown kind {r['kind']}")
        for k in ("serializerBuilder", "parserBuilder", "serializerStart", "parserStart"):
            if k not in r:
                sys.exit(f"{r['facade']}: missing {k}")
        for s in r.get("shortcuts", []):
            if s not in SHORTCUTS:
                sys.exit(f"{r['facade']}: unknown shortcut {s}")
    return rows


def main(argv=None):  # NOSONAR python:S3776 -- one argument-driven driver loop; splitting it would only scatter the flow
    here = Path(__file__).resolve().parent
    ap = argparse.ArgumentParser(description="Generate the marshaller facade builders from marshaller-builders.json.")
    ap.add_argument("--check", action="store_true", help="do not write; exit 1 if any facade file differs from what the table generates")
    ap.add_argument("--only", help="comma-separated facade names to process")
    ap.add_argument("--expect", type=int, help="exit 2 unless the table has exactly this many rows")
    ap.add_argument("--root", help="repository root (default: located from this script)")
    ap.add_argument("--table", help="row table (default: marshaller-builders.json beside this script)")
    args = ap.parse_args(argv)

    root = Path(args.root) if args.root else repo_root(here)
    table = Path(args.table) if args.table else here / "marshaller-builders.json"
    rows = load_rows(table)
    if args.expect is not None and len(rows) != args.expect:
        print(f"table has {len(rows)} rows, expected {args.expect}", file=sys.stderr)
        return 2
    only = set(args.only.split(",")) if args.only else None

    differs = []
    for row in rows:
        if only and row["facade"] not in only:
            continue
        path = root / FACADE_DIR / (row["facade"] + ".java")
        if not path.is_file():
            print(f"missing facade file {path}", file=sys.stderr)
            return 2
        old = path.read_text()
        new = render_file(old, row)
        if new != old:
            differs.append(row["facade"])
            if not args.check:
                path.write_text(new)
    if args.check:
        if differs:
            print("out of date: " + ", ".join(differs), file=sys.stderr)
            return 1
        print("up to date")
        return 0
    print(f"updated {len(differs)} file(s)" + (": " + ", ".join(differs) if differs else ""))
    return 0


if __name__ == "__main__":
    sys.exit(main())
