package com.comicunlimited.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

enum class ReadDirection(val label: String) { LTR("Izq → der"), RTL("Der → izq (manga)"), VERTICAL("Vertical") }
enum class PageFit(val label: String) { WHOLE("Entera"), WIDTH("Al ancho"), HEIGHT("Al alto") }

/** Opciones del lector (engranaje ⚙︎), guardadas en el teléfono. Mismas que en el iPhone. */
object ReaderPrefs {
    private val prefs get() = Settings.prefs

    var direction by mutableStateOf(ReadDirection.LTR); private set
    var fit by mutableStateOf(PageFit.WHOLE); private set
    var tapEdges by mutableStateOf(true); private set
    var twoPages by mutableStateOf(true); private set
    var smartZoom by mutableStateOf(true); private set
    var panelMode by mutableStateOf(false); private set
    var showPanels by mutableStateOf(false); private set
    var keepScreenOn by mutableStateOf(true); private set
    var night by mutableStateOf(false); private set
    var warmth by mutableStateOf(0.5f); private set
    var darkness by mutableStateOf(0.3f); private set
    var clock by mutableStateOf(true); private set
    /** "Página 5 de 22" en el lector de Marvel Comics. */
    var marvelPages by mutableStateOf(true); private set
    var brightnessOn by mutableStateOf(false); private set
    var brightness by mutableStateOf(0.5f); private set
    var cropBorders by mutableStateOf(false); private set
    var thumbnails by mutableStateOf(true); private set

    private var loaded = false

    fun load() {
        if (loaded) return
        loaded = true
        direction = ReadDirection.entries.firstOrNull { it.name == prefs.getString("reader.direction", null) } ?: ReadDirection.LTR
        fit = PageFit.entries.firstOrNull { it.name == prefs.getString("reader.fit", null) } ?: PageFit.WHOLE
        tapEdges = prefs.getBoolean("reader.tapEdges", true)
        twoPages = prefs.getBoolean("reader.twoPages", true)
        smartZoom = prefs.getBoolean("reader.smartZoom", true)
        panelMode = prefs.getBoolean("reader.panelMode", false)
        showPanels = prefs.getBoolean("reader.showPanels", false)
        keepScreenOn = prefs.getBoolean("reader.keepScreenOn", true)
        night = prefs.getBoolean("reader.night", false)
        warmth = prefs.getFloat("reader.warmth", 0.5f)
        darkness = prefs.getFloat("reader.darkness", 0.3f)
        clock = prefs.getBoolean("reader.clock", true)
        marvelPages = prefs.getBoolean("marvel.showPages", true)
        brightnessOn = prefs.getBoolean("reader.brightnessOn", false)
        brightness = prefs.getFloat("reader.brightness", 0.5f)
        cropBorders = prefs.getBoolean("reader.cropBorders", false)
        thumbnails = prefs.getBoolean("reader.thumbnails", true)
    }

    fun changeDirection(v: ReadDirection) { direction = v; prefs.edit().putString("reader.direction", v.name).apply() }
    fun changeFit(v: PageFit) { fit = v; prefs.edit().putString("reader.fit", v.name).apply() }
    fun changeTapEdges(v: Boolean) { tapEdges = v; prefs.edit().putBoolean("reader.tapEdges", v).apply() }
    fun changeTwoPages(v: Boolean) { twoPages = v; prefs.edit().putBoolean("reader.twoPages", v).apply() }
    fun changeSmartZoom(v: Boolean) { smartZoom = v; prefs.edit().putBoolean("reader.smartZoom", v).apply() }
    fun changePanelMode(v: Boolean) { panelMode = v; prefs.edit().putBoolean("reader.panelMode", v).apply() }
    fun changeShowPanels(v: Boolean) { showPanels = v; prefs.edit().putBoolean("reader.showPanels", v).apply() }
    fun changeKeepScreenOn(v: Boolean) { keepScreenOn = v; prefs.edit().putBoolean("reader.keepScreenOn", v).apply() }
    fun changeNight(v: Boolean) { night = v; prefs.edit().putBoolean("reader.night", v).apply() }
    fun changeWarmth(v: Float) { warmth = v; prefs.edit().putFloat("reader.warmth", v).apply() }
    fun changeDarkness(v: Float) { darkness = v; prefs.edit().putFloat("reader.darkness", v).apply() }
    fun changeCropBorders(v: Boolean) { cropBorders = v; prefs.edit().putBoolean("reader.cropBorders", v).apply() }
    fun changeThumbnails(v: Boolean) { thumbnails = v; prefs.edit().putBoolean("reader.thumbnails", v).apply() }
    fun changeMarvelPages(v: Boolean) { marvelPages = v; prefs.edit().putBoolean("marvel.showPages", v).apply() }
    fun changeClock(v: Boolean) { clock = v; prefs.edit().putBoolean("reader.clock", v).apply() }
    fun setBrightness(on: Boolean, value: Float = brightness) {
        brightnessOn = on
        brightness = value.coerceIn(0.02f, 1f)
        prefs.edit().putBoolean("reader.brightnessOn", on).putFloat("reader.brightness", brightness).apply()
    }

    // Cuánto tardás por página (para "~N min"), como `ReadingHistory.secondsPerPage` del iPhone.
    val secondsPerPage: Float
        get() {
            val pages = prefs.getInt("reader.statPages", 0)
            return if (pages < 5) 30f else (prefs.getFloat("reader.statSeconds", 0f) / pages).coerceIn(5f, 180f)
        }

    fun addPageTime(seconds: Float) {
        if (seconds < 1f) return
        prefs.edit()
            .putFloat("reader.statSeconds", prefs.getFloat("reader.statSeconds", 0f) + seconds.coerceAtMost(180f))
            .putInt("reader.statPages", prefs.getInt("reader.statPages", 0) + 1)
            .apply()
    }
}
