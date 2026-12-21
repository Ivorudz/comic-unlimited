package com.comicunlimited.app

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Rect
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File

// Foto de perfil de la comunidad (como ProfilePhoto.swift). En `profiles.avatar` (8 letras como mucho) va:
// - un emoji o nada (la inicial), como antes;
// - "p:CODIGO": una foto tuya (galería o cámara), subida a Storage en "paginas/TUID/perfil-CODIGO.jpg".
//   La ven solo vos y tus amigos mutuos (las mismas reglas que las páginas comentadas);
// - "c:ID": un personaje de Comic Vine. No se sube ninguna imagen: cada teléfono carga la de Comic Vine
//   al verla (como las portadas), así que no se copia nada con derechos de autor.

object ProfilePhoto {
    /** Lo que se guarda en `avatar`: los códigos "p:" y "c:" enteros; un emoji, como mucho 2 letras. */
    fun clean(avatar: String): String {
        val text = avatar.trim()
        return if (text.startsWith("p:") || text.startsWith("c:")) text.take(8) else text.take(2)
    }

    fun heroCode(id: Int): String? = if (id in 1 until 1_000_000) "c:$id" else null

    /** La foto recortada al medio en un cuadrado de 512 px, en JPG. */
    fun squareJpeg(bitmap: Bitmap): ByteArray? = runCatching {
        val side = minOf(bitmap.width, bitmap.height)
        if (side <= 0) return null
        val left = (bitmap.width - side) / 2
        val top = (bitmap.height - side) / 2
        val square = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888)
        Canvas(square).drawBitmap(bitmap, Rect(left, top, left + side, top + side), Rect(0, 0, 512, 512), null)
        val out = ByteArrayOutputStream()
        square.compress(Bitmap.CompressFormat.JPEG, 80, out)
        out.toByteArray()
    }.getOrNull()

    /** Abre una foto elegida (galería o cámara), achicada para no gastar memoria. */
    suspend fun decode(context: android.content.Context, uri: Uri): Bitmap? = withContext(Dispatchers.IO) {
        runCatching {
            val resolver = context.contentResolver
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            var sample = 1
            while (minOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 512) sample *= 2
            val bitmap = resolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
            } ?: return@runCatching null
            rotated(resolver, bitmap, uri)
        }.getOrNull()
    }

    /** Las fotos de la cámara vienen "acostadas" con una marca de giro: se enderezan. */
    private fun rotated(resolver: android.content.ContentResolver, bitmap: Bitmap, uri: Uri): Bitmap {
        val degrees = runCatching {
            resolver.openInputStream(uri)?.use {
                when (android.media.ExifInterface(it).getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, 1)) {
                    6 -> 90f; 3 -> 180f; 8 -> 270f; else -> 0f
                }
            } ?: 0f
        }.getOrDefault(0f)
        if (degrees == 0f) return bitmap
        val matrix = android.graphics.Matrix().apply { postRotate(degrees) }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }

    /** Dónde deja la cámara la foto (cache/foto-perfil, compartida con la cámara por el FileProvider). */
    fun cameraUri(context: android.content.Context): Uri {
        val folder = File(AppFiles.cache, "foto-perfil").apply { mkdirs() }
        val file = File(folder, "camara.jpg")
        return androidx.core.content.FileProvider.getUriForFile(context, context.packageName + ".actualizacion", file)
    }

    /** La foto de un perfil (subida o de un héroe), si tiene. */
    suspend fun image(profile: CommunityProfile?): ImageBitmap? {
        profile ?: return null
        profile.photoPath?.let { path -> return Community.pageImage(path)?.asImageBitmap() }
        val hero = profile.heroID ?: return null
        val url = HeroImages.url(hero) ?: return null
        return RemoteImages.load(url)
    }
}

/** "TUID/perfil-CODIGO.jpg" si tiene una foto subida. */
val CommunityProfile.photoPath: String?
    get() = avatar?.takeIf { it.startsWith("p:") && it.length > 2 && id.isNotEmpty() }?.let { "$id/perfil-${it.drop(2)}.jpg" }

/** El personaje de Comic Vine que eligió como foto. */
val CommunityProfile.heroID: Int?
    get() = avatar?.takeIf { it.startsWith("c:") }?.drop(2)?.toIntOrNull()

/** Link de la imagen de cada personaje (se pide a Comic Vine una vez y queda guardado en el teléfono). */
object HeroImages {
    private const val KEY = "community.heroImages"

    private fun saved(id: Int): String? = Settings.prefs.getString("$KEY.$id", null)

    fun remember(id: Int, url: String?) {
        if (url != null) Settings.prefs.edit().putString("$KEY.$id", url).apply()
    }

    suspend fun url(id: Int): String? {
        saved(id)?.let { return it }
        if (Settings.comicVineKey.isEmpty()) return null
        val url = runCatching { ComicVine.characters(listOf(id)).firstOrNull()?.image?.let { it.medium ?: it.small } }.getOrNull()
        remember(id, url)
        return url
    }
}

// MARK: - Elegir un héroe

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HeroPickerSheet(onPick: (Int, String?) -> Unit, onDismiss: () -> Unit) {
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<CVSearchItem>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { ProfileFavorites.load() }
    val favorites = ProfileFavorites.items.filter { it.kind == FavoriteKind.CHARACTER }
    LaunchedEffect(query) {
        val text = query.trim()
        if (text.length < 3) { results = emptyList(); failed = false; return@LaunchedEffect }
        delay(700)
        searching = true
        failed = false
        results = runCatching { ComicVine.searchPage(text, "character", 1).first }
            .onFailure { failed = true }.getOrDefault(emptyList())
        searching = false
    }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
                     containerColor = AppColors.card) {
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Elegí un héroe", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Black, color = AppColors.ink)
            SearchField(query, "Buscar un personaje", { query = it })
            @Composable
            fun row(id: Int, name: String, image: String?, detail: String?) {
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { onPick(id, image); onDismiss() }.padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    RemoteCircle(image, name, 48.dp)
                    Column(Modifier.weight(1f)) {
                        Text(name, color = AppColors.ink, fontWeight = FontWeight.SemiBold)
                        detail?.let { Text(it, color = AppColors.ink2, style = MaterialTheme.typography.bodySmall) }
                    }
                }
            }
            LazyColumn(Modifier.heightIn(max = 520.dp)) {
                when {
                    query.trim().length < 3 -> {
                        if (favorites.isEmpty()) item {
                            Text("Buscá un personaje por su nombre (en inglés, como en Comic Vine: Spider-Man, Batman, Storm…).",
                                 color = AppColors.ink2, style = MaterialTheme.typography.bodySmall)
                        } else {
                            item { SectionTitle("Tus personajes favoritos") }
                            items(favorites, key = { it.key }) { row(it.cvID, it.name, it.image, null) }
                        }
                    }
                    searching && results.isEmpty() -> item {
                        Box(Modifier.fillMaxWidth().padding(20.dp), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(Modifier.size(24.dp), color = AppColors.accent, strokeWidth = 2.dp)
                        }
                    }
                    failed -> item {
                        Text("No se pudo buscar. Revisá tu clave de Comic Vine (Perfil → ⚙︎ → Cuentas).", color = AppColors.ink2,
                             style = MaterialTheme.typography.bodySmall)
                    }
                    results.isEmpty() -> item {
                        Text("No encontré personajes con ese nombre.", color = AppColors.ink2, style = MaterialTheme.typography.bodySmall)
                    }
                    else -> {
                        items(results, key = { it.id }) { row(it.id, it.name ?: "Personaje", it.image?.medium ?: it.image?.small, it.publisher?.name) }
                        item {
                            Text("Imágenes: Comic Vine. Pertenecen a sus editoriales.", color = AppColors.ink2,
                                 style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(top = 8.dp))
                        }
                    }
                }
            }
        }
    }
}
