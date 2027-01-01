import SwiftUI
import Observation

// Historial de lectura: cada vez que leés un cómic (de tu biblioteca o en Marvel Comics) se anota cuándo,
// de qué página a qué página y cuánto tiempo. Se ve en Perfil → Historial de lectura.
// Queda en el iPhone y, si la usás, en tu cuenta (solo para vos).

struct ReadingSession: Codable, Identifiable, Hashable {
    var id = UUID()
    let comicID: String
    var title: String
    /// Cuándo empezó y terminó (segundos desde 1970).
    let start: Double
    var end: Double
    /// Primera y última página que viste (la primera es 0).
    var fromPage: Int
    var toPage: Int
    /// Cuántas páginas distintas viste.
    var pages: Int
    /// Llegaste al final del cómic.
    var finished: Bool
    /// Lo leíste en Marvel Comics: su código de Comic Vine y el link de su tapa (en tus archivos, nil).
    var cvID: Int? = nil
    var cover: String? = nil

    static func marvelID(_ cvID: Int) -> String { "marvel-\(cvID)" }

    var seconds: Double { max(0, end - start) }
}

@MainActor
@Observable
final class ReadingHistory {
    static let shared = ReadingHistory()
    /// Como mucho se guardan estas lecturas (las más viejas se borran).
    private static let limit = 3000

    /// Lo más nuevo primero.
    private(set) var sessions: [ReadingSession]

    private static let file: URL = {
        let base = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
        try? FileManager.default.createDirectory(at: base, withIntermediateDirectories: true)
        return base.appendingPathComponent("historial.json")
    }()

    private init() {
        if let data = try? Data(contentsOf: Self.file),
           let saved = try? JSONDecoder().decode([ReadingSession].self, from: data) {
            sessions = saved
        } else {
            sessions = []
        }
    }

    /// Anota una lectura. Si es el mismo cómic que la anterior y la retomaste enseguida
    /// (menos de 10 minutos después), se suma a esa en vez de crear otra.
    func record(_ session: ReadingSession) {
        if var last = sessions.first, last.comicID == session.comicID, last.pages > 0, session.start - last.end < 600 {
            last.end = session.end
            last.fromPage = min(last.fromPage, session.fromPage)
            last.toPage = max(last.toPage, session.toPage)
            // Las que volviste a ver no se cuentan dos veces.
            last.pages = min(last.pages + session.pages, last.toPage - last.fromPage + 1)
            last.finished = last.finished || session.finished
            last.title = session.title
            sessions[0] = last
        } else {
            sessions.insert(session, at: 0)
            if sessions.count > Self.limit { sessions.removeLast(sessions.count - Self.limit) }
        }
        save()
    }

    /// Una sola vez: lo que habías terminado en Marvel Comics antes de que el historial lo anotara. De eso solo se
    /// sabe el día y la hora en que quedó en Leído (sin páginas ni tiempo).
    func addOldMarvelReads() {
        let done = "history.oldMarvelReads"
        guard !UserDefaults.standard.bool(forKey: done) else { return }
        UserDefaults.standard.set(true, forKey: done)
        let known = Set(sessions.filter(\.finished).compactMap { $0.cvID ?? LocalLibrary.shared.item($0.comicID)?.cvIssueID })
        let old = RealLibrary.shared.entries.values.compactMap { entry -> ReadingSession? in
            guard entry.isIssue, entry.status == .read, let date = entry.readDate,
                  MarvelLinks.shared.id(forCV: entry.id) != nil, !known.contains(entry.id) else { return nil }
            return ReadingSession(comicID: ReadingSession.marvelID(entry.id), title: entry.title, start: date, end: date,
                                  fromPage: 0, toPage: 0, pages: 0, finished: true, cvID: entry.id, cover: entry.coverURL)
        }
        guard !old.isEmpty else { return }
        sessions = Array((sessions + old).sorted { $0.start > $1.start }.prefix(Self.limit))
        save()
    }

    func remove(_ id: UUID) {
        sessions.removeAll { $0.id == id }
        save()
    }

    /// Lo que llegó de tu cuenta (otro teléfono).
    func restore(_ put: [ReadingSession], drop: Set<String>) {
        let ids = Set(put.map(\.id)).union(drop.compactMap { UUID(uuidString: $0) })
        sessions = Array((sessions.filter { !ids.contains($0.id) } + put).sorted { $0.start > $1.start }.prefix(Self.limit))
        save()
    }

    func clear() {
        sessions = []
        AccountProgress.shared.cleared("hist")
        save()
    }

    /// Cuántos segundos tardás por página, según tus lecturas (para "quedan ~N min").
    /// Usa las de 3 páginas o más; sin datos, 25 segundos.
    var secondsPerPage: Double {
        var total = 0.0
        var pages = 0
        for session in sessions.prefix(200) where session.pages >= 3 && session.cvID == nil {
            // Si dejaste el lector abierto mucho rato, no cuenta de más.
            total += min(session.seconds, Double(session.pages) * 120)
            pages += session.pages
        }
        guard pages >= 10 else { return 25 }
        return min(max(total / Double(pages), 5), 120)
    }

    /// Lecturas desde `date`.
    func since(_ date: Date) -> [ReadingSession] {
        let limit = date.timeIntervalSince1970
        return sessions.filter { $0.start >= limit }
    }

    private func save() {
        AccountProgress.shared.changed()
        if let data = try? JSONEncoder().encode(sessions) {
            try? data.write(to: Self.file, options: .atomic)
        }
    }

    // MARK: Textos

    static func duration(_ seconds: Double) -> String {
        let minutes = Int(seconds / 60)
        if minutes < 1 { return "menos de 1 min" }
        if minutes < 60 { return "\(minutes) min" }
        let h = minutes / 60, m = minutes % 60
        return m == 0 ? "\(h) h" : "\(h) h \(m) min"
    }

    /// "Esta semana: 3 cómics, 120 páginas, 2 h 10 min"
    static func summary(_ list: [ReadingSession]) -> String {
        guard !list.isEmpty else { return "Todavía no leíste nada." }
        let comics = Set(list.map(\.comicID)).count
        let pages = list.reduce(0) { $0 + $1.pages }
        let time = list.reduce(0) { $0 + $1.seconds }
        return "\(comics) \(comics == 1 ? "cómic" : "cómics"), \(pages) \(pages == 1 ? "página" : "páginas"), \(duration(time))"
    }

    static var weekStart: Date {
        Calendar.current.date(byAdding: .day, value: -7, to: Date()) ?? Date()
    }
}

// MARK: - Lo que leés en Marvel Comics

/// Junta las páginas que vas viendo en el lector de Marvel y, al terminar el cómic, pasar a otro o salir, lo anota en
/// el historial. Solo usa "en qué página vas" (`MarvelPage`), que la app ya sabía.
@MainActor
final class MarvelSessionLog {
    static let shared = MarvelSessionLog()

    private struct Current {
        let cvID: Int
        let title: String
        let cover: String?
        let start = Date()
        var seen: Set<Int> = []
    }

    private var current: Current?

    /// Estás viendo la página `page` (la primera es 1).
    func page(_ page: Int, cvID: Int, query: MarvelQuery) {
        guard page > 0 else { return }
        if current?.cvID != cvID {
            close()
            current = Current(cvID: cvID, title: query.title,
                              cover: query.cover?.absoluteString ?? MarvelReading.shared.entries[cvID]?.cover)
        }
        current?.seen.insert(page - 1)
    }

    /// Lo terminaste.
    func finish(cvID: Int) {
        if current?.cvID == cvID { close(finished: true) }
    }

    /// Cerraste el lector, saliste de la app o pasaste a otro cómic. Como en tus archivos: se anota si pasaste
    /// alguna página, lo terminaste o estuviste al menos 30 segundos.
    func close(finished: Bool = false) {
        guard let current else { return }
        self.current = nil
        let now = Date()
        guard let first = current.seen.min(), let last = current.seen.max(),
              current.seen.count > 1 || finished || now.timeIntervalSince(current.start) >= 30 else { return }
        ReadingHistory.shared.record(ReadingSession(
            comicID: ReadingSession.marvelID(current.cvID), title: current.title,
            start: current.start.timeIntervalSince1970, end: now.timeIntervalSince1970,
            fromPage: first, toPage: last, pages: current.seen.count, finished: finished,
            cvID: current.cvID, cover: current.cover))
    }
}

// MARK: - Pantalla del historial

struct ReadingHistoryView: View {
    private var history: ReadingHistory { ReadingHistory.shared }
    @State private var confirmClear = false

    private static let dayFormat: DateFormatter = {
        let f = DateFormatter()
        f.locale = Locale(identifier: "es")
        f.setLocalizedDateFormatFromTemplate("EEEEdMMMMyyyy")
        return f
    }()

    private static let timeFormat: DateFormatter = {
        let f = DateFormatter()
        f.locale = Locale(identifier: "es")
        f.timeStyle = .short
        return f
    }()

    private struct Day: Identifiable {
        let id: Date
        let sessions: [ReadingSession]
    }

    private var days: [Day] {
        let calendar = Calendar.current
        let grouped = Dictionary(grouping: history.sessions) {
            calendar.startOfDay(for: Date(timeIntervalSince1970: $0.start))
        }
        return grouped.keys.sorted(by: >).map { Day(id: $0, sessions: grouped[$0] ?? []) }
    }

    private func title(for day: Date) -> String {
        let calendar = Calendar.current
        if calendar.isDateInToday(day) { return "Hoy" }
        if calendar.isDateInYesterday(day) { return "Ayer" }
        return Self.dayFormat.string(from: day).capitalized(with: Locale(identifier: "es"))
    }

    var body: some View {
        List {
            Section {
                VStack(alignment: .leading, spacing: 4) {
                    Text("Últimos 7 días").font(.caption.weight(.bold)).foregroundStyle(Theme.ink2)
                    Text(ReadingHistory.summary(history.since(ReadingHistory.weekStart)))
                        .font(.subheadline.weight(.semibold))
                }
                .padding(.vertical, 2)
            }

            if history.sessions.isEmpty {
                Section {
                    Text("Cuando leas un cómic, aparece acá: cuándo, qué páginas y cuánto tiempo.")
                        .font(.subheadline)
                        .foregroundStyle(Theme.ink2)
                }
            }

            ForEach(days) { day in
                Section(title(for: day.id)) {
                    ForEach(day.sessions) { session in
                        row(session)
                            .swipeActions {
                                Button(role: .destructive) { history.remove(session.id) } label: {
                                    Label("Borrar", systemImage: "trash")
                                }
                            }
                    }
                }
            }
        }
        .navigationTitle("Historial de lectura")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            if !history.sessions.isEmpty {
                ToolbarItem(placement: .topBarTrailing) {
                    Button("Borrar todo", role: .destructive) { confirmClear = true }
                }
            }
        }
        .confirmationDialog("¿Borrar todo el historial?", isPresented: $confirmClear, titleVisibility: .visible) {
            Button("Borrar historial", role: .destructive) { history.clear() }
        } message: {
            Text("Solo se borra la lista de lecturas. Tus cómics, por dónde vas y tus listas no cambian.")
        }
    }

    /// "19:53 · págs. 1–22 · 44 min" (solo la hora si no se sabe qué páginas).
    private func details(_ session: ReadingSession) -> String {
        let time = Self.timeFormat.string(from: Date(timeIntervalSince1970: session.start))
        guard session.pages > 0 else { return time }
        return "\(time) · págs. \(session.fromPage + 1)–\(session.toPage + 1) · \(ReadingHistory.duration(session.seconds))"
    }

    @ViewBuilder
    private func row(_ session: ReadingSession) -> some View {
        let comic = LocalLibrary.shared.item(session.comicID)
        let content = HStack(spacing: 12) {
            if let comic {
                LocalCover(comic: comic).frame(width: 42)
            } else if session.cvID != nil {
                RemoteCover(url: session.cover.flatMap { URL(string: $0) }).frame(width: 42)
            } else {
                Image(systemName: "book.closed")
                    .foregroundStyle(Theme.ink2)
                    .frame(width: 42, height: 63)
                    .background(Theme.chip, in: RoundedRectangle(cornerRadius: 4))
            }
            VStack(alignment: .leading, spacing: 3) {
                Text(comic?.displayTitle ?? session.title)
                    .font(.subheadline.weight(.bold))
                    .foregroundStyle(Theme.ink)
                    .lineLimit(2)
                Text(details(session))
                    .font(.caption)
                    .foregroundStyle(Theme.ink2)
                if session.cvID != nil {
                    Text("En Marvel Comics").font(.caption).foregroundStyle(Theme.ink2)
                }
                if session.finished {
                    Label("Lo terminaste", systemImage: "checkmark.circle.fill")
                        .font(.caption.weight(.semibold))
                        .foregroundStyle(Theme.magenta)
                } else if comic == nil && session.cvID == nil {
                    Text("Ya no está en tu biblioteca").font(.caption).foregroundStyle(Theme.ink2)
                }
            }
        }
        if let comic, let issueID = comic.cvIssueID {
            NavigationLink(value: CVRoute.issue(id: issueID, title: comic.displayTitle)) { content }
        } else if let comic {
            NavigationLink(value: LibraryRoute.localComic(comic.id)) { content }
        } else if let issueID = session.cvID {
            NavigationLink(value: CVRoute.issue(id: issueID, title: session.title)) { content }
        } else {
            content
        }
    }
}
