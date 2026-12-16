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
| ✊ Puño ~1 s | pausar / reanudar los gestos |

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
- `GestureDetector.kt`: reconoce los gestos (misma lógica que la versión web).
- `ControlAccessibilityService.kt`: hace los deslizamientos y "Atrás" en otras apps.
- `MainActivity.kt`: pantalla de permisos y ajustes.
