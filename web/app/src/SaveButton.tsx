import { useRef, useState, useLayoutEffect } from 'react'
import type { Command, Result } from './core/contract'
import { useApp } from './ui'
import { w } from './web'

type Write = Extract<Command, { type: 'restore' | 'editSet' | 'deleteSet' }> | { type: 'finish' | 'takeOver' }

// Keep the failure next to the exact action, even inside a modal. A retry is
// always explicit, with the current field values and the latest revision.
export function SaveButton({
  command,
  closed,
  done,
  children,
  className,
  disabled,
}: {
  command: Write | null
  closed?: boolean
  done?: (result: Result) => void
  children: string
  className?: string
  disabled?: boolean
}) {
  const { send, busy, state } = useApp()
  const [waiting, setWaiting] = useState(false)
  const [retry, setRetry] = useState(false)
  const note = useRef<HTMLElement>(null)
  useLayoutEffect(() => {
    if (retry) note.current?.scrollIntoView({ block: 'nearest' })
  }, [retry])
  async function submit() {
    if (!command || busy || waiting) return
    if ((command.type === 'restore' || closed || state.sync.otherDeviceActive) && !navigator.onLine) {
      setRetry(true)
      return
    }
    setWaiting(true)
    setRetry(false)
    try {
      const result = await send(command)
      if (result?.type === 'Failed' && result.cause === 'NEEDS_CONNECTION') setRetry(true)
      else if (result) done?.(result)
    } finally {
      setWaiting(false)
    }
  }
  return (
    <>
      <button
        className={className}
        disabled={disabled || !command || busy || waiting}
        aria-busy={waiting}
        onClick={submit}
      >
        {waiting ? 'در حال انجام…' : children}
      </button>
      {retry && (
        <small ref={note} role="status" className="connection-note">
          {w.connection}
        </small>
      )}
    </>
  )
}
