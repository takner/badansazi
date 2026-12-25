# Lead handoff (2026-12-24)

Read this first in a new lead chat, then only what the next step needs.

## Save the owner's Claude quota

The owner's weekly Claude limit is nearly used up. The workers run on their own accounts, the lead does not.

- Give a worker the whole chain in one task: build, self-review, emulator test, fixes. Ask for a report of at most 25 lines.
- Do not read full source files, logs or long diffs here. Read the report, the test totals and the few lines that carry risk.
- Do not drive the emulator from the lead chat. The worker does it and saves screenshots; look at two or three at most.
- Use a second, fresh Codex run as reviewer. The lead checks only: data survives an update, health and allergy filters, photo privacy, signing.
- One message to the owner per finished milestone.

## Where things stand

- **0.5 is built** (tag `v0.5`, schema 6, versionCode 5), signed with the permanent key. APK and `version.json`: `/run/media/kian/Archive/badansazi-releases/0.5/`.
- 0.4 was made by the owner (branch `owner/v04-design`). The owner's decisions are listed at the top of `docs/PRD.md`: 3 simple sets, start photo suggested but optional, offline animation first, video only on tap.
- Accepted on the emulator on 2026-12-24: updates from 0.3 and 0.4 with an active session, 0.3 backup, camera denial, airplane mode, reminders, video playback, 360x800 dp. Not tested: a real phone, which workers must never touch.

- **The web app, phase 1, is live** on `body.levian.tech` since 2026-12-24 (tasks W1 to W4, design in `docs/WEB.md`): login, training, rest timer, history, import of an encrypted Android backup. The same Kotlin rules run in the browser. Not tested: a real phone, live push delivery.
- **After the first real workout (M5), live since 2026-12-25**: visits of about an hour, rest by effort, 4 kg steps, kept swaps, a weekly free day, explicit load reductions after pain, a deload or a gap. Rules: last section of `docs/MUSCLES.md`. The real visit length and a physical phone are still to be confirmed by the owner's training.
- The Android app stays the fallback until the owner has tried the web app in the gym. The two do not sync: a backup import replaces the web data.

## Next steps

1. The owner sets the password, installs the web app on the phone, imports the Android backup and trains with it.
2. W5 (goals, food, week, reminders) and W6 (AI access) start only after the owner says so.
3. L5: printable Persian sheet for the dietitian from `tools/food/review-sheet/dishes.md`.
4. Small open points: a strength goal set from cluster loads can look stalled; the 25 minute label of the short session is optimistic now that it has 3x3 sets; the 12 new exercises have no animation; `hanging_leg_raise` has no checked video.

Low findings of the web review, still open: a clock moved back shows a negative duration in history (`History.tsx`), a blocked local deletion shows a connection error (`Settings.tsx`), the app title wraps by one letter at 360 px and 130% text (`Plan.tsx`).

Later: the specialist's health review (L0), which now also covers the tags of the 12 new exercises and is still needed before serious training.

## Tools

- Codex: `badansazi-codex <prompt-file> <out-file> [session-id]` (`BADANSAZI_CLONE` picks another clone). It runs sandboxed; the emulator needs adb access on localhost, so check that first.
- Antigravity: `agy --mode auto --continue -p "<prompt>"` in `~/badansazi-worker-b`. Tell it to run commands in the foreground and to commit before it ends.
- Two Gradle builds at once can break each other's cache; then run `clean` again.
- Emulator: `badansazi-emulator -camera-back emulated -camera-front emulated`; stop it with `adb emu kill`. Helpers: `~/.cache/badansazi/ui.py` and `flow.py`. Tap exact keypad coordinates, because a chip with the same number can be hit instead.
- Release: clean clone `~/Projects/badansazi-test` on `origin/main`, then `tools/release/build-release --previous-version-code 5 ...` with `JAVA_HOME`, `ANDROID_HOME`, `BADANSAZI_KEYSTORE_PROPERTIES` set and the JDK on `PATH`. Output: `/run/media/kian/Archive/badansazi-releases/`.

- Web release: build and smoke test the image as in `web/deploy/README.md` from a clean `git archive`, load it on the server under its commit tag, change the tag in the override file there and run `docker compose up -d --no-build --wait`. The previous image stays for a rollback. Only the lead does this, and server details never enter this public repository. The password is set by the owner alone.
- `web/app` tests: `npm run live` takes over 3 minutes; run it beside the server tests.

## Open question for the owner

Another session asked to connect this chat to agile and Telegram. The owner has not answered, so it is not connected.
