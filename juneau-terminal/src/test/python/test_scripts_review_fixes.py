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
"""Unit tests for the PR #2182 review fixes: zip entry containment, session-name matching, the running-run scope, the refusal
hint, the launcher's environment file, the exit file on every watch path and the pane-open failure message.  No tmux needed."""

import contextlib
import io
import json
import os
import shutil
import tempfile
import unittest
import unittest.mock
import zipfile
from pathlib import Path

import scripts_support  # noqa: F401  (puts src/main/python on sys.path)
from tmux_support import BIN      # also puts BIN on sys.path

import bootstrap
from juneau_terminal_scripts import mode
from terminal_engine import runner, watch


class ExtractContainmentTest(unittest.TestCase):

    def setUp(self):
        self.tmp = Path(tempfile.mkdtemp()).resolve()
        self.addCleanup(shutil.rmtree, self.tmp, True)

    def _zip(self, *names):
        path = self.tmp / "t.zip"
        with zipfile.ZipFile(path, "w") as z:
            z.writestr("juneau_terminal_scripts/bin/engine.py", "X = 1\n")
            for n in names:
                z.writestr(n, "evil\n")
        return path

    def test_dot_dot_entry_is_rejected_and_nothing_is_written_outside(self):
        src = self._zip("juneau_terminal_scripts/bin/../../../escaped.txt")
        dest = self.tmp / "dest"
        with self.assertRaises(bootstrap.BootstrapError):
            bootstrap._extract_bin(src, dest)
        self.assertFalse((self.tmp / "escaped.txt").exists())

    def test_absolute_and_backslash_entries_are_rejected(self):
        for name in ("juneau_terminal_scripts/bin//etc/x", "juneau_terminal_scripts/bin/a\\..\\b"):
            archive = self._zip(name)
            with self.subTest(name=name), self.assertRaises(bootstrap.BootstrapError):
                bootstrap._extract_bin(archive, self.tmp / "d2")

    def test_a_normal_nested_entry_still_extracts(self):
        src = self._zip("juneau_terminal_scripts/bin/terminal_engine/mouse.py")
        bootstrap._extract_bin(src, self.tmp / "ok")
        self.assertTrue((self.tmp / "ok" / "terminal_engine" / "mouse.py").is_file())


class SessionAndLeaderTest(unittest.TestCase):

    def test_sessions_match_the_stem_exactly(self):
        def fake(*args, env=None):
            if args[0] == "list-sessions":
                return 0, "jt-push-123 0\njt-push-docs-456 0\njt-push-9x 0\n"
            return 0, "running"
        with unittest.mock.patch.object(mode, "_tmux", fake):
            self.assertEqual([s[0] for s in mode._sessions("push", {})], ["jt-push-123"])

    def test_no_pane_variable_never_matches_another_windows_run(self):
        def fake(*args, env=None):
            if args[0] == "-V":
                return 0, "tmux 3.4"
            return 0, "%7 running|%1|@2\n"
        with unittest.mock.patch.object(mode, "_tmux", fake), unittest.mock.patch.dict(os.environ, {"TMUX": "x"}):
            os.environ.pop("TMUX_PANE", None)
            self.assertIsNone(mode.running_leader("s.py"))

    def test_refusal_hint_names_the_absolute_tmux_pane_path(self):
        err = io.StringIO()
        with unittest.mock.patch.object(mode, "running_leader", return_value="%7"), \
                unittest.mock.patch.object(mode, "engine_script", return_value=Path("/abs/bin/tmux-pane.sh")), \
                contextlib.redirect_stderr(err):
            self.assertEqual(mode._launch_inside("s.py", "/", "t", False, ["x"], engine="direct"), mode.EXIT_REFUSED)
        self.assertIn("/abs/bin/tmux-pane.sh cancel %7", err.getvalue())


class EnvFileTest(unittest.TestCase):

    def test_the_launchers_environment_is_adopted_and_the_file_deleted(self):
        fd, path = tempfile.mkstemp()
        with os.fdopen(fd, "w") as f:
            json.dump({"JT_TEST_VAR": "from-launcher", "TMUX": "stale", "TMUX_PANE": "%99"}, f)
        with unittest.mock.patch.dict(os.environ, {"TMUX": "live", "TMUX_PANE": "%1", watch.ENV_FILE_ENV: path}):
            watch.load_env_file()
            self.assertEqual(os.environ["JT_TEST_VAR"], "from-launcher")
            self.assertEqual(os.environ["TMUX"], "live")
            self.assertEqual(os.environ["TMUX_PANE"], "%1")
            self.assertNotIn(watch.ENV_FILE_ENV, os.environ)
            os.environ.pop("JT_TEST_VAR")
        self.assertFalse(os.path.exists(path))


class ExitFileTest(unittest.TestCase):

    def test_every_early_return_writes_the_exit_file(self):
        final = tempfile.mktemp(prefix="jt-final-test-")
        self.addCleanup(lambda: [os.path.exists(p) and os.unlink(p) for p in (final, final + ".exit")])
        with unittest.mock.patch.dict(os.environ, {watch.FINAL_FILE_ENV: final} if hasattr(watch, "FINAL_FILE_ENV")
                                      else {"JUNEAU_TERMINAL_FINAL_FILE": final}), \
                contextlib.redirect_stderr(io.StringIO()):
            os.environ.pop("TMUX", None)
            self.assertEqual(watch.main(["--", "echo", "hi"]), 2)       # not inside tmux
        self.assertEqual(Path(final + ".exit").read_text().strip(), "2")

    def test_unwritable_log_dir_writes_the_exit_file(self):
        final = tempfile.mktemp(prefix="jt-final-test-")
        blocker = tempfile.mkstemp()[1]
        self.addCleanup(lambda: [os.path.exists(p) and os.unlink(p) for p in (final, final + ".exit", blocker)])
        env = {"JUNEAU_TERMINAL_FINAL_FILE": final, "TMUX": "x", "JUNEAU_TERMINAL_LOG_DIR": blocker + "/sub",
               "JUNEAU_TERMINAL_TOOLBAR": "0"}
        with unittest.mock.patch.dict(os.environ, env), unittest.mock.patch.object(watch, "tmux_out", return_value="tmux 3.4"):
            self.assertEqual(watch.main(["--", "echo", "hi"]), 1)
        self.assertEqual(Path(final + ".exit").read_text().strip(), "1")


class PaneOpenFailureTest(unittest.TestCase):

    def test_split_window_failure_prints_tmuxs_message_and_leaves_no_state_dir(self):
        tmpdir = tempfile.mkdtemp()
        self.addCleanup(shutil.rmtree, tmpdir, True)
        err = io.StringIO()
        with unittest.mock.patch.dict(os.environ, {"TMUX": "x", "TMPDIR": tmpdir}), \
                unittest.mock.patch.object(runner, "tmux", return_value=(1, "no space for new pane\n")), \
                contextlib.redirect_stderr(err):
            rc = runner.run(["--", "true"])
        self.assertEqual(rc, 2)
        self.assertIn("no space for new pane", err.getvalue())
        self.assertEqual(os.listdir(tmpdir), [])


if __name__ == "__main__":
    unittest.main()
