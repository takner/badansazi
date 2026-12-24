# Body server

Use Node 26 LTS. From this directory run `npm ci --ignore-scripts`, `npm run typecheck`,
`npm test` and `npm run build`. The build reads the checked-in Room schema 6.
Node provides HTTP, SQLite, scrypt, randomness and the test runner. The only
runtime dependency, `web-push`, handles VAPID, encrypted payloads and delivery.
`typescript` compiles the server and `@types/node` and `@types/web-push` type its
Node and push APIs. The terminal test uses the Linux util-linux `script` command.

## Client contract

Use the same origin over HTTPS. Send JSON and the login cookie. Error responses
contain an `error` code. Never cache `/api` requests in the service worker.

- POST `/api/login` with `{password}`. Until configured this returns 503
  `not_set_up`. Login and GET `/api/me` return `{ok:true,vapidPublicKey}`.
  Login and erase share a rolling 15-minute limit of five failures per address
  and 30 overall. Retry later on 429. POST `/api/logout` takes no body.
- POST `/api/sync` as in WEB.md. Send schema 6, a stable string deviceId,
  a numeric cursor starting at zero, and UUID transaction IDs. Times are UTC ISO
  strings ending in Z or integer Unix milliseconds. Requests are limited to
  4 MiB for sync and 8 KiB elsewhere. Keep each transaction together.
  Split large imports at row boundaries before committing the local outbox.
  On 413 show the size error and keep the outbox.
- A row is an object keyed by Room column name. Use Android backup values
  (safe integer, text or null), including 0/1 for flags. Use the string form of
  the primary key. For LogReceipt use `JSON.stringify([sessionId, token])`.
  A null row deletes the key. The server records changes in arrival order.
- Pull with `transactions: []` until `more` is false before onboarding.
  A page ends between transactions. Advance the cursor together with local
  changes. Remove only acknowledged IDs from the outbox. Keep it on 401,
  409 or a network failure. A 409 `schema` requires version reconciliation.
  A 409 `reset_cursor` requires a fresh pull. After login always pull all
  pages from zero, replace local rows and overlay unsent transactions before
  sending. An erase or restore can reuse a previously valid cursor.
- The last live ActiveCursor change identifies the training device via
  `deviceId`. Show the takeover prompt on another device. On confirmation
  write the cursor under the new device ID. On reconnect, pull first and
  reconcile pending changes before sending. Preserve offline sets as history
  and avoid resending stale active state after a takeover. This is a client
  decision because the sync protocol uses last-write-wins for every key.
- POST the browser's `PushSubscription.toJSON()` directly to
  `/api/push/subscription`. The server accepts FCM, Mozilla and Apple push
  paths. PUT `/api/timer` with `{endsAt}` to replace the single timer.
  DELETE the timer to cancel, or DELETE the subscription to revoke it.
  Logout and password rotation also revoke subscriptions. A deadline is
  claimed once before sending. Delivery is best effort and expires quickly.
- GET `/api/export` downloads `{schema:6,rows:[{table,key,row}]}`.
  POST `/api/erase` with `{password}` removes synced data, replay history,
  subscriptions, timers, all logins and server backups. Clear device storage
  separately. Stop old outboxes before logging in again.

## Storage

The private volume holds one live WAL database, its SQLite sidecars, a VAPID
key file and up to 14 daily SQLite snapshots. Each Room table has a view over
the current rows. For example, `SELECT id, sessionId, loggedAt FROM SetLog`.
Keep direct database access private. Operational tables contain sensitive data.

The server checks for a snapshot at startup and hourly by UTC date. It copies
rows and replay history in one transaction, checks integrity and foreign keys,
syncs the temporary file, then renames it. Interrupted staging files are
discarded at the next check. A storage failure gets a generic error and the
next check retries. Keep space for one additional snapshot and the SQLite
journal. Snapshots contain sensitive plaintext. Protect the entire volume.
