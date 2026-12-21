import SwiftUI
import PhotosUI
import UIKit

// Foto de perfil de la comunidad (0.58). En `profiles.avatar` (8 letras como mucho) va:
// - un emoji o nada (la inicial), como antes;
// - "p:CODIGO": una foto tuya (galería o cámara), subida a Storage en "paginas/TUID/perfil-CODIGO.jpg".
//   La ven solo vos y tus amigos mutuos (las mismas reglas que las páginas comentadas);
// - "c:ID": un personaje de Comic Vine. No se sube ninguna imagen: cada teléfono carga la de Comic Vine
//   al verla (como las portadas), así que no se copia nada con derechos de autor.

enum ProfilePhoto {
    /// Lo que se guarda en `avatar`: los códigos "p:" y "c:" enteros; un emoji, como mucho 2 letras.
    static func clean(_ avatar: String) -> String {
        let text = avatar.trimmingCharacters(in: .whitespaces)
        if text.hasPrefix("p:") || text.hasPrefix("c:") { return String(text.prefix(8)) }
        return String(text.prefix(2))
    }

    static func heroCode(_ id: Int) -> String? { id > 0 && id < 1_000_000 ? "c:\(id)" : nil }

    /// La foto recortada al medio en un cuadrado de 512 px, en JPG.
    static func squareJPEG(_ image: UIImage) -> Data? {
        let size = image.size
        guard size.width > 0, size.height > 0 else { return nil }
        let side = min(size.width, size.height)
        let target = CGSize(width: 512, height: 512)
        let scale = target.width / side
        let drawSize = CGSize(width: size.width * scale, height: size.height * scale)
        let origin = CGPoint(x: (target.width - drawSize.width) / 2, y: (target.height - drawSize.height) / 2)
        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        let square = UIGraphicsImageRenderer(size: target, format: format).image { _ in
            image.draw(in: CGRect(origin: origin, size: drawSize))
        }
        return square.jpegData(compressionQuality: 0.8)
    }

    /// La foto de un perfil (subida o de un héroe), si tiene.
    @MainActor
    static func image(for profile: CommunityProfile?) async -> UIImage? {
        guard let profile else { return nil }
        if let path = profile.photoPath { return await Community.shared.pageImage(path) }
        if let hero = profile.heroID, let url = await HeroImages.url(hero) { return await CoverLoader.shared.image(for: url) }
        return nil
    }
}

extension CommunityProfile {
    /// "TUID/perfil-CODIGO.jpg" si tiene una foto subida.
    var photoPath: String? {
        guard let avatar, avatar.hasPrefix("p:"), avatar.count > 2, !id.isEmpty else { return nil }
        return "\(id)/perfil-\(avatar.dropFirst(2)).jpg"
    }

    /// El personaje de Comic Vine que eligió como foto.
    var heroID: Int? {
        guard let avatar, avatar.hasPrefix("c:") else { return nil }
        return Int(avatar.dropFirst(2))
    }
}

/// Link de la imagen de cada personaje (se pide a Comic Vine una vez y queda guardado en el teléfono).
@MainActor
enum HeroImages {
    private static let key = "community.heroImages"
    private static var saved: [String: String] = UserDefaults.standard.dictionary(forKey: key) as? [String: String] ?? [:]
    private static var loading: [Int: Task<URL?, Never>] = [:]

    static func remember(_ id: Int, url: URL?) {
        guard let url else { return }
        saved[String(id)] = url.absoluteString
        UserDefaults.standard.set(saved, forKey: key)
    }

    static func url(_ id: Int) async -> URL? {
        if let text = saved[String(id)] { return URL(string: text) }
        if let running = loading[id] { return await running.value }
        guard !ComicVineKey.current.isEmpty else { return nil }
        let task = Task<URL?, Never> {
            let item = try? await ComicVineKey.client.characters(ids: [id]).first
            return item?.image?.medium ?? item?.image?.small
        }
        loading[id] = task
        let url = await task.value
        loading[id] = nil
        remember(id, url: url)
        return url
    }
}

// MARK: - Elegir un héroe

struct HeroPickerSheet: View {
    let onPick: (Int, URL?) -> Void
    @Environment(\.dismiss) private var dismiss
    @State private var query = ""
    @State private var results: [CVSearchItem] = []
    @State private var searching = false
    @State private var failed = false

    private var favorites: [FavoriteItem] { ProfileFavorites.shared.items.filter { $0.kind == .character } }

    var body: some View {
        NavigationStack {
            List {
                if query.trimmingCharacters(in: .whitespaces).isEmpty {
                    if favorites.isEmpty {
                        Text("Buscá un personaje por su nombre (en inglés, como en Comic Vine: Spider-Man, Batman, Storm…).")
                            .font(.footnote).foregroundStyle(Theme.ink2)
                    } else {
                        Section("Tus personajes favoritos") {
                            ForEach(favorites) { item in
                                row(id: item.cvID, name: item.name, image: item.image.flatMap { URL(string: $0) }, detail: nil)
                            }
                        }
                    }
                } else if searching && results.isEmpty {
                    HStack { Spacer(); ProgressView(); Spacer() }
                } else if failed {
                    Text("No se pudo buscar. Revisá tu clave de Comic Vine (Perfil → ⚙︎ → Cuentas).")
                        .font(.footnote).foregroundStyle(Theme.ink2)
                } else if results.isEmpty {
                    Text("No encontré personajes con ese nombre.").font(.footnote).foregroundStyle(Theme.ink2)
                } else {
                    Section {
                        ForEach(results, id: \.id) { item in
                            row(id: item.id, name: item.name ?? "Personaje", image: item.image?.medium ?? item.image?.small,
                                detail: item.publisher?.name)
                        }
                    } footer: {
                        Text("Imágenes: Comic Vine. Pertenecen a sus editoriales.")
                    }
                }
            }
            .searchable(text: $query, placement: .navigationBarDrawer(displayMode: .always), prompt: "Buscar un personaje")
            .task(id: query) { await search() }
            .navigationTitle("Elegí un héroe")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Cancelar") { dismiss() } }
            }
        }
    }

    private func row(id: Int, name: String, image: URL?, detail: String?) -> some View {
        Button {
            onPick(id, image)
            dismiss()
        } label: {
            HStack(spacing: 12) {
                RemoteCircle(url: image, name: name).frame(width: 48, height: 48)
                VStack(alignment: .leading, spacing: 2) {
                    Text(name).font(.body.weight(.semibold)).foregroundStyle(Theme.ink)
                    if let detail { Text(detail).font(.caption).foregroundStyle(Theme.ink2) }
                }
                Spacer()
            }
        }
    }

    @MainActor
    private func search() async {
        let text = query.trimmingCharacters(in: .whitespaces)
        guard text.count >= 3 else { results = []; failed = false; return }
        try? await Task.sleep(nanoseconds: 700_000_000)
        guard !Task.isCancelled else { return }
        searching = true
        failed = false
        do {
            results = try await ComicVineKey.client.searchPage(text, resource: "character", page: 1).results
        } catch {
            if !Task.isCancelled { failed = true; results = [] }
        }
        searching = false
    }
}

// MARK: - Sacar una foto con la cámara

struct CameraPicker: UIViewControllerRepresentable {
    let onImage: (UIImage) -> Void
    @Environment(\.dismiss) private var dismiss

    static var isAvailable: Bool { UIImagePickerController.isSourceTypeAvailable(.camera) }

    func makeUIViewController(context: Context) -> UIImagePickerController {
        let picker = UIImagePickerController()
        picker.sourceType = .camera
        picker.cameraDevice = .front
        picker.allowsEditing = true
        picker.delegate = context.coordinator
        return picker
    }

    func updateUIViewController(_ controller: UIImagePickerController, context: Context) {}

    func makeCoordinator() -> Coordinator { Coordinator(self) }

    final class Coordinator: NSObject, UIImagePickerControllerDelegate, UINavigationControllerDelegate {
        let parent: CameraPicker
        init(_ parent: CameraPicker) { self.parent = parent }

        func imagePickerController(_ picker: UIImagePickerController,
                                   didFinishPickingMediaWithInfo info: [UIImagePickerController.InfoKey: Any]) {
            if let image = (info[.editedImage] ?? info[.originalImage]) as? UIImage { parent.onImage(image) }
            parent.dismiss()
        }

        func imagePickerControllerDidCancel(_ picker: UIImagePickerController) { parent.dismiss() }
    }
}
