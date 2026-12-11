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

- The owner has **0.2** (tag `v0.2`, schema 5). `main` has F1 and F2 for 0.3 (schema 6, versionCode 3).
- Screens G1 and G2 are finished on `antigravity/g1-g2-food-week` (pushed, merged with main at 535b620), reviewed only as screenshots with sample data.
- The integration task was **interrupted half-way**. It is in `~/Projects/badansazi-codex` on `codex/v03-integration`: uncommitted changes in about 22 files, some tests failing. Task text: `~/.cache/badansazi/v03-integration-task.md`. Codex session to resume: `01a26415-0236-77e1-b7bb-f5e50c3ad536`.

## Next steps for 0.3

1. Resume that Codex session: finish, all checks green, commit.
2. In the same or a fresh Codex run, test the signed release build on the emulator:
   - update from 0.1 and from 0.2, also in the middle of a session; every set, goal and photo stays; old backups restore;
   - food with a dairy allergy: no dairy in meals, alternatives or ingredients; training at 18:00 and 09:00; fasted and late training; referral state shows no number;
   - reminders with the clock moved: usual time 18:00 and 20:00, the missed reminder arrives once (evening or next morning), both actions work, nothing comes after training, in a pause or in quiet hours, and after a reboot it still works;
   - dark theme, 130% font, no button under the system bar, no crash in `adb logcat -b crash`.
3. Lead: merge, build with the permanent key, send the APK, tag `v0.3`, update TASKS.
4. Make a printable Persian sheet for the dietitian from `tools/food/review-sheet/dishes.md` (task L5).

Later: the download site and deployment on `body.levian.tech` (B6, L1), and the specialist's health review (L0), which is still needed before serious training.

## Tools

- Codex: `badansazi-codex <prompt-file> <out-file> [session-id]` (`BADANSAZI_CLONE` picks another clone). It runs sandboxed; the emulator needs adb access on localhost, so check that first.
- Antigravity: `agy --mode auto --continue -p "<prompt>"` in `~/badansazi-worker-b`. Tell it to run commands in the foreground and to commit before it ends.
- Two Gradle builds at once can break each other's cache; then run `clean` again.
- Emulator: `badansazi-emulator -camera-back emulated -camera-front emulated`; stop it with `adb emu kill`. Helpers: `~/.cache/badansazi/ui.py` and `flow.py`. Tap exact keypad coordinates, because a chip with the same number can be hit instead.
- Release: clean clone `~/Projects/badansazi-test` on `origin/main`, then `tools/release/build-release --previous-version-code 2 ...` with `JAVA_HOME`, `ANDROID_HOME`, `BADANSAZI_KEYSTORE_PROPERTIES` set and the JDK on `PATH`. Output: `/run/media/kian/Archive/badansazi-releases/`.

## Open question for the owner

Another session asked to connect this chat to agile and Telegram. The owner has not answered, so it is not connected.
