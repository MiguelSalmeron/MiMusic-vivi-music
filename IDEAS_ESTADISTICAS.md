# MIMUSIC — Ideas para Estadísticas y Recaps

**Estado:** documento de ideas (borrador de producto)
**Fecha:** 25 de octubre de 2026
**Ámbito:** pantalla de Estadísticas, Recap, widgets, notificaciones e importación de historial
**Naturaleza:** no es un plan de implementación; es el backlog creativo para priorizar y después convertir en fases.

---

## 1. Resumen

La base ya existe y está bastante completa: hay una pantalla de estadísticas con varios rangos, tops de canciones/artistas/álbumes, historial de actividad y un Recap animado con playlist propia y audio.

Lo que falta es **convertir eso en un sistema de recaps multiperíodo** (día, semana, mes, 6 meses, año, todo, temporadas y archivo histórico), sumar **métricas de hábito** que ya se pueden calcular con los datos actuales (listening clock, racha, calendario, sesiones) y abrir la puerta a **estadísticas de playlists y de calidad de escucha**, que hoy no se pueden calcular porque el evento de escucha no guarda el origen ni los skips.

La oportunidad más grande: **casi ninguna app muestra "playlists más escuchadas"**. Es un diferenciador real, pero requiere empezar a registrar el contexto de reproducción. Cuanto antes se empiece, antes hay datos.

---

## 2. Diagnóstico del estado actual

### 2.1 Recap

- Un solo período posible: **año calendario en curso** (1 de enero al 31 de diciembre del año actual).
- No hay recaps de años anteriores, ni mensuales, semanales, diarios ni de 6 meses.
- No hay archivo: una vez generado, no queda una copia navegable de ese recap.
- Se marca como "visto" con un **flag global**, así que una vez visto no vuelve a aparecer nunca más.
- Cada generación de la playlist del recap crea una **playlist nueva** (mismo nombre, identificador nuevo): se pueden acumular duplicados.
- La secuencia visual ya está resuelta: intro, minutos escuchados, top 1, top 5 de canciones y artistas, álbum, cierre y playlist final. También tiene audio propio y tarjeta en Home.
- Solo se entra desde la pantalla de Estadísticas o desde la tarjeta de Home.

### 2.2 Estadísticas

- Selector continuo con seis rangos: **1 semana, 1 mes, 3 meses, 6 meses, 1 año y todo el tiempo**.
- Además hay pestañas con histórico **semanal, mensual y anual** (ventanas anteriores navegables).
- Muestra top de canciones, artistas y álbumes, en filas horizontales.
- Una hoja de "actividad" con tiempo total, tiempo histórico y conteos únicos de canciones, artistas y álbumes.
- Botón para reproducir en shuffle el top de canciones.
- **No hay:** vista por día, gráficos de tendencia, playlists, géneros, décadas, rachas, horas, sesiones, comparativas ni exportación.
- **"Semanal" es una ventana móvil de 7 días**, no la semana calendario (lunes a domingo). Eso confunde al comparar.
- Las listas se piden **sin límite**: con "todo el tiempo" y años de historial, la pantalla carga miles de elementos en una fila horizontal.

### 2.3 Qué se guarda hoy (y qué no)

Cada escucha registra únicamente:

- la canción,
- la fecha y hora,
- el tiempo escuchado.

**No se guarda:**

- si la reproducción venía de una playlist, un álbum, la radio, una búsqueda o "reproducir siguiente";
- si la canción se salteó;
- si se completó;
- cuántas veces se abrió una playlist.

Consecuencia directa: **"playlists más escuchadas" no se puede reconstruir hacia atrás**. Solo se puede aproximar cruzando canciones con las playlists que las contienen, y eso duplica conteos porque una misma canción puede estar en varias playlists.

Consecuencia secundaria: **skip rate y tasa de completado tampoco existen** hoy.

### 2.4 Detalles finos detectados

- **Artistas locales quedan afuera del top**: el ranking de artistas filtra solo artistas de YouTube, así que un artista que existe únicamente en archivos locales no aparece.
- **Tabla de play counts sin uso**: existe una tabla con conteos por año y mes, pero nadie la incrementa. Es código heredado; se podría eliminar o reactivar.
- **Listas sin paginación**: top de canciones y de artistas se cargan completos, sin límite, para cualquier rango.
- **Flag de recap global**: no distingue año, mes ni período; impide recordatorios por período.
- **Playlist duplicada**: generar el recap dos veces produce dos playlists iguales.
- **Semana móvil**: el corte semanal no coincide con la semana calendario.
- **Fechas "UTC de pared"**: las fechas se guardan y comparan de forma consistente, pero cualquier cálculo nuevo de día/semana debe respetar esa misma convención o los bordes se corren.

---

## 3. Ideas — Recap multiperíodo

### 3.1 Períodos

- **Selector de período** en la entrada del Recap: Hoy / Ayer, Esta semana, Este mes, Últimos 3 meses, Últimos 6 meses, Este año, Todo el tiempo.
- **Temporadas**: primavera, verano, otoño e invierno (ene–mar, abr–jun, jul–sep, oct–dic), como hace YouTube Music.
- **Recap en vivo**: el del período en curso se puede abrir en cualquier momento y se actualiza; no hay que esperar a diciembre.
- **Recap corto y recap largo** con el mismo motor:
  - historia de slides (el formato actual),
  - resumen de una sola pantalla para consultar rápido.
- **Recap a medida**: elegir un rango de fechas libre ("del 1 al 15 de marzo", "las vacaciones").
- **Recap por contexto**: "tu recap de los lunes", "tu recap de la madrugada", "tu recap del trabajo" (usando hora y día, sin datos nuevos).
- **Recap de un solo día**: "el día que más escuchaste" o "el día de ayer" como formato corto y compartible.

### 3.2 Archivo y retroactivos

- **Archivo navegable** de recaps pasados: "Semana 12", "Marzo 2026", "Verano 2026", "Recap 2025".
- **Recaps retroactivos**: generar el de 2025, 2024 o cualquier año con historial existente. Hoy los datos están, pero no hay forma de verlos como recap.
- **Guardado del recap**: que el recap generado quede como objeto consultable (no solo como experiencia que se muestra una vez).
- **Recordado por período**: cambiar el flag global por un registro de "este recap ya se vio", para poder volver a mostrarlo y para no repetir notificaciones.

### 3.3 Formato y narrativa

- **Progreso del año**: "vas 8.400 de 10.000 minutos", con barra y proyección a fin de año.
- **Top en movimiento**: "tu top 5 de este mes va cambiando" con posiciones anteriores.
- **Primeras veces**: primera escucha de un artista, de un álbum, de una canción; "el día que descubriste a X".
- **Aniversarios**: "hace un año descubriste esta canción".
- **Momento del año**: "tu canción del verano", "el mes más musical", "la semana más intensa".
- **Rachas dentro del recap**: mejor racha del período, días escuchando.
- **Playlist del recap** (ya existe) y **recap como radio**: reproducir el recap como cola continua, con el orden narrativo del recap en lugar de shuffle.
- **Recap con audio**: reutilizar el tema actual y hacer variantes cortas (10–15 segundos) para cada slide.

### 3.4 Comparativas y cápsulas

- **Vs. período anterior**: "escuchaste 23% más que en marzo".
- **Vs. mismo período del año pasado**: la comparación que más engancha y la que más pide la gente.
- **Comparador A/B**: elegir dos períodos y ver los dos lado a lado (tiempo, tops, artistas nuevos).
- **Cápsula del tiempo**: "qué escuchabas hace un año hoy", "tu top de hace 6 meses".
- **Deltas por entidad**: artistas que subieron, canciones que cayeron, álbum revelación.
- **"Tu año en una línea"**: timeline con los hitos (primer artista nuevo, canción más repetida, mes récord).

### 3.5 Distribución y recordatorios

- **Notificación semanal** (lunes): "tu recap de la semana está listo".
- **Notificación mensual** (día 1): "tu mes en música".
- **Notificación de temporada** y **aviso de recap anual**.
- **Tarjeta en Home** que rota: recap semanal, mensual o anual según corresponda.
- **Acceso directo desde el perfil** además de Estadísticas y Home.

### 3.6 Recap vacío y primer recap

- **Estado vacío cuidado**: "todavía no hay suficiente música para un recap", con progreso para desbloquearlo.
- **Recap de bienvenida**: a los 7 días de uso, un mini recap con lo primero que escuchaste.
- **Umbral configurable**: definir cuánto tiempo mínimo hace falta para considerar un período "con datos".

---

## 4. Ideas — Playlists

### 4.1 Rankings

- **Top playlists por tiempo escuchado.**
- **Top playlists por reproducciones/sesiones**: cuántas veces la abriste, no solo cuánto sonó.
- **Top playlists por % de completado**: cuántas canciones de la lista se escucharon enteras.
- **Top playlists por abandono**: cuántas canciones se saltearon.
- **Playlist del mes.**
- **La que más repetiste** (en el período).
- **La que tenés olvidada**: hace 6 meses o más que no la abrís.
- **La que más creció**: canciones agregadas en el período.
- **Fidelidad de playlist**: proporción de canciones que no skipeás.
- **Playlists compartidas**: cuánto escuchaste lo que te compartieron (si se puede distinguir el origen).

> **Nota de diferenciación:** no se encontraron apps de estadísticas que muestren "playlists más escuchadas". Es un diferenciador real, pero depende de registrar el origen de reproducción.

### 4.2 Playlists generadas desde las estadísticas

- **Top 50 del mes** (o del período elegido).
- **Descubrimientos del trimestre**: canciones que aparecieron por primera vez en el período.
- **"Redescubre"**: lo que no escuchás hace 6 meses.
- **"Guilty pleasures"**: tus top canciones que ni siquiera están en tu biblioteca.
- **"Nostalgia"**: lo más escuchado hace 1, 2 o 5 años.
- **"La playlist de la racha"**: las canciones de tus días consecutivos.
- **"Artistas en ascenso"**: los que más crecieron este mes.
- **"Un artista, una canción"**: top 1 de cada artista del período.
- **"El recap en playlist"** (ya existe) y **"el anti-recap"**: lo que casi no escuchaste.

### 4.3 Requisito de datos

Para que los rankings de playlists sean reales hace falta registrar, en cada escucha:

- desde qué cola/playlist/álbum/radio se lanzó;
- si hubo skip;
- si se completó.

Sin eso, solo hay aproximaciones por pertenencia (una canción está en N playlists), que sobrecuentan y dan resultados raros.

**Ventana de datos:** los recaps de playlists empezarían a tener datos desde el momento en que se empiece a registrar el origen. No hay forma de reconstruir el pasado.

### 4.4 Aproximaciones posibles sin datos nuevos

- Ranking de **álbumes** (ya existe) como proxy de "playlist".
- **Playlists más escuchadas por sus canciones**: sumar el tiempo de las canciones que contiene, con la aclaración de que puede duplicar.
- **Playlists más grandes / más escuchadas de tu biblioteca** por cantidad de canciones y por antigüedad.
- **Playlist más "tuyo"**: la que contiene mayor proporción de tus top canciones.

---

## 5. Ideas — Métricas nuevas

### 5.1 Hábitos y tiempo

- **Listening clock**: heatmap 7×24 (día de la semana × hora). Es la métrica con más efecto visual y sale del historial actual.
- **Calendario de actividad** tipo GitHub, 365 días, con intensidad por día.
- **Racha actual y récord** de días seguidos escuchando.
- **Sesiones**: cuántas, duración media, hora habitual de inicio, corte por 30 minutos de inactividad.
- **Hora y día favoritos**: "tu momento es el domingo a la noche".
- **Top de la madrugada / del lunes / del finde**.
- **Días de silencio**: rachas sin escuchar (con cuidado de no sonar culpabilizador).
- **Tiempo promedio por canción escuchada** y por sesión.
- **Evolución**: línea diaria, semanal y mensual con tendencia.
- **Dos períodos superpuestos** en un mismo gráfico.

### 5.2 Gusto y exploración

- **Repetición vs. exploración**: % de canciones nuevas sobre el total del período.
- **Artistas nuevos por mes** y acumulado.
- **Concentración**: qué porcentaje del tiempo se lleva tu top 10 (o top 1).
- **Artistas en ascenso y descenso**: ranking personal de esta semana vs. la anterior.
- **"Obsesión de la semana"**: la canción con más reproducciones en 7 días.
- **Décadas**: distribución por año del álbum (cuando exista el dato).
- **Géneros**: requiere metadata externa; hoy la base no guarda género.
- **Estacionalidad**: canciones que solo escuchás en ciertos meses.
- **"Tu próximo favorito"**: artistas con pocas reproducciones pero en crecimiento.
- **Mapa de descubrimiento**: artistas que aparecen juntos en tus períodos (co-ocurrencia).
- **Primeras veces**: catálogo de "la primera vez que escuchaste a…".

### 5.3 Calidad de escucha

Requiere registrar skips y completado.

- **Skip rate** global y por artista/álbum/género.
- **Tasa de completado** por canción y por playlist.
- **Canciones que siempre salteás** (y canciones que nunca).
- **Tiempo hasta el skip**: cuánto aguantás antes de pasar.
- **"Intocables"**: las que nunca salteaste.
- **Sesiones abandonadas**: cuántas veces cortaste a mitad de una playlist.

### 5.4 Rankings de por vida

- **Top 100 histórico** de canciones, artistas y álbumes.
- **Hall of fame**: primeros 10 artistas, primeros 10 álbumes.
- **"Tu artista de la vida"**.
- **Ranking por año**: el top de cada año, navegable.
- **Comparación entre años**: "2024 vs. 2025 vs. 2026".

### 5.5 Fuente técnica

- **Local vs. streaming**: proporción de tiempo.
- **Descargas vs. online**.
- **Calidad de audio** usada (si se registra).
- **Ecualizador/presets** más usados (más de configuración que de música, pero es dato).
- **Tiempo por dispositivo** si en el futuro hay sincronización.

### 5.6 Gamificación

- **Metas**: 10.000 minutos, 100 artistas nuevos, 30 días de racha, 50 álbumes completos.
- **Logros y badges**: anuales, por racha, por descubrimiento, por completar un álbum.
- **Niveles de oyente**: casual, explorador, obsesivo, coleccionista.
- **Progreso visible** en el perfil.
- **Logros sorpresa** al cerrar un recap.
- **Desafíos mensuales**: "escuchá 10 artistas que nunca hayas escuchado".

### 5.7 Integraciones y widgets

- **Widget "hoy"**: minutos escuchados y canción más repetida del día.
- **Widget de racha**: días consecutivos.
- **Widget "top de la semana"** con las 3 primeras canciones.
- **Widget "recap del mes"** con acceso directo.
- **Last.fm**: usar los scrobbles existentes para estadísticas combinadas (el proyecto ya tiene módulo de Last.fm).
- **Importación de historial** (ver sección 6.4).

---

## 6. Ideas transversales

### 6.1 Compartir

- **Tarjeta vertical** para stories con el resumen del período.
- **Collage 3×3** de álbumes o artistas.
- **Imagen larga** con el recap completo.
- **PDF del recap**.
- **Texto plano** para copiar y pegar.
- **Modo "solo lo bueno"**: elegir qué slides compartir antes de exportar.
- **Marca de agua opcional** con el logo de MIMUSIC.

### 6.2 Exportación

- **CSV del historial** (fecha, canción, artista, álbum, tiempo).
- **JSON completo** para backup.
- **Exportar un recap puntual** en imagen o PDF.
- **Importar/exportar** para no perder datos al cambiar de dispositivo.

### 6.3 Privacidad

- Respetar el ajuste de **pausar historial** que ya existe: si está activo, no se registra nada y el recap lo explica.
- **Indicador visible** de "historial en pausa" en la pantalla de estadísticas.
- **Recaps 100% locales** por defecto; compartir es siempre una acción explícita.
- **Borrar un período** del historial y **borrar todo** desde la propia pantalla.
- **Modo incógnito** para sesiones puntuales.

### 6.4 Importación de historial

- **Importar scrobbles de Last.fm** para llenar el pasado y habilitar recaps retroactivos.
- **Importar el historial extendido de Spotify** (archivo JSON de "Extended streaming history").
- **Importar el historial de YouTube Music** (Takeout).
- **Deduplicar** por canción + fecha aproximada.
- **Marcar visualmente** qué datos son importados y cuáles son propios.

Es probablemente la idea con más impacto para usuarios nuevos: les permite tener un recap decente desde el primer día, aunque no hayan usado MIMUSIC antes.

### 6.5 Accesibilidad y traducción

- Los gráficos necesitan **alternativa textual** (resumen de la tendencia) para lectores de pantalla.
- Respetar **reducir movimiento**: recap sin animaciones, con transiciones simples.
- Los recaps usan muchas cadenas nuevas: con más de 40 idiomas, la traducción es un costo real. Conviene centralizar textos y evitar frases únicas por slide.
- Números y fechas formateados según el locale.

### 6.6 Social (más adelante)

- **Comparar con amigos** (requiere backend o intercambio manual).
- **Recap compartido**: "tu año conmigo".
- **"Wrapped juntos"** para parejas o grupos.
- **Ranking de amigos** por minutos o artistas en común.
- **Perfil público** con top 5 y racha.

Todo esto implica servidor, cuentas y moderación: no entra en una primera fase.

---

## 7. Priorización sugerida

### Fase 1 — Quick wins (barato, visible, sin datos nuevos)

1. **Día** como rango (hoy, ayer) y **semana calendario** (lunes a domingo).
2. **Comparación con el período anterior** en la hoja de actividad.
3. **Listening clock** 7×24.
4. **Racha** actual y récord.
5. **Calendario de actividad** de 365 días.
6. **Top N con paginación** para que "todo el tiempo" no cargue miles de elementos.

**Por qué:** todo sale del historial existente, se nota muchísimo y no toca la base de datos.

### Fase 2 — Recap multiperíodo

1. Selector de período y temporadas.
2. Recap en vivo del período en curso.
3. Archivo de recaps y recaps retroactivos.
4. Formato corto (una pantalla) además del formato slides.
5. Comparativas vs. período anterior y vs. año pasado.
6. Notificaciones semanal/mensual y tarjeta rotativa en Home.
7. Arreglo del flag "visto" y de la playlist duplicada.

**Por qué:** es el corazón del pedido y reutiliza la secuencia visual que ya existe.

### Fase 3 — Playlists y calidad de escucha

1. Registrar **origen de reproducción** (playlist, álbum, radio, búsqueda).
2. Registrar **skip** y **completado**.
3. Top playlists por tiempo, sesiones, completado y abandono.
4. Playlists generadas por stats (Top 50 del mes, Descubrimientos, Redescubre, Guilty pleasures).
5. Skip rate y tasa de completado.

**Por qué:** habilita la sección más diferenciadora, pero necesita datos nuevos. Cuanto antes se empiece a registrar, antes hay algo que mostrar.

### Fase 4 — Apuestas grandes

1. Géneros y décadas (con metadata externa).
2. Logros, badges y metas.
3. Importación de historial (Last.fm, Spotify, YouTube Music).
4. Widgets de estadísticas.
5. Compartir avanzado (PDF, imagen larga, collage).
6. Social y comparación con amigos.

---

## 8. Riesgos y cuidados

- **Rendimiento**: hoy las listas se cargan completas. Sumar períodos, gráficos y comparativas sin paginar puede resentir la pantalla y el consumo de batería.
- **Crecimiento del historial**: la tabla de eventos crece sin límite. Conviene definir retención, compactación o al menos medir el impacto antes de sumar métricas.
- **Duplicados del recap**: generar la playlist dos veces crea dos playlists iguales.
- **Flag global de "visto"**: impide lógica por período y recordatorios.
- **Semántica de "semana"**: decidir lunes–domingo vs. ventana móvil y **decirlo en la UI**.
- **Zona horaria**: mantener la convención actual en todos los cortes nuevos o los bordes de día/semana se corren.
- **Playlists por pertenencia**: duplican conteos; no presentarlas como "más escuchadas" sin aclaración.
- **Recaps de playlists retroactivos**: no son posibles; comunicarlo antes de prometerlos.
- **Artistas locales**: hoy quedan fuera del top de artistas; corregir antes de sumar comparativas.
- **Géneros**: la metadata externa es incompleta e inconsistente; presentarlos como aproximados.
- **Traducciones**: muchas cadenas nuevas en más de 40 idiomas.
- **Privacidad**: cualquier importación de historial debe ser local, opcional y explicada.
- **Alcance social**: comparar con amigos implica backend; no mezclarlo con las fases locales.

---

## 9. Referencias del mercado

| Servicio | Qué aporta | Detalle |
|---|---|---|
| **Spotify — Listening stats** | Stats in-app con foco en "lo que tenés en repeat" y comparación con el oyente promedio | No organizado por rangos de fecha |
| **Apple Music — Replay** | Recaps **mensuales** además del anual | Mensual desde febrero de 2024 |
| **YouTube Music — Recap** | Recaps **anuales y estacionales** (primavera, verano, etc.) | Playlist personalizada por temporada |
| **Last.fm** | Ventanas de **7 / 30 / 90 / 180 / 365 días**, all-time y **rango personalizado** | Valida el set actual y sugiere sumar rango libre |
| **stats.fm** | Top por rangos, **top géneros**, **listening clocks** y **streaks** | Además, "mini-Wrapped" disponible todo el año |
| **BeenJammin** | Rangos 1 mes / 6 meses / 12 meses / all-time | Confirma que 6 meses es un rango esperado |
| **Sin referencias** | "Playlists más escuchadas" | No se encontraron apps que lo muestren: diferenciador, pero caro en datos |

**Nota de incertidumbre:** la página de ayuda de stats.fm devolvió 403 al momento de la investigación; sus funciones se confirmaron por el snippet del buscador y reseñas. El diagnóstico del código es sobre lectura estática, sin ejecutar la app.

---

## 10. Preguntas abiertas

1. **Foco**: ¿priorizar lo visual/compartible o lo analítico/comparativo? Cambia el orden de las fases.
2. **Semana**: ¿lunes–domingo o ventana móvil de 7 días? ¿Se muestra la elección en la UI?
3. **Origen de reproducción**: ¿se registra? ¿Desde qué versión? Sin esto no hay playlists reales.
4. **Skips y completado**: ¿se registran también? Habilita calidad de escucha.
5. **Importación de historial**: ¿entra en el alcance? Es la forma más rápida de que un usuario nuevo tenga recaps.
6. **Géneros**: ¿YouTube, Last.fm, ambos, o se dejan para más adelante?
7. **Retroactivos**: ¿hasta qué año se generan recaps? ¿Se limitan a los últimos 3?
8. **Social**: ¿solo local por ahora o hay intención de backend?
9. **Rendimiento**: ¿se acepta paginar/top N como comportamiento por defecto?

---

## 11. Especificación Cerrada del Recap (Decisiones de Producto y UX)

### 11.1 Principio rector
- **Stats analiza; Recap narra un período.**
- El Recap tiene inicio, desarrollo y cierre, adaptado automáticamente a la cantidad de datos del período.

### 11.2 Descubrimiento y frecuencia
- **Tarjeta en Home:** **apagada por defecto** (`ShowWrappedCardKey = false`). Si el usuario la activa en Ajustes, se muestra cuando hay un recap cerrado sin abrir (eliminando la fecha hardcodeada del `2026-02-01`).
- **Notificaciones:** opt-in recién **después de 2 semanas de uso**. Si el usuario ignora varias semanas seguidas, no se hace ninguna acción especial ni auto-pausa.
- **Recap Anual:** disponible **desde el 1 de diciembre** con los datos reales acumulados hasta el momento (para que siempre muestre datos en época de recaps), actualizándose durante diciembre y quedando **congelado el 1 de enero** como cierre definitivo del año.
- **Recap Diario:** vive **exclusivamente dentro del Hub** (Hoy / Ayer) a demanda. No aparece en Home y nunca envía notificaciones.

### 11.3 Uso y navegación
- **Estados por período:** cada período tiene su propio registro (`periodKey`):
  - **Abierto:** en cuanto el usuario entra (apaga el indicador de "nuevo").
  - **Completado:** al llegar a la placa final.
- **Reanudación:** si el usuario sale antes del final, se guarda la placa actual por **24 horas** para retomar donde dejó; pasado ese tiempo, reinicia en la portada. Se elimina el snackbar erróneo `"Found in Settings > Content"`.
- **Botón Atrás vs. Cerrar:**
  - Gesto/botón **Atrás** del sistema: vuelve **una placa atrás** (y sale en la placa 0).
  - Botón **X** superior: **cierra el recap completo** de inmediato, sin diálogo de confirmación.
- **Interacción:** las placas intermedias son 100% visuales para no cortar la historia; en la **última placa (Resumen)** todos los elementos (canciones, artistas, álbumes) son tocables para navegar o reproducir.
- **Atajos:** botón **"Saltar intro"** en la apertura y botón **"Ir al resumen"** siempre accesible para saltar directo al cierre.
- **Dirección y layout:** **swipe vertical** con indicador lateral de progreso y pista visual inicial. Bloqueado en vertical en móviles; tarjeta vertical centrada en tablets/foldables; `keepScreenOn` activo mientras está abierto.

### 11.4 Audio
- **Muteado por defecto:** inicia en silencio y recuerda la preferencia si el usuario activa el sonido.
- **Cero red mientras está muteado:** no se resuelven URLs de YouTube ni se crean streams hasta que el usuario active el sonido.
- **Convivencia con la música actual:** mientras está muteado, el reproductor principal de MIMUSIC **sigue sonando sin interrupción**. Si el usuario activa el audio del recap, pide `AudioFocus`, pausa el reproductor principal y al cerrar restaura su estado previo.
- **Fragmento y modo offline:** reproduce desde el 30% de la canción (o desde 0s si dura <60s), arreglando el crash cuando hay entre 1 y 4 canciones. En recaps diarios o cuando no hay red/caché, usa directamente el audio local (`wrapped_theme.mp3`).

### 11.5 Contenido y reglas
- **Umbrales mínimos:**
  - Diario: 10 min y 3 canciones.
  - Semanal: 30 min y 5 canciones.
  - Mensual: 2 h y 15 canciones.
  - Estacional / Semestral: 5 h y 25 canciones.
  - Anual / Historia: 10 h y 30 canciones.
- **Placas adaptativas (6 a 10 máx.):** se omiten las placas que no tengan datos suficientes (ej. no mostrar Top 5 Álbumes si solo escuchó 1). La placa de *tease* espera a `isDataReady` antes de avanzar.
- **Semana:** según el primer día de la semana del locale, mostrada con **fechas reales** (*"12 – 18 oct"*), nunca *"Semana 42"*.
- **Estaciones:** según hemisferio del dispositivo (con fallback a Trimestre 1–4).
- **Seis meses:** en Recap es **Semestre calendario** (Ene–Jun / Jul–Dic); en Stats se mantiene la ventana móvil de últimos 6 meses.
- **Comparativas:** solo se muestran si el período anterior cumple el umbral mínimo y la variación supera **±10% y 15 minutos**.
- **Perfil de oyente:** desde el recap Mensual en adelante, con etiquetas basadas en datos reales y el número que las respalda visible.

### 11.6 Datos y playlists del recap
- **Videos:** **opcional** (toggle para incluir o excluir videos en Stats/Recap, respetando por defecto el ajuste global).
- **Artistas locales:** **incluidos** tanto en Recap como en Stats (quitando el filtro exclusivo de YouTube).
- **Historial importado:** **se marca como importado**, suma en totales y recaps retroactivos, y evita falsos porcentajes de comparación cuando el período previo estaba vacío.
- **Borrado de historial:** se mantiene como hoy (recalcula en vivo; playlists ya creadas permanecen).
- **Playlist del recap adaptable (sin duplicados):** se guarda el vínculo `periodKey → playlistId`:
  - Si ya existe, **se actualiza y adapta** con las canciones del top del período (20 semanal, 30 mensual, 50 semestral/anual).
  - Si el usuario la renombró, se respeta su nombre.
  - Si el usuario la eliminó, vuelve a ofrecer crearla.
  - La portada se guarda en `filesDir` (persistente) en lugar de `cacheDir`.

### 11.7 Medición y accesibilidad
- **Medición 100% local:** tabla local de recaps vistos/completados y playlists generadas, sin telemetría externa.
- **Tipografía segura por idioma:** `BBH Bartle` solo cuando todos los glifos están soportados (Latin-1); fallback automático a `System Sans Black` para cirílico, árabe, CJK o caracteres extendidos, permitiendo 2–3 líneas con mínimo de `18sp`.
- **Accesibilidad:** soporte de *Reducir movimiento* (sin partículas ni auto-avance), strings traducibles en controles y agrupación semántica por placa para TalkBack.

---

## 12. Próximo paso

Con el Recap completamente definido, el siguiente paso es solidificar el bloque de **Playlists más escuchadas y nuevas métricas en Estadísticas** (registro de origen de reproducción, skips, Listening Clock, rachas y calendario) o pasar directamente a diseñar la arquitectura técnica (tablas Room, DAOs y pantallas).
