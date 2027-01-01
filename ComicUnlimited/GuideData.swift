import SwiftUI
import Observation

// Datos de las rutas de lectura de la guía (StartGuide.swift).
// El orden sale de las listas de Comic Book Reading Orders (CBRO) de la colección pública CBL-ReadingLists,
// guardadas dentro de la app en Guides/ruta-*.json (se generan con tools/rutas/armar_rutas.py).
// Cada número trae su código de Comic Vine, así que lo leído se cuenta exacto.
// Tipos de número: 1 = de una serie principal de la ruta, 2 = núcleo de un evento (los dos son "esenciales"),
// 0 = otra serie o cruce ("extra"). Qué papel cumple cada número en su historia: RouteStories.swift.

struct RouteSeries: Decodable {
    let name: String
    let volume: Int
    init(from decoder: Decoder) throws {
        var c = try decoder.unkeyedContainer()
        name = try c.decode(String.self)
        volume = try c.decode(Int.self)
    }
    var label: String { volume > 0 ? "\(name) (\(volume))" : name }
    init(name: String, volume: Int) {
        self.name = name
        self.volume = volume
    }
}

struct RouteItem: Decodable {
    let cvID: Int
    let series: Int
    let number: String
    let kind: Int
    /// La sumaste vos a la ruta (RouteGaps.swift).
    var isAdded = false
    /// La ruta no la traía (si es falso y `isAdded`, estaba, pero tu camino no la mostraba).
    var isInserted = false
    init(from decoder: Decoder) throws {
        var c = try decoder.unkeyedContainer()
        cvID = try c.decode(Int.self)
        series = try c.decode(Int.self)
        number = try c.decode(String.self)
        kind = try c.decode(Int.self)
    }
    var isExtra: Bool { kind == 0 }
    var isEvent: Bool { kind == 2 }
    init(cvID: Int, series: Int, number: String, kind: Int, isAdded: Bool = false, isInserted: Bool = false) {
        self.cvID = cvID
        self.series = series
        self.number = number
        self.kind = kind
        self.isAdded = isAdded
        self.isInserted = isInserted
    }
}

struct RouteEra: Decodable {
    /// Nombre, años y desde qué posición empieza.
    let t: String
    let y: String
    let i: Int
}

struct RouteMark: Decodable {
    let i: Int
    let t: String
    /// "s" = buen lugar para empezar (un #1 de una serie principal), "e" = evento.
    let k: String
    var isStart: Bool { k == "s" }
}

struct RouteData: Decodable {
    let id: String
    let title: String
    let source: String
    let series: [RouteSeries]
    let items: [RouteItem]
    let stages: [RouteEra]
    let marks: [RouteMark]
    /// Cambia cada vez que sumás o sacás números (`RouteAdditions`).
    var version = 0

    enum CodingKeys: String, CodingKey { case id, title, source, series, items, stages, marks }
}

/// Cómo se ve cada ruta (ícono y color) y en qué orden aparecen.
struct RouteInfo: Identifiable {
    let id: String
    let subtitle: String
    let icon: String
    let color: Color

    static let all: [RouteInfo] = [
        RouteInfo(id: "avengers", subtitle: "Marvel · los Vengadores", icon: "shield.lefthalf.filled", color: Color(hex: 0x2F6FDB)),
        RouteInfo(id: "xmen", subtitle: "Marvel · los mutantes", icon: "xmark.shield.fill", color: Color(hex: 0xE0A100)),
        RouteInfo(id: "spiderman", subtitle: "Marvel · el Hombre Araña", icon: "circle.hexagongrid.fill", color: Color(hex: 0xD62828)),
        RouteInfo(id: "batman", subtitle: "DC · el Caballero Oscuro", icon: "moon.stars.fill", color: Color(hex: 0x4B5160)),
        RouteInfo(id: "justiceleague", subtitle: "DC · la Liga de la Justicia", icon: "bolt.shield.fill", color: Color(hex: 0x0A8F5A)),
        // Va al final para no cambiar el número de las rutas que ya estaban (lo usa "Seguir leyendo").
        RouteInfo(id: "marvel", subtitle: "Marvel · todo el universo en un solo orden", icon: "square.stack.3d.up.fill", color: Color(hex: 0x8E24AA)),
    ]
}

/// Los caminos de cada ruta: tres ya armados y uno a tu gusto.
enum RoutePath: String, CaseIterable, Identifiable {
    case essential, withExtras, everything, custom
    /// Los tres que ya vienen armados.
    static let ready: [RoutePath] = [.essential, .withExtras, .everything]
    var id: String { rawValue }
    var label: String {
        switch self {
        case .essential: return "La historia"
        case .withExtras: return "Completa"
        case .everything: return "Todo"
        case .custom: return "Personalizado"
        }
    }
    var explanation: String {
        switch self {
        case .essential: return "Lo que hace falta para seguir la historia: las series principales, el centro de cada evento y los cierres."
        case .withExtras: return "Suma lo que la completa (Prelude y tie-ins) y saltea los Red skies. En lo que todavía no está clasificado, los demás cruces aparecen como extras opcionales."
        case .everything: return "Todos los números, también los Red skies, cada uno en su lugar (los extras valen el doble)."
        case .custom: return "Elegís vos qué aparece."
        }
    }
}

/// Lo que se prende o se apaga en el camino Personalizado.
enum RoutePart: String, CaseIterable, Identifiable {
    case main, prelude, core, essential, complementary, redskies, epilogue, others
    var id: String { rawValue }

    /// Con lo que arranca: lo mismo que Completa, sin los extras sin clasificar.
    static let initial: Set<RoutePart> = [.main, .prelude, .core, .essential, .complementary, .epilogue]

    /// Su papel en las historias (nil = lo que está fuera de ellas).
    var role: StoryRole? { StoryRole(rawValue: rawValue) }

    var label: String {
        switch self {
        case .main: return "Series principales"
        case .others: return "Otros extras"
        default: return role?.label ?? ""
        }
    }

    var meaning: String {
        switch self {
        case .main: return "Los números de las series de la ruta que van entre una historia y otra."
        case .others: return "Cruces y series secundarias que todavía no están clasificados."
        default: return role?.meaning ?? ""
        }
    }

    /// Qué parte es un número.
    static func of(_ item: RouteItem) -> RoutePart {
        if let role = RouteStories.place(item.cvID)?.role { return RoutePart(rawValue: role.rawValue) ?? .main }
        return item.isExtra ? .others : .main
    }
}

/// Un tramo de números seguidos de la misma serie (una "parada" del camino).
struct RouteBlock: Identifiable {
    let id: Int            // posición del primer número en la ruta
    let series: RouteSeries
    let indices: [Int]     // posiciones de sus números en la ruta
    let isExtra: Bool
    let isEvent: Bool
    /// Lo sumaste vos.
    let isAdded: Bool
    let first: String
    let last: String
    /// Su papel en la historia, si ese tramo ya está clasificado.
    let place: StoryPlace?

    var numbersText: String { first == last ? "#\(first)" : "#\(first)–\(last)" }
    var count: Int { indices.count }
}

enum GuideRoutesStore {
    private static var cache: [String: RouteData] = [:]

    private static var merged: [String: (stamp: Date, data: RouteData)] = [:]

    private static var added: [String: (stamp: String, data: RouteAdditions.Merged)] = [:]

    /// La ruta con lo de Metron y lo que sumaste vos, cada número en su lugar.
    static func route(_ id: String) -> RouteData? { withAdditions(id)?.route ?? plainRoute(id) }

    /// Lo mismo, con las posiciones de antes y después de sumar (nil si no sumaste nada).
    static func withAdditions(_ id: String) -> RouteAdditions.Merged? {
        guard let mine = RouteAdditions.shared.saved[id], !mine.isEmpty, let plain = plainRoute(id) else { return nil }
        let version = RouteAdditions.shared.version + 1
        let stamp = "\(version)|\(plain.items.count)|\(plain.items.last?.cvID ?? 0)"
        if let found = added[id], found.stamp == stamp { return found.data }
        let data = RouteAdditions.merge(plain, mine, version: version)
        added[id] = (stamp, data)
        return data
    }

    /// La ruta con lo que sigue después de CBRO según Metron (si ya se buscó; `RouteContinuation`).
    static func plainRoute(_ id: String) -> RouteData? {
        guard let base = baseRoute(id) else { return nil }
        guard let extra = RouteContinuation.shared.saved[id], !extra.items.isEmpty else { return base }
        if let found = merged[id], found.stamp == extra.checked { return found.data }
        let data = RouteContinuation.merge(base, extra)
        merged[id] = (extra.checked, data)
        return data
    }

    /// La ruta de CBRO tal como viene dentro de la app.
    static func baseRoute(_ id: String) -> RouteData? {
        if let found = cache[id] { return found }
        guard let url = Bundle.main.url(forResource: "ruta-\(id)", withExtension: "json"),
              let data = try? Data(contentsOf: url),
              let route = try? JSONDecoder().decode(RouteData.self, from: data) else { return nil }
        cache[id] = route
        return route
    }

    private static var positionCache: [String: (count: Int, version: Int, map: [Int: Int])] = [:]

    /// En qué posición de la ruta está cada número (por código de Comic Vine).
    static func positions(_ route: RouteData) -> [Int: Int] {
        if let found = positionCache[route.id], found.count == route.items.count, found.version == route.version { return found.map }
        let map = Dictionary(route.items.enumerated().map { ($0.element.cvID, $0.offset) }, uniquingKeysWith: { a, _ in a })
        positionCache[route.id] = (route.items.count, route.version, map)
        return map
    }

    /// Los tramos del camino elegido, desde `start`. `parts`: lo prendido en Personalizado (`GuideProgress.parts`).
    static func blocks(_ route: RouteData, path: RoutePath, parts: Set<RoutePart>, from start: Int = 0) -> [RouteBlock] {
        var result: [RouteBlock] = []
        var current: (series: Int, extra: Bool, event: Bool, added: Bool, place: StoryPlace?, indices: [Int])?
        func close() {
            guard let c = current, let firstIndex = c.indices.first, let lastIndex = c.indices.last else { return }
            result.append(RouteBlock(id: firstIndex, series: route.series[c.series], indices: c.indices,
                                     isExtra: c.extra, isEvent: c.event, isAdded: c.added,
                                     first: route.items[firstIndex].number, last: route.items[lastIndex].number, place: c.place))
        }
        // Una parada no cruza de una era a otra (en Esencial, sin los extras del medio, la misma serie
        // quedaba pegada a la de la era anterior y sus números aparecían antes del cartel de la era).
        let eraStarts = Set(route.stages.map(\.i))
        for index in max(start, 0)..<route.items.count {
            let item = route.items[index]
            if eraStarts.contains(index) {
                close()
                current = nil
            }
            // Lo que sumaste vos se ve en cualquier camino.
            if !item.isAdded && path == .essential && item.isExtra { continue }
            if !item.isAdded && path == .custom && !parts.contains(RoutePart.of(item)) { continue }
            let place = RouteStories.place(item.cvID)
            // "Completa" saltea lo que casi no se conecta con la historia.
            if !item.isAdded && path == .withExtras && item.isExtra && place?.role == .redskies { continue }
            let extra = item.isExtra
            if let c = current, c.series == item.series, c.extra == extra, c.added == item.isAdded, c.place?.key == place?.key {
                current?.indices.append(index)
            } else {
                close()
                current = (item.series, extra, item.isEvent, item.isAdded, place, [index])
            }
        }
        close()
        return result
    }

    /// Si el camino pasa por este número al seguir la ruta ("Seguí por acá" y "Siguiente número").
    /// En "Completa", los extras sin clasificar son opcionales: se ven, pero no frenan.
    /// En Personalizado, todo lo que prendiste es parte del camino. Lo que sumaste vos, siempre.
    static func follows(_ item: RouteItem, path: RoutePath, parts: Set<RoutePart>) -> Bool {
        if item.isAdded { return true }
        if path == .custom { return parts.contains(RoutePart.of(item)) }
        if !item.isExtra || path == .everything { return true }
        guard path == .withExtras, let place = RouteStories.place(item.cvID) else { return false }
        return place.role != .redskies
    }

    /// La era de una posición.
    static func era(_ route: RouteData, at index: Int) -> RouteEra? {
        route.stages.last { $0.i <= index }
    }
}

// MARK: - Progreso, puntos y punto de partida

@MainActor
@Observable
final class GuideProgress {
    static let shared = GuideProgress()

    static let pointsPerIssue = 10
    static let pointsPerExtra = 20
    static let pointsPerEra = 50
    static let pointsPerRoute = 300
    /// Lo que suma la medalla de una historia según su nivel (sin medalla, La historia, Completa, Todo).
    static let pointsPerStory = [0, 30, 60, 100]

    static let levels: [(points: Int, name: String)] = [
        (0, "Lector curioso"),
        (100, "Aprendiz de comiquería"),
        (300, "Lector de grapas"),
        (600, "Coleccionista"),
        (1000, "Experto en continuidad"),
        (1600, "Maestro de los crossovers"),
        (2500, "Guardián del multiverso"),
        (4000, "Leyenda de los cómics"),
    ]

    private struct Saved: Codable {
        /// Números marcados a mano como leídos (código de Comic Vine).
        var marked: Set<Int> = []
        /// Números desmarcados a mano aunque su archivo esté terminado (0.58; opcional para leer lo guardado antes).
        var unmarked: Set<Int>?
        /// Punto de partida de cada ruta (posición en la ruta, sin contar lo que sumaste).
        var starts: [String: Int] = [:]
        /// El número exacto donde empezás (código de Comic Vine): puede ser uno que sumaste.
        var startIssues: [String: Int]?
        /// Con qué revisión de la ruta se guardó ese punto de partida (si se suman números, las posiciones cambian).
        var revisions: [String: Int]?
        /// Camino y forma de ver elegidos en cada ruta.
        var paths: [String: String] = [:]
        var formats: [String: String] = [:]
        /// Lo prendido en el camino Personalizado de cada ruta (0.65).
        var customs: [String: [String]]?
    }

    private var saved = Saved()
    private static let file: URL = {
        let base = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
        try? FileManager.default.createDirectory(at: base, withIntermediateDirectories: true)
        return base.appendingPathComponent("guia-progreso.json")
    }()

    private init() {
        if let data = try? Data(contentsOf: Self.file),
           let loaded = try? JSONDecoder().decode(Saved.self, from: data) {
            saved = loaded
        }
        moveStarts()
    }

    /// Si a una ruta se le sumaron números, tu punto de partida pasa a la posición nueva del mismo número.
    private func moveStarts() {
        var revisions = saved.revisions ?? [:]
        var moved = false
        for (id, revision) in RouteStories.revisions where (revisions[id] ?? 0) < revision {
            if let start = saved.starts[id], start > 0 {
                saved.starts[id] = RouteStories.newPosition(start, in: id, from: revisions[id] ?? 0)
                moved = true
            }
            revisions[id] = revision
        }
        saved.revisions = revisions
        if moved { save() }
    }

    private func save() {
        if let data = try? JSONEncoder().encode(saved) { try? data.write(to: Self.file, options: .atomic) }
        AccountProgress.shared.changed()
    }

    /// Para guardar en tu cuenta (AccountProgress.swift): ítem → datos, con los mismos nombres que en Android.
    func export() -> [String: PJ] {
        var out: [String: PJ] = [:]
        func ids(_ set: Set<Int>) -> PJ { .list(set.sorted().map { .int($0) }) }
        if !saved.marked.isEmpty { out["marked"] = ids(saved.marked) }
        if let unmarked = saved.unmarked, !unmarked.isEmpty { out["unmarked"] = ids(unmarked) }
        let routes = Set(saved.starts.filter { $0.value > 0 }.keys).union((saved.startIssues ?? [:]).keys)
            .union(saved.paths.keys).union(saved.formats.keys).union((saved.customs ?? [:]).keys)
        for id in routes {
            let start = (saved.starts[id] ?? 0) > 0 ? saved.starts[id] : nil
            out["route:\(id)"] = .object([
                "s": start.map { .int($0) }, "i": (saved.startIssues?[id]).map { .int($0) },
                "r": start.map { _ in .int(saved.revisions?[id] ?? 0) }, "p": saved.paths[id].map { .str($0) },
                "f": saved.formats[id].map { .str($0) }, "c": (saved.customs?[id]).map { .list($0.sorted().map { .str($0) }) }])
        }
        return out
    }

    /// Lo que llegó de tu cuenta (otro teléfono). nil = borrado allá.
    func restore(_ items: [String: PJ?]) {
        for (name, value) in items {
            switch name {
            case "marked": saved.marked = Set((value?.list ?? []).compactMap(\.int))
            case "unmarked":
                let ids = Set((value?.list ?? []).compactMap(\.int))
                saved.unmarked = ids.isEmpty ? nil : ids
            default:
                guard name.hasPrefix("route:") else { continue }
                let id = String(name.dropFirst(6)), issue = value?["i"]?.int
                saved.starts[id] = value?["s"]?.int
                saved.startIssues = saved.startIssues ?? [:]
                saved.startIssues?[id] = issue
                saved.revisions = saved.revisions ?? [:]
                saved.revisions?[id] = value?["r"]?.int ?? RouteStories.revisions[id] ?? 0
                saved.paths[id] = value?["p"]?.str
                saved.formats[id] = value?["f"]?.str
                let parts = (value?["c"]?.list ?? []).compactMap(\.str)
                saved.customs = saved.customs ?? [:]
                saved.customs?[id] = parts.isEmpty ? nil : parts
                moveStarts()
                // Si el otro teléfono tiene otra versión de la ruta, vale el número exacto donde empezás.
                if let issue, let position = GuideRoutesStore.plainRoute(id)?.items.firstIndex(where: { $0.cvID == issue }), position > 0 {
                    saved.starts[id] = position
                }
            }
        }
        save()
    }

    // MARK: Preferencias de cada ruta

    func start(_ routeID: String) -> Int {
        let base = saved.starts[routeID] ?? 0
        guard let merged = GuideRoutesStore.withAdditions(routeID) else { return base }
        if let issue = saved.startIssues?[routeID], let position = GuideRoutesStore.positions(merged.route)[issue] { return position }
        return base > 0 && base < merged.toMerged.count ? merged.toMerged[base] : base
    }

    func setStart(_ index: Int, for routeID: String) {
        let merged = GuideRoutesStore.withAdditions(routeID)
        saved.starts[routeID] = merged.flatMap { $0.toBase.indices.contains(index) ? $0.toBase[index] : nil } ?? index
        var issues = saved.startIssues ?? [:]
        let items = GuideRoutesStore.route(routeID)?.items ?? []
        issues[routeID] = index > 0 && index < items.count ? items[index].cvID : nil
        saved.startIssues = issues
        save()
    }

    /// Sumaste números antes de estos: si tu ruta empezaba justo en uno, ahora empieza en lo que sumaste.
    func added(before ids: Set<Int>, in routeID: String) {
        guard let issue = saved.startIssues?[routeID], ids.contains(issue) else { return }
        saved.startIssues?[routeID] = nil
        save()
    }

    func path(_ routeID: String) -> RoutePath { saved.paths[routeID].flatMap { RoutePath(rawValue: $0) } ?? .essential }
    func setPath(_ path: RoutePath, for routeID: String) { saved.paths[routeID] = path.rawValue; save() }

    /// Lo que aparece en el camino Personalizado de esta ruta.
    func parts(_ routeID: String) -> Set<RoutePart> {
        guard let saved = saved.customs?[routeID] else { return RoutePart.initial }
        return Set(saved.compactMap { RoutePart(rawValue: $0) })
    }
    func setPart(_ part: RoutePart, on: Bool, for routeID: String) {
        var parts = self.parts(routeID)
        if on { parts.insert(part) } else { parts.remove(part) }
        guard !parts.isEmpty else { return }
        var customs = saved.customs ?? [:]
        customs[routeID] = parts.map(\.rawValue).sorted()
        saved.customs = customs
        save()
    }

    func showsWay(_ routeID: String) -> Bool { saved.formats[routeID] != "bloques" }
    func setShowsWay(_ way: Bool, for routeID: String) { saved.formats[routeID] = way ? "camino" : "bloques"; save() }

    // MARK: Leídos

    /// Lo que leíste (se marca solo): tus archivos terminados (y los números de tus TPB terminados), los números
    /// que pusiste como Leído en su ficha, lo leído en Marvel Comics y lo marcado a mano en versiones viejas,
    /// menos lo que desmarcaste en Perfil → ⚙︎ → Leídos en las rutas.
    func readSet() -> Set<Int> {
        var set = saved.marked
        for comic in LocalLibrary.shared.items where comic.isFinished {
            if let cv = comic.cvIssueID { set.insert(cv) }
            for issue in comic.contents ?? [] { set.insert(issue.cvID) }
        }
        for entry in RealLibrary.shared.entries.values where entry.isIssue && entry.status == .read && entry.id > 0 {
            set.insert(entry.id)
        }
        // Lo terminado en otro teléfono cuyo archivo todavía no está en este (AccountProgress.swift).
        set.formUnion(AccountProgress.shared.finishedElsewhere)
        return set.subtracting(saved.unmarked ?? [])
    }

    /// Los que desmarcaste (no cuentan en las rutas aunque los hayas terminado).
    var unmarkedIDs: Set<Int> { saved.unmarked ?? [] }

    /// Desmarcar un número ya leído (solo para las rutas: en tu Biblioteca y en Perfil sigue como Leído).
    func unmark(_ cvID: Int) {
        saved.marked.remove(cvID)
        var unmarked = saved.unmarked ?? []
        unmarked.insert(cvID)
        saved.unmarked = unmarked
        save()
    }

    /// Deshacer "Desmarcar".
    func remark(_ cvID: Int) {
        saved.unmarked?.remove(cvID)
        if saved.unmarked?.isEmpty == true { saved.unmarked = nil }
        // Si se había marcado a mano o en Marvel Comics, vuelve a contar así.
        saved.marked.insert(cvID)
        save()
    }

    /// Marcados fuera de tus archivos y tus listas (versiones viejas o Marvel Comics), sin los desmarcados.
    var markedIDs: Set<Int> { saved.marked.subtracting(saved.unmarked ?? []) }

    /// Lo sacaste de "Leído" en su ficha: tampoco cuenta más en las rutas.
    func forget(_ cvID: Int) {
        guard saved.marked.remove(cvID) != nil else { return }
        save()
    }

    func isMarked(_ cvID: Int) -> Bool { saved.marked.contains(cvID) }

    /// Lo leíste fuera de tus archivos (por ejemplo, en Marvel Comics): cuenta como leído en las rutas.
    func markRead(_ cvID: Int) {
        guard !saved.marked.contains(cvID) || saved.unmarked?.contains(cvID) == true else { return }
        saved.marked.insert(cvID)
        saved.unmarked?.remove(cvID)
        save()
    }

    /// Vas a leer de nuevo un archivo terminado: lo que ya contaba como leído sigue contando mientras tanto.
    func keepRead(_ ids: [Int]) {
        let keep = Set(ids).intersection(readSet()).subtracting(saved.marked)
        guard !keep.isEmpty else { return }
        saved.marked.formUnion(keep)
        save()
    }

    /// Terminaste otra vez estos números en el lector: vuelven a contar aunque los hubieras desmarcado.
    func finishedAgain(_ ids: [Int]) {
        guard var unmarked = saved.unmarked, !ids.isEmpty, !unmarked.isDisjoint(with: ids) else { return }
        unmarked.subtract(ids)
        saved.unmarked = unmarked
        save()
    }

    /// Marca (o desmarca, si ya estaban todos marcados) estos números. Desmarcar también vale para los que
    /// cuentan porque terminaste su archivo (el archivo sigue como Leído en tu Biblioteca).
    func toggle(_ ids: [Int]) {
        let read = readSet()
        var unmarked = saved.unmarked ?? []
        if ids.allSatisfy({ read.contains($0) }) {
            for id in ids {
                saved.marked.remove(id)
                unmarked.insert(id)
            }
        } else {
            for id in ids {
                saved.marked.insert(id)
                unmarked.remove(id)
            }
        }
        saved.unmarked = unmarked.isEmpty ? nil : unmarked
        save()
    }

    // MARK: Puntos

    struct Score {
        var points = 0
        var issues = 0
        var medals = 0
        var eras = 0
        var routesDone = 0
        /// Medallas de historias ganadas (de cualquier nivel) y cuántas hay en la ruta.
        var stories = 0
        var storyTotal = 0
        static func + (a: Score, b: Score) -> Score {
            Score(points: a.points + b.points, issues: a.issues + b.issues, medals: a.medals + b.medals,
                  eras: a.eras + b.eras, routesDone: a.routesDone + b.routesDone,
                  stories: a.stories + b.stories, storyTotal: a.storyTotal + b.storyTotal)
        }
    }

    /// Puntos de una ruta: 10 por número esencial leído, 20 por extra, +50 por era completa (lo esencial)
    /// +300 si leíste todo lo esencial y lo de cada medalla de historia (`pointsPerStory`).
    func score(_ route: RouteData, _ read: Set<Int>) -> Score {
        var score = Score()
        var eraTotal = Array(repeating: 0, count: route.stages.count)
        var eraRead = Array(repeating: 0, count: route.stages.count)
        var era = 0
        for (index, item) in route.items.enumerated() {
            while era + 1 < route.stages.count && route.stages[era + 1].i <= index { era += 1 }
            let done = read.contains(item.cvID)
            if done {
                score.issues += 1
                score.points += item.isExtra ? Self.pointsPerExtra : Self.pointsPerIssue
            }
            if !item.isExtra {
                eraTotal[era] += 1
                if done { eraRead[era] += 1 }
            }
        }
        let erasWithIssues = eraTotal.filter { $0 > 0 }.count
        score.eras = erasWithIssues
        score.medals = zip(eraTotal, eraRead).filter { $0.0 > 0 && $0.0 == $0.1 }.count
        score.points += score.medals * Self.pointsPerEra
        if erasWithIssues > 0 && score.medals == erasWithIssues {
            score.routesDone = 1
            score.points += Self.pointsPerRoute
        }
        for stop in RouteStories.medalStops(route.id) {
            let level = StoryProgress(stop.story, read).level
            score.storyTotal += 1
            if level > 0 { score.stories += 1 }
            score.points += Self.pointsPerStory[level]
        }
        return score
    }

    func total(_ read: Set<Int>) -> Score {
        RouteInfo.all.compactMap { GuideRoutesStore.route($0.id) }.map { score($0, read) }.reduce(Score(), +)
    }

    static func level(for points: Int) -> (index: Int, name: String, from: Int, next: Int?) {
        let index = levels.lastIndex { points >= $0.points } ?? 0
        let next = index + 1 < levels.count ? levels[index + 1].points : nil
        return (index, levels[index].name, levels[index].points, next)
    }

    /// El próximo tramo para leer en el camino elegido (desde tu punto de partida).
    func next(_ route: RouteData, path: RoutePath, read: Set<Int>) -> RouteBlock? {
        let parts = self.parts(route.id)
        let blocks = GuideRoutesStore.blocks(route, path: path, parts: parts, from: start(route.id))
        return blocks.first { block in
            guard let first = block.indices.first,
                  GuideRoutesStore.follows(route.items[first], path: path, parts: parts) else { return false }
            return block.indices.contains { !read.contains(route.items[$0].cvID) }
        }
    }

    /// Para el lector: cuántos puntos da este cómic y en qué rutas.
    func reward(for comic: LocalComic) -> (points: Int, routes: [String])? {
        reward(for: Set([comic.cvIssueID].compactMap { $0 } + (comic.contents ?? []).map(\.cvID)))
    }

    func reward(for ids: Set<Int>) -> (points: Int, routes: [String])? {
        guard !ids.isEmpty else { return nil }
        var points = 0
        var names: [String] = []
        for info in RouteInfo.all {
            guard let route = GuideRoutesStore.route(info.id) else { continue }
            let matches = route.items.filter { ids.contains($0.cvID) }
            guard !matches.isEmpty else { continue }
            names.append(route.title)
            points += matches.reduce(0) { $0 + ($1.isExtra ? Self.pointsPerExtra : Self.pointsPerIssue) }
        }
        return names.isEmpty ? nil : (points, names)
    }
}

// MARK: - Tapas (links de Comic Vine, de a 100 por consulta)

@MainActor
@Observable
final class GuideCovers {
    static let shared = GuideCovers()
    private(set) var links: [Int: String] = [:]
    private var pending: Set<Int> = []
    private var asked: Set<Int> = []
    private var scheduled = false

    private static let file: URL = {
        FileManager.default.urls(for: .cachesDirectory, in: .userDomainMask)[0].appendingPathComponent("guia-tapas.json")
    }()

    private init() {
        if let data = try? Data(contentsOf: Self.file),
           let saved = try? JSONDecoder().decode([Int: String].self, from: data) {
            links = saved
        }
    }

    /// Guarda links de tapas que ya vinieron en otra consulta.
    func keep(_ new: [Int: String]) {
        guard !new.isEmpty else { return }
        links.merge(new) { _, b in b }
        if let data = try? JSONEncoder().encode(links) { try? data.write(to: Self.file, options: .atomic) }
    }

    func url(_ cvID: Int) -> URL? { links[cvID].flatMap { URL(string: $0) } }

    /// Pide la tapa de este número (se juntan los pedidos y se hacen de a 100).
    func want(_ cvID: Int) {
        guard links[cvID] == nil, !asked.contains(cvID), !ComicVineKey.current.isEmpty else { return }
        pending.insert(cvID)
        guard !scheduled else { return }
        scheduled = true
        Task {
            try? await Task.sleep(for: .milliseconds(350))
            await flush()
        }
    }

    private func flush() async {
        scheduled = false
        let ids = Array(pending.prefix(100))
        pending.subtract(ids)
        asked.formUnion(ids)
        guard !ids.isEmpty else { return }
        if let found = try? await ComicVineKey.client.issues(ids: ids) {
            for issue in found {
                if let link = issue.image?.small?.absoluteString { links[issue.id] = link }
            }
            if let data = try? JSONEncoder().encode(links) { try? data.write(to: Self.file, options: .atomic) }
        }
        if !pending.isEmpty {
            scheduled = true
            try? await Task.sleep(for: .milliseconds(600))
            await flush()
        }
    }
}
