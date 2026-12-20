package com.comicunlimited.app

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.json.JSONObject

// Ajustes del lector por serie (dirección y tamaño) y manga de derecha a izquierda automático,
// como ReadingProfiles.swift del iPhone. Se guarda en la preferencia `reader.profiles`.

data class ReadingProfile(val name: String, val direction: ReadDirection, val fit: PageFit)

object ReadingProfiles {
    private val profiles = mutableStateMapOf<String, ReadingProfile>()
    private var loaded = false

    /** "Manga de derecha a izquierda automático" (prendido de entrada). */
    var autoManga by mutableStateOf(true)
        private set

    private val mangaPublishers = listOf(
        "viz", "kodansha", "yen press", "seven seas", "shueisha", "shogakukan", "square enix", "tokyopop", "vertical",
        "kadokawa", "hakusensha", "akita shoten", "futabasha", "j-novel", "denpa", "one peace", "ghost ship", "airship",
        "udon", "dark horse manga", "ize press",
    )

    fun load() {
        if (loaded) return
        loaded = true
        autoManga = Settings.prefs.getBoolean("reader.autoManga", true)
        runCatching {
            val o = JSONObject(Settings.prefs.getString("reader.profiles", null) ?: return)
            o.keys().forEach { k ->
                val p = o.getJSONObject(k)
                val direction = ReadDirection.entries.firstOrNull { it.name == p.optString("direction") } ?: return@forEach
                val fit = PageFit.entries.firstOrNull { it.name == p.optString("fit") } ?: PageFit.WHOLE
                profiles[k] = ReadingProfile(p.optString("name"), direction, fit)
            }
        }
    }

    private fun save() {
        val o = JSONObject()
        profiles.forEach { (k, p) -> o.put(k, JSONObject().put("name", p.name).put("direction", p.direction.name).put("fit", p.fit.name)) }
        Settings.prefs.edit().putString("reader.profiles", o.toString()).apply()
    }

    /** "cv:1234" si tiene ficha; si no, "nombre:batman" (sacado del nombre del archivo). */
    fun key(comic: LocalComic): String =
        comic.cvSeriesID?.let { "cv:$it" } ?: ("nombre:" + ComicVineMatcher.normalize(FileNameInfo(comic.title).series.ifBlank { comic.title }))

    fun seriesName(comic: LocalComic): String = comic.cvSeriesName ?: FileNameInfo(comic.title).series.ifBlank { comic.displayTitle }

    fun profile(comic: LocalComic): ReadingProfile? { load(); return profiles[key(comic)] }

    fun isManga(comic: LocalComic): Boolean {
        val publisher = comic.cvPublisher?.lowercase() ?: return false
        return mangaPublishers.any { publisher.contains(it) }
    }

    /** Manga automático para este cómic (sin ajustes propios de la serie). */
    fun mangaApplies(comic: LocalComic) = autoManga && profile(comic) == null && isManga(comic)

    fun direction(comic: LocalComic): ReadDirection {
        ReaderPrefs.load()
        profile(comic)?.let { return it.direction }
        if (mangaApplies(comic)) return ReadDirection.RTL
        return ReaderPrefs.direction
    }

    fun fit(comic: LocalComic): PageFit {
        ReaderPrefs.load()
        return profile(comic)?.fit ?: ReaderPrefs.fit
    }

    fun remember(comic: LocalComic, direction: ReadDirection = direction(comic), fit: PageFit = fit(comic)) {
        load()
        profiles[key(comic)] = ReadingProfile(seriesName(comic), direction, fit)
        save()
    }

    fun forget(key: String) { load(); profiles.remove(key); save() }
    fun forget(comic: LocalComic) = forget(key(comic))

    fun changeAutoManga(on: Boolean) {
        load()
        autoManga = on
        Settings.prefs.edit().putBoolean("reader.autoManga", on).apply()
    }

    val all: List<Pair<String, ReadingProfile>> get() { load(); return profiles.toList().sortedBy { it.second.name.lowercase() } }

    // Lo que se cambia en ⚙︎: si la serie tiene ajustes propios (o es manga automático), queda para la serie;
    // si no, para todos los cómics.
    fun changeDirection(comic: LocalComic, value: ReadDirection) {
        if (profile(comic) != null || mangaApplies(comic)) remember(comic, direction = value) else ReaderPrefs.changeDirection(value)
    }

    fun changeFit(comic: LocalComic, value: PageFit) {
        if (profile(comic) != null) remember(comic, fit = value) else ReaderPrefs.changeFit(value)
    }
}

/** Perfil → Configuración → Ajustes del lector por serie. */
@Composable
fun ReadingProfilesScreen() {
    val list = ReadingProfiles.all
    Page("Ajustes del lector por serie") {
        item {
            Column(Modifier.padding(top = 8.dp)) {
                SwitchLine("Manga de derecha a izquierda automático", ReadingProfiles.autoManga) { ReadingProfiles.changeAutoManga(it) }
                Text("Los cómics de editoriales de manga (Viz, Kodansha, Yen Press…) se leen de derecha a izquierda, salvo que la serie tenga ajustes propios.",
                     color = AppColors.ink2, style = MaterialTheme.typography.bodySmall)
            }
        }
        item { SectionTitle("Series con ajustes propios") }
        if (list.isEmpty()) item {
            Text("Todavía ninguna. En el lector, tocá ⚙︎ → \"Recordar para esta serie\" y la dirección y el tamaño de página quedan para todos sus números.",
                 color = AppColors.ink2, style = MaterialTheme.typography.bodyMedium)
        }
        items(list, key = { it.first }) { (key, p) ->
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(p.name, color = AppColors.ink, fontWeight = FontWeight.Bold)
                    Text("${p.direction.label} · ${p.fit.label}", color = AppColors.ink2, style = MaterialTheme.typography.bodySmall)
                }
                IconButton(onClick = { ReadingProfiles.forget(key) }) { Icon(Icons.Filled.Delete, "Borrar", tint = AppColors.ink2) }
            }
            Divider()
        }
    }
}

/** Fila para Perfil → Configuración. */
@Composable
fun ReadingProfilesRowSubtitle(): String {
    val n = ReadingProfiles.all.size
    return when (n) { 0 -> "Dirección y tamaño de página de cada serie"; 1 -> "1 serie"; else -> "$n series" }
}
