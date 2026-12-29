import SwiftUI

// Las historias de las rutas y qué papel cumple cada número, con los términos que usan los lectores
// (Prelude, Core, Tie-in, Red skies, Epilogue). Vienen en Guides/historias.json, que se arma con
// tools/rutas/ajustar_historias.py: los papeles y las frases (sin spoilers) los escribimos nosotros y de las
// listas de lectura solo salen los códigos y el orden. Se va completando por tramos: los números que
// todavía no están ahí siguen como antes (principal, evento o extra).

enum StoryRole: String, Decodable {
    case prelude, core, essential, complementary, redskies, epilogue

    var label: String {
        switch self {
        case .prelude: return "Prelude"
        case .core: return "Core"
        case .essential: return "Tie-in esencial"
        case .complementary: return "Tie-in complementario"
        case .redskies: return "Red skies"
        case .epilogue: return "Epilogue"
        }
    }

    /// Qué quiere decir, en una frase.
    var meaning: String {
        switch self {
        case .prelude: return "Lo que prepara la historia. Se lee antes."
        case .core: return "La historia principal. Sin esto no se entiende."
        case .essential: return "Un número de otra serie donde pasa algo que la historia principal necesita."
        case .complementary: return "Un número de otra serie que suma otro punto de vista. Sin él se entiende igual."
        case .redskies: return "Lleva el cartel de la historia, pero casi no se conecta. El nombre viene de un evento de los 80 en el que muchos cruces solo mostraban el cielo rojo."
        case .epilogue: return "El cierre y las consecuencias. Se lee después."
        }
    }

    var color: Color {
        switch self {
        case .prelude: return Color(hex: 0x2A63C4)
        case .core: return Color(hex: 0xC24E00)
        case .essential: return Color(hex: 0xC62828)
        case .complementary: return Color(hex: 0x0A7D4F)
        case .redskies: return Color(hex: 0x9B3B3B)
        case .epilogue: return Color(hex: 0x8E24AA)
        }
    }
}

enum StoryKind: String, Decodable {
    case arc, crossover, event, banner

    var label: String {
        switch self {
        case .arc: return "Arco"
        case .crossover: return "Crossover"
        case .event: return "Evento"
        case .banner: return "Etapa"
        }
    }

    var meaning: String {
        switch self {
        case .arc: return "Un arco es una historia de varios números dentro de una misma serie."
        case .crossover: return "Un crossover es una historia que salta de una serie a otra."
        case .event: return "Un evento es una historia grande, con miniserie propia, que afecta a otras series."
        case .banner: return "Una etapa es un cartel que muestra cómo quedó el mundo después de un evento."
        }
    }
}

struct RouteStory: Decodable, Identifiable {
    let id: String
    let title: String
    let kind: StoryKind
    let year: String
    let about: String
    /// Listas de lectura de este evento que se compararon.
    let lists: [String]
    let groups: [Group]

    struct Group: Decodable {
        let role: StoryRole
        let ids: [Int]
        let why: String
        let when: String
        /// En cuántas de esas listas figuran sus números (de menos a más).
        let found: [Int]?
        /// Cuando las listas no coinciden en el orden.
        let note: String?

        enum CodingKeys: String, CodingKey {
            case role = "r", ids, why = "w", when = "a", found = "f", note = "n"
        }
    }
}

/// El lugar de un número en su historia.
struct StoryPlace {
    let story: RouteStory
    let group: RouteStory.Group
    var role: StoryRole { group.role }
    /// Los números seguidos de una serie con el mismo papel van en la misma parada.
    var key: String { "\(story.id)|\(group.role.rawValue)" }

    /// "Figura en 2 de 2 listas de lectura del evento (CBRO y LoCG)."
    var listsText: String? {
        guard let found = group.found, let low = found.first, let high = found.last, !story.lists.isEmpty else { return nil }
        if high == 0 { return "No figura en las listas de esta historia. Lo sumamos nosotros porque ayuda a entenderla." }
        let count = low == high ? "\(high)" : "\(low) a \(high)"
        return "Figura en \(count) de \(story.lists.count) listas de lectura comparadas (\(story.lists.joined(separator: ", ")))."
    }
}

enum RouteStories {
    private struct Move: Decodable {
        let rev: Int
        /// Un paso por revisión publicada; cada uno, en tramos [posición vieja, posición nueva] que avanzan de a uno.
        let steps: [[[Int]]]
    }

    private struct Medal: Decodable {
        let cvID: Int
        let story: String
        init(from decoder: Decoder) throws {
            var c = try decoder.unkeyedContainer()
            cvID = try c.decode(Int.self)
            story = try c.decode(String.self)
        }
    }

    private struct File: Decodable {
        let stories: [RouteStory]
        /// En cada ruta, detrás de qué número va la medalla de cada historia.
        let medals: [String: [Medal]]
        let moves: [String: Move]
    }

    private static let file: File? = {
        guard let url = Bundle.main.url(forResource: "historias", withExtension: "json"),
              let data = try? Data(contentsOf: url) else { return nil }
        return try? JSONDecoder().decode(File.self, from: data)
    }()

    private static let places: [Int: StoryPlace] = {
        var map: [Int: StoryPlace] = [:]
        for story in file?.stories ?? [] {
            for group in story.groups {
                for id in group.ids { map[id] = StoryPlace(story: story, group: group) }
            }
        }
        return map
    }()

    /// Todas las historias, de la más vieja a la más nueva.
    static var all: [RouteStory] { file?.stories ?? [] }

    private static let byID: [String: RouteStory] = Dictionary(all.map { ($0.id, $0) }, uniquingKeysWith: { a, _ in a })
    static func story(_ id: String) -> RouteStory? { byID[id] }

    private static let stops: [String: [(cvID: Int, story: RouteStory)]] = (file?.medals ?? [:]).mapValues { list in
        list.compactMap { stop in byID[stop.story].map { (cvID: stop.cvID, story: $0) } }
    }

    /// Las medallas de una ruta, en orden: la historia y el número donde termina.
    static func medalStops(_ routeID: String) -> [(cvID: Int, story: RouteStory)] { stops[routeID] ?? [] }

    /// Las historias que tienen medalla en alguna ruta.
    static let withMedal: [RouteStory] = {
        let ids = Set(stops.values.flatMap { list in list.map { $0.story.id } })
        return all.filter { ids.contains($0.id) }
    }()

    static func place(_ cvID: Int) -> StoryPlace? { places[cvID] }

    /// Las rutas a las que les cambiaron las posiciones y en qué revisión van.
    static var revisions: [String: Int] { (file?.moves ?? [:]).mapValues(\.rev) }

    /// Dónde quedó una posición guardada con una revisión anterior de la ruta.
    static func newPosition(_ old: Int, in routeID: String, from revision: Int) -> Int {
        (file?.moves[routeID]?.steps ?? []).dropFirst(revision).reduce(old) { position, runs in
            guard let run = runs.last(where: { ($0.first ?? 0) <= position }), run.count == 2 else { return position }
            return run[1] + position - run[0]
        }
    }
}

// MARK: - Piezas

/// El papel de un número, en una etiqueta de color.
struct StoryRoleBadge: View {
    let role: StoryRole

    var body: some View {
        Text(role.label)
            .font(.caption2.weight(.heavy))
            .foregroundStyle(.white)
            .lineLimit(1)
            .minimumScaleFactor(0.7)
            .padding(.horizontal, 6)
            .padding(.vertical, 2)
            .background(role.color, in: Capsule())
    }
}

/// "En la historia": en el detalle de una parada, qué papel cumple, por qué leerla y cuándo.
struct StoryPlaceSection: View {
    let place: StoryPlace
    let onExplain: () -> Void

    var body: some View {
        Section("En la historia") {
            VStack(alignment: .leading, spacing: 6) {
                StoryRoleBadge(role: place.role)
                Text("\(place.story.title) (\(place.story.year))")
                    .font(.headline)
                    .foregroundStyle(Theme.ink)
                Text(place.group.why)
                    .font(.subheadline)
                    .foregroundStyle(Theme.ink)
                Text(place.story.about)
                    .font(.footnote)
                    .foregroundStyle(Theme.ink2)
            }
            .padding(.vertical, 4)
            VStack(alignment: .leading, spacing: 2) {
                Text("Cuándo leerlo").font(.caption).foregroundStyle(Theme.ink2)
                Text(place.group.when).font(.subheadline.weight(.semibold)).foregroundStyle(Theme.ink)
            }
            if place.listsText != nil || place.group.note != nil {
                VStack(alignment: .leading, spacing: 6) {
                    if let text = place.listsText {
                        Label(text, systemImage: "checklist")
                    }
                    if let note = place.group.note {
                        Label(note, systemImage: "arrow.left.arrow.right")
                    }
                }
                .font(.footnote)
                .foregroundStyle(Theme.ink2)
            }
            Text("\(place.role.meaning) \(place.story.kind.meaning)")
                .font(.footnote)
                .foregroundStyle(Theme.ink2)
            Button("Ver qué quiere decir cada término", action: onExplain)
                .font(.subheadline)
                .tint(Theme.magenta)
        }
    }
}
