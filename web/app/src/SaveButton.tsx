import { useId, useRef, useState, useLayoutEffect, type ComponentProps } from 'react'
import type { Command, Failure } from './core/contract'
import { useApp, type Success } from './ui'
import { s } from './labels'
import { w } from './web'

export function Refusal({ message, pain }: { message: string; pain?: boolean }) {
  const note = useRef<HTMLElement>(null)
  useLayoutEffect(() => {
    if (message) note.current?.scrollIntoView({ block: 'nearest' })
  }, [message])
  return message ? (
    <small ref={note} role="alert" className="connection-note">
      {pain && message !== s.storage_fail_pain && message !== w.painUnconfirmed && message !== w.painRetry && (
        <b>درد ثبت نشد. </b>
      )}
      <span>{message}</span>
    </small>
  ) : null
}

// A form owns its error. Background sync cannot clear it or report success
// for the command the owner still needs to retry.
export function useCommand(pain = false) {
  const id = useId()
  const { send, busy, refusal, showRefusal } = useApp()
  const message = refusal?.id === id ? refusal.message : ''
  const report = (message: string) => showRefusal({ id, message })
  function submit(command: Command, refused?: (cause?: Failure) => void, confirm?: () => void) {
    showRefusal()
    return send(command, (reason, cause) => {
      report(reason)
      refused?.(cause)
    }, confirm)
  }
  return { submit, busy, report, note: <Refusal message={message} pain={pain} /> }
}

export function SaveButton({
  command,
  done,
  refused,
  children,
  disabled,
  ...props
}: Omit<ComponentProps<'button'>, 'onClick'> & {
  command: Command | (() => Command) | null
  done?: (result: Success) => void
  refused?: (cause?: Failure) => void
}) {
  const { state } = useApp()
  const pain = command && typeof command !== 'function' &&
    (command.type === 'reportPain' || (command.type === 'editSet' && command.rating === 'PAIN'))
  const { submit, busy, report, note } = useCommand(!!pain)
  const [waiting, setWaiting] = useState(false)
  async function save() {
    if (!command || busy || waiting) return
    const action = typeof command === 'function' ? command() : command
    const remote = state.sync.otherDeviceActive && ['editSet', 'deleteSet', 'finish', 'takeOver'].includes(action.type)
    const latePain = action.type === 'editSet' && action.rating === 'PAIN'
    if (!latePain && (action.type === 'restore' || remote) && !navigator.onLine) {
      report(w.connection)
      return
    }
    setWaiting(true)
    try {
      const result = await submit(action, refused)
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
      {!waiting && note}
    </>
  )
}
