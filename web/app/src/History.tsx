import { available, upcoming } from './availability'
import { ExtraList } from './Extras'
import { useState, useEffect } from 'react'
import { Figure, names } from './Muscles'
import type { BodyMuscle, Exercise, SessionSummary } from './core/contract'
import { s, fmt, label, exerciseName, recordText, equipmentName, repsText, loadLabel, shown } from './labels'
import { date, fa, minutes } from './input'
import { Dock, Header, Icon, useApp, type Page } from './ui'
import { w } from './web'
import { Pain } from './Pain'
import { Picture } from './Picture'

export function Cues({ exercise }: { exercise: Exercise }) {
  return (
    <div className="cues">
      <b>{s.exercise_detail_cues_title}</b>
      {exercise.cuesFa.map((c) => (
        <p key={c}>{c}</p>
      ))}
    </div>
  )
}
function Media({ exercise: e }: { exercise: Exercise }) {
  const [playing, setPlaying] = useState(false),
    [loaded, setLoaded] = useState(false),
    [slow, setSlow] = useState(false)
  const [online, setOnline] = useState(navigator.onLine)
  const video = e.youtube.type === 'Verified' ? e.youtube.videoId : null
  const external =
    e.youtube.type === 'Search'
      ? e.youtube.url
      : 'https://www.youtube.com/watch?v=' + encodeURIComponent(e.youtube.videoId)
  useEffect(() => {
    const update = () => {
      setOnline(navigator.onLine)
      setLoaded(false)
    }
    window.addEventListener('online', update)
    window.addEventListener('offline', update)
    return () => {
      window.removeEventListener('online', update)
      window.removeEventListener('offline', update)
    }
  }, [])
  useEffect(() => {
    if (!playing || !online || loaded) return
    const id = setTimeout(() => setSlow(true), 6500)
    return () => clearTimeout(id)
  }, [playing, online, loaded])
  function open() {
    if (!video && online) {
      if (/^https:\/\/www\.youtube\.com\/results\?/.test(external))
        window.open(external, '_blank', 'noopener,noreferrer')
      return
    }
    setPlaying(true)
  }
  return (
    <section className="media">
      <Picture id={e.id} motion alt={e.nameFa} />
      <Cues exercise={e} />
      {!playing ? (
        <button className="soft chip" onClick={open}>
          <Icon name="Play" />
          {video ? s.session_youtube_btn : s.youtube_search_short}
        </button>
      ) : (
        <>
          {!online ? (
            <aside>
              {s.youtube_iframe_offline_title}
              <small>{s.youtube_iframe_offline_body}</small>
            </aside>
          ) : (
            video && (
              <>
                {!loaded && <p role="status">{slow ? w.slow : s.youtube_iframe_loading}</p>}
                <iframe
                  title={s.session_youtube_verified_label}
                  sandbox="allow-scripts allow-same-origin allow-presentation"
                  allow="autoplay; encrypted-media; fullscreen"
                  referrerPolicy="strict-origin-when-cross-origin"
                  src={'https://www.youtube-nocookie.com/embed/' + encodeURIComponent(video) + '?autoplay=1'}
                  onLoad={() => setLoaded(true)}
                />
              </>
            )
          )}
          {/^https:\/\/www\.youtube\.com\//.test(external) && (
            <a href={external} target="_blank" rel="noopener noreferrer">
              {s.youtube_open_external}
            </a>
          )}
          <button
            onClick={() => {
              setPlaying(false)
              setLoaded(false)
              setSlow(false)
            }}
          >
            {s.keypad_close}
          </button>
        </>
      )}
    </section>
  )
}
export function Catalog() {
  const { state, go } = useApp()
  return (
    <>
      <Header title={w.catalog} />
      <main className="catalog">
        {Object.values(state.catalog)
          .filter(({ exercise }) => available(state, exercise.id))
          .map(({ exercise: e }) => (
            <button key={e.id} onClick={() => go({ exercise: e.id })}>
              <Picture id={e.id} />
              <span className="grow">
                {e.nameFa}
                <small>{names[e.muscle]}</small>
              </span>
              <Icon name="Next" />
            </button>
          ))}
      </main>
    </>
  )
}
export function Detail({ id, visit }: { id: string; visit?: Extract<Page, { exercise: string }>['visit'] }) {
  const { state } = useApp()
  const item = state.catalog[id]
  if (!item) return <Header title={s.exercise_detail_not_found} />
  const a = state.active
  const next = a && upcoming(a)
  const current = a?.target && a.currentSlot
  const permitted = !visit
    ? available(state, id) && item.exercise
    : state.gate.type === 'Open' &&
      !state.sync.otherDeviceActive &&
      a?.id === visit.id &&
      (visit.source === 'next'
        ? next && next !== 'blocked' && next.slotOrder === visit.slot && next.exercise
        : current && current.order === visit.slot && current.exercise.id === id && item.exercise)
  if (!permitted || permitted.id !== id || permitted.careful)
    return (
      <>
        <Header title="راهنمای حرکت" />
        <main className="empty">
          <p>{visit?.source === 'next' ? w.nextBlocked : s.log_fail_exercise_unavailable}</p>
        </main>
      </>
    )
  const muscle = visit?.source === 'next' && next && next !== 'blocked' ? next.muscle : permitted.muscle
  const e = permitted
  const { media } = item
  const records = state.history
    .flatMap((x) => x.records)
    .filter((r) => r.exerciseId === id && !r.position.isWarmup && r.status !== 'SKIPPED')
  return (
    <>
      <Header title={e.nameFa} sub={fmt(s.exercise_detail_muscle_rep, names[muscle], e.repMin, e.repMax)} />
      <main className="detail">
        <Media exercise={e} />
        {!!e.helpers?.length && (
          <section>
            <h3>عضله‌های همراه</h3>
            {e.helpers.map((m) => names[m]).join('، ')}
          </section>
        )}
        {media.type === 'Animated' && (
          <details>
            <summary>
              {media.releaseReady
                ? s.exercise_detail_media_source_ready
                : s.exercise_detail_media_source_draft}
            </summary>
            {media.sourceNote}
          </details>
        )}
        {!!e.tags.length && (
          <section>
            <h3>{s.exercise_detail_tags_title}</h3>
            {e.tags.map((k) => (
              <p key={k}>{label('biotag_' + k)}</p>
            ))}
          </section>
        )}
        <section>
          <h3>{s.exercise_detail_history_title}</h3>
          {!records.length && <p>{s.exercise_detail_history_empty}</p>}
          {records.map((r) => (
            <div className="record" key={r.id}>
              {recordText(r, state)}
              <small>
                {date(r.loggedAt)} · {equipmentName(state, r.equipmentId)}
              </small>
            </div>
          ))}
        </section>
      </main>
    </>
  )
}

function TrainingMap({ item }: { item: SessionSummary }) {
  const { state } = useApp()
  const trained = new Set<BodyMuscle>()
  for (const r of item.records) {
    const e = state.catalog[r.exerciseId]?.exercise
    if (!e || r.position.isWarmup || r.status !== 'DONE') continue
    trained.add(e.muscle)
    for (const m of e.helpers ?? []) trained.add(m)
  }
  return (
    <span className="training-map">
      <Figure view="trained" trained={trained} />
      <span className="sr">{[...trained].map((m) => names[m]).join('، ')}</span>
    </span>
  )
}
const duration = (x: SessionSummary) => fmt(s.history_card_duration, minutes(x.startedAt, x.endedAt))
export function History() {
  const { state, go } = useApp()
  const days = new Intl.DateTimeFormat('sv-SE')
  const entries = [
    ...state.history,
    ...(state.homeHistory ?? []).filter((x) => x.moves.some((m) => m.state === 'DONE')),
  ]
  const day = (entry: (typeof entries)[number]) =>
    'date' in entry ? entry.date : days.format(new Date(entry.startedAt))
  entries.sort((a, b) => day(b).localeCompare(day(a)))
  return (
    <>
      <Header title={s.history_screen_title} />
      <main className="journal">
        {!entries.length && (
          <section className="empty">
            <Icon name="History" />
            <h2>{s.history_empty_title}</h2>
            <p>{s.history_empty_body}</p>
            <button className="soft" onClick={() => go('root')}>
              تمرین امروز
            </button>
          </section>
        )}
        {entries.map((x) =>
          'moves' in x ? (
            <details key={x.date}>
              <summary>تمرین خانه · {date(x.date)}</summary>
              <ExtraList items={x.moves} />
            </details>
          ) : (
            <button className="history" key={x.id} onClick={() => go({ summary: x })}>
              <TrainingMap item={x} />
              <span className="grow">
                <strong>{date(x.startedAt)}</strong>
                <small>
                  {label('session_type_' + x.type)}
                  {x.variant === 'SHORT' && ' · کوتاه'}
                </small>
                <span>{fmt(s.history_card_stats, x.doneWorkSets, x.plannedWorkSets, x.workReps)}</span>
                <small>
                  {duration(x)} · {label('history_status_' + x.status)}
                </small>
                {!!x.painEvents.length && (
                  <small className="pain">{fmt(s.history_card_pain_badge, x.painEvents.length)}</small>
                )}
              </span>
              <Icon name="Next" />
            </button>
          ),
        )}
      </main>
    </>
  )
}
export function Summary({ item, history }: { item: SessionSummary; history: boolean }) {
  const { state, go, back, home } = useApp()
  const [painId, setPainId] = useState<number>()
  // The navigation entry is a snapshot. Read back corrections, including synced ones.
  const x = state.history.find((visit) => visit.id === item.id) ?? item
  const painRecord = x.records.find((r) => r.id === painId && !r.correctedRating)
  const complete = x.status === 'COMPLETED',
    partial = x.unfinishedCluster
  const metrics = [
    [fmt(s.summary_work_sets_value, x.doneWorkSets, x.plannedWorkSets), s.summary_work_sets_label],
    [fa(x.workReps), s.summary_work_reps_label],
    [
      fa(x.records.filter((r) => r.position.isWarmup && r.status === 'DONE').length),
      s.summary_warmup_sets_label,
    ],
    [fa(x.skippedPainSets), s.summary_pain_sets_label],
  ]
  return (
    <>
      <Header title={s.summary_title} sub={date(x.startedAt) + ' · ' + duration(x)} />
      <main className="summary">
        <section>
          <div className="row">
            <div className="grow">
              <small>
                {label('session_type_' + x.type)}
                {x.variant === 'SHORT' && ' · کوتاه'}
              </small>
              <h2>{label('summary_status_' + x.status)}</h2>
              <p>{complete ? 'خسته نباشی!' : 'ست‌هایی که انجام دادی ذخیره شدند.'}</p>
            </div>
            <TrainingMap item={x} />
          </div>
          <div className="grid cols2 metrics">
            {metrics.map(([value, title], i) => (
              <div key={title} className={i === 3 && x.skippedPainSets ? 'pain' : ''}>
                <strong>{value}</strong>
                <small>{title}</small>
              </div>
            ))}
          </div>
        </section>
        <ExtraList items={x.extras} />
        {!!x.painEvents.length && (
          <section className="danger">
            <h3>{s.summary_pain_section_title}</h3>
            {x.painEvents.map((event, i) => (
              <p key={i}>
                {fmt(
                  event.noteFa ? s.summary_pain_item_note : s.summary_pain_item,
                  exerciseName(state, event.exerciseId),
                  label('area_' + event.area),
                  event.noteFa ?? '',
                )}
              </p>
            ))}
            {s.summary_pain_footer}
          </section>
        )}
        {partial && (
          <aside>
            {s.summary_partial_cluster_title}
            <p>
              {fmt(
                s.summary_partial_cluster_body,
                exerciseName(state, partial.exerciseId),
                shown(state, state.catalog[partial.exerciseId]?.exercise, partial.loadGrams),
                repsText(partial.reps),
              )}
            </p>
            {state.catalog[partial.exerciseId] &&
              loadLabel(
                state,
                state.catalog[partial.exerciseId].exercise.loadType,
                partial.loadGrams,
                state.catalog[partial.exerciseId].exercise,
              )}
          </aside>
        )}
        <section className="records">
          <h2>{s.summary_details_title}</h2>
          {[...new Set(x.records.map((r) => r.exerciseId))].map((id) => (
            <div className="stack" key={id}>
              {available(state, id) ? (
                <button className="bare" onClick={() => go({ exercise: id })}>
                  <Picture id={id} />
                  <span className="grow">{exerciseName(state, id)}</span>
                  <Icon name="Next" />
                </button>
              ) : (
                <b>{exerciseName(state, id)}</b>
              )}
              {x.records
                .filter((r) => r.exerciseId === id)
                .map((r) => (
                  <div key={r.id} className="record row">
                    <span className="grow">{recordText(r, state)}</span>
                    {r.status === 'DONE' && !r.position.isWarmup && !r.correctedRating && (
                      <button className="subtle pain late-pain" onClick={() => setPainId(r.id)}>
                        {s.pain_button}
                      </button>
                    )}
                  </div>
                ))}
            </div>
          ))}
        </section>
      </main>
      {painRecord && <Pain record={painRecord} close={() => setPainId(undefined)} />}
      <Dock>
        <button className="primary" onClick={history ? back : home}>
          {history ? s.summary_back_history : w.backToday}
        </button>
      </Dock>
    </>
  )
}
