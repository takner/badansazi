import { contacts, checkClearance, checkAction } from './contacts.js';
import fs from 'node:fs';
import { T } from './geometry.js';
import { evaluate } from './rig.js';
import { athlete } from './athlete.js';
import { equipment } from './equipment.js';
import { rigChecks } from './checks.js';

import { motionHash } from './motion.js';
const read = (file) => JSON.parse(fs.readFileSync(new URL(file, import.meta.url)));
const targets = read('muscles.json');
const approved = read('approved-motion.json');
const views = read('views.json');
const corrected = [];
const poses = new URL('./poses/', import.meta.url);
for (const filename of fs.readdirSync(poses).filter((f) => f.endsWith('.json'))) {
  const spec = JSON.parse(fs.readFileSync(new URL(filename, poses), 'utf8'));
  spec.targets = targets[spec.id];
  if (approved[spec.id] && approved[spec.id] !== motionHash(spec))
    throw Error('Approved motion changed: ' + spec.id);
  Object.assign(spec, views[spec.id]);
  if (approved[spec.id] && approved[spec.id] !== motionHash(spec)) {
    if (spec.id !== 'barbell_deadlift' || !spec.kneeClearance)
      throw Error('Unexpected motion override: ' + spec.id);
    corrected.push(spec.id);
  }
  try {
    const scene = new T.Scene(),
      figure = athlete(scene, spec),
      firstMesh = scene.children.length,
      kit = equipment(scene, spec),
      station = scene.children.slice(firstMesh);
    const steps = spec.framesPerRep ?? 64,
      check = rigChecks(spec, figure, kit, steps);
    for (let i = 0; i <= steps; i++) {
      const p = evaluate(spec, i / steps);
      kit.update(p);
      figure.update(p, kit);
      scene.updateMatrixWorld(true);
      check(p, i);
      checkClearance(spec, p, station, figure);
      checkAction(spec, p);
      if (!approved[spec.id]) contacts(spec, p, kit);
    }
  } catch (error) {
    throw Error(filename + ': ' + error.message, { cause: error });
  }
}
for (const id of Object.keys(approved)) {
  if (!fs.existsSync(new URL(id + '.json', poses))) throw Error('Missing approved pose: ' + id);
}
console.log('Matched ' + Object.keys(approved).length + ' approved source motions');
console.log('Motion corrections for equipment clearance:', corrected.join(', '));
