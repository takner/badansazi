// Schema 7 column objects, including SQLite integer booleans. All SQL identifiers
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
  // A transaction-local journal avoids re-reading every past workout on a tap.
  // Triggers also see cascades, and roll back with the repository savepoints.
  function track() {
    db.run('CREATE TEMP TABLE dirty(t,k,PRIMARY KEY(t,k))')
    for (const [table, { keys }] of tables) {
      for (const event of ['INSERT', 'UPDATE', 'DELETE']) {
        const ref = event === 'DELETE' ? 'OLD' : 'NEW'
        const key = keys.length === 1 ? 'CAST(' + ref + '.' + keys[0] + ' AS TEXT)'
          : 'json_array(' + keys.map(k => ref + '.' + k).join() + ')'
        db.run(`CREATE TEMP TRIGGER track_${table}_${event} AFTER ${event} ON ${table}
          BEGIN INSERT INTO dirty VALUES ('${table}', ${key}) ON CONFLICT DO NOTHING; END`)
      }
    }
  }
  function lookup(table,key) {
    const { keys } = tables.get(table)
    const data = db.exec('SELECT * FROM ' + table + ' WHERE ' + keys.map(k => k + '=?').join(' AND '),
      keys.length === 1 ? [key] : JSON.parse(key))[0]
    const row = data ? Object.fromEntries(data.columns.map((name, i) => [name, data.values[0][i]])) : null
    return {table,key,row}
  }
  function delta(before) {
    const dirty = db.exec('SELECT t,k FROM dirty')[0]?.values ?? []
    if (!dirty.length) return []
    db.run('DELETE FROM dirty')
    if (dirty.length > 128) return diff(before, read())
    const result = []
    for (const [table, key] of dirty) {
      const {row} = lookup(table,key)
      const prior = before.get(identity({ table, key }))?.row ?? null
      if (JSON.stringify(row) !== JSON.stringify(prior)) result.push({ table, key, row })
    }
    return result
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
    const statements = new Map()
    function execute(sql, args) {
      let statement = statements.get(sql)
      if (!statement) statements.set(sql, statement = db.prepare(sql))
      statement.run(args)
    }
    try {
      for (const { table, key, row } of changes) {
        const spec = tables.get(table)
        if (!spec || typeof key !== 'string') throw new Error('Unknown row')
        if (row === null) {
          const values = spec.keys.length === 1 ? [key] : JSON.parse(key)
          if (values.length !== spec.keys.length) throw new Error('Invalid key')
          execute(spec.remove, values)
        } else {
          if (keyFor(spec.keys, row) !== key || Object.keys(row).length !== spec.fields.length)
            throw new Error('Invalid columns')
          execute(spec.insert, spec.fields.map(([, name, type, required]) => {
            const value = row[name]
            if (value === null && !required) return null
            if (type === 'INTEGER' ? !Number.isSafeInteger(value) : typeof value !== 'string')
              throw new Error('Invalid field')
            return value
          }))
        }
      }
    } finally { for (const statement of statements.values()) statement.free() }
    if (db.exec('PRAGMA foreign_key_check').length) throw new Error('Missing parent')
  }
  function lastId(rows, last) {
    for (const { table, row } of rows.values()) if (tables.get(table)?.auto) last = Math.max(last, row.id)
    return last
  }
  const dirty = () => db.exec('SELECT 1 FROM dirty LIMIT 1').length !== 0
  return { read, lookup, apply, lastId, track, dirty, delta }
}

export function diff(before, after) {
  const changes = []
  for (const [id, { table, key }] of before)
    if (!after.has(id)) changes.push({ table, key, row: null })
  for (const [id, change] of after)
    if (JSON.stringify(change.row) !== JSON.stringify(before.get(id)?.row)) changes.push(change)
  return changes
}
