"""Clasifica y ordena los eventos de todas las rutas (después de ajustar_historias.py).

Uso: python3 historias_eventos.py <carpeta de CBL-ReadingLists> <carpeta Guides>

- Los eventos están en eventos_config.py: ahí van a mano el centro, los papeles y las frases (sin spoilers).
- Los papeles que no están escritos a mano salen de comparar las listas de cada evento.
- El lugar de cada cruce es el que dice la mayoría de las listas; si empatan, CMRO (en DC, el orden maestro de CBRO).
- Cada ruta cambia en un solo paso nuevo de `moves` (una versión publicada = un paso).
"""
import sys, os, re, glob, json, html, statistics
from collections import Counter
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from eventos_config import EVENTS, WHY, PLACE, REPLACE, FOLLOW, LEARN, STAGES, NOMARK, MOVE

ROOT, OUT = sys.argv[1], sys.argv[2]
ROUTES = ["avengers", "xmen", "spiderman", "batman", "justiceleague", "marvel"]
DC = {"batman", "justiceleague"}
KIND = {"core": 2, "essential": 1, "epilogue": 1, "prelude": 0, "complementary": 0, "redskies": 0}

def load(p):
    t = open(p, encoding="utf-8", errors="replace").read(); out = []
    for a, b in re.findall(r"<Book ([^>]*)>\s*(<Database[^>]*>)", t):
        d = dict(re.findall(r'(\w+)="([^"]*)"', a)); m = re.search(r'Name="cv"[^>]*Issue="(\d+)"', b)
        if m: out.append((html.unescape(d["Series"]), int(d.get("Volume") or 0), d["Number"], int(m.group(1))))
    return out
def norm(s): return re.sub(r"[^a-z0-9]", "", s.lower().replace("&", "and"))
def files(pat): return sorted(p for p in glob.glob(os.path.join(ROOT, "**", "*.cbl"), recursive=True) if pat in p)
def clean(p):
    t = re.sub(r"\[[^\]]*\]|\([^)]*\)", "", os.path.basename(p)[:-4]); return norm(t)
def num(k):
    m = re.match(r"-?[\d.]+", k); return float(m.group().rstrip(".") or 0) if m else 9e9

ALL = files("/Events/")
SRC = [("CBRO", "/Events/CBRO/"), ("LoCG", "/Events/LoCG/"), ("guía de Marvel", "/Events/Official/"), ("Marvel Guides", "/Events/Marvel Guides/"), ("Comic Book Herald", "/Events/CBH/")]
def event_lists(e):
    """Las listas de un evento: por nombre en Events, más las que se escriban a mano ({fuente: [trozos del nombre]})."""
    u = "/DC/" if e.get("dc") else "/Marvel/"; names = [norm(n) for n in e.get("lists", [e["title"]])]; out = {}
    for src, folder in SRC:
        if src not in e.get("sources", [src]): continue
        ps = [p for p in ALL if folder in p and u in p and clean(p) in names]
        if ps: out[src] = [x for p in ps for x in load(p)]
    for src, pats in e.get("extra", {}).items():
        ps = [p for q in pats for p in files(q)]
        assert ps, (e["id"], src, pats)
        out[src] = [x for p in ps for x in load(p)]
    return out

cmro = [x for p in files("CMRO/Main/") for x in load(p)]
DCO = ["Order Part #0", "New 52 Reading Order", "DC You", "DC Rebirth- DC Rebirth", "Infinite Frontier", "Dawn of DC"]
dcm = [x for q in DCO for p in files("DC/Master Reading Order/CBRO - With Events/") if q in p for x in load(p)]
CHRON = {}
for u, l in (("m", cmro), ("d", dcm)):
    d = CHRON[u] = {}
    for i, x in enumerate(l): d.setdefault(x[3], i)

routes = {r: json.load(open(os.path.join(OUT, f"ruta-{r}.json"))) for r in ROUTES}
hist = json.load(open(os.path.join(OUT, "historias.json")))
if "xmen" in hist["moves"]: sys.exit("Las rutas ya tienen los eventos: volvé a correr ajustar_historias.py primero.")
INFO, ID = {}, {}
def learn(n, v, k, i, first=False):
    INFO.setdefault(i, (n, v, k)); ID.setdefault((norm(n), v, k), [])
    if i not in ID[(norm(n), v, k)]: ID[(norm(n), v, k)].append(i)
CODE = {}
for l in [cmro, dcm] + [load(p) for q in LEARN for p in files(q)]:
    for x in l: CODE.setdefault((norm(x[0]), x[1], x[2]), x)
for r, old_s, new_s, ns in REPLACE:   # números que la lista de origen puso con el volumen equivocado
    R = routes[r]; a, b = R["series"].index(list(old_s)), None
    if list(new_s) not in R["series"]: R["series"].append(list(new_s))
    b = R["series"].index(list(new_s))
    for x in R["items"]:
        if x[1] == a and x[2] in ns: x[0], x[1] = CODE[(norm(new_s[0]), new_s[1], x[2])][3], b
for r in ROUTES:   # primero las rutas: si hay dos códigos para un número, vale el que ya está
    for x in routes[r]["items"]: learn(*routes[r]["series"][x[1]], x[2], x[0])
for x in CODE.values(): learn(*x)
for l in [cmro, dcm]:
    for x in l: learn(*x)
INROUTE = {x[0] for r in ROUTES for x in routes[r]["items"]}
LISTS = {e["id"]: event_lists(e) for e in EVENTS}
for ls in LISTS.values():
    for l in ls.values():
        for x in l: learn(*x)
def fix(i): return i if i in INROUTE else ID[(norm(INFO[i][0]), INFO[i][1], INFO[i][2])][0]   # un solo código por número
for ls in LISTS.values():
    for s in ls: ls[s] = [(*INFO[fix(x[3])], fix(x[3])) for x in ls[s]]
MAIN = {r: {x[0] for x in routes[r]["items"] if x[3] > 0} for r in ROUTES}
MAINS = {r: {x[1] for x in routes[r]["items"] if x[3] == 1} for r in ROUTES}   # series principales de cada ruta
MAINS = {r: {tuple(routes[r]["series"][k]) for k in s} for r, s in MAINS.items()}

MISSING = set()
def spec(t):
    """'Serie(1999) 1-3,5; Otra(2001) 0' → códigos en ese orden. 'Serie(1999) *' = todos los números conocidos."""
    out = []
    for part in filter(None, (p.strip() for p in t.split(";"))):
        m = re.match(r"(.+?)\((\d{4})\)\s*(.+)$", part); assert m, part
        s, v = norm(m.group(1)), int(m.group(2))
        for q in m.group(3).split(","):
            q = q.strip(); a = re.match(r"^(\d+)-(\d+)$", q)
            if q == "*": ks = sorted((k[2] for k in ID if k[:2] == (s, v)), key=num)
            else: ks = [str(n) for n in range(int(a.group(1)), int(a.group(2)) + 1)] if a else [q]
            for k in ks:
                if (s, v, k) not in ID:   # en un rango puede faltar un número que ninguna lista usa
                    MISSING.add(f"no existe {part}: {k}" + ("" if any(x[0] == s and x[1] == v for x in ID) else " (ni la serie)")); continue
                out.append(ID[(s, v, k)][0])
    return out

def slot(i, l, core):
    """Entre qué números del centro pone esta lista al número i: 0 = antes del #1, n = después del último."""
    at = {}
    for k, x in enumerate(l): at.setdefault(x if isinstance(x, int) else x[3], k)
    C = [at[c] for c in core if c in at]
    if i not in at or len(C) < max(2, len(core) * .6) and len(core) > 1 or not C: return None
    return sum(c < at[i] for c in C) if len(C) == len(core) else round(sum(c < at[i] for c in C) * len(core) / len(C))

bad = [f"{e['id']}: falta la lista {e.get('coreall') or e.get('corefrom') or ''}; hay {list(LISTS[e['id']])}" for e in EVENTS if not e.get("solo") and (not LISTS[e["id"]] or (e.get("coreall") or e.get("corefrom")) not in [None, *LISTS[e["id"]]])]
if bad: sys.exit("\n".join(bad))
used = {i for s in hist["stories"] for g in s["groups"] for i in g["ids"]}
warn, plan = [], []
for e in EVENTS:
    L = LISTS[e["id"]]; u = "d" if e.get("dc") else "m"; ch = CHRON[u]
    if not L and not e.get("solo"): warn.append(f"{e['id']}: sin listas")
    core = [i for i in spec(e.get("core", "")) if i not in used] if e.get("core") else []
    if e.get("corefrom"):   # las partes van escritas a mano y el orden sale de esa lista
        c = set(core); core = list(dict.fromkeys(x[3] for x in L[e["corefrom"]] if x[3] in c))
        assert set(core) == c, (e["id"], [INFO[i] for i in c - set(core)])
    if e.get("coreall"):   # cruce sin miniserie: todas sus partes, en el orden de esa lista
        out = {i for k in ("notcore", "essential", "prelude", "epilogue", "complementary", "redskies") for i in spec(e.get(k, ""))}; core = [x[3] for x in L[e["coreall"]] if x[3] not in used and x[3] not in out]
        core = list(dict.fromkeys(core))
    roles = {i: "core" for i in core}
    for role in ("essential", "prelude", "epilogue", "complementary", "redskies"):
        for i in spec(e.get(role, "")):
            if i not in used: roles.setdefault(i, role)
    members = list(roles)
    skip, hand = set(spec(e.get("skip", ""))), set(roles)
    if not e.get("only"):
        cnt = Counter(i for l in L.values() for i in {x[3] for x in l})
        for l in L.values():
            for x in l:
                if x[3] in roles or x[3] in used or x[3] in skip: continue
                roles[x[3]] = e.get("default") or ("redskies" if len(L) > 1 and cnt[x[3]] == 1 else "complementary"); members.append(x[3])
    for i in members:   # la serie principal de la ruta, durante un evento, hace falta para seguirla
        if i not in hand and roles[i] in ("complementary", "redskies") and i in MAIN[e["home"].split()[0]]: roles[i] = "essential"
    order = sorted((i for i in ch if i in roles or i in core), key=ch.get)
    slots, split = {}, {}
    if core:
        for i in members:
            if i in core: continue
            s = {n: slot(i, l, core) for n, l in L.items()}; s["CMRO" if u == "m" else "CBRO maestro"] = slot(i, order, core)
            s = {n: x for n, x in s.items() if x is not None}
            if not s: slots[i] = 0 if roles[i] == "prelude" else len(core); continue
            c = Counter(s.values()); top = max(c.values()); best = [x for x in c if c[x] == top]
            pref = s.get("CMRO", s.get("CBRO maestro", s.get("CBRO")))
            slots[i] = best[0] if len(best) == 1 else pref if pref in best else sorted(best)[len(best) // 2]
            if i not in hand and roles[i] == "essential" and slots[i] == 0: roles[i] = "prelude"
            if i not in hand and e.get("before") and slots[i] == 0: roles[i] = e["before"]
            if e.get("first") and roles[i] in ("complementary", "essential", "redskies"): slots[i] = max(slots[i], e["first"])
            if roles[i] == "prelude": slots[i] = 0
            if roles[i] == "epilogue": slots[i] = len(core)
            split[i] = (min(s.values()), max(s.values()))
        for t, k in e.get("slots", {}).items():
            for i in spec(t): slots[i] = k if isinstance(k, int) else core.index(spec(k)[0]) + 1   # número, o detrás de qué parte del centro va
        by = {}   # adentro de una serie los números no van para atrás
        for i in slots: by.setdefault(INFO[i][:2], []).append(i)
        for l in by.values():
            low = 0
            for i in sorted(l, key=lambda i: num(INFO[i][2])): low = slots[i] = max(low, slots[i])
    plan.append(dict(e=e, hand=hand, core=core, roles=roles, slots=slots, split=split, ch=ch, lists=L)); used |= set(roles)

# MARK: orden de cada ruta
def key(i): return INFO[i][:2]
def reorder(r, p):
    """Suma lo que falta y deja el evento de corrido: centro en orden y, entre número y número, cada serie junta."""
    R = routes[r]; seq = R["seq"]; e = p["e"]; pos = {i: k for k, i in enumerate(seq)}
    want = e.get("add", ""); want = want.get(r, "") if isinstance(want, dict) else want
    more = p["also"].get(r, set()) if isinstance(p["also"], dict) else p["also"]
    add = [i for i in p["roles"] if i not in pos and (want == "all" or p["roles"][i] in want.split() or i in more)]
    ch, n = p["ch"], len(p["core"])
    if add: R["added"] += len(add)
    mine = [i for i in p["roles"] if i in pos or i in add]
    if not mine: return
    for i in add:
        if key(i) in MAINS[r]: R["kind"][i] = max(1, R["kind"][i])
    if not p["core"]:   # estandarte o arco sin centro: solo papeles; lo que se suma va por cronología
        for i in sorted(add, key=lambda i: ch.get(i, 0)): insert(R, i, ch)
        return
    here = [i for i in p["core"] if i in pos]
    block = [i for i in mine if i in p["core"] or 0 < p["slots"][i] < n or i in add or p["roles"][i] in e.get("pull", "").split()]
    # Los de antes y después solo se mueven si están del lado equivocado.
    if here:
        a, b = pos[here[0]], pos[here[-1]]
        for i in mine:
            if i in block: continue
            if p["slots"][i] == 0 and pos[i] > a or p["slots"][i] == n and pos[i] < b: block.append(i)
        inb = set(block); lo = min([a] + [pos[i] for i in block if i in pos and abs(pos[i] - a) < 400]); hi = max([b] + [pos[i] for i in block if i in pos and abs(pos[i] - b) < 400])
        between = [i for i in seq[a:b + 1] if i not in inb]
    else: inb = set(block); between = []; a = None
    s = {i: p["slots"].get(i, 0) for i in block}
    chunks = {k: [] for k in range(n + 1)}
    rank = lambda i: ch.get(i, 10 ** 6 + pos.get(i, 0))
    for k in range(n + 1):
        here_ = [i for i in block if i not in p["core"] and s[i] == k]; g = {}
        for i in here_: g.setdefault(key(i), []).append(i)
        for l in sorted(g.values(), key=lambda l: statistics.median(map(rank, l))): chunks[k] += sorted(l, key=lambda i: num(INFO[i][2]))
    new = list(chunks[0])
    for k, c in enumerate(p["core"], 1): new += [c] + chunks[k]
    new = [i for i in new if i in inb]
    # Lo que no es del evento pero estaba en el medio: detrás del número anterior de su serie; si no, antes o después.
    before, after = [], []
    for i in between:
        prev = [x for x in new if key(x) == key(i) and num(INFO[x][2]) < num(INFO[i][2])]
        nxt = [x for x in new if key(x) == key(i) and num(INFO[x][2]) > num(INFO[i][2])]
        if prev and nxt: new.insert(new.index(prev[-1]) + 1, i)
        elif nxt or not prev and any(key(x) == key(i) for x in before): before.append(i)
        elif prev: after.append(i)
        else: (before if pos[i] < a + (b - a) / 2 and not any(key(x) == key(i) for x in after) else after).append(i)
    if e.get("at"):   # lugar escrito a mano: justo después de ese número
        rest = [i for i in seq if i not in inb]; k = rest.index(spec(e["at"])[0]) + 1
        R["seq"] = rest[:k] + [i for i in new if i in inb] + rest[k:]
    elif here:
        cut = a
        rest = [i for i in seq if i not in inb and i not in set(between)]
        k = sum(1 for i in seq[:cut] if i not in inb)
        R["seq"] = rest[:k] + before + new + after + rest[k:]
    else:
        rest = [i for i in seq if i not in inb]; k = place(R, new, ch, rest); first = len(chunks[0])
        # Lo de la historia que ya estaba y quedó del lado equivocado se corre con ella.
        late = [i for i in rest[k:] if i in p["roles"] and p["slots"][i] == 0]; early = [i for i in rest[:k] if i in p["roles"] and p["slots"][i] == n]
        cut = sum(i not in early for i in rest[:k]); rest = [i for i in rest if i not in late and i not in early]
        for i in late: new.insert(max([j + 1 for j, x in enumerate(new[:first]) if key(x) == key(i) and num(INFO[x][2]) < num(INFO[i][2])], default=0), i); first += 1
        R["seq"] = rest[:cut] + new + early + rest[cut:]
STORY = {i: p["e"]["id"] for p in plan if p["core"] for i in p["roles"]}
def insert(R, i, ch):
    """Un número suelto: por cronología, sin pasar para atrás dentro de su serie."""
    seq = R["seq"]; ks = [(k, num(INFO[x][2])) for k, x in enumerate(seq) if key(x) == key(i)]; n = num(INFO[i][2])
    lo = max([k + 1 for k, m in ks if m < n], default=0); hi = min([k for k, m in ks if m > n and k >= lo], default=len(seq))
    k = min(max(place(R, [i], ch) if i in ch else lo, lo), hi)
    while 0 < k < hi and STORY.get(seq[k]) and STORY.get(seq[k]) == STORY.get(seq[k - 1]): k += 1   # no parte un evento al medio
    seq.insert(k, i)
def place(R, new, ch, seq=None):
    """Dónde va algo que la ruta no tenía: el hueco donde la cronología queda con menos números al revés."""
    seq = seq if seq is not None else R["seq"]; ks = sorted(ch[i] for i in new if i in ch); assert ks, [INFO[i] for i in new]
    p = ks[0] if len(ks) < 3 else ks[len(ks) // 4]
    main = [(k, ch[i]) for k, i in enumerate(seq) if i in ch and R["kind"][i] > 0]
    cost = sum(c < p for _, c in main); best, at = cost, 0
    for k, c in main:
        cost += 1 if c > p else -1
        if cost < best: best, at = cost, k + 1
    return at

for r in ROUTES:
    R = routes[r]; R["seq"] = [x[0] for x in R["items"]]; R["kind"] = {x[0]: x[3] for x in R["items"]}; R["added"] = 0; R["old"] = list(R["seq"])
for r, sid in FOLLOW:   # una historia ya revisada en la ruta de Avengers: mismo orden y mismos papeles en esta ruta
    R = routes[r]; st = next(s for s in hist["stories"] if s["id"] == sid); roles = {i: g["r"] for g in st["groups"] for i in g["ids"]}
    av = [x[0] for x in routes["avengers"]["items"]]; ch = {i: k for k, i in enumerate(av)}; core = [i for i in av if roles.get(i) == "core"]
    roles = {i: x for i, x in roles.items() if i in ch}; at = [ch[c] for c in core]
    reorder(r, dict(e={"add": "core"}, core=core, roles=roles, ch=ch, also=set(), slots={i: sum(c < ch[i] for c in at) for i in roles if i not in core}))
    for i, role in roles.items():
        if i in R["kind"]: R["kind"][i] = max(R["kind"][i], KIND[role])
for p in sorted(plan, key=lambda p: int(p["e"]["year"][:4])):
    a = p["e"].get("also", ""); p["also"] = {r: set(spec(x)) for r, x in a.items()} if isinstance(a, dict) else set(spec(a))
    for r in ROUTES:
        R = routes[r]; home = r in p["e"].get("home", "").split()
        if home:
            for i in p["roles"]: R["kind"].setdefault(i, 0)
            reorder(r, p)
        for i, role in p["roles"].items():
            if i in R["kind"] and role != "core" and R["kind"][i] == 2 and (home or r == "marvel"): R["kind"][i] = KIND[role]   # lleva el nombre del evento, pero no es el centro
            if i in R["kind"] and (home or r == "marvel" and role in ("core", "epilogue")): R["kind"][i] = max(R["kind"][i], KIND[role] if role != "essential" or i in p["hand"] else 0)
for r, what in PLACE.items():   # números que completan una serie (sin ser de un evento)
    R = routes[r]; ch = CHRON["d" if r in DC else "m"]
    for t, kind in what:
        ids = [i for i in spec(t) if i not in set(R["seq"])]
        for i in ids: R["kind"][i] = kind
        for i in ids: insert(R, i, ch); R["added"] += 1

for r, what, after in MOVE:   # tramos sueltos que quedaron lejos de su época
    seq = routes[r]["seq"]; ids = [i for i in spec(what) if i in seq]; rest = [i for i in seq if i not in set(ids)]
    k = rest.index(spec(after)[0]) + 1; routes[r]["seq"] = rest[:k] + ids + rest[k:]

# MARK: escribir las rutas
def back(seq):
    last, n = {}, 0
    for i in seq:
        x = num(INFO[i][2]); n += x < last.get(key(i), -9); last[key(i)] = x
    return n
for r in ROUTES:
    R = routes[r]; seq = R.pop("seq"); kind = R.pop("kind"); old = R.pop("old"); added = R.pop("added")
    assert len(set(seq)) == len(seq) and set(old) <= set(seq), r
    S = [tuple(s) for s in R["series"]]; sx = {s: k for k, s in enumerate(S)}; keep = {x[0]: x for x in R["items"]}; items = []
    for i in seq:
        if i in keep: x = keep[i]; items.append([i, x[1], x[2], kind[i]])
        else:
            s = INFO[i][:2]
            if s not in sx: sx[s] = len(S); S.append(s)
            items.append([i, sx[s], INFO[i][2], kind[i]])
    pos = {i: k for k, i in enumerate(seq)}
    for m in R["stages"]: m["i"] = 0 if m["i"] == 0 else pos[spec(STAGES[r, m["t"]])[0] if (r, m["t"]) in STAGES else old[m["i"]]]
    R["marks"] = [m for m in R["marks"] if (r, m["t"]) not in NOMARK]
    for m in R["marks"]: m["i"] = pos[old[m["i"]]]
    assert all(a["i"] < b["i"] for a, b in zip(R["stages"], R["stages"][1:])), (r, R["stages"])
    if r != "marvel":
        have = {norm(re.sub(r"\(\d+\)$", "", m["t"])) for m in R["marks"]}
        for p in plan:
            e = p["e"]
            if r not in e.get("home", "").split() or e["kind"] not in ("event", "crossover") and not e.get("mark"): continue
            c = [i for i in p["core"] if i in pos]
            if c and (norm(e["title"]) not in have or e.get("mark") == "siempre") and not any(m["i"] == pos[c[0]] for m in R["marks"]):
                R["marks"].append({"i": pos[c[0]], "t": f"{e['title']} ({e['year']})", "k": "e"})
        runs = []
        for k, i in enumerate(old):
            if not runs or pos[i] - runs[-1][1] != k - runs[-1][0]: runs.append([k, pos[i]])
        mv = hist["moves"].setdefault(r, {"rev": 0, "steps": []}); mv["steps"].append(runs); mv["rev"] = R["rev"] = len(mv["steps"])
        R["source"] = ("Comic Book Reading Orders (CBRO) y League of Comic Geeks" if r in DC else
                       "Comic Book Reading Orders (CBRO), Complete Marvel Reading Order (CMRO) y League of Comic Geeks") + ", vía CBL-ReadingLists"
    else: assert seq == old
    R["marks"].sort(key=lambda m: m["i"]); R["items"] = items; R["series"] = [list(s) for s in S]
    json.dump(R, open(os.path.join(OUT, f"ruta-{r}.json"), "w"), separators=(",", ":"), ensure_ascii=False)
    print(f"{r}: {len(old)} → {len(seq)} (+{added}) · esenciales {sum(k > 0 for k in kind.values())} · números para atrás {back(old)} → {back(seq)} · tramos movidos {len(hist['moves'].get(r, {}).get('steps', [[]])[-1])}")

# MARK: historias.json
inroute = {x[0] for r in ROUTES for x in routes[r]["items"]}
def rng(ids):
    ks = [INFO[i][2] for i in ids]; out = []
    for k in ks:
        if out and k.isdigit() and out[-1][1].isdigit() and int(k) == int(out[-1][1]) + 1: out[-1][1] = k
        else: out.append([k, k])
    return ", ".join("#" + a if a == b else f"#{a}–{b}" for a, b in out)
def label(i): return f"{INFO[i][0]} #{INFO[i][2]}"
def when(p, k):
    c, t = p["core"], p["e"]["title"]
    if not c: return f"Durante {t}"
    if len(c) == 1: return ("Antes de " if k == 0 else "Después de ") + label(c[0])
    if k == 0: return "Antes de " + label(c[0])
    if k >= len(c): return "Después de " + label(c[-1])
    a, b = c[k - 1], c[k]
    return f"Entre {label(a)} y #{INFO[b][2]}" if key(a) == key(b) else f"Entre {label(a)} y {label(b)}"
DEF = {"core": "Es la historia en sí.", "essential": "Pasa algo que hace falta para seguir la historia.", "prelude": "Prepara lo que viene.",
       "epilogue": "Muestra cómo quedan las cosas.", "complementary": "El evento visto desde esta serie. Suma, pero no hace falta.",
       "redskies": "Apenas toca el evento: se puede saltear."}
def say(p, role, g):
    """La frase cuando no hay una escrita a mano: según el papel, la serie y el tipo de historia."""
    e, s = p["e"], INFO[g[0]][0]; own = norm(e["title"]) in norm(s) or norm(e["lists"][0] if e.get("lists") else "·") in norm(s)
    if e["kind"] == "crossover" and role == "core": return "Una parte de la historia."
    if role == "essential": return f"Lo que pasa en {s} durante esta etapa." if e["kind"] == "banner" else f"Lo que pasa en {s} durante la historia. Hace falta para seguir esa serie."
    if role == "complementary":
        if e["kind"] == "banner": return f"Cómo vive {s} esta etapa. Suma, pero no hace falta."
        if own: return "Una historia aparte dentro del evento. Suma, pero no hace falta."
        return f"La historia vista desde {s}. Suma, pero no hace falta."
    return DEF[role]
review = []
for p in plan:
    e = p["e"]; G = []; n = len(p["core"]); why = {}
    for t, w in e.get("why", {}).items():
        for i in spec(t): why[i] = w
    ids = [i for i in p["roles"] if i in inroute]
    rk = {i: k for k, i in enumerate(p["core"])}
    def so(i): return (rk[i] + 1 if i in rk else p["slots"].get(i, 0), i not in rk)
    buckets = {}
    for i in ids: buckets.setdefault((so(i), p["roles"][i], key(i), why.get(i)), []).append(i)
    for (s, role, k, w), g in sorted(buckets.items(), key=lambda z: (z[0][0], min(p["ch"].get(i, 9e9) for i in z[1]))):
        if role != "core": g.sort(key=lambda i: num(INFO[i][2]))
        x = {"r": role, "ids": g, "w": w or WHY.get(INFO[g[0]][0]) or e.get("whys", {}).get(role) or say(p, role, g)}
        if role == "core":
            at = rk[g[0]]
            x["a"] = f"Parte {at + 1} de {n}" if e["kind"] == "crossover" else ("Abre la historia" if at == 0 else "Después de " + label(p["core"][at - 1]))
        else: x["a"] = when(p, s[0])
        if p["lists"]:
            f = [sum(any(y[3] == i for y in l) for l in p["lists"].values()) for i in g]; x["f"] = [min(f), max(f)]
        sp = [p["split"][i] for i in g if i in p["split"]]
        if sp and role in ("essential", "complementary") and max(b - a for a, b in sp) >= max(2, n / 3):
            a, b = min(a for a, _ in sp), max(b for _, b in sp)
            if a > 0 and b < n: x["n"] = f"Las listas no coinciden en el lugar: va en algún punto entre {label(p['core'][a - 1])} y {label(p['core'][b])}. Seguimos a la mayoría."
        G.append(x)
    out = G
    st = {"id": e["id"], "title": e["title"], "kind": e["kind"], "year": e["year"], "about": e["about"], "lists": list(p["lists"]), "groups": out}
    hist["stories"].append(st)
    miss = [label(i) for i in p["roles"] if i not in inroute]
    review.append(f"\n## {e['title']} ({e['year']}) {({n: len(l) for n, l in p['lists'].items()})} no está en ninguna ruta: {len(miss)}")
    for x in out: review.append(f"  {x['r'][:9]:10}{INFO[x['ids'][0]][0]} {rng(x['ids'])} | {x['a']} | {x.get('f', '')} | {x['w']}" + (f" | {x['n']}" if "n" in x else ""))
allids = [i for s in hist["stories"] for g in s["groups"] for i in g["ids"]]
assert len(allids) == len(set(allids)), [label(i) for i, c in Counter(allids).items() if c > 1][:20]
hist["stories"].sort(key=lambda s: int(s["year"][:4]))   # estable: las del mismo año quedan como en la configuración
# Dónde va la medalla de cada historia en el camino: detrás del número donde termina (solo en las rutas que
# tienen todo lo principal). Los cruces que siguen pegados al final también quedan antes de la medalla.
hist["medals"] = {}
for r in routes:
    seq = [x[0] for x in json.load(open(os.path.join(OUT, f"ruta-{r}.json")))["items"]]; pos = {i: k for k, i in enumerate(seq)}
    out = []
    for s in hist["stories"]:
        main = [i for g in s["groups"] if g["r"] in ("core", "essential", "epilogue") for i in g["ids"]]
        if not main or any(i not in pos for i in main): continue
        end = max(pos[i] for i in main)
        for k in sorted(pos[i] for g in s["groups"] for i in g["ids"] if i in pos):
            if end < k <= end + 4: end = k
        out.append([seq[end], s["id"]])
    hist["medals"][r] = sorted(out, key=lambda x: pos[x[0]])
one = lambda x: json.dumps(x, separators=(",", ":"), ensure_ascii=False)
with open(os.path.join(OUT, "historias.json"), "w") as f:   # una historia por renglón
    f.write('{"stories":[\n' + ",\n".join(map(one, hist["stories"])) + '\n],\n"medals":' + one(hist["medals"]) + ',\n"moves":' + one(hist["moves"]) + "}\n")
print("\n".join(warn + sorted(MISSING))); print(len(hist["stories"]), "historias,", len(allids), "números con papel"); print("\n".join(review))
