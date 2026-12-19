package com.comicunlimited.app

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import me.zhanghai.android.libarchive.Archive
import me.zhanghai.android.libarchive.ArchiveEntry
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/**
 * Abre un cómic guardado en la Biblioteca: .cbz/.zip (con lo que trae Android) o PDF (PdfRenderer).
 * Los .cbr (RAR), .cb7 (7-Zip) y .cbt (TAR) se convierten a .cbz al importarlos, como en el iPhone
 * (con libarchive, la misma biblioteca libre que usa iOS).
 */
interface ComicBook : AutoCloseable {
    val pageCount: Int

    /** Página `index` achicada para que su lado más largo no pase de `maxSide` píxeles. */
    fun page(index: Int, maxSide: Int): Bitmap?

    companion object {
        fun open(file: File): ComicBook =
            if (file.extension.lowercase() == "pdf") PdfBook(file) else ZipBook(file)
    }
}

object ComicFiles {
    val imageExtensions = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "heif", "avif")
    val comicExtensions = setOf("cbz", "zip", "cbr", "rar", "cb7", "7z", "cbt", "tar", "pdf")

    /** ¿Es una imagen que sirve como página? (sin carpetas ocultas ni la basura de las Mac). */
    fun isPage(path: String): Boolean {
        val name = path.substringAfterLast('/')
        return name.substringAfterLast('.', "").lowercase() in imageExtensions &&
            !path.contains("__MACOSX") && !name.startsWith(".")
    }

    fun isComic(path: String): Boolean {
        val name = path.substringAfterLast('/')
        return name.substringAfterLast('.', "").lowercase() in comicExtensions &&
            !path.contains("__MACOSX") && !name.startsWith(".")
    }

    /** Orden "natural", como Finder: "pagina 2" antes que "pagina 10". */
    val naturalOrder = Comparator<String> { a, b -> naturalCompare(a, b) }

    private fun naturalCompare(a: String, b: String): Int {
        var i = 0
        var j = 0
        while (i < a.length && j < b.length) {
            val ca = a[i]
            val cb = b[j]
            if (ca.isDigit() && cb.isDigit()) {
                var ei = i
                while (ei < a.length && a[ei].isDigit()) ei++
                var ej = j
                while (ej < b.length && b[ej].isDigit()) ej++
                val na = a.substring(i, ei).trimStart('0')
                val nb = b.substring(j, ej).trimStart('0')
                if (na.length != nb.length) return na.length - nb.length
                val c = na.compareTo(nb)
                if (c != 0) return c
                i = ei
                j = ej
            } else {
                val c = ca.lowercaseChar().compareTo(cb.lowercaseChar())
                if (c != 0) return c
                i++
                j++
            }
        }
        return (a.length - i) - (b.length - j)
    }

    /** Lee una imagen achicada (sin cargar la imagen entera en memoria). */
    fun decode(bytes: ByteArray, maxSide: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) sample *= 2
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options) ?: return null
        val longest = maxOf(bitmap.width, bitmap.height)
        if (longest <= maxSide) return bitmap
        val scale = maxSide.toFloat() / longest
        return Bitmap.createScaledBitmap(bitmap, (bitmap.width * scale).toInt().coerceAtLeast(1),
                                         (bitmap.height * scale).toInt().coerceAtLeast(1), true)
    }
}

/** .cbz / .zip (y .cbr que por dentro es zip). */
class ZipBook(file: File) : ComicBook {
    private val zip = ZipFile(file)
    private val entries: List<ZipEntry> = zip.entries().asSequence()
        .filter { !it.isDirectory && ComicFiles.isPage(it.name) }
        .sortedWith(compareBy(ComicFiles.naturalOrder) { it.name })
        .toList()

    override val pageCount get() = entries.size

    override fun page(index: Int, maxSide: Int): Bitmap? {
        val entry = entries.getOrNull(index) ?: return null
        val bytes = synchronized(zip) { zip.getInputStream(entry).use { it.readBytes() } }
        return ComicFiles.decode(bytes, maxSide)
    }

    override fun close() = zip.close()
}

/** PDF: cada página se dibuja con PdfRenderer (viene con Android). */
class PdfBook(file: File) : ComicBook {
    private val descriptor = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    private val renderer = PdfRenderer(descriptor)

    override val pageCount get() = renderer.pageCount

    override fun page(index: Int, maxSide: Int): Bitmap? = synchronized(renderer) {
        if (index !in 0 until renderer.pageCount) return null
        renderer.openPage(index).use { page ->
            val scale = maxSide.toFloat() / maxOf(page.width, page.height)
            val bitmap = Bitmap.createBitmap((page.width * scale).toInt().coerceAtLeast(1),
                                             (page.height * scale).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
            bitmap.eraseColor(Color.WHITE)
            page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            bitmap
        }
    }

    override fun close() {
        renderer.close()
        descriptor.close()
    }
}

/** Lo que hay adentro de un archivo comprimido (con libarchive: zip, rar, rar5, 7z, tar…). */
object ArchiveReader {
    class Entry(val path: String, val size: Long)

    /** Recorre el archivo; `visit` decide si quiere el contenido (devuelve un destino) o lo saltea. */
    fun read(file: File, visit: (Entry) -> ((InputStream) -> Unit)?) {
        val archive = Archive.readNew()
        try {
            Archive.readSupportFilterAll(archive)
            Archive.readSupportFormatAll(archive)
            Archive.readOpenFileName(archive, file.absolutePath.toByteArray(), 64 * 1024)
            val buffer = ByteBuffer.allocateDirect(64 * 1024)
            while (true) {
                val entry = Archive.readNextHeader(archive)
                if (entry == 0L) break
                if (ArchiveEntry.filetype(entry) != ArchiveEntry.AE_IFREG) {
                    Archive.readDataSkip(archive)
                    continue
                }
                val path = ArchiveEntry.pathnameUtf8(entry)
                    ?: ArchiveEntry.pathname(entry)?.let { String(it, Charsets.ISO_8859_1) } ?: ""
                val sink = visit(Entry(path, ArchiveEntry.size(entry)))
                if (sink == null) {
                    Archive.readDataSkip(archive)
                    continue
                }
                val stream = object : InputStream() {
                    private var done = false
                    override fun read(): Int {
                        val one = ByteArray(1)
                        return if (read(one, 0, 1) <= 0) -1 else one[0].toInt() and 0xFF
                    }

                    override fun read(b: ByteArray, off: Int, len: Int): Int {
                        if (done) return -1
                        buffer.clear()
                        buffer.limit(minOf(len, buffer.capacity()))
                        Archive.readData(archive, buffer)
                        buffer.flip()
                        val n = buffer.remaining()
                        if (n <= 0) {
                            done = true
                            return -1
                        }
                        buffer.get(b, off, n)
                        return n
                    }
                }
                sink(stream)
                // Por si el destino no leyó todo.
                while (stream.read(ByteArray(8192)) > 0) Unit
            }
        } finally {
            runCatching { Archive.readFree(archive) }
        }
    }

    /** Arma un .cbz (zip) con las páginas de cualquier archivo que entienda libarchive. Devuelve cuántas páginas tiene. */
    fun convertToCbz(source: File, target: File): Int {
        var count = 0
        val used = HashSet<String>()
        ZipOutputStream(FileOutputStream(target)).use { zip ->
            zip.setLevel(0) // sin comprimir: las imágenes ya vienen comprimidas
            read(source) { entry ->
                if (!ComicFiles.isPage(entry.path)) return@read null
                // Se guarda con su nombre (y carpeta) original: el orden lo pone ZipBook al abrirlo.
                var name = entry.path.trimStart('/')
                while (!used.add(name)) name = "_" + name
                val sink: (InputStream) -> Unit = { input ->
                    zip.putNextEntry(ZipEntry(name))
                    input.copyTo(zip)
                    zip.closeEntry()
                    count++
                }
                sink
            }
        }
        if (count == 0) target.delete()
        return count
    }

    /**
     * Si es un paquete (un .zip o .rar con cómics enteros adentro), los saca a `folder` y devuelve sus archivos.
     * Si adentro hay páginas sueltas (es un cómic), devuelve una lista vacía.
     */
    fun extractPack(source: File, folder: File): List<File> {
        var pages = 0
        val comics = mutableListOf<String>()
        read(source) { entry ->
            if (ComicFiles.isPage(entry.path)) pages++
            if (ComicFiles.isComic(entry.path)) comics += entry.path
            null
        }
        if (comics.isEmpty() || pages > comics.size * 3) return emptyList()
        folder.mkdirs()
        val out = mutableListOf<File>()
        read(source) { entry ->
            if (!ComicFiles.isComic(entry.path)) return@read null
            val name = entry.path.substringAfterLast('/').ifBlank { "comic" }
            var target = File(folder, name)
            var n = 2
            while (target.exists()) target = File(folder, "${name.substringBeforeLast('.')} ($n).${name.substringAfterLast('.')}").also { n++ }
            out += target
            val sink: (InputStream) -> Unit = { input -> FileOutputStream(target).use { input.copyTo(it) } }
            sink
        }
        return out
    }
}
