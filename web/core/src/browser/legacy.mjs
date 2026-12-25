// In 2ae90e3 Health submits the complete questionnaire and Gym saves every
// station. Their internal delete/insert pairs do not delete keys in the diff.
// Automatic closes have no insert list, and even a restore can have one.
const retained = new Set(['Workout','AnswerRow','EquipmentRow','ProfileRow','ScreeningRow','LimitRow'])
const setup = ['disclaimer','profile','dumbbellMode','trainingStyle','schedule']

// Old entries have no restore marker. Compare their writes to the server
// head for each key changed by another device since the last known cursor.
const answers = ['NO','UNKNOWN','YES']
const pain = ['ACTIVE','RETURNING','NEEDS_CHECK','SUSPENDED']
function caution(table, row) {
  return table === 'AnswerRow' ? answers.indexOf(row?.answer) : pain.indexOf(row?.status)
}

export function legacyGroups(entries, log, cursor, deviceId) {
  const dropped = new Set()
  if (!entries.some(e => !e.format)) return dropped
  const newer = new Map()
  for (const {table,key,row,seq,deviceId:writer} of log) {
    if (seq <= cursor || (table !== 'AnswerRow' && table !== 'ExercisePain')) continue
    const id = table + ':' + key
    if (writer === deviceId) newer.delete(id)
    else newer.set(id, caution(table,row))
  }
  let profile = log.findLast(c => c.table === 'ProfileRow' && c.seq <= cursor)?.row
  for (const entry of entries) {
    if (entry.format) continue
    for (const {table,key,row} of entry.changes) {
      const current = newer.get(table + ':' + key)
      if ((current != null && caution(table,row) < current) ||
          (!row && retained.has(table)) ||
          (table === 'ProfileRow' && setup.some(k => profile?.[k] != null && row?.[k] == null)))
        dropped.add(entry.group ?? entry.id)
      if (table === 'ProfileRow') profile = row
    }
  }
  return dropped
}
