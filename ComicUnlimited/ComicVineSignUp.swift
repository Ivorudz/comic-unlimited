import SwiftUI
import WebKit
import Observation

// "Conseguir mi clave" (0.61): la página de Comic Vine adentro de la app. La persona crea su cuenta o entra
// ahí mismo (la app no completa ni guarda su mail ni su contraseña) y, cuando la página muestra SU clave,
// la app la reconoce, la prueba y la guarda sola. Así no se pierde la sesión entre Safari, el mail y la app.

enum ComicVineSignUp {
    /// La página de la clave, siempre nueva. Comic Vine le pide al navegador que la guarde 20 minutos: sin el número
    /// del final, después de entrar se seguía viendo la copia de antes ("You must log in…"), como si no hubieras entrado.
    static var keyPage: URL { URL(string: "https://comicvine.gamespot.com/api/?cu=\(UInt64.random(in: 1...UInt64.max))")! }
    static let hosts: Set<String> = ["comicvine.gamespot.com", "comicvine.com", "www.comicvine.com"]

    /// Solo se busca la clave en páginas de Comic Vine.
    static func isComicVine(_ url: URL?) -> Bool {
        guard let url, url.scheme == "https", let host = url.host?.lowercased() else { return false }
        return hosts.contains(host)
    }

    /// Busca la clave (40 letras y números) en la página que se ve. Si no está (otra página de Comic Vine, o una
    /// copia vieja de la página de la clave), pide la página de la clave nueva con su misma sesión.
    static let findKey = """
    const pick = (doc) => {
      if (!doc || !doc.body) return '';
      const parts = [];
      doc.querySelectorAll('input, textarea').forEach((e) => parts.push(e.value || e.getAttribute('value') || ''));
      const walk = doc.createTreeWalker(doc.body, NodeFilter.SHOW_TEXT);
      while (walk.nextNode()) {
        const parent = walk.currentNode.parentElement;
        if (!parent || !/^(script|style|noscript)$/i.test(parent.tagName)) parts.push(walk.currentNode.data);
      }
      const text = parts.join(' \\n ');
      if (!/api\\s*key/i.test(text)) return '';
      const found = text.match(/(^|[^0-9a-zA-Z])([0-9a-f]{40})(?![0-9a-zA-Z])/i);
      return found ? found[2] : '';
    };
    const here = /^\\/api\\/?$/.test(location.pathname) ? pick(document) : '';
    if (here) return here;
    const fresh = '/api/?cu=' + Date.now() + Math.random().toString().slice(2);
    const answer = await fetch(fresh, { credentials: 'include', cache: 'no-store' });
    if (!answer.ok) return '';
    return pick(new DOMParser().parseFromString(await answer.text(), 'text/html'));
    """
}

@MainActor
@Observable
final class ComicVineSignUpModel {
    enum State: Equatable { case waiting, checking, saved, failed(String) }

    var state: State = .waiting
    var isLoading = true
    var loadFailed = false
    var canGoBack = false
    @ObservationIgnored weak var web: WKWebView?
    @ObservationIgnored private var searching = false
    /// Claves que Comic Vine no aceptó: no se vuelven a probar solas.
    @ObservationIgnored private var rejected: Set<String> = []

    func openKeyPage() {
        loadFailed = false
        if case .failed = state { state = .waiting }
        rejected = []
        web?.load(URLRequest(url: ComicVineSignUp.keyPage))
    }

    /// Mira si ya aparece la clave (al terminar de cargar una página y al volver a la app).
    func lookForKey() async {
        guard !searching, state != .saved, state != .checking,
              let web, ComicVineSignUp.isComicVine(web.url) else { return }
        searching = true
        defer { searching = false }
        let found = try? await web.callAsyncJavaScript(ComicVineSignUp.findKey, arguments: [:], in: nil, contentWorld: .defaultClient)
        guard let key = found as? String, key.count == 40, !rejected.contains(key) else { return }

        state = .checking
        do {
            try await ComicVineClient(apiKey: key).checkKey()
            save(key)
        } catch ComicVineError.invalidKey {
            rejected.insert(key)
            state = .failed("Comic Vine todavía no acepta tu clave. Si tenés un mail para confirmar la cuenta, confirmalo y tocá \u{201C}Ir a mi clave\u{201D}.")
        } catch {
            // Sin internet o Comic Vine ocupado: la clave salió de su propia página, así que se guarda igual.
            save(key)
        }
    }

    private func save(_ key: String) {
        UserDefaults.standard.set(key, forKey: ComicVineKey.storageKey)
        state = .saved
        UINotificationFeedbackGenerator().notificationOccurred(.success)
    }
}

/// La página de Comic Vine con una guía arriba. `onDone(true)` = quedó guardada.
struct ComicVineSignUpScreen: View {
    let onDone: (_ saved: Bool) -> Void

    @State private var model = ComicVineSignUpModel()
    @Environment(\.scenePhase) private var scenePhase
    @Environment(\.openURL) private var openURL

    var body: some View {
        NavigationStack {
            VStack(spacing: 0) {
                guide
                ZStack {
                    ComicVineWebView(model: model)
                        .opacity(model.loadFailed ? 0 : 1)
                    if model.loadFailed { failedView }
                    if model.state == .saved { savedView }
                }
            }
            .background(Theme.paper)
            .navigationTitle("Tu clave de Comic Vine")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Cerrar") { onDone(model.state == .saved) }
                }
                ToolbarItem(placement: .primaryAction) {
                    Menu {
                        Button("Página anterior", systemImage: "chevron.left") { model.web?.goBack() }
                            .disabled(!model.canGoBack)
                        Button("Recargar", systemImage: "arrow.clockwise") { model.web?.reload() }
                        Button("Abrir en Safari", systemImage: "safari") { openURL(ComicVineSignUp.keyPage) }
                    } label: {
                        Label("Más opciones", systemImage: "ellipsis.circle")
                    }
                }
            }
        }
        .tint(Theme.magenta)
        .interactiveDismissDisabled()   // deslizar sin querer haría perder lo escrito
        .onChange(of: scenePhase) { _, phase in
            // Vuelve del mail de confirmación: se fija de nuevo sin recargar lo que estaba escribiendo.
            if phase == .active { Task { await model.lookForKey() } }
        }
    }

    private var guide: some View {
        VStack(alignment: .leading, spacing: 10) {
            switch model.state {
            case .checking:
                HStack(spacing: 10) {
                    ProgressView()
                    Text("¡Encontré tu clave! La estoy probando…").font(.subheadline.weight(.semibold))
                }
            case .failed(let message):
                Text(message).font(.subheadline)
            default:
                Text("Creá tu cuenta o entrá. Cuando aparezca tu clave, la app la guarda sola: no hace falta copiar nada.")
                    .font(.subheadline.weight(.semibold))
                Text("Si te mandan un mail para confirmar la cuenta, confirmalo, volvé acá y entrá con tu mail y tu contraseña.")
                    .font(.footnote)
                    .foregroundStyle(Theme.ink2)
            }
            if model.state != .checking && model.state != .saved {
                HStack(spacing: 12) {
                    Button("Ir a mi clave") { model.openKeyPage() }
                        .font(.subheadline.weight(.bold))
                        .buttonStyle(.bordered)
                    if model.isLoading { ProgressView().accessibilityLabel("Cargando") }
                }
            }
        }
        .foregroundStyle(Theme.ink)
        .fixedSize(horizontal: false, vertical: true)
        .padding(.horizontal, 16)
        .padding(.vertical, 12)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(Theme.card)
        .overlay(alignment: .bottom) { Theme.line.frame(height: 1) }
    }

    private var savedView: some View {
        VStack(spacing: 16) {
            Image(systemName: "checkmark.circle.fill")
                .font(.system(.largeTitle, weight: .bold))
                .imageScale(.large)
                .foregroundStyle(Theme.magenta)
                .accessibilityHidden(true)
            Text("¡Listo! Tu clave quedó guardada")
                .font(.title2.weight(.heavy))
                .multilineTextAlignment(.center)
            Text("No tenés que hacer nada más. Queda solo en este iPhone.")
                .font(.body)
                .foregroundStyle(Theme.ink2)
                .multilineTextAlignment(.center)
            Button { onDone(true) } label: {
                Text("Seguir")
                    .font(.body.weight(.heavy))
                    .frame(maxWidth: .infinity, minHeight: 24)
                    .padding(13)
                    .detailButtonBackground(.accent)
            }
            .buttonStyle(.plain)
        }
        .foregroundStyle(Theme.ink)
        .padding(24)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(Theme.paper)
    }

    private var failedView: some View {
        VStack(spacing: 14) {
            Text("No se pudo abrir Comic Vine")
                .font(.title3.weight(.heavy))
            Text("Revisá tu conexión a internet y probá de nuevo.")
                .font(.subheadline)
                .foregroundStyle(Theme.ink2)
            Button("Reintentar") { model.openKeyPage() }
                .buttonStyle(.bordered)
        }
        .foregroundStyle(Theme.ink)
        .multilineTextAlignment(.center)
        .padding(24)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
    }
}

private struct ComicVineWebView: UIViewRepresentable {
    let model: ComicVineSignUpModel

    func makeCoordinator() -> Coordinator { Coordinator(model: model) }

    func makeUIView(context: Context) -> WKWebView {
        let config = WKWebViewConfiguration()
        config.websiteDataStore = .default()   // la sesión queda recordada adentro de la app
        let web = WKWebView(frame: .zero, configuration: config)
        web.navigationDelegate = context.coordinator
        web.uiDelegate = context.coordinator
        web.allowsBackForwardNavigationGestures = true
        model.web = web
        web.load(URLRequest(url: ComicVineSignUp.keyPage))
        return web
    }

    func updateUIView(_ web: WKWebView, context: Context) {}

    @MainActor
    final class Coordinator: NSObject, WKNavigationDelegate, WKUIDelegate {
        let model: ComicVineSignUpModel
        init(model: ComicVineSignUpModel) { self.model = model }

        func webView(_ webView: WKWebView, didStartProvisionalNavigation navigation: WKNavigation!) {
            model.isLoading = true
            model.loadFailed = false
        }

        func webView(_ webView: WKWebView, didFinish navigation: WKNavigation!) {
            model.isLoading = false
            model.canGoBack = webView.canGoBack
            Task { await model.lookForKey() }
        }

        func webView(_ webView: WKWebView, didFail navigation: WKNavigation!, withError error: Error) {
            model.isLoading = false
        }

        func webView(_ webView: WKWebView, didFailProvisionalNavigation navigation: WKNavigation!, withError error: Error) {
            model.isLoading = false
            let code = (error as NSError).code
            // Cancelada por otra carga (o 102 de WebKit): no es un error.
            if code != NSURLErrorCancelled && code != 102 { model.loadFailed = true }
        }

        /// Los links que abren otra ventana se abren en esta misma.
        func webView(_ webView: WKWebView, createWebViewWith configuration: WKWebViewConfiguration,
                     for navigationAction: WKNavigationAction, windowFeatures: WKWindowFeatures) -> WKWebView? {
            if navigationAction.targetFrame == nil { webView.load(navigationAction.request) }
            return nil
        }
    }
}
