#!/usr/bin/env python3
"""Arma casos.json: los mismos casos para probar las reglas de ProgressMerge.swift y ProgressMerge.kt.
Cada caso: clave, lo de acá, lo de la cuenta, cómo estaba antes (o nada) y cómo tiene que quedar."""
import json, pathlib
R = []
def caso(n, k, a, b, ok, base=None): R.append(dict(nombre=n, clave=k, aca=a, cuenta=b, base=base, queda=ok))
caso("gana lo último, completado", "lib/issue-1", {"t": "X", "st": "leyendo", "u": 5}, {"t": "X", "st": "quiero", "u": 9, "r": 4, "c": "l"},
     {"t": "X", "st": "quiero", "u": 9, "r": 4, "c": "l"})
caso("leído le gana a leyendo, con la primera fecha", "lib/issue-1", {"t": "X", "st": "leyendo", "u": 9}, {"t": "X", "st": "leido", "u": 5, "f": 3},
     {"t": "X", "st": "leido", "u": 9, "f": 3})
caso("leído en los dos", "lib/issue-1", {"t": "X", "st": "leido", "u": 9, "f": 8}, {"t": "X", "st": "leido", "u": 5, "f": 3, "r": 2},
     {"t": "X", "st": "leido", "u": 9, "f": 3, "r": 2})
caso("el comentario más nuevo, entero", "lib/issue-1", {"t": "X", "u": 9, "rv": "viejo", "rd": 1, "sp": True}, {"t": "X", "u": 5, "rv": "nuevo", "rd": 4},
     {"t": "X", "u": 9, "rv": "nuevo", "rd": 4})
caso("marcadores de los dos", "read/cv:1", {"n": 20, "p": 3, "o": 5, "b": [1, 2], "nt": {"1": "hola"}}, {"n": 20, "p": 9, "o": 8, "b": [2, 7], "nt": {"7": "chau"}},
     {"n": 20, "p": 9, "o": 8, "b": [1, 2, 7], "nt": {"1": "hola", "7": "chau"}})
caso("otra cantidad de páginas: no mezcla marcadores", "read/cv:1", {"n": 20, "p": 3, "o": 9, "b": [1]}, {"n": 24, "p": 9, "o": 8, "b": [2]},
     {"n": 20, "p": 3, "o": 9, "b": [1]})
caso("lista: al final los que faltaban", "lists/7", {"n": "Mía", "c": 1, "i": [{"id": "cv:2"}, {"id": "cv:1"}]}, {"n": "Otra", "c": 1, "i": [{"id": "cv:1"}, {"id": "cv:3"}]},
     {"n": "Mía", "c": 1, "i": [{"id": "cv:2"}, {"id": "cv:1"}, {"id": "cv:3"}]})
caso("marcas: los de los dos la primera vez", "guide/marked", [1, 2], [2, 5], [1, 2, 5])
caso("marcas: lo sacado en uno queda sacado", "guide/marked", [1, 3], [1, 2, 5], [1, 3, 5], [1, 2])
caso("marcas: sacado en el otro", "guide/unmarked", [1, 2, 9], [2], [2, 9], [1, 2])
caso("ruta: cada uno cambió una cosa", "guide/route:xmen", {"s": 5, "p": "everything"}, {"s": 9, "p": "essential"}, {"s": 9, "p": "everything"}, {"s": 5, "p": "essential"})
caso("ruta: la primera vez vale la cuenta", "guide/route:xmen", {"s": 5, "f": "bloques"}, {"s": 9}, {"s": 9, "f": "bloques"})
caso("sumados: saca y suma", "guide/add:avengers", [[1, "A", 1, "1", 9], [3, "A", 1, "3", 9]], [[2, "A", 1, "2", 9], [1, "A", 1, "1", 9]],
     [[1, "A", 1, "1", 9], [3, "A", 1, "3", 9]], [[2, "A", 1, "2", 9], [1, "A", 1, "1", 9]])
caso("números de Marvel de los dos", "prefs/links", {"10": 1}, {"11": 2}, {"10": 1, "11": 2})
caso("favoritos: la primera vez, la cuenta", "prefs/favorites", [["series", 1, "A", ""]], [["series", 2, "B", ""]], [["series", 2, "B", ""]])
caso("favoritos: cambiado acá", "prefs/favorites", [["series", 1, "A", ""]], [["series", 2, "B", ""]], [["series", 1, "A", ""]], [])
caso("Marvel: lo último", "marvel/5", {"s": "Thor", "o": 9, "p": 4}, {"s": "Thor", "o": 7, "p": 12}, {"s": "Thor", "o": 9, "p": 4})
caso("historial: la lectura más larga", "hist/a", {"s": 1, "e": 5}, {"s": 1, "e": 9}, {"s": 1, "e": 9})
pathlib.Path(__file__).with_name("casos.json").write_text(json.dumps(R, ensure_ascii=False, indent=0) + "\n")
print(len(R), "casos")
