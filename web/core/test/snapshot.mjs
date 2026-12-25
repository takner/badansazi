// Serialize a synthetic device's actual rows as an Android archive.
// Exercise the public inspect/restore path, including authentication.
import {readFileSync} from 'node:fs'
import {createCipheriv,createHash,createHmac,pbkdf2Sync,randomBytes} from 'node:crypto'
import {zipSync} from '../build/node_modules/fflate/esm/index.mjs'

const digest=bytes=>createHash('sha256').update(bytes).digest()
export function snapshot(rows,createdAt,schemaVersion=7) {
  const {database}=JSON.parse(readFileSync('../../core/data/schemas/tech.levian.body.data.GymDatabase/'+schemaVersion+'.json'))
  const files={},recordCounts={},sha256={}
  for(const {tableName,fields} of database.entities) {
    const columns=fields.map(f=>f.columnName)
    const data=rows.filter(c=>c.table===tableName).map(c=>columns.map(k=>c.row[k]))
    recordCounts[tableName]=data.length
    if(tableName==='PhotoPart') continue
    const path='data/'+tableName+'.json'
    files[path]=Buffer.from(JSON.stringify([columns,...data]))
    sha256[path]=digest(files[path]).toString('hex')
  }
  files['manifest.json']=Buffer.from(JSON.stringify({schemaVersion,appVersionCode:1,createdAt,recordCounts,sha256}))
  const archive=zipSync(files)
  const salt=randomBytes(16),nonce=randomBytes(12)
  const master=pbkdf2Sync('synthetic-fixture',salt,600000,32,'sha256')
  const key=label=>createHmac('sha256',master).update('bsbak-v1-'+label).digest()
  const prefix=Buffer.concat([Buffer.from('BSBAK001'),salt,nonce,key('check').subarray(0,16)])
  const header=Buffer.concat([prefix,digest(prefix)])
  const parts=[header]
  for(let offset=0;offset<=archive.length;offset+=65536) {
    const iv=Buffer.from(nonce)
    iv.writeBigUInt64BE(iv.readBigUInt64BE(4)^BigInt(offset/65536),4)
    const cipher=createCipheriv('aes-256-gcm',key('encryption'),iv)
    cipher.setAAD(header)
    const chunk=archive.subarray(offset,offset+65536)
    parts.push(cipher.update(chunk),cipher.update(Buffer.from([chunk.length<65536?2:1])),cipher.final(),cipher.getAuthTag())
  }
  return Buffer.concat(parts)
}
