import assert from 'node:assert/strict'
export const now = () => '2026-03-20T20:30:01.123Z'
export const zone = 'Asia/Tehran'
export const answers = {
  conditions: Object.fromEntries('LOWER_BACK NECK SHOULDER KNEE WRIST_ELBOW HIGH_BP HERNIA PREGNANCY KIDNEY DIABETES GLUCOSE_LOWERING_MED EATING_DISORDER'.split(' ').map(k => [k,'NO'])),
  redFlags: Object.fromEntries('EXERTIONAL_CHEST_PAIN EXERTIONAL_FAINTING_OR_SEVERE_DIZZINESS BREATHLESSNESS_WITH_LIGHT_ACTIVITY HEART_DISEASE_WITHOUT_CLEARANCE ADVISED_AGAINST_EXERCISE RECENT_SURGERY_WITHOUT_CLEARANCE'.split(' ').map(k => [k,'NO'])),
  relatedSurgery: 'NO', currentPain: 'NO',
}
export async function onboard(c, legacy = false) {
  assert.equal((await c.dispatch({ type: 'sync' })).type, 'Ok')
  for (const step of [
    { type:'Disclaimer', acceptedAt: now() },
    { type:'Profile', goal:'PERFORMANCE', ageYears:31, durationMinutes:60, experience:'BEGINNER' },
    { type:'Health', answers },
    { type:'Gym', items:c.getState().equipment, dumbbellMode:'PER_HAND' },
    { type:'TrainingStyle', bodyweight:true, clusters:false },
    ...(legacy ? [{ type:'Schedule', days:['SATURDAY'], time:'12:00', canReschedule:true }] : []),
  ]) assert.equal((await c.dispatch({ type:'save', step })).type, 'Ok', step.type)
  assert.equal(c.getState().onboarding.currentStep, 'COMPLETE')
  assert.equal(c.getState().gate.type, 'Open')
  if (legacy) assert.equal(c.getState().onboarding.schedule.effectiveFrom, '2026-03-21')
  else assert.ok(!('schedule' in c.getState().onboarding))
  assert.equal(new Intl.DateTimeFormat('fa-IR-u-ca-persian', {timeZone:zone}).format(Date.parse(now())), '۱۴۰۵/۱/۱')
}

export function entry(c) {
  const at = c.getState().active.position
  return { type: at.isWarmup ? 'logWarmup' : 'logSet', at, loadGrams: 20000, reps: 8, rating: 'OK' }
}

// Legacy automatic-visit scenarios opt in explicitly on weekly-program builds.
export async function onboardAutomatic(c, legacy = false) {
  await onboard(c, legacy)
  if (c.getState().automatic === false)
    assert.equal((await c.dispatch({type:'setAutomatic',on:true})).type,'Ok')
}
