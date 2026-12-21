import SwiftUI

// Buscador de cómics reales (Comic Vine).
// - Antes de escribir: tus búsquedas recientes y las categorías (series, números, personajes, autores, arcos y rutas).
// - Mientras escribís: resultados del tipo elegido, con orden y filtros que cambian según lo que buscás.
// Los filtros y el orden se aplican a lo que ya llegó de Comic Vine; si hay más, se cargan solas
// hasta 150 (5 consultas como mucho, para no pasar el límite de unas 200 por hora).
// Datos y portadas: Comic Vine. Las portadas se cargan al momento.

/// Qué se busca en Comic Vine.
enum SearchKind: String, CaseIterable, Identifiable, Codable {
    case series, issues, characters, people, arcs

    var id: String { rawValue }

    var title: String {
        switch self {
        case .series: return "Series"
        case .issues: return "Números"
        case .characters: return "Personajes"
        case .people: return "Autores"
        case .arcs: return "Arcos"
        }
    }

    var placeholder: String {
        switch self {
        case .series: return "Buscar series"
        case .issues: return "Buscar números"
        case .characters: return "Buscar personajes"
        case .people: return "Buscar autores"
        case .arcs: return "Buscar arcos"
        }
    }

    /// Nombre del tipo en la API de Comic Vine.
    var resource: String {
        switch self {
        case .series: return "volume"
        case .issues: return "issue"
        case .characters: return "character"
        case .people: return "person"
        case .arcs: return "story_arc"
        }
    }

    var icon: String {
        switch self {
        case .series: return "books.vertical.fill"
        case .issues: return "book.closed.fill"
        case .characters: return "person.2.fill"
        case .people: return "pencil.and.outline"
        case .arcs: return "point.3.connected.trianglepath.dotted"
        }
    }

    /// "1 serie", "12 números"…
    func count(_ n: Int) -> String {
        let words: (String, String)
        switch self {
        case .series: words = ("serie", "series")
        case .issues: words = ("número", "números")
        case .characters: words = ("personaje", "personajes")
        case .people: words = ("autor", "autores")
        case .arcs: words = ("arco", "arcos")
        }
        return n == 1 ? "1 \(words.0)" : "\(n) \(words.1)"
    }

    var sorts: [SearchSort] {
        switch self {
        case .series: return [.relevance, .newest, .oldest, .az, .mostIssues]
        case .issues: return [.relevance, .newest, .oldest, .az]
        case .characters: return [.relevance, .az, .mostAppearances]
        case .people, .arcs: return [.relevance, .az]
        }
    }

    /// Filtro por grupo: editorial (o serie, en los números). Los autores no tienen.
    var groupLabel: String? {
        switch self {
        case .series, .characters, .arcs: return "Editorial"
        case .issues: return "Serie"
        case .people: return nil
        }
    }

    var hasDecade: Bool { self == .series || self == .issues }
    var hasComicsOnly: Bool { self == .series || self == .characters || self == .arcs }
    var hasOneShots: Bool { self == .series }
    var hasFilters: Bool { groupLabel != nil || hasDecade || hasComicsOnly }
}

enum SearchSort: String, CaseIterable, Identifiable {
    case relevance, newest, oldest, az, mostIssues, mostAppearances

    var id: String { rawValue }

    var title: String {
        switch self {
        case .relevance: return "Relevancia"
        case .newest: return "Más nuevos"
        case .oldest: return "Más viejos"
        case .az: return "A–Z"
        case .mostIssues: return "Más números"
        case .mostAppearances: return "Más apariciones"
        }
    }
}

enum SearchDecade: Int, CaseIterable, Identifiable {
    case all = 0, from2020 = 2020, from2010 = 2010, from2000 = 2000, from1990 = 1990, from1980 = 1980, older = 1

    var id: Int { rawValue }

    var title: String {
        switch self {
        case .all: return "Todas"
        case .from2020: return "2020 en adelante"
        case .older: return "Antes de 1980"
        default: return "\(rawValue)–\(rawValue + 9)"
        }
    }

    func contains(_ year: Int?) -> Bool {
        switch self {
        case .all: return true
        case .older: return (year ?? 9999) < 1980
        case .from2020: return (year ?? 0) >= 2020
        default:
            guard let year else { return false }
            return year >= rawValue && year < rawValue + 10
        }
    }
}

/// Orden y filtros elegidos.
struct SearchRefine: Equatable {
    var sort: SearchSort = .relevance
    var group: String?
    var decade: SearchDecade = .all
    var comicsOnly = false
    var hideOneShots = false

    var filterCount: Int {
        (group != nil ? 1 : 0) + (decade != .all ? 1 : 0) + (comicsOnly ? 1 : 0) + (hideOneShots ? 1 : 0)
    }

    var isActive: Bool { sort != .relevance || filterCount > 0 }
}

/// Una editorial (o serie) entre los resultados, con cuántos hay.
struct SearchGroupOption: Identifiable {
    let name: String
    let count: Int
    var id: String { name }
}

/// Lo último que buscaste (hasta 12), guardado solo en el teléfono.
@MainActor @Observable
final class RecentSearches {
    static let shared = RecentSearches()
    private static let key = "search.recent"
    static let limit = 12

    struct Item: Codable, Hashable, Identifiable {
        let text: String
        let kind: SearchKind
        var id: String { kind.rawValue + "|" + text.lowercased() }
    }

    private(set) var items: [Item] = []

    private init() {
        if let data = UserDefaults.standard.data(forKey: Self.key),
           let saved = try? JSONDecoder().decode([Item].self, from: data) {
            items = saved
        }
    }

    func add(_ text: String, kind: SearchKind) {
        let clean = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard clean.count >= 2 else { return }
        let item = Item(text: clean, kind: kind)
        items.removeAll { $0.id == item.id }
        items.insert(item, at: 0)
        if items.count > Self.limit { items = Array(items.prefix(Self.limit)) }
        save()
    }

    func remove(_ item: Item) {
        items.removeAll { $0.id == item.id }
        save()
    }

    func clear() {
        items = []
        save()
    }

    private func save() {
        if let data = try? JSONEncoder().encode(items) { UserDefaults.standard.set(data, forKey: Self.key) }
    }
}

// MARK: - Pantalla

struct SeriesSearchView: View {
    static let pagedKey = "search.paged"
    /// Cuántos resultados se cargan como mucho para ordenar o filtrar.
    static let refineCap = 150

    /// Por páginas (Perfil → Configuración) o todos seguidos.
    @AppStorage(SeriesSearchView.pagedKey) private var paged = false
    @Environment(\.selectTab) private var selectTab

    @State private var kind: SearchKind = .series
    @State private var query = ""
    @State private var results: [CVSearchItem]?
    /// Cuántos encontró Comic Vine en total y la última página que se pidió.
    @State private var total = 0
    @State private var page = 1
    /// Por páginas: cuántos trae cada página (lo que devolvió la primera).
    @State private var perPage = 30
    @State private var loadingMore = false
    @State private var moreError = false
    @State private var loading = false
    @State private var errorText: String?
    @State private var refine = SearchRefine()
    @State private var showFilters = false
    /// Cambia con cada tanda nueva de resultados (para volver a completar lo que hace falta al filtrar).
    @State private var searchID = 0
    /// Tapas o fotos de tus listas y favoritos para las categorías.
    @State private var art: [SearchKind: URL] = [:]
    @FocusState private var focused: Bool

    @MainActor private var recents: RecentSearches { .shared }
    private var trimmed: String { query.trimmingCharacters(in: .whitespacesAndNewlines) }

    var body: some View {
        ScrollViewReader { proxy in
            ScrollView {
                Color.clear.frame(height: 0).id("arriba")
                // Lazy: las filas (y el "Cargando más…" del final) se arman recién cuando aparecen en pantalla.
                LazyVStack(alignment: .leading, spacing: 0) {
                    if ComicVineKey.current.isEmpty {
                        NoKeyNotice()
                    } else {
                        searchField
                        if trimmed.isEmpty {
                            startContent
                        } else {
                            kindChips.padding(.top, 12)
                            localSection
                            resultsSection(proxy)
                        }
                    }
                }
                .padding(.horizontal, 18)
                .padding(.vertical, 12)
            }
            .background(Theme.paper)
            .scrollDismissesKeyboard(.interactively)
            .navigationTitle("Buscar")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar(.visible, for: .navigationBar)
        }
        .sheet(isPresented: $showFilters) {
            SearchFiltersSheet(kind: kind, refine: $refine, groups: groupOptions)
                .presentationDetents([.medium, .large])
        }
        .onAppear { if art.isEmpty { art = Self.categoryArt() } }
        // Al irte (a un resultado o atrás) queda guardado lo que buscaste.
        .onDisappear { rememberQuery() }
        .onChange(of: kind) {
            results = nil
            errorText = nil
            refine = SearchRefine()
        }
        .onChange(of: query) { refine.group = nil }
        .onChange(of: refine.isActive) {
            // Por páginas: al ordenar o filtrar se junta desde la primera página (y al sacarlo, vuelve a la primera).
            if paged && results != nil { Task { await goToPage(1) } }
        }
        // Resultados mientras escribís: busca solo después de una pausa de 0,7 s y con 3 letras o más
        // (Comic Vine permite unas 200 consultas por hora; las búsquedas repetidas salen de la memoria).
        .task(id: "\(kind.rawValue)|\(query)") {
            let q = trimmed
            if q.isEmpty { results = nil; errorText = nil; return }
            guard q.count >= 3, !ComicVineKey.current.isEmpty else { return }
            try? await Task.sleep(for: .milliseconds(700))
            guard !Task.isCancelled else { return }
            await search(live: true)
        }
        // Con orden o filtros: trae más resultados (hasta 150) para que el orden sirva.
        .task(id: "\(searchID)|\(refine.isActive)") { await fillForRefine() }
    }

    // MARK: Partes

    private var searchField: some View {
        HStack(spacing: 8) {
            Image(systemName: "magnifyingglass").foregroundStyle(Theme.ink2)
            TextField(kind.placeholder, text: $query)
                .textInputAutocapitalization(.never)
                .autocorrectionDisabled()
                .submitLabel(.search)
                .focused($focused)
                .onSubmit { Task { await search() } }
            if !query.isEmpty {
                Button { query = "" } label: {
                    Image(systemName: "xmark.circle.fill").foregroundStyle(Theme.ink2)
                }
                .buttonStyle(.plain)
                .accessibilityLabel("Borrar lo escrito")
            }
        }
        .padding(.horizontal, 12)
        .padding(.vertical, 10)
        .background(Theme.chip, in: RoundedRectangle(cornerRadius: 12))
    }

    /// Antes de escribir: búsquedas recientes y categorías.
    @ViewBuilder
    private var startContent: some View {
        let recent = recents.items
        if !recent.isEmpty {
            HStack(alignment: .firstTextBaseline) {
                Text("Búsquedas recientes")
                    .font(.title3.weight(.heavy))
                    .foregroundStyle(Theme.ink)
                Spacer()
                Button("Borrar todo") { withAnimation { recents.clear() } }
                    .font(.subheadline)
                    .foregroundStyle(Theme.ink2)
            }
            .padding(.top, 22)
            .padding(.bottom, 10)
            FlowLayout(spacing: 8) {
                ForEach(recent) { item in
                    RecentSearchChip(item: item) {
                        kind = item.kind
                        query = item.text
                    } onRemove: {
                        withAnimation { recents.remove(item) }
                    }
                }
            }
        }
        Text("Categorías")
            .font(.title3.weight(.heavy))
            .foregroundStyle(Theme.ink)
            .padding(.top, 26)
            .padding(.bottom, 10)
        LazyVGrid(columns: [GridItem(.flexible(), spacing: 12), GridItem(.flexible(), spacing: 12)], spacing: 12) {
            ForEach(SearchKind.allCases) { k in
                Button {
                    kind = k
                    focused = true
                } label: {
                    SearchCategoryTile(title: k.title, icon: k.icon, art: art[k], selected: kind == k)
                }
                .buttonStyle(CardPressStyle())
                .accessibilityHint("Buscar \(k.title.lowercased())")
            }
            Button { selectTab(.routes) } label: {
                SearchCategoryTile(title: "Rutas de lectura", icon: "map.fill", art: nil, selected: false)
            }
            .buttonStyle(CardPressStyle())
        }
        Text("Tocá una categoría y escribí lo que buscás.")
            .font(.footnote)
            .foregroundStyle(Theme.ink2)
            .padding(.top, 12)
    }

    /// Series · Números · Personajes · Autores · Arcos.
    private var kindChips: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 8) {
                ForEach(SearchKind.allCases) { k in
                    Button { kind = k } label: {
                        Text(k.title)
                            .font(.subheadline.weight(.semibold))
                            .foregroundStyle(kind == k ? Theme.onAccent : Theme.ink)
                            .padding(.horizontal, 14)
                            .padding(.vertical, 8)
                            .background(kind == k ? Theme.magenta : Theme.chip, in: Capsule())
                    }
                    .buttonStyle(.plain)
                    .accessibilityAddTraits(kind == k ? .isSelected : [])
                }
            }
            .padding(.horizontal, 18)
        }
        .padding(.horizontal, -18)
    }

    /// Mientras escribís: tus cómics que coinciden (al instante, sin internet). Solo al buscar series o números.
    @ViewBuilder
    private var localSection: some View {
        let mine = localMatches
        if !mine.isEmpty {
            Text("En tu Biblioteca")
                .font(.footnote.weight(.bold))
                .foregroundStyle(Theme.ink2)
                .padding(.top, 16)
            ForEach(mine) { comic in
                // Con ficha de Comic Vine abre esa ficha; si no, la ficha simple del archivo.
                Group {
                    if let cv = comic.cvIssueID {
                        NavigationLink(value: CVRoute.issue(id: cv, title: comic.displayTitle)) { LocalMatchRow(comic: comic) }
                    } else {
                        NavigationLink(value: LibraryRoute.localComic(comic.id)) { LocalMatchRow(comic: comic) }
                    }
                }
                .buttonStyle(.plain)
            }
            Text("En Comic Vine")
                .font(.footnote.weight(.bold))
                .foregroundStyle(Theme.ink2)
                .padding(.top, 16)
        }
    }

    @ViewBuilder
    private func resultsSection(_ proxy: ScrollViewProxy) -> some View {
        if loading && (results ?? []).isEmpty {
            LoadingRow(text: "Buscando en Comic Vine…")
        } else if let errorText {
            ErrorNotice(text: errorText) { Task { await search() } }
        } else if let results {
            if results.isEmpty {
                Text("Sin resultados. Probá en inglés o con menos palabras.")
                    .font(.subheadline)
                    .foregroundStyle(Theme.ink2)
                    .padding(.vertical, 20)
            } else {
                let shown = refine.isActive ? refined(results) : results
                refineBar.padding(.top, 12)
                Text(countText(shown: shown.count, loaded: results.count))
                    .font(.footnote)
                    .foregroundStyle(Theme.ink2)
                    .padding(.top, 10)
                if shown.isEmpty {
                    VStack(alignment: .leading, spacing: 8) {
                        Text("Ningún resultado con estos filtros.")
                            .font(.subheadline)
                            .foregroundStyle(Theme.ink2)
                        Button("Quitar filtros") { refine = SearchRefine(sort: refine.sort) }
                            .font(.subheadline.weight(.bold))
                            .foregroundStyle(Theme.magenta)
                    }
                    .padding(.vertical, 16)
                }
                ForEach(shown) { item in
                    NavigationLink(value: route(for: item)) {
                        SearchResultRow(kind: kind, item: item)
                    }
                    .buttonStyle(.plain)
                }
                moreSection(results: results, proxy: proxy)
                Text("Datos y portadas: Comic Vine.")
                    .font(.caption2)
                    .foregroundStyle(Theme.ink2)
                    .padding(.top, 20)
            }
        }
    }

    /// Ordenar · Filtros, y los filtros puestos (con ✕ para sacarlos).
    @ViewBuilder
    private var refineBar: some View {
        HStack(spacing: 8) {
            Menu {
                Picker("Ordenar", selection: $refine.sort) {
                    ForEach(kind.sorts) { Text($0.title).tag($0) }
                }
            } label: {
                RefineChip(icon: "arrow.up.arrow.down", text: refine.sort.title, active: refine.sort != .relevance)
            }
            .accessibilityLabel("Ordenar: \(refine.sort.title)")
            if kind.hasFilters {
                Button { showFilters = true } label: {
                    RefineChip(icon: "line.3.horizontal.decrease",
                               text: refine.filterCount > 0 ? "Filtros (\(refine.filterCount))" : "Filtros",
                               active: refine.filterCount > 0)
                }
                .buttonStyle(.plain)
            }
            Spacer(minLength: 0)
        }
        if refine.filterCount > 0 {
            FlowLayout(spacing: 6) {
                if let group = refine.group {
                    ActiveFilterChip(text: group) { refine.group = nil }
                }
                if refine.decade != .all {
                    ActiveFilterChip(text: refine.decade.title) { refine.decade = .all }
                }
                if refine.comicsOnly {
                    ActiveFilterChip(text: "Solo editoriales de cómics") { refine.comicsOnly = false }
                }
                if refine.hideOneShots {
                    ActiveFilterChip(text: "Sin series de un número") { refine.hideOneShots = false }
                }
            }
            .padding(.top, 8)
        }
    }

    /// Lo de abajo de la lista: páginas, "Cargando más…" o el aviso de que se están juntando más para ordenar.
    @ViewBuilder
    private func moreSection(results: [CVSearchItem], proxy: ScrollViewProxy) -> some View {
        if refine.isActive {
            if results.count < min(total, Self.refineCap) {
                if moreError {
                    retryButton
                } else {
                    HStack(spacing: 8) {
                        ProgressView()
                        Text("Buscando más para ordenar y filtrar… (\(results.count) de \(min(total, Self.refineCap)))")
                            .font(.footnote)
                            .foregroundStyle(Theme.ink2)
                    }
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 16)
                }
            } else if total > results.count {
                Text("Se ordenaron y filtraron los primeros \(results.count) de \(total). Escribí más palabras para encontrar el resto.")
                    .font(.footnote)
                    .foregroundStyle(Theme.ink2)
                    .padding(.top, 14)
            }
        } else if paged {
            if pageCount > 1 {
                PageBar(page: page, pages: pageCount, busy: loadingMore) { target in
                    Task {
                        await goToPage(target)
                        withAnimation { proxy.scrollTo("arriba", anchor: .top) }
                    }
                }
                .padding(.top, 14)
                if moreError {
                    Text("No se pudo cargar esa página. Probá de nuevo.")
                        .font(.footnote)
                        .foregroundStyle(Theme.magenta)
                        .padding(.top, 6)
                }
            }
        }
        // Todo seguido: al llegar al final se piden los siguientes (de a una página por vez).
        else if results.count < total {
            if moreError {
                retryButton
            } else {
                HStack(spacing: 8) {
                    ProgressView()
                    Text("Cargando más… (\(results.count) de \(total))")
                        .font(.footnote)
                        .foregroundStyle(Theme.ink2)
                }
                .frame(maxWidth: .infinity)
                .padding(.vertical, 16)
                // Nuevo cada vez que llegan más: si sigue a la vista, pide la página siguiente.
                .id(results.count)
                .onAppear { Task { await loadMore() } }
            }
        }
    }

    private var retryButton: some View {
        Button {
            moreError = false
            if refine.isActive { searchID += 1 } else { Task { await loadMore() } }
        } label: {
            Text("No se pudieron cargar más. Tocá para probar de nuevo.")
                .font(.subheadline.weight(.semibold))
                .frame(maxWidth: .infinity)
                .padding(12)
                .detailButtonBackground(.secondary)
        }
        .buttonStyle(.plain)
        .padding(.top, 12)
    }

    // MARK: Datos

    /// Tus archivos cuyo nombre tiene lo que escribiste (hasta 5).
    private var localMatches: [LocalComic] {
        guard kind == .series || kind == .issues else { return [] }
        let q = trimmed
        guard q.count >= 2 else { return [] }
        return Array(LocalLibrary.shared.items.filter {
            $0.displayTitle.range(of: q, options: [.caseInsensitive, .diacriticInsensitive]) != nil
        }.prefix(5))
    }

    private func route(for item: CVSearchItem) -> CVRoute {
        switch kind {
        case .series: return .series(id: item.id, name: item.name ?? "Serie")
        case .issues: return .issue(id: item.id, title: SearchResultRow.issueTitle(item))
        case .characters: return .character(id: item.id, name: item.name ?? "Personaje")
        case .people: return .person(id: item.id, name: item.name ?? "Autor")
        case .arcs: return .arc(id: item.id, name: item.name ?? "Arco")
        }
    }

    /// Editorial (o serie, en los números) de un resultado.
    private func groupName(_ item: CVSearchItem) -> String? {
        let name = kind == .issues ? item.volume?.name : item.publisher?.name
        guard let name, !name.isEmpty else { return nil }
        return name
    }

    /// Las editoriales (o series) que aparecen en los resultados, las que más se repiten primero.
    private var groupOptions: [SearchGroupOption] {
        guard let results else { return [] }
        var counts: [String: Int] = [:]
        for item in results {
            if let name = groupName(item) { counts[name, default: 0] += 1 }
        }
        let options = counts.map { SearchGroupOption(name: $0.key, count: $0.value) }
            .sorted { $0.count != $1.count ? $0.count > $1.count : $0.name < $1.name }
        return Array(options.prefix(15))
    }

    /// Los resultados con los filtros y el orden elegidos (los empates quedan como los dio Comic Vine).
    private func refined(_ items: [CVSearchItem]) -> [CVSearchItem] {
        let r = refine
        let list = items.filter { item in
            if let group = r.group, groupName(item) != group { return false }
            if r.decade != .all, !r.decade.contains(item.year) { return false }
            if r.comicsOnly, !ComicPublishers.isComics(item.publisher?.name) { return false }
            if r.hideOneShots, (item.countOfIssues ?? 2) <= 1 { return false }
            return true
        }
        let indexed = Array(list.enumerated())
        let sorted: [(offset: Int, element: CVSearchItem)]
        switch r.sort {
        case .relevance:
            return list
        case .newest:
            sorted = indexed.sorted { a, b in
                let ya = a.element.year ?? Int.min, yb = b.element.year ?? Int.min
                return ya != yb ? ya > yb : a.offset < b.offset
            }
        case .oldest:
            sorted = indexed.sorted { a, b in
                let ya = a.element.year ?? Int.max, yb = b.element.year ?? Int.max
                return ya != yb ? ya < yb : a.offset < b.offset
            }
        case .az:
            sorted = indexed.sorted { a, b in
                let order = sortTitle(a.element).localizedStandardCompare(sortTitle(b.element))
                return order != .orderedSame ? order == .orderedAscending : a.offset < b.offset
            }
        case .mostIssues:
            sorted = indexed.sorted { a, b in
                let ca = a.element.countOfIssues ?? -1, cb = b.element.countOfIssues ?? -1
                return ca != cb ? ca > cb : a.offset < b.offset
            }
        case .mostAppearances:
            sorted = indexed.sorted { a, b in
                let ca = a.element.countOfIssueAppearances ?? -1, cb = b.element.countOfIssueAppearances ?? -1
                return ca != cb ? ca > cb : a.offset < b.offset
            }
        }
        return sorted.map(\.element)
    }

    private func sortTitle(_ item: CVSearchItem) -> String {
        kind == .issues ? SearchResultRow.issueTitle(item) : (item.name ?? "")
    }

    private var pageCount: Int { max((total + perPage - 1) / perPage, page) }

    private func countText(shown: Int, loaded: Int) -> String {
        if refine.isActive {
            return kind.count(shown) + (total > loaded ? " · de \(loaded) cargados" : "")
        }
        if paged && pageCount > 1 { return "\(kind.count(total)) · página \(page) de \(pageCount)" }
        if total > loaded { return "\(kind.count(total)) · bajá para ver más" }
        return kind.count(loaded)
    }

    /// Guarda lo que buscaste si encontró algo.
    @MainActor private func rememberQuery() {
        let q = trimmed
        guard !q.isEmpty, let results, !results.isEmpty else { return }
        recents.add(q, kind: kind)
    }

    /// Tapas (o fotos) para las categorías: lo último de tus listas y tus favoritos.
    @MainActor private static func categoryArt() -> [SearchKind: URL] {
        var art: [SearchKind: URL] = [:]
        let entries = RealLibrary.shared.entries.values.sorted { $0.updated > $1.updated }
        func first(_ match: (RealLibrary.Entry) -> Bool) -> URL? {
            entries.first { match($0) && $0.coverURL != nil }?.coverURL.flatMap { URL(string: $0) }
        }
        let issue = first { $0.isIssue }
        art[.series] = first { $0.isSeries } ?? issue
        art[.issues] = first { $0.isIssue && $0.coverURL.flatMap { URL(string: $0) } != art[.series] } ?? issue
        art[.arcs] = first { $0.isArc }
        let favorites = ProfileFavorites.shared.items
        art[.characters] = favorites.first { $0.kind == .character && $0.image != nil }?.image.flatMap { URL(string: $0) }
        art[.people] = favorites.first { $0.kind == .person && $0.image != nil }?.image.flatMap { URL(string: $0) }
        return art
    }

    // MARK: Consultas

    /// `live`: mientras escribís (no esconde el teclado y deja los resultados anteriores hasta que lleguen los nuevos).
    @MainActor private func search(live: Bool = false) async {
        let q = trimmed
        let k = kind
        guard !q.isEmpty else { return }
        if !live {
            focused = false
            recents.add(q, kind: k)
        }
        loading = true
        errorText = nil
        do {
            let found = try await ComicVineKey.client.searchPage(q, resource: k.resource, page: 1)
            // Si mientras tanto cambiaste lo escrito o el tipo, esta respuesta ya no sirve.
            if q == trimmed && k == kind {
                results = found.results
                total = found.total
                page = 1
                perPage = max(found.results.count, 1)
                moreError = false
                searchID += 1
            }
        } catch {
            // Si se canceló porque seguiste escribiendo, no es un error.
            if !Task.isCancelled && !(error is CancellationError) { errorText = CVText.message(for: error) }
        }
        loading = false
    }

    /// Por páginas: muestra solo la página `target`.
    @MainActor private func goToPage(_ target: Int) async {
        let q = trimmed
        let k = kind
        guard !loadingMore, !q.isEmpty, target >= 1 else { return }
        loadingMore = true
        moreError = false
        defer { loadingMore = false }
        do {
            let found = try await ComicVineKey.client.searchPage(q, resource: k.resource, page: target)
            guard q == trimmed, k == kind else { return }
            results = found.results
            page = target
            if found.total > 0 { total = found.total }
            searchID += 1
        } catch {
            moreError = true
        }
    }

    /// La página siguiente de resultados, agregada abajo (sin repetir).
    @MainActor private func loadMore() async {
        let q = trimmed
        let k = kind
        guard !loadingMore, !q.isEmpty, let current = results, current.count < total else { return }
        loadingMore = true
        moreError = false
        defer { loadingMore = false }
        do {
            let next = try await ComicVineKey.client.searchPage(q, resource: k.resource, page: page + 1)
            guard q == trimmed, k == kind else { return }
            let seen = Set(current.map(\.id))
            let fresh = next.results.filter { !seen.contains($0.id) }
            page += 1
            results = current + fresh
            // Si Comic Vine ya no devuelve nada nuevo, no hay más para pedir.
            if fresh.isEmpty { total = current.count }
        } catch {
            moreError = true
        }
    }

    /// Con orden o filtros: trae páginas hasta tener todos (o 150).
    @MainActor private func fillForRefine() async {
        guard refine.isActive, results != nil else { return }
        try? await Task.sleep(for: .milliseconds(600))
        var rounds = 0
        while !Task.isCancelled, refine.isActive, !moreError, rounds < 40,
              let current = results, current.count < min(total, Self.refineCap) {
            rounds += 1
            if loadingMore {
                try? await Task.sleep(for: .milliseconds(300))
                continue
            }
            await loadMore()
        }
    }
}

// MARK: - Piezas

/// Una búsqueda reciente: tocarla la repite, la ✕ la saca.
private struct RecentSearchChip: View {
    let item: RecentSearches.Item
    let onTap: () -> Void
    let onRemove: () -> Void

    var body: some View {
        HStack(spacing: 4) {
            Button(action: onTap) {
                HStack(spacing: 5) {
                    if item.kind != .series {
                        Image(systemName: item.kind.icon)
                            .font(.caption)
                            .foregroundStyle(Theme.ink2)
                    }
                    Text(item.text)
                        .lineLimit(1)
                        .frame(maxWidth: 220, alignment: .leading)
                }
                .foregroundStyle(Theme.ink)
            }
            .buttonStyle(.plain)
            .accessibilityLabel("Buscar \(item.text) en \(item.kind.title.lowercased())")
            Button(action: onRemove) {
                Image(systemName: "xmark")
                    .font(.caption.weight(.bold))
                    .foregroundStyle(Theme.ink2)
                    .frame(width: 26, height: 26)
                    .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityLabel("Quitar \(item.text) de las búsquedas recientes")
        }
        .font(.subheadline)
        .padding(.leading, 14)
        .padding(.trailing, 6)
        .padding(.vertical, 5)
        .overlay(Capsule().stroke(Theme.line))
    }
}

/// Cuadro de una categoría: nombre arriba y una tapa inclinada (o un dibujo) abajo a la derecha.
private struct SearchCategoryTile: View {
    let title: String
    let icon: String
    let art: URL?
    let selected: Bool

    var body: some View {
        ZStack(alignment: .topLeading) {
            Theme.card
            Group {
                if let art {
                    RemoteCover(url: art)
                        .frame(width: 66)
                        .shadow(color: .black.opacity(0.25), radius: 6, y: 3)
                } else {
                    RoundedRectangle(cornerRadius: 10, style: .continuous)
                        .fill(LinearGradient(colors: [Theme.magenta, Theme.magenta.opacity(0.55)],
                                             startPoint: .topLeading, endPoint: .bottomTrailing))
                        .frame(width: 66, height: 84)
                        .overlay(Image(systemName: icon).font(.title2.weight(.semibold)).foregroundStyle(Theme.onAccent))
                }
            }
            .rotationEffect(.degrees(-9))
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .bottomTrailing)
            .offset(x: -12, y: 22)
            .accessibilityHidden(true)
            Text(title)
                .font(.headline)
                .foregroundStyle(Theme.ink)
                .lineLimit(2)
                .padding(14)
        }
        .frame(height: 104)
        .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
        .overlay(RoundedRectangle(cornerRadius: 14, style: .continuous)
            .strokeBorder(selected ? Theme.magenta : Theme.line, lineWidth: selected ? 2 : 1))
        .contentShape(RoundedRectangle(cornerRadius: 14))
        .accessibilityElement(children: .combine)
        .accessibilityAddTraits(selected ? .isSelected : [])
    }
}

/// Botón con forma de cápsula (Ordenar, Filtros).
private struct RefineChip: View {
    let icon: String
    let text: String
    let active: Bool

    var body: some View {
        HStack(spacing: 6) {
            Image(systemName: icon).font(.caption.weight(.bold))
            Text(text).font(.subheadline.weight(.semibold))
            Image(systemName: "chevron.down").font(.caption2.weight(.bold))
        }
        .foregroundStyle(active ? Theme.magenta : Theme.ink)
        .padding(.horizontal, 12)
        .padding(.vertical, 8)
        .background(Theme.chip, in: Capsule())
        .overlay(Capsule().stroke(active ? Theme.magenta : Color.clear, lineWidth: 1.5))
    }
}

/// Un filtro puesto, con ✕ para sacarlo.
private struct ActiveFilterChip: View {
    let text: String
    let onRemove: () -> Void

    var body: some View {
        Button(action: onRemove) {
            HStack(spacing: 5) {
                Text(text).lineLimit(1).frame(maxWidth: 220, alignment: .leading)
                Image(systemName: "xmark").font(.caption2.weight(.bold))
            }
            .font(.footnote.weight(.semibold))
            .foregroundStyle(Theme.magenta)
            .padding(.horizontal, 10)
            .padding(.vertical, 6)
            .background(Theme.magenta.opacity(0.12), in: Capsule())
        }
        .buttonStyle(.plain)
        .accessibilityLabel("Quitar filtro \(text)")
    }
}

/// Un resultado: tapa (o foto redonda para personajes y autores), nombre y datos.
private struct SearchResultRow: View {
    let kind: SearchKind
    let item: CVSearchItem

    /// "Amazing Spider-Man #15".
    static func issueTitle(_ item: CVSearchItem) -> String {
        let number = item.issueNumber.map { "#\($0)" }
        let title = [item.volume?.name, number].compactMap { $0 }.joined(separator: " ")
        return title.isEmpty ? (item.name ?? "Número") : title
    }

    private var title: String {
        kind == .issues ? Self.issueTitle(item) : (item.name ?? "Sin nombre")
    }

    private var subtitle: String {
        switch kind {
        case .series:
            let issues = item.countOfIssues.map { $0 == 1 ? "1 número" : "\($0) números" }
            return CVText.join([item.startYear, item.publisher?.name, issues])
        case .issues:
            return CVText.join([item.name, item.year.map(String.init)])
        case .characters:
            let real = item.realName.flatMap { $0 != item.name ? $0 : nil }
            let appearances = (item.countOfIssueAppearances ?? 0) > 0 ? "\(item.countOfIssueAppearances ?? 0) apariciones" : nil
            return CVText.join([real, item.publisher?.name, appearances])
        case .people:
            return CVText.plain(item.deck) ?? ""
        case .arcs:
            return CVText.join([item.publisher?.name])
        }
    }

    var body: some View {
        HStack(alignment: .top, spacing: 12) {
            if kind == .characters || kind == .people {
                RemoteCircle(url: item.image?.small, name: item.name ?? "?")
                    .frame(width: 56, height: 56)
            } else {
                RemoteCover(url: item.image?.small).frame(width: 56)
            }
            VStack(alignment: .leading, spacing: 4) {
                Text(title)
                    .font(.callout.weight(.bold))
                    .foregroundStyle(Theme.ink)
                    .multilineTextAlignment(.leading)
                if !subtitle.isEmpty {
                    Text(subtitle)
                        .font(.footnote)
                        .foregroundStyle(Theme.ink2)
                        .lineLimit(2)
                        .multilineTextAlignment(.leading)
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

/// Orden y filtros del buscador (cambian según lo que buscás).
private struct SearchFiltersSheet: View {
    let kind: SearchKind
    @Binding var refine: SearchRefine
    let groups: [SearchGroupOption]
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            Form {
                Section("Ordenar") {
                    Picker("Ordenar por", selection: $refine.sort) {
                        ForEach(kind.sorts) { Text($0.title).tag($0) }
                    }
                }
                if let label = kind.groupLabel {
                    Section {
                        Picker(label, selection: $refine.group) {
                            Text("Todas").tag(String?.none)
                            ForEach(groups) { option in
                                Text("\(option.name) (\(option.count))").tag(Optional(option.name))
                            }
                            if let current = refine.group, !groups.contains(where: { $0.name == current }) {
                                Text(current).tag(Optional(current))
                            }
                        }
                    } footer: {
                        Text("Salen de los resultados que ya se cargaron.")
                    }
                }
                if kind.hasDecade {
                    Section {
                        Picker("Época", selection: $refine.decade) {
                            ForEach(SearchDecade.allCases) { Text($0.title).tag($0) }
                        }
                    }
                }
                if kind.hasComicsOnly || kind.hasOneShots {
                    Section {
                        if kind.hasComicsOnly {
                            Toggle("Solo editoriales de cómics", isOn: $refine.comicsOnly)
                        }
                        if kind.hasOneShots {
                            Toggle("Sin series de un solo número", isOn: $refine.hideOneShots)
                        }
                    } footer: {
                        if kind.hasComicsOnly {
                            Text("\"Solo editoriales de cómics\" saca el manga, las ediciones de otros países y las editoriales chicas.")
                        }
                    }
                }
                if refine.isActive {
                    Section {
                        Button("Quitar filtros y orden", role: .destructive) { refine = SearchRefine() }
                    }
                }
            }
            .navigationTitle("Filtros")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button("Listo") { dismiss() }
                }
            }
        }
    }
}
