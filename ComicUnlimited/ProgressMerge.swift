import Foundation

// Juntar el progreso de dos teléfonos que usan la misma cuenta (0.67), sin perder nada de ninguno.
// Acá están solo las reglas, sin pantallas ni internet: las usa AccountProgress.swift. En Android es
// ProgressMerge.kt, con las mismas reglas y los mismos nombres de campos (los dos leen lo mismo de la cuenta).
//
// Cada cosa guardada es un ítem "parte/clave" con sus datos. De cada ítem se recuerda cómo estaba la última vez
// que se guardó (`base`): así se sabe si cambió en este teléfono, en el otro o en los dos.

/// Un dato cualquiera de JSON que se puede comparar.
enum PJ: Hashable, Sendable {
    case null
    case bool(Bool)
    case int(Int)
    case num(Double)
    case str(String)
    case list([PJ])
    case map([String: PJ])

    var int: Int? {
        switch self {
        case .int(let n): return n
        case .num(let n) where n.isFinite && abs(n) < 9e15: return Int(n)
        default: return nil
        }
    }
    var str: String? { if case .str(let s) = self { return s }; return nil }
    var bool: Bool { if case .bool(let b) = self { return b }; return false }
    var list: [PJ] { if case .list(let a) = self { return a }; return [] }
    var map: [String: PJ] { if case .map(let m) = self { return m }; return [:] }
    /// Campo de un objeto (nil si no está).
    subscript(_ key: String) -> PJ? {
        guard case .map(let m) = self, let value = m[key], value != .null else { return nil }
        return value
    }
    /// Elemento de una lista (nil si no está).
    subscript(_ index: Int) -> PJ? {
        guard case .list(let a) = self, a.indices.contains(index), a[index] != .null else { return nil }
        return a[index]
    }

    /// Objeto sin los campos vacíos.
    static func object(_ fields: [String: PJ?]) -> PJ { .map(fields.compactMapValues { $0 }) }

    /// Para JSONSerialization.
    var any: Any {
        switch self {
        case .null: return NSNull()
        case .bool(let b): return b
        case .int(let n): return n
        case .num(let n): return n
        case .str(let s): return s
        case .list(let a): return a.map(\.any)
        case .map(let m): return m.mapValues(\.any)
        }
    }

    /// Siempre el mismo texto para los mismos datos (las claves, ordenadas).
    func write(to out: inout String) {
        switch self {
        case .null: out += "null"
        case .bool(let b): out += b ? "true" : "false"
        case .int(let n): out += String(n)
        case .num(let n): out += n == n.rounded() && abs(n) < 9e15 ? String(Int(n)) : String(n)
        case .str(let s): out += "\""; out += s; out += "\""
        case .list(let a):
            out += "["
            for item in a { item.write(to: &out); out += "," }
            out += "]"
        case .map(let m):
            out += "{"
            for key in m.keys.sorted() {
                out += key; out += ":"
                m[key]!.write(to: &out)
                out += ","
            }
            out += "}"
        }
    }

    /// Una huella corta de los datos, para saber si cambiaron (FNV-1a de 64 bits).
    var signature: String {
        var text = ""
        write(to: &text)
        var hash: UInt64 = 0xcbf2_9ce4_8422_2325
        for byte in text.utf8 { hash = (hash ^ UInt64(byte)) &* 0x100_0000_01b3 }
        return String(hash, radix: 36)
    }
}

extension PJ: Codable {
    init(from decoder: Decoder) throws {
        let box = try decoder.singleValueContainer()
        if box.decodeNil() { self = .null
        } else if let v = try? box.decode(String.self) { self = .str(v)
        } else if let v = try? box.decode(Int.self) { self = .int(v)
        } else if let v = try? box.decode([String: PJ].self) { self = .map(v)
        } else if let v = try? box.decode([PJ].self) { self = .list(v)
        } else if let v = try? box.decode(Bool.self) { self = .bool(v)
        } else { self = .num(try box.decode(Double.self)) }
    }

    func encode(to encoder: Encoder) throws {
        var box = encoder.singleValueContainer()
        switch self {
        case .null: try box.encodeNil()
        case .bool(let b): try box.encode(b)
        case .int(let n): try box.encode(n)
        case .num(let n): try box.encode(n)
        case .str(let s): try box.encode(s)
        case .list(let a): try box.encode(a)
        case .map(let m): try box.encode(m)
        }
    }
}

enum ProgressMerge {
    /// Lo que se recuerda de la última vez que se guardó en la cuenta.
    struct Base: Codable, Equatable {
        /// Huella de cada ítem.
        var signatures: [String: String] = [:]
        /// Los datos enteros de los ítems donde hace falta saber qué se sacó (marcas, rutas, favoritos…).
        var full: [String: PJ] = [:]

        mutating func set(_ key: String, _ value: PJ?) {
            signatures[key] = value?.signature
            full[key] = ProgressMerge.keepsFull(key) ? value : nil
        }
    }

    static func keepsFull(_ key: String) -> Bool { key.hasPrefix("guide/") || key.hasPrefix("prefs/") }

    /// Qué hacer con lo que llegó de la cuenta.
    struct Plan: Equatable {
        /// Lo que hay que cambiar en este teléfono (nil = borrarlo).
        var apply: [String: PJ?] = [:]
        /// De lo que llegó, lo que quedó igual que en la cuenta (no hace falta volver a subirlo).
        var settled: Set<String> = []
    }

    static func plan(local: [String: PJ], remote: [String: PJ?], base: Base) -> Plan {
        var plan = Plan()
        for (key, incoming) in remote {
            let mine = local[key]
            let changedHere = mine?.signature != base.signatures[key]
            if !changedHere {
                if mine != incoming { plan.apply[key] = .some(incoming) }
                plan.settled.insert(key)
            } else if let incoming {
                // Lo borraste acá, pero en el otro teléfono cambió: vuelve (no se pierde nada).
                guard let mine else {
                    plan.apply[key] = .some(incoming)
                    plan.settled.insert(key)
                    continue
                }
                let both = merge(key, mine: mine, theirs: incoming, base: base.full[key])
                if both != mine { plan.apply[key] = .some(both) }
                if both == incoming { plan.settled.insert(key) }
            } else if mine == nil {
                plan.settled.insert(key)
            }
            // Borrado en el otro y cambiado acá: queda lo de acá y se vuelve a subir.
        }
        return plan
    }

    /// Después de aplicar el plan: se anota lo que ya quedó igual que en la cuenta. `local` = cómo quedó el teléfono.
    static func absorb(_ plan: Plan, remote: [String: PJ?], local: [String: PJ], base: inout Base) {
        for (key, incoming) in remote {
            if plan.settled.contains(key) {
                base.set(key, local[key])
            } else {
                // Cambió en los dos: lo de la cuenta es lo que ya conocemos, y lo juntado se tiene que subir.
                base.set(key, incoming)
                base.signatures[key] = "?"
            }
        }
    }

    /// Lo que hay que subir: lo que cambió desde la última vez (nil = se borró).
    /// `cleared`: partes que se vaciaron a propósito. Si una parte con muchos ítems aparece vacía sin eso, lo más
    /// probable es que se hayan perdido los datos del teléfono: no se borra nada de la cuenta.
    static func changes(local: [String: PJ], base: Base, cleared: Set<String> = []) -> (push: [String: PJ?], lost: Set<String>) {
        var push: [String: PJ?] = [:]
        for (key, value) in local where value.signature != base.signatures[key] { push[key] = .some(value) }
        var gone: [String: [String]] = [:]
        for key in base.signatures.keys where local[key] == nil { gone[part(key), default: []].append(key) }
        let alive = Set(local.keys.map(part))
        var lost: Set<String> = []
        for (name, keys) in gone {
            if keys.count >= 20 && !alive.contains(name) && !cleared.contains(name) {
                lost.insert(name)
            } else {
                for key in keys { push[key] = .some(nil) }
            }
        }
        return (push, lost)
    }

    static func part(_ key: String) -> String { String(key.prefix { $0 != "/" }) }
    static func item(_ key: String) -> String { String(key.drop { $0 != "/" }.dropFirst()) }

    // MARK: Cambió en los dos teléfonos

    static func merge(_ key: String, mine: PJ, theirs: PJ, base: PJ?) -> PJ {
        if mine == theirs { return mine }
        switch part(key) {
        case "lib": return mergeEntry(mine, theirs)
        case "hist": return newer(mine, theirs, by: "e")
        case "marvel": return newer(mine, theirs, by: "o")
        case "read": return mergeReading(mine, theirs)
        case "lists": return mergeList(mine, theirs)
        case "guide":
            let name = item(key)
            if name == "marked" || name == "unmarked" { return mergeSet(mine, theirs, base) }
            if name.hasPrefix("add:") { return mergeRows(mine, theirs, base) }
            return mergeFields(mine, theirs, base)
        case "prefs":
            if item(key) == "links" { return mergeFields(mine, theirs, base) }
            // Cambiado acá después de haberlo guardado: vale lo de acá. La primera vez, lo de la cuenta.
            return base == nil ? theirs : mine
        default: return theirs
        }
    }

    private static func newer(_ a: PJ, _ b: PJ, by field: String) -> PJ {
        (b[field]?.int ?? 0) > (a[field]?.int ?? 0) ? b : a
    }

    /// Un cómic de tus listas: gana lo último que tocaste, completado con lo que solo tenía el otro.
    /// Leído le gana a Leyendo, y la fecha de leído es la primera.
    private static func mergeEntry(_ a: PJ, _ b: PJ) -> PJ {
        let last = newer(a, b, by: "u"), other = last == a ? b : a
        var out = last.map
        for field in ["t", "c", "s", "w", "h", "st", "r", "th", "m"] where out[field] == nil { out[field] = other[field] }
        if last["st"]?.str == "leido" || other["st"]?.str == "leido" {
            out["st"] = .str("leido")
            out["f"] = [last["f"]?.int, other["f"]?.int].compactMap { $0 }.min().map { .int($0) }
        }
        // El comentario (con su spoiler y sus páginas) va junto: el más nuevo.
        let review = newer(last, other, by: "rd")
        for field in ["rv", "rd", "sp", "pg"] { out[field] = review[field] }
        return .map(out)
    }

    /// Por dónde ibas en un cómic: lo último que abriste, con los marcadores y notas de los dos.
    private static func mergeReading(_ a: PJ, _ b: PJ) -> PJ {
        let last = newer(a, b, by: "o"), other = last == a ? b : a
        var out = last.map
        for field in ["k", "x", "ct", "v"] where out[field] == nil { out[field] = other[field] }
        if last["n"]?.int == other["n"]?.int {
            let marks = Set((last["b"]?.list ?? []) + (other["b"]?.list ?? [])).compactMap(\.int).sorted()
            if !marks.isEmpty { out["b"] = .list(marks.map { .int($0) }) }
            let notes = (other["nt"]?.map ?? [:]).merging(last["nt"]?.map ?? [:]) { $1 }
            if !notes.isEmpty { out["nt"] = .map(notes) }
        }
        return .map(out)
    }

    /// Una de Mis listas: el orden de acá, y al final los cómics que solo estaban en el otro.
    private static func mergeList(_ a: PJ, _ b: PJ) -> PJ {
        var out = b.map.merging(a.map) { $1 }
        let mine = a["i"]?.list ?? []
        let known = Set(mine.compactMap { $0["id"]?.str })
        out["i"] = .list(mine + (b["i"]?.list ?? []).filter { !known.contains($0["id"]?.str ?? "") })
        return .map(out)
    }

    /// Números marcados: los de los dos, menos los que se sacaron en alguno desde la última vez.
    private static func mergeSet(_ a: PJ, _ b: PJ, _ base: PJ?) -> PJ {
        let mine = Set(a.list.compactMap(\.int)), theirs = Set(b.list.compactMap(\.int)), before = Set((base?.list ?? []).compactMap(\.int))
        let removed = before.subtracting(mine).union(before.subtracting(theirs))
        return .list(mine.union(theirs).subtracting(removed).sorted().map { .int($0) })
    }

    /// Números sumados a una ruta (filas que empiezan con su código).
    private static func mergeRows(_ a: PJ, _ b: PJ, _ base: PJ?) -> PJ {
        func ids(_ p: PJ?) -> Set<Int> { Set((p?.list ?? []).compactMap { $0[0]?.int }) }
        let before = ids(base), removed = before.subtracting(ids(a)).union(before.subtracting(ids(b)))
        let known = ids(a)
        let rows = a.list + b.list.filter { !known.contains($0[0]?.int ?? 0) }
        return .list(rows.filter { !removed.contains($0[0]?.int ?? 0) })
    }

    /// Campo por campo: si acá cambió, lo de acá; si no, lo de la cuenta. La primera vez vale la cuenta.
    private static func mergeFields(_ a: PJ, _ b: PJ, _ base: PJ?) -> PJ {
        guard let base else { return .map(a.map.merging(b.map) { $1 }) }
        var out: [String: PJ] = [:]
        for field in Set(a.map.keys).union(b.map.keys) {
            out[field] = a[field] != base[field] ? a[field] : b[field]
        }
        return .map(out)
    }
}
