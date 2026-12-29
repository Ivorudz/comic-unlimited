import Foundation
import Observation

/// Guionistas y personajes de los números que leíste (`elenco.json`), para las estadísticas.
/// Van todos: Comic Vine los manda por orden alfabético, así que los 3 primeros no dicen quién protagoniza.
@MainActor
@Observable
final class IssueCast {
    static let shared = IssueCast()

    private struct Issue: Codable {
        var c: [Int]
        var w: [Int]
    }
    private struct Saved: Codable {
        var characters: [Int: String] = [:]
        var people: [Int: String] = [:]
        var issues: [Int: Issue] = [:]
    }

    private var saved = Saved()
    @ObservationIgnored private let file = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
        .appendingPathComponent("elenco.json")

    private init() {
        if let data = try? Data(contentsOf: file), let old = try? JSONDecoder().decode(Saved.self, from: data) { saved = old }
    }

    func has(_ issue: Int) -> Bool { saved.issues[issue] != nil }

    /// Los personajes de un número (nil si todavía no se preguntó).
    func characters(_ issue: Int) -> [RealLibrary.Ref]? {
        saved.issues[issue].map { $0.c.compactMap { id in saved.characters[id].map { RealLibrary.Ref(id: id, name: $0) } } }
    }

    func writers(_ issue: Int) -> [RealLibrary.Ref] {
        (saved.issues[issue]?.w ?? []).compactMap { id in saved.people[id].map { RealLibrary.Ref(id: id, name: $0) } }
    }

    func save(_ d: CVIssueDetail) {
        var issue = Issue(c: [], w: [])
        for ref in (d.characterCredits ?? []).prefix(150) {
            guard let name = ref.name, !issue.c.contains(ref.id) else { continue }
            saved.characters[ref.id] = name
            issue.c.append(ref.id)
        }
        for ref in RealLibrary.makeEntry(d).writers {
            saved.people[ref.id] = ref.name
            issue.w.append(ref.id)
        }
        saved.issues[d.id] = issue
        if let data = try? JSONEncoder().encode(saved) {
            try? FileManager.default.createDirectory(at: file.deletingLastPathComponent(), withIntermediateDirectories: true)
            try? data.write(to: file, options: .atomic)
        }
    }
}

/// Las series de un personaje cuando Comic Vine manda la lista cortada (pasa con los que salen en miles de números:
/// Iron Man, con más de 11.000, traía una sola). Se arma con las series que llevan su nombre y una muestra de sus números.
enum CharacterWorks {
    static func isCut(series: Int, appearances: Int) -> Bool { appearances > 0 && series * 100 < appearances }

    /// Hasta 500 números repartidos por toda su historia. Cada vuelta trae otros; vacío = ya se vieron todos.
    static func sample(_ ids: [Int], round: Int, size: Int = 500) -> [Int] {
        var step = max(1, (ids.count + size - 1) / size)
        if step > 1 && step % 7 == 0 { step += 1 }
        guard round < step else { return [] }
        let offset = (round * 7) % step
        return stride(from: offset, to: ids.count, by: step).map { ids[$0] }
    }

    /// "Blade" sí en "Blade: Vampire Hunter", no en "Bladerunner".
    static func hasName(_ series: String?, _ character: String?) -> Bool {
        func words(_ text: String?) -> [String] {
            (text ?? "").lowercased().split { !$0.isLetter && !$0.isNumber }.map(String.init)
        }
        let name = words(character), all = words(series)
        guard !name.isEmpty, all.count >= name.count else { return false }
        return (0...(all.count - name.count)).contains { Array(all[$0..<($0 + name.count)]) == name }
    }
}
