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
| B2 | Design system in Compose: theme, RTL, digits, load label, buttons, timer | SES-06, section 12 | A1 | done |
| A3 | Media pipeline and source records for 40 exercises | CAT-05, CAT-06, section 13 | A1 | done |
| B3 | Onboarding, health, equipment, home, session preview | ONB, HLT, PLN | B2 | done |
| A4 | Room schema, session controller, crash-safe state, prefill, pain return | SES, PRG-05, 9.6, section 11 | A2 | done |
| B4 | Active session, cluster flow, pain sheet, substitute sheet, summary | SES, TMR | B2 | done |
| A5 | Timer service, sound and vibration, permission fallback | TMR | A4 | done |
| B5 | Exercise page, history, settings, backup and update screens | CAT-07, SES-10, BAK, UPD | B3 | done |
| A6 | Encrypted backup, restore, migration tests | BAK | A4 | done |
| B6 | Static download site and `version.json` example | WEB-01, WEB-02, WEB-04 | - | todo |
| A7 | Update check, download, SHA-256, installer handoff, release script | UPD, WEB-02 | A1 | done |
| A8 | Switch `app/di` from fakes to real implementations, end-to-end tests | all P1 | A2-A7, B3-B5 | done |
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

**A3.** The owner decided on 2026-12-10 that GPT makes the animations. Worker A creates original
looping animations that show the full movement path; nothing is copied from existing images,
videos or characters. First a pilot of three exercises, then all 40 after the lead approves the
look. Deliver a frame-by-frame contact sheet per exercise. The lead checks the form against the
catalog cues before `releaseReady=true`. A wrong form is worse than a placeholder. This runs in
its own clone beside Worker A's other tasks and only touches `tools/media/**` and the media assets.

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

1. PRD section 16, mainly Q2 (which machines the gym has). The defaults apply until answered.
2. A specialist to review the health content (Q5, task L0). Building continues without it, but
   the first real gym test does not start until it is done. The sheet to hand over is
   `docs/review/health-review-fa.pdf`. Its last page is personal: never commit a filled copy.
3. The Dana font files and a license that allows bundling them in the app.
4. How apps are deployed on the server, needed for L1 only.

## Later phases

| ID | Task | PRD | Needs | Status |
|---|---|---|---|---|
| C1 | Progression engine: next-load suggestions, repeated drops, deload | PRG | A4 | done |
| D1 | C1 on schema 4, then contracts and fakes for goal, photos, focus | GOL, PHO, PLN-06, CONTRACTS 0.2 | C1 | done |
| D2 | Goal report, measurements, photo storage, muscle focus in the plan | GOL, PHO, PLN-06, 9.5, 9.8 | D1 | done |
| E1 | Texts and choices for suggestions, goal screens, measurements | PRG, GOL | D1 | done |
| E2 | Camera with ghost overlay, gallery, comparison, focus choice | PHO | D1 | done |
| L3 | Upgrade test from 0.1 and signed release 0.2 | UPD-04 | D2, E1, E2 | done |
| F1 | Contracts and fakes for food, streak and reminders | CONTRACTS 0.3 | L3 | done |
| F2 | `foods.json` with sources, food rules, streak, pauses, reminders | NUT, STK, NTF, 9.9, 9.10 | F1 | done |
| G1 | Food setup, today's meals, choices, meal log | NUT | F1 | done |
| G2 | Streak on home, pauses, reminder settings, moving a session | STK, NTF | F1 | done |
| L4 | Update test from 0.1 and 0.2, signed release 0.3 | UPD-04 | F2, G1, G2 | done |
| L5 | A dietitian reviews dishes, portions and referral texts | NUT-06 | F2 | todo |
| O1 | Owner's 0.4: new design, simple 3-set plan, 12 exercises, start photo, video | PRD owner decisions 2026-12-24 | L4 | done |
| H1 | 0.5: cluster leftovers, first load, optional photo, set screen, offline media, health tags | PRD owner decisions 2026-12-24 | O1 | done |
| L6 | Update test from 0.3 and 0.4, signed release 0.5 | UPD-04 | H1 | done |
| W1 | Training rules and storage logic in the browser, backup import | WEB.md | L6 | done |
| W2 | Server: login, sync, push, backup, container | WEB.md | L6 | done |
| W3 | Persian PWA screens, offline and sync client | WEB.md | W1 | done |
| W4 | Review, phone-size browser test, install on the server | WEB.md | W1, W2, W3 | done |
| W5 | Web goals, food, week and reminders | WEB.md | W4 | todo |
| W6 | AI access to the data, read only first | WEB.md | W5 | todo |
| M1 | Muscles, priorities, day plan, 41 exercises, 17 equipment types, schema 7, server and browser core | MUSCLES.md | W4 | done |
| M2 | Pictures: new figure, 53 more animations, posters, base picture of all muscles | MUSCLES.md | W4 | done |
| M3 | New design and screens for the web app | MUSCLES.md | W4 | done |
| M4 | Join, fresh review, phone-size test, update the live site | MUSCLES.md | M1, M2, M3 | done |
| M5 | Changes after the first real workout: shorter visits, rest by effort, 4 kg steps, kept swaps, weekly free day | MUSCLES.md | M4 | done |
| M6 | Upper chest with dumbbells, front and side shoulders with dumbbells and cables, owner's decisions of 2026-12-25 | MUSCLES.md | M5 | done |
| M7 | Weekly program by muscle: five choices each, last choice and last best shown | MUSCLES.md | M6 | done |
| M8 | Hand-added lifts survive switching a muscle on, true reason for an empty place | MUSCLES.md | M7 | doing |

Version 0.1 was delivered to the owner on 2026-12-11 (tag `v0.1`, database schema 3). From now on
every release must install over it without losing data. The owner chose photos and goals as the
next step (0.2, delivered the same day, tag `v0.2`, schema 5), then nutrition and reminders together
(0.3). The download site follows.
