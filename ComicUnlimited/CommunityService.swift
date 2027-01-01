import Foundation
import Observation
import UIKit

// Comunidad con amigos, usando una base de datos gratuita (Supabase) que crea el dueño de la app.
// - La dirección del proyecto y su clave pública se escriben en la app (o llegan con un código de invitación)
//   y quedan guardadas solo en este iPhone, nunca en el código ni en GitHub.
// - Cada persona entra con mail y contraseña y elige un nombre de usuario.
// - Amigos: si vos agregás a alguien y esa persona te agrega a vos, son amigos y ven sus comentarios y puntajes.
// - Las reglas de privacidad están en la base de datos (ver `CommunitySetup.sql`): cada uno solo puede
//   escribir, cambiar o borrar lo suyo, y solo ve lo de sus amigos.
// Se habla con Supabase directamente por internet (sin programas de terceros dentro de la app).

struct CommunityProfile: Codable, Identifiable, Hashable {
    let id: String
    let username: String
    /// Datos del perfil (0.30). Pueden faltar si la base de datos todavía no se actualizó.
    var displayName: String? = nil
    var bio: String? = nil
    /// Un emoji como "foto" (si no hay, se usa la inicial).
    var avatar: String? = nil
    /// Si comparte sus listas (Quiero leer / Leyendo / Leído) con sus amigos.
    var shareLists: Bool? = nil
    var readCount: Int? = nil

    /// Nombre para mostrar: el elegido, o el @usuario.
    var name: String {
        if let displayName, !displayName.trimmingCharacters(in: .whitespaces).isEmpty { return displayName }
        return "@" + username
    }

    var initial: String {
        // "p:…" (foto) y "c:…" (héroe) no son emojis: sin foto se ve la inicial.
        if let avatar, !avatar.isEmpty, !avatar.contains(":") { return avatar }
        return String((displayName?.first ?? username.first ?? "?")).uppercased()
    }
}

/// Un comentario o puntaje (tuyo o de un amigo) guardado en la base de datos.
struct RemoteReview: Codable, Identifiable, Hashable {
    struct Author: Codable, Hashable {
        let username: String?
        let avatar: String?
    }
    let userId: String
    let comicKey: String
    let cvId: Int?
    let metronId: Int?
    let kind: String?
    let title: String
    let coverUrl: String?
    let rating: Int?
    let thumbs: Int?
    let comment: String?
    /// Lista ("quiero", "leyendo", "leido"), si comparte sus listas.
    let status: String?
    let updatedAt: String?
    /// Los comentarios de una comunidad traen el autor aparte (`author`, CommunityGroups.swift).
    var profiles: Author?
    /// Tiene spoilers (0.54): el comentario se ve tapado hasta que lo tocás.
    var spoiler: Bool? = nil
    /// Páginas marcadas (0.56): número de página y nota, nunca la imagen.
    var pages: [PageRef]? = nil

    var id: String { userId + "|" + comicKey }
    var username: String { profiles?.username ?? "alguien" }

    var date: Date? { Community.date(updatedAt) }
}

/// El servidor común de Cómic Unlimited (0.67): acá viven las cuentas de todos. Su dirección y su clave pública se
/// ponen al compilar, desde los secretos de GitHub (nunca están en el código). Sin eso, la comunidad anda como antes.
enum CommonServer {
    static let name = "Cómic Unlimited"
    private static func setting(_ key: String) -> String {
        (Bundle.main.object(forInfoDictionaryKey: key) as? String)?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
    }
    /// En los ajustes va sin el "https://" (ahí "//" se toma como un comentario).
    static let url = setting("CommunityHost").isEmpty ? "" : "https://" + setting("CommunityHost")
    static let key = setting("CommunityKey")
    static var isSet: Bool { !url.isEmpty && !key.isEmpty }
}

enum CommunityError: LocalizedError {
    case notConfigured
    case notLoggedIn
    case confirmEmail
    case usernameTaken
    case mailTaken
    case badLogin
    case badKey
    case wrongPassword
    case samePassword
    case weakPassword
    case badCode
    case tooManyMails
    case mailNotAllowed
    case needsUpdate
    case server(String)
    case network(String)

    var errorDescription: String? {
        switch self {
        case .notConfigured: return "Falta configurar la comunidad (la dirección y la clave del proyecto)."
        case .notLoggedIn: return "Entrá con tu cuenta de la comunidad."
        case .confirmEmail where CommonServer.isSet:
            return "Te mandamos un mail para confirmar la cuenta. Abrí el link y después tocá \"Ya tengo cuenta\"."
        case .confirmEmail:
            return "La cuenta se creó, pero Supabase pide confirmar el mail. En Supabase: Authentication → Sign In / Providers → Email → apagá \"Confirm email\" y volvé a entrar."
        case .mailTaken: return "Ya hay una cuenta con ese mail. Tocá \"Ya tengo cuenta\" y entrá con tu contraseña."
        case .usernameTaken: return "Ese nombre de usuario ya lo usa otra persona. Probá con otro."
        case .badLogin: return "El mail o la contraseña no son correctos."
        case .badKey:
            return "La clave de la comunidad no es válida. Tocá \"Cambiar el código de invitación\" y pegá el código de nuevo, entero (copialo con el botón desde el teléfono de quien te invitó)."
        case .wrongPassword: return "La contraseña de ahora no es correcta."
        case .samePassword: return "La contraseña nueva tiene que ser distinta de la de ahora."
        case .weakPassword: return "La contraseña nueva es muy corta o muy fácil. Usá 6 o más letras y números."
        case .badCode: return "El código no es correcto o ya venció. Pedí otro mail y usá el código más nuevo."
        case .tooManyMails: return "Se pidieron muchos mails seguidos. Esperá una hora y probá de nuevo."
        case .mailNotAllowed:
            return "Supabase todavía no manda mails a cualquier dirección. Quien creó la comunidad tiene que configurar un servicio de mail (en Supabase: Authentication → Emails → SMTP Settings)."
        case .needsUpdate:
            return "Para esto, quien creó la comunidad tiene que pegar el texto de actualización en Supabase (el aviso \"Falta actualizar la base de datos\")."
        case .server(let why): return "La base de datos respondió con un error: \(why)"
        case .network(let why): return "No se pudo conectar. (\(why))"
        }
    }
}

@MainActor
@Observable
final class Community {
    static let shared = Community()

    struct Session: Codable {
        var accessToken: String
        var refreshToken: String
        var expiresAt: Double
        let userID: String
        let email: String
    }

    /// Una comunidad guardada en este iPhone (0.55: se puede estar en varias; se ve una por vez).
    struct Space: Codable, Identifiable, Hashable {
        let id: String
        var name: String
        var url: String
        var key: String
    }

    private static let urlKey = "community.url"
    private static let anonKey = "community.key"
    private static let spacesKey = "community.spaces"
    private static let activeKey = "community.active"
    /// La primera comunidad usa los nombres de guardado de siempre (así no hay que mudar nada).
    nonisolated static let legacyID = "principal"
    /// La sesión (como una llave de tu cuenta) va en el llavero (`SecretBox`).
    nonisolated static let secretService = "ComicUnlimited.community"
    private static let profileKey = "community.profile"

    private(set) var spaces: [Space] = []
    private(set) var activeID: String = Community.legacyID
    /// Se está sumando otra comunidad (se muestra la tarjeta del código aunque ya haya una).
    var addingSpace = false
    private(set) var projectURL: String = ""
    private(set) var apiKey: String = ""
    private(set) var session: Session?
    private(set) var me: CommunityProfile?
    /// La base de datos tiene los datos de perfil y listas (texto de actualización de la 0.30 pegado).
    private(set) var hasProfileV2 = false
    /// Ya probamos si la base de datos está actualizada (para mostrar el aviso solo si hace falta).
    private(set) var checkedV2 = false
    /// La base de datos tiene lo de la 0.54 (respuestas, reacciones, recomendaciones, actividad, clubes y rutas).
    private(set) var hasV3 = false
    private(set) var checkedV3 = false
    /// La base de datos tiene lo de la 0.56 (borrar tu cuenta desde la app).
    private(set) var hasV4 = false
    private(set) var checkedV4 = false
    /// La base de datos tiene lo de la 0.60 (estadísticas, medallas y favoritos para tus amigos).
    private(set) var hasV5 = false
    private(set) var checkedV5 = false
    /// La base de datos tiene lo de la 0.67 (comunidades con invitación y tu progreso guardado en la cuenta).
    private(set) var hasV6 = false
    /// Personas silenciadas en esta comunidad (solo en este iPhone): código → @usuario.
    private(set) var muted: [String: String] = [:]

    var activeSpace: Space? { spaces.first { $0.id == activeID } }
    var activeName: String { activeSpace?.name ?? "Comunidad" }

    /// Nombre de guardado de esta comunidad (la primera usa el de siempre).
    func scoped(_ base: String) -> String { Self.scoped(base, activeID) }
    nonisolated static func scoped(_ base: String, _ id: String) -> String { id == legacyID ? base : base + "." + id }
    nonisolated static func sessionAccount(_ id: String) -> String { id == legacyID ? "session" : "session-" + id }
    var needsDatabaseUpdate: Bool {
        isLoggedIn && me != nil && ((checkedV2 && !hasProfileV2) || (checkedV3 && !hasV3) || (checkedV4 && !hasV4) || (checkedV5 && !hasV5)
                                          || (checkedV4 && !hasV6))
    }
    /// Se puede usar lo nuevo de la 0.54.
    var social: Bool { isLoggedIn && me != nil && hasV3 }

    /// Amigos (se agregaron los dos), pedidos que te llegaron y pedidos que mandaste.
    private(set) var friends: [CommunityProfile] = []
    private(set) var requests: [CommunityProfile] = []
    private(set) var pending: [CommunityProfile] = []

    /// Lo último que se vio de esta comunidad, guardado en el iPhone (CommunityCache.swift).
    private(set) var cachedFeed: [RemoteReview] = []

    private func restoreCache() {
        cachedFeed = []
        guard let session, let saved = CommunityCache.load(space: activeID, account: session.userID) else { return }
        cachedFeed = saved.feed.filter { !isMuted($0.userId) }
        friends = saved.friends
        requests = saved.requests.filter { !isMuted($0.id) }
        pending = saved.pending
        SocialStore.shared.restore(saved, muted: Set(muted.keys))
        Groups.shared.restore(saved.groups ?? [], feeds: saved.groupFeeds ?? [:])
    }

    /// Guarda lo que se está viendo para la próxima vez que abras la app.
    func saveCache(feed: [RemoteReview]) {
        guard let session else { return }
        cachedFeed = feed
        SocialStore.shared.cache(account: session.userID, feed: feed, friends: friends, requests: requests, pending: pending)
            .save(space: activeID)
    }

    var isConfigured: Bool { base != nil && !apiKey.isEmpty }
    var isLoggedIn: Bool { session != nil && !entering }
    /// Creando la cuenta o entrando: el formulario sigue en pantalla hasta que esté todo (y puede mostrar si algo falla).
    private var entering = false

    private var base: URL? {
        var text = projectURL.trimmingCharacters(in: .whitespacesAndNewlines)
        while text.hasSuffix("/") { text.removeLast() }
        guard let url = URL(string: text), url.scheme == "https", url.host != nil else { return nil }
        return url
    }

    // MARK: La cuenta de Cómic Unlimited (0.67)
    // Es la del servidor común; si esta versión no lo trae, la de la primera comunidad.

    var homeSpace: Space? {
        CommonServer.isSet ? spaces.first { Self.sameURL($0.url, CommonServer.url) }
            : spaces.first { $0.id == Self.legacyID } ?? spaces.first
    }
    /// Lo que se está viendo es el servidor común.
    var isHome: Bool { activeID == homeSpace?.id }
    /// La sesión del servidor común cuando se está viendo otro (leerla del llavero cada vez es lento).
    private var homeUserAway: String?
    var homeUserID: String? { isHome ? session?.userID : homeUserAway }

    /// Llama a una función de la base de datos del servidor común, aunque se esté viendo otra comunidad.
    func homeRPC(_ name: String, _ body: Data) async throws -> Data {
        var target: (base: URL, key: String, token: String)?
        if isHome {
            try await refreshIfNeeded()
            if let base, let session { target = (base, apiKey, session.accessToken) }
        } else if let space = homeSpace, let other = await otherSession(space) {
            target = (other.base, space.key, other.session.accessToken)
        }
        guard let target, let url = URL(string: target.base.absoluteString + "/rest/v1/rpc/" + name) else { throw CommunityError.notLoggedIn }
        var request = URLRequest(url: url)
        request.httpMethod = "POST"
        request.httpBody = body
        request.setValue(target.key, forHTTPHeaderField: "apikey")
        request.setValue("Bearer \(target.token)", forHTTPHeaderField: "Authorization")
        request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        return try await send(request)
    }

    /// El servidor común está siempre en la lista, sin que nadie tenga que pegar nada.
    private func addCommonServer() {
        guard CommonServer.isSet else { return }
        if let known = spaces.firstIndex(where: { Self.sameURL($0.url, CommonServer.url) }) {
            spaces[known].key = CommonServer.key
        } else {
            spaces.append(Space(id: spaces.contains { $0.id == Self.legacyID } ? "comun" : Self.legacyID,
                                name: CommonServer.name, url: CommonServer.url, key: CommonServer.key))
        }
    }

    /// El servidor todavía no tiene esa función (falta pegar el texto nuevo).
    nonisolated static func isMissing(_ error: Error) -> Bool {
        if case CommunityError.server(let why) = error { return why.hasPrefix("código 404") }
        return false
    }

    /// Los avisos de la base de datos, en palabras comunes.
    nonisolated static func explain(_ error: Error) -> String {
        let text = error.localizedDescription
        let known = ["cu_sin_perfil": "Primero elegí tu nombre de usuario.",
                     "cu_muchas_comunidades": "Ya administrás 10 comunidades, que es el máximo.",
                     "cu_codigo_invalido": "Ese código no existe o ya lo cambiaron. Pedí la invitación de nuevo.",
                     "cu_no_podes_entrar": "No podés entrar a esta comunidad.",
                     "cu_llena": "Esta comunidad ya tiene 200 personas, que es el máximo.",
                     "cu_sin_permiso": "Solo lo puede hacer quien administra la comunidad.",
                     "cu_mucho_progreso": "Tu cuenta llegó al máximo de lo que se puede guardar."]
        if let found = known.first(where: { text.contains($0.key) }) { return found.value }
        return isMissing(error) ? "El servidor todavía no tiene esta función." : text
    }

    private init() {
        let defaults = UserDefaults.standard
        if let data = defaults.data(forKey: Self.spacesKey),
           let saved = try? JSONDecoder().decode([Space].self, from: data) {
            spaces = saved
        } else if let url = defaults.string(forKey: Self.urlKey), !url.isEmpty {
            // De antes de la 0.55: la única comunidad pasa a ser la primera de la lista.
            spaces = [Space(id: Self.legacyID, name: "Mi comunidad", url: url, key: defaults.string(forKey: Self.anonKey) ?? "")]
            saveSpaces()
        }
        addCommonServer()
        let active = defaults.string(forKey: Self.activeKey) ?? ""
        activeID = spaces.contains { $0.id == active } ? active : (spaces.first?.id ?? Self.legacyID)
        loadActive()
    }

    /// Carga la dirección, la clave, la sesión y el perfil de la comunidad elegida.
    private func loadActive() {
        let defaults = UserDefaults.standard
        projectURL = activeSpace?.url ?? ""
        apiKey = activeSpace?.key ?? ""
        session = SecretBox.data(service: Self.secretService, account: Self.sessionAccount(activeID))
            .flatMap { try? JSONDecoder().decode(Session.self, from: $0) }
        expiredMail = nil
        me = defaults.data(forKey: scoped(Self.profileKey)).flatMap { try? JSONDecoder().decode(CommunityProfile.self, from: $0) }
        hasProfileV2 = defaults.bool(forKey: scoped("community.v2"))
        hasV3 = defaults.bool(forKey: scoped("community.v3"))
        hasV4 = defaults.bool(forKey: scoped("community.v4"))
        hasV5 = defaults.bool(forKey: scoped("community.v5"))
        hasV6 = defaults.bool(forKey: scoped("community.v6"))
        homeUserAway = isHome ? nil : homeSpace.flatMap { space in
            SecretBox.data(service: Self.secretService, account: Self.sessionAccount(space.id))
                .flatMap { try? JSONDecoder().decode(Session.self, from: $0) }?.userID
        }
        muted = defaults.dictionary(forKey: scoped(Self.mutedKey)) as? [String: String] ?? [:]
        checkedV2 = false
        checkedV3 = false
        checkedV4 = false
        checkedV5 = false
        friends = []
        requests = []
        pending = []
        SocialStore.shared.reset()
        Groups.shared.reset()
        restoreCache()
    }

    private func saveSpaces() {
        if let data = try? JSONEncoder().encode(spaces) { UserDefaults.standard.set(data, forKey: Self.spacesKey) }
        UserDefaults.standard.set(activeID, forKey: Self.activeKey)
    }

    // MARK: Configuración e invitaciones

    /// Suma una comunidad (o vuelve a una que ya estaba con la misma dirección) y la deja elegida.
    func addSpace(name: String, url: String, key: String) {
        let cleanURL = url.trimmingCharacters(in: .whitespacesAndNewlines)
        let cleanKey = key.trimmingCharacters(in: .whitespacesAndNewlines)
        let cleanName = name.trimmingCharacters(in: .whitespacesAndNewlines)
        if let index = spaces.firstIndex(where: { Self.sameURL($0.url, cleanURL) }) {
            spaces[index].key = cleanKey
            if !cleanName.isEmpty { spaces[index].name = cleanName }
            activeID = spaces[index].id
        } else {
            let id = spaces.contains { $0.id == Self.legacyID } ? String(UUID().uuidString.prefix(8)).lowercased() : Self.legacyID
            // Por las dudas, nada viejo de otra comunidad con el mismo nombre de guardado.
            SecretBox.set(nil, service: Self.secretService, account: Self.sessionAccount(id))
            UserDefaults.standard.removeObject(forKey: Self.scoped(Self.profileKey, id))
            spaces.append(Space(id: id, name: cleanName.isEmpty ? "Comunidad \(spaces.count + 1)" : cleanName,
                                url: cleanURL, key: cleanKey))
            activeID = id
        }
        saveSpaces()
        loadActive()
    }

    private static func sameURL(_ a: String, _ b: String) -> Bool {
        func clean(_ s: String) -> String { s.lowercased().trimmingCharacters(in: CharacterSet(charactersIn: "/ \n")) }
        return clean(a) == clean(b)
    }

    /// Ver otra de tus comunidades.
    func switchTo(_ id: String) {
        guard id != activeID, spaces.contains(where: { $0.id == id }) else { return }
        activeID = id
        addingSpace = false
        saveSpaces()
        loadActive()
        Task { await syncAfterLogin() }
    }

    func rename(_ id: String, to name: String) {
        let clean = name.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !clean.isEmpty, let index = spaces.firstIndex(where: { $0.id == id }) else { return }
        spaces[index].name = String(clean.prefix(40))
        saveSpaces()
    }

    /// Saca la comunidad elegida de este iPhone (cierra la sesión; no borra nada de la base de datos).
    func removeActiveSpace() {
        signOut()
        // El servidor común no se saca: solo se cierra la sesión.
        if isHome && CommonServer.isSet { return }
        spaces.removeAll { $0.id == activeID }
        activeID = spaces.first?.id ?? Self.legacyID
        saveSpaces()
        loadActive()
    }

    /// Código para invitar amigos: lleva la dirección del proyecto, su clave pública y el nombre (no tu contraseña).
    var inviteCode: String {
        "CU1-" + Data("\(projectURL)\n\(apiKey)\n\(activeName)".utf8).base64EncodedString()
    }

    /// Lee un código de invitación (dirección, clave y, desde la 0.55, el nombre). nil si no es válido.
    nonisolated static func parseInvite(_ code: String) -> (url: String, key: String, name: String)? {
        let text = code.trimmingCharacters(in: .whitespacesAndNewlines)
        guard let start = text.range(of: "CU1-") else { return nil }
        let encoded = String(text[start.upperBound...]).components(separatedBy: .whitespacesAndNewlines).first ?? ""
        guard let data = Data(base64Encoded: encoded), let decoded = String(data: data, encoding: .utf8) else { return nil }
        let parts = decoded.components(separatedBy: "\n")
        guard parts.count >= 2, URL(string: parts[0])?.host != nil, !parts[1].isEmpty else { return nil }
        return (parts[0], parts[1], parts.count >= 3 ? parts[2] : "")
    }

    /// Prueba una dirección y una clave con un pedido liviano, antes de guardarlas.
    /// Devuelve nil si andan (o si no hay internet para saberlo).
    nonisolated static func checkKey(url text: String, key: String) async -> String? {
        var clean = text.trimmingCharacters(in: .whitespacesAndNewlines)
        while clean.hasSuffix("/") { clean.removeLast() }
        guard let base = URL(string: clean), base.scheme == "https", base.host != nil else {
            return "La dirección tiene que empezar con https://"
        }
        guard let url = URL(string: base.absoluteString + "/auth/v1/settings") else { return nil }
        var request = URLRequest(url: url)
        request.setValue(key.trimmingCharacters(in: .whitespacesAndNewlines), forHTTPHeaderField: "apikey")
        request.timeoutInterval = 20
        guard let (data, response) = try? await URLSession.shared.data(for: request) else { return nil }
        let code = (response as? HTTPURLResponse)?.statusCode ?? 0
        let text = String(decoding: data.prefix(300), as: UTF8.self)
        if (200..<300).contains(code) { return nil }
        if code == 401 || code == 403 || text.localizedCaseInsensitiveContains("API key") {
            return CommunityError.badKey.errorDescription
        }
        if code == 404 { return "Esa dirección no es la de un proyecto de Supabase. Revisá el código de invitación." }
        return nil
    }

    // MARK: Cuenta

    private struct AuthResponse: Decodable {
        struct User: Decodable { let id: String; let email: String? }
        let accessToken: String?
        let refreshToken: String?
        let expiresIn: Double?
        let user: User?
        // Si Supabase pide confirmar el mail, la respuesta es el usuario solo (sin sesión).
        let id: String?
    }

    func signUp(email: String, password: String, username: String) async throws {
        let name = username.lowercased().trimmingCharacters(in: .whitespaces)
        let login = ["email": email, "password": password]
        let response: AuthResponse
        var known = false
        do {
            response = try await auth("signup", login)
        } catch CommunityError.server(let why) where why.contains("already") {
            // Ese mail ya tiene cuenta: si la contraseña es la misma, quedó a medias (el nombre estaba ocupado) y se sigue.
            known = true
            do { response = try await auth("token?grant_type=password", login) } catch CommunityError.server { throw CommunityError.mailTaken }
        }
        guard let session = makeSession(response, email: email) else { throw CommunityError.confirmEmail }
        entering = true
        defer { entering = false }
        store(session)
        do {
            if known { await loadMe() }
            if me == nil { try await createProfile(username: name) }
            await loadMe()
        } catch {
            signOut()
            throw error
        }
        Task { await syncAfterLogin() }
    }

    func signIn(email: String, password: String) async throws {
        let response: AuthResponse
        do {
            response = try await auth("token?grant_type=password", ["email": email, "password": password])
        } catch CommunityError.server {
            throw CommunityError.badLogin
        }
        guard let session = makeSession(response, email: email) else { throw CommunityError.badLogin }
        entering = true
        defer { entering = false }
        store(session)
        await loadMe()
        Task { await syncAfterLogin() }
    }

    func signOut() {
        session = nil
        me = nil
        friends = []
        requests = []
        pending = []
        cachedFeed = []
        CommunityCache.remove(space: activeID)
        SocialStore.shared.reset()
        Groups.shared.reset()
        SecretBox.set(nil, service: Self.secretService, account: Self.sessionAccount(activeID))
        UserDefaults.standard.removeObject(forKey: scoped(Self.profileKey))
    }

    /// Si entraste pero todavía no elegiste nombre de usuario.
    var needsUsername: Bool { isLoggedIn && me == nil }

    func createProfile(username: String) async throws {
        guard let session else { throw CommunityError.notLoggedIn }
        let name = username.lowercased().trimmingCharacters(in: .whitespaces)
        do {
            _ = try await rest("POST", "profiles", body: ["id": session.userID, "username": name],
                               prefer: "return=minimal")
        } catch CommunityError.server(let why) where why.contains("409") || why.contains("23505") {
            throw CommunityError.usernameTaken
        }
        setMe(CommunityProfile(id: session.userID, username: name))
    }

    static let profileColumnsV2 = "id,username,display_name,bio,avatar,share_lists,read_count"
    private var profileColumns: String { hasProfileV2 ? Self.profileColumnsV2 : "id,username" }

    func loadMe() async {
        guard let session else { return }
        // Primero con los datos nuevos del perfil; si la base de datos no los tiene, sin ellos.
        do {
            let list: [CommunityProfile]? = try await rest("GET", "profiles?id=eq.\(session.userID)&select=\(Self.profileColumnsV2)")
            setV2(true)
            if let found = list?.first { setMe(found) }
        } catch CommunityError.server {
            setV2(false)
            let list: [CommunityProfile]? = try? await rest("GET", "profiles?id=eq.\(session.userID)&select=id,username")
            if let found = list?.first { setMe(found) }
        } catch {}
        // ¿Ya está lo de la 0.54? (una consulta liviana a una tabla nueva)
        do {
            let _: [[String: String]]? = try await rest("GET", "route_progress?select=route&limit=1")
            setV3(true)
        } catch CommunityError.server {
            setV3(false)
        } catch {}
        // ¿Y lo de la 0.56?
        do {
            let version: Int? = try await rest("POST", "rpc/cu_schema", body: [String: String]())
            setV4(true)
            setV6((version ?? 4) >= 6)
        } catch CommunityError.server {
            setV4(false)
            setV6(false)
        } catch {}
        // ¿Y lo de la 0.60?
        do {
            let _: [[String: String]]? = try await rest("GET", "profile_stats?select=user_id&limit=1")
            setV5(true)
        } catch CommunityError.server {
            setV5(false)
        } catch {}
    }

    private func setV5(_ value: Bool) {
        hasV5 = value
        checkedV5 = true
        UserDefaults.standard.set(value, forKey: scoped("community.v5"))
    }

    /// Compartir tus números del año, medallas y favoritos con tus amigos (en este iPhone, por comunidad; prendido de entrada).
    var sharesStats: Bool {
        get { UserDefaults.standard.object(forKey: scoped("community.shareStats")) as? Bool ?? true }
        set { UserDefaults.standard.set(newValue, forKey: scoped("community.shareStats")) }
    }

    private func setV6(_ value: Bool) {
        hasV6 = value
        UserDefaults.standard.set(value, forKey: scoped("community.v6"))
    }

    private func setV4(_ value: Bool) {
        hasV4 = value
        checkedV4 = true
        UserDefaults.standard.set(value, forKey: scoped("community.v4"))
    }

    // MARK: Contraseña, nombre de usuario y borrar la cuenta (0.56)

    /// Cambiar la contraseña: primero se prueba la de ahora.
    func changePassword(current: String, new: String) async throws {
        guard let s = session else { throw CommunityError.notLoggedIn }
        let r: AuthResponse
        do {
            r = try await auth("token?grant_type=password", ["email": s.email, "password": current])
        } catch CommunityError.server {
            throw CommunityError.wrongPassword
        }
        guard let fresh = makeSession(r, email: s.email) else { throw CommunityError.wrongPassword }
        store(fresh)
        try await setPassword(new)
    }

    private func setPassword(_ password: String) async throws {
        guard let base, let s = session, let url = URL(string: base.absoluteString + "/auth/v1/user") else {
            throw CommunityError.notLoggedIn
        }
        var request = URLRequest(url: url)
        request.httpMethod = "PUT"
        request.httpBody = try JSONSerialization.data(withJSONObject: ["password": password])
        request.setValue(apiKey, forHTTPHeaderField: "apikey")
        request.setValue("Bearer \(s.accessToken)", forHTTPHeaderField: "Authorization")
        request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        do {
            _ = try await send(request)
        } catch CommunityError.server(let why) {
            if why.contains("same_password") || why.localizedCaseInsensitiveContains("different from the old") {
                throw CommunityError.samePassword
            }
            if why.contains("weak_password") || why.localizedCaseInsensitiveContains("at least") { throw CommunityError.weakPassword }
            throw CommunityError.server(why)
        }
    }

    /// "Me olvidé la contraseña": Supabase manda un mail con un código.
    func sendRecovery(email: String) async throws {
        do {
            let _: EmptyResponse = try await auth("recover", ["email": email.trimmingCharacters(in: .whitespaces)])
        } catch CommunityError.server(let why) {
            if why.contains("429") || why.localizedCaseInsensitiveContains("rate limit") { throw CommunityError.tooManyMails }
            if why.localizedCaseInsensitiveContains("not authorized") || why.contains("not_authorized") {
                throw CommunityError.mailNotAllowed
            }
            throw CommunityError.server(why)
        }
    }

    /// Con el código del mail: entra a la cuenta y pone la contraseña nueva.
    func recover(email: String, code: String, newPassword: String) async throws {
        let mail = email.trimmingCharacters(in: .whitespaces)
        let r: AuthResponse
        do {
            r = try await auth("verify", ["type": "recovery", "email": mail,
                                          "token": code.trimmingCharacters(in: .whitespacesAndNewlines)])
        } catch CommunityError.server {
            throw CommunityError.badCode
        }
        guard let s = makeSession(r, email: mail) else { throw CommunityError.badCode }
        store(s)
        try await setPassword(newPassword)
        await loadMe()
        Task { await syncAfterLogin() }
    }

    func changeUsername(_ username: String) async throws {
        guard let s = session else { throw CommunityError.notLoggedIn }
        let name = username.lowercased().trimmingCharacters(in: .whitespaces)
        do {
            try await rest("PATCH", "profiles?id=eq.\(s.userID)", body: ["username": name], prefer: "return=minimal")
        } catch CommunityError.server(let why) where why.contains("409") || why.contains("23505") {
            throw CommunityError.usernameTaken
        }
        if var updated = me, updated.id == s.userID {
            updated = CommunityProfile(id: updated.id, username: name, displayName: updated.displayName, bio: updated.bio,
                                       avatar: updated.avatar, shareLists: updated.shareLists, readCount: updated.readCount)
            setMe(updated)
        }
        await loadMe()
    }

    /// Borra tu cuenta y todo lo tuyo de esta comunidad (comentarios, amigos, clubes que creaste…). No se puede deshacer.
    func deleteAccount() async throws {
        guard hasV4 else { throw CommunityError.needsUpdate }
        await deleteMyPageImages()
        try await rest("POST", "rpc/delete_me", body: [String: String]())
        for key in ["community.activityPosted", "community.routeProgress", "community.clubProgress",
                    "community.repliesSeen", Self.mutedKey] {
            UserDefaults.standard.removeObject(forKey: scoped(key))
        }
        muted = [:]
        if isHome { AccountProgress.shared.accountDeleted() }
        signOut()
    }

    // MARK: Imágenes de las páginas comentadas (0.56)
    // Se guardan en Storage ("paginas"), en una carpeta con tu id. Las ven solo vos y tus amigos mutuos.

    private static let uploadedKey = "community.uploadedPages"
    private static let bucket = "paginas"

    private static func storageRequest(_ base: URL, _ key: String, _ token: String, _ method: String, _ path: String,
                                       body: Data? = nil, contentType: String = "application/json") -> URLRequest? {
        guard let url = URL(string: base.absoluteString + "/storage/v1/" + path) else { return nil }
        var request = URLRequest(url: url)
        request.httpMethod = method
        request.setValue(key, forHTTPHeaderField: "apikey")
        request.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization")
        request.setValue(contentType, forHTTPHeaderField: "Content-Type")
        request.httpBody = body
        request.timeoutInterval = 60
        return request
    }

    /// Hace el pedido y devuelve lo que llegó si salió bien (si no, nil).
    private static func storageSend(_ request: URLRequest?) async -> Data? {
        guard let request, let result = try? await URLSession.shared.data(for: request),
              (200..<300).contains((result.1 as? HTTPURLResponse)?.statusCode ?? 0) else { return nil }
        return result.0
    }

    /// Sube las imágenes de tus páginas que todavía no están en esa comunidad.
    private static func uploadPages(of entry: RealLibrary.Entry, base: URL, key: String, session: Session, space: String) async {
        let names = (entry.pages ?? []).compactMap(\.image)
        guard !names.isEmpty else { return }
        let storeKey = scoped(uploadedKey, space)
        var done = Set(UserDefaults.standard.stringArray(forKey: storeKey) ?? [])
        var changed = false
        for name in names where !done.contains(name) {
            guard let data = SharedPages.data(name) else { continue }
            var request = storageRequest(base, key, session.accessToken, "POST", "object/\(bucket)/\(session.userID)/\(name)",
                                         body: data, contentType: "image/jpeg")
            request?.setValue("true", forHTTPHeaderField: "x-upsert")
            if await storageSend(request) != nil {
                done.insert(name)
                changed = true
            }
        }
        if changed { UserDefaults.standard.set(Array(done), forKey: storeKey) }
    }

    /// La imagen de una página cambió: se vuelve a subir en todas las comunidades.
    func pageImageChanged(_ name: String) {
        for space in spaces {
            let storeKey = Self.scoped(Self.uploadedKey, space.id)
            var done = Set(UserDefaults.standard.stringArray(forKey: storeKey) ?? [])
            if done.remove(name) != nil { UserDefaults.standard.set(Array(done), forKey: storeKey) }
        }
    }

    /// Borra imágenes de páginas en todas tus comunidades (cuando sacás la página de tu comentario).
    func deletePageImages(_ names: [String]) async {
        guard !names.isEmpty else { return }
        for space in spaces {
            let storeKey = Self.scoped(Self.uploadedKey, space.id)
            var done = Set(UserDefaults.standard.stringArray(forKey: storeKey) ?? [])
            // En tu cuenta puede haber imágenes que subió otro teléfono: esas no están anotadas acá.
            let toDelete = space.id == homeSpace?.id ? names : names.filter { done.contains($0) }
            guard !toDelete.isEmpty else { continue }
            var target: (base: URL, key: String, session: Session)?
            if space.id == activeID {
                try? await refreshIfNeeded()
                if let base, let session { target = (base, apiKey, session) }
            } else if let remote = await otherSession(space) {
                target = (remote.base, space.key, remote.session)
            }
            guard let target else { continue }
            let body = try? JSONSerialization.data(withJSONObject: ["prefixes": toDelete.map { "\(target.session.userID)/\($0)" }])
            if await Self.storageSend(Self.storageRequest(target.base, target.key, target.session.accessToken, "DELETE",
                                                          "object/\(Self.bucket)", body: body)) != nil {
                toDelete.forEach { done.remove($0) }
                UserDefaults.standard.set(Array(done), forKey: storeKey)
            }
        }
    }

    // MARK: Foto de perfil (0.58)
    // Va en la misma carpeta de Storage ("paginas/TUID/perfil-CODIGO.jpg"): la ven solo vos y tus amigos mutuos.

    /// Sube tu foto (cuadrada, 512 px) y devuelve lo que va en `avatar` ("p:CODIGO").
    func uploadProfilePhoto(_ image: UIImage) async throws -> String {
        try? await refreshIfNeeded()
        guard let base, let session else { throw CommunityError.notLoggedIn }
        guard let data = ProfilePhoto.squareJPEG(image) else { throw CommunityError.server("No se pudo preparar la foto.") }
        let code = String(Int(Date().timeIntervalSince1970) % 2_176_782_336, radix: 36)
        let name = "perfil-\(code).jpg"
        var request = Self.storageRequest(base, apiKey, session.accessToken, "POST",
                                          "object/\(Self.bucket)/\(session.userID)/\(name)", body: data, contentType: "image/jpeg")
        request?.setValue("true", forHTTPHeaderField: "x-upsert")
        guard await Self.storageSend(request) != nil else {
            throw CommunityError.server("No se pudo subir la foto. Si la comunidad es de antes de la versión 0.56, falta actualizar la base de datos (Comunidad → aviso de arriba).")
        }
        if let shown = UIImage(data: data) { SharedPages.store("\(session.userID)/\(name)", data: data, image: shown) }
        return "p:" + code
    }

    /// Borra una foto de perfil que ya no usás.
    func deleteProfilePhoto(_ avatar: String?) async {
        guard let avatar, avatar.hasPrefix("p:"), let base, let session else { return }
        let body = try? JSONSerialization.data(withJSONObject: ["prefixes": ["\(session.userID)/perfil-\(avatar.dropFirst(2)).jpg"]])
        _ = await Self.storageSend(Self.storageRequest(base, apiKey, session.accessToken, "DELETE", "object/\(Self.bucket)", body: body))
    }

    /// Al borrar tu cuenta: todas tus imágenes de esta comunidad.
    private func deleteMyPageImages() async {
        try? await refreshIfNeeded()
        guard let base, let session else { return }
        let listBody = try? JSONSerialization.data(withJSONObject: ["prefix": session.userID, "limit": 1000] as [String: Any])
        if let data = await Self.storageSend(Self.storageRequest(base, apiKey, session.accessToken, "POST",
                                                                  "object/list/\(Self.bucket)", body: listBody)),
           let items = try? JSONSerialization.jsonObject(with: data) as? [[String: Any]] {
            let names = items.compactMap { $0["name"] as? String }.map { "\(session.userID)/\($0)" }
            if !names.isEmpty {
                let body = try? JSONSerialization.data(withJSONObject: ["prefixes": names])
                _ = await Self.storageSend(Self.storageRequest(base, apiKey, session.accessToken, "DELETE",
                                                               "object/\(Self.bucket)", body: body))
            }
        }
        UserDefaults.standard.removeObject(forKey: scoped(Self.uploadedKey))
    }

    /// Imagen de una página de un amigo (o tuya). `path` = "idDeLaPersona/archivo.jpg".
    func pageImage(_ path: String) async -> UIImage? {
        if let cached = SharedPages.cached(path) { return cached }
        guard let base, isConfigured else { return nil }
        try? await refreshIfNeeded()
        guard let session else { return nil }
        let safe = path.addingPercentEncoding(withAllowedCharacters: .urlPathAllowed) ?? path
        guard let data = await Self.storageSend(Self.storageRequest(base, apiKey, session.accessToken, "GET",
                                                                     "object/authenticated/\(Self.bucket)/\(safe)")),
              let image = UIImage(data: data) else { return nil }
        SharedPages.store(path, data: data, image: image)
        return image
    }

    // MARK: Silenciar y bloquear (solo en este iPhone)

    private static let mutedKey = "community.muted"

    func isMuted(_ id: String) -> Bool { muted[id] != nil }

    /// Dejás de ver sus cosas, pero siguen siendo amigos.
    func mute(_ profile: CommunityProfile) {
        muted[profile.id] = profile.username
        UserDefaults.standard.set(muted, forKey: scoped(Self.mutedKey))
    }

    func unmute(_ id: String) {
        muted[id] = nil
        UserDefaults.standard.set(muted, forKey: scoped(Self.mutedKey))
    }

    /// Bloquear: deja de ser tu amigo (no ve más lo tuyo), lo silenciás y no te aparecen sus pedidos.
    func block(_ profile: CommunityProfile) async throws {
        mute(profile)
        try await remove(profile)
    }

    private func setV3(_ value: Bool) {
        hasV3 = value
        checkedV3 = true
        UserDefaults.standard.set(value, forKey: scoped("community.v3"))
    }

    /// Fecha de la base de datos ("2026-12-20T10:00:00.123+00:00").
    nonisolated static func date(_ text: String?) -> Date? {
        guard let text else { return nil }
        let f = ISO8601DateFormatter()
        f.formatOptions = [.withInternetDateTime, .withFractionalSeconds]
        return f.date(from: text) ?? ISO8601DateFormatter().date(from: text)
    }

    private func setV2(_ value: Bool) {
        hasProfileV2 = value
        checkedV2 = true
        UserDefaults.standard.set(value, forKey: scoped("community.v2"))
    }

    /// Cambiar tu nombre, bio, emoji o si compartís tus listas.
    func updateProfile(displayName: String, bio: String, avatar: String, shareLists: Bool) async throws {
        guard let session, hasProfileV2 else { throw CommunityError.notLoggedIn }
        let sharingChanged = (me?.shareLists ?? true) != shareLists
        _ = try await rest("PATCH", "profiles?id=eq.\(session.userID)", body: [
            "display_name": displayName.trimmingCharacters(in: .whitespacesAndNewlines),
            "bio": bio.trimmingCharacters(in: .whitespacesAndNewlines),
            "avatar": ProfilePhoto.clean(avatar),
            "share_lists": shareLists,
        ] as [String: Any], prefer: "return=minimal")
        await loadMe()
        if sharingChanged { await syncAfterLogin() }
    }

    /// El perfil de un amigo (con sus datos, si la base de datos está actualizada).
    func profile(id: String) async throws -> CommunityProfile? {
        let list: [CommunityProfile] = try await rest("GET", "profiles?id=eq.\(id)&select=\(profileColumns)") ?? []
        return list.first
    }

    /// Todo lo de un amigo: comentarios, puntajes y (si las comparte) sus listas.
    func activity(of userID: String) async throws -> [RemoteReview] {
        try await rest("GET", "reviews?select=\(reviewColumns)&user_id=eq.\(userID)&order=updated_at.desc&limit=300") ?? []
    }

    private func setMe(_ profile: CommunityProfile) {
        me = profile
        if let data = try? JSONEncoder().encode(profile) { UserDefaults.standard.set(data, forKey: scoped(Self.profileKey)) }
    }

    private func makeSession(_ r: AuthResponse, email: String) -> Session? {
        guard let token = r.accessToken, let refresh = r.refreshToken, let user = r.user else { return nil }
        return Session(accessToken: token, refreshToken: refresh,
                       expiresAt: Date().timeIntervalSince1970 + (r.expiresIn ?? 3600),
                       userID: user.id, email: user.email ?? email)
    }

    private func store(_ s: Session) {
        session = s
        expiredMail = nil
        if let data = try? JSONEncoder().encode(s) { SecretBox.set(data, service: Self.secretService, account: Self.sessionAccount(activeID)) }
    }

    /// El mail de la cuenta si la sesión venció sola (cambiaste la contraseña en otro teléfono, por ejemplo):
    /// se pide entrar de nuevo, con el mail ya escrito.
    private(set) var expiredMail: String?
    /// La renovación que está en camino: si varios pedidos la necesitan a la vez, se hace una sola.
    @ObservationIgnored private var refreshing: Task<Void, Error>?

    /// La "llave" de la sesión dura una hora: antes de que venza se pide otra.
    private func refreshIfNeeded() async throws {
        if let refreshing {
            try await refreshing.value
            // Si mientras tanto cambiaste de servidor, la sesión es otra.
            return try await refreshIfNeeded()
        }
        guard let s = session else { throw CommunityError.notLoggedIn }
        guard Date().timeIntervalSince1970 > s.expiresAt - 120 else { return }
        let task = Task {
            defer { refreshing = nil }
            try await renew(s)
        }
        refreshing = task
        try await task.value
    }

    private func renew(_ old: Session) async throws {
        var s = old
        let r: AuthResponse
        do {
            r = try await auth("token?grant_type=refresh_token", ["refresh_token": s.refreshToken])
        } catch CommunityError.server(let why) where why.hasPrefix("código 400") || why.hasPrefix("código 403") {
            // La sesión ya no vale (no es un problema de internet): hay que entrar de nuevo.
            if session?.refreshToken == old.refreshToken {
                signOut()
                expiredMail = old.email
            }
            throw CommunityError.notLoggedIn
        }
        // Saliste o cambiaste de servidor mientras se pedía.
        guard session?.refreshToken == old.refreshToken else { throw CommunityError.notLoggedIn }
        guard let token = r.accessToken, let refresh = r.refreshToken else {
            signOut()
            throw CommunityError.notLoggedIn
        }
        s.accessToken = token
        s.refreshToken = refresh
        s.expiresAt = Date().timeIntervalSince1970 + (r.expiresIn ?? 3600)
        store(s)
    }

    // MARK: Amigos

    private struct Follow: Decodable { let follower: String; let followee: String }

    func loadFriends() async {
        guard let session else { return }
        let me = session.userID
        guard let follows: [Follow] = try? await rest("GET", "follows?select=follower,followee&or=(follower.eq.\(me),followee.eq.\(me))") else { return }
        let iFollow = Set(follows.filter { $0.follower == me }.map(\.followee))
        let followMe = Set(follows.filter { $0.followee == me }.map(\.follower))
        let ids = iFollow.union(followMe)
        guard !ids.isEmpty else {
            friends = []; requests = []; pending = []
            return
        }
        // Sin internet se sigue viendo lo último.
        guard let list: [CommunityProfile] = try? await rest("GET", "profiles?select=\(profileColumns)&id=in.(\(ids.joined(separator: ",")))") else { return }
        let sorted = list.sorted { $0.username < $1.username }
        friends = sorted.filter { iFollow.contains($0.id) && followMe.contains($0.id) }
        requests = sorted.filter { followMe.contains($0.id) && !iFollow.contains($0.id) && !isMuted($0.id) }
        pending = sorted.filter { iFollow.contains($0.id) && !followMe.contains($0.id) }
    }

    /// Agregar a alguien por su nombre de usuario. Devuelve su perfil, o nil si no existe.
    func add(username: String) async throws -> CommunityProfile? {
        let name = username.lowercased().trimmingCharacters(in: .whitespaces)
            .trimmingCharacters(in: CharacterSet(charactersIn: "@"))
        // Desde la 0.67 los perfiles no los ve cualquiera: se busca por el nombre exacto. Las bases de antes no
        // tienen esa función y se busca como siempre.
        let list: [CommunityProfile]
        if let rows: [CommunityProfile] = try? await rest("POST", "rpc/find_profile", body: ["name": name]) {
            list = rows
        } else {
            list = try await rest("GET", "profiles?select=id,username&username=eq.\(name)") ?? []
        }
        guard let found = list.first, found.id != session?.userID else { return nil }
        try await follow(found)
        return found
    }

    func follow(_ profile: CommunityProfile) async throws {
        guard let session else { throw CommunityError.notLoggedIn }
        _ = try await rest("POST", "follows?on_conflict=follower,followee",
                           body: ["follower": session.userID, "followee": profile.id],
                           prefer: "resolution=ignore-duplicates,return=minimal")
        await loadFriends()
    }

    func remove(_ profile: CommunityProfile) async throws {
        guard let session else { throw CommunityError.notLoggedIn }
        _ = try await rest("DELETE", "follows?follower=eq.\(session.userID)&followee=eq.\(profile.id)",
                           prefer: "return=minimal")
        await loadFriends()
    }

    // MARK: Comentarios y puntajes

    private var reviewColumns: String {
        hasProfileV2
            ? "user_id,comic_key,cv_id,metron_id,kind,title,cover_url,rating,thumbs,comment,status,updated_at,profiles(username,avatar)"
                + (hasV3 ? ",spoiler" : "") + (hasV4 ? ",pages" : "")
            : "user_id,comic_key,cv_id,metron_id,kind,title,cover_url,rating,thumbs,comment,updated_at,profiles(username)"
    }
    /// Solo filas con comentario, páginas o puntaje (no las que son solo "está en su lista").
    private var onlyOpinions: String {
        "or=(comment.not.is.null,rating.not.is.null,thumbs.not.is.null" + (hasV4 ? ",pages.not.is.null)" : ")")
    }

    /// Lo último que comentaron tus amigos y vos, todo junto (la base de datos solo devuelve lo de tus amigos y lo tuyo).
    func feed() async throws -> [RemoteReview] {
        guard session != nil else { throw CommunityError.notLoggedIn }
        let list: [RemoteReview] = try await rest("GET", "reviews?select=\(reviewColumns)&\(onlyOpinions)&order=updated_at.desc&limit=120") ?? []
        return list.filter { !isMuted($0.userId) }
    }

    /// Lo que dijeron tus amigos de un cómic o serie (por ejemplo "issue-123").
    func reviews(for comicKey: String) async throws -> [RemoteReview] {
        guard let session else { throw CommunityError.notLoggedIn }
        let key = comicKey.addingPercentEncoding(withAllowedCharacters: .alphanumerics.union(CharacterSet(charactersIn: "-_"))) ?? comicKey
        let list: [RemoteReview] = try await rest("GET", "reviews?select=\(reviewColumns)&comic_key=eq.\(key)&user_id=neq.\(session.userID)&\(onlyOpinions)&order=updated_at.desc") ?? []
        return list.filter { !isMuted($0.userId) }
    }

    /// Comentarios de varias personas sobre varios cómics (por ejemplo, los miembros de un club).
    /// La base de datos solo devuelve los de tus amigos.
    func reviews(users: [String], keys: [String]) async throws -> [RemoteReview] {
        let safe = keys.filter { k in !k.isEmpty && k.allSatisfy { $0.isLetter || $0.isNumber || $0 == "-" } }.prefix(150)
        guard !users.isEmpty, !safe.isEmpty else { return [] }
        let list: [RemoteReview] = try await rest("GET", "reviews?select=\(reviewColumns)&user_id=in.(\(users.joined(separator: ",")))&comic_key=in.(\(safe.joined(separator: ",")))&comment=not.is.null&order=updated_at.desc&limit=100") ?? []
        return list.filter { !isMuted($0.userId) }
    }

    /// Sube (o borra) tu comentario y puntaje de un cómic.
    func push(_ entry: RealLibrary.Entry?, key: String) async {
        await pushElsewhere(entry, key: key)
        guard session != nil, me != nil else { return }
        if let entry, hasV4, entry.pages != nil, let base {
            try? await refreshIfNeeded()
            if let s = self.session { await Self.uploadPages(of: entry, base: base, key: apiKey, session: s, space: activeID) }
        }
        guard let session else { return }
        if let entry, shouldShare(entry) {
            _ = try? await rest("POST", "reviews?on_conflict=user_id,comic_key", body: [row(entry, user: session.userID)],
                                prefer: "resolution=merge-duplicates,return=minimal")
        } else {
            let k = key.addingPercentEncoding(withAllowedCharacters: .alphanumerics.union(CharacterSet(charactersIn: "-_"))) ?? key
            _ = try? await rest("DELETE", "reviews?user_id=eq.\(session.userID)&comic_key=eq.\(k)", prefer: "return=minimal")
        }
    }

    /// Al entrar: sube todos tus comentarios y puntajes, y carga tus amigos.
    func syncAfterLogin() async {
        guard session != nil, me != nil else { return }
        // Primero tu progreso: en un teléfono nuevo trae lo tuyo antes de contarles a tus amigos cuánto leíste.
        await AccountProgress.shared.sync()
        if AccountProgress.shared.holdsSharing {
            await loadFriends()
            return
        }
        let entries = Array(RealLibrary.shared.entries.values)
        if hasV4, let base {
            try? await refreshIfNeeded()
            if let s = self.session {
                for entry in entries where entry.pages != nil {
                    await Self.uploadPages(of: entry, base: base, key: apiKey, session: s, space: activeID)
                }
            }
        }
        guard let session else { return }
        let rows = entries.filter(shouldShare).map { row($0, user: session.userID) }
        if !rows.isEmpty {
            _ = try? await rest("POST", "reviews?on_conflict=user_id,comic_key", body: rows,
                                prefer: "resolution=merge-duplicates,return=minimal")
        }
        if hasProfileV2 {
            // Si dejaste de compartir tus listas, se borran las filas que eran solo "está en mi lista".
            if !sharesLists {
                _ = try? await rest("DELETE", "reviews?user_id=eq.\(session.userID)&comment=is.null&rating=is.null&thumbs=is.null" + (hasV4 ? "&pages=is.null" : ""),
                                    prefer: "return=minimal")
            }
            // Cuántos leíste (para tu perfil).
            let read = entries.filter { $0.status == .read && $0.isIssue }.count
            _ = try? await rest("PATCH", "profiles?id=eq.\(session.userID)", body: ["read_count": read], prefer: "return=minimal")
        }
        await loadFriends()
        if hasV3 { await SocialStore.shared.syncMyProgress() }
        if hasV5 { await SharedStatsStore.sync() }
    }

    var sharesLists: Bool { hasProfileV2 && (me?.shareLists ?? true) }

    /// Qué se sube: lo que tiene comentario o puntaje y, si compartís tus listas, también lo que está en una lista.
    private func shouldShare(_ e: RealLibrary.Entry) -> Bool {
        e.review != nil || e.rating != nil || e.thumbs != nil || (hasV4 && e.pages != nil) || (sharesLists && e.status != nil)
    }

    private func row(_ e: RealLibrary.Entry, user: String) -> [String: Any] {
        Self.row(e, user: user, v2: hasProfileV2, v3: hasV3, v4: hasV4, shares: sharesLists)
    }

    /// Lo mismo que `push`, en tus otras comunidades (en las que tenés la sesión abierta).
    /// Así tus amigos de cada una ven tu comentario sin que tengas que abrirla.
    private func pushElsewhere(_ entry: RealLibrary.Entry?, key: String) async {
        let defaults = UserDefaults.standard
        for space in spaces where space.id != activeID {
            guard let profileData = defaults.data(forKey: Self.scoped(Self.profileKey, space.id)),
                  let profile = try? JSONDecoder().decode(CommunityProfile.self, from: profileData),
                  let remote = await otherSession(space) else { continue }
            let v2 = defaults.bool(forKey: Self.scoped("community.v2", space.id))
            let v3 = defaults.bool(forKey: Self.scoped("community.v3", space.id))
            let v4 = defaults.bool(forKey: Self.scoped("community.v4", space.id))
            let shares = v2 && (profile.shareLists ?? true)
            let share = entry.map { e in
                e.review != nil || e.rating != nil || e.thumbs != nil || (v4 && e.pages != nil) || (shares && e.status != nil)
            } ?? false
            if let entry, share {
                if v4 { await Self.uploadPages(of: entry, base: remote.base, key: space.key, session: remote.session, space: space.id) }
                let body = [Self.row(entry, user: remote.session.userID, v2: v2, v3: v3, v4: v4, shares: shares)]
                _ = try? await Self.request(remote.base, space.key, remote.session.accessToken, "POST",
                                            "reviews?on_conflict=user_id,comic_key", body: body,
                                            prefer: "resolution=merge-duplicates,return=minimal")
            } else {
                let k = key.addingPercentEncoding(withAllowedCharacters: .alphanumerics.union(CharacterSet(charactersIn: "-_"))) ?? key
                _ = try? await Self.request(remote.base, space.key, remote.session.accessToken, "DELETE",
                                            "reviews?user_id=eq.\(remote.session.userID)&comic_key=eq.\(k)", prefer: "return=minimal")
            }
        }
    }

    /// La sesión guardada de otra comunidad (renovada si hace falta), o nil si no entraste ahí.
    private func otherSession(_ space: Space) async -> (base: URL, session: Session)? {
        var text = space.url.trimmingCharacters(in: .whitespacesAndNewlines)
        while text.hasSuffix("/") { text.removeLast() }
        guard let base = URL(string: text), base.scheme == "https",
              let data = SecretBox.data(service: Self.secretService, account: Self.sessionAccount(space.id)),
              var s = try? JSONDecoder().decode(Session.self, from: data) else { return nil }
        if Date().timeIntervalSince1970 > s.expiresAt - 120 {
            guard let url = URL(string: base.absoluteString + "/auth/v1/token?grant_type=refresh_token") else { return nil }
            var request = URLRequest(url: url)
            request.httpMethod = "POST"
            request.httpBody = try? JSONSerialization.data(withJSONObject: ["refresh_token": s.refreshToken])
            request.setValue(space.key, forHTTPHeaderField: "apikey")
            request.setValue("application/json", forHTTPHeaderField: "Content-Type")
            request.timeoutInterval = 30
            guard let (body, response) = try? await URLSession.shared.data(for: request),
                  (200..<300).contains((response as? HTTPURLResponse)?.statusCode ?? 0),
                  let r = try? Self.decoder.decode(AuthResponse.self, from: body),
                  let token = r.accessToken, let refresh = r.refreshToken else { return nil }
            s.accessToken = token
            s.refreshToken = refresh
            s.expiresAt = Date().timeIntervalSince1970 + (r.expiresIn ?? 3600)
            if let saved = try? JSONEncoder().encode(s) {
                SecretBox.set(saved, service: Self.secretService, account: Self.sessionAccount(space.id))
            }
        }
        return (base, s)
    }

    private static func request(_ base: URL, _ key: String, _ token: String, _ method: String, _ path: String,
                                body: Any? = nil, prefer: String? = nil) async throws {
        guard let url = URL(string: base.absoluteString + "/rest/v1/" + path) else { return }
        var request = URLRequest(url: url)
        request.httpMethod = method
        request.setValue(key, forHTTPHeaderField: "apikey")
        request.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization")
        request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        if let prefer { request.setValue(prefer, forHTTPHeaderField: "Prefer") }
        if let body { request.httpBody = try JSONSerialization.data(withJSONObject: body) }
        request.timeoutInterval = 30
        _ = try await URLSession.shared.data(for: request)
    }

    private static func row(_ e: RealLibrary.Entry, user: String, v2 hasProfileV2: Bool, v3 hasV3: Bool, v4 hasV4: Bool,
                            shares sharesLists: Bool) -> [String: Any] {
        var row: [String: Any] = [
            "user_id": user,
            "comic_key": e.key,
            "kind": e.isArc ? "arc" : (e.isSeries ? "series" : "issue"),
            "title": e.title,
            "updated_at": ISO8601DateFormatter().string(from: Date(timeIntervalSince1970: e.reviewDate ?? e.updated)),
        ]
        if e.id > 0 { row["cv_id"] = e.id } else { row["metron_id"] = -e.id }
        // Lo que no tiene valor va vacío (null), para que también se borre allá.
        row["cover_url"] = e.coverURL.map { $0 as Any } ?? NSNull()
        row["rating"] = e.rating.map { $0 as Any } ?? NSNull()
        row["thumbs"] = e.thumbs.map { $0 as Any } ?? NSNull()
        row["comment"] = e.review.map { $0 as Any } ?? NSNull()
        if hasProfileV2 {
            row["status"] = sharesLists ? (e.status.map { $0.rawValue as Any } ?? NSNull()) : NSNull()
        }
        if hasV3 { row["spoiler"] = e.spoiler ?? false }
        if hasV4 {
            // Las páginas van con el nombre de su imagen dentro de tu carpeta ("tuId/archivo.jpg").
            row["pages"] = e.pages.map { list in
                list.map { p -> [String: Any] in
                    var item: [String: Any] = ["page": p.page, "total": p.total]
                    if let note = p.note, !note.isEmpty { item["note"] = String(note.prefix(500)) }
                    if p.spoiler == true { item["spoiler"] = true }
                    // La imagen va en Storage, en tu carpeta: acá solo su nombre.
                    if let image = p.image { item["image"] = "\(user)/\(image)" }
                    return item
                } as Any
            } ?? NSNull()
        }
        return row
    }

    // MARK: Pedidos a Supabase

    private func auth<T: Decodable>(_ path: String, _ body: [String: Any]) async throws -> T {
        guard let base, isConfigured else { throw CommunityError.notConfigured }
        guard let url = URL(string: base.absoluteString + "/auth/v1/" + path) else { throw CommunityError.notConfigured }
        var request = URLRequest(url: url)
        request.httpMethod = "POST"
        request.httpBody = try JSONSerialization.data(withJSONObject: body)
        request.setValue(apiKey, forHTTPHeaderField: "apikey")
        request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        let data = try await send(request)
        return try Self.decoder.decode(T.self, from: data)
    }

    /// Pedido a las tablas. `path` es lo que va después de /rest/v1/.
    @discardableResult
    func rest<T: Decodable>(_ method: String, _ path: String, body: Any? = nil,
                                    prefer: String? = nil) async throws -> T? {
        guard let base, isConfigured else { throw CommunityError.notConfigured }
        try await refreshIfNeeded()
        guard let session, let url = URL(string: base.absoluteString + "/rest/v1/" + path) else {
            throw CommunityError.notLoggedIn
        }
        var request = URLRequest(url: url)
        request.httpMethod = method
        request.setValue(apiKey, forHTTPHeaderField: "apikey")
        request.setValue("Bearer \(session.accessToken)", forHTTPHeaderField: "Authorization")
        request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        if let prefer { request.setValue(prefer, forHTTPHeaderField: "Prefer") }
        if let body { request.httpBody = try JSONSerialization.data(withJSONObject: body) }
        let data = try await send(request)
        guard !data.isEmpty else { return nil }
        return try? Self.decoder.decode(T.self, from: data)
    }

    /// Para pedidos que no devuelven nada.
    @discardableResult
    func rest(_ method: String, _ path: String, body: Any? = nil, prefer: String? = nil) async throws -> Bool {
        let _: EmptyResponse? = try await rest(method, path, body: body, prefer: prefer)
        return true
    }

    private struct EmptyResponse: Decodable {}

    private func send(_ original: URLRequest) async throws -> Data {
        var request = original
        request.timeoutInterval = 30
        let result: (Data, URLResponse)
        do {
            result = try await URLSession.shared.data(for: request)
        } catch {
            throw CommunityError.network(error.localizedDescription)
        }
        let code = (result.1 as? HTTPURLResponse)?.statusCode ?? 0
        guard (200..<300).contains(code) else {
            let text = String(decoding: result.0.prefix(300), as: UTF8.self)
            if code == 401, text.localizedCaseInsensitiveContains("API key") { throw CommunityError.badKey }
            throw CommunityError.server("código \(code) \(text)")
        }
        return result.0
    }

    private static let decoder: JSONDecoder = {
        let d = JSONDecoder()
        d.keyDecodingStrategy = .convertFromSnakeCase
        return d
    }()
}
