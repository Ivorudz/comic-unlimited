import SwiftUI

// "Cómo se lee una historia": la explicación con dibujos de Prelude, Core, tie-ins, Red skies y Epilogue.
// Aparece sola la primera vez que se ven esos términos en una ruta y después se abre desde cada parada.
// El dibujo se hace con código: la línea es la historia y cada rectángulo es un número.

enum StoryTerms {
    /// Ya se mostró la explicación (UserDefaults).
    static let seenKey = "routes.termsSeen"
}

struct StoryTermsSheet: View {
    @State private var page = 0
    @State private var path = RoutePath.essential
    @Environment(\.dismiss) private var dismiss
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        VStack(spacing: 0) {
            ScrollView {
                VStack(alignment: .leading, spacing: 16) {
                    Text(title)
                        .font(.title2.weight(.black))
                        .foregroundStyle(Theme.ink)
                        .accessibilityAddTraits(.isHeader)
                    Text(intro)
                        .font(.subheadline)
                        .foregroundStyle(Theme.ink2)
                    StoryDiagram(visible: visible)
                        .animation(reduceMotion ? nil : .easeInOut(duration: 0.3), value: path)
                        .padding(12)
                        .background(Theme.card, in: RoundedRectangle(cornerRadius: 16))
                    if page == 2 {
                        Picker("Camino", selection: $path) {
                            ForEach(RoutePath.ready) { Text($0.label).tag($0) }
                        }
                        .pickerStyle(.segmented)
                    }
                    ForEach(page == 2 ? visible : roles, id: \.self) { role in
                        VStack(alignment: .leading, spacing: 4) {
                            StoryRoleBadge(role: role)
                            if page < 2 {
                                Text(role.meaning).font(.subheadline).foregroundStyle(Theme.ink)
                            }
                        }
                    }
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(20)
            }
            VStack(spacing: 12) {
                HStack(spacing: 6) {
                    ForEach(0..<3, id: \.self) { index in
                        Circle().fill(index == page ? Theme.magenta : Theme.line).frame(width: 7, height: 7)
                    }
                }
                .accessibilityElement()
                .accessibilityLabel("Paso \(page + 1) de 3")
                Button {
                    if page < 2 { withAnimation(reduceMotion ? nil : .default) { page += 1 } } else { dismiss() }
                } label: {
                    Text(page < 2 ? "Siguiente" : "Entendido")
                        .font(.body.weight(.heavy))
                        .foregroundStyle(Theme.onAccent)
                        .frame(maxWidth: .infinity)
                        .padding(14)
                        .background(Theme.magenta, in: RoundedRectangle(cornerRadius: 14))
                }
                .buttonStyle(.plain)
            }
            .padding(.horizontal, 20)
            .padding(.vertical, 14)
        }
        .background(Theme.paper.ignoresSafeArea())
        .presentationDetents([.large])
        .presentationDragIndicator(.visible)
    }

    private var title: String {
        switch page {
        case 0: return "Una historia, de principio a fin"
        case 1: return "Los cruces con otras series"
        default: return "Cuánto querés leer"
        }
    }

    private var intro: String {
        switch page {
        case 0: return "La ruta sigue la historia, no la fecha en que salió cada cómic. Cada rectángulo del dibujo es un número y la línea es la historia."
        case 1: return "Un tie-in es un número de otra serie que se conecta con la historia. Algunos importan más que otros."
        default: return "Tocá cada camino para ver qué incluye. El tuyo se elige con la ruedita de la ruta, y ahí también podés armar uno Personalizado."
        }
    }

    private var roles: [StoryRole] {
        page == 0 ? [.prelude, .core, .epilogue] : [.essential, .complementary, .redskies]
    }

    private var visible: [StoryRole] {
        guard page == 2 else { return roles }
        switch path {
        case .essential: return [.core, .essential, .epilogue]
        case .withExtras: return [.prelude, .core, .essential, .complementary, .epilogue]
        case .everything, .custom: return [.prelude, .core, .essential, .complementary, .redskies, .epilogue]
        }
    }
}

/// El dibujo, en una hoja de 320 × 190: Prelude, Core y Epilogue sobre la línea; el tie-in esencial sale de la
/// línea y vuelve; el complementario acompaña al costado; el Red skies queda suelto, bajo un cielo rojo.
private struct StoryDiagram: View {
    /// Los papeles que se ven con color (los demás quedan apagados).
    let visible: [StoryRole]

    var body: some View {
        ZStack {
            ForEach(StoryDiagram.order, id: \.self) { role in
                Canvas { context, size in StoryDiagram.draw(role, context, size.width / 320) }
                    .opacity(visible.contains(role) ? 1 : 0.16)
            }
        }
        .aspectRatio(320.0 / 190.0, contentMode: .fit)
        .accessibilityElement()
        .accessibilityLabel("Dibujo: Prelude, Core y Epilogue van seguidos en una línea. El tie-in esencial sale de la línea y vuelve, el complementario va al costado y el Red skies queda suelto.")
    }

    private static let order: [StoryRole] = [.prelude, .epilogue, .essential, .complementary, .redskies, .core]

    private static func draw(_ role: StoryRole, _ context: GraphicsContext, _ k: CGFloat) {
        func p(_ x: CGFloat, _ y: CGFloat) -> CGPoint { CGPoint(x: x * k, y: y * k) }
        func line(_ width: CGFloat, dash: [CGFloat] = [], _ build: (inout Path) -> Void) {
            var path = Path()
            build(&path)
            context.stroke(path, with: .color(role.color),
                           style: StrokeStyle(lineWidth: width * k, lineCap: .round, dash: dash.map { $0 * k }))
        }
        // Un número: rectángulo con forma de tapa y dos rayitas.
        func issue(_ x: CGFloat, _ y: CGFloat, _ w: CGFloat) {
            let h = w * 1.5
            context.fill(Path(roundedRect: CGRect(x: (x - w / 2) * k, y: (y - h / 2) * k, width: w * k, height: h * k),
                              cornerRadius: 3 * k), with: .color(role.color))
            for (dy, part) in [(-0.22, 0.6), (-0.04, 0.4)] as [(CGFloat, CGFloat)] {
                context.fill(Path(CGRect(x: (x - w * part / 2) * k, y: (y + h * dy) * k, width: w * part * k, height: 2 * k)),
                             with: .color(.white.opacity(0.85)))
            }
        }
        func name(_ x: CGFloat, _ y: CGFloat, anchor: UnitPoint = .center) {
            context.draw(Text(role.label).font(.system(size: 10.5 * k, weight: .bold)).foregroundColor(Theme.ink),
                         at: p(x, y), anchor: anchor)
        }
        switch role {
        case .prelude:
            line(4) { $0.move(to: p(12, 105)); $0.addLine(to: p(92, 105)) }
            issue(34, 105, 20); issue(66, 105, 20)
            name(50, 133)
        case .core:
            line(7) { $0.move(to: p(96, 105)); $0.addLine(to: p(232, 105)) }
            for x in [112, 147, 182, 217] as [CGFloat] { issue(x, 105, 27) }
            name(164, 137)
        case .epilogue:
            line(4) { $0.move(to: p(236, 105)); $0.addLine(to: p(306, 105)) }
            issue(272, 105, 20)
            name(272, 133)
        case .essential:
            line(4) {
                $0.move(to: p(130, 105))
                $0.addQuadCurve(to: p(164, 34), control: p(130, 34))
                $0.addQuadCurve(to: p(199, 105), control: p(199, 34))
            }
            issue(164, 34, 20)
            name(148, 19, anchor: .trailing)
        case .complementary:
            line(3, dash: [2, 7]) {
                $0.move(to: p(130, 128))
                $0.addQuadCurve(to: p(164, 166), control: p(130, 166))
                $0.addLine(to: p(214, 166))
            }
            issue(164, 166, 20); issue(196, 166, 20)
            name(128, 170, anchor: .trailing)
        case .redskies:
            // El cielo rojo, sin línea que lo una a la historia.
            for (r, alpha) in [(30, 0.18), (22, 0.3), (14, 0.45)] as [(CGFloat, CGFloat)] {
                var sky = Path()
                sky.addArc(center: p(278, 40), radius: r * k, startAngle: .degrees(180), endAngle: .degrees(360), clockwise: false)
                sky.closeSubpath()
                context.fill(sky, with: .color(role.color.opacity(alpha)))
            }
            issue(278, 44, 20)
            name(278, 70)
        }
    }
}
