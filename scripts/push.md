# push.py

Gates the docs, then opens a pull request against `docs` from a numbered `jb<N>` branch. `--direct` keeps the old flow (commit and push `docs`, then stage to `asf-staging`), and `--stage-only` stages the current `docs` build to `asf-staging` after a merge. Run from a `jb<N>` branch that has an open pull request, it adds your staged changes to that pull request instead of opening a new one.

## When to use

- You have staged your reviewed docs changes and want them checked and sent up as a pull request (`push juneau-docs`). Nothing is staged to `asf-staging` in this mode.
- A reviewer asked for changes on your open pull request: check out its `jb<N>` branch, stage the fix and run the script again. It commits onto that branch, pushes it (never forced) and prints the existing pull request's URL.
- After the pull request merges and `docs` is pulled, run `--stage-only` to preview the merged site on http://juneau.staged.apache.org.
- For a hot fix that should go straight to `docs` and `asf-staging` in one command, use `--direct`.
- To make staging live, run `release-docs.py` afterwards. This script never does.

## Usage

```bash
python3 scripts/push.py "Rewrote the REST client topic"
python3 scripts/push.py "Fix a typo" --no-pr --branch jb7
python3 scripts/push.py --stage-only
python3 scripts/push.py "Hot fix" --direct
python3 scripts/push.py "Try it" --dry-run
# on branch jb7 with an open pull request: commit and push onto it
git checkout jb7 && python3 scripts/push.py "Address review comments"
```

Run from the docs checkout. The commit message is prompted for when omitted (not with `--stage-only`). In the default flow the first line of the message is the pull request title and the rest is its body (the title again when there is no rest). When continuing an existing pull request the message is only the commit message; the pull request's title and body are left as they are.

## Options

| Option | Argument | Default | Meaning |
|---|---|---|---|
| `message` | text (optional positional) | prompted | Git commit message. An empty message aborts with exit 1. Not accepted with `--stage-only`. |
| `--direct` | none | off | Commit on `docs`, push it to its upstream, then stage to `asf-staging` (the old flow). No branch and no pull request. Cannot be combined with `--no-pr` or `--branch`. |
| `--no-pr` | none | off | Push the `jb<N>` branch but do not open the pull request; prints the GitHub compare URL. |
| `--branch` | name | numbered `jb<N>` | Name the pull request branch instead. Refused when continuing an existing pull request. It must be a valid name that does not exist locally or on `origin`. |
| `--stage-only` | none | off | Stage the current `docs` build to `asf-staging`: Prechecks, the staging build, then `release-docs-stage.py`'s fetch/copy/commit/push. Commits and pushes nothing on `docs`. This is the step after a merge. Takes no message and cannot be combined with `--direct`, `--no-pr`, `--branch` or `--no-stage`. |
| `--no-push` | none | off | With `--stage-only`: commit `asf-staging` locally but do not push it. |
| `--no-stage` | none | off | Build with `--skip-maven` (no Maven site, so no Juneau build). With `--direct` it also skips staging. |
| `--dry-run` | none | off | Print the steps and run the Prechecks. Nothing is built, committed or pushed. |
| `--stage-message` | text | `Deploy documentation staging` | Commit message for the `asf-staging` commit (`--direct` and `--stage-only`). |
| `--juneau-root` | directory | `$JUNEAU_ROOT`, then `../master`, then `../juneau` | Juneau source checkout, for the Maven site, the sibling-checkout checks and the `juneau-terminal` view. Required unless `--no-stage` is given without `--stage-only`. |
| `--console` | `full`, `board`, `none` | `board` | Console output when the Juneau checkout provides `juneau-terminal`; also `JUNEAU_TERMINAL_CONSOLE` (the flag wins). Passed on to `build-docs.py`. |
| `--mode` | `auto`, `raw`, `dash`, `split` | `auto` | Layout, shared with the other juneau-terminal scripts; also `JUNEAU_TERMINAL_MODE` (the flag wins). `split` re-runs this script as `--mode dash` in tmux panes (the board, the log tail and a toolbar), in the current tmux window or in a new session it attaches to; `raw` is plain output with no board and no log files; `dash` is the board view (`--console` sets how much it shows). `auto` is `split` on a terminal with tmux, else `dash`; a run already inside a juneau-terminal run, and `--dry-run`, never split. Needs the Juneau checkout's `juneau-terminal`; without it the run is plain. |
| `--keep` | `never`, `fail`, `always` | `fail` | Split mode: when the run's panes stay open after it ends (`fail` keeps them only after a non-zero exit); also `JUNEAU_TERMINAL_KEEP` (the flag wins). |

## What it does

1. **Prechecks** (`precheck_list`): git `user.email` is `jamesbognar@apache.org`; the branch is `docs`; no unstaged or untracked-and-not-ignored file (`unreviewed_problem`); the branch has an upstream and is not behind it. With a continued pull request (see step 4b) the branch check accepts that `jb<N>` branch, and the upstream check does not require it to have an upstream (it is pushed by explicit refspec) but still fails when it is behind the one it has. The pull request flow adds a **Pull request** check (`pr_mode_problem`): the GitHub CLI is installed and logged in (skipped with `--no-pr`), `docs` has no unpushed commits (the branch would carry them), and the branch name is free (`--branch`) or numbered.
2. **AI artifacts** (`regenerate_ai_artifacts`), once the Prechecks (including the unreviewed-changes refusal) pass: runs `check-ai-artifacts.py --juneau-root <checkout>`; when the generated `static/llms.txt` / `static/ai/` are stale, runs `generate-ai-artifacts.py`, prints the files it rewrote and stages exactly those paths. This is the one thing the script stages (besides the javadocs in step 3), and the test is provenance: only this run's own generator output, taken as the paths that were unstaged or untracked after the refusal guard found none. It refuses (nothing staged, exit 1) when the generator wrote anything outside `static/llms.txt` and `static/ai/`, when the artifacts are still stale afterwards, or when you had already staged one of those paths. When the run fails before the commit (or is interrupted), it unstages exactly the paths it staged (`git restore --staged`); the files stay on disk. With no Juneau checkout the row is skipped.
3. **Build and checks:** runs `build-docs.py --staging` (or `--skip-maven` with `--no-stage`). `build-docs.py` is the single list of checks: verify-docs, check-project-pages, check-entry-pages, check-doc-inventory, check-topic-links, check-ai-artifacts, check-code-fences, check-java-fences and check-guide-snippets, then the Docusaurus build. The sibling-checkout checks run whenever the Juneau checkout exists. The check-ai-artifacts step passes here because step 2 regenerated the artifacts. The build copies fresh javadocs into `static/javadocs/<version>/`; `stage_built_javadocs` then stages exactly the new, modified or deleted paths under `static/javadocs/` (same provenance as step 2: the refusal guard passed before the build, so every unstaged or untracked path afterwards is build output) and prints "Staged N regenerated javadoc file(s) for this commit." so the javadocs ship in the same commit rather than lagging a push behind. A path you had already staged is re-added but stays staged if the run fails; only paths this run newly staged are unstaged on failure. Any other tracked file the build rewrites (artifact maps, the javadoc index) only produces a warning and is not committed.
4. **Branch, commit, push, pull request** (default flow, `pr_commit_and_push`): refuses when nothing is staged. Otherwise it renumbers the branch if its name was taken during the gates (a `--branch` name that was taken is a refusal), runs `git checkout -b jb<N> --no-track` (`--no-track` so the branch never pushes to `docs`), commits the index exactly as found, runs `git push origin jb<N>:jb<N>`, then `gh pr create --base docs --head jb<N> --title <first line> --body <rest>`, prints the URL and runs `git checkout docs`. `jb<N>` is one past the highest branch named exactly `jb` plus digits, counting local branches and `origin` (github.com/apache/juneau); `jb12-foo` is ignored. `--no-pr` stops after the push and prints the compare URL. When a step after the branch exists fails, it prints where the work is and the exact commands that finish it by hand (and returns to `docs` once the tree is clean); it never deletes or resets anything. It does not stage to `asf-staging`.
4b. **Continue an existing pull request** (`continue_pr_problem`, `start_refusal`): when the branch is `jb<digits>` and `gh pr list --head <branch> --state open --json number,url` finds an open pull request, the script keeps the Prechecks, AI artifacts and gates, then skips branch creation (row "Use existing branch"), commits the index, runs `git push origin jb<N>:jb<N>` (no force) and reports the pull request URL (row "Existing PR"). It opens no pull request and stays on the branch. A branch behind `origin/docs` only prints a warning (`behind_base_warning`); merge or rebase `docs` into it by hand when needed. A failure after the commit prints the by-hand `git push` and nothing else. It refuses before changing anything, with exit 2, when: the branch has no open pull request; `gh` is missing, not logged in or fails; the branch is neither `docs` nor `jb<digits>` (or HEAD is detached); or `--branch`, `--direct` or `--stage-only` is given on a `jb<N>` branch (a continued pull request is the default flow only; those run from `docs`). `--no-pr` has no effect when continuing, because there is nothing to open. A failed `gh` lookup there advises switching to `docs` and using `--direct`, not `--no-pr`, which does not skip the lookup. The starting-branch refusal runs before the Juneau-checkout check, so it wins with exit 2.
5. **Commit and push, then stage** (`--direct`): commits the index on `docs` (the row is skipped when nothing is staged), runs `git push` to the upstream when there is a new commit or unpushed commits, then, unless `--no-stage`, `release-docs-stage.py`'s `publish_build` stages the build from step 3 (no second build): fetch `../asf-staging`, copy `build/`, commit, force-push `asf-staging`, open the URL. The staged commit is printed at the end.
6. **Stage after the merge** (`--stage-only`): runs the Prechecks (identity, branch, no unreviewed changes, upstream; no AI regeneration), the staging build and `publish_build`. Pull `docs` first so the build is of the merged state. Whatever the build rewrites stays unstaged, and nothing is committed or pushed on `docs`.

## Output and exit codes

Progress is the `juneau-terminal` live view (Prechecks, AI artifacts, the build rows, then Branch, Commit, Push and Open PR, or with `--direct` Commit, Push, Stage push and URL) or plain text when that is unavailable.

| Code | Meaning |
|---|---|
| 0 | The pull request was opened (or the branch pushed with `--no-pr`; or a `jb<N>` branch was pushed onto its existing pull request); or `--direct` pushed (and staged unless `--no-stage`); or `--stage-only` staged; or `--dry-run` finished with passing Prechecks. |
| 1 | A precheck, the build or a check failed, or a git step failed. Nothing is committed when a gate fails. |
| 2 | Refused before anything was changed: the starting branch is not `docs` or a `jb<N>` branch with an open pull request, or the combination is not allowed there (see 4b). |
| 130 | Cancelled with Ctrl-C. |

## Gotchas

- The Maven steps inside its `build-docs.py` run wait for the shared Maven lock (see `build-docs.md`), so starting this together with `push.py` in the Juneau checkout is safe: the second waits for the first's Maven span.
- Everything outward-facing happens here: it pushes a branch and opens a pull request, and `--direct` / `--stage-only` also force-push `asf-staging`. Run it only when you mean to.
- It refuses on any unstaged or untracked file. Stage what you have reviewed, or `git stash push -- <paths>` the rest.
- Without `--no-stage` the gate runs the full Maven build of the Juneau checkout (slow); `--no-stage` avoids it.
- Stage only after the pull request merges and `docs` is pulled; staging the pre-merge branch would publish unreviewed work.
- The checks run before the commit, so a failed check leaves your staged work untouched (the regenerated AI artifacts and javadocs this run staged are unstaged again).
- `release-docs.py` (production) is never called.

## See also

- `build-docs.py`, `release-docs-stage.py`, `release-docs.py`
- Juneau's `scripts/push.py`, which no longer touches juneau-docs; it prints a hint to run this script.
