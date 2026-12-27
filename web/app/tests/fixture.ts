// Compiled only with --mode test. Drive the immutable fake through a real browser
// transaction so tests can interrupt a save and reopen the same committed snapshot.
import { createCore, indexedDBPort, type Change, type Metadata } from '../../core/index.mjs'
import { pictures } from './pictures'
import { demo } from '../src/core/demo'
import type { Scenario } from '../src/core/fake'
import type { Core, CoreState, Command, Failure, OnboardingStep } from '../src/core/contract'

declare global {
  interface Window {
    weeklySeed?: { rows: Change[]; meta: Metadata }
    commands: Command[]
    delaySave?: number
    failSave?: boolean
    nextFailure?: Failure | 'throw'
    confirmSameDay?: boolean
    refuseExtra?: string
    completeWrite?: () => void
    holdWrite?: boolean
    expireOnSave?: boolean
    stage?: (s: CoreState) => void
    snapshot?: () => CoreState
    scripted?: CoreState[]
    alternatives?: string[]
    loadSteps?: number[]
  }
}
export async function fixture(): Promise<Core> {
  if (window.weeklySeed) {
    const port = await indexedDBPort()
    if (!(await port.load()).meta) await port.commit({
      changes: window.weeklySeed.rows, meta: {...window.weeklySeed.meta, revision: 1}, append: null,
    })
    return createCore({port, autoSync:false, transport:async()=>({status:503,data:null})})
  }
  const params = new URLSearchParams(location.search)
  const fake = await demo((params.get('scene') as Scenario) ?? 'home')
  const present = params.has('pictures') ? await pictures() : (s: CoreState) => s
  let state = present(fake.getState())
  const listeners = new Set<(s: CoreState) => void>()
  function publish(next: CoreState) {
    state = next
    listeners.forEach((fn) => fn(state))
  }
  window.stage = publish
  window.snapshot = () => structuredClone(state)
  window.commands = []
  return {
    subscribe(listener) {
      listeners.add(listener)
      listener(state)
      return () => listeners.delete(listener)
    },
    getState: () => state,
    async dispatch(c) {
      if (c.type === 'refresh' || (c.type === 'sync' && !window.nextFailure)) return { type: 'Ok' }
      if (c.type === 'start' && window.confirmSameDay && !c.confirmedSameDay)
        return { type: 'ConfirmSameDay' }
      if (c.type !== 'inspect') window.commands.push(c)
      if (window.holdWrite) {
        window.holdWrite = false
        await new Promise<void>((resolve) => { window.completeWrite = resolve })
      }
      if (c.type === 'skipExtra' && c.id === window.refuseExtra)
        return { type: 'Failed', cause: 'NEEDS_CONNECTION' }
      if (window.nextFailure) {
        const cause = window.nextFailure
        window.nextFailure = undefined
        if (cause === 'throw') throw new Error('Synthetic refusal')
        return { type: 'Failed', cause }
      }
      if (c.type === 'logSet' && window.expireOnSave) {
        publish({ ...state, active: { ...state.active!, expired: true, target: null } })
        return { type: 'Failed', cause: 'VISIT_EXPIRED' }
      }
      if (c.type === 'logSet' && window.failSave) throw new DOMException('', 'QuotaExceededError')
      if (c.type === 'substitutes' && window.alternatives)
        return { type: 'Substitutes', exercises: window.alternatives.map((id) => state.catalog[id].exercise) }
      if (c.type === 'loadStep' && window.loadSteps?.length)
        return { type: 'LoadStep', grams: window.loadSteps.shift()! }
      const scripted = window.scripted?.shift()
      if (scripted) {
        publish(scripted)
        if (
          c.type === 'restore' &&
          scripted.restoreNeedsExport &&
          scripted.restoreRevision !== c.exportedRevision
        )
          return { type: 'Failed', cause: 'EXPORT_OUTDATED' }
        if (c.type === 'finish') return { type: 'Finished', summary: scripted.summary }
        if ('at' in c) return { type: 'Saved', position: c.at }
        return { type: 'Ok' }
      }
      const before = fake.getState()
      const r = await fake.dispatch(c)
      let next = fake.getState()
      if (c.type === 'save') {
        const steps: Record<typeof c.step.type, OnboardingStep> = {
          Disclaimer: 'PROFILE',
          Profile: 'HEALTH',
          Health: 'EQUIPMENT',
          Gym: 'TRAINING_STYLE',
          TrainingStyle: 'COMPLETE',
        }
        next = {
          ...state,
          onboarding: { ...state.onboarding, currentStep: steps[c.step.type] },
        }
      } else if (next === before) return r
      publish(present(next))
      if (c.type === 'logSet' && window.delaySave)
        await new Promise((resolve) => setTimeout(resolve, window.delaySave))
      return r
    },
  }
}
