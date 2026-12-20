package com.comicunlimited.app

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.URLDecoder
import java.text.DateFormat
import java.util.Date
import java.util.concurrent.Executors
import kotlin.random.Random

// "Ver en la compu" (como WebShare.swift en el iPhone): el teléfono abre un servidor chiquito en el Wi-Fi
// y la compu lee tus cómics en el navegador. Solo lectura: desde la compu no se borra ni se agrega nada.
// - Dirección http://IP:8080/?c=CÓDIGO (6 números al azar cada vez; sin el código la API responde 403).
// - Si el puerto está ocupado prueba el siguiente, hasta 8090.
// - Se apaga solo después de 30 minutos sin pedidos.
// - "Seguir con el teléfono bloqueado": en vez del silencio del iPhone, Android usa un aviso fijo
//   (servicio en primer plano) que mantiene el Wi-Fi y la app despiertos mientras comparte.

object WebShare {
    const val LOCKED_KEY = "webshare.keepRunningLocked"
    private const val IDLE_LIMIT = 30 * 60 * 1000L

    var isOn by mutableStateOf(false); private set
    var address by mutableStateOf<String?>(null); private set
    var code by mutableStateOf(""); private set
    var errorText by mutableStateOf<String?>(null); private set
    /** Cuándo pidió algo la compu por última vez, y cuántas páginas mandó. */
    var lastRequest by mutableStateOf<Long?>(null); private set
    var pagesServed by mutableIntStateOf(0); private set
    var keepRunningLocked by mutableStateOf(true); private set

    lateinit var appContext: Context
        private set
    private val main = Handler(Looper.getMainLooper())
    private var server: WebServer? = null
    /** Códigos equivocados distintos que se probaron (una pestaña vieja que repite el de antes cuenta una vez). */
    private val wrongCodes = mutableSetOf<String>()
    const val WRONG_CODE_LIMIT = 10

    fun init(context: Context) {
        appContext = context.applicationContext
        keepRunningLocked = Settings.prefs.getBoolean(LOCKED_KEY, true)
    }

    fun start() {
        if (isOn) return
        errorText = null
        val ip = wifiAddress()
        if (ip == null) {
            errorText = "No encontré tu Wi-Fi. Conectá el teléfono a la misma red Wi-Fi que la compu y probá de nuevo."
            return
        }
        val newCode = "%06d".format(Random.nextInt(0, 1_000_000))
        var opened: WebServer? = null
        var port = 8080
        while (port <= 8090 && opened == null) {
            opened = runCatching { WebServer(port, newCode).also { it.start() } }.getOrNull()
            if (opened == null) port++
        }
        if (opened == null) {
            errorText = "No se pudo abrir la conexión en el teléfono. Probá de nuevo en un rato."
            return
        }
        server = opened
        code = newCode
        address = "http://$ip:$port/?c=$newCode"
        isOn = true
        lastRequest = System.currentTimeMillis()
        pagesServed = 0
        wrongCodes.clear()
        if (keepRunningLocked) WebShareService.start(appContext)
        main.removeCallbacks(idleCheck)
        main.postDelayed(idleCheck, 60_000)
    }

    fun stop() {
        server?.stop()
        server = null
        WebShareService.stop(appContext)
        main.removeCallbacks(idleCheck)
        isOn = false
        address = null
    }

    /** Prender o apagar "con el teléfono bloqueado" mientras ya está compartiendo. */
    fun changeKeepRunningLocked(on: Boolean) {
        keepRunningLocked = on
        Settings.prefs.edit().putBoolean(LOCKED_KEY, on).apply()
        if (!isOn) return
        if (on) WebShareService.start(appContext) else WebShareService.stop(appContext)
    }

    /** Lo llama el servidor (desde otro hilo) en cada pedido. */
    fun noteRequest(page: Boolean) = main.post {
        lastRequest = System.currentTimeMillis()
        if (page) pagesServed += 1
    }

    /** Alguien pidió algo con un código que no es el de ahora (desde el hilo del servidor). Con 10 distintos se apaga. */
    fun noteWrongCode(tried: String) = main.post {
        if (!isOn) return@post
        wrongCodes += tried
        if (wrongCodes.size >= WRONG_CODE_LIMIT) {
            stop()
            errorText = "Se apagó por seguridad: alguien en este Wi-Fi probó $WRONG_CODE_LIMIT códigos equivocados. Si fuiste vos, volvé a prenderlo (el código cambia). Usalo solo en el Wi-Fi de tu casa."
        }
    }

    private val idleCheck = object : Runnable {
        override fun run() {
            if (!isOn) return
            val last = lastRequest ?: System.currentTimeMillis()
            if (System.currentTimeMillis() - last > IDLE_LIMIT) {
                stop()
                errorText = "Se apagó solo después de 30 minutos sin usarse."
            } else {
                main.postDelayed(this, 60_000)
            }
        }
    }

    /** Dirección del teléfono en el Wi-Fi (por ejemplo 192.168.0.15). Primero el Wi-Fi, después otra red de casa. */
    private fun wifiAddress(): String? {
        val candidates = mutableListOf<Pair<String, String>>()
        runCatching {
            for (iface in NetworkInterface.getNetworkInterfaces()) {
                if (!iface.isUp || iface.isLoopback) continue
                for (addr in iface.inetAddresses) {
                    if (addr !is Inet4Address || addr.isLoopbackAddress) continue
                    val ip = addr.hostAddress ?: continue
                    if (ip.startsWith("169.254")) continue
                    candidates += iface.name to ip
                }
            }
        }
        // wlan0 = Wi-Fi; ap/swlan = zona Wi-Fi del teléfono; rmnet/ccmni = datos móviles (no sirven).
        candidates.firstOrNull { it.first.startsWith("wlan") }?.let { return it.second }
        candidates.firstOrNull { it.first.startsWith("ap") || it.first.startsWith("swlan") }?.let { return it.second }
        return candidates.firstOrNull {
            !it.first.startsWith("rmnet") && !it.first.startsWith("ccmni") && !it.first.startsWith("dummy") &&
                (it.second.startsWith("192.168.") || it.second.startsWith("10.") || it.second.matches(Regex("172\\.(1[6-9]|2\\d|3[01])\\..*")))
        }?.second
    }

    /** Pasa un cambio de la Biblioteca al hilo principal (las listas de la pantalla viven ahí). */
    fun onMain(block: () -> Unit) = main.post(block)
}

// MARK: - El servidor

/** Un pedido HTTP: solo hace falta el camino y lo de después del "?". */
private class HttpRequest(val path: String, val query: Map<String, String>)

private class HttpResponse(val status: Int, val contentType: String, val body: ByteArray, val cache: Boolean = false) {
    companion object {
        fun text(status: Int, text: String) = HttpResponse(status, "text/plain; charset=utf-8", text.toByteArray())
        fun json(text: String) = HttpResponse(200, "application/json; charset=utf-8", text.toByteArray())
    }
}

private class WebServer(private val port: Int, private val code: String) {
    private var socket: ServerSocket? = null
    private val workers = Executors.newFixedThreadPool(4)
    @Volatile private var running = false

    fun start() {
        val s = ServerSocket()
        s.reuseAddress = true
        s.bind(InetSocketAddress(port))
        socket = s
        running = true
        Thread({
            while (running) {
                val client = runCatching { s.accept() }.getOrNull() ?: continue
                workers.execute { serve(client) }
            }
        }, "ver-en-la-compu").apply { isDaemon = true }.start()
    }

    fun stop() {
        running = false
        runCatching { socket?.close() }
        workers.shutdownNow()
        PageServer.closeAll()
    }

    private fun serve(client: Socket) {
        client.use { c ->
            runCatching {
                c.soTimeout = 15_000
                val input = c.getInputStream()
                // El navegador a veces prueba primero con "https": eso no empieza con una letra mayúscula.
                // Se corta enseguida para que pase a "http" en vez de esperar hasta "tardó demasiado".
                val first = input.read()
                if (first !in 'A'.code..'Z'.code) return
                val head = readHead(first, input) ?: return
                val line = head.substringBefore("\r\n")
                val target = line.split(" ").getOrNull(1) ?: return
                val response = handle(parse(target))
                write(c.getOutputStream(), response)
            }
        }
    }

    private fun readHead(first: Int, input: InputStream): String? {
        val bytes = ByteArrayOutputStream()
        bytes.write(first)
        var match = 0
        val end = "\r\n\r\n"
        while (bytes.size() < 32 * 1024) {
            val b = try { input.read() } catch (_: SocketTimeoutException) { return null }
            if (b < 0) return null
            bytes.write(b)
            match = if (b == end[match].code) match + 1 else if (b == '\r'.code) 1 else 0
            if (match == 4) return bytes.toString("ISO-8859-1")
        }
        return null
    }

    private fun parse(target: String): HttpRequest {
        val path = target.substringBefore("?")
        val query = mutableMapOf<String, String>()
        if ('?' in target) {
            target.substringAfter("?").split("&").forEach { pair ->
                if (pair.isEmpty()) return@forEach
                val key = decode(pair.substringBefore("="))
                query[key] = decode(pair.substringAfter("=", ""))
            }
        }
        return HttpRequest(decode(path), query)
    }

    private fun decode(text: String) = runCatching { URLDecoder.decode(text, "UTF-8") }.getOrDefault(text)

    private fun write(out: OutputStream, r: HttpResponse) {
        val reason = when (r.status) { 200 -> "OK"; 400 -> "Bad Request"; 403 -> "Forbidden"; else -> "Not Found" }
        val head = buildString {
            append("HTTP/1.1 ${r.status} $reason\r\n")
            append("Content-Type: ${r.contentType}\r\n")
            append("Content-Length: ${r.body.size}\r\n")
            append("Cache-Control: ${if (r.cache) "private, max-age=3600" else "no-store"}\r\n")
            append("Connection: close\r\n\r\n")
        }
        out.write(head.toByteArray(Charsets.ISO_8859_1))
        out.write(r.body)
        out.flush()
    }

    // MARK: Qué responde el teléfono

    private fun handle(request: HttpRequest): HttpResponse {
        val parts = request.path.split("/").filter { it.isNotEmpty() }
        if (parts.isEmpty() || parts == listOf("index.html")) {
            return HttpResponse(200, "text/html; charset=utf-8", WebShareSite.html())
        }
        if (parts.first() != "api") return HttpResponse.text(404, "No existe.")
        if (request.query["c"] != code) {
            request.query["c"]?.takeIf { it.isNotEmpty() }?.let { WebShare.noteWrongCode(it) }
            return HttpResponse.text(403, "Falta el código o no es correcto.")
        }

        return when (parts.getOrNull(1)) {
            "library" -> {
                WebShare.noteRequest(page = false)
                val list = JSONArray()
                Library.comics.toList().forEach { c ->
                    list.put(JSONObject().apply {
                        put("id", c.id)
                        put("title", c.displayTitle)
                        c.cvSeriesName?.let { put("series", it) }
                        put("pages", c.pageCount)
                        put("lastPage", c.lastPage ?: 0)
                        put("finished", c.finished)
                        put("opened", (c.lastOpened ?: 0L) / 1000.0)
                        put("added", c.added / 1000.0)
                    })
                }
                HttpResponse.json(list.toString())
            }
            "cover" -> {
                if (parts.size != 3) return HttpResponse.text(404, "No existe.")
                val file = File(Library.coversFolder, "${parts[2]}.jpg")
                if (Library.comic(parts[2]) == null || !file.exists()) return HttpResponse.text(404, "Sin portada.")
                HttpResponse(200, "image/jpeg", file.readBytes(), cache = true)
            }
            "page" -> {
                if (parts.size != 4) return HttpResponse.text(404, "No existe.")
                val index = parts[3].toIntOrNull() ?: return HttpResponse.text(400, "Página no válida.")
                WebShare.noteRequest(page = true)
                val comic = Library.comic(parts[2]) ?: return HttpResponse.text(404, "No se pudo leer esa página.")
                val data = PageServer.jpeg(Library.file(comic), index) ?: return HttpResponse.text(404, "No se pudo leer esa página.")
                HttpResponse(200, "image/jpeg", data, cache = true)
            }
            "progress" -> {
                if (parts.size != 4) return HttpResponse.text(404, "No existe.")
                val page = parts[3].toIntOrNull() ?: return HttpResponse.text(400, "Página no válida.")
                val id = parts[2]
                WebShare.onMain {
                    val comic = Library.comic(id) ?: return@onMain
                    if (page >= comic.pageCount - 1) Library.setFinished(id, true) else Library.setPage(id, page)
                }
                HttpResponse.text(200, "ok")
            }
            else -> HttpResponse.text(404, "No existe.")
        }
    }
}

/** Abre los archivos y saca las páginas de a una (guarda abiertos los últimos dos cómics). */
private object PageServer {
    private val open = ArrayList<Pair<File, ComicBook>>()

    fun jpeg(file: File, page: Int): ByteArray? {
        val book = synchronized(open) {
            open.firstOrNull { it.first == file }?.second ?: run {
                val opened = runCatching { ComicBook.open(file) }.getOrNull() ?: return null
                open.add(0, file to opened)
                while (open.size > 2) runCatching { open.removeAt(open.size - 1).second.close() }
                opened
            }
        }
        val bitmap = runCatching { synchronized(book) { book.page(page, 3000) } }.getOrNull() ?: return null
        // Como mucho 2000 píxeles de ancho (como en el iPhone).
        val scaled = if (bitmap.width > 2000) {
            Bitmap.createScaledBitmap(bitmap, 2000, (bitmap.height * 2000f / bitmap.width).toInt().coerceAtLeast(1), true)
        } else bitmap
        val out = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, 85, out)
        if (scaled !== bitmap) scaled.recycle()
        bitmap.recycle()
        return out.toByteArray()
    }

    fun closeAll() = synchronized(open) {
        open.forEach { runCatching { it.second.close() } }
        open.clear()
    }
}

/** La página que ve la compu (`assets/webshare.html`, la misma del iPhone). */
private object WebShareSite {
    @Volatile private var cached: ByteArray? = null

    fun html(): ByteArray = cached ?: WebShare.appContext.assets.open("webshare.html").use { it.readBytes() }.also { cached = it }
}

// MARK: - Seguir con el teléfono bloqueado

/**
 * Servicio con un aviso fijo ("Compartiendo con la compu") mientras dura "Ver en la compu".
 * Mantiene despiertos el Wi-Fi y el procesador para que la compu pueda seguir pidiendo páginas
 * con la pantalla apagada. Se va solo cuando se deja de compartir.
 */
class WebShareService : Service() {
    private var wifiLock: WifiManager.WifiLock? = null
    private var wakeLock: PowerManager.WakeLock? = null

    companion object {
        private const val CHANNEL = "ver-en-la-compu"

        fun start(context: Context) {
            val intent = Intent(context, WebShareService::class.java)
            runCatching {
                if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(intent) else context.startService(intent)
            }
        }

        fun stop(context: Context) {
            runCatching { context.stopService(Intent(context, WebShareService::class.java)) }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    @SuppressLint("WakelockTimeout")
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(NotificationChannel(CHANNEL, "Ver en la compu", NotificationManager.IMPORTANCE_LOW))
        }
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        @Suppress("DEPRECATION")
        val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CHANNEL) else Notification.Builder(this)
        val notification = builder
            .setSmallIcon(android.R.drawable.stat_sys_upload)
            .setContentTitle("Compartiendo con la compu")
            .setContentText(WebShare.address ?: "Ver en la compu")
            .setContentIntent(open)
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(1, notification)
        }
        if (wakeLock == null) {
            wakeLock = getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ComicUnlimited:verEnLaCompu").apply { acquire() }
        }
        if (wifiLock == null) {
            @Suppress("DEPRECATION")
            val mode = if (Build.VERSION.SDK_INT >= 29) WifiManager.WIFI_MODE_FULL_LOW_LATENCY else WifiManager.WIFI_MODE_FULL_HIGH_PERF
            wifiLock = applicationContext.getSystemService(WifiManager::class.java)
                .createWifiLock(mode, "ComicUnlimited:verEnLaCompu").apply { acquire() }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        runCatching { wakeLock?.takeIf { it.isHeld }?.release() }
        runCatching { wifiLock?.takeIf { it.isHeld }?.release() }
        wakeLock = null
        wifiLock = null
        super.onDestroy()
    }
}

// MARK: - Pantalla

@Composable
fun WebShareScreen() {
    val context = LocalContext.current
    var copied by remember { mutableStateOf(false) }
    // Android 13 o más nuevo pide permiso para mostrar el aviso fijo (si no se da, igual comparte).
    val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { WebShare.start() }

    fun startSharing() {
        copied = false
        if (Build.VERSION.SDK_INT >= 33 && WebShare.keepRunningLocked &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            WebShare.start()
        }
    }

    Page("Ver en la compu") {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp), modifier = Modifier.padding(top = 4.dp)) {
                Text("Leé tus cómics en el navegador de la compu, sin subirlos a ningún lado: la compu se los pide directo a este teléfono por tu Wi-Fi.",
                     color = AppColors.ink2, style = MaterialTheme.typography.bodyMedium)

                val address = WebShare.address
                if (WebShare.isOn && address != null) {
                    Surface(color = AppColors.card, shape = RoundedCornerShape(14.dp), border = BorderStroke(2.dp, AppColors.accent),
                            modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Filled.Wifi, contentDescription = null, tint = AppColors.accent, modifier = Modifier.size(22.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Compartiendo", color = AppColors.accent, fontWeight = FontWeight.Bold,
                                     style = MaterialTheme.typography.titleMedium)
                            }
                            Text("En la compu, abrí el navegador y escribí la dirección completa, con http:// adelante:",
                                 color = AppColors.ink, style = MaterialTheme.typography.bodyMedium)
                            SelectionContainer {
                                Text(address, color = AppColors.ink, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold,
                                     style = MaterialTheme.typography.titleMedium)
                            }
                            Text("Código: ${WebShare.code}", color = AppColors.ink2, fontFamily = FontFamily.Monospace,
                                 style = MaterialTheme.typography.bodyMedium)
                            AccentLink(if (copied) "¡Copiado!" else "Copiar dirección") {
                                context.getSystemService(ClipboardManager::class.java)
                                    .setPrimaryClip(ClipData.newPlainText("Ver en la compu", address))
                                copied = true
                            }
                            WebShare.lastRequest?.let { last ->
                                val time = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(last))
                                Text("Última vez que la compu pidió algo: $time · ${WebShare.pagesServed} páginas",
                                     color = AppColors.ink2, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                    SecondaryButton("Dejar de compartir") { WebShare.stop() }
                } else {
                    PrimaryButton("Empezar a compartir") { startSharing() }
                }

                WebShare.errorText?.let { Text(it, color = AppColors.ink, style = MaterialTheme.typography.bodyMedium) }

                Card {
                    SwitchLine("Seguir con el teléfono bloqueado", WebShare.keepRunningLocked) { WebShare.changeKeepRunningLocked(it) }
                    Text("Para que no se corte al bloquear el teléfono, mientras comparte queda un aviso fijo arriba (\"Compartiendo con la compu\") que mantiene el Wi-Fi despierto. Gasta un poco más de batería.",
                         color = AppColors.ink2, style = MaterialTheme.typography.bodySmall)
                }

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Bueno saber", color = AppColors.ink, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium)
                    listOf(
                        "Escribí la dirección completa, con http:// adelante. Si el navegador dice \"tardó demasiado en responder\", fijate eso primero.",
                        "El teléfono y la compu tienen que estar en el mismo Wi-Fi.",
                        "Si el teléfono tiene ahorro de batería fuerte, puede cortar la conexión con la pantalla apagada: dejá la app abierta o sacala del ahorro de batería.",
                        "Al abrir un cómic, la compu guarda todas sus páginas: si se corta la conexión, ese cómic se sigue leyendo.",
                        "Desde la compu solo se lee. La página donde quedaste vuelve al teléfono.",
                        "Se apaga solo después de 30 minutos sin usarse.",
                        "Usalo solo en el Wi-Fi de tu casa (no en un bar, la facultad o un hotel). Si alguien prueba 10 códigos equivocados, se apaga solo.",
                    ).forEach { Text("• $it", color = AppColors.ink2, style = MaterialTheme.typography.bodySmall) }
                }
            }
        }
    }
}
