// Pruebas de ProgressMerge.swift (se corren en Linux con tools/progreso/probar.sh).
import Foundation

struct Caso: Codable { let nombre, clave: String; let aca, cuenta, queda: PJ; let base: PJ? }
var bad = 0
func check(_ name: String, _ ok: Bool) { if !ok { bad += 1; print("MAL  \(name)") } }

let cases = try JSONDecoder().decode([Caso].self, from: Data(contentsOf: URL(fileURLWithPath: CommandLine.arguments[1])))
for c in cases {
    let got = ProgressMerge.merge(c.clave, mine: c.aca, theirs: c.cuenta, base: c.base)
    check("\(c.nombre): \(got)", got == c.queda)
}

// Dos o tres teléfonos de mentira con la misma cuenta, cambiando cosas al azar y guardando en cualquier orden:
// al final todos tienen que tener lo mismo que la cuenta, y nada marcado como leído se puede perder.
struct Server { var rev = 0; var rows: [String: (PJ?, Int)] = [:] }
struct Phone {
    var data: [String: PJ] = [:]; var base = ProgressMerge.Base(); var rev = 0
    mutating func sync(_ s: inout Server) {
        let news = s.rows.filter { $0.value.1 > rev }
        let remote = news.mapValues { $0.0 }
        let plan = ProgressMerge.plan(local: data, remote: remote, base: base)
        for (k, v) in plan.apply { data[k] = v }
        ProgressMerge.absorb(plan, remote: remote, local: data, base: &base)
        rev = s.rev
        for (k, v) in ProgressMerge.changes(local: data, base: base).push {
            s.rev += 1; s.rows[k] = (v, s.rev); base.set(k, v)
        }
        rev = s.rev
    }
}
var rng = SystemRandomNumberGenerator()
func r(_ n: Int) -> Int { Int.random(in: 0..<n, using: &rng) }
for round in 0..<300 {
    var server = Server(), phones = [Phone(), Phone(), Phone()], clock = 1
    var finished: Set<String> = []
    for _ in 0..<120 {
        let p = r(3); clock += 1
        switch r(8) {
        case 0, 1:
            let k = "lib/issue-\(r(12))"
            let read = phones[p].data[k]?["st"]?.str == "leido" || r(2) == 0
            var m = phones[p].data[k]?.map ?? ["t": .str("X")]
            m["st"] = .str(read ? "leido" : "leyendo"); m["u"] = .int(clock); if read { m["f"] = m["f"] ?? .int(clock); finished.insert(k) }
            phones[p].data[k] = .map(m)
        case 2: phones[p].data["marvel/\(r(5))"] = .map(["o": .int(clock), "p": .int(r(20))])
        case 3: phones[p].data["marvel/\(r(5))"] = nil
        case 4:
            var set = Set(phones[p].data["guide/marked"]?.list.compactMap(\.int) ?? [])
            let n = r(20); if set.contains(n) && r(3) == 0 { set.remove(n) } else { set.insert(n) }
            phones[p].data["guide/marked"] = .list(set.sorted().map { .int($0) })
        case 5: phones[p].data["hist/\(round)-\(clock)"] = .map(["s": .int(clock), "e": .int(clock + 1)])
        default: phones[p].sync(&server)
        }
    }
    for _ in 0..<2 { for p in 0..<3 { phones[p].sync(&server) } }
    let truth = server.rows.compactMapValues { $0.0 }
    for p in 0..<3 { check("vuelta \(round): el teléfono \(p) quedó distinto", phones[p].data == truth) }
    check("vuelta \(round): se perdió un leído", finished.allSatisfy { truth[$0]?["st"]?.str == "leido" })
    let before = server.rev
    for p in 0..<3 { phones[p].sync(&server) }
    check("vuelta \(round): sube algo sin cambios", server.rev == before)
}
// Datos del teléfono perdidos: no se borra nada de la cuenta.
var base = ProgressMerge.Base()
for i in 0..<30 { base.set("lib/issue-\(i)", .int(i)) }
let lost = ProgressMerge.changes(local: [:], base: base)
check("datos perdidos", lost.push.isEmpty && lost.lost == ["lib"])
check("vaciado a propósito", ProgressMerge.changes(local: [:], base: base, cleared: ["lib"]).push.count == 30)
// Ida y vuelta por JSON.
let sample = PJ.map(["a": .list([.int(1), .bool(true), .bool(false), .num(1.5), .null, .str("ñ🦸")]), "b": .int(0), "c": .int(1)])
let again = try JSONDecoder().decode(PJ.self, from: JSONSerialization.data(withJSONObject: sample.any))
check("ida y vuelta \(again)", again == sample)
print(bad == 0 ? "Todo bien (\(cases.count) casos y 300 vueltas)" : "\(bad) mal")
exit(bad == 0 ? 0 : 1)
