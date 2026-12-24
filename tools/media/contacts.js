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
    if (
      leg.mode === 'feet' &&
      !leg.toePivot &&
      !cfg.calfPlate &&
      Math.abs(ankle.y - (leg.supportHeight ?? 0) - 0.092) > 1e-5
    )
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

// Test equipment independently of the athlete mesh. Leave room for the hand
// enclosing a handle or rope and the loaded leg inside a cuff.
export function checkClearance(spec, pose, equipment, figure) {
  const cable = spec.apparatus.cable;
  for (const [i, j] of pose.sides.entries()) {
    // With +Z forward, the lower leg folds back about +X.
    const thigh = j.knee.clone().sub(j.hip);
    const shin = j.ankle.clone().sub(j.knee);
    if (thigh.cross(shin).x < -1e-6) throw Error('Reversed knee bend');
    // Sample inside the sole, below ankle cuffs and foot restraints.
    // Calf raises flex the toe box, so only sample their rigid heel.
    const foot = figure.limbs[i].foot;
    const down = v(0, -1, 0).applyQuaternion(foot.quaternion);
    const depths =
      spec.legs.toePivot || spec.apparatus.calfPlate ? [-0.03] : [-0.03, 0.02, 0.09, 0.16];
    for (const x of [-0.033, 0, 0.033])
      for (const z of depths) {
        const from = foot.localToWorld(v(x, -0.033, z));
        const ray = new T.Raycaster(from, down, 0, 0.053);
        if (ray.intersectObjects(equipment, true).length) throw Error('Equipment inside sole');
      }
    if (spec.kneeClearance) {
      const bar = j.grip.clone().setX(0);
      const knee = j.knee.clone().setX(0);
      for (const point of [j.hip, j.ankle])
        if (separation(point.clone().setX(0), knee, bar) < 0.064)
          throw Error('Deadlift bar touches leg');
    }
    const cuff = j.side > 0 && cable?.cuff;
    const knee = cuff === 'knee' ? 0.08 : 0.014;
    const segments = [
      ['arm', j.shoulder, j.elbow, 0.012, 0.018],
      ['forearm', j.elbow, j.grip, 0.018, cable ? 0.08 : 0.045],
      ['thigh', j.hip, j.knee, 0.01, knee],
      ['shin', j.knee, j.ankle, knee, cuff === 'ankle' ? 0.1 : 0.02]
    ];
    for (const [name, a, b, from, to] of segments) {
      const ray = new T.Raycaster(a, b.clone().sub(a).normalize(), from, a.distanceTo(b) - to);
      if (ray.intersectObjects(equipment, true).length)
        throw Error(name + ' through equipment at ' + pose.t);
    }
  }
}

// Keep the three single-joint actions distinct throughout the lift and return.
export function checkAction(spec, p) {
  const { shoulder, elbow, grip } = p.sides[1];
  const upper = elbow.clone().sub(shoulder),
    fore = grip.clone().sub(elbow);
  const bend = upper.angleTo(fore);
  if (spec.id === 'cable_external_rotation') {
    if (
      Math.abs(bend - Math.PI / 2) > 0.001 ||
      Math.hypot(upper.x, upper.z) > 0.001 ||
      Math.abs(grip.y - spec.apparatus.cable.outlet[1]) > 0.001
    )
      throw Error('Elbow or pulley off axis');
    if ((p.t === 0 && fore.x >= 0) || (p.t === 1 && fore.x <= 0))
      throw Error('Wrong rotation direction');
  }
  if (spec.id === 'high_to_low_cable_fly') {
    if (bend < rad(10) || bend > rad(25)) throw Error('Fly elbow bend');
    if (p.t === 1 && (grip.y > shoulder.y - 0.31 || grip.z < 0.35 || grip.x > 0.09))
      throw Error('Missing downward sweep');
  }
  if (spec.id === 'incline_bench_y_raise') {
    if (bend > rad(6)) throw Error('Bent Y raise arm');
    if (p.t === 1 && (grip.x < 0.52 || grip.y < shoulder.y + 0.28 || grip.z < shoulder.z + 0.31))
      throw Error('Y raise reach');
  }
}
