// Static endpoints in the same metre / degree coordinates as the animated rig.
// X is mirrored for the left arm and leg. Hand normals are world directions.
const fixed = (value) => [value, value];

function arm(upper, lower, flare = 0, lowerFlare = flare, open = [1, 0, 0], fingers) {
  return {
    mode: 'fk',
    upper: fixed(upper),
    lower: fixed(lower),
    flare: fixed(flare),
    lowerFlare: fixed(lowerFlare),
    open,
    fingers
  };
}
function reach(grip, pole = [0.4, -1, 0], open, fingers) {
  return { mode: 'reach', grip: fixed(grip), pole, open, fingers, vertical: !open };
}
function foot(x = 0.14, z = 0, y = 0.092, pitch = 0) {
  return { mode: 'feet', feet: fixed([x, y, z]), pole: [0.05, 0, 1], shoe: fixed(pitch) };
}
function leg(thigh, shin, shoe = 0) {
  return { mode: 'fk', thigh: fixed(thigh), shin: fixed(shin), shoe: fixed(shoe) };
}
function bench(z) {
  return {
    bench: {
      pads: [[[0, 0.412, z], [0.81, 0.08, 0.344], 0]],
      posts: [
        [-0.27, z, 0.39],
        [0.27, z, 0.39]
      ],
      width: 0.25
    }
  };
}
function hold(id, targets, direction, right, left, options = {}) {
  const {
    pelvis = [0, 0.923, 0],
    pitch = 0,
    spine,
    neckTilt,
    feet = foot(),
    other = foot(),
    support = {},
    bilateral = false,
    kind = 'STRETCH'
  } = options;
  return {
    id,
    kind,
    targets,
    unilateral: !bilateral,
    rig: 'articulated',
    size: [320, 320],
    turn: 0.5,
    camera: { direction, target: [0, 0.9, 0], height: 2, fit: true },
    trunk: { pelvis, pitch: fixed(pitch), spine, neckTilt },
    arms: { ...right, left },
    legs: { ...feet, left: other },
    apparatus: { kind: 'station', single: !bilateral, ...support }
  };
}
const rest = arm(0, 8, 10, 2);
function wrist(id, sign) {
  const out = arm(88, 92, -18, -18, [0, 1, 0]);
  out.wrist = fixed(69 * sign);
  const assist = reach(
    [0.012, 1.421 - sign * 0.102, 0.585],
    [0.29, -1, 0],
    [0, 0, 1],
    [0, -sign, 0]
  );
  return hold(id, ['FOREARMS'], [2.56, 1.31, 1.53], out, assist);
}
function calf(id, bent) {
  const y = bent ? 0.795 : 0.85;
  const hands = reach([0.213, y + 0.41, 0.688], [1, -1, 0], [0, 0, -1], [0, 1, 0]);
  return hold(id, ['CALVES'], [2.72, 0.79, -0.99], hands, hands, {
    pelvis: [0, y, 0],
    pitch: 24,
    feet: foot(0.154, bent ? -0.243 : -0.365),
    other: foot(0.154, 0.254),
    support: { wall: [0, 0.738, 0.85, 0.063] }
  });
}
// Stance leg on the viewer's near side, opposite hand on a post.
function balance(id, direction, other, options = {}) {
  const { rail = [0.65, 1.18, 0.2], ...pose } = options;
  return hold(id, [], direction, options.free ?? arm(5, 16, 28, 26), reach(rail), {
    kind: 'BALANCE',
    feet: foot(0.047),
    other,
    support: { post: [-rail[0], rail[2], rail[1] + 0.17] },
    ...pose
  });
}
export const moves = [
  hold(
    'post_chest_stretch',
    ['CHEST', 'UPPER_CHEST', 'FRONT_DELT'],
    [1.18, 0.74, 2.6],
    arm(-90, 180, 53, 0, [0, 0, 1]),
    rest,
    {
      support: { post: [0.438, -0.222, 1.86] },
      feet: foot(0.14, -0.164),
      other: foot(0.14, 0.13),
      pelvis: [0, 0.913, 0]
    }
  ),
  hold(
    'cross_body_shoulder_stretch',
    ['REAR_DELT', 'SIDE_DELT'],
    [1.63, 0.99, 2.13],
    arm(86, 94, -49, -78, [0, 1, 0]),
    reach([0.063, 1.416, 0.257], [0.94, -1, 1], [0, 0, 1], [0.2, 1, -0.26])
  ),
  hold(
    'overhead_triceps_stretch',
    ['TRICEPS'],
    [1.71, 0.64, 2.35],
    arm(183, -37, 1, -11),
    reach([-0.17, 1.756, -0.012], [0.3, 1, 0.1], [0, 1, 0], [1, -0.28, -0.2])
  ),
  hold(
    'wall_biceps_stretch',
    ['BICEPS', 'INNER_ARM'],
    [-0.77, 1.12, 2.62],
    arm(-89, -95, 52, 52, [-1, 0, 0], [0, 0, -1]),
    rest,
    { support: { wall: [0.733, -0.385, 0.063, 0.68] } }
  ),
  wrist('wrist_flexor_stretch', -1),
  wrist('wrist_extensor_stretch', 1),
  hold(
    'post_lat_stretch',
    ['LATS'],
    [2.61, 1.35, -1.27],
    reach([0.205, 1.315, 0.894], [1, -1, 0]),
    arm(6, 21, 9, 1),
    { pitch: 62, pelvis: [0, 0.861, -0.113], support: { post: [0.205, 0.894, 1.61] } }
  ),
  hold(
    'standing_hug_stretch',
    ['UPPER_BACK'],
    [2.54, 1.37, -1.32],
    reach([-0.19, 1.392, 0.13], [0.57, -0.34, 1], [0, 0, 1], [-1, 0.26, -0.5]),
    reach([-0.19, 1.49, 0.128], [0.57, 0.3, 1], [0, 0, 1], [1, -0.1, -0.5]),
    { spine: { curl: fixed(12) }, bilateral: true }
  ),
  hold('side_neck_stretch', ['TRAPS'], [0.7, 0.72, -2.68], arm(-7, 1, 13, 5), rest, {
    neckTilt: 29
  }),
  hold(
    'standing_side_reach',
    ['OBLIQUES'],
    [0.5, 0.45, 2.8],
    arm(178, 172, -26, -37, [0, 0, 1]),
    arm(0, 8, 2, -13),
    { spine: { tilt: fixed(27) }, feet: foot(0.21), other: foot(0.21) }
  ),
  hold(
    'seated_back_round',
    ['LOWER_BACK'],
    [2.5, 0.84, -1.45],
    reach([0.132, 0.569, 0.419], [0.47, -1, 0.5], [0, 1, 0], [0, -0.35, 1]),
    reach([0.132, 0.569, 0.419], [0.47, -1, 0.5], [0, 1, 0], [0, -0.35, 1]),
    {
      pelvis: [0, 0.556, 0],
      pitch: 12,
      spine: { curl: fixed(36) },
      neckTilt: 0,
      bilateral: true,
      feet: foot(0.171, 0.41),
      other: foot(0.171, 0.41),
      support: bench(-0.018)
    }
  ),
  hold(
    'standing_quad_stretch',
    ['KNEE_QUADS', 'QUADS'],
    [2.78, 0.61, 0.99],
    reach([0.104, 0.886, -0.242], [1, -0.1, -0.5]),
    reach([0.55, 1.2, 0.15]),
    { feet: leg(-9, -155, 138), other: foot(0.09), support: { post: [-0.55, 0.15, 1.4] } }
  ),
  hold(
    'bench_hamstring_stretch',
    ['HAMSTRINGS'],
    [2.73, 0.86, -0.91],
    arm(18, 29, 7, 0),
    arm(13, 24, 5, 2),
    {
      pitch: 33,
      pelvis: [0, 0.921, 0],
      feet: foot(0.119, 0.76, 0.566, -48),
      other: foot(0.125, -0.044),
      support: bench(0.78)
    }
  ),
  calf('wall_calf_stretch', false),
  calf('bent_knee_calf_stretch', true),
  balance('single_leg_stand', [1.32, 1.18, -2.63], leg(11, -71, 44)),
  balance('tandem_stand', [-2.59, 1.45, -1.49], foot(0.008, 0.137), {
    feet: foot(0.008, -0.137),
    pelvis: [0, 0.914, 0]
  }),
  balance('heel_to_toe_walk', [2.18, 1.2, 1.47], foot(0.013, 0.271, 0.159, -20), {
    feet: foot(0.011, -0.057),
    rail: [0.63, 1.18, 0.241],
    pelvis: [0, 0.895, 0.046],
    free: arm(-18, -7, 30, 32)
  }),
  balance('single_leg_reach', [2.3, 1.42, 1.58], leg(-46, -53, 46), {
    pitch: 48,
    pelvis: [0, 0.892, -0.07],
    free: arm(33, 39, 5, 0),
    rail: [0.646, 1.03, 0.652]
  }),
  balance('single_leg_knee_drive', [1.94, 0.67, 2.09], leg(87, -7, 0), {
    free: arm(19, 117, 17, 5)
  })
];
