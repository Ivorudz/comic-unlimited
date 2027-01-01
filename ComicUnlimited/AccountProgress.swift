import Foundation
import Observation
import UIKit

// Tu progreso guardado en tu cuenta (0.67): entrás con tu cuenta en otro teléfono (iPhone o Android) y está todo:
// lo leído, listas, puntajes, rutas, historial y por dónde ibas. Si usás dos, se junta.
// No se guardan los archivos de los cómics, ni las claves de Comic Vine y Metron, ni tu cuenta de Marvel Comics.
// Cada cosa es un ítem "parte/clave" con sus datos; las reglas para juntarlos están en ProgressMerge.swift.

/// De los datos de la app a los ítems de la cuenta y al revés (los mismos nombres que AccountProgress.kt).
enum ProgressItems {
    private static func yes(_ v: Bool) -> PJ? { v ? .bool(true) : nil }
    private static func str(_ v: String?) -> PJ? { v.map { .str($0) } }
    private static func int(_ v: Int?) -> PJ? { v.map { .int($0) } }
    private static func list(_ v: [PJ]) -> PJ? { v.isEmpty ? nil : .list(v) }
    /// Las fechas viajan en milésimas de segundo.
    private static func time(_ v: Double?) -> PJ? { v.map { .int(Int(($0 * 1000).rounded())) } }
    private static func time(_ p: PJ?) -> Double? { p?.int.map { Double($0) / 1000 } }

    private static func ref(_ r: RealLibrary.Ref) -> PJ { .list([.int(r.id), .str(r.name)]) }
    private static func ref(_ p: PJ?) -> RealLibrary.Ref? { p?[0]?.int.map { .init(id: $0, name: p?[1]?.str ?? "") } }

    // MARK: Tus listas, puntajes y comentarios

    static func entry(_ e: RealLibrary.Entry) -> PJ {
        .object(["t": .str(e.title), "c": str(e.coverURL), "s": e.series.map { ref($0) },
                 "w": list(e.writers.map { ref($0) }), "h": list(e.characters.map { ref($0) }),
                 "st": str(e.status?.rawValue), "r": int(e.rating), "th": int(e.thumbs), "u": time(e.updated),
                 "rv": str(e.review), "rd": time(e.reviewDate), "sp": yes(e.spoiler == true),
                 "pg": e.pages.map { .list($0.map { p in
                     .object(["p": .int(p.page), "n": .int(p.total), "t": str(p.note), "s": yes(p.spoiler == true), "i": str(p.image)])
                 }) },
                 "f": time(e.readDate), "m": int(e.metronCollectionID)])
    }

    static func entry(_ key: String, _ o: PJ) -> RealLibrary.Entry? {
        guard let dash = key.firstIndex(of: "-"), let kind = RealLibrary.Kind(rawValue: String(key[..<dash])),
              let id = Int(key[key.index(after: dash)...]) else { return nil }
        let pages = (o["pg"]?.list ?? []).compactMap { p in
            p["p"]?.int.map { PageRef(page: $0, total: p["n"]?.int ?? 0, note: p["t"]?.str, spoiler: p["s"]?.bool == true ? true : nil, image: p["i"]?.str) }
        }
        return RealLibrary.Entry(
            id: id, kind: kind, title: o["t"]?.str ?? "", coverURL: o["c"]?.str, series: ref(o["s"]),
            writers: (o["w"]?.list ?? []).compactMap { ref($0) }, characters: (o["h"]?.list ?? []).compactMap { ref($0) },
            status: o["st"]?.str.flatMap { RealLibrary.Status(rawValue: $0) }, rating: o["r"]?.int, updated: time(o["u"]) ?? 0,
            thumbs: o["th"]?.int, review: o["rv"]?.str, reviewDate: time(o["rd"]), metronCollectionID: o["m"]?.int,
            spoiler: o["sp"]?.bool == true ? true : nil, pages: pages.isEmpty ? nil : pages, readDate: time(o["f"]))
    }

    // MARK: Historial

    /// `cvID`: la ficha del archivo leído (el historial guarda solo la de Marvel Comics).
    static func session(_ s: ReadingSession, cvID: Int?) -> PJ {
        .object(["c": .str(s.comicID), "t": .str(s.title), "s": time(s.start), "e": time(s.end), "d": .int(Int(s.seconds)),
                 "a": .int(s.fromPage), "b": .int(s.toPage), "n": .int(s.pages), "f": yes(s.finished),
                 "v": int(s.cvID ?? cvID), "mv": yes(s.cvID != nil), "i": str(s.cover)])
    }

    /// `local`: el archivo de este teléfono con esa ficha (cada teléfono les pone otro código).
    static func session(_ id: String, _ o: PJ, local: (Int) -> String?) -> ReadingSession? {
        guard let uuid = UUID(uuidString: id) else { return nil }
        let cv = o["v"]?.int, marvel = o["mv"]?.bool == true ? cv : nil
        return ReadingSession(
            id: uuid, comicID: marvel.map { ReadingSession.marvelID($0) } ?? cv.flatMap(local) ?? o["c"]?.str ?? "", title: o["t"]?.str ?? "",
            start: time(o["s"]) ?? 0, end: time(o["e"]) ?? 0, fromPage: o["a"]?.int ?? 0, toPage: o["b"]?.int ?? 0,
            pages: o["n"]?.int ?? 0, finished: o["f"]?.bool == true, cvID: marvel, cover: o["i"]?.str)
    }

    // MARK: Por dónde ibas en cada archivo

    static func context(_ c: ReadContext) -> PJ { .list([.str(c.kind.rawValue), .int(c.id), .str(c.name)]) }
    static func context(_ p: PJ?) -> ReadContext? {
        guard let kind = p?[0]?.str.flatMap({ ReadContext.Kind(rawValue: $0) }), let id = p?[1]?.int else { return nil }
        return ReadContext(kind: kind, id: id, name: p?[2]?.str ?? "")
    }

    /// La ficha de Comic Vine si la tiene; si no, el nombre del archivo y su cantidad de páginas.
    static func key(_ c: LocalComic) -> String { issue(c).map { "cv:\($0)" } ?? fileKey(c) }
    /// Su ficha; si acá no la tiene, la que encontró otro teléfono (así los dos lo guardan con el mismo código).
    static func issue(_ c: LocalComic) -> Int? { c.cvIssueID ?? c.accountIssueID }
    private static func fileKey(_ c: LocalComic) -> String { "f:\(plain(c.title))|\(c.pageCount)" }
    /// Los acentos de un nombre de archivo se pueden escribir de dos maneras: se usa siempre la misma.
    private static func plain(_ title: String) -> String {
        String(decoding: Array(title.precomposedStringWithCanonicalMapping.lowercased().utf16.prefix(120)), as: UTF16.self)
    }

    /// nil = todavía no hay nada para recordar.
    static func reading(_ c: LocalComic) -> PJ? {
        if c.lastPage == nil, !c.isFinished, c.lastOpened == nil, (c.bookmarks ?? []).isEmpty, (c.contents ?? []).isEmpty, c.customTitle == nil { return nil }
        return .object(["t": .str(c.title), "n": .int(c.pageCount), "p": int(c.lastPage), "f": yes(c.isFinished), "o": time(c.lastOpened),
                        "h": yes(c.hiddenFromContinue == true), "b": list((c.bookmarks ?? []).map { .int($0) }),
                        "nt": (c.pageNotes ?? [:]).isEmpty ? nil : .map(c.pageNotes!.mapValues { .str($0) }), "x": c.lastContext.map { context($0) },
                        "k": list((c.contents ?? []).map { .list([.int($0.cvID), .str($0.title), str($0.coverDate) ?? .null, str($0.cover) ?? .null, int($0.startPage) ?? .null]) }),
                        "v": int(issue(c)), "ct": str(c.customTitle)])
    }

    /// ¿Ese ítem es de este archivo? (por su ficha, o por el nombre y las páginas)
    static func matches(_ c: LocalComic, _ key: String, _ o: PJ) -> Bool {
        key == self.key(c) || key == fileKey(c) || (c.cvIssueID != nil && o["v"]?.int == c.cvIssueID)
            || ((c.cvIssueID == nil || o["v"] == nil) && o["n"]?.int == c.pageCount && o["t"]?.str.map(plain) == plain(c.title))
    }

    /// Se acuerda de la ficha que encontró otro teléfono, si acá no tiene.
    static func linked(_ o: PJ, to comic: LocalComic) -> LocalComic {
        guard comic.cvIssueID == nil, let found = o["v"]?.int else { return comic }
        var c = comic
        c.accountIssueID = found
        return c
    }

    static func apply(_ o: PJ, to comic: LocalComic) -> LocalComic {
        var c = linked(o, to: comic)
        let total = o["n"]?.int ?? c.pageCount, same = total == c.pageCount, last = max(c.pageCount - 1, 0)
        // Otra edición con otra cantidad de páginas: el mismo lugar, más o menos.
        c.lastPage = o["p"]?.int.map { p in
            min(max(same || total <= 1 ? p : Int((Double(p) * Double(last) / Double(total - 1)).rounded()), 0), last)
        }
        c.finished = o["f"]?.bool == true ? true : nil
        c.lastOpened = time(o["o"])
        c.hiddenFromContinue = o["h"]?.bool == true ? true : nil
        if same {
            let marks = (o["b"]?.list ?? []).compactMap(\.int), notes = (o["nt"]?.map ?? [:]).compactMapValues(\.str)
            c.bookmarks = marks.isEmpty ? nil : marks
            c.pageNotes = notes.isEmpty ? nil : notes
        }
        c.lastContext = context(o["x"]) ?? c.lastContext
        let inside = contents(o)
        if !inside.isEmpty { c.contents = inside }
        c.customTitle = o["ct"]?.str ?? c.customTitle
        return c
    }

    private static func contents(_ o: PJ) -> [ContainedIssue] {
        (o["k"]?.list ?? []).compactMap { r in
            r[0]?.int.map { ContainedIssue(cvID: $0, title: r[1]?.str ?? "", coverDate: r[2]?.str, cover: r[3]?.str, startPage: r[4]?.int) }
        }
    }

    /// Los números que cuentan como leídos si está terminado.
    static func issues(_ o: PJ) -> [Int] {
        o["f"]?.bool == true ? [o["v"]?.int].compactMap { $0 } + contents(o).map(\.cvID) : []
    }

    // MARK: Lo que leés en Marvel Comics

    static func marvel(_ e: MarvelReading.Entry) -> PJ {
        .object(["s": .str(e.series), "n": .str(e.number), "y": int(e.year), "c": str(e.cover), "o": time(e.lastOpened), "v": int(e.volumeID),
                 "x": e.context.map { context($0) }, "p": int(e.page), "t": int(e.total), "a": int(e.after)])
    }

    static func marvel(_ id: Int, _ o: PJ) -> MarvelReading.Entry {
        MarvelReading.Entry(id: id, series: o["s"]?.str ?? "", number: o["n"]?.str ?? "", year: o["y"]?.int, cover: o["c"]?.str,
                            lastOpened: time(o["o"]) ?? 0, volumeID: o["v"]?.int, context: context(o["x"]), page: o["p"]?.int,
                            total: o["t"]?.int, after: o["a"]?.int)
    }

    // MARK: Mis listas

    static func list(_ l: CustomList) -> PJ {
        // Una lista enorme va sin los links de las tapas (se vuelven a pedir a Comic Vine).
        let covers = l.items.count <= 1500
        return .object(["n": .str(l.name), "c": time(l.created), "o": str(l.origin), "i": .list(l.items.map {
            .object(["id": .str($0.id), "c": int($0.cvID), "l": str($0.localID), "t": .str($0.title), "s": str($0.series), "n": str($0.number),
                     "y": str($0.year), "v": covers ? str($0.cover) : nil])
        })])
    }

    static func list(_ id: Int, _ o: PJ) -> CustomList {
        CustomList(id: id, name: o["n"]?.str ?? "Mi lista", items: (o["i"]?.list ?? []).compactMap { r in
            r["id"]?.str.map { ListItem(id: $0, cvID: r["c"]?.int, localID: r["l"]?.str, title: r["t"]?.str ?? "", series: r["s"]?.str,
                                        number: r["n"]?.str, year: r["y"]?.str, cover: r["v"]?.str) }
        }, created: time(o["c"]) ?? 0, origin: o["o"]?.str)
    }

    // MARK: Favoritos

    static func favorite(_ f: FavoriteItem) -> PJ { .list([.str(f.kind.rawValue), .int(f.cvID), .str(f.name), str(f.image) ?? .null]) }
    static func favorite(_ p: PJ) -> FavoriteItem? {
        guard let kind = p[0]?.str.flatMap({ FavoriteItem.Kind(rawValue: $0) }), let id = p[1]?.int else { return nil }
        return FavoriteItem(kind: kind, cvID: id, name: p[2]?.str ?? "", image: p[3]?.str)
    }
}

@MainActor
@Observable
final class AccountProgress {
    static let shared = AccountProgress()

    enum Status { case idle, working, done, failed, unavailable }

    private(set) var status = Status.idle
    private(set) var message: String?
    /// Lo de este teléfono es de otra cuenta: se pregunta antes de juntarlo.
    var askOwner = false
    private(set) var enabled = UserDefaults.standard.object(forKey: AccountProgress.onKey) as? Bool ?? true
    /// Números terminados en otro teléfono cuyo archivo no está en este.
    private(set) var finishedElsewhere: Set<Int> = []
    /// Cuándo se guardó por última vez.
    private(set) var savedAt: Date?

    private static let onKey = "account.saveProgress"

    private struct State: Codable {
        var owner: String?
        var epoch: String?
        var rev = 0
        var base = ProgressMerge.Base()
        var cleared: Set<String> = []
        var savedAt: Date?
    }

    @ObservationIgnored private var state = State()
    /// Por dónde ibas en cómics que todavía no están en este teléfono ("cv:123" → datos).
    @ObservationIgnored private var pending: [String: PJ] = [:]
    @ObservationIgnored private var generation = 0
    @ObservationIgnored private var applying = false
    @ObservationIgnored private var waiting: Task<Void, Never>?
    /// Recién cuando la app terminó de abrir: los demás datos se cargan solos y avisan antes de tiempo.
    @ObservationIgnored private var ready = false

    private static func file(_ name: String) -> URL {
        let folder = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
        try? FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        return folder.appendingPathComponent(name)
    }
    private static var stateFile: URL { file("progreso-cuenta.json") }
    private static var pendingFile: URL { file("progreso-pendiente.json") }

    private init() {
        if let data = try? Data(contentsOf: Self.stateFile), let saved = try? JSONDecoder().decode(State.self, from: data) { state = saved }
        if let data = try? Data(contentsOf: Self.pendingFile), let saved = try? JSONDecoder().decode([String: PJ].self, from: data) { pending = saved }
        savedAt = state.savedAt
        finishedElsewhere = Set(pending.values.flatMap { ProgressItems.issues($0) })
    }

    /// Al abrir la app o volver a ella: trae lo nuevo de la cuenta y guarda lo de acá.
    func start() {
        ready = true
        guard isOn, status != .working else { return }
        Task { await sync() }
    }

    /// Al salir de la app: se guarda lo que quedaba esperando (iOS deja unos segundos más).
    func leave() {
        guard ready, isOn, waiting != nil else { return }
        waiting?.cancel()
        waiting = nil
        var extra = UIBackgroundTaskIdentifier.invalid
        extra = UIApplication.shared.beginBackgroundTask { UIApplication.shared.endBackgroundTask(extra) }
        Task {
            await sync()
            UIApplication.shared.endBackgroundTask(extra)
        }
    }

    private func saveState() {
        if let data = try? JSONEncoder().encode(state) { try? data.write(to: Self.stateFile, options: .atomic) }
    }

    private func pendingChanged() {
        finishedElsewhere = Set(pending.values.flatMap { ProgressItems.issues($0) })
        if let data = try? JSONEncoder().encode(pending) { try? data.write(to: Self.pendingFile, options: .atomic) }
    }

    // MARK: Lo que avisan las demás partes de la app

    /// Cambió algo tuyo: se guarda en la cuenta un ratito después. Al pasar de página se junta un rato más,
    /// para no mandar un pedido por página.
    func changed(slow: Bool = false) {
        generation += 1
        guard ready, !applying, waiting == nil, isOn else { return }
        waiting = Task {
            try? await Task.sleep(for: .seconds(slow ? 90 : 20))
            guard !Task.isCancelled else { return }
            waiting = nil
            await sync()
        }
    }

    /// Vaciaste una parte a propósito (por ejemplo, el historial): también se vacía en la cuenta.
    func cleared(_ part: String) {
        state.cleared.insert(part)
        saveState()
    }

    /// Un archivo nuevo (o recién unido a su ficha): si ya lo habías leído, sigue donde quedaste.
    func claim(_ comicID: String) {
        guard !pending.isEmpty, let comic = LocalLibrary.shared.item(comicID) else { return }
        let found = pending.filter { ProgressItems.matches(comic, $0.key, $0.value) }
        guard let best = found.values.max(by: { ($0["o"]?.int ?? 0) < ($1["o"]?.int ?? 0) }) else { return }
        found.keys.forEach { pending[$0] = nil }
        // Si ya lo habías abierto acá después, queda lo de acá.
        let newer = Double(best["o"]?.int ?? 0) / 1000 >= comic.lastOpened ?? 0
        quietly {
            LocalLibrary.shared.restoreReading([comicID: { newer ? ProgressItems.apply(best, to: $0) : ProgressItems.linked(best, to: $0) }])
        }
        pendingChanged()
        changed()
    }

    /// Vas a borrar un archivo: por dónde ibas queda guardado, por si lo volvés a importar.
    func keep(_ comic: LocalComic) {
        guard let data = ProgressItems.reading(comic) else { return }
        pending[ProgressItems.key(comic)] = data
        pendingChanged()
    }

    private func quietly(_ work: () -> Void) {
        let before = applying
        applying = true
        work()
        applying = before
    }

    // MARK: Prender, apagar y de quién es

    var isOn: Bool { enabled && Community.shared.homeUserID != nil }
    /// Recién entraste y todavía no se bajó lo tuyo: no conviene mandar a tus amigos los números de un teléfono vacío.
    var holdsSharing: Bool {
        guard ready, let me = Community.shared.homeUserID, Community.shared.isHome, status != .unavailable else { return false }
        // Apagado: solo se frena si lo de este teléfono es de otra cuenta (respondiste "No").
        return enabled ? state.owner != me : state.owner != nil && state.owner != me
    }

    func turn(_ on: Bool) {
        enabled = on
        message = nil
        askOwner = false
        UserDefaults.standard.set(on, forKey: Self.onKey)
        if on { Task { await sync() } } else { status = .idle }
    }

    /// "Es mío, sumarlo" / "No" (no se guarda nada de este teléfono).
    func answerOwner(join: Bool) {
        askOwner = false
        if join {
            state = State()
            saveState()
        }
        turn(join)
    }

    /// Borra lo guardado en la cuenta (lo del teléfono queda) y deja de guardar.
    func forget() async throws {
        await lock()
        defer { unlock() }
        _ = try await Community.shared.homeRPC("forget_progress", Data("{}".utf8))
        turn(false)
        accountDeleted()
    }

    /// Borraste la cuenta: lo del teléfono queda y no es de nadie.
    func accountDeleted() {
        state = State()
        savedAt = nil
        status = .idle
        saveState()
    }

    // MARK: Guardar y traer

    private enum Stop: Error {
        /// Lo guardado se borró desde otro teléfono.
        case deleted
        case other(String)
    }

    // De a una vez (si ya está guardando, la siguiente espera su turno).
    @ObservationIgnored private var busy = false
    @ObservationIgnored private var queue: [CheckedContinuation<Void, Never>] = []
    private func lock() async {
        if busy { await withCheckedContinuation { queue.append($0) } } else { busy = true }
    }
    private func unlock() {
        if queue.isEmpty { busy = false } else { queue.removeFirst().resume() }
    }

    /// Junta lo de este teléfono con lo guardado en la cuenta. Devuelve si quedó todo al día.
    @discardableResult
    func sync() async -> Bool {
        await lock()
        defer { unlock() }
        guard ready, enabled, let user = Community.shared.homeUserID else { return false }
        if let owner = state.owner, owner != user {
            askOwner = true
            return false
        }
        status = .working
        do {
            try await run(user)
            state.savedAt = Date()
            savedAt = state.savedAt
            message = nil
            status = .done
            saveState()
            return true
        } catch Stop.deleted {
            state = State(owner: user)
            saveState()
            turn(false)
            message = "Borraste lo guardado en tu cuenta desde otro teléfono, así que este dejó de guardar. Si querés guardar de nuevo, prendelo."
        } catch Stop.other(let why) {
            status = .failed
            message = why
        } catch {
            // La base de datos todavía no tiene esta función (falta pegar el texto nuevo).
            if Community.isMissing(error) {
                status = .unavailable
            } else {
                status = .failed
                message = Community.explain(error)
            }
        }
        return false
    }

    private func run(_ user: String) async throws {
        for _ in 0..<5 {
            guard Community.shared.homeUserID == user else { throw Stop.other("Se cerró la sesión.") }
            let found = try await pull()
            await settle(found.items, user)
            // Recién ahora se anota hasta dónde se bajó: si algo se corta antes, se vuelve a bajar.
            state.epoch = found.epoch
            state.rev = found.rev
            if try await push() { return }
            // Otro teléfono guardó algo en el medio: se baja eso y se sigue.
        }
        throw Stop.other("Hay otro teléfono guardando a la vez. Se prueba de nuevo en un rato.")
    }

    private struct Page: Decodable, Sendable {
        let rev: Int
        let epoch: String
        let rows: [PJ]
        let more: Bool
    }

    private func pull() async throws -> (items: [String: PJ?], epoch: String, rev: Int) {
        var remote: [String: PJ?] = [:]
        var since = state.rev
        while true {
            let data = try await Community.shared.homeRPC("pull_progress", Data("{\"since\":\(since)}".utf8))
            let page = try await Task.detached { try JSONDecoder().decode(Page.self, from: data) }.value
            if let known = state.epoch, known != page.epoch { throw Stop.deleted }
            for row in page.rows {
                guard let part = row[0]?.str, let item = row[1]?.str else { continue }
                remote.updateValue(row[2], forKey: "\(part)/\(item)")
            }
            since = page.rev
            if !page.more { return (remote, page.epoch, since) }
        }
    }

    /// Junta lo que llegó con lo de acá. Si tocás algo mientras tanto, se hace de nuevo con lo último.
    private func settle(_ remote: [String: PJ?], _ user: String) async {
        while true {
            let at = generation, local = export(), base = state.base
            let plan = await Task.detached { ProgressMerge.plan(local: local, remote: remote, base: base) }.value
            if at != generation { continue }
            if !plan.apply.isEmpty { quietly { restore(plan.apply) } }
            ProgressMerge.absorb(plan, remote: remote, local: plan.apply.isEmpty ? local : export(), base: &state.base)
            state.owner = user
            return
        }
    }

    /// Sube lo que cambió. false = otro teléfono guardó algo en el medio.
    private func push() async throws -> Bool {
        let local = export(), base = state.base, cleared = state.cleared
        let changes = await Task.detached { ProgressMerge.changes(local: local, base: base, cleared: cleared) }.value
        if !changes.lost.isEmpty {
            // El teléfono perdió esos datos (no los borraste vos): se traen de la cuenta otra vez.
            for key in state.base.signatures.keys where changes.lost.contains(ProgressMerge.part(key)) { state.base.set(key, nil) }
            state.rev = 0
            return false
        }
        var rows = Array(changes.push)[...]
        while !rows.isEmpty {
            let all = rows, since = state.rev
            let (body, taken, sent) = await Task.detached { Self.chunk(all, since: since) }.value
            rows = rows.dropFirst(taken)
            guard !sent.isEmpty else { continue }
            let answer = try await Community.shared.homeRPC("push_progress", body)
            guard let rev = Int(String(decoding: answer, as: UTF8.self).trimmingCharacters(in: .whitespacesAndNewlines)) else {
                throw Stop.other("El servidor respondió algo raro. Se prueba de nuevo solo.")
            }
            if rev < 0 { return false }
            state.rev = rev
            for (key, value) in sent { state.base.set(key, value) }
        }
        state.cleared.subtract(cleared)
        return true
    }

    /// Arma un pedido con los primeros cambios: hasta 500 y más o menos 1,5 MB.
    nonisolated private static func chunk(_ rows: ArraySlice<(key: String, value: PJ?)>, since: Int) -> (body: Data, taken: Int, sent: [(String, PJ?)]) {
        var body = Data("{\"since\":\(since),\"changes\":[".utf8)
        var sent: [(String, PJ?)] = []
        var taken = 0
        for (key, value) in rows {
            if sent.count >= 500 || body.count >= 1_500_000 { break }
            taken += 1
            let row = PJ.list([.str(ProgressMerge.part(key)), .str(ProgressMerge.item(key)), value ?? .null])
            // Demasiado grande: queda solo en el teléfono.
            guard let data = try? JSONEncoder().encode(row), data.count <= 590_000 else { continue }
            if !sent.isEmpty { body.append(UInt8(ascii: ",")) }
            body.append(data)
            sent.append((key, value))
        }
        body.append(Data("]}".utf8))
        return (body, taken, sent)
    }

    // MARK: Este teléfono → ítems

    private func export() -> [String: PJ] {
        var out: [String: PJ] = [:]
        for e in RealLibrary.shared.entries.values { out["lib/\(e.key)"] = ProgressItems.entry(e) }
        let library = LocalLibrary.shared
        let cv = Dictionary(library.items.compactMap { c in ProgressItems.issue(c).map { (c.id, $0) } }, uniquingKeysWith: { a, _ in a })
        for s in ReadingHistory.shared.sessions { out["hist/\(s.id.uuidString.lowercased())"] = ProgressItems.session(s, cvID: cv[s.comicID]) }
        for (key, value) in pending { out["read/\(key)"] = value }
        for c in library.items.sorted(by: { ($0.lastOpened ?? 0) < ($1.lastOpened ?? 0) }) {
            if let data = ProgressItems.reading(c) { out["read/\(ProgressItems.key(c))"] = data }
        }
        for e in MarvelReading.shared.entries.values { out["marvel/\(e.id)"] = ProgressItems.marvel(e) }
        for l in CustomListStore.shared.lists { out["lists/\(l.id)"] = ProgressItems.list(l) }
        for (key, value) in GuideProgress.shared.export() { out["guide/\(key)"] = value }
        for (key, value) in RouteAdditions.shared.export() { out["guide/\(key)"] = value }
        let links = MarvelLinks.shared.ids
        if !links.isEmpty { out["prefs/links"] = .map(Dictionary(uniqueKeysWithValues: links.map { (String($0.key), .int($0.value)) })) }
        let favorites = ProfileFavorites.shared.items
        if !favorites.isEmpty { out["prefs/favorites"] = .list(favorites.map { ProgressItems.favorite($0) }) }
        if let medal = FeaturedMedal.shared.id { out["prefs/medal"] = .str(medal) }
        for (year, goal) in ReadingGoal.saved { out["prefs/goal:\(year)"] = .int(goal) }
        return out
    }

    // MARK: Ítems → este teléfono

    private func restore(_ changes: [String: PJ?]) {
        /// Lo que hay que poner y lo que hay que borrar de una parte.
        func part(_ name: String) -> (put: [String: PJ], gone: Set<String>)? {
            var put: [String: PJ] = [:], gone: Set<String> = []
            for (key, value) in changes where ProgressMerge.part(key) == name {
                if let value { put[ProgressMerge.item(key)] = value } else { gone.insert(ProgressMerge.item(key)) }
            }
            return put.isEmpty && gone.isEmpty ? nil : (put, gone)
        }
        func both(_ p: (put: [String: PJ], gone: Set<String>)) -> [String: PJ?] {
            var all: [String: PJ?] = [:]
            for (key, value) in p.put { all.updateValue(value, forKey: key) }
            for key in p.gone { all.updateValue(nil, forKey: key) }
            return all
        }
        func ids(_ keys: Set<String>) -> Set<Int> { Set(keys.compactMap { Int($0) }) }

        if let p = part("lib") { RealLibrary.shared.restore(p.put.compactMap { ProgressItems.entry($0, $1) }, drop: p.gone) }
        if let p = part("hist") {
            let local = Dictionary(LocalLibrary.shared.items.compactMap { c in c.cvIssueID.map { ($0, c.id) } }, uniquingKeysWith: { a, _ in a })
            ReadingHistory.shared.restore(p.put.compactMap { ProgressItems.session($0, $1) { local[$0] } }, drop: p.gone)
        }
        if let p = part("read") { restoreReading(p.put, gone: p.gone) }
        if let p = part("marvel") {
            MarvelReading.shared.restore(p.put.compactMap { key, o in Int(key).map { ProgressItems.marvel($0, o) } }, drop: ids(p.gone))
        }
        if let p = part("lists") {
            CustomListStore.shared.restore(p.put.compactMap { key, o in Int(key).map { ProgressItems.list($0, o) } }, drop: ids(p.gone))
        }
        if let p = part("guide") {
            let all = both(p)
            GuideProgress.shared.restore(all.filter { !$0.key.hasPrefix("add:") })
            RouteAdditions.shared.restore(all.filter { $0.key.hasPrefix("add:") })
        }
        if let p = part("prefs") {
            for (key, value) in both(p) {
                switch key {
                case "links":
                    MarvelLinks.shared.restore(Dictionary(uniqueKeysWithValues: (value?.map ?? [:]).compactMap { cv, id in
                        Int(cv).flatMap { c in id.int.map { (c, $0) } }
                    }))
                case "favorites": ProfileFavorites.shared.restore((value?.list ?? []).compactMap { ProgressItems.favorite($0) })
                case "medal": FeaturedMedal.shared.restore(value?.str)
                default:
                    if key.hasPrefix("goal:"), let year = Int(key.dropFirst(5)) { ReadingGoal.set(value?.int ?? 0, year: year) }
                }
            }
        }
    }

    /// Por dónde ibas: a los archivos que están en este teléfono; lo demás espera a que los importes.
    private func restoreReading(_ put: [String: PJ], gone: Set<String>) {
        let library = LocalLibrary.shared
        var updates: [String: (LocalComic) -> LocalComic] = [:]
        var byKey: [String: LocalComic] = [:]
        for c in library.items.sorted(by: { ($0.lastOpened ?? 0) < ($1.lastOpened ?? 0) }) { byKey[ProgressItems.key(c)] = c }
        // Borrado en otro teléfono: acá el archivo queda como está.
        gone.forEach { pending[$0] = nil }
        // De lo más nuevo a lo más viejo: si el mismo cómic está guardado de dos formas (con ficha y sin ficha), gana lo último que leíste.
        for (key, o) in put.sorted(by: { ($0.value["o"]?.int ?? 0) > ($1.value["o"]?.int ?? 0) }) {
            pending[key] = nil
            let exact = byKey[key]
            if let comic = exact ?? library.items.first(where: { ProgressItems.matches($0, key, o) }) {
                if let newest = updates[comic.id] {
                    updates[comic.id] = { ProgressItems.linked(o, to: newest($0)) }
                } else {
                    let newer = exact != nil || Double(o["o"]?.int ?? 0) / 1000 > comic.lastOpened ?? 0
                    updates[comic.id] = { newer ? ProgressItems.apply(o, to: $0) : ProgressItems.linked(o, to: $0) }
                }
            } else {
                pending[key] = o
            }
        }
        library.restoreReading(updates)
        pendingChanged()
    }
}
