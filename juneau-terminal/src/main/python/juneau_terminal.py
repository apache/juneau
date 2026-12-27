#!/usr/bin/env python3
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
Terminal: terminal-protocol v1 markers, output routing and tool-output parsers for Maven, pytest, Playwright, Gradle and npm.

Stdlib-only and standalone, so it can be copied or loaded from anywhere.  Every marker function is a no-op
unless the environment has TERMINAL_MARKERS=1 (markers on stdout) or JUNEAU_TERMINAL_MARKERS_FILE (markers in that file); the
open-line helpers (open_line, append, dot, set_tail, close_line) always write.  A marker always starts on a fresh line.
Sections, in order: markers, sinks, parsers, runner, CLI.

CLI:  python3 juneau_terminal.py [--console full|board|none] [--full-log PATH] [--board-log PATH]
                            [--step ID] [--title T] [--pty --events PATH [--size CxR] [--input stdin]]
                            <maven|pytest|playwright|gradle|npm|generic> -- <cmd...>

With --pty the tool runs under a pseudo-terminal of the given size (default 120x40); its raw bytes go to --full-log,
the size to <full-log>.size, and terminal-view events (not ##terminal markers) to the --events JSONL file.  POSIX only.
--input stdin   with --pty: copy stdin to the job's terminal
"""

import argparse
import atexit
import codecs
import collections
import errno
import fcntl
import glob
import hashlib
import importlib
import importlib.util
import json
import os
import re
import select
import shlex
import shutil
import signal
import struct
import subprocess
import sys
import tempfile
import termios
import threading
import time
import tty as _tty
import unicodedata
import xml.etree.ElementTree as ET
import zipfile
from collections import OrderedDict
from contextlib import contextmanager, suppress
from pathlib import Path

PREFIX = "##terminal "
MAX_BYTES = 65536
ACTIVE_ENV = "JUNEAU_TERMINAL_ACTIVE"
MARKERS_FILE_ENV = "JUNEAU_TERMINAL_MARKERS_FILE"     # a file that gets the markers too, while the console view draws
RESULT_ENV = "JUNEAU_TERMINAL_RESULT"                 # where the owner writes the run's result JSON at its end
RESULT_PARTS_ENV = "JUNEAU_TERMINAL_RESULT_PARTS"     # set by the owner: where nested processes leave their rows for it
GRACE_SECONDS = 5.0
PROMPTS_GRACE_SECONDS = 10.0   # --prompts stdio: SIGTERM to SIGKILL once the host has gone
MAX_PROMPT_LINE = 1 << 20
TESTS_INTERVAL = 0.5

# ---------------------------------------------------------------------------------------------------------------------
# Markers
# ---------------------------------------------------------------------------------------------------------------------

_owns_run = False
_at_line_start = True   # whether the last character this process put on stdout was "\n" (or nothing was written)
_head = None            # the open line's head, for set_tail
_events = None          # the --events writer in PTY mode; when set, every marker goes there instead of stdout
_line_offset = 0        # in PTY mode, the log offset of the start of the line being parsed
_subscribers = []       # bus subscribers, called as fn(kind, fields)
_console = None         # the session's Console, when run.session() has been called
_pause_depth = 0        # nested _paused() blocks (an ask inside a handoff); only the outermost one resumes
_history = None         # the run's History subscriber, once history_start() has installed it
_markers_file_failed = False    # writing JUNEAU_TERMINAL_MARKERS_FILE failed once (and said so): not tried again
_result = None          # the run's _ResultRecorder, once run() has installed it (JUNEAU_TERMINAL_RESULT)


def enabled():
    """True only when TERMINAL_MARKERS is exactly "1": markers on stdout, so no console view draws there."""
    return os.environ.get("TERMINAL_MARKERS") == "1"


def reporting():
    """True when anything reads the run's progress: TERMINAL_MARKERS=1, JUNEAU_TERMINAL_MARKERS_FILE or JUNEAU_TERMINAL_RESULT.  Unlike
    enabled(), the last two leave the console view as it is."""
    return enabled() or bool(os.environ.get(MARKERS_FILE_ENV)) or bool(os.environ.get(RESULT_ENV))


def emit(ev, **fields):
    """Print one marker line: `##terminal {"ev":...}`.  None-valued fields are omitted; oversized markers are dropped.
    With JUNEAU_TERMINAL_MARKERS_FILE set the line is appended to that file too (instead, with markers off stdout).

    In PTY mode the marker is translated into a terminal-view event and written to the --events file instead.
    """
    if _events is not None:
        _events.write(ev, {k: v for k, v in fields.items() if v is not None})
        return
    path = os.environ.get(MARKERS_FILE_ENV)
    if not enabled() and not path:
        return
    obj = {"ev": ev, **{k: v for k, v in fields.items() if v is not None}}
    line = PREFIX + json.dumps(obj, ensure_ascii=False, separators=(",", ":"))
    if len(line.encode("utf-8")) > MAX_BYTES:
        return
    if path:
        _append_marker(path, line)
    if enabled():
        _out(line + "\n" if _at_line_start else "\n" + line + "\n")


def _append_marker(path, line, truncate=False):
    """Append one marker line (None: nothing) to the markers file in a single write, so nested processes' lines never
    interleave; truncate empties it first.  Best-effort: the first failure is reported on stderr and the file is not
    tried again."""
    global _markers_file_failed
    if _markers_file_failed:
        return
    try:
        Path(path).parent.mkdir(parents=True, exist_ok=True)
        fd = os.open(path, os.O_WRONLY | os.O_CREAT | os.O_APPEND | (os.O_TRUNC if truncate else 0), 0o644)
        try:
            if line is not None:
                os.write(fd, (line + "\n").encode("utf-8"))
        finally:
            os.close(fd)
    except OSError as e:
        _markers_file_failed = True
        print(f"warning: cannot write the markers file {path} ({e}); no more markers go to it", file=sys.stderr)


def _out(text):
    """Write text to stdout, flush, and record whether stdout now ends a line."""
    global _at_line_start
    if not text:
        return
    sys.stdout.write(text)
    sys.stdout.flush()
    _at_line_start = text.endswith("\n")


def _colour_stdout():
    """True when stdout is a terminal and NO_COLOR is unset."""
    return not os.environ.get("NO_COLOR") and getattr(sys.stdout, "isatty", lambda: False)()


def _seen(ends_line):
    """Record the line state after output written to stdout by other means (the raw tee, board lines)."""
    global _at_line_start
    _at_line_start = ends_line


def open_line(text):
    """Start an open output line whose head is text, ending any line still open.  Always writes."""
    global _head
    if not _at_line_start:
        _out("\n")
    _head = text
    _out(text)


def append(text):
    """Extend the open line.  Always writes."""
    _out(text)


def dot():
    """Same as append(".")."""
    _out(".")


def set_tail(text):
    """Rewrite everything after the open line's head: writes a bare \\r, the head and text.  Always writes."""
    _out("\r" + (_head or "") + text)


def close_line(text=""):
    """Append text and end the open line.  Always writes."""
    global _head
    _head = None
    _out(text + "\n")


def _nested():
    """True when an enclosing process owns the run (JUNEAU_TERMINAL_ACTIVE inherited), so run()/done() must stay quiet."""
    return os.environ.get(ACTIVE_ENV) == "1" and not _owns_run


def run(mode, project, branch, head):
    """First marker of a run.  mode is "push" or "test".  A no-op inside a process that inherited an active run, but
    for its rows' share of the result file (JUNEAU_TERMINAL_RESULT).  The owner empties the markers file first, and removes
    a result file left by an earlier run."""
    global _owns_run, _result
    if _nested():
        if os.environ.get(RESULT_ENV) and os.environ.get(RESULT_PARTS_ENV) and _result is None:
            _result = subscribe(_ResultRecorder(nested=True))
        return
    if not reporting():
        return
    for key in (MARKERS_FILE_ENV, RESULT_ENV):    # absolute, so a nested process elsewhere finds the same file
        if os.environ.get(key):
            os.environ[key] = os.path.abspath(os.environ[key])
    if os.environ.get(MARKERS_FILE_ENV):
        _append_marker(os.environ[MARKERS_FILE_ENV], None, truncate=True)
    if os.environ.get(RESULT_ENV) and _result is None:
        with suppress(OSError):
            os.unlink(os.environ[RESULT_ENV])
        _result = subscribe(_ResultRecorder(project=project, branch=branch, head=head))
    emit("run", v=1, mode=mode, project=project, branch=branch, head=head)
    _owns_run = True
    os.environ[ACTIVE_ENV] = "1"


class Step:
    """Mutable outcome of a step() block; defaults to ok.  summary is the console row's text, when set."""

    def __init__(self, id=None):  # NOSONAR python:S5806 - parameter names mirror protocol field names
        self.id = id
        self.status = "ok"
        self.exit = None
        self.summary = None
        self.warned = False
        self.paused = False
        self._open_units = set()     # unit ids open in this step: a second open of one is a ValueError
        self._marker_ids = set()     # child-step ids its units used, so a cut slug that repeats one gets -<n>
        self._unit_n = 0

    def fail(self, exit=None):  # NOSONAR python:S5806 - parameter names mirror protocol field names
        self.status = "fail"
        self.exit = exit

    def skip(self, reason=None):
        """End the step skipped; reason, when given, is the row's text."""
        self.status = "skip"
        if reason is not None:
            self.summary = reason

    def warn(self, text):
        """The step still ends ok, but its row draws ⚠ with text as its reason: a warn note on the step."""
        self.warned = True
        note("warn", text, step=self.id)
        if not _console_owns_screen():
            _out(f"⚠ {text}\n")

    def pause(self, text):
        """The step ends ok but its row draws ⏸ with text: bus-only, no terminal-protocol marker."""
        self.paused = True
        publish("note", level="pause", text=text, href=None, step=self.id)

    def detail(self, text):
        """A line shown beside the row's result, not instead of it (unlike warn, whose text becomes the reason).
        Bus-only, no terminal-protocol marker; the row's status is unchanged."""
        publish("note", level="detail", text=text, href=None, step=self.id)

    @contextmanager
    def unit(self, id, title):  # NOSONAR python:S5806 - parameter names mirror protocol field names
        """One line under this step's row for one item of its work (a check, say): unit_start, the block, unit_end.
        Not a sub-step: the board gets one unit, never a row.  Under markers it is also a v1 child step,
        `<step id>/<slug>`.  Yields a UnitHandle; an exception ends the unit fail and propagates."""
        if id in self._open_units:
            raise ValueError(f"unit {id!r} is already open in step {self.id!r}")
        marker = self._marker_id(id)
        self._open_units.add(id)
        self._unit_n += 1
        emit("step", id=marker, n=self._unit_n, title=title, parent=self.id)
        publish("unit_start", step=self.id, id=id, title=title, src="script")
        u = UnitHandle(self.id, id)
        t0 = time.monotonic()
        try:
            yield u
        except BaseException:
            u.status = "fail"
            raise
        finally:
            ms = int((time.monotonic() - t0) * 1000)
            self._open_units.discard(id)
            emit("end", id=marker, status=u.status, ms=ms)
            publish("unit_end", step=self.id, id=id, status=u.status, ms=ms, src="script")

    def _marker_id(self, id):  # NOSONAR python:S5806 - parameter names mirror protocol field names
        """`<step id>/<slug>`, within the 64-character step-id limit and unique within the step."""
        room = 64 - len(self.id) - 1
        if room < 1:
            raise ValueError(f"step id {self.id!r} leaves no room for a unit's child-step id (64 characters at most)")
        slug = (re.sub(r"[^a-z0-9]+", "-", str(id).lower()).strip("-") or "step")[:room]
        candidate, n = slug, 1
        while f"{self.id}/{candidate}" in self._marker_ids:
            n += 1
            tail = f"-{n}"
            if len(tail) < room:
                candidate = slug[:room - len(tail)] + tail
            elif len(str(n)) <= room:
                candidate = str(n)      # a row id of 61 or 62 characters leaves no room for a slug and a tail
            else:
                raise ValueError(f"step id {self.id!r} has no room left for another unit's child-step id")
        self._marker_ids.add(f"{self.id}/{candidate}")
        return f"{self.id}/{candidate}"


class UnitHandle:
    """What Step.unit() yields.  Its status defaults to ok; fail(), or any fail dot, ends the unit fail."""

    def __init__(self, step, id):  # NOSONAR python:S5806 - parameter names mirror protocol field names
        self.step = step
        self.id = id
        self.status = "ok"

    def dot(self, outcome):
        """One result (pass, fail or skip) on the unit's line."""
        if outcome == "fail":
            self.status = "fail"
        publish("unit_dot", step=self.step, id=self.id, outcome=outcome)

    def fail(self):
        self.status = "fail"


def subrows(step_id, items):
    """Declare step_id's sub-rows (bus only, no marker): items are (id, title) or (id, title, state[, summary]), state
    one of pending (the default), pass, warn, fail or skip.  Each draws as its own line under the step's row, pending
    until a child step with that id (step(..., parent=step_id) or run_tool) starts, with its own module bar, test count,
    result and elapsed time; the step's own bar counts the sub-rows done.  A sub-row already known to be done (a
    resume) is declared with its state and a summary.  Declare them again to replace the set."""
    rows = [list(i) + [None] * (4 - len(i)) for i in items]
    for row in rows:
        row[2] = row[2] or "pending"
    publish("subrows", step=step_id, items=rows)


@contextmanager
def step(id, n, title, *, parent=None, label=None):  # NOSONAR python:S5806 - parameter names mirror protocol field names
    """Emit `step`, run the block, then emit `end` with its status and duration.  An exception ends it as fail and propagates."""
    emit("step", id=id, n=n, title=title, parent=parent)
    publish("step_start", id=id, n=n, title=title, parent=parent, tool=None, sig="",
            **({"label": label} if label else {}))
    s = Step(id)
    t0 = time.monotonic()
    try:
        yield s
    except BaseException:
        s.status = "fail"
        raise
    finally:
        ms = int((time.monotonic() - t0) * 1000)
        emit("end", id=id, status=s.status, ms=ms, exit=s.exit)
        publish("step_end", id=id, status=s.status, ms=ms, exit=s.exit, summary=s.summary, totals=None)


def report(step, kind, path, *, cwd=None):
    """Point the runner at a step's test results (kind: surefire, junitxml, jest-json, playwright-json).  With markers
    on and $TERMINAL_ARTIFACTS set, results outside it are copied under it and the copy is announced, so a later `clean`
    cannot take them away.  A relative path is taken from cwd (default the current directory)."""
    path = str(path)
    if reporting() and _events is None and artifacts_dir() is not None:
        path = _keep_report(step, kind, path, cwd)
    emit("report", step=step, kind=kind, path=path)


def _keep_report(step, kind, path, cwd):
    """Copy a report under $TERMINAL_ARTIFACTS/reports/<step>/ (a glob's matches into a directory named for kind) and return
    the copy's path.  path itself when it is already under $TERMINAL_ARTIFACTS, matches nothing, or cannot be copied (with
    a warning).  A name another module or a rerun has taken gets a -2, -3, ... suffix."""
    art = artifacts_dir()
    src = Path(cwd or ".") / path   # an absolute path stays as it is
    if src.resolve().is_relative_to(art.resolve()):
        return path
    sources = [src] if src.exists() else [Path(p) for p in sorted(glob.glob(str(src)))]
    if not sources:
        return path
    dest = _free_path(art / "reports" / _event_id(step) / (src.name if sources == [src] else kind))
    try:
        if sources == [src]:
            _copy_report(src, dest)
        else:
            for source in sources:
                _copy_report(source, _free_path(dest / source.name))
    except OSError as e:    # shutil.Error is one
        warn(f"could not copy the {kind} report {path} to {dest}: {e}")
        return path
    return str(dest)


def _copy_report(src, dest):
    if src.is_dir():
        shutil.copytree(src, dest)
    else:
        dest.parent.mkdir(parents=True, exist_ok=True)
        shutil.copy2(src, dest)


def _free_path(p):
    """p, or the first of p-2, p-3, ... (before its suffix) that does not exist."""
    candidate, i = p, 2
    while candidate.exists():
        candidate, i = p.with_name(f"{p.stem}-{i}{p.suffix}"), i + 1
    return candidate


def note(level, text, href=None, step=None):
    """A notable event (level: info, warn, error).  A non-http(s) href is dropped."""
    if href is not None and not href.startswith(("http://", "https://")):
        href = None
    emit("note", level=level, text=text, href=href, step=step)
    publish("note", level=level, text=text, href=href, step=step)


def tests(step, total, fail, err, skip):
    """Absolute cumulative test totals for a step; the latest event for a step supersedes earlier ones."""
    emit("tests", step=step, total=total, fail=fail, err=err, skip=skip)
    publish("tests", step=step, total=total, fail=fail, err=err, skip=skip)


def done(status, commit=None, exit=None):  # NOSONAR python:S5806 - parameter names mirror protocol field names
    """Last marker of a run (status: ok, fail, cancelled).  The marker is a no-op inside a process that inherited an
    active run; the bus event is always published, so a console view can end.  Then the result file, when
    JUNEAU_TERMINAL_RESULT asked for one: the owner writes it, with exit (default 0 for ok, 130 for cancelled, else 1), and a
    nested process leaves its rows for the owner."""
    global _result
    publish("done", status=status, commit=commit)
    if not _nested():
        emit("done", status=status, commit=commit)
    if _result is not None:
        recorder, _result = _result, None
        unsubscribe(recorder)
        recorder.finish(status, commit, {"ok": 0, "cancelled": 130}.get(status, 1) if exit is None else exit)


def artifacts_dir():
    """$TERMINAL_ARTIFACTS as a Path, or None when unset."""
    value = os.environ.get("TERMINAL_ARTIFACTS")
    return Path(value) if value else None


# ---------------------------------------------------------------------------------------------------------------------
# Bus
#
# Everything the console view shows is an event published here.  Markers are not a subscriber: emit() keeps its own
# call sites, so the v1 protocol cannot drift.  Events with no marker form (say, failure, unit_dot, ...) never reach
# emit().
# ---------------------------------------------------------------------------------------------------------------------


def subscribe(fn):
    """Add fn(kind, fields) to the bus and return it."""
    _subscribers.append(fn)
    return fn


def unsubscribe(fn):
    if fn in _subscribers:
        _subscribers.remove(fn)


def publish(kind, /, **fields):
    """Call every subscriber with (kind, fields).  Subscribers must not raise; an exception propagates to the
    publisher."""
    for fn in list(_subscribers):  # NOSONAR python:S7504 - a subscriber may unsubscribe while being called
        fn(kind, fields)


def _console_owns_screen():
    """True when a session's Console draws the terminal, so raw script text must not be printed as well.  Never with
    markers on: stdout is then the v1 marker stream, the Console draws nothing there (Console.screen_mode), and script
    text prints beside the markers as it does today.  Nor once the view has stopped: the terminal is plain again."""
    return (_console is not None and _console.sinks.console != "full" and not enabled()
            and not _console.stopped)


def console_owns_screen():
    """True when the console view owns the terminal, so plain prints would be hidden."""
    return _console_owns_screen()


def say(text="", level="info", step=None):
    """Script status text.  Printed as-is unless a console view owns the screen, which shows it as a filtered note.
    Inside a paused() block the view has cleared the screen, so the text is printed as-is and the view does not
    repeat it."""
    printed = _pause_depth > 0 and _console_owns_screen()
    if printed or not _console_owns_screen():
        _out(text + "\n")
    publish("say", text=text, level=level, step=step, **({"printed": True} if printed else {}))


def failure(text, step=None):
    """Failure detail that every detail level shows: printed as-is, or by the console view when it owns the screen."""
    if not _console_owns_screen():
        _out(text + "\n")
    publish("failure", text=text, step=step)


def hint(lines, step=None):
    """Lines that tell the user what to do about a failure, at every detail level: printed as-is, or by the console
    view when it owns the screen, beneath the running row (held until it ends) or at once when none is running."""
    lines = [lines] if isinstance(lines, str) else list(lines)
    if not _console_owns_screen():
        _out("".join(line + "\n" for line in lines))
    publish("hint", step=step, lines=lines)


def tick():
    """Let the console view redraw (the spinner, the elapsed time) during script work that blocks.  Throttled by the
    view; a no-op with no session."""
    if _console is not None:
        _console.tick()


@contextmanager
def row(id, title, *, label=None):  # NOSONAR python:S5806 - parameter names mirror protocol field names
    """A console row around a block, with no marker.  For script work that is not a protocol step (Perf, Timing)."""
    publish("step_start", id=id, n=None, title=title, parent=None, tool=None, sig="",
            **({"label": label} if label else {}))
    s = Step(id)
    t0 = time.monotonic()
    try:
        yield s
    except BaseException:
        s.status = "fail"
        raise
    finally:
        publish("step_end", id=id, status=s.status, ms=int((time.monotonic() - t0) * 1000), exit=s.exit,
                summary=s.summary, totals=None)


# ---------------------------------------------------------------------------------------------------------------------
# Detail levels
#
# They filter only the console and board-log views, never markers or the full log.
# ---------------------------------------------------------------------------------------------------------------------

DETAIL_LEVELS = ("summary", "actionable", "modules", "all")
DETAIL_ENV = "JUNEAU_TERMINAL_DETAIL"
_NOTE_LEVELS = {
    "summary": {"error"},
    "actionable": {"warn", "error"},
    "modules": {"warn", "error"},
    "all": {"info", "warn", "error"},
}


def resolve_detail(flag=None):
    """--detail, else $JUNEAU_TERMINAL_DETAIL, else actionable.  An unknown level raises ValueError naming the valid ones."""
    value = flag or os.environ.get(DETAIL_ENV) or "actionable"
    if value not in DETAIL_LEVELS:
        raise ValueError(f"detail must be one of {', '.join(DETAIL_LEVELS)}, not {value!r}")
    return value


def export_detail(flag=None):
    """Resolve the level and export it as $JUNEAU_TERMINAL_DETAIL, so child scripts use the same one."""
    value = resolve_detail(flag)
    os.environ[DETAIL_ENV] = value
    return value


def shows_note(detail, level):
    return level in _NOTE_LEVELS[detail]


def shows_module(detail, failed, has_tests):
    """Whether a finished module keeps its own row under its step row."""
    if detail == "summary":
        return False
    if failed or detail == "all":
        return True
    return detail == "modules" and has_tests


# ---------------------------------------------------------------------------------------------------------------------
# Console view
#
# Board holds the run's state and applies the detail filter; apply() turns one bus event into output blocks.  A
# renderer turns blocks into text.  Console subscribes to the bus and feeds one Board to a screen renderer and to
# the board-log renderer.
# ---------------------------------------------------------------------------------------------------------------------

SESSION_ENV = "JUNEAU_TERMINAL_SESSION"
LABEL_WIDTH_ENV = "JUNEAU_TERMINAL_LABEL_WIDTH"
LIVE_ENV = "JUNEAU_TERMINAL_LIVE"
CANCEL_ENV = "JUNEAU_TERMINAL_CANCEL"     # a command that cancels this run, shown as the header's Cancel: row
HEARTBEAT_SECONDS = 15.0
# "run" is a unit that has started but not ended (distinct from PENDING, which has not started)
# "warn" is a checks unit that would refuse or only warns; "run" is cyan, the board's colour for active work, so it never
# reads as a warning
PENDING = "□"   # a unit not started yet; the colour table dims it to the gray of the time bar's track
PLAIN_GLYPHS = {"pass": "#", "fail": "F", "skip": ".", "run": "~", "warn": "!", "pending": PENDING,
                "time": ("=", "-"), "time_ok": ("=", "-"), "time_fail": ("=", "-")}
NO_COLOR_GLYPHS = {"pass": "■", "fail": "F", "skip": "·", "run": "▣", "warn": "!", "pending": PENDING,
                   "time": ("▬", "─"), "time_ok": ("▬", "─"), "time_fail": ("▬", "─")}
COLOR_GLYPHS = {"pass": "\x1b[32m■\x1b[0m", "fail": "\x1b[31m■\x1b[0m", "skip": "\x1b[2m■\x1b[0m",
                "run": "\x1b[36m■\x1b[0m", "warn": "\x1b[33m■\x1b[0m", "pending": f"\x1b[2m{PENDING}\x1b[0m",
                "time": ("\x1b[36m▬\x1b[0m", "\x1b[2m─\x1b[0m"),
                "time_ok": ("\x1b[32m▬\x1b[0m", "\x1b[32m─\x1b[0m"),
                "time_fail": ("\x1b[31m▬\x1b[0m", "\x1b[31m─\x1b[0m")}
# "rest" is a dot for a test still expected, on a module line drawn against history's count
DOT_GLYPHS = {"pass": "•", "fail": "x", "skip": "·", "rest": "◦"}
COLOR_DOT_GLYPHS = {"pass": "\x1b[32m•\x1b[0m", "fail": "\x1b[31mx\x1b[0m", "skip": "\x1b[2m•\x1b[0m",
                    "rest": "\x1b[2m◦\x1b[0m"}
_MARK_COLORS = {"✓": "\x1b[32m✓\x1b[0m", "✗": "\x1b[31m✗\x1b[0m"}
_MARK_RE = re.compile("(?<!m)[✓✗]")   # not one already coloured (right after an SGR escape)
_NOTE_PREFIX = {"info": "ℹ", "warn": "⚠", "error": "✗"}
PENDING_ENV = "JUNEAU_TERMINAL_PENDING"     # a parent session's labelled pending rows, [[id, label], ...], for a nested one
OVERALL_ENV = "JUNEAU_TERMINAL_OVERALL"     # a parent session's {elapsed, done, pending: [[id, hist_wall_s], ...]}, for a nested one
HEADER_ENV = "JUNEAU_TERMINAL_HEADER"       # a parent session's header, [[head|more, text, cut], ...], drawn atop a nested view
HANDBACK_ENV = "JUNEAU_TERMINAL_HANDBACK"   # a file a nested session writes its rows' outcomes to, [[id, status], ...]
RECORD_ENV = "JUNEAU_TERMINAL_RECORD"       # a file: a parent's finished rows for a nested view, {"above": [[kind, spec], ...]},
                                       # which the nested session replaces with its own, {"rows": [...]}, as it closes
# A row's icon (spec 5.2): a spinner while it runs, then its outcome: a coloured ● for ok, warn and fail, or ✔ ⚠ ✗
# when colour is off.  No VS16 after ⚠: it must stay one column.
SPINNER = "⠋⠙⠹⠸⠼⠴⠦⠧⠇⠏"
ICONS = {"ok": "✔", "warn": "⚠", "skip": "⊘", "fail": "✗", "pending": "○", "paused": "⏸"}
COLOR_ICONS = {**ICONS, "ok": "●", "warn": "●", "fail": "●"}   # with colour on, the hue carries the outcome
# The header's marks in the same column: the title row (and Overall, which closes the run) and, dim, the rows under it.
# Not a status, so none of the icons above.  Both draw as ▶; MORE_MARK is only the internal role token for the rows
# under the title (so they neither wrap nor turn cyan) and is mapped to MORE_GLYPH when drawn.
HEAD_MARK, MORE_MARK = "▶", "more"
STOP_MARK = "■"     # a pause divider's stop: where this run ends
MORE_GLYPH = "▶"
_ICON_COLORS = {"running": "\x1b[36m", "ok": "\x1b[32m", "warn": "\x1b[33m", "skip": "\x1b[2m", "fail": "\x1b[31m",
                "pending": "\x1b[2m", "paused": "\x1b[36m"}


def tint(text):
    """text with its ✓ marks green and its ✗ marks red."""
    return _MARK_RE.sub(lambda m: _MARK_COLORS[m.group()], text)


def fmt_elapsed(ms):
    """M:SS, or H:MM:SS from an hour."""
    h, rem = divmod(int(ms // 1000), 3600)
    m, s = divmod(rem, 60)
    return f"{h}:{m:02d}:{s:02d}" if h else f"{m}:{s:02d}"


# kinds: {unit kind: (median units total, median wall_s per unit)} over the records of that kind, or None
# subs: {sub name: median seconds} over the records that timed that sub (a Maven module, say), or None
# mod_tests: {module key: median test count} over the records that counted that module's tests (a concurrent run's
# modules, drawn with a percent bar), or None
Estimate = collections.namedtuple("Estimate", "wall_s units rate runs tests kinds subs mod_tests",
                                  defaults=(None, None, None, None))


DIVIDER_STATES = ("passed", "stops", "later")
Divider = collections.namedtuple("Divider", "after text state", defaults=("later",))


def _median(xs):
    xs = sorted(xs)
    mid = len(xs) // 2
    return xs[mid] if len(xs) % 2 else (xs[mid - 1] + xs[mid]) / 2


def estimate_from(records, sig):  # NOSONAR python:S3776 - orchestration flow kept in one function; splitting would only scatter it
    """Estimate from `records` (oldest first, already filtered to one (step, tool) key): the newest 10 with ok and
    complete, preferring like-for-like `sig` when 3 or more match (spec 5.1)."""
    good = [r for r in records if r.get("ok") and r.get("complete") and r.get("wall_s") is not None][-10:]
    like = [r for r in good if sig and r.get("sig") == sig]
    use = like if len(like) >= 3 else good
    if not use:
        return None
    withunits = [r for r in use if (r.get("units") or {}).get("total")]
    withtests = [r for r in use if isinstance(r.get("tests"), (int, float)) and r["tests"] > 0]
    bykind = {}
    for r in withunits:
        if r["units"].get("kind") is not None:
            bykind.setdefault(r["units"]["kind"], []).append(r)
    kinds = {kind: (_median([r["units"]["total"] for r in rs]), _median([r["wall_s"] / r["units"]["total"] for r in rs]))
             for kind, rs in bykind.items()}
    timed = {}
    for r in use:
        for name, secs in (r.get("subs") or {}).items():
            if isinstance(secs, (int, float)) and not isinstance(secs, bool) and secs >= 0:
                timed.setdefault(name, []).append(secs)
    counted = {}
    for r in use:
        for name, n in (r.get("mod_tests") or {}).items():
            if isinstance(n, (int, float)) and not isinstance(n, bool) and n > 0:
                counted.setdefault(name, []).append(n)
    return Estimate(_median([r["wall_s"] for r in use]),
                    _median([r["units"]["total"] for r in withunits]) if withunits else None,
                    _median([r["wall_s"] / r["units"]["total"] for r in withunits]) if withunits else None,
                    len(use),
                    _median([r["tests"] for r in withtests]) if withtests else None,
                    kinds or None,
                    {name: _median(xs) for name, xs in timed.items()} or None,
                    {name: _median(xs) for name, xs in counted.items()} or None)


def estimate_for_kind(est, kind):
    """est with units and rate from the records of the bar's unit kind only (a per-test record's rate means nothing to a
    file bar); both None for a kind with no records.  est unchanged when it is None, has no kinds (an estimator stub),
    or the kind is not known yet (a unit before any units)."""
    if est is None or not est.kinds or kind is None:
        return est
    units, rate = est.kinds.get(kind, (None, None))
    return est._replace(units=units, rate=rate)


WEIGHT_MIN_SHARE = 0.10     # finished subs must cover this share of history's time before their pace scales the rest
WEIGHT_RATIO_BOUNDS = (0.25, 4.0)


def _weighted_figures(done_subs, est):
    """(percent, total) from history's per-sub seconds: progress is the share of history's time the finished subs
    account for, and the total is history's wall time scaled by how the finished subs ran against their history.
    None when the subs cannot say (no history for them, or none of the finished ones is in it)."""
    if not est or not est.subs or not done_subs:
        return None
    hist_total = sum(est.subs.values())
    known = {name: secs for name, secs in done_subs.items() if name in est.subs}
    if hist_total <= 0 or not known:
        return None
    hist_done = sum(est.subs[name] for name in known)
    share = hist_done / hist_total
    ratio = 1.0
    if share >= WEIGHT_MIN_SHARE:
        lo, hi = WEIGHT_RATIO_BOUNDS
        ratio = min(hi, max(lo, sum(known.values()) / hist_done))
    base = est.wall_s or hist_total
    return min(99, int(100 * share)), base * ratio


def _tests_figures(e, tests_done, est):
    """(percent, total) from the tests run so far against history's test count, the total blended with history's wall
    time by that progress; None without both counts, or once the count is past history's."""
    if not est or not est.tests or not tests_done or tests_done <= 0:
        return None
    frac = tests_done / est.tests
    if frac >= 1:
        return 99, None
    total = e + (1 - frac) * est.wall_s if est.wall_s else e / frac
    return min(99, int(100 * frac)), total


def eta_figures(e, k, n, est, done_subs=None, tests_done=None):  # NOSONAR python:S3776 - orchestration flow kept in one function; splitting would only scatter it
    """(percent, estimated total seconds, approx) for a running row (spec 5.2); None where nothing can be said.
    The total is None once the row has overrun it, so only elapsed shows.
    `done_subs` ({name: seconds}, the finished subs of a row whose units have uneven costs) weights the figures by
    history's per-sub seconds; failing that, `tests_done` against history's test count does; failing that, every unit
    is taken to cost the same."""
    weighted = _weighted_figures(done_subs, est) or _tests_figures(e, tests_done, est)
    if weighted:
        pct, total = weighted
        return pct, (total if total is not None and total > e else None), True
    hist_units = est.units if est else None
    if n:
        units, approx = n, False
    elif k and hist_units and k < hist_units:
        units, approx = hist_units, True
    else:
        units, approx = None, True
    if units:
        pct = min(99, int(100 * k / units))
        if k == 0:
            total = est.wall_s if est else None
            approx = True
        elif k >= units:
            return pct, None, approx
        else:
            live = e / k
            w = k / units
            rate = w * live + (1 - w) * est.rate if est and est.rate else live
            total = e + (units - k) * rate
        return pct, (total if total is not None and total > e else None), approx
    if est and est.wall_s:
        return min(99, int(100 * e / est.wall_s)), (est.wall_s if est.wall_s > e else None), True
    return None, None, False


def _pick(*choices, default):
    """The value of the first (condition, value) pair whose condition holds, else default: a flat stand-in for a
    chained conditional expression.  Every pair is evaluated up front, so pass only cheap, side-effect-free values."""
    for condition, value in choices:
        if condition:
            return value
    return default


def _step_for(seconds):
    """The coarseness the displayed estimates round to: 5s under a minute, 15s under ten, 30s above."""
    return _pick((seconds < 60, 5), (seconds < 600, 15), default=30)


def _handback_state(r):
    """The state a row reports in the handback file: fail while running, warn for an ok row that warned."""
    if r.running:
        return "fail"
    if r.status == "ok" and r.warned:
        return "warn"
    return r.status


def round_estimate(seconds, floor=0):
    """`seconds` rounded to its _step_for step, and above `floor` (the elapsed time) so a shown total never trails it."""
    step = _step_for(seconds)
    rounded = int(seconds / step + 0.5) * step
    return rounded if rounded > floor else (int(floor // step) + 1) * step


def damp_total(shown, new, e, rounded=True):
    """The estimated total to display (seconds): the one already `shown` is kept until `new` differs from it by more
    than max(15s, 10%) or the elapsed time `e` reaches it; a replacement is rounded (see round_estimate) unless
    `rounded` is off.  None when `new` is None."""
    if new is None:
        return None
    if shown is not None and e < shown and abs(new - shown) <= max(15, 0.1 * shown):
        return shown
    return round_estimate(new, e) if rounded else new


def timer_text(e, total):
    """Elapsed seconds `e` as M:SS, followed by ` / ~M:SS` when an estimated total is known."""
    return fmt_elapsed(e * 1000) + (" / ~" + fmt_elapsed(total * 1000) if total else "")


Overall = collections.namedtuple("Overall", "percent remaining lower_bound done total")


def overall_figures(elapsed, steps):  # NOSONAR python:S3776 - orchestration flow kept in one function; splitting would only scatter it
    """The whole-run figure (spec 6.2).  `elapsed` is the seconds since the session started; `steps` is a list of
    `(id, state, hist_wall_s, running)`, state one of done / running / pending (anything else is ignored) and `running`
    the `(T, e)` of 5.2 for a running step or None.  None when no step still to run has a known figure."""
    remaining, known, lower_bound, done, total = 0.0, False, False, 0, 0
    for _, state, hist, running in steps:
        if state == "done":
            done += 1
        elif state == "running":
            if running is not None:
                remaining += max(running[0] - running[1], 0)
                known = True
            else:
                lower_bound = True
        elif state == "pending":
            if hist is not None:
                remaining += hist
                known = True
            else:
                lower_bound = True
        else:
            continue
        total += 1
    if not known:
        return None
    span = elapsed + remaining
    percent = min(99, int(100 * elapsed / span)) if span > 0 else 0
    return Overall(percent, remaining, lower_bound, done, total)


def overall_percent(o):
    """`42%`, or `~42%` under a lower bound: a step still to run has no figure, so the percent is only a ceiling."""
    return f"{'~' if o.lower_bound else ''}{o.percent}%"


def overall_text(o):
    """The live region's last line: `Overall  42%  ~2:10 left  · 3 of 7 steps` (`~42%  ~2:10+ left` under a lower
    bound)."""
    plus = "+" if o.lower_bound else ""
    left = f"  ~{fmt_elapsed(o.remaining * 1000)}{plus} left" if o.remaining > 0 or o.lower_bound else ""
    return f"Overall  {overall_percent(o)}{left}  · {o.done} of {o.total} steps"


UNIT_PASS, UNIT_FAIL, UNIT_SKIP = 1, 2, 3     # bytes in a row's unit_cells; 0 is "not finished"
UNIT_RUN = 4        # only in a view built by _Row.unit_view(), never stored in unit_cells: started, not ended
UNIT_WARN = 5       # a checks unit that warned


def unit_bar(cells, total, glyphs):
    """The cells of a unit bar: exactly one per unit, each its unit's outcome (fail, in-flight, pass or skip) and
    PENDING while the unit has not started.  Never bucketed: a bar wider than the terminal wraps (see _fit_row).
    Computed on demand from `cells` (a bytearray, 0 unfinished / 1 pass / 2 fail / 3 skip / 4 in-flight), never
    stored."""
    out = []
    names = {UNIT_FAIL: "fail", UNIT_RUN: "run", UNIT_WARN: "warn", UNIT_PASS: "pass", UNIT_SKIP: "skip"}
    for i in range(max(0, total)):
        v = cells[i] if i < len(cells) else 0
        out.append(glyphs[names.get(v, "pending")])
    return out


def _totals(t):
    """A tests event's fields or a run_tool summary dict, as a (total, fail, err, skip) tuple."""
    if t is None or isinstance(t, tuple):
        return t
    if isinstance(t, list):
        return tuple(t)
    return (t["total"], t["fail"], t["err"], t["skip"])


def fmt_totals(totals, tests_mode=False, expected=None):
    """The totals text; `expected` (history's median test count) shows as `41,200 / ~83,000 tests` until the count passes it."""
    if not totals or not totals[0]:
        return "no tests run" if tests_mode else ""
    total, fail, err, _ = totals
    of = f" / ~{round(expected):,}" if expected and total < expected else ""
    return f"{total:,}{of} tests" + (f", {fail + err} failed" if fail + err else "")


def format_final(status, ms, failed_title, full_log, done=None, total=None):
    """The final row's text (after its ▶): the outcome, the steps that finished ok or warned of all the run counted
    (none without a plan), then the full log on a failure."""
    steps = f"  · {done} of {total} steps" if total else ""
    if status == "ok":
        return f"Overall  ✅ Done in {fmt_elapsed(ms)}{steps}"
    if status == "cancelled":
        return f"Overall  ⚠ Cancelled after {fmt_elapsed(ms)}{steps}"
    return ("Overall  ❌ Failed" + (f" at {failed_title}" if failed_title else "") + steps
            + (f"  · full log: {full_log}" if full_log else ""))


def final_line(block, color=False):
    """A final block as the run's last row: ▶ (cyan under colour, like the title row) and format_final's text."""
    return f"{head_mark(HEAD_MARK, color)} {format_final(*block[1:])}"


BAR_SRCS = ("sub", "row")     # unit sources that keep Maven module-bar and Setup bookkeeping (boxes, cells, poms)


class Unit:
    """One running piece of work under a step row, drawn as a line while in progress.  src says where it came from:
    sub (a parser child step: Maven module, Gradle task, Bazel target), row (a sub-row, step(..., parent=)), file (a
    pytest or Playwright test file) or script (Step.unit())."""

    def __init__(self, id, title, t0, src="sub"):  # NOSONAR python:S5806 - parameter names mirror protocol field names
        self.id = id
        self.title = title
        self.t0 = t0
        self.src = src
        self.outcomes = []      # unit_dot outcomes, in order
        self.status = None      # None while running
        self.ms = None
        self.totals = None
        self.box = None         # pass, fail or skip once granted
        self.unit_index = None  # its cell in the row's module bar once counted
        self.started = False    # a unit_start arrived for it (the in-flight signal for the module bar)
        self.goal = None        # the plugin goal Maven is running for it after its tests (gpg:sign, deploy, ...)
        self.dropped = False    # a tests-mode module that ran no tests: left out of the bar and of its total
        self.t_end = None       # when it ended, so a line kept on screen after its end stops counting
        self.tests_bar = False  # drawn as a percent bar of its tests, not a strip of dots (a concurrent run's module)
        self.expected = None    # history's median test count for it, the bar's full width; None draws the dots

    @property
    def in_progress(self):
        """Still running and not yet boxed.  Pom modules are boxed by the reactor event, so they never show here."""
        return self.status is None and self.box is None


class _Setup:
    """The run's one Setup row: a box per pom module built before the first real module of the first Maven reactor
    that has any (spec 2.1).  A trailing pom (an aggregator root built last) is not on it."""

    def __init__(self, row, ids, t0):
        self.row = row              # id of the step row that owns it
        self.ids = list(dict.fromkeys(ids))     # pom module ids, in reactor order, once each
        self.boxes = dict.fromkeys(self.ids)    # None while pending, else pass or fail
        self.t0 = t0
        self.ended = False          # every box set, or its owner row ended: the row is permanent (spec 5.4)
        self.held = False           # nested under its owner step: settled, but printed (and drawn live) only until that row ends

    @property
    def total(self):
        return len(self.ids)

    @property
    def done(self):
        return sum(1 for b in self.boxes.values() if b is not None)

    @property
    def failed(self):
        return any(b == "fail" for b in self.boxes.values())

    def add(self, ids):
        if self.ended:
            return
        for i in dict.fromkeys(ids):
            if i not in self.boxes:
                self.ids.append(i)
                self.boxes[i] = None


def setup_text(setup):
    """The Setup row's totals text."""
    return f"{setup.total} pom module{'' if setup.total == 1 else 's'}"


def setup_cells(setup, glyphs):
    return [glyphs["pending"] if setup.boxes[i] is None else glyphs[setup.boxes[i]] for i in setup.ids]


class _Row:
    """One step row."""

    def __init__(self, id, n, title, label, t0):  # NOSONAR python:S5806 - parameter names mirror protocol field names
        self.id = id
        self.n = n
        self.title = title
        self.label = label or title
        self.t0 = t0
        self.status = None      # None while running
        self.ms = None
        self.summary = None
        self.totals = None
        self.units = OrderedDict()
        self.order = []         # module ids, in the order their boxes were granted
        self.notes = []         # (level, text), held until the row ends: info ones for the screen at `all`, warn
                                # and error ones (full text) for the board log
        self.paused = False     # a pause note was attributed to it: ⏸ when ok
        self.warned = False     # a warn (or an error on a row that still ends ok) was attributed to it: ⚠ when ok
        self.detail = None      # a detail note's first line: drawn after the result, never in place of it
        self.reason = None      # the newest warn or error text's first line, cut only when drawn
        self.reason_level = None    # warn or error; an error reason is never replaced by a warn
        self.hints = []         # lines printed beneath the row when it ends failed (spec 5.1)
        self.held_failure = False   # failure text is among the hints: they print however the row ends
        self.failed_units = []  # titles of its failed units (modules, test files), in failure order, for its text
        self.size = None        # reactor size N
        self.poms = set()       # the Setup poms: built before the reactor's first real module
        self.tail = set()       # poms built after a real module: on neither the Setup row nor the bar
        self.tests_mode = False
        self.keep_units = False  # reactor bar mode: a tests-mode module with no tests keeps its cell
        self.quiet = 0          # seconds the tool has been silent, from the watchdog
        self.units_total = 0    # announced unit count (tests, files...) for the unit bar
        self.units_done = 0
        self.unit_kind = None
        self.unit_cells = bytearray()   # one byte per unit: 0 pending, 1 pass, 2 fail, 3 skip
        self.lingering = None   # the newest module to start: its line stays, past its tests and its end, until the next starts
        self.units_dropped = 0  # tests-mode modules that ran no tests, taken out of units_total (see _drop_unit)
        self.progress = None    # live progress text from the tool's own output; shown on the running row only
        self.estimate = None    # the Estimate from history, when there is one (spec 5.1)
        self.timed = False      # a time bar was drawn while it ran: the finished row keeps it, green or red
        self.shown_total = None # the estimated total last displayed, held steady by damp_total
        self.hidden = set()     # command children that are the step's own row (see Board._demote_row_child)
        self.kids = OrderedDict()   # declared sub-rows (Board._on_subrows), id -> _Row, in declaration order
        self.kid_width = 0      # the longest kid title, so their labels line up
        self.parent = None      # a sub-row: the id of the step row it hangs under
        self.index = None       # a sub-row: its cell in the parent's bar
        self.pending = False    # a sub-row declared but not started

    @property
    def running(self):
        return self.status is None

    @property
    def unbarred(self):
        """Modules that never get a cell in the module bar: the Setup poms and the trailing ones, and a step's only
        command (it is the step's own row)."""
        return self.poms | self.tail | self.hidden

    @property
    def bar_units(self):
        """Whether any unit takes part in the module bar (file and script units never do)."""
        return any(m.src in BAR_SRCS and m.id not in self.hidden for m in self.units.values())

    @property
    def units_running(self):
        """Whether any unit is still in progress (its line, not the row's progress text, is what draws)."""
        return any(m.in_progress and m.id not in self.unbarred for m in self.units.values())

    def boxes(self):
        return [self.units[m].box for m in self.order]

    def eta_inputs(self):
        """The keyword arguments eta_figures() weights a Maven row by: its finished modules' seconds, by the name
        history keys them under, and the tests run so far.  None for a row whose units are not modules."""
        if self.unit_kind != "modules":
            return {}
        prefix = f"{self.id}/"
        done = {(m.id[len(prefix):] if m.id.startswith(prefix) else m.id): m.ms / 1000
                for m in self.units.values()
                if m.src == "sub" and m.status not in (None, "skip") and m.ms is not None}
        return {"done_subs": done, "tests_done": self.totals[0] if self.totals else None}

    def unit_view(self):  # NOSONAR python:S3776 - orchestration flow kept in one function; splitting would only scatter it
        """unit_cells for drawing: the units that have started but not ended fill the cells right after the finished
        ones as UNIT_RUN, Maven modules on a module bar and test files on a file bar.  Both bars fill in finish order,
        so an in-flight unit has no cell of its own yet; this shows how many are running, not which.  Only those two
        bars have the signal (unit_start); other unit kinds (tests, tasks) never show in-flight and keep PENDING for
        what has not finished."""
        if not self.running:
            return self.unit_cells
        if self.unit_kind == "rows":        # the sub-rows now running fill their own cells, so the bar shows which
            view = bytearray(self.unit_cells)
            for k in self.kids.values():
                if k.running and not k.pending and k.index is not None and not view[k.index]:
                    view[k.index] = UNIT_RUN
            return view
        if self.unit_kind == "modules":
            running = sum(1 for m in self.units.values() if m.src in BAR_SRCS and m.started and m.status is None
                          and m.unit_index is None and not m.dropped and m.id not in self.unbarred)
            if not running and any(m.started and m.status is None and m.id in self.poms for m in self.units.values()):
                running = 1       # only a pom is in flight (the root's aggregate javadoc and reports): it has no cell, so the row shows one
        elif self.unit_kind == "files":
            running = sum(1 for m in self.units.values() if m.src == "file" and m.in_progress)
        else:
            return self.unit_cells
        view = bytearray(self.unit_cells)
        for i in range(self.units_done, min(self.units_total, self.units_done + running)):
            view[i] = UNIT_RUN
        return view


def _parent_pending():
    """JUNEAU_TERMINAL_PENDING as [(id, label)], or [] when it is unset or malformed."""
    try:
        value = json.loads(os.environ.get(PENDING_ENV) or "[]")
        return [(str(i), str(label)) for i, label in value]
    except (ValueError, TypeError):
        return []


def _parent_overall():
    """JUNEAU_TERMINAL_OVERALL as (elapsed, done, [(id, hist_wall_s or None)]), or None when it is unset or malformed."""
    try:
        value = json.loads(os.environ.get(OVERALL_ENV) or "null")
        if value is None:
            return None
        pending = [(str(i), None if hist is None else float(hist)) for i, hist in value["pending"]]
        return float(value["elapsed"]), int(value["done"]), pending
    except (ValueError, TypeError, KeyError):
        return None


def _parent_header():
    """JUNEAU_TERMINAL_HEADER as header blocks, or [] when it is unset or malformed."""
    try:
        value = json.loads(os.environ.get(HEADER_ENV) or "[]")
        return [("header", str(text), HEAD_MARK if mark == "head" else MORE_MARK) + (("cut",) if cut else ())
                for mark, text, cut in value]
    except (ValueError, TypeError):
        return []


def _first_line(text):
    """text's first line, followed by " …" when it has more (a multi-line commit message)."""
    return (text.split("\n", 1)[0].rstrip() + " …") if "\n" in text else text


class Board:
    """The run's state for the console view.  apply(kind, fields) returns the blocks that event produces."""

    def __init__(self, detail="actionable", nested=False, full_log=None, clock=time.monotonic, estimator=None):
        self.detail = detail
        self.estimator = estimator  # fn(step_id, tool, sig) -> Estimate or None, asked once when a row starts
        self.nested = nested
        self.full_log = full_log
        self.clock = clock
        self.t0 = clock()
        self.rows = OrderedDict()
        self.unit_rows = {}         # unit id -> its _Row
        self.failure_lines = set()  # stripped lines already shown by a failure event, so notes don't repeat them
        self.failed_title = None
        self.aliases = {}           # a run_tool sub-row's step id -> its parent row's id (parent=, release.py)
        self.kid_rows = {}          # a declared sub-row's id -> its _Row (Board._on_subrows): own bar, count and result
        self.setup = None           # the run's one Setup row (pom modules), owned by the first Maven row that has poms
        self.plan = None            # the planned top-level step ids, in order (spec 6), or None
        self.plan_labels = {}       # planned step id -> label, for the ones that draw a pending row
        self.run_n = None           # this run's number, from the plan event (JRM's release.py), or None
        self.dividers = []          # Divider entries: a pause (the run ends) drawn after its step
        self.handed_back = {}       # a handoff child's step id -> its status (JUNEAU_TERMINAL_HANDBACK): counted, never drawn
        self.parent_pending = _parent_pending() if nested else []     # a parent session's pending rows, (id, label)
        self.parent_overall = _parent_overall() if nested else None   # a parent session's Overall inputs (OVERALL_ENV)
        self.finished = False       # the done event arrived: nothing is pending any more
        self.shown_end = None       # the Overall figure's projected end (session seconds) last displayed, held by damp_total
        self.plan_estimates = {}    # planned step id -> history wall_s or None, asked of the estimator once per plan
        self.session_t0 = self.t0   # when the session event arrived (the Overall figure's E)

    def width(self):
        env = os.environ.get(LABEL_WIDTH_ENV, "")
        return max([int(env) if env.isdigit() else 10] + [len(r.label) for r in self.rows.values()]
                   + [len(label) for label in self.plan_labels.values()]
                   + [len(label) for _, label in self.parent_pending])

    def pending(self):
        """The pending rows, as (id, label): the labelled planned steps that have not started, in plan order, then
        a parent session's (JUNEAU_TERMINAL_PENDING) that this one has no row or pending row for.  A planned step that a
        later started one has passed over is not pending (as in overall())."""
        if self.finished:
            return []
        out = []
        if self.plan:
            started = set(self.rows) | set(self.handed_back)
            last = max((i for i, sid in enumerate(self.plan) if sid in started), default=-1)
            out = [(sid, self.plan_labels[sid]) for i, sid in enumerate(self.plan)
                   if i > last and sid in self.plan_labels and sid not in started]
        have = set(self.rows) | set(self.handed_back) | {i for i, _ in out}
        return out + [(i, label) for i, label in self.parent_pending if i not in have]

    def setup_failed(self):
        """The titles of the Setup row's failed pom modules, in reactor order."""
        if self.setup is None:
            return []
        owner = self.rows.get(self.setup.row)
        return [owner.units[i].title if owner is not None and i in owner.units else i
                for i in self.setup.ids if self.setup.boxes[i] == "fail"]

    def _end_setup(self):
        """The Setup row goes permanent, once: when every pom box is set or its owner row ends."""
        if self.setup is None or self.setup.ended:
            return []
        self.setup.ended = True
        return [("setup",)]

    def setup_nested(self):
        """True when the Setup row hangs under its owner step: a board of several steps (a plan), where a top-level Setup
        row would read as a step of its own.  A single-command board has no owner row to nest under."""
        return len(self.plan or ()) > 1

    def _setup_settled(self):
        if self.setup is not None and self.setup.total and self.setup.done == self.setup.total:
            owner = self.rows.get(self.setup.row)
            if self.setup_nested() and owner is not None and owner.running:
                if not self.setup.ended:
                    self.setup.ended = self.setup.held = True    # the line stays under its row until the row ends
                return []
            return self._end_setup()
        return []

    def _attribute(self, step_id):
        """The row a note, say, hint or failure belongs to: the step's (or its module's), else the newest running
        row."""
        if step_id:
            r = self._target(step_id) or self.unit_rows.get(step_id)
            if r is not None and r.parent is not None:
                r = self.rows.get(r.parent) or r    # a sub-row's notes and failures belong to its step's row
            if r is not None:
                return r
        return self._latest_running()

    def _hold(self, r, lines):
        """Hint lines for r, less those a failure event already showed."""
        r.hints += [line for line in lines if line.strip() not in self.failure_lines]

    def _reason(self, r, level, text):
        """A warn or error attributed to a running row: its first line is the row's reason (an error is never
        replaced by a warn), an error's other lines are hints, and the row is warned."""
        lines = text.splitlines()
        first = next((i for i, line in enumerate(lines) if line.strip()), None)
        r.warned = True
        if first is None:
            return
        if level == "error" or r.reason_level != "error":
            if level == "error" and r.reason_level == "error" and r.reason:
                self._hold(r, [r.reason])     # an older error is not lost: it joins the hints
            r.reason, r.reason_level = lines[first].strip(), level
        if level == "error":
            self._hold(r, lines[first + 1:])

    def running(self):
        return [r for r in self.rows.values() if r.running]

    def apply(self, kind, fields):
        handler = getattr(self, "_on_" + kind, None)
        return handler(fields) if handler is not None else []

    def _latest_running(self):
        running = self.running()
        return running[-1] if running else None

    def _target(self, step_id):
        """The row a step id draws on: its own, or, for a sub-row started with parent=, its parent's."""
        r = self.rows.get(step_id)
        if r is None:
            r = self.kid_rows.get(step_id)
        return r if r is not None else self.rows.get(self.aliases.get(step_id))

    def _adopt(self, step_id):
        """The row for a reactor or unit_start event.  When a sub-row's tool sends the first one, that tool's
        modules take over the parent row's bar: the boxes the row's sub-rows had (one per command) are dropped."""
        r = self._target(step_id)
        if r is not None and step_id in self.aliases and step_id in r.units:
            for sub in [m for m in r.units if m in self.aliases]:
                del r.units[sub]
                self.unit_rows.pop(sub, None)
            r.order = [m for m in r.order if m in r.units]
        return r

    def _unit(self, f, key="id", create=False, src="sub"):
        """The row and unit an event names (by f[key]); create opens a missing one, of src, with its id as its
        title."""
        r = self._target(f["step"])
        if r is None:
            return None, None
        m = r.units.get(f[key])
        if m is None and create:
            m = r.units[f[key]] = Unit(f[key], f[key], self.clock(), src)
            if m.src in BAR_SRCS:
                self.unit_rows[f[key]] = r      # file and script ids are only unique within their row
        return r, m

    @staticmethod
    def _grant(r, m, box):
        if m.box is None:
            r.order.append(m.id)
        m.box = box

    def _on_session(self, f):
        self.session_t0 = self.clock()
        if self.nested:
            return []
        # "<title>: <item> · <item>", or the bare title; then a cut line per `lines` entry, then the log lines
        head = f["title"] + (": " + " · ".join(_first_line(str(t)) for t in f["header"]) if f["header"] else "")
        return ([("header", head, HEAD_MARK)]
                + [("header", _first_line(str(t)), MORE_MARK, "cut") for t in f.get("lines", ())]
                + [("header", t, MORE_MARK) for t in f.get("header_more", ())])

    def _on_plan(self, f):
        self.plan = list(f["ids"])
        self.plan_labels = dict(f.get("labels") or {})
        self.run_n = f.get("run")
        self.dividers = [Divider(*d) for d in f.get("dividers") or ()]
        self.plan_estimates = {}
        return []

    def _on_divider(self, f):
        self.dividers = [d._replace(state=f["state"]) if d.after == f["after"] else d for d in self.dividers]
        return []

    def _move_stops(self, step_id, text):
        """A step paused at run time: the one `stops` divider moves to it, taking its text from the pause message; any
        other `stops` divider (a wrong prediction) becomes `later`.  A step with no declared divider gets one."""
        why = _first_line(str(text))[:80] or "paused"
        out, found = [], False
        for d in self.dividers:
            if d.after == step_id:
                out.append(d._replace(state="stops", text=why))
                found = True
            else:
                out.append(d._replace(state="later") if d.state == "stops" else d)
        if not found:
            out.append(Divider(step_id, why, "stops"))
        self.dividers = out

    def pending_items(self):
        """The pending region in plan order: ("row", id, label) and ("divider", Divider).  A divider shows until its
        step has ended, so one after a running step draws right under the running rows."""
        pend = dict(self.pending())
        out = []
        for sid in self.plan or ():
            r = self.rows.get(sid)
            if sid in pend:
                out.append(("row", sid, pend[sid]))
            if sid in pend or (r is not None and r.running):
                out += [("divider", d) for d in self.dividers if d.after == sid]
        planned = set(self.plan or ())
        return out + [("row", i, l) for i, l in pend.items() if i not in planned]

    def _hist_wall(self, step_id):
        """History's median wall seconds for a planned step (tool left open), or None."""
        if step_id not in self.plan_estimates:
            est = None
            if self.estimator is not None:
                try:
                    est = self.estimator(step_id, None, None)
                except Exception:
                    est = None
            self.plan_estimates[step_id] = est.wall_s if est else None
        return self.plan_estimates[step_id]

    def _overall_steps(self, now):  # NOSONAR python:S3776 - orchestration flow kept in one function; splitting would only scatter it
        """The plan's steps as overall_figures() takes them, after a parent session's (OVERALL_ENV): its done steps,
        and its pending ones that this plan and these rows do not already cover."""
        started = set(self.rows) | set(self.handed_back)
        steps = []
        if self.parent_overall is not None:
            _, done, pending = self.parent_overall
            steps = [("", "done", None, None)] * done
            steps += [(sid, "pending", hist, None) for sid, hist in pending
                      if sid not in (self.plan or ()) and sid not in started]
        last_started = max((i for i, sid in enumerate(self.plan) if sid in started), default=-1)
        for i, sid in enumerate(self.plan):
            r = self.rows.get(sid)
            if r is None and sid in self.handed_back:
                if self.handed_back[sid] != "skip":
                    steps.append((sid, "done", None, None))
                continue
            if r is None:
                if i < last_started:
                    continue                    # passed over by a later planned step
                steps.append((sid, "pending", self._hist_wall(sid), None))
            elif r.running:
                e = now - r.t0
                _, total, _ = eta_figures(e, r.units_done, r.units_total, r.estimate, **r.eta_inputs())
                total = r.shown_total = damp_total(r.shown_total, total, e)
                if total is None and r.estimate is not None:
                    total = max(r.estimate.wall_s or 0, e)      # overran its history (or has none, an alias's test count only): nothing left to add
                steps.append((sid, "running", r.estimate.wall_s if r.estimate else None,
                              (total, e) if total is not None else None))
            elif r.status != "skip":
                steps.append((sid, "done", None, None))
        return steps

    def _overall_elapsed(self, now):
        return now - self.session_t0 + (self.parent_overall[0] if self.parent_overall is not None else 0)

    def overall(self):
        """The whole-run Overall figure, or None: no plan, a nested session without its parent's (OVERALL_ENV), or
        nothing known (spec 6.2, 6.3)."""
        if not self.plan or (self.nested and self.parent_overall is None):
            return None
        # Parallel planned steps each add their remaining time, so a plan that runs steps concurrently is an overestimate.
        now = self.clock()
        elapsed = self._overall_elapsed(now)
        o = overall_figures(elapsed, self._overall_steps(now))
        if o is None or o.remaining <= 0:
            return o
        # damp the projected end like a row's total, then show what is left of it
        self.shown_end = damp_total(self.shown_end, elapsed + o.remaining, elapsed, rounded=False)
        left = max(self.shown_end - elapsed, 0)
        return o._replace(remaining=round_estimate(left) if left > 0 else left)

    def overall_handoff(self):
        """What a child session needs to carry on the Overall figure (OVERALL_ENV), or None with no plan: the seconds
        elapsed, the steps done, and the steps still pending with their history, as [id, wall_s or None]."""
        if not self.plan:
            return None
        now = self.clock()
        steps = self._overall_steps(now)
        return {"elapsed": self._overall_elapsed(now), "done": sum(1 for _, state, _, _ in steps if state == "done"),
                "pending": [[sid, hist] for sid, state, hist, _ in steps if state == "pending"]}

    def hand_back(self, outcomes):
        """Record a handoff child's outcomes, [(id, status, label)] (JUNEAU_TERMINAL_HANDBACK): Overall and the final counts
        take them, nothing draws them (the child printed its rows).  An id this Board has a row for keeps its row; the
        first failed one names the run's failure, by this Board's label for it, else the child's (never the bare id)."""
        for sid, status, label in outcomes:
            if sid in self.rows:
                continue
            self.handed_back[sid] = status
            if status == "fail" and self.failed_title is None:
                self.failed_title = self.plan_labels.get(sid) or label

    def step_counts(self, ran_only=False):
        """(done, total) for the final row, or None with no plan: the counted steps (a parent's too) that finished ok
        or warned, and all the steps Overall counts (skips are left out).  ran_only also leaves out the steps that never
        started: on a run that ended ok they were not needed (a docs build with no docs change), as a skip is not."""
        if not self.plan:
            return None
        failed = {sid for sid, r in self.rows.items() if r.status == "fail"}
        failed |= {sid for sid, status in self.handed_back.items() if status == "fail"}
        steps = self._overall_steps(self.clock())
        if ran_only:
            steps = [t for t in steps if t[1] != "pending"]
        return sum(1 for sid, state, _, _ in steps if state == "done" and sid not in failed), len(steps)

    def _on_step_start(self, f):
        kid = self.kid_rows.get(f["id"])
        if kid is not None and kid.parent == f.get("parent"):
            return self._start_kid(kid)
        parent = self.rows.get(f.get("parent"))
        if parent is not None:      # a sub-row: a box on its parent's row until its tool sends modules (_adopt)
            self.aliases[f["id"]] = parent.id
            return self._on_unit_start({"step": parent.id, "id": f["id"], "title": f["title"], "src": "row"})
        row = self.rows[f["id"]] = _Row(f["id"], f["n"], f["title"], f.get("label"), self.clock())
        if self.estimator is not None:
            try:
                row.estimate = self.estimator(f["id"], f.get("tool"), f.get("sig") or None)
            except Exception:
                row.estimate = None
        return []

    def _on_subrows(self, f):
        """Declare a step's sub-rows, [id, title, state, summary] in order: each draws as its own line under the step's row
        (pending until a child step with that id starts under it) and the step's bar counts them done over total.  A
        state other than pending is a result already known (a resume's passed JDK).  A child step under it with another
        id is not a sub-row: it behaves as before.  A second declaration replaces the first."""
        r = self.rows.get(f["step"])
        if r is None:
            return []
        for k in r.kids.values():
            self.kid_rows.pop(k.id, None)
        r.kids = OrderedDict()
        cells = bytearray()
        for i, item in enumerate(f["items"]):
            sid, title, state, summary = (list(item) + [None, None])[:4] if len(item) < 4 else item[:4]
            k = _Row(sid, 1, title, title, self.clock())
            k.parent, k.index, k.pending = r.id, i, state == "pending"
            if not k.pending:
                k.status, k.ms, k.summary = _pick((state == "fail", "fail"), (state == "skip", "skip"), default="ok"), 0, summary
                k.warned = state == "warn"
            cells.append({"pass": UNIT_PASS, "warn": UNIT_WARN, "fail": UNIT_FAIL, "skip": UNIT_SKIP}.get(state, 0))
            r.kids[sid] = k
            self.kid_rows[sid] = k
        r.kid_width = max((len(k.title) for k in r.kids.values()), default=0)
        r.unit_kind, r.units_total, r.unit_cells = "rows", len(cells), cells
        r.units_done = sum(1 for c in cells if c)
        r.estimate = estimate_for_kind(r.estimate, "rows")
        return []

    def _start_kid(self, k):
        """A declared sub-row's child step started: the row runs (again, on a retry), with a bar of its own."""
        parent = self.rows[k.parent]
        k.pending, k.status, k.ms, k.summary, k.totals, k.warned = False, None, None, None, None, False
        k.t0 = self.clock()
        k.units, k.order, k.failed_units, k.outcomes_reset = OrderedDict(), [], [], None
        parent.unit_cells[k.index] = 0
        parent.units_done = sum(1 for c in parent.unit_cells if c)
        return []

    def _end_kid(self, k, f):
        """A sub-row's child step ended: its result, and one more done on its step's bar."""
        k.status, k.ms, k.quiet, k.progress = f["status"], f["ms"], 0, None
        if f.get("summary") is not None:
            k.summary = f["summary"]
        if f.get("totals"):
            k.totals = _totals(f["totals"])
        self._close_units(k)
        parent = self.rows.get(k.parent)
        if parent is not None:
            parent.unit_cells[k.index] = {"fail": UNIT_FAIL, "skip": UNIT_SKIP}.get(k.status, UNIT_PASS)
            parent.units_done = sum(1 for c in parent.unit_cells if c)
            if k.status == "fail" and k.title not in parent.failed_units:
                parent.failed_units.append(k.title)
        return []

    def _close_units(self, r):  # NOSONAR python:S3776 - orchestration flow kept in one function; splitting would only scatter it
        """A row ended: its modules that never ended are boxed, and any unit still open is closed, so no line outlives it."""
        for m in r.units.values():   # never ended: it ran nothing we saw (close_children ends the open ones)
            if m.src in BAR_SRCS and m.box is None and m.id not in r.unbarred:
                self._grant(r, m, _pick(("fail" in m.outcomes, "fail"), (m.outcomes, "pass"), default="skip"))
                if m.box == "fail" and m.title not in r.failed_units:
                    r.failed_units.append(m.title)
        for m in r.units.values():     # still open: closed here, so no line outlives its row (no finished line)
            if m.status is None:
                m.status = "fail" if "fail" in m.outcomes or m.box == "fail" or r.status == "fail" else "ok"
                m.ms = int((self.clock() - m.t0) * 1000)
                if m.src == "file" and "fail" in m.outcomes:
                    self._fail_file(r, m)   # only a file with a failed test: an interrupted run doesn't name them all

    def _on_unit_start(self, f):  # NOSONAR python:S3776 - orchestration flow kept in one function; splitting would only scatter it
        src = f.get("src", "sub")
        r = self._adopt(f["step"]) if src in BAR_SRCS else self._target(f["step"])
        if r is not None:
            m = r.units.get(f["id"])
            if m is None or (src not in BAR_SRCS and m.status is not None):
                m = r.units[f["id"]] = Unit(f["id"], f["title"], self.clock(), src)    # new, or a closed file/script unit again
                if src == "row":
                    self._demote_row_child(r, m)
            elif src in BAR_SRCS:
                # a pom module, created by the reactor event, or a unit an orphan dot or end opened as a script unit
                m.title, m.t0, m.src = f["title"], self.clock(), src
                if m.status is not None:      # an orphan end closed it: running again
                    m.status, m.ms, m.outcomes = None, None, []
            else:
                return []       # a file or script unit already open: keep its elapsed (xdist interleaving, retries)
            m.started = True
            if src in BAR_SRCS:
                self.unit_rows[f["id"]] = r     # file and script ids are only unique within their row
                r.progress = None       # a module is running: the pre-build phase text (perform 2/3 ...) is over
                if src == "sub" and f["id"] not in r.unbarred:
                    # A module is boxed when its tests end but keeps running its later goals (gpg:sign, deploy), and
                    # under -T its end only comes with the summary: only the newest one stays drawn past its box.
                    r.lingering = m
            if f["id"] in r.poms:     # a pom has no work to wait for; under -T its end only comes with the summary
                self._setup_box(m, "pass")
                return self._setup_settled()
        return []

    def _demote_row_child(self, r, m):
        """A step's command children: the first is the step itself (no box, no line); a second makes the step a
        multi-command one, and both show (spec 2.1)."""
        kids = [u for u in r.units.values() if u.src == "row"]
        if len(kids) == 1:
            r.hidden.add(m.id)
            return
        for u in kids:
            if u.id in r.hidden:
                r.hidden.discard(u.id)
                if u.box is not None and u.id not in r.order:
                    r.order.append(u.id)

    def _on_reactor(self, f):
        """Sent at the first line (pom-tree size), again at the Reactor Build Order block and at the first Building
        line.  The module bar counts the non-pom modules; the pom modules built before the first real module go to the
        run's Setup row (spec 2.1).  A pom built after a real module (`tail`, an aggregator root) is on neither."""
        r = self._adopt(f["step"])
        if r is not None:
            r.size = f["size"]
            r.poms = set(f["poms"])
            r.tail = set(f.get("tail") or ())     # absent from an older publisher: no trailing pom
            r.tests_mode = f["tests"]
            r.keep_units = bool(f.get("keep"))
            if r.size > 0:        # a reactor of no size says nothing: the row keeps the box bar
                r.unit_kind = "modules"
                r.units_total = max(0, r.size - len(r.poms) - len(r.tail) - r.units_dropped, r.units_done)    # set, not grown: the block shrinks the tree's size
                del r.unit_cells[r.units_total:]
                r.unit_cells.extend(bytes(r.units_total - len(r.unit_cells)))
            for pom in f["poms"]:
                self._unit({"step": r.id, "module": pom}, key="module", create=True)
            if r.poms and self.setup is None and r.parent is None:     # a sub-row keeps its poms off its bar, no Setup row
                self.setup = _Setup(r.id, f["poms"], self.clock())
            elif self.setup is not None and self.setup.row == r.id:
                self.setup.add(f["poms"])
        return []

    def _setup_box(self, m, box):
        """A pom module finished: its Setup box turns green (or red)."""
        if self.setup is not None and m.id in self.setup.boxes and self.setup.boxes[m.id] != "fail":
            self.setup.boxes[m.id] = box

    def _count_unit(self, r, m, outcome):
        """A real module of a Maven row counts once toward its module bar; a later failure turns its cell red."""
        if r.unit_kind != "modules" or m.id in r.unbarred:
            return
        if m.dropped:
            if outcome != "fail":
                return
            self._undrop_unit(r, m)         # it failed after all (the build broke in it): it counts, red
        if m.unit_index is None:
            m.unit_index = r.units_done
            self._on_unit({"step": r.id, "done": r.units_done + 1, "outcome": outcome})
        elif outcome == "fail":
            self._on_unit_fix({"step": r.id, "index": m.unit_index, "outcome": "fail"})

    def _count_extra_unit(self, r, m, outcome):
        """A module outside the bar's total (a trailing pom, built after a real module) that fails still draws its red
        cell, so the bar never reads all green over a failed build."""
        if r.unit_kind != "modules" or m.unit_index is not None:
            return
        m.unit_index = r.units_done
        r.units_total += 1
        self._resize_cells(r)
        self._on_unit({"step": r.id, "done": r.units_done + 1, "outcome": outcome})

    @staticmethod
    def _resize_cells(r):
        del r.unit_cells[r.units_total:]
        r.unit_cells.extend(bytes(r.units_total - len(r.unit_cells)))

    def _drop_unit(self, r, m, force=False):
        """A tests-mode module ended having run no tests: it leaves the bar and the total instead of drawing a skip cell.
        The count of modules that will run tests is only known as modules end (--also-make pulls in many upstream
        modules with none), so the live bar starts at the reactor's size and N shrinks as those drop out.  The n/N
        and the bar therefore only ever lose cells that were never going to say anything."""
        if (r.keep_units and not force) or r.unit_kind != "modules" or m.id in r.unbarred or m.dropped \
                or m.unit_index is not None:
            return
        m.dropped = True
        r.units_dropped += 1
        r.units_total = max(r.units_done, r.units_total - 1)
        self._resize_cells(r)

    def _undrop_unit(self, r, m):
        m.dropped = False
        r.units_dropped -= 1
        r.units_total += 1
        self._resize_cells(r)

    OUTCOME_BYTE = {"pass": UNIT_PASS, "fail": UNIT_FAIL, "skip": UNIT_SKIP, "warn": UNIT_WARN}     # anything else: pass

    def _on_units(self, f):
        r = self._adopt(f["step"])
        if r is not None:
            # an explicit count replaces the total (a later, authoritative count beats an earlier estimate), but never
            # below the units already done, so no finished cell is lost
            r.units_total, r.unit_kind = max(r.units_done, f["total"] - r.units_dropped), f["kind"]
            r.estimate = estimate_for_kind(r.estimate, f["kind"])
            del r.unit_cells[r.units_total:]
            r.unit_cells.extend(bytes(r.units_total - len(r.unit_cells)))
        return []

    def _on_unit(self, f):
        r = self._adopt(f["step"])
        if r is not None:
            done = f["done"]
            if done > r.units_total:                      # more units than announced (a resend lagging, -x absent)
                self._on_units({"step": f["step"], "total": done + r.units_dropped, "kind": r.unit_kind})
            byte = self.OUTCOME_BYTE.get(f["outcome"], UNIT_PASS)
            if done > r.units_done:                       # cumulative: a jump fills every skipped unit
                r.unit_cells[r.units_done:done] = bytes([byte]) * (done - r.units_done)
            r.units_done = max(r.units_done, done)
        return []

    def _on_unit_fix(self, f):
        r = self._adopt(f["step"])
        if r is not None and 0 <= f["index"] < r.units_done:       # only a unit that has finished can be corrected
            r.unit_cells[f["index"]] = self.OUTCOME_BYTE.get(f["outcome"], UNIT_PASS)
        return []

    def _on_unit_dot(self, f):
        _, m = self._unit(f, create=True, src=f.get("src", "script"))   # an orphan with no src gets no bar
        if m is not None:
            m.outcomes.append(f["outcome"])
            r = self._target(f["step"])
            if m.src == "file" and m.status is not None and f["outcome"] == "fail":
                self._fail_file(r, m)       # a late teardown error: named, not reopened, no line
            if m.dropped and r is not None:
                self._undrop_unit(r, m)     # tests ran after all (module_tested only means "past its test phase")
                self._count_unit(r, m, self._tests_outcome(m))
        return []

    def _on_unit_bar(self, f):
        """The unit is drawn as a percent bar of its tests against history's count for it (Estimate.mod_tests)."""
        r, m = self._unit(f)
        if m is not None:
            m.tests_bar = True
            est = r.estimate
            m.expected = ((est.mod_tests or {}).get(Board._unit_key(f["step"], f["id"])) if est is not None else None)
        return []

    @staticmethod
    def _unit_key(step_id, unit_id):
        """A unit's id without its "<step>/" prefix: the key History files its figures under."""
        prefix = f"{step_id}/"
        return unit_id[len(prefix):] if unit_id.startswith(prefix) and len(unit_id) > len(prefix) else unit_id

    def _on_unit_goal(self, f):
        _, m = self._unit(f)
        if m is not None:
            m.goal = f["goal"]
        return []

    @staticmethod
    def _tests_outcome(m):
        """A tests-mode module's outcome so far: fail if any class failed, skip if it had tests and all were skipped
        (or it had none), else pass."""
        if "fail" in m.outcomes:
            return "fail"
        if m.outcomes:
            return "skip" if all(o == "skip" for o in m.outcomes) else "pass"
        if m.totals and m.totals[0]:
            return "skip" if m.totals[3] == m.totals[0] else "pass"
        return "skip"

    @staticmethod
    def _fail_file(r, m):
        """A failed file unit names its file in the row's text; a failed script unit never does (its row keeps the
        check's reason)."""
        if r is not None and m.title not in r.failed_units:
            r.failed_units.append(m.title)

    def _on_module_compiled(self, f):
        r, m = self._unit(f, key="module", create=True)
        if m is None or m.src not in BAR_SRCS:
            return []
        if m.id in r.unbarred:
            return []                 # pom modules live on the Setup row (or, trailing, nowhere), never in a bar
        if not f["ok"]:
            self._grant(r, m, "fail")
            if not r.tests_mode:
                self._count_unit(r, m, "fail")
        elif not r.tests_mode and m.box is None:
            self._grant(r, m, "pass")
            if m.started:         # a module an aggregate goal fork-compiles has not started: it counts at its own unit_end
                self._count_unit(r, m, "pass")
        return []

    def _on_module_tested(self, f):
        r, m = self._unit(f, key="module", create=True)
        if m is not None and m.src in BAR_SRCS and m.id not in r.unbarred and m.box != "fail":
            outcome = self._tests_outcome(m)
            self._grant(r, m, outcome)
            if r.tests_mode:      # under -T unit_end waits for the Reactor Summary: count the unit when its tests end
                if m.outcomes or (m.totals and m.totals[0]):
                    self._count_unit(r, m, outcome)     # all-skipped tests still count, as skip
                else:
                    self._drop_unit(r, m)
        return []

    def _on_tests(self, f):
        totals = _totals(f)
        if self._target(f["step"]) is not None:
            self._target(f["step"]).totals = totals
        elif f["step"] in self.unit_rows:
            self.unit_rows[f["step"]].units[f["step"]].totals = totals
        return []

    def _on_unit_end(self, f):  # NOSONAR python:S3776 - orchestration flow kept in one function; splitting would only scatter it
        r, m = self._unit(f, create=True, src=f.get("src", "script"))   # an orphan with no src gets no bar, as a dot's
        if m is None:
            return []
        ms = f["ms"] if f.get("ms") is not None else int((self.clock() - m.t0) * 1000)
        if m.src not in BAR_SRCS:       # a file or script unit: no bar cell, no Setup box, no finished line
            m.status, m.ms = f["status"], ms
            if m.src == "file" and (m.status == "fail" or "fail" in m.outcomes):
                self._fail_file(r, m)
            return []
        m.status, m.ms, m.t_end = f["status"], ms, self.clock()
        if f.get("totals"):
            m.totals = _totals(f["totals"])
        failed = m.status == "fail" or bool(m.totals and m.totals[1] + m.totals[2])
        if m.dropped and (m.outcomes or (m.totals and m.totals[0])):
            self._undrop_unit(r, m)         # its totals arrived late: it did run tests
        blocks = []
        if m.id in r.poms:      # a pom lives on the Setup row only, never in a bar's order
            m.box = "fail" if failed else "pass"
            was_failed = self.setup is not None and self.setup.failed
            self._setup_box(m, m.box)
            if self.setup is not None and self.setup.ended and not self.setup.held and self.setup.failed and not was_failed:
                blocks = [("setup",)]     # it went permanent green at the pom's start: print it again, red
            else:
                blocks = self._setup_settled()
        elif m.id in r.hidden:  # the step's only command: no cell of its own, but a failure still fails the row
            m.box = "fail" if failed else "pass"
            if failed and m.title not in r.failed_units:
                r.failed_units.append(m.title)
        elif m.id in r.tail:    # a trailing pom: no Setup box, no bar cell; its failure still fails the row and is named
            m.box = "fail" if failed else "pass"
            if failed and m.title not in r.failed_units:
                r.failed_units.append(m.title)
            if failed:
                self._count_extra_unit(r, m, "fail")
        elif m.status == "skip" and not failed and m.box is None and not m.outcomes and not (m.totals and m.totals[0]) \
                and UNIT_FAIL not in r.unit_cells and not r.failed_units:
            # the Reactor Summary's SKIPPED rows of a build that has not failed: modules the command never built (an
            # aggregate goal like javadoc:aggregate runs in the root alone), not units that were skipped, so they leave
            # the bar and its total rather than draw a wall of skip cells.  After a failure they stay: not run because of it.
            self._drop_unit(r, m, force=True)
        else:
            if failed:
                self._grant(r, m, "fail")
            elif m.box is None:
                self._grant(r, m, "skip" if m.status == "skip" else "pass")
            # a module already boxed red (compile or test failure) stays a failed unit when finish() closes it as skip
            failed = failed or m.box == "fail"
            if failed and m.title not in r.failed_units:
                r.failed_units.append(m.title)
            if r.tests_mode and not r.keep_units and not failed and m.unit_index is None \
                    and not (m.outcomes or (m.totals and m.totals[0])):     # reactor bar mode counts it below instead
                self._drop_unit(r, m)       # ended without ever running a test (no module_tested, or a skipped module)
            else:
                tested = r.tests_mode and (m.outcomes or (m.totals and m.totals[0]))
                if failed:
                    outcome = "fail"
                elif m.status == "skip":
                    outcome = "skip"
                elif tested:
                    outcome = self._tests_outcome(m)
                else:
                    outcome = "pass"
                self._count_unit(r, m, outcome)
        has_tests = bool(m.totals and m.totals[0])
        # finished-module lines only at modules and all: below that a failed module is in its row's text (spec 5.1)
        if self.detail in ("modules", "all") and shows_module(self.detail, failed, has_tests):
            blocks.append(("module", r, m))
        return blocks

    def _on_step_progress(self, f):
        r = self._target(f["step"])
        if r is not None:
            r.progress = f["text"]
        return []

    def _on_step_end(self, f):
        blocks = list(self._end_row(f))
        row = self.rows.get(f["id"])
        for i, d in enumerate(self.dividers):
            if d.after != f["id"] or row is None or row.status == "fail":
                continue
            if not row.paused:      # the step did not pause after all: the run did not end here
                d = self.dividers[i] = d._replace(state="passed")
            blocks.append(("divider", d, self.divider_run(d)))
        return blocks

    def divider_run(self, d):
        """The run number a not-yet-passed divider ends: run_n for the first such divider in plan order, run_n + 1 for the
        next, and so on; None when there is no run number or the divider is passed."""
        if not self.run_n or d.state == "passed":
            return None
        open_ = [x for x in self.dividers if x.state != "passed"]
        return self.run_n + open_.index(d) if d in open_ else self.run_n

    def _end_row(self, f):  # NOSONAR python:S3776 - orchestration flow kept in one function; splitting would only scatter it
        if f["id"] in self.kid_rows and f["id"] not in self.rows:
            return self._end_kid(self.kid_rows[f["id"]], f)
        if f["id"] not in self.rows and f["id"] in self.unit_rows:
            if f["id"] in self.aliases:
                self.unit_rows[f["id"]].quiet = 0     # a sub-row's tool exited: its parent row is not silent
                self.unit_rows[f["id"]].progress = None
            return self._on_unit_end({"step": self.unit_rows[f["id"]].id, "id": f["id"], "src": "row",
                                      "status": f["status"], "ms": f["ms"], "totals": f.get("totals")})
        if f["id"] not in self.rows and f["id"] in self.aliases:
            r = self._target(f["id"])   # a sub-row whose tool took over the parent's bar; the parent ends later
            if r is not None:
                r.quiet = 0     # the tool exited: nothing is silent any more
                r.progress = None
                if f.get("totals"):
                    r.totals = _totals(f["totals"])
            return []
        r = self.rows.get(f["id"])
        if r is None:
            return []
        r.status, r.ms = f["status"], f["ms"]
        r.quiet = 0     # the tool exited while silent: no quiet(0) follows
        r.progress = None
        if f.get("summary") is not None:
            r.summary = f["summary"]
        if f.get("totals"):
            r.totals = _totals(f["totals"])
        self._close_units(r)
        for k in r.kids.values():       # a sub-row that never started was skipped; one still open ends with its step
            if k.pending or k.status is None:
                k.status = _pick((k.pending, "skip"), (r.status == "fail", "fail"), default="ok")
                k.ms = 0 if k.pending else int((self.clock() - k.t0) * 1000)
                k.pending = False
                self._close_units(k)
        if r.status == "fail" and self.failed_title is None:
            self.failed_title = r.label
        blocks = []
        if self.setup is not None and self.setup.row == r.id:
            if self.setup_nested():     # under its row, as the live frame draws it
                held, self.setup.held = self.setup.held, False
                blocks = [("row", r)] + ([("setup",)] if held else self._end_setup())
            else:
                blocks = self._end_setup()
        if not blocks or blocks[0] != ("row", r):
            blocks.append(("row", r))
        if r.kids:
            blocks.append(("kids", r))
        hints = r.status not in ("ok", "skip") or r.held_failure or (r.unit_kind == "checks" and r.warned)
        shown = {line.strip() for line in r.hints} if hints else set()
        for level, text in r.notes:
            kept = [line for line in text.splitlines() if line.strip() not in self.failure_lines]
            if level == "say":
                blocks += [("text", "\n".join(kept))] if kept else []
            elif level == "info":
                blocks += [("text", f"    {_NOTE_PREFIX[level]} " + "\n      ".join(kept))] if kept else []
            else:   # the full warn or error text, for the board log only (D6), less what the hints repeat
                kept = kept[:1] + [line for line in kept[1:] if line.strip() not in shown]
                blocks += [("logonly", f"    {_NOTE_PREFIX[level]} " + "\n      ".join(kept))] if kept else []
        if hints and r.hints:
            blocks.append(("hint", r, list(r.hints)))
        return blocks

    def _on_note(self, f):
        """A warn or error note on a running row sets its reason and emits nothing (at every level: summary and
        actionable look the same on screen); an info one is held for the row's end at `all` only.  With no running
        row the note prints at once, filtered by the detail level."""
        level = f["level"]
        r = self._attribute(f.get("step"))
        if level == "pause":
            if r is not None:
                r.paused = True
                self._move_stops(r.id, f["text"])
            return []
        if level == "detail":
            line = next((x.strip() for x in f["text"].splitlines() if x.strip()), None)
            if r is not None and line:
                r.detail = line
            return []
        if r is not None and r.running:
            if level != "info":
                self._reason(r, level, f["text"])
                r.notes.append((level, f["text"]))
            elif shows_note(self.detail, level):
                r.notes.append((level, f["text"]))
            return []
        if not shows_note(self.detail, level):
            return []
        line = f"{_NOTE_PREFIX[level]} {f['text']}"
        return [("text", "    " + line if r is not None else line)]

    def _on_failure(self, f):
        """Failure text: held in the running row's hints (it prints when the row ends), else printed at once."""
        lines = f["text"].splitlines()
        new = {line.strip() for line in lines}
        self.failure_lines.update(new)
        r = self._attribute(f.get("step"))
        if r is not None and r.running:
            r.hints = [line for line in r.hints if line.strip() not in new] + lines
            r.held_failure = True
            return []
        return [("text", f["text"])]

    def _on_hint(self, f):
        """Hint lines: held on the running row (beneath it when it ends failed), else printed at once."""
        r = self._attribute(f.get("step"))
        if r is not None and r.running:
            self._hold(r, f["lines"])
            return []
        lines = [line for line in f["lines"] if line.strip() not in self.failure_lines]
        return [("hint", None, lines)] if lines else []

    def _on_say(self, f):
        """A say is a note on the running row (warn and error set its reason, info is held at `all`), else printed
        at once, filtered by the detail level."""
        level = f["level"]
        r = self._attribute(f.get("step"))
        if r is not None and r.running:
            if level != "info":
                self._reason(r, level, f["text"])
                r.notes.append((level, f["text"]))
            elif shows_note(self.detail, level):
                r.notes.append(("say", f["text"]))
            return []
        return [("text", f["text"])] if shows_note(self.detail, level) and not f.get("printed") else []

    def _on_ask(self, f):
        return [("logonly", f"{f['prompt']}{f['answer']}")]

    def _on_show(self, f):
        return [("logonly", f["text"])]

    def _on_prompt(self, f):
        return [("raw", f["text"], "prompt")]

    def _on_prompt_echo(self, f):
        return [("raw", f["text"], "echo")]

    def _on_prompt_end(self, f):  # NOSONAR python:S1172 - handler signature shared by every _on_ kind
        return [("raw", "\n", "end")]

    def _on_quiet(self, f):
        r = self._target(f["step"])
        if r is not None:
            r.quiet = f["seconds"]
        return []

    def _on_done(self, f):
        self.finished = True
        if self.nested:
            return []
        return [("final", f["status"], int((self.clock() - self.t0) * 1000), self.failed_title, self.full_log,
                 *(self.step_counts(ran_only=f["status"] == "ok") or (None, None)))]


def row_state(row):
    """running, ok, warn, paused, skip or fail (spec 5.2): fail wins; a skip is always skip; ok with a pause is
    paused, with a warn is warn."""
    if row.pending:
        return "pending"
    if row.running:
        return "running"
    if row.status == "skip":
        return "skip"
    if row.status == "ok":
        return _pick((row.paused, "paused"), (row.warned, "warn"), default="ok")
    return "fail"


def icon(state, now=0.0, color=False):
    """The glyph for a row state (or "pending"): the spinner frame for `now` while running.  color adds its SGR and
    draws ok, warn and fail as a ● of that colour."""
    if state == "running":
        glyph = SPINNER[int(now / LiveRenderer.REDRAW_SECONDS) % len(SPINNER)]
    else:
        glyph = (COLOR_ICONS if color else ICONS)[state]
    return f"{_ICON_COLORS[state]}{glyph}\x1b[0m" if color else glyph


def row_icon(row, now, color):
    """The row's icon: a spinner (cyan) while it runs, then ● (green, yellow or red) or, without
    colour, ✔ ⚠ ✗; ⊘ (dim) when skipped."""
    return icon(row_state(row), now, color)


def _failed_text(row, expected):
    """A row with failed units: `N failed: <first> [+N-1]`, or in tests mode, or for failed test files, the totals and
    `: <first> [+N-1]`."""
    names = row.failed_units[0] + (f" +{len(row.failed_units) - 1}" if len(row.failed_units) > 1 else "")
    files = row.totals and any(m.src == "file" and m.title in row.failed_units for m in row.units.values())
    totals = fmt_totals(row.totals, False, expected) if row.tests_mode or files else ""
    return f"{totals}: {names}" if totals else f"{len(row.failed_units)} failed: {names}"


TIME_BAR_CELLS = 20


def time_bar(elapsed_s, wall_s, glyphs):
    """A line bar of elapsed against history's median wall time (spec 2.3): heavy line up to and including the head cell,
    light line for the rest.  A line, not blocks, so it never reads as a per-unit bar; it never shows full while running."""
    fill, rest = glyphs["time"]
    filled = min(TIME_BAR_CELLS - 1, int(TIME_BAR_CELLS * elapsed_s / wall_s) + 1) if wall_s else 1
    return [fill] * filled + [rest] * (TIME_BAR_CELLS - filled)


def finished_time_bar(row, glyphs):
    """The line a time-barred row keeps once it ends: full width, green when it succeeded; red when it failed, with the
    heavy part reaching where it stopped."""
    if row.status == "fail":
        fill, rest = glyphs["time_fail"]
        wall = row.estimate.wall_s if row.estimate is not None else None
        filled = min(TIME_BAR_CELLS, int(TIME_BAR_CELLS * (row.ms or 0) / 1000 / wall)) if wall else 0
        return [fill] * filled + [rest] * (TIME_BAR_CELLS - filled)
    return [glyphs["time_ok"][0]] * TIME_BAR_CELLS


def row_text(row, glyphs, now, pending=False):  # NOSONAR python:S3776 - orchestration flow kept in one function; splitting would only scatter it
    """A step row as (cells, count, text, elapsed, cut): its bar's cells (None when it has no bar), the count and
    percent after the bar, one text (the failed modules, else the reason, else the summary or totals), the elapsed
    time, and whether text may be cut to fit (a reason or failed-module text).  Elapsed is empty under a second, so
    instant rows (Install) show none."""
    cells, parts = None, []
    # A module row can carry a unit bar too, hence the `row.bar_units` test below.  A unit bar's PENDING cells also
    # show on a finished row whose units did not all report.
    unreported = not row.running and row.unit_kind == "modules" and not row.units_done
    # A finished module bar that never counted a unit (a -q build sends no module events) shows no bar at all.
    # A running reactor of one barred module has nothing to count (no module-start event): it shows one in-flight
    # cell and a fixed 0/1 count, and the percent comes from the tests run against history's expected count instead.
    single = row.running and row.unit_kind == "modules" and row.units_total + row.units_dropped == 1 \
        and not row.units_done
    if single:
        cells = [glyphs["run"]]
        parts.append("0/1")
    elif not unreported and (row.bar_units or row.size or row.units_total or row.unit_kind == "modules"):
        if row.unit_kind:
            cells = unit_bar(row.unit_view(), row.units_total, glyphs)
            parts.append(f"{row.units_done}/{row.units_total}")
        else:
            cells = [glyphs[b] for b in row.boxes()]
            if pending and row.size:
                cells += [glyphs["pending"]] * max(0, row.size - len(row.order))
            parts.append(f"{len(row.order)}/{row.size}" if row.size else str(len(row.order)))
    ms = row.ms if row.ms is not None else int((now - row.t0) * 1000)
    elapsed = fmt_elapsed(ms) if ms >= 1000 else ""
    time_based = cells is None and row.running and row.estimate is not None and bool(row.estimate.wall_s) \
        and not row.bar_units and not row.unit_kind
    if time_based:
        row.timed = True
        cells = time_bar(ms / 1000, row.estimate.wall_s, glyphs)
    if cells is None and row.timed and not row.running and row.status in ("ok", "warn", "fail"):
        cells = finished_time_bar(row, glyphs)
    if row.running and row.estimate is not None:
        run, hist = (row.totals[0] if row.totals else 0), row.estimate.tests
        if row.unit_kind == "files" and hist and 0 < run < hist:
            # a file bar moves in file-sized steps: the percent and total follow the tests run, at a per-test rate
            est = row.estimate._replace(rate=row.estimate.wall_s / hist if row.estimate.wall_s else None)
            pct, total, _ = eta_figures(ms / 1000, run, hist, est)
            approx = True           # hist is history's median, not an announced count
        elif row.unit_kind == "files" and hist and run >= hist:
            # past history's count the tests said ~99%: hold it there rather than drop back to the file percent
            pct, total, _ = eta_figures(ms / 1000, row.units_done, row.units_total, row.estimate)
            pct, approx = max(pct or 0, 99), True
        else:
            pct, total, approx = eta_figures(ms / 1000, row.units_done, row.units_total, row.estimate,
                                             **row.eta_inputs())
        if single:
            total, approx = (row.estimate.wall_s if row.estimate.wall_s and row.estimate.wall_s > ms / 1000
                             else None), True
            if row.totals and row.estimate.tests:
                pct = min(99, int(100 * row.totals[0] / row.estimate.tests))
            elif row.estimate.wall_s:
                pct = min(99, int(100 * ms / 1000 / row.estimate.wall_s))
            else:
                pct = None
        total = row.shown_total = damp_total(row.shown_total, total, ms / 1000)
        if pct is not None and ms >= 1000:
            parts.append(("~" if approx else "") + f"{pct}%")
        if elapsed:
            elapsed = timer_text(ms / 1000, total)
    expected = row.estimate.tests if row.running and row.estimate is not None else None
    cut = True
    if row.failed_units:
        text = _failed_text(row, expected)
    elif row.reason:
        text = row.reason
    else:
        cut = False
        totals = fmt_totals(row.totals, row.tests_mode and not row.running, expected)
        # a step's own summary ("staged in repo") goes after the totals its command row reported, not in place of them
        if row.summary is None:
            text = totals
        elif row.totals and row.totals[0] and row.summary and row.summary != totals:
            text = f"{totals} · {row.summary}"
        else:
            text = row.summary
        if row.status == "skip" and text and text.startswith("(") and text.endswith(")"):
            text = text[1:-1]       # "⊘ Install    done by Tests"
        if row.detail:
            text = f"{text}  {row.detail}" if text else row.detail
    return cells, "  ".join(parts), text or "", elapsed, cut


def kid_lines(row, glyphs, now, cols, color=False):  # NOSONAR python:S3776 - orchestration flow kept in one function; splitting would only scatter it
    """A step's declared sub-rows (Board._on_subrows) as lines under its row, in declaration order: a dim ○ and the title
    while pending, else the icon, the title, the sub-row's own bar and count, its result and its elapsed time.  Each is
    laid out like a step row, indented four columns.  cols None is the plain form: the parts joined by two spaces, no
    flush-right elapsed (the log and a non-TTY screen)."""
    out = []
    for k in row.kids.values():
        if k.pending:
            line = f"    {icon('pending', now, color)} {k.title}"
            out.append(f"\x1b[2m{line}\x1b[0m" if color else line)
            continue
        cells, count, text, elapsed, cut = row_text(k, glyphs, now, True)
        label = f"    {icon(row_state(k), now, color)} {k.title.ljust(row.kid_width)}"
        if cut and text and cols is not None:
            used = _vlen(label) + (2 + len(cells) if cells is not None else 0) + (2 + _vlen(count) if count else 0)
            text = _cut_text(text, cols - (len(elapsed) + 2 if elapsed else 0) - used - 2)
        rest = "  ".join(p for p in (count, text) if p)
        if k.running and k.progress and not k.units_running:
            rest = f"{rest} · {k.progress}" if rest else k.progress
        if cols is None:
            out.append("  ".join(p for p in (label, "".join(cells) if cells is not None else "", rest, elapsed) if p))
            continue
        out += _fit_row(label, cells, rest, elapsed, cols, wrap=bool(k.unit_kind)).split("\n")
    return out


def row_cells(row, glyphs, now, pending=False):
    """A step row as (cells, rest, elapsed): its bar's cells (None when it has no bar), the count and text after the
    bar (row_text), and the elapsed time."""
    cells, count, text, elapsed, _ = row_text(row, glyphs, now, pending)
    return cells, "  ".join(p for p in (count, text) if p), elapsed


def row_parts(row, glyphs, now, pending=False):
    """A step row as (text, elapsed)."""
    cells, rest, elapsed = row_cells(row, glyphs, now, pending)
    return ("  ".join(p for p in ("".join(cells), rest) if p) if cells is not None else rest), elapsed


def row_label(row, width, now, color=False):
    """The row's label column: its icon, a space and the label padded to width."""
    return f"{row_icon(row, now, color)} {row.label.ljust(width)}"


def head_mark(mark, color=False):
    """mark as drawn in the icon column: HEAD_MARK cyan (the running spinner's colour) and MORE_MARK dim when colour is on."""
    if color and mark == HEAD_MARK:
        return f"{_ICON_COLORS['running']}{mark}\x1b[0m"
    if mark == MORE_MARK:
        return f"\x1b[2m{MORE_GLYPH}\x1b[0m" if color else MORE_GLYPH
    return mark


def header_lines(block, cols, color=False, live=False):
    """A header block's lines.  ("header", text) is the text as is; ("header", text, mark) puts mark in the icon
    column, dim when it is MORE_MARK.  A fourth field ("cut") marks a `lines` entry.  On the live screen (live) the
    title row and the cut rows are cut to cols with an ellipsis, so each costs one line; elsewhere the title row
    word-wraps at cols with a two-space hanging indent.  The log rows never wrap or cut (in a toolkit pane, TMUX_PANE_RUN_ID set, they are cut to the width with an ellipsis), so a path stays on its
    `tail -f` line."""
    if len(block) < 3:
        return [block[1]]
    text, mark = block[1], block[2]
    shown = head_mark(mark, color)
    if live and (mark == HEAD_MARK or len(block) > 3):
        room = cols - 2
        return [f"{shown} {text if _vlen(text) <= room else _vcut(text, max(0, room - 1)) + '…'}"]
    if mark != HEAD_MARK:
        return [f"{shown} {text}"]
    lines = [""]
    for word in text.split(" "):
        if lines[-1] and _vlen(lines[-1]) + 1 + _vlen(word) > cols - 2:
            lines.append(word)
        else:
            lines[-1] = f"{lines[-1]} {word}" if lines[-1] else word
    return [f"{shown} {lines[0]}"] + ["  " + line for line in lines[1:]]


def pending_line(label, color=False):
    """A planned step that has not started: a dim ○ and its label."""
    return f"\x1b[2m○ {label}\x1b[0m" if color else f"○ {label}"


def divider_lines(d, run_n, color=False, cols=60, rule="═"):
    """A pause divider's lines: passed `✔ run ended: why` (green), this run's stop `■ run N stops here: why` between
    double rules (cyan), a later one dim `run M stops here: why` (numbered in plan order after this run's stop).  A passed
    one carries no run number (spec 2.2); run_n None drops the numbers."""
    if d.state == "passed":
        lines, code = [f"{ICONS['ok']} run ended: {d.text}"], "32"
    elif d.state == "stops":
        head = f"{STOP_MARK} run {run_n} stops here: {d.text}" if run_n else f"{STOP_MARK} run stops here: {d.text}"
        bar = rule * max(1, min(cols, 60))
        lines, code = [bar, head, bar], "36"
    else:
        lines, code = [f"run {run_n} stops here: {d.text}" if run_n else f"run ends: {d.text}"], "2"
    return [f"\x1b[{code}m{ln}\x1b[0m" for ln in lines] if color else lines


def elide_pending(pend, room, color=False):
    """The pending lines that fit in room; when some do not, the last of room is a dim `... N more steps` (dividers cut
    are not counted).  Running rows are never dropped for them."""
    if len(pend) <= room:
        return [ln for ln, _ in pend]
    if room < 1:
        return []
    hidden = sum(1 for _, is_step in pend[room - 1:] if is_step)
    if not hidden:
        return [ln for ln, _ in pend[:room]]
    tail = f"... {hidden} more step{'s' if hidden != 1 else ''}"
    return [ln for ln, _ in pend[:room - 1]] + [f"\x1b[2m{tail}\x1b[0m" if color else tail]


def module_line(mod, glyphs, now):
    ms = mod.ms if mod.ms is not None else int((now - mod.t0) * 1000)
    tests = fmt_totals(mod.totals)
    return f"    {glyphs[mod.box or 'pass']} {mod.title}  {fmt_elapsed(ms)}" + (f"  {tests}" if tests else "")


def hint_lines(block):
    """A hint block's lines: indented under the row's label when it belongs to a row, else as given."""
    _, row, lines = block
    return [("    " + line if row is not None else line) for line in lines]


def setup_line(board, glyphs, cols=None, now=0.0, color=False):
    """The Setup row as a line: its icon (a spinner until every pom box is set or its owner ends, then ● or, without colour, ✔ or ✗), the
    label column, one box per pom module, and the totals text or, when a pom failed, `N failed: <pom>`."""
    label, cells, text = setup_parts(board, glyphs, now, color)
    if cols is None:
        return label + "  " + "".join(cells) + "  " + text
    return _fit_row(label, cells, text, "", cols)


def setup_parts(board, glyphs, now=0.0, color=False):
    """The Setup row's label column, boxes and text, as setup_line lays them out."""
    setup = board.setup
    state = _pick((not setup.ended, "running"), (setup.failed, "fail"), default="ok")
    label = ("    " if board.setup_nested() else "") + f"{icon(state, now, color)} {'Setup'.ljust(board.width())}"
    failed = board.setup_failed()
    if failed:
        more = f" +{len(failed) - 1}" if len(failed) > 1 else ""
        text = f"{len(failed)} failed: {failed[0]}{more}"
    else:
        text = setup_text(setup)
    return label, setup_cells(setup, glyphs), text


def _cut_text(text, room, minimum=12):
    """text cut with an ellipsis to fit room columns, but never below minimum (the bar gives way after that)."""
    if _vlen(text) <= room:
        return text
    keep = max(room, min(minimum, _vlen(text)))
    return _vcut(text, max(0, keep - 1)) + "…" if keep >= 1 else ""


class PlainRenderer:
    """Prints each block once, when it happens.  The screen form on a non-TTY console, and the board log."""

    def __init__(self, write, glyphs=None, heartbeat=False, log=False, clock=time.monotonic):
        self.write = write
        self.glyphs = glyphs or PLAIN_GLYPHS
        self.heartbeat = heartbeat
        self.log = log
        self.clock = clock
        self.last_beat = clock()
        self.prompting = False      # the last write left a watchdog prompt's partial line (Console._close_screen)

    def _write(self, text):
        self.write(text)
        self.prompting = not text.endswith("\n")

    def render(self, board, blocks):
        for block in blocks:
            kind = block[0]
            if kind == "header":
                cols = shutil.get_terminal_size((120, 24)).columns - 1
                self._write("".join(line + "\n" for line in header_lines(block, cols)))
            elif kind == "text":
                self._write(block[1] + "\n")
            elif kind == "row":
                text, elapsed = row_parts(block[1], self.glyphs, self.clock())
                label = row_label(block[1], board.width(), self.clock())
                self._write("  ".join(p for p in (label, text, elapsed) if p) + "\n")
            elif kind == "divider":
                self._write("".join(ln + "\n" for ln in divider_lines(block[1], block[2], rule="=")))
            elif kind == "setup":
                self._write(setup_line(board, self.glyphs) + "\n")
            elif kind == "hint":
                self._write("".join(line + "\n" for line in hint_lines(block)))
            elif kind == "module":
                self._write(module_line(block[2], self.glyphs, self.clock()) + "\n")
            elif kind == "kids":
                self._write("".join(ln + "\n" for ln in kid_lines(block[1], self.glyphs, self.clock(), None)))
            elif kind == "raw":
                self._write(block[1])
            elif kind == "logonly" and self.log:
                self._write(block[1] + "\n")
            elif kind == "final":
                self._write(final_line(block) + "\n")

    def tick(self, board):
        now = self.clock()
        if not self.heartbeat or now - self.last_beat < HEARTBEAT_SECONDS:
            return
        self.last_beat = now
        running = board.running()
        if not running:
            return
        totals = [r.totals for r in running if r.totals]
        total = sum(t[0] for t in totals)
        failed = sum(t[1] + t[2] for t in totals)
        k = sum(1 for r in running for m in r.units.values()
                if m.src in BAR_SRCS and m.in_progress and m.id not in r.unbarred)
        overall = board.overall()
        plus = "+" if overall and overall.lower_bound else ""
        figure = (f" · {overall_percent(overall)} · ~{fmt_elapsed(overall.remaining * 1000)}"
                  f"{plus} left") if overall else ""
        self._write(f"… {total:,} tests, {failed} failed · {k} module{'' if k == 1 else 's'} running  "
                    f"{fmt_elapsed((now - board.t0) * 1000)}{figure}\n")

    def pause(self):
        """Nothing is drawn in place, so there is nothing to clear."""

    def resume(self):
        """Nothing is drawn in place, so there is nothing to redraw."""

    def close(self):
        """Nothing is drawn in place, so there is nothing to clear."""


_ANSI = re.compile(r"\x1b\[[0-9;?]*[A-Za-z]")


def _cw(ch):
    """Columns a character takes: East Asian wide and fullwidth characters take two."""
    return 2 if unicodedata.east_asian_width(ch) in ("W", "F") else 1


def _vlen(text):
    """Visible width in columns: escapes take none, wide characters two."""
    return sum(_cw(ch) for ch in _ANSI.sub("", text))


def _vcut(text, n):
    """The first n visible columns, keeping escapes, with colour reset if there was any.  A wide character that would
    straddle column n is left out."""
    out, seen, i = [], 0, 0
    while i < len(text) and seen < n:
        m = _ANSI.match(text, i)
        if m:
            out.append(m.group())
            i = m.end()
            continue
        w = _cw(text[i])
        if seen + w > n:
            break
        out.append(text[i])
        seen += w
        i += 1
    return "".join(out) + ("\x1b[0m" if "\x1b[" in text else "")


def fit_view(lines, budget, columns):
    """The last budget physical lines of the board: a board taller than the pane has its top rows scrolled out of view,
    and they come back as it shrinks; nothing is folded or merged to make it fit.  lines are (text, wraps) pairs: a
    wrapping (log) line costs ceil(width / columns) lines and is left out whole when only part of it would fit; every
    other line is already cut and costs one."""
    out, room = [], budget
    for text, wraps in reversed(lines):
        cost = max(1, -(-_vlen(text) // columns)) if wraps else 1
        if cost > room:
            break
        out.append(text)
        room -= cost
    return out[::-1]


def _lay(spec, cols):
    """A transcript entry's lines at cols, from the spec LiveRenderer._entry read when it arrived."""
    kind, data = spec
    if kind == "row":
        return LiveRenderer._lay_row(data, cols).split("\n")
    if kind == "setup":
        label, cells, text = data
        return [_fit_row(label, cells, text, "", cols)]
    return data


def _fit(left, right, cols):
    """left, then right flush with column cols; left is cut with an ellipsis when both don't fit."""
    room = cols - (len(right) + 2 if right else 0)
    if _vlen(left) > room:
        left = _vcut(left, max(0, room - 1)) + "…"
    return left + " " * max(2, cols - _vlen(left) - len(right)) + right if right else left


def _fit_row(label, cells, rest, elapsed, cols, wrap=False):  # NOSONAR python:S3776 - orchestration flow kept in one function; splitting would only scatter it
    """A step row fitted to cols.  When it is too wide the bar gives way first, keeping its newest cells behind an
    ellipsis, so the label, count, totals and elapsed survive; only a row too wide even then is cut from the right.
    With wrap (a unit bar, one cell per unit) the bar never gives way: the cells fill rows of cols minus the bar's
    column, each row starting at that column, and the count and elapsed follow the leftover cells on the last row.  When
    they don't fit there, the count and elapsed take a line of their own under the bar, indented to the bar's column;
    that line is cut with "…" when it is too wide even alone, so the bar and the elapsed stay whole.
    The "M:SS / ~M:SS" timer shortens to "M:SS" on whichever line carries it.  The result holds several lines joined by
    "\n"."""
    full = elapsed
    if " / ~" in elapsed:       # the "M:SS / ~M:SS" timer gives way to plain elapsed when even the bare row won't fit
        bare = _vlen(label + ("  " + rest if rest else "")) + len(elapsed) + 2
        if bare > cols:
            elapsed = elapsed.split(" / ~")[0]
    if cells is not None:
        tail = "  " + "".join(cells) + "  " + rest
    elif rest:
        tail = "  " + rest
    else:
        tail = ""
    line = label + tail
    if cells is None or _vlen(line) <= cols - (len(elapsed) + 2 if elapsed else 0):
        return _fit(line, elapsed, cols)
    if wrap and cols - (_vlen(label) + 2) >= 1:
        indent = _vlen(label) + 2
        per = cols - indent
        rows = [cells[i:i + per] for i in range(0, len(cells), per)]
        lines = [label + "  " + "".join(rows[0])] + [" " * indent + "".join(r) for r in rows[1:]]
        plain = full.split(" / ~")[0]
        for timer in (full, plain):
            tail = lines[-1] + "  " + rest
            if _vlen(tail) + (len(timer) + 2 if timer else 0) <= cols:
                lines[-1] = _fit(tail, timer, cols)
                return "\n".join(lines)
        text = " " * indent + rest
        timer = full if _vlen(text) + len(full) + 2 <= cols else plain
        return "\n".join(lines + [_fit(text, timer, cols)])
    room = cols - (len(elapsed) + 2 if elapsed else 0) - _vlen(label + "    " + rest)
    if room < 2:
        return _fit(line, elapsed, cols)
    return _fit(label + "  …" + "".join(cells[len(cells) - (room - 1):]) + "  " + rest, elapsed, cols)


def _in_toolkit_pane():
    """True in a pane tmux-pane.sh opened (it sets TMUX_PANE_RUN_ID): the pane is resized on its own, so a log row is cut to
    the width with an ellipsis, as every other live line is, instead of wrapping onto rows that a resize would lay out again.
    The record printed at the end still holds the whole path."""
    return bool(os.environ.get("TMUX_PANE_RUN_ID"))


def terminal_size():
    """shutil.get_terminal_size() with Python 3.11's fallback: before 3.11 a terminal that reports no size (a fresh PTY,
    Docker, a CI agent) yields 0 columns or lines instead of 80x24."""
    size = shutil.get_terminal_size()
    return os.terminal_size((size.columns or 80, size.lines or 24))


# Known limitations: (1) the frame's top lines that a narrowing pushes into the terminal's scrollback (see above _up)
# stay there as a stale, rewrapped copy: no redraw reaches scrollback, and erasing it (ESC[3J) would erase the user's
# own history with it.  (2) Output that bypasses this renderer (a stray print or a child writing to the tty) moves the
# cursor without updating widths, so the whole frame above it goes stale until close(): every frame line is redrawn from
# a wrong origin, not just the last one.  Child output goes through the event pipe or the pause()/passthrough paths for
# this reason.
class LiveRenderer:
    """The live view: one frame — the session header, the transcript of finished blocks, then the running rows,
    pending rows and Overall — redrawn in place at most once per REDRAW_SECONDS, of which fit_view keeps the last
    lines that fit the terminal's rows minus 2.  Nothing reaches scrollback while the frame is live; pause() and close() print the header
    and the whole transcript there, uncut."""

    REDRAW_SECONDS = 0.1

    def __init__(self, write, size=terminal_size, clock=time.monotonic, color=True, sticky=(), above=()):
        self.write = write
        self.size = size
        self.clock = clock
        self.color = color
        self.glyphs = COLOR_GLYPHS if color else NO_COLOR_GLYPHS
        self.dots = COLOR_DOT_GLYPHS if color else DOT_GLYPHS     # one per test class on a module's sub-lines
        self.header = []            # this session's header blocks
        self.sticky = list(sticky)  # a parent session's header blocks, shown while this one has none (nested)
        self.header_printed = False
        self.transcript = list(above)   # (kind, spec): finished blocks, read once when they arrive (see _entry)
        self.above = len(above)     # the first entries are a parent's (a handoff): drawn, never printed nor handed back
        self.cut = None             # (cols, [lines cut to cols, one list per transcript entry]); None after an insert
        self.widths = []            # display width of each frame line on screen, for the cursor-up count
        self.partial = 0            # display width of a prompt's partial line under the frame
        self.height = 0             # lines of the frame now on screen (kept for callers and tests)
        self.last_frame = None
        self.last_size = None
        self.last_draw = None
        self.paused = False
        self.prompting = False      # a watchdog prompt's partial line is on screen
        self.cursor_hidden = False
        self.homed = False          # the frame is drawn from the top of the screen (see above _up)
        self.closed = False         # after close() blocks print at once, and nothing redraws
        self.board = None
        self.flushed = 0            # blocks of the last render() call already taken (Console._fallback)
        self.prompt_at = 0          # the transcript position a prompt joins when its line ends
        self.prompt_text = ""       # the prompt and its echo, as written under the frame

    def render(self, board, blocks):
        self.board = board
        self.flushed = 0
        for i, block in enumerate(blocks):
            kind = block[0]
            if kind == "raw":
                self._raw(block)                    # Task 10
            elif self.closed:
                self.write("".join(self._tint(line) + "\n" for line in self._block_lines(block, self._cols())))
            elif kind == "header":
                self.header.append(block)
            else:
                self.transcript.append((kind, self._entry(block)))
            self.flushed = i + 1
        self._draw(force=bool(blocks))

    def _cols(self):
        return self.size().columns - 1

    def _entry(self, block):
        """A finished block's spec for _lay, read now, once: setup and module lines read the clock and board.setup,
        which move on, and a row keeps the label column it finished with when a longer label starts later.  A row and
        a Setup line keep their parts, not their lines, so a resize lays them out again at the new width (the elapsed
        time flush right, a bar that gives way); every other block is the same at any width.  A spec is plain data, so
        a handoff can pass it to a nested session and back (RECORD_ENV)."""
        kind = block[0]
        if kind == "row":
            return ("row", self._row_parts(self.board, block[1]))
        if kind == "setup":
            return ("setup", setup_parts(self.board, self.glyphs, self.clock(), self.color))
        return ("lines", self._block_lines(block, self._cols()))

    def _block_lines(self, block, cols, live=False):
        """A finished block's lines, as scrollback prints them (live cuts the header's title and cut lines)."""
        kind = block[0]
        if kind == "header":
            return header_lines(block, cols, self.color, live=live)
        if kind == "divider":
            return divider_lines(block[1], block[2], self.color, cols)
        if kind == "text":
            return block[1].split("\n")
        if kind == "row":
            return self._row(self.board, block[1], cols).split("\n")
        if kind == "setup":
            return [setup_line(self.board, self.glyphs, cols, self.clock(), self.color)]
        if kind == "hint":
            return hint_lines(block)
        if kind == "module":
            return [module_line(block[2], self.glyphs, self.clock())]
        if kind == "kids":
            return kid_lines(block[1], self.glyphs, self.clock(), cols, self.color)
        if kind == "final":
            return [final_line(block, self.color)]
        return []

    def _raw(self, block):
        """A watchdog prompt: the frame stays above it (or clears when the prompt would not leave it a line), the
        prompt and its echo are written under it, and nothing redraws until the line ends; then the prompt joins the
        transcript where it started, ahead of the rows that finished while it was up.  A block without a role (an older
        sender) is a prompt; an echo with no prompt up starts one, and an end with no prompt up is dropped, so neither
        writes under the frame unaccounted.

        Not handled: an echo that scrolls the terminal (a prompt on the bottom row) pushes the frame's top lines into
        scrollback, where the next redraw cannot reach them, so a stale copy of them stays there; the cursor-up cap
        (rows - 1) keeps the redraw itself on screen."""
        text = block[1]
        role = block[2] if len(block) > 2 else "prompt"
        if not self.prompting:
            if role == "end":
                return
            self._start_prompt(text)
        else:
            self.write(text)
            self.prompt_text += text
            self._advance(text)
        if role == "end" or text.endswith("\n"):
            self._end_prompt()
            self.flushed += 1       # the text is on screen: a failing redraw must not make _fallback write it again
            self._draw(force=True)

    def _start_prompt(self, text):
        self.prompt_at, self.prompt_text = len(self.transcript), ""
        size = self.size()
        k = sum(max(1, -(-_vlen(line) // size.columns)) for line in text.split("\n"))
        if k >= size.lines - 3:
            self._clear()
        else:
            self._draw(force=True, reserve=k)
        self.prompting = True
        self._show_cursor()         # the user types at the prompt; the next _draw hides it again
        self.write(text)
        self.prompt_text = text
        self._advance(text)

    def _advance(self, text):
        """Account for text written under the frame: each newline closes a line of the partial's width."""
        for ch in text:
            if ch == "\n":
                self.widths.append(self.partial)
                self.partial = 0
            elif ch != "\r":
                self.partial += _cw(ch)

    def _end_prompt(self):
        """The prompt's line is over: end it with a newline if nothing has (close() and dump() reach here mid-line,
        as on Ctrl-C at the prompt), count it, and record the prompt in the transcript where it started.
        Counting an unended partial as a whole line would move the next cursor-up one line too far, erasing the line
        above the frame."""
        if not self.prompt_text.endswith("\n"):
            self.write("\n")
            self._advance("\n")
        self.prompting = False
        text = self.prompt_text.rstrip("\n")
        if text:
            lines = text.split("\n")
            self.transcript.insert(self.prompt_at, ("text", ("lines", lines)))
            self.cut = None         # the cut cache is by position; an insert shifts it
        self.prompt_text = ""

    def _row(self, board, r, cols, pending=False):
        return self._lay_row(self._row_parts(board, r, pending), cols)

    def _row_parts(self, board, r, pending=False):
        """What _lay_row needs of a row, read now: none of it depends on the width."""
        now = self.clock()
        cells, count, text, elapsed, cut = row_text(r, self.glyphs, now, pending)
        label = row_label(r, board.width(), now, self.color)
        quiet = f" · quiet {r.quiet}s" if pending and r.quiet else ""
        progress = (r.progress if r.running and r.progress
                    and (not r.unit_kind or (r.unit_kind in ("checks", "modules") and not r.units_running)) else None)
        return label, cells, count, text, elapsed, cut, quiet, progress, bool(r.unit_kind)

    @staticmethod
    def _lay_row(parts, cols):
        label, cells, count, text, elapsed, cut, quiet, progress, wrap = parts
        if cut and text:    # a reason gives way (cut with …) before the bar does
            used = _vlen(label) + (2 + len(cells) if cells is not None else 0) + (2 + _vlen(count) if count else 0)
            text = _cut_text(text, cols - (len(elapsed) + 2 if elapsed else 0) - used - 2)
        rest = "  ".join(p for p in (count, text) if p) + quiet
        if progress:
            rest = f"{rest} · {progress}" if rest else progress
        return _fit_row(label, cells, rest, elapsed, cols, wrap=wrap)

    def frame(self, cols, columns, budget):
        """The frame's lines for a cols-wide pane of budget lines (columns is the terminal width a log line wraps
        at)."""
        board = self._header_lines(cols) + [(line, False) for line in self._transcript_lines(cols)]
        return fit_view(board + [(line, False) for line in self.region(self.board, cols)], budget, columns)

    def _header_lines(self, cols):
        """The header as (text, wraps) pairs, its title first: a log line (Board, Output, Cancel) wraps, every other
        line is cut.  Empty once a pause has printed it into scrollback (a nested session never does, so its sticky header stays)."""
        title, head = [], []
        for block in [] if self.header_printed else self.header or self.sticky:
            text = header_lines(block, cols, self.color, live=True)[0]
            if len(block) > 2 and block[2] == HEAD_MARK and not title:
                title = [(text, False)]
            elif len(block) <= 3 and _in_toolkit_pane():
                head.append((text if _vlen(text) <= cols else _vcut(text, max(0, cols - 1)) + "…", False))
            else:
                head.append((text, len(block) <= 3))
        return title + head

    def _transcript_lines(self, cols):
        """The transcript's lines but the final block's, each cut to cols with an ellipsis, once per entry and width
        (self.cut), so a tick costs a pass over cached lists, not a re-render of the transcript; a new width lays each
        entry out again from what it read on arrival."""
        def cut(line):
            return line if _vlen(line) <= cols else _vcut(line, max(0, cols - 1)) + "…"

        if self.cut is None or self.cut[0] != cols:
            self.cut = (cols, [])
        done = self.cut[1]
        for _, spec in self.transcript[len(done):]:
            done.append([cut(line) for line in _lay(spec, cols)])
        return [line for (kind, _), lines in zip(self.transcript, done) if kind != "final" for line in lines]

    def tick(self, board):
        self.board = board
        self._draw()

    def region(self, board, cols, max_lines=None):  # NOSONAR python:S3776 - orchestration flow kept in one function; splitting would only scatter it
        """The running rows in start order (each with its Setup row when it owns the running Setup, its current-file
        line and a line per running unit), the pending rows in plan order and the Overall line; with max_lines, only
        the last max_lines of them, as fit_view keeps them."""
        running = board.running()
        now = self.clock()
        current = {r.id: "    " + _vcut(r.progress, max(1, cols - 4)) for r in running
                   if r.progress and r.unit_kind in ("tests", "files") and not r.units_running}   # no unit line to show
        setup_running = (board.setup is not None and (not board.setup.ended or board.setup.held)
                         and any(r.id == board.setup.row for r in running))
        out = []
        for r in running:
            nested = setup_running and board.setup.row == r.id and board.setup_nested()
            if setup_running and board.setup.row == r.id and not nested:
                out.append(setup_line(board, self.glyphs, cols, now, self.color))
            out += self._row(board, r, cols, pending=True).split("\n")     # a wrapped unit bar spans several lines
            out += kid_lines(r, self.glyphs, now, cols, self.color)         # its declared sub-rows
            if nested:
                out.append(setup_line(board, self.glyphs, cols, now, self.color))
            if r.id in current:
                out.append(current[r.id])
            mine = [m for m in r.units.values() if m.in_progress and m.id not in r.unbarred]
            if not mine and r.lingering is not None and r.lingering.box != "fail":
                mine.append(r.lingering)     # the newest module, past its tests or its end, until the next starts; only
                                             # when no module is still running tests (its trailing goal is no live work)
            width = max((_vlen(m.title) for m in mine), default=1)        # _sub_lines caps it
            for m in mine:
                out += self._sub_lines(m, cols, width, now)
        pend = []       # (line, is_step)
        for item in board.pending_items():
            if item[0] == "row":
                pend.append((_vcut(pending_line(item[2], self.color), cols), True))
            else:
                pend += [(_vcut(ln, cols), False) for ln in divider_lines(item[1], board.divider_run(item[1]), self.color, cols)]
        overall = board.overall()
        overall_rows = 1 if overall else 0
        room = None if max_lines is None else max(0, max_lines - len(out) - overall_rows)
        out += [ln for ln, _ in pend] if room is None else elide_pending(pend, room, self.color)
        if overall:
            out.append(_vcut(f"{head_mark(HEAD_MARK, self.color)} {overall_text(overall)}", cols))
        return out if max_lines is None else fit_view([(line, False) for line in out], max_lines, cols + 1)

    def _sub_lines(self, m, cols, width=None, now=None):  # NOSONAR python:S3776 - orchestration flow kept in one function; splitting would only scatter it
        """A unit's line: its title padded to width (its row's longest shown title, at most half the line and room for
        a dot), the newest dots that fit, then its elapsed time ending at column cols.  When the dots do not all fit,
        the last cells hold "+N", N being the older results dropped (red if any of them failed, else green), so the
        strip keeps its full width and elapsed never moves.  The line is never wider than cols."""
        t_end = m.t_end
        if t_end is None:
            t_end = self.clock() if now is None else now
        elapsed = fmt_elapsed((t_end - m.t0) * 1000)
        # 9: the indent, the gap after the title, one dot and the gap before elapsed
        width = max(1, min(cols // 2, cols - 9 - len(elapsed), _vlen(m.title) if width is None else width))
        title = _vcut(m.title, width)
        prefix = "    " + title + " " * (width - _vlen(title)) + "  "
        per = max(1, cols - _vlen(prefix) - len(elapsed) - 2)
        cells = [self.dots[o] for o in m.outcomes]
        if len(cells) > per:
            for digits in range(1, len(str(len(cells))) + 1):
                hidden = len(cells) - (per - digits - 1)
                if per - digits - 1 >= 0 and len(str(hidden)) == digits:
                    break
            else:
                hidden = len(cells)                 # no room for the digits: the count is cut to the strip
            text = _vcut(f"+{hidden}", per)
            shade = 31 if 'fail' in m.outcomes[:hidden] else 32
            count = f"\x1b[{shade}m{text}\x1b[0m" if self.color else text
            cells = cells[hidden:] + [count] if per > len(text) else [count]
        strip = "".join(cells)
        if m.tests_bar and m.expected and m.totals is not None:
            strip = self._tests_strip(m, per)
        if m.goal:      # tests are over: what Maven does with the module now, in place of dots that no longer change
            strip = _vcut(m.goal, per)
        line = prefix + strip + " " * max(2, cols - _vlen(prefix) - _vlen(strip) - len(elapsed)) + elapsed
        return [line if _vlen(line) <= cols else _vcut(line, cols)]     # a terminal too narrow for even one dot

    def _tests_strip(self, m, width):
        """A module's tests against history's count for it as dots, one per expected test (one per width / count of
        them when the count is wider than the strip): a pass dot for each finished, a rest dot for each still expected.
        Never wider than the count or width; failures turn the last filled dots into fail dots."""
        total = min(round(m.expected), width)
        share = min(1.0, m.totals[0] / m.expected)
        filled = int(total * share)
        failed = min(filled or 1, m.totals[1] + m.totals[2]) if m.totals[1] + m.totals[2] else 0
        filled = max(filled, failed)
        return (self.dots["pass"] * (filled - failed) + self.dots["fail"] * failed
                + self.dots["rest"] * (total - filled))

    def _draw(self, force=False, reserve=0):
        """Redraw the frame in place.  reserve keeps that many lines free under it (a prompt about to be written)."""
        if self.closed or self.paused or self.prompting or self.board is None:
            return
        now = self.clock()
        if not force and self.last_draw is not None and now - self.last_draw < self.REDRAW_SECONDS:
            return
        size = self.size()
        budget = size.lines - 2 - reserve
        if budget < 1:
            self._clear()       # not even one line fits: draw nothing until the pane grows
            return
        lines = self.frame(size.columns - 1, size.columns, budget)
        if lines == self.last_frame and size == self.last_size:
            return
        out = []
        if not self.cursor_hidden:
            out.append("\x1b[?25l")
            self.cursor_hidden = True
        up = self._up(size)
        if self.widths and self.last_size is not None and size != self.last_size:
            self.homed = True
        if self.homed and self.widths:
            out.append("\x1b[H")
        elif up:
            out.append(f"\r\x1b[{up}A")
        out += [self._tint(line) + "\x1b[K\n" for line in lines]
        out.append("\x1b[J")
        self.write("".join(out))
        self.widths, self.partial, self.height = [_vlen(line) for line in lines], 0, len(lines)
        self.last_frame, self.last_size, self.last_draw = lines, size, now     # only a written frame moves the throttle

    # Once the pane has been resized with a frame on screen, the frame is drawn from the top of the screen (ESC[H) until
    # it is cleared, not by cursor-up: after a resize the terminal may hold lines above the frame that cursor-up does
    # not reach.  tmux (checked against 3.7c) keeps the cursor's row when it rewraps: a narrower pane rewraps the
    # frame onto more lines and pushes its top ones into scrollback, even with blank rows under the cursor, where no
    # redraw can reach them; a taller pane, or a wider one (rewrapped lines joining again), pulls them back onto the top
    # of the screen, above the frame; and a scrollback line that wrapped onto a frame line joins whatever the next
    # redraw wrote there.  A taller pane that shrinks back between two redraws leaves those lines on screen with no
    # size change to see, so one resize is enough to stop trusting cursor-up for the rest of the frame's life.  Drawing
    # from the top overwrites whatever was on screen above the frame (the command line that started the run).

    def _up(self, size):
        """Lines from the cursor back to the frame's first line at the terminal's current width (a reflowing terminal
        rewraps a line that no longer fits), capped at rows - 1, where the cursor stops.  A line exactly as wide as
        the terminal takes one line: the cursor waits at its end (pending wrap), and the newline after it moves down
        once.  The partial line under the frame is on the cursor's own line, so only its wrapped lines above count."""
        cols = size.columns
        rows = sum(max(1, -(-w // cols)) for w in self.widths) + (max(0, self.partial - 1) // cols)
        return min(rows, max(0, size.lines - 1))

    def _tint(self, line):
        return tint(line) if self.color else line

    def _clear(self):
        """Erase the frame (and a prompt's partial line under it), leaving the cursor where its first line was.  It never
        erases below from the top-left corner, which tmux takes for clearing the screen and scrolls into scrollback
        first (scroll-on-clear, on by default), so a frame at the top of the pane would stay there as a stale copy: the
        first line is erased on its own and the rest from the line under it."""
        if self.widths or self.partial:
            up = 0 if self.homed else self._up(self.size())
            if self.homed:
                move = "\x1b[H"
            else:
                move = "\r" + (f"\x1b[{up}A" if up else "")
            self.write(move + ("\x1b[K\x1b[B\x1b[J\x1b[A" if self.homed or up else "\x1b[K"))
        self.widths, self.partial, self.height, self.last_frame, self.homed = [], 0, 0, None, False

    def _show_cursor(self):
        if self.cursor_hidden:
            self.write("\x1b[?25h")
            self.cursor_hidden = False

    def _scrollback_lines(self):
        """The header (once per session, wrapped, never the sticky one) and the transcript uncut, taken: the frame goes
        on with only the live part (and a parent's rows, which are its to print)."""
        cols = self._cols()
        out = []
        if self.header and not self.header_printed:
            for block in self.header:
                out += self._block_lines(block, cols)
            self.header_printed = True
        for _, spec in self._take():
            out += _lay(spec, cols)
        return out

    def _take(self):
        """The transcript's own entries, taken (a parent's stay)."""
        taken, self.transcript, self.cut = self.transcript[self.above:], self.transcript[:self.above], None
        return taken

    def held(self):
        """The whole transcript as [kind, spec] pairs, for a handoff child to draw above its own rows (RECORD_ENV)."""
        return [[kind, spec] for kind, spec in self.transcript]

    def hand_back(self, entries):
        """A handoff child's own finished entries ([kind, spec] pairs it left in RECORD_ENV), added to the transcript
        as if they had finished here, so the view goes on as one board."""
        self.transcript += [(str(kind), spec) for kind, spec in entries]

    def _print_scrollback(self):
        lines = self._scrollback_lines()
        if lines:
            self.write("".join(self._tint(line) + "\n" for line in lines))

    def dump(self):
        """The record the frame held (as _scrollback_lines), untinted and taken, ending a prompt first, for
        Console._fallback to print plainly."""
        if self.prompting:
            self._end_prompt()
        return [_ANSI.sub("", line) for line in self._scrollback_lines()]

    def pause(self, keep=False):
        """Clear the frame, print the record into scrollback (unless keep: a handoff child draws it above its own rows
        instead) and give the terminal back (ask, show, passthrough, handoff)."""
        self._clear()
        if not keep:
            self._print_scrollback()
        self._show_cursor()
        self.paused = True

    def resume(self):
        self.paused = False
        self._draw(force=True)

    def close(self, keep=False):
        """Clear the frame and print the record into scrollback; with keep (a handoff child) print nothing and return
        its own entries as [kind, spec] pairs instead, for the parent's view to go on with."""
        if self.closed:
            return []
        if self.prompting:
            self._end_prompt()      # ends the prompt's line with a newline first if nothing has (Task 10)
        self._clear()
        kept = []
        if keep:
            kept = [[kind, spec] for kind, spec in self._take()]
        else:
            self._print_scrollback()
        self._show_cursor()
        self.closed = True
        return kept


class Console:
    """The bus subscriber for a session: one Board, a screen renderer (live, plain or none) and the board log."""

    def __init__(self, sinks=None, detail=None, stream=None, clock=time.monotonic, size=terminal_size,
                 nested=False, repo=".", history_key=None, history_alias=None):
        self.sinks = sinks or Sinks()
        self._stdout = sys.stdout       # bound once: a caller that swaps sys.stdout later must not capture the view
        self._stream = stream if stream is not None else self._stdout
        self.clock = clock
        self.size = size
        self.board = Board(resolve_detail(detail), nested=nested, full_log=self.sinks.full_path, clock=clock,
                           estimator=make_estimator(repo, script_name(), history_key=history_key,
                                                    alias=history_alias))
        self.handback = os.environ.pop(HANDBACK_ENV, None) if self.board.nested else None   # a grandchild must not write it
        self.record = os.environ.pop(RECORD_ENV, None) if self.board.nested else None     # nor this one
        self.above = _record(self.record, "above")
        self.sticky = _parent_header() if nested else []     # drawn by the live screen only, never by the Board
        self.header_blocks = []     # this session's header blocks, for a handoff child (HEADER_ENV)
        self.mode = self.screen_mode()
        self.screen = self._make_screen()
        self._log = None
        self.log = None
        self.board_failed = False
        self.stopped = False        # the screen view gave up; the terminal is plain again (mode is kept)
        if self.sinks.board_path is not None:
            self.sinks.board_path.parent.mkdir(parents=True, exist_ok=True)
            self._log = open(self.sinks.board_path, "a", encoding="utf-8")
            self.log = PlainRenderer(self._log_write, log=True, clock=clock)

    @property
    def stream(self):
        return self._stream

    def screen_mode(self):
        """live on a capable TTY in board mode, plain otherwise in board mode, None for full or none.  None
        with markers on, too: stdout is then the v1 marker stream, which the JRM terminal view reads with stderr merged
        in (DefaultProcessRunner's redirectErrorStream), so rows on either stream would land in it.  The board
        log still gets the rows."""
        if self.sinks.console != "board" or enabled():
            return None
        tty = getattr(self.stream, "isatty", lambda: False)()
        if not tty or os.environ.get("TERM") == "dumb" or os.environ.get(LIVE_ENV) == "0":
            return "plain"
        return "live"

    def _make_screen(self):
        if self.mode is None:
            return None
        if self.mode == "live":
            return LiveRenderer(self._screen_write, size=self.size, clock=self.clock,
                                color=not os.environ.get("NO_COLOR"), sticky=self.sticky, above=self.above)
        return PlainRenderer(self._screen_write, heartbeat=True, clock=self.clock)

    def _screen_write(self, text):
        self.stream.write(text)
        self.stream.flush()
        if self._stream is self._stdout and text:
            _seen(text.endswith("\n"))

    def _log_write(self, text):
        self._log.write(text)
        self._log.flush()

    def __call__(self, kind, fields):
        owned = not self.stopped    # say() and failure() left this event's text to the view
        if kind in self._FULL_TEXT:
            self._append_full(kind, fields)
        if self.board_failed:
            self._plain(kind, fields, self._final_blocks(kind, fields), owned)
            if kind == "done":
                self._done_nested()
            return
        try:
            blocks = self.board.apply(kind, fields)
        except Exception as e:  # a Board bug must never fail the run either, but no later block can be trusted: the
            self.board_failed = True    # view and the log stop for the rest of the run (the full log has everything)
            self._stop(e, log=True)
            self._plain(kind, fields, self._final_blocks(kind, fields), owned)
            if kind == "done":
                self._done_nested()
            return
        if kind == "session":
            self.header_blocks = [b for b in blocks if b[0] == "header"]
        unshown = blocks
        if self.screen is not None:
            try:
                self.screen.render(self.board, blocks)
                unshown = []
            except Exception as e:  # a display bug must never fail the run
                unshown = blocks[getattr(self.screen, "flushed", 0):]
                self._fallback(e, unshown)
        if self.log is not None:
            try:
                self.log.render(self.board, blocks)
            except Exception as e:  # the board log is a convenience; the full log still has everything
                self.log = None
                self._note(f"⚠ board log stopped ({e!r})")
        if kind == "done":
            self._done_nested()
        self._plain(kind, fields, unshown, owned)

    # The script text each event carries, as the full log gets it: every level, whatever the view shows (spec 5.1).
    _FULL_TEXT = {
        "say": lambda f: f["text"],
        "note": lambda f: f"{_NOTE_PREFIX.get(f['level'], '')} {f['text']}",
        "hint": lambda f: "\n".join(f["lines"]),
        "failure": lambda f: f["text"],
    }

    def _append_full(self, kind, fields):
        """Append the event's text to the session's full log, best-effort: never a reason to fail the run."""
        if self.sinks.full_path is None:
            return
        try:
            text = self._FULL_TEXT[kind](fields)
            with open(self.sinks.full_path, "ab") as f:
                f.write((text + "\n").encode("utf-8", errors="replace"))
        except (OSError, TypeError, KeyError):
            pass

    def tick(self):
        if self.screen is not None:
            try:
                self.screen.tick(self.board)
            except Exception as e:  # a display bug must never fail the run
                self._fallback(e, [])

    def _note(self, text):
        """One warning line on the screen, if the view still draws, or as plain text once it has stopped."""
        if self.screen is not None:
            try:
                self.screen.render(self.board, [("text", text)])
            except Exception as e:  # a display bug must never fail the run
                self._fallback(e, [("text", text)][getattr(self.screen, "flushed", 0):])
        elif self.stopped:
            self._plain_write(text)

    def log_only(self, text):
        """One line in the board log and nowhere else (a note about the view itself), best-effort."""
        if self.log is not None:
            try:
                self.log.render(self.board, [("text", text)])
            except Exception:  # the board log is a convenience
                pass

    def _done_nested(self):
        """At a nested session's done: hand its rows' outcomes back to the session that handed off to it
        (self.handback), and note in the board log when it declared no plan under a parent's Overall, which then
        has no row on screen.  Best-effort: the Board may be the thing that failed."""
        if not self.board.nested:
            return
        try:
            if self.handback:
                # a sub-row is a unit on its parent's row, never a row, so every row here is top-level
                rows = [[r.id, _handback_state(r), r.label]
                        for r in self.board.rows.values()]
                _write_atomic(Path(self.handback), json.dumps(rows))
            if self.board.parent_overall is not None and not self.board.plan:
                self.log_only("ℹ this script declared no plan, so its view has no Overall row")
        except Exception:  # never a reason to fail the run; the parent notes that nothing came back
            pass

    def _final_blocks(self, kind, fields):
        """The final line's block for a done event, from what the failed Board still knows, best-effort."""
        if kind != "done":
            return []
        try:
            return self.board._on_done(fields)
        except Exception:  # nothing more can be trusted
            return []

    def _plain(self, kind, fields, unshown, owned):
        """Once the view has stopped, print what it would have drawn and nothing else will: this event's say() or
        failure() text when the view still owned the screen as they ran, and the final line."""
        if not self.stopped:
            return
        if owned and kind in ("say", "failure"):
            self._plain_write(fields["text"])
        for block in unshown:
            if block[0] == "final":
                self._plain_write(final_line(block))

    def _plain_write(self, text):
        try:
            self._screen_write(text + "\n")
        except Exception:  # nothing more can be shown
            pass

    def _fallback(self, error, blocks):
        """Swap the screen renderer for a plain one: take what the live frame held, close it, then print that
        record, the warning and the blocks it had not taken.  A plain screen that fails, or a plain re-render that
        fails too (the bug is in code both renderers share), stops the view instead; the board log goes on."""
        if self.mode != "live":
            self._stop(error)
            return
        try:
            held = self.screen.dump()
        except Exception:  # the record is lost with the broken renderer; the full log still has it
            held = []
        self._close_screen()
        self.mode = "plain"
        self.screen = PlainRenderer(self._screen_write, heartbeat=True, clock=self.clock)
        try:
            self.screen.render(self.board, [("text", line) for line in held]
                               + [("text", f"⚠ console view failed ({error!r}); using plain output")] + blocks)
        except Exception as e:
            self._stop(e)

    def _stop(self, error, log=False):
        """Give up on the screen view for the rest of the run, and with log on the board log too, saying so once
        on each, best-effort.  The run goes on, with the terminal plain (stopped); the full log still has
        everything.  mode stays as it was, so console_active() keeps choosing the session's cancel and done paths."""
        screen = self.screen is not None
        log = log and self.log is not None
        stopped = " and ".join(name for name, on in (("console view", screen), ("board log", log)) if on)
        if not stopped:
            return
        text = f"⚠ {stopped} stopped ({error!r})" + (f"; full log: {self.sinks.full_path}"
                                                     if self.sinks.full_path is not None else "")
        if screen:
            self._close_screen()
            self.screen, self.stopped = None, True
            self._plain_write(text)
        if self.log is not None:
            if log:
                self.log = None
            try:
                self._log_write(text + "\n")
            except Exception:  # nor written
                pass

    def _close_screen(self):
        """Close the screen renderer as best it can, ending a watchdog prompt's partial line first."""
        try:
            if isinstance(self.screen, PlainRenderer) and self.screen.prompting:
                self._screen_write("\n")    # LiveRenderer.close() ends its own prompt line (_end_prompt)
            self.screen.close()
        except Exception:  # the broken renderer may not close cleanly either; at least show the cursor again
            try:
                self._screen_write("\x1b[?25h\n")
            except Exception:  # nothing more can be shown
                pass

    def pause(self, keep=False):
        """Pause the screen view; with keep (a handoff whose child draws our rows) a live view prints nothing."""
        if self.screen is not None:
            try:
                if keep and isinstance(self.screen, LiveRenderer):
                    self.screen.pause(keep=True)
                else:
                    self.screen.pause()
            except Exception as e:  # a display bug must never fail the run, nor the ask or handoff that paused
                self._fallback(e, [])

    def resume(self):
        if self.screen is not None:
            try:
                self.screen.resume()
            except Exception as e:  # a display bug must never fail the run
                self._fallback(e, [])

    def close(self):
        try:
            if self.record and isinstance(self.screen, LiveRenderer):
                self._close_into_record()
            elif self.screen is not None:
                self.screen.close()
        except Exception:  # a display bug must never fail the run, nor leave the board log open
            pass
        finally:
            if self._log is not None:
                self._log.close()
                self._log = None
                self.log = None

    def _close_into_record(self):
        """A handoff child's close: its own rows go to the parent's view through the record file, not into
        scrollback, so the parent's view goes on as one board; printed here only when the file can't be written."""
        entries = self.screen.close(keep=True)
        try:
            _write_atomic(Path(self.record), json.dumps({"rows": entries}))
        except (OSError, TypeError, ValueError):
            cols = self.screen._cols()
            self._screen_write("".join(self.screen._tint(line) + "\n" for _, spec in entries for line in _lay(spec, cols)))


def _record(path, key):
    """The [kind, spec] pairs under key in a handoff's record file (RECORD_ENV), or [] when it is unset, missing or
    malformed."""
    if not path:
        return []
    try:
        entries = json.loads(Path(path).read_text(encoding="utf-8")).get(key) or []
        return [(str(kind), list(spec)) for kind, spec in entries]
    except (OSError, ValueError, TypeError, AttributeError):
        return []


def _sigterm(signum, frame):
    """SIGTERM unwinds like Ctrl-C, so atexit closes the live region and the script's cancel path runs."""
    raise KeyboardInterrupt


def session(title, header=(), *, lines=(), detail=None, sinks=None, repo=".", history_key=None, history_alias=None):
    """Start this process's console view and return its Console.  Inside another session (JUNEAU_TERMINAL_SESSION set)
    it is nested: no header and no final line, so a child script's rows join its parent's view.  `lines` are header
    lines under the title, one each, cut to the width on the live screen (a commit message, a path).  `history_alias`
    is {step: (key, script, step, tool)}: another history to read the expected test count from (make_estimator).  It is
    never written to."""
    global _console
    if _console is not None:
        return _console
    history_start(repo, history_key=history_key)
    nested = os.environ.get(SESSION_ENV) == "1"
    sinks = sinks or Sinks()
    _console = subscribe(Console(sinks, detail, nested=nested, repo=repo, history_key=history_key,
                                    history_alias=history_alias))
    os.environ[SESSION_ENV] = "1"   # only once the console is up, so a failed start leaves children un-nested
    atexit.register(_end_session)
    if not nested and sinks.full_path is not None and sinks.full_path.parent == full_log_dir():
        prune_full_logs()
    try:
        if signal.getsignal(signal.SIGTERM) == signal.SIG_DFL:
            signal.signal(signal.SIGTERM, _sigterm)
    except ValueError:  # not the main thread
        pass
    # each log on a row of its own, the full log's first: the first `tail -f ` on screen is the full log's
    more = []
    if sinks.full_path is not None:
        more.append(f"Output: tail -f {shlex.quote(str(sinks.full_path))}")
    if sinks.board_path is not None:
        more.append(f"Board: tail -f {shlex.quote(str(sinks.board_path))}")
    if os.environ.get(CANCEL_ENV):
        more.append(f"Cancel: {os.environ[CANCEL_ENV]}")
    publish("session", title=title, header=list(header), lines=[str(t) for t in lines], header_more=more, nested=nested)
    return _console


def plan(ids, run=None, dividers=()):
    """Declare the planned top-level steps, in order, for the Overall figure (spec 6.1).  Each entry is a step id, or
    (id, label): a labelled step draws as a dim pending row (○) until it starts; an unlabelled one only counts toward
    Overall.  Replaces any earlier plan; a duplicate id raises ValueError.  run is this run's number and dividers are
    Divider(after, text, state) entries drawn after step `after` (a run that ends there); both are sent only when set."""
    entries = [e if isinstance(e, str) else tuple(e) for e in ids]
    ids = [e if isinstance(e, str) else e[0] for e in entries]
    # validated here as well as in Session.plan so a bad plan fails in a plain run, not only under a view
    if len(set(ids)) != len(ids):
        raise ValueError("duplicate step id in plan: " + ", ".join(sorted({i for i in ids if ids.count(i) > 1})))
    extra = {}
    if run is not None:
        extra["run"] = run
    if dividers:
        checked = [Divider(*d) for d in dividers]
        for d in checked:
            if d.after not in ids:
                raise ValueError(f"divider after an unknown step: {d.after}")
            if d.state not in DIVIDER_STATES:
                raise ValueError(f"divider state must be one of {DIVIDER_STATES}: {d.state}")
        extra["dividers"] = [list(d) for d in checked]
    publish("plan", ids=ids, labels={e[0]: e[1] for e in entries if not isinstance(e, str) and e[1]}, **extra)


def divider(after, state):
    """Change the state of the divider after step `after` while running (a pause acknowledged)."""
    publish("divider", after=after, state=state)


def session_open():
    """True when this process has a console view (session() was called and the view has not been ended)."""
    return _console is not None


def end_session():
    """Close this process's console view now, rather than at exit.  A no-op with no session; safe to call twice.  For a
    caller that runs several sessions in one process (a script's own test suite)."""
    atexit.unregister(_end_session)
    _end_session()


def _end_session():
    global _console
    if _console is not None:
        unsubscribe(_console)
        _console.close()
        _console = None
        try:
            if signal.getsignal(signal.SIGTERM) is _sigterm:    # ours: session() only replaces the default
                signal.signal(signal.SIGTERM, signal.SIG_DFL)
        except ValueError:  # not the main thread
            pass


# ---------------------------------------------------------------------------------------------------------------------
# Result file
#
# JUNEAU_TERMINAL_RESULT: the run's outcome as one JSON object, written by the owner when done() ends the run.  Its rows come
# from a Board, the state the board view draws, fed from the bus whatever the console.  A nested process (a script
# the owner runs) keeps a Board of its own and, at its done(), leaves its rows and notes in JUNEAU_TERMINAL_RESULT_PARTS, a
# directory the owner made, for the owner to merge in.
# ---------------------------------------------------------------------------------------------------------------------

_RESULT_NOTE_LEVELS = ("info", "warn", "error")     # the protocol's note levels; pause and detail are view-only


class _ResultRecorder:
    """The bus subscriber behind JUNEAU_TERMINAL_RESULT.  It never fails the run: a Board error stops the rows where they
    are, and a file that can't be written is a warning on stderr."""

    def __init__(self, *, project=None, branch=None, head=None, nested=False):
        self.nested = nested
        self.info = {"project": project, "branch": branch, "head": head}
        self.t0 = time.monotonic()
        self.board = Board(nested=nested)
        self.broken = False
        self.started = {}       # row id -> wall time it started, to order the rows of several processes
        self.notes = []         # (wall time, note)
        self.path = os.environ.get(RESULT_ENV)
        self.parts = None
        if not nested:
            try:
                self.parts = tempfile.mkdtemp(prefix="juneau-terminal-result-")
            except OSError as e:
                print(f"warning: no directory for nested rows ({e}); the result file has only this process's rows",
                      file=sys.stderr)
            else:
                os.environ[RESULT_PARTS_ENV] = self.parts
                atexit.register(shutil.rmtree, self.parts, True)    # if done() never comes

    def __call__(self, kind, fields):
        if kind == "note" and fields.get("level") in _RESULT_NOTE_LEVELS:
            self.notes.append((time.time(), _drop_none({"level": fields["level"], "text": fields["text"],
                                                        "href": fields.get("href")})))
        if self.broken:
            return
        try:
            self.board.apply(kind, fields)
        except Exception:  # a Board bug must never fail the run; the rows so far still go out
            self.broken = True
        if kind == "step_start":
            for row_id in self.board.rows:
                self.started.setdefault(row_id, time.time())

    def rows(self, status):
        """The Board's rows as (start time, result row).  A row still running ends as the protocol's done rule says:
        fail when the run failed, else skip."""
        now = self.board.clock()
        out = []
        for r in self.board.rows.values():
            try:
                summary = row_cells(r, PLAIN_GLYPHS, now)[1]
            except Exception:  # a drawing bug must not lose the row
                summary = r.summary or ""
            row = {"id": r.id, "label": r.label, "status": r.status or ("fail" if status == "fail" else "skip"),
                   "ms": r.ms if r.ms is not None else int((now - r.t0) * 1000), "summary": summary}
            if r.totals:
                row["tests"] = dict(zip(("total", "fail", "err", "skip"), r.totals))
            out.append((self.started.get(r.id, 0.0), row))
        return out

    def finish(self, status, commit, exit):  # NOSONAR python:S5806 - parameter names mirror protocol field names
        rows, notes = self.rows(status), list(self.notes)
        try:
            if self.nested:
                part = {"rows": [{"t": t, **row} for t, row in rows], "notes": [{"t": t, **n} for t, n in notes]}
                _write_atomic(Path(os.environ[RESULT_PARTS_ENV]) / f"{time.time_ns()}-{os.getpid()}.json",
                              json.dumps(part, ensure_ascii=False))
                return
            for t_rows, t_notes in self._parts():
                rows += t_rows
                notes += t_notes
            rows.sort(key=lambda x: x[0])
            notes.sort(key=lambda x: x[0])
            result = _drop_none({"v": 1, "status": status, "exit": exit, "ms": int((time.monotonic() - self.t0) * 1000),
                                 **self.info, "commit": commit})
            result.update(rows=[row for _, row in rows], notes=[n for _, n in notes], logs=_result_logs())
            _write_atomic(Path(self.path), json.dumps(result, ensure_ascii=False, indent=2) + "\n")
        except (OSError, ValueError, KeyError) as e:
            print(f"warning: cannot write the result file {self.path} ({e})", file=sys.stderr)
        finally:
            if self.parts is not None:
                shutil.rmtree(self.parts, ignore_errors=True)
                if os.environ.get(RESULT_PARTS_ENV) == self.parts:
                    os.environ.pop(RESULT_PARTS_ENV)

    def _parts(self):
        """Each nested process's (rows, notes), as (start time, item) lists; a part that can't be read is skipped."""
        if self.parts is None:
            return
        for part in sorted(Path(self.parts).glob("*.json")):
            try:
                data = json.loads(part.read_text(encoding="utf-8"))
                yield ([(row.pop("t"), row) for row in data["rows"]], [(n.pop("t"), n) for n in data["notes"]])
            except (OSError, ValueError, KeyError, TypeError, AttributeError):
                continue


def _drop_none(obj):
    return {k: v for k, v in obj.items() if v is not None}


def _result_logs():
    """The result's logs: the session's full and board logs (or, with no session, JUNEAU_TERMINAL_FULL_LOG and
    JUNEAU_TERMINAL_BOARD_LOG), as absolute paths.  Either is left out when there is none."""
    if _console is not None:
        full, board = _console.sinks.full_path, _console.sinks.board_path
    else:
        full = Sinks._resolve(os.environ.get("JUNEAU_TERMINAL_FULL_LOG"))
        board = Sinks._resolve(os.environ.get("JUNEAU_TERMINAL_BOARD_LOG"))
    return _drop_none({"full": full and os.path.abspath(full), "board": board and os.path.abspath(board)})


def _write_atomic(path, text):
    """Write text to path through a temp file in the same directory and a rename, so a reader never sees half of it."""
    path.parent.mkdir(parents=True, exist_ok=True)
    fd, tmp = tempfile.mkstemp(prefix=f".{path.name}.", suffix=".tmp", dir=path.parent)
    try:
        with os.fdopen(fd, "w", encoding="utf-8") as f:
            f.write(text)
        os.replace(tmp, path)
    except BaseException:
        with suppress(OSError):
            os.unlink(tmp)
        raise


# ---------------------------------------------------------------------------------------------------------------------
# Script API
#
# The ways a script talks to the terminal while a session's view is drawn.  Each pauses the view (clearing a live
# region), uses the real terminal, then resumes.  All of them work, and only print, when there is no session.
# ---------------------------------------------------------------------------------------------------------------------


def console_active():
    """True when this process's session draws a board view (live or plain) on the terminal."""
    return _console is not None and _console.mode is not None


@contextmanager
def _paused(keep=False):
    global _pause_depth
    if _console is not None and _pause_depth == 0:
        if keep:
            _console.pause(keep=True)
        else:
            _console.pause()
    _pause_depth += 1
    try:
        yield
    finally:
        _pause_depth -= 1
        if _console is not None and _pause_depth == 0:
            _console.resume()


def paused():
    """Pause the console view for the block, so a prompt or an interactive child isn't drawn over.  Nests; a no-op
    with no session."""
    return _paused()


def ask(prompt):
    """Read one line from the terminal with the view paused.  The prompt and answer also go to the board log."""
    with _paused():
        answer = input(prompt)
    publish("ask", prompt=prompt, answer=answer)
    return answer


def show(text, pager=False):
    """Print text in full with the view paused, or pipe it to $PAGER (less -R) when pager=True on a terminal.  A
    $PAGER that cannot be parsed or started prints the text instead.  Ctrl-C in the pager belongs to the pager and
    does not cancel the caller; quitting it (q in less) returns."""
    with _paused():
        if not (pager and sys.stdout.isatty() and _page(text)):
            _out(text if text.endswith("\n") else text + "\n")
    publish("show", text=text)


def _page(text):
    """Pipe text to $PAGER (less -R, also when $PAGER is blank).  False when $PAGER cannot be parsed or started.

    As git does, SIGINT is ignored here while the pager runs: the pager handles Ctrl-C itself, and a KeyboardInterrupt
    in the wait would kill it with the terminal still in its mode (no echo, the alternate screen)."""
    try:
        cmd = shlex.split(os.environ.get("PAGER") or "") or ["less", "-R"]
        proc = subprocess.Popen(cmd, stdin=subprocess.PIPE, text=True)
    except (OSError, ValueError):   # no such pager, or unbalanced quotes in $PAGER
        return False
    try:
        previous = signal.signal(signal.SIGINT, signal.SIG_IGN)
    except ValueError:  # not the main thread
        previous = None
    try:
        try:
            with proc:  # on every exit path, closes the pipe and waits for the pager, still under SIG_IGN
                proc.stdin.write(text)
        except BrokenPipeError:     # the pager was quit before it read everything, on the write or the final flush
            pass
    finally:
        if previous is not None:
            signal.signal(signal.SIGINT, previous)
    return True


def passthrough(cmd, step_id, title, *, n=None, parent=None, cwd=None, env=None, label=None):
    """Run an interactive command on the real terminal, as a step whose row shows its outcome: no capture, no new
    session, nothing copied to the full log.  Returns Result(exit, ms)."""
    emit("step", id=step_id, n=n if n is not None else 1, title=title, parent=parent)
    publish("step_start", id=step_id, n=n if n is not None else 1, title=title, parent=parent, tool=None, sig="",
            **({"label": label} if label else {}))
    t0 = time.monotonic()
    rc = 130
    try:
        with _paused():
            rc = subprocess.run(cmd, cwd=cwd, env=env).returncode
    except OSError:
        rc = 127   # cannot start: not a Ctrl-C
        raise
    finally:
        ms = int((time.monotonic() - t0) * 1000)
        status = "ok" if rc == 0 else "fail"
        emit("end", id=step_id, status=status, ms=ms, exit=None if rc == 0 else rc)
        publish("step_end", id=step_id, status=status, ms=ms, exit=None if rc == 0 else rc, summary=None,
                totals=None)
    return Result(rc, ms)


@contextmanager
def handoff():
    """Give the terminal to a child session (push.py running test.py) for the block.  Yields the env the child needs
    so its rows line up with ours (label width, detail level), our pending rows stay visible under its own
    (JUNEAU_TERMINAL_PENDING), its Overall line carries on (JUNEAU_TERMINAL_OVERALL), our header stays on top of its view
    (JUNEAU_TERMINAL_HEADER), and it hands back its rows' outcomes for our Overall and final counts (JUNEAU_TERMINAL_HANDBACK);
    empty with no session."""
    if _console is None:
        yield {}
        return
    env = {LABEL_WIDTH_ENV: str(_console.board.width()), DETAIL_ENV: _console.board.detail}
    pending = list(_console.board.pending())
    if pending:
        env[PENDING_ENV] = json.dumps([[i, label] for i, label in pending])
    overall = _console.board.overall_handoff()
    if overall:
        env[OVERALL_ENV] = json.dumps(overall)
    header = _console.header_blocks or _console.sticky     # a nested session passes its parent's on
    if header:
        env[HEADER_ENV] = json.dumps([["head" if b[2] == HEAD_MARK else "more", b[1], len(b) > 3]
                                      for b in header if len(b) > 2])
    fd, handback = tempfile.mkstemp(prefix="juneau-terminal-handback-", suffix=".json")
    os.close(fd)
    env[HANDBACK_ENV] = handback
    record = _hand_record()
    if record:
        env[RECORD_ENV] = record
    try:
        with _paused(keep=bool(record)):
            try:
                yield env
            except BaseException:
                _take_handback(handback, note=False)    # Ctrl-C or a failure: count what came back, but say nothing
                _take_record(record)
                raise
            _take_handback(handback)    # before resume, so the redrawn view already counts the child's steps
            _take_record(record)
    finally:
        for path in (handback, record):
            if path:
                with suppress(OSError):
                    os.unlink(path)


def _hand_record():
    """A record file holding our live view's finished rows for a handoff child to draw above its own (RECORD_ENV),
    so neither prints them and the view stays one board: the header on top, every row under it in order.  None
    without a live view, or when the file can't be written (we then print our rows on pause, as before)."""
    screen = _console.screen
    if not isinstance(screen, LiveRenderer) or _pause_depth:
        return None
    try:
        fd, record = tempfile.mkstemp(prefix="juneau-terminal-record-", suffix=".json")
        os.close(fd)
    except OSError:
        return None
    try:
        _write_atomic(Path(record), json.dumps({"above": screen.held()}))
    except (OSError, TypeError, ValueError):
        with suppress(OSError):
            os.unlink(record)
        return None
    return record


def _take_record(record):
    """Add the rows a handoff child left in the record file to our live view's transcript.  A child that left none
    (it crashed, or runs an older juneau-terminal) has printed its own rows instead."""
    if record and isinstance(_console.screen, LiveRenderer):
        _console.screen.hand_back(_record(record, "rows"))


def _take_handback(handback, note=True):
    """Record a handoff child's outcomes on this session's Board, or (note) say once in the board log that it
    sent none (it crashed, or runs an older juneau-terminal): its steps are then not counted, as before.  The note is
    left out when the handoff ended in an exception, which has its own report."""
    try:
        outcomes = [(str(i), str(status), str(label))
                    for i, status, label in json.loads(Path(handback).read_text(encoding="utf-8"))]
    except (OSError, ValueError, TypeError):
        if note:
            _console.log_only("ℹ the handed-off script reported no step outcomes; Overall does not count its steps")
        return
    _console.board.hand_back(outcomes)


# ---------------------------------------------------------------------------------------------------------------------
# Sinks
# ---------------------------------------------------------------------------------------------------------------------

CONSOLE_MODES = ("full", "board", "none")


def warn(text):
    """Wrapper diagnostics always go to stderr, never into the tool's output stream."""
    print(f"juneau-terminal: {text}", file=sys.stderr, flush=True)


FULL_LOG_KEEP = 20


def full_log_dir():
    """Where board mode's default full logs go: $JUNEAU_TERMINAL_LOG_DIR, else ~/.cache/juneau-terminal."""
    return Path(os.environ.get("JUNEAU_TERMINAL_LOG_DIR") or Path.home() / ".cache" / "juneau-terminal")


BOARD_SUFFIX = ".board.log"


def default_board_log(full_log):
    """The board log beside a default full log: <tool>-<YYYYMMDD-HHMMSS>[-n].board.log."""
    full = str(full_log)
    return (full[:-4] if full.endswith(".log") else full) + BOARD_SUFFIX


def safe_name(text, fallback="run"):
    """A file-name-safe form of `text`: every run of whitespace or punctuation (anything but a word character or a dot)
    becomes one `-`, leading and trailing `-` and `.` are trimmed, and an empty result is `fallback`."""
    return re.sub(r"[^\w.]+", "-", text or "").strip("-.") or fallback


def default_full_log():
    """<full_log_dir>/<tool>-<YYYYMMDD-HHMMSS>.log, <tool> being the running script's name (push, test, release).
    The file is created here, exclusively, so two runs in the same second get -2, -3, ... instead of one shared log."""
    tool = safe_name(Path(sys.argv[0]).stem) if sys.argv and sys.argv[0] else "run"
    base = f"{tool}-{time.strftime('%Y%m%d-%H%M%S')}"
    directory = full_log_dir()
    try:
        directory.mkdir(parents=True, exist_ok=True)
    except OSError:
        return directory / f"{base}.log"
    for n in range(1, 1000):
        path = directory / (f"{base}.log" if n == 1 else f"{base}-{n}.log")
        try:
            os.close(os.open(path, os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o644))
            return path
        except FileExistsError:
            continue
        except OSError:
            break
    return directory / f"{base}.log"


# --- History store (spec 4.1, 4.4) ---

HISTORY_KEEP = 50


def history_enabled():
    return os.environ.get("JUNEAU_TERMINAL_HISTORY") != "0"


def history_root():
    return Path(os.environ.get("JUNEAU_TERMINAL_HISTORY_DIR") or Path.home() / ".cache" / "juneau-terminal" / "history")


def script_name():
    """The running script's sanitized name (push, test, release), or `run`."""
    return safe_name(Path(sys.argv[0]).stem) if sys.argv and sys.argv[0] else "run"


def repo_key(repo="."):
    """<basename>-<sha1[:8]> of the git common dir, so linked worktrees share one history (spec 4.1)."""
    base = Path(repo).resolve()
    anchor = base
    try:
        out = subprocess.run(["git", "-C", str(base), "rev-parse", "--git-common-dir"],
                             capture_output=True, text=True, timeout=10)
        if out.returncode == 0 and out.stdout.strip():
            anchor = Path(os.path.realpath(base / out.stdout.strip()))
    except (OSError, subprocess.SubprocessError):
        pass
    name = anchor.parent.name if anchor.name == ".git" else anchor.name
    return f"{safe_name(name)}-{hashlib.sha1(str(anchor).encode()).hexdigest()[:8]}"


class HistoryStore:
    """One script's append-only JSONL history for one repo (spec 4.4).  Every failure is swallowed.  The path (and the
    git call behind it) is resolved on first use, so a disabled store does no work."""
    COMPACT_BYTES = 256 * 1024
    MAX_RECORD = 64 * 1024   # a full Juneau reactor tests record (subs plus three series) is about 20 KB
    KEEP_SLACK = 25             # a key may exceed HISTORY_KEEP by this many records before it forces a compaction
    LOCK_WAIT = 2.0             # seconds to wait for the write lock before skipping the write

    def __init__(self, repo, script, key=None, on_skip=None):
        """`key` names the history under history_root() in place of the repo's key (JUNEAU_TERMINAL_HISTORY_KEY is the
        fallback), so separate clones of one repo can share a history.  `on_skip(text)` is told when a write is skipped."""
        self._repo, self._script, self._key, self._on_skip = repo, script, key, on_skip
        self._path = None
        self._floor = 0         # the file size after the last compaction

    @property
    def path(self):
        if self._path is None:
            key = self._key or os.environ.get("JUNEAU_TERMINAL_HISTORY_KEY")   # lets separate clones of one repo share a history
            self._path = history_root() / (safe_name(key) if key else repo_key(self._repo)) / f"{self._script}.jsonl"
        return self._path

    def _lock(self, lock):
        deadline = time.monotonic() + self.LOCK_WAIT
        while True:
            try:
                fcntl.flock(lock, fcntl.LOCK_EX | fcntl.LOCK_NB)
                return True
            except OSError:
                if time.monotonic() >= deadline:
                    return False
                time.sleep(0.02)

    def append(self, record):
        if not history_enabled():
            return
        try:
            line = json.dumps(record, separators=(",", ":")).encode()
            if len(line) > self.MAX_RECORD:
                line = json.dumps({k: v for k, v in record.items() if k not in ("subs", "series")},
                                  separators=(",", ":")).encode()
                if len(line) > self.MAX_RECORD:
                    return
            self.path.parent.mkdir(parents=True, exist_ok=True)
            with open(str(self.path) + ".lock", "a") as lock:
                if not self._lock(lock):
                    self._skipped(f"run history not recorded: the write lock for {self.path.name} stayed busy for "
                                  f"{self.LOCK_WAIT:g}s")
                    return
                fd = os.open(self.path, os.O_WRONLY | os.O_APPEND | os.O_CREAT, 0o644)
                try:
                    if os.fstat(fd).st_size and not self._ends_with_newline():
                        line = b"\n" + line
                    os.write(fd, line + b"\n")
                finally:
                    os.close(fd)
                size = self.path.stat().st_size
                if size > self.COMPACT_BYTES and (self._floor == 0 or size > 2 * self._floor or self._crowded()):
                    self._compact()
        except Exception:
            pass

    def _skipped(self, text):
        """Tell on_skip, if given, that a write was skipped.  Never raises."""
        if self._on_skip is not None:
            try:
                self._on_skip(text)
            except Exception:
                pass

    def _crowded(self):
        counts = collections.Counter((r["step"], r["tool"]) for r in self.read())
        return any(n > HISTORY_KEEP + self.KEEP_SLACK for n in counts.values())

    def _ends_with_newline(self):
        with open(self.path, "rb") as f:
            f.seek(-1, os.SEEK_END)
            return f.read(1) == b"\n"

    @staticmethod
    def _valid(r):  # NOSONAR python:S3776 - orchestration flow kept in one function; splitting would only scatter it
        """A well-typed v1 record: every field the estimate or compaction reads has the type they expect."""
        def num(x):
            return isinstance(x, (int, float)) and not isinstance(x, bool)
        if not isinstance(r, dict) or type(r.get("v")) is not int or r["v"] != 1:
            return False
        if not isinstance(r.get("step"), str) or not isinstance(r.get("tool"), str):
            return False
        if not all(isinstance(r.get(k, ""), str) for k in ("sig", "ts", "commit")):
            return False
        if not all(isinstance(r.get(k, False), bool) for k in ("ok", "complete")):
            return False
        if r.get("wall_s") is not None and not num(r["wall_s"]):
            return False
        if r.get("tests") is not None and not num(r["tests"]):
            return False
        if r.get("title") is not None and not isinstance(r["title"], str):
            return False
        u = r.get("units")
        if u is not None and not (isinstance(u, dict) and all(num(u.get(k, 0)) for k in ("total", "done"))):
            return False
        return all(r.get(k) is None or isinstance(r[k], dict) for k in ("subs", "series"))

    def read(self):
        """The valid v1 records, oldest first; unreadable or malformed lines are skipped."""
        if not history_enabled():
            return []
        out = []
        try:
            with open(self.path, "rb") as f:
                for raw in f:
                    try:
                        r = json.loads(raw)
                    except ValueError:
                        continue
                    if self._valid(r):
                        out.append(r)
        except OSError:
            return []
        return out

    def _compact(self):
        seen, keep = {}, []
        for r in reversed(self.read()):
            n = seen.get((r["step"], r["tool"]), 0)
            if n < HISTORY_KEEP:
                seen[(r["step"], r["tool"])] = n + 1
                keep.append(r)
        keep.reverse()
        tmp = str(self.path) + ".tmp"
        with open(tmp, "wb") as f:
            for r in keep:
                f.write(json.dumps(r, separators=(",", ":")).encode() + b"\n")
        os.replace(tmp, self.path)
        self._floor = self.path.stat().st_size


class History:
    """The bus subscriber that writes one history record per finished top-level row (spec 4.2, 4.3).  A child row
    (started with parent=) folds into its parent's record.  Never raises."""
    SUBS_CAP = 400

    def __init__(self, store, clock=time.monotonic, commit=None):
        self.store = store
        self.clock = clock
        self.commit = commit
        self.rows = {}          # top-level row id -> state
        self.aliases = {}       # a child row's id -> its top-level row's id
        self.open = []          # ids of the top-level rows that have started and not ended, oldest first

    def current(self):
        """The id of the most recently started top-level row that has not ended, else None."""
        return self.open[-1] if self.open else None

    def __call__(self, kind, fields):
        self.on_event(kind, fields)

    def on_event(self, kind, f):
        try:
            handler = getattr(self, "_on_" + kind, None)
            if handler is not None:
                handler(f)
        except Exception:
            pass

    @staticmethod
    def _key(step_id, name):
        """A sub/series key without its "<step>/" prefix: the module id or task path (spec 4.2)."""
        name = str(name)
        prefix = f"{step_id}/"
        return name[len(prefix):] if name.startswith(prefix) and len(name) > len(prefix) else name

    def _row(self, step_id):
        return self.rows.get(self.aliases.get(step_id, step_id))

    def _on_step_start(self, f):
        parent = f.get("parent")
        if parent is not None and self._row(parent) is not None:
            row = self._row(parent)
            self.aliases[f["id"]] = parent if parent in self.rows else self.aliases[parent]
            if f.get("tool") and not row["tool"]:
                row["tool"], row["sig"] = f["tool"], f.get("sig") or ""
            return
        if self.commit is None:
            self.commit = _git("rev-parse", "--short", "HEAD", cwd=getattr(self.store, "_repo", None)) or ""
        self.rows[f["id"]] = {"title": f.get("title"), "tool": f.get("tool"), "sig": f.get("sig") or "",
                              "commit": self.commit, "units": None, "tests": None,
                              "subs": {}, "series": {}, "poms": set(), "counted": set(),
                              "bar_units": set(), "mod_tests": {}}
        if f["id"] in self.open:
            self.open.remove(f["id"])
        self.open.append(f["id"])

    def _on_units(self, f):
        row = self._row(f["step"])
        if row is not None:
            u = row["units"] or {"kind": f["kind"], "total": 0, "done": 0}
            u["kind"], u["total"] = f["kind"], max(u["done"], f["total"])    # replaces; clamped to the units done
            row["units"] = u

    def _on_unit(self, f):
        row = self._row(f["step"])
        if row is not None:
            u = row["units"] or {"kind": None, "total": 0, "done": 0}
            u["done"] = max(u["done"], f["done"])
            u["total"] = max(u["total"], u["done"])
            row["units"] = u

    def _on_reactor(self, f):
        row = self._row(f["step"])
        if row is not None and f["size"] > 0:
            row["poms"] = set(f["poms"])
            u = row["units"] or {"kind": "modules", "total": 0, "done": 0}
            u["kind"], u["total"] = "modules", max(0, f["size"] - len(row["poms"]), u["done"])
            row["units"] = u

    def _on_series(self, f):
        row = self._row(f["step"])
        if row is not None:
            row["series"].setdefault(f["name"], {})[self._key(f["step"], f["sub"])] = f["value"]

    def _on_tests(self, f):
        row = self._row(f["step"])
        if row is not None:
            row["tests"] = f["total"]

    def _on_unit_bar(self, f):
        row = self._row(f["step"])
        if row is not None:
            row["bar_units"].add(f["id"])

    def _on_unit_end(self, f):
        if f.get("src") != "sub":
            return          # only parser child steps are recorded (sub-rows, files and script units are not)
        row = self._row(f["step"])
        if row is None:
            return
        module = f["id"]
        key = self._key(f["step"], module)
        totals = f.get("totals")
        if module in row["bar_units"] and totals and totals[0] > 0 and f.get("status") == "ok":
            row["mod_tests"][key] = totals[0]      # only a module that passed: a failed run stopped short of its count
        if key in row["subs"] or len(row["subs"]) < self.SUBS_CAP:
            row["subs"][key] = round(f["ms"] / 1000, 3)
        if module in row["poms"] or module in row["counted"]:
            return
        if row["units"] is None and row["tool"] == "gradle":
            row["units"] = {"kind": "tasks", "total": 0, "done": 0}
            row["gradle"] = True
        u = row["units"]
        if u is not None and u["kind"] == "modules":
            row["counted"].add(module)
            u["done"] += 1
            u["total"] = max(u["total"], u["done"])
        elif u is not None and row.get("gradle"):
            row["counted"].add(module)
            u["done"] += 1
            u["total"] = u["done"]

    def _on_step_end(self, f):
        if f["id"] in self.aliases:
            return
        row = self.rows.pop(f["id"], None)
        if f["id"] in self.open:
            self.open.remove(f["id"])
        self.aliases = {k: v for k, v in self.aliases.items() if v != f["id"]}
        if row is None or f["status"] == "skip":
            return
        ok = f["status"] == "ok"
        u = row["units"]
        record = {"v": 1, "ts": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime()), "step": f["id"],
                  "tool": row["tool"] or "step", "title": row["title"], "sig": row["sig"], "commit": row["commit"],
                  "ok": ok, "complete": ok and (not u or u["done"] == u["total"]), "wall_s": f["ms"] / 1000}
        if u:
            record["units"] = {"kind": u["kind"], "total": u["total"], "done": u["done"]}
        if row["tests"] is not None:
            record["tests"] = row["tests"]
        if row["subs"]:
            record["subs"] = row["subs"]
        if row["mod_tests"]:
            record["mod_tests"] = row["mod_tests"]
        if row["series"]:
            record["series"] = row["series"]
        self.store.append(record)


def _skip_note(text):
    """A skipped history write: an info note, so it is in the full log and the markers but not on the board
    console (which shows info notes only at the `all` detail level)."""
    note("info", text)


def history_start(repo=".", history=None, history_key=None):
    """Subscribe this process's History to the bus (once).  Does nothing when history is disabled.  `history` is a
    prebuilt History, for tests.  `history_key` names the history instead of JUNEAU_TERMINAL_HISTORY_KEY, without touching
    the environment."""
    global _history
    if _history is not None or not history_enabled():
        return
    _history = subscribe(history or History(HistoryStore(repo, script_name(), history_key, _skip_note)))


def history_series(name, values):
    """Record a named series of per-sub numbers, `{sub: number}`, on the innermost running top-level row (spec 4.3).
    Does nothing without a running row or when history is off; never raises."""
    try:
        if _history is None or not isinstance(name, str) or not re.fullmatch(r"[a-z0-9_.]{1,64}", name):
            return
        step_id = _history.current()
        if step_id is None:
            return
        for sub, value in values.items():
            if isinstance(value, (int, float)) and not isinstance(value, bool) and value == value \
                    and abs(value) != float("inf"):
                publish("series", step=step_id, name=name, sub=str(sub), value=float(value))
    except Exception:
        pass


def make_estimator(repo, script, store=None, history_key=None, alias=None):  # NOSONAR python:S3776 - orchestration flow kept in one function; splitting would only scatter it
    """The Board's estimator: fn(step, tool, sig) -> Estimate or None, from this script's history in `repo` (spec 5.3).
    The store is read afresh for each lookup.  A `tool` of None takes the tool of the newest record for the step that
    matches `sig` (else the newest record's).  Like-for-like records are those with the same `sig` (spec 5.1).  When
    this script's records give no estimate for the step, the other scripts' histories in the same directory are asked
    (push.py's pending rows for the steps test.py records): the one whose newest record for the step is the latest
    wins.  Step ids are assumed unique across one repo's scripts.  `alias` is {step: (key, script, step, tool)}: when the
    step's own history gives no estimate or none with a test count, the count (only) is read from that other history.
    Off when history is disabled."""
    if not history_enabled():
        return lambda step, tool, sig=None: None
    store = store or HistoryStore(repo, script, history_key)

    def lookup(records, tool, sig):
        if tool is None and records:
            same = [r for r in records if sig and r.get("sig") == sig]
            tool = (same or records)[-1]["tool"]
        return estimate_from([r for r in records if r["tool"] == tool], sig)

    cache = {}      # sibling path -> ((mtime_ns, size), records): the Board asks per pending row, per redraw

    def sibling_read(sibling):
        try:
            st = sibling.stat()
        except OSError:
            return []
        key = (st.st_mtime_ns, st.st_size)
        hit = cache.get(sibling)
        if hit is None or hit[0] != key:
            hit = cache[sibling] = (key, HistoryStore(repo, sibling.stem, history_key).read())
        return hit[1]

    def sibling_records(step):
        """The records for step from the sibling whose newest one is the latest.  A sibling file is re-read only when
        its size or mtime changed (a sibling script appending while this one runs)."""
        path = getattr(store, "path", None)
        best = None
        if path is None:
            return best
        try:
            siblings = sorted(path.parent.glob("*.jsonl"))
        except OSError:
            return best
        for sibling in siblings:
            if sibling == path:
                continue
            records = [r for r in sibling_read(sibling) if r["step"] == step]
            if records and (best is None or records[-1].get("ts", "") > best[-1].get("ts", "")):
                best = records
        return best

    def base(step, tool, sig=None):
        own = lookup([r for r in store.read() if r["step"] == step], tool, sig)
        if own is not None:
            return own
        records = sibling_records(step)
        return lookup(records, tool, sig) if records else None

    def estimator(step, tool, sig=None):
        own = base(step, tool, sig)
        if not alias or step not in alias or (own is not None and own.tests):
            return own
        key, a_script, a_step, a_tool = alias[step]     # estimator-only: never a write path
        found = lookup([r for r in HistoryStore(repo, a_script, key).read() if r["step"] == a_step], a_tool, None)
        if found is None or not found.tests:
            return own
        if own is not None:
            return own._replace(tests=found.tests)
        return found._replace(wall_s=None, units=None, rate=None, kinds=None, subs=None, mod_tests=None)

    return estimator


def prune_full_logs(keep=FULL_LOG_KEEP):
    """Delete all but the newest `keep` full logs (*.log) and, separately, the newest `keep` board logs
    (*.board.log) in full_log_dir(), best-effort."""
    try:
        logs = list(full_log_dir().glob("*.log"))
        stats = {p: p.stat().st_mtime for p in logs}
    except OSError:
        return
    board = [p for p in logs if p.name.endswith(BOARD_SUFFIX)]
    full = [p for p in logs if not p.name.endswith(BOARD_SUFFIX)]
    for group in (full, board):
        for old in sorted(group, key=lambda p: stats[p], reverse=True)[keep:]:
            try:
                old.unlink()
            except OSError:
                pass


class Sinks:
    """Where the full and board streams go.  Arguments beat JUNEAU_TERMINAL_* environment variables.
    A board or none console with no full log gets default_full_log(), and with no board log either, the
    default_board_log() beside it.  Both are exported, so child scripts share them."""

    def __init__(self, console=None, full_log=None, board_log=None):
        self.console = console or os.environ.get("JUNEAU_TERMINAL_CONSOLE") or "full"
        if self.console not in CONSOLE_MODES:
            raise ValueError(f"console must be one of {CONSOLE_MODES}, not {self.console!r}")
        full = full_log or os.environ.get("JUNEAU_TERMINAL_FULL_LOG")
        if not full and self.console in ("board", "none"):
            # Board and none always have a log: to tail, and to recover the output nothing else shows.  Exported, so later Sinks() and child scripts write the same one.
            full = str(default_full_log())
            os.environ["JUNEAU_TERMINAL_FULL_LOG"] = full
            if not (board_log or os.environ.get("JUNEAU_TERMINAL_BOARD_LOG")):
                board_log = default_board_log(full)
                os.environ["JUNEAU_TERMINAL_BOARD_LOG"] = board_log
        self.full_path = self._resolve(full)
        self.board_path = self._resolve(board_log or os.environ.get("JUNEAU_TERMINAL_BOARD_LOG"))
        self._full = None
        self._board = None

    @staticmethod
    def _resolve(path):
        """Relative log paths live under $TERMINAL_ARTIFACTS when it is set, otherwise under the current directory."""
        if not path:
            return None
        p = Path(path)
        if not p.is_absolute() and artifacts_dir() is not None:
            p = artifacts_dir() / p
        return p

    @property
    def is_default(self):
        """True when output is exactly what running the tool directly would show."""
        return self.console == "full" and self.full_path is None and self.board_path is None

    def open(self):
        """Open the log files for append, creating parent directories."""
        if self.full_path is not None:
            self.full_path.parent.mkdir(parents=True, exist_ok=True)
            self._full = open(self.full_path, "ab")
        if self.board_path is not None:
            self.board_path.parent.mkdir(parents=True, exist_ok=True)
            self._board = open(self.board_path, "ab")

    def close(self):
        for f in (self._full, self._board):
            if f is not None:
                f.close()
        self._full = self._board = None

    def write_full(self, chunk):
        """chunk is raw bytes exactly as the tool wrote them."""
        if self._full is not None:
            self._full.write(chunk)
            self._full.flush()
        if self.console == "full":
            sys.stdout.flush()
            buffer = getattr(sys.stdout, "buffer", None)
            if buffer is not None:
                buffer.write(chunk)
                buffer.flush()
            else:
                sys.stdout.write(chunk.decode("utf-8", errors="replace"))
                sys.stdout.flush()
            if chunk:
                _seen(chunk.endswith(b"\n"))

    def write_board(self, text):
        """text is one board line without its newline."""
        if _console is not None:
            return          # the session's Console renders the board view instead
        if self._board is not None:
            self._board.write((text + "\n").encode("utf-8"))
            self._board.flush()
        if self.console == "board":
            _out((tint(text) if _colour_stdout() else text) + "\n")


# ---------------------------------------------------------------------------------------------------------------------
# Parsers
#
# A parser is pure: it turns lines into events and never writes output.  Event tuples:
#   ("sub_start", id, n, title)          ("sub_end", id, status, ms)
#   ("tests", id, total, fail, err, skip) ("report", id, kind, path)
#   ("note", level, text, id)            ("cond", text)
#   ("class_done", id, outcome)          ("compiled", id, ok)          ("tested", id)
#   ("reactor", size, [pom sub ids], tests_mode[, [trailing pom sub ids][, keep]])    ("failure", text, id)
#   ("progress", id, text)               bus only (step_progress), never a marker
#   ("units", id, total, kind)           ("unit", id, done, outcome)   bus only (units / unit), never a marker
#   ("unit_fix", id, index, outcome)     ("series", id, name, sub, value)   bus only (unit_fix / series)
#   ("unit_start", unit, title, src)     ("unit_dot", unit, outcome)   ("unit_end", unit, status, src)
#   ("unit_bar", id)                     bus only: the sub-row is drawn as a percent bar of its tests (a concurrent run's module)
#   ("unit_goal", unit, "gpg:sign")      bus only: the plugin goal a module runs after its tests
#                                        bus only, under the parser's own step: a unit line, never a child step
#   poll() and finish() return the same tuples; render(line) returns text, not events (see Parser.render)
# ---------------------------------------------------------------------------------------------------------------------

ANSI_RE = re.compile(r"\x1b\[[0-9;?]*[A-Za-z]|\x1b\][^\x07\x1b]*(?:\x07|\x1b\\)")


def strip_ansi(text):
    return ANSI_RE.sub("", text)


def _program_index(cmd):  # NOSONAR python:S3776 - orchestration flow kept in one function; splitting would only scatter it
    """Index of the real program in cmd, past the launchers in front of it (env with its options and NAME=value pairs,
    npx/bunx, pnpm/yarn, npm exec); len(cmd) if nothing follows them.  A parser that edits argv inserts its options
    after this program, not after cmd[0].  Kept here because juneau_terminal must run without juneau_terminal_scripts;
    juneau_terminal_scripts.parsers.program_index is the same walk (a test holds them together)."""
    i = 0
    while i < len(cmd):
        prog = os.path.basename(cmd[i].replace("\\", "/"))
        if prog == "env":
            i += 1
            while i < len(cmd):
                a = cmd[i]
                if a in ("-u", "--unset"):
                    i += 2
                elif a in ("-i", "--ignore-environment", "-") or a.startswith("--unset=") or ("=" in a and not a.startswith("-")):
                    i += 1
                else:
                    break
        elif prog in ("npx", "bunx"):
            i += 1
            while i < len(cmd) and cmd[i].startswith("-"):
                i += 1
        elif prog == "pnpm":
            i += 2 if cmd[i + 1:i + 2] in (["exec"], ["dlx"]) else 1
        elif prog == "yarn":
            i += 2 if cmd[i + 1:i + 2] in (["run"], ["exec"], ["dlx"]) else 1
        elif prog == "npm" and cmd[i + 1:i + 2] == ["exec"]:
            i += 3 if cmd[i + 2:i + 3] == ["--"] else 2
        else:
            return i
    return len(cmd)


class Parser:
    """Base parser: no sub-steps, no counts.  step_id and interactive are set by the runner before prepare().

    interactive is True when the tool runs under a terminal (tty=True or --pty): prepare() must not then change what the
    tool prints (no --console=plain), only add side channels such as a report file.  A parser that sets rewrites_log
    gets render() called for every complete output line in piped mode, and the full log holds what it returns.

    cr_lines makes the runner hand on_line every carriage-return-terminated piece of the output as it arrives (a
    progress meter that rewrites one line), instead of only the last piece of each newline-terminated line.

    BARS names the bar units a caller may pick with run_tool(..., bar=); bar is the one picked (None: the parser's
    default), set by the runner before prepare() like step_id."""

    name = "base"
    interactive = False
    rewrites_log = False
    cr_lines = False
    BARS = ()
    bar = None

    def __init__(self):
        self.step_id = None

    def prepare(self, cmd, env, cwd):  # NOSONAR python:S1172 - base hook; subclasses use cwd
        """May adjust the command or environment; called once before the tool starts, in piped, tty and PTY mode."""
        return cmd, env

    def on_line(self, line):
        return self.handle(strip_ansi(line))

    def handle(self, line):  # NOSONAR python:S1172 - base hook; subclasses use line
        return []

    def poll(self):
        """Called on every pass of the runner's read loop, output or not (at least every 0.1 s): events from a side
        file the tool writes."""
        return []

    def finish(self, exit_code):  # NOSONAR python:S1172 - base hook; subclasses use exit_code
        return []

    def close(self):
        """Called once after the step, however it ended (finish, cancel, error, the tool not starting): remove temp
        files.  Called even after the parser was disabled by an error."""

    def render(self, line):
        """The full log's text for one output line (rewrites_log only, piped mode only).  The runner adds a newline
        unless the text ends with one; "" drops the line.  Under a terminal the log is always the tool's own bytes."""
        return line


class GenericParser(Parser):
    """Board output is the last 40 lines, on a non-zero exit only."""

    name = "generic"
    TAIL = 40

    def __init__(self):
        super().__init__()
        self.recent = collections.deque(maxlen=self.TAIL)

    def handle(self, line):
        self.recent.append(line)
        return []

    def finish(self, exit_code):
        if exit_code == 0 or not self.recent:
            return []
        return [("cond", line) for line in self.recent] + [("failure", "\n".join(self.recent), self.step_id)]


def _seconds(text):
    """'7.513 s' -> 7.513, '02:45 min' -> 165.0, '01:28 h' -> 5280.0."""
    text = text.strip()
    m = re.match(r"^(\d+):(\d+)\s*(min|h)?$", text)
    if m:
        a, b, unit = int(m.group(1)), int(m.group(2)), m.group(3)
        return a * 3600 + b * 60 if unit == "h" else a * 60 + b
    m = re.match(r"^([\d.]+)\s*s?$", text)
    return float(m.group(1)) if m else 0.0


def _fmt_seconds(seconds):
    return f"{seconds:.1f}s"


def _slug(text):
    return re.sub(r"[^A-Za-z0-9._-]+", "-", text).strip("-").lower() or "module"


def read_pom_tree(root, packaging=None):  # NOSONAR python:S3776 - orchestration flow kept in one function; splitting would only scatter it
    """Walk pom.xml and its <modules> recursively.  Returns ({artifactId: dir}, {name: artifactId}).  When packaging
    is a dict, it is filled with {artifactId: packaging} (jar when the pom doesn't say)."""
    dirs, names = {}, {}
    seen = set()

    def local(tag):
        return tag.rsplit("}", 1)[-1]

    def walk(d):  # NOSONAR python:S3776 - orchestration flow kept in one function; splitting would only scatter it
        d = Path(d)
        pom = d / "pom.xml"
        if pom in seen or not pom.is_file():
            return
        seen.add(pom)
        try:
            top = ET.parse(pom).getroot()
        except ET.ParseError:
            return
        artifact = name = None
        kind = "jar"
        modules = []
        for child in top:
            tag = local(child.tag)
            if tag == "artifactId":
                artifact = (child.text or "").strip()
            elif tag == "name":
                name = (child.text or "").strip()
            elif tag == "packaging":
                kind = (child.text or "").strip() or "jar"
            elif tag == "modules":
                modules = [(m.text or "").strip() for m in child if local(m.tag) == "module"]
        if artifact:
            dirs[artifact] = d
            if packaging is not None:
                packaging[artifact] = kind
            if name and "${" not in name:
                names[name] = artifact
        for m in modules:
            walk(d / m)

    walk(root)
    return dirs, names


class MavenParser(Parser):
    """Reactor-aware Maven output: module sub-steps, Surefire counts, reports and failure notes."""

    name = "maven"
    BARS = ("modules", "reactor")
    BUILDING = re.compile(r"^\[INFO\] Building (.+?) (\S+)\s+\[(\d+)/(\d+)\]\s*$")   # NOSONAR python:S8786 - one bounded Maven log line; the lazy name group needs the overlap to split name from version
    LONE_BUILDING = re.compile(r"^\[INFO\] Building \S")     # only right under a header: the jar plugin has its own
    SUMMARY_HEAD = re.compile(r"^\[INFO\] Reactor Summary")
    # Maven drops the dot leader when the name fills the column, so the dots are optional.
    SUMMARY_ROW = re.compile(r"^\[INFO\] (.+?)(?: \.+)? (SUCCESS|FAILURE|SKIPPED)(?: \[\s*([^\]]+?)\s*\])?\s*$")  # NOSONAR python:S8786 - one bounded Maven log line; the lazy name group needs the overlap to find the status
    HEADER = re.compile(r"^\[INFO\] -+< (\S+):(\S+) >-+\s*$")  # NOSONAR python:S8786 - one bounded Maven log line; the greedy group must split at the last colon
    ORDER_HEAD = re.compile(r"^\[INFO\] Reactor Build Order:\s*$")
    ORDER_ROW = re.compile(r"^\[INFO\] (.+?)\s+\[(\w[\w-]*)\]\s*$")  # NOSONAR python:S8786 - one bounded Maven log line; the lazy name group needs the overlap before the bracketed id
    UPLOADING = re.compile(r"^\[INFO\] Uploading to \S+: (\S+)")
    ANY_PLUGIN = re.compile(r"^\[INFO\] --- (\S+?):(\S+):(\S+) \(.*\) @ (\S+) ---")  # NOSONAR python:S8786 - one bounded Maven log line; the colon-separated coordinates overlap by design
    COMPILE_PATH = re.compile(r"^\[ERROR\] (\S+\.java):\[")
    SKIP_TESTS = re.compile(r"(?:^|\s)-D(?:skipTests|maven\.test\.skip)(?:=true)?(?=\s|$)")
    FILE_OPTION = re.compile(r"(?:^|\s)(?:-f|--file)(?:=|\s+)(\S+)")
    # Goals that stop before Surefire: a build of only these has no tests to count, so its modules count at their end.
    PRE_TEST_GOALS = frozenset((
        "clean", "validate", "initialize", "generate-sources", "process-sources", "generate-resources",
        "process-resources", "compile", "process-classes", "generate-test-sources", "process-test-sources",
        "generate-test-resources", "process-test-resources", "test-compile", "process-test-classes"))
    # A plugin goal (prefix:goal, or groupId:artifactId[:version]:goal) runs no tests unless it is one of these plugins.
    # release:perform deploys (and so tests); release:prepare forks the plugin's preparation goals (clean verify by default).
    PLUGIN_TEST_PREFIXES = ("surefire", "failsafe", "release")
    VALUE_OPTIONS = frozenset((   # options whose value can follow as the next word
        "-pl", "--projects", "-f", "--file", "-T", "--threads", "-P", "--activate-profiles", "-D", "--define",
        "-s", "--settings", "-gs", "--global-settings", "-t", "--toolchains", "-rf", "--resume-from",
        "-l", "--log-file", "-b", "--builder"))
    MAVEN_PROGRAMS = ("mvn", "mvnw", "mvn.cmd", "mvnw.cmd")
    CLASS_LINE = re.compile(      # searched, not anchored: a verbose test run elsewhere can leave a line open for this one to land on
        r"(?:\[(?:INFO|WARNING|ERROR)\] )?Tests run: (\d+), Failures: (\d+), Errors: (\d+), Skipped: (\d+), "
        r"Time elapsed: [\d.,]+ s(?: <<< (?:FAILURE|ERROR)!)? -- in (.+)$")    # a @DisplayName can hold spaces
    CLASS_TIME = re.compile(r"Time elapsed: ([\d.,]+) s")      # kept apart from CLASS_LINE so its group numbers stay put
    FAILED_TEST = re.compile(r"^(?:\[(?:ERROR|WARNING)\] )?\S.+ <<< (?:FAILURE|ERROR)!\s*$")  # NOSONAR python:S8786 - one bounded surefire line; the marker must be the last one on the line
    COMPILE_ERROR = re.compile(r"^\[ERROR\] \S+\.java:\[\d+,\d+\] .+")
    COMPILE_GOAL_FAILED = re.compile(r"^\[ERROR\] Failed to execute goal \S+:maven-compiler-plugin:\S+ \(.*\) on project ([^\s:]+)")  # NOSONAR python:S8786 - one bounded Maven log line; the execution id in parentheses is free text
    # A module can run a non-Surefire suite under the exec plugin (juneau-terminal's Python unittest).  Its summary counts
    # only between that plugin's header and the next one, and only in unittest's own two-line shape.
    EXEC_GOALS = ("exec", "exec-maven-plugin")
    UNITTEST_EXEC = re.compile(r"\(python-unittest\) @ ")    # the execution id of that suite's header
    UNITTEST_RAN = re.compile(r"(?:^|\s)Ran (\d+) tests? in ([\d.]+)s\s*$")
    UNITTEST_RESULT = re.compile(r"(?:^|\s)(?:OK(?: \(([^)]*)\))?|FAILED \(([^)]*)\))\s*$")
    UNITTEST_COUNT = re.compile(r"(failures|errors|skipped)=(\d+)")
    STATUS = {"SUCCESS": "ok", "FAILURE": "fail", "SKIPPED": "skip"}
    FAILURE_TRACE_LINES = 10
    STALE_SLACK_SECONDS = 2.0

    def __init__(self):
        super().__init__()
        self.dirs, self.names = {}, {}
        self.parallel = False
        self.cwd = None
        self.started = time.time()
        self.total = self.fail = self.err = self.skip = 0
        self.mod = {}                    # sub id -> [total, fail, err, skip]
        self.open = {}                   # sub id -> (name, start time)
        self.ended = set()
        self.ended_ok = set()            # sub ids closed as "ok" before the Reactor Summary; a summary FAILURE overrides that
        self.titles = {}                 # sub id -> name
        self.sub_of = {}                 # display name -> sub id, so the Reactor Summary finds what Building opened
        self.header_artifact = None      # artifactId of the nearest preceding `< g:a >` header
        self.surefire_sub = None
        self.exec_pending = []           # sub ids of exec unittest modules still owed their `Ran N tests` summary, oldest first
        self.ran_line = None         # (owning sub id, tests, seconds) from a `Ran N tests` line still waiting for its result line
        self.surefire_s = {}             # sub id -> summed class seconds, for the history `series` entry
        self.class_cache = {}            # test class FQN -> artifactIds of the modules containing it
        self.packaging = {}              # artifactId -> packaging
        self.order_poms = []             # sub ids of the pom-packaged members built before the block's first real module
        self.order_tail = []             # sub ids of the pom-packaged members built after it (an aggregator root)
        self.in_order = False            # inside the Reactor Build Order block
        self.order_members = []          # (title, packaging) rows read so far
        self.phase = {}                  # artifactId -> compile, testCompile, compiled, surefire, tested or done
        self.compile_failed = set()      # sub ids already painted red by a compile error
        self.last_compiler = None        # artifactId of the last compiler:* header
        self.tests_mode = True
        self.reactor_sent = False
        self.goal_of = None              # (module sub id, goal) of the last unit_goal sent, for the upload lines under it
        self.building_seen = False
        self.in_summary = False
        self.summary_index = 0
        self.failed_modules = []
        self.failure_trace = []
        self.trace_left = 0
        self.cond_window = 0
        self.first_error = None
        self.structure_seen = False
        self.after_header = False        # the previous line was a `< g:a >` header
        self.lone_building_seen = False  # a header's Building line had no [k/n]: Maven is building one project
        self.concurrent = []             # module dirs of a command running one prefixed `mvn -f <dir>/pom.xml` per module
        self.concurrent_sent = False
        self.concurrent_done = []        # those whose BUILD line has arrived, in order
        self.concurrent_subs = {}        # module dir -> [sub id, start time, [tests, failures, errors, skipped]], while it runs
        self.lone_sized = False          # the reactor was re-sized to that one project at its Building line
        self.generic = GenericParser()

    def prepare(self, cmd, env, cwd):
        self.started = time.time()
        self.cwd = Path(cwd) if cwd else Path.cwd()
        # A "sh -c" command is one string, so look for options at a word boundary rather than as whole arguments.
        at = _program_index(cmd) + 1
        args = " ".join(cmd[at:])
        root = self.cwd
        m = self.FILE_OPTION.search(args)
        if m:
            pom = self.cwd / m.group(1)
            root = pom.parent if pom.suffix == ".xml" else pom
        self.packaging = {}
        self.dirs, self.names = read_pom_tree(root, self.packaging)
        self.parallel = any(re.search(r"(?:^|\s)(?:-T|--threads)", a) for a in cmd[at:])
        files = list(dict.fromkeys(re.findall(r"(?:^|\s)-f\s+(\S+)/pom\.xml", args)))
        self.concurrent = files if len(files) > 1 else []
        self.tests_mode = not self.SKIP_TESTS.search(args) and not self._pre_test_goals(args)
        return cmd, env

    def _pre_test_goals(self, args):
        """True when every goal in args runs no tests (a lifecycle phase before test, clean, or a non-test plugin goal);
        no goals at all is False."""
        words = args.split()
        prog = next((i for i, w in enumerate(words) if os.path.basename(w) in self.MAVEN_PROGRAMS), None)
        if prog is not None:     # a "sh -c" string: the goals follow the mvn word, not the launchers before it
            words = words[prog + 1:]
        goals, skip = [], False
        for w in words:
            if skip:
                skip = False
            elif w.startswith("-"):
                skip = w in self.VALUE_OPTIONS
            else:
                goals.append(w)
        return bool(goals) and all(self._runs_no_tests(g) for g in goals)

    def _runs_no_tests(self, goal):
        """A lifecycle phase before test, or a plugin goal whose plugin is not Surefire, Failsafe or Release."""
        if goal in self.PRE_TEST_GOALS:
            return True
        return ":" in goal and not any(p in goal for p in self.PLUGIN_TEST_PREFIXES)

    def _first_size(self):
        """The first reactor estimate: the pom-tree size, minus pom-packaged modules in reactor mode (spec 3.1)."""
        if self.bar == "reactor":
            return sum(1 for a in self.dirs if self.packaging.get(a) != "pom")
        return len(self.dirs)

    def _reactor(self, size):  # NOSONAR python:S8495 - the event grows optional trailing fields; consumers check its length
        if self.bar == "reactor":    # the sixth field: absent from every event but a reactor-mode one
            return ("reactor", size, list(self.order_poms), self.tests_mode, list(self.order_tail or ()), True)
        if self.order_tail:     # the optional fifth field: absent when there is no trailing pom
            return ("reactor", size, list(self.order_poms), self.tests_mode, list(self.order_tail))
        return ("reactor", size, list(self.order_poms), self.tests_mode)

    def _has_tests(self, artifact):
        d = self.dirs.get(artifact)
        return d is None or any((d / "src" / "test" / lang).is_dir() for lang in ("java", "python"))

    def _plugin_header(self, plugin, goal, artifact, unittest=False):  # NOSONAR python:S3776 - orchestration flow kept in one function; splitting would only scatter it
        """Advance one artifact's compile/test phase at a plugin header; returns compiled/tested events.  unittest marks
        the header of the module's Python suite: the module's tests have not ended yet, so Surefire's phase is held open."""
        if self.packaging.get(artifact) == "pom":
            return []
        sub = f"{self.step_id}/{artifact}"
        phase = self.phase.get(artifact)
        events = []
        if phase == "testCompile" or (phase == "compile" and not self._has_tests(artifact)):
            phase = "compiled"
            if sub not in self.compile_failed:
                events.append(("compiled", sub, True))
            if self.tests_mode and not self._has_tests(artifact):
                phase = "done"
                events.append(("tested", sub))
        elif phase == "surefire" and not unittest:
            phase = "tested"
            events.append(("tested", sub))
        if plugin == "compiler":
            self.last_compiler = artifact
            if phase in (None, "compile"):
                phase = "testCompile" if goal == "testCompile" else "compile"
        elif plugin in ("surefire", "failsafe") and phase in ("compiled", "tested") and self.tests_mode:
            phase = "surefire"
        self.phase[artifact] = phase
        return events

    def _compile_error(self, line):
        """compiled(False) for the module the error's path is in (longest directory prefix), else the module of the
        last compiler header.  The first compile error of the run is also a failure."""
        m = self.COMPILE_PATH.match(line)
        artifact = None
        if m:
            path = m.group(1)
            path = os.path.realpath(path)
            matches = [(len(real), a) for a, real in ((a, os.path.realpath(d)) for a, d in self.dirs.items())
                       if path.startswith(real + os.sep)]
            artifact = max(matches)[1] if matches else None
        return self._mark_compile_failed(artifact or self.last_compiler, line)

    def _mark_compile_failed(self, artifact, line):
        """compiled(False) for the artifact once, and `line` as the run's first failure when none was sent yet."""
        events = []
        if artifact is not None:
            sub = f"{self.step_id}/{artifact}"
            if sub not in self.compile_failed:
                self.compile_failed.add(sub)
                events.append(("compiled", sub, False))
        if self.first_error is None:
            self.first_error = line
            events.append(("failure", line, self.step_id))
        return events

    def _compile_goal_failed(self, line):
        """A compiler goal failure names its project even when the error lines carry no source path."""
        return self._mark_compile_failed(self.COMPILE_GOAL_FAILED.match(line).group(1), line)

    def _sub(self, name):
        """Sub-step id `<step>/<artifactId>` for a module's display name; stable for the whole run.

        The artifactId comes from the pom tree, else from the nearest preceding `< g:a >` header, else the name is
        slugged.  A candidate already used by a different module is skipped, so ids stay unique under -T.
        """
        known = self.sub_of.get(name)
        if known is not None:
            return known
        for candidate in (self.names.get(name), self.header_artifact, _slug(name)):
            if not candidate:
                continue
            sub = f"{self.step_id}/{candidate}"
            if self.titles.get(sub, name) == name:
                self.sub_of[name] = sub
                return sub
        sub = f"{self.step_id}/{_slug(name)}-{len(self.sub_of) + 1}"
        self.sub_of[name] = sub
        return sub

    def _artifact_of(self, sub):
        return sub.split("/", 1)[1]

    def _counts(self, sub):
        return self.mod.setdefault(sub, [0, 0, 0, 0])

    def _attribute(self, fqn):
        """The module a test class ran in, from the reactor modules whose test-classes hold it.  A unique hit wins.
        The same FQN can live in several modules: then the last surefire/failsafe header's module when it is among
        them, else the first hit.  With no hit, the last header's module."""
        if fqn not in self.class_cache:
            package, _, simple = fqn.rpartition(".")
            rel = Path(*package.split(".")) / f"{simple}.class" if package else Path(f"{simple}.class")
            self.class_cache[fqn] = tuple(a for a, d in self.dirs.items()
                                          if (d / "target" / "test-classes" / rel).is_file())
        hits = self.class_cache[fqn]
        if len(hits) == 1:
            return f"{self.step_id}/{hits[0]}"
        if hits and self.surefire_sub not in {f"{self.step_id}/{a}" for a in hits}:
            return f"{self.step_id}/{hits[0]}"
        return self.surefire_sub

    def _xml_totals(self, directory):
        """Counts from TEST-*.xml written during this step (mtime at or after its start, less the slack), else None."""
        total = fail = err = skip = 0
        found = False
        cutoff = self.started - self.STALE_SLACK_SECONDS
        for f in sorted(Path(directory).glob("TEST-*.xml")):
            try:
                if f.stat().st_mtime < cutoff:
                    continue
                root = ET.parse(f).getroot()
            except (OSError, ET.ParseError):
                continue
            found = True
            total += int(root.get("tests", 0))
            fail += int(root.get("failures", 0))
            err += int(root.get("errors", 0))
            skip += int(root.get("skipped", 0))
        return [total, fail, err, skip] if found else None

    def _end_module(self, sub, status, seconds):  # NOSONAR python:S3776 - orchestration flow kept in one function; splitting would only scatter it
        """Close a module: exact per-module counts and reports from its report directories, then the sub_end."""
        events = []
        if sub in self.exec_pending:
            self.exec_pending.remove(sub)   # the module ended without a summary, so it is owed none
        artifact = self._artifact_of(sub)
        if self.phase.get(artifact) == "surefire":
            self.phase[artifact] = "tested"
            events.append(("tested", sub))
        name = self.titles.get(sub, self._artifact_of(sub))
        module_dir = self.dirs.get(self._artifact_of(sub))
        if status != "skip" and module_dir is None:
            events.append(("note", "info", f"Test reports for module {name} were not located", sub))
        elif status != "skip":
            exact = None
            for dirname in ("surefire-reports", "failsafe-reports"):
                reports = module_dir / "target" / dirname
                if reports.is_dir():
                    found = self._xml_totals(reports)
                    if found is not None:
                        events.append(("report", sub, "surefire", str(reports)))
                        exact = found if exact is None else [a + b for a, b in zip(exact, found)]
            if exact is not None:
                self.mod[sub] = exact
        counts = self.mod.get(sub)
        if counts is not None:
            events.append(("tests", sub, *counts))
        events.append(("sub_end", sub, status, int(seconds * 1000)))
        glyph = {"ok": "✓", "fail": "✗", "skip": "–"}[status]
        line = f"{glyph} {name}  {_fmt_seconds(seconds)}"
        if counts is not None and counts[0]:
            line += f"  {counts[0]} tests"
            if counts[1] + counts[2]:
                line += f", {counts[1] + counts[2]} failed"
        events.append(("cond", line))
        self.ended.add(sub)
        if status == "ok":
            self.ended_ok.add(sub)
        else:
            self.ended_ok.discard(sub)
        self.open.pop(sub, None)
        return events

    NESTED = re.compile(r"^(\[(?:INFO|WARNING|ERROR)\]) \[(INFO|WARNING|ERROR)\] ")
    PERFORM_PHASE = re.compile(r"^\[INFO\] (\d+/\d+) perform:(\S+)\s*$")

    def handle(self, line):
        return self._concurrent_events(line) + self._handle(line)

    CONCURRENT_BUILD = re.compile(r"^\[([^\]\s]+)\] (?:\[INFO\] )?BUILD (SUCCESS|FAILURE)\b")
    CONCURRENT_PREFIX = re.compile(r"^\[([^\]\s]+)\] (.*)$")

    def _concurrent_open(self):
        """The opening events of every concurrent module's sub-row, once; nothing on later lines."""
        if self.concurrent_sent:
            return []
        self.concurrent_sent = True
        events = [("units", self.step_id, len(self.concurrent), "modules")]
        for n, module in enumerate(self.concurrent, 1):
            sub = f"{self.step_id}/{module.rstrip('/').rsplit('/', 1)[-1]}"
            self.concurrent_subs[module] = [sub, time.monotonic(), [0, 0, 0, 0]]
            events.append(("sub_start", sub, n, sub.rsplit("/", 1)[-1]))
            events.append(("unit_bar", sub))
        return events

    def _concurrent_events(self, line):
        """A command that runs one `mvn -f <module>/pom.xml` per module at once, each line prefixed `[<module>] `
        (scripts/test.py's Browser Tests): the prefix hides the reactor lines, so each module is a sub-row of the row,
        opened with the row and closed by its own BUILD line, with a dot per finished test class like a reactor's
        module line.  The row's own bar counts the modules, and its totals come from _handle, which reads every class
        line whatever its prefix."""
        if not self.concurrent:
            return []
        events = self._concurrent_open()
        prefixed = self.CONCURRENT_PREFIX.match(line)
        if prefixed is None or prefixed.group(1) not in self.concurrent:
            return events
        module, body = prefixed.group(1), prefixed.group(2)
        mine = self.concurrent_subs.get(module)
        c = self.CLASS_LINE.search(body)
        if c is not None and mine is not None:
            t, f, e, s = (int(c.group(i)) for i in range(1, 5))
            for i, v in enumerate((t, f, e, s)):
                mine[2][i] += v
            events.append(("tests", mine[0], *mine[2]))
            events.append(("class_done", mine[0], _pick((f + e, "fail"), (t and s == t, "skip"), default="pass")))
        m = self.CONCURRENT_BUILD.match(line)
        if m and module not in self.concurrent_done:
            self.concurrent_done.append(module)
            status = "ok" if m.group(2) == "SUCCESS" else "fail"
            events += self._concurrent_sub_end(module, status)       # before the unit: history counts a module at its end
            events.append(("unit", self.step_id, len(self.concurrent_done), "pass" if status == "ok" else "fail"))
        return events

    def _concurrent_sub_end(self, module, status):
        """The end of one concurrent module's sub-row, with its totals; nothing when it is not open."""
        mine = self.concurrent_subs.pop(module, None)
        if mine is None:
            return []
        return [("tests", mine[0], *mine[2]), ("sub_end", mine[0], status, int((time.monotonic() - mine[1]) * 1000))]

    def _handle(self, line):  # NOSONAR python:S3776 - orchestration flow kept in one function; splitting would only scatter it
        self.generic.handle(line)
        # release:perform runs a nested Maven whose lines the outer build logs again behind a second level tag
        # ("[INFO] [INFO] Building ..."): read them as the plain lines they carry.
        line = self.NESTED.sub(r"[\2] ", line)
        events = []
        m = self.PERFORM_PHASE.match(line)
        if m:       # the pre-build phases (checkout-project-from-scm clones the project for minutes) have no module yet
            events.append(("progress", self.step_id, f"perform {m.group(1)} {m.group(2)}"))
        after_header, self.after_header = self.after_header, False
        if not self.reactor_sent:
            self.reactor_sent = True
            if self.dirs:
                events.append(self._reactor(self._first_size()))
        if self.ORDER_HEAD.match(line):
            self.in_order, self.order_members = True, []
            return events
        if self.in_order:
            m = self.ORDER_ROW.match(line)
            if m:
                self.order_members.append((m.group(1), m.group(2)))
                return events
            if self.order_members and line.rstrip() == "[INFO]":
                self.in_order = False
                # a pom title absent from the pom tree stays in the module count but cannot be mapped to a sub id
                # only the poms built before the first real module are Setup poms; one built after it (an aggregator
                # root, last in the order) is on neither the Setup row nor the module bar
                first_real = next((i for i, (_, pkg) in enumerate(self.order_members) if pkg != "pom"),
                                  len(self.order_members))
                poms = [(i < first_real, f"{self.step_id}/{self.names[t]}")
                        for i, (t, pkg) in enumerate(self.order_members) if pkg == "pom" and t in self.names]
                self.order_poms = list(dict.fromkeys(i for lead, i in poms if lead))
                self.order_tail = list(dict.fromkeys(i for lead, i in poms if not lead))
                events.append(self._reactor(len(self.order_members)))
                return events
            if not self.order_members and line.rstrip() == "[INFO]":
                return events
            self.in_order = False
        m = self.HEADER.match(line)
        if m:
            self.header_artifact = m.group(2)
            self.after_header = True
            return events
        m = self.BUILDING.match(line)
        if m:
            self.structure_seen = True
            if not self.building_seen:
                self.building_seen = True
                events.append(self._reactor(int(m.group(4))))
            name, n = m.group(1), int(m.group(3))
            sub = self._sub(name)
            if not self.parallel:
                for prev in list(self.open):  # NOSONAR python:S7504 - _end_module() pops from self.open
                    events += self._end_module(prev, "ok", time.monotonic() - self.open[prev][1])
            self.titles[sub] = name
            self.open[sub] = (name, time.monotonic())
            events.append(("sub_start", sub, n, name))
            return events
        if after_header and self.LONE_BUILDING.match(line):
            self.lone_building_seen = True
            # one project of a bigger tree (-pl without --also-make): the running row is re-sized to it now, so it
            # draws as a one-module build (one in-flight cell, 0/1) rather than as the pom tree's bar until finish
            if len(self.dirs) > 1 and self.reactor_sent and not self.building_seen and not self.lone_sized:
                self.lone_sized = True
                events.append(("units", self.step_id, 1, "modules"))
        if self.SUMMARY_HEAD.match(line):
            self.in_summary = True
            self.structure_seen = True
            self.header_artifact = None
            return events
        if self.in_summary:
            row = self.SUMMARY_ROW.match(line)
            if row:
                name, status, took = row.group(1).strip(), self.STATUS[row.group(2)], row.group(3)
                sub = self._sub(name)
                self.summary_index += 1
                if sub in self.ended:
                    if status == "fail" and sub in self.ended_ok:
                        # closed "ok" at the next Building line (-fae / -fn keep building after a failure): the summary wins
                        self.failed_modules.append(name)
                        events += self._end_module(sub, "fail", _seconds(took) if took else 0.0)
                    return events
                if sub not in self.open:
                    self.titles[sub] = name
                    events.append(("sub_start", sub, self.summary_index, name))
                    self.open[sub] = (name, time.monotonic())
                if status == "fail":
                    self.failed_modules.append(name)
                events += self._end_module(sub, status, _seconds(took) if took else 0.0)
                return events
            if line.startswith("[INFO] ---"):
                if self.summary_index:
                    self.in_summary = False
                return events
            return events
        m = self.ANY_PLUGIN.match(line)
        if m:
            plugin = m.group(1)
            if plugin.startswith("maven-") and plugin.endswith("-plugin") and len(plugin) > 13:
                plugin = plugin[6:-7]
            held = plugin in self.EXEC_GOALS and m.group(3) == "exec" and bool(self.UNITTEST_EXEC.search(line))
            events += self._plugin_header(plugin, m.group(3), m.group(4), unittest=held)
            if held and self.packaging.get(m.group(4)) != "pom":
                # a silent run of minutes: name it on the module's line (its elapsed time runs there) and keep the module
                # uncounted until the summary, so the bar and the n/N do not read complete meanwhile
                events.append(("unit_goal", f"{self.step_id}/{m.group(4)}", "python-unittest"))
            if self.phase.get(m.group(4)) in ("tested", "done") and self.packaging.get(m.group(4)) != "pom":
                self.goal_of = (f"{self.step_id}/{m.group(4)}", f"{plugin}:{m.group(3)}")
                events.append(("unit_goal", *self.goal_of))
            if plugin in ("surefire", "failsafe"):
                self.surefire_sub = f"{self.step_id}/{m.group(4)}"
            if plugin in self.EXEC_GOALS and m.group(3) == "exec":
                sub = f"{self.step_id}/{m.group(4)}"
                if sub not in self.exec_pending:
                    self.exec_pending.append(sub)   # kept across other modules' headers: -T interleaves them before the summary
            if self.ran_line is not None and self.ran_line[0] == f"{self.step_id}/{m.group(4)}":
                self.ran_line = None    # only the owning module's own next header voids its pending pair; -T interleaves others
            return events
        if self.exec_pending:
            events += self._unittest_line(line)
            if events:
                return events
        m = self.UPLOADING.match(line)
        if m and self.goal_of:
            # the deploy goal's transfers can take minutes: say which artifact is going up
            return [("unit_goal", self.goal_of[0], f"{self.goal_of[1]} · uploading {m.group(1).rsplit('/', 1)[-1]}")]
        m = self.CLASS_LINE.search(line)
        if m:
            t, f, e, s = (int(m.group(i)) for i in range(1, 5))
            self.total += t
            self.fail += f
            self.err += e
            self.skip += s
            events.append(("tests", self.step_id, self.total, self.fail, self.err, self.skip))
            sub = self._attribute(m.group(5).rstrip())
            if sub is not None:
                secs = float(self.CLASS_TIME.search(line).group(1).replace(",", ""))
                self.surefire_s[sub] = self.surefire_s.get(sub, 0.0) + secs
                events.append(("series", self.step_id, "surefire_s", sub, round(self.surefire_s[sub], 3)))
                c = self._counts(sub)
                c[0] += t
                c[1] += f
                c[2] += e
                c[3] += s
                if sub in self.open:
                    events.append(("tests", sub, *c))
                events.append(("class_done", sub, _pick((f + e, "fail"), (t and s == t, "skip"), default="pass")))
            return events
        if self.FAILED_TEST.match(line):
            if not self.failure_trace:
                self.failure_trace = [line]
                self.trace_left = self.FAILURE_TRACE_LINES
            events.append(("cond", line))
            self.cond_window = self.FAILURE_TRACE_LINES
            return events
        if self.COMPILE_ERROR.match(line):
            events += self._compile_error(line)
        elif self.COMPILE_GOAL_FAILED.match(line):
            events += self._compile_goal_failed(line)
        if self.cond_window > 0:
            self.cond_window -= 1
            events.append(("cond", line))
            if self.trace_left > 0 and self.failure_trace:
                self.failure_trace.append(line)
                self.trace_left -= 1
            return events
        if line.startswith("[ERROR]") and line.strip() != "[ERROR]" and "Tests run:" not in line:
            events.append(("cond", line))
        elif line.startswith(("[INFO] BUILD ", "[INFO] Total time:")):
            events.append(("cond", line))
            if line.startswith("[INFO] BUILD FAILURE"):
                events += self._failure_note()
        return events

    def _unittest_line(self, line):
        """Credits a unittest summary (`Ran N tests in Xs`, then `OK` or `FAILED (...)`) to the exec module."""
        m = self.UNITTEST_RAN.search(line)
        if m:
            self.ran_line = (self.exec_pending[0], int(m.group(1)), float(m.group(2)))
            return []
        if self.ran_line is None or not line.strip():
            return []
        owner, tests, secs = self.ran_line
        self.ran_line = None
        m = self.UNITTEST_RESULT.search(line)
        if not m:
            return []
        found = {k: int(v) for k, v in self.UNITTEST_COUNT.findall(m.group(1) or m.group(2) or "")}
        f, e, s = found.get("failures", 0), found.get("errors", 0), found.get("skipped", 0)
        self.total += tests
        self.fail += f
        self.err += e
        self.skip += s
        if owner not in self.exec_pending:
            return []
        self.exec_pending.remove(owner)
        sub = owner
        self.surefire_s[sub] = self.surefire_s.get(sub, 0.0) + secs
        c = self._counts(sub)
        c[0] += tests
        c[1] += f
        c[2] += e
        c[3] += s
        events = [("tests", self.step_id, self.total, self.fail, self.err, self.skip),
                  ("series", self.step_id, "surefire_s", sub, round(self.surefire_s[sub], 3))]
        if sub in self.open:
            events.append(("tests", sub, *c))
        events.append(("class_done", sub, _pick((f + e, "fail"), (tests and s == tests, "skip"), default="pass")))
        artifact = self._artifact_of(sub)
        if self.phase.get(artifact) == "surefire":      # held open at the suite's header
            self.phase[artifact] = "tested"
            events.append(("tested", sub))
        return events

    def _failure_note(self):
        parts = []
        if self.failed_modules:
            parts.append("Module failed: " + ", ".join(self.failed_modules))
        if self.failure_trace:
            parts.append("\n".join(self.failure_trace))
        elif self.first_error:
            parts.append(self.first_error)
        text = "\n".join(parts) if parts else "Build failed"
        events = [("note", "error", text, self.step_id)]
        if self.failure_trace:
            events.append(("failure", "\n".join(self.failure_trace), self.step_id))
        return events

    def finish(self, exit_code):
        events = []
        for module in list(self.concurrent_subs):  # NOSONAR python:S7504 - _concurrent_sub_end() pops from concurrent_subs; a module whose BUILD line never arrived: its sub-row ends with the step
            events += self._concurrent_sub_end(module, "fail" if exit_code else "ok")
        for sub in list(self.open):   # NOSONAR python:S7504 - _end_module() pops from self.open; a module whose Reactor Summary row never arrived still gets its end
            events += self._end_module(sub, "skip", time.monotonic() - self.open[sub][1])
        if self.total:
            events.append(("tests", self.step_id, self.total, self.fail, self.err, self.skip))
        # A build of one project (a one-module tree, or -pl without --also-make in a bigger one) prints no [k/n]
        # Building suffix and no Reactor Summary, so nothing above counted it and the reactor is still the pom tree's
        # size: a success re-sizes it to the one project (unless its Building line already did) and counts it here,
        # or its bar never fills and its history record is never complete.  A bigger tree needs the project's own
        # Building line as well: a -q build of every module prints no structure either.
        one = len(self.dirs) == 1 or (len(self.dirs) > 1 and self.lone_building_seen)
        if exit_code == 0 and self.reactor_sent and one and not self.structure_seen:
            if not self.lone_sized:
                events.append(("units", self.step_id, 1, "modules"))
            events.append(("unit", self.step_id, 1, "pass"))
        if not self.structure_seen and exit_code != 0:
            self.generic.step_id = self.step_id
            events += self.generic.finish(exit_code)
        return events


def _engine_dir():
    return Path(__file__).resolve().parent


# Directory names, the installed wheel's and the .pyz's first, then the :zip's and the source tree's.
_PLUGIN_DIRS = ("juneau_terminal_pytest_plugin", "pytest_plugin")
_REPORTER_DIRS = ("juneau_terminal_playwright_reporter", "playwright_reporter")


def _archive_of(path):
    """The archive part of a module path inside a .zip or a .pyz (whichever suffix comes first), or None."""
    hits = [path.index(s + os.sep) + len(s) for s in (".zip", ".pyz") if s + os.sep in path]
    return path[:min(hits)] if hits else None


def _toolkit_archive():
    """The .zip or .pyz juneau_terminal_scripts was imported from, or None."""
    return _archive_of(getattr(sys.modules.get("juneau_terminal_scripts"), "__file__", None) or "")


def find_pytest_plugin():
    """The plugin-only directory to put on the child's PYTHONPATH so `-p juneau_terminal_pytest` imports, or None (spec 1.4).
    It holds nothing but the plugin module, so the suite under test never sees bootstrap, juneau_terminal or juneau_terminal_scripts.
    In an archive it is the plugin subdirectory of the archive (zipimport accepts `x.zip/pytest_plugin`); an archive
    that cannot be read is assumed to have the :zip's layout."""
    for name in _PLUGIN_DIRS:
        if (_engine_dir() / name / "juneau_terminal_pytest.py").is_file():
            return str(_engine_dir() / name)
    archive = _toolkit_archive()
    if archive is None:
        return None
    try:
        with zipfile.ZipFile(archive) as z:
            names = set(z.namelist())
    except (OSError, zipfile.BadZipFile):
        names = set()
    return archive + os.sep + next((n for n in _PLUGIN_DIRS if f"{n}/juneau_terminal_pytest.py" in names), "pytest_plugin")


_PLAYWRIGHT_REPORTER = "juneau_terminal_playwright.cjs"
_playwright_extracted = None       # the reporter extracted from the zip, once per process


def find_playwright_reporter(extract_dir=None):
    """The Playwright reporter file for --reporter, or None.  On disk it is in a reporter directory beside the engine, or
    the source tree's src/main/js/playwright_reporter/.  Node can't load from inside an archive, so from a .zip or .pyz
    the member is extracted once per process into a temp directory that is removed at exit.  With extract_dir (the
    juneau-terminal command's `path reporter`, which prints the path for later use) it is written to
    extract_dir/<sha256 prefix>/ instead and kept."""
    global _playwright_extracted
    for where in (*(_engine_dir() / n for n in _REPORTER_DIRS), _engine_dir().parent / "js" / "playwright_reporter"):
        if (where / _PLAYWRIGHT_REPORTER).is_file():
            return str(where / _PLAYWRIGHT_REPORTER)
    archive = _toolkit_archive()
    if archive is None:
        return None
    if _playwright_extracted is None or extract_dir is not None:
        try:
            with zipfile.ZipFile(archive) as z:
                names = set(z.namelist())
                member = next((f"{n}/{_PLAYWRIGHT_REPORTER}" for n in _REPORTER_DIRS
                               if f"{n}/{_PLAYWRIGHT_REPORTER}" in names), None)
                if member is None:
                    return None
                data = z.read(member)
        except (OSError, zipfile.BadZipFile):
            return None
        if extract_dir is not None:
            return _keep_reporter(Path(extract_dir).expanduser() / hashlib.sha256(data).hexdigest()[:12], data)
        directory = tempfile.mkdtemp(prefix="juneau-terminal-playwright-")
        atexit.register(shutil.rmtree, directory, ignore_errors=True)
        target = Path(directory) / _PLAYWRIGHT_REPORTER
        target.write_bytes(data)
        _playwright_extracted = str(target)
    return _playwright_extracted


def _keep_reporter(directory, data):
    """Write the reporter into directory unless the same bytes are already there; atomic, so a running node keeps its file."""
    directory.mkdir(parents=True, exist_ok=True)
    target = directory / _PLAYWRIGHT_REPORTER
    if not (target.is_file() and target.read_bytes() == data):
        fd, tmp = tempfile.mkstemp(dir=str(directory), prefix="." + _PLAYWRIGHT_REPORTER + ".")
        with os.fdopen(fd, "wb") as f:
            f.write(data)
        os.chmod(tmp, 0o644)  # NOSONAR python:S2612 - the reporter is public, non-secret code; mkstemp's 0600 would hide it from other readers of the cache
        os.replace(tmp, target)
    return str(target)


_RUNNERS = ("uv", "poetry", "pipenv", "pdm", "hatch", "rye")
# Launcher flags that take a separate value; their value (e.g. `--with pytest`) is not the program being run.
_RUNNER_VALUE_FLAGS = {"--with", "--with-requirements", "--with-editable", "--python", "-p", "--project", "--directory",
                       "--package", "--extra", "--group", "--env-file", "--from", "--index", "--index-url", "-w", "-e"}


def _is_pytest_name(arg):
    return os.path.basename(arg) in ("pytest", "py.test")


def _pytest_index(cmd):  # NOSONAR python:S3776 - orchestration flow kept in one function; splitting would only scatter it
    """Index of the token that launches pytest (pytest, py.test, or the `pytest` after `-m`), or -1.  Only the program
    position counts: cmd[0], the program after a launcher's `run` (past its flags and their values, or after `--`), or
    the module after `-m` -- so `tox -e pytest`, `make pytest` and `uv run --with pytest python -m foo` do not match.
    Launchers in front of the program (env and its options and NAME=value pairs, npx) are looked through."""
    if not cmd:
        return -1
    lead = _program_index(cmd)
    if lead:
        found = _pytest_index(cmd[lead:])
        return found + lead if found >= 0 else -1
    if _is_pytest_name(cmd[0]):
        return 0
    for i in range(len(cmd) - 1):
        if cmd[i] == "-m":
            return i + 1 if cmd[i + 1] == "pytest" else -1
    if os.path.basename(cmd[0]) in _RUNNERS and "run" in cmd[1:]:
        i = cmd.index("run", 1) + 1
        while i < len(cmd):
            a = cmd[i]
            if a == "--":
                i += 1
                break
            if not a.startswith("-"):
                break
            i += 2 if a in _RUNNER_VALUE_FLAGS else 1
        if i < len(cmd) and _is_pytest_name(cmd[i]):
            return i
    return -1


def _is_pytest_command(cmd):
    return _pytest_index(cmd) >= 0


class PytestParser(Parser):
    """pytest: junitxml report plus counts from the final summary line.  With the plugin's per-file counts the bar has a
    cell per test file (bar="tests": a cell per test, the files still closing their lines)."""

    name = "pytest"
    BARS = ("files", "tests")
    SUMMARY = re.compile(r"^(?:=+ )?(\d+ [a-z]+(?:, \d+ [a-z]+)*) in [\d.]+s(?: \(\d+:\d+:\d+\))?(?: =+)?\s*$")  # NOSONAR python:S5843 - one pytest summary line; splitting the pattern would hide its shape
    ITEM = re.compile(r"(?<!\d)(\d+) (passed|failed|skipped|errors?|xfailed|xpassed|deselected|warnings?)")
    SHORT = re.compile(r"^=+ short test summary info =+\s*$")
    # "test_f.py ..F.s  [ 43%]" or "[60/70]"; a wrapped line has no file name, and xdist never has one.
    PROGRESS = re.compile(r"^(?:((?![.FEsxX]+ )\S+) +)?([.FEsxX]+) +\[ *(?:(\d+%)|(\d+/\d+))\] *$")  # NOSONAR python:S5843 python:S8786 - one pytest progress line; splitting the pattern would hide its shape
    # Fallback (plugin never said hello): collected count, xdist worker line, verbose result lines, [k/N] counts.
    COLLECTED = re.compile(r"^collected (\d+) items?")
    WORKERS = re.compile(r"workers \[(\d+) items?\]")
    VERBOSE = re.compile(r"^(?:\[gw\d+\] \[\s*\d+%\] (PASSED|FAILED|ERROR|SKIPPED|XFAIL|XPASS) (\S+::\S+)"
                         r"|(\S+::\S+) (PASSED|FAILED|ERROR|SKIPPED|XFAIL|XPASS))")
    COUNT = re.compile(r"\[ *(\d+)/(\d+)\]\s*$")
    BARE_PERCENT = re.compile(r"^\s*\[ *(\d+)%\]\s*$")
    OUTCOME = {"passed": "pass", "xpassed": "pass", "failed": "fail", "error": "fail", "skipped": "skip", "xfailed": "skip",
               "PASSED": "pass", "XPASS": "pass", "FAILED": "fail", "ERROR": "fail", "SKIPPED": "skip", "XFAIL": "skip"}
    INDEX_LIMIT = 2000

    def __init__(self):
        super().__init__()
        self.report_path = None
        self.in_short = False
        self.counts = None
        self.last_file = None
        self.last_progress = None
        self.plugin = False
        self.done = 0
        self.n = 0
        self.failed = self.errors = self.skipped = 0
        self.index = OrderedDict()   # node id -> unit index, bounded: a late marker follows its test at once
        # File grain (plugin total marker with per-file test counts): one bar unit per test file, finished with its last test
        self.files = None            # file -> tests it holds; None until a total marker carries them
        self.file_seen = {}          # file -> tests finished so far
        self.file_state = {}         # file -> [any failed, all skipped]
        self.file_cell = {}          # finished file -> its bar index
        self.files_done = 0
        # File units (plugin file markers): one line per running test file, closed with its last test
        self.unit_open = {}          # open file -> whether any of its tests failed so far
        self.unit_closed = set()

    def prepare(self, cmd, env, cwd):  # NOSONAR python:S3776 python:S1172 - orchestration flow kept in one function, and cwd is part of the shared hook signature
        existing = None
        for i, a in enumerate(cmd):
            for flag in ("--junitxml", "--junit-xml"):
                if a == flag and i + 1 < len(cmd):
                    existing = cmd[i + 1]
                elif a.startswith(flag + "="):
                    existing = a.split("=", 1)[1]
        self.report_path = existing
        extra = []
        at = _pytest_index(cmd) + 1
        if (os.environ.get("JUNEAU_TERMINAL_PYTEST_PLUGIN") != "0" and at > 0
                and "no:juneau_terminal_pytest" not in cmd and "-pno:juneau_terminal_pytest" not in cmd):
            where = find_pytest_plugin()
            if where:
                extra += ["-p", "juneau_terminal_pytest"]
                env = dict(os.environ if env is None else env)
                old = env.get("PYTHONPATH")
                env["PYTHONPATH"] = where + (os.pathsep + old if old else "")
        if existing is None and reporting():
            if at == 0:         # not recognisably pytest (a wrapper): keep appending, before any `--`
                at = cmd.index("--") if "--" in cmd else len(cmd)
            directory = artifacts_dir() or Path(tempfile.mkdtemp(prefix="juneau-terminal-"))
            self.report_path = str(directory / f"{self.step_id.replace('/', '-')}-pytest.xml")
            extra.append(f"--junitxml={self.report_path}")
        if extra:
            cmd = list(cmd)
            cmd[at:at] = extra
        return cmd, env

    def _tests_event(self):
        return ("tests", self.step_id, self.done, self.failed, self.errors, self.skipped)

    def _plugin_event(self, line):  # NOSONAR python:S3776 - orchestration flow kept in one function; splitting would only scatter it
        try:
            m = json.loads(line[len("##pytest "):])
        except ValueError:
            return []
        if not isinstance(m, dict):
            return []
        kind = m.get("ev")
        if kind == "hello":
            self.plugin = True
            return []
        if kind == "file":
            name = m.get("f")
            return self._open_unit(name[:400]) if isinstance(name, str) and name else []
        if kind == "total":
            n = m.get("n")
            if isinstance(n, int) and n >= 0:
                self.n = n
                files = m.get("f")
                if isinstance(files, dict) and files and all(isinstance(v, int) for v in files.values()):
                    changed = self.files is None or len(files) != len(self.files)
                    self.files = files
                    if self._by_file():
                        return [("units", self.step_id, len(files), "files")] if changed else []
                elif self._by_file():
                    return []
                return [("units", self.step_id, n, "tests")]
            return []
        if kind != "test":
            return []
        outcome = m.get("o")
        unit = self.OUTCOME.get(outcome)
        if unit is None:
            return []
        if m.get("late"):
            self.errors += 1
            events = []
            fname = self._file_of(m.get("id"))
            if fname in self.unit_closed:
                events.append(("unit_dot", fname, "fail"))     # names the file without reopening it
            elif fname in self.unit_open:
                self.unit_open[fname] = True
            if self._by_file():
                if fname in self.file_cell:
                    events.append(("unit_fix", self.step_id, self.file_cell[fname], "fail"))
                elif fname in self.files:
                    self._file_note(fname, "error")
                idx = None
            else:
                idx = self.index.get(m.get("id"))
            if idx is not None:
                events.append(("unit_fix", self.step_id, idx, "fail"))
            events.append(self._tests_event())
            return events
        self.done += 1
        self.index[m.get("id")] = self.done - 1
        self.index.move_to_end(m.get("id"))
        if len(self.index) > self.INDEX_LIMIT:
            self.index.popitem(last=False)
        if outcome == "failed":
            self.failed += 1
        elif outcome == "error":
            self.errors += 1
        elif unit == "skip":
            self.skipped += 1
        fname = self._file_of(m.get("id"))
        if self.files is not None and fname in self.files:
            self.file_seen[fname] = self.file_seen.get(fname, 0) + 1     # closes the file's line, whatever the bar
        if not self._by_file():
            return [("unit", self.step_id, self.done, unit), self._tests_event()] + self._unit_dot(fname, unit)
        events = [self._tests_event()]
        if fname in self.files:
            self._file_note(fname, outcome)
            if self.file_seen[fname] >= self.files[fname] and fname not in self.file_cell:
                state = self.file_state[fname]
                self.file_cell[fname] = self.files_done
                self.files_done += 1
                events.insert(0, ("unit", self.step_id, self.files_done,
                                  _pick((state[0], "fail"), (state[1], "skip"), default="pass")))
        return events + self._unit_dot(fname, unit)

    def _by_file(self):
        """The bar counts test files: the plugin gave per-file counts and the caller didn't pick bar="tests"."""
        return self.files is not None and self.bar != "tests"

    def _open_unit(self, fname):
        """A file's unit line opens the first time the file is named (by its file marker, or by an orphan test)."""
        if fname in self.unit_open or fname in self.unit_closed:
            return []           # xdist names an interleaved file again: its elapsed keeps running
        self.unit_open[fname] = False
        return [("unit_start", fname, fname, "file")]

    def _unit_dot(self, fname, unit):
        """A finished test: a dot on its file's line, and the file's unit closes with its last test when the total
        marker gave per-file counts (else in finish)."""
        if fname in self.unit_closed:
            return [("unit_dot", fname, unit)]
        events = self._open_unit(fname)
        events.append(("unit_dot", fname, unit))
        self.unit_open[fname] = self.unit_open[fname] or unit == "fail"
        if self.files is not None and self.file_seen.get(fname, 0) >= self.files.get(fname, float("inf")):
            events.append(self._close_unit(fname))
        return events

    def _close_unit(self, fname):
        self.unit_closed.add(fname)
        return ("unit_end", fname, "fail" if self.unit_open.pop(fname) else "ok", "file")

    @staticmethod
    def _file_of(node_id):
        return str(node_id).split("::", 1)[0][:400]

    def _file_note(self, fname, outcome):
        state = self.file_state.setdefault(fname, [False, True])
        if outcome in ("failed", "error"):
            state[0] = True
        if self.OUTCOME.get(outcome) != "skip":
            state[1] = False

    def _set_n(self, n):
        if n == self.n:
            return []
        self.n = n
        return [("units", self.step_id, n, "tests")]

    def _advance(self, done, outcome):
        if done <= self.done:
            return []
        self.done = done
        return [("unit", self.step_id, done, outcome)]

    def handle(self, line):  # NOSONAR python:S3776 - orchestration flow kept in one function; splitting would only scatter it
        if line.startswith("##pytest "):
            return self._plugin_event(line)
        events = []
        if self.plugin:
            return self._summary_only(line)       # scraped progress ignored once the plugin said hello
        m = self.COLLECTED.match(line)
        if m:
            return self._set_n(int(m.group(1)))
        m = self.WORKERS.search(line)
        if m:
            return self._set_n(int(m.group(1)))
        m = None if self.in_short else self.VERBOSE.match(line)
        if m:
            word = m.group(1) or m.group(4)
            return self._advance(self.done + 1, self.OUTCOME[word])
        m = self.BARE_PERCENT.match(line)
        if m:
            if self.n:
                return self._advance(round(int(m.group(1)) * self.n / 100), None)
            return events
        progress = self.PROGRESS.match(line) if line.endswith("]") else None
        if progress:
            self.last_file = progress.group(1) or self.last_file
            text = progress.group(3) or progress.group(4)
            if self.last_file:
                text += f" · {self.last_file}"
            if text != self.last_progress:
                self.last_progress = text
                events.append(("progress", self.step_id, text))
            count = self.COUNT.search(line)
            if count:
                events += self._set_n(int(count.group(2)))
                events += self._advance(int(count.group(1)), None)
            else:
                events += self._advance(self.done + len(progress.group(2)), None)
            return events
        return self._summary_only(line)

    def _summary_only(self, line):
        events = []
        if self.SHORT.match(line):
            self.in_short = True
            events.append(("cond", line))
            return events
        m = self.SUMMARY.match(line)
        if m:
            c = {}
            for count, word in self.ITEM.findall(m.group(1)):
                c[word.rstrip("s") if word.startswith("error") else word] = int(count)
            total = sum(v for k, v in c.items() if k in ("passed", "failed", "skipped", "error", "xfailed", "xpassed"))
            self.counts = (total, c.get("failed", 0), c.get("error", 0), c.get("skipped", 0) + c.get("xfailed", 0))
            events.append(("tests", self.step_id, *self.counts))
            events.append(("cond", line))
            self.in_short = False
            return events
        if self.in_short or line.startswith(("FAILED ", "ERROR ")):
            events.append(("cond", line))
        return events

    def finish(self, exit_code):
        events = [self._close_unit(f) for f in list(self.unit_open)]   # NOSONAR python:S7504 - _close_unit() pops unit_open; no per-file counts, or the run stopped short
        if self.report_path and os.path.exists(self.report_path):
            events.append(("report", self.step_id, "junitxml", self.report_path))
        return events


class PlaywrightParser(Parser):
    """Playwright: counts from the final summary, and from the juneau_terminal_playwright reporter's ##playwright markers,
    which also draw one unit line per running test file, closed with its last test.  With the reporter the bar has a
    cell per test file, added when its last test finishes (bar="tests": a cell per test).  Without it (it never said
    hello) the bar counts the line reporter's [n/N] progress instead."""

    name = "playwright"
    BARS = ("files", "tests")
    MARKER = "##playwright "
    OUTCOMES = ("pass", "fail", "skip")
    PROGRESS = re.compile(r"^\[(\d+)/(\d+)\] ")
    FAILURE = re.compile(r"^\s+(\d+)\) ")
    SUMMARY = re.compile(r"^\s+(\d+) (passed|failed|skipped|flaky|interrupted|did not run)\b")
    BLOCK_LINES = 30

    def __init__(self):
        super().__init__()
        self.report_path = None
        self.run_count = 0
        self.total = 0
        self.failures = 0
        self.block_left = 0
        self.final = {}
        self.files = {}              # file -> tests it holds, from the reporter's begin marker
        self.unit_seen = {}          # file -> tests finished so far
        self.unit_open = {}          # open file -> whether any of its tests failed so far
        self.unit_closed = set()
        self.file_tally = {}         # file -> (tests finished, any failed, all skipped), for its bar cell
        self.file_cell = set()       # files whose bar cell is in
        self.injected = False        # prepare() added the reporter with its markers on
        self.hello = False           # the reporter said hello: the bar counts its final test lines
        self.done = 0                # tests finished, from the reporter
        self.failed = self.skipped = 0

    def prepare(self, cmd, env, cwd):  # NOSONAR python:S3776 python:S1172 - orchestration flow kept in one function, and cwd is part of the shared hook signature
        """Adds the juneau_terminal_playwright reporter through PW_TEST_REPORTER, which Playwright appends to the reporters
        of the playwright.config (or to its default reporter), so they still run and print as in a plain run.  The
        variable is undocumented: a Playwright that ignores it runs as plain, and finish() notes the missing reporter.
        Only when something reads it: markers, or a session's Console when not interactive.  Not when the caller names
        a reporter (--reporter, or a PW_TEST_REPORTER of its own), JUNEAU_TERMINAL_PLAYWRIGHT_REPORTER=0, or it can't be
        found.  Under markers with TERMINAL_ARTIFACTS the reporter writes the JSON report too.  Under a terminal it prints no
        markers and is added only for that report, so what Playwright prints is unchanged.  Outside one the html
        reporter never opens its report: with stdin a terminal it would serve it and wait."""
        env = dict(env if env is not None else os.environ)
        named = "PW_TEST_REPORTER" in env or any(a == "--reporter" or a.startswith("--reporter=") for a in cmd)
        directory = artifacts_dir() if reporting() else None
        wanted = directory is not None if self.interactive else reporting() or _console is not None
        opt_out = env.get("JUNEAU_TERMINAL_PLAYWRIGHT_REPORTER", os.environ.get("JUNEAU_TERMINAL_PLAYWRIGHT_REPORTER")) == "0"
        where = find_playwright_reporter() if wanted and not named and not opt_out else None
        if where:
            env["PW_TEST_REPORTER"] = where
            if self.interactive:
                env["JUNEAU_TERMINAL_PLAYWRIGHT_MARKERS"] = "0"
            else:
                env.pop("JUNEAU_TERMINAL_PLAYWRIGHT_MARKERS", None)      # an injected reporter is never silent
                if "PLAYWRIGHT_HTML_OPEN" not in env and "PW_TEST_HTML_REPORT_OPEN" not in env:
                    env["PLAYWRIGHT_HTML_OPEN"] = "never"
            if directory is not None:
                env.setdefault("JUNEAU_TERMINAL_PLAYWRIGHT_JSON",
                               str(directory / f"{self.step_id.replace('/', '-')}-playwright.json"))
            self.injected = not self.interactive
            self.report_path = env.get("JUNEAU_TERMINAL_PLAYWRIGHT_JSON")
            if self.report_path:
                try:
                    Path(self.report_path).unlink()    # a run cancelled before onEnd mustn't announce the last one's
                except OSError:
                    pass
        else:
            self.report_path = env.get("PLAYWRIGHT_JSON_OUTPUT_NAME") if reporting() else None   # the caller's own json
        return cmd, env

    def handle(self, line):
        at = line.find(self.MARKER)
        if at >= 0:     # a test's stdout with no trailing newline puts its text in front of the marker
            return (self.handle(line[:at]) if at else []) + self._reporter_event(line[at + len(self.MARKER):])
        events = []
        m = self.PROGRESS.match(line)
        if m and self.hello:
            return []           # the reporter's test lines count, once per test however often it is retried
        if m:
            self.run_count = int(m.group(1))
            total = int(m.group(2))
            if total != self.total:
                self.total = total
                events.append(("units", self.step_id, total, "tests"))
            events.append(("unit", self.step_id, self.run_count, None))
            events.append(("tests", self.step_id, self.run_count, self.failures, 0, 0))
            return events
        m = self.SUMMARY.match(line)
        if m:
            self.final[m.group(2)] = int(m.group(1))
            self.block_left = 0
            events.append(("cond", line))
            total = sum(v for k, v in self.final.items() if k != "did not run")
            skipped = self.final.get("skipped", 0) + self.final.get("interrupted", 0)    # as the reporter's skip dot
            events.append(("tests", self.step_id, total, self.final.get("failed", 0), 0, skipped))
            return events
        if self.FAILURE.match(line):
            self.failures += 1
            self.block_left = self.BLOCK_LINES
            events.append(("cond", line))
            return events
        if self.block_left > 0:
            self.block_left -= 1
            events.append(("cond", line))
        return events

    def _reporter_event(self, text):  # NOSONAR python:S3776 - orchestration flow kept in one function; splitting would only scatter it
        try:
            m = json.loads(text)
        except ValueError:
            return []
        if not isinstance(m, dict):
            return []
        kind, name = m.get("ev"), m.get("f")
        if kind == "hello":
            self.hello = True
            return []
        if kind == "begin" and isinstance(name, dict):
            self.files = {str(f)[:400]: n for f, n in name.items() if isinstance(n, int)}
            unit = "files" if self._by_file() else "tests"
            total = len(self._bar_files()) if unit == "files" else sum(self.files.values())
            if not self.hello or total == self.total:
                return []
            self.total = total
            return [("units", self.step_id, total, unit)]
        if not isinstance(name, str):
            return []
        name = name[:400]
        if kind == "start":
            return self._open_unit(name) if name else []
        if kind == "test" and m.get("o") in self.OUTCOMES:
            return self._count(name, m["o"]) + (self._unit_dot(name, m["o"]) if name else [])
        return []

    def _count(self, name, outcome):
        if not self.hello:
            return []
        self.done += 1
        self.failed += outcome == "fail"
        self.skipped += outcome == "skip"
        unit = self._file_cell(name, outcome) if self._by_file() else [("unit", self.step_id, self.done, outcome)]
        if self.final:      # onEnd's line for a test whose retry never ran comes after the summary, whose counts stand
            return unit
        return unit + [("tests", self.step_id, self.done, self.failed, 0, self.skipped)]

    def _file_cell(self, name, outcome):
        """A file's bar cell, with its last test: failed when any of its tests failed, skipped when all were, else
        passed.  No cell for a file begin didn't list or gave no tests, nor a second one for results past the count
        begin gave it (a repeated or late marker)."""
        if self.files.get(name, 0) <= 0 or name in self.file_cell:
            return []
        seen, failed, skipped = self.file_tally.get(name, (0, False, True))
        seen, failed, skipped = seen + 1, failed or outcome == "fail", skipped and outcome == "skip"
        self.file_tally[name] = (seen, failed, skipped)
        if seen < self.files[name]:
            return []
        self.file_cell.add(name)
        return [("unit", self.step_id, len(self.file_cell), _pick((failed, "fail"), (skipped, "skip"), default="pass"))]

    def _bar_files(self):
        """The files begin listed with tests in them: one bar cell each."""
        return [f for f, n in self.files.items() if n > 0]

    def _by_file(self):
        """The bar counts test files: begin gave files with tests in them and the caller didn't pick bar="tests".
        Otherwise (no begin, or an empty one) it counts tests, as without per-file counts."""
        return self.bar != "tests" and any(n > 0 for n in self.files.values())

    def _open_unit(self, name):
        """A file's line opens with its first test; a retry's start, or a later test, doesn't reset its elapsed."""
        if name in self.unit_open or name in self.unit_closed:
            return []
        self.unit_open[name] = False
        return [("unit_start", name, name, "file")]

    def _unit_dot(self, name, outcome):
        if name in self.unit_closed:
            return [("unit_dot", name, outcome)]
        events = self._open_unit(name)
        events.append(("unit_dot", name, outcome))
        self.unit_open[name] = self.unit_open[name] or outcome == "fail"
        self.unit_seen[name] = self.unit_seen.get(name, 0) + 1
        if self.unit_seen[name] >= self.files.get(name, float("inf")):
            events.append(self._close_unit(name))
        return events

    def _close_unit(self, name):
        self.unit_closed.add(name)
        return ("unit_end", name, "fail" if self.unit_open.pop(name) else "ok", "file")

    def finish(self, exit_code):
        # a file still open (interrupted, --max-failures, a crashed worker) fails only with a fail dot, as pytest's: the
        # row fails from the exit code, and names only the files that failed
        events = [self._close_unit(f) for f in list(self.unit_open)]  # NOSONAR python:S7504 - _close_unit() pops unit_open
        if exit_code == 0 and self.hello and self._by_file():
            # a clean run with files whose tests never reported (filtered out, never reached): their cells are skips,
            # so the bar ends full.  A failed run leaves them pending.
            for f in self._bar_files():
                if f not in self.file_cell:
                    self.file_cell.add(f)
                    events.append(("unit", self.step_id, len(self.file_cell), "skip"))
        # tests ran (Playwright printed progress or a summary) yet no hello: not after a config error, --list or --help
        if self.injected and not self.hello and (self.run_count or self.final):
            events.append(("note", "warn", "Playwright reporter not loaded: no per-file lines", self.step_id))
        if self.report_path and os.path.exists(self.report_path):
            events.append(("report", self.step_id, "playwright-json", self.report_path))
        return events


class GradleParser(Parser):
    """Gradle with --console=plain: a sub-step per task, counts from the test summary, and the "What went wrong"
    block as the failure."""

    name = "gradle"
    TASK = re.compile(r"^> Task (:\S+)(?:\s+(UP-TO-DATE|NO-SOURCE|SKIPPED|FROM-CACHE|FAILED))?\s*$")
    COUNTS = re.compile(r"^(\d+) tests? completed(?:, (\d+) failed)?(?:, (\d+) skipped)?\s*$")
    WRONG = "* What went wrong:"
    OUTCOMES = {"UP-TO-DATE": "ok", "FROM-CACHE": "ok", "NO-SOURCE": "skip", "SKIPPED": "skip", "FAILED": "fail"}
    TAIL = 40

    def __init__(self):
        super().__init__()
        self.tasks = 0
        self.open = None        # (sub id, monotonic start) of the running task
        self.block = None       # lines of the "What went wrong" block while it's being read
        self.blocks = []
        self.recent = collections.deque(maxlen=self.TAIL)

    def prepare(self, cmd, env, cwd):
        at = _program_index(cmd) + 1
        if not any(a.startswith("--console") for a in cmd[at:]):
            cmd = [*cmd[:at], "--console=plain", *cmd[at:]]
        return cmd, env

    def _close(self, status):
        sub, t0 = self.open
        self.open = None
        return [("sub_end", sub, status, int((time.monotonic() - t0) * 1000))]

    def handle(self, line):  # NOSONAR python:S3776 - orchestration flow kept in one function; splitting would only scatter it
        self.recent.append(line)
        if self.block is not None:
            if line.startswith(("* ", "BUILD ")):
                self.blocks.append("\n".join(self.block).rstrip())
                self.block = None
            else:
                self.block.append(line)
                return [("cond", line)] if line.strip() else []
        if line.strip() == self.WRONG:
            self.block = [line]
            return [("cond", line)]
        m = self.TASK.match(line)
        if m:
            path, outcome = m.group(1), m.group(2)
            sub = f"{self.step_id}/{_slug(path)}"
            events = []
            if self.open is not None and self.open[0] == sub:
                return self._close(self.OUTCOMES.get(outcome, "ok"))
            if self.open is not None:
                events += self._close("ok")
            self.tasks += 1
            events.append(("sub_start", sub, self.tasks, path))
            self.open = (sub, time.monotonic())
            if outcome is not None:
                events += self._close(self.OUTCOMES[outcome])
            return events
        m = self.COUNTS.match(line)
        if m:
            total, failed, skipped = int(m.group(1)), int(m.group(2) or 0), int(m.group(3) or 0)
            return [("tests", self.step_id, total, failed, 0, skipped), ("cond", line)]
        if line.startswith("BUILD FAILED"):
            return [("cond", line)]
        return []

    def finish(self, exit_code):
        if self.open is not None:
            events = self._close("ok" if exit_code == 0 else "fail")
        else:
            events = []
        if self.block is not None:
            self.blocks.append("\n".join(self.block).rstrip())
        if exit_code == 0:
            return events
        if self.blocks:
            return events + [("failure", "\n\n".join(self.blocks), self.step_id)]
        if self.recent:
            return events + [("failure", "\n".join(self.recent), self.step_id)]
        return events


class NpmParser(GenericParser):
    """npm: no sub-steps.  "npm error"/"npm ERR!" lines are the failure (else the last 40 lines, as GenericParser),
    and "added N packages" is the summary line."""

    name = "npm"
    ERROR = re.compile(r"^npm (?:error|ERR!)")
    ADDED = re.compile(r"^added \d+ packages?\b")

    def __init__(self):
        super().__init__()
        self.errors = []

    def handle(self, line):
        super().handle(line)
        if self.ERROR.match(line):
            self.errors.append(line)
            return [("cond", line)]
        if self.ADDED.match(line):
            return [("cond", line)]
        return []

    def finish(self, exit_code):
        if exit_code != 0 and self.errors:
            return [("failure", "\n".join(self.errors), self.step_id)]
        return super().finish(exit_code)


PARSERS = {
    "maven": MavenParser,
    "pytest": PytestParser,
    "playwright": PlaywrightParser,
    "gradle": GradleParser,
    "npm": NpmParser,
    "generic": GenericParser,
}


# ---------------------------------------------------------------------------------------------------------------------
# Runner
# ---------------------------------------------------------------------------------------------------------------------


class Result:
    """Outcome of run_tool().  summary is the step's last tests totals; output is set only with capture=True."""

    def __init__(self, exit, ms, summary=None, output=None):
        self.exit = exit
        self.ms = ms
        self.summary = summary or {}
        self.output = output


def _group_alive(pgid):
    try:
        os.killpg(pgid, 0)
        return True
    except ProcessLookupError:
        return False
    except PermissionError:
        return True


def _term_grace():
    """The default SIGTERM-to-SIGKILL wait: $JUNEAU_TERMINAL_TERM_GRACE (seconds, not negative) when it is set and valid,
    else GRACE_SECONDS."""
    try:
        value = float(os.environ.get("JUNEAU_TERMINAL_TERM_GRACE", ""))
    except ValueError:
        return GRACE_SECONDS
    return value if value >= 0 else GRACE_SECONDS


def _terminate_group(proc, grace=None):
    """SIGTERM the child's process group, wait up to `grace` seconds, then SIGKILL whatever is left and reap."""
    grace = _term_grace() if grace is None else grace
    pgid = proc.pid
    try:
        os.killpg(pgid, signal.SIGTERM)
    except (ProcessLookupError, PermissionError):   # macOS gives EPERM, not ESRCH, for a group that is exiting
        pass
    deadline = time.monotonic() + grace
    while time.monotonic() < deadline:
        proc.poll()
        if proc.returncode is not None and not _group_alive(pgid):
            return
        time.sleep(0.05)
    try:
        os.killpg(pgid, signal.SIGKILL)
    except (ProcessLookupError, PermissionError):
        pass
    proc.wait()


class _Isolated:
    """Calls parser methods, disabling the parser after its first exception.  A method the parser does not have (a
    parser written before poll, close and render existed) is a no-op.  close() runs once, even on a disabled parser,
    so its temp files go."""

    def __init__(self, parser):
        self.parser = parser
        self.disabled = False
        self.closed = False

    def _disable(self, e):
        self.disabled = True
        warn(f"parser {getattr(self.parser, 'name', '?')} disabled after error: {e!r}")

    def call(self, method, *args):
        if self.disabled:
            return []
        fn = getattr(self.parser, method, None)
        if fn is None:
            return []
        try:
            return fn(*args) or []
        except Exception as e:  # parsers are third-party code; the tool's output must keep flowing
            self._disable(e)
            return []

    def render(self, line):
        """The parser's text for the full log, or the line itself if the parser is disabled, fails or returns no str."""
        if self.disabled:
            return line
        fn = getattr(self.parser, "render", None)
        if fn is None:
            return line
        try:
            text = fn(line)
        except Exception as e:
            self._disable(e)
            return line
        return text if isinstance(text, str) else line

    def close(self):
        if self.closed:
            return
        self.closed = True
        fn = getattr(self.parser, "close", None)
        if fn is None:
            return
        try:
            fn()
        except Exception as e:
            warn(f"parser {getattr(self.parser, 'name', '?')} close failed: {e!r}")


class _Dispatcher:
    """Turns parser events into markers and board lines for one step."""

    def __init__(self, step_id, sinks, *, cwd=None, reports=True):
        self.step_id = step_id
        self.sinks = sinks
        self.cwd = cwd             # where a parser's relative report paths are taken from
        self.reports = reports     # False drops report events
        self.open = collections.OrderedDict()   # sub id -> start time
        self.pending = {}                        # tests target -> latest totals not yet emitted
        self.last_sent = {}
        self.summary = {}
        self.latest = {}   # tests target -> its latest totals, for unit_end

    def apply(self, events):  # NOSONAR python:S3776 - orchestration flow kept in one function; splitting would only scatter it
        for ev in events:
            kind = ev[0]
            if kind == "sub_start":
                _, sub, n, title = ev
                self.open[sub] = time.monotonic()
                emit("step", id=sub, n=n, title=title, parent=self.step_id)
                publish("unit_start", step=self.step_id, id=sub, title=title, src="sub")
            elif kind == "sub_end":
                _, sub, status, ms = ev
                self.flush_tests(sub)
                self.open.pop(sub, None)
                emit("end", id=sub, status=status, ms=ms)
                publish("unit_end", step=self.step_id, id=sub, status=status, ms=ms, totals=self.latest.get(sub),
                        src="sub")
            elif kind == "tests":
                _, target, total, fail, err, skip = ev
                if target == self.step_id:
                    self.summary = {"total": total, "fail": fail, "err": err, "skip": skip}
                self.pending[target] = self.latest[target] = (total, fail, err, skip)
                if time.monotonic() - self.last_sent.get(target, -1e9) >= TESTS_INTERVAL:
                    self.flush_tests(target)
            elif kind == "report":
                _, target, rkind, path = ev
                if self.reports:
                    report(target, rkind, path, cwd=self.cwd)
            elif kind == "note":
                _, level, text, target = ev
                note(level, text, step=target)
            elif kind == "class_done":
                publish("unit_dot", step=self.step_id, id=ev[1], outcome=ev[2], src="sub")
            elif kind == "compiled":
                publish("module_compiled", step=self.step_id, module=ev[1], ok=ev[2])
            elif kind == "tested":
                publish("module_tested", step=self.step_id, module=ev[1])
            elif kind == "reactor":
                publish("reactor", step=self.step_id, size=ev[1], poms=list(ev[2]), tests=ev[3],
                        **({"tail": list(ev[4])} if len(ev) > 4 and ev[4] else {}),     # `tail` only when there is one
                        **({"keep": True} if len(ev) > 5 and ev[5] else {}))            # `keep` only in reactor mode
            elif kind == "failure":
                publish("failure", text=ev[1], step=ev[2])
            elif kind == "progress":
                publish("step_progress", step=ev[1], text=ev[2])   # bus only: never a marker, so protocol v1 is unchanged
            elif kind == "units":
                publish("units", step=ev[1], total=ev[2], kind=ev[3])
            elif kind == "unit":
                publish("unit", step=ev[1], done=ev[2], outcome=ev[3])
            elif kind == "unit_fix":
                publish("unit_fix", step=ev[1], index=ev[2], outcome=ev[3])
            elif kind == "unit_start":
                publish("unit_start", step=self.step_id, id=ev[1], title=ev[2], src=ev[3])
            elif kind == "unit_dot":
                publish("unit_dot", step=self.step_id, id=ev[1], outcome=ev[2])
            elif kind == "unit_bar":
                publish("unit_bar", step=self.step_id, id=ev[1])
            elif kind == "unit_goal":
                publish("unit_goal", step=self.step_id, id=ev[1], goal=ev[2])
            elif kind == "unit_end":
                publish("unit_end", step=self.step_id, id=ev[1], status=ev[2], src=ev[3])    # no ms: the board times it
            elif kind == "series":
                publish("series", step=ev[1], name=ev[2], sub=ev[3], value=ev[4])
            elif kind == "cond":
                self.sinks.write_board(ev[1])

    def flush_tests(self, target):
        totals = self.pending.pop(target, None)
        if totals is not None:
            self.last_sent[target] = time.monotonic()
            tests(target, *totals)

    def close_children(self, status):
        """Producer rule: every open child gets its `end`, children first, before the parent's.  The bus gets the
        matching unit_end."""
        for sub in reversed(self.open):
            started = self.open[sub]
            self.flush_tests(sub)
            ms = int((time.monotonic() - started) * 1000)
            emit("end", id=sub, status=status, ms=ms)
            publish("unit_end", step=self.step_id, id=sub, status=status, ms=ms, totals=self.latest.get(sub),
                    src="sub")
        self.open.clear()
        for target in list(self.pending):  # NOSONAR python:S7504 - flush_tests() pops from self.pending
            self.flush_tests(target)


_bind_lock = threading.Lock()
_toolkit = None            # juneau_terminal_scripts.parsers once bound to this module, or the exception that stopped it
_fallback_noted = set()    # parser names already warned about: one note per name per process


def _toolkit_package():
    """juneau_terminal_scripts.parsers, imported but not bound: from the juneau_terminal_scripts already imported, else the one on
    sys.path, else the one beside this script (juneau-terminal-<v>.zip, or a juneau_terminal_scripts/ directory; appended to sys.path,
    so a juneau_terminal_scripts earlier on it still wins).  A directory source never gets bytecode written beside it
    (sys.dont_write_bytecode, as bootstrap.py does), for the length of the import only."""
    no_bytecode = False
    pkg = sys.modules.get("juneau_terminal_scripts")
    if pkg is not None:
        no_bytecode = os.path.isfile(getattr(pkg, "__file__", None) or "")
    else:
        spec = importlib.util.find_spec("juneau_terminal_scripts")
        if spec is None:
            here = Path(__file__).resolve()
            zipped = here.with_suffix(".zip")
            if zipped.is_file():
                source = zipped
            elif (here.parent / "juneau_terminal_scripts" / "__init__.py").is_file():
                source = here.parent
                no_bytecode = True
            else:
                raise ImportError(f"no juneau_terminal_scripts beside {here.name} (looked for {zipped.name} and juneau_terminal_scripts/)")
            sys.path.append(str(source))
        elif spec.origin and os.path.isfile(spec.origin):
            no_bytecode = True
    saved = sys.dont_write_bytecode
    sys.dont_write_bytecode = saved or no_bytecode
    try:
        return importlib.import_module("juneau_terminal_scripts.parsers")
    finally:
        sys.dont_write_bytecode = saved


@contextmanager
def _no_bytecode_beside_a_directory_toolkit():
    """For the length of a parser module's import: no bytecode written if the imported juneau_terminal_scripts is a directory (a
    zip is never written to)."""
    pkg = sys.modules.get("juneau_terminal_scripts")
    saved = sys.dont_write_bytecode
    sys.dont_write_bytecode = saved or os.path.isfile(getattr(pkg, "__file__", None) or "")
    try:
        yield
    finally:
        sys.dont_write_bytecode = saved


_PIECE_END = re.compile(r"[\r\n]")


def _toolkit_parsers():
    """juneau_terminal_scripts.parsers, bound to this module on first use.  The outcome, success or failure, is kept."""
    global _toolkit
    with _bind_lock:
        if _toolkit is None:
            try:
                pkg = _toolkit_package()
                pkg.bind(sys.modules[__name__])
                _toolkit = pkg
            except Exception as e:  # any failure means the generic parser, never a broken step
                _toolkit = e
    if isinstance(_toolkit, Exception):
        raise ImportError(str(_toolkit)) from _toolkit
    return _toolkit


class _FallbackParser(GenericParser):
    """The generic parser standing in for one that could not be loaded; its first poll or finish carries the note."""

    def __init__(self, text):
        super().__init__()
        self.text = text

    def _note(self):
        text, self.text = self.text, None
        return [("note", "warn", text, self.step_id)] if text else []

    def poll(self):
        return self._note()

    def finish(self, exit_code):
        return self._note() + super().finish(exit_code)


def _load_external(name):
    """A parser from juneau_terminal_scripts.parsers, or the generic parser: with a warn note the first time a name fails, and
    silently after that."""
    try:
        pkg = _toolkit_parsers()
        if not pkg.known(name):
            raise LookupError("not a registered parser")
        with _no_bytecode_beside_a_directory_toolkit():
            return pkg.load(name)()
    except Exception as e:
        reason = str(e) or type(e).__name__
    if name in _fallback_noted:
        return GenericParser()
    _fallback_noted.add(name)
    text = f"parser {name} unavailable: {reason}; using generic"
    warn(text)
    return _FallbackParser(text)


def _resolve_parser(parser):
    if isinstance(parser, str):
        return PARSERS[parser]() if parser in PARSERS else _load_external(parser)
    return parser() if isinstance(parser, type) else parser


def known_parser(name):
    """True if name is a built-in parser or one registered in juneau_terminal_scripts.parsers.  Never binds or imports a
    parser module."""
    if name in PARSERS:
        return True
    try:
        return bool(_toolkit_package().known(name))
    except Exception:
        return False


def _parser_name(parser):
    """The parser's `name` (maven, pytest, ...), whether given as a name, a class or an instance."""
    return parser if isinstance(parser, str) else getattr(parser, "name", None)


def _check_bar(parser, bar):
    """Raises ValueError unless bar is None or one of the parser's BARS.  Reads BARS from PARSERS for a name, from the
    class or the instance's class otherwise, so it never imports a toolkit parser (whose name allows no bar)."""
    if bar is None:
        return
    if isinstance(parser, str):
        cls = PARSERS.get(parser)
    elif isinstance(parser, type):
        cls = parser
    else:
        cls = type(parser)
    bars = tuple(getattr(cls, "BARS", ()) or ())
    if bar not in bars:
        raise ValueError(f"bar={bar!r} is not supported by the {_parser_name(parser) or '?'} parser "
                         f"(allowed: {', '.join(bars) or 'none'})")


def _input_fd():
    """The terminal whose keystrokes tty=True forwards to the child, or None when stdin is not a terminal."""
    try:
        fd = sys.stdin.fileno()
    except (AttributeError, ValueError, OSError):
        return None
    return fd if os.isatty(fd) else None


class _Watch:
    """run_tool's watchdog: the trailing partial line, when output last arrived, and what has been published."""

    def __init__(self, step_id, seconds, echo):
        self.step_id = step_id
        self.seconds = seconds
        self.echo = echo                 # echo() is True when prompt text also goes to stdout: nothing else would
                                         # show it.  Asked each time, as the console view can stop mid-step.
        self.last = time.monotonic()
        self.partial = ""
        self.echoing = False
        self.quiet = 0

    def _publish(self, kind, text=None):
        if text is None:
            publish(kind, step=self.step_id)
        else:
            publish(kind, step=self.step_id, text=text)
        if self.echo():
            _out("\n" if kind == "prompt_end" else text)

    def output(self, text):
        """Called with each decoded chunk before it is parsed."""
        self.last = time.monotonic()
        if self.quiet:
            self.quiet = 0
            publish("quiet", step=self.step_id, seconds=0)
        if self.echoing:
            head, newline, _ = text.partition("\n")
            head = strip_ansi(head).replace("\r", "")
            if head:
                self._publish("prompt_echo", head)
            if newline:
                self.echoing = False
                self._publish("prompt_end")
        self.partial = (self.partial + text).rsplit("\n", 1)[-1]

    def idle(self):
        """Called when select() times out."""
        if self.seconds is None or self.echoing:
            return
        silent = time.monotonic() - self.last
        if silent < self.seconds:
            return
        partial = strip_ansi(self.partial.rsplit("\r", 1)[-1])
        if partial.strip():
            self.echoing = True
            self._publish("prompt", partial)
        elif max(1, int(silent)) > self.quiet:
            self.quiet = max(1, int(silent))
            publish("quiet", step=self.step_id, seconds=self.quiet)


def _tool_status(rc, statuses):
    """The status and exit field for a tool's row: statuses[rc] when given, else ok for 0 and fail otherwise.
    Exit 127 (cannot start) and 130 (interrupted) always fail, whatever statuses says."""
    if rc in (127, 130):
        return "fail", rc
    status = (statuses or {}).get(rc) or ("ok" if rc == 0 else "fail")
    return status, (rc if status == "fail" else None)


POLL_INTERVAL = 0.1     # seconds between a parser's poll() calls in run_tool


def _feed_stdin(proc, data):
    """Write data to proc's stdin from a thread (so a full pipe cannot block the output loop), then close it."""
    try:
        proc.stdin.write(data)
    except OSError:   # the child closed its stdin early
        pass
    finally:
        try:
            proc.stdin.close()
        except OSError:
            pass


# A process group of the child's own; preexec_fn before 3.11, which has no process_group.
_OWN_GROUP = {"process_group": 0} if sys.version_info >= (3, 11) else {"preexec_fn": os.setpgrp}


def _foreground_tty():
    """0 when stdin is our controlling terminal and our process group holds its foreground, else None."""
    try:
        return 0 if os.isatty(0) and os.tcgetpgrp(0) == os.getpgrp() else None
    except OSError:
        return None


def _foreground_of(fd):
    """The process group holding the terminal fd's foreground, or None once the terminal has gone."""
    try:
        return os.tcgetpgrp(fd)
    except OSError:
        return None


def _set_foreground(fd, pgid):
    """Give the terminal fd's foreground to pgid, with SIGTTOU blocked so our group, once in the background, can take
    it back without being stopped.  A terminal that has gone is left as it is."""
    mask = signal.pthread_sigmask(signal.SIG_BLOCK, {signal.SIGTTOU})
    try:
        os.tcsetpgrp(fd, pgid)
    except OSError:
        pass
    finally:
        signal.pthread_sigmask(signal.SIG_SETMASK, mask)


def _wait_in_foreground(proc, fd):
    """Wait for a child whose group holds the terminal fd and return its exit code.  A stop for touching the terminal
    while it holds the foreground (it read before the handoff) only resumes it.  Any other stop (^Z) is passed on:
    the terminal comes back to our group, which stops too (a stop an orphaned group discards); resumed, the child
    gets the terminal again if we hold it, and is resumed either way."""
    while True:
        _, status = os.waitpid(proc.pid, os.WUNTRACED)
        if not os.WIFSTOPPED(status):
            proc.returncode = os.waitstatus_to_exitcode(status)
            return proc.returncode
        if os.WSTOPSIG(status) not in (signal.SIGTTIN, signal.SIGTTOU) or _foreground_of(fd) != proc.pid:
            _set_foreground(fd, os.getpgrp())
            os.killpg(os.getpgrp(), signal.SIGTSTP)
            if _foreground_of(fd) == os.getpgrp():
                _set_foreground(fd, proc.pid)
        os.killpg(proc.pid, signal.SIGCONT)


def _run_in_foreground(cmd, cwd, env, input, grace=None):  # NOSONAR python:S3776 - orchestration flow kept in one function; splitting would only scatter it
    """Pass-through run_tool's child (see run_tool) and its exit code.  SIGINT and SIGTERM unwind as a
    KeyboardInterrupt once the child's group is taken down."""
    fd = _foreground_tty()

    def on_signal(signum, frame):
        raise KeyboardInterrupt

    previous = {}
    try:
        for sig in (signal.SIGINT, signal.SIGTERM):
            previous[sig] = signal.signal(sig, on_signal)
    except ValueError:  # not the main thread; no signal handling is possible
        previous = {}
    proc = None
    try:
        proc = subprocess.Popen(cmd, cwd=cwd, env=env, **({} if input is None else {"stdin": subprocess.PIPE}),
                                **_OWN_GROUP)
        try:
            if input is not None:
                threading.Thread(target=_feed_stdin, args=(proc, input), daemon=True).start()
            if fd is None:
                rc = proc.wait()
            else:
                _set_foreground(fd, proc.pid)
                rc = _wait_in_foreground(proc, fd)
        except BaseException:
            for sig in previous:   # no re-entry while the child's group is taken down
                signal.signal(sig, signal.SIG_IGN)
            if proc.poll() is None or _group_alive(proc.pid):    # what the child started may outlive it
                _terminate_group(proc, grace)
            raise
    finally:
        if fd is not None and proc is not None:
            _set_foreground(fd, os.getpgrp())
        for sig, handler in previous.items():
            signal.signal(sig, handler)
    if fd is not None and rc in (130, -signal.SIGINT):
        raise KeyboardInterrupt     # the ^C reached only the child's group
    return rc


def run_tool(cmd, parser, step_id, title, *, n=None, parent=None, cwd=None, env=None, sinks=None, capture=False,  # NOSONAR python:S3776 python:S107 - orchestration flow kept in one function, and every parameter is an independent keyword option; splitting would only scatter them
             tty=False, watchdog=None, summarize=None, label=None, statuses=None, input=None, reports=True, bar=None,
             grace=None):
    """Run one tool as one step and return Result(exit, ms, summary).

    Pass-through mode (markers off, default sinks, no capture or summarize) hands the child the real terminal and no
    parser runs.  The child gets a process group of its own, so a cancel takes all of it down; when stdin is our
    controlling terminal and our group holds its foreground, the child's group holds it while the child runs, and it
    comes back to ours however the child ends.  A ^C that ends the child (exit 130, or killed by SIGINT) then cancels,
    as it did when the ^C reached us too.  A ^Z that stops the child stops us as well; resumed in the foreground, we
    give the child the terminal again and resume it.  Piped mode merges stdout and stderr, feeds the parser and honours the sinks; with tty=True the
    child runs under a PTY and our keystrokes are forwarded to it.  GPG_TTY then names the PTY, so a terminal
    pinentry prompts through it (with echo off) instead of racing us for the real terminal.  watchdog=<s> publishes a
    silent partial line as a prompt, or the silence as quiet.  summarize(text) becomes the step_end summary.
    statuses maps an exit code to this row's status ("ok", "fail" or "skip"); a code not in it is "ok" for 0 and
    "fail" otherwise; 127 (cannot start) and 130 (interrupted) always fail.  exit is reported only for a failed row.
    SIGINT/SIGTERM unwind as a KeyboardInterrupt; the except block then takes down the child's whole process group,
    `end` is emitted with exit 130 and the KeyboardInterrupt is raised again.  A tool that cannot be started ends its
    step with exit 127 and the OSError is raised again.  Any other error ends the step as failed and is raised again.
    input (bytes) is written to the child's stdin and stdin is closed; it is never recorded or published.  Not for tty.
    A parser's report events go through report() (copied under $TERMINAL_ARTIFACTS when it is set, relative paths taken
    from cwd); reports=False drops them.
    bar picks the unit a block of the row's bar stands for: "files" or "tests" for pytest and Playwright (files by
    default), "modules" or "reactor" for Maven (modules by default; reactor keeps a tests-mode module's cell even when it ran
    no tests, and leaves pom-packaged modules out of the first size); None is the parser's default.  A value the parser does not offer
    raises ValueError before the command starts, in pass-through mode too.
    grace is the seconds a cancelled child's process group gets between SIGTERM and SIGKILL; None is
    $JUNEAU_TERMINAL_TERM_GRACE when set, else GRACE_SECONDS (5).
    """
    _check_bar(parser, bar)
    sinks = sinks or Sinks()
    t0 = time.monotonic()
    labelled = {"label": label} if label else {}
    labelled.update(tool=_parser_name(parser), sig=hashlib.sha1(" ".join(map(str, cmd)).encode()).hexdigest()[:8])
    if not reporting() and sinks.is_default and not capture and summarize is None:
        publish("step_start", id=step_id, n=n if n is not None else 1, title=title, parent=parent, **labelled)
        rc = 130
        try:
            rc = _run_in_foreground(cmd, cwd, env, input, grace)
        except OSError:
            rc = 127   # cannot start: as run_pty reports it, not as a Ctrl-C
            raise
        finally:
            ms = int((time.monotonic() - t0) * 1000)
            status, exit_code = _tool_status(rc, statuses)
            publish("step_end", id=step_id, status=status, ms=ms, exit=exit_code, summary=None, totals=None)
        return Result(rc, ms)

    parser = _resolve_parser(parser)
    parser.step_id = step_id
    parser.interactive = bool(tty)  # before prepare: under a terminal, a parser must not change what the tool prints
    if bar is not None:
        parser.bar = bar
    guard = _Isolated(parser)
    try:
        cmd, env = parser.prepare(cmd, env, cwd)
    except Exception as e:
        warn(f"parser {getattr(parser, 'name', '?')} prepare failed ({e!r}); using the original command")
    rewriting = bool(getattr(parser, "rewrites_log", False)) and not tty   # read once; under a terminal never
    cr_lines = bool(getattr(parser, "cr_lines", False)) and not rewriting
    swallow_lf = False      # a CR just ended a piece: a LF right after it is the same terminator
    dispatch = _Dispatcher(step_id, sinks, cwd=cwd, reports=reports)
    try:
        emit("step", id=step_id, n=n if n is not None else 1, title=title, parent=parent)
        publish("step_start", id=step_id, n=n if n is not None else 1, title=title, parent=parent, **labelled)
        sinks.open()
    except BaseException:
        guard.close()   # prepare() may have made files: the main try below is not reached
        sinks.close()
        raise
    master = None
    try:
        if tty:
            master, slave = os.openpty()
            try:
                size = terminal_size()
                fcntl.ioctl(slave, termios.TIOCSWINSZ, struct.pack("HHHH", size.lines, size.columns, 0, 0))
                env = {**(os.environ if env is None else env), "GPG_TTY": os.ttyname(slave)}
                proc = subprocess.Popen(cmd, cwd=cwd, env=env, stdin=slave, stdout=slave, stderr=slave,
                                        start_new_session=True, preexec_fn=_set_ctty, close_fds=True)
            finally:
                os.close(slave)
            fd = master
        else:
            proc = subprocess.Popen(cmd, cwd=cwd, env=env, stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
                                    stdin=subprocess.PIPE if input is not None else None, start_new_session=True)
            fd = proc.stdout.fileno()
            if input is not None:
                threading.Thread(target=_feed_stdin, args=(proc, input), daemon=True).start()
    except OSError:
        # Cannot start: end the step (as run_pty does) so its row is not left running, then let the caller see why.
        if master is not None:
            os.close(master)
        guard.close()
        sinks.close()
        ms = int((time.monotonic() - t0) * 1000)
        emit("end", id=step_id, status="fail", ms=ms, exit=127)
        publish("step_end", id=step_id, status="fail", ms=ms, exit=127, summary=None, totals=None)
        raise
    cancelled = []
    failed = False

    def on_signal(signum, frame):
        # Only unwind: the terminate-and-wait for the child's group happens in the except block below, never in here.
        cancelled.append(signum)
        raise KeyboardInterrupt

    previous = {}
    try:
        for sig in (signal.SIGINT, signal.SIGTERM):
            previous[sig] = signal.signal(sig, on_signal)
    except ValueError:  # not the main thread; no signal handling is possible
        previous = {}

    keys = _input_fd() if tty else None
    saved_mode = None
    saved_fd = None
    watch = _Watch(step_id, watchdog, echo=lambda: sinks.console != "full" and (_console is None or _console.stopped))
    decoder = codecs.getincrementaldecoder("utf-8")(errors="replace")
    pending = ""
    captured = [] if capture or summarize is not None else None

    def show(text, chunk=None):
        """Output as the log, capture and watchdog see it: the tool's bytes, or a rewriting parser's rendered text."""
        sinks.write_full(chunk if chunk is not None else text.encode("utf-8"))
        if captured is not None:
            captured.append(text)
        watch.output(text)

    def feed_pieces():
        """cr_lines: a piece ends at a CR or a LF (CR+LF once); an empty CR piece is dropped, an empty LF line is not."""
        nonlocal pending, swallow_lf
        while pending:
            if swallow_lf:
                swallow_lf = False
                if pending[0] == "\n":
                    pending = pending[1:]
                    continue
            end = _PIECE_END.search(pending)
            if end is None:
                return
            piece, pending = pending[:end.start()], pending[end.end():]
            swallow_lf = end.group() == "\r"
            if tty:
                piece = strip_ansi(piece)
            if piece or not swallow_lf:
                dispatch.apply(guard.call("on_line", piece))

    def feed(text):
        nonlocal pending
        pending += text
        if cr_lines:
            feed_pieces()
            return
        while "\n" in pending:
            raw, pending = pending.split("\n", 1)
            if rewriting:
                shown = guard.render(raw)
                if shown:
                    show(shown if shown.endswith("\n") else shown + "\n")
            line = strip_ansi(raw) if tty else raw
            line = line.rstrip("\r").rsplit("\r", 1)[-1]
            dispatch.apply(guard.call("on_line", line))

    def take(chunk):
        text = decoder.decode(chunk)
        if not rewriting:
            show(text, chunk)
        feed(text)

    def read(source):
        """One chunk, or b"" at end of output.  A PTY master reports the slave side closing as EIO."""
        try:
            return os.read(source, 65536)
        except OSError as e:
            if e.errno != errno.EIO:
                raise
            return b""

    next_poll = 0.0     # monotonic time of the next poll in the loop: a chatty tool must not cost one per chunk

    try:
        if keys is not None and os.isatty(keys):
            saved_mode = termios.tcgetattr(keys)
            saved_fd = keys
            _tty.setcbreak(keys)    # the PTY echoes what is typed; ISIG stays on, so Ctrl-C still arrives
        try:
            while True:
                try:
                    ready, _, _ = select.select([fd] + ([keys] if keys is not None else []), [], [], 0.1)
                except InterruptedError:
                    continue
                if _console is not None:
                    _console.tick()     # every pass, not only on a timeout: a throttled redraw has no trailing edge
                now = time.monotonic()
                if now >= next_poll:    # every pass too, but at most every POLL_INTERVAL: a side-file parser has news
                    next_poll = now + POLL_INTERVAL     # when the tool is silent
                    dispatch.apply(guard.call("poll"))
                if keys is not None and keys in ready:
                    typed = os.read(keys, 1024)
                    if typed:
                        try:
                            os.write(master, typed)
                        except OSError:     # the child has gone (EIO): drop the keys
                            pass
                    else:
                        keys = None
                if fd not in ready:
                    watch.idle()
                    if tty and proc.poll() is not None:
                        while select.select([fd], [], [], 0)[0]:   # bytes written after the last select()
                            chunk = read(fd)
                            if not chunk:
                                break
                            take(chunk)
                        break
                    continue
                chunk = read(fd)
                if not chunk:
                    break
                take(chunk)
            proc.wait()
            if pending:
                feed("\n")
            dispatch.apply(guard.call("poll"))      # what the throttle held back
            dispatch.apply(guard.call("finish", proc.returncode))
        except KeyboardInterrupt:
            if not cancelled:
                cancelled.append(signal.SIGINT)
            for sig in previous:   # no re-entry while the child's group is taken down
                signal.signal(sig, signal.SIG_IGN)
            if _console is not None:
                _console.pause()    # clear the live region and show the cursor before anything else prints
            _terminate_group(proc, grace)
    except Exception:
        failed = True
        raise
    finally:
        for sig in previous:    # a Ctrl-C now would cut the cleanup short: the PTY left open, the row left running
            signal.signal(sig, signal.SIG_IGN)
        try:
            try:
                if saved_mode is not None:
                    termios.tcsetattr(saved_fd, termios.TCSADRAIN, saved_mode)
            finally:
                if proc.poll() is None:     # an error before the child was reaped (e.g. terminal setup) must not
                    _terminate_group(proc, grace)  # orphan it; as above, no re-entry while its group is taken down
                guard.close()
                if master is not None:
                    os.close(master)
                else:
                    proc.stdout.close()
                sinks.close()
        finally:
            for sig, handler in previous.items():
                signal.signal(sig, handler)
            if failed:  # an error, not a cancel: end the row (the error is raised again) so it is not left running
                ms = int((time.monotonic() - t0) * 1000)
                dispatch.close_children("fail")
                emit("end", id=step_id, status="fail", ms=ms, exit=proc.returncode or None)
                publish("step_end", id=step_id, status="fail", ms=ms, exit=proc.returncode or None, summary=None,
                        totals=None)

    ms = int((time.monotonic() - t0) * 1000)
    if cancelled:
        dispatch.close_children("fail")
        emit("end", id=step_id, status="fail", ms=ms, exit=130)
        publish("step_end", id=step_id, status="fail", ms=ms, exit=130, summary=None, totals=None)
        raise KeyboardInterrupt
    status, exit_code = _tool_status(proc.returncode, statuses)
    dispatch.close_children(status)
    dispatch.flush_tests(step_id)
    emit("end", id=step_id, status=status, ms=ms, exit=exit_code)
    text = "".join(captured) if captured is not None else None
    if text is not None and tty:
        text = text.replace("\r\n", "\n")    # joined first: a CRLF split across two reads still collapses
    summary = None
    if summarize is not None:
        try:
            summary = summarize(text)
        except Exception as e:  # a summary is display only; it never fails the step
            warn(f"summary for {step_id} failed: {e!r}")
    publish("step_end", id=step_id, status=status, ms=ms, exit=exit_code,
            summary=summary, totals=dispatch.summary or None)
    return Result(proc.returncode, ms, dispatch.summary, text if capture else None)


# ---------------------------------------------------------------------------------------------------------------------
# PTY mode
#
# The tool runs under a pseudo-terminal; its bytes go to the full log unchanged and the parser sees a cleaned copy of
# each line.  Markers are translated into terminal-view events (step, end, suite, note, done) and written to a JSONL file.
# ---------------------------------------------------------------------------------------------------------------------

DEFAULT_SIZE = (120, 40)
SIZE_RE = re.compile(r"^(\d{1,4})x(\d{1,4})$")
STEP_ID_RE = re.compile(r"^[A-Za-z0-9][A-Za-z0-9._-]{0,63}$")
FW_RE = re.compile(r"^[a-z0-9][a-z0-9._-]{0,31}$")
MAX_TITLE = 200
MAX_NOTE = 1000
MAX_PTY_LINE = 1 << 20

# CSI, OSC, DCS/SOS/PM/APC, other two-byte escapes, then C0 controls other than TAB, LF and CR, and DEL.
PTY_ESC_RE = re.compile(
    r"\x1b\[[0-?]*[ -/]*[@-~]"
    r"|\x1b\][^\x07\x1b]*(?:\x07|\x1b\\)?"
    r"|\x1b[PX^_][^\x1b]*(?:\x1b\\)?"
    r"|\x1b[ -/]*[0-~]"
    r"|[\x00-\x08\x0b\x0c\x0e-\x1f\x7f]")


def pty_clean(raw):
    """The text a parser sees for one PTY line: escapes and controls removed, then only what follows the last \\r."""
    text = PTY_ESC_RE.sub("", raw.decode("utf-8", errors="replace"))
    return text.rstrip("\r").rsplit("\r", 1)[-1]


def _event_id(value):
    """Maps a marker step id onto the terminal-view step-id grammar: / becomes ., anything else invalid becomes -."""
    s = re.sub(r"[^A-Za-z0-9._-]", "-", str(value).replace("/", "."))
    if not re.match(r"[A-Za-z0-9]", s):
        s = "s" + s
    return s[:64]


def _clip(text, limit):
    """text cut to at most limit UTF-16 code units, the unit the terminal-view contract counts in."""
    text = str(text)
    out, units = [], 0
    for ch in text:
        units += 2 if ord(ch) > 0xFFFF else 1
        if units > limit:
            break
        out.append(ch)
    return "".join(out)


class _EventsFile:
    """Writes terminal-view events to a JSONL file, one flushed line per event, so a reader never sees half a line."""

    def __init__(self, path, fw):
        self.fw = fw if FW_RE.match(fw) else "generic"
        Path(path).parent.mkdir(parents=True, exist_ok=True)
        self._f = open(path, "a", encoding="utf-8")

    def close(self):
        self._f.close()

    def write(self, ev, fields):
        obj = self._translate(ev, fields)
        if obj is None:
            return
        line = json.dumps(obj, ensure_ascii=False, separators=(",", ":"))
        if len(line.encode("utf-8")) > MAX_BYTES:   # not reachable from PTY mode: titles and notes are clipped well below this
            return
        self._f.write(line + "\n")
        self._f.flush()

    def _translate(self, ev, f):  # NOSONAR python:S3776 - orchestration flow kept in one function; splitting would only scatter it
        if ev == "step":
            out = {"ev": "step", "id": _event_id(f["id"]), "title": _clip(f.get("title") or f["id"], MAX_TITLE) or "-"}
            n = f.get("n")
            if isinstance(n, int) and 1 <= n <= 9999:
                out["n"] = n
            out["rawOffset"] = _line_offset
            return out
        if ev == "end":
            out = {"ev": "end", "id": _event_id(f["id"]), "status": f["status"]}
            for k in ("ms", "exit"):
                if k in f:
                    out[k] = f[k]
            return out
        if ev == "tests":
            fail = f["fail"] + f["err"]
            sid = _event_id(f["step"])
            counts = {"pass": max(0, f["total"] - fail - f["skip"]), "fail": fail, "skip": f["skip"]}
            return {"ev": "suite", "step": sid, "fw": self.fw, "suite": sid, "counts": counts, "rawOffset": _line_offset}
        if ev == "note":
            out = {"ev": "note", "level": f["level"], "text": _clip(f["text"], MAX_NOTE) or "-"}
            if "href" in f:
                out["href"] = f["href"]
            if "step" in f:
                out["step"] = _event_id(f["step"])
            return out
        if ev == "done":
            return {"ev": "done", "status": f["status"]}
        return None   # run and report have no terminal-view form


def _set_ctty():
    """In the child, after setsid: make the PTY slave (stdin) the controlling terminal and let ^C and ^\\ reach the job.

    SIGINT and SIGQUIT are reset to their defaults because a backgrounded launcher passes on ignored signals, and an
    ignored signal survives exec.  The signal mask is cleared too, because a JVM blocks SIGQUIT in its threads and a
    child started from one inherits that.  SIGTSTP, SIGTTIN and SIGTTOU are left alone: only an interactive shell
    ignores them, and it resets them for its children; the job leads an orphaned process group, which never stops on
    them anyway."""
    signal.signal(signal.SIGINT, signal.SIG_DFL)
    signal.signal(signal.SIGQUIT, signal.SIG_DFL)
    signal.pthread_sigmask(signal.SIG_SETMASK, ())
    try:
        fcntl.ioctl(0, termios.TIOCSCTTY, 0)
    except OSError:
        pass


class _LineBuffer:
    """Splits a byte stream into lines of at most MAX_PROMPT_LINE bytes.  A longer line is dropped whole, with a warn
    that names no content."""

    def __init__(self, what):
        self.what = what
        self.buf = b""
        self.skipping = False   # inside an oversize line, up to its newline

    def feed(self, data):
        lines = []
        self.buf += data
        while True:
            i = self.buf.find(b"\n")
            if i < 0:
                if len(self.buf) > MAX_PROMPT_LINE:
                    warn(f"{self.what} line over the 1 MiB limit dropped")
                    self.skipping = True
                if self.skipping:
                    self.buf = b""
                return lines
            line, self.buf = self.buf[:i], self.buf[i + 1:]
            if self.skipping:
                self.skipping = False
            elif len(line) > MAX_PROMPT_LINE:
                warn(f"{self.what} line over the 1 MiB limit dropped")
            else:
                lines.append(line)


class _PromptRelay:
    """Two pipes between the job and this process's stdio: the job's prompt lines go to our stdout, our stdin lines
    go to the job.  Nothing here is logged or recorded; a malformed line is dropped with a warn that names no
    content, and a line is relayed as received, so the relay needs to know nothing of ids or kinds."""

    def __init__(self):
        self.out_r, self.out_w = os.pipe()     # job -> us
        self.in_r, self.in_w = os.pipe()       # us -> job
        os.set_blocking(self.out_r, False)
        os.set_blocking(self.in_w, False)
        self._from_job = _LineBuffer("prompt")
        self._from_host = _LineBuffer("answer")
        self._to_job = b""
        self.eof = False                       # our stdin reached EOF: the host is gone
        self._job_closed = False               # every writer of out_r has closed it

    def env(self):
        return {"JUNEAU_PROMPT_FD_OUT": str(self.out_w), "JUNEAU_PROMPT_FD_IN": str(self.in_r)}

    def pass_fds(self):
        return (self.out_w, self.in_r)

    def after_spawn(self):
        """The job has its ends: close ours of them."""
        for fd in (self.out_w, self.in_r):
            with suppress(OSError):
                os.close(fd)

    def read_fds(self):
        return ([] if self._job_closed else [self.out_r]) + ([] if self.eof else [0])

    def write_fds(self):
        return [self.in_w] if self._to_job else []

    def on_readable(self, fd):
        try:
            data = os.read(fd, 65536)
        except BlockingIOError:
            return
        except OSError:
            data = b""
        if fd == 0:
            if not data:
                self.eof = True
                return
            for line in self._from_host.feed(data):
                if self._valid(line, "answer"):
                    self._to_job += line + b"\n"
        elif data:
            self._relay(data)
        else:
            self._job_closed = True

    def _relay(self, data):
        for line in self._from_job.feed(data):
            if self._valid(line, "prompt"):
                sys.stdout.buffer.write(line + b"\n")
                sys.stdout.buffer.flush()

    @staticmethod
    def _valid(line, what):
        try:
            json.loads(line)
        except ValueError:
            warn(f"{what} line is not JSON ({len(line)} bytes), dropped")
            return False
        return True

    def on_writable(self):
        try:
            n = os.write(self.in_w, self._to_job)
            self._to_job = self._to_job[n:]
        except BlockingIOError:
            pass
        except OSError:   # the job closed its end
            self._to_job = b""

    def drain(self):
        """After the job exits: deliver whatever prompt lines are still buffered in the pipe."""
        while True:
            try:
                data = os.read(self.out_r, 65536)
            except OSError:   # BlockingIOError included: nothing more is buffered
                break
            if not data:
                break
            self._relay(data)

    def close(self):
        for fd in (self.out_r, self.in_w):
            with suppress(OSError):
                os.close(fd)


def run_pty(cmd, parser, step_id, title, *, cols, rows, sinks, cwd=None, env=None, stdin_fd=None, prompts=None):  # NOSONAR python:S3776 - orchestration flow kept in one function; splitting would only scatter it
    """Run one tool under a cols x rows PTY as one step and return Result(exit, ms, summary).

    The tool's bytes go to the full log exactly as written (the PTY turns \\n into \\r\\n).  Each line is cleaned with
    pty_clean() before the parser sees it, and _line_offset holds the log offset of its start while its events are
    written.  A signal death exits 128+n with a warn note.  SIGINT/SIGTERM cancel as in run_tool().

    With stdin_fd, bytes read from it are copied to the PTY master unchanged, so they reach the job through the
    terminal's line discipline (^C interrupts, ^D ends a read); they reach the log only if the terminal echoes them.
    EOF on stdin_fd stops the copying but not the job.

    With prompts (a _PromptRelay), the job gets two extra pipes (JUNEAU_PROMPT_FD_OUT and _IN) relayed to this
    process's stdout and stdin.  EOF on stdin then means the host is gone: the job's group gets SIGTERM, then SIGKILL
    after PROMPTS_GRACE_SECONDS, and the run is cancelled.  Not combined with stdin_fd.
    """
    global _line_offset
    t0 = time.monotonic()
    parser = _resolve_parser(parser)
    parser.step_id = step_id
    parser.interactive = True
    guard = _Isolated(parser)
    env = dict(os.environ if env is None else env)
    for key in ("TERMINAL_MARKERS", ACTIVE_ENV, MARKERS_FILE_ENV, RESULT_ENV, RESULT_PARTS_ENV):
        env.pop(key, None)
    env["TERM"] = "xterm-256color"
    if prompts is not None:
        env.update(prompts.env())
    try:
        cmd, env = parser.prepare(cmd, env, cwd)
    except Exception as e:
        warn(f"parser {getattr(parser, 'name', '?')} prepare failed ({e!r}); using the original command")
    dispatch = _Dispatcher(step_id, sinks)
    master = slave = None
    try:
        sinks.open()
        base = sinks.full_path.stat().st_size
        _line_offset = base
        emit("step", id=step_id, n=1, title=title)

        master, slave = os.openpty()
        fcntl.ioctl(slave, termios.TIOCSWINSZ, struct.pack("HHHH", rows, cols, 0, 0))
    except BaseException:
        for fd in (master, slave):
            if fd is not None:
                os.close(fd)
        guard.close()   # prepare() may have made files: the try below is not reached
        sinks.close()
        raise
    try:
        proc = subprocess.Popen(cmd, cwd=cwd, env=env, stdin=slave, stdout=slave, stderr=slave,
                                start_new_session=True, preexec_fn=_set_ctty, close_fds=True,
                                pass_fds=prompts.pass_fds() if prompts is not None else ())
    except OSError as e:
        if prompts is not None:
            prompts.after_spawn()
            prompts.close()
        os.close(master)
        os.close(slave)
        guard.close()
        sinks.close()
        warn(f"cannot start {cmd[0]}: {e}")
        ms = int((time.monotonic() - t0) * 1000)
        emit("end", id=step_id, status="fail", ms=ms, exit=127)
        return Result(127, ms)
    # The slave stays open here until the job has exited and the master is drained: on macOS the last close of the
    # slave can discard output the master has not read yet, which lost a fast job's whole output under load.
    if prompts is not None:
        prompts.after_spawn()
    cancelled = []
    pending = bytearray()   # input read from stdin_fd but not yet written to the master
    in_fd = stdin_fd
    if stdin_fd is not None:
        os.set_blocking(master, False)

    def on_signal(signum, frame):
        cancelled.append(signum)
        raise KeyboardInterrupt

    previous = {}
    try:
        for sig in (signal.SIGINT, signal.SIGTERM):
            previous[sig] = signal.signal(sig, on_signal)
    except ValueError:
        previous = {}

    line = bytearray()
    line_start = base

    def parse(raw, start):
        global _line_offset
        _line_offset = start
        dispatch.apply(guard.call("on_line", pty_clean(bytes(raw))))

    def feed(chunk):
        nonlocal line_start
        line.extend(chunk)
        while True:
            i = line.find(b"\n")
            if i < 0:
                break
            parse(line[:i], line_start)
            del line[:i + 1]
            line_start += i + 1
        if len(line) > MAX_PTY_LINE:   # a line with no end in sight: parse what there is and start a new one
            parse(line, line_start)
            line_start += len(line)
            line.clear()

    def pump(rlist, wlist):  # NOSONAR python:S3776 - orchestration flow kept in one function; splitting would only scatter it
        """One select() turn with input on: copies stdin to the master; returns True if the master is readable."""
        nonlocal in_fd
        r, w, _ = select.select(rlist, wlist, [], 0.1)
        if in_fd is not None and in_fd in r:
            try:
                chunk = os.read(in_fd, 4096)
            except BlockingIOError:
                chunk = None   # nothing readable after all; try again next turn
            except OSError:
                chunk = b""
            if chunk:
                pending.extend(chunk)
            elif chunk is not None:
                in_fd = None   # EOF: stop copying; the job keeps running
        if w:
            try:
                n = os.write(master, bytes(pending[:4096]))
                del pending[:n]
            except BlockingIOError:
                pass
            except OSError as e:
                if e.errno != errno.EIO:
                    raise
                pending.clear()
                in_fd = None
        return master in r

    def pump_prompts():
        """One select() turn with prompts on: relays both directions; returns True if the master is readable.
        Stdin EOF cancels the run."""
        r, w, _ = select.select([master] + prompts.read_fds(), prompts.write_fds(), [], 0.1)
        for fd in r:
            if fd != master:
                prompts.on_readable(fd)
        if w:
            prompts.on_writable()
        if prompts.eof:
            cancelled.append(signal.SIGTERM)
            raise KeyboardInterrupt
        return master in r

    def drain(fd):
        """Reads whatever is still buffered on the PTY master without blocking, until it is empty or reports EIO."""
        while select.select([fd], [], [], 0)[0]:
            try:
                chunk = os.read(fd, 65536)
            except BlockingIOError:
                return
            except OSError as e:
                if e.errno != errno.EIO:
                    raise
                return
            if not chunk:
                return
            sinks.write_full(chunk)
            feed(chunk)

    try:
        try:
            while True:
                try:
                    if prompts is not None:
                        ready = pump_prompts()
                    elif stdin_fd is None:
                        ready, _, _ = select.select([master], [], [], 0.1)
                    else:
                        ready = pump([master] + ([in_fd] if in_fd is not None and not pending else []),
                                     [master] if pending else [])
                    _line_offset = line_start               # a poll event's rawOffset is the end of the last line seen
                    dispatch.apply(guard.call("poll"))
                    if not ready:
                        if proc.poll() is not None:
                            drain(master)   # the child may have written its last bytes after select() timed out
                            if slave is None:
                                break
                            os.close(slave)   # now the last close is safe; EIO follows once any grandchildren let go
                            slave = None
                        continue
                    chunk = os.read(master, 65536)
                except (InterruptedError, BlockingIOError):
                    continue
                except OSError as e:
                    if e.errno != errno.EIO:   # EIO is how a PTY master reports that the slave side has closed
                        raise
                    chunk = b""
                if not chunk:
                    break
                sinks.write_full(chunk)
                feed(chunk)
            proc.wait()
            if prompts is not None:
                prompts.drain()
            if line:
                parse(line, line_start)
                line_start += len(line)
            _line_offset = line_start
            dispatch.apply(guard.call("finish", proc.returncode))
        except KeyboardInterrupt:
            if not cancelled:
                cancelled.append(signal.SIGINT)
            for sig in previous:
                signal.signal(sig, signal.SIG_IGN)
            _terminate_group(proc, PROMPTS_GRACE_SECONDS if prompts is not None else None)
    finally:
        if prompts is not None:
            prompts.close()
        if proc.poll() is None:   # an unexpected error escaped the read loop: do not leave the child running
            try:
                os.killpg(proc.pid, signal.SIGKILL)
            except OSError:
                proc.kill()
            proc.wait()
        guard.close()
        for sig, handler in previous.items():
            signal.signal(sig, handler)
        if slave is not None:
            os.close(slave)
        os.close(master)
        sinks.close()

    ms = int((time.monotonic() - t0) * 1000)
    if cancelled:
        dispatch.close_children("fail")
        emit("end", id=step_id, status="fail", ms=ms, exit=130)
        raise KeyboardInterrupt
    rc = proc.returncode
    if rc < 0:
        try:
            name = signal.Signals(-rc).name
        except ValueError:
            name = f"signal {-rc}"
        note("warn", f"{step_id} killed by {name}", step=step_id)
        rc = 128 - rc
    status = "ok" if rc == 0 else "fail"
    dispatch.close_children(status)
    dispatch.flush_tests(step_id)
    emit("end", id=step_id, status=status, ms=ms, exit=None if rc == 0 else rc)
    return Result(rc, ms, dispatch.summary)


def _main_pty(ap, ns, cmd):  # NOSONAR python:S3776 - orchestration flow kept in one function; splitting would only scatter it
    """The --pty CLI: check the options, write the .size sidecar, run the tool and always end with a done event."""
    global _events
    if ns.input and not ns.pty:
        ap.error("--input needs --pty")
    if ns.prompts and not ns.pty:
        ap.error("--prompts needs --pty")
    if ns.prompts and ns.input:
        ap.error("--prompts cannot be combined with --input")
    if not ns.pty:
        ap.error("--events and --size need --pty")
    if not ns.events:
        ap.error("--pty needs --events PATH")
    if not ns.full_log:
        ap.error("--pty needs --full-log PATH")
    if os.name != "posix":
        ap.error("--pty is only supported on POSIX systems")
    cols, rows = DEFAULT_SIZE
    if ns.size:
        m = SIZE_RE.match(ns.size)
        if not m or not (1 <= int(m.group(1)) <= 9999 and 1 <= int(m.group(2)) <= 9999):
            ap.error(f"--size must be COLSxROWS, e.g. 120x40; got {ns.size!r}")
        cols, rows = int(m.group(1)), int(m.group(2))
    sinks = Sinks(ns.console or "none", ns.full_log, ns.board_log)
    sinks.full_path.parent.mkdir(parents=True, exist_ok=True)
    Path(str(sinks.full_path) + ".size").write_text(json.dumps({"cols": cols, "rows": rows}), encoding="utf-8")
    _events = _EventsFile(Sinks._resolve(ns.events), ns.tool)
    try:
        try:
            result = run_pty(cmd, ns.tool, ns.step or ns.tool, ns.title or " ".join(cmd[:2]),
                             cols=cols, rows=rows, sinks=sinks, stdin_fd=0 if ns.input == "stdin" else None,
                             prompts=_PromptRelay() if ns.prompts == "stdio" else None)
        except KeyboardInterrupt:
            _events.write("done", {"status": "cancelled"})
            return 130
        _events.write("done", {"status": "ok" if result.exit == 0 else "fail"})
        return result.exit
    finally:
        _events.close()
        _events = None


# ---------------------------------------------------------------------------------------------------------------------
# CLI
# ---------------------------------------------------------------------------------------------------------------------


def _git(*args, cwd=None):
    try:
        out = subprocess.run(["git", *args], capture_output=True, text=True, check=True, cwd=cwd,
                             timeout=5).stdout.strip()
        return out or None
    except Exception:
        return None


def _parser_names():
    """The CLI's parser choices: the built-ins plus any registered in juneau_terminal_scripts.parsers, if it can be found."""
    names = set(PARSERS)
    try:
        names.update(_toolkit_package().REGISTRY)
    except Exception:
        pass
    return sorted(names)


def _cli_view(sinks):
    """True when the CLI draws the live console view itself, as a script's session would: board, markers off, not
    inside another session, on a terminal that can redraw.  Its row then gets unit lines (pytest and Playwright files),
    and Playwright the reporter that feeds them.  Elsewhere the board console prints the parser's lines as before."""
    if sinks.console != "board" or enabled() or os.environ.get(SESSION_ENV) == "1":
        return False
    return (getattr(sys.stdout, "isatty", lambda: False)() and os.environ.get("TERM") != "dumb"
            and os.environ.get(LIVE_ENV) != "0")


def main(argv=None):  # NOSONAR python:S3776 - orchestration flow kept in one function; splitting would only scatter it
    ap = argparse.ArgumentParser(prog="juneau_terminal.py", description="Run one tool as one terminal-protocol step.")
    ap.add_argument("--console", choices=CONSOLE_MODES)
    ap.add_argument("--full-log")
    ap.add_argument("--board-log")
    ap.add_argument("--step")
    ap.add_argument("--title")
    ap.add_argument("--pty", action="store_true")
    ap.add_argument("--size")
    ap.add_argument("--events")
    ap.add_argument("--input", choices=["stdin"], help="copy this process's stdin to the PTY (needs --pty)")
    ap.add_argument("--prompts", choices=["stdio"],
                    help="relay the job's prompt channel over this process's stdin and stdout (needs --pty)")
    ap.add_argument("tool", choices=_parser_names())
    ap.add_argument("cmd", nargs=argparse.REMAINDER)
    ns = ap.parse_args(argv)
    cmd = ns.cmd[1:] if ns.cmd[:1] == ["--"] else ns.cmd
    if not cmd:
        ap.error("no command given after --")
    if ns.pty or ns.events or ns.size or ns.input or ns.prompts:
        return _main_pty(ap, ns, cmd)
    history_start()
    sinks = Sinks(ns.console, ns.full_log, ns.board_log)
    owner = reporting() and not _nested()
    nested = reporting() and _nested()     # still runs run() and done(): its row joins the owner's result file
    if owner or nested:
        run(mode="test", project=Path.cwd().name, branch=_git("rev-parse", "--abbrev-ref", "HEAD"),
            head=_git("rev-parse", "--short", "HEAD"))
    title = ns.title or " ".join(cmd[:2])
    view = _cli_view(sinks)
    if view:
        session(title, sinks=sinks)
    try:
        try:
            result = run_tool(cmd, ns.tool, ns.step or ns.tool, title, sinks=sinks)
        except KeyboardInterrupt:
            if owner or nested or view:
                done("cancelled", exit=130)     # with a view, its final line
            return 130
        if owner or nested or view:
            done("ok" if result.exit == 0 else "fail", exit=result.exit)
        return result.exit
    finally:
        if view:
            end_session()


if __name__ == "__main__":
    sys.exit(main())
