import SwiftUI
import UIKit

// Pestaña Inicio: barra para buscar cómics, "Seguir leyendo" y "Descubrir" (Recién salidos, Para vos, géneros y editoriales).
struct HomeView: View {
    @Environment(ReadingStore.self) private var store
    /// Se usa para abrir el lector desde cualquier pantalla.
    let onRead: (Comic) -> Void
    /// Abre un cómic de tu Biblioteca (archivo).
    let onReadLocal: (LocalComic) -> Void

    @State private var discover = DiscoverModel()
    @State private var forYou = ForYouModel()
    @State private var genres = GenreModel()
    /// Un cómic de "Seguir leyendo" que se lee en Marvel Comics.
    @State private var marvelOpen: MarvelReading.Entry?
    /// Tocaste "Ya lo terminé" y los que siguen ya los leíste: saltearlos o volver a leerlos.
    @State private var skipAsk: SkipAsk?
    private struct SkipAsk {
        let entry: MarvelReading.Entry
        let upcoming: MarvelNext.Upcoming
    }
    /// Hoja de la versión nueva (AppUpdates.swift).
    @State private var updateOpen: AppUpdates.Release?
    @AppStorage(MarvelFeature.key) private var marvelOn = false
    @Environment(\.scenePhase) private var scenePhase
    @Environment(\.selectTab) private var selectTab
    private var appearance: AppearanceSettings { AppearanceSettings.shared }

    var body: some View {
        TabStack(tab: .home) {
            TabScrollView(tab: .home) {
                VStack(alignment: .leading, spacing: 0) {
                    header
                    if AppUpdates.shared.showBanner, let release = AppUpdates.shared.available {
                        UpdateBanner(release: release) { updateOpen = release }
                            .padding(.top, 10)
                            .transition(.opacity)
                    }
                    searchBar
                    // Las partes de Inicio en el orden elegido en Personalizar (las apagadas no se ven).
                    let sections = appearance.visibleHomeSections
                    let firstDiscover = sections.first { $0 != .continueReading }
                    ForEach(sections) { section in
                        VStack(alignment: .leading, spacing: 0) {
                            if section == firstDiscover { HomeSectionTitle("Descubrir") }
                            homeSection(section)
                        }
                        .modifier(AppearIn(index: sections.firstIndex(of: section) ?? 0))
                    }
                    Text("Datos y portadas: Comic Vine y Metron. Las portadas pertenecen a sus editoriales.")
                        .font(.caption2)
                        .foregroundStyle(Theme.ink2)
                        .padding(.top, 8)
                }
                .padding(.horizontal, 18)
                .padding(.bottom, 24)
            }
            .background { ModernScreenBackground() }
            // Deslizar hacia abajo: actualiza Recién salidos (y Para vos si cambiaron tus listas).
            .refreshable {
                await discover.retry()
                await forYou.loadIfNeeded()
            }
            .appDestinations()
            .navigationDestination(for: HomeRoute.self) { route in
                HomeGridScreen(route: route, discover: discover, forYou: forYou, genres: genres).tabBarSpace()
            }
            .navigationDestination(for: Comic.self) { comic in
                DetailView(comic: comic, onRead: onRead).tabBarSpace()
            }
            .navigationTitle("Inicio")
            .toolbar(.hidden, for: .navigationBar)
            .sheet(item: $updateOpen) { UpdateSheet(release: $0) }
            .alert(SkipText.title(skipAsk?.upcoming.skipped.count ?? 1),
                   isPresented: Binding(get: { skipAsk != nil }, set: { if !$0 { skipAsk = nil } }),
                   presenting: skipAsk) { ask in
                Button("Saltear") { queueNext(ask, again: false) }
                Button(SkipText.again(ask.upcoming.skipped.count)) { queueNext(ask, again: true) }
            } message: { ask in
                Text(SkipText.message(ask.upcoming))
            }
            .onAppear {
                BrowsingContext.current = nil
                if appearance.isVisible(.genres) { genres.start() }
            }
            // Recién salidos alimenta también De tus series, Series nuevas y Editoriales.
            .task { await discover.load() }
            // Al volver a la app después de un rato, se actualiza lo guardado.
            .onChange(of: scenePhase) { _, phase in
                guard phase == .active else { return }
                Task {
                    await discover.refreshIfStale()
                    await forYou.loadIfNeeded()
                }
            }
        }
    }

    // MARK: Partes de la pantalla

    private var header: some View {
        Text("Cómic Unlimited")
            .font(.system(.title, weight: .black).width(Theme.titleWidth))
            .foregroundStyle(Theme.ink)
            .lineLimit(1)
            .minimumScaleFactor(0.6)
            .misprint()
            .padding(.top, 10)
    }

    /// Barra para buscar cómics (abre el buscador de Comic Vine).
    /// Forma de cápsula con borde de tinta y una sombra magenta corrida, como un globo de historieta.
    private var searchBar: some View {
        NavigationLink(value: CVRoute.search) {
            HStack(spacing: 12) {
                Image(systemName: "magnifyingglass")
                    .font(.body.weight(.heavy))
                    .foregroundStyle(Theme.paper)
                    .frame(width: 36, height: 36)
                    .background(Theme.magenta, in: Circle())
                Text("Buscar cómics")
                    .font(.callout.weight(.heavy))
                    .foregroundStyle(Theme.ink)
                Spacer(minLength: 0)
            }
            .padding(.leading, 8)
            .padding(.trailing, 12)
            .padding(.vertical, 8)
            .background {
                // Moderno: cápsula de vidrio con borde de color y resplandor. Anterior: globo de historieta.
                if appearance.modern {
                    Capsule().fill(.ultraThinMaterial)
                } else {
                    Capsule().fill(Theme.card)
                }
            }
            .overlay {
                if appearance.modern {
                    Capsule().strokeBorder(LinearGradient(colors: [Theme.magenta, Theme.cyan],
                                                          startPoint: .leading, endPoint: .trailing), lineWidth: 1.5)
                } else {
                    Capsule().stroke(Theme.ink, lineWidth: 2)
                }
            }
            .background(Capsule().fill(Theme.magenta).offset(x: 4, y: 4).opacity(appearance.modern ? 0 : 1))
            .shadow(color: Theme.magenta.opacity(appearance.modern ? 0.3 : 0), radius: 14, y: 6)
            .contentShape(Capsule())
        }
        .buttonStyle(SearchBarPressStyle())
        .padding(.top, 20)
        .padding(.trailing, 4)
        .accessibilityLabel("Buscar cómics: series, números, autores o personajes")
    }

    /// Lo de Marvel Comics que después terminaste en tus archivos (el mismo número) ya no va en "Seguir leyendo".
    private func finishedHere(_ entry: MarvelReading.Entry) -> Bool {
        LocalLibrary.shared.items.contains { comic in
            comic.isFinished && (comic.lastOpened ?? 0) >= entry.lastOpened
                && (comic.cvIssueID == entry.id || comic.contents?.contains { $0.cvID == entry.id } == true)
        }
    }

    /// Una sola fila con lo último que leíste (cómics de la app y tus archivos), lo más reciente primero.
    @ViewBuilder
    private var continueReading: some View {
        // Tus archivos de la Biblioteca y lo que leés en Marvel Comics, lo más reciente primero.
        let all = (LocalLibrary.shared.recentlyRead.map { RecentItem.local($0) }
            + (marvelOn ? MarvelReading.shared.recent.filter { !finishedHere($0) }.map { RecentItem.marvel($0) } : [RecentItem]()))
            .sorted { $0.time > $1.time }
        let recent = RecentItem.oneCardPerContext(RecentItem.oneCardPerIssue(all))
        HomeSectionTitle("Seguir leyendo")
        if recent.isEmpty {
            VStack(alignment: .leading, spacing: 8) {
                Text("Todavía no empezaste ningún cómic. Importá uno en la Biblioteca y abrilo: va a aparecer acá.")
                    .font(.subheadline)
                    .foregroundStyle(Theme.ink2)
                Button { selectTab(.library) } label: {
                    Label("Ir a la Biblioteca", systemImage: "books.vertical")
                        .font(.subheadline.weight(.bold))
                        .foregroundStyle(Theme.magenta)
                        .padding(.vertical, 6)
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
            }
        } else {
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 12) {
                    ForEach(recent) { item in
                        switch item {
                        case .sample(let comic, _):
                            if store.isFinished(comic) {
                                NavigationLink(value: comic) {
                                    ContinueCard(comic: comic, page: store.savedPage(for: comic), finished: true)
                                }
                                .buttonStyle(.plain)
                            } else {
                                Button { onRead(comic) } label: {
                                    ContinueCard(comic: comic, page: store.savedPage(for: comic), finished: false)
                                }
                                .buttonStyle(.plain)
                            }
                        case .local(let comic):
                            Button { onReadLocal(comic) } label: {
                                LocalContinueCard(comic: comic)
                            }
                            .buttonStyle(CardPressStyle())
                            .contextMenu {
                                Button { onReadLocal(comic) } label: {
                                    Label(comic.isFinished ? "Volver a leer" : "Seguir leyendo", systemImage: "book")
                                }
                                if let issueID = comic.cvIssueID {
                                    NavigationLink(value: CVRoute.issue(id: issueID, title: comic.displayTitle)) {
                                        Label("Ver el cómic", systemImage: "info.circle")
                                    }
                                } else {
                                    NavigationLink(value: LibraryRoute.localComic(comic.id)) {
                                        Label("Ver el cómic", systemImage: "info.circle")
                                    }
                                }
                                Button(role: .destructive) {
                                    LocalLibrary.shared.hideFromContinue(comic.id)
                                    // Si también lo leías en Marvel Comics, sale esa tarjeta también.
                                    if let issueID = comic.cvIssueID { MarvelReading.shared.remove(issueID) }
                                } label: {
                                    Label("Quitar de Seguir leyendo", systemImage: "eye.slash")
                                }
                            }
                        case .marvel(let entry):
                            Button { marvelOpen = entry } label: {
                                MarvelContinueCard(entry: entry)
                            }
                            .buttonStyle(CardPressStyle())
                            .contextMenu {
                                Button { marvelOpen = entry } label: {
                                    Label("Seguir leyendo en Marvel Comics", systemImage: "book")
                                }
                                NavigationLink(value: CVRoute.issue(id: entry.id, title: entry.query.title)) {
                                    Label("Ver el cómic", systemImage: "info.circle")
                                }
                                Button {
                                    MarvelReading.shared.finished(entry)
                                    hideLocalCopies(of: entry.id)
                                    Task { await queueNext(after: entry) }
                                } label: {
                                    Label("Ya lo terminé", systemImage: "checkmark.circle")
                                }
                                Button(role: .destructive) {
                                    MarvelReading.shared.remove(entry.id)
                                    hideLocalCopies(of: entry.id)
                                } label: {
                                    Label("Quitar de Seguir leyendo", systemImage: "eye.slash")
                                }
                            }
                        }
                    }
                }
                .padding(.horizontal, 18)
                .padding(.vertical, 14)
            }
            .padding(.horizontal, -18)
            .padding(.vertical, -14)
            .fullScreenCover(item: $marvelOpen) { entry in
                MarvelWebScreen(cvID: entry.id, query: entry.query, context: entry.context)
            }
        }
    }

    /// Terminaste un cómic de Marvel desde Inicio: el que sigue queda esperando (si ya lo leíste, se pregunta).
    private func queueNext(after entry: MarvelReading.Entry) async {
        if let upcoming = await MarvelNext.upcoming(after: entry.id, query: entry.query, context: entry.context),
           !upcoming.skipped.isEmpty {
            skipAsk = SkipAsk(entry: entry, upcoming: upcoming)
        } else {
            await MarvelReading.shared.queueNext(after: entry.id, query: entry.query, context: entry.context)
        }
    }

    /// Elegiste saltear los que ya leíste o volver a leerlos.
    private func queueNext(_ ask: SkipAsk, again: Bool) {
        if again { RereadPlan.shared.add(ask.upcoming.skipped) }
        let entry = ask.entry
        Task { await MarvelReading.shared.queueNext(after: entry.id, query: entry.query, context: entry.context) }
    }

    /// El mismo cómic en tus archivos sale de "Seguir leyendo" (si no, aparecería en lugar del de Marvel).
    private func hideLocalCopies(of issueID: Int) {
        for comic in LocalLibrary.shared.recentlyRead where comic.cvIssueID == issueID {
            LocalLibrary.shared.hideFromContinue(comic.id)
        }
    }

    /// Una parte de Inicio.
    @ViewBuilder
    private func homeSection(_ section: AppearanceSettings.HomeSection) -> some View {
        switch section {
        case .continueReading:
            continueReading
        case .recent:
            HomeRowHeader(title: "Recién salidos", route: discover.all.isEmpty ? nil : .issues("recientes"))
            RecentReleasesRow(model: discover)
                .padding(.bottom, 22)
        case .forYou:
            HomeRowHeader(title: "Para vos", route: forYouHasItems ? .forYou : nil)
            ForYouRow(model: forYou)
                .padding(.bottom, 22)
        case .mySeries:
            if let category = discover.topCategories.first(where: { $0.id == "mias" }) {
                CategoryRow(category: category)
            }
        case .newSeries:
            if let category = discover.topCategories.first(where: { $0.id == "nuevas" }) {
                CategoryRow(category: category)
            }
        case .genres:
            GenreRows(model: genres)
        case .publishers:
            ForEach(discover.publisherCategories) { CategoryRow(category: $0) }
        }
    }
}

extension HomeView {
    fileprivate var forYouHasItems: Bool {
        if case .loaded(let items) = forYou.state { return !items.isEmpty }
        return false
    }
}

/// Algo que empezaste a leer: un cómic de la app o un archivo tuyo.
private enum RecentItem: Identifiable {
    case sample(Comic, Double)
    case local(LocalComic)
    case marvel(MarvelReading.Entry)

    var id: String {
        switch self {
        case .sample(let c, _): return "app-\(c.id)"
        case .local(let c): return "file-\(c.id)"
        case .marvel(let e): return "marvel-\(e.id)"
        }
    }

    var time: Double {
        switch self {
        case .sample(_, let t): return t
        case .local(let c): return c.lastOpened ?? 0
        case .marvel(let e): return e.lastOpened
        }
    }

    /// Código de Comic Vine del número (para no mostrar dos tarjetas del mismo cómic).
    var issueID: Int? {
        switch self {
        case .sample: return nil
        case .local(let c): return c.cvIssueID
        case .marvel(let e): return e.id
        }
    }

    /// De qué ruta, lista, arco o serie lo abriste.
    var context: ReadContext? {
        switch self {
        case .sample: return nil
        case .local(let c): return c.lastContext
        case .marvel(let e): return e.context
        }
    }

    /// Números de Comic Vine que trae (uno, o los de un TPB).
    var issueIDs: Set<Int> {
        switch self {
        case .sample: return []
        case .local(let c): return Set([c.cvIssueID].compactMap { $0 } + (c.contents ?? []).map(\.cvID))
        case .marvel(let e): return [e.id]
        }
    }

    /// Una sola tarjeta por ruta, lista o arco: la del cómic que abriste último
    /// (si volvés a uno más viejo de la ruta, la tarjeta vuelve con vos). `items`: lo más reciente primero.
    @MainActor
    static func oneCardPerContext(_ items: [RecentItem]) -> [RecentItem] {
        var groups: [ReadContext: [Int]] = [:]
        for (index, item) in items.enumerated() {
            guard let context = item.context, context.kind != .series else { continue }
            groups[ReadContext(kind: context.kind, id: context.id, name: ""), default: []].append(index)
        }
        // La que abriste último (la primera: van de la más reciente a la más vieja).
        let hidden = Set(groups.values.flatMap { $0.dropFirst() })
        return items.enumerated().filter { !hidden.contains($0.offset) }.map(\.element)
    }

    /// Si un cómic está dos veces (tu archivo y Marvel Comics), queda solo la tarjeta del que abriste último.
    /// `items` tiene que venir ordenado, lo más reciente primero.
    static func oneCardPerIssue(_ items: [RecentItem]) -> [RecentItem] {
        var seen = Set<Int>()
        return items.filter { item in
            guard let issue = item.issueID else { return true }
            return seen.insert(issue).inserted
        }
    }
}

/// Tarjeta de "Seguir leyendo" para un archivo de tu Biblioteca.
private struct LocalContinueCard: View {
    let comic: LocalComic
    @State private var cover: UIImage?

    var body: some View {
        let progress = comic.isFinished ? 1 : Double((comic.lastPage ?? 0) + 1) / Double(max(comic.pageCount, 1))
        let modern = AppearanceSettings.shared.modern
        HStack(spacing: 12) {
            ZStack {
                Theme.chip
                if let cover { Image(uiImage: cover).resizable().scaledToFill() }
            }
            .frame(width: 62, height: 93)
            .clipShape(RoundedRectangle(cornerRadius: modern ? 8 : 4, style: .continuous))
            .overlay(RoundedRectangle(cornerRadius: modern ? 8 : 4, style: .continuous).stroke(Theme.line, lineWidth: modern ? 0 : 1))
            .shadow(color: .black.opacity(modern ? 0.35 : 0), radius: 8, y: 4)
            VStack(alignment: .leading, spacing: 3) {
                Text(comic.displayTitle)
                    .font(.subheadline.weight(.bold))
                    .foregroundStyle(modern ? Color.white : Theme.ink)
                    .lineLimit(2)
                // De qué arco, serie, lista o ruta venías (si venías de alguno).
                if let context = comic.lastContext {
                    ContinueContextLabel(context: context, modern: modern)
                }
                Text(pagesLeft)
                    .font(.footnote)
                    .foregroundStyle(modern ? Color.white.opacity(0.8) : Theme.ink2)
                ProgressBar(value: progress).padding(.top, 5)
            }
            Spacer(minLength: 0)
        }
        .padding(modern ? 12 : 10)
        .frame(width: 290)
        .background {
            // Moderno: la misma tapa, grande y difuminada, de fondo (es tuya, así que va a color).
            if modern {
                // El tamaño lo marca el color de fondo (igual a la tarjeta); la tapa va encima y se recorta.
                // (Si la tapa marcara el tamaño, se saldría de la tarjeta.)
                Color.black
                    .overlay {
                        if let cover {
                            Image(uiImage: cover).resizable().scaledToFill().blur(radius: 24).opacity(0.85)
                        }
                    }
                    .overlay {
                        LinearGradient(colors: [.black.opacity(0.15), .black.opacity(0.55)], startPoint: .top, endPoint: .bottom)
                    }
                    .overlay { RouteWash(context: comic.lastContext, modern: true) }
                    .clipShape(RoundedRectangle(cornerRadius: 20, style: .continuous))
            } else {
                RoundedRectangle(cornerRadius: 14).fill(Theme.card)
                    .overlay { RouteWash(context: comic.lastContext, modern: false).clipShape(RoundedRectangle(cornerRadius: 14)) }
            }
        }
        .overlay {
            if modern {
                RoundedRectangle(cornerRadius: 20, style: .continuous).strokeBorder(.white.opacity(0.2), lineWidth: 1)
            } else {
                RoundedRectangle(cornerRadius: 14).stroke(Theme.line)
            }
        }
        .routeTint(comic.lastContext, modern: modern)
        .shadow(color: .black.opacity(modern ? 0.25 : 0), radius: 12, y: 6)
        .task(id: comic.id) {
            cover = UIImage(contentsOfFile: LocalLibrary.shared.coverURL(comic).path)
        }
    }

    private var pagesLeft: String { comic.progressText }
}

/// Tarjeta de "Seguir leyendo" para un cómic que leés en Marvel Comics (tapa de Comic Vine).
private struct MarvelContinueCard: View {
    let entry: MarvelReading.Entry

    var body: some View {
        let modern = AppearanceSettings.shared.modern
        HStack(spacing: 12) {
            RemoteCover(url: entry.query.cover)
                .frame(width: 62, height: 93)
                .clipShape(RoundedRectangle(cornerRadius: modern ? 8 : 4, style: .continuous))
                .shadow(color: .black.opacity(modern ? 0.35 : 0), radius: 8, y: 4)
            VStack(alignment: .leading, spacing: 3) {
                Text(entry.query.title)
                    .font(.subheadline.weight(.bold))
                    .foregroundStyle(modern ? Color.white : Theme.ink)
                    .lineLimit(2)
                // De qué arco, serie, lista o ruta venías (como en tus archivos).
                if let context = entry.context {
                    ContinueContextLabel(context: context, modern: modern)
                }
                if let progress = entry.after != nil ? "Sigue este" : entry.progressText {
                    Text(progress)
                        .font(.footnote.weight(.semibold))
                        .foregroundStyle(modern ? Color.white : Theme.ink)
                        .lineLimit(1)
                }
                Label("En Marvel Comics", systemImage: "book.pages")
                    .font(.footnote)
                    .foregroundStyle(modern ? Color.white.opacity(0.8) : Theme.ink2)
                    .lineLimit(1)
            }
            Spacer(minLength: 0)
        }
        .padding(modern ? 12 : 10)
        .frame(width: 290)
        .background {
            if modern {
                Color.black
                    .overlay {
                        RemoteCover(url: entry.query.cover)
                            .frame(width: 320)
                            .blur(radius: 24)
                            .opacity(0.85)
                    }
                    .overlay {
                        LinearGradient(colors: [.black.opacity(0.15), .black.opacity(0.55)], startPoint: .top, endPoint: .bottom)
                    }
                    .overlay { RouteWash(context: entry.context, modern: true) }
                    .clipShape(RoundedRectangle(cornerRadius: 20, style: .continuous))
            } else {
                RoundedRectangle(cornerRadius: 14).fill(Theme.card)
                    .overlay { RouteWash(context: entry.context, modern: false).clipShape(RoundedRectangle(cornerRadius: 14)) }
            }
        }
        .overlay {
            if modern {
                RoundedRectangle(cornerRadius: 20, style: .continuous).strokeBorder(.white.opacity(0.2), lineWidth: 1)
            } else {
                RoundedRectangle(cornerRadius: 14).stroke(Theme.line)
            }
        }
        .routeTint(entry.context, modern: modern)
        .shadow(color: .black.opacity(modern ? 0.25 : 0), radius: 12, y: 6)
        .accessibilityElement(children: .combine)
    }
}

// MARK: - Seguir leyendo de una ruta

extension ReadContext {
    /// La ruta de la guía, si lo abriste desde una ruta (para teñir su tarjeta con su color).
    @MainActor
    var routeInfo: RouteInfo? {
        guard kind == .route, RouteInfo.all.indices.contains(id) else { return nil }
        return RouteInfo.all[id]
    }
}

/// "Ruta: Avengers" con el ícono y el color de la ruta; los demás contextos, como siempre.
private struct ContinueContextLabel: View {
    let context: ReadContext
    let modern: Bool

    var body: some View {
        if let route = context.routeInfo {
            Label(context.label, systemImage: route.icon)
                .font(.caption2.weight(.bold))
                .foregroundStyle(route.color)
                .brightness(modern ? 0.18 : 0)
                .lineLimit(1)
        } else {
            Text(context.label)
                .font(.caption2.weight(.semibold))
                .foregroundStyle(Theme.magenta)
                .lineLimit(1)
        }
    }
}

/// Fondo levemente teñido con el color de la ruta (va dentro del fondo de la tarjeta, detrás de la tapa y el texto).
private struct RouteWash: View {
    let context: ReadContext?
    let modern: Bool

    var body: some View {
        if let route = context?.routeInfo {
            LinearGradient(colors: [route.color.opacity(modern ? 0.42 : 0.16), route.color.opacity(modern ? 0.08 : 0.03)],
                           startPoint: .topLeading, endPoint: .bottomTrailing)
        }
    }
}

/// Las tarjetas de una ruta llevan borde y un resplandor suave con su color.
private struct RouteTint: ViewModifier {
    let route: RouteInfo?
    let modern: Bool

    func body(content: Content) -> some View {
        if let route {
            let radius: CGFloat = modern ? 20 : 14
            let shape = RoundedRectangle(cornerRadius: radius, style: .continuous)
            content
                .overlay {
                    shape.strokeBorder(route.color.opacity(modern ? 0.75 : 0.55), lineWidth: 1.5)
                }
                .shadow(color: route.color.opacity(modern ? 0.45 : 0.2), radius: 14, y: 4)
        } else {
            content
        }
    }
}

private extension View {
    @MainActor
    func routeTint(_ context: ReadContext?, modern: Bool) -> some View {
        modifier(RouteTint(route: context?.routeInfo, modern: modern))
    }
}

// MARK: - Piezas reutilizables

/// Al apretar la barra de búsqueda, se achica un poquito (como un botón de verdad).
private struct SearchBarPressStyle: ButtonStyle {
    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .scaleEffect(configuration.isPressed ? 0.97 : 1)
            .animation(.easeOut(duration: 0.12), value: configuration.isPressed)
    }
}

struct SectionTitle: View {
    let text: String
    init(_ text: String) { self.text = text }

    var body: some View {
        Text(text)
            .font(.title3.weight(.heavy))
            .foregroundStyle(Theme.ink)
            .padding(.top, 28)
            .padding(.bottom, 12)
    }
}

struct SourceBadge: View {
    let source: Comic.Source

    var body: some View {
        Text(source.label)
            .font(.system(size: 10, weight: .bold))
            .padding(.horizontal, 6)
            .padding(.vertical, 2)
            .foregroundStyle(.white)
            .background(source == .editorial ? Color(hex: 0x00A3D9) : Color(hex: 0xD1006C),
                        in: RoundedRectangle(cornerRadius: 4))
    }
}

struct CatalogCard: View {
    let comic: Comic

    var body: some View {
        VStack(alignment: .leading, spacing: 2) {
            CoverArt(comic: comic)
                .overlay(alignment: .topLeading) {
                    SourceBadge(source: comic.source).padding(6)
                }
            Text(comic.title)
                .font(.system(size: 14, weight: .bold))
                .foregroundStyle(Theme.ink)
                .lineLimit(2)
                .multilineTextAlignment(.leading)
                .padding(.top, 6)
            Text(comic.author)
                .font(.caption)
                .foregroundStyle(Theme.ink2)
                .lineLimit(2)
            (Text("★ ").foregroundStyle(Theme.star) + Text(String(format: "%.1f", comic.rating)))
                .font(.caption.weight(.bold))
                .foregroundStyle(Theme.ink)
        }
    }
}

struct ContinueCard: View {
    let comic: Comic
    let page: Int
    var finished = false

    var body: some View {
        let progress = finished ? 1 : Double(page + 1) / Double(comic.pageCount)
        HStack(spacing: 12) {
            CoverArt(comic: comic).frame(width: 62)
            VStack(alignment: .leading, spacing: 3) {
                Text(comic.title)
                    .font(.system(size: 15, weight: .bold))
                    .foregroundStyle(Theme.ink)
                    .lineLimit(2)
                Text(finished ? "Terminado" : "Página \(page + 1) de \(comic.pageCount)")
                    .font(.footnote)
                    .foregroundStyle(Theme.ink2)
                ProgressBar(value: progress).padding(.top, 5)
            }
            Spacer(minLength: 0)
        }
        .padding(10)
        .frame(width: 290)
        .background(Theme.card, in: RoundedRectangle(cornerRadius: 14))
        .overlay(RoundedRectangle(cornerRadius: 14).stroke(Theme.line))
    }
}

struct ProgressBar: View {
    let value: Double

    var body: some View {
        GeometryReader { geo in
            ZStack(alignment: .leading) {
                Capsule().fill(Theme.chip)
                Capsule().fill(Theme.magenta).frame(width: geo.size.width * min(max(value, 0), 1))
            }
        }
        .frame(height: 5)
    }
}
