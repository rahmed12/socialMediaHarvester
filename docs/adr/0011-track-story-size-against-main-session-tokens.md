# Track story size against main-session tokens

We don't yet know how big a story can be before its main session leaves the ~150k-token smart zone. So when a story is about to be closed, we add one row to [the story size log](../story-size-log.md): how big the story was and how many tokens its main session used. Subagent tokens are not counted. Once every first-release ticket is closed, we analyse the log and turn what it shows into a sizing rule for the `to-tickets` skill.
