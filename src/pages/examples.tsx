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


import {useHistory, useLocation} from '@docusaurus/router';
import CodeBlock from '@theme/CodeBlock';
import Layout from '@theme/Layout';
import {useEffect, useState} from 'react';
import {Option, Result, formatOpts, groupedOptions, parseOpts, variantKey} from '@site/src/components/ExampleOptions/options';
import styles from './examples.module.css';

interface Format {
  id: string;
  label: string;
  group: 'core' | 'rdf';
  call: string;
  language: string;
  binary: boolean;
  output: string;
  error: string | null;
  options?: Option[];
  variants?: Record<string, number>;
  results?: Result[];
}

interface ExampleData {
  id: string;
  label: string;
  input: string;
  formats: Format[];
}

// Same order as EXAMPLES in scripts/capture-hero-samples.py, which generates the data files.
const EXAMPLES: {id: string; label: string}[] = [
  {id: 'record', label: 'Record'},
  {id: 'bean', label: 'Bean with nested bean'},
  {id: 'list', label: 'List of records'},
  {id: 'beanlist', label: 'List of beans'},
  {id: 'map', label: 'Map of String to Integer'},
  {id: 'beanmap', label: 'Map of Integer to bean'},
  {id: 'nulls', label: 'Nulls and empty values'},
  {id: 'misc', label: 'Dates, enum and Optional'},
  {id: 'numbers', label: 'Large numbers and special values'},
  {id: 'arrays', label: 'Arrays and binary'},
  {id: 'annotated', label: 'Bean reshaped by annotations'},
  {id: 'polymorphic', label: 'Polymorphic beans'},
  {id: 'swaps', label: 'Class with a custom swap'},
];

// One literal import per file so the bundler emits one chunk per Example and loads it on demand.
const LOADERS: Record<string, () => Promise<{default: unknown}>> = {
  record: () => import('@site/src/data/examples/record.json'),
  bean: () => import('@site/src/data/examples/bean.json'),
  list: () => import('@site/src/data/examples/list.json'),
  beanlist: () => import('@site/src/data/examples/beanlist.json'),
  map: () => import('@site/src/data/examples/map.json'),
  beanmap: () => import('@site/src/data/examples/beanmap.json'),
  nulls: () => import('@site/src/data/examples/nulls.json'),
  misc: () => import('@site/src/data/examples/misc.json'),
  numbers: () => import('@site/src/data/examples/numbers.json'),
  arrays: () => import('@site/src/data/examples/arrays.json'),
  annotated: () => import('@site/src/data/examples/annotated.json'),
  polymorphic: () => import('@site/src/data/examples/polymorphic.json'),
  swaps: () => import('@site/src/data/examples/swaps.json'),
};

const GROUP_LABELS: {group: Format['group']; label: string}[] = [
  {group: 'core', label: 'Core formats'},
  {group: 'rdf', label: 'RDF formats'},
];

const DEFAULT_FORMAT = 'Json';
const DEFAULT_EXAMPLE = 'record';

export default function ExamplesPage() {
  const location = useLocation();
  const history = useHistory();
  const [example, setExample] = useState(DEFAULT_EXAMPLE);
  const [format, setFormat] = useState(DEFAULT_FORMAT);
  const [data, setData] = useState<ExampleData | null>(null);
  const [loadError, setLoadError] = useState(false);
  const [fromUrl, setFromUrl] = useState(false);
  const [opts, setOpts] = useState<Record<string, boolean>>({});

  // Read the deep link once on the client; the static render has no query string.
  useEffect(() => {
    const params = new URLSearchParams(location.search);
    const wanted = params.get('example');
    if (wanted && LOADERS[wanted]) {
      setExample(wanted);
    }
    const fmt = params.get('format');
    if (fmt) {
      setFormat(fmt);
    }
    setOpts(parseOpts(params.get('opts')));
    setFromUrl(true);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  useEffect(() => {
    let current = true;
    setLoadError(false);
    LOADERS[example]()
      .then((m) => {
        if (current) {
          setData(m.default as ExampleData);
        }
      })
      .catch(() => {
        if (current) {
          setLoadError(true);
        }
      });
    return () => {
      current = false;
    };
  }, [example]);

  // An unknown format (from the URL, or missing from the new Example) falls back to the default.
  const formats = data?.formats ?? [];
  const sample = formats.find((f) => f.id === format) ?? formats.find((f) => f.id === DEFAULT_FORMAT) ?? formats[0];
  const shownFormat = sample?.id ?? format;

  // The selected variant: the option state picks one pre-captured result, falling back to the baseline sample.
  const options = sample?.options ?? [];
  const key = variantKey(options, opts);
  const index = sample?.variants?.[key];
  const shown: {call: string; output: string; error: string | null} | undefined =
    (index !== undefined ? sample?.results?.[index] : undefined) ?? sample;
  const optsParam = formatOpts(options, opts);

  // Write the URL once the chosen Example's data has loaded, so the options belong to the shown format.
  useEffect(() => {
    if (fromUrl && data && data.id === example && sample) {
      history.replace({
        search: `?format=${encodeURIComponent(shownFormat)}&example=${encodeURIComponent(example)}${
          optsParam ? `&opts=${optsParam}` : ''
        }`,
      });
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [fromUrl, data, example, shownFormat, optsParam]);

  function update(nextExample: string, nextFormat: string) {
    setExample(nextExample);
    setFormat(nextFormat);
  }

  return (
    <Layout
      title="Examples"
      description="See how Apache Juneau serializes records, beans, collections, dates, enums and Optionals in every supported format.">
      <main className={`container ${styles.page}`}>
        <h1>Examples</h1>
        <p>
          Pick a Java shape and a format to see what Juneau writes. Every output below was captured from the real
          marshallers.
        </p>
        <div className={styles.pickers}>
          <div className={styles.formatPicker}>
            <label htmlFor="ex-example">Example</label>
            <select id="ex-example" className={styles.formatSelect} value={example}
              onChange={(e) => update(e.target.value, shownFormat)}>
              {EXAMPLES.map((x) => (
                <option key={x.id} value={x.id}>{x.label}</option>
              ))}
            </select>
          </div>
          <div className={styles.formatPicker}>
            <label htmlFor="ex-format">Format</label>
            <select id="ex-format" className={styles.formatSelect} value={shownFormat}
              onChange={(e) => update(example, e.target.value)}>
              {GROUP_LABELS.map((g) => (
                <optgroup key={g.group} label={g.label}>
                  {formats.filter((f) => f.group === g.group).map((f) => (
                    <option key={f.id} value={f.id}>{f.label}</option>
                  ))}
                </optgroup>
              ))}
            </select>
          </div>
        </div>
        {options.length > 0 && (
          <fieldset id="ex-options" className={styles.options}>
            <legend>Options</legend>
            {groupedOptions(options).map((g) => (
              <div key={g.group} className={styles.optionGroup}>
                <span className={styles.groupCaption}>{g.group}</span>
                {g.options.map((o) => (
                  <label key={o.id} className={styles.optionLabel}>
                    <input type="checkbox" checked={opts[o.id] ?? o.default}
                      onChange={(e) => setOpts((s) => ({...s, [o.id]: e.target.checked}))} />
                    {o.label}
                  </label>
                ))}
              </div>
            ))}
          </fieldset>
        )}
        {loadError && <p className={styles.unsupported}>This example could not be loaded.</p>}
        {data && sample && shown && (
          <>
            <div className={styles.sampleLabel}>Input</div>
            <CodeBlock language="java">{data.input}</CodeBlock>
            <div className={styles.sampleLabel}>Code</div>
            <CodeBlock language="java">{shown.call}</CodeBlock>
            <div className={styles.sampleLabel}>{sample.binary ? 'Output (binary, shown as hex)' : 'Output'}</div>
            {shown.error !== null && <p className={styles.unsupported}>Not supported for this shape.</p>}
            <div className={styles.output}>
              <CodeBlock language={shown.error !== null ? 'text' : sample.language}>
                {shown.error !== null ? shown.error : shown.output}
              </CodeBlock>
            </div>
          </>
        )}
      </main>
    </Layout>
  );
}
