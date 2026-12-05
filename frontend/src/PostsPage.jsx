import PostsBrowser from './PostsBrowser.jsx'

// The Posts screen: every Post across Handles, with Brand and Platform filters on top of a Handle's.
export default function PostsPage({ canSeeRawPayloads }) {
  return (
    <section aria-labelledby="posts-heading">
      <h1 id="posts-heading">Posts</h1>
      <PostsBrowser canSeeRawPayloads={canSeeRawPayloads} />
    </section>
  )
}
