# Browser training core

Run `./gradlew :web:core:browserBundle` before building the app. Import
`createCore` from `web/core/index.mjs`. The entry point re-exports the ES module in
`build/dist/core.mjs`. Keep its sibling `sql-wasm-browser.wasm` alongside it. The build uses the installed Node, npm and
Python 3. The version catalog pins the direct dependencies. Run
`./gradlew :web:core:webTest` for the shared suites, Android parity and browser
adapter tests. The Android reference trace and encrypted archive are generated
under the test task's build directory from synthetic records.

## App integration

- Use one instance per open app. Subscribe before routing. The first callback
  contains the current state. The returned function removes the listener.
- Wait for `sync.ready` before routing a fresh install to onboarding. The default
  adapter pulls on open and syncs after writes. Pass `afterLogin: true` on a fresh login or
  dispatch `loginSync` on reauthentication. Use `sync` on reconnect and
  foregrounding. The cursor reset survives interruption in IndexedDB. The shell owns login, export, erase, push,
  settings, media file packaging, timer feedback and Persian strings.
- Dispatch `refresh` on resume and clock changes to re-read deadlines. The
  foreground timer can count down from `endsAt`. Reopen on a time zone change.
- Dispatch `inspect` with a local ArrayBuffer and password. Only validated rows
  stay in the preview. Show the skipped photo count. Obtain confirmation and,
  when `restoreNeedsExport` is true, download the export and pass its revision as
  `exportedRevision` when dispatching `restore`. See [connection rules](../../docs/WEB.md#when-a-connection-is-needed).
  Dispatch `cancelImport` on dismissal.
- `close()` releases the database. Reopen after a conflicting tab commits.
  A stale revision fails the write, leaving durable rows and the outbox intact.

## Wire and persistence

The sync port sends schema 7 column objects, SQLite integer booleans, ISO UTC
timestamps and UUID transaction IDs. Single-column keys are strings. A compound
key is the JSON string of its ordered primary-key values. `ActiveCursor` ownership
comes from the last writing device, including an explicit takeover with unchanged
cursor contents. Transactions are retried with their original IDs. SQL savepoints
protect repository operations. The outer transaction publishes its snapshot only
after IndexedDB commits the row delta, outbox and metadata together.

`generate.py` generates bindings from the Room schema and DAO annotations.
sql.js runs those queries in memory using same-origin WebAssembly. Temporary
SQLite triggers track changed keys, including deletes. During active set entry
the adapter refreshes only session state and reuses closed workout inputs.
A confirmed import goes directly to the server. Only the receipt ID and revision
can survive a lost response. Read the accepted log before publishing new rows.
Oversized individual changes fail before publication.
js-joda and its zone database implement java.time. fflate reads ZIP entries after
WebCrypto authentication. esbuild bundles local dependencies. fake-indexeddb is
used only for tests. Training rules, catalog parsing, target selection and nested
backup validation run in Kotlin.

## Local integration checks

After `:web:core:webTest`, run `npm ci --ignore-scripts && npm run build` in both
`web/server` and `web/app`. From `web/app`, run `npm test`, `npm run e2e` (screen
fixtures), then `npm run live` (production assets and the real API). The latter
uses installed Chrome and OpenSSL, an ephemeral certificate pinned in the test
browser, a random password and a disposable local server directory. Set
`FINAL_SHOTS` to capture the production screens. Set `LIVE_VIDEO=1` to require
actual playback after the video tap. CI checks the embed request without
contacting the video provider.

Run `npm run benchmark` separately to avoid contention. It times offline reload
to the visible resume button, then five consecutive taps through IndexedDB
commit and the timer appearing in the DOM. Both builds use the same 300-workout
Android fixture and Chrome CPU throttling at 4x and 6x. Only this benchmark
builds the old asm.js variant, in a disposable directory.
