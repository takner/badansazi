// Browser boundary. Dates and UTC instants are ISO strings. IDs are safe integers.
// A snapshot is published only after local persistence succeeds. Subscribe fires immediately.
export type SessionType = 'UPPER_A' | 'LOWER_A' | 'UPPER_B' | 'LOWER_B' | 'MUSCLE_DAY'
export type SessionVariant = 'FULL' | 'SHORT'
export type SessionStatus = 'ACTIVE' | 'COMPLETED' | 'INCOMPLETE'
export type SetStatus = 'DONE' | 'SKIPPED' | 'SKIPPED_PAIN'
export type LoadType = 'PER_HAND' | 'TOTAL' | 'PLATES_ADDED' | 'MACHINE_STACK' | 'BODYWEIGHT'
export type SetRating = 'EASY' | 'OK' | 'HARD'
export type TimerKind = 'REST' | 'CLUSTER_INTRA' | 'CLUSTER_INTER'
export type Muscle = 'CHEST' | 'BACK' | 'SHOULDERS' | 'BICEPS' | 'TRICEPS' | 'QUADS' | 'HAMSTRINGS' | 'GLUTES' | 'CALVES' | 'CORE'
export type BodyPosition = 'STANDING' | 'SEATED' | 'LYING_ON_BENCH' | 'LYING_ON_MACHINE' | 'HANGING' | 'SUPPORTED'
export type BodyArea = 'NECK' | 'SHOULDER' | 'ELBOW' | 'WRIST' | 'CHEST' | 'UPPER_BACK' | 'LOWER_BACK' | 'HIP' | 'KNEE' | 'ANKLE' | 'OTHER'
export type BioTag = 'AXIAL' | 'OVERHEAD' | 'DEEP_KNEE' | 'HIP_HINGE' | 'GRIP' | 'SHOULDER_EXTENSION' | 'HIGH_BRACING' | 'SPINAL_FLEXION' | 'FLOOR_CONTACT'
export type HealthAnswer = 'YES' | 'NO' | 'UNKNOWN'
export type PainFollowUpKind = 'ASK_IF_STILL_IN_PAIN' | 'DISCUSS_REPEATED_PAIN_WITH_CLINICIAN'
export type WarmupActivity = 'TREADMILL_WALK' | 'STATIONARY_BIKE' | 'ELLIPTICAL' | 'STANDING_MARCH'
export type HealthTag = 'LOWER_BACK' | 'NECK' | 'SHOULDER' | 'KNEE' | 'WRIST_ELBOW' | 'HIGH_BP' | 'HERNIA' | 'PREGNANCY' | 'KIDNEY' | 'DIABETES' | 'GLUCOSE_LOWERING_MED' | 'EATING_DISORDER'
export type RedFlag = 'EXERTIONAL_CHEST_PAIN' | 'EXERTIONAL_FAINTING_OR_SEVERE_DIZZINESS' | 'BREATHLESSNESS_WITH_LIGHT_ACTIVITY' | 'HEART_DISEASE_WITHOUT_CLEARANCE' | 'ADVISED_AGAINST_EXERCISE' | 'RECENT_SURGERY_WITHOUT_CLEARANCE'
export type ReasonCode = 'PLANNED' | 'SHORT_SESSION' | 'SUBSTITUTED' | 'FIRST_LOG' | 'LAST_COMPARABLE_SET' | 'WARMUP' | 'LIGHT_WARMUP' | 'MISSING_EQUIPMENT' | 'MOVEMENT_LIMIT' | 'FLOOR_CONTACT' | 'PAIN_SUSPENSION' | 'BODYWEIGHT_DISABLED' | 'NO_ALLOWED_SUBSTITUTE' | 'PAIN_RETURN' | 'PAIN_RETURN_AT_MINIMUM' | 'PREVIOUS_SET_THIS_SESSION' | 'PROGRESS_STEP' | 'BUILD_REPS' | 'LARGE_STEP' | 'HOLD_LOAD' | 'ASSESSMENT_HOLD' | 'ABSENCE_RETURN' | 'BODYWEIGHT_MINIMUM' | 'REPEATED_MISS' | 'KEEP_CHOSEN' | 'LIGHTER_CHOSEN' | 'DELOAD' | 'RESUME_LOAD' | 'CLUSTER_IN_PROGRESS' | 'FROM_CLUSTER' | 'START_ESTIMATE' | 'START_TOO_HEAVY'
export type HealthNotice = 'UNREVIEWED_RULES' | 'DISCUSS_FASTING_WITH_CLINICIAN'
export type DropChoice = 'KEEP' | 'LIGHTER'
export type DeloadCause = 'HARD_SETS_AND_REGRESSIONS' | 'TRAINING_WEEKS'
export type DumbbellEntryMode = 'PER_HAND' | 'BOTH_HANDS'
export type GoalType = 'MAINTAIN_WEIGHT' | 'CHANGE_WEIGHT' | 'PERFORMANCE' | 'MUSCLE_FOCUS'
export type Experience = 'BEGINNER' | 'INTERMEDIATE' | 'ADVANCED'
export type OnboardingStep = 'DISCLAIMER' | 'PROFILE' | 'HEALTH' | 'EQUIPMENT' | 'TRAINING_STYLE' | 'COMPLETE'
export type LogFailure = 'SAVE_FAILED' | 'WRONG_ACTION' | 'INVALID_LOAD' | 'INVALID_REPS' | 'REST_RUNNING' | 'UNDO_EXPIRED' | 'UNKNOWN_SET' | 'SUBSTITUTE_UNAVAILABLE' | 'PAIN_DECISION_REQUIRED' | 'EXERCISE_UNAVAILABLE'
export type BackupFailure = 'WRONG_PASSWORD' | 'CORRUPT' | 'NEWER_SCHEMA' | 'NO_SPACE' | 'FILE_UNAVAILABLE' | 'EMPTY_PASSWORD' | 'PREVIEW_REQUIRED' | 'UNAVAILABLE'

export type ReasonArg
  = { type: 'ExerciseId'; id: string }
  | { type: 'Caution'; careful: Careful }
  | { type: 'EquipmentType'; id: string }
  | { type: 'Limit'; tag: BioTag }
  | { type: 'Reps'; count: number }
  | { type: 'Days'; count: number }
  | { type: 'Percent'; value: number }
  | { type: 'Steps'; count: number }
  | { type: 'Cycle'; cause: DeloadCause }
  | { type: 'FewerRepsAllowed' }

export type YoutubeLink
  = { type: 'Verified'; videoId: string; seconds?: number }
  | { type: 'Search'; url: string }

export type ExerciseMedia
  = { type: 'Animated'; path: string; posterPath: string; sourceNote: string; releaseReady: boolean }
  | { type: 'Placeholder' }

export type OnboardingAnswer
  = { type: 'Disclaimer'; acceptedAt: string }
  | { type: 'Profile'; goal: GoalType; ageYears: number; experience: Experience; durationMinutes: number; bodyWeightGrams: number | null; focus: Muscle | null }
  | { type: 'Health'; answers: HealthAnswers }
  | { type: 'Gym'; items: Equipment[]; dumbbellMode: DumbbellEntryMode }
  | { type: 'TrainingStyle'; bodyweight: boolean; clusters: boolean }

export type TrainingGate
  = { type: 'Open' }
  | { type: 'NeedsScreening' }
  | { type: 'Blocked'; redFlags: RedFlag[]; pregnancy: boolean }
  | { type: 'NeedsSpecialistLimits'; tags: HealthTag[]; currentPain: boolean; relatedSurgery: boolean }

export type TimerState
  = { type: 'Idle' }
  | { type: 'Running'; kind: TimerKind; endsAt: string; startedAt: string; totalSeconds: number }
  | { type: 'Finished'; kind: TimerKind }

export type StartResult
  = { type: 'Started'; sessionId: number }
  | { type: 'AlreadyActive'; sessionId: number }
  | { type: 'GateClosed'; gate: TrainingGate }
  | { type: 'OnboardingIncomplete'; step: OnboardingStep }
  | { type: 'ConfirmSameDay' }
  | { type: 'NoAllowedExercises' }
  | { type: 'InvalidSwap'; slotOrder: number }
  | { type: 'SaveFailed' }

export type LogResult
  = { type: 'Saved'; position: SetPosition }
  | { type: 'AlreadyLogged'; position: SetPosition }
  | { type: 'StalePosition'; current: SetPosition | null }
  | { type: 'Failed'; cause: LogFailure }

export interface Reason {
  careful: Careful | null
  code: ReasonCode
  args: ReasonArg[]
}

export type BodyMuscle =
  | 'FRONT_DELT' | 'SIDE_DELT' | 'REAR_DELT' | 'UPPER_CHEST'
  | 'TRICEPS' | 'INNER_ARM' | 'UPPER_ABS' | 'KNEE_QUADS'
  | 'LATS' | 'UPPER_BACK' | 'LOWER_BACK' | 'LOWER_ABS' | 'BICEPS' | 'CHEST'
  | 'TRAPS' | 'OBLIQUES' | 'FOREARMS' | 'QUADS' | 'HAMSTRINGS' | 'GLUTES' | 'CALVES'
export type MusclePart =
  | 'CHEST_MID' | 'CHEST_LOWER'
  | 'REAR_DELT_HEAD' | 'ROTATOR_CUFF'
  | 'TRICEPS_LONG' | 'TRICEPS_LATERAL' | 'TRICEPS_MEDIAL'
  | 'BICEPS_SHORT' | 'BRACHIALIS'
  | 'LATS_UPPER' | 'LATS_LOWER'
  | 'MID_BACK' | 'LOWER_TRAPS'
  | 'FOREARM_FLEXORS' | 'FOREARM_EXTENSORS' | 'BRACHIORADIALIS'
  | 'VASTUS_MEDIALIS' | 'VASTUS_LATERALIS' | 'RECTUS_FEMORIS'
  | 'HAM_KNEE' | 'HAM_HIP'
  | 'GASTROCNEMIUS' | 'SOLEUS'
  | 'FRONT_DELT'
  | 'SIDE_DELT'
  | 'UPPER_CHEST'
  | 'UPPER_ABS'
  | 'LOWER_BACK'
  | 'LOWER_ABS'
  | 'BICEPS'
  | 'TRAPS'
  | 'OBLIQUES'
  | 'QUADS'
  | 'GLUTES'
export interface PartStatus { part: MusclePart; halfSets14: number; daysSince: number | null; blocked: Reason | null }
export type DayAdvice = 'NONE' | 'SMALLER_DAY' | 'REST_ADVISED' | 'WEEK_FULL'
export type Careful = 'LOADED_BACK' | 'BAR_OVER_BODY' | 'KNEE_LOAD' | 'SHOULDER_STRETCH' | 'SLIP_OR_SWING'
export type DayFocus = 'PUSH' | 'PULL' | 'SHOULDERS_ARMS' | 'KNEE_AND_BACK' | 'FULL_UPPER' | 'CUSTOM'
export type DayWhy = 'FIRST_WHILE_FRESH' | 'AFTER_PRESSES' | 'AFTER_PULLS' | 'SMALL_AFTER_BIG' | 'TRUNK_LAST'
export interface HomeRound { minutes: number; moves: Extra[]; daysSince: number | null }
export type ExtraKind = 'BALANCE' | 'SPEED' | 'STRETCH' | 'HOME' | 'POSTURE'
export interface Move {
  youtube?: YoutubeLink | null
  careful: Careful | null; cuesFa: string[]
  id: string; nameFa: string; kind: ExtraKind; muscles: BodyMuscle[]; tags: BioTag[]
}
export interface Extra {
  picture?: string
  pictureEasier?: boolean
  restSeconds: number | null
  id: string; kind: ExtraKind; moveId: string; sets: number; seconds: number | null; reps: number | null
  perSide: boolean; loadGrams: number | null; step: 1 | 2 | 3; state: 'OPEN' | 'DONE' | 'SKIPPED'
}
export type MuscleLevel = 0 | 1 | 2 | 3 | 4
export interface MuscleStatus {
  parts: PartStatus[]
  muscle: BodyMuscle
  level: MuscleLevel
  daysSince: number | null
  weekHalfSets: number
  targetHalfSets: number
  ready: boolean
  readyInDays: number
  exerciseIds: string[]
  blocked: Reason | null
}

export interface Suggestion { exerciseId: string; helper: boolean; lastLoadGrams: number | null; startLoadGrams?: number | null; parts: MusclePart[] }
export interface DayMuscle {
  why: DayWhy
  muscle: BodyMuscle
  level: MuscleLevel
  daysSince: number | null
  suggestions: Suggestion[]
  picked: string[]
}

export type Weekday = 'SATURDAY' | 'SUNDAY' | 'MONDAY' | 'TUESDAY' | 'WEDNESDAY' | 'THURSDAY' | 'FRIDAY'
export interface DayPlan {
  isFreeDay?: boolean
  trainedDays: string[]
  daysInRow: number
  advice: DayAdvice
  focus: DayFocus
  extras: Extra[]
  variant: SessionVariant
  daysSinceSession: number | null
  lastSessionAt: string | null
  muscles: DayMuscle[]
  preview: SessionPreview
}

export type DayPick = { muscle: BodyMuscle; exerciseIds: string[] }

export interface Exercise {
  careful: Careful | null
  parts: MusclePart[]
  speed: boolean
  compound: boolean
  muscle: BodyMuscle
  helpers: BodyMuscle[]
  id: string
  nameFa: string
  nameEn: string
  primaryMuscle: Muscle
  bodyPosition: BodyPosition
  loadType: LoadType
  equipmentType: string
  repMin: number
  repMax: number
  clusterEligible: boolean
  autoLoad: boolean
  implementCount: number
  tags: BioTag[]
  substitutes: string[]
  cuesFa: string[]
  youtube: YoutubeLink
  requiredEquipmentTypes: string[]
}

export interface SetTarget {
  loadGrams: number | null
  reps: number
  clusterPattern: number[] | null
  reason: Reason
  dropQuestion: DropQuestion | null
}

export interface SessionPreview {
  type: SessionType
  variant: SessionVariant
  slots: PlannedSlot[]
  removed: RemovedSlot[]
  healthNotices: HealthNotice[]
  durationMinutes: string
  warmup: WarmupPlan | null
  painFollowUps: PainFollowUp[]
  dropAnswers: DropAnswer[]
  deloadOffer: DeloadOffer | null
  deload: DeloadCause | null
  fullSetsByMuscle: Partial<Record<Muscle, number>> | null
}

export interface PainFollowUp {
  slotOrder: number
  exerciseId: string
  kind: PainFollowUpKind
}

export interface WarmupPlan {
  slot: PlannedSlot
  activities: WarmupActivity[]
  cardioMinutes: number
  ramp: SetTarget[]
}

export interface PlannedSlot {
  order: number
  exercise: Exercise
  equipmentId: string
  plannedSets: number
  clusterPattern: number[] | null
  restSeconds: number
  intraClusterSeconds: number | null
  reason: Reason
}

export interface RemovedSlot {
  order: number
  exerciseId: string
  reason: Reason
}

// assisted_pullup_machine uses BODYWEIGHT. Store help as negative grams (0 = unassisted).
// Its grid is signed too. A step up means less assistance.
export interface Equipment {
  id: string
  type: string
  nameFa: string
  available: boolean
  stepGrams: number
  minGrams: number
  maxGrams: number
  barWeightGrams: number | null
  extraLoadsGrams: number[]
}

export interface DropOption {
  loadGrams: number | null
  reps: number
  sets: number
}

export interface DropQuestion {
  keep: DropOption
  lighter: DropOption
}

export interface DropAnswer {
  at: SetPosition
  exerciseId: string
  question: DropQuestion
  choice: DropChoice
}

export interface DeloadOffer {
  afterSessionId: number
  cause: DeloadCause
}

export interface OnboardingState {
  disclaimer: Extract<OnboardingAnswer, { type: 'Disclaimer' }> | null
  profile: Extract<OnboardingAnswer, { type: 'Profile' }> | null
  health: Extract<OnboardingAnswer, { type: 'Health' }> | null
  gym: Extract<OnboardingAnswer, { type: 'Gym' }> | null
  style: Extract<OnboardingAnswer, { type: 'TrainingStyle' }> | null
  currentStep: OnboardingStep
}

export interface HealthAnswers {
  conditions: Partial<Record<HealthTag, HealthAnswer>>
  redFlags: Partial<Record<RedFlag, HealthAnswer>>
  relatedSurgery: HealthAnswer | null
  currentPain: HealthAnswer | null
}

export interface MovementLimits {
  tags: BioTag[]
  fromSpecialist: boolean
  noteFa: string | null
}

export interface HealthScreening {
  answers: HealthAnswers
  limits: MovementLimits[]
  clearanceDate: string | null
  rulesReviewed: boolean
  specialistAssessmentCurrent: boolean
}

export interface SetPosition {
  sessionId: number
  slotOrder: number
  isWarmup: boolean
  setIndex: number
  clusterPart: number | null
  revision: number
}

export interface PainEvent {
  correctedSetId?: number
  pending?: boolean
  position: SetPosition
  exerciseId: string
  area: BodyArea
  noteFa: string | null
  createdAt: string
}

export interface SetRecord {
  id: number
  position: SetPosition
  exerciseId: string
  equipmentId: string
  loadType: LoadType
  loadGrams: number | null
  reps: number[]
  rating: SetRating | null
  correctedRating?: 'PAIN'
  estimatedRir: number | null
  status: SetStatus
  loggedAt: string
}

export interface ActiveSession {
  expired: boolean
  restMove: (Extra & { confirmOnly: boolean }) | null
  extras: Extra[]
  id: number
  startedAt: string
  preview: SessionPreview
  position: SetPosition | null
  target: SetTarget | null
  records: SetRecord[]
  painEvents: PainEvent[]
  pendingClusterReps: number[]
  undoPosition: SetPosition | null
  awaitingPainDecision: boolean
  resumeConfirmationRequired: boolean
  timer: TimerState
  doneWorkSets: number
  plannedWorkSets: number
  hasUnfinishedWork: boolean
  currentSlot: PlannedSlot | null
  canPrefer?: boolean
}

export interface PartialCluster {
  position: SetPosition
  exerciseId: string
  loadGrams: number
  reps: number[]
}

export interface SessionSummary {
  extras: Extra[]
  id: number
  type: SessionType
  variant: SessionVariant
  status: SessionStatus
  startedAt: string
  endedAt: string
  plannedWorkSets: number
  records: SetRecord[]
  painEvents: PainEvent[]
  unfinishedCluster: PartialCluster | null
  plannedSlots: PlannedSlot[]
  deload: DeloadCause | null
  dropAnswers: DropAnswer[]
  doneWorkSets: number
  workReps: number
  skippedPainSets: number
}

export interface BackupInfo {
  createdAt: string
  sessionCount: number
  setCount: number
  photoCount: number
  schemaVersion: number
  appVersionCode: number
  photosIncluded: boolean
}

export interface SyncStatus {
  status: 'NEVER_SYNCED' | 'SYNCING' | 'SYNCED' | 'OFFLINE' | 'LOGIN_EXPIRED' | 'SCHEMA_CONFLICT' | 'TOO_LARGE' | 'ERROR'
  ready: boolean // false until the initial pull completes, including all pages
  pending: number
  otherDeviceActive: boolean
}
export interface LastWork { exerciseId: string; date: string; grams: number; reps: number }
export interface ProgramCard {
  other: string[]
  key: number
  fa: string
  en: string
  low: number
  high: number
  seconds: number
  slowSeconds: number
  perSide: boolean
  sets: number
  choices: string[]
  selected: string | null
  last: LastWork | null
  recoveryDays: number
  emptyReason: 'DUPLICATE_EXERCISE' | 'SET_LIMIT' | 'DAY_FULL' | null
  disabledMuscle: BodyMuscle | null
}
export interface WeeklyProgram {
  weekdays: Weekday[]
  day: number
  intro: boolean
  cards: ProgramCard[]
  additions: DayPick[]
  timed: string | null
}
export interface CoreState {
  program?: WeeklyProgram | null
  automatic?: boolean
  best?: Record<string, LastWork>
  freeDay?: Weekday | null
  preferredLifts?: Partial<Record<MusclePart, string>>
  restorePending: boolean
  restoreDropped?: boolean
  restoreRevision: string
  restoreNeedsExport: boolean
  home: HomeRound | null
  homeHistory: { date: string; moves: Extra[] }[]
  moves: Move[]
  extrasEnabled: Record<ExtraKind, boolean>
  onboarding: OnboardingState
  screening: HealthScreening
  gate: TrainingGate
  healthNotices: HealthNotice[]
  needsAssessment: HealthTag[]
  equipment: Equipment[]
  newEquipment: Equipment[] // Missing types for a saved gym, initially enabled. Empty during first setup.
  muscles: MuscleStatus[]
  day: DayPlan | null
  active: ActiveSession | null
  timer: TimerState
  summary: SessionSummary | null
  history: SessionSummary[]
  catalog: Record<string, { repsOnly?: boolean; exercise: Exercise; media: ExerciseMedia }>
  sync: SyncStatus
  importPreview: BackupInfo | null // photoCount is the number skipped
}

// Browser-only controls are owned by the shell, never sent to the training store.
export interface LoginState { status: 'SIGNED_OUT' | 'SIGNED_IN' | 'NOT_SET_UP' | 'INVALID' | 'RATE_LIMITED' | 'OFFLINE' }
export interface SettingsState {
  theme: 'LIGHT' | 'DARK' | 'AUTO'
  sound: boolean
  vibration: boolean
  notifications: 'ON' | 'OFF' | 'DENIED' | 'UNSUPPORTED'
  sync: SyncStatus
  importPreview: BackupInfo | null
}

type Entry = { at: SetPosition; loadGrams: number; reps: number }
type Swaps = Record<number, string>
export type Command =
  | { type: 'save'; step: OnboardingAnswer }
  | { type: 'updateHealth'; answers: HealthAnswers }
  | ({ type: 'setMovementLimits' } & MovementLimits)
  | { type: 'confirmClearance'; date: string }
  | { type: 'updateEquipment'; item: Equipment }
  // Include every pending type, even disabled ones. Other edits on the same form are optional.
  | { type: 'confirmNewEquipment'; items: Equipment[]; existing?: Equipment[]; dumbbellMode?: DumbbellEntryMode }
  | { type: 'loadStep'; equipmentId: string; fromGrams: number; up: boolean }
  | { type: 'setMuscleLevel'; muscle: BodyMuscle; level: MuscleLevel }
  | { type: 'resetMuscleLevels' }
  | { type: 'setAutomatic'; on: boolean }
  | { type: 'programDay'; day: number; key?: number; exerciseId?: string | null; additions?: DayPick[] }
  | { type: 'setFreeDay'; day: Weekday | null }
  | { type: 'preferSwap'; at: SetPosition; exerciseId: string }
  | { type: 'clearPreference'; part: MusclePart }
  | { type: 'finishExtra'; loadGrams?: number; id: string; easy: boolean }
  | { type: 'skipExtra'; id: string }
  | { type: 'setExtras'; kind: ExtraKind; on: boolean }
  | { type: 'planDay'; focus?: DayFocus; variant: SessionVariant; picks: DayPick[] | null }
  | { type: 'answerDeload'; offer: DeloadOffer; accept: boolean }
  | { type: 'answerStillInPain'; exerciseId: string; yes: boolean }
  | { type: 'reactivateManually'; exerciseId: string }
  | { type: 'substitutes'; sessionType: SessionType; slotOrder: number; swaps: Swaps }
  | { type: 'start'; programDay?: number; timed?: string | null; variant: SessionVariant; picks: DayPick[] | null; confirmedSameDay: boolean }
  | ({ type: 'logSet' | 'finishCluster'; rating: SetRating } & Entry)
  | ({ type: 'logWarmup' | 'logClusterPart' } & Entry)
  | { type: 'answerDrop'; at: SetPosition; question: DropQuestion; choice: DropChoice }
  | { type: 'undo' | 'skipSlot'; at: SetPosition }
  | { type: 'editSet'; setId: number; loadGrams: number; reps: number[]; rating: SetRating }
  | { type: 'editSet'; setId: number; rating: 'PAIN'; area?: BodyArea; noteFa?: string | null; loadGrams?: number; reps?: number[] }
  | { type: 'deleteSet'; setId: number }
  | { type: 'reportPain'; at: SetPosition; area: BodyArea; noteFa: string | null }
  | { type: 'swap'; at: SetPosition; exerciseId: string }
  | { type: 'adjust'; seconds: number }
  | { type: 'skip' | 'finish' | 'takeOver' | 'sync' | 'loginSync' | 'refresh' | 'cancelImport' }
  | { type: 'inspect'; file: ArrayBuffer; password: string }
  | { type: 'dismissRestoreNotice' }
  | { type: 'restore'; confirmed: boolean; exportedRevision: string | null }

export type Failure = 'DUPLICATE_EXERCISE' | 'DAY_EXERCISE_LIMIT' | 'DAY_SET_LIMIT' | 'WEEK_SET_LIMIT' | 'MUSCLE_SET_LIMIT'
  | LogFailure | BackupFailure | 'OTHER_DEVICE_ACTIVE' | 'INITIAL_SYNC_REQUIRED'
  | 'NEEDS_CONNECTION' | 'PAIN_UNCONFIRMED' | 'PAIN_ALREADY_SAVED' | 'VISIT_EXPIRED' | 'CONFIRM_EXPORT_REQUIRED' | 'EXPORT_OUTDATED' | 'INVALID_INPUT' | 'STALE_OFFER' | 'SYNC_FAILED' | 'TOO_LARGE'
export type Result = StartResult | LogResult | { type: 'Failed'; cause: Failure; stopped?: boolean }
  | { type: 'Ok' }
  | { type: 'LoadStep'; grams: number | null }
  | { type: 'Substitutes'; exercises: Exercise[] }
  | { type: 'Finished'; summary: SessionSummary | null }
  | { type: 'Valid' | 'Restored'; info: BackupInfo }

export interface Core {
  discardDraft?(): Promise<Result>
  close?(): Promise<void>
  getState(): CoreState
  subscribe(listener: (state: CoreState) => void): () => void
  dispatch(command: Command): Promise<Result>
}
