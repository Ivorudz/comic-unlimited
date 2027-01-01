import SwiftUI
import Observation

// Lo que una ruta se saltea.
// Cada ruta sigue a sus personajes y toma de otras series solo los números que se cruzan con su historia.
// Acá se ve qué números de esa serie van antes de cada parada ("Antes: #9–12"), se pueden leer
// y se pueden sumar a tu ruta, justo antes de la parada ("Lo sumaste vos"). Lo que sumás es solo tuyo.
// Los números salen de la ruta Todo Marvel (viene dentro de la app); si ahí la serie no está completa,
// se buscan en Comic Vine solo cuando tocás el botón, y quedan guardados.

// MARK: - Lo que sumaste

struct AddedIssue: Codable, Hashable {
    let cvID: Int
    let series: String
    let volume: Int
    let number: String
    /// Va justo antes de este número de la ruta (código de Comic Vine).
    let before: Int
}

@Observable
final class RouteAdditions {
    static let shared = RouteAdditions()

    /// Lo sumado a cada ruta (por su id).
    private(set) var saved: [String: [AddedIssue]] = [:]
    /// Cambia cada vez que sumás o sacás algo.
    private(set) var version = 0

    private static var file: URL {
        let folder = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
        try? FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        return folder.appendingPathComponent("rutas-sumados.json")
    }

    private init() {
        if let data = try? Data(contentsOf: Self.file),
           let loaded = try? JSONDecoder().decode([String: [AddedIssue]].self, from: data) { saved = loaded }
    }

    func add(_ issues: [AddedIssue], to routeID: String) {
        let known = Set((saved[routeID] ?? []).map(\.cvID))
        saved[routeID, default: []] += issues.filter { !known.contains($0.cvID) }
        changed()
    }

    func remove(_ ids: Set<Int>, from routeID: String) {
        saved[routeID]?.removeAll { ids.contains($0.cvID) }
        if saved[routeID]?.isEmpty == true { saved[routeID] = nil }
        changed()
    }

    /// Para guardar en tu cuenta (AccountProgress.swift).
    func export() -> [String: PJ] {
        Dictionary(uniqueKeysWithValues: saved.map { route, list in
            ("add:\(route)", PJ.list(list.map { .list([.int($0.cvID), .str($0.series), .int($0.volume), .str($0.number), .int($0.before)]) }))
        })
    }

    /// Lo que llegó de tu cuenta (otro teléfono). nil = borrado allá.
    func restore(_ items: [String: PJ?]) {
        for (name, value) in items {
            let rows = (value?.list ?? []).compactMap { r in
                r[0]?.int.map { AddedIssue(cvID: $0, series: r[1]?.str ?? "", volume: r[2]?.int ?? 0, number: r[3]?.str ?? "", before: r[4]?.int ?? 0) }
            }
            saved[String(name.dropFirst(4))] = rows.isEmpty ? nil : rows
        }
        changed()
    }

    private func changed() {
        version += 1
        // (Esta clase no está atada a la pantalla, pero sumar y sacar números pasa siempre ahí.)
        MainActor.assumeIsolated { AccountProgress.shared.changed() }
        if let data = try? JSONEncoder().encode(saved) { try? data.write(to: Self.file, options: .atomic) }
    }

    /// La ruta con lo sumado en su lugar.
    struct Merged {
        let route: RouteData
        /// Por cada posición de la ruta original, dónde quedó (contando lo sumado justo antes como parte de ella).
        let toMerged: [Int]
        /// Por cada posición de la ruta con lo sumado, a cuál de la original corresponde.
        let toBase: [Int]
    }

    static func merge(_ base: RouteData, _ added: [AddedIssue], version: Int) -> Merged {
        let known = Set(base.items.map(\.cvID))
        // Los que ya están en la ruta pero tu camino no muestra: quedan en su lugar, a la vista.
        let shown = Set(added.map(\.cvID)).intersection(known)
        var series = base.series
        var groups: [Int: [(series: Int, value: Double, item: RouteItem)]] = [:]
        for issue in added where !known.contains(issue.cvID) && known.contains(issue.before) {
            let index: Int
            if let found = series.firstIndex(where: { $0.name == issue.series && $0.volume == issue.volume }) {
                index = found
            } else {
                series.append(RouteSeries(name: issue.series, volume: issue.volume))
                index = series.count - 1
            }
            groups[issue.before, default: []].append((index, RouteGaps.value(issue.number) ?? 0,
                RouteItem(cvID: issue.cvID, series: index, number: issue.number, kind: 0, isAdded: true, isInserted: true)))
        }
        var items: [RouteItem] = []
        items.reserveCapacity(base.items.count + added.count)
        var toMerged: [Int] = [], toBase: [Int] = [], own: [Int] = []
        for (index, item) in base.items.enumerated() {
            toMerged.append(items.count)
            for group in (groups[item.cvID] ?? []).sorted(by: { ($0.series, $0.value) < ($1.series, $1.value) }) {
                items.append(group.item)
                toBase.append(index)
            }
            own.append(items.count)
            toBase.append(index)
            items.append(shown.contains(item.cvID)
                ? RouteItem(cvID: item.cvID, series: item.series, number: item.number, kind: item.kind, isAdded: true) : item)
        }
        let route = RouteData(id: base.id, title: base.title, source: base.source, series: series, items: items,
                              stages: base.stages.map { RouteEra(t: $0.t, y: $0.y, i: toMerged.indices.contains($0.i) ? toMerged[$0.i] : $0.i) },
                              marks: base.marks.map { RouteMark(i: own.indices.contains($0.i) ? own[$0.i] : $0.i, t: $0.t, k: $0.k) },
                              version: version)
        return Merged(route: route, toMerged: toMerged, toBase: toBase)
    }
}

// MARK: - Los números de cada serie

struct SeriesIssue: Hashable {
    let cvID: Int
    let number: String
    let value: Double
}

@MainActor
@Observable
final class SeriesNumbers {
    static let shared = SeriesNumbers()

    struct Found: Codable {
        let volumeID: Int
        let ids: [Int]
        let numbers: [String]
    }

    /// Series buscadas en Comic Vine, por "Nombre (año)".
    private(set) var found: [String: Found] = [:]
    @ObservationIgnored private var lists: [String: [SeriesIssue]] = [:]
    /// Más de 1.000 números no se piden (serían muchas consultas).
    private static let maxPages = 10

    private static let file = FileManager.default.urls(for: .cachesDirectory, in: .userDomainMask)[0]
        .appendingPathComponent("rutas-series.json")

    private init() {
        if let data = try? Data(contentsOf: Self.file),
           let loaded = try? JSONDecoder().decode([String: Found].self, from: data) { found = loaded }
    }

    /// Las series de Todo Marvel, que viene dentro de la app.
    @ObservationIgnored private lazy var master: [String: [SeriesIssue]] = {
        guard let route = GuideRoutesStore.baseRoute("marvel") else { return [:] }
        var map: [String: [SeriesIssue]] = [:]
        for item in route.items {
            guard let value = RouteGaps.value(item.number) else { continue }
            map[route.series[item.series].label, default: []].append(SeriesIssue(cvID: item.cvID, number: item.number, value: value))
        }
        return map.mapValues { $0.sorted { $0.value < $1.value } }
    }()

    /// Lo que se sabe de una serie, y si está completa.
    func issues(_ series: RouteSeries) -> (list: [SeriesIssue], complete: Bool) {
        guard let data = found[series.label] else { return (master[series.label] ?? [], false) }
        if let list = lists[series.label] { return (list, true) }
        let list = zip(data.ids, data.numbers)
            .compactMap { id, number in RouteGaps.value(number).map { SeriesIssue(cvID: id, number: number, value: $0) } }
            .sorted { $0.value < $1.value }
        lists[series.label] = list
        return (list, true)
    }

    /// Pide a Comic Vine todos los números de la serie de este número.
    func search(_ series: RouteSeries, issue cvID: Int) async throws {
        let client = ComicVineKey.client
        guard let volume = try await client.issues(ids: [cvID]).first?.volume?.id else { throw URLError(.resourceUnavailable) }
        var all: [CVIssueSummary] = []
        for _ in 0..<Self.maxPages {
            let page = try await client.issues(ofSeries: volume, offset: all.count, ascending: true)
            all += page.items
            if page.items.isEmpty || all.count >= page.total { break }
        }
        GuideCovers.shared.keep(all.reduce(into: [:]) { $0[$1.id] = $1.image?.small?.absoluteString })
        lists[series.label] = nil
        found[series.label] = Found(volumeID: volume, ids: all.map(\.id), numbers: all.map { $0.issueNumber ?? "" })
        if let data = try? JSONEncoder().encode(found) { try? data.write(to: Self.file, options: .atomic) }
    }
}

// MARK: - Los huecos

/// Lo que va antes de una parada y tu camino no muestra.
struct RouteGap {
    /// Desde el número anterior que sí aparece en tu camino.
    let near: [SeriesIssue]
    /// Todos los anteriores de la serie, desde el primero.
    let all: [SeriesIssue]
    /// Puede haber números que la app no conoce: entre medio, o desde el principio.
    let nearUnsure: Bool
    let allUnsure: Bool
    /// El último es justo el anterior al de la parada.
    let touches: Bool

    /// Hasta cuántos se avisan en el camino y se muestran en la parada.
    static let limit = 12

    /// El aviso del camino: "Antes: #9–12" (solo si son pocos, van pegados a la parada y no los leíste).
    func notice(_ read: Set<Int>) -> String? {
        let pending = near.filter { !read.contains($0.cvID) }
        guard touches, !pending.isEmpty, near.count <= Self.limit else { return nil }
        return "Antes: \(RouteGaps.text(pending))"
    }
}

@MainActor
enum RouteGaps {
    /// El número para ordenar ("½" o "Annual" no cuentan).
    nonisolated static func value(_ number: String) -> Double? {
        guard let value = Double(number), value >= 0, value.isFinite else { return nil }
        return value
    }

    /// "#9–12", "#1–7 y #9–12" o "15 números".
    nonisolated static func text(_ issues: [SeriesIssue]) -> String {
        var runs: [(first: SeriesIssue, last: SeriesIssue)] = []
        for issue in issues {
            if let last = runs.last, issue.value - last.last.value <= 1 { runs[runs.count - 1].last = issue }
            else { runs.append((issue, issue)) }
        }
        guard runs.count <= 2 else { return "\(issues.count) números" }
        return runs.map { $0.first == $0.last ? "#\($0.first.number)" : "#\($0.first.number)–\($0.last.number)" }.joined(separator: " y ")
    }

    private static var cache: (key: String, gaps: [Int: RouteGap]) = ("", [:])

    /// Los huecos del camino elegido, por el código del primer número de cada parada.
    static func gaps(_ route: RouteData, path: RoutePath, parts: Set<RoutePart>) -> [Int: RouteGap] {
        let key = "\(route.id)|\(route.items.count)|\(route.version)|\(path.rawValue)|\(parts.map(\.rawValue).sorted())|\(SeriesNumbers.shared.found.count)"
        if cache.key == key { return cache.gaps }
        let gaps = find(route, blocks: GuideRoutesStore.blocks(route, path: path, parts: parts)) { SeriesNumbers.shared.issues($0) }
        cache = (key, gaps)
        return gaps
    }

    static func find(_ route: RouteData, blocks: [RouteBlock],
                     known: (RouteSeries) -> (list: [SeriesIssue], complete: Bool)) -> [Int: RouteGap] {
        var shown = Set<Int>()
        var values: [Int: [Double]] = [:]
        for block in blocks {
            for index in block.indices {
                let item = route.items[index]
                shown.insert(item.cvID)
                if let number = value(item.number) { values[item.series, default: []].append(number) }
            }
        }
        values = values.mapValues { $0.sorted() }
        var result: [Int: RouteGap] = [:]
        for block in blocks {
            let item = route.items[block.id]
            guard let first = value(item.number), first > 0 else { continue }
            let mine = values[item.series] ?? []
            let previous = mine.last { $0 < first } ?? 0
            let series = known(route.series[item.series])
            let all = series.list.filter { $0.value < first && !shown.contains($0.cvID) }
            let near = all.filter { $0.value > previous || (previous == 0 && $0.value == 0) }
            // Sin la lista completa, se nota que falta alguno si no están todos los enteros.
            func missing(_ list: [SeriesIssue], after low: Double, have: Int) -> Bool {
                let whole = Set(list.map(\.value).filter { $0 > low && $0 == $0.rounded() }).count + have
                return !series.complete && Double(whole) < first.rounded(.up) - low.rounded(.down) - 1
            }
            let nearUnsure = missing(near, after: previous, have: 0)
            guard !near.isEmpty || nearUnsure else { continue }
            let before = Set(mine.filter { $0 < first && $0 > 0 && $0 == $0.rounded() }).count
            result[item.cvID] = RouteGap(near: near, all: all, nearUnsure: nearUnsure,
                                         allUnsure: missing(all, after: 0, have: before),
                                         touches: series.complete || (near.last.map { first - $0.value <= 1 } ?? false))
        }
        return result
    }

    /// Dónde va cada número: justo antes del próximo de su serie que ya está en la ruta (como mucho, antes de la parada).
    static func place(_ issues: [SeriesIssue], before stop: RouteItem, in route: RouteData, from start: Int) -> [AddedIssue] {
        let series = route.series[stop.series]
        let positions = GuideRoutesStore.positions(route)
        let end = positions[stop.cvID] ?? 0
        let limit = value(stop.number) ?? 0
        // Si la parada es una que sumaste, van antes del mismo número que ella.
        let last = stop.isInserted
            ? RouteAdditions.shared.saved[route.id]?.first { $0.cvID == stop.cvID }?.before ?? stop.cvID : stop.cvID
        var anchors: [(value: Double, cvID: Int)] = []
        for index in min(start, end)...end {
            let item = route.items[index]
            // Lo que sumaste antes no sirve de referencia (se podría sacar); lo que ya estaba en la ruta, sí.
            guard item.series == stop.series, let number = value(item.number), number <= limit,
                  !item.isInserted else { continue }
            anchors.append((number, item.cvID))
        }
        anchors.sort { $0.value < $1.value }
        return issues.map { issue in
            let anchor = anchors.first { $0.value > issue.value }
            return AddedIssue(cvID: issue.cvID, series: series.name, volume: series.volume, number: issue.number,
                              before: anchor?.cvID ?? last)
        }
    }
}
