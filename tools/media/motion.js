import { createHash } from 'node:crypto';
import { evaluate } from './rig.js';

// Sample all joint landmarks, including the return and the loop seam. Round to
// micrometres so libm rounding differences do not change the reference.
export function motionHash(spec) {
  const hash = createHash('sha256');
  const steps = spec.framesPerRep ?? 64;
  for (let i = 0; i <= steps; i++) {
    const p = evaluate(spec, i / steps);
    const coords = [p.pitch, ...p.pelvis];
    for (const j of p.sides)
      coords.push(
        ...j.shoulder,
        ...j.elbow,
        ...j.grip,
        ...j.hip,
        ...j.knee,
        ...j.ankle,
        j.footPitch
      );
    hash.update(JSON.stringify(coords.map((x) => Math.round(x * 1e6))));
  }
  return hash.digest('hex');
}
