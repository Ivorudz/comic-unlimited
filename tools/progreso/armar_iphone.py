# Arma un programa de prueba para Linux con el código de verdad del iPhone (AccountProgress.swift) y piezas de mentira alrededor.
import re, sys
R, OUT = 'ComicUnlimited/', sys.argv[1] + '/'
def grab(f,start):
    t=open(R+f).read(); i=t.index(start); j=t.index('{',i); d=0
    for k in range(j,len(t)):
        d+= t[k]=='{'; d-= t[k]=='}'
        if d==0: return '\n'+t[i:k+1]+'\n'
def clean(s): # saca lo de pantalla
    s=re.sub(r'\n\s+@MainActor\s*\n\s+var progressText.*?\n        }\n','\n',s,flags=re.S)
    return re.sub(r'\n\s+var query: MarvelQuery \{.*?\n        }\n','\n',s,flags=re.S)
o=['import Foundation\nimport Observation\n']
for f,s in [('RealLibrary.swift','struct PageRef'),('ReadingHistory.swift','struct ReadingSession'),('CustomLists.swift','struct CustomList:'),('TPB.swift','struct ContainedIssue'),('RouteGaps.swift','struct AddedIssue')]: o.append(grab(f,s))
o.append(re.sub(r'\n    /// El contexto de una ruta.*','\n}',grab('ReadingContext.swift','struct ReadContext'),flags=re.S))
o.append(re.sub(r'\n    /// Un cómic de tu Biblioteca.*','\n}',grab('CustomLists.swift','struct ListItem'),flags=re.S))
o.append(re.sub(r'\n    var readState: ReadState.*','\n}',grab('LocalLibrary.swift','struct LocalComic'),flags=re.S).replace('[ArcRef]','[String]'))
o.append('struct FavoriteItem: Codable, Hashable { enum Kind: String, Codable { case series, person, character }\n var kind: Kind; var cvID: Int; var name: String; var image: String? }')
e=grab('RealLibrary.swift','    struct Entry'); e=e[:e.index('        /// Cuánto pesa')]+'}'
o.append('@MainActor @Observable final class RealLibrary { static let shared = RealLibrary(); var entries: [String: Entry] = [:]\n'+grab('RealLibrary.swift','    enum Status')+grab('RealLibrary.swift','    enum Kind')+grab('RealLibrary.swift','    struct Ref')+e+'\nfunc persist(){}\n'+grab('RealLibrary.swift','    func restore(')+'}')
o.append('@MainActor @Observable final class MarvelReading { static let shared = MarvelReading(); var entries: [Int: Entry] = [:]\n'+clean(grab('MarvelWeb.swift','    struct Entry: Codable, Identifiable, Hashable'))+'\nfunc save(){}\n func restore(_ put: [Entry], drop: Set<Int>) { drop.forEach { entries[$0] = nil }; put.forEach { entries[$0.id] = $0 } } }')
o.append('@MainActor final class MarvelLinks { static let shared = MarvelLinks(); var ids: [Int: Int] = [:]; func restore(_ a: [Int: Int]) { ids = a } }')
o.append('@MainActor final class LocalLibrary { static let shared = LocalLibrary(); var items: [LocalComic] = []; func item(_ id: String) -> LocalComic? { items.first { $0.id == id } }\nfunc saveIndex(){}\n'+grab('LocalLibrary.swift','    func restoreReading(')+'}')
o.append('@MainActor final class ReadingHistory { static let shared = ReadingHistory(); var sessions: [ReadingSession] = []; static let limit = 3000; func save(){}\n'+grab('ReadingHistory.swift','    func restore(')+'}')
o.append('@MainActor final class CustomListStore { static let shared = CustomListStore(); var lists: [CustomList] = []; func save(){}\n'+grab('CustomLists.swift','    func restore(')+'}')
o.append('@MainActor final class ProfileFavorites { static let shared = ProfileFavorites(); var items: [FavoriteItem] = []; static let limit = 4; func save(){}\n'+grab('ProfileStats.swift','    func restore(_ list: [FavoriteItem]')+'}')
o.append('@MainActor final class FeaturedMedal { static let shared = FeaturedMedal(); var id: String?; func restore(_ n: String?) { id = n } }')
o.append('@MainActor enum ReadingGoal { static var all: [Int: Int] = [:]; static var saved: [Int: Int] { all.filter { $0.value > 0 } }; static func set(_ v: Int, year: Int) { all[year] = v } }')
g=grab('GuideData.swift','final class GuideProgress'); 
saved=grab('GuideData.swift','    private struct Saved') if '    private struct Saved' in g else grab('GuideData.swift','    struct Saved')
o.append('struct RI { var cvID: Int }; struct RD { var items: [RI] }; enum GuideRoutesStore { static func plainRoute(_ id: String) -> RD? { nil } }; enum RouteStories { static var revisions: [String: Int] { [:] } }')
o.append('@MainActor final class GuideProgress { static let shared = GuideProgress(); func save(){}; func moveStarts(){}\n'+saved.replace('private struct','struct')+'\nvar saved = Saved()\n'+grab('GuideData.swift','    func export()')+grab('GuideData.swift','    func restore(_ items')+'}')
o.append('@MainActor final class RouteAdditions { static let shared = RouteAdditions(); var saved: [String: [AddedIssue]] = [:]; func changed(){}\n'+grab('RouteGaps.swift','    func export()')+grab('RouteGaps.swift','    func restore(')+'}')
o.append('''struct UIBackgroundTaskIdentifier: Equatable { static let invalid = UIBackgroundTaskIdentifier() }
@MainActor final class UIApplication { static let shared = UIApplication(); func beginBackgroundTask(_ f: @escaping () -> Void) -> UIBackgroundTaskIdentifier { .invalid }; func endBackgroundTask(_ i: UIBackgroundTaskIdentifier) {} }
enum CommunityError: LocalizedError { case server(String); var errorDescription: String? { if case .server(let s) = self { return s }; return nil } }
@MainActor final class Community { static let shared = Community(); var homeUserID: String? = "u1"; var isHome = true
 var server = FakeServer()
 func homeRPC(_ n: String, _ b: Data) async throws -> Data { try server.call(n, b) }
 nonisolated static func isMissing(_ e: Error) -> Bool { false }
 nonisolated static func explain(_ e: Error) -> String { e.localizedDescription } }''')
open(OUT + 'Models.swift','w').write('\n'.join(o))
open(OUT + 'Progress.swift','w').write(open(R+'AccountProgress.swift').read().replace('import UIKit\n','').replace('private func export()','func export()'))
open(OUT + 'Merge.swift','w').write(open(R+'ProgressMerge.swift').read())
