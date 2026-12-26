import { accessories } from './mat.js';
import { machine } from './machines.js';
import { specialized } from './specialized.js';
import { attachments } from './attachments.js';
// Equipment is built in the athlete's world coordinates. All dimensions are metres.
import { T, v, X, Y, Z, group, rod, mesh, block, palette as c, rad } from './geometry.js';
import { RoundedBoxGeometry } from './node_modules/three/examples/jsm/geometries/RoundedBoxGeometry.js';
import { angleAt } from './movement.js';

function tube(g, a, b, r = 0.026, material = c.frame) {
  return rod(g, v(...a), v(...b), r, material, 20);
}
function pad(g, center, size, pitch = 0) {
  const m = mesh(g, new RoundedBoxGeometry(...size, 3, 0.018), c.pad);
  m.position.set(...center);
  m.rotation.x = rad(pitch);
  return m;
}
function base(g, x, z, width = 0.48, depth = 0.1) {
  block(g, [x, 0.035, z], [width, 0.07, depth], c.frame);
  for (const side of [-1, 1])
    block(g, [x + side * (width / 2 - 0.015), 0.035, z], [0.035, 0.072, depth + 0.007], c.rubber);
}
function hub(g, pos, r = 0.054) {
  const [x, y, z] = pos;
  tube(g, [x - 0.022, y, z], [x + 0.022, y, z], r, c.darkSteel);
  tube(g, [x - 0.026, y, z], [x + 0.026, y, z], r * 0.4, c.steel);
}
function link(g, r, color) {
  const m = mesh(g, new T.CylinderGeometry(r, r, 1, 16), color);
  return (a, b) => {
    const d = b.clone().sub(a);
    m.scale.y = d.length();
    m.position.copy(a).lerp(b, 0.5);
    m.quaternion.setFromUnitVectors(Y, d.normalize());
  };
}
function bench(g, b) {
  for (const item of b.pads) pad(g, item[0], item[1], item[2]);
  for (const [x, z, y] of b.posts) {
    base(g, x, z, b.width ?? 0.46);
    block(g, [x, y / 2, z], [0.057, y, 0.064], c.frame);
  }
  for (const [a, end] of b.braces ?? []) tube(g, a, end, 0.028);
}
function bell(g, axis) {
  const db = group(g);
  function disc(radius, lo, hi, mat, n = 16) {
    rod(db, axis.clone().multiplyScalar(lo), axis.clone().multiplyScalar(hi), radius, mat, n);
  }
  disc(0.014, -0.13, 0.13, c.steel);
  for (const s of [-1, 1]) {
    disc(0.065, s * 0.06, s * 0.118, c.rubber, 8);
    disc(0.048, s * 0.118, s * 0.124, c.pad, 8);
    disc(0.016, s * 0.124, s * 0.127, c.steel);
  }
  return db;
}
function weightBar(g, half, plateRadius) {
  const bar = group(g);
  tube(bar, [-half, 0, 0], [half, 0, 0], 0.014, c.steel);
  for (const s of [-1, 1]) {
    const x = s * (half - 0.155);
    tube(bar, [x - 0.028, 0, 0], [x + 0.028, 0, 0], plateRadius, c.rubber);
    tube(bar, [x - 0.032, 0, 0], [x + 0.032, 0, 0], plateRadius * 0.65, c.pad);
    tube(bar, [x - 0.038, 0, 0], [x + 0.038, 0, 0], 0.033, c.steel);
  }
  return bar;
}
function rack(g, r) {
  const [width, height, z] = r;
  for (const s of [-1, 1]) {
    const x = s * width;
    block(g, [x, height / 2, z], [0.055, height, 0.058], c.frame);
    block(g, [x, 0.04, z], [0.085, 0.08, 0.54], c.darkSteel);
    block(g, [x, height - 0.1, z + 0.04], [0.065, 0.042, 0.12], c.darkSteel);
    for (let y = 0.65; y < height - 0.16; y += 0.12)
      tube(g, [x, y, z + 0.026], [x, y, z + 0.034], 0.008, c.rubber);
  }
  tube(g, [-width, 0.16, z], [width, 0.16, z], 0.035);
}
function pulley(g, point, ax) {
  const p = v(...point),
    axis = v(...ax).normalize();
  rod(
    g,
    p.clone().addScaledVector(axis, -0.018),
    p.clone().addScaledVector(axis, 0.018),
    0.061,
    c.rubber
  );
  rod(
    g,
    p.clone().addScaledVector(axis, -0.024),
    p.clone().addScaledVector(axis, 0.024),
    0.033,
    c.steel
  );
}
// Exposed guide rods, selected plates and a continuous line from the load to the outlet.
function cable(g, config, handles) {
  const [x, y, z] = config.outlet,
    [sx, sz] = config.stack,
    top = config.height;
  const axis = config.axis ?? [1, 0, 0];
  base(g, sx, sz, 0.49, 0.28);
  for (const side of [-1, 1]) {
    block(g, [sx + side * 0.186, top / 2, sz], [0.043, top, 0.05], c.frame);
    tube(g, [sx + side * 0.095, 0.1, sz], [sx + side * 0.095, top - 0.06, sz], 0.011, c.steel);
  }
  block(g, [sx, top, sz], [0.417, 0.064, 0.065], c.frame);
  const guide = v(x, top - 0.07, z);
  tube(g, [sx, top, sz], [x, top, z], 0.024, c.frame);
  if (top - y > 0.2) tube(g, [x - 0.045, 0.07, z], [x - 0.045, top, z], 0.023, c.frame);
  const entry = v(sx, top - 0.07, sz + 0.03),
    outlet = v(x, y, z);
  pulley(g, entry.toArray(), axis);
  pulley(g, config.outlet, axis);
  const redirect = link(g, 0.007, c.darkSteel);
  redirect(entry, guide);
  if (guide.distanceTo(outlet) > 0.032) {
    pulley(g, guide.toArray(), axis);
    link(g, 0.007, c.darkSteel)(guide, outlet);
  }
  const stack = group(g);
  for (let i = 0; i < 12; i++) {
    const active = i >= 5;
    block(
      active ? stack : g,
      [sx, 0.12 + 0.037 * i, sz],
      [0.289, 0.032, 0.158],
      active ? c.darkSteel : c.rubber
    );
  }
  block(stack, [sx + 0.09, 0.362, sz + 0.085], [0.04, 0.014, 0.027], c.trim);
  const lead = config.split ? null : link(g, 0.008, c.darkSteel),
    lift = link(g, 0.007, c.darkSteel);
  const rope = config.rope ? [link(g, 0.014, c.rubber), link(g, 0.014, c.rubber)] : [];
  if (config.rope)
    for (let k = 0; k < 2; k++) {
      const handle = group(g);
      tube(handle, [-0.042, 0, 0], [0.039, 0, 0], 0.014, c.rubber);
      tube(handle, [0.036, 0, 0], [0.064, 0, 0], 0.026, c.rubber);
      handles[k] = handle;
    }
  // One stack drives two shoulder-height outlets. The two leads stay
  // outside the arms and head even when the elbows are almost straight.
  const leads = [];
  if (config.split) {
    const span = config.split;
    tube(g, [-span, y, z], [span, y, z], 0.034);
    for (const [i, side] of [-1, 1].entries()) {
      const wheel = v((config.crossed ? -side : side) * span, y, z);
      pulley(g, wheel.toArray(), axis);
      const grip = group(g);
      tube(grip, [-0.079, 0, 0], [0.079, 0, 0], 0.018, c.rubber);
      handles[i] = grip;
      const line = link(g, 0.009, c.darkSteel);
      leads.push((p) => {
        grip.position.copy(p.sides[i].grip);
        const tip = grip.position.clone().add(v(side * 0.079, 0, 0));
        line(wheel, tip);
        return tip.distanceTo(wheel);
      });
    }
  }
  // Single stirrup with two taut sides, or a padded cuff around the working leg.
  const stirrup = config.single ? group(g) : null;
  const strap = config.cuff ? group(g) : null;
  const fork = stirrup ? [link(g, 0.006, c.steel), link(g, 0.006, c.steel)] : [];
  const handleAxis = config.vertical ? Y : config.cross ? Z : X;
  if (stirrup) {
    rod(
      stirrup,
      handleAxis.clone().multiplyScalar(-0.064),
      handleAxis.clone().multiplyScalar(0.064),
      0.016,
      c.rubber
    );
    handles[1] = stirrup;
  }
  if (strap) {
    const radius = config.cuff === 'knee' ? 0.068 : 0.044;
    tube(strap, [0, -0.036, 0], [0, 0.036, 0], radius, c.pad);
    tube(strap, [0, -0.009, 0], [0, 0.009, 0], radius + 0.004, c.steel);
  }
  let rest;
  return (p) => {
    const [a, b] = p.sides.map((j) => j.grip);
    const mid = a.clone().lerp(b, 0.5);
    let end = config.sideHandle ? mid.clone().add(v(-0.074, 0, 0)) : mid;
    if (stirrup) {
      stirrup.position.copy(b);
      const line = outlet.clone().sub(b);
      const offset = line.addScaledVector(handleAxis, -line.dot(handleAxis)).normalize();
      end = b.clone().addScaledVector(offset, 0.109);
      fork.forEach((f, k) => f(b.clone().addScaledVector(handleAxis, k ? 0.064 : -0.064), end));
    }
    if (strap) {
      const { knee, ankle } = p.sides[1];
      const kneeBand = config.cuff === 'knee';
      strap.position.copy(ankle).lerp(knee, kneeBand ? 1 : 0.15);
      strap.quaternion.setFromUnitVectors(Y, knee.clone().sub(ankle).normalize());
      end = strap.position.clone();
    }
    if (config.rope) {
      const half = a.distanceTo(b) / 2;
      if (half >= config.rope) throw Error('Rope spread exceeds branch length');
      const normal = b.clone().sub(a).normalize();
      const pull = outlet.clone().sub(mid);
      pull.addScaledVector(normal, -pull.dot(normal)).normalize();
      end = mid.clone().addScaledVector(pull, Math.sqrt(config.rope ** 2 - half ** 2));
      rope[0](end, a);
      rope[1](end, b);
      [a, b].forEach((grip, k) => {
        handles[k].position.copy(grip);
        handles[k].quaternion.setFromUnitVectors(X, grip.clone().sub(end).normalize());
        if (Math.abs(grip.distanceTo(end) - config.rope) > 1e-6) throw Error('Rope length changed');
      });
    }
    const length = leads.length
      ? leads.reduce((sum, branch) => sum + branch(p), 0) / 2
      : end.distanceTo(outlet);
    if (rest === undefined) rest = length;
    stack.position.y = (config.preload ?? 0.04) + length - rest;
    if (stack.position.y < -0.001 || 0.55 + stack.position.y >= entry.y)
      throw Error('Stack beyond guides');
    if (!leads.length) lead(outlet, end);
    lift(v(sx, 0.55 + stack.position.y, sz), entry);
  };
}
function roller(g, center, width, radius) {
  const [x, y, z] = center;
  tube(g, [x - width / 2, y, z], [x + width / 2, y, z], radius, c.pad);
}
export function station(scene, spec) {
  // Allow equipment-only corrections without editing approved pose files.
  if (spec.station) spec = { ...spec, apparatus: { ...spec.apparatus, ...spec.station } };
  const cfg = spec.apparatus,
    fixed = group(scene),
    update = [];
  const axis = cfg.gripAxis === 'z' ? Z : cfg.gripAxis === 'y' ? Y : X,
    handles = [null, null];
  if (spec.kind) accessories(fixed, spec);
  if (cfg.post) {
    const [x, z, height] = cfg.post;
    base(fixed, x, z, 0.235, 0.245);
    tube(fixed, [x, 0.065, z], [x, height, z], 0.032, c.steel);
    tube(fixed, [x, height - 0.023, z], [x, height, z], 0.034, c.rubber);
    tube(fixed, [x, 0.06, z], [x, 0.14, z], 0.046, c.darkSteel);
  }
  if (cfg.wall) {
    const [x, z, width, depth, height = 1.74] = cfg.wall;
    block(fixed, [x, height / 2, z], [width, height, depth], c.frame);
    block(fixed, [x, 0.045, z], [width + 0.02, 0.09, depth + 0.02], c.darkSteel);
  }
  if (cfg.bench) bench(fixed, cfg.bench);
  if (cfg.machine)
    update.push(machine(fixed, spec, handles, { base, hub, pad, tube, roller, link }));
  if (cfg.rack) rack(fixed, cfg.rack);
  for (const [a, b, r] of cfg.braces ?? []) tube(fixed, a, b, r);
  for (const [center, size, angle] of cfg.pads ?? []) pad(fixed, center, size, angle);
  for (const [center, width, r] of cfg.rollers ?? []) roller(fixed, center, width, r);
  for (const xyz of cfg.bases ?? []) base(fixed, ...xyz);
  if (cfg.cable) update.push(cable(fixed, cfg.cable, handles));
  if (cfg.fixedGrips) {
    const [x, y, z] = spec.arms.grip[0];
    for (const [i, sign] of [-1, 1].entries()) {
      const grip = group(fixed);
      grip.position.set(sign * x, y, z);
      tube(grip, [0, 0, -0.084], [0, 0, 0.084], 0.019, c.rubber);
      tube(grip, [0, 0, -0.084], [-sign * 0.092, -0.065, -0.084], 0.018, c.frame);
      handles[i] = grip;
    }
  }
  if (cfg.load === 'bells') {
    for (const k of cfg.single ? [1] : [0, 1]) {
      handles[k] = bell(fixed, axis);
      if (cfg.light) handles[k].scale.setScalar(0.78);
      update.push((p) => {
        const { grip, elbow } = p.sides[k];
        handles[k].position.copy(grip);
        if (cfg.rotateBell) {
          const along = grip.clone().sub(elbow).cross(X).normalize();
          handles[k].quaternion.setFromUnitVectors(Z, along);
        }
      });
    }
  }
  if (cfg.load === 'bar' || cfg.load === 'handle' || cfg.load === 'fixedBar') {
    const half = cfg.half ?? 0.85;
    const bar = cfg.load === 'bar' ? weightBar(fixed, half, cfg.plate ?? 0.165) : group(fixed);
    if (cfg.load !== 'bar')
      tube(
        bar,
        [-half, 0, 0],
        [half, 0, 0],
        cfg.load === 'fixedBar' ? 0.021 : 0.014,
        cfg.load === 'fixedBar' ? c.darkSteel : c.steel
      );
    if (cfg.fixed) bar.position.set(...cfg.fixed);
    else
      update.push((p) => {
        bar.position.copy(p.sides[0].grip).lerp(p.sides[1].grip, 0.5);
        if (spec.trunk.spine)
          bar.quaternion.setFromUnitVectors(
            X,
            p.sides[1].grip.clone().sub(p.sides[0].grip).normalize()
          );
      });
    handles.fill(bar);
  }
  if (cfg.load === 'parallel') {
    for (const [i, s] of [-1, 1].entries()) {
      const [x, y, z] = cfg.grips,
        g = group(fixed);
      g.position.set(s * x, y, z);
      tube(g, [0, 0, -0.3], [0, 0, 0.28], 0.024, c.rubber);
      handles[i] = g;
    }
  }
  if (cfg.rocker) {
    const motion = spec.arms.orbit;
    for (const [i, s] of [-1, 1].entries()) {
      const pivot = v(...motion.pivot);
      pivot.x *= s;
      const rot = group(fixed);
      rot.position.copy(pivot);
      const offset = v(...motion.offset);
      offset.x *= s;
      tube(rot, [0, 0, 0], offset.toArray(), 0.027, c.darkSteel);
      const h = group(rot);
      h.position.copy(offset);
      rod(
        h,
        axis.clone().multiplyScalar(-0.09),
        axis.clone().multiplyScalar(0.09),
        0.019,
        c.rubber
      );
      handles[i] = h;
      const plateArm = offset
        .clone()
        .multiplyScalar(0.6)
        .add(v(s * 0.095, 0, 0));
      tube(rot, [0, 0, 0], plateArm.toArray(), 0.024, c.frame);
      rod(rot, plateArm.clone(), plateArm.clone().add(v(s * 0.067, 0, 0)), 0.106, c.rubber);
      hub(fixed, pivot.toArray());
      const postZ = cfg.mountZ ?? pivot.z;
      base(fixed, pivot.x, postZ, 0.28);
      tube(fixed, [pivot.x, 0.06, postZ], [pivot.x, pivot.y, postZ], 0.033);
      if (cfg.mountZ !== undefined) tube(fixed, [pivot.x, pivot.y, postZ], pivot.toArray(), 0.03);
      const spin = v(...motion.axis);
      spin.y *= s;
      spin.z *= s;
      update.push((p) => rot.quaternion.setFromAxisAngle(spin, angleAt(motion.angle, p.t)));
    }
  }
  update.push(specialized(fixed, spec, handles, { tube, base, pad, hub, link }));
  update.push(attachments(fixed, spec, { pad, base, tube, link, hub, roller }));
  return {
    handles,
    axis,
    half: cfg.half ?? (cfg.rocker ? 0.09 : 2),
    update(p) {
      for (const f of update) f(p);
    }
  };
}
