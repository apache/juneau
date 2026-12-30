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
Tests for scripts/push.py: the --tracker-audit opt-in gate, and commit_and_push()'s
nothing-staged-vs-nothing-to-push distinction and unreviewed-changes guard (refuses to commit
or push while anything in the tree is unstaged or untracked-and-not-gitignored -- staging is
the operator's record of having reviewed a path, so this script commits the index exactly as
it finds it and never runs `git add .`).

Juneau-specific exception to this directory's usual byte-for-byte-identical-across-repos rule
(see README.md): push.py's opt-in gate pattern (`--tracker-audit`) only exists in juneau's
push.py (release-manager's push.py is a bare add/commit/push helper with no gates at all;
sandbox-support-console has no push.py). This file is therefore NOT copied to the other two
repos, unlike everything else in scripts/tests/.

The --tracker-audit central property under test is the one the task that introduced it
explicitly demanded: when --tracker-audit is not passed, the gate must be IMPOSSIBLE to observe
at runtime -- not just "returns early", but never even reaches subprocess.run.
test_off_path_never_invokes_subprocess pins that all the way down to the subprocess boundary.

commit_and_push()'s tests build REAL temporary git repositories (a bare repo standing in for
the GitHub remote, and a real clone of it) and let real git run against them, following the
same pattern as the board repo's reset-side-clones tests and for the same reason: this function's entire risk
is real git behavior (does a push actually move the remote ref? does a refused commit actually
leave the index untouched?), which a mocked subprocess would let pass while proving nothing.
Temp repos get their identity and config isolation from environment variables, never `git
config`. Nothing here ever touches the real juneau checkout or a real remote.
"""

from __future__ import annotations

import argparse
import builtins
import contextlib
import hashlib
import importlib.util
import inspect
import io
import json
import os
import pathlib
import re
import shutil
import subprocess
import sys
import types
from pathlib import Path

import pytest

SCRIPTS_DIR = Path(__file__).resolve().parent.parent


def _load_push_module():
    """Load scripts/push.py as a fresh module object (mirrors conftest.py's _load_script)."""
    path = SCRIPTS_DIR / "push.py"
    spec = importlib.util.spec_from_file_location("_undertest_push", path)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


@pytest.fixture
def push_module():
    """A fresh scripts/push.py module object, loaded once per test (see module docstring)."""
    return _load_push_module()


def _args(tracker_audit: bool) -> argparse.Namespace:
    """Just enough of push.py's parsed-args surface for maybe_run_tracker_audit_gate()."""
    return argparse.Namespace(tracker_audit=tracker_audit)


# ---------------------------------------------------------------------------------------
# Real-git fixtures for commit_and_push() / prechecks() / get_staged_paths() /
# check_unreviewed_changes(). Mirrors the board repo's reset-side-clones tests' hermetic_git_env and
# _run/_commit helpers.
# ---------------------------------------------------------------------------------------
@pytest.fixture(autouse=True)
def hermetic_git_env(monkeypatch):
    """Isolate every git subprocess from the developer's real git configuration and identity."""
    monkeypatch.setenv("GIT_CONFIG_GLOBAL", os.devnull)
    monkeypatch.setenv("GIT_CONFIG_SYSTEM", os.devnull)
    monkeypatch.setenv("GIT_AUTHOR_NAME", "Push Test")
    monkeypatch.setenv("GIT_AUTHOR_EMAIL", "push-test@example.invalid")
    monkeypatch.setenv("GIT_COMMITTER_NAME", "Push Test")
    monkeypatch.setenv("GIT_COMMITTER_EMAIL", "push-test@example.invalid")
    monkeypatch.setenv("GIT_TERMINAL_PROMPT", "0")


@pytest.fixture(autouse=True)
def packaging_tools_on_path(monkeypatch):
    """Report the packaging tools (uv, npm, ruby, twine) as on PATH, so the Prechecks row's `packaging tools` check
    passes on a machine without them (the GitHub runner has no uv or twine).  TestPackagingToolsCheck overrides it."""
    real_which = shutil.which
    tools = {"uv", "npm", "ruby", "twine"}
    monkeypatch.setattr(shutil, "which", lambda tool, *a, **k: f"/bin/{tool}" if tool in tools else real_which(tool, *a, **k))


@pytest.fixture(autouse=True)
def gh_ready(push_module):
    """Report `gh` as installed and logged in, so PR mode (the default) does not refuse on a machine without it.
    TestPrModeRefusals exercises the real detection."""
    push_module.gh_problem = lambda continuing=False: None


@pytest.fixture(autouse=True)
def uv_cache_primed(request, push_module):
    """Report the uv cache as primed, so the Prechecks row's `uv cache` check passes where the uv faked on PATH above
    has nothing to prime (the GitHub runner).  TestUvCacheCheck exercises the real helper."""
    if request.cls is None or request.cls.__name__ != "TestUvCacheCheck":
        push_module._uv_cache_warm = lambda online: True


def _run(cwd: Path, *argv: str) -> str:
    result = subprocess.run(argv, cwd=str(cwd), check=True, capture_output=True, text=True)
    return result.stdout.strip()


def _commit(repo: Path, message: str) -> str:
    _run(repo, "git", "add", "-A")
    _run(repo, "git", "commit", "-m", message)
    return _run(repo, "git", "rev-parse", "HEAD")


@pytest.fixture
def remote_repo(tmp_path: Path) -> Path:
    """A bare repo standing in for the GitHub remote, so a real `git push` behaves like the real thing."""
    bare = tmp_path / "remote.git"
    _run(tmp_path, "git", "init", "--bare", "-b", "master", str(bare))
    return bare


@pytest.fixture
def repo(tmp_path: Path, remote_repo: Path) -> Path:
    """
    A real clone of remote_repo on `master`, tracking origin/master, seeded with one commit
    that is already pushed -- i.e. exactly the state a working tree is in right after a normal,
    successful push: clean, and not ahead of its upstream.
    """
    seed = tmp_path / "seed"
    seed.mkdir()
    _run(seed, "git", "init", "-b", "master", ".")
    (seed / "README.md").write_text("first\n", encoding="utf-8")
    _commit(seed, "initial")
    _run(seed, "git", "remote", "add", "origin", str(remote_repo))
    _run(seed, "git", "push", "origin", "master")

    work = tmp_path / "work"
    _run(tmp_path, "git", "clone", str(remote_repo), str(work))
    return work


def _local_only_commit(repo_dir: Path, filename: str = "local.txt", message: str = "local work") -> str:
    """Commit directly to `repo_dir` without pushing -- a branch ahead of its upstream."""
    (repo_dir / filename).write_text("committed but never pushed\n", encoding="utf-8")
    return _commit(repo_dir, message)


@pytest.fixture
def docs_remote_repo(tmp_path: Path) -> Path:
    """
    A SEPARATE bare repo standing in for the juneau-docs remote -- deliberately distinct from
    remote_repo/repo (the juneau ones), since juneau-docs pushes to the
    juneau-docs sibling's own remote, not juneau's. A test that only reused the juneau fixtures
    unchanged could pass by accident even if a fix wired the wrong repo_dir/remote together.
    """
    bare = tmp_path / "docs-remote.git"
    _run(tmp_path, "git", "init", "--bare", "-b", "master", str(bare))
    return bare


@pytest.fixture
def docs_repo(tmp_path: Path, docs_remote_repo: Path, push_module) -> Path:
    """
    A real clone of docs_remote_repo, seeded with a stub scripts/build-docs.py that exits 0 (so
    tests can exercise the real pre_commit_hook smoke-check wiring without a real Docusaurus
    site), living at <tmp_path>/juneau-docs so juneau_root.parent / "juneau-docs" resolves to
    it. Also configures the repo-local (never global) git identity the docs Prechecks' identity
    check reads, so tests that run them see it satisfied.
    """
    seed = tmp_path / "docs-seed"
    seed.mkdir()
    _run(seed, "git", "init", "-b", "master", ".")
    (seed / "README.md").write_text("docs first\n", encoding="utf-8")
    (seed / "scripts").mkdir()
    (seed / "scripts" / "build-docs.py").write_text("import sys\nsys.exit(0)\n", encoding="utf-8")
    _commit(seed, "initial docs")
    _run(seed, "git", "remote", "add", "origin", str(docs_remote_repo))
    _run(seed, "git", "push", "origin", "master")

    work = tmp_path / "juneau-docs"
    _run(tmp_path, "git", "clone", str(docs_remote_repo), str(work))
    _run(work, "git", "config", "user.email", push_module.REQUIRED_GIT_EMAIL)
    _run(work, "git", "config", "user.name", "Push Test")
    return work


@pytest.fixture
def juneau_root(tmp_path: Path, docs_repo: Path) -> Path:
    """
    A juneau_root whose PARENT holds docs_repo at `<parent>/juneau-docs` -- the sibling-checkout
    layout push.py's juneau-docs hints and AI-artifacts check expect. Does not need to exist itself: neither
    function dereferences juneau_root directly, only juneau_root.parent.
    """
    return tmp_path / "juneau"




@pytest.fixture
def git_spy(push_module, monkeypatch):
    """Record every argv passed to push_module.subprocess.run while still running real git."""
    calls: list[list[str]] = []
    real_run = subprocess.run

    def _spy(cmd, *args, **kwargs):
        calls.append(list(cmd) if isinstance(cmd, (list, tuple)) else [cmd])
        return real_run(cmd, *args, **kwargs)

    monkeypatch.setattr(push_module.subprocess, "run", _spy)
    return calls


class TestArgparseWiring:
    """The --tracker-audit / --todo-audit flag itself: default OFF, both spellings work."""

    def test_default_is_off(self, push_module):
        parser = push_module.argparse.ArgumentParser()
        # Re-derive just the flag under test rather than re-implementing all of main()'s
        # parser setup here -- calling main()'s real parser construction would require a
        # positional "message" argument and would drag in every other flag's defaults too.
        parser.add_argument("--tracker-audit", "--todo-audit", action="store_true", dest="tracker_audit")
        args = parser.parse_args([])
        assert args.tracker_audit is False

    def test_both_spellings_set_the_same_dest(self, push_module):
        parser = push_module.argparse.ArgumentParser()
        parser.add_argument("--tracker-audit", "--todo-audit", action="store_true", dest="tracker_audit")
        assert parser.parse_args(["--tracker-audit"]).tracker_audit is True
        assert parser.parse_args(["--todo-audit"]).tracker_audit is True


class TestOffPathNeverInvokesTheGate:
    """The property the task explicitly requires: off means off, all the way down."""

    def test_maybe_run_returns_none_without_calling_run_tracker_audit_gate(self, push_module, monkeypatch):
        calls = []
        monkeypatch.setattr(push_module, "run_tracker_audit_gate", lambda *a, **k: calls.append((a, k)))

        result = push_module.maybe_run_tracker_audit_gate(_args(tracker_audit=False), Path("/irrelevant"), 1)

        assert result is None
        assert calls == []

    def test_off_path_never_invokes_subprocess(self, push_module, monkeypatch):
        """
        Strongest available proof: even subprocess.run itself -- the only way this gate could
        ever touch real runtime behavior -- is never called on the off path. This is checked
        against push_module.subprocess (the module's own imported reference), not the global
        subprocess module, so it can't pass by accident via a different import path.
        """
        def _boom(*_a, **_k):
            raise AssertionError("subprocess.run must not be called when --tracker-audit is off")

        monkeypatch.setattr(push_module.subprocess, "run", _boom)

        result = push_module.maybe_run_tracker_audit_gate(_args(tracker_audit=False), Path("/irrelevant"), 1)

        assert result is None

    def test_off_path_is_true_no_op_regardless_of_other_args(self, push_module, monkeypatch):
        """Same as above, but with a step_num/juneau_root that would be nonsensical if actually used."""
        monkeypatch.setattr(push_module.subprocess, "run", lambda *a, **k: pytest.fail("must not run"))
        result = push_module.maybe_run_tracker_audit_gate(_args(tracker_audit=False), Path("/does/not/exist"), 999)
        assert result is None


class TestOnPathDelegatesToTheGate:
    """Sanity check for the complementary path: --tracker-audit really does invoke the gate."""

    def test_maybe_run_calls_run_tracker_audit_gate_and_returns_its_status(self, push_module, monkeypatch):
        seen = {}

        def _fake_gate(juneau_root, step_num):
            seen["juneau_root"] = juneau_root
            seen["step_num"] = step_num
            return "pass"

        monkeypatch.setattr(push_module, "run_tracker_audit_gate", _fake_gate)

        result = push_module.maybe_run_tracker_audit_gate(_args(tracker_audit=True), Path("/repo"), 3)

        assert result == "pass"
        assert seen == {"juneau_root": Path("/repo"), "step_num": 3}


class TestRunTrackerAuditGateExitCodeMapping:
    """run_tracker_audit_gate()'s exit-code contract."""

    @pytest.mark.parametrize(
        ("returncode", "expected_status"),
        [
            (0, "pass"),
            (1, "fail"),
            (2, "error"),
            (77, "error"),  # anything undocumented is treated as an error, not silently ignored
        ],
    )
    def test_returncode_mapping(self, push_module, monkeypatch, returncode, expected_status):
        monkeypatch.setattr(
            push_module.subprocess,
            "run",
            lambda *a, **k: subprocess.CompletedProcess(args=a, returncode=returncode),
        )

        status = push_module.run_tracker_audit_gate(Path("/repo"), 1)

        assert status == expected_status

    def test_invokes_todo_status_audit_script_via_current_interpreter(self, push_module, monkeypatch):
        captured = {}

        def _fake_run(cmd, cwd, **kwargs):
            captured["cmd"] = cmd
            captured["cwd"] = cwd
            return subprocess.CompletedProcess(args=cmd, returncode=0)

        monkeypatch.setattr(push_module.subprocess, "run", _fake_run)

        push_module.run_tracker_audit_gate(Path("/repo"), 1)

        assert captured["cwd"] == Path("/repo")
        assert captured["cmd"][0] == push_module.sys.executable
        # The audit script and the tracker it scans both moved out of this repo on 2026-08-30,
        # consolidated into ~/Project Work/scripts/ and parameterized by --project instead of
        # one copy per repo (see run_tracker_audit_gate()'s docstring).
        assert captured["cmd"][1] == str(Path.home() / "Project Work" / "scripts" / "todo-status-audit.py")
        assert captured["cmd"][2:] == [
            "--project", "juneau",
            "--dir", str(Path.home() / "Project Work" / "todos" / "juneau"),
        ]


class TestUpstreamVerdictAheadBehind:
    """
    The upstream verdict commit_and_push() reads (the toolkit's git.upstream_verdict) against real
    git: the ahead count is the fix, so it needs to be right, not just the pre-existing behind count.
    """

    @staticmethod
    def _verdict(push_module, repo_dir):
        v = push_module.toolkit("git").upstream_verdict(repo_dir)
        return (v.status, v.ahead, v.behind)

    def test_clean_and_synced_is_zero_and_zero(self, push_module, repo):
        assert self._verdict(push_module, repo) == ("ok", 0, 0)

    def test_a_local_only_commit_is_one_ahead_zero_behind(self, push_module, repo):
        _local_only_commit(repo)
        assert self._verdict(push_module, repo) == ("ok", 1, 0)

    def test_an_upstream_only_commit_is_zero_ahead_one_behind(self, push_module, tmp_path, repo, remote_repo):
        other = tmp_path / "other-clone"
        _run(tmp_path, "git", "clone", str(remote_repo), str(other))
        _local_only_commit(other, filename="from-elsewhere.txt", message="pushed by someone else")
        _run(other, "git", "push", "origin", "master")

        assert self._verdict(push_module, repo) == ("behind", 0, 1)

    def test_no_upstream_configured_is_none_none(self, push_module, tmp_path):
        lone = tmp_path / "lone"
        lone.mkdir()
        _run(lone, "git", "init", "-b", "master", ".")
        (lone / "f.txt").write_text("x\n", encoding="utf-8")
        _commit(lone, "no remote at all")

        assert self._verdict(push_module, lone) == ("no-upstream", None, None)


class TestGetStagedPaths:
    """
    The sole definition of "what push.py will commit" now that `git add .` is gone: whatever
    is already in the index, because a staged path is the operator's record of having reviewed
    it.
    """

    def test_a_clean_index_reports_nothing(self, push_module, repo):
        assert push_module.get_staged_paths(repo) == []

    def test_a_staged_file_is_reported(self, push_module, repo):
        (repo / "reviewed.txt").write_text("staged by the operator\n", encoding="utf-8")
        _run(repo, "git", "add", "reviewed.txt")

        assert push_module.get_staged_paths(repo) == ["reviewed.txt"]

    def test_an_unstaged_modification_alone_is_not_reported(self, push_module, repo):
        (repo / "README.md").write_text("unstaged edit\n", encoding="utf-8")
        assert push_module.get_staged_paths(repo) == []


class TestCheckUnreviewedChanges:
    """
    The other half of the invariant: anything NOT staged. Unstaged modifications to tracked
    files and untracked, non-gitignored files are both "unreviewed"; gitignored untracked
    files are not (see check_unreviewed_changes()'s docstring for why).
    """

    def test_a_clean_tree_reports_nothing(self, push_module, repo):
        assert push_module.check_unreviewed_changes(repo) == []

    def test_an_unstaged_modification_to_a_tracked_file_is_reported(self, push_module, repo):
        (repo / "README.md").write_text("unstaged edit\n", encoding="utf-8")
        assert push_module.check_unreviewed_changes(repo) == ["README.md"]

    def test_an_untracked_non_ignored_file_is_reported(self, push_module, repo):
        (repo / "scratch.txt").write_text("brand new, not staged\n", encoding="utf-8")
        assert push_module.check_unreviewed_changes(repo) == ["scratch.txt"]

    def test_a_gitignored_untracked_file_is_not_reported(self, push_module, repo):
        (repo / ".gitignore").write_text("ignored.log\n", encoding="utf-8")
        _commit(repo, "add gitignore")
        (repo / "ignored.log").write_text("noise\n", encoding="utf-8")

        assert push_module.check_unreviewed_changes(repo) == []

    def test_a_staged_file_alone_is_not_reported(self, push_module, repo):
        """Staged content is reviewed content -- it's the other function's (get_staged_paths()) job."""
        (repo / "reviewed.txt").write_text("staged and reviewed\n", encoding="utf-8")
        _run(repo, "git", "add", "reviewed.txt")

        assert push_module.check_unreviewed_changes(repo) == []


class TestCommitAndPushFalseSuccessRegression:
    """
    The defect: a working tree with nothing staged but unpushed local commits used to be
    reported as "nothing to commit and push" (returning success) without ever running
    `git push`.

    This is the test that fails against the pre-fix code: the pre-fix push.py checked only
    whether the working tree was clean and returned success without consulting how far ahead
    of upstream the branch was, so it would report success here while the remote never moved.
    A test that only checked the return status/exit code would pass against that bug -- the
    assertion that matters is that the remote ref ACTUALLY ADVANCED.
    """

    def test_clean_tree_with_unpushed_commits_actually_pushes(self, push_module, repo, remote_repo, git_spy):
        local_head = _local_only_commit(repo)
        assert push_module.get_staged_paths(repo) == [], "index must be clean for this to be the regression case"
        assert push_module.check_unreviewed_changes(repo) == [], "tree must be clean too, or this proves nothing"

        status, _ = push_module.commit_and_push(repo, "irrelevant message", 4)

        assert status == "ok"
        remote_head = _run(remote_repo, "git", "rev-parse", "master")
        assert remote_head == local_head, "the remote must actually have moved, not just returned success"
        assert any(argv[:2] == ["git", "push"] for argv in git_spy), "git push must actually have run"

    def test_clean_tree_with_unpushed_commits_does_not_re_add_or_re_commit(self, push_module, repo, remote_repo, git_spy):
        """A clean tree skips the COMMIT step -- there is nothing new to stage or commit."""
        head_before = _local_only_commit(repo)
        git_spy.clear()  # discard the setup commit above; only commit_and_push()'s own git calls matter here

        status, _ = push_module.commit_and_push(repo, "irrelevant message", 4)

        assert status == "ok"
        assert _run(repo, "git", "rev-parse", "HEAD") == head_before, "no new commit should have been created"
        assert not any(argv[:2] == ["git", "add"] for argv in git_spy)
        assert not any(argv[:2] == ["git", "commit"] for argv in git_spy)

    def test_reports_distinguishable_text_from_an_actual_no_op(self, push_module, repo, remote_repo, capsys):
        """The output must never let a real push read like a no-op, or vice versa."""
        _local_only_commit(repo)
        push_module.commit_and_push(repo, "irrelevant message", 4)
        pushed_output = capsys.readouterr().out

        status, _ = push_module.commit_and_push(repo, "irrelevant message", 4)
        noop_output = capsys.readouterr().out

        assert status == "nothing_to_do"
        assert "nothing to commit or push" in noop_output.lower()
        assert "nothing to commit or push" not in pushed_output.lower()


class TestCommitAndPushGenuineNoOp:
    """Nothing staged AND nothing ahead of upstream is the one case that is truly a no-op."""

    def test_returns_nothing_to_do_and_touches_nothing(self, push_module, repo, remote_repo, git_spy):
        remote_before = _run(remote_repo, "git", "rev-parse", "master")

        status, step_num = push_module.commit_and_push(repo, "irrelevant message", 4)

        assert status == "nothing_to_do"
        assert step_num == 4, "step_num must be unchanged when nothing happened"
        assert _run(remote_repo, "git", "rev-parse", "master") == remote_before
        assert not any(argv[:2] == ["git", "push"] for argv in git_spy)
        assert not any(argv[:2] == ["git", "commit"] for argv in git_spy)

    def test_unstaged_dirt_alone_with_nothing_ahead_is_still_a_no_op_not_a_refusal(
        self, push_module, repo, remote_repo, git_spy
    ):
        """
        Nothing staged and nothing ahead means nothing is about to be committed or pushed, so
        stray unstaged/untracked content sitting in the tree can't taint a push that isn't
        happening -- the unreviewed-changes guard only fires once there's actually something
        to commit and/or push (see commit_and_push()'s docstring). Deliberate scoping choice,
        not an oversight: an unconditional refusal here would fire on essentially any run where
        ANY file anywhere in the repo has a stray edit, whether or not that run would push
        anything at all.
        """
        (repo / "mid-edit.txt").write_text("still being worked on, nothing staged, nothing ahead\n", encoding="utf-8")
        remote_before = _run(remote_repo, "git", "rev-parse", "master")

        status, _ = push_module.commit_and_push(repo, "irrelevant message", 4)

        assert status == "nothing_to_do"
        assert _run(remote_repo, "git", "rev-parse", "master") == remote_before
        assert not any(argv[:2] == ["git", "push"] for argv in git_spy)
        assert not any(argv[:2] == ["git", "commit"] for argv in git_spy)


class TestCommitAndPushDirtyTree:
    """
    The ordinary path must keep working: content the operator has reviewed and staged still
    gets committed and pushed. Unlike before, staging is now the caller's job -- push.py
    commits the index as it finds it (see commit_and_push()'s docstring) -- so every test here
    stages explicitly rather than relying on an (now removed) `git add .`.
    """

    def test_staged_changes_are_committed_with_the_given_message_and_pushed(self, push_module, repo, remote_repo):
        (repo / "README.md").write_text("new content\n", encoding="utf-8")
        _run(repo, "git", "add", "README.md")

        status, step_num = push_module.commit_and_push(repo, "the commit message", 4)

        assert status == "ok"
        assert step_num == 6, "one step for the commit, one for the push"
        assert _run(repo, "git", "log", "-1", "--format=%s") == "the commit message"
        assert _run(remote_repo, "git", "rev-parse", "master") == _run(repo, "git", "rev-parse", "HEAD")

    def test_a_staged_untracked_file_is_committed_too(self, push_module, repo, remote_repo):
        (repo / "new-file.txt").write_text("brand new\n", encoding="utf-8")
        _run(repo, "git", "add", "new-file.txt")

        status, _ = push_module.commit_and_push(repo, "add new file", 4)

        assert status == "ok"
        assert _run(remote_repo, "git", "show", "HEAD:new-file.txt") == "brand new"

    def test_git_add_is_never_invoked(self, push_module, repo, remote_repo, git_spy):
        """push.py no longer decides what to stage -- the index already says (see docstring)."""
        (repo / "README.md").write_text("new content\n", encoding="utf-8")
        _run(repo, "git", "add", "README.md")
        git_spy.clear()  # discard the setup `git add` above; only commit_and_push()'s own git calls matter here

        push_module.commit_and_push(repo, "the commit message", 4)

        assert not any(argv[:2] == ["git", "add"] for argv in git_spy)


class TestCommitAndPushUnreviewedChangesGuard:
    """
    Defect 2, redesigned per a workflow fact that inverts the original fix: James stages files
    as he reviews them, so a staged path is his record that he's read it and it's good. The
    original fix refused when the index already held staged content -- which is his NORMAL
    state, and would have fired on essentially every real run. The corrected rule refuses on
    the opposite condition: anything UNSTAGED (an unstaged modification, or an untracked file
    that isn't gitignored) anywhere in the tree, once there's something to commit and/or push.
    That makes "everything committed or pushed has been reviewed" true by construction, and it
    also means push.py no longer runs `git add .` at all -- it commits the index exactly as it
    finds it.
    """

    def test_unstaged_modification_alongside_staged_work_aborts_before_commit_or_push(
        self, push_module, repo, remote_repo, git_spy
    ):
        (repo / "reviewed.txt").write_text("staged and reviewed\n", encoding="utf-8")
        _run(repo, "git", "add", "reviewed.txt")
        (repo / "README.md").write_text("mid-edit, not staged\n", encoding="utf-8")
        head_before = _run(repo, "git", "rev-parse", "HEAD")
        remote_before = _run(remote_repo, "git", "rev-parse", "master")
        git_spy.clear()  # discard the setup `git add` above; only commit_and_push()'s own git calls matter here

        status, _ = push_module.commit_and_push(repo, "my commit message", 4)

        assert status == "error"
        assert _run(repo, "git", "rev-parse", "HEAD") == head_before, "nothing should have been committed"
        assert _run(remote_repo, "git", "rev-parse", "master") == remote_before, "the remote must not move"
        assert not any(argv[:2] == ["git", "commit"] for argv in git_spy)
        assert not any(argv[:2] == ["git", "push"] for argv in git_spy)

    def test_untracked_non_ignored_file_alongside_staged_work_aborts(self, push_module, repo, remote_repo):
        (repo / "reviewed.txt").write_text("staged and reviewed\n", encoding="utf-8")
        _run(repo, "git", "add", "reviewed.txt")
        (repo / "scratch.txt").write_text("brand new, not staged\n", encoding="utf-8")

        status, _ = push_module.commit_and_push(repo, "message", 4)

        assert status == "error"
        assert _run(remote_repo, "git", "rev-parse", "master") == _run(repo, "git", "rev-parse", "HEAD")

    def test_a_gitignored_untracked_file_does_not_trip_the_guard(self, push_module, repo, remote_repo):
        (repo / ".gitignore").write_text("build.log\n", encoding="utf-8")
        _run(repo, "git", "add", ".gitignore")
        (repo / "build.log").write_text("noise\n", encoding="utf-8")

        status, _ = push_module.commit_and_push(repo, "add gitignore", 4)

        assert status == "ok"
        assert _run(remote_repo, "git", "rev-parse", "master") == _run(repo, "git", "rev-parse", "HEAD")

    def test_the_staged_file_remains_staged_and_the_unstaged_file_remains_unstaged(self, push_module, repo):
        (repo / "reviewed.txt").write_text("staged and reviewed\n", encoding="utf-8")
        _run(repo, "git", "add", "reviewed.txt")
        (repo / "mine.txt").write_text("mid-edit, not staged\n", encoding="utf-8")

        push_module.commit_and_push(repo, "my commit message", 4)

        assert _run(repo, "git", "diff", "--cached", "--name-only") == "reviewed.txt"
        status_lines = _run(repo, "git", "status", "--porcelain").splitlines()
        assert "?? mine.txt" in status_lines

    def test_the_error_message_names_the_unreviewed_paths(self, push_module, repo, capsys):
        (repo / "reviewed.txt").write_text("staged and reviewed\n", encoding="utf-8")
        _run(repo, "git", "add", "reviewed.txt")
        (repo / "secret-in-progress.txt").write_text("do not push yet\n", encoding="utf-8")

        push_module.commit_and_push(repo, "message", 4)

        assert "secret-in-progress.txt" in capsys.readouterr().out

    def test_the_error_message_includes_a_copy_pasteable_stash_recovery_hint(self, push_module, repo, capsys):
        """
        The recovery hint has to be discoverable at the moment of refusal, and it has to be the
        REAL command for THIS refusal -- with the actual offending paths already filled in --
        not a generic template, so this pins the exact paths into the emitted `git stash push`
        command rather than just checking that a stash mention exists somewhere in the output.
        """
        (repo / "reviewed.txt").write_text("staged and reviewed\n", encoding="utf-8")
        _run(repo, "git", "add", "reviewed.txt")
        (repo / "one.txt").write_text("mid-edit one\n", encoding="utf-8")
        (repo / "two.txt").write_text("mid-edit two\n", encoding="utf-8")

        push_module.commit_and_push(repo, "message", 4)
        out = capsys.readouterr().out

        assert "git stash push -- one.txt two.txt" in out
        assert "git stash pop" in out

    def test_the_error_message_says_why_the_refusal_exists(self, push_module, repo, capsys):
        (repo / "reviewed.txt").write_text("staged and reviewed\n", encoding="utf-8")
        _run(repo, "git", "add", "reviewed.txt")
        (repo / "mid-edit.txt").write_text("still being worked on\n", encoding="utf-8")

        push_module.commit_and_push(repo, "message", 4)

        assert "should be something you've read" in capsys.readouterr().out.lower()


class TestCommitAndPushPartialReviewIsRefused:
    """
    The exact scenario the task named: some files reviewed and staged, others still mid-edit.
    The strict rule refuses the WHOLE run rather than pushing just the reviewed part -- this is
    the deliberate, current behavior (see commit_and_push()'s docstring for the reasoning, and
    the task report for the escape-hatch question raised but not built).
    """

    def test_reviewed_and_staged_work_is_not_pushed_while_other_files_are_mid_edit(
        self, push_module, repo, remote_repo, git_spy
    ):
        (repo / "reviewed-a.txt").write_text("reviewed a\n", encoding="utf-8")
        (repo / "reviewed-b.txt").write_text("reviewed b\n", encoding="utf-8")
        _run(repo, "git", "add", "reviewed-a.txt", "reviewed-b.txt")
        (repo / "mid-edit.txt").write_text("still being worked on\n", encoding="utf-8")
        remote_before = _run(remote_repo, "git", "rev-parse", "master")
        git_spy.clear()

        status, _ = push_module.commit_and_push(repo, "reviewed work", 4)

        assert status == "error"
        assert _run(remote_repo, "git", "rev-parse", "master") == remote_before
        assert not any(argv[:2] == ["git", "commit"] for argv in git_spy)
        assert not any(argv[:2] == ["git", "push"] for argv in git_spy)


class TestCommitAndPushAheadOnlyBlockedByUnreviewedChanges:
    """
    The false-success fix's "a clean tree with nothing staged and commits ahead must still
    push" guarantee is specifically scoped to a CLEAN tree. If the tree isn't clean -- even
    though nothing currently staged is what would be pushed -- the ahead-only push is refused
    too, the same as the has-staged-work case.
    """

    def test_an_ahead_only_push_is_blocked_by_unstaged_dirt(self, push_module, repo, remote_repo, git_spy):
        _local_only_commit(repo)  # ahead by 1, index clean
        (repo / "mid-edit.txt").write_text("still being worked on\n", encoding="utf-8")
        remote_before = _run(remote_repo, "git", "rev-parse", "master")
        git_spy.clear()

        status, _ = push_module.commit_and_push(repo, "message", 4)

        assert status == "error"
        assert _run(remote_repo, "git", "rev-parse", "master") == remote_before
        assert not any(argv[:2] == ["git", "push"] for argv in git_spy)


class TestCommitAndPushBehindUpstream:
    """The pre-existing behind-upstream guard must still block, unchanged, ahead of the new logic."""

    def test_behind_upstream_aborts_without_touching_anything(self, push_module, tmp_path, repo, remote_repo, git_spy):
        other = tmp_path / "other-clone"
        _run(tmp_path, "git", "clone", str(remote_repo), str(other))
        _local_only_commit(other, filename="from-elsewhere.txt", message="pushed by someone else")
        _run(other, "git", "push", "origin", "master")
        head_before = _run(repo, "git", "rev-parse", "HEAD")
        git_spy.clear()  # discard the setup commit/push above; only commit_and_push()'s own git calls matter here

        status, _ = push_module.commit_and_push(repo, "message", 4)

        assert status == "error"
        assert _run(repo, "git", "rev-parse", "HEAD") == head_before
        assert not any(argv[:2] == ["git", "add"] for argv in git_spy)
        assert not any(argv[:2] == ["git", "commit"] for argv in git_spy)
        assert not any(argv[:2] == ["git", "push"] for argv in git_spy)












class TestResolveCommitMessage:
    """A missing commit message is prompted for, not rejected; an empty or aborted answer exits."""

    def test_cli_message_used_without_prompting(self, push_module, monkeypatch):
        monkeypatch.setattr("builtins.input", lambda _prompt: pytest.fail("should not prompt"))
        assert push_module.resolve_commit_message("Fix a thing") == "Fix a thing"

    def test_missing_message_is_prompted_for(self, push_module, monkeypatch):
        prompts = []
        monkeypatch.setattr("builtins.input", lambda prompt: prompts.append(prompt) or "  Typed message  ")
        assert push_module.resolve_commit_message(None) == "Typed message"
        assert prompts == ["Commit message: "]

    def test_empty_answer_exits(self, push_module, monkeypatch):
        monkeypatch.setattr("builtins.input", lambda _prompt: "   ")
        with pytest.raises(SystemExit) as e:
            push_module.resolve_commit_message(None)
        assert e.value.code == 1

    def test_empty_commit_message_fails_with_exit_1(self, push_module, monkeypatch, capsys):
        prompt = push_module.toolkit("prompt")
        asked = []
        real = prompt.text
        monkeypatch.setattr(prompt, "text", lambda msg, **k: asked.append(msg) or real(msg, **k))
        monkeypatch.setattr("builtins.input", lambda _prompt: "")
        with pytest.raises(SystemExit) as e:
            push_module.resolve_commit_message(None)
        assert e.value.code == 1
        assert asked == ["Commit message: "]
        assert "commit message cannot be empty" in capsys.readouterr().out

    def test_ctrl_c_at_the_prompt_exits_1(self, push_module, monkeypatch):
        def interrupted(_prompt):
            raise KeyboardInterrupt
        monkeypatch.setattr("builtins.input", interrupted)
        with pytest.raises(SystemExit) as e:
            push_module.resolve_commit_message(None)
        assert e.value.code == 1

    def test_eof_exits(self, push_module, monkeypatch):
        def _eof(_prompt):
            raise EOFError
        monkeypatch.setattr("builtins.input", _eof)
        with pytest.raises(SystemExit) as e:
            push_module.resolve_commit_message(None)
        assert e.value.code == 1


# ---------------------------------------------------------------------------------------
# Characterization: the test step's command, the history .tsv call, and the refusal guard's
# exact text, pinned before the toolkit adoption.
# ---------------------------------------------------------------------------------------
def test_build_test_command_has_no_timing_log(push_module):
    args = argparse.Namespace(js_tests=False, no_js_tests=False)
    assert push_module.build_test_command("t.py", args) == [push_module.sys.executable, "t.py", "--full"]
    assert push_module.build_test_command("t.py", argparse.Namespace(js_tests=True, no_js_tests=False))[-1] == \
        "--js-tests"


def _stub_push_flow(push_module, monkeypatch, *, tests_pass, test_py=True):
    """Every gate and side effect of push.main() replaced; returns the _append_test_run_history calls."""
    calls = []
    monkeypatch.setattr(push_module, "run_timing_report", lambda *a, **k: True)
    monkeypatch.setattr(push_module, "run_command",
                        lambda cmd, *a, **k: tests_pass if cmd == ["mvn", "test"] else True)
    monkeypatch.setattr(push_module, "_append_test_run_history", lambda *a: calls.append(a))
    monkeypatch.setattr(push_module, "current_branch", lambda root: "main")
    monkeypatch.setenv("JUNEAU_TERMINAL_SCRIPTS_QUIET", "1")    # the session's bell and sound
    monkeypatch.setattr(push_module, "run_test_script",
                        lambda cmd, cwd, run, **k: subprocess.CompletedProcess(cmd, 0 if tests_pass else 1))
    if not test_py:
        monkeypatch.setattr(push_module.Path, "exists", lambda self: self.name != "test.py" and Path.is_file(self))
    monkeypatch.setattr(push_module.sys, "argv", ["push.py", "--test-only"])
    return calls


@pytest.mark.parametrize("test_py", [True, False], ids=["test.py", "mvn-fallback"])
def test_append_test_run_history_is_called_once_after_a_passing_test_step(push_module, monkeypatch, test_py):
    calls = _stub_push_flow(push_module, monkeypatch, tests_pass=True, test_py=test_py)
    assert push_module.main() == 0
    assert len(calls) == 1
    root, wall = calls[0]
    assert root == Path(push_module.__file__).resolve().parent.parent
    assert isinstance(wall, int)


@pytest.mark.parametrize("test_py", [True, False], ids=["test.py", "mvn-fallback"])
def test_append_test_run_history_is_not_called_after_a_failing_test_step(push_module, monkeypatch, test_py):
    calls = _stub_push_flow(push_module, monkeypatch, tests_pass=False, test_py=test_py)
    assert push_module.main() == 1
    assert calls == []


APPEND_TEST_RUN_HISTORY_SHA256 = "c8570df4e5c1cce64d15f68b1fc78232d51422dfedad204758d7686145381975"


def test_append_test_run_history_is_unchanged_and_the_only_tsv_writer(push_module, monkeypatch):
    """The tsv writer is byte-identical, and a stubbed --test-only run opens nothing at the real tsv path."""
    source = inspect.getsource(push_module._append_test_run_history)
    assert hashlib.sha256(source.encode()).hexdigest() == APPEND_TEST_RUN_HISTORY_SHA256
    _stub_push_flow(push_module, monkeypatch, tests_pass=True)
    tsv = (Path(push_module.__file__).resolve().parent.parent / "juneau-integration-tests"
           / "test-run-history.tsv").resolve()
    opened = []

    def spy(real):
        def wrapped(*args, **kwargs):
            target = args[0] if args else kwargs.get("file")
            if isinstance(target, (str, bytes, os.PathLike)):
                try:
                    opened.append(Path(os.fsdecode(target)).resolve())
                except (OSError, ValueError):
                    pass
            return real(*args, **kwargs)
        return wrapped

    monkeypatch.setattr(builtins, "open", spy(builtins.open))
    monkeypatch.setattr(io, "open", spy(io.open))
    monkeypatch.setattr(os, "open", spy(os.open))
    monkeypatch.setattr(pathlib.Path, "open", spy(pathlib.Path.open))
    assert push_module.main() == 0
    assert tsv not in opened


def _said(push_module, monkeypatch):
    lines = []
    monkeypatch.setattr(push_module, "say", lambda text="", level="info": lines.append(text))
    return lines


class TestRefusalGuardCharacterization:
    def test_refusal_guard_text_is_exact(self, push_module, repo, remote_repo, git_spy, monkeypatch):
        (repo / "a b.txt").write_text("tracked\n", encoding="utf-8")
        _commit(repo, "add a b")
        _run(repo, "git", "push")
        (repo / "reviewed.txt").write_text("staged and reviewed\n", encoding="utf-8")
        _run(repo, "git", "add", "reviewed.txt")
        (repo / "a b.txt").write_text("mid-edit\n", encoding="utf-8")
        (repo / "new.txt").write_text("untracked\n", encoding="utf-8")
        head_before = _run(repo, "git", "rev-parse", "HEAD")
        remote_before = _run(remote_repo, "git", "rev-parse", "master")
        git_spy.clear()
        lines = _said(push_module, monkeypatch)

        assert push_module.commit_and_push(repo, "message", 4) == ("error", 4)

        assert lines == [
            "\n🔍 Checking for upstream changes...",
            "\n❌ ERROR: The working tree has unreviewed changes -- staging is how this script knows something has "
            "been reviewed, and these paths are not staged:",
            "   a b.txt",
            "   new.txt",
            "   Why: everything this pushes should be something you've read, not just",
            "   something that happened to be in the tree.",
            "\n   Nothing was committed or pushed. Stage each path above if you've reviewed",
            "   it, or set it aside for this run and restore it after:",
            "     git stash push -- 'a b.txt' new.txt",
            "     git stash pop",
        ]
        assert _run(repo, "git", "rev-parse", "HEAD") == head_before
        assert _run(remote_repo, "git", "rev-parse", "master") == remote_before
        assert not any(argv[:2] in (["git", "commit"], ["git", "push"]) for argv in git_spy)

    def test_refusal_guard_ignores_gitignored_untracked_files(self, push_module, repo, remote_repo, monkeypatch):
        (repo / ".gitignore").write_text("build.log\n", encoding="utf-8")
        _run(repo, "git", "add", ".gitignore")
        (repo / "build.log").write_text("noise\n", encoding="utf-8")
        lines = _said(push_module, monkeypatch)

        status, _ = push_module.commit_and_push(repo, "add gitignore", 4)

        assert status == "ok"
        assert not any("unreviewed changes" in line for line in lines)

    def test_refusal_guard_fails_closed_when_git_cannot_list(self, push_module, repo, remote_repo, monkeypatch):
        (repo / "reviewed.txt").write_text("staged and reviewed\n", encoding="utf-8")
        _run(repo, "git", "add", "reviewed.txt")
        head_before = _run(repo, "git", "rev-parse", "HEAD")

        def broken(repo_dir):
            raise OSError("git is gone")
        monkeypatch.setattr(push_module, "check_unreviewed_changes", broken)
        lines = _said(push_module, monkeypatch)

        assert push_module.commit_and_push(repo, "message", 4) == ("error", 4)
        assert lines[1].startswith("\n❌ ERROR: Could not check for unreviewed changes")
        assert _run(repo, "git", "rev-parse", "HEAD") == head_before


# ---------------------------------------------------------------------------------------
# The git readers come from the juneau_terminal_scripts toolkit; the refusal guard around them is unchanged.
# ---------------------------------------------------------------------------------------
@pytest.fixture
def toolkit_git(push_module):
    return push_module.toolkit("git")


def test_staged_paths_come_from_the_toolkit(push_module, toolkit_git, monkeypatch):
    seen = []
    monkeypatch.setattr(toolkit_git, "staged_paths", lambda repo: seen.append(repo) or ["a b.txt"])
    assert push_module.get_staged_paths(Path("/r")) == ["a b.txt"]
    assert seen == [Path("/r")]


def test_unreviewed_changes_are_the_toolkits_unstaged_then_untracked(push_module, toolkit_git, monkeypatch):
    monkeypatch.setattr(toolkit_git, "unstaged_paths", lambda repo: ["m.txt"])
    monkeypatch.setattr(toolkit_git, "untracked_paths", lambda repo: ["new.txt"])
    assert push_module.check_unreviewed_changes(Path("/r")) == ["m.txt", "new.txt"]


def test_the_late_upstream_check_uses_the_toolkit_verdict(push_module, toolkit_git, repo, monkeypatch):
    calls = []

    def verdict(repo_dir, **k):
        calls.append(k)
        return toolkit_git.UpstreamVerdict("behind", 0, 1)
    monkeypatch.setattr(toolkit_git, "upstream_verdict", verdict)
    lines = _said(push_module, monkeypatch)
    assert push_module.commit_and_push(repo, "message", 4, git_cmd="git -C x") == ("error", 4)
    assert calls == [{"git_cmd": "git -C x"}]
    assert any("Nothing was committed or pushed." in line for line in lines)


def test_a_late_upstream_error_fails_closed_before_the_commit(push_module, toolkit_git, repo, git_spy,
                                                              monkeypatch):
    (repo / "reviewed.txt").write_text("staged and reviewed\n", encoding="utf-8")
    _run(repo, "git", "add", "reviewed.txt")
    head_before = _run(repo, "git", "rev-parse", "HEAD")
    monkeypatch.setattr(toolkit_git, "upstream_verdict",
                        lambda repo_dir, **k: toolkit_git.UpstreamVerdict("error", reason="could not check upstream: x"))
    lines = _said(push_module, monkeypatch)
    git_spy.clear()

    assert push_module.commit_and_push(repo, "message", 4, git_cmd="git -C ../elsewhere") == ("error", 4)

    assert "\n❌ ERROR: could not check upstream: x. Nothing was committed or pushed." in lines
    assert f"   Re-run the push once `git -C ../elsewhere fetch` works." in lines
    assert _run(repo, "git", "rev-parse", "HEAD") == head_before
    assert not any(argv[:2] in (["git", "commit"], ["git", "push"]) for argv in git_spy)


@pytest.mark.parametrize(("branch", "head", "expected"), [
    ("main", "abc1234", "main"), (None, "abc1234", "HEAD"), (None, None, "unknown")])
def test_current_branch_falls_back_to_unknown(push_module, toolkit_git, monkeypatch, branch, head, expected):
    monkeypatch.setattr(toolkit_git, "current_branch", lambda repo: branch)
    monkeypatch.setattr(toolkit_git, "short_head", lambda repo: head)
    assert push_module.current_branch(Path("/r")) == expected


def test_current_branch_on_a_detached_head_is_still_head(push_module, repo):
    _run(repo, "git", "checkout", "-q", "--detach")
    assert push_module.current_branch(repo) == "HEAD"


@pytest.mark.parametrize("reader", ["get_staged_paths", "check_unreviewed_changes"])
def test_refusal_guard_fails_closed_on_a_git_error(push_module, toolkit_git, repo, monkeypatch, reader):
    (repo / "reviewed.txt").write_text("staged and reviewed\n", encoding="utf-8")
    _run(repo, "git", "add", "reviewed.txt")
    head_before = _run(repo, "git", "rev-parse", "HEAD")

    def broken(repo_dir):
        raise toolkit_git.GitError(["git", "diff"], toolkit_git.Result(False, 128, err="boom"))
    monkeypatch.setattr(push_module, reader, broken)
    lines = _said(push_module, monkeypatch)

    assert push_module.commit_and_push(repo, "message", 4) == ("error", 4)
    assert lines[1].startswith("\n❌ ERROR: Could not check ")
    assert _run(repo, "git", "rev-parse", "HEAD") == head_before


# ---------------------------------------------------------------------------------------
# The opt-in gates run through the toolkit's run.gate; each keeps its own exit-code contract.
# ---------------------------------------------------------------------------------------
def _gate_exits(push_module, monkeypatch, returncode):
    monkeypatch.setattr(push_module, "current_branch", lambda root: "master")
    monkeypatch.setattr(push_module.subprocess, "run",
                        lambda cmd, *a, **k: subprocess.CompletedProcess(cmd, returncode))


@pytest.mark.parametrize(("returncode", "expected"), [(0, "pass"), (1, "fail"), (2, "error"), (3, "error"),
                                                      (77, "error")])
def test_tracker_gate_maps_0_pass_1_fail_other_error(push_module, monkeypatch, returncode, expected):
    _gate_exits(push_module, monkeypatch, returncode)
    assert push_module.run_tracker_audit_gate(Path("/repo"), 1) == expected


def test_the_gates_go_through_the_toolkit_gate(push_module, monkeypatch):
    run = push_module.toolkit("run")
    seen = []
    real = run.gate

    def spy(cmd, **kw):
        seen.append({k: kw.get(k) for k in ("title", "id", "label", "cwd", "codes")})
        return real(cmd, **kw)
    monkeypatch.setattr(run, "gate", spy)
    _gate_exits(push_module, monkeypatch, 0)
    push_module.run_tracker_audit_gate(Path("/repo"), 1)
    assert seen == [
        {"title": "Tracker audit", "id": "tracker", "label": "Tracker", "cwd": Path("/repo"),
         "codes": {0: "pass", 1: "fail"}},
    ]


# ---------------------------------------------------------------------------------------
# Prechecks: unreviewed changes and a behind-upstream branch refuse before any gate runs.
# ---------------------------------------------------------------------------------------
class _PastPrechecks(Exception):
    """Raised by the stubbed first gate: the push got past its Prechecks to the first gate."""


@pytest.fixture
def flow(push_module, repo, monkeypatch):
    """_main() pointed at `repo` (scripts/ beside it) with a stand-in session: the real Prechecks run, and the push
    stops at the first gate.  `gates` records "gate" and "session" when the push got that far."""
    (repo / "scripts").mkdir()
    monkeypatch.setattr(push_module, "__file__", str(repo / "scripts" / "push.py"))
    _run(repo, "git", "config", "user.email", push_module.REQUIRED_GIT_EMAIL)
    gates = []
    run = push_module.toolkit("run")

    class Session:
        def checks(self, id, title, listed):
            result = run.checks(id, title, listed)
            if not result.ok:
                raise SystemExit(1)
            return result

    def in_session(title, body, **kw):
        try:
            return body(Session())
        except SystemExit as e:
            return e.code
        except _PastPrechecks:
            gates.append("session")
            return 0

    def first_gate(*a, **k):
        gates.append("gate")
        raise _PastPrechecks()

    monkeypatch.setattr(push_module, "maybe_run_tracker_audit_gate", first_gate)
    monkeypatch.setattr(push_module, "_in_session", in_session)
    monkeypatch.setattr(push_module, "resolve_commit_message", lambda m: m)
    monkeypatch.setattr(push_module, "current_branch", lambda root: "master")
    # scripts/ is untracked in `repo`; ignore it so it isn't itself an unreviewed change
    (repo / ".git" / "info" / "exclude").write_text("scripts/\n", encoding="utf-8")

    def go(*argv):
        monkeypatch.setattr(push_module.sys, "argv", ["push.py", *argv])
        return push_module._main()

    go.gates = gates
    return go


def test_the_session_header_has_no_message_and_the_message_is_a_line(push_module):
    assert push_module.session_header("Juneau", "master") == ["Juneau", "master"]
    assert push_module.session_lines("Fix the cap") == ["Commit Message: Fix the cap"]
    assert push_module.session_lines(None) == []
    assert push_module.session_lines("") == []


@pytest.mark.parametrize("argv,title,lines", [
    (["Fix the cap"], "Push", ["Commit Message: Fix the cap"]),
    (["--test-only"], "Test", []),
])
def test_the_session_gets_the_message_as_a_header_line(flow, push_module, monkeypatch, argv, title, lines):
    seen = []
    monkeypatch.setattr(push_module, "_in_session", lambda t, body, **kw: seen.append((t, kw)) or 0)
    assert flow(*argv) == 0
    assert [(t, kw["header"], kw["lines"]) for t, kw in seen] == [(title, ["Juneau", "master"], lines)]


def _push_from_elsewhere(tmp_path: Path, remote_repo: Path) -> None:
    other = tmp_path / "other-clone"
    _run(tmp_path, "git", "clone", str(remote_repo), str(other))
    _local_only_commit(other, filename="from-elsewhere.txt", message="pushed by someone else")
    _run(other, "git", "push", "origin", "master")


class TestPrechecks:
    def test_up_to_date_and_clean_proceeds_to_the_gates(self, flow):
        assert flow("message") == 0
        assert flow.gates == ["gate", "session"]

    def test_behind_refuses_before_any_gate_with_ff_only_hint(self, flow, tmp_path, remote_repo, capsys):
        _push_from_elsewhere(tmp_path, remote_repo)

        assert flow("message") == 1
        assert flow.gates == []    # no gate, mvn or test.py was reached
        out = capsys.readouterr().out
        assert "✗ upstream: 1 commit behind upstream" in out
        assert "git merge --ff-only @{upstream}" in out
        assert "--autostash" not in out

    def test_behind_with_local_commits_gets_the_stash_rebase_hint(self, flow, tmp_path, repo, remote_repo, capsys):
        _push_from_elsewhere(tmp_path, remote_repo)
        _local_only_commit(repo)

        assert flow("message") == 1
        assert flow.gates == []
        out = capsys.readouterr().out
        assert "git stash push && git pull --rebase && git stash pop --index" in out
        assert "--ff-only" not in out
        assert "--autostash" not in out

    def test_unreviewed_changes_refuse_before_any_gate(self, flow, repo, capsys):
        (repo / "README.md").write_text("edited\n", encoding="utf-8")
        (repo / "new.txt").write_text("new\n", encoding="utf-8")

        assert flow("message") == 1
        assert flow.gates == []
        out = capsys.readouterr().out
        assert "✗ unreviewed: 2 paths are not staged" in out
        assert "README.md" in out
        assert "new.txt" in out
        assert "Nothing was built, committed or pushed." in out
        assert "git stash push -- " in out

    def test_the_wrong_identity_refuses_before_any_gate(self, push_module, flow, repo, capsys):
        _run(repo, "git", "config", "user.email", "someone@example.invalid")

        assert flow("message") == 1
        assert flow.gates == []
        out = capsys.readouterr().out
        assert f"git user.email is someone@example.invalid, not {push_module.REQUIRED_GIT_EMAIL}" in out
        assert f"git config user.email {push_module.REQUIRED_GIT_EMAIL}" in out

    def test_staged_changes_do_not_refuse(self, flow, repo):
        (repo / "README.md").write_text("edited\n", encoding="utf-8")
        _run(repo, "git", "add", "README.md")
        assert flow("message") == 0
        assert "session" in flow.gates

    def test_no_upstream_proceeds(self, flow, repo):
        _run(repo, "git", "branch", "--unset-upstream")
        assert flow("message") == 0
        assert "session" in flow.gates

    def test_fetch_error_fails_closed(self, flow, repo, remote_repo, capsys):
        _run(repo, "git", "remote", "set-url", "origin", str(remote_repo) + "-missing")

        assert flow("message", "--direct") == 1
        assert flow.gates == []
        assert "✗ upstream: could not check upstream" in capsys.readouterr().out

    def test_skip_tests_still_runs_the_prechecks(self, flow, tmp_path, remote_repo):
        _push_from_elsewhere(tmp_path, remote_repo)

        assert flow("message", "--skip-tests") == 1
        assert flow.gates == []

    def test_test_only_skips_the_prechecks(self, flow, tmp_path, remote_repo):
        _push_from_elsewhere(tmp_path, remote_repo)

        assert flow("--test-only") == 0    # nothing is committed or pushed, so behind-upstream is irrelevant
        assert flow.gates == ["gate", "session"]

    def test_dry_run_reports_would_refuse_and_exits_zero(self, flow, tmp_path, repo, remote_repo, capsys):
        _push_from_elsewhere(tmp_path, remote_repo)
        (repo / "new.txt").write_text("new\n", encoding="utf-8")

        assert flow("message", "--dry-run") == 0
        out = capsys.readouterr().out
        assert "⚠ unreviewed: would refuse: 1 path is not staged" in out
        assert "⚠ upstream: would refuse: 1 commit behind upstream" in out
        assert "Nothing would be built, committed or pushed." in out
        assert "Prechecks" in out
        assert flow.gates == []

    def test_late_check_in_commit_and_push_is_kept(self, push_module, tmp_path, repo, remote_repo):
        _push_from_elsewhere(tmp_path, remote_repo)    # upstream moved after the Prechecks would have passed

        status, _ = push_module.commit_and_push(repo, "message", 4)

        assert status == "error"




# ---------------------------------------------------------------------------------------
# Console default: flag > JUNEAU_TERMINAL_CONSOLE > board.
# ---------------------------------------------------------------------------------------
class TestConsoleDefault:
    @pytest.fixture(autouse=True)
    def _clean_env(self, monkeypatch):
        monkeypatch.setenv("JUNEAU_TERMINAL_CONSOLE", "")    # registers the restore; deleted next so the test starts unset
        monkeypatch.delenv("JUNEAU_TERMINAL_CONSOLE")

    def test_defaults_to_board(self, push_module):
        push_module.parse_args(["msg"])
        assert os.environ["JUNEAU_TERMINAL_CONSOLE"] == "board"

    def test_environment_beats_the_default(self, push_module, monkeypatch):
        monkeypatch.setenv("JUNEAU_TERMINAL_CONSOLE", "full")
        push_module.parse_args(["msg"])
        assert os.environ["JUNEAU_TERMINAL_CONSOLE"] == "full"

    @pytest.mark.parametrize("mode", ["full", "board", "none"])
    def test_flag_beats_the_environment(self, push_module, monkeypatch, mode):
        monkeypatch.setenv("JUNEAU_TERMINAL_CONSOLE", "full" if mode != "full" else "none")
        push_module.parse_args(["msg", "--console", mode])
        assert os.environ["JUNEAU_TERMINAL_CONSOLE"] == mode

    def test_help_says_board_is_the_default(self, push_module, monkeypatch, capsys):
        monkeypatch.setattr(push_module.sys, "argv", ["push.py", "--help"])
        with pytest.raises(SystemExit):
            push_module._main()
        assert "board (default)" in " ".join(capsys.readouterr().out.split())


def test_prechecks_opens_a_unit_and_a_child_step_per_check(
    push_module, repo, monkeypatch, capsys
):
    """
    The Prechecks row draws one line per check while it runs: on the bus each check is a script unit, and
    under TERMINAL_MARKERS=1 a prechecks/<check> child step.  A failed check leaves the row its reason text, not a unit name.
    """
    _run(repo, "git", "config", "user.email", "someone@example.com")
    listed = push_module.prechecks(repo)

    jr = sys.modules["juneau_terminal"]
    seen = []
    board = jr.Board()
    monkeypatch.setattr(jr, "_subscribers", list(jr._subscribers))     # the subscribers below go with the test
    jr.subscribe(lambda kind, fields: seen.append((kind, dict(fields))))
    jr.subscribe(board.apply)
    monkeypatch.setenv("TERMINAL_MARKERS", "1")

    push_module.toolkit("run").checks("prechecks", "Prechecks", listed)

    starts = [f for k, f in seen if k == "unit_start"]
    assert [(f["step"], f["title"], f["src"]) for f in starts] == [("prechecks", c.name, "script") for c in listed]
    found = [json.loads(line[len("##terminal "):]) for line in capsys.readouterr().out.splitlines()
             if line.startswith("##terminal ")]
    children = [m["id"] for m in found if m["ev"] == "step" and m.get("parent") == "prechecks"]
    assert children == ["prechecks/" + push_module.toolkit("run")._slug(c.name) for c in listed]
    ends = {m["id"]: m["status"] for m in found if m["ev"] == "end"}
    assert ends["prechecks/identity"] == "fail"
    row = board.rows["prechecks"]
    text = jr.row_text(row, jr.PLAIN_GLYPHS, board.clock())[2]
    assert (row.status, row.failed_units, text) == ("fail", [], row.reason)     # the check's text, not a unit's name
    assert "user.email" in text




class TestPushPlanTestPyRows:
    """push_plan() lists every row test.py draws, and handoff() reserves exactly the numbered ones."""

    @staticmethod
    def _plan_ids(push_module, tmp_path):
        scripts = tmp_path / "scripts"
        scripts.mkdir()
        (scripts / "test.py").write_text("", encoding="utf-8")
        args = argparse.Namespace(test_only=True, tracker_audit=False, skip_tests=False)
        return [step_id for step_id, _ in push_module.push_plan(args, scripts, False)]

    def test_perf_is_a_pending_row_between_java_and_python_tests(self, push_module, tmp_path):
        ids = self._plan_ids(push_module, tmp_path)
        assert ids[ids.index("build"):ids.index("js-tests") + 1] == ["build", "tests", "perf", "py-tests", "js-tests"]
        assert push_module.PLAN_LABELS["perf"] == "Perf"

    def test_reservation_covers_the_numbered_rows_only(self, push_module, tmp_path):
        ids = self._plan_ids(push_module, tmp_path)
        numbered = [i for i in ids[ids.index("build"):ids.index("js-tests") + 1] if i != "perf"]
        assert list(push_module.TEST_PY_NUMBERED_STEPS) == numbered
        assert "handoff(reserve=len(TEST_PY_NUMBERED_STEPS))" in (SCRIPTS_DIR / "push.py").read_text(encoding="utf-8")


class TestJavadocHtmlStep:
    def test_summary_parses_clean_and_counts(self, push_module):
        assert push_module.javadoc_html_summary("Ignored 1.\njavadoc html check: clean.\n") == "clean"
        assert push_module.javadoc_html_summary("javadoc html check: 12 diagnostics in 3 kinds.") == "12 diagnostics"
        assert push_module.javadoc_html_summary("javadoc html check: skipped reference\njavadoc html check: clean.\n") == "clean (warning: reference skipped)"
        assert push_module.javadoc_html_summary("nope") is None
        assert push_module.javadoc_html_summary(None) is None

    def test_plan_lists_the_row_between_bom_and_build_only_when_the_script_exists(self, push_module, tmp_path):
        scripts = tmp_path / "scripts"
        scripts.mkdir()
        (scripts / "test.py").write_text("", encoding="utf-8")
        args = argparse.Namespace(test_only=True, tracker_audit=False, skip_tests=False)
        plan = lambda: [i for i, _ in push_module.push_plan(args, scripts, False)]
        assert "javadoc-html" not in plan()
        (scripts / "check-javadoc-html.py").write_text("", encoding="utf-8")
        ids = plan()
        assert ids.index("javadoc-html") < ids.index("build")
        args.skip_tests = True
        assert "javadoc-html" not in plan()

    def test_command_passes_java_home_when_it_has_javadoc(self, push_module, tmp_path, monkeypatch):
        (tmp_path / "bin").mkdir()
        (tmp_path / "bin" / "javadoc").write_text("", encoding="utf-8")
        monkeypatch.setenv("JAVA_HOME", str(tmp_path))
        cmd = push_module.javadoc_html_command(Path("x.py"))
        assert cmd[-2:] == ["--java-home", str(tmp_path)]
        monkeypatch.setenv("JAVA_HOME", str(tmp_path / "missing"))
        assert "--java-home" not in push_module.javadoc_html_command(Path("x.py"))

    def test_push_runs_the_check_before_test_py(self):
        src = (SCRIPTS_DIR / "push.py").read_text(encoding="utf-8")
        assert src.index('"javadoc-html", "Javadoc HTML"') < src.index("Running tests via test.py")


# ---------------------------------------------------------------------------------------
# Workflow YAML guard: a .github/workflows file GitHub cannot parse refuses before the build and before the commit.
# ---------------------------------------------------------------------------------------
GOOD_WORKFLOW = "name: ok\non: push\njobs:\n  t:\n    runs-on: ubuntu-latest\n    steps:\n      - run: echo hi\n"
# The exact line commit 650edf477e shipped at maven.yml:221 (a `: ` inside a plain scalar).
BAD_RUN_LINE = "      - run: python -m pip install --only-binary :all: pytest\n"
BAD_WORKFLOW = GOOD_WORKFLOW + BAD_RUN_LINE


def _write_workflow(root: Path, text: str, name: str = "maven.yml") -> None:
    workflows = root / ".github" / "workflows"
    workflows.mkdir(parents=True, exist_ok=True)
    (workflows / name).write_text(text, encoding="utf-8")


class TestWorkflowYamlGuard:
    def test_valid_workflows_and_a_missing_directory_pass(self, push_module, repo):
        assert push_module.workflow_yaml_problems(repo) == []
        _write_workflow(repo, GOOD_WORKFLOW)
        assert push_module.workflow_yaml_problems(repo) == []

    def test_the_shipped_bad_line_is_named_by_file_and_line(self, push_module, repo):
        _write_workflow(repo, BAD_WORKFLOW)
        bad_line = BAD_WORKFLOW.splitlines().index(BAD_RUN_LINE.rstrip("\n")) + 1

        [problem] = push_module.workflow_yaml_problems(repo)

        assert problem.startswith(f".github/workflows/maven.yml:{bad_line}:")

    def test_the_quoted_form_of_the_bad_line_passes(self, push_module, repo):
        _write_workflow(repo, GOOD_WORKFLOW + "      - run: 'python -m pip install --only-binary :all: pytest'\n")
        assert push_module.workflow_yaml_problems(repo) == []

    def test_yml_and_yaml_are_both_scanned(self, push_module, repo):
        _write_workflow(repo, BAD_WORKFLOW, "a.yml")
        _write_workflow(repo, BAD_WORKFLOW, "b.yaml")
        problems = push_module.workflow_yaml_problems(repo)
        assert [p.split(":")[0] for p in problems] == [".github/workflows/a.yml", ".github/workflows/b.yaml"]

    def test_missing_pyyaml_fails_closed_with_an_install_hint(self, push_module, repo, monkeypatch):
        _write_workflow(repo, GOOD_WORKFLOW)
        monkeypatch.setitem(sys.modules, "yaml", None)    # makes `import yaml` raise ImportError

        with pytest.raises(ImportError):
            push_module.workflow_yaml_problems(repo)
        verdict = push_module.toolkit("checks").evaluate(push_module.workflow_yaml_check(repo, "Nothing ran."))
        assert verdict.status == "fail"
        assert "pip install pyyaml" in " ".join(verdict.hint)

    def test_missing_pyyaml_is_irrelevant_without_workflow_files(self, push_module, repo, monkeypatch):
        monkeypatch.setitem(sys.modules, "yaml", None)
        assert push_module.workflow_yaml_problems(repo) == []

    def test_prechecks_include_the_workflows_check(self, push_module, repo):
        _run(repo, "git", "config", "user.email", push_module.REQUIRED_GIT_EMAIL)
        _write_workflow(repo, BAD_WORKFLOW)
        _run(repo, "git", "add", "-A")
        checks = push_module.toolkit("checks")

        listed = {c.name: c for c in push_module.prechecks(repo)}

        verdict = checks.evaluate(listed["workflows"])
        assert verdict.status == "fail"
        assert ".github/workflows/maven.yml:" in " ".join(verdict.hint)
        assert checks.evaluate(listed["workflows"], dry_run=True).status == "warn"

    def test_the_late_recheck_catches_a_workflow_changed_after_the_prechecks(self, push_module, repo, capsys):
        _run(repo, "git", "config", "user.email", push_module.REQUIRED_GIT_EMAIL)
        _write_workflow(repo, GOOD_WORKFLOW)
        _run(repo, "git", "add", "-A")
        checks = push_module.toolkit("checks")
        assert all(checks.evaluate(c).status == "pass" for c in push_module.prechecks(repo))
        head = _run(repo, "git", "rev-parse", "HEAD")

        _write_workflow(repo, BAD_WORKFLOW)            # edited during the long build, and staged
        _run(repo, "git", "add", "-A")
        status, _ = push_module.commit_and_push(repo, "message", 4)

        assert status == "error"
        assert _run(repo, "git", "rev-parse", "HEAD") == head
        assert ".github/workflows/maven.yml:" in capsys.readouterr().out

    def test_the_late_recheck_also_guards_a_push_only_run(self, push_module, repo, capsys):
        _write_workflow(repo, BAD_WORKFLOW)
        _commit(repo, "broken workflow")               # committed locally, nothing staged, ahead of upstream
        remote_head = _run(repo, "git", "ls-remote", "origin", "master").split()[0]

        status, _ = push_module.commit_and_push(repo, "message", 4)

        assert status == "error"
        assert _run(repo, "git", "ls-remote", "origin", "master").split()[0] == remote_head
        assert "not valid YAML" in capsys.readouterr().out


# ---------------------------------------------------------------------------------------
# Packaging-tools guard: test.py --full needs uv, npm, ruby and twine, so Prechecks refuses without them.
# ---------------------------------------------------------------------------------------
def _which_only(monkeypatch, present):
    """Make shutil.which find exactly the tools named in `present`."""
    monkeypatch.setattr(shutil, "which", lambda tool, *a, **k: f"/bin/{tool}" if tool in present else None)


class TestPackagingToolsCheck:
    def test_prechecks_list_it_and_all_tools_present_passes(self, push_module, repo, monkeypatch):
        _which_only(monkeypatch, {"uv", "npm", "ruby", "twine"})
        listed = {c.name: c for c in push_module.prechecks(repo)}

        assert push_module.toolkit("checks").evaluate(listed["packaging tools"]).status == "pass"

    def test_each_missing_tool_is_named_with_its_install_hint(self, push_module, repo, monkeypatch):
        _which_only(monkeypatch, {"npm"})
        checks = push_module.toolkit("checks")

        verdict = checks.evaluate(push_module.packaging_tools_check("Nothing ran."))

        assert verdict.status == "fail"
        assert "uv, ruby, twine" in verdict.reason
        hint = " ".join(verdict.hint)
        assert "https://docs.astral.sh/uv/" in hint
        assert "uv tool install --native-tls twine" in hint
        assert "ruby" in hint
        assert "brew install ruby" in hint
        assert "brew install node" not in hint        # npm is present
        assert "Nothing ran." in hint

    def test_the_list_is_the_one_test_py_requires(self, push_module):
        dist_support = (SCRIPTS_DIR.parent / "juneau-terminal" / "src" / "test" / "python" / "dist_support.py")
        needed = set(re.findall(r'need\("(uv|npm|ruby|twine)"\)', (dist_support.parent / "test_dist_build.py").read_text()))
        assert set(push_module._juneau.PACKAGING_TOOLS) == needed == {"uv", "npm", "ruby", "twine"}

    def test_skip_tests_leaves_the_check_out(self, push_module, repo):
        names = [c.name for c in push_module.prechecks(repo, skip_tests=True)]
        assert "packaging tools" not in names
        assert "packaging tools" in [c.name for c in push_module.prechecks(repo)]

    def test_skip_tests_also_leaves_the_uv_cache_check_out(self, push_module, repo):
        assert "uv cache" not in [c.name for c in push_module.prechecks(repo, skip_tests=True)]
        assert "uv cache" in [c.name for c in push_module.prechecks(repo)]

    def test_the_ai_artifacts_check_is_gone(self, push_module, repo):
        assert "ai artifacts" not in [c.name for c in push_module.prechecks(repo)]
        assert not hasattr(push_module, "ai_artifacts_check")


class TestUvCacheCheck:
    @staticmethod
    def _record(monkeypatch, push_module, fail_offline=False, fail_online=False):
        """Fake subprocess.run: records each uv command and fails per the flags."""
        calls = []

        def fake(cmd, **kwargs):
            calls.append(cmd)
            offline = "--offline" in cmd
            bad = (offline and fail_offline) or (not offline and fail_online)
            return subprocess.CompletedProcess(cmd, 1 if bad else 0)
        monkeypatch.setattr(push_module.subprocess, "run", fake)
        return calls

    def _verdict(self, push_module):
        return push_module.toolkit("checks").evaluate(push_module.uv_cache_check())

    def test_warm_cache_makes_no_online_call(self, push_module, monkeypatch):
        _which_only(monkeypatch, {"uv"})
        calls = self._record(monkeypatch, push_module)

        assert self._verdict(push_module).status == "pass"
        assert len(calls) == 2
        assert all("--offline" in c for c in calls)

    def test_offline_failure_retries_online(self, push_module, monkeypatch):
        _which_only(monkeypatch, {"uv"})
        calls = self._record(monkeypatch, push_module, fail_offline=True)

        assert self._verdict(push_module).status == "pass"
        assert [c for c in calls if "--offline" not in c]

    def test_uv_missing_is_skipped(self, push_module, monkeypatch):
        _which_only(monkeypatch, set())
        calls = self._record(monkeypatch, push_module)

        assert self._verdict(push_module).status == "pass"
        assert calls == []

    def test_failure_warns_and_does_not_raise(self, push_module, monkeypatch):
        _which_only(monkeypatch, {"uv"})
        self._record(monkeypatch, push_module, fail_offline=True, fail_online=True)

        assert self._verdict(push_module).status == "warn"

    def test_oserror_warns_and_does_not_raise(self, push_module, monkeypatch):
        _which_only(monkeypatch, {"uv"})

        def boom(*a, **k):
            raise OSError("no uv")
        monkeypatch.setattr(push_module.subprocess, "run", boom)

        assert self._verdict(push_module).status == "warn"


class TestDocsPendingHint:
    def test_idle_docs_has_no_hint(self, push_module, docs_repo):
        assert push_module.docs_pending(docs_repo) is None

    def test_missing_sibling_has_no_hint(self, push_module, tmp_path):
        assert push_module.docs_pending(tmp_path / "nope") is None

    def test_staged_and_unpushed_are_both_named(self, push_module, docs_repo, juneau_root, monkeypatch):
        _local_only_commit(docs_repo)
        (docs_repo / "reviewed.md").write_text("staged\n", encoding="utf-8")
        _run(docs_repo, "git", "add", "reviewed.md")
        lines = _said(push_module, monkeypatch)

        assert push_module.docs_pending(docs_repo) == "1 staged path and 1 unpushed commit"
        push_module.say_docs_hint(juneau_root)

        assert any("push juneau-docs" in line for line in lines)

    def test_dirty_docs_alone_gives_no_hint(self, push_module, docs_repo):
        (docs_repo / "README.md").write_text("mid-edit\n", encoding="utf-8")
        assert push_module.docs_pending(docs_repo) is None


# ---------------------------------------------------------------------------------------
# --jdk: resolution (scripts/jdk.py) and propagation into push.py's environment.
# ---------------------------------------------------------------------------------------
def _fake_jdk(path: Path, bundle: bool = False, version: str = 'openjdk version "28-ea"') -> Path:
    """A fake JDK at path (its bin/java prints version on stderr); with bundle, the home is path/Contents/Home."""
    home = path / "Contents" / "Home" if bundle else path
    (home / "bin").mkdir(parents=True)
    java = home / "bin" / "java"
    java.write_text(f"#!/bin/sh\necho '{version}' >&2\n", encoding="utf-8")
    java.chmod(0o755)
    return home


@pytest.fixture
def jdk_module():
    spec = importlib.util.spec_from_file_location("_undertest_jdk", SCRIPTS_DIR / "jdk.py")
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


class TestJdkResolve:
    def test_number_prefers_the_exact_jdk_n_entry(self, jdk_module, tmp_path):
        home = _fake_jdk(tmp_path / "jdk-28")
        _fake_jdk(tmp_path / "jdk-28-ea")
        assert jdk_module.resolve("28", jdk_dir=tmp_path) == home

    def test_number_falls_back_to_the_single_match(self, jdk_module, tmp_path):
        home = _fake_jdk(tmp_path / "openjdk_17.0.18")
        _fake_jdk(tmp_path / "other-25")
        assert jdk_module.resolve("17", jdk_dir=tmp_path) == home

    def test_number_ambiguous_names_the_candidates(self, jdk_module, tmp_path):
        _fake_jdk(tmp_path / "jdk-28-ea")
        _fake_jdk(tmp_path / "jdk-28-ea-dl")
        with pytest.raises(jdk_module.JdkError, match="ambiguous.*jdk-28-ea"):
            jdk_module.resolve("28", jdk_dir=tmp_path)

    def test_number_missing(self, jdk_module, tmp_path):
        with pytest.raises(jdk_module.JdkError, match="no JDK"):
            jdk_module.resolve("99", jdk_dir=tmp_path)

    def test_missing_jdk_dir(self, jdk_module, tmp_path):
        with pytest.raises(jdk_module.JdkError, match="no JDK"):
            jdk_module.resolve("28", jdk_dir=tmp_path / "nope")

    def test_path_is_used_as_given(self, jdk_module, tmp_path):
        home = _fake_jdk(tmp_path / "myjdk")
        assert jdk_module.resolve(str(home)) == home

    def test_bundle_normalises_to_contents_home(self, jdk_module, tmp_path):
        home = _fake_jdk(tmp_path / "zulu-25.jdk", bundle=True)
        assert jdk_module.resolve(str(tmp_path / "zulu-25.jdk")) == home

    def test_numbered_bundle_normalises(self, jdk_module, tmp_path):
        home = _fake_jdk(tmp_path / "zulu-25.jdk", bundle=True)
        assert jdk_module.resolve("25", jdk_dir=tmp_path) == home

    def test_path_without_bin_java_is_an_error(self, jdk_module, tmp_path):
        (tmp_path / "empty").mkdir()
        with pytest.raises(jdk_module.JdkError, match="no bin/java"):
            jdk_module.resolve(str(tmp_path / "empty"))

    def test_version_line_is_the_first_line(self, jdk_module, tmp_path):
        home = _fake_jdk(tmp_path / "j", version='openjdk version "27"')
        assert jdk_module.version_line(home) == 'openjdk version "27"'

    def test_apply_puts_the_jdk_first(self, jdk_module, tmp_path):
        home = _fake_jdk(tmp_path / "j")
        env = {"PATH": "/usr/bin"}
        jdk_module.apply(home, env)
        assert env["JAVA_HOME"] == str(home)
        assert env["PATH"] == f"{home}/bin{os.pathsep}/usr/bin"


class TestJdkOption:
    def test_default_is_none(self, push_module):
        assert push_module.parse_args(["msg"]).jdk_home is None

    def test_path_resolves_into_args(self, push_module, tmp_path):
        home = _fake_jdk(tmp_path / "j")
        args = push_module.parse_args(["msg", "--jdk", str(home)])
        assert args.jdk_home == home

    def test_bad_jdk_exits_2(self, push_module, tmp_path, capsys):
        with pytest.raises(SystemExit) as e:
            push_module.parse_args(["msg", "--jdk", str(tmp_path / "missing")])
        assert e.value.code == 2
        assert "no bin/java" in capsys.readouterr().err

    def test_apply_jdk_sets_the_environment_and_reports(self, push_module, tmp_path, monkeypatch):
        home = _fake_jdk(tmp_path / "j", version='openjdk version "28-ea"')
        monkeypatch.setenv("PATH", "/usr/bin")
        monkeypatch.setenv("JAVA_HOME", "/old")
        args = push_module.parse_args(["msg", "--jdk", str(home)])
        line = push_module.apply_jdk(args)
        assert line == f'{home} (openjdk version "28-ea")'
        assert os.environ["JAVA_HOME"] == str(home)
        assert os.environ["PATH"].startswith(f"{home}/bin{os.pathsep}")

    def test_apply_jdk_without_the_option_leaves_the_environment(self, push_module, monkeypatch):
        monkeypatch.setenv("JAVA_HOME", "/old")
        assert push_module.apply_jdk(push_module.parse_args(["msg"])) is None
        assert os.environ["JAVA_HOME"] == "/old"

    def test_javadoc_command_and_mvn_children_inherit_the_jdk(self, push_module, tmp_path, monkeypatch):
        home = _fake_jdk(tmp_path / "j")
        (home / "bin" / "javadoc").write_text("", encoding="utf-8")
        args = push_module.parse_args(["msg", "--jdk", str(home)])
        monkeypatch.setenv("JAVA_HOME", "/old")
        push_module.apply_jdk(args)
        assert push_module.javadoc_html_command(Path("x.py"))[-2:] == ["--java-home", str(home)]
        seen = {}
        monkeypatch.setattr(push_module.subprocess, "run",
                            lambda cmd, **kw: seen.update(env=dict(os.environ)) or subprocess.CompletedProcess(cmd, 0))
        push_module.run_command(["mvn", "-v"], "mvn", cwd=tmp_path)
        assert seen["env"]["JAVA_HOME"] == str(home)
        assert seen["env"]["PATH"].startswith(str(home / "bin"))

    def test_session_lines_include_the_jdk(self, push_module):
        assert push_module.session_lines("m", "/j (v)") == ["Commit Message: m", "JDK: /j (v)"]
        assert push_module.session_lines(None, "/j (v)") == ["JDK: /j (v)"]


# ---------------------------------------------------------------------------------------
# Last-known coverage line after a successful push: formatting, staleness, and never failing the push.
# ---------------------------------------------------------------------------------------
_COVERAGE_TABLE = (
    "Module   Files  Branch%  BrMiss  Instr%  InstrMiss  HTT\n"
    "a           3      70%      10     80%         20    0\n"
    "TOTAL      12      78%      40     85%         90    2\n"
)


class TestCoverageLine:
    def test_total_row_is_parsed(self, push_module):
        assert push_module.parse_coverage_total(_COVERAGE_TABLE) == ("78%", "85%")

    def test_no_total_row_gives_none(self, push_module):
        assert push_module.parse_coverage_total("No JaCoCo data found for any module.\n") is None

    @pytest.mark.parametrize("seconds,expected", [
        (10, "under 1 hour old"),
        (3600, "1 hour old"),
        (5 * 3600 + 5, "5 hours old"),
        (47 * 3600, "47 hours old"),
        (72 * 3600, "3 days old"),
        (-5, "under 1 hour old"),
    ])
    def test_age_text(self, push_module, seconds, expected):
        assert push_module.coverage_age_text(seconds) == expected

    def test_line_names_totals_age_and_last_known(self, push_module):
        line = push_module.format_coverage_line(("78%", "85%"), 1_000_000, 1_000_000 + 5 * 3600)
        assert "branch 78%, instruction 85%" in line
        assert "5 hours old" in line
        assert "last-known, push does not re-run the suite" in line


class TestCoverageSummaryNeverFails:
    @pytest.fixture
    def scripts(self, tmp_path):
        """A scripts dir whose coverage.py reports one exec file and a jar that exists."""
        exec_file = tmp_path / "jacoco.exec"
        exec_file.write_text("x", encoding="utf-8")
        jar_root = tmp_path / "m2"
        jar = jar_root / "org" / "jacoco" / "org.jacoco.cli" / "1.0" / "org.jacoco.cli-1.0-nodeps.jar"
        jar.parent.mkdir(parents=True)
        jar.write_text("jar", encoding="utf-8")
        (tmp_path / "coverage.py").write_text(
            "from pathlib import Path\n"
            f"def collect_jacoco_inputs(): return ([Path({str(exec_file)!r})] if {{exists}} else []), [], []\n"
            "def jacoco_version(): return '1.0'\n"
            f"def maven_local_repo(): return Path({str(jar_root)!r})\n".replace("{exists}", "True"),
            encoding="utf-8")
        return tmp_path

    def _proc(self, monkeypatch, push_module, **kw):
        monkeypatch.setattr(push_module.subprocess, "run",
                            lambda *a, **k: subprocess.CompletedProcess(a, kw.get("rc", 0), kw.get("out", ""), ""))

    def test_success_prints_the_total_with_staleness(self, push_module, scripts, monkeypatch):
        self._proc(monkeypatch, push_module, out=_COVERAGE_TABLE)
        mtime = (scripts / "jacoco.exec").stat().st_mtime
        line = push_module.coverage_summary(scripts, scripts, now=mtime + 2 * 3600)
        assert "branch 78%, instruction 85%" in line
        assert "2 hours old" in line

    def test_nonzero_exit_is_no_data(self, push_module, scripts, monkeypatch):
        self._proc(monkeypatch, push_module, rc=1, out=_COVERAGE_TABLE)
        assert push_module.coverage_summary(scripts, scripts) == "coverage: no data (coverage.py failed: exit 1)"

    def test_unparsable_output_is_no_data_with_reason(self, push_module, scripts, monkeypatch):
        self._proc(monkeypatch, push_module, out="garbage\n")
        assert push_module.coverage_summary(scripts, scripts) == \
            "coverage: no data (coverage.py failed: no TOTAL row in its output)"

    def test_no_exec_files_names_the_reason(self, push_module, scripts):
        (scripts / "coverage.py").write_text(
            "def collect_jacoco_inputs(): return [], [], []\n", encoding="utf-8")
        assert push_module.coverage_summary(scripts, scripts) == \
            "coverage: no data (no jacoco.exec files under target/; run the Java tests first)"

    def test_timeout_is_no_data(self, push_module, scripts, monkeypatch):
        def boom(*a, **k):
            raise subprocess.TimeoutExpired("coverage.py", 120)
        monkeypatch.setattr(push_module.subprocess, "run", boom)
        assert push_module.coverage_summary(scripts, scripts) == \
            "coverage: no data (coverage.py failed: timed out after 120s)"

    def test_missing_jar_is_no_data_and_runs_nothing(self, push_module, scripts, monkeypatch):
        for jar in (scripts / "m2").rglob("*.jar"):
            jar.unlink()
        calls = []
        monkeypatch.setattr(push_module.subprocess, "run", lambda *a, **k: calls.append(a))
        assert push_module.coverage_summary(scripts, scripts) == (
            "coverage: no data (JaCoCo CLI 1.0 jar missing from ~/.m2; "
            "run: python3 scripts/coverage.py --by-module once to fetch it)")
        assert calls == []

    def test_missing_coverage_script_is_no_data(self, push_module, tmp_path):
        line = push_module.coverage_summary(tmp_path, tmp_path)
        assert line.startswith("coverage: no data (coverage.py failed: ")

    def test_a_die_inside_coverage_py_is_no_data(self, push_module, scripts):
        (scripts / "coverage.py").write_text("import sys\nsys.exit(1)\n", encoding="utf-8")
        assert push_module.coverage_summary(scripts, scripts) == \
            "coverage: no data (coverage.py failed: exited with status 1)"

    def test_say_coverage_prints_through_say(self, push_module, monkeypatch):
        lines = _said(push_module, monkeypatch)
        monkeypatch.setattr(push_module, "coverage_summary", lambda *a, **k: "coverage: no data")
        push_module.say_coverage(Path("."), Path("."))
        assert lines == ["\ncoverage: no data"]

    @pytest.mark.parametrize("line, summary", [
        ("📊 coverage: branch 91%, instruction 95% (data from 2026-12-27 12:12, under 1 hour old; "
         "last-known, push does not re-run the suite)",
         "coverage: branch 91%, instruction 95% (data from 2026-12-27 12:12, under 1 hour old; "
         "last-known, push does not re-run the suite)"),
        ("📊 coverage: branch 78%, instruction 85% (data from 2026-12-20 09:14, 7 days old; "
         "last-known, push does not re-run the suite)",
         "coverage: branch 78%, instruction 85% (data from 2026-12-20 09:14, 7 days old; "
         "last-known, push does not re-run the suite)"),
        ("coverage: no data (no jacoco.exec files under target/; run the Java tests first)",
         "coverage: no data (no jacoco.exec files under target/; run the Java tests first)"),
    ], ids=["fresh", "stale", "no-data"])
    def test_say_coverage_under_a_console_draws_a_coverage_row(self, push_module, monkeypatch, line, summary):
        lines = _said(push_module, monkeypatch)
        monkeypatch.setattr(push_module, "coverage_summary", lambda *a, **k: line)
        monkeypatch.setattr(push_module, "console_active", lambda: True)
        rows = []

        class FakeRow:
            summary = None

        @contextlib.contextmanager
        def fake_row(step_id, title, *, label=None):
            row = FakeRow()
            yield row
            rows.append((step_id, title, label, row.summary))

        fake_run = types.SimpleNamespace(row=fake_row)
        monkeypatch.setattr(push_module._juneau, "load", lambda: (fake_run,))
        push_module.say_coverage(Path("."), Path("."))
        assert lines == [f"\n{line}"]
        assert rows == [("coverage", "Coverage", "Coverage", summary)]

    def test_say_coverage_in_plain_mode_draws_no_row(self, push_module, monkeypatch):
        _said(push_module, monkeypatch)
        monkeypatch.setattr(push_module, "coverage_summary", lambda *a, **k: "coverage: no data")
        monkeypatch.setattr(push_module, "console_active", lambda: False)
        monkeypatch.setattr(push_module._juneau, "load", lambda: pytest.fail("no row expected"))
        push_module.say_coverage(Path("."), Path("."))

    @pytest.mark.parametrize("console, no_coverage, dry_run, test_only, expected", [
        (True, False, False, False, True), (False, False, False, False, False), (True, True, False, False, False),
        (True, False, True, False, False), (True, False, False, True, False)],
        ids=["console", "plain", "no-coverage", "dry-run", "test-only"])
    def test_plan_ends_with_the_coverage_row_only_when_it_will_run(self, push_module, tmp_path, console, no_coverage,
                                                                   dry_run, test_only, expected):
        args = argparse.Namespace(test_only=test_only, tracker_audit=False, skip_tests=True, no_coverage=no_coverage,
                                  dry_run=dry_run)
        ids = [i for i, _ in push_module.push_plan(args, tmp_path, console)]
        assert ("coverage" in ids) is expected
        if expected:
            assert ids[-3:] == ["push", "pr", "coverage"]    # PR mode: the PR row sits between Push and Coverage


def test_no_coverage_flag_is_wired(push_module, monkeypatch):
    monkeypatch.setattr(push_module.sys, "argv", ["push.py", "msg"])
    assert push_module.parse_args(["msg"]).no_coverage is False
    assert push_module.parse_args(["msg", "--no-coverage"]).no_coverage is True


class TestDefaultKeep:
    """Split panes stay open after success too, unless --keep or JUNEAU_TERMINAL_KEEP says otherwise."""

    def test_the_default_keeps_the_panes_always(self, push_module):
        args = argparse.Namespace(keep=None)
        push_module.default_keep(args, {})
        assert args.keep == "always"

    def test_an_explicit_flag_wins(self, push_module):
        args = argparse.Namespace(keep="never")
        push_module.default_keep(args, {})
        assert args.keep == "never"

    def test_the_environment_variable_is_left_for_the_toolkit(self, push_module):
        args = argparse.Namespace(keep=None)
        push_module.default_keep(args, {"JUNEAU_TERMINAL_KEEP": "fail"})
        assert args.keep is None


# ---------------------------------------------------------------------------------------
# PR mode (the default): jb<N> branch, explicit-refspec push, `gh pr create`; --direct is the old path.
# ---------------------------------------------------------------------------------------
def _remote_branch(remote_repo: Path, name: str) -> None:
    """Make `name` exist on origin (pointing at master's commit)."""
    _run(remote_repo, "git", "branch", name, "master")


def _fake_gh(push_module, monkeypatch, *, code=0, out="https://github.com/apache/juneau/pull/5\n", err=""):
    """Replace only `gh` calls (recording their argv); everything else, git included, still runs for real."""
    calls = []
    real_run = subprocess.run

    def fake(cmd, *a, **k):
        if cmd and cmd[0] == "gh":
            calls.append(list(cmd))
            return subprocess.CompletedProcess(cmd, code, out, err)
        return real_run(cmd, *a, **k)

    monkeypatch.setattr(push_module.subprocess, "run", fake)
    return calls


def _stage_file(repo_dir: Path, name: str = "feature.txt") -> None:
    (repo_dir / name).write_text("new work\n", encoding="utf-8")
    _run(repo_dir, "git", "add", name)


class TestNextBranchName:
    def test_none_starts_at_one(self, push_module, repo):
        assert push_module.next_branch_name(repo) == "jb1"

    def test_one_past_the_highest_across_gaps(self, push_module, repo):
        _run(repo, "git", "branch", "jb1")
        _run(repo, "git", "branch", "jb5")
        assert push_module.next_branch_name(repo) == "jb6"

    def test_names_with_a_suffix_or_no_digits_are_ignored(self, push_module, repo):
        _run(repo, "git", "branch", "jb12-foo")
        _run(repo, "git", "branch", "jbx")
        _run(repo, "git", "branch", "jb2")
        assert push_module.next_branch_name(repo) == "jb3"

    def test_a_local_only_highest_counts(self, push_module, repo, remote_repo):
        _remote_branch(remote_repo, "jb2")
        _run(repo, "git", "branch", "jb7")
        assert push_module.next_branch_name(repo) == "jb8"

    def test_a_remote_only_highest_counts(self, push_module, repo, remote_repo):
        _run(repo, "git", "branch", "jb2")
        _remote_branch(remote_repo, "jb9")
        assert push_module.next_branch_name(repo) == "jb10"

    def test_an_unreachable_origin_is_a_refusal_not_jb1(self, push_module, repo, remote_repo):
        _run(repo, "git", "remote", "set-url", "origin", str(remote_repo) + "-missing")
        with pytest.raises(push_module.PrModeError):
            push_module.next_branch_name(repo)


class TestPrModeRefusals:
    def test_an_existing_branch_name_is_refused_before_anything_runs(self, flow, repo, capsys):
        _run(repo, "git", "branch", "taken")
        assert flow("msg", "--branch", "taken") == 2
        assert flow.gates == []
        assert "branch taken already exists" in capsys.readouterr().err

    def test_a_name_that_exists_only_on_origin_is_refused(self, flow, remote_repo):
        _remote_branch(remote_repo, "taken")
        assert flow("msg", "--branch", "taken") == 2
        assert flow.gates == []

    def test_a_free_branch_name_proceeds(self, flow, repo):
        assert flow("msg", "--branch", "mine") == 0
        assert "gate" in flow.gates
        assert _run(repo, "git", "branch", "--list", "mine") == ""

    def test_an_invalid_branch_name_is_refused(self, flow):
        assert flow("msg", "--branch", "bad..name") == 2

    def test_not_on_master_is_refused_and_mentions_pr_mode(self, flow, push_module, monkeypatch, capsys):
        monkeypatch.setattr(push_module, "current_branch", lambda root: "hotfix")
        assert flow("msg") == 2
        assert flow.gates == []
        err = capsys.readouterr().err
        assert "PR mode starts from master" in err
        assert "branch hotfix" in err
        assert "--direct" in err

    def test_direct_does_not_need_master(self, flow, push_module, monkeypatch):
        monkeypatch.setattr(push_module, "current_branch", lambda root: "hotfix")
        assert flow("msg", "--direct") == 0

    def test_gh_missing_is_refused_before_anything_runs(self, flow, push_module, monkeypatch, capsys):
        monkeypatch.setattr(push_module, "gh_problem", lambda continuing=False: "the GitHub CLI (`gh`) is not on PATH.")
        assert flow("msg") == 2
        assert flow.gates == []
        assert "cannot open a pull request" in capsys.readouterr().err

    @pytest.mark.parametrize("flag", ["--no-pr", "--direct"])
    def test_gh_is_not_needed_with_no_pr_or_direct(self, flow, push_module, monkeypatch, flag):
        monkeypatch.setattr(push_module, "gh_problem", lambda continuing=False: "gone")
        assert flow("msg", flag) == 0

    def test_direct_with_branch_or_no_pr_is_an_argument_error(self, push_module):
        for extra in (["--no-pr"], ["--branch", "x"]):
            with pytest.raises(SystemExit) as e:
                push_module.parse_args(["msg", "--direct", *extra])
            assert e.value.code == 2

    def test_gh_detection_checks_the_path_then_the_login(self, push_module, monkeypatch):
        push_module = _load_push_module()    # the real gh_problem, not the autouse stand-in
        monkeypatch.setattr(push_module.shutil, "which", lambda tool, *a, **k: None)
        assert "not on PATH" in push_module.gh_problem()
        monkeypatch.setattr(push_module.shutil, "which", lambda tool, *a, **k: "/bin/gh")
        seen = []

        def fake(cmd, *a, **k):
            seen.append(list(cmd))
            return subprocess.CompletedProcess(cmd, 1, "", "not logged in")

        monkeypatch.setattr(push_module.subprocess, "run", fake)
        assert "not logged in" in push_module.gh_problem()
        assert seen == [["gh", "auth", "status"]]
        monkeypatch.setattr(push_module.subprocess, "run", lambda cmd, *a, **k: subprocess.CompletedProcess(cmd, 0, "", ""))
        assert push_module.gh_problem() is None

    def test_gh_remedy_names_no_pr_only_when_it_helps(self, push_module, monkeypatch):
        push_module = _load_push_module()
        monkeypatch.setattr(push_module.shutil, "which", lambda tool, *a, **k: None)
        assert "--no-pr" in push_module.gh_problem()
        assert "--no-pr" not in push_module.gh_problem(continuing=True)
        monkeypatch.setattr(push_module.shutil, "which", lambda tool, *a, **k: "/bin/gh")
        monkeypatch.setattr(push_module.subprocess, "run", lambda cmd, *a, **k: subprocess.CompletedProcess(cmd, 1, "", "no"))
        assert "--no-pr" in push_module.gh_problem()
        assert "--no-pr" not in push_module.gh_problem(continuing=True)


class TestDryRunPlansThePr:
    def test_prints_the_branch_refspec_and_title_and_changes_nothing(self, flow, repo, capsys):
        head = _run(repo, "git", "rev-parse", "HEAD")
        assert flow("Fix the cap\n\nLonger body", "--dry-run") == 0
        out = capsys.readouterr().out
        assert "branch jb1" in out
        assert "push origin jb1:jb1" in out
        assert "PR title: Fix the cap" in out
        assert "git checkout -b jb1 --no-track" in out
        assert "gh pr create --base master --head jb1 --title 'Fix the cap' --body 'Longer body'" in out
        assert _run(repo, "git", "branch", "--list", "jb*") == ""
        assert _run(repo, "git", "rev-parse", "HEAD") == head
        assert _run(repo, "git", "branch", "--show-current") == "master"

    def test_the_planned_number_follows_the_existing_branches(self, flow, remote_repo, capsys):
        _remote_branch(remote_repo, "jb4")
        assert flow("msg", "--dry-run") == 0
        assert "branch jb5" in capsys.readouterr().out

    def test_no_pr_dry_run_says_so(self, flow, capsys):
        assert flow("msg", "--dry-run", "--no-pr") == 0
        out = capsys.readouterr().out
        assert "no pull request (--no-pr)" in out
        assert "skipped (--no-pr)" in out

    def test_direct_dry_run_keeps_the_old_plan(self, flow, capsys):
        assert flow("msg", "--dry-run", "--direct") == 0
        out = capsys.readouterr().out
        assert "DIRECT mode" in out
        assert "Push to the tracked upstream" in out
        assert "jb1" not in out
        assert "gh pr create" not in out


class TestPrArgv:
    def test_title_is_the_first_line_and_body_the_rest(self, push_module):
        assert push_module.split_message("Title line\n\nBody one\nBody two\n") == ("Title line", "Body one\nBody two")

    def test_body_is_the_title_again_without_a_rest(self, push_module):
        assert push_module.split_message("Only a title") == ("Only a title", "Only a title")
        assert push_module.split_message("Title\n\n  \n") == ("Title", "Title")

    def test_gh_argv_has_title_and_body_as_separate_items(self, push_module):
        assert push_module.pr_create_command("jb4", "T it", "B\nody") == [
            "gh", "pr", "create", "--base", "master", "--head", "jb4", "--title", "T it", "--body", "B\nody"]

    def test_push_uses_an_explicit_refspec_never_a_bare_push(self, push_module):
        assert push_module.push_branch_command("jb4") == ["git", "push", "origin", "jb4:jb4"]

    def test_compare_url(self, push_module):
        assert push_module.compare_url("git@github.com:apache/juneau.git", "jb2") == \
            "https://github.com/apache/juneau/compare/master...jb2?expand=1"
        assert push_module.compare_url("https://github.com/apache/juneau", "jb2").endswith("apache/juneau/compare/master...jb2?expand=1")
        assert push_module.compare_url("/tmp/some/remote.git", "jb2") == ""

    def test_the_plan_has_branch_and_pr_rows_and_labels_the_branch_push(self, push_module, tmp_path):
        base = dict(test_only=False, tracker_audit=False, skip_tests=True, no_coverage=True, dry_run=False)
        plan = push_module.push_plan(argparse.Namespace(direct=False, no_pr=False, **base), tmp_path, False)
        assert [i for i, _ in plan][-4:] == ["branch", "commit", "push", "pr"]
        assert dict(plan)["push"] == "Push branch"
        assert dict(plan)["pr"] == "Open PR"
        no_pr = push_module.push_plan(argparse.Namespace(direct=False, no_pr=True, **base), tmp_path, False)
        assert [i for i, _ in no_pr][-3:] == ["branch", "commit", "push"]
        direct = push_module.push_plan(argparse.Namespace(direct=True, no_pr=False, **base), tmp_path, False)
        assert [i for i, _ in direct][-2:] == ["commit", "push"]
        assert dict(direct)["push"] == "Push"


class TestPrBranchFlow:
    def test_branch_commit_and_push_leave_master_alone(self, push_module, repo, remote_repo):
        master_before = _run(remote_repo, "git", "rev-parse", "master")
        _stage_file(repo)
        progress = []
        status, _ = push_module.commit_and_push(repo, "Add feature", 1, branch="jb1", progress=progress)
        assert status == "ok"
        assert progress == ["branch", "commit", "push"]
        assert _run(repo, "git", "branch", "--show-current") == "jb1"
        assert _run(remote_repo, "git", "rev-parse", "jb1") == _run(repo, "git", "rev-parse", "HEAD")
        assert _run(remote_repo, "git", "rev-parse", "master") == master_before
        # --no-track: the branch has no upstream, so a bare `git push` could never reach master through it
        assert subprocess.run(["git", "rev-parse", "--abbrev-ref", "jb1@{upstream}"], cwd=repo,
                              capture_output=True, check=False).returncode != 0

    def test_nothing_staged_with_unpushed_master_commits_is_refused(self, push_module, repo, remote_repo):
        _local_only_commit(repo)
        status, _ = push_module.commit_and_push(repo, "x", 1, branch="jb1")
        assert status == "error"
        assert _run(repo, "git", "branch", "--list", "jb*") == ""

    def test_nothing_staged_and_nothing_ahead_is_a_no_op(self, push_module, repo):
        assert push_module.commit_and_push(repo, "x", 1, branch="jb1")[0] == "nothing_to_do"

    def test_the_guards_still_run_in_pr_mode(self, push_module, repo):
        _stage_file(repo)
        (repo / "stray.txt").write_text("unreviewed\n", encoding="utf-8")
        progress = []
        assert push_module.commit_and_push(repo, "x", 1, branch="jb1", progress=progress)[0] == "error"
        assert progress == []
        assert _run(repo, "git", "branch", "--show-current") == "master"

    def test_finish_opens_the_pr_with_the_exact_argv_and_returns_to_master(self, push_module, repo, monkeypatch, capsys):
        _stage_file(repo)
        push_module.commit_and_push(repo, "Add feature\n\nWhy it matters", 1, branch="jb1")
        calls = _fake_gh(push_module, monkeypatch)
        args = argparse.Namespace(pr_branch="jb1", message="Add feature\n\nWhy it matters", no_pr=False)
        assert push_module.finish_pr(repo, args, 4) == 0
        assert calls == [["gh", "pr", "create", "--base", "master", "--head", "jb1",
                          "--title", "Add feature", "--body", "Why it matters"]]
        assert "https://github.com/apache/juneau/pull/5" in capsys.readouterr().out
        assert _run(repo, "git", "branch", "--show-current") == "master"
        assert _run(repo, "git", "status", "--porcelain") == ""

    def test_no_pr_skips_gh_and_still_returns_to_master(self, push_module, repo, monkeypatch):
        _stage_file(repo)
        push_module.commit_and_push(repo, "Add feature", 1, branch="jb1")
        calls = _fake_gh(push_module, monkeypatch)
        args = argparse.Namespace(pr_branch="jb1", message="Add feature", no_pr=True)
        assert push_module.finish_pr(repo, args, 4) == 0
        assert calls == []
        assert _run(repo, "git", "branch", "--show-current") == "master"

    def test_a_failed_gh_leaves_the_branch_and_prints_the_recovery(self, push_module, repo, remote_repo, monkeypatch, capsys):
        _stage_file(repo)
        progress = []
        push_module.commit_and_push(repo, "Add feature", 1, branch="jb1", progress=progress)
        _fake_gh(push_module, monkeypatch, code=1, out="", err="boom")
        args = argparse.Namespace(pr_branch="jb1", message="Add feature", no_pr=False)
        assert push_module.finish_pr(repo, args, 4) == 1
        out = capsys.readouterr().out
        assert "The work is on branch jb1" in out
        assert "gh pr create --base master --head jb1 --title 'Add feature' --body 'Add feature'" in out
        assert "git push origin jb1:jb1" not in out.split("The work is on branch")[1]    # already pushed; only the PR is left
        assert _run(repo, "git", "branch", "--list", "jb1") != ""
        assert _run(remote_repo, "git", "rev-parse", "jb1") == _run(repo, "git", "rev-parse", "jb1")
        assert _run(repo, "git", "branch", "--show-current") == "master"    # clean tree: safe to switch back

    def test_a_failed_push_prints_the_push_and_pr_commands(self, push_module, repo, monkeypatch, capsys):
        _stage_file(repo)
        hook = repo / ".git" / "hooks" / "pre-push"
        hook.write_text("#!/bin/sh\nexit 1\n", encoding="utf-8")
        hook.chmod(0o755)
        progress = []
        status, _ = push_module.commit_and_push(repo, "Add feature", 1, branch="jb1", progress=progress)
        assert status == "error"
        assert progress == ["branch", "commit"]
        push_module.say_recovery(repo, "jb1", "Add feature", "Add feature", progress, False)
        out = capsys.readouterr().out
        assert "git push origin jb1:jb1" in out
        assert "gh pr create" in out
        assert _run(repo, "git", "branch", "--list", "jb1") != ""

    def test_recovery_lines_by_stage(self, push_module):
        lines = push_module.recovery_lines("jb2", "T", "B", ["branch"], False)
        assert lines[0].startswith("Branch jb2 exists and holds your staged (uncommitted) work")
        assert "  git commit -m T" in lines
        assert "  git push origin jb2:jb2" in lines
        assert any(l.startswith("  gh pr create") for l in lines)
        done = push_module.recovery_lines("jb2", "T", "B", ["branch", "commit", "push"], True)
        assert done == ["Branch jb2 holds the work (committed).", "  git checkout master"]
        assert "nothing was committed" in push_module.recovery_lines("jb2", "T", "B", [], False)[0]

    def test_a_dirty_tree_is_not_switched_away_from_the_branch(self, push_module, repo, capsys):
        _stage_file(repo)
        push_module.commit_and_push(repo, "Add feature", 1, branch="jb1")
        (repo / "README.md").write_text("edited\n", encoding="utf-8")
        push_module.say_recovery(repo, "jb1", "Add feature", "Add feature", ["branch", "commit", "push"], False)
        assert _run(repo, "git", "branch", "--show-current") == "jb1"

    def test_ensure_free_branch_renumbers_an_auto_name_but_never_a_chosen_one(self, push_module, repo, remote_repo):
        _remote_branch(remote_repo, "jb1")
        auto = argparse.Namespace(pr_branch="jb1", branch=None)
        push_module.ensure_free_branch(repo, auto)
        assert auto.pr_branch == "jb2"
        chosen = argparse.Namespace(pr_branch="jb1", branch="jb1")
        with pytest.raises(push_module.PrModeError):
            push_module.ensure_free_branch(repo, chosen)


class TestContinueExistingPr:
    """On a jb<N> branch with an open pull request the run commits and pushes onto it and opens no new PR."""

    PR = [{"number": 7, "url": "https://github.com/apache/juneau/pull/7"}]

    def _on_branch(self, push_module, repo, monkeypatch, name="jb3"):
        _run(repo, "git", "checkout", "-b", name, "--no-track")
        monkeypatch.setattr(push_module, "current_branch", lambda root: name)

    def _gh(self, push_module, monkeypatch, prs):
        return _fake_gh(push_module, monkeypatch, out=json.dumps(prs))

    def test_master_is_unchanged_and_never_asks_gh_about_prs(self, flow, push_module, monkeypatch, repo):
        calls = self._gh(push_module, monkeypatch, self.PR)
        assert flow("msg", "--dry-run") == 0
        assert calls == []
        assert push_module.parse_args(["msg"]).pr_continue is None

    def test_a_jb_branch_with_an_open_pr_proceeds_and_records_the_url(self, flow, push_module, monkeypatch, repo, capsys):
        self._on_branch(push_module, repo, monkeypatch)
        calls = self._gh(push_module, monkeypatch, self.PR)
        assert flow("msg") == 0
        assert "gate" in flow.gates
        assert calls == [["gh", "pr", "list", "--head", "jb3", "--state", "open", "--json", "number,url"]]

    def test_the_dry_run_plans_the_existing_branch_and_pr(self, flow, push_module, monkeypatch, repo, capsys):
        self._on_branch(push_module, repo, monkeypatch)
        self._gh(push_module, monkeypatch, self.PR)
        assert flow("msg", "--dry-run") == 0
        out = capsys.readouterr().out
        assert "Continuing pull request https://github.com/apache/juneau/pull/7" in out
        assert "Use existing branch jb3" in out
        assert "Push branch: git push origin jb3:jb3" in out
        assert "gh pr create" not in out
        assert "git checkout -b" not in out
        assert _run(repo, "git", "branch", "--show-current") == "jb3"

    def test_a_jb_branch_without_an_open_pr_is_refused(self, flow, push_module, monkeypatch, repo, capsys):
        self._on_branch(push_module, repo, monkeypatch)
        self._gh(push_module, monkeypatch, [])
        assert flow("msg") == 2
        assert flow.gates == []
        assert "branch jb3 has no open pull request" in capsys.readouterr().err

    def test_a_failing_gh_lookup_is_refused(self, flow, push_module, monkeypatch, repo, capsys):
        self._on_branch(push_module, repo, monkeypatch)
        _fake_gh(push_module, monkeypatch, code=1, out="", err="no network")
        assert flow("msg") == 2
        assert "gh pr list --head jb3` failed: no network" in capsys.readouterr().err

    def test_gh_missing_is_refused_on_a_jb_branch(self, flow, push_module, monkeypatch, repo, capsys):
        self._on_branch(push_module, repo, monkeypatch)
        monkeypatch.setattr(push_module, "gh_problem", lambda continuing=False: "the GitHub CLI (`gh`) is not on PATH.")
        assert flow("msg") == 2
        assert "cannot look up the pull request of jb3" in capsys.readouterr().err

    def test_branch_flag_is_refused_when_continuing(self, flow, push_module, monkeypatch, repo, capsys):
        self._on_branch(push_module, repo, monkeypatch)
        self._gh(push_module, monkeypatch, self.PR)
        assert flow("msg", "--branch", "other") == 2
        assert "continues the pull request of jb3" in capsys.readouterr().err

    @pytest.mark.parametrize("name", ["hotfix", "jb12-foo", "main", "HEAD"], ids=["other", "named-jb", "main", "detached"])
    def test_any_other_branch_or_detached_head_is_refused(self, flow, push_module, monkeypatch, name, capsys):
        calls = self._gh(push_module, monkeypatch, self.PR)
        monkeypatch.setattr(push_module, "current_branch", lambda root: name)
        assert flow("msg") == 2
        assert flow.gates == []
        assert calls == []
        err = capsys.readouterr().err
        assert "PR mode starts from master" in err
        assert ("a detached HEAD" if name == "HEAD" else f"branch {name}") in err

    def test_direct_on_a_jb_branch_never_looks_up_a_pr(self, flow, push_module, monkeypatch, repo):
        self._on_branch(push_module, repo, monkeypatch)
        calls = self._gh(push_module, monkeypatch, [])
        assert flow("msg", "--direct") == 0
        assert calls == []

    def test_commit_and_push_commits_onto_the_branch_and_pushes_without_force(self, push_module, repo, remote_repo,
                                                                                monkeypatch, capsys):
        self._on_branch(push_module, repo, monkeypatch)
        _stage_file(repo)
        progress = []
        pushes = []
        real_run = push_module.run_command

        def spy(cmd, *a, **k):
            pushes.append(list(cmd))
            return real_run(cmd, *a, **k)

        monkeypatch.setattr(push_module, "run_command", spy)
        status, _ = push_module.commit_and_push(repo, "More work", 1, branch="jb3", progress=progress,
                                                existing_branch=True)
        assert status == "ok"
        assert progress == ["commit", "push"]
        assert ["git", "push", "origin", "jb3:jb3"] in pushes
        assert not any("--force" in c or "-f" in c or "--force-with-lease" in c for c in pushes)
        assert not any(c[:3] == ["git", "checkout", "-b"] for c in pushes)
        assert _run(remote_repo, "git", "rev-parse", "jb3") == _run(repo, "git", "rev-parse", "HEAD")
        assert _run(repo, "git", "branch", "--show-current") == "jb3"
        assert "Using existing branch jb3" in capsys.readouterr().out

    def test_finish_prints_the_existing_pr_opens_none_and_stays_on_the_branch(self, push_module, repo, monkeypatch, capsys):
        self._on_branch(push_module, repo, monkeypatch)
        calls = self._gh(push_module, monkeypatch, self.PR)
        args = argparse.Namespace(pr_branch="jb3", message="More work", no_pr=False,
                                  pr_continue="https://github.com/apache/juneau/pull/7")
        assert push_module.finish_pr(repo, args, 4) == 0
        assert calls == []
        assert "https://github.com/apache/juneau/pull/7" in capsys.readouterr().out
        assert _run(repo, "git", "branch", "--show-current") == "jb3"

    def test_unpushed_commits_with_nothing_staged_are_pushed_to_the_branch(self, push_module, repo, remote_repo, monkeypatch):
        self._on_branch(push_module, repo, monkeypatch)
        _run(repo, "git", "push", "-u", "origin", "jb3")
        _local_only_commit(repo)
        status, _ = push_module.commit_and_push(repo, "x", 1, branch="jb3", existing_branch=True)
        assert status == "ok"
        assert _run(remote_repo, "git", "rev-parse", "jb3") == _run(repo, "git", "rev-parse", "HEAD")

    def test_the_plan_labels_the_existing_branch_and_pr(self, push_module, tmp_path):
        args = argparse.Namespace(direct=False, no_pr=True, pr_continue="https://x/pull/7", test_only=False,
                                  tracker_audit=False, skip_tests=True, no_coverage=True, dry_run=False)
        plan = push_module.push_plan(args, tmp_path, False)
        assert [i for i, _ in plan][-4:] == ["branch", "commit", "push", "pr"]
        assert dict(plan)["branch"] == "Use existing branch"
        assert dict(plan)["pr"] == "Existing PR"

    def test_no_warning_when_up_to_date_with_master(self, push_module, repo):
        assert push_module.behind_base_warning(repo) is None

    def test_a_branch_behind_master_gets_a_warning(self, push_module, repo, remote_repo, tmp_path, monkeypatch):
        self._on_branch(push_module, repo, monkeypatch)
        _push_from_elsewhere(tmp_path, remote_repo)
        warning = push_module.behind_base_warning(repo)
        assert "1 commit(s) behind origin/master" in warning

    def test_the_warning_does_not_stop_the_run(self, flow, push_module, monkeypatch, repo, remote_repo, tmp_path, capsys):
        self._on_branch(push_module, repo, monkeypatch)
        _push_from_elsewhere(tmp_path, remote_repo)
        self._gh(push_module, monkeypatch, self.PR)
        assert flow("msg") == 0
        assert "gate" in flow.gates

    def test_a_failed_fetch_gives_no_warning(self, push_module, repo):
        _run(repo, "git", "remote", "set-url", "origin", "/nonexistent/remote.git")
        assert push_module.behind_base_warning(repo) is None


class TestDirectKeepsTheOldPath:
    def test_commit_and_push_without_a_branch_pushes_master_to_its_upstream(self, push_module, repo, remote_repo):
        _stage_file(repo)
        status, _ = push_module.commit_and_push(repo, "Hot fix", 1)
        assert status == "ok"
        assert _run(repo, "git", "branch", "--show-current") == "master"
        assert _run(remote_repo, "git", "rev-parse", "master") == _run(repo, "git", "rev-parse", "HEAD")
        assert _run(repo, "git", "branch", "--list", "jb*") == ""

    def test_direct_sets_no_pr_branch(self, push_module):
        args = push_module.parse_args(["msg", "--direct"])
        assert args.direct
        assert args.pr_branch is None
