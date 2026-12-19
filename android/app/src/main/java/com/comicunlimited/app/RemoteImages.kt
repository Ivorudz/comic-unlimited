package com.comicunlimited.app

import android.content.Context
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Portadas de internet (Comic Vine, Metron). Como en el iPhone desde la 0.43.1: una copia temporal en la
 * carpeta de caché del teléfono (como hace un navegador): hasta 300 MB, se borran solas a los 30 días,
 * Android puede limpiarlas y se borran a mano en Personalizar. Nunca van dentro de la app ni al repositorio.
 */
object RemoteImages {
    private lateinit var folder: File
    private const val MAX_AGE = 30L * 24 * 60 * 60 * 1000
    private const val MAX_BYTES = 300L * 1024 * 1024
    private val memory = object : LruCache<String, ImageBitmap>(40 * 1024 * 1024) {
        override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4
    }

    fun init(context: Context) {
        if (::folder.isInitialized) return
        folder = File(context.cacheDir, "portadas").apply { mkdirs() }
        Thread { runCatching { trim() } }.start()
    }

    private fun file(url: String): File {
        val digest = MessageDigest.getInstance("SHA-256").digest(url.toByteArray())
        return File(folder, digest.joinToString("") { "%02x".format(it) } + ".img")
    }

    fun cached(url: String?): ImageBitmap? = url?.let { memory.get(it) }

    /** La tapa guardada o bajada. Si falla, prueba de nuevo a los 2 y 5 segundos (mientras siga en pantalla). */
    suspend fun load(url: String): ImageBitmap? = withContext(Dispatchers.IO) {
        memory.get(url)?.let { return@withContext it }
        val saved = file(url)
        if (saved.exists() && System.currentTimeMillis() - saved.lastModified() < MAX_AGE) {
            ComicFiles.decode(saved.readBytes(), 700)?.asImageBitmap()?.let { memory.put(url, it); return@withContext it }
        }
        for (wait in listOf(0L, 2000L, 5000L)) {
            if (wait > 0) delay(wait)
            val bytes = runCatching { download(url) }.getOrNull() ?: continue
            val image = ComicFiles.decode(bytes, 700)?.asImageBitmap() ?: continue
            memory.put(url, image)
            runCatching { saved.writeBytes(bytes) }
            return@withContext image
        }
        null
    }

    private fun download(url: String): ByteArray {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 15_000
        connection.readTimeout = 30_000
        connection.setRequestProperty("User-Agent", Api.AGENT)
        return try {
            if (connection.responseCode != 200) error("código ${connection.responseCode}")
            connection.inputStream.use { it.readBytes() }
        } finally {
            connection.disconnect()
        }
    }

    private fun files() = folder.listFiles()?.toList() ?: emptyList()

    fun sizeText(): String {
        val bytes = files().sumOf { it.length() }
        return if (bytes < 1024 * 1024) "${bytes / 1024} KB" else "%.1f MB".format(bytes / 1024.0 / 1024.0)
    }

    fun clear() {
        files().forEach { it.delete() }
        memory.evictAll()
    }

    /** Al abrir la app: borra las de más de 30 días y, si pasan de 300 MB, las más viejas. */
    private fun trim() {
        val now = System.currentTimeMillis()
        val list = files().sortedBy { it.lastModified() }.toMutableList()
        var total = list.sumOf { it.length() }
        while (list.isNotEmpty() && (now - list[0].lastModified() > MAX_AGE || total > MAX_BYTES)) {
            total -= list[0].length()
            list.removeAt(0).delete()
        }
    }
}

private val grayFilter = ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) })

/** Tapa de internet en un recuadro 2:3 (como `RemoteCover` del iPhone). `gray` = un cómic que no tenés. */
@Composable
fun RemoteCover(url: String?, modifier: Modifier = Modifier, gray: Boolean = false, corner: Dp = 6.dp) {
    val image by produceState(RemoteImages.cached(url), url) { if (value == null && url != null) value = RemoteImages.load(url) }
    Box(modifier.aspectRatio(2f / 3f).clip(RoundedCornerShape(corner)).background(AppColors.chip)) {
        image?.let {
            Image(it, contentDescription = null, contentScale = ContentScale.Crop,
                  colorFilter = if (gray) grayFilter else null,
                  modifier = Modifier.fillMaxSize().alpha(if (gray) 0.55f else 1f))
        }
    }
}

/** Foto redonda (personajes, autores). Mientras carga, la inicial del nombre. */
@Composable
fun RemoteCircle(url: String?, name: String, size: Dp) {
    val image by produceState(RemoteImages.cached(url), url) { if (value == null && url != null) value = RemoteImages.load(url) }
    Box(Modifier.size(size).clip(CircleShape).background(AppColors.chip).border(1.dp, AppColors.line, CircleShape),
        contentAlignment = Alignment.Center) {
        val img = image
        if (img != null) {
            Image(img, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else {
            Text(name.take(1).uppercase(), color = AppColors.ink2, fontWeight = FontWeight.Black, fontSize = (size.value * 0.36f).sp)
        }
    }
}
