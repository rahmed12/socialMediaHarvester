# Runs scripts/app-handoff-check on hook JSON and synthetic transcripts built from these entries.
import json
import os
import subprocess
import tempfile
import unittest

HOOK = os.path.join(os.path.dirname(os.path.dirname(os.path.abspath(__file__))), "app-handoff-check")
HANDOFF = "Done. Now click the **Save** button on the Channels screen and check the list."
CLEAN = "Done: the Channels screen now saves the handle, and all 42 tests pass."
FALSE_ALARM = "Pin each action by SHA. When you choose to move to a newer version, update the SHA and the comment."
WT = "/fastbuild/socialMediaHarvester/some-worktree"


def human(text="please change it"):
    return {"type": "user", "origin": {"kind": "human"}, "message": {"role": "user", "content": text}}


def say(text):
    return {"type": "assistant", "message": {"role": "assistant", "content": [{"type": "text", "text": text}]}}


def use(name, tool_input, tool_id="t1"):
    block = {"type": "tool_use", "id": tool_id, "name": name, "input": tool_input}
    return {"type": "assistant", "message": {"role": "assistant", "content": [block]}}


def result(tool_id="t1", text="ok", tool_use_result=None):
    block = {"type": "tool_result", "tool_use_id": tool_id, "content": text}
    return {"type": "user", "message": {"role": "user", "content": [block]}, "toolUseResult": tool_use_result or {}}


def bash(command, **extra):
    return [use("Bash", {"command": command, **extra}), result()]


def meta(text, **extra):
    return {"type": "user", "isMeta": True, "message": {"role": "user", "content": text}, **extra}


HOOK_FEEDBACK = meta("Stop hook feedback:\nA pattern check thinks your reply may hand the person steps")
REMINDER = meta("<system-reminder>\nThe user hasn't heard from you in a while</system-reminder>")


class HookTest(unittest.TestCase):
    def setUp(self):
        self.dir = tempfile.TemporaryDirectory()
        self.addCleanup(self.dir.cleanup)

    def transcript(self, entries, name="session.jsonl", raw_lines=()):
        path = os.path.join(self.dir.name, name)
        os.makedirs(os.path.dirname(path), exist_ok=True)
        with open(path, "w", encoding="utf-8") as out:
            out.writelines(json.dumps(entry) + "\n" for entry in entries)
            out.writelines(line + "\n" for line in raw_lines)
        return path

    def run_hook(self, hook_input):
        stdin = hook_input if isinstance(hook_input, str) else json.dumps(hook_input)
        done = subprocess.run([HOOK], input=stdin, capture_output=True, text=True, timeout=30)
        self.assertEqual(done.returncode, 0, done.stderr)
        self.assertEqual(done.stderr, "")
        return json.loads(done.stdout)["reason"] if done.stdout.strip() else None

    def stop(self, entries, message=None, **extra):
        hook_input = {"hook_event_name": "Stop", "stop_hook_active": False, "transcript_path": self.transcript(entries)}
        if message is not None:
            hook_input["last_assistant_message"] = message
        return self.run_hook({**hook_input, **extra})

    def assert_blocks(self, activity, reply=HANDOFF):
        reason = self.stop([human(), *activity, say(reply)])
        self.assertIsNotNone(reason, f"expected a block after {activity}")
        self.assertIn("run-agent-browser", reason)

    def assert_passes(self, activity, reply=HANDOFF):
        self.assertIsNone(self.stop([human(), *activity, say(reply)]), f"expected no block after {activity}")
