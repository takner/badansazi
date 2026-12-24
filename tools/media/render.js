import { matContacts } from './mat.js';
import { T, v } from './geometry.js';
import { athlete } from './athlete.js';
import { equipment } from './equipment.js';
import { rigChecks } from './checks.js';
import { evaluate } from './rig.js';

export function render(spec, steps) {
  const [w, h] = spec.size;
  const scene = new T.Scene();

  const renderer = new T.WebGLRenderer({
    alpha: true,
    antialias: true,
    preserveDrawingBuffer: true
  });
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
  scene.add(new T.HemisphereLight(0xf5f8ff, 0x9ba9bc, 1.55));
  const sun = new T.DirectionalLight(0xfff9ed, 2.3);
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
  sun.shadow.mapSize.set(768, 768);
  sun.shadow.radius = 4;
  sun.shadow.blurSamples = 8;
  sun.shadow.normalBias = 0.004;
  sun.shadow.bias = -0.00025;
  const fill = new T.DirectionalLight(0xe0f3ff, 1.05);
  fill.position.set(-2, 3, -3);
  scene.add(fill);
  const start = scene.children.length;
  const figure = athlete(scene, spec),
    parts = scene.children.slice(start),
    kit = equipment(scene, spec);
  scene.traverse((m) => {
    if (m.isMesh) {
      m.castShadow = true;
      m.receiveShadow = true;
    }
  });
  if (spec.camera.fit) {
    camera.updateMatrixWorld();
    const bounds = new T.Box2();
    for (const phase of [0, spec.turn / 2, spec.turn]) {
      const p = evaluate(spec, phase);
      kit.update(p);
      figure.update(p, kit);
      scene.updateMatrixWorld(true);
      scene.traverse((m) => {
        if (!m.isMesh) return;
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
  // Ground contact falls off smoothly, including at the edges of the card.
  const canvas = document.createElement('canvas');
  canvas.width = canvas.height = 128;
  const ctx = canvas.getContext('2d');
  const fade = ctx.createRadialGradient(64, 64, 0, 64, 64, 64);
  fade.addColorStop(0, 'rgba(8,16,24,.44)');
  fade.addColorStop(1, 'rgba(8,16,24,0)');
  ctx.fillStyle = fade;
  ctx.fillRect(0, 0, 128, 128);
  const mat = new T.MeshBasicMaterial({
    map: new T.CanvasTexture(canvas),
    transparent: true,
    depthWrite: false
  });
  function shadow(x, z, w, d) {
    const m = new T.Mesh(new T.PlaneGeometry(w, d), mat);
    m.rotation.x = -Math.PI / 2;
    m.position.set(x, -0.004, z);
    scene.add(m);
    return m;
  }
  const feet = figure.limbs.map(() => shadow(0, 0, 0.36, 0.52));
  const bases = [];
  scene.traverse((m) => {
    if (
      m.isMesh &&
      m.geometry.type === 'BoxGeometry' &&
      m.position.y <= 0.05 &&
      m.scale.x + m.scale.z > 0.27
    )
      bases.push(m.getWorldPosition(v()));
  });
  if (!spec.apparatus.mat) for (const pos of bases) shadow(pos.x, pos.z, 0.76, 0.42);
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
      feet.forEach((m, k) => {
        const { ankle } = p.sides[k];
        m.visible = !spec.apparatus.mat && ankle.y < 0.19;
        m.position.set(ankle.x, -0.004, ankle.z + 0.055);
      });
      if (spec.kind === 'HOME') {
        for (const contact of matContacts(spec, parts)) {
          const p = contact.getCenter(v()),
            size = contact.getSize(v());
          const patch = shadow(p.x, p.z, size.x + 0.11, size.z + 0.125);
          patch.position.y = 0.0004;
        }
      }
      renderer.render(scene, camera);
      frames.push(renderer.domElement.toDataURL('image/png').split(',')[1]);
    }
  }
  renderer.dispose();
  return frames;
}
