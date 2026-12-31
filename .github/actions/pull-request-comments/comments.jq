# What an agent reads of a pull request's comments, and, as `links`, what describe-final links to. Only two accounts'
# count: the repository's owner, and the one the token belongs to, which the factory's verdicts and failing logs come
# from. Nobody else's text gets through.
#
# What github-actions[bot] wrote is a status line, or what the implementer says of its own work: only this repository's
# workflows can write as that account. The implementer still reads its own replies in a thread, to see what it answered;
# a reviewer judges the code without them.
def status: .author.__typename == "Bot" and .author.login == "github-actions";
def counts: (.authorAssociation == "OWNER" or .viewerDidAuthor) and (status | not);
.data.repository.pullRequest as $pr
| {
    # A thread's id is its first comment's, which is what GitHub replies to.
    threads: [$pr.reviewThreads.nodes[]
      | select(.isResolved | not)
      | {id: .comments.nodes[0].databaseId, path, line: (.line // .originalLine),
         comments: [.comments.nodes[]
           | select(counts or ($reader == "implementer" and status))
           | {author: .author.login, createdAt, body}]}
      | select(.comments | length > 0)],
    reviews: [$pr.reviews.nodes[]
      | select(counts and .body != "")
      | {author: .author.login, createdAt, state, body}],
    conversation: [$pr.comments.nodes[]
      | select(counts)
      | {author: .author.login, createdAt, body} + (if $reader == "links" then {url} else {} end)]
  }
  + (if $reader == "links" then {head: ($pr.commits.nodes[0].commit // error("no newest commit"))} else {} end)
