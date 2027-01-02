# Facebook and Instagram each have their own Rate Limit

Facebook and Instagram each have a reported Rate Limit of their own, named `facebook` and `instagram` in their settings files. When one reaches it, or reports high usage, only its own Collection Runs pause; the other's still start. The pause percentages and times are the same as before.

**What was measured.** Instagram's Business Discovery reports Meta's app-wide usage, `X-App-Usage`, and response time is what runs out first (#17). A real Facebook Page read reports only `X-Business-Use-Case-Usage`, counted for that Page (#355). So Meta counts most calls of the two Platforms separately, and one shared Rate Limit paused Facebook because Instagram was busy, and Instagram because one Page was.

**The limit we accept.** Two kinds of call still draw on the same app-wide limit at Meta: listing our Pages (`me/accounts`, with the System User token), which every Facebook Collection Run without an owner's token starts with, and Instagram's Business Discovery. So when Instagram uses up the app's limit, Facebook isn't paused straight away, but its next such run will probably be refused with code 4. That pauses every Facebook run for the configured hour, also those with an owner's token, which don't make that call. This is no worse than one shared Rate Limit, which paused Facebook straight away, and high usage on a Page no longer pauses Instagram.

Considered and not chosen:

- **One shared Rate Limit, as before.** Simple, and right for the app-wide calls, but a busy Page paused Instagram and Instagram paused every Facebook Page, although Meta counts them apart.
- **Tracking the app-wide limit and each Page's limit separately.** Closest to how Meta counts, so Facebook runs with an owner's token would keep going while the app's limit is used up. It needs a Rate Limit per Page and a way to tell which limit each call draws on; out of scope for spec #231.
