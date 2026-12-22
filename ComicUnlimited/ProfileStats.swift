import SwiftUI
import Observation

// Perfil (0.57): estadísticas de lectura, medallas, meta del año, "Tu año en cómics" y favoritos.
// Todo sale de lo que ya está guardado en el iPhone (tus listas, tus archivos y el historial de lectura);
// a internet solo se le piden las fotos de los favoritos (una consulta por tipo).

/// Pantallas que se abren desde Perfil.
enum ProfileRoute: Hashable {
    case settings
    case readerOptions
    case storage
    case stats
    case medals
    case reviews
    case yearReview
    case list(RealLibrary.Status)
    /// Configuración → Leídos en las rutas (para desmarcar).
    case routeReads
}

struct ProfileDestination: View {
    let route: ProfileRoute

    var body: some View {
        Group {
            switch route {
            case .settings: SettingsScreen()
            case .readerOptions: ReaderSettingsSheet(embedded: true)
            case .storage: StorageScreen()
            case .stats: ProfileStatsScreen()
            case .medals: MedalsScreen()
            case .reviews: MyReviewsScreen()
            case .yearReview: YearReviewScreen()
            case .list(let status): ProfileListScreen(status: status)
            case .routeReads: RouteReadsScreen()
            }
        }
        .toolbar(.visible, for: .navigationBar)
    }
}

// MARK: - Datos

/// Un cómic que terminaste (de tus listas o de tus archivos).
struct ReadItem: Identifiable {
    let id: String
    let date: Date
    let title: String
    let cover: String?
    let series: RealLibrary.Ref?
    let publisher: String?
    let writers: [RealLibrary.Ref]
    let characters: [RealLibrary.Ref]
    let rating: Int?
}

struct ReadingStats {
    let reads: [ReadItem]
    let sessions: [ReadingSession]

    /// La semana empieza el lunes.
    static let calendar: Calendar = {
        var c = Calendar(identifier: .gregorian)
        c.firstWeekday = 2
        c.locale = Locale(identifier: "es")
        c.timeZone = .current
        return c
    }()
    private var calendar: Calendar { Self.calendar }

    static var thisYear: Int { calendar.component(.year, from: Date()) }

    /// Lo leído: los números en "Leído" de tus listas + tus archivos terminados que no están ahí.
    @MainActor
    static func current() -> ReadingStats {
        let local = LocalLibrary.shared.items
        var publisherBySeries: [Int: String] = [:]
        var publisherByIssue: [Int: String] = [:]
        for comic in local {
            guard let name = comic.cvPublisher, !name.isEmpty else { continue }
            if let series = comic.cvSeriesID { publisherBySeries[series] = name }
            if let issue = comic.cvIssueID { publisherByIssue[issue] = name }
        }
        // Las editoriales que se le preguntaron a Comic Vine para "Leer en Marvel Comics".
        let asked = UserDefaults.standard.dictionary(forKey: "marvel.publisherByVolume") as? [String: String] ?? [:]
        func publisher(issue: Int?, series: Int?) -> String? {
            if let issue, let name = publisherByIssue[issue] { return name }
            guard let series else { return nil }
            return publisherBySeries[series] ?? asked[String(series)]
        }

        var items: [ReadItem] = []
        var seen = Set<Int>()
        for entry in RealLibrary.shared.entries.values where entry.isIssue && entry.status == .read {
            seen.insert(entry.id)
            items.append(ReadItem(id: entry.key, date: Date(timeIntervalSince1970: entry.finishedAt),
                                  title: entry.title, cover: entry.coverURL, series: entry.series,
                                  publisher: publisher(issue: entry.id, series: entry.series?.id),
                                  writers: entry.writers, characters: entry.characters, rating: entry.rating))
        }
        for comic in local where comic.isFinished {
            if let cv = comic.cvIssueID, !seen.insert(cv).inserted { continue }
            items.append(ReadItem(id: "local-\(comic.id)",
                                  date: Date(timeIntervalSince1970: comic.lastOpened ?? comic.added),
                                  title: comic.displayTitle, cover: comic.cvCoverURL,
                                  series: comic.cvSeriesID.map { RealLibrary.Ref(id: $0, name: comic.cvSeriesName ?? comic.displayTitle) },
                                  publisher: comic.cvPublisher, writers: [], characters: [], rating: nil))
        }
        items.sort { $0.date > $1.date }
        return ReadingStats(reads: items, sessions: ReadingHistory.shared.sessions)
    }

    func year(of date: Date) -> Int { calendar.component(.year, from: date) }
    func day(_ date: Date) -> Date { calendar.startOfDay(for: date) }

    func reads(year: Int?) -> [ReadItem] {
        guard let year else { return reads }
        return reads.filter { self.year(of: $0.date) == year }
    }

    func sessions(year: Int?) -> [ReadingSession] {
        guard let year else { return sessions }
        return sessions.filter { self.year(of: Date(timeIntervalSince1970: $0.start)) == year }
    }

    func pages(year: Int?) -> Int { sessions(year: year).reduce(0) { $0 + $1.pages } }
    func seconds(year: Int?) -> Double { sessions(year: year).reduce(0) { $0 + $1.seconds } }

    /// Los años con algo leído (y el de ahora), del más nuevo al más viejo.
    var years: [Int] {
        let all = reads.map { year(of: $0.date) } + sessions.map { year(of: Date(timeIntervalSince1970: $0.start)) }
        return Array(Set(all + [Self.thisYear])).sorted(by: >)
    }

    /// Minutos leídos cada día (del historial).
    var minutesByDay: [Date: Double] {
        var result: [Date: Double] = [:]
        for session in sessions {
            result[day(Date(timeIntervalSince1970: session.start)), default: 0] += session.seconds / 60
        }
        return result
    }

    /// Días en los que leíste algo (historial o un cómic terminado).
    var activeDays: Set<Date> {
        Set(sessions.map { day(Date(timeIntervalSince1970: $0.start)) } + reads.map { day($0.date) })
    }

    /// Días seguidos hasta hoy (si hoy todavía no leíste, cuenta hasta ayer).
    var currentStreak: Int {
        let days = activeDays
        var cursor = day(Date())
        if !days.contains(cursor), let yesterday = calendar.date(byAdding: .day, value: -1, to: cursor) { cursor = yesterday }
        var count = 0
        while days.contains(cursor) {
            count += 1
            guard let previous = calendar.date(byAdding: .day, value: -1, to: cursor) else { break }
            cursor = previous
        }
        return count
    }

    func longestStreak(year: Int? = nil) -> Int {
        let days = activeDays.filter { year == nil || self.year(of: $0) == year }.sorted()
        var best = 0
        var run = 0
        var previous: Date?
        for date in days {
            if let previous, calendar.date(byAdding: .day, value: 1, to: previous) == date { run += 1 } else { run = 1 }
            best = max(best, run)
            previous = date
        }
        return best
    }

    struct Count: Identifiable {
        let id: String
        let refID: Int?
        let name: String
        let count: Int
    }

    enum TopKind: CaseIterable {
        case series, writers, characters, publishers
        var title: String {
            switch self {
            case .series: return "Series"
            case .writers: return "Guionistas"
            case .characters: return "Personajes"
            case .publishers: return "Editoriales"
            }
        }
    }

    func top(_ kind: TopKind, year: Int?, limit: Int = 5) -> [Count] {
        var counts: [String: (id: Int?, name: String, count: Int)] = [:]
        func add(_ key: String, _ id: Int?, _ name: String) {
            counts[key] = (id, name, (counts[key]?.count ?? 0) + 1)
        }
        for item in reads(year: year) {
            switch kind {
            case .series: if let s = item.series { add("s\(s.id)", s.id, s.name) }
            case .writers: for w in item.writers { add("w\(w.id)", w.id, w.name) }
            case .characters: for c in item.characters { add("c\(c.id)", c.id, c.name) }
            case .publishers: if let p = item.publisher { add("p" + p.lowercased(), nil, p) }
            }
        }
        return counts
            .map { Count(id: $0.key, refID: $0.value.id, name: $0.value.name, count: $0.value.count) }
            .sorted { $0.count != $1.count ? $0.count > $1.count : $0.name < $1.name }
            .prefix(limit)
            .map { $0 }
    }

    static func hoursText(_ seconds: Double) -> String {
        let hours = seconds / 3600
        if hours == 0 { return "0" }
        if hours < 10 { return String(format: "%.1f", hours).replacingOccurrences(of: ".", with: ",") }
        return "\(Int(hours.rounded()))"
    }

    static func number(_ n: Int) -> String {
        n.formatted(.number.locale(Locale(identifier: "es")))
    }
}

/// Meta de cómics para cada año (0 = sin meta).
enum ReadingGoal {
    static func key(_ year: Int) -> String { "profile.goal.\(year)" }
    static var currentKey: String { key(ReadingStats.thisYear) }
    static func goal(_ year: Int) -> Int { UserDefaults.standard.integer(forKey: key(year)) }
}

/// Puntos de las rutas (se calculan aparte porque hay que leer las rutas enteras).
@MainActor @Observable
final class ProfileRouteScore {
    static let shared = ProfileRouteScore()
    private(set) var score: GuideProgress.Score?

    func refresh() async {
        await Task.yield()
        let progress = GuideProgress.shared
        score = progress.total(progress.readSet())
    }
}

// MARK: - Medallas

struct Medal: Identifiable {
    let id: String
    let icon: String
    let title: String
    let detail: String
    let earned: Bool
    var progress: String? = nil
}

@MainActor
enum Medals {
    static func all(_ stats: ReadingStats, route: GuideProgress.Score?) -> [Medal] {
        var list: [Medal] = []
        let count = stats.reads.count
        for (n, name) in [(1, "Primer cómic"), (10, "Diez cómics"), (50, "Medio centenar"),
                          (100, "Cien cómics"), (250, "Biblioteca andante"), (500, "Leyenda lectora")] {
            list.append(Medal(id: "leidos-\(n)", icon: "books.vertical.fill", title: name,
                              detail: n == 1 ? "Terminaste tu primer cómic." : "Leíste \(n) cómics.",
                              earned: count >= n, progress: count >= n ? nil : "\(count) de \(n)"))
        }
        let streak = stats.longestStreak()
        for (n, name) in [(3, "Tres días seguidos"), (7, "Una semana entera"), (30, "Un mes sin parar")] {
            list.append(Medal(id: "racha-\(n)", icon: "flame.fill", title: name,
                              detail: "Leíste \(n) días seguidos.",
                              earned: streak >= n, progress: streak >= n ? nil : "Tu mejor racha: \(streak) días"))
        }
        let record = Int(stats.minutesByDay.values.max() ?? 0)
        list.append(Medal(id: "maraton", icon: "timer", title: "Maratón",
                          detail: "Leíste 2 horas en un mismo día.",
                          earned: record >= 120, progress: record >= 120 ? nil : "Tu récord: \(record) min"))
        let hours = stats.sessions.map { ReadingStats.calendar.component(.hour, from: Date(timeIntervalSince1970: $0.start)) }
        list.append(Medal(id: "noche", icon: "moon.stars.fill", title: "Noctámbulo",
                          detail: "Leíste entre la medianoche y las 5 de la mañana.",
                          earned: hours.contains { $0 < 5 }))
        list.append(Medal(id: "manana", icon: "sunrise.fill", title: "Madrugador",
                          detail: "Leíste entre las 5 y las 8 de la mañana.",
                          earned: hours.contains { (5..<8).contains($0) }))
        let entries = Array(RealLibrary.shared.entries.values)
        let closed = entries.filter { ($0.isSeries || $0.isArc) && $0.status == .read }.count
        list.append(Medal(id: "serie", icon: "checkmark.seal.fill", title: "Hasta el final",
                          detail: "Marcaste una serie o un arco entero como Leído.", earned: closed >= 1))
        let reviews = RealLibrary.shared.reviews.count
        list.append(Medal(id: "comentarista", icon: "text.bubble.fill", title: "Comentarista",
                          detail: "Escribiste 10 comentarios.",
                          earned: reviews >= 10, progress: reviews >= 10 ? nil : "\(reviews) de 10"))
        let rated = entries.filter { $0.rating != nil || $0.thumbs != nil }.count
        list.append(Medal(id: "critico", icon: "star.fill", title: "Crítico",
                          detail: "Puntuaste 25 cómics, series o arcos.",
                          earned: rated >= 25, progress: rated >= 25 ? nil : "\(rated) de 25"))
        let publishers = Set(stats.reads.compactMap { $0.publisher?.lowercased() }).count
        list.append(Medal(id: "explorador", icon: "globe.americas.fill", title: "Explorador",
                          detail: "Leíste cómics de 5 editoriales distintas.",
                          earned: publishers >= 5, progress: publishers >= 5 ? nil : "\(publishers) de 5"))
        let goal = ReadingGoal.goal(ReadingStats.thisYear)
        let thisYear = stats.reads(year: ReadingStats.thisYear).count
        list.append(Medal(id: "meta", icon: "target", title: "Meta cumplida",
                          detail: "Llegaste a tu meta de cómics del año.",
                          earned: goal > 0 && thisYear >= goal,
                          progress: goal == 0 ? "Poné una meta en Estadísticas" : thisYear >= goal ? nil : "\(thisYear) de \(goal)"))
        if let route {
            list.append(Medal(id: "era", icon: "map.fill", title: "Primera era",
                              detail: "Completaste lo esencial de una era en Rutas.",
                              earned: route.medals >= 1,
                              progress: route.medals >= 1 ? "\(route.medals) eras completas" : nil))
            list.append(Medal(id: "ruta", icon: "flag.checkered", title: "Ruta completa",
                              detail: "Leíste todo lo esencial de una ruta.", earned: route.routesDone >= 1))
        }
        return list
    }
}

// MARK: - Favoritos

struct FavoriteItem: Codable, Hashable, Identifiable {
    enum Kind: String, Codable, CaseIterable, Identifiable {
        case series, person, character
        var id: String { rawValue }
        var label: String {
            switch self {
            case .series: return "Serie"
            case .person: return "Autor"
            case .character: return "Personaje"
            }
        }
        var plural: String {
            switch self {
            case .series: return "Series"
            case .person: return "Autores"
            case .character: return "Personajes"
            }
        }
    }

    let kind: Kind
    let cvID: Int
    var name: String
    var image: String?

    var id: String { "\(kind.rawValue)-\(cvID)" }
}

/// Hasta 4 favoritos (series, autores o personajes), guardados solo en el iPhone.
@MainActor @Observable
final class ProfileFavorites {
    static let shared = ProfileFavorites()
    static let limit = 4
    private static let key = "profile.favorites"

    private(set) var items: [FavoriteItem] = []

    private init() {
        if let data = UserDefaults.standard.data(forKey: Self.key),
           let saved = try? JSONDecoder().decode([FavoriteItem].self, from: data) {
            items = saved
        }
    }

    func contains(_ item: FavoriteItem) -> Bool { items.contains { $0.id == item.id } }
    var isFull: Bool { items.count >= Self.limit }

    func toggle(_ item: FavoriteItem) {
        if contains(item) {
            items.removeAll { $0.id == item.id }
        } else if !isFull {
            items.append(item)
        }
        save()
    }

    func remove(_ id: String) {
        items.removeAll { $0.id == id }
        save()
    }

    private func save() {
        if let data = try? JSONEncoder().encode(items) { UserDefaults.standard.set(data, forKey: Self.key) }
    }

    struct Candidate: Identifiable {
        var item: FavoriteItem
        var count: Int
        var id: String { item.id }
    }

    /// Para elegir: lo que aparece en tus listas y tus archivos (lo que más se repite primero).
    static func candidates(_ kind: FavoriteItem.Kind) -> [Candidate] {
        var found: [Int: Candidate] = [:]
        func add(_ id: Int, _ name: String, _ image: String?) {
            guard id > 0 else { return }
            if var existing = found[id] {
                existing.count += 1
                if existing.item.image == nil { existing.item.image = image }
                found[id] = existing
            } else {
                found[id] = Candidate(item: FavoriteItem(kind: kind, cvID: id, name: name, image: image), count: 1)
            }
        }
        for entry in RealLibrary.shared.entries.values {
            switch kind {
            case .series:
                if entry.isSeries { add(entry.id, entry.title, entry.coverURL) }
                if entry.isIssue, let s = entry.series { add(s.id, s.name, nil) }
            case .person:
                for w in entry.writers { add(w.id, w.name, nil) }
            case .character:
                for c in entry.characters { add(c.id, c.name, nil) }
            }
        }
        if kind == .series {
            for comic in LocalLibrary.shared.items {
                if let s = comic.cvSeriesID { add(s, comic.cvSeriesName ?? comic.displayTitle, nil) }
            }
        } else {
            // Los personajes y autores de las series que tenés (ficha de cada serie, guardada en el iPhone).
            for series in yourSeries() {
                guard let cast = SeriesCast.shared.saved[series] else { continue }
                for member in (kind == .character ? cast.characters : cast.people) { add(member.id, member.name, nil) }
            }
        }
        return found.values.sorted { $0.count != $1.count ? $0.count > $1.count : $0.item.name < $1.item.name }
    }

    /// Las series de tus listas, de los números de tus listas y de tu Biblioteca (las que más aparecen primero).
    static func yourSeries() -> [Int] {
        candidates(.series).map(\.item.cvID)
    }

    /// Completa las fotos y tapas que faltan (una consulta a Comic Vine por tipo).
    func loadImages() async {
        guard !ComicVineKey.current.isEmpty else { return }
        let missing = items.filter { $0.image == nil }
        guard !missing.isEmpty else { return }
        let client = ComicVineKey.client
        var images: [String: String] = [:]
        let people = missing.filter { $0.kind == .person }.map(\.cvID)
        if !people.isEmpty, let found = try? await client.people(ids: people) {
            for p in found { if let url = p.image?.medium?.absoluteString { images["person-\(p.id)"] = url } }
        }
        let characters = missing.filter { $0.kind == .character }.map(\.cvID)
        if !characters.isEmpty, let found = try? await client.characters(ids: characters) {
            for c in found { if let url = c.image?.medium?.absoluteString { images["character-\(c.id)"] = url } }
        }
        let series = missing.filter { $0.kind == .series }.map(\.cvID)
        if !series.isEmpty, let found = try? await client.volumes(ids: series) {
            for v in found { if let url = v.image?.small?.absoluteString { images["series-\(v.id)"] = url } }
        }
        guard !images.isEmpty else { return }
        for index in items.indices where items[index].image == nil {
            if let url = images[items[index].id] { items[index].image = url }
        }
        save()
    }
}

/// Personajes y autores principales de cada serie (de la ficha de la serie en Comic Vine).
/// Se guardan en la carpeta de caché; se piden como mucho 10 series por vez.
@MainActor @Observable
final class SeriesCast {
    static let shared = SeriesCast()

    struct Member: Codable, Hashable {
        let id: Int
        let name: String
    }

    struct Cast: Codable {
        var characters: [Member]
        var people: [Member]
        var date: Date
    }

    private(set) var saved: [Int: Cast] = [:]
    private(set) var loading = false

    private static var file: URL? {
        FileManager.default.urls(for: .cachesDirectory, in: .userDomainMask).first?
            .appendingPathComponent("series-elenco.json")
    }

    private init() {
        if let file = Self.file, let data = try? Data(contentsOf: file),
           let decoded = try? JSONDecoder().decode([Int: Cast].self, from: data) {
            saved = decoded
        }
    }

    /// Pide la ficha de las series que todavía no tienen elenco (o que tienen más de 30 días).
    func fill(_ series: [Int]) async {
        guard !loading, !ComicVineKey.current.isEmpty else { return }
        let old = Date().addingTimeInterval(-30 * 24 * 3600)
        let missing = series.filter { id in id > 0 && (saved[id].map { $0.date < old } ?? true) }.prefix(10)
        guard !missing.isEmpty else { return }
        loading = true
        defer { loading = false }
        let client = ComicVineKey.client
        for id in missing {
            guard !Task.isCancelled else { break }
            guard let detail = try? await client.series(id: id) else { continue }
            func top(_ list: [CVCountRef]?, _ limit: Int) -> [Member] {
                (list ?? []).sorted { $0.count > $1.count }.prefix(limit)
                    .compactMap { ref in ref.name.map { Member(id: ref.id, name: $0) } }
            }
            saved[id] = Cast(characters: top(detail.characterCredits, 12), people: top(detail.personCredits, 8), date: Date())
            save()
        }
    }

    private func save() {
        guard let file = Self.file, let data = try? JSONEncoder().encode(saved) else { return }
        try? data.write(to: file, options: .atomic)
    }
}

// MARK: - Piezas del Perfil

/// Un número grande con su etiqueta.
struct StatTile: View {
    let value: String
    let label: String
    var detail: String? = nil

    var body: some View {
        VStack(alignment: .leading, spacing: 3) {
            Text(value)
                .font(.system(.title2, weight: .black).width(Theme.titleWidth))
                .foregroundStyle(Theme.ink)
                .lineLimit(1)
                .minimumScaleFactor(0.6)
            Text(label)
                .font(.caption2.weight(.semibold))
                .foregroundStyle(Theme.ink2)
                .lineLimit(2)
            if let detail {
                Text(detail)
                    .font(.caption2)
                    .foregroundStyle(Theme.magenta)
                    .lineLimit(1)
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(10)
        .modernCard(cornerRadius: 12)
        .accessibilityElement(children: .combine)
    }
}

/// Aro de avance (meta del año).
struct GoalRing: View {
    let progress: Double
    var lineWidth: CGFloat = 8

    var body: some View {
        ZStack {
            Circle().stroke(Theme.line, lineWidth: lineWidth)
            Circle()
                .trim(from: 0, to: min(1, max(0, progress)))
                .stroke(Theme.magenta, style: StrokeStyle(lineWidth: lineWidth, lineCap: .round))
                .rotationEffect(.degrees(-90))
        }
    }
}

/// Fila de favoritos en el Perfil.
struct FavoritesShowcase: View {
    @Binding var editing: Bool
    private var favorites: ProfileFavorites { ProfileFavorites.shared }

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            HStack(alignment: .firstTextBaseline) {
                Text("Favoritos").font(.headline).foregroundStyle(Theme.ink)
                Spacer()
                Button(favorites.items.isEmpty ? "Elegir" : "Editar") { editing = true }
                    .font(.subheadline.weight(.semibold))
                    .foregroundStyle(Theme.magenta)
                    .frame(minHeight: 44)
            }
            HStack(alignment: .top, spacing: 10) {
                ForEach(0..<ProfileFavorites.limit, id: \.self) { index in
                    if index < favorites.items.count {
                        slot(favorites.items[index])
                    } else {
                        Button { editing = true } label: {
                            RoundedRectangle(cornerRadius: 10, style: .continuous)
                                .strokeBorder(Theme.line, style: StrokeStyle(lineWidth: 1.5, dash: [5, 4]))
                                .aspectRatio(2 / 3, contentMode: .fit)
                                .overlay { Image(systemName: "plus").font(.title3.weight(.semibold)).foregroundStyle(Theme.ink2) }
                        }
                        .buttonStyle(.plain)
                        .frame(maxWidth: .infinity)
                        .accessibilityLabel("Agregar un favorito")
                    }
                }
            }
            if favorites.items.isEmpty {
                Text("Elegí hasta 4 series, autores o personajes para mostrar acá.")
                    .font(.caption)
                    .foregroundStyle(Theme.ink2)
                    .padding(.top, 8)
            }
        }
        .padding(.top, 24)
        .task(id: favorites.items.map(\.id).joined(separator: ",")) { await favorites.loadImages() }
    }

    @ViewBuilder
    private func slot(_ item: FavoriteItem) -> some View {
        let card = VStack(spacing: 6) {
            if item.kind == .series {
                RemoteCover(url: item.image.flatMap { URL(string: $0) })
            } else {
                RemoteCircle(url: item.image.flatMap { URL(string: $0) }, name: item.name)
                    .aspectRatio(1, contentMode: .fit)
                    .padding(.top, 8)
            }
            Text(item.name)
                .font(.caption.weight(.bold))
                .foregroundStyle(Theme.ink)
                .lineLimit(2, reservesSpace: true)
                .multilineTextAlignment(.center)
            Text(item.kind.label)
                .font(.caption2)
                .foregroundStyle(Theme.ink2)
        }
        .frame(maxWidth: .infinity)
        .accessibilityElement(children: .combine)

        switch item.kind {
        case .series:
            NavigationLink(value: CVRoute.series(id: item.cvID, name: item.name)) { card }
                .buttonStyle(CardPressStyle())
                .frame(maxWidth: .infinity)
        case .person:
            NavigationLink(value: CVRoute.person(id: item.cvID, name: item.name)) { card }
                .buttonStyle(CardPressStyle())
                .frame(maxWidth: .infinity)
        case .character:
            NavigationLink(value: CVRoute.character(id: item.cvID, name: item.name)) { card }
                .buttonStyle(CardPressStyle())
                .frame(maxWidth: .infinity)
        }
    }
}

/// Elegir los favoritos.
struct FavoritesEditor: View {
    @Environment(\.dismiss) private var dismiss
    @State private var kind: FavoriteItem.Kind = .series
    @State private var query = ""
    @State private var webResults: [FavoriteItem] = []
    @State private var webDetails: [String: String] = [:]
    @State private var webSearching = false
    @State private var webFailed = false
    private var favorites: ProfileFavorites { ProfileFavorites.shared }
    private var cast: SeriesCast { SeriesCast.shared }
    private var trimmed: String { query.trimmingCharacters(in: .whitespaces) }

    var body: some View {
        let all = ProfileFavorites.candidates(kind)
        let shown = trimmed.isEmpty ? all : all.filter { $0.item.name.localizedCaseInsensitiveContains(trimmed) }
        let shownIDs = Set(shown.map(\.id))
        let fromWeb = webResults.filter { !shownIDs.contains($0.id) }
        NavigationStack {
            List {
                Section {
                    if favorites.items.isEmpty {
                        Text("Todavía no elegiste ninguno.").foregroundStyle(Theme.ink2)
                    }
                    ForEach(favorites.items) { item in
                        HStack {
                            VStack(alignment: .leading, spacing: 2) {
                                Text(item.name).foregroundStyle(Theme.ink)
                                Text(item.kind.label).font(.caption).foregroundStyle(Theme.ink2)
                            }
                            Spacer()
                            Button { favorites.remove(item.id) } label: {
                                Image(systemName: "minus.circle.fill").font(.title3).foregroundStyle(.red)
                            }
                            .buttonStyle(.borderless)
                            .accessibilityLabel("Sacar \(item.name)")
                        }
                    }
                } header: {
                    Text("Tus favoritos (\(favorites.items.count) de \(ProfileFavorites.limit))")
                }

                Section {
                    Picker("Tipo", selection: $kind) {
                        ForEach(FavoriteItem.Kind.allCases) { Text($0.plural).tag($0) }
                    }
                    .pickerStyle(.segmented)
                    .listRowBackground(Color.clear)
                    .listRowInsets(EdgeInsets())
                }

                if trimmed.count >= 3 {
                    Section {
                        if webSearching && fromWeb.isEmpty {
                            HStack(spacing: 8) {
                                ProgressView()
                                Text("Buscando en Comic Vine…").font(.subheadline).foregroundStyle(Theme.ink2)
                            }
                        } else if webFailed {
                            Text("No se pudo buscar en Comic Vine.").font(.subheadline).foregroundStyle(Theme.ink2)
                        } else if fromWeb.isEmpty && !ComicVineKey.current.isEmpty {
                            Text("Comic Vine no encontró otros.").font(.subheadline).foregroundStyle(Theme.ink2)
                        } else if ComicVineKey.current.isEmpty {
                            Text("Cargá tu clave de Comic Vine para buscar más.").font(.subheadline).foregroundStyle(Theme.ink2)
                        }
                        ForEach(fromWeb) { item in
                            row(item, detail: webDetails[item.id])
                        }
                    } header: {
                        Text("En Comic Vine")
                    }
                }

                Section {
                    if cast.loading && kind != .series {
                        HStack(spacing: 8) {
                            ProgressView()
                            Text(kind == .character ? "Sumando los personajes de tus series…" : "Sumando los autores de tus series…")
                                .font(.subheadline).foregroundStyle(Theme.ink2)
                        }
                    }
                    if shown.isEmpty && !(cast.loading && kind != .series) {
                        Text(all.isEmpty ? emptyText : "No hay coincidencias en tus cómics.")
                            .font(.subheadline)
                            .foregroundStyle(Theme.ink2)
                    }
                    ForEach(shown) { candidate in
                        row(candidate.item, count: candidate.count)
                    }
                } header: {
                    Text("De tus cómics")
                } footer: {
                    Text(favorites.isFull
                         ? "Ya tenés \(ProfileFavorites.limit). Sacá uno para elegir otro."
                         : "Salen de tus listas, tu Biblioteca y las series que tenés. Si no está, escribí su nombre para buscarlo en Comic Vine.")
                }
            }
            .searchable(text: $query, prompt: kind == .character ? "Buscar personajes" : kind == .person ? "Buscar autores" : "Buscar series")
            .task(id: kind) {
                if kind != .series { await cast.fill(ProfileFavorites.yourSeries()) }
            }
            .task(id: "\(kind.rawValue)|\(trimmed)") { await searchWeb() }
            .tint(Theme.magenta)
            .navigationTitle("Favoritos")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) { Button("Listo") { dismiss() } }
            }
        }
    }

    private func row(_ item: FavoriteItem, count: Int? = nil, detail: String? = nil) -> some View {
        let chosen = favorites.contains(item)
        return Button { favorites.toggle(item) } label: {
            HStack {
                VStack(alignment: .leading, spacing: 2) {
                    Text(item.name).foregroundStyle(Theme.ink)
                    if let detail, !detail.isEmpty {
                        Text(detail).font(.caption).foregroundStyle(Theme.ink2).lineLimit(1)
                    }
                }
                Spacer()
                if let count { Text("\(count)").font(.caption).foregroundStyle(Theme.ink2) }
                Image(systemName: chosen ? "checkmark.circle.fill" : "circle")
                    .foregroundStyle(chosen ? Theme.magenta : Theme.ink2)
            }
        }
        .disabled(!chosen && favorites.isFull)
        .accessibilityAddTraits(chosen ? .isSelected : [])
    }

    /// Busca en Comic Vine lo que escribiste (con 3 letras o más, al dejar de escribir).
    private func searchWeb() async {
        let text = trimmed
        webFailed = false
        guard text.count >= 3, !ComicVineKey.current.isEmpty else {
            webResults = []
            webSearching = false
            return
        }
        webSearching = true
        try? await Task.sleep(nanoseconds: 600_000_000)
        guard !Task.isCancelled else { return }
        let resource: String
        switch kind {
        case .series: resource = "volume"
        case .person: resource = "person"
        case .character: resource = "character"
        }
        let currentKind = kind
        do {
            let found = try await ComicVineKey.client.searchPage(text, resource: resource, page: 1).results
            guard !Task.isCancelled else { return }
            var details: [String: String] = [:]
            webResults = found.compactMap { result in
                guard let name = result.name, !name.isEmpty else { return nil }
                let image = currentKind == .series ? result.image?.small : result.image?.medium
                let item = FavoriteItem(kind: currentKind, cvID: result.id, name: name, image: image?.absoluteString)
                var parts: [String] = []
                if let real = result.realName, !real.isEmpty, real != name { parts.append(real) }
                if let year = result.startYear, !year.isEmpty { parts.append(year) }
                if let publisher = result.publisher?.name { parts.append(publisher) }
                details[item.id] = parts.joined(separator: " · ")
                return item
            }
            webDetails = details
        } catch {
            guard !Task.isCancelled else { return }
            webResults = []
            webFailed = true
        }
        webSearching = false
    }

    private var emptyText: String {
        switch kind {
        case .series: return "Todavía no hay series en tus listas ni en tu Biblioteca."
        case .person: return "Todavía no hay autores de tus cómics. Escribí un nombre para buscarlo en Comic Vine."
        case .character: return "Todavía no hay personajes de tus cómics. Escribí un nombre para buscarlo en Comic Vine."
        }
    }
}

// MARK: - Estadísticas

struct ProfileStatsScreen: View {
    @State private var allTime = false
    @State private var editingGoal = false
    @AppStorage(ReadingGoal.currentKey) private var goal = 0

    var body: some View {
        let stats = ReadingStats.current()
        let year: Int? = allTime ? nil : ReadingStats.thisYear
        let reads = stats.reads(year: year)
        ScrollView {
            VStack(alignment: .leading, spacing: 0) {
                Picker("Período", selection: $allTime) {
                    Text("En \(String(ReadingStats.thisYear))").tag(false)
                    Text("Siempre").tag(true)
                }
                .pickerStyle(.segmented)
                .padding(.top, 12)

                LazyVGrid(columns: [GridItem(.flexible(), spacing: 10), GridItem(.flexible(), spacing: 10)], spacing: 10) {
                    StatTile(value: ReadingStats.number(reads.count), label: "Cómics leídos")
                    StatTile(value: ReadingStats.number(stats.pages(year: year)), label: "Páginas")
                    StatTile(value: ReadingStats.hoursText(stats.seconds(year: year)), label: "Horas leyendo")
                    StatTile(value: "\(stats.longestStreak(year: year))", label: "Racha más larga (días)",
                             detail: stats.currentStreak > 0 ? "Ahora: \(stats.currentStreak) días seguidos" : nil)
                }
                .padding(.top, 16)

                if !allTime { goalCard(done: reads.count) }

                SectionTitle("Últimas 18 semanas")
                ReadingHeatmap(stats: stats)

                ForEach(ReadingStats.TopKind.allCases, id: \.self) { kind in
                    let top = stats.top(kind, year: year)
                    if !top.isEmpty {
                        SectionTitle(kind.title)
                        TopList(kind: kind, items: top)
                    }
                }

                Text("Cuentan los números que están en Leído en tus listas y tus archivos terminados. Las páginas y las horas salen del historial de lectura de tus archivos. Guionistas y personajes aparecen al abrir la ficha de cada número.")
                    .font(.footnote)
                    .foregroundStyle(Theme.ink2)
                    .padding(.top, 24)
            }
            .padding(.horizontal, 18)
            .padding(.bottom, 30)
        }
        .background { ModernScreenBackground() }
        .navigationTitle("Estadísticas")
        .navigationBarTitleDisplayMode(.inline)
        .sheet(isPresented: $editingGoal) { GoalEditor(goal: $goal) }
    }

    private func goalCard(done: Int) -> some View {
        HStack(spacing: 14) {
            ZStack {
                GoalRing(progress: goal > 0 ? Double(done) / Double(goal) : 0)
                Text(goal > 0 ? "\(min(100, done * 100 / max(goal, 1)))%" : "–")
                    .font(.caption.weight(.heavy))
                    .foregroundStyle(Theme.ink)
            }
            .frame(width: 58, height: 58)
            VStack(alignment: .leading, spacing: 3) {
                Text("Meta de \(String(ReadingStats.thisYear))")
                    .font(.subheadline.weight(.bold))
                    .foregroundStyle(Theme.ink)
                Text(goal > 0
                     ? (done >= goal ? "¡Cumplida! \(done) de \(goal) cómics." : "\(done) de \(goal) cómics. Te faltan \(goal - done).")
                     : "Ponete una meta de cómics para este año.")
                    .font(.caption)
                    .foregroundStyle(Theme.ink2)
            }
            Spacer(minLength: 0)
            Button(goal > 0 ? "Cambiar" : "Poner") { editingGoal = true }
                .font(.subheadline.weight(.semibold))
                .buttonStyle(.bordered)
                .tint(Theme.magenta)
        }
        .padding(14)
        .modernCard(cornerRadius: 14)
        .padding(.top, 12)
    }
}

struct GoalEditor: View {
    @Binding var goal: Int
    @Environment(\.dismiss) private var dismiss
    @State private var value = 24

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    Stepper(value: $value, in: 1...1000, step: value < 20 ? 1 : 5) {
                        Text("\(value) cómics").font(.title3.weight(.bold))
                    }
                    HStack {
                        ForEach([12, 24, 52, 100], id: \.self) { n in
                            Button("\(n)") { value = n }
                                .buttonStyle(.bordered)
                                .frame(maxWidth: .infinity)
                        }
                    }
                } footer: {
                    Text("12 es uno por mes, 52 uno por semana.")
                }
                if goal > 0 {
                    Section {
                        Button("Sacar la meta", role: .destructive) { goal = 0; dismiss() }
                    }
                }
            }
            .tint(Theme.magenta)
            .navigationTitle("Meta de \(String(ReadingStats.thisYear))")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Cancelar") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) { Button("Guardar") { goal = value; dismiss() } }
            }
            .onAppear { if goal > 0 { value = goal } }
        }
        .presentationDetents([.medium])
    }
}

/// Calendario de las últimas 18 semanas: más color = más minutos leídos ese día.
struct ReadingHeatmap: View {
    let stats: ReadingStats
    private static let weeks = 18

    var body: some View {
        let calendar = ReadingStats.calendar
        let minutes = stats.minutesByDay
        let active = stats.activeDays
        let today = calendar.startOfDay(for: Date())
        let thisWeek = calendar.dateInterval(of: .weekOfYear, for: today)?.start ?? today
        let first = calendar.date(byAdding: .weekOfYear, value: -(Self.weeks - 1), to: thisWeek) ?? thisWeek
        let days: [Date] = (0..<(Self.weeks * 7)).compactMap { calendar.date(byAdding: .day, value: $0, to: first) }
        let count = days.filter { $0 <= today && active.contains($0) }.count

        VStack(alignment: .leading, spacing: 8) {
            HStack(alignment: .top, spacing: 3) {
                ForEach(0..<Self.weeks, id: \.self) { week in
                    VStack(spacing: 3) {
                        ForEach(0..<7, id: \.self) { weekday in
                            let date = days[week * 7 + weekday]
                            RoundedRectangle(cornerRadius: 3, style: .continuous)
                                .fill(color(date > today ? nil : minutes[date] ?? (active.contains(date) ? 1 : 0)))
                                .aspectRatio(1, contentMode: .fit)
                        }
                    }
                    .frame(maxWidth: .infinity)
                }
            }
            .accessibilityElement()
            .accessibilityLabel("Leíste \(count) días en las últimas \(Self.weeks) semanas")

            HStack(spacing: 4) {
                Text("\(count) días con lectura").font(.caption).foregroundStyle(Theme.ink2)
                Spacer()
                Text("Menos").font(.caption2).foregroundStyle(Theme.ink2)
                ForEach([0.0, 5, 20, 50, 100], id: \.self) { m in
                    RoundedRectangle(cornerRadius: 2).fill(color(m)).frame(width: 10, height: 10)
                }
                Text("Más").font(.caption2).foregroundStyle(Theme.ink2)
            }
            .accessibilityHidden(true)
        }
        .padding(14)
        .modernCard(cornerRadius: 14)
    }

    /// nil = día que todavía no llegó.
    private func color(_ minutes: Double?) -> Color {
        guard let minutes else { return .clear }
        switch minutes {
        case ..<0.5: return Theme.line.opacity(0.6)
        case ..<15: return Theme.magenta.opacity(0.3)
        case ..<45: return Theme.magenta.opacity(0.55)
        case ..<90: return Theme.magenta.opacity(0.8)
        default: return Theme.magenta
        }
    }
}

/// Lo que más leés, con una barrita.
struct TopList: View {
    let kind: ReadingStats.TopKind
    let items: [ReadingStats.Count]

    var body: some View {
        let most = CGFloat(max(items.first?.count ?? 1, 1))
        VStack(spacing: 0) {
            ForEach(Array(items.enumerated()), id: \.element.id) { index, item in
                let row = HStack(spacing: 10) {
                    Text("\(index + 1)")
                        .font(.subheadline.weight(.heavy))
                        .foregroundStyle(Theme.ink2)
                        .frame(width: 20)
                    VStack(alignment: .leading, spacing: 4) {
                        Text(item.name)
                            .font(.subheadline.weight(.semibold))
                            .foregroundStyle(Theme.ink)
                            .lineLimit(1)
                        GeometryReader { geo in
                            Capsule().fill(Theme.magenta.opacity(0.8))
                                .frame(width: max(6, geo.size.width * CGFloat(item.count) / most))
                        }
                        .frame(height: 5)
                    }
                    Text("\(item.count)")
                        .font(.subheadline.weight(.bold))
                        .foregroundStyle(Theme.ink)
                }
                .padding(.vertical, 8)
                .contentShape(Rectangle())
                .accessibilityElement(children: .combine)

                if let id = item.refID, kind == .series {
                    NavigationLink(value: CVRoute.series(id: id, name: item.name)) { row }.buttonStyle(.plain)
                } else if let id = item.refID, kind == .writers {
                    NavigationLink(value: CVRoute.person(id: id, name: item.name)) { row }.buttonStyle(.plain)
                } else {
                    row
                }
            }
        }
        .padding(.horizontal, 14)
        .padding(.vertical, 6)
        .modernCard(cornerRadius: 14)
    }
}

// MARK: - Medallas

struct MedalsScreen: View {
    private var score: ProfileRouteScore { ProfileRouteScore.shared }

    var body: some View {
        let medals = Medals.all(ReadingStats.current(), route: score.score)
        let earned = medals.filter(\.earned).count
        ScrollView {
            VStack(alignment: .leading, spacing: 0) {
                Text("\(earned) de \(medals.count) medallas")
                    .font(.title3.weight(.heavy))
                    .foregroundStyle(Theme.ink)
                    .padding(.top, 12)
                LazyVGrid(columns: [GridItem(.flexible(), spacing: 10), GridItem(.flexible(), spacing: 10)], spacing: 10) {
                    ForEach(medals) { medal in MedalCard(medal: medal) }
                }
                .padding(.top, 14)
                Text("Las medallas salen de lo que leés en la app (tus listas, tus archivos y el historial) y de las Rutas. Quedan solo en este iPhone.")
                    .font(.footnote)
                    .foregroundStyle(Theme.ink2)
                    .padding(.top, 20)
            }
            .padding(.horizontal, 18)
            .padding(.bottom, 30)
        }
        .background { ModernScreenBackground() }
        .navigationTitle("Medallas")
        .navigationBarTitleDisplayMode(.inline)
        .task { await score.refresh() }
    }
}

/// Cada medalla con sus propios colores (dos tonos para el degradado).
extension Medal {
    var colors: [Color] {
        let pair: (UInt32, UInt32)
        switch id {
        case "leidos-1": pair = (0x60A5FA, 0x22D3EE)
        case "leidos-10": pair = (0x3B82F6, 0x06B6D4)
        case "leidos-50": pair = (0x2563EB, 0x7C3AED)
        case "leidos-100": pair = (0x7C3AED, 0xEC4899)
        case "leidos-250": pair = (0xF59E0B, 0xEF4444)
        case "leidos-500": pair = (0xFACC15, 0xF97316)
        case "racha-3": pair = (0xFDBA74, 0xF97316)
        case "racha-7": pair = (0xFB923C, 0xEF4444)
        case "racha-30": pair = (0xF43F5E, 0xB91C1C)
        case "maraton": pair = (0x4ADE80, 0x0D9488)
        case "noche": pair = (0x6366F1, 0x8B5CF6)
        case "manana": pair = (0xFDE047, 0xFB923C)
        case "serie": pair = (0x2DD4BF, 0x0EA5E9)
        case "comentarista": pair = (0xF472B6, 0xDB2777)
        case "critico": pair = (0xFCD34D, 0xF59E0B)
        case "explorador": pair = (0x38BDF8, 0x10B981)
        case "meta": pair = (0xF87171, 0xEC4899)
        case "era": pair = (0xC084FC, 0x6366F1)
        case "ruta": pair = (0xFB7185, 0xF97316)
        default: pair = (0xA78BFA, 0xEC4899)
        }
        return [Color(hex: pair.0), Color(hex: pair.1)]
    }
}

struct MedalCard: View {
    let medal: Medal

    var body: some View {
        let colors = medal.colors
        VStack(spacing: 8) {
            MedalBadge(medal: medal, size: 62)
                .padding(.top, 4)
            Text(medal.title)
                .font(.subheadline.weight(.bold))
                .foregroundStyle(medal.earned ? Theme.ink : Theme.ink2)
                .multilineTextAlignment(.center)
            Text(medal.detail)
                .font(.caption)
                .foregroundStyle(Theme.ink2)
                .multilineTextAlignment(.center)
                .fixedSize(horizontal: false, vertical: true)
            if let progress = medal.progress {
                Text(progress)
                    .font(.caption2.weight(.bold))
                    .foregroundStyle(colors[1])
                    .multilineTextAlignment(.center)
            }
            Spacer(minLength: 0)
            if medal.earned {
                Text("Ganada")
                    .font(.caption2.weight(.heavy))
                    .foregroundStyle(.white)
                    .padding(.horizontal, 10)
                    .padding(.vertical, 4)
                    .background(Capsule().fill(LinearGradient(colors: colors, startPoint: .leading, endPoint: .trailing)))
            }
        }
        .frame(maxWidth: .infinity, minHeight: 180)
        .padding(12)
        .modernCard(cornerRadius: 14)
        // Las ganadas se tiñen con sus colores; las que faltan quedan apagadas.
        .overlay {
            if medal.earned {
                RoundedRectangle(cornerRadius: 14, style: .continuous)
                    .fill(LinearGradient(colors: [colors[0].opacity(0.22), colors[1].opacity(0.05)], startPoint: .top, endPoint: .bottom))
                    .allowsHitTesting(false)
                RoundedRectangle(cornerRadius: 14, style: .continuous)
                    .strokeBorder(LinearGradient(colors: [colors[0].opacity(0.9), colors[1].opacity(0.5)], startPoint: .topLeading, endPoint: .bottomTrailing), lineWidth: 1.5)
            }
        }
        .shadow(color: medal.earned ? colors[1].opacity(0.3) : .clear, radius: 10, y: 4)
        .accessibilityElement(children: .combine)
        .accessibilityValue(medal.earned ? "Ganada" : "Todavía no")
    }
}

/// El círculo de la medalla: ganada = degradado con sus colores, aro claro y brillo; si falta = gris con un aro punteado de su color.
struct MedalBadge: View {
    let medal: Medal
    var size: CGFloat = 62

    var body: some View {
        let colors = medal.colors
        ZStack {
            if medal.earned {
                Circle()
                    .fill(LinearGradient(colors: colors, startPoint: .topLeading, endPoint: .bottomTrailing))
                    .shadow(color: colors[1].opacity(0.55), radius: 8, y: 3)
                // Brillo arriba, como metal pulido.
                Circle()
                    .fill(LinearGradient(colors: [.white.opacity(0.45), .clear], startPoint: .top, endPoint: .center))
                    .padding(3)
                Circle().strokeBorder(.white.opacity(0.7), lineWidth: 2).padding(4)
                Image(systemName: medal.icon)
                    .font(.system(size: size * 0.4, weight: .bold))
                    .foregroundStyle(.white)
                    .shadow(color: .black.opacity(0.25), radius: 2, y: 1)
            } else {
                Circle().fill(Theme.line.opacity(0.5))
                Circle()
                    .strokeBorder(colors[0].opacity(0.6), style: StrokeStyle(lineWidth: 2, dash: [4, 4]))
                Image(systemName: medal.icon)
                    .font(.system(size: size * 0.4, weight: .bold))
                    .foregroundStyle(Theme.ink2.opacity(0.7))
            }
        }
        .frame(width: size, height: size)
        .accessibilityHidden(true)
    }
}

// MARK: - Tu año en cómics

struct YearSummary {
    let year: Int
    let count: Int
    let pages: Int
    let hours: String
    let streak: Int
    let busiestMonth: (name: String, count: Int)?
    let series: ReadingStats.Count?
    let writer: ReadingStats.Count?
    let character: ReadingStats.Count?
    let publisher: ReadingStats.Count?
    let best: ReadItem?

    init(stats: ReadingStats, year: Int) {
        self.year = year
        let reads = stats.reads(year: year)
        count = reads.count
        pages = stats.pages(year: year)
        hours = ReadingStats.hoursText(stats.seconds(year: year))
        streak = stats.longestStreak(year: year)
        let calendar = ReadingStats.calendar
        var months: [Int: Int] = [:]
        for item in reads { months[calendar.component(.month, from: item.date), default: 0] += 1 }
        if let top = months.max(by: { $0.value != $1.value ? $0.value < $1.value : $0.key > $1.key }) {
            let name = calendar.standaloneMonthSymbols[top.key - 1]
            busiestMonth = (name.prefix(1).uppercased() + name.dropFirst(), top.value)
        } else {
            busiestMonth = nil
        }
        series = stats.top(.series, year: year, limit: 1).first
        writer = stats.top(.writers, year: year, limit: 1).first
        character = stats.top(.characters, year: year, limit: 1).first
        publisher = stats.top(.publishers, year: year, limit: 1).first
        best = reads.filter { $0.rating != nil }.max { ($0.rating ?? 0, $0.date) < ($1.rating ?? 0, $1.date) }
    }

    /// Los renglones (para la pantalla, la imagen y el texto para compartir).
    var lines: [(label: String, value: String)] {
        var result: [(label: String, value: String)] = [
            ("Cómics leídos", ReadingStats.number(count)),
            ("Páginas", ReadingStats.number(pages)),
            ("Horas leyendo", hours),
        ]
        if streak > 1 { result.append(("Racha más larga", "\(streak) días")) }
        if let busiestMonth { result.append(("Mes con más lecturas", "\(busiestMonth.name) (\(busiestMonth.count))")) }
        if let series { result.append(("Serie más leída", series.name)) }
        if let writer { result.append(("Guionista favorito", writer.name)) }
        if let character { result.append(("Personaje que más viste", character.name)) }
        if let publisher { result.append(("Editorial", publisher.name)) }
        if let best, let rating = best.rating { result.append(("Mejor puntuado", "\(best.title) · \(String(repeating: "★", count: rating))")) }
        return result
    }

    var shareText: String {
        "Mi \(year) en cómics\n" + lines.map { "\($0.label): \($0.value)" }.joined(separator: "\n") + "\n\nCómic Unlimited"
    }
}

struct YearReviewScreen: View {
    @State private var year = ReadingStats.thisYear
    @State private var image: UIImage?

    var body: some View {
        let stats = ReadingStats.current()
        let summary = YearSummary(stats: stats, year: year)
        ScrollView {
            VStack(alignment: .leading, spacing: 0) {
                if stats.years.count > 1 {
                    Picker("Año", selection: $year) {
                        ForEach(stats.years, id: \.self) { Text(String($0)).tag($0) }
                    }
                    .pickerStyle(.segmented)
                    .padding(.top, 12)
                }

                YearCard(summary: summary)
                    .padding(.top, 16)

                if summary.count == 0 {
                    Text("Todavía no terminaste cómics en \(String(year)). Cuando termines uno (o lo marques como Leído), aparece acá.")
                        .font(.subheadline)
                        .foregroundStyle(Theme.ink2)
                        .padding(.top, 16)
                }

                if let image {
                    ShareLink(item: Image(uiImage: image),
                              subject: Text("Mi \(String(year)) en cómics"),
                              message: Text(summary.shareText),
                              preview: SharePreview("Mi \(String(year)) en cómics", image: Image(uiImage: image))) {
                        Label("Compartir", systemImage: "square.and.arrow.up")
                            .font(.body.weight(.heavy))
                            .frame(maxWidth: .infinity)
                            .padding(13)
                            .detailButtonBackground(.primary)
                    }
                    .buttonStyle(.plain)
                    .padding(.top, 18)
                }
            }
            .padding(.horizontal, 18)
            .padding(.bottom, 30)
        }
        .background { ModernScreenBackground() }
        .navigationTitle("Tu año en cómics")
        .navigationBarTitleDisplayMode(.inline)
        .task(id: "\(year)-\(summary.count)") {
            let renderer = ImageRenderer(content: YearCard(summary: summary, forImage: true).frame(width: 360))
            renderer.scale = 3
            image = renderer.uiImage
        }
    }
}

/// La tarjeta del año (también se usa para la imagen que se comparte: solo texto, sin portadas).
struct YearCard: View {
    let summary: YearSummary
    var forImage = false

    var body: some View {
        VStack(alignment: .leading, spacing: 14) {
            VStack(alignment: .leading, spacing: 2) {
                Text("Mi \(String(summary.year)) en cómics")
                    .font(.system(.title2, weight: .black).width(Theme.titleWidth))
                Text("\(ReadingStats.number(summary.count)) cómics leídos")
                    .font(.system(.largeTitle, weight: .black).width(Theme.titleWidth))
                    .minimumScaleFactor(0.6)
                    .lineLimit(1)
            }
            ForEach(Array(summary.lines.dropFirst().enumerated()), id: \.offset) { _, line in
                VStack(alignment: .leading, spacing: 1) {
                    Text(line.label.uppercased())
                        .font(.caption2.weight(.heavy))
                        .opacity(0.75)
                    Text(line.value)
                        .font(.headline)
                        .lineLimit(2)
                }
            }
            Text("Cómic Unlimited")
                .font(.caption.weight(.bold))
                .opacity(0.7)
                .padding(.top, 4)
        }
        .foregroundStyle(.white)
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(22)
        .background(
            LinearGradient(colors: [Theme.magenta, Color(red: 0.36, green: 0.2, blue: 0.75)],
                           startPoint: .topLeading, endPoint: .bottomTrailing),
            in: RoundedRectangle(cornerRadius: forImage ? 0 : 22, style: .continuous)
        )
        .environment(\.colorScheme, .dark)
    }
}

// MARK: - Listas y comentarios

struct ProfileListScreen: View {
    let status: RealLibrary.Status
    @State private var query = ""
    @State private var sort = Sort.recent

    enum Sort: String, CaseIterable, Identifiable {
        case recent = "Recientes", alphabetic = "A–Z", rating = "Puntaje"
        var id: String { rawValue }
    }

    var body: some View {
        let all = RealLibrary.shared.entries.values.filter { $0.status == status }
        let filtered = query.isEmpty ? Array(all) : all.filter { $0.title.localizedCaseInsensitiveContains(query) }
        let list: [RealLibrary.Entry] = {
            switch sort {
            case .recent: return filtered.sorted { $0.updated > $1.updated }
            case .alphabetic: return filtered.sorted { $0.title.localizedStandardCompare($1.title) == .orderedAscending }
            case .rating: return filtered.sorted { ($0.rating ?? 0, $0.updated) > ($1.rating ?? 0, $1.updated) }
            }
        }()
        ScrollView {
            LazyVStack(alignment: .leading, spacing: 0) {
                if list.isEmpty {
                    Text(query.isEmpty ? "No hay nada en esta lista." : "No hay coincidencias.")
                        .font(.subheadline)
                        .foregroundStyle(Theme.ink2)
                        .padding(.vertical, 18)
                }
                ForEach(list, id: \.key) { entry in
                    EntryLink(entry: entry) { EntryRow(entry: entry) }
                }
            }
            .padding(.horizontal, 18)
            .padding(.bottom, 30)
        }
        .background { ModernScreenBackground() }
        .searchable(text: $query, prompt: "Buscar en la lista")
        .navigationTitle("\(status.listTitle) (\(all.count))")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .topBarTrailing) {
                Menu {
                    Picker("Orden", selection: $sort) {
                        ForEach(Sort.allCases) { Text($0.rawValue).tag($0) }
                    }
                } label: {
                    Image(systemName: "arrow.up.arrow.down")
                }
                .accessibilityLabel("Ordenar")
            }
        }
    }
}

struct MyReviewsScreen: View {
    var body: some View {
        let reviews = RealLibrary.shared.reviews
        ScrollView {
            LazyVStack(alignment: .leading, spacing: 0) {
                if reviews.isEmpty {
                    Text("Todavía no comentaste ningún cómic. Al terminar uno, aparece \"¿Qué te pareció?\".")
                        .font(.subheadline)
                        .foregroundStyle(Theme.ink2)
                        .padding(.vertical, 18)
                }
                ForEach(reviews, id: \.key) { entry in
                    EntryLink(entry: entry) { ReviewRow(entry: entry) }
                }
            }
            .padding(.horizontal, 18)
            .padding(.bottom, 30)
        }
        .background { ModernScreenBackground() }
        .navigationTitle("Mis comentarios")
        .navigationBarTitleDisplayMode(.inline)
    }
}

struct EntryRow: View {
    let entry: RealLibrary.Entry

    var body: some View {
        HStack(alignment: .center, spacing: 12) {
            RemoteCover(url: entry.coverURL.flatMap { URL(string: $0) })
                .frame(width: 52)
            VStack(alignment: .leading, spacing: 4) {
                if entry.isSeries || entry.isArc {
                    Text(entry.isArc ? "Arco" : "Serie")
                        .font(.caption2.weight(.bold))
                        .padding(.horizontal, 6)
                        .padding(.vertical, 2)
                        .foregroundStyle(Theme.onAccent)
                        .background(Theme.magenta, in: RoundedRectangle(cornerRadius: 4))
                }
                Text(entry.title)
                    .font(.callout.weight(.bold))
                    .foregroundStyle(Theme.ink)
                    .multilineTextAlignment(.leading)
                if entry.rating != nil || entry.thumbs != nil {
                    // Estrellas y manitos juntos, si pusiste los dos.
                    HStack(spacing: 6) {
                        if let rating = entry.rating {
                            (Text(String(repeating: "★", count: rating)).foregroundStyle(Theme.star)
                                + Text(String(repeating: "★", count: 5 - rating)).foregroundStyle(Theme.line))
                        }
                        if let thumbs = entry.thumbs {
                            Text(thumbs < 0 ? "👎" : thumbs == 1 ? "👍" : "👍👍")
                        }
                    }
                    .font(.footnote)
                } else if let writer = entry.writers.first {
                    Text(entry.isSeries ? "De \(writer.name)" : "Guion: \(writer.name)")
                        .font(.footnote)
                        .foregroundStyle(Theme.ink2)
                }
            }
            Spacer(minLength: 0)
            Image(systemName: "chevron.right")
                .font(.footnote.weight(.bold))
                .foregroundStyle(Theme.ink2)
        }
        .padding(.vertical, 10)
        .overlay(alignment: .bottom) { Rectangle().fill(Theme.line).frame(height: 1) }
        .contentShape(Rectangle())
    }
}

extension RealLibrary.Status {
    /// Nombre de la lista ("Leídos" en plural).
    var listTitle: String { self == .read ? "Leídos" : label }
}
