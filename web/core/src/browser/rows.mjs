// Schema 6 column objects, including SQLite integer booleans. All SQL identifiers
// come from the checked-in Room schema, never from the payload.
const excluded = new Set(['Photo', 'PhotoPart', 'PhotoThumb', 'ReminderSent'])
export const identity = ({ table, key }) => JSON.stringify([table, key])
const keyFor = (keys, row) => keys.length === 1 ? String(row[keys[0]]) : JSON.stringify(keys.map(k => row[k]))

export function rowStore(db, schema) {
  const tables = new Map()
  for (const { name, keys, auto } of schema) {
    if (excluded.has(name)) continue
    const fields = db.exec('PRAGMA table_info(' + name + ')')[0].values
    const names = fields.map(field => field[1])
    const insert = 'INSERT INTO ' + name + ' VALUES (' + names.map(() => '?').join() +
      ') ON CONFLICT DO UPDATE SET ' + names.map(column => column + '=excluded.' + column).join()
    const remove = 'DELETE FROM ' + name + ' WHERE ' + keys.map(k => k + '=?').join(' AND ')
    tables.set(name, { keys, auto, fields, insert, remove })
  }
  function read(source = db) {
    const result = new Map()
    for (const [table, { keys }] of tables) {
      const data = source.exec('SELECT * FROM ' + table)[0]
      if (!data) continue
      for (const values of data.values) {
        const row = Object.fromEntries(data.columns.map((name, i) => [name, values[i]]))
        const change = { table, key: keyFor(keys, row), row }
        result.set(identity(change), change)
      }
    }
    return result
  }
  function apply(changes) {
    db.run('PRAGMA defer_foreign_keys=ON')
    for (const { table, key, row } of changes) {
      const spec = tables.get(table)
      if (!spec || typeof key !== 'string') throw new Error('Unknown row')
      if (row === null) {
        const values = spec.keys.length === 1 ? [key] : JSON.parse(key)
        if (values.length !== spec.keys.length) throw new Error('Invalid key')
        db.run(spec.remove, values)
      } else {
        if (keyFor(spec.keys, row) !== key || Object.keys(row).length !== spec.fields.length)
          throw new Error('Invalid columns')
        db.run(spec.insert, spec.fields.map(([, name, type, required]) => {
          const value = row[name]
          if (value === null && !required) return null
          if (type === 'INTEGER' ? !Number.isSafeInteger(value) : typeof value !== 'string')
            throw new Error('Invalid field')
          return value
        }))
      }
    }
    if (db.exec('PRAGMA foreign_key_check').length) throw new Error('Missing parent')
  }
  function lastId(rows, last) {
    for (const { table, row } of rows.values()) if (tables.get(table)?.auto) last = Math.max(last, row.id)
    return last
  }
  return { read, apply, lastId }
}

export function diff(before, after) {
  const changes = []
  for (const [id, { table, key }] of before)
    if (!after.has(id)) changes.push({ table, key, row: null })
  for (const [id, change] of after)
    if (JSON.stringify(change.row) !== JSON.stringify(before.get(id)?.row)) changes.push(change)
  return changes
}
