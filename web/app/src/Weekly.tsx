import { useApp, Icon } from './ui'
import { SaveButton } from './SaveButton'
import { Picture } from './Picture'
import { date, fa } from './input'
import { loadLabel, shown } from './labels'
import type { LastWork, WeeklyProgram, ProgramCard } from './core/contract'
import './weekly.css'

const titles = ['فشار الف', 'کشش الف', 'پا الف', 'فشار ب', 'کشش ب', 'پا ب']
export const timedNames: Record<string, string> = {
  bike_intervals: 'دوچرخهٔ ثابت، تند و آرام',
  bike_easy: '۱۰ دقیقه رکاب زدن آرام',
}

export function BestSet({item}: {item?: LastWork | null}) {
  const {state} = useApp()
  if (!item) return null
  const lift = state.catalog[item.exerciseId]?.exercise
  if (!lift) return null
  if (item.reps === 0) return <small>دفعهٔ قبل · {shown(state,lift,item.grams)} کیلو</small>
  const gear = state.equipment.find(e=>e.type===lift.equipmentType && e.available)
  const unit = loadLabel(state, lift.loadType, item.grams, lift, gear?.barWeightGrams)
  return <small className="best-set">
    دفعهٔ قبل، بهترین ست: <b>{shown(state,lift,item.grams)} کیلو × {fa(item.reps)}</b>
    {unit && <span> · {unit}</span>}
  </small>
}

function Dose({item}: {item: ProgramCard}) {
  if (item.slowSeconds) return <small>{item.selected==='bike_easy' ? timedNames.bike_easy :
    fa(item.sets)+' دور · '+fa(item.seconds)+' ثانیه تند و '+fa(item.slowSeconds)+' ثانیه آرام'}</small>
  return <small>{fa(item.sets)} ست × {item.seconds ? fa(item.seconds)+' ثانیه' :
    fa(item.low)+' تا '+fa(item.high)+' تکرار'}{item.perSide && ' در هر سمت'}</small>
}

function Choices({item,day}: {item:ProgramCard; day?:number}) {
  const {state,go} = useApp()
  if (!item.choices.length) return <aside>{item.atLimit ? 'این جایگاه از سقف ست‌های هفته می‌گذرد.' : 'حرکت مجازی برای این جایگاه نمانده است.'}</aside>
  return <div className="program-options">
    {item.choices.map(id=>{
      const lift=state.catalog[id]?.exercise
      const name=lift?.nameFa ?? timedNames[id]
      const last=item.last?.exerciseId===id
      const label=<>
        {lift ? <Picture id={id}/> : <Icon name="Clock"/>}
        <span>{name}</span>
        {last && <small className="accent">دفعهٔ قبل · {date(item.last!.date)}</small>}
      </>
      if (!day) return <button key={id} className="soft" disabled={!lift}
        onClick={()=>go({exercise:id})}>{label}</button>
      const picked=item.selected===id
      return <div key={id} className="option">
        <SaveButton className="pick" data-exercise={id} aria-pressed={picked}
          command={{type:'programDay',day,key:item.key,exerciseId:id}}>
          <span className="tick">{picked && <Icon name="Check"/>}</span>
          {label}
        </SaveButton>
        {lift && <button className="bare program-info" aria-label={'راهنمای '+name}
          onClick={()=>go({exercise:id})}><Icon name="Info"/></button>}
      </div>
    })}
  </div>
}

export function ProgramPlaces({program}: {program:WeeklyProgram}) {
  const {state} = useApp()
  const {day, cards, additions} = program
  return <div className="weekly">
    <div className="program-days" aria-label="انتخاب روز برنامه">
      {titles.map((title,i)=><SaveButton key={title} aria-pressed={day===i+1}
        command={{type:'programDay',day:i+1}}>
        {fa(i+1)} · {title}
      </SaveButton>)}
    </div>
    {program.intro && <small>دو هفتهٔ اول، برای هر حرکت قدرتی حداکثر ۲ ست داری.</small>}
    {cards.filter(item=>Math.floor(item.key/10)===day).map(item=>
      <section className="group" key={item.key} data-place={item.key}>
        <div className="row">
          <div className="grow"><h2>{item.fa}</h2><small dir="ltr">{item.en}</small></div>
          {item.selected && <SaveButton className="bare" aria-label={'برداشتن '+item.fa}
            command={{type:'programDay',day,key:item.key,exerciseId:null}}><Icon name="Close"/></SaveButton>}
        </div>
        <Dose item={item}/>
        {item.recoveryDays>0 && <aside>تازه تمرینش داده‌ای. تا آمادگی معمول {fa(item.recoveryDays)} روز مانده است.</aside>}
        {!item.selected && !!item.choices.length && <small>برای برگرداندن، یک حرکت را انتخاب کن.</small>}
        <Choices item={item} day={day}/>
      </section>)}
    {additions.map((p,i)=><section className="row" key={p.exerciseIds[0]}>
      <Picture id={p.exerciseIds[0]}/>
      <b className="grow">{state.catalog[p.exerciseIds[0]]?.exercise.nameFa}</b>
      <SaveButton className="bare" aria-label="برداشتن حرکت اضافه" command={{
        type:'programDay',day,additions:additions.filter((_,j)=>i!==j)
      }}><Icon name="Close"/></SaveButton>
    </section>)}
  </div>
}

export function ProgramIndex() {
  const {state} = useApp()
  if (!state.program) return null
  const groups = new Map<string, ProgramCard[]>()
  for(const p of state.program.cards) {
    const key=p.en
    groups.set(key,[...(groups.get(key)??[]),p])
  }
  return <section className="weekly">
    <h2>عضلات برنامهٔ هفتگی</h2>
    {[...groups.entries()].map(([name,items])=><details key={name}>
      <summary><b>{items[0].fa}</b><small dir="ltr">{name}</small>
        <small>روزهای {items.map(x=>fa(Math.floor(x.key/10))).join(' و ')}</small></summary>
      {items.map(item=><div key={item.key}>
        <h3>روز {fa(Math.floor(item.key/10))}</h3>
        <Dose item={item}/>
        {item.last && <>
          <b>{state.catalog[item.last.exerciseId]?.exercise.nameFa ?? timedNames[item.last.exerciseId]} · {date(item.last.date)}</b>
          <BestSet item={item.last}/>
        </>}
        <Choices item={item}/>
      </div>)}
    </details>)}
  </section>
}
