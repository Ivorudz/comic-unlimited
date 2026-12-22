import SwiftUI
import Combine
import UIKit

// Piezas del "Estilo moderno" (Personalizar → Estilo moderno): Rutas, Inicio y Biblioteca con
// fondo de colores que se mueve, vidrio, sombras suaves, entradas animadas y botones que se inclinan.
// Con el estilo apagado, todo se ve como antes. Con "Reducir movimiento" del iPhone, nada se mueve.

extension AppearanceSettings {
    /// Estilo moderno prendido (se guarda con la misma clave que "Rutas modernas").
    var modern: Bool { modernRoutes }

    /// Barra de pestañas flotante: se decide al abrir la app (si se cambia el estilo, se nota al volver a abrirla).
    static let floatingTabBar: Bool = AppearanceSettings.shared.modern
}

/// Botón de tarjeta: con el estilo moderno se achica, se inclina un poco y vibra al apretarlo;
/// con el estilo anterior queda quieto, como antes.
struct CardPressStyle: ButtonStyle {
    func makeBody(configuration: Configuration) -> some View {
        let modern = AppearanceSettings.shared.modern
        let pressed = configuration.isPressed && modern
        return configuration.label
            .scaleEffect(pressed ? 0.95 : 1)
            .rotation3DEffect(.degrees(pressed ? 5 : 0), axis: (x: 1, y: 0, z: 0))
            .animation(.spring(response: 0.3, dampingFraction: 0.6), value: configuration.isPressed)
            .sensoryFeedback(.impact(weight: .light), trigger: configuration.isPressed) { _, now in now && modern }
    }
}

/// Fondo de la pantalla: con el estilo moderno, manchas del color principal que se mueven despacio.
struct ModernScreenBackground: View {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        ZStack {
            Theme.paper
            if AppearanceSettings.shared.modern {
                RoutesBackdrop(colors: [Theme.magenta, Theme.cyan, Theme.magenta], still: reduceMotion)
                    .opacity(0.55)
            }
        }
        .ignoresSafeArea()
    }
}

/// Entrada animada: la parte aparece subiendo y aclarándose, un poco después que la anterior.
struct AppearIn: ViewModifier {
    let index: Int
    @State private var shown = false
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    func body(content: Content) -> some View {
        let animate = AppearanceSettings.shared.modern && !reduceMotion
        let visible = !animate || shown
        return content
            .opacity(visible ? 1 : 0)
            .offset(y: visible ? 0 : 24)
            .onAppear {
                guard animate, !shown else { return }
                withAnimation(.spring(response: 0.5, dampingFraction: 0.82).delay(Double(min(index, 6)) * 0.07)) {
                    shown = true
                }
            }
    }
}

extension View {
    /// Tarjeta: vidrio con borde de luz (estilo moderno) o la tarjeta de siempre.
    @ViewBuilder
    func modernCard(cornerRadius: CGFloat = 14) -> some View {
        if AppearanceSettings.shared.modern {
            self
                .background(.ultraThinMaterial, in: RoundedRectangle(cornerRadius: cornerRadius + 4, style: .continuous))
                .overlay(RoundedRectangle(cornerRadius: cornerRadius + 4, style: .continuous)
                    .strokeBorder(.white.opacity(0.18), lineWidth: 1))
                .shadow(color: .black.opacity(0.12), radius: 10, y: 5)
        } else {
            self
                .background(Theme.card, in: RoundedRectangle(cornerRadius: cornerRadius))
                .overlay(RoundedRectangle(cornerRadius: cornerRadius).stroke(Theme.line))
        }
    }
}

// MARK: - Fichas

/// Botones grandes de las fichas (Leer, Descargar, Ver en la Biblioteca…).
enum DetailButtonKind { case primary, secondary, accent }

extension View {
    /// Fondo de un botón grande de ficha: con el estilo moderno, el principal va con tu color y brillo,
    /// y el secundario de vidrio; si no, como siempre.
    @ViewBuilder
    func detailButtonBackground(_ kind: DetailButtonKind) -> some View {
        if AppearanceSettings.shared.modern {
            switch kind {
            case .primary, .accent:
                self
                    .foregroundStyle(Theme.onAccent)
                    .background(LinearGradient(colors: [Theme.magenta, Theme.magenta.opacity(0.72)],
                                               startPoint: .topLeading, endPoint: .bottomTrailing),
                                in: RoundedRectangle(cornerRadius: 16, style: .continuous))
                    .overlay(RoundedRectangle(cornerRadius: 16, style: .continuous).strokeBorder(.white.opacity(0.25), lineWidth: 1))
                    .shadow(color: Theme.magenta.opacity(0.4), radius: 12, y: 5)
            case .secondary:
                self
                    .foregroundStyle(Theme.ink)
                    .background(.ultraThinMaterial, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
                    .overlay(RoundedRectangle(cornerRadius: 16, style: .continuous).strokeBorder(.white.opacity(0.18), lineWidth: 1))
            }
        } else {
            switch kind {
            case .primary:
                self.foregroundStyle(Theme.paper).background(Theme.ink, in: RoundedRectangle(cornerRadius: 12))
            case .secondary:
                self.foregroundStyle(Theme.ink).background(Theme.chip, in: RoundedRectangle(cornerRadius: 12))
            case .accent:
                self.foregroundStyle(Theme.onAccent).background(Theme.magenta, in: RoundedRectangle(cornerRadius: 12))
            }
        }
    }

    /// Tapa grande de una ficha: con el estilo moderno, con un resplandor de tu color.
    func detailHeroGlow() -> some View {
        shadow(color: AppearanceSettings.shared.modern ? Theme.magenta.opacity(0.35) : .clear, radius: 24, y: 10)
    }

    /// Tarjeta solo con el estilo moderno (con el clásico no cambia nada).
    @ViewBuilder
    func modernOnlyCard(cornerRadius: CGFloat = 14) -> some View {
        if AppearanceSettings.shared.modern {
            self.padding(.horizontal, 14).padding(.vertical, 6).modernCard(cornerRadius: cornerRadius)
        } else {
            self
        }
    }
}

/// Arriba de una ficha moderna: la tapa grande y difuminada, que se funde con el fondo (como Música).
struct DetailBackdrop<Cover: View>: View {
    @ViewBuilder var cover: () -> Cover

    var body: some View {
        if AppearanceSettings.shared.modern {
            Color.clear
                .frame(height: 440)
                .overlay {
                    cover()
                        .frame(maxWidth: .infinity)
                        .scaleEffect(1.4)
                        .blur(radius: 46)
                        .opacity(0.75)
                }
                .clipped()
                .mask(LinearGradient(stops: [.init(color: .black, location: 0), .init(color: .black.opacity(0.7), location: 0.5),
                                             .init(color: .clear, location: 1)],
                                     startPoint: .top, endPoint: .bottom))
                .allowsHitTesting(false)
                .accessibilityHidden(true)
        }
    }
}

// MARK: - Barra de pestañas flotante

/// Barra de abajo como cápsula de vidrio que flota sobre el contenido (estilo de las apps nuevas).
/// El resaltado de la pestaña elegida se desliza de una a otra.
struct FloatingTabBar: View {
    @Binding var selection: AppTab
    @Namespace private var slider
    /// Con el teclado abierto la barra se esconde (como en las apps de Apple).
    private var keyboardOpen: Bool { TabBarSpace.shared.keyboardOpen }

    private struct Item: Identifiable {
        let tab: AppTab
        let title: String
        let icon: String
        let selectedIcon: String
        var id: AppTab { tab }
    }

    private static let items: [Item] = [
        Item(tab: .home, title: "Inicio", icon: "house", selectedIcon: "house.fill"),
        Item(tab: .library, title: "Biblioteca", icon: "books.vertical", selectedIcon: "books.vertical.fill"),
        Item(tab: .routes, title: "Rutas", icon: "map", selectedIcon: "map.fill"),
        Item(tab: .community, title: "Comunidad", icon: "bubble.left", selectedIcon: "bubble.left.fill"),
        Item(tab: .profile, title: "Perfil", icon: "person.crop.circle", selectedIcon: "person.crop.circle.fill"),
    ]

    var body: some View {
        Group {
            if !keyboardOpen { bar }
        }
        .onReceive(NotificationCenter.default.publisher(for: UIResponder.keyboardWillShowNotification)) { _ in
            TabBarSpace.shared.keyboardOpen = true
        }
        .onReceive(NotificationCenter.default.publisher(for: UIResponder.keyboardWillHideNotification)) { _ in
            TabBarSpace.shared.keyboardOpen = false
        }
    }

    private var bar: some View {
        HStack(spacing: 2) {
            ForEach(Self.items) { item in
                let selected = selection == item.tab
                Button {
                    // Tocar la pestaña en la que ya estás vuelve a su comienzo (TabStack).
                    if selection == item.tab { TabReselect.shared.tapped(item.tab) }
                    withAnimation(.spring(response: 0.35, dampingFraction: 0.8)) { selection = item.tab }
                } label: {
                    VStack(spacing: 3) {
                        Image(systemName: selected ? item.selectedIcon : item.icon)
                            .font(.system(size: 19, weight: .semibold))
                            .frame(height: 22)
                            .overlay(alignment: .topTrailing) {
                                // Novedades de la comunidad.
                                let count = item.tab == .community ? SocialStore.shared.badgeCount : 0
                                if count > 0 {
                                    Text(count > 9 ? "9+" : "\(count)")
                                        .font(.system(size: 10, weight: .bold))
                                        .foregroundStyle(.white)
                                        .padding(.horizontal, 4)
                                        .frame(minWidth: 16, minHeight: 16)
                                        .background(Color.red, in: Capsule())
                                        .offset(x: 10, y: -6)
                                        .accessibilityLabel("\(count) novedades")
                                }
                            }
                        Text(item.title)
                            .font(.system(size: 10, weight: .semibold))
                            .lineLimit(1)
                            .minimumScaleFactor(0.8)
                    }
                    .foregroundStyle(selected ? Theme.magenta : Theme.ink.opacity(0.75))
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 8)
                    .background {
                        if selected {
                            Capsule()
                                .fill(Theme.ink.opacity(0.09))
                                .matchedGeometryEffect(id: "tab", in: slider)
                        }
                    }
                    .contentShape(Capsule())
                }
                .buttonStyle(.plain)
                .accessibilityLabel(item.title)
                .accessibilityAddTraits(selected ? .isSelected : [])
            }
        }
        .padding(6)
        .background(.ultraThinMaterial, in: Capsule())
        .overlay(Capsule().strokeBorder(.white.opacity(0.16), lineWidth: 1))
        .shadow(color: .black.opacity(0.28), radius: 18, y: 8)
        .padding(.horizontal, 18)
        .padding(.bottom, 4)
        // Alto de la barra, para que cada pantalla le deje lugar abajo (TabBarSpace).
        .background {
            GeometryReader { geo in
                Color.clear
                    .onAppear { TabBarSpace.shared.height = geo.size.height }
                    .onChange(of: geo.size.height) { _, new in TabBarSpace.shared.height = new }
            }
        }
        .sensoryFeedback(.selection, trigger: selection)
    }
}

/// Lugar que deja cada pantalla abajo para que la barra flotante no tape lo último al bajar hasta el final.
/// Se pone en cada pantalla de las pestañas (la principal y las que se abren adentro), porque el
/// lugar que se le pedía al TabView no siempre llegaba a las pantallas de adentro.
@MainActor @Observable
final class TabBarSpace {
    static let shared = TabBarSpace()
    /// Alto de la barra (se mide al dibujarla).
    var height: CGFloat = 70
    var keyboardOpen = false
    /// Un poco más de aire entre lo último de la pantalla y la barra.
    static let extra: CGFloat = 16
}

private struct TabBarSpaceModifier: ViewModifier {
    func body(content: Content) -> some View {
        content.safeAreaInset(edge: .bottom, spacing: 0) {
            if AppearanceSettings.floatingTabBar && !TabBarSpace.shared.keyboardOpen {
                Color.clear
                    .frame(height: TabBarSpace.shared.height + TabBarSpace.extra)
                    .allowsHitTesting(false)
            }
        }
    }
}

extension View {
    /// Deja lugar abajo para la barra flotante (solo con el Estilo moderno).
    func tabBarSpace() -> some View { modifier(TabBarSpaceModifier()) }
}
