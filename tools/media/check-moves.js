// Validate the exact held endpoints passed to the renderer. Emit the poses for build.py.
import { moves } from './moves.js';
import { evaluate } from './rig.js';
import { athlete } from './athlete.js';
import { equipment } from './equipment.js';
import { rigChecks } from './checks.js';
import { checkClearance } from './contacts.js';
import { T } from './geometry.js';

for (const spec of moves) {
  try {
    const p = evaluate(spec, 0),
      scene = new T.Scene(),
      figure = athlete(scene, spec);
    const start = scene.children.length,
      kit = equipment(scene, spec);
    kit.update(p);
    figure.update(p, kit);
    scene.updateMatrixWorld(true);
    rigChecks(spec, figure, kit, 1)(p, 0);
    checkClearance(spec, p, scene.children.slice(start), figure);
    const [left, right] = p.sides;
    const soles = figure.limbs.map(({ foot }) => new T.Box3().setFromObject(foot, true).min.y);
    if (Math.abs(Math.min(...soles)) > 0.001) throw Error('Missing ground contact');
    if (spec.kind === 'BALANCE') {
      const [x, z, height] = spec.apparatus.post;
      if (Math.hypot(left.grip.x - x, left.grip.z - z) > 0.01 || left.grip.y > height)
        throw Error('Hand off post');
      if (Math.abs(soles[1]) > 0.001) throw Error('Stance foot off ground');
      if (spec.id === 'tandem_stand') {
        if (Math.abs(soles[0]) > 0.001 || Math.abs(left.ankle.z - right.ankle.z - 0.274) > 0.01)
          throw Error('Feet apart');
      } else if (soles[0] < 0.02) throw Error('Free foot on floor');
      if (
        spec.id === 'heel_to_toe_walk' &&
        (left.ankle.z - right.ankle.z < 0.26 || left.footPitch >= 0)
      )
        throw Error('Missing heel lead');
    }
    if (spec.id === 'standing_quad_stretch' && right.grip.distanceTo(right.ankle) > 0.04)
      throw Error('Hand off ankle');
    if (spec.id === 'bench_hamstring_stretch') {
      const [[, y, z], [, height, depth]] = spec.apparatus.bench.pads[0];
      if (Math.abs(soles[1] - y - height / 2) > 0.01 || Math.abs(right.ankle.z - z) > depth / 2)
        throw Error('Heel off bench');
    }
    if (spec.id === 'overhead_triceps_stretch' && left.grip.distanceTo(right.elbow) > 0.06)
      throw Error('Hand off elbow');
    if (right.wrist && left.grip.distanceTo(right.grip) > 0.055) throw Error('Hands separated');
  } catch (error) {
    throw Error(spec.id + ': ' + error.message, { cause: error });
  }
}
console.log(JSON.stringify(moves));
