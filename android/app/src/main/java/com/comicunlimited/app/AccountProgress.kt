package com.comicunlimited.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.Normalizer
import kotlin.math.roundToInt

// Tu progreso guardado en tu cuenta (0.21), como AccountProgress.swift en el iPhone: entrás con tu cuenta en otro
// teléfono y está todo (lo leído, listas, puntajes, rutas, historial, por dónde ibas). Si usás dos, se junta.
// No se guardan los archivos de los cómics, ni las claves de Comic Vine y Metron, ni tu cuenta de Marvel Comics.
// Cada cosa es un ítem "parte/clave" con sus datos; las reglas para juntarlos están en ProgressMerge.kt.

/** De los datos de la app a los ítems de la cuenta y al revés (los mismos nombres que en el iPhone). */
object ProgressItems {
    @Suppress("UNCHECKED_CAST")
    val Any?.m: PMap get() = this as? PMap ?: emptyMap()
    val Any?.l: List<Any?> get() = this as? List<Any?> ?: emptyList()
    fun PMap.long(k: String) = (this[k] as? Number)?.toLong()
    fun PMap.int(k: String) = (this[k] as? Number)?.toInt()
    fun PMap.str(k: String) = this[k] as? String
    private fun PMap.yes(k: String) = this[k] == true
    private fun yes(v: Boolean) = if (v) true else null

    private fun ref(r: NamedRef) = listOf(r.id.toLong(), r.name)
    private fun ref(v: Any?): NamedRef? = v.l.let { a -> (a.getOrNull(0) as? Number)?.let { NamedRef(it.toInt(), a.getOrNull(1) as? String ?: "") } }

    // Tus listas, puntajes y comentarios

    fun entry(e: RealEntry): PMap = ProgressMerge.obj(
        "t" to e.title, "c" to e.coverURL, "s" to e.series?.let(::ref),
        "w" to e.writers.map(::ref).ifEmpty { null }, "h" to e.characters.map(::ref).ifEmpty { null },
        "st" to e.status?.raw, "r" to e.rating?.toLong(), "th" to e.thumbs?.toLong(), "u" to e.updated,
        "rv" to e.review, "rd" to e.reviewDate, "sp" to yes(e.spoiler),
        "pg" to e.pages?.map { ProgressMerge.obj("p" to it.page.toLong(), "n" to it.total.toLong(), "t" to it.note, "s" to yes(it.spoiler), "i" to it.image) },
        "f" to e.readDate, "m" to e.metronCollectionID?.toLong())

    fun entry(key: String, o: PMap): RealEntry? {
        val kind = EntryKind.entries.firstOrNull { it.raw == key.substringBefore('-') } ?: return null
        val id = key.substringAfter('-').toIntOrNull() ?: return null
        return RealEntry(
            id, kind, o.str("t") ?: "", o.str("c"), ref(o["s"]), o["w"].l.mapNotNull(::ref), o["h"].l.mapNotNull(::ref),
            ReadStatus.of(o.str("st")), o.int("r"), o.int("th"), o.long("u") ?: 0, o.str("rv"), o.long("rd"), o.int("m"), o.yes("sp"),
            o["pg"].l.mapNotNull { p -> p.m.int("p")?.let { PageRef(it, p.m.int("n") ?: 0, p.m.str("t"), p.m.yes("s"), p.m.str("i")) } }.ifEmpty { null },
            o.long("f"))
    }

    // Historial

    fun session(s: ReadingSession): PMap = ProgressMerge.obj(
        "c" to s.comicID, "t" to s.title, "s" to s.start, "e" to s.end, "d" to s.seconds.toLong(),
        "a" to s.fromPage.toLong(), "b" to maxOf(s.toPage, s.fromPage).toLong(), "n" to s.pages.toLong(), "f" to yes(s.finished),
        "v" to s.cvIssueID?.toLong(), "mv" to yes(s.marvel), "i" to s.cover)

    /** `local`: el archivo de este teléfono con esa ficha (cada teléfono les pone otro código). */
    fun session(id: String, o: PMap, local: (Int) -> String?): ReadingSession {
        val cv = o.int("v")
        val marvel = o.yes("mv")
        return ReadingSession(id, if (marvel && cv != null) ReadingHistory.marvelID(cv) else cv?.let(local) ?: o.str("c") ?: "", o.str("t") ?: "", cv,
                              o.long("s") ?: 0, o.long("e") ?: 0, o.int("d") ?: 0, o.int("a") ?: 0,
                              // Sin páginas (lo leído en Marvel antes de la 0.65.4): acá se anota con la última antes de la primera.
                              if (o.int("n") == 0) (o.int("a") ?: 0) - 1 else o.int("b") ?: 0,
                              o.yes("f"), marvel, o.str("i"))
    }

    // Por dónde ibas en cada archivo

    fun context(c: ReadContext) = listOf(c.kind.raw, c.id.toLong(), c.name)
    fun context(v: Any?): ReadContext? = v.l.let { a ->
        val kind = ReadContext.Kind.entries.firstOrNull { it.raw == a.getOrNull(0) } ?: return null
        ReadContext(kind, (a.getOrNull(1) as? Number)?.toInt() ?: return null, a.getOrNull(2) as? String ?: "")
    }

    /** La ficha de Comic Vine si la tiene; si no, el nombre del archivo y su cantidad de páginas. */
    fun key(c: LocalComic) = issue(c)?.let { "cv:$it" } ?: fileKey(c)
    private fun fileKey(c: LocalComic) = "f:${plain(c.title)}|${c.pageCount}"
    /** Su ficha; si acá no la tiene, la que encontró otro teléfono (así los dos lo guardan con el mismo código). */
    private fun issue(c: LocalComic) = c.cvIssueID ?: c.accountIssueID
    /** Los acentos de un nombre de archivo se pueden escribir de dos maneras: se usa siempre la misma. */
    private fun plain(title: String) = Normalizer.normalize(title, Normalizer.Form.NFC).lowercase().take(120)

    /** null = todavía no hay nada para recordar. */
    fun reading(c: LocalComic): PMap? {
        if (c.lastPage == null && !c.finished && c.lastOpened == null && c.bookmarks.isEmpty() && c.contents.isNullOrEmpty() && c.customTitle == null) return null
        return ProgressMerge.obj(
            "t" to c.title, "n" to c.pageCount.toLong(), "p" to c.lastPage?.toLong(), "f" to yes(c.finished), "o" to c.lastOpened,
            "h" to yes(c.hiddenFromRecent), "b" to c.bookmarks.map { it.toLong() }.ifEmpty { null },
            "nt" to c.pageNotes.mapKeys { it.key.toString() }.ifEmpty { null }, "x" to c.lastContext?.let(::context),
            "k" to c.contents?.map { listOf(it.cvID.toLong(), it.title, it.coverDate, it.cover, it.startPage?.toLong()) }?.ifEmpty { null },
            "v" to issue(c)?.toLong(), "ct" to c.customTitle)
    }

    /** ¿Ese ítem es de este archivo? (por su ficha, o por el nombre y las páginas) */
    fun matches(c: LocalComic, key: String, o: PMap): Boolean =
        key == key(c) || key == fileKey(c) || (c.cvIssueID != null && o.int("v") == c.cvIssueID) ||
            ((c.cvIssueID == null || o["v"] == null) && o.int("n") == c.pageCount && o.str("t")?.let(::plain) == plain(c.title))

    /** Se acuerda de la ficha que encontró otro teléfono, si acá no tiene. */
    fun linked(o: PMap, c: LocalComic) = if (c.cvIssueID == null && o.int("v") != null) c.copy(accountIssueID = o.int("v")) else c

    fun apply(o: PMap, c: LocalComic): LocalComic {
        val total = o.int("n") ?: c.pageCount
        val same = total == c.pageCount
        // Otra edición con otra cantidad de páginas: el mismo lugar, más o menos.
        fun place(p: Int) = (if (same || total <= 1) p else (p * (c.pageCount - 1f) / (total - 1)).roundToInt()).coerceIn(0, maxOf(c.pageCount - 1, 0))
        return linked(o, c).copy(
            lastPage = o.int("p")?.let(::place), finished = o.yes("f"), lastOpened = o.long("o"), hiddenFromRecent = o.yes("h"),
            bookmarks = if (same) o["b"].l.mapNotNull { (it as? Number)?.toInt() } else c.bookmarks,
            pageNotes = if (same) o["nt"].m.mapNotNull { (k, v) -> k.toIntOrNull()?.let { it to (v as? String ?: "") } }.toMap() else c.pageNotes,
            lastContext = context(o["x"]) ?: c.lastContext,
            contents = contents(o).ifEmpty { null } ?: c.contents, customTitle = o.str("ct") ?: c.customTitle)
    }

    private fun contents(o: PMap) = o["k"].l.mapNotNull { row ->
        val r = row.l
        (r.getOrNull(0) as? Number)?.let { ContainedIssue(it.toInt(), r.getOrNull(1) as? String ?: "", r.getOrNull(2) as? String, r.getOrNull(3) as? String, (r.getOrNull(4) as? Number)?.toInt()) }
    }

    /** Los números que cuentan como leídos si está terminado. */
    fun issues(o: PMap): List<Int> = if (!o.yes("f")) emptyList() else listOfNotNull(o.int("v")) + contents(o).map { it.cvID }

    // Lo que leés en Marvel Comics

    fun marvel(e: MarvelReading.Entry): PMap = ProgressMerge.obj(
        "s" to e.series, "n" to e.number, "y" to e.year?.toLong(), "c" to e.cover, "o" to e.lastOpened, "v" to e.volumeID?.toLong(),
        "x" to e.context?.let(::context), "p" to e.page?.toLong(), "t" to e.total?.toLong(), "a" to e.after?.toLong())

    fun marvel(id: Int, o: PMap) = MarvelReading.Entry(id, o.str("s") ?: "", o.str("n") ?: "", o.int("y"), o.str("c"), o.long("o") ?: 0,
                                                       o.int("v"), context(o["x"]), o.int("p"), o.int("t"), o.int("a"))

    // Mis listas

    fun list(l: CustomList): PMap {
        fun data(covers: Boolean) = ProgressMerge.obj("n" to l.name, "c" to l.created, "o" to l.origin, "i" to l.items.map {
            ProgressMerge.obj("id" to it.id, "c" to it.cvID?.toLong(), "l" to it.localID, "t" to it.title, "s" to it.series, "n" to it.number,
                              "y" to it.year, "v" to if (covers) it.cover else null)
        })
        // Una lista enorme va sin los links de las tapas (se vuelven a pedir a Comic Vine).
        return data(covers = l.items.size <= 1500)
    }

    fun list(id: Int, o: PMap) = CustomList(id, o.str("n") ?: "Mi lista", o["i"].l.mapNotNull { row ->
        val r = row.m
        r.str("id")?.let { ListItem(it, r.int("c"), r.str("l"), r.str("t") ?: "", r.str("s"), r.str("n"), r.str("y"), r.str("v")) }
    }, o.long("c") ?: 0, o.str("o"))

    // Favoritos

    fun favorite(f: FavoriteItem) = listOf(f.kind.raw, f.cvID.toLong(), f.name, f.image)
    fun favorite(v: Any?): FavoriteItem? = v.l.let { a ->
        val kind = FavoriteKind.entries.firstOrNull { it.raw == a.getOrNull(0) } ?: return null
        FavoriteItem(kind, (a.getOrNull(1) as? Number)?.toInt() ?: return null, a.getOrNull(2) as? String ?: "", a.getOrNull(3) as? String)
    }
}

object AccountProgress {
    enum class Status { IDLE, WORKING, DONE, FAILED, UNAVAILABLE }

    private const val ON_KEY = "account.saveProgress"
    private const val QUICK = 20_000L
    /** Pasar de página: se junta un rato para no mandar un pedido por página. */
    private const val SLOW = 90_000L

    var status by mutableStateOf(Status.IDLE); private set
    /** Cuándo se guardó por última vez (0 = nunca). */
    var savedAt by mutableStateOf(0L); private set
    var message by mutableStateOf<String?>(null); private set
    /** Lo de este teléfono es de otra cuenta: se pregunta antes de juntarlo. */
    var askOwner by mutableStateOf(false); private set
    var enabled by mutableStateOf(true); private set
    /** Números terminados en otro teléfono cuyo archivo no está en este. */
    var finishedElsewhere by mutableStateOf<Set<Int>>(emptySet()); private set

    private class State(var owner: String? = null, var epoch: String? = null, var rev: Long = 0, var base: ProgressMerge.Base = ProgressMerge.Base(),
                        val cleared: HashSet<String> = HashSet(), var savedAt: Long = 0)

    private var ready = false
    private var state = State()
    /** Por dónde ibas en cómics que todavía no están en este teléfono ("cv:123" → datos). */
    private val pending = HashMap<String, PMap>()
    private var generation = 0
    private var applying = false
    private var waiting: Job? = null
    private val lock = Mutex()
    private val stateFile get() = File(AppFiles.files, "progreso-cuenta.json")
    private val pendingFile get() = File(AppFiles.files, "progreso-pendiente.json")

    fun init() {
        if (ready) return
        enabled = Settings.prefs.getBoolean(ON_KEY, true)
        AppFiles.readJson(stateFile)?.let { o ->
            val base = ProgressMerge.Base()
            o.optJSONObject("sig")?.let { s -> s.keys().forEach { base.signatures[it] = s.getString(it) } }
            o.optJSONObject("full")?.let { s -> s.keys().forEach { k -> ProgressMerge.plain(s.get(k))?.let { base.full[k] = it } } }
            state = State(o.str("owner"), o.str("epoch"), o.optLong("rev"), base, savedAt = o.optLong("savedAt"))
            o.optJSONArray("cleared")?.let { a -> for (i in 0 until a.length()) state.cleared += a.getString(i) }
            savedAt = state.savedAt
        }
        AppFiles.readJson(pendingFile)?.let { o -> with(ProgressItems) { o.keys().forEach { pending[it] = ProgressMerge.plain(o.get(it)).m } } }
        pendingChanged(save = false)
        ready = true
    }

    private fun saveState() {
        val s = state
        AppFiles.writeJson(stateFile, JSONObject().apply {
            put("owner", s.owner ?: JSONObject.NULL); put("epoch", s.epoch ?: JSONObject.NULL); put("rev", s.rev); put("savedAt", s.savedAt)
            put("sig", JSONObject().apply { s.base.signatures.forEach { (k, v) -> put(k, v) } })
            put("full", ProgressMerge.json(s.base.full.toMap()))
            put("cleared", JSONArray(s.cleared.toList()))
        })
    }

    private fun pendingChanged(save: Boolean = true) {
        finishedElsewhere = pending.values.flatMap(ProgressItems::issues).toSet()
        if (save) AppFiles.writeJson(pendingFile, ProgressMerge.json(pending.toMap()) as JSONObject)
    }

    // MARK: Lo que avisan las demás partes de la app

    /** Cambió algo tuyo: se guarda en la cuenta un ratito después. */
    fun changed(slow: Boolean = false) {
        generation++
        if (!ready || applying || !isOn) return
        if (waiting?.isActive == true) return
        waiting = AppFiles.scope.launch {
            delay(if (slow) SLOW else QUICK)
            waiting = null
            sync()
        }
    }

    /** Vaciaste una parte a propósito (por ejemplo, el historial): también se vacía en la cuenta. */
    fun cleared(part: String) {
        if (!ready) return
        state.cleared += part
        saveState()
    }

    /** Un archivo nuevo (o recién unido a su ficha): si ya lo habías leído, sigue donde quedaste. */
    fun claim(comicID: String) {
        if (!ready || pending.isEmpty()) return
        val comic = Library.comic(comicID) ?: return
        val found = pending.filter { (k, o) -> ProgressItems.matches(comic, k, o) }.ifEmpty { return }
        val best = with(ProgressItems) { found.values.maxByOrNull { it.long("o") ?: 0 } } ?: return
        found.keys.forEach(pending::remove)
        // Si ya lo habías abierto acá después, queda lo de acá.
        val newer = (with(ProgressItems) { best.long("o") } ?: 0) >= (comic.lastOpened ?: 0)
        quietly { Library.restoreReading(mapOf(comicID to { c -> if (newer) ProgressItems.apply(best, c) else ProgressItems.linked(best, c) })) }
        pendingChanged()
        changed()
    }

    /** Vas a borrar un archivo: por dónde ibas queda guardado, por si lo volvés a importar. */
    fun keep(comic: LocalComic) {
        if (!ready) return
        pending[ProgressItems.key(comic)] = ProgressItems.reading(comic) ?: return
        pendingChanged()
    }

    private fun quietly(work: () -> Unit) {
        val before = applying
        applying = true
        try { work() } finally { applying = before }
    }

    // MARK: Prender, apagar y de quién es

    val isOn get() = enabled && Community.homeUserID != null
    /** Recién entraste y todavía no se bajó lo tuyo: no conviene mandar a tus amigos los números de un teléfono vacío. */
    val holdsSharing: Boolean get() {
        val me = Community.homeUserID
        if (!ready || me == null || !Community.isHome || status == Status.UNAVAILABLE) return false
        // Apagado: solo se frena si lo de este teléfono es de otra cuenta (respondiste "No").
        return if (enabled) state.owner != me else state.owner != null && state.owner != me
    }

    fun turn(on: Boolean) {
        enabled = on
        message = null
        askOwner = false
        Settings.prefs.edit().putBoolean(ON_KEY, on).apply()
        if (on) AppFiles.scope.launch { sync() } else status = Status.IDLE
    }

    /** "Sumar lo de este teléfono a esta cuenta" / "No guardar nada". */
    fun answerOwner(join: Boolean) {
        askOwner = false
        if (join) {
            state = State()
            saveState()
            turn(true)
        } else turn(false)
    }

    /** Borra lo guardado en la cuenta (lo del teléfono queda) y deja de guardar. */
    suspend fun forget() = lock.withLock {
        Community.homeRPC("forget_progress", JSONObject())
        turn(false)
        state = State()
        savedAt = 0
        saveState()
    }

    /** Borraste la cuenta: lo del teléfono queda y no es de nadie. */
    fun accountDeleted() {
        state = State()
        savedAt = 0
        status = Status.IDLE
        saveState()
    }

    // MARK: Guardar y traer

    private class NoProgress : Exception()

    /** Junta lo de este teléfono con lo guardado en la cuenta. Devuelve si quedó todo al día. */
    suspend fun sync(): Boolean = lock.withLock {
        val user = Community.homeUserID
        if (!ready || !enabled || user == null) return@withLock false
        if (state.owner != null && state.owner != user) { askOwner = true; return@withLock false }
        status = Status.WORKING
        try {
            withContext(Dispatchers.Main) { run(user) }
            state.savedAt = System.currentTimeMillis()
            savedAt = state.savedAt
            message = null
            status = Status.DONE
            withContext(Dispatchers.IO) { saveState() }
            true
        } catch (e: CancellationException) {
            status = Status.IDLE
            throw e
        } catch (e: NoProgress) {
            status = Status.IDLE
            state = State(owner = user)
            saveState()
            turn(false)
            message = "Borraste lo guardado en tu cuenta desde otro teléfono, así que este dejó de guardar. Si querés guardar de nuevo, prendelo."
            false
        } catch (e: CommunityException) {
            // La base de datos todavía no tiene esta función (falta pegar el texto nuevo).
            if (e.code == 404) status = Status.UNAVAILABLE
            else {
                status = Status.FAILED
                message = Community.explain(e)
            }
            false
        } catch (e: Exception) {
            status = Status.FAILED
            message = "No se pudo guardar. Se prueba de nuevo solo."
            false
        }
    }

    private suspend fun run(user: String) {
        var tries = 0
        while (true) {
            if (Community.homeUserID != user) throw CommunityException("Se cerró la sesión.")
            val found = pull()
            settle(found.items, user)
            // Recién ahora se anota hasta dónde se bajó: si algo se corta antes, se vuelve a bajar.
            state.epoch = found.epoch
            state.rev = found.rev
            if (push()) return
            // Otro teléfono guardó algo en el medio: se baja eso y se sigue.
            if (++tries >= 5) throw CommunityException("Hay otro teléfono guardando a la vez. Se prueba de nuevo en un rato.")
        }
    }

    private class Found(val items: Map<String, Any?>, val epoch: String, val rev: Long)

    private suspend fun pull(): Found {
        val remote = LinkedHashMap<String, Any?>()
        var since = state.rev
        while (true) {
            val text = Community.homeRPC("pull_progress", JSONObject().put("since", since))
            val (o, rows) = withContext(Dispatchers.Default) {
                val o = JSONObject(text)
                val a = o.getJSONArray("rows")
                o to (0 until a.length()).map { i ->
                    val r = a.getJSONArray(i)
                    "${r.getString(0)}/${r.getString(1)}" to ProgressMerge.plain(r.opt(2))
                }
            }
            val epoch = o.getString("epoch")
            if (state.epoch != null && state.epoch != epoch) throw NoProgress()
            remote.putAll(rows)
            since = o.getLong("rev")
            if (!o.getBoolean("more")) return Found(remote, epoch, since)
        }
    }

    /** Junta lo que llegó con lo de acá. Si tocás algo mientras tanto, se hace de nuevo con lo último. */
    private suspend fun settle(remote: Map<String, Any?>, user: String) {
        while (true) {
            val at = generation
            val local = export()
            val base = state.base
            val plan = withContext(Dispatchers.Default) { ProgressMerge.plan(local, remote, base) }
            if (at != generation) continue
            if (plan.apply.isNotEmpty()) quietly { restore(plan.apply) }
            ProgressMerge.absorb(plan, remote, if (plan.apply.isEmpty()) local else export(), base)
            state.owner = user
            return
        }
    }

    /** Sube lo que cambió. false = otro teléfono guardó algo en el medio. */
    private suspend fun push(): Boolean {
        val local = export()
        val base = state.base
        val cleared = state.cleared.toSet()
        val changes = withContext(Dispatchers.Default) { ProgressMerge.changes(local, base, cleared) }
        if (changes.lost.isNotEmpty()) {
            // El teléfono perdió esos datos (no los borraste vos): se traen de la cuenta otra vez.
            base.signatures.keys.filter { ProgressMerge.part(it) in changes.lost }.forEach { base.set(it, null) }
            state.rev = 0
            return false
        }
        val rows = changes.push.entries.toList()
        var at = 0
        while (at < rows.size) {
            val chunk = JSONArray()
            val sent = ArrayList<Pair<String, Any?>>()
            var size = 0
            withContext(Dispatchers.Default) {
                while (at < rows.size && sent.size < 500 && size < 1_500_000) {
                    val (key, value) = rows[at++]
                    val row = JSONArray().put(ProgressMerge.part(key)).put(ProgressMerge.item(key)).put(ProgressMerge.json(value))
                    val bytes = row.toString().length
                    if (bytes > 250_000 && row.toString().toByteArray().size > 590_000) continue // demasiado grande: queda solo en el teléfono
                    chunk.put(row)
                    sent += key to value
                    size += bytes
                }
            }
            if (sent.isEmpty()) continue
            val rev = Community.homeRPC("push_progress", JSONObject().put("since", state.rev).put("changes", chunk)).trim().toLong()
            if (rev < 0) return false
            state.rev = rev
            sent.forEach { (k, v) -> base.set(k, v) }
        }
        state.cleared.removeAll(cleared)
        return true
    }

    // MARK: Este teléfono → ítems

    private fun export(): Map<String, Any> {
        val out = HashMap<String, Any>()
        RealLibrary.entries.values.forEach { out["lib/${it.key}"] = ProgressItems.entry(it) }
        ReadingHistory.load()
        ReadingHistory.sessions.forEach { out["hist/${it.id.lowercase()}"] = ProgressItems.session(it) }
        pending.forEach { (k, v) -> out["read/$k"] = v }
        Library.comics.sortedBy { it.lastOpened ?: 0 }.forEach { c -> ProgressItems.reading(c)?.let { out["read/${ProgressItems.key(c)}"] = it } }
        MarvelReading.load()
        MarvelReading.entries.values.forEach { out["marvel/${it.id}"] = ProgressItems.marvel(it) }
        CustomListStore.load()
        CustomListStore.lists.forEach { out["lists/${it.id}"] = ProgressItems.list(it) }
        (GuideProgress.export() + RouteAdditions.export()).forEach { (k, v) -> out["guide/$k"] = v }
        MarvelLinks.load()
        if (MarvelLinks.ids.isNotEmpty()) out["prefs/links"] = MarvelLinks.ids.entries.associate { it.key.toString() to it.value.toLong() }
        ProfileFavorites.load()
        if (ProfileFavorites.items.isNotEmpty()) out["prefs/favorites"] = ProfileFavorites.items.map(ProgressItems::favorite)
        FeaturedMedal.load()
        FeaturedMedal.id?.let { out["prefs/medal"] = it }
        ReadingGoal.saved().forEach { (year, goal) -> out["prefs/goal:$year"] = goal.toLong() }
        return out
    }

    // MARK: Ítems → este teléfono

    private fun restore(changes: Map<String, Any?>) = with(ProgressItems) {
        fun part(name: String): Map<String, Any?> = changes.filterKeys { ProgressMerge.part(it) == name }.mapKeys { ProgressMerge.item(it.key) }
        fun Map<String, Any?>.gone() = filterValues { it == null }.keys
        fun <T> Map<String, Any?>.found(make: (String, PMap) -> T?): List<T> = mapNotNull { (k, v) -> if (v == null) null else make(k, v.m) }

        part("lib").ifEmpty { null }?.let { p -> RealLibrary.restore(p.found(::entry), p.gone()) }
        part("hist").ifEmpty { null }?.let { p ->
            ReadingHistory.restore(p.found { id, o -> session(id, o) { Library.byIssue(it)?.id } }, p.gone())
        }
        part("read").ifEmpty { null }?.let(::restoreReading)
        part("marvel").ifEmpty { null }?.let { p ->
            MarvelReading.restore(p.found { k, o -> k.toIntOrNull()?.let { marvel(it, o) } }, p.gone().mapNotNull { it.toIntOrNull() }.toSet())
        }
        part("lists").ifEmpty { null }?.let { p ->
            CustomListStore.restore(p.found { k, o -> k.toIntOrNull()?.let { list(it, o) } }, p.gone().mapNotNull { it.toIntOrNull() }.toSet())
        }
        val guide = part("guide")
        guide.filterKeys { !it.startsWith("add:") }.ifEmpty { null }?.let(GuideProgress::restore)
        guide.filterKeys { it.startsWith("add:") }.ifEmpty { null }?.let(RouteAdditions::restore)
        part("prefs").forEach { (k, v) ->
            when {
                k == "links" -> MarvelLinks.restore(v.m.mapNotNull { (cv, id) -> cv.toIntOrNull()?.let { c -> (id as? Number)?.let { c to it.toInt() } } }.toMap())
                k == "favorites" -> ProfileFavorites.restore(v.l.mapNotNull(::favorite))
                k == "medal" -> FeaturedMedal.restore(v as? String)
                k.startsWith("goal:") -> k.removePrefix("goal:").toIntOrNull()?.let { ReadingGoal.set((v as? Number)?.toInt() ?: 0, it) }
            }
        }
    }

    /** Por dónde ibas: a los archivos que están en este teléfono; lo demás espera a que los importes. */
    private fun restoreReading(items: Map<String, Any?>) = with(ProgressItems) {
        val updates = HashMap<String, (LocalComic) -> LocalComic>()
        val byKey = Library.comics.sortedBy { it.lastOpened ?: 0 }.associateBy(::key)
        // De lo más nuevo a lo más viejo: si el mismo cómic está guardado de dos formas (con ficha y sin ficha), gana lo último que leíste.
        items.entries.sortedByDescending { (_, v) -> v?.m?.long("o") ?: 0 }.forEach { (key, value) ->
            pending.remove(key)
            // Borrado en otro teléfono: acá el archivo queda como está.
            val o = (value ?: return@forEach).m
            val exact = byKey[key]
            val comic = exact ?: Library.comics.firstOrNull { matches(it, key, o) }
            when {
                comic == null -> pending[key] = o
                comic.id in updates -> updates.getValue(comic.id).let { newest -> updates[comic.id] = { c -> linked(o, newest(c)) } }
                exact != null || (o.long("o") ?: 0) > (comic.lastOpened ?: 0) -> updates[comic.id] = { c -> apply(o, c) }
                else -> updates[comic.id] = { c -> linked(o, c) }
            }
        }
        Library.restoreReading(updates)
        pendingChanged()
    }
}
