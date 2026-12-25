import { useRef, useState, useLayoutEffect, type ComponentProps } from 'react'
import type { Command, Failure } from './core/contract'
import { useApp, type Success } from './ui'
import { w } from './web'

export function Refusal({ message }: { message: string }) {
  const note = useRef<HTMLElement>(null)
  useLayoutEffect(() => {
    if (message) note.current?.scrollIntoView({ block: 'nearest' })
  }, [message])
  return message ? (
    <small ref={note} role="alert" className="connection-note">
      {message}
    </small>
  ) : null
}

// A form owns its error. Background sync cannot clear it or report success
// for the command the owner still needs to retry.
export function useCommand() {
  const { send, busy } = useApp()
  const [message, report] = useState('')
  function submit(command: Command, refused?: (cause?: Failure) => void, confirm?: () => void) {
    report('')
    return send(command, (reason, cause) => {
      report(reason)
      refused?.(cause)
    }, confirm)
  }
  return { submit, busy, report, note: <Refusal message={message} /> }
}

export function SaveButton({
  command,
  closed,
  done,
  refused,
  children,
  disabled,
  ...props
}: Omit<ComponentProps<'button'>, 'onClick'> & {
  command: Command | null
  closed?: boolean
  done?: (result: Success) => void
  refused?: (cause?: Failure) => void
}) {
  const { state } = useApp()
  const { submit, busy, report, note } = useCommand()
  const [waiting, setWaiting] = useState(false)
  async function save() {
    if (!command || busy || waiting) return
    if ((command.type === 'restore' || closed || state.sync.otherDeviceActive) && !navigator.onLine) {
      report(w.connection)
      return
    }
    setWaiting(true)
    try {
      const result = await submit(command, refused)
      if (result) done?.(result)
    } finally {
      setWaiting(false)
    }
  }
  return (
    <>
      <button {...props} disabled={disabled || !command || busy || waiting} aria-busy={waiting} onClick={save}>
        {waiting ? 'در حال انجام…' : children}
      </button>
      {note}
    </>
  )
}
