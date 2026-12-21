import SwiftUI

// Buscador de cómics reales con Comic Vine: series, sus números y la ficha de cada número.
// Datos y portadas: Comic Vine. Las portadas se cargan al momento y no se guardan.

/// A qué pantalla de Comic Vine ir.
enum CVRoute: Hashable {
    case search
    case series(id: Int, name: String)
    case issue(id: Int, title: String)
    case arc(id: Int, name: String)
    /// Una persona (guionista, dibujante…) y sus obras.
    case person(id: Int, name: String)
    /// Qué hizo una persona en una serie.
    case personWork(personID: Int, personName: String, volumeID: Int, volumeName: String)
}

/// La clave de Comic Vine guardada en este iPhone (se carga en Perfil → Configuración → Cuentas).
enum ComicVineKey {
    static let storageKey = "comicvine.apiKey"
    static var current: String { UserDefaults.standard.string(forKey: storageKey) ?? "" }
    static var client: ComicVineClient { ComicVineClient(apiKey: current) }
}

/// Elige la pantalla según la ruta.
struct CVDestination: View {
    let route: CVRoute

    var body: some View {
        switch route {
        case .search:
            SeriesSearchView()
        case .series(let id, let name):
            SeriesView(id: id, name: name)
        case .issue(let id, let title):
            IssueView(id: id, title: title)
        case .arc(let id, let name):
            ArcFolderView(arcID: id, name: name)
        case .person(let id, let name):
            PersonView(id: id, name: name)
        case .personWork(let personID, let personName, let volumeID, let volumeName):
            PersonWorkView(personID: personID, personName: personName, volumeID: volumeID, volumeName: volumeName)
        }
    }
}

// MARK: - Buscador

struct SeriesSearchView: View {
    static let pagedKey = "search.paged"
    /// Por páginas (Perfil → Configuración) o todos seguidos.
    @AppStorage(SeriesSearchView.pagedKey) private var paged = false
    /// Por páginas: cuántas series trae cada página (lo que devolvió la primera).
    @State private var perPage = 30
    @State private var query = ""
    @State private var results: [CVVolumeSummary]?
    /// Cuántas series encontró Comic Vine en total y la última página que se pidió (se cargan más al bajar).
    @State private var total = 0
    @State private var page = 1
    @State private var loadingMore = false
    @State private var moreError = false
    @State private var loading = false
    @State private var errorText: String?
    @FocusState private var focused: Bool

    var body: some View {
        ScrollViewReader { proxy in
        ScrollView {
            Color.clear.frame(height: 0).id("arriba")
            // Lazy: las filas (y el "Cargando más…" del final) se arman recién cuando aparecen en pantalla.
            LazyVStack(alignment: .leading, spacing: 0) {
                if ComicVineKey.current.isEmpty {
                    NoKeyNotice()
                } else {
                    HStack(spacing: 8) {
                        Image(systemName: "magnifyingglass").foregroundStyle(Theme.ink2)
                        TextField("Buscar cómics", text: $query)
                            .textInputAutocapitalization(.never)
                            .autocorrectionDisabled()
                            .submitLabel(.search)
                            .focused($focused)
                            .onSubmit { Task { await search() } }
                    }
                    .padding(.horizontal, 12)
                    .padding(.vertical, 10)
                    .background(Theme.chip, in: RoundedRectangle(cornerRadius: 12))

                    // Mientras escribís: tus cómics que coinciden (al instante, sin internet).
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
                            Text(countText(results))
                                .font(.footnote)
                                .foregroundStyle(Theme.ink2)
                                .padding(.top, 12)
                            ForEach(results) { series in
                                NavigationLink(value: CVRoute.series(id: series.id, name: series.name ?? "Serie")) {
                                    SeriesRow(series: series)
                                }
                                .buttonStyle(.plain)
                            }
                            if paged {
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
                            // Todo seguido: al llegar al final se piden las siguientes (de a una página por vez).
                            else if results.count < total {
                                if moreError {
                                    Button { Task { await loadMore() } } label: {
                                        Text("No se pudieron cargar más. Tocá para probar de nuevo.")
                                            .font(.subheadline.weight(.semibold))
                                            .frame(maxWidth: .infinity)
                                            .padding(12)
                                            .detailButtonBackground(.secondary)
                                    }
                                    .buttonStyle(.plain)
                                    .padding(.top, 12)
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
                    }
                }
                if let results, !results.isEmpty {
                    Text("Datos y portadas: Comic Vine.")
                        .font(.caption2)
                        .foregroundStyle(Theme.ink2)
                        .padding(.top, 20)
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
        .onAppear { if results == nil { focused = true } }
        // Resultados mientras escribís: busca solo después de una pausa de 0,7 s y con 3 letras o más
        // (Comic Vine permite unas 200 consultas por hora; las búsquedas repetidas salen de la memoria).
        .task(id: query) {
            let q = query.trimmingCharacters(in: .whitespacesAndNewlines)
            if q.isEmpty { results = nil; errorText = nil; return }
            guard q.count >= 3, !ComicVineKey.current.isEmpty else { return }
            try? await Task.sleep(for: .milliseconds(700))
            guard !Task.isCancelled else { return }
            await search(live: true)
        }
    }

    /// Tus archivos cuyo nombre tiene lo que escribiste (hasta 5).
    private var localMatches: [LocalComic] {
        let q = query.trimmingCharacters(in: .whitespacesAndNewlines)
        guard q.count >= 2 else { return [] }
        return Array(LocalLibrary.shared.items.filter {
            $0.displayTitle.range(of: q, options: [.caseInsensitive, .diacriticInsensitive]) != nil
        }.prefix(5))
    }

    /// `live`: mientras escribís (no esconde el teclado y deja los resultados anteriores hasta que lleguen los nuevos).
    private func search(live: Bool = false) async {
        let q = query.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !q.isEmpty else { return }
        if !live { focused = false }
        loading = true
        errorText = nil
        do {
            let found = try await ComicVineKey.client.searchSeriesPage(q, page: 1)
            // Si mientras tanto cambiaste lo escrito, esta respuesta ya no sirve.
            if q == query.trimmingCharacters(in: .whitespacesAndNewlines) {
                results = found.results
                total = found.total
                page = 1
                perPage = max(found.results.count, 1)
                moreError = false
            }
        } catch {
            // Si se canceló porque seguiste escribiendo, no es un error.
            if !Task.isCancelled && !(error is CancellationError) { errorText = CVText.message(for: error) }
        }
        loading = false
    }

    private var pageCount: Int { max((total + perPage - 1) / perPage, page) }

    private func countText(_ results: [CVVolumeSummary]) -> String {
        if paged && pageCount > 1 { return "\(total) series · página \(page) de \(pageCount)" }
        if total > results.count { return "\(total) series · bajá para ver más" }
        return results.count == 1 ? "1 serie" : "\(results.count) series"
    }

    /// Por páginas: muestra solo la página `target`.
    private func goToPage(_ target: Int) async {
        let q = query.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !loadingMore, !q.isEmpty, target >= 1 else { return }
        loadingMore = true
        moreError = false
        defer { loadingMore = false }
        do {
            let found = try await ComicVineKey.client.searchSeriesPage(q, page: target)
            guard q == query.trimmingCharacters(in: .whitespacesAndNewlines) else { return }
            results = found.results
            page = target
            if found.total > 0 { total = found.total }
        } catch {
            moreError = true
        }
    }

    /// La página siguiente de resultados, agregada abajo (sin repetir series).
    private func loadMore() async {
        let q = query.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !loadingMore, !q.isEmpty, let current = results, current.count < total else { return }
        loadingMore = true
        moreError = false
        defer { loadingMore = false }
        do {
            let next = try await ComicVineKey.client.searchSeriesPage(q, page: page + 1)
            guard q == query.trimmingCharacters(in: .whitespacesAndNewlines) else { return }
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
}

/// Botones de páginas: ‹ 1 … 4 5 6 … 20 › (la actual resaltada).
private struct PageBar: View {
    let page: Int
    let pages: Int
    let busy: Bool
    let onGo: (Int) -> Void

    var body: some View {
        let shown = Array(Set([1, pages] + Array(page - 1 ... page + 1)).filter { (1 ... pages).contains($0) }).sorted()
        HStack(spacing: 4) {
            chip("‹", enabled: page > 1, label: "Página anterior") { onGo(page - 1) }
            ForEach(Array(shown.enumerated()), id: \.element) { index, n in
                if index > 0 && n - shown[index - 1] > 1 {
                    Text("…").foregroundStyle(Theme.ink2)
                }
                chip("\(n)", enabled: true, selected: n == page, label: "Página \(n)") { if n != page { onGo(n) } }
            }
            chip("›", enabled: page < pages, label: "Página siguiente") { onGo(page + 1) }
            if busy { ProgressView().padding(.leading, 4) }
        }
        .frame(maxWidth: .infinity)
    }

    private func chip(_ text: String, enabled: Bool, selected: Bool = false, label: String,
                      action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Text(text)
                .font(.callout.weight(.bold))
                .foregroundStyle(selected ? Theme.onAccent : (enabled ? Theme.ink : Theme.ink2.opacity(0.4)))
                .frame(width: 40, height: 40)
                .background(selected ? Theme.magenta : Theme.chip, in: RoundedRectangle(cornerRadius: 10))
        }
        .buttonStyle(.plain)
        .disabled(!enabled || busy)
        .accessibilityLabel(label)
    }
}

/// Un cómic tuyo entre los resultados del buscador.
private struct LocalMatchRow: View {
    let comic: LocalComic

    var body: some View {
        HStack(alignment: .center, spacing: 12) {
            LocalCover(comic: comic).frame(width: 40)
            VStack(alignment: .leading, spacing: 3) {
                Text(comic.displayTitle)
                    .font(.callout.weight(.bold))
                    .foregroundStyle(Theme.ink)
                    .lineLimit(2)
                    .multilineTextAlignment(.leading)
                Text(comic.isFinished ? "Leído" : "En tu Biblioteca")
                    .font(.footnote)
                    .foregroundStyle(Theme.magenta)
            }
            Spacer(minLength: 0)
            Image(systemName: "chevron.right")
                .font(.footnote.weight(.bold))
                .foregroundStyle(Theme.ink2)
        }
        .padding(.vertical, 8)
        .overlay(alignment: .bottom) { Rectangle().fill(Theme.line).frame(height: 1) }
        .contentShape(Rectangle())
    }
}

private struct SeriesRow: View {
    let series: CVVolumeSummary

    var body: some View {
        HStack(alignment: .top, spacing: 12) {
            RemoteCover(url: series.image?.small).frame(width: 56)
            VStack(alignment: .leading, spacing: 4) {
                Text(series.name ?? "Sin título")
                    .font(.callout.weight(.bold))
                    .foregroundStyle(Theme.ink)
                    .multilineTextAlignment(.leading)
                Text(CVText.join([series.startYear, series.publisher?.name]))
                .font(.footnote)
                .foregroundStyle(Theme.ink2)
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

// MARK: - Ficha de una serie

struct SeriesView: View {
    let id: Int
    let name: String

    @State private var detail: CVVolumeDetail?
    @State private var issues: [CVIssueSummary] = []
    @State private var total = 0
    @State private var loading = true
    @State private var loadingMore = false
    @State private var errorText: String?

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 0) {
                if let detail {
                    header(detail)
                    RealLibraryControls(series: detail)
                    ReviewSection(template: RealLibrary.makeEntry(detail))
                    ComicVineSummary(deck: detail.deck, description: detail.description)
                        .padding(.top, 16)
                    SectionTitle("Números")
                    if issues.isEmpty {
                        Text("Comic Vine no tiene números cargados para esta serie.")
                            .font(.subheadline)
                            .foregroundStyle(Theme.ink2)
                    }
                    ForEach(issues) { issue in
                        NavigationLink(value: CVRoute.issue(id: issue.id, title: CVText.issueTitle(series: detail.name ?? name, number: issue.issueNumber))) {
                            IssueRow(issue: issue)
                        }
                        .buttonStyle(.plain)
                    }
                    if issues.count < total {
                        Button {
                            Task { await loadMore() }
                        } label: {
                            Text(loadingMore ? "Cargando…" : "Ver más números (\(total - issues.count) más)")
                                .font(.subheadline.weight(.bold))
                                .frame(maxWidth: .infinity)
                                .padding(12)
                                .detailButtonBackground(.secondary)
                        }
                        .buttonStyle(.plain)
                        .disabled(loadingMore)
                        .padding(.top, 14)
                    }
                    AttributionFooter(link: detail.siteDetailUrl.flatMap { URL(string: $0) })
                } else if loading {
                    LoadingRow(text: "Cargando la serie…")
                } else if let errorText {
                    ErrorNotice(text: errorText) { Task { await load() } }
                }
            }
            .padding(.horizontal, 18)
            .padding(.vertical, 12)
            .background(alignment: .top) {
                DetailBackdrop { RemoteCover(url: detail?.image?.medium) }
            }
        }
        .background(ModernScreenBackground())
        .navigationTitle(name)
        .navigationBarTitleDisplayMode(.inline)
        .toolbar(.visible, for: .navigationBar)
        .onAppear { BrowsingContext.current = ReadContext(kind: .series, id: id, name: name) }
        .task { if detail == nil { await load() } }
    }

    private func header(_ d: CVVolumeDetail) -> some View {
        HStack(alignment: .bottom, spacing: 16) {
            RemoteCover(url: d.image?.medium).frame(width: 120).detailHeroGlow()
            VStack(alignment: .leading, spacing: 6) {
                Text(d.name ?? name)
                    .font(.system(size: 24, weight: .black).width(Theme.titleWidth))
                    .foregroundStyle(Theme.ink)
                if let publisher = d.publisher?.name {
                    Text(publisher).font(.subheadline).foregroundStyle(Theme.ink2)
                }
                Text(CVText.join([
                    d.startYear.map { "Desde \($0)" },
                    d.countOfIssues.map { "\($0) \($0 == 1 ? "número" : "números")" },
                ]))
                .font(.subheadline)
                .foregroundStyle(Theme.ink2)
            }
        }
    }

    private func load() async {
        loading = true
        errorText = nil
        do {
            let client = ComicVineKey.client
            detail = try await client.series(id: id)
            let page = try await client.issues(ofSeries: id, offset: 0)
            issues = page.items
            total = page.total
        } catch {
            errorText = CVText.message(for: error)
        }
        loading = false
    }

    private func loadMore() async {
        loadingMore = true
        if let page = try? await ComicVineKey.client.issues(ofSeries: id, offset: issues.count) {
            let known = Set(issues.map(\.id))
            issues += page.items.filter { !known.contains($0.id) }
            total = page.total
            if page.items.isEmpty { total = issues.count }
        }
        loadingMore = false
    }
}

struct IssueRow: View {
    let issue: CVIssueSummary

    var body: some View {
        let owned = LocalLibrary.shared.items.contains { $0.cvIssueID == issue.id }
        HStack(alignment: .center, spacing: 12) {
            RemoteCover(url: issue.image?.small).frame(width: 44)
            VStack(alignment: .leading, spacing: 3) {
                HStack(spacing: 6) {
                    Text(issue.issueNumber.map { "#\($0)" } ?? "Sin número")
                        .font(.system(size: 15, weight: .bold))
                        .foregroundStyle(Theme.ink)
                    if owned {
                        Label("En biblioteca", systemImage: "checkmark.seal.fill")
                            .font(.caption2.weight(.bold))
                            .foregroundStyle(Theme.magenta)
                    }
                }
                if let name = issue.name?.trimmingCharacters(in: .whitespaces), !name.isEmpty {
                    Text(name)
                        .font(.footnote)
                        .foregroundStyle(Theme.ink)
                        .lineLimit(2)
                        .multilineTextAlignment(.leading)
                }
                if let date = CVText.monthYear(issue.coverDate) {
                    Text(date).font(.caption).foregroundStyle(Theme.ink2)
                }
            }
            Spacer(minLength: 0)
            Image(systemName: "chevron.right")
                .font(.footnote.weight(.bold))
                .foregroundStyle(Theme.ink2)
        }
        .padding(.vertical, 8)
        .overlay(alignment: .bottom) { Rectangle().fill(Theme.line).frame(height: 1) }
        .contentShape(Rectangle())
    }
}

// MARK: - Ficha de un número

struct IssueView: View {
    let id: Int
    let title: String

    @State private var detail: CVIssueDetail?
    @State private var loading = true
    @State private var errorText: String?

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 0) {
                if let detail {
                    content(detail)
                } else if loading {
                    LoadingRow(text: "Cargando el cómic…")
                } else if let errorText {
                    ErrorNotice(text: errorText) { Task { await load() } }
                }
            }
            .padding(.horizontal, 18)
            .padding(.vertical, 12)
            .background(alignment: .top) {
                DetailBackdrop { RemoteCover(url: detail?.image?.medium) }
            }
        }
        .background(ModernScreenBackground())
        .navigationTitle(title)
        .navigationBarTitleDisplayMode(.inline)
        .toolbar(.visible, for: .navigationBar)
        .task { if detail == nil { await load() } }
    }

    @ViewBuilder
    private func content(_ d: CVIssueDetail) -> some View {
        let modern = AppearanceSettings.shared.modern
        RemoteCover(url: d.image?.medium)
            .frame(width: modern ? 210 : 200)
            .detailHeroGlow()
            .frame(maxWidth: .infinity)
            .padding(.top, modern ? 12 : 0)

        // Con el estilo moderno, el título y los datos van centrados debajo de la tapa.
        VStack(alignment: modern ? .center : .leading, spacing: 0) {
            Text(CVText.issueTitle(series: d.volume?.name ?? title, number: d.issueNumber))
                .font(.system(size: 26, weight: .black).width(Theme.titleWidth))
                .foregroundStyle(Theme.ink)
                .multilineTextAlignment(modern ? .center : .leading)
                .misprint(0.7)
                .padding(.top, 16)
            if let name = d.name?.trimmingCharacters(in: .whitespaces), !name.isEmpty {
                Text(name).font(.headline).foregroundStyle(Theme.ink).padding(.top, 4)
                    .multilineTextAlignment(modern ? .center : .leading)
            }

            VStack(alignment: modern ? .center : .leading, spacing: 4) {
                if let store = CVText.fullDate(d.storeDate) {
                    Text("Salida en comiquerías: \(store)")
                }
                if let cover = CVText.monthYear(d.coverDate) {
                    Text("Fecha de tapa: \(cover)")
                }
            }
            .font(.subheadline)
            .foregroundStyle(Theme.ink2)
            .padding(.top, 8)

            if let volume = d.volume {
                NavigationLink(value: CVRoute.series(id: volume.id, name: volume.name ?? "Serie")) {
                    Label("Ver toda la serie", systemImage: "books.vertical")
                        .font(.subheadline.weight(.bold))
                        .foregroundStyle(Theme.magenta)
                        .padding(.horizontal, modern ? 14 : 0)
                        .padding(.vertical, modern ? 8 : 0)
                        .background {
                            if modern {
                                Capsule().fill(.ultraThinMaterial)
                                    .overlay(Capsule().strokeBorder(.white.opacity(0.18), lineWidth: 1))
                            }
                        }
                }
                .padding(.top, 10)
            }
        }
        .frame(maxWidth: .infinity, alignment: modern ? .center : .leading)

        LibraryAvailability(detail: d)

        // Leer en la app oficial de Marvel Comics (solo cómics de Marvel; ver MarvelWeb.swift).
        MarvelReadButton(cvID: d.id, volumeID: d.volume?.id,
                         query: MarvelQuery(series: d.volume?.name ?? "", number: d.issueNumber ?? "",
                                            year: d.coverDate.flatMap { Int($0.prefix(4)) },
                                            cover: d.image?.medium, volumeID: d.volume?.id,
                                            arcIDs: (d.storyArcCredits ?? []).map(\.id)))

        // "De qué se trata" va justo debajo de Leer / Descargar.
        if ComicVineSummary.hasContent(deck: d.deck, description: d.description) {
            SectionTitle("De qué se trata")
            ComicVineSummary(deck: d.deck, description: d.description)
        }

        AddToListButton(item: .comicVine(d.id,
                                         title: CVText.issueTitle(series: d.volume?.name ?? title, number: d.issueNumber),
                                         series: d.volume?.name, number: d.issueNumber,
                                         year: d.coverDate.map { String($0.prefix(4)) },
                                         cover: d.image?.small?.absoluteString))

        RealLibraryControls(detail: d)
            // Si ya estaba en tus listas sin guionistas ni personajes (viene de un archivo), se completan.
            .task(id: d.id) { RealLibrary.shared.completeCredits(RealLibrary.makeEntry(d)) }
        MetronCommunityRating(cvID: d.id)
        ReviewSection(template: RealLibrary.makeEntry(d))

        let credits = CVText.groupCredits(d.personCredits ?? [])
        if !credits.isEmpty {
            SectionTitle("Autores")
            PeopleStrip(credits: credits, volumeID: d.volume?.id)
        }

        let characters = d.characterCredits ?? []
        if !characters.isEmpty {
            SectionTitle("Personajes")
            CharacterStrip(refs: characters)
        }

        let arcs = d.storyArcCredits ?? []
        if !arcs.isEmpty {
            SectionTitle("Forma parte de")
            ArcStrip(refs: arcs)
        }

        AttributionFooter(link: d.siteDetailUrl.flatMap { URL(string: $0) })
    }

    private func load() async {
        loading = true
        errorText = nil
        do {
            detail = try await ComicVineKey.client.issue(id: id)
        } catch {
            errorText = CVText.message(for: error)
        }
        loading = false
    }
}

// MARK: - Piezas compartidas



struct LoadingRow: View {
    let text: String

    var body: some View {
        HStack(spacing: 10) {
            ProgressView()
            Text(text).foregroundStyle(Theme.ink2)
        }
        .frame(maxWidth: .infinity)
        .padding(.vertical, 40)
    }
}

struct ErrorNotice: View {
    let text: String
    let retry: () -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            Text(text).font(.subheadline).foregroundStyle(Theme.ink)
            Button("Probar de nuevo", action: retry)
                .buttonStyle(.borderedProminent)
                .tint(Theme.magenta)
        }
        .padding(14)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(Theme.card, in: RoundedRectangle(cornerRadius: 14))
        .overlay(RoundedRectangle(cornerRadius: 14).stroke(Theme.line))
        .padding(.top, 16)
    }
}

private struct NoKeyNotice: View {
    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            Text("Falta tu clave de Comic Vine")
                .font(.headline)
                .foregroundStyle(Theme.ink)
            AccountsLink()
        }
        .padding(14)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(Theme.card, in: RoundedRectangle(cornerRadius: 14))
        .overlay(RoundedRectangle(cornerRadius: 14).stroke(Theme.line))
    }
}

/// Aviso de dónde salen los datos, con enlace a la ficha en Comic Vine.
struct AttributionFooter: View {
    let link: URL?

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            Text("Datos y portadas: Comic Vine. Las portadas pertenecen a sus editoriales.")
            if let link {
                Link("Ver esta ficha en Comic Vine", destination: link)
                    .foregroundStyle(Theme.magenta)
            }
        }
        .font(.footnote)
        .foregroundStyle(Theme.ink2)
        .padding(.top, 28)
    }
}

// MARK: - Textos

enum CVText {
    static func message(for error: Error) -> String {
        (error as? ComicVineError)?.errorDescription ?? error.localizedDescription
    }

    static func join(_ parts: [String?]) -> String {
        parts.compactMap { $0 }.filter { !$0.isEmpty }.joined(separator: " · ")
    }

    static func issueTitle(series: String, number: String?) -> String {
        guard let number, !number.isEmpty else { return series }
        return "\(series) #\(number)"
    }

    private static let apiDate: DateFormatter = {
        let f = DateFormatter()
        f.calendar = Calendar(identifier: .gregorian)
        f.locale = Locale(identifier: "en_US_POSIX")
        f.dateFormat = "yyyy-MM-dd"
        return f
    }()

    private static func spanish(_ format: String) -> DateFormatter {
        let f = DateFormatter()
        f.locale = Locale(identifier: "es_AR")
        f.dateFormat = format
        return f
    }

    private static let monthYearFormatter = spanish("MMMM 'de' yyyy")
    private static let fullFormatter = spanish("d 'de' MMMM 'de' yyyy")

    static func monthYear(_ text: String?) -> String? {
        guard let text, let date = apiDate.date(from: text) else { return nil }
        let s = monthYearFormatter.string(from: date)
        return s.prefix(1).uppercased() + s.dropFirst()
    }

    static func fullDate(_ text: String?) -> String? {
        guard let text, let date = apiDate.date(from: text) else { return nil }
        return fullFormatter.string(from: date)
    }

    /// Del artículo largo de Comic Vine, se queda solo con la parte de la historia
    /// (el texto del principio y secciones como "Plot Summary"). Corta en la primera sección
    /// que no es de la historia: listas de personajes, arcos relacionados, ediciones, portadas…
    static func story(_ html: String?) -> String? {
        guard var s = html, !s.isEmpty else { return nil }
        // Fuera tablas e imágenes con epígrafe (por ejemplo, la lista de portadas).
        s = s.replacingOccurrences(of: "<table[\\s\\S]*?</table>", with: " ", options: [.regularExpression, .caseInsensitive])
        s = s.replacingOccurrences(of: "<figure[\\s\\S]*?</figure>", with: " ", options: [.regularExpression, .caseInsensitive])

        guard let headingRegex = try? NSRegularExpression(pattern: "<h[1-6][^>]*>([\\s\\S]*?)</h[1-6]>",
                                                          options: [.caseInsensitive]) else { return plain(s) }
        let ns = s as NSString
        let matches = headingRegex.matches(in: s, range: NSRange(location: 0, length: ns.length))

        let storyWords = ["plot", "summary", "synopsis", "overview", "premise", "resumen"]
        var kept: [String] = []
        var cursor = 0
        var currentIsStory = true   // el texto antes del primer título siempre cuenta
        for match in matches {
            if currentIsStory {
                kept.append(ns.substring(with: NSRange(location: cursor, length: match.range.location - cursor)))
            } else {
                break
            }
            let heading = (plain(ns.substring(with: match.range(at: 1))) ?? "").lowercased()
            currentIsStory = storyWords.contains { heading.contains($0) }
            cursor = match.range.location + match.range.length
        }
        if currentIsStory {
            kept.append(ns.substring(from: cursor))
        }
        return plain(kept.joined(separator: "\n"))
    }

    /// Comic Vine manda los textos con formato de página web (HTML). Esto les saca las etiquetas.
    /// Cambia los códigos de HTML por su letra: "&#8211;" → "–", "&amp;" → "&", "&rsquo;" → "’"…
    static func decodeEntities(_ text: String) -> String {
        guard text.contains("&") else { return text }
        var s = text
        // Números: &#8211; y &#x2013;
        if let regex = try? NSRegularExpression(pattern: "&#(x?)([0-9a-fA-F]+);") {
            let ns = s as NSString
            var out = ""
            var last = 0
            for match in regex.matches(in: s, range: NSRange(location: 0, length: ns.length)) {
                out += ns.substring(with: NSRange(location: last, length: match.range.location - last))
                let hex = match.range(at: 1).length > 0
                let digits = ns.substring(with: match.range(at: 2))
                if let value = UInt32(digits, radix: hex ? 16 : 10), let scalar = Unicode.Scalar(value) {
                    out += String(Character(scalar))
                } else {
                    out += ns.substring(with: match.range)
                }
                last = match.range.location + match.range.length
            }
            out += ns.substring(from: last)
            s = out
        }
        let named = ["&quot;": "\"", "&apos;": "'", "&lt;": "<", "&gt;": ">", "&nbsp;": " ",
                     "&ndash;": "–", "&mdash;": "—", "&hellip;": "…", "&lsquo;": "‘", "&rsquo;": "’",
                     "&ldquo;": "“", "&rdquo;": "”", "&laquo;": "«", "&raquo;": "»", "&iexcl;": "¡",
                     "&iquest;": "¿", "&ntilde;": "ñ", "&aacute;": "á", "&eacute;": "é", "&iacute;": "í",
                     "&oacute;": "ó", "&uacute;": "ú", "&times;": "×"]
        for (code, char) in named { s = s.replacingOccurrences(of: code, with: char) }
        // "&amp;" al final, para no armar códigos nuevos sin querer.
        return s.replacingOccurrences(of: "&amp;", with: "&")
    }

    static func plain(_ html: String?) -> String? {
        guard var s = html, !s.isEmpty else { return nil }
        s = s.replacingOccurrences(of: "<br\\s*/?>", with: "\n", options: [.regularExpression, .caseInsensitive])
        s = s.replacingOccurrences(of: "</(p|h[1-6]|li|div|tr)>", with: "\n", options: [.regularExpression, .caseInsensitive])
        s = s.replacingOccurrences(of: "<[^>]+>", with: "", options: .regularExpression)
        s = decodeEntities(s)
        s = s.replacingOccurrences(of: "[ \\t]+", with: " ", options: .regularExpression)
        s = s.replacingOccurrences(of: "\\n\\s*\\n\\s*\\n+", with: "\n\n", options: .regularExpression)
        s = s.trimmingCharacters(in: .whitespacesAndNewlines)
        return s.isEmpty ? nil : s
    }

    /// Junta los roles de cada persona y los pasa a español.
    struct CreditLine: Identifiable {
        let name: String
        let personID: Int
        let roleList: [String]
        var roles: String { roleList.joined(separator: ", ") }
        var id: String { name }
    }

    /// "writer, cover" → ["Guion", "Portada"].
    static func roleLabels(_ role: String?) -> [String] {
        let names: [String: String] = [
            "writer": "Guion", "artist": "Dibujo", "penciler": "Lápices", "penciller": "Lápices",
            "inker": "Tintas", "colorist": "Color", "letterer": "Rotulación", "cover": "Portada",
            "editor": "Edición", "other": "Otros",
        ]
        var result: [String] = []
        for part in (role ?? "").split(separator: ",") {
            let key = part.trimmingCharacters(in: .whitespaces).lowercased()
            guard !key.isEmpty else { continue }
            let label = names[key] ?? key.capitalized
            if !result.contains(label) { result.append(label) }
        }
        return result
    }

    static func groupCredits(_ credits: [CVCredit]) -> [CreditLine] {
        var order: [String] = []
        var ids: [String: Int] = [:]
        var roles: [String: [String]] = [:]
        for credit in credits {
            guard let name = credit.name else { continue }
            if roles[name] == nil { order.append(name); roles[name] = []; ids[name] = credit.id }
            for label in roleLabels(credit.role) where !(roles[name]?.contains(label) ?? false) {
                roles[name]?.append(label)
            }
        }
        return order.map { CreditLine(name: $0, personID: ids[$0] ?? 0, roleList: roles[$0] ?? []) }
    }
}
