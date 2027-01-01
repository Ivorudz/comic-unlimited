import SwiftUI
import UIKit

// Pantallas de lo nuevo de la comunidad (0.54). Los datos están en CommunitySocial.swift.

// MARK: - Debajo de cada comentario: reacciones, respuestas y spoiler

struct SocialBar: View {
    /// De quién es el comentario y de qué cómic.
    let user: String
    let comicKey: String
    let title: String
    /// El comentario de un amigo (para mostrarlo arriba de las respuestas). nil = es tuyo.
    var review: RemoteReview? = nil
    @State private var showingReplies = false
    private var store: SocialStore { SocialStore.shared }
    private var community: Community { Community.shared }

    private var key: String { SocialStore.key(user, comicKey) }
    private var mine: Bool { user == community.session?.userID }

    var body: some View {
        if community.social {
            let list = store.reactions[key] ?? []
            let counts = SocialStore.emojis.compactMap { emoji -> (String, Int)? in
                let n = list.filter { $0.emoji == emoji }.count
                return n > 0 ? (emoji, n) : nil
            }
            let myEmoji = store.myReaction(user: user, comicKey: comicKey)
            let replies = store.replyCounts[key] ?? 0
            HStack(spacing: 8) {
                if let review, store.isHidden(review) {
                    Button {
                        store.revealed.insert(review.id)
                    } label: {
                        Label("Ver spoiler", systemImage: "eye")
                    }
                    .buttonStyle(SocialChipStyle(highlighted: true))
                }
                ForEach(counts.indices, id: \.self) { i in
                    let pair = counts[i]
                    Text("\(pair.0) \(pair.1)")
                        .font(.caption.weight(.semibold).monospacedDigit())
                        .padding(.horizontal, 8).padding(.vertical, 5)
                        .background(myEmoji == pair.0 ? Theme.magenta.opacity(0.22) : Theme.chip, in: Capsule())
                        .foregroundStyle(Theme.ink)
                }
                if !mine {
                    Menu {
                        ForEach(SocialStore.emojis, id: \.self) { emoji in
                            Button(emoji) { Task { await store.react(myEmoji == emoji ? nil : emoji, user: user, comicKey: comicKey) } }
                        }
                        if myEmoji != nil {
                            Button("Sacar mi reacción", role: .destructive) {
                                Task { await store.react(nil, user: user, comicKey: comicKey) }
                            }
                        }
                    } label: {
                        Label(myEmoji == nil ? "Reaccionar" : "Cambiar", systemImage: "face.smiling")
                    }
                    .buttonStyle(SocialChipStyle(highlighted: false))
                    .accessibilityLabel("Reaccionar a este comentario")
                }
                Button {
                    showingReplies = true
                } label: {
                    Label(replies == 0 ? "Responder" : "\(replies)", systemImage: "bubble.left")
                }
                .buttonStyle(SocialChipStyle(highlighted: false))
                .accessibilityLabel(replies == 0 ? "Responder" : "\(replies) respuestas")
                Spacer(minLength: 0)
            }
            .padding(.vertical, 6)
            .sheet(isPresented: $showingReplies) {
                ReplyThreadView(user: user, comicKey: comicKey, title: title, review: review)
                    .presentationDetents([.medium, .large])
            }
        }
    }
}

private struct SocialChipStyle: ButtonStyle {
    let highlighted: Bool
    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .font(.caption.weight(.bold))
            .labelStyle(.titleAndIcon)
            .padding(.horizontal, 10).padding(.vertical, 6)
            .frame(minHeight: 32)
            .foregroundStyle(highlighted ? Theme.onAccent : Theme.ink)
            .background(highlighted ? Theme.magenta : Theme.chip, in: Capsule())
            .opacity(configuration.isPressed ? 0.6 : 1)
    }
}

// MARK: - Respuestas

struct ReplyThreadView: View {
    let user: String
    let comicKey: String
    let title: String
    var review: RemoteReview? = nil
    @Environment(\.dismiss) private var dismiss
    @State private var replies: [ReplyItem] = []
    @State private var loading = true
    @State private var errorText: String?
    @State private var text = ""
    @State private var spoiler = false
    @State private var sending = false
    @State private var shown: Set<String> = []
    private var store: SocialStore { SocialStore.shared }
    private var me: String? { Community.shared.session?.userID }

    var body: some View {
        NavigationStack {
            List {
                Section {
                    VStack(alignment: .leading, spacing: 4) {
                        Text(title).font(.headline).foregroundStyle(Theme.ink)
                        if let review {
                            Text("@\(review.username)").font(.caption.weight(.bold)).foregroundStyle(Theme.magenta)
                            if let comment = review.comment, !comment.isEmpty {
                                Text(comment).font(.subheadline).foregroundStyle(Theme.ink)
                            }
                        } else if let mine = RealLibrary.shared.entry(comicKey)?.review, user == me {
                            Text("Tu comentario").font(.caption.weight(.bold)).foregroundStyle(Theme.magenta)
                            Text(mine).font(.subheadline).foregroundStyle(Theme.ink)
                        }
                    }
                    .padding(.vertical, 4)
                }
                Section {
                    if loading {
                        ProgressView().frame(maxWidth: .infinity)
                    } else if let errorText {
                        Text(errorText).font(.footnote).foregroundStyle(Theme.ink2)
                    } else if replies.isEmpty {
                        Text("Todavía no hay respuestas. ¡Escribí la primera!").font(.subheadline).foregroundStyle(Theme.ink2)
                    }
                    ForEach(replies) { reply in
                        row(reply)
                            .swipeActions {
                                if reply.author == me || user == me {
                                    Button("Borrar", role: .destructive) { Task { await delete(reply) } }
                                }
                            }
                    }
                } header: {
                    Text("Respuestas")
                } footer: {
                    Text("Las ven quien escribió el comentario y sus amigos que también son tus amigos.")
                }
            }
            .navigationTitle("Respuestas")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Cerrar") { dismiss() } }
            }
            .safeAreaInset(edge: .bottom) { composer }
            .task { await load() }
        }
    }

    private func row(_ reply: ReplyItem) -> some View {
        HStack(alignment: .top, spacing: 10) {
            AvatarView(profile: .of(reply.author, reply.who), size: 30)
            VStack(alignment: .leading, spacing: 3) {
                HStack(spacing: 6) {
                    Text(reply.author == me ? "Vos" : "@\(reply.username)")
                        .font(.caption.weight(.bold)).foregroundStyle(Theme.magenta)
                    if let date = reply.date {
                        Text(date.formatted(.relative(presentation: .named)))
                            .font(.caption).foregroundStyle(Theme.ink2)
                    }
                }
                if reply.spoiler == true && !shown.contains(reply.id) && reply.author != me {
                    Button {
                        shown.insert(reply.id)
                    } label: {
                        Label("Tiene spoilers · tocá para verla", systemImage: "eye.slash")
                            .font(.subheadline.weight(.semibold))
                    }
                    .buttonStyle(.borderless)
                    .tint(Theme.magenta)
                } else {
                    Text(reply.body).font(.subheadline).foregroundStyle(Theme.ink).textSelection(.enabled)
                }
            }
        }
        .padding(.vertical, 2)
    }

    private var composer: some View {
        VStack(spacing: 6) {
            HStack(alignment: .bottom, spacing: 8) {
                TextField("Escribí una respuesta…", text: $text, axis: .vertical)
                    .lineLimit(1...4)
                    .padding(10)
                    .background(Theme.chip, in: RoundedRectangle(cornerRadius: 14))
                Button {
                    Task { await send() }
                } label: {
                    if sending { ProgressView().frame(width: 44, height: 44) } else {
                        Image(systemName: "arrow.up.circle.fill").font(.system(size: 32)).frame(width: 44, height: 44)
                    }
                }
                .foregroundStyle(Theme.magenta)
                .disabled(sending || text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                .accessibilityLabel("Enviar respuesta")
            }
            Toggle("Tiene spoilers", isOn: $spoiler)
                .font(.caption.weight(.semibold))
                .tint(Theme.magenta)
        }
        .padding(.horizontal, 14)
        .padding(.vertical, 8)
        .background(.bar)
    }

    private func load() async {
        loading = true
        errorText = nil
        do {
            replies = try await store.replies(user: user, comicKey: comicKey)
        } catch {
            errorText = (error as? LocalizedError)?.errorDescription ?? error.localizedDescription
        }
        loading = false
    }

    private func send() async {
        sending = true
        do {
            try await store.reply(text, spoiler: spoiler, user: user, comicKey: comicKey)
            text = ""
            spoiler = false
            await load()
        } catch {
            errorText = (error as? LocalizedError)?.errorDescription ?? error.localizedDescription
        }
        sending = false
    }

    private func delete(_ reply: ReplyItem) async {
        try? await store.deleteReply(reply)
        replies.removeAll { $0.id == reply.id }
    }
}

// MARK: - Elegir amigos

struct FriendPicker: View {
    @Binding var selected: Set<String>
    var exclude: Set<String> = []
    private var community: Community { Community.shared }

    var body: some View {
        let friends = community.friends.filter { !exclude.contains($0.id) }
        if friends.isEmpty {
            Text(community.friends.isEmpty
                 ? "Todavía no tenés amigos en la comunidad (Comunidad → Amigos)."
                 : "Ya están todos tus amigos.")
                .foregroundStyle(Theme.ink2)
        }
        ForEach(friends) { friend in
            Button {
                if selected.contains(friend.id) { selected.remove(friend.id) } else { selected.insert(friend.id) }
            } label: {
                HStack(spacing: 10) {
                    AvatarView(profile: friend, size: 32)
                    Text(friend.name).foregroundStyle(Theme.ink)
                    Spacer()
                    Image(systemName: selected.contains(friend.id) ? "checkmark.circle.fill" : "circle")
                        .font(.title3)
                        .foregroundStyle(selected.contains(friend.id) ? Theme.magenta : Theme.ink2)
                }
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityAddTraits(selected.contains(friend.id) ? .isSelected : [])
        }
    }
}

// MARK: - Recomendar

/// "Recomendar a un amigo", en la ficha de un cómic, una serie o un arco.
struct RecommendButton: View {
    let template: RealLibrary.Entry
    @State private var showing = false
    private var community: Community { Community.shared }

    var body: some View {
        if community.social && !community.friends.isEmpty {
            Button {
                showing = true
            } label: {
                Label("Recomendar a un amigo", systemImage: "paperplane")
                    .font(.subheadline.weight(.bold))
                    .foregroundStyle(Theme.magenta)
                    .frame(minHeight: 44)
            }
            .buttonStyle(.plain)
            .sheet(isPresented: $showing) { RecommendSheet(template: template) }
        }
    }
}

struct RecommendSheet: View {
    let template: RealLibrary.Entry
    @Environment(\.dismiss) private var dismiss
    @State private var selected: Set<String> = []
    @State private var note = ""
    @State private var sending = false
    @State private var errorText: String?

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    HStack(spacing: 12) {
                        RemoteCover(url: template.coverURL.flatMap { URL(string: $0) }).frame(width: 44)
                        Text(template.title).font(.headline).foregroundStyle(Theme.ink)
                    }
                }
                Section("¿A quién?") { FriendPicker(selected: $selected) }
                Section {
                    TextField("¿Por qué te gustó? (opcional)", text: $note, axis: .vertical)
                        .lineLimit(2...4)
                } footer: {
                    Text("Le aparece en Comunidad → Te recomendaron. Solo lo ve esa persona.")
                }
                if let errorText {
                    Text(errorText).font(.footnote).foregroundStyle(Theme.magenta)
                }
            }
            .tint(Theme.magenta)
            .navigationTitle("Recomendar")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Cancelar") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) {
                    Button(sending ? "Mandando…" : "Mandar") { Task { await send() } }
                        .disabled(selected.isEmpty || sending)
                }
            }
        }
    }

    private func send() async {
        sending = true
        do {
            try await SocialStore.shared.recommend(template, to: Array(selected), note: note)
            dismiss()
        } catch {
            errorText = (error as? LocalizedError)?.errorDescription ?? error.localizedDescription
        }
        sending = false
    }
}

/// Lleva a la ficha de un cómic, serie o arco guardado en la comunidad.
struct ComicKeyLink<Label: View>: View {
    let cvID: Int?
    let metronID: Int?
    let kind: String?
    let title: String
    @ViewBuilder let label: () -> Label

    var body: some View {
        Group {
            if let cv = cvID, kind == "arc" {
                NavigationLink(value: CVRoute.arc(id: cv, name: title)) { label() }
            } else if let cv = cvID, kind == "series" {
                NavigationLink(value: CVRoute.series(id: cv, name: title)) { label() }
            } else if let cv = cvID {
                NavigationLink(value: CVRoute.issue(id: cv, title: title)) { label() }
            } else if let metronID {
                NavigationLink(value: LibraryRoute.metronIssue(metronID)) { label() }
            } else {
                label()
            }
        }
        .buttonStyle(.plain)
    }
}

// MARK: - Secciones de la pestaña Comunidad

/// Arriba de "Tus amigos comentaron": lo que te recomendaron y lo que te respondieron.
struct SocialTopSections: View {
    private var store: SocialStore { SocialStore.shared }
    @State private var thread: ReplyItem?

    var body: some View {
        if !store.recommendations.isEmpty {
            SectionTitle(store.unseenRecommendations > 0 ? "Te recomendaron (\(store.unseenRecommendations) nuevas)" : "Te recomendaron")
            ForEach(store.recommendations.prefix(8)) { item in
                ComicKeyLink(cvID: item.cvId, metronID: item.metronId, kind: item.kind, title: item.title) {
                    recommendationRow(item)
                }
                .simultaneousGesture(TapGesture().onEnded { Task { await store.markSeen(item) } })
                .contextMenu {
                    Button("Quitar", systemImage: "trash", role: .destructive) { Task { await store.remove(item) } }
                }
            }
        }
        if !store.repliesToMe.isEmpty {
            SectionTitle("Te respondieron")
            ForEach(store.repliesToMe.prefix(6)) { reply in
                Button { thread = reply } label: { replyRow(reply) }
                    .buttonStyle(.plain)
            }
            .sheet(item: $thread) { reply in
                ReplyThreadView(user: reply.reviewUser, comicKey: reply.comicKey,
                                title: RealLibrary.shared.entry(reply.comicKey)?.title ?? "Tu comentario")
                    .presentationDetents([.medium, .large])
            }
        }
    }

    private func recommendationRow(_ item: Recommendation) -> some View {
        HStack(alignment: .top, spacing: 12) {
            RemoteCover(url: item.coverUrl.flatMap { URL(string: $0) }).frame(width: 48)
            VStack(alignment: .leading, spacing: 4) {
                Text(item.title).font(.subheadline.weight(.bold)).foregroundStyle(Theme.ink)
                    .multilineTextAlignment(.leading)
                HStack(spacing: 6) {
                    AvatarView(profile: .of(item.fromUser, item.sender), size: 18)
                    Text("@\(item.username) te lo recomienda").font(.caption.weight(.semibold)).foregroundStyle(Theme.magenta)
                    if item.seen != true {
                        Text("Nueva").font(.caption2.weight(.heavy))
                            .padding(.horizontal, 6).padding(.vertical, 2)
                            .foregroundStyle(Theme.onAccent)
                            .background(Theme.magenta, in: Capsule())
                    }
                }
                if let note = item.note, !note.isEmpty {
                    Text("“\(note)”").font(.subheadline).foregroundStyle(Theme.ink).multilineTextAlignment(.leading)
                }
            }
            Spacer(minLength: 0)
        }
        .padding(.vertical, 10)
        .overlay(alignment: .bottom) { Rectangle().fill(Theme.line).frame(height: 1) }
        .contentShape(Rectangle())
    }

    private func replyRow(_ reply: ReplyItem) -> some View {
        HStack(alignment: .top, spacing: 10) {
            AvatarView(profile: .of(reply.author, reply.who), size: 30)
            VStack(alignment: .leading, spacing: 3) {
                Text("@\(reply.username) respondió a tu comentario de \(RealLibrary.shared.entry(reply.comicKey)?.title ?? "un cómic")")
                    .font(.caption.weight(.semibold)).foregroundStyle(Theme.ink2)
                    .multilineTextAlignment(.leading)
                Text(reply.spoiler == true ? "Tiene spoilers · tocá para verla" : reply.body)
                    .font(.subheadline).foregroundStyle(Theme.ink).lineLimit(3)
                    .multilineTextAlignment(.leading)
            }
            Spacer(minLength: 0)
        }
        .padding(.vertical, 10)
        .overlay(alignment: .bottom) { Rectangle().fill(Theme.line).frame(height: 1) }
        .contentShape(Rectangle())
    }
}

/// Abajo de "Tus amigos comentaron": clubes, actividad y rutas entre amigos.
struct SocialBottomSections: View {
    private var store: SocialStore { SocialStore.shared }
    private var community: Community { Community.shared }
    @State private var showAllActivity = false

    var body: some View {
        SectionTitle("Clubes de lectura")
        if store.clubs.isEmpty {
            Text("Leé lo mismo que tus amigos y mirá cómo va cada uno. Para crear uno: en la pantalla de un arco, de una de Mis listas o de una ruta, tocá \"Crear club de lectura\".")
                .font(.subheadline)
                .foregroundStyle(Theme.ink2)
        }
        ForEach(store.clubs) { club in
            NavigationLink(value: CommunityRoute.club(club.id)) { clubRow(club) }
                .buttonStyle(CardPressStyle())
                .padding(.bottom, 8)
        }

        if !store.activity.isEmpty {
            SectionTitle("Qué están leyendo tus amigos")
            let blocks = FeedGrouping.activity(store.activity)
            ForEach(showAllActivity ? blocks : Array(blocks.prefix(8))) { block in
                if block.items.count == 1 { ActivityRow(item: block.items[0]) } else { ActivityGroupRow(items: block.items) }
            }
            if blocks.count > 8 && !showAllActivity {
                Button("Ver más") { showAllActivity = true }
                    .font(.subheadline.weight(.bold))
                    .foregroundStyle(Theme.magenta)
                    .frame(minHeight: 44)
            }
        }

        let totals = routeTotals
        if totals.count > 1 {
            SectionTitle("Rutas entre amigos")
            VStack(spacing: 0) {
                ForEach(Array(totals.enumerated()), id: \.element.id) { index, total in
                    HStack(spacing: 10) {
                        Text("\(index + 1)")
                            .font(.headline.monospacedDigit())
                            .foregroundStyle(index == 0 ? Theme.magenta : Theme.ink2)
                            .frame(width: 24)
                        AvatarView(profile: .of(total.id, total.who), size: 30)
                        VStack(alignment: .leading, spacing: 1) {
                            Text(total.id == community.session?.userID ? "Vos" : "@\(total.who?.username ?? "alguien")")
                                .font(.subheadline.weight(.bold)).foregroundStyle(Theme.ink)
                            Text(GuideProgress.level(for: total.points).name)
                                .font(.caption).foregroundStyle(Theme.ink2)
                        }
                        Spacer()
                        VStack(alignment: .trailing, spacing: 1) {
                            Text("\(total.points) pts").font(.subheadline.weight(.heavy).monospacedDigit()).foregroundStyle(Theme.ink)
                            Label("\(total.medals)", systemImage: "medal.fill").font(.caption.monospacedDigit()).foregroundStyle(Theme.ink2)
                        }
                    }
                    .padding(.vertical, 8)
                }
            }
            .padding(.horizontal, 12)
            .modernCard(cornerRadius: 14)
            Text("Suma los puntos de todas las rutas (pestaña Rutas). Se comparte si tenés prendido \"Compartir mis listas con mis amigos\".")
                .font(.caption)
                .foregroundStyle(Theme.ink2)
                .padding(.top, 6)
        }
    }

    private struct Total: Identifiable {
        let id: String
        let who: SocialAuthor?
        var points: Int
        var medals: Int
    }

    private var routeTotals: [Total] {
        var map: [String: Total] = [:]
        for row in store.routeRows {
            var total = map[row.userId] ?? Total(id: row.userId, who: row.who, points: 0, medals: 0)
            total.points += row.points
            total.medals += row.medals
            map[row.userId] = total
        }
        return map.values.sorted { $0.points > $1.points }
    }

    private func clubRow(_ club: Club) -> some View {
        HStack(spacing: 12) {
            if let cover = club.coverUrl ?? club.items.first(where: { $0.c != nil })?.c {
                RemoteCover(url: URL(string: cover)).frame(width: 44)
            } else {
                Image(systemName: club.kind == "route" ? "map.fill" : "person.3.fill")
                    .font(.title3)
                    .foregroundStyle(Theme.onAccent)
                    .frame(width: 44, height: 44)
                    .background(Theme.magenta, in: RoundedRectangle(cornerRadius: 10))
            }
            VStack(alignment: .leading, spacing: 3) {
                Text(club.name).font(.headline).foregroundStyle(Theme.ink).multilineTextAlignment(.leading)
                Text(club.items.isEmpty ? club.kindLabel : "\(club.kindLabel) · \(club.items.count) números")
                    .font(.caption).foregroundStyle(Theme.ink2)
            }
            Spacer(minLength: 0)
            Image(systemName: "chevron.right").font(.body.weight(.bold)).foregroundStyle(Theme.ink2)
        }
        .padding(12)
        .frame(maxWidth: .infinity, alignment: .leading)
        .modernCard(cornerRadius: 14)
    }
}

struct ActivityRow: View {
    let item: ActivityItem

    var body: some View {
        HStack(alignment: .top, spacing: 10) {
            NavigationLink(value: CommunityRoute.profile(item.userId)) {
                AvatarView(profile: .of(item.userId, item.who), size: 30)
            }
            .buttonStyle(.plain)
            ComicKeyLink(cvID: item.cvId, metronID: nil, kind: item.kind, title: item.title) {
                HStack(alignment: .top, spacing: 10) {
                    VStack(alignment: .leading, spacing: 3) {
                        (Text("@\(item.username) ").foregroundStyle(Theme.magenta).bold()
                         + Text(item.action + " ").foregroundStyle(Theme.ink2)
                         + Text(item.title).foregroundStyle(Theme.ink).bold())
                            .font(.subheadline)
                            .multilineTextAlignment(.leading)
                        HStack(spacing: 6) {
                            if let detail = item.detail { Text(detail) }
                            if let date = item.date { Text(date.formatted(.relative(presentation: .named))) }
                        }
                        .font(.caption)
                        .foregroundStyle(Theme.ink2)
                    }
                    Spacer(minLength: 0)
                    if let cover = item.coverUrl {
                        RemoteCover(url: URL(string: cover)).frame(width: 34)
                    } else if item.verb == ActivityVerb.medal.rawValue || item.verb == ActivityVerb.route.rawValue {
                        Image(systemName: item.verb == ActivityVerb.route.rawValue ? "trophy.fill" : "medal.fill")
                            .font(.title3).foregroundStyle(Theme.star)
                    }
                }
                .contentShape(Rectangle())
            }
        }
        .padding(.vertical, 8)
        .overlay(alignment: .bottom) { Rectangle().fill(Theme.line).frame(height: 1) }
    }
}

/// "@ivo terminó 5 cómics": se abre al tocarla.
struct ActivityGroupRow: View {
    /// Del más nuevo al más viejo.
    let items: [ActivityItem]
    @State private var open = false

    var body: some View {
        let first = items[0], inOrder = Array(items.reversed())
        VStack(alignment: .leading, spacing: 0) {
            HStack(alignment: .top, spacing: 10) {
                NavigationLink(value: CommunityRoute.profile(first.userId)) {
                    AvatarView(profile: .of(first.userId, first.who), size: 30)
                }
                .buttonStyle(.plain)
                Button { withAnimation { open.toggle() } } label: {
                    VStack(alignment: .leading, spacing: 4) {
                        (Text("@\(first.username) ").foregroundStyle(Theme.magenta).bold()
                         + Text(first.action + " ").foregroundStyle(Theme.ink2)
                         + Text("\(items.count) cómics").foregroundStyle(Theme.ink).bold())
                            .font(.subheadline)
                        Text(FeedGrouping.titles(inOrder.map(\.title)))
                            .font(.caption)
                            .foregroundStyle(Theme.ink2)
                            .lineLimit(2)
                            .multilineTextAlignment(.leading)
                        if !open { CoverStrip(covers: inOrder.map { .init(url: $0.coverUrl) }).padding(.top, 2) }
                        HStack {
                            if let date = first.date {
                                Text(date.formatted(.relative(presentation: .named))).foregroundStyle(Theme.ink2)
                            }
                            Spacer(minLength: 8)
                            Text(open ? "Ver menos" : "Ver los \(items.count)").fontWeight(.bold).foregroundStyle(Theme.magenta)
                        }
                        .font(.caption)
                        .padding(.top, 2)
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
            }
            .padding(.vertical, 8)
            .overlay(alignment: .bottom) { Rectangle().fill(Theme.line).frame(height: 1) }
            if open {
                VStack(alignment: .leading, spacing: 0) { ForEach(inOrder) { ActivityRow(item: $0) } }.padding(.leading, 12)
            }
        }
    }
}

// MARK: - Rutas: tus amigos en esta ruta

struct FriendsRouteRanking: View {
    let routeID: String
    let color: Color
    @State private var rows: [RouteProgressRow] = []
    @State private var loaded = false
    private var community: Community { Community.shared }

    var body: some View {
        // VStack (no Group): un Group vacío no corre su .task.
        VStack(alignment: .leading, spacing: 0) {
            if community.social && !community.friends.isEmpty && loaded {
                VStack(alignment: .leading, spacing: 8) {
                    Label("Tus amigos en esta ruta", systemImage: "person.2.fill")
                        .font(.headline)
                        .foregroundStyle(Theme.ink)
                    if rows.filter({ $0.userId != community.session?.userID }).isEmpty {
                        Text("Tus amigos todavía no empezaron esta ruta (o no comparten sus listas).")
                            .font(.subheadline)
                            .foregroundStyle(Theme.ink2)
                    }
                    ForEach(Array(rows.enumerated()), id: \.element.id) { index, row in
                        HStack(spacing: 10) {
                            Text("\(index + 1)").font(.subheadline.weight(.heavy).monospacedDigit())
                                .foregroundStyle(index == 0 ? color : Theme.ink2)
                                .frame(width: 22)
                            AvatarView(profile: .of(row.userId, row.who), size: 28)
                            Text(row.userId == community.session?.userID ? "Vos" : "@\(row.username)")
                                .font(.subheadline.weight(.semibold)).foregroundStyle(Theme.ink)
                            Spacer()
                            Text("\(row.issues) leídos").font(.caption).foregroundStyle(Theme.ink2)
                            Label("\(row.medals)", systemImage: "medal.fill").font(.caption.monospacedDigit()).foregroundStyle(Theme.ink2)
                            Text("\(row.points)").font(.subheadline.weight(.heavy).monospacedDigit()).foregroundStyle(Theme.ink)
                        }
                    }
                }
                .padding(14)
                .frame(maxWidth: .infinity, alignment: .leading)
                .modernCard(cornerRadius: 16)
                .padding(.top, 18)
            }
        }
        .task(id: routeID) {
            guard community.social else { return }
            if community.friends.isEmpty { await community.loadFriends() }
            rows = await SocialStore.shared.ranking(route: routeID)
            loaded = true
        }
    }
}

// MARK: - Crear un club

struct CreateClubButton: View {
    let kind: String
    let target: String
    let name: String
    var cover: String? = nil
    /// Los números del club (vacío en una ruta: ahí cuenta el avance de la ruta).
    let items: () -> [ClubItem]
    @State private var showing = false
    private var community: Community { Community.shared }

    var body: some View {
        if community.social {
            Button {
                showing = true
            } label: {
                Label("Crear club de lectura", systemImage: "person.3.fill")
                    .font(.subheadline.weight(.bold))
                    .foregroundStyle(Theme.magenta)
                    .frame(minHeight: 44)
            }
            .buttonStyle(.plain)
            .sheet(isPresented: $showing) {
                CreateClubSheet(kind: kind, target: target, defaultName: name, cover: cover, items: items())
            }
        }
    }
}

struct CreateClubSheet: View {
    let kind: String
    let target: String
    let defaultName: String
    let cover: String?
    let items: [ClubItem]
    @Environment(\.dismiss) private var dismiss
    @State private var name = ""
    @State private var selected: Set<String> = []
    @State private var working = false
    @State private var errorText: String?
    @State private var done = false

    var body: some View {
        NavigationStack {
            Form {
                if done {
                    Section {
                        Label("¡Listo! El club está en Comunidad → Clubes de lectura.", systemImage: "checkmark.circle.fill")
                            .foregroundStyle(Theme.ink)
                    }
                } else {
                    Section {
                        TextField("Nombre del club", text: $name)
                    } footer: {
                        Text(kind == "route"
                             ? "Cada miembro ve los puntos y medallas de los demás en esta ruta."
                             : "\(items.count) números. Cada miembro ve qué leyó cada uno y sus comentarios.")
                    }
                    Section("¿Con quién?") { FriendPicker(selected: $selected) }
                    if let errorText {
                        Text(errorText).font(.footnote).foregroundStyle(Theme.magenta)
                    }
                }
            }
            .tint(Theme.magenta)
            .navigationTitle("Club de lectura")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button(done ? "Cerrar" : "Cancelar") { dismiss() } }
                if !done {
                    ToolbarItem(placement: .confirmationAction) {
                        Button(working ? "Creando…" : "Crear") { Task { await create() } }
                            .disabled(working || selected.isEmpty || name.trimmingCharacters(in: .whitespaces).isEmpty)
                    }
                }
            }
            .onAppear { if name.isEmpty { name = String(defaultName.prefix(80)) } }
        }
    }

    private func create() async {
        working = true
        do {
            _ = try await SocialStore.shared.createClub(name: name, kind: kind, target: target, cover: cover,
                                                        items: items, friends: Array(selected))
            done = true
        } catch {
            errorText = (error as? LocalizedError)?.errorDescription ?? error.localizedDescription
        }
        working = false
    }
}

// MARK: - Pantalla de un club

struct ClubView: View {
    let clubID: String
    @Environment(\.dismiss) private var dismiss
    @State private var club: Club?
    @State private var members: [ClubMember] = []
    @State private var routeRows: [RouteProgressRow] = []
    @State private var comments: [RemoteReview] = []
    @State private var extra: [Int: (title: String?, cover: String?)] = [:]
    @State private var loading = true
    @State private var errorText: String?
    @State private var adding = false
    @State private var confirmDelete = false
    @State private var confirmLeave = false
    private var community: Community { Community.shared }
    private var store: SocialStore { SocialStore.shared }
    private var me: String? { community.session?.userID }

    var body: some View {
        ScrollView {
            LazyVStack(alignment: .leading, spacing: 0) {
                if let club {
                    header(club)
                    membersSection(club)
                    if club.kind == "route" {
                        NavigationLink(value: CommunityRoute.guideRoute(club.target)) {
                            Label("Abrir la ruta", systemImage: "map.fill")
                                .font(.body.weight(.heavy))
                                .frame(maxWidth: .infinity)
                                .padding(13)
                                .foregroundStyle(Theme.onAccent)
                                .background(Theme.magenta, in: RoundedRectangle(cornerRadius: 14))
                        }
                        .buttonStyle(.plain)
                        .padding(.top, 16)
                    } else {
                        if !comments.isEmpty {
                            SectionTitle("Comentarios del club")
                            ForEach(comments) { review in
                                VStack(alignment: .leading, spacing: 0) {
                                    RemoteReviewLink(review: review) { RemoteReviewRow(review: review, showsUser: true) }
                                    SocialBar(user: review.userId, comicKey: review.comicKey, title: review.title, review: review)
                                }
                            }
                        }
                        issuesSection(club)
                    }
                } else if loading {
                    ProgressView().frame(maxWidth: .infinity).padding(.vertical, 30)
                } else {
                    Text(errorText ?? "Este club ya no existe o no sos parte.")
                        .font(.subheadline).foregroundStyle(Theme.ink2).padding(.top, 20)
                }
            }
            .padding(.horizontal, 18)
            .padding(.bottom, 30)
        }
        .background { ModernScreenBackground() }
        .navigationTitle(club?.name ?? "Club")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar(.visible, for: .navigationBar)
        .toolbar {
            if let club {
                ToolbarItem(placement: .topBarTrailing) {
                    Menu {
                        if club.owner == me {
                            Button("Sumar amigos", systemImage: "person.badge.plus") { adding = true }
                            Button("Borrar el club", systemImage: "trash", role: .destructive) { confirmDelete = true }
                        } else {
                            Button("Salir del club", systemImage: "rectangle.portrait.and.arrow.right", role: .destructive) { confirmLeave = true }
                        }
                    } label: {
                        Image(systemName: "ellipsis.circle")
                    }
                    .accessibilityLabel("Opciones del club")
                }
            }
        }
        .refreshable { await load() }
        .task { await load() }
        .sheet(isPresented: $adding) {
            AddClubMembersSheet(clubID: clubID, current: Set(members.map(\.userId))) { Task { await load() } }
        }
        .confirmationDialog("¿Borrar el club para todos?", isPresented: $confirmDelete, titleVisibility: .visible) {
            Button("Borrar el club", role: .destructive) {
                Task {
                    try? await store.deleteClub(clubID)
                    dismiss()
                }
            }
        }
        .confirmationDialog("¿Salir del club?", isPresented: $confirmLeave, titleVisibility: .visible) {
            Button("Salir", role: .destructive) {
                Task {
                    if let me { try? await store.removeMember(me, from: clubID) }
                    dismiss()
                }
            }
        }
    }

    private func header(_ club: Club) -> some View {
        HStack(alignment: .bottom, spacing: 14) {
            if let cover = club.coverUrl ?? club.items.first(where: { $0.c != nil })?.c {
                RemoteCover(url: URL(string: cover)).frame(width: 90)
            }
            VStack(alignment: .leading, spacing: 4) {
                Text(club.name)
                    .font(.system(.title2, weight: .black).width(Theme.titleWidth))
                    .foregroundStyle(Theme.ink)
                Text("Club de lectura · \(club.kindLabel) · \(members.count) \(members.count == 1 ? "miembro" : "miembros")")
                    .font(.subheadline)
                    .foregroundStyle(Theme.ink2)
                if let owner = members.first(where: { $0.userId == club.owner }) {
                    Text(owner.userId == me ? "Lo creaste vos" : "Lo creó @\(owner.username)")
                        .font(.caption).foregroundStyle(Theme.ink2)
                }
            }
        }
        .padding(.top, 8)
    }

    private func membersSection(_ club: Club) -> some View {
        VStack(alignment: .leading, spacing: 10) {
            SectionTitle("Cómo va cada uno")
            if club.kind == "route" {
                let byUser = Dictionary(routeRows.map { ($0.userId, $0) }, uniquingKeysWith: { a, _ in a })
                let sorted = members.sorted { (byUser[$0.userId]?.points ?? -1) > (byUser[$1.userId]?.points ?? -1) }
                ForEach(sorted) { member in
                    memberRow(member, club: club) {
                        if let row = byUser[member.userId] {
                            Text("\(row.points) pts · \(row.issues) leídos · \(row.medals) medallas")
                        } else {
                            Text(member.userId == me || community.friends.contains { $0.id == member.userId }
                                 ? "Todavía no empezó (o no comparte sus listas)"
                                 : "Para ver su avance tienen que ser amigos")
                        }
                    }
                }
            } else {
                let total = max(club.items.count, 1)
                let sorted = members.sorted { $0.readIds.count > $1.readIds.count }
                ForEach(sorted) { member in
                    memberRow(member, club: club) {
                        VStack(alignment: .leading, spacing: 4) {
                            Text("\(member.readIds.count) de \(club.items.count) leídos")
                            ProgressBar(value: Double(member.readIds.count) / Double(total)).frame(height: 6)
                        }
                    }
                }
            }
        }
    }

    private func memberRow<Detail: View>(_ member: ClubMember, club: Club, @ViewBuilder detail: () -> Detail) -> some View {
        HStack(spacing: 10) {
            AvatarView(profile: .of(member.userId, member.who), size: 34)
            VStack(alignment: .leading, spacing: 3) {
                Text(member.userId == me ? "Vos" : "@\(member.username)")
                    .font(.subheadline.weight(.bold)).foregroundStyle(Theme.ink)
                detail().font(.caption).foregroundStyle(Theme.ink2)
            }
            Spacer(minLength: 0)
        }
        .padding(10)
        .modernCard(cornerRadius: 12)
        .contextMenu {
            if club.owner == me && member.userId != me {
                Button("Sacar del club", systemImage: "person.badge.minus", role: .destructive) {
                    Task {
                        try? await store.removeMember(member.userId, from: club.id)
                        await load()
                    }
                }
            }
        }
    }

    private func issuesSection(_ club: Club) -> some View {
        let owned = LocalLibrary.shared.comicsByIssue
        let myRead = Set(store.myReadIDs(club.items))
        return VStack(alignment: .leading, spacing: 0) {
            SectionTitle("Números")
            ForEach(Array(club.items.enumerated()), id: \.offset) { index, item in
                let title = item.t ?? extra[item.id]?.title ?? "Número \(index + 1)"
                let readers = members.filter { $0.readIds.contains(item.id) }
                NavigationLink(value: CVRoute.issue(id: item.id, title: title)) {
                    HStack(spacing: 12) {
                        RemoteCover(url: (item.c ?? extra[item.id]?.cover).flatMap { URL(string: $0) })
                            .frame(width: 40)
                            // Regla de la app: a color solo los que tenés.
                            .grayscale(owned[item.id] == nil ? 1 : 0)
                            .opacity(owned[item.id] == nil ? 0.55 : 1)
                        VStack(alignment: .leading, spacing: 3) {
                            Text(title).font(.subheadline.weight(.semibold)).foregroundStyle(Theme.ink)
                                .multilineTextAlignment(.leading)
                            HStack(spacing: 4) {
                                if myRead.contains(item.id) {
                                    Label("Leído", systemImage: "checkmark").foregroundStyle(Theme.magenta)
                                }
                                if owned[item.id] == nil { Text("No lo tenés").foregroundStyle(Theme.ink2) }
                            }
                            .font(.caption)
                        }
                        Spacer(minLength: 0)
                        HStack(spacing: -8) {
                            ForEach(readers.prefix(4)) { reader in
                                AvatarView(profile: .of(reader.userId, reader.who), size: 22)
                                    .overlay(Circle().stroke(Theme.paper, lineWidth: 1.5))
                            }
                        }
                        .accessibilityLabel("\(readers.count) lo leyeron")
                    }
                    .padding(.vertical, 8)
                    .overlay(alignment: .bottom) { Rectangle().fill(Theme.line).frame(height: 1) }
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
            }
            Text("Las caritas son los miembros que ya lo leyeron. Los comentarios de cada número están en su ficha (\"Lo que dicen tus amigos\").")
                .font(.caption)
                .foregroundStyle(Theme.ink2)
                .padding(.top, 10)
        }
    }

    private func load() async {
        loading = true
        errorText = nil
        do {
            guard let found = try await store.club(clubID) else {
                club = nil
                loading = false
                return
            }
            await store.syncProgress(found)
            club = found
            members = try await store.members(of: clubID)
            let ids = members.map(\.userId)
            if found.kind == "route" {
                let list: [RouteProgressRow] = (try? await community.rest("GET",
                    "route_progress?select=\(SocialStore.routeColumns)&route=eq.\(SocialStore.encode(found.target))&user_id=in.(\(ids.joined(separator: ",")))")) ?? []
                routeRows = list
            } else {
                comments = (try? await community.reviews(users: ids, keys: found.items.map { "issue-\($0.id)" })) ?? []
                await SocialStore.shared.loadReactions(for: comments.map { ($0.userId, $0.comicKey) })
                await fillMissing(found)
            }
        } catch {
            errorText = (error as? LocalizedError)?.errorDescription ?? error.localizedDescription
        }
        loading = false
    }

    /// Tapas y títulos que faltan: se piden a Comic Vine de una vez (hasta 100).
    private func fillMissing(_ club: Club) async {
        guard !ComicVineKey.current.isEmpty else { return }
        let ids = club.items.filter { ($0.c == nil || $0.t == nil) && extra[$0.id] == nil }.map(\.id).prefix(100)
        guard !ids.isEmpty, let found = try? await ComicVineKey.client.issues(ids: Array(ids)) else { return }
        for issue in found {
            let title = issue.volume?.name.map { CVText.issueTitle(series: $0, number: issue.issueNumber) }
            extra[issue.id] = (title, issue.image?.smallUrl ?? issue.image?.thumbUrl)
        }
    }
}

private struct AddClubMembersSheet: View {
    let clubID: String
    let current: Set<String>
    let onDone: () -> Void
    @Environment(\.dismiss) private var dismiss
    @State private var selected: Set<String> = []
    @State private var errorText: String?

    var body: some View {
        NavigationStack {
            Form {
                Section("Sumar al club") { FriendPicker(selected: $selected, exclude: current) }
                if let errorText { Text(errorText).font(.footnote).foregroundStyle(Theme.magenta) }
            }
            .tint(Theme.magenta)
            .navigationTitle("Sumar amigos")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Cancelar") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Sumar") {
                        Task {
                            do {
                                try await SocialStore.shared.addMembers(Array(selected), to: clubID)
                                onDone()
                                dismiss()
                            } catch {
                                errorText = (error as? LocalizedError)?.errorDescription ?? error.localizedDescription
                            }
                        }
                    }
                    .disabled(selected.isEmpty)
                }
            }
        }
    }
}
