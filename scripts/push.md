# push.py

Builds, tests, commits and pushes Juneau in one command. By default the commit goes on a new `jb<N>` branch and the script opens a pull request; `--direct` pushes to the upstream instead. Run on a `jb<N>` branch that already has an open pull request, it adds the commit to that branch and pull request instead.

## When to use

- You have staged your reviewed changes and want them verified, pushed on a new `jb<N>` branch and opened as a pull request.
- You have more reviewed changes for a pull request you already opened: check out its `jb<N>` branch, stage them and run it there. It commits onto that branch, pushes without force and prints the existing pull request; no new one is opened.
- A CI hot fix has to go straight to the tracked upstream: use `--direct`.
- You want only the build and test gates, with no commit or push: use `--test-only`.
- You changed only juneau-docs: use juneau-docs' own `scripts/push.py` (`push juneau-docs`).
- To run just the tests, use `test.py` directly instead.

## Usage

```bash
python3 scripts/push.py "Fixed bug in RestClient"
python3 scripts/push.py "Fix a test" --no-pr --branch jb7
git checkout jb7 && python3 scripts/push.py "Address review comments"   # continues the open PR of jb7
python3 scripts/push.py "CI hot fix" --direct
python3 scripts/push.py --test-only
python3 scripts/push.py "Fix a test" --warn-traces
python3 scripts/push.py "Quick fix" --skip-tests --dry-run
python3 scripts/push.py --test-only --jdk 28
```

The commit message is optional on the command line. It is prompted for when omitted, except with `--test-only`.

## Options

| Option | Argument | Default | Meaning |
|---|---|---|---|
| `message` | text (optional positional) | prompted | Git commit message. An empty or missing message aborts with exit 1 (`resolve_commit_message`). |
| `--test-only` | none | off | Run only the build and test gates. No identity check, commit or push. Cannot be combined with `--tracker-audit` or `--skip-tests`. |
| `--direct` | none | off | The old path: commit on the current branch and push it to its upstream, with no branch and no pull request. For CI hot fixes. Cannot be combined with `--no-pr` or `--branch`. |
| `--no-pr` | none | off | Push the `jb<N>` branch but skip `gh pr create`; prints the GitHub compare URL instead. `gh` is not needed. |
| `--branch` | `NAME` | `jb<N>` | Name the PR branch yourself. It must be a valid branch name and must not exist locally or on origin (else exit 2 before anything runs). Not allowed when continuing an existing pull request (exit 2). |
| `--skip-tests` | none | off | Skip the test step. The build then runs `mvn clean package install -DskipTests`. |
| `--dry-run` | none | off | Print the steps that would run and exit 0. In PR mode it shows the planned branch name, the push refspec and the PR title, and creates nothing. |
| `--tracker-audit`, `--todo-audit` | none | off | Opt-in gate for maintainers who keep an external work-tracker checkout: blocks the push if its audit flags a file. |
| `--js-tests` | none | auto | Force the headless-browser JS harness. Fails if Node or npm is missing. Mutually exclusive with `--no-js-tests`. |
| `--no-js-tests` | none | off | Never run the JS harness, even when JS, CSS or FTL files changed. |
| `--warn-traces` | none | off | Report stack traces in the test output as a warning instead of failing the Traces row. Allowlist errors still fail. |
| `--no-coverage` | none | off | Skip the last-known coverage line printed after a successful push. |
| `--jdk` | `N` or path | current `JAVA_HOME` | Run the Maven, javadoc and `test.py` steps on this JDK. A number resolves to `~/jdk/jdk-<N>`, else the single `~/jdk/*<N>*` entry (none or several: exit 2); anything else is a JDK home path. A macOS bundle resolves to its `Contents/Home`. The home must have `bin/java` (else exit 2). Sets `JAVA_HOME` and puts `<home>/bin` first on `PATH`; works with `--dry-run` and `--test-only`. The resolved home and first `java -version` line show in the session header. |
| `--mode` | `auto`, `raw`, `dash`, `split` | `auto` | Layout. `split` opens the board and a full-log tail in tmux panes (a new tmux session when run outside tmux on a terminal); `dash` is the board in this terminal; `raw` is plain output with no board or log files. `auto` picks `split` when tmux and a terminal (or a surrounding tmux) are there, else `dash`. Also `JUNEAU_TERMINAL_MODE`; the flag wins. See the juneau-terminal README, "Split mode". |
| `--keep` | `never`, `fail`, `always` | `always` | With `--mode split`, when the run's panes stay open after it ends: `always` (the push.py default) keeps them (board, log, toolbar) after success and failure, `fail` closes them on success and keeps them after a non-zero exit, `never` always closes them. A kept board pane ends with `Press Enter to close this window`; Enter (or the close button) closes all of the run's panes together. The prompt waits in the pane after push.py has exited, so the `exit=` line and exit status are unchanged, and the next run closes earlier kept panes. Outside tmux, or with no terminal, there is no prompt. Also `JUNEAU_TERMINAL_KEEP`; the flag wins. |
| `--console` | `full`, `board`, `none` | `board` | Maven output on the console. Also `JUNEAU_TERMINAL_CONSOLE`; the flag wins. |
| `--detail` | `summary`, `actionable`, `modules`, `all` | `actionable` | Console detail. Also `JUNEAU_TERMINAL_DETAIL`. |

## What it does

1. Parses and validates the arguments. A bad combination exits 2 (`parse_args`).
2. Prechecks, before any build work (`prechecks`): git `user.email` is the committer identity the script requires (`REQUIRED_GIT_EMAIL`), the tree has no unstaged or untracked-and-not-ignored changes, the branch is not behind its upstream, and every `.github/workflows/*.yml` / `*.yaml` parses as YAML (PyYAML; the refusal names `file:line:col`). Also a `packaging tools` check (`packaging_tools_check`): it fails when `uv`, `npm`, `ruby` or `twine` (`_juneau.PACKAGING_TOOLS`, the one list `test.py --full` also requires via `JUNEAU_TERMINAL_REQUIRE_PACKAGING_TOOLS=1`) is not on `PATH`, naming each missing tool with its install hint (`twine`: `uv tool install --native-tls twine`). Then a `uv cache` check (`uv_cache_check`): it primes uv's cache with Python 3.10 and pytest, which juneau-terminal's offline packaging tests (`uv venv --offline`, `uv pip install --offline pytest`) need. It tries the offline sequence first (fast when the cache is warm) and goes online only when that fails; it never fails the push, and warns when priming fails. It is skipped when `uv` is missing. Both checks are left out under `--skip-tests`, which runs no packaging tests. `--test-only` skips all prechecks, so it skips these too.
3. Optional gate, when asked: tracker audit (`run_tracker_audit_gate`).
4. Unless `--skip-tests`: `check-container-tags.py`, `check-bom-completeness.py`, `check-javadoc-html.py` (doclint `html` and `accessibility` over every main source tree, with `--java-home` set from `$JAVA_HOME` or `~/jdk/default`; any remaining diagnostic fails the push), then `test.py --full` (which builds, installs and runs the Java, Python and, when needed, browser tests, then fails on any stack trace they printed that [`trace-allowlist.txt`](trace-allowlist.txt) does not allow), then `push-timings.py`.
5. Commits whatever is already staged and publishes it (`commit_and_push`). It stages nothing itself. In the default PR mode this is four steps:
   1. **Branch**: `git checkout -b jb<N> --no-track`, which keeps the staged index and the working tree. `--no-track` matters: a branch that tracked `origin/master` would push straight to master.
   2. **Commit**: the index, exactly as before (same PTY handling).
   3. **Push branch**: `git push origin jb<N>:jb<N>`, an explicit refspec, never a bare push and never to master.
   4. **Open PR**: `gh pr create --base master --head jb<N> --title <first line of the message> --body <rest of the message, or the title again when there is no rest>`, with the title and body as separate argv items (no shell). The PR URL is printed, then `git checkout master` returns local master to its original commit with a clean tree.

   **Continuing an existing pull request.** On a branch named exactly `jb<digits>`, the script asks `gh pr list --head <branch> --state open --json number,url`. With an open pull request it runs the same four steps with two differences: the Branch step becomes `Use existing branch` (nothing is created, the branch stays checked out) and the last step becomes `Existing PR`, which prints the pull request's URL and runs no `gh pr create`. The commit goes onto the branch, the push is the same plain `git push origin jb<N>:jb<N>` (never forced) and the script stays on the branch afterwards. Nothing staged with unpushed commits on the branch pushes those commits. If the branch is behind `origin/master` (after a `git fetch origin master`), the run prints a warning and goes on; merge or rebase by hand when the pull request needs it. `--no-pr` has no effect there, because no pull request is opened either way.

   With `--direct` it is the old two steps: commit on the current branch, push to its upstream.

   **Branch numbering.** `N` is one past the highest `jb<digits>` among the local branches and the branches on origin (`git branch --list 'jb*'` and `git ls-remote --heads origin 'jb*'`), starting at 1. Names such as `jb12-foo` are ignored. If origin cannot be read the run refuses (exit 2) rather than guess. The name is re-checked just before the branch is created, because the gates take a long time: a taken `jb<N>` is renumbered, a taken `--branch` name is a refusal.

   **Before anything runs** (exit 2, nothing changed): PR mode must start from `master` or from a `jb<N>` branch with an open pull request (a branch with no open pull request, any other branch and a detached HEAD are refused); `gh` must be on `PATH` and logged in (`gh auth status`) unless `--no-pr` or `--direct` (on a `jb<N>` branch it is always needed, for the pull request lookup); `--branch` must be a free, valid name.
6. Prints a hint (`say_docs_hint`) when the sibling `juneau-docs` has staged changes or unpushed commits: run `push juneau-docs`. This script never commits, pushes or builds juneau-docs; that is juneau-docs' own `scripts/push.py`.
7. Unless `--no-coverage`, prints the repository's last-known coverage totals (`say_coverage`): the TOTAL row of `python3 scripts/coverage.py --by-module`, run read-only over the existing `target/**/jacoco.exec` files with a 120-second timeout. It runs no tests or build, so the numbers are as old as the last test run, and the line says how old: `📊 coverage: branch 78%, instruction 85% (data from 2026-12-27 09:14, 5 hours old; last-known, push does not re-run the suite)`. With no `jacoco.exec` data, no JaCoCo CLI jar in `~/.m2` (it never fetches one), a `coverage.py` failure or a timeout, it prints `coverage: no data (<reason>)` instead, naming the cause and the fix: `no jacoco.exec files under target/; run the Java tests first`, `JaCoCo CLI <ver> jar missing from ~/.m2; run: python3 scripts/coverage.py --by-module once to fetch it`, or `coverage.py failed: <short reason>` (exit code, no TOTAL row, timed out after 120s, or an exception). Under a console view (dashboard) the same text, less the leading emoji, is also the summary of a final `Coverage` row after Push, so the board shows it too; the row is only planned when the line will run (not with `--no-coverage`, `--test-only` or `--dry-run`). It never changes the exit code, and it does not run when the push failed or was refused, nor under `--test-only` or `--dry-run`.

## Output and exit codes

Progress is a board view. Full logs go under `~/.cache/juneau-terminal/`, and the session header prints the `tail -f` line for the log. Test timings are appended to `~/.cache/juneau-terminal/history/<repo>-<sha8>/test.jsonl`.

The commit and push steps run under a PTY with a 20-second watchdog. If git goes silent after a partial line, such as an ssh passphrase or pinentry prompt, that line appears on the board as a prompt. Type the answer as usual.

| Code | Meaning |
|---|---|
| 0 | Pushed (and the PR opened), nothing to push, `--dry-run` or `--test-only` passed. |
| 1 | A gate failed, the prechecks refused (including invalid workflow YAML or PyYAML missing), or no commit message was given. |
| 2 | Invalid argument combination, a `--jdk` value that names no single usable JDK, or PR mode refused to start (not on `master` or a `jb<N>` branch with an open pull request, `gh` missing or not logged in or the pull request lookup failing, `--branch` taken or invalid, origin unreadable). |
| 130 | Cancelled with Ctrl-C or, with run markers on, SIGTERM. |

## Gotchas

- **Failure recovery.** Once the branch exists, nothing is deleted or reset. If a later step fails (commit, push or `gh pr create`), the script leaves the branch and its commit in place, switches back to `master` only when the working tree is clean, and prints which branch holds the work and the exact commands that remain, for example `git push origin jb7:jb7` and the `gh pr create ...` line. Run them by hand, then `git checkout master`. A failure to switch back to `master` after the PR is opened is reported the same way.
- Continuing a pull request keeps you on its `jb<N>` branch; PR mode on `master` switches back to `master` when it is done.
- PR mode needs something staged. Nothing staged and nothing ahead is a no-op; nothing staged with unpushed commits on `master` is a refusal (use `--direct` to push them).
- The jdk-pass record is written for the pushed branch commit, before the switch back to `master`.
- Maven runs are serialized across pushes and agents: from the first gate until the build and install finish, it holds the shared Maven lock (`mvn_lock.py`, the same `mkdir` lock directory as `~/agents/skills/juneau-worktrees/juneau-mvn-lock.sh`, `/tmp/claude-501/juneau-mvn.lockdir` unless `JUNEAU_MVN_LOCKDIR` is set). When another build holds it, the board says who (pid and command) at once and about every minute, instead of looking hung. A push killed mid-build releases the lock; a lock left by a dead pid is broken by the next waiter. Children (such as `test.py`) see `JUNEAU_MVN_LOCK_HELD` and a `JUNEAU_MVN_WRAPPER` that names the lock script is dropped for them, so they do not wait on their parent. The lock is released before the commit and push. `--dry-run` takes no lock.
- It never stages for you. Anything unstaged or untracked-and-not-ignored makes the prechecks refuse, and the check repeats just before the commit.
- The workflow-YAML guard needs PyYAML whenever the repo has workflow files, and fails closed without it: `pip install pyyaml`, or run the script with `uv run --with pyyaml`. The check repeats just before the commit, and also for a push-only run.
- The commit takes the index exactly as it finds it, so stage the whole set you want pushed.
- JDK pass record: after a green gate, push.py (and a clean-tree `test.py --full` or `--test-only` run) appends the commit and the JDK's major version (`17`, `21`, `28-ea`) to `~/.cache/juneau-terminal/jdk-passes.json` through `jdk_passes.py`, keyed by full commit sha with `jdk`, `time` and `source` per entry; the release manager reads it for the vote email. `JUNEAU_JDK_PASSES` overrides the path. Writes are atomic and best effort; entries older than 90 days and all but the newest 300 commits are pruned.
- `--jdk` resolution lives in `jdk.py` (shared with `test.py --jdk`). The JDK is applied to push.py's own environment, so every child (Maven, `check-javadoc-html.py` via `$JAVA_HOME`, `test.py`) inherits it. `~/jdk/*<N>*` can match more than one entry (for example `jdk-28-ea` and `jdk-28-ea-dl` for `28`, when no `jdk-28` exists): pass a path, or make a `jdk-<N>` link, when it is ambiguous. A JDK outside `~/jdk` (such as one under `/Library/Java/JavaVirtualMachines`) needs a path.
- `JUNEAU_PUSH_NO_SOUND` silences the completion sound.
- `--test-only` here means "gates without a commit or push". `test.py --test-only` means "tests without the build".
- The upstream check does a `git fetch`, so it needs the network. A failed fetch fails closed.

## See also

- `test.py`, `push-timings.py`, `check-container-tags.py`, `check-bom-completeness.py`, `check-javadoc-html.py`
- Docs site: Developer Info, Script: push (`04.02.02.ScriptPush.md` in juneau-docs)
