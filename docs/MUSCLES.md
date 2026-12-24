# Muscle-first training and the new look (web app)

The owner asked for this on 2026-12-24: a completely new, modern design, a picture for every exercise, a
base picture that shows every muscle, priorities per muscle, and a day plan that lists muscles with two or
three exercises each to choose from. For the web app this file wins over PLN-01, PLN-04, section 7 and
section 9.5 of the PRD and over "Screens" in `docs/WEB.md`. All other rules stay, above all the health
filters, the ban on floor contact, load progression, pain handling and sync.

The Android app is not released in this work. It keeps its four-day split, and its plans must stay
identical. Prove that with a golden test over the old catalog.

## Muscles

`BodyMuscle` is a new enum in `core/model`. The old `Muscle` stays for the Android split, goals and food.

| Level | Muscles, Persian name |
|---|---|
| 1 | `FRONT_DELT` سرشانهٔ جلو, `SIDE_DELT` سرشانهٔ میانی, `REAR_DELT` سرشانهٔ پشت, `UPPER_CHEST` بالاسینه |
| 2 | `TRICEPS` پشت‌بازو, `INNER_ARM` داخل بازو, `UPPER_ABS` شکم, `KNEE_QUADS` عضلات دور زانو |
| 3 | `LATS` زیربغل, `UPPER_BACK` کمر (میان‌پشت), `LOWER_BACK` فیلهٔ کمر, `LOWER_ABS` زیرشکم, `BICEPS` جلوبازو, `CHEST` سینه |
| 4 | `TRAPS` کول, `OBLIQUES` پهلو, `FOREARMS` ساعد, `QUADS` جلوران, `HAMSTRINGS` پشت‌ران, `GLUTES` باسن, `CALVES` ساق |

These are the default priorities. Tapping a muscle changes its level, and «برگشت به پیش‌فرض» restores all.
Write "default priorities" in code, commits and tests, never a statement about the owner's body.

## Catalog

New catalog fields: `muscle` (one `BodyMuscle`, trained directly) and `helpers` (set, trained partly).

| Exercise | muscle | helpers |
|---|---|---|
| barbell_bench_press, dumbbell_bench_press, machine_chest_press, dip | CHEST | FRONT_DELT, TRICEPS |
| pec_deck_fly | CHEST | FRONT_DELT |
| incline_dumbbell_press, smith_incline_press | UPPER_CHEST | FRONT_DELT, TRICEPS |
| seated_dumbbell_shoulder_press, machine_shoulder_press | FRONT_DELT | SIDE_DELT, TRICEPS |
| dumbbell_lateral_raise, machine_lateral_raise | SIDE_DELT | |
| face_pull, reverse_pec_deck | REAR_DELT | UPPER_BACK |
| chest_supported_row | UPPER_BACK | LATS, REAR_DELT, BICEPS |
| seated_cable_row | UPPER_BACK | LATS, BICEPS |
| one_arm_dumbbell_row, lat_pulldown, pull_up | LATS | UPPER_BACK, BICEPS |
| straight_arm_pulldown | LATS | |
| the five triceps exercises | TRICEPS | |
| dumbbell_curl, cable_curl, barbell_curl, incline_dumbbell_curl | BICEPS | INNER_ARM |
| hammer_curl | BICEPS | INNER_ARM, FOREARMS |
| hanging_knee_raise, hanging_leg_raise, captains_chair_knee_raise | LOWER_ABS | UPPER_ABS |
| pallof_press | OBLIQUES | UPPER_ABS |
| barbell_back_squat, hack_squat, goblet_squat, bulgarian_split_squat | QUADS | GLUTES, KNEE_QUADS |
| leg_press | QUADS | GLUTES, KNEE_QUADS |
| dumbbell_step_up | KNEE_QUADS | QUADS, GLUTES |
| leg_extension | KNEE_QUADS | QUADS |
| seated_leg_curl, lying_leg_curl | HAMSTRINGS | |
| romanian_deadlift, dumbbell_romanian_deadlift | HAMSTRINGS | GLUTES, LOWER_BACK |
| barbell_deadlift | LOWER_BACK | GLUTES, HAMSTRINGS, TRAPS |
| back_extension_45 | LOWER_BACK | GLUTES, HAMSTRINGS |
| cable_pull_through | GLUTES | HAMSTRINGS |
| cable_glute_kickback | GLUTES | |
| the four calf exercises | CALVES | |

New exercises. They use only equipment types that exist today, so gyms already saved keep working. The tags
follow the most cautious similar exercise and are `UNREVIEWED` like the others (L0). Do not remove a tag. If
a tag is missing in your view, add it and say so.

| id | Persian name | muscle (helpers) | equipment | load, reps | tags |
|---|---|---|---|---|---|
| incline_dumbbell_fly | قفسهٔ بالاسینه دمبل | UPPER_CHEST (FRONT_DELT) | dumbbell, bench | per hand, 10-15 | SHOULDER_EXTENSION |
| low_to_high_cable_fly | کراس‌اور تک‌دست از پایین به بالا | UPPER_CHEST (FRONT_DELT) | cable | stack, 12-15 | |
| dumbbell_front_raise | نشر جلو دمبل | FRONT_DELT | dumbbell | per hand, 12-15 | |
| cable_front_raise | نشر جلو سیم‌کش | FRONT_DELT | cable | stack, 12-15 | |
| cable_lateral_raise | نشر جانب سیم‌کش تک‌دست | SIDE_DELT | cable | stack, 12-15 | |
| chest_supported_rear_delt_raise | نشر خم دمبل با تکیه روی نیمکت | REAR_DELT (UPPER_BACK) | dumbbell, bench | per hand, 12-15 | |
| seated_concentration_curl | جلوبازو تمرکزی نشسته | INNER_ARM (BICEPS) | dumbbell, bench | one dumbbell, 10-15 | |
| incline_bench_preacher_curl | جلوبازو لاری دمبل روی پشتی نیمکت | INNER_ARM (BICEPS) | dumbbell, bench | one dumbbell, 10-15 | |
| high_cable_curl | جلوبازو سیم‌کش تک‌دست از بالا | INNER_ARM (BICEPS) | cable | stack, 12-15 | |
| standing_cable_crunch | کرانچ سیم‌کش ایستاده | UPPER_ABS (LOWER_ABS) | cable | stack, 12-15 | SPINAL_FLEXION |
| seated_cable_crunch | کرانچ سیم‌کش نشسته روی نیمکت | UPPER_ABS (LOWER_ABS) | cable, bench | stack, 12-15 | SPINAL_FLEXION |
| cable_terminal_knee_extension | صاف‌کردن زانو ایستاده با سیم‌کش | KNEE_QUADS | cable | stack, 12-15 | |
| dumbbell_good_morning | سلام ژاپنی با دمبل | LOWER_BACK (HAMSTRINGS, GLUTES) | dumbbell | one dumbbell, 10-12 | HIP_HINGE, AXIAL, HIGH_BRACING |
| standing_cable_woodchop | چرخش تنه با سیم‌کش ایستاده | OBLIQUES (UPPER_ABS) | cable | stack, 10-15 | SPINAL_FLEXION |
| dumbbell_side_bend | خم‌شدن به پهلو با دمبل | OBLIQUES | dumbbell | one dumbbell, 12-15 | SPINAL_FLEXION, GRIP |
| standing_cable_hip_abduction | بازکردن پا به پهلو با سیم‌کش | GLUTES | cable | stack, 12-15 | HIP_HINGE |
| dumbbell_shrug | شراگ دمبل | TRAPS (FOREARMS) | dumbbell | per hand, 10-15 | AXIAL, GRIP |
| barbell_shrug | شراگ هالتر | TRAPS (FOREARMS) | barbell | total, 10-15 | AXIAL, GRIP |
| cable_shrug | شراگ سیم‌کش | TRAPS (FOREARMS) | cable | stack, 12-15 | AXIAL, GRIP |
| seated_dumbbell_wrist_curl | ساعد دمبل نشسته | FOREARMS | dumbbell, bench | per hand, 12-15 | GRIP |
| seated_dumbbell_reverse_wrist_curl | ساعد دمبل برعکس نشسته | FOREARMS | dumbbell, bench | per hand, 12-15 | GRIP |
| barbell_reverse_curl | جلوبازو هالتر مچ‌برعکس | FOREARMS (BICEPS) | barbell | total, 10-15 | GRIP |

All stand, sit or lie on a bench. Each needs two short Persian cues, and a YouTube id only if you opened and
checked it, else the search link. The old split never offers a new exercise, not even as a substitute.

## Day plan (engine, pure Kotlin, clock passed in)

All numbers below live in `EngineConfig`.

1. **What was done.** Count working sets that were really done, from every closed session, also old split
   sessions and imported ones. A set counts 1 for `muscle` and 0.5 for each helper. Count in half sets.
2. **When.** For each muscle: calendar days since its last direct working set, in the current time zone.
   For the whole body: days since the last session with a working set. A date in the future counts as today.
3. **Recovery.** A muscle is ready 2 days after a day with at least 2 direct sets. Abs, obliques, calves
   and forearms are ready after 1 day.
4. **Need.** Weekly target by level: 10, 8, 6, 4 sets in the last 7 days. Need = missing share of the
   target times the level weight (start with 4, 3, 2, 1). Equal need: the longer unused one, then enum order.
5. **Choice.** The 7 ready muscles with the highest need (3 in the short version). Never fill up with
   muscles that are not ready. A muscle without an allowed exercise stays visible with its typed reason and
   does not use up one of the 7.
6. **Order in the session.** By level, and in one level heavy multi-joint exercises before small ones.
7. **Suggestions.** Three exercises per muscle, two if there are no more. All pass `Filters.exclude`: gate,
   limits, floor, equipment, pain, bodyweight. First the last one trained with a comparable load, so loads
   keep progressing, then the least recently used. One exercise appears once per day. If fewer than two
   direct ones are allowed, fill up with allowed helpers and mark them `helper = true`.
8. **Picking.** The first suggestion of each muscle is preselected, so one tap starts the session. The owner
   can pick another, pick two, remove a muscle, or add any other muscle from the map. An added muscle that is
   not ready shows «دیروز تمرینش دادی» style information, not a ban. Each picked exercise has 3 normal sets.
   Limits: 8 exercises and 24 sets.
9. A session that starts from picks is checked again at start with today's answers, exactly like swaps are.
   Swaps inside a session offer the same muscle, with the same rules as now.
10. Pain questions, deload, absence reductions, same-day confirmation, warm-up ramp and rest times go on
    working as they do. Deload lowers the sets per exercise as now.

Prove with a simulation test (8 weeks, 4 sessions a week, default priorities, full gym, and again with 3
sessions and with each single health limit): after week 2 no level-1 muscle falls under 90% of its target,
average sets per week never rise from a higher to a lower level, every trainable muscle works, directly or as a
helper, at least every 10 days, no muscle passes 16 sets a week, no forbidden exercise ever appears. If the start numbers
cannot reach this, tune the numbers and report the result honestly instead of weakening the test.

## Contract additions (TypeScript names, Kotlin is the source)

```ts
type BodyMuscle = ...                       // the 21 names above
type MuscleLevel = 1 | 2 | 3 | 4
interface MuscleStatus {
  muscle: BodyMuscle; level: MuscleLevel; daysSince: number | null   // null: never trained
  weekHalfSets: number; targetHalfSets: number
  ready: boolean; readyInDays: number       // 0 when ready
  exerciseIds: string[]                     // allowed today, best first
  blocked: Reason | null                    // set when nothing is allowed
}
interface DayMuscle { muscle: BodyMuscle; level: MuscleLevel; daysSince: number | null
  suggestions: { exerciseId: string; helper: boolean; lastLoadGrams: number | null }[]; picked: string[] }
interface DayPlan { variant: SessionVariant; daysSinceSession: number | null; lastSessionAt: string | null
  muscles: DayMuscle[]; preview: SessionPreview }        // preview is the session for the current picks
CoreState.muscles: MuscleStatus[]           // always all 21
CoreState.day: DayPlan | null               // null while the gate is closed or onboarding is open
SessionType gains 'MUSCLE_DAY'
Exercise gains muscle: BodyMuscle and helpers: BodyMuscle[]
ExerciseMedia Animated gains posterPath: string
Command: { type: 'setMuscleLevel'; muscle; level } | { type: 'resetMuscleLevels' }
  | { type: 'planDay'; variant; picks: { muscle: BodyMuscle; exerciseIds: string[] }[] | null }  // null: suggested
  | { type: 'start'; ... picks as above, instead of swaps }
```

`next` and `preview` stay only if a screen still needs them. A removed command must not leave dead code.

## Storage

- Levels that differ from the default are rows of a new table. Room schema 7, with migration and migration
  test, and without touching existing rows. Backup format, web rows, server schema and server views follow.
- The site already holds the owner's real data. An existing server database and an existing browser database
  of schema 6, also with unsent changes in the outbox and with an open split session, must update in place
  without losing or doubling a row. Test it with a database made by the released commit `2ae90e3`.
- An open split session can be finished as it was. Old sessions stay readable in history.
- A tab that still runs the old version gets the existing "schema" answer, keeps its unsent sets, and sends
  them after the update.

## Pictures

- Every exercise in the catalog has a looping animation and a still poster, made with `tools/media`. The 12
  exercises without a picture and the 22 new ones are added.
- One figure everywhere: a smooth, matte, neutral training mannequin without a face, cap or clothes details
  that look like a toy. The direct muscle glows in the accent colour, helpers in a pale tint of it, so the
  picture alone says which muscle works. The motion data the lead approved stays as it is.
- Transparent background with a soft contact shadow, so the picture sits on light and dark cards.
- Posters at most 20 KB. All animations together at most 20 MB. Lists use posters only.
- The base picture: front and back of the same kind of figure as one SVG, each of the 21 muscles its own path
  with `data-muscle`, left and right together. Either draw it, or adapt an open one whose licence you checked
  at its source (MIT, CC0 or CC BY) and keep the notice and a source record. No copied stock art.
- PRD section 13 stays in force. New files start with `releaseReady=false` until the lead has looked.

## Look

Not a recolour: new layout, new navigation, new type scale.

- **Idea:** an anatomical chart that lights up. The body figure is the hero of the app, everything else is calm.
- **Colour:** graphite and cool white, one accent, saffron. Start values: dark `#0F1216` page, `#181D23` card,
  `#232A32` raised, light `#EEF1F4` page, `#FFFFFF` card, ink `#12161B`, saffron `#FFB000` with ink text on it.
  Levels are steps of saffron (strong, medium, pale, neutral outline) and always carry their number too. Red is
  only for pain and deletion. No gradients on buttons, no coloured borders around every card, no drop
  shadow stacks. Contrast at least 4.5:1 for text and 3:1 for shapes.
- **Type:** Dana, else Vazirmatn. Few sizes, clear jumps: large numerals for load, reps and days since.
- **Space:** fewer boxes. Group by space and one surface, corners 20 px outside and 12 px inside.
- **Motion:** the chosen muscles light up once when the day opens, a sheet follows the finger, a set confirms
  with one short beat. Nothing else moves by itself. Honour reduced motion.
- **Navigation:** bottom bar with four places: امروز، عضلات، تاریخچه، تنظیمات. Hidden during a session.

Screens:

1. **امروز.** First line in plain words: «۳ روز از آخرین تمرینت گذشته» (today, yesterday and first time have
   their own text). Below it the figure, front and back, with today's muscles lit. Then one block per
   muscle: name, level, «۵ روز پیش», and its two or three exercises as picture cards side by side, the picked
   one clearly marked. Tap picks, long press or the info button opens the details with the animation. A
   fixed button at the bottom: «شروع تمرین · ۷ عضله · ۲۱ ست». Switch for the short version. «عضلهٔ دیگر» adds one.
2. **عضلات.** The base picture large, every muscle tappable and also reachable from a list with the same
   order, coloured by level. A second view colours by «چند روز پیش». A tap opens a sheet: level 1 to 4, days
   since, sets this week of the target, and its exercises with pictures.
3. **تمرین.** The moving picture of the exercise is large and always visible above load, reps and the three
   rating buttons, all on 360x800 at 100% without scrolling. Next exercise and muscle at a glance.
4. **Rest, summary, history, details, health, equipment, settings, login** follow the same system. The summary
   and history show the trained muscles on the small figure.
5. After the update the priorities are active with the defaults, and one short card on امروز says that they can
   be changed in عضلات. It disappears after one tap.

Accessibility and phone rules of `docs/WEB.md` stay: RTL, Persian digits, 130% text, dark, light, automatic,
touch targets at least 48 px, browser back, offline.
