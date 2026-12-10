import { T, v } from './geometry.js';
import { athlete } from './athlete.js';
import { equipment } from './equipment.js';
import { evaluate, lengths } from './rig.js';

const background = 0xe5e8e4;
const tolerance = 1e-5;
function near(a, b, description, tol = tolerance) {
  if (!Number.isFinite(a) || Math.abs(a - b) > tol)
    throw Error(description + ' (' + a + ' vs ' + b + ')');
}
export function render(spec, steps) {
  const [w, h] = spec.size;
  const scene = new T.Scene();
  scene.background = new T.Color(background);
  const renderer = new T.WebGLRenderer({ antialias: true, preserveDrawingBuffer: true });
  renderer.setSize(w * 1.5, h * 1.5, false);
  renderer.shadowMap.enabled = true;
  renderer.shadowMap.type = T.VSMShadowMap;
  const height = spec.camera.height;
  const camera = new T.OrthographicCamera(
    (-height * w) / h / 2,
    (height * w) / h / 2,
    height / 2,
    -height / 2,
    0.1,
    20
  );
  const target = v(...spec.camera.target);
  camera.position.copy(
    v(...spec.camera.direction)
      .normalize()
      .multiplyScalar(5)
      .add(target)
  );
  camera.lookAt(target);
  scene.add(new T.HemisphereLight(0xfffaf2, 0xa5b5bc, 1.85));
  const sun = new T.DirectionalLight(0xfff1e0, 2.35);
  sun.position.set(3, 6, 2);
  sun.target.position.set(0, 0.65, 0);
  scene.add(sun, sun.target);
  sun.castShadow = true;
  Object.assign(sun.shadow.camera, {
    left: -1.7,
    right: 1.7,
    top: 1.7,
    bottom: -1.7,
    near: 0.5,
    far: 12
  });
  sun.shadow.mapSize.set(1024, 1024);
  sun.shadow.radius = 4;
  sun.shadow.blurSamples = 8;
  sun.shadow.normalBias = 0.004;
  sun.shadow.bias = -0.00025;
  const fill = new T.DirectionalLight(0xe0f3ff, 1.05);
  fill.position.set(-2, 3, -3);
  scene.add(fill);
  const figure = athlete(scene, spec),
    kit = equipment(scene, spec);
  scene.traverse((m) => {
    if (m.isMesh) {
      m.castShadow = true;
      m.receiveShadow = true;
    }
  });
  const floor = new T.Mesh(
    new T.PlaneGeometry(50, 50),
    new T.ShadowMaterial({ color: 0x566468, opacity: 0.095 })
  );
  floor.rotation.x = -Math.PI / 2;
  floor.position.y = -0.004;
  floor.receiveShadow = true;
  scene.add(floor);
  if (spec.camera.fit) {
    camera.updateMatrixWorld();
    const bounds = new T.Box2();
    for (const phase of [0, spec.turn / 2, spec.turn]) {
      const p = evaluate(spec, phase);
      figure.update(p);
      kit.update(p);
      scene.updateMatrixWorld(true);
      scene.traverse((m) => {
        if (!m.isMesh || m === floor) return;
        const g = m.geometry;
        g.computeBoundingBox();
        const { min, max } = g.boundingBox;
        for (const x of [min.x, max.x])
          for (const y of [min.y, max.y])
            for (const z of [min.z, max.z]) {
              const pt = v(x, y, z)
                .applyMatrix4(m.matrixWorld)
                .applyMatrix4(camera.matrixWorldInverse);
              bounds.expandByPoint(new T.Vector2(pt.x, pt.y));
            }
      });
    }
    const center = bounds.getCenter(new T.Vector2()),
      size = bounds.getSize(new T.Vector2());
    const extent = (Math.max(size.y, (size.x * h) / w) * 1.075) / 2;
    camera.left = center.x - (extent * w) / h;
    camera.right = center.x + (extent * w) / h;
    camera.bottom = center.y - extent;
    camera.top = center.y + extent;
    camera.updateProjectionMatrix();
  }
  const first = evaluate(spec, 0),
    frames = [];
  const gripOffsets = [],
    plantedToes = [];
  // Also evaluate the next cycle's first pose without encoding a duplicate endpoint.
  for (let i = 0; i <= steps; i++) {
    const p = evaluate(spec, i / steps);
    figure.update(p);
    kit.update(p);
    scene.updateMatrixWorld(true);
    p.sides.forEach((j, k) => {
      const limb = figure.limbs[k],
        ref = first.sides[k];
      const chain = [
        ['upper', 'fore', 'upperArm'],
        ['fore', 'palm', 'elbowToGrip'],
        ['thigh', 'shin', 'thigh'],
        ['shin', 'foot', 'shin']
      ];
      for (const [a, b, key] of chain)
        near(limb[a].position.distanceTo(limb[b].position), lengths[key], key);
      if (kit.handles[k]) {
        const grip = kit.handles[k].worldToLocal(limb.palm.getWorldPosition(v()));
        const axial = grip.dot(kit.axis);
        if (i === 0) gripOffsets[k] = axial;
        near(axial, gripOffsets[k], 'grip sliding along handle');
        near(grip.addScaledVector(kit.axis, -axial).length(), 0, 'grip off handle');
        if (Math.abs(axial) > kit.half) throw Error('grip beyond handle');
      }
      if (spec.legs.mode === 'planted') {
        const toe = limb.foot.localToWorld(v(0, -0.092, 0.14));
        if (i === 0) plantedToes[k] = toe;
        near(toe.distanceTo(plantedToes[k]), 0, 'toe drift');
        near(limb.foot.position.distanceTo(ref.ankle), 0, 'foot drift');
        near(limb.foot.localToWorld(v(0, -0.092, 0)).y, 0, 'sole off ground');
      }
      if (spec.apparatus.kind === 'overhead') {
        near(j.shoulder.distanceTo(ref.shoulder), 0, 'shoulder sway');
        near(j.grip.distanceTo(ref.grip), 0, 'grip drift');
      }
      if (kit.pad) {
        // Intersect an actual support surface with the bench at a torso contact landmark.
        const press = spec.apparatus.kind === 'press';
        const bodyPoint = figure.root.localToWorld(press ? v(0, 0.466, -0.11) : v(0, 0.41, 0.132));
        const local = kit.pad.worldToLocal(bodyPoint);
        const gap = press ? local.y - 0.044 : -local.z - 0.037;
        near(gap, 0, 'torso/bench gap', 0.01);
        if (
          Math.abs(local.x) > 0.14 ||
          Math.abs(press ? local.z : local.y) > (press ? 0.595 : 0.33)
        )
          throw Error('contact beyond pad');
      }
      if (Math.min(j.hip.y, j.knee.y, j.elbow.y, j.grip.y) < 0.047)
        throw Error('Non-foot floor contact');
      if (i === steps) {
        for (const name of ['shoulder', 'elbow', 'grip', 'hip', 'knee', 'ankle'])
          near(j[name].distanceTo(ref[name]), 0, 'loop ' + name);
        near(j.footPitch, ref.footPitch, 'loop foot rotation');
      }
    });
    if (i < steps) {
      renderer.render(scene, camera);
      frames.push(renderer.domElement.toDataURL('image/png').split(',')[1]);
    }
  }
  renderer.dispose();
  return frames;
}
