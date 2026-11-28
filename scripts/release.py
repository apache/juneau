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
"""Apache Juneau release, from a terminal: release candidate, vote, promote.  Full docs: release.md"""
import argparse
import json
import os
import sys
import time
import urllib.request
from dataclasses import dataclass
from pathlib import Path

REPO_DIR = Path(__file__).resolve().parent.parent
sys.path.insert(0, str(REPO_DIR / "scripts"))

import bootstrap  # noqa: E402
from jrm_release import board, details, emails, inventory, params  # noqa: E402
from jrm_release.ctx import Ctx  # noqa: E402
from jrm_release.runfile import RunFile, RunFileError, new_attempt_dir, stamp  # noqa: E402

TITLE = "Release"
FINISHED = ("released",)
TOOLKIT_CACHE = REPO_DIR / "target" / "juneau-terminal"
SCRIPT = Path(__file__).resolve()   # what split mode re-runs in the panes


def default_home():
    return Path(os.environ.get("JUNEAU_RELEASE_HOME") or Path.home() / ".juneau-release-manager")


def build_parser():
    p = argparse.ArgumentParser(prog="release.py", description="Apache Juneau release, from a terminal: release candidate, vote, promote.")
    g = p.add_mutually_exclusive_group()
    g.add_argument("--resume", action="store_true", help="continue the active run after its last finished step")
    g.add_argument("--start-step", choices=inventory.NAMES, metavar="NAME",
                   help="start (or restart) at this step; one of: " + ", ".join(inventory.NAMES))
    p.add_argument("--skip-step", action="append", default=[], metavar="NAME",
                   help="skip a step; only: " + ", ".join(inventory.SKIPPABLE))
    p.add_argument("--list-steps", action="store_true", help="print the steps by phase, with finished ones marked")
    p.add_argument("--version", help="x.y.z: with --list-steps, which run's marks to show; on a new release or --check, "
                                      "selects <home>/params/<version>.yml and must match the file")
    p.add_argument("--revert", action="store_true", help="undo the current release candidate")
    p.add_argument("--params", type=Path, metavar="FILE",
                   help="the YAML parameter file a new release (or --check) reads (default: "
                        "<home>/params/<version>.yml when --version is given)")
    p.add_argument("--check", action="store_true",
                   help="check every precondition of a new release (tools, params, secrets, repo, release notes, "
                        "remote state), print one table and exit 0 (all pass), 2 (a check failed) or 1 (a check "
                        "could not run); changes nothing")
    p.add_argument("--init-params", action="store_true",
                   help="write a commented params template to <home>/params/<version>.yml (or --params FILE) and exit; "
                        "needs --version")
    p.add_argument("--dry-run", action="store_true", help="run read-only commands; print every mutation")
    p.add_argument("--console", choices=("full", "board", "none"))
    # mode.add_argument's pair, spelled out here because the parser is built before the toolkit is loaded.
    p.add_argument("--mode", choices=("auto", "raw", "dash", "split"),
                   help="Layout: auto (default), raw, dash or split. See --console for how much dash shows "
                        "(also JUNEAU_TERMINAL_MODE; the flag wins).")
    p.add_argument("--keep", choices=("never", "fail", "always"),
                   help="Split mode: when the run's panes stay open after it ends: never, fail (only after a non-zero "
                        "exit) or always (default here, so a pause stays readable until the next run; also "
                        "JUNEAU_TERMINAL_KEEP; the flag wins).")
    p.add_argument("--home", type=Path, default=None, help="state directory (default: $JUNEAU_RELEASE_HOME)")
    p.add_argument("--attempt-dir", type=Path, help=argparse.SUPPRESS)
    return p


def parse(argv):
    p = build_parser()
    args = p.parse_args(argv)
    bad = [s for s in args.skip_step if s not in inventory.SKIPPABLE]
    if bad:
        p.error(f"--skip-step {bad[0]} is not skippable; skippable steps: {', '.join(inventory.SKIPPABLE)}")
    if args.revert and (args.resume or args.start_step or args.skip_step):
        p.error("--revert cannot be combined with --resume, --start-step or --skip-step")
    if args.version and not inventory.parse_version(args.version):
        p.error(f"--version {args.version} must look like x.y.z")
    if args.init_params:
        if not args.version:
            p.error("--init-params needs --version")
        if args.resume or args.revert or args.start_step or args.list_steps or args.dry_run:
            p.error("--init-params cannot be combined with --resume, --revert, --start-step, --list-steps or --dry-run")
    if args.params and (args.resume or args.revert or args.start_step or args.list_steps):
        p.error("--params cannot be combined with --resume, --revert, --start-step or --list-steps")
    if args.check and (args.resume or args.revert or args.start_step or args.init_params or args.dry_run
                       or args.list_steps or args.skip_step):
        p.error("--check cannot be combined with --resume, --revert, --start-step, --init-params, --dry-run, "
                "--list-steps or --skip-step")
    args.home = args.home or default_home()
    return args


def list_steps(data, out=print):
    last = data.get("last")
    done = set()
    if last in inventory.NAMES:
        done = set(inventory.NAMES[:inventory.NAMES.index(last) + 1])
    if data.get("phase") == "released":
        done = set(inventory.NAMES)
    for phase, title in inventory.PHASES:
        out(title)
        for s in (s for s in inventory.STEPS if s.phase == phase):
            mark = "✔" if s.name in done else " "
            skip = "  (skippable)" if s.skippable else ""
            out(f"  {mark} {s.num:>2}. {s.name:<24} {s.title}{skip}")


def find_run(home, version=None, active_only=False):
    """(run.json path, data) of the named version's run, else the newest run (the newest active one when
    active_only), else (None, {}).  A corrupt file raises RunFileError."""
    runs = home / "runs"
    if version:
        paths = [runs / version / "run.json"]  # NOSONAR python:S1192 - a file name reads more clearly inline
    else:
        paths = sorted(runs.glob("*/run.json"), key=lambda p: p.stat().st_mtime, reverse=True) if runs.is_dir() else []
    for path in paths:
        if not path.exists():
            continue
        data = RunFile(path).data
        if active_only and (not data.get("details") or data.get("phase") in FINISHED):
            continue
        return path, data
    return None, {}


def active_run_data(home, version=None):
    return find_run(home, version)[1]


def guard_start(name, data):
    """A refusal message for --start-step NAME against run data, or None.  The irreversible line is nexus-release."""
    idx, last = inventory.NAMES.index(name), data.get("last")
    released = inventory.NAMES.index("nexus-release")
    public = last in inventory.NAMES and inventory.NAMES.index(last) >= released
    if public and idx < released:
        return f"cannot start at {name}: nexus-release already ran (the release is public).  Continue from dist-promote."
    step = inventory.step(name)
    if step.phase == "promote" and not public and (data.get("vote") or {}).get("outcome") != "passed":
        return f"cannot start at {name}: the vote has not passed (run vote-tally)."
    if step.phase == "vote" and not (last in inventory.NAMES and
                                      inventory.NAMES.index(last) >= inventory.NAMES.index("vote-gate")):
        return f"cannot start at {name}: vote-gate has not been passed yet."
    return None


def plan_for(home, resume=False, start=None):
    """The step names a run would execute, from the active run's state."""
    data = find_run(home, active_only=True)[1]
    last = data.get("last")
    if start:
        return inventory.NAMES[inventory.NAMES.index(start):]
    i = inventory.NAMES.index(last) + 1 if resume and last in inventory.NAMES else 0
    return inventory.NAMES[i:]


def lock_busy_message(pid, attempt):
    return f"Another release.py is running this release (pid {pid}, attempt #{attempt})."


def precondition(args, active):
    """(message, exit code) when the arguments cannot run against the active run's state, else None."""
    d = active.get("details") or {}
    if (args.revert or args.resume or args.start_step) and not active:
        if args.revert:
            what = "revert"
        elif args.resume:
            what = "resume"
        else:
            what = "restart"
        return f"No active release to {what}; start one with: release.py", 2
    if args.start_step:
        problem = guard_start(args.start_step, active)
        if problem:
            return problem, 2
    if not (args.resume or args.revert or args.start_step) and active:
        rc = d.get("rc")
        return (f"Run {d.get('version')} RC{rc} is in progress (phase {str(active.get('phase')).capitalize()}, "
                f"last {active.get('last')}).  Use --resume, or --revert to drop RC{rc}."), 2
    return None


def pane_title(args, active):
    """The split panes' title: `release juneau <v>`, `resume release <v>` or `revert release <v>`."""
    version = (active.get("details") or {}).get("version")
    if args.revert:
        return f"revert release {version}"
    if args.resume:
        return f"resume release {version}"
    if not version and not args.version and args.params:
        try:
            version = params.load(args.params).version
        except Exception:   # noqa: BLE001 - the run itself reports a bad params file; the title just goes without it
            version = None
    version = args.version or version
    return f"release juneau {version}" if version else "release juneau"


def apply_mode(args, argv, title):
    """
    Apply --mode and --keep through juneau_terminal_scripts.mode.  Returns the exit code when this process was only the
    split launcher (it re-ran the script in tmux panes as --mode dash), else None.  The panes are kept by default, so a
    pause stays readable until the next release.py run closes them.  A run JRM launches (--attempt-dir) never opens
    panes unless asked.  A toolkit without a usable mode module leaves the run as dash, with one warning.
    """
    if args.keep is None and not os.environ.get("JUNEAU_TERMINAL_KEEP"):
        args.keep = "always"
    try:
        bootstrap.load(REPO_DIR / "pom.xml", terminal=False, cache_dir=TOOLKIT_CACHE)
        from juneau_terminal_scripts import mode  # noqa: PLC0415
        applied = mode.apply(args, argv, script=str(SCRIPT), title=title, oneshot=args.attempt_dir is not None)
    except bootstrap.BootstrapError:
        return None   # Deps.real reports it
    except (ImportError, AttributeError) as e:
        print(f"warning: juneau-terminal has no usable mode module ({e}); running as dash", file=sys.stderr)
        return None
    return applied.exit_code if applied.done else None


@dataclass
class Deps:
    """The toolkit and collaborators main() uses; tests swap in fakes."""
    run: object
    steps: object
    lock: object
    nexus: object = None        # a jrm_release.nexus.Nexus stand-in; None = the real client
    nexus_opener: object = None # the real client's urllib opener (tests); None = urlopen
    http_ok: object = None      # fn(url) -> bool; None = a real GET
    http_text: object = None    # fn(url) -> str | None (None = unreachable); None = a real GET
    sleep: object = None
    opener: object = None       # fn(path) opening an email file for the user; None = emails.open_file

    @classmethod
    def real(cls, args):
        bootstrap.load(REPO_DIR / "pom.xml", terminal=False, cache_dir=TOOLKIT_CACHE)
        from juneau_terminal_scripts import lock, run, steps
        run.export_console(args.console)   # before juneau_terminal loads: the flag beats JUNEAU_TERMINAL_CONSOLE
        bootstrap.load(REPO_DIR / "pom.xml", terminal=True, cache_dir=TOOLKIT_CACHE)
        return cls(run, steps, lock)


def _http_ok(url):
    try:
        with urllib.request.urlopen(url, timeout=20) as r:   # noqa: S310 - fixed https endpoints
            return r.status == 200
    except OSError:
        return False


def _http_text(url):
    try:
        with urllib.request.urlopen(url, timeout=20) as r:   # noqa: S310 - fixed https endpoints
            return r.read().decode("utf-8", "replace")
    except OSError:
        return None


def build_ctx(args, deps, rf):
    from jrm_release.nexus import Nexus
    from jrm_release.runner import Runner
    from jrm_release.svn import Svn
    ctx = Ctx(args=args, home=args.home, run=deps.run, runner=None, nexus=None, svn=None, rf=rf,
              pause=getattr(deps.steps, "Pause", None), http_ok=deps.http_ok or _http_ok,
              http_text=deps.http_text or _http_text, sleep=deps.sleep or time.sleep)
    ctx.features = board.board_features(deps)
    ctx.opener = deps.opener or emails.open_file
    ctx.runner = Runner(deps.run, dry_run=args.dry_run, secrets=ctx.secrets)
    user = lambda: ctx.cred("credential.apache.availid")  # noqa: E731
    password = lambda: ctx.cred("credential.apache.password", secret=True)  # noqa: E731
    ctx.svn = Svn(ctx.runner, user, password)
    ctx.nexus = deps.nexus or Nexus(ctx.runner, lambda: (user(), password()),
                                    **({"opener": deps.nexus_opener} if deps.nexus_opener else {}))
    return ctx


def not_implemented(name):
    def fn(ctx):
        from jrm_release.ctx import StepError
        raise StepError(f"step {name} is not implemented yet")
    return fn


def impl_map():
    funcs = {}
    for modname in ("rc", "vote", "promote"):
        try:
            mod = __import__(f"jrm_release.{modname}", fromlist=["FUNCS"])
        except ImportError:
            continue
        funcs.update(mod.FUNCS)
    return funcs


def registry(deps, funcs):
    reg = deps.steps.Registry()
    reg._prog = "release.py"   # the resume hint's script name
    from jrm_release import rc
    for s in inventory.STEPS:
        if s.name in rc.CHECKS and hasattr(reg, "checks"):   # a bar of checks, which stays when they are all green
            reg.checks(s.name, s.title, rc.CHECKS[s.name], label=inventory.row_label(s))
        else:
            reg.step(s.name, s.title, label=inventory.row_label(s))(funcs.get(s.name) or not_implemented(s.name))
    return reg


def revert_registry(deps):
    from jrm_release import revert
    reg = deps.steps.Registry()
    for name, title, label in revert.ROWS:
        reg.step(name, title, label=label)(revert.FUNCS[name])
    return reg


def _command(args):
    if args.revert:
        return "revert"
    if args.resume:
        return "resume"
    if args.start_step:
        return "start-step"
    return "start"


def _origin(attempt):
    """"ui" when JRM's sidecar in the attempt dir says it launched this run, else "cli"."""
    try:
        side = json.loads((Path(attempt) / "jrm-attempt.json").read_text())
    except (OSError, ValueError):
        return "cli"
    return "ui" if isinstance(side, dict) and side.get("origin") == "ui" else "cli"


def _noting_pause(name, fn, paused):
    """fn, remembering in paused the name of the step that raised the toolkit's Pause (the registry does not say)."""
    def wrapped(ctx):
        ctx.runner.step_id = name
        try:
            return fn(ctx)
        except ctx.pause:
            paused.append(name)
            raise
        finally:
            ctx.runner.step_id = None
    return wrapped


def _execute(args, deps, ctx, attempt):
    """Run the registry (or the revert rows) under the open session; the exit code (0 or 1).  Ctrl-C propagates."""
    rf = ctx.rf
    paused = []
    if args.revert:
        reg, checkpoint = revert_registry(deps), None
        run_args = argparse.Namespace(list_steps=False, start_step=None, resume=False, skip_step=[])
    else:
        funcs = {n: _noting_pause(n, f, paused) for n, f in impl_map().items()}
        reg, checkpoint, run_args = registry(deps, funcs), rf, args
    ctx.current_step = lambda: getattr(reg, "_current", None)
    rf.attempt_start(attempt, _command(args), origin=_origin(attempt), pid=os.getpid())

    def stopped_at():
        cur = getattr(reg, "_current", None)
        return getattr(cur, "id", None) or (paused[-1] if paused else rf.last())

    try:
        result = reg.run(run_args, ctx, checkpoint, show_unselected=not args.revert)
    except KeyboardInterrupt:
        rf.attempt_end("cancelled", step=stopped_at(), exit=130)
        raise
    except BaseException:
        rf.attempt_end("failed", step=stopped_at(), exit=1)
        raise
    code = 0 if result.ok else (result.code or 1)
    if result.status == "paused":
        status = "paused"
        rf.set("pause", {"step": stopped_at(), "message": result.out, "at": stamp()})
    else:
        status = "ok" if result.ok else "failed"
    rf.attempt_end(status, step=stopped_at(), exit=code)
    return code


def _locked(args, deps, ctx, attempt):
    if args.dry_run:   # a dry run keeps its state in memory, so it cannot collide with a real one
        return _execute(args, deps, ctx, attempt)
    lock_path = ctx.run_dir / ".lock"
    try:
        with deps.lock.flock(lock_path, blocking=False):
            lock_path.write_text(f"{os.getpid()} {len(ctx.rf.get('attempts', [])) + 1}")
            return _execute(args, deps, ctx, attempt)
    except deps.lock.LockBusy:
        pid, att = (lock_path.read_text().split() + ["?", "?"])[:2]
        print("❌ " + lock_busy_message(pid, att), file=sys.stderr)
        return 1


def _preflight(args, ctx, groups):
    """Run the preflight groups before anything is created or asked; 0 when every check passed, else 2 (a check failed)
    or 1 (none failed, one could not run), after printing every problem.  The results are kept on ctx for the
    Prerequisites and Release checks rows to replay."""
    from jrm_release import preflight, prereqs
    if "params" in groups:
        preflight.prepare(ctx, args)
    results = preflight.run_checks(ctx, groups)
    ctx.preflight_results = results
    prereqs.check(ctx)
    code = preflight.exit_code(results)
    if code:
        bad = preflight.problems(results)
        ctx.say(f"❌ {len(bad)} check(s) did not pass; fix them and re-run (nothing was asked or changed):", "error")
        for line in bad:
            ctx.say(f"   - {line}", "error")
    return code


class _NoRun:
    """The `run` of a --check context: nothing is drawn, no board session exists."""
    @staticmethod
    def say(text="", level="info"):
        return None


def _check_command(args, deps=None):
    """--check: every preflight group, one table on stdout, nothing created or changed.  The exit code."""
    from jrm_release import preflight
    deps = deps or Deps(_NoRun(), None, None)
    ctx = build_ctx(args, deps, RunFile(args.home / "runs" / "_check" / "run.json", dry_run=True))
    preflight.prepare(ctx, args)
    results = preflight.run_checks(ctx)
    print("\n".join(preflight.format_table(results)))
    return preflight.exit_code(results)


def _record_params(args, ctx, rf):
    """Keep a copy of the params file beside run.json; a failure is a warning, not a failed release."""
    try:
        params.record(args.params, rf.path.parent)
    except OSError as e:
        ctx.say(f"could not record params file: {e}", "warn")


def _drive(args, deps, ctx, attempt, new):
    from jrm_release import preflight
    if args.params:
        ctx.say(f"Using params file {args.params}")
    if new:   # everything a release depends on is checked before run.json exists
        code = _preflight(args, ctx, preflight.GROUPS)
        if code:
            return code
        d = ctx.pf["details"]
        rf = RunFile(args.home / "runs" / d["version"] / "run.json", dry_run=args.dry_run)
        rf.reset()
        rf.update({"details": d, "phase": "rc"})
        rf.update({"paramsPath": str(Path(args.params).resolve())})
        if ctx.identity():
            rf.update({"identity": ctx.identity()})
        ctx.rf = rf
        if not args.dry_run:
            _record_params(args, ctx, rf)
    else:
        ctx.seed_identity()
        kind = emails.STEP_KIND.get(args.start_step or "")
        if kind:
            emails.reset(ctx, kind)
        if not args.revert:   # a resume re-checks tools and secrets only: the rest was true at the start
            code = _preflight(args, ctx, preflight.RESUME_GROUPS)
            if code:
                return code
    return _locked(args, deps, ctx, attempt)


def _external_full_log(attempt, *, scratch=False):
    """The log a caller (watch-run.sh) asked for in JUNEAU_TERMINAL_FULL_LOG, with `attempt/full.log` now a symlink to
    it; None when the variable is unset or empty, or the link cannot be made (a warning, never a failure), so the
    session then writes `attempt/full.log` itself.  scratch (the reused dry-run attempt dir) replaces an earlier log."""
    given = os.environ.get("JUNEAU_TERMINAL_FULL_LOG")
    if not given:
        return None
    link = attempt / "full.log"
    try:
        target = Path(given).expanduser().absolute()
        target.parent.mkdir(parents=True, exist_ok=True)
        target.touch()
        if link.is_symlink() or (link.exists() and (scratch or link.stat().st_size == 0)):
            link.unlink()
        link.symlink_to(target)
    except OSError as e:
        print(f"⚠️  could not link {link} to {given}: {e}; logging to {link} instead", file=sys.stderr)
        return None
    return target


def _release_branch(args, ctx, active, new):
    """The branch the release is built from: the active run's, else the params file's (defaulted like preflight does);
    None when it cannot be read (the board then skips the master-only history alias)."""
    if not new:
        return (active.get("details") or {}).get("branch")
    try:
        loaded = params.load(args.params)
        return loaded.details["branch"] or details.branch_default(ctx, loaded.version)
    except Exception:   # noqa: BLE001 - preflight reports a bad params file; the board just goes without the alias
        return None


def run_release(args, deps, path, active):
    """Attempt dir, ctx, session; returns the exit code."""
    new = not (args.resume or args.revert or (args.start_step and active))
    if new:   # a new release is always params-driven
        try:
            args.params = params.require(args)
        except params.ParamsError as e:
            print(f"❌ {e}", file=sys.stderr)
            return 2
    rf = RunFile(path, dry_run=args.dry_run) if not new else RunFile(args.home / "runs" / "_new" / "run.json",
                                                                       dry_run=True)
    ctx = build_ctx(args, deps, rf)
    attempt = args.attempt_dir or (args.home / "attempts" / "dry-run" if args.dry_run else new_attempt_dir(args.home))
    attempt.mkdir(parents=True, exist_ok=True)
    external = _external_full_log(attempt, scratch=args.dry_run and not args.attempt_dir)   # set by watch-run.sh etc.: the session writes there, full.log links to it
    if external is None:
        (attempt / "full.log").touch()   # the banner's `tail -f` target; a dry run writes logs but never runs/
    version = (active.get("details") or {}).get("version")
    header = ("JRM", f"drop RC{(active.get('details') or {}).get('rc')} of {version}" if args.revert
              else version or "new release")
    feats = board.board_features(deps)
    extra = {}   # session keywords only a newer toolkit knows; each is sent only when its feature is listed
    if args.revert:
        plan = [(n, t) for n, t, _ in __import__("jrm_release.revert", fromlist=["ROWS"]).ROWS]
    else:
        plan = [(s.name, inventory.row_label(s)) for s in inventory.STEPS]
        if "dividers" in feats:
            run_n, dividers = board.divider_plan(args, rf)
            extra.update(run=run_n, dividers=dividers)
        if "history-alias" in feats:
            alias = board.history_alias(deps, _release_branch(args, ctx, active, new))
            if alias:
                extra["history_alias"] = alias
    saved = os.environ.get("JUNEAU_TERMINAL_FULL_LOG")
    if external is None:
        os.environ["JUNEAU_TERMINAL_FULL_LOG"] = str(attempt / "full.log")
    try:
        with deps.run.session(TITLE, header=header, bell=True, silence_env="JRM_RELEASE_NO_BELL", mode="release",
                              project="juneau-release-manager", repo=REPO_DIR, exit=False, plan=plan, **extra) as s:
            code = _drive(args, deps, ctx, attempt, new)
            if code:
                raise SystemExit(code)
    finally:
        if saved is None:
            os.environ.pop("JUNEAU_TERMINAL_FULL_LOG", None)
        else:
            os.environ["JUNEAU_TERMINAL_FULL_LOG"] = saved
    return s.code


def main(argv=None, deps=None):
    try:
        args = parse(argv)
    except SystemExit as e:  # NOSONAR python:S5754 - argparse's exit (--help, a usage error) becomes main's return code
        return e.code if isinstance(e.code, int) else 2
    try:
        if args.list_steps:
            list_steps(active_run_data(args.home, args.version))
            return 0
        if args.init_params:
            from jrm_release.runner import Runner
            try:
                return params.init(args, Runner(deps.run if deps else None))
            except params.ParamsError as e:
                print(f"❌ {e}", file=sys.stderr)
                return 2
            except OSError as e:
                print(f"❌ cannot write the params file: {e}", file=sys.stderr)
                return 1
        if args.check:
            try:
                args.params = params.require(args)
            except params.ParamsError as e:
                print(f"❌ {e}", file=sys.stderr)
                return 2
            try:
                return _check_command(args, deps)
            except KeyboardInterrupt:
                return 130
        path, active = find_run(args.home, active_only=True)
        refusal = precondition(args, active)
        if refusal:
            print(f"❌ {refusal[0]}", file=sys.stderr)
            return refusal[1]
        if deps is None:
            launched = apply_mode(args, argv, pane_title(args, active))   # split: this process only launches the panes
            if launched is not None:
                return launched
            try:
                deps = Deps.real(args)
            except bootstrap.BootstrapError as e:
                print(f"❌ ERROR: {e}", file=sys.stderr)
                print("   (juneau-terminal 10.0.0-SNAPSHOT must be in ~/.m2: build Juneau first.)", file=sys.stderr)
                return 1
        return run_release(args, deps, path, active)
    except RunFileError as e:
        print(f"❌ {e}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    sys.exit(main())
