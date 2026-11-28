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
"""--mode / --keep: the pane titles, the keep default, the launcher's exit code and, on a throwaway tmux server, a paused run's
kept panes being replaced by the next run's."""

import json
import os
import shutil
import subprocess
import sys
import time
import uuid
from argparse import Namespace
from pathlib import Path

import pytest

import release  # scripts/release.py, importable via conftest's sys.path

pytestmark = pytest.mark.usefixtures("clean_env")


@pytest.fixture(autouse=True)
def _outside_tmux(monkeypatch):
    """No test may open panes in the tmux the suite runs in; the end-to-end case aims its own runs at a private server."""
    monkeypatch.delenv("TMUX", raising=False)
    monkeypatch.delenv("TMUX_PANE", raising=False)

SCRIPTS = Path(release.__file__).resolve().parent
ACTIVE = {"phase": "rc", "last": "vote-gate", "details": {"version": "9.2.1", "rc": 1, "branch": "b"}}


def seed(home, data=ACTIVE):
    p = home / "runs" / "9.2.1" / "run.json"
    p.parent.mkdir(parents=True, exist_ok=True)
    p.write_text(json.dumps({"schema": 1, **data}))


def ns(**kw):
    base = {"revert": False, "resume": False, "version": None, "params": None, "keep": None, "mode": None, "attempt_dir": None}
    return Namespace(**{**base, **kw})


# ---- the parser ----------------------------------------------------------------------------------------------------

def test_help_lists_mode_and_keep(capsys):
    assert release.main(["--help"]) == 0
    out = capsys.readouterr().out
    assert "--mode" in out and "--keep" in out


@pytest.mark.parametrize("argv", [["--mode", "bogus"], ["--keep", "sometimes"]])
def test_bad_mode_or_keep_exits_2(argv, home, capsys):
    assert release.main(["--home", str(home), "--list-steps", *argv]) == 2


def test_list_steps_never_applies_the_mode(home, capsys, monkeypatch):
    monkeypatch.setattr(release, "apply_mode", lambda *a: pytest.fail("--list-steps applied the mode"))
    assert release.main(["--home", str(home), "--list-steps", "--mode", "split"]) == 0


# ---- pane titles ---------------------------------------------------------------------------------------------------

def test_pane_titles():
    assert release.pane_title(ns(version="9.2.1"), {}) == "release juneau 9.2.1"
    assert release.pane_title(ns(resume=True), ACTIVE) == "resume release 9.2.1"
    assert release.pane_title(ns(revert=True), ACTIVE) == "revert release 9.2.1"
    assert release.pane_title(ns(), {}) == "release juneau"


def test_new_release_title_reads_the_params_file_version(monkeypatch, tmp_path):
    monkeypatch.setattr(release.params, "load", lambda path: Namespace(version="9.3.0"))
    assert release.pane_title(ns(params=tmp_path / "p.yml"), {}) == "release juneau 9.3.0"


def test_an_unreadable_params_file_leaves_the_version_out(monkeypatch, tmp_path):
    def boom(path):
        raise ValueError("bad file")
    monkeypatch.setattr(release.params, "load", boom)
    assert release.pane_title(ns(params=tmp_path / "p.yml"), {}) == "release juneau"


# ---- apply_mode ----------------------------------------------------------------------------------------------------

@pytest.fixture
def fake_mode(monkeypatch):
    if not os.environ.get("JUNEAU_TERMINAL_PY"):
        pytest.skip("needs JUNEAU_TERMINAL_PY toolkit")
    """Record mode.apply's arguments instead of resolving anything; `result` sets what it returns."""
    release.bootstrap.load(release.REPO_DIR / "pom.xml", terminal=False, cache_dir=release.TOOLKIT_CACHE)
    from juneau_terminal_scripts import mode
    calls, state = [], {"result": mode.Applied("dash", False, 0)}

    def apply(args, argv=None, **kw):
        calls.append((Namespace(**vars(args)), argv, kw))
        return state["result"]
    monkeypatch.setattr(release.bootstrap, "load", lambda *a, **k: None)
    monkeypatch.setattr(mode, "apply", apply)
    return calls, state, mode


def test_keep_defaults_to_always_so_a_pause_stays_up(fake_mode):
    calls, _, _ = fake_mode
    assert release.apply_mode(ns(), ["--resume"], "resume release 9.2.1") is None
    args, argv, kw = calls[-1]
    assert args.keep == "always"
    assert argv == ["--resume"]
    assert kw["title"] == "resume release 9.2.1"
    assert kw["script"] == str(release.SCRIPT)
    assert kw["oneshot"] is False
    assert kw.get("no_close_kept", False) is False      # the next run closes the earlier run's kept panes


def test_keep_flag_and_environment_beat_the_default(fake_mode, monkeypatch):
    calls, _, _ = fake_mode
    release.apply_mode(ns(keep="fail"), [], "t")
    assert calls[-1][0].keep == "fail"
    monkeypatch.setenv("JUNEAU_TERMINAL_KEEP", "never")
    release.apply_mode(ns(), [], "t")
    assert calls[-1][0].keep is None                    # left for mode.apply to read the variable


def test_a_jrm_launch_is_oneshot(fake_mode, tmp_path):
    calls, _, _ = fake_mode
    release.apply_mode(ns(attempt_dir=tmp_path), [], "t")
    assert calls[-1][2]["oneshot"] is True


def test_the_launcher_returns_the_inner_exit_code(fake_mode):
    _, state, mode = fake_mode
    state["result"] = mode.Applied("split", True, 4)
    assert release.apply_mode(ns(), [], "t") == 4


def test_main_returns_the_launcher_code_without_loading_the_run(fake_mode, home, monkeypatch):
    _, state, mode = fake_mode
    state["result"] = mode.Applied("split", True, 0)
    seed(home)
    monkeypatch.setattr(release.Deps, "real", classmethod(lambda cls, args: pytest.fail("the launcher loaded the run")))
    assert release.main(["--home", str(home), "--resume", "--mode", "split"]) == 0


def test_a_toolkit_without_mode_runs_as_dash_with_a_warning(monkeypatch, capsys):
    if not os.environ.get("JUNEAU_TERMINAL_PY"):
        pytest.skip("needs JUNEAU_TERMINAL_PY toolkit")
    release.bootstrap.load(release.REPO_DIR / "pom.xml", terminal=False, cache_dir=release.TOOLKIT_CACHE)
    monkeypatch.setattr(release.bootstrap, "load", lambda *a, **k: None)
    import juneau_terminal_scripts
    monkeypatch.delattr(juneau_terminal_scripts, "mode", raising=False)
    monkeypatch.setitem(sys.modules, "juneau_terminal_scripts.mode", None)     # import raises ImportError
    assert release.apply_mode(ns(), [], "t") is None
    assert "no usable mode module" in capsys.readouterr().err


def test_a_missing_toolkit_is_left_to_the_run_to_report(monkeypatch, capsys):
    def boom(*a, **k):
        raise release.bootstrap.BootstrapError("no toolkit")
    monkeypatch.setattr(release.bootstrap, "load", boom)
    assert release.apply_mode(ns(), [], "t") is None
    assert capsys.readouterr().err == ""


# ---- split end to end on a throwaway tmux server ---------------------------------------------------------------------

# Runs release.main with run_release replaced by a pause: nothing past the mode reaches a step, a secret or a server.  The
# launcher re-runs this stub (release.SCRIPT), so the inner dash run is patched the same way.
STUB = """import os, sys
sys.path.insert(0, %(scripts)r)
import release
release.SCRIPT = os.path.abspath(__file__)
def fake_run(args, deps, path, active):
    attempt = args.home / "attempts" / ("run-%%d" %% os.getpid())
    attempt.mkdir(parents=True)
    (attempt / "full.log").touch()
    log = release._external_full_log(attempt)
    print("inner mode=%%s full.log->%%s" %% (os.environ.get("JUNEAU_TERMINAL_MODE"), log), flush=True)
    print("paused: send the mail, then release.py --resume", flush=True)
    return 0
release.run_release = fake_run
release.Deps.real = classmethod(lambda cls, args: object())
sys.exit(release.main(sys.argv[1:]))
"""


def _tmux_reason():
    if not shutil.which("tmux"):
        return "tmux is not on PATH"
    if not os.environ.get("JUNEAU_TERMINAL_PY"):
        return "needs JUNEAU_TERMINAL_PY toolkit"
    sock = "jrm-probe-" + uuid.uuid4().hex[:8]
    try:
        r = subprocess.run(["tmux", "-L", sock, "new-session", "-d", "-s", "p", "true"], capture_output=True, timeout=15)
        subprocess.run(["tmux", "-L", sock, "kill-server"], capture_output=True, timeout=15)
    except (OSError, subprocess.SubprocessError) as e:
        return f"cannot start a private tmux server: {e}"
    return None if r.returncode == 0 else "cannot start a private tmux server (sandbox?)"


class Tmux:
    """A private tmux server (session `t`) and the environment the stub runs in, aimed at it."""

    def __init__(self, tmp):
        self.sock = "jrm-mode-" + uuid.uuid4().hex[:8]
        clean = {k: v for k, v in os.environ.items() if not k.startswith(("JUNEAU_TERMINAL_", "TMUX_PANE_RUN_", "TMUX"))}
        subprocess.run(["tmux", "-L", self.sock, "new-session", "-d", "-s", "t", "-x", "200", "-y", "50"], check=True, env=clean)
        path = self.tmux("display", "-p", "#{socket_path},#{pid},0").strip()
        agent = self.tmux("display", "-p", "-t", "t", "#{pane_id}").strip()
        (tmp / "tmp").mkdir()
        self.env = {**clean, "TMUX": path, "TMUX_PANE": agent, "TMPDIR": str(tmp / "tmp"), "TMUX_PANE_GRACE": "2",
                    "JUNEAU_TERMINAL_LOG_DIR": str(tmp / "logs"), "JUNEAU_TERMINAL_TOOLBAR": "0",
                    "JUNEAU_TERMINAL_PY": os.environ["JUNEAU_TERMINAL_PY"], "PYTHONDONTWRITEBYTECODE": "1",
                    "JRM_NO_OPEN": "1"}

    def tmux(self, *args):
        return subprocess.run(["tmux", "-L", self.sock, *args], capture_output=True, text=True).stdout

    def kept(self):
        """(title, state) of every kept pane on the server."""
        out = self.tmux("list-panes", "-a", "-F", "#{@tmux_state}|#{@tmux_title}")
        return [tuple(reversed(l.split("|", 1))) for l in out.splitlines() if l.startswith("kept")]

    def close(self):
        subprocess.run(["tmux", "-L", self.sock, "kill-server"], capture_output=True)


@pytest.fixture
def tmux_server(tmp_path):
    reason = _tmux_reason()
    if reason:
        pytest.skip(reason)
    t = Tmux(tmp_path)
    yield t
    t.close()


@pytest.mark.parametrize("engine", ["direct", "shim"])
def test_a_pause_keeps_its_panes_and_resume_then_revert_replace_them(engine, tmux_server, tmp_path):
    stub = tmp_path / "release_stub.py"
    stub.write_text(STUB % {"scripts": str(SCRIPTS)})
    home = tmp_path / "home"
    env = {**tmux_server.env, "JUNEAU_TERMINAL_ENGINE": engine}

    def run(*argv):
        r = subprocess.run([sys.executable, str(stub), "--home", str(home), "--mode", "split", *argv],
                           capture_output=True, text=True, env=env, timeout=90)
        return r.returncode, r.stdout + r.stderr

    code, out = run("--version", "9.2.1")
    assert code == 0, out
    assert "inner mode=dash" in out
    log = out.split("full.log->", 1)[1].split()[0]
    assert log != "None", out                           # watch-run passed JUNEAU_TERMINAL_FULL_LOG to the inner run
    links = list((home / "attempts").glob("*/full.log"))
    assert len(links) == 1 and links[0].is_symlink() and links[0].resolve() == Path(log).resolve()
    assert tmux_server.kept() == [("release juneau 9.2.1", "kept (exit 0)")]   # the pause stays readable

    seed(home)
    for argv, title in ((["--resume"], "resume release 9.2.1"), (["--revert"], "revert release 9.2.1")):
        code, out = run(*argv)
        assert code == 0, out
        deadline = time.time() + 10
        while len(tmux_server.kept()) != 1 and time.time() < deadline:
            time.sleep(0.1)
        assert tmux_server.kept() == [(title, "kept (exit 0)")]   # the earlier run's panes closed, a fresh pair kept
