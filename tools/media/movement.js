// Angles run from the downward vertical towards +Z. Positions are metres.
import { T, v, X, Y, Z, rad } from './geometry.js';
import { joint, lengths, local } from './rig.js';

export const handLength = 0.069;
export const angleAt = (pair, t) => rad(pair[0] + (pair[1] - pair[0]) * t);
function point(keys, t) {
  return v(...keys[0]).lerp(v(...keys[1]), t);
}
function mirror(a, side) {
  a.x *= side;
  return a;
}
function direction(angles, spread, t, side) {
  const a = angleAt(angles, t),
    b = side * angleAt(spread ?? [0, 0], t);
  return v(Math.sin(b), -Math.cos(b) * Math.cos(a), Math.cos(b) * Math.sin(a));
}
export function orbit(track, t, side) {
  const axis = v(...track.axis);
  const offset = v(...track.offset).applyAxisAngle(axis, angleAt(track.angle, t));
  return mirror(offset.add(v(...track.pivot)), side);
}
export function movement(spec, t, phase) {
  const root = {
    pelvis: point(spec.trunk.path ?? [spec.trunk.pelvis, spec.trunk.pelvis], t),
    pitch: angleAt(spec.trunk.pitch, t),
    sides: [],
    t
  };
  // A rigid back support constrains the pelvis to an arc. For the hip
  // thrust the anchor is behind the shoulder blades, for V squats below the sled.
  if (spec.trunk.anchor) {
    root.pelvis = v(...spec.trunk.anchor).sub(v(0, 0.404, -0.114).applyAxisAngle(X, root.pitch));
  }
  if (spec.trunk.pivot) {
    const pivot = v(...spec.trunk.pivot);
    root.pelvis
      .sub(pivot)
      .applyAxisAngle(X, root.pitch - rad(spec.trunk.pitch[0]))
      .add(pivot);
  }
  if (spec.trunk.spine) {
    const { curl, twist, tilt } = spec.trunk.spine;
    root.spine = new T.Quaternion().setFromEuler(
      new T.Euler(
        angleAt(curl ?? [0, 0], t),
        angleAt(twist ?? [0, 0], t),
        angleAt(tilt ?? [0, 0], t)
      )
    );
  }
  root.shrug = (spec.arms.shrug ?? 0) * t;
  // Keep the load over mid-foot. Lead with knee extension while the
  // ascending bar passes the shins, then finish the hinge. Both endpoints
  // are the original ones. The arms stay straight throughout.
  if (spec.kneeClearance) {
    const lift = 4 * t * (1 - t);
    root.pelvis.y += spec.kneeClearance.rise * lift;
    const curve = spec.kneeClearance.pitch;
    const step = t * (curve.length - 1),
      index = Math.min(curve.length - 2, Math.floor(step));
    root.pitch = rad(T.MathUtils.lerp(curve[index], curve[index + 1], step - index));
    const angle = spec.arms.upper.map((a) => a + spec.kneeClearance.arm * lift);
    spec = { ...spec, arms: { ...spec.arms, upper: angle, lower: angle } };
  }
  // A deadlift keeps straight arms and the bar over the mid-foot as the hips extend.
  if (spec.trunk.barZ !== undefined) {
    const arm = spec.arms;
    root.pelvis.z =
      spec.trunk.barZ -
      0.5 * Math.sin(root.pitch) -
      lengths.upperArm * direction(arm.upper, arm.flare, t, 1).z -
      lengths.elbowToGrip * direction(arm.lower, arm.lowerFlare, t, 1).z;
  }
  for (const side of [-1, 1]) {
    const arm = side < 0 && spec.arms.left ? spec.arms.left : spec.arms;
    const leg = side < 0 && spec.legs.left ? spec.legs.left : spec.legs;
    const roll = rad(spec.trunk.roll ?? 0);
    const hip = roll
      ? v(side * 0.089, 0, 0)
          .applyAxisAngle(Y, roll)
          .applyAxisAngle(X, root.pitch)
          .add(root.pelvis)
      : local(root, side * 0.089, 0, 0);
    const onChest = (pt) => {
      if (root.spine) {
        pt.y -= 0.16;
        pt.applyQuaternion(root.spine);
        pt.y += 0.16;
      }
      if (roll) pt.applyAxisAngle(Y, roll);
      return pt.applyAxisAngle(X, root.pitch).add(root.pelvis);
    };
    const shoulder = onChest(v(side * 0.19, 0.5 + root.shrug, 0));
    let grip, elbow, knee, ankle;
    let wrist;
    if (arm.mode === 'fly') {
      const spread = angleAt(arm.spread, t);
      const ray = (a) => v(side * Math.sin(a), Math.cos(a), 0).applyAxisAngle(X, rad(arm.tilt));
      elbow = shoulder.clone().addScaledVector(ray(spread), lengths.upperArm);
      grip = elbow.clone().addScaledVector(ray(spread - rad(arm.bend)), lengths.elbowToGrip);
    } else if (arm.mode === 'roll') {
      const lift = side * angleAt(arm.flare, t),
        bend = angleAt(arm.lower, t);
      elbow = shoulder
        .clone()
        .addScaledVector(v(0, -1, 0).applyAxisAngle(Z, lift), lengths.upperArm);
      grip = elbow
        .clone()
        .addScaledVector(
          v(0, -Math.cos(bend), Math.sin(bend)).applyAxisAngle(Z, lift),
          lengths.elbowToGrip
        );
    } else if (arm.mode === 'fk') {
      elbow = shoulder
        .clone()
        .addScaledVector(direction(arm.upper, arm.flare, t, side), lengths.upperArm);
      grip = elbow
        .clone()
        .addScaledVector(direction(arm.lower, arm.lowerFlare, t, side), lengths.elbowToGrip);
    } else {
      if (arm.orbit) grip = orbit(arm.orbit, t, side);
      else {
        grip = mirror(point(arm.grip, t), side);
        if (arm.space === 'trunk') grip = onChest(grip);
        if (arm.space === 'shoulder') grip.add(shoulder);
      }
      elbow = joint(
        shoulder,
        grip,
        mirror(v(...arm.pole), side),
        lengths.upperArm,
        lengths.elbowToGrip
      );
    }
    if (arm.wrist) {
      const forearm = grip.clone().sub(elbow).normalize();
      wrist = elbow.clone().addScaledVector(forearm, lengths.elbowToGrip - handLength);
      grip = wrist
        .clone()
        .addScaledVector(forearm.applyAxisAngle(X, angleAt(arm.wrist, t)), handLength);
    }
    let footPitch = angleAt(leg.shoe ?? [0, 0], t);
    if (leg.mode === 'lateral') {
      const along = (dir, length) =>
        v(...dir)
          .normalize()
          .multiplyScalar(length);
      knee = hip.clone().add(along(leg.upper, lengths.thigh));
      ankle = knee.clone().add(along(leg.lower, lengths.shin));
    } else if (leg.mode === 'fk') {
      knee = hip.clone().addScaledVector(direction(leg.thigh, leg.flare, t, side), lengths.thigh);
      ankle = knee
        .clone()
        .addScaledVector(direction(leg.shin, leg.lowerFlare, t, side), lengths.shin);
      if (leg.followShin) footPitch -= angleAt(leg.shin, t);
    } else {
      ankle = mirror(point(leg.feet, t), side);
      if (leg.stride) {
        // Alternating stance and swing for a short walking stride.
        const cycle = 2 * Math.PI * phase;
        ankle.z *= side;
        ankle.y += leg.stride * Math.max(0, side * Math.sin(cycle)) ** 2;
      }
      if (leg.stepClearance) {
        const [start, end] = leg.feet;
        ankle.y =
          T.MathUtils.lerp(start[1], end[1], T.MathUtils.smoothstep(t, 0, 0.62)) +
          leg.stepClearance * Math.sin(Math.PI * t);
        ankle.z = T.MathUtils.lerp(start[2], end[2], T.MathUtils.smoothstep(t, 0.62, 0.98));
      }
      if (leg.toePivot) {
        const toe = v(0, -0.092, 0.14);
        ankle.add(toe).sub(toe.clone().applyAxisAngle(X, footPitch));
      }
      knee = joint(hip, ankle, mirror(v(...leg.pole), side), lengths.thigh, lengths.shin);
    }
    root.sides.push({ side, hip, knee, ankle, footPitch, shoulder, elbow, wrist, grip });
  }
  return root;
}
