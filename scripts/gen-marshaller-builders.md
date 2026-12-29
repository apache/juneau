# gen-marshaller-builders.py

Regenerates the `create()`, `copy()` and nested `Builder` of every marshaller facade (the 31 base and 38 variant classes in `org.apache.juneau.marshall.marshaller`) from the row table `scripts/marshaller-builders.json`.

## When to use

- You added a facade, changed which serializer or parser constant a facade starts from, or changed a curated shortcut, and need the generated regions brought back in step.
- You added a method to the shared builder tables in the script (`COMMON`, `CHAR`, `LAYOUT`, `STREAM`, `SHORTCUTS`).
- You want to check, without writing, that every facade is current: use `--check`.

## Usage

```bash
PYTHONDONTWRITEBYTECODE=1 python3 -B scripts/gen-marshaller-builders.py
PYTHONDONTWRITEBYTECODE=1 python3 -B scripts/gen-marshaller-builders.py --check
PYTHONDONTWRITEBYTECODE=1 python3 -B scripts/gen-marshaller-builders.py --only Json,JsonR --expect 69
```

## Options

| Option | Argument | Default | Meaning |
|---|---|---|---|
| `--check` | none | off | Do not write. Exit 1 if any facade's region is missing or differs from what would be generated. |
| `--only` | comma-separated facade names | all rows | Process only these rows. |
| `--expect` | row count | none | Exit 2 unless the table holds exactly this many rows. |
| `--root` | path | found by walking up | Repository root. |
| `--table` | path | `scripts/marshaller-builders.json` | Row table. |

**The row table.** One object per facade. Fields: `facade`, `base` (null for a base facade, else the facade it extends), `kind` (`char-formatted`, `char-plain` or `stream`), `serializerBuilder`, `parserBuilder`, `serializerStart`, `parserStart`, `buildExpr` (default `new <facade>(sb.build(), pb.build())`), `shortcuts` (names from the `SHORTCUTS` table), `suppress`, optional `suppressReason`, `serializerType` and `parserType` (the concrete types used in the `copy()` cast; default is the builder type without `.Builder<?>`), and optional `imports` (extra imports for the facade file).

Fix a facade that does not compile by correcting its row, never by editing a generated region.

## What it does

1. Reads the rows and builds each facade's region: static `create()`, instance `copy()` and the nested `Builder`, between `// BEGIN GENERATED BUILDER` and `// END GENERATED BUILDER`.
2. Inserts the markers before the class's closing brace when a file has none, and adds the imports the region needs.
3. Base facades get a `Builder` extending `CharMarshaller.FormattedBuilder`, `CharMarshaller.Builder` or `StreamMarshaller.Builder` plus their curated shortcuts.
4. Variants get a `Builder` that extends the base facade's `Builder`, with a covariant override of every chained method, a public `(Serializer, Parser)` constructor, and a `build()` returning the variant. A static `create()` or instance `copy()` cannot hide the base's with an unrelated return type, so a variant builder cannot extend the layer directly.
5. Writes each file, or with `--check` compares the regions with what is on disk.

## Output and exit codes

Default run: `updated <n> file(s): ...`, or `up to date`. With `--check`, a `STALE:` line per file.

| Code | Meaning |
|---|---|
| 0 | Files written, or `--check` found everything current. |
| 1 | `--check` found a stale or missing region. |
| 2 | `--expect` did not match the row count. |
| non-zero (message on stderr) | Repository root or table not found. |

## Gotchas

- Never edit text between the `// BEGIN GENERATED BUILDER` and `// END GENERATED BUILDER` markers by hand; the next run overwrites it. Correct the facade's row instead.
- The table must hold one row per facade. Use `--expect 69` so a dropped or duplicated row fails loudly.
- A variant's row names its base facade in `base`; a wrong base produces a `Builder` that does not compile.

## See also

- `marshaller-builders.json`, the row table
- `push.py`, which runs the Python tests that check this doc's headings
