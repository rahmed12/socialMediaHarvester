# Issues and pull requests are locked

Every issue is locked when it opens, and every pull request when it closes or merges, by `.github/workflows/lock-conversations.yml`. A daily run locks any it missed. Only collaborators can comment on a locked thread, so we, the factory and our sessions comment, label, edit, link, close, reopen and merge as before. One exception: the factory's status lines, which `github-actions[bot]` writes, are refused on a locked pull request, though not on a locked issue.

Open pull requests stay unlocked, and a reopened one is unlocked again. GitHub refuses a review on a locked pull request, even the owner's, and the factory's review and implement workflows post reviews. Locking pull requests at creation would need those workflows to unlock around each review, and a person to unlock before reviewing on GitHub's site.
