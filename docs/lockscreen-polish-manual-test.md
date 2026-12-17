# Prueba manual: pulido y recuperación de la carátula

Estado: pendiente de ejecutar en dispositivo real.

Anota el resultado en la columna **Resultado** de cada punto. Para las pruebas de depuración usa la build debug (`com.vivi.vivimusic.debug`); `LockScreenActivity` solo es `exported` en debug y el hook de fallo no existe en release.

Preparación:

```bash
adb shell am start -n com.vivi.vivimusic.debug/com.music.vivi.MainActivity
adb shell dumpsys package com.vivi.vivimusic.debug | grep versionName
```

| # | Punto | Resultado |
|---|-------|-----------|
| 1 | Con la carátula visible, gira el dispositivo y cambia el tamaño de fuente o la densidad: la carátula sigue visible y la portada no parpadea ni se recarga. | no verificado |
| 2 | Cambia el formato de hora del sistema entre 12 y 24 h y vuelve a abrir la carátula: la hora coincide con el formato del sistema. | no verificado |
| 3 | Con música sonando, la portada "respira" (escala 0.86–1.0); en pausa queda más pequeña. Activa `adb shell settings put global animator_duration_scale 0`, reabre la carátula y comprueba que no hay animación ni crossfade (restaura a `1` al terminar). | no verificado |
| 4 | Cambia de canción con la carátula visible: portada y fondo hacen crossfade suave (350 ms) sin parpadeo ni huecos negros. | no verificado |
| 5 | Autocuración: con la carátula visible, desbloquea el dispositivo (o pulsa el botón de cerrar) y comprueba que se cierra en ~1 s. Repite con `adb shell input keyevent 224` (apagar pantalla): la carátula se cierra y no se lanza con la pantalla apagada; al encender la pantalla vuelve si la reproducción sigue activa. | no verificado |
| 6 | Pausa: con la reproducción en pausa y pantalla apagada, enciende antes de 3 min y comprueba que la carátula aparece; repite con más de 3 min y comprueba que no aparece. | no verificado |
| 7 | Modo seguro (solo debug): envía tres veces el fallo simulado y comprueba que Ajustes de reproducción muestra "Modo seguro hasta HH:MM por errores", "Último fallo: HH:MM · fallo simulado" y que la carátula no se lanza. | no verificado |
| 8 | Hook de fallo (solo debug): `adb shell run-as com.vivi.vivimusic.debug am broadcast -a com.music.vivi.debug.SIMULATE_LOCKSCREEN_FAILURE -n com.vivi.vivimusic.debug/com.music.vivi.debug.LockScreenDebugReceiver` (repetir 3 veces para el punto 7). El receptor no está exportado; `run-as` lo invoca como la propia app. | no verificado |
| 9 | Ajustes de reproducción: tras un fallo se ve el estado y el último fallo; pulsa "Restablecer carátula" y comprueba que desaparecen el modo seguro y el último fallo, y que se vuelven a comprobar los permisos. | no verificado |
| 10 | Accesibilidad: con TalkBack, el botón de reproducir/pausa anuncia la acción correcta en español, el slider de progreso tiene su etiqueta y el botón de cerrar se anuncia como "Cerrar"; con el indicador de notificaciones desactivado (por defecto) no se pide acceso a notificaciones. | no verificado |

Intento 2026-12-17: `adb devices` no detectó ningún dispositivo (el Redmi Note 10S no aparece en USB), así que no se pudo instalar el APK ni ejecutar los puntos; todos quedan como "no verificado".

Notas:

- El modo seguro dura 30 min desde el tercer fallo y también se limpia al cambiar los permisos (superposición o permiso MIUI) o al pulsar "Restablecer carátula".
- En release `LockScreenActivity` no es `exported`; no uses el hook de depuración fuera de la build debug.
- Para verificar la build instalada, compara el SHA-256 del APK con `adb shell pm path com.vivi.vivimusic.debug` si hace falta.
