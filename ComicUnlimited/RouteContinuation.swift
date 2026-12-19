import Foundation
import Observation

// Lo que sigue en cada ruta después de CBRO.
// Las rutas (Guides/ruta-*.json) tienen el orden gratis de CBRO, que no llega a lo más nuevo.
// Para seguir, la app busca en Metron (con tu cuenta) listas de lectura con el nombre de la ruta
// ("Spider-Man", "X-Men"…) y elige una que tenga los últimos números de la ruta: lo que viene
// después en esa lista se suma al final, en una era "Lo más nuevo".
// Solo se guardan códigos, nombres y números (nada de imágenes). Se busca como mucho 1 vez por semana
// y con 3,5 s entre consultas, para cuidar el límite de Metron.

@Observable
final class RouteContinuation {
    static let shared = RouteContinuation()

    struct Item: Codable {
        let cvID: Int
        let series: String
        let year: Int
        let number: String
        /// 1 = serie principal de la ruta (mismo nombre), 0 = extra.
        let kind: Int
    }

    struct Entry: Codable {
        var checked: Date
        /// Último número de la ruta de CBRO cuando se buscó (si la app trae una ruta más larga, se vuelve a buscar).
        var baseLast: Int
        var listID: Int?
        var listName: String?
        var source: String?
        var items: [Item]
    }

    /// Lo encontrado para cada ruta (por su id: "spiderman", "xmen"…).
    private(set) var saved: [String: Entry] = [:]
    @ObservationIgnored private var running = false

    /// Qué nombre se busca en las listas de Metron para cada ruta.
    private static let searchNames: [String: String] = [
        "avengers": "Avengers", "xmen": "X-Men", "spiderman": "Spider-Man",
        "batman": "Batman", "justiceleague": "Justice League",
    ]
    private static let week: TimeInterval = 7 * 24 * 3600
    /// La lista tiene que tener alguno de los últimos 200 números de la ruta (si no, es de otra época).
    private static let nearEnd = 200
    private static let maxItems = 600

    private static var file: URL {
        let folder = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
        try? FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        return folder.appendingPathComponent("rutas-metron.json")
    }

    private init() {
        let decoder = JSONDecoder()
        if let data = try? Data(contentsOf: Self.file),
           let decoded = try? decoder.decode([String: Entry].self, from: data) {
            saved = decoded
        }
    }

    private func save() {
        guard let data = try? JSONEncoder().encode(saved) else { return }
        try? data.write(to: Self.file, options: .atomic)
    }

    /// Busca lo que falte, sin atar la búsqueda a la pantalla (si salís de Rutas, sigue).
    @MainActor
    func start() {
        guard !running, MetronClient.current != nil else { return }
        let due = RouteInfo.all.contains { info in
            guard Self.searchNames[info.id] != nil, let last = GuideRoutesStore.baseRoute(info.id)?.items.last?.cvID else { return false }
            guard let entry = saved[info.id] else { return true }
            return entry.baseLast != last || Date().timeIntervalSince(entry.checked) > Self.week
        }
        guard due else { return }
        running = true
        Task { @MainActor in
            await refresh()
            running = false
        }
    }

    @MainActor
    private func refresh() async {
        guard let client = MetronClient.current else { return }
        for info in RouteInfo.all {
            guard let base = GuideRoutesStore.baseRoute(info.id), let last = base.items.last?.cvID,
                  let name = Self.searchNames[info.id] else { continue }
            if let entry = saved[info.id], entry.baseLast == last,
               Date().timeIntervalSince(entry.checked) < Self.week { continue }
            do {
                saved[info.id] = try await search(name: name, base: base, client: client)
                save()
            } catch let error as MetronError {
                // Usuario mal escrito o demasiadas consultas: se sigue la próxima vez.
                switch error {
                case .badLogin, .tooManyRequests: return
                default: continue
                }
            } catch {
                return
            }
        }
    }

    // MARK: Buscar en Metron

    private func search(name: String, base: RouteData, client: MetronClient) async throws -> Entry {
        var position: [Int: Int] = [:]
        for (index, item) in base.items.enumerated() { position[item.cvID] = index }
        let nearEnd = max(0, base.items.count - Self.nearEnd)
        let mainNames = Set(base.items.filter { $0.kind == 1 }.map { Self.clean(base.series[$0.series].name) })

        let lists = try await client.readingLists(name: name)
        try await pause()
        var best: (list: MetronReadingList, items: [Item])?
        for list in Self.rank(lists).prefix(3) {
            guard let tail = try await tailAfterEnd(of: list.id, position: position, nearEnd: nearEnd, client: client)
            else { continue }
            var seen = Set<Int>()
            var items: [Item] = []
            for entry in tail {
                guard let cv = entry.issue.cvId, position[cv] == nil, seen.insert(cv).inserted else { continue }
                let series = entry.issue.series?.name ?? "Sin nombre"
                items.append(Item(cvID: cv, series: series, year: entry.issue.series?.yearBegan ?? 0,
                                  number: entry.issue.number ?? "",
                                  kind: mainNames.contains(Self.clean(series)) ? 1 : 0))
                if items.count >= Self.maxItems { break }
            }
            if items.count > (best?.items.count ?? 0) { best = (list, items) }
        }
        return Entry(checked: Date(), baseLast: base.items.last?.cvID ?? 0,
                     listID: best?.list.id, listName: best?.list.name, source: best?.list.attributionSource,
                     items: best?.items ?? [])
    }

    /// Lo que viene en la lista después del último número de la ruta que también está en la lista.
    /// Lee la lista desde el final (pocas páginas). nil = la lista no llega al final de la ruta.
    private func tailAfterEnd(of listID: Int, position: [Int: Int], nearEnd: Int,
                              client: MetronClient) async throws -> [MetronReadingListItem]? {
        let first: MetronList<MetronReadingListItem> = try await client.get(Self.pageURL(listID, 1))
        try await pause()
        let size = max(first.results.count, 1)
        let total = max(first.count ?? first.results.count, first.results.count)
        let lastPage = max(1, (total + size - 1) / size)
        var pages: [Int: [MetronReadingListItem]] = [1: first.results]
        var page = lastPage
        while page >= 1 && lastPage - page < 4 {
            if pages[page] == nil {
                let fetched: MetronList<MetronReadingListItem> = try await client.get(Self.pageURL(listID, page))
                try await pause()
                pages[page] = fetched.results
            }
            let tail = (page...lastPage).flatMap { (pages[$0] ?? []).sortedByOrder() }
            if let anchor = tail.lastIndex(where: { ($0.issue.cvId.flatMap { position[$0] } ?? -1) >= nearEnd }) {
                return Array(tail[(anchor + 1)...])
            }
            // Ya aparecen números viejos de la ruta y ninguno del final: esta lista no sirve.
            if tail.contains(where: { $0.issue.cvId.flatMap { position[$0] } != nil }) { return nil }
            page -= 1
        }
        return nil
    }

    private func pause() async throws {
        try await Task.sleep(for: .milliseconds(3500))
    }

    private static func pageURL(_ listID: Int, _ page: Int) -> URL {
        URL(string: "https://metron.cloud/api/reading_list/\(listID)/items/?page=\(page)")!
    }

    /// Primero las de CBRO y otros sitios de referencia; las de una saga (con ":") y las de nombre largo, al final.
    private static func rank(_ lists: [MetronReadingList]) -> [MetronReadingList] {
        let priority = ["CBRO", "CMRO", "MG", "CBH", "LOCG", "OFFICIAL", "CBT", "HTLC", "COMMUNITY"]
        return lists.sorted { a, b in
            let pa = priority.firstIndex(of: (a.attributionSource ?? "").uppercased()) ?? priority.count
            let pb = priority.firstIndex(of: (b.attributionSource ?? "").uppercased()) ?? priority.count
            if pa != pb { return pa < pb }
            let ca = a.name.contains(":"), cb = b.name.contains(":")
            if ca != cb { return !ca }
            return a.name.count < b.name.count
        }
    }

    private static func clean(_ name: String) -> String {
        var s = name.lowercased().trimmingCharacters(in: .whitespaces)
        if s.hasPrefix("the ") { s.removeFirst(4) }
        return s
    }

    // MARK: Sumar a la ruta

    /// La ruta de CBRO con lo de Metron al final, en la era "Lo más nuevo".
    static func merge(_ base: RouteData, _ extra: Entry) -> RouteData {
        var series = base.series
        var seriesIndex: [String: Int] = [:]
        for (index, s) in series.enumerated() { seriesIndex["\(clean(s.name))|\(s.volume)"] = index }
        let known = Set(base.items.map(\.cvID))
        var items = base.items
        for item in extra.items where !known.contains(item.cvID) {
            let key = "\(clean(item.series))|\(item.year)"
            let index: Int
            if let found = seriesIndex[key] {
                index = found
            } else {
                series.append(RouteSeries(name: item.series, volume: item.year))
                index = series.count - 1
                seriesIndex[key] = index
            }
            items.append(RouteItem(cvID: item.cvID, series: index, number: item.number, kind: item.kind))
        }
        guard items.count > base.items.count else { return base }
        let listName = extra.listName.map { " (\"\($0)\")" } ?? ""
        return RouteData(id: base.id, title: base.title,
                         source: base.source + "; lo más nuevo: lista de Metron\(listName)",
                         series: series, items: items,
                         stages: base.stages + [RouteEra(t: "Lo más nuevo", y: "Orden de Metron", i: base.items.count)],
                         marks: base.marks)
    }
}

private extension Array where Element == MetronReadingListItem {
    /// En el orden de la lista (si falta, como vinieron).
    func sortedByOrder() -> [MetronReadingListItem] {
        enumerated()
            .sorted { ($0.element.order ?? $0.offset) < ($1.element.order ?? $1.offset) }
            .map(\.element)
    }
}
