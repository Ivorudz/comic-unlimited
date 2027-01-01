import Foundation

// Agrupar lo que hace una misma persona en poco tiempo (0.67), para que no tape a los demás: si puntúa cinco cómics
// seguidos, se ve una sola tarjeta con los cinco. Solo se junta lo que no tiene comentario ni páginas.
// El mismo algoritmo está en FeedGrouping.kt (Android).

struct FeedBlock<Item>: Identifiable {
    let id: String
    /// Del más nuevo al más viejo, como la lista.
    var items: [Item]
}

enum FeedGrouping {
    /// Entre una cosa y la siguiente pasan, como mucho, 3 horas.
    static let gap: TimeInterval = 3 * 3600

    /// `items` viene del más nuevo al más viejo. `group` dice con cuáles se puede juntar (nil: va solo).
    static func blocks<Item>(_ items: [Item], id: (Item) -> String, group: (Item) -> String?,
                             date: (Item) -> Date?) -> [FeedBlock<Item>] {
        var blocks: [FeedBlock<Item>] = []
        // Por grupo: cuál es su tarjeta abierta y la fecha de lo último que entró.
        var open: [String: (index: Int, last: Date)] = [:]
        for item in items {
            guard let key = group(item), let when = date(item) else {
                blocks.append(FeedBlock(id: id(item), items: [item]))
                continue
            }
            if let current = open[key], current.last.timeIntervalSince(when) <= gap {
                blocks[current.index].items.append(item)
                open[key] = (current.index, when)
            } else {
                open[key] = (blocks.count, when)
                blocks.append(FeedBlock(id: id(item), items: [item]))
            }
        }
        return blocks
    }

    /// "Thor #80–84, Avengers #500": los títulos en el orden en que se dan, con los números de cada serie juntos.
    static func titles(_ titles: [String]) -> String {
        var order: [String] = []
        var numbers: [String: [String]] = [:]
        for title in titles {
            if let mark = title.range(of: " #", options: .backwards), !title[mark.upperBound...].contains(" ") {
                let series = String(title[..<mark.lowerBound])
                if numbers[series] == nil { order.append(series) }
                numbers[series, default: []].append(String(title[mark.upperBound...]))
            } else if !order.contains(title) {
                order.append(title)
            }
        }
        return order.map { name in
            guard let found = numbers[name] else { return name }
            return name + " " + ranges(found)
        }.joined(separator: ", ")
    }

    /// "80, 81, 82, 85" → "#80–82, #85".
    private static func ranges(_ numbers: [String]) -> String {
        let whole = Array(Set(numbers.compactMap { Int($0) })).sorted()
        var parts: [String] = []
        var start = 0
        while start < whole.count {
            var end = start
            while end + 1 < whole.count && whole[end + 1] == whole[end] + 1 { end += 1 }
            if end - start >= 2 {
                parts.append("#\(whole[start])–\(whole[end])")
            } else {
                parts += whole[start...end].map { "#\($0)" }
            }
            start = end + 1
        }
        parts += numbers.filter { Int($0) == nil }.map { "#\($0)" }
        return parts.joined(separator: ", ")
    }
}
