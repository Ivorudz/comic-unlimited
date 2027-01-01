// Prueba FeedGrouping.swift con los mismos casos que FeedGroupingTest.kt (Android):
// swiftc ComicUnlimited/FeedGrouping.swift tools/comunidad/agrupar.swift -parse-as-library -o /tmp/agrupar && /tmp/agrupar
import Foundation

@main struct Agrupar {
    static func group(_ things: String...) -> String {
        struct Thing { let id: String, who: String?, minute: Int? }
        let list = things.enumerated().map { i, t -> Thing in
            let p = t.components(separatedBy: ":")
            return Thing(id: "\(i)", who: p[0] == "-" ? nil : p[0], minute: Int(p[1]))
        }
        return FeedGrouping.blocks(list, id: { $0.id }, group: { $0.who }, date: { $0.minute.map { Date(timeIntervalSince1970: Double($0) * 60) } })
            .map { $0.items.map(\.id).joined(separator: "+") }.joined(separator: " ")
    }
    static func main() {
        var bad = 0
        func check(_ expected: String, _ got: String) {
            if expected != got { bad += 1; print("MAL  esperaba \"\(expected)\" y dio \"\(got)\"") }
        }
        check("0+1+2", group("ivo:600", "ivo:590", "ivo:580"))
        check("0+2+3 1", group("ivo:600", "beto:595", "ivo:590", "ivo:580"))
        check("0+2 1", group("ivo:600", "-:595", "ivo:590"))
        check("0+1+2", group("ivo:600", "ivo:420", "ivo:240"))
        check("0 1+2", group("ivo:600", "ivo:419", "ivo:400"))
        check("0 1 2", group("ivo:600", "ivo:", "beto:600"))
        check("", group())
        check("Thor #80–84", FeedGrouping.titles(["Thor #80", "Thor #81", "Thor #82", "Thor #83", "Thor #84"]))
        check("Thor #80, #81, #85, Avengers #500", FeedGrouping.titles(["Thor #85", "Avengers #500", "Thor #81", "Thor #80", "Thor #80"]))
        check("House of M, X-Men #1, #½", FeedGrouping.titles(["House of M", "X-Men #½", "X-Men #1"]))
        check("Algo #1 raro", FeedGrouping.titles(["Algo #1 raro", "Algo #1 raro"]))
        print(bad == 0 ? "Todo bien (11 casos)" : "\(bad) mal")
        exit(bad == 0 ? 0 : 1)
    }
}
