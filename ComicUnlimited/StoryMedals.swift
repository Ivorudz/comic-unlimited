import SwiftUI

// La medalla de cada historia de las rutas, con tres niveles según cuánto leíste (igual que los caminos):
// La historia (Core, tie-in esencial y Epilogue), Completa (suma Prelude y tie-in complementario) y Todo
// (suma los Red skies). Se ven en el camino de la ruta, donde termina cada historia, y en Perfil → Medallas.

/// Cuánto leíste de una historia.
struct StoryProgress {
    static let names = ["La historia", "Completa", "Todo"]

    /// Los códigos que pide cada nivel (cada uno incluye al anterior).
    let needs: [[Int]]
    let read: [Int]
    /// 0 = todavía sin medalla, 1 = La historia, 2 = Completa, 3 = Todo.
    let level: Int
    let total: Int

    init(_ story: RouteStory, _ done: Set<Int>) {
        // Los Prelude que ninguna lista comparada pone en la historia se sugieren en la ruta, pero la medalla no los pide.
        let counted = story.groups.filter { !($0.role == .prelude && $0.found?.max() == 0) }
        func ids(_ roles: Set<StoryRole>) -> [Int] { counted.filter { roles.contains($0.role) }.flatMap(\.ids) }
        let main: Set<StoryRole> = [.core, .essential, .epilogue]
        let needs = [ids(main), ids(main.union([.prelude, .complementary])), ids(Set(StoryRole.all))]
        let read = needs.map { list in list.filter { done.contains($0) }.count }
        self.needs = needs
        self.read = read
        var level = 0
        if !needs[0].isEmpty {
            while level < 3 && read[level] == needs[level].count { level += 1 }
        }
        self.level = level
        total = needs[2].count
    }

    /// Los puntos que faltan ganar con la medalla de esta historia.
    var pointsLeft: Int { GuideProgress.pointsPerStory[3] - GuideProgress.pointsPerStory[level] }

    /// "Te faltan 3 para La historia" (nil si ya está todo).
    var nextText: String? {
        guard level < 3 else { return nil }
        let left = needs[level].count - read[level]
        return "\(left == 1 ? "Te falta 1" : "Te faltan \(left)") para \(Self.names[level])"
    }
}

extension StoryRole {
    static let all: [StoryRole] = [.prelude, .core, .essential, .complementary, .redskies, .epilogue]
}

extension StoryKind {
    var icon: String {
        switch self {
        case .arc: return "book.fill"
        case .crossover: return "arrow.triangle.branch"
        case .event: return "bolt.fill"
        case .banner: return "flag.fill"
        }
    }
}

extension Medal {
    static let storyPrefix = "historia-"

    /// La medalla de una historia en ese nivel (0 = sin ganar: gris).
    init(story: RouteStory, level: Int, progress: String? = nil) {
        self.init(id: Self.storyPrefix + story.id, icon: story.kind.icon, title: story.title,
                  detail: level == 0 ? "\(story.kind.label) de \(story.year)." : ["Leíste la historia", "La leíste completa", "Leíste todo"][level - 1] + " (nivel \(level) de 3).",
                  earned: level > 0, progress: progress, level: level)
    }

    /// Cómo se comparte con tus amigos: la de una historia lleva su nivel al final ("historia-civilwar-2").
    var sharedID: String { level.map { "\(id)-\($0)" } ?? id }

    /// La medalla de una historia a partir de lo que compartió un amigo.
    init?(sharedID: String) {
        guard sharedID.hasPrefix(Self.storyPrefix), let level = sharedID.last?.wholeNumberValue, (1...3).contains(level),
              let story = RouteStories.story(String(sharedID.dropFirst(Self.storyPrefix.count).dropLast(2))) else { return nil }
        self.init(story: story, level: level)
    }

    /// Colores de las medallas de historias (cada una tiene siempre los mismos).
    static let storyColors: [(UInt32, UInt32)] = [
        (0x93C5FD, 0x2563EB), (0xFCA5A5, 0xDC2626), (0xFDE68A, 0xF59E0B), (0x86EFAC, 0x16A34A),
        (0xD8B4FE, 0x9333EA), (0xF9A8D4, 0xDB2777), (0x5EEAD4, 0x0D9488), (0xFDBA74, 0xEA580C),
    ]

    var storyColor: (UInt32, UInt32) {
        Self.storyColors[id.unicodeScalars.reduce(0) { $0 + Int($1.value) } % Self.storyColors.count]
    }
}

// MARK: - En el camino de la ruta

/// La medalla donde termina una historia. Tocarla muestra los tres niveles.
struct StoryMedalStop: View {
    let story: RouteStory
    let read: Set<Int>
    let color: Color
    /// En el camino en zigzag va al medio, sobre la línea; en Bloques, como una fila.
    let way: Bool
    let onOpen: () -> Void

    var body: some View {
        let progress = StoryProgress(story, read)
        let medal = Medal(story: story, level: progress.level)
        Button(action: onOpen) {
            HStack(spacing: 12) {
                MedalBadge(medal: medal, size: 58)
                VStack(alignment: .leading, spacing: 3) {
                    Text(story.title)
                        .font(.subheadline.weight(.heavy))
                        .foregroundStyle(Theme.ink)
                        .lineLimit(2)
                        .multilineTextAlignment(.leading)
                    Text(progress.level > 0 ? "Medalla: \(StoryProgress.names[progress.level - 1])" : (progress.nextText ?? ""))
                        .font(.caption.weight(.semibold))
                        .foregroundStyle(Theme.ink2)
                        .multilineTextAlignment(.leading)
                }
                Spacer(minLength: 4)
                if progress.level < 3 {
                    PointsChip(points: GuideProgress.pointsPerStory[progress.level + 1] - GuideProgress.pointsPerStory[progress.level])
                } else {
                    Image(systemName: "checkmark.seal.fill").font(.title3).foregroundStyle(color)
                }
            }
            .padding(.horizontal, 12)
            .padding(.vertical, 8)
            .background(Theme.card, in: RoundedRectangle(cornerRadius: 18, style: .continuous))
            .overlay(RoundedRectangle(cornerRadius: 18, style: .continuous)
                .strokeBorder(progress.level > 0 ? medal.colors[1] : Theme.line, lineWidth: progress.level > 0 ? 2 : 1))
            .contentShape(Rectangle())
        }
        .buttonStyle(CardPressStyle())
        .padding(.vertical, way ? 14 : 6)
        .background {
            if way {
                MiddleDashes().stroke(Theme.line, style: StrokeStyle(lineWidth: 4, lineCap: .round, dash: [2, 9]))
            }
        }
        .accessibilityElement(children: .combine)
        .accessibilityHint("Muestra los tres niveles de la medalla")
    }
}

private struct MiddleDashes: Shape {
    func path(in rect: CGRect) -> Path {
        var path = Path()
        path.move(to: CGPoint(x: rect.midX, y: rect.minY))
        path.addLine(to: CGPoint(x: rect.midX, y: rect.maxY))
        return path
    }
}

/// "+30": los puntos que sumarías.
struct PointsChip: View {
    let points: Int

    var body: some View {
        HStack(spacing: 2) {
            Text("+\(points)").monospacedDigit()
            Image(systemName: "star.fill").imageScale(.small)
        }
        .font(.caption2.weight(.heavy))
        .foregroundStyle(Theme.ink)
        .lineLimit(1)
        .fixedSize()
        .padding(.horizontal, 7)
        .padding(.vertical, 3)
        .background(Theme.yellow.opacity(0.28), in: Capsule())
        .overlay(Capsule().strokeBorder(Theme.yellow.opacity(0.8), lineWidth: 1))
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("Suma \(points) puntos")
    }
}

// MARK: - Los tres niveles

struct StoryMedalSheet: View {
    let story: RouteStory
    /// Para decir qué números faltan.
    let route: RouteData?
    @Environment(\.dismiss) private var dismiss
    private var featured: FeaturedMedal { FeaturedMedal.shared }

    var body: some View {
        let read = GuideProgress.shared.readSet()
        let progress = StoryProgress(story, read)
        let medal = Medal(story: story, level: progress.level)
        NavigationStack {
            List {
                Section {
                    VStack(spacing: 8) {
                        MedalBadge(medal: medal, size: 120)
                        Text(story.title)
                            .font(.title2.weight(.black))
                            .foregroundStyle(Theme.ink)
                            .multilineTextAlignment(.center)
                        Text("\(story.kind.label) · \(story.year)").font(.subheadline).foregroundStyle(Theme.ink2)
                        Text(story.about).font(.footnote).foregroundStyle(Theme.ink2).multilineTextAlignment(.center)
                    }
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 6)
                }
                Section("Niveles") {
                    ForEach(0..<3, id: \.self) { index in level(index, progress) }
                }
                if let missing = missing(progress, read) {
                    Section("Te falta para \(StoryProgress.names[progress.level])") {
                        Text(missing).font(.subheadline).foregroundStyle(Theme.ink)
                    }
                }
                if medal.earned {
                    Section {
                        if featured.id == medal.id {
                            Button("Sacar de mi perfil", role: .destructive) { featured.set(nil) }
                        } else {
                            Button("Mostrar en mi perfil") { featured.set(medal.id) }
                        }
                    }
                }
            }
            .tint(Theme.magenta)
            .navigationTitle("Medalla")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .confirmationAction) { Button("Listo") { dismiss() } } }
        }
        .presentationDetents([.large])
    }

    private func level(_ index: Int, _ progress: StoryProgress) -> some View {
        let done = progress.level > index
        let what = ["Core, tie-ins esenciales y Epilogue.", "Suma Prelude y tie-ins complementarios.", "Suma los Red skies."][index]
        let same = index > 0 && progress.needs[index].count == progress.needs[index - 1].count
        return HStack(spacing: 12) {
            MedalBadge(medal: Medal(story: story, level: done ? index + 1 : 0), size: 46)
            VStack(alignment: .leading, spacing: 2) {
                Text(StoryProgress.names[index]).font(.subheadline.weight(.bold)).foregroundStyle(Theme.ink)
                Text(same ? "Esta historia no tiene más para sumar: viene con el nivel anterior." : what)
                    .font(.caption).foregroundStyle(Theme.ink2)
                Text("\(progress.read[index]) de \(progress.needs[index].count)")
                    .font(.caption.weight(.semibold).monospacedDigit()).foregroundStyle(Theme.ink2)
            }
            Spacer(minLength: 4)
            if done {
                Image(systemName: "checkmark.circle.fill").font(.title3).foregroundStyle(Theme.magenta)
                    .accessibilityLabel("Ganado")
            } else {
                PointsChip(points: GuideProgress.pointsPerStory[index + 1] - GuideProgress.pointsPerStory[index])
            }
        }
    }

    /// Los números que faltan para el nivel que sigue, por serie ("Thor #80–82").
    private func missing(_ progress: StoryProgress, _ read: Set<Int>) -> String? {
        guard progress.level < 3 else { return nil }
        let left = progress.needs[progress.level].filter { !read.contains($0) }
        let sources = ([route] + RouteInfo.all.map { GuideRoutesStore.route($0.id) }).compactMap { $0 }
        var order: [String] = []
        var numbers: [String: [String]] = [:]
        for id in left {
            guard let (data, index) = sources.lazy.compactMap({ data in GuideRoutesStore.positions(data)[id].map { (data, $0) } }).first else { continue }
            let item = data.items[index]
            let name = data.series[item.series].label
            if numbers[name] == nil { order.append(name) }
            numbers[name, default: []].append(item.number)
        }
        guard !order.isEmpty else { return nil }
        return order.map { "\($0) #\(Self.ranges(numbers[$0] ?? []))" }.joined(separator: "\n")
    }

    /// 80, 81, 82, 85 → "80–82, 85".
    static func ranges(_ numbers: [String]) -> String {
        var parts: [(from: String, to: String)] = []
        for n in numbers {
            if let last = parts.last, let a = Int(last.to), let b = Int(n), b == a + 1 {
                parts[parts.count - 1].to = n
            } else {
                parts.append((n, n))
            }
        }
        return parts.map { $0.from == $0.to ? $0.from : "\($0.from)–\($0.to)" }.joined(separator: ", ")
    }
}
