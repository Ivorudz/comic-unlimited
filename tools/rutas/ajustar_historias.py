"""Ajusta una ruta ya armada (armar_rutas.py) con las historias revisadas a mano.

Uso: python3 ajustar_historias.py <carpeta de CBL-ReadingLists> <carpeta Guides>

- Cambia ruta-avengers.json: suma los números que faltan y ordena los tramos revisados.
- En ruta-marvel.json solo cambia el tipo de los cierres que pasan a ser esenciales.
- El orden sigue la historia (lo que pasa antes y después), no la fecha en que salió cada cómic.
- Escribe historias.json: qué papel cumple cada número (Prelude, Core, tie-ins, Red skies, Epilogue), por qué
  leerlo, cuándo, en cuántas listas del evento figura, y cómo pasar las posiciones viejas a las nuevas.
- Muestra dónde pone cada lista cada grupo (antes / durante / después), para revisar el orden.

Se corre una sola vez sobre las rutas recién armadas: si ya están ajustadas, avisa y no toca nada.
Los papeles y las frases los escribimos nosotros (sin spoilers); de las listas solo salen códigos y orden.
"""
import sys, re, html, json, os, glob

ROOT, OUT = sys.argv[1], sys.argv[2]
EV = "Marvel/Events/"
MGP = "Marvel/Master Reading Order/Marvel Guides/2004-2012 Marvel Disassembled/Part 02 House of M/[Marvel] 2004-2012 "
CMRO = "Marvel/Master Reading Order/CMRO/Main/*.cbl"

LISTS = {
    "disassembled": {
        "CBRO": [EV + "CBRO/2002-2007 - Part 7/[Marvel] Avengers Disassembled (WEB-CBRO).cbl"],
        "LoCG": [EV + "LoCG/[2004] Avengers Disassembled (Marvel Comics)(LoCG).cbl"],
    },
    "secretwar": {},
    "houseofm": {
        "CBRO": [EV + "CBRO/2002-2007 - Part 7/[Marvel] House of M (WEB-CBRO).cbl"],
        "LoCG": [EV + "LoCG/[2005-2006] House of M (Marvel Comics)(LoCG).cbl"],
        "Marvel Guides": [MGP + "Part 2.1 House of M Prelude (MG).cbl", MGP + "Part 2.2 The World of M (MG).cbl",
                          MGP + "Part 2.3 The Fall of the House of M (MG).cbl"],
    },
}
CORE = {"disassembled": [("Avengers", 1998, "500-503")], "secretwar": [("Secret War", 2004, "1-5")],
        "houseofm": [("House of M", 2005, "1-8")]}

AV, NA, SSM, IM, TH, CF, CA = [("Avengers", 1998), ("New Avengers", 2004), ("Spectacular Spider-Man", 2003),
    ("Iron Man", 1998), ("Thor", 1998), ("Captain America & the Falcon", 2004), ("Captain America", 2002)]
FF, EX, FIN = ("Fantastic Four", 1998), ("Excalibur", 2004), ("Avengers Finale", 2005)
HM = ("House of M", 2005)

# Cada grupo: papel, serie, números, por qué, cuándo, nota sobre el orden (opcional), tipo en la ruta (0 extra, 1 y 2 esencial).
STORIES = [
 {"id": "disassembled", "title": "Avengers Disassembled", "kind": "arc", "year": "2004",
  "about": "Un arco de cuatro números de Avengers, con tie-ins en otras series. Acá empieza la etapa moderna del equipo.",
  "groups": [
   ("prelude", AV, "72-76", "El #76 prepara cómo arranca el #500. Los anteriores llevan hasta ahí.", "Antes de Avengers #500", None, 1),
   ("redskies", SSM, "15-20", "Lleva el cartel de Disassembled, pero es una historia propia de Spider-Man.", "En cualquier momento antes de New Avengers #1", None, 0),
   ("prelude", IM, "84-85", "Muestra en qué anda Tony Stark justo antes.", "Antes de Avengers #500", None, 0),
   ("redskies", TH, "80-85", "Cuenta su propia saga, casi sin tocar la de los Avengers. Muy recomendada si te gusta Thor.", "Toda seguida, antes de Avengers #500",
    "CBRO la parte en dos y deja #82–85 para el final. Seguimos a CMRO y League of Comic Geeks, que la ponen entera antes.", 0),
   ("prelude", CF, "5-7", "Acerca a Captain America a lo que está por pasar en el equipo.", "Antes de Avengers #500", None, 0),
   ("prelude", CA, "29", "Empieza el último arco de esta serie, que sigue en el #30.", "Antes de Avengers #500", None, 0),
   ("core", AV, "500-503", "Es la historia en sí.", "Los cuatro seguidos", None, 1),
   ("complementary", EX, "8", "Qué pasa del lado de Genosha. Sirve si después vas a leer House of M.", "Después de Avengers #503",
    "Lo suma CBRO; League of Comic Geeks no lo incluye.", 0),
   ("complementary", IM, "86-89", "Lo que le toca vivir a Tony Stark por esos días.", "Después de Avengers #503 y antes de Avengers Finale",
    "League of Comic Geeks mezcla el #86 entre Avengers #500 y #501. Seguimos a CMRO y CBRO.", 0),
   ("epilogue", FIN, "1", "El cierre: la despedida de esta etapa del equipo.", "Después de Avengers #503 (y de Iron Man #89, si lo leés)",
    "CBRO lo deja al final de todos los cruces. Seguimos a CMRO, que lo pone justo después de Iron Man #89.", 1),
   ("complementary", CA, "30-32", "Termina el arco de Captain America que empezó en el #29.", "Después de Avengers Finale",
    "Las listas no coinciden: League of Comic Geeks los pone entre Avengers #502 y #503. Seguimos a CMRO.", 0),
   ("redskies", FF, "517-519", "Pasa después y es una aventura propia de los Fantastic Four.", "Después de Avengers Finale", None, 0),
  ]},
 {"id": "secretwar", "title": "Secret War", "kind": "event", "year": "2004–2005",
  "about": "Una miniserie de Nick Fury con varios héroes. Se cuenta sola, pero vuelve a importar más adelante.",
  "groups": [
   ("core", ("Secret War", 2004), "1-5", "Explica por qué cambia S.H.I.E.L.D. en New Avengers.", "Antes de New Avengers #1", 
    "Una lista de fans la pone entre New Avengers #3 y #4. Seguimos a CMRO y Marvel Guides.", 0),
   ("complementary", ("The Pulse", 2004), "6-9", "La misma historia vista por Jessica Jones y Luke Cage.", "Después de Secret War #5",
    "Marvel Guides pone el #6 entre Secret War #3 y #4. Seguimos a CMRO.", 0),
  ]},
 {"id": "houseofm", "title": "House of M", "kind": "event", "year": "2005",
  "about": "Un evento con miniserie propia de ocho números. Continúa lo que quedó abierto en Avengers Disassembled.",
  "groups": [
   ("prelude", EX, "13-14", "Lleva directo al comienzo de House of M.", "Antes de House of M #1", None, 0),
   ("core", HM, "1", "Es la historia en sí.", "Después de New Avengers #10", None, 2),
   ("complementary", ("The Uncanny X-Men", 1981), "462", "El evento visto por los X-Men de Uncanny.", "Después de House of M #1", None, 0),
   ("core", HM, "2-4", "Es la historia en sí.", "Después de House of M #1", None, 2),
   ("complementary", ("Mutopia X", 2005), "1-4", "Cómo es ese mundo para la policía de un barrio mutante.", "Entre House of M #4 y #5", None, 0),
   ("complementary", ("Spider-Man: House of M", 2005), "1-5", "La vida de Peter Parker en ese mundo.", "Entre House of M #4 y #5", None, 0),
   ("complementary", ("Incredible Hulk", 2000), "83-86", "Dónde está Hulk durante el evento.", "Entre House of M #4 y #5", None, 0),
   ("complementary", ("Black Panther", 2005), "7", "El evento visto desde Wakanda.", "Entre House of M #4 y #5", None, 0),
   ("complementary", ("Fantastic Four: House of M", 2005), "1-3", "Qué es de Doctor Doom en ese mundo.", "Entre House of M #4 y #5", None, 0),
   ("complementary", ("Iron Man: House of M", 2005), "1-3", "Qué es de Tony Stark en ese mundo.", "Entre House of M #4 y #5", None, 0),
   ("complementary", ("Wolverine", 2003), "33-35", "Cómo es la vida de Wolverine en ese mundo.", "Entre House of M #4 y #5", None, 0),
   ("redskies", ("Cable & Deadpool", 2004), "17", "Pasa por ese mundo, pero sigue su propia historia.", "Entre House of M #4 y #5", None, 0),
   ("complementary", ("New X-Men", 2004), "16-19", "Los alumnos de los X-Men en ese mundo.", "Entre House of M #4 y #5", None, 0),
   ("complementary", ("The Pulse", 2004), "10", "Se cruza con un personaje importante de la miniserie.", "Entre House of M #4 y #5", None, 0),
   ("redskies", ("The Pulse: House of M Special", 2005), "1", "Un diario inventado de ese mundo. Es una curiosidad, no hace avanzar la historia.", "Entre House of M #4 y #5", None, 0),
   ("complementary", ("The Uncanny X-Men", 1981), "463-465", "Sigue lo que empezó en el #462.", "Entre House of M #4 y #5", None, 0),
   ("redskies", ("Exiles", 2001), "69-71", "Los Exiles pasan por ese mundo dentro de su propia saga.", "Entre House of M #4 y #5", None, 0),
   ("redskies", ("New Thunderbolts", 2005), "11", "Usa ese mundo, pero sigue su propia historia.", "Entre House of M #4 y #5", None, 0),
   ("complementary", ("Captain America", 2004), "10", "Qué fue de Captain America en ese mundo. Se lee solo.", "Entre House of M #4 y #5", None, 0),
   ("complementary", ("House of M: Civil War", 2008), "1-5", "Cuenta el pasado de ese mundo.", "Entre House of M #4 y #5",
    "Se publicó en 2008, pero la historia pasa acá. CMRO lo deja para mucho después; CBRO y Marvel Guides lo ponen dentro del evento.", 0),
   ("complementary", ("House of M: Avengers", 2008), "1-5", "Muestra a otros héroes en ese mundo.", "Entre House of M #4 y #5",
    "Se publicó en 2008, pero la historia pasa acá. CMRO lo deja para mucho después; CBRO y Marvel Guides lo ponen dentro del evento.", 0),
   ("complementary", ("House of M: Masters of Evil", 2009), "1-4", "Sigue a los villanos en ese mundo.", "Entre House of M #4 y #5",
    "Se publicó en 2009, pero la historia pasa acá. CMRO lo deja para mucho después; CBRO y Marvel Guides lo ponen dentro del evento.", 0),
   ("core", HM, "5-8", "Es la historia en sí, hasta el final.", "Después de House of M #4", 
    "Las demás listas reparten los tie-ins entre los números de la miniserie. Seguimos a CMRO, que los junta entre el #4 y el #5: la historia se corta una sola vez.", 2),
   ("complementary", ("Giant-Size Ms. Marvel", 2006), "1", "Lo que el evento le deja a Ms. Marvel. Prepara su serie propia.", "Después de House of M #8", None, 0),
   ("epilogue", ("Decimation: House of M - The Day After", 2006), "1", "Cómo queda el mundo al día siguiente.", "Después de House of M #8", None, 1),
   ("complementary", ("Mutopia X", 2005), "5", "El final de Mutopia X, ya con el evento terminado.", "Después de House of M - The Day After", None, 0),
  ]},
]

def rng(t):
    a, _, b = t.partition("-")
    return [str(n) for n in range(int(a), int(b or a) + 1)]

def load(path):
    t = open(path, encoding="utf-8", errors="replace").read()
    out = []
    for a, b in re.findall(r"<Book ([^>]*)>\s*(<Database[^>]*>)", t):
        d = dict(re.findall(r'(\w+)="([^"]*)"', a)); m = re.search(r'Name="cv"[^>]*Issue="(\d+)"', b)
        if m: out.append((html.unescape(d["Series"]), int(d.get("Volume") or 0), d["Number"], int(m.group(1))))
    return out

cmro = [x for p in sorted(glob.glob(os.path.join(ROOT, glob.escape("Marvel/Master Reading Order/CMRO/Main") + "/*.cbl"))) for x in load(p)]
lists = {s: {n: [x for p in ps for x in load(os.path.join(ROOT, p))] for n, ps in l.items()} for s, l in LISTS.items()}
# Código de Comic Vine de cada (serie, volumen, número), de todas las listas juntas.
ID = {}
for l in [cmro] + [x for s in lists.values() for x in s.values()]:
    for n, v, k, i in l:
        ID.setdefault((n, v, k), set()).add(i)
def ids(s, t):
    out = [ID[(s[0], s[1], k)] for k in rng(t)]
    assert all(len(x) == 1 for x in out), (s, t, out)
    return [min(x) for x in out]

# MARK: ruta de Avengers
path = os.path.join(OUT, "ruta-avengers.json")
r = json.load(open(path))
if "rev" in r: sys.exit("ruta-avengers.json ya está ajustada: volvé a armarla con armar_rutas.py primero.")
old = r["items"]; S = [tuple(s) for s in r["series"]]
def sidx(s):
    if s not in S: S.append(s)
    return S.index(s)
where = {x[0]: i for i, x in enumerate(old)}
row = {x[0]: x for x in old}
def items(s, t, kind): return [[i, sidx(s), k, kind] for i, k in zip(ids(s, t), rng(t))]
def groups(story, a=0, b=None):
    g = next(x for x in STORIES if x["id"] == story)["groups"][a:b]
    return [it for role, s, t, why, when, note, kind in g for it in items(s, t, kind)]

first = where[ids(AV, "56")[0]] + 1
last = where[ids(NA, "20")[0]]
kept = lambda s, t: [row[i] for i in ids(s, t)]
name = lambda x: tuple(S[x[1]])
other = [x for x in old[first:last + 1]]
gla = [x for x in other if name(x)[0] == "G.L.A."]
glx = [x for x in other if name(x)[0] == "GLX-Mas Special"]
new = (items(AV, "57-64", 1) + kept(AV, "65-71") + groups("disassembled", 0, 1) + items(AV, "77-84", 1)
       + groups("disassembled", 1) + gla + groups("secretwar") + kept(NA, "1-10")
       + groups("houseofm") + kept(NA, "11-15") + glx + kept(NA, "16-20"))
done = {x[0] for x in new}
assert len(done) == len(new), "números repetidos en el tramo"
lost = [x for x in other if x[0] not in done]
assert not lost, ("se perderían", [(name(x), x[2]) for x in lost])
rest = old[:first] + old[last + 1:]
dup = [x for x in rest if x[0] in done]
assert not dup, ("ya estaban en otro lado", [(name(x), x[2]) for x in dup])
final = old[:first] + new + old[last + 1:]
pos = {x[0]: i for i, x in enumerate(final)}
assert len(pos) == len(final) and set(where) <= set(pos)
runs = []
for i, x in enumerate(old):
    if not runs or pos[x[0]] - runs[-1][1] != i - runs[-1][0]: runs.append([i, pos[x[0]]])
r["items"], r["series"] = final, [list(s) for s in S]
for s in r["stages"] + r["marks"]: s["i"] = pos[old[s["i"]][0]]
r["marks"] += [{"i": pos[ids(AV, "500")[0]], "t": "Avengers Disassembled (2004)", "k": "s"},
               {"i": pos[ids(HM, "1")[0]], "t": "House of M (2005)", "k": "e"}]
r["marks"].sort(key=lambda m: m["i"])
r["rev"] = 1
r["source"] = "Comic Book Reading Orders (CBRO), Complete Marvel Reading Order (CMRO) y League of Comic Geeks, vía CBL-ReadingLists"
json.dump(r, open(path, "w"), separators=(",", ":"), ensure_ascii=False)
print("Avengers:", len(old), "→", len(final), "· posiciones:", runs)

# MARK: ruta Todo Marvel (solo tipos)
mp = os.path.join(OUT, "ruta-marvel.json"); m = json.load(open(mp)); up = set(ids(FIN, "1") + ids(("Decimation: House of M - The Day After", 2006), "1"))
for x in m["items"]:
    if x[0] in up and x[3] == 0: x[3] = 1
json.dump(m, open(mp, "w"), separators=(",", ":"), ensure_ascii=False)

# MARK: historias.json y revisión del orden
stories = []
for st in STORIES:
    L = lists[st["id"]]; G = []
    core = [i for s, v, t in CORE[st["id"]] for i in ids((s, v), t)]
    print("\n##", st["title"], {n: len(l) for n, l in L.items()})
    used = set()
    for role, s, t, why, when, note, kind in st["groups"]:
        g = ids(s, t); used |= set(g)
        found = [sum(any(x[3] == i for x in l) for l in L.values()) for i in g]
        e = {"r": role, "ids": g, "w": why, "a": when}
        if L: e["f"] = [min(found), max(found)]
        if note: e["n"] = note
        G.append(e)
        def place(l):
            at = {x[3]: k for k, x in enumerate(l)}; C = [at[c] for c in core if c in at]; P = [at[i] for i in g if i in at]
            if not P or not C: return "-"
            return "/".join(sorted({"antes" if p < C[0] else "después" if p > C[-1] else f"tras {sum(c <= p for c in C)}" for p in P}))
        print(f"  {role:14}{s[0]} {t:8}", {n: place(l) for n, l in {**L, 'CMRO': cmro}.items()}, "listas", e.get("f"))
    for n, l in L.items():
        print("   en", n, "y sin papel:", [f"{x[0]} {x[2]}" for x in l if x[3] not in used])
    stories.append({"id": st["id"], "title": st["title"], "kind": st["kind"], "year": st["year"], "about": st["about"],
                    "lists": list(L), "groups": G})
seen = [i for s in stories for g in s["groups"] for i in g["ids"]]
assert len(seen) == len(set(seen))
json.dump({"stories": stories, "moves": {"avengers": {"rev": 1, "runs": runs}}},
          open(os.path.join(OUT, "historias.json"), "w"), indent=1, ensure_ascii=False)
