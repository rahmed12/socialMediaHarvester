import os

from cases import NOT_TRIGGERS, TRIGGERS
from harness import FALSE_ALARM, HANDOFF, HookTest, bash, human, result, say, use


class Subagents(HookTest):
    def subagent_stop(self, main_entries, agent_entries, message=None):
        hook_input = {"hook_event_name": "SubagentStop", "stop_hook_active": False, "agent_id": "a1",
                      "transcript_path": self.transcript(main_entries),
                      "agent_transcript_path": self.transcript(agent_entries, "session/subagents/agent-a1.jsonl")}
        if message is not None:
            hook_input["last_assistant_message"] = message
        return self.run_hook(hook_input)

    def test_subagent_stop_reads_the_subagent_transcript(self):
        prompt = {"type": "user", "message": {"role": "user", "content": "Implement the Channels screen"}}
        main_did_app_work = [human(), *TRIGGERS["agent-browser open"]]
        self.assertIsNotNone(self.subagent_stop([human()], [prompt, *TRIGGERS["sed -i"], say(HANDOFF)]))
        self.assertIsNone(self.subagent_stop(main_did_app_work, [prompt, *bash("git log"), say(HANDOFF)]))
        self.assertIsNotNone(self.subagent_stop([], [prompt, *TRIGGERS["curl localhost:8080"]], message=HANDOFF))

    def delegate(self, agent_entries, agent_id="a1", tool_use_result=None):
        if agent_entries is not None:
            self.transcript(agent_entries, f"session/subagents/agent-{agent_id}.jsonl")
        launched = tool_use_result if tool_use_result is not None else {"status": "completed", "agentId": agent_id}
        return [use("Agent", {"description": "Change the screen", "prompt": "Change it"}, "ag"),
                result("ag", "Done.", launched)]

    def test_delegated_frontend_change_counts(self):
        self.assertIsNotNone(self.stop([human(), *self.delegate(TRIGGERS["Edit absolute frontend path"]), say(HANDOFF)]))

    def test_delegated_backend_or_git_work_does_not_count(self):
        backend = [*NOT_TRIGGERS["Edit backend Java"], *NOT_TRIGGERS["gh and git"]]
        self.assertIsNone(self.stop([human(), *self.delegate(backend), say(FALSE_ALARM)]))

    def test_delegated_agent_that_cannot_be_followed_counts(self):
        self.assertIsNotNone(self.stop([human(), *self.delegate(None), say(HANDOFF)]))
        self.assertIsNotNone(self.stop([human(), *self.delegate([], tool_use_result={"status": "error"}), say(HANDOFF)]))
        no_result = [human(), use("Agent", {"prompt": "x"}, "ag"), say(HANDOFF)]
        self.assertIsNotNone(self.stop(no_result))
        self.assertIsNotNone(self.stop([human(), *self.delegate([], tool_use_result="odd"), say(HANDOFF)]))

    def test_agent_id_is_also_read_from_the_result_text(self):
        self.transcript(TRIGGERS["Write relative frontend path"], "session/subagents/agent-t9.jsonl")
        launched = [use("Agent", {"prompt": "x"}, "ag"), result("ag", "Async agent launched.\nagentId: t9 (internal)")]
        self.assertIsNotNone(self.stop([human(), *launched, say(HANDOFF)]))

    def test_an_agent_that_failed_to_start_does_not_count(self):
        failed = {"type": "tool_result", "tool_use_id": "ag", "is_error": True, "content": "Cannot create worktree"}
        entries = [human(), use("Agent", {"prompt": "x"}, "ag"), {"type": "user", "toolUseResult": "Error: Cannot",
                   "message": {"role": "user", "content": [failed]}}, say(HANDOFF)]
        self.assertIsNone(self.stop(entries))

    def test_finished_background_agent_counts_in_the_notified_turn(self):
        self.delegate(TRIGGERS["agent-browser open"], agent_id="bg1")
        note = {"type": "user", "origin": {"kind": "task-notification"}, "message": {"role": "user", "content":
                "<task-notification>\n<task-id>bg1</task-id>\n<status>completed</status>"}}
        shell_note = {**note, "message": {"role": "user", "content": "<task-notification>\n<task-id>bash9</task-id>"}}
        self.assertIsNotNone(self.stop([human(), say("Started it."), human("status?"), say("Running."), note,
                                        say(HANDOFF)]))
        self.assertIsNone(self.stop([human(), shell_note, say(HANDOFF)]))

    def test_nested_delegation_is_followed(self):
        self.transcript(TRIGGERS["spring-boot:run with env, background"], "session/subagents/agent-inner.jsonl")
        outer = self.delegate(None, "inner")
        self.assertIsNotNone(self.stop([human(), *self.delegate(outer, "outer"), say(HANDOFF)]))


class Failures(HookTest):
    def handoff_with(self, **hook_input):
        return self.run_hook({"hook_event_name": "Stop", "last_assistant_message": HANDOFF, **hook_input})

    def test_unreadable_transcript_falls_back_to_checking(self):
        self.assertIsNotNone(self.handoff_with())
        self.assertIsNotNone(self.handoff_with(transcript_path=None))
        self.assertIsNotNone(self.handoff_with(transcript_path=os.path.join(self.dir.name, "missing.jsonl")))
        self.assertIsNotNone(self.handoff_with(transcript_path=self.dir.name))
        self.assertIsNotNone(self.handoff_with(transcript_path=self.transcript([])))
        self.assertIsNotNone(self.handoff_with(transcript_path=self.transcript([], raw_lines=["{oops", "\x00\x01"])))
        self.assertIsNotNone(self.handoff_with(transcript_path=self.transcript([{"type": "user", "message": "x"}])))
        binary = os.path.join(self.dir.name, "binary.jsonl")
        with open(binary, "wb") as out:
            out.write(b"\xff\xfe\x00garbage\n")
        self.assertIsNotNone(self.handoff_with(transcript_path=binary))

    def test_a_stray_bad_line_is_skipped(self):
        path = self.transcript([human(), *bash("git log"), say(FALSE_ALARM)], raw_lines=["eM9Ilz+base64+blob"])
        self.assertIsNone(self.run_hook({"hook_event_name": "Stop", "transcript_path": path}))

    def test_missing_transcript_and_no_message_passes_without_crashing(self):
        self.assertIsNone(self.run_hook({"transcript_path": os.path.join(self.dir.name, "missing.jsonl")}))
        self.assertIsNone(self.run_hook({}))

    def test_bad_hook_input_passes_without_crashing(self):
        for stdin in ("", "not json", "[1, 2]", "null", '"text"'):
            with self.subTest(stdin):
                self.assertIsNone(self.run_hook(stdin))
