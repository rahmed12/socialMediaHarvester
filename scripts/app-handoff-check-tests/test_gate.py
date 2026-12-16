from cases import NOT_TRIGGERS, TRIGGERS
from harness import CLEAN, FALSE_ALARM, HookTest, bash, human, say


class Gate(HookTest):
    def test_todays_false_alarm_passes(self):
        activity = [*bash("git log --oneline -5"), *bash("gh run list -L 3"), *bash("cat .github/workflows/ci.yml"),
                    *bash("sed -n 1,20p frontend/src/main.ts")]
        self.assert_passes(activity, FALSE_ALARM)
        self.assertIsNone(self.stop([human(), *activity, say(FALSE_ALARM)], message=FALSE_ALARM))

    def test_each_trigger_with_a_handoff_blocks(self):
        for name, activity in TRIGGERS.items():
            with self.subTest(name):
                self.assert_blocks(activity)

    def test_each_trigger_with_a_clean_reply_passes(self):
        for name, activity in TRIGGERS.items():
            with self.subTest(name):
                self.assert_passes(activity, CLEAN)

    def test_false_alarm_reply_still_blocks_once_after_app_work(self):
        self.assert_blocks(TRIGGERS["agent-browser open"], FALSE_ALARM)

    def test_word_only_mentions_do_not_trigger(self):
        for name, activity in NOT_TRIGGERS.items():
            with self.subTest(name):
                self.assert_passes(activity)

    def test_handoff_in_a_code_block_passes(self):
        self.assert_passes(TRIGGERS["curl localhost:8080"], "Run:\n```\nclick the Save button\n```")
