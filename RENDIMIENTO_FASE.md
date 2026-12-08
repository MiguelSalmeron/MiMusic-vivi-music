# Rendimiento MIMUSIC — ejecución de plan.md

## Aislamiento

- Base previa: bf4c1121, rama backup/mimusic-before-performance-20261020.
- Rama de ejecución: perf/mimusic-plan-20261020.
- El snapshot previo incluye todos los cambios que estaban pendientes y plan.md.
- AUDITORIA_REPRODUCCION.md y PLAN_WIDGET.md no se modifican en esta fase.

## Restricciones vigentes

- Mantener calidad, bitrate, codecs, normalización, offload y crossfade.
- reportFullyDrawn() aprobado para medir Home utilizable.
- Batería: ADB por Wi-Fi, cable físicamente desconectado; sin simulación battery unplug.
- Orden: A, B, C. Mostrar mediciones y crear commit de cada punto antes del siguiente.
- C describe cambios de crossfade; la instrucción posterior del usuario los prohíbe. No activar esos escenarios sin una nueva instrucción que resuelva el conflicto. No presentar repeticiones de una configuración como escenarios diferentes.

## Compatibilidad previa: verificada

- AGP: 9.1.1, Gradle: 9.3.1, DSL del repo: android.newDsl=false.
- Plugin androidx.baselineprofile: estable 1.5.0.
- Macrobenchmark: 1.5.0. ProfileInstaller: 1.4.1. UiAutomator: 2.4.0.
- Propiedad Kotlin exacta: isProfileable = true. El JAR local de AGP expone isProfileable() y setProfileable(boolean), tanto en API pública como en DSL usada por el repo.
- El JAR publicado del plugin 1.5.0 declara mínimo AGP 8.0.0 y máximo recomendado exclusivo 10.0.0-alpha01.
- Proyecto temporal con AGP 9.1.1 + plugin 1.5.0 + DSL actual compiló :app:assembleBenchmark. Manifiesto del APK comprobado: profileable, shell=true.
- Evidencia temporal: /tmp/mimusic-plan-20261020/compatibility.log y compatibility-manifest.txt.

Fuentes oficiales: [Benchmark 1.5](https://developer.android.com/jetpack/androidx/releases/benchmark), [ApplicationBuildType 9.1](https://developer.android.com/reference/tools/gradle-api/9.1/com/android/build/api/dsl/ApplicationBuildType), [ProfileInstaller](https://developer.android.com/jetpack/androidx/releases/profileinstaller), [UiAutomator](https://developer.android.com/jetpack/androidx/releases/test-uiautomator).

## A. Baseline Profile

Estado: perfil propio generado, empaquetado y medido. Ambas series pasaron: 3 calentamientos excluidos y 10 arranques medidos por serie. Resultados del punto A completos.

### Verificación ejecutada

- `:app:assembleUniversalFossBenchmark`: BUILD SUCCESSFUL, 17 min 29 s. R8, minificación y reducción de recursos activos.
- APK instalado como `com.vivi.vivimusic.benchmark`, versión 6.0.5/74, minSdk 26, targetSdk 37. No sustituye la app debug del usuario.
- Manifiesto empaquetado: `profileable enabled=true shell=true`; sin `debuggable=true`.
- APK inicial contiene perfiles de dependencias: baseline.prof 17.054 bytes y baseline.profm 1.929 bytes. Esto todavía no prueba inclusión de reglas generadas de MIMUSIC.
- XML observado en API 33 contiene `home_ready` y `home_remote_available`. Evidencia: `/tmp/mimusic-plan-20261020/home-markers.xml`.
- Primer inicio manual abrió permisos: TotalTime 800 ms, WaitTime 809 ms. Excluido de resultados de arranque de Home.
- El primer empaquetado del generador falló porque heredaba una clave release ausente. Se configura firma debug únicamente para `nonMinifiedRelease`; release conserva su configuración.
- Reintento del generador empaquetó correctamente. Instalación bloqueada por MIUI: `INSTALL_FAILED_USER_RESTRICTED: Install canceled by user`. Cero tests ejecutados; no atribuirlo a incompatibilidad del plugin.
- Batería observada antes de medir: 100%, 36,7 °C, AC powered=true. No constituye medición de consumo.
- Generación válida: BUILD SUCCESSFUL en 3 min 45 s, 1 test, 8 ciclos. Se confirmó reportFullyDrawn en registro del sistema.
- Una ejecución anterior falló durante ciclo 9: registro contemporáneo isKeyguardLocked=true. Se conserva como fallo, no como perfil válido.
- Pantalla despierta temporalmente durante A con svc power stayon true; valor original 0 guardado para restaurar. No se desactivan optimizaciones de batería.
- Tras actualizar ejecutor, validación y copia: BUILD SUCCESSFUL en 5 min 23 s, 1 test, 11 ciclos. Perfil final: 41.754 reglas, 4.703 referencias a clases com.music.vivi.
- Archivos generados: app/src/main/generated/baselineProfiles/baseline-prof.txt y startup-prof.txt.
- Dependencia del generador limitada a universalFoss. El perfil compartido se copia a main. Variante benchmark registra explícitamente la carpeta generada mediante Sources.baselineProfiles; se detectó y corrigió que, sin ese registro, su APK solo incluía perfiles de dependencias.

- Generador: módulo baselineprofile, limitado a inicio y espera de Home.
- Variante final: universalFossBenchmark; paquete separado com.vivi.vivimusic.benchmark. No sustituye com.vivi.vivimusic.debug.
- Variante generadora no minificada: universalFossNonMinifiedRelease. Sus dependencias incluyen ProfileInstaller 1.4.1.
- Tareas reales verificadas: :app:assembleUniversalFossBenchmark y :baselineprofile:assembleUniversalFossNonMinifiedRelease. Con mergeIntoMain, consumidor expone generateBaselineProfile; no inventar nombres por variante.
- Home utilizable: fase inicial de datos completada, conexión del reproductor disponible, navegación en Home, overlay de carga terminado y dos frames antes de reportFullyDrawn().
- Marcador local: home_ready. Marcador remoto: home_remote_available, primera respuesta de Home incorporada al estado; no representa terminación de todas las solicitudes de red.
- No usar compilación completa speed para A/B. Registrar condición inicial ART y estado resultante, sin atribuir al perfil diferencias de configuración ajenas al tratamiento.

### A/B medido en API 33 físico

Datos crudos de los 20 arranques, en orden de ejecución: [startup-20261020.csv](measurements/startup-20261020.csv). `iteration` va de 0 a 9. p90 calculado por rango más cercano: noveno valor ordenado de diez.

| Métrica, ms | Sin perfil: mediana / p90 / rango | Con perfil: mediana / p90 / rango |
|---|---|---|
| TotalTime de am start | 697,5 / 883 / 634–1.032 | 573 / 584 / 555–584 |
| WaitTime de am start | 700,5 / 889 / 637–1.037 | 575,5 / 587 / 561–589 |
| Primer frame nativo, TTID | 690,386 / 877,807 / 624,020–1.021,266 | 566,777 / 574,856 / 548,854–578,774 |
| Señal Home utilizable, TTFD | 1.385,847 / 1.564,496 / 1.283,446–1.830,388 | 1.268,023 / 1.356,633 / 1.217,761–1.385,000 |
| Proxy Home | 2.123 / 2.471 / 1.826–2.719 | 2.026,5 / 2.210 / 1.882–2.256 |
| Proxy primera respuesta remota | 1.819,5 / 2.204 / 1.561–2.448 | 1.670,5 / 1.728 / 1.412–1.789 |

- Primer frame: los diez valores posteriores son menores que los diez anteriores. Reducción observada de mediana TTID: 17,9%. TotalTime y WaitTime también separan sus rangos.
- Home utilizable y ambos proxies: rangos solapados. Según criterio del plan, **sin diferencia demostrable**; no convertir sus medianas inferiores en afirmación de mejora.
- Ambos tests terminaron `OK (1 test)`. Duración total de control: 212,619 s; con perfil: 235,686 s, incluyendo calentamientos, compilación y trazas. Un calentamiento con perfil registró proxy Home de 20.382 ms; excluido de diez mediciones como los demás calentamientos, no ocultado como resultado medido.
- Compilación: `Partial`, `Disable`/`Require`, tres calentamientos por serie. Antes de ambos: `arm64 status=verify reason=install`. Primer arranque medido y final de ambas series: `arm64 status=speed-profile reason=cmdline`. No se ejecutó AOT completo `speed`.
- `compile --reset` manual fue denegado: `Only the system can clear all profile data`. No se presenta como normalización exitosa. Cada serie usó instalación, datos vacíos en paquete aislado y preparación de Macrobenchmark; estados efectivos anteriores comprobados en logs.
- APK con perfil SHA-256: `a93b5d5509dfbd7d7fb3474c1a87256128a3690db9e3d67f13e85605030e398f`.
- Control SHA-256: `69dd36515e536d51b18af7fc44ee250fdc2f6f173dc56b826ec6f6ea36c5a846`.
- Se compararon por SHA-256 las 1.212 entradas conservadas: iguales. Solo se retiraron `assets/dexopt/baseline.prof` y `baseline.profm`; control realineado y firmado con mismo certificado y esquema V2. La organización DEX es común: esta comparación no aísla el efecto de reordenar DEX mediante Startup Profile.
- APK final medido: baseline.prof 24.419 bytes y baseline.profm 1.076 bytes. Compilación minificada con perfil propio: BUILD SUCCESSFUL en 8 min 38 s.
- `Require` pasó y ART terminó en `speed-profile`. Listado directo de `/data/misc/profiles/cur/0/com.vivi.vivimusic.benchmark/`: `Permission denied`. **No se comprobó primary.prof mediante acceso directo** ni se usó root.

### Condiciones y límites

- Paquete medido: `com.vivi.vivimusic.benchmark`, universalFossBenchmark, no debuggable, profileable. Datos vacíos por serie; sin cuenta ni pistas en cola. No representa el volumen de datos persistidos de la app habitual.
- Red registrada: SSID `JLees_5G`, 5.200 MHz. Captura previa a control: RSSI −46 dBm. Volumen 0/15 en ambas capturas; no modificado para A. Alimentación externa activa; no son pruebas de batería.
- Temperatura capturada previa a control: 37,7 °C; final: 39,2 °C. Antes de serie con perfil: 38,8 °C; final: 37,8 °C. No se controló temperatura ni actividad de otras apps; orden fijo control → perfil. Cifras describen estas ejecuciones, no garantía para otros estados del teléfono.
- Proxies: origen anterior a comando `am start -W -S`; sondeo con pausa de 250 ms. Overhead máximo observado por sondeo medido: 1.118 ms en control, 927 ms con perfil; calentamiento llegó a 1.335 ms. No atribuir precisión de ±250 ms. TTFD usa señal nativa separada.
- La respuesta remota indica primer Home incorporado al estado; no final de toda red.
- Ajuste `stay_on_while_plugged_in` restaurado a valor original 0 tras A, verificado por lectura.
- Entrega final optimizada podrá usar sufijo `.debug` explícito mediante `-PmimusicBenchmarkApplicationIdSuffix=.debug`, misma firma de app habitual, para actualizarla conservando datos. Valor por defecto sigue `.benchmark`; cifras A/B corresponden exclusivamente al paquete aislado medido.

## B. Lint

En curso. Causa del Fatal: declaración de androidx.work.impl.foreground.SystemForegroundService en manifiesto fusionado. El archivo que construye ForegroundInfo no es la declaración del servicio.

- Primera ejecución previa a editar B falló por Metaspace de compilación, límite global local de 512 MiB. Duró 6 min 24 s; no se presenta como lint válido.
- Reintento modifica únicamente parámetro del comando: `-Dorg.gradle.jvmargs=-Xmx2048m -XX:MaxMetaspaceSize=1024m`. No se edita configuración global ni del proyecto.
- Lint previo nuevo completado: BUILD SUCCESSFUL en 9 min 45 s; 74 Error + 1 Fatal, 667 Warning, 6 Hint. XML y TXT copiados a /tmp/mimusic-plan-20261020/lint-before-B.* antes de editar fuentes.
- Aplicadas correcciones en manifiesto, valores base, nuevo values-v29 y NewMenuComponents. No fue necesario editar los 39 usos.
- Manifiesto fusionado de debug comprobado: SystemForegroundService foregroundServiceType=dataSync, exported=false. MusicService y ExoDownloadService conservan declaraciones originales.
- Gate y APK final se ejecutan con heap 4 GiB y Metaspace 1 GiB solo en comando, sin cambios de gradle.properties.
- Revisión de 39 cuerpos onClick de NewAction: ninguno necesita cuerpo composable. El recuento textual previo de 40 incluye definición de clase.
- Al terminar A se guardaron 51.789.378 bytes de trazas y JSON del ejecutor en `/tmp/mimusic-plan-20261020/native-traces`. Se desinstalaron solo com.vivi.vivimusic.benchmark y com.music.vivi.baselineprofile. Comprobación posterior: solo com.vivi.vivimusic.debug.
- APK habitual guardado para reversión en `/tmp/mimusic-plan-20261020/user-app-before-phase.apk`, 71.657.391 bytes. Todavía sin actualización final instalada.

## C. Batería

No iniciado. Requiere conexión Wi-Fi comprobada y desenchufar cable físicamente. Mantener ajustes protegidos.

## No probado

- API 26–28: sin imagen instalada; no se atribuirá cobertura de esas versiones.
- Toda medición o escenario que no se haya ejecutado se mantendrá separado de supuestos.
