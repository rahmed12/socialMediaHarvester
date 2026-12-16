from cases import TRIGGERS
from harness import CLEAN, FALSE_ALARM, HANDOFF, HOOK_FEEDBACK, REMINDER, HookTest, bash, human, say


class Turns(HookTest):
    def test_app_work_in_an_earlier_turn_does_not_count(self):
        earlier = [human("change the screen"), *TRIGGERS["Edit absolute frontend path"],
                   *TRIGGERS["agent-browser open"], say("Changed it.")]
        self.assertIsNone(self.stop([*earlier, human("explain SHA pinning"), *bash("git log -1"), say(FALSE_ALARM)]))

    def test_injected_entries_do_not_start_a_turn(self):
        task_note = {"type": "user", "origin": {"kind": "task-notification"},
                     "message": {"role": "user", "content": "<task-notification>\n<task-id>b1</task-id>"}}
        interrupted = {"type": "user", "message": {"role": "user", "content": [
            {"type": "text", "text": "[Request interrupted by user for tool use]"}]}}
        compact = {"type": "user", "isCompactSummary": True, "message": {"role": "user", "content": "Summary"}}
        for injected in (HOOK_FEEDBACK, REMINDER, task_note, interrupted, compact):
            with self.subTest(injected["message"]["content"]):
                entries = [human(), *TRIGGERS["Write relative frontend path"], say("x"), injected, say(HANDOFF)]
                self.assertIsNotNone(self.stop(entries))

    def test_a_person_message_without_origin_still_starts_a_turn(self):
        old_format = {"type": "user", "message": {"role": "user", "content": "now explain the CI"}}
        entries = [human(), *TRIGGERS["agent-browser open"], say("x"), old_format, say(HANDOFF)]
        self.assertIsNone(self.stop(entries))

    def test_second_stop_in_the_turn_passes(self):
        entries = [human(), *TRIGGERS["agent-browser open"], say(HANDOFF), HOOK_FEEDBACK, say(HANDOFF)]
        self.assertIsNone(self.stop(entries, stop_hook_active=True))
        self.assertIsNotNone(self.stop(entries))


class Reply(HookTest):
    def test_last_assistant_message_wins_over_the_transcript(self):
        app_turn = [human(), *TRIGGERS["curl localhost:8080"]]
        self.assertIsNotNone(self.stop([*app_turn, say(CLEAN)], message=HANDOFF))
        self.assertIsNone(self.stop([*app_turn, say(HANDOFF)], message=CLEAN))

    def test_without_last_assistant_message_the_transcript_reply_is_read(self):
        self.assertIsNotNone(self.stop([human(), *TRIGGERS["curl localhost:8080"], say(HANDOFF)]))
