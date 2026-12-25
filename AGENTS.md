# Team rules

Personal, offline-first Android gym app (Kotlin, Jetpack Compose, Persian RTL).
Read in this order: this file, `docs/OWNER-PRD.md`, `docs/PRD.md`, `docs/CONTRACTS.md`,
`docs/TASKS.md`.

`docs/OWNER-PRD.md` is the owner's own PRD (text of `Badansazi-PRD.docx`) and always wins.
`docs/PRD.md` is the detailed, testable spec derived from it. Report any conflict you find.
For the rest: PRD decides *what* the product does, CONTRACTS decides the
*interfaces between workers*, TASKS decides *who does what and when*.

## Roles

| Role | Who | Owns |
|---|---|---|
| Owner | The human, speaks Persian | Product decisions, gym testing, secrets, signing key |
| Lead | Claude | `AGENTS.md`, `docs/**`, starting the workers, reviews, pull requests, merging, deployment files |
| Worker A | Codex | `web/**` (since 2026-12-24), Gradle root files, `core/**`, `tools/**`, `.github/**`, `app/src/**/platform/**`, `app/src/**/di/**` |
| Worker B | Antigravity | `app/src/**/ui/**`, `app/src/main/res/**`, `design/**` |

Change only paths you own. If you need something elsewhere, say so in your PR
under **Needs from others** and use a fake until it lands. `AndroidManifest.xml`
and `app/build.gradle.kts` belong to Worker A; Worker B requests changes there.

## Workflow

1. Work in your own clone, never in another worker's folder.
2. Take the next task assigned to you in `docs/TASKS.md` whose dependencies are merged.
3. Branch from fresh `main`: `codex/<task-id>-<slug>` or `antigravity/<task-id>-<slug>`.
4. One task, one PR. Workers never push to `main` and never force-push.
5. Commit on your branch and end with a report in the template below, then stop. The lead
   pushes the branch, opens the PR, reviews it and merges it once the checks pass. The owner
   delegated merging to the lead on 2026-12-10.
6. Do not edit `docs/TASKS.md`; the lead updates status.
7. The lead starts the workers from the command line and is their only contact. Never wait for
   the owner: put questions in the report, choose the cautious default and continue.
8. The JDK is in `~/.local/opt/jdk-21` and the Android SDK in `~/Android/Sdk`. Set `JAVA_HOME`
   and `ANDROID_HOME` to them. The owner approved these, missing SDK platform and build-tools
   packages, and project libraries. Anything else (emulator images, system packages) needs the
   lead to ask first.

Report, also used as the PR description:

```
Task: <id>
PRD requirements covered: <ids>
What changed:
How I verified it: <exact commands and their real result>
Not done / not verified:
Needs from others:
```

Never write that something works unless you ran it. "Could not test on a device"
is a fine answer; a guess presented as a result is not.

## Product rules that must not be broken

- No exercise, warm-up or substitute may need contact with the gym floor. Benches are fine.
  Floor moves exist only in the web app's separate home part (owner's decision, 2026-12-24).
- The web app never offers a move marked `careful` (deadlifts, free barbell work, dips and the others in
  `docs/MUSCLES.md`, owner's decision, 2026-12-24). Treat it as a hard filter like the health filters.
- Health filters are hard filters and apply to substitutes too. Never weaken or bypass
  one to make a plan fit. If nothing is left, show an honest empty state.
- A disease name never selects a "suitable" exercise. The owner's explicit movement limits do.
  Unanswered or unknown health questions stay on the cautious side (PRD HLT-07 to HLT-09).
- The app never derives a personal protein or calorie target from body weight.
- Pain is never recorded as "heavy".
- Core training works in airplane mode and survives process death.
- No AI API, analytics or ads. In the Android app, photos and health data never leave the phone.
- Web app (owner's decision, 2026-12-24): training and health data go to the owner's own server at
  `body.levian.tech` and nowhere else. Body photos stay off the server until the owner decides.
  `docs/WEB.md` has the rules. The training and health rules exist once, in Kotlin.
- Never claim muscle gain from a photo, and never shame the owner's body or food.
- Do not invent YouTube ids, licenses, citations or test results. An exercise without a
  checked video uses the search link.
- Exercise media comes only from sources the PRD allows, with a source record for each file.

## Engineering rules

- `core/model` and `core/engine` are pure Kotlin with no Android imports.
- The engine is deterministic: pass the clock in, no randomness, no I/O.
- Tunable training numbers live in one config object, not scattered through code.
- The UI holds no training logic. It renders state and sends actions.
- All user-facing text is Persian, in `strings.xml` or returned as a typed reason that the
  UI translates. Weights are stored as integer grams, times as UTC instants.
- Every Room schema change needs a migration and a migration test. Destructive
  migration is forbidden.
- Versions live in `gradle/libs.versions.toml`. Use current stable releases and check
  them against official sources rather than memory.
- Keep dependencies few. Explain each new one in the PR.

## Security and privacy

- Never commit keystores, passwords, tokens, server credentials or `local.properties`.
- Never commit the owner's measurements, health data or photos. The weight and height already
  in the owner's PRD are the only exception; do not copy them anywhere. Fixtures are synthetic.
- Do not connect to the server. Deployment is done by the lead with the owner. This repository is
  public: no server addresses, paths or names of other apps in it.
- Do not install system tools or download large SDKs beyond workflow rule 8.

## Definition of done

- Acceptance criteria of the listed PRD ids are met.
- `./gradlew test lint assembleDebug` passes, once the Gradle project exists.
- New engine rules have unit tests, including the edge cases in the PRD.
- UI was checked in RTL, light and dark theme, and 130% font size, with screenshots in the PR.

Write code, commits and PRs in English. Talk to the owner in simple Persian.
