import { useState, useSyncExternalStore } from 'react'
import { Icon, useApp } from './ui'

const reduced = matchMedia('(prefers-reduced-motion: reduce)')
function subscribe(fn: () => void) {
  reduced.addEventListener('change', fn)
  return () => reduced.removeEventListener('change', fn)
}
export function Picture({ id, motion = false }: { id: string; motion?: boolean }) {
  const { state } = useApp()
  const item = state.catalog[id]
  const media = item?.media
  const still = useSyncExternalStore(subscribe, () => reduced.matches)
  const [failed, setFailed] = useState<string>()
  const stillMove = !item && state.moves?.some((m) => m.id === id)
  const path = stillMove
    ? 'moves/' + id + '.webp'
    : media?.type === 'Animated'
      ? motion && !still
        ? media.path
        : media.posterPath
      : null
  const src = path?.replace(/^\/?media\//, '')
  return (
    <span className="picture">
      {src && failed !== src && /^(?:moves\/)?[\w-]+(?:\.poster)?\.webp$/.test(src) ? (
        <img
          src={'/media/' + src}
          alt={motion ? (item?.exercise.nameFa ?? '') : ''}
          onError={() => setFailed(src)}
        />
      ) : (
        <Icon name={stillMove ? 'Body' : 'Dumbbell'} />
      )}
    </span>
  )
}
