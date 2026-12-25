import { SaveButton, useCommand } from './SaveButton'
import { useEffect, useLayoutEffect, useRef, useState } from 'react'
import type { ActiveSession, Extra, ExtraKind } from './core/contract'
import { Video } from './Video'
import { w } from './web'
import { alarm } from './browser'
import { clock, fa, kg } from './input'
import { Picture } from './Picture'
import { Dock, Header, Icon, Toggle, useApp } from './ui'

const titles = { BALANCE: 'تعادل', SPEED: 'سرعت', STRETCH: 'کشش', HOME: 'تمرین خانه', POSTURE: 'گردن و شانه' }

export function ExtraSettings() {
  const { state } = useApp()
  if (!state.extrasEnabled) return null
  return (
    <section>
      <h3>کنار تمرین اصلی</h3>
      {(Object.keys(state.extrasEnabled) as ExtraKind[]).map((kind) => {
        const on = state.extrasEnabled[kind]
        return (
          <SaveButton
            key={kind}
            className="toggle"
            role="switch"
            aria-label={titles[kind]}
            aria-checked={on}
            command={{ type: 'setExtras', kind, on: !on }}
          >
            <span>
              {titles[kind]}
              {kind === 'POSTURE' && <small>برای گردن و شانه‌ای که پای کامپیوتر جلو می‌آید</small>}
            </span>
            <i aria-hidden="true" />
          </SaveButton>
        )
      })}
    </section>
  )
}

function amount(item: Extra) {
  const reps = item.reps == null ? '' : fa(item.reps) + ' تکرار'
  const hold = item.seconds == null ? '' : (reps ? '، هر بار ' : '') + fa(item.seconds) + ' ثانیه'
  return reps + hold + (item.perSide ? ' برای هر طرف' : '')
}

function useMove(item: Extra) {
  const { state } = useApp()
  const exercise = state.catalog[item.moveId]?.exercise
  return exercise?.nameFa ?? state.moves?.find((m) => m.id === item.moveId)?.nameFa ?? titles[item.kind]
}

function PictureHint({ item }: { item: Extra }) {
  return item.pictureEasier ? <small>تصویر، حالت ساده‌تر است؛ متن را دنبال کن.</small> : null
}

function ExtraRow({ item, count }: { item: Extra; count: number }) {
  const name = useMove(item)
  return (
    <>
      <div className="row">
        <Picture id={item.moveId} picture={item.picture} />
        <span className="grow">{name}</span>
        <small>{count > 1 ? fa(count) + ' بار' : count ? 'انجام شد' : titles[item.kind]}</small>
      </div>
      <PictureHint item={item} />
    </>
  )
}

export function ExtraList({ items, planned = false }: { items: Extra[]; planned?: boolean }) {
  const groups = new Map<string, { item: Extra; count: number }>()
  for (const item of items ?? []) {
    if (!planned && item.state !== 'DONE') continue
    const key = planned ? item.id : item.moveId
    const count = planned ? 0 : (groups.get(key)?.count ?? 0) + 1
    groups.set(key, { item, count })
  }
  if (!groups.size) return null
  const rows = Array.from(groups, ([key, group]) => <ExtraRow key={key} {...group} />)
  if (planned)
    return (
      <details className="extras card">
        <summary>کنار تمرین اصلی</summary>
        {rows}
      </details>
    )
  return (
    <section className="extras">
      {items[0].kind !== 'HOME' && <h3>کنار تمرین اصلی</h3>}
      {rows}
    </section>
  )
}

function Countdown({ seconds, stamp }: { seconds: number; stamp: string }) {
  const { prefs } = useApp()
  const [end, setEnd] = useState(() => {
    const value = localStorage.getItem('extra-timer')
    return value?.startsWith(stamp + ':') ? Number(value.slice(stamp.length + 1)) : 0
  })
  const [now, setNow] = useState(Date.now)
  const remaining = Math.max(0, Math.ceil((end - now) / 1000))
  const running = remaining > 0
  useEffect(() => {
    if (!running) return
    const tick = () => {
      const time = Date.now()
      if (time >= end && localStorage.getItem('extra-timer') === stamp + ':' + end) {
        localStorage.removeItem('extra-timer')
        alarm(prefs)
      }
      setNow(time)
    }
    const timer = setInterval(tick, 250)
    document.addEventListener('visibilitychange', tick)
    return () => {
      clearInterval(timer)
      document.removeEventListener('visibilitychange', tick)
    }
  }, [running, end, stamp, prefs])
  function start() {
    const time = Date.now()
    const until = time + seconds * 1000
    setNow(time)
    setEnd(until)
    localStorage.setItem('extra-timer', stamp + ':' + until)
  }
  return (
    <div className="row">
      <strong className="grow" role="timer" dir="ltr">
        {clock(end ? remaining : seconds)}
      </strong>
      <button disabled={running} className="soft" onClick={start}>
        {end ? 'از اول' : 'شروع زمان'}
      </button>
    </div>
  )
}

export function HomeCard() {
  const {
    state: { home },
    go,
  } = useApp()
  const next = home?.moves.find((m) => m.kind === 'HOME' && m.state === 'OPEN')
  if (!home || !next) return null
  return (
    <button className="home-round row" onClick={() => go('homeRound')}>
      <Picture id={next.moveId} picture={next.picture} />
      <span className="grow">
        تمرین خانه، {fa(home.minutes)} دقیقه
        <small>روی زیرانداز در خانه</small>
      </span>
      <Icon name="Next" />
    </button>
  )
}

export function HomeRoundScreen() {
  const { state, back } = useApp()
  const moves = state.home?.moves ?? []
  const index = moves.findIndex((m) => m.kind === 'HOME' && m.state === 'OPEN')
  const next = moves[index]
  if (!next)
    return (
      <>
        <Header title={titles.HOME} />
        <main className="empty">
          <Icon name="Check" />
          <h2>تمرین خانه تمام شد</h2>
          <button className="soft" onClick={back}>
            {w.backToday}
          </button>
        </main>
      </>
    )
  return <ExtraScreen item={next} key={next.id} sub={'حرکت ' + fa(index + 1) + ' از ' + fa(moves.length)} />
}

export function Posture({ item }: { item: NonNullable<ActiveSession['restMove']> }) {
  const { busy, state } = useApp()
  const move = state.moves?.find((m) => m.id === item.moveId)
  const name = useMove(item)
  const strip = useRef<HTMLDivElement>(null)
  const height = useRef(0)
  // Keep the rest controls stationary when the illustrated offer expires.
  // Measure the actual wrapped Persian text, including font scaling.
  useLayoutEffect(() => {
    const el = strip.current!
    if (item.confirmOnly) {
      el.style.minHeight = height.current + 'px'
      return
    }
    el.style.minHeight = ''
    const measure = () => {
      height.current = el.getBoundingClientRect().height
    }
    measure()
    const observer = new ResizeObserver(measure)
    observer.observe(el)
    return () => observer.disconnect()
  }, [item.confirmOnly])
  return (
    <div ref={strip} className="posture">
      <div className="row">
        {!item.confirmOnly && <Picture id={item.moveId} picture={item.picture} />}
        <span className="grow">
          {name}
          <small>{item.confirmOnly ? 'انجامش دادی؟' : amount(item)}</small>
        </span>
        <SaveButton
          className="soft"
          disabled={busy}
          command={{ type: 'finishExtra', id: item.id, easy: false }}
        >
          انجام شد
        </SaveButton>
        <SaveButton
          className="bare"
          aria-label="امروز نه"
          disabled={busy}
          command={{ type: 'skipExtra', id: item.id }}
        >
          <Icon name="Close" />
        </SaveButton>
      </div>
      {!item.confirmOnly && <Video source={move ?? { nameFa: name }} />}
    </div>
  )
}

type ExtraProps = { item: Extra; sub?: string; duringRest?: boolean }

// A block skip can commit the first move and refuse the next one. Keep
// the refusal with the block while resetting the timer and ease per move.
export function ExtraScreen(props: ExtraProps) {
  const command = useCommand()
  return <MoveScreen key={props.item.id} {...props} {...command} />
}

function MoveScreen({
  item,
  sub,
  duringRest = false,
  submit,
  busy,
  note,
}: ExtraProps & ReturnType<typeof useCommand>) {
  const { state } = useApp()
  const name = useMove(item)
  const [easy, setEasy] = useState(false)
  const atHome = item.kind === 'HOME'
  const move = state.moves?.find((m) => m.id === item.moveId)
  const stamp = (atHome ? 'home' : state.active!.id) + '-' + item.id
  async function complete(skip: boolean) {
    const block =
      skip && !atHome
        ? state.active!.extras.filter((x) => x.kind === item.kind && x.state === 'OPEN')
        : [item]
    for (const { id } of block) {
      const result = await submit(skip ? { type: 'skipExtra', id } : { type: 'finishExtra', id, easy })
      if (!result) break
      localStorage.removeItem('extra-timer')
    }
  }
  const actions = (
    <>
      <button className="primary" disabled={busy} onClick={() => complete(false)}>
        انجام شد
      </button>
      <button disabled={busy} onClick={() => complete(true)}>
        امروز نه
      </button>
      {note}
    </>
  )
  return (
    <>
      <Header title={titles[item.kind]} sub={sub} />
      <main className="drill">
        <section>
          <Picture id={item.moveId} picture={item.picture} motion />
          <PictureHint item={item} />
          <Video source={move ?? state.catalog[item.moveId]?.exercise ?? { nameFa: name }} />
          <h1>{name}</h1>
          <b>
            {item.sets > 1 && fa(item.sets) + ' نوبت · '}
            {amount(item)}
            {item.loadGrams != null && ' · ' + kg(item.loadGrams) + ' کیلو'}
          </b>
          {atHome && item.step === 1 && item.moveId === 'plank' && <p>زانوها را روی زیرانداز بگذار.</p>}
          {atHome && item.step === 1 && item.moveId === 'side_plank' && (
            <p>زانوی پایینی روی زیرانداز باشد.</p>
          )}
          {atHome && !move?.cuesFa?.length && <p>نفس را حبس نکن. اگر درد داشتی، ادامه نده.</p>}
          {move?.cuesFa?.map((c) => (
            <small key={c}>{c}</small>
          ))}
          {item.kind === 'BALANCE' && (
            <p>
              کنار یک تکیه‌گاه بایست.{' '}
              {['تکیه‌گاه را بگیر.', 'دست‌ها را آزاد بگذار.', 'آرام سرت را بچرخان.'][item.step - 1]}
            </p>
          )}
          {item.kind === 'STRETCH' && !move?.cuesFa?.length && (
            <p>فقط کمی کشش حس کن. اگر درد داشتی، ادامه نده.</p>
          )}
          {item.kind === 'SPEED' && <p>حرکت را سریع و با کنترل انجام بده و آرام برگرد.</p>}
          {item.seconds != null && item.seconds >= 10 && <Countdown seconds={item.seconds} stamp={stamp} />}
          {item.restSeconds != null && (
            <>
              <small>بین نوبت‌ها {fa(item.restSeconds)} ثانیه استراحت کن.</small>
              <Countdown seconds={item.restSeconds} stamp={stamp + '-rest'} />
            </>
          )}
        </section>
        {(atHome || item.kind === 'BALANCE') && (
          <Toggle title="راحت بود" on={easy} toggle={() => setEasy(!easy)} />
        )}
        {duringRest && <div className="stack">{actions}</div>}
      </main>
      {!duringRest && <Dock>{actions}</Dock>}
    </>
  )
}
