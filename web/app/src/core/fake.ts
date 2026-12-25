import type { ActiveSession, BodyMuscle, MuscleLevel, MuscleStatus, Core, CoreState, Equipment, Exercise, HealthAnswers, SessionPreview, SetPosition, SetRecord } from './contract'

export type Scenario = 'new' | 'redFlags' | 'needsLimits' | 'home' | 'warmup' | 'normal' | 'cluster'
  | 'expired' | 'resting' | 'pain' | 'unavailable' | 'otherDevice' | 'offline' | 'loginExpired' | 'neverSynced'

// Screen fixtures only. No prescriptions, validation or catalog data.
export function snapshot(scene: Scenario): CoreState {
  const now = new Date().toISOString()
  const equipment: Equipment[] = [{ id: 'test', type: 'test', nameFa: 'دستگاه نمونه', available: true,
    minGrams: 0, stepGrams: 500, maxGrams: 30000, extraLoadsGrams: [], barWeightGrams: null }]
  const exercise: Exercise = { id: 'demo', careful: null, parts: [], speed: false, compound: false, muscle: 'UPPER_BACK', helpers: ['BICEPS'], nameFa: 'حرکت نمونه', nameEn: 'Demo', primaryMuscle: 'BACK',
    bodyPosition: 'SEATED', loadType: 'TOTAL', equipmentType: 'test', requiredEquipmentTypes: ['test'],
    repMin: 5, repMax: 9, clusterEligible: false, autoLoad: true, implementCount: 1, tags: [],
    substitutes: [], cuesFa: ['نمونه'], youtube: { type: 'Search', url: 'https://www.youtube.com/results?search_query=demo' } }
  const pattern = scene === 'cluster' ? [3, 3] : null
  const slot = { order: 0, exercise, equipmentId: 'test', plannedSets: 3, clusterPattern: pattern,
    restSeconds: 60, intraClusterSeconds: null, reason: { careful: null, code: 'PLANNED' as const, args: [] } }
  const target = { loadGrams: 5500, reps: 7, clusterPattern: pattern, reason: slot.reason, dropQuestion: null }
  const preview: SessionPreview = { type: 'UPPER_A', variant: 'FULL', slots: [slot], removed: [],
    healthNotices: [], durationMinutes: '30..40', warmup: { slot, activities: ['STANDING_MARCH'],
      cardioMinutes: 4, ramp: [target] }, painFollowUps: [], dropAnswers: [], deloadOffer: null, deload: null,
    fullSetsByMuscle: null }
  const position: SetPosition = { sessionId: 2, slotOrder: 0, isWarmup: scene === 'warmup', setIndex: 0,
    clusterPart: pattern ? 1 : null, revision: 0 }
  const record: SetRecord = { id: 1, position, exerciseId: 'demo', equipmentId: 'test', loadType: 'TOTAL',
    loadGrams: 5500, reps: [7], rating: 'OK', estimatedRir: null, status: 'DONE', loggedAt: now }
  const rest = scene === 'resting' || scene === 'expired'
  const active: ActiveSession = { expired: scene === 'expired', restMove: null, extras: [], id: 2, startedAt: now, preview, position: rest ? { ...position, setIndex: 1 } : position,
    target: scene === 'unavailable' || scene === 'pain' ? null : target, records: rest ? [record] : [],
    painEvents: scene === 'pain' ? [{ position, exerciseId: 'demo', area: 'WRIST', noteFa: null, createdAt: now }] : [],
    pendingClusterReps: pattern ? [3] : [], undoPosition: rest ? position : null, awaitingPainDecision: scene === 'pain',
    resumeConfirmationRequired: false, timer: rest ? { type: 'Running', kind: 'REST', startedAt: now,
      endsAt: new Date(Date.now() + 60000).toISOString(), totalSeconds: 60 } : { type: 'Idle' },
    doneWorkSets: rest ? 1 : 0, plannedWorkSets: 3, hasUnfinishedWork: true, currentSlot: slot }
  const answers: HealthAnswers = { conditions: scene === 'needsLimits' ? { KNEE: 'YES' } : {},
    redFlags: scene === 'redFlags' ? { EXERTIONAL_CHEST_PAIN: 'YES' } : {}, relatedSurgery: null, currentPain: null }
  const gate: CoreState['gate'] = scene === 'redFlags' ? { type: 'Blocked', redFlags: ['EXERTIONAL_CHEST_PAIN'], pregnancy: false }
    : scene === 'needsLimits' ? { type: 'NeedsSpecialistLimits', tags: ['KNEE'], currentPain: false, relatedSurgery: false }
    : scene === 'new' || scene === 'neverSynced' ? { type: 'NeedsScreening' } : { type: 'Open' }
  const open = gate.type === 'Open'
  const catalog: CoreState['catalog'] = { demo: { exercise, media: { type: 'Placeholder' } } }
  const samples: [BodyMuscle, MuscleLevel, number, number | null, number, string][] = [
    ['FRONT_DELT', 1, 20, 3, 6, 'پرس سرشانه دمبل نشسته'],
    ['SIDE_DELT', 1, 20, 4, 6, 'نشر جانب دمبل'],
    ['REAR_DELT', 1, 20, null, 0, 'فیس‌پول سیم‌کش'],
    ['UPPER_CHEST', 1, 20, 5, 3, 'پرس بالاسینه دمبل'],
    ['TRICEPS', 2, 16, 3, 9, 'پشت‌بازو سیم‌کش'],
    ['INNER_ARM', 2, 16, 4, 3, 'جلوبازو تمرکزی نشسته'],
    ['UPPER_ABS', 2, 16, 3, 6, 'کرانچ سیم‌کش ایستاده'],
    ['KNEE_QUADS', 2, 16, 1, 6, 'استپ‌آپ روی نیمکت با دمبل'],
    ['LATS', 3, 12, 2, 9, 'روئینگ تک‌دمبل روی نیمکت'],
    ['UPPER_BACK', 3, 12, 3, 6, 'روئینگ دمبل با تکیه‌ی سینه روی نیمکت'],
    ['LOWER_BACK', 3, 12, 4, 3, 'ددلیفت هالتر'],
    ['LOWER_ABS', 3, 12, 5, 6, 'بالاآوردن زانو آویزان'],
    ['BICEPS', 3, 12, 6, 9, 'جلوبازو دمبل ایستاده'],
    ['CHEST', 3, 12, 2, 6, 'پرس سینه هالتر'],
    ['TRAPS', 4, 8, 1, 3, 'شراگ دمبل'],
    ['OBLIQUES', 4, 8, 3, 6, 'پالوف پرس ایستاده'],
    ['FOREARMS', 4, 8, 5, 3, 'ساعد دمبل نشسته'],
    ['QUADS', 4, 8, 6, 6, 'اسکوات هالتر'],
    ['HAMSTRINGS', 3, 12, 1, 6, 'پشت‌پا نشسته'],
    ['GLUTES', 0, 0, null, 3, 'پول‌ترو سیم‌کش'],
    ['CALVES', 4, 8, 4, 6, 'ساق ایستاده دستگاه'],
  ]
  const muscles: MuscleStatus[] = samples.map(([muscle, level, targetHalfSets, daysSince, weekHalfSets, nameFa], index) => {
    const exerciseIds = [1, 2, 3].map(n => {
      const id = `sample_${index}_${n}`
      catalog[id] = { exercise: { ...exercise, muscle, helpers: [], id, nameFa: `${nameFa} · ${'۱۲۳'[n - 1]}` },
        media: { type: 'Placeholder' } }
      return id
    })
    return { muscle, parts: [], level, daysSince, weekHalfSets, targetHalfSets, ready: index !== 7, readyInDays: index === 7 ? 1 : 0,
      exerciseIds: open ? exerciseIds : [], blocked: open ? null : { careful: null, code: 'NO_ALLOWED_SUBSTITUTE', args: [] } }
  })
  // The active demo lift can also appear in scripted optional blocks.
  if (open && scene !== 'home') muscles.find(m => m.muscle === exercise.muscle)!.exerciseIds.push(exercise.id)
  const selected = muscles.slice(0, open ? 7 : 0).map(({ muscle, level, daysSince, exerciseIds }) => ({
    why: 'SMALL_AFTER_BIG' as const, muscle, level, daysSince, picked: exerciseIds.slice(0, 1),
    suggestions: exerciseIds.map((exerciseId, i) => ({ exerciseId, parts: [], helper: false, lastLoadGrams: i || !daysSince ? null : 7500 })),
  }))
  const slots = selected.map(({ picked }, order) => ({ ...slot, order, exercise: catalog[picked[0]].exercise }))
  const day: CoreState['day'] = open ? { trainedDays: [], daysInRow: 0, advice: 'NONE', focus: 'FULL_UPPER', extras: [], variant: 'FULL', daysSinceSession: 1,
    lastSessionAt: new Date(Date.now() - 86400000).toISOString(), muscles: selected,
    preview: { ...preview, type: 'MUSCLE_DAY', slots, warmup: { ...preview.warmup!, slot: slots[0] } } } : null
  const summary: CoreState['summary'] = { extras: [], id: 1, type: 'UPPER_A', variant: 'SHORT', status: 'INCOMPLETE',
    startedAt: now, endedAt: now, plannedWorkSets: 3, records: [{ ...record, position: { ...position, sessionId: 1 } }],
    painEvents: [], unfinishedCluster: null, plannedSlots: [slot], deload: null, dropAnswers: [],
    doneWorkSets: 1, workReps: 7, skippedPainSets: 0 }
  const fresh = gate.type === 'NeedsScreening'
  return {
    restorePending: false, restoreRevision: 'demo-1', restoreNeedsExport: !fresh,
    onboarding: fresh ? { currentStep: 'DISCLAIMER', disclaimer: null, profile: null, health: null, gym: null, style: null }
      : { currentStep: 'COMPLETE', disclaimer: { type: 'Disclaimer', acceptedAt: now },
        profile: { type: 'Profile', goal: 'PERFORMANCE', ageYears: 30, experience: 'BEGINNER', durationMinutes: 40,
          bodyWeightGrams: null, focus: null }, health: { type: 'Health', answers },
        gym: { type: 'Gym', items: equipment, dumbbellMode: 'PER_HAND' },
        style: { type: 'TrainingStyle', bodyweight: true, clusters: false } },
    screening: { answers, limits: [], clearanceDate: null, rulesReviewed: false, specialistAssessmentCurrent: false },
    gate, healthNotices: ['UNREVIEWED_RULES'], needsAssessment: [], equipment, newEquipment: scene === 'home' ? [{ ...equipment[0], id: 'elliptical', type: 'elliptical', nameFa: 'الپتیکال', stepGrams: 0, maxGrams: 0 }] : [], muscles, day, active: open && scene !== 'home' ? active : null,
    timer: active.timer, summary: fresh ? null : summary, history: fresh ? [] : [summary],
    catalog, home: null, homeHistory: [], moves: [], extrasEnabled: { BALANCE: true, SPEED: true, STRETCH: true, HOME: true, POSTURE: true }, importPreview: null,
    sync: { status: scene === 'offline' || scene === 'neverSynced' ? 'OFFLINE' : scene === 'loginExpired' ? 'LOGIN_EXPIRED' : 'SYNCED',
      ready: scene !== 'neverSynced', pending: scene === 'offline' ? 1 : 0, otherDeviceActive: scene === 'otherDevice' },
  }
}

export function createFake(scene: Scenario = 'home'): Core & { show(scene: Scenario): void } {
  let state = snapshot(scene)
  const listeners = new Set<(s: CoreState) => void>()
  function publish(next: CoreState) {
    state = next
    listeners.forEach(fn => fn(state))
  }
  return {
    show: name => publish(snapshot(name)),
    getState: () => state,
    subscribe(fn) { listeners.add(fn); fn(state); return () => listeners.delete(fn) },
    async dispatch(c) {
      switch (c.type) {
        case 'dismissRestoreNotice': publish({ ...state, restoreDropped: false }); break
        case 'start': publish(snapshot('warmup')); return { type: 'Started', sessionId: 2 }
        case 'finish': publish(snapshot('home')); return { type: 'Finished', summary: state.summary }
        case 'reportPain': publish(snapshot('pain')); return { type: 'Substitutes', exercises: [] }
        case 'substitutes': return { type: 'Substitutes', exercises: [] }
        case 'loadStep': return { type: 'LoadStep', grams: null }
        case 'confirmNewEquipment': {
          const items = [...state.equipment.map(item => c.existing?.find(e => e.id === item.id) ?? item), ...c.items]
          const gym = state.onboarding.gym
          publish({ ...state, equipment: items, newEquipment: [], onboarding: { ...state.onboarding,
            gym: gym && { ...gym, items, dumbbellMode: c.dumbbellMode ?? gym.dumbbellMode } } })
          break
        }
        case 'resetMuscleLevels': publish({ ...state, muscles: snapshot(scene).muscles }); break
        case 'setMuscleLevel': publish({ ...state, muscles: state.muscles.map(m =>
          m.muscle === c.muscle ? { ...m, level: c.level } : m) }); break
        case 'planDay': {
          const day = state.day
          if (day) {
            const samples = snapshot('home').day!
            const knee = c.focus === 'KNEE_AND_BACK' ? state.muscles
              .filter(m => ['KNEE_QUADS', 'LOWER_BACK', 'HAMSTRINGS'].includes(m.muscle))
              .map(m => ({ muscle: m.muscle, exerciseIds: m.exerciseIds.slice(0, 1) })) : null
            const muscles = (c.picks ?? knee)?.map(p => {
              const { muscle, level, daysSince, exerciseIds } = state.muscles.find(m => m.muscle === p.muscle)!
              return { why: 'SMALL_AFTER_BIG' as const, muscle, level, daysSince, picked: p.exerciseIds,
                suggestions: exerciseIds.map(exerciseId => ({ exerciseId, parts: [], helper: false, lastLoadGrams: null })) }
            })
              ?? samples.muscles.slice(0, c.variant === 'SHORT' ? 3 : 7)
            const slots = muscles.flatMap(m => m.picked).map((id, order) =>
              ({ ...samples.preview.slots[0], order, exercise: state.catalog[id].exercise }))
            publish({ ...state, day: { ...day, focus: c.focus ?? (c.picks ? 'CUSTOM' : samples.focus), variant: c.variant, muscles, preview: { ...day.preview, slots, warmup: slots.length ? { ...samples.preview.warmup!, slot: slots[0] } : null, variant: c.variant } } })
          }
          break
        }
        case 'takeOver': case 'skip': publish(snapshot('normal')); break
        case 'inspect': {
          const info = { createdAt: new Date().toISOString(), sessionCount: 1, setCount: 1, photoCount: 2,
            schemaVersion: 6, appVersionCode: 1, photosIncluded: true }
          publish({ ...state, importPreview: info })
          return { type: 'Valid', info }
        }
        case 'cancelImport': publish({ ...state, importPreview: null }); break
        case 'restore': {
          const info = state.importPreview
          if (!info) return { type: 'Failed', cause: 'PREVIEW_REQUIRED' }
          publish(snapshot('home'))
          return { type: 'Restored', info }
        }
        default:
          if ('at' in c) {
            publish(snapshot(c.type === 'logSet' ? 'resting' : 'normal'))
            return { type: 'Saved', position: c.at }
          }
      }
      return { type: 'Ok' }
    },
  }
}
