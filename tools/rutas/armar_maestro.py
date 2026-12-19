# Arma ComicUnlimited/Guides/ruta-marvel.json: "Todo Marvel", el Marvel Master Reading Order de CBRO
# (carpeta "Marvel/Master Reading Order/CBRO - With Events" de CBL-ReadingLists, con los eventos adentro).
# Uso: python3 armar_maestro.py <carpeta de CBL-ReadingLists> eventos.json ../../ComicUnlimited/Guides
import sys,re,html,json,os

# Lo mismo que usa armar_rutas.py.
def norm(s):
    s = html.unescape(s).lower(); s = re.sub(r'^the ', '', s)
    return re.sub(r'[^a-z0-9]', '', s.replace('&', 'and'))
MARVEL = [(1961,"Edad de Plata"),(1970,"Edad de Bronce"),(1984,"Empieza la Era Moderna"),(1997,"Los héroes vuelven"),
          (2004,"Marvel Disassembled"),(2012,"Marvel NOW!"),(2015,"All-New, All-Different"),(2018,"Fresh Start"),
          (2021,"Timeless"),(2024,"Hoy")]
def load(root, f):
    d = open(os.path.join(root, f), encoding='utf-8-sig', errors='replace').read()
    out = []
    for m in re.finditer(r'<Book ([^>]*)>\s*<Database Name="cv" Series="(\d*)" Issue="(\d*)"', d):
        a = dict(re.findall(r'(\w+)="([^"]*)"', m.group(1)))
        out.append((html.unescape(a.get("Series", "")), a.get("Number", ""), a.get("Volume", ""), int(a.get("Year") or 0), int(m.group(3))))
    return out
def num1(n):
    try: return float(n) <= 1
    except: return False

root, corefile, outdir = sys.argv[1], sys.argv[2], sys.argv[3]
core = json.load(open(corefile))
folder = "Marvel/Master Reading Order/CBRO - With Events"
# Orden de las partes (las de Marvel NOW! repiten lo que ya está en la Parte 10).
PARTS = ["Marvel Master Reading Order Part #%02d" % n for n in range(1, 11)] + [
    "All-New, All Different Marvel- All-New, All-Different Marvel Part #1",
    "All-New, All Different Marvel- All-New, All-Different Marvel Part #2",
    "Marvel Master Reading Order- Marvel Legacy",
    "Marvel Master Reading Order- A Fresh Start",
] + ["Marvel Master Reading Order Part #%02d" % n for n in range(11, 15)]
# Camino "Esencial": las series principales de los grandes personajes y equipos (nombre exacto, cualquier
# volumen, con sus anuales y Giant-Size) y el centro de cada evento. Lo demás es extra.
PRINCIPAL = ["avengers","newavengers","mightyavengers","uncannyavengers","xmen","uncannyxmen","allnewxmen",
             "astonishingxmen","newxmen","amazingspiderman","spectacularspiderman","peterparkerspectacularspiderman",
             "superiorspiderman","spiderman","fantasticfour","thor","mightythor","captainamerica","ironman",
             "invincibleironman","incrediblehulk","hulk","immortalhulk","daredevil"]
def principal(name):
    n = norm(name)
    return any(n in (p, p+"annual", "giantsize"+p) for p in PRINCIPAL)

items = []; series = []; sidx = {}; seen = set()
for part in PARTS:
    for name, num, vol, year, cvi in load(root, os.path.join(folder, "[Marvel] %s (WEB-CBRO).cbl" % part)):
        if cvi in seen: continue
        seen.add(cvi)
        key = (name, vol)
        if key not in sidx: sidx[key] = len(series); series.append([name, int(vol) if vol.isdigit() else 0])
        kind = 2 if f"{norm(name)}|{vol}" in core else (1 if principal(name) else 0)
        items.append([cvi, sidx[key], num, kind, year])

# Era de cada posición: el menor año de los números principales de las próximas 300 posiciones
# (así una miniserie "retro" no adelanta la era y un número viejo suelto más adelante no la atrasa).
WINDOW = 300
principal_years = [(i, it[4]) for i, it in enumerate(items) if it[3] == 1 and it[4]]
suffix = [0]*len(items)
j = 0
for i in range(len(items)):
    while j < len(principal_years) and principal_years[j][0] < i: j += 1
    ys = [y for k, y in principal_years[j:j+40] if k < i + WINDOW]
    suffix[i] = min(ys) if ys else 0
def era_of(y):
    idx = 0
    for k, (start, _) in enumerate(MARVEL):
        if y >= start: idx = k
    return idx
stages = []; cur = -1
for i, it in enumerate(items):
    y = suffix[i] or it[4]
    e = era_of(y) if y else max(cur, 0)
    if e > cur:
        start, name = MARVEL[e]; end = MARVEL[e+1][0] if e+1 < len(MARVEL) else None
        stages.append({"t": name, "y": f"{start}–{end}" if end else f"{start}–", "i": i}); cur = e

# Puntos de partida: los eventos y el #1 de cada serie principal con 12 números o más.
from collections import Counter
counts = Counter(it[1] for it in items if it[3] == 1)
marks = []; marked = set()
for i, it in enumerate(items):
    key = it[1]
    if key in marked: continue
    if it[3] == 2:
        marked.add(key); marks.append({"i": i, "t": f"{series[key][0]} ({series[key][1]})", "k": "e"})
    elif it[3] == 1 and counts[key] >= 12 and num1(it[2]):
        marked.add(key); marks.append({"i": i, "t": f"{series[key][0]} ({series[key][1]})", "k": "s"})

data = {"id": "marvel", "title": "Todo Marvel",
        "source": "Marvel Master Reading Order de Comic Book Reading Orders (CBRO), vía CBL-ReadingLists",
        "series": series, "items": [it[:4] for it in items], "stages": stages, "marks": marks}
json.dump(data, open(os.path.join(outdir, "ruta-marvel.json"), "w"), separators=(",", ":"), ensure_ascii=False)
ess = sum(1 for it in items if it[3] > 0)
print(f"Todo Marvel: {len(items)} con todo · {ess} esenciales · {len(stages)} eras · {len(marks)} puntos de partida")
for j, s in enumerate(stages):
    end = stages[j+1]["i"] if j+1 < len(stages) else len(items)
    part = items[s["i"]:end]
    print(f"  ERA {s['t']} ({s['y']}): {sum(1 for it in part if it[3] > 0)} esenciales / {len(part)} con todo")
