# Web app (PWA), phase 1

The owner asked for this on 2026-12-24: install once from `body.levian.tech`, get updates without a
cable, keep the data on the owner's own server, and let AIs work on it later. The Android app stays
as it is until the owner has used the web app in the gym. This file wins over older text in PRD and
CONTRACTS for the web app only.

This repository is public. Never write server addresses, user names, paths or other apps of the
server here. Fixtures are synthetic.

## Parts

| Path | What | Tools |
|---|---|---|
| `web/core` (`:web:core`) | The existing training rules and storage logic, compiled for the browser | Kotlin/JS |
| `web/app` | Persian RTL screens, service worker, IndexedDB, sync client | TypeScript, React, Vite |
| `web/server` | Login, sync, push, daily backup, static files | TypeScript, Node LTS, SQLite |
| `web/deploy` | Dockerfile and a compose file with placeholders only | Docker |

### One source for the rules

`web/core` compiles the same source files as Android: all of `core/model` and `core/engine`, and the
logic of `core/data`. No rule, number, health filter or catalog entry may be copied or rewritten in
TypeScript. Missing JVM classes get a thin shim in `web/core` (for example `java.time` over js-joda and
no-op Room annotations). Where a `core/data` file mixes logic with Android, split it without changing
behaviour. All Android tests must stay green, and the engine and storage tests also run in JS.

The browser holds all rows in memory behind the DAO interfaces. One user action is one transaction: it
is applied completely and saved to IndexedDB together with its outbox entry, or not at all. The screen
shows a set as saved only after IndexedDB has confirmed it.

New automatic ids are `max(lastId + 1, epochMillis * 1000 + deviceNumber)` with `deviceNumber` 0..999,
because existing queries use the id as time order. They stay below 2^53.

## Sync

JSON over HTTPS, same origin, login cookie required.

`POST /api/sync`
request `{deviceId, schema, cursor, transactions: [{id, at, changes: [{table, key, row | null}]}]}`
answer `{applied: [transactionId], cursor, more, changes: [{seq, table, key, row | null, deviceId}]}`

- The table names and rows are those of the encrypted Android backup (schema 7), without `Photo`,
  `PhotoPart`, `PhotoThumb` and `ReminderSent`. The server refuses unknown tables and oversized bodies.
- `id` is a UUID. The server applies a transaction once, all or nothing, in the order received. Sending it
  again returns it as applied.
- The server keeps the current rows and an append-only log. The last write wins for one key, and no
  set of a different key is ever dropped.
- A client with a newer schema than the server gets 409 and keeps its outbox.
- One device trains at a time. If another device holds the active session, show that and offer
  «ادامه روی این دستگاه». Sets that the first device logged offline still arrive as history.
- A new device pulls everything before onboarding. If it was never synced and is offline, it says so.
- After 401, keep the outbox and show the login banner. The rules below still apply.

### When a connection is needed

- After the first sync, a device can start a visit and log sets offline. The device holding the visit
  can edit it and finish it offline, even after expiry. Once any device sees twelve hours of inactivity,
  it saves that fact with the visit. Changing the clock cannot reopen it.
- Taking over requires a connection so the two devices agree on who can continue. Finishing, editing,
  deleting a set or correcting pain on another device's visit also requires a connection, even if it
  expired. After a visit closes, corrections and deletions require a connection on every device.
  Pull first and submit the change against the same server cursor. If that cannot be done, return
  `NEEDS_CONNECTION` without queuing the action. Sets already logged offline still arrive as history.
  Recalculate the visit's end and completion from the entries. A late pain report belongs to one set.
- A restore always requires a connection, including first setup, because it replaces the entire account.
  An offline confirmation returns `NEEDS_CONNECTION`. The client never queues a restore.

Other calls: `POST /api/login`, `POST /api/logout`, `GET /api/me`, `POST|DELETE /api/push/subscription`,
`PUT|DELETE /api/timer`, `GET /api/export`, `POST /api/erase` (asks for the password again and removes
rows, log and server backups), `GET /healthz` (no data).

## Login and security

- One owner, no sign-up page. The password is set only on the server by an interactive command that reads
  it hidden from the terminal, at least 12 characters. Until then login answers "not set up".
- Store a scrypt or argon2id hash. Setting a password ends all logins. Login tokens are random, stored
  hashed, valid 180 days, renewed on use.
- Cookie `__Host-`, `Secure`, `HttpOnly`, `SameSite=Strict`. Check `Origin` on every write.
- Limit login attempts per address and in total without locking the owner out for good.
- Strict CSP, HSTS, `nosniff`, `frame-ancestors 'none'`, `noindex`. API answers are `no-store`, and the
  service worker never caches `/api`.
- Never log bodies, health answers, passwords or tokens.
- Push endpoints are accepted only from the known browser push services over HTTPS.
- The container runs as a normal user with a read-only file system, no added privileges and memory limits.

## Backup and import

- The server makes a consistent copy every day and keeps 14. The owner can download all rows as JSON.
- The encrypted Android backup is opened in the browser. The file and its password are never uploaded.
  Existing checks (`BackupValidation`, hashes, schema 1 to 7) apply. Tables without a screen in phase 1
  are imported and kept. Photos are skipped, and the page says how many.
- Require confirmation. Send pending changes first. If there is training, home, pain, body or food
  history, download an export and pass its revision with the confirmation. An empty account needs no export.
- Send `restore: {id, revision}` on each upload part. The server stages parts and checks the confirmed
  revision under the same write lock as the final replacement. A mismatch returns 409
  `restore_outdated`. Show `EXPORT_OUTDATED` and require a fresh export and confirmation.
- Install only the accepted server log. If the final reply is lost, ask about the same ID with an empty
  transaction list, including after restart. Only the receipt reference persists locally.
  Discard destructive imports still queued by the previous release and show the notice.

## Timer

- In the foreground: countdown from the saved end time, sound and vibration by setting, screen kept on
  during a session where the browser allows it.
- Permission for notifications is asked only after a tap. When online, the server sends a push at the
  end time with a neutral text and no health or exercise data. Adjust, skip, undo and finish cancel it.
- Say plainly in the app that without internet and with the screen off the alert may not come.

## Screens in phase 1

The look, the screens and the day plan are replaced by `docs/MUSCLES.md`.

Login, onboarding and health questions, equipment, home, preview, active session (warm-up, sets, undo,
edit, swap, skip, pain, finishing an imported cluster), rest timer, summary, history, exercise details,
settings (theme, sound, vibration, notifications, sync state, import, export, erase, logout).

- Follow the owner's 0.5 design: tokens from `ui/theme`, texts from `strings.xml` (generated, not
  retyped), screenshots in `app/src/test/screenshots` as reference.
- 360x800 at 100%: name, weight, reps and the three ratings fully visible. 130% text works.
- RTL, light, dark and automatic. Persian digits and keyboard input.
- Offline animations are cached with their source records. YouTube loads only after a tap, and nothing is
  requested from it before.
- No start photo, goals, food, week or reminder screens yet. Do not show dead buttons for them.

## Not in phase 1

Body photos on the server (the owner decides separately), goals, food, week, reminders, AI access.
