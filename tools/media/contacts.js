// Geometric checks for the additional poses, alongside the shared handle,
// rail, fixed-length, loop and support checks in checks.js.
import { T, v, X, rad } from './geometry.js';

function separation(a, b, point) {
  return new T.Line3(a, b).closestPointToPoint(point, true, v()).distanceTo(point);
}

export function contacts(spec, p, kit) {
  const cfg = spec.apparatus;
  const head = v(0, 0.54, 0);
  if (p.spine) head.applyQuaternion(p.spine);
  head.y += 0.16;
  head.applyAxisAngle(X, p.pitch).add(p.pelvis);
  for (const [i, j] of p.sides.entries()) {
    const { shoulder, elbow, grip, hip, knee, ankle, footPitch } = j;
    const leg = i === 0 && spec.legs.left ? spec.legs.left : spec.legs;
    if (leg.mode === 'feet' && !leg.toePivot && !cfg.calfPlate && Math.abs(ankle.y - 0.092) > 1e-5)
      throw Error('Sole off ground');
    if (leg.mode === 'fk') {
      for (const z of [-0.075, 0.195]) {
        const sole = v(0, -0.092, z).applyAxisAngle(X, footPitch).add(ankle);
        if (sole.y < 0) throw Error('Moving foot below ground');
      }
    }
    // A supporting surface may touch the skin, never a bone centre line.
    for (const [center, size, pitch] of cfg.bench?.pads ?? []) {
      const half = v(...size).multiplyScalar(0.5);
      const box = new T.Box3(half.clone().negate(), half);
      const local = (point) =>
        point
          .clone()
          .sub(v(...center))
          .applyAxisAngle(X, -rad(pitch));
      for (const [a, b] of [
        [shoulder, elbow],
        [elbow, grip],
        [hip, knee],
        [knee, ankle]
      ]) {
        const from = local(a),
          to = local(b);
        const ray = new T.Ray(from, to.clone().sub(from).normalize());
        const hit = ray.intersectBox(box, v());
        if (hit && hit.distanceTo(from) <= from.distanceTo(to)) throw Error('Limb through pad');
      }
    }
    if (j.wrist && separation(hip, knee, elbow) > 0.135) throw Error('Forearm off thigh');
    if (spec.id === 'seated_concentration_curl' && i === 1 && separation(hip, knee, elbow) > 0.115)
      throw Error('Elbow off inner thigh');
    if (cfg.load !== 'bells' || !kit.handles[i]) continue;
    const db = kit.handles[i];
    for (const end of [-0.09, 0.09]) {
      const disc = db.localToWorld(kit.axis.clone().multiplyScalar(end));
      if (disc.y < 0.065 || disc.distanceTo(head) < 0.165)
        throw Error('Dumbbell hits ground or head');
      if (!cfg.single && disc.x * j.side < 0.065) throw Error('Dumbbells overlap');
      for (const other of p.sides) {
        if (
          separation(other.hip, other.knee, disc) < 0.145 ||
          separation(other.knee, other.ankle, disc) < 0.109
        )
          throw Error('Dumbbell hits leg');
      }
    }
  }
}
