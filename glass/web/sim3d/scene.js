// 3D sahne: Blender'da üretilen gözlük ve bileklik modelleri (web/assets/*.glb), stüdyo ışığı, dış görünüm.
// Dış görünümde gözlük ekranı (#display) CSS3D ile sağ lensteki dalga kılavuzunun üstüne yerleşir.
import * as THREE from "three";
import { GLTFLoader } from "three/addons/loaders/GLTFLoader.js";
import { OrbitControls } from "three/addons/controls/OrbitControls.js";
import { RoomEnvironment } from "three/addons/environments/RoomEnvironment.js";
import { CSS3DRenderer, CSS3DObject } from "three/addons/renderers/CSS3DRenderer.js";

export function webglAvailable() {
  try {
    return !!document.createElement("canvas").getContext("webgl2");
  } catch {
    return false;
  }
}

export async function createScene(host, displayEl, overlayEl) {
  const renderer = new THREE.WebGLRenderer({ antialias: true, powerPreference: "high-performance" });
  renderer.setPixelRatio(Math.min(devicePixelRatio, 2));
  renderer.toneMapping = THREE.ACESFilmicToneMapping;
  renderer.toneMappingExposure = 1.05;
  renderer.shadowMap.enabled = true;
  renderer.shadowMap.type = THREE.PCFSoftShadowMap;
  host.appendChild(renderer.domElement);

  const css = new CSS3DRenderer();
  css.domElement.style.pointerEvents = "none";
  host.appendChild(css.domElement);

  // ---- Stüdyo sahnesi (dış görünüm)
  const scene = new THREE.Scene();
  scene.background = new THREE.Color(0x16191e);
  const pmrem = new THREE.PMREMGenerator(renderer);
  scene.environment = pmrem.fromScene(new RoomEnvironment(), 0.04).texture;
  scene.environmentIntensity = 0.9;

  const key = new THREE.DirectionalLight(0xffffff, 2.2);
  key.position.set(-0.4, 0.6, 0.35);
  key.castShadow = true;
  key.shadow.mapSize.set(2048, 2048);
  key.shadow.camera.near = 0.05;
  key.shadow.camera.far = 2;
  key.shadow.camera.left = key.shadow.camera.bottom = -0.25;
  key.shadow.camera.right = key.shadow.camera.top = 0.25;
  key.shadow.radius = 6;
  key.shadow.bias = -0.0004;
  scene.add(key);

  const camera = new THREE.PerspectiveCamera(32, 1, 0.01, 20);
  camera.position.set(-0.07, 0.035, -0.17); // kullanıcının arkasından-sağından: ekran sağ lenste görünür
  const controls = new OrbitControls(camera, renderer.domElement);
  controls.target.set(-0.03, 0.0, 0.0);
  controls.enableDamping = true;
  controls.minDistance = 0.12;
  controls.maxDistance = 1.2;
  controls.enabled = false;

  // ---- Modeller
  const loader = new GLTFLoader();
  const [glassesGltf, bandGltf] = await Promise.all([
    loader.loadAsync("assets/glasses.glb"),
    loader.loadAsync("assets/band.glb"),
  ]);
  const glasses = glassesGltf.scene;
  const band = bandGltf.scene;
  const acetate = [];
  for (const root of [glasses, band]) {
    root.traverse((o) => {
      if (!o.isMesh) return;
      o.castShadow = true;
      o.receiveShadow = true;
      const m = o.material;
      if (m && m.name && m.name.startsWith("Asetat")) acetate.push({ m, map: m.map, color: m.color.clone() });
    });
  }
  scene.add(glasses);
  band.position.set(0.11, 0, 0.07);
  band.rotation.set(0, -0.6, 0);
  scene.add(band);

  // Zemin: gölge alan koyu stüdyo zemini
  const box = new THREE.Box3().setFromObject(glasses);
  const bandBox = new THREE.Box3().setFromObject(band);
  band.position.y += box.min.y - bandBox.min.y;
  const floor = new THREE.Mesh(
    new THREE.CircleGeometry(1.2, 96),
    new THREE.MeshStandardMaterial({ color: 0x24282e, roughness: 0.8, metalness: 0 }),
  );
  floor.rotation.x = -Math.PI / 2;
  floor.position.y = box.min.y - 0.0005;
  floor.receiveShadow = true;
  scene.add(floor);

  // ---- HUD'un lens üstündeki yeri: Blender'daki "Dalga_kilavuzu" parçası
  const wg = glasses.getObjectByName("Dalga_kilavuzu");
  const wgBox = new THREE.Box3().setFromObject(wg || glasses);
  const wgCenter = wgBox.getCenter(new THREE.Vector3());
  const wgSize = wgBox.getSize(new THREE.Vector3());
  let hud = null;
  let hudHidden = false;

  // CSS3D katmanı derinlik tamponuna girmez: sap/menteşe önüne geçtiğinde ışın testiyle gizlenir.
  // Saydam parçalar (lens, dalga kılavuzu) örtmez.
  const occluders = [];
  glasses.traverse((o) => {
    if (!o.isMesh || o === wg) return;
    const m = Array.isArray(o.material) ? o.material[0] : o.material;
    if (m && (m.transparent || (m.transmission || 0) > 0 || m.opacity < 1)) return;
    occluders.push(o);
  });
  const ray = new THREE.Raycaster();
  const probe = new THREE.Vector3();
  const toHud = new THREE.Vector3();
  // Ekranın merkezi ve 4 köşesi (CSS3D yerel birimi: piksel). Biri bile örtülüyse katman gizlenir;
  // CSS katmanı kısmen kırpılamadığı için yarım örtülü ekran sapın üstünde çizilmesin.
  const probes = [[0, 0], [-290, -290], [290, -290], [-290, 290], [290, 290]];
  function occluded(lx, ly) {
    probe.set(lx, ly, 0).applyMatrix4(hud.matrixWorld);
    toHud.subVectors(probe, camera.position);
    const dist = toHud.length();
    ray.set(camera.position, toHud.normalize());
    ray.far = dist - 0.001;
    return ray.intersectObjects(occluders, false).length > 0;
  }
  function updateOcclusion() {
    if (!hud) return;
    hud.updateMatrixWorld();
    const hidden = probes.some(([x, y]) => occluded(x, y));
    if (hidden !== hudHidden) {
      hudHidden = hidden;
      displayEl.style.visibility = hidden ? "hidden" : "";
    }
  }

  // ---- Göz görünümü yedeği: kamera yoksa içinden bakılan 3D oda
  const room = new RoomEnvironment();
  const eyeCam = new THREE.PerspectiveCamera(70, 1, 0.05, 50);
  eyeCam.position.set(0, 0.2, 2.5);

  let view = "goz";
  let bg = "kamera";
  let fps = 0;
  let frames = 0;
  let last = performance.now();
  let bandPulse = 0;
  const bandLed = band.getObjectByName("Durum_isigi");

  function resize() {
    const w = host.clientWidth || 1;
    const h = host.clientHeight || 1;
    renderer.setSize(w, h, false);
    renderer.domElement.style.width = "100%";
    renderer.domElement.style.height = "100%";
    css.setSize(w, h);
    camera.aspect = eyeCam.aspect = w / h;
    camera.updateProjectionMatrix();
    eyeCam.updateProjectionMatrix();
  }
  new ResizeObserver(resize).observe(host);
  resize();

  function attachHud() {
    hud = new CSS3DObject(displayEl);
    const s = Math.max(wgSize.x, 0.012) / 600;
    hud.scale.set(s, s, s);
    hud.position.copy(wgCenter).add(new THREE.Vector3(0, 0, -0.0016)); // lensin kullanıcı tarafı
    hud.rotation.y = Math.PI; // kullanıcıya (-Z) bakar; önden bakınca arka yüz gizli
    scene.add(hud);
  }

  function detachHud() {
    if (!hud) return;
    scene.remove(hud); // CSS3DObject öğeyi DOM'dan çıkarır
    hud = null;
    hudHidden = false;
    displayEl.style.visibility = "";
    for (const p of ["position", "transform", "pointerEvents", "userSelect", "width"]) displayEl.style[p] = "";
    overlayEl.appendChild(displayEl);
  }

  function setView(v) {
    view = v;
    if (v === "dis") {
      if (!hud) attachHud();
      controls.enabled = true;
    } else {
      detachHud();
      controls.enabled = false;
    }
  }

  function setBackground(b) { bg = b; }

  function setColor(variant) {
    for (const a of acetate) {
      if (variant === "siyah") {
        a.m.map = null;
        a.m.color.setRGB(0.012, 0.012, 0.014);
      } else {
        a.m.map = a.map;
        a.m.color.copy(a.color);
      }
      a.m.needsUpdate = true;
    }
  }

  function pulseBand() { bandPulse = 1; }

  const clock = new THREE.Clock();
  renderer.setAnimationLoop(() => {
    const dt = clock.getDelta();
    frames++;
    const now = performance.now();
    if (now - last >= 1000) {
      fps = (frames * 1000) / (now - last);
      frames = 0;
      last = now;
    }
    if (bandLed && bandLed.material) {
      bandPulse = Math.max(0, bandPulse - dt * 4); // tek yumuşak parlama, yanıp sönme yok
      bandLed.material.emissiveIntensity = 1 + bandPulse * 6;
    }
    if (view === "dis") {
      controls.update();
      updateOcclusion();
      renderer.render(scene, camera);
      css.render(scene, camera);
    } else if (bg === "oda") {
      const t = now / 1000;
      eyeCam.position.x = Math.sin(t * 0.3) * 0.08; // hafif baş hareketi
      eyeCam.lookAt(Math.sin(t * 0.2) * 0.3, 0.6, -4);
      renderer.render(room, eyeCam);
    } else {
      renderer.clear();
    }
  });

  // Test ve tanıtım için: dış görünüm kamerasını belirli bir noktaya taşı
  function lookFrom(x, y, z) {
    camera.position.set(x, y, z);
    controls.update();
    updateOcclusion();
  }

  return { setView, setBackground, setColor, pulseBand, lookFrom, hudHidden: () => hudHidden, fps: () => fps, view: () => view };
}
