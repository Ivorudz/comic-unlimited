import SwiftUI
import UIKit

// Comentarios y puntaje.
// - Al terminar un cómic: "¿Qué te pareció?" (estrellas, manitos y comentario).
// - En cada ficha: "Tu comentario". En Perfil y en Comunidad: "Mis comentarios".
// - Metron: al terminar un cómic se marca como leído en tu colección de Metron (con tus estrellas)
//   y en cada ficha se ve el promedio de la comunidad de Metron.
// Con la comunidad (CommunityService.swift), tus comentarios y puntajes los ven tus amigos.

// MARK: - Tu comentario (en la ficha)

struct ReviewSection: View {
    let template: RealLibrary.Entry
    @State private var editing = false
    private var library: RealLibrary { RealLibrary.shared }

    var body: some View {
        let entry = library.entry(template.key)
        VStack(alignment: .leading, spacing: 8) {
            SectionTitle("Tu comentario")
            if entry?.review != nil || entry?.pages != nil {
                VStack(alignment: .leading, spacing: 6) {
                    if let review = entry?.review {
                        Text(review)
                            .font(.subheadline)
                            .foregroundStyle(Theme.ink)
                            .textSelection(.enabled)
                    }
                    if let pages = entry?.pages {
                        PageRefsList(pages: pages, cvID: template.isIssue ? template.id : nil, mine: true)
                    }
                    if let date = entry?.reviewDate {
                        Text(Date(timeIntervalSince1970: date).formatted(date: .long, time: .omitted))
                            .font(.caption)
                            .foregroundStyle(Theme.ink2)
                    }
                    Button("Editar") { editing = true }
                        .font(.subheadline.weight(.bold))
                        .foregroundStyle(Theme.magenta)
                }
                .padding(12)
                .frame(maxWidth: .infinity, alignment: .leading)
                .modernCard(cornerRadius: 12)
            } else {
                Button {
                    editing = true
                } label: {
                    Label("Escribir un comentario", systemImage: "square.and.pencil")
                        .font(.subheadline.weight(.bold))
                        .foregroundStyle(Theme.magenta)
                }
                .buttonStyle(.plain)
            }
        }
        .sheet(isPresented: $editing) {
            ReviewEditor(template: template)
        }
        RecommendButton(template: template)
            .padding(.top, 6)
        FriendReviewsSection(comicKey: template.key)
    }
}

struct ReviewEditor: View {
    let template: RealLibrary.Entry
    @Environment(\.dismiss) private var dismiss
    @State private var text = ""
    @State private var spoiler = false
    @State private var pages: [PageRef] = []
    @State private var shareImages = true
    @State private var saving = false
    private var library: RealLibrary { RealLibrary.shared }
    /// Tu archivo de este número (para elegir sus páginas marcadas).
    private var localComic: LocalComic? { template.isIssue ? PageThumbs.ownCopy(cvID: template.id) : nil }
    /// Páginas que guardaste en el lector de Marvel Comics de este número.
    private var hasMarvelMarks: Bool { template.isIssue && !MarvelBookmarks.shared.list(template.id).isEmpty }
    private var canSave: Bool { !text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty || !pages.isEmpty }

    var body: some View {
        NavigationStack {
            ScrollView {
            VStack(alignment: .leading, spacing: 10) {
                Text(template.title)
                    .font(.headline)
                    .foregroundStyle(Theme.ink)
                TextEditor(text: $text)
                    .padding(8)
                    .scrollContentBackground(.hidden)
                    .background(Theme.chip, in: RoundedRectangle(cornerRadius: 12))
                    .frame(minHeight: 160)
                if let localComic {
                    MarkedPagesPicker(comic: localComic, selected: $pages)
                        .padding(.vertical, 4)
                }
                if hasMarvelMarks {
                    MarvelMarksPicker(cvID: template.id, selected: $pages)
                        .padding(.vertical, 4)
                }
                if localComic != nil || hasMarvelMarks {
                    if !pages.isEmpty {
                        Toggle(isOn: $shareImages) {
                            Label("Mandar la imagen de las páginas", systemImage: "photo")
                                .font(.subheadline.weight(.semibold))
                        }
                        .tint(Theme.magenta)
                        Text("Va achicada y la ven solo tus amigos de la comunidad. Sin imagen, ven el número de página y tu nota.")
                            .font(.caption)
                            .foregroundStyle(Theme.ink2)
                    }
                }
                Toggle(isOn: $spoiler) {
                    Label("Tiene spoilers", systemImage: "eye.slash")
                        .font(.subheadline.weight(.semibold))
                }
                .tint(Theme.magenta)
                Text("Si cuenta algo importante de la historia: tus amigos lo ven tapado hasta que lo tocan.")
                    .font(.caption)
                    .foregroundStyle(Theme.ink2)
                Text(Community.shared.isLoggedIn
                     ? "Tu opinión sobre este cómic. La ven tus amigos de la comunidad."
                     : "Tu opinión sobre este cómic. Queda guardada en tu iPhone (si entrás a la Comunidad, también la ven tus amigos).")
                    .font(.caption)
                    .foregroundStyle(Theme.ink2)
                if library.entry(template.key)?.review != nil || library.entry(template.key)?.pages != nil {
                    Button("Borrar comentario", role: .destructive) {
                        library.saveComment(nil, spoiler: false, pages: [], for: template)
                        dismiss()
                    }
                    .font(.subheadline.weight(.semibold))
                    .padding(.top, 6)
                }
            }
            .padding(18)
            }
            .background(Theme.paper)
            .navigationTitle("Tu comentario")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Cancelar") { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    if saving {
                        ProgressView()
                    } else {
                        Button("Guardar") { save() }
                            .disabled(!canSave)
                    }
                }
            }
            .onAppear {
                text = library.entry(template.key)?.review ?? ""
                spoiler = library.entry(template.key)?.spoiler ?? false
                pages = library.entry(template.key)?.pages ?? []
                shareImages = pages.isEmpty || pages.contains { $0.image != nil }
            }
        }
    }

    /// Con "Mandar la imagen", arma las que falten (de tu archivo); sin, las saca.
    private func save() {
        saving = true
        Task {
            var result = pages
            for index in result.indices {
                if shareImages {
                    guard result[index].image == nil else { continue }
                    let ref = result[index]
                    if ref.isMarvel {
                        if let capture = MarvelBookmarks.shared.image(cvID: template.id, n: ref.page - MarvelBookmarks.pageBase) {
                            result[index].image = SharedPages.prepare(capture, page: ref.page, key: template.key)
                        }
                    } else if let localComic {
                        result[index].image = await SharedPages.prepare(localComic, page: ref.page, key: template.key)
                    }
                } else {
                    result[index].image = nil
                }
            }
            library.saveComment(text, spoiler: spoiler, pages: result, for: template)
            dismiss()
        }
    }
}

// MARK: - Al terminar un cómic

/// "¿Qué te pareció?": estrellas, manitos y comentario, al final del lector.
struct RateCard: View {
    /// El cómic en tu lista de cómics reales (sin ficha de Comic Vine no se puede puntuar).
    let template: RealLibrary.Entry?
    @State private var editing = false

    init(comic: LocalComic) { template = RealLibrary.makeEntry(comic) }
    /// Un cómic leído fuera de tus archivos (por ejemplo, en Marvel Comics).
    init(template: RealLibrary.Entry) { self.template = template }

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            Text("¿Qué te pareció?")
                .font(.headline)
                .foregroundStyle(Theme.ink)
            if let template {
                RealLibraryControls(template: template, showsStatus: false)
                Button {
                    editing = true
                } label: {
                    Label(RealLibrary.shared.entry(template.key)?.review == nil ? "Escribir un comentario" : "Editar tu comentario",
                          systemImage: "square.and.pencil")
                        .font(.subheadline.weight(.bold))
                        .foregroundStyle(Theme.magenta)
                }
                .buttonStyle(.plain)
                .sheet(isPresented: $editing) { ReviewEditor(template: template) }
            } else {
                Text("Para puntuarlo y comentarlo, elegile su ficha de Comic Vine (en la Biblioteca: mantené apretado el cómic → Elegir ficha).")
                    .font(.subheadline)
                    .foregroundStyle(Theme.ink2)
            }
        }
        .padding(14)
        .frame(maxWidth: 420, alignment: .leading)
        .modifier(RateCardBackground())
    }
}

/// Fondo de "¿Qué te pareció?": vidrio con el estilo moderno, tarjeta de siempre si no.
private struct RateCardBackground: ViewModifier {
    func body(content: Content) -> some View {
        if AppearanceSettings.shared.modern {
            content
                .background(.ultraThinMaterial, in: RoundedRectangle(cornerRadius: 22, style: .continuous))
                .overlay(RoundedRectangle(cornerRadius: 22, style: .continuous)
                    .strokeBorder(.white.opacity(0.18), lineWidth: 1))
                .shadow(color: .black.opacity(0.3), radius: 14, y: 6)
        } else {
            content.background(Theme.card, in: RoundedRectangle(cornerRadius: 16))
        }
    }
}

// MARK: - Mis comentarios (Perfil y Comunidad)

struct ReviewRow: View {
    let entry: RealLibrary.Entry

    var body: some View {
        HStack(alignment: .top, spacing: 12) {
            RemoteCover(url: entry.coverURL.flatMap { URL(string: $0) }).frame(width: 48)
            VStack(alignment: .leading, spacing: 4) {
                Text(entry.title)
                    .font(.system(size: 15, weight: .bold))
                    .foregroundStyle(Theme.ink)
                HStack(spacing: 6) {
                    if let rating = entry.rating {
                        (Text(String(repeating: "★", count: rating)).foregroundStyle(Theme.star)
                            + Text(String(repeating: "★", count: 5 - rating)).foregroundStyle(Theme.line))
                    }
                    if let thumbs = entry.thumbs {
                        Text(thumbs < 0 ? "👎" : thumbs == 1 ? "👍" : "👍👍")
                    }
                    if let date = entry.reviewDate {
                        Text(Date(timeIntervalSince1970: date).formatted(date: .abbreviated, time: .omitted))
                            .foregroundStyle(Theme.ink2)
                    }
                }
                .font(.caption)
                if let review = entry.review {
                    if entry.spoiler == true {
                        Label("Tiene spoilers", systemImage: "eye.slash")
                            .font(.caption.weight(.bold))
                            .foregroundStyle(Theme.magenta)
                    }
                    Text(review)
                        .font(.subheadline)
                        .foregroundStyle(Theme.ink)
                        .lineLimit(4)
                        .multilineTextAlignment(.leading)
                }
                if let pages = entry.pages {
                    Label(pages.count == 1 ? "1 página marcada" : "\(pages.count) páginas marcadas", systemImage: "bookmark.fill")
                        .font(.caption.weight(.semibold))
                        .foregroundStyle(Theme.magenta)
                }
            }
            Spacer(minLength: 0)
        }
        .padding(.vertical, 10)
        .overlay(alignment: .bottom) { Rectangle().fill(Theme.line).frame(height: 1) }
        .contentShape(Rectangle())
    }
}

/// Lleva a la ficha del cómic o la serie de un comentario.
struct EntryLink<Label: View>: View {
    let entry: RealLibrary.Entry
    @ViewBuilder let label: () -> Label

    var body: some View {
        Group {
            if entry.id < 0 {
                NavigationLink(value: LibraryRoute.metronIssue(-entry.id)) { label() }
            } else if entry.isArc {
                NavigationLink(value: CVRoute.arc(id: entry.id, name: entry.title)) { label() }
            } else if entry.isSeries {
                NavigationLink(value: CVRoute.series(id: entry.id, name: entry.title)) { label() }
            } else {
                NavigationLink(value: CVRoute.issue(id: entry.id, title: entry.title)) { label() }
            }
        }
        .buttonStyle(.plain)
    }
}

// MARK: - Comunidad (pestaña)

struct CommunityView: View {
    private var library: RealLibrary { RealLibrary.shared }
    private var community: Community { Community.shared }
    @State private var feed: [RemoteReview] = []
    @State private var feedError: String?
    @State private var loadingFeed = false
    /// Para qué comunidad y cuenta se cargó lo que se ve, y cuándo (al volver a la pestaña no se borra).
    @State private var loadedFor: String?
    @State private var loadedAt = Date.distantPast

    var body: some View {
        TabStack(tab: .community) {
            TabScrollView(tab: .community) {
                VStack(alignment: .leading, spacing: 0) {
                    Text("Comunidad")
                        .font(.system(.largeTitle, weight: .black).width(Theme.titleWidth))
                        .foregroundStyle(Theme.ink)
                        .padding(.top, 8)

                    // Próximos: qué cómics salen (antes era una pestaña).
                    NavigationLink(value: CommunityRoute.upcoming) {
                        HStack(spacing: 14) {
                            Image(systemName: "calendar")
                                .font(.system(size: 24, weight: .semibold))
                                .foregroundStyle(Theme.onAccent)
                                .frame(width: 48, height: 48)
                                .background(Theme.magenta, in: RoundedRectangle(cornerRadius: 12))
                                .shadow(color: Theme.magenta.opacity(AppearanceSettings.shared.modern ? 0.5 : 0), radius: 10, y: 4)
                            VStack(alignment: .leading, spacing: 3) {
                                Text("Próximos")
                                    .font(.headline.weight(.heavy))
                                    .foregroundStyle(Theme.ink)
                                Text("Qué cómics salen esta semana y las que vienen")
                                    .font(.subheadline)
                                    .foregroundStyle(Theme.ink2)
                                    .multilineTextAlignment(.leading)
                            }
                            Spacer(minLength: 0)
                            Image(systemName: "chevron.right")
                                .font(.body.weight(.bold))
                                .foregroundStyle(Theme.ink2)
                        }
                        .padding(14)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .modernCard(cornerRadius: 16)
                    }
                    .buttonStyle(CardPressStyle())
                    .padding(.top, 14)

                    // Con el servidor común no hay nada para elegir, salvo que también uses uno propio.
                    if community.isConfigured && !community.addingSpace && (!CommonServer.isSet || community.spaces.count > 1) {
                        CommunitySwitcher()
                    }

                    if !community.isConfigured || community.addingSpace {
                        CommunitySetupCard()
                    } else if !community.isLoggedIn {
                        CommunityLoginCard()
                    } else if community.needsUsername {
                        UsernameCard()
                    } else {
                        accountHeader
                        // El servidor común lo actualiza quien administra la app (el texto está en Tu cuenta → Avanzado).
                        if community.needsDatabaseUpdate && !(CommonServer.isSet && community.isHome) { DatabaseUpdateBanner() }
                        if Groups.shared.available { GroupsSection() }
                        SocialTopSections()
                        SectionTitle(Groups.shared.available ? "De tus amigos" : "Comentarios")
                        if loadingFeed && feed.isEmpty {
                            ProgressView().frame(maxWidth: .infinity).padding(.vertical, 12)
                        } else if let feedError {
                            Text(feedError).font(.subheadline).foregroundStyle(Theme.ink2)
                        } else if feed.isEmpty {
                            Text(community.friends.isEmpty
                                 ? "Todavía no tenés amigos acá. Tocá \"Amigos\" para agregar a alguien por su nombre de usuario (y que esa persona te agregue a vos)."
                                 : "Todavía no hay comentarios. Al terminar un cómic, en el lector aparece \"¿Qué te pareció?\".")
                                .font(.subheadline)
                                .foregroundStyle(Theme.ink2)
                        }
                        ForEach(FeedGrouping.reviews(feed)) { block in
                            if block.items.count == 1 {
                                FeedItem(review: block.items[0])
                            } else {
                                ReviewGroupCard(items: block.items) { FeedItem(review: $0, nested: true) }
                            }
                        }
                        if community.social { SocialBottomSections() }
                    }
                    // Tus comentarios van mezclados con los de tus amigos (arriba) y, todos juntos, en Perfil.
                }
                .padding(.horizontal, 18)
                .padding(.bottom, 30)
                .modifier(AppearIn(index: 0))
            }
            .background { ModernScreenBackground() }
            .refreshable {
                await loadFeed()
                loadedAt = Date()
            }
            .appDestinations()
            .toolbar(.hidden, for: .navigationBar)
            .onAppear {
                BrowsingContext.current = nil
                SocialStore.shared.markRepliesSeen()
            }
            .task(id: "\(community.activeID)|\(community.me?.id ?? "")") {
                // Al volver a la pestaña (o atrás desde un comentario) se sigue viendo lo de antes:
                // solo se borra si cambiaste de comunidad o de cuenta, y se actualiza por detrás
                // si pasaron más de 3 minutos.
                let key = "\(community.activeID)|\(community.me?.id ?? "")"
                let sameSpace = loadedFor?.hasPrefix("\(community.activeID)|") == true
                let wasSignedOut = loadedFor?.hasSuffix("|") == true
                if loadedFor != key && !(sameSpace && wasSignedOut) {
                    // Lo último que se vio (guardado en el iPhone) aparece enseguida; lo nuevo llega por detrás.
                    feed = community.cachedFeed
                    feedError = nil
                    loadedFor = key
                    loadedAt = .distantPast
                } else if Date().timeIntervalSince(loadedAt) < 180 {
                    return
                }
                await community.loadMe()
                await library.fillMissingCovers()
                await loadFeed()
                guard !Task.isCancelled else { return }
                loadedFor = "\(community.activeID)|\(community.me?.id ?? "")"
                loadedAt = Date()
            }
        }
    }

    private var accountHeader: some View {
        HStack(spacing: 10) {
            NavigationLink(value: CommunityRoute.editProfile) {
                HStack(spacing: 8) {
                    AvatarView(profile: community.me, size: 34)
                    Text("@\(community.me?.username ?? "")")
                        .font(.headline)
                        .foregroundStyle(Theme.magenta)
                }
            }
            .buttonStyle(.plain)
            Spacer()
            NavigationLink(value: CommunityRoute.friends) {
                Label("Amigos\(community.requests.isEmpty ? "" : " (\(community.requests.count))")", systemImage: "person.2.fill")
                    .font(.subheadline.weight(.bold))
                    .padding(.horizontal, 12).padding(.vertical, 8)
                    .foregroundStyle(Theme.ink)
                    .background(Theme.chip, in: Capsule())
            }
            .buttonStyle(.plain)
            NavigationLink(value: CommunityRoute.settings) {
                Image(systemName: "gearshape")
                    .font(.subheadline.weight(.bold))
                    .padding(9)
                    .foregroundStyle(Theme.ink)
                    .background(Theme.chip, in: Circle())
            }
            .buttonStyle(.plain)
        }
        .padding(.top, 10)
    }

    private func loadFeed() async {
        guard community.isLoggedIn, !community.needsUsername else { return }
        loadingFeed = true
        feedError = nil
        await community.loadFriends()
        do {
            feed = try await community.feed()
        } catch {
            // Si ya había comentarios en pantalla, se dejan (no se cambian por un error).
            if feed.isEmpty {
                feedError = (error as? LocalizedError)?.errorDescription ?? error.localizedDescription
            }
        }
        loadingFeed = false
        let space = community.activeID
        await SocialStore.shared.loadHome(feed: feed)
        // Se guarda para la próxima vez (si mientras tanto no cambiaste de comunidad).
        if space == community.activeID && feedError == nil && !Task.isCancelled { community.saveCache(feed: feed) }
    }
}

enum CommunityRoute: Hashable {
    case friends, settings, editProfile
    /// Perfil de un amigo (por su id en la comunidad).
    case profile(String)
    /// "¿No sabés por dónde empezar a leer?", cada ruta y la ficha de una serie de la guía (StartGuide.swift).
    case startGuide
    /// Próximos (lanzamientos por semana), dentro de Comunidad.
    case upcoming
    case guideRoute(String)
    case guideSeries(String, Int, String)
    /// Una parada de una ruta: ruta, posición del primer número y camino.
    case guideBlock(String, Int, String)
    /// Un club de lectura (por su código en la comunidad).
    case club(String)
    /// Una comunidad (por su código interno), sus miembros y ajustes, crear una y entrar a una (CommunityGroups.swift).
    case group(String), groupSettings(String), newGroup, joinGroup
}

// MARK: - Tus comunidades

/// Arriba de Comunidad: el nombre de la comunidad que estás viendo, para cambiar a otra o sumar una.
private struct CommunitySwitcher: View {
    private var community: Community { Community.shared }

    var body: some View {
        Menu {
            ForEach(community.spaces) { space in
                Button {
                    community.switchTo(space.id)
                } label: {
                    if space.id == community.activeID {
                        Label(space.name, systemImage: "checkmark")
                    } else {
                        Text(space.name)
                    }
                }
            }
            Divider()
            Button {
                community.addingSpace = true
            } label: {
                Label("Usar otro servidor", systemImage: "plus")
            }
        } label: {
            HStack(spacing: 6) {
                Image(systemName: "person.3.fill")
                Text(community.activeName).lineLimit(1)
                Image(systemName: "chevron.down").font(.caption.weight(.bold))
            }
            .font(.subheadline.weight(.bold))
            .foregroundStyle(Theme.ink)
            .padding(.horizontal, 12)
            .frame(minHeight: 36)
            .background(Theme.chip, in: Capsule())
        }
        .accessibilityLabel("Comunidad: \(community.activeName). Cambiar o sumar otra")
        .padding(.top, 12)
    }
}

// MARK: - Configurar (primera vez o sumar otra comunidad)

private struct CommunitySetupCard: View {
    private var community: Community { Community.shared }
    @State private var name = ""
    @State private var url = ""
    @State private var key = ""
    @State private var code = ""
    @State private var errorText: String?
    @State private var copied = false
    @State private var checking = false
    @State private var scanning = false

    /// Prueba la clave antes de guardarla: si está mal, avisa y no la guarda.
    private func verifyAndAdd(name: String, url: String, key: String) async {
        checking = true
        errorText = nil
        let problem = await Community.checkKey(url: url, key: key)
        checking = false
        if let problem {
            errorText = problem
            return
        }
        community.addSpace(name: name, url: url, key: key)
        community.addingSpace = false
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            if community.addingSpace && community.isConfigured {
                HStack {
                    Text("Usar otro servidor").font(.headline).foregroundStyle(Theme.ink)
                    Spacer()
                    Button("Cancelar") { community.addingSpace = false }
                        .font(.subheadline.weight(.semibold))
                        .foregroundStyle(Theme.magenta)
                        .frame(minHeight: 44)
                }
                Text("Un servidor es una base de datos de Supabase que arma alguien (no hace falta para usar comunidades). Se ve uno por vez y cambiás arriba, tocando su nombre. Tus comentarios y puntajes se suben a todos.")
                    .font(.subheadline)
                    .foregroundStyle(Theme.ink2)
            } else {
                Text("Para ver lo que comentan tus amigos, la comunidad usa una base de datos gratuita (Supabase) que crea una sola persona. Los demás se suman con un código de invitación.")
                    .font(.subheadline)
                    .foregroundStyle(Theme.ink2)
            }

            TextField("Nombre de la comunidad (opcional)", text: $name)
                .padding(10)
                .background(Theme.chip, in: RoundedRectangle(cornerRadius: 10))

            GroupBox("¿Te invitaron? Pegá el código") {
                VStack(alignment: .leading, spacing: 8) {
                    TextField("CU1-…", text: $code, axis: .vertical)
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled()
                        .font(.footnote.monospaced())
                        .lineLimit(1...4)
                    HStack(spacing: 10) {
                        // Pega lo copiado sin tener que mantener apretado el campo.
                        PasteButton(payloadType: String.self) { strings in
                            // Si se copió el mensaje entero de la invitación, queda solo el código.
                            if let text = strings.first {
                                code = text.range(of: "CU1-[A-Za-z0-9+/=_-]+", options: .regularExpression).map { String(text[$0]) } ?? text
                            }
                        }
                        .labelStyle(.titleAndIcon)
                        .buttonBorderShape(.capsule)
                        .tint(Theme.magenta)
                        if InviteQR.canScan {
                            Button {
                                scanning = true
                            } label: {
                                Label("Escanear QR", systemImage: "qrcode.viewfinder")
                            }
                            .buttonStyle(.bordered)
                            .buttonBorderShape(.capsule)
                        }
                    }
                    Button(checking ? "Probando…" : "Unirme") {
                        if let invite = Community.parseInvite(code) {
                            let chosen = name.trimmingCharacters(in: .whitespaces).isEmpty ? invite.name : name
                            Task { await verifyAndAdd(name: chosen, url: invite.url, key: invite.key) }
                        } else {
                            errorText = "Ese código no es válido. Copialo entero (empieza con CU1-)."
                        }
                    }
                    .buttonStyle(.borderedProminent)
                    .tint(Theme.magenta)
                    .disabled(code.isEmpty || checking)
                }
            }

            GroupBox("¿La creás vos? (una sola vez)") {
                VStack(alignment: .leading, spacing: 8) {
                    Text("1. En Safari, entrá a supabase.com, creá una cuenta gratis y un proyecto nuevo (región: South America).")
                    Text("2. En el proyecto: SQL Editor → New query → pegá el texto de abajo → Run.")
                    Button(copied ? "¡Copiado!" : "Copiar el texto para pegar") {
                        UIPasteboard.general.string = CommunitySetup.sql
                        copied = true
                    }
                    .buttonStyle(.bordered)
                    Text("3. Authentication → Sign In / Providers → Email: apagá \"Confirm email\" y guardá.")
                    Text("4. Project Settings → Data API (o API Keys): copiá la dirección (Project URL) y la clave pública (\"anon\" o \"publishable\"). Pegalas acá:")
                    TextField("https://xxxx.supabase.co", text: $url)
                        .textInputAutocapitalization(.never).autocorrectionDisabled().keyboardType(.URL)
                    TextField("Clave pública", text: $key)
                        .textInputAutocapitalization(.never).autocorrectionDisabled()
                    Button(checking ? "Probando…" : "Guardar") {
                        Task { await verifyAndAdd(name: name, url: url, key: key) }
                    }
                    .buttonStyle(.borderedProminent)
                    .tint(Theme.magenta)
                    .disabled(url.isEmpty || key.isEmpty || checking)
                    Text("Nunca pegues acá la clave \"service_role\" ni la \"secret\": esas no se comparten.")
                        .font(.caption)
                        .foregroundStyle(Theme.magenta)
                }
                .font(.footnote)
            }

            if let errorText {
                Text(errorText).font(.subheadline).foregroundStyle(Theme.magenta)
            }
        }
        .padding(.top, 10)
        .sheet(isPresented: $scanning) {
            InviteScannerSheet { text in
                code = text
                if let invite = Community.parseInvite(text) {
                    let chosen = name.trimmingCharacters(in: .whitespaces).isEmpty ? invite.name : name
                    Task { await verifyAndAdd(name: chosen, url: invite.url, key: invite.key) }
                }
            }
        }
    }
}

// MARK: - Entrar / crear cuenta

struct CommunityLoginCard: View {
    /// En la bienvenida: sin las opciones de más, y avisa al terminar.
    var welcome = false
    var onDone: () -> Void = {}
    /// La cuenta de Cómic Unlimited (servidor común), no la de un servidor propio.
    private var common: Bool { CommonServer.isSet && Community.shared.isHome }
    @State private var creating = true
    @State private var email = ""
    @State private var password = ""
    @State private var repeated = ""
    @State private var username = ""
    @State private var working = false
    @State private var errorText: String?
    @State private var forgot = false

    private var validUsername: Bool { username.range(of: "^[a-z0-9_]{3,24}$", options: .regularExpression) != nil }
    /// Al crear la cuenta, la contraseña se escribe dos veces (para no equivocarse).
    private var passwordsMatch: Bool { !creating || password == repeated }

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            if Community.shared.expiredMail != nil {
                Text("Tu sesión venció. Entrá de nuevo con tu contraseña: lo que tenés en este iPhone sigue acá.")
                    .font(.subheadline.weight(.semibold))
                    .foregroundStyle(Theme.ink)
            } else if common && !welcome {
                Text("Una sola cuenta para todo: guarda tu progreso para cuando cambies de teléfono y te deja entrar a comunidades. Es gratis y opcional.")
                    .font(.subheadline)
                    .foregroundStyle(Theme.ink2)
            }
            Picker("", selection: $creating) {
                Text("Crear cuenta").tag(true)
                Text("Ya tengo cuenta").tag(false)
            }
            .pickerStyle(.segmented)
            TextField("Mail", text: $email)
                .textInputAutocapitalization(.never).autocorrectionDisabled().keyboardType(.emailAddress)
                .padding(10).background(Theme.chip, in: RoundedRectangle(cornerRadius: 10))
            PasswordField(title: creating ? "Contraseña (6 o más letras y números)" : "Contraseña", text: $password)
            if creating {
                PasswordField(title: "Repetí la contraseña", text: $repeated)
                if !repeated.isEmpty && password != repeated {
                    Text("Las dos contraseñas no son iguales.")
                        .font(.caption.weight(.semibold)).foregroundStyle(Theme.magenta)
                }
                TextField("Nombre de usuario (minúsculas, números o _)", text: $username)
                    .textInputAutocapitalization(.never).autocorrectionDisabled()
                    .onChange(of: username) { _, value in username = value.lowercased() }
                    .padding(10).background(Theme.chip, in: RoundedRectangle(cornerRadius: 10))
                Text("Tus amigos te encuentran por este nombre. De 3 a 24: letras minúsculas, números o _.")
                    .font(.caption).foregroundStyle(Theme.ink2)
            }
            Button {
                Task { await go() }
            } label: {
                Group {
                    if working { ProgressView() } else { Text(creating ? "Crear cuenta" : "Entrar") }
                }
                .frame(maxWidth: .infinity)
            }
            .buttonStyle(.borderedProminent)
            .tint(Theme.magenta)
            .disabled(working || email.isEmpty || password.count < 6 || !passwordsMatch || (creating && !validUsername))
            if let errorText {
                Text(errorText).font(.subheadline).foregroundStyle(Theme.magenta)
            }
            if !creating {
                Button("Me olvidé la contraseña") { forgot = true }
                    .font(.subheadline.weight(.semibold))
                    .foregroundStyle(Theme.magenta)
                    .frame(minHeight: 44)
            }
            Text(common ? "Es la contraseña de Cómic Unlimited, no la de Metron ni la de Comic Vine."
                 : "Tu contraseña es solo para la comunidad (no es la de Metron ni la de Comic Vine).")
                .font(.caption).foregroundStyle(Theme.ink2)
            if !welcome {
                Button(common ? "Usar otro servidor (avanzado)" : "Cambiar el código de invitación") {
                    // Un servidor propio todavía sin cuenta se saca, y vuelve la pantalla del código.
                    if !common { Community.shared.removeActiveSpace() }
                    Community.shared.addingSpace = common || Community.shared.isConfigured
                }
                .font(.subheadline.weight(.semibold))
                .foregroundStyle(Theme.magenta)
                .frame(minHeight: 44)
            }
        }
        .padding(.top, 12)
        .sheet(isPresented: $forgot) { ForgotPasswordSheet(email: email) }
        .onAppear {
            if let mail = Community.shared.expiredMail, email.isEmpty {
                creating = false
                email = mail
            }
        }
    }

    private func go() async {
        working = true
        errorText = nil
        do {
            if creating {
                try await Community.shared.signUp(email: email, password: password, username: username)
            } else {
                try await Community.shared.signIn(email: email, password: password)
            }
            onDone()
        } catch {
            errorText = (error as? LocalizedError)?.errorDescription ?? error.localizedDescription
        }
        working = false
    }
}

/// Campo de contraseña con el ojito para verla mientras la escribís.
struct PasswordField: View {
    let title: String
    @Binding var text: String
    @State private var visible = false

    var body: some View {
        HStack(spacing: 4) {
            Group {
                if visible {
                    TextField(title, text: $text)
                } else {
                    SecureField(title, text: $text)
                }
            }
            .textInputAutocapitalization(.never)
            .autocorrectionDisabled()
            .textContentType(.password)
            Button {
                visible.toggle()
            } label: {
                Image(systemName: visible ? "eye.slash" : "eye")
                    .foregroundStyle(Theme.ink2)
                    .frame(width: 44, height: 36)
            }
            .buttonStyle(.plain)
            .accessibilityLabel(visible ? "Ocultar la contraseña" : "Mostrar la contraseña")
        }
        .padding(.leading, 10)
        .padding(.vertical, 2)
        .background(Theme.chip, in: RoundedRectangle(cornerRadius: 10))
    }
}

/// Entraste pero falta elegir el nombre de usuario.
private struct UsernameCard: View {
    @State private var username = ""
    @State private var errorText: String?
    @State private var working = false

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            Text("Elegí tu nombre de usuario").font(.headline).foregroundStyle(Theme.ink)
            TextField("nombre_de_usuario", text: $username)
                .textInputAutocapitalization(.never).autocorrectionDisabled()
                .onChange(of: username) { _, value in username = value.lowercased() }
                .padding(10).background(Theme.chip, in: RoundedRectangle(cornerRadius: 10))
            Button("Guardar") {
                Task {
                    working = true
                    do {
                        try await Community.shared.createProfile(username: username)
                        await Community.shared.syncAfterLogin()
                    } catch {
                        errorText = (error as? LocalizedError)?.errorDescription ?? error.localizedDescription
                    }
                    working = false
                }
            }
            .buttonStyle(.borderedProminent)
            .tint(Theme.magenta)
            .disabled(working || username.range(of: "^[a-z0-9_]{3,24}$", options: .regularExpression) == nil)
            if let errorText { Text(errorText).font(.subheadline).foregroundStyle(Theme.magenta) }
        }
        .padding(.top, 12)
    }
}

// MARK: - Amigos

struct FriendsView: View {
    private var community: Community { Community.shared }
    @State private var showingQR = false
    @State private var username = ""
    @State private var message: String?
    @State private var working = false

    var body: some View {
        List {
            Section {
                HStack {
                    TextField("Nombre de usuario de tu amigo", text: $username)
                        .textInputAutocapitalization(.never).autocorrectionDisabled()
                    Button("Agregar") { Task { await add() } }
                        .disabled(working || username.trimmingCharacters(in: .whitespaces).isEmpty)
                }
                if let message { Text(message).font(.footnote).foregroundStyle(Theme.ink2) }
            } header: {
                Text("Agregar")
            } footer: {
                Text("Son amigos cuando los dos se agregan. Ahí ven sus comentarios y puntajes.")
            }

            if !community.requests.isEmpty {
                Section("Te quieren agregar") {
                    ForEach(community.requests) { person in
                        HStack {
                            Text("@\(person.username)")
                            Spacer()
                            Button("Aceptar") { Task { try? await community.follow(person) } }
                                .buttonStyle(.borderedProminent).tint(Theme.magenta)
                        }
                    }
                }
            }

            Section("Amigos") {
                if community.friends.isEmpty {
                    Text("Todavía no tenés amigos en la comunidad.").foregroundStyle(Theme.ink2)
                }
                ForEach(community.friends) { person in
                    NavigationLink(value: CommunityRoute.profile(person.id)) {
                        HStack(spacing: 10) {
                            AvatarView(profile: person, size: 32)
                            VStack(alignment: .leading, spacing: 1) {
                                Text(person.name).font(.subheadline.weight(.semibold))
                                if person.displayName?.isEmpty == false {
                                    Text("@\(person.username)").font(.caption).foregroundStyle(Theme.ink2)
                                }
                            }
                        }
                    }
                        .swipeActions {
                            Button("Sacar", role: .destructive) { Task { try? await community.remove(person) } }
                        }
                }
            }

            if !community.pending.isEmpty {
                Section {
                    ForEach(community.pending) { person in
                        Text("@\(person.username)")
                            .foregroundStyle(Theme.ink2)
                            .swipeActions {
                                Button("Cancelar", role: .destructive) { Task { try? await community.remove(person) } }
                            }
                    }
                } header: {
                    Text("Esperando que te agreguen")
                }
            }

            Section {
                ShareLink(item: inviteText) {
                    Label("Invitar a un amigo", systemImage: "square.and.arrow.up")
                }
                Button {
                    showingQR = true
                } label: {
                    Label("Mostrar código QR", systemImage: "qrcode")
                }
            } footer: {
                Text("Le manda el código para unirse a tu comunidad y cómo instalar la app. El código no incluye ninguna contraseña.")
            }
        }
        .navigationTitle("Amigos")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar(.visible, for: .navigationBar)
        .sheet(isPresented: $showingQR) { InviteQRSheet() }
        .refreshable { await community.loadFriends() }
        .task { await community.loadFriends() }
    }

    private var inviteText: String {
        """
        ¡Sumate a mi comunidad de Cómic Unlimited! Mi usuario es @\(community.me?.username ?? "").
        1) Instalá la app. iPhone: https://github.com/ivorudz/comic-unlimited/releases/latest (se abre con LiveContainer). Android: https://github.com/Ivorudz/comic-unlimited/releases/download/android/ComicUnlimited.apk
        2) Copiá este código. En la pestaña Comunidad, tocá "Pegar" y "Unirme":
        \(community.inviteCode)
        3) Creá tu cuenta y agregame.
        """
    }

    private func add() async {
        working = true
        message = nil
        do {
            if let found = try await community.add(username: username) {
                message = community.friends.contains(found)
                    ? "¡Listo! @\(found.username) ya es tu amigo."
                    : "Le mandaste el pedido a @\(found.username). Cuando te agregue, van a ser amigos."
                username = ""
            } else {
                message = "No encontré a nadie con ese nombre."
            }
        } catch {
            message = (error as? LocalizedError)?.errorDescription ?? error.localizedDescription
        }
        working = false
    }
}

enum AccountSheet: String, Identifiable {
    case qr, password, username, delete
    var id: String { rawValue }
}

/// Tu cuenta: la de Cómic Unlimited (CommunityAccount.swift) o, si estás viendo un servidor propio, sus ajustes.
struct CommunitySettingsView: View {
    var body: some View {
        if CommonServer.isSet && Community.shared.isHome { AccountView() } else { OwnServerSettings() }
    }
}

private struct OwnServerSettings: View {
    private var community: Community { Community.shared }
    @Environment(\.dismiss) private var dismiss
    @State private var copied = false
    @State private var confirmingRemove = false
    @State private var name = ""
    @State private var sheet: AccountSheet?
    /// La comunidad que se está editando (si después cambiás o la quitás, el nombre no pasa a otra).
    @State private var editingID = ""

    var body: some View {
        List {
            Section {
                TextField("Nombre", text: $name)
                    .submitLabel(.done)
                    .onSubmit { community.rename(editingID, to: name) }
                Button(copied ? "¡Copiado!" : "Copiar código de invitación") {
                    UIPasteboard.general.string = community.inviteCode
                    copied = true
                }
                Button("Mostrar código QR") {
                    community.rename(editingID, to: name)
                    sheet = .qr
                }
            } header: {
                Text("Esta comunidad")
            } footer: {
                Text("El nombre es solo para vos (y viaja en el código de invitación). Con el código, tus amigos se suman a esta misma comunidad.")
            }
            Section("Tu cuenta") {
                Text(community.session?.email ?? "").foregroundStyle(Theme.ink2)
                Button {
                    sheet = .username
                } label: {
                    HStack {
                        Text("Nombre de usuario").foregroundStyle(Theme.ink)
                        Spacer()
                        Text("@\(community.me?.username ?? "")").foregroundStyle(Theme.ink2)
                    }
                }
                Button("Cambiar la contraseña") { sheet = .password }
                NavigationLink {
                    MutedPeopleView().tabBarSpace()
                } label: {
                    HStack {
                        Text("Silenciados")
                        Spacer()
                        if !community.muted.isEmpty { Text("\(community.muted.count)").foregroundStyle(Theme.ink2) }
                    }
                }
                Button("Salir de tu cuenta", role: .destructive) { community.signOut() }
            }
            if community.isHome && community.hasV6 { ProgressSection() }
            Section {
                ForEach(community.spaces) { space in
                    Button {
                        community.rename(editingID, to: name)
                        community.switchTo(space.id)
                        dismiss()
                    } label: {
                        HStack {
                            Text(space.name).foregroundStyle(Theme.ink)
                            Spacer()
                            if space.id == community.activeID {
                                Image(systemName: "checkmark").foregroundStyle(Theme.magenta)
                            }
                        }
                    }
                }
                Button {
                    community.addingSpace = true
                    dismiss()
                } label: {
                    Label("Usar otro servidor", systemImage: "plus")
                }
            } header: {
                Text("Tus servidores")
            } footer: {
                Text("Se ve uno por vez; tus comentarios y puntajes se suben a todos en los que entraste.")
            }
            Section {
                Button("Quitar esta comunidad de este iPhone", role: .destructive) { confirmingRemove = true }
            } footer: {
                Text("Cierra tu sesión y borra de este iPhone la dirección y la clave de esta comunidad. No borra nada de la base de datos.")
            }
            Section {
                Button("Borrar mi cuenta", role: .destructive) { sheet = .delete }
            } footer: {
                Text("Borra tu cuenta y todo lo tuyo de esta comunidad. No se puede deshacer.")
            }
        }
        .navigationTitle(community.activeName)
        .navigationBarTitleDisplayMode(.inline)
        .toolbar(.visible, for: .navigationBar)
        .onAppear {
            editingID = community.activeID
            name = community.activeName
        }
        .onDisappear { community.rename(editingID, to: name) }
        .sheet(item: $sheet) { which in
            switch which {
            case .qr: InviteQRSheet()
            case .password: ChangePasswordSheet()
            case .username: ChangeUsernameSheet()
            case .delete: DeleteAccountSheet()
            }
        }
        .confirmationDialog("¿Quitar \(community.activeName) de este iPhone?", isPresented: $confirmingRemove, titleVisibility: .visible) {
            Button("Sí, quitar", role: .destructive) {
                community.removeActiveSpace()
                dismiss()
            }
        }
    }
}

// MARK: - Comentarios de amigos

struct RemoteReviewRow: View {
    let review: RemoteReview
    var showsUser = true
    /// Falso cuando el nombre ya está arriba, con su foto.
    var showsName = true

    var body: some View {
        HStack(alignment: .top, spacing: 12) {
            if showsUser {
                RemoteCover(url: review.coverUrl.flatMap { URL(string: $0) }).frame(width: 48)
            }
            VStack(alignment: .leading, spacing: 4) {
                if showsUser {
                    Text(review.title)
                        .font(.system(size: 15, weight: .bold))
                        .foregroundStyle(Theme.ink)
                }
                HStack(spacing: 6) {
                    if showsName { Text("@\(review.username)").foregroundStyle(Theme.magenta).fontWeight(.semibold) }
                    if let rating = review.rating {
                        (Text(String(repeating: "★", count: rating)).foregroundStyle(Theme.star)
                            + Text(String(repeating: "★", count: max(0, 5 - rating))).foregroundStyle(Theme.line))
                    }
                    if let thumbs = review.thumbs {
                        Text(thumbs < 0 ? "👎" : thumbs == 1 ? "👍" : "👍👍")
                    }
                    if let date = review.date {
                        Text(date.formatted(date: .abbreviated, time: .omitted)).foregroundStyle(Theme.ink2)
                    }
                }
                .font(.caption)
                if let comment = review.comment, !comment.isEmpty {
                    if SocialStore.shared.isHidden(review) {
                        // Tapado hasta tocar "Ver spoiler" (abajo, en las reacciones).
                        Label("Tiene spoilers", systemImage: "eye.slash")
                            .font(.caption.weight(.bold))
                            .foregroundStyle(Theme.magenta)
                        Text(comment)
                            .font(.subheadline)
                            .lineLimit(2)
                            .redacted(reason: .placeholder)
                            .accessibilityHidden(true)
                    } else {
                        Text(comment)
                            .font(.subheadline)
                            .foregroundStyle(Theme.ink)
                            .multilineTextAlignment(.leading)
                    }
                }
                if let pages = review.pages, !pages.isEmpty {
                    PageRefsList(pages: pages, cvID: review.cvId,
                                 hidden: SocialStore.shared.isHidden(review),
                                 mine: review.userId == Community.shared.session?.userID)
                        .padding(.top, 4)
                }
            }
            Spacer(minLength: 0)
        }
        .padding(.vertical, 10)
        .overlay(alignment: .bottom) { Rectangle().fill(Theme.line).frame(height: 1) }
        .contentShape(Rectangle())
    }
}

/// Lleva a la ficha del cómic que comentó un amigo.
struct RemoteReviewLink<Label: View>: View {
    let review: RemoteReview
    @ViewBuilder let label: () -> Label

    var body: some View {
        Group {
            if SocialStore.shared.isHidden(review) {
                // Con spoilers: tocar lo destapa (no abre el cómic).
                Button { withAnimation { _ = SocialStore.shared.revealed.insert(review.id) } } label: { label() }
            } else if let cv = review.cvId, review.kind == "arc" {
                NavigationLink(value: CVRoute.arc(id: cv, name: review.title)) { label() }
            } else if let cv = review.cvId, review.kind == "series" {
                NavigationLink(value: CVRoute.series(id: cv, name: review.title)) { label() }
            } else if let cv = review.cvId {
                NavigationLink(value: CVRoute.issue(id: cv, title: review.title)) { label() }
            } else if let metron = review.metronId {
                NavigationLink(value: LibraryRoute.metronIssue(metron)) { label() }
            } else {
                label()
            }
        }
        .buttonStyle(.plain)
    }
}

/// "Lo que dicen tus amigos" en la ficha de un cómic o serie.
struct FriendReviewsSection: View {
    let comicKey: String
    @State private var reviews: [RemoteReview] = []
    private var community: Community { Community.shared }

    var body: some View {
        // VStack (no Group): un Group vacío no corre su .task y nunca se cargaría nada.
        VStack(alignment: .leading, spacing: 0) {
            if !reviews.isEmpty {
                VStack(alignment: .leading, spacing: 0) {
                    SectionTitle(Groups.shared.mine.isEmpty ? "Lo que dicen tus amigos" : "Lo que dicen los demás")
                    ForEach(reviews) { review in
                        RemoteReviewRow(review: review, showsUser: false)
                        SocialBar(user: review.userId, comicKey: review.comicKey, title: review.title, review: review)
                    }
                }
            }
        }
        .task(id: comicKey) {
            guard community.isLoggedIn, !community.needsUsername else { return }
            reviews = (try? await Groups.shared.available ? Groups.shared.reviews(of: comicKey) : community.reviews(for: comicKey)) ?? []
            await SocialStore.shared.loadReactions(for: reviews.map { ($0.userId, $0.comicKey) })
        }
    }
}

// MARK: - Metron: "leído" con tus estrellas, y promedio de la comunidad

@MainActor
enum MetronSync {
    static let enabledKey = "settings.metronSync"
    /// Mandar a tu colección de Metron lo que terminás de leer (y tus estrellas). Prendido salvo que lo apagues.
    static var enabled: Bool { UserDefaults.standard.object(forKey: enabledKey) as? Bool ?? true }

    private static var metronIDs: [Int: Int] = [:]
    private static var ratings: [Int: (average: Double, count: Int)] = [:]

    private struct IssueRef: Decodable { let id: Int }

    /// El número de Metron que corresponde a un número de Comic Vine.
    static func metronID(forComicVine cv: Int) async -> Int? {
        if let known = metronIDs[cv] { return known }
        guard let client = MetronClient.current,
              let url = URL(string: "https://metron.cloud/api/issue/?cv_id=\(cv)"),
              let page: MetronList<IssueRef> = try? await client.get(url) else { return nil }
        // Por las dudas: si Metron no entendió el filtro, devuelve muchísimos; solo sirve si es uno.
        guard (page.count ?? page.results.count) == 1, let id = page.results.first?.id else { return nil }
        metronIDs[cv] = id
        return id
    }

    /// Marca como leído en tu colección de Metron (con tus estrellas, si pusiste).
    static func markRead(cvID: Int) async {
        guard enabled, let client = MetronClient.current, let issue = await metronID(forComicVine: cvID) else { return }
        let key = "issue-\(cvID)"
        var body: [String: Any] = ["issue_id": issue]
        if let stars = RealLibrary.shared.entry(key)?.rating { body["rating"] = stars }
        struct Scrobbled: Decodable { let id: Int }
        guard let url = URL(string: "https://metron.cloud/api/collection/scrobble/"),
              let result: Scrobbled = try? await client.send("POST", url, body: body) else { return }
        RealLibrary.shared.setMetronCollectionID(result.id, for: key)
    }

    /// Cambiaste las estrellas de algo que ya está en tu colección de Metron.
    static func updateRating(collectionID: Int, stars: Int) async {
        guard enabled, let client = MetronClient.current,
              let url = URL(string: "https://metron.cloud/api/collection/\(collectionID)/") else { return }
        struct Updated: Decodable { let id: Int }
        let _: Updated? = try? await client.send("PATCH", url, body: ["rating": stars])
    }

    /// Promedio de la comunidad de Metron para un número de Comic Vine.
    static func communityRating(cvID: Int) async -> (average: Double, count: Int)? {
        if let known = ratings[cvID] { return known }
        guard let client = MetronClient.current, let id = await metronID(forComicVine: cvID),
              let detail = try? await client.issueDetail(id: id),
              let result = Self.rating(of: detail) else { return nil }
        ratings[cvID] = result
        return result
    }

    static func rating(of detail: MetronIssueDetail) -> (average: Double, count: Int)? {
        guard let text = detail.averageRating?.text, let average = Double(text), average > 0,
              let count = detail.ratingCount, count > 0 else { return nil }
        return (average, count)
    }
}

/// "Comunidad de Metron: ★ 4.2 (35 votos)" en la ficha de un número.
struct MetronCommunityRating: View {
    let cvID: Int?
    var known: (average: Double, count: Int)? = nil
    @State private var rating: (average: Double, count: Int)?

    var body: some View {
        // VStack (no Group): un Group vacío no corre su .task.
        VStack(alignment: .leading, spacing: 0) {
            if let rating = known ?? rating {
                Label {
                    Text("Comunidad de Metron: ") + Text(String(format: "★ %.1f", rating.average)).bold()
                        + Text(" (\(rating.count) \(rating.count == 1 ? "voto" : "votos"))")
                } icon: {
                    Image(systemName: "person.3.fill")
                }
                .font(.footnote)
                .foregroundStyle(Theme.ink2)
                .padding(.top, 10)
            }
        }
        .task(id: cvID) {
            guard known == nil, let cvID, MetronAccount.isSet else { return }
            rating = await MetronSync.communityRating(cvID: cvID)
        }
    }
}
