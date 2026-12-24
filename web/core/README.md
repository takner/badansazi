# Browser training core

Run `./gradlew :web:core:browserBundle` before building the app. Import
`createCore` from `web/core/index.mjs`. The entry point re-exports the self-contained
ES module in `build/dist/core.mjs`. The build uses the installed Node, npm and
Python 3. The version catalog pins the direct dependencies. Run
`./gradlew :web:core:webTest` for the shared suites, Android parity and browser
adapter tests. The Android reference trace and encrypted archive are generated
under the test task's build directory from synthetic records.

## App integration

- Use one instance per open app. Subscribe before routing. The first callback
  contains the current state. The returned function removes the listener.
- Wait for `sync.ready` before routing a fresh install to onboarding. The default
  adapter pulls on open and syncs after writes. Dispatch `sync` after login,
  reconnect and foregrounding. The shell owns login, export, erase, push,
  settings, media file packaging, timer feedback and Persian strings.
- Dispatch `refresh` on resume and clock changes to re-read deadlines. The
  foreground timer can count down from `endsAt`. Reopen on a time zone change.
- Dispatch `inspect` with a local ArrayBuffer and password. Only validated rows
  stay in the preview. Show the skipped photo count. Obtain confirmation and,
  for an existing workout, download the export before dispatching `restore`.
  Dispatch `cancelImport` on dismissal.
- `close()` releases the database. Reopen after a conflicting tab commits.
  A stale revision fails the write, leaving durable rows and the outbox intact.

## Wire and persistence

The sync port sends schema 6 column objects, SQLite integer booleans, ISO UTC
timestamps and UUID transaction IDs. Single-column keys are strings. A compound
key is the JSON string of its ordered primary-key values. `ActiveCursor` ownership
comes from the last writing device, including an explicit takeover with unchanged
cursor contents. Transactions are retried with their original IDs. SQL savepoints
protect repository operations. The outer transaction publishes its snapshot only
after IndexedDB commits the row delta, outbox and metadata together.

`generate.py` generates bindings from the Room schema and DAO annotations.
sql.js runs those queries in memory. Its asm.js build is deprecated upstream but
runs under a script policy that disallows dynamic evaluation and WebAssembly.
js-joda and its zone database implement java.time. fflate reads ZIP entries after
WebCrypto authentication. esbuild bundles local dependencies. fake-indexeddb is
used only for tests. Training rules, catalog parsing, target selection and nested
backup validation run in Kotlin.
