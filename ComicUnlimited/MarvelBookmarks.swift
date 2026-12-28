import SwiftUI
import WebKit

// Páginas guardadas en el lector de Marvel Comics (0.58), como el marcador de nuestro lector:
// el marcador saca una captura de lo que se ve en el lector (Marvel Comics permite capturas de pantalla
// desde su actualización; lo pidió el dueño). Queda guardada solo en el iPhone y sirve para sumarla a tu
// comentario de ese número. Si la mandás con el comentario, va achicada a la comunidad y la ven solo vos
// y tus amigos mutuos (las mismas reglas que las páginas de tus archivos, PageComments.swift).
// No se lee nada de la página de Marvel: es una foto de la pantalla.

@MainActor
@Observable
final class MarvelBookmarks {
    static let shared = MarvelBookmarks()

    /// En el comentario, una captura de Marvel va como página `pageBase + n` (con total 0),
    /// para no mezclarse con las páginas de tu archivo del mismo número.
    nonisolated static let pageBase = 10_000

    struct Mark: Codable, Hashable, Identifiable {
        /// 1, 2, 3… dentro de ese número.
        var n: Int
        var note: String?
        var spoiler: Bool?
        var date: TimeInterval
        var id: Int { n }
        var page: Int { MarvelBookmarks.pageBase + n }
    }

    /// Código de Comic Vine (como texto) → páginas guardadas.
    private(set) var marks: [String: [Mark]] = [:]

    private static var file: URL {
        FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
            .appendingPathComponent("marvel-marcadores.json")
    }

    private static var folder: URL {
        let base = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
            .appendingPathComponent("marcadores-marvel", isDirectory: true)
        try? FileManager.default.createDirectory(at: base, withIntermediateDirectories: true)
        return base
    }

    private init() {
        if let data = try? Data(contentsOf: Self.file),
           let saved = try? JSONDecoder().decode([String: [Mark]].self, from: data) {
            marks = saved
        }
        cleanOldOnes()
    }

    /// Las capturas de antes de la 0.61 guardaban la pantalla entera: se recortan una sola vez.
    private func cleanOldOnes() {
        let key = "marvel.marksTrimmed"
        guard !UserDefaults.standard.bool(forKey: key) else { return }
        UserDefaults.standard.set(true, forKey: key)
        let files = marks.flatMap { cv, list in list.map { Self.folder.appendingPathComponent("\(cv)-\($0.n).jpg") } }
        guard !files.isEmpty else { return }
        Task.detached(priority: .utility) {
            for file in files {
                guard let data = try? Data(contentsOf: file), let image = UIImage(data: data) else { continue }
                let clean = CaptureTrim.clean(image, tolerance: CaptureTrim.saved)
                guard clean !== image, let small = clean.jpegData(compressionQuality: 0.85) else { continue }
                try? small.write(to: file, options: .atomic)
            }
        }
    }

    func list(_ cvID: Int) -> [Mark] { marks[String(cvID)] ?? [] }

    func mark(_ n: Int, cvID: Int) -> Mark? { list(cvID).first { $0.n == n } }

    private func imageURL(cvID: Int, n: Int) -> URL { Self.folder.appendingPathComponent("\(cvID)-\(n).jpg") }

    func image(cvID: Int, n: Int) -> UIImage? {
        guard let data = try? Data(contentsOf: imageURL(cvID: cvID, n: n)) else { return nil }
        return UIImage(data: data)
    }

    /// Guarda una captura nueva (solo el dibujo, sin las franjas de alrededor; de 1000 px de ancho como mucho)
    /// y devuelve su marcador.
    func add(_ image: UIImage, cvID: Int) -> Mark? {
        let small = Self.shrink(CaptureTrim.clean(image), maxWidth: 1000)
        guard let data = small.jpegData(compressionQuality: 0.8) else { return nil }
        let n = (list(cvID).map(\.n).max() ?? 0) + 1
        do { try data.write(to: imageURL(cvID: cvID, n: n), options: .atomic) } catch { return nil }
        let mark = Mark(n: n, note: nil, spoiler: nil, date: Date().timeIntervalSince1970)
        marks[String(cvID), default: []].append(mark)
        save()
        return mark
    }

    func update(_ mark: Mark, cvID: Int) {
        guard let index = marks[String(cvID)]?.firstIndex(where: { $0.n == mark.n }) else { return }
        marks[String(cvID)]?[index] = mark
        save()
    }

    func remove(_ n: Int, cvID: Int) {
        marks[String(cvID)]?.removeAll { $0.n == n }
        if marks[String(cvID)]?.isEmpty == true { marks[String(cvID)] = nil }
        try? FileManager.default.removeItem(at: imageURL(cvID: cvID, n: n))
        save()
    }

    private func save() {
        if let data = try? JSONEncoder().encode(marks) { try? data.write(to: Self.file, options: .atomic) }
    }

    static func shrink(_ image: UIImage, maxWidth: CGFloat) -> UIImage {
        let pixels = image.size.width * image.scale
        guard pixels > maxWidth, image.size.width > 0 else { return image }
        let size = CGSize(width: maxWidth, height: (image.size.height * maxWidth / image.size.width).rounded())
        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        return UIGraphicsImageRenderer(size: size, format: format).image { _ in
            image.draw(in: CGRect(origin: .zero, size: size))
        }
    }
}

extension PageRef {
    /// Una captura del lector de Marvel Comics (no una página de tu archivo).
    var isMarvel: Bool { total == 0 && page >= MarvelBookmarks.pageBase }
    /// "Página 12" o "Captura 2 de Marvel".
    var label: String { isMarvel ? "Captura \(page - MarvelBookmarks.pageBase) de Marvel" : "Página \(page + 1)" }
}

/// Miniatura de una captura con su propia forma (una viñeta ancha se ve ancha), sin cortarla.
enum CaptureShape {
    static func size(_ image: CGSize?, maxWidth: CGFloat, maxHeight: CGFloat) -> CGSize {
        guard let image, image.width > 0, image.height > 0 else { return CGSize(width: maxHeight * 2 / 3, height: maxHeight) }
        let factor = min(maxWidth / image.width, maxHeight / image.height)
        return CGSize(width: max(image.width * factor, 30), height: max(image.height * factor, 30))
    }
}

/// La captura guardada de una página de Marvel.
struct MarvelMarkImage: View {
    let cvID: Int
    let n: Int
    var contentMode: ContentMode = .fill

    var body: some View {
        ZStack {
            contentMode == .fill ? Theme.chip : Color.black
            if let image = MarvelBookmarks.shared.image(cvID: cvID, n: n) {
                Image(uiImage: image).resizable().aspectRatio(contentMode: contentMode)
            } else {
                Image(systemName: "photo").foregroundStyle(Theme.ink2)
            }
        }
        .clipped()
    }
}

// MARK: - Guardar o editar una página de Marvel

struct MarvelMarkSheet: View {
    let cvID: Int
    let n: Int
    let template: RealLibrary.Entry
    @Environment(\.dismiss) private var dismiss
    @State private var note = ""
    @State private var spoiler = false
    @State private var share = true
    @State private var shareImage = true
    @State private var saving = false
    @State private var viewing = false
    private var bookmarks: MarvelBookmarks { .shared }

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    HStack(alignment: .top, spacing: 14) {
                        Button { viewing = true } label: {
                            let shape = CaptureShape.size(bookmarks.image(cvID: cvID, n: n)?.size, maxWidth: 140, maxHeight: 165)
                            MarvelMarkImage(cvID: cvID, n: n)
                                .frame(width: shape.width, height: shape.height)
                                .clipShape(RoundedRectangle(cornerRadius: 8))
                        }
                        .buttonStyle(.plain)
                        .accessibilityLabel("Ver la captura grande")
                        VStack(alignment: .leading, spacing: 4) {
                            Text(template.title).font(.headline).foregroundStyle(Theme.ink)
                            Text("Captura \(n) de Marvel Comics").font(.subheadline).foregroundStyle(Theme.ink2)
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
                Section {
                    Toggle("Sumarla a mi comentario", isOn: $share).tint(Theme.magenta)
                    if share {
                        Toggle("Mandar la imagen de la página", isOn: $shareImage).tint(Theme.magenta)
                    }
                } footer: {
                    Text("Queda guardada solo en tu iPhone. Si la sumás con la imagen, va achicada y la ven solo tus amigos de la comunidad.")
                }
                Section {
                    Button("Borrar esta página guardada", role: .destructive) {
                        RealLibrary.shared.removePage(MarvelBookmarks.pageBase + n, for: template)
                        bookmarks.remove(n, cvID: cvID)
                        dismiss()
                    }
                }
            }
            .navigationTitle("Página guardada")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Cancelar") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) {
                    if saving { ProgressView() } else { Button("Guardar") { save() } }
                }
            }
            .fullScreenCover(isPresented: $viewing) { MarvelMarkViewer(cvID: cvID, n: n) }
            .onAppear {
                let page = MarvelBookmarks.pageBase + n
                let existing = RealLibrary.shared.entry(template.key)?.pages?.first { $0.page == page }
                let mark = bookmarks.mark(n, cvID: cvID)
                note = mark?.note ?? existing?.note ?? ""
                spoiler = mark?.spoiler ?? existing?.spoiler ?? false
                share = existing != nil || Community.shared.isLoggedIn
                shareImage = existing == nil || existing?.image != nil
            }
        }
    }

    private func save() {
        let clean = String(note.trimmingCharacters(in: .whitespacesAndNewlines).prefix(500))
        if var mark = bookmarks.mark(n, cvID: cvID) {
            mark.note = clean.isEmpty ? nil : clean
            mark.spoiler = spoiler ? true : nil
            bookmarks.update(mark, cvID: cvID)
        }
        let page = MarvelBookmarks.pageBase + n
        guard share else {
            RealLibrary.shared.removePage(page, for: template)
            dismiss()
            return
        }
        saving = true
        Task {
            var image: String?
            if shareImage, let capture = bookmarks.image(cvID: cvID, n: n) {
                image = await SharedPages.prepare(capture, page: page, key: template.key)
            }
            RealLibrary.shared.setPage(PageRef(page: page, total: 0, note: clean.isEmpty ? nil : clean,
                                               spoiler: spoiler ? true : nil, image: image), for: template)
            dismiss()
        }
    }
}

/// Todas las páginas guardadas de este número (desde ⋯ en el lector de Marvel).
struct MarvelMarksList: View {
    let cvID: Int
    let template: RealLibrary.Entry
    @Environment(\.dismiss) private var dismiss
    @State private var editing: Int?

    var body: some View {
        let marks = MarvelBookmarks.shared.list(cvID)
        let shared = Set((RealLibrary.shared.entry(template.key)?.pages ?? []).map(\.page))
        NavigationStack {
            ScrollView {
                if marks.isEmpty {
                    Text("Todavía no guardaste páginas de este cómic. En el lector, tocá el marcador de arriba.")
                        .font(.subheadline).foregroundStyle(Theme.ink2)
                        .padding(24)
                } else {
                    LazyVGrid(columns: [GridItem(.adaptive(minimum: 100), spacing: 12)], spacing: 14) {
                        ForEach(marks) { mark in
                            Button { editing = mark.n } label: {
                                VStack(alignment: .leading, spacing: 4) {
                                    MarvelMarkImage(cvID: cvID, n: mark.n)
                                        .aspectRatio(2.0 / 3.0, contentMode: .fit)
                                        .clipShape(RoundedRectangle(cornerRadius: 8))
                                    Text("Captura \(mark.n)").font(.caption.weight(.bold)).foregroundStyle(Theme.ink)
                                    if shared.contains(mark.page) {
                                        Label("En tu comentario", systemImage: "text.bubble")
                                            .font(.caption2).foregroundStyle(Theme.magenta)
                                    }
                                    if let note = mark.note {
                                        Text(note).font(.caption2).foregroundStyle(Theme.ink2).lineLimit(2)
                                    }
                                }
                            }
                            .buttonStyle(.plain)
                        }
                    }
                    .padding(16)
                }
            }
            .background(Theme.paper)
            .navigationTitle("Páginas guardadas")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) { Button("Listo") { dismiss() } }
            }
            .sheet(item: Binding(get: { editing.map(EditingMark.init) }, set: { editing = $0?.id })) { item in
                MarvelMarkSheet(cvID: cvID, n: item.id, template: template)
            }
        }
    }

    private struct EditingMark: Identifiable { let id: Int }
}

/// Una captura entera sobre negro. Tocar (o la X) cierra.
struct MarvelMarkViewer: View {
    let cvID: Int
    let n: Int
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        ZStack(alignment: .topTrailing) {
            Color.black.ignoresSafeArea()
            MarvelMarkImage(cvID: cvID, n: n, contentMode: .fit)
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

// MARK: - Elegir capturas de Marvel (al escribir tu comentario)

struct MarvelMarksPicker: View {
    let cvID: Int
    @Binding var selected: [PageRef]

    var body: some View {
        let marks = MarvelBookmarks.shared.list(cvID)
        VStack(alignment: .leading, spacing: 8) {
            Text("Páginas guardadas en Marvel Comics")
                .font(.subheadline.weight(.bold))
                .foregroundStyle(Theme.ink)
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 10) {
                    ForEach(marks) { mark in
                        let on = selected.contains { $0.page == mark.page }
                        Button {
                            if on {
                                selected.removeAll { $0.page == mark.page }
                            } else {
                                selected.append(PageRef(page: mark.page, total: 0, note: mark.note, spoiler: mark.spoiler))
                            }
                        } label: {
                            VStack(spacing: 4) {
                                MarvelMarkImage(cvID: cvID, n: mark.n)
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
                                Text("Captura \(mark.n)").font(.caption2).foregroundStyle(Theme.ink2)
                            }
                        }
                        .buttonStyle(.plain)
                        .accessibilityLabel("Captura \(mark.n)")
                        .accessibilityAddTraits(on ? .isSelected : [])
                    }
                }
                .padding(.vertical, 2)
            }
        }
    }
}

// MARK: - Sacar la captura del lector

extension WKWebView {
    /// Una foto de lo que se ve (sin nuestros botones, que van por encima).
    func captureVisible(_ done: @escaping @MainActor (UIImage?) -> Void) {
        takeSnapshot(with: nil) { image, _ in
            Task { @MainActor in done(image) }
        }
    }
}
