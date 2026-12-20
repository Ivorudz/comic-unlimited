package com.comicunlimited.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.google.android.gms.tasks.Task
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

// Traducción automática de los textos de Comic Vine (como en el iPhone, que usa el traductor de Apple).
// En Android se usa ML Kit de Google: traduce en el teléfono; la primera vez baja el idioma elegido (unos 30 MB).
// Mismas claves que el iPhone: `settings.translate` (prendido de entrada) y `settings.language` ("es").

object TranslationSettings {
    val languages = listOf(
        "es" to "Español", "pt" to "Portugués", "it" to "Italiano", "fr" to "Francés", "de" to "Alemán", "en" to "Inglés (sin traducir)",
    )

    var enabled by mutableStateOf(true); private set
    var language by mutableStateOf("es"); private set
    private var loaded = false

    fun load() {
        if (loaded) return
        loaded = true
        enabled = Settings.prefs.getBoolean("settings.translate", true)
        language = Settings.prefs.getString("settings.language", "es") ?: "es"
    }

    fun changeEnabled(v: Boolean) { load(); enabled = v; Settings.prefs.edit().putBoolean("settings.translate", v).apply() }
    fun changeLanguage(v: String) { load(); language = v; Settings.prefs.edit().putString("settings.language", v).apply() }

    val wantsTranslation get() = run { load(); enabled && language != "en" }
}

object AutoTranslator {
    private val memory = HashMap<String, String>()
    private var translator: Translator? = null
    private var translatorLanguage: String? = null
    private val lock = Mutex()
    /** Mientras baja el idioma la primera vez. */
    var downloading by mutableStateOf(false); private set

    private suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { cont ->
        addOnSuccessListener { cont.resume(it) }
        addOnFailureListener { cont.resumeWithException(it) }
        addOnCanceledListener { cont.cancel() }
    }

    private suspend fun client(language: String): Translator = lock.withLock {
        translator?.takeIf { translatorLanguage == language }?.let { return it }
        translator?.close()
        val target = TranslateLanguage.fromLanguageTag(language) ?: TranslateLanguage.SPANISH
        val t = Translation.getClient(TranslatorOptions.Builder()
            .setSourceLanguage(TranslateLanguage.ENGLISH).setTargetLanguage(target).build())
        downloading = true
        try {
            t.downloadModelIfNeeded(DownloadConditions.Builder().build()).await()
        } finally {
            downloading = false
        }
        translator = t
        translatorLanguage = language
        t
    }

    /** Traduce del inglés al idioma elegido, de a párrafos. null si no se pudo (se muestra el original). */
    suspend fun translate(text: String, language: String = TranslationSettings.language): String? {
        if (text.isBlank()) return text
        val key = "$language|$text"
        memory[key]?.let { return it }
        return runCatching {
            val t = client(language)
            val parts = mutableListOf<String>()
            for (line in text.split("\n")) parts += if (line.isBlank()) line else t.translate(line).await()
            val result = parts.joinToString("\n")
            if (memory.size > 300) memory.clear()
            memory[key] = result
            result
        }.getOrNull()
    }
}
