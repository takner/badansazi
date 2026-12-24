import { useState, useEffect } from 'react'
import type { Exercise, SessionSummary } from './core/contract'
import { s, fmt, label, exerciseName, recordText, equipmentName, repsText, loadLabel, shown } from './labels'
import { date, fa } from './input'
import { Dock, Header, Icon, useApp } from './ui'
import { w } from './web'

export function Cues({ exercise }: { exercise: Exercise }) {
  return (
    <div>
      <b>{s.exercise_detail_cues_title}</b>
      {exercise.cuesFa.map((c) => (
        <p key={c}>• {c}</p>
      ))}
    </div>
  )
}
export function Media({ exercise: e, compact = false }: { exercise: Exercise; compact?: boolean }) {
  const { state, go } = useApp()
  const media = state.catalog[e.id]?.media
  const path = media?.type === 'Animated' ? media.path.split('/').pop() : null
  const [broken, setBroken] = useState(false)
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
  const image =
    path && !broken && /^[\w-]+\.webp$/.test(path) ? (
      <img src={'/media/' + path} alt={e.nameFa} onError={() => setBroken(true)} />
    ) : null
  return (
    <section className={compact && !playing ? 'compact row' : 'media'}>
      {compact ? (
        <button className="bare grow" onClick={() => go({ exercise: e.id })}>
          {image}
          {s.exercise_detail_cues_title}
        </button>
      ) : (
        <>
          {image}
          <Cues exercise={e} />
        </>
      )}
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
      <main>
        {Object.values(state.catalog).map(({ exercise: e }) => (
          <button key={e.id} onClick={() => go({ exercise: e.id })}>
            {e.nameFa}
          </button>
        ))}
      </main>
    </>
  )
}
export function Detail({ id }: { id: string }) {
  const { state } = useApp()
  const item = state.catalog[id]
  if (!item) return <Header title={s.exercise_detail_not_found} />
  const { exercise: e, media } = item
  const records = state.history
    .flatMap((x) => x.records)
    .filter((r) => r.exerciseId === id && !r.position.isWarmup && r.status !== 'SKIPPED')
  return (
    <>
      <Header
        title={e.nameFa}
        sub={fmt(s.exercise_detail_muscle_rep, label('muscle_' + e.primaryMuscle), e.repMin, e.repMax)}
      />
      <main>
        <Media exercise={e} />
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
            <div className="inset" key={r.id}>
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
export function History() {
  const { state, go } = useApp()
  return (
    <>
      <Header title={s.history_screen_title} />
      <main>
        {!state.history.length && (
          <section>
            <h2>{s.history_empty_title}</h2>
            {s.history_empty_body}
          </section>
        )}
        {state.history.map((x) => (
          <button className="history" key={x.id} onClick={() => go({ summary: x })}>
            <span className="row">
              <strong className="grow">{label('session_type_' + x.type)}</strong>
              <span className="badge">{label('history_status_' + x.status)}</span>
            </span>
            <small>
              {date(x.startedAt)} · {label('session_variant_' + x.variant)} ·{' '}
              {fmt(
                s.history_card_duration,
                Math.round((Date.parse(x.endedAt) - Date.parse(x.startedAt)) / 60000),
              )}
            </small>
            {fmt(s.history_card_stats, x.doneWorkSets, x.plannedWorkSets, x.workReps)}
            {!!x.painEvents.length && <small>{fmt(s.history_card_pain_badge, x.painEvents.length)}</small>}
          </button>
        ))}
      </main>
    </>
  )
}
export function Summary({ item: x, history }: { item: SessionSummary; history: boolean }) {
  const { state, go, back, home } = useApp()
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
      <header>
        <div className="grow">
          <h1>{s.summary_title}</h1>
          <small>
            {label('session_type_' + x.type)} · {label('session_variant_' + x.variant)}
          </small>
          <small>
            {date(x.startedAt)} · {fmt(s.history_card_duration,
              Math.round((Date.parse(x.endedAt) - Date.parse(x.startedAt)) / 60000))}
          </small>
        </div>
        <b className="inset">{label('summary_status_' + x.status)}</b>
      </header>
      <main>
        <section>
          <h3>{complete ? s.summary_completed_headline : s.summary_incomplete_headline}</h3>
          <p>{complete ? s.summary_completed_body : s.summary_incomplete_body}</p>
        </section>
        <div className="grid cols2">
          {metrics.map(([value, title], i) => (
            <section key={title} className={i === 3 && x.skippedPainSets ? 'danger' : ''}>
              <h1>{value}</h1>
              <small>{title}</small>
            </section>
          ))}
        </div>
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
              loadLabel(state, state.catalog[partial.exerciseId].exercise.loadType, partial.loadGrams, state.catalog[partial.exerciseId].exercise)}
          </aside>
        )}
        <section>
          <b>{s.summary_details_title}</b>
          {[...new Set(x.records.map((r) => r.exerciseId))].map((id) => (
            <div className="stack" key={id}>
              <button className="bare" onClick={() => go({ exercise: id })}>
                {exerciseName(state, id)}
              </button>
              {x.records
                .filter((r) => r.exerciseId === id)
                .map((r) => (
                  <div key={r.id} className="inset">
                    {recordText(r, state)}
                  </div>
                ))}
            </div>
          ))}
        </section>
      </main>
      <Dock>
        <button className="primary" onClick={history ? back : home}>
          {history ? s.summary_back_history : s.summary_back_home}
        </button>
      </Dock>
    </>
  )
}
