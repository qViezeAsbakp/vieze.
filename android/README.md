# Vieze Gestos (Android)

App Android que usa la cámara frontal **en segundo plano** para controlar otras
apps (lector de manga, Reels, TikTok…) con gestos de la mano.

| Gesto | Acción |
|---|---|
| ⬆️ Mano hacia arriba | deslizar hacia arriba (siguiente reel / bajar en el manga) |
| ⬇️ Mano hacia abajo | deslizar hacia abajo (reel anterior / subir) |
| ⬅️ ➡️ Mano a un lado | deslizar a un lado (pasar página) |
| 🔙 Echar la mano hacia atrás | botón **Atrás** |
| 🫸 Empujar hacia la cámara | tocar el centro (pausar video) |
| 🤏 Juntar pulgar e índice y mover | arrastra la pantalla en tiempo real, como con el dedo |
| ☝️ Un dedo arriba/abajo/izquierda/derecha | gestos aparte (por defecto: volumen) |
| ☝️👇 Doblar / ☝️👆 estirar el índice | por defecto doblar = siguiente |
| 🔄 Girar la muñeca izquierda/derecha | configurable |
| ✊ Puño ~0,5 s | pausar / reanudar los gestos |

En **✏️ Cambiar gestos y grabar mis poses** puedes elegir qué hace cada gesto
(deslizar, Atrás, Inicio, volumen, música, doble toque, captura…) y grabar
poses propias (✌️, 👍, ☝️, 🤟…). Todo se guarda en el celular, sin reinstalar.

## Puntero en el aire 🎯

Actívalo en Ajustes: un círculo sigue tu dedo índice. Pellizco rápido = tocar
donde está el puntero; pellizcar y mover = arrastrar desde ahí.

## Modo cara 🙂

En la pantalla principal elige **Controlar con: 🙂 Cara**. Gestos:
abrir la boca, levantar las cejas, sonreír, guiñar un ojo (izquierdo/derecho)
y girar la cabeza (izquierda/derecha). Por defecto: boca → siguiente,
cejas → anterior, girar a la izquierda → Atrás. Se cambian en "Mis gestos".

**👀 Probar detección** muestra la cámara y en vivo lo que la app detecta.

## De dónde sale la detección

La app usa [MediaPipe Hand Landmarker](https://ai.google.dev/edge/mediapipe/solutions/vision/hand_landmarker)
de Google (Apache 2.0), que marca 21 puntos de la mano en cada imagen de la cámara, y
[MediaPipe Face Landmarker](https://ai.google.dev/edge/mediapipe/solutions/vision/face_landmarker) para la cara.
La interpretación de movimientos, poses y pellizco está en este repositorio.

## Instalar

1. Descarga el APK en el celular: https://github.com/qViezeAsbakp/vieze./raw/claude/busy-keller-tckp1b/descargas/vieze-gestos.apk
2. Ábrelo y permite "instalar apps de origen desconocido" si Android lo pide.
3. En la app: da permiso de **cámara**, de **notificaciones** y activa
   **Vieze Gestos** en **Ajustes → Accesibilidad**.
   - Si dice *"Ajuste restringido"*: Ajustes → Apps → Vieze Gestos → menú ⋮ →
     *Permitir ajustes restringidos*, y vuelve a activarlo.
4. Pulsa **Iniciar** y abre tu app de manga o Reels.

Mientras está activa verás una notificación fija con los botones
**Pausar** y **Detener**. Con la pantalla apagada no procesa nada.

## Compilar

```bash
cd android
./gradlew assembleDebug   # requiere Android SDK (ANDROID_HOME)
# APK: app/build/outputs/apk/debug/app-debug.apk
```

- `GestureService.kt`: servicio en primer plano con la cámara (CameraX) y MediaPipe.
- `GestureDetector.kt`, `Hand.kt`: reconocen movimientos y poses de la mano.
- `GestureConfig.kt`: acciones disponibles y gestos guardados.
- `GesturesActivity.kt`, `RecordPoseActivity.kt`: editor de gestos y grabación de poses.
- `HandTracker.kt`: cámara + MediaPipe.
- `ControlAccessibilityService.kt`: hace los deslizamientos y "Atrás" en otras apps.
- `MainActivity.kt`: pantalla de permisos y ajustes.
