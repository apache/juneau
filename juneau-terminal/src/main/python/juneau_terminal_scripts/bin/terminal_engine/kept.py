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
"""The prompt a leader pane shows after its command ended: a clickable close button (SGR mouse reporting, tmux `mouse on`),
Enter, or a timeout; and the plain Enter prompt of a read-only pane."""

import os
import re
import select
import signal
import sys
import time
import unicodedata

from .mouse import left_press
from .tmux import tmux_out
from .ttymode import CbreakInput

BUTTON = "[ click here to close ]"
HINT = "  (or press Enter)"
CLOSE_LINE = "Press Enter to close this window"
MOUSE_ON = "\033[?1000h\033[?1006h"
MOUSE_OFF = "\033[?1006l\033[?1000l"


def click_hit(seq, row=None, c1=None, c2=None):
    """True when seq (the bytes after the ESC of a mouse report) is a left press; with row, c1, c2 also on that row and between those columns."""
    press = left_press(seq)
    if press is None:
        return False
    if row is None:
        return True
    x, y = press
    return y == row and c1 <= x <= c2


def prompt_prefix(rc, cancelled):
    if cancelled:
        return "[cancelled, exit %s] stopped by tmux-pane.sh cancel;  " % rc
    return "[exit %s]  " % rc


def readonly_message(rc, cancelled):
    if cancelled:
        return "\n[cancelled, exit %s] stopped by tmux-pane.sh cancel; press Enter to close this pane\n" % rc
    return "\n[exit %s] press Enter to close this pane\n" % rc


def button_box(report, prefix):
    """(row, c1, c2) of the button from a cursor-position report `ESC [ row ; col` (with or without its closing R) read on
    the line below the button, or None."""
    m = re.search(rb"\[(\d+);(\d+)R?\Z", report)
    if not m:
        return None
    c1 = len(prefix) + 1
    return int(m.group(1)) - 1, c1, c1 + len(BUTTON) - 1


def _write(text):
    sys.stdout.write(text)
    sys.stdout.flush()


def _read_byte(fd, timeout):
    """One byte; None on timeout; b"" at end of input."""
    if timeout is not None and not select.select([fd], [], [], max(timeout, 0))[0]:
        return None
    return os.read(fd, 1)


def _read_until(fd, final, timeout):
    got = b""
    deadline = time.monotonic() + timeout
    while time.monotonic() < deadline:
        b = _read_byte(fd, deadline - time.monotonic())
        if not b:
            break
        got += b
        if b == final:
            break
    return got


def _terminal_columns(fd):
    try:
        return os.get_terminal_size(fd).columns
    except OSError:
        return 0


_ANSI = re.compile(r"\x1b\[[0-9;?]*[A-Za-z]")


def cut_visible(text, width):
    """text cut to width columns, escapes kept (they take none) and wide characters counted as two; a cut line ends in a reset."""
    out, used, i = [], 0, 0
    while i < len(text):
        m = _ANSI.match(text, i)
        if m:
            out.append(m.group())
            i = m.end()
            continue
        w = 2 if unicodedata.east_asian_width(text[i]) in "WF" else 1
        if used + w > width:
            return "".join(out) + "\033[0m"
        out.append(text[i])
        used += w
        i += 1
    return "".join(out)


def screen_lines():
    """The pane's visible lines, colour kept, wrapped lines joined, trailing blanks dropped: what a resize would rewrap into a mess."""
    text = tmux_out("capture-pane", "-p", "-e", "-J", "-t", os.environ.get("TMUX_PANE", ""))
    lines = [line.rstrip() for line in text.split("\n")]
    while lines and not lines[-1]:
        lines.pop()
    return lines


def quiet_wait():
    """Wait with nothing on the screen until the run closes the pane."""
    while True:
        time.sleep(3600)


def _rows(fd):
    try:
        return os.get_terminal_size(fd).lines
    except OSError:
        return 24


def kept_wait(prefix, minutes=None, fd=0):  # NOSONAR python:S3776 - orchestration flow kept in one function; splitting would only scatter it
    """Print PREFIX and the close button, then wait for a click on the button, Enter, or the timeout (minutes).  The button's
    row comes from a cursor-position report taken on the line below it; when that fails, or the line would wrap, any left click closes."""
    def die(signum, frame):
        raise SystemExit(130)
    resized = []
    old = {s: signal.signal(s, die) for s in (signal.SIGHUP, signal.SIGINT, signal.SIGTERM)}
    old[signal.SIGWINCH] = signal.signal(signal.SIGWINCH, lambda signum, frame: resized.append(1))
    board = screen_lines()
    try:
        with CbreakInput(fd):
            try:
                _write(MOUSE_ON)
                _write("\n%s%s%s\n" % (prefix, BUTTON, HINT))
                row, c1, c2 = _button(fd, prefix)
                _write(CLOSE_LINE)      # no newline: the pane never scrolls, so the button's row stays right
                deadline = time.monotonic() + minutes * 60 if minutes is not None else None
                while True:
                    left = None if deadline is None else deadline - time.monotonic()
                    if left is not None and left <= 0:
                        break
                    if resized:
                        # The finished board is plain text in the pane, which tmux rewraps (and no process redraws): lay it out again, cut to the width.
                        del resized[:]
                        width = max(1, _terminal_columns(fd) - 1)
                        shown = board[-max(0, _rows(fd) - 4):]
                        _write("\033[H\033[2J" + "".join(cut_visible(line, width) + "\n" for line in shown))
                        _write("\n%s%s%s\n" % (prefix, BUTTON, HINT))
                        row, c1, c2 = _button(fd, prefix)
                        _write(CLOSE_LINE)
                    ch = _read_byte(fd, 0.25 if left is None else min(left, 0.25))
                    if ch is None:
                        continue
                    if ch == b"":
                        break
                    if ch in (b"\r", b"\n"):
                        break
                    if ch != b"\033":
                        continue
                    seq = ""
                    while True:
                        c = _read_byte(fd, 1.0)
                        if not c:
                            break
                        seq += c.decode("latin-1")
                        if c in (b"M", b"m") or len(seq) >= 24:
                            break
                    if click_hit(seq, row, c1, c2):
                        break
            finally:
                _write(MOUSE_OFF)
    finally:
        for s, h in old.items():
            signal.signal(s, h)


def _button(fd, prefix):
    """(row, c1, c2) of the close button just written, from a cursor-position report; all None when it cannot be told."""
    box = None
    if _terminal_columns(fd) > len(prefix) + len(BUTTON) + len(HINT):
        _write("\033[6n")
        box = button_box(_read_until(fd, b"R", 1.0), prefix)
    return box if box else (None, None, None)


def readonly_wait(rc, cancelled, minutes=None):
    """A read-only pane ignores keystrokes at the terminal, so no button and no mouse mode: print the prompt and wait for a
    line, or for the timeout."""
    _write(readonly_message(rc, cancelled))
    if select.select([sys.stdin], [], [], minutes * 60 if minutes is not None else None)[0]:
        try:
            sys.stdin.readline()
        except OSError:
            pass
