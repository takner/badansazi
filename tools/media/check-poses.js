import fs from 'node:fs';
import { T } from './geometry.js';
import { evaluate } from './rig.js';
import { athlete } from './athlete.js';
import { equipment } from './equipment.js';
import { rigChecks } from './checks.js';

const poses = new URL('./poses/', import.meta.url);
for (const filename of fs.readdirSync(poses).filter((f) => f.endsWith('.json'))) {
  const spec = JSON.parse(fs.readFileSync(new URL(filename, poses), 'utf8'));
  try {
    const scene = new T.Scene(),
      figure = athlete(scene, spec),
      kit = equipment(scene, spec);
    const steps = spec.framesPerRep ?? 64,
      check = rigChecks(spec, figure, kit, steps);
    for (let i = 0; i <= steps; i++) {
      const p = evaluate(spec, i / steps);
      kit.update(p);
      figure.update(p, kit);
      scene.updateMatrixWorld(true);
      check(p, i);
    }
  } catch (error) {
    throw Error(filename + ': ' + error.message, { cause: error });
  }
}
