import SwiftUI

// "Descargar los que faltan": en un arco o en una de Mis listas, busca cada número que no tenés
// en tus catálogos (fuentes JSON) y los baja uno tras otro a la Biblioteca.
// Solo une por serie + número (y año, para no confundir series con el mismo nombre de otra época).
// Tu página WordPress no entra acá: sus publicaciones hay que abrirlas una por una.

/// Un número que te falta.
struct WantedIssue: Hashable, Identifiable {
    /// "cv:123" o "serie#número".
    let id: String
    let title: String
    let series: String
    let number: String?
    /// Año de tapa del número (si se sabe).
    let year: Int?

    init(cvID: Int?, series: String, number: String?, date: String?) {
        self.id = cvID.map { "cv:\($0)" } ?? "\(series)#\(number ?? "")"
        self.series = series
        self.number = number
        self.title = CVText.issueTitle(series: series, number: number)
        self.year = date.flatMap { Int($0.prefix(4)) }
    }
}

enum BulkFinder {
    struct Found: Identifiable {
        let wanted: WantedIssue
        let comic: SourceComic
        let sourceName: String
        var id: String { wanted.id }
    }

    /// Serie "limpia" para comparar: sin mayúsculas, tildes, "The", signos ni el año entre paréntesis.
    static func cleanSeries(_ s: String) -> (name: String, year: Int?) {
        var text = s.folding(options: [.caseInsensitive, .diacriticInsensitive], locale: .current)
        var year: Int?
        if let range = text.range(of: #"\((\d{4})\)"#, options: .regularExpression) {
            year = Int(text[range].dropFirst().dropLast())
            text.removeSubrange(range)
        }
        text = text.replacingOccurrences(of: "&", with: " and ")
        let kept = text.unicodeScalars.map { CharacterSet.alphanumerics.contains($0) ? Character($0) : " " }
        var words = String(kept).split(separator: " ").map(String.init)
        if words.first == "the" { words.removeFirst() }
        // "Vol. 3" / "v3" al final: se saca (el año decide la época).
        if let last = words.last, last.first == "v", Int(last.dropFirst()) != nil { words.removeLast() }
        if words.count >= 2, words[words.count - 2] == "vol", Int(words[words.count - 1]) != nil { words.removeLast(2) }
        return (words.joined(separator: " "), year)
    }

    /// Número "limpio": sin "#" ni ceros adelante ("007" → "7", "0" queda "0").
    static func cleanNumber(_ n: String?) -> String {
        guard let n = n?.trimmingCharacters(in: CharacterSet(charactersIn: " #")), !n.isEmpty else { return "" }
        let trimmed = String(n.drop { $0 == "0" })
        return trimmed.isEmpty || trimmed.hasPrefix(".") ? "0" + trimmed : trimmed.lowercased()
    }

    private struct Candidate {
        let comic: SourceComic
        let sourceName: String
        /// Año del número (del campo "year" o del título).
        let issueYear: Int?
        /// Año de comienzo de la serie, si la serie dice "(1998)".
        let volumeYear: Int?
    }

    /// Para cada número que falta, el cómic de tus catálogos que le corresponde (si hay).
    static func find(_ wanted: [WantedIssue], in sources: [SavedSource]) -> (found: [Found], missing: [WantedIssue]) {
        var index: [String: [Candidate]] = [:]
        for source in sources {
            for comic in source.manifest.comics {
                guard URL(string: comic.download)?.scheme?.lowercased() == "https" else { continue }
                var series = comic.series
                var number = comic.number
                var issueYear = comic.year.flatMap { Int($0.prefix(4)) }
                if series == nil || number == nil {
                    // Sin serie o número: se leen del título, como el nombre de un archivo.
                    let info = FileNameInfo(comic.title)
                    series = series ?? info.series
                    number = number ?? info.number
                    issueYear = issueYear ?? info.year
                }
                guard let series, let number else { continue }
                let clean = cleanSeries(series)
                guard !clean.name.isEmpty else { continue }
                let key = clean.name + "#" + cleanNumber(number)
                index[key, default: []].append(Candidate(comic: comic, sourceName: source.manifest.name,
                                                          issueYear: issueYear, volumeYear: clean.year))
            }
        }

        var found: [Found] = []
        var missing: [WantedIssue] = []
        for item in wanted {
            let clean = cleanSeries(item.series)
            let key = clean.name + "#" + cleanNumber(item.number)
            guard let candidates = index[key], let pick = choose(candidates, year: item.year ?? clean.year) else {
                missing.append(item)
                continue
            }
            found.append(Found(wanted: item, comic: pick.comic, sourceName: pick.sourceName))
        }
        return (found, missing)
    }

    /// Entre los de la misma serie y número, el de la misma época. Si no se puede saber, ninguno
    /// (mejor no bajar nada que bajar el de otra serie con el mismo nombre).
    private static func choose(_ candidates: [Candidate], year: Int?) -> Candidate? {
        guard let year else { return candidates.count == 1 ? candidates[0] : nil }
        // 1) Año del número a 1 año o menos.
        let byIssue = candidates.compactMap { c in c.issueYear.map { (c, abs($0 - year)) } }
            .filter { $0.1 <= 1 }
            .min { $0.1 < $1.1 }
        if let byIssue { return byIssue.0 }
        // 2) Serie que empezó antes (o el mismo año): la más nueva de esas.
        let byVolume = candidates.filter { $0.issueYear == nil }
            .compactMap { c in c.volumeYear.map { (c, $0) } }
            .filter { $0.1 <= year + 1 }
            .max { $0.1 < $1.1 }
        if let byVolume { return byVolume.0 }
        // 3) Sin años en ningún lado y uno solo: ese.
        if candidates.count == 1, candidates[0].issueYear == nil, candidates[0].volumeYear == nil {
            return candidates[0]
        }
        return nil
    }
}

// MARK: - Botón

/// "Descargar los que faltan (N)". Solo aparece si te falta alguno y tenés catálogos.
struct MissingDownloadButton: View {
    let name: String
    let wanted: [WantedIssue]
    @State private var open = false
    private var store: SourceStore { SourceStore.shared }

    var body: some View {
        if !wanted.isEmpty && !store.sources.isEmpty {
            Button { open = true } label: {
                Label("Descargar los que faltan (\(wanted.count))", systemImage: "arrow.down.circle")
                    .font(.subheadline.weight(.bold))
                    .frame(maxWidth: .infinity)
                    .padding(11)
                    .detailButtonBackground(.secondary)
            }
            .buttonStyle(.plain)
            .sheet(isPresented: $open) {
                MissingDownloadSheet(name: name, wanted: wanted)
            }
        }
    }
}

// MARK: - Ventana

struct MissingDownloadSheet: View {
    let name: String
    let wanted: [WantedIssue]
    @Environment(\.dismiss) private var dismiss
    @State private var result: (found: [BulkFinder.Found], missing: [WantedIssue])?
    private var store: SourceStore { SourceStore.shared }

    var body: some View {
        NavigationStack {
            List {
                if let result {
                    content(result)
                } else {
                    ProgressView().frame(maxWidth: .infinity)
                }
            }
            .navigationTitle("Descargar los que faltan")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) { Button("Listo") { dismiss() } }
            }
            .task {
                let sources = store.sources
                result = BulkFinder.find(wanted, in: sources)
            }
        }
        .presentationDetents([.large])
    }

    @ViewBuilder
    private func content(_ result: (found: [BulkFinder.Found], missing: [WantedIssue])) -> some View {
        let pending = result.found.filter { f in
            !store.downloaded.contains(f.comic.download) && store.progress[f.comic.download] == nil
                && !store.queued.contains(f.comic.download)
        }
        let busy = result.found.contains { store.progress[$0.comic.download] != nil || store.queued.contains($0.comic.download) }
        Section {
            VStack(alignment: .leading, spacing: 10) {
                Text(name).font(.headline).foregroundStyle(Theme.ink)
                Text("Te faltan \(wanted.count). En tus catálogos encontré \(result.found.count).")
                    .font(.subheadline)
                    .foregroundStyle(Theme.ink2)
                if !pending.isEmpty {
                    Button {
                        store.downloadAll(pending.map(\.comic))
                    } label: {
                        Label(pending.count == 1 ? "Descargar 1" : "Descargar los \(pending.count)",
                              systemImage: "arrow.down.circle.fill")
                            .font(.body.weight(.heavy))
                            .frame(maxWidth: .infinity)
                            .padding(12)
                            .detailButtonBackground(.primary)
                    }
                    .buttonStyle(.plain)
                }
                if busy {
                    Button("Cancelar los que esperan", role: .destructive) { store.cancelQueue() }
                        .font(.subheadline.weight(.semibold))
                }
            }
            .padding(.vertical, 4)
        } footer: {
            Text("Se bajan de a uno y van a la Biblioteca. Podés cerrar esta ventana: siguen bajando mientras la app esté abierta.")
        }

        if !result.found.isEmpty {
            Section("Encontrados (\(result.found.count))") {
                ForEach(result.found) { found in
                    VStack(alignment: .leading, spacing: 0) {
                        Text("\(found.wanted.title) · de \"\(found.sourceName)\"")
                            .font(.caption.weight(.semibold))
                            .foregroundStyle(Theme.ink2)
                            .padding(.top, 6)
                        SourceComicRow(comic: found.comic)
                    }
                    .listRowSeparator(.hidden)
                }
            }
        }

        if !result.missing.isEmpty {
            Section {
                ForEach(result.missing) { item in
                    Text(item.title).font(.subheadline).foregroundStyle(Theme.ink2)
                }
            } header: {
                Text("No están en tus catálogos (\(result.missing.count))")
            } footer: {
                Text("Para estos, abrí la ficha de cada uno → Descargar: ahí también se busca en tu página WordPress y podés probar con otras palabras.")
            }
        }
    }
}
