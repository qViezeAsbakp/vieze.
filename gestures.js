// Detector de gestos a partir de los 21 puntos de la mano que entrega MediaPipe.
// No depende del navegador: recibe puntos normalizados (0..1) y un tiempo en ms,
// y devuelve el nombre del gesto detectado o null.
//
// Gestos:
//   'arriba' | 'abajo' | 'izquierda' | 'derecha'  -> deslizar la mano rápido
//   'adelante'                                     -> empujar la mano hacia la cámara
//   'atras'                                        -> echar la mano hacia atrás (alejarla)
//   'puno'                                         -> cerrar el puño y mantenerlo

const WINDOW_MS = 380;      // ventana de tiempo para medir el movimiento
const MIN_SPAN_MS = 90;     // tiempo mínimo de historial antes de evaluar
const COOLDOWN_MS = 650;    // pausa tras un gesto para no repetirlo
const STILL_MS = 140;       // la mano debe quedarse quieta este tiempo para re-armar
const FIST_HOLD_MS = 650;   // tiempo con el puño cerrado para disparar

const PALM_POINTS = [0, 5, 9, 13, 17];

function dist(a, b) {
  return Math.hypot(a.x - b.x, a.y - b.y);
}

export function palmCenter(lm, mirror = true) {
  let x = 0, y = 0;
  for (const i of PALM_POINTS) { x += lm[i].x; y += lm[i].y; }
  x /= PALM_POINTS.length; y /= PALM_POINTS.length;
  return { x: mirror ? 1 - x : x, y };
}

// Tamaño aparente de la mano: crece al acercarla a la cámara.
export function handSize(lm) {
  return (dist(lm[0], lm[9]) + dist(lm[5], lm[17])) / 2;
}

export function isFist(lm) {
  const wrist = lm[0];
  const fingers = [[8, 6], [12, 10], [16, 14], [20, 18]]; // [punta, articulación media]
  let curled = 0;
  for (const [tip, pip] of fingers) {
    if (dist(lm[tip], wrist) < dist(lm[pip], wrist)) curled++;
  }
  return curled === 4;
}

export class GestureDetector {
  constructor({ sensitivity = 1, mirror = true } = {}) {
    this.mirror = mirror;
    this.setSensitivity(sensitivity);
    this.reset();
  }

  setSensitivity(s) {
    this.sensitivity = Math.min(2, Math.max(0.5, Number(s) || 1));
  }

  reset() {
    this.history = [];
    this.cooldownUntil = 0;
    this.armed = true;
    this.fistSince = null;
    this.fistFired = false;
  }

  // Llamar cuando no hay mano en cuadro.
  lost() {
    this.history = [];
    this.fistSince = null;
    this.fistFired = false;
    this.armed = true;
  }

  get thresholds() {
    const s = this.sensitivity;
    return {
      swipe: 0.17 / s,              // desplazamiento (fracción de la imagen)
      depthUp: 1 + 0.32 / s,        // ratio de tamaño para "adelante"
      depthDown: 1 / (1 + 0.32 / s) // ratio de tamaño para "atrás"
    };
  }

  update(lm, t) {
    if (!lm || lm.length < 21) { this.lost(); return null; }

    // --- Puño sostenido ---
    if (isFist(lm)) {
      if (this.fistSince === null) this.fistSince = t;
      if (!this.fistFired && t - this.fistSince >= FIST_HOLD_MS && t >= this.cooldownUntil) {
        this.fistFired = true;
        return this._fire('puno', t);
      }
      // Mientras el puño está cerrado no evaluamos deslizamientos.
      this.history = [];
      return null;
    }
    this.fistSince = null;
    this.fistFired = false;

    const c = palmCenter(lm, this.mirror);
    const sample = { t, x: c.x, y: c.y, size: handSize(lm) };

    if (t < this.cooldownUntil) return null;

    this.history.push(sample);
    while (this.history.length && t - this.history[0].t > WINDOW_MS) this.history.shift();

    const th = this.thresholds;

    // Tras un gesto, esperar a que la mano se quede quieta (evita que el
    // movimiento de regreso dispare el gesto contrario).
    if (!this.armed) {
      const recent = this.history.filter(h => t - h.t <= STILL_MS);
      if (recent.length >= 3 && recent[recent.length - 1].t - recent[0].t >= STILL_MS * 0.7) {
        const first = recent[0], last = recent[recent.length - 1];
        const move = Math.hypot(last.x - first.x, last.y - first.y);
        const ratio = last.size / first.size;
        if (move < th.swipe * 0.25 && ratio < 1.08 && ratio > 0.92) {
          this.armed = true;
          this.history = [sample];
        }
      }
      return null;
    }

    const first = this.history[0];
    if (this.history.length < 3 || t - first.t < MIN_SPAN_MS) return null;

    const dx = sample.x - first.x;
    const dy = sample.y - first.y;
    const adx = Math.abs(dx), ady = Math.abs(dy);
    const planar = Math.hypot(dx, dy);
    const ratio = sample.size / first.size;

    // Profundidad primero: al acercar/alejar la mano el centro se mueve poco.
    if (ratio >= th.depthUp && planar < th.swipe * 1.1) return this._fire('adelante', t);
    if (ratio <= th.depthDown && planar < th.swipe * 1.1) return this._fire('atras', t);

    if (Math.max(adx, ady) >= th.swipe) {
      if (adx >= ady * 1.4) return this._fire(dx > 0 ? 'derecha' : 'izquierda', t);
      if (ady >= adx * 1.4) return this._fire(dy > 0 ? 'abajo' : 'arriba', t);
    }
    return null;
  }

  _fire(name, t) {
    this.cooldownUntil = t + COOLDOWN_MS;
    this.history = [];
    this.armed = name === 'puno'; // el puño no requiere re-armar
    return name;
  }
}
