// Only build-time input from Android. Never ship app data or require Gradle.
import { readFileSync, writeFileSync } from 'node:fs'
const { database } = JSON.parse(readFileSync(
  '../../core/data/schemas/tech.levian.body.data.GymDatabase/6.json', 'utf8'))
const excluded = new Set(['Photo', 'PhotoPart', 'PhotoThumb', 'ReminderSent'])
const tables = database.entities.filter(e => !excluded.has(e.tableName)).map(e => ({
  table: e.tableName, key: e.primaryKey.columnNames,
  columns: e.fields.map(f => ({
    name: f.columnName, integer: f.affinity === 'INTEGER', required: !!f.notNull
  }))
}))
if (database.version !== 6 || tables.length !== 23) throw Error('Unexpected Room schema')
writeFileSync('dist/schema.json', JSON.stringify(tables))
