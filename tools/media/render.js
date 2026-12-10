import { T, v } from './geometry.js';
import { athlete } from './athlete.js';
import { equipment } from './equipment.js';
import { rigChecks } from './checks.js';
import { evaluate } from './rig.js';

const background = 0xe5e8e4;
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
      kit.update(p);
      figure.update(p, kit);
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
  const frames = [];
  const check = rigChecks(spec, figure, kit, steps);
  // Also evaluate the next cycle's first pose without encoding a duplicate endpoint.
  for (let i = 0; i <= steps; i++) {
    const p = evaluate(spec, i / steps);
    kit.update(p);
    figure.update(p, kit);
    scene.updateMatrixWorld(true);
    check(p, i);
    if (i < steps) {
      renderer.render(scene, camera);
      frames.push(renderer.domElement.toDataURL('image/png').split(',')[1]);
    }
  }
  renderer.dispose();
  return frames;
}
