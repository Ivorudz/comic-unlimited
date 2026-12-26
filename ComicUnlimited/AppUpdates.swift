import SwiftUI
import UIKit

// MARK: - Aviso de versión nueva
//
// Mira en GitHub (las Releases del proyecto, que es público: no hace falta clave ni cuenta)
// si hay una versión más nueva que la instalada. Como mucho una vez cada 6 horas.
// Se compara el número de compilación (CFBundleVersion = número de corrida de GitHub Actions).
// Solo avisan las versiones armadas desde la rama main (las de prueba de otras ramas no).
// No se instala nada solo: el aviso ofrece copiar el link para LiveContainer o bajarlo con Safari.

@MainActor @Observable
final class AppUpdates {
    static let shared = AppUpdates()

    struct Release: Codable, Equatable, Identifiable {
        let version: String
        let build: Int
        let notes: String
        let ipaURL: String
        let pageURL: String
        var id: Int { build }
    }

    private static let latestURL = URL(string: "https://api.github.com/repos/ivorudz/comic-unlimited/releases/latest")!
    private static let savedKey = "updates.latest"
    private static let checkedKey = "updates.lastCheck"
    private static let dismissedKey = "updates.dismissed"

    /// La última versión que se vio en GitHub (queda guardada para avisar aunque no haya internet).
    private(set) var latest: Release?
    private(set) var checking = false
    private(set) var lastError: String?
    /// La versión cuyo aviso de Inicio se cerró con la X (vuelve a avisar con la siguiente).
    private(set) var dismissed: Int

    static var currentVersion: String {
        Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String ?? "?"
    }
    static var currentBuild: Int {
        Int(Bundle.main.infoDictionary?["CFBundleVersion"] as? String ?? "") ?? 0
    }

    private init() {
        let defaults = UserDefaults.standard
        dismissed = defaults.integer(forKey: Self.dismissedKey)
        if let data = defaults.data(forKey: Self.savedKey),
           let saved = try? JSONDecoder().decode(Release.self, from: data) {
            latest = saved
        }
    }

    /// La versión nueva, si hay una más nueva que la instalada (una armada sin número de compilación no avisa).
    var available: Release? {
        guard let latest, Self.currentBuild > 1, latest.build > Self.currentBuild else { return nil }
        return latest
    }

    /// El aviso de Inicio (no se muestra si lo cerraste para esa versión).
    var showBanner: Bool {
        guard let available else { return false }
        return available.build != dismissed
    }

    func dismissBanner() {
        guard let available else { return }
        dismissed = available.build
        UserDefaults.standard.set(available.build, forKey: Self.dismissedKey)
    }

    /// Revisa GitHub. Sin `force`, solo si pasaron 6 horas desde la última vez.
    func check(force: Bool = false) async {
        if checking { return }
        let last = UserDefaults.standard.double(forKey: Self.checkedKey)
        if !force, Date().timeIntervalSince1970 - last < 6 * 3600 { return }
        checking = true
        defer { checking = false }
        lastError = nil
        var request = URLRequest(url: Self.latestURL, timeoutInterval: 20)
        request.setValue("application/vnd.github+json", forHTTPHeaderField: "Accept")
        request.setValue("ComicUnlimited", forHTTPHeaderField: "User-Agent")
        do {
            let (data, response) = try await URLSession.shared.data(for: request)
            guard (response as? HTTPURLResponse)?.statusCode == 200 else { throw URLError(.badServerResponse) }
            UserDefaults.standard.set(Date().timeIntervalSince1970, forKey: Self.checkedKey)
            if let release = Self.parse(data) {
                latest = release
                if let encoded = try? JSONEncoder().encode(release) {
                    UserDefaults.standard.set(encoded, forKey: Self.savedKey)
                }
            }
        } catch {
            lastError = "No se pudo revisar ahora. Probá de nuevo más tarde."
        }
    }

    private struct GitHubRelease: Decodable {
        struct Asset: Decodable {
            let name: String
            let browser_download_url: String
        }
        let tag_name: String
        let body: String?
        let html_url: String
        let assets: [Asset]
    }

    /// "v0.56.1.97" → versión 0.56.1, compilación 97.
    nonisolated static func parse(_ data: Data) -> Release? {
        guard let release = try? JSONDecoder().decode(GitHubRelease.self, from: data) else { return nil }
        let body = release.body ?? ""
        // Las versiones de prueba (otras ramas) no avisan.
        guard body.contains("Rama: main") else { return nil }
        var parts = release.tag_name.split(separator: ".")
        guard release.tag_name.hasPrefix("v"), parts.count >= 3, let build = Int(parts.removeLast()) else { return nil }
        let version = String(parts.joined(separator: ".").dropFirst())
        guard let ipa = release.assets.first(where: { $0.name == "ComicUnlimited.ipa" }) else { return nil }
        return Release(version: version, build: build, notes: novedades(body),
                       ipaURL: ipa.browser_download_url, pageURL: release.html_url)
    }

    /// Lo que va después de "## Novedades" en la Release (lo arma GitHub Actions con el historial).
    nonisolated static func novedades(_ body: String) -> String {
        guard let range = body.range(of: "## Novedades") else { return "" }
        return body[range.upperBound...].trimmingCharacters(in: .whitespacesAndNewlines)
    }
}

// MARK: - Aviso en Inicio

struct UpdateBanner: View {
    let release: AppUpdates.Release
    let onOpen: () -> Void

    var body: some View {
        HStack(spacing: 12) {
            Button(action: onOpen) {
                HStack(spacing: 12) {
                    Image(systemName: "arrow.down.app.fill")
                        .font(.title2)
                        .foregroundStyle(Theme.magenta)
                    VStack(alignment: .leading, spacing: 2) {
                        Text("Hay una versión nueva: \(release.version)")
                            .font(.subheadline.weight(.bold))
                            .foregroundStyle(Theme.ink)
                        Text("Tocá para ver qué trae y actualizar")
                            .font(.caption)
                            .foregroundStyle(Theme.ink2)
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                }
            }
            .buttonStyle(.plain)
            Button { withAnimation { AppUpdates.shared.dismissBanner() } } label: {
                Image(systemName: "xmark")
                    .font(.footnote.weight(.bold))
                    .foregroundStyle(Theme.ink2)
                    .frame(width: 44, height: 44)
            }
            .buttonStyle(.plain)
            .accessibilityLabel("Avisarme con la próxima versión")
        }
        .padding(.leading, 14)
        .padding(.vertical, 4)
        .modernCard(cornerRadius: 16)
        .overlay(RoundedRectangle(cornerRadius: 16).strokeBorder(Theme.magenta.opacity(0.35), lineWidth: 1))
    }
}

// MARK: - Fila en Perfil → Configuración

struct AppUpdateRow: View {
    @State private var showing: AppUpdates.Release?
    private var updates: AppUpdates { AppUpdates.shared }

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack {
                VStack(alignment: .leading, spacing: 3) {
                    Text("Versión de la app")
                        .font(.subheadline.weight(.semibold))
                        .foregroundStyle(Theme.ink)
                    Text(statusText)
                        .font(.caption)
                        .foregroundStyle(Theme.ink2)
                        .multilineTextAlignment(.leading)
                }
                Spacer()
                if updates.checking {
                    ProgressView()
                } else if let available = updates.available {
                    Button("Actualizar") { showing = available }
                        .font(.subheadline.weight(.bold))
                        .buttonStyle(.borderedProminent)
                        .tint(Theme.magenta)
                        .foregroundStyle(Theme.onAccent)
                } else {
                    Button("Buscar") { Task { await updates.check(force: true) } }
                        .font(.subheadline.weight(.semibold))
                        .buttonStyle(.bordered)
                }
            }
        }
        .sheet(item: $showing) { UpdateSheet(release: $0) }
    }

    private var statusText: String {
        let mine = "Tenés la \(AppUpdates.currentVersion)" + (AppUpdates.currentBuild > 1 ? " (compilación \(AppUpdates.currentBuild))" : "")
        if let error = updates.lastError { return mine + ". " + error }
        if let available = updates.available { return mine + ". Hay una nueva: \(available.version)." }
        if updates.latest != nil { return mine + ". Es la más nueva." }
        return mine + "."
    }
}

// MARK: - Hoja de la versión nueva

struct UpdateSheet: View {
    let release: AppUpdates.Release
    @Environment(\.dismiss) private var dismiss
    @Environment(\.openURL) private var openURL
    @State private var copied = false
    @State private var settingUp = false

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 18) {
                    VStack(alignment: .leading, spacing: 4) {
                        Text("Cómic Unlimited \(release.version)")
                            .font(.title2.weight(.heavy))
                            .foregroundStyle(Theme.ink)
                        Text("Tenés la \(AppUpdates.currentVersion). Tus cómics, listas y ajustes se quedan como están.")
                            .font(.subheadline)
                            .foregroundStyle(Theme.ink2)
                    }

                    if !release.notes.isEmpty {
                        VStack(alignment: .leading, spacing: 8) {
                            Text("Qué trae")
                                .font(.headline)
                                .foregroundStyle(Theme.ink)
                            ForEach(Array(noteLines.enumerated()), id: \.offset) { _, line in
                                HStack(alignment: .firstTextBaseline, spacing: 8) {
                                    Text("•").foregroundStyle(Theme.magenta)
                                    Text(LocalizedStringKey(line))
                                        .font(.subheadline)
                                        .foregroundStyle(Theme.ink)
                                        .frame(maxWidth: .infinity, alignment: .leading)
                                }
                            }
                        }
                        .padding(14)
                        .modernCard(cornerRadius: 14)
                    }

                    VStack(alignment: .leading, spacing: 10) {
                        Text("Cómo actualizar")
                            .font(.headline)
                            .foregroundStyle(Theme.ink)
                        Text(UpdateShortcut.ready
                             ? "Se abre tu atajo, esta app se cierra y LiveContainer instala la versión nueva. Si pregunta, elegí reemplazar la que ya tenés."
                             : "Con un atajo de la app Atajos, LiveContainer la instala solo. Se arma una sola vez.")
                            .font(.subheadline)
                            .foregroundStyle(Theme.ink)
                            .fixedSize(horizontal: false, vertical: true)

                        Button {
                            if UpdateShortcut.ready { UpdateShortcut.run() } else { settingUp = true }
                        } label: {
                            Label(UpdateShortcut.ready ? "Actualizar ahora" : "Armar el atajo y actualizar", systemImage: "arrow.down.app")
                                .font(.body.weight(.heavy))
                                .foregroundStyle(Theme.onAccent)
                                .frame(maxWidth: .infinity)
                                .padding(13)
                                .background(Theme.magenta, in: RoundedRectangle(cornerRadius: 12))
                        }
                        .buttonStyle(.plain)
                        if UpdateShortcut.ready {
                            Button("Armar el atajo otra vez") { settingUp = true }
                                .font(.subheadline.weight(.semibold))
                                .foregroundStyle(Theme.magenta)
                                .frame(minHeight: 44)
                        }
                    }

                    DisclosureGroup("Otras formas") {
                        VStack(alignment: .leading, spacing: 10) {
                            Text("1. Tocá \"Copiar el link\".\n2. Cerrá esta app y abrí LiveContainer.\n3. Tocá ＋ (arriba a la izquierda) → \"Instalar desde URL\" y pegá el link.\n4. Si pregunta, elegí reemplazar la versión que ya tenés.")
                                .font(.subheadline)
                                .foregroundStyle(Theme.ink)
                                .fixedSize(horizontal: false, vertical: true)

                            Button {
                                UIPasteboard.general.string = release.ipaURL
                                withAnimation { copied = true }
                            } label: {
                                Label(copied ? "Link copiado ✓" : "Copiar el link", systemImage: copied ? "checkmark" : "doc.on.doc")
                                    .font(.body.weight(.semibold))
                                    .foregroundStyle(Theme.ink)
                                    .frame(maxWidth: .infinity)
                                    .padding(13)
                                    .background(Theme.chip, in: RoundedRectangle(cornerRadius: 12))
                            }
                            .buttonStyle(.plain)

                            Button {
                                if let url = URL(string: release.ipaURL) { openURL(url) }
                            } label: {
                                Label("Bajarlo con Safari", systemImage: "safari")
                                    .font(.body.weight(.semibold))
                                    .foregroundStyle(Theme.ink)
                                    .frame(maxWidth: .infinity)
                                    .padding(13)
                                    .background(Theme.chip, in: RoundedRectangle(cornerRadius: 12))
                            }
                            .buttonStyle(.plain)
                            Text("Con Safari: cuando termine de bajar, abrí el archivo y compartilo con LiveContainer, como hacés siempre.")
                                .font(.caption)
                                .foregroundStyle(Theme.ink2)
                        }
                        .padding(.top, 8)
                    }
                    .font(.subheadline.weight(.semibold))
                    .tint(Theme.magenta)
                }
                .padding(18)
            }
            .background { ModernScreenBackground() }
            .navigationTitle("Versión nueva")
            .navigationBarTitleDisplayMode(.inline)
            .sheet(isPresented: $settingUp) { UpdateShortcutSetup() }
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Más tarde") { dismiss() }
                }
            }
        }
    }

    /// Cada "- algo" del historial, sin el guion.
    private var noteLines: [String] {
        release.notes
            .split(separator: "\n")
            .map { $0.trimmingCharacters(in: .whitespaces) }
            .filter { !$0.isEmpty && !$0.hasPrefix("#") }
            .map { $0.hasPrefix("- ") ? String($0.dropFirst(2)) : $0 }
    }
}


// MARK: - Actualizar con un atajo (app Atajos de Apple)

/// LiveContainer instala una app con el link `livecontainer://install?url=…`, pero si ese link se abre desde
/// adentro de una app que corre en LiveContainer, solo avisa "reiniciá LiveContainer". Por eso lo abre un atajo:
/// la app abre el atajo, se cierra sola al quedar atrás, y el atajo (después de esperar 2 segundos) abre el link
/// con LiveContainer ya libre. Las apps no pueden crear atajos: la persona lo arma una vez (`UpdateShortcutSetup`).
enum UpdateShortcut {
    static let name = "Actualizar Comic Unlimited"
    /// Siempre baja la versión más nueva del iPhone (la Release "latest").
    static let installLink = "livecontainer://install?url=https://github.com/ivorudz/comic-unlimited/releases/latest/download/ComicUnlimited.ipa"
    private static let readyKey = "updates.shortcutReady"

    static var ready: Bool {
        get { UserDefaults.standard.bool(forKey: readyKey) }
        set { UserDefaults.standard.set(newValue, forKey: readyKey) }
    }

    private static var closeObserver: NSObjectProtocol?

    /// Abre el atajo y, cuando la app queda atrás, la cierra para que LiveContainer pueda instalar.
    @MainActor static func run() {
        var components = URLComponents()
        components.scheme = "shortcuts"
        components.host = "run-shortcut"
        components.queryItems = [URLQueryItem(name: "name", value: name)]
        guard let url = components.url else { return }
        UIApplication.shared.open(url) { opened in
            guard opened, closeObserver == nil else { return }
            closeObserver = NotificationCenter.default.addObserver(
                forName: UIApplication.didEnterBackgroundNotification, object: nil, queue: .main) { _ in
                // Todo queda guardado en el teléfono; se cierra para que LiveContainer quede libre.
                exit(0)
            }
        }
    }

    /// Abre la app Atajos en un atajo nuevo.
    @MainActor static func openShortcutsApp() {
        if let url = URL(string: "shortcuts://create-shortcut") { UIApplication.shared.open(url) }
    }
}

/// Pasos para armar el atajo una sola vez.
struct UpdateShortcutSetup: View {
    @Environment(\.dismiss) private var dismiss
    @State private var copiedLink = false
    @State private var copiedName = false

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 16) {
                    Text("Las apps no pueden crear atajos solas, así que se arma una vez a mano (2 minutos). Después, \"Actualizar ahora\" lo usa siempre.")
                        .font(.subheadline)
                        .foregroundStyle(Theme.ink2)
                        .fixedSize(horizontal: false, vertical: true)

                    step(1, "Copiá el link (es siempre el mismo: baja la versión más nueva).") {
                        copyButton(copiedLink ? "Link copiado ✓" : "Copiar el link", icon: "link") {
                            UIPasteboard.general.string = UpdateShortcut.installLink
                            copiedLink = true; copiedName = false
                        }
                    }
                    step(2, "Abrí Atajos. Se abre un atajo nuevo.") {
                        copyButton("Abrir Atajos", icon: "square.on.square") { UpdateShortcut.openShortcutsApp() }
                    }
                    step(3, "Tocá \"Agregar acción\", buscá **Esperar** y tocala. Tocá el número y poné **2** segundos.") { EmptyView() }
                    step(4, "Abajo, en la barra de búsqueda, buscá **Abrir URL** y tocala. Tocá \"URL\" y pegá el link.") { EmptyView() }
                    step(5, "Arriba, tocá el nombre del atajo → Cambiar nombre, y poné exactamente:") {
                        VStack(alignment: .leading, spacing: 8) {
                            Text(UpdateShortcut.name)
                                .font(.body.weight(.bold).monospaced())
                                .foregroundStyle(Theme.ink)
                                .textSelection(.enabled)
                            copyButton(copiedName ? "Nombre copiado ✓" : "Copiar el nombre", icon: "textformat") {
                                UIPasteboard.general.string = UpdateShortcut.name
                                copiedName = true; copiedLink = false
                            }
                        }
                    }
                    step(6, "Tocá OK (o Listo) y volvé a esta app.") { EmptyView() }

                    Button {
                        UpdateShortcut.ready = true
                        dismiss()
                        UpdateShortcut.run()
                    } label: {
                        Label("Ya lo armé: actualizar", systemImage: "checkmark.circle.fill")
                            .font(.body.weight(.heavy))
                            .foregroundStyle(Theme.onAccent)
                            .frame(maxWidth: .infinity)
                            .padding(13)
                            .background(Theme.magenta, in: RoundedRectangle(cornerRadius: 12))
                    }
                    .buttonStyle(.plain)
                    .padding(.top, 6)

                    Text("Al actualizar, esta app se cierra sola (tus cómics, listas y ajustes quedan guardados), el atajo abre LiveContainer y la instala. Si pregunta, elegí reemplazar la versión que ya tenés. Si Atajos dice que no encuentra el atajo, revisá que el nombre sea exactamente el de arriba.")
                        .font(.caption)
                        .foregroundStyle(Theme.ink2)
                        .fixedSize(horizontal: false, vertical: true)
                }
                .padding(18)
            }
            .background { ModernScreenBackground() }
            .navigationTitle("Armar el atajo")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Cerrar") { dismiss() } }
            }
        }
    }

    private func step<Extra: View>(_ number: Int, _ text: LocalizedStringKey, @ViewBuilder extra: () -> Extra) -> some View {
        HStack(alignment: .top, spacing: 12) {
            Text("\(number)")
                .font(.subheadline.weight(.heavy))
                .foregroundStyle(Theme.onAccent)
                .frame(width: 28, height: 28)
                .background(Circle().fill(Theme.magenta))
                .accessibilityHidden(true)
            VStack(alignment: .leading, spacing: 8) {
                Text(text)
                    .font(.subheadline)
                    .foregroundStyle(Theme.ink)
                    .fixedSize(horizontal: false, vertical: true)
                extra()
            }
            Spacer(minLength: 0)
        }
        .accessibilityElement(children: .contain)
    }

    private func copyButton(_ title: String, icon: String, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Label(title, systemImage: icon)
                .font(.subheadline.weight(.semibold))
                .foregroundStyle(Theme.ink)
                .padding(.horizontal, 14)
                .padding(.vertical, 10)
                .background(Theme.chip, in: RoundedRectangle(cornerRadius: 10))
        }
        .buttonStyle(.plain)
    }
}
