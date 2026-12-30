#!/usr/bin/env python3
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
"""Tests for push.py: the Prechecks, the commit-and-push step against real git, and the dry run's plan."""

import argparse
import subprocess
import sys
from types import SimpleNamespace
from pathlib import Path

import pytest

import terminal_view
from conftest import load_script

push = load_script('push.py')
stage = push.load_sibling('release-docs-stage.py')


def git(repo, *args):
    return subprocess.run(['git', *args], cwd=repo, check=True, capture_output=True, text=True).stdout.strip()


@pytest.fixture
def docs(tmp_path):
    """A clone of a bare remote on branch docs, with the ASF identity configured."""
    remote = tmp_path / 'remote.git'
    git(tmp_path, 'init', '--bare', '-b', 'docs', str(remote))
    seed = tmp_path / 'seed'
    seed.mkdir()
    git(seed, 'init', '-b', 'docs', '.')
    git(seed, 'config', 'user.email', stage.REQUIRED_GIT_EMAIL)
    git(seed, 'config', 'user.name', 'Push Test')
    (seed / 'a.md').write_text('one\n', encoding='utf-8')
    git(seed, 'add', 'a.md')
    git(seed, 'commit', '-q', '-m', 'initial')
    git(seed, 'remote', 'add', 'origin', str(remote))
    git(seed, 'push', '-q', '-u', 'origin', 'docs')
    work = tmp_path / 'juneau-docs'
    git(tmp_path, 'clone', '-q', str(remote), str(work))
    git(work, 'config', 'user.email', stage.REQUIRED_GIT_EMAIL)
    git(work, 'config', 'user.name', 'Push Test')
    return work


class RecordingView(terminal_view.View):
    """A plain view that records rows instead of running commands."""

    def __init__(self):
        super().__init__()
        self.cmds = []
        self.skips = []
        self.said = []

    def cmd(self, cmd, **kw):
        self.cmds.append((kw['id'], list(cmd)))
        subprocess.run(cmd, cwd=kw.get('cwd'), check=True, capture_output=True)

    def skip(self, id, label, title, reason, **kw):
        self.skips.append((id, reason))

    def say(self, text='', level='info'):
        self.said.append(text)


def test_identity_other_than_apache_fails(docs):
    git(docs, 'config', 'user.email', 'someone@example.com')
    status, reason, _ = stage.identity_problem(docs)
    assert status == 'fail' and 'someone@example.com' in reason


def test_a_branch_other_than_docs_fails(docs):
    assert push.branch_problem(docs) is None
    git(docs, 'checkout', '-q', '-b', 'topic')
    status, reason, hints = push.branch_problem(docs)
    assert status == 'fail' and 'topic' in reason and hints == ('git checkout docs',)


def test_unstaged_and_untracked_files_are_unreviewed_but_staged_and_ignored_are_not(docs):
    assert push.unreviewed_problem(docs) is None
    (docs / 'a.md').write_text('two\n', encoding='utf-8')
    (docs / 'new.md').write_text('new\n', encoding='utf-8')
    (docs / '.gitignore').write_text('ignored.txt\n', encoding='utf-8')
    (docs / 'ignored.txt').write_text('x\n', encoding='utf-8')
    git(docs, 'add', '.gitignore')
    status, reason, hints = push.unreviewed_problem(docs)
    assert status == 'fail' and reason.startswith('2 unreviewed paths')
    assert 'a.md' in hints and 'new.md' in hints and 'ignored.txt' not in hints and '.gitignore' not in hints
    git(docs, 'add', 'a.md', 'new.md')
    assert push.unreviewed_problem(docs) is None


def test_behind_upstream_fails(docs, tmp_path):
    other = tmp_path / 'other'
    git(tmp_path, 'clone', '-q', str(tmp_path / 'remote.git'), str(other))
    git(other, 'config', 'user.email', stage.REQUIRED_GIT_EMAIL)
    git(other, 'config', 'user.name', 'Other')
    (other / 'b.md').write_text('b\n', encoding='utf-8')
    git(other, 'add', 'b.md')
    git(other, 'commit', '-q', '-m', 'other')
    git(other, 'push', '-q')
    status, reason, _ = push.upstream_problem(docs)
    assert status == 'fail' and 'behind' in reason


def test_a_current_branch_with_an_upstream_passes(docs):
    assert push.upstream_problem(docs) is None


def test_commit_and_push_commits_the_index_as_found_and_pushes(docs, tmp_path):
    (docs / 'a.md').write_text('two\n', encoding='utf-8')
    git(docs, 'add', 'a.md')
    view = RecordingView()

    assert push.commit_and_push(view, docs, 'docs update') == 0

    assert [id for id, _ in view.cmds] == ['commit', 'push']
    assert git(docs, 'log', '-1', '--format=%s') == 'docs update'
    assert git(tmp_path / 'remote.git', 'rev-parse', 'docs') == git(docs, 'rev-parse', 'HEAD')


def test_commit_and_push_never_stages(docs):
    (docs / 'a.md').write_text('two\n', encoding='utf-8')
    view = RecordingView()

    assert push.commit_and_push(view, docs, 'msg') == 0

    assert view.cmds == [] and ('commit', 'nothing staged') in view.skips
    assert git(docs, 'diff', '--cached', '--name-only') == ''
    assert git(docs, 'diff', '--name-only') == 'a.md'     # still unstaged, untouched


def test_nothing_staged_but_unpushed_commits_are_pushed(docs, tmp_path):
    (docs / 'a.md').write_text('two\n', encoding='utf-8')
    git(docs, 'commit', '-q', '-am', 'local only')
    view = RecordingView()

    assert push.commit_and_push(view, docs, 'unused') == 0

    assert [id for id, _ in view.cmds] == ['push'] and ('commit', 'nothing staged') in view.skips
    assert git(tmp_path / 'remote.git', 'rev-parse', 'docs') == git(docs, 'rev-parse', 'HEAD')


def test_nothing_to_commit_or_push_skips_both(docs):
    view = RecordingView()
    assert push.commit_and_push(view, docs, 'msg') == 0
    assert view.cmds == [] and [id for id, _ in view.skips] == ['commit', 'push']


def test_push_plan_has_stage_rows_only_when_staging():
    ids = lambda **kw: [id for id, _ in push.push_plan(argparse.Namespace(no_stage=kw['no_stage'], direct=True))]
    assert ids(no_stage=False)[-2:] == ['stage', 'url'] and 'commit' in ids(no_stage=False)
    assert 'stage' not in ids(no_stage=True) and ids(no_stage=True)[-2:] == ['commit', 'push']


def test_dry_run_runs_the_prechecks_and_changes_nothing(docs, capsys):
    (docs / 'a.md').write_text('two\n', encoding='utf-8')
    args = argparse.Namespace(no_stage=False, direct=True, message='m')
    head = git(docs, 'rev-parse', 'HEAD')

    code = push.dry_run(args, terminal_view.View(), stage, docs)

    out = capsys.readouterr().out
    assert code == 1 and 'Steps that would be executed' in out and 'Unreviewed changes' in out
    assert git(docs, 'rev-parse', 'HEAD') == head


def test_push_never_calls_the_production_release():
    source = (Path(push.__file__)).read_text(encoding='utf-8')
    assert 'asf-site' not in source and "load_sibling('release-docs.py')" not in source


# ---------------------------------------------------------------------------------------
# AI artifacts: regenerated after the Prechecks pass, and only that run's own output is staged.
# ---------------------------------------------------------------------------------------
FAKE_CHECK = ("import pathlib, sys\n"
              "root = pathlib.Path(__file__).resolve().parent.parent\n"
              "sys.exit(0 if (root / 'static' / 'llms.txt').read_text() == 'new' else 1)\n")


def fake_generator(extra=''):
    return ("import pathlib\n"
            "root = pathlib.Path(__file__).resolve().parent.parent\n"
            "(root / 'static' / 'ai').mkdir(parents=True, exist_ok=True)\n"
            "(root / 'static' / 'llms.txt').write_text('new')\n"
            "(root / 'static' / 'ai' / 'manifest.json').write_text('{}')\n" + extra)


@pytest.fixture
def docs_ai(docs, tmp_path):
    """docs with committed fake check/generate scripts and a stale static/llms.txt; returns (docs, juneau_root)."""
    (docs / 'scripts').mkdir()
    (docs / 'scripts' / 'check-ai-artifacts.py').write_text(FAKE_CHECK, encoding='utf-8')
    (docs / 'scripts' / 'generate-ai-artifacts.py').write_text(fake_generator(), encoding='utf-8')
    (docs / 'static').mkdir()
    (docs / 'static' / 'llms.txt').write_text('old', encoding='utf-8')
    git(docs, 'add', '-A')
    git(docs, 'commit', '-q', '-m', 'ai fixtures')
    juneau = tmp_path / 'juneau'
    juneau.mkdir()
    return docs, juneau


def test_fresh_ai_artifacts_are_left_alone(docs_ai):
    docs, juneau = docs_ai
    (docs / 'static' / 'llms.txt').write_text('new', encoding='utf-8')
    git(docs, 'commit', '-q', '-am', 'fresh')
    view = RecordingView()

    assert push.regenerate_ai_artifacts(view, docs, juneau) == (0, [])

    assert git(docs, 'status', '--porcelain') == ''


def test_stale_ai_artifacts_are_regenerated_and_exactly_those_paths_staged(docs_ai):
    docs, juneau = docs_ai
    (docs / 'a.md').write_text('reviewed\n', encoding='utf-8')
    git(docs, 'add', 'a.md')                       # the operator's own staged work
    view = RecordingView()

    code, paths = push.regenerate_ai_artifacts(view, docs, juneau)

    assert code == 0 and paths == ['static/ai/manifest.json', 'static/llms.txt']
    assert git(docs, 'diff', '--cached', '--name-only').splitlines() == ['a.md', *paths]
    assert git(docs, 'status', '--porcelain') .count('\n') == 2        # nothing left unstaged
    said = '\n'.join(view.said)
    assert 'static/llms.txt' in said and 'static/ai/manifest.json' in said


def test_a_generator_that_touches_anything_else_is_refused_and_stages_nothing(docs_ai):
    docs, juneau = docs_ai
    (docs / 'scripts' / 'generate-ai-artifacts.py').write_text(
        fake_generator("(root / 'a.md').write_text('clobbered')\n"), encoding='utf-8')
    git(docs, 'commit', '-q', '-am', 'bad generator')
    view = RecordingView()

    code, paths = push.regenerate_ai_artifacts(view, docs, juneau)

    assert code == 1 and paths == []
    assert git(docs, 'diff', '--cached', '--name-only') == ''


def test_a_path_the_operator_already_staged_is_refused(docs_ai):
    docs, juneau = docs_ai
    (docs / 'static' / 'llms.txt').write_text('hand edit', encoding='utf-8')
    git(docs, 'add', 'static/llms.txt')

    code, paths = push.regenerate_ai_artifacts(RecordingView(), docs, juneau)

    assert code == 1 and paths == []
    assert git(docs, 'diff', '--cached', '--name-only') == 'static/llms.txt'      # left staged, untouched


def test_a_failing_generator_fails_the_step(docs_ai):
    docs, juneau = docs_ai
    (docs / 'scripts' / 'generate-ai-artifacts.py').write_text('import sys\nsys.exit(3)\n', encoding='utf-8')

    assert push.regenerate_ai_artifacts(RecordingView(), docs, juneau) == (1, [])


def test_without_a_juneau_checkout_the_step_is_skipped(docs_ai):
    docs, _ = docs_ai
    view = RecordingView()

    assert push.regenerate_ai_artifacts(view, docs, None) == (0, [])

    assert view.skips == [('ai-artifacts', 'no Juneau checkout')]


def test_unstage_regenerated_unstages_exactly_those_paths(docs_ai):
    docs, juneau = docs_ai
    (docs / 'a.md').write_text('reviewed\n', encoding='utf-8')
    git(docs, 'add', 'a.md')
    _, paths = push.regenerate_ai_artifacts(RecordingView(), docs, juneau)

    push.unstage_regenerated(docs, paths)

    assert git(docs, 'diff', '--cached', '--name-only') == 'a.md'


def test_a_run_that_fails_before_the_commit_unstages_what_it_regenerated(docs_ai, monkeypatch):
    docs, juneau = docs_ai

    def failing_steps(args, view, stage, docs_dir, juneau_root, regenerated):
        regenerated.extend(push.regenerate_ai_artifacts(view, docs_dir, juneau_root)[1])
        return 1
    monkeypatch.setattr(push, '_run_steps', failing_steps)

    assert push.push_steps(argparse.Namespace(), RecordingView(), stage, docs, juneau) == 1

    assert git(docs, 'diff', '--cached', '--name-only') == ''


def test_a_run_that_raises_before_the_commit_unstages_too(docs_ai, monkeypatch):
    docs, juneau = docs_ai

    def raising_steps(args, view, stage, docs_dir, juneau_root, regenerated):
        regenerated.extend(push.regenerate_ai_artifacts(view, docs_dir, juneau_root)[1])
        raise KeyboardInterrupt
    monkeypatch.setattr(push, '_run_steps', raising_steps)

    with pytest.raises(KeyboardInterrupt):
        push.push_steps(argparse.Namespace(), RecordingView(), stage, docs, juneau)

    assert git(docs, 'diff', '--cached', '--name-only') == ''


def test_a_successful_run_leaves_the_regenerated_paths_staged_for_the_commit(docs_ai, monkeypatch):
    docs, juneau = docs_ai

    def ok_steps(args, view, stage, docs_dir, juneau_root, regenerated):
        regenerated.extend(push.regenerate_ai_artifacts(view, docs_dir, juneau_root)[1])
        return 0
    monkeypatch.setattr(push, '_run_steps', ok_steps)

    assert push.push_steps(argparse.Namespace(), RecordingView(), stage, docs, juneau) == 0

    assert git(docs, 'diff', '--cached', '--name-only').splitlines() == ['static/ai/manifest.json', 'static/llms.txt']


def test_the_plan_draws_the_ai_artifacts_row_right_after_the_prechecks():
    ids = [id for id, _ in push.push_plan(argparse.Namespace(no_stage=True))]
    assert ids[:2] == ['prechecks', 'ai-artifacts']


def test_the_dry_run_names_the_one_staging_exception(docs, capsys):
    push.dry_run(argparse.Namespace(no_stage=False, message='m'), terminal_view.View(), stage, docs)
    out = capsys.readouterr().out
    assert 'check-ai-artifacts.py' in out and 'generate-ai-artifacts.py' in out
    assert 'stages nothing else' in out


JD = 'static/javadocs/10.0.0/'


@pytest.fixture
def docs_jd(docs):
    """docs with committed javadoc pages and a non-javadoc tracked file the 'build' will rewrite."""
    (docs / 'static' / 'javadocs' / '10.0.0').mkdir(parents=True)
    for name in ('A.html', 'B.html', 'Gone.html'):
        (docs / JD / name).write_text('old', encoding='utf-8')
    (docs / 'build-map.json').write_text('{}', encoding='utf-8')
    git(docs, 'add', '-A')
    git(docs, 'commit', '-q', '-m', 'javadoc fixtures')
    return docs


def fake_build(docs):
    (docs / JD / 'A.html').write_text('new', encoding='utf-8')
    (docs / JD / 'New.html').write_text('new', encoding='utf-8')
    (docs / JD / 'Gone.html').unlink()
    (docs / 'build-map.json').write_text('{"x":1}', encoding='utf-8')


def test_built_javadocs_are_staged_and_committed_but_other_build_output_is_not(docs_jd):
    fake_build(docs_jd)
    view = RecordingView()

    code, paths = push.stage_built_javadocs(view, docs_jd, set())

    assert code == 0
    assert sorted(paths) == [JD + 'A.html', JD + 'Gone.html', JD + 'New.html']
    assert sorted(git(docs_jd, 'diff', '--cached', '--name-only').splitlines()) == sorted(paths)
    assert any('Staged 3 regenerated javadoc files' in s for s in view.said)
    assert git(docs_jd, 'diff', '--name-only') == 'build-map.json'
    push.commit_and_push(view, docs_jd, 'm')
    assert sorted(git(docs_jd, 'show', '--name-only', '--format=', 'HEAD').splitlines()) == sorted(paths)
    assert git(docs_jd, 'diff', '--name-only') == 'build-map.json'


def test_tracked_javadocs_under_the_ignored_javadocs_dir_are_still_staged(docs_jd):
    (docs_jd / 'static' / '.gitignore').write_text('/javadocs/\n', encoding='utf-8')
    git(docs_jd, 'add', 'static/.gitignore')
    git(docs_jd, 'commit', '-q', '-m', 'ignore javadocs')
    fake_build(docs_jd)

    code, paths = push.stage_built_javadocs(RecordingView(), docs_jd, set())

    assert code == 0
    assert sorted(paths) == [JD + 'A.html', JD + 'Gone.html']   # New.html is untracked and ignored: left alone
    assert sorted(git(docs_jd, 'diff', '--cached', '--name-only').splitlines()) == sorted(paths)


def test_nothing_built_stages_nothing(docs_jd):
    assert push.stage_built_javadocs(RecordingView(), docs_jd, set()) == (0, [])
    assert git(docs_jd, 'diff', '--cached', '--name-only') == ''


def test_a_failed_run_unstages_new_javadoc_paths_but_not_operator_staged_ones(docs_jd, monkeypatch):
    (docs_jd / JD / 'B.html').write_text('reviewed', encoding='utf-8')
    git(docs_jd, 'add', JD + 'B.html')

    def failing_steps(args, view, stage, docs_dir, juneau_root, regenerated):
        (docs_dir / JD / 'B.html').write_text('rebuilt', encoding='utf-8')
        fake_build(docs_dir)
        regenerated.extend(push.stage_built_javadocs(view, docs_dir, {JD + 'B.html'})[1])
        assert JD + 'B.html' not in regenerated
        return 1
    monkeypatch.setattr(push, '_run_steps', failing_steps)

    assert push.push_steps(argparse.Namespace(), RecordingView(), stage, docs_jd, None) == 1

    assert git(docs_jd, 'diff', '--cached', '--name-only') == JD + 'B.html'


# ---------------------------------------------------------------------------------------
# The pull request flow (the default), --direct and --stage-only.
# ---------------------------------------------------------------------------------------
def pr_args(**kw):
    values = dict(no_stage=False, direct=False, no_pr=False, branch=None, stage_only=False, message='Fix the thing\n\nMore detail')
    values.update(kw)
    return argparse.Namespace(**values)


@pytest.fixture
def no_gh(monkeypatch):
    """gh is ready, and `gh pr create` is recorded instead of run."""
    calls = []
    monkeypatch.setattr(push, 'gh_problem', lambda continuing=False: None)
    real_run = subprocess.run

    def fake_run(cmd, *a, **kw):
        if cmd[:3] == ['gh', 'pr', 'create']:
            calls.append(list(cmd))
            return subprocess.CompletedProcess(cmd, 0, 'https://github.com/apache/juneau/pull/9\n', '')
        return real_run(cmd, *a, **kw)
    monkeypatch.setattr(push.subprocess, 'run', fake_run)
    return calls


def test_flow_is_pr_by_default():
    assert push.flow(pr_args()) == 'pr'
    assert push.flow(pr_args(direct=True)) == 'direct'
    assert push.flow(pr_args(stage_only=True)) == 'stage-only'


def test_the_pr_plan_has_branch_and_pr_rows_and_no_staging_rows():
    ids = [id for id, _ in push.push_plan(pr_args())]
    assert ids[-4:] == ['branch', 'commit', 'push', 'pr'] and 'stage' not in ids
    assert [id for id, _ in push.push_plan(pr_args(no_pr=True))][-3:] == ['branch', 'commit', 'push']


def test_the_stage_only_plan_is_just_the_build_and_the_staging_rows():
    ids = [id for id, _ in push.push_plan(pr_args(stage_only=True))]
    assert ids[0] == 'prechecks' and ids[-2:] == ['stage', 'url'] and 'commit' not in ids and push.AI_ROW not in ids


def test_next_branch_name_counts_exact_jb_digits_locally_and_on_origin(docs, tmp_path):
    assert push.next_branch_name(docs) == 'jb1'
    git(docs, 'branch', 'jb3')
    git(docs, 'branch', 'jb12-foo')
    git(docs, 'push', '-q', 'origin', 'HEAD:refs/heads/jb7')
    assert push.next_branch_name(docs) == 'jb8'


def test_pr_mode_problem_picks_the_next_branch_and_honors_branch_and_no_pr(docs, no_gh):
    args = pr_args()
    assert push.pr_mode_problem(docs, args) is None and args.pr_branch == 'jb1'
    named = pr_args(branch='my-docs')
    assert push.pr_mode_problem(docs, named) is None and named.pr_branch == 'my-docs'
    git(docs, 'branch', 'taken')
    status, reason, _ = push.pr_mode_problem(docs, pr_args(branch='taken'))
    assert status == 'fail' and 'already exists' in reason
    status, reason, _ = push.pr_mode_problem(docs, pr_args(branch='bad name'))
    assert status == 'fail' and 'not a valid branch name' in reason


def test_pr_mode_problem_refuses_without_gh_unless_no_pr(docs, monkeypatch):
    monkeypatch.setattr(push, 'gh_problem', lambda continuing=False: 'the GitHub CLI (`gh`) is not on PATH.')
    status, reason, _ = push.pr_mode_problem(docs, pr_args())
    assert status == 'fail' and 'cannot open a pull request' in reason
    assert push.pr_mode_problem(docs, pr_args(no_pr=True)) is None


def test_pr_mode_problem_refuses_unpushed_docs_commits(docs, no_gh):
    (docs / 'a.md').write_text('two\n', encoding='utf-8')
    git(docs, 'commit', '-q', '-am', 'local only')
    status, reason, _ = push.pr_mode_problem(docs, pr_args())
    assert status == 'fail' and 'upstream does not have' in reason


def test_the_pr_flow_branches_commits_pushes_the_branch_opens_the_pr_and_returns_to_docs(docs, tmp_path, no_gh):
    (docs / 'a.md').write_text('two\n', encoding='utf-8')
    git(docs, 'add', 'a.md')
    args = pr_args()
    assert push.pr_mode_problem(docs, args) is None
    docs_head = git(docs, 'rev-parse', 'HEAD')
    view = RecordingView()

    assert push.pr_commit_and_push(view, docs, args, []) == 0

    assert [id for id, _ in view.cmds] == ['branch', 'commit', 'push']
    assert ['git', 'checkout', '-b', 'jb1', '--no-track'] in [c for _, c in view.cmds]
    assert git(tmp_path / 'remote.git', 'rev-parse', 'jb1') == git(docs, 'rev-parse', 'jb1')
    assert git(tmp_path / 'remote.git', 'rev-parse', 'docs') == docs_head       # docs itself was never pushed
    assert git(docs, 'rev-parse', '--abbrev-ref', 'HEAD') == 'docs' and git(docs, 'rev-parse', 'HEAD') == docs_head
    assert no_gh == [['gh', 'pr', 'create', '--base', 'docs', '--head', 'jb1', '--title', 'Fix the thing',
                      '--body', 'More detail']]
    assert any('pull/9' in line for line in view.said)


def test_the_pr_branch_does_not_track_the_base(docs, no_gh):
    (docs / 'a.md').write_text('two\n', encoding='utf-8')
    git(docs, 'add', 'a.md')
    args = pr_args(no_pr=True)
    push.pr_mode_problem(docs, args)
    assert push.pr_commit_and_push(RecordingView(), docs, args, []) == 0
    assert subprocess.run(['git', 'config', '--get', 'branch.jb1.merge'], cwd=docs, capture_output=True).returncode != 0


def test_no_pr_pushes_the_branch_and_opens_nothing(docs, no_gh):
    (docs / 'a.md').write_text('two\n', encoding='utf-8')
    git(docs, 'add', 'a.md')
    args = pr_args(no_pr=True)
    push.pr_mode_problem(docs, args)
    view = RecordingView()
    assert push.pr_commit_and_push(view, docs, args, []) == 0
    assert no_gh == [] and any('no pull request opened' in line for line in view.said)
    assert git(docs, 'rev-parse', '--abbrev-ref', 'HEAD') == 'docs'


def test_nothing_staged_refuses_to_open_a_pr(docs, no_gh):
    args = pr_args()
    push.pr_mode_problem(docs, args)
    view = RecordingView()
    assert push.pr_commit_and_push(view, docs, args, []) == 1
    assert view.cmds == [] and git(docs, 'branch', '--list', 'jb1') == ''


def test_a_failed_pr_create_prints_the_recovery_and_returns_to_docs(docs, monkeypatch):
    (docs / 'a.md').write_text('two\n', encoding='utf-8')
    git(docs, 'add', 'a.md')
    monkeypatch.setattr(push, 'gh_problem', lambda continuing=False: None)
    real_run = subprocess.run
    monkeypatch.setattr(push.subprocess, 'run', lambda cmd, *a, **kw: subprocess.CompletedProcess(cmd, 1, '', 'boom')
                        if cmd[:3] == ['gh', 'pr', 'create'] else real_run(cmd, *a, **kw))
    args = pr_args()
    push.pr_mode_problem(docs, args)
    view = RecordingView()

    assert push.pr_commit_and_push(view, docs, args, []) == 1

    text = '\n'.join(view.said)
    assert 'gh pr create failed: boom' in text and 'gh pr create --base docs --head jb1' in text
    assert git(docs, 'rev-parse', '--abbrev-ref', 'HEAD') == 'docs'      # clean tree: back on docs


def test_a_failed_branch_push_keeps_the_commit_on_the_branch_and_says_how_to_finish(docs, monkeypatch):
    (docs / 'a.md').write_text('two\n', encoding='utf-8')
    git(docs, 'add', 'a.md')
    monkeypatch.setattr(push, 'gh_problem', lambda continuing=False: None)

    class FailingPush(RecordingView):
        def cmd(self, cmd, **kw):
            if kw['id'] == 'push':
                raise subprocess.CalledProcessError(1, cmd)
            super().cmd(cmd, **kw)
    args = pr_args()
    push.pr_mode_problem(docs, args)
    view = FailingPush()

    assert push.pr_commit_and_push(view, docs, args, []) == 1

    text = '\n'.join(view.said)
    assert 'git push origin jb1:jb1' in text and 'gh pr create' in text
    assert git(docs, 'log', '-1', '--format=%s', 'jb1') == 'Fix the thing'


def test_a_branch_taken_during_the_gates_is_renumbered_but_a_named_one_is_refused(docs):
    args = pr_args()
    args.pr_branch = 'jb1'
    git(docs, 'branch', 'jb1')
    push.ensure_free_branch(docs, args)
    assert args.pr_branch == 'jb2'
    named = pr_args(branch='jb1')
    named.pr_branch = 'jb1'
    with pytest.raises(RuntimeError):
        push.ensure_free_branch(docs, named)


def test_split_message_and_compare_url():
    assert push.split_message('Title\n\nBody text') == ('Title', 'Body text')
    assert push.split_message('Only a title') == ('Only a title', 'Only a title')
    assert push.compare_url('git@github.com:apache/juneau.git', 'jb4') == \
        'https://github.com/apache/juneau/compare/docs...jb4?expand=1'
    assert push.compare_url('/tmp/remote.git', 'jb4') == ''


def test_the_default_flow_never_stages_to_asf_staging(docs, monkeypatch):
    monkeypatch.setattr(push, 'pr_commit_and_push', lambda *a: 0)
    monkeypatch.setattr(push, 'regenerate_ai_artifacts', lambda *a: (0, []))
    built = []
    fake_stage = type('S', (), {'identity_problem': staticmethod(lambda d: None),
                                'BUILD_SCRIPT': Path('missing'),
                                'build_for_staging': staticmethod(lambda *a, **k: built.append(1)),
                                'publish_build': staticmethod(lambda *a, **k: pytest.fail('staged'))})
    monkeypatch.setattr(push, 'pr_mode_problem', lambda *a: None)
    args = pr_args(juneau_root=None, console=None, stage_message='m')
    assert push.push_steps(args, terminal_view.View(), fake_stage, docs, docs) == 0 and built == [1]


def test_stage_only_builds_and_stages_without_committing_or_pushing(docs, tmp_path, monkeypatch):
    calls = []
    fake_stage = type('S', (), {'identity_problem': staticmethod(lambda d: None),
                                'build_for_staging': staticmethod(lambda *a, **k: calls.append('build')),
                                'publish_build': staticmethod(lambda sargs, view, d: calls.append(
                                    ('publish', sargs.commit_message, sargs.no_push)) or 0)})
    head = git(docs, 'rev-parse', 'HEAD')
    args = pr_args(stage_only=True, juneau_root=None, console=None, stage_message='Stage it', no_push=False)

    assert push.push_steps(args, terminal_view.View(), fake_stage, docs, docs) == 0

    assert calls == ['build', ('publish', 'Stage it', False)]
    assert git(docs, 'rev-parse', 'HEAD') == head and git(docs, 'branch', '--list', 'jb*') == ''


def test_stage_only_still_refuses_unreviewed_changes(docs, tmp_path):
    (docs / 'a.md').write_text('two\n', encoding='utf-8')
    fake_stage = type('S', (), {'identity_problem': staticmethod(lambda d: None),
                                'build_for_staging': staticmethod(lambda *a, **k: pytest.fail('built'))})
    args = pr_args(stage_only=True, juneau_root=None, console=None, stage_message='m')
    assert push.push_steps(args, terminal_view.View(), fake_stage, docs, docs) == 1


def test_the_pr_dry_run_names_the_branch_and_pr_steps_and_no_staging(docs, capsys, no_gh):
    code = push.dry_run(pr_args(message='m'), terminal_view.View(), stage, docs)
    out = capsys.readouterr().out
    assert code == 0 and 'gh pr create --base docs' in out and '--stage-only' in out and 'force-push' not in out


def test_the_direct_dry_run_keeps_the_old_steps(docs, capsys):
    push.dry_run(pr_args(direct=True, message='m'), terminal_view.View(), stage, docs)
    out = capsys.readouterr().out
    assert 'force-push asf-staging' in out and 'gh pr create' not in out


def test_the_stage_only_dry_run_says_it_will_not_push_with_no_push(docs, capsys):
    push.dry_run(pr_args(stage_only=True, no_push=True), terminal_view.View(), stage, docs)
    out = capsys.readouterr().out
    assert 'force-push' not in out and 'without pushing' in out


def test_the_stage_only_dry_run_force_pushes_without_no_push(docs, capsys):
    push.dry_run(pr_args(stage_only=True, no_push=False), terminal_view.View(), stage, docs)
    assert 'force-push asf-staging' in capsys.readouterr().out


def test_the_stage_only_dry_run_exits_1_when_a_precheck_fails(docs, capsys, monkeypatch):
    monkeypatch.setattr(terminal_view.View, 'prechecks', lambda self, checks: False)
    code = push.dry_run(pr_args(stage_only=True), terminal_view.View(), stage, docs)
    assert code == 1


def test_the_recovery_commit_command_keeps_the_message_body():
    lines = push.recovery_lines('jb1', 'The title', 'The body', ['branch'], True)
    assert "  git commit -m 'The title' -m 'The body'" in lines
    lines = push.recovery_lines('jb1', 'The title', '', ['branch'], True)
    assert "  git commit -m 'The title'" in lines


def test_the_recovery_header_names_a_branch_only_when_one_was_created(monkeypatch):
    said = []
    view = type('V', (), {'say': lambda self, text, kind=None: said.append(text)})()
    monkeypatch.setattr(push, 'git_out', lambda *a, **k: (0, '', ''))
    push.say_recovery(view, '.', 'jb1', 't', 'b', [], True)
    assert 'The work is on branch' not in said[0] and any('No branch was created' in s for s in said)
    said.clear()
    push.say_recovery(view, '.', 'jb1', 't', 'b', ['branch'], True)
    assert 'The work is on branch jb1.' in said[0]


# ---------------------------------------------------------------------------------------
# Continuing an existing pull request from its jb<N> branch.
# ---------------------------------------------------------------------------------------
PR_URL = 'https://github.com/apache/juneau/pull/7'


@pytest.fixture
def on_jb3(docs):
    """docs checked out on a local jb3 branch that is not pushed (no upstream), with a change staged."""
    git(docs, 'checkout', '-q', '-b', 'jb3', '--no-track')
    (docs / 'a.md').write_text('two\n', encoding='utf-8')
    git(docs, 'add', 'a.md')
    return docs


def fake_gh_list(monkeypatch, prs=None, code=0, err=''):
    """gh is ready; `gh pr list` answers with prs (or fails); returns the recorded gh calls."""
    calls = []
    monkeypatch.setattr(push, 'gh_problem', lambda continuing=False: None)
    real_run = subprocess.run

    def fake_run(cmd, *a, **kw):
        if cmd[:3] == ['gh', 'pr', 'list']:
            calls.append(list(cmd))
            return subprocess.CompletedProcess(cmd, code, push.json.dumps(prs if prs is not None else []), err)
        return real_run(cmd, *a, **kw)
    monkeypatch.setattr(push.subprocess, 'run', fake_run)
    return calls


OPEN_PR = [{'number': 7, 'url': PR_URL}]


def test_a_jb_branch_with_an_open_pr_continues_it(on_jb3, monkeypatch):
    calls = fake_gh_list(monkeypatch, OPEN_PR)
    args = pr_args()
    assert push.start_refusal(on_jb3, args) is None
    assert args.pr_branch == 'jb3' and args.pr_continue == PR_URL
    assert calls == [['gh', 'pr', 'list', '--head', 'jb3', '--state', 'open', '--json', 'number,url']]
    assert push.pr_mode_problem(on_jb3, args) is None and len(calls) == 1   # the Prechecks do not ask gh again
    assert push.branch_problem(on_jb3, args) is None
    assert push.upstream_problem(on_jb3, args) is None


def test_docs_is_unchanged_and_never_asks_gh_about_prs(docs, monkeypatch, no_gh):
    calls = fake_gh_list(monkeypatch, OPEN_PR)
    args = pr_args()
    assert push.start_refusal(docs, args) is None
    assert push.pr_mode_problem(docs, args) is None and args.pr_branch == 'jb1'
    assert calls == [] and not push.continuing(args)
    assert push.branch_problem(docs, args) is None
    assert push.upstream_problem(docs, args) is None


def test_without_continuing_a_jb_branch_still_fails_the_branch_and_upstream_prechecks(on_jb3):
    assert push.branch_problem(on_jb3)[0] == 'fail'
    assert 'no upstream' in push.upstream_problem(on_jb3)[1]


def test_a_jb_branch_without_an_open_pr_is_refused(on_jb3, monkeypatch):
    fake_gh_list(monkeypatch, [])
    reason = push.start_refusal(on_jb3, pr_args())
    assert 'branch jb3 has no open pull request' in reason


def test_a_failing_gh_lookup_is_refused(on_jb3, monkeypatch):
    fake_gh_list(monkeypatch, code=1, err='no network')
    assert 'gh pr list --head jb3` failed: no network' in push.start_refusal(on_jb3, pr_args())


def test_missing_gh_is_refused_on_a_jb_branch(on_jb3, monkeypatch):
    monkeypatch.setattr(push, 'gh_problem', lambda continuing=False: 'the GitHub CLI (`gh`) is not on PATH.')
    assert 'cannot look up the pull request of jb3' in push.start_refusal(on_jb3, pr_args())


def test_branch_direct_and_stage_only_are_refused_when_on_a_jb_branch(on_jb3, monkeypatch):
    calls = fake_gh_list(monkeypatch, OPEN_PR)
    assert 'continues the pull request of jb3' in push.start_refusal(on_jb3, pr_args(branch='other'))
    assert 'run from docs' in push.start_refusal(on_jb3, pr_args(direct=True))
    assert 'run from docs' in push.start_refusal(on_jb3, pr_args(stage_only=True))
    assert calls == []


def test_other_branches_and_a_detached_head_are_refused(docs, monkeypatch):
    calls = fake_gh_list(monkeypatch, OPEN_PR)
    git(docs, 'checkout', '-q', '-b', 'jb3-foo')
    assert 'branch jb3-foo' in push.start_refusal(docs, pr_args())
    git(docs, 'checkout', '-q', '--detach')
    assert 'a detached HEAD' in push.start_refusal(docs, pr_args())
    assert calls == []


def test_the_continued_plan_names_the_existing_branch_and_pr_rows():
    plan = dict(push.push_plan(pr_args(pr_continue=PR_URL, pr_branch='jb3', no_pr=True)))
    assert plan['branch'] == 'Use existing branch' and plan['pr'] == 'Existing PR'
    assert 'Open PR' not in plan.values()
    assert dict(push.push_plan(pr_args()))['branch'] == 'Branch'


def test_a_continued_run_commits_on_the_branch_pushes_without_force_and_opens_no_pr(on_jb3, tmp_path, monkeypatch):
    fake_gh_list(monkeypatch, OPEN_PR)
    args = pr_args()
    assert push.start_refusal(on_jb3, args) is None
    created = []
    real_run = subprocess.run
    monkeypatch.setattr(push.subprocess, 'run',
                        lambda cmd, *a, **kw: created.append(cmd) or real_run(cmd, *a, **kw)
                        if cmd[:3] == ['gh', 'pr', 'create'] else real_run(cmd, *a, **kw))
    view = RecordingView()

    assert push.pr_commit_and_push(view, on_jb3, args, []) == 0

    ids = [i for i, _ in view.cmds]
    assert ids == ['commit', 'push'] and ('branch', 'already checked out; it has an open pull request') in view.skips
    assert ['git', 'push', 'origin', 'jb3:jb3'] in [c for _, c in view.cmds]
    assert not any('--force' in c or '-f' in c for _, c in view.cmds)
    assert created == []
    assert git(on_jb3, 'branch', '--show-current') == 'jb3'
    assert git(tmp_path / 'remote.git', 'log', '-1', '--format=%s', 'jb3') == 'Fix the thing'
    assert any(PR_URL in line for line in view.said)


def test_a_continued_run_with_nothing_staged_is_refused(on_jb3, monkeypatch):
    fake_gh_list(monkeypatch, OPEN_PR)
    git(on_jb3, 'restore', '--staged', 'a.md')
    git(on_jb3, 'checkout', '--', 'a.md')
    args = pr_args()
    push.start_refusal(on_jb3, args)
    view = RecordingView()
    assert push.pr_commit_and_push(view, on_jb3, args, []) == 1
    assert any('add to the pull request' in line for line in view.said)


def test_a_failed_push_of_a_continued_run_prints_only_the_push_and_stays_on_the_branch(on_jb3, monkeypatch):
    fake_gh_list(monkeypatch, OPEN_PR)
    args = pr_args()
    push.start_refusal(on_jb3, args)

    class FailingPush(RecordingView):
        def cmd(self, cmd, **kw):
            if kw['id'] == 'push':
                raise subprocess.CalledProcessError(1, cmd)
            super().cmd(cmd, **kw)

    view = FailingPush()
    assert push.pr_commit_and_push(view, on_jb3, args, []) == 1
    text = '\n'.join(view.said)
    assert 'git push origin jb3:jb3' in text and 'gh pr create' not in text and 'git checkout docs' not in text
    assert git(on_jb3, 'branch', '--show-current') == 'jb3'


def test_the_recovery_of_a_continued_run_has_no_pr_or_checkout_line():
    lines = push.recovery_lines('jb3', 'T', 'B', ['branch', 'commit'], False, existing=True)
    assert lines == ["Branch jb3 holds the work (committed).", "  git push origin jb3:jb3"]


def test_the_continued_dry_run_names_the_existing_branch_and_pr(on_jb3, capsys, monkeypatch):
    fake_gh_list(monkeypatch, OPEN_PR)
    args = pr_args(message='m')
    push.start_refusal(on_jb3, args)
    push.dry_run(args, terminal_view.View(), stage, on_jb3)
    out = capsys.readouterr().out
    assert 'Use existing branch jb3' in out and f'Existing PR: report {PR_URL}' in out
    assert 'git push origin jb3:jb3 (no force)' in out
    assert 'gh pr create' not in out and 'checkout -b' not in out


def test_the_behind_base_warning_counts_commits_the_branch_lacks(on_jb3, tmp_path):
    assert push.behind_base_warning(on_jb3) is None
    other = tmp_path / 'other'
    git(tmp_path, 'clone', '-q', str(tmp_path / 'remote.git'), str(other))
    git(other, 'config', 'user.email', 'x@example.com')
    git(other, 'config', 'user.name', 'X')
    (other / 'b.md').write_text('b\n', encoding='utf-8')
    git(other, 'add', 'b.md')
    git(other, 'commit', '-q', '-m', 'more')
    git(other, 'push', '-q', 'origin', 'docs')
    warning = push.behind_base_warning(on_jb3)
    assert '1 commit(s) behind origin/docs' in warning and 'still goes ahead' in warning


def test_open_pull_requests_rejects_json_that_is_not_a_list(monkeypatch):
    for printed in ('null', '{"url": "u"}', '"text"'):
        monkeypatch.setattr(push.subprocess, 'run', lambda *a, _p=printed, **k: SimpleNamespace(returncode=0, stdout=_p, stderr=''))
        with pytest.raises(RuntimeError, match='not a list'):
            push.open_pull_requests('.', 'jb1')


def test_gh_remedy_names_no_pr_only_when_it_helps(monkeypatch):
    monkeypatch.setattr(push.shutil, 'which', lambda name: None)
    assert '--no-pr' in push.gh_problem()
    continuing = push.gh_problem(continuing=True)
    assert '--no-pr' not in continuing
    assert f'switch to {push.BASE_BRANCH} and use --direct' in continuing


def test_main_refuses_a_bad_starting_branch_before_it_looks_for_the_juneau_checkout(monkeypatch, capsys):
    monkeypatch.setattr(push, 'find_juneau_root', lambda *a, **k: None)
    monkeypatch.setattr(push, 'start_refusal', lambda repo, args: 'branch topic is not docs.')
    monkeypatch.setattr(sys, 'argv', ['push.py', 'message'])
    with pytest.raises(SystemExit) as raised:
        push.main()
    assert raised.value.code == 2
    assert 'branch topic is not docs.' in capsys.readouterr().err
