import SwiftUI
import UIKit

// Punto de partida de la app.
@main
struct ComicUnlimitedApp: App {
    @UIApplicationDelegateAdaptor(AppDelegate.self) private var appDelegate
    @State private var store = ReadingStore()

    init() {
        // Contraseñas y sesiones de versiones anteriores pasan al llavero (SecretBox.swift).
        SecretBox.migrateOldSettings()
        // Marvel Comics es opcional (apagado de entrada; sigue prendido para quien ya lo usaba).
        MarvelFeature.migrate()
        // La bienvenida solo la ve quien recién instala la app.
        WelcomeGuide.migrate()
        // Portadas guardadas: se borran las viejas (por detrás, sin frenar la app).
        Task.detached(priority: .background) { CoverLoader.trim() }
        // Estilo moderno: se esconde la barra de pestañas del sistema y se usa la flotante (FloatingTabBar).
        if AppearanceSettings.floatingTabBar {
            UITabBar.appearance().isHidden = true
        }
    }

    var body: some Scene {
        WindowGroup {
            RootView()
                .environment(store)
        }
    }
}

/// Lo que necesita el lector para abrirse: qué cómic y en qué página.
struct ReaderSession: Identifiable {
    let comic: Comic
    let startPage: Int
    var id: String { comic.id }
}

/// Lo que necesita el lector de archivos para abrirse.
struct LocalSession: Identifiable {
    let comic: LocalComic
    let startPage: Int
    var id: String { comic.id }
}

// Las cinco pestañas de abajo: Inicio, Biblioteca, Rutas (guía de lectura), Comunidad (con Próximos) y Perfil.
struct RootView: View {
    @Environment(ReadingStore.self) private var store
    @State private var session: ReaderSession?
    /// Archivo de la Biblioteca abierto en el lector (y en qué página arranca).
    @State private var localSession: LocalSession?
    /// Menú de los cómics de tu Biblioteca (compartido por todas las pestañas).
    @State private var libraryActions = LibraryActions(onRead: { _ in })
    /// Pestaña elegida (se puede cambiar desde adentro, por ejemplo "Ir a la Biblioteca").
    @State private var tab: AppTab = .home
    /// false = se muestra la bienvenida (la primera vez, o desde Perfil → Configuración).
    @AppStorage(WelcomeGuide.doneKey) private var welcomeDone = false
    @Environment(\.scenePhase) private var scenePhase

    var body: some View {
        // Tocar la pestaña en la que ya estás vuelve a su comienzo (TabStack).
        TabView(selection: Binding(get: { tab }, set: { new in
            if new == tab { TabReselect.shared.tapped(new) }
            tab = new
        })) {
            HomeView(onRead: openReader, onReadLocal: openLocal)
                .tabItem { Label("Inicio", systemImage: "house") }
                .tag(AppTab.home)
                .toolbar(AppearanceSettings.floatingTabBar ? .hidden : .automatic, for: .tabBar)
            LibraryView()
                .tabItem { Label("Biblioteca", systemImage: "books.vertical") }
                .tag(AppTab.library)
                .toolbar(AppearanceSettings.floatingTabBar ? .hidden : .automatic, for: .tabBar)
            TabStack(tab: .routes) {
                StartGuideView(asTab: true)
                    .appDestinations()
                    .onAppear { BrowsingContext.current = nil }
            }
            .tabItem { Label("Rutas", systemImage: "map") }
            .tag(AppTab.routes)
            .toolbar(AppearanceSettings.floatingTabBar ? .hidden : .automatic, for: .tabBar)
            CommunityView()
                .tabItem { Label("Comunidad", systemImage: "bubble.left") }
                .badge(SocialStore.shared.badgeCount)
                .tag(AppTab.community)
                .toolbar(AppearanceSettings.floatingTabBar ? .hidden : .automatic, for: .tabBar)
            ProfileView()
                .tabItem { Label("Perfil", systemImage: "person.crop.circle") }
                .tag(AppTab.profile)
                .toolbar(AppearanceSettings.floatingTabBar ? .hidden : .automatic, for: .tabBar)
        }
        .environment(\.selectTab, { tab = $0 })
        // Barra flotante: va encima; cada pantalla le deja lugar abajo (tabBarSpace) y el contenido pasa por detrás.
        .overlay(alignment: .bottom) {
            if AppearanceSettings.floatingTabBar {
                FloatingTabBar(selection: $tab)
            }
        }
        // Novedades de la comunidad (aviso arriba al abrir la app).
        .overlay(alignment: .top) {
            if let news = SocialStore.shared.newsBanner, tab != .community {
                CommunityNewsBanner(text: news) {
                    tab = .community
                    SocialStore.shared.newsBanner = nil
                } onClose: {
                    SocialStore.shared.newsBanner = nil
                }
                .padding(.top, 4)
                .transition(.move(edge: .top).combined(with: .opacity))
                .task(id: news) {
                    try? await Task.sleep(for: .seconds(8))
                    withAnimation { SocialStore.shared.newsBanner = nil }
                }
            }
        }
        .animation(.spring(response: 0.4, dampingFraction: 0.85), value: SocialStore.shared.newsBanner)
        .onChange(of: scenePhase) { _, phase in
            if phase == .active {
                Task { await SocialStore.shared.checkNews() }
                Task { await AppUpdates.shared.check() }
                AccountProgress.shared.start()
            } else if phase == .background {
                AccountProgress.shared.leave()
            }
        }
        .task { await SocialStore.shared.checkNews() }
        // Lo que ya habías leído en Marvel Comics pasa al historial (una sola vez).
        .task {
            ReadingHistory.shared.addOldMarvelReads()
            // Tu progreso: se trae de tu cuenta y se guarda ahí (AccountProgress.swift).
            AccountProgress.shared.start()
        }
        // ¿Hay una versión nueva en GitHub? Siempre al abrir la app (estaba cerrada); al volver a ella,
        // como mucho una vez cada 6 horas (AppUpdates.swift).
        .task { await AppUpdates.shared.check(force: true) }
        .tint(Theme.magenta)
        // Modo claro u oscuro elegido en Personalizar (Automático = el del iPhone).
        .preferredColorScheme(AppearanceSettings.shared.scheme.colorScheme)
        .modifier(LibraryActionsHost(actions: libraryActions))
        // Entraste con otra cuenta en un iPhone que ya tenía el progreso de alguien (AccountProgress.swift).
        .alert("¿Sumar lo de este iPhone a tu cuenta?", isPresented: Binding(get: { AccountProgress.shared.askOwner }, set: { _ in })) {
            Button("Es mío, sumarlo") { AccountProgress.shared.answerOwner(join: true) }
            Button("No", role: .cancel) { AccountProgress.shared.answerOwner(join: false) }
        } message: {
            Text("Lo leído, las listas y los puntajes que hay acá se guardaban en otra cuenta. Si es tuyo, sumalo. Si es de otra persona, no: entonces en este iPhone no se guarda ni se trae nada.")
        }
        .onAppear {
            libraryActions.onRead = openLocal
            // Abrir una página de un comentario en tu copia (PageComments.swift).
            PageLink.openAt = { comic, page in
                _ = LocalLibrary.shared.open(comic)
                localSession = LocalSession(comic: comic, startPage: page)
            }
        }
        .fullScreenCover(item: $session) { session in
            ReaderView(comic: session.comic, startPage: session.startPage)
                .environment(store)
        }
        .background {
            // Leer en Marvel Comics desde una ruta (Configuración → Rutas → Botón Leer).
            Color.clear.fullScreenCover(item: $libraryActions.marvel) { item in
                MarvelWebScreen(cvID: item.cvID, query: item.query, context: item.context)
            }
        }
        .background {
            // Un segundo lector, para tus archivos. Va en otra vista para no chocar con el primero.
            Color.clear.fullScreenCover(item: $localSession) { session in
                LocalReaderView(comic: session.comic, startPage: session.startPage) { next in
                    // "Siguiente número": se abre el otro, en el mismo arco o serie.
                    let previous = LocalLibrary.shared.item(session.comic.id)
                    let context = previous?.lastContext
                    // El que terminaste sale de "Seguir leyendo" (queda el que empezás ahora).
                    if previous?.isFinished == true { LocalLibrary.shared.hideFromContinue(session.comic.id) }
                    localSession = LocalSession(comic: next, startPage: LocalLibrary.shared.open(next, context: context))
                }
                // Cada cómic es un lector nuevo (si no, quedaban las páginas y la posición del anterior).
                .id(session.id)
            }
        }
        .background {
            // Bienvenida (Welcome.swift).
            Color.clear.fullScreenCover(isPresented: Binding(get: { !welcomeDone },
                                                             set: { if !$0 { welcomeDone = true } })) {
                WelcomeView { goToLibrary in
                    if goToLibrary { tab = .library }
                    welcomeDone = true
                }
            }
        }
    }

    private func openLocal(_ comic: LocalComic) {
        localSession = LocalSession(comic: comic, startPage: LocalLibrary.shared.open(comic))
    }

    private func openReader(_ comic: Comic) {
        session = ReaderSession(comic: comic, startPage: store.open(comic))
    }
}

/// Pantalla provisoria para las pestañas que todavía no están hechas.
struct ComingSoonView: View {
    let title: String
    let icon: String
    let message: String

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            Text(title)
                .font(.system(size: 32, weight: .black).width(Theme.titleWidth))
                .foregroundStyle(Theme.ink)
                .misprint(0.7)
                .padding(.top, 20)
            Spacer()
            VStack(spacing: 12) {
                Image(systemName: icon)
                    .font(.system(size: 44))
                    .foregroundStyle(Theme.magenta)
                Text("Próximamente")
                    .font(.system(size: 22, weight: .heavy))
                    .foregroundStyle(Theme.ink)
                Text(message)
                    .font(.subheadline)
                    .foregroundStyle(Theme.ink2)
                    .multilineTextAlignment(.center)
            }
            .frame(maxWidth: .infinity)
            Spacer()
            Spacer()
        }
        .padding(.horizontal, 18)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(Theme.paper)
    }
}
