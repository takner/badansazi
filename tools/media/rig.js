import { movement } from './movement.js';
import { v, X, rad } from './geometry.js';

export const lengths = { upperArm: 0.31, elbowToGrip: 0.315, thigh: 0.43, shin: 0.415 };
const shoulderY = 0.5;
export const lumbarPivot = 0.28;
const mix = ([a, b], t) => a + (b - a) * t;
export function local(pose, x, y, z) {
  return v(x, y, z).applyAxisAngle(X, pose.pitch).add(pose.pelvis);
}

// Pick the elbow/knee on the circle where the two fixed-length bones intersect.
export function joint(a, b, pole, proximal, distal) {
  const direction = b.clone().sub(a);
  const span = direction.length();
  if (span >= proximal + distal || span <= Math.abs(proximal - distal))
    throw Error('Unreachable limb target, span ' + span);
  direction.divideScalar(span);
  const across = pole.addScaledVector(direction, -pole.dot(direction)).normalize();
  const along = (span * span + proximal * proximal - distal * distal) / (2 * span);
  return a
    .clone()
    .addScaledVector(direction, along)
    .addScaledVector(across, Math.sqrt(proximal * proximal - along * along));
}
function down(angle, flare = 0) {
  return v(Math.sin(flare), -Math.cos(angle) * Math.cos(flare), Math.sin(angle) * Math.cos(flare));
}
export function evaluate(spec, phase) {
  const half = phase <= spec.turn ? phase / spec.turn : (1 - phase) / (1 - spec.turn);
  const t = (1 - Math.cos(Math.PI * half)) / 2;
  if (spec.rig === 'articulated') return movement(spec, t, phase);
  const pitch = rad(mix(spec.trunk.pitch, t));
  // The pelvis rolls towards the ribcage while the head and shoulder girdle stay supported.
  const upperTrunk = { pelvis: v(...spec.trunk.pelvis), pitch: rad(spec.trunk.pitch[0]) };
  const pelvis = v(...spec.trunk.pelvis)
    .add(v(0, lumbarPivot, 0).applyAxisAngle(X, upperTrunk.pitch))
    .sub(v(0, lumbarPivot, 0).applyAxisAngle(X, pitch));
  const p = { pitch, pelvis, sides: [] };
  const glide = mix(spec.arms.shoulderGlide ?? [0, 0], t);
  for (const side of [-1, 1]) {
    const shoulder = local(upperTrunk, side * 0.19, shoulderY, glide);
    const hip = local(p, side * 0.089, 0, 0);
    const arm = spec.arms,
      leg = spec.legs;
    let elbow,
      grip,
      knee,
      ankle,
      footPitch = 0;
    if (arm.mode === 'reach') {
      grip = v(...arm.grip[0]).lerp(v(...arm.grip[1]), t);
      grip.x *= side;
      const pole = v(...arm.pole);
      pole.x *= side;
      elbow = joint(shoulder, grip, pole, lengths.upperArm, lengths.elbowToGrip);
    } else {
      elbow = shoulder
        .clone()
        .addScaledVector(down(-rad(mix(arm.upper, t)), side * rad(arm.flare)), lengths.upperArm);
      grip = elbow.clone().addScaledVector(down(-rad(mix(arm.lower, t))), lengths.elbowToGrip);
    }
    if (leg.mode === 'planted') {
      ankle = v(...leg.ankle);
      ankle.x *= side;
      const pole = v(...leg.pole);
      pole.x *= side;
      knee = joint(hip, ankle, pole, lengths.thigh, lengths.shin);
    } else {
      const thigh = rad(mix(leg.thigh, t)),
        shin = thigh - rad(mix(leg.flexion, t));
      knee = hip.clone().addScaledVector(down(thigh), lengths.thigh);
      ankle = knee.clone().addScaledVector(down(shin), lengths.shin);
      footPitch = -shin + rad(17);
    }
    p.sides.push({ side, shoulder, elbow, grip, hip, knee, ankle, footPitch });
  }
  return p;
}
