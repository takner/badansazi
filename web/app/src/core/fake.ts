import type { ActiveSession, Core, CoreState, Equipment, Exercise, HealthAnswers, SessionPreview, SetPosition, SetRecord } from './contract'

export type Scenario = 'new' | 'redFlags' | 'needsLimits' | 'home' | 'warmup' | 'normal' | 'cluster'
  | 'resting' | 'pain' | 'unavailable' | 'otherDevice' | 'offline' | 'loginExpired' | 'neverSynced'

// Screen fixtures only. No prescriptions, validation or catalog data.
export function snapshot(scene: Scenario): CoreState {
  const now = new Date().toISOString()
  const equipment: Equipment[] = [{ id: 'test', type: 'test', nameFa: 'دستگاه نمونه', available: true,
    minGrams: 0, stepGrams: 500, maxGrams: 30000, extraLoadsGrams: [], barWeightGrams: null }]
  const exercise: Exercise = { id: 'demo', nameFa: 'حرکت نمونه', nameEn: 'Demo', primaryMuscle: 'BACK',
    bodyPosition: 'SEATED', loadType: 'TOTAL', equipmentType: 'test', requiredEquipmentTypes: ['test'],
    repMin: 5, repMax: 9, clusterEligible: false, autoLoad: true, implementCount: 1, tags: [],
    substitutes: [], cuesFa: ['نمونه'], youtube: { type: 'Search', url: 'https://www.youtube.com/results?search_query=demo' } }
  const pattern = scene === 'cluster' ? [3, 3] : null
  const slot = { order: 0, exercise, equipmentId: 'test', plannedSets: 3, clusterPattern: pattern,
    restSeconds: 60, intraClusterSeconds: null, reason: { code: 'PLANNED' as const, args: [] } }
  const target = { loadGrams: 5500, reps: 7, clusterPattern: pattern, reason: slot.reason, dropQuestion: null }
  const preview: SessionPreview = { type: 'UPPER_A', variant: 'FULL', slots: [slot], removed: [],
    healthNotices: [], durationMinutes: '30..40', missedTrainingDate: null, warmup: { slot, activities: ['STANDING_MARCH'],
      cardioMinutes: 4, ramp: [target] }, painFollowUps: [], dropAnswers: [], deloadOffer: null, deload: null,
    missedWeek: null, fullSetsByMuscle: null }
  const position: SetPosition = { sessionId: 2, slotOrder: 0, isWarmup: scene === 'warmup', setIndex: 0,
    clusterPart: pattern ? 1 : null, revision: 0 }
  const record: SetRecord = { id: 1, position, exerciseId: 'demo', equipmentId: 'test', loadType: 'TOTAL',
    loadGrams: 5500, reps: [7], rating: 'OK', estimatedRir: null, status: 'DONE', loggedAt: now }
  const rest = scene === 'resting'
  const active: ActiveSession = { id: 2, startedAt: now, preview, position: rest ? { ...position, setIndex: 1 } : position,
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
  const next = gate.type === 'Open' ? preview : null
  const summary: CoreState['summary'] = { id: 1, type: 'UPPER_A', variant: 'SHORT', status: 'INCOMPLETE',
    startedAt: now, endedAt: now, plannedWorkSets: 3, records: [{ ...record, position: { ...position, sessionId: 1 } }],
    painEvents: [], unfinishedCluster: null, plannedSlots: [slot], deload: null, dropAnswers: [],
    doneWorkSets: 1, workReps: 7, skippedPainSets: 0 }
  const fresh = gate.type === 'NeedsScreening'
  return {
    onboarding: fresh ? { currentStep: 'DISCLAIMER', disclaimer: null, profile: null, health: null, gym: null, style: null, schedule: null }
      : { currentStep: 'COMPLETE', disclaimer: { type: 'Disclaimer', acceptedAt: now },
        profile: { type: 'Profile', goal: 'PERFORMANCE', ageYears: 30, experience: 'BEGINNER', durationMinutes: 40,
          bodyWeightGrams: null, focus: null }, health: { type: 'Health', answers },
        gym: { type: 'Gym', items: equipment, dumbbellMode: 'PER_HAND' },
        style: { type: 'TrainingStyle', bodyweight: true, clusters: false },
        schedule: { type: 'Schedule', days: ['SATURDAY'], time: '14:00', canReschedule: true, effectiveFrom: null } },
    screening: { answers, limits: [], clearanceDate: null, rulesReviewed: false, specialistAssessmentCurrent: false },
    gate, healthNotices: ['UNREVIEWED_RULES'], needsAssessment: [], equipment, next, preview: next, active: next && scene !== 'home' ? active : null,
    timer: active.timer, summary: fresh ? null : summary, history: fresh ? [] : [summary],
    catalog: { demo: { exercise, media: { type: 'Placeholder' } } }, importPreview: null,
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
        case 'start': publish(snapshot('warmup')); return { type: 'Started', sessionId: 2 }
        case 'finish': publish(snapshot('home')); return { type: 'Finished', summary: state.summary }
        case 'reportPain': publish(snapshot('pain')); return { type: 'Substitutes', exercises: [] }
        case 'substitutes': return { type: 'Substitutes', exercises: [] }
        case 'loadStep': return { type: 'LoadStep', grams: null }
        case 'preview': publish({ ...state, preview: state.next && { ...state.next, variant: c.variant } }); break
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
