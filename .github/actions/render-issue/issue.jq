# One issue from `gh issue view --json number,title,body,comments`, as markdown headed "# <$kind> #<number>: <title>".
# Only comments from people with write access get in, and none of the factory's status lines.
include "closing-tags";
(.comments | map(select(
  (.authorAssociation | IN("OWNER", "MEMBER", "COLLABORATOR"))
  and (.body | tagged("factory:status") | not)))) as $comments
| "# \($kind) #\(.number): \(.title)\n\n\(.body)"
  + if ($comments | length) > 0
    then "\n\n## Comments\n"
      + ($comments | map("\n### \(.author.login) (\(.createdAt))\n\n\(.body)\n") | join(""))
    else "" end
