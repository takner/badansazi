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
| 3 | `LATS` زیربغل, `UPPER_BACK` کمر (میان‌پشت), `LOWER_BACK` فیلهٔ کمر, `LOWER_ABS` زیرشکم, `BICEPS` جلوبازو, `CHEST` سینه, `HAMSTRINGS` پشت‌ران |
| 4 | `TRAPS` کول, `OBLIQUES` پهلو, `FOREARMS` ساعد, `QUADS` جلوران, `CALVES` ساق |
| 0, off | `GLUTES` باسن |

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

## Machines of a fully equipped gym

Added on 2026-12-24: the owner listed the machines that are really there. The app must know them, so that a
muscle offers what stands in the gym. Everything above about new exercises holds here too: `UNREVIEWED` tags,
two short cues, never in the old split, not even as a substitute.

New equipment types. Each has one load type. Start ranges follow `defaultGear`, except where given.

| type | Persian name | load |
|---|---|---|
| incline_bench_station | نیمکت بالاسینه هالتر | none, used with `barbell` |
| shoulder_press_station | نیمکت سرشانه هالتر | none, used with `barbell` |
| preacher_bench | نیمکت لاری | none, used with `ez_bar` |
| ez_bar | هالتر خم آماده | fixed bars 10 to 30 kg, step 5 kg, no plates |
| biceps_machine | دستگاه جلوبازو لاری | plates |
| plate_shoulder_machine | دستگاه سرشانه وزنه‌ای | plates |
| plate_chest_machine | دستگاه پرس سینه وزنه‌ای | plates |
| plate_pulldown_machine | دستگاه زیربغل وزنه‌ای | plates |
| plate_incline_machine | دستگاه بالاسینه وزنه‌ای | plates |
| split_smith | اسمیت دسته‌جدا | plates |
| t_bar_row_machine | دستگاه تی‌بار با تکیه‌گاه سینه | plates |
| v_squat_machine | دستگاه اسکوات ایستاده | plates |
| hip_thrust_machine | دستگاه هیپ‌تراست | plates |
| hip_abduction_machine | دستگاه بازکردن پا | stack |
| assisted_pullup_machine | دستگاه بارفیکس و پارالل کمکی | assistance, see below |
| decline_bench | نیمکت شکم شیب‌دار | bodyweight |
| elliptical | الپتیکال | warm-up only |

New exercises:

| id | Persian name | muscle (helpers) | equipment | reps | tags |
|---|---|---|---|---|---|
| incline_barbell_press | پرس بالاسینه هالتر | UPPER_CHEST (FRONT_DELT, TRICEPS) | barbell, incline_bench_station | 6-10 | HIGH_BRACING |
| plate_incline_chest_press | پرس بالاسینه دستگاه وزنه‌ای | UPPER_CHEST (FRONT_DELT, TRICEPS) | plate_incline_machine | 8-12 | |
| split_smith_incline_press | پرس بالاسینه اسمیت دسته‌جدا | UPPER_CHEST (FRONT_DELT, TRICEPS) | split_smith, bench | 8-12 | |
| seated_barbell_shoulder_press | پرس سرشانه هالتر نشسته | FRONT_DELT (SIDE_DELT, TRICEPS) | barbell, shoulder_press_station | 6-10 | OVERHEAD, AXIAL, HIGH_BRACING |
| plate_loaded_shoulder_press | پرس سرشانه دستگاه وزنه‌ای | FRONT_DELT (SIDE_DELT, TRICEPS) | plate_shoulder_machine | 8-12 | OVERHEAD |
| plate_loaded_chest_press | پرس سینه دستگاه وزنه‌ای | CHEST (FRONT_DELT, TRICEPS) | plate_chest_machine | 8-12 | |
| plate_loaded_lat_pulldown | زیربغل دستگاه وزنه‌ای | LATS (UPPER_BACK, BICEPS) | plate_pulldown_machine | 8-12 | OVERHEAD |
| chest_supported_t_bar_row | تی‌بار با تکیه‌گاه سینه | UPPER_BACK (LATS, REAR_DELT, BICEPS) | t_bar_row_machine | 8-12 | GRIP |
| assisted_pull_up | بارفیکس با دستگاه کمکی | LATS (UPPER_BACK, BICEPS) | assisted_pullup_machine | 6-12 | OVERHEAD, GRIP |
| assisted_dip | پارالل با دستگاه کمکی | CHEST (FRONT_DELT, TRICEPS) | assisted_pullup_machine | 6-12 | SHOULDER_EXTENSION |
| v_squat | اسکوات با دستگاه ایستاده | QUADS (GLUTES, KNEE_QUADS) | v_squat_machine | 8-12 | AXIAL, DEEP_KNEE, HIGH_BRACING |
| machine_hip_thrust | هیپ‌تراست با دستگاه | GLUTES (HAMSTRINGS) | hip_thrust_machine | 8-12 | HIP_HINGE, HIGH_BRACING |
| machine_hip_abduction | بازکردن پا با دستگاه | GLUTES | hip_abduction_machine | 12-15 | HIP_HINGE |
| machine_preacher_curl | جلوبازو لاری با دستگاه | INNER_ARM (BICEPS) | biceps_machine | 8-12 | GRIP |
| ez_bar_preacher_curl | جلوبازو لاری هالتر خم | INNER_ARM (BICEPS) | ez_bar, preacher_bench | 8-12 | GRIP |
| ez_bar_curl | جلوبازو هالتر خم ایستاده | BICEPS (INNER_ARM) | ez_bar | 8-12 | GRIP |
| ez_bar_skull_crusher | پشت‌بازو هالتر خم خوابیده روی نیمکت | TRICEPS | ez_bar, bench | 8-12 | GRIP |
| ez_bar_reverse_curl | جلوبازو هالتر خم مچ‌برعکس | FOREARMS (BICEPS) | ez_bar | 10-15 | GRIP |
| decline_bench_crunch | کرانچ روی نیمکت شیب‌دار | UPPER_ABS (LOWER_ABS) | decline_bench | 10-15 | SPINAL_FLEXION, HIGH_BRACING |

- **Assistance works the other way round.** More weight on that stack makes the exercise easier. Store it as
  the negative bodyweight load the engine already knows, show it as «۲۰ کیلو کمک», and let progress mean less
  help. Heavy, pain, deload and absence rules must give more help, never less. Test each of them. If this
  cannot be done safely with the present rules, leave both exercises out and report it.
- The decline crunch lies head down, therefore the cautious extra tag.
- `elliptical` joins the warm-up choices next to treadmill and bike. Stair climbers are not used.
- **Saved gyms.** A saved gym does not know the new types, and the app never writes them silently. While types
  are missing, امروز shows one card, «دستگاه‌های تازه به فهرست اضافه شد», that opens the equipment screen with
  the new types on top, preselected and with a picture. One tap on save confirms, any of them can be switched
  off first, and the card is gone. Until then their exercises count as missing equipment. A new gym starts
  with all types as today. The equipment screen groups its list: free weights, chest and shoulders, back, arms,
  legs, abs, warm-up.
- The simulation test runs with this gym as well, and once more without the types `smith`,
  `lateral_raise_machine`, `seated_leg_curl_machine`, `standing_calf_machine`, `chest_machine` and
  `shoulder_machine`.
- Pictures: the 19 exercises get an animation and a poster like all others, 93 in total, same budgets.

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

## Any number of days

Owner's decision, 2026-12-24: the number of training days is not known in advance. One week has three, the next
six. Every visit is planned on that day, from what was really done. For the web app this replaces everything
that expects certain weekdays or a number of sessions.

1. The web app never asks for, stores or assumes weekdays or sessions per week. The schedule step leaves the web
   onboarding, «روزها و ساعت تمرین» leaves the settings, and nothing speaks of a missed or owed session. A
   schedule already saved stays untouched in the data. Android keeps its schedule.
2. **Each visit counts as if the next one were far away.** The most needed ready muscles come first, so that one
   visit a week still serves level 1 and 2.
3. **Many visits make the days smaller, not the week endless.** Let `n` be the number of calendar days with a
   working set directly before today. Up to `n = 2` the day has 7 muscles, from `n = 3` it has 5, from `n = 6` it has 3
   and the plan advises rest. Advice is never a ban, and the owner can always add muscles within the limits.
4. **Targets reached.** Muscles under their weekly target go first. Free places then go to ready muscles of
   level 1, then 2, up to 14 sets in 7 days. Level 3 and 4 get nothing beyond their target. If fewer than 3 are
   left, the day stays that small and says that this week's goal is full. No filling up.
5. **Recovery counts help too.** A muscle that only helped in 6 or more sets on one day is ready again after one
   day. The rules for direct sets stay.
6. No muscle passes 16 sets, and the whole body does not pass 110 working sets, in any 7 days of suggested plans.
7. A deload lasts 4 sessions as now, but at least 7 calendar days, so six visits a week do not end it early. If
   this needs a change of stored data, leave it and report it.
8. Long gaps: the load reductions for absence stay as they are.

All numbers live in `EngineConfig` and may be tuned with a reported reason.

Simulation, 8 weeks each, deterministic, for the three gyms: 1, 2, 3, 4, 5, 6 and 7 visits a week, several
layouts for 3 and more (spread out, and all in a row), and mixed weeks 3, 6, 2, 5, 1, 4, 6, 3 with one gap of 10 and one of 21
days. With 3 or more visits in a week, from the third week on: no level-1 muscle under 90% of its target. Always: average sets
never rise from a higher to a lower level, limits 3 to 6 hold, no direct work for a muscle that is not ready, no
forbidden exercise, and a session is never empty while an allowed muscle is ready and under its target.

Contract: `DayPlan` gains `trainedDays: string[]` (dates of the last 7 days with a working set),
`daysInRow: number` and `advice: 'NONE' | 'SMALLER_DAY' | 'REST_ADVISED' | 'WEEK_FULL'`.

امروز shows it in plain words: how long ago the last training was, seven small marks for the last seven days
without any expected number, and one line why today looks like this, for example «۳ روز پشت سر هم تمرین کردی،
امروز کوتاه‌تر است» or «هدف این هفته پر شد، امروز استراحت هم خوب است». Never a word of blame for days off.

## Every part of a muscle

Owner's decision, 2026-12-24: a muscle such as the triceps has several parts, and each part gets its own work. This
section and the next two win over everything above them.

`MusclePart` is a new enum. Each part has one parent `BodyMuscle`. Front, side and rear shoulder, upper chest, upper
and lower abs, biceps and inner arm are parts already and stay as they are.

| Muscle | Parts, Persian name |
|---|---|
| CHEST | `CHEST_MID` میانهٔ سینه, `CHEST_LOWER` پایین سینه |
| REAR_DELT | `REAR_DELT_HEAD` سرشانهٔ پشت, `ROTATOR_CUFF` گرداننده‌های شانه |
| TRICEPS | `TRICEPS_LONG` سر دراز, `TRICEPS_LATERAL` سر بیرونی, `TRICEPS_MEDIAL` سر داخلی |
| INNER_ARM | `BICEPS_SHORT` سر کوتاه جلوبازو, `BRACHIALIS` عضلهٔ زیر جلوبازو |
| LATS | `LATS_UPPER` بالا و پهنای زیربغل, `LATS_LOWER` پایین زیربغل |
| UPPER_BACK | `MID_BACK` میان دو کتف, `LOWER_TRAPS` کول پایینی |
| FOREARMS | `FOREARM_FLEXORS` جلوی ساعد, `FOREARM_EXTENSORS` پشت ساعد, `BRACHIORADIALIS` بالای ساعد |
| KNEE_QUADS | `VASTUS_MEDIALIS` داخل زانو, `VASTUS_LATERALIS` بیرون ران, `RECTUS_FEMORIS` میانهٔ ران |
| HAMSTRINGS | `HAM_KNEE` پشت زانو, `HAM_HIP` بالای پشت‌ران |
| CALVES | `GASTROCNEMIUS` دوقلو, `SOLEUS` نعلی |

The other muscles have one part, themselves. An exercise has `parts`: what it stresses most. A part may belong to
the direct muscle or to a helper.

| Part | Exercises |
|---|---|
| CHEST_MID | all bench and machine chest presses, pec_deck_fly |
| CHEST_LOWER | dip, assisted_dip, high_to_low_cable_fly (new) |
| REAR_DELT_HEAD | face_pull, reverse_pec_deck, chest_supported_rear_delt_raise |
| ROTATOR_CUFF | cable_external_rotation (new), face_pull |
| TRICEPS_LONG | overhead_cable_triceps_extension, dumbbell_overhead_triceps_extension |
| TRICEPS_LATERAL | cable_triceps_pushdown, rope_triceps_pushdown |
| TRICEPS_MEDIAL | horizontal_cable_triceps_extension (new), both skull crushers |
| BICEPS_SHORT | concentration, preacher and high cable curls |
| BRACHIALIS | hammer_curl, ez_bar_reverse_curl, barbell_reverse_curl |
| LATS_UPPER | lat_pulldown, pull_up, assisted_pull_up, plate_loaded_lat_pulldown |
| LATS_LOWER | straight_arm_pulldown, one_arm_dumbbell_row |
| MID_BACK | chest_supported_row, seated_cable_row, chest_supported_t_bar_row |
| LOWER_TRAPS | incline_bench_y_raise (new), face_pull |
| FOREARM_FLEXORS / FOREARM_EXTENSORS | seated_dumbbell_wrist_curl / seated_dumbbell_reverse_wrist_curl |
| BRACHIORADIALIS | hammer_curl, barbell_reverse_curl, ez_bar_reverse_curl |
| VASTUS_MEDIALIS | cable_terminal_knee_extension, dumbbell_step_up, leg_extension |
| VASTUS_LATERALIS | leg_press, hack_squat, v_squat, barbell_back_squat, goblet_squat, bulgarian_split_squat |
| RECTUS_FEMORIS | leg_extension |
| HAM_KNEE / HAM_HIP | seated_leg_curl, lying_leg_curl / back_extension_45, both Romanian deadlifts |
| GASTROCNEMIUS / SOLEUS | supported_dumbbell_calf_raise (new), standing_calf_raise, smith_standing_calf_raise, leg_press_calf_raise / seated_calf_raise |

`hammer_curl` becomes a direct INNER_ARM exercise with the helpers BICEPS and FOREARMS, so that BRACHIALIS has direct work.

New exercises, rules as for the others, 98 in total:

| id | Persian name | muscle (helpers) | equipment | reps | tags |
|---|---|---|---|---|---|
| high_to_low_cable_fly | کراس‌اور تک‌دست از بالا به پایین | CHEST (FRONT_DELT) | cable | 12-15 | |
| cable_external_rotation | چرخش بیرونی شانه با سیم‌کش | REAR_DELT | cable | 12-15 | |
| horizontal_cable_triceps_extension | پشت‌بازو سیم‌کش با بازوی روبه‌جلو | TRICEPS | cable | 12-15 | |
| supported_dumbbell_calf_raise | ساق ایستاده با دمبل و تکیه‌گاه | CALVES | dumbbell | 12-15 | |
| incline_bench_y_raise | نشر Y با تکیه روی نیمکت | UPPER_BACK (REAR_DELT) | dumbbell, bench | 12-15 | OVERHEAD |

**Honest wording.** No exercise isolates a part. The app says «بیشتر روی سر دراز», never "only". What the table rests on:

- Triceps: overhead work grew all three heads more than work with the arm at the side, the long head most
  ([Maeo et al.](https://pubmed.ncbi.nlm.nih.gov/35819335/)). The medial head did the most from 90 degrees of shoulder elevation up
  ([Kholinne et al.](https://pubmed.ncbi.nlm.nih.gov/29503079/)).
- Inner knee: a review found no position that activates it before the outer part
  ([Smith et al.](https://pubmed.ncbi.nlm.nih.gov/19212898/)). It works in every good knee extension.
- Calves: standing raises grew the gastrocnemius far more than seated ones, the soleus grew alike
  ([study of 2023](https://www.frontiersin.org/articles/10.3389/fphys.2023.1272106/full)).
- The rest follows joint position and anatomy and has no direct proof here. All of it is `UNREVIEWED` (L0).

Engine:

1. For every part: working sets in the last 14 days and days since the last one. Only `parts` counts here.
2. Inside a muscle the most neglected part goes first: fewest sets, then longest unused. For this part the exercise
   that was trained last with a comparable load comes first, so that loads keep progressing part by part.
3. The three suggestions cover different parts where they can. A second exercise for a muscle on one day must
   stress another part.
4. A muscle of level 1 to 3 stays due while one of its parts had no work for 7 days, even if its weekly target is met.
   The limits of 16 sets per muscle and of the day stay.
5. A level-1 or level-2 muscle, or the knee on a knee day, may get two exercises on one day when it is still the neediest one.
6. A part without an allowed exercise is shown with its reason and never blocks the others.

## Legs: the knee only

Owner's decision, 2026-12-24: legs get nothing special except complete strengthening of the muscles around the knee, and
no glute work. In a week of four visits one half day is legs, its other half is back, and three days are all upper body.

1. Level 0, «خاموش», is new. A muscle at level 0 is never suggested, has no target and shows no "days since" as a
   debt. The owner can switch it on again in عضلات. Default for `GLUTES` is 0. Glutes still help in a leg press, and
   the app says so if asked, it does not hide it.
2. The knee is complete with front and back: `KNEE_QUADS` stays on level 2, `HAMSTRINGS` moves to 3 because it bends
   and holds the knee, `QUADS` and `CALVES` stay on 4.
3. Leg muscles (`KNEE_QUADS`, `QUADS`, `HAMSTRINGS`, `CALVES`, `GLUTES`) are suggested only on a **knee day**. A visit is a knee
   day when there were 3 upper-body visits since the last one, or 2 visits and at least 7 days.
4. A knee day has 7 places: 4 for the legs, namely `KNEE_QUADS` twice with different parts, `HAMSTRINGS`, and `QUADS` or
   `CALVES` by need, and 3 for `LATS`, `UPPER_BACK` and `LOWER_BACK`. With 5 places it is 3 and 2.
   Leg curls come before hip hinges.
5. All other days are upper body only. If the owner adds a leg muscle by hand, it counts as done, and a visit with at
   least two leg exercises counts as a knee day.
6. If limits leave no allowed leg exercise, the day is an upper-body day and the reason is shown.

`DayPlan` gains `focus: 'UPPER' | 'KNEE_AND_BACK'`, and امروز says it in words: «امروز بالاتنه» or «امروز زانو و کمر».

## Stretching, speed and balance

Every visit has up to three short extra blocks. Each is skipped with one tap, can be switched off in the settings, and never
counts as working sets, for progress or for recovery. All moves pass the same hard filters as exercises: closed gate,
limits, pain. Nothing touches the floor except the feet, and nothing jumps.

**Balance,** after the warm-up, about 3 minutes: one drill, 2 times 30 seconds on each leg, next to something to hold.
Rotate: `single_leg_stand`, `tandem_stand`, `heel_to_toe_walk`, `single_leg_reach` (HIP_HINGE), `single_leg_knee_drive`. A drill
gets harder in three steps only when the owner says it was easy: hold on, hands free, head turning.

**Speed,** before the strength work, at most 2 days in 7 with a free day between them: one exercise of today, 3 sets of 5, up as
fast as the owner can control, down slowly, 90 seconds rest, with half the load last lifted for 8 to 12 clean reps, rounded
down to a real load. Only for guided or cable exercises with a new catalog field `speed`: plate and stack chest press,
incline chest press machine, plate and stack shoulder press, seated_cable_row, lat pulldowns, cable_triceps_pushdown, leg_press.
Only after normal sets of that exercise on 2 earlier days, never in a deload, after an absence reduction, on the short
day or with the limit HIGH_BRACING. The next working load never comes from a speed set.

**Stretching,** at the end, about 5 minutes: up to 5 stretches for the muscles of today, 2 times 30 seconds each side, to a
light pull, never into pain. Not before the strength work. On the short day 2 stretches.

| id | Persian name | for | tags |
|---|---|---|---|
| post_chest_stretch | کشش سینه کنار ستون | CHEST, UPPER_CHEST, FRONT_DELT | SHOULDER_EXTENSION |
| cross_body_shoulder_stretch | کشش پشت سرشانه از جلوی سینه | REAR_DELT, SIDE_DELT | |
| overhead_triceps_stretch | کشش پشت‌بازو بالای سر | TRICEPS | OVERHEAD |
| wall_biceps_stretch | کشش جلوبازو کنار دیوار | BICEPS, INNER_ARM | SHOULDER_EXTENSION |
| wrist_flexor_stretch, wrist_extensor_stretch | کشش جلو / پشت ساعد | FOREARMS | |
| post_lat_stretch | کشش زیربغل با گرفتن ستون | LATS | HIP_HINGE |
| standing_hug_stretch | کشش میان دو کتف | UPPER_BACK | |
| side_neck_stretch | کشش کنار گردن | TRAPS | NECK limit: excluded |
| standing_side_reach | کشش پهلو ایستاده | OBLIQUES | SPINAL_FLEXION |
| seated_back_round | گردکردن آرام کمر نشسته روی نیمکت | LOWER_BACK | SPINAL_FLEXION |
| standing_quad_stretch | کشش جلوران ایستاده با تکیه | KNEE_QUADS, QUADS | DEEP_KNEE |
| bench_hamstring_stretch | کشش پشت‌ران با پاشنه روی نیمکت | HAMSTRINGS | HIP_HINGE |
| wall_calf_stretch, bent_knee_calf_stretch | کشش ساق با زانوی صاف / خم | CALVES | |

If there is no tag for a neck limit, use the most cautious existing way and report it. Do not invent a weaker one.

Basis: 10 to 30 seconds and 60 seconds in total for each muscle on at least 2 to 3 days a week, and balance work on 2 to 3 days
([ACSM table, university copy](https://www.unm.edu/~lkravitz/Article%20folder/ACSMGuidelinesUNM.pdf)). Long stretches of 60 seconds and more before
strength work lower strength ([review](https://pubmed.ncbi.nlm.nih.gov/21659901/)). Light loads at high speed for power
([ACSM 2009](https://pubmed.ncbi.nlm.nih.gov/19204579/)). Loads, reps and waiting times here are the lead's cautious start values, `UNREVIEWED`.

Storage: done, skipped, and "easy" of an extra are rows of a new table in the same Room schema 7, which no user has yet, with sync,
backup and server view like the rest. A running extra survives process death.

Contract:

```ts
Exercise gains parts: MusclePart[] and speed: boolean
type MuscleLevel = 0 | 1 | 2 | 3 | 4
MuscleStatus gains parts: { part: MusclePart; halfSets14: number; daysSince: number | null; blocked: Reason | null }[]
Suggestion gains parts: MusclePart[]
type ExtraKind = 'BALANCE' | 'SPEED' | 'STRETCH'
interface Extra { id: string; kind: ExtraKind; moveId: string; sets: number; seconds: number | null; reps: number | null
  perSide: boolean; loadGrams: number | null; step: 1 | 2 | 3; state: 'OPEN' | 'DONE' | 'SKIPPED' }
DayPlan and the active session gain extras: Extra[]      // in the order of the visit
CoreState.moves: { id; kind; muscles: BodyMuscle[] }[]   // the stretches and drills with their pictures
Command: { type: 'finishExtra'; id; easy: boolean } | { type: 'skipExtra'; id } | { type: 'setExtras'; kind; on: boolean }
```

Simulation, on top of "Any number of days", where the leg muscles leave its level comparison:

- With 3 or more visits a week, from the third week on, every part of a level 1 to 3 muscle that has an allowed exercise works at least every
  10 days, the leg parts at least every 14 days. Level-1 muscles still reach 90% of their target.
- With 4 visits a week, exactly one in four visits is a knee day, and all others have no leg exercise.
- With 1 or 2 visits a week there is never a knee day twice in a row.
- No direct glute exercise is ever suggested by default.
- Balance on at least 2 days and stretches for every trained muscle, if limits allow. Speed never on two days in a row.

If all of it cannot hold together, tune numbers, then report which one fails and by how much. The lead decides.

Pictures: the three exercises get an animation and a poster. Every stretch and balance drill gets one still picture of the
held position, same figure, target muscle lit, at most 25 KB, 19 in total plus their dark-card check.

Screens: the muscle sheet in عضلات lists the parts with their days and sets. Exercise cards on امروز carry one short line,
«بیشتر روی سر دراز». The extras are calm cards before and after the exercises, with picture, a timer for the seconds, «انجام شد»
and «امروز نه». The summary names them.

## Safe moves only

Owner's decision, 2026-12-24: no move where one careless moment could hurt the back, a knee, a shoulder or anything else.
Train in the safest way there is. This section, "Order of a day" and "At home" win over everything above them.

A new catalog field `careful` names the reason. The web app never offers a careful move: not as a suggestion, pick, helper, swap,
speed set or start. It is a hard filter in `Filters` with its own typed reason, checked in the same places as the health
filters, and it can only take moves away. Old records stay readable, an open split session can still be finished. Android stays as it is.

| Reason | Moves |
|---|---|
| `LOADED_BACK`, weight on a bent or free back | barbell_deadlift, romanian_deadlift, dumbbell_romanian_deadlift, dumbbell_good_morning, cable_pull_through, barbell_back_squat, v_squat, barbell_shrug, dumbbell_side_bend, standing_cable_woodchop, machine_hip_thrust |
| `BAR_OVER_BODY`, a bar or dumbbell above chest, face or head | barbell_bench_press, incline_barbell_press, seated_barbell_shoulder_press, bench_dumbbell_skull_crusher, ez_bar_skull_crusher, dumbbell_overhead_triceps_extension |
| `KNEE_LOAD`, deep knee under load or an unsteady step | hack_squat, goblet_squat, bulgarian_split_squat, dumbbell_step_up |
| `SHOULDER_STRETCH`, body or free weight pulls on a stretched shoulder | dip, assisted_dip, incline_dumbbell_fly |
| `SLIP_OR_SWING` | leg_press_calf_raise, hanging_leg_raise, barbell_curl, barbell_reverse_curl, decline_bench_crunch, single_leg_reach |

- In the web app no exercise has a rep range below 8, `assisted_pull_up` becomes 8-12. `back_extension_45` stays without extra weight.
- `leg_press` stays, because the back is supported: knees bend to about 90 degrees, the lower back stays on the pad, the knees
  never lock, the safety stops are set. These are its cues.
- One of the two cues of every offered exercise names the mistake that hurts.
- Guided and supported versions come before free ones when a part has both.
- `speed` stays only for seated, guided or cable work below the head: chest press machines, incline press machine,
  seated_cable_row, cable_triceps_pushdown and lat pulldowns. No leg press and no shoulder press.
- Every level 1 to 3 muscle and every one of its parts must keep at least one move in the owner's gym. Test it with that gym:
  the types of the default gear and the machine list, without the six types named above.
- This is the owner's wish and the lead's caution, not a proof. Studies do not clearly show that machines hurt less
  ([review](https://pmc.ncbi.nlm.nih.gov/articles/PMC10426227/)). The app never calls a move "without risk".

## Order of a day

Owner's decision, 2026-12-24: which muscle is most behind must not decide the order alone. Muscles are trained in a proper order, one
after the other, each by its own rules. So the day has a **type with fixed places**, and being behind only decides small things.

| `focus` | Eight places in this order |
|---|---|
| `PUSH` سینه، سرشانه، پشت‌بازو | UPPER_CHEST press, UPPER_CHEST second exercise, CHEST, FRONT_DELT, SIDE_DELT, TRICEPS, TRICEPS second part, UPPER_ABS and OBLIQUES in turn |
| `PULL` پشت، سرشانهٔ پشت، جلوبازو | LATS, UPPER_BACK, REAR_DELT, REAR_DELT second part, INNER_ARM, BICEPS, small turn, LOWER_ABS |
| `SHOULDERS_ARMS` سرشانه و بازو | UPPER_CHEST press, CHEST with the part that `PUSH` did not train, FRONT_DELT, SIDE_DELT, REAR_DELT, TRICEPS, INNER_ARM, UPPER_ABS |
| `KNEE_AND_BACK` زانو و کمر | QUADS (leg press), KNEE_QUADS, HAMSTRINGS, KNEE_QUADS second part, CALVES, LATS, UPPER_BACK, LOWER_BACK |
| `FULL_UPPER` بالاتنهٔ کامل | UPPER_CHEST press, LATS, UPPER_BACK, FRONT_DELT, SIDE_DELT, REAR_DELT, TRICEPS, INNER_ARM |

- **Big muscles start with a big exercise.** The first exercise of UPPER_CHEST, LATS, UPPER_BACK and FRONT_DELT is a press, pulldown or row, if one is
  allowed. UPPER_BACK means a real row, a face pull does not fill its place. A fly is only the second exercise, or the lower-chest turn of CHEST
  after an upper-chest press. If the triceps would pass its weekly limit, the front shoulder press becomes a front raise. The first press of the day never gives way.
- **Small turn:** TRAPS, FOREARM_FLEXORS or FOREARM_EXTENSORS, the one unused the longest. Calves change between their two parts.
- A place that is not ready, blocked or at its limit goes to another muscle or part of the same day type that is ready and most behind.
- The owner may add up to 10 exercises and 30 sets by hand on the web. Android keeps its limits. The day shows an honest time estimate
  with rests and extras.

Which type is today:

1. Knee day by its rhythm in "Legs: the knee only".
2. Else `FULL_UPPER`, when there was at most one visit in the last 7 days. Few visits need the whole upper body, many visits a split.
3. Else the next one in the circle `PUSH`, `PULL`, `SHOULDERS_ARMS`, after the last one really trained. That is read from the work
   done, not from a label. If one of its first two muscles is not ready, take the next type in the circle, and if none fits, the
   one with the most ready muscles.
4. The owner can switch the type on امروز with one tap. Muscles that are not ready show it, they are not banned.

A smaller day has 5 or 3 places in the same order. The first place stays. Then second parts go, then muscles that reached their target, then
those trained most recently. **Only here**, and for parts, turns and freed places, being behind counts. So everything gets its turn also in long rows
of visits. A due knee day has at least 5 places, even after many days in a row. A type unused for 8 days comes first, if half of its places are ready.

Order of the exercises, for suggested days and for days the owner changed:

1. One muscle is finished before the next one starts. Its exercise with more joints comes first.
2. Big presses and pulls first, while fresh, the first-priority muscle at the very beginning.
3. Then single-joint work for the shoulders, then arms. Triceps never before a press, inner arm, biceps and forearms never before a pull.
4. Then forearms and calves, then abs and sides, lower back last, because the trunk holds everything before it.
5. On a knee day: leg press, knee extension, leg curl, second knee or calf work, then back.

Large before small and several joints before one is the usual advice, and what comes first gains the most strength, while growth is
similar in both orders ([Nunes et al.](https://pubmed.ncbi.nlm.nih.gov/32077380/), [ACSM 2009](https://pubmed.ncbi.nlm.nih.gov/19204579/)).

Own rules of each muscle, in `EngineConfig`, `UNREVIEWED`:

| Muscles | Reps | Rest | Ready again |
|---|---|---|---|
| presses and pulls for chest, front shoulder, lats, upper back | 8-12 | 120 s | 2 days |
| side and rear shoulder, front raises, flys, straight-arm pulldown | 12-15 | 75 s | 2 days |
| triceps, inner arm, biceps | 10-15 | 75 s | 2 days |
| knee, front and back thigh | 10-15, down in 3 seconds | 120 s press, 90 s others | 2 days |
| lower back | 10-15, body weight only | 90 s | 3 days |
| abs, sides, calves, forearms | 12-15 | 60 s | 1 day |

`DayMuscle` gains `why: 'FIRST_WHILE_FRESH' | 'AFTER_PRESSES' | 'AFTER_PULLS' | 'SMALL_AFTER_BIG' | 'TRUNK_LAST'`, shown as one short line. `focus` has
the five values above plus `CUSTOM`. Command `{ type: 'planDay' }` gains an optional `focus`.

## At home

Owner's decision, 2026-12-24: planks and everything on the floor do not happen in the gym, its floor is not clean. They get a part of their
own for home, on the owner's mat. The rule against the gym floor stays as strict as before: a home move never appears in a gym session,
as a swap or as a substitute. Benches in the gym stay allowed.

`ExtraKind` gains `HOME`. One home round is 5 to 6 moves and about 12 minutes, in this order: loosen, core, back, knee, stretch. In each group the
one unused the longest comes first. It is offered every day, above all on a day without gym or with rest advice, never as a duty and
without a word about missed days. It needs no gym session, survives a reload, works offline, passes the same hard filters, and does not
count as working sets.

| id | Persian name | group, for | amount, steps 1 to 3 | tags |
|---|---|---|---|---|
| cat_cow | گربه‌وگاو آرام | loosen, LOWER_BACK | 8 slow | SPINAL_FLEXION |
| plank | پلانک | core, UPPER_ABS | 2 x 20 s on knees, 2 x 20 s, 2 x 40 s | HIGH_BRACING |
| side_plank | پلانک پهلو | core, OBLIQUES | 2 x 15 s on knees, 2 x 15 s, 2 x 30 s, each side | HIGH_BRACING |
| dead_bug | ددباگ | core, LOWER_ABS | 2 x 6, 2 x 8, 2 x 10 each side | |
| curl_up | کرل‌آپ با یک زانوی خم | core, UPPER_ABS | 2 x 6, 2 x 8, 2 x 10 | SPINAL_FLEXION |
| bird_dog | برد‌داگ | back, LOWER_BACK | 2 x 6, 2 x 8, 2 x 10 each side | |
| prone_y_lift | بلندکردن دست‌ها به شکل Y، دمر | back, UPPER_BACK | 2 x 8, 2 x 10, 2 x 12 | OVERHEAD |
| quad_set | سفت‌کردن جلوی زانو با حوله | knee, KNEE_QUADS | 2 x 10, holding 5 s, each side | |
| straight_leg_raise | بالا آوردن پای صاف | knee, KNEE_QUADS | 2 x 8, 2 x 10, 2 x 12 each side | |
| lying_hamstring_stretch | کشش پشت‌ران خوابیده با حوله | stretch, HAMSTRINGS | 2 x 30 s each side | |
| childs_pose | حالت سجده برای کشش کمر | stretch, LOWER_BACK, LATS | 2 x 30 s | DEEP_KNEE, SPINAL_FLEXION |
| lying_chest_opener | بازکردن سینه خوابیده به پهلو | stretch, CHEST, FRONT_DELT | 2 x 30 s each side | |

No glute move, no jump, no weight. A move gets harder only after «راحت بود» on two different days. Never hold the breath, stop at
pain: this is a cue on each of them. All `UNREVIEWED`.

Contract: `CoreState.home: { minutes: number; moves: Extra[]; daysSince: number | null } | null`, `null` while the gate is closed or
the kind is switched off. `CoreState.moves` covers these moves too. `finishExtra` and `skipExtra` work for them.

Screen: one calm card «تمرین خانه، ۱۲ دقیقه» on امروز below the gym plan, on a rest day above it. It opens a simple step by step view with
the still picture, amount, timer, «انجام شد», «راحت بود» and «امروز نه». History shows it as its own small entry.

Pictures: the two new exercises get an animation and a poster, the 12 home moves a still picture on a mat, at most 25 KB each.

Simulation, additional: no careful and no home move is ever in a gym day, for all gyms, limits and visit counts. The order rules
hold for every day, also after random manual picks from a fixed seed list. With 4 visits a week the four types appear once each.
These goals replace the older ones for weekly targets and gaps, from the third week on, for the owner's gym without limits:

| | 3 visits | 4 to 6 spread visits | any layout in a row |
|---|---|---|---|
| each level-1 muscle, average sets a week over any 14 days | 7.5 | 9 | reported |
| longest gap for a part of level 1 to 3, knee included | 14 days | 10 days | 21 days |
| longest gap for a part of level 4 | 35 days | 28 days | reported |

## Posture moves between sets

Owner's idea, 2026-12-24: moves against a rounded upper back and a head that comes forward at the computer, between sets, if that is sound.
It is, under the rules below. Exercise improves these angles, with low to moderate certainty and over weeks
([review 1](https://pubmed.ncbi.nlm.nih.gov/30107937/), [review 2](https://www.ncbi.nlm.nih.gov/pmc/articles/PMC10832142/)). Stretching the working muscle between its
own sets lowered the work done ([study](https://pmc.ncbi.nlm.nih.gov/articles/PMC6926438)), so a posture move never touches the muscles of the moment.

`ExtraKind` gains `POSTURE`. No weight, 20 to 30 seconds:

| id | Persian name | amount | not in the rests of, or right before | tags |
|---|---|---|---|---|
| chin_tuck | چانه عقب، گردن بلند | 8, holding 3 s | shrugs | AXIAL |
| scapular_squeeze | جمع‌کردن دو کتف | 8, holding 3 s | any press, pull, shoulder or trap work | |
| wall_slide | سُر دادن دست‌ها روی دیوار | 8 slow | any press, pull, shoulder or trap work | OVERHEAD |
| seated_thoracic_extension | بازکردن بالای پشت روی پشتی نیمکت | 6 slow | any press, pull, abs or lower back work | AXIAL |
| post_chest_stretch | as above | 1 x 20 s each side | any press, fly or front raise | as above |

1. At most three moves in a visit, each in at most two rests, one per rest. Never in the rests of the first two exercises, of a warm-up or a speed set.
   In practice they sit between arm, abs and knee sets.
2. Only in a rest of 60 seconds or more, and it ends at least 20 seconds before the next set. The rest never gets longer for it.
3. Every visit has one for the neck and one for the upper back, if limits allow. The one unused the longest comes first.
4. The engine chooses at the moment of the rest, from the exercise just done and the next one, so swaps and changed picks stay right.
5. Same hard filters as all moves. AXIAL is the cautious choice, so that the NECK and LOWER_BACK limits take the neck and back moves away.
6. The real strength for posture comes from work that is in the plan already: face pulls, rows, Y raises, outward rotation. `PULL` and
   `SHOULDERS_ARMS` each contain at least one of face_pull, incline_bench_y_raise and cable_external_rotation.
7. `chin_tuck` and `wall_slide` are also in the group loosen of the home round. Every home round has one of them.
8. The app never says that the owner has a hump or a bad posture, and never promises a correction. It says «برای گردن و شانه‌ای
   که پای کامپیوتر جلو می‌آید».

Contract: the active session gains `restMove: Extra | null`. `finishExtra`, `skipExtra` and `setExtras` work for it.
Screen: a small strip under the rest timer with the still picture, the amount and «انجام شد». The timer stays the largest thing.
Pictures: four new stills, same rules as the other moves.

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
- Posters at most 20 KB. All animations together at most 30 MB (20 MB until the weekly program added its exercises on 2026-12-26). Lists use posters only.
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

## Decisions from the independent review

These hold for the web app and win over earlier sections.

1. **Pain closes the extras.** After a pain report every open optional block of the visit goes away: balance, speed, stretch, posture. The home round is hidden for
   the rest of that day. While the pain is unresolved it only holds moves that clearly do not touch the area, or nothing.
2. **Stretches follow real work.** Only muscles with a completed working set in this visit are stretched, after the last exercise.
3. **Time away counts from the last set,** not from the moment the visit was closed. This also holds on Android.
4. **The web filter has no exception for old visits.** A saved visit with a lift that is not offered any more goes on with a swap or without that lift. Sets already done stay and can be edited.
5. **A switched-off muscle stays off** in saved choices, added muscles and swaps.
6. **The chosen day type is kept or refused with a reason,** never silently replaced.
7. **Posture moves** are only offered while their own time and 20 more seconds fit into the rest.
8. **Restoring a backup asks for an export first** whenever training, home rounds, pain, body or food records exist.
9. **Several devices.** What a person entered is never lost or doubled. Done beats open and skipped. The running visit is one that is still active. Clearing a pain
   holds only for the exact report that was answered. In doubt the more careful state wins. `web/core/test/model.mjs` checks this with random devices.
10. **A visit does not live for days (web).** Twelve hours after its last entry an open visit can only be closed or corrected, not continued. It ends at the time of its last entry and today is planned
    afresh. On the web this replaces "continue" in SES-09. Android still asks.
11. **A reduced load is the ceiling** for that lift until the visit ends, after pain, after time away and in a deload week.
12. **What the previous release left unsent** is replayed carefully: a queued restore is dropped with a notice, an edit never brings back a deleted set.
13. **The app names a first load.** When a lift has no comparable history, the web app offers an editable first working load and uses it for the warm-up ramp. Pain, time away, deload and cluster history take precedence. Only a logged set counts as history.
    Use the exercise percentage in `EngineConfig` in the unit logged. Apply the experience factor, then reduce by 20% each for age 50 or above and for any limit, health caution or unanswered screening question. Use 55 kg if weight is missing and cap it at 90 kg except for assistance, which uses the full weight and at least 60% help.
    Round down to a real setting. Zero is valid for an empty sled or bodyweight, but a stack starts at its first positive setting. If the minimum exceeds the estimate by at most 20%, offer it. Otherwise leave the number blank and explain that the minimum may be heavy.
    Carry forward the actual load. During calibration go one step lighter after a hard set where possible. For an easy first estimate on a weighted lift, allow one step up within the larger of 10% and one equipment step, subject to the health and visit limits.

## After the first real workout

Owner's decisions, 2026-12-25, for the web app only. They win over the sections above, the PRD and the rest times there.

1. **A normal visit takes about an hour.** The aim is a mean estimate of at most 65 minutes and an upper estimate of at most 70, everything included. That is five lifts of two or three sets. A plan the owner makes longer keeps its volume and shows its time.
   The estimate counts 20 minutes to the first working set and 60 to 100 seconds per set besides the rest, as measured.
2. **Weekly need decides.** Level 1, then level 2, get the places and the third sets first. Automatic visits may borrow a muscle from another day type. Recovery, 16 sets per muscle, 110 sets a week and all health filters stay.
   Six visits a week: every level-1 muscle reaches at least 85% of its target, level 2 at least 75%, on average over the weeks. Fewer visits reach less. The old goal of 90% from three visits on does not fit into an hour.
3. **Rest follows the effort:** 60 seconds after «آسان», 90 after «مناسب», 120 after «سنگین», for every lift. Warm-up, speed and cluster rests stay. Correcting the effort moves the end of the running rest.
4. **Equipment step.** 4 kg and a free entry, optionally for all cable stations at once. A load off the new grid stays in the history; the next suggestion lands on the grid, rounded down.
5. **A swap can be kept** for its muscle part, and undone in the settings. Filters, recovery and limits come first. The skip question also offers the swap, so work done another way is not lost.
6. **An optional weekly free day.** Default none. The app says it is a rest day and still allows training. Nothing is owed or missed.
   The free day and the kept swaps live in the training style of the profile. An older app version keeps them until it changes the training style itself.
7. **Upper chest is trained with dumbbells.** Automatic visits, extra places and added muscles take the dumbbell press. The dumbbell fly stays excluded by the `SHOULDER_STRETCH` rule, so a second place, which normal weeks do not have, takes the cable fly. A lift the owner kept for this part comes first. Another tool is used only when no dumbbell lift is allowed, for example after pain or without dumbbells. The other lifts stay available as a swap.
8. **Front and side shoulders are trained with dumbbells and cables.** Press: dumbbell. Front raise: cable, then dumbbell. Lateral raise: dumbbell, then cable. Machines and the barbell are used automatically only when neither tool is allowed. The rest of rule 7 applies here too.

## Weekly program by muscle

Owner's decision, 2026-12-26, for the web app. It replaces the automatic choice of muscles; the rules above stay for everything it does not name.

1. **Six fixed days.** The day after the weekly free day is day 1. Without a free day the next program day not yet done is offered. The owner can pick another day. A missed day is not owed.
2. **Each place is a muscle, not an exercise.** The screen names the muscle in Persian with its Latin or English name, its sets and reps, and offers up to five exercises for that muscle: first the exact part, then the alternatives the program itself names, then other parts of the same muscle. The owner picks one.
3. **The last choice is visible.** When the muscle comes up again, the exercise done last time is marked and selected. Work from before the program is marked too, but does not select. Without a last time in the program the owner's preferred tools (rules 7 and 8) decide, then the order of the program.
4. **Every set shows the last best.** With the same exercise as before, each set shows the heaviest weight of the last visit and its reps. It is a record, never a demand: reductions after pain, a deload or a gap still decide the suggested load.
5. Health filters, movement limits, the `careful` list, pain and missing equipment remove an exercise before anything is shown. If the program's main exercise is removed, the next allowed one takes its place. The owner confirmed on 2026-12-26 that the program's `careful` lifts stay hidden. An honest empty state remains if none is left.
6. Rest stays by effort (60, 90, 120 seconds). In the first two program weeks a strength place has at most two sets.

| Day | Places: muscle, sets x reps |
|---|---|
| 1 Push A | upper chest, press 3x8-12; side shoulder 4x12-18; upper chest, fly 2x12-15; mid chest 2x8-12; triceps, long head 3x10-15; obliques and deep abdominals, carry 2x30 s each side |
| 2 Pull A | middle trapezius and rhomboids 3x8-12; latissimus dorsi and teres major 3x8-12; rear shoulder 3x12-18; lower trapezius 2x10-15; biceps, short head 3x10-15; brachialis and brachioradialis 2x10-15 |
| 3 Legs A | gluteus medius 2x10-12 each side; hamstrings and gluteus maximus, hip 3x8-10; hamstrings, knee 3x10-15; quadriceps and glutes, light 2x8-12; soleus 3x12-18; obliques and deep abdominals 2x10-12 each side |
| 4 Push B | front and side shoulder, press 2x8-12; side shoulder 3x12-18 each side; upper chest, press 3x8-12; upper chest, fly 2x12-15; triceps, long head 3x10-15; forearm extensors 2x12-18 |
| 5 Pull B | rear shoulder 3x12-18; latissimus dorsi and teres major 3x8-12; middle trapezius and rhomboids 3x8-12; biceps 3x10-12; brachialis and brachioradialis 2x10-15; spinal erectors 2x10-12 |
| 6 Legs B | controlled speed without jumps, 10 rounds of 15 s fast and 45 s easy; quadriceps and glutes 3x8-12; gluteus maximus and hamstrings 3x10-12; quadriceps 2x12-15; gastrocnemius 3x12-18; rectus abdominis 2x12-15 |

**Way back.** Releases before the weekly program drop the program position from an open visit and cannot show the new exercises, so
they must not be installed again once a program visit has been logged. The way back is the setting for automatic visits, which must
keep every program visit readable and editable, and otherwise a new release that fixes the problem. Before the first program visit
the earlier image can still be used.

**Exercises without added weight.** A program exercise whose guide says "without weight" has no weight field, no load advice and no
added load, also not from an earlier entry. It progresses by repetitions only.
