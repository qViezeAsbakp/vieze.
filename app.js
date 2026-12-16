import { GestureDetector } from './gestures.js';

const MEDIAPIPE_URL = './vendor/mediapipe/vision_bundle.mjs';
const WASM_PATH = new URL('./vendor/mediapipe/wasm', import.meta.url).href;
const MODEL_PATH = new URL('./models/hand_landmarker.task', import.meta.url).href;

const $ = (id) => document.getElementById(id);
const video = $('video');
const canvas = $('overlay');
const ctx = canvas.getContext('2d');
const statusEl = $('status');
const cameraMsg = $('cameraMsg');
const msgTitle = $('msgTitle');
const msgBody = $('msgBody');
const startBtn = $('startBtn');
const stopBtn = $('stopBtn');
const flash = $('flash');

const detector = new GestureDetector();
let landmarker = null;
let landmarkerPromise = null;
let stream = null;
let running = false;
let lastVideoTime = -1;
let rafId = 0;

// ---------- Estado / mensajes ----------

function setStatus(state, text) {
  statusEl.dataset.state = state;
  statusEl.textContent = text;
}

function showMessage(title, body, { error = false, button = 'Permitir cámara y empezar' } = {}) {
  msgTitle.textContent = title;
  msgBody.textContent = body;
  cameraMsg.classList.toggle('error', error);
  startBtn.textContent = button;
  startBtn.hidden = !button;
  startBtn.disabled = false;
  cameraMsg.hidden = false;
}

function cameraErrorText(err) {
  switch (err && err.name) {
    case 'NotAllowedError':
    case 'PermissionDeniedError':
      return ['Permiso de cámara denegado',
        'Toca el ícono de candado o cámara en la barra de direcciones, permite la cámara para este sitio y pulsa "Reintentar".'];
    case 'NotFoundError':
    case 'DevicesNotFoundError':
      return ['No se encontró ninguna cámara', 'Conecta una cámara y pulsa "Reintentar".'];
    case 'NotReadableError':
    case 'TrackStartError':
      return ['La cámara está ocupada', 'Otra app (Zoom, Meet, otra pestaña...) la está usando. Ciérrala y pulsa "Reintentar".'];
    case 'OverconstrainedError':
      return ['La cámara no es compatible', 'No admite la configuración pedida. Pulsa "Reintentar" para usar una configuración básica.'];
    case 'SecurityError':
      return ['Cámara bloqueada por seguridad', 'Abre la app desde https:// o desde localhost.'];
    case 'NotSupportedError':
      return ['El navegador no permite la cámara aquí', 'Abre la app en Chrome, Edge, Firefox o Safari desde https:// o localhost (no dentro de otra app).'];
    case 'AbortError':
      return ['No se pudo iniciar la cámara', 'Hubo un problema de hardware. Pulsa "Reintentar".'];
    default:
      return ['No se pudo iniciar la cámara', (err && err.message) || 'Error desconocido. Pulsa "Reintentar".'];
  }
}

// Revisa antes de pedir permiso si el navegador puede usar la cámara.
function checkSupport() {
  if (!window.isSecureContext) {
    showMessage('Se necesita una conexión segura',
      'El navegador solo da acceso a la cámara en páginas https:// o en localhost. Abre la app con una de esas direcciones.',
      { error: true, button: '' });
    setStatus('error', 'Sin acceso a cámara');
    return false;
  }
  if (!navigator.mediaDevices || !navigator.mediaDevices.getUserMedia) {
    showMessage('Tu navegador no permite usar la cámara',
      'Usa una versión reciente de Chrome, Edge, Firefox o Safari.', { error: true, button: '' });
    setStatus('error', 'Navegador no compatible');
    return false;
  }
  return true;
}

async function watchPermission() {
  try {
    const perm = await navigator.permissions.query({ name: 'camera' });
    if (perm.state === 'denied') {
      showMessage('Permiso de cámara denegado',
        'Este sitio tiene la cámara bloqueada. Permítela desde el ícono de candado en la barra de direcciones y pulsa "Reintentar".',
        { error: true, button: 'Reintentar' });
    }
    perm.onchange = () => {
      if (perm.state === 'denied' && running) {
        stopCamera();
        showMessage('Se quitó el permiso de cámara', 'Vuelve a permitirla para seguir usando los gestos.',
          { error: true, button: 'Reintentar' });
      }
    };
  } catch { /* Algunos navegadores no soportan consultar este permiso: no pasa nada. */ }
}

// ---------- MediaPipe ----------

function loadLandmarker() {
  if (!landmarkerPromise) {
    landmarkerPromise = (async () => {
      const { FilesetResolver, HandLandmarker } = await import(MEDIAPIPE_URL);
      const fileset = await FilesetResolver.forVisionTasks(WASM_PATH);
      const make = (delegate) => HandLandmarker.createFromOptions(fileset, {
        baseOptions: { modelAssetPath: MODEL_PATH, delegate },
        runningMode: 'VIDEO',
        numHands: 1,
        minHandDetectionConfidence: 0.6,
        minHandPresenceConfidence: 0.6,
        minTrackingConfidence: 0.5,
      });
      try {
        return await make('GPU');
      } catch (e) {
        console.warn('GPU no disponible, usando CPU', e);
        return await make('CPU');
      }
    })().catch((e) => { landmarkerPromise = null; throw e; });
  }
  return landmarkerPromise;
}

// ---------- Cámara ----------

async function openCamera() {
  const preferred = { video: { facingMode: 'user', width: { ideal: 640 }, height: { ideal: 480 } }, audio: false };
  try {
    return await navigator.mediaDevices.getUserMedia(preferred);
  } catch (err) {
    if (err.name === 'OverconstrainedError' || err.name === 'NotReadableError') {
      return await navigator.mediaDevices.getUserMedia({ video: true, audio: false });
    }
    throw err;
  }
}

async function startCamera() {
  if (!checkSupport()) return;
  startBtn.disabled = true;
  startBtn.textContent = 'Esperando permiso…';
  setStatus('loading', 'Pidiendo permiso…');

  const modelReady = loadLandmarker(); // carga en paralelo mientras el usuario acepta

  try {
    stream = await openCamera();
  } catch (err) {
    console.error(err);
    const [title, body] = cameraErrorText(err);
    showMessage(title, body, { error: true, button: 'Reintentar' });
    setStatus('error', 'Sin cámara');
    return;
  }

  stream.getVideoTracks().forEach((track) => {
    track.addEventListener('ended', () => {
      if (!running) return;
      stopCamera();
      showMessage('Se perdió la cámara', 'La cámara se desconectó o la usa otra app. Pulsa "Reintentar".',
        { error: true, button: 'Reintentar' });
      setStatus('error', 'Cámara desconectada');
    });
  });

  video.srcObject = stream;
  try {
    await video.play();
  } catch (err) {
    console.error(err);
  }

  startBtn.textContent = 'Cargando detector de manos…';
  setStatus('loading', 'Cargando detector…');
  try {
    landmarker = await modelReady;
  } catch (err) {
    console.error(err);
    stopCamera();
    showMessage('No se pudo cargar el detector de manos',
      'Revisa tu conexión y pulsa "Reintentar". Si sigue fallando, prueba con Chrome o Edge actualizados.',
      { error: true, button: 'Reintentar' });
    setStatus('error', 'Error del detector');
    return;
  }

  cameraMsg.hidden = true;
  stopBtn.hidden = false;
  running = true;
  detector.reset();
  lastVideoTime = -1;
  setStatus('ready', 'Muestra tu mano');
  rafId = requestAnimationFrame(loop);
}

function stopCamera() {
  running = false;
  cancelAnimationFrame(rafId);
  if (stream) stream.getTracks().forEach((t) => t.stop());
  stream = null;
  video.srcObject = null;
  ctx.clearRect(0, 0, canvas.width, canvas.height);
  stopBtn.hidden = true;
  detector.lost();
}

// ---------- Bucle de detección ----------

const CONNECTIONS = [
  [0, 1], [1, 2], [2, 3], [3, 4], [0, 5], [5, 6], [6, 7], [7, 8],
  [5, 9], [9, 10], [10, 11], [11, 12], [9, 13], [13, 14], [14, 15], [15, 16],
  [13, 17], [17, 18], [18, 19], [19, 20], [0, 17],
];

function drawHand(lm) {
  const w = canvas.width, h = canvas.height;
  ctx.lineWidth = 3;
  ctx.strokeStyle = 'rgba(79,140,255,.9)';
  ctx.beginPath();
  for (const [a, b] of CONNECTIONS) {
    ctx.moveTo(lm[a].x * w, lm[a].y * h);
    ctx.lineTo(lm[b].x * w, lm[b].y * h);
  }
  ctx.stroke();
  ctx.fillStyle = '#3ccf8e';
  for (const p of lm) {
    ctx.beginPath();
    ctx.arc(p.x * w, p.y * h, 4, 0, Math.PI * 2);
    ctx.fill();
  }
}

let handVisible = false;

function loop() {
  if (!running) return;
  rafId = requestAnimationFrame(loop);
  if (video.readyState < 2 || video.currentTime === lastVideoTime) return;
  lastVideoTime = video.currentTime;

  if (canvas.width !== video.videoWidth) {
    canvas.width = video.videoWidth;
    canvas.height = video.videoHeight;
  }

  let result;
  const now = performance.now();
  try {
    result = landmarker.detectForVideo(video, now);
  } catch (err) {
    console.error(err);
    return;
  }

  ctx.clearRect(0, 0, canvas.width, canvas.height);
  const lm = result.landmarks && result.landmarks[0];
  if (lm) {
    drawHand(lm);
    if (!handVisible) { handVisible = true; setStatus('hand', 'Mano detectada'); }
    const gesture = detector.update(lm, now);
    if (gesture) handleGesture(gesture, 'mano');
  } else {
    if (handVisible) { handVisible = false; setStatus('ready', 'Muestra tu mano'); }
    detector.lost();
  }
}

// Pausar cuando la pestaña no está visible (ahorra batería y evita saltos).
document.addEventListener('visibilitychange', () => {
  if (document.hidden) detector.lost();
});

// ---------- Acciones de la demo ----------

const ITEMS = [
  { icon: '🎵', name: 'Música', text: 'Tu lista de reproducción favorita.' },
  { icon: '📷', name: 'Fotos', text: 'Recuerdos de tus últimos viajes.' },
  { icon: '🗺️', name: 'Mapas', text: 'Encuentra cómo llegar a cualquier lugar.' },
  { icon: '🎬', name: 'Videos', text: 'Películas y series para ver ahora.' },
  { icon: '📚', name: 'Libros', text: 'Sigue leyendo donde lo dejaste.' },
  { icon: '🎮', name: 'Juegos', text: 'Diversión controlada con tu mano.' },
  { icon: '☀️', name: 'Clima', text: 'Soleado, 24 °C. Ideal para salir.' },
  { icon: '📰', name: 'Noticias', text: 'Lo más importante del día.' },
  { icon: '⚙️', name: 'Ajustes', text: 'Configura la app a tu gusto.' },
];
const COLS = 3;
let focus = 0;
let open = false;
const favorites = new Set();

const grid = $('grid');
const detail = $('detail');

function renderGrid() {
  grid.innerHTML = '';
  ITEMS.forEach((item, i) => {
    const el = document.createElement('div');
    el.className = 'tile' + (i === focus ? ' focus' : '') + (favorites.has(i) ? ' favorite' : '');
    el.setAttribute('role', 'gridcell');
    el.innerHTML = `<span class="fav">⭐</span><span class="icon">${item.icon}</span><span>${item.name}</span>`;
    el.addEventListener('click', () => { focus = i; openDetail(); });
    grid.appendChild(el);
  });
}

function openDetail() {
  open = true;
  const item = ITEMS[focus];
  $('detailIcon').textContent = item.icon + (favorites.has(focus) ? ' ⭐' : '');
  $('detailTitle').textContent = item.name;
  $('detailText').textContent = item.text;
  detail.hidden = false;
  renderGrid();
}

function closeDetail() {
  open = false;
  detail.hidden = true;
  renderGrid();
}

const LABELS = {
  arriba: '⬆️ Arriba', abajo: '⬇️ Abajo', izquierda: '⬅️ Izquierda', derecha: '➡️ Derecha',
  adelante: '🫸 Adelante', atras: '🔙 Atrás', puno: '✊ Puño',
};

function move(dRow, dCol) {
  const row = Math.floor(focus / COLS), col = focus % COLS;
  const rows = Math.ceil(ITEMS.length / COLS);
  const nr = (row + dRow + rows) % rows;
  const nc = (col + dCol + COLS) % COLS;
  focus = Math.min(nr * COLS + nc, ITEMS.length - 1);
}

function handleGesture(g, source) {
  let action = '';
  if (open) {
    switch (g) {
      case 'izquierda': focus = (focus - 1 + ITEMS.length) % ITEMS.length; openDetail(); action = 'anterior'; break;
      case 'derecha': focus = (focus + 1) % ITEMS.length; openDetail(); action = 'siguiente'; break;
      case 'atras': closeDetail(); action = 'volver al menú'; break;
      case 'puno': toggleFav(); openDetail(); action = favorites.has(focus) ? 'favorito ⭐' : 'quitar favorito'; break;
      default: action = 'sin acción aquí';
    }
  } else {
    switch (g) {
      case 'arriba': move(-1, 0); action = 'subir'; break;
      case 'abajo': move(1, 0); action = 'bajar'; break;
      case 'izquierda': move(0, -1); action = 'mover a la izquierda'; break;
      case 'derecha': move(0, 1); action = 'mover a la derecha'; break;
      case 'adelante': openDetail(); action = 'abrir ' + ITEMS[focus].name; break;
      case 'atras': action = 'ya estás en el menú'; break;
      case 'puno': toggleFav(); action = favorites.has(focus) ? 'favorito ⭐' : 'quitar favorito'; break;
    }
    renderGrid();
  }
  showFlash(LABELS[g]);
  addLog(`${LABELS[g]} → ${action}${source === 'teclado' ? ' (teclado)' : ''}`);
}

function toggleFav() {
  if (favorites.has(focus)) favorites.delete(focus); else favorites.add(focus);
}

let flashTimer = 0;
function showFlash(text) {
  flash.textContent = text;
  flash.classList.add('on');
  clearTimeout(flashTimer);
  flashTimer = setTimeout(() => flash.classList.remove('on'), 700);
}

function addLog(text) {
  const li = document.createElement('li');
  const time = new Date().toLocaleTimeString('es', { hour: '2-digit', minute: '2-digit', second: '2-digit' });
  li.textContent = `${time} · ${text}`;
  const log = $('log');
  log.prepend(li);
  while (log.children.length > 30) log.lastChild.remove();
}

// Teclado como respaldo (útil para probar sin cámara).
const KEYS = {
  ArrowUp: 'arriba', ArrowDown: 'abajo', ArrowLeft: 'izquierda', ArrowRight: 'derecha',
  Enter: 'adelante', Escape: 'atras', Backspace: 'atras', ' ': 'puno',
};
document.addEventListener('keydown', (e) => {
  if (e.target.closest('input, button')) return;
  const g = KEYS[e.key];
  if (!g) return;
  e.preventDefault();
  handleGesture(g, 'teclado');
});

// ---------- Inicio ----------

const sens = $('sensitivity');
sens.addEventListener('input', () => {
  detector.setSensitivity(sens.value);
  $('sensVal').textContent = Number(sens.value).toFixed(1);
});

startBtn.addEventListener('click', startCamera);
stopBtn.addEventListener('click', () => {
  stopCamera();
  showMessage('Cámara apagada', 'Pulsa el botón para volver a usar los gestos.', { button: 'Encender cámara' });
  setStatus('idle', 'Cámara apagada');
});
window.addEventListener('pagehide', stopCamera);

if (window.matchMedia('(max-width: 820px)').matches) $('help').open = false;

renderGrid();
if (checkSupport()) watchPermission();

// ---------- Instalar como app ----------

if ('serviceWorker' in navigator && window.isSecureContext) {
  navigator.serviceWorker.register('./sw.js').catch((e) => console.warn('Service worker no registrado', e));
}

let installPrompt = null;
const installBtn = $('installBtn');
window.addEventListener('beforeinstallprompt', (e) => {
  e.preventDefault();
  installPrompt = e;
  installBtn.hidden = false;
});
installBtn.addEventListener('click', async () => {
  if (!installPrompt) return;
  installPrompt.prompt();
  await installPrompt.userChoice;
  installPrompt = null;
  installBtn.hidden = true;
});
window.addEventListener('appinstalled', () => { installBtn.hidden = true; });

// Exponer para pruebas.
window.__vieze = { handleGesture };
