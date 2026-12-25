import type { CoreState, Exercise } from '../src/core/contract'

// Optional screen fixture for design reviews. The fake supplies the groups,
// picks and numbers. Attach local catalog art to its sample IDs only.
export async function pictures() {
  const [{ exercises }, manifest]: [
    { exercises: Exercise[] },
    { exerciseId: string; file: string; posterFile?: string; releaseReady: boolean; sourceName: string }[],
  ] = await Promise.all([
    fetch('/catalog.json').then((r) => r.json()),
    fetch('/media/manifest.json').then((r) => r.json()),
  ])

  return (snapshot: CoreState): CoreState => {
    const state = structuredClone(snapshot)
    const { day, active } = state
    if (!day) return state
    for (const m of state.muscles) {
      const samples = exercises.filter((e) => e.muscle === m.muscle)
      m.exerciseIds.forEach((id, i) => {
        const e = samples[i]
        if (!e) return
        const item = state.catalog[id]
        const media = manifest.find((x) => x.exerciseId === e.id)
        item.exercise = { ...item.exercise, ...e, id }
        if (media)
          item.media = {
            type: 'Animated',
            path: 'media/' + media.file,
            posterPath: media.posterFile ? 'media/' + media.posterFile : '',
            releaseReady: media.releaseReady,
            sourceNote: media.sourceName,
          }
      })
    }
    day.daysSinceSession = 3
    day.lastSessionAt = new Date(Date.now() - 3 * 86400000).toISOString()
    for (const slot of day.preview.slots) slot.exercise = state.catalog[slot.exercise.id].exercise
    if (active?.position && active.target && !active.position.isWarmup && !active.target.clusterPattern) {
      active.preview = day.preview
      active.currentSlot = day.preview.slots[0]
      active.plannedWorkSets = 21
      active.doneWorkSets = 1
      active.position.setIndex = 1
      active.target.loadGrams = 7500
      active.target.reps = 10
      active.target.reason = { careful:null, code: 'PREVIOUS_SET_THIS_SESSION', args: [] }
    }
    return state
  }
}
