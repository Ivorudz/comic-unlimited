import SwiftUI
import Observation

// Al volver de leer a una ruta: la pantalla baja desde donde empezaste hasta donde terminaste (los números se
// van marcando al pasar) y después aparece una tarjeta con confeti, los puntos que sumaste y las medallas nuevas.
// Con "Reducir movimiento" del iPhone se muestra solo la tarjeta.

/// Lo que leíste desde la última vez que lo festejamos (mientras la app está abierta).
@MainActor
@Observable
final class RouteTrip {
    static let shared = RouteTrip()

    /// Cuántos lectores hay abiertos ahora (el de tus archivos o el de Marvel Comics).
    private(set) var openReaders = 0
    /// Lo que ya estaba leído cuando abriste el primer cómic.
    private var before: Set<Int>?
    /// Lo que ya se mostró en cada ruta.
    private var shown: [String: Set<Int>] = [:]

    private init() {}

    /// Empezaste a leer algo (LocalLibrary.open y MarvelReading.opened).
    func started() {
        if before == nil { before = GuideProgress.shared.readSet() }
    }

    func readerOpened() { openReaders += 1 }
    func readerClosed() { openReaders = max(0, openReaders - 1) }

    /// Ya los tenías leídos cuando empezaste: releerlos no suma puntos.
    func hadRead(_ comic: LocalComic) -> Bool {
        hadRead([comic.cvIssueID].compactMap { $0 } + (comic.contents ?? []).map(\.cvID))
    }

    func hadRead(_ ids: [Int]) -> Bool {
        guard let before, !ids.isEmpty else { return false }
        return before.isSuperset(of: ids)
    }

    /// Los números de esta ruta que terminaste y todavía no se festejaron.
    func news(_ route: RouteData, read: Set<Int>) -> Set<Int> {
        guard let before else { return [] }
        let fresh = read.subtracting(before).subtracting(shown[route.id] ?? [])
        guard !fresh.isEmpty else { return [] }
        let positions = GuideRoutesStore.positions(route)
        return fresh.filter { positions[$0] != nil }
    }

    func celebrated(_ ids: Set<Int>, in routeID: String) {
        shown[routeID, default: []].formUnion(ids)
    }
}

/// Lo que ganaste en una ruta en esta lectura.
struct RouteGain: Identifiable {
    let id = UUID()
    let issues: Int
    let points: Int
    /// Medallas de historias que ganaste o que subieron de nivel.
    let medals: [Medal]
    /// Eras que completaste.
    let eras: Int

    @MainActor
    init(route: RouteData, read: Set<Int>, news: Set<Int>) {
        let before = read.subtracting(news)
        let old = GuideProgress.shared.score(route, before), new = GuideProgress.shared.score(route, read)
        issues = news.count
        points = max(0, new.points - old.points)
        eras = max(0, new.medals - old.medals)
        medals = RouteStories.medalStops(route.id).compactMap { stop in
            let level = StoryProgress(stop.story, read).level
            return level > StoryProgress(stop.story, before).level ? Medal(story: stop.story, level: level) : nil
        }
    }
}

/// La tarjeta del final, con confeti atrás.
struct RouteGainOverlay: View {
    let gain: RouteGain
    let color: Color
    let onClose: () -> Void
    @State private var counted = 0
    @State private var appeared = false
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        ZStack {
            Color.black.opacity(appeared ? 0.45 : 0).ignoresSafeArea()
                .onTapGesture(perform: onClose)
                .accessibilityHidden(true)
            card
                .scaleEffect(appeared || reduceMotion ? 1 : 0.7)
                .opacity(appeared ? 1 : 0)
                .padding(.horizontal, 32)
            if !reduceMotion {
                ConfettiView(color: color).ignoresSafeArea().allowsHitTesting(false)
            }
        }
        .accessibilityAddTraits(.isModal)
        .sensoryFeedback(.success, trigger: appeared)
        .task {
            withAnimation(reduceMotion ? .easeOut(duration: 0.2) : .spring(response: 0.45, dampingFraction: 0.65)) { appeared = true }
            guard !reduceMotion else { counted = gain.points; return }
            // Los puntos van subiendo.
            for step in 1...12 {
                try? await Task.sleep(for: .milliseconds(60))
                withAnimation(.linear(duration: 0.06)) { counted = gain.points * step / 12 }
            }
        }
    }

    private var card: some View {
        VStack(spacing: 14) {
            if gain.medals.isEmpty {
                Image(systemName: "star.circle.fill")
                    .font(.system(size: 64))
                    .foregroundStyle(Theme.yellow)
                    .accessibilityHidden(true)
            } else {
                HStack(alignment: .top, spacing: 12) {
                    ForEach(gain.medals.prefix(3)) { medal in
                        VStack(spacing: 4) {
                            MedalBadge(medal: medal, size: gain.medals.count == 1 ? 120 : 82)
                            Text(medal.title)
                                .font(.caption.weight(.heavy)).foregroundStyle(Theme.ink)
                                .multilineTextAlignment(.center)
                            Text(StoryProgress.names[max(0, (medal.level ?? 1) - 1)])
                                .font(.caption2.weight(.bold)).foregroundStyle(Theme.ink2)
                        }
                    }
                }
            }
            Text("+\(counted) puntos")
                .font(.system(.largeTitle, weight: .black).width(Theme.titleWidth))
                .monospacedDigit()
                .foregroundStyle(Theme.ink)
                .contentTransition(.numericText())
                .accessibilityLabel("Sumaste \(gain.points) puntos")
            Text(summary)
                .font(.subheadline.weight(.semibold))
                .foregroundStyle(Theme.ink2)
                .multilineTextAlignment(.center)
            Button(action: onClose) {
                Text("Seguir")
                    .font(.body.weight(.heavy))
                    .foregroundStyle(Theme.onAccent)
                    .frame(maxWidth: .infinity)
                    .padding(13)
                    .background(Theme.magenta, in: RoundedRectangle(cornerRadius: 14))
            }
            .buttonStyle(.plain)
        }
        .padding(22)
        .frame(maxWidth: 360)
        .background(Theme.paper, in: RoundedRectangle(cornerRadius: 26, style: .continuous))
        .overlay(RoundedRectangle(cornerRadius: 26, style: .continuous).strokeBorder(color, lineWidth: 2))
        .shadow(color: color.opacity(0.5), radius: 24, y: 8)
    }

    private var summary: String {
        var parts = [gain.issues == 1 ? "Leíste 1 número" : "Leíste \(gain.issues) números"]
        if gain.medals.count == 1 { parts.append("ganaste una medalla") }
        if gain.medals.count > 1 { parts.append("ganaste \(gain.medals.count) medallas") }
        if gain.eras > 0 { parts.append(gain.eras == 1 ? "completaste una era" : "completaste \(gain.eras) eras") }
        guard parts.count > 1, let last = parts.last else { return parts[0] + "." }
        return parts.dropLast().joined(separator: ", ") + " y " + last + "."
    }
}

/// Papelitos que caen durante unos segundos.
struct ConfettiView: View {
    let color: Color
    @State private var start = Date()
    @State private var over = false
    private static let duration = 4.0
    private static let count = 110

    var body: some View {
        if !over {
            TimelineView(.animation) { timeline in
                let t = timeline.date.timeIntervalSince(start)
                Canvas { context, size in Self.draw(context, size, t, [color, Theme.yellow, Theme.magenta, Theme.cyan, .white]) }
            }
            .accessibilityHidden(true)
            .task {
                try? await Task.sleep(for: .seconds(Self.duration))
                over = true
            }
        }
    }

    /// Un número entre 0 y 1, siempre el mismo para cada papelito.
    private static func random(_ index: Int, _ salt: Int) -> Double {
        let x = sin(Double(index * 127 + salt * 311) * 0.739) * 43758.5453
        return x - floor(x)
    }

    private static func draw(_ context: GraphicsContext, _ size: CGSize, _ t: Double, _ colors: [Color]) {
        for i in 0..<count {
            let local = t - random(i, 1) * 0.9
            guard local > 0 else { continue }
            let speed: Double = 0.38 + random(i, 2) * 0.35
            let y: Double = -20 + local * speed * size.height
            guard y < size.height + 20 else { continue }
            let sway: Double = sin(local * (2 + random(i, 4) * 3) + Double(i)) * 22
            let x: Double = random(i, 3) * size.width + sway
            let w: Double = 6 + random(i, 5) * 6
            let turn: Double = local * (2 + random(i, 6) * 5)
            var piece = context
            piece.opacity = min(1, max(0, (duration - t) / 0.8))
            piece.translateBy(x: x, y: y)
            piece.rotate(by: .radians(turn))
            piece.scaleBy(x: 1, y: max(0.15, abs(cos(turn * 1.3))))
            let rect = CGRect(x: -w / 2, y: -w / 3, width: w, height: w * 0.66)
            piece.fill(i % 3 == 0 ? Path(ellipseIn: rect) : Path(rect), with: .color(colors[i % colors.count]))
        }
    }
}
