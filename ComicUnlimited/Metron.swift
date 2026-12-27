import Foundation

// Conexión con Metron (metron.cloud), una base de datos de cómics hecha por la comunidad.
// La usamos en Próximos porque permite pedir "lo que sale entre tal y tal fecha" y filtrar por editorial.
// Uso personal y no comercial. Límite de Metron: unas 20 consultas por minuto y 5.000 por día.

/// Usuario y contraseña de Metron, guardados solo en este iPhone (la contraseña en el llavero, `SecretBox`).
enum MetronAccount {
    private static let userKey = "metron.user"
    static let service = "ComicUnlimited.metron"

    /// Copia en memoria para no ir al llavero en cada consulta.
    private static var cached: String?

    static var user: String { UserDefaults.standard.string(forKey: userKey) ?? "" }
    static var password: String {
        if let cached { return cached }
        let value = SecretBox.string(service: service, account: "password") ?? ""
        cached = value
        return value
    }
    /// La clave de Metron ("API token", 0.61): con ella no hace falta la contraseña.
    private static var cachedToken: String?
    static var token: String {
        if let cachedToken { return cachedToken }
        let value = SecretBox.string(service: service, account: "token") ?? ""
        cachedToken = value
        return value
    }
    static var isSet: Bool { !token.isEmpty || (!user.isEmpty && !password.isEmpty) }
    static var connectedLabel: String { user.isEmpty ? "Conectado con Metron" : "Conectado como \(user)" }

    /// Lo que se manda en cada consulta: la clave o, si no hay, usuario y contraseña.
    static var authorization: String {
        token.isEmpty ? "Basic " + Data("\(user):\(password)".utf8).base64EncodedString() : "Bearer \(token)"
    }

    /// Guarda la clave que dio la página de Metron y borra la contraseña, que ya no hace falta.
    static func save(token: String, user: String) {
        UserDefaults.standard.set(user, forKey: userKey)
        SecretBox.setString(token, service: service, account: "token")
        cachedToken = token
        SecretBox.set(nil, service: service, account: "password")
        cached = ""
    }

    static func save(user: String, password: String) {
        UserDefaults.standard.set(user.trimmingCharacters(in: .whitespacesAndNewlines), forKey: userKey)
        SecretBox.setString(password, service: service, account: "password")
        cached = password
        SecretBox.set(nil, service: service, account: "token")
        cachedToken = ""
    }

    static func forget() {
        UserDefaults.standard.removeObject(forKey: userKey)
        SecretBox.set(nil, service: service, account: "password")
        cached = ""
        SecretBox.set(nil, service: service, account: "token")
        cachedToken = ""
    }
}

enum MetronError: LocalizedError {
    case badLogin
    case tooManyRequests
    case server(String)
    case network(String)

    var errorDescription: String? {
        switch self {
        case .badLogin:
            return "Metron no acepta tu cuenta. Volvé a conectarla en Perfil → Configuración → Cuentas."
        case .tooManyRequests:
            return "Hicimos demasiadas consultas a Metron. Esperá un minuto y probá de nuevo."
        case .server(let message):
            return "Metron respondió con un error: \(message)"
        case .network(let message):
            return "No se pudo conectar con Metron. (\(message))"
        }
    }
}

struct MetronClient {
    let authorization = MetronAccount.authorization

    private static let session = URLSession(configuration: .ephemeral)

    /// Editoriales que se pueden elegir en Próximos: (texto del botón, nombre para Metron).
    static let publishers: [(label: String, query: String)] = [
        ("Marvel", "marvel"),
        ("DC", "dc comics"),
        ("Image", "image"),
        ("Dark Horse", "dark horse"),
        ("IDW", "idw"),
        ("BOOM!", "boom"),
        ("Dynamite", "dynamite"),
    ]

    /// Cómics que salen en comiquerías entre `from` y `to`. Si se pasa `publisher`, solo de esa editorial.
    func issues(from: Date, to: Date, publisher: String?, maxPages: Int = 6,
                onProgress: (@MainActor ([UpcomingIssue]) -> Void)? = nil) async throws -> [UpcomingIssue] {
        let day = ComicVineClient.dayFormatter
        var components = URLComponents(string: "https://metron.cloud/api/issue/")!
        var items = [
            URLQueryItem(name: "store_date_range_after", value: day.string(from: from)),
            URLQueryItem(name: "store_date_range_before", value: day.string(from: to)),
        ]
        if let publisher { items.append(URLQueryItem(name: "publisher_name", value: publisher)) }
        components.queryItems = items

        var next: URL? = components.url
        var all: [MetronIssue] = []
        // Un máximo de páginas, para cuidar el límite de Metron.
        var pages = 0
        while let url = next, pages < maxPages {
            let page: MetronPage = try await get(url)
            all += page.results
            next = page.next.flatMap { URL(string: $0) }
            pages += 1
            if let onProgress { await onProgress(convert(all)) }
        }

        return convert(all)
    }

    /// Pasa los datos de Metron al formato de la app (sin repetidos ni cómics sin fecha).
    private func convert(_ all: [MetronIssue]) -> [UpcomingIssue] {
        let day = ComicVineClient.dayFormatter
        var seen = Set<Int>()
        return all.compactMap { issue in
            guard seen.insert(issue.id).inserted,
                  let text = issue.storeDate,
                  let date = day.date(from: text) else { return nil }
            var series = issue.series?.name ?? "Sin título"
            if let volume = issue.series?.volume, volume > 1 { series += " (vol. \(volume))" }
            return UpcomingIssue(
                id: issue.id,
                series: series,
                number: issue.number ?? "",
                issueName: nil,
                date: date,
                coverURL: issue.image.flatMap { URL(string: $0) },
                link: nil,
                volumeID: nil,
                publisher: nil,
                metronID: issue.id
            )
        }
    }

    /// Manda datos a Metron (por ejemplo, "lo leí" con tus estrellas).
    func send<T: Decodable>(_ method: String, _ url: URL, body: [String: Any]) async throws -> T {
        var request = URLRequest(url: url)
        request.httpMethod = method
        request.httpBody = try JSONSerialization.data(withJSONObject: body)
        request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        return try await perform(request)
    }

    func get<T: Decodable>(_ url: URL) async throws -> T {
        try await perform(URLRequest(url: url))
    }

    private func perform<T: Decodable>(_ original: URLRequest) async throws -> T {
        var request = original
        request.timeoutInterval = 60
        request.setValue(authorization, forHTTPHeaderField: "Authorization")
        request.setValue("application/json", forHTTPHeaderField: "Accept")
        request.setValue("ComicUnlimited/0.4 (app personal, uso no comercial)", forHTTPHeaderField: "User-Agent")

        let fetched: (Data, URLResponse)
        do {
            fetched = try await Self.session.data(for: request)
        } catch {
            throw MetronError.network(error.localizedDescription)
        }
        let (data, response) = fetched
        let code = (response as? HTTPURLResponse)?.statusCode ?? 0
        switch code {
        case 200, 201: break
        case 401, 403: throw MetronError.badLogin
        case 429: throw MetronError.tooManyRequests
        default: throw MetronError.server("código \(code)")
        }

        let decoder = JSONDecoder()
        decoder.keyDecodingStrategy = .convertFromSnakeCase
        do {
            return try decoder.decode(T.self, from: data)
        } catch {
            throw MetronError.server("no se pudo leer la respuesta")
        }
    }
}

// MARK: - Cómo vienen los datos de Metron

struct MetronPage: Decodable {
    let count: Int?
    let next: String?
    let results: [MetronIssue]
}

struct MetronIssue: Decodable {
    let id: Int
    let series: MetronSeries?
    let number: String?
    let issue: String?
    let storeDate: String?
    let image: String?
}

struct MetronSeries: Decodable {
    let id: Int?
    let name: String?
    let volume: Int?
}

// MARK: - Ficha completa de un número

/// Un número de Metron con todos sus datos (para la ficha de Próximos).
struct MetronIssueDetail: Decodable {
    struct Named: Decodable { let id: Int?; let name: String? }
    struct Series: Decodable { let id: Int?; let name: String?; let volume: Int?; let yearBegan: Int? }
    struct Credit: Decodable { let creator: String?; let role: [Named]? }

    let id: Int
    let publisher: Named?
    let series: Series?
    let number: String?
    let title: String?
    let name: [String]?
    let coverDate: String?
    let storeDate: String?
    let price: Flexible?
    let priceCurrency: String?
    let page: Int?
    let desc: String?
    let image: String?
    let credits: [Credit]?
    let cvId: Int?
    /// Promedio de la comunidad de Metron (1 a 5) y cuántos votaron.
    let averageRating: Flexible?
    let ratingCount: Int?

    /// Metron manda el precio a veces como texto ("4.99") y a veces como número.
    struct Flexible: Decodable {
        let text: String
        init(from decoder: Decoder) throws {
            let c = try decoder.singleValueContainer()
            if let s = try? c.decode(String.self) { text = s }
            else if let d = try? c.decode(Double.self) { text = String(format: "%.2f", d) }
            else { text = "" }
        }
    }
}

extension MetronClient {
    func issueDetail(id: Int) async throws -> MetronIssueDetail {
        try await get(URL(string: "https://metron.cloud/api/issue/\(id)/")!)
    }
}
