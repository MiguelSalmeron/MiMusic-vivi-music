# Prueba manual: pulido y recuperación de la carátula

Estado: ejecutado en Redmi Note 10S (Android 13, API 33), build debug SHA `4bb7479d`. Punto 10 parcial: TalkBack se desactivó a petición del usuario antes de cerrar la prueba formal en pausa.

Anota el resultado en la columna **Resultado** de cada punto. Para las pruebas de depuración usa la build debug (`com.vivi.vivimusic.debug`); `LockScreenActivity` solo es `exported` en debug y el hook de fallo no existe en release.

Preparación:

```bash
adb shell am start -n com.vivi.vivimusic.debug/com.music.vivi.MainActivity
adb shell dumpsys package com.vivi.vivimusic.debug | grep versionName
```

| # | Punto | Resultado |
|---|-------|-----------|
| 1 | Con la carátula visible, gira el dispositivo y cambia el tamaño de fuente o la densidad: la carátula sigue visible y la portada no parpadea ni se recarga. | verificado: rotación, fuente y densidad sin parpadeo ni recarga de portada |
| 2 | Cambia el formato de hora del sistema entre 12 y 24 h y vuelve a abrir la carátula: la hora coincide con el formato del sistema. | verificado: la hora coincide con el formato 12/24 h |
| 3 | Con música sonando, la portada "respira" (escala 0.86–1.0); en pausa queda más pequeña. Activa `adb shell settings put global animator_duration_scale 0`, reabre la carátula y comprueba que no hay animación ni crossfade (restaura a `1` al terminar). | verificado: respira en reproducción, más pequeña en pausa; con escala 0 sin animación ni crossfade |
| 4 | Cambia de canción con la carátula visible: portada y fondo hacen crossfade suave (350 ms) sin parpadeo ni huecos negros. | verificado: crossfade suave sin parpadeo ni huecos negros |
| 5 | Autocuración: con la carátula visible, desbloquea el dispositivo (o desliza hacia abajo / toca la portada para cerrarla) y comprueba que se cierra en ~1 s. Repite con `adb shell input keyevent 224` (apagar pantalla): la carátula se cierra y no se lanza con la pantalla apagada; al encender la pantalla vuelve si la reproducción sigue activa. | verificado: cierre al desbloquear en ~63 ms; apagado/encendido relanza si sigue reproduciendo |
| 6 | Pausa: con la reproducción en pausa y pantalla apagada, enciende antes de 3 min y comprueba que la carátula aparece; repite con más de 3 min y comprueba que no aparece. | verificado: antes de 3 min relanza la carátula; con más de 3 min no aparece y el proceso sigue vivo |
| 7 | Modo seguro (solo debug): envía tres veces el fallo simulado y comprueba que Ajustes de reproducción muestra "Modo seguro hasta HH:MM por errores", "Último fallo: HH:MM · fallo simulado" y que la carátula no se lanza. | verificado: 3 fallos simulados; Ajustes mostró "Modo seguro hasta 6:54 p. m. por errores" y "Último fallo: 6:24 p. m. · fallo simulado"; no se lanzó la carátula |
| 8 | Hook de fallo (solo debug): `adb shell am broadcast -n com.vivi.vivimusic.debug/com.music.vivi.debug.LockScreenDebugReceiver -a com.music.vivi.debug.SIMULATE_LOCKSCREEN_FAILURE` (repetir 3 veces para el punto 7). `LockScreenDebugReceiver` solo existe en `src/debug`, con `exported="true"` y `android:permission="android.permission.DUMP"` (accesible desde `adb shell`, bloqueado para apps de terceros). | verificado: 3 envíos directos por `adb shell am broadcast` completaron con `result=0`; `logcat` registró `Lock screen failure debug_simulated; safe mode until 1797563257682`; Ajustes de reproducción mostró "Modo seguro hasta 9:07 p. m. por errores" y "Último fallo: 8:37 p. m. · fallo simulado"; tras pulsar "Restablecer carátula" desaparecieron el modo seguro y el último fallo (estado pasó a "Requiere permiso para funcionar" en estado base sin permisos) y `logcat` registró `Lock screen recovery reset; screen receiver registered=true` |
| 9 | Ajustes de reproducción: tras un fallo se ve el estado y el último fallo; pulsa "Restablecer carátula" y comprueba que desaparecen el modo seguro y el último fallo, y que se vuelven a comprobar los permisos. | verificado: log `Lock screen recovery reset; screen receiver registered=true`; estado volvió a "Activo" y desapareció "Último fallo" |
| 10 | Accesibilidad: con TalkBack, el botón de reproducir/pausa anuncia la acción correcta en español, el slider de progreso tiene su etiqueta y el cierre se expone mediante la acción accesible "Cerrar carátula de bloqueo" (en la portada y en el menú de acciones personalizadas); con el indicador de notificaciones desactivado (por defecto) no se pide acceso a notificaciones. | parcial: TalkBack 17.2.0 mostró `Pausar`, `Posición de reproducción` (SeekBar), `Carátula del álbum`, `Anterior`, `Siguiente`, `Me Gusta`, `Dispositivo bloqueado`; al pausar se mostró `Reproducir` una vez; no hay botón físico "Cerrar" en `LockScreenActivity` (solo la acción "Cerrar carátula de bloqueo"). El indicador de notificaciones está desactivado por defecto y la app no solicita acceso. No se cerró la prueba formal en pausa porque el usuario desactivó TalkBack por interferencia del diálogo de permisos. |

Notas de ejecución:

- TalkBack se desactivó y la accesibilidad se restauró a su estado base (`enabled_accessibility_services=null`, `accessibility_enabled=0`, `touch_exploration_enabled=0`).
- El punto 8 se re-verificó tras exportar `LockScreenDebugReceiver` solo en debug con `android:permission="android.permission.DUMP"`, usando `adb shell am broadcast` directo sin `run-as`.
- No existe botón "Cerrar" dedicado en la carátula; el cierre se realiza deslizando hacia abajo, tocando la portada o mediante la acción accesible "Cerrar carátula de bloqueo".
- Dispositivo restaurado: timeout 15 s, permisos/opciones de la app a baseline, archivos de prueba borrados y rescan de medios ejecutado.

Notas:

- El modo seguro dura 30 min desde el tercer fallo y también se limpia al cambiar los permisos (superposición o permiso MIUI) o al pulsar "Restablecer carátula".
- En release `LockScreenActivity` no es `exported`; no uses el hook de depuración fuera de la build debug.
- Para verificar la build instalada, compara el SHA-256 del APK con `adb shell pm path com.vivi.vivimusic.debug` si hace falta.
