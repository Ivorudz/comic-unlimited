import SwiftUI

// Pestaña Perfil (0.57): tu encabezado (comunidad y nivel de Rutas), números del año, accesos
// (Estadísticas, Medallas, Mis comentarios, Historial, Tu año en cómics), favoritos y tus listas
// en filas de tapas. La Configuración está aparte, en el engranaje de arriba (SettingsView.swift).

struct ProfileView: View {
    @State private var editingFavorites = false
    @AppStorage(ReadingGoal.currentKey) private var goal = 0
    private var library: RealLibrary { RealLibrary.shared }
    private var routeScore: ProfileRouteScore { ProfileRouteScore.shared }

    private static let lists: [RealLibrary.Status] = [.reading, .wantToRead, .read]

    var body: some View {
        let stats = ReadingStats.current()
        let thisYear = stats.reads(year: ReadingStats.thisYear).count

        TabStack(tab: .profile) {
            TabScrollView(tab: .profile) {
                VStack(alignment: .leading, spacing: 0) {
                    HStack(alignment: .center) {
                        Text("Perfil")
                            .font(.system(.largeTitle, weight: .black).width(Theme.titleWidth))
                            .foregroundStyle(Theme.ink)
                            .misprint(0.7)
                        Spacer()
                        NavigationLink(value: ProfileRoute.settings) {
                            Image(systemName: "gearshape.fill")
                                .font(.title3.weight(.semibold))
                                .foregroundStyle(Theme.ink)
                                .frame(width: 44, height: 44)
                                .modernCard(cornerRadius: 22)
                        }
                        .buttonStyle(CardPressStyle())
                        .accessibilityLabel("Configuración")
                    }
                    .padding(.top, 20)

                    ProfileHeader(score: routeScore.score)

                    // Números del año.
                    NavigationLink(value: ProfileRoute.stats) {
                        HStack(spacing: 8) {
                            StatTile(value: ReadingStats.number(thisYear), label: "Leídos en \(String(ReadingStats.thisYear))",
                                     detail: goal > 0 ? "Meta: \(goal)" : nil)
                            StatTile(value: ReadingStats.number(stats.pages(year: ReadingStats.thisYear)), label: "Páginas")
                            StatTile(value: ReadingStats.hoursText(stats.seconds(year: ReadingStats.thisYear)), label: "Horas")
                            StatTile(value: "\(stats.currentStreak)", label: "Días seguidos")
                        }
                    }
                    .buttonStyle(CardPressStyle())
                    .padding(.top, 16)

                    // Accesos.
                    LazyVGrid(columns: [GridItem(.flexible(), spacing: 10), GridItem(.flexible(), spacing: 10)], spacing: 10) {
                        shortcut(.stats, "Estadísticas", "chart.bar.fill")
                        shortcut(.medals, "Medallas", "rosette")
                        shortcut(.reviews, "Mis comentarios", "text.bubble.fill", count: library.reviews.count)
                        NavigationLink(value: LibraryRoute.history) {
                            ShortcutLabel(title: "Historial", icon: "clock.arrow.circlepath")
                        }
                        .buttonStyle(CardPressStyle())
                        shortcut(.yearReview, "Tu año en cómics", "sparkles")
                    }
                    .padding(.top, 12)

                    FavoritesShowcase(editing: $editingFavorites)

                    ForEach(Self.lists, id: \.self) { status in
                        ProfileListRow(status: status)
                    }

                    Text((AccountProgress.shared.isOn ? "Tus listas, puntajes y estadísticas se guardan en tu cuenta." : "Tus listas, puntajes y estadísticas quedan guardados solo en este iPhone.") + " Datos y portadas: Comic Vine. Las portadas pertenecen a sus editoriales.")
                        .font(.footnote)
                        .foregroundStyle(Theme.ink2)
                        .padding(.top, 28)
                }
                .padding(.horizontal, 18)
                .padding(.bottom, 30)
                .modifier(AppearIn(index: 0))
            }
            .background { ModernScreenBackground() }
            .appDestinations()
            .navigationDestination(for: ProfileRoute.self) { ProfileDestination(route: $0).tabBarSpace() }
            .navigationTitle("Perfil")
            .toolbar(.hidden, for: .navigationBar)
            .onAppear { BrowsingContext.current = nil }
            .sheet(isPresented: $editingFavorites) { FavoritesEditor() }
            .task {
                await routeScore.refresh()
                // Los guardados desde Metron pasan a su ficha de Comic Vine cuando Comic Vine los carga.
                await RealLibrary.shared.moveMetronEntriesToComicVine()
                await RealLibrary.shared.fillMissingCovers()   // portadas que faltaban en tus listas
            }
        }
    }

    private func shortcut(_ route: ProfileRoute, _ title: String, _ icon: String, count: Int? = nil) -> some View {
        NavigationLink(value: route) {
            ShortcutLabel(title: title, icon: icon, count: count)
        }
        .buttonStyle(CardPressStyle())
    }
}

private struct ShortcutLabel: View {
    let title: String
    let icon: String
    var count: Int? = nil

    var body: some View {
        HStack(spacing: 10) {
            Image(systemName: icon)
                .font(.body.weight(.semibold))
                .foregroundStyle(Theme.magenta)
                .frame(width: 24)
                .accessibilityHidden(true)
            Text(title)
                .font(.subheadline.weight(.semibold))
                .foregroundStyle(Theme.ink)
                .lineLimit(2)
                .multilineTextAlignment(.leading)
            Spacer(minLength: 0)
            if let count, count > 0 {
                Text("\(count)").font(.caption.weight(.bold)).foregroundStyle(Theme.ink2)
            }
        }
        .frame(maxWidth: .infinity, minHeight: 30, alignment: .leading)
        .padding(12)
        .modernCard(cornerRadius: 12)
        .contentShape(Rectangle())
    }
}

/// Arriba del Perfil: tu perfil de la comunidad (si entraste) y tu nivel de Rutas.
private struct ProfileHeader: View {
    let score: GuideProgress.Score?
    private var community: Community { Community.shared }

    /// La medalla que elegiste mostrar (si la seguís teniendo).
    private var featuredMedal: Medal? {
        guard FeaturedMedal.shared.id != nil else { return nil }
        return FeaturedMedal.shared.medal(in: Medals.all(ReadingStats.current(), route: score))
    }

    var body: some View {
        let featured = featuredMedal
        VStack(alignment: .leading, spacing: 10) {
            if community.isLoggedIn, let me = community.me {
                NavigationLink(value: CommunityRoute.editProfile) {
                    HStack(spacing: 12) {
                        AvatarView(profile: me, size: 60)
                        VStack(alignment: .leading, spacing: 3) {
                            Text(me.name).font(.title3.weight(.heavy)).foregroundStyle(Theme.ink)
                            Text("@\(me.username) · \(community.friends.count) \(community.friends.count == 1 ? "amigo" : "amigos")")
                                .font(.caption).foregroundStyle(Theme.ink2)
                            if let bio = me.bio, !bio.isEmpty {
                                Text(bio).font(.caption).foregroundStyle(Theme.ink).lineLimit(2)
                            }
                        }
                        Spacer(minLength: 0)
                        if let featured {
                            MedalBadge(medal: featured, size: 50)
                                .accessibilityLabel("Medalla en tu perfil: \(featured.title)")
                        }
                        Text("Editar")
                            .font(.caption.weight(.bold))
                            .foregroundStyle(Theme.magenta)
                    }
                }
                .buttonStyle(.plain)
            } else {
                HStack(spacing: 12) {
                    Image(systemName: "person.fill")
                        .font(.title2)
                        .foregroundStyle(Theme.ink2)
                        .frame(width: 60, height: 60)
                        .background(Circle().fill(Theme.chip))
                        .accessibilityHidden(true)
                    VStack(alignment: .leading, spacing: 3) {
                        Text("Tu perfil").font(.title3.weight(.heavy)).foregroundStyle(Theme.ink)
                        Text("Entrá a la pestaña Comunidad para tener nombre, foto y amigos.")
                            .font(.caption).foregroundStyle(Theme.ink2)
                    }
                    Spacer(minLength: 0)
                    if let featured {
                        MedalBadge(medal: featured, size: 50)
                            .accessibilityLabel("Medalla en tu perfil: \(featured.title)")
                    }
                }
            }

            if let score {
                let level = GuideProgress.level(for: score.points)
                NavigationLink(value: ProfileRoute.medals) {
                    HStack(spacing: 6) {
                        Image(systemName: "map.fill").accessibilityHidden(true)
                        Text("Nivel \(level.index + 1) · \(level.name) · \(ReadingStats.number(score.points)) pts")
                            .lineLimit(1)
                            .minimumScaleFactor(0.8)
                    }
                    .font(.caption.weight(.bold))
                    .foregroundStyle(Theme.onAccent)
                    .padding(.horizontal, 12)
                    .padding(.vertical, 7)
                    .background(Capsule().fill(Theme.magenta))
                }
                .buttonStyle(CardPressStyle())
                .accessibilityHint("Abre tus medallas")
            }
        }
        .padding(14)
        .frame(maxWidth: .infinity, alignment: .leading)
        .modernCard(cornerRadius: 16)
        .padding(.top, 12)
        .task {
            guard community.isLoggedIn else { return }
            await community.loadMe()
            await community.loadFriends()
        }
    }
}

/// Una de tus listas en una fila de tapas, con "Ver todo".
private struct ProfileListRow: View {
    let status: RealLibrary.Status

    var body: some View {
        let list = RealLibrary.shared.entries.values.filter { $0.status == status }.sorted { $0.updated > $1.updated }
        VStack(alignment: .leading, spacing: 0) {
            HStack(alignment: .firstTextBaseline) {
                Text("\(status.listTitle) · \(list.count)")
                    .font(.headline)
                    .foregroundStyle(Theme.ink)
                Spacer(minLength: 8)
                if !list.isEmpty {
                    NavigationLink(value: ProfileRoute.list(status)) {
                        Text("Ver todo")
                            .font(.subheadline.weight(.semibold))
                            .foregroundStyle(Theme.magenta)
                            .padding(.vertical, 6)
                            .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                }
            }
            .padding(.bottom, 4)

            if list.isEmpty {
                Text(emptyText)
                    .font(.subheadline)
                    .foregroundStyle(Theme.ink2)
            } else {
                ScrollView(.horizontal, showsIndicators: false) {
                    LazyHStack(alignment: .top, spacing: 12) {
                        ForEach(list.prefix(20), id: \.key) { entry in
                            EntryLink(entry: entry) {
                                VStack(alignment: .leading, spacing: 5) {
                                    RemoteCover(url: entry.coverURL.flatMap { URL(string: $0) })
                                        .frame(width: Theme.coverWidth)
                                    Text(entry.title)
                                        .font(.caption.weight(.semibold))
                                        .foregroundStyle(Theme.ink)
                                        .lineLimit(2, reservesSpace: true)
                                        .multilineTextAlignment(.leading)
                                    if let rating = entry.rating {
                                        Text(String(repeating: "★", count: rating))
                                            .font(.caption2)
                                            .foregroundStyle(Theme.star)
                                    } else if entry.isSeries || entry.isArc {
                                        Text(entry.isArc ? "Arco" : "Serie")
                                            .font(.caption2.weight(.bold))
                                            .foregroundStyle(Theme.magenta)
                                    }
                                }
                                .frame(width: Theme.coverWidth, alignment: .leading)
                            }
                            .buttonStyle(CardPressStyle())
                        }
                    }
                    .padding(.horizontal, 18)
                    .padding(.vertical, 14)
                }
                .padding(.horizontal, -18)
                .padding(.vertical, -14)
            }
        }
        .padding(.top, 24)
    }

    private var emptyText: String {
        switch status {
        case .reading:
            return "No tenés cómics en Leyendo. Abrí la ficha de un cómic o de una serie y tocá Leyendo."
        case .wantToRead:
            return "Tu lista de pendientes está vacía. En la ficha de un cómic, tocá Quiero leer."
        case .read:
            return "Cuando marques un cómic como Leído (o le pongas estrellas), va a aparecer acá."
        }
    }
}
