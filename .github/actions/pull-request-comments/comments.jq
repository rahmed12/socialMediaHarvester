# What an agent reads of a pull request's comments. Only two accounts' count: the repository's owner, and the one the
# token belongs to, which the factory comments with. Nobody else's text reaches the agent.
#
# A comment tagged `factory:status` is a status line, or what the implementer says of its own work. The implementer still
# reads its own replies in a thread, to see what it answered; a reviewer judges the code without them.
include "closing-tags";
def counts: .authorAssociation == "OWNER" or .viewerDidAuthor;
def untagged: .body | tagged("factory:status") | not;
.data.repository.pullRequest as $pr
| {
    # A thread's id is its first comment's, which is what GitHub replies to.
    threads: [$pr.reviewThreads.nodes[]
      | select(.isResolved | not)
      | {id: .comments.nodes[0].databaseId, path, line: (.line // .originalLine),
         comments: [.comments.nodes[]
           | select(counts and ($reader == "implementer" or untagged))
           | {author: .author.login, createdAt, body}]}
      | select(.comments | length > 0)],
    reviews: [$pr.reviews.nodes[]
      | select(counts and .body != "" and untagged)
      | {author: .author.login, createdAt, state, body}],
    conversation: [$pr.comments.nodes[]
      | select(counts and untagged)
      | {author: .author.login, createdAt, body}]
  }
