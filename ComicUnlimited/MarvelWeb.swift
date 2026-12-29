import SwiftUI
import WebKit
import Security

// "Leer en Marvel Comics": abre el lector web oficial de Marvel Comics (marvelcomicsapp.com) dentro de nuestra app,
// con la cuenta y la suscripción del dueño. La página solo deja leer en computadora, así que el navegador de adentro
// se presenta como una computadora (Safari de Mac, sin pantalla táctil). Lo pidió el dueño, con autorización para
// uso personal y no comercial (0.47). También se puede abrir la app oficial directo en el cómic
// (marvelcomicsapp://viewer?issueId=1477). La app no lee ni guarda nada de la página: solo el número de cada cómic
// cuando el dueño toca "Guardar".

/// Números de cada cómic en Marvel Comics, guardados en el iPhone (`marvel-comics.json`).
@MainActor
@Observable
final class MarvelLinks {
    static let shared = MarvelLinks()
    nonisolated static let site = URL(string: "https://www.marvelcomicsapp.com")!

    /// Código de Comic Vine del número → número en Marvel Comics.
    private(set) var ids: [Int: Int]

    private static let file: URL = {
        let base = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
        try? FileManager.default.createDirectory(at: base, withIntermediateDirectories: true)
        return base.appendingPathComponent("marvel-comics.json")
    }()

    private init() {
        if let data = try? Data(contentsOf: Self.file),
           let saved = try? JSONDecoder().decode([String: Int].self, from: data) {
            ids = Dictionary(uniqueKeysWithValues: saved.compactMap { key, value in Int(key).map { ($0, value) } })
        } else {
            ids = [:]
        }
    }

    func id(forCV cvID: Int) -> Int? { ids[cvID] }

    /// El código de Comic Vine de un número de Marvel Comics ya guardado.
    func cv(forMarvel marvelID: Int) -> Int? { ids.first { $0.value == marvelID }?.key }

    func set(_ marvelID: Int?, forCV cvID: Int) {
        ids[cvID] = marvelID
        let saved = Dictionary(uniqueKeysWithValues: ids.map { (String($0.key), $0.value) })
        if let data = try? JSONEncoder().encode(saved) { try? data.write(to: Self.file, options: .atomic) }
    }

    nonisolated static func viewerURL(_ id: Int) -> URL { site.appendingPathComponent("viewer/\(id)") }
    nonisolated static func issueURL(_ id: Int) -> URL { site.appendingPathComponent("issues/\(id)") }
    /// Link de la app oficial que abre directo el lector de ese cómic.
    nonisolated static func appURL(_ id: Int) -> URL { URL(string: "marvelcomicsapp://viewer?issueId=\(id)")! }

    /// Abre el cómic en la app oficial de Marvel Comics; si no está instalada, su página en Safari.
    static func openInApp(_ id: Int) {
        UIApplication.shared.open(appURL(id)) { opened in
            if !opened { UIApplication.shared.open(issueURL(id)) }
        }
    }

    /// El número de Marvel Comics de una dirección como .../viewer/1477 o .../issues/1477.
    nonisolated static func marvelID(from url: URL?) -> Int? {
        guard let url, let host = url.host?.lowercased(), host.hasSuffix("marvelcomicsapp.com") else { return nil }
        let parts = url.pathComponents.filter { $0 != "/" }
        guard parts.count >= 2, ["viewer", "issues"].contains(parts[0]) else { return nil }
        return Int(parts[1])
    }
}

/// Mail y contraseña de Marvel Comics, guardados solo en este iPhone (la contraseña en el llavero).
/// Se completan solos en las páginas de inicio de sesión de Marvel Comics, WEBTOON o Disney, dentro de la app.
enum MarvelAccount {
    private static let emailKey = "marvel.email"
    private static let service = "ComicUnlimited.marvel"

    static var email: String { UserDefaults.standard.string(forKey: emailKey) ?? "" }
    static var password: String { SecretBox.string(service: service, account: "password") ?? "" }
    static var isSet: Bool { !email.isEmpty && !password.isEmpty }
    /// Entrar con "Continue with Google" (la cuenta de Google que la página ya recuerde). Prendido de entrada.
    static let useGoogleKey = "marvel.useGoogle"
    static var useGoogle: Bool { UserDefaults.standard.object(forKey: useGoogleKey) as? Bool ?? true }

    static func save(email: String, password: String) {
        UserDefaults.standard.set(email.trimmingCharacters(in: .whitespacesAndNewlines), forKey: emailKey)
        // En el llavero; si no anda (puede pasar dentro de LiveContainer), en un archivo protegido (SecretBox).
        SecretBox.setString(password, service: service, account: "password")
    }

    static func forget() {
        UserDefaults.standard.removeObject(forKey: emailKey)
        SecretBox.set(nil, service: service, account: "password")
    }
}

/// Lo que se busca en Marvel Comics: serie, número y año de tapa (para elegir el volumen correcto).
struct MarvelQuery: Equatable {
    var series: String
    var number: String
    var year: Int?
    /// Tapa de Comic Vine, para la pantalla de espera mientras se abre (no se guarda).
    var cover: URL? = nil
    /// Serie de Comic Vine (para saber cuál es el número siguiente).
    var volumeID: Int? = nil
    /// Arcos de Comic Vine de este número (para saber si es parte del arco desde donde lo abriste; no se guarda).
    var arcIDs: [Int]? = nil
    var title: String { number.isEmpty ? series : "\(series) #\(number)" }
    var text: String { [series, number].filter { !$0.isEmpty }.joined(separator: " ") }

    /// La búsqueda de Marvel Comics ya hecha, en la pestaña de números: /explore?q=…&tab=Issues
    var searchURL: URL {
        var parts = URLComponents(url: MarvelLinks.site.appendingPathComponent("explore"), resolvingAgainstBaseURL: false)!
        parts.queryItems = [URLQueryItem(name: "q", value: text), URLQueryItem(name: "tab", value: "Issues")]
        return parts.url ?? MarvelLinks.site
    }
}

/// Los cómics que estás leyendo en Marvel Comics (para "Seguir leyendo" de Inicio).
/// Solo datos de Comic Vine (título, link de la tapa) y cuándo lo abriste; se guarda en el iPhone.
@MainActor
@Observable
final class MarvelReading {
    static let shared = MarvelReading()

    struct Entry: Codable, Identifiable, Hashable {
        /// Código de Comic Vine del número.
        var id: Int
        var series: String
        var number: String
        var year: Int?
        var cover: String?
        var lastOpened: Double
        /// Serie de Comic Vine (los guardados antes de la 0.51 no la tienen).
        var volumeID: Int?
        /// Desde qué arco, serie, lista o ruta lo abriste (para "Seguir leyendo"; desde la 0.52).
        var context: ReadContext?
        /// En qué página ibas (la primera es 1) y cuántas tiene (desde la 0.65).
        var page: Int?
        var total: Int?
        /// Todavía no lo abriste: es el que sigue después de este (el que terminaste).
        var after: Int?

        /// "Quedan 17 páginas", como lo elegiste en Personalizar.
        @MainActor
        var progressText: String? {
            guard let page, let total else { return nil }
            return AppearanceSettings.shared.progressText.text(page: page, of: total)
        }

        var query: MarvelQuery {
            MarvelQuery(series: series, number: number, year: year, cover: cover.flatMap { URL(string: $0) },
                        volumeID: volumeID)
        }
    }

    private(set) var entries: [Int: Entry] = [:]

    private static let file: URL = {
        let base = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
        try? FileManager.default.createDirectory(at: base, withIntermediateDirectories: true)
        return base.appendingPathComponent("marvel-leyendo.json")
    }()

    private init() {
        if let data = try? Data(contentsOf: Self.file),
           let saved = try? JSONDecoder().decode([Entry].self, from: data) {
            entries = Dictionary(uniqueKeysWithValues: saved.map { ($0.id, $0) })
        }
    }

    /// Lo más reciente primero.
    var recent: [Entry] { entries.values.sorted { $0.lastOpened > $1.lastOpened } }

    /// Abriste el cómic en el lector de Marvel: va a "Seguir leyendo" y a tu lista "Leyendo".
    /// `context`: desde qué arco, serie, lista o ruta lo abriste (si no viene, queda el que ya tenía).
    func opened(cvID: Int, query: MarvelQuery, context: ReadContext? = nil) {
        RouteTrip.shared.started()
        let context = context ?? entries[cvID]?.context
        entries[cvID] = Entry(id: cvID, series: query.series, number: query.number, year: query.year,
                              cover: query.cover?.absoluteString, lastOpened: Date().timeIntervalSince1970,
                              volumeID: query.volumeID ?? entries[cvID]?.volumeID, context: context,
                              page: entries[cvID]?.page, total: entries[cvID]?.total)
        save()
        // Empezar a leer desde un arco pasa el arco a "Leyendo" (como con tus archivos).
        if let context, context.kind == .arc { RealLibrary.shared.startedArc(id: context.id, name: context.name) }
        RealLibrary.shared.startedOrFinished(template(cvID: cvID, query: query), finished: false)
    }

    /// Pasaste de página en el lector de Marvel.
    func setPage(cvID: Int, page: Int, total: Int) {
        guard var entry = entries[cvID], entry.page != page || entry.total != total else { return }
        entry.page = page
        entry.total = total
        entries[cvID] = entry
        save()
    }

    /// "Ya lo terminé": sale de "Seguir leyendo" y pasa a "Leído".
    func finished(_ entry: Entry) {
        finished(cvID: entry.id, query: entry.query)
    }

    /// Terminaste el cómic (también al pasar al siguiente en el lector de Marvel).
    func finished(cvID: Int, query: MarvelQuery) {
        passed.remove(cvID)
        RealLibrary.shared.startedOrFinished(template(cvID: cvID, query: query), finished: true)
        // Cuenta como leído en las rutas (avanza "Seguí por acá", medallas y puntos).
        GuideProgress.shared.markRead(cvID)
        RereadPlan.shared.done(["cv:\(cvID)"])
        remove(cvID)
    }

    /// Los que terminaste y pasaste al siguiente desde el lector (ahí ya se sabe cuál abriste).
    private var passed: Set<Int> = []

    /// Terminaste un cómic y no abriste otro: el que sigue queda esperando en "Seguir leyendo".
    func queueNext(after cvID: Int, query: MarvelQuery, context: ReadContext?) async {
        guard let upcoming = await MarvelNext.upcoming(after: cvID, query: query, context: context),
              let step = upcoming.next,
              let next = await MarvelNext.exact(cvID: step.cvID, fallback: step.query),
              !passed.contains(cvID) else { return }
        // Si ya lo habías empezado, solo pasa adelante (con su página).
        var entry = entries[next.cvID]
            ?? Entry(id: next.cvID, series: next.query.series, number: next.query.number,
                     year: next.query.year, cover: next.query.cover?.absoluteString, lastOpened: 0,
                     volumeID: next.query.volumeID, context: upcoming.context, after: cvID)
        entry.lastOpened = Date().timeIntervalSince1970
        if let context = upcoming.context { entry.context = context }
        entries[entry.id] = entry
        save()
    }

    /// Pasaste a otro cómic desde el lector: el que había quedado esperando ya no hace falta.
    func moved(from cvID: Int, to next: Int) {
        passed.insert(cvID)
        let waiting = entries.values.filter { $0.after == cvID && $0.id != next }.map(\.id)
        guard !waiting.isEmpty else { return }
        waiting.forEach { entries[$0] = nil }
        save()
    }

    /// Lo terminaste en tus archivos: las entradas de Marvel de esos números salen de "Seguir leyendo".
    func finishedElsewhere(_ cvIDs: [Int]) {
        let found = cvIDs.filter { entries[$0] != nil }
        guard !found.isEmpty else { return }
        found.forEach { entries[$0] = nil }
        save()
    }

    /// "Quitar de Seguir leyendo" (vuelve si lo abrís de nuevo).
    func remove(_ cvID: Int) {
        entries[cvID] = nil
        save()
    }

    /// ¿Este número es parte del arco, serie, lista o ruta? (Como con tus archivos, en ReadingContext.swift.)
    /// Sin los arcos del número, para un arco se le pregunta a Comic Vine (una consulta).
    static func belongs(cvID: Int, volumeID: Int?, arcIDs: [Int]?, to context: ReadContext) async -> Bool {
        switch context.kind {
        case .series:
            return volumeID == context.id
        case .list:
            return CustomListStore.shared.list(context.id)?.items.contains { $0.cvID == cvID } == true
        case .route:
            guard context.id >= 0, context.id < RouteInfo.all.count,
                  let route = GuideRoutesStore.route(RouteInfo.all[context.id].id) else { return false }
            return route.items.contains { $0.cvID == cvID }
        case .arc:
            if arcIDs?.contains(context.id) == true { return true }
            if ReadingOrderStore.shared.orders[context.id]?.items.contains(where: { $0.cvID == cvID }) == true { return true }
            guard arcIDs == nil, !ComicVineKey.current.isEmpty,
                  let arc = try? await ComicVineKey.client.storyArc(id: context.id) else { return false }
            return arc.issues?.contains { $0.id == cvID } == true
        }
    }

    func template(cvID: Int, query: MarvelQuery) -> RealLibrary.Entry {
        RealLibrary.Entry(id: cvID, kind: .issue, title: query.title, coverURL: query.cover?.absoluteString,
                          series: (query.volumeID ?? entries[cvID]?.volumeID).map { RealLibrary.Ref(id: $0, name: query.series) },
                          writers: [], characters: [], status: nil, rating: nil,
                          updated: Date().timeIntervalSince1970)
    }

    private func save() {
        if let data = try? JSONEncoder().encode(Array(entries.values)) {
            try? data.write(to: Self.file, options: .atomic)
        }
    }
}

/// Página del lector de Marvel: número de Marvel Comics, página (la primera es 1) y total.
struct MarvelPage: Equatable {
    let issue: Int
    let page: Int
    let total: Int
    /// Llegaste a la pantalla final (la que ofrece el siguiente).
    var ended = false

    /// "Página 5 de 22 · quedan 17".
    var text: String {
        if ended { return "Leído ✓" }
        let left = total - page
        guard left > 0 else { return "Página \(page) de \(total)" }
        return "Página \(page) de \(total) · " + (left == 1 ? "queda 1" : "quedan \(left)")
    }
}

/// Abajo de todo en el lector de Marvel: la página en la que vas y, si está prendida, la hora y la batería.
private struct MarvelReaderFooter: View {
    let page: MarvelPage?
    let clock: Bool

    var body: some View {
        HStack(spacing: 6) {
            if let page {
                Text(page.text)
                    .font(.caption2.weight(.semibold).monospacedDigit())
                    .foregroundStyle(.white.opacity(0.75))
                    .padding(.horizontal, 8)
                    .padding(.vertical, 3)
                    .background(.black.opacity(0.35), in: Capsule())
            }
            if clock { ReaderClock() }
        }
        .lineLimit(1)
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .bottom)
        .padding(.bottom, 2)
        .allowsHitTesting(false)
    }
}

/// ¿La serie es de Marvel? Se mira tu Biblioteca y, si no, se le pregunta a Comic Vine (una vez por serie; queda guardado).
enum MarvelPublisher {
    private static let key = "marvel.publisherByVolume"

    static func isMarvel(_ name: String?) -> Bool { name?.lowercased().contains("marvel") == true }

    @MainActor
    static func isMarvel(volumeID: Int) async -> Bool {
        if let mine = LocalLibrary.shared.items.first(where: { $0.cvSeriesID == volumeID && $0.cvPublisher?.isEmpty == false }) {
            return isMarvel(mine.cvPublisher)
        }
        var saved = UserDefaults.standard.dictionary(forKey: key) as? [String: String] ?? [:]
        if let name = saved[String(volumeID)] { return isMarvel(name) }
        guard !ComicVineKey.current.isEmpty else { return false }
        let found = await ComicVineKey.client.publishers(volumeIDs: [volumeID])
        guard let name = found[volumeID] else { return false }
        saved[String(volumeID)] = name
        UserDefaults.standard.set(saved, forKey: key)
        return isMarvel(name)
    }
}

// MARK: - El número siguiente

/// Al terminar un cómic, el lector de Marvel ofrece leer el siguiente y pasa a otro número (/viewer/N).
/// Acá se averigua qué cómic es, solo con datos que ya tenemos y con Comic Vine (no se lee nada de la página).
enum MarvelNext {
    struct Found {
        let cvID: Int
        let query: MarvelQuery
    }

    @MainActor
    static func identify(marvelID: Int, after cvID: Int, query: MarvelQuery) async -> Found? {
        let client = ComicVineKey.client
        // 1. Ese número de Marvel ya estaba guardado para otro cómic.
        if let known = MarvelLinks.shared.cv(forMarvel: marvelID), known != cvID {
            if let entry = MarvelReading.shared.entries[known] { return Found(cvID: known, query: entry.query) }
            guard !ComicVineKey.current.isEmpty,
                  let issue = (try? await client.issues(ids: [known]))?.first else { return nil }
            return Found(cvID: known, query: MarvelQuery(series: issue.volume?.name ?? query.series,
                                                         number: issue.issueNumber ?? "",
                                                         year: year(issue.coverDate), cover: issue.image?.medium,
                                                         volumeID: issue.volume?.id))
        }
        return await nextInSeries(after: cvID, query: query)
    }

    struct Step {
        let cvID: Int
        let query: MarvelQuery
    }

    /// Lo que viene: los que ya leíste (se pueden saltear) y el primero sin leer, con sus datos por si no hay internet.
    struct Upcoming {
        let skipped: [SkippedIssue]
        let next: Step?
        /// El primero de los que ya leíste.
        let first: Step?
        let context: ReadContext?

        @MainActor
        init(skipped: [Step], next: Step?, context: ReadContext?) {
            self.skipped = skipped.map {
                SkippedIssue(key: "cv:\($0.cvID)", title: $0.query.title, date: RereadPlan.readDate($0.cvID))
            }
            self.next = next
            self.first = skipped.first
            self.context = context
        }
    }

    /// Lo que sigue después de un cómic. En una ruta, lista o arco con orden, manda ese orden; si no, los números
    /// siguientes de la serie. Los que elegiste volver a leer no cuentan como leídos.
    @MainActor
    static func upcoming(after cvID: Int, query: MarvelQuery, context: ReadContext?) async -> Upcoming? {
        let read = GuideProgress.shared.readSet().subtracting(RereadPlan.shared.issues)
        if let context, context.kind != .series {
            if let steps = steps(after: cvID, context: context, until: { !read.contains($0) }) {
                let next = steps.last.flatMap { read.contains($0.cvID) ? nil : $0 }
                let skipped = next == nil ? steps : Array(steps.dropLast())
                return steps.isEmpty ? nil : Upcoming(skipped: skipped, next: next, context: context)
            }
            // Un arco sin orden de lectura: sigue la serie.
            guard context.kind == .arc, ReadingOrderStore.shared.orders[context.id] == nil else { return nil }
        }
        return await inSeries(after: cvID, query: query, read: read, context: context?.kind == .series ? context : nil)
    }

    /// Los números siguientes de la serie. Los que están en tus listas como Leído no hace falta preguntarlos.
    @MainActor
    private static func inSeries(after cvID: Int, query: MarvelQuery, read: Set<Int>, context: ReadContext?) async -> Upcoming? {
        var mine: [String: RealLibrary.Entry] = [:]
        if let volumeID = query.volumeID {
            for entry in RealLibrary.shared.entries.values
            where entry.isIssue && read.contains(entry.id) && entry.series?.id == volumeID {
                if let cut = entry.title.range(of: " #", options: .backwards) { mine[String(entry.title[cut.upperBound...])] = entry }
            }
        }
        var skipped: [Step] = []
        var last = Step(cvID: cvID, query: query)
        var asked = 0
        while asked < 5, let number = following(last.query.number) {
            let step: Step
            if let known = mine[number] {
                step = Step(cvID: known.id, query: MarvelQuery(series: query.series, number: number, year: nil,
                                                              cover: known.coverURL.flatMap { URL(string: $0) },
                                                              volumeID: query.volumeID))
            } else {
                asked += 1
                guard let found = await nextInSeries(after: last.cvID, query: last.query) else { break }
                step = Step(cvID: found.cvID, query: found.query)
            }
            guard read.contains(step.cvID) else { return Upcoming(skipped: skipped, next: step, context: context) }
            skipped.append(step)
            last = step
        }
        return skipped.isEmpty ? nil : Upcoming(skipped: skipped, next: nil, context: context)
    }

    /// Lo más común: el número que sigue de la misma serie (#9 → #10), según Comic Vine.
    @MainActor
    static func nextInSeries(after cvID: Int, query: MarvelQuery) async -> Found? {
        let client = ComicVineKey.client
        guard !ComicVineKey.current.isEmpty, let number = following(query.number) else { return nil }
        var volumeID = query.volumeID
        if volumeID == nil {
            volumeID = (try? await client.issues(ids: [cvID]))?.first?.volume?.id
        }
        guard let volumeID,
              let issue = try? await client.findIssue(seriesID: volumeID, number: number),
              issue.id != cvID else { return nil }
        return Found(cvID: issue.id, query: MarvelQuery(series: query.series, number: issue.issueNumber ?? number,
                                                        year: year(issue.coverDate), cover: issue.image?.medium,
                                                        volumeID: volumeID))
    }

    /// Los que siguen en la ruta, la lista o el arco (con orden de lectura guardado) desde donde lo abriste, hasta
    /// el primero que cumpla `stop` (incluido). nil si no hay un orden que seguir o el cómic no es parte.
    @MainActor
    private static func steps(after cvID: Int, context: ReadContext, until stop: (Int) -> Bool) -> [Step]? {
        var found: [Step] = []
        switch context.kind {
        case .series:
            return nil
        case .route:
            guard context.id >= 0, context.id < RouteInfo.all.count,
                  let route = GuideRoutesStore.route(RouteInfo.all[context.id].id),
                  let position = route.items.lastIndex(where: { $0.cvID == cvID }) else { return nil }
            // Como "Seguí por acá": se saltea lo que no es del camino elegido.
            let path = GuideProgress.shared.path(route.id)
            let parts = GuideProgress.shared.parts(route.id)
            for item in route.items[(position + 1)...] where GuideRoutesStore.follows(item, path: path, parts: parts) {
                let name = item.series >= 0 && item.series < route.series.count ? route.series[item.series].name : ""
                found.append(Step(cvID: item.cvID, query: MarvelQuery(series: name, number: item.number, year: nil,
                                                                      cover: GuideCovers.shared.url(item.cvID))))
                if stop(item.cvID) { break }
            }
        case .list:
            guard let items = CustomListStore.shared.list(context.id)?.items,
                  let position = items.lastIndex(where: { $0.cvID == cvID }) else { return nil }
            for item in items[(position + 1)...] {
                guard let id = item.cvID else { continue }
                found.append(Step(cvID: id, query: MarvelQuery(series: item.series ?? item.title, number: item.number ?? "", year: nil)))
                if stop(id) { break }
            }
        case .arc:
            guard let items = ReadingOrderStore.shared.orders[context.id]?.items,
                  let position = items.lastIndex(where: { $0.cvID == cvID }) else { return nil }
            for item in items[(position + 1)...] {
                guard let id = item.cvID else { continue }
                found.append(Step(cvID: id, query: MarvelQuery(series: item.series, number: item.number ?? "",
                                                               year: item.coverDate.flatMap { Int($0.prefix(4)) })))
                if stop(id) { break }
            }
        }
        return found
    }

    /// Serie, número, año y tapa exactos de Comic Vine (para encontrarlo bien en Marvel Comics);
    /// si no se puede preguntar, los que ya se sabían.
    @MainActor
    static func exact(cvID: Int, fallback: MarvelQuery?) async -> Found? {
        if !ComicVineKey.current.isEmpty, let issue = (try? await ComicVineKey.client.issues(ids: [cvID]))?.first {
            return Found(cvID: cvID, query: MarvelQuery(series: issue.volume?.name ?? fallback?.series ?? "",
                                                          number: issue.issueNumber ?? fallback?.number ?? "",
                                                          year: year(issue.coverDate),
                                                          cover: issue.image?.medium ?? fallback?.cover,
                                                          volumeID: issue.volume?.id))
        }
        guard let fallback, !fallback.series.isEmpty else { return nil }
        return Found(cvID: cvID, query: fallback)
    }

    /// "9" → "10"; "9.1" → "10". Sin número, nada.
    static func following(_ number: String) -> String? {
        let text = number.trimmingCharacters(in: .whitespaces)
        if let value = Int(text) { return String(value + 1) }
        if let value = Double(text) { return String(Int(value.rounded(.down)) + 1) }
        return nil
    }

    private static func year(_ date: String?) -> Int? { date.flatMap { Int($0.prefix(4)) } }
}

// MARK: - Prender o apagar la función

/// "Leer en Marvel Comics" es opcional y viene apagado: cada persona lo prende si quiere
/// (bienvenida o Perfil → Configuración → Cuentas), después de un aviso.
enum MarvelFeature {
    static let key = "marvel.enabled"
    static var isOn: Bool { UserDefaults.standard.bool(forKey: key) }

    static let warning = "Necesitás tu propia cuenta de Marvel Comics con suscripción. La página de Marvel solo deja leer en computadora, así que la app se presenta como una computadora y entra sola a tu cuenta. Marvel no lo ofrece oficialmente y podría no permitirlo: usalo solo para uso personal y bajo tu responsabilidad. Se apaga cuando quieras en Perfil → Configuración → Cuentas."

    /// Quien ya la venía usando (antes de que fuera opcional) la sigue teniendo prendida.
    static func migrate() {
        let defaults = UserDefaults.standard
        guard defaults.object(forKey: key) == nil else { return }
        let base = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
        let files = FileManager.default
        let used = !MarvelAccount.email.isEmpty
            || defaults.object(forKey: MarvelAccount.useGoogleKey) != nil
            || defaults.object(forKey: "marvel.publisherByVolume") != nil
            || files.fileExists(atPath: base.appendingPathComponent("marvel-comics.json").path)
            || files.fileExists(atPath: base.appendingPathComponent("marvel-leyendo.json").path)
        defaults.set(used, forKey: key)
    }
}

/// Interruptor de "Leer en Marvel Comics": antes de prenderlo muestra el aviso.
struct MarvelFeatureToggle: View {
    @AppStorage(MarvelFeature.key) private var enabled = false
    @State private var confirming = false

    var body: some View {
        Toggle("Leer en Marvel Comics", isOn: Binding(
            get: { enabled },
            set: { on in
                if on { confirming = true } else { enabled = false }
            }))
            .font(.subheadline.weight(.semibold))
            .foregroundStyle(Theme.ink)
            .tint(Theme.magenta)
            .alert("¿Prender Marvel Comics?", isPresented: $confirming) {
                Button("Prender") { enabled = true }
                Button("Cancelar", role: .cancel) {}
            } message: {
                Text(MarvelFeature.warning)
            }
    }
}

// MARK: - Botón en la ficha

/// "Leer en Marvel Comics" (solo en cómics de Marvel).
struct MarvelReadButton: View {
    let cvID: Int
    let volumeID: Int?
    /// Lo que se busca en Marvel Comics ("New Avengers" 9, 2005).
    let query: MarvelQuery
    @State private var isMarvel = false
    /// La pantalla abierta, con desde qué arco, serie, lista o ruta llegaste a esta ficha (solo si el cómic
    /// es parte de eso). Va junto con la apertura (`fullScreenCover(item:)`): con `isPresented` y el contexto
    /// aparte, SwiftUI armaba la pantalla con el valor viejo (vacío) y "Seguir leyendo" no mostraba la ruta.
    @State private var opening: Opening?

    private struct Opening: Identifiable {
        let id = UUID()
        let context: ReadContext?
    }
    /// Apagado: no aparece el botón ni se pregunta la editorial.
    @AppStorage(MarvelFeature.key) private var enabled = false
    private var links: MarvelLinks { MarvelLinks.shared }

    var body: some View {
        // Siempre hay una vista (aunque sea vacía), así la consulta de la editorial de abajo arranca.
        VStack(spacing: 0) {
            if enabled && isMarvel {
                let saved = links.id(forCV: cvID)
                Button {
                    // Con el número guardado abre el lector; si no, el buscador de Marvel Comics.
                    Task {
                        var found: ReadContext?
                        if let context = BrowsingContext.current,
                           await MarvelReading.belongs(cvID: cvID, volumeID: volumeID, arcIDs: query.arcIDs, to: context) {
                            found = context
                        }
                        opening = Opening(context: found)
                    }
                } label: {
                    // Igual que el botón "Descargar" (mismo color, tamaño y letra).
                    Label(saved == nil ? "Buscar en Marvel Comics" : "Leer en Marvel Comics",
                          systemImage: saved == nil ? "magnifyingglass" : "book.pages")
                        .font(.body.weight(.heavy))
                        .frame(maxWidth: .infinity)
                        .padding(13)
                        .detailButtonBackground(.accent)
                }
                .buttonStyle(.plain)
                .padding(.top, 10)
                .contextMenu {
                    if let saved {
                        Button { MarvelLinks.openInApp(saved) } label: {
                            Label("Abrir en la app de Marvel Comics", systemImage: "arrow.up.forward.app")
                        }
                        Button(role: .destructive) { links.set(nil, forCV: cvID) } label: {
                            Label("Olvidar el link de este cómic", systemImage: "link")
                        }
                    }
                }
                if saved != nil {
                    Text("Se lee acá, con tu cuenta de Marvel Comics. Mantené apretado para abrirlo en la app de Marvel.")
                        .font(.caption)
                        .foregroundStyle(Theme.ink2)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .padding(.top, 4)
                }
            } else {
                Color.clear.frame(height: 0)
            }
        }
        .fullScreenCover(item: $opening) { item in
            MarvelWebScreen(cvID: cvID, query: query, context: item.context)
        }
        .task(id: "\(enabled)-\(volumeID ?? 0)") {
            guard enabled, let volumeID else { return }
            isMarvel = await MarvelPublisher.isMarvel(volumeID: volumeID)
        }
    }
}

// MARK: - Página de Marvel Comics adentro de la app

struct MarvelWebScreen: View {
    /// El cómic que estás leyendo (cambia si en el lector de Marvel pasás al siguiente).
    @State private var cvID: Int
    @State private var query: MarvelQuery
    /// Número de Marvel del último cómic abierto en el lector (para darse cuenta cuando pasás a otro).
    @State private var lastReadID: Int?
    /// Averiguando qué cómic es el siguiente.
    @State private var resolvingNext = false
    /// Un número de Marvel que se está viendo y no es el cómic de esta pantalla (no se pregunta "¿Es …?").
    @State private var strayID: Int?
    /// Aviso "Seguís con …" (con lo necesario para deshacerlo).
    @State private var nextNotice: NextNotice?
    /// "¿Qué te pareció?" del cómic que terminaste al pasar al siguiente.
    @State private var rateTarget: RateTarget?
    /// Lo terminaste al llegar a la pantalla final y todavía no se avisó a Metron (se avisa al calificarlo o al cerrar).
    @State private var endedCV: Int?
    /// Cómics por los que ya se preguntó "¿Qué te pareció?" en esta pantalla.
    @State private var askedRating: Set<Int> = []

    /// Página de Marvel que acabás de guardar con el marcador (para escribirle una nota).
    @State private var markEditing: MarkEditing?
    @State private var showMarks = false

    struct MarkEditing: Identifiable {
        let cvID: Int
        let n: Int
        let template: RealLibrary.Entry
        var id: String { "\(cvID)-\(n)" }
    }

    /// Los que siguen ya los leíste y todavía no elegiste qué hacer (al pasar al siguiente).
    @State private var skipAsk: MarvelNext.Upcoming?

    struct RateTarget: Identifiable {
        let id: Int
        let template: RealLibrary.Entry
    }

    /// Nuestra pantalla final (tapa la de Marvel, que en el último número de una serie no ofrece cómo seguir).
    @State private var ending: RateTarget?
    /// El que sigue al que terminaste, para la pantalla final.
    @State private var ahead: MarvelAhead = .loading
    /// No se pudo abrir el siguiente.
    @State private var openFailed = false

    struct NextNotice: Equatable {
        let title: String
        let previousCV: Int
        let previousQuery: MarvelQuery
        let previousContext: ReadContext?
        /// El número de Marvel que se adivinó (nil = es el siguiente de la ruta, lista o arco: no hay "No es este").
        let marvelID: Int?
    }

    /// Desde qué arco, serie, lista o ruta lo abriste (sigue con el siguiente si también es parte).
    @State private var context: ReadContext?

    init(cvID: Int, query: MarvelQuery, context: ReadContext? = nil) {
        _cvID = State(initialValue: cvID)
        _query = State(initialValue: query)
        _context = State(initialValue: context)
    }
    @Environment(\.dismiss) private var dismiss
    @State private var model = MarvelWebModel()
    @State private var copiedNotice = false
    @State private var showSignOut = false
    @State private var foundDismissed = false
    @State private var diagnosticsCopied = false
    // Lo mismo que nuestro lector (LocalReader.swift): brillo, modo nocturno, hora y batería, candado de giro.
    @AppStorage(ReaderSettings.brightnessOn) private var brightnessOn = false
    @AppStorage(ReaderSettings.brightness) private var brightness = 0.6
    @AppStorage(ReaderSettings.night) private var night = false
    @AppStorage(ReaderSettings.warmth) private var warmth = 0.5
    @AppStorage(ReaderSettings.dim) private var dim = 0.25
    @AppStorage(ReaderSettings.clock) private var showClock = true
    @AppStorage("marvel.showPages") private var showPages = true
    @Environment(\.scenePhase) private var scenePhase
    @State private var adjustingBrightness = false
    @State private var brightnessStart: Double = 0
    @State private var hideBrightness: Task<Void, Never>?
    @State private var hideChrome: Task<Void, Never>?
    @State private var rotationLocked = false
    /// La página de Marvel ya se ve (antes, nuestra pantalla de espera tapa la búsqueda y el inicio de sesión).
    @State private var revealed = false
    /// Se destapó a mano, por no encontrarlo o por tardar: no se vuelve a tapar.
    @State private var stayRevealed = false
    /// Mostrar las barras del lector de Marvel (de entrada se esconden y quedan solo las nuestras).
    @AppStorage(MarvelWebModel.showTheirBarsKey) private var showTheirBars = false
    /// Veces que se volvió al lector después de iniciar sesión (como mucho 3).
    @State private var viewerReturns = 0
    private var links: MarvelLinks { MarvelLinks.shared }
    private var searchText: String { query.text }
    /// Estás leyendo (lector de Marvel): la pantalla se comporta como nuestro lector.
    private var reading: Bool { model.inViewer }
    /// La página del número que está abierto (no la del anterior, mientras cambia).
    private var currentPage: MarvelPage? { model.page.flatMap { $0.issue == model.currentID ? $0 : nil } }

    /// Terminaste: queda en Leído, se averigua el que sigue y aparece nuestra pantalla final.
    private func finish() {
        MarvelReading.shared.finished(cvID: cvID, query: query)
        endedCV = cvID
        askedRating.insert(cvID) // "¿Qué te pareció?" ya está en la pantalla final
        openFailed = false
        let target = RateTarget(id: cvID, template: MarvelReading.shared.template(cvID: cvID, query: query))
        withAnimation(.easeOut(duration: 0.25)) { ending = target }
        loadAhead()
    }

    /// El que sigue, para la pantalla final. Si cerrás ahí, te espera en "Seguir leyendo".
    private func loadAhead() {
        ahead = .loading
        let (done, doneQuery, doneContext) = (cvID, query, context)
        Task {
            let upcoming = await MarvelNext.upcoming(after: done, query: doneQuery, context: doneContext)
            // La tapa exacta (en las listas solo está el nombre).
            var cover = upcoming?.next?.query.cover
            if cover == nil, let step = upcoming?.next {
                cover = await MarvelNext.exact(cvID: step.cvID, fallback: step.query)?.query.cover
            }
            if cvID == done {
                if let upcoming { ahead = .found(upcoming, cover: cover) } else { ahead = .nothing }
            }
            await MarvelReading.shared.queueNext(after: done, query: doneQuery, context: doneContext)
        }
    }

    /// Desde la pantalla final: abrir otro cómic (si no se puede, se avisa ahí mismo).
    private func openFromEnd(_ step: MarvelNext.Step?, context: ReadContext?) {
        guard let step, !resolvingNext else { return }
        openFailed = false
        Task {
            let opened = await open(step, context: context)
            if !opened { openFailed = true }
        }
    }

    /// "Volver al cómic": se saca nuestra pantalla y se vuelve a la última página.
    private func backToComic() {
        withAnimation(.easeOut(duration: 0.25)) { ending = nil }
        if currentPage?.ended == true { model.previousPage() }
    }

    /// Una sola vez por cómic: si ya apareció en la pantalla final, no vuelve a salir al pasar al siguiente.
    private func showRating(_ cv: Int, _ query: MarvelQuery) {
        guard !askedRating.contains(cv) else {
            // Ya lo puntuaste (o no) en la pantalla final: ahora se avisa a Metron.
            if endedCV == cv {
                endedCV = nil
                Task { await MetronSync.markRead(cvID: cv) }
            }
            return
        }
        askedRating.insert(cv)
        endedCV = nil // a Metron se le avisa al cerrar la hoja
        rateTarget = RateTarget(id: cv, template: MarvelReading.shared.template(cvID: cv, query: query))
    }

    /// "Seguir leyendo" muestra cuánto te falta también en los de Marvel.
    private func savePage() {
        guard let page = model.page, page.issue == links.id(forCV: cvID) else { return }
        if page.ended {
            // Llegaste al final: queda en Leído y nuestra pantalla tapa la de Marvel.
            if ending?.id != cvID { finish() }
            return
        }
        MarvelReading.shared.setPage(cvID: cvID, page: page.page, total: page.total)
    }

    /// Nuestra pantalla final, encima de la de Marvel.
    @ViewBuilder
    private var endLayer: some View {
        if revealed, let ending {
            MarvelEndView(template: ending.template, ahead: ahead, context: context,
                          busy: resolvingNext, failed: openFailed,
                          onOpen: { step, context in openFromEnd(step, context: context) },
                          onRetry: { loadAhead() },
                          onBack: { backToComic() },
                          onClose: { dismiss() })
                .id(ending.id)
                .transition(.opacity)
        }
    }

    /// La página, nuestros controles y la pantalla de espera (separado para que el compilador no tarde de más).
    private var screen: some View {
        ZStack(alignment: .top) {
            MarvelWebView(model: model, start: startURL,
                          autoQuery: links.id(forCV: cvID) == nil ? query : nil)
                .padding(.top, webTopInset)
                .ignoresSafeArea(edges: reading ? .all : .bottom)

            if reading {
                if night { nightFilter }
                // Con los controles a la vista, la página; en pantalla completa, la hora y la batería.
                MarvelReaderFooter(page: showPages && revealed && model.showChrome ? currentPage : nil, clock: showClock && !model.showChrome)
                if adjustingBrightness {
                    BrightnessIndicator(value: brightness)
                        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .bottomLeading)
                        .padding(.leading, 18)
                        .padding(.bottom, 24)
                        .allowsHitTesting(false)
                        .transition(.opacity)
                }
            }

            if revealed && (!reading || model.showChrome) {
                topBar.transition(.opacity)
            }

            if let message = model.loadError {
                MarvelErrorView(message: message, onRetry: { model.retry() }, onClose: { dismiss() })
                    .transition(.opacity)
                    .zIndex(2)
            }

            endLayer.zIndex(1)

            if !revealed {
                MarvelLoadingCover(query: query, status: coverStatus,
                                   onClose: { dismiss() },
                                   onShowPage: { stayRevealed = true; reveal() })
                    .transition(.opacity)
                    .zIndex(1)
            }
        }
        .background(Color.black.ignoresSafeArea())
        // Brillo como en nuestro lector: deslizar arriba o abajo en el rincón de abajo a la izquierda.
        .background {
            if reading && ending == nil {
                BrightnessCornerGesture(
                    onBegan: {
                        brightnessStart = brightnessOn ? brightness : Double(UIScreen.main.brightness)
                        hideBrightness?.cancel()
                        withAnimation(.easeOut(duration: 0.15)) { adjustingBrightness = true }
                    },
                    onChanged: { moved in
                        brightness = min(max(brightnessStart + Double(-moved / 260), 0.02), 1)
                        brightnessOn = true
                    },
                    onEnded: {
                        hideBrightness = Task {
                            try? await Task.sleep(for: .milliseconds(900))
                            if Task.isCancelled { return }
                            withAnimation(.easeOut(duration: 0.3)) { adjustingBrightness = false }
                        }
                    }
                )
            }
        }
        .statusBarHidden(revealed && reading && !model.showChrome)
        .onChange(of: model.page) { savePage() }
        .onChange(of: cvID) { savePage() }
    }

    /// Cuándo se saca (o se vuelve a poner) la pantalla de espera.
    private var revealing: some View {
        screen
        .onChange(of: model.currentID) { _, current in
            guard model.inViewer, let current else { return }
            if current == links.id(forCV: cvID) {
                // Abriste este cómic en el lector de Marvel: queda en "Seguir leyendo" de Inicio.
                MarvelReading.shared.opened(cvID: cvID, query: query, context: context)
                lastReadID = current
            } else if let last = lastReadID, last != current, last == links.id(forCV: cvID) {
                // Pasaste a otro número desde el lector de Marvel (por ejemplo, "leer el siguiente").
                // Si venías de una ruta, lista o arco, manda ese orden (no lo que sugiere Marvel).
                lastReadID = nil
                Task {
                    let handled = await goToNextInContext()
                    if !handled { await followNext(to: current) }
                }
            }
        }
        .onChange(of: reading) { _, now in
            if now, let current = model.currentID, current == links.id(forCV: cvID) {
                MarvelReading.shared.opened(cvID: cvID, query: query, context: context)
                lastReadID = current
            }
            // Al entrar al lector se ven los controles un momento y después se esconden.
            // Después quedan como los dejes: tocá el medio para mostrarlos u ocultarlos.
            model.showChrome = true
            if now && revealed { scheduleHideChrome() }
        }
        .task(id: "\(reading)|\(model.loading)") {
            // Llegó al lector y terminó de cargar: se saca la pantalla de espera.
            guard !revealed, reading, !model.loading else { return }
            try? await Task.sleep(for: .milliseconds(1200))
            if !Task.isCancelled, reading { reveal() }
        }
        .task(id: onLoginPage) {
            // Trabado en una página de inicio de sesión (por ejemplo, Google pide algo): se muestra para que termines vos.
            guard onLoginPage, !revealed else { return }
            try? await Task.sleep(for: .seconds(20))
            if !Task.isCancelled, onLoginPage, !revealed { stayRevealed = true; reveal() }
        }
        .onChange(of: onLoginPage) { _, now in
            // El lector pidió iniciar sesión: se vuelve a tapar mientras la app lo hace sola.
            if now && revealed && !stayRevealed { withAnimation(.easeOut(duration: 0.25)) { revealed = false } }
        }
        .task(id: model.pageURL) {
            // Después de iniciar sesión la página puede quedar en el inicio de Marvel: se vuelve al cómic.
            guard !revealed, model.auto != .searching, !reading, !onLoginPage, viewerReturns < 3,
                  let id = links.id(forCV: cvID), model.pageURL.contains("marvelcomicsapp.com"),
                  !model.pageURL.contains("/explore") else { return }
            try? await Task.sleep(for: .milliseconds(1500))
            guard !Task.isCancelled, !revealed, !reading, !onLoginPage else { return }
            viewerReturns += 1
            model.webView?.load(URLRequest(url: MarvelLinks.viewerURL(id)))
        }
        .task {
            // Por las dudas: si en un minuto no llegó a ningún lado, se muestra la página.
            try? await Task.sleep(for: .seconds(60))
            if !Task.isCancelled, !revealed { stayRevealed = true; reveal() }
        }
    }

    var body: some View {
        revealing
        .onChange(of: showTheirBars) { _, show in model.applyTheirBars(show) }
        .onChange(of: brightnessOn) { _, on in ReaderBrightness.apply(on, brightness) }
        .onChange(of: brightness) { _, value in ReaderBrightness.apply(brightnessOn, value) }
        .onChange(of: scenePhase) { _, phase in
            if phase == .active { ReaderBrightness.apply(brightnessOn, brightness) } else { ReaderBrightness.restore() }
        }
        .overlay(alignment: .bottom) { if revealed && ending == nil { banner.padding(14) } }
        .sheet(item: $rateTarget) { target in MarvelRateSheet(template: target.template) }
        .alert(SkipText.title(skipAsk?.skipped.count ?? 1),
               isPresented: Binding(get: { skipAsk != nil }, set: { if !$0 { skipAsk = nil } }),
               presenting: skipAsk) { upcoming in
            Button("Saltear") { Task { await skip(upcoming) } }
            Button(SkipText.again(upcoming.skipped.count)) { Task { await reread(upcoming) } }
        } message: { upcoming in
            Text(SkipText.message(upcoming))
        }
        .sheet(item: $markEditing) { item in
            MarvelMarkSheet(cvID: item.cvID, n: item.n, template: item.template)
        }
        .sheet(isPresented: $showMarks) {
            MarvelMarksList(cvID: cvID, template: MarvelReading.shared.template(cvID: cvID, query: query))
        }
        .preferredColorScheme(.dark)
        .onAppear {
            AppOrientation.readerOpened(keepAwake: true)
            RouteTrip.shared.readerOpened()
            ReaderBrightness.apply(brightnessOn, brightness)
            if links.id(forCV: cvID) == nil {
                // Todavía no sabemos su número: la app lo busca sola en Marvel Comics.
                // (Se copia el nombre también, por si hay que buscarlo a mano.)
                UIPasteboard.general.string = searchText
                model.query = query
                model.auto = .searching
            }
        }
        .onChange(of: model.foundID) { _, found in
            // Lo encontró: se guarda y se abre el lector.
            guard let found else { return }
            links.set(found, forCV: cvID)
            foundDismissed = false
            // Si ya se había rendido ("No lo encontré solo") y el resultado llegó tarde, ese aviso no va más.
            copiedNotice = false
            model.webView?.load(URLRequest(url: MarvelLinks.viewerURL(found)))
        }
        .onChange(of: model.auto) { _, state in
            if state == .notFound {
                copiedNotice = true
                stayRevealed = true
                reveal()
            }
        }
        .task(id: "\(model.auto == .searching)|\(model.pageURL)") {
            // Si en la página de resultados no aparece en 40 segundos, se pasa a buscar a mano.
            // (Mientras estás en "Get Started" o iniciando sesión en otra página, el reloj no corre.)
            guard model.auto == .searching, model.pageURL.contains("/explore") else { return }
            try? await Task.sleep(for: .seconds(40))
            if model.auto == .searching, model.pageURL.contains("/explore") { model.auto = .notFound }
        }
        .onDisappear {
            ReaderBrightness.restore()
            AppOrientation.readerClosed()
            RouteTrip.shared.readerClosed()
            // Lo terminaste y cerraste sin pasar al siguiente: también queda leído en tu colección de Metron.
            if let endedCV { Task { await MetronSync.markRead(cvID: endedCV) } }
        }
        .alert("Diagnóstico copiado", isPresented: $diagnosticsCopied) {
            Button("OK", role: .cancel) {}
        } message: {
            Text("Pegalo en el chat para revisar qué ve la app en esta página.")
        }
        .confirmationDialog("¿Cerrar la sesión de Marvel Comics en esta app?", isPresented: $showSignOut, titleVisibility: .visible) {
            Button("Cerrar sesión", role: .destructive) {
                Task {
                    await MarvelWebModel.signOut()
                    model.reload()
                }
            }
        }
    }

    /// Lugar para nuestra barra arriba de la página (leyendo o con la pantalla de espera, la página ocupa todo).
    private var webTopInset: CGFloat { (reading || !revealed) ? 0 : 52 }

    /// Una página de inicio de sesión (de Marvel, WEBTOON, Google, Disney…).
    private var onLoginPage: Bool {
        guard let url = URL(string: model.pageURL), let host = url.host?.lowercased() else { return false }
        if !host.hasSuffix("marvelcomicsapp.com") { return true }
        return url.absoluteString.range(of: "login|signin|sign-in|auth|oauth|account",
                                         options: [.regularExpression, .caseInsensitive]) != nil
    }

    /// Lo que dice la pantalla de espera.
    private var coverStatus: String {
        if onLoginPage { return "Iniciando sesión…" }
        if model.auto == .searching { return "Buscando en Marvel Comics…" }
        return "Abriendo el cómic…"
    }

    private func reveal() {
        guard !revealed else { return }
        withAnimation(.easeOut(duration: 0.35)) { revealed = true }
        if reading {
            model.showChrome = true
            scheduleHideChrome()
        }
    }

    /// "No es este": se olvida el número y se pasa a buscarlo a mano.
    private func notThisOne() {
        links.set(nil, forCV: cvID)
        if let wrong = model.foundID ?? model.currentID { model.rejected.insert(wrong) }
        model.foundID = nil
        model.auto = .notFound
        model.webView?.load(URLRequest(url: query.searchURL))
    }

    /// Pasaste a otro número en el lector de Marvel: si es el siguiente, el que terminaste pasa a "Leído"
    /// y el nuevo queda en "Seguir leyendo" (y su número de Marvel guardado).
    @MainActor
    private func followNext(to marvelID: Int) async {
        let previousCV = cvID
        let previousQuery = query
        resolvingNext = true
        let previousContext = context
        let next = await MarvelNext.identify(marvelID: marvelID, after: previousCV, query: previousQuery)
        // El siguiente sigue en la misma ruta, arco, serie o lista si también es parte.
        var nextContext: ReadContext?
        if let next, let previousContext,
           await MarvelReading.belongs(cvID: next.cvID, volumeID: next.query.volumeID, arcIDs: nil, to: previousContext) {
            nextContext = previousContext
        }
        resolvingNext = false
        // Si mientras tanto pasaste a otro, no se hace nada.
        guard model.currentID == marvelID, cvID == previousCV else { return }
        guard let next else {
            strayID = marvelID
            return
        }
        links.set(marvelID, forCV: next.cvID)
        MarvelReading.shared.finished(cvID: previousCV, query: previousQuery)
        // Como al terminar tus archivos: estrellas, manitos y comentario del que terminaste.
        showRating(previousCV, previousQuery)
        MarvelReading.shared.moved(from: previousCV, to: next.cvID)
        ending = nil
        cvID = next.cvID
        query = next.query
        context = nextContext
        lastReadID = marvelID
        strayID = nil
        foundDismissed = true
        MarvelReading.shared.opened(cvID: next.cvID, query: next.query, context: nextContext)
        withAnimation(.easeOut(duration: 0.3)) {
            nextNotice = NextNotice(title: next.query.title, previousCV: previousCV, previousQuery: previousQuery,
                                    previousContext: previousContext, marvelID: marvelID)
        }
    }

    /// El siguiente de la ruta, lista o arco desde donde abriste el cómic: el que terminaste pasa a "Leído"
    /// (con "¿Qué te pareció?") y se abre el siguiente de ese orden; si su número de Marvel no está guardado,
    /// se busca. Devuelve false si no hay orden que seguir (entonces vale lo que ofrece Marvel).
    @MainActor
    private func goToNextInContext() async -> Bool {
        guard let context, context.kind != .series else { return false }
        let previousCV = cvID
        resolvingNext = true
        let upcoming = await MarvelNext.upcoming(after: previousCV, query: query, context: context)
        resolvingNext = false
        // Un arco sin orden de lectura: manda el siguiente de Marvel.
        guard let upcoming, upcoming.context == context, cvID == previousCV else { return false }
        // Los que siguen ya los leíste: se pregunta si saltearlos o volver a leerlos.
        if !upcoming.skipped.isEmpty {
            skipAsk = upcoming
            return true
        }
        guard let next = upcoming.next else { return false }
        return await open(next, context: context)
    }

    /// "Volver a leerlos": no se saltean más hasta que los termines, y se abre el primero.
    private func reread(_ upcoming: MarvelNext.Upcoming) async {
        RereadPlan.shared.add(upcoming.skipped)
        if let first = upcoming.first { _ = await open(first, context: upcoming.context) }
    }

    /// "Saltear": el primero sin leer; si no queda ninguno, se sigue con el que abrió Marvel.
    private func skip(_ upcoming: MarvelNext.Upcoming) async {
        if let next = upcoming.next {
            _ = await open(next, context: upcoming.context)
        } else if let current = model.currentID, current != links.id(forCV: cvID) {
            await followNext(to: current)
        }
    }

    /// Abre otro cómic en esta misma pantalla (el siguiente de la ruta, lista, arco o serie).
    private func open(_ step: MarvelNext.Step, context: ReadContext?) async -> Bool {
        let previousCV = cvID
        let previousQuery = query
        resolvingNext = true
        let target = await MarvelNext.exact(cvID: step.cvID, fallback: step.query)
        resolvingNext = false
        guard let target, cvID == previousCV else { return false }
        // Se tapa la página mientras se abre (o se busca) el siguiente.
        stayRevealed = false
        withAnimation(.easeOut(duration: 0.25)) {
            revealed = false
            ending = nil
        }
        MarvelReading.shared.finished(cvID: previousCV, query: previousQuery)
        showRating(previousCV, previousQuery)
        MarvelReading.shared.moved(from: previousCV, to: target.cvID)
        cvID = target.cvID
        query = target.query
        self.context = context
        strayID = nil
        foundDismissed = true
        viewerReturns = 0
        // Ya queda en "Seguir leyendo" (aunque haya que buscarlo a mano).
        MarvelReading.shared.opened(cvID: target.cvID, query: target.query, context: context)
        withAnimation(.easeOut(duration: 0.3)) {
            nextNotice = NextNotice(title: target.query.title, previousCV: previousCV, previousQuery: previousQuery,
                                    previousContext: context, marvelID: nil)
        }
        if let saved = links.id(forCV: target.cvID) {
            model.webView?.load(URLRequest(url: MarvelLinks.viewerURL(saved)))
        } else {
            UIPasteboard.general.string = target.query.text
            copiedNotice = false
            model.search(for: target.query)
        }
        return true
    }

    /// "No es este" en el aviso del siguiente: se olvida esa unión y vuelve el anterior a "Seguir leyendo".
    @MainActor
    private func undoNext(_ notice: NextNotice) {
        links.set(nil, forCV: cvID)
        MarvelReading.shared.remove(cvID)
        cvID = notice.previousCV
        query = notice.previousQuery
        context = notice.previousContext
        MarvelReading.shared.opened(cvID: cvID, query: query, context: context)
        strayID = notice.marvelID
        withAnimation(.easeOut(duration: 0.3)) { nextNotice = nil }
    }

    /// Saca una foto de lo que se ve en el lector y abre la hoja para la nota.
    private func saveBookmark() {
        guard let web = model.webView else { return }
        let current = cvID
        let template = MarvelReading.shared.template(cvID: current, query: query)
        web.captureVisible { image in
            guard let image, let mark = MarvelBookmarks.shared.add(image, cvID: current) else { return }
            markEditing = MarkEditing(cvID: current, n: mark.n, template: template)
        }
    }

    private var startURL: URL {
        if let id = links.id(forCV: cvID) { return MarvelLinks.viewerURL(id) }
        return query.searchURL
    }

    @ViewBuilder
    private var topBar: some View {
        if reading { readerBar } else { browseBar }
    }

    /// En el lector: casi igual a la barra de nuestro lector (LocalReader.swift): ✕, título, marcador,
    /// Smart Panel, candado de giro, páginas guardadas y ⚙︎ con el resto de las opciones.
    private var readerBar: some View {
        HStack(spacing: 10) {
            Button { dismiss() } label: { readerIcon("xmark") }
                .accessibilityLabel("Cerrar lector")
            Text(query.title)
                .font(.system(size: 15, weight: .bold))
                .lineLimit(1)
                .minimumScaleFactor(0.8)
                .frame(maxWidth: .infinity)
            if model.loading { ProgressView().tint(.white) }
            // Marcador: guarda una captura de esta página para sumarla a tu comentario (MarvelBookmarks.swift).
            Button { saveBookmark() } label: { readerIcon("bookmark") }
                .accessibilityLabel("Guardar esta página")
            // Smart Panel de Marvel: leer viñeta por viñeta.
            Button { model.toggleSmartPanel() } label: { readerIcon("rectangle.split.2x2") }
                .accessibilityLabel("Viñeta por viñeta (Smart Panel)")
            Button {
                rotationLocked.toggle()
                AppOrientation.lockRotation(rotationLocked)
            } label: {
                readerIcon(rotationLocked ? "lock.rotation" : "lock.rotation.open", tint: rotationLocked ? Theme.magenta : .white)
            }
            .accessibilityLabel(rotationLocked ? "Destrabar el giro" : "Trabar el giro")
            Button { showMarks = true } label: { readerIcon("list.bullet") }
                .accessibilityLabel("Páginas guardadas")
            Menu { menuItems } label: { readerIcon("gearshape") }
                .accessibilityLabel("Opciones de lectura")
        }
        .foregroundStyle(.white)
        .padding(.horizontal, 14)
        .padding(.top, 10)
        .padding(.bottom, 24)
        .background(LinearGradient(colors: [.black.opacity(AppearanceSettings.shared.modern ? 0.55 : 0.85), .clear],
                                   startPoint: .top, endPoint: .bottom).ignoresSafeArea(edges: .top))
    }

    private func readerIcon(_ name: String, tint: Color = .white) -> some View {
        Image(systemName: name)
            .font(.system(size: 16, weight: .bold))
            .foregroundStyle(tint)
            .frame(width: 40, height: 36)
            .readerButtonBackground()
    }

    /// Fuera del lector (buscando o iniciando sesión): ✕, atrás y opciones.
    private var browseBar: some View {
        HStack(spacing: 2) {
            Button { dismiss() } label: {
                Image(systemName: "xmark").font(.system(size: 16, weight: .bold)).frame(width: 44, height: 44)
            }
            .accessibilityLabel("Cerrar")
            Button { model.goBack() } label: {
                Image(systemName: "chevron.left").font(.system(size: 16, weight: .bold)).frame(width: 44, height: 44)
            }
            .disabled(!model.canGoBack)
            .accessibilityLabel("Atrás")
            Spacer(minLength: 0)
            if model.loading { ProgressView().tint(.white) }
            Menu { menuItems } label: {
                Image(systemName: "ellipsis.circle").font(.system(size: 18, weight: .semibold)).frame(width: 44, height: 44)
            }
            .accessibilityLabel("Más opciones")
        }
        .foregroundStyle(.white)
        .padding(.horizontal, 4)
        .background(Color.black.ignoresSafeArea(edges: .top))
    }

    @ViewBuilder
    private var menuItems: some View {
        if reading {
            Button { model.toggleZoom() } label: { Label("Zoom", systemImage: "plus.magnifyingglass") }
            Toggle(isOn: $night) { Label("Modo nocturno", systemImage: "moon") }
            Toggle(isOn: $showPages) { Label("Número de página", systemImage: "number") }
            Toggle(isOn: $showClock) { Label("Hora y batería", systemImage: "clock") }
            if brightnessOn {
                Button { brightnessOn = false } label: { Label("Volver al brillo del iPhone", systemImage: "sun.max") }
            }
            Toggle(isOn: $showTheirBars) { Label("Barras de Marvel", systemImage: "rectangle.topthird.inset.filled") }
            // Por si la app no se da cuenta sola de que llegaste al final.
            Button { finish() } label: { Label("Ya lo terminé", systemImage: "checkmark.circle") }
            if let context, context.kind != .series {
                // Terminar este y pasar al siguiente de la ruta, lista o arco (sin esperar el final de Marvel).
                Button {
                    lastReadID = nil
                    Task { _ = await goToNextInContext() }
                } label: {
                    Label("Siguiente en \(context.name)", systemImage: "arrow.forward.circle")
                }
            }
        }
        Button { model.reload() } label: { Label("Recargar", systemImage: "arrow.clockwise") }
        if let id = model.currentID {
            Button { MarvelLinks.openInApp(id) } label: {
                Label("Abrir en la app de Marvel", systemImage: "arrow.up.forward.app")
            }
            Button { UIApplication.shared.open(MarvelLinks.issueURL(id)) } label: {
                Label("Abrir en Safari", systemImage: "safari")
            }
        }
        if links.id(forCV: cvID) != nil {
            Button { notThisOne() } label: {
                Label("No es este cómic: buscar a mano", systemImage: "magnifyingglass")
            }
            Button(role: .destructive) { links.set(nil, forCV: cvID) } label: {
                Label("Olvidar el link de este cómic", systemImage: "link.badge.plus")
            }
        }
        Button {
            // Lo que ve la app en esta página, para pegarlo en el chat si algo se traba.
            // También los nombres de las cookies de la sesión (nunca su contenido).
            model.webView?.evaluateJavaScript(MarvelScripts.diagnostics) { result, _ in
                let page = (result as? String) ?? "Sin datos de la página"
                Task { @MainActor in
                    let cookies = await MarvelSessionKeeper.describe(WKWebsiteDataStore.default().httpCookieStore)
                    UIPasteboard.general.string = page + "\n\nSesión guardada:\n" + cookies.joined(separator: "\n")
                    diagnosticsCopied = true
                }
            }
        } label: {
            Label("Copiar diagnóstico", systemImage: "stethoscope")
        }
        Button(role: .destructive) { showSignOut = true } label: {
            Label("Cerrar sesión de Marvel", systemImage: "rectangle.portrait.and.arrow.right")
        }
    }

    /// Modo nocturno: luz más cálida y tenue encima (igual que nuestro lector).
    private var nightFilter: some View {
        ZStack {
            Color(red: 1, green: 0.55, blue: 0.15).opacity(warmth * 0.35).blendMode(.multiply)
            Color.black.opacity(dim * 0.8)
        }
        .ignoresSafeArea()
        .allowsHitTesting(false)
    }

    /// Se esconden solos una sola vez, al abrir el cómic. Si tocás el medio antes, quedan como los dejaste.
    private func scheduleHideChrome() {
        hideChrome?.cancel()
        let token = model.chromeTaps
        hideChrome = Task {
            try? await Task.sleep(for: .milliseconds(2500))
            if Task.isCancelled || model.chromeTaps != token { return }
            withAnimation(.easeOut(duration: 0.25)) { model.showChrome = false }
        }
    }

    @ViewBuilder
    private var banner: some View {
        if let notice = nextNotice {
            HStack(spacing: 10) {
                Image(systemName: "arrow.forward.circle.fill").foregroundStyle(Theme.magenta)
                Text(notice.marvelID == nil && notice.previousContext != nil
                     ? "Siguiente en \(notice.previousContext?.name ?? "tu orden"): \(notice.title)"
                     : "Seguís con \(notice.title)")
                    .font(.footnote.weight(.semibold))
                    .lineLimit(2)
                Spacer(minLength: 4)
                if notice.marvelID != nil {
                    Button("No es este") { undoNext(notice) }
                        .font(.footnote.weight(.bold))
                        .frame(minHeight: 44)
                }
                Button { withAnimation(.easeOut(duration: 0.3)) { nextNotice = nil } } label: {
                    Image(systemName: "xmark").frame(width: 44, height: 44)
                }
                .accessibilityLabel("Cerrar aviso")
            }
            .foregroundStyle(.white)
            .padding(.leading, 12)
            .padding(.vertical, 2)
            .background(.ultraThinMaterial, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
            .transition(.move(edge: .bottom).combined(with: .opacity))
            .task(id: notice.title) {
                try? await Task.sleep(for: .seconds(6))
                if !Task.isCancelled { withAnimation(.easeOut(duration: 0.3)) { nextNotice = nil } }
            }
        } else if model.auto == .searching {
            HStack(spacing: 10) {
                ProgressView().tint(.white)
                Text("Buscando \"\(searchText)\" en Marvel Comics…")
                    .font(.footnote.weight(.semibold))
                Spacer(minLength: 4)
                Button("A mano") { model.auto = .notFound }
                    .font(.footnote.weight(.bold))
            }
            .foregroundStyle(.white)
            .padding(12)
            .background(.ultraThinMaterial, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
        } else if case .found(let title) = model.auto, !foundDismissed {
            HStack(spacing: 10) {
                Image(systemName: "checkmark.circle.fill").foregroundStyle(Theme.magenta)
                Text("Encontré y guardé: \(title)")
                    .font(.footnote.weight(.semibold))
                    .lineLimit(2)
                Spacer(minLength: 4)
                Button("No es este") { notThisOne() }
                    .font(.footnote.weight(.bold))
                    .frame(minHeight: 44)
                Button { foundDismissed = true } label: {
                    Image(systemName: "xmark").frame(width: 44, height: 44)
                }
                .accessibilityLabel("Cerrar aviso")
            }
            .foregroundStyle(.white)
            .padding(.leading, 12)
            .padding(.vertical, 2)
            .background(.ultraThinMaterial, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
            .task {
                // Se va solo a los 6 segundos para no tapar la página ("No es este" sigue en el menú ⋯).
                try? await Task.sleep(for: .seconds(6))
                if !Task.isCancelled { withAnimation(.easeOut(duration: 0.3)) { foundDismissed = true } }
            }
        } else if let current = model.currentID, !resolvingNext, current != strayID,
                  !(model.inViewer && current == links.id(forCV: cvID)) {
            let isSaved = current == links.id(forCV: cvID)
            // Abriste un cómic en Marvel Comics: ¿es este? Al guardarlo, el botón de la ficha abre directo la app.
            HStack(spacing: 10) {
                Text(isSaved ? "Guardado ✓ \(searchText)" : "¿Es \(searchText)?")
                    .font(.subheadline.weight(.semibold))
                    .lineLimit(2)
                Spacer(minLength: 8)
                if isSaved {
                    Button("Leer en la app") { MarvelLinks.openInApp(current) }
                        .font(.subheadline.weight(.bold))
                        .padding(.horizontal, 14)
                        .padding(.vertical, 8)
                        .background(Theme.magenta, in: Capsule())
                        .foregroundStyle(Theme.onAccent)
                } else {
                    Button("Guardar") {
                        links.set(current, forCV: cvID)
                        copiedNotice = false
                    }
                    .font(.subheadline.weight(.bold))
                    .padding(.horizontal, 14)
                    .padding(.vertical, 8)
                    .background(Theme.magenta, in: Capsule())
                    .foregroundStyle(Theme.onAccent)
                }
            }
            .padding(12)
            .background(.ultraThinMaterial, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
            .transition(.move(edge: .bottom).combined(with: .opacity))
        } else if copiedNotice {
            HStack(spacing: 10) {
                Image(systemName: "doc.on.clipboard")
                Text("No lo encontré solo. Copié \"\(searchText)\": pegalo en el buscador (la lupa de arriba) y abrí el cómic.")
                    .font(.footnote)
                Spacer(minLength: 4)
                Button { copiedNotice = false } label: { Image(systemName: "xmark") }
                    .accessibilityLabel("Cerrar aviso")
            }
            .foregroundStyle(.white)
            .padding(12)
            .background(.ultraThinMaterial, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
        }
    }
}

/// Lo que sigue, para la pantalla final.
private enum MarvelAhead {
    case loading
    case found(MarvelNext.Upcoming, cover: URL?)
    case nothing
}

/// Nuestra pantalla final para los cómics de Marvel: tapa la de Marvel, que solo mira la serie (en el último número
/// dice "You're all caught up!" y no deja seguir). Acá sigue la ruta, la lista, el arco o la serie de donde venías.
private struct MarvelEndView: View {
    let template: RealLibrary.Entry
    let ahead: MarvelAhead
    let context: ReadContext?
    /// Abriendo el siguiente.
    let busy: Bool
    let failed: Bool
    let onOpen: (MarvelNext.Step?, ReadContext?) -> Void
    let onRetry: () -> Void
    let onBack: () -> Void
    let onClose: () -> Void
    /// Venías tocando para pasar de página: el primer instante no se puede tocar nada (para no abrir el siguiente sin querer).
    @State private var ready = false

    private var modern: Bool { AppearanceSettings.shared.modern }
    private var cover: URL? { template.coverURL.flatMap { URL(string: $0) } }

    var body: some View {
        ScrollView {
            VStack(spacing: 16) {
                header
                points
                // Primero, cómo seguir (se ve sin deslizar); después, "¿Qué te pareció?".
                upNext
                if failed {
                    Text("No se pudo abrir el siguiente. Fijate si hay internet y probá de nuevo.")
                        .font(.footnote)
                        .multilineTextAlignment(.center)
                        .foregroundStyle(.white.opacity(0.8))
                }
                RateCard(template: template)
                Button(action: onBack) {
                    Text("Volver al cómic")
                        .font(.subheadline.weight(.semibold))
                        .frame(maxWidth: .infinity, minHeight: 46)
                        .readerButtonBackground()
                }
                Button(action: onClose) {
                    Text("Cerrar")
                        .font(.subheadline.weight(.semibold))
                        .frame(maxWidth: .infinity, minHeight: 46)
                        .overlay(Capsule().stroke(.white.opacity(0.3)))
                }
            }
            .buttonStyle(.plain)
            .foregroundStyle(.white)
            .frame(maxWidth: 400)
            .padding(.horizontal, 20)
            .padding(.vertical, 28)
            .frame(maxWidth: .infinity)
        }
        .scrollIndicators(.hidden)
        .background {
            Color.black
                .overlay {
                    // Con el estilo moderno, de fondo la tapa del que terminaste, difuminada.
                    if modern {
                        RemoteCover(url: cover)
                            .scaleEffect(1.5)
                            .blur(radius: 50)
                            .opacity(0.45)
                    }
                }
                .clipped()
                .ignoresSafeArea()
        }
        .overlay { if !ready { Color.clear.contentShape(Rectangle()).ignoresSafeArea() } }
        .task {
            try? await Task.sleep(for: .milliseconds(600))
            ready = true
        }
        .accessibilityAddTraits(.isModal)
    }

    private var header: some View {
        HStack(spacing: 16) {
            RemoteCover(url: cover).frame(width: 92)
            VStack(alignment: .leading, spacing: 4) {
                Label("Terminaste", systemImage: "checkmark.seal.fill")
                    .font(.headline)
                    .foregroundStyle(Theme.magenta)
                Text(template.title)
                    .font(.title2.weight(.black).width(Theme.titleWidth))
                    .fixedSize(horizontal: false, vertical: true)
                Text("Quedó guardado como leído.")
                    .font(.footnote)
                    .foregroundStyle(.white.opacity(0.7))
            }
            Spacer(minLength: 0)
        }
        .accessibilityElement(children: .combine)
    }

    /// Lo que sumaste en tus rutas (releer no suma).
    @ViewBuilder
    private var points: some View {
        if !RouteTrip.shared.hadRead([template.id]), let reward = GuideProgress.shared.reward(for: [template.id]) {
            Label("+\(reward.points) puntos · Ruta \(reward.routes.joined(separator: " y "))", systemImage: "star.circle.fill")
                .font(.subheadline.weight(.heavy))
                .foregroundStyle(Color(hex: 0x121419))
                .padding(.horizontal, 14)
                .padding(.vertical, 8)
                .background(Color(hex: 0xFFD400), in: Capsule())
        }
    }

    @ViewBuilder
    private var upNext: some View {
        switch ahead {
        case .loading:
            HStack(spacing: 10) {
                ProgressView().tint(.white)
                Text("Buscando el que sigue…").font(.subheadline)
            }
            .frame(minHeight: 60)
        case .nothing:
            VStack(spacing: 8) {
                Text("No encontré otro cómic para seguir\(context.map { " en \($0.name)" } ?? "").")
                    .font(.subheadline)
                    .multilineTextAlignment(.center)
                    .foregroundStyle(.white.opacity(0.8))
                Button("Buscar de nuevo", action: onRetry)
                    .font(.subheadline.weight(.bold))
                    .foregroundStyle(Theme.magenta)
                    .frame(minHeight: 44)
            }
        case .found(let upcoming, let nextCover):
            if !upcoming.skipped.isEmpty {
                // Los que siguen ya los leíste: se saltean o se vuelven a leer.
                SkipCard(skipped: upcoming.skipped, nextTitle: upcoming.next?.query.title) {
                    onOpen(upcoming.next, upcoming.context)
                } onAgain: {
                    RereadPlan.shared.add(upcoming.skipped)
                    onOpen(upcoming.first, upcoming.context)
                }
                .disabled(busy)
                if busy { ProgressView().tint(.white) }
            } else if let next = upcoming.next {
                nextButton(next, cover: nextCover, context: upcoming.context)
                if RereadPlan.shared.issues.contains(next.cvID) {
                    RereadingNote(color: .white.opacity(0.8))
                }
            }
        }
    }

    private func nextButton(_ next: MarvelNext.Step, cover: URL?, context: ReadContext?) -> some View {
        Button { onOpen(next, context) } label: {
            HStack(spacing: 14) {
                RemoteCover(url: cover).frame(width: 60)
                VStack(alignment: .leading, spacing: 3) {
                    Text("Leer el siguiente")
                        .font(.headline.weight(.heavy))
                    Text(next.query.title)
                        .font(.subheadline.weight(.semibold))
                        .lineLimit(4)
                    if let context {
                        Text(context.label)
                            .font(.caption)
                            .opacity(0.85)
                            .lineLimit(1)
                    }
                }
                .multilineTextAlignment(.leading)
                Spacer(minLength: 0)
                if busy {
                    ProgressView().tint(Theme.onAccent)
                } else {
                    Image(systemName: "arrow.right.circle.fill").font(.title2)
                }
            }
            .foregroundStyle(Theme.onAccent)
            .padding(12)
            .modifier(NextButtonBackground(modern: modern))
        }
        .buttonStyle(CardPressStyle())
        .disabled(busy)
    }
}

/// "¿Qué te pareció?" del cómic que terminaste en Marvel Comics (sale al pasar al siguiente sin haber visto la pantalla final).
/// Al cerrarla, se marca como leído en tu colección de Metron (con tus estrellas), como con tus archivos.
private struct MarvelRateSheet: View {
    let template: RealLibrary.Entry
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 16) {
                    HStack(spacing: 14) {
                        RemoteCover(url: template.coverURL.flatMap { URL(string: $0) })
                            .frame(width: 64)
                        VStack(alignment: .leading, spacing: 4) {
                            Text("Terminaste")
                                .font(.subheadline)
                                .foregroundStyle(Theme.ink2)
                            Text(template.title)
                                .font(.title3.weight(.bold))
                                .foregroundStyle(Theme.ink)
                                .fixedSize(horizontal: false, vertical: true)
                        }
                        Spacer(minLength: 0)
                    }
                    .accessibilityElement(children: .combine)
                    RateCard(template: template)
                        .frame(maxWidth: .infinity, alignment: .leading)
                }
                .padding(18)
            }
            .background(Theme.paper)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button("Listo") { dismiss() }
                }
            }
        }
        .presentationDetents([.medium, .large])
        .onDisappear {
            let cv = template.id
            Task { await MetronSync.markRead(cvID: cv) }
        }
    }
}

/// Cuando la página no carga (por ejemplo, sin internet): qué pasó y botones para reintentar o cerrar.
private struct MarvelErrorView: View {
    let message: String
    let onRetry: () -> Void
    let onClose: () -> Void

    var body: some View {
        VStack(spacing: 16) {
            Image(systemName: "wifi.exclamationmark")
                .font(.system(.largeTitle))
                .foregroundStyle(.white.opacity(0.7))
                .accessibilityHidden(true)
            Text("No se pudo abrir Marvel Comics")
                .font(.title3.weight(.bold))
                .multilineTextAlignment(.center)
            Text(message)
                .font(.subheadline)
                .foregroundStyle(.white.opacity(0.75))
                .multilineTextAlignment(.center)
            Button(action: onRetry) {
                Label("Reintentar", systemImage: "arrow.clockwise")
                    .font(.body.weight(.heavy))
                    .frame(maxWidth: 260)
                    .padding(13)
                    .detailButtonBackground(.accent)
            }
            .buttonStyle(.plain)
            .padding(.top, 6)
            Button("Cerrar", action: onClose)
                .font(.subheadline.weight(.semibold))
                .frame(minHeight: 44)
        }
        .foregroundStyle(.white)
        .padding(32)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(Color.black.ignoresSafeArea())
    }
}

/// Pantalla de espera: tapa la página de Marvel mientras la app busca el cómic e inicia sesión sola.
private struct MarvelLoadingCover: View {
    let query: MarvelQuery
    let status: String
    let onClose: () -> Void
    let onShowPage: () -> Void

    var body: some View {
        ZStack {
            // La tapa difuminada de fondo (en un overlay, así no agranda la pantalla).
            Color.black
                .overlay {
                    if query.cover != nil {
                        RemoteCover(url: query.cover)
                            .frame(width: 520)
                            .blur(radius: 50)
                            .opacity(0.45)
                    }
                }
                .overlay {
                    LinearGradient(colors: [.black.opacity(0.2), .black.opacity(0.85)], startPoint: .top, endPoint: .bottom)
                }
                .clipped()
                .ignoresSafeArea()
                .allowsHitTesting(false)
                .accessibilityHidden(true)

            VStack(spacing: 18) {
                Group {
                    if query.cover != nil {
                        RemoteCover(url: query.cover)
                    } else {
                        RoundedRectangle(cornerRadius: 10).fill(.white.opacity(0.08))
                            .aspectRatio(2 / 3, contentMode: .fit)
                            .overlay(Image(systemName: "book.closed").font(.largeTitle).foregroundStyle(.white.opacity(0.5)))
                    }
                }
                .frame(width: 150)
                .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
                .shadow(color: .black.opacity(0.6), radius: 24, y: 12)
                .accessibilityHidden(true)

                Text(query.title)
                    .font(.title3.weight(.bold))
                    .multilineTextAlignment(.center)
                    .lineLimit(3)

                HStack(spacing: 10) {
                    ProgressView().tint(.white)
                    Text(status)
                        .font(.subheadline)
                        .foregroundStyle(.white.opacity(0.75))
                        .contentTransition(.opacity)
                        .animation(.easeOut(duration: 0.25), value: status)
                }
            }
            .padding(.horizontal, 32)
            .accessibilityElement(children: .combine)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .overlay(alignment: .topLeading) {
            Button(action: onClose) {
                Image(systemName: "xmark")
                    .font(.headline)
                    .frame(width: 44, height: 44)
                    .background(.ultraThinMaterial, in: Circle())
            }
            .accessibilityLabel("Cerrar")
            .padding(.leading, 12)
            .padding(.top, 6)
        }
        .overlay(alignment: .bottom) {
            // Por si querés ver qué está haciendo (o terminar vos el inicio de sesión).
            Button("Ver la página", action: onShowPage)
                .font(.footnote.weight(.semibold))
                .foregroundStyle(.white.opacity(0.8))
                .padding(.horizontal, 18)
                .frame(minHeight: 44)
                .background(.ultraThinMaterial, in: Capsule())
                .padding(.bottom, 20)
        }
        .foregroundStyle(.white)
    }
}

/// Estado de la página: si está cargando, si se puede volver y en qué cómic estás.
@MainActor
@Observable
final class MarvelWebModel {
    var loading = false
    var canGoBack = false
    /// Número de Marvel Comics del cómic abierto (nil si no estás en un cómic).
    var currentID: Int?
    /// Estás en el lector (…/viewer/N), no en la página del cómic.
    var inViewer = false
    /// En qué página vas (lo dice el lector de Marvel).
    var page: MarvelPage?
    weak var webView: WKWebView?

    /// Dirección actual de la página (para el reloj de la búsqueda).
    var pageURL = ""
    /// Búsqueda automática del cómic (la primera vez).
    enum AutoSearch: Equatable { case off, searching, found(String), notFound }
    var auto: AutoSearch = .off
    var query: MarvelQuery?
    /// Número que encontró la búsqueda automática.
    var foundID: Int?
    /// Los que dijiste "No es este" (no se vuelven a elegir solos).
    var rejected: Set<Int> = []

    /// La página no se pudo cargar (sin internet, etc.): el mensaje para mostrar y qué dirección reintentar.
    var loadError: String?
    var failedURL: URL?

    /// Reintentar después de un error de carga.
    func retry() {
        loadError = nil
        if let failedURL { webView?.load(URLRequest(url: failedURL)) } else { webView?.reload() }
    }

    /// Controles de nuestra app a la vista (al abrir el cómic se esconden solos una vez; después, tocando el medio).
    var showChrome = true
    /// Cuántas veces tocaste el medio (si tocaste, no se esconden solos).
    var chromeTaps = 0

    /// Mostrar las barras del lector de Marvel (UserDefaults). De entrada se esconden.
    static let showTheirBarsKey = "marvel.showTheirBars"
    func applyTheirBars(_ show: Bool) {
        webView?.evaluateJavaScript(MarvelScripts.setBars(show), in: nil, in: .defaultClient) { _ in }
    }

    func goBack() { webView?.goBack() }

    /// El lector de Marvel responde a teclas (como en la computadora): → siguiente, ← anterior, S Smart Panel, Z zoom.
    private func sendKey(_ key: String, code: String, keyCode: Int) {
        let js = "window.dispatchEvent(new KeyboardEvent('keydown',{key:'\(key)',code:'\(code)',keyCode:\(keyCode),which:\(keyCode),bubbles:true,cancelable:true}));"
        webView?.evaluateJavaScript(js) { _, _ in }
    }
    func nextPage() { sendKey("ArrowRight", code: "ArrowRight", keyCode: 39) }
    func previousPage() { sendKey("ArrowLeft", code: "ArrowLeft", keyCode: 37) }
    func toggleSmartPanel() { sendKey("s", code: "KeyS", keyCode: 83) }
    func toggleZoom() { sendKey("z", code: "KeyZ", keyCode: 90) }
    func reload() { webView?.reload() }

    /// Buscar otro cómic en esta misma página (por ejemplo, el siguiente de la ruta): se cambia la búsqueda
    /// automática por la de este cómic y se abre su búsqueda en Marvel Comics.
    func search(for query: MarvelQuery) {
        guard let webView else { return }
        let controller = webView.configuration.userContentController
        controller.removeAllUserScripts()
        for script in MarvelWebView.scripts(autoQuery: query) { controller.addUserScript(script) }
        self.query = query
        foundID = nil
        rejected = []
        auto = .searching
        webView.load(URLRequest(url: query.searchURL))
    }

    /// Borra la sesión y lo guardado de Marvel Comics (solo de esa página).
    static func signOut() async {
        let store = WKWebsiteDataStore.default()
        let types = WKWebsiteDataStore.allWebsiteDataTypes()
        let records = await store.dataRecords(ofTypes: types)
        let marvel = records.filter { $0.displayName.lowercased().contains("marvelcomicsapp") }
        await store.removeData(ofTypes: types, for: marvel)
        MarvelSessionKeeper.forget()
    }
}

/// Mantiene iniciada la sesión de Marvel Comics aunque cierres la app.
/// La página guarda tu sesión en cookies "de sesión" (se borran al cerrar la app, por eso pedía iniciar sesión cada vez).
/// Acá se hacen dos cosas, solo en este iPhone:
/// 1. Las cookies de sesión de Marvel Comics / WEBTOON / Disney se vuelven a guardar con vencimiento de 30 días.
/// 2. Se guarda una copia en el llavero, y al abrir se devuelven las que falten (por si el navegador no las guardó).
/// Si Marvel cierra la sesión, la página borra la cookie y la copia se actualiza sin ella. Nada se manda a ningún lado.
@MainActor
final class MarvelSessionKeeper: NSObject, WKHTTPCookieStoreObserver {
    static let shared = MarvelSessionKeeper()
    private var attached = false
    private weak var store: WKHTTPCookieStore?
    private static let service = "ComicUnlimited.marvel"
    private static let account = "session-cookies"
    /// Cuándo se guardó la copia por última vez (para el diagnóstico).
    private(set) var lastBackup: Date?

    /// Es de Marvel Comics, WEBTOON o Disney (las páginas de la cuenta de Marvel).
    static func isOurs(_ cookie: HTTPCookie) -> Bool {
        let domain = cookie.domain.hasPrefix(".") ? String(cookie.domain.dropFirst()) : cookie.domain
        return MarvelScripts.isLoginHost(domain)
    }

    func attach(_ store: WKHTTPCookieStore) {
        self.store = store
        if !attached {
            attached = true
            store.add(self)
            // Al salir de la app se guarda lo último.
            NotificationCenter.default.addObserver(self, selector: #selector(appWillResign),
                                                   name: UIApplication.willResignActiveNotification, object: nil)
        }
    }

    @objc private func appWillResign() {
        guard let store else { return }
        Task { await keep(store) }
    }

    nonisolated func cookiesDidChange(in cookieStore: WKHTTPCookieStore) {
        Task { @MainActor in await self.keep(cookieStore) }
    }

    /// Antes de abrir la página: devuelve las cookies guardadas que falten.
    func restore(into store: WKHTTPCookieStore) async {
        let current = await store.allCookies()
        let have = Set(current.map { "\($0.name)|\($0.domain)" })
        for saved in Self.readBackup() where !have.contains("\(saved.name)|\(saved.domain)") {
            if let cookie = saved.cookie { await store.setCookie(cookie) }
        }
    }

    /// Las de sesión pasan a durar 30 días, y se actualiza la copia.
    func keep(_ store: WKHTTPCookieStore) async {
        let cookies = await store.allCookies().filter(Self.isOurs)
        var kept: [SavedCookie] = []
        for cookie in cookies {
            if cookie.isSessionOnly {
                var props = cookie.properties ?? [:]
                props.removeValue(forKey: .discard)
                props.removeValue(forKey: .maximumAge)
                props[.expires] = Date().addingTimeInterval(30 * 24 * 3600)
                if let lasting = HTTPCookie(properties: props) {
                    await store.setCookie(lasting)
                    kept.append(SavedCookie(lasting))
                    continue
                }
            }
            kept.append(SavedCookie(cookie))
        }
        Self.writeBackup(kept)
        lastBackup = Date()
    }

    /// Al cerrar sesión: se borra la copia.
    static func forget() {
        SecretBox.set(nil, service: service, account: account)
    }

    /// Para el diagnóstico: nombres de las cookies (nunca su contenido) y cuándo vencen.
    static func describe(_ store: WKHTTPCookieStore) async -> [String] {
        let format = DateFormatter()
        format.dateFormat = "dd/MM HH:mm"
        let cookies = await store.allCookies().filter(isOurs)
        var live: [String] = []
        for cookie in cookies {
            var when = "se borra al cerrar"
            if !cookie.isSessionOnly, let date = cookie.expiresDate { when = "vence " + format.string(from: date) }
            live.append(cookie.domain + " · " + cookie.name + " · " + when)
        }
        return live.sorted() + ["copia guardada: \(readBackup().count) cookies"]
    }

    // MARK: Copia en el llavero (SecretBox)

    private static func writeBackup(_ cookies: [SavedCookie]) {
        guard let data = try? JSONEncoder().encode(cookies) else { return }
        SecretBox.set(data, service: service, account: account)
    }

    private static func readBackup() -> [SavedCookie] {
        guard let data = SecretBox.data(service: service, account: account),
              let cookies = try? JSONDecoder().decode([SavedCookie].self, from: data) else { return [] }
        return cookies.filter { ($0.expires ?? .distantFuture) > Date() }
    }

    /// Una cookie guardada (nombre, valor, dónde vale y cuándo vence).
    struct SavedCookie: Codable {
        var name: String
        var value: String
        var domain: String
        var path: String
        var secure: Bool
        var httpOnly: Bool
        var sameSite: String?
        var expires: Date?

        init(_ cookie: HTTPCookie) {
            name = cookie.name
            value = cookie.value
            domain = cookie.domain
            path = cookie.path
            secure = cookie.isSecure
            httpOnly = cookie.isHTTPOnly
            sameSite = cookie.sameSitePolicy?.rawValue
            expires = cookie.expiresDate ?? Date().addingTimeInterval(30 * 24 * 3600)
        }

        var cookie: HTTPCookie? {
            var props: [HTTPCookiePropertyKey: Any] = [
                .name: name, .value: value, .domain: domain, .path: path,
                .expires: expires ?? Date().addingTimeInterval(30 * 24 * 3600),
            ]
            if secure { props[.secure] = "TRUE" }
            if httpOnly { props[HTTPCookiePropertyKey("HttpOnly")] = "TRUE" }
            if let sameSite { props[.sameSitePolicy] = sameSite }
            return HTTPCookie(properties: props)
        }
    }
}

/// El navegador (WKWebView), presentado como una computadora para que la página deje leer.
private struct MarvelWebView: UIViewRepresentable {
    let model: MarvelWebModel
    let start: URL
    /// Si hay que buscar el cómic: se agrega la búsqueda a la página para que corra cuando termine de cargar.
    var autoQuery: MarvelQuery?

    /// Safari de Mac.
    private static let desktopAgent =
        "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.0 Safari/605.1.15"

    /// Antes de que cargue la página: una Mac sin pantalla táctil (la página mira esto para mandar a su app).
    private static let desktopScript = """
    (function () {
      try {
        Object.defineProperty(Navigator.prototype, 'maxTouchPoints', { get: function () { return 0; }, configurable: true });
        Object.defineProperty(Navigator.prototype, 'platform', { get: function () { return 'MacIntel'; }, configurable: true });
      } catch (e) {}
    })();
    """

    func makeCoordinator() -> Coordinator { Coordinator(model: model) }

    /// Lo que se agrega a cada página: la computadora, el inicio de sesión, las barras y (si hace falta) la búsqueda.
    static func scripts(autoQuery: MarvelQuery?) -> [WKUserScript] {
        var list = [
            WKUserScript(source: desktopScript, injectionTime: .atDocumentStart, forMainFrameOnly: false),
            // Inicio de sesión: corre en cada página y también adentro de las ventanitas (iframes),
            // en un espacio aparte del de la página (la página no ve la contraseña ni el código).
            WKUserScript(source: MarvelScripts.login(email: MarvelAccount.isSet ? MarvelAccount.email : "",
                                                     password: MarvelAccount.isSet ? MarvelAccount.password : "",
                                                     useGoogle: MarvelAccount.useGoogle),
                         injectionTime: .atDocumentEnd, forMainFrameOnly: false, in: .defaultClient),
            // Sin las barras del lector de Marvel: quedan solo nuestros controles (se pueden volver a mostrar en ⋯).
            WKUserScript(source: MarvelScripts.hideBars(show: UserDefaults.standard.bool(forKey: MarvelWebModel.showTheirBarsKey)),
                         injectionTime: .atDocumentEnd, forMainFrameOnly: true, in: .defaultClient),
            // Smart Panel sin bordes cortados.
            WKUserScript(source: MarvelScripts.panelAir, injectionTime: .atDocumentStart, forMainFrameOnly: true, in: .defaultClient),
            // Zoom con los dedos sobre el dibujo (también viñeta por viñeta).
            WKUserScript(source: MarvelScripts.zoom, injectionTime: .atDocumentStart, forMainFrameOnly: true),
            // "Página 5 de 22".
            WKUserScript(source: MarvelScripts.pages, injectionTime: .atDocumentEnd, forMainFrameOnly: true),
        ]
        if let autoQuery {
            list.append(WKUserScript(source: MarvelScripts.search(autoQuery), injectionTime: .atDocumentEnd, forMainFrameOnly: true))
        }
        return list
    }

    func makeUIView(context: Context) -> WKWebView {
        let config = WKWebViewConfiguration()
        config.websiteDataStore = .default()   // la sesión queda guardada
        // Marvel guarda su sesión en una cookie que se borra al cerrar la app: se la deja guardada.
        MarvelSessionKeeper.shared.attach(config.websiteDataStore.httpCookieStore)
        config.defaultWebpagePreferences.preferredContentMode = .desktop
        config.allowsInlineMediaPlayback = true
        // La página avisa lo que encontró la búsqueda automática.
        let proxy = MarvelScriptProxy()
        proxy.target = context.coordinator
        config.userContentController.add(proxy, name: "cuMarvel")
        for script in Self.scripts(autoQuery: autoQuery) { config.userContentController.addUserScript(script) }
        let web = WKWebView(frame: .zero, configuration: config)
        web.customUserAgent = Self.desktopAgent
        web.allowsBackForwardNavigationGestures = true
        // En el lector: tocar el medio = nuestros controles. (Deslizar arriba/abajo para pasar de página se sacó en la 0.58.)
        let tap = UITapGestureRecognizer(target: context.coordinator, action: #selector(Coordinator.tapped(_:)))
        tap.cancelsTouchesInView = false
        for gesture in [tap] as [UIGestureRecognizer] {
            gesture.delegate = context.coordinator
            web.addGestureRecognizer(gesture)
        }
        web.navigationDelegate = context.coordinator
        web.uiDelegate = context.coordinator
        web.isOpaque = false
        web.backgroundColor = .black
        context.coordinator.observe(web)
        context.coordinator.web = web
        model.webView = web
        // Primero se devuelve la sesión guardada (si falta) y después se abre la página.
        let store = config.websiteDataStore.httpCookieStore
        let first = URLRequest(url: start)
        Task { @MainActor [weak web] in
            await MarvelSessionKeeper.shared.restore(into: store)
            web?.load(first)
        }
        return web
    }

    func updateUIView(_ web: WKWebView, context: Context) {}

    @MainActor
    final class Coordinator: NSObject, WKNavigationDelegate, WKUIDelegate, UIGestureRecognizerDelegate {
        // MARK: Gestos del lector

        func gestureRecognizerShouldBegin(_ gestureRecognizer: UIGestureRecognizer) -> Bool { model.inViewer }

        func gestureRecognizer(_ gestureRecognizer: UIGestureRecognizer,
                               shouldRecognizeSimultaneouslyWith other: UIGestureRecognizer) -> Bool { true }

        @objc func tapped(_ tap: UITapGestureRecognizer) {
            guard let view = tap.view, view.bounds.width > 0 else { return }
            let x = tap.location(in: view).x / view.bounds.width
            // El medio muestra u oculta nuestros controles (los bordes los maneja el lector de Marvel).
            if x > 0.3 && x < 0.7 {
                model.chromeTaps += 1
                withAnimation(.easeOut(duration: 0.2)) { model.showChrome.toggle() }
            }
        }

        let model: MarvelWebModel
        private var watchers: [NSKeyValueObservation] = []
        weak var web: WKWebView?

        init(model: MarvelWebModel) { self.model = model }

        func webView(_ webView: WKWebView, didFinish navigation: WKNavigation!) {
            pageChanged(webView)
        }

        func webView(_ webView: WKWebView, didCommit navigation: WKNavigation!) {
            model.loadError = nil
        }

        func webView(_ webView: WKWebView, didFailProvisionalNavigation navigation: WKNavigation!, withError error: Error) {
            failed(error)
        }

        func webView(_ webView: WKWebView, didFail navigation: WKNavigation!, withError error: Error) {
            failed(error)
        }

        /// Sin internet o la página no responde: se avisa con un botón para reintentar.
        /// (Las cargas cortadas a propósito, como un link que se abre afuera, no cuentan.)
        private func failed(_ error: Error) {
            let ns = error as NSError
            if ns.domain == NSURLErrorDomain && ns.code == NSURLErrorCancelled { return }
            if ns.domain == "WebKitErrorDomain" && ns.code == 102 { return }   // carga interrumpida (se abrió afuera)
            model.failedURL = ns.userInfo[NSURLErrorFailingURLErrorKey] as? URL
            switch ns.code {
            case NSURLErrorNotConnectedToInternet, NSURLErrorNetworkConnectionLost, NSURLErrorDataNotAllowed:
                model.loadError = "No hay conexión a internet. Revisá el Wi-Fi o los datos móviles."
            case NSURLErrorTimedOut, NSURLErrorCannotFindHost, NSURLErrorCannotConnectToHost, NSURLErrorDNSLookupFailed:
                model.loadError = "Marvel Comics no responde. Probá de nuevo en un rato."
            default:
                model.loadError = "No se pudo cargar la página (\(ns.localizedDescription))."
            }
        }

        /// Cada página nueva: completar el inicio de sesión si hace falta y, en Explorar, buscar el cómic.
        func pageChanged(_ webView: WKWebView) {
            returnToSearch(webView)
        }

        /// Si mientras se busca la página se fue a otro lado (por ejemplo, al terminar de iniciar sesión),
        /// se vuelve a los resultados de la búsqueda (como mucho 3 veces).
        private var searchReturns = 0
        private func returnToSearch(_ webView: WKWebView) {
            guard model.auto == .searching, let query = model.query, searchReturns < 3,
                  let url = webView.url, let host = url.host?.lowercased(), host.hasSuffix("marvelcomicsapp.com") else { return }
            let onSearch = url.path.contains("explore") && (url.query ?? "").contains("q=")
            let onLogin = url.absoluteString.range(of: "login|signin|sign-in|auth|oauth|account", options: [.regularExpression, .caseInsensitive]) != nil
            guard !onSearch, !onLogin else { return }
            searchReturns += 1
            Task { @MainActor [weak webView] in
                try? await Task.sleep(for: .milliseconds(1500))
                guard self.model.auto == .searching, let webView,
                      webView.url?.host?.lowercased().hasSuffix("marvelcomicsapp.com") == true,
                      webView.url?.path.contains("explore") != true else { return }
                webView.load(URLRequest(url: query.searchURL))
            }
        }

        /// Lo que manda la página: "found" (con el número y el título), "notFound", "page" (página y total) o "zoom" (agrandado o no).
        func received(_ body: Any) {
            guard let info = body as? [String: Any], let type = info["type"] as? String else { return }
            switch type {
            case "found":
                // También si ya había pasado a "buscalo a mano" (los resultados llegaron tarde).
                guard model.auto == .searching || model.auto == .notFound,
                      let id = (info["id"] as? NSNumber)?.intValue, !model.rejected.contains(id) else { return }
                model.auto = .found((info["title"] as? String) ?? "")
                model.foundID = id
            case "page":
                guard let issue = (info["issue"] as? NSNumber)?.intValue, let page = (info["page"] as? NSNumber)?.intValue,
                      let total = (info["total"] as? NSNumber)?.intValue, page > 0, total > 0 else { return }
                model.page = MarvelPage(issue: issue, page: min(page, total), total: total,
                                        ended: (info["end"] as? Bool) == true)
            case "zoom":
                // Con el dibujo agrandado, mover el dedo desde el borde no tiene que volver a la página anterior.
                web?.allowsBackForwardNavigationGestures = (info["on"] as? Bool) != true
            default:
                if model.auto == .searching { model.auto = .notFound }
            }
        }

        func observe(_ web: WKWebView) {
            watchers = [
                web.observe(\.url, options: [.initial, .new]) { [weak self] _, change in
                    let url = change.newValue ?? nil
                    let id = MarvelLinks.marvelID(from: url)
                    let viewer = url?.pathComponents.contains("viewer") == true
                    Task { @MainActor in
                        self?.model.currentID = id
                        self?.model.inViewer = viewer
                        if !viewer { self?.web?.allowsBackForwardNavigationGestures = true }
                        self?.model.pageURL = url?.absoluteString ?? ""
                        // La página cambia de dirección sin recargar (es una "app web"): se revisa un poco después.
                        try? await Task.sleep(for: .milliseconds(1200))
                        if let self, let web = self.web { self.pageChanged(web) }
                    }
                },
                web.observe(\.isLoading, options: [.initial, .new]) { [weak self] _, change in
                    let loading = change.newValue ?? false
                    Task { @MainActor in self?.model.loading = loading }
                },
                web.observe(\.canGoBack, options: [.initial, .new]) { [weak self] _, change in
                    let back = change.newValue ?? false
                    Task { @MainActor in self?.model.canGoBack = back }
                },
            ]
        }

        /// Lo que no es la página web (la App Store, "Abrir en la app") se abre afuera.
        func webView(_ webView: WKWebView, decidePolicyFor action: WKNavigationAction) async -> WKNavigationActionPolicy {
            guard let url = action.request.url else { return .allow }
            let scheme = url.scheme?.lowercased() ?? ""
            let host = url.host?.lowercased() ?? ""
            let external = !["http", "https", "about", "blob", "data"].contains(scheme)
                || host == "apps.apple.com" || host == "itunes.apple.com" || host == "goto.marvelcomicsapp.com"
            if external {
                _ = await UIApplication.shared.open(url)
                return .cancel
            }
            return .allow
        }

        /// Los links que abren otra pestaña se abren en la misma.
        func webView(_ webView: WKWebView, createWebViewWith configuration: WKWebViewConfiguration,
                     for action: WKNavigationAction, windowFeatures: WKWindowFeatures) -> WKWebView? {
            if action.targetFrame == nil, let url = action.request.url { webView.load(URLRequest(url: url)) }
            return nil
        }
    }
}

/// Recibe los mensajes de la página sin quedar atado a ella (si no, la pantalla nunca se liberaría).
@MainActor
private final class MarvelScriptProxy: NSObject, WKScriptMessageHandler {
    weak var target: MarvelWebView.Coordinator?

    func userContentController(_ controller: WKUserContentController, didReceive message: WKScriptMessage) {
        target?.received(message.body)
    }
}

/// Lo que la app hace adentro de la página de Marvel Comics, como lo haría una persona con el dedo.
enum MarvelScripts {
    /// Páginas donde se completa el inicio de sesión (Marvel Comics, WEBTOON, Disney). En ninguna otra.
    static func isLoginHost(_ host: String?) -> Bool {
        guard let host = host?.lowercased() else { return false }
        return ["marvelcomicsapp.com", "webtoons.com", "webtoon.com", "disney.com", "go.com", "disneyplus.com"]
            .contains { host == $0 || host.hasSuffix("." + $0) }
    }

    /// Smart Panel de Marvel agranda la viñeta hasta los bordes de la pantalla y tapa lo de afuera, a veces muy justo (se
    /// cortan letras y dibujos). Se achica el dibujo un 5 % adentro de la misma ventana: asoma lo que quedaba tapado en cada borde.
    static let panelAir = """
    (function () {
      if (window.top !== window || window.__cuAir) return;
      window.__cuAir = true;
      // Solo en Smart Panel: ahí Marvel tapa con franjas lo que queda afuera de la viñeta (sin franjas = página entera).
      var cut = ' > [data-mask]:not([style*="height: 0px"]):not([style*="width: 0px"])';
      var now = '[data-full-viewport]:has(> [data-testid="masking-overlay"]' + cut + ') [data-testid="image-layer"] ';
      var before = '[data-testid="crossfade-ghost"]:has(> [data-testid="crossfade-ghost-masking-overlay"]' + cut + ') ';
      var css = [now + 'img:not([data-testid="page-low-res"])', now + '[data-testid="page-placeholder"]',
                 before + '[data-testid="crossfade-ghost-image"]'].join(',') +
        '{translate:2.5dvw 2.5dvh;scale:.95;transition-property:transform,translate,scale}';
      function apply() {
        var root = document.head || document.documentElement;
        if (!root || document.getElementById('cu-panel-air')) return;
        var s = document.createElement('style');
        s.id = 'cu-panel-air';
        s.textContent = css;
        root.appendChild(s);
      }
      apply();
      setInterval(apply, 1000);
    })();
    """

    /// Esconde las barras de arriba y de abajo del lector de Marvel (con estilos; la página no cambia).
    /// Se revisa cada segundo por si la página rearma su encabezado.
    static func hideBars(show: Bool) -> String {
        """
        (function () {
          if (window.__cuBars) return;
          window.__cuBars = true;
          window.__cuShowBars = \(show ? "true" : "false");
          var css = ['viewer-top-bar', 'viewer-bottom-bar', 'viewer-seek-bar', 'viewer-seek-preview']
            .map(function (t) { return '[data-testid="' + t + '"]'; }).join(',') + '{display:none!important}';
          function apply() {
            var s = document.getElementById('cu-hide-bars');
            if (!s) {
              s = document.createElement('style');
              s.id = 'cu-hide-bars';
              s.textContent = css;
              (document.head || document.documentElement).appendChild(s);
            }
            var media = window.__cuShowBars ? 'not all' : 'all';
            if (s.media !== media) s.media = media;
          }
          apply();
          setInterval(apply, 1000);
        })();
        """
    }

    /// En qué página vas y cuántas tiene el cómic (nada más que esos dos números).
    /// Es el mismo texto que `marvel-pages.js` de Android.
    static let pages = """
    (function () {
      if (window.top !== window || window.__cuPages) return;
      window.__cuPages = true;
      var last = '', open = '';
      // Los dos números que el lector dice en voz alta para quien no ve la pantalla: "Page 5 of 22".
      function read() {
        var spoken = document.querySelectorAll('[aria-live="polite"]');
        for (var i = 0; i < spoken.length; i++) {
          var m = /Page ([0-9]+) of ([0-9]+)/.exec(spoken[i].textContent || '');
          if (m) return [Number(m[1]), Number(m[2])];
        }
        // Lector vertical: la página que está a la mitad de la pantalla.
        var rows = document.querySelectorAll('[data-page-index]'), page = 1;
        if (!rows.length) return null;
        for (var j = 0; j < rows.length; j++) {
          if (rows[j].getBoundingClientRect().top <= window.innerHeight / 2) page = j + 1;
        }
        return [page, rows.length];
      }
      // La pantalla final, donde ofrece el siguiente: ahí no se puede avanzar más.
      function atEnd() {
        if (document.querySelector('[data-testid="viewer-bottom-bar"] button[aria-label="Next"]:disabled')) return true;
        // Lector vertical: recién cuando ya no se ve la última página (o no se puede bajar más).
        var last = document.querySelector('[data-testid="scroll-viewer-end-view"]');
        var r = last && last.getBoundingClientRect();
        return !!r && (r.top < window.innerHeight * 0.15 || r.bottom <= window.innerHeight + 8);
      }
      function send(m) {
        try {
          if (window.webkit && window.webkit.messageHandlers) window.webkit.messageHandlers.cuMarvel.postMessage(m);
          else window.cuMarvel.postMessage(JSON.stringify(m));
        } catch (e) {}
      }
      setInterval(function () {
        var issue = /[/]viewer[/]([0-9]+)/.exec(location.pathname);
        var p = issue ? read() : null;
        if (!p || !p[1]) return;
        // Solo cuenta si antes se vio este mismo número abierto (al pasar al siguiente, la pantalla final tarda en irse).
        var end = atEnd();
        if (!end) open = issue[1];
        else if (open !== issue[1]) return;
        var key = issue[1] + ':' + p[0] + ':' + p[1] + ':' + end;
        if (key === last) return;
        last = key;
        send({ type: 'page', issue: Number(issue[1]), page: Math.min(p[0], p[1]), total: p[1], end: end });
      }, 400);
    })();
    """

    /// Zoom con dos dedos en el lector de Marvel, también viñeta por viñeta (ahí la página apaga su propio zoom).
    /// Agranda solo el dibujo; con el zoom puesto, un dedo lo mueve. Es el mismo texto que `marvel-zoom.js` de Android.
    static let zoom = """
    (function () {
      if (window.top !== window || window.__cuZoom) return;
      window.__cuZoom = true;
      var MAX = 5;
      var scale = 1, x = 0, y = 0;   // cuánto se agrandó el dibujo y cuánto se corrió
      var pinch = null, drag = null;
      var taken = false;             // este gesto es nuestro: la página no se entera
      var lastTap = 0, ignoreDouble = 0, told = false;

      function box() {
        var layer = document.querySelector('[data-testid="image-layer"]');
        return layer ? layer.parentElement : null;
      }
      // Solo el dibujo (y lo que tapa las otras viñetas), no las zonas donde se toca para pasar.
      function layers() {
        var b = box(), list = [];
        if (!b) return list;
        for (var i = 0; i < b.children.length; i++) {
          if (b.children[i].querySelector('[data-testid^="click-zone-"]')) break;
          list.push(b.children[i]);
        }
        return list;
      }
      function onDrawing(target) {
        return !!(target && target.closest && location.pathname.indexOf('/viewer') >= 0 &&
          target.closest('[data-testid^="click-zone-"], [data-testid="image-layer"]'));
      }
      function apply(smooth) {
        var b = box();
        if (b) {
          x = Math.min(0, Math.max(b.clientWidth * (1 - scale), x));
          y = Math.min(0, Math.max(b.clientHeight * (1 - scale), y));
        }
        layers().forEach(function (el) {
          el.style.transition = smooth ? 'transform .2s ease-out' : 'none';
          el.style.transformOrigin = '0 0';
          el.style.transform = scale > 1 ? 'translate(' + x + 'px,' + y + 'px) scale(' + scale + ')' : '';
        });
        var on = scale > 1;
        if (on !== told) {
          told = on;
          try { window.webkit.messageHandlers.cuMarvel.postMessage({ type: 'zoom', on: on }); } catch (e) {}
        }
      }
      function reset() {
        if (scale === 1) return;
        scale = 1; x = 0; y = 0; drag = null;
        apply(true);
      }
      function point(t) {
        var b = box(), r = b ? b.getBoundingClientRect() : { left: 0, top: 0 };
        return { x: t.clientX - r.left, y: t.clientY - r.top };
      }
      function startPinch(touches) {
        var a = point(touches[0]), b = point(touches[1]);
        var cx = (a.x + b.x) / 2, cy = (a.y + b.y) / 2;
        pinch = { gap: Math.max(1, Math.hypot(a.x - b.x, a.y - b.y)), scale: scale, px: (cx - x) / scale, py: (cy - y) / scale };
        drag = null;
      }
      function startDrag(touch) {
        var p = point(touch);
        drag = { fromX: p.x, fromY: p.y, x: x, y: y };
      }
      // Un dedo que casi no se movió sigue siendo un toque.
      function slack() { return 8 / ((window.visualViewport && window.visualViewport.scale) || 1); }

      var opts = { capture: true, passive: false };
      window.addEventListener('touchstart', function (e) {
        if (e.touches.length === 1) {
          taken = false; pinch = null;
          drag = null;
          if (scale > 1 && onDrawing(e.target)) startDrag(e.touches[0]);
        } else if (e.touches.length === 2 && onDrawing(e.touches[0].target) && onDrawing(e.touches[1].target)) {
          taken = true;
          startPinch(e.touches);
          if (e.cancelable) e.preventDefault();
        }
      }, opts);
      window.addEventListener('touchmove', function (e) {
        if (pinch && e.touches.length >= 2) {
          var a = point(e.touches[0]), b = point(e.touches[1]);
          scale = Math.min(MAX, Math.max(1, pinch.scale * Math.hypot(a.x - b.x, a.y - b.y) / pinch.gap));
          x = (a.x + b.x) / 2 - pinch.px * scale;
          y = (a.y + b.y) / 2 - pinch.py * scale;
          apply(false);
        } else if (drag && e.touches.length === 1) {
          var p = point(e.touches[0]);
          if (!taken && Math.hypot(p.x - drag.fromX, p.y - drag.fromY) < slack()) return;
          taken = true;
          x = drag.x + p.x - drag.fromX;
          y = drag.y + p.y - drag.fromY;
          apply(false);
        }
        if (taken) {
          if (e.cancelable) e.preventDefault();
          e.stopImmediatePropagation();
        }
      }, opts);
      function ended(e) {
        if (pinch && e.touches.length < 2) {
          pinch = null;
          if (scale < 1.08) reset();
          if (scale > 1 && e.touches.length === 1) startDrag(e.touches[0]);
        }
        if (e.touches.length) return;
        drag = null;
        if (taken) { if (e.cancelable) e.preventDefault(); return; }
        // Agrandado, dos toques seguidos en el medio = volver al tamaño normal.
        if (scale > 1 && e.type === 'touchend' && e.target.closest && e.target.closest('[data-testid="click-zone-center"]')) {
          var now = Date.now();
          if (now - lastTap < 320) { ignoreDouble = now + 600; reset(); lastTap = 0; } else { lastTap = now; }
        }
      }
      window.addEventListener('touchend', ended, opts);
      window.addEventListener('touchcancel', ended, opts);

      // Mover o agrandar con los dedos no cuenta como tocar ni como deslizar para pasar de página.
      ['pointermove', 'pointerup', 'click'].forEach(function (name) {
        window.addEventListener(name, function (e) {
          if (!taken || !e.isTrusted) return;
          e.stopImmediatePropagation();
          if (name === 'click') e.preventDefault();
        }, true);
      });
      window.addEventListener('dblclick', function (e) {
        if (Date.now() < ignoreDouble) { e.stopImmediatePropagation(); e.preventDefault(); }
      }, true);
      ['gesturestart', 'gesturechange', 'gestureend'].forEach(function (name) {
        window.addEventListener(name, function (e) { if (pinch || taken) e.preventDefault(); }, opts);
      });

      // Al pasar de viñeta o de página (tocando los bordes o con nuestros botones) vuelve al tamaño normal.
      window.addEventListener('click', function (e) {
        if (e.target.closest && e.target.closest('[data-testid="click-zone-left"], [data-testid="click-zone-right"]')) reset();
      }, true);
      window.addEventListener('keydown', reset, true);
      window.addEventListener('resize', reset);
    })();
    """

    /// Mostrar u ocultar las barras de Marvel con la página abierta.
    static func setBars(_ show: Bool) -> String {
        """
        window.__cuShowBars = \(show ? "true" : "false");
        var s = document.getElementById('cu-hide-bars');
        if (s) { s.media = window.__cuShowBars ? 'not all' : 'all'; }
        true;
        """
    }

    private static func json(_ value: [String: Any]) -> String {
        guard let data = try? JSONSerialization.data(withJSONObject: value),
              let text = String(data: data, encoding: .utf8) else { return "{}" }
        return text
    }

    /// Completa mail y contraseña (o solo el mail, si la página los pide de a uno) y toca el botón de entrar.
    /// `clickSignIn`: si no hay campos, tocar el botón "Sign In" de la página (no mientras se busca un cómic).
    /// `useGoogle`: tocar "Continue with Google" (si no, "Log in with Another Account" y completar mail y contraseña).
    /// Mail y contraseña se completan solo si la página (o ventanita) es de Marvel Comics, WEBTOON o Disney.
    /// "Sign In" se toca solo en el lector (/viewer/…), para no cortar la búsqueda.
    static func login(email: String, password: String, useGoogle: Bool) -> String {
        loginScript.replacingOccurrences(of: "__CONFIG__",
                                         with: json(["email": email, "password": password, "useGoogle": useGoogle,
                                                     "hosts": loginHosts]))
    }

    private static let loginHosts = ["marvelcomicsapp.com", "webtoons.com", "webtoon.com", "disney.com", "go.com", "disneyplus.com"]

    /// Lo que ve la app en la página, para copiar y mandar si algo se traba.
    static let diagnostics = #"""
    (function () {
      var vis = function (el) { return !!(el.offsetWidth || el.offsetHeight || el.getClientRects().length); };
      var texts = Array.prototype.slice.call(document.querySelectorAll('button, a, [role=button]')).filter(vis)
        .map(function (b) { return (b.tagName + ': ' + (b.innerText || b.getAttribute('aria-label') || '').replace(/\s+/g, ' ').trim()).slice(0, 60); })
        .filter(function (t) { return t.length > 3; }).slice(0, 25);
      var frames = Array.prototype.slice.call(document.querySelectorAll('iframe')).map(function (f) { return f.src || '(sin dirección)'; });
      return JSON.stringify({ direccion: location.href, titulo: document.title, ventanitas: frames, botones: texts }, null, 1);
    })();
    """#

    /// Escribe la búsqueda en Explorar, va a la pestaña "Issues" y busca el resultado con la misma serie y número
    /// (si hay varios volúmenes, el del año más cercano antes de la tapa). Avisa "found" o "notFound".
    static func search(_ query: MarvelQuery) -> String {
        var config: [String: Any] = ["query": query.text, "series": query.series, "number": query.number]
        if let year = query.year { config["year"] = year }
        return searchScript.replacingOccurrences(of: "__CONFIG__", with: json(config))
    }

    private static let loginScript = #"""
    (function (cfg) {
      if (window.__cuLogin) { return 'running'; }
      window.__cuLogin = true;
      var host = location.hostname.toLowerCase();
      var canFill = cfg.hosts.some(function (h) { return host === h || host.slice(-(h.length + 1)) === '.' + h; });
      cfg.clickSignIn = /\/viewer\//.test(location.pathname);
      if (!canFill) { cfg.email = ''; cfg.password = ''; }
      var clickedSignIn = false;
      var visible = function (el) { return !!(el.offsetWidth || el.offsetHeight || el.getClientRects().length); };
      var setter = Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value').set;
      var fill = function (el, value) {
        el.focus(); setter.call(el, value);
        el.dispatchEvent(new Event('input', { bubbles: true }));
        el.dispatchEvent(new Event('change', { bubbles: true }));
      };
      var attempt = function () {
        var inputs = Array.prototype.slice.call(document.querySelectorAll('input')).filter(visible);
        var pw = inputs.find(function (i) { return i.type === 'password'; });
        var mail = inputs.find(function (i) {
          var t = (i.type || '') + ' ' + (i.name || '') + ' ' + (i.id || '') + ' ' + (i.autocomplete || '') + ' ' + (i.placeholder || '');
          return i.type !== 'password' && i.type !== 'hidden' && /mail|user|login|account/i.test(t);
        });
        if (!pw && !mail) { return false; }
        if (!cfg.email && !cfg.password) { return false; }
        // Sin contraseña, solo después de tocar "Sign In" o en una página de inicio de sesión
        // (nunca, por ejemplo, en un formulario de novedades).
        if (!pw && !clickedSignIn && !/login|log-in|signin|sign-in|auth|account|session/i.test(location.href)) { return false; }
        if (mail && mail.value !== cfg.email) { fill(mail, cfg.email); }
        if (pw && !pw.value) { fill(pw, cfg.password); }
        setTimeout(function () {
          var root = (pw || mail).closest('form') || document;
          var buttons = Array.prototype.slice.call(root.querySelectorAll('button, input[type=submit]')).filter(visible);
          var go = buttons.find(function (b) { return b.type === 'submit'; }) ||
                   buttons.find(function (b) { return /^(log ?in|sign ?in|continue|next|continuar|siguiente|iniciar sesi)/i.test((b.innerText || b.value || '').trim()); });
          if (go) { go.click(); }
        }, 500);
        return true;
      };
      // Botones de la bienvenida y de la cuenta de WEBTOON, cada uno una sola vez por página.
      var done = {};
      var textOf = function (b) { return (b.innerText || b.getAttribute('aria-label') || b.value || '').replace(/\s+/g, ' ').trim(); };
      // El "botón" puede ser un <div>: se busca el elemento más chico con ese texto y se toca él (o el botón que lo contiene).
      var press = function (key, pattern) {
        if (done[key]) { return false; }
        var all = Array.prototype.slice.call(document.querySelectorAll('button, a, [role=button], input[type=submit], div, span, li, p')).filter(visible);
        var hits = all.filter(function (b) { return pattern.test(textOf(b)); });
        if (!hits.length) { return false; }
        hits.sort(function (a, b) { return a.getElementsByTagName('*').length - b.getElementsByTagName('*').length; });
        var el = hits[0];
        var target = el.closest('button, a, [role=button], [onclick]') || el;
        done[key] = true;
        ['pointerdown', 'mousedown', 'pointerup', 'mouseup'].forEach(function (t) {
          try { target.dispatchEvent(new MouseEvent(t, { bubbles: true, cancelable: true, view: window })); } catch (e) {}
        });
        target.click();
        return true;
      };
      var clickStep = function () {
        if (press('start', /^get started$/i)) { return true; }
        if (cfg.useGoogle) {
          if (press('google', /^continue with google/i)) { return true; }
        } else if (press('other', /^log ?in with another account$/i)) { clickedSignIn = true; return true; }
        if (cfg.clickSignIn && press('signin', /^(sign ?in|log ?in)$/i)) { clickedSignIn = true; return true; }
        return false;
      };
      if (attempt()) { return 'filled'; }
      clickStep();
      // Los campos y botones pueden aparecer un poco después (o en una ventanita): se reintenta unos segundos.
      var tries = 0;
      var timer = setInterval(function () {
        tries += 1;
        if (attempt() || tries > 57) { clearInterval(timer); return; }
        clickStep();
      }, 700);
      return 'waiting';
    })(__CONFIG__);
    """#

    private static let searchScript = #"""
    (function (cfg) {
      if (window.__cuSearch || location.pathname.indexOf('explore') < 0) { return; }
      window.__cuSearch = true;
      var post = function (m) { try { window.webkit.messageHandlers.cuMarvel.postMessage(m); } catch (e) {} };
      var norm = function (s) {
        return (s || '').toLowerCase().replace(/&/g, ' and ').replace(/[^a-z0-9#]+/g, ' ').replace(/\s+/g, ' ').trim();
      };
      var seriesKey = function (s) {
        return norm(s).replace(/\b(19|20)\d\d\b/g, ' ').replace(/^the /, '').replace(/\s+/g, ' ').trim();
      };
      var target = seriesKey(cfg.series);
      var number = String(cfg.number || '').trim().replace(/^0+(?=\d)/, '').toLowerCase();
      var start = Date.now(), typedAt = 0, tabbed = false;
      // Si la dirección ya trae la búsqueda (/explore?q=…&tab=Issues), no hace falta escribir.
      if (new URLSearchParams(location.search).get('q')) { typedAt = start; tabbed = true; }
      var textOf = function (a) {
        var t = (a.innerText || '') + ' ' + (a.getAttribute('aria-label') || '') + ' ' + (a.title || '');
        a.querySelectorAll('img').forEach(function (i) { t += ' ' + (i.alt || ''); });
        return t.replace(/\s+/g, ' ').trim();
      };
      var typeQuery = function () {
        var inputs = Array.prototype.slice.call(document.querySelectorAll('input'));
        var box = inputs.find(function (i) { return /search/i.test(i.placeholder || '') || i.type === 'search'; });
        if (!box) { return false; }
        var setter = Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value').set;
        box.focus(); setter.call(box, cfg.query);
        box.dispatchEvent(new Event('input', { bubbles: true }));
        box.dispatchEvent(new Event('change', { bubbles: true }));
        ['keydown', 'keypress', 'keyup'].forEach(function (type) {
          box.dispatchEvent(new KeyboardEvent(type, { key: 'Enter', code: 'Enter', keyCode: 13, which: 13, bubbles: true }));
        });
        var form = box.closest('form');
        if (form && form.requestSubmit) { try { form.requestSubmit(); } catch (e) {} }
        return true;
      };
      var clickIssues = function () {
        var all = Array.prototype.slice.call(document.querySelectorAll('[role=tab], button'));
        var tab = all.find(function (e) { return (e.innerText || '').trim() === 'Issues'; });
        if (tab) { tab.click(); return true; }
        return false;
      };
      var scan = function () {
        var hits = [];
        Array.prototype.slice.call(document.querySelectorAll('a[href*="/issues/"]')).forEach(function (a) {
          var m = (a.getAttribute('href') || '').match(/\/issues\/(\d+)/);
          if (!m) { return; }
          var title = textOf(a), t = norm(title);
          var hash = t.indexOf('#');
          if (hash < 0) { return; }
          var num = t.slice(hash + 1).trim().split(' ')[0].replace(/^0+(?=\d)/, '');
          if (num !== number) { return; }
          if (seriesKey(t.slice(0, hash)) !== target) { return; }
          var y = title.match(/\((\d{4})/);
          hits.push({ id: parseInt(m[1], 10), title: title.slice(0, 120), year: y ? parseInt(y[1], 10) : null });
        });
        if (!hits.length) { return null; }
        if (cfg.year) {
          var ok = hits.filter(function (h) { return h.year === null || h.year <= cfg.year + 1; });
          if (ok.length) {
            ok.sort(function (a, b) { return (b.year || 0) - (a.year || 0); });
            return ok[0];
          }
        }
        return hits[0];
      };
      var timer = setInterval(function () {
        if (!typedAt) { if (typeQuery()) { typedAt = Date.now(); } }
        else if (!tabbed && Date.now() - typedAt > 1500) { tabbed = clickIssues() || Date.now() - typedAt > 5000; }
        // Sin reloj propio: mientras estés en los resultados se sigue mirando (iniciar sesión puede tardar).
        // Quien decide cuándo pasar a "buscalo a mano" es la app. Se deja de mirar a los 5 minutos.
        if (typedAt && Date.now() - typedAt > 800 && location.pathname.indexOf('explore') >= 0) {
          var hit = scan();
          if (hit) { clearInterval(timer); post({ type: 'found', id: hit.id, title: hit.title }); return; }
        }
        if (Date.now() - start > 300000) { clearInterval(timer); }
      }, 600);
    })(__CONFIG__);
    """#
}
