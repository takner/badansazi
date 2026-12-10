/* Badansazi — B1 Clickable Workout Prototype (Vanilla JS, offline-first)
 * Synthetic fixtures only. Implements flows 1-5 + commit 9df5472 UX decisions.
 */
(() => {
  "use strict";

  const STORAGE_KEY = "badansazi_b1_active_v1";

  /* ==================== DIGIT & NUMBER HELPERS ==================== */
  const FA_DIGITS = ["۰", "۱", "۲", "۳", "۴", "۵", "۶", "۷", "۸", "۹"];
  function toFa(value) {
    return String(value)
      .replace(/\./g, "٫")
      .replace(/[0-9]/g, (d) => FA_DIGITS[Number(d)]);
  }

  function normalizeDigits(str) {
    return String(str)
      .replace(/[۰-۹]/g, (ch) => String(FA_DIGITS.indexOf(ch)))
      .replace(/[٠-٩]/g, (ch) => String(ch.charCodeAt(0) - 0x0660))
      .replace(/[٫,،]/g, ".")
      .replace(/−/g, "-")
      .trim();
  }

  function formatKgNumber(grams) {
    const kg = Math.abs(grams) / 1000;
    const rounded = Math.round(kg * 100) / 100;
    const text = Number.isInteger(rounded) ? String(rounded) : String(rounded);
    return toFa(text);
  }

  function formatSignedKg(grams) {
    if (grams === 0) return toFa("0");
    const sign = grams > 0 ? "+" : "−";
    return sign + formatKgNumber(grams);
  }

  function formatClock(totalSeconds) {
    const s = Math.max(0, Math.ceil(totalSeconds));
    const m = Math.floor(s / 60);
    const rem = s % 60;
    const mm = String(m).padStart(2, "0");
    const ss = String(rem).padStart(2, "0");
    return toFa(`${mm}:${ss}`);
  }

  function makeRange(minKg, maxKg, stepKg) {
    const out = [];
    for (let v = minKg; v <= maxKg + 1e-6; v += stepKg) {
      out.push(Math.round(v * 1000));
    }
    return out;
  }

  function roundDownLoad(targetGrams, available) {
    let best = available[0];
    for (const load of available) {
      if (load <= targetGrams) best = load;
    }
    return best;
  }

  function nearestLoad(targetGrams, available) {
    let best = available[0];
    let bestDist = Math.abs(targetGrams - best);
    for (const load of available) {
      const d = Math.abs(targetGrams - load);
      if (d < bestDist) {
        best = load;
        bestDist = d;
      }
    }
    return best;
  }

  function stepLoad(currentGrams, available, up) {
    if (currentGrams == null) return available[0];
    if (up) {
      for (const load of available) {
        if (load > currentGrams) return load;
      }
      return available[available.length - 1];
    } else {
      for (let i = available.length - 1; i >= 0; i--) {
        if (available[i] < currentGrams) return available[i];
      }
      return available[0];
    }
  }

  /* ==================== SYNTHETIC EQUIPMENT & CATALOG ==================== */
  const EQUIPMENT = {
    barbell: {
      id: "barbell",
      nameFa: "هالتر استاندارد (میله ۲۰ کیلو)",
      stepGrams: 2500,
      availableLoads: makeRange(20, 160, 2.5),
    },
    dumbbell: {
      id: "dumbbell",
      nameFa: "دمبل (پله ۲٫۵ کیلو)",
      stepGrams: 2500,
      availableLoads: makeRange(2.5, 50, 2.5),
    },
    stack: {
      id: "stack",
      nameFa: "دستگاه سیم‌کش / وزنه (پله ۵ کیلو)",
      stepGrams: 5000,
      availableLoads: makeRange(5, 120, 5),
    },
    bodyweight_assist: {
      id: "bodyweight_assist",
      nameFa: "وزن بدن / کمکی / وزنه‌دار",
      stepGrams: 2500,
      availableLoads: [
        -40000, -35000, -30000, -25000, -20000, -15000, -10000, -5000,
        0, 2500, 5000, 7500, 10000, 12500, 15000, 20000,
      ],
    },
  };

  const EXERCISES = {
    barbell_bench_press: {
      id: "barbell_bench_press",
      nameFa: "پرس سینه هالتر",
      nameEn: "barbell bench press",
      muscleFa: "سینه",
      loadType: "TOTAL",
      equipmentId: "barbell",
      implementCount: 1,
      repMin: 6,
      repMax: 6,
      clusterEligible: true,
      schematic: "bench",
      cuesFa: [
        "کتف‌ها را روی نیمکت جمع کن و پاها را محکم روی زمین نگه دار.",
        "میله را با کنترل تا خط پایین سینه بیاور و صاف بالا ببر.",
      ],
      substitutes: ["dumbbell_bench_press", "machine_chest_press"],
    },
    dumbbell_bench_press: {
      id: "dumbbell_bench_press",
      nameFa: "پرس سینه دمبل",
      nameEn: "dumbbell bench press",
      muscleFa: "سینه",
      loadType: "PER_HAND",
      equipmentId: "dumbbell",
      implementCount: 2,
      repMin: 8,
      repMax: 12,
      clusterEligible: true,
      schematic: "bench",
      cuesFa: [
        "آرنج‌ها زاویه حدود ۴۵ درجه با بدن داشته باشند.",
        "دمبل‌ها را تا هم‌سطح سینه پایین بیاور و با کنترل فشار بده.",
      ],
      substitutes: ["machine_chest_press", "barbell_bench_press"],
    },
    machine_chest_press: {
      id: "machine_chest_press",
      nameFa: "پرس سینه دستگاه",
      nameEn: "machine chest press",
      muscleFa: "سینه",
      loadType: "MACHINE_STACK",
      equipmentId: "stack",
      implementCount: 1,
      repMin: 8,
      repMax: 12,
      clusterEligible: true,
      schematic: "push",
      cuesFa: [
        "ارتفاع صندلی را طوری تنظیم کن که دسته‌ها هم‌تراز وسط سینه باشند.",
        "پشت را کامل به تکیه‌گاه بچسبان و در انتها آرنج را قفل نکن.",
      ],
      substitutes: ["dumbbell_bench_press"],
    },
    chest_supported_row: {
      id: "chest_supported_row",
      nameFa: "روئینگ دمبل با تکیه‌ی سینه روی نیمکت",
      nameEn: "chest supported dumbbell row",
      muscleFa: "پشت",
      loadType: "PER_HAND",
      equipmentId: "dumbbell",
      implementCount: 2,
      repMin: 8,
      repMax: 12,
      clusterEligible: false,
      schematic: "row",
      cuesFa: [
        "سینه را روی نیمکت شیب‌دار تکیه بده تا کمر آزاد بماند.",
        "آرنج‌ها را به سمت لگن بکش و یک ثانیه بالا مکث کن.",
      ],
      substitutes: ["one_arm_dumbbell_row", "seated_cable_row"],
    },
    one_arm_dumbbell_row: {
      id: "one_arm_dumbbell_row",
      nameFa: "روئینگ تک‌دمبل روی نیمکت",
      nameEn: "one arm dumbbell row",
      muscleFa: "پشت",
      loadType: "PER_HAND",
      equipmentId: "dumbbell",
      implementCount: 1,
      repMin: 8,
      repMax: 12,
      clusterEligible: false,
      schematic: "row",
      cuesFa: [
        "یک دست روی نیمکت تکیه بده و پشت را صاف نگه دار.",
        "دمبل را نزدیک بدن به سمت پهلو بکش، بدون چرخش کمر.",
      ],
      substitutes: ["seated_cable_row", "chest_supported_row"],
    },
    seated_cable_row: {
      id: "seated_cable_row",
      nameFa: "روئینگ سیم‌کش نشسته",
      nameEn: "seated cable row",
      muscleFa: "پشت",
      loadType: "MACHINE_STACK",
      equipmentId: "stack",
      implementCount: 1,
      repMin: 8,
      repMax: 12,
      clusterEligible: false,
      schematic: "row",
      cuesFa: [
        "تنه را ثابت نگه دار و با کشیدن کتف‌ها به هم دسته را نزدیک شکم بیاور.",
        "در برگشت کشش را کامل ولی با کنترل نگه دار.",
      ],
      substitutes: ["one_arm_dumbbell_row"],
    },
    seated_dumbbell_shoulder_press: {
      id: "seated_dumbbell_shoulder_press",
      nameFa: "پرس سرشانه دمبل نشسته",
      nameEn: "seated dumbbell shoulder press",
      muscleFa: "شانه",
      loadType: "PER_HAND",
      equipmentId: "dumbbell",
      implementCount: 2,
      repMin: 8,
      repMax: 12,
      clusterEligible: false,
      schematic: "overhead",
      cuesFa: [
        "پشت را کامل به تکیه‌گاه عمودی بچسبان و شکم را سفت نگه دار.",
        "دمبل‌ها را از هم‌سطح گوش بالا ببر، بدون قوس دادن به کمر.",
      ],
      substitutes: ["machine_shoulder_press", "dumbbell_lateral_raise"],
    },
    machine_shoulder_press: {
      id: "machine_shoulder_press",
      nameFa: "پرس سرشانه دستگاه",
      nameEn: "machine shoulder press",
      muscleFa: "شانه",
      loadType: "MACHINE_STACK",
      equipmentId: "stack",
      implementCount: 1,
      repMin: 8,
      repMax: 12,
      clusterEligible: false,
      schematic: "overhead",
      cuesFa: [
        "صندلی را طوری تنظیم کن که دسته‌ها هم‌سطح شانه شروع شوند.",
        "با کنترل بالا ببر و در پایین کشش را از دست نده.",
      ],
      substitutes: ["dumbbell_lateral_raise"],
    },
    dumbbell_lateral_raise: {
      id: "dumbbell_lateral_raise",
      nameFa: "نشر جانب دمبل",
      nameEn: "dumbbell lateral raise",
      muscleFa: "شانه",
      loadType: "PER_HAND",
      equipmentId: "dumbbell",
      implementCount: 2,
      repMin: 12,
      repMax: 15,
      clusterEligible: false,
      schematic: "lateral",
      cuesFa: [
        "با خم جزئی آرنج، دمبل‌ها را تا هم‌سطح شانه بالا بیاور.",
        "شانه‌ها را بالا نینداز و آرام پایین بیاور.",
      ],
      substitutes: ["machine_shoulder_press"],
    },
    lat_pulldown: {
      id: "lat_pulldown",
      nameFa: "لت سیم‌کش از جلو",
      nameEn: "lat pulldown",
      muscleFa: "پشت",
      loadType: "MACHINE_STACK",
      equipmentId: "stack",
      implementCount: 1,
      repMin: 8,
      repMax: 12,
      clusterEligible: true,
      schematic: "pulldown",
      cuesFa: [
        "سینه را کمی بالا نگه دار و میله را به سمت بالای سینه بکش.",
        "در برگشت اجازه بده کتف‌ها با کنترل کامل باز شوند.",
      ],
      substitutes: ["pull_up", "seated_cable_row"],
    },
    pull_up: {
      id: "pull_up",
      nameFa: "بارفیکس (وزن بدن / کمکی)",
      nameEn: "assisted pull up",
      muscleFa: "پشت",
      loadType: "BODYWEIGHT",
      equipmentId: "bodyweight_assist",
      implementCount: 1,
      repMin: 6,
      repMax: 10,
      clusterEligible: true,
      schematic: "pulldown",
      cuesFa: [
        "از آویزان کامل شروع کن و سینه را به سمت میله بالا بکش.",
        "از تاب خوردن پاها پرهیز کن.",
      ],
      substitutes: ["lat_pulldown", "seated_cable_row"],
    },
    cable_triceps_pushdown: {
      id: "cable_triceps_pushdown",
      nameFa: "پشت‌بازو سیم‌کش",
      nameEn: "cable triceps pushdown",
      muscleFa: "پشت‌بازو",
      loadType: "MACHINE_STACK",
      equipmentId: "stack",
      implementCount: 1,
      repMin: 10,
      repMax: 15,
      clusterEligible: false,
      schematic: "pushdown",
      cuesFa: [
        "آرنج‌ها را ثابت کنار پهلو نگه دار.",
        "در پایین دست را کامل باز کن و با کنترل برگرد.",
      ],
      substitutes: ["overhead_cable_triceps_extension"],
    },
    overhead_cable_triceps_extension: {
      id: "overhead_cable_triceps_extension",
      nameFa: "پشت‌بازو سیم‌کش بالای سر",
      nameEn: "overhead cable triceps extension",
      muscleFa: "پشت‌بازو",
      loadType: "MACHINE_STACK",
      equipmentId: "stack",
      implementCount: 1,
      repMin: 10,
      repMax: 15,
      clusterEligible: false,
      schematic: "overhead",
      cuesFa: [
        "آرنج‌ها نزدیک سر و رو به جلو بمانند.",
        "فقط از مفصل آرنج ساعد را باز کن.",
      ],
      substitutes: ["cable_triceps_pushdown"],
    },
    dumbbell_curl: {
      id: "dumbbell_curl",
      nameFa: "جلوبازو دمبل ایستاده",
      nameEn: "standing dumbbell curl",
      muscleFa: "جلوبازو",
      loadType: "PER_HAND",
      equipmentId: "dumbbell",
      implementCount: 2,
      repMin: 10,
      repMax: 15,
      clusterEligible: false,
      schematic: "curl",
      cuesFa: [
        "آرنج‌ها کنار بدن ثابت بمانند؛ تنه تاب نخورد.",
        "پایین آوردن دمبل آرام و کنترل‌شده باشد.",
      ],
      substitutes: ["cable_curl"],
    },
    cable_curl: {
      id: "cable_curl",
      nameFa: "جلوبازو سیم‌کش",
      nameEn: "cable biceps curl",
      muscleFa: "جلوبازو",
      loadType: "MACHINE_STACK",
      equipmentId: "stack",
      implementCount: 1,
      repMin: 10,
      repMax: 15,
      clusterEligible: false,
      schematic: "curl",
      cuesFa: [
        "شانه‌ها عقب و ثابت؛ دسته را تا انقباض کامل بالا بیاور.",
        "در پایین آرنج‌ها را ناگهانی رها نکن.",
      ],
      substitutes: ["dumbbell_curl"],
    },
    hanging_knee_raise: {
      id: "hanging_knee_raise",
      nameFa: "بالاآوردن زانو آویزان",
      nameEn: "hanging knee raise",
      muscleFa: "میان‌تنه",
      loadType: "BODYWEIGHT",
      equipmentId: "bodyweight_assist",
      implementCount: 1,
      repMin: 8,
      repMax: 15,
      clusterEligible: false,
      schematic: "hang",
      cuesFa: [
        "لگن را کمی به بالا بپیچان و زانوها را بدون تاب خوردن بالا بیاور.",
        "پایین آوردن پاها آرام باشد تا حرکت نوسانی نشود.",
      ],
      substitutes: ["captains_chair_knee_raise"],
    },
    captains_chair_knee_raise: {
      id: "captains_chair_knee_raise",
      nameFa: "بالاآوردن زانو روی دستگاه (captain's chair)",
      nameEn: "captains chair knee raise",
      muscleFa: "میان‌تنه",
      loadType: "BODYWEIGHT",
      equipmentId: "bodyweight_assist",
      implementCount: 1,
      repMin: 10,
      repMax: 15,
      clusterEligible: false,
      schematic: "hang",
      cuesFa: [
        "پشت را کامل به تکیه‌گاه بچسبان و ساعدها را محکم تکیه بده.",
        "زانوها را تا بالاتر از لگن جمع کن و آرام برگرد.",
      ],
      substitutes: ["hanging_knee_raise"],
    },
  };

  /* Synthetic prior session history (never owner's personal data) */
  const HISTORY = {
    barbell_bench_press: {
      lastText: "۷۰ کیلو × (۲+۲+۲، ۲+۲+۲، ۲+۲+۲، ۲+۲+۱) · مناسب",
      targetGrams: 70000,
      targetReps: 2,
      whyFa: "دفعه قبل یک خوشه ۲+۲+۱ شد؛ امروز همین ۷۰ کیلو می‌ماند.",
      records: [
        { date: "۱۴۰۵/۰۹/۱۳", loadGrams: 70000, repsText: "۲+۲+۲ · ۲+۲+۲ · ۲+۲+۲ · ۲+۲+۱", rating: "OK" },
        { date: "۱۴۰۵/۰۹/۰۶", loadGrams: 67500, repsText: "۴×(۲+۲+۲)", rating: "OK" },
      ],
    },
    dumbbell_bench_press: {
      lastText: "۲۵ کیلو × ۱۰، ۱۰، ۹ · مناسب",
      targetGrams: 25000,
      targetReps: 11,
      whyFa: "دفعه قبل ۱۰ تکرار مناسب زدی؛ امروز هدف ۱۱ تکرار است.",
      records: [{ date: "۱۴۰۵/۰۹/۰۲", loadGrams: 25000, repsText: "۱۰، ۱۰، ۹", rating: "OK" }],
    },
    machine_chest_press: {
      lastText: "۵۵ کیلو × ۱۰، ۱۰، ۱۰ · مناسب",
      targetGrams: 55000,
      targetReps: 11,
      whyFa: "هدف امروز ۱ تکرار بیشتر از دفعه قبل است.",
      records: [{ date: "۱۴۰۵/۰۸/۲۸", loadGrams: 55000, repsText: "۱۰، ۱۰، ۱۰", rating: "OK" }],
    },
    chest_supported_row: {
      lastText: "۲۲٫۵ کیلو × ۱۰، ۱۰، ۹ · مناسب",
      targetGrams: 22500,
      targetReps: 11,
      whyFa: "دفعه قبل ۱۰ تکرار مناسب زدی؛ امروز هدف ۱۱ تکرار است.",
      records: [
        { date: "۱۴۰۵/۰۹/۱۳", loadGrams: 22500, repsText: "۱۰، ۱۰، ۹", rating: "OK" },
        { date: "۱۴۰۵/۰۹/۰۶", loadGrams: 22500, repsText: "۹، ۹، ۸", rating: "OK" },
      ],
    },
    one_arm_dumbbell_row: {
      lastText: "۲۵ کیلو × ۱۰، ۱۰، ۱۰ · مناسب",
      targetGrams: 25000,
      targetReps: 11,
      whyFa: "یک دمبل در هر سمت؛ امروز هدف ۱۱ تکرار است.",
      records: [{ date: "۱۴۰۵/۰۸/۳۰", loadGrams: 25000, repsText: "۱۰، ۱۰، ۱۰", rating: "OK" }],
    },
    seated_cable_row: {
      lastText: "۵۵ کیلو × ۱۰، ۹، ۹ · مناسب",
      targetGrams: 55000,
      targetReps: 11,
      whyFa: "وزنه ثابت می‌ماند؛ امروز ۱۱ تکرار بزن.",
      records: [{ date: "۱۴۰۵/۰۹/۱۰", loadGrams: 55000, repsText: "۱۰، ۹، ۹", rating: "OK" }],
    },
    /* Intentionally NO HISTORY for seated_dumbbell_shoulder_press -> tests SES-02! */
    seated_dumbbell_shoulder_press: null,
    machine_shoulder_press: null,
    dumbbell_lateral_raise: {
      lastText: "۷٫۵ کیلو × ۱۵، ۱۵، ۱۵ · مناسب",
      targetGrams: 7500,
      targetReps: 16,
      whyFa: "پله بعدی دمبل پرش بزرگی است؛ اول تا ۱۷ تکرار برو.",
      records: [{ date: "۱۴۰۵/۰۹/۱۰", loadGrams: 7500, repsText: "۱۵، ۱۵، ۱۵", rating: "OK" }],
    },
    lat_pulldown: {
      lastText: "۵۰ کیلو × ۱۲، ۱۲، ۱۲ · مناسب (۲ جلسه پیاپی)",
      targetGrams: 55000,
      targetReps: 8,
      whyFa: "دو جلسه پشت‌سرهم به ۱۲ تکرار رسیدی؛ یک پله (۵ کیلو) بالا رفتیم.",
      records: [
        { date: "۱۴۰۵/۰۹/۱۳", loadGrams: 50000, repsText: "۱۲، ۱۲، ۱۲", rating: "OK" },
        { date: "۱۴۰۵/۰۹/۰۶", loadGrams: 50000, repsText: "۱۲، ۱۲، ۱۲", rating: "OK" },
      ],
    },
    pull_up: {
      lastText: "۲۰ کیلو کمک × ۸، ۸، ۷ · مناسب",
      targetGrams: -20000,
      targetReps: 9,
      whyFa: "کمک ثابت می‌ماند؛ هدف امروز ۹ تکرار است.",
      records: [{ date: "۱۴۰۵/۰۹/۱۰", loadGrams: -20000, repsText: "۸، ۸، ۷", rating: "OK" }],
    },
    cable_triceps_pushdown: {
      lastText: "۲۵ کیلو × ۱۳، ۱۳، ۱۲ · آسان",
      targetGrams: 25000,
      targetReps: 14,
      whyFa: "دفعه قبل ۱۳ تکرار آسان زدی؛ امروز هدف ۱۴ تکرار است.",
      records: [{ date: "۱۴۰۵/۰۹/۱۳", loadGrams: 25000, repsText: "۱۳، ۱۳، ۱۲", rating: "EASY" }],
    },
    overhead_cable_triceps_extension: null,
    dumbbell_curl: {
      lastText: "۱۲٫۵ کیلو × ۱۲، ۱۲، ۱۱ · مناسب",
      targetGrams: 12500,
      targetReps: 13,
      whyFa: "وزنه ثابت می‌ماند؛ امروز هدف ۱۳ تکرار است.",
      records: [{ date: "۱۴۰۵/۰۹/۱۳", loadGrams: 12500, repsText: "۱۲، ۱۲، ۱۱", rating: "OK" }],
    },
    cable_curl: null,
    hanging_knee_raise: {
      lastText: "وزن بدن × ۱۲، ۱۲، ۱۱ · مناسب",
      targetGrams: 0,
      targetReps: 13,
      whyFa: "حرکت وزن بدن؛ امروز هدف ۱۳ تکرار است.",
      records: [{ date: "۱۴۰۵/۰۹/۱۳", loadGrams: 0, repsText: "۱۲، ۱۲، ۱۱", rating: "OK" }],
    },
    captains_chair_knee_raise: {
      lastText: "وزن بدن × ۱۲، ۱۲، ۱۲ · مناسب",
      targetGrams: 0,
      targetReps: 13,
      whyFa: "حرکت وزن بدن؛ امروز هدف ۱۳ تکرار است.",
      records: [{ date: "۱۴۰۵/۰۹/۰۸", loadGrams: 0, repsText: "۱۲، ۱۲، ۱۲", rating: "OK" }],
    },
  };

  /* Exact Upper A template from PRD 7.1 */
  const UPPER_A_TEMPLATE = [
    { order: 0, exerciseId: "barbell_bench_press", fullSets: 4, shortSets: 3, isCluster: true, restSec: 150, intraSec: 20 },
    { order: 1, exerciseId: "chest_supported_row", fullSets: 3, shortSets: 2, isCluster: false, restSec: 90, intraSec: 0 },
    { order: 2, exerciseId: "seated_dumbbell_shoulder_press", fullSets: 3, shortSets: 2, isCluster: false, restSec: 90, intraSec: 0 },
    { order: 3, exerciseId: "lat_pulldown", fullSets: 3, shortSets: 0, isCluster: false, restSec: 90, intraSec: 0 },
    { order: 4, exerciseId: "cable_triceps_pushdown", fullSets: 3, shortSets: 0, isCluster: false, restSec: 60, intraSec: 0 },
    { order: 5, exerciseId: "dumbbell_curl", fullSets: 3, shortSets: 0, isCluster: false, restSec: 60, intraSec: 0 },
    { order: 6, exerciseId: "hanging_knee_raise", fullSets: 3, shortSets: 0, isCluster: false, restSec: 60, intraSec: 0 },
  ];

  const BODY_AREAS = [
    { id: "SHOULDER", label: "شانه" },
    { id: "LOWER_BACK", label: "کمر" },
    { id: "KNEE", label: "زانو" },
    { id: "ELBOW", label: "آرنج" },
    { id: "WRIST", label: "مچ دست" },
    { id: "NECK", label: "گردن" },
    { id: "CHEST", label: "سینه" },
    { id: "UPPER_BACK", label: "بالای کمر" },
    { id: "HIP", label: "لگن" },
    { id: "ANKLE", label: "مچ پا" },
    { id: "OTHER", label: "سایر" },
  ];

  const RATING_FA = { EASY: "آسان", OK: "مناسب", HARD: "سنگین" };

  /* ==================== LOAD LABELING (SES-06 + ONB-03) ==================== */
  function getDisplayGrams(exercise, storedGrams) {
    if (storedGrams == null) return null;
    if (exercise.loadType === "PER_HAND" && exercise.implementCount === 2 && state.dumbbellMode === "BOTH_HANDS") {
      return storedGrams * 2;
    }
    return storedGrams;
  }

  function toStoredGrams(exercise, inputGrams) {
    if (inputGrams == null) return null;
    if (exercise.loadType === "PER_HAND" && exercise.implementCount === 2 && state.dumbbellMode === "BOTH_HANDS") {
      return Math.round(inputGrams / 2);
    }
    return inputGrams;
  }

  function getLoadLabel(exercise, storedGrams) {
    switch (exercise.loadType) {
      case "TOTAL":
        return "مجموع (با میله ۲۰ کیلویی)";
      case "PER_HAND":
        if (exercise.implementCount === 1) return "یک دمبل";
        return state.dumbbellMode === "BOTH_HANDS" ? "مجموع دو دست" : "هر دست";
      case "PLATES_ADDED":
        return "صفحه‌ی اضافه‌شده، بدون وزن دستگاه";
      case "MACHINE_STACK":
        return "عدد روی دستگاه";
      case "BODYWEIGHT":
        if (storedGrams == null || storedGrams === 0) return "وزن بدن";
        if (storedGrams > 0) return "وزنه‌ی اضافه به وزن بدن";
        return "کمک دستگاه/کش";
      default:
        return "";
    }
  }

  function formatLoadShort(exercise, storedGrams) {
    if (storedGrams == null) return "—";
    if (exercise.loadType === "BODYWEIGHT") {
      if (storedGrams === 0) return "وزن بدن";
      if (storedGrams > 0) return `${formatSignedKg(storedGrams)} کیلو اضافه`;
      return `${formatKgNumber(storedGrams)} کیلو کمک`;
    }
    const disp = getDisplayGrams(exercise, storedGrams);
    const shortTag = exercise.loadType === "TOTAL" ? "مجموع با میله" : getLoadLabel(exercise, storedGrams);
    return `${formatKgNumber(disp)} کیلو (${shortTag})`;
  }

  /* ==================== NEUTRAL SVG MOVEMENT SCHEMATICS ==================== */
  function renderSchematicSvg(kind) {
    const common = 'class="schematic-svg" viewBox="0 0 64 46" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"';
    switch (kind) {
      case "bench":
        return `<svg ${common}>
          <line x1="10" y1="36" x2="54" y2="36" stroke-width="3"/>
          <line x1="16" y1="36" x2="16" y2="43"/>
          <line x1="48" y1="36" x2="48" y2="43"/>
          <g class="anim-bar">
            <line x1="12" y1="18" x2="52" y2="18" stroke="var(--accent)" stroke-width="2.6"/>
            <rect x="8" y="12" width="4" height="12" fill="var(--accent)" stroke="none" rx="1"/>
            <rect x="52" y="12" width="4" height="12" fill="var(--accent)" stroke="none" rx="1"/>
          </g>
          <path d="M32 7 L32 29 M28 11 L32 7 L36 11" stroke-width="1.6" opacity="0.65"/>
        </svg>`;
      case "row":
        return `<svg ${common}>
          <line x1="14" y1="38" x2="46" y2="20" stroke-width="3"/>
          <g class="anim-bar">
            <circle cx="34" cy="30" r="4" fill="var(--accent)" stroke="none"/>
            <line x1="28" y1="30" x2="40" y2="30" stroke="var(--accent)" stroke-width="2.5"/>
          </g>
          <path d="M50 32 L50 14 M46 18 L50 14 L54 18" stroke-width="1.6" opacity="0.65"/>
        </svg>`;
      case "overhead":
        return `<svg ${common}>
          <line x1="20" y1="40" x2="44" y2="40" stroke-width="2.6"/>
          <line x1="24" y1="22" x2="24" y2="40" stroke-width="2.4"/>
          <g class="anim-bar">
            <rect x="14" y="12" width="12" height="4" rx="1.5" fill="var(--accent)" stroke="none"/>
            <rect x="38" y="12" width="12" height="4" rx="1.5" fill="var(--accent)" stroke="none"/>
          </g>
          <path d="M32 30 L32 8 M28 12 L32 8 L36 12" stroke-width="1.6" opacity="0.65"/>
        </svg>`;
      case "pulldown":
        return `<svg ${common}>
          <line x1="10" y1="6" x2="54" y2="6" stroke-width="2.4"/>
          <line x1="32" y1="6" x2="32" y2="17" stroke-dasharray="2 2"/>
          <g class="anim-bar">
            <path d="M14 19 L22 15 L42 15 L50 19" stroke="var(--accent)" stroke-width="2.8"/>
          </g>
          <path d="M32 23 L32 38 M28 34 L32 38 L36 34" stroke-width="1.6" opacity="0.65"/>
        </svg>`;
      case "pushdown":
        return `<svg ${common}>
          <line x1="32" y1="5" x2="32" y2="20" stroke-dasharray="2 2"/>
          <g class="anim-bar">
            <line x1="20" y1="22" x2="44" y2="22" stroke="var(--accent)" stroke-width="3"/>
          </g>
          <path d="M32 26 L32 40 M28 36 L32 40 L36 36" stroke-width="1.6" opacity="0.65"/>
        </svg>`;
      case "curl":
        return `<svg ${common}>
          <path d="M22 36 A16 16 0 0 1 42 18" stroke-width="1.8" stroke-dasharray="3 2" opacity="0.7"/>
          <g class="anim-bar">
            <rect x="34" y="16" width="14" height="5" rx="2" fill="var(--accent)" stroke="none"/>
          </g>
          <circle cx="22" cy="36" r="3" fill="currentColor" stroke="none"/>
        </svg>`;
      default:
        return `<svg ${common}>
          <line x1="12" y1="8" x2="52" y2="8" stroke-width="2.8"/>
          <line x1="24" y1="8" x2="24" y2="22"/>
          <line x1="40" y1="8" x2="40" y2="22"/>
          <g class="anim-bar">
            <path d="M26 24 L38 24 L44 34" stroke="var(--accent)" stroke-width="2.8"/>
          </g>
          <path d="M52 36 L52 20 M48 24 L52 20 L56 24" stroke-width="1.6" opacity="0.65"/>
        </svg>`;
    }
  }

  /* ==================== APP STATE ==================== */
  const state = {
    direction: "a", // 'a' | 'b'
    theme: "light", // 'light' | 'dark'
    scale: "100", // '100' | '130'
    protoDrawerOpen: false,
    dumbbellMode: "PER_HAND", // 'PER_HAND' | 'BOTH_HANDS'
    homeEmptyMode: false,
    previewAllFiltered: false,
    simulateDbError: false,
    soundEnabled: true,

    screen: "home", // 'home' | 'preview' | 'warmup_card' | 'session' | 'summary'
    previewVariant: "FULL", // 'FULL' | 'SHORT'
    previewSwaps: {}, // slotOrder -> exerciseId
    suspendedExercises: new Set(),

    session: null, // Active session object
    timerTickHandle: null,
    tapGuardUntil: 0,
    lastLoggedPosKey: null,
    toastTimer: null,

    // Active sheet: null | 'keypad' | 'pain' | 'substitute' | 'edit_last' | 'exercise_info'
    sheet: null,
    sheetContext: null,
  };

  /* ==================== PERSISTENCE (SIMULATES PROCESS DEATH RECOVERY) ==================== */
  function persistSession() {
    try {
      if (state.session) {
        localStorage.setItem(STORAGE_KEY, JSON.stringify(state.session));
      } else {
        localStorage.removeItem(STORAGE_KEY);
      }
    } catch (_) {
      /* file:// may restrict storage; prototype still works in-memory */
    }
  }

  function loadPersistedSession() {
    try {
      const raw = localStorage.getItem(STORAGE_KEY);
      if (!raw) return null;
      return JSON.parse(raw);
    } catch (_) {
      return null;
    }
  }

  /* ==================== BUILD SESSION SLOTS ==================== */
  function buildPreviewSlots(variant, swaps) {
    const out = [];
    for (const row of UPPER_A_TEMPLATE) {
      const plannedSets = variant === "SHORT" ? row.shortSets : row.fullSets;
      if (plannedSets <= 0) continue;
      const exId = swaps[row.order] || row.exerciseId;
      const ex = EXERCISES[exId];
      const isCluster = row.isCluster && ex.clusterEligible;
      out.push({
        order: row.order,
        plannedExerciseId: row.exerciseId,
        exerciseId: exId,
        plannedSets: isCluster ? plannedSets : (row.isCluster && !ex.clusterEligible ? 3 : plannedSets),
        isCluster,
        restSec: isCluster ? 150 : row.restSec,
        intraSec: isCluster ? 20 : 0,
      });
    }
    return out;
  }

  function buildWarmupSetsForFirstSlot(firstSlot) {
    const ex = EXERCISES[firstSlot.exerciseId];
    const eq = EQUIPMENT[ex.equipmentId];
    const hist = HISTORY[firstSlot.exerciseId];
    if (!hist || hist.targetGrams == null || ex.loadType === "BODYWEIGHT") {
      return [
        { warmupIndex: 0, loadGrams: null, reps: 8, pctLabel: "سبک" },
        { warmupIndex: 1, loadGrams: null, reps: 5, pctLabel: "متوسط" },
      ];
    }
    const base = hist.targetGrams;
    return [
      { warmupIndex: 0, loadGrams: roundDownLoad(base * 0.4, eq.availableLoads), reps: 8, pctLabel: "۴۰٪" },
      { warmupIndex: 1, loadGrams: roundDownLoad(base * 0.6, eq.availableLoads), reps: 5, pctLabel: "۶۰٪" },
      { warmupIndex: 2, loadGrams: roundDownLoad(base * 0.8, eq.availableLoads), reps: 3, pctLabel: "۸۰٪" },
    ];
  }

  function initInputsForPosition(session) {
    const slot = session.slots[session.slotIdx];
    if (!slot) return;
    const ex = EXERCISES[slot.exerciseId];
    const hist = HISTORY[slot.exerciseId];

    if (session.inWarmup) {
      const wSet = session.warmupSets[session.warmupIdx];
      session.inputLoadGrams = wSet ? wSet.loadGrams : null;
      session.inputReps = wSet ? wSet.reps : 8;
      return;
    }

    // If user already logged a set in this slot today, carry forward that real weight!
    const priorToday = [...session.logs]
      .reverse()
      .find((l) => !l.isWarmup && l.slotOrder === slot.order && l.status === "DONE");

    if (priorToday) {
      session.inputLoadGrams = priorToday.loadGrams;
      session.inputReps = slot.isCluster ? 2 : priorToday.reps;
    } else if (hist) {
      session.inputLoadGrams = hist.targetGrams;
      session.inputReps = slot.isCluster ? 2 : hist.targetReps;
    } else {
      session.inputLoadGrams = null; // SES-02: empty load for first-time exercise
      session.inputReps = slot.isCluster ? 2 : ex.repMin;
    }
  }

  function startNewSession(variant, skipWarmupCard = false) {
    const slots = buildPreviewSlots(variant, state.previewSwaps);
    const warmupSets = buildWarmupSetsForFirstSlot(slots[0]);
    const session = {
      id: Date.now(),
      nameFa: "بالاتنه ۱ (Upper A)",
      variant,
      startedAt: Date.now(),
      slots,
      warmupCardDone: skipWarmupCard,
      warmupSets,
      inWarmup: !skipWarmupCard,
      warmupIdx: 0,
      slotIdx: 0,
      setIdx: 0, // 0-based working set index within slot
      clusterPart: 0, // 0, 1, 2
      clusterBuffer: [], // reps logged in current cluster parts 0..1
      inputLoadGrams: null,
      inputReps: 8,
      timer: null, // { kind: 'REST'|'CLUSTER_INTRA'|'CLUSTER_INTER', endsAt, totalSec }
      logs: [], // { id, posKey, slotOrder, exerciseId, isWarmup, setIndex, loadGrams, reps, clusterReps?, rating?, status, loggedAt }
      painEvents: [], // { exerciseId, areaId, areaFa, noteFa, createdAt }
      dbErrorMsg: null,
    };
    if (skipWarmupCard) {
      session.inWarmup = false;
    }
    initInputsForPosition(session);
    state.session = session;
    state.lastLoggedPosKey = null;
    state.screen = skipWarmupCard ? "session" : "warmup_card";
    persistSession();
    startTimerLoop();
    render();
  }

  function currentPositionKey(s) {
    if (!s) return "";
    if (s.inWarmup) return `${s.id}:W:${s.warmupIdx}`;
    return `${s.id}:${s.slotIdx}:${s.setIdx}:${s.clusterPart}`;
  }

  /* ==================== TIMER & SOUND ==================== */
  function beepDone() {
    if (!state.soundEnabled) return;
    try {
      if (navigator.vibrate) navigator.vibrate([90, 50, 120]);
      const Ctx = window.AudioContext || window.webkitAudioContext;
      if (!Ctx) return;
      const ctx = new Ctx();
      const osc = ctx.createOscillator();
      const gain = ctx.createGain();
      osc.type = "sine";
      osc.frequency.value = 880;
      gain.gain.value = 0.08;
      osc.connect(gain);
      gain.connect(ctx.destination);
      osc.start();
      osc.stop(ctx.currentTime + 0.16);
    } catch (_) {
      /* ignore audio errors */
    }
  }

  function startRestTimer(kind, seconds) {
    if (!state.session) return;
    state.session.timer = {
      kind,
      totalSec: seconds,
      endsAt: Date.now() + seconds * 1000,
    };
    persistSession();
    startTimerLoop();
  }

  function clearRestTimer(applyGuard = true) {
    if (!state.session) return;
    state.session.timer = null;
    if (applyGuard) {
      state.tapGuardUntil = Date.now() + 400; // TMR-01: 400ms anti-accidental tap guard!
      setTimeout(() => {
        if (state.screen === "session") render();
      }, 420);
    }
    persistSession();
  }

  function startTimerLoop() {
    if (state.timerTickHandle) clearInterval(state.timerTickHandle);
    state.timerTickHandle = setInterval(() => {
      const s = state.session;
      if (!s || !s.timer) return;
      const remMs = s.timer.endsAt - Date.now();
      if (remMs <= 0) {
        clearRestTimer(true);
        beepDone();
        showToast("زمان استراحت تمام شد — آماده ست بعدی");
        render();
      } else if (state.screen === "session" || state.screen === "home") {
        updateTimerDomOnly();
      }
    }, 250);
  }

  function updateTimerDomOnly() {
    const s = state.session;
    if (!s || !s.timer) return;
    const remSec = Math.max(0, (s.timer.endsAt - Date.now()) / 1000);
    const clockEl = document.getElementById("live-timer-clock");
    const barEl = document.getElementById("live-timer-bar");
    const homeBannerTimer = document.getElementById("home-resume-timer");
    if (clockEl) clockEl.textContent = formatClock(remSec);
    if (barEl) {
      const pct = Math.max(0, Math.min(100, (remSec / Math.max(1, s.timer.totalSec)) * 100));
      barEl.style.width = `${pct}%`;
    }
    if (homeBannerTimer) {
      homeBannerTimer.innerHTML = `تایمر فعال: <span class="ltr-num">${formatClock(remSec)}</span>`;
    }
  }

  /* ==================== LOGGING ACTIONS (1-TAP, DOUBLE-TAP SAFE, UNDO) ==================== */
  function showToast(msg) {
    const el = document.getElementById("app-toast");
    if (!el) return;
    el.textContent = msg;
    el.classList.add("show");
    if (state.toastTimer) clearTimeout(state.toastTimer);
    state.toastTimer = setTimeout(() => el.classList.remove("show"), 2600);
  }

  function advancePosition(s) {
    if (s.inWarmup) {
      if (s.warmupIdx + 1 < s.warmupSets.length) {
        s.warmupIdx += 1;
      } else {
        s.inWarmup = false;
        s.slotIdx = 0;
        s.setIdx = 0;
        s.clusterPart = 0;
        s.clusterBuffer = [];
      }
      initInputsForPosition(s);
      return;
    }

    const slot = s.slots[s.slotIdx];
    if (s.setIdx + 1 < slot.plannedSets) {
      s.setIdx += 1;
      s.clusterPart = 0;
      s.clusterBuffer = [];
      initInputsForPosition(s);
    } else if (s.slotIdx + 1 < s.slots.length) {
      s.slotIdx += 1;
      s.setIdx = 0;
      s.clusterPart = 0;
      s.clusterBuffer = [];
      initInputsForPosition(s);
    } else {
      // Session finished!
      s.timer = null;
      state.screen = "summary";
    }
  }

  function logWarmupSet() {
    const s = state.session;
    if (!s || !s.inWarmup) return;
    const posKey = currentPositionKey(s);
    if (state.lastLoggedPosKey === posKey) return; // double-tap guard

    if (state.simulateDbError) {
      s.dbErrorMsg = "ست ذخیره نشد (خطای نوشتن روی حافظه). دوباره تلاش کن.";
      render();
      return;
    }
    s.dbErrorMsg = null;
    state.lastLoggedPosKey = posKey;

    const slot = s.slots[0];
    s.logs.push({
      id: Date.now() + Math.random(),
      posKey,
      slotOrder: slot.order,
      exerciseId: slot.exerciseId,
      isWarmup: true,
      setIndex: s.warmupIdx,
      loadGrams: s.inputLoadGrams ?? 0,
      reps: s.inputReps,
      clusterReps: null,
      rating: null,
      status: "DONE",
      loggedAt: Date.now(),
    });

    advancePosition(s);
    startRestTimer("REST", 45);
    persistSession();
    render();
  }

  function logNormalSet(rating) {
    const s = state.session;
    if (!s || s.inWarmup) return;
    if (Date.now() < state.tapGuardUntil) return;
    if (s.inputLoadGrams == null) return;

    const posKey = currentPositionKey(s);
    if (state.lastLoggedPosKey === posKey) return; // Contract guarantee #3: ignore double-tap

    if (state.simulateDbError) {
      s.dbErrorMsg = "ست ذخیره نشد (خطای نوشتن روی حافظه). دوباره تلاش کن.";
      render();
      return;
    }
    s.dbErrorMsg = null;
    state.lastLoggedPosKey = posKey;

    const slot = s.slots[s.slotIdx];
    s.logs.push({
      id: Date.now() + Math.random(),
      posKey,
      slotOrder: slot.order,
      exerciseId: slot.exerciseId,
      isWarmup: false,
      setIndex: s.setIdx,
      loadGrams: s.inputLoadGrams,
      reps: s.inputReps,
      clusterReps: null,
      rating,
      status: "DONE",
      loggedAt: Date.now(),
    });

    const restSec = slot.restSec;
    advancePosition(s);
    if (state.screen === "session") {
      startRestTimer("REST", restSec);
    }
    persistSession();
    render();
  }

  function logClusterMiniPart() {
    const s = state.session;
    if (!s || s.inWarmup) return;
    if (s.inputLoadGrams == null) return;
    const slot = s.slots[s.slotIdx];
    if (!slot.isCluster || s.clusterPart >= 2) return;

    const posKey = currentPositionKey(s);
    if (state.lastLoggedPosKey === posKey) return;

    if (state.simulateDbError) {
      s.dbErrorMsg = "بخش خوشه ذخیره نشد (خطای نوشتن روی حافظه). دوباره تلاش کن.";
      render();
      return;
    }
    s.dbErrorMsg = null;
    state.lastLoggedPosKey = posKey;

    s.clusterBuffer.push(s.inputReps);
    s.clusterPart += 1;
    s.inputReps = 2;
    startRestTimer("CLUSTER_INTRA", slot.intraSec || 20);
    persistSession();
    render();
  }

  function finishClusterSet(rating) {
    const s = state.session;
    if (!s || s.inWarmup) return;
    if (Date.now() < state.tapGuardUntil) return;
    if (s.inputLoadGrams == null) return;
    const slot = s.slots[s.slotIdx];
    if (!slot.isCluster || s.clusterPart !== 2) return;

    const posKey = currentPositionKey(s);
    if (state.lastLoggedPosKey === posKey) return;

    if (state.simulateDbError) {
      s.dbErrorMsg = "ست خوشه‌ای ذخیره نشد (خطای نوشتن روی حافظه). دوباره تلاش کن.";
      render();
      return;
    }
    s.dbErrorMsg = null;
    state.lastLoggedPosKey = posKey;

    const repsArr = [...s.clusterBuffer, s.inputReps];
    const totalReps = repsArr.reduce((a, b) => a + b, 0);

    s.logs.push({
      id: Date.now() + Math.random(),
      posKey,
      slotOrder: slot.order,
      exerciseId: slot.exerciseId,
      isWarmup: false,
      setIndex: s.setIdx,
      loadGrams: s.inputLoadGrams,
      reps: totalReps,
      clusterReps: repsArr,
      rating,
      status: "DONE",
      loggedAt: Date.now(),
    });

    const restSec = slot.restSec || 150;
    advancePosition(s);
    if (state.screen === "session") {
      startRestTimer("CLUSTER_INTER", restSec);
    }
    persistSession();
    render();
  }

  function undoLastAction() {
    const s = state.session;
    if (!s) return;

    // Case 1: Mid-cluster undo (revert last mini-set part)
    if (!s.inWarmup && s.clusterPart > 0 && s.clusterBuffer.length > 0) {
      const prevReps = s.clusterBuffer.pop();
      s.clusterPart -= 1;
      s.inputReps = prevReps;
      s.timer = null;
      state.lastLoggedPosKey = null;
      persistSession();
      showToast("بخش قبلی خوشه برگردانده شد");
      render();
      return;
    }

    // Case 2: Revert last logged set
    if (s.logs.length === 0) return;
    const last = s.logs.pop();
    s.timer = null;
    state.lastLoggedPosKey = null;

    if (last.isWarmup) {
      s.inWarmup = true;
      s.warmupIdx = last.setIndex;
      s.inputLoadGrams = last.loadGrams;
      s.inputReps = last.reps;
    } else {
      const slotIdx = s.slots.findIndex((sl) => sl.order === last.slotOrder);
      if (slotIdx >= 0) {
        s.inWarmup = false;
        s.slotIdx = slotIdx;
        s.setIdx = last.setIndex;
        if (last.clusterReps && last.clusterReps.length === 3) {
          s.clusterPart = 2;
          s.clusterBuffer = [last.clusterReps[0], last.clusterReps[1]];
          s.inputReps = last.clusterReps[2];
        } else {
          s.clusterPart = 0;
          s.clusterBuffer = [];
          s.inputReps = last.reps;
        }
        s.inputLoadGrams = last.loadGrams;
      }
    }
    state.screen = "session";
    persistSession();
    showToast("ست قبلی برگردانده شد");
    render();
  }

  /* ==================== SUBSTITUTES & PAIN (9.6, SES-05) ==================== */
  function getAllowedSubstitutes(exerciseId, activeSessionSlotIds) {
    const ex = EXERCISES[exerciseId];
    if (!ex) return [];
    const seen = new Set(activeSessionSlotIds);
    seen.add(exerciseId);

    const candidates = [];
    for (const id of ex.substitutes) {
      if (!seen.has(id) && EXERCISES[id] && !state.suspendedExercises.has(id)) {
        candidates.push(EXERCISES[id]);
        seen.add(id);
      }
    }
    for (const other of Object.values(EXERCISES)) {
      if (other.muscleFa === ex.muscleFa && !seen.has(other.id) && !state.suspendedExercises.has(other.id)) {
        candidates.push(other);
        seen.add(other.id);
      }
    }
    return candidates;
  }

  function submitPain(areaId, noteFa) {
    const s = state.session;
    if (!s) return;
    const slot = s.slots[s.slotIdx];
    const ex = EXERCISES[slot.exerciseId];
    const areaObj = BODY_AREAS.find((a) => a.id === areaId) || BODY_AREAS[0];

    s.painEvents.push({
      exerciseId: ex.id,
      exerciseNameFa: ex.nameFa,
      areaId: areaObj.id,
      areaFa: areaObj.label,
      noteFa: (noteFa || "").trim(),
      createdAt: Date.now(),
    });

    // Mark remaining working sets of this exercise as SKIPPED_PAIN
    const startIdx = s.inWarmup ? 0 : s.setIdx;
    for (let i = startIdx; i < slot.plannedSets; i++) {
      s.logs.push({
        id: Date.now() + Math.random() + i,
        posKey: `${s.id}:PAIN:${slot.order}:${i}`,
        slotOrder: slot.order,
        exerciseId: ex.id,
        isWarmup: false,
        setIndex: i,
        loadGrams: 0,
        reps: 0,
        clusterReps: null,
        rating: null,
        status: "SKIPPED_PAIN",
        painAreaFa: areaObj.label,
        loggedAt: Date.now(),
      });
    }

    s.inWarmup = false;
    s.timer = null;
    s.clusterPart = 0;
    s.clusterBuffer = [];
    persistSession();

    // Immediately open allowed substitute sheet
    state.sheet = "substitute";
    state.sheetContext = { mode: "pain", slotIdx: s.slotIdx, stoppedExerciseId: ex.id, areaFa: areaObj.label };
    render();
  }

  function applySessionSubstitute(newExerciseId) {
    const s = state.session;
    if (!s) return;
    const slot = s.slots[s.slotIdx];
    const newEx = EXERCISES[newExerciseId];
    const wasCluster = slot.isCluster;
    slot.exerciseId = newEx.id;
    slot.isCluster = wasCluster && newEx.clusterEligible;
    if (wasCluster && !newEx.clusterEligible) {
      slot.plannedSets = 3; // PLN-04
      slot.restSec = 90;
    }
    s.inWarmup = false;
    s.setIdx = 0;
    s.clusterPart = 0;
    s.clusterBuffer = [];
    s.timer = null;
    state.lastLoggedPosKey = null;
    initInputsForPosition(s);
    state.sheet = null;
    state.sheetContext = null;
    persistSession();
    showToast(`جایگزین شد با: ${newEx.nameFa}`);
    render();
  }

  function skipCurrentSlotAfterPain() {
    const s = state.session;
    if (!s) return;
    state.sheet = null;
    state.sheetContext = null;
    if (s.slotIdx + 1 < s.slots.length) {
      s.slotIdx += 1;
      s.setIdx = 0;
      s.clusterPart = 0;
      s.clusterBuffer = [];
      s.inWarmup = false;
      s.timer = null;
      initInputsForPosition(s);
    } else {
      state.screen = "summary";
    }
    persistSession();
    render();
  }

  /* ==================== PROTOTYPE SCENARIO SHORTCUTS ==================== */
  function jumpToScenario(key) {
    state.sheet = null;
    state.sheetContext = null;
    state.simulateDbError = false;
    state.homeEmptyMode = false;
    state.previewAllFiltered = false;

    if (key === "home") {
      state.screen = "home";
    } else if (key === "home_empty") {
      state.session = null;
      persistSession();
      state.homeEmptyMode = true;
      state.screen = "home";
    } else if (key === "preview") {
      state.screen = "preview";
    } else if (key === "warmup") {
      startNewSession("FULL", false);
      return;
    } else if (key === "cluster") {
      startNewSession("FULL", true);
      return;
    } else if (key === "cluster_p3") {
      startNewSession("FULL", true);
      state.session.clusterPart = 2;
      state.session.clusterBuffer = [2, 2];
      state.session.inputReps = 2;
      persistSession();
    } else if (key === "normal") {
      startNewSession("FULL", true);
      state.session.slotIdx = 1; // chest_supported_row
      state.session.setIdx = 1;
      state.session.logs.push({
        id: 101, posKey: "seed:1:0", slotOrder: 1, exerciseId: "chest_supported_row",
        isWarmup: false, setIndex: 0, loadGrams: 22500, reps: 11, clusterReps: null,
        rating: "OK", status: "DONE", loggedAt: Date.now() - 120000,
      });
      initInputsForPosition(state.session);
      persistSession();
    } else if (key === "rest") {
      startNewSession("FULL", true);
      state.session.slotIdx = 1;
      state.session.setIdx = 1;
      state.session.logs.push({
        id: 102, posKey: "seed:rest:0", slotOrder: 1, exerciseId: "chest_supported_row",
        isWarmup: false, setIndex: 0, loadGrams: 22500, reps: 11, clusterReps: null,
        rating: "OK", status: "DONE", loggedAt: Date.now() - 12000,
      });
      initInputsForPosition(state.session);
      startRestTimer("REST", 78);
    } else if (key === "first_time") {
      startNewSession("FULL", true);
      state.session.slotIdx = 2; // seated_dumbbell_shoulder_press (no history!)
      state.session.setIdx = 0;
      initInputsForPosition(state.session);
      persistSession();
    } else if (key === "pain") {
      startNewSession("FULL", true);
      state.session.slotIdx = 1;
      initInputsForPosition(state.session);
      state.sheet = "pain";
      state.sheetContext = { areaId: "SHOULDER", noteFa: "" };
    } else if (key === "resume") {
      startNewSession("FULL", true);
      state.session.slotIdx = 1;
      state.session.setIdx = 1;
      state.session.logs.push({
        id: 103, posKey: "seed:res:0", slotOrder: 0, exerciseId: "barbell_bench_press",
        isWarmup: false, setIndex: 0, loadGrams: 70000, reps: 6, clusterReps: [2, 2, 2],
        rating: "OK", status: "DONE", loggedAt: Date.now() - 300000,
      });
      initInputsForPosition(state.session);
      startRestTimer("REST", 64);
      state.screen = "home";
      showToast("وقفه شبیه‌سازی شد — جلسه روی حافظه ماند");
    } else if (key === "db_error") {
      startNewSession("FULL", true);
      state.session.slotIdx = 1;
      initInputsForPosition(state.session);
      state.simulateDbError = true;
      state.session.dbErrorMsg = "ست ذخیره نشد (خطای نوشتن روی حافظه). دوباره تلاش کن.";
    } else if (key === "summary") {
      startNewSession("FULL", true);
      const s = state.session;
      s.logs = [
        { id: 1, slotOrder: 0, exerciseId: "barbell_bench_press", isWarmup: true, setIndex: 0, loadGrams: 27500, reps: 8, status: "DONE" },
        { id: 2, slotOrder: 0, exerciseId: "barbell_bench_press", isWarmup: false, setIndex: 0, loadGrams: 70000, reps: 6, clusterReps: [2, 2, 2], rating: "OK", status: "DONE" },
        { id: 3, slotOrder: 0, exerciseId: "barbell_bench_press", isWarmup: false, setIndex: 1, loadGrams: 70000, reps: 6, clusterReps: [2, 2, 2], rating: "OK", status: "DONE" },
        { id: 4, slotOrder: 0, exerciseId: "barbell_bench_press", isWarmup: false, setIndex: 2, loadGrams: 70000, reps: 5, clusterReps: [2, 2, 1], rating: "HARD", status: "DONE" },
        { id: 5, slotOrder: 0, exerciseId: "barbell_bench_press", isWarmup: false, setIndex: 3, loadGrams: 70000, reps: 6, clusterReps: [2, 2, 2], rating: "OK", status: "DONE" },
        { id: 6, slotOrder: 1, exerciseId: "chest_supported_row", isWarmup: false, setIndex: 0, loadGrams: 22500, reps: 11, rating: "OK", status: "DONE" },
        { id: 7, slotOrder: 1, exerciseId: "chest_supported_row", isWarmup: false, setIndex: 1, loadGrams: 22500, reps: 11, rating: "OK", status: "DONE" },
        { id: 8, slotOrder: 1, exerciseId: "chest_supported_row", isWarmup: false, setIndex: 2, loadGrams: 22500, reps: 10, rating: "HARD", status: "DONE" },
        { id: 9, slotOrder: 2, exerciseId: "seated_dumbbell_shoulder_press", isWarmup: false, setIndex: 0, loadGrams: 15000, reps: 10, rating: "OK", status: "DONE" },
        { id: 10, slotOrder: 2, exerciseId: "seated_dumbbell_shoulder_press", isWarmup: false, setIndex: 1, loadGrams: 0, reps: 0, status: "SKIPPED_PAIN", painAreaFa: "شانه" },
        { id: 11, slotOrder: 2, exerciseId: "seated_dumbbell_shoulder_press", isWarmup: false, setIndex: 2, loadGrams: 0, reps: 0, status: "SKIPPED_PAIN", painAreaFa: "شانه" },
        { id: 12, slotOrder: 3, exerciseId: "lat_pulldown", isWarmup: false, setIndex: 0, loadGrams: 55000, reps: 8, rating: "OK", status: "DONE" },
        { id: 13, slotOrder: 3, exerciseId: "lat_pulldown", isWarmup: false, setIndex: 1, loadGrams: 55000, reps: 8, rating: "OK", status: "DONE" },
        { id: 14, slotOrder: 3, exerciseId: "lat_pulldown", isWarmup: false, setIndex: 2, loadGrams: 55000, reps: 8, rating: "EASY", status: "DONE" },
      ];
      s.painEvents = [
        { exerciseId: "seated_dumbbell_shoulder_press", exerciseNameFa: "پرس سرشانه دمبل نشسته", areaId: "SHOULDER", areaFa: "شانه", noteFa: "کشش خفیف در بالا بردن" },
      ];
      s.timer = null;
      state.screen = "summary";
    }
    render();
  }

  /* ==================== RENDERING ==================== */
  function syncRootAttrs() {
    const html = document.documentElement;
    html.setAttribute("data-direction", state.direction);
    html.setAttribute("data-theme", state.theme);
    html.setAttribute("data-scale", state.scale);
  }

  function renderProtoBar() {
    const scenarios = [
      ["home", "خانه"],
      ["home_empty", "خانه خالی"],
      ["preview", "پیش‌نمایش"],
      ["warmup", "گرم‌کردن"],
      ["cluster", "خوشه‌ای ۱"],
      ["cluster_p3", "خوشه‌ای ۳"],
      ["normal", "ست عادی"],
      ["rest", "تایمر استراحت"],
      ["first_time", "اولین ثبت"],
      ["pain", "درد"],
      ["resume", "وقفه/ادامه"],
      ["db_error", "خطای ذخیره"],
      ["summary", "خلاصه"],
    ];

    return `
      <div class="proto-bar" role="region" aria-label="نوار آزمایش پروتوتایپ">
        <div class="proto-bar-head">
          <span class="proto-tag">آزمایش B1</span>
          <div class="proto-quick-pills">
            <button class="proto-pill ${state.direction === "a" ? "active" : ""}" data-action="set-dir" data-val="a">سبک ۱</button>
            <button class="proto-pill ${state.direction === "b" ? "active" : ""}" data-action="set-dir" data-val="b">سبک ۲</button>
            <button class="proto-pill" data-action="toggle-theme">${state.theme === "light" ? "تیره" : "روشن"}</button>
            <button class="proto-pill ${state.scale === "130" ? "active" : ""}" data-action="toggle-scale">${toFa(state.scale)}٪</button>
            <button class="proto-pill ${state.protoDrawerOpen ? "active" : ""}" data-action="toggle-drawer">سناریوها ▾</button>
          </div>
        </div>
        <div class="proto-drawer ${state.protoDrawerOpen ? "open" : ""}">
          <div class="proto-row">
            <span class="proto-row-label">پرش به صفحه:</span>
            ${scenarios.map(([k, lbl]) => `<button class="proto-pill" data-action="scenario" data-val="${k}">${lbl}</button>`).join("")}
          </div>
          <div class="proto-row">
            <span class="proto-row-label">تنظیم آزمایشی:</span>
            <button class="proto-pill ${state.dumbbellMode === "BOTH_HANDS" ? "active" : ""}" data-action="toggle-db-mode">
              دمبل: ${state.dumbbellMode === "PER_HAND" ? "هر دست" : "مجموع دو دست"}
            </button>
            <button class="proto-pill ${state.simulateDbError ? "active" : ""}" data-action="toggle-db-err">
              خطای ذخیره: ${state.simulateDbError ? "روشن" : "خاموش"}
            </button>
            <button class="proto-pill" data-action="toggle-sound">
              صدای تایمر: ${state.soundEnabled ? "روشن" : "خاموش"}
            </button>
          </div>
        </div>
      </div>
    `;
  }

  function renderHome() {
    const s = state.session;
    const hasActive = Boolean(s);
    let resumeBlock = "";
    if (hasActive) {
      const slot = s.slots[s.slotIdx] || s.slots[0];
      const ex = EXERCISES[slot.exerciseId];
      const remSec = s.timer ? Math.max(0, (s.timer.endsAt - Date.now()) / 1000) : 0;
      const doneCount = s.logs.filter((l) => !l.isWarmup && l.status === "DONE").length;
      resumeBlock = `
        <div class="banner accent">
          <div style="display:flex;justify-content:space-between;align-items:center;gap:6px;">
            <strong>جلسه نیمه‌تمام داری</strong>
            <span class="badge">${toFa(doneCount)} ست ثبت‌شده</span>
          </div>
          <div style="font-size:0.84rem;color:var(--ink-muted);">
            ${s.nameFa}<span class="sep">|</span>${s.inWarmup ? "در حال گرم‌کردن" : `${ex.nameFa} (ست ${toFa(s.setIdx + 1)})`}
            ${s.timer && remSec > 0 ? `<div id="home-resume-timer" style="color:var(--accent);font-weight:800;margin-top:3px;">تایمر فعال: <span class="ltr-num">${formatClock(remSec)}</span></div>` : ""}
          </div>
          <div class="btn-row">
            <button class="btn-primary" data-action="resume-session">ادامه جلسه</button>
            <button class="btn-secondary" data-action="finish-session">پایان با همین ست‌ها</button>
          </div>
        </div>
      `;
    }

    if (state.homeEmptyMode) {
      return `
        <div class="screen">
          <div class="topbar">
            <div class="topbar-title-group">
              <span class="topbar-title">بدن‌سازی</span>
              <span class="topbar-sub">پنج‌شنبه ۲۰ آذر ۱۴۰۵ · آفلاین</span>
            </div>
            <span class="badge">اولین جلسه</span>
          </div>
          <div class="screen-scroll">
            <div class="home-hero">
              <span class="section-label">شروع چرخه چهارروزه</span>
              <div class="home-session-name">اولین جلسه‌ات را شروع کن</div>
              <div style="font-size:0.88rem;color:var(--ink-muted);">
                همه حرکات بدون تماس با زمین انتخاب شده‌اند. برای حرکات بی‌سابقه، وزنه شروع را خودت انتخاب می‌کنی و از جلسه بعد پیشنهادها دقیق‌تر می‌شوند.
              </div>
              <button class="btn-primary" data-action="go-preview">مشاهده و شروع بالاتنه ۱</button>
            </div>
            <div class="banner warn">
              <strong style="font-size:0.84rem;">یادآوری سلامت</strong>
              <span style="font-size:0.78rem;">جدول محدودیت‌های سلامت هنوز توسط متخصص بازبینی نشده است. در هر زمان با دکمه «درد داشتم» می‌توانی حرکت را متوقف کنی.</span>
            </div>
          </div>
        </div>
      `;
    }

    return `
      <div class="screen">
        <div class="topbar">
          <div class="topbar-title-group">
            <span class="topbar-title">بدن‌سازی</span>
            <span class="topbar-sub">پنج‌شنبه ۲۰ آذر ۱۴۰۵ · حالت آفلاین آماده</span>
          </div>
          <span class="badge">بدون زمین</span>
        </div>

        <div class="screen-scroll">
          ${resumeBlock}

          <div class="home-hero">
            <span class="section-label">جلسه بعدی در چرخه</span>
            <div class="home-session-name">بالاتنه ۱ — Upper A</div>
            <div style="font-size:0.84rem;color:var(--ink-muted);">
              ۷ حرکت<span class="sep">|</span>۲۲ ست کاری<span class="sep">|</span>حدود ۵۵ تا ۷۰ دقیقه<span class="sep">|</span>۱ حرکت خوشه‌ای (پرس سینه هالتر)
            </div>
            <button class="btn-primary" data-action="go-preview">
              ${hasActive ? "پیش‌نمایش جلسه تازه" : "شروع جلسه امروز"}
            </button>
            <button class="btn-secondary" data-action="quick-short-preview">
              وقت کمتر دارم — نسخه کوتاه (~۲۵ دقیقه)
            </button>
          </div>

          <div class="home-meta-grid">
            <div class="metric-cell">
              <span class="metric-val">${toFa(2)} از ${toFa(4)}</span>
              <span class="metric-lbl">جلسه این هفته</span>
            </div>
            <div class="metric-cell">
              <span class="metric-val">${toFa(2)} روز</span>
              <span class="metric-lbl">مانده تا جمعه</span>
            </div>
            <div class="metric-cell">
              <span class="metric-val">${toFa(5)} هفته</span>
              <span class="metric-lbl">زنجیره (۱ سپر)</span>
            </div>
          </div>

          <!-- Honest, non-shaming missed-day card with real numbers -->
          <div class="missed-card">
            <span class="section-label">گزارش واقعی این هفته (نمونه یادآور غیبت)</span>
            <div class="missed-numbers">
              جلسه «پایین‌تنه ۱» دیروز انجام نشد. این هفته <strong>${toFa(13)} ست چهارسر</strong> و <strong>${toFa(6)} ست همسترینگ</strong> هنوز باقی مانده و تا جمعه <strong>${toFa(2)} روز</strong> وقت داری.
            </div>
            <div style="font-size:0.76rem;color:var(--ink-muted);">
              چرخه سر جایش می‌ماند؛ اگر امروز جبرانش کنی زنجیره ۵ هفته‌ای بدون مصرف سپر ادامه پیدا می‌کند.
            </div>
          </div>

          <div class="divider-box" style="font-size:0.78rem;color:var(--ink-muted);">
            <strong>تذکر شفافیت سلامت:</strong> نگاشت محدودیت‌های سلامت هنوز توسط متخصص بازبینی نشده است. همه داده‌ها فقط روی همین گوشی ذخیره می‌شوند.
          </div>
        </div>
      </div>
    `;
  }

  function renderPreview() {
    const slots = buildPreviewSlots(state.previewVariant, state.previewSwaps);
    const totalSets = slots.reduce((sum, sl) => sum + sl.plannedSets, 0);
    const approxMin = state.previewVariant === "SHORT" ? "۲۵" : "۶۰";

    return `
      <div class="screen">
        <div class="topbar">
          <div class="topbar-right">
            <button class="icon-btn" data-action="go-home">بازگشت</button>
            <div class="topbar-title-group">
              <span class="topbar-title">پیش‌نمایش بالاتنه ۱</span>
              <span class="topbar-sub">${toFa(slots.length)} حرکت<span class="sep">|</span>${toFa(totalSets)} ست<span class="sep">|</span>حدود ${approxMin} دقیقه</span>
            </div>
          </div>
          <button class="mini-chip-btn" data-action="toggle-preview-empty">
            ${state.previewAllFiltered ? "بازگردانی" : "تست خالی"}
          </button>
        </div>

        <div class="screen-scroll">
          <div class="seg-control" role="tablist">
            <button class="seg-btn ${state.previewVariant === "FULL" ? "active" : ""}" data-action="set-variant" data-val="FULL">
              <span>نسخه کامل</span>
              <span style="font-size:0.7rem;font-weight:600;opacity:0.8;">۷ حرکت · حدود ۶۰ دقیقه</span>
            </button>
            <button class="seg-btn ${state.previewVariant === "SHORT" ? "active" : ""}" data-action="set-variant" data-val="SHORT">
              <span>وقت کمتر دارم</span>
              <span style="font-size:0.7rem;font-weight:600;opacity:0.8;">۳ حرکت · حدود ۲۵ دقیقه</span>
            </button>
          </div>

          <div style="display:flex;align-items:center;justify-content:space-between;gap:8px;padding:8px 10px;border:1px solid var(--border);border-radius:var(--radius-sm);background:var(--bg-elev);font-size:0.78rem;">
            <span>نمایش وزن دمبل: <strong>${state.dumbbellMode === "PER_HAND" ? "وزن هر دست" : "مجموع دو دست"}</strong></span>
            <button class="mini-chip-btn" data-action="toggle-db-mode">تغییر</button>
          </div>

          ${state.previewAllFiltered ? `
            <div class="banner error">
              <strong>هیچ حرکت مجازی برای این جلسه باقی نمانده است</strong>
              <span style="font-size:0.82rem;">محدودیت‌های حرکتی و تجهیزات فعلی همه‌ی حرکات اصلی و جایگزین‌ها را حذف کرده‌اند. اپ هرگز محدودیت سلامت را دور نمی‌زند.</span>
              <button class="btn-secondary" data-action="toggle-preview-empty">مرور تنظیمات سلامت و تجهیزات</button>
            </div>
          ` : `
            <div class="slot-list">
              ${slots.map((sl, idx) => {
                const ex = EXERCISES[sl.exerciseId];
                const hist = HISTORY[sl.exerciseId];
                const setsSpec = sl.isCluster
                  ? `${toFa(sl.plannedSets)} خوشه (<span class="ltr-num">۲+۲+۲</span>)`
                  : `${toFa(sl.plannedSets)} ست × ${toFa(ex.repMin)} تا ${toFa(ex.repMax)}`;
                return `
                  <div class="slot-row">
                    <div class="slot-info">
                      <div class="slot-name">${toFa(idx + 1)}. ${ex.nameFa}</div>
                      <div class="slot-meta">
                        <span style="font-weight:800;color:var(--ink);">${setsSpec}</span>
                        ${sl.isCluster ? `<span class="badge cluster">خوشه‌ای</span>` : ""}
                        ${!hist ? `<span class="badge first">اولین ثبت</span>` : `<span>${getLoadLabel(ex, hist.targetGrams)}</span>`}
                      </div>
                    </div>
                    <button class="slot-swap-btn" data-action="open-preview-sub" data-slot="${sl.order}">
                      دستگاه اشغال است
                    </button>
                  </div>
                `;
              }).join("")}
            </div>
          `}
        </div>

        ${state.previewAllFiltered ? "" : `
          <div class="thumb-dock">
            <button class="btn-primary" data-action="start-session">شروع جلسه (با گرم‌کردن ایستاده)</button>
            <button class="btn-ghost" data-action="start-session-no-warmup" style="width:100%;">قبلاً گرم کرده‌ام — مستقیم به ست ۱</button>
          </div>
        `}
      </div>
    `;
  }

  function renderWarmupCard() {
    const s = state.session;
    const firstEx = EXERCISES[s.slots[0].exerciseId];
    return `
      <div class="screen">
        <div class="topbar">
          <div class="topbar-right">
            <button class="icon-btn" data-action="go-home">خانه</button>
            <div class="topbar-title-group">
              <span class="topbar-title">گرم‌کردن ایستاده</span>
              <span class="topbar-sub">بدون تماس با کف باشگاه</span>
            </div>
          </div>
          <button class="pain-btn-fixed" data-action="open-pain">درد داشتم</button>
        </div>

        <div class="screen-scroll">
          <div class="banner warn">
            <strong>گام ۱: هوازی و کشش پویای ایستاده (اختیاری)</strong>
            <span style="font-size:0.84rem;">همه حرکات ایستاده یا روی دستگاه هستند؛ هیچ حرکتی روی زمین نیست.</span>
          </div>

          <div class="divider-box" style="display:flex;flex-direction:column;gap:10px;">
            <div style="display:flex;justify-content:space-between;align-items:center;">
              <strong>۵ دقیقه تردمیل یا دوچرخه ثابت</strong>
              <span class="badge">سرعت ملایم</span>
            </div>
            <div style="border-top:1px solid var(--border);padding-top:10px;display:flex;flex-direction:column;gap:6px;font-size:0.86rem;">
              <div>• چرخش شانه به جلو و عقب (۱۰ بار ایستاده)</div>
              <div>• باز کردن سینه و جمع کردن کتف‌ها (۱۰ بار ایستاده)</div>
              <div>• کشش پویای دست‌ها در طرفین (۱۰ بار ایستاده)</div>
            </div>
          </div>

          <div class="divider-box" style="font-size:0.84rem;">
            <strong>بعدش: ${toFa(s.warmupSets.length)} ست سبکِ آماده سازی برای «${firstEx.nameFa}»</strong>
            <div style="color:var(--ink-muted);margin-top:4px;">
              ست‌های گرم‌کردن فقط دکمه «زدم (گرم‌کردن)» دارند و در حجم و پیشرفت شمرده نمی‌شوند.
            </div>
          </div>
        </div>

        <div class="thumb-dock">
          <button class="btn-primary" data-action="warmup-to-ramp">انجام دادم — شروع ست‌های گرم‌کردن</button>
          <button class="btn-secondary" data-action="skip-all-warmup">رد کردن کل گرم‌کردن و رفتن به ست ۱</button>
        </div>
      </div>
    `;
  }

  function renderActiveSession() {
    const s = state.session;
    const slot = s.slots[s.slotIdx];
    const ex = EXERCISES[slot.exerciseId];
    const eq = EQUIPMENT[ex.equipmentId];
    const hist = HISTORY[slot.exerciseId];
    const isResting = Boolean(s.timer && s.timer.endsAt > Date.now());
    const guardActive = Date.now() < state.tapGuardUntil;

    // Progress bar across working sets
    const totalPlanned = s.slots.reduce((sum, sl) => sum + sl.plannedSets, 0);
    const doneWorking = s.logs.filter((l) => !l.isWarmup && (l.status === "DONE" || l.status === "SKIPPED_PAIN")).length;
    const progressPct = Math.round((doneWorking / Math.max(1, totalPlanned)) * 100);

    // Load display & label (SES-06 + ONB-03)
    const displayGrams = getDisplayGrams(ex, s.inputLoadGrams);
    const loadLabel = getLoadLabel(ex, s.inputLoadGrams);
    const isLoadEmpty = s.inputLoadGrams == null;

    let weightDisplayHtml = "";
    if (isLoadEmpty) {
      weightDisplayHtml = `<span class="big-num empty-prompt">وزنه را وارد کن</span><span class="big-unit">لمس برای صفحه‌کلید</span>`;
    } else if (ex.loadType === "BODYWEIGHT") {
      if (s.inputLoadGrams === 0) {
        weightDisplayHtml = `<span class="big-num" style="font-size:1.45rem;">وزن بدن</span><span class="big-unit">لمس برای افزودن وزنه یا کمک</span>`;
      } else {
        weightDisplayHtml = `<span class="big-num ltr-num">${formatSignedKg(s.inputLoadGrams)}</span><span class="big-unit">کیلوگرم · ${loadLabel}</span>`;
      }
    } else {
      weightDisplayHtml = `<span class="big-num ltr-num">${formatKgNumber(displayGrams)}</span><span class="big-unit">کیلوگرم · لمس برای عدد دلخواه</span>`;
    }

    const stepDisplayKg = formatKgNumber(
      ex.loadType === "PER_HAND" && ex.implementCount === 2 && state.dumbbellMode === "BOTH_HANDS"
        ? eq.stepGrams * 2
        : eq.stepGrams
    );

    // Set badge & history/why line
    let setStatusLine = "";
    let lastLineHtml = "";
    let whyText = "";
    if (s.inWarmup) {
      const wSet = s.warmupSets[s.warmupIdx];
      setStatusLine = `<span class="badge warmup">گرم‌کردن ${toFa(s.warmupIdx + 1)} از ${toFa(s.warmupSets.length)} (${wSet.pctLabel})</span><span>در حجم شمرده نمی‌شود</span>`;
      lastLineHtml = `<span>هدف ست کاری امروز: ${hist ? formatLoadShort(ex, hist.targetGrams) : "اولین ثبت"}</span>`;
      whyText = hist
        ? "پله آماده سازی قبل از ست‌های اصلی؛ بدون نیاز به ثبت سختی."
        : "با وزنه‌ی سبک چند تکرار بزن و آرام بالا برو.";
    } else {
      const clusterTag = slot.isCluster ? `<span class="badge cluster">خوشه‌ای ۲+۲+۲</span>` : "";
      const firstTag = !hist ? `<span class="badge first">اولین ثبت</span>` : "";
      setStatusLine = `<span>ست ${toFa(s.setIdx + 1)} از ${toFa(slot.plannedSets)}</span><span>·</span><span>هدف: ${slot.isCluster ? "۲+۲+۲ تکرار" : `${toFa(ex.repMin)} تا ${toFa(ex.repMax)} تکرار`}</span>${clusterTag}${firstTag}`;

      if (hist) {
        lastLineHtml = `<span>دفعه قبل: <strong>${hist.lastText}</strong></span>`;
        whyText = hist.whyFa;
      } else {
        lastLineHtml = `<span>سابقه: <strong style="color:var(--accent);">اولین ثبت روی این دستگاه</strong></span>`;
        whyText = "وزنه‌ای بردار که حدود ۳ تکرار دیگر جا داشته باشی.";
      }
    }

    // Cluster visual strip
    let clusterStripHtml = "";
    if (!s.inWarmup && slot.isCluster) {
      const parts = [0, 1, 2].map((p) => {
        const isDone = p < s.clusterPart;
        const isCur = p === s.clusterPart;
        const val = isDone ? s.clusterBuffer[p] : (isCur ? s.inputReps : 2);
        return `<span class="cluster-part-pill ${isDone ? "done" : ""} ${isCur ? "current" : ""}">${toFa(val)}</span>`;
      });
      clusterStripHtml = `
        <div class="cluster-strip">
          <span>خوشه ${toFa(s.setIdx + 1)} · بخش ${toFa(s.clusterPart + 1)} از ۳</span>
          <div class="cluster-parts">${parts.join('<span style="opacity:0.6;font-weight:900;">+</span>')}</div>
        </div>
      `;
    }

    // Bottom Dock: Timer controls during rest (TMR-01) OR Action/Rating buttons when active
    let dockHtml = "";
    if (isResting) {
      const remSec = Math.max(0, (s.timer.endsAt - Date.now()) / 1000);
      const pct = Math.max(0, Math.min(100, (remSec / Math.max(1, s.timer.totalSec)) * 100));
      const kindTitle = s.timer.kind === "CLUSTER_INTRA"
        ? "استراحت درون‌خوشه‌ای (۲۰ ثانیه)"
        : s.timer.kind === "CLUSTER_INTER"
          ? "استراحت بین خوشه‌ها (۲:۳۰)"
          : "تایمر استراحت بین ست‌ها";

      dockHtml = `
        <div class="timer-dock-box">
          <div class="timer-top-row">
            <span class="timer-kind-lbl">${kindTitle}</span>
            <span id="live-timer-clock" class="timer-clock ltr-num">${formatClock(remSec)}</span>
          </div>
          <div class="timer-bar-track">
            <div id="live-timer-bar" class="timer-bar-fill" style="width:${pct}%"></div>
          </div>
          <div class="timer-controls-row">
            <button class="timer-ctrl-btn" data-action="timer-adj" data-sec="-30"><span class="ltr-num">−۳۰</span>&nbsp;ثانیه</button>
            <button class="timer-ctrl-btn" data-action="timer-adj" data-sec="30"><span class="ltr-num">+۳۰</span>&nbsp;ثانیه</button>
            <button class="timer-ctrl-btn skip" data-action="timer-skip">رد کن و آماده شو</button>
          </div>
          <div class="timer-secondary-row">
            <button class="timer-sub-btn" data-action="undo-last">↺ برگردان ست قبلی</button>
            <button class="timer-sub-btn" data-action="open-edit-last" ${s.logs.length === 0 ? "disabled" : ""}>✎ ویرایش ست قبلی</button>
          </div>
        </div>
      `;
    } else if (s.inWarmup) {
      dockHtml = `
        <div class="dock-caption">گرم‌کردن نیازی به ثبت سختی ندارد · یک لمس برای ادامه</div>
        <button class="single-log-btn warmup" data-action="log-warmup">زدم (گرم‌کردن ${toFa(s.warmupIdx + 1)} از ${toFa(s.warmupSets.length)})</button>
        <button class="btn-ghost" data-action="skip-all-warmup" style="width:100%;min-height:36px;padding:4px;">رد کردن بقیه گرم‌کردن ← ست ۱</button>
      `;
    } else if (slot.isCluster && s.clusterPart < 2) {
      dockHtml = `
        <div class="dock-caption">بخش ${toFa(s.clusterPart + 1)} از ۳ خوشه — پس از لمس، تایمر ۲۰ ثانیه‌ای شروع می‌شود</div>
        <button class="single-log-btn cluster" data-action="log-cluster-part" ${isLoadEmpty ? "disabled" : ""}>
          زدم (${toFa(s.inputReps)} تکرار) · شروع ۲۰ ثانیه
        </button>
      `;
    } else {
      const isClusterLast = slot.isCluster && s.clusterPart === 2;
      const captionText = isLoadEmpty
        ? "برای فعال شدن ثبت ست، اول وزنه را انتخاب کن"
        : isClusterLast
          ? "بخش ۳ از ۳: یک لمس = ثبت تکرار آخر و سختی کل خوشه"
          : "یک لمس = ثبت ست با مقادیر بالا و شروع تایمر";
      const logAction = isClusterLast ? "finish-cluster" : "log-set";
      dockHtml = `
        <div class="dock-caption">${captionText}</div>
        <div class="rating-grid">
          <button class="rating-btn easy ${guardActive ? "tap-guard" : ""}" data-action="${logAction}" data-rating="EASY" ${isLoadEmpty ? "disabled" : ""}>
            <span>آسان</span>
            <span class="rating-sub">جای زیاد داشت</span>
          </button>
          <button class="rating-btn ok ${guardActive ? "tap-guard" : ""}" data-action="${logAction}" data-rating="OK" ${isLoadEmpty ? "disabled" : ""}>
            <span>مناسب</span>
            <span class="rating-sub">در هدف</span>
          </button>
          <button class="rating-btn hard ${guardActive ? "tap-guard" : ""}" data-action="${logAction}" data-rating="HARD" ${isLoadEmpty ? "disabled" : ""}>
            <span>سنگین</span>
            <span class="rating-sub">خیلی نزدیک مرز</span>
          </button>
        </div>
      `;
    }

    return `
      <div class="screen">
        <!-- Fixed Top Bar: Pain button ALWAYS stays here, isolated from ratings -->
        <div class="topbar">
          <div class="topbar-right">
            <button class="icon-btn" data-action="go-home" aria-label="بازگشت به خانه">خانه</button>
            <div class="topbar-title-group">
              <span class="topbar-title">${s.nameFa}</span>
              <span class="topbar-sub">حرکت ${toFa(s.slotIdx + 1)} از ${toFa(s.slots.length)} · ${ex.muscleFa}</span>
            </div>
          </div>
          <button class="pain-btn-fixed" data-action="open-pain">درد داشتم</button>
        </div>

        <div class="session-progress-track">
          <div class="session-progress-fill" style="width:${progressPct}%"></div>
        </div>

        <div class="session-main">
          <div class="session-stage">
            <div class="ex-header-row">
              <div class="ex-title-wrap">
                <div class="ex-name">${ex.nameFa}</div>
                <div class="ex-set-line">${setStatusLine}</div>
              </div>
              <div class="ex-mini-actions">
                <button class="mini-chip-btn" data-action="open-session-sub">جایگزین</button>
                <button class="mini-chip-btn" data-action="open-ex-info">راهنما</button>
              </div>
            </div>

            <div class="media-cue-row">
              <div class="schematic-box" title="نمای راهنمای آفلاین">
                ${renderSchematicSvg(ex.schematic)}
              </div>
              <div class="cues-col">
                ${ex.cuesFa.slice(0, 2).map((c) => `<div class="cue-item"><span class="cue-dot">•</span><span>${c}</span></div>`).join("")}
              </div>
            </div>

            <div class="history-why-strip">
              <div class="last-result-line">${lastLineHtml}</div>
              <div class="why-line">${whyText}</div>
            </div>

            ${s.dbErrorMsg ? `
              <div class="banner error" style="padding:8px 10px;gap:4px;">
                <strong style="font-size:0.8rem;">${s.dbErrorMsg}</strong>
                <div style="display:flex;justify-content:space-between;align-items:center;font-size:0.74rem;">
                  <span>ست به‌عنوان «ثبت‌شده» علامت نخورده است.</span>
                  <button class="mini-chip-btn" data-action="clear-db-err">رفع خطا و تلاش مجدد</button>
                </div>
              </div>
            ` : ""}
          </div>

          ${clusterStripHtml}

          <!-- Hero Weight & Reps Controls (always visible & editable, even during rest!) -->
          <div class="hero-controls">
            ${isResting ? `<div class="rest-next-pill">مقادیر ست بعدی — همین الان هم قابل تغییر است</div>` : ""}

            <div class="input-block">
              <div class="input-block-head">
                <span class="input-label-main">وزنه</span>
                <span class="load-type-tag">${loadLabel}</span>
              </div>
              <div class="stepper-row">
                <button class="step-btn" data-action="step-weight" data-dir="up" aria-label="افزایش وزنه">+<span>${stepDisplayKg}</span></button>
                <button class="value-display-btn editable ${isLoadEmpty ? "empty-load" : ""}" data-action="open-keypad">
                  ${weightDisplayHtml}
                </button>
                <button class="step-btn" data-action="step-weight" data-dir="down" aria-label="کاهش وزنه">−<span>${stepDisplayKg}</span></button>
              </div>
            </div>

            <div class="input-block">
              <div class="input-block-head">
                <span class="input-label-main">${slot.isCluster && !s.inWarmup ? `تکرار بخش ${toFa(s.clusterPart + 1)}` : "تکرار"}</span>
                <span style="font-size:0.74rem;color:var(--ink-muted);">${slot.isCluster && !s.inWarmup ? "الگوی ۲+۲+۲" : `بازه ${toFa(ex.repMin)} تا ${toFa(ex.repMax)}`}</span>
              </div>
              <div class="stepper-row">
                <button class="step-btn" data-action="step-reps" data-dir="up" aria-label="افزایش تکرار">+<span>۱</span></button>
                <div class="value-display-btn">
                  <span class="big-num ltr-num">${toFa(s.inputReps)}</span>
                  <span class="big-unit">تکرار</span>
                </div>
                <button class="step-btn" data-action="step-reps" data-dir="down" aria-label="کاهش تکرار">−<span>۱</span></button>
              </div>
            </div>
          </div>
        </div>

        <div class="thumb-dock">
          ${dockHtml}
        </div>
      </div>
    `;
  }

  function renderSummary() {
    const s = state.session;
    if (!s) return renderHome();

    const plannedWorking = s.slots.reduce((sum, sl) => sum + sl.plannedSets, 0);
    const doneLogs = s.logs.filter((l) => !l.isWarmup && l.status === "DONE");
    const warmupLogs = s.logs.filter((l) => l.isWarmup && l.status === "DONE");
    const painLogs = s.logs.filter((l) => l.status === "SKIPPED_PAIN");
    const totalReps = doneLogs.reduce((sum, l) => sum + l.reps, 0);
    const isCompleted = doneLogs.length >= Math.ceil(plannedWorking / 2);

    const bySlot = s.slots.map((sl) => {
      const slotLogs = s.logs.filter((l) => !l.isWarmup && l.slotOrder === sl.order);
      return { slot: sl, ex: EXERCISES[sl.exerciseId], logs: slotLogs };
    });

    return `
      <div class="screen">
        <div class="topbar">
          <div class="topbar-title-group">
            <span class="topbar-title">خلاصه جلسه</span>
            <span class="topbar-sub">${s.nameFa} · ${s.variant === "SHORT" ? "نسخه کوتاه" : "نسخه کامل"}</span>
          </div>
          <span class="badge ${isCompleted ? "" : "warmup"}">${isCompleted ? "جلسه کامل شد" : "جلسه ناقص"}</span>
        </div>

        <div class="screen-scroll">
          <div class="banner ${isCompleted ? "accent" : "warn"}">
            <strong>${isCompleted ? "خسته نباشی! جلسه ثبت شد و چرخه یک قدم جلو رفت." : "کمتر از نیمی از ست‌های کاری ثبت شده است."}</strong>
            <span style="font-size:0.8rem;">
              ${isCompleted
                ? "همه‌ی ست‌ها روی حافظه‌ی گوشی ذخیره شدند. جلسه بعدی چرخه: پایین‌تنه ۱ (Lower A)."
                : "ست‌های انجام‌شده در تاریخچه و حجم هفته ذخیره می‌شوند، اما چرخه جلو نمی‌رود تا دوباره فرصتش را داشته باشی."}
            </span>
          </div>

          <div class="summary-grid">
            <div class="metric-cell">
              <span class="metric-val">${toFa(doneLogs.length)} از ${toFa(plannedWorking)}</span>
              <span class="metric-lbl">ست‌های کاری انجام‌شده</span>
            </div>
            <div class="metric-cell">
              <span class="metric-val">${toFa(totalReps)}</span>
              <span class="metric-lbl">مجموع تکرار کاری</span>
            </div>
            <div class="metric-cell">
              <span class="metric-val">${toFa(warmupLogs.length)}</span>
              <span class="metric-lbl">ست گرم‌کردن (جدا از حجم)</span>
            </div>
            <div class="metric-cell">
              <span class="metric-val">${toFa(painLogs.length)}</span>
              <span class="metric-lbl">ست متوقف‌شده به‌علت درد</span>
            </div>
          </div>

          ${s.painEvents.length > 0 ? `
            <div class="banner error">
              <strong>گزارش درد ثبت‌شده در این جلسه</strong>
              ${s.painEvents.map((p) => `
                <div style="font-size:0.82rem;">
                  • <strong>${p.exerciseNameFa}</strong> — ناحیه: ${p.areaFa}${p.noteFa ? ` (${p.noteFa})` : ""}
                </div>
              `).join("")}
              <div style="font-size:0.76rem;">پیشنهاد افزایش وزنه برای این حرکت متوقف شد. در صورت تکرار، محدودیت‌های حرکتی را مرور کن.</div>
            </div>
          ` : ""}

          <div class="divider-box">
            <div class="section-label" style="margin-bottom:6px;">جزئیات حرکات</div>
            ${bySlot.map(({ ex, logs }) => `
              <div class="summary-ex-row">
                <div style="font-weight:800;font-size:0.88rem;">${ex.nameFa}</div>
                <div class="summary-sets-inline">
                  ${logs.length === 0 ? `<span style="font-size:0.76rem;color:var(--ink-faint);">ثبت نشده</span>` : logs.map((l) => {
                    if (l.status === "SKIPPED_PAIN") {
                      return `<span class="badge pain">توقف به‌علت درد (${l.painAreaFa || "ثبت‌شده"})</span>`;
                    }
                    const repsTxt = l.clusterReps ? l.clusterReps.map(toFa).join("+") + ` (${toFa(l.reps)})` : toFa(l.reps);
                    return `<span class="badge">${formatLoadShort(ex, l.loadGrams)} × ${repsTxt} · ${RATING_FA[l.rating] || ""}</span>`;
                  }).join("")}
                </div>
              </div>
            `).join("")}
          </div>
        </div>

        <div class="thumb-dock">
          <button class="btn-primary" data-action="close-summary">بازگشت به خانه</button>
        </div>
      </div>
    `;
  }

  /* ==================== BOTTOM SHEETS ==================== */
  function renderSheet() {
    if (!state.sheet) return `<div class="sheet-backdrop"></div>`;

    let title = "";
    let body = "";

    if (state.sheet === "keypad") {
      const s = state.session;
      const slot = s.slots[s.slotIdx];
      const ex = EXERCISES[slot.exerciseId];
      const eq = EQUIPMENT[ex.equipmentId];
      const ctx = state.sheetContext;
      const isBothDumbbell = ex.loadType === "PER_HAND" && ex.implementCount === 2 && state.dumbbellMode === "BOTH_HANDS";
      const availDisplay = eq.availableLoads.map((g) => (isBothDumbbell ? g * 2 : g));

      // Compute 7 smart quick-load chips directly from equipment's availableLoads
      const anchor = ctx.anchorGrams ?? (ex.loadType === "BODYWEIGHT" ? 0 : availDisplay[Math.min(6, availDisplay.length - 1)]);
      const nearestIdx = availDisplay.reduce((bestI, val, i) =>
        Math.abs(val - anchor) < Math.abs(availDisplay[bestI] - anchor) ? i : bestI, 0);
      const startI = Math.max(0, Math.min(availDisplay.length - 7, nearestIdx - 3));
      const quickChips = availDisplay.slice(startI, startI + 7);

      const parsed = Number(normalizeDigits(ctx.raw));
      const hasValidNum = ctx.raw !== "" && !Number.isNaN(parsed);
      const enteredGrams = hasValidNum ? Math.round(parsed * 1000) : null;
      const isOffStep = enteredGrams != null && !availDisplay.includes(enteredGrams);
      const nearestAvail = enteredGrams != null ? nearestLoad(enteredGrams, availDisplay) : null;

      title = `ورود وزنه — ${getLoadLabel(ex, enteredGrams != null ? toStoredGrams(ex, enteredGrams) : 0)}`;
      body = `
        <div class="keypad-display">
          <span class="keypad-val ltr-num">${ctx.raw === "" ? "—" : toFa(ctx.raw)}</span>
          <span style="font-size:0.8rem;color:var(--ink-muted);font-weight:700;">کیلوگرم</span>
        </div>

        <input id="keypad-direct-input" class="keypad-text-input ltr-num" inputmode="decimal"
          placeholder="عدد فارسی یا انگلیسی (مثلاً ۵۲٫۵ یا 52.5)"
          value="${ctx.raw}" />

        ${isOffStep && nearestAvail != null ? `
          <div class="banner warn" style="padding:8px 10px;gap:6px;">
            <span style="font-size:0.78rem;">این عدد خارج از پله‌های معمول دستگاه است؛ مقدار واقعی تو ذخیره می‌شود، یا می‌توانی نزدیک‌ترین پله را بزنی:</span>
            <button class="quick-chip" data-action="keypad-pick" data-grams="${nearestAvail}">
              نزدیک‌ترین پله دستگاه: ${ex.loadType === "BODYWEIGHT" ? formatSignedKg(nearestAvail) : formatKgNumber(nearestAvail)} کیلو
            </button>
          </div>
        ` : ""}

        <div>
          <div class="section-label" style="margin-bottom:6px;">وزنه‌های موجود روی ${eq.nameFa}</div>
          <div class="chip-wrap">
            ${quickChips.map((g) => `
              <button class="quick-chip ltr-num ${enteredGrams === g ? "selected" : ""}" data-action="keypad-pick" data-grams="${g}">
                ${ex.loadType === "BODYWEIGHT" ? formatSignedKg(g) : formatKgNumber(g)}
              </button>
            `).join("")}
          </div>
        </div>

        <div class="keypad-grid">
          ${["1", "2", "3", "4", "5", "6", "7", "8", "9", ".", "0", "⌫"].map((k) => `
            <button class="key-btn" data-action="keypad-key" data-key="${k}">${k === "." ? "٫" : k === "⌫" ? "⌫" : toFa(k)}</button>
          `).join("")}
        </div>
        ${ex.loadType === "BODYWEIGHT" ? `
          <button class="btn-secondary" style="min-height:44px;" data-action="keypad-toggle-sign">تغییر علامت (+ وزنه اضافه / − کمک دستگاه)</button>
        ` : ""}
        <button class="btn-primary" data-action="keypad-confirm" ${!hasValidNum ? "disabled" : ""}>تأیید وزنه</button>
      `;
    } else if (state.sheet === "pain") {
      const s = state.session;
      const ex = EXERCISES[s.slots[s.slotIdx].exerciseId];
      const ctx = state.sheetContext || { areaId: "SHOULDER", noteFa: "" };
      title = `ثبت درد — ${ex.nameFa}`;
      body = `
        <div class="banner error" style="padding:10px 12px;">
          <strong style="font-size:0.84rem;">درد هیچ‌وقت به‌عنوان «سنگین» ثبت نمی‌شود.</strong>
          <span style="font-size:0.78rem;">ست‌های باقی‌مانده این حرکت متوقف می‌شوند، پیشنهاد افزایش وزنه قفل می‌شود و جایگزین مجاز نشان داده می‌شود.</span>
        </div>

        <div>
          <div class="section-label" style="margin-bottom:6px;">ناحیه درد را انتخاب کن:</div>
          <div class="area-grid">
            ${BODY_AREAS.map((a) => `
              <button class="area-btn ${ctx.areaId === a.id ? "selected" : ""}" data-action="pain-area" data-val="${a.id}">${a.label}</button>
            `).join("")}
          </div>
        </div>

        <div>
          <div class="section-label" style="margin-bottom:4px;">توضیح اختیاری (فقط برای یادآوری خودت):</div>
          <input id="pain-note-input" class="keypad-text-input" placeholder="مثلاً تیر کشیدن در پایین حرکت" value="${ctx.noteFa || ""}" />
        </div>

        <button class="btn-primary" style="background:var(--pain-border);color:#fff;" data-action="pain-confirm">
          توقف این حرکت و نمایش جایگزین مجاز
        </button>
        <div style="font-size:0.74rem;color:var(--ink-muted);text-align:center;">
          اگر درد ادامه داشت، محدودیت‌های حرکتی را مرور کن و با متخصص مشورت کن.
        </div>
      `;
    } else if (state.sheet === "substitute") {
      const ctx = state.sheetContext;
      const isPreview = ctx.mode === "preview";
      const currentSlots = isPreview
        ? buildPreviewSlots(state.previewVariant, state.previewSwaps)
        : state.session.slots;
      const targetSlot = currentSlots.find((sl) => sl.order === ctx.slotOrder) || currentSlots[ctx.slotIdx];
      const currentEx = EXERCISES[ctx.stoppedExerciseId || targetSlot.exerciseId];
      const activeIds = currentSlots.map((sl) => sl.exerciseId);
      const allowed = getAllowedSubstitutes(currentEx.id, activeIds);

      title = ctx.mode === "pain" ? `جایگزین پس از درد (${ctx.areaFa})` : `جایگزین برای ${currentEx.nameFa}`;
      body = `
        <div style="font-size:0.8rem;color:var(--ink-muted);">
          فقط حرکات مجاز (بدون تماس با زمین، سازگار با محدودیت سلامت و غیرتکراری در این جلسه) نمایش داده می‌شوند.
        </div>
        ${allowed.length === 0 ? `
          <div class="banner warn">
            <strong>جایگزین مجازی پیدا نشد</strong>
            <span style="font-size:0.8rem;">این جایگاه رد می‌شود و به حرکت بعدی می‌روی.</span>
          </div>
        ` : allowed.map((sub) => `
          <button class="divider-box" style="text-align:right;display:flex;justify-content:space-between;align-items:center;min-height:56px;"
            data-action="${isPreview ? "apply-preview-sub" : "apply-session-sub"}" data-ex="${sub.id}">
            <div>
              <div style="font-weight:800;font-size:0.9rem;">${sub.nameFa}</div>
              <div style="font-size:0.74rem;color:var(--ink-muted);">${sub.muscleFa} · ${getLoadLabel(sub, HISTORY[sub.id]?.targetGrams ?? 0)}${targetSlot.isCluster && !sub.clusterEligible ? " · تبدیل به ۳ ست عادی" : ""}</div>
            </div>
            <span class="badge">انتخاب</span>
          </button>
        `).join("")}
        ${ctx.mode === "pain" ? `
          <button class="btn-secondary" data-action="skip-slot-after-pain">رد کردن این جایگاه و رفتن به حرکت بعدی</button>
        ` : ""}
      `;
    } else if (state.sheet === "edit_last") {
      const s = state.session;
      const last = s.logs[s.logs.length - 1];
      const ex = EXERCISES[last.exerciseId];
      const ctx = state.sheetContext;
      title = `ویرایش ست قبلی — ${ex.nameFa}`;
      body = `
        <div style="font-size:0.8rem;color:var(--ink-muted);">تغییرات همان لحظه جمع جلسه را به‌روز می‌کنند و جایگاه ست جاری عوض نمی‌شود.</div>
        <div class="divider-box" style="display:flex;justify-content:space-between;align-items:center;">
          <span>وزنه (${getLoadLabel(ex, ctx.loadGrams)})</span>
          <div style="display:flex;align-items:center;gap:8px;">
            <button class="icon-btn" data-action="edit-step-load" data-dir="up">+</button>
            <strong class="ltr-num" style="min-width:48px;text-align:center;">${formatKgNumber(getDisplayGrams(ex, ctx.loadGrams))}</strong>
            <button class="icon-btn" data-action="edit-step-load" data-dir="down">−</button>
          </div>
        </div>
        ${ctx.clusterReps ? `
          <div class="divider-box" style="display:flex;flex-direction:column;gap:8px;">
            <span style="font-size:0.82rem;font-weight:700;">تکرار هر بخش خوشه (مجموع: ${toFa(ctx.clusterReps.reduce((a, b) => a + b, 0))} تکرار)</span>
            ${ctx.clusterReps.map((r, i) => `
              <div style="display:flex;justify-content:space-between;align-items:center;">
                <span>بخش ${toFa(i + 1)}</span>
                <div style="display:flex;align-items:center;gap:8px;">
                  <button class="icon-btn" data-action="edit-cluster-rep" data-idx="${i}" data-dir="up">+</button>
                  <strong class="ltr-num" style="min-width:30px;text-align:center;">${toFa(r)}</strong>
                  <button class="icon-btn" data-action="edit-cluster-rep" data-idx="${i}" data-dir="down">−</button>
                </div>
              </div>
            `).join("")}
          </div>
        ` : `
          <div class="divider-box" style="display:flex;justify-content:space-between;align-items:center;">
            <span>تکرار</span>
            <div style="display:flex;align-items:center;gap:8px;">
              <button class="icon-btn" data-action="edit-step-rep" data-dir="up">+</button>
              <strong class="ltr-num" style="min-width:36px;text-align:center;">${toFa(ctx.reps)}</strong>
              <button class="icon-btn" data-action="edit-step-rep" data-dir="down">−</button>
            </div>
          </div>
        `}
        ${!last.isWarmup ? `
          <div class="rating-grid">
            ${["EASY", "OK", "HARD"].map((rt) => `
              <button class="rating-btn ${rt.toLowerCase()}" style="min-height:48px;opacity:${ctx.rating === rt ? 1 : 0.45};"
                data-action="edit-rating" data-val="${rt}">${RATING_FA[rt]}</button>
            `).join("")}
          </div>
        ` : ""}
        <button class="btn-primary" data-action="save-edit-last">ذخیره اصلاح</button>
      `;
    } else if (state.sheet === "exercise_info") {
      const ex = EXERCISES[state.sheetContext.exerciseId];
      const hist = HISTORY[ex.id];
      const ytUrl = `https://www.youtube.com/results?search_query=${encodeURIComponent(ex.nameEn + " proper form")}`;
      title = ex.nameFa;
      body = `
        <div class="divider-box" style="display:flex;align-items:center;gap:12px;">
          <div class="schematic-box" style="width:92px;height:68px;">${renderSchematicSvg(ex.schematic)}</div>
          <div style="font-size:0.8rem;color:var(--ink-muted);">
            <div><strong>نام انگلیسی:</strong> <span class="ltr-num">${ex.nameEn}</span></div>
            <div><strong>عضله اصلی:</strong> ${ex.muscleFa}</div>
            <div><strong>رسانه:</strong> جایگزین موقت (آفلاین)</div>
          </div>
        </div>
        <div class="divider-box">
          <div class="section-label" style="margin-bottom:6px;">نکات اجرا</div>
          ${ex.cuesFa.map((c) => `<div style="font-size:0.84rem;margin-bottom:4px;">• ${c}</div>`).join("")}
        </div>
        <div class="divider-box">
          <div class="section-label" style="margin-bottom:6px;">تاریخچه اخیر</div>
          ${!hist || hist.records.length === 0
            ? `<div style="font-size:0.82rem;color:var(--ink-muted);">هنوز سابقه‌ای ثبت نشده (اولین ثبت).</div>`
            : hist.records.map((r) => `
              <div style="font-size:0.82rem;display:flex;justify-content:space-between;padding:4px 0;border-bottom:1px solid var(--border);">
                <span>${r.date}</span>
                <span>${formatLoadShort(ex, r.loadGrams)} × ${r.repsText} · ${RATING_FA[r.rating]}</span>
              </div>
            `).join("")}
        </div>
        <a class="btn-secondary" href="${ytUrl}" target="_blank" rel="noopener noreferrer" style="text-decoration:none;">
          جست‌وجوی این حرکت در یوتیوب (آنلاین)
        </a>
      `;
    }

    return `
      <div class="sheet-backdrop open" data-action="close-sheet-backdrop">
        <div class="sheet" role="dialog" aria-modal="true">
          <div class="sheet-head">
            <span class="sheet-title">${title}</span>
            <button class="icon-btn" data-action="close-sheet">بستن</button>
          </div>
          <div class="sheet-body">${body}</div>
        </div>
      </div>
    `;
  }

  function render() {
    syncRootAttrs();
    const root = document.getElementById("root");
    let screenHtml = "";
    if (state.screen === "home") screenHtml = renderHome();
    else if (state.screen === "preview") screenHtml = renderPreview();
    else if (state.screen === "warmup_card") screenHtml = renderWarmupCard();
    else if (state.screen === "session") screenHtml = renderActiveSession();
    else if (state.screen === "summary") screenHtml = renderSummary();

    root.innerHTML = `
      ${renderProtoBar()}
      <main class="app-shell">
        <div id="app-toast" class="toast" role="status" aria-live="polite"></div>
        ${screenHtml}
        ${renderSheet()}
      </main>
    `;

    // Bind text input listeners if keypad or pain sheet is open
    const directInput = document.getElementById("keypad-direct-input");
    if (directInput) {
      directInput.addEventListener("input", (e) => {
        state.sheetContext.raw = e.target.value;
        // Re-render only confirm/warning softly on blur or Enter, or update display live
        const valEl = document.querySelector(".keypad-val");
        if (valEl) valEl.textContent = e.target.value === "" ? "—" : toFa(e.target.value);
      });
      directInput.addEventListener("change", () => render());
    }
    const painNote = document.getElementById("pain-note-input");
    if (painNote) {
      painNote.addEventListener("input", (e) => {
        if (state.sheetContext) state.sheetContext.noteFa = e.target.value;
      });
    }
  }

  /* ==================== GLOBAL EVENT DELEGATION ==================== */
  document.addEventListener("click", (e) => {
    const target = e.target.closest("[data-action]");
    if (!target) return;
    const action = target.getAttribute("data-action");

    // Backdrop click only closes if clicked directly on backdrop
    if (action === "close-sheet-backdrop") {
      if (e.target === target) {
        state.sheet = null;
        state.sheetContext = null;
        render();
      }
      return;
    }

    switch (action) {
      case "set-dir":
        state.direction = target.getAttribute("data-val");
        render();
        break;
      case "toggle-theme":
        state.theme = state.theme === "light" ? "dark" : "light";
        render();
        break;
      case "toggle-scale":
        state.scale = state.scale === "100" ? "130" : "100";
        render();
        break;
      case "toggle-drawer":
        state.protoDrawerOpen = !state.protoDrawerOpen;
        render();
        break;
      case "toggle-db-mode":
        state.dumbbellMode = state.dumbbellMode === "PER_HAND" ? "BOTH_HANDS" : "PER_HAND";
        render();
        break;
      case "toggle-db-err":
        state.simulateDbError = !state.simulateDbError;
        if (state.session && !state.simulateDbError) state.session.dbErrorMsg = null;
        render();
        break;
      case "clear-db-err":
        state.simulateDbError = false;
        if (state.session) state.session.dbErrorMsg = null;
        render();
        break;
      case "toggle-sound":
        state.soundEnabled = !state.soundEnabled;
        render();
        break;
      case "scenario":
        state.protoDrawerOpen = false;
        jumpToScenario(target.getAttribute("data-val"));
        break;
      case "go-home":
        state.screen = "home";
        render();
        break;
      case "go-preview":
        state.homeEmptyMode = false;
        state.previewVariant = "FULL";
        state.screen = "preview";
        render();
        break;
      case "quick-short-preview":
        state.previewVariant = "SHORT";
        state.screen = "preview";
        render();
        break;
      case "set-variant":
        state.previewVariant = target.getAttribute("data-val");
        render();
        break;
      case "toggle-preview-empty":
        state.previewAllFiltered = !state.previewAllFiltered;
        render();
        break;
      case "open-preview-sub":
        state.sheet = "substitute";
        state.sheetContext = { mode: "preview", slotOrder: Number(target.getAttribute("data-slot")) };
        render();
        break;
      case "apply-preview-sub":
        state.previewSwaps[state.sheetContext.slotOrder] = target.getAttribute("data-ex");
        state.sheet = null;
        state.sheetContext = null;
        render();
        break;
      case "start-session":
        startNewSession(state.previewVariant, false);
        break;
      case "start-session-no-warmup":
        startNewSession(state.previewVariant, true);
        break;
      case "resume-session":
        if (state.session) {
          state.screen = state.session.warmupCardDone ? "session" : "warmup_card";
          startTimerLoop();
          render();
        }
        break;
      case "finish-session":
        if (state.session) {
          state.session.timer = null;
          state.screen = "summary";
          persistSession();
          render();
        }
        break;
      case "warmup-to-ramp":
        state.session.warmupCardDone = true;
        state.session.inWarmup = true;
        state.session.warmupIdx = 0;
        initInputsForPosition(state.session);
        state.screen = "session";
        persistSession();
        render();
        break;
      case "skip-all-warmup":
        state.session.warmupCardDone = true;
        state.session.inWarmup = false;
        state.session.slotIdx = 0;
        state.session.setIdx = 0;
        state.session.timer = null;
        initInputsForPosition(state.session);
        state.screen = "session";
        persistSession();
        render();
        break;
      case "step-weight": {
        const s = state.session;
        const ex = EXERCISES[s.slots[s.slotIdx].exerciseId];
        const eq = EQUIPMENT[ex.equipmentId];
        const up = target.getAttribute("data-dir") === "up";
        s.inputLoadGrams = stepLoad(s.inputLoadGrams, eq.availableLoads, up);
        persistSession();
        render();
        break;
      }
      case "step-reps": {
        const s = state.session;
        const up = target.getAttribute("data-dir") === "up";
        s.inputReps = Math.max(0, Math.min(50, s.inputReps + (up ? 1 : -1)));
        persistSession();
        render();
        break;
      }
      case "log-warmup":
        logWarmupSet();
        break;
      case "log-set":
        logNormalSet(target.getAttribute("data-rating"));
        break;
      case "log-cluster-part":
        logClusterMiniPart();
        break;
      case "finish-cluster":
        finishClusterSet(target.getAttribute("data-rating"));
        break;
      case "timer-adj": {
        const s = state.session;
        if (s && s.timer) {
          const delta = Number(target.getAttribute("data-sec"));
          s.timer.endsAt += delta * 1000;
          s.timer.totalSec = Math.max(10, s.timer.totalSec + delta);
          if (s.timer.endsAt <= Date.now()) {
            clearRestTimer(true);
          } else {
            persistSession();
          }
          render();
        }
        break;
      }
      case "timer-skip":
        clearRestTimer(true);
        render();
        break;
      case "undo-last":
        undoLastAction();
        break;
      case "open-keypad": {
        const s = state.session;
        const ex = EXERCISES[s.slots[s.slotIdx].exerciseId];
        const disp = getDisplayGrams(ex, s.inputLoadGrams);
        state.sheet = "keypad";
        state.sheetContext = {
          raw: disp == null ? "" : String(disp / 1000),
          anchorGrams: disp,
        };
        render();
        break;
      }
      case "keypad-pick": {
        const g = Number(target.getAttribute("data-grams"));
        state.sheetContext.raw = String(g / 1000);
        render();
        break;
      }
      case "keypad-key": {
        const k = target.getAttribute("data-key");
        let raw = state.sheetContext.raw || "";
        if (k === "⌫") raw = raw.slice(0, -1);
        else if (k === "." && !raw.includes(".")) raw = raw === "" ? "0." : raw + ".";
        else if (k !== ".") raw = raw + k;
        state.sheetContext.raw = raw;
        render();
        break;
      }
      case "keypad-toggle-sign": {
        let raw = normalizeDigits(state.sheetContext.raw || "0");
        raw = raw.startsWith("-") ? raw.slice(1) : "-" + raw;
        state.sheetContext.raw = raw;
        render();
        break;
      }
      case "keypad-confirm": {
        const s = state.session;
        const ex = EXERCISES[s.slots[s.slotIdx].exerciseId];
        const val = Number(normalizeDigits(state.sheetContext.raw));
        if (!Number.isNaN(val)) {
          s.inputLoadGrams = toStoredGrams(ex, Math.round(val * 1000));
          state.sheet = null;
          state.sheetContext = null;
          persistSession();
          render();
        }
        break;
      }
      case "open-pain":
        state.sheet = "pain";
        state.sheetContext = { areaId: "SHOULDER", noteFa: "" };
        render();
        break;
      case "pain-area":
        state.sheetContext.areaId = target.getAttribute("data-val");
        render();
        break;
      case "pain-confirm":
        submitPain(state.sheetContext.areaId, state.sheetContext.noteFa);
        break;
      case "open-session-sub":
        state.sheet = "substitute";
        state.sheetContext = { mode: "session", slotIdx: state.session.slotIdx };
        render();
        break;
      case "apply-session-sub":
        applySessionSubstitute(target.getAttribute("data-ex"));
        break;
      case "skip-slot-after-pain":
        skipCurrentSlotAfterPain();
        break;
      case "open-edit-last": {
        const s = state.session;
        if (!s || s.logs.length === 0) break;
        const last = s.logs[s.logs.length - 1];
        state.sheet = "edit_last";
        state.sheetContext = {
          loadGrams: last.loadGrams,
          reps: last.reps,
          clusterReps: last.clusterReps ? [...last.clusterReps] : null,
          rating: last.rating || "OK",
        };
        render();
        break;
      }
      case "edit-step-load": {
        const last = state.session.logs[state.session.logs.length - 1];
        const ex = EXERCISES[last.exerciseId];
        const eq = EQUIPMENT[ex.equipmentId];
        state.sheetContext.loadGrams = stepLoad(
          state.sheetContext.loadGrams,
          eq.availableLoads,
          target.getAttribute("data-dir") === "up"
        );
        render();
        break;
      }
      case "edit-step-rep": {
        const up = target.getAttribute("data-dir") === "up";
        state.sheetContext.reps = Math.max(0, state.sheetContext.reps + (up ? 1 : -1));
        render();
        break;
      }
      case "edit-cluster-rep": {
        const idx = Number(target.getAttribute("data-idx"));
        const up = target.getAttribute("data-dir") === "up";
        state.sheetContext.clusterReps[idx] = Math.max(0, state.sheetContext.clusterReps[idx] + (up ? 1 : -1));
        render();
        break;
      }
      case "edit-rating":
        state.sheetContext.rating = target.getAttribute("data-val");
        render();
        break;
      case "save-edit-last": {
        const last = state.session.logs[state.session.logs.length - 1];
        last.loadGrams = state.sheetContext.loadGrams;
        if (state.sheetContext.clusterReps) {
          last.clusterReps = [...state.sheetContext.clusterReps];
          last.reps = last.clusterReps.reduce((a, b) => a + b, 0);
        } else {
          last.reps = state.sheetContext.reps;
        }
        if (!last.isWarmup) last.rating = state.sheetContext.rating;
        state.sheet = null;
        state.sheetContext = null;
        persistSession();
        showToast("ست قبلی ویرایش شد");
        render();
        break;
      }
      case "open-ex-info":
        state.sheet = "exercise_info";
        state.sheetContext = { exerciseId: state.session.slots[state.session.slotIdx].exerciseId };
        render();
        break;
      case "close-sheet":
        state.sheet = null;
        state.sheetContext = null;
        render();
        break;
      case "close-summary":
        state.session = null;
        persistSession();
        state.screen = "home";
        render();
        break;
    }
  });

  /* ==================== URL QUERY PARAMS FOR AUTOMATED SCREENSHOTS ==================== */
  function applyUrlParams() {
    const params = new URLSearchParams(window.location.search);
    if (params.get("dir") === "b") state.direction = "b";
    if (params.get("dir") === "a") state.direction = "a";
    if (params.get("theme") === "dark") state.theme = "dark";
    if (params.get("theme") === "light") state.theme = "light";
    if (params.get("scale") === "130") state.scale = "130";
    if (params.get("dbmode") === "both") state.dumbbellMode = "BOTH_HANDS";
    if (params.get("hidebar") === "1") {
      document.documentElement.classList.add("hide-proto-bar");
    }
    const sc = params.get("scenario");
    if (sc) {
      jumpToScenario(sc);
      if (params.get("keypad") === "1" && state.session) {
        const ex = EXERCISES[state.session.slots[state.session.slotIdx].exerciseId];
        const disp = getDisplayGrams(ex, state.session.inputLoadGrams);
        state.sheet = "keypad";
        state.sheetContext = { raw: disp == null ? "" : String(disp / 1000), anchorGrams: disp };
        render();
      }
      return true;
    }
    return false;
  }

  /* ==================== BOOT ==================== */
  const restored = loadPersistedSession();
  if (restored) {
    state.session = restored;
    startTimerLoop();
  }
  if (!applyUrlParams()) {
    render();
  }
})();
