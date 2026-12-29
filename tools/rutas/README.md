# Rutas de la guía "Por dónde empezar"

Estos programas arman los archivos `ComicUnlimited/Guides/ruta-*.json` (no van dentro de la app; se usan una vez, en una compu o en la nube).

1. Bajar la colección pública https://github.com/DieselTech/CBL-ReadingLists (por ejemplo, `git clone --depth 1`).
2. `python3 eventos.py <carpeta de CBL-ReadingLists> eventos.json`
   Junta, de las listas de las carpetas `Events`, qué serie y volumen son el "centro" de cada evento (mismo nombre que la lista).
3. `python3 armar_rutas.py <carpeta de CBL-ReadingLists> eventos.json ../../ComicUnlimited/Guides`
   Lee las listas de CBRO "with events" y "no events" de cada ruta y escribe un JSON por ruta.
4. Ruta "Todo Marvel" (Marvel Master Reading Order de CBRO, carpeta `Marvel/Master Reading Order/CBRO - With Events`): `python3 armar_maestro.py <carpeta de CBL-ReadingLists> eventos.json ../../ComicUnlimited/Guides` escribe `ruta-marvel.json`. Une las partes en orden (01–10, All-New All-Different 1 y 2, Legacy, Fresh Start, 11–14; las de Marvel NOW! repiten la Parte 10), saca los repetidos; esenciales = series principales de los grandes (lista `PRINCIPAL` del programa) y centro de cada evento; la era de cada posición es el menor año de los números principales de las 300 posiciones siguientes.
5. `python3 ajustar_historias.py <carpeta de CBL-ReadingLists> ../../ComicUnlimited/Guides`
   Con las rutas recién armadas, aplica los tramos revisados a mano: suma los números que faltan, ordena **según la historia, no según la fecha de salida** (la guía es la cronología de CMRO, comparada con CBRO, League of Comic Geeks y Marvel Guides) y escribe `historias.json` (historia, tipo y papel de cada número: Prelude, Core, tie-in esencial o complementario, Red skies, Epilogue; por qué y cuándo leerlo; en cuántas listas figura). Muestra dónde pone cada lista cada grupo. Tramos hechos: Avengers Disassembled → House of M (paso 1, 0.62), Civil War (paso 2, 0.63) y World War Hulk (paso 3, 0.64). **Cada tramo nuevo va en un `step(...)` más; los pasos ya publicados no se tocan**: `moves` guarda un paso por versión y las apps aplican los que le faltan a cada persona, así no se corre el punto de partida guardado. Se corre sobre las rutas sin ajustar (las que arma el paso 3, o las del commit `af75447`). Después, copiar los JSON a `android/app/src/main/assets/`.
6. `python3 historias_eventos.py <carpeta de CBL-ReadingLists> ../../ComicUnlimited/Guides`
   Clasifica y ordena **todos los demás eventos de todas las rutas** (0.65; 154 historias en total). Lo que se decide a mano está en `eventos_config.py`: el centro de cada evento, papeles, frases sin spoilers, qué se suma si falta. Los papeles que no están a mano salen de comparar las listas de cada evento, y el lugar de cada cruce es el que dice la mayoría (si empatan, CMRO; en DC, el orden maestro de CBRO). Escribe también `medals` (en qué número termina cada historia, para su medalla) y un paso nuevo de `moves` por ruta. Se corre después del paso 5, siempre sobre las rutas de la última versión **publicada** para que haya un solo paso por versión. Después, copiar los JSON a `android/app/src/main/assets/` y correr las pruebas de Android (`RouteDataTest`).
   Falta: rellenar los números de series regulares anteriores a 2000 que CBRO no incluye (por ejemplo Avengers #2–33 y #288–402, West Coast Avengers, Uncanny X-Men #298–461, X-Men de 1991).
7. Para revisar el orden: `python3 ver_camino.py ../../ComicUnlimited/Guides/ruta-avengers.json esencial "New Avengers (2004)" 40` (o `todo` en vez de `esencial`).

Formato de cada JSON: `series` = [nombre, volumen]; `items` = [código de Comic Vine, serie, número, tipo] con tipo 1 = serie principal (lista `PRINCIPAL`), 2 = centro de un evento, 0 = extra (otras series y cruces); `stages` = eras {t: nombre, y: años, i: desde qué posición}; `marks` = {i, t, k: "s" empezá por acá / "e" evento}.

## Páginas web validadas para controlar el orden

Regla (CLAUDE.md): se pueden leer al armar las rutas, solo si están validadas; se toman datos (serie, número, orden), nunca textos ni imágenes, y sus listas no se guardan en el repositorio. Entre un pedido y otro, unos segundos.

| Página | Resultado | Por qué |
|---|---|---|
| Continuity Guide (continuityguide.net) | **Validada** (diciembre de 2026) | Hecha por fans y al día. Ordena por la historia, después por fecha, y corta las series lo menos posible en los eventos. Su robots.txt deja leer los capítulos. En Civil War, 111 de 119 números en común caen entre los mismos números de la miniserie que en nuestra ruta; en World War Hulk, 95 de 105 (casi todas las diferencias son números de otras series que ella pone después del evento). Sus íconos dicen a qué personaje o equipo pertenece cada número; no dicen qué es esencial. Se parece mucho a CMRO: no contarla como una opinión del todo independiente. |
| Comic Book Herald (comicbookherald.com) | No se usa | Rechaza a los programas automáticos (403). Valen solo sus listas que ya están en CBL-ReadingLists. |

En CBL-ReadingLists también está la cronología de Spider-Man de Reddit (`Marvel/Characters/Spider-Man/Spider-Man Complete 616  Chronology (reddit)/`), útil para controlar sus números.
