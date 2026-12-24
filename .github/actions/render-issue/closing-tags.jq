# The tags in a comment's closing block, as closingTags in .sandcastle/agent-workflows/decide/factory.ts reads them.
# Loaded with `jq -L <this directory>` and `include "closing-tags";`.
def closing_tags:
  [split("\n")[] | sub("[ \t\r]+$"; "")]
  | until(length == 0 or last != ""; .[:-1])
  | reverse
  | (map(test("^`factory:[^`]+`$") | not) | index(true)) as $end
  | .[:$end] | reverse | map(.[1:-1]);

# Whether a comment's closing block holds this tag, such as "factory:status".
def tagged($tag): closing_tags | any(. == $tag);
