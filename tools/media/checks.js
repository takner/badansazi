import { handLength } from './movement.js';
import { v } from './geometry.js';
import { evaluate, lengths } from './rig.js';
const tolerance = 1e-5;
function near(a, b, description, tol = tolerance) {
  if (!Number.isFinite(a) || Math.abs(a - b) > tol)
    throw Error(description + ' (' + a + ' vs ' + b + ')');
}
export function rigChecks(spec, figure, kit, steps) {
  const first = evaluate(spec, 0);
  const gripOffsets = [],
    plantedToes = [];
  return (p, i) => {
    p.sides.forEach((j, k) => {
      const limb = figure.limbs[k],
        ref = first.sides[k];
      const chain = [
        ['upper', 'fore', 'upperArm'],
        ['fore', 'palm', 'elbowToGrip'],
        ['thigh', 'shin', 'thigh'],
        ['shin', 'foot', 'shin']
      ];
      for (const [a, b, key] of chain) {
        if (j.wrist && key === 'elbowToGrip') {
          near(j.wrist.distanceTo(limb.fore.position), lengths[key] - handLength, 'forearm');
          near(j.wrist.distanceTo(limb.palm.position), handLength, 'hand');
          near(j.wrist.distanceTo(ref.wrist), 0, 'supported wrist drift');
        } else near(limb[a].position.distanceTo(limb[b].position), lengths[key], key);
      }
      if (kit.handles[k]) {
        const grip = kit.handles[k].worldToLocal(limb.palm.getWorldPosition(v()));
        const axial = grip.dot(kit.axis);
        if (i === 0) gripOffsets[k] = axial;
        near(axial, gripOffsets[k], 'grip sliding along handle');
        near(grip.addScaledVector(kit.axis, -axial).length(), 0, 'grip off handle');
        if (Math.abs(axial) > kit.half) throw Error('grip beyond handle');
      }
      const leg = j.side < 0 && spec.legs.left ? spec.legs.left : spec.legs;
      if (leg.mode === 'feet' && leg.feet[0].every((n, k) => n === leg.feet[1][k])) {
        const pivot = limb.foot.localToWorld(v(0, -0.092, 0.14));
        if (i === 0) plantedToes[k] = pivot;
        if (!spec.apparatus.calfPlate)
          near(pivot.distanceTo(plantedToes[k]), 0, 'support or toe pivot drift');
        if (!leg.toePivot) near(limb.foot.position.distanceTo(ref.ankle), 0, 'ankle drift');
      }
      if (spec.legs.mode === 'planted') {
        const toe = limb.foot.localToWorld(v(0, -0.092, 0.14));
        if (i === 0) plantedToes[k] = toe;
        near(toe.distanceTo(plantedToes[k]), 0, 'toe drift');
        near(limb.foot.position.distanceTo(ref.ankle), 0, 'foot drift');
        near(limb.foot.localToWorld(v(0, -0.092, 0)).y, 0, 'sole off ground');
      }
      if (spec.apparatus.kind === 'overhead') {
        near(j.shoulder.distanceTo(ref.shoulder), 0, 'shoulder sway');
        near(j.grip.distanceTo(ref.grip), 0, 'grip drift');
      }
      if (kit.pad) {
        // Intersect an actual support surface with the bench at a torso contact landmark.
        const press = spec.apparatus.kind === 'press';
        const bodyPoint = figure.root.localToWorld(press ? v(0, 0.466, -0.11) : v(0, 0.41, 0.132));
        const local = kit.pad.worldToLocal(bodyPoint);
        const gap = press ? local.y - 0.044 : -local.z - 0.037;
        near(gap, 0, 'torso/bench gap', 0.01);
        if (
          Math.abs(local.x) > 0.14 ||
          Math.abs(press ? local.z : local.y) > (press ? 0.595 : 0.33)
        )
          throw Error('contact beyond pad');
      }
      if (spec.kind !== 'HOME' && Math.min(j.hip.y, j.knee.y, j.elbow.y, j.grip.y) < 0.047)
        throw Error('Non-foot floor contact');
      if (i === steps) {
        for (const name of ['shoulder', 'elbow', 'grip', 'hip', 'knee', 'ankle'])
          near(j[name].distanceTo(ref[name]), 0, 'loop ' + name);
        near(j.footPitch, ref.footPitch, 'loop foot rotation');
      }
    });
  };
}
