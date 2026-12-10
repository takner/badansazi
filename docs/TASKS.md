# Task board

Maintained by the lead. Status: `todo`, `doing`, `review`, `done`, `blocked`.
A task can start when everything in **Needs** is merged into `main`.

A = Codex, B = Antigravity, L = Lead with the owner.

## Phase 1: one real gym session

**First installable APK** (stage 1 in the owner's PRD) is delivered before the rest of P1:
Upper A only, with health screening, one-tap logging, timer, resume and backup. Build
Upper A end to end first; the other three sessions are data plus tests on top of it.

| ID | Task | PRD | Needs | Status |
|---|---|---|---|---|
| A1 | Gradle project, module graph, contract types, fakes, CI | section 3, CONTRACTS | - | done |
| B1 | ~~HTML prototype~~ dropped: the owner wants the real app only | - | - | dropped |
| A2 | Catalog, health rules, no-floor filter, planner, substitutes | HLT, CAT-01..04, CAT-07, PLN-01..05, 9.6, 9.7 | A1 | done |
| B2 | Design system in Compose: theme, RTL, digits, load label, buttons, timer | SES-06, section 12 | A1 | doing |
| A3 | Media pipeline and source records for 40 exercises | CAT-05, CAT-06, section 13 | A1 | todo |
| B3 | Onboarding, health, equipment, home, session preview | ONB, HLT, PLN | B2 | todo |
| A4 | Room schema, session controller, crash-safe state, prefill, pain return | SES, PRG-05, 9.6, section 11 | A2 | doing |
| B4 | Active session, cluster flow, pain sheet, substitute sheet, summary | SES, TMR | B2 | doing |
| A5 | Timer service, sound and vibration, permission fallback | TMR | A4 | doing |
| B5 | Exercise page, history, settings, backup and update screens | CAT-07, SES-10, BAK, UPD | B3 | todo |
| A6 | Encrypted backup, restore, migration tests | BAK | A4 | todo |
| B6 | Static download site and `version.json` example | WEB-01, WEB-02, WEB-04 | - | todo |
| A7 | Update check, download, SHA-256, installer handoff, release script | UPD, WEB-02 | A1 | todo |
| A8 | Switch `app/di` from fakes to real implementations, end-to-end tests | all P1 | A2-A7, B3-B5 | todo |
| L0 | Specialist reviews health questions, table 9.7 and movement tags | HLT-04, HLT-10, 9.7 | - | todo |
| L1 | Signing key, Traefik route and certificate, deploy the site | UPD-04, WEB-03 | B6, A7 | todo |
| L2 | Gym test with the owner in airplane mode | section 15, P1 | A8, L0, L1 | todo |

Everything before the first installable APK comes first.
Order for Codex: A1, A2, A4, A5, A3 (Upper A exercises first), A6, A8, A7.
Order for Antigravity: B2, B4, B3, B5, B6.

## Notes per task

**A1.** Keep it small. Wrapper, version catalog, five modules, contract types, fakes with
synthetic data, one placeholder screen. CI runs `test lint assembleDebug`. Done when the
debug APK builds from a clean clone and Worker B can pick a fake state in a debug menu.
State the chosen `compileSdk` and `targetSdk` and why. The signing config reads an external
`keystore.properties`, and a missing file must not break debug builds.

**A2.** Filters run before anything else. Test every movement limit, every health
condition in all three answer states (yes, no, unknown), every pair of conditions and every missing-equipment item against all sessions and substitute lists.
PRD example J and the owner's case
(no cable machine + overhead limit) are tests. `health_rules.json` keeps `reviewStatus: UNREVIEWED`.

**A3.** The owner's PRD requires media that shows the full movement path, with a license to
bundle it. Two-frame animations do not meet that, so mark them `releaseReady=false` and build
the pipeline so licensed files can replace them without code changes. Start with the Upper A
exercises. The owner accepted two-frame animations for the first gym test (2026-12-10), so
missing licensed media does not block L2. Temporary source: `yuhonas/free-exercise-db` only. Look at each image pair and confirm it
shows the right movement; matching by name is not enough. Deliver a contact sheet so the
owner can check all 40. No exact name match was found for `machine_lateral_raise` and
`hanging_knee_raise`: use the placeholder unless an image truly fits, and report it.

**A4.** Write the transaction and recovery tests first. The contract guarantees at the end
of `CONTRACTS.md` are the acceptance list. Test a double tap, undo across a cluster, and
real process death.

**A7.** The network code may do exactly two things: GET `version.json` and GET the APK,
both from `body.levian.tech` over HTTPS. Refuse an `apkUrl` on any other host.

**B1 (dropped).** The branch `antigravity/b1-workout-prototype` stays as a visual reference
and is not merged. The lead chose **Direction A** for the active session: weight and reps in
two full-width rows with large numbers, quiet dark and light surfaces, orange for the current
state. Change one thing: the empty space in the middle goes to the exercise animation.

**B2.** Bundle Vazirmatn from the B1 branch (`design/prototype/fonts/`, with `OFL.txt`) until
the owner provides Dana. Check screens with screenshot tests on the JVM; there is no emulator.

**B4.** The most important screen. Time it: an unchanged set is one tap. Check it with the
phone in one hand and with the screen at full brightness outdoors, if you can.

**B6.** No third-party requests, cookies or forms, and it works without JavaScript.
`noindex`. Use placeholder values for version and hash; the release script fills them.
Do not add server or Traefik configuration.

## Waiting for the owner

1. PRD section 16, mainly Q2 (which machines the gym has). Q1 (buying licensed animations)
   is decided after the first gym test.
   The defaults apply until answered.
2. A specialist to review the health content (Q5, task L0). Building continues without it, but
   the first real gym test does not start until it is done. The sheet to hand over is
   `docs/review/health-review-fa.pdf`. Its last page is personal: never commit a filled copy.
3. The Dana font files and a license that allows bundling them in the app.
4. How apps are deployed on the server, needed for L1 only.

## Later phases

P2 (progression, goals, photos, streak, notifications), P3 (nutrition) and P4 (optional AI)
are broken into tasks after L2, using what the gym test teaches us.
