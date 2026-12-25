import { useLayoutEffect } from 'react'

// Keep a single disposable browser entry while there is an in-app back
// action. Never put screen contents, workout IDs or answers in history.
const actions = new Map<number, () => void>()
let retiring = false

function reconcile() {
  if (retiring) return
  if (actions.size && !history.state?.trainingBack) {
    history.pushState({ trainingBack: true }, '')
  } else if (!actions.size && history.state?.trainingBack) {
    retiring = true
    history.back()
  }
}

window.addEventListener('popstate', () => {
  if (retiring) retiring = false
  else if (!history.state?.trainingBack) actions.get(Math.max(...actions.keys()))?.()
  queueMicrotask(reconcile)
})

export function useBack(layer: 'page' | 'onboarding' | 'sheet' | 'player', enabled: boolean, action: () => void) {
  const priority = { page: 1, onboarding: 2, sheet: 3, player: 4 }[layer]
  useLayoutEffect(() => {
    if (enabled) actions.set(priority, action)
    queueMicrotask(reconcile)
    return () => {
      actions.delete(priority)
      queueMicrotask(reconcile)
    }
  }, [priority, enabled, action])
}
