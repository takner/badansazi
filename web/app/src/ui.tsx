import { useBack } from './back'
import { createContext, useContext, useEffect, useRef, type ReactNode } from 'react'
import type { Command, CoreState, Failure, OnboardingStep, Result, SessionSummary } from './core/contract'
import type { Prefs } from './browser'
import base from './generated/icons'
import { s } from './labels'
import { fa } from './input'
const icons = {
  ...base,
  Today:
    'M4 8h16M8 2v4m8-4v4M4 4h16a1 1 0 0 1 1 1v14a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V5a1 1 0 0 1 1-1M9 14l2 2 4-4',
  Body: 'M9.5 4.5a2.5 2.5 0 1 0 5 0 2.5 2.5 0 0 0-5 0M3 8l9 2 9-2m-12 1 1 6-3 7m8-13-1 6 3 7',
  Sliders: 'M3 7h3m6 0h9M3 17h9m6 0h3M6 7a3 3 0 1 0 6 0 3 3 0 1 0-6 0m6 10a3 3 0 1 0 6 0 3 3 0 1 0-6 0',
  Info: 'M22 12a10 10 0 1 1-20 0 10 10 0 1 1 20 0M12 11v5m0-9v.3',
  Check: 'M5 12l5 5L20 7',
  Close: 'M6 6l12 12M6 18 18 6',
  Next: 'M15 6l-6 6 6 6',
  Plus: 'M5 12h14M12 5v14',
  Bell: 'M5 10a7 7 0 0 1 14 0c0 5 2 5 2 7H3c0-2 2-2 2-7M10 20q2 3 4 0',
}
export type Page =
  | 'root'
  | 'muscles'
  | 'login'
  | 'settings'
  | 'freeDay'
  | 'backup'
  | 'health'
  | 'specialist'
  | 'questions'
  | 'equipment'
  | 'history'
  | 'active'
  | 'homeRound'
  | 'catalog'
  | { exercise: string; visit?: { id: number; slot: number; source: 'current' | 'next' } }
  | { summary: SessionSummary }
  | { edit: OnboardingStep }
export type Success = Extract<Result, {
  type: 'Ok' | 'Saved' | 'Started' | 'AlreadyActive' | 'Finished' | 'Valid' | 'Restored' | 'Substitutes' | 'LoadStep'
}>
export type UI = {
  state: CoreState
  busy: boolean
  refusal?: { id: string; message: string }
  showRefusal: (refusal?: { id: string; message: string }) => void
  send: (
    command: Command,
    refuse: (message: string, cause?: Failure) => void,
    confirmSameDay?: () => void,
  ) => Promise<Success | undefined>
  go: (p: Page) => void
  back: () => void
  home: () => void
  notify: (msg: string) => void
  prefs: Prefs
  change: (p: Partial<Prefs>) => void
  status: string
  left: number
  error: string
  signOut: (action: 'erase' | 'local' | 'logout', password: string) => Promise<void>
}
export const Context = createContext<UI>(null!)
export const useApp = () => useContext(Context)
export function Icon({ name }: { name: keyof typeof icons }) {
  return (
    <svg
      width="18"
      height="18"
      viewBox="0 0 24 24"
      fill={name === 'Play' ? 'currentColor' : 'none'}
      stroke="currentColor"
      strokeWidth="1.8"
      strokeLinecap="round"
      strokeLinejoin="round"
      aria-hidden="true"
    >
      <path d={icons[name]} />
    </svg>
  )
}
export function Header({ title, sub }: { title: string; sub?: string }) {
  const { back } = useApp()
  return (
    <header>
      <button className="bare return" aria-label={s.preview_back} onClick={back}>
        <Icon name="ArrowForwardRtl" />
      </button>
      <div>
        <h1>{title}</h1>
        {sub && <small>{sub}</small>}
      </div>
    </header>
  )
}
export function Dock({ children }: { children: ReactNode }) {
  return <footer>{children}</footer>
}
export function Sheet({
  children,
  title,
  close,
  layer = 'sheet',
}: {
  layer?: 'sheet' | 'player'
  children: ReactNode
  title: string
  close: () => void
}) {
  useBack(layer, true, close)
  const ref = useRef<HTMLDialogElement>(null)
  const drag = useRef<number | null>(null)
  function release(y?: number) {
    if (drag.current === null) return
    const dialog = ref.current!
    const distance = y === undefined ? 0 : y - drag.current
    drag.current = null
    if (distance > Math.min(112, dialog.offsetHeight / 3)) close()
    else dialog.style.translate = ''
  }
  const { error } = useApp()
  useEffect(() => {
    const dialog = ref.current!
    dialog.showModal()
    return () => dialog.close()
  }, [])
  return (
    <dialog ref={ref} aria-label={title} onCancel={close}>
      <header
        onPointerDown={(e) => {
          if (!e.isPrimary || (e.target as Element).closest('button')) return
          drag.current = e.clientY
          e.currentTarget.setPointerCapture(e.pointerId)
        }}
        onPointerMove={(e) => {
          if (e.isPrimary && drag.current !== null)
            ref.current!.style.translate = '0 ' + Math.max(0, e.clientY - drag.current) + 'px'
        }}
        onPointerUp={(e) => release(e.clientY)}
        onPointerCancel={() => release()}
      >
        <h2>{title}</h2>
        <button className="bare" aria-label={s.keypad_close} onClick={close}>
          <Icon name="Close" />
        </button>
      </header>
      {error && (
        <div className="danger" role="alert">
          {error}
        </div>
      )}
      {children}
    </dialog>
  )
}
export function Choices<T extends string>({
  items,
  value,
  pick,
  cols = 3,
}: {
  items: Record<T, string>
  value: T | null
  pick: (v: T) => void
  cols?: number
}) {
  return (
    <div className={'grid cols' + cols}>
      {(Object.keys(items) as T[]).map((key) => (
        <button key={key} aria-pressed={value === key} onClick={() => pick(key)}>
          {items[key]}
        </button>
      ))}
    </div>
  )
}
export function Toggle({
  title,
  desc,
  on,
  toggle,
}: {
  title: string
  desc?: string
  on: boolean
  toggle: () => void
}) {
  return (
    <button className="toggle" role="switch" aria-label={title} aria-checked={on} onClick={toggle}>
      <span>
        {title}
        {desc && <small>{desc}</small>}
      </span>
      <i aria-hidden="true" />
    </button>
  )
}
export function Numeric({
  title,
  value,
  set,
  decimal = false,
  locked = false,
  hint,
}: {
  title: string
  value: string
  set: (v: string) => void
  decimal?: boolean
  locked?: boolean
  hint?: string
}) {
  return (
    <input
      type="text"
      dir="ltr"
      inputMode={decimal ? 'decimal' : 'numeric'}
      aria-label={title}
      value={value}
      data-long={value.length > 4 || undefined}
      readOnly={locked}
      placeholder={hint}
      autoComplete="off"
      onFocus={(e) => e.target.select()}
      onChange={(e) => set(fa(e.target.value))}
      onKeyDown={(e) => {
        if (e.key === 'Enter') e.currentTarget.blur()
      }}
    />
  )
}
