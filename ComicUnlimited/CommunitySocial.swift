import SwiftUI
import UIKit
import Observation

// Lo nuevo de la comunidad (0.54), todo entre amigos (las reglas están en la base de datos, `CommunitySetup.v3`):
// - Respuestas y reacciones (🔥😂😢😮❤️) a los comentarios.
// - Aviso de spoiler en los comentarios.
// - Recomendar un cómic a un amigo.
// - Clubes de lectura (un arco, una lista o una ruta): el avance de cada miembro y sus comentarios.
// - Actividad: "Ana empezó / terminó …", medallas y rutas terminadas.
// - Rutas entre amigos: puntos y medallas de cada uno.
// La actividad y el avance en las rutas se comparten solo si "Compartir mis listas con mis amigos" está prendido.
// Las pantallas están en CommunitySocialViews.swift.

struct SocialAuthor: Codable, Hashable {
    let username: String?
    let avatar: String?
}

/// Una respuesta a un comentario.
struct ReplyItem: Codable, Identifiable, Hashable {
    let id: String
    let reviewUser: String
    let comicKey: String
    let author: String
    let body: String
    let spoiler: Bool?
    let createdAt: String?
    let who: SocialAuthor?

    var username: String { who?.username ?? "alguien" }
    var date: Date? { Community.date(createdAt) }
}

struct ReactionItem: Codable, Hashable {
    let reviewUser: String
    let comicKey: String
    let userId: String
    let emoji: String
}

/// Un cómic que te recomendó un amigo.
struct Recommendation: Codable, Identifiable, Hashable {
    let id: String
    let fromUser: String
    let toUser: String
    let comicKey: String
    let cvId: Int?
    let metronId: Int?
    let kind: String?
    let title: String
    let coverUrl: String?
    let note: String?
    var seen: Bool?
    let createdAt: String?
    let sender: SocialAuthor?

    var username: String { sender?.username ?? "alguien" }
    var date: Date? { Community.date(createdAt) }
}

enum ActivityVerb: String {
    case started = "empezo", finished = "termino", medal = "medalla", route = "ruta"
}

/// "Ana terminó X #1", "Ana ganó una medalla en Avengers"…
struct ActivityItem: Codable, Identifiable, Hashable {
    let id: String
    let userId: String
    let verb: String
    let comicKey: String?
    let cvId: Int?
    let kind: String?
    let title: String
    let coverUrl: String?
    let detail: String?
    let createdAt: String?
    let who: SocialAuthor?

    var username: String { who?.username ?? "alguien" }
    var date: Date? { Community.date(createdAt) }
    var action: String {
        switch ActivityVerb(rawValue: verb) {
        case .started: return "empezó"
        case .finished: return "terminó"
        case .medal: return "ganó una medalla en"
        case .route: return "terminó la ruta"
        case nil: return "leyó"
        }
    }
}

/// Un número de un club: código de Comic Vine, título y link de la tapa.
struct ClubItem: Codable, Hashable {
    let id: Int
    var t: String?
    var c: String?
}

struct Club: Codable, Identifiable, Hashable {
    let id: String
    let owner: String
    let name: String
    /// "arc", "list" o "route".
    let kind: String
    /// Código del arco, de la lista o de la ruta.
    let target: String
    let coverUrl: String?
    let items: [ClubItem]
    let createdAt: String?

    var kindLabel: String {
        switch kind {
        case "arc": return "Arco"
        case "route": return "Ruta"
        default: return "Lista"
        }
    }
}

struct ClubMember: Decodable, Identifiable, Hashable {
    let clubId: String
    let userId: String
    let readIds: [Int]
    let updatedAt: String?
    let who: SocialAuthor?

    var id: String { userId }
    var username: String { who?.username ?? "alguien" }
}

struct RouteProgressRow: Codable, Identifiable, Hashable {
    let userId: String
    let route: String
    let points: Int
    let medals: Int
    let eras: Int
    let issues: Int
    let who: SocialAuthor?

    var id: String { userId + "|" + route }
    var username: String { who?.username ?? "alguien" }
}

extension CommunityProfile {
    /// Perfil mínimo para mostrar la "foto" de alguien.
    static func of(_ id: String, _ author: SocialAuthor?) -> CommunityProfile {
        CommunityProfile(id: id, username: author?.username ?? "alguien", avatar: author?.avatar)
    }
}

@MainActor
@Observable
final class SocialStore {
    static let shared = SocialStore()
    static let emojis = ["🔥", "😂", "😢", "😮", "❤️"]

    /// Reacciones y cuántas respuestas tiene cada comentario ("usuario|cómic").
    private(set) var reactions: [String: [ReactionItem]] = [:]
    private(set) var replyCounts: [String: Int] = [:]
    /// Comentarios con spoiler que ya destapaste.
    var revealed: Set<String> = []

    /// Un comentario con spoilers queda tapado hasta tocarlo (los tuyos nunca: ya sabés qué dicen).
    func isHidden(_ review: RemoteReview) -> Bool {
        review.spoiler == true && !revealed.contains(review.id) && review.userId != community.session?.userID
    }

    private(set) var recommendations: [Recommendation] = []
    private(set) var repliesToMe: [ReplyItem] = []
    private(set) var activity: [ActivityItem] = []
    private(set) var clubs: [Club] = []
    private(set) var routeRows: [RouteProgressRow] = []

    private var community: Community { Community.shared }
    private var myID: String? { community.session?.userID }

    private init() {}

    // MARK: Novedades (0.56): aviso al abrir la app y número en la pestaña Comunidad

    /// Texto del aviso de arriba ("@ana te respondió · 1 recomendación nueva"), o nil.
    var newsBanner: String?
    private static let repliesSeenKey = "community.repliesSeen"
    /// Cambia cuando marcás las respuestas como vistas (para que se actualice el número).
    private var repliesSeenStamp = 0

    /// Respuestas que todavía no viste en la pestaña Comunidad.
    var newReplies: [ReplyItem] {
        _ = repliesSeenStamp
        let seen = UserDefaults.standard.double(forKey: community.scoped(Self.repliesSeenKey))
        return repliesToMe.filter { ($0.date?.timeIntervalSince1970 ?? 0) > seen }
    }

    /// El número rojo de la pestaña Comunidad.
    var badgeCount: Int {
        guard community.isLoggedIn, community.me != nil else { return 0 }
        return community.requests.count + (community.social ? unseenRecommendations + newReplies.count : 0)
    }

    /// Al abrir la app (o volver a ella): ¿hay algo nuevo?
    func checkNews() async {
        guard community.isLoggedIn, community.me != nil else { return }
        await community.loadFriends()
        if community.social {
            await loadRecommendations()
            await loadRepliesToMe()
        }
        var parts: [String] = []
        let replies = newReplies
        if replies.count == 1, let first = replies.first {
            parts.append("@\(first.username) te respondió")
        } else if replies.count > 1 {
            parts.append("\(replies.count) respuestas nuevas")
        }
        let recs = recommendations.filter { $0.seen != true }
        if recs.count == 1, let first = recs.first {
            parts.append("@\(first.username) te recomendó \(first.title)")
        } else if recs.count > 1 {
            parts.append("\(recs.count) recomendaciones nuevas")
        }
        let requests = community.requests
        if requests.count == 1, let first = requests.first {
            parts.append("@\(first.username) te quiere agregar")
        } else if requests.count > 1 {
            parts.append("\(requests.count) pedidos de amistad")
        }
        newsBanner = parts.isEmpty ? nil : parts.joined(separator: " · ")
    }

    /// Ya viste la pestaña Comunidad: las respuestas dejan de contar como nuevas.
    func markRepliesSeen() {
        UserDefaults.standard.set(Date().timeIntervalSince1970, forKey: community.scoped(Self.repliesSeenKey))
        repliesSeenStamp += 1
        newsBanner = nil
    }

    func reset() {
        newsBanner = nil
        reactions = [:]
        replyCounts = [:]
        revealed = []
        recommendations = []
        repliesToMe = []
        activity = []
        clubs = []
        routeRows = []
    }

    // MARK: Lo último que se vio, guardado en el iPhone (CommunityCache.swift)

    /// (Se llama mientras se arma `Community.shared`: por eso recibe los silenciados y no lo usa.)
    func restore(_ saved: CommunityCache, muted: Set<String>) {
        reactions = saved.reactions
        replyCounts = saved.replyCounts
        recommendations = saved.recommendations.filter { !muted.contains($0.fromUser) }
        repliesToMe = saved.replies.filter { !muted.contains($0.author) }
        activity = saved.activity.filter { !muted.contains($0.userId) }
        clubs = saved.clubs
        routeRows = saved.routeRows
    }

    func cache(account: String, feed: [RemoteReview], friends: [CommunityProfile], requests: [CommunityProfile],
               pending: [CommunityProfile]) -> CommunityCache {
        CommunityCache(account: account, savedAt: Date(), feed: feed, friends: friends, requests: requests, pending: pending,
                       recommendations: recommendations, replies: repliesToMe, activity: activity, clubs: clubs,
                       routeRows: routeRows, reactions: reactions, replyCounts: replyCounts,
                       groups: Groups.shared.mine, groupFeeds: Groups.shared.feeds.mapValues { Array($0.prefix(40)) })
    }

    static func key(_ user: String, _ comicKey: String) -> String { user + "|" + comicKey }

    static func encode(_ text: String) -> String {
        text.addingPercentEncoding(withAllowedCharacters: .alphanumerics.union(CharacterSet(charactersIn: "-_"))) ?? text
    }

    /// Las claves de cómic ("issue-123") se pueden poner tal cual en una lista `in.(…)`.
    private static func safeKey(_ key: String) -> Bool {
        !key.isEmpty && key.allSatisfy { $0.isLetter || $0.isNumber || $0 == "-" || $0 == "_" }
    }

    // MARK: Pantalla Comunidad

    /// Todo lo de la pestaña Comunidad, de una vez.
    func loadHome(feed: [RemoteReview]) async {
        guard community.social, let me = myID else { return }
        let pairs: [(String, String)] = feed.map { ($0.userId, $0.comicKey) }
            + RealLibrary.shared.reviews.prefix(40).map { (me, $0.key) }
        await loadReactions(for: pairs)
        await loadRecommendations()
        await loadRepliesToMe()
        await loadActivity()
        await loadClubs()
        await syncMyProgress()
        await SharedStatsStore.sync()
        await loadRouteRows()
        await syncAllClubs()
    }

    // MARK: Reacciones y respuestas

    func loadReactions(for pairs: [(String, String)]) async {
        guard community.social, !pairs.isEmpty else { return }
        let keys = Array(Set(pairs.map(\.1).filter(Self.safeKey)))
        guard !keys.isEmpty else { return }
        if keys.count > 80 {
            for start in stride(from: 0, to: keys.count, by: 80) {
                let some = Set(keys[start..<min(start + 80, keys.count)])
                await loadReactions(for: pairs.filter { some.contains($0.1) })
            }
            return
        }
        let filter = "comic_key=in.(\(keys.joined(separator: ",")))"
        struct ReplyRef: Decodable { let reviewUser: String; let comicKey: String }
        // Sin internet quedan las que ya se veían.
        guard let found: [ReactionItem] = try? await community.rest("GET", "reactions?select=review_user,comic_key,user_id,emoji&\(filter)&limit=2000"),
              let refs: [ReplyRef] = try? await community.rest("GET", "replies?select=review_user,comic_key&\(filter)&limit=2000") else { return }
        let wanted = Set(pairs.map { Self.key($0.0, $0.1) })
        for key in wanted {
            reactions[key] = []
            replyCounts[key] = 0
        }
        for item in found {
            let key = Self.key(item.reviewUser, item.comicKey)
            if wanted.contains(key) { reactions[key, default: []].append(item) }
        }
        for ref in refs {
            let key = Self.key(ref.reviewUser, ref.comicKey)
            if wanted.contains(key) { replyCounts[key, default: 0] += 1 }
        }
    }

    func myReaction(user: String, comicKey: String) -> String? {
        guard let me = myID else { return nil }
        return reactions[Self.key(user, comicKey)]?.first { $0.userId == me }?.emoji
    }

    /// Poner, cambiar o sacar (nil) tu reacción.
    func react(_ emoji: String?, user: String, comicKey: String) async {
        guard community.social, let me = myID else { return }
        let key = Self.key(user, comicKey)
        var list = reactions[key] ?? []
        list.removeAll { $0.userId == me }
        if let emoji { list.append(ReactionItem(reviewUser: user, comicKey: comicKey, userId: me, emoji: emoji)) }
        reactions[key] = list
        if let emoji {
            _ = try? await community.rest("POST", "reactions?on_conflict=review_user,comic_key,user_id",
                                          body: [["review_user": user, "comic_key": comicKey, "user_id": me, "emoji": emoji]],
                                          prefer: "resolution=merge-duplicates,return=minimal")
        } else {
            _ = try? await community.rest("DELETE", "reactions?review_user=eq.\(user)&comic_key=eq.\(Self.encode(comicKey))&user_id=eq.\(me)",
                                          prefer: "return=minimal")
        }
    }

    static let replyColumns = "id,review_user,comic_key,author,body,spoiler,created_at,who:profiles!replies_author_fkey(username,avatar)"

    func replies(user: String, comicKey: String) async throws -> [ReplyItem] {
        let list: [ReplyItem] = try await community.rest("GET", "replies?select=\(Self.replyColumns)&review_user=eq.\(user)&comic_key=eq.\(Self.encode(comicKey))&order=created_at.asc&limit=300") ?? []
        return list.filter { !community.isMuted($0.author) }
    }

    func reply(_ text: String, spoiler: Bool, user: String, comicKey: String) async throws {
        guard let me = myID else { throw CommunityError.notLoggedIn }
        let clean = String(text.trimmingCharacters(in: .whitespacesAndNewlines).prefix(1000))
        guard !clean.isEmpty else { return }
        _ = try await community.rest("POST", "replies", body: [
            "review_user": user, "comic_key": comicKey, "author": me, "body": clean, "spoiler": spoiler,
        ] as [String: Any], prefer: "return=minimal")
        replyCounts[Self.key(user, comicKey), default: 0] += 1
    }

    func deleteReply(_ reply: ReplyItem) async throws {
        _ = try await community.rest("DELETE", "replies?id=eq.\(reply.id)", prefer: "return=minimal")
        let key = Self.key(reply.reviewUser, reply.comicKey)
        replyCounts[key] = max(0, (replyCounts[key] ?? 1) - 1)
        repliesToMe.removeAll { $0.id == reply.id }
    }

    /// Lo que te respondieron a tus comentarios.
    func loadRepliesToMe() async {
        guard community.social, let me = myID else { return }
        guard let list: [ReplyItem] = try? await community.rest("GET", "replies?select=\(Self.replyColumns)&review_user=eq.\(me)&author=neq.\(me)&order=created_at.desc&limit=20") else { return }
        repliesToMe = list.filter { !community.isMuted($0.author) }
    }

    // MARK: Recomendaciones

    static let recommendationColumns = "id,from_user,to_user,comic_key,cv_id,metron_id,kind,title,cover_url,note,seen,created_at,sender:profiles!recommendations_from_user_fkey(username,avatar)"

    var unseenRecommendations: Int { recommendations.filter { $0.seen != true }.count }

    func loadRecommendations() async {
        guard community.social, let me = myID else { return }
        guard let list: [Recommendation] = try? await community.rest("GET", "recommendations?select=\(Self.recommendationColumns)&to_user=eq.\(me)&order=created_at.desc&limit=30") else { return }
        recommendations = list.filter { !community.isMuted($0.fromUser) }
    }

    func recommend(_ entry: RealLibrary.Entry, to friends: [String], note: String) async throws {
        guard let me = myID else { throw CommunityError.notLoggedIn }
        let cleanNote = String(note.trimmingCharacters(in: .whitespacesAndNewlines).prefix(300))
        let rows: [[String: Any]] = friends.map { friend in
            var row: [String: Any] = [
                "from_user": me, "to_user": friend, "comic_key": entry.key,
                "kind": entry.isArc ? "arc" : (entry.isSeries ? "series" : "issue"),
                "title": String(entry.title.prefix(300)),
            ]
            if entry.id > 0 { row["cv_id"] = entry.id } else { row["metron_id"] = -entry.id }
            if let cover = entry.coverURL { row["cover_url"] = cover }
            if !cleanNote.isEmpty { row["note"] = cleanNote }
            return row
        }
        guard !rows.isEmpty else { return }
        _ = try await community.rest("POST", "recommendations", body: rows, prefer: "return=minimal")
    }

    func markSeen(_ item: Recommendation) async {
        guard item.seen != true, let index = recommendations.firstIndex(where: { $0.id == item.id }) else { return }
        recommendations[index].seen = true
        _ = try? await community.rest("PATCH", "recommendations?id=eq.\(item.id)", body: ["seen": true], prefer: "return=minimal")
    }

    func remove(_ item: Recommendation) async {
        recommendations.removeAll { $0.id == item.id }
        _ = try? await community.rest("DELETE", "recommendations?id=eq.\(item.id)", prefer: "return=minimal")
    }

    // MARK: Actividad

    static let activityColumns = "id,user_id,verb,comic_key,cv_id,kind,title,cover_url,detail,created_at,who:profiles!activity_user_id_fkey(username,avatar)"
    private static let postedKey = "community.activityPosted"

    func loadActivity() async {
        guard community.social, let me = myID else { return }
        guard let list: [ActivityItem] = try? await community.rest("GET", "activity?select=\(Self.activityColumns)&user_id=neq.\(me)&order=created_at.desc&limit=100") else { return }
        activity = list.filter { !community.isMuted($0.userId) }
    }

    /// Empezaste o terminaste un número: lo ven tus amigos (si compartís tus listas). Una sola vez por número.
    func postActivity(_ verb: ActivityVerb, entry: RealLibrary.Entry) async {
        guard community.social, community.sharesLists, let me = myID else { return }
        guard remember("\(verb.rawValue)|\(entry.key)") else { return }
        var row: [String: Any] = ["user_id": me, "verb": verb.rawValue, "comic_key": entry.key, "kind": "issue",
                                  "title": String(entry.title.prefix(300))]
        if entry.id > 0 { row["cv_id"] = entry.id }
        if let cover = entry.coverURL { row["cover_url"] = cover }
        _ = try? await community.rest("POST", "activity", body: row, prefer: "return=minimal")
    }

    private func postMilestone(_ verb: ActivityVerb, title: String, detail: String) async {
        guard community.social, community.sharesLists, let me = myID else { return }
        _ = try? await community.rest("POST", "activity", body: [
            "user_id": me, "verb": verb.rawValue, "title": String(title.prefix(300)), "detail": String(detail.prefix(200)),
        ], prefer: "return=minimal")
    }

    /// Anota lo que ya se publicó (para no repetirlo). Devuelve false si ya estaba.
    private func remember(_ mark: String) -> Bool {
        var posted = UserDefaults.standard.stringArray(forKey: Community.shared.scoped(Self.postedKey)) ?? []
        guard !posted.contains(mark) else { return false }
        posted.append(mark)
        if posted.count > 800 { posted.removeFirst(posted.count - 800) }
        UserDefaults.standard.set(posted, forKey: Community.shared.scoped(Self.postedKey))
        return true
    }

    // MARK: Rutas entre amigos

    static let routeColumns = "user_id,route,points,medals,eras,issues,who:profiles!route_progress_user_id_fkey(username,avatar)"
    private static let routeSentKey = "community.routeProgress"

    /// Sube tus puntos de cada ruta (solo si cambiaron). Si ganaste una medalla o terminaste una ruta, lo cuenta.
    func syncMyProgress() async {
        guard community.social, !AccountProgress.shared.holdsSharing, let me = myID else { return }
        var sent = UserDefaults.standard.dictionary(forKey: Community.shared.scoped(Self.routeSentKey)) as? [String: String] ?? [:]
        guard community.sharesLists else {
            // No compartís tus listas: se borra tu avance de las rutas (una vez).
            if !sent.isEmpty {
                _ = try? await community.rest("DELETE", "route_progress?user_id=eq.\(me)", prefer: "return=minimal")
                UserDefaults.standard.removeObject(forKey: Community.shared.scoped(Self.routeSentKey))
            }
            return
        }
        let read = GuideProgress.shared.readSet()
        var rows: [[String: Any]] = []
        var milestones: [(ActivityVerb, String, String)] = []
        for info in RouteInfo.all {
            guard let route = GuideRoutesStore.route(info.id) else { continue }
            let score = GuideProgress.shared.score(route, read)
            let signature = "\(score.points)|\(score.medals)|\(score.issues)|\(score.eras)|\(score.routesDone)"
            let old = sent[info.id]
            if old == signature || (old == nil && score.issues == 0) { continue }
            if let old {
                let parts = old.split(separator: "|").map { Int($0) ?? 0 }
                let oldMedals = parts.count > 1 ? parts[1] : 0
                let oldDone = parts.count > 4 ? parts[4] : 0
                if score.routesDone == 1 && oldDone == 0 {
                    milestones.append((.route, route.title, "¡Leyó todo lo esencial!"))
                } else if score.medals > oldMedals {
                    milestones.append((.medal, route.title, "\(score.medals) de \(score.eras) medallas"))
                }
            }
            rows.append(["user_id": me, "route": info.id, "points": score.points, "medals": score.medals,
                         "eras": score.eras, "issues": score.issues,
                         "updated_at": ISO8601DateFormatter().string(from: Date())])
            sent[info.id] = signature
        }
        guard !rows.isEmpty else { return }
        do {
            _ = try await community.rest("POST", "route_progress?on_conflict=user_id,route", body: rows,
                                         prefer: "resolution=merge-duplicates,return=minimal")
            UserDefaults.standard.set(sent, forKey: Community.shared.scoped(Self.routeSentKey))
            for (verb, title, detail) in milestones { await postMilestone(verb, title: title, detail: detail) }
        } catch {}
    }

    /// Puntos de vos y tus amigos en todas las rutas.
    func loadRouteRows() async {
        guard community.social else { return }
        guard let rows: [RouteProgressRow] = try? await community.rest("GET", "route_progress?select=\(Self.routeColumns)&order=points.desc&limit=500") else { return }
        routeRows = rows
    }

    /// Puntos de vos y tus amigos en una ruta.
    func ranking(route: String) async -> [RouteProgressRow] {
        guard community.social else { return [] }
        await syncMyProgress()
        return (try? await community.rest("GET", "route_progress?select=\(Self.routeColumns)&route=eq.\(Self.encode(route))&order=points.desc&limit=50")) ?? []
    }

    // MARK: Clubes de lectura

    static let clubColumns = "id,owner,name,kind,target,cover_url,items,created_at"
    static let memberColumns = "club_id,user_id,read_ids,updated_at,who:profiles!club_members_user_id_fkey(username,avatar)"
    private static let clubSentKey = "community.clubProgress"

    func loadClubs() async {
        guard community.social else { return }
        guard let list: [Club] = try? await community.rest("GET", "clubs?select=\(Self.clubColumns)&order=created_at.desc&limit=50") else { return }
        clubs = list
    }

    func club(_ id: String) async throws -> Club? {
        let list: [Club] = try await community.rest("GET", "clubs?select=\(Self.clubColumns)&id=eq.\(id)") ?? []
        return list.first
    }

    func members(of clubID: String) async throws -> [ClubMember] {
        try await community.rest("GET", "club_members?select=\(Self.memberColumns)&club_id=eq.\(clubID)") ?? []
    }

    /// Lo que leíste de un club: tus archivos terminados, lo marcado en las rutas y lo que está en "Leído".
    func myReadIDs(_ items: [ClubItem]) -> [Int] {
        var read = GuideProgress.shared.readSet()
        for entry in RealLibrary.shared.entries.values where entry.isIssue && entry.status == .read && entry.id > 0 {
            read.insert(entry.id)
        }
        return items.map(\.id).filter { read.contains($0) }
    }

    /// Crea un club con vos y los amigos elegidos. Devuelve su código.
    func createClub(name: String, kind: String, target: String, cover: String?, items: [ClubItem],
                    friends: [String]) async throws -> String {
        guard let me = myID else { throw CommunityError.notLoggedIn }
        let cleanName = String(name.trimmingCharacters(in: .whitespacesAndNewlines).prefix(80))
        var body: [String: Any] = [
            "owner": me, "name": cleanName.isEmpty ? "Club de lectura" : cleanName, "kind": kind,
            "target": String(target.prefix(80)),
            "items": items.prefix(1000).map { item -> [String: Any] in
                var row: [String: Any] = ["id": item.id]
                if let t = item.t { row["t"] = String(t.prefix(200)) }
                if let c = item.c { row["c"] = c }
                return row
            },
        ]
        if let cover { body["cover_url"] = cover }
        struct Created: Decodable { let id: String }
        let made: [Created]? = try await community.rest("POST", "clubs", body: body, prefer: "return=representation")
        guard let id = made?.first?.id else { throw CommunityError.server("no se pudo crear el club") }
        let mine = myReadIDs(items)
        let rows: [[String: Any]] = ([me] + friends.filter { $0 != me }).map { user in
            ["club_id": id, "user_id": user, "read_ids": user == me ? mine : [Int]()]
        }
        _ = try await community.rest("POST", "club_members", body: rows, prefer: "return=minimal")
        await loadClubs()
        return id
    }

    func addMembers(_ friends: [String], to clubID: String) async throws {
        let rows: [[String: Any]] = friends.map { ["club_id": clubID, "user_id": $0, "read_ids": [Int]()] }
        guard !rows.isEmpty else { return }
        _ = try await community.rest("POST", "club_members?on_conflict=club_id,user_id", body: rows,
                                     prefer: "resolution=ignore-duplicates,return=minimal")
    }

    func removeMember(_ userID: String, from clubID: String) async throws {
        _ = try await community.rest("DELETE", "club_members?club_id=eq.\(clubID)&user_id=eq.\(userID)", prefer: "return=minimal")
        if userID == myID { clubs.removeAll { $0.id == clubID } }
    }

    func deleteClub(_ clubID: String) async throws {
        _ = try await community.rest("DELETE", "clubs?id=eq.\(clubID)", prefer: "return=minimal")
        clubs.removeAll { $0.id == clubID }
    }

    /// Sube qué leíste de un club (solo si cambió).
    func syncProgress(_ club: Club) async {
        guard community.social, let me = myID, !club.items.isEmpty else { return }
        let ids = myReadIDs(club.items)
        var sent = UserDefaults.standard.dictionary(forKey: Community.shared.scoped(Self.clubSentKey)) as? [String: String] ?? [:]
        let signature = ids.map(String.init).joined(separator: ",")
        guard sent[club.id] != signature else { return }
        do {
            _ = try await community.rest("PATCH", "club_members?club_id=eq.\(club.id)&user_id=eq.\(me)", body: [
                "read_ids": ids, "updated_at": ISO8601DateFormatter().string(from: Date()),
            ] as [String: Any], prefer: "return=minimal")
            sent[club.id] = signature
            UserDefaults.standard.set(sent, forKey: Community.shared.scoped(Self.clubSentKey))
        } catch {}
    }

    func syncAllClubs() async {
        for club in clubs { await syncProgress(club) }
    }
}
