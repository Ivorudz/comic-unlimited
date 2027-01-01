import SwiftUI

// Comentar una página (0.56).
// - En el lector: mantené apretado el marcador → "Comentar esta página" (se marca y guarda tu nota).
// - Al escribir tu comentario: "Páginas marcadas" para sumar las que quieras.
// - Con la página va su imagen achicada (lo pidió el dueño): se sube a la comunidad y la ven solo vos y tus
//   amigos mutuos. Se puede apagar ("Mandar la imagen"); sin imagen, tus amigos ven el número y tu nota, y si
//   tienen ese cómic, la página de su propia copia.

// MARK: - Páginas de tus archivos (para mostrarlas fuera del lector)

@MainActor
enum PageThumbs {
    /// Cómics ya abiertos (abrir un archivo cuesta; se guardan los últimos 4).
    private static var loaders: [String: PageLoader] = [:]
    private static var order: [String] = []

    static func loader(for comic: LocalComic) async -> PageLoader? {
        if let found = loaders[comic.id] { return found }
        let url = LocalLibrary.shared.fileURL(comic)
        let file: ComicFile? = await Task.detached(priority: .userInitiated) { try? ComicFile(url: url) }.value
        guard let file else { return nil }
        let loader = PageLoader(file: file)
        loaders[comic.id] = loader
        order.append(comic.id)
        if order.count > 4 { loaders[order.removeFirst()] = nil }
        return loader
    }

    static func image(_ comic: LocalComic, page: Int, maxWidth: CGFloat) async -> UIImage? {
        guard let loader = await loader(for: comic) else { return nil }
        return await loader.image(page, maxWidth: maxWidth)
    }

    /// Tu copia de un número (un archivo suelto con esa ficha de Comic Vine), si la tenés.
    static func ownCopy(cvID: Int?) -> LocalComic? {
        guard let cvID, cvID > 0 else { return nil }
        return LocalLibrary.shared.items.first { $0.cvIssueID == cvID && $0.pageCount > 0 }
    }

    /// La misma página en tu copia: si tiene otra cantidad de páginas, la más parecida.
    static func page(_ ref: PageRef, in comic: LocalComic) -> Int {
        guard ref.total > 0, comic.pageCount != ref.total else { return min(ref.page, max(comic.pageCount - 1, 0)) }
        let scaled = Int((Double(ref.page) * Double(comic.pageCount) / Double(ref.total)).rounded())
        return min(max(scaled, 0), max(comic.pageCount - 1, 0))
    }
}

/// Las imágenes de páginas que compartís (Application Support/paginas-compartidas) y las de tus amigos
/// (copia en la carpeta de caché, como las portadas).
@MainActor
enum SharedPages {
    private static let cache = NSCache<NSString, UIImage>()

    static var folder: URL {
        let base = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
            .appendingPathComponent("paginas-compartidas", isDirectory: true)
        try? FileManager.default.createDirectory(at: base, withIntermediateDirectories: true)
        return base
    }

    private static var friendsFolder: URL {
        let base = FileManager.default.urls(for: .cachesDirectory, in: .userDomainMask)[0]
            .appendingPathComponent("paginas-amigos", isDirectory: true)
        try? FileManager.default.createDirectory(at: base, withIntermediateDirectories: true)
        return base
    }

    static func data(_ name: String) -> Data? { try? Data(contentsOf: folder.appendingPathComponent(name)) }

    /// Una imagen tuya (nombre del archivo) o de un amigo ("suId/archivo.jpg").
    static func image(_ source: String) async -> UIImage? {
        if source.contains("/") { return await Community.shared.pageImage(source) }
        if let cached = cache.object(forKey: source as NSString) { return cached }
        guard let data = data(source), let image = UIImage(data: data) else {
            // Un comentario tuyo de otro teléfono: la imagen está en tu carpeta de la comunidad.
            guard let me = Community.shared.session?.userID else { return nil }
            return await Community.shared.pageImage("\(me)/\(source)")
        }
        cache.setObject(image, forKey: source as NSString)
        return image
    }

    /// Arma la imagen achicada de una página de tu archivo (JPG de hasta 200 KB) y devuelve su nombre.
    static func prepare(_ comic: LocalComic, page: Int, key: String) async -> String? {
        guard let image = await PageThumbs.image(comic, page: page, maxWidth: 900) else { return nil }
        return prepare(image, page: page, key: key)
    }

    /// Lo mismo con una imagen ya armada (una captura del lector de Marvel Comics).
    static func prepare(_ source: UIImage, page: Int, key: String) -> String? {
        guard let data = smallJPEG(source) else { return nil }
        let name = "\(key)-p\(page).jpg"
        do { try data.write(to: folder.appendingPathComponent(name), options: .atomic) } catch { return nil }
        cache.removeObject(forKey: name as NSString)
        Community.shared.pageImageChanged(name)
        return name
    }

    /// 0.67: hasta 200 KB por imagen, para que el servidor de todos no se llene. Primero baja la calidad y, si no
    /// alcanza, el tamaño (los globos se siguen leyendo).
    static func smallJPEG(_ source: UIImage) -> Data? {
        var last: Data?
        for width: CGFloat in [900, 800, 700] {
            let image = MarvelBookmarks.shrink(source, maxWidth: width)
            for quality: CGFloat in [0.65, 0.55, 0.45, 0.38] {
                last = image.jpegData(compressionQuality: quality)
                if let last, last.count <= 200_000 { return last }
            }
        }
        guard let last, last.count <= 400_000 else { return nil }
        return last
    }

    /// Ya no se usan: se borran del iPhone y de la comunidad.
    static func forget(_ names: [String]) {
        guard !names.isEmpty else { return }
        for name in names {
            try? FileManager.default.removeItem(at: folder.appendingPathComponent(name))
            cache.removeObject(forKey: name as NSString)
        }
        Task { await Community.shared.deletePageImages(names) }
    }

    // Las de tus amigos.
    private static func friendFile(_ path: String) -> URL {
        friendsFolder.appendingPathComponent(path.replacingOccurrences(of: "/", with: "_"))
    }

    static func cached(_ path: String) -> UIImage? {
        if let image = cache.object(forKey: path as NSString) { return image }
        guard let data = try? Data(contentsOf: friendFile(path)), let image = UIImage(data: data) else { return nil }
        cache.setObject(image, forKey: path as NSString)
        return image
    }

    static func store(_ path: String, data: Data, image: UIImage) {
        cache.setObject(image, forKey: path as NSString)
        try? data.write(to: friendFile(path), options: .atomic)
    }
}

/// Imagen compartida de una página (tuya o de un amigo).
struct SharedPageImage: View {
    let source: String
    /// `.fill` en las miniaturas; `.fit` para verla entera.
    var contentMode: ContentMode = .fill
    /// Avisa el tamaño de la imagen cuando carga.
    var onSize: ((CGSize) -> Void)?
    @State private var image: UIImage?
    @State private var failed = false

    var body: some View {
        ZStack {
            contentMode == .fill ? Theme.chip : Color.black
            if let image {
                Image(uiImage: image).resizable().aspectRatio(contentMode: contentMode)
            } else if failed {
                Image(systemName: "photo").foregroundStyle(Theme.ink2)
            } else {
                ProgressView().controlSize(.small)
            }
        }
        .clipped()
        .task(id: source) {
            image = await SharedPages.image(source)
            failed = image == nil
            if let image { onSize?(image.size) }
        }
    }
}

/// Abre el lector de tus archivos en una página (lo pone App.swift).
@MainActor
enum PageLink {
    static var openAt: ((LocalComic, Int) -> Void)?
}

/// Una página de tu archivo, cargada en segundo plano.
struct LocalPageImage: View {
    let comic: LocalComic
    let page: Int
    var maxWidth: CGFloat = 200
    @State private var image: UIImage?

    var body: some View {
        ZStack {
            Theme.chip
            if let image {
                Image(uiImage: image).resizable().scaledToFill()
            } else {
                ProgressView().controlSize(.small)
            }
        }
        .clipped()
        .task(id: "\(comic.id)-\(page)") { image = await PageThumbs.image(comic, page: page, maxWidth: maxWidth) }
    }
}

// MARK: - Comentar una página (desde el lector)

struct PageNoteSheet: View {
    let comic: LocalComic
    let page: Int
    let pageCount: Int
    @Environment(\.dismiss) private var dismiss
    @State private var note = ""
    @State private var spoiler = false
    @State private var share = true
    @State private var shareImage = true
    @State private var saving = false
    private var template: RealLibrary.Entry? { RealLibrary.makeEntry(comic) }
    private var library: LocalLibrary { LocalLibrary.shared }

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    HStack(alignment: .top, spacing: 14) {
                        LocalPageImage(comic: comic, page: page, maxWidth: 400)
                            .frame(width: 110, height: 165)
                            .clipShape(RoundedRectangle(cornerRadius: 8))
                        VStack(alignment: .leading, spacing: 4) {
                            Text(comic.displayTitle).font(.headline).foregroundStyle(Theme.ink)
                            Text("Página \(page + 1) de \(pageCount)").font(.subheadline).foregroundStyle(Theme.ink2)
                        }
                    }
                    .listRowBackground(Color.clear)
                }
                Section("Tu nota") {
                    TextField("¿Qué te pareció esta página?", text: $note, axis: .vertical)
                        .lineLimit(3...8)
                    Toggle(isOn: $spoiler) { Label("Tiene spoilers", systemImage: "eye.slash") }
                        .tint(Theme.magenta)
                }
                if template != nil {
                    Section {
                        Toggle("Sumarla a mi comentario", isOn: $share).tint(Theme.magenta)
                        if share {
                            Toggle("Mandar la imagen de la página", isOn: $shareImage).tint(Theme.magenta)
                        }
                    } footer: {
                        Text("La imagen va achicada y la ven solo tus amigos de la comunidad. Sin imagen, ven el número de página y tu nota (y si tienen este cómic, la página en su propia copia).")
                    }
                } else {
                    Section {
                        Text("Queda guardada en tus marcadores. Para sumarla a tu comentario, este cómic necesita su ficha de Comic Vine.")
                            .font(.footnote).foregroundStyle(Theme.ink2)
                    }
                }
                if library.item(comic.id)?.bookmarks?.contains(page) == true {
                    Section {
                        Button("Quitar el marcador", role: .destructive) {
                            library.toggleBookmark(page, for: comic.id)
                            if let template { RealLibrary.shared.removePage(page, for: template) }
                            dismiss()
                        }
                    }
                }
            }
            .navigationTitle("Comentar esta página")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Cancelar") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) {
                    if saving { ProgressView() } else { Button("Guardar") { save() } }
                }
            }
            .onAppear {
                let existing = template.flatMap { t in RealLibrary.shared.entry(t.key)?.pages?.first { $0.page == page } }
                note = library.item(comic.id)?.pageNotes?[String(page)] ?? existing?.note ?? ""
                spoiler = existing?.spoiler ?? false
                share = template != nil && (existing != nil || Community.shared.isLoggedIn)
                shareImage = existing == nil || existing?.image != nil
            }
        }
    }

    private func save() {
        library.setPageNote(note, page: page, for: comic.id)
        guard let template else { dismiss(); return }
        guard share else {
            RealLibrary.shared.removePage(page, for: template)
            dismiss()
            return
        }
        saving = true
        Task {
            let clean = note.trimmingCharacters(in: .whitespacesAndNewlines)
            let image = shareImage ? await SharedPages.prepare(comic, page: page, key: template.key) : nil
            RealLibrary.shared.setPage(PageRef(page: page, total: pageCount, note: clean.isEmpty ? nil : String(clean.prefix(500)),
                                               spoiler: spoiler ? true : nil, image: image), for: template)
            dismiss()
        }
    }
}

// MARK: - Elegir páginas marcadas (al escribir tu comentario)

struct MarkedPagesPicker: View {
    let comic: LocalComic
    @Binding var selected: [PageRef]

    var body: some View {
        let marks = LocalLibrary.shared.item(comic.id)?.bookmarks ?? []
        VStack(alignment: .leading, spacing: 8) {
            Text("Páginas marcadas")
                .font(.subheadline.weight(.bold))
                .foregroundStyle(Theme.ink)
            if marks.isEmpty {
                Text("No marcaste páginas de este cómic. En el lector, tocá el marcador (o mantenelo apretado para escribir una nota).")
                    .font(.caption).foregroundStyle(Theme.ink2)
            } else {
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 10) {
                        ForEach(marks, id: \.self) { page in
                            let on = selected.contains { $0.page == page }
                            Button {
                                toggle(page)
                            } label: {
                                VStack(spacing: 4) {
                                    LocalPageImage(comic: comic, page: page)
                                        .frame(width: 64, height: 96)
                                        .clipShape(RoundedRectangle(cornerRadius: 6))
                                        .overlay(RoundedRectangle(cornerRadius: 6)
                                            .strokeBorder(on ? Theme.magenta : Theme.line, lineWidth: on ? 3 : 1))
                                        .overlay(alignment: .topTrailing) {
                                            Image(systemName: on ? "checkmark.circle.fill" : "circle")
                                                .font(.system(size: 18, weight: .bold))
                                                .foregroundStyle(on ? Theme.magenta : .white)
                                                .shadow(radius: 2)
                                                .padding(3)
                                        }
                                    Text("Pág. \(page + 1)").font(.caption2).foregroundStyle(Theme.ink2)
                                }
                            }
                            .buttonStyle(.plain)
                            .accessibilityLabel("Página \(page + 1)")
                            .accessibilityAddTraits(on ? .isSelected : [])
                        }
                    }
                    .padding(.vertical, 2)
                }
                Text("Tocá las que quieras sumar a tu comentario.")
                    .font(.caption).foregroundStyle(Theme.ink2)
            }
        }
    }

    private func toggle(_ page: Int) {
        if selected.contains(where: { $0.page == page }) {
            selected.removeAll { $0.page == page }
        } else {
            let note = LocalLibrary.shared.item(comic.id)?.pageNotes?[String(page)]
            selected.append(PageRef(page: page, total: comic.pageCount, note: note))
        }
    }
}

// MARK: - Páginas de un comentario (tuyo o de un amigo)

struct PageRefsList: View {
    let pages: [PageRef]
    let cvID: Int?
    /// Todo el comentario está tapado por spoiler.
    var hidden = false
    /// Son tus páginas: nunca se tapan (ya sabés qué dicen).
    var mine = false
    @State private var shown: Set<Int> = []
    @State private var viewing: ViewedPage?
    @State private var viewingMarvel: MarvelMarkRef?
    /// Tamaño de las capturas de Marvel ya cargadas, para mostrarlas con su forma.
    @State private var sizes: [Int: CGSize] = [:]

    private func thumbSize(_ ref: PageRef) -> CGSize {
        guard ref.isMarvel else { return CGSize(width: 60, height: 90) }
        var size = sizes[ref.page]
        if size == nil, ref.image == nil, mine, let cvID {
            size = MarvelBookmarks.shared.image(cvID: cvID, n: ref.page - MarvelBookmarks.pageBase)?.size
        }
        return CaptureShape.size(size, maxWidth: 130, maxHeight: 90)
    }

    private struct MarvelMarkRef: Identifiable {
        let cvID: Int
        let n: Int
        var id: Int { n }
    }

    private struct ViewedPage: Identifiable {
        let ref: PageRef
        var id: Int { ref.page }
    }

    var body: some View {
        let own = PageThumbs.ownCopy(cvID: cvID)
        VStack(alignment: .leading, spacing: 8) {
            ForEach(pages, id: \.page) { ref in
                let covered = !mine && (hidden || ref.spoiler == true) && !shown.contains(ref.page)
                let thumb = thumbSize(ref)
                Button {
                    if covered {
                        shown.insert(ref.page)
                    } else if ref.image != nil {
                        viewing = ViewedPage(ref: ref)
                    } else if ref.isMarvel, mine, let cvID {
                        viewingMarvel = MarvelMarkRef(cvID: cvID, n: ref.page - MarvelBookmarks.pageBase)
                    } else if let own, !ref.isMarvel {
                        PageLink.openAt?(own, PageThumbs.page(ref, in: own))
                    }
                } label: {
                    HStack(alignment: .top, spacing: 10) {
                        ZStack {
                            if let image = ref.image {
                                SharedPageImage(source: image, onSize: { sizes[ref.page] = $0 })
                            } else if ref.isMarvel, mine, let cvID {
                                MarvelMarkImage(cvID: cvID, n: ref.page - MarvelBookmarks.pageBase)
                            } else if let own, !ref.isMarvel {
                                // Sin imagen compartida: la página de tu propia copia.
                                LocalPageImage(comic: own, page: PageThumbs.page(ref, in: own))
                            } else {
                                Theme.chip
                                Text(ref.isMarvel ? "M" : "\(ref.page + 1)")
                                    .font(.title3.weight(.heavy))
                                    .foregroundStyle(Theme.ink2)
                            }
                        }
                        .blur(radius: covered ? 14 : 0)
                        .frame(width: thumb.width, height: thumb.height)
                        .clipShape(RoundedRectangle(cornerRadius: 6))
                        VStack(alignment: .leading, spacing: 2) {
                            Label(ref.label, systemImage: "bookmark.fill")
                                .font(.caption.weight(.bold))
                                .foregroundStyle(Theme.magenta)
                            if covered {
                                Text("Tiene spoilers · tocá para ver")
                                    .font(.caption).foregroundStyle(Theme.ink2)
                            } else {
                                if let note = ref.note, !note.isEmpty {
                                    Text(note).font(.subheadline).foregroundStyle(Theme.ink)
                                        .multilineTextAlignment(.leading)
                                }
                                Text(ref.image != nil || (ref.isMarvel && mine) ? "Tocá para verla grande"
                                     : own != nil && !ref.isMarvel ? "Tocá para abrirla en tu copia" : "Sin imagen")
                                    .font(.caption2).foregroundStyle(Theme.ink2)
                            }
                        }
                        Spacer(minLength: 0)
                    }
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .contextMenu {
                    if let own, !covered, !ref.isMarvel {
                        Button("Abrir en mi copia", systemImage: "book") {
                            PageLink.openAt?(own, PageThumbs.page(ref, in: own))
                        }
                    }
                }
            }
        }
        .fullScreenCover(item: $viewing) { item in
            if let image = item.ref.image { PageViewer(source: image) }
        }
        .fullScreenCover(item: $viewingMarvel) { item in MarvelMarkViewer(cvID: item.cvID, n: item.n) }
    }
}

/// Una página comentada: la foto entera, del tamaño de la pantalla, sobre negro. Tocar (o la X) cierra.
private struct PageViewer: View {
    let source: String
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        ZStack(alignment: .topTrailing) {
            Color.black.ignoresSafeArea()
            SharedPageImage(source: source, contentMode: .fit)
                .frame(maxWidth: .infinity, maxHeight: .infinity)
                .contentShape(Rectangle())
                .onTapGesture { dismiss() }
            Button { dismiss() } label: {
                Image(systemName: "xmark")
                    .font(.headline.weight(.bold))
                    .foregroundStyle(.white)
                    .frame(width: 44, height: 44)
                    .background(.black.opacity(0.5), in: Circle())
            }
            .padding(12)
            .accessibilityLabel("Cerrar")
        }
        .statusBarHidden()
    }
}
