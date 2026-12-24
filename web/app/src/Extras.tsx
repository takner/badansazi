import { useEffect, useState } from 'react'
import type { Extra, ExtraKind } from './core/contract'
import { clock, fa, kg } from './input'
import { Picture } from './Picture'
import { Dock, Header, Toggle, useApp } from './ui'

const titles = { BALANCE: 'تعادل', SPEED: 'سرعت', STRETCH: 'کشش' }

export function ExtraSettings() {
  const { state, send } = useApp()
  if (!state.extrasEnabled) return null
  return (
    <section>
      <h3>کنار تمرین اصلی</h3>
      {(Object.keys(titles) as ExtraKind[]).map((kind) => {
        const on = state.extrasEnabled[kind]
        return (
          <Toggle
            key={kind}
            title={titles[kind]}
            on={on}
            toggle={() => send({ type: 'setExtras', kind, on: !on })}
          />
        )
      })}
    </section>
  )
}

function useMove(item: Extra) {
  const { state } = useApp()
  const exercise = state.catalog[item.moveId]?.exercise
  return exercise?.nameFa ?? state.moves?.find((m) => m.id === item.moveId)?.nameFa ?? titles[item.kind]
}

function ExtraRow({ item }: { item: Extra }) {
  const name = useMove(item)
  return (
    <div className="row">
      <Picture id={item.moveId} />
      <span className="grow">{name}</span>
      <small>
        {item.state === 'DONE' ? 'انجام شد' : item.state === 'SKIPPED' ? 'رد شد' : titles[item.kind]}
      </small>
    </div>
  )
}

export function ExtraList({ items }: { items: Extra[] }) {
  if (!items?.length) return null
  return (
    <section className="extras">
      <h3>کنار تمرین اصلی</h3>
      {items.map((item) => (
        <ExtraRow item={item} key={item.id} />
      ))}
    </section>
  )
}

function Countdown({ seconds, stamp }: { seconds: number; stamp: string }) {
  const [end, setEnd] = useState(() => {
    const value = localStorage.getItem('extra-timer')
    return value?.startsWith(stamp + ':') ? Number(value.slice(stamp.length + 1)) : 0
  })
  const [now, setNow] = useState(Date.now)
  const remaining = Math.max(0, Math.ceil((end - now) / 1000))
  const running = remaining > 0
  useEffect(() => {
    if (!running) return
    const tick = () => setNow(Date.now())
    const timer = setInterval(tick, 250)
    document.addEventListener('visibilitychange', tick)
    return () => {
      clearInterval(timer)
      document.removeEventListener('visibilitychange', tick)
    }
  }, [running])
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

export function ExtraScreen({ item }: { item: Extra }) {
  const { state, send, busy } = useApp()
  const name = useMove(item)
  const [easy, setEasy] = useState(false)
  const stamp = state.active!.id + '-' + item.id
  async function complete(skip: boolean) {
    const result = await send(
      skip ? { type: 'skipExtra', id: item.id } : { type: 'finishExtra', id: item.id, easy },
    )
    if (result) localStorage.removeItem('extra-timer')
  }
  return (
    <>
      <Header title={titles[item.kind]} />
      <main className="drill">
        <section>
          <Picture id={item.moveId} motion />
          <h1>{name}</h1>
          <b>
            {fa(item.sets)} نوبت ·{' '}
            {item.seconds ? fa(item.seconds) + ' ثانیه' : fa(item.reps ?? 0) + ' تکرار'}
            {item.perSide && ' برای هر طرف'}
            {item.loadGrams != null && ' · ' + kg(item.loadGrams) + ' کیلو'}
          </b>
          {item.kind === 'BALANCE' && (
            <p>
              کنار یک تکیه‌گاه بایست.{' '}
              {['تکیه‌گاه را بگیر.', 'دست‌ها را آزاد بگذار.', 'آرام سرت را بچرخان.'][item.step - 1]}
            </p>
          )}
          {item.kind === 'STRETCH' && <p>فقط کمی کشش حس کن. اگر درد داشتی، ادامه نده.</p>}
          {item.kind === 'SPEED' && <p>با کنترل و سریع بالا ببر و آرام پایین بیاور.</p>}
          {item.seconds != null && <Countdown seconds={item.seconds} stamp={stamp} />}
        </section>
        {item.kind === 'BALANCE' && <Toggle title="آسان بود" on={easy} toggle={() => setEasy(!easy)} />}
      </main>
      <Dock>
        <button className="primary" disabled={busy} onClick={() => complete(false)}>
          انجام شد
        </button>
        <button disabled={busy} onClick={() => complete(true)}>
          امروز نه
        </button>
      </Dock>
    </>
  )
}
