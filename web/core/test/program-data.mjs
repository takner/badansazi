import {test} from 'node:test'
import assert from 'node:assert/strict'
import {readFileSync} from 'node:fs'
import {createHash} from 'node:crypto'

const data = name => JSON.parse(readFileSync(new URL(name,import.meta.url)))
const places = data('../../program/places.json')
const added = data('../../program/lifts.json')
const catalog = data('../../../core/data/src/main/assets/catalog.json').exercises
const byId = new Map([...catalog,...added].map(e=>[e.id,e]))

test('all 216 program names have a movement or an explicit exclusion',()=>{
  assert.equal(places.length,36)
  assert.equal(byId.size,catalog.length+added.length)
  for (const [i,row] of places.entries()) {
    assert.deepEqual([row.day,row.place],[1+Math.floor(i/6),1+i%6])
    assert.equal(row.ids.length,6)
    assert.ok(row.fa && row.en && row.sets>0)
    assert.ok(row.seconds>0 || row.low>=8 && row.high>=row.low)
    let usable=0
    const other=row.other??[]
    for (const id of [...row.ids,...row.fill,...other]) {
      if (/^!(gear|machine|back|bar|knee|protocol)$/.test(id)) continue
      if (['bike_intervals','bike_easy'].includes(id)) {
        assert.equal(i,30)
      } else {
        const lift=byId.get(id)
        assert.ok(lift,id)
        if (lift.careful) {
          assert.ok(!other.includes(id),id)
          continue
        }
        if(other.includes(id)){
          const parts={
            TRICEPS_LONG:['TRICEPS_LATERAL','TRICEPS_MEDIAL'],
            MID_BACK:['LATS_LOWER','LOWER_TRAPS'],LOWER_TRAPS:['MID_BACK'],
            UPPER_CHEST:['CHEST_MID','CHEST_LOWER'],BICEPS_SHORT:['BICEPS'],BICEPS:['BICEPS_SHORT'],
            GLUTES:['GLUTES'],HAM_HIP:['HAM_KNEE'],HAM_KNEE:['HAM_HIP'],
            QUADS:['VASTUS_MEDIALIS','RECTUS_FEMORIS'],VASTUS_MEDIALIS:['QUADS'],
            SOLEUS:['GASTROCNEMIUS'],GASTROCNEMIUS:['SOLEUS'],UPPER_ABS:['LOWER_ABS'],
            FOREARM_EXTENSORS:['FOREARM_FLEXORS','BRACHIORADIALIS'],
          }
          assert.ok(lift.parts.some(p=>parts[row.parts[0]]?.includes(p)),id)
        }else assert.ok(lift.parts.some(p=>row.parts.includes(p)),id)
        assert.ok(!lift.tags.includes('FLOOR_CONTACT'))
      }
      usable++
    }
    assert.ok(usable,row.en)
  }
})

test('web-only movement equipment, cues and original offline media',()=>{
  const gear = new Set(catalog.flatMap(e=>e.requiredEquipmentTypes))
  const sources = data('../../program/media/manifest.json')
  assert.equal(sources.length,added.length)
  for (const e of added) {
    assert.ok(places.some(p=>p.ids.includes(e.id)))
    assert.ok(e.requiredEquipmentTypes.every(t=>gear.has(t)))
    assert.ok(e.requiredEquipmentTypes.includes(e.equipmentType))
    assert.equal(e.cuesFa.length,2)
    assert.ok(!e.youtubeVideoId)
    const source=sources.find(s=>s.exerciseId===e.id)
    for(const [file,hash] of [['file','sha256'],['posterFile','posterSha256']]){
      const bytes=readFileSync(new URL('../../program/media/'+source[file],import.meta.url))
      assert.equal(createHash('sha256').update(bytes).digest('hex'),source[hash])
      if (file==='file') assert.ok(bytes.includes('ANIM'))
    }
  }
})

test('the complete web animation bundle fits in 30 MB',()=>{
  let bytes=0
  for(const root of ['../../../core/data/src/main/assets/media/','../../program/media/']){
    for(const row of data(root+'manifest.json')){
      const size=readFileSync(new URL(root+row.file,import.meta.url)).length
      assert.ok(size<=300_000,row.file)
      if(row.posterFile) assert.ok(readFileSync(new URL(root+row.posterFile,import.meta.url)).length<=20_000,row.posterFile)
      bytes+=size
    }
  }
  assert.ok(bytes<=30_000_000,String(bytes))
  console.log('Web animation bytes',bytes)
})
