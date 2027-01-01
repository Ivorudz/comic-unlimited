import SwiftUI
import UIKit
import PhotosUI

// Perfiles de la comunidad (0.30): tu perfil (nombre, bio, emoji, si compartís tus listas)
// y el perfil de cada amigo (sus números, comentarios y listas). Todo lo ven solo tus amigos.

// MARK: - "Foto" (emoji o inicial)

struct AvatarView: View {
    let profile: CommunityProfile?
    var size: CGFloat = 40
    /// Una foto elegida que todavía no se guardó (en Editar perfil).
    var preview: UIImage? = nil
    @State private var picture: UIImage?

    var body: some View {
        let text = profile?.initial ?? "?"
        let isEmoji = profile?.avatar.map { !$0.isEmpty && !$0.contains(":") } ?? false
        ZStack {
            if let shown = preview ?? picture {
                Image(uiImage: shown).resizable().scaledToFill()
            } else {
                Circle().fill(isEmoji ? Theme.chip : Theme.magenta)
                Text(text)
                    .font(.system(size: size * (isEmoji ? 0.55 : 0.45), weight: .heavy))
                    .foregroundStyle(isEmoji ? Theme.ink : .white)
            }
        }
        .frame(width: size, height: size)
        .clipShape(Circle())
        // Foto subida o héroe de Comic Vine (ProfilePhoto.swift); si no se puede ver, queda la inicial.
        .task(id: "\(profile?.id ?? "")|\(profile?.avatar ?? "")") {
            picture = nil
            picture = await ProfilePhoto.image(for: profile)
        }
    }
}

// MARK: - Aviso: actualizar la base de datos

/// Si la base de datos se armó antes de la 0.30, hay que pegar un texto corto más en Supabase.
struct DatabaseUpdateBanner: View {
    @State private var copied = false
    private var community: Community { Community.shared }

    /// Link directo al SQL Editor del proyecto (el código del proyecto sale de su dirección).
    private var sqlEditorURL: URL? {
        guard let host = URL(string: community.projectURL)?.host,
              let ref = host.components(separatedBy: ".").first else { return nil }
        return URL(string: "https://supabase.com/dashboard/project/\(ref)/sql/new")
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            Label("Falta actualizar la base de datos", systemImage: "arrow.triangle.2.circlepath")
                .font(.subheadline.weight(.bold))
                .foregroundStyle(Theme.ink)
            Text("Para respuestas, reacciones, recomendaciones, clubes de lectura, rutas entre amigos, compartir tus estadísticas, medallas y favoritos, y poder borrar tu cuenta: copiá este texto, abrí el SQL Editor de Supabase, pegalo y tocá Run (no borra nada). Lo hace una sola persona, la que creó la comunidad. Después volvé a esta pantalla.")
                .font(.caption)
                .foregroundStyle(Theme.ink2)
            HStack {
                Button(copied ? "¡Copiado!" : "Copiar el texto") {
                    UIPasteboard.general.string = CommunitySetup.updateV3
                    copied = true
                }
                .buttonStyle(.borderedProminent)
                .tint(Theme.magenta)
                if let sqlEditorURL {
                    Link("Abrir SQL Editor", destination: sqlEditorURL)
                        .font(.subheadline.weight(.semibold))
                }
            }
        }
        .padding(12)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(Theme.card, in: RoundedRectangle(cornerRadius: 12))
        .overlay(RoundedRectangle(cornerRadius: 12).stroke(Theme.magenta.opacity(0.6)))
        .padding(.top, 12)
    }
}

// MARK: - Un comentario en "Tus amigos comentaron"

/// Arriba quién lo escribió (toca y abre su perfil); abajo el cómic (toca y abre su ficha).
struct FeedItem: View {
    let review: RemoteReview
    /// Adentro de un grupo el nombre ya está arriba.
    var nested = false

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            if !nested { FeedAuthor(review: review) }
            RemoteReviewLink(review: review) { RemoteReviewRow(review: review, showsUser: true, showsName: false) }
            SocialBar(user: review.userId, comicKey: review.comicKey, title: review.title, review: review)
        }
    }
}

/// La foto y el nombre de quien escribió: tocar tu nombre abre tu perfil; el de un amigo, el suyo.
struct FeedAuthor: View {
    let review: RemoteReview

    var body: some View {
        NavigationLink(value: review.userId == Community.shared.session?.userID
                       ? CommunityRoute.editProfile : CommunityRoute.profile(review.userId)) {
            HStack(spacing: 6) {
                AvatarView(profile: CommunityProfile(id: review.userId, username: review.username,
                                                     avatar: review.profiles?.avatar), size: 22)
                Text("@\(review.username)")
                    .font(.caption.weight(.bold))
                    .foregroundStyle(Theme.magenta)
                Spacer()
            }
            .padding(.top, 10)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
    }
}

// MARK: - Varias cosas juntas (FeedGrouping.swift)

extension FeedGrouping {
    /// Comentarios y puntajes: se juntan los que son solo puntaje.
    static func reviews(_ list: [RemoteReview]) -> [FeedBlock<RemoteReview>] {
        blocks(list, id: { $0.id }, group: { review in
            (review.comment ?? "").isEmpty && (review.pages ?? []).isEmpty ? review.userId : nil
        }, date: { $0.date })
    }

    /// Actividad: lo empezado por un lado y lo terminado por otro; lo que ya se terminó no se repite como "empezó".
    static func activity(_ list: [ActivityItem]) -> [FeedBlock<ActivityItem>] {
        var finished: Set<String> = []
        var shown: [ActivityItem] = []
        for item in list {
            let comic = "\(item.userId)|\(item.title)"
            if item.verb == ActivityVerb.finished.rawValue { finished.insert(comic) }
            if item.verb == ActivityVerb.started.rawValue && finished.contains(comic) { continue }
            shown.append(item)
        }
        return blocks(shown, id: { $0.id }, group: { item in
            item.verb == ActivityVerb.started.rawValue || item.verb == ActivityVerb.finished.rawValue ? "\(item.userId)|\(item.verb)" : nil
        }, date: { $0.date })
    }
}

/// Hasta 6 tapas en una fila; si hay más, la última dice cuántas faltan.
struct CoverStrip: View {
    struct Cover {
        let url: String?
        /// Puntaje corto, abajo de la tapa.
        var below: String?
    }
    let covers: [Cover]

    var body: some View {
        let shown = covers.count > 6 ? Array(covers.prefix(5)) : covers
        HStack(alignment: .top, spacing: 8) {
            ForEach(0..<6, id: \.self) { index in
                if index < shown.count {
                    VStack(spacing: 3) {
                        RemoteCover(url: shown[index].url.flatMap { URL(string: $0) })
                        if let below = shown[index].below {
                            Text(below).font(.caption2.weight(.semibold)).foregroundStyle(Theme.ink).lineLimit(1).minimumScaleFactor(0.7)
                        }
                    }
                    .frame(maxWidth: .infinity)
                } else if index == 5 && covers.count > 6 {
                    Theme.chip
                        .aspectRatio(2 / 3, contentMode: .fit)
                        .overlay { Text("+\(covers.count - 5)").font(.subheadline.weight(.bold)).foregroundStyle(Theme.ink) }
                        .clipShape(RoundedRectangle(cornerRadius: 6))
                        .frame(maxWidth: .infinity)
                } else {
                    // Lugar vacío, para que las tapas no se agranden si son pocas.
                    Color.clear.frame(maxWidth: .infinity, maxHeight: 1)
                }
            }
        }
        .accessibilityHidden(true)
    }
}

/// Varios cómics puntuados por la misma persona en poco tiempo: una tarjeta que se abre al tocarla.
struct ReviewGroupCard<Row: View>: View {
    /// Del más nuevo al más viejo.
    let items: [RemoteReview]
    @ViewBuilder let row: (RemoteReview) -> Row
    @State private var open = false

    private var allSame: Bool { items.allSatisfy { $0.rating == items[0].rating && $0.thumbs == items[0].thumbs } }

    private static func score(_ review: RemoteReview) -> String {
        [review.rating.map { "★\($0)" }, review.thumbs.map { $0 < 0 ? "👎" : $0 == 1 ? "👍" : "👍👍" }]
            .compactMap { $0 }.joined(separator: " ")
    }

    var body: some View {
        let first = items[0], inOrder = Array(items.reversed()), same = allSame
        let mine = first.userId == Community.shared.session?.userID
        VStack(alignment: .leading, spacing: 0) {
            FeedAuthor(review: first)
            Button { withAnimation { open.toggle() } } label: {
                VStack(alignment: .leading, spacing: 4) {
                    Text("\(mine ? "Puntuaste" : "Puntuó") \(items.count) cómics\(same ? " por igual" : "")")
                        .font(.subheadline.weight(.bold))
                        .foregroundStyle(Theme.ink)
                    HStack(spacing: 6) {
                        if same { Text(Self.score(first)).foregroundStyle(Theme.ink) }
                        if let date = first.date {
                            Text(date.formatted(date: .abbreviated, time: .omitted)).foregroundStyle(Theme.ink2)
                        }
                    }
                    .font(.caption)
                    Text(FeedGrouping.titles(inOrder.map(\.title)))
                        .font(.caption)
                        .foregroundStyle(Theme.ink2)
                        .lineLimit(2)
                        .multilineTextAlignment(.leading)
                    if !open {
                        CoverStrip(covers: inOrder.map { .init(url: $0.coverUrl, below: same ? nil : Self.score($0)) })
                            .padding(.top, 4)
                    }
                    Text(open ? "Ver menos" : "Ver los \(items.count)")
                        .font(.subheadline.weight(.bold))
                        .foregroundStyle(Theme.magenta)
                        .padding(.top, 4)
                }
                .padding(.vertical, 10)
                .frame(maxWidth: .infinity, alignment: .leading)
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            if open {
                VStack(alignment: .leading, spacing: 0) { ForEach(inOrder) { row($0) } }.padding(.leading, 12)
            } else {
                Rectangle().fill(Theme.line).frame(height: 1)
            }
        }
    }
}

// MARK: - Perfil de un amigo

struct FriendProfileView: View {
    let userID: String
    @State private var profile: CommunityProfile?
    @State private var activity: [RemoteReview] = []
    @State private var tab = 0
    @State private var loading = true
    @State private var errorText: String?
    @State private var confirmingBlock = false
    /// Sus números, medallas y favoritos (si los comparte).
    @State private var shared: SharedStats?
    @Environment(\.dismiss) private var dismiss
    private var community: Community { Community.shared }

    private var opinions: [RemoteReview] {
        activity.filter { $0.comment != nil || $0.rating != nil || $0.thumbs != nil || $0.pages != nil }
    }
    private func list(_ status: String) -> [RemoteReview] { activity.filter { $0.status == status } }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 0) {
                HStack(alignment: .center, spacing: 14) {
                    AvatarView(profile: profile, size: 64)
                    VStack(alignment: .leading, spacing: 3) {
                        Text(profile?.name ?? "")
                            .font(.system(size: 22, weight: .black).width(Theme.titleWidth))
                            .foregroundStyle(Theme.ink)
                        if let profile, profile.displayName?.isEmpty == false {
                            Text("@\(profile.username)").font(.subheadline).foregroundStyle(Theme.ink2)
                        }
                    }
                    Spacer(minLength: 0)
                    if let medal = shared?.featured {
                        VStack(spacing: 2) {
                            MedalBadge(medal: medal, size: 56)
                            Text(medal.title)
                                .font(.caption2.weight(.bold))
                                .foregroundStyle(Theme.ink2)
                                .lineLimit(1)
                        }
                        .frame(maxWidth: 90)
                        .accessibilityElement(children: .combine)
                        .accessibilityLabel("Medalla destacada: \(medal.title)")
                    }
                }
                .padding(.top, 10)

                if community.isMuted(userID) {
                    Label("Silenciado: no ves sus cosas en Comunidad.", systemImage: "speaker.slash")
                        .font(.footnote.weight(.semibold))
                        .foregroundStyle(Theme.ink2)
                        .padding(.top, 10)
                }

                if let bio = profile?.bio, !bio.isEmpty {
                    Text(bio)
                        .font(.subheadline)
                        .foregroundStyle(Theme.ink)
                        .padding(.top, 10)
                }

                // De alguien de una comunidad que no es tu amigo no se ven sus listas ni sus números.
                if let profile, !isMine, !isFriend { friendButton(profile) }

                if isMine || isFriend { HStack(spacing: 10) {
                    stat("\(profile?.readCount ?? list("leido").count)", "leídos")
                    stat("\(opinions.filter { $0.comment != nil }.count)", "comentarios")
                    stat("\(opinions.filter { $0.rating != nil || $0.thumbs != nil }.count)", "puntuados")
                }
                .padding(.top, 14) }

                if let shared {
                    FriendStatsSection(stats: shared)
                }

                Picker("", selection: $tab) {
                    Text("Comentarios").tag(0)
                    Text("Leyendo").tag(1)
                    Text("Quiere leer").tag(2)
                    Text("Leídos").tag(3)
                }
                .pickerStyle(.segmented)
                .padding(.top, 16)

                if loading {
                    ProgressView().frame(maxWidth: .infinity).padding(.vertical, 20)
                } else if let errorText {
                    Text(errorText).font(.subheadline).foregroundStyle(Theme.ink2).padding(.top, 12)
                } else {
                    let items: [RemoteReview] = [opinions, list("leyendo"), list("quiero"), list("leido")][tab]
                    if items.isEmpty {
                        Text(tab == 0 ? "Todavía no comentó ni puntuó nada."
                             : (profile?.shareLists == false ? "No comparte sus listas." : "No hay nada en esta lista."))
                            .font(.subheadline)
                            .foregroundStyle(Theme.ink2)
                            .padding(.top, 12)
                    }
                    ForEach(items) { item in
                        RemoteReviewLink(review: item) { RemoteReviewRow(review: item, showsUser: true) }
                    }
                }
            }
            .padding(.horizontal, 18)
            .padding(.bottom, 30)
        }
        .background { ModernScreenBackground() }
        .navigationTitle(profile?.name ?? "Perfil")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar(.visible, for: .navigationBar)
        .toolbar {
            if let profile, profile.id != community.session?.userID {
                ToolbarItem(placement: .topBarTrailing) {
                    Menu {
                        if community.isMuted(profile.id) {
                            Button("Dejar de silenciar", systemImage: "speaker.wave.2") { community.unmute(profile.id) }
                        } else {
                            Button("Silenciar", systemImage: "speaker.slash") { community.mute(profile) }
                        }
                        Button("Bloquear", systemImage: "hand.raised", role: .destructive) { confirmingBlock = true }
                    } label: {
                        Image(systemName: "ellipsis.circle")
                            .frame(width: 44, height: 44)
                    }
                    .accessibilityLabel("Más opciones")
                }
            }
        }
        .confirmationDialog("¿Bloquear a @\(profile?.username ?? "")?", isPresented: $confirmingBlock, titleVisibility: .visible) {
            Button("Bloquear", role: .destructive) {
                guard let profile else { return }
                Task {
                    try? await community.block(profile)
                    dismiss()
                }
            }
        } message: {
            Text("Deja de ser tu amigo: no ve más tus comentarios ni listas, y no te aparecen sus cosas ni sus pedidos. Se deshace en ⚙︎ → Silenciados.")
        }
        .refreshable { await load() }
        .task { if profile == nil { await load() } }
    }

    private var isMine: Bool { userID == community.session?.userID }
    private var isFriend: Bool { community.friends.contains { $0.id == userID } }

    private func friendButton(_ person: CommunityProfile) -> some View {
        let asked = community.pending.contains { $0.id == userID }
        return Button {
            Task {
                do {
                    try await community.follow(person)
                    await load()
                } catch { errorText = Community.explain(error) }
            }
        } label: {
            Text(asked ? "Pedido enviado" : community.requests.contains { $0.id == userID } ? "Aceptar como amigo" : "Agregar como amigo")
                .font(.body.weight(.heavy))
                .frame(maxWidth: .infinity)
                .padding(13)
                .detailButtonBackground(.accent)
        }
        .buttonStyle(.plain)
        .disabled(asked)
        .opacity(asked ? 0.6 : 1)
        .padding(.top, 14)
    }

    private func stat(_ value: String, _ label: String) -> some View {
        VStack(spacing: 2) {
            Text(value).font(.system(size: 20, weight: .black)).foregroundStyle(Theme.ink)
            Text(label).font(.caption).foregroundStyle(Theme.ink2)
        }
        .frame(maxWidth: .infinity)
        .padding(.vertical, 10)
        .background(Theme.card, in: RoundedRectangle(cornerRadius: 12))
    }

    private func load() async {
        loading = true
        errorText = nil
        do {
            profile = try await community.profile(id: userID)
            activity = try await community.activity(of: userID)
            shared = await SharedStatsStore.fetch(userID)
            if profile != nil, activity.isEmpty, community.friends.contains(where: { $0.id == userID }) == false {
                errorText = "Para ver sus comentarios y listas, tienen que agregarse los dos."
            }
        } catch {
            errorText = (error as? LocalizedError)?.errorDescription ?? error.localizedDescription
        }
        loading = false
    }
}

// MARK: - Editar tu perfil

struct EditProfileView: View {
    @Environment(\.dismiss) private var dismiss
    @State private var displayName = ""
    @State private var bio = ""
    @State private var avatar = ""
    /// Foto de la galería o de la cámara elegida (se sube al tocar Guardar).
    @State private var pendingPhoto: UIImage?
    @State private var photoItem: PhotosPickerItem?
    @State private var showCamera = false
    @State private var showHeroes = false
    @State private var shareLists = true
    @State private var shareStats = true
    @State private var saving = false
    @State private var errorText: String?
    private var community: Community { Community.shared }

    private let emojis = ["🦸", "🦹", "🕷️", "🦇", "⚡️", "🔥", "🛡️", "🤖", "👽", "🐉", "💀", "⭐️"]

    var body: some View {
        Form {
            if community.needsDatabaseUpdate && !(CommonServer.isSet && community.isHome) {
                Section { DatabaseUpdateBanner() }
            }
            Section {
                HStack {
                    Spacer()
                    AvatarView(profile: CommunityProfile(id: community.me?.id ?? "", username: community.me?.username ?? "?",
                                                         displayName: displayName, avatar: avatar), size: 96,
                               preview: pendingPhoto)
                    Spacer()
                }
                HStack(spacing: 8) {
                    PhotosPicker(selection: $photoItem, matching: .images) {
                        Label("Galería", systemImage: "photo.on.rectangle")
                            .frame(maxWidth: .infinity)
                    }
                    if CameraPicker.isAvailable {
                        Button { showCamera = true } label: {
                            Label("Cámara", systemImage: "camera").frame(maxWidth: .infinity)
                        }
                    }
                    Button { showHeroes = true } label: {
                        Label("Héroe", systemImage: "bolt.shield").frame(maxWidth: .infinity)
                    }
                }
                .buttonStyle(.bordered)
                .font(.subheadline.weight(.semibold))
                .labelStyle(.titleAndIcon)
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 8) {
                        Button("Inicial") { avatar = ""; pendingPhoto = nil }
                            .buttonStyle(.bordered)
                        ForEach(emojis, id: \.self) { emoji in
                            Button { avatar = emoji; pendingPhoto = nil } label: { Text(emoji) }
                                .font(.title2)
                                .padding(4)
                                .background(avatar == emoji ? Theme.magenta.opacity(0.25) : .clear,
                                            in: RoundedRectangle(cornerRadius: 8))
                        }
                    }
                }
            } header: {
                Text("Tu foto")
            } footer: {
                Text("Una foto de tu galería o de la cámara, un héroe de Comic Vine, un emoji o tu inicial. La ven tus amigos y tus comunidades.")
            }

            Section("Nombre y bio") {
                TextField("Nombre para mostrar (opcional)", text: $displayName)
                TextField("Una frase sobre vos (opcional)", text: $bio, axis: .vertical)
                    .lineLimit(2...4)
            }

            Section {
                Toggle("Compartir mis listas con mis amigos", isOn: $shareLists)
            } footer: {
                Text("Tus amigos ven qué estás leyendo, qué querés leer y qué leíste, qué empezás y terminás, y tus puntos en las rutas. Tus comentarios y puntajes los ven siempre (y también tus comunidades, si elegís mostrarlos ahí).")
            }

            Section {
                Toggle("Compartir mis estadísticas, medallas y favoritos", isOn: $shareStats)
            } footer: {
                Text("Tus amigos ven en tu perfil cuántos cómics leíste este año, páginas, horas, tu mejor racha, tu meta, las series que más leés, tus medallas y tus favoritos. Tu historial (qué leíste, cuándo y cuánto tiempo) no lo ve nadie más.")
            }

            Section {
                Button {
                    Task { await save() }
                } label: {
                    if saving { ProgressView() } else { Text("Guardar") }
                }
                .disabled(saving || !community.hasProfileV2)
                if let errorText {
                    Text(errorText).font(.footnote).foregroundStyle(Theme.magenta)
                }
            }
        }
        .tint(Theme.magenta)
        .onChange(of: photoItem) {
            guard let item = photoItem else { return }
            Task {
                if let data = try? await item.loadTransferable(type: Data.self), let image = UIImage(data: data) {
                    pendingPhoto = image
                }
                photoItem = nil
            }
        }
        .fullScreenCover(isPresented: $showCamera) {
            CameraPicker { image in pendingPhoto = image }.ignoresSafeArea()
        }
        .sheet(isPresented: $showHeroes) {
            HeroPickerSheet { id, url in
                guard let code = ProfilePhoto.heroCode(id) else { return }
                HeroImages.remember(id, url: url)
                avatar = code
                pendingPhoto = nil
            }
        }
        .navigationTitle("Editar perfil")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar(.visible, for: .navigationBar)
        .task {
            await community.loadMe()
            displayName = community.me?.displayName ?? ""
            bio = community.me?.bio ?? ""
            avatar = community.me?.avatar ?? ""
            shareLists = community.me?.shareLists ?? true
            shareStats = community.sharesStats
        }
    }

    private func save() async {
        saving = true
        errorText = nil
        do {
            let old = community.me?.avatar
            var chosen = avatar
            if let pendingPhoto { chosen = try await community.uploadProfilePhoto(pendingPhoto) }
            try await community.updateProfile(displayName: String(displayName.prefix(40)),
                                              bio: String(bio.prefix(200)),
                                              avatar: chosen, shareLists: shareLists)
            // La foto anterior ya no se usa: se borra.
            if let old, old != chosen { await community.deleteProfilePhoto(old) }
            if community.sharesStats != shareStats {
                community.sharesStats = shareStats
                await SharedStatsStore.sync(force: true)
            }
            dismiss()
        } catch {
            errorText = (error as? LocalizedError)?.errorDescription ?? error.localizedDescription
        }
        saving = false
    }
}

// MARK: - Tarjeta en la pestaña Perfil

struct ProfileCommunityCard: View {
    @Environment(\.selectTab) private var selectTab
    private var community: Community { Community.shared }

    var body: some View {
        if community.isLoggedIn, let me = community.me {
            NavigationLink(value: CommunityRoute.editProfile) {
                HStack(spacing: 12) {
                    AvatarView(profile: me, size: 52)
                    VStack(alignment: .leading, spacing: 3) {
                        Text(me.name).font(.system(size: 17, weight: .heavy)).foregroundStyle(Theme.ink)
                        Text("@\(me.username) · \(community.friends.count) \(community.friends.count == 1 ? "amigo" : "amigos")")
                            .font(.caption).foregroundStyle(Theme.ink2)
                        if let bio = me.bio, !bio.isEmpty {
                            Text(bio).font(.caption).foregroundStyle(Theme.ink).lineLimit(2)
                        }
                    }
                    Spacer(minLength: 0)
                    Text("Editar perfil")
                        .font(.caption.weight(.bold))
                        .foregroundStyle(Theme.magenta)
                }
                .padding(12)
                .modernCard(cornerRadius: 14)
            }
            .buttonStyle(.plain)
            .padding(.top, 12)
            .task {
                await community.loadMe()
                await community.loadFriends()
            }
        } else {
            Button { selectTab(.community) } label: {
                HStack(spacing: 12) {
                    Image(systemName: "person.crop.circle.badge.plus")
                        .font(.title2)
                        .foregroundStyle(Theme.magenta)
                    VStack(alignment: .leading, spacing: 2) {
                        Text("Creá tu cuenta o entrá").font(.headline).foregroundStyle(Theme.ink)
                        Text("Guarda tu progreso y te deja entrar a comunidades").font(.subheadline).foregroundStyle(Theme.ink2)
                    }
                    .multilineTextAlignment(.leading)
                    Spacer(minLength: 0)
                }
                .padding(12)
                .modernCard(cornerRadius: 14)
            }
            .buttonStyle(CardPressStyle())
            .padding(.top, 12)
        }
    }
}
