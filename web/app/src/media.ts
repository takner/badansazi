import type { CoreState } from './core/contract'

export function picturePath(state: CoreState, moveId: string, motion: boolean, picture?: string) {
  // Extra artwork can vary by step and need not be a separate catalog move.
  const id = picture ?? moveId
  if (!/^[\w-]+$/.test(id)) return null
  const item = state.catalog[id]
  if (!item && (picture != null || state.moves?.some((move) => move.id === id)))
    return '/media/moves/' + id + '.webp'
  if (item?.media?.type !== 'Animated') return null
  const path = (motion ? item.media.path : item.media.posterPath)?.replace(/^\/?media\//, '')
  return path && /^[\w-]+(?:\.poster)?\.webp$/.test(path) ? '/media/' + path : null
}
