# Plan de ejecución — MIMUSIC, fase de rendimiento

> Documento de trabajo para el agente de código. Reemplaza como plan activo a cualquier plan de fases anteriores.
> `AUDITORIA_REPRODUCCION.md` se conserva como registro histórico (no es un plan).
> `PLAN_WIDGET.md` no se toca: pertenece a otra función.

## 0. Hechos verificados en el repositorio (no supuestos)

| Hecho | Evidencia |
|---|---|
| No existe módulo `baselineprofile` ni `macrobenchmark` | `settings.gradle.kts` solo incluye `:app` y librerías |
| No existe `baseline-prof.txt` ni perfil empaquetado | búsqueda en el repo sin resultados |
| No hay `androidx.benchmark`, `androidx.profileinstaller` ni `uiautomator` en el catálogo | `gradle/libs.versions.toml` |
| Gradle 9.3.1, AGP 9.1.1, Kotlin 2.3.10, KSP 2.3.6, Hilt 2.59.1, Room 2.8.4, Work 2.10.0 | `gradle/wrapper/gradle-wrapper.properties`, `gradle/libs.versions.toml` |
| `namespace = com.music.vivi`, `applicationId = com.vivi.vivimusic`, sufijo `.debug` | `app/build.gradle.kts:20,25,122` |
| `minSdk 26`, `compileSdk/targetSdk 37`, versionName 6.0.5/74 | `app/build.gradle.kts` |
| El lint Fatal viene de WorkManager, no de un servicio propio | `lint-results-universalFossDebug.txt:197` ("override `<service />` entry for SystemForegroundService") |
| `downloadnotificationmanager.kt:60` devuelve `ForegroundInfo(..., FOREGROUND_SERVICE_TYPE_DATA_SYNC)` | archivo real: `app/src/main/kotlin/com/music/vivi/vivimusic/updater/downloadmanager/downloadnotificationmanager.kt` |
| El manifiesto declara `MusicService` (mediaPlayback) y `ExoDownloadService` (dataSync); no declara `androidx.work.impl.foreground.SystemForegroundService` | `app/src/main/AndroidManifest.xml:257-277` |
| `styles.xml:16` usa `Theme.DeviceDefault.DayNight` (API 29) con minSdk 26 | `app/src/main/res/values/styles.xml:16` + lint línea 76 |
| Los 3 `launch` señalados están en menús que usan `NewActionGrid` | `ArtistMenu.kt:107,138`, `YouTubeArtistMenu.kt:125` |
| Causa raíz única: `NewAction.onClick` es `@Composable () -> Unit` y `NewActionGrid` lo invoca en composición | `ui/component/NewMenuComponents.kt:223-230` y `:176-184` (`action.onClick()` dentro de `if (performAction)`) |
| 40 usos de `NewAction(` en el código | `grep -rn "NewAction(" app/src/main/kotlin` |
| No hay `reportFullyDrawn()` ni `ReportDrawn` en la app | búsqueda sin resultados |
| Dispositivo: M2101K7BG, API 33, paquete debug instalado, ADB autorizado | `adb shell getprop`, `pm list packages` |
| AVD disponible: `Pixel_10`, target `android-37.0` | `~/.android/avd/Pixel_10.ini` |
| Lint actual: 75 errores, 667 warnings, 6 hints | `app/build/reports/lint-results-universalFossDebug.txt` |

## 1. Dependencias entre pasos

```
A (Baseline Profile: infraestructura → perfil → verificación → medición A/B)
 └── depende de: dispositivo online, variante profileable, cómputo de "Home utilizable" acordado
B (Lint: 4 correcciones + gate)
 └── independiente de A, pero se ejecuta después para no alterar el binario medido en A
C (Batería: 3 escenarios)
 └── depende de: ADB sin carga (o `dumpsys battery unplug`), cola persistente, volumen fijo, 90 min
D (Reporte corto)
 └── depende de A, B y C
```

**Advertencia de orden:** A mide el efecto del perfil sobre el mismo binario. Si B cambia código
después, la comparación A/B sigue siendo válida como medida del perfil, pero no representa el
binario final. Si se quieren cifras del binario final, repetir la serie "después" al cerrar B.

---

## A. Baseline Profile y medición de arranque

### A.1 Infraestructura mínima (crear; no existe)

1. `settings.gradle.kts`: incluir el módulo generador (nombre a decidir; el estándar es
   `:baselineprofile`). Verificar convención del repo antes.
2. `gradle/libs.versions.toml`: añadir plugin `androidx.baselineprofile`, librería
   `androidx.benchmark:benchmark-macro-junit4`, `androidx.profileinstaller` y, si se usa,
   `uiautomator`. **No hay versiones en el catálogo**: elegir estable compatible con AGP 9.1.1 y
   documentar el criterio; no fijar números a ciegas.
3. `app/build.gradle.kts`:
   - aplicar el plugin de baseline profile;
   - añadir `buildTypes { create("benchmark") { initWith(release); signingConfig = debug;
     isDebuggable = false; profileable = true; matchingFallbacks += "release" } }`
     (verificar el nombre exacto de la propiedad `profileable` en AGP 9.1.1);
   - `implementation(libs.androidx.profileinstaller)` en la variante profileable;
   - no tocar `proguard-rules.pro` ni `isMinifyEnabled` del release.
4. Módulo generador con `com.android.test`, `targetProjectPath = ":app"`,
   `experimentalProperties["android.experimental.self-instrumenting"] = true`.
5. Regla de perfil limitada al arranque: `startActivityAndWait()` + espera acotada a que Home esté
   interactuable. **No** añadir reglas de otras pantallas.

**Criterio de aceptación A.1**
- El módulo compila y `./gradlew :app:assembleUniversalFossBenchmark` (verificar nombre de tarea con
  `./gradlew :app:tasks --all | grep -i assemble`) termina en éxito.
- `git diff --stat` solo muestra `settings.gradle.kts`, catálogo, `app/build.gradle.kts`, el módulo
  nuevo y el perfil generado.

### A.2 Generación y empaquetado

```bash
# Listar tareas reales antes de ejecutar (los nombres dependen de sabor/variante)
./gradlew :baselineprofile:tasks --all | grep -i -E "baseline|benchmark"
./gradlew :baselineprofile:generateBaselineProfile   # verificar nombre exacto
```

Verificación de que el perfil viaja en el APK:

```bash
unzip -l app/build/outputs/apk/universalFoss/benchmark/app-universal-foss-benchmark.apk | grep -i baseline.prof
# esperado: assets/dexopt/baseline.prof
```

Instalación y comprobación en dispositivo:

```bash
PKG=com.vivi.vivimusic      # verificar applicationId de la variante benchmark
adb -s UWCM65P7EEGU5XTS install -r <apk>
adb -s UWCM65P7EEGU5XTS shell cmd package compile -m speed-profile -f $PKG
adb -s UWCM65P7EEGU5XTS shell dumpsys package $PKG | grep -iE "status=|prof"
adb -s UWCM65P7EEGU5XTS shell ls -l /data/misc/profiles/cur/0/$PKG/
```

**Criterio de aceptación A.2**
- `assets/dexopt/baseline.prof` presente en el APK.
- `primary.prof` instalado tras el primer arranque.
- Perfil no vacío y con reglas de clases de la app (no solo AndroidX).

### A.3 Protocolo de medición A/B (10 arranques por serie)

Condiciones idénticas y registradas: mismo APK salvo el perfil, misma cola persistente, misma red
(SSID anotado), mismo volumen, misma build (`benchmark`, no `debug`), mismo estado ART.

```bash
S="adb -s UWCM65P7EEGU5XTS shell"
PKG=<applicationId variante benchmark>

# Normalizar ART en CADA serie y verificar el estado
$S cmd package compile -m speed-profile -f $PKG
$S dumpsys package $PKG | grep -i "status="   # anotar el valor exacto

# 10 arranques en frío
for i in $(seq 1 10); do
  $S am force-stop $PKG
  $S am start -W -S -n $PKG/com.music.vivi.MainActivity
  sleep 5
done
```

- **No** usar `cmd package compile -m speed` para esta comparación: el AOT completo enmascara el
  efecto del perfil y fue el cambio que invalidó la medición de la auditoría anterior.
- Registrar por arranque: `TotalTime`, `WaitTime` y los dos proxies de A.4.
- Reportar los 10 valores crudos + mediana + p90.

**Criterio de aceptación A.3**
- 10/10 arranques válidos por serie, con el estado ART impreso en el log de cada serie.
- Diferencia reportada junto a la dispersión. Solo se afirma mejora si las dos distribuciones se
  separan (p. ej., los 10 valores posteriores por debajo de los 10 anteriores); en caso contrario se
  reporta "sin diferencia demostrable".

### A.4 "Home utilizable" y "contenido remoto" sin instrumentación nueva

La app **no** llama `reportFullyDrawn()`; `timeToFullDisplay` de Macrobenchmark no está disponible
sin añadir una señal de instrumentación. Dos opciones:

- **Opción 1 (sin tocar código, recomendada para esta fase):** proxy por `uiautomator`.
  ```bash
  $S 'uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; cat /sdcard/ui.xml' | grep -c "<node"
  ```
  Localizar una vez, tras carga manual, un nodo estable de Home y otro de una sección remota.
  Medir el tiempo desde `am start` hasta la primera aparición de cada nodo, con sondeo cada 250 ms.
  Reportar la resolución (±250 ms) y el overhead de `uiautomator` como límite.
- **Opción 2 (requiere aprobación):** añadir `reportFullyDrawn()` al terminar la carga de Home.
  Es instrumentación, no una función de usuario; no hacerlo sin confirmación.

**Criterio de aceptación A.4**
- Los marcadores elegidos están documentados con el dump que los contiene.
- Se etiqueta explícitamente cada métrica como *proxy*, no como "Home lista" ni "red completa".

### A.5 Riesgos de A
- Variante `benchmark` puede tener `applicationId` distinto: no sobrescribir la app `debug` del usuario.
- Flavors `foss/gms` × `universal/arm64/armeabi`: fijar una sola combinación y no cambiarla.
- Si el dispositivo entra en Doze durante la serie, anotarlo; no desactivar optimizaciones.

---

## B. Lint: cuatro correcciones, sin bajar severidades ni excluir

Baseline actual: **75 errores, 667 warnings, 6 hints**. Tras corregir 5 incidencias (1 Fatal + 1 NewApi
+ 3 Coroutine) el resultado esperado es **70 errores**, mismos warnings/hints.

### B.1 `SpecifyForegroundServiceType` (Fatal)

Causa real: WorkManager usa `androidx.work.impl.foreground.SystemForegroundService` y el manifiesto
no le declara tipo. El aviso apunta a `downloadnotificationmanager.kt:60` porque ahí se construye el
`ForegroundInfo`.

```xml
<service
    android:name="androidx.work.impl.foreground.SystemForegroundService"
    android:foregroundServiceType="dataSync"
    tools:node="merge" />
```

Verificación:
```bash
./gradlew :app:lintUniversalFossDebug
grep -c "SpecifyForegroundServiceType" app/build/reports/lint-results-universalFossDebug.txt   # 0
grep -n "SystemForegroundService" app/build/intermediates/merged_manifests/universalFossDebug/AndroidManifest.xml
```

**Criterio:** el Fatal desaparece, el manifiesto fusionado contiene `dataSync`, y una descarga de
actualización sigue mostrando notificación (prueba manual en dispositivo).

### B.2 `NewApi` en `res/values/styles.xml:16`

- `values/styles.xml`: `Theme.Widget.vivimusic` con un padre disponible en API 26
  (`android:style/Theme.DeviceDefault`; verificar que no rompa colores del widget).
- `values-v29/styles.xml`: la misma definición con `android:style/Theme.DeviceDefault.DayNight`.
- Mantener `colorBackground`. **No** añadir `tools:ignore`.

**Criterio:** 0 incidencias NewApi en ese archivo; widget renderiza en API 33 (dispositivo) y API 37
(AVD). API 26–28 **no se puede probar** (no hay imagen instalada): declararlo como limitación.

### B.3 `CoroutineCreationDuringComposition` en `ArtistMenu.kt:107,138` y `YouTubeArtistMenu.kt:125`

Causa raíz (no es ruido): `NewAction.onClick` es `@Composable () -> Unit` y `NewActionGrid` ejecuta
`action.onClick()` **durante composición** (`NewMenuComponents.kt:180`). Corregir en el componente:

1. `NewAction.onClick: () -> Unit` (no composable).
2. `NewActionGrid`: invocar la acción desde el manejador del `ToggleButton` (`onCheckedChange`),
   eliminando el estado `performAction` y el `LaunchedEffect(Unit)` por acción.
3. Ajustar los usos que el compilador exija (p. ej., `stringResource` dentro de `onClick` debe
   hohearse fuera de la lambda). Si algún uso necesita realmente cuerpo `@Composable`, detenerse y
   reportarlo en lugar de forzar el cambio.

**Criterio:** las 3 incidencias desaparecen; `play`, `shuffle` y `pin/unpin` se ejecutan **una sola
vez** por toque (prueba manual en ambos menús); sin `tools:ignore` nuevos; compila el módulo `app`.

### B.4 Gate
```bash
./gradlew :app:lintUniversalFossDebug
tail -3 app/build/reports/lint-results-universalFossDebug.txt   # esperado: 70 errors, 667 warnings, 6 hints
git diff --stat   # solo manifiesto, styles.xml, values-v29, NewMenuComponents.kt y hojistas necesarios
git diff | grep -iE "tools:ignore|severity|abortOnError|lint.xml"  # solo el tools:ignore preexistente
```

---

## C. Batería y recursos (3 escenarios)

### C.1 Preparación
- Cola persistente con duración > 30 min; anotar número de pistas y bitrate efectivo (sin cambiarlo).
- Volumen fijo por software: `adb shell media volume --stream 3 --set 8`.
- Pantalla apagada: `adb shell input keyevent 26`.
- **Carga:** por USB el teléfono carga y el % de batería no es medible. Opciones:
  - ADB por Wi-Fi (`adb tcpip 5555`, `adb connect <ip>:5555`) y desenchufar; verificar
    `dumpsys battery | grep powered` → `false`;
  - o `adb shell dumpsys battery unplug` (simulación; reportar como estimación).
- `adb shell dumpsys batterystats --reset` antes de cada escenario.

### C.2 Escenarios (30 min cada uno, mismo tiempo y cola)
| # | Configuración | Cómo se activa |
|---|---|---|
| 1 | Streaming normal | Ajustes: crossfade off, EQ desactivado (estado por defecto registrado) |
| 2 | Crossfade activado | Ajustes → crossfade (`crossfadeEnabled`) |
| 3 | EQ + crossfade | Ajustes → perfil de EQ activo (anotar perfil) + crossfade |

No modificar bitrate, codecs, normalización ni offload en ningún escenario.

### C.3 Métricas
```bash
PKG=com.vivi.vivimusic.debug
UID=$($S dumpsys package $PKG | sed -n 's/.*userId=\([0-9]*\).*/\1/p' | head -1)

$S dumpsys meminfo $PKG | grep -E "TOTAL PSS|TOTAL:"
$S dumpsys cpuinfo | grep -E "$PKG|TOTAL"
$S dumpsys netstats detail | grep -A6 "uid=$UID"
$S dumpsys batterystats --charged $PKG > batterystats-$N.txt
# opcional, 30 s de perfilado al inicio del escenario
$S perfetto -o /data/misc/perfetto-traces/bat-$N.perfetto-trace -t 30s sched freq idle am wm gfx view binder_driver dalvik memory
adb pull /data/misc/perfetto-traces/bat-$N.perfetto-trace
```
Muestrear PSS/CPU a los 1, 15 y 30 min.

**Criterio:** tabla cruda por escenario (no porcentajes inventados), con condiciones, hora, SSID,
perfil de EQ y limitaciones (Doze, temperatura, señal). Si sólo hay un Android físico (API 33),
declararlo; el AVD API 37 sirve para compatibilidad, no para consumo.

---

## D. Reporte final (corto)
- Tabla **medido / supuesto / no probado**.
- 10 arranques crudos por serie + mediana/p90 + estado ART de cada serie.
- Conteo de lint antes/después y confirmación de que no se tocaron severidades ni exclusiones.
- Métricas por escenario con sus límites.
- Versiones de Android probadas (API 33 físico; API 37 emulador si se usa) y las no probadas
  (API 26–28).
- Confirmación por `git diff` de que no se cambió calidad, bitrate, codecs, normalización, offload
  ni crossfade.

## E. Decisiones que requieren confirmación antes de ejecutar
1. Añadir `reportFullyDrawn()` (instrumentación) para medir "Home utilizable" con precisión, o
   aceptar el proxy `uiautomator`.
2. Medir batería con `dumpsys battery unplug` (simulado) o exigir ADB por Wi-Fi y desenchufar.
3. Cambiar el tipo de `NewAction.onClick` afecta 40 usos; si algún uso requiere lambda composable,
   se reporta y se decide alternativa (no forzar).
