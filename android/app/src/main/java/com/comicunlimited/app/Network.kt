package com.comicunlimited.app

import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** Pruebas de las cuentas: una consulta liviana a Comic Vine o a Metron. Devuelve un texto para mostrar. */
object AccountCheck {

    suspend fun comicVine(key: String): String = withContext(Dispatchers.IO) {
        try {
            val encoded = URLEncoder.encode(key.trim(), "UTF-8")
            val url = URL("${Api.comicVine}issues/?api_key=$encoded&format=json&limit=1&field_list=id")
            val (code, body) = get(url, null)
            val status = runCatching { JSONObject(body).optInt("status_code", -1) }.getOrDefault(-1)
            when {
                status == 1 -> "✓ Comic Vine anda bien."
                status == 100 || code == 401 -> "Comic Vine dice que la clave no es válida. Revisá que esté completa."
                status == 107 || code == 420 || code == 429 -> "Comic Vine dice que hicimos demasiadas consultas. Probá en un rato."
                else -> "Comic Vine respondió algo raro (código $code)."
            }
        } catch (e: Exception) {
            "No se pudo conectar con Comic Vine. (${e.message ?: e.javaClass.simpleName})"
        }
    }

    /** true solo si Comic Vine contesta que esa clave no sirve (sin internet o con Comic Vine ocupado, false). */
    suspend fun isInvalidComicVineKey(key: String): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val (code, body) = get(URL("${Api.comicVine}issues/?api_key=${URLEncoder.encode(key, "UTF-8")}&format=json&limit=1&field_list=id"), null)
            val status = runCatching { JSONObject(body).optInt("status_code", -1) }.getOrDefault(-1)
            status == 100 || (status == -1 && code == 401)
        }.getOrDefault(false)
    }

    suspend fun metron(user: String, password: String): String = withContext(Dispatchers.IO) {
        try {
            val login = Base64.encodeToString("$user:$password".toByteArray(), Base64.NO_WRAP)
            val (code, _) = get(URL("${Api.metron}publisher/?page=1"), "Basic $login")
            when (code) {
                200 -> "✓ Metron anda bien."
                401, 403 -> "Metron dice que el usuario o la contraseña no son correctos."
                429 -> "Hicimos demasiadas consultas a Metron. Esperá un minuto y probá de nuevo."
                else -> "Metron respondió con un error (código $code)."
            }
        } catch (e: Exception) {
            "No se pudo conectar con Metron. (${e.message ?: e.javaClass.simpleName})"
        }
    }

    private fun get(url: URL, auth: String?): Pair<Int, String> {
        val connection = url.openConnection() as HttpURLConnection
        connection.connectTimeout = 20_000
        connection.readTimeout = 30_000
        connection.setRequestProperty("User-Agent", Api.AGENT)
        connection.setRequestProperty("Accept", "application/json")
        if (auth != null) connection.setRequestProperty("Authorization", auth)
        return try {
            val code = connection.responseCode
            val stream = if (code < 400) connection.inputStream else connection.errorStream
            code to (stream?.bufferedReader()?.use { it.readText() } ?: "")
        } finally {
            connection.disconnect()
        }
    }
}
