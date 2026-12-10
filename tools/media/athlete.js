import {
  T,
  v,
  X,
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
// The cut of the vest follows the armholes and dips below the collarbones.
function singlet(root) {
  const points = [],
    indices = [],
    sides = 84;
  for (let i = 0; i <= 24; i++) {
    for (let j = 0; j < sides; j++) {
      const a = (2 * Math.PI * j) / sides,
        front = Math.cos(a),
        lateral = Math.abs(Math.sin(a));
      const armhole = 0.136 * lateral ** 18;
      const neckline = (front > 0 ? 0.082 : 0.048) * Math.abs(front) ** 5;
      const top = 0.539 - armhole - neckline;
      const y = 0.09 + ((top - 0.09) * i) / 24;
      const [w, d] = section(y);
      points.push((w + 0.002) * Math.sin(a), y, (d + 0.002) * front);
      if (i) {
        const b = (i - 1) * sides + j,
          e = (i - 1) * sides + ((j + 1) % sides);
        indices.push(b, e, b + sides, e, e + sides, b + sides);
      }
    }
  }
  surface(root, points, indices, 0x738482);
}
function torso(root, target) {
  loft(root, ribcage, c.skin);
  singlet(root);
  const shortsProfile = [
    [-0.108, 0.037, 0.047],
    [-0.097, 0.102, 0.082],
    [-0.077, 0.137, 0.104],
    [-0.05, 0.153, 0.113],
    [0.006, 0.161, 0.12],
    [0.088, 0.152, 0.108]
  ];
  loft(root, shortsProfile, c.shorts);
  if (target === 'GLUTES')
    for (const side of [-1, 1]) {
      // Map the two gluteal regions onto the seat of the shorts.
      const points = [],
        triangles = [];
      for (let i = 0; i <= 16; i++)
        for (let j = 0; j <= 32; j++) {
          const f = j / 32,
            azimuth = 0.045 + 1.58 * f;
          const center = -0.019 + 0.019 * f,
            height = 0.077 * Math.sin(Math.PI * f) ** 0.38;
          const y = center + (i / 8 - 1) * height;
          const n = shortsProfile.findIndex((r) => r[0] >= y);
          const [lo, hi] = [shortsProfile[n - 1], shortsProfile[n]];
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
      surface(root, points, triangles, c.muscle);
    }
  loft(
    root,
    [
      [0.07, 0.154, 0.112],
      [0.093, 0.152, 0.109],
      [0.098, 0.149, 0.105]
    ],
    c.trim
  );
  for (const side of [-1, 1]) {
    if (target === 'CHEST')
      muscle(
        root,
        [
          [0.012, 0.449],
          [0.078, 0.483],
          [0.155, 0.473],
          [0.192, 0.455],
          [0.17, 0.389],
          [0.119, 0.356],
          [0.058, 0.351],
          [0.016, 0.368],
          [0.012, 0.449]
        ],
        side,
        1,
        0.016,
        c.muscle
      );
    if (target === 'BACK')
      muscle(
        root,
        [
          [0.034, 0.399],
          [0.118, 0.474],
          [0.181, 0.465],
          [0.186, 0.41],
          [0.158, 0.317],
          [0.1, 0.245],
          [0.047, 0.189],
          [0.034, 0.265],
          [0.034, 0.399]
        ],
        side,
        -1,
        0.012,
        c.muscle
      );
    if (target === 'BACK')
      muscle(
        root,
        [
          [0.01, 0.511],
          [0.046, 0.53],
          [0.154, 0.49],
          [0.166, 0.464],
          [0.084, 0.422],
          [0.018, 0.345],
          [0.01, 0.511]
        ],
        side,
        -1,
        0.01,
        c.muscle
      );
    if (target === 'CORE')
      for (const [bottom, top, width] of [
        [0.112, 0.18, 0.048],
        [0.184, 0.253, 0.056],
        [0.256, 0.337, 0.061]
      ]) {
        muscle(
          root,
          [
            [0.006, top - 0.006],
            [width * 0.7, top],
            [width, top - 0.014],
            [width * 0.91, bottom + 0.011],
            [0.022, bottom],
            [0.006, bottom + 0.008],
            [0.006, top - 0.006]
          ],
          side,
          1,
          0.006,
          c.muscle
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
  // One continuous scalp from the shaped hairline to the crown.
  const scalp = [],
    triangles = [],
    sections = 48;
  for (let i = 0; i <= 13; i++) {
    for (let j = 0; j < sections; j++) {
      const a = (2 * Math.PI * j) / sections,
        front = Math.cos(a),
        side = Math.sin(a);
      const hairline = 0.62 * front - 0.1 - 0.22 * Math.exp(-(Math.abs(front - 0.22) ** 2) / 0.025);
      const lat = T.MathUtils.lerp(hairline, Math.PI / 2 - 0.001, i / 13);
      const r = Math.cos(lat);
      scalp.push(
        0.103 * r * side + 0.003 * (1 - r),
        0.731 + 0.106 * Math.sin(lat),
        -0.004 + 0.118 * r * front + (0.008 * Math.max(0, front) * i) / 13
      );
      if (i) {
        const b = (i - 1) * sections + j,
          e = (i - 1) * sections + ((j + 1) % sections);
        triangles.push(b, e, b + sections, e, e + sections, b + sections);
      }
    }
  }
  surface(root, scalp, triangles, c.hair);
  oval(root, [0, 0.68, 0.096], [0.018, 0.026, 0.022], c.skin);
  path(
    root,
    [
      [-0.022, 0.644, 0.089],
      [0, 0.642, 0.094],
      [0.022, 0.644, 0.089]
    ],
    0.002,
    c.lip
  );
  for (const side of [-1, 1]) {
    oval(root, [side * 0.09, 0.683, -0.001], [0.017, 0.025, 0.014], c.skin);
    oval(root, [side * 0.036, 0.705, 0.089], [0.013, 0.0038, 0.004], c.eye);
    path(
      root,
      [
        [side * 0.021, 0.716, 0.097],
        [side * 0.037, 0.72, 0.091],
        [side * 0.054, 0.717, 0.08]
      ],
      0.0038,
      c.hair
    );
  }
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
function limbSkin(parent, rows, target, isArm) {
  const sides = 32,
    indices = [];
  for (let i = 1; i < rows.length; i++) {
    for (let j = 0; j < sides; j++) {
      const a = (i - 1) * sides + j,
        b = (i - 1) * sides + ((j + 1) % sides);
      indices.push(a, b, a + sides, b, b + sides, a + sides);
    }
  }
  const body = surface(parent, new Float32Array(rows.length * sides * 3), indices, c.skin);
  body.frustumCulled = false;
  const patches = isArm
    ? { SHOULDERS: [-0.12, 0.34], BICEPS: [0.28, 0.83], TRICEPS: [0.26, 0.89] }
    : { QUADS: [0.38, 0.9], HAMSTRINGS: [0.39, 0.86], CALVES: [1.15, 1.65] };
  const patch = patches[target];
  const skinColor = new T.Color(c.skin),
    highlight = new T.Color(c.muscle);
  let colors;
  if (patch) {
    body.material = body.material.clone();
    body.material.color.set(0xffffff);
    body.material.vertexColors = true;
    colors = new T.Float32BufferAttribute(new Float32Array(rows.length * sides * 3), 3);
    body.geometry.setAttribute('color', colors);
  }
  const position = body.geometry.attributes.position;
  return (a, b, d) => {
    const upper = b.clone().sub(a),
      lower = d.clone().sub(b);
    const u = upper.clone().normalize(),
      l = lower.clone().normalize();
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
        if (colors) {
          const normal = vertex.clone().sub(center).normalize();
          let facing = normal.dot(forward);
          if (target === 'QUADS') facing *= -1;
          if (target === 'BICEPS' || target === 'TRICEPS') {
            const bend = l.clone().addScaledVector(u, -l.dot(u)).normalize();
            facing = normal.dot(bend) * (target === 'BICEPS' ? 1 : -1);
          }
          if (target === 'SHOULDERS') facing = normal.dot(across) * Math.sign(a.x);
          const along = (f - patch[0]) / (patch[1] - patch[0]);
          // The deltoid wraps the humeral head. Keep its cap visible when
          // the upper arm rotates toward or away from the camera.
          const shoulder = target === 'SHOULDERS';
          const cap = shoulder && f >= -0.12 && f <= 0.12;
          const coverage = shoulder ? 1.8 : 1.25;
          const selected =
            cap || (along > 0 && along < 1 && facing > 1 - coverage * Math.sin(Math.PI * along));
          const color = selected ? highlight : skinColor;
          colors.setXYZ(i * sides + j, color.r, color.g, color.b);
        }
      }
    });
    position.needsUpdate = true;
    if (colors) colors.needsUpdate = true;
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
  [0.12, 0.081, 0.084],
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
function sneaker(root) {
  const g = group(root);
  loft(
    g,
    [
      [-0.092, 0.052, 0.127, 0.052],
      [-0.086, 0.056, 0.139, 0.058],
      [-0.07, 0.057, 0.14, 0.058]
    ],
    c.sole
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
  for (const z of [0.05, 0.074, 0.098]) {
    const y = 0.031 - z * 0.48;
    path(
      g,
      [
        [-0.032, y - 0.005, z],
        [0, y + 0.005, z + 0.007],
        [0.032, y - 0.005, z]
      ],
      0.0035,
      c.sole
    );
  }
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
  const surfaces = torso(root, spec.muscle);
  root.position.set(...spec.trunk.pelvis);
  root.rotation.x = rad(spec.trunk.pitch[0]);
  const curl = spec.trunk.pitch[0] === spec.trunk.pitch[1] ? null : spinalFlexion(surfaces);
  const limbs = [-1, 1].map((side) => {
    const upper = group(scene),
      fore = group(scene),
      thigh = group(scene),
      shin = group(scene);
    const armSkin = limbSkin(scene, armProfile, spec.muscle, true),
      legSkin = limbSkin(scene, legProfile, spec.muscle, false);
    loft(
      thigh,
      [
        [-0.035, 0.077, 0.085],
        [0.012, 0.094, 0.103],
        [0.082, 0.101, 0.109],
        [0.152, 0.093, 0.101],
        [0.195, 0.089, 0.093]
      ],
      c.shorts
    );
    loft(
      thigh,
      [
        [0.182, 0.091, 0.096],
        [0.196, 0.09, 0.095]
      ],
      c.trim
    );
    const foot = sneaker(scene),
      palm = spec.arms.left?.support && side < 0 ? supportedHand(scene, side) : hand(scene, side);
    const toeFlex = spec.legs.toePivot ? flexForefoot(foot) : null;
    return { upper, fore, thigh, shin, foot, palm, armSkin, legSkin, toeFlex };
  });
  function update(p, kit) {
    if (spec.rig === 'articulated') {
      root.position.copy(p.pelvis);
      root.rotation.x = p.pitch;
    }
    if (curl && spec.rig !== 'articulated') curl(p.pitch - root.rotation.x);
    p.sides.forEach(({ side, shoulder, elbow, grip, hip, knee, ankle, footPitch }, i) => {
      const { upper, fore, thigh, shin, foot, palm, armSkin, legSkin } = limbs[i];
      armSkin(shoulder, elbow, grip);
      legSkin(hip, knee, ankle);
      segment(upper, shoulder, elbow);
      segment(fore, elbow, grip);
      segment(thigh, hip, knee);
      segment(shin, knee, ankle);
      foot.position.copy(ankle);
      foot.rotation.set(footPitch, rad((spec.legs.toeOut ?? 0) * side), 0, 'YXZ');
      limbs[i].toeFlex?.(footPitch);
      palm.position.copy(grip);
      if (side < 0 && spec.arms.left?.support) return;
      let axis =
        spec.apparatus.kind === 'dumbbells' || spec.apparatus.gripAxis === 'z'
          ? Z.clone().multiplyScalar(-side)
          : X;
      if (spec.apparatus.cable?.rope || spec.apparatus.pecDeck || spec.apparatus.lateral) {
        const handle = kit.handles[i];
        axis = kit.axis.clone().applyQuaternion(handle.getWorldQuaternion(new T.Quaternion()));
      }
      const wrist = elbow.clone().sub(grip);
      wrist.addScaledVector(axis, -wrist.dot(axis)).normalize();
      palm.quaternion.setFromRotationMatrix(
        new T.Matrix4().makeBasis(axis, wrist, axis.clone().cross(wrist))
      );
    });
  }
  return { update, root, limbs };
}
