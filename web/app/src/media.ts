import type { CoreState } from './core/contract'

export function picturePath(state: CoreState, id: string, motion: boolean) {
  const item = state.catalog[id]
  if (!item && state.moves?.some((move) => move.id === id) && /^[\w-]+$/.test(id))
    return '/media/moves/' + id + '.webp'
  if (item?.media?.type !== 'Animated') return null
  const path = (motion ? item.media.path : item.media.posterPath)?.replace(/^\/?media\//, '')
  return path && /^[\w-]+(?:\.poster)?\.webp$/.test(path) ? '/media/' + path : null
}
