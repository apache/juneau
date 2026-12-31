/*
 * Licensed to the Apache Software Foundation (ASF) under one or more contributor license agreements.  See the NOTICE file
 * distributed with this work for additional information regarding copyright ownership.  The ASF licenses this file
 * to you under the Apache License, Version 2.0 (the "License"); you may not use this file except in compliance
 * with the License.  You may obtain a copy of the License at
 *
 *  http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software distributed under the License is distributed on an
 * "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.  See the License for the
 * specific language governing permissions and limitations under the License.
 */

import CodeBlock from '@theme/CodeBlock';
import {KeyboardEvent, useId, useMemo, useRef, useState} from 'react';
import styles from './binary.module.css';

/**
 * One byte range reported by a serializer: [offset, length, depth, kind, role, detail, label, value].
 * The rows come from the serializers' own annotate output (see scripts/capture-hero-samples.md).
 */
export type Segment = [number, number, number, string, string, string, string | null, string | null];

export interface BinaryData {
  /** Every byte of the payload as compact lowercase hex; absent only in data written before the views existed. */
  hex?: string;
  /** The serializer's segments, in order, tiling the bytes exactly. */
  trace?: {format: string; segments: Segment[]};
  /** The decoded value as text. */
  decoded?: string;
  /** Structure summary lines ([heading, text]) shown beside the hex dump (Parquet). */
  summary?: [string, string][];
  /** The truncated hex string the page showed before the views existed; the fallback when `hex` is missing. */
  output: string;
}

type View = 'hex' | 'annotated' | 'decoded';
const LABELS: Record<View, string> = {hex: 'Hex', annotated: 'Annotated', decoded: 'Decoded'};
const BYTES_PER_ROW = 16;
const BYTES_SHOWN_PER_SEGMENT = 8;

function toBytes(hex: string): number[] {
  const out: number[] = [];
  for (let i = 0; i + 1 < hex.length; i += 2) {
    out.push(parseInt(hex.slice(i, i + 2), 16));
  }
  return out;
}

function hex2(n: number) {
  return n.toString(16).padStart(2, '0');
}

function ascii(n: number) {
  return n >= 0x20 && n < 0x7f ? String.fromCharCode(n) : '.';
}

/** Bytes of one segment as hex text, cut after a few bytes so a long string or page stays on one line. */
function segmentBytes(bytes: number[], s: Segment) {
  const shown = bytes.slice(s[0], s[0] + Math.min(s[1], BYTES_SHOWN_PER_SEGMENT)).map(hex2).join(' ');
  return s[1] > BYTES_SHOWN_PER_SEGMENT ? `${shown} \u2026` : shown;
}

/** What a segment means, in the words of the format, with the value and the Java-side name when there are some. */
function meaning(s: Segment) {
  const [, , , , role, detail, label, value] = s;
  const note = role === 'FIELD_NAME' ? 'field name' : role === 'ELEMENT' || role === 'VALUE' ? label : null;
  return {detail, value: value !== null && !detail.includes(value) ? value : null, note};
}

function rangeLabel(s: Segment) {
  return s[1] === 1 ? `byte ${s[0]}` : `bytes ${s[0]} to ${s[0] + s[1] - 1}`;
}

export default function BinaryOutput({data, language}: {data: BinaryData; language: string}) {
  const {hex, trace, decoded, summary} = data;
  const bytes = useMemo(() => toBytes(hex ?? ''), [hex]);
  const views: View[] = ['hex', ...(trace && hex ? (['annotated'] as View[]) : []), ...(decoded ? (['decoded'] as View[]) : [])];
  const [chosen, setChosen] = useState<View>('hex');
  const view = views.includes(chosen) ? chosen : 'hex';
  const [active, setActive] = useState<number | null>(null);
  const id = useId();
  const tabRefs = useRef<Record<string, HTMLButtonElement | null>>({});

  if (!hex) {
    return <CodeBlock language={language}>{data.output}</CodeBlock>;
  }

  const segments = trace?.segments ?? [];
  const hot = view === 'annotated' && active !== null ? segments[active] : undefined;

  function segmentAt(byte: number) {
    return segments.findIndex((s) => byte >= s[0] && byte < s[0] + s[1]);
  }

  function onTabKey(e: KeyboardEvent<HTMLButtonElement>) {
    const at = views.indexOf(view);
    const next = e.key === 'ArrowRight' ? (at + 1) % views.length
      : e.key === 'ArrowLeft' ? (at + views.length - 1) % views.length
      : e.key === 'Home' ? 0
      : e.key === 'End' ? views.length - 1
      : -1;
    if (next >= 0) {
      e.preventDefault();
      setChosen(views[next]);
      tabRefs.current[views[next]]?.focus();
    }
  }

  const hexDump = (
    <HexDump bytes={bytes} hot={hot} compact={view === 'annotated'}
      onHover={view === 'annotated' ? (byte) => setActive(byte === null ? null : (segmentAt(byte) >= 0 ? segmentAt(byte) : null)) : undefined} />
  );

  return (
    <div className={styles.binary}>
      {views.length > 1 ? (
        <div role="tablist" aria-label="Binary output view" className={styles.tabs}>
          {views.map((v) => (
            <button key={v} type="button" role="tab" id={`${id}-tab-${v}`} aria-selected={v === view}
              aria-controls={`${id}-panel`} tabIndex={v === view ? 0 : -1} className={styles.tab}
              ref={(el) => {tabRefs.current[v] = el;}} onKeyDown={onTabKey}
              onClick={() => setChosen(v)}>
              {LABELS[v]}
            </button>
          ))}
        </div>
      ) : (
        <p className={styles.note}>This format has no annotated view yet, so only the hex dump is shown.</p>
      )}
      <div role={views.length > 1 ? 'tabpanel' : undefined} id={`${id}-panel`}
        aria-labelledby={views.length > 1 ? `${id}-tab-${view}` : undefined} className={styles.panel}>
        {view === 'hex' && (
          <div className={summary && summary.length > 0 ? styles.withSummary : undefined}>
            {hexDump}
            {summary && summary.length > 0 && (
              <dl className={styles.summary} aria-label="Structure summary">
                {summary.map(([head, text], i) => (
                  <div key={i} className={styles.summaryRow}>
                    <dt>{head}</dt>
                    <dd>{text}</dd>
                  </div>
                ))}
              </dl>
            )}
          </div>
        )}
        {view === 'annotated' && (
          <div className={styles.annotatedLayout}>
            <table className={styles.segments} onMouseLeave={() => setActive(null)}>
              <caption className={styles.srOnly}>
                One row per byte range. Hover a row, or move to it with the keyboard, to highlight its bytes in the hex dump.
              </caption>
              <thead className={styles.srOnly}>
                <tr><th scope="col">Bytes</th><th scope="col">Meaning</th></tr>
              </thead>
              <tbody>
                {segments.map((s, i) => {
                  const m = meaning(s);
                  return (
                    <tr key={i} tabIndex={0} aria-label={`${rangeLabel(s)}: ${m.detail}${m.value ? ' ' + m.value : ''}`}
                      className={i === active ? `${styles.segment} ${styles.segmentActive}` : styles.segment}
                      onMouseEnter={() => setActive(i)} onFocus={() => setActive(i)} onBlur={() => setActive(null)}>
                      <td className={styles.segBytes}>
                        <span style={{paddingLeft: `${s[2] * 0.9}rem`}}>{segmentBytes(bytes, s)}</span>
                      </td>
                      <td className={styles.segMeaning}>
                        <span className={styles.segDetail}>{m.detail}</span>
                        {m.value !== null && <code className={styles.segValue}>{m.value}</code>}
                        {m.note && <span className={styles.segNote}>{m.note}</span>}
                      </td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
            {hexDump}
          </div>
        )}
        {view === 'decoded' && decoded && (
          <div className={styles.decoded}>
            <CodeBlock language="text">{decoded}</CodeBlock>
          </div>
        )}
      </div>
    </div>
  );
}

function HexDump({bytes, hot, compact, onHover}: {
  bytes: number[];
  hot: Segment | undefined;
  compact: boolean;
  onHover?: (byte: number | null) => void;
}) {
  const rows: number[] = [];
  for (let i = 0; i < bytes.length; i += BYTES_PER_ROW) {
    rows.push(i);
  }
  const isHot = (n: number) => hot !== undefined && n >= hot[0] && n < hot[0] + hot[1];
  return (
    <pre className={compact ? `${styles.hexDump} ${styles.hexCompact}` : styles.hexDump} tabIndex={0}
      aria-label={`Hex dump, ${bytes.length} bytes`} onMouseLeave={onHover ? () => onHover(null) : undefined}>
      {rows.map((start) => {
        const row = bytes.slice(start, start + BYTES_PER_ROW);
        return (
          <div key={start} className={styles.hexRow}>
            <span className={styles.hexOffset}>{start.toString(16).padStart(8, '0')}</span>
            <span className={styles.hexBytes}>
              {row.map((b, j) => (
                <span key={j} className={isHot(start + j) ? styles.hot : undefined}
                  onMouseEnter={onHover ? () => onHover(start + j) : undefined}>
                  {hex2(b)}{j === 7 ? '  ' : ' '}
                </span>
              ))}
              {'   '.repeat(BYTES_PER_ROW - row.length)}{row.length < 8 ? ' ' : ''}
            </span>
            <span className={styles.hexAscii} aria-hidden="true">
              {row.map((b, j) => (
                <span key={j} className={isHot(start + j) ? styles.hot : undefined}
                  onMouseEnter={onHover ? () => onHover(start + j) : undefined}>{ascii(b)}</span>
              ))}
            </span>
          </div>
        );
      })}
    </pre>
  );
}
