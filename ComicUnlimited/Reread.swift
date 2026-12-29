import SwiftUI

// Volver a leer: al terminar un cómic, si los que siguen ya los leíste, la app avisa cuáles y cuándo,
// y se elige entre saltearlos o volver a leerlos.
// Releer no borra nada: siguen en Leído, con sus estrellas, comentarios, puntos y medallas.

/// Un cómic que sigue y ya leíste. `key`: "cv:ID" (Comic Vine) o "file:ID" (un archivo tuyo sin ficha).
struct SkippedIssue: Hashable {
    let key: String
    let title: String
    let date: Double?
}

/// Los que elegiste volver a leer y todavía no terminaste otra vez: no se saltean.
@MainActor
@Observable
final class RereadPlan {
    static let shared = RereadPlan()
    private static let storageKey = "reread.pending"

    private(set) var keys: Set<String>

    private init() {
        keys = Set(UserDefaults.standard.stringArray(forKey: Self.storageKey) ?? [])
    }

    /// Los números de Comic Vine que están esperando que los releas.
    var issues: Set<Int> {
        Set(keys.compactMap { $0.hasPrefix("cv:") ? Int($0.dropFirst(3)) : nil })
    }

    func add(_ items: [SkippedIssue]) { set(keys.union(items.map(\.key))) }

    /// Los terminaste otra vez.
    func done(_ finished: [String]) {
        guard !keys.isDisjoint(with: finished) else { return }
        set(keys.subtracting(finished))
    }

    func clear() { set([]) }

    private func set(_ new: Set<String>) {
        keys = new
        UserDefaults.standard.set(new.sorted(), forKey: Self.storageKey)
    }

    static func keys(_ comic: LocalComic) -> [String] {
        let ids = [comic.cvIssueID].compactMap { $0 } + (comic.contents ?? []).map(\.cvID)
        return ids.isEmpty ? ["file:\(comic.id)"] : ids.map { "cv:\($0)" }
    }

    /// Cuándo leíste un número (nil si no quedó guardado, por ejemplo en las marcas de versiones viejas).
    static func readDate(_ cvID: Int) -> Double? {
        if let entry = RealLibrary.shared.entry("issue-\(cvID)"), entry.status == .read { return entry.finishedAt }
        return LocalLibrary.shared.items.first { comic in
            comic.isFinished && (comic.cvIssueID == cvID || comic.contents?.contains { $0.cvID == cvID } == true)
        }?.lastOpened
    }
}

/// Las frases del aviso.
enum SkipText {
    /// "Fallen Son #1, #2 y #3", "Thor #80 y 6 más".
    static func names(_ titles: [String], limit: Int = 4) -> String {
        let shown = titles.count > limit + 1 ? Array(titles.prefix(limit)) : titles
        var series: String?
        var parts: [String] = []
        for title in shown {
            let cut = title.range(of: " #", options: .backwards)
            let name = cut.map { String(title[..<$0.lowerBound]) }
            if let cut, let name, name == series {
                parts.append("#" + title[cut.upperBound...])
            } else {
                parts.append(title)
            }
            series = name
        }
        if shown.count < titles.count { parts.append("\(titles.count - shown.count) más") }
        guard let last = parts.last, parts.count > 1 else { return parts.first ?? "" }
        return parts.dropLast().joined(separator: ", ") + " y " + last
    }

    /// "el 12 de marzo de 2025" o "entre el … y el …"; vacío si no se sabe.
    static func dates(_ dates: [Double?]) -> String {
        let known = dates.compactMap { $0 }.sorted()
        guard let first = known.first, let last = known.last else { return "" }
        if known.count < dates.count { return "el último, el \(day(last))" }
        return day(first) == day(last) ? "el \(day(last))" : "entre el \(day(first)) y el \(day(last))"
    }

    private static let formatter: DateFormatter = {
        let formatter = DateFormatter()
        formatter.locale = Locale(identifier: "es")
        formatter.dateFormat = "d 'de' MMMM 'de' yyyy"
        return formatter
    }()

    private static func day(_ time: Double) -> String {
        formatter.string(from: Date(timeIntervalSince1970: time))
    }

    static func title(_ count: Int) -> String {
        count == 1 ? "El que sigue ya lo leíste" : "Los \(count) que siguen ya los leíste"
    }

    static func detail(_ items: [SkippedIssue]) -> String {
        let when = dates(items.map(\.date))
        return names(items.map(\.title)) + (when.isEmpty ? "." : " · \(when).")
    }

    /// El texto de la ventana: cuáles, cuándo y con cuál se sigue.
    static func message(_ upcoming: MarvelNext.Upcoming) -> String {
        detail(upcoming.skipped) + (upcoming.next.map { "\n\nSi los salteás, seguís con \($0.query.title)." } ?? "")
    }

    static func again(_ count: Int) -> String { count == 1 ? "Volver a leerlo" : "Volver a leerlos" }
}

/// El aviso al terminar: qué cómics se van a saltear y los dos botones.
/// `nextTitle` = con cuál se sigue si los salteás (nil = no hay ninguno sin leer después).
struct SkipCard: View {
    let skipped: [SkippedIssue]
    let nextTitle: String?
    let onSkip: () -> Void
    let onAgain: () -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            Text(SkipText.title(skipped.count))
                .font(.headline.weight(.heavy))
                .foregroundStyle(Theme.ink)
            Text(SkipText.detail(skipped))
                .font(.subheadline)
                .foregroundStyle(Theme.ink2)
                .fixedSize(horizontal: false, vertical: true)
            if let nextTitle {
                Button(action: onSkip) {
                    Text("Saltear")
                        .font(.body.weight(.heavy))
                        .foregroundStyle(Theme.onAccent)
                        .frame(maxWidth: .infinity, minHeight: 46)
                        .background(Theme.magenta, in: RoundedRectangle(cornerRadius: 14, style: .continuous))
                }
                Text("Seguís con \(nextTitle)")
                    .font(.caption)
                    .foregroundStyle(Theme.ink2)
            }
            Button(action: onAgain) {
                Text(SkipText.again(skipped.count))
                    .font(.body.weight(.bold))
                    .foregroundStyle(Theme.ink)
                    .frame(maxWidth: .infinity, minHeight: 46)
                    .background(Theme.chip, in: RoundedRectangle(cornerRadius: 14, style: .continuous))
            }
        }
        .buttonStyle(.plain)
        .multilineTextAlignment(.leading)
        .padding(14)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(Theme.card, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
        .overlay(RoundedRectangle(cornerRadius: 16, style: .continuous).stroke(Theme.line))
    }
}

/// Mientras releés: cuántos quedan, y dejar de releer.
struct RereadingNote: View {
    var color: Color = Theme.ink2

    var body: some View {
        let left = RereadPlan.shared.keys.count
        if left > 0 {
            Button { RereadPlan.shared.clear() } label: {
                Text((left == 1 ? "Te queda 1 para volver a leer" : "Te quedan \(left) para volver a leer") + " · Saltear")
                    .font(.footnote)
                    .foregroundStyle(color)
                    .frame(minHeight: 44)
            }
            .buttonStyle(.plain)
        }
    }
}
