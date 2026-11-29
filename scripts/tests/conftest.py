# ***************************************************************************************************************************
# * Licensed to the Apache Software Foundation (ASF) under one or more contributor license agreements.  See the NOTICE file
# * distributed with this work for additional information regarding copyright ownership.  The ASF licenses this file
# * to you under the Apache License, Version 2.0 (the "License"); you may not use this file except in compliance
# * with the License.  You may obtain a copy of the License at
# *
# *  http://www.apache.org/licenses/LICENSE-2.0
# *
# * Unless required by applicable law or agreed to in writing, software distributed under the License is distributed on an
# * "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.  See the License for the
# * specific language governing permissions and limitations under the License.
# ***************************************************************************************************************************
"""
Keep the scripts tests from writing run history into the real ~/.cache/juneau-terminal/history, and the shared fixtures for
the tests that need history on: run_history (F1), fake_reports (F2) and history_record (F3).
"""

import importlib.util
import os
import shutil
import sys
import tempfile
from pathlib import Path
from types import SimpleNamespace

import pytest

RUN_MODULE_PATH = Path(__file__).resolve().parent.parent.parent / "juneau-terminal" / "src" / "main" / "python" / "juneau_terminal.py"


@pytest.fixture(autouse=True)
def _no_nested_script_tests(monkeypatch):
    """test.py's Python Tests step runs this suite; a test that drives test.py's _main() must not launch it again."""
    monkeypatch.setenv("JUNEAU_SCRIPT_TESTS_ACTIVE", "1")


@pytest.fixture(scope="session", autouse=True)
def _no_real_run_history():
    tmp = tempfile.mkdtemp(prefix="juneau-terminal-test-history-")
    names = ("JUNEAU_TERMINAL_HISTORY", "JUNEAU_TERMINAL_HISTORY_DIR")
    saved = {n: os.environ.get(n) for n in names}
    os.environ["JUNEAU_TERMINAL_HISTORY"] = "0"
    os.environ["JUNEAU_TERMINAL_HISTORY_DIR"] = tmp
    try:
        yield
    finally:
        for n, v in saved.items():
            if v is None:
                os.environ.pop(n, None)
            else:
                os.environ[n] = v
        shutil.rmtree(tmp, ignore_errors=True)


@pytest.fixture(autouse=True)
def _no_real_jdk_passes(monkeypatch, tmp_path):
    """push.py and test.py record green gates in ~/.cache/juneau-terminal/jdk-passes.json; point it at a scratch file."""
    monkeypatch.setenv("JUNEAU_JDK_PASSES", str(tmp_path / "jdk-passes.json"))


@pytest.fixture(autouse=True)
def _full_console(monkeypatch):
    """push.main() exports the board console default into os.environ; pin the full console for every test (set,
    not unset, so teardown restores it) so that export cannot leak into later tests.  Tests of the default or of
    the flag/env precedence set JUNEAU_TERMINAL_CONSOLE themselves."""
    monkeypatch.setenv("JUNEAU_TERMINAL_CONSOLE", "full")


# Every JUNEAU_TERMINAL_* variable that points a session at a live parent run (its logs, cancel command, markers, result,
# header and pending/overall rows, or the fact that one is active).  JUNEAU_TERMINAL_CONSOLE, _DETAIL and _HISTORY* are
# settings, not pointers, and are handled by their own fixtures.
LIVE_RUN_ENV = (
    "JUNEAU_TERMINAL_ACTIVE", "JUNEAU_TERMINAL_SESSION", "JUNEAU_TERMINAL_LIVE", "JUNEAU_TERMINAL_N_BASE", "JUNEAU_TERMINAL_LABEL_WIDTH",
    "JUNEAU_TERMINAL_FULL_LOG", "JUNEAU_TERMINAL_BOARD_LOG", "JUNEAU_TERMINAL_CANCEL", "JUNEAU_TERMINAL_HEADER",
    "JUNEAU_TERMINAL_PENDING", "JUNEAU_TERMINAL_OVERALL", "JUNEAU_TERMINAL_HANDBACK",
    "JUNEAU_TERMINAL_MARKERS_FILE", "JUNEAU_TERMINAL_RESULT", "JUNEAU_TERMINAL_RESULT_PARTS",
)


@pytest.fixture(autouse=True)
def _no_outer_run_files(monkeypatch):
    """A run under watch-run.sh or push.py exports its live-run variables (see LIVE_RUN_ENV) to this suite; drop them so
    the tests see the same run state as under a plain run (and don't write the outer run's logs or files)."""
    for name in LIVE_RUN_ENV:
        monkeypatch.delenv(name, raising=False)


# Host-console variables: tmux itself, plus the push.py / test.py / engine variables that choose or point at a console.  A
# test that inherits them can make push.main() or test.main() open real tmux panes (or re-exec itself into them), so every
# test starts without them.  A test that needs one sets it with monkeypatch.setenv in its own body (autouse runs first).
HOST_CONSOLE_ENV = (
    "TMUX", "TMUX_PANE", "JUNEAU_PUSH_ACTIVE", "JUNEAU_TERMINAL_MODE", "JUNEAU_TERMINAL_KEEP", "JUNEAU_TERMINAL_ATTACH_CMD",
    "JUNEAU_TERMINAL_ENGINE", "JUNEAU_TERMINAL_FINAL_FILE", "JUNEAU_TERMINAL_TOOLBAR", "JUNEAU_TERMINAL_RECORD",
    "JUNEAU_TERMINAL_PLAYWRIGHT_JSON", "JUNEAU_TERMINAL_PLAYWRIGHT_MARKERS", "JUNEAU_TERMINAL_PLAYWRIGHT_REPORTER",
)


@pytest.fixture(autouse=True)
def _no_host_console(monkeypatch):
    """Never inherit the host's tmux session or console selection: no test may open real tmux panes or re-exec push.py."""
    for name in HOST_CONSOLE_ENV:
        monkeypatch.delenv(name, raising=False)


@pytest.fixture(autouse=True)
def _no_real_mvn(monkeypatch, tmp_path):
    """Put a stub `mvn` first on PATH so a test that runs a literal `mvn ...` command never starts a real Maven."""
    stub_dir = tmp_path / "stub-bin"
    stub_dir.mkdir()
    stub = stub_dir / "mvn"
    stub.write_text("#!/bin/sh\necho \"stub mvn $*\"\nexit 0\n", encoding="utf-8")
    stub.chmod(0o755)
    monkeypatch.setenv("PATH", f"{stub_dir}{os.pathsep}{os.environ.get('PATH', '')}")


@pytest.fixture(autouse=True)
def _private_mvn_lock(monkeypatch, tmp_path):
    """Point the shared Maven lock (mvn_lock.py) and its priority queue at tmp_path, and forget any lock a parent push
    holds, so no test or subprocess it starts (they inherit os.environ) can take or wait on the real
    /tmp/claude-501/juneau-mvn.lockdir.  A run that hangs would otherwise block every other push and build."""
    monkeypatch.setenv("JUNEAU_MVN_LOCKDIR", str(tmp_path / "mvn-lock.lockdir"))
    monkeypatch.setenv("JUNEAU_MVN_PRIORITY_DIR", str(tmp_path / "mvn-lock.priority"))
    monkeypatch.delenv("JUNEAU_MVN_LOCK_HELD", raising=False)


@pytest.fixture(autouse=True)
def _no_push_sound(monkeypatch):
    """Keep push.py's end-of-run bell and sound silent in every test, including subprocess runs (they inherit it)."""
    monkeypatch.setenv("JUNEAU_PUSH_NO_SOUND", "1")


def load_juneau_terminal():
    """The juneau_terminal module the scripts share (sys.modules["juneau_terminal"]), loaded from the tree if not yet loaded."""
    module = sys.modules.get("juneau_terminal")
    if module is None:
        spec = importlib.util.spec_from_file_location("juneau_terminal", RUN_MODULE_PATH)
        module = importlib.util.module_from_spec(spec)
        sys.modules["juneau_terminal"] = module
        saved, sys.dont_write_bytecode = sys.dont_write_bytecode, True
        try:
            spec.loader.exec_module(module)
        finally:
            sys.dont_write_bytecode = saved
    return module


def _drop_history():
    module = sys.modules.get("juneau_terminal")
    if module is not None and getattr(module, "_history", None) is not None:
        module.unsubscribe(module._history)
        module._history = None


@pytest.fixture
def run_history(monkeypatch, tmp_path):
    """
    F1: run history on for one test, written under tmp_path/history.  argv[0] is /x/scripts/test.py so the writer's
    script_name() is "test", whatever runs the tests.  Yields a helper: start(repo) opens this process's History (for
    tests that drive run_tool directly), store(script="test", repo=...) is the HistoryStore a reader would open, and
    jr() is the juneau_terminal module now in sys.modules.
    """
    monkeypatch.delenv("JUNEAU_TERMINAL_HISTORY", raising=False)
    monkeypatch.setenv("JUNEAU_TERMINAL_HISTORY_DIR", str(tmp_path / "history"))
    monkeypatch.setattr(sys, "argv", ["/x/scripts/test.py"])
    _drop_history()

    def start(repo):
        load_juneau_terminal().history_start(repo)

    def store(script="test", repo=None):
        return load_juneau_terminal().HistoryStore(repo, script)

    try:
        yield SimpleNamespace(start=start, store=store, jr=load_juneau_terminal, root=tmp_path / "history")
    finally:
        _drop_history()


REACTOR_TEXT = """\
[INFO] ------------------------------------------------------------------------
[INFO] Reactor Summary for Fake 1.0:
[INFO]
[INFO] Module A ........................................... SUCCESS [ 10.0 s]
[INFO] Module B ........................................... SUCCESS [ 20.0 s]
[INFO] ------------------------------------------------------------------------
[INFO] BUILD SUCCESS
"""


def _module(root, path, name, report, test_class, tests, seconds, source=None):
    directory = root / path
    reports = directory / "target" / "surefire-reports"
    reports.mkdir(parents=True)
    (directory / "pom.xml").write_text(
        '<project xmlns="http://maven.apache.org/POM/4.0.0">'
        f"<artifactId>{path}</artifactId><name>{name}</name></project>", encoding="utf-8")
    (reports / report).write_text(
        f'<testsuite name="{test_class}" tests="{tests}" time="{seconds}"></testsuite>', encoding="utf-8")
    if source is not None:
        java = directory / "src" / "test" / "java" / Path(*test_class.split(".")).with_suffix(".java")
        java.parent.mkdir(parents=True)
        java.write_text(source, encoding="utf-8")


@pytest.fixture
def fake_reports(tmp_path):
    """
    F2: a two-module tree with Surefire reports: mod-a (a.ATest, 3 tests, 4.5 s, bucket core) and mod-b (b.BTest,
    1 test, 7.0 s, bucket container.springboot from its @SpringbootTest source).  Each module's pom has a <name>
    ("Module A", "Module B"); `text` is Maven output whose Reactor Summary gives them 10.0 s and 20.0 s.
    """
    root = tmp_path / "tree"
    root.mkdir()
    (root / "pom.xml").write_text("<project><artifactId>root</artifactId>"
                                  "<modules><module>mod-a</module><module>mod-b</module></modules></project>",
                                  encoding="utf-8")
    _module(root, "mod-a", "Module A", "TEST-a.ATest.xml", "a.ATest", 3, 4.5)
    _module(root, "mod-b", "Module B", "TEST-b.BTest.xml", "b.BTest", 1, 7.0,
            source="package b;\n@SpringbootTest\nclass BTest {}\n")
    return SimpleNamespace(root=root, text=REACTOR_TEXT)


@pytest.fixture
def history_record():
    """F3: a factory for a valid v1 `tests` record; keyword arguments override or add fields."""
    def make(**over):
        record = {"v": 1, "ts": "2026-10-14T00:00:00Z", "step": "tests", "tool": "maven", "sig": "s1",
                  "commit": "abc1234", "ok": True, "complete": True, "wall_s": 100.0, "tests": 4,
                  "series": {"surefire_s": {"mod-a": 4.5, "mod-b": 7.0}}}
        record.update(over)
        return record
    return make
