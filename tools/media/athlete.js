import {
  T,
  v,
  X,
  Y,
  Z,
  group,
  oval,
  loft,
  path,
  surface,
  palette as c,
  segment,
  rad
} from './geometry.js';
import { lumbarPivot } from './rig.js';

const ribcage = [
  [-0.065, 0.119, 0.096],
  [0, 0.155, 0.11],
  [0.083, 0.151, 0.102],
  [0.157, 0.13, 0.098],
  [0.216, 0.137, 0.104],
  [0.28, 0.159, 0.116],
  [0.35, 0.183, 0.132],
  [0.413, 0.202, 0.132],
  [0.467, 0.209, 0.11],
  [0.502, 0.183, 0.091],
  [0.528, 0.125, 0.078],
  [0.555, 0.065, 0.063]
];
function section(y) {
  const i = ribcage.findIndex((r) => r[0] >= y);
  const [lo, hi] = [ribcage[i - 1], ribcage[i]];
  const t = (y - lo[0]) / (hi[0] - lo[0]);
  const rx = T.MathUtils.lerp(lo[1], hi[1], t);
  const rz = T.MathUtils.lerp(lo[2], hi[2], t);
  return [rx, rz];
}
function depthAt(y, x, front) {
  const [rx, rz] = section(y);
  return front * Math.sqrt(Math.max(0.004, 1 - (x / rx) ** 2)) * rz;
}
// A radial fan over the ribcage gives each muscle a tapered anatomical footprint.
// The control polygon is smoothed, then each interior ring follows the torso surface.
function muscle(parent, outline, side, front, relief, color) {
  const curve = new T.SplineCurve(outline.map(([x, y]) => new T.Vector2(x, y)));
  const rim = curve.getPoints(42).slice(0, -1);
  const center = rim.reduce((a, b) => a.add(b), new T.Vector2()).divideScalar(rim.length);
  const points = [],
    indices = [];
  for (let ring = 0; ring <= 6; ring++) {
    const fraction = Math.max(0.001, ring / 6);
    rim.forEach((edge, j) => {
      const p = center.clone().lerp(edge, fraction);
      points.push(
        side * p.x,
        p.y,
        depthAt(p.y, p.x, front) + front * (0.0037 + relief * (1 - fraction * fraction))
      );
      if (!ring) return;
      const n = rim.length,
        a = (ring - 1) * n + j,
        b = (ring - 1) * n + ((j + 1) % n);
      indices.push(a, a + n, b, b, a + n, b + n);
    });
  }
  surface(parent, points, indices, color);
}
function torso(root, tint, cuff, lateral, unilateral, plank) {
  loft(root, ribcage, c.skin);
  const pelvis = [
    [-0.108, 0.037, 0.047],
    [-0.097, 0.102, 0.082],
    [-0.077, 0.137, 0.104],
    [-0.05, 0.153, 0.113],
    [0.006, 0.161, 0.12],
    [0.088, 0.152, 0.108]
  ];
  loft(root, pelvis, c.skin);
  if (tint.GLUTES)
    for (const side of cuff || unilateral ? [1] : [-1, 1]) {
      const points = [],
        triangles = [];
      for (let i = 0; i <= 16; i++)
        for (let j = 0; j <= 32; j++) {
          const f = j / 32,
            azimuth = 0.045 + (lateral ? 1.99 : 1.58) * f;
          const center = -0.019 + 0.019 * f,
            height = 0.077 * Math.sin(Math.PI * f) ** 0.38;
          const y = center + (i / 8 - 1) * height;
          const n = pelvis.findIndex((r) => r[0] >= y);
          const [lo, hi] = [pelvis[n - 1], pelvis[n]];
          const blend = (y - lo[0]) / (hi[0] - lo[0]);
          points.push(
            side * Math.sin(azimuth) * (T.MathUtils.lerp(lo[1], hi[1], blend) + 0.003),
            y,
            -Math.cos(azimuth) * (T.MathUtils.lerp(lo[2], hi[2], blend) + 0.003)
          );
          if (i && j) {
            const k = i * 33 + j;
            triangles.push(k - 34, k - 1, k, k - 34, k, k - 33);
          }
        }
      surface(root, points, triangles, tint.GLUTES);
    }
  for (const side of unilateral ? [1] : [-1, 1]) {
    const draw = (name, outline, front = -1, relief = 0.01) => {
      if (tint[name]) muscle(root, [...outline, outline[0]], side, front, relief, tint[name]);
    };
    draw(
      'UPPER_CHEST',
      [
        [0.01, 0.483],
        [0.09, 0.5],
        [0.167, 0.488],
        [0.191, 0.44],
        [0.1, 0.447],
        [0.01, 0.417]
      ],
      1
    );
    draw(
      'CHEST',
      [
        [0.01, 0.41],
        [0.11, 0.44],
        [0.186, 0.43],
        [0.166, 0.386],
        [0.102, 0.35],
        [0.015, 0.361]
      ],
      1,
      0.016
    );
    draw('TRAPS', [
      [0.006, 0.55],
      [0.056, 0.546],
      [0.177, 0.5],
      [0.099, 0.48],
      [0.011, 0.382]
    ]);
    // Inferior fibers converge from the lower thoracic spine to the scapular spine.
    draw('LOWER_TRAPS', [
      [0.007, 0.217],
      [0.008, 0.412],
      [0.108, 0.457],
      [0.147, 0.45],
      [0.088, 0.376]
    ]);
    draw('UPPER_BACK', [
      [0.012, 0.363],
      [0.105, 0.473],
      [0.182, 0.475],
      [0.164, 0.414],
      [0.027, 0.31]
    ]);
    draw('LATS', [
      [0.041, 0.306],
      [0.176, 0.401],
      [0.184, 0.36],
      [0.148, 0.269],
      [0.068, 0.162],
      [0.045, 0.191]
    ]);
    draw('LOWER_BACK', [
      [0.009, 0.341],
      [0.044, 0.3],
      [0.068, 0.162],
      [0.12, 0.161],
      [0.057, 0.086],
      [0.009, 0.067]
    ]);
    draw(
      'OBLIQUES',
      [
        [0.071, 0.306],
        [0.167, 0.343],
        [0.132, 0.227],
        [0.123, 0.115],
        [0.059, 0.079]
      ],
      1
    );
    // In a prone support the rectus faces the mat. Carry its highlight
    // over the outer edge so the two upper segments read in profile.
    for (const [bottom, top, width] of [
      [0.095, 0.183, 0.049],
      [0.189, 0.262, plank ? 0.116 : 0.056],
      [0.268, 0.34, plank ? 0.134 : 0.063]
    ]) {
      draw(
        bottom < 0.18 ? 'LOWER_ABS' : 'UPPER_ABS',
        [
          [0.005, top - 0.006],
          [width * 0.7, top],
          [width, top - 0.014],
          [width * 0.91, bottom + 0.011],
          [0.022, bottom],
          [0.005, bottom + 0.008]
        ],
        1,
        plank ? 0.019 : 0.008
      );
    }
  }
  const trunkSurfaces = [...root.children];
  loft(
    root,
    [
      [0.508, 0.072, 0.067],
      [0.551, 0.064, 0.061],
      [0.622, 0.061, 0.063],
      [0.654, 0.059, 0.064]
    ],
    c.skin
  );
  // Frontal plane faces +Z. Offset sections define the jaw, brow and occiput.
  loft(
    root,
    [
      [0.598, 0.039, 0.047, 0.025],
      [0.608, 0.059, 0.07, 0.018],
      [0.633, 0.076, 0.089, 0.006],
      [0.671, 0.088, 0.101],
      [0.711, 0.093, 0.103, -0.003],
      [0.749, 0.093, 0.102, -0.004],
      [0.785, 0.084, 0.093, -0.007],
      [0.814, 0.059, 0.069, -0.009],
      [0.828, 0.019, 0.026, -0.009]
    ],
    c.skin
  );
  return trunkSurfaces;
}

// Blend the pelvic rotation out over the lumbar spine. The upper ribs, head and
// shoulder landmarks stay still as the knees rise.
function spinalFlexion(surfaces) {
  const rest = surfaces.map((m) => m.geometry.attributes.position.clone());
  return (angle) => {
    surfaces.forEach(({ geometry }, index) => {
      const position = geometry.attributes.position;
      const base = rest[index];
      for (let i = 0; i < base.count; i++) {
        const y = base.getY(i),
          z = base.getZ(i);
        if (y >= 0.37) continue;
        const localAngle = angle * (1 - T.MathUtils.smoothstep(y, 0.12, 0.37));
        const cos = Math.cos(localAngle),
          sin = Math.sin(localAngle);
        position.setY(i, lumbarPivot + (y - lumbarPivot) * cos - z * sin);
        position.setZ(i, (y - lumbarPivot) * sin + z * cos);
      }
      position.needsUpdate = true;
      geometry.computeVertexNormals();
    });
  };
}
// Single continuous skin across each flexing joint. Rings on the joint use the
// bisector plane, so the front stretches and the inside folds as the limb bends.
function limbSkin(parent, rows, tint, isArm, side) {
  // Subdivide for smooth pigment boundaries without changing any joint.
  rows = rows.flatMap((row, i) =>
    i === rows.length - 1
      ? [row]
      : [0, 1 / 3, 2 / 3].map((t) =>
          row.map((value, j) => T.MathUtils.lerp(value, rows[i + 1][j], t))
        )
  );
  const sides = 40,
    indices = [];
  for (let i = 1; i < rows.length; i++) {
    for (let j = 0; j < sides; j++) {
      const a = (i - 1) * sides + j,
        b = (i - 1) * sides + ((j + 1) % sides);
      indices.push(a, b, a + sides, b, b + sides, a + sides);
    }
  }
  const body = surface(parent, new Float32Array(rows.length * sides * 3), indices, c.skin);
  body.name = (isArm ? 'arm' : 'leg') + side;
  body.frustumCulled = false;
  // [muscle, start and end along the chain, angular half-width factor].
  const patches = (
    isArm
      ? [
          ['FRONT_DELT', -0.19, 0.34, 1.3],
          ['REAR_DELT', -0.19, 0.34, 1.3],
          ['SIDE_DELT', -0.19, 0.36, 1.15],
          ['BICEPS', 0.26, 0.9, 1.05],
          ['TRICEPS', 0.22, 0.93, 1.28],
          ['INNER_ARM', 0.29, 0.94, 0.85],
          ['FOREARMS', 1.03, 1.84, 2]
        ]
      : [
          ['QUADS', 0.1, 0.74, 1.23],
          ['KNEE_QUADS', 0.63, 0.99, 1.35],
          ['HAMSTRINGS', 0.15, 0.92, 1.32],
          ['CALVES', 1.09, 1.72, 1.39]
        ]
  ).filter(([name]) => tint[name]);
  const skinColor = new T.Color(c.skin);
  const direct = new T.Color(c.muscle).multiplyScalar(1.18),
    helper = new T.Color(c.helper);
  const colors = new T.Float32BufferAttribute(new Float32Array(rows.length * sides * 3), 3);
  body.material = body.material.clone();
  body.material.color.set(0xffffff);
  body.material.vertexColors = true;
  body.geometry.setAttribute('color', colors);
  const position = body.geometry.attributes.position;
  return (a, b, d, front) => {
    const upper = b.clone().sub(a),
      lower = d.clone().sub(b);
    const u = upper.clone().normalize(),
      l = lower.clone().normalize();
    const bend = l.clone().addScaledVector(u, -l.dot(u)).normalize();
    const outward = X.clone().multiplyScalar(side);
    // Project world lateral into each section to keep the sculpt's width stable.
    rows.forEach(([f, width, depth, bias = 0], i) => {
      const center =
        f <= 1 ? a.clone().addScaledVector(upper, f) : b.clone().addScaledVector(lower, f - 1);
      const direction = u
        .clone()
        .lerp(l, T.MathUtils.smoothstep(f, 0.79, 1.19))
        .normalize();
      const across = X.clone().addScaledVector(direction, -direction.x).normalize();
      const forward = across.clone().cross(direction).normalize();
      for (let j = 0; j < sides; j++) {
        const angle = (2 * Math.PI * j) / sides;
        const vertex = center
          .clone()
          .addScaledVector(across, width * Math.sin(angle))
          .addScaledVector(forward, depth * Math.cos(angle) + bias);
        position.setXYZ(i * sides + j, vertex.x, vertex.y, vertex.z);
        const n = vertex.clone().sub(center).normalize();
        const outer = n.dot(outward),
          anterior = n.dot(front);
        const flexor = n.dot(bend);
        const color = skinColor.clone();
        let strongest = 0;
        for (const [name, lo, hi, width] of patches) {
          if (f <= lo || f >= hi) continue;
          let facing;
          switch (name) {
            case 'FRONT_DELT':
              facing = 0.85 * anterior + 0.52 * outer;
              break;
            case 'REAR_DELT':
              facing = -0.85 * anterior + 0.52 * outer;
              break;
            case 'SIDE_DELT':
              facing = outer + 0.32 * n.y;
              break;
            case 'BICEPS':
              facing = 0.96 * flexor + 0.23 * outer;
              break;
            case 'INNER_ARM':
              // In an abducted curl the medial surface turns towards the viewer.
              facing =
                Math.abs(u.x) > 0.85
                  ? 0.69 * flexor + 0.72 * anterior
                  : 0.68 * flexor - 0.73 * outer;
              break;
            case 'TRICEPS':
              facing = -flexor;
              break;
            case 'FOREARMS':
              facing = 1;
              break;
            case 'KNEE_QUADS':
            case 'QUADS':
              facing = -n.dot(forward);
              break;
            default:
              facing = n.dot(forward);
          }
          const along = (f - lo) / (hi - lo);
          const delta = facing - 1 + width * Math.sin(Math.PI * along);
          const amount = T.MathUtils.smoothstep(delta, -0.2, 0.16);
          const primary = tint[name] === c.muscle;
          const score = amount * (primary ? 1.25 : 1);
          if (score > strongest) {
            color.copy(skinColor).lerp(primary ? direct : helper, amount);
            strongest = score;
          }
        }
        colors.setXYZ(i * sides + j, color.r, color.g, color.b);
      }
    });
    position.needsUpdate = true;
    colors.needsUpdate = true;
    body.geometry.computeVertexNormals();
    body.geometry.computeBoundingSphere();
  };
}
const armProfile = [
  [-0.2, 0.006, 0.006],
  [-0.17, 0.039, 0.041],
  [-0.09, 0.063, 0.065],
  [0.04, 0.078, 0.077],
  [0.18, 0.076, 0.076],
  [0.3, 0.065, 0.068],
  [0.43, 0.058, 0.062],
  [0.56, 0.057, 0.067],
  [0.69, 0.052, 0.061],
  [0.84, 0.043, 0.048],
  [0.94, 0.04, 0.041],
  [1, 0.039, 0.041],
  [1.08, 0.042, 0.046],
  [1.21, 0.052, 0.053],
  [1.32, 0.052, 0.05],
  [1.48, 0.044, 0.043],
  [1.68, 0.033, 0.035],
  [1.82, 0.026, 0.031],
  [1.91, 0.024, 0.028],
  [1.94, 0.015, 0.016]
];
const legProfile = [
  [-0.05, 0.077, 0.084],
  [0.09, 0.094, 0.101],
  [0.24, 0.084, 0.091],
  [0.4, 0.083, 0.093],
  [0.56, 0.078, 0.089],
  [0.69, 0.071, 0.078],
  [0.8, 0.061, 0.068],
  [0.91, 0.054, 0.06],
  [1, 0.053, 0.057],
  [1.08, 0.052, 0.054],
  [1.19, 0.055, 0.056],
  [1.35, 0.061, 0.066],
  [1.48, 0.056, 0.061],
  [1.65, 0.043, 0.049],
  [1.83, 0.032, 0.034],
  [1.96, 0.03, 0.031],
  [2.02, 0.03, 0.029]
];
function sneaker(root, planted) {
  const g = group(root);
  loft(
    g,
    [
      [-0.092, 0.052, 0.127, 0.052],
      [-0.086, 0.056, 0.139, 0.058],
      [-0.07, 0.057, 0.14, 0.058]
    ],
    planted ? c.muscle : c.sole
  );
  loft(
    g,
    [
      [-0.07, 0.057, 0.14, 0.058],
      [-0.05, 0.059, 0.138, 0.059],
      [-0.029, 0.056, 0.125, 0.048],
      [-0.004, 0.048, 0.084, 0.025],
      [0.022, 0.041, 0.057, 0.002]
    ],
    c.shoe
  );
  return g;
}
function hand(root, side) {
  const g = group(root);
  // Local X follows the handle. +Y points back towards the forearm.
  oval(g, [0, 0.026, 0], [0.045, 0.034, 0.024], c.skin);
  for (let j = 0; j < 4; j++) {
    const x = side * (j - 1.5) * 0.019;
    path(
      g,
      [
        [x, 0.032, 0.006],
        [x, 0.018, 0.022],
        [x, -0.003, 0.024],
        [x, -0.02, 0.01],
        [x, -0.018, -0.007]
      ],
      0.009,
      c.skin
    );
  }
  path(
    g,
    [
      [side * -0.027, 0.037, -0.006],
      [side * -0.046, 0.017, -0.02],
      [side * -0.035, -0.004, -0.021]
    ],
    0.011,
    c.skin
  );
  return g;
}
function supportedHand(scene, side) {
  const palm = group(scene);
  oval(palm, [0, -0.003, 0.009], [0.038, 0.015, 0.044], c.skin);
  for (let i = 0; i < 4; i++) {
    const x = side * (i - 1.5) * 0.017;
    const length = 0.088 - 0.008 * Math.abs(i - 1);
    path(
      palm,
      [
        [x, -0.005, 0.028],
        [x * 1.06, -0.01, 0.055],
        [x * 1.13, -0.011, length]
      ],
      0.0078,
      c.skin
    );
  }
  path(
    palm,
    [
      [-side * 0.022, -0.003, -0.01],
      [-side * 0.044, -0.009, 0.015],
      [-side * 0.053, -0.011, 0.031]
    ],
    0.009,
    c.skin
  );
  return palm;
}
// On a calf raise the ball of the foot stays over the step while the heel lifts.
function flexForefoot(foot) {
  const rest = foot.children.map((m) => m.geometry.attributes.position.clone());
  return (angle) =>
    foot.children.forEach((m, index) => {
      const pos = m.geometry.attributes.position,
        verts = rest[index];
      for (let i = 0; i < pos.count; i++) {
        const y = verts.getY(i) + 0.092,
          z = verts.getZ(i) - 0.14;
        const a = -angle * T.MathUtils.smoothstep(z, -0.045, 0);
        pos.setY(i, -0.092 + y * Math.cos(a) - z * Math.sin(a));
        pos.setZ(i, 0.14 + y * Math.sin(a) + z * Math.cos(a));
      }
      pos.needsUpdate = true;
      m.geometry.computeVertexNormals();
    });
}
export function athlete(scene, spec) {
  const root = group(scene);
  const tint = Object.fromEntries(spec.targets.map((name, i) => [name, i ? c.helper : c.muscle]));
  const surfaces = torso(
    root,
    tint,
    spec.apparatus.cable?.cuff,
    spec.apparatus.machine === 'abduct',
    spec.unilateral,
    spec.id === 'plank'
  );
  if (spec.trunk.headShift) {
    for (const mesh of root.children.slice(-2)) {
      const pos = mesh.geometry.attributes.position;
      for (let i = 0; i < pos.count; i++) {
        const a = T.MathUtils.smoothstep(pos.getY(i), 0.515, 0.612);
        pos.setZ(i, pos.getZ(i) + spec.trunk.headShift * a);
      }
      mesh.geometry.computeVertexNormals();
    }
  }
  if (spec.trunk.neckTilt) {
    // Bend above the shoulder girdle, blending into the neck at its base.
    for (const mesh of root.children.slice(-2)) {
      const pos = mesh.geometry.attributes.position;
      for (let i = 0; i < pos.count; i++) {
        const pt = v().fromBufferAttribute(pos, i);
        const amount = T.MathUtils.smoothstep(pt.y, 0.515, 0.6);
        pt.y -= 0.535;
        pt.applyAxisAngle(Z, rad(spec.trunk.neckTilt) * amount);
        pos.setXYZ(i, pt.x, pt.y + 0.535, pt.z);
      }
      mesh.geometry.computeVertexNormals();
    }
  }
  root.position.set(...spec.trunk.pelvis);
  root.rotation.x = rad(spec.trunk.pitch[0]);
  const curl = spec.trunk.pitch[0] === spec.trunk.pitch[1] ? null : spinalFlexion(surfaces);
  // Upper-spine motion fades out towards the planted pelvis. The shrug
  // instead raises just the shoulder girdle and the outer trapezius.
  const rest =
    spec.trunk.spine || spec.arms.shrug
      ? root.children.map((m) => m.geometry.attributes.position.clone())
      : null;
  function shapeTrunk(p) {
    const pt = v(),
      q = new T.Quaternion();
    root.children.forEach(({ geometry }, k) => {
      const pos = geometry.attributes.position;
      for (let i = 0; i < pos.count; i++) {
        pt.fromBufferAttribute(rest[k], i);
        if (p.spine) {
          q.identity().slerp(p.spine, T.MathUtils.smoothstep(pt.y, 0.05, 0.29));
          pt.y -= 0.16;
          pt.applyQuaternion(q);
          pt.y += 0.16;
        }
        pt.y +=
          p.shrug *
          T.MathUtils.smoothstep(pt.y, 0.29, 0.5) *
          T.MathUtils.smoothstep(Math.abs(pt.x), 0.04, 0.18) *
          (1 - T.MathUtils.smoothstep(pt.y, 0.53, 0.6));
        pos.setXYZ(i, pt.x, pt.y, pt.z);
      }
      pos.needsUpdate = true;
      geometry.computeVertexNormals();
    });
  }
  const limbs = [-1, 1].map((side) => {
    const upper = group(scene),
      fore = group(scene),
      thigh = group(scene),
      shin = group(scene);
    const armSkin = limbSkin(
        scene,
        armProfile,
        spec.apparatus.single && side < 0 ? {} : tint,
        true,
        side
      ),
      legSkin = limbSkin(
        scene,
        legProfile,
        (spec.apparatus.cable?.cuff || spec.unilateral) && side < 0 ? {} : tint,
        false,
        side
      );
    // Balance drills have no target muscle. Mark the planted soles.
    const leg = side < 0 && spec.legs.left ? spec.legs.left : spec.legs;
    const foot = sneaker(scene, spec.kind === 'BALANCE' && leg.feet?.[0][1] === 0.092),
      arm = side < 0 && spec.arms.left ? spec.arms.left : spec.arms,
      palm = arm.open || (arm.support && side < 0) ? supportedHand(scene, side) : hand(scene, side);
    const toeFlex = spec.legs.toePivot || spec.apparatus.calfPlate ? flexForefoot(foot) : null;
    return { upper, fore, thigh, shin, foot, palm, armSkin, legSkin, toeFlex };
  });
  function update(p, kit) {
    if (spec.rig === 'articulated') {
      root.position.copy(p.pelvis);
      root.rotation.x = p.pitch;
      if (spec.trunk.roll) root.rotation.y = rad(spec.trunk.roll);
    }
    if (rest) shapeTrunk(p);
    if (curl && spec.rig !== 'articulated') curl(p.pitch - root.rotation.x);
    p.sides.forEach(
      ({ side, shoulder, elbow, wrist: joint, grip, hip, knee, ankle, footPitch }, i) => {
        const { upper, fore, thigh, shin, foot, palm, armSkin, legSkin } = limbs[i];
        armSkin(
          shoulder,
          elbow,
          joint ? elbow.clone().lerp(joint, 1.2) : grip,
          Z.clone().applyQuaternion(root.quaternion)
        );
        legSkin(hip, knee, ankle, Z);
        segment(upper, shoulder, elbow);
        segment(fore, elbow, grip);
        segment(thigh, hip, knee);
        segment(shin, knee, ankle);
        foot.position.copy(ankle);
        const yaw =
          spec.apparatus.machine === 'abduct'
            ? Math.atan2(knee.x - hip.x, knee.z - hip.z)
            : rad((spec.legs.toeOut ?? 0) * side);
        const leg = side < 0 && spec.legs.left ? spec.legs.left : spec.legs;
        if (leg.sideFoot) foot.rotation.set(footPitch, rad(leg.sideFoot), 0, 'XYZ');
        else foot.rotation.set(footPitch, yaw, 0, 'YXZ');
        if (leg.yaw) foot.rotateOnWorldAxis(Y, rad(leg.yaw));
        limbs[i].toeFlex?.(footPitch + (spec.apparatus.calfPlate ? rad(135) : 0));
        palm.position.copy(grip);
        const arm = side < 0 && spec.arms.left ? spec.arms.left : spec.arms;
        if (arm.open) {
          // Local Z runs along the fingers. The supplied normal faces out
          // from the back of the hand, including for a bent wrist.
          const fingers = arm.fingers
            ? v(...arm.fingers).normalize()
            : grip
                .clone()
                .sub(joint ?? elbow)
                .normalize();
          const across = v(...arm.open)
            .cross(fingers)
            .normalize();
          palm.quaternion.setFromRotationMatrix(
            new T.Matrix4().makeBasis(across, fingers.clone().cross(across), fingers)
          );
          return;
        }
        if (side < 0 && spec.arms.left?.support) return;
        let axis =
          spec.apparatus.kind === 'dumbbells' || spec.apparatus.gripAxis === 'z'
            ? Z.clone().multiplyScalar(-side)
            : X;
        if (spec.apparatus.cable?.vertical) axis = Y;
        if (arm.vertical) axis = Y;
        if (
          (spec.apparatus.rotateBell && kit.handles[i]) ||
          spec.apparatus.machine === 'ez' ||
          spec.apparatus.cable?.rope ||
          (spec.trunk.spine && kit.handles[i]) ||
          spec.apparatus.pecDeck ||
          spec.apparatus.lateral
        ) {
          const handle = kit.handles[i];
          axis = kit.axis.clone().applyQuaternion(handle.getWorldQuaternion(new T.Quaternion()));
        }
        if (spec.apparatus.underhand) axis = axis.clone().negate();
        const wrist = (joint ?? elbow).clone().sub(grip);
        wrist.addScaledVector(axis, -wrist.dot(axis)).normalize();
        palm.quaternion.setFromRotationMatrix(
          new T.Matrix4().makeBasis(axis, wrist, axis.clone().cross(wrist))
        );
      }
    );
  }
  return { update, root, limbs };
}
