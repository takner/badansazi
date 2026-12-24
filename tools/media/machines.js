// Dimensions in metres. Rotating parts share pivots with the motion solver.
import { T, v, X, Y, Z, group, rod, block, palette as c, rad } from './geometry.js';
import { angleAt } from './movement.js';
import { lengths } from './rig.js';

const sides = [-1, 1];
function beam(parent, a, b, width = 0.062, color = c.frame) {
  const start = v(...a),
    end = v(...b);
  const part = block(parent, [0, 0, 0], [width, start.distanceTo(end), width], color);
  part.position.copy(start).lerp(end, 0.5);
  part.quaternion.setFromUnitVectors(Y, end.sub(start).normalize());
}
function horn(g, xyz, axis, r = 0.167) {
  const at = (d) => v(...xyz).addScaledVector(axis, d);
  rod(g, at(0), at(0.218), 0.021, c.steel);
  rod(g, at(0.053), at(0.115), r, c.rubber, 40);
  rod(g, at(0.114), at(0.121), r * 0.77, c.darkSteel, 40);
  rod(g, at(0.12), at(0.139), 0.04, c.steel);
}
function handle(parent, pos, axis, half = 0.09) {
  const h = group(parent);
  h.position.set(...pos);
  rod(h, axis.clone().multiplyScalar(-half), axis.clone().multiplyScalar(half), 0.019, c.rubber);
  return h;
}
function upright(g, x, z, top, base) {
  base(g, x, z, 0.135, 0.58);
  beam(g, [x, 0.06, z], [x, top, z], 0.076);
}

function presses(g, spec, handles, { base, hub, tube }) {
  const kind = spec.apparatus.machine,
    track = spec.arms.orbit;
  const [x, y, z] = track.pivot,
    [, dy, dz] = track.offset;
  const pull = kind === 'pull',
    chest = kind === 'chest';
  const post = chest ? -0.42 : z;
  const width = 0.58;
  beam(g, [-width, 0.14, post], [width, 0.14, post]);
  beam(g, [0, 0.14, post], [0, 0.14, 0.21]);
  const arms = sides.map((s, i) => {
    const outer = s * width,
      inner = s * x;
    upright(g, outer, post, y, base);
    if (chest) beam(g, [outer, y, post], [outer, y, z], 0.077);
    if (pull || chest) beam(g, [outer, 0.1, post + 0.27], [outer, 0.56, post], 0.05);
    if (pull) beam(g, [s * 0.21, 0.1, 0.296], [s * 0.21, 0.674, 0.296], 0.043);
    hub(g, [outer, y, z], 0.075);
    const lever = group(g);
    lever.position.set(outer, y, z);
    beam(lever, [0, 0, 0], [0, dy, dz], 0.073, c.darkSteel);
    // On the pulldown the plates rise behind the pivot as the hands descend.
    const at = pull ? [0, -dy * 0.48, -dz * 0.67] : [0, dy * 0.85, dz * 0.85];
    if (pull) beam(lever, [0, 0, 0], at, 0.073, c.darkSteel);
    horn(lever, at, v(s, 0, 0));
    tube(lever, [0, dy, dz], [inner - outer, dy, dz], 0.022, c.steel);
    handles[i] = handle(lever, [inner - outer, dy, dz], X);
    return lever;
  });
  return (p) => arms.forEach((a) => (a.rotation.x = angleAt(track.angle, p.t)));
}

function splitSmith(g, spec, handles, { base, tube }) {
  const [x, , z] = spec.arms.grip[0];
  beam(g, [-0.57, 1.62, z - 0.157], [0.57, 1.62, z - 0.157]);
  const slides = sides.map((s, i) => {
    const outer = s * 0.57;
    upright(g, outer, z - 0.157, 1.62, base);
    beam(g, [outer, 1.62, z - 0.157], [outer, 1.62, z]);
    tube(g, [outer, 0.07, z], [outer, 1.62, z], 0.023, c.steel);
    for (let y = 0.6; y < 1.55; y += 0.113)
      tube(g, [outer - 0.04, y, z - 0.157], [outer + 0.04, y, z - 0.157], 0.014, c.darkSteel);
    const slide = group(g);
    slide.position.set(outer, 0, z);
    tube(slide, [0, -0.088, 0], [0, 0.088, 0], 0.049, c.darkSteel);
    tube(slide, [0, 0, 0], [s * x - outer, 0, 0], 0.021, c.steel);
    horn(slide, [0, 0, 0], v(s, 0, 0), 0.144);
    handles[i] = handle(slide, [s * x - outer, 0, 0], X);
    return slide;
  });
  return (p) => slides.forEach((slide, i) => (slide.position.y = p.sides[i].grip.y));
}

function row(g, spec, handles, { base, hub, pad, tube }) {
  const track = spec.arms.orbit;
  const [x, y, z] = track.pivot,
    [, dy, dz] = track.offset;
  base(g, 0, z, 0.63, 0.2);
  base(g, 0, 0.37, 0.73, 0.19);
  beam(g, [0, 0.07, z], [0, y, z]);
  hub(g, [0, y, z]);
  const lever = group(g);
  lever.position.set(0, y, z);
  beam(lever, [0, 0, 0], [0, dy - 0.125, dz + 0.12], 0.072, c.darkSteel);
  horn(lever, [0, dy - 0.125, dz + 0.12], Z, 0.165);
  tube(lever, [-x, dy - 0.14, dz], [x, dy - 0.14, dz], 0.026, c.steel);
  for (const [i, s] of sides.entries()) {
    const w = s * 0.344;
    beam(g, [w, 0.063, z], [w, 0.063, 0.37]);
    pad(g, [s * 0.224, 0.077, -0.63], [0.269, 0.062, 0.375]);
    beam(g, [w, 0.08, -0.14], [s * 0.104, 0.685, 0.121]);
    beam(g, [w, 0.08, 0.38], [s * 0.104, 0.685, 0.121]);
    tube(lever, [s * x, dy - 0.14, dz], [s * x, dy, dz + 0.089], 0.022, c.steel);
    handles[i] = handle(lever, [s * x, dy, dz], Z);
  }
  return (p) => (lever.rotation.x = angleAt(track.angle, p.t));
}

function ezBar(g, spec, handles, { tube }) {
  const bar = group(g),
    half = 0.19 + lengths.upperArm * Math.sin(rad(spec.arms.flare[0]));
  tube(bar, [-0.088, 0, 0], [0.088, 0, 0], 0.016, c.steel);
  for (const [i, s] of sides.entries()) {
    const a = [s * (half - 0.067), -0.032, 0],
      b = [s * (half + 0.067), 0.032, 0];
    tube(bar, [s * 0.088, 0, 0], a, 0.016, c.steel);
    tube(bar, b, [s * 0.356, 0, 0], 0.016, c.steel);
    tube(bar, [s * 0.356, 0, 0], [s * 0.46, 0, 0], 0.02, c.steel);
    tube(bar, [s * 0.395, 0, 0], [s * 0.469, 0, 0], 0.102, c.rubber);
    tube(bar, [s * 0.469, 0, 0], [s * 0.477, 0, 0], 0.075, c.darkSteel);
    tube(bar, [s * 0.477, 0, 0], [s * 0.484, 0, 0], 0.03, c.steel);
    const h = handle(bar, [s * half, 0, 0], X, 0.077);
    h.rotation.z = s * Math.atan2(0.032, 0.067);
    handles[i] = h;
  }
  return (p) => bar.position.copy(p.sides[0].grip).lerp(p.sides[1].grip, 0.5);
}

function preacher(g, spec, handles, { base, hub, tube }) {
  const arms = sides.map((s, i) => {
    const x = s * 0.342;
    base(g, s * 0.404, 0.331, 0.146, 0.494);
    const pivot = group(g);
    const a = rad(spec.trunk.pitch[0]),
      b = rad(spec.arms.upper[0]);
    const y = spec.trunk.pelvis[1] + 0.5 * Math.cos(a) - lengths.upperArm * Math.cos(b);
    const z = 0.5 * Math.sin(a) + lengths.upperArm * Math.sin(b);
    beam(g, [x, 0.05, 0.331], [x, y, z]);
    hub(g, [x, y, z]);
    pivot.position.set(x, y, z);
    const length = lengths.elbowToGrip;
    beam(pivot, [0, 0, 0], [0, -length, 0], 0.048, c.darkSteel);
    horn(pivot, [0, -length * 0.8, 0], v(s, 0, 0), 0.13);
    tube(pivot, [0, -length, 0], [-s * 0.15, -length, 0], 0.016, c.steel);
    handles[i] = handle(pivot, [-s * 0.152, -length, 0], X);
    return pivot;
  });
  return (p) => arms.forEach((a) => (a.rotation.x = -angleAt(spec.arms.lower, p.t)));
}

function decline(g, spec, handles, { roller, tube, base }) {
  roller(g, [0, 0.761, 0.355], 0.418, 0.07);
  roller(g, [0, 0.582, 0.616], 0.424, 0.055);
  base(g, 0, 0.641, 0.457, 0.12);
  for (const s of sides) {
    tube(g, [s * 0.202, 0.06, 0.641], [s * 0.202, 0.582, 0.616], 0.025);
    tube(g, [s * 0.202, 0.582, 0.616], [s * 0.202, 0.761, 0.355], 0.025);
  }
  return () => {};
}

export function machine(g, spec, handles, tools) {
  const build = {
    assist: assistance,
    dip: assistance,
    squat,
    thrust,
    abduct: abduction,
    chest: presses,
    incline: presses,
    pull: presses,
    shoulder: presses,
    split: splitSmith,
    row,
    ez: ezBar,
    preacher,
    decline
  };
  return build[spec.apparatus.machine](g, spec, handles, tools);
}

// Selected plates and guide rods. Lift is measured from the parked stack.
function stack(g, z, height, { tube, base, hub, link }) {
  base(g, 0, z, 0.52, 0.31);
  const moving = group(g);
  for (const s of sides) {
    beam(g, [s * 0.207, 0.06, z], [s * 0.207, height, z], 0.051);
    tube(g, [s * 0.096, 0.07, z], [s * 0.096, height, z], 0.012, c.steel);
  }
  beam(g, [-0.22, height, z], [0.22, height, z]);
  hub(g, [0, height - 0.04, z]);
  for (let i = 0; i < 14; i++)
    block(
      i < 6 ? g : moving,
      [0, 0.109 + i * 0.034, z],
      [0.316, 0.029, 0.146],
      i < 6 ? c.rubber : c.darkSteel
    );
  const cable = link(g, 0.008, c.darkSteel);
  return (lift) => {
    if (lift < 0 || lift + 0.59 > height) throw Error('Stack overrun');
    moving.position.y = lift;
    cable(v(0, 0.565 + lift, z), v(0, height - 0.04, z));
  };
}

function assistance(g, spec, handles, tools) {
  const { base, tube, pad, link, hub } = tools;
  const dip = spec.apparatus.machine === 'dip';
  const counter = stack(g, 0.735, 2.38, tools);
  const slider = group(g),
    cord = link(g, 0.009, c.darkSteel);
  pad(slider, [0, -0.094, -0.093], [0.415, 0.085, 0.334]);
  beam(slider, [0, -0.164, -0.145], [0, -0.164, 0.418]);
  hub(g, [0, 2.34, 0.414]);
  tube(g, [0, 2.4, 0.414], [0, 2.4, 0.735], 0.009, c.darkSteel);
  for (const [i, s] of sides.entries()) {
    const x = s * 0.457;
    base(g, x, 0.15, 0.15, 1.35);
    beam(g, [x, 0.06, 0.48], [x, 2.38, 0.48], 0.076);
    beam(g, [x, 2.38, 0.48], [x, 2.28, 0.038]);
    beam(g, [x, 1.33, 0.48], [s * 0.285, 1.33, 0.26]);
    beam(g, [x, 0.07, 0.48], [s * 0.207, 0.07, 0.735]);
    tube(g, [s * 0.127, 0.055, 0.418], [s * 0.127, 2.33, 0.418], 0.017, c.steel);
    tube(slider, [s * 0.127, -0.254, 0.418], [s * 0.127, -0.083, 0.418], 0.036, c.darkSteel);
    tube(g, [x, 2.28, 0.038], [s * 0.192, 2.28, 0.038], 0.018, c.steel);
    const top = handle(g, [s * 0.306, 2.28, 0.038], X, 0.114);
    const rail = handle(g, [s * 0.285, 1.33, 0.035], Z, 0.244);
    pad(g, [s * 0.422, 0.317, 0.123], [0.216, 0.047, 0.36]);
    beam(g, [x, 0.07, 0.28], [x, 0.295, 0.22]);
    handles[i] = dip ? rail : top;
  }
  beam(g, [-0.47, 2.38, 0.471], [0.47, 2.38, 0.471]);
  beam(g, [0, 2.38, 0.471], [0, 2.38, 0.735]);
  beam(slider, [-0.13, -0.164, 0.418], [0.13, -0.164, 0.418]);
  return (p) => {
    const knee = p.sides[1].knee;
    slider.position.y = knee.y;
    if (Math.abs(knee.z) > 0.001) throw Error('Knee slid off carriage');
    cord(v(0, knee.y - 0.16, 0.418), v(0, 2.34, 0.418));
    counter(1.32 - knee.y);
  };
}

function squat(g, spec, handles, { pad, hub, base, tube }) {
  const sled = group(g);
  const pivot = v(...spec.trunk.pivot);
  const attach = pivot
    .clone()
    .sub(v(...spec.trunk.pelvis))
    .applyAxisAngle(X, -rad(spec.trunk.pitch[0]));
  pad(sled, [0, 0.223, -0.15], [0.381, 0.705, 0.077]);
  for (const [i, s] of sides.entries()) {
    const x = 0.345 * s;
    base(g, x, -0.478, 0.128, 2.12);
    beam(g, [x, 0.06, pivot.z], [x, pivot.y, pivot.z]);
    hub(g, [x, pivot.y, pivot.z], 0.096);
    beam(sled, [x, attach.y, attach.z], [x, 0.017, -0.197], 0.087, c.darkSteel);
    beam(sled, [x, 0.017, -0.197], [s * 0.12, 0.017, -0.197]);
    horn(sled, [x, 0.017, -0.197], v(s, 0, 0), 0.184);
    pad(sled, [s * 0.163, 0.581, -0.013], [0.138, 0.089, 0.255]);
    beam(sled, [s * 0.163, 0.404, -0.197], [s * 0.163, 0.584, -0.197]);
    beam(sled, [s * 0.163, 0.584, -0.197], [s * 0.163, 0.584, 0.106]);
    tube(sled, [s * 0.163, 0.584, 0.106], [s * 0.245, 0.446, 0.183], 0.022, c.steel);
    handles[i] = handle(sled, [s * 0.245, 0.446, 0.183], X, 0.068);
  }
  return (p) => {
    sled.position.copy(p.pelvis);
    sled.rotation.x = p.pitch;
    if (sled.localToWorld(attach.clone()).distanceTo(pivot) > 0.001) throw Error('Pivot drift');
  };
}

function thrust(g, spec, handles, { pad, hub, base, roller }) {
  const lever = group(g);
  pad(lever, [0, 0.448, -0.154], [0.375, 0.384, 0.08]);
  roller(lever, [0, 0.083, 0.172], 0.368, 0.067);
  const [, y, z] = spec.trunk.anchor;
  for (const [i, s] of sides.entries()) {
    const x = 0.435 * s;
    base(g, x, -0.225, 0.13, 1.034);
    beam(g, [x, 0.04, z], [x, y, z]);
    beam(g, [x, 0.057, z + 0.42], [x, y, z], 0.047);
    hub(g, [x, y, z], 0.078);
    beam(lever, [x, 0.404, -0.114], [x, 0.083, 0.172], 0.059, c.darkSteel);
    beam(lever, [x, 0.404, -0.114], [s * 0.166, 0.404, -0.114]);
    horn(lever, [x, 0.083, 0.172], v(s, 0, 0));
    handles[i] = handle(lever, [s * 0.245, 0.083, 0.172], X, 0.19);
  }
  return (p) => {
    lever.position.copy(p.pelvis);
    lever.rotation.x = p.pitch;
  };
}

function abduction(g, spec, handles, tools) {
  const { base, tube, pad, hub } = tools;
  const lift = stack(g, 0.924, 1.52, tools);
  hub(g, [0, 1.48, 0.808]);
  hub(g, [0, 0.195, 0.808]);
  tube(g, [0, 1.526, 0.924], [0, 1.526, 0.808], 0.008, c.darkSteel);
  tube(g, [0, 1.48, 0.761], [0, 0.195, 0.761], 0.008, c.darkSteel);
  tube(g, [0, 0.15, 0.808], [0, 0.15, 0], 0.008, c.darkSteel);
  beam(g, [0, 0.103, -0.16], [0, 0.103, 0.924]);
  const arms = sides.map((s, i) => {
    const x = 0.089 * s;
    const swing = group(g);
    swing.position.set(x, 0.56, 0);
    base(g, x, 0.095, 0.165, 0.392);
    tube(g, [x, 0.04, 0], [x, 0.29, 0], 0.039, c.steel);
    tube(swing, [0, -0.327, 0], [0, -0.192, 0], 0.056, c.darkSteel);
    beam(swing, [0, -0.27, 0], [s * 0.14, -0.27, 0.34]);
    beam(swing, [s * 0.14, -0.27, 0.43], [s * 0.14, -0.529, 0.43]);
    pad(swing, [0, -0.529, 0.486], [0.16, 0.044, 0.324]);
    beam(swing, [s * 0.14, -0.27, 0.34], [s * 0.14, -0.27, 0.43]);
    beam(swing, [s * 0.14, -0.529, 0.43], [0, -0.529, 0.43], 0.04);
    beam(swing, [s * 0.14, -0.27, 0.43], [s * 0.14, 0.008, 0.43]);
    pad(swing, [s * 0.096, 0, 0.407], [0.074, 0.23, 0.152]);
    handles[i] = handle(g, [s * 0.226, 0.526, -0.085], Z, 0.108);
    tube(g, [s * 0.226, 0.526, -0.18], [s * 0.137, 0.415, -0.056], 0.021);
    return swing;
  });
  return (p) => {
    lift(0.043 + 0.25 * p.t);
    arms.forEach((arm, i) => {
      arm.rotation.y = p.sides[i].side * angleAt(spec.legs.flare, p.t);
      const knee = arm.localToWorld(v(0, 0, 0.43));
      if (knee.distanceTo(p.sides[i].knee) > 0.001) throw Error('Knee pad drift');
      const sole = arm.worldToLocal(p.sides[i].ankle.clone());
      if (sole.distanceTo(v(0, -0.415, 0.43)) > 0.001) throw Error('Foot off support');
    });
  };
}
