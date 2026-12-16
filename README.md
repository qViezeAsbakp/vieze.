# Vieze · Control con la mano

App web que usa la cámara para reconocer gestos de tu mano y ejecutar acciones.
Todo se procesa en tu dispositivo: el video no se envía a ningún servidor.

## Gestos

| Gesto | Cómo hacerlo | Acción en la demo | Tecla |
|---|---|---|---|
| ⬆️ Arriba | desliza la mano hacia arriba | subir | ↑ |
| ⬇️ Abajo | desliza la mano hacia abajo | bajar | ↓ |
| ⬅️ Izquierda | desliza la mano a la izquierda | mover / anterior | ← |
| ➡️ Derecha | desliza la mano a la derecha | mover / siguiente | → |
| 🫸 Adelante | empuja la mano hacia la cámara | abrir | Enter |
| 🔙 Atrás | echa la mano hacia atrás (aléjala) | volver | Esc |
| ✊ Puño | cierra el puño ~1 segundo | marcar favorito | Espacio |

Consejos: mano abierta, a unos 50 cm de la cámara y con buena luz. Haz movimientos
rápidos y cortos y deja la mano quieta un instante entre gesto y gesto. Si no
detecta bien, ajusta la **sensibilidad**.

## Cómo abrirla

El navegador solo deja usar la cámara en `https://` o en `localhost`.

```bash
python3 -m http.server 8000
# abre http://localhost:8000
```

También funciona publicada en GitHub Pages (que usa https).

Al pulsar **Permitir cámara y empezar** el navegador pide permiso. Si lo niegas,
la app explica cómo volver a activarlo (ícono de candado en la barra de
direcciones) y muestra un botón **Reintentar**. También avisa si la cámara está
ocupada por otra app, si no hay cámara o si se desconecta.

## Archivos

- `index.html`, `styles.css`: interfaz.
- `app.js`: cámara, permisos, detección y acciones.
- `gestures.js`: reconoce los gestos a partir de los 21 puntos de la mano.
- `vendor/mediapipe/`, `models/`: [MediaPipe Hand Landmarker](https://developers.google.com/mediapipe/solutions/vision/hand_landmarker) (Apache 2.0), incluido localmente para no depender de servicios externos.

Para cambiar qué hace cada gesto, edita `handleGesture` en `app.js`.
