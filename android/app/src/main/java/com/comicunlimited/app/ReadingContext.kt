package com.comicunlimited.app

import org.json.JSONObject

// Desde qué arco, serie, lista o ruta abriste cada cómic, y cuál es el siguiente
// (como ReadingContext.swift en el iPhone). Lo usa "Siguiente número" al terminar.

data class ReadContext(val kind: Kind, val id: Int, val name: String) {
    enum class Kind(val raw: String) { SERIES("series"), ARC("arc"), LIST("list"), ROUTE("route") }

    val label get() = when (kind) {
        Kind.ARC -> "Arco: $name"
        Kind.SERIES -> "Serie: $name"
        Kind.LIST -> "Lista: $name"
        Kind.ROUTE -> "Ruta: $name"
    }

    fun toJson(): JSONObject = JSONObject().put("kind", kind.raw).put("id", id).put("name", name)

    companion object {
        fun fromJson(o: JSONObject?): ReadContext? {
            o ?: return null
            val kind = Kind.entries.firstOrNull { it.raw == o.optString("kind") } ?: return null
            return ReadContext(kind, o.optInt("id"), o.optString("name"))
        }

        /** El contexto de una ruta: su posición en `RouteInfo.all`. */
        fun route(routeID: String, title: String): ReadContext? {
            val index = RouteInfo.all.indexOfFirst { it.id == routeID }
            return if (index < 0) null else ReadContext(Kind.ROUTE, index, title)
        }
    }
}

/** Lo último que se está mirando (arco, serie, lista o ruta): lo que abras desde ahí lo recuerda. */
object BrowsingContext {
    var current: ReadContext? = null
}

object NextIssue {
    private fun routeData(context: ReadContext) =
        RouteInfo.all.getOrNull(context.id)?.let { GuideRoutesStore.route(it.id) }

    fun belongs(comic: LocalComic, context: ReadContext): Boolean = when (context.kind) {
        ReadContext.Kind.SERIES -> comic.cvSeriesID == context.id
        ReadContext.Kind.ARC -> {
            val cv = comic.cvIssueID
            cv != null && (ArcIssues.issues(context.id)?.contains(cv) == true ||
                           ReadingOrderStore.order(context.id)?.items?.any { it.cvID == cv } == true)
        }
        ReadContext.Kind.LIST -> CustomListStore.list(context.id)?.items?.any { CustomListStore.isIn(comic, it) } == true
        ReadContext.Kind.ROUTE -> {
            val cv = comic.cvIssueID
            cv != null && routeData(context)?.items?.any { it.cvID == cv } == true
        }
    }

    /** Lo que viene después de un cómic tuyo: los que ya leíste (se pueden saltear) y el primero sin leer. */
    data class UpNext(val skipped: List<LocalComic>, val next: LocalComic?, val label: String) {
        val notice get() = skipped.map { c -> SkippedIssue(RereadPlan.keys(c).first(), c.displayTitle, dateOf(c)) }
        /** Todo lo que hay que marcar para volver a leerlos (un TPB trae varios números). */
        val again get() = skipped.flatMap { c -> RereadPlan.keys(c).map { SkippedIssue(it, c.displayTitle, null) } }
        private fun dateOf(c: LocalComic) =
            RereadPlan.keys(c).mapNotNull { k -> k.removePrefix("cv:").toIntOrNull()?.let(RereadPlan::readDate) }.maxOrNull()
                ?: c.lastOpened
    }

    fun upNext(comic: LocalComic): UpNext? {
        val read = GuideProgress.readSet()
        val again = RereadPlan.keys
        val skipped = ArrayList<LocalComic>()
        var from = comic
        var label = ""
        val seen = hashSetOf(comic.id)
        while (true) {
            val (next, text) = after(from.copy(lastContext = comic.lastContext)) ?: return if (skipped.isEmpty()) null else UpNext(skipped, null, label)
            label = text
            // Un TPB puede volver a aparecer más adelante: no se da vueltas.
            if (!seen.add(next.id)) return if (skipped.isEmpty()) UpNext(skipped, next, label) else UpNext(skipped, null, label)
            if (!alreadyRead(next, read, again)) return UpNext(skipped, next, label)
            skipped += next
            from = next
        }
    }

    /** ¿Ya lo leíste entero? Si lo estás leyendo ahora o elegiste volver a leerlo, no cuenta. */
    private fun alreadyRead(c: LocalComic, read: Set<Int>, again: Set<String>): Boolean {
        if (RereadPlan.keys(c).any { it in again }) return false
        if (c.finished) return true
        if (c.reading) return false
        val ids = listOfNotNull(c.cvIssueID).ifEmpty { c.contents.orEmpty().map { it.cvID } }
        return ids.isNotEmpty() && ids.all { it in read }
    }

    /** El siguiente cómic tuyo y el texto del botón ("Siguiente en …"). */
    fun after(comic: LocalComic): Pair<LocalComic, String>? {
        val context = comic.lastContext
        if (context != null) {
            val found = when (context.kind) {
                ReadContext.Kind.ARC -> inArc(comic, context.id)
                ReadContext.Kind.LIST -> inList(comic, context.id)
                ReadContext.Kind.ROUTE -> inRoute(comic, context)
                ReadContext.Kind.SERIES -> null
            }
            if (found != null) {
                return found to if (context.kind == ReadContext.Kind.ROUTE) "Siguiente en la ruta ${context.name}" else "Siguiente en ${context.name}"
            }
        }
        val series = comic.cvSeriesID ?: return null
        val mine = number(comic) ?: return null
        val next = Library.comics.filter { it.cvSeriesID == series && it.id != comic.id }
            .mapNotNull { c -> number(c)?.let { c to it } }
            .filter { it.second > mine }
            .minByOrNull { it.second }?.first ?: return null
        return next to "Siguiente en ${comic.cvSeriesName ?: "la serie"}"
    }

    private fun number(c: LocalComic) = c.cvIssueNumber?.replace(Regex("[^0-9.]"), "")?.toDoubleOrNull()

    private fun nextAmong(comic: LocalComic, ids: List<Int>): LocalComic? {
        val cv = comic.cvIssueID ?: return null
        val direct = Library.comicsByIssue
        val position = ids.lastIndexOf(cv)
        if (position < 0) return null
        for (id in ids.drop(position + 1)) {
            direct[id]?.let { if (it.id != comic.id) return it }
        }
        return null
    }

    private fun inRoute(comic: LocalComic, context: ReadContext): LocalComic? {
        val route = routeData(context) ?: return null
        val path = GuideProgress.path(route.id)
        val parts = GuideProgress.parts(route.id)
        return nextAmong(comic, route.items.filter { GuideRoutesStore.follows(it, path, parts) || it.cvID == comic.cvIssueID }.map { it.cvID })
    }

    private fun inList(comic: LocalComic, listID: Int): LocalComic? {
        val list = CustomListStore.list(listID) ?: return null
        val position = list.items.indexOfLast { CustomListStore.isIn(comic, it) }
        if (position < 0) return null
        for (item in list.items.drop(position + 1)) {
            CustomListStore.owned(item)?.let { if (it.id != comic.id) return it }
        }
        return null
    }

    private fun inArc(comic: LocalComic, arcID: Int): LocalComic? {
        val ids = if (ReadingOrderStore.usesOrder(arcID)) ReadingOrderStore.order(arcID)?.items?.mapNotNull { it.cvID }
                  else ArcIssues.issues(arcID)
        return nextAmong(comic, ids ?: return null)
    }
}
