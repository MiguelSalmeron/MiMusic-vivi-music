# Prueba manual: carátula tipo pantalla de bloqueo

Estado: pendiente de ejecutar en dispositivo real (no había `adb devices` al preparar la rama).

Anota el resultado en la columna **Resultado** de cada punto.

| # | Punto | Resultado |
|---|-------|-----------|
| 1 | Apaga y enciende la pantalla con música sonando (Android 15 y MIUI/HyperOS si es posible): aparece la carátula y se cierra al desbloquear. | |
| 2 | Quita el permiso de superposición: el interruptor muestra "Requiere permiso" y la notificación normal sigue funcionando. | |
| 3 | Ejecuta `adb shell am kill <pkg>`; luego toca los botones del widget y los controles de Bluetooth y de auriculares: deben responder (regresión LS-13). | |
| 4 | Pausa de 2 minutos y de 4 minutos con la pantalla apagada (la actividad no debe reaparecer ni quedarse colgada). | |
| 5 | TalkBack: revisa el slider de progreso y las acciones "Desbloquear"/"Cerrar". | |
| 6 | Landscape, fuente grande y pantalla pequeña: haz gestos arriba/abajo; no deben pelearse con el scroll (gesto en la zona superior, scroll en el contenido). | |
| 7 | Con el indicador de notificaciones desactivado (valor por defecto): no se solicita ni se usa el acceso a notificaciones. | |
