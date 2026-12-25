import * as T from './node_modules/three/build/three.module.js';

export { T };
export const v = (x, y, z) => new T.Vector3(x, y, z);
export const rad = T.MathUtils.degToRad;
export const X = v(1, 0, 0),
  Y = v(0, 1, 0),
  Z = v(0, 0, 1);
export const palette = {
  skin: 0xb2bfce,
  trim: 0x697a8e,
  shoe: 0x76899e,
  sole: 0x4a596c,
  muscle: 0xffb000,
  helper: 0xffdfa0,
  pad: 0x394757,
  frame: 0x76889d,
  rubber: 0x374350,
  steel: 0x9cabba,
  darkSteel: 0x56687c
};
const materials = new Map();
const sphere = new T.SphereGeometry(1, 28, 20);
const box = new T.BoxGeometry(1, 1, 1);
export function mesh(parent, geometry, color) {
  if (!materials.has(color))
    materials.set(
      color,
      new T.MeshStandardMaterial({
        color,
        roughness: 0.92,
        emissive: color === palette.muscle ? 0x744200 : 0,
        metalness: color === palette.steel ? 0.35 : 0,
        side: T.DoubleSide
      })
    );
  const m = new T.Mesh(geometry, materials.get(color));
  parent.add(m);
  return m;
}
export function group(parent) {
  const g = new T.Group();
  parent.add(g);
  return g;
}
export function oval(parent, position, scale, color) {
  const m = mesh(parent, sphere, color);
  m.position.set(...position);
  m.scale.set(...scale);
  return m;
}
export function block(parent, position, size, color) {
  const m = mesh(parent, box, color);
  m.position.set(...position);
  m.scale.set(...size);
  return m;
}
export function segment(object, a, b) {
  object.position.copy(a);
  object.quaternion.setFromUnitVectors(Y, b.clone().sub(a).normalize());
}
export function rod(parent, a, b, radius, color, sides = 24) {
  const m = mesh(parent, new T.CylinderGeometry(radius, radius, a.distanceTo(b), sides), color);
  segment(m, a, b);
  m.position.lerp(b, 0.5);
  return m;
}
export function path(parent, points, radius, color) {
  const curve = new T.CatmullRomCurve3(points.map((p) => v(...p)));
  return mesh(parent, new T.TubeGeometry(curve, 14, radius, 8, false), color);
}

// Cross sections [height, half width, half depth, forward offset], joined around Y.
// Shared vertices keep the outline smooth, including the angular seam.
export function loft(parent, rings, color, sides = 40) {
  const points = [],
    indices = [];
  rings.forEach(([y, width, depth, offset = 0], i) => {
    for (let j = 0; j < sides; j++) {
      const angle = (j * 2 * Math.PI) / sides;
      points.push(width * Math.sin(angle), y, offset + depth * Math.cos(angle));
      if (!i) continue;
      const a = (i - 1) * sides + j,
        b = (i - 1) * sides + ((j + 1) % sides);
      indices.push(a, b, a + sides, b, b + sides, a + sides);
    }
  });
  for (let j = 1; j < sides - 1; j++) {
    const base = (rings.length - 1) * sides;
    indices.push(0, j + 1, j, base, base + j, base + j + 1);
  }
  return surface(parent, points, indices, color);
}
export function surface(parent, points, indices, color) {
  const g = new T.BufferGeometry();
  g.setAttribute('position', new T.Float32BufferAttribute(points, 3));
  g.setIndex(indices);
  g.computeVertexNormals();
  return mesh(parent, g, color);
}
