#!/usr/bin/env python3
#
# Licensed to the Apache Software Foundation (ASF) under one or more
# contributor license agreements.  See the NOTICE file distributed with
# this work for additional information regarding copyright ownership.
# The ASF licenses this file to You under the Apache License, Version 2.0
# (the "License"); you may not use this file except in compliance with
# the License.  You may obtain a copy of the License at
#
#      http://www.apache.org/licenses/LICENSE-2.0
#
# Unless required by applicable law or agreed to in writing, software
# distributed under the License is distributed on an "AS IS" BASIS,
# WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
# See the License for the specific language governing permissions and
# limitations under the License.

"""
Builds, tests, commits and pushes Juneau in one command.

Full docs: push.md
"""

import argparse
import contextlib
import importlib.util
import json
import os
import platform
import re
import shlex
import shutil
import signal
import subprocess
import sys
import tempfile
import time
import xml.etree.ElementTree as ET
from datetime import datetime, timezone
from pathlib import Path

# The shared loader (_juneau.py) sits beside this script; appended, so no script here shadows an installed module.
if str(Path(__file__).resolve().parent) not in sys.path:
    sys.path.append(str(Path(__file__).resolve().parent))
import _juneau  # noqa: E402
import jdk  # noqa: E402
import jdk_passes  # noqa: E402
import mvn_lock  # noqa: E402


# git commit and git push run under a PTY so ssh, pinentry or a credential helper can prompt.  After this many silent
# seconds, a partial line is shown on the board as a prompt.
WATCHDOG_SECONDS = 20


def toolkit(name):
    """A juneau_terminal_scripts module (git, run, notify, prompt, proc) from the in-tree toolkit."""
    _juneau.load()
    return importlib.import_module(f"juneau_terminal_scripts.{name}")


def say(text="", level="info"):
    """Status text: printed as before, or a filtered note when a console view owns the screen."""
    _juneau.load()[0].say(text, level=level)


def console_active():
    """True when a juneau_terminal console view draws the terminal."""
    return _juneau.load()[0].console_active()


def run_gate(cmd, cwd, step_id, title, label):
    """
    A gate script's exit code.  Under a console view it runs through run_tool as a row, with its output in the full
    log; otherwise it runs on the terminal as before.  The caller interprets the code (each gate has its own
    exit-code contract).
    """
    run = _juneau.load()[0]
    if not run.console_active():
        return subprocess.run(cmd, cwd=cwd, check=False).returncode
    return run.run_tool(cmd, "generic", step_id, title, n=next_step_number(), cwd=cwd,  # NOSONAR python:S1192 - a parser name, as in run_command
                        label=label).exit


def aborted(text, *hint):
    """
    Stop the push after a failed row: text and the hint lines as error lines, or under a console view (where the
    failed row already says what stopped) only the hint lines, as a hint.  Returns the exit code, 1.
    """
    run = _juneau.load()[0]
    if run.console_active():
        if hint:
            run.hint(list(hint))
    else:
        say(text, "error")
        for line in hint:
            say(line, "error")
    return 1


def next_step_number(count=1):
    """The next top-level step number, from the toolkit's session counter (the one run.step, run.gate and
    run.handoff use); count > 1 reserves a block."""
    return toolkit("run")._next_n(count=count)


@contextlib.contextmanager
def marked_step(step_id, title, label=None):
    """A terminal-protocol step around a block (run.step): silent unless TERMINAL_MARKERS=1 or a console view is active."""
    with toolkit("run").step(step_id, title, label=label) as step:
        yield step


def run_marked(step_id, title, cmd, description, cwd=None, tool=None, label=None, summarize=None):
    """
    run_command() as the protocol step `step_id`.  With `tool` ("maven", "generic", ...) and markers on, or with a
    console view active, juneau_terminal runs the command and reports its progress; otherwise the call is just wrapped
    in a step.  summarize(output) becomes the row's text under a console view.
    """
    run = _juneau.load()[0]
    if (tool is not None and run.enabled()) or run.console_active():
        return run_command(cmd, description, cwd, tool=tool, step_id=step_id, title=title, n=next_step_number(),
                           label=label, summarize=summarize)
    with marked_step(step_id, title) as step:
        ok = run_command(cmd, description, cwd, label=label)
        if not ok:
            step.fail()
        return ok


def run_command(cmd, description, cwd=None, tool=None, step_id=None, title=None, n=None, parent=None, *,
                label=None, capture=False, tty=False, summarize=None, watchdog=None):
    """
    Run a shell command and handle errors.

    Args:
        cmd: Command to run (string or list)
        description: Description of the step for output
        cwd: Working directory (defaults to script parent directory)
        tool: juneau_terminal parser name; with it (and a list cmd) the command runs as the protocol step `step_id`
            when markers are on
        step_id, title, n, parent, label: the step fields.  With a console view active, a list cmd with a
            step_id also runs through run_tool (tool defaults to "generic"), so its output stays off the screen
        capture, tty, summarize, watchdog: passed to run_tool

    Returns:
        True if successful, False otherwise
    """
    if cwd is None:
        cwd = Path(__file__).parent.parent

    run = _juneau.load()[0]
    console = run.console_active()
    say(description.strip() if console else f"\n{description}")
    say(f"Running: {' '.join(cmd) if isinstance(cmd, list) else cmd}")

    try:
        # Only with markers on (and a tool) or a console view does run_tool take over; otherwise the original call
        # below runs unchanged.
        routed = isinstance(cmd, list) and (
            (tool is not None and run.enabled()) or (step_id is not None and console))
        if routed:
            result = run.run_tool(cmd, tool or "generic", step_id, title or description.strip(), n=n, parent=parent,
                                  cwd=cwd, capture=capture, tty=tty, summarize=summarize, label=label,
                                  watchdog=watchdog)
            if result.exit != 0:
                raise subprocess.CalledProcessError(result.exit, cmd)
        else:
            subprocess.run(
                cmd,
                cwd=cwd,
                shell=isinstance(cmd, str),
                check=True,
                capture_output=False,
                text=True
            )
        say(f"✅ {description} - SUCCESS")
        return True
    except subprocess.CalledProcessError as e:
        say(f"❌ {description} - FAILED (exit code: {e.returncode})", "error")
        return False
    except Exception as e:
        say(f"❌ {description} - FAILED: {e}", "error")
        return False


#: Set to exactly "1" to silence the end-of-run sound and the terminal bell (also honored by test.py).
PUSH_NO_SOUND_ENV = "JUNEAU_PUSH_NO_SOUND"


def run_tracker_audit_gate(juneau_root, step_num):
    """
    Run ~/Project Work/scripts/todo-status-audit.py --project juneau against this repo's
    TODO tracker (~/Project Work/work/juneau/) and block the push if it flags any plan
    file as inconsistent — a stale/misplaced status header, or a declared `Counts:` claim
    that no longer re-derives from committed (HEAD) content.

    This is a pure local check (no network, no external
    service): it re-derives every declared count via `git cat-file --batch` against
    the CURRENT HEAD, so it reflects exactly what's about to be pushed rather than a
    ratchet against a prior CI-analyzed commit.

    The audit script and the tracker it scans both live outside this repo (consolidated
    2026-08-30 into ~/Project Work/scripts/, parameterized by --project instead of one
    copy per repo) — so the script path and the scanned directory are both passed
    explicitly here rather than relying on `cwd=juneau_root` to make them resolve.

    Args:
        juneau_root: Repository root (cwd for the subprocess).
        step_num: The current step number (for output formatting).

    Returns:
        One of the status strings:
          "pass"  — no plan file was flagged (proceed).
          "fail"  — at least one plan file was flagged (abort the push).
          "error" — could not run the gate (e.g. the tracker directory doesn't
                    exist, or the script raised unexpectedly); treated as a
                    blocking failure by the caller.
    """
    say(f"\n📋 Step {step_num}: Running tracker audit gate (~/Project Work/scripts/todo-status-audit.py --project juneau)...")

    audit_script = Path.home() / "Project Work" / "scripts" / "todo-status-audit.py"
    todo_dir = Path.home() / "Project Work" / "todos" / "juneau"
    # Exit-code contract (see todo-status-audit.py): 0 clean, 1 flagged, 2 hard error
    # (e.g. missing tracker directory), anything else treated as an unexpected error.
    return toolkit("run").gate(
        [sys.executable, str(audit_script), "--project", "juneau", "--dir", str(todo_dir)],
        title="Tracker audit", id="tracker", label="Tracker", cwd=juneau_root, codes={0: "pass", 1: "fail"},
    ).status


def maybe_run_tracker_audit_gate(args, juneau_root, step_num):
    """
    Run the tracker-audit gate ONLY when --tracker-audit was passed; otherwise a pure,
    zero-side-effect no-op.

    Extracted as its own function (rather than inlining `if args.tracker_audit: ...`
    directly in main()) so the off path is
    unit-testable in isolation, without exercising the rest of main()'s
    build/test/commit/push flow: a test can assert this returns None and invokes
    run_tracker_audit_gate zero times when args.tracker_audit is False — the
    strongest available proof that the gate cannot affect push behavior, including
    runtime, when it's off.

    Returns:
        None if the gate is off (nothing ran). Otherwise run_tracker_audit_gate()'s
        status string ("pass" / "fail" / "error").
    """
    if not args.tracker_audit:
        return None
    return run_tracker_audit_gate(juneau_root, step_num)


# Identity guard for pushes to the ASF repo.
REQUIRED_GIT_EMAIL = "jamesbognar@apache.org"
PUSH_TIMINGS_SCRIPT = "push-timings.py"


def resolve_commit_message(cli_message):
    """Use the CLI-supplied message, or prompt for one; abort if still empty."""
    if cli_message:
        return cli_message

    try:
        message = toolkit("prompt").text("Commit message: ", default="")
    except KeyboardInterrupt:
        message = None
    if message is None:
        print("\n❌ Aborted: no commit message provided.")
        sys.exit(1)

    if not message:
        print("❌ Aborted: commit message cannot be empty.")
        sys.exit(1)

    return message


def get_staged_paths(repo_dir):
    """
    List paths currently staged in the index.

    This is the sole definition of "what push.py is about to commit": a staged path is the
    operator's record that they reviewed it and it's good (see commit_and_push()'s docstring),
    so this script commits the index exactly as it finds it rather than deciding what belongs
    in the commit itself.

    Returns:
        list[str]: staged paths (possibly empty).

    Raises:
        GitError: if the check itself can't run (or the directory isn't a repository). Deliberately not
        caught here -- unlike the ahead/behind upstream check (a network operation that can
        legitimately fail), an error running `git diff --cached` almost always means something
        is fundamentally wrong with the repo, and this check exists specifically to protect an
        invariant, so the caller should fail closed (abort) rather than silently proceed.
    """
    return toolkit("git").staged_paths(repo_dir)


def check_unreviewed_changes(repo_dir):
    """
    List paths that have NOT been staged: tracked files with unstaged modifications/deletions,
    plus untracked files that are not gitignored.

    Staging is how this script knows something has been reviewed (see commit_and_push()'s
    docstring); this is the other half of that invariant. Its presence alongside staged content
    means the operator's review pass isn't finished, so nothing should be committed or pushed
    yet -- not even the already-staged part -- until the tree is fully resolved one way or
    another (staged, committed separately, stashed, or discarded).

    Gitignored untracked files are deliberately excluded (via `git ls-files --exclude-standard`):
    build output and similar noise was never going to be staged or reviewed, and flagging it
    would make this refusal fire on essentially every real run.

    Returns:
        list[str]: unreviewed paths (possibly empty).

    Raises:
        GitError: see get_staged_paths() -- same fail-closed reasoning applies here.
    """
    git = toolkit("git")
    return [*git.unstaged_paths(repo_dir), *git.untracked_paths(repo_dir)]


def report_unreviewed(unreviewed_paths, label, outcome, lead="ERROR"):
    """
    Print the unreviewed-changes refusal: the paths, why they matter, `outcome` (what was and wasn't done) and the
    stash hint.  Shared by the pre-flight and by commit_and_push()'s late check so the two read alike.
    """
    say(f"\n❌ {lead}: The working tree{label} has unreviewed changes -- staging is how "
        "this script knows something has been reviewed, and these paths are not staged:", "error")
    for path in unreviewed_paths:
        say(f"   {path}", "error")
    say("   Why: everything this pushes should be something you've read, not just", "error")
    say("   something that happened to be in the tree.", "error")
    say(f"\n   {outcome} Stage each path above if you've reviewed", "error")
    say("   it, or set it aside for this run and restore it after:", "error")
    quoted_paths = " ".join(shlex.quote(path) for path in unreviewed_paths)
    say(f"     git stash push -- {quoted_paths}", "error")
    say("     git stash pop", "error")


WORKFLOWS_DIR = Path(".github") / "workflows"


def workflow_yaml_problems(repo_dir):
    """
    Parse every .github/workflows/*.yml and *.yaml under repo_dir (the working tree, which the unreviewed-changes
    refusal guarantees equals the index) and return one `<path>:<line>:<col>: <problem>` line per file that is not
    valid YAML.  GitHub rejects such a workflow outright (commit 650edf477e shipped an unquoted `run:` with a `: `
    in it), and only after the push.  A repo with no workflow files passes without needing PyYAML.

    Raises:
        ImportError: workflow files exist but PyYAML is not importable.  Fails closed -- a silent skip would
            recreate the hole this guards.
    """
    files = sorted([*(repo_dir / WORKFLOWS_DIR).glob("*.yml"), *(repo_dir / WORKFLOWS_DIR).glob("*.yaml")])
    if not files:
        return []
    import yaml  # lazy: the rest of this script is stdlib-only
    problems = []
    for path in files:
        rel = path.relative_to(repo_dir).as_posix()
        try:
            yaml.safe_load(path.read_text(encoding="utf-8"))
        except yaml.YAMLError as e:
            mark = getattr(e, "problem_mark", None)
            where = f"{rel}:{mark.line + 1}:{mark.column + 1}" if mark else rel
            detail = " ".join(part for part in (getattr(e, "context", None), getattr(e, "problem", None) or str(e))
                              if part)
            problems.append(f"{where}: {detail}")
    return problems


def report_workflow_problems(problems, label, outcome, lead="ERROR"):
    """Print the invalid-workflow refusal: the `file:line:col: problem` lines and `outcome`."""
    say(f"\n❌ {lead}: A GitHub workflow file{label} is not valid YAML; GitHub would reject it:", "error")
    for problem in problems:
        say(f"   {problem}", "error")
    say(f"\n   {outcome} Fix the YAML (a plain scalar containing ': ' needs quoting), then stage the fix.", "error")


PYYAML_HINT = "PyYAML is required to validate .github/workflows (pip install pyyaml, or run via `uv run --with pyyaml`)."


def workflow_yaml_check(repo_dir, outcome):
    """The Prechecks row's `workflows` check: fails on invalid workflow YAML, and (closed) when PyYAML is missing."""
    checks = toolkit("checks")

    def fn():
        try:
            problems = workflow_yaml_problems(repo_dir)
        except ImportError:
            return checks.Verdict("fail", "PyYAML is not installed", (PYYAML_HINT, outcome))
        if not problems:
            return checks.PASS
        count = len(problems)
        return checks.Verdict("fail", f"{count} workflow file{'s' if count != 1 else ''} not valid YAML",
                              (*problems, outcome))
    return checks.Check("workflows", fn)


def packaging_tools_check(outcome):
    """
    The Prechecks row's `packaging tools` check: fails when a tool in _juneau.PACKAGING_TOOLS (the list test.py --full
    makes juneau-terminal's packaging tests require) is not on PATH, naming each missing tool and how to install it.
    Without it the push dies at Java Tests, minutes in, on the first packaging test that needs the tool.
    """
    checks = toolkit("checks")

    def fn():
        missing = {tool: hint for tool, hint in _juneau.PACKAGING_TOOLS.items() if shutil.which(tool) is None}
        if not missing:
            return checks.PASS
        return checks.Verdict("fail", f"not on PATH: {', '.join(missing)}",
                              (*(f"{tool}: {hint}" for tool, hint in missing.items()), outcome))
    return checks.Check("packaging tools", fn)


UV_CACHE_PYTHON = "3.10"
UV_CACHE_TIMEOUT = 300


def _uv_cache_warm(online):
    """
    Create a throwaway venv on UV_CACHE_PYTHON and install pytest into it, offline unless `online`.  Returns True
    when both steps succeed.  The temp dir is always removed.
    """
    flags = [] if online else ["--offline"]
    tmp = tempfile.mkdtemp(prefix="juneau-uv-cache-")
    try:
        venv = os.path.join(tmp, "v")
        run = lambda cmd, env=None: subprocess.run(cmd, check=False, capture_output=True, timeout=UV_CACHE_TIMEOUT,
                                                    env=env).returncode == 0
        return (run(["uv", "venv", "-q", *flags, "-p", UV_CACHE_PYTHON, venv])
                and run(["uv", "pip", "install", "-q", *flags, "pytest"], env={**os.environ, "VIRTUAL_ENV": venv}))
    except (OSError, subprocess.SubprocessError):
        return False
    finally:
        shutil.rmtree(tmp, ignore_errors=True)


def uv_cache_check():
    """
    The Prechecks row's `uv cache` check: primes uv's cache with the Python and pytest that juneau-terminal's
    offline packaging tests install (`uv venv --offline`, `uv pip install --offline pytest`), so they pass offline.
    Tries offline first (fast when the cache is warm) and goes online only when that fails.  Never fails the push:
    when priming fails it warns and lets the tests report their own failure.  Skipped when uv is not on PATH (the
    `packaging tools` check reports that).
    """
    checks = toolkit("checks")

    def fn():
        if shutil.which("uv") is None or _uv_cache_warm(online=False) or _uv_cache_warm(online=True):
            return checks.PASS
        return checks.Verdict("warn", f"could not prime uv cache (Python {UV_CACHE_PYTHON}, pytest)",
                              "The offline packaging tests may fail; run `uv venv -p 3.10 /tmp/v` and "
                              "`VIRTUAL_ENV=/tmp/v uv pip install pytest` while online.")
    return checks.Check("uv cache", fn)


def prechecks(juneau_root, *, dry_run=False, skip_tests=False):
    """
    The Prechecks row's checks, which refuse before any build or test gate a push that commit_and_push() would
    only refuse at the end: git's user.email isn't the ASF committer identity, the tree has unreviewed changes, the
    branch is behind its upstream (no upstream configured passes; a failed fetch or git error fails closed), or a
    .github/workflows file is not valid YAML (or PyYAML is missing), or (unless skip_tests, since no test.py --full
    runs) a packaging tool test.py --full needs is not on PATH.  The late checks stay (upstream can move during the long build); these only save the wait.
    """
    checks = toolkit("checks")
    outcome = "Nothing would be built, committed or pushed." if dry_run else "Nothing was built, committed or pushed."
    rows = [checks.identity(juneau_root, required=REQUIRED_GIT_EMAIL),
            checks.unreviewed(juneau_root, outcome=outcome),
            checks.upstream(juneau_root),
            workflow_yaml_check(juneau_root, outcome)]
    if not skip_tests:
        rows.append(packaging_tools_check(outcome))
        rows.append(uv_cache_check())
    return rows


def docs_pending(docs_root):
    """Why juneau-docs wants its own push (staged changes and/or unpushed commits), or None when it is idle, absent
    or can't be read.  Informational only: a git error counts as idle."""
    if not docs_root.exists():
        return None
    git = toolkit("git")
    try:
        staged = len(git.staged_paths(docs_root))
        ahead, _, _ = git.ahead_behind(docs_root, fetch=False)
    except git.GitError:
        return None
    parts = []
    if staged:
        parts.append(f"{staged} staged path{'s' if staged != 1 else ''}")
    if ahead:
        parts.append(f"{ahead} unpushed commit{'s' if ahead != 1 else ''}")
    return " and ".join(parts) or None


def say_docs_hint(juneau_root):
    """Print the hint to push juneau-docs when it has staged changes or unpushed commits."""
    pending = docs_pending(juneau_root.parent / "juneau-docs")
    if pending:
        say(f"\nℹ juneau-docs has {pending}: run `push juneau-docs` to gate, push and stage it.")


COVERAGE_TIMEOUT_SECONDS = 120
COVERAGE_NO_DATA = "coverage: no data"


def no_data_line(reason):
    """The no-data coverage line, with the reason and (where there is one) the fix in parentheses."""
    return f"{COVERAGE_NO_DATA} ({reason})"


def short_reason(text, limit=100):
    """One line of at most `limit` characters from an error message."""
    text = " ".join(str(text).split())
    return text if len(text) <= limit else text[:limit - 3] + "..."


def parse_coverage_total(text):
    """The (branch %, instruction %) strings from the TOTAL row of `coverage.py --by-module` output, or None."""
    for line in text.splitlines():
        parts = line.split()
        if len(parts) >= 7 and parts[0] == "TOTAL":
            return parts[2], parts[4]
    return None


def coverage_age_text(seconds):
    """How old the data is, in whole hours (days from 48 hours on); "under 1 hour" below an hour."""
    hours = max(0, int(seconds // 3600))
    if hours < 1:
        return "under 1 hour old"
    if hours >= 48:
        return f"{hours // 24} days old"
    return f"{hours} hour{'s' if hours != 1 else ''} old"


def format_coverage_line(total, newest_mtime, now):
    """The final coverage line from the (branch %, instruction %) pair, the newest jacoco.exec mtime and the clock."""
    when = datetime.fromtimestamp(newest_mtime).strftime("%Y-%m-%d %H:%M")
    return (f"📊 coverage: branch {total[0]}, instruction {total[1]} (data from {when}, "
            f"{coverage_age_text(now - newest_mtime)}; last-known, push does not re-run the suite)")


def coverage_summary(script_dir, juneau_root, now=None):  # NOSONAR python:S3776 -- Cognitive complexity is acceptable for this parsing function
    """The last-known coverage line for the final summary.  Read-only: it runs `coverage.py --by-module` over the
    existing target/**/jacoco.exec files and never runs tests or a build.  Any problem (no data, the JaCoCo CLI jar
    missing from ~/.m2, a failure or a timeout) gives COVERAGE_NO_DATA plus the reason; this never raises."""
    try:
        script = Path(script_dir) / "coverage.py"
        spec = importlib.util.spec_from_file_location("_push_coverage", script)
        cov = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(cov)
        execfiles = cov.collect_jacoco_inputs()[0]
        if not execfiles:
            return no_data_line("no jacoco.exec files under target/; run the Java tests first")
        ver = cov.jacoco_version()
        jar = cov.maven_local_repo() / "org" / "jacoco" / "org.jacoco.cli" / ver / f"org.jacoco.cli-{ver}-nodeps.jar"
        if not jar.exists():
            # coverage.py would fetch it over the network
            return no_data_line(f"JaCoCo CLI {ver} jar missing from ~/.m2; "
                                "run: python3 scripts/coverage.py --by-module once to fetch it")
        result = subprocess.run([sys.executable, str(script), "--by-module"], cwd=juneau_root, capture_output=True,
                                text=True, timeout=COVERAGE_TIMEOUT_SECONDS)
        if result.returncode != 0:
            detail = short_reason((result.stderr or "").strip().splitlines()[-1]) if (result.stderr or "").strip() else ""
            return no_data_line(f"coverage.py failed: exit {result.returncode}" + (f", {detail}" if detail else ""))
        total = parse_coverage_total(result.stdout)
        if total is None:
            return no_data_line("coverage.py failed: no TOTAL row in its output")
        newest = max(p.stat().st_mtime for p in execfiles)
        return format_coverage_line(total, newest, time.time() if now is None else now)
    except subprocess.TimeoutExpired:
        return no_data_line(f"coverage.py failed: timed out after {COVERAGE_TIMEOUT_SECONDS}s")
    except BaseException as e:    # noqa: BLE001 -- never fail the push; SystemExit comes from coverage.py's die()
        if isinstance(e, KeyboardInterrupt):
            raise
        if isinstance(e, SystemExit):
            return no_data_line(f"coverage.py failed: exited with status {e.code}")
        return no_data_line(f"coverage.py failed: {type(e).__name__}: {short_reason(e)}")


def say_coverage(script_dir, juneau_root):
    """Print the last-known coverage line (or the no-data line).  Under a console view it also becomes the Coverage
    row's summary, with the same text less the plain line's leading emoji, so the dashboard shows it too."""
    line = coverage_summary(script_dir, juneau_root)
    say(f"\n{line}")
    if console_active():
        with _juneau.load()[0].row("coverage", "Coverage", label="Coverage") as row:
            row.summary = line.removeprefix("📊 ")


def current_branch(repo_dir):
    """The current branch name; "HEAD" on a detached HEAD (as `git rev-parse --abbrev-ref HEAD` prints), else
    "unknown"."""
    git = toolkit("git")
    return git.current_branch(repo_dir) or ("HEAD" if git.short_head(repo_dir) else "unknown")


def run_test_script(cmd, cwd, run, env=None):
    """
    Run test.py with env (None inherits ours).  With markers on it runs through proc.run_group in its own session,
    so a signal aimed at this script's group does not reach it unannounced; on cancellation it is sent SIGTERM
    itself (its handler stops Maven and ends the step cleanly) and, if it ignores that for 30 seconds, its whole
    group is killed.  Either way the caller gets a CompletedProcess whose returncode is test.py's exit code.
    """
    if not run.enabled():
        return subprocess.run(cmd, cwd=cwd, check=False, env=env)
    result = toolkit("proc").run_group(cmd, cwd=cwd, env=env)
    return subprocess.CompletedProcess(cmd, result.code)


def load_timings_module(script_dir):
    """push-timings.py as a module (its name has a hyphen, so it can't be imported by name)."""
    spec = importlib.util.spec_from_file_location("push_timings", script_dir / PUSH_TIMINGS_SCRIPT)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


def run_timing_report(script_dir, juneau_root):
    """
    The Timing row, from test.py's run-history store for juneau_root: slower entries as warn notes and faster ones
    as info, the full table in test-timings.txt beside the store.  The report is advisory, so a failure shows on
    the row and never stops the push.
    """
    run = _juneau.load()[0]
    with run.row("timing", "Timing", label="Timing") as row:
        try:
            timings = load_timings_module(script_dir)
            if timings.history_off():
                row.summary = "run history is off (JUNEAU_TERMINAL_HISTORY=0)"
                return
            records = timings.load_history(repo=juneau_root)
            report = timings.report_path(repo=juneau_root)
            _, reason = timings.latest_run(records)
            if reason:
                row.summary = reason
                return
            entries = timings.analyse(records)
            timings.write_report(entries, report)
        except Exception as e:
            row.summary = f"⚠ report failed: {e}"
            return
        for entry in entries:
            if entry["flag"] is not None:
                run.note("warn" if entry["flag"] == "slower" else "info", entry["line"], step="timing")
        row.summary = f"{timings.counts(entries)} → {report}"


def _collect_surefire_stats(juneau_root: Path):
    """Aggregate tests/failures/errors/skipped from all Surefire XML files under juneau-integration-tests."""
    reports = juneau_root / "juneau-integration-tests" / "target" / "surefire-reports"
    totals = {"tests": 0, "failures": 0, "errors": 0, "skipped": 0}
    found = False
    for xml_path in sorted(reports.rglob("TEST-*.xml")):
        try:
            root = ET.parse(xml_path).getroot()
            for key in totals:
                totals[key] += int(root.attrib.get(key, 0))
            found = True
        except Exception:
            pass
    return (totals["tests"], totals["failures"], totals["errors"], totals["skipped"]) if found else None


def _append_test_run_history(juneau_root: Path, wall_sec: int) -> None:
    """Append one row to juneau-integration-tests/test-run-history.tsv; creates with header if absent. Never raises."""
    try:
        tsv_path = juneau_root / "juneau-integration-tests" / "test-run-history.tsv"
        header = "timestamp\tgit_sha\tbranch\ttests_run\tfailures\terrors\tskipped\twall_sec"
        need_header = not tsv_path.exists() or tsv_path.stat().st_size == 0

        ts = datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")

        try:
            sha = subprocess.check_output(
                ["git", "rev-parse", "HEAD"], cwd=juneau_root, text=True, stderr=subprocess.DEVNULL
            ).strip()[:12]
        except Exception:
            sha = "?"

        branch = current_branch(juneau_root)

        stats = _collect_surefire_stats(juneau_root)
        if stats is not None:
            tests_run, failures, errors, skipped = stats
        else:
            tests_run = failures = errors = skipped = "?"

        row = "\t".join(str(v) for v in [ts, sha, branch, tests_run, failures, errors, skipped, wall_sec])

        with tsv_path.open("a", encoding="utf-8") as f:
            if need_header:
                f.write(header + "\n")
            f.write(row + "\n")

        say(f"📊 Test metrics appended → juneau-integration-tests/test-run-history.tsv ({tests_run} tests, {wall_sec}s)")
    except Exception as exc:
        say(f"⚠ Warning: Could not append test metrics: {exc}", "warn")


def build_test_command(test_script, args):
    """The test.py invocation for the test step; forwards --js-tests/--no-js-tests (auto-detect lives in test.py).
    test.py records its own timings in the run-history store, which push-timings.py reads."""
    cmd = [sys.executable, str(test_script), "--full"]
    if getattr(args, "js_tests", False):
        cmd.append("--js-tests")
    if getattr(args, "no_js_tests", False):
        cmd.append("--no-js-tests")
    if getattr(args, "warn_traces", False):
        cmd.append("--warn-traces")
    return cmd


TAGGED_LINE = re.compile(r"\((\d+) container tests tagged\)")
BOM_LINE = re.compile(r"enumerates all (\d+) consumer-facing modules")


def tags_summary(text):
    """The Tags row, `<n> container tests tagged`, from check-container-tags.py's output; None if not recognised."""
    found = TAGGED_LINE.search(text or "")
    return f"{found.group(1)} container tests tagged" if found else None


def bom_summary(text):
    """The BOM row, `<n> modules in juneau-bom`, from check-bom-completeness.py's output; None if not recognised."""
    found = BOM_LINE.search(text or "")
    return f"{found.group(1)} modules in juneau-bom" if found else None


JAVADOC_HTML_LINE = re.compile(r"javadoc html check: (clean|\d+ diagnostics)")
JAVADOC_HTML_SKIPPED = re.compile(r"^javadoc html check: skipped (.+)$", re.MULTILINE)


def javadoc_html_summary(text):
    """The Javadoc HTML row, `clean` or `<n> diagnostics` (plus a warning when a group was skipped), from check-javadoc-html.py's output; None if not recognised."""
    found = JAVADOC_HTML_LINE.search(text or "")
    if not found:
        return None
    skipped = JAVADOC_HTML_SKIPPED.search(text)
    return found.group(1) + (f" (warning: {skipped.group(1)} skipped)" if skipped else "")


def javadoc_html_command(script):
    """check-javadoc-html.py's command line, pointing it at $JAVA_HOME or else ~/jdk/default when that exists."""
    cmd = [sys.executable, str(script)]
    java_home = os.environ.get("JAVA_HOME") or str(Path.home() / "jdk" / "default")
    if (Path(java_home) / "bin" / "javadoc").exists():
        cmd += ["--java-home", java_home]
    return cmd


COMMIT_LINE = re.compile(r"^\[.+? ([0-9a-f]{7,40})\] (.*)$", re.MULTILINE)
FILES_CHANGED = re.compile(r"^ (\d+) files? changed", re.MULTILINE)
COMMIT_SUBJECT_WIDTH = 60


def commit_summary(text):
    """The Commit row, `<hash>  "<subject>"  (<n> files)`, from git commit's output; None if it isn't recognised."""
    text = (text or "").replace("\r\n", "\n")   # tty=True output has PTY line endings
    head = COMMIT_LINE.search(text)
    if head is None:
        return None
    sha, subject = head.groups()
    if len(subject) > COMMIT_SUBJECT_WIDTH:
        subject = subject[:COMMIT_SUBJECT_WIDTH - 1] + "…"
    files = FILES_CHANGED.search(text)
    count = ""
    if files:
        plural = "" if files.group(1) == "1" else "s"
        count = f"  ({files.group(1)} file{plural})"
    return f'{sha}  "{subject}"{count}'


def upstream_name(repo_dir):
    """The branch's upstream (`origin/master`), or "" when there is none."""
    result = subprocess.run(["git", "rev-parse", "--abbrev-ref", "--symbolic-full-name", "@{upstream}"],
                            cwd=repo_dir, capture_output=True, text=True, check=False)
    return result.stdout.strip() if result.returncode == 0 else ""


def check_upstream_state(git, repo_dir, git_cmd, label):
    """The upstream verdict for the branch, or None (after printing why) when it must not be pushed."""
    upstream = git.upstream_verdict(repo_dir, git_cmd=git_cmd)
    if upstream.status == "error":
        # Fails closed like the Prechecks: a branch nobody could compare with its upstream is not pushed.
        say(f"\n❌ ERROR: {upstream.reason}{label}. Nothing was committed or pushed.", "error")
        say(f"   Re-run the push once `{git_cmd} fetch` works.", "error")
        return None
    if not upstream.ok:
        say(f"\n❌ ERROR: Local branch{label} is {upstream.reason}. Nothing was committed or pushed.", "error")
        for line in upstream.hint:
            say(f"   {line}", "error")
        return None
    return upstream


def commit_index(repo_dir, message, step_num, label, step_prefix, row_labels):
    """Commits the index as-is (no `git add`); False when the commit failed."""
    say(f"\n📝 Step {step_num}: Committing changes to Git{label}...")
    if not run_command(
        ["git", "commit", "-m", message],
        f"  Creating commit{label}...",
        repo_dir,
        step_id=f"{step_prefix}commit", title=f"Commit{label}", label=row_labels[0],
        capture=True, tty=True, summarize=commit_summary, watchdog=WATCHDOG_SECONDS,
    ):
        aborted(f"\n❌ git commit failed{label} -- aborting.")
        return False
    say(f"✅ Step {step_num}: Git commit completed{label}.")
    return True


def push_to_upstream(git, repo_dir, step_num, label, step_prefix, row_labels):
    """Pushes to the tracked upstream (never a guessed remote); False when it could not be pushed."""
    try:
        push_cmd = git.push_command(repo_dir)
    except git.GitError as e:
        say(f"\n❌ ERROR: Could not work out where to push{label}: {e}", "error")
        say(f"⚠ Local commits exist but were not pushed{label}.", "warn")
        return False
    upstream = upstream_name(repo_dir) if console_active() else ""
    if not run_command(
        push_cmd,
        f"🚀 Step {step_num}: Pushing changes to remote repository{label}...",
        repo_dir,
        step_id=f"{step_prefix}push", title=f"Push{label}", label=row_labels[1],
        tty=True, summarize=lambda _text: f"{upstream} ✓" if upstream else None, watchdog=WATCHDOG_SECONDS,
    ):
        aborted(f"\n❌ git push failed{label}.")
        say(f"⚠ Local commits exist but were not pushed{label}.", "warn")
        return False
    say(f"✅ Step {step_num}: Changes pushed to remote{label}.")
    return True


#: The branch names PR mode numbers itself: exactly `jb` and digits (jb12-foo is somebody else's branch).
JB_BRANCH = re.compile(r"^jb(\d+)$")

#: The branch PR mode starts from and opens its pull request against.
BASE_BRANCH = "master"


class PrModeError(Exception):
    """PR mode cannot start (or finish picking a branch); the message says why and what to do."""


def _git_lines(repo_dir, *argv):
    """The output lines of `git <argv>`; PrModeError when git fails (fails closed, as the prechecks do)."""
    result = subprocess.run(["git", *argv], cwd=repo_dir, capture_output=True, text=True, check=False)
    if result.returncode != 0:
        detail = (result.stderr or result.stdout or "").strip() or f"exit {result.returncode}"
        raise PrModeError(f"`git {' '.join(argv)}` failed: {detail}")
    return result.stdout.splitlines()


def _heads(repo_dir, pattern):
    """(local branch names, origin branch names) matching the glob pattern."""
    local = [line.strip() for line in _git_lines(repo_dir, "branch", "--list", pattern, "--format=%(refname:short)")]
    remote = []
    for line in _git_lines(repo_dir, "ls-remote", "--heads", "origin", pattern):
        ref = line.split("\t")[-1].strip()
        remote.append(ref[len("refs/heads/"):] if ref.startswith("refs/heads/") else ref)
    return [name for name in local if name], remote


def next_branch_name(repo_dir):
    """`jb<N>` with N one past the highest `jb<digits>` branch, locally or on origin (1 when there is none)."""
    local, remote = _heads(repo_dir, "jb*")
    numbers = [int(m.group(1)) for m in (JB_BRANCH.match(name) for name in local + remote) if m]
    return f"jb{max(numbers, default=0) + 1}"


def branch_exists(repo_dir, name):
    """True when a branch of that name exists locally or on origin."""
    local, remote = _heads(repo_dir, name)
    return name in local or name in remote


def check_branch_name(repo_dir, name):
    """PrModeError unless `name` is a valid branch name."""
    result = subprocess.run(["git", "check-ref-format", "--branch", name], cwd=repo_dir,
                            capture_output=True, text=True, check=False)
    if result.returncode != 0:
        raise PrModeError(f"--branch {name!r} is not a valid branch name.")


def gh_problem(continuing=False):
    """Why `gh` cannot be used (not installed, or not logged in), or None when it can.  The remedy it names depends on
    the run: --no-pr skips `gh` when opening a PR from master, but a run that continues a PR needs `gh` to find it."""
    remedy = f"or switch to {BASE_BRANCH} and use --direct" if continuing else "or use --no-pr or --direct"
    if shutil.which("gh") is None:
        return f"the GitHub CLI (`gh`) is not on PATH. Install it (https://cli.github.com), {remedy}."
    result = subprocess.run(["gh", "auth", "status"], capture_output=True, text=True, check=False)
    if result.returncode != 0:
        return f"the GitHub CLI is not logged in (`gh auth status` failed). Run `gh auth login`, {remedy}."
    return None


def split_message(message):
    """(PR title, PR body): the first line of the commit message, and the rest -- or the title again when no rest."""
    lines = message.strip().splitlines()
    title = lines[0].strip() if lines else ""
    body = "\n".join(lines[1:]).strip()
    return title, body or title


def push_branch_command(branch):
    """The explicit-refspec push of the PR branch (never a bare push, never master)."""
    return ["git", "push", "origin", f"{branch}:{branch}"]


def pr_create_command(branch, title, body):
    """`gh pr create` argv; title and body are separate items (no shell involved)."""
    return ["gh", "pr", "create", "--base", BASE_BRANCH, "--head", branch, "--title", title, "--body", body]


def compare_url(remote_url, branch):
    """The GitHub compare URL for the branch, from origin's URL; "" when it is not a GitHub URL."""
    m = re.match(r"^(?:git@github\.com:|https://github\.com/|ssh://git@github\.com/)(.+?)(?:\.git)?/?$", remote_url.strip())
    return f"https://github.com/{m.group(1)}/compare/{BASE_BRANCH}...{branch}?expand=1" if m else ""


def pr_mode_problem(repo_dir, args, current):
    """Why PR mode must refuse before changing anything (a message), or None.  Sets args.pr_branch when it is fine.
    Called only for runs that commit and push without --direct.  On a jb<N> branch with an open pull request it
    continues that pull request instead (sets args.pr_continue to its URL)."""
    if JB_BRANCH.match(current):
        return continue_pr_problem(repo_dir, args, current)
    if current != BASE_BRANCH:
        where = "a detached HEAD" if current == "HEAD" else f"branch {current}"
        return (f"PR mode starts from {BASE_BRANCH}, or from a jb<N> branch with an open pull request, but this is "
                f"{where}. Switch to {BASE_BRANCH}, or use --direct to commit and push this branch to its upstream.")
    if not args.no_pr:
        problem = gh_problem()
        if problem:
            return f"cannot open a pull request: {problem}"
    try:
        if args.branch:
            check_branch_name(repo_dir, args.branch)
            if branch_exists(repo_dir, args.branch):
                return f"branch {args.branch} already exists locally or on origin. Pick another --branch name."
            args.pr_branch = args.branch
        else:
            args.pr_branch = next_branch_name(repo_dir)
    except PrModeError as e:
        return str(e)
    return None


def open_pull_requests(repo_dir, branch):
    """The open pull requests whose head is `branch`, as [{"number": n, "url": u}, ...]; PrModeError when `gh`
    fails or prints something else (fails closed: an unknown PR state is not guessed)."""
    result = subprocess.run(["gh", "pr", "list", "--head", branch, "--state", "open", "--json", "number,url"],
                            cwd=repo_dir, capture_output=True, text=True, check=False)
    if result.returncode != 0:
        detail = (result.stderr or result.stdout or "").strip() or f"exit {result.returncode}"
        raise PrModeError(f"`gh pr list --head {branch}` failed: {detail}")
    try:
        found = json.loads(result.stdout or "[]")
    except ValueError as e:
        raise PrModeError(f"`gh pr list --head {branch}` printed something that is not JSON: {e}") from e
    return [pr for pr in found if isinstance(pr, dict) and pr.get("url")]


def continue_pr_problem(repo_dir, args, current):
    """Why a run on the jb<N> branch `current` cannot continue its pull request (a message), or None.  Sets
    args.pr_branch and args.pr_continue (the PR's URL) when it can."""
    if args.branch:
        return (f"--branch names a new branch, but this run continues the pull request of {current}. "
                f"Switch to {BASE_BRANCH} to open a new one.")
    problem = gh_problem(continuing=True)
    if problem:
        return f"cannot look up the pull request of {current}: {problem}"
    try:
        found = open_pull_requests(repo_dir, current)
    except PrModeError as e:
        return str(e)
    if not found:
        return (f"branch {current} has no open pull request, so there is nothing to continue. Switch to {BASE_BRANCH} "
                "to open a new one, or use --direct to commit and push this branch to its upstream.")
    args.pr_branch = current
    args.pr_continue = found[0]["url"]
    return None


def behind_base_warning(repo_dir):
    """A warning when origin/master has commits the current branch lacks (a stale PR branch), else None.  Best
    effort: a failed fetch or git call gives None, because the upstream checks already fail closed."""
    git = ["git", "-C", str(repo_dir)]
    fetched = subprocess.run([*git, "fetch", "--quiet", "origin", BASE_BRANCH], capture_output=True, text=True,
                             check=False)
    if fetched.returncode != 0:
        return None
    counted = subprocess.run([*git, "rev-list", "--count", f"HEAD..origin/{BASE_BRANCH}"], capture_output=True,
                             text=True, check=False)
    behind = counted.stdout.strip()
    if counted.returncode != 0 or not behind.isdigit() or int(behind) == 0:
        return None
    return (f"this branch is {behind} commit(s) behind origin/{BASE_BRANCH}. The push still goes ahead; "
            f"merge or rebase {BASE_BRANCH} into it by hand when the pull request needs it.")


def ensure_free_branch(repo_dir, args):
    """Just before the branch is created (the gates take a long time): an automatically numbered name that was taken
    meanwhile is renumbered; a --branch name that was taken is a refusal.  PrModeError when it cannot be settled."""
    if getattr(args, "pr_continue", None) or not branch_exists(repo_dir, args.pr_branch):
        return
    if args.branch:
        raise PrModeError(f"branch {args.pr_branch} now exists locally or on origin. Nothing was changed.")
    args.pr_branch = next_branch_name(repo_dir)


def recovery_lines(branch, title, body, progress, no_pr):
    """The by-hand finish after a failure: which branch holds the work and the exact commands that remain."""
    push = shlex.join(push_branch_command(branch))
    pr = shlex.join(pr_create_command(branch, title, body))
    if "branch" not in progress:
        return ["No branch was created and nothing was committed; the staged work is untouched."]
    lines = []
    if "commit" not in progress:
        lines += [f"Branch {branch} exists and holds your staged (uncommitted) work.",
                  f"  git commit -m {shlex.quote(title)}"]
    else:
        lines.append(f"Branch {branch} holds the work (committed).")
    if "push" not in progress:
        lines.append(f"  {push}")
    if not no_pr:
        lines.append(f"  {pr}")
    lines.append(f"  git checkout {BASE_BRANCH}")
    return lines


def say_recovery(repo_dir, branch, title, body, progress, no_pr):
    """Print where the work is and how to finish; back to master only when the working tree is clean (never deletes
    or resets anything)."""
    if "commit" in progress:
        status = subprocess.run(["git", "status", "--porcelain"], cwd=repo_dir, capture_output=True, text=True,
                                check=False)
        if status.returncode == 0 and not status.stdout.strip() and current_branch(repo_dir) == branch:
            back = subprocess.run(["git", "checkout", BASE_BRANCH], cwd=repo_dir, capture_output=True, text=True,
                                  check=False)
            if back.returncode == 0:
                progress = [*progress, "back"]
    say(f"\n⚠ The work is on branch {branch}. To finish by hand:", "warn")
    lines = recovery_lines(branch, title, body, progress, no_pr)
    if "back" in progress:
        lines = [line for line in lines if line != f"  git checkout {BASE_BRANCH}"]
        lines.append(f"(local {BASE_BRANCH} is already back at its original commit)")
    for line in lines:
        say(f"   {line}", "warn")


def create_branch(repo_dir, branch, step_num):
    """`git checkout -b <branch> --no-track` (keeps the index and working tree); --no-track because a branch that
    tracked origin/master would push straight to master.  False when it failed."""
    return run_command(
        ["git", "checkout", "-b", branch, "--no-track"],
        f"🌿 Step {step_num}: Creating branch {branch}...",
        repo_dir, step_id="branch", title=f"Branch {branch}", label="Branch", capture=True,
        summarize=lambda _text: branch,
    )


def use_existing_branch(branch, step_num):
    """The Branch row of a run that continues a pull request: the branch is already checked out, so nothing runs."""
    say(f"\n🌿 Step {step_num}: Using existing branch {branch} (it has an open pull request).")
    with marked_step("branch", f"Branch {branch}", label="Use existing branch"):
        say(f"  Staying on {branch}; the commit and push go onto it.")


def push_branch(repo_dir, branch, step_num, label, step_prefix, row_labels):
    """Pushes the PR branch with an explicit refspec; False when it could not be pushed."""
    if not run_command(
        push_branch_command(branch),
        f"🚀 Step {step_num}: Pushing branch {branch} to origin{label}...",
        repo_dir,
        step_id=f"{step_prefix}push", title=f"Push{label}", label=row_labels[1],
        tty=True, summarize=lambda _text: f"origin/{branch} ✓", watchdog=WATCHDOG_SECONDS,
    ):
        aborted(f"\n❌ git push failed{label}.")
        return False
    say(f"✅ Step {step_num}: Branch pushed to origin{label}.")
    return True


def open_pull_request(repo_dir, branch, title, body, step_num):
    """Opens the PR with `gh pr create`; returns its URL, or None when it failed."""
    say(f"\n🔀 Step {step_num}: Opening pull request...")
    command = pr_create_command(branch, title, body)
    with marked_step("pr", "Open PR", label="Open PR") as step:  # NOSONAR python:S1192 -- the step label reads clearer inline than as a constant
        result = subprocess.run(command, cwd=repo_dir, capture_output=True, text=True, check=False)
        if result.returncode != 0:
            step.fail()
            say(f"❌ gh pr create failed: {(result.stderr or result.stdout).strip()}", "error")
            return None
        lines = result.stdout.strip().splitlines()
        return lines[-1].strip() if lines else ""


def finish_continued_pr(args):
    """After the branch is pushed onto its existing pull request: report it.  Opens nothing and stays on the branch."""
    with marked_step("pr", "Existing PR", label="Existing PR"):  # NOSONAR python:S1192 -- the step label reads clearer inline than as a constant
        say(f"✅ Branch {args.pr_branch} pushed; its pull request is updated: {args.pr_continue}")
    return 0


def finish_pr(repo_dir, args, step_num):
    """After the branch is pushed: open the PR (unless --no-pr) and return to master.  Returns the exit code.  A run
    that continues an existing pull request opens nothing and stays on its branch."""
    if getattr(args, "pr_continue", None):
        return finish_continued_pr(args)
    branch = args.pr_branch
    title, body = split_message(args.message)
    progress = ["branch", "commit", "push"]
    if args.no_pr:
        url = compare_url(toolkit("git").remote_url(repo_dir), branch)
        say(f"ℹ Branch {branch} pushed; no pull request opened (--no-pr)." + (f" Compare: {url}" if url else ""))
    else:
        url = open_pull_request(repo_dir, branch, title, body, step_num)
        if url is None:
            say_recovery(repo_dir, branch, title, body, progress, args.no_pr)
            return 1
        say(f"✅ Pull request opened: {url}")
        step_num += 1
    back = subprocess.run(["git", "checkout", BASE_BRANCH], cwd=repo_dir, capture_output=True, text=True, check=False)
    if back.returncode != 0:
        say(f"❌ Could not switch back to {BASE_BRANCH}: {(back.stderr or back.stdout).strip()}", "error")
        say(f"   The work is on branch {branch}. Run: git checkout {BASE_BRANCH}", "error")
        return 1
    say(f"✅ Back on {BASE_BRANCH}.")
    return 0


def commit_and_push(  # NOSONAR python:S3776 -- Cognitive complexity is acceptable for this utility function
    repo_dir,
    message,
    step_num,
    *,
    label="",
    git_cmd="git",
    pre_flight_hook=None,
    pre_commit_hook=None,
    step_prefix="",
    row_labels=("Commit", "Push"),
    branch=None,
    progress=None,
    existing_branch=False,
):
    """
    Commit whatever is already staged and push, treating "nothing staged" and "nothing to push"
    as two different things (the bug this replaces reported success without ever pushing).

    Nothing staged means there is nothing NEW to commit -- it does NOT mean there is nothing to
    push. A prior run could have committed successfully and then been interrupted (or failed)
    before the push step, leaving unpushed commits sitting on the branch; treating a clean index
    as "nothing to do" in that situation is a false success, since the caller would believe their
    work reached the remote when it did not. So an empty index here skips the COMMIT, not the
    push: if the branch is already ahead of its upstream, that gets pushed. Only a clean index
    with nothing already ahead (or no upstream to compare against) is truly a no-op, and that is
    reported with text that is never confusable with an actual push having happened.

    A staged path is the operator's record that they've reviewed it and it's good -- staging as
    they review, not as a mechanical step right before committing. So this function commits the
    index exactly as it finds it (no `git add .`, anywhere, ever): it does not decide what
    belongs in the commit, because the index already says. And it refuses outright -- commits
    and pushes NOTHING -- if the working tree has any unstaged modification or any untracked,
    non-gitignored file, since their presence means the review pass isn't finished, and this
    script has no way to tell "safe to commit around" apart from "someone forgot to stage it."
    That refusal applies even to a push-only run (nothing staged, only pushing prior commits):
    unreviewed content sitting in the tree at push time isn't safe to assume away, even though
    it isn't literally what's being pushed. This is deliberately strict with no override flag --
    even a flag that names the exact paths being overridden is still a way to push something
    nobody reviewed, which is the one thing this refusal exists to prevent. For genuinely partial
    work (some files reviewed and staged, others still mid-edit), the sanctioned way out is
    `git stash push -- <paths>` before running push.py and `git stash pop` after; the refusal
    message itself prints that command with the actual offending paths already filled in, so the
    recovery is discoverable at the moment of refusal rather than something the operator has to
    already know.

    The two hooks below let a caller's surrounding behavior (an identity gate, a pre-commit check)
    plug into ONE copy of the decision logic instead of re-implementing it.

    Args:
        repo_dir: Repository root.
        message: Commit message to use if a commit is made.
        step_num: The current step number (for output formatting).
        label: Optional text identifying which repo this is, appended to output messages (e.g.
            " (juneau-docs)") so a caller running this against more than one repo per invocation
            can tell them apart in the log. Empty by default.
        git_cmd: The git invocation shown in the behind-upstream hint. Callers operating outside
            the repo's own directory (e.g. main() running against the juneau-docs sibling while cwd
            is juneau) pass a `-C <path>`-qualified form.
        pre_flight_hook: Optional zero-arg callable invoked once it's established that there is
            something to commit and/or push (i.e. NOT the nothing_to_do case) and that the tree
            has nothing unreviewed in it, before any git state is mutated. Must return True to
            proceed or False to abort (and is responsible for printing its own error and playing
            the failure sound before returning False). Used for checks that must run before ANY
            push, including a push-only run with nothing new to commit. None (the default) means no
            such check is needed.
        pre_commit_hook: Optional zero-arg callable invoked only when there ARE staged changes to
            commit, immediately before `git commit`. Same True/False contract as pre_flight_hook.
            Used for checks that have nothing new to validate when nothing changed -- e.g. the
            juneau-docs Docusaurus smoke build, which only needs to run before a commit that
            actually contains new docs content. None (the default) means no such check is needed.

        branch: PR mode: create this branch (`git checkout -b <branch> --no-track`, keeping the index) before the
            commit and push it with an explicit refspec instead of pushing to the upstream.  Needs something staged.
        progress: PR mode: a list the steps that completed ("branch", "commit", "push") are appended to, so the
            caller can say where the work is after a failure.
        existing_branch: with `branch`: it is already checked out and has an open pull request, so no branch is
            created ("branch" is not added to progress), and unpushed commits with nothing staged are pushed to it.

    Returns:
        tuple: (status, step_num)
        - status: "ok" (proceed with the rest of the flow), "nothing_to_do" (nothing was
          committed or pushed -- caller should exit 0 immediately, matching the pre-existing
          no-op shortcut), or "error" (caller should exit 1 immediately).
        - step_num: the input step_num, advanced past whichever of the commit/push steps
          actually ran (unchanged for "nothing_to_do"/"error").
    """
    git = toolkit("git")
    if progress is None:
        progress = []
    say(f"\n🔍 Checking for upstream changes{label}...")
    upstream = check_upstream_state(git, repo_dir, git_cmd, label)
    if upstream is None:
        return ("error", step_num)
    commits_ahead = upstream.ahead

    try:
        has_staged = bool(get_staged_paths(repo_dir))
    except (subprocess.CalledProcessError, OSError, git.GitError) as e:
        say(f"\n❌ ERROR: Could not check the Git index{label}: {e}", "error")
        return ("error", step_num)

    # Nothing staged skips the commit, not the push -- see docstring above.
    if branch is not None and not existing_branch and not has_staged and commits_ahead:
        say(f"\n❌ ERROR: Nothing is staged, but {BASE_BRANCH} has {commits_ahead} unpushed commit(s){label}. "
            "PR mode opens a pull request from staged work only. Nothing was committed or pushed.", "error")
        say("   Push them with --direct, or move them to a branch by hand.", "error")
        return ("error", step_num)
    if not has_staged and not commits_ahead:
        say(f"\nℹ Nothing staged and no unpushed commits{label}.")
        say(f"🎉 Push{label} completed successfully (nothing to commit or push)!")
        return ("nothing_to_do", step_num)

    # There is something to commit and/or push -- refuse if any of it (or anything else in the
    # tree) hasn't been reviewed (staged) yet. See docstring above for why this applies even to
    # a push-only run.
    try:
        unreviewed_paths = check_unreviewed_changes(repo_dir)
    except (subprocess.CalledProcessError, OSError, git.GitError) as e:
        say(f"\n❌ ERROR: Could not check for unreviewed changes{label}: {e}", "error")
        return ("error", step_num)
    if unreviewed_paths:
        report_unreviewed(unreviewed_paths, label, "Nothing was committed or pushed.")
        return ("error", step_num)

    # A workflow edited during the long build is still caught; a push-only run can push a broken one too.
    try:
        workflow_problems = workflow_yaml_problems(repo_dir)
    except ImportError:
        say(f"\n❌ ERROR: {PYYAML_HINT} Nothing was committed or pushed.", "error")
        return ("error", step_num)
    if workflow_problems:
        report_workflow_problems(workflow_problems, label, "Nothing was committed or pushed.")
        return ("error", step_num)

    if pre_flight_hook is not None and not pre_flight_hook():
        return ("error", step_num)

    if has_staged:
        if pre_commit_hook is not None and not pre_commit_hook():
            return ("error", step_num)

        if existing_branch:
            use_existing_branch(branch, step_num)
            step_num += 1
        elif branch is not None:
            if not create_branch(repo_dir, branch, step_num):
                return ("error", step_num)
            progress.append("branch")
            step_num += 1

        # Step N: Commit the index as-is -- see docstring above for why there is no `git add .`.
        if not commit_index(repo_dir, message, step_num, label, step_prefix, row_labels):
            return ("error", step_num)
        progress.append("commit")
        step_num += 1
    else:
        say(f"\nℹ Nothing staged to commit{label} -- {commits_ahead} unpushed commit(s) "
            "already on this branch will be pushed now.")

    # Step N (or N+1): Push to remote -- to the tracked upstream (git.push_command), never a guessed remote.
    if branch is not None:
        if not push_branch(repo_dir, branch, step_num, label, step_prefix, row_labels):
            return ("error", step_num)
    elif not push_to_upstream(git, repo_dir, step_num, label, step_prefix, row_labels):
        return ("error", step_num)
    progress.append("push")
    step_num += 1

    return ("ok", step_num)


def main():
    """
    The push.  _main() parses the arguments and resolves the commit message, then opens the run session, which owns
    the run and done markers, the console, the summary line, the bell and the sound.  A Ctrl-C (or, with markers on, a
    SIGTERM) before the session opens exits 130 with "Cancelled." too.
    """
    run = _juneau.load()[0]
    previous_sigterm = None
    if run.enabled():
        # Unwind to the KeyboardInterrupt handler below; nothing is torn down inside the signal handler.
        def on_sigterm(signum, frame):
            raise KeyboardInterrupt
        previous_sigterm = signal.signal(signal.SIGTERM, on_sigterm)
    try:
        return _main()
    except KeyboardInterrupt:
        toolkit("run").say("\n❌ Cancelled.", "error")
        toolkit("notify").bell(silence_env=(PUSH_NO_SOUND_ENV,))
        return 130
    finally:
        if previous_sigterm is not None:
            signal.signal(signal.SIGTERM, previous_sigterm)


#: Each step's row label, for the labelled plan (a pending row until the step starts).  build, tests and js-tests
#: are test.py's rows; the others are this script's.
PLAN_LABELS = {
    "prechecks": "Prechecks", "tracker": "Tracker", "container-tags": "Tags",
    "bom": "BOM", "javadoc-html": "Javadoc HTML", "build": "Compile", "tests": "Java Tests", "perf": "Perf", "py-tests": "Python Tests",  # NOSONAR python:S1192 -- step label literals read clearer inline than constants
    "js-tests": "Browser Tests", "traces": "Traces", "timing": "Timing", "coverage": "Coverage",
    "install": "Install", "branch": "Branch", "commit": "Commit", "push": "Push", "pr": "Open PR",
}

#: The Push row's label when the push is of a PR branch.
PUSH_BRANCH_LABEL = "Push branch"

#: test.py's rows that take a step number, in order.  Perf is a row without a number, so it is not here.
TEST_PY_NUMBERED_STEPS = ("build", "tests", "py-tests", "js-tests")


def push_plan(args, script_dir, console):  # NOSONAR python:S3776 -- one flat list of conditional plan steps; splitting it would only scatter the sequence
    """The top-level steps this run will take, in order, as (id, label) pairs, for the console's pending rows and
    Overall figure."""
    ids = [] if args.test_only else ["prechecks"]
    if args.tracker_audit:
        ids.append("tracker")
    if args.skip_tests:
        ids.append("tests")
    else:
        ids += [step_id for step_id, name in (("container-tags", "check-container-tags.py"),
                                             ("bom", "check-bom-completeness.py"),
                                             ("javadoc-html", "check-javadoc-html.py")) if (script_dir / name).exists()]
        if (script_dir / "test.py").exists():
            ids += ["build", "tests", "perf", "py-tests", "js-tests", "traces"]
        else:
            ids.append("tests")
        if console and (script_dir / PUSH_TIMINGS_SCRIPT).exists():
            ids.append("timing")
    ids.append("install")
    pr_mode = not args.test_only and not getattr(args, "direct", False)
    if not args.test_only:
        ids += ["branch", "commit", "push"] if pr_mode else ["commit", "push"]
        if pr_mode and (getattr(args, "pr_continue", None) or not getattr(args, "no_pr", False)):
            ids.append("pr")
        if console and not args.no_coverage and not args.dry_run:
            ids.append("coverage")
    labels = {**PLAN_LABELS, "push": PUSH_BRANCH_LABEL} if pr_mode else PLAN_LABELS
    if pr_mode and getattr(args, "pr_continue", None):
        labels = {**labels, "branch": "Use existing branch", "pr": "Existing PR"}
    return [(step_id, labels[step_id]) for step_id in ids]


def session_header(project, branch):
    """The session header's items after the title: the project and the branch."""
    return [project, branch]


def session_lines(message, jdk_line=None):
    """The session's header lines under the title: the commit message when there is one (none with --test-only), then
    the JDK line when --jdk was given."""
    lines = [f"Commit Message: {message}"] if message else []
    if jdk_line:
        lines.append(f"JDK: {jdk_line}")
    return lines


def apply_jdk(args):
    """
    With --jdk, put the JDK first in this process's environment, so every mvn, javadoc and test.py subprocess inherits
    JAVA_HOME and PATH (javadoc_html_command reads $JAVA_HOME too).  Returns the "<home> (<java -version line>)" text
    for the header and log, or None without --jdk.
    """
    if not args.jdk_home:
        return None
    jdk.apply(args.jdk_home)
    return f"{args.jdk_home} ({jdk.version_line(args.jdk_home)})"


def _in_session(title, body, *, header, lines=(), mode, repo, plan):
    """Run body(session) -- which returns an exit code -- inside the run session; returns the session's exit code."""
    with toolkit("run").session(title, header=header, lines=lines, bell=True, sound=True,
                                silence_env=(PUSH_NO_SOUND_ENV,), mode=mode, project=repo.name, repo=repo, exit=False,
                                plan=plan) as session:
        code = body(session)
        if code:
            raise SystemExit(code)
    return session.code


def parse_args(argv=None):
    """The command line, validated, with --console and --detail exported (JUNEAU_TERMINAL_CONSOLE, default board, and
    JUNEAU_TERMINAL_DETAIL) so the session and test.py use them.  Exits 2 on a bad combination."""
    parser = argparse.ArgumentParser(
        description="Build, test, and push Juneau project to Git repository",
        formatter_class=argparse.RawDescriptionHelpFormatter,
        epilog="""
Examples:
  python3 push.py "Fixed bug in RestClient"
  python3 push.py "Updated documentation" --skip-tests
  python3 push.py "Quick fix" --skip-tests
  python3 push.py "Fixed bug in RestClient" --tracker-audit
  python3 push.py "Tweaked console JS" --js-tests
  python3 push.py "Tweaked console JS" --no-js-tests
  python3 push.py "Fixed bug in RestClient" --detail modules
  python3 push.py "Fixed bug in RestClient" --console board
  python3 push.py "CI hot fix" --direct
  python3 push.py "Fixed bug in RestClient" --no-pr --branch jb7
        """
    )
    
    parser.add_argument(
        "message",
        nargs="?",
        help="Git commit message; prompted for if omitted (not used with --test-only)"
    )

    parser.add_argument(
        "--test-only",
        action="store_true",
        dest="test_only",
        help=(
            "Run only the build and test gates (container tags, BOM completeness, tests, build and install). "
            "No identity check, commit or push. Not the same flag as "
            "test.py's --test-only, which means 'tests without the build'."
        )
    )
    
    parser.add_argument(
        "--skip-tests",
        action="store_true",
        help="Skip running tests (useful for documentation-only changes)"
    )
    
    parser.add_argument(
        "--dry-run",
        action="store_true",
        help="Show what would be done without actually doing it"
    )

    parser.add_argument(
        "--direct",
        action="store_true",
        help="Commit on the current branch and push it to its upstream, with no branch and no pull request "
             "(for CI hot fixes). The default is a jb<N> branch and a pull request."
    )

    parser.add_argument(
        "--no-pr",
        action="store_true",
        dest="no_pr",
        help="Push the jb<N> branch but do not open the pull request (prints the compare URL)."
    )

    parser.add_argument(
        "--branch",
        metavar="NAME",
        help="Name the PR branch instead of numbering jb<N>; it must not exist locally or on origin."
    )

    parser.add_argument(
        "--tracker-audit", "--todo-audit",
        action="store_true",
        dest="tracker_audit",
        help=(
            "Opt-in gate: run ~/Project Work/scripts/todo-status-audit.py --project juneau "
            "against ~/Project Work/work/juneau/ and block the push if it flags any plan file "
            "(stale/misplaced status header, or a declared Counts: claim that no longer "
            "re-derives from committed HEAD content)."
        )
    )
    
    parser.add_argument(
        "--js-tests",
        action="store_true",
        dest="js_tests",
        help=(
            "Force the headless-browser JS harness (mvn -Pjs-tests, the CI js-tests job) as part of the "
            "test step. Fails the push if Node/npm are missing. Default: test.py auto-enables it when a "
            ".js/.css/.ftl file under a src/ tree changed vs origin/master, and skips with a notice if "
            "Node/npm are missing."
        )
    )

    parser.add_argument(
        "--no-js-tests",
        action="store_true",
        dest="no_js_tests",
        help="Never run the JS harness, even when JS/CSS/FTL files changed."
    )

    parser.add_argument(
        "--warn-traces",
        action="store_true",
        dest="warn_traces",
        help=(
            "Report stack traces in the test output as a warning instead of failing the Traces row "
            "(scripts/trace-allowlist.txt still applies; an allowlist error still fails)."
        )
    )

    parser.add_argument(
        "--console",
        choices=("full", "board", "none"),
        help="Maven output on the console: full, board (default) or none (also JUNEAU_TERMINAL_CONSOLE; the flag wins)."
    )

    toolkit("mode").add_argument(parser)

    parser.add_argument(
        "--detail",
        help="Console detail: summary, actionable (default), modules or all (also JUNEAU_TERMINAL_DETAIL)."
    )

    parser.add_argument(
        "--no-coverage",
        action="store_true",
        dest="no_coverage",
        help="Skip the last-known coverage totals printed after a successful push."
    )

    parser.add_argument(
        "--jdk",
        metavar="N|PATH",
        help=(
            "Run the Maven and javadoc steps on this JDK: a number (28 means ~/jdk/jdk-28, else the only ~/jdk/*28* "
            "entry) or a JDK home path. Sets JAVA_HOME and puts its bin first on PATH."
        )
    )

    args = parser.parse_args(argv)
    if args.js_tests and args.no_js_tests:
        parser.error("--js-tests and --no-js-tests are mutually exclusive")
    if args.test_only and (args.tracker_audit or args.skip_tests):
        parser.error("--test-only cannot be combined with --tracker-audit or --skip-tests")
    if args.direct and (args.no_pr or args.branch):
        parser.error("--direct cannot be combined with --no-pr or --branch")
    args.pr_branch = None
    args.pr_continue = None
    args.jdk_home = None
    if args.jdk:
        try:
            args.jdk_home = jdk.resolve(args.jdk)
        except jdk.JdkError as e:
            print(e, file=sys.stderr)
            raise SystemExit(2)
    toolkit("run").export_console(args.console)    # precedence: flag > environment > board
    try:
        _juneau.load()[0].export_detail(args.detail)
    except ValueError as e:
        parser.error(str(e))
    return args


def default_keep(args, env):
    """Split panes stay open after every run (success too) unless --keep or JUNEAU_TERMINAL_KEEP says otherwise."""
    if args.keep is None and not env.get("JUNEAU_TERMINAL_KEEP"):
        args.keep = "always"


def _main():  # NOSONAR python:S3776 -- Cognitive complexity is acceptable for this main function
    args = parse_args()
    default_keep(args, os.environ)
    applied = toolkit("mode").apply(args, title="push juneau")    # split: this process only launches the panes and re-runs itself as --mode dash
    if applied.done:
        return applied.exit_code
    run = _juneau.load()[0]
    if not args.test_only:
        args.message = resolve_commit_message(args.message)

    # Get the Juneau root directory
    script_dir = Path(__file__).parent
    juneau_root = script_dir.parent

    console = not run.Sinks().is_default
    jdk_line = apply_jdk(args)

    if not args.test_only and not args.direct:
        problem = pr_mode_problem(juneau_root, args, current_branch(juneau_root))
        if problem:
            print(f"❌ ERROR: {problem} Nothing was changed.", file=sys.stderr)
            return 2

    if not console or args.dry_run:
        print("=" * 70)
        print("🚀 Juneau Build and Push Script")
        print("=" * 70)
        print(f"Working directory: {juneau_root}")
        if args.test_only:
            print("🧪 TEST-ONLY MODE (--test-only) - build and test gates only; nothing is committed or pushed")
        else:
            print(f"Commit message: '{args.message}'")
        if args.pr_continue:
            print(f"🔀 Continuing pull request {args.pr_continue}: commit on {args.pr_branch}, push "
                  f"{shlex.join(push_branch_command(args.pr_branch)[2:])}, no new pull request")
        elif args.pr_branch:
            title, _ = split_message(args.message)
            print(f"🔀 PR mode: branch {args.pr_branch}, push {shlex.join(push_branch_command(args.pr_branch)[2:])}, "
                  + ("no pull request (--no-pr)" if args.no_pr else f"PR title: {title}"))
        elif not args.test_only:
            print("➡ DIRECT mode (--direct): commit on the current branch and push to its upstream")
        if args.skip_tests:
            print("⚠ Tests will be SKIPPED")
        if jdk_line:
            print(f"☕ JDK: {jdk_line} (--jdk)")
        if args.tracker_audit:
            print("📋 Tracker audit gate ENABLED (--tracker-audit)")
        if args.js_tests:
            print("🌐 Browser Tests FORCED (--js-tests)")
        if args.no_js_tests:
            print("🌐 Browser Tests DISABLED (--no-js-tests)")
        if args.warn_traces:
            print("⚠ Stack traces in the test output are a warning (--warn-traces)")
        if args.dry_run:
            print("🔍 DRY RUN MODE - No actual changes will be made")
        print("=" * 70)

    if args.dry_run:
        print("\nSteps that would be executed:")
        step_num = 1
        if not args.test_only:
            print(f"  {step_num}. Prechecks: refuse unless git user.email is {REQUIRED_GIT_EMAIL}, the tree has no unreviewed "
                  "(unstaged/untracked) changes and the branch isn't behind upstream (git fetch + compare) before any gate "
                  "runs; the last two are checked again before the commit.  Unless --skip-tests, it also refuses when "
                  f"{', '.join(_juneau.PACKAGING_TOOLS)} (the packaging tools test.py --full needs) is not on PATH")
            step_num += 1
        if args.tracker_audit:
            print(f"  {step_num}. Run tracker audit gate: python3 ~/Project\\ Work/scripts/todo-status-audit.py --project juneau (blocks push if any plan file is flagged)")
            step_num += 1
        if not args.skip_tests:
            print(f"  {step_num}. Verify container test tags: python3 scripts/check-container-tags.py")
            step_num += 1
            print(f"  {step_num}. Verify BOM completeness: python3 scripts/check-bom-completeness.py")
            step_num += 1
            print(f"  {step_num}. Verify Javadoc (html, accessibility, reference, syntax): python3 scripts/check-javadoc-html.py")
            step_num += 1
            print(f"  {step_num}. Run tests: python3 scripts/test.py --full (timings go to ~/.cache/juneau-terminal/history/<repo>-<sha8>/test.jsonl)")
            step_num += 1
            print(f"  {step_num}. Print timing deltas: python3 scripts/push-timings.py --repo . (reads that store)")
            step_num += 1
        if args.skip_tests:
            print(f"  {step_num}. Build and install: mvn clean package install -DskipTests")
        else:
            print(f"  {step_num}. Build and install: skipped (test.py --full has already installed)")
        step_num += 1
        if not args.test_only:
            if args.pr_continue:
                print(f"  {step_num}. Use existing branch {args.pr_branch} (it has an open pull request)")
                step_num += 1
            elif args.pr_branch:
                print(f"  {step_num}. Branch: git checkout -b {args.pr_branch} --no-track (keeps the staged index)")
                step_num += 1
            print(f"  {step_num}. Commit whatever is already staged: git commit -m \"{args.message}\" "
                  "(refuses if anything is unstaged/untracked-and-not-gitignored -- stage or discard it first)")
            step_num += 1
            if args.pr_branch:
                print(f"  {step_num}. Push branch: {shlex.join(push_branch_command(args.pr_branch))}")
                step_num += 1
                if args.pr_continue:
                    print(f"  {step_num}. Existing PR: report {args.pr_continue}; no new pull request, stay on {args.pr_branch}")
                elif args.no_pr:
                    print(f"  {step_num}. Open PR: skipped (--no-pr); then git checkout {BASE_BRANCH}")
                else:
                    title, body = split_message(args.message)
                    print(f"  {step_num}. Open PR: {shlex.join(pr_create_command(args.pr_branch, title, body))}; "
                          f"then git checkout {BASE_BRANCH}")
            else:
                print(f"  {step_num}. Push to the tracked upstream")
        if not args.test_only:
            toolkit("run").checks("prechecks", "Prechecks", prechecks(juneau_root, dry_run=True, skip_tests=args.skip_tests), dry_run=True)
        print("\nDry run complete. Use without --dry-run to execute.")
        return 0

    return _in_session("Test" if args.test_only else "Push",
                       lambda s: _push_steps(s, args, run, console, script_dir, juneau_root),
                       header=session_header("Juneau", current_branch(juneau_root)),
                       lines=session_lines(None if args.test_only else args.message, jdk_line),
                       mode="test" if args.test_only else "push", repo=juneau_root,
                       plan=push_plan(args, script_dir, console))


def _push_steps(s, args, run, console, script_dir, juneau_root):
    """
    The push steps, holding the shared Maven lock (see mvn_lock.py) from the first gate until the build and install
    finish, so a concurrent push or agent build cannot clean target/ under the tests.  Released before the commit.
    """
    if args.dry_run:
        return _push_steps_locked(s, args, run, console, script_dir, juneau_root, mvn_lock.MvnLock())
    waiting = mvn_lock.WaitRow(lambda: run.row("mvn-lock", "Maven lock", label="Maven lock"), say, run.tick)
    try:
        lock = mvn_lock.MvnLock(on_wait=waiting).acquire()
    finally:
        waiting.close()
    try:
        return _push_steps_locked(s, args, run, console, script_dir, juneau_root, lock)
    finally:
        lock.release()


def _push_steps_locked(s, args, run, console, script_dir, juneau_root, maven_lock):  # NOSONAR python:S3776 -- Cognitive complexity is acceptable for this function
    """The steps of the push inside its session s.  Returns the exit code."""
    step_num = 1
    # Prechecks refuse before any gate (the row says why); --test-only never commits or pushes, so it has none.
    if not args.test_only:
        s.checks("prechecks", "Prechecks", prechecks(juneau_root, skip_tests=args.skip_tests))
    if console and args.skip_tests:
        say("⚠ Tests will be SKIPPED (--skip-tests)", "warn")
    if args.pr_continue:
        behind = behind_base_warning(juneau_root)
        if behind:
            say(f"⚠ Warning: {behind}", "warn")

    # Step 0 (opt-in, --tracker-audit/--todo-audit): TODO tracker audit gate. Also runs
    # before the container-tags/BOM checks, tests, and build, so it aborts cheaply.
    tracker_gate_status = maybe_run_tracker_audit_gate(args, juneau_root, step_num)
    if tracker_gate_status is not None:
        if tracker_gate_status == "fail":
            return aborted("\n❌ Push aborted: the tracker audit flagged at least one plan file "
                           "under ~/Project Work/work/juneau/.",
                           "   Run `python3 ~/Project\\ Work/scripts/todo-status-audit.py --project juneau` for "
                           "details, or omit --tracker-audit to push without this gate.")
        if tracker_gate_status == "error":
            return aborted("\n❌ Push aborted: the tracker audit gate could not be run.",
                           f"   Fix the issue {'in the full log' if console else 'reported above'}, "
                           "or omit --tracker-audit to push without this gate.")
        say(f"✅ Step {step_num}: Tracker audit gate passed — no plan file flagged.")
        step_num += 1

    # Step 1: Run tests (optional)
    installed_by_tests = False
    if not args.skip_tests:
        check_container_tags = script_dir / "check-container-tags.py"
        if check_container_tags.exists():
            if not run_marked(
                "container-tags", "Container test tags",
                [sys.executable, str(check_container_tags)],
                f"🔎 Step {step_num}: Checking container test tags...",
                juneau_root,
                label="Tags",
                summarize=tags_summary
            ):
                return aborted("\n❌ Build process aborted due to missing container test tags.")
            step_num += 1

        check_bom = script_dir / "check-bom-completeness.py"
        if check_bom.exists():
            if not run_marked(
                "bom", "BOM completeness",
                [sys.executable, str(check_bom)],
                f"🔎 Step {step_num}: Checking BOM completeness...",
                juneau_root,
                label="BOM",
                summarize=bom_summary
            ):
                return aborted("\n❌ Build process aborted: juneau-bom is out of sync with the reactor.")
            step_num += 1

        check_javadoc_html = script_dir / "check-javadoc-html.py"
        if check_javadoc_html.exists():
            if not run_marked(
                "javadoc-html", "Javadoc HTML",
                javadoc_html_command(check_javadoc_html),
                f"🔎 Step {step_num}: Checking Javadoc HTML, accessibility, references and syntax...",
                juneau_root,
                label="Javadoc HTML",
                summarize=javadoc_html_summary
            ):
                return aborted("\n❌ Build process aborted: Javadoc check found problems.")
            step_num += 1

        test_script = script_dir / 'test.py'
        if test_script.exists():
            say(f"\n🧪 Step {step_num}: Running tests via test.py...")
            try:
                _test_start = time.time()
                test_cmd = build_test_command(test_script, args)
                installed_by_tests = "--full" in test_cmd
                # The child draws its own Compile/Java Tests/Perf/Python Tests/Browser Tests rows; ours closes until it exits.  Its
                # environment carries JUNEAU_PUSH_ACTIVE (test.py then leaves the end-of-run bell to us) and, with
                # markers on, JUNEAU_TERMINAL_N_BASE reserving the numbers of the steps it contributes so the whole run
                # stays in order.  Neither is set in our own environment, so later children don't inherit them.
                with toolkit("run").handoff(reserve=len(TEST_PY_NUMBERED_STEPS)) as extra:
                    result = run_test_script(test_cmd, juneau_root, run, env={**os.environ, **extra})
                _test_wall_sec = int(time.time() - _test_start)
                if result.returncode != 0:
                    return aborted("\n❌ Build process aborted due to test failures.")
                say(f"✅ Step {step_num}: Java Tests passed")
                _append_test_run_history(juneau_root, _test_wall_sec)
            except Exception as e:
                say(f"\n❌ Error running tests: {e}", "error")
                return 1
        else:
            # Fallback to direct mvn test if test.py doesn't exist
            _test_start = time.time()
            _mvn_ok = run_marked(
                "tests", "Java Tests",
                ["mvn", "test"],
                f"🧪 Step {step_num}: Running tests...",
                juneau_root,
                tool="maven"
            )
            _test_wall_sec = int(time.time() - _test_start)
            if not _mvn_ok:
                return aborted("\n❌ Build process aborted due to test failures.")
            _append_test_run_history(juneau_root, _test_wall_sec)
        timing_report = script_dir / PUSH_TIMINGS_SCRIPT
        if timing_report.exists():
            if run.console_active():
                run_timing_report(script_dir, juneau_root)
            else:
                run_command(
                    [sys.executable, str(timing_report), "--repo", str(juneau_root)],
                    f"📊 Step {step_num}: Timing regression report...",
                    juneau_root
                )
        step_num += 1
    else:
        say(f"\n⏭️  Step {step_num}: Skipping tests (--skip-tests flag)")
        with run.row("tests", "Java Tests", label="Java Tests") as tests_row:
            tests_row.skip("--skip-tests")
        step_num += 1
    
    # Step 2: Build and install -- unless test.py --full has just done `mvn clean install {PARALLELISM} -DskipTests`
    # (scripts/test.py:432-433), in which case a second install only rebuilds the same artifacts.
    if installed_by_tests:
        # Still the protocol step `install` (end status skip), so the release manager's step list doesn't change.
        with marked_step("install", "Build and install", label="Install") as install_step:
            install_step.skip("done by Java Tests")
        if not console:
            say(f"\n⏭️  Step {step_num}: Build and install already done by test.py --full")
    elif not run_marked(
        "install", "Build and install",
        ["mvn", "clean", "package", "install", "-DskipTests"],
        f"🏗️  Step {step_num}: Building and installing project...",
        juneau_root,
        tool="maven",
        label="Install",
    ):
        return aborted("\n❌ Build process aborted due to build failure.")
    step_num += 1
    maven_lock.release()  # the Maven span is over; the commit and push need no lock

    if args.test_only:
        if not args.skip_tests:
            jdk_passes.record_head(juneau_root, "test", require_clean=True)  # only a clean tree is exactly HEAD
        run.note("info", "Test-only run: nothing was committed or pushed")
        if not console:
            print("\n" + "=" * 70)
            print("🧪 Test-only run completed successfully; nothing was committed or pushed.")
            print("=" * 70)
        return 0

    # Step 4/5: Commit (whatever is staged) and push (if there's anything ahead) --
    # extracted into commit_and_push() so the "nothing staged != nothing to push" fix and the
    # unreviewed-changes guard are unit-testable against real git without invoking the mvn
    # build/test steps above.
    progress = []
    if args.pr_branch and not args.pr_continue:
        try:
            ensure_free_branch(juneau_root, args)
        except PrModeError as e:
            return aborted(f"\n❌ ERROR: {e}")
    push_status, step_num = commit_and_push(juneau_root, args.message, step_num, branch=args.pr_branch,
                                            progress=progress, existing_branch=bool(args.pr_continue),
                                            row_labels=("Commit", PUSH_BRANCH_LABEL if args.pr_branch else "Push"))
    if push_status == "error":
        if args.pr_continue and "commit" in progress:
            say(f"\n⚠ The commit is on {args.pr_branch} but was not pushed. To finish by hand:", "warn")
            say(f"   {shlex.join(push_branch_command(args.pr_branch))}", "warn")
        elif args.pr_branch and "branch" in progress:
            title, body = split_message(args.message)
            say_recovery(juneau_root, args.pr_branch, title, body, progress, args.no_pr)
        return 1
    if not args.skip_tests:
        jdk_passes.record_head(juneau_root, "push")  # the pushed commit passed the gate on this JDK
    if args.pr_branch and push_status == "ok":
        code = finish_pr(juneau_root, args, step_num)
        if code:
            return code
    # juneau-docs has its own push.py; point at it when it has something to push.
    say_docs_hint(juneau_root)
    if not args.no_coverage:
        say_coverage(script_dir, juneau_root)

    # Success!
    if not console:
        print("\n" + "=" * 70)
        print("🎉 All operations completed successfully!")
        print(f"📦 Commit message: '{args.message}'")
        print("=" * 70)
    return 0


if __name__ == "__main__":
    sys.exit(main())

