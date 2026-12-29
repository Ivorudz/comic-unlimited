import SwiftUI

// Autores de un cómic: fila con foto, nombre y qué hizo cada uno (como los personajes).
// Al tocar una persona: su ficha con sus obras (series de Comic Vine) y, en cada serie,
// qué hizo ahí y en qué números trabajó.
// Datos y fotos: Comic Vine. Las fotos se cargan de internet al verlas (como las portadas).

// MARK: - Fila de autores

/// Fila deslizable de autores del número: foto redonda, nombre y roles. Tocar abre su ficha.
struct PeopleStrip: View {
    let credits: [CVText.CreditLine]
    /// Serie de este número: lo que hizo cada uno acá se anota para su ficha.
    let volumeID: Int?
    @State private var info: [Int: CVImageItem] = [:]

    var body: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(alignment: .top, spacing: 14) {
                ForEach(credits) { credit in
                    NavigationLink(value: CVRoute.person(id: credit.personID, name: credit.name)) {
                        VStack(spacing: 5) {
                            RemoteCircle(url: info[credit.personID]?.image?.small, name: credit.name)
                                .frame(width: 72, height: 72)
                            Text(credit.name)
                                .font(.caption.weight(.semibold))
                                .foregroundStyle(Theme.ink)
                                .lineLimit(2)
                                .multilineTextAlignment(.center)
                            if !credit.roleList.isEmpty {
                                Text(credit.roles)
                                    .font(.caption2)
                                    .foregroundStyle(Theme.ink2)
                                    .lineLimit(2)
                                    .multilineTextAlignment(.center)
                            }
                        }
                        .frame(width: 88)
                    }
                    .buttonStyle(CardPressStyle())
                    .accessibilityElement(children: .ignore)
                    .accessibilityLabel(credit.roleList.isEmpty ? credit.name : "\(credit.name), \(credit.roles)")
                    .accessibilityAddTraits(.isButton)
                }
            }
            .padding(.horizontal, 18)
        }
        .padding(.horizontal, -18)
        .task {
            if let volumeID {
                for credit in credits where !credit.roleList.isEmpty {
                    PersonRoles.shared.add(credit.roleList, person: credit.personID, volume: volumeID)
                }
            }
            guard info.isEmpty, !ComicVineKey.current.isEmpty else { return }
            let items = (try? await ComicVineKey.client.people(ids: credits.map(\.personID))) ?? []
            info = Dictionary(items.map { ($0.id, $0) }, uniquingKeysWith: { first, _ in first })
        }
    }
}

// MARK: - Qué hizo cada persona en cada serie

/// Lo que hizo cada persona en cada serie ("Guion, Portada"), guardado en la carpeta de caché
/// para no volver a preguntarle a Comic Vine. Sale de las fichas de los números que viste
/// y de unos pocos números de la serie que se revisan al abrir "qué hizo acá".
@MainActor @Observable
final class PersonRoles {
    static let shared = PersonRoles()

    struct Entry: Codable {
        var roles: [String]
        /// Ya se revisaron números de la serie (no solo el que estabas viendo).
        var sampled: Bool
    }

    private(set) var saved: [String: Entry] = [:]

    private static var file: URL? {
        FileManager.default.urls(for: .cachesDirectory, in: .userDomainMask).first?
            .appendingPathComponent("personas-roles.json")
    }

    private init() {
        if let file = Self.file, let data = try? Data(contentsOf: file),
           let decoded = try? JSONDecoder().decode([String: Entry].self, from: data) {
            saved = decoded
        }
    }

    private static func key(_ person: Int, _ volume: Int) -> String { "\(person)-\(volume)" }

    func entry(person: Int, volume: Int) -> Entry? { saved[Self.key(person, volume)] }

    func add(_ roles: [String], person: Int, volume: Int, sampled: Bool = false) {
        let key = Self.key(person, volume)
        var entry = saved[key] ?? Entry(roles: [], sampled: false)
        var changed = false
        for role in roles where !entry.roles.contains(role) {
            entry.roles.append(role)
            changed = true
        }
        if sampled && !entry.sampled { entry.sampled = true; changed = true }
        guard changed || saved[key] == nil else { return }
        saved[key] = entry
        save()
    }

    private func save() {
        guard let file = Self.file, let data = try? JSONEncoder().encode(saved) else { return }
        try? data.write(to: file, options: .atomic)
    }
}

// MARK: - Ficha de una persona

struct PersonView: View {
    let id: Int
    let name: String

    @State private var detail: CVPersonDetail?
    @State private var volumes: [Int: CVVolumeSummary] = [:]
    @State private var shown = 30
    @State private var filter = ""
    @State private var loading = true
    @State private var errorText: String?

    private static let pageSize = 30

    /// Sus series, las más nuevas en Comic Vine primero.
    private var works: [CVRef] {
        let all = (detail?.volumeCredits ?? []).sorted { $0.id > $1.id }
        let query = filter.trimmingCharacters(in: .whitespaces).lowercased()
        guard !query.isEmpty else { return all }
        return all.filter { ($0.name ?? "").lowercased().contains(query) }
    }

    private var visible: [CVRef] { Array(works.prefix(shown)) }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 0) {
                if ComicVineKey.current.isEmpty {
                    AccountsLink()
                } else if let detail {
                    header(detail)
                    ComicVineSummary(deck: detail.deck, description: detail.description)
                        .padding(.top, 16)
                    worksSection(detail)
                    AttributionFooter(link: detail.siteDetailUrl.flatMap { URL(string: $0) })
                } else if loading {
                    LoadingRow(text: "Cargando…")
                } else if let errorText {
                    ErrorNotice(text: errorText) { Task { await load() } }
                }
            }
            .padding(.horizontal, 18)
            .padding(.vertical, 12)
        }
        .background(ModernScreenBackground())
        .navigationTitle(name)
        .navigationBarTitleDisplayMode(.inline)
        .toolbar(.visible, for: .navigationBar)
        .task { if detail == nil { await load() } }
        .task(id: "\(detail != nil)|\(shown)|\(filter)") { await loadVolumes() }
    }

    private func header(_ d: CVPersonDetail) -> some View {
        HStack(alignment: .center, spacing: 16) {
            RemoteCircle(url: d.image?.medium, name: d.name ?? name)
                .frame(width: 104, height: 104)
                .detailHeroGlow()
            VStack(alignment: .leading, spacing: 6) {
                Text(d.name ?? name)
                    .font(.title2.weight(.black).width(Theme.titleWidth))
                    .foregroundStyle(Theme.ink)
                let born = d.birth.flatMap { $0.count >= 4 ? "Nació en \($0.prefix(4))" : nil }
                let info = CVText.join([born, d.country])
                if !info.isEmpty {
                    Text(info).font(.subheadline).foregroundStyle(Theme.ink2)
                }
                let series = d.volumeCredits?.count ?? 0
                let issues = d.issueCredits?.count ?? 0
                Text(CVText.join([
                    series > 0 ? "\(series) \(series == 1 ? "serie" : "series")" : nil,
                    issues > 0 ? "\(issues) \(issues == 1 ? "número" : "números")" : nil,
                ]))
                .font(.subheadline)
                .foregroundStyle(Theme.ink2)
            }
        }
    }

    @ViewBuilder
    private func worksSection(_ d: CVPersonDetail) -> some View {
        let total = d.volumeCredits?.count ?? 0
        SectionTitle("Sus obras")
        if total == 0 {
            Text("Comic Vine no tiene obras cargadas para esta persona.")
                .font(.subheadline)
                .foregroundStyle(Theme.ink2)
        } else {
            Text("Tocá una serie para ver qué hizo ahí y en qué números.")
                .font(.footnote)
                .foregroundStyle(Theme.ink2)
                .padding(.bottom, 10)
            if total > 12 {
                HStack(spacing: 8) {
                    Image(systemName: "magnifyingglass").foregroundStyle(Theme.ink2)
                    TextField("Buscar en sus obras", text: $filter)
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled()
                        .submitLabel(.search)
                }
                .padding(.horizontal, 12)
                .padding(.vertical, 10)
                .background(Theme.chip, in: RoundedRectangle(cornerRadius: 12))
                .padding(.bottom, 14)
            }
            if works.isEmpty {
                Text("Ninguna serie se llama así.")
                    .font(.subheadline)
                    .foregroundStyle(Theme.ink2)
            }
            LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 12, alignment: .top), count: Theme.coverColumns),
                      alignment: .leading, spacing: 18) {
                ForEach(visible, id: \.id) { ref in
                    NavigationLink(value: CVRoute.personWork(personID: id, personName: d.name ?? name,
                                                             volumeID: ref.id, volumeName: ref.name ?? "Serie")) {
                        WorkCard(ref: ref, volume: volumes[ref.id],
                                 roles: PersonRoles.shared.entry(person: id, volume: ref.id)?.roles ?? [])
                    }
                    .buttonStyle(CardPressStyle())
                }
            }
            if works.count > shown {
                Button {
                    shown += Self.pageSize
                } label: {
                    Text("Ver más obras (\(works.count - shown) más)")
                        .font(.subheadline.weight(.bold))
                        .frame(maxWidth: .infinity)
                        .padding(12)
                        .detailButtonBackground(.secondary)
                }
                .buttonStyle(.plain)
                .padding(.top, 16)
            }
        }
    }

    private func load() async {
        guard !ComicVineKey.current.isEmpty else { loading = false; return }
        loading = true
        errorText = nil
        do {
            detail = try await ComicVineKey.client.person(id: id)
        } catch {
            errorText = CVText.message(for: error)
        }
        loading = false
    }

    /// Pide a Comic Vine año, editorial y tapa de las series que se ven (una consulta por tanda).
    private func loadVolumes() async {
        guard detail != nil else { return }
        // Espera un poquito mientras escribís en el buscador.
        try? await Task.sleep(for: .milliseconds(400))
        guard !Task.isCancelled else { return }
        let missing = visible.map(\.id).filter { volumes[$0] == nil }
        guard !missing.isEmpty else { return }
        guard let found = try? await ComicVineKey.client.volumes(ids: Array(missing.prefix(100))) else { return }
        for volume in found { volumes[volume.id] = volume }
    }
}

// MARK: - Personaje

/// Ficha de un personaje: imagen, quién es, primera aparición, arcos y series donde aparece.
struct CharacterView: View {
    let id: Int
    let name: String

    @State private var detail: CVCharacterDetail?
    @State private var volumes: [Int: CVVolumeSummary] = [:]
    /// Series ya pedidas a Comic Vine (aunque no hayan vuelto), para no pedirlas de nuevo.
    @State private var checked: Set<Int> = []
    @State private var checking = false
    /// Si Comic Vine mandó la lista cortada (CharacterWorks): las series encontradas y en cuántos números se lo vio.
    @State private var found: [Int: CVRef] = [:]
    @State private var seenIn: [Int: Int] = [:]
    @State private var issueIDs: [Int]?
    @State private var round = 0
    @State private var finding = false
    @State private var order: WorksOrder = .main
    @State private var allEditions = false
    @State private var shown = 30
    @State private var filter = ""
    @State private var loading = true
    @State private var errorText: String?

    private static let pageSize = 30
    /// Cuántas series se revisan de entrada (de a 100 por consulta) y en cada "Revisar más".
    private static let firstCheck = 500
    private static let moreCheck = 300

    enum WorksOrder: String, CaseIterable, Identifiable {
        case main, oldest, newest
        var id: String { rawValue }
        var label: String {
            switch self {
            case .main: return "Principales"
            case .oldest: return "Más viejas"
            case .newest: return "Más nuevas"
            }
        }
    }

    private var isCut: Bool {
        CharacterWorks.isCut(series: detail?.volumeCredits?.count ?? 0, appearances: detail?.countOfIssueAppearances ?? 0)
    }

    private var credits: [CVRef] {
        found.isEmpty ? (detail?.volumeCredits ?? []) : Array(found.values)
    }

    /// Quedan números de la muestra sin mirar.
    private var canFindMore: Bool {
        guard isCut, let issueIDs else { return false }
        return !CharacterWorks.sample(issueIDs, round: round).isEmpty
    }

    /// 2 = la serie lleva el nombre del personaje ("Doctor Strange"); 1 = una palabra fuerte del nombre ("Strange Tales").
    private func nameScore(_ ref: CVRef) -> Int {
        guard let character = detail?.name?.lowercased(), let series = ref.name?.lowercased() else { return 0 }
        if series.contains(character) { return 2 }
        let common: Set<String> = ["doctor", "captain", "mister", "miss", "the", "man", "woman", "girl", "boy",
                                   "king", "queen", "lady", "lord", "kid", "big", "little", "black", "white", "red"]
        let words = character.split(whereSeparator: { !$0.isLetter }).map(String.init)
            .filter { $0.count >= 4 && !common.contains($0) }
        return words.contains { series.contains($0) } ? 1 : 0
    }

    private func year(_ ref: CVRef) -> Int? {
        volumes[ref.id]?.startYear.flatMap { Int($0.prefix(4)) }
    }

    /// Las series donde aparece: solo de editoriales de cómics (sin ediciones de otros países),
    /// salvo que se pida ver todas; primero las del propio personaje y las más largas.
    private var works: [CVRef] {
        var all = credits
        if !allEditions {
            all = all.filter { ref in volumes[ref.id].map { ComicPublishers.isComics($0.publisher?.name) } ?? false }
        }
        let query = filter.trimmingCharacters(in: .whitespaces).lowercased()
        if !query.isEmpty { all = all.filter { ($0.name ?? "").lowercased().contains(query) } }
        return all.sorted { a, b in
            let knownA = volumes[a.id] != nil, knownB = volumes[b.id] != nil
            if knownA != knownB { return knownA }
            switch order {
            case .main:
                let sa = nameScore(a), sb = nameScore(b)
                if sa != sb { return sa > sb }
                let na = seenIn[a.id] ?? 0, nb = seenIn[b.id] ?? 0
                if na != nb { return na > nb }
                let ia = volumes[a.id]?.countOfIssues ?? 0, ib = volumes[b.id]?.countOfIssues ?? 0
                if ia != ib { return ia > ib }
            case .oldest, .newest:
                if let ya = year(a), let yb = year(b), ya != yb { return order == .oldest ? ya < yb : ya > yb }
            }
            return a.id < b.id
        }
    }

    /// Las que faltan revisar, en el orden en que conviene pedirlas: las del personaje y las más viejas en Comic Vine primero.
    private var unchecked: [CVRef] {
        credits.filter { !checked.contains($0.id) }
            .sorted { a, b in
                let sa = nameScore(a), sb = nameScore(b)
                return sa != sb ? sa > sb : a.id < b.id
            }
    }

    private var visible: [CVRef] { Array(works.prefix(shown)) }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 0) {
                if ComicVineKey.current.isEmpty {
                    AccountsLink()
                } else if let detail {
                    header(detail)
                    if let first = detail.firstAppearedInIssue {
                        NavigationLink(value: CVRoute.issue(id: first.id, title: firstText(first))) {
                            HStack(spacing: 8) {
                                Image(systemName: "sparkles").foregroundStyle(Theme.magenta)
                                Text("Primera aparición: \(firstText(first))")
                                    .font(.subheadline.weight(.semibold))
                                    .foregroundStyle(Theme.ink)
                                    .multilineTextAlignment(.leading)
                                Spacer(minLength: 0)
                                Image(systemName: "chevron.right")
                                    .font(.footnote.weight(.bold))
                                    .foregroundStyle(Theme.ink2)
                            }
                            .padding(12)
                            .modernCard(cornerRadius: 12)
                        }
                        .buttonStyle(CardPressStyle())
                        .padding(.top, 16)
                    }
                    ComicVineSummary(deck: detail.deck, description: detail.description)
                        .padding(.top, 16)
                    let arcs = (detail.storyArcCredits ?? []).sorted { $0.id > $1.id }
                    if !arcs.isEmpty {
                        SectionTitle("Arcos")
                        ArcStrip(refs: Array(arcs.prefix(20)))
                    }
                    worksSection(detail)
                    AttributionFooter(link: detail.siteDetailUrl.flatMap { URL(string: $0) })
                } else if loading {
                    LoadingRow(text: "Cargando…")
                } else if let errorText {
                    ErrorNotice(text: errorText) { Task { await load() } }
                }
            }
            .padding(.horizontal, 18)
            .padding(.vertical, 12)
        }
        .background(ModernScreenBackground())
        .navigationTitle(name)
        .navigationBarTitleDisplayMode(.inline)
        .toolbar(.visible, for: .navigationBar)
        .task {
            if detail == nil { await load() }
            if isCut && round == 0 { await findMore() } else if checked.isEmpty { await checkMore(Self.firstCheck) }
        }
        .task(id: "\(detail != nil)|\(shown)|\(filter)|\(allEditions)|\(order)") { await loadVolumes() }
    }

    private func firstText(_ first: CVFirstIssue) -> String {
        let number = first.issueNumber.map { "#\($0)" }
        let title = CVText.join([number, first.name])
        return title.isEmpty ? "Ver el número" : title
    }

    private func header(_ d: CVCharacterDetail) -> some View {
        HStack(alignment: .center, spacing: 16) {
            RemoteCircle(url: d.image?.medium, name: d.name ?? name)
                .frame(width: 104, height: 104)
                .detailHeroGlow()
            VStack(alignment: .leading, spacing: 6) {
                Text(d.name ?? name)
                    .font(.title2.weight(.black).width(Theme.titleWidth))
                    .foregroundStyle(Theme.ink)
                if let real = d.realName, !real.isEmpty, real != d.name {
                    Text(real).font(.subheadline).foregroundStyle(Theme.ink2)
                }
                let appearances = d.countOfIssueAppearances ?? 0
                let info = CVText.join([
                    d.publisher?.name,
                    appearances > 0 ? "Aparece en \(appearances) \(appearances == 1 ? "número" : "números")" : nil,
                ])
                if !info.isEmpty {
                    Text(info).font(.subheadline).foregroundStyle(Theme.ink2)
                }
            }
        }
    }

    @ViewBuilder
    private func worksSection(_ d: CVCharacterDetail) -> some View {
        let total = credits.count
        let list = works
        SectionTitle("Series donde aparece")
        if total == 0 && (finding || (isCut && round == 0)) {
            LoadingRow(text: "Buscando sus series…")
        } else if total == 0 {
            Text("Comic Vine no tiene series cargadas para este personaje.")
                .font(.subheadline)
                .foregroundStyle(Theme.ink2)
        } else {
            Picker("Orden", selection: $order) {
                ForEach(WorksOrder.allCases) { Text($0.label).tag($0) }
            }
            .pickerStyle(.segmented)
            .padding(.bottom, 10)
            Toggle("Ver también ediciones de otros países", isOn: $allEditions)
                .font(.subheadline)
                .tint(Theme.magenta)
                .padding(.bottom, 10)
            if total > 12 {
                HStack(spacing: 8) {
                    Image(systemName: "magnifyingglass").foregroundStyle(Theme.ink2)
                    TextField("Buscar en sus series", text: $filter)
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled()
                        .submitLabel(.search)
                }
                .padding(.horizontal, 12)
                .padding(.vertical, 10)
                .background(Theme.chip, in: RoundedRectangle(cornerRadius: 12))
                .padding(.bottom, 14)
            }
            if list.isEmpty {
                if checking || finding || checked.isEmpty {
                    LoadingRow(text: "Buscando sus series…")
                } else {
                    Text(filter.isEmpty ? "No hay series de editoriales de cómics entre las revisadas." : "Ninguna serie se llama así.")
                        .font(.subheadline)
                        .foregroundStyle(Theme.ink2)
                }
            }
            LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 12, alignment: .top), count: Theme.coverColumns),
                      alignment: .leading, spacing: 18) {
                ForEach(Array(list.prefix(shown)), id: \.id) { ref in
                    NavigationLink(value: CVRoute.series(id: ref.id, name: ref.name ?? "Serie")) {
                        WorkCard(ref: ref, volume: volumes[ref.id], roles: [])
                    }
                    .buttonStyle(CardPressStyle())
                }
            }
            if list.count > shown {
                Button {
                    shown += Self.pageSize
                } label: {
                    Text("Ver más series (\(list.count - shown) más)")
                        .font(.subheadline.weight(.bold))
                        .frame(maxWidth: .infinity)
                        .padding(12)
                        .detailButtonBackground(.secondary)
                }
                .buttonStyle(.plain)
                .padding(.top, 16)
            }
            let pending = unchecked.count
            if (checking || finding) && !list.isEmpty {
                LoadingRow(text: "Buscando más series…").padding(.top, 12)
            } else if pending > 0 && !allEditions {
                Button {
                    Task { await checkMore(Self.moreCheck) }
                } label: {
                    Text("Revisar \(min(pending, Self.moreCheck)) series más (faltan \(pending))")
                        .font(.subheadline.weight(.bold))
                        .frame(maxWidth: .infinity)
                        .padding(12)
                        .detailButtonBackground(.secondary)
                }
                .buttonStyle(.plain)
                .padding(.top, 12)
            } else if canFindMore && !checking && !finding {
                Button {
                    Task { await findMore() }
                } label: {
                    Text("Buscar más series")
                        .font(.subheadline.weight(.bold))
                        .frame(maxWidth: .infinity)
                        .padding(12)
                        .detailButtonBackground(.secondary)
                }
                .buttonStyle(.plain)
                .padding(.top, 12)
            }
            Text("Comic Vine junta todas las ediciones del mundo. De entrada se ven solo las de editoriales de cómics (Marvel, DC, Image…), con las del personaje primero."
                 + (found.isEmpty ? "" : " Como sale en muchísimos números, Comic Vine no manda su lista entera: la app la arma con las series que llevan su nombre y una parte de sus números. \"Buscar más series\" suma otras."))
                .font(.caption)
                .foregroundStyle(Theme.ink2)
                .padding(.top, 10)
        }
    }

    private func load() async {
        guard !ComicVineKey.current.isEmpty else { loading = false; return }
        loading = true
        errorText = nil
        do {
            detail = try await ComicVineKey.client.character(id: id)
        } catch {
            errorText = CVText.message(for: error)
        }
        loading = false
    }

    /// Año, editorial y tapa de las series que se ven con "otros países" prendido (una consulta por tanda).
    private func loadVolumes() async {
        guard detail != nil, allEditions else { return }
        try? await Task.sleep(for: .milliseconds(400))
        guard !Task.isCancelled else { return }
        let missing = visible.map(\.id).filter { volumes[$0] == nil && !checked.contains($0) }
        guard !missing.isEmpty else { return }
        let ids = Array(missing.prefix(100))
        guard let found = try? await ComicVineKey.client.volumes(ids: ids) else { return }
        checked.formUnion(ids)
        for volume in found { volumes[volume.id] = volume }
    }

    /// Arma la lista cuando Comic Vine la manda cortada: las series con su nombre (de su editorial) y las de una parte de sus números.
    private func findMore() async {
        guard !finding, let detail else { return }
        finding = true
        defer { finding = false }
        if round == 0, let named = try? await ComicVineKey.client.seriesNamed(detail.name ?? name) {
            for volume in named where volume.publisher?.name == detail.publisher?.name && CharacterWorks.hasName(volume.name, detail.name) {
                volumes[volume.id] = volume
                checked.insert(volume.id)
                found[volume.id] = CVRef(id: volume.id, name: volume.name)
            }
        }
        if issueIDs == nil, let ids = try? await ComicVineKey.client.characterIssues(id: id) {
            // Si esta lista también viene cortada, no sirve.
            issueIDs = ids.count * 10 >= (detail.countOfIssueAppearances ?? 0) ? ids : []
        }
        if let issueIDs {
            let sample = CharacterWorks.sample(issueIDs, round: round)
            if !sample.isEmpty, let issues = try? await ComicVineKey.client.issues(ids: sample) {
                for issue in issues {
                    guard let volume = issue.volume else { continue }
                    found[volume.id] = found[volume.id] ?? volume
                    seenIn[volume.id, default: 0] += 1
                }
                round += 1
            }
        }
        // Si te fuiste a otra pantalla en el medio, al volver se sigue desde acá.
        guard !Task.isCancelled else { return }
        if round == 0 { round = 1 }
        await checkMore(Self.firstCheck)
    }

    /// Revisa (de a 100 por consulta) las series que faltan, para saber su editorial, año y tapa.
    private func checkMore(_ limit: Int) async {
        guard !checking, detail != nil else { return }
        let ids = unchecked.prefix(limit).map(\.id)
        guard !ids.isEmpty else { return }
        checking = true
        defer { checking = false }
        var start = 0
        while start < ids.count {
            let chunk = Array(ids[start..<min(start + 100, ids.count)])
            start += 100
            guard let found = try? await ComicVineKey.client.volumes(ids: chunk) else { break }
            checked.formUnion(chunk)
            for volume in found { volumes[volume.id] = volume }
        }
    }
}

/// Tarjeta de una serie en la ficha de una persona: tapa, nombre, año y qué hizo (si ya se sabe).
private struct WorkCard: View {
    let ref: CVRef
    let volume: CVVolumeSummary?
    let roles: [String]

    var body: some View {
        VStack(alignment: .leading, spacing: 4) {
            RemoteCover(url: volume?.image?.small)
            Text(volume?.name ?? ref.name ?? "Serie")
                .font(.footnote.weight(.bold))
                .foregroundStyle(Theme.ink)
                .lineLimit(2, reservesSpace: true)
                .multilineTextAlignment(.leading)
            let info = CVText.join([volume?.startYear, volume?.publisher?.name])
            Text(info.isEmpty ? " " : info)
                .font(.caption2)
                .foregroundStyle(Theme.ink2)
                .lineLimit(1)
            if !roles.isEmpty {
                Text(roles.joined(separator: ", "))
                    .font(.caption2.weight(.semibold))
                    .foregroundStyle(Theme.magenta)
                    .lineLimit(1)
            }
        }
        .contentShape(Rectangle())
    }
}

// MARK: - Qué hizo en una serie

struct PersonWorkView: View {
    let personID: Int
    let personName: String
    let volumeID: Int
    let volumeName: String

    @State private var series: CVVolumeDetail?
    @State private var issues: [CVIssueSummary] = []
    @State private var loading = true
    @State private var checkingRoles = false
    @State private var stoppedEarly = false
    @State private var errorText: String?

    /// Como mucho se revisan 5 tandas de 100 números de la serie (5 consultas).
    private static let maxPages = 5

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 0) {
                if let series {
                    header(series)
                    rolesSection
                    issuesSection
                    NavigationLink(value: CVRoute.series(id: volumeID, name: series.name ?? volumeName)) {
                        Text("Ver la serie completa")
                            .font(.body.weight(.heavy))
                            .frame(maxWidth: .infinity)
                            .padding(13)
                            .detailButtonBackground(.secondary)
                    }
                    .buttonStyle(.plain)
                    .padding(.top, 20)
                    AttributionFooter(link: series.siteDetailUrl.flatMap { URL(string: $0) })
                } else if loading {
                    LoadingRow(text: "Cargando…")
                } else if let errorText {
                    ErrorNotice(text: errorText) { Task { await load() } }
                }
            }
            .padding(.horizontal, 18)
            .padding(.vertical, 12)
            .background(alignment: .top) {
                DetailBackdrop { RemoteCover(url: series?.image?.medium) }
            }
        }
        .background(ModernScreenBackground())
        .navigationTitle(personName)
        .navigationBarTitleDisplayMode(.inline)
        .toolbar(.visible, for: .navigationBar)
        .task { if series == nil { await load() } }
    }

    private func header(_ d: CVVolumeDetail) -> some View {
        HStack(alignment: .bottom, spacing: 16) {
            RemoteCover(url: d.image?.medium).frame(width: 110).detailHeroGlow()
            VStack(alignment: .leading, spacing: 6) {
                Text(personName)
                    .font(.subheadline.weight(.bold))
                    .foregroundStyle(Theme.magenta)
                Text("en")
                    .font(.footnote)
                    .foregroundStyle(Theme.ink2)
                Text(d.name ?? volumeName)
                    .font(.title2.weight(.black).width(Theme.titleWidth))
                    .foregroundStyle(Theme.ink)
                Text(CVText.join([d.startYear.map { "Desde \($0)" }, d.publisher?.name]))
                    .font(.subheadline)
                    .foregroundStyle(Theme.ink2)
            }
        }
    }

    @ViewBuilder
    private var rolesSection: some View {
        let roles = PersonRoles.shared.entry(person: personID, volume: volumeID)?.roles ?? []
        SectionTitle("Qué hizo")
        if roles.isEmpty {
            if checkingRoles {
                HStack(spacing: 8) {
                    ProgressView()
                    Text("Revisando sus números…").font(.subheadline).foregroundStyle(Theme.ink2)
                }
            } else {
                Text("Comic Vine no dice qué hizo en esta serie.")
                    .font(.subheadline)
                    .foregroundStyle(Theme.ink2)
            }
        } else {
            FlowChips(items: roles)
        }
    }

    @ViewBuilder
    private var issuesSection: some View {
        SectionTitle(issues.isEmpty ? "Números" : "Números en los que trabajó (\(issues.count))")
        if issues.isEmpty {
            Text(stoppedEarly
                 ? "No aparece en los primeros \(Self.maxPages * 100) números de la serie."
                 : "Comic Vine no tiene cargado en qué números trabajó.")
                .font(.subheadline)
                .foregroundStyle(Theme.ink2)
        } else {
            ForEach(issues) { issue in
                NavigationLink(value: CVRoute.issue(id: issue.id,
                                                    title: CVText.issueTitle(series: series?.name ?? volumeName, number: issue.issueNumber))) {
                    IssueRow(issue: issue)
                }
                .buttonStyle(.plain)
            }
            if stoppedEarly {
                Text("Revisé los primeros \(Self.maxPages * 100) números de la serie.")
                    .font(.footnote)
                    .foregroundStyle(Theme.ink2)
                    .padding(.top, 8)
            }
        }
    }

    private func load() async {
        guard !ComicVineKey.current.isEmpty else {
            loading = false
            errorText = "Falta tu clave de Comic Vine (Perfil → Configuración → Cuentas)."
            return
        }
        loading = true
        errorText = nil
        let client = ComicVineKey.client
        do {
            let detail = try await client.series(id: volumeID)
            // Ya pedida en la ficha de la persona: sale de lo guardado en memoria.
            let person = try await client.person(id: personID)
            let mine = Set((person.issueCredits ?? []).map(\.id))
            let expected = detail.personCredits?.first { $0.id == personID }?.count ?? 0
            var found: [CVIssueSummary] = []
            var offset = 0
            var total = Int.max
            var pages = 0
            while offset < total && pages < Self.maxPages {
                let page = try await client.issues(ofSeries: volumeID, offset: offset, ascending: true)
                pages += 1
                total = page.total
                if page.items.isEmpty { break }
                offset += page.items.count
                found += page.items.filter { mine.contains($0.id) }
                if expected > 0 && found.count >= expected { break }
            }
            stoppedEarly = offset < total && pages >= Self.maxPages && !(expected > 0 && found.count >= expected)
            series = detail
            issues = found
            loading = false
            await checkRoles()
        } catch {
            errorText = CVText.message(for: error)
            loading = false
        }
    }

    /// Mira la ficha de hasta 3 de sus números (el primero, uno del medio y el último) para saber qué hizo.
    private func checkRoles() async {
        if PersonRoles.shared.entry(person: personID, volume: volumeID)?.sampled == true { return }
        guard !issues.isEmpty else { return }
        checkingRoles = true
        let picks = Array(Set([0, issues.count / 2, issues.count - 1])).sorted().map { issues[$0].id }
        var roles: [String] = []
        for id in picks {
            guard let detail = try? await ComicVineKey.client.issue(id: id) else { continue }
            for credit in detail.personCredits ?? [] where credit.id == personID {
                for label in CVText.roleLabels(credit.role) where !roles.contains(label) {
                    roles.append(label)
                }
            }
        }
        PersonRoles.shared.add(roles, person: personID, volume: volumeID, sampled: true)
        checkingRoles = false
    }
}

/// Etiquetas que bajan de renglón solas si no entran.
private struct FlowChips: View {
    let items: [String]

    var body: some View {
        FlowLayout(spacing: 8) {
            ForEach(items, id: \.self) { item in
                Text(item)
                    .font(.subheadline.weight(.bold))
                    .foregroundStyle(Theme.ink)
                    .padding(.horizontal, 12)
                    .padding(.vertical, 7)
                    .background(Theme.chip, in: Capsule())
                    .overlay(Capsule().stroke(Theme.line))
            }
        }
    }
}

struct FlowLayout: Layout {
    var spacing: CGFloat

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let width = proposal.width ?? .infinity
        var x: CGFloat = 0, y: CGFloat = 0, rowHeight: CGFloat = 0, widest: CGFloat = 0
        for view in subviews {
            let size = view.sizeThatFits(.unspecified)
            if x > 0 && x + size.width > width {
                y += rowHeight + spacing
                x = 0
                rowHeight = 0
            }
            x += size.width + spacing
            widest = max(widest, x - spacing)
            rowHeight = max(rowHeight, size.height)
        }
        return CGSize(width: proposal.width ?? widest, height: y + rowHeight)
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        var x = bounds.minX, y = bounds.minY, rowHeight: CGFloat = 0
        for view in subviews {
            let size = view.sizeThatFits(.unspecified)
            if x > bounds.minX && x + size.width > bounds.maxX {
                y += rowHeight + spacing
                x = bounds.minX
                rowHeight = 0
            }
            view.place(at: CGPoint(x: x, y: y), proposal: ProposedViewSize(size))
            x += size.width + spacing
            rowHeight = max(rowHeight, size.height)
        }
    }
}
