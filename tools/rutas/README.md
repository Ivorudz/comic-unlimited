# Rutas de la guía "Por dónde empezar"

Estos programas arman los archivos `ComicUnlimited/Guides/ruta-*.json` (no van dentro de la app; se usan una vez, en una compu o en la nube).

1. Bajar la colección pública https://github.com/DieselTech/CBL-ReadingLists (por ejemplo, `git clone --depth 1`).
2. `python3 eventos.py <carpeta de CBL-ReadingLists> eventos.json`
   Junta, de las listas de las carpetas `Events`, qué serie y volumen son el "centro" de cada evento (mismo nombre que la lista).
3. `python3 armar_rutas.py <carpeta de CBL-ReadingLists> eventos.json ../../ComicUnlimited/Guides`
   Lee las listas de CBRO "with events" y "no events" de cada ruta y escribe un JSON por ruta.
4. Ruta "Todo Marvel" (Marvel Master Reading Order de CBRO, carpeta `Marvel/Master Reading Order/CBRO - With Events`): `python3 armar_maestro.py <carpeta de CBL-ReadingLists> eventos.json ../../ComicUnlimited/Guides` escribe `ruta-marvel.json`. Une las partes en orden (01–10, All-New All-Different 1 y 2, Legacy, Fresh Start, 11–14; las de Marvel NOW! repiten la Parte 10), saca los repetidos; esenciales = series principales de los grandes (lista `PRINCIPAL` del programa) y centro de cada evento; la era de cada posición es el menor año de los números principales de las 300 posiciones siguientes.
5. Para revisar el orden: `python3 ver_camino.py ../../ComicUnlimited/Guides/ruta-avengers.json esencial "New Avengers (2004)" 40` (o `todo` en vez de `esencial`).

Formato de cada JSON: `series` = [nombre, volumen]; `items` = [código de Comic Vine, serie, número, tipo] con tipo 1 = serie principal (lista `PRINCIPAL`), 2 = centro de un evento, 0 = extra (otras series y cruces); `stages` = eras {t: nombre, y: años, i: desde qué posición}; `marks` = {i, t, k: "s" empezá por acá / "e" evento}.
