import SwiftUI

// Comunidades (0.67): grupos adentro del servidor común. Se entra solo con una invitación (código, mensaje o QR) y
// cada miembro ve los comentarios, puntajes e imágenes de los demás, sin tener que agregarse como amigos.
// Las listas y las estadísticas siguen siendo solo para amigos. (En Android: CommunityGroups.kt.)

struct GroupMember: Codable, Hashable, Identifiable {
    struct Person: Codable, Hashable {
        let username: String?
        var displayName: String?
        var avatar: String?
    }
    let userId: String
    let owner: Bool
    let shares: Bool
    let profiles: Person?

    var id: String { userId }
    var username: String { profiles?.username ?? "alguien" }
    var profile: CommunityProfile {
        CommunityProfile(id: userId, username: username, displayName: profiles?.displayName, avatar: profiles?.avatar)
    }
}

struct CommunityGroup: Codable, Hashable, Identifiable {
    let id: String
    let name: String
    let emoji: String?
    let code: String
    let communityMembers: [GroupMember]

    /// Primero quien administra; después, por nombre.
    var members: [GroupMember] {
        communityMembers.sorted { $0.owner != $1.owner ? $0.owner : $0.username < $1.username }
    }
    @MainActor private var mine: GroupMember? {
        let me = Community.shared.session?.userID
        return communityMembers.first { $0.userId == me }
    }
    /// La administrás vos.
    @MainActor var isOwner: Bool { mine?.owner == true }
    /// Tus comentarios y puntajes se ven acá.
    @MainActor var showsMine: Bool { mine?.shares != false }
    var icon: String { Groups.icon(emoji) }
    var membersText: String { communityMembers.count == 1 ? "Solo vos, por ahora" : "\(communityMembers.count) miembros" }
    /// Lo que se comparte: con el prefijo, la app lo encuentra aunque se copie el mensaje entero.
    var invite: String { Groups.prefix + code }
}

/// Una denuncia que le llegó a quien administra.
struct GroupReport: Codable, Hashable, Identifiable {
    let reviewUser: String
    let comicKey: String
    let reason: String?
    let reporter: String
    var id: String { "\(reviewUser)|\(comicKey)|\(reporter)" }
}

@MainActor
@Observable
final class Groups {
    static let shared = Groups()
    nonisolated static let prefix = "CUC-"

    private(set) var mine: [CommunityGroup] = []
    /// Lo último que se vio de cada comunidad.
    private(set) var feeds: [String: [RemoteReview]] = [:]
    private(set) var loaded = false

    private var community: Community { Community.shared }
    var available: Bool { community.isLoggedIn && community.me != nil && community.hasV6 }

    nonisolated static func icon(_ emoji: String?) -> String {
        let text = emoji?.trimmingCharacters(in: .whitespaces) ?? ""
        return text.isEmpty ? "💬" : text
    }

    func group(_ id: String) -> CommunityGroup? { mine.first { $0.id == id } }

    func reset() {
        mine = []
        feeds = [:]
        loaded = false
    }

    func restore(_ groups: [CommunityGroup], feeds saved: [String: [RemoteReview]]) {
        mine = groups
        feeds = saved
    }

    /// El código de una invitación, aunque venga adentro de un mensaje entero.
    nonisolated static func code(_ text: String) -> String? {
        if let found = text.range(of: "CUC-[A-Za-z0-9]{10}\\b", options: [.regularExpression, .caseInsensitive]) {
            return String(text[found].dropFirst(prefix.count)).uppercased()
        }
        let alone = text.trimmingCharacters(in: .whitespacesAndNewlines).uppercased()
        return alone.range(of: "^[A-Z0-9]{10}$", options: .regularExpression) != nil ? alone : nil
    }

    func load() async {
        guard available else { return }
        let space = community.activeID
        // Sin internet se sigue viendo lo último.
        guard let rows: [CommunityGroup] = try? await community.rest("GET", "communities?select=id,name,emoji,code,community_members(user_id,owner,shares,profiles(username,display_name,avatar))&order=created_at"),
              space == community.activeID else { return }
        mine = rows
        feeds = feeds.filter { id, _ in rows.contains { $0.id == id } }
        loaded = true
    }

    /// Los comentarios de una comunidad traen el nombre y la foto de quien lo escribió al lado de los demás datos.
    private struct Row: Decodable {
        var review: RemoteReview
        init(from decoder: Decoder) throws {
            review = try RemoteReview(from: decoder)
            review.profiles = try RemoteReview.Author(from: decoder)
        }
    }

    private func text(_ value: String?) -> Any { value ?? NSNull() }

    private func reviews(_ name: String, _ body: [String: Any]) async throws -> [RemoteReview] {
        let rows: [Row]? = try await community.rest("POST", "rpc/\(name)", body: body)
        guard let rows else { throw CommunityError.server("No se pudieron leer los comentarios.") }
        return rows.map(\.review)
    }

    private func call(_ name: String, _ body: [String: Any]) async throws {
        try await community.rest("POST", "rpc/\(name)", body: body)
    }

    private func id(_ name: String, _ body: [String: Any]) async throws -> String {
        let found: String? = try await community.rest("POST", "rpc/\(name)", body: body)
        guard let found else { throw CommunityError.server("El servidor respondió algo raro. Probá de nuevo.") }
        await load()
        return found
    }

    /// Comentarios y puntajes de la comunidad, los más nuevos primero (de a 60). Devuelve si puede haber más.
    func loadFeed(_ id: String, more: Bool = false) async throws -> Bool {
        let old = feeds[id] ?? []
        let page = try await reviews("community_feed", ["c": id, "before": text(more ? old.last?.updatedAt : nil)])
        let shown = page.filter { !community.isMuted($0.userId) }
        if more {
            let known = Set(old.map(\.id))
            feeds[id] = old + shown.filter { !known.contains($0.id) }
        } else {
            feeds[id] = shown
        }
        await SocialStore.shared.loadReactions(for: shown.map { ($0.userId, $0.comicKey) })
        return page.count == 60
    }

    /// Lo que dicen de un cómic tus amigos y la gente de tus comunidades.
    func reviews(of comicKey: String) async throws -> [RemoteReview] {
        try await reviews("community_reviews", ["k": comicKey]).filter { !community.isMuted($0.userId) }
    }

    struct Preview: Decodable, Hashable {
        let id: String
        let name: String
        let emoji: String?
        let members: Int
    }

    /// A qué comunidad invita un código (nil si no existe).
    func peek(_ code: String) async throws -> Preview? {
        let found: [Preview]? = try await community.rest("POST", "rpc/peek_community", body: ["invite": code])
        return found?.first
    }

    func create(name: String, emoji: String) async throws -> String {
        try await id("create_community", ["name": name.trimmingCharacters(in: .whitespaces), "emoji": emoji])
    }
    func join(_ code: String, showMine: Bool) async throws -> String {
        try await id("join_community", ["invite": code, "show_mine": showMine])
    }
    func leave(_ id: String) async throws { try await call("leave_community", ["c": id]); await load() }
    func showMine(_ id: String, _ on: Bool) async throws { try await call("share_in_community", ["c": id, "show_mine": on]); await load() }
    func edit(_ id: String, name: String, emoji: String) async throws {
        try await call("edit_community", ["c": id, "new_name": name.trimmingCharacters(in: .whitespaces), "new_emoji": emoji])
        await load()
    }
    func newCode(_ id: String) async throws { try await call("renew_community_code", ["c": id]); await load() }
    func delete(_ id: String) async throws { try await call("delete_community", ["c": id]); await load() }
    func kick(_ id: String, user: String) async throws {
        try await call("kick_from_community", ["c": id, "u": user])
        await load()
        _ = try await loadFeed(id)
    }
    func hide(_ id: String, user: String, comicKey: String) async throws {
        try await call("hide_in_community", ["c": id, "u": user, "k": comicKey])
        feeds[id]?.removeAll { $0.userId == user && $0.comicKey == comicKey }
    }
    func report(_ id: String, user: String, comicKey: String, why: String) async throws {
        try await call("report_in_community", ["c": id, "u": user, "k": comicKey, "why": why])
    }
    func dismiss(_ id: String, _ r: GroupReport) async throws {
        try await call("dismiss_report", ["c": id, "u": r.reviewUser, "k": r.comicKey])
    }
    func reports(_ id: String) async throws -> [GroupReport] {
        try await community.rest("GET", "community_reports?select=review_user,comic_key,reason,reporter&community_id=eq.\(id)&order=created_at.desc&limit=100") ?? []
    }
}

// MARK: - Pestaña Comunidad: tus comunidades

struct GroupsSection: View {
    private var groups: Groups { Groups.shared }

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            SectionTitle("Tus comunidades")
            if groups.mine.isEmpty {
                Text("Armá una con tus amigos o entrá con una invitación. Ahí todos ven los comentarios de todos.")
                    .font(.subheadline)
                    .foregroundStyle(Theme.ink2)
            }
            ForEach(groups.mine) { group in
                NavigationLink(value: CommunityRoute.group(group.id)) {
                    HStack(spacing: 12) {
                        GroupIcon(emoji: group.icon)
                        VStack(alignment: .leading, spacing: 2) {
                            Text(group.name).font(.headline).foregroundStyle(Theme.ink).lineLimit(1)
                            Text(group.membersText).font(.subheadline).foregroundStyle(Theme.ink2)
                        }
                        Spacer(minLength: 0)
                        Image(systemName: "chevron.right").font(.body.weight(.bold)).foregroundStyle(Theme.ink2)
                    }
                    .padding(12)
                    .modernCard(cornerRadius: 16)
                }
                .buttonStyle(CardPressStyle())
            }
            HStack(spacing: 8) {
                action("Crear", "plus", .newGroup)
                action("Entrar", "ticket", .joinGroup)
            }
            .padding(.top, 2)
        }
        .task(id: "\(Community.shared.activeID)|\(Community.shared.me?.id ?? "")") { await groups.load() }
    }

    private func action(_ title: String, _ icon: String, _ route: CommunityRoute) -> some View {
        NavigationLink(value: route) {
            Label(title, systemImage: icon).groupButton(.secondary)
        }
        .buttonStyle(.plain)
    }
}

private extension View {
    /// Botón ancho, como los de las fichas.
    func groupButton(_ kind: DetailButtonKind) -> some View {
        font(.body.weight(.heavy))
            .frame(maxWidth: .infinity, minHeight: 22)
            .padding(12)
            .detailButtonBackground(kind)
    }
}

private struct GroupIcon: View {
    let emoji: String
    var size: CGFloat = 44

    var body: some View {
        Text(emoji)
            .font(.system(size: size * 0.5))
            .frame(width: size, height: size)
            .background(Theme.magenta.opacity(0.18), in: RoundedRectangle(cornerRadius: size * 0.3))
            .accessibilityHidden(true)
    }
}

// MARK: - Una comunidad

struct GroupView: View {
    let groupID: String
    @State private var loading = false
    @State private var more = false
    @State private var errorText: String?
    /// Cuántas denuncias esperan (solo las ve quien administra).
    @State private var reports = 0
    @Environment(\.dismiss) private var dismiss
    private var groups: Groups { Groups.shared }

    var body: some View {
        let group = groups.group(groupID), feed = groups.feeds[groupID] ?? []
        ScrollView {
            LazyVStack(alignment: .leading, spacing: 0) {
                if let group {
                    header(group)
                    if group.communityMembers.count == 1 { InviteButtons(group: group).padding(.top, 14) }
                    if group.isOwner && reports > 0 { reportsNotice }
                    SectionTitle("Comentarios")
                    if loading && feed.isEmpty {
                        ProgressView().frame(maxWidth: .infinity).padding(.vertical, 12)
                    } else if let errorText {
                        Text(errorText).font(.subheadline).foregroundStyle(Theme.magenta)
                    } else if feed.isEmpty {
                        Text("Todavía no hay comentarios. Cuando alguien puntúe o comente un cómic, aparece acá.")
                            .font(.subheadline)
                            .foregroundStyle(Theme.ink2)
                    }
                    ForEach(feed) { GroupFeedItem(group: group, review: $0) }
                    if more && !feed.isEmpty {
                        ProgressView()
                            .frame(maxWidth: .infinity)
                            .padding(.vertical, 16)
                            .id(feed.count)
                            .task { await refresh(next: true) }
                    }
                } else if loading {
                    ProgressView().frame(maxWidth: .infinity).padding(.vertical, 30)
                } else {
                    Text("Ya no estás en esta comunidad.").foregroundStyle(Theme.ink2).padding(.top, 20)
                }
            }
            .padding(.horizontal, 18)
            .padding(.bottom, 30)
        }
        .background { ModernScreenBackground() }
        .navigationTitle(group?.name ?? "Comunidad")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar(.visible, for: .navigationBar)
        .toolbar {
            if group != nil {
                ToolbarItem(placement: .topBarTrailing) {
                    NavigationLink(value: CommunityRoute.groupSettings(groupID)) { Image(systemName: "gearshape") }
                        .accessibilityLabel("Miembros y ajustes")
                }
            }
        }
        .refreshable { await refresh() }
        .task { await refresh() }
        // Saliste o la borraste desde los ajustes: se vuelve a Comunidad.
        .onAppear { if groups.loaded && group == nil { dismiss() } }
    }

    private var reportsNotice: some View {
        NavigationLink(value: CommunityRoute.groupSettings(groupID)) {
            HStack {
                Text(reports == 1 ? "Hay una denuncia para revisar" : "Hay \(reports) denuncias para revisar")
                    .font(.subheadline.weight(.bold))
                    .foregroundStyle(Theme.ink)
                Spacer(minLength: 0)
                Image(systemName: "chevron.right").foregroundStyle(Theme.ink2)
            }
            .padding(14)
            .background(Theme.magenta.opacity(0.14), in: RoundedRectangle(cornerRadius: 12))
        }
        .buttonStyle(.plain)
        .padding(.top, 14)
    }

    private func header(_ group: CommunityGroup) -> some View {
        NavigationLink(value: CommunityRoute.groupSettings(groupID)) {
            HStack(spacing: 12) {
                GroupIcon(emoji: group.icon, size: 56)
                VStack(alignment: .leading, spacing: 2) {
                    Text(group.membersText).font(.headline).foregroundStyle(Theme.ink)
                    Text(group.members.prefix(4).map { "@" + $0.username }.joined(separator: ", ") + (group.members.count > 4 ? "…" : ""))
                        .font(.subheadline)
                        .foregroundStyle(Theme.ink2)
                        .lineLimit(1)
                }
                Spacer(minLength: 0)
            }
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .padding(.top, 10)
    }

    private func refresh(next: Bool = false) async {
        guard !loading else { return }
        loading = true
        errorText = nil
        do {
            if !next { await groups.load() }
            more = try await groups.loadFeed(groupID, more: next)
            if !next, groups.group(groupID)?.isOwner == true, let found = try? await groups.reports(groupID) { reports = found.count }
        } catch {
            if !Task.isCancelled { errorText = Community.explain(error) }
            if next { more = false }
        }
        loading = false
    }
}

private struct GroupFeedItem: View {
    let group: CommunityGroup
    let review: RemoteReview
    @State private var hiding = false
    @State private var reporting = false
    @State private var why = ""
    @State private var note: String?

    private var mine: Bool { review.userId == Community.shared.session?.userID }

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            HStack {
                NavigationLink(value: mine ? CommunityRoute.editProfile : CommunityRoute.profile(review.userId)) {
                    HStack(spacing: 6) {
                        AvatarView(profile: CommunityProfile(id: review.userId, username: review.username,
                                                             avatar: review.profiles?.avatar), size: 24)
                        Text("@\(review.username)").font(.subheadline.weight(.bold)).foregroundStyle(Theme.magenta)
                    }
                    .frame(minHeight: 44)
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                Spacer()
                if !mine || group.isOwner { menu }
            }
            RemoteReviewLink(review: review) { RemoteReviewRow(review: review, showsName: false) }
            SocialBar(user: review.userId, comicKey: review.comicKey, title: review.title, review: review)
            if let note { Text(note).font(.footnote).foregroundStyle(Theme.ink2).padding(.bottom, 6) }
        }
        .confirmationDialog("¿Sacar este comentario?", isPresented: $hiding, titleVisibility: .visible) {
            Button("Sacarlo", role: .destructive) {
                run { try await Groups.shared.hide(group.id, user: review.userId, comicKey: review.comicKey) }
            }
        } message: {
            Text("Deja de verse en \(group.name). A quien lo escribió no se le borra.")
        }
        .alert("Denunciar el comentario", isPresented: $reporting) {
            TextField("¿Qué pasó? (opcional)", text: $why)
            Button("Cancelar", role: .cancel) {}
            Button("Denunciar", role: .destructive) {
                let reason = String(why.trimmingCharacters(in: .whitespacesAndNewlines).prefix(300))
                run {
                    try await Groups.shared.report(group.id, user: review.userId, comicKey: review.comicKey, why: reason)
                    note = "Denuncia enviada."
                }
            }
        } message: {
            Text("Le llega a quien administra \(group.name), que puede sacarlo.")
        }
    }

    private var menu: some View {
        Menu {
            if group.isOwner {
                Button("Sacarlo de la comunidad", systemImage: "trash", role: .destructive) { hiding = true }
            }
            if !mine {
                Button("Denunciar", systemImage: "flag") { reporting = true }
                Button("Silenciar a @\(review.username)", systemImage: "speaker.slash") {
                    Community.shared.mute(CommunityProfile(id: review.userId, username: review.username))
                    run { _ = try await Groups.shared.loadFeed(group.id) }
                }
            }
        } label: {
            Image(systemName: "ellipsis")
                .foregroundStyle(Theme.ink2)
                .frame(width: 44, height: 44)
                .contentShape(Rectangle())
        }
        .accessibilityLabel("Opciones del comentario")
    }

    private func run(_ work: @escaping @MainActor () async throws -> Void) {
        Task {
            do { try await work() } catch { note = Community.explain(error) }
        }
    }
}

// MARK: - Invitar

private struct InviteButtons: View {
    let group: CommunityGroup
    @State private var copied = false

    private var message: String {
        """
        Te invito a "\(group.name)" en Cómic Unlimited, para comentar los cómics que leemos.
        1) Instalá la app. En iPhone: https://github.com/ivorudz/comic-unlimited/releases/latest (se abre con LiveContainer) — en Android: https://github.com/Ivorudz/comic-unlimited/releases/download/android/ComicUnlimited.apk
        2) Creá tu cuenta en la pestaña Comunidad.
        3) Copiá este mensaje y tocá Entrar → Pegar:
        \(group.invite)
        """
    }

    var body: some View {
        VStack(spacing: 8) {
            ShareLink(item: message) {
                Label("Invitar", systemImage: "square.and.arrow.up").groupButton(.accent)
            }
            Button {
                UIPasteboard.general.string = group.invite
                copied = true
            } label: {
                Label(copied ? "¡Copiado!" : "Copiar el código", systemImage: "doc.on.doc").groupButton(.secondary)
            }
        }
        .buttonStyle(.plain)
        .onChange(of: group.code) { copied = false }
    }
}

// MARK: - Miembros y ajustes

struct GroupSettingsView: View {
    let groupID: String
    @State private var reports: [GroupReport] = []
    @State private var errorText: String?
    @State private var asking: Asking?
    @State private var editing = false
    @Environment(\.dismiss) private var dismiss
    private var groups: Groups { Groups.shared }

    private enum Asking: Hashable { case code, leave, delete, kick(GroupMember) }

    var body: some View {
        List {
            if let group = groups.group(groupID) {
                if let errorText { Text(errorText).font(.subheadline).foregroundStyle(Theme.magenta) }
                if group.isOwner && !reports.isEmpty { reportsSection(group) }
                inviteSection(group)
                Section {
                    Toggle("Mostrar mis comentarios acá", isOn: Binding(
                        get: { group.showsMine }, set: { on in run { try await groups.showMine(groupID, on) } }))
                } header: {
                    Text("Lo mío")
                } footer: {
                    Text("Los miembros ven tus comentarios, puntajes e imágenes de páginas. Tus listas y estadísticas las ven solo tus amigos.")
                }
                Section("Miembros (\(group.communityMembers.count))") {
                    ForEach(group.members) { memberRow($0, group) }
                }
                Section {
                    if group.isOwner { Button("Cambiar nombre o emoji") { editing = true } }
                    Button("Salir de la comunidad", role: .destructive) { asking = .leave }
                    if group.isOwner { Button("Borrar la comunidad", role: .destructive) { asking = .delete } }
                }
            }
        }
        .navigationTitle(groups.group(groupID)?.name ?? "Comunidad")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar(.visible, for: .navigationBar)
        .task {
            await groups.load()
            if groups.group(groupID)?.isOwner == true { reports = (try? await groups.reports(groupID)) ?? [] }
        }
        .sheet(isPresented: $editing) {
            if let group = groups.group(groupID) {
                GroupEditSheet(name: group.name, emoji: group.icon) { name, emoji in
                    run { try await groups.edit(groupID, name: name, emoji: emoji) }
                }
            }
        }
        .confirmationDialog(asking.map { question($0).title } ?? "", isPresented: Binding(get: { asking != nil }, set: { if !$0 { asking = nil } }),
                            titleVisibility: .visible, presenting: asking) { what in
            Button(question(what).action, role: .destructive) { confirm(what) }
        } message: { what in
            Text(question(what).text)
        }
    }

    private func inviteSection(_ group: CommunityGroup) -> some View {
        Section {
            VStack(spacing: 14) {
                if let image = InviteQR.image(group.invite) {
                    Image(uiImage: image)
                        .interpolation(.none)
                        .resizable()
                        .scaledToFit()
                        .padding(12)
                        .background(Color.white, in: RoundedRectangle(cornerRadius: 14))
                        .frame(maxWidth: 200)
                        .accessibilityLabel("Código QR de la invitación")
                }
                Text(group.invite).font(.body.monospaced().weight(.bold)).textSelection(.enabled)
                InviteButtons(group: group)
            }
            .frame(maxWidth: .infinity)
            .padding(.vertical, 6)
            if group.isOwner { Button("Cambiar el código") { asking = .code } }
        } header: {
            Text("Invitar")
        } footer: {
            Text("Quien tenga el código puede entrar.")
        }
    }

    private func reportsSection(_ group: CommunityGroup) -> some View {
        func name(_ user: String) -> String { group.communityMembers.first { $0.userId == user }?.username ?? "alguien" }
        return Section("Denuncias") {
            ForEach(reports) { r in
                let review = groups.feeds[groupID]?.first { $0.userId == r.reviewUser && $0.comicKey == r.comicKey }
                VStack(alignment: .leading, spacing: 6) {
                    Text("@\(name(r.reviewUser))" + (review.map { " · \($0.title)" } ?? "")).font(.subheadline.weight(.bold))
                    if let comment = review?.comment { Text(comment).font(.subheadline).lineLimit(6) }
                    Text("Denunció @\(name(r.reporter))" + ((r.reason ?? "").isEmpty ? "." : ": \(r.reason ?? "")"))
                        .font(.footnote)
                        .foregroundStyle(Theme.ink2)
                    HStack {
                        Button("Está bien") { run { try await groups.dismiss(groupID, r); solved(r) } }
                        Button("Sacarlo", role: .destructive) {
                            run { try await groups.hide(groupID, user: r.reviewUser, comicKey: r.comicKey); solved(r) }
                        }
                    }
                    .buttonStyle(.bordered)
                }
                .padding(.vertical, 4)
            }
        }
    }

    private func solved(_ r: GroupReport) {
        reports.removeAll { $0.reviewUser == r.reviewUser && $0.comicKey == r.comicKey }
    }

    private func memberRow(_ m: GroupMember, _ group: CommunityGroup) -> some View {
        let me = m.userId == Community.shared.session?.userID
        return NavigationLink(value: me ? CommunityRoute.editProfile : CommunityRoute.profile(m.userId)) {
            HStack(spacing: 10) {
                AvatarView(profile: m.profile, size: 34)
                VStack(alignment: .leading, spacing: 1) {
                    Text(m.profile.name + (me ? " (vos)" : "")).font(.subheadline.weight(.semibold))
                    if m.owner { Text("Administra").font(.caption).foregroundStyle(Theme.ink2) }
                }
            }
        }
        .swipeActions {
            if group.isOwner && !me { Button("Echar", role: .destructive) { asking = .kick(m) } }
        }
        .contextMenu {
            if group.isOwner && !me { Button("Echar de la comunidad", systemImage: "person.badge.minus", role: .destructive) { asking = .kick(m) } }
        }
    }

    private func question(_ what: Asking) -> (title: String, text: String, action: String) {
        let group = groups.group(groupID)
        let name = group?.name ?? "la comunidad"
        switch what {
        case .code: return ("¿Cambiar el código?", "El de ahora deja de servir. Los que ya están siguen adentro.", "Cambiarlo")
        case .leave:
            return ("¿Salir de \(name)?", "Tus comentarios dejan de verse ahí."
                + (group?.communityMembers.count == 1 ? " Como no queda nadie, la comunidad se borra."
                   : group?.isOwner == true ? " La pasa a administrar quien entró primero." : ""), "Salir")
        case .delete: return ("¿Borrar \(name)?", "Se borra para todos y no se puede deshacer. Los comentarios de cada uno no se borran.", "Borrar")
        case .kick(let m): return ("¿Echar a @\(m.username)?", "No va a poder volver a entrar, ni con el código.", "Echar")
        }
    }

    private func confirm(_ what: Asking) {
        run {
            switch what {
            case .code: try await groups.newCode(groupID)
            case .leave: try await groups.leave(groupID); dismiss()
            case .delete: try await groups.delete(groupID); dismiss()
            case .kick(let m): try await groups.kick(groupID, user: m.userId)
            }
        }
    }

    private func run(_ work: @escaping @MainActor () async throws -> Void) {
        Task {
            errorText = nil
            do { try await work() } catch { errorText = Community.explain(error) }
        }
    }
}

private struct GroupEditSheet: View {
    @State var name: String
    @State var emoji: String
    let onSave: (String, String) -> Void
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            Form { NameAndEmoji(name: $name, emoji: $emoji) }
                .navigationTitle("Nombre y emoji")
                .navigationBarTitleDisplayMode(.inline)
                .toolbar {
                    ToolbarItem(placement: .cancellationAction) { Button("Cancelar") { dismiss() } }
                    ToolbarItem(placement: .confirmationAction) {
                        Button("Guardar") { onSave(name, emoji); dismiss() }
                            .disabled(name.trimmingCharacters(in: .whitespaces).isEmpty)
                    }
                }
        }
        .presentationDetents([.medium])
    }
}

// MARK: - Crear y entrar

private struct NameAndEmoji: View {
    @Binding var name: String
    @Binding var emoji: String
    static let emojis = ["💬", "📚", "⚡", "🦸", "🔥", "🌌", "🧨", "🕵️", "🐉", "🧙", "👾", "☕", "🌙", "⭐", "🎭", "🏠"]

    var body: some View {
        Section {
            TextField("Nombre de la comunidad", text: $name)
                .onChange(of: name) { _, value in if value.count > 40 { name = String(value.prefix(40)) } }
            LazyVGrid(columns: [GridItem(.adaptive(minimum: 44), spacing: 6)], spacing: 6) {
                ForEach(Self.emojis, id: \.self) { e in
                    Button { emoji = e } label: {
                        Text(e)
                            .font(.title2)
                            .frame(width: 44, height: 44)
                            .background(e == emoji ? Theme.magenta.opacity(0.3) : Theme.chip, in: RoundedRectangle(cornerRadius: 10))
                    }
                    .buttonStyle(.plain)
                    .accessibilityAddTraits(e == emoji ? .isSelected : [])
                }
            }
            .padding(.vertical, 4)
        }
    }
}

/// Crear una comunidad. Al terminar, esta misma pantalla pasa a ser la de la comunidad nueva.
struct NewGroupView: View {
    @State private var name = ""
    @State private var emoji = "💬"
    @State private var working = false
    @State private var errorText: String?
    @State private var created: String?

    var body: some View {
        if let created {
            GroupView(groupID: created)
        } else {
            Form {
                NameAndEmoji(name: $name, emoji: $emoji)
                Section {
                    Button(working ? "Creando…" : "Crear") { Task { await create() } }
                        .frame(maxWidth: .infinity)
                        .fontWeight(.bold)
                        .disabled(working || name.trimmingCharacters(in: .whitespaces).isEmpty)
                    if let errorText { Text(errorText).font(.subheadline).foregroundStyle(Theme.magenta) }
                } footer: {
                    Text("Es privada: se entra solo con tu invitación. Los miembros ven los comentarios, puntajes e imágenes de páginas de todos.")
                }
            }
            .navigationTitle("Crear una comunidad")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar(.visible, for: .navigationBar)
        }
    }

    private func create() async {
        working = true
        errorText = nil
        do { created = try await Groups.shared.create(name: name, emoji: emoji) } catch { errorText = Community.explain(error) }
        working = false
    }
}

/// Entrar con una invitación: se pega o se escanea, se ve a qué comunidad es y recién ahí se entra.
struct JoinGroupView: View {
    @State private var text = ""
    @State private var found: Groups.Preview?
    @State private var showMine = true
    @State private var working = false
    @State private var errorText: String?
    @State private var scanning = false
    @State private var joined: String?

    var body: some View {
        if let joined {
            GroupView(groupID: joined)
        } else {
            Form {
                Section {
                    HStack(spacing: 10) {
                        PasteButton(payloadType: String.self) { strings in
                            if let pasted = strings.first { Task { await look(pasted) } }
                        }
                        .labelStyle(.titleAndIcon)
                        .buttonBorderShape(.capsule)
                        .tint(Theme.magenta)
                        if InviteQR.canScan {
                            Button { scanning = true } label: { Label("Escanear QR", systemImage: "qrcode.viewfinder") }
                                .buttonStyle(.bordered)
                                .buttonBorderShape(.capsule)
                        }
                    }
                    TextField("\(Groups.prefix)…", text: $text)
                        .textInputAutocapitalization(.characters)
                        .autocorrectionDisabled()
                        .font(.body.monospaced())
                        .submitLabel(.search)
                        .onSubmit { Task { await look(text) } }
                        .onChange(of: text) { _, value in
                            // Lo cambiaste a mano: hay que buscar de nuevo.
                            if found != nil && Groups.code(value) != code { found = nil }
                        }
                    if found == nil {
                        Button(working ? "Buscando…" : "Buscar") { Task { await look(text) } }
                            .disabled(working || text.trimmingCharacters(in: .whitespaces).isEmpty)
                    }
                } footer: {
                    Text("Podés pegar el mensaje entero de la invitación.")
                }
                if let found {
                    Section {
                        HStack(spacing: 12) {
                            GroupIcon(emoji: Groups.icon(found.emoji), size: 52)
                            VStack(alignment: .leading, spacing: 2) {
                                Text(found.name).font(.headline)
                                Text(found.members == 1 ? "1 miembro" : "\(found.members) miembros").font(.subheadline).foregroundStyle(Theme.ink2)
                            }
                        }
                        Toggle("Mostrar mis comentarios ahí", isOn: $showMine)
                        Button(working ? "Entrando…" : "Entrar") { Task { await join() } }
                            .frame(maxWidth: .infinity)
                            .fontWeight(.bold)
                            .disabled(working)
                    } footer: {
                        Text("Los miembros van a ver tus comentarios, puntajes e imágenes de páginas, también los de antes. Lo podés cambiar cuando quieras.")
                    }
                }
                if let errorText { Text(errorText).font(.subheadline).foregroundStyle(Theme.magenta) }
            }
            .navigationTitle("Entrar con una invitación")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar(.visible, for: .navigationBar)
            .sheet(isPresented: $scanning) { InviteScannerSheet { scanned in Task { await look(scanned) } } }
        }
    }

    /// El código de la comunidad que se encontró.
    @State private var code: String?

    private func look(_ value: String) async {
        found = nil
        errorText = nil
        code = Groups.code(value)
        guard let code else {
            text = value
            errorText = value.contains("CU1-")
                ? "Esa invitación es de un servidor propio. Se carga en Tu cuenta → Usar otro servidor."
                : "No encontré el código. Empieza con \(Groups.prefix) y tiene 10 letras y números."
            return
        }
        text = Groups.prefix + code
        working = true
        do {
            found = try await Groups.shared.peek(code)
            if found == nil { errorText = "Ese código no existe o ya lo cambiaron. Pedí la invitación de nuevo." }
        } catch {
            errorText = Community.explain(error)
        }
        working = false
    }

    private func join() async {
        guard let code else { return }
        working = true
        errorText = nil
        do { joined = try await Groups.shared.join(code, showMine: showMine) } catch { errorText = Community.explain(error) }
        working = false
    }
}
