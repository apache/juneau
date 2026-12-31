# binary_decoded.py

Helper module (not run directly) used by `capture-hero-samples.py` to add the Decoded view and the Parquet structure summary to binary Example entries.

## When to use

- Changing how the Examples page's Decoded tab or Parquet summary reads.
- Adding a binary format that should get a Decoded tab.

## Usage

```python
import binary_decoded as bd
bd.decoded_text('cbor', raw_bytes, segments)   # text, or None for a format with no Decoded view
bd.parquet_summary(segments)                    # [[heading, text], ...]
```

## Options

None. It has no command line.

## What it does

- CBOR is decoded from the bytes into RFC 8949 diagnostic notation (byte strings as `h'..'`).
- MsgPack, Smile, Ion and BSON are rendered JSON-like from the serializer's own segments (byte strings as base64 text).
- Protobuf, Avro and Parquet return None: their traces are not tree-shaped, so the page shows no Decoded tab.
- `parquet_summary` turns the segments into File, Schema and Row group rows followed by one row per column page.
- Containers that fit in 60 characters are printed on one line.

## Output and exit codes

Returns text or lists; raises on malformed CBOR, which makes the capture script fail before writing anything.

## Gotchas

- Segment rows are `[offset, length, depth, kind, role, detail, label, value]`, the layout stored in `src/data/examples/*.json`.
- The decoder reads only what the serializers emit; it is not a general CBOR library.

## See also

- `capture-hero-samples.py`
- `src/components/ExamplesExplorer/BinaryOutput.tsx`
