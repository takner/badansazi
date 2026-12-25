// Validate the exact held endpoints passed to the renderer. Emit the poses for build.py.
import { matContacts } from './mat.js';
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
    if (spec.kind === 'HOME') {
      const parts = scene.children.slice(0, start);
      matContacts(spec, parts);
      const low = (m) => new T.Box3().setFromObject(m, true).min.y;
      const contact = (m) => Math.abs(low(m)) < 0.001;
      if (parts.some((m) => low(m) < 0)) throw Error('Below mat');
      const [a, b] = figure.limbs;
      if (['plank', 'side_plank'].includes(spec.id)) {
        const side = spec.id === 'side_plank';
        // The single still always illustrates level one. Test the knee
        // itself, since an ankle on the mat can also lower the leg mesh.
        for (const j of side ? [left] : p.sides) {
          if (j.knee.y > 0.06 || !contact(scene.getObjectByName('leg' + j.side)))
            throw Error('Knee off mat');
          if (
            !contact(scene.getObjectByName('arm' + j.side)) ||
            Math.hypot(j.shoulder.x - j.elbow.x, j.shoulder.z - j.elbow.z) > 0.02
          )
            throw Error('Support elbow must be under shoulder');
        }
        const middle = (key) => left[key].clone().lerp(right[key], 0.5);
        const line = new T.Line3(middle('knee'), middle('shoulder'));
        if (line.closestPointToPoint(p.pelvis, true, new T.Vector3()).distanceTo(p.pelvis) > 0.015)
          throw Error('Hips off knee-to-shoulder line');
        if (side) {
          if (
            right.knee.distanceTo(left.knee) > 0.14 ||
            left.ankle.x > -0.36 ||
            right.ankle.x > -0.36
          )
            throw Error('Stack bent knees and fold shins back');
        } else if (soles.some((y) => y < 0.05)) throw Error('Toes supporting knee plank');
      }
      if (['bird_dog', 'cat_cow', 'childs_pose'].includes(spec.id)) {
        if (!contact(a.palm) || !contact(scene.getObjectByName('leg1')))
          throw Error('Missing palm or knee contact');
      }
      if (
        [
          'straight_leg_raise',
          'dead_bug',
          'lying_hamstring_stretch',
          'quad_set',
          'prone_y_lift'
        ].includes(spec.id)
      ) {
        if (
          !contact(figure.root.children[0]) ||
          !contact(figure.root.children[1]) ||
          !contact(figure.root.children.at(-1))
        )
          throw Error('Unsupported body');
      }
      if (
        spec.id === 'bird_dog' &&
        (right.grip.z - right.shoulder.z < 0.6 || left.hip.z - left.ankle.z < 0.82)
      )
        throw Error('Extend opposite arm and leg');
      if (
        spec.id === 'dead_bug' &&
        (left.shoulder.z - left.grip.z < 0.58 ||
          right.ankle.z - right.hip.z < 0.81 ||
          contact(b.foot))
      )
        throw Error('Lower opposite arm and leg above mat');
      if (spec.id === 'quad_set' && (!contact(b.foot) || Math.abs(right.knee.y - 0.131) > 0.005))
        throw Error('Knee off towel');
      continue;
    }
    if (Math.abs(Math.min(...soles)) > 0.001) throw Error('Missing ground contact');
    if (spec.kind === 'POSTURE') {
      if (soles.some((y) => Math.abs(y) > 0.001)) throw Error('Posture requires both feet planted');
      if (spec.id === 'wall_slide') {
        const [, z, , depth] = spec.apparatus.wall;
        const face = z - depth / 2;
        for (const { grip, elbow, shoulder } of p.sides) {
          if (
            elbow.y < shoulder.y ||
            grip.y - elbow.y < 0.3 ||
            Math.abs(face - grip.z) > 0.032 ||
            Math.abs(face - elbow.z) > 0.05
          )
            throw Error('Forearm off wall');
        }
      }
      if (spec.id === 'scapular_squeeze' && p.sides.some((j) => j.elbow.z >= j.shoulder.z))
        throw Error('Elbows must draw back');
      if (spec.id === 'chin_tuck' && !(spec.trunk.headShift < 0 && !p.pitch))
        throw Error('Retract head horizontally');
      if (
        spec.id === 'seated_thoracic_extension' &&
        !(spec.apparatus.bench.pads.length === 2 && spec.trunk.spine.curl[0] < 0)
      )
        throw Error('Extend over backrest');
    }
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
