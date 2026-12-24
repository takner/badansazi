import { station } from './stations.js';
import { RoundedBoxGeometry } from './node_modules/three/examples/jsm/geometries/RoundedBoxGeometry.js';
import { v, X, group, mesh, block, rod, palette as c, rad } from './geometry.js';

function cushion(parent, xyz, sizes) {
  const obj = mesh(parent, new RoundedBoxGeometry(...sizes, 3, 0.022), c.pad);
  obj.position.set(...xyz);
  return obj;
}
function beam(parent, a, b, width, color) {
  const obj = block(parent, [0, 0, 0], [width, a.distanceTo(b), width], color);
  obj.position.copy(a).lerp(b, 0.5);
  obj.quaternion.setFromUnitVectors(v(0, 1, 0), b.clone().sub(a).normalize());
}
function foot(parent, x, z, width, depth) {
  block(parent, [x, 0.032, z], [width, 0.064, depth], c.frame);
  const across = width > depth;
  for (const s of [-1, 1])
    block(
      parent,
      [
        x + (across ? s * (width / 2 - 0.018) : 0),
        0.032,
        z + (across ? 0 : s * (depth / 2 - 0.018))
      ],
      [across ? 0.04 : width + 0.004, 0.067, across ? depth + 0.004 : 0.04],
      c.rubber
    );
}
function press(scene, spec) {
  const { benchTop, barHalf, plateX } = spec.apparatus;
  const pad = cushion(scene, [0, benchTop - 0.044, -0.31], [0.3, 0.088, 1.19]);
  for (const z of [-0.71, 0.16]) {
    foot(scene, 0, z, 0.44, 0.063);
    block(scene, [0, benchTop / 2, z], [0.068, benchTop - 0.08, 0.075], c.frame);
  }
  block(scene, [0, benchTop - 0.108, -0.28], [0.07, 0.065, 1.04], c.frame);
  for (const s of [-1, 1]) {
    const x = s * 0.53,
      z = -0.83;
    foot(scene, x, z, 0.072, 0.47);
    block(scene, [x, 0.532, z], [0.054, 1.05, 0.054], c.frame);
    block(scene, [x, 1.018, z + 0.04], [0.064, 0.034, 0.112], c.darkSteel);
    block(scene, [x, 1.04, z + 0.091], [0.064, 0.062, 0.018], c.darkSteel);
    for (const y of [0.76, 0.83, 0.9, 0.97]) {
      rod(scene, v(x, y, z + 0.027), v(x, y, z + 0.029), 0.007, c.rubber, 12);
    }
  }
  beam(scene, v(-0.53, 0.14, -0.83), v(0.53, 0.14, -0.83), 0.045, c.frame);
  const bar = group(scene);
  rod(bar, v(-barHalf, 0, 0), v(barHalf, 0, 0), 0.014, c.steel);
  for (const s of [-1, 1]) {
    const axle = (x, r, width, color, n = 32) =>
      rod(bar, v(s * x - width / 2, 0, 0), v(s * x + width / 2, 0, 0), r, color, n);
    axle(0.77, 0.022, 0.29, c.steel);
    axle(0.634, 0.033, 0.025, c.darkSteel);
    axle(0.367, 0.015, 0.18, c.darkSteel);
    axle(plateX, 0.126, 0.045, c.rubber, 40);
    axle(plateX, 0.087, 0.055, c.pad, 40);
    axle(plateX, 0.035, 0.066, c.steel);
  }
  return {
    pad,
    handles: [bar, bar],
    axis: X,
    half: barHalf,
    update(p) {
      bar.position.copy(p.sides[0].grip);
      bar.position.x = 0;
    }
  };
}
function dumbbells(scene, spec) {
  const pivot = group(scene);
  pivot.position.set(...spec.trunk.pelvis);
  pivot.rotation.x = rad(spec.trunk.pitch[0]);
  const offset = spec.apparatus.padOffset;
  const pad = cushion(pivot, [0, 0.15, offset + 0.037], [0.28, 0.66, 0.074]);
  cushion(pivot, [0, -0.235, offset + 0.034], [0.285, 0.099, 0.066]);
  pivot.updateMatrixWorld();
  const anchor = (y) => pivot.localToWorld(v(0, y, offset + 0.09));
  const a = anchor(-0.18),
    b = anchor(0.39);
  for (const [z, to] of [
    [-0.355, a],
    [0.42, b]
  ]) {
    foot(scene, 0, z, 0.49, 0.066);
    beam(scene, v(0, 0.064, z), to, 0.057, c.frame);
  }
  beam(scene, a, b, 0.064, c.darkSteel);
  const handles = [-1, 1].map(() => {
    const dumbbell = group(scene);
    rod(dumbbell, v(0, 0, -0.134), v(0, 0, 0.134), 0.015, c.steel);
    for (const s of [-1, 1]) {
      rod(dumbbell, v(0, 0, s * 0.06), v(0, 0, s * 0.118), 0.066, c.rubber, 8);
      rod(dumbbell, v(0, 0, s * 0.117), v(0, 0, s * 0.122), 0.048, c.pad, 8);
      rod(dumbbell, v(0, 0, s * 0.122), v(0, 0, s * 0.125), 0.016, c.steel, 16);
    }
    return dumbbell;
  });
  return {
    pad,
    handles,
    axis: v(0, 0, 1),
    half: 0.06,
    update(p) {
      handles.forEach((h, i) => h.position.copy(p.sides[i].grip));
    }
  };
}
function overhead(scene, spec) {
  const y = spec.apparatus.barY;
  const bar = group(scene);
  bar.position.set(0, y, spec.apparatus.barZ);
  const span = spec.apparatus.barHalf;
  rod(bar, v(-span, 0, 0), v(span, 0, 0), 0.018, c.darkSteel);
  for (const s of [-1, 1]) {
    rod(bar, v(s * 0.176, 0, 0), v(s * 0.343, 0, 0), 0.0195, c.rubber);
    const x = s * span;
    const back = -0.085;
    block(scene, [x, y / 2, back], [0.053, y, 0.054], c.frame);
    foot(scene, x, back, 0.068, 0.53);
    block(scene, [x, y, back / 2], [0.056, 0.047, -back + 0.085], c.darkSteel);
    block(scene, [x, y - 0.015, back], [0.069, 0.081, 0.07], c.darkSteel);
  }

  return { handles: [bar, bar], axis: X, half: span, update() {} };
}
export function equipment(scene, spec) {
  if (spec.apparatus.kind === 'station') return station(scene, spec);
  return { press, dumbbells, overhead }[spec.apparatus.kind](scene, spec);
}
