// Selectorized fly arms, plate-loaded shoulder pads and linear Smith guides.
import { v, group, block, rod, palette as c } from './geometry.js';
import { angleAt } from './movement.js';
import { lengths } from './rig.js';

export function specialized(g, spec, handles, tools) {
  const cfg = spec.apparatus,
    { tube, base, pad, hub, link } = tools;
  const updates = [];
  if (cfg.smith) {
    const [span, z, h] = cfg.smith;
    const bar = handles[0];
    for (const s of [-1, 1]) {
      const x = s * span;
      base(g, x, z, 0.105, 0.57);
      tube(g, [x, 0.065, z], [x, h, z], 0.023, c.steel);
      block(g, [x, h / 2, z - 0.11], [0.067, h, 0.067], c.frame);
      tube(g, [x, h, z - 0.11], [x, h, z], 0.032);
      tube(bar, [x, -0.05, 0], [x, 0.05, 0], 0.042, c.darkSteel);
      for (let y = 0.54; y < h - 0.08; y += 0.13)
        tube(g, [x - 0.04, y, z - 0.11], [x + 0.04, y, z - 0.11], 0.015, c.steel);
    }
    block(g, [0, h, z - 0.105], [span * 2 + 0.07, 0.069, 0.067], c.frame);
    updates.push(() => {
      if (Math.abs(bar.position.z - z) > 0.001) throw Error('Bar left Smith guides');
    });
  }
  if (cfg.load === 'goblet') {
    const db = group(g);
    tube(db, [0, -0.19, 0], [0, 0, 0], 0.015, c.steel);
    for (const y of [-0.185, 0]) {
      rod(db, v(0, y - 0.034, 0), v(0, y + 0.034, 0), 0.074, c.rubber, 8);
      rod(db, v(0, y - 0.038, 0), v(0, y + 0.038, 0), 0.049, c.pad, 8);
    }
    updates.push((p) => {
      db.position.copy(p.sides[0].grip).lerp(p.sides[1].grip, 0.5);
      db.position.y += 0.024;
      for (const j of p.sides) {
        if (Math.abs(j.grip.x - db.position.x) > 0.075) throw Error('Goblet grip outside head');
      }
    });
  }
  if (cfg.lateral) {
    const y = spec.trunk.pelvis[1] + 0.5,
      z = spec.trunk.pelvis[2];
    for (const [i, s] of [-1, 1].entries()) {
      const x = 0.19 * s,
        rot = group(g);
      rot.position.set(x, y, z);
      base(g, x, -0.265, 0.26, 0.21);
      tube(g, [x, 0.07, -0.265], [x, y, -0.265], 0.032);
      tube(g, [x, y, -0.265], [x, y, z], 0.022, c.steel);
      tube(g, [x, y, -0.298], [x, y, -0.233], 0.064, c.darkSteel);
      tube(rot, [0, 0, -0.065], [s * 0.081, -0.252, -0.065], 0.027);
      tube(rot, [s * 0.074, -0.244, -0.075], [s * 0.074, -0.244, 0.075], 0.047, c.pad);
      const bent = angleAt(spec.arms.lower, 0);
      const endpoint = v(
        0,
        -lengths.upperArm - lengths.elbowToGrip * Math.cos(bent),
        lengths.elbowToGrip * Math.sin(bent)
      );
      tube(rot, [s * 0.078, -0.25, 0.05], [s * 0.078, endpoint.y, endpoint.z], 0.021, c.frame);
      const grip = group(rot);
      grip.position.copy(endpoint);
      tube(grip, [-0.08, 0, 0], [0.08, 0, 0], 0.016, c.rubber);
      handles[i] = grip;
      tube(rot, [s * 0.09, -0.25, -0.06], [s * 0.09, -0.25, -0.205], 0.019, c.steel);
      tube(rot, [s * 0.09, -0.25, -0.14], [s * 0.09, -0.25, -0.19], 0.084, c.rubber);
      updates.push((p) => (rot.rotation.z = s * angleAt(spec.arms.flare, p.t)));
    }
  }
  if (cfg.pecDeck) {
    const motion = spec.arms.orbit;
    const top = 1.69,
      stackZ = cfg.stackZ ?? 0.58,
      stack = group(g);
    base(g, 0, stackZ, 0.5, 0.24);
    for (const s of [-1, 1]) {
      tube(g, [s * 0.16, 0.07, stackZ], [s * 0.16, top, stackZ], 0.028);
      tube(g, [s * 0.09, 0.07, stackZ], [s * 0.09, top, stackZ], 0.012, c.steel);
    }
    block(g, [0, top, stackZ], [0.42, 0.06, 0.09], c.frame);
    for (let i = 0; i < 12; i++) {
      block(i < 4 ? g : stack, [0, 0.105 + 0.032 * i, stackZ], [0.273, 0.029, 0.145], c.darkSteel);
    }
    const cableTop = v(0, top - 0.047, stackZ);
    const vertical = link(g, 0.007, c.darkSteel);
    hub(g, cableTop.toArray(), 0.052);
    for (const [i, s] of [-1, 1].entries()) {
      const [x, y, z] = motion.pivot,
        pivot = v(s * x, top, z);
      tube(g, [s * 0.16, top, stackZ], pivot.toArray(), 0.032);
      const rot = group(g);
      rot.position.copy(pivot);
      rod(
        g,
        pivot.clone().add(v(0, -0.035, 0)),
        pivot.clone().add(v(0, 0.035, 0)),
        0.062,
        c.darkSteel
      );
      const offset = v(...motion.offset);
      offset.x *= s;
      const tip = v(offset.x, 0, offset.z);
      tube(rot, [0, 0, 0], tip.toArray(), 0.028);
      tip.y = y - top;
      tube(rot, [tip.x, 0, tip.z], tip.toArray(), 0.021, c.frame);
      const grip = group(rot);
      grip.position.copy(tip);
      tube(grip, [0, -0.084, 0], [0, 0.084, 0], 0.019, c.rubber);
      handles[i] = grip;
      link(g, 0.006, c.darkSteel)(cableTop, pivot.clone().add(v(0, 0.025, 0)));
      updates.push((p) => (rot.rotation.y = s * angleAt(motion.angle, p.t)));
    }
    updates.push((p) => {
      stack.position.y = Math.abs(angleAt(motion.angle, p.t) - angleAt(motion.angle, 0)) * 0.14;
      vertical(v(0, 0.471 + stack.position.y, stackZ), cableTop);
    });
  }
  return (p) => updates.forEach((fn) => fn(p));
}
