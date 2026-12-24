import { useState, useSyncExternalStore } from 'react'
import { picturePath } from './media'
import { Icon, useApp } from './ui'

const reduced = matchMedia('(prefers-reduced-motion: reduce)')
function subscribe(fn: () => void) {
  reduced.addEventListener('change', fn)
  return () => reduced.removeEventListener('change', fn)
}
export function Picture({ id, motion = false }: { id: string; motion?: boolean }) {
  const { state } = useApp()
  const item = state.catalog[id]
  const still = useSyncExternalStore(subscribe, () => reduced.matches)
  const [failed, setFailed] = useState<string>()
  const src = picturePath(state, id, motion && !still)
  return (
    <span className="picture">
      {src && failed !== src ? (
        <img
          src={src}
          alt={motion ? (item?.exercise.nameFa ?? '') : ''}
          onError={() => setFailed(src)}
        />
      ) : (
        <Icon name={!item ? 'Body' : 'Dumbbell'} />
      )}
    </span>
  )
}
