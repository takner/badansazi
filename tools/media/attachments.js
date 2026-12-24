/* Guided carriages and weight-stack levers. Pivot and rail positions are in world space. */
import { X, v, group, block, palette as c, rad } from './geometry.js';

export function attachments(g, spec, tools) {
  const { pad, base, tube, link, hub, roller } = tools;
  const cfg = spec.apparatus,
    updates = [];
  if (cfg.sled) {
    const carriage = group(g);
    // The bearing centres and rails share the same line for the whole stroke.
    const [railStart, railEnd] = cfg.braces[1];
    const line = v(...railEnd)
      .sub(v(...railStart))
      .normalize();
    const bearing = v(...cfg.bearing);
    for (const sign of [-1, 1]) {
      const x = sign * bearing.x;
      tube(
        carriage,
        [x, bearing.y - 0.088, bearing.z],
        [x, bearing.y + 0.088, bearing.z],
        0.044,
        c.darkSteel
      );
      tube(
        carriage,
        [x, bearing.y, bearing.z],
        [x * 0.74, bearing.y, bearing.z + (cfg.calfPlate ? 0.19 : 0.07)],
        0.028
      );
    }
    if (cfg.sled === 'footplate') {
      if (cfg.calfPlate) pad(carriage, [0, -0.126, 0.22], [0.7, 0.065, 0.32]);
      else pad(carriage, [0, -0.128, 0.045], [0.7, 0.063, 0.46]);
      // Put the loads above the toe contact so the heels remain visible.
      const axle = cfg.calfPlate ? 0.283 : 0.04;
      tube(carriage, [-0.44, -0.16, axle], [0.44, -0.16, axle], 0.022, c.steel);
      for (const s of [-1, 1])
        tube(carriage, [s * 0.36, -0.16, axle], [s * 0.405, -0.16, axle], 0.113, c.rubber);
      updates.push((p) => {
        carriage.position.copy(p.sides[0].ankle);
        carriage.position.x = 0;
        carriage.rotation.x = p.sides[0].footPitch;
        if (cfg.calfPlate) {
          // The knees stay still while the ball of each foot drives the plate along the rails.
          const angle = rad(-135);
          const toe = v(0, -0.092, 0.14).applyAxisAngle(X, carriage.rotation.x - angle);
          carriage.position.add(v(0, toe.y + 0.092, 0).applyAxisAngle(X, angle));
          carriage.rotation.x = angle;
          for (const leg of p.sides) {
            const ball = leg.ankle.clone().add(v(0, -0.092, 0.14).applyAxisAngle(X, leg.footPitch));
            const gap = ball.sub(carriage.position).applyAxisAngle(X, -angle).y + 0.0935;
            if (Math.abs(gap) > 0.003) throw Error('Calf plate gap');
          }
          if (toe.z < 0.06 || toe.z > 0.38) throw Error('Toes off calf plate');
        }
      });
    } else {
      pad(carriage, [0, 0.22, -0.133], [0.37, 0.67, 0.072]);
      for (const s of [-1, 1]) {
        pad(carriage, [s * 0.153, 0.543, -0.005], [0.115, 0.075, 0.235]);
        tube(carriage, [s * 0.16, 0.55, -0.14], [s * 0.16, 0.55, 0.12], 0.026);
        tube(carriage, [s * 0.16, 0.55, 0.12], [s * 0.235, 0.49, 0.17], 0.018, c.rubber);
        tube(carriage, [s * 0.24, 0.23, -0.22], [s * 0.4, 0.23, -0.22], 0.025, c.steel);
        tube(carriage, [s * 0.31, 0.23, -0.22], [s * 0.37, 0.23, -0.22], 0.132, c.rubber);
      }
      updates.push((p) => {
        carriage.position.copy(p.pelvis);
        carriage.rotation.x = p.pitch;
      });
    }
    updates.push(() => {
      const point = carriage.localToWorld(bearing.clone()).sub(v(...railStart));
      if (point.cross(line).length() > 0.007) throw Error('Carriage left the guide rail');
    });
  }
  if (cfg.kneeLever) {
    const pivotX = 0.235;
    const rest = spec.legs.shin[0],
      angle = rad(rest);
    // In the link's local frame the shin points straight down. The roller sits
    // against the anterior shin on extension, posterior lower leg on curls.
    const behind = cfg.kneeLever === 'extend' ? 0.073 : -0.074;
    const rotating = group(g),
      fixed = group(g);
    const leverLength = 0.338;
    tube(rotating, [pivotX, 0, 0], [pivotX, -leverLength, behind], 0.031, c.darkSteel);
    roller(rotating, [0, -leverLength, behind], 0.49, 0.058);
    hub(fixed, [pivotX, 0, 0], 0.073);
    const stackX = -0.35,
      stackZ = spec.trunk.pelvis[2] - 0.34;
    base(g, stackX, stackZ, 0.31, 0.25);
    const stack = group(g),
      pulleyY = 1.07;
    for (const s of [-1, 1])
      tube(g, [stackX + s * 0.086, 0.07, stackZ], [stackX + s * 0.086, pulleyY, stackZ], 0.014);
    for (let i = 0; i < 10; i++)
      block(
        i < 4 ? g : stack,
        [stackX, 0.106 + 0.029 * i, stackZ],
        [0.24, 0.026, 0.135],
        i < 4 ? c.rubber : c.darkSteel
      );
    hub(g, [stackX, pulleyY, stackZ], 0.043);
    const vertical = link(g, 0.006, c.darkSteel);
    const camLead = link(g, 0.006, c.darkSteel);
    let mount;
    updates.push((p) => {
      const { knee, ankle } = p.sides[1];
      const a = Math.atan2(ankle.z - knee.z, knee.y - ankle.y);
      const center = v(0, knee.y, knee.z);
      if (!mount) {
        mount = center.clone();
        tube(g, [pivotX, 0.09, knee.z], [pivotX, knee.y, knee.z], 0.034);
        base(g, pivotX, knee.z, 0.28, 0.15);
        // Independent side bearings leave the space between the knees clear.
        tube(g, [-0.285, knee.y, knee.z], [-0.207, knee.y, knee.z], 0.019, c.steel);
        tube(g, [-0.235, 0.09, knee.z], [-0.235, knee.y, knee.z], 0.03);
        base(g, -0.235, knee.z, 0.26, 0.15);
        tube(rotating, [-0.235, 0, 0], [-0.235, -leverLength, behind], 0.023, c.darkSteel);
        hub(g, [-0.285, knee.y, knee.z], 0.072);
        if (cfg.kneeLever === 'extend') {
          // Two return pulleys keep the cam cable below the seat on its way to the stack.
          const guideY = 0.26,
            radius = 0.032;
          const frontZ = knee.z - 0.072 - radius,
            rearZ = stackZ + 0.043 + radius;
          hub(g, [-0.285, guideY, frontZ], radius);
          hub(g, [stackX, guideY, rearZ], radius);
          camLead(v(-0.285, knee.y, frontZ + radius), v(-0.285, guideY, frontZ + radius));
          tube(
            g,
            [-0.285, guideY - radius, frontZ],
            [stackX, guideY - radius, rearZ],
            0.006,
            c.darkSteel
          );
          tube(
            g,
            [stackX, guideY, rearZ - radius],
            [stackX, pulleyY, rearZ - radius],
            0.006,
            c.darkSteel
          );
        } else {
          camLead(v(-0.285, knee.y + 0.071, knee.z), v(stackX, pulleyY, stackZ));
        }
      }
      if (center.distanceTo(mount) > 0.001) throw Error('Knee left the machine pivot');
      rotating.position.copy(center);
      fixed.position.copy(center);
      rotating.rotation.x = -a;
      stack.position.y = Math.abs(a - angle) * 0.094;
      vertical(v(stackX, 0.38 + stack.position.y, stackZ), v(stackX, pulleyY, stackZ));
    });
  }
  if (cfg.calf) {
    if (cfg.calf === 'standing') {
      const sled = group(g);
      for (const s of [-1, 1]) {
        const x = s * 0.235;
        base(g, x, -0.225, 0.17, 0.5);
        tube(g, [x, 0.06, -0.225], [x, 1.84, -0.225], 0.024, c.steel);
        tube(sled, [x, 0.37, -0.225], [x, 0.55, -0.225], 0.044, c.darkSteel);
        tube(sled, [x, 0.55, -0.225], [s * 0.15, 0.55, 0.06], 0.031);
        pad(sled, [s * 0.15, 0.552, -0.013], [0.115, 0.075, 0.225]);
        tube(sled, [s * 0.15, 0.55, 0.06], [x, 0.42, 0.19], 0.021, c.rubber);
        tube(sled, [x, 0.4, -0.225], [s * 0.34, 0.4, -0.225], 0.107, c.rubber);
      }
      updates.push((p) => {
        sled.position.y = p.pelvis.y;
        sled.position.z = p.pelvis.z;
      });
    } else {
      const pivot = v(0, 0.54, -0.17),
        lever = group(g);
      lever.position.copy(pivot);
      tube(lever, [0.363, 0, 0], [0.363, 0, 0.57], 0.032);
      tube(lever, [0, 0, 0.57], [0.363, 0, 0.57], 0.023);
      pad(lever, [0, 0.02, 0.57], [0.44, 0.077, 0.19]);
      tube(lever, [0.363, 0, 0.57], [0.48, 0, 0.57], 0.023);
      tube(lever, [0.39, 0, 0.57], [0.455, 0, 0.57], 0.103, c.rubber);
      base(g, 0.363, pivot.z, 0.165, 0.29);
      hub(g, [0.363, pivot.y, pivot.z]);
      tube(g, [0.363, 0.06, pivot.z], [0.363, pivot.y, pivot.z], 0.03);
      updates.push((p) => {
        const k = p.sides[1].knee;
        lever.rotation.x = -Math.asin((k.y + 0.08 - pivot.y) / 0.57);
      });
    }
  }
  return (p) => updates.forEach((f) => f(p));
}
