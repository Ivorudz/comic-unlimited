import SwiftUI
import CoreImage.CIFilterBuiltins
import VisionKit

// Cuenta de la comunidad (0.56): cambiar la contraseña, "Me olvidé la contraseña", cambiar el nombre de usuario,
// borrar la cuenta, silenciados, invitar con código QR (y escanearlo) y el aviso de novedades al abrir la app.

// MARK: - Me olvidé la contraseña

struct ForgotPasswordSheet: View {
    @Environment(\.dismiss) private var dismiss
    @State var email: String
    @State private var sent = false
    @State private var code = ""
    @State private var password = ""
    @State private var repeated = ""
    @State private var working = false
    @State private var errorText: String?
    @State private var info: String?

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    TextField("Mail de tu cuenta", text: $email)
                        .textInputAutocapitalization(.never).autocorrectionDisabled().keyboardType(.emailAddress)
                        .textContentType(.emailAddress)
                    Button(sent ? "Mandarme otro código" : "Mandarme un código") { Task { await send() } }
                        .disabled(working || !email.contains("@"))
                } footer: {
                    Text("Te llega un mail con un código de 6 números. Si no aparece en unos minutos, mirá en Spam.")
                }
                if sent {
                    Section {
                        TextField("Código del mail", text: $code)
                            .keyboardType(.numberPad)
                            .textContentType(.oneTimeCode)
                        PasswordField(title: "Contraseña nueva", text: $password)
                        PasswordField(title: "Repetí la contraseña nueva", text: $repeated)
                        if !repeated.isEmpty && password != repeated {
                            Text("Las dos contraseñas no son iguales.").font(.caption.weight(.semibold)).foregroundStyle(Theme.magenta)
                        }
                        Button {
                            Task { await change() }
                        } label: {
                            if working { ProgressView() } else { Text("Cambiar la contraseña y entrar") }
                        }
                        .disabled(working || code.count < 6 || password.count < 6 || password != repeated)
                    } header: {
                        Text("Contraseña nueva")
                    }
                }
                if let info { Section { Text(info).foregroundStyle(Theme.ink2) } }
                if let errorText { Section { Text(errorText).foregroundStyle(Theme.magenta) } }
                Section {
                    DisclosureGroup("¿No llega el mail? (para quien creó la comunidad)") {
                        Text("1. En Supabase: Authentication → Emails → \"Reset Password\". En el mensaje, agregá esta línea y guardá:")
                        Text("Tu código: {{ .Token }}").font(.footnote.monospaced()).textSelection(.enabled)
                        Text("2. El servicio de mail que trae Supabase solo manda a los mails del equipo del proyecto y pocos por hora. Para que les llegue a todos tus amigos, configurá un servicio de mail en Authentication → Emails → SMTP Settings (por ejemplo, el de tu Gmail con una \"contraseña de aplicación\").")
                    }
                    .font(.footnote)
                }
            }
            .navigationTitle("Me olvidé la contraseña")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Cerrar") { dismiss() } }
            }
        }
    }

    private func send() async {
        working = true
        errorText = nil
        do {
            try await Community.shared.sendRecovery(email: email)
            sent = true
            info = "Listo: si ese mail tiene una cuenta en esta comunidad, te llega el código."
        } catch {
            errorText = (error as? LocalizedError)?.errorDescription ?? error.localizedDescription
        }
        working = false
    }

    private func change() async {
        working = true
        errorText = nil
        do {
            try await Community.shared.recover(email: email, code: code, newPassword: password)
            dismiss()
        } catch {
            errorText = (error as? LocalizedError)?.errorDescription ?? error.localizedDescription
        }
        working = false
    }
}

// MARK: - Cambiar la contraseña

struct ChangePasswordSheet: View {
    @Environment(\.dismiss) private var dismiss
    @State private var current = ""
    @State private var password = ""
    @State private var repeated = ""
    @State private var working = false
    @State private var errorText: String?
    @State private var done = false

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    PasswordField(title: "Contraseña de ahora", text: $current)
                } footer: {
                    Text("¿No te la acordás? Salí de tu cuenta y tocá \"Me olvidé la contraseña\".")
                }
                Section("Contraseña nueva") {
                    PasswordField(title: "Contraseña nueva (6 o más)", text: $password)
                    PasswordField(title: "Repetí la contraseña nueva", text: $repeated)
                    if !repeated.isEmpty && password != repeated {
                        Text("Las dos contraseñas no son iguales.").font(.caption.weight(.semibold)).foregroundStyle(Theme.magenta)
                    }
                }
                Section {
                    Button {
                        Task { await change() }
                    } label: {
                        if working { ProgressView() } else { Text(done ? "¡Listo! Contraseña cambiada" : "Cambiar la contraseña") }
                    }
                    .disabled(working || done || current.isEmpty || password.count < 6 || password != repeated)
                }
                if let errorText { Section { Text(errorText).foregroundStyle(Theme.magenta) } }
            }
            .navigationTitle("Cambiar la contraseña")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button(done ? "Listo" : "Cancelar") { dismiss() } }
            }
        }
    }

    private func change() async {
        working = true
        errorText = nil
        do {
            try await Community.shared.changePassword(current: current, new: password)
            done = true
        } catch {
            errorText = (error as? LocalizedError)?.errorDescription ?? error.localizedDescription
        }
        working = false
    }
}

// MARK: - Cambiar el nombre de usuario

struct ChangeUsernameSheet: View {
    @Environment(\.dismiss) private var dismiss
    @State private var username = Community.shared.me?.username ?? ""
    @State private var working = false
    @State private var errorText: String?

    private var valid: Bool { username.range(of: "^[a-z0-9_]{3,24}$", options: .regularExpression) != nil }

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    TextField("nombre_de_usuario", text: $username)
                        .textInputAutocapitalization(.never).autocorrectionDisabled()
                        .onChange(of: username) { _, value in username = value.lowercased() }
                } footer: {
                    Text("De 3 a 24: letras minúsculas, números o _. Tus amigos siguen siendo tus amigos; te encuentran por el nombre nuevo.")
                }
                if let errorText { Section { Text(errorText).foregroundStyle(Theme.magenta) } }
            }
            .navigationTitle("Nombre de usuario")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Cancelar") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Guardar") { Task { await save() } }
                        .disabled(working || !valid || username == Community.shared.me?.username)
                }
            }
        }
    }

    private func save() async {
        working = true
        errorText = nil
        do {
            try await Community.shared.changeUsername(username)
            dismiss()
        } catch {
            errorText = (error as? LocalizedError)?.errorDescription ?? error.localizedDescription
        }
        working = false
    }
}

// MARK: - Borrar la cuenta

struct DeleteAccountSheet: View {
    @Environment(\.dismiss) private var dismiss
    @State private var confirmText = ""
    @State private var working = false
    @State private var errorText: String?

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    Text("Se borra tu cuenta de **\(Community.shared.activeName)** y todo lo tuyo ahí: comentarios, puntajes, listas compartidas, respuestas, reacciones, recomendaciones, clubes que creaste y tus amigos. **No se puede deshacer.**")
                    Text("Lo que tenés en este iPhone (tus cómics, tus listas y tus comentarios) no se borra.")
                        .foregroundStyle(Theme.ink2)
                }
                Section {
                    TextField("Escribí BORRAR", text: $confirmText)
                        .textInputAutocapitalization(.characters).autocorrectionDisabled()
                    Button(role: .destructive) {
                        Task { await delete() }
                    } label: {
                        if working { ProgressView() } else { Text("Borrar mi cuenta para siempre") }
                    }
                    .disabled(working || confirmText.trimmingCharacters(in: .whitespaces).uppercased() != "BORRAR")
                } footer: {
                    Text("Para confirmar, escribí BORRAR.")
                }
                if let errorText { Section { Text(errorText).foregroundStyle(Theme.magenta) } }
            }
            .navigationTitle("Borrar mi cuenta")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Cancelar") { dismiss() } }
            }
        }
    }

    private func delete() async {
        working = true
        errorText = nil
        do {
            try await Community.shared.deleteAccount()
            dismiss()
        } catch {
            errorText = (error as? LocalizedError)?.errorDescription ?? error.localizedDescription
        }
        working = false
    }
}

// MARK: - Silenciados

struct MutedPeopleView: View {
    private var community: Community { Community.shared }

    private struct Person: Identifiable {
        let id: String
        let username: String
    }

    private var people: [Person] {
        community.muted.map { Person(id: $0.key, username: $0.value) }.sorted { $0.username < $1.username }
    }

    var body: some View {
        List {
            if community.muted.isEmpty {
                Text("No silenciaste a nadie. Para silenciar o bloquear a alguien, entrá a su perfil y tocá ⋯.")
                    .foregroundStyle(Theme.ink2)
            }
            ForEach(people) { person in
                HStack {
                    Text("@\(person.username)")
                    Spacer()
                    Button("Dejar de silenciar") { community.unmute(person.id) }
                        .font(.subheadline.weight(.semibold))
                }
            }
        }
        .navigationTitle("Silenciados")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar(.visible, for: .navigationBar)
        .safeAreaInset(edge: .bottom) {
            Text("Silenciar: dejás de ver sus comentarios, respuestas, recomendaciones y actividad, pero siguen siendo amigos. Si lo bloqueaste, para volver a ser amigos agregalo de nuevo en Amigos.")
                .font(.footnote)
                .foregroundStyle(Theme.ink2)
                .padding()
        }
    }
}

// MARK: - Invitar con código QR

enum InviteQR {
    /// Dibuja el código QR (CoreImage, sin internet).
    static func image(_ text: String) -> UIImage? {
        let filter = CIFilter.qrCodeGenerator()
        filter.message = Data(text.utf8)
        filter.correctionLevel = "M"
        guard let output = filter.outputImage?.transformed(by: CGAffineTransform(scaleX: 10, y: 10)),
              let cg = CIContext().createCGImage(output, from: output.extent) else { return nil }
        return UIImage(cgImage: cg)
    }

    /// Se puede escanear con la cámara adentro de la app (iPhone con VisionKit).
    @MainActor static var canScan: Bool {
        DataScannerViewController.isSupported && DataScannerViewController.isAvailable
    }
}

struct InviteQRSheet: View {
    @Environment(\.dismiss) private var dismiss
    private var community: Community { Community.shared }

    var body: some View {
        NavigationStack {
            VStack(spacing: 18) {
                Text(community.activeName)
                    .font(.title2.weight(.heavy))
                    .foregroundStyle(Theme.ink)
                if let image = InviteQR.image(community.inviteCode) {
                    Image(uiImage: image)
                        .interpolation(.none)
                        .resizable()
                        .scaledToFit()
                        .padding(14)
                        .background(Color.white, in: RoundedRectangle(cornerRadius: 16))
                        .frame(maxWidth: 300)
                        .accessibilityLabel("Código QR de la invitación")
                }
                Text("Tu amigo abre Cómic Unlimited → Comunidad → \"Escanear código QR\" y apunta a esta pantalla. También puede escanearlo con la cámara del teléfono, copiar el texto y tocar \"Pegar\".")
                    .font(.subheadline)
                    .foregroundStyle(Theme.ink2)
                    .multilineTextAlignment(.center)
                Spacer()
            }
            .padding(24)
            .navigationTitle("Invitar con QR")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) { Button("Listo") { dismiss() } }
            }
        }
    }
}

/// Cámara que lee el código QR de una invitación (VisionKit). Devuelve el texto del QR.
struct InviteScannerSheet: View {
    @Environment(\.dismiss) private var dismiss
    let onCode: (String) -> Void

    var body: some View {
        NavigationStack {
            QRScannerView { text in
                onCode(text)
                dismiss()
            }
            .ignoresSafeArea()
            .navigationTitle("Escanear código QR")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Cancelar") { dismiss() } }
            }
        }
    }
}

private struct QRScannerView: UIViewControllerRepresentable {
    let onCode: (String) -> Void

    func makeUIViewController(context: Context) -> DataScannerViewController {
        let scanner = DataScannerViewController(recognizedDataTypes: [.barcode(symbologies: [.qr])],
                                                qualityLevel: .balanced, isHighlightingEnabled: true)
        scanner.delegate = context.coordinator
        // La cámara arranca cuando la pantalla ya está a la vista.
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.4) { [weak scanner] in
            if let scanner, !scanner.isScanning { try? scanner.startScanning() }
        }
        return scanner
    }

    func updateUIViewController(_ controller: DataScannerViewController, context: Context) {
        if !controller.isScanning && !context.coordinator.finished { try? controller.startScanning() }
    }

    static func dismantleUIViewController(_ controller: DataScannerViewController, coordinator: Coordinator) {
        controller.stopScanning()
    }

    func makeCoordinator() -> Coordinator { Coordinator(onCode: onCode) }

    @MainActor
    final class Coordinator: NSObject, DataScannerViewControllerDelegate {
        let onCode: (String) -> Void
        private var done = false
        var finished: Bool { done }
        init(onCode: @escaping (String) -> Void) { self.onCode = onCode }

        func dataScanner(_ dataScanner: DataScannerViewController, didAdd addedItems: [RecognizedItem],
                         allItems: [RecognizedItem]) {
            guard !done else { return }
            for item in addedItems {
                if case .barcode(let code) = item, let text = code.payloadStringValue, text.contains("CU1-") {
                    done = true
                    dataScanner.stopScanning()
                    onCode(text)
                    return
                }
            }
        }
    }
}

// MARK: - Aviso de novedades al abrir la app

/// Cartelito arriba: "@ana te respondió · 1 recomendación nueva". Tocarlo lleva a Comunidad.
struct CommunityNewsBanner: View {
    let text: String
    let onOpen: () -> Void
    let onClose: () -> Void

    var body: some View {
        HStack(spacing: 10) {
            Image(systemName: "bell.badge.fill")
                .foregroundStyle(Theme.magenta)
            Button(action: onOpen) {
                Text(text)
                    .font(.subheadline.weight(.semibold))
                    .foregroundStyle(Theme.ink)
                    .lineLimit(2)
                    .multilineTextAlignment(.leading)
                    .frame(maxWidth: .infinity, alignment: .leading)
            }
            .buttonStyle(.plain)
            Button(action: onClose) {
                Image(systemName: "xmark")
                    .font(.footnote.weight(.bold))
                    .foregroundStyle(Theme.ink2)
                    .frame(width: 36, height: 36)
            }
            .buttonStyle(.plain)
            .accessibilityLabel("Cerrar el aviso")
        }
        .padding(.leading, 14)
        .padding(.vertical, 6)
        .background(.regularMaterial, in: RoundedRectangle(cornerRadius: 16))
        .overlay(RoundedRectangle(cornerRadius: 16).strokeBorder(Theme.magenta.opacity(0.35), lineWidth: 1))
        .shadow(color: .black.opacity(0.2), radius: 12, y: 6)
        .padding(.horizontal, 14)
        .accessibilityElement(children: .combine)
        .accessibilityAddTraits(.isButton)
    }
}
