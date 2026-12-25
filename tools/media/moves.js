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
    roll,
    headShift,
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
    trunk: { pelvis, pitch: fixed(pitch), spine, neckTilt, roll, headShift },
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
function home(id, targets, direction, right, feet, options = {}) {
  const { left = right, mat = [2.02, 0], ...pose } = options;
  return hold(id, targets, direction, right, left, {
    kind: 'HOME',
    pitch: -90,
    headShift: -0.011,
    pelvis: [0, 0.116, 0],
    bilateral: true,
    feet,
    other: feet,
    support: { mat },
    ...pose
  });
}
const down = [0, 1, 0],
  flat = [0, 0, 1];
const onMat = arm(81, 82.6, 11, 1, down),
  longLeg = leg(89, 86, -91),
  bent = foot(0.119, 0.505);
const kneel = leg(0, -90, 158);
const plant = reach([0.202, 0.019, 0.52], [0.3, -0.16, -1], down, flat);
const above = [2.49, 1.68, -0.81];
// Level one rests on the knees. Continue the trunk angle through the
// thighs and lift the relaxed feet clear of the mat.
const plankPitch = 71.4;
const plankLeg = leg(-plankPitch, -114, 155);
const sideLeg = (shoe, upper, lower) => ({
  mode: 'lateral',
  sideFoot: 90,
  shoe: fixed(shoe),
  upper,
  lower
});
// Viewed from the front, the lower knee carries the stacked legs.
// Bend both shins behind the body and turn the shoes with them.
const stackedLeg = (slope) => ({
  ...sideLeg(90, [0, slope, -1], [-1, 0.016, -0.22]),
  yaw: 78
});
const wallArm = arm(123, 178, 16, 1, [0, 0, -1]);
const homeMoves = [
  home(
    'cat_cow',
    ['LOWER_BACK'],
    [2.48, 1, -1.21],
    reach([0.2, 0.019, 0.45], [0.34, -0.1, -1], down, flat),
    kneel,
    { pitch: 37, spine: { curl: fixed(47) }, pelvis: [0, 0.479, 0], mat: [1.68, 0] }
  ),
  home('plank', ['UPPER_ABS'], [3, 0.81, 1.19], arm(0, 86, 3, 0, down, flat), plankLeg, {
    pitch: plankPitch,
    pelvis: [0, 0.191, 0]
  }),
  home(
    'side_plank',
    ['OBLIQUES'],
    [2.8, 1.45, -1.55],
    arm(180, 178, 0, 0, [1, 0, 0]),
    stackedLeg(-0.596),
    {
      pitch: 65,
      mat: [1.74, 0, 1.08],
      roll: 90,
      pelvis: [0, 0.311, 0],
      left: arm(0, 29, 0, -87, down, [1, 0, 0]),
      other: stackedLeg(-0.454)
    }
  ),
  home(
    'dead_bug',
    ['LOWER_ABS'],
    [2.21, 1.77, -1.28],
    arm(180, 179, 4, 0, [1, 0, 0]),
    leg(101, 98, -82),
    { left: arm(-104, -105, 6, 2, down), other: leg(179, 90, -4), mat: [2.19, -0.126] }
  ),
  home('curl_up', ['UPPER_ABS'], above, arm(66, 90, 9, -2, down), longLeg, {
    other: bent,
    spine: { curl: fixed(26) },
    headShift: 0.02
  }),
  home('bird_dog', ['LOWER_BACK'], [2.36, 1.47, 1.27], arm(91, 93, 1, 0, [1, 0, 0]), kneel, {
    pitch: 72,
    pelvis: [0, 0.48, 0],
    left: plant,
    other: leg(-89, -90, 156),
    mat: [2.18, 0.123]
  }),
  home(
    'prone_y_lift',
    ['UPPER_BACK'],
    [0.66, 2.7, -1.75],
    arm(99, 102, 38, 38, [1, 0, 0]),
    leg(-85, -87, 154),
    { pitch: 90, pelvis: [0, 0.115, 0], headShift: 0.012, mat: [2.19, -0.02] }
  ),
  home('quad_set', ['KNEE_QUADS'], [2.7, 1.31, 0.72], onMat, leg(92, 83, -91), {
    other: bent,
    bilateral: false
  }),
  home('straight_leg_raise', ['KNEE_QUADS'], [2.61, 1.43, -1.03], onMat, leg(125, 124, -56), {
    other: bent,
    bilateral: false
  }),
  home(
    'lying_hamstring_stretch',
    ['HAMSTRINGS'],
    [2.78, 1.02, -0.37],
    reach([0.233, 0.529, -0.087], [1, -1, 0.17]),
    leg(166, 162, -18),
    { left: reach([0.037, 0.529, -0.087], [1, -1, 0.17]), other: longLeg, bilateral: false }
  ),
  home(
    'childs_pose',
    ['LOWER_BACK', 'LATS'],
    [2.26, 1.67, -1.56],
    arm(66, 77, 7, 4, down, flat),
    leg(67, -90, 158),
    { pitch: 71, pelvis: [0, 0.218, 0], spine: { curl: fixed(28) }, mat: [1.67, 0.431] }
  ),
  home(
    'lying_chest_opener',
    ['CHEST', 'FRONT_DELT'],
    [1.17, 2.88, 0.62],
    arm(-39, -42, -64, -74, down),
    sideLeg(90, [1, 0, -0.28], [-0.13, -0.15, -1]),
    {
      pitch: 90,
      roll: 90,
      pelvis: [0, 0.166, 0],
      spine: { twist: fixed(74) },
      left: arm(79, 89, 27, 87, down),
      other: sideLeg(90, [1, 0.032, -0.28], [-0.13, -0.063, -1]),
      mat: [1.91, 0.09, 1.046]
    }
  )
];
const postureMoves = [
  hold('chin_tuck', ['TRAPS'], [3, 0.17, 0], rest, rest, { kind: 'POSTURE', headShift: -0.05 }),
  hold(
    'scapular_squeeze',
    ['UPPER_BACK'],
    [0.14, 0.58, -2.71],
    arm(-31, 76, 21, 0),
    arm(-31, 76, 21, 0),
    { kind: 'POSTURE', bilateral: true }
  ),
  hold('wall_slide', ['UPPER_BACK', 'FRONT_DELT'], [1.55, 0.81, -2.91], wallArm, wallArm, {
    kind: 'POSTURE',
    bilateral: true,
    feet: foot(0.157, 0.041),
    other: foot(0.157, 0.041),
    pelvis: [0, 0.9, 0],
    support: { wall: [0, 0.329, 1.28, 0.083, 2.08] }
  }),
  hold(
    'seated_thoracic_extension',
    ['UPPER_BACK'],
    [2.43, 0.94, -1.18],
    reach([0.099, 1.164, -0.247], [1, 0.4, 1], down),
    reach([0.099, 1.164, -0.247], [1, 0.4, 1], down),
    {
      kind: 'POSTURE',
      bilateral: true,
      pelvis: [0, 0.556, 0],
      feet: foot(0.152, 0.424),
      other: foot(0.152, 0.424),
      spine: { curl: fixed(-24) },
      support: {
        bench: {
          pads: [
            [[0, 0.412, 0], [0.39, 0.08, 0.434], 0],
            [[0, 0.634, -0.162], [0.339, 0.4, 0.087], 0]
          ],
          posts: [
            [0, -0.172, 0.57],
            [0, 0.157, 0.398]
          ]
        }
      }
    }
  )
];
export const moves = [
  ...homeMoves,
  ...postureMoves,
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
  balance('single_leg_knee_drive', [1.94, 0.67, 2.09], leg(87, -7, 0), {
    free: arm(19, 117, 17, 5)
  })
];
