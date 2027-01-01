import SwiftUI

// Estadísticas, medallas y favoritos que compartís con tus amigos (0.60).
// Se suben a la tabla `profile_stats` de la comunidad (la ven solo vos y tus amigos mutuos) si está prendido
// "Compartir mis estadísticas, medallas y favoritos" (Editar perfil). El historial detallado nunca se sube.

/// Lo que ven tus amigos: números del año, medallas ganadas, favoritos y lo que más leés.
struct SharedStats: Codable, Equatable {
    struct Favorite: Codable, Equatable, Hashable {
        var kind: String
        var id: Int
        var name: String
        var image: String?
    }

    struct Top: Codable, Equatable, Hashable {
        var name: String
        var count: Int
    }

    var year: Int
    var yearReads: Int
    var totalReads: Int
    var yearPages: Int
    var yearSeconds: Int
    var bestStreak: Int
    var goal: Int
    var medals: [String]
    var favorites: [Favorite]
    var topSeries: [Top]
    /// La medalla que eligió mostrar en su perfil.
    var featuredMedal: String? = nil
}

@MainActor
enum SharedStatsStore {
    private static let sentKey = "community.statsSent"

    /// Tus números de ahora.
    static func current() async -> SharedStats {
        let stats = ReadingStats.current()
        let year = ReadingStats.thisYear
        await ProfileRouteScore.shared.refresh()
        let general = Medals.all(stats, route: ProfileRouteScore.shared.score).filter(\.earned)
        // Las de historias van con su nivel; como mucho 120, para no pasar el tope de la base de datos.
        let mine = general + Medals.stories().filter(\.earned).prefix(120)
        let medals = mine.map(\.sharedID)
        let featured = FeaturedMedal.shared.medal(in: general)?.sharedID
        return SharedStats(
            year: year,
            yearReads: stats.reads(year: year).count,
            totalReads: stats.reads(year: nil).count,
            yearPages: stats.pages(year: year),
            yearSeconds: Int(stats.seconds(year: year)),
            bestStreak: stats.longestStreak(),
            goal: ReadingGoal.goal(year),
            medals: medals,
            favorites: ProfileFavorites.shared.items.map {
                SharedStats.Favorite(kind: $0.kind.rawValue, id: $0.cvID, name: String($0.name.prefix(80)), image: $0.image)
            },
            topSeries: stats.top(.series, year: year, limit: 3).map { SharedStats.Top(name: String($0.name.prefix(80)), count: $0.count) },
            featuredMedal: featured)
    }

    /// Sube tus números si cambiaron (o los borra si dejaste de compartirlos).
    static func sync(force: Bool = false) async {
        let community = Community.shared
        guard community.isLoggedIn, community.hasV5, !AccountProgress.shared.holdsSharing, let me = community.session?.userID else { return }
        let key = community.scoped(sentKey)
        let defaults = UserDefaults.standard
        guard community.sharesStats else {
            if defaults.string(forKey: key) != nil || force {
                _ = try? await community.rest("DELETE", "profile_stats?user_id=eq.\(me)", prefer: "return=minimal")
                defaults.removeObject(forKey: key)
            }
            return
        }
        let mine = await current()
        let encoder = JSONEncoder()
        encoder.outputFormatting = .sortedKeys
        guard let data = try? encoder.encode(mine), let signature = String(data: data, encoding: .utf8),
              let object = try? JSONSerialization.jsonObject(with: data) else { return }
        if !force && defaults.string(forKey: key) == signature { return }
        let row: [String: Any] = ["user_id": me, "data": object, "updated_at": ISO8601DateFormatter().string(from: Date())]
        do {
            _ = try await community.rest("POST", "profile_stats?on_conflict=user_id", body: [row],
                                         prefer: "resolution=merge-duplicates,return=minimal")
            defaults.set(signature, forKey: key)
        } catch {}
    }

    private struct Row: Decodable { let data: SharedStats }

    /// Los números de un amigo (nil si no los comparte o no son amigos).
    static func fetch(_ userID: String) async -> SharedStats? {
        let community = Community.shared
        guard community.hasV5 else { return nil }
        if userID == community.session?.userID { await sync() }
        let rows: [Row]? = try? await community.rest("GET", "profile_stats?user_id=eq.\(userID)&select=data&limit=1")
        return rows?.first?.data
    }
}

// MARK: - En el perfil de un amigo

extension SharedStats {
    /// La medalla que eligió mostrar (con su dibujo), si la tiene.
    @MainActor var featured: Medal? {
        guard let featuredMedal else { return nil }
        if let story = Medal(sharedID: featuredMedal) { return story }
        guard medals.contains(featuredMedal) else { return nil }
        return Medals.all(ReadingStats(reads: [], sessions: []), route: GuideProgress.Score())
            .first { $0.id == featuredMedal }
            .map { Medal(id: $0.id, icon: $0.icon, title: $0.title, detail: $0.detail, earned: true) }
    }
}

/// Su año en cómics, sus medallas (tocá una para ver cómo se gana) y sus favoritos.
struct FriendStatsSection: View {
    let stats: SharedStats
    @State private var selected: Medal?

    /// Todas las medallas (para los nombres y cómo se gana cada una).
    private var catalog: [Medal] { Medals.all(ReadingStats(reads: [], sessions: []), route: GuideProgress.Score()) }

    /// Las medallas que ganó, de la más difícil a la más fácil.
    private func earned(_ catalog: [Medal]) -> [Medal] {
        let ids = Set(stats.medals)
        return catalog.filter { ids.contains($0.id) }
            .map { Medal(id: $0.id, icon: $0.icon, title: $0.title, detail: $0.detail, earned: true) }
            .appending(stats.medals.compactMap { Medal(sharedID: $0) })
            .sorted { $0.tier != $1.tier ? $0.tier > $1.tier : $0.title < $1.title }
    }

    var body: some View {
        let catalog = catalog
        let medals = earned(catalog)
        VStack(alignment: .leading, spacing: 0) {
            Text(stats.year == ReadingStats.thisYear ? "Su año en cómics" : "Su \(String(stats.year)) en cómics")
                .font(.headline)
                .foregroundStyle(Theme.ink)
                .padding(.top, 22)
            LazyVGrid(columns: [GridItem(.flexible(), spacing: 10), GridItem(.flexible(), spacing: 10)], spacing: 10) {
                number(ReadingStats.number(stats.yearReads), "cómics este año", "books.vertical.fill")
                number(ReadingStats.number(stats.yearPages), "páginas", "doc.text.fill")
                number(hours, "leyendo", "clock.fill")
                number("\(stats.bestStreak) \(stats.bestStreak == 1 ? "día" : "días")", "mejor racha", "flame.fill")
            }
            .padding(.top, 10)
            if stats.goal > 0 {
                goalCard.padding(.top, 10)
            }
            if !stats.topSeries.isEmpty {
                VStack(alignment: .leading, spacing: 6) {
                    Text("Lo que más lee este año").font(.subheadline.weight(.bold)).foregroundStyle(Theme.ink)
                    ForEach(Array(stats.topSeries.enumerated()), id: \.offset) { index, top in
                        HStack {
                            Text("\(index + 1).").font(.subheadline.weight(.heavy)).foregroundStyle(Theme.magenta)
                            Text(top.name).font(.subheadline).foregroundStyle(Theme.ink).lineLimit(1)
                            Spacer()
                            Text("\(top.count)").font(.subheadline.weight(.semibold)).foregroundStyle(Theme.ink2)
                        }
                    }
                }
                .padding(12)
                .modernCard(cornerRadius: 14)
                .padding(.top, 10)
            }

            HStack(alignment: .firstTextBaseline) {
                Text("Medallas").font(.headline).foregroundStyle(Theme.ink)
                Spacer()
                Text("\(medals.count) ganadas").font(.subheadline.weight(.semibold)).foregroundStyle(Theme.ink2)
            }
            .padding(.top, 22)
            if medals.isEmpty {
                Text("Todavía no ganó ninguna.").font(.subheadline).foregroundStyle(Theme.ink2).padding(.top, 6)
            } else {
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(alignment: .top, spacing: 12) {
                        ForEach(medals) { medal in
                            Button { selected = medal } label: {
                                VStack(spacing: 4) {
                                    MedalBadge(medal: medal, size: 70)
                                    Text(medal.title)
                                        .font(.caption2.weight(.bold))
                                        .foregroundStyle(Theme.ink)
                                        .multilineTextAlignment(.center)
                                        .lineLimit(2, reservesSpace: true)
                                }
                                .frame(width: 84)
                            }
                            .buttonStyle(CardPressStyle())
                            .accessibilityLabel(medal.title)
                            .accessibilityHint("Muestra cómo se gana")
                        }
                    }
                    .padding(.vertical, 6)
                }
            }

            if !stats.favorites.isEmpty {
                Text("Favoritos").font(.headline).foregroundStyle(Theme.ink).padding(.top, 18)
                HStack(alignment: .top, spacing: 10) {
                    ForEach(stats.favorites.prefix(ProfileFavorites.limit), id: \.self) { favorite($0) }
                    ForEach(0..<max(0, ProfileFavorites.limit - stats.favorites.count), id: \.self) { _ in
                        Color.clear.frame(maxWidth: .infinity)
                    }
                }
                .padding(.top, 8)
            }
        }
        .alert(selected?.title ?? "", isPresented: Binding(get: { selected != nil }, set: { if !$0 { selected = nil } })) {
            Button("Listo", role: .cancel) { selected = nil }
        } message: {
            Text("Cómo se gana: \(selected?.detail ?? "")")
        }
    }

    private var hours: String {
        let hours = Double(stats.yearSeconds) / 3600
        if hours < 1 { return "\(stats.yearSeconds / 60) min" }
        return hours < 10 ? String(format: "%.1f h", hours) : "\(Int(hours)) h"
    }

    private var goalCard: some View {
        let progress = min(1, Double(stats.yearReads) / Double(max(stats.goal, 1)))
        return VStack(alignment: .leading, spacing: 6) {
            HStack {
                Label("Meta del año", systemImage: "target").font(.subheadline.weight(.bold)).foregroundStyle(Theme.ink)
                Spacer()
                Text("\(stats.yearReads) de \(stats.goal)").font(.subheadline.weight(.semibold)).foregroundStyle(Theme.ink2)
            }
            ProgressBar(value: progress)
        }
        .padding(12)
        .modernCard(cornerRadius: 14)
    }

    private func number(_ value: String, _ label: String, _ icon: String) -> some View {
        VStack(alignment: .leading, spacing: 2) {
            Image(systemName: icon).font(.caption.weight(.bold)).foregroundStyle(Theme.magenta)
            Text(value).font(.title3.weight(.black)).foregroundStyle(Theme.ink).lineLimit(1).minimumScaleFactor(0.7)
            Text(label).font(.caption).foregroundStyle(Theme.ink2)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(12)
        .modernCard(cornerRadius: 14)
        .accessibilityElement(children: .combine)
    }

    @ViewBuilder
    private func favorite(_ item: SharedStats.Favorite) -> some View {
        let kind = FavoriteItem.Kind(rawValue: item.kind) ?? .series
        let card = VStack(spacing: 6) {
            if kind == .series {
                RemoteCover(url: item.image.flatMap { URL(string: $0) })
            } else {
                RemoteCircle(url: item.image.flatMap { URL(string: $0) }, name: item.name)
                    .aspectRatio(1, contentMode: .fit)
                    .padding(.top, 8)
            }
            Text(item.name)
                .font(.caption.weight(.bold))
                .foregroundStyle(Theme.ink)
                .lineLimit(2, reservesSpace: true)
                .multilineTextAlignment(.center)
            Text(kind.label).font(.caption2).foregroundStyle(Theme.ink2)
        }
        .frame(maxWidth: .infinity)
        .accessibilityElement(children: .combine)

        let route: CVRoute = switch kind {
        case .series: .series(id: item.id, name: item.name)
        case .person: .person(id: item.id, name: item.name)
        case .character: .character(id: item.id, name: item.name)
        }
        NavigationLink(value: route) { card }
            .buttonStyle(CardPressStyle())
            .frame(maxWidth: .infinity)
    }
}

private extension Array {
    func appending(_ more: [Element]) -> [Element] { self + more }
}
