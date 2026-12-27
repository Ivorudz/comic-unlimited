import SwiftUI
import WebKit
import Observation

// Conseguir las claves gratis adentro de la app (0.61): la página de Comic Vine o de Metron, con una guía arriba.
// La persona crea su cuenta o entra ahí mismo (la app no completa ni guarda su mail ni su contraseña) y la app
// reconoce su clave y la guarda sola. Así no se pierde la sesión entre Safari, el mail y la app.

enum SignUpService: Identifiable {
    case comicVine, metron

    var id: Self { self }

    var name: String { self == .comicVine ? "Comic Vine" : "Metron" }

    /// La primera página. En Metron, si no entraste, esta página lleva sola a la de entrar.
    var firstPage: URL { self == .comicVine ? ComicVineSignUp.keyPage : MetronSignUp.tokensPage }

    /// Solo se busca la clave en páginas del propio sitio.
    func owns(_ url: URL?) -> Bool {
        guard let url, url.scheme == "https", let host = url.host?.lowercased() else { return false }
        return self == .comicVine ? ComicVineSignUp.hosts.contains(host) : host == "metron.cloud"
    }
}

/// Metron: la clave ("API token") se crea en la página "API Tokens" de tu cuenta y se ve una sola vez.
enum MetronSignUp {
    static let tokensPage = URL(string: "https://metron.cloud/accounts/tokens/")!
    static let signUpPage = URL(string: "https://metron.cloud/accounts/signup/")!

    /// En qué página está la persona: "token|CLAVE|usuario", "tokens", "mail" (falta confirmar), "in" (entró) o "".
    static let look = """
    const icon = document.querySelector('a.navbar-item[href^="/accounts/"] .fa-user');
    const link = icon ? icon.closest('a').getAttribute('href').split('/')[2] : '';
    const user = decodeURIComponent(link || '');
    const fresh = document.querySelector('#new-token-value');
    if (fresh && /^[0-9a-zA-Z_-]{40,200}$/.test(fresh.value)) return 'token|' + fresh.value + '|' + user;
    if (/^\\/accounts\\/tokens\\/?$/.test(location.pathname)) return 'tokens';
    if (/^\\/accounts\\/account_activation_sent/.test(location.pathname)) return 'mail';
    if (document.querySelector('form[action="/accounts/logout/"]')) return 'in';
    return '';
    """

    /// Toca "Generate Token" en su página, con el nombre de la app (para poder reconocerla y sacarla ahí).
    static let create = """
    const name = document.querySelector('form[method="post"] input[name="name"]');
    if (!name) return false;
    name.value = 'Comic Unlimited (iPhone)';
    name.form.querySelector('button[type="submit"]').click();
    return true;
    """
}

enum ComicVineSignUp {
    /// La página de la clave, siempre nueva. Comic Vine le pide al navegador que la guarde 20 minutos: sin el número
    /// del final, después de entrar se seguía viendo la copia de antes ("You must log in…"), como si no hubieras entrado.
    static var keyPage: URL { URL(string: "https://comicvine.gamespot.com/api/?cu=\(UInt64.random(in: 1...UInt64.max))")! }
    static let hosts: Set<String> = ["comicvine.gamespot.com", "comicvine.com", "www.comicvine.com"]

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
final class AccountSignUpModel {
    enum State: Equatable { case waiting, checking, saved, failed(String) }

    let service: SignUpService
    var state: State = .waiting
    /// Metron: creó la cuenta y falta tocar el link que le mandaron por mail.
    var needsMail = false
    var isLoading = true
    var loadFailed = false
    var canGoBack = false
    @ObservationIgnored weak var web: WKWebView?
    @ObservationIgnored private var searching = false
    /// Claves que Comic Vine no aceptó: no se vuelven a probar solas.
    @ObservationIgnored private var rejected: Set<String> = []

    /// Metron: la clave se crea una sola vez por pantalla, y no se insiste en ir a su página.
    @ObservationIgnored private var createdToken = false
    @ObservationIgnored private var tokenVisits = 0

    init(service: SignUpService) { self.service = service }

    func open(_ url: URL? = nil) {
        loadFailed = false
        if case .failed = state { state = .waiting }
        rejected = []
        tokenVisits = 0
        web?.load(URLRequest(url: url ?? service.firstPage, cachePolicy: .reloadIgnoringLocalCacheData))
    }

    /// Volvió a la app (por ejemplo, del mail de confirmación): se fija de nuevo, sin recargar lo que estaba escribiendo.
    func cameBack() async {
        if needsMail { open() } else { await lookForKey() }
    }

    /// Mira si ya aparece la clave (al terminar de cargar una página y al volver a la app).
    func lookForKey() async {
        guard !searching, state != .saved, state != .checking, let web, service.owns(web.url) else { return }
        searching = true
        defer { searching = false }
        switch service {
        case .comicVine: await lookForComicVineKey(web)
        case .metron: await lookForMetronToken(web)
        }
    }

    private func lookForMetronToken(_ web: WKWebView) async {
        let found = try? await web.callAsyncJavaScript(MetronSignUp.look, arguments: [:], in: nil, contentWorld: .defaultClient)
        let parts = ((found as? String) ?? "").split(separator: "|", maxSplits: 2, omittingEmptySubsequences: false).map(String.init)
        needsMail = parts.first == "mail"
        switch parts.first {
        case "token" where parts.count == 3:
            MetronAccount.save(token: parts[1], user: parts[2])
            saved()
        case "tokens":
            if createdToken {
                state = .failed("No pude crear la clave sola. Tocá \u{201C}Generate Token\u{201D} en la página y la guardo.")
            } else {
                createdToken = true
                _ = try? await web.callAsyncJavaScript(MetronSignUp.create, arguments: [:], in: nil, contentWorld: .defaultClient)
            }
        case "in" where tokenVisits < 3:
            // Ya entró: a la página de las claves.
            tokenVisits += 1
            web.load(URLRequest(url: MetronSignUp.tokensPage, cachePolicy: .reloadIgnoringLocalCacheData))
        default:
            break
        }
    }

    private func lookForComicVineKey(_ web: WKWebView) async {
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
        saved()
    }

    private func saved() {
        state = .saved
        UINotificationFeedbackGenerator().notificationOccurred(.success)
    }
}

/// La página de Comic Vine o de Metron con una guía arriba. `onDone(true)` = quedó guardada.
struct AccountSignUpScreen: View {
    let service: SignUpService
    let onDone: (_ saved: Bool) -> Void

    @State private var model: AccountSignUpModel
    @Environment(\.scenePhase) private var scenePhase
    @Environment(\.openURL) private var openURL

    @MainActor
    init(service: SignUpService, onDone: @escaping (_ saved: Bool) -> Void) {
        self.service = service
        self.onDone = onDone
        _model = State(initialValue: AccountSignUpModel(service: service))
    }

    var body: some View {
        NavigationStack {
            VStack(spacing: 0) {
                guide
                ZStack {
                    AccountWebView(model: model)
                        .opacity(model.loadFailed ? 0 : 1)
                    if model.loadFailed { failedView }
                    if model.state == .saved { savedView }
                }
            }
            .background(Theme.paper)
            .navigationTitle("Tu cuenta de \(service.name)")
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
                        Button("Abrir en Safari", systemImage: "safari") { openURL(service.firstPage) }
                    } label: {
                        Label("Más opciones", systemImage: "ellipsis.circle")
                    }
                }
            }
        }
        .tint(Theme.magenta)
        .interactiveDismissDisabled()   // deslizar sin querer haría perder lo escrito
        .onChange(of: scenePhase) { _, phase in
            if phase == .active { Task { await model.cameBack() } }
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
                Text(model.needsMail
                     ? "Metron te mandó un mail. Tocá el link para confirmar la cuenta, volvé acá y entrá."
                     : service == .metron
                     ? "Creá tu cuenta o entrá. Después la app crea tu clave y la guarda sola."
                     : "Creá tu cuenta o entrá. Cuando aparezca tu clave, la app la guarda sola: no hace falta copiar nada.")
                    .font(.subheadline.weight(.semibold))
                Text(model.needsMail
                     ? "Si no lo ves, mirá en correo no deseado. El link vale 24 horas."
                     : service == .metron
                     ? "La app no guarda tu contraseña de Metron. Si te piden confirmar el mail, confirmalo y volvé acá."
                     : "Si te mandan un mail para confirmar la cuenta, confirmalo, volvé acá y entrá con tu mail y tu contraseña.")
                    .font(.footnote)
                    .foregroundStyle(Theme.ink2)
            }
            if model.state != .checking && model.state != .saved {
                HStack(spacing: 12) {
                    if service == .metron {
                        Button("Crear cuenta") { model.open(MetronSignUp.signUpPage) }
                        Button("Entrar") { model.open() }
                    } else {
                        Button("Ir a mi clave") { model.open() }
                    }
                    if model.isLoading { ProgressView().accessibilityLabel("Cargando") }
                }
                .font(.subheadline.weight(.bold))
                .buttonStyle(.bordered)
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
            Text(service == .metron ? "¡Listo! Metron quedó conectado" : "¡Listo! Tu clave quedó guardada")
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
            Text("No se pudo abrir \(service.name)")
                .font(.title3.weight(.heavy))
            Text("Revisá tu conexión a internet y probá de nuevo.")
                .font(.subheadline)
                .foregroundStyle(Theme.ink2)
            Button("Reintentar") { model.open() }
                .buttonStyle(.bordered)
        }
        .foregroundStyle(Theme.ink)
        .multilineTextAlignment(.center)
        .padding(24)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
    }
}

private struct AccountWebView: UIViewRepresentable {
    let model: AccountSignUpModel

    func makeCoordinator() -> Coordinator { Coordinator(model: model) }

    func makeUIView(context: Context) -> WKWebView {
        let config = WKWebViewConfiguration()
        config.websiteDataStore = .default()   // la sesión queda recordada adentro de la app
        let web = WKWebView(frame: .zero, configuration: config)
        web.navigationDelegate = context.coordinator
        web.uiDelegate = context.coordinator
        web.allowsBackForwardNavigationGestures = true
        model.web = web
        model.open()
        return web
    }

    func updateUIView(_ web: WKWebView, context: Context) {}

    @MainActor
    final class Coordinator: NSObject, WKNavigationDelegate, WKUIDelegate {
        let model: AccountSignUpModel
        init(model: AccountSignUpModel) { self.model = model }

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
