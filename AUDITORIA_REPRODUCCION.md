# Auditoría MIMUSIC — 19–20 octubre 2026

## Lectura rápida del resultado

**Resultado práctico:** notificación multimedia y carátula de bloqueo verificadas en teléfono; cambios de arranque instalados y probados. Después de usarlos, el usuario reporta mayor fluidez general, especialmente al iniciar. Esta observación complementa las mediciones técnicas como evidencia de mejora percibida.

**Estado por objetivo:**

- **Bug 1, tarjeta vacía:** causa estructural corregida. Durante pruebas, la tarjeta mantuvo controles, carátula y conexión con la sesión.
- **Bug 2, trabas al abrir:** varios bloqueos y trabajos innecesarios corregidos. Usuario confirma mejora percibida. Persistencia de algún tirón bajo otras condiciones sigue pendiente de evaluación prolongada.
- **Carátula de bloqueo:** visible como imagen de la tarjeta multimedia en Xiaomi Android 13.
- **Calidad de reproducción:** configuración conservada; calidad seleccionada HIGH comprobada en logs. No se realizó una comparación acústica ni se promete mejor sonido.
- **Validación automática:** 13 tests correctos y APK compilado. Lint requiere trabajo adicional: su ejecución terminó con hallazgos pendientes.

## Alcance y evidencia inicial

Revisión de `MusicService`, `MediaLibrarySessionCallback`, `PlayerConnection`, `MainActivity`, preferencias, descargas, carátulas y persistencia. Base Git: `9b51ace8`, con trabajo previo extenso sin commit. Copia del diff inicial y archivos intervenidos: `/tmp/mimusic-audit-20261019/`.

Hallazgos estáticos; no equivalen a reproducción en teléfono ni a mediciones de rendimiento. ADB detectó un dispositivo `unauthorized`.

## Hallazgos antes de modificar código

1. **P1 — Notificación sin controles.** `MusicService.onCreate` publica una notificación básica con ID 888, título `music_player`, sin token ni acciones multimedia. Construye `MediaLibrarySession`, pero no llama `addSession`. La UI conecta mediante `MusicBinder`, no mediante `MediaController`: esa ruta no invoca `onGetSession` ni registra automáticamente la sesión. La gestión de notificación queda dependiendo de otra conexión externa. Coincidencia directa con la tarjeta genérica reportada; falta confirmar la secuencia intermitente en dispositivo.
2. **P1 — Bloqueos durante arranque.** `DownloadUtil.init` recorre `downloadIndex.getDownloads()` síncronamente al inyectarse en actividad/servicio. `DataStore.get` ejecuta `runBlocking` mientras la caché no está lista, con timeout de 1500 ms por lectura; los helpers Compose también usan ese acceso como valor inicial. Riesgo de frames perdidos y ANR con almacenamiento lento.
3. **P1 — Reanudación pendiente indefinidamente.** `onPlaybackResumption` devuelve un `SettableFuture` que nadie completa. Una solicitud externa puede esperar sin resultado.
4. **P2 — Restauración con carrera.** Cola y estado se restauran mediante coroutines independientes; un `delay(1000)` intenta sincronizarlas. Puede reposicionar otra canción elegida durante el arranque.
5. **P2 — Memoria de carátulas.** `CoilBitmapLoader` decodifica tamaño original, copia cada bitmap a ARGB_8888 y entrega un bitmap transparente en errores. Existe otra precarga de 256 px con tamaño distinto. Una imagen ARGB de 4000 × 4000 consume aproximadamente 61 MiB, antes de la copia adicional.
6. **P2 — Reintento manual bloqueante.** `retryCurrentStream` usa `runBlocking` para limpiar cachés desde UI. Corregible mediante trabajo IO suspendible, protegiendo cambios de canción concurrentes.

## Correcciones previstas en el reporte inicial y aplicadas

- Registrar sesión explícitamente; dejar publicación y ciclo foreground en Media3, sin tarjeta genérica competidora.
- Completar reanudación después de restaurar cola; devolver error explícito cuando no exista contenido recuperable.
- Hidratar preferencias sin bloquear UI; cargar índice de descargas después de inicialización de DownloadManager, fuera del hilo principal.
- Restaurar estado y cola en orden; impedir que restauración o carga antigua reemplace selección reciente.
- Cargar carátulas mediante BitmapLoader compartido con caché de la última solicitud, límite de 1024 px, sin copia redundante ni precarga duplicada. La sesión publica portada para panel y pantalla de bloqueo.
- Mantener configuración de bitrate, codecs, normalización, offload y crossfade.

## Áreas pendientes de medición

- Comparar diez arranques fríos/calientes con tiempo a primer frame y contenido útil, frames lentos y ANR.
- Medir PSS, CPU, batería y tráfico con pantalla apagada, streaming/descarga, cola grande, EQ y crossfade.
- Perfilar recomendaciones de Home, sincronización inicial y observador de carátulas offline antes de alterar concurrencia o calidad.
- Probar tarjeta con pausa, buffering, error, salto, fin de cola, eliminación de tarea, reconexión y proceso recreado. Usar Android anterior y posterior a 13.
- Verificar imágenes locales/remotas, sin red, carátula corrupta, cambios rápidos y preferencias de privacidad de bloqueo.

## Pantalla de bloqueo

Implementación mediante metadata y carátula de sesión multimedia: Android decide disposición y visibilidad. Una app no puede garantizar fondo completo de bloqueo en todos los fabricantes/versiones mediante MediaSession. No se sustituye el wallpaper personal ni se crea una actividad sobre el bloqueo.

## Fuentes

- [Android: reproducción en segundo plano](https://developer.android.com/media/media3/session/background-playback).
- [MediaSessionService 1.7.1: registro de sesiones](https://github.com/androidx/media/blob/1.7.1/libraries/session/src/main/java/androidx/media3/session/MediaSessionService.java).
- [MediaNotificationManager 1.7.1: controlador y ciclo de notificación](https://github.com/androidx/media/blob/1.7.1/libraries/session/src/main/java/androidx/media3/session/MediaNotificationManager.java).

## Validación

Al emitir el reporte previo: pendiente.

### Evidencia posterior del teléfono, antes de instalar cambios

USB autorizado después del reporte. Xiaomi M2101K7BG, Android API 33, paquete `com.vivi.vivimusic.debug`, versión 6.0.5/74.

- Sesión activa con `PlaybackState.state=3` (reproduciendo).
- Notificación ID 888, canal `music_channel_01`, `vis=PRIVATE`, sin `MediaStyle`, sin `android.mediaSession`, sin acciones.
- Servicio foreground con la misma notificación básica.
- Esto confirma el síntoma real durante reproducción. No identifica todas las condiciones que producen la alternancia reportada.
- Métricas acumuladas, sin escenario controlado: 14394 frames, 4.84 % janky, percentil 95 de 34 ms y percentil 99 de 121 ms; PSS 463151 KiB. No sirven como comparación causal de rendimiento ni como benchmark de arranque.

Hallazgo adicional durante corrección: `onDestroy` liberaba únicamente el reproductor principal. Se amplía liberación a secundario/fading y scrobbling para evitar recursos retenidos al cerrar durante crossfade.

Hallazgo adicional de arranque: `MainActivity` añadía 800 ms después de cargar datos locales y construía `HistoryViewModel`/`SuggestionsViewModel` anticipadamente. Se elimina esa espera; historial y sugerencias conservan su ViewModel de actividad, creado al entrar a sus pantallas. El splash nativo permanece hasta configurar contenido y preferencias sin bloquear el hilo principal.

Tres arranques de proceso frío de la app instalada, mediante `am start -W -S`: 4666, 2477 y 2722 ms. Mediana 2722 ms hasta primera ventana; no equivale a catálogo completamente cargado.

### Validación local

- `:app:testUniversalFossDebugUnitTest`: 13 tests, cero errores/fallos, incluidos seis casos nuevos de restauración.
- Compilación Kotlin/Java correcta.
- `:app:lintUniversalFossDebug` terminó, pero no constituye lint limpio: 74 Error, 1 Fatal, 667 Warning y 6 Hint. `abortOnError=false` ya estaba configurado. Ejemplos ajenos a estas correcciones: recursos plurales, `LocalContextGetResourceValueCall` y `SpecifyForegroundServiceType` en el descargador de actualizaciones. No se rebajó severidad ni se añadieron exclusiones.
- `:app:assembleUniversalFossDebug`: correcto. Última ejecución conjunta con tests: `BUILD SUCCESSFUL in 1m 32s`.
- `git diff --check`: correcto. Comparación contra copia inicial: ningún diff alterado fuera de archivos intervenidos; trabajo previo preservado.

### Correcciones adicionales verificadas en dispositivo

- SystemUI intentaba leer URIs privadas de FileProvider sin permiso. La metadata del reproductor conserva ahora la URI original; Coil resuelve su copia offline dentro de la app. Se evita publicar la URI privada y hacer búsquedas de archivos por cada MediaItem. No se exportó FileProvider ni se ampliaron permisos.
- `ListenTogetherClient` lanzaba trabajo antes de inicializar el delegado `connectivityObserver`, produciendo NPE real durante arranque. Su bloque `init` queda después de todos los campos y usa el scope existente.
- Las dependencias de reproducción y sus cachés se preparan desde IO. El enlace con el servicio espera su preparación, evitando que hilo UI compita por la construcción del singleton.
- Home reutiliza la lista existente de elementos fijados, eliminando una consulta/Flow adicional por tarjeta. Se desactiva animación de desplazamiento en 22 contenedores; se conservan fades y diseño.

### Resultado multimedia final

APK debug actualizado mediante `adb install -r`, con la misma firma del instalado, conservando datos.

- Notificación ID 888: `MediaStyle`, token `android.mediaSession`, siete acciones, carátula y visibilidad `PUBLIC`.
- Play: estado 3, índice 0. Pausa: estado 2, índice 0. Siguiente: estado 2, índice 1. Reanudar: estado 3, índice 1.
- La tarjeta conservó controles durante pausa, reproducción, salto y buffering. Esto verifica esos escenarios, no garantiza ausencia de cualquier fallo intermitente en todos los dispositivos.
- Carátula visible en panel y tarjeta de pantalla de bloqueo del Xiaomi API 33. Capturas locales: `/tmp/mimusic-audit-20261019/notification-after.png`, `lockscreen-after.png` y `ready-panel.png`.
- Últimos logs capturados: cero `FATAL EXCEPTION`, `NullPointerException`, `Permission Denial` y `APP_SCOUT_WARNING`. La selección de calidad registrada sigue en `HIGH`; no se modificaron bitrate, codecs ni criterios de selección de audio.

### Arranque: resultados y límite de la conclusión

- Original instalado: 4666 / 2477 / 2722 ms; mediana 2722 ms hasta primera ventana.
- APK final recién instalado: 5519 / 3898 / 4120 ms; mediana 4120 ms. Estas muestras **no demuestran aceleración por código**. El nuevo splash espera preparación del contenido; la app debug también mostró frames lentos de varios segundos antes de AOT.
- Después de `cmd package compile -m speed -f com.vivi.vivimusic.debug`: 1764 / 3715 / 1786 ms; mediana 1786 ms. La optimización ART quedó aplicada al teléfono. Esta comparación cambia el modo de compilación: el original estaba en `status=verify`. No atribuir la diferencia exclusivamente a los cambios de código.
- Los bloqueos síncronos identificados y la demora artificial de 800 ms se corrigieron. La eliminación completa de tirones **no está demostrada**: faltan benchmark release/profileable, tiempo a contenido útil y series más largas bajo condiciones iguales. No se midió mejora de batería ni de calidad acústica.

### Entrega

- APK: `app/build/outputs/apk/universalFoss/debug/app-universal-foss-debug.apk`.
- SHA-256: `e378ea9adc0e85913504cca9aee173b3f9f555da065e4121230c39c86cf97a65`.
- APK anterior respaldado: `/tmp/mimusic-audit-20261019/installed-before.apk`.
- Evidencias, logs y patch contra estado inicial: `/tmp/mimusic-audit-20261019/`.

## Explicación detallada de las correcciones

### 1. Por qué desaparecían los controles

Android necesita una sesión multimedia y una notificación vinculadas. La sesión comunica canción, estado y comandos; la notificación presenta esos comandos al usuario.

Antes coexistían dos situaciones: el servicio publicaba una tarjeta básica llamada Reproductor de música y construía una MediaLibrarySession cuyo registro en el servicio no quedaba asegurado por la conexión local de la UI. Esa tarjeta básica carecía de acciones y token multimedia. Tener audio sonando no bastaba para convertirla en una tarjeta interactiva.

La captura del teléfono confirmó exactamente esa separación: sesión reproduciendo, servicio foreground activo y notificación ID 888 sin acciones ni MediaStyle. No fue solamente una hipótesis basada en el código.

**Cambio:** registro explícito mediante addSession y gestión de la tarjeta a cargo de Media3. Se eliminó la publicación manual de la tarjeta genérica. La sesión y la notificación comparten cargador de carátulas.

**Resultado observado:** MediaStyle presente, token android.mediaSession presente, siete acciones y visibilidad PUBLIC. Play, pausa y siguiente funcionaron mediante controles del sistema; carátula y botonera también fueron visibles en pantalla de bloqueo. Durante buffering siguió existiendo tarjeta multimedia, con indicador de carga.

**Ubicación:** MusicService.kt, líneas 593–595. El número de acciones mostrado físicamente puede variar según Android, fabricante y espacio disponible; siete corresponde al objeto de notificación inspeccionado.

### 2. Qué frenaba el inicio y qué cambió

No se encontró una única operación responsable de todo el arranque. Había varios costes acumulados:

- **Preferencias:** los accesos síncronos podían usar runBlocking antes de que la caché estuviera lista. Un timeout de 1500 ms por lectura protege contra esperas interminables, pero no convierte esa lectura en apropiada para UI.
- **Dependencias y cachés:** construir DownloadUtil también construía dependencias de reproducción y acceso a almacenamiento. Si esto ocurría durante inyección en hilo UI, podía demorar una ventana o frame.
- **Descargas:** el constructor recorría el índice persistido síncronamente. Coste creciente con historial y almacenamiento lento.
- **Demora artificial:** tras cargar datos locales, existía una espera adicional de 800 ms.
- **Trabajo anticipado:** historial y sugerencias se construían al abrir Home, aunque el usuario no entrara a esas pantallas.
- **Home:** cada tarjeta de acceso rápido podía mantener su propia consulta de estado fijado. Había animaciones de desplazamiento en numerosos encabezados y contenedores durante actualizaciones de contenido.

**Correcciones aplicadas:**

1. Esperar preferencias mediante suspensión; valores iniciales Compose salen de caché.
2. Preparar DownloadUtil y sus cachés en IO mediante inyección Lazy.
3. Conectar servicio después de preparar dependencias, evitando que el hilo UI espere un singleton que otra coroutine está construyendo.
4. Leer índice de descargas en IO después de inicializar DownloadManager; combinarlo con eventos recientes para no pisar cambios recibidos durante la carga.
5. Eliminar espera de 800 ms y precarga de ViewModels de pantallas no visitadas.
6. Reutilizar lista existente de elementos fijados y desactivar desplazamiento animado en 22 contenedores de Home. Se conservan fades y apariencia.
7. Mantener splash hasta configurar contenido y preferencias. Esto cambia qué momento representa la primera ventana visible.

**Cómo se nota:** menor trabajo bloqueante al entrar, menos actividad innecesaria y menos cambios animados simultáneos. El usuario reportó notar esa mejora, especialmente al iniciar.

**Ubicaciones:** MainActivity.kt:248, 262, 309 y 370–388; DownloadUtil.kt:254; ViviPrefCache.kt:52; DataStore.kt:97 y 132; HomeScreen.kt:1094 y 1177, entre otros contenedores.

Los helpers síncronos generales de DataStore no se eliminaron de todo el proyecto. Se corrigió la ruta de inicio y los valores iniciales Compose revisados; no debe interpretarse como eliminación global de todo runBlocking.

### 3. Carátulas: menos memoria y acceso correcto desde Android

Antes, el cargador podía decodificar la imagen original y crear otra copia completa. Además, existía una precarga separada de 256 px que no coincidía con la solicitud del cargador multimedia.

Ahora ambas rutas del cargador —bytes y URI— usan Coil en IO con tamaño solicitado de hasta 1024 × 1024, ajuste proporcional y cachés de memoria/disco. CacheBitmapLoader comparte la última solicitud entre consumidores de la sesión. Se eliminó la copia manual redundante y la precarga separada.

**Orden de magnitud, no medición de la app:** 4000 × 4000 píxeles ARGB_8888 requieren unos 61 MiB de datos de píxeles; 1024 × 1024, unos 4 MiB. La memoria total incluye otros objetos y cachés. No se afirma que la app haya ahorrado exactamente esa diferencia.

También se detectó un error real de permisos: SystemUI intentaba abrir una URI privada de FileProvider. La metadata conserva ahora la URI original; el cargador de la app puede resolver su copia offline mediante los mappers ya existentes. No se hizo público el proveedor.

**Ubicaciones:** CoilBitmapLoader.kt:36–44; MediaItemExt.kt:21; MusicService.kt:593. La resolución offline quedó conservada en código; no se completó una campaña independiente de pruebas sin red.

### 4. Reanudación y restauración de cola

Había dos problemas distintos:

- El callback de reanudación devolvía un Future que nadie completaba.
- La restauración de posición usaba una espera fija de un segundo, independiente de la carga real de la cola.

Ahora el callback espera los trabajos de restauración/carga y devuelve elementos, índice y posición. La espera está acotada a diez segundos. Si no existe contenido recuperable, se produce un error explícito.

La posición se combina con la cola antes de cargarla, validando índices y posiciones negativas. Cargas antiguas se cancelan o descartan; la restauración no debe sustituir una selección que el usuario ya comenzó.

**Ubicaciones:** MediaLibrarySessionCallback.kt:113–118; MusicService.kt:975 y 1019; QueueExt.kt:82.

**Tests nuevos:** posición reciente; estado ausente; índice de estado fuera de cola; índice guardado inválido; posición negativa; cola vacía. Son tests de lógica de restauración, no una simulación completa del sistema multimedia Android.

### 5. Otros errores corregidos

- **Reintento manual:** limpieza de caché suspendible en IO, en lugar de bloquear UI. Se comprueba que canción, índice y estado sigan correspondiendo al reintento antes de reiniciar reproducción. MusicService.kt:2525.
- **Cierre durante crossfade:** liberación de reproductor principal, secundario y fading; retirada de procesadores asociados y cierre de scrobbling. Reduce riesgo de recursos retenidos. Compilado y revisado; no se midió con una prueba prolongada de crossfade. MusicService.kt:3257–3283.
- **ListenTogether:** NPE observado al iniciar trabajo antes de inicializar connectivityObserver. El bloque init se ejecuta ahora después de declarar los campos y usa el scope existente. ListenTogetherClient.kt:389–410. Captura final sin ese NPE; funciones de salas compartidas no fueron auditadas de extremo a extremo.

## Cómo interpretar las pruebas y los tiempos

**Prueba automática:** 13 casos: seis de restauración, cinco de normalización de URLs de carátulas y dos de esquema de DB. Cero fallos y cero errores. Esta cobertura no representa todos los flujos de la aplicación.

**Prueba real:** un Xiaomi M2101K7BG con Android 13/API 33. Se verificaron tarjeta, imagen de bloqueo, comandos de sesión, buffering y aperturas de proceso. La secuencia final fue reproduciendo → pausado → siguiente conservando pausa → reproduciendo siguiente canción.

**Experiencia del usuario:** después de instalar los cambios, reportó mayor rendimiento percibido, especialmente al iniciar. Observación positiva de uso real; no se convirtió en un porcentaje inventado de mejora.

**Arranque medido:** se usó am start -W -S, que reinicia el proceso y registra tiempo de lanzamiento de ventana. No mide por sí solo cuándo terminaron todas las recomendaciones, imágenes y solicitudes de red.

Las series completas están registradas arriba. La mediana original fue 2,722 s; la final recién instalada, 4,120 s; después de compilación ART/AOT, 1,786 s. Cambiaron la compilación y el comportamiento del splash. Por eso no corresponde anunciar que el código por sí solo hizo el arranque un porcentaje determinado más rápido. La serie AOT también tuvo una apertura de 3,715 s: todavía existe variabilidad.

En debug recién instalado hubo frames lentos de varios segundos. La última captura no contenía APP_SCOUT_WARNING; eso tampoco demuestra fluidez constante en toda circunstancia.

## Hallazgos de lint pendientes, explicados

El escaneo produjo 74 Error y 1 Fatal, además de 667 Warning y 6 Hint. La tarea terminó porque abortOnError=false ya estaba configurado. No se añadieron exclusiones para ocultarlos.

Distribución de los 75 errores/fatal:

- 48 LocalContextGetResourceValueCall: lectura de recursos desde contexto Compose; revisar actualización correcta ante cambios de configuración/idioma.
- 15 MissingQuantity y 3 ImpliedQuantity: problemas de recursos plurales y cantidades.
- 3 CoroutineCreationDuringComposition: launch dentro de composición, en ArtistMenu.kt:107/138 y YouTubeArtistMenu.kt:125. Revisar posibilidad de repetir trabajo al recomponer.
- 2 StringFormatInvalid: formatos de cadenas que necesitan corrección.
- 1 NewApi: Theme.DeviceDefault.DayNight requiere API 29 mientras minSdk es 26, en res/values/styles.xml:16. Revisar recurso alternativo por versión.
- 1 SpecifyForegroundServiceType, Fatal: falta dataSync en la declaración correspondiente al descargador de actualizaciones, señalado desde downloadnotificationmanager.kt:60. Es una ruta distinta del reproductor corregido.
- 1 NonObservableLocale: LibraryMixScreen.kt:186.
- 1 UnusedMaterial3ScaffoldPaddingParameter: revisar tratamiento de espacio/insets del Scaffold.

Estos son diagnósticos estáticos, no 75 crashes reproducidos. Las ubicaciones corresponden al escaneo realizado; líneas pueden desplazarse con ediciones posteriores. No se ejecutó una segunda limpieza global de lint tras la última modificación de UI.

## Prioridades recomendadas para siguiente trabajo

1. **Compatibilidad:** revisar servicio de actualización dataSync y recurso que requiere API 29. Probar en Android 8/9 y versiones actuales, además del Android 13 utilizado.
2. **Rendimiento medible:** benchmark release/profileable con al menos diez arranques por condición, mismo estado ART, misma biblioteca y conectividad; separar primera ventana, Home utilizable y contenido remoto completo.
3. **Composición:** corregir launches señalados por lint y medir recomposiciones de Home antes de nuevas modificaciones.
4. **Estabilidad multimedia:** pruebas largas con pantalla apagada, cambios rápidos, pérdida de red, fin de cola, cierre de tarea y recreación de proceso.
5. **Recursos:** comparar memoria, CPU, tráfico y batería con reproducción sostenida; repetir con EQ y crossfade activados.
6. **Localización:** corregir plurales, formatos y recursos Compose; comprobar español y cambios de idioma.

## Conclusión de la auditoría

Hay correcciones concretas instaladas y evidencia funcional de la tarjeta multimedia y la carátula. También se retiraron bloqueos de inicio y trabajo redundante; el usuario confirmó notar mejor fluidez al abrir.

Quedan pendientes mediciones controladas de rendimiento sostenido, batería y compatibilidad con otros Android. Calidad seleccionada conservada no equivale a mejora acústica demostrada. La entrega cubre los defectos investigados y deja explícitas esas fronteras de validación.
