# Web and Android compatibility

The native client uses the existing HTTPS Worker at `animeshuffle.com`. The first live preview reads catalog pages, title details and cover images. Its saves stay in a local Room profile. Registration, account sync, MAL linking and portable backups will use the existing web account formats as those features are implemented.

Run `npm run check:contracts` from the repository root with Node 24. The check regenerates the 17 synthetic HTTP exchanges and recommendation parity reference into a temporary directory and compares behavior with the reviewed fixtures. A source revision change is reported separately from a behavioral change.

## Current mobile read contract

| Endpoint | Request | Response |
| --- | --- | --- |
| GET /api/catalog | `source=popular&offset=0`; subsequent request uses the returned cursor | `data` contains normalized anime objects; `nextOffset` is a positive advancing integer or null |
| GET /api/anime/{id} | Positive numerical anime ID | One normalized anime object |
| GET /api/image | URL-encoded HTTPS artwork URL | Validated image bytes |

The native catalog preview consumes numeric ID, title, optional English title, synopsis, format, episodes, year, status, image, audience/genre tags, content label, continuity and prequel IDs. Unknown additional fields are tolerated. A missing or unexpected content label excludes a title from the feed. No account or secret is transmitted in catalog queries.

## Account compatibility

The synthetic HTTP fixtures include session establishment, account registration/login, cookie and CSRF rotation, state retrieval, per-title saves and deletion, revision conflicts, rebase, blocked unlinked MAL writes, and sign-out. They exercise the actual Cloudflare app handler in isolated SQLite. See `fixtures/contracts-v1.json` for reviewed response examples.

Authenticated state updates send the current revision and per-ID changes. A null reaction is a deletion. The server returns HTTP 409 with `sync_conflict` for a stale revision. Clients fetch fresh state, reapply their pending changes and submit the new revision. A successful response acknowledges the revision. This preserves another client's independent edits.

All POSTs use JSON, the first-party Origin and the active session CSRF header. Actual credentials, cookies and account data are never stored in these fixtures.
