import Foundation
// Un servidor de mentira con las mismas reglas que pull_progress / push_progress.
final class FakeServer { var rev = 0; var rows: [String: (Int, PJ?)] = [:]; var epoch = "e1"; var pushes = 0
 func call(_ n: String, _ b: Data) throws -> Data {
  let o = try JSONDecoder().decode(PJ.self, from: b)
  if n == "pull_progress" { let since = o["since"]?.int ?? 0
   let r = rows.filter { $0.value.0 > since }.map { k, v in PJ.list([.str(ProgressMerge.part(k)), .str(ProgressMerge.item(k)), v.1 ?? .null]) }
   return try JSONEncoder().encode(PJ.object(["rev": .int(rev), "epoch": .str(epoch), "rows": .list(r), "more": .bool(false)])) }
  if n == "push_progress" { if o["since"]?.int != rev { return Data("-1".utf8) }; rev += 1; pushes += 1
   for r in o["changes"]!.list { let v = r[2]; rows["\(r[0]!.str!)/\(r[1]!.str!)"] = (rev, v) }; return Data("\(rev)".utf8) }
  rows = [:]; epoch = "e2"; return Data("null".utf8) } }
@MainActor func wipe() { RealLibrary.shared.entries = [:]; MarvelReading.shared.entries = [:]; MarvelLinks.shared.ids = [:]; LocalLibrary.shared.items = []; ReadingHistory.shared.sessions = []; CustomListStore.shared.lists = []; ProfileFavorites.shared.items = []; FeaturedMedal.shared.id = nil; ReadingGoal.all = [:]; GuideProgress.shared.saved = .init(); RouteAdditions.shared.saved = [:] }
@MainActor func fill() {
 let ref = RealLibrary.Ref(id: 5, name: "Thor")
 RealLibrary.shared.entries["issue-10"] = .init(id: 10, kind: .issue, title: "Thor #80", coverURL: "u", series: ref, writers: [ref], characters: [], status: .read, rating: 4, updated: 1_700_000_000.123, thumbs: 2, review: "¡Buenísimo! \"así\"\n😀", reviewDate: 1_700_000_001, metronCollectionID: 9, spoiler: true, pages: [.init(page: 3, total: 22, note: "á", spoiler: true, image: "issue-10-p3.jpg")], readDate: 1_699_999_999.5)
 RealLibrary.shared.entries["series-7"] = .init(id: 7, kind: .series, title: "X", coverURL: nil, series: nil, writers: [], characters: [], status: .wantToRead, rating: nil, updated: 5)
 var c = LocalComic(id: "A", title: "Café #1", fileName: "a.cbz", pageCount: 22, added: 1); c.lastPage = 10; c.lastOpened = 1_700_000_100; c.bookmarks = [1,2]; c.pageNotes = ["1": "n"]; c.cvIssueID = 77; c.lastContext = ReadContext(kind: .route, id: 0, name: "Avengers"); c.contents = [.init(cvID: 1, title: "t", coverDate: nil, cover: nil, startPage: 4)]
 LocalLibrary.shared.items = [c]
 ReadingHistory.shared.sessions = [.init(comicID: "A", title: "Café #1", start: 100.25, end: 200.5, fromPage: 0, toPage: 10, pages: 11, finished: false), .init(comicID: "marvel-5", title: "M", start: 300, end: 300, fromPage: 0, toPage: 0, pages: 0, finished: true, cvID: 5, cover: "k")]
 MarvelReading.shared.entries[5] = .init(id: 5, series: "S", number: "1", year: 2004, cover: nil, lastOpened: 9.5, volumeID: 3, context: nil, page: 4, total: 20, after: nil)
 MarvelLinks.shared.ids = [5: 1477]
 CustomListStore.shared.lists = [.init(id: 44, name: "L", items: [.comicVine(1, title: "a", series: nil, number: "2", year: nil, cover: "x")], created: 12.5, origin: nil)]
 ProfileFavorites.shared.items = [.init(kind: .person, cvID: 2, name: "P", image: nil)]; FeaturedMedal.shared.id = "m"; ReadingGoal.all = [2026: 50]
 GuideProgress.shared.saved.marked = [3,1]; GuideProgress.shared.saved.starts["avengers"] = 12; GuideProgress.shared.saved.startIssues = ["avengers": 500]; GuideProgress.shared.saved.paths["avengers"] = "custom"; GuideProgress.shared.saved.customs = ["avengers": ["core","main"]]
 RouteAdditions.shared.saved["avengers"] = [.init(cvID: 1, series: "E", volume: 2, number: "9", before: 4)] }
@MainActor func check(_ ok: Bool, _ what: String) { print(ok ? "bien" : "MAL", what) }
@main struct T { @MainActor static func main() async {
 setvbuf(stdout, nil, _IOLBF, 0)
 let p = AccountProgress.shared
 fill(); let before = p.export()
 p.start(); try? await Task.sleep(for: .milliseconds(300))
 check(p.status == .done && p.message == nil, "primer guardado \(p.status) \(p.message ?? "")")
 let server = Community.shared.server
 check(server.rows.count == before.count, "subió \(server.rows.count) de \(before.count)")
 if CommandLine.arguments.count > 1 { let d = try! JSONEncoder().encode(PJ.map(before)); try! d.write(to: URL(fileURLWithPath: CommandLine.arguments[1])) }
 let n = server.pushes; _ = await p.sync(); check(server.pushes == n, "sin cambios no sube nada")
 // Teléfono nuevo, misma cuenta
 wipe(); p.accountDeleted(); _ = await p.sync()
 var after = p.export(); check(after.count == before.count, "teléfono nuevo: \(after.count) cosas")
 for (k, v) in before where after[k] != v && !k.hasPrefix("hist/") { print("MAL distinto", k, v, after[k] as Any) }
 check(server.pushes == n, "el teléfono nuevo no volvió a subir (\(server.pushes - n))")
 // Importar el archivo de nuevo: sigue donde quedó
 var c = LocalComic(id: "B", title: "Cafe\u{301} #1", fileName: "b.cbz", pageCount: 43, added: 2); c.cvIssueID = 77; LocalLibrary.shared.items = [c]; p.claim("B")
 check(LocalLibrary.shared.item("B")?.lastPage == 20, "reimportado en la página \(LocalLibrary.shared.item("B")?.lastPage ?? -1)")
 _ = await p.sync(); check(p.status == .done, "guardado después")
 after = p.export()
 // Un teléfono tiene la ficha y el otro no: mismo código, sin pisarse
 let m = server.pushes; var d = LocalComic(id: "C", title: "Cafe\u{301} #1", fileName: "c.cbz", pageCount: 43, added: 3); let old = LocalLibrary.shared.items
 wipe(); p.accountDeleted(); _ = await p.sync(); LocalLibrary.shared.items = [d]; p.claim("C"); _ = await p.sync()
 d = LocalLibrary.shared.items[0]; check(d.accountIssueID == 77 && d.cvIssueID == nil, "recuerda la ficha"); check(server.pushes == m, "no sube de nuevo (\(server.pushes - m))"); check(server.rows.keys.filter { $0.hasPrefix("read/") }.count == 1, "un solo código"); _ = old
 // El mismo cómic guardado de dos formas: gana lo más nuevo
 for (name, o) in [("cv:88", 9_000), ("f:doble|30", 5_000)] { server.rows["read/" + name] = (server.rev + 1, .object(["t": .str("Doble"), "n": .int(30), "p": .int(o / 1000), "o": .int(o), "v": name == "cv:88" ? .int(88) : nil])) }
 server.rev += 1; LocalLibrary.shared.items.append(LocalComic(id: "D", title: "Doble", fileName: "d.cbz", pageCount: 30, added: 3)); _ = await p.sync()
 check(LocalLibrary.shared.item("D")?.lastPage == 9 && LocalLibrary.shared.item("D")?.accountIssueID == 88, "gana lo más nuevo: \(LocalLibrary.shared.item("D")?.lastPage ?? -1)")
 // Lo perdido no se borra de la cuenta
 RealLibrary.shared.entries = [:]; for i in 100..<140 { RealLibrary.shared.entries["issue-\(i)"] = .init(id: i, kind: .issue, title: "t", coverURL: nil, series: nil, writers: [], characters: [], status: .read, rating: nil, updated: 1) }
 _ = await p.sync(); RealLibrary.shared.entries = [:]; _ = await p.sync(); check(RealLibrary.shared.entries.count == 40, "datos perdidos vuelven: \(RealLibrary.shared.entries.count)")
 // Otra cuenta
 Community.shared.homeUserID = "u2"; _ = await p.sync(); check(p.askOwner, "pregunta de quién es"); p.answerOwner(join: false); check(!p.isOn, "no: apagado")
 Community.shared.homeUserID = "u1"; p.turn(true); try? await Task.sleep(for: .milliseconds(200)); check(p.status == .done, "vuelve \(p.status)")
 try? await p.forget(); check(server.rows.isEmpty && !p.enabled, "borrar lo guardado")
 check(RealLibrary.shared.entries.count == 40, "lo del teléfono queda")
} }
