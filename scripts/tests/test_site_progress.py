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
"""The Site prep and Javadoc rows: SiteProgress's counting, and View.site_cmd's two rows around one Maven run."""

import contextlib
import subprocess
import sys
import types

import pytest

import terminal_view
from conftest import load_script
from terminal_view import SiteProgress

build_docs = load_script('build-docs.py')


def building(k, n=103):
    return f"[INFO] Building Apache Juneau Module {k} 10.1.0-SNAPSHOT    [{k}/{n}]"


FORK = "[INFO] Forking Apache Juneau Core 10.1.0-SNAPSHOT"
JAVADOC = '[INFO] Generating "Javadoc" report       --- maven-javadoc-plugin:3.12.0:aggregate'


def feed_all(progress, lines):
    return [e for line in lines for e in progress.feed(line)]


def test_first_building_line_sizes_the_prep_bar():
    assert SiteProgress().feed(building(1)) == [('count', 'site', 0, 309)]


def test_each_forking_line_advances_site_prep():
    events = feed_all(SiteProgress(), [building(1), FORK, "[INFO] --- enforcer:3.6.3:enforce @ x ---", FORK])
    assert events[1:] == [('count', 'site', 1, 309), ('count', 'site', 2, 309)]


def test_prep_count_is_clamped_to_its_total():
    progress = SiteProgress()
    progress.feed(building(1, 2))        # total 6
    events = feed_all(progress, [FORK] * 9)
    assert events[-1] == ('count', 'site', 6, 6)
    assert max(e[2] for e in events) == 6


def test_forking_before_any_building_line_sends_nothing():
    assert SiteProgress().feed(FORK) == []


def test_javadoc_line_switches_phase_and_zeroes_the_javadoc_bar():
    progress = SiteProgress()
    feed_all(progress, [building(1), FORK])
    assert progress.feed(JAVADOC) == [('phase', 'javadoc'), ('count', 'javadoc', 0, 103)]


def test_javadoc_counts_modules_whose_site_finished():
    progress = SiteProgress()
    feed_all(progress, [building(1), JAVADOC])
    assert progress.feed(building(2)) == [('count', 'javadoc', 1, 103)]
    assert progress.feed(building(103)) == [('count', 'javadoc', 102, 103)]


def test_forks_after_the_switch_do_not_touch_site_prep():
    progress = SiteProgress()
    feed_all(progress, [building(1), JAVADOC])
    assert progress.feed(FORK) == []


def test_building_past_module_one_switches_when_no_javadoc_line_showed():
    progress = SiteProgress()
    feed_all(progress, [building(1), FORK])
    assert progress.feed(building(2)) == [('phase', 'javadoc'), ('count', 'javadoc', 1, 103)]


def test_a_repeated_figure_is_sent_once():
    progress = SiteProgress()
    feed_all(progress, [building(1), JAVADOC])
    assert progress.feed(building(2)) and progress.feed(building(2)) == []


def test_done_counts_the_whole_row_and_is_empty_when_the_size_is_unknown():
    progress = SiteProgress()
    assert progress.done('site') == []
    progress.feed(building(1, 4))
    assert progress.done('site') == [('count', 'site', 12, 12)]
    assert progress.done('javadoc') == [('count', 'javadoc', 4, 4)]


# ----------------------------------------------------------------------------------------------------------------------
# View.site_cmd

class RecordingRun:
    """A juneau_terminal_scripts.run stand-in that records the rows and counts."""

    def __init__(self):
        self.log = []

    @contextlib.contextmanager
    def step(self, id, title, *, label=None, parent=None):
        self.log.append(('open', id, label))
        step = types.SimpleNamespace(summary=None, skip=lambda reason=None: self.log.append(('skip', id, reason)))
        try:
            yield step
        except BaseException:
            self.log.append(('fail', id))
            raise
        self.log.append(('close', id))

    def count(self, done, total, kind='files'):
        self.log.append(('count', done, total, kind))

    def err(self, text=''):
        self.log.append(('err', text))


def mvn_output(*lines):
    """A command that prints lines, as Maven would, and exits with the given code."""
    def make(code=0):
        script = "import sys\nfor l in sys.argv[2:]: print(l, flush=True)\nsys.exit(int(sys.argv[1]))"
        return [sys.executable, '-c', script, str(code), *lines]
    return make


def run_site(monkeypatch, cmd):
    monkeypatch.delitem(sys.modules, 'juneau_terminal', raising=False)
    run = RecordingRun()
    view = terminal_view.View(run)
    error = None
    try:
        view.site_cmd(cmd, cwd=None)
    except subprocess.CalledProcessError as e:
        error = e
    return run.log, error


def test_site_cmd_draws_site_prep_then_javadoc_with_counts(monkeypatch):
    make = mvn_output(building(1, 2), FORK, FORK, JAVADOC, building(2, 2))
    log, error = run_site(monkeypatch, make())
    assert error is None
    assert log == [
        ('open', 'site', 'Site prep'), ('count', 0, 6, 'modules'), ('count', 1, 6, 'modules'),
        ('count', 2, 6, 'modules'), ('close', 'site'),
        ('open', 'javadoc', 'Javadoc'), ('count', 0, 2, 'modules'), ('count', 1, 2, 'modules'),
        ('count', 2, 2, 'modules'), ('close', 'javadoc')]


def test_site_cmd_without_a_javadoc_phase_draws_the_row_skipped(monkeypatch):
    log, error = run_site(monkeypatch, mvn_output(building(1, 1), FORK)())
    assert error is None
    assert log[-3:] == [('open', 'javadoc', 'Javadoc'), ('skip', 'javadoc', 'no Javadoc phase in the Maven output'),
                        ('close', 'javadoc')]


def test_site_cmd_failure_fails_the_open_row_with_the_error_lines(monkeypatch):
    make = mvn_output(building(1, 2), "[ERROR] Failed to execute goal x", "[ERROR] second")
    log, error = run_site(monkeypatch, make(1))
    assert error is not None and error.returncode == 1
    assert ('err', '[ERROR] Failed to execute goal x') in log and ('err', '[ERROR] second') in log
    assert log[-1] == ('fail', 'site')


def test_site_cmd_failure_without_error_lines_still_says_why(monkeypatch):
    log, error = run_site(monkeypatch, mvn_output(building(1, 2))(3))
    assert error is not None
    assert ('err', 'mvn site exited with code 3') in log


def test_site_cmd_writes_the_output_to_the_full_log(monkeypatch):
    written = []

    class Sinks:
        def open(self):
            written.append('open')

        def write_full(self, chunk):
            written.append(chunk)

        def close(self):
            written.append('close')

    monkeypatch.setitem(sys.modules, 'juneau_terminal', types.SimpleNamespace(Sinks=Sinks))
    run = RecordingRun()
    terminal_view.View(run).site_cmd(mvn_output(building(1, 1), JAVADOC)(), cwd=None)
    assert written[0] == 'open' and written[-1] == 'close'
    assert b''.join(w for w in written if isinstance(w, bytes)).decode().splitlines() == [building(1, 1), JAVADOC]


def test_site_cmd_plain_runs_one_command(monkeypatch):
    calls = []
    view = terminal_view.View(None)
    monkeypatch.setattr(view, 'cmd', lambda cmd, **kw: calls.append((cmd, kw)))
    view.site_cmd(['mvn', 'site'], cwd='/j')
    (cmd, kw), = calls
    assert cmd == ['mvn', 'site'] and kw['id'] == 'site' and kw['label'] == 'Site prep' and kw['cwd'] == '/j'


# ----------------------------------------------------------------------------------------------------------------------
# build-docs.py: the rows, --dry-run and --skip-maven

def test_build_rows_has_site_prep_then_javadoc():
    rows = list(terminal_view.BUILD_ROWS)
    assert rows[rows.index(('site', 'Site prep')) + 1] == ('javadoc', 'Javadoc')


def test_generate_maven_site_live_uses_the_two_row_runner(monkeypatch):
    calls = []
    view = terminal_view.View(RecordingRun())
    monkeypatch.setattr(view, 'site_cmd', lambda cmd, **kw: calls.append((cmd, kw)))
    monkeypatch.setattr(build_docs, 'VIEW', view)
    monkeypatch.setattr(build_docs, 'DRY_RUN', False)
    build_docs.generate_maven_site('/juneau')
    assert calls == [(['mvn', 'site', '-DskipTests'], {'cwd': '/juneau'})]


@pytest.mark.parametrize('dry_run, view', [(True, terminal_view.View(RecordingRun())), (False, terminal_view.View(None))])
def test_generate_maven_site_dry_run_and_plain_run_one_command(monkeypatch, dry_run, view):
    calls = []
    monkeypatch.setattr(build_docs, 'VIEW', view)
    monkeypatch.setattr(build_docs, 'DRY_RUN', dry_run)
    monkeypatch.setattr(build_docs, 'run_command', lambda cmd, **kw: calls.append((cmd, kw)))
    build_docs.generate_maven_site('/juneau')
    (cmd, kw), = calls
    assert cmd == ['mvn', 'site', '-DskipTests'] and kw['id'] == 'site' and kw['label'] == 'Site prep'


def test_skip_maven_skips_both_site_rows():
    args = types.SimpleNamespace(skip_npm=False, skip_maven=True, skip_verify=False)
    plan = {id: reason for id, _label, reason in build_docs.row_plan(args)}
    assert plan['site'] == plan['javadoc'] == '--skip-maven'
