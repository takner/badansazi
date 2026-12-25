// In 2ae90e3 Health submits the complete questionnaire and Gym saves every
// station. Their internal delete/insert pairs do not delete keys in the diff.
// Automatic closes have no insert list, and even a restore can have one.
const retained = new Set(['Workout','AnswerRow','EquipmentRow','ProfileRow','ScreeningRow','LimitRow'])
const setup = ['disclaimer','profile','dumbbellMode','trainingStyle','schedule']

export function legacyGroups(entries, log, cursor) {
  const dropped = new Set()
  let profile = log.findLast(c => c.table === 'ProfileRow' && c.seq <= cursor)?.row
  for (const entry of entries) {
    if (entry.format) continue
    for (const {table,row} of entry.changes) {
      if ((!row && retained.has(table)) ||
          (table === 'ProfileRow' && setup.some(k => profile?.[k] != null && row?.[k] == null)))
        dropped.add(entry.group ?? entry.id)
      if (table === 'ProfileRow') profile = row
    }
  }
  return dropped
}
