import Foundation

// Lo último que se vio en Comunidad, guardado en el iPhone: al abrir la app aparece enseguida y se actualiza
// por detrás. Un archivo por comunidad, atado a tu cuenta; no lleva contraseñas ni la sesión, no va a las
// copias de seguridad y se borra al cerrar sesión, sacar la comunidad o borrar la cuenta.

struct CommunityCache: Codable {
    /// De qué cuenta es (no se muestra con otra).
    let account: String
    let savedAt: Date
    var feed: [RemoteReview]
    var friends: [CommunityProfile]
    var requests: [CommunityProfile]
    var pending: [CommunityProfile]
    var recommendations: [Recommendation]
    var replies: [ReplyItem]
    var activity: [ActivityItem]
    var clubs: [Club]
    var routeRows: [RouteProgressRow]
    var reactions: [String: [ReactionItem]]
    var replyCounts: [String: Int]
    /// Tus comunidades y lo último de cada una (0.67).
    var groups: [CommunityGroup]?
    var groupFeeds: [String: [RemoteReview]]?

    private static func file(_ space: String) -> URL {
        let folder = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
            .appendingPathComponent("comunidad", isDirectory: true)
        let safe = space.filter { $0.isLetter || $0.isNumber || $0 == "-" }
        return folder.appendingPathComponent("ultimo-\(safe).json")
    }

    static func load(space: String, account: String) -> CommunityCache? {
        guard let data = try? Data(contentsOf: file(space)),
              let saved = try? JSONDecoder().decode(CommunityCache.self, from: data), saved.account == account else { return nil }
        return saved
    }

    func save(space: String) {
        guard let data = try? JSONEncoder().encode(self) else { return }
        var url = Self.file(space)
        try? FileManager.default.createDirectory(at: url.deletingLastPathComponent(), withIntermediateDirectories: true)
        try? data.write(to: url, options: [.atomic, .completeFileProtectionUntilFirstUserAuthentication])
        var values = URLResourceValues()
        values.isExcludedFromBackup = true
        try? url.setResourceValues(values)
    }

    static func remove(space: String) {
        try? FileManager.default.removeItem(at: file(space))
    }
}
