import Foundation

// "Siguiente número": la app recuerda desde dónde abriste cada cómic (un arco o una serie)
// y, al terminarlo, te ofrece el que sigue ahí entre los que tenés.

/// Un arco o una serie desde donde abriste un cómic.
struct ReadContext: Codable, Hashable {
    /// route = una ruta de la guía (id = su posición en `RouteInfo.all`).
    enum Kind: String, Codable { case series, arc, list, route }
    let kind: Kind
    let id: Int
    let name: String

    /// Texto chiquito para "Seguir leyendo".
    var label: String {
        switch kind {
        case .arc: return "Arco: \(name)"
        case .series: return "Serie: \(name)"
        case .list: return "Lista: \(name)"
        case .route: return "Ruta: \(name)"
        }
    }

    /// El contexto de una ruta de la guía.
    @MainActor
    static func route(_ routeID: String, title: String) -> ReadContext? {
        guard let index = RouteInfo.all.firstIndex(where: { $0.id == routeID }) else { return nil }
        return ReadContext(kind: .route, id: index, name: title)
    }
}

/// Lo que estás mirando ahora (lo marcan las carpetas de arco y de serie al aparecer;
/// las pantallas principales lo borran).
@MainActor
enum BrowsingContext {
    static var current: ReadContext?
}

extension LocalLibrary {
    /// ¿Este cómic es parte de ese arco o serie?
    func belongs(_ comic: LocalComic, to context: ReadContext) -> Bool {
        switch context.kind {
        case .series:
            return comic.cvSeriesID == context.id
        case .arc:
            if comic.cvArcs?.contains(where: { $0.id == context.id }) == true { return true }
            let listed = Set(ReadingOrderStore.shared.orders[context.id]?.items.compactMap(\.cvID) ?? [])
            if let cv = comic.cvIssueID, listed.contains(cv) { return true }
            return comic.contents?.contains { listed.contains($0.cvID) } == true
        case .list:
            return CustomListStore.shared.list(context.id)?.items.contains { isIn(comic, $0) } == true
        case .route:
            guard let route = routeData(context) else { return false }
            let mine = Set([comic.cvIssueID].compactMap { $0 } + (comic.contents ?? []).map(\.cvID))
            return route.items.contains { mine.contains($0.cvID) }
        }
    }

    /// Lo que viene después de un cómic tuyo: los que ya leíste (se pueden saltear) y el primero sin leer.
    struct UpNext {
        let skipped: [LocalComic]
        let next: LocalComic?
        let label: String

        @MainActor
        var notice: [SkippedIssue] {
            skipped.map { comic in
                let dates = RereadPlan.keys(comic).compactMap { key in
                    key.hasPrefix("cv:") ? Int(key.dropFirst(3)).flatMap { RereadPlan.readDate($0) } : nil
                }
                return SkippedIssue(key: RereadPlan.keys(comic)[0], title: comic.displayTitle, date: dates.max() ?? comic.lastOpened)
            }
        }

        /// Todo lo que hay que marcar para volver a leerlos (un TPB trae varios números).
        @MainActor
        var again: [SkippedIssue] {
            skipped.flatMap { comic in
                RereadPlan.keys(comic).map { SkippedIssue(key: $0, title: comic.displayTitle, date: nil) }
            }
        }
    }

    func upNext(after comic: LocalComic) -> UpNext? {
        let read = GuideProgress.shared.readSet()
        let again = RereadPlan.shared.keys
        var skipped: [LocalComic] = []
        var seen: Set<String> = [comic.id]
        var from = comic
        var label = ""
        while true {
            from.lastContext = comic.lastContext
            guard let found = next(after: from) else {
                return skipped.isEmpty ? nil : UpNext(skipped: skipped, next: nil, label: label)
            }
            label = found.label
            // Un TPB puede volver a aparecer más adelante: no se da vueltas.
            guard seen.insert(found.comic.id).inserted else {
                return UpNext(skipped: skipped, next: skipped.isEmpty ? found.comic : nil, label: label)
            }
            guard alreadyRead(found.comic, read: read, again: again) else {
                return UpNext(skipped: skipped, next: found.comic, label: label)
            }
            skipped.append(found.comic)
            from = found.comic
        }
    }

    /// ¿Ya lo leíste entero? Si lo estás leyendo ahora o elegiste volver a leerlo, no cuenta.
    private func alreadyRead(_ comic: LocalComic, read: Set<Int>, again: Set<String>) -> Bool {
        if !again.isDisjoint(with: RereadPlan.keys(comic)) { return false }
        if comic.isFinished { return true }
        if comic.hasStarted { return false }
        let ids = comic.cvIssueID.map { [$0] } ?? (comic.contents ?? []).map(\.cvID)
        return !ids.isEmpty && ids.allSatisfy { read.contains($0) }
    }

    /// El cómic que sigue (entre los tuyos) en el arco o la serie desde donde abriste este.
    func next(after comic: LocalComic) -> (comic: LocalComic, label: String)? {
        let context = comic.lastContext
        if let context, context.kind == .arc, let found = nextInArc(after: comic, arc: context) {
            return (found, "Siguiente en \(context.name)")
        }
        if let context, context.kind == .list, let found = nextInList(after: comic, listID: context.id) {
            return (found, "Siguiente en \(context.name)")
        }
        if let context, context.kind == .route, let found = nextInRoute(after: comic, context: context) {
            return (found, "Siguiente en la ruta \(context.name)")
        }
        guard let series = comic.cvSeriesID else { return nil }
        let list = items.filter { $0.cvSeriesID == series && $0.id != comic.id }
            .filter { $0.numberForSorting > comic.numberForSorting }
            .sorted(by: LibraryGrouping.byNumber)
        guard let found = list.first else { return nil }
        return (found, "Siguiente en \(comic.cvSeriesName ?? "la serie")")
    }

    private func routeData(_ context: ReadContext) -> RouteData? {
        guard context.id >= 0, context.id < RouteInfo.all.count else { return nil }
        return GuideRoutesStore.route(RouteInfo.all[context.id].id)
    }

    /// El siguiente de la ruta que tengas, siguiendo el camino elegido (`GuideRoutesStore.follows`).
    private func nextInRoute(after comic: LocalComic, context: ReadContext) -> LocalComic? {
        guard let route = routeData(context) else { return nil }
        let path = GuideProgress.shared.path(route.id)
        let parts = GuideProgress.shared.parts(route.id)
        let direct = Dictionary(items.compactMap { c in c.cvIssueID.map { ($0, c) } }, uniquingKeysWith: { a, _ in a })
        let collected = collectedIssues
        let mine = Set([comic.cvIssueID].compactMap { $0 } + (comic.contents ?? []).map(\.cvID))
        guard let position = route.items.lastIndex(where: { mine.contains($0.cvID) }) else { return nil }
        for item in route.items[(position + 1)...] {
            if !GuideRoutesStore.follows(item, path: path, parts: parts) { continue }
            if let next = direct[item.cvID] ?? collected[item.cvID], next.id != comic.id { return next }
        }
        return nil
    }

    /// El siguiente de la lista que tengas (suelto, en un TPB o archivo sin ficha).
    private func nextInList(after comic: LocalComic, listID: Int) -> LocalComic? {
        guard let list = CustomListStore.shared.list(listID),
              let position = list.items.lastIndex(where: { isIn(comic, $0) }) else { return nil }
        for item in list.items[(position + 1)...] {
            if let next = owned(item), next.id != comic.id { return next }
        }
        return nil
    }

    private func nextInArc(after comic: LocalComic, arc: ReadContext) -> LocalComic? {
        let store = ReadingOrderStore.shared
        if let order = store.orders[arc.id], !store.byDate.contains(arc.id) {
            // Con orden de lectura: el siguiente número de la lista que tengas (suelto o en un TPB).
            let direct = Dictionary(items.compactMap { c in c.cvIssueID.map { ($0, c) } }, uniquingKeysWith: { a, _ in a })
            let collected = collectedIssues
            let ids = order.items.compactMap(\.cvID)
            let mine = Set([comic.cvIssueID].compactMap { $0 } + (comic.contents ?? []).map(\.cvID))
            guard let position = ids.lastIndex(where: { mine.contains($0) }) else { return nil }
            for id in ids[(position + 1)...] {
                if let next = direct[id] ?? collected[id], next.id != comic.id { return next }
            }
            return nil
        }
        // Por fecha: el siguiente de tus cómics de ese arco.
        let list = items.filter { $0.cvArcs?.contains(where: { $0.id == arc.id }) == true }
            .sorted(by: LibraryGrouping.byDate)
        guard let index = list.firstIndex(where: { $0.id == comic.id }), index + 1 < list.count else { return nil }
        return list[index + 1]
    }
}
