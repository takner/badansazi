import { useEffect, useState, useLayoutEffect, useRef } from 'react'
import type { Exercise, YoutubeLink } from './core/contract'
import { fa } from './input'
import { s } from './labels'
import { Icon, Sheet } from './ui'
import { w } from './web'

type Source = { nameFa: string; nameEn?: string; youtube?: YoutubeLink | null }

export function Video({ source }: { source: Source }) {
  const { youtube, nameFa } = source
  const verified = youtube?.type === 'Verified' && /^[\w-]{11}$/.test(youtube.videoId) ? youtube : null
  const search =
    youtube?.type === 'Search' && /^https:\/\/www\.youtube\.com\/results\?/.test(youtube.url)
      ? youtube.url
      : 'https://www.youtube.com/results?search_query=' +
        encodeURIComponent(source.nameEn ? source.nameEn + ' proper form' : 'آموزش ' + nameFa)
  const [playing, play] = useState(false)
  const [online, connect] = useState(navigator.onLine)
  const [loaded, ready] = useState(false)
  const [slow, wait] = useState(false)
  useEffect(() => {
    const update = () => {
      connect(navigator.onLine)
      if (!navigator.onLine) ready(false)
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
    const id = setTimeout(() => wait(true), 6500)
    return () => clearTimeout(id)
  }, [playing, online, loaded])
  function open() {
    if (!navigator.onLine) return
    if (verified) {
      ready(false)
      wait(false)
      play(true)
      return
    }
    window.open(search, '_blank', 'noopener,noreferrer')
  }
  const title = verified ? w.video : w.searchVideo
  return (
    <>
      <button className="soft video" disabled={!online} onClick={open}>
        <Icon name="Play" />
        <span>{title}</span>
        {!online ? (
          <small>با اینترنت باز می‌شود</small>
        ) : (
          !!verified?.seconds && <small>{fa(verified.seconds)} ثانیه</small>
        )}
      </button>
      {playing && verified && (
        <Sheet title={nameFa} close={() => play(false)} layer="player">
          <div className="media stack">
            {!online ? (
              <aside>
                {s.youtube_iframe_offline_title}
                <small>{s.youtube_iframe_offline_body}</small>
              </aside>
            ) : (
              <>
                <div className="video-frame">
                  {!loaded && <p role="status">{slow ? w.slow : s.youtube_iframe_loading}</p>}
                  <iframe
                    title={s.session_youtube_verified_label}
                    sandbox="allow-scripts allow-same-origin allow-presentation"
                    allow="autoplay; encrypted-media; fullscreen"
                    referrerPolicy="strict-origin-when-cross-origin"
                    src={
                      'https://www.youtube-nocookie.com/embed/' +
                      encodeURIComponent(verified.videoId) +
                      '?autoplay=1'
                    }
                    onLoad={() => ready(true)}
                  />
                </div>
                <a
                  href={'https://www.youtube.com/watch?v=' + encodeURIComponent(verified.videoId)}
                  target="_blank"
                  rel="noopener noreferrer"
                >
                  {s.youtube_open_external}
                </a>
                <a href={search} target="_blank" rel="noopener noreferrer">
                  {w.searchVideo}
                </a>
              </>
            )}
          </div>
        </Sheet>
      )}
    </>
  )
}

// Measure the translated text, actual dock and active font, including after rotation.
// Folded cues stay measurable without taking up space or entering the tab order.
export function VisitGuide({ exercise }: { exercise: Exercise }) {
  const guide = useRef<HTMLDivElement>(null)
  const [fits, setFits] = useState(false)
  const [expanded, expand] = useState(false)
  useLayoutEffect(() => {
    const box = guide.current!
    const main = box.closest('main')!
    const tips = box.querySelector<HTMLElement>('.visit-tips')!
    const fields = main.querySelector('.fields')!
    const measure = () => {
      const last = main.querySelector('.first-load') ?? fields
      const bottom = last.getBoundingClientRect().bottom + main.scrollTop
      const space = main.getBoundingClientRect().bottom - bottom
      setFits(space + box.offsetHeight >= box.querySelector('.video')!.clientHeight + tips.offsetHeight + 6)
      // Folding the cues can move a focused field again after the keyboard resize.
      // Observe the resulting layout too, so the field stays below the header.
      const focused = document.activeElement
      if (focused instanceof HTMLInputElement && fields.contains(focused)) {
        const target = fields.clientHeight <= main.clientHeight ? fields : focused
        target.scrollIntoView({ block: 'nearest' })
      }
    }
    const observer = new ResizeObserver(measure)
    for (const el of [main, ...main.children, tips]) observer.observe(el)
    measure()
    return () => observer.disconnect()
  }, [])
  return (
    <div ref={guide} className="visit-guide">
      <div className="row">
        <Video source={exercise} />
        {!fits && !!exercise.cuesFa.length && (
          <button className="tips-toggle" aria-expanded={expanded} onClick={() => expand(!expanded)}>
            نکته‌ها
          </button>
        )}
      </div>
      <div className="visit-tips" data-folded={(!fits && !expanded) || undefined}>
        {exercise.cuesFa.slice(0, 2).map((c) => (
          <small key={c}>{c}</small>
        ))}
      </div>
    </div>
  )
}
