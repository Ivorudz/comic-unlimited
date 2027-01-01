import SwiftUI

// Bienvenida: la primera vez que alguien abre la app. Cuenta qué hace la app y ayuda a cargar las cuentas
// (clave de Comic Vine, Metron opcional, Marvel Comics opcional y apagado). Todo se puede saltear
// y se cambia después en Perfil → Configuración → Cuentas. Se vuelve a ver desde Perfil → Configuración.

enum WelcomeGuide {
    /// true cuando ya se vio (o se salteó) la bienvenida.
    static let doneKey = "welcome.done"

    /// Quien ya usaba la app antes de la bienvenida (tiene alguna cuenta o cómics) no la ve.
    static func migrate() {
        let defaults = UserDefaults.standard
        guard defaults.object(forKey: doneKey) == nil else { return }
        let base = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
        let hasLibrary = FileManager.default.fileExists(
            atPath: base.appendingPathComponent("Biblioteca/biblioteca.json").path)
        let used = !ComicVineKey.current.isEmpty || MetronAccount.isSet || hasLibrary || MarvelFeature.isOn
        defaults.set(used, forKey: doneKey)
    }
}

struct WelcomeView: View {
    /// Al terminar: true = ir a la Biblioteca para importar.
    let onFinish: (_ goToLibrary: Bool) -> Void

    private enum Step: Hashable { case hello, account, comicVine, metron, marvel, done }
    /// El paso de la cuenta aparece solo si esta versión trae el servidor común.
    private static let steps: [Step] = [.hello] + (CommonServer.isSet ? [.account] : []) + [.comicVine, .metron, .marvel, .done]
    private var position: Int { Self.steps.firstIndex(of: step) ?? 0 }

    @State private var step: Step = .hello
    @State private var forward = true
    @State private var comicVineKey = ""
    @State private var metronUser = ""
    @State private var metronPassword = ""
    @State private var hasComicVine = !ComicVineKey.current.isEmpty
    @State private var hasMetron = MetronAccount.isSet
    @State private var signUp: SignUpService?
    @State private var pastingKey = false
    @State private var typingMetron = false
    @FocusState private var focused: Bool

    var body: some View {
        ZStack {
            ModernScreenBackground()
            VStack(spacing: 0) {
                topBar
                ScrollView {
                    page
                        .padding(.horizontal, 22)
                        .padding(.top, 8)
                        .padding(.bottom, 24)
                        .frame(maxWidth: 560)
                        .frame(maxWidth: .infinity)
                        .id(step)
                        .transition(.asymmetric(
                            insertion: .move(edge: forward ? .trailing : .leading).combined(with: .opacity),
                            removal: .move(edge: forward ? .leading : .trailing).combined(with: .opacity)))
                }
                .scrollDismissesKeyboard(.interactively)
            }
        }
        .safeAreaInset(edge: .bottom, spacing: 0) { buttons }
        .preferredColorScheme(AppearanceSettings.shared.scheme.colorScheme)
        .tint(Theme.magenta)
        .fullScreenCover(item: $signUp) { service in
            AccountSignUpScreen(service: service) { saved in
                signUp = nil
                guard saved else { return }
                if service == .comicVine { hasComicVine = true } else { hasMetron = true }
                comicVineKey = ""
                metronPassword = ""
                AccountsState.shared.changed()
                go(1)
            }
        }
    }

    // MARK: Arriba: volver y puntitos de avance

    private var topBar: some View {
        HStack {
            Button { go(-1) } label: {
                Image(systemName: "chevron.left")
                    .font(.body.weight(.semibold))
                    .frame(width: 44, height: 44)
            }
            .opacity(step == .hello ? 0 : 1)
            .disabled(step == .hello)
            .accessibilityLabel("Volver")
            Spacer()
            HStack(spacing: 7) {
                ForEach(Self.steps, id: \.self) { s in
                    Capsule()
                        .fill(s == step ? Theme.magenta : Theme.ink2.opacity(0.3))
                        .frame(width: s == step ? 20 : 7, height: 7)
                }
            }
            .animation(.spring(response: 0.35, dampingFraction: 0.8), value: step)
            .accessibilityElement()
            .accessibilityLabel("Paso \(position + 1) de \(Self.steps.count)")
            Spacer()
            Color.clear.frame(width: 44, height: 44)
        }
        .foregroundStyle(Theme.ink)
        .padding(.horizontal, 8)
    }

    // MARK: Páginas

    @ViewBuilder
    private var page: some View {
        switch step {
        case .hello: hello
        case .account: accountPage
        case .comicVine: comicVinePage
        case .metron: metronPage
        case .marvel: marvelPage
        case .done: donePage
        }
    }

    private var hello: some View {
        VStack(alignment: .leading, spacing: 22) {
            WelcomeLogo(size: 96)
                .frame(maxWidth: .infinity)
                .padding(.top, 12)
            Text("Te damos la bienvenida a Cómic Unlimited")
                .font(.system(.largeTitle, weight: .black).width(Theme.titleWidth))
                .foregroundStyle(Theme.ink)
                .fixedSize(horizontal: false, vertical: true)
            VStack(alignment: .leading, spacing: 16) {
                feature("book.pages", "Leé tus cómics",
                        "Importá tus archivos (.cbz, .cbr, .cb7 o PDF) y leelos con zoom a la viñeta.")
                feature("calendar", "Enterate qué sale",
                        "Lanzamientos de cada semana, con fichas, portadas y autores.")
                feature("map", "Rutas de lectura",
                        "¿No sabés por dónde empezar? Seguí un camino paso a paso.")
                feature("bubble.left.and.bubble.right", "Comunidad",
                        "Comentarios y puntajes con tus amigos.")
            }
            Text("Antes de empezar, vamos a conectar un par de cuentas gratis. Son 2 minutos y todo se puede saltear.")
                .font(.subheadline)
                .foregroundStyle(Theme.ink2)
        }
    }

    private var accountPage: some View {
        VStack(alignment: .leading, spacing: 18) {
            header("person.crop.circle.fill", "Tu cuenta",
                   "Guarda lo que leíste, tus listas y puntajes para cuando cambies de teléfono, y te deja entrar a comunidades con tus amigos. Es gratis y opcional.")
            if Community.shared.isLoggedIn {
                savedLabel("Entraste como @\(Community.shared.me?.username ?? Community.shared.session?.email ?? "")")
                if AccountProgress.shared.status == .working {
                    Label { Text("Trayendo tu progreso…") } icon: { ProgressView() }.foregroundStyle(Theme.ink2)
                }
            } else {
                CommunityLoginCard(welcome: true) { go(1) }
            }
        }
    }

    private var comicVinePage: some View {
        VStack(alignment: .leading, spacing: 18) {
            header("key.fill", "Tu clave de Comic Vine",
                   "Comic Vine es una enciclopedia de cómics gratuita. La app la usa para las portadas, las fichas y el buscador. Cada persona necesita su propia clave (es gratis).")
            if hasComicVine {
                savedLabel("Clave guardada")
            } else {
                VStack(alignment: .leading, spacing: 12) {
                    numbered(1, "Tocá **Conseguir mi clave**. Se abre la página de Comic Vine acá adentro.")
                    numbered(2, "Creá tu cuenta gratis, o entrá si ya tenés una.")
                    numbered(3, "Listo: la app encuentra tu clave y la guarda sola.")
                }
                .padding(14)
                .frame(maxWidth: .infinity, alignment: .leading)
                .modernCard(cornerRadius: 14)

                DisclosureGroup("Ya tengo mi clave", isExpanded: $pastingKey) {
                    HStack(spacing: 8) {
                        field(TextField("Pegá tu clave acá", text: $comicVineKey)
                            .font(.system(.body, design: .monospaced)))
                        Button {
                            if let text = UIPasteboard.general.string { comicVineKey = text }
                        } label: {
                            Text("Pegar")
                                .font(.subheadline.weight(.bold))
                                .padding(.horizontal, 14)
                                .frame(minHeight: 46)
                                .detailButtonBackground(.secondary)
                        }
                        .buttonStyle(.plain)
                    }
                    .padding(.top, 8)
                }
                .font(.subheadline.weight(.semibold))
                let key = comicVineKey.trimmingCharacters(in: .whitespacesAndNewlines)
                if !key.isEmpty && key.count != 40 {
                    Text("Las claves de Comic Vine tienen 40 letras y números (esta tiene \(key.count)). Revisá que esté completa.")
                        .font(.footnote)
                        .foregroundStyle(Theme.ink2)
                }
            }
        }
    }

    private var metronPage: some View {
        VStack(alignment: .leading, spacing: 18) {
            header("calendar.badge.clock", "Metron (opcional)",
                   "Otra base de datos de cómics, también gratis. Con tu cuenta, Próximos muestra lo que sale cada semana y Inicio arma filas por género.")
            if hasMetron {
                savedLabel(MetronAccount.connectedLabel)
            } else {
                VStack(alignment: .leading, spacing: 12) {
                    numbered(1, "Tocá **Conectar mi cuenta**. Se abre la página de Metron acá adentro.")
                    numbered(2, "Creá tu cuenta gratis (te mandan un mail para confirmarla), o entrá si ya tenés una.")
                    numbered(3, "Listo: la app crea tu clave y la guarda sola, sin tu contraseña.")
                }
                .padding(14)
                .frame(maxWidth: .infinity, alignment: .leading)
                .modernCard(cornerRadius: 14)

                DisclosureGroup("Prefiero escribir usuario y contraseña", isExpanded: $typingMetron) {
                    VStack(alignment: .leading, spacing: 10) {
                        field(TextField("Usuario de Metron", text: $metronUser).textContentType(.username))
                        field(SecureField("Contraseña de Metron", text: $metronPassword).textContentType(.password))
                        Text("Queda guardada solo en este iPhone. Conviene usar una contraseña que no uses en otros sitios.")
                            .font(.footnote.weight(.regular))
                            .foregroundStyle(Theme.ink2)
                    }
                    .padding(.top, 8)
                }
                .font(.subheadline.weight(.semibold))
            }
        }
    }

    private var marvelPage: some View {
        VStack(alignment: .leading, spacing: 18) {
            header("book.closed", "Marvel Comics (opcional)",
                   "Si tenés suscripción a Marvel Comics (Marvel Unlimited), podés leer esos cómics adentro de esta app, con tu cuenta. Viene apagado.")
            VStack(alignment: .leading, spacing: 8) {
                MarvelFeatureToggle()
                Text("Antes de prenderlo te mostramos un aviso. Si no tenés suscripción, dejalo apagado.")
                    .font(.footnote)
                    .foregroundStyle(Theme.ink2)
            }
            .padding(14)
            .frame(maxWidth: .infinity, alignment: .leading)
            .modernCard(cornerRadius: 14)
        }
    }

    private var donePage: some View {
        VStack(alignment: .leading, spacing: 18) {
            header("checkmark.seal.fill", "¡Listo!",
                   "Para empezar, importá tus cómics a la Biblioteca: desde Archivos, iCloud Drive o cualquier carpeta del iPhone.")
            VStack(alignment: .leading, spacing: 10) {
                if CommonServer.isSet { status("Tu cuenta", ok: Community.shared.isLoggedIn) }
                status("Comic Vine", ok: hasComicVine)
                status("Metron", ok: hasMetron)
                status("Marvel Comics", ok: MarvelFeature.isOn)
            }
            .padding(14)
            .frame(maxWidth: .infinity, alignment: .leading)
            .modernCard(cornerRadius: 14)
            Text("Todo esto se cambia cuando quieras en Perfil → Configuración → Cuentas.")
                .font(.footnote)
                .foregroundStyle(Theme.ink2)
        }
    }

    // MARK: Botones de abajo

    private var buttons: some View {
        VStack(spacing: 4) {
            // En el paso de la cuenta, el botón principal es el del formulario.
            if let primaryTitle {
                Button(action: primaryAction) {
                    Text(primaryTitle)
                        .font(.body.weight(.heavy))
                        .frame(maxWidth: .infinity, minHeight: 24)
                        .padding(14)
                        .detailButtonBackground(.accent)
                }
                .buttonStyle(.plain)
                .disabled(primaryDisabled)
                .opacity(primaryDisabled ? 0.5 : 1)
            }

            if let secondary = secondaryTitle {
                Button(secondary, action: secondaryAction)
                    .font(.body.weight(.semibold))
                    .foregroundStyle(Theme.ink2)
                    .frame(maxWidth: .infinity, minHeight: 44)
            }
        }
        .padding(.horizontal, 22)
        .padding(.top, 10)
        .padding(.bottom, 6)
        .frame(maxWidth: 560)
        .frame(maxWidth: .infinity)
        .background(.ultraThinMaterial)
    }

    private var primaryTitle: String? {
        switch step {
        case .hello: "Empezar"
        case .account: Community.shared.isLoggedIn ? "Seguir" : nil
        case .comicVine: hasComicVine ? "Seguir" : comicVineKey.isBlank ? "Conseguir mi clave" : "Guardar y seguir"
        case .metron: hasMetron ? "Seguir" : metronUser.isBlank && metronPassword.isEmpty ? "Conectar mi cuenta" : "Guardar y seguir"
        case .marvel: "Seguir"
        case .done: "Importar mis cómics"
        }
    }

    private var primaryDisabled: Bool {
        switch step {
        // Escribió solo el usuario o solo la contraseña.
        case .metron: !hasMetron && metronUser.isBlank != metronPassword.isEmpty
        default: false
        }
    }

    private var secondaryTitle: String? {
        switch step {
        case .hello, .marvel: nil
        case .account: Community.shared.isLoggedIn ? nil : "Ahora no"
        case .comicVine: hasComicVine ? nil : "Ahora no"
        case .metron: hasMetron ? nil : "Saltar"
        case .done: "Ir al Inicio"
        }
    }

    private func primaryAction() {
        focused = false
        switch step {
        // Sin nada escrito, el botón abre la página para conseguir la clave (AccountSignUp.swift).
        case .comicVine where !hasComicVine && comicVineKey.isBlank:
            signUp = .comicVine
            return
        case .metron where !hasMetron && metronUser.isBlank && metronPassword.isEmpty:
            signUp = .metron
            return
        case .comicVine where !hasComicVine:
            UserDefaults.standard.set(comicVineKey.trimmingCharacters(in: .whitespacesAndNewlines),
                                      forKey: ComicVineKey.storageKey)
            hasComicVine = true
            comicVineKey = ""
            AccountsState.shared.changed()
        case .metron where !hasMetron:
            MetronAccount.save(user: metronUser, password: metronPassword)
            hasMetron = true
            metronPassword = ""
            AccountsState.shared.changed()
        case .done:
            onFinish(true)
            return
        default:
            break
        }
        go(1)
    }

    private func secondaryAction() {
        focused = false
        if step == .done { onFinish(false) } else { go(1) }
    }

    private func go(_ delta: Int) {
        guard Self.steps.indices.contains(position + delta) else { return }
        let next = Self.steps[position + delta]
        focused = false
        forward = delta > 0
        withAnimation(.spring(response: 0.42, dampingFraction: 0.88)) { step = next }
    }

    // MARK: Piezas

    private func feature(_ icon: String, _ title: String, _ text: String) -> some View {
        HStack(alignment: .top, spacing: 14) {
            Image(systemName: icon)
                .font(.title3.weight(.semibold))
                .foregroundStyle(Theme.magenta)
                .frame(width: 32)
                .accessibilityHidden(true)
            VStack(alignment: .leading, spacing: 2) {
                Text(title).font(.headline).foregroundStyle(Theme.ink)
                Text(text).font(.subheadline).foregroundStyle(Theme.ink2)
                    .fixedSize(horizontal: false, vertical: true)
            }
        }
        .accessibilityElement(children: .combine)
    }

    private func header(_ icon: String, _ title: String, _ text: String) -> some View {
        VStack(alignment: .leading, spacing: 12) {
            Image(systemName: icon)
                .font(.system(.largeTitle, weight: .semibold))
                .foregroundStyle(Theme.magenta)
                .padding(.top, 12)
                .accessibilityHidden(true)
            Text(title)
                .font(.system(.title, weight: .black).width(Theme.titleWidth))
                .foregroundStyle(Theme.ink)
                .fixedSize(horizontal: false, vertical: true)
            Text(text)
                .font(.body)
                .foregroundStyle(Theme.ink2)
                .fixedSize(horizontal: false, vertical: true)
        }
    }

    private func numbered(_ n: Int, _ text: LocalizedStringKey) -> some View {
        HStack(alignment: .top, spacing: 10) {
            Text("\(n)")
                .font(.subheadline.weight(.heavy))
                .foregroundStyle(Theme.onAccent)
                .frame(width: 24, height: 24)
                .background(Theme.magenta, in: Circle())
                .accessibilityHidden(true)
            Text(text)
                .font(.subheadline)
                .foregroundStyle(Theme.ink)
                .fixedSize(horizontal: false, vertical: true)
        }
    }

    private func savedLabel(_ text: String) -> some View {
        Label(text, systemImage: "checkmark.circle.fill")
            .font(.headline)
            .foregroundStyle(Theme.ink)
            .padding(14)
            .frame(maxWidth: .infinity, alignment: .leading)
            .modernCard(cornerRadius: 14)
    }

    private func status(_ name: String, ok: Bool) -> some View {
        HStack {
            Image(systemName: ok ? "checkmark.circle.fill" : "circle")
                .foregroundStyle(ok ? Theme.magenta : Theme.ink2)
                .accessibilityHidden(true)
            Text(name).font(.subheadline.weight(.semibold)).foregroundStyle(Theme.ink)
            Spacer()
            Text(ok ? "Listo" : "Sin conectar").font(.subheadline).foregroundStyle(Theme.ink2)
        }
        .accessibilityElement(children: .combine)
    }

    private func field<F: View>(_ input: F) -> some View {
        input
            .focused($focused)
            .textInputAutocapitalization(.never)
            .autocorrectionDisabled()
            .padding(12)
            .frame(minHeight: 46)
            .background(Theme.paper, in: RoundedRectangle(cornerRadius: 12))
            .overlay(RoundedRectangle(cornerRadius: 12).stroke(Theme.line))
    }
}

/// El dibujo del ícono (tres viñetas de colores inclinadas), hecho con código.
struct WelcomeLogo: View {
    let size: CGFloat

    var body: some View {
        let s = size / 644
        ZStack(alignment: .topLeading) {
            panel([0xFF4FA3, 0xFF7A59], x: 0, y: 0, w: 300, h: 620, s: s)
            panel([0xB14BFF, 0x6E36D9], x: 332, y: 0, w: 312, h: 296, s: s)
            panel([0x22D3EE, 0x3B82F6], x: 332, y: 328, w: 312, h: 292, s: s)
        }
        .frame(width: 644 * s, height: 620 * s, alignment: .topLeading)
        .rotationEffect(.degrees(-6))
        .shadow(color: Color(hex: 0xB14BFF).opacity(0.45), radius: 18, y: 8)
        .accessibilityHidden(true)
    }

    private func panel(_ colors: [UInt32], x: CGFloat, y: CGFloat, w: CGFloat, h: CGFloat, s: CGFloat) -> some View {
        RoundedRectangle(cornerRadius: 48 * s, style: .continuous)
            .fill(LinearGradient(colors: colors.map { Color(hex: $0) }, startPoint: .topLeading, endPoint: .bottomTrailing))
            .overlay(RoundedRectangle(cornerRadius: 48 * s, style: .continuous)
                .strokeBorder(.white.opacity(0.35), lineWidth: max(1, 5 * s)))
            .frame(width: w * s, height: h * s)
            .offset(x: x * s, y: y * s)
    }
}

private extension String {
    var isBlank: Bool { trimmingCharacters(in: .whitespacesAndNewlines).isEmpty }
}
