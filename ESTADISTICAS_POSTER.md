# Estadísticas — póster y tarjetas para compartir

Fecha: 8 de diciembre de 2026.

La pantalla de Estadísticas muestra el período elegido y deja exportar ese mismo período como imágenes. No cambia consultas, umbrales del recap ni la historia animada de `wrapped/`.

## Pantalla

1. El selector de período queda igual: continuo, semanas, meses y años.
2. El póster usa el tiempo del período como título, el nombre del período debajo y una línea con canciones, artistas y álbumes. La portada es la de la canción más escuchada, o la del artista si no hay canción.
3. Si no hay escucha, el póster lo dice y no ofrece compartir.
4. La tarjeta de recap del período, cuando existe, abre la historia que ya había.
5. Un solo ranking, con pestañas: Canciones, Artistas, Álbumes y Listas. Muestra 5 filas. **Ver más** llega a 20 y **Ver menos** vuelve a 5. Tocar y mantener pulsado conservan reproducción, navegación y menús.
6. Real / estimado y la carga de contenido pendiente solo aparecen en Listas.

## Compartir

El botón del póster abre una hoja con hasta cuatro imágenes de 1080×1920:

| Diseño | Cuándo sale | Qué lleva |
|---|---|---|
| Tiempo | Hay escucha en el período | Horas o minutos, período y conteos. La portada ocupa la parte alta. |
| Canción | Hay una canción top | Portada, título, artista y reproducciones. |
| Artista | Hay un artista top | Portada cuadrada, nombre y detalle. |
| Top | Hay al menos 2 canciones | Período y hasta 5 canciones. |

El color sale de la portada. Si no hay portada, el fondo es el violeta de MIMUSIC. La fuente grande de los números es BBH Bartle; el resto es Outfit, porque Bartle no tiene tildes.

Compartir guarda un PNG en la caché de la app y abre el selector del sistema. No escribe en la galería. Una escucha de menos de un minuto se muestra como 1 minuto. A partir de 48 horas no se agrega la línea de minutos restantes.

## Archivos

- `app/src/main/kotlin/com/music/vivi/ui/screens/StatsScreen.kt`
- `app/src/main/kotlin/com/music/vivi/ui/screens/stats/StatsPoster.kt`
- `app/src/main/kotlin/com/music/vivi/ui/screens/stats/StatsShareSheet.kt`
- `app/src/main/kotlin/com/music/vivi/ui/screens/stats/StatsShareRenderer.kt`
- `app/src/main/kotlin/com/music/vivi/ui/screens/stats/StatsShareMath.kt`
- `app/src/test/kotlin/com/music/vivi/ui/screens/stats/StatsShareMathTest.kt`
- Cadenas nuevas en `values/vivi_strings.xml` y `values-es/vivi_strings.xml`. El resto de idiomas cae al inglés.

## Verificación

`StatsShareMathTest` cubre el corte horas/minutos, qué diseños se generan y que el póster quede opaco y más oscuro abajo. `compileUniversalFossDebugKotlin` compiló. No se revisó en un dispositivo.
