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
"""
Gate, commit, push and stage the documentation: the juneau-docs counterpart of Juneau's push.py.

Full docs: push.md
"""

import argparse
import importlib.util
import json
import os
import re
import shlex
import shutil
import subprocess
import sys
import traceback
from pathlib import Path

import terminal_view
from juneau_root import find_juneau_root

_HELP_EPILOG = """
Push the documentation

By default this opens a pull request; it does not touch asf-staging.  Steps:
1. Runs the Prechecks: git identity, branch docs, no unreviewed (unstaged or untracked) files, not behind upstream,
   the GitHub CLI is ready, and docs has no unpushed commits
2. Regenerates stale AI artifacts (static/llms.txt, static/ai/) and stages exactly the files that run rewrote
3. Runs build-docs.py (the one list of checks, plus the Docusaurus build); --staging unless --no-stage
   Stages the javadoc pages that build rewrote (static/javadocs/) so they ride in the same commit
4. Creates branch jb<N> (one past the highest jb<digits> branch, locally or on origin), commits whatever is staged
   (it stages nothing else), pushes jb<N>, opens a pull request against docs and switches back to docs
Then, after the pull request merges and docs is pulled: python3 scripts/push.py --stage-only

Run from a jb<N> branch that has an open pull request, it continues that pull request instead: the same Prechecks
(the branch need not have an upstream), gates and commit, then a plain push of jb<N> (never forced) and the existing
pull request's URL. It opens no pull request and stays on the branch. It refuses (exit 2) on a jb<N> branch with no open
pull request or when gh fails, on any other branch, and with --branch, --direct or --stage-only. A branch behind origin/docs
only gets a warning.

--direct keeps the old flow: commit on docs, push docs to its upstream, then stage the build to asf-staging.

Usage:
    python3 scripts/push.py "Commit message" [--direct | --no-pr | --branch NAME] [--no-stage] [--dry-run]
                            [--juneau-root DIR] [--console full|board|none]
                            [--mode auto|raw|dash|split] [--keep never|fail|always]
    python3 scripts/push.py --stage-only [--stage-message TEXT] [--no-push]

Options:
    --direct         Commit on docs and push it to its upstream, then stage (the old flow); no branch, no pull request
    --no-pr          Push the jb<N> branch but do not open the pull request (prints the compare URL)
    --branch         Name the pull request branch instead of numbering jb<N>; it must not exist locally or on origin
    --stage-only     Stage the current docs build to asf-staging; commits and pushes nothing (the step after a merge)
    --no-stage       Gate with --skip-maven (no Maven site); with --direct also do not stage
    --dry-run        Print the steps and run the Prechecks; build, commit and push nothing
    --juneau-root    Juneau source checkout (default: $JUNEAU_ROOT, then sibling ../master, then ../juneau)
    --console        Console output when the Juneau checkout has juneau-terminal: full, board (default) or none
    --mode           Layout: auto (default), raw, dash or split (tmux panes); also $JUNEAU_TERMINAL_MODE
    --keep           Split mode: panes stay open never, fail (default) or always; also $JUNEAU_TERMINAL_KEEP
    --stage-message  Commit message for the asf-staging commit (default: "Deploy documentation staging")

Never promotes to production; that stays release-docs.py.
"""

REQUIRED_BRANCH = 'docs'
#: The branch the pull request flow starts from and opens its pull request against.
BASE_BRANCH = REQUIRED_BRANCH
#: The branch names the pull request flow numbers itself: exactly `jb` and digits (jb12-foo is somebody else's branch).
JB_BRANCH = re.compile(r'^jb(\d+)$')
AI_CHECK = 'check-ai-artifacts.py'
AI_GENERATE = 'generate-ai-artifacts.py'
AI_ROW = 'ai-artifacts'


def load_sibling(filename):
    """Import a hyphenated sibling script (release-docs-stage.py) as a module."""
    path = Path(__file__).parent / filename
    spec = importlib.util.spec_from_file_location(filename.replace('-', '_').removesuffix('.py'), path)
    module = importlib.util.module_from_spec(spec)
    sys.modules[spec.name] = module
    spec.loader.exec_module(module)
    return module


def git_out(repo, *args):
    """(exit code, stdout, stderr) of a git command in repo."""
    result = subprocess.run(['git', *args], cwd=repo, capture_output=True, text=True, check=False)
    return result.returncode, result.stdout, result.stderr


def staged_paths(repo):
    """Paths in the index that differ from HEAD."""
    code, out, err = git_out(repo, 'diff', '--cached', '--name-only')
    if code != 0:
        raise RuntimeError(err.strip() or 'git diff --cached failed')
    return [line for line in out.splitlines() if line]


def unreviewed_paths(repo):
    """Tracked files with unstaged changes plus untracked files that are not gitignored."""
    paths = []
    for args in (('diff', '--name-only'), ('ls-files', '--others', '--exclude-standard')):
        code, out, err = git_out(repo, *args)
        if code != 0:
            raise RuntimeError(err.strip() or f"git {args[0]} failed")
        paths += [line for line in out.splitlines() if line]
    return sorted(set(paths))


def current_branch(repo):
    """The checked-out branch name, or None on a detached HEAD."""
    code, out, _ = git_out(repo, 'symbolic-ref', '--short', '-q', 'HEAD')
    return out.strip() if code == 0 and out.strip() else None


def continuing(args):
    """True when this run continues the open pull request of the jb<N> branch it started on."""
    return bool(getattr(args, 'pr_continue', None))


def branch_problem(repo, args=None):
    """None on branch docs (or, when the run continues a pull request, on its jb<N> branch); otherwise
    (status, reason, hints)."""
    branch = current_branch(repo)
    if continuing(args) and branch == getattr(args, 'pr_branch', None):
        return None
    if branch != REQUIRED_BRANCH:
        return ('fail', f"on {branch or 'a detached HEAD'}, not {REQUIRED_BRANCH}",
                (f"git checkout {REQUIRED_BRANCH}",))
    return None


def unreviewed_problem(repo):
    """None when nothing is unstaged or untracked; otherwise (status, reason, hints) listing the paths."""
    try:
        paths = unreviewed_paths(repo)
    except RuntimeError as e:
        return ('fail', f"could not check the working tree: {e}", ())
    if not paths:
        return None
    hint = [*paths[:20], *([f"... and {len(paths) - 20} more"] if len(paths) > 20 else []),
            "Staging is how this script knows a path was reviewed: stage each one you have read, or set it aside",
            "(git stash push -- <paths>, then git stash pop after). Nothing was built, committed or pushed."]
    return ('fail', f"{len(paths)} unreviewed path{'s' if len(paths) != 1 else ''} (not staged)", tuple(hint))


def upstream_problem(repo, args=None):
    """None when docs has an upstream it is not behind; otherwise (status, reason, hints).  A continued jb<N> branch
    need not have an upstream (it is pushed by explicit refspec), but it must not be behind the one it has."""
    warning = terminal_view.branch_warning(repo)
    if warning is not None:
        return ('fail', warning, ("git pull --rebase", "Nothing was built, committed or pushed."))
    code, _, _ = git_out(repo, 'rev-parse', '--abbrev-ref', '--symbolic-full-name', '@{upstream}')
    if code != 0 and not continuing(args):
        return ('fail', f"{REQUIRED_BRANCH} has no upstream", (f"git push -u origin {REQUIRED_BRANCH}",))
    return None


def ahead_count(repo):
    """Commits on HEAD that the upstream does not have."""
    code, out, _ = git_out(repo, 'rev-list', '--count', '@{upstream}..HEAD')
    return int(out.strip()) if code == 0 and out.strip().isdigit() else 0


def flow(args):
    """Which flow the run takes: 'stage-only', 'direct' or (the default) 'pr'."""
    if getattr(args, 'stage_only', False):
        return 'stage-only'
    return 'direct' if getattr(args, 'direct', False) else 'pr'


def precheck_list(stage, docs_dir, args=None):
    """The Prechecks row's (name, fn) pairs, in order; the pull request flow adds its own check."""
    checks = [("Git identity (apache.org email)", lambda: stage.identity_problem(docs_dir)),
              ("Docs branch", lambda: branch_problem(docs_dir, args)),
              ("Unreviewed changes", lambda: unreviewed_problem(docs_dir)),
              ("Upstream", lambda: upstream_problem(docs_dir, args))]
    if args is not None and flow(args) == 'pr':
        checks.append(("Pull request", lambda: pr_mode_problem(docs_dir, args)))
    return checks


def push_plan(args):
    """The run's top-level rows, in order, as (id, label)."""
    kind = flow(args)
    if kind == 'stage-only':
        return [('prechecks', 'Prechecks'), *terminal_view.BUILD_ROWS, ('stage', 'Stage push'), ('url', 'URL')]
    plan = [('prechecks', 'Prechecks'), (AI_ROW, 'AI artifacts'), *terminal_view.BUILD_ROWS]
    if kind == 'pr' and continuing(args):
        return plan + [('branch', 'Use existing branch'), ('commit', 'Commit'), ('push', 'Push'), ('pr', 'Existing PR')]
    if kind == 'pr':
        plan += [('branch', 'Branch'), ('commit', 'Commit'), ('push', 'Push')]
        return plan if getattr(args, 'no_pr', False) else plan + [('pr', 'Open PR')]
    plan += [('commit', 'Commit'), ('push', 'Push')]
    if not args.no_stage:
        plan += [('stage', 'Stage push'), ('url', 'URL')]
    return plan


def _heads(repo, pattern):
    """(local branch names, origin branch names) matching the glob pattern; RuntimeError when git fails."""
    code, out, err = git_out(repo, 'branch', '--list', pattern, '--format=%(refname:short)')
    if code != 0:
        raise RuntimeError(f"git branch --list failed: {err.strip()}")
    local = [line.strip() for line in out.splitlines() if line.strip()]
    code, out, err = git_out(repo, 'ls-remote', '--heads', 'origin', pattern)
    if code != 0:
        raise RuntimeError(f"git ls-remote failed: {err.strip() or f'exit {code}'}")
    remote = []
    for line in out.splitlines():
        ref = line.split('\t')[-1].strip()
        remote.append(ref[len('refs/heads/'):] if ref.startswith('refs/heads/') else ref)
    return local, remote


def next_branch_name(repo):
    """`jb<N>` with N one past the highest `jb<digits>` branch, locally or on origin (1 when there is none)."""
    local, remote = _heads(repo, 'jb*')
    numbers = [int(m.group(1)) for m in (JB_BRANCH.match(name) for name in local + remote) if m]
    return f"jb{max(numbers, default=0) + 1}"


def branch_exists(repo, name):
    """True when a branch of that name exists locally or on origin."""
    local, remote = _heads(repo, name)
    return name in local or name in remote


def gh_problem(continuing=False):
    """Why `gh pr create` cannot run (not installed, or not logged in), or None when it can.  `continuing` is for a
    run on a jb<N> branch, where --no-pr does not skip the lookup and --direct is refused: only switching helps."""
    remedy = f"or switch to {BASE_BRANCH} and use --direct" if continuing else "or use --no-pr or --direct"
    if shutil.which('gh') is None:
        return f"the GitHub CLI (`gh`) is not on PATH. Install it (https://cli.github.com), {remedy}."
    result = subprocess.run(['gh', 'auth', 'status'], capture_output=True, text=True, check=False)
    if result.returncode != 0:
        return f"the GitHub CLI is not logged in (`gh auth status` failed). Run `gh auth login`, {remedy}."
    return None


def pr_mode_problem(repo, args):
    """None when the pull request flow can start; otherwise (status, reason, hints).  Sets args.pr_branch when fine.
    On a jb<N> branch with an open pull request it continues that pull request instead (sets args.pr_continue)."""
    current = current_branch(repo)
    if current and JB_BRANCH.match(current):
        message = continue_pr_problem(repo, args, current)
        return ('fail', message, ()) if message else None
    if not getattr(args, 'no_pr', False):
        problem = gh_problem()
        if problem:
            return ('fail', f"cannot open a pull request: {problem}", ())
    if ahead_count(repo):
        return ('fail', f"{REQUIRED_BRANCH} has commits the upstream does not have; the branch would carry them",
                ("Push them first, or use --direct to commit and push docs itself.",))
    try:
        name = getattr(args, 'branch', None)
        if name:
            code, _, _ = git_out(repo, 'check-ref-format', '--branch', name)
            if code != 0:
                return ('fail', f"--branch {name!r} is not a valid branch name", ())
            if branch_exists(repo, name):
                return ('fail', f"branch {name} already exists locally or on origin", ("Pick another --branch name.",))
            args.pr_branch = name
        else:
            args.pr_branch = next_branch_name(repo)
    except RuntimeError as e:
        return ('fail', str(e), ())
    return None


def open_pull_requests(repo, branch):
    """The open pull requests whose head is `branch`, as [{"number": n, "url": u}, ...]; RuntimeError when `gh` fails
    or prints something else (fails closed: an unknown pull request state is not guessed)."""
    result = subprocess.run(['gh', 'pr', 'list', '--head', branch, '--state', 'open', '--json', 'number,url'],
                            cwd=repo, capture_output=True, text=True, check=False)
    if result.returncode != 0:
        detail = (result.stderr or result.stdout or '').strip() or f"exit {result.returncode}"
        raise RuntimeError(f"`gh pr list --head {branch}` failed: {detail}")
    try:
        found = json.loads(result.stdout or '[]')
    except ValueError as e:
        raise RuntimeError(f"`gh pr list --head {branch}` printed something that is not JSON: {e}") from e
    if not isinstance(found, list):
        raise RuntimeError(f"`gh pr list --head {branch}` printed JSON that is not a list: {type(found).__name__}")
    return [pr for pr in found if isinstance(pr, dict) and pr.get('url')]


def continue_pr_problem(repo, args, current):
    """Why a run on the jb<N> branch `current` cannot continue its pull request (a message), or None.  Sets
    args.pr_branch and args.pr_continue (the pull request's URL) when it can."""
    if getattr(args, 'branch', None):
        return (f"--branch names a new branch, but this run continues the pull request of {current}. "
                f"Switch to {BASE_BRANCH} to open a new one.")
    if flow(args) != 'pr':
        return (f"{current} is a pull request branch: --direct and --stage-only run from {BASE_BRANCH}. "
                f"Switch to {BASE_BRANCH}.")
    if continuing(args):
        return None
    problem = gh_problem(continuing=True)
    if problem:
        return f"cannot look up the pull request of {current}: {problem}"
    try:
        found = open_pull_requests(repo, current)
    except RuntimeError as e:
        return str(e)
    if not found:
        return (f"branch {current} has no open pull request, so there is nothing to continue. Switch to {BASE_BRANCH} "
                "to open a new one.")
    args.pr_branch = current
    args.pr_continue = found[0]['url']
    return None


def start_refusal(repo, args):
    """Why this run cannot start from the branch it is on (a message), or None; run before anything is changed.  On
    docs the Prechecks decide; on a jb<N> branch it is the open pull request; anywhere else it is refused."""
    current = current_branch(repo)
    if current == REQUIRED_BRANCH:
        return None
    if current and JB_BRANCH.match(current):
        return continue_pr_problem(repo, args, current)
    where = f"branch {current}" if current else "a detached HEAD"
    return (f"this starts from {BASE_BRANCH}, or from a jb<N> branch with an open pull request, but this is {where}. "
            f"Switch to {BASE_BRANCH}.")


def behind_base_warning(repo):
    """A warning when origin/docs has commits the current branch lacks (a stale pull request branch), else None.  Best
    effort: a failed fetch or git call gives None."""
    if git_out(repo, 'fetch', '--quiet', 'origin', BASE_BRANCH)[0] != 0:
        return None
    code, out, _ = git_out(repo, 'rev-list', '--count', f"HEAD..origin/{BASE_BRANCH}")
    behind = out.strip()
    if code != 0 or not behind.isdigit() or int(behind) == 0:
        return None
    return (f"this branch is {behind} commit(s) behind origin/{BASE_BRANCH}. The push still goes ahead; "
            f"merge or rebase {BASE_BRANCH} into it by hand when the pull request needs it.")


def ensure_free_branch(repo, args):
    """Just before the branch is created (the gates take a long time): an automatically numbered name that was taken
    meanwhile is renumbered; a --branch name that was taken is a RuntimeError.  A continued branch is meant to exist."""
    if continuing(args) or not branch_exists(repo, args.pr_branch):
        return
    if getattr(args, 'branch', None):
        raise RuntimeError(f"branch {args.pr_branch} now exists locally or on origin. Nothing was changed.")
    args.pr_branch = next_branch_name(repo)


def split_message(message):
    """(PR title, PR body): the first line of the commit message, and the rest -- or the title again when no rest."""
    lines = message.strip().splitlines()
    title = lines[0].strip() if lines else ''
    body = '\n'.join(lines[1:]).strip()
    return title, body or title


def push_branch_command(branch):
    """The explicit-refspec push of the PR branch (never a bare push, never docs)."""
    return ['git', 'push', 'origin', f"{branch}:{branch}"]


def pr_create_command(branch, title, body):
    """`gh pr create` argv; title and body are separate items (no shell involved)."""
    return ['gh', 'pr', 'create', '--base', BASE_BRANCH, '--head', branch, '--title', title, '--body', body]


def compare_url(remote_url, branch):
    """The GitHub compare URL for the branch, from origin's URL; "" when it is not a GitHub URL."""
    m = re.match(r"^(?:git@github\.com:|https://github\.com/|ssh://git@github\.com/)(.+?)(?:\.git)?/?$", remote_url.strip())
    return f"https://github.com/{m.group(1)}/compare/{BASE_BRANCH}...{branch}?expand=1" if m else ''


def recovery_lines(branch, title, body, progress, no_pr, existing=False):
    """The by-hand finish after a failure: which branch holds the work and the exact commands that remain.  With
    `existing` (a continued pull request) there is no pull request to open and nothing to switch back from."""
    if 'branch' not in progress:
        return ["No branch was created and nothing was committed; the staged work is untouched."]
    lines = []
    if 'commit' not in progress:
        lines += [f"Branch {branch} exists and holds your staged (uncommitted) work.",
                  f"  git commit -m {shlex.quote(title)}" + (f" -m {shlex.quote(body)}" if body else '')]
    else:
        lines.append(f"Branch {branch} holds the work (committed).")
    if 'push' not in progress:
        lines.append(f"  {shlex.join(push_branch_command(branch))}")
    if not no_pr and not existing:
        lines.append(f"  {shlex.join(pr_create_command(branch, title, body))}")
    if not existing:
        lines.append(f"  git checkout {BASE_BRANCH}")
    return lines


def say_recovery(view, repo, branch, title, body, progress, no_pr, existing=False):
    """Print where the work is and how to finish; back to docs only when the working tree is clean (never deletes
    or resets anything)."""
    if 'commit' in progress and not existing:
        code, status, _ = git_out(repo, 'status', '--porcelain')
        _, current, _ = git_out(repo, 'symbolic-ref', '--short', '-q', 'HEAD')
        if code == 0 and not status.strip() and current.strip() == branch:
            if git_out(repo, 'checkout', BASE_BRANCH)[0] == 0:
                progress = [*progress, 'back']
    header = f"The work is on branch {branch}." if 'branch' in progress else "Nothing was published."
    view.say(f"\n⚠ {header} To finish by hand:", 'warn')
    lines = recovery_lines(branch, title, body, progress, no_pr, existing)
    if 'back' in progress:
        lines = [line for line in lines if line != f"  git checkout {BASE_BRANCH}"]
        lines.append(f"(local {BASE_BRANCH} is already back at its original commit)")
    for line in lines:
        view.say(f"   {line}", 'warn')


def fail(view, message, *hints):
    """Report a failure and return the failing exit code."""
    view.say(f"❌ {message}", 'error')
    for hint in hints:
        view.say(f"   {hint}", 'error')
    return 1


def commit_and_push(view, docs_dir, message):
    """Commit the index as found (if anything is staged) and push to the upstream; returns the exit code."""
    try:
        staged = staged_paths(docs_dir)
    except RuntimeError as e:
        return fail(view, f"Could not read the index: {e}")
    ahead = ahead_count(docs_dir)
    if staged:
        view.cmd(['git', 'commit', '-q', '-m', message], cwd=docs_dir, id='commit', label='Commit',
                 title=f"Committing {len(staged)} staged path{'s' if len(staged) != 1 else ''}", tool='generic')
        ahead += 1
    else:
        view.skip('commit', 'Commit', "commit", "nothing staged")
    if ahead:
        with view.paused():   # a credential or passphrase prompt shows on a cleared screen
            view.cmd(['git', 'push'], cwd=docs_dir, id='push', label='Push', title=f"Pushing {REQUIRED_BRANCH}",
                     tool='generic', tty=True)
    else:
        view.skip('push', 'Push', "push", "nothing to push")
    return 0


def pr_commit_and_push(view, docs_dir, args, regenerated):
    """
    The pull request flow's last steps: create the branch, commit the index, push the branch, open the pull request
    and switch back to docs; returns the exit code.  Every failure past the branch's creation prints where the work
    is and the commands that finish it by hand.
    """
    try:
        staged = staged_paths(docs_dir)
    except RuntimeError as e:
        return fail(view, f"Could not read the index: {e}")
    existing = continuing(args)
    if not staged:
        view.skip('branch', 'Use existing branch' if existing else 'Branch', "branch", "nothing staged")
        return fail(view, "Nothing is staged, so there is nothing to " +
                    ("add to the pull request." if existing else "open a pull request for."),
                    "Stage the changes you have reviewed, or use --stage-only to stage the current build.")
    try:
        ensure_free_branch(docs_dir, args)
    except RuntimeError as e:
        return fail(view, str(e))
    branch = args.pr_branch
    title, body = split_message(args.message)
    no_pr = getattr(args, 'no_pr', False)
    progress = []
    try:
        if existing:
            view.skip('branch', 'Use existing branch', f"Branch {branch}", "already checked out; it has an open pull request")
        else:
            view.cmd(['git', 'checkout', '-b', branch, '--no-track'], cwd=docs_dir, id='branch', label='Branch',
                     title=f"Branch {branch}", tool='generic')
        progress.append('branch')
        regenerated.clear()   # the work now lives on the branch: a later failure must not unstage it
        view.cmd(['git', 'commit', '-q', '-m', args.message], cwd=docs_dir, id='commit', label='Commit',
                 title=f"Committing {len(staged)} staged path{'s' if len(staged) != 1 else ''}", tool='generic')
        progress.append('commit')
        with view.paused():   # a credential or passphrase prompt shows on a cleared screen
            view.cmd(push_branch_command(branch), cwd=docs_dir, id='push', label='Push',
                     title=f"Pushing {branch}", tool='generic', tty=True)
        progress.append('push')
    except subprocess.CalledProcessError as e:
        view.say(f"❌ Command failed (exit code: {e.returncode}): {' '.join(map(str, e.cmd))}", 'error')
        say_recovery(view, docs_dir, branch, title, body, progress, no_pr, existing)
        return 1

    if existing:
        with view.stage('pr', 'Existing PR', "Existing pull request") as step:
            step.summary = args.pr_continue
        view.say(f"✅ Branch {branch} pushed; its pull request is updated: {args.pr_continue}")
        return 0
    if no_pr:
        _, remote_url, _ = git_out(docs_dir, 'remote', 'get-url', 'origin')
        url = compare_url(remote_url, branch)
        view.say(f"ℹ Branch {branch} pushed; no pull request opened (--no-pr)." + (f" Compare: {url}" if url else ''))
    else:
        url = None
        with view.stage('pr', 'Open PR', "Opening pull request") as step:
            result = subprocess.run(pr_create_command(branch, title, body), cwd=docs_dir, capture_output=True,
                                    text=True, check=False)
            if result.returncode == 0:
                lines = result.stdout.strip().splitlines()
                url = lines[-1].strip() if lines else ''
                step.summary = url
            else:
                detail = (result.stderr or result.stdout).strip()
        if url is None:
            view.say(f"❌ gh pr create failed: {detail}", 'error')
            say_recovery(view, docs_dir, branch, title, body, progress, no_pr)
            return 1
        view.say(f"✅ Pull request opened: {url}")
    back = git_out(docs_dir, 'checkout', BASE_BRANCH)
    if back[0] != 0:
        return fail(view, f"Could not switch back to {BASE_BRANCH}: {back[2].strip()}",
                    f"The work is on branch {branch}. Run: git checkout {BASE_BRANCH}")
    view.say(f"✅ Back on {BASE_BRANCH}. After the pull request merges and {BASE_BRANCH} is pulled, "
             "run: python3 scripts/push.py --stage-only")
    return 0


def ai_artifact_path(path):
    """True for a path the AI-artifacts generator may write: static/llms.txt and anything under static/ai/."""
    return path == 'static/llms.txt' or path.startswith('static/ai/')


def regenerate_ai_artifacts(view, docs_dir, juneau_root):
    """
    Regenerate stale AI artifacts and stage exactly what that run wrote; returns (exit code, staged paths).

    This is the one thing this script stages, and the test is provenance: only files the generator itself wrote in this
    run, after the unreviewed-changes refusal has passed (so every unstaged or untracked path now is that output).  It
    refuses, staging nothing, when the generator wrote anything outside static/llms.txt and static/ai/, or when the
    operator had already staged one of those paths (unstaging on a failed run would drop their review).
    """
    check = docs_dir / 'scripts' / AI_CHECK
    generate = docs_dir / 'scripts' / AI_GENERATE
    if juneau_root is None or not check.exists() or not generate.exists():
        view.skip(AI_ROW, 'AI artifacts', "AI artifacts", "no Juneau checkout")
        return 0, []
    argv = ['--juneau-root', str(juneau_root)]

    def run(script):
        return subprocess.run([sys.executable, '-B', str(script), *argv], cwd=docs_dir, capture_output=True,
                              text=True, check=False)

    if run(check).returncode == 0:
        view.skip(AI_ROW, 'AI artifacts', "AI artifacts", "up to date")
        return 0, []
    try:
        already = [p for p in staged_paths(docs_dir) if ai_artifact_path(p)]
        before = set(unreviewed_paths(docs_dir))
    except RuntimeError as e:
        return fail(view, f"Could not read the git state: {e}"), []
    if already:
        return fail(view, "The AI artifacts are stale, but you have staged some of them already: " + ", ".join(already),
                    f"Regenerate them yourself (python3 scripts/{AI_GENERATE}) or unstage them, then run again."), []
    with view.stage(AI_ROW, 'AI artifacts', "Regenerating AI artifacts"):
        result = run(generate)
    if result.returncode != 0:
        return fail(view, f"scripts/{AI_GENERATE} failed (exit {result.returncode}). Nothing was committed or pushed.",
                    *(result.stdout + result.stderr).strip().splitlines()[-10:]), []
    try:
        written = sorted(set(unreviewed_paths(docs_dir)) - before)
    except RuntimeError as e:
        return fail(view, f"Could not read the git state: {e}"), []
    stray = [p for p in written if not ai_artifact_path(p)]
    if stray:
        return fail(view, f"scripts/{AI_GENERATE} wrote outside static/llms.txt and static/ai/; nothing was staged:",
                    *stray), []
    if run(check).returncode != 0:
        return fail(view, "The AI artifacts are still stale after regenerating them. Nothing was committed or pushed."), []
    if written:
        code, _, err = git_out(docs_dir, 'add', '--', *written)
        if code != 0:
            unstage_regenerated(docs_dir, written)
            return fail(view, f"git add failed: {err.strip()}"), []
        view.say(f"Regenerated {len(written)} AI artifact file{'s' if len(written) != 1 else ''} and staged "
                 f"{'it' if len(written) == 1 else 'them'} for this commit:")
        for path in written:
            view.say(f"   {path}")
    return 0, written


JAVADOC_PREFIX = 'static/javadocs/'


def stage_built_javadocs(view, docs_dir, staged_before):
    """
    Stage the javadoc output the build wrote (new, modified or deleted files under static/javadocs/); returns
    (exit code, paths newly staged by this run).

    Provenance is the same as for the AI artifacts: the unreviewed-changes refusal passed before the build, so every
    unstaged or untracked path now is build output.  A path the operator had staged before the run is re-added (it is
    generated) but not returned, so a failed run never unstages it.
    """
    try:
        built = [p for p in unreviewed_paths(docs_dir) if p.startswith(JAVADOC_PREFIX)]
    except RuntimeError as e:
        return fail(view, f"Could not read the git state: {e}"), []
    if not built:
        return 0, []
    # -f: static/.gitignore ignores javadocs/, and git add refuses a pathspec under an ignored directory even when the
    # file is tracked.  Every path here came from git diff or a non-ignored ls-files, so -f adds no ignored file.
    code, _, err = git_out(docs_dir, 'add', '-A', '-f', '--', *built)
    if code != 0:
        unstage_regenerated(docs_dir, [p for p in built if p not in staged_before])
        return fail(view, f"git add failed: {err.strip()}"), []
    view.say(f"Staged {len(built)} regenerated javadoc file{'s' if len(built) != 1 else ''} for this commit.")
    return 0, [p for p in built if p not in staged_before]


def unstage_regenerated(docs_dir, paths):
    """Unstage exactly the paths regenerate_ai_artifacts staged (a no-op once they are committed); the files stay on disk."""
    if paths:
        git_out(docs_dir, 'restore', '--staged', '--', *paths)


def push_steps(args, view, stage, docs_dir, juneau_root):
    """
    Prechecks, the AI-artifacts regeneration, the build gate, then either the pull request (default) or, with --direct,
    commit, push and (unless --no-stage) the staging deploy; --stage-only is just the staging deploy.  Returns the exit code.  A run that ends in failure (or an exception) unstages whatever it regenerated and staged.
    """
    regenerated = []
    if flow(args) == 'stage-only':
        return _stage_only_steps(args, view, stage, docs_dir, juneau_root)
    try:
        code = _run_steps(args, view, stage, docs_dir, juneau_root, regenerated)
    except BaseException:
        unstage_regenerated(docs_dir, regenerated)
        raise
    if code:
        unstage_regenerated(docs_dir, regenerated)
    return code


def _stage_only_steps(args, view, stage, docs_dir, juneau_root):
    """Stage the current docs build to asf-staging: Prechecks, the staging build, the asf-staging push.  Commits and
    pushes nothing on docs, and leaves whatever the build rewrote unstaged."""
    view.banner("Prechecks")
    if not view.prechecks(precheck_list(stage, docs_dir)):
        return 1
    view.banner("Building and checking the documentation")
    code = stage.build_for_staging(view, docs_dir, juneau_root, juneau_root_given=args.juneau_root is not None,
                                   console=args.console)
    if code is not None:
        return code
    stage_args = argparse.Namespace(no_push=getattr(args, 'no_push', False), commit_message=args.stage_message)
    return stage.publish_build(stage_args, view, docs_dir)


def _run_steps(args, view, stage, docs_dir, juneau_root, regenerated):
    """The steps of push_steps; appends to `regenerated` the paths it staged."""
    view.banner("Prechecks")
    if not view.prechecks(precheck_list(stage, docs_dir, args)):
        return 1
    if continuing(args):
        behind = behind_base_warning(docs_dir)
        if behind:
            view.say(f"⚠ Warning: {behind}", 'warn')

    view.banner("AI artifacts")
    code, paths = regenerate_ai_artifacts(view, docs_dir, juneau_root)
    regenerated.extend(paths)
    if code:
        return code

    try:
        staged_before = set(staged_paths(docs_dir))
    except RuntimeError as e:
        return fail(view, f"Could not read the index: {e}")

    view.banner("Building and checking the documentation")
    if args.no_stage:
        if not (stage.BUILD_SCRIPT).exists():
            return fail(view, f"ERROR: {stage.BUILD_SCRIPT} not found")
        cmd = [sys.executable, str(stage.BUILD_SCRIPT), '--skip-maven']
        if args.juneau_root is not None:
            cmd += ['--juneau-root', str(juneau_root)]
        if args.console is not None:
            cmd += ['--console', args.console]
        with view.handoff() as extra:
            code = subprocess.run(cmd, cwd=docs_dir, env={**os.environ, **extra}).returncode
        if code != 0:
            return fail(view, "The documentation build or its checks failed. Nothing was committed or pushed.")
    else:
        code = stage.build_for_staging(view, docs_dir, juneau_root, juneau_root_given=args.juneau_root is not None,
                                       console=args.console)
        if code is not None:
            return code

    # The build copies fresh javadocs into static/javadocs/: stage them so they ride in this commit.  Any other tracked
    # file it rewrote (artifact maps, the javadoc index) is build output, not reviewed work: reported, never committed.
    code, paths = stage_built_javadocs(view, docs_dir, staged_before)
    regenerated.extend(paths)
    if code:
        return code
    try:
        built = unreviewed_paths(docs_dir)
    except RuntimeError:
        built = []
    if built:
        view.say(f"⚠ The build left {len(built)} changed path{'s' if len(built) != 1 else ''} in the tree "
                 f"(not committed): {', '.join(built[:5])}{', ...' if len(built) > 5 else ''}", 'warn')
    problem = upstream_problem(docs_dir, args)
    if problem is not None:
        return fail(view, f"After the build: {problem[1]}", *problem[2])

    if flow(args) == 'pr':
        return pr_commit_and_push(view, docs_dir, args, regenerated)

    code = commit_and_push(view, docs_dir, args.message)
    if code:
        return code

    if args.no_stage:
        view.say("✅ Pushed. Staging skipped (--no-stage).")
        return 0
    stage_args = argparse.Namespace(no_push=False, commit_message=args.stage_message)
    return stage.publish_build(stage_args, view, docs_dir)


def dry_run(args, view, stage, docs_dir):
    """Print the steps and run the Prechecks; returns the exit code."""
    kind = flow(args)
    print("Steps that would be executed:")
    if kind == 'stage-only':
        print(f"  1. Prechecks: identity {stage.REQUIRED_GIT_EMAIL}, branch {REQUIRED_BRANCH}, no unreviewed "
              "(unstaged/untracked) changes, not behind upstream")
        print("  2. python3 scripts/build-docs.py --staging (every docs check, then the Docusaurus build)")
        publish = ("commit it locally without pushing (--no-push)" if getattr(args, 'no_push', False)
                   else "commit, force-push asf-staging")
        print(f"  3. Stage that build: fetch ../asf-staging, copy build/, {publish} "
              "(nothing is committed or pushed on docs)")
        ok = view.prechecks(precheck_list(stage, docs_dir))
        print("\nDry run complete. Use without --dry-run to execute.")
        return 0 if ok else 1
    extra = ", the GitHub CLI is ready, docs has no unpushed commits" if kind == 'pr' else ''
    if continuing(args):
        extra = f", branch {args.pr_branch} has an open pull request"
    print(f"  1. Prechecks: identity {stage.REQUIRED_GIT_EMAIL}, branch {args.pr_branch if continuing(args) else REQUIRED_BRANCH}, no unreviewed "
          f"(unstaged/untracked) changes, not behind upstream{extra}")
    print(f"  2. python3 scripts/{AI_CHECK}; when stale, python3 scripts/{AI_GENERATE}, then stage only the "
          "files that run rewrote (static/llms.txt, static/ai/; refuses if it wrote anything else; unstaged again if "
          "the run fails before the commit)")
    print(f"  3. python3 scripts/build-docs.py {'--skip-maven' if args.no_stage else '--staging'} "
          "(every docs check, then the Docusaurus build)")
    print(f"  3b. Stage the javadoc output the build wrote under {JAVADOC_PREFIX} (unstaged again if the run fails "
          "before the commit; other build output is left unstaged)")
    if kind == 'pr' and continuing(args):
        branch = args.pr_branch
        print(f"  4. Use existing branch {branch} (it has an open pull request), then commit whatever is staged: "
              f"git commit -m \"{args.message}\" (stages nothing else)")
        print(f"  5. {shlex.join(push_branch_command(branch))} (no force)")
        print(f"  6. Existing PR: report {args.pr_continue}; no new pull request, stay on {branch}")
    elif kind == 'pr':
        branch = getattr(args, 'branch', None) or 'jb<N>'
        print(f"  4. git checkout -b {branch} --no-track, then commit whatever is staged: git commit -m "
              f"\"{args.message}\" (stages nothing else)")
        print(f"  5. git push origin {branch}:{branch}")
        if getattr(args, 'no_pr', False):
            print(f"  6. Open PR: skipped (--no-pr); then git checkout {BASE_BRANCH}")
        else:
            print(f"  6. gh pr create --base {BASE_BRANCH} --head {branch}, print the URL, then git checkout {BASE_BRANCH}")
        print("  asf-staging is not touched; after the merge run: python3 scripts/push.py --stage-only")
    else:
        print(f"  4. Commit whatever is staged: git commit -m \"{args.message}\" (stages nothing else)")
        print(f"  5. Push {REQUIRED_BRANCH} to its upstream")
        if args.no_stage:
            print("  6. Staging skipped (--no-stage)")
        else:
            print("  6. Stage the same build: fetch ../asf-staging, copy build/, commit, force-push asf-staging")
    ok = view.prechecks(precheck_list(stage, docs_dir, args))
    print("\nDry run complete. Use without --dry-run to execute.")
    return 0 if ok else 1


def resolve_message(message):
    """The commit message, prompted for when omitted; exits 1 when empty."""
    if message:
        return message
    try:
        message = input("Commit message: ").strip()
    except (EOFError, KeyboardInterrupt):
        message = ''
    if not message:
        print("❌ Aborted: a commit message is required.")
        sys.exit(1)
    return message


def main():
    parser = argparse.ArgumentParser(
        description="Gate, commit, push and stage the Juneau documentation",
        formatter_class=argparse.RawDescriptionHelpFormatter,
        epilog=_HELP_EPILOG
    )
    parser.add_argument('message', nargs='?', help='Git commit message; prompted for if omitted')
    parser.add_argument('--direct', action='store_true',
                        help='Commit on docs, push it and stage (the old flow); no branch, no pull request')
    parser.add_argument('--no-pr', action='store_true',
                        help='Push the jb<N> branch but do not open the pull request (prints the compare URL)')
    parser.add_argument('--branch', default=None,
                        help='Name the pull request branch instead of numbering jb<N>')
    parser.add_argument('--stage-only', action='store_true',
                        help='Stage the current docs build to asf-staging; commit and push nothing (after a merge)')
    parser.add_argument('--no-push', action='store_true',
                        help='With --stage-only: commit asf-staging locally but do not push it')
    parser.add_argument('--no-stage', action='store_true',
                        help='Build with --skip-maven (no Maven site); with --direct also do not stage')
    parser.add_argument('--dry-run', action='store_true',
                        help='Print the steps and run the Prechecks; build, commit and push nothing')
    parser.add_argument('--stage-message', default='Deploy documentation staging',
                        help='Commit message for the asf-staging commit (default: "Deploy documentation staging")')
    parser.add_argument('--juneau-root', type=Path, default=None,
                        help='Juneau source checkout (default: $JUNEAU_ROOT, then sibling ../master, then ../juneau)')
    terminal_view.add_console_argument(parser)
    args = parser.parse_args()
    if args.direct and (args.no_pr or args.branch):
        parser.error("--direct cannot be combined with --no-pr or --branch")
    if args.stage_only and (args.direct or args.no_pr or args.branch or args.no_stage or args.message):
        parser.error("--stage-only takes no message and cannot be combined with --direct, --no-pr, --branch or --no-stage")
    if args.no_push and not args.stage_only:
        parser.error("--no-push only applies with --stage-only")

    stage = load_sibling('release-docs-stage.py')
    docs_dir = Path(__file__).parent.absolute().parent
    juneau_root = find_juneau_root(docs_dir, args.juneau_root, allow_missing=True, validate=False)
    args.pr_branch = None
    args.pr_continue = None
    refusal = start_refusal(docs_dir, args)
    if refusal:
        print(f"❌ ERROR: {refusal} Nothing was changed.", file=sys.stderr)
        sys.exit(2)
    needs_site = args.stage_only or not args.no_stage
    if needs_site and (juneau_root is None or not Path(juneau_root).is_dir()):
        print("❌ A staged push needs the Juneau checkout for the Maven site and javadocs; "
              "pass --juneau-root or use --no-stage (not with --stage-only).")
        sys.exit(1)
    view = terminal_view.open_view(juneau_root, args.console, plain=args.dry_run, args=args, title='push juneau-docs')

    if args.dry_run:
        args.message = args.message or '<message>'
        sys.exit(dry_run(args, view, stage, docs_dir))
    args.message = args.stage_message if args.stage_only else resolve_message(args.message)

    if view.live:
        header = ["Juneau Docs", args.pr_branch if continuing(args) else REQUIRED_BRANCH]
        if args.stage_only:
            header.append("--stage-only")
        elif args.direct and args.no_stage:
            header.append("--no-stage: not staged")
        label = "Stage Message" if args.stage_only else "Commit Message"
        code = view.session("Push", lambda: push_steps(args, view, stage, docs_dir, juneau_root),
                            header=header, lines=[f"{label}: {args.message}", f"Docs: {docs_dir}"],
                            plan=push_plan(args), repo=docs_dir, mode='push')
    else:
        print("=" * 79)
        print("Push Documentation")
        print("=" * 79)
        try:
            code = push_steps(args, view, stage, docs_dir, juneau_root)
        except subprocess.CalledProcessError as e:
            print(f"\n❌ Command failed (exit code: {e.returncode}): {' '.join(map(str, e.cmd))}")
            code = 1
        except KeyboardInterrupt:
            print("\n\n⚠️  Process interrupted by user")
            code = 130
        except Exception as e:
            print(f"\n❌ ERROR: {e}")
            traceback.print_exc()
            code = 1

    stage.play_sound(success=code == 0)
    sys.exit(code)


if __name__ == '__main__':
    main()
