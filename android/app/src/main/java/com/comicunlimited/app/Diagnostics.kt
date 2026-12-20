package com.comicunlimited.app

import android.util.Base64
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

// "Revisar conexión" (Perfil → Configuración), como Diagnostics.swift del iPhone: hace algunas consultas de prueba
// a Metron y a Comic Vine y arma un texto para copiar. La clave y la contraseña nunca aparecen en el texto.

object Diagnostics {
    private fun probe(title: String, url: String, shownURL: String, auth: String?, summarize: (JSONObject) -> List<String>): String {
        val out = mutableListOf("", title, "Pedido: $shownURL")
        val start = System.currentTimeMillis()
        fun elapsed() = String.format(java.util.Locale.US, "%.1f s", (System.currentTimeMillis() - start) / 1000f)
        try {
            val (code, body) = Api.get(url, auth)
            out += "Código HTTP: $code (tardó ${elapsed()})"
            val json = runCatching { JSONObject(body) }.getOrNull()
            if (json != null) out += summarize(json)
            else out += "Respuesta (no es JSON): " + body.take(160).replace("\n", " ")
        } catch (e: Exception) {
            out += "Error de conexión: ${e.message ?: e.javaClass.simpleName} [tardó ${elapsed()}]"
        }
        return out.joinToString("\n")
    }

    private fun query(params: Map<String, String>) = params.toSortedMap().entries.joinToString("&") { "${it.key}=${Api.encode(it.value)}" }

    private fun metron(title: String, path: String, params: Map<String, String>): String {
        val url = "https://metron.cloud/api/$path" + if (params.isEmpty()) "" else "?" + query(params)
        val login = Base64.encodeToString("${Settings.metronUser}:${Settings.metronPassword}".toByteArray(), Base64.NO_WRAP)
        return probe(title, url, url, "Basic $login") { json ->
            val out = mutableListOf<String>()
            if (json.has("count")) out += "Total: ${json.opt("count")}"
            json.optJSONArray("results")?.let { a ->
                for (i in 0 until minOf(3, a.length())) {
                    val item = a.optJSONObject(i) ?: continue
                    out += "- ${item.opt("issue") ?: item.opt("name") ?: "?"} | salida: ${item.optString("store_date", "-")}"
                }
            }
            if (json.has("detail")) out += "Mensaje: ${json.opt("detail")}"
            out
        }
    }

    private fun comicVine(title: String, params: Map<String, String>): String {
        val items = mapOf("format" to "json") + params
        val shown = "https://comicvine.gamespot.com/api/issues/?" + query(items) + "&api_key=(oculta)"
        val url = "https://comicvine.gamespot.com/api/issues/?api_key=${Api.encode(Settings.comicVineKey)}&" + query(items)
        return probe(title, url, shown, null) { json ->
            val out = mutableListOf<String>()
            if (json.has("error")) out += "Estado: ${json.opt("error")}"
            if (json.has("number_of_total_results")) out += "Total: ${json.opt("number_of_total_results")}"
            json.optJSONArray("results")?.let { a ->
                for (i in 0 until minOf(5, a.length())) {
                    val item = a.optJSONObject(i) ?: continue
                    val series = item.optJSONObject("volume")?.optString("name") ?: "?"
                    out += "- $series #${item.optString("issue_number", "?")} | salida: ${item.optString("store_date").ifBlank { "sin fecha" }}" +
                        " | tapa: ${item.optString("cover_date").ifBlank { "-" }}"
                }
            }
            out
        }
    }

    private fun plain(title: String, url: String) = probe(title, url, url, null) { json ->
        if (json.has("detail")) listOf("Mensaje: ${json.opt("detail")}") else emptyList()
    }

    suspend fun run(version: String): String = withContext(Dispatchers.IO) {
        val lines = mutableListOf("Cómic Unlimited para Android $version", "Fecha del teléfono: ${LocalDate.now()}")
        val today = LocalDate.now()
        val weekEnd = today.plusDays(6)
        val wednesday = today.with(TemporalAdjusters.nextOrSame(DayOfWeek.WEDNESDAY))

        lines += ""
        lines += "=== METRON ==="
        lines += plain("A) Página de Metron (sin cuenta)", "https://metron.cloud/")
        lines += plain("B) API de Metron (sin cuenta)", "https://metron.cloud/api/")
        if (Settings.hasMetron) {
            lines += metron("C) Con tu cuenta, consulta liviana", "publisher/", mapOf("name" to "marvel"))
            lines += metron("D) Un solo día ($wednesday)", "issue/", mapOf("store_date" to "$wednesday"))
            lines += metron("E) Esta semana", "issue/", mapOf("store_date_range_after" to "$today", "store_date_range_before" to "$weekEnd"))
        } else {
            lines += "No hay cuenta de Metron cargada."
        }

        lines += ""
        lines += "=== COMIC VINE ==="
        if (Settings.hasComicVine) {
            val fields = "name,issue_number,store_date,volume"
            lines += comicVine("1) Miércoles $wednesday", mapOf("filter" to "store_date:$wednesday", "field_list" to fields, "limit" to "5"))
            lines += comicVine("2) Rango de esta semana", mapOf("filter" to "store_date:$today|$weekEnd", "field_list" to fields, "limit" to "5"))
            lines += comicVine("3) Fechas más lejanas cargadas", mapOf("sort" to "store_date:desc", "field_list" to fields, "limit" to "5"))
            val in1 = today.plusMonths(1)
            val in3 = today.plusMonths(3)
            lines += comicVine("4) Anunciados (fecha de tapa $in1 a $in3)", mapOf(
                "filter" to "cover_date:$in1|$in3", "sort" to "cover_date:asc",
                "field_list" to "name,issue_number,store_date,cover_date,volume", "limit" to "8"))
        } else {
            lines += "No hay clave de Comic Vine cargada."
        }
        lines.joinToString("\n")
    }
}

@Composable
fun DiagnosticsScreen() {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val version = remember { runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "?" }
    var report by rememberSaveable { mutableStateOf<String?>(null) }
    var running by remember { mutableStateOf(false) }
    var copied by remember { mutableStateOf(false) }
    Page("Revisar conexión") {
        item {
            Text("Hace algunas consultas de prueba y muestra qué responde cada servicio. Tu clave y tu contraseña no aparecen en el texto.",
                 color = AppColors.ink2, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 8.dp))
        }
        item {
            PrimaryButton(if (running) "Revisando…" else if (report == null) "Revisar" else "Revisar de nuevo", enabled = !running,
                          modifier = Modifier.fillMaxWidth()) {
                running = true
                copied = false
                scope.launch {
                    report = Diagnostics.run(version)
                    running = false
                }
            }
        }
        if (running) item { LoadingRow("Probando Metron y Comic Vine (puede tardar un minuto)…") }
        report?.let { text ->
            item {
                SecondaryButton(if (copied) "Copiado ✓" else "Copiar el texto", modifier = Modifier.fillMaxWidth().padding(top = 10.dp)) {
                    clipboard.setText(AnnotatedString(text))
                    copied = true
                }
            }
            item {
                Text(text, color = AppColors.ink, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall,
                     modifier = Modifier.fillMaxWidth().padding(top = 10.dp).background(AppColors.chip, RoundedCornerShape(12.dp)).padding(12.dp))
            }
        }
    }
}
