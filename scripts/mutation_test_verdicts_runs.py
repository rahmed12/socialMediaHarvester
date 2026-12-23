"""scripts/mutation-test-verdicts's copy of this checkout, which every scripts/mutation-test run is in, and each run's
logs and reports, kept in this checkout."""
import collections
import contextlib
import csv
import os
import re
import shutil
import subprocess

ROOT = subprocess.run(["git", "rev-parse", "--show-toplevel"], cwd=os.path.dirname(os.path.abspath(__file__)),
                      capture_output=True, text=True, check=True).stdout.strip()
KEPT_RUNS = os.path.join(ROOT, "target/mutation-test-verdicts")


def slug(text):
    return re.sub(r"\W+", "-", text).strip("-")


# Every run is in a copy, one per checkout, so a killed one leaves this checkout as it was and none relies on its
# target/; on the fast disk, chosen as scripts/verify-branch chooses
FAST = "/fastbuild/socialMediaHarvester" if os.path.isdir("/fastbuild") and os.access("/fastbuild", os.W_OK) else \
    os.path.join(os.environ.get("RUNNER_TEMP") or os.environ.get("TMPDIR") or "/tmp", "socialMediaHarvester")
COPY = os.path.join(FAST, "mutation-test-verdicts", slug(ROOT))


def git(checkout, *args):
    return subprocess.run(["git", "-C", checkout, *args], capture_output=True, text=True, check=True).stdout


def commit_in_copy(message, *args):
    git(COPY, "-c", "user.name=mutation-test-verdicts", "-c", "user.email=mutation-test-verdicts@localhost",
        "commit", "-q", "--no-verify", "-m", message, *args)


def copy_checkout():
    """COPY: this checkout's files as they are on disk, committed on a main of its own, so its runs diff against
    them; its target/ compiled once and kept between runs."""
    shutil.rmtree(KEPT_RUNS, ignore_errors=True)
    shutil.rmtree(COPY, ignore_errors=True)
    os.makedirs(KEPT_RUNS)
    os.makedirs(COPY)
    for path in git(ROOT, "ls-files", "-co", "--exclude-standard", "-z").split("\0"):
        if path and os.path.lexists(os.path.join(ROOT, path)):
            os.makedirs(os.path.dirname(os.path.join(COPY, path)), exist_ok=True)
            shutil.copy2(os.path.join(ROOT, path), os.path.join(COPY, path), follow_symlinks=False)
    git(COPY, "init", "-q", "-b", "main")
    git(COPY, "add", "-A")
    commit_in_copy("scripts/mutation-test-verdicts's copy")
    git(COPY, "update-ref", "refs/remotes/origin/main", "HEAD")


def remove_copy():
    """Also when a test failed: what a fix needs is in KEPT_RUNS."""
    shutil.rmtree(COPY, ignore_errors=True)


@contextlib.contextmanager
def in_copy():
    """The copy back as copy_checkout left it afterwards, its target/ kept."""
    copied = git(COPY, "rev-parse", "HEAD").strip()
    try:
        yield
    finally:
        git(COPY, "reset", "-q", "--hard", copied)
        git(COPY, "update-ref", "refs/remotes/origin/main", copied)
        git(COPY, "clean", "-qfd")


def commit_as_main(message, paths):
    commit_in_copy(message, "--", *paths)
    git(COPY, "update-ref", "refs/remotes/origin/main", "HEAD")
    git(COPY, "checkout", "HEAD~", "--", *paths)


Run = collections.namedtuple("Run", "exit_code output verdicts install_log")


def mutation_test(name, env, files):
    target = os.path.join(COPY, "target")
    try:
        done = subprocess.run([os.path.join(COPY, "scripts/mutation-test"), *files], cwd=COPY,
                              env={**os.environ, **env}, capture_output=True, text=True, timeout=1800)
    finally:
        # Also after a timeout; the copy's next run replaces them
        kept = os.path.join(KEPT_RUNS, slug(name))
        for item in ("mutation-test.log", "mutation-test-install.log", "mutation-test-install.failures",
                     "pit-reports"):
            if os.path.isdir(os.path.join(target, item)):
                shutil.copytree(os.path.join(target, item), os.path.join(kept, item))
            elif os.path.exists(os.path.join(target, item)):
                os.makedirs(kept, exist_ok=True)
                shutil.copy2(os.path.join(target, item), kept)
    output = done.stdout + done.stderr
    # One mutant per row: sourceFile, mutatedClass, mutator, method, lineNumber, status
    verdicts = collections.Counter()
    report = os.path.join(target, "pit-reports/mutations.csv")
    if done.returncode == 0 and os.path.exists(report):
        with open(report, newline="", encoding="utf-8") as rows:
            verdicts.update(tuple(row[:6]) for row in csv.reader(rows))
    try:
        with open(os.path.join(target, "mutation-test-install.log"), encoding="utf-8") as log:
            install_log = log.read()
    except FileNotFoundError:
        install_log = None
    return Run(done.returncode, output, verdicts, install_log)
