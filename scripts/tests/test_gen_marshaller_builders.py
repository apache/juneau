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
"""Tests for gen-marshaller-builders.py: table completeness, idempotence and drift detection."""

import json
import shutil
import subprocess
import sys
from pathlib import Path

SCRIPTS = Path(__file__).resolve().parent.parent
REPO = SCRIPTS.parent
GENERATOR = SCRIPTS / "gen-marshaller-builders.py"
TABLE = SCRIPTS / "marshaller-builders.json"
FACADE_DIR = REPO / "juneau-core/juneau-marshall/src/main/java/org/apache/juneau/marshall/marshaller"
NOT_FACADES = {"Marshaller", "CharMarshaller", "StreamMarshaller", "MarshallUtils", "package-info"}

# The number of facades the table must cover.  Every facade file must have a row once this reaches the full set.
EXPECT_ROWS = 69
FULL_SET = 69


def run(*args, root=None):
    cmd = [sys.executable, "-B", "-I", str(GENERATOR), *args]
    if root is not None:
        cmd += ["--root", str(root)]
    return subprocess.run(cmd, capture_output=True, text=True)


def temp_root(tmp_path):
    """A copy of the facade directory under a throwaway repository root."""
    dest = tmp_path / FACADE_DIR.relative_to(REPO)
    dest.mkdir(parents=True)
    for f in FACADE_DIR.glob("*.java"):
        shutil.copy(f, dest / f.name)
    return tmp_path


def rows():
    return json.loads(TABLE.read_text())


def test_row_count_and_base_split():
    r = rows()
    assert len(r) == EXPECT_ROWS
    if EXPECT_ROWS == FULL_SET:
        assert sum(1 for x in r if x["base"] is None) == 31
        assert sum(1 for x in r if x["base"] is not None) == 38


def test_every_row_has_a_facade_file_and_every_facade_has_a_row():
    names = {x["facade"] for x in rows()}
    for n in names:
        assert (FACADE_DIR / (n + ".java")).is_file(), n
    if EXPECT_ROWS == FULL_SET:
        files = {p.stem for p in FACADE_DIR.glob("*.java")} - NOT_FACADES
        assert files == names


def test_expect_flag_rejects_a_wrong_row_count():
    assert run("--expect", str(len(rows()) + 1)).returncode == 2


def test_generate_is_idempotent(tmp_path):
    root = temp_root(tmp_path)
    assert run(root=root).returncode == 0
    assert run("--check", root=root).returncode == 0
    snapshot = {p.name: p.read_text() for p in (root / FACADE_DIR.relative_to(REPO)).glob("*.java")}
    assert run(root=root).returncode == 0
    assert snapshot == {p.name: p.read_text() for p in (root / FACADE_DIR.relative_to(REPO)).glob("*.java")}


def test_check_fails_when_a_generated_region_is_edited(tmp_path):
    root = temp_root(tmp_path)
    assert run(root=root).returncode == 0
    victim = root / FACADE_DIR.relative_to(REPO) / "Json.java"
    victim.write_text(victim.read_text().replace("public static Builder create()", "public static Builder create2()"))
    assert run("--check", root=root).returncode == 1


def test_check_fails_when_the_region_is_missing(tmp_path):
    root = temp_root(tmp_path)
    victim = root / FACADE_DIR.relative_to(REPO) / "Json.java"
    text = victim.read_text()
    victim.write_text(text[:text.index("\t// BEGIN GENERATED BUILDER")] + "}\n")
    assert run("--check", root=root).returncode == 1


def test_committed_facades_are_up_to_date():
    assert run("--check").returncode == 0
