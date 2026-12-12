# Lead handoff (2026-12-11)

Read this first in a new lead chat, then only what the next step needs.

## Save the owner's Claude quota

The owner's weekly Claude limit is nearly used up. The workers run on their own accounts, the lead does not.

- Give a worker the whole chain in one task: build, self-review, emulator test, fixes. Ask for a report of at most 25 lines.
- Do not read full source files, logs or long diffs here. Read the report, the test totals and the few lines that carry risk.
- Do not drive the emulator from the lead chat. The worker does it and saves screenshots; look at two or three at most.
- Use a second, fresh Codex run as reviewer. The lead checks only: data survives an update, health and allergy filters, photo privacy, signing.
- One message to the owner per finished milestone.

## Where things stand

- **0.3 is built** (tag `v0.3`, schema 6, versionCode 3), signed with the permanent key (same certificate as 0.2). APK and `version.json`: `/run/media/kian/Archive/badansazi-releases/0.3/`.
- Codex review and emulator acceptance passed on 2026-12-12 (updates from 0.1 and 0.2, both old backups, dairy filter, reminders incl. reboot, dark + 130%, no crash). Not tested: the owner's real phone, which must not be touched by workers.

## Next steps

1. The owner installs `body-3.apk` over 0.2 and tries it in the gym.
2. L5: printable Persian sheet for the dietitian from `tools/food/review-sheet/dishes.md`.

Later: the download site and deployment on `body.levian.tech` (B6, L1), and the specialist's health review (L0), which is still needed before serious training.

## Tools

- Codex: `badansazi-codex <prompt-file> <out-file> [session-id]` (`BADANSAZI_CLONE` picks another clone). It runs sandboxed; the emulator needs adb access on localhost, so check that first.
- Antigravity: `agy --mode auto --continue -p "<prompt>"` in `~/badansazi-worker-b`. Tell it to run commands in the foreground and to commit before it ends.
- Two Gradle builds at once can break each other's cache; then run `clean` again.
- Emulator: `badansazi-emulator -camera-back emulated -camera-front emulated`; stop it with `adb emu kill`. Helpers: `~/.cache/badansazi/ui.py` and `flow.py`. Tap exact keypad coordinates, because a chip with the same number can be hit instead.
- Release: clean clone `~/Projects/badansazi-test` on `origin/main`, then `tools/release/build-release --previous-version-code 2 ...` with `JAVA_HOME`, `ANDROID_HOME`, `BADANSAZI_KEYSTORE_PROPERTIES` set and the JDK on `PATH`. Output: `/run/media/kian/Archive/badansazi-releases/`.

## Open question for the owner

Another session asked to connect this chat to agile and Telegram. The owner has not answered, so it is not connected.
