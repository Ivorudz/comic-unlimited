import SwiftUI

// Configuración (0.57): pantalla propia, que se abre con el engranaje de arriba en Perfil.
// Ordenada por temas, como la app de Ajustes del iPhone.

struct SettingsScreen: View {
    @AppStorage(AppSettings.showMissingKey) private var showMissing = true
    @AppStorage(AppSettings.autoLinkKey) private var autoLink = true
    @AppStorage(MetronSync.enabledKey) private var metronSync = true
    @AppStorage(SeriesSearchView.pagedKey) private var searchPaged = false
    @AppStorage(TranslationSettings.enabledKey) private var translate = true
    @AppStorage(TranslationSettings.languageKey) private var language = "es"
    @AppStorage(WelcomeGuide.doneKey) private var welcomeDone = true
    @AppStorage(AppSettings.routeReaderKey) private var routeReader = AppSettings.routeReaderLibrary
    @AppStorage(MarvelFeature.key) private var marvelOn = false
    private var community: Community { Community.shared }

    var body: some View {
        List {
            Section("Cuentas") {
                NavigationLink(value: LibraryRoute.accounts) {
                    SettingsLabel(title: "Cuentas", detail: "Comic Vine, Metron y Marvel Comics",
                                  icon: "person.crop.circle.fill", color: .blue)
                }
                if community.isLoggedIn || CommonServer.isSet {
                    NavigationLink(value: CommunityRoute.settings) {
                        SettingsLabel(title: "Tu cuenta", detail: community.isLoggedIn ? "Progreso guardado, contraseña y silenciados" : "Guarda tu progreso y te deja entrar a comunidades",
                                      icon: "person.2.fill", color: .green)
                    }
                }
            }

            Section("Apariencia") {
                NavigationLink(value: LibraryRoute.appearance) {
                    SettingsLabel(title: "Personalizar", detail: "Color, modo claro u oscuro, letra, portadas y filas de Inicio",
                                  icon: "paintpalette.fill", color: .pink)
                }
            }

            Section("Lector") {
                NavigationLink(value: ProfileRoute.readerOptions) {
                    SettingsLabel(title: "Opciones del lector", detail: "Dirección, tamaño de página, viñetas y modo nocturno",
                                  icon: "book.fill", color: .orange)
                }
                NavigationLink(value: LibraryRoute.readingProfiles) {
                    SettingsLabel(title: "Ajustes por serie", detail: "Series que recuerdan su dirección y tamaño, y manga",
                                  icon: "slider.horizontal.3", color: .orange)
                }
            }

            Section {
                Toggle("Buscar la ficha de Comic Vine al importar", isOn: $autoLink)
                Toggle("Mostrar en gris los números que no tengo", isOn: $showMissing)
                NavigationLink(value: LibraryRoute.webShare) {
                    SettingsLabel(title: "Ver en la compu", detail: "Leé tus cómics en el navegador, por tu Wi-Fi",
                                  icon: "desktopcomputer", color: .indigo)
                }
            } header: {
                Text("Biblioteca")
            } footer: {
                Text(autoLink
                     ? "Cada archivo que importás o descargás se une solo con su ficha (la revisás en Biblioteca → Revisar fichas). Los números que te faltan aparecen en gris en las carpetas de series y arcos."
                     : "Los archivos se agregan sin ficha: la elegís vos (mantené apretado el cómic → Elegir ficha). Los números que te faltan aparecen en gris en las carpetas de series y arcos.")
            }

            Section {
                Toggle("Resultados por páginas", isOn: $searchPaged)
                Toggle("Traducir textos de Comic Vine", isOn: $translate)
                Picker("Idioma", selection: $language) {
                    ForEach(TranslationSettings.languages, id: \.code) { lang in
                        Text(lang.name).tag(lang.code)
                    }
                }
                .disabled(!translate)
            } header: {
                Text("Buscador y textos")
            } footer: {
                Text("Por páginas: los resultados del buscador van de a una página, con botones. Apagado: todos seguidos (se cargan más al bajar). La traducción usa el traductor de Apple para \"De qué se trata\"; la primera vez puede pedir bajar el idioma.")
            }

            Section {
                if marvelOn {
                    Picker("Botón Leer", selection: $routeReader) {
                        Text("Mi Biblioteca").tag(AppSettings.routeReaderLibrary)
                        Text("Marvel Comics").tag(AppSettings.routeReaderMarvel)
                    }
                }
                NavigationLink(value: ProfileRoute.routeReads) {
                    SettingsLabel(title: "Leídos en las rutas", detail: "Desmarcar un número que ya cuenta como leído",
                                  icon: "map.fill", color: .mint)
                }
            } header: {
                Text("Rutas")
            } footer: {
                Text((marvelOn ? "Botón Leer: con qué se abre cada número en las rutas de Marvel (en las de DC, siempre tu archivo). Mantené apretado Leer para usar la otra opción. " : "")
                     + "En las rutas, cada número se marca solo cuando lo terminás en el lector, lo ponés como Leído en su ficha o lo terminás en Marvel Comics.")
            }

            Section {
                Toggle("Mandar a Metron lo que leo", isOn: $metronSync)
            } header: {
                Text("Metron")
            } footer: {
                Text("Al terminar un cómic con ficha, se marca como leído en tu colección de Metron, con tus estrellas (necesita tu usuario de Metron).")
            }

            Section("Espacio") {
                NavigationLink(value: ProfileRoute.storage) {
                    SettingsLabel(title: "Espacio en el iPhone", detail: "Cuánto ocupan tus cómics y las copias guardadas",
                                  icon: "internaldrive.fill", color: .gray)
                }
            }

            Section {
                AppUpdateRow()
                NavigationLink(value: LibraryRoute.diagnostics) {
                    SettingsLabel(title: "Revisar conexión", detail: "Prueba si Metron y Comic Vine responden",
                                  icon: "antenna.radiowaves.left.and.right", color: .teal)
                }
                Button { welcomeDone = false } label: {
                    SettingsLabel(title: "Ver la bienvenida otra vez", detail: "La guía del principio, para cargar las cuentas",
                                  icon: "hand.wave.fill", color: .purple)
                }
            } header: {
                Text("Ayuda")
            } footer: {
                Text((AccountProgress.shared.isOn ? "Tus listas, puntajes y lo que leíste se guardan en tu cuenta; los archivos de los cómics y las claves, solo en este iPhone." : "Tus listas, puntajes, estadísticas y cuentas quedan guardados solo en este iPhone.") + " Datos y portadas: Comic Vine y Metron. Las portadas pertenecen a sus editoriales.")
            }
        }
        .tint(Theme.magenta)
        .navigationTitle("Configuración")
        .navigationBarTitleDisplayMode(.inline)
    }
}

/// Renglón con ícono de color, como en Ajustes.
struct SettingsLabel: View {
    let title: String
    let detail: String
    let icon: String
    let color: Color

    var body: some View {
        HStack(spacing: 12) {
            Image(systemName: icon)
                .font(.system(size: 15, weight: .semibold))
                .foregroundStyle(.white)
                .frame(width: 30, height: 30)
                .background(color, in: RoundedRectangle(cornerRadius: 7, style: .continuous))
                .accessibilityHidden(true)
            VStack(alignment: .leading, spacing: 2) {
                Text(title).foregroundStyle(Theme.ink)
                Text(detail)
                    .font(.caption)
                    .foregroundStyle(Theme.ink2)
                    .multilineTextAlignment(.leading)
            }
        }
        .padding(.vertical, 2)
    }
}

// MARK: - Espacio

struct StorageScreen: View {
    struct Sizes {
        var library: Int64 = 0
        var covers: Int64 = 0
        var panels: Int64 = 0
        var friendPages: Int64 = 0
        var myPages: Int64 = 0
    }

    private enum Clear: Identifiable {
        case covers, panels, friendPages
        var id: Self { self }
        var question: String {
            switch self {
            case .covers: return "¿Borrar las portadas guardadas? Se vuelven a bajar cuando las veas."
            case .panels: return "¿Borrar las viñetas detectadas? Se vuelven a buscar al leer."
            case .friendPages: return "¿Borrar las páginas de tus amigos guardadas? Se vuelven a bajar al abrir sus comentarios."
            }
        }
    }

    @State private var sizes: Sizes?
    @State private var clearing: Clear?
    private var library: LocalLibrary { LocalLibrary.shared }

    var body: some View {
        List {
            Section {
                row("Tus cómics", sizes?.library)
                LabeledContent("Cantidad", value: "\(library.items.count)")
            } header: {
                Text("Biblioteca")
            } footer: {
                Text("Para liberar espacio, borrá cómics desde la Biblioteca (mantené apretado uno → Borrar).")
            }

            Section {
                row("Portadas", sizes?.covers)
                Button("Borrar portadas guardadas", role: .destructive) { clearing = .covers }
                row("Viñetas detectadas", sizes?.panels)
                Button("Borrar viñetas", role: .destructive) { clearing = .panels }
                row("Páginas de tus amigos", sizes?.friendPages)
                Button("Borrar páginas de amigos", role: .destructive) { clearing = .friendPages }
            } header: {
                Text("Copias guardadas")
            } footer: {
                Text("Son copias para que todo se vea al instante. Se pueden borrar sin perder nada: se vuelven a bajar o a calcular cuando hagan falta. El iPhone también las borra solo si le falta espacio.")
            }

            Section {
                row("Tus páginas compartidas", sizes?.myPages)
            } footer: {
                Text("Las imágenes de páginas que mandaste en tus comentarios. Se borran al sacar la página del comentario.")
            }
        }
        .tint(Theme.magenta)
        .navigationTitle("Espacio en el iPhone")
        .navigationBarTitleDisplayMode(.inline)
        .task { await measure() }
        .confirmationDialog(clearing?.question ?? "", isPresented: Binding(get: { clearing != nil }, set: { if !$0 { clearing = nil } }),
                            titleVisibility: .visible, presenting: clearing) { what in
            Button("Borrar", role: .destructive) {
                Task {
                    await Task.detached(priority: .utility) {
                        switch what {
                        case .covers: CoverLoader.clearSaved()
                        case .panels: StorageFolders.empty(StorageFolders.panels)
                        case .friendPages: StorageFolders.empty(StorageFolders.friendPages)
                        }
                    }.value
                    await measure()
                }
            }
            Button("Cancelar", role: .cancel) {}
        }
    }

    private func row(_ title: String, _ bytes: Int64?) -> some View {
        LabeledContent(title) {
            if let bytes {
                Text(ByteCountFormatter.string(fromByteCount: bytes, countStyle: .file))
            } else {
                ProgressView()
            }
        }
    }

    private func measure() async {
        sizes = await Task.detached(priority: .utility) {
            Sizes(library: StorageFolders.size(StorageFolders.library),
                  covers: StorageFolders.size(StorageFolders.covers),
                  panels: StorageFolders.size(StorageFolders.panels),
                  friendPages: StorageFolders.size(StorageFolders.friendPages),
                  myPages: StorageFolders.size(StorageFolders.myPages))
        }.value
    }
}

/// Carpetas de la app y cuánto ocupan (se mide fuera de la pantalla, sin trabarla).
enum StorageFolders {
    private static func folder(_ base: FileManager.SearchPathDirectory, _ name: String) -> URL {
        FileManager.default.urls(for: base, in: .userDomainMask)[0].appendingPathComponent(name, isDirectory: true)
    }
    static var library: URL { folder(.applicationSupportDirectory, "Biblioteca") }
    static var covers: URL { folder(.cachesDirectory, "portadas") }
    static var panels: URL { folder(.cachesDirectory, "vinetas") }
    static var friendPages: URL { folder(.cachesDirectory, "paginas-amigos") }
    static var myPages: URL { folder(.applicationSupportDirectory, "paginas-compartidas") }

    static func size(_ folder: URL) -> Int64 {
        let keys: [URLResourceKey] = [.totalFileAllocatedSizeKey, .fileSizeKey, .isRegularFileKey]
        guard let files = FileManager.default.enumerator(at: folder, includingPropertiesForKeys: keys) else { return 0 }
        var total: Int64 = 0
        for case let file as URL in files {
            guard let values = try? file.resourceValues(forKeys: Set(keys)), values.isRegularFile == true else { continue }
            total += Int64(values.totalFileAllocatedSize ?? values.fileSize ?? 0)
        }
        return total
    }

    /// Borra lo de adentro (la carpeta queda).
    static func empty(_ folder: URL) {
        let files = (try? FileManager.default.contentsOfDirectory(at: folder, includingPropertiesForKeys: nil)) ?? []
        for file in files { try? FileManager.default.removeItem(at: file) }
    }
}

// MARK: - Leídos en las rutas

/// Lo que cuenta como leído en las rutas, para desmarcar (solo acá: en las rutas se marca solo).
struct RouteReadsScreen: View {
    @State private var query = ""
    private var progress: GuideProgress { .shared }

    private struct Row: Identifiable {
        let cvID: Int
        let title: String
        var id: Int { cvID }
    }

    private struct RouteRows: Identifiable {
        let title: String
        let rows: [Row]
        var id: String { title }
    }

    var body: some View {
        let read = progress.readSet()
        let unmarked = progress.unmarkedIDs
        let q = query.trimmingCharacters(in: .whitespaces)
        let sections = RouteInfo.all.compactMap { info -> RouteRows? in
            guard let route = GuideRoutesStore.route(info.id) else { return nil }
            var seen = Set<Int>()
            let rows = route.items.compactMap { item -> Row? in
                guard read.contains(item.cvID), seen.insert(item.cvID).inserted else { return nil }
                let title = "\(route.series[item.series].label) #\(item.number)"
                if !q.isEmpty && title.range(of: q, options: [.caseInsensitive, .diacriticInsensitive]) == nil { return nil }
                return Row(cvID: item.cvID, title: title)
            }
            return rows.isEmpty ? nil : RouteRows(title: route.title, rows: rows)
        }
        let undone: [Row] = unmarked.sorted().map { id in Row(cvID: id, title: Self.title(for: id) ?? "Número \(id)") }
        List {
            Section {
                Text("Los números se marcan solos en las rutas. Si uno no tendría que contar, desmarcalo acá: en tu Biblioteca y en Perfil sigue como Leído. Si lo volvés a terminar o a poner como Leído, vuelve a contar.")
                    .font(.footnote)
                    .foregroundStyle(Theme.ink2)
            }
            if !undone.isEmpty && q.isEmpty {
                Section("Desmarcados") {
                    ForEach(undone) { row in
                        HStack {
                            Text(row.title).foregroundStyle(Theme.ink2)
                            Spacer()
                            Button("Volver a marcar") { progress.remark(row.cvID) }
                                .font(.subheadline.weight(.semibold))
                                .buttonStyle(.borderless)
                        }
                    }
                }
            }
            if sections.isEmpty {
                Section {
                    Text(q.isEmpty ? "Todavía no hay números leídos en las rutas." : "Ningún número leído se llama así.")
                        .foregroundStyle(Theme.ink2)
                }
            }
            ForEach(sections) { section in
                Section("\(section.title) · \(section.rows.count)") {
                    ForEach(section.rows) { row in
                        HStack {
                            Image(systemName: "checkmark.circle.fill").foregroundStyle(Theme.magenta)
                                .accessibilityHidden(true)
                            Text(row.title).foregroundStyle(Theme.ink)
                            Spacer()
                            Button("Desmarcar") { progress.unmark(row.cvID) }
                                .font(.subheadline.weight(.semibold))
                                .buttonStyle(.borderless)
                        }
                        .swipeActions {
                            Button("Desmarcar") { progress.unmark(row.cvID) }.tint(.orange)
                        }
                    }
                }
            }
        }
        .searchable(text: $query, prompt: "Buscar serie o número")
        .tint(Theme.magenta)
        .navigationTitle("Leídos en las rutas")
        .navigationBarTitleDisplayMode(.inline)
    }

    /// "Iron Man (1998) #84" para un código de Comic Vine (lo busca en las rutas).
    private static func title(for cvID: Int) -> String? {
        for info in RouteInfo.all {
            guard let route = GuideRoutesStore.route(info.id),
                  let item = route.items.first(where: { $0.cvID == cvID }) else { continue }
            return "\(route.series[item.series].label) #\(item.number)"
        }
        return nil
    }
}
