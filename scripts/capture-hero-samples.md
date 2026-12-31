# capture-hero-samples.py

Regenerates `src/data/hero-samples.json`, the per-format outputs behind the format dropdown on the home-page hero (`src/pages/index.tsx`), and `src/data/examples/*.json`, the data behind the Format and Example dropdowns on the Examples topic page (`src/components/ExamplesExplorer/index.tsx`).

## When to use

- A serializer's default output changed.
- A format was added to or removed from the badge block on `pages/topics/03.00.JuneauMarshall.md`.
- An Example was added or changed in the script's `EXAMPLES` list.

## Usage

```bash
python3 scripts/capture-hero-samples.py
python3 scripts/capture-hero-samples.py --classpath-file /tmp/hero-cp.txt
```

## Options

| Option | Argument | Default | Meaning |
|---|---|---|---|
| `--juneau-root` | PATH | `$JUNEAU_ROOT`, then `~/git/apache/juneau` | Juneau checkout used to build the classpath. |
| `--marshall-classes` | DIR | none | Put this juneau-marshall `target/classes` directory ahead of the jars, for when the installed SNAPSHOT jar is older than the checkout and lacks the annotate API. |
| `--classpath-file` | FILE | none | Use this classpath instead of running `mvn dependency:build-classpath` (through the Maven lock wrapper) in juneau-marshall-rdf. |

## What it does

It reads the format badges from the JuneauMarshall page (the order and the 31 core + RDF split), then runs every Example in `EXAMPLES` (`record`, `bean`, `list`, `beanlist`, `map`, `beanmap`, `nulls`, `misc`, `numbers`, `arrays`, `annotated`, `polymorphic`, `swaps`, in drop-down order) through every format: each facade's `of(value)` is called from a small single-file Java program against the `10.0.0-SNAPSHOT` jars in `~/.m2`. The program's declarations come from the Example's own `decls` text, so the Java shown on the page is the Java that was compiled.

- Each (Example, format) result is a text output, a binary output (stored as a truncated hex dump) or an error. A format that throws is captured as `ExceptionClass: message` (first line, 200 characters at most) instead of aborting the run.
- The `record` Example (`new Person("Ada", 36)`) feeds `src/data/hero-samples.json` with the original keys, so the hero data is unchanged when the output is unchanged.
- Every Example is written to `src/data/examples/<id>.json` with `id`, `label`, `input` (the Java shown on the page) and one entry per badge format (`id`, `label`, `group`, `call`, `language`, `binary`, `output`, `error`).
- SSE only serializes `SseEvent`, so its call wraps the Json output in an event.
- Everything is validated before anything is written (all-or-nothing).

### Binary views

For each binary output the program also calls the facade's `annotate(value)` (by reflection; formats without one, RdfProto and RdfThrift, are skipped) and prints its JSON as an `A` row. Each binary entry then gets:

- `hex`: every byte as compact lowercase hex (taken from the trace when there is one, since Avro writes a random sync marker).
- `trace`: `{format, segments}` with rows `[offset, length, depth, kind, role, detail, label, value]`, written one row per line.
- `decoded`: CBOR diagnostic notation or JSON-like text (CBOR, MsgPack, Smile, Ion, BSON only), from `binary_decoded.py`.
- `summary`: `[[heading, text], ...]` for Parquet only.

Validation fails the run when the hex is not whole lowercase bytes or the segments do not tile the bytes exactly.

### Options pass

For 17 formats (JSON, JSON5, JSONL, JSON5L, XML, HTML, YAML, TOML, HOCON, HJSON, INI, UON, URL-Encoding, CSV, Markdown, MarkdownDoc, JCS) the script also captures serializer option variants. The option switches come from one table of ten toggles (`ws`, `sq`, `keys`, `strings`, `types`, `ns`, `nulls`, `trim`, `sort`, `sortcm`), grouped as Layout, Quoting, Content and Ordering. `FORMAT_OPTIONS` lists which toggles each format supports and which ones are on by default (`sort` is on in every facade; HOCON and HJSON `ws`, `keys` and `strings` and the `sq` of JSON5 and UON are on by default).

- Pass A runs the plain facade rows plus the default mask and every single-switch mask for each (Example, format) cell. The default-state self-check compares the default mask against the facade output, and a toggle is relevant for a cell only when switching it alone changes the output or error. A toggle that never changes a cell's output (for example XML `ns`) is not shown for it.
- Pass B runs the cross product of each cell's relevant toggles, at most 6 per cell (more is a failure). Its facade rows are the final `rows`, so the variants and the baseline share one JVM and one set of `Object.toString()` hashes.
- `ENTRY_STYLE` selects the call strings shown: `'facade'` (the default) is `Json.create()...build().write(value)`; `'serializer'` is `JsonSerializer.create()...`. `create()` of a facade starts from that facade's own default, so every option fragment is the difference from the facade default (for example HOCON whitespace off is `.useWhitespace(false).compact()`, and a default-on toggle shows no fragment).
- A cell with relevant toggles gets three extra keys: `options` (`id`, `label`, `group`, `default`), `variants` (key is one 0/1 character per option, in order, value is an index into `results`) and `results` (pool of `call` plus `output` or `error`). Cells with no relevant toggle, and binary formats (CBOR, MsgPack, Protobuf, Avro, ...), have no `options`.
- Size budget per Example file: a warning on stderr above 150 KB and a failure above 300 KB.

## Output and exit codes

- Writes `src/data/hero-samples.json` and `src/data/examples/*.json`, prints `wrote N samples to src/data/hero-samples.json` and one `wrote <id>.json (<n> formats, <e> errors, <o> option cells, <KB> KB)` line per Example; exit 0.
- Exits non-zero, writing nothing, when the badge labels and the script's facade table disagree, when the Maven classpath build or the Java program fails (its stderr is printed), when a capture line is malformed, when an Example lacks an entry for a badge format, when an entry has both or neither of output and error, when a `record` format throws (the hero cannot show an error), when a default-state self-check fails, when a cell has more than 6 relevant toggles, when an Example file exceeds 300 KB, or when an options block is malformed (bad key, index out of range, baseline variant differs from the entry, a toggle whose two states give identical results).

## Gotchas

- Requires `~/jdk/default` (Java 17) and installed SNAPSHOT jars; the Maven step runs offline (`-o`).
- A new badge on the JuneauMarshall page needs a matching `FACADES` entry in the script.
- Never edit `src/data/examples/*.json` by hand; change `EXAMPLES` and re-run, and keep the matching `id`/`label` entries and loaders in `src/components/ExamplesExplorer/index.tsx` (a test checks they agree).
- A few outputs change on every run: the random node ids in seven RDF rows, the Avro sync marker, and `Object.toString()` hashes where CSV prints a nested object. Restore those rows from the previous file when nothing else changed.
- A variant may throw (for example trimming empty collections on a bean with a `byte[]` property); that is captured as the variant's error, like any other.
- Adding a toggle or format option means editing `TOGGLES`/`FORMAT_OPTIONS`; the generated Java and the shown call strings both come from the same fragment table, so they cannot drift.
- Do not run it while a Juneau push or another Maven run is going; the classpath step takes the shared Maven lock.

## See also

- `src/pages/index.tsx` (the hero format dropdown)
- `src/components/ExamplesExplorer/index.tsx` (the Examples explorer component)
- `pages/topics/03.00.JuneauMarshall.md` (the badge block)
