// The top of the mat is the zero plane. The end bands give scale and
// distinguish the narrow, flexible mat from the upholstered gym benches.
import { T, v, X, mesh, rod, block, palette as c } from './geometry.js';
import { RoundedBoxGeometry } from './node_modules/three/examples/jsm/geometries/RoundedBoxGeometry.js';
import { evaluate } from './rig.js';
const teal = 0x426e79,
  piping = 0x72a3aa,
  linen = 0xf3eee0;

function arrow(g, start, end) {
  const a = v(...start),
    b = v(...end);
  const direction = b.clone().sub(a).normalize();
  rod(g, a, b.clone().addScaledVector(direction, -0.043), 0.012, c.muscle);
  const head = mesh(g, new T.ConeGeometry(0.04, 0.068, 24), c.muscle);
  head.quaternion.setFromUnitVectors(v(0, 1, 0), direction);
  head.position.copy(b).addScaledVector(direction, -0.034);
}
export function accessories(g, spec) {
  if (spec.id === 'chin_tuck') arrow(g, [0, 1.598, 0.47], [0, 1.598, 0.097]);
  if (spec.id === 'wall_slide')
    for (const s of [-1, 1]) arrow(g, [s * 0.475, 1.602, 0.242], [s * 0.475, 1.93, 0.242]);
  if (spec.id === 'scapular_squeeze')
    for (const s of [-1, 1]) arrow(g, [s * 0.401, 1.335, -0.198], [s * 0.166, 1.335, -0.198]);
  if (!spec.apparatus.mat) return;
  const [length, z, width = 0.746] = spec.apparatus.mat;
  const mat = mesh(g, new RoundedBoxGeometry(width, 0.022, length, 4, 0.011), teal);
  mat.position.set(0, -0.011, z);
  for (const s of [-1, 1]) {
    for (const d of [0.046, 0.062])
      block(g, [0, -0.0004, z + s * (length / 2 - d)], [width - 0.012, 0.0015, 0.006], piping);
  }
  const pose = evaluate(spec, 0),
    { knee, ankle, footPitch } = pose.sides[1];
  if (spec.id === 'quad_set') {
    const center = v(knee.x, 0.037, knee.z);
    const roll = (a, b, r, color) =>
      rod(
        g,
        center.clone().addScaledVector(X, a),
        center.clone().addScaledVector(X, b),
        r,
        color,
        36
      );
    roll(-0.117, 0.145, 0.037, linen);
    roll(0.145, 0.146, 0.028, piping);
    roll(0.146, 0.147, 0.021, linen);
    roll(0.105, 0.12, 0.038, piping);
  }
  if (spec.id === 'lying_hamstring_stretch') {
    // The folded towel wraps the ball of the foot. Each end passes
    // through the corresponding hand and drops a little beyond it.
    const over = (x, y, z) => v(x, y, z).applyAxisAngle(X, footPitch).add(ankle);
    const [a, b] = pose.sides.map((j) => j.grip);
    const points = [
      a.clone().add(v(0.06, -0.114, 0.04)),
      a,
      over(-0.077, -0.055, 0.114),
      over(-0.046, -0.102, 0.118),
      over(0.046, -0.102, 0.118),
      over(0.077, -0.055, 0.114),
      b,
      b.clone().add(v(-0.06, -0.114, 0.04))
    ];
    const curve = new T.CatmullRomCurve3(points);
    mesh(g, new T.TubeGeometry(curve, 96, 0.026, 18), linen);
    for (const t of [0.05, 0.95])
      rod(g, curve.getPoint(t - 0.01), curve.getPoint(t + 0.01), 0.027, piping);
  }
}

// Approximate soft tissue flattening under load, only on static figures.
// Check the uncompressed mesh first so a bad pose cannot be hidden.
export function matContacts(spec, parts) {
  const [length, center, width = 0.746] = spec.apparatus.mat;
  const contacts = [];
  const point = v();
  for (const part of parts)
    part.traverse((m) => {
      if (!m.isMesh) return;
      const inverse = m.matrixWorld.clone().invert();
      const positions = m.geometry.attributes.position;
      const patch = new T.Box3();
      for (let i = 0; i < positions.count; i++) {
        point.fromBufferAttribute(positions, i).applyMatrix4(m.matrixWorld);
        if (point.y > 0.016) continue;
        if (point.y < -0.025) throw Error('Excessive mat compression: ' + point.y);
        if (point.y <= 0.006) {
          if (Math.abs(point.z - center) > length / 2 || Math.abs(point.x) > width / 2)
            throw Error('Contact outside mat: ' + point.toArray());
          patch.expandByPoint(point);
        }
        point.y = 0.0006 + Math.max(0, point.y - 0.006) * 1.54;
        point.applyMatrix4(inverse);
        positions.setXYZ(i, point.x, point.y, point.z);
      }
      if (!patch.isEmpty()) {
        positions.needsUpdate = true;
        m.geometry.computeVertexNormals();
        contacts.push(patch);
      }
    });
  if (!contacts.length) throw Error('No support on mat');
  return contacts;
}
