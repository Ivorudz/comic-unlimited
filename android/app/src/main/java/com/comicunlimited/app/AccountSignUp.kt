package com.comicunlimited.app

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import org.json.JSONArray

/**
 * Conseguir las claves gratis adentro de la app (0.15, como AccountSignUp.swift): la página de Comic Vine o de Metron con
 * una guía arriba. La persona crea su cuenta o entra ahí mismo (la app no completa ni guarda su mail ni su contraseña) y
 * la app reconoce su clave y la guarda sola.
 */
enum class SignUpService(val label: String) {
    COMIC_VINE("Comic Vine"), METRON("Metron");

    /** La primera página. En Metron, si no entraste, esta página lleva sola a la de entrar. */
    val firstPage: String get() = if (this == COMIC_VINE) ComicVineSignUp.keyPage else MetronSignUp.tokensPage

    /** Solo se busca la clave en páginas del propio sitio. */
    fun owns(url: String?): Boolean {
        val uri = runCatching { Uri.parse(url) }.getOrNull() ?: return false
        val hosts = if (this == COMIC_VINE) ComicVineSignUp.hosts else setOf("metron.cloud")
        if (uri.scheme == "https" && uri.host?.lowercase() in hosts) return true
        // Solo en la versión de prueba: un servidor falso.
        return Settings.debuggable && uri.host != null && uri.host == Uri.parse(if (this == COMIC_VINE) Api.comicVine else Api.metron).host
    }
}

/** La pantalla que se muestra arriba de todo (también de la bienvenida). */
object AccountSignUp {
    var open by mutableStateOf<SignUpService?>(null)
}

/** Metron: la clave ("API token") se crea en la página "API Tokens" de tu cuenta y se ve una sola vez. */
object MetronSignUp {
    private val site: String get() = Api.metron.removeSuffix("api/")
    val tokensPage: String get() = site + "accounts/tokens/"
    val signUpPage: String get() = site + "accounts/signup/"

    /** En qué página está la persona: "token|CLAVE|usuario", "tokens", "mail" (falta confirmar), "in" (entró) o "". */
    const val LOOK = """
(function () {
  var icon = document.querySelector('a.navbar-item[href^="/accounts/"] .fa-user');
  var link = icon ? icon.closest('a').getAttribute('href').split('/')[2] : '';
  var user = decodeURIComponent(link || '');
  var fresh = document.querySelector('#new-token-value');
  if (fresh && /^[0-9a-zA-Z_-]{40,200}$/.test(fresh.value)) return 'token|' + fresh.value + '|' + user;
  if (/^\/accounts\/tokens\/?$/.test(location.pathname)) return 'tokens';
  if (/^\/accounts\/account_activation_sent/.test(location.pathname)) return 'mail';
  if (document.querySelector('form[action="/accounts/logout/"]')) return 'in';
  return '';
})()
"""

    /** Toca "Generate Token" en su página, con el nombre de la app (para poder reconocerla y sacarla ahí). */
    const val CREATE = """
(function () {
  var name = document.querySelector('form[method="post"] input[name="name"]');
  if (!name) return false;
  name.value = 'Comic Unlimited (Android)';
  name.form.querySelector('button[type="submit"]').click();
  return true;
})()
"""
}

object ComicVineSignUp {
    /**
     * La página de la clave, siempre nueva. Comic Vine le pide al navegador que la guarde 20 minutos: sin el número del
     * final, después de entrar se seguía viendo la copia de antes ("You must log in…"), como si no hubieras entrado.
     */
    val keyPage: String get() = "${Api.comicVine}?cu=${UUID.randomUUID()}"
    val hosts = setOf("comicvine.gamespot.com", "comicvine.com", "www.comicvine.com")

    /**
     * Busca la clave (40 letras y números) en la página que se ve. Si no está (otra página de Comic Vine, o una copia
     * vieja de la página de la clave), pide la página nueva con la misma sesión. El resultado queda en window.__cuClave.
     */
    const val FIND_KEY = """
(function () {
  window.__cuClave = null;
  var pick = function (doc) {
    if (!doc || !doc.body) return '';
    var parts = [];
    doc.querySelectorAll('input, textarea').forEach(function (e) { parts.push(e.value || e.getAttribute('value') || ''); });
    var walk = doc.createTreeWalker(doc.body, NodeFilter.SHOW_TEXT);
    while (walk.nextNode()) {
      var parent = walk.currentNode.parentElement;
      if (!parent || !/^(script|style|noscript)$/i.test(parent.tagName)) parts.push(walk.currentNode.data);
    }
    var text = parts.join(' \n ');
    if (!/api\s*key/i.test(text)) return '';
    var found = text.match(/(^|[^0-9a-zA-Z])([0-9a-f]{40})(?![0-9a-zA-Z])/i);
    return found ? found[2] : '';
  };
  var here = /^\/api\/?$/.test(location.pathname) ? pick(document) : '';
  if (here) { window.__cuClave = here; return; }
  fetch('/api/?cu=' + Date.now() + Math.random().toString().slice(2), { credentials: 'include', cache: 'no-store' })
    .then(function (r) { return r.ok ? r.text() : ''; })
    .then(function (t) { window.__cuClave = t ? pick(new DOMParser().parseFromString(t, 'text/html')) : ''; })
    .catch(function () { window.__cuClave = ''; });
})();
"""
}

private class AccountSignUpModel(val service: SignUpService, private val scope: CoroutineScope) {
    var web: WebView? = null
    var saved by mutableStateOf(false)
    var checking by mutableStateOf(false)
    var problem by mutableStateOf<String?>(null)
    var loading by mutableStateOf(true)
    var loadFailed by mutableStateOf(false)
    /** Metron: creó la cuenta y falta tocar el link que le mandaron por mail. */
    var needsMail by mutableStateOf(false)
    private var searching = false
    /** Metron: la clave se crea una sola vez por pantalla, y no se insiste en ir a su página. */
    private var createdToken = false
    private var tokenVisits = 0
    /** Claves que Comic Vine no aceptó: no se vuelven a probar solas. */
    private val rejected = mutableSetOf<String>()

    fun open(url: String = service.firstPage) {
        loadFailed = false
        problem = null
        rejected.clear()
        tokenVisits = 0
        web?.loadUrl(url)
    }

    /** Volvió a la app (por ejemplo, del mail de confirmación): se fija de nuevo, sin recargar lo que estaba escribiendo. */
    fun cameBack() {
        if (needsMail) open() else if (!loading) lookForKey()
    }

    private suspend fun run(view: WebView, js: String): String = suspendCancellableCoroutine { next ->
        view.evaluateJavascript(js) { if (next.isActive) next.resume(it.orEmpty()) }
    }

    /** Mira si ya aparece la clave (al terminar de cargar una página y al volver a la app). */
    fun lookForKey() {
        val view = web ?: return
        if (searching || saved || checking || !service.owns(view.url)) return
        searching = true
        scope.launch {
            try {
                if (service == SignUpService.METRON) { lookForMetronToken(view); return@launch }
                run(view, ComicVineSignUp.FIND_KEY)
                repeat(30) {
                    val answer = run(view, "window.__cuClave === undefined ? null : window.__cuClave")
                    if (answer != "null") {
                        val key = answer.trim('"')
                        if (key.length == 40 && key.all { c -> c.isLetterOrDigit() } && key !in rejected) check(key)
                        return@launch
                    }
                    delay(500)
                }
            } finally {
                searching = false
            }
        }
    }

    private suspend fun lookForMetronToken(view: WebView) {
        val found = runCatching { JSONArray("[" + run(view, MetronSignUp.LOOK) + "]").optString(0) }.getOrDefault("")
        val parts = found.split("|", limit = 3)
        needsMail = parts[0] == "mail"
        when {
            parts[0] == "token" && parts.size == 3 -> {
                Settings.saveMetronToken(parts[1], parts[2])
                saved = true
            }
            parts[0] == "tokens" && createdToken ->
                problem = "No pude crear la clave sola. Tocá «Generate Token» en la página y la guardo."
            parts[0] == "tokens" -> { createdToken = true; run(view, MetronSignUp.CREATE) }
            // Ya entró: a la página de las claves.
            parts[0] == "in" && tokenVisits < 3 -> { tokenVisits++; view.loadUrl(MetronSignUp.tokensPage) }
        }
    }

    private suspend fun check(key: String) {
        checking = true
        problem = null
        val invalid = AccountCheck.isInvalidComicVineKey(key)
        checking = false
        if (invalid) {
            rejected += key
            problem = "Comic Vine todavía no acepta tu clave. Si tenés un mail para confirmar la cuenta, confirmalo y tocá «Ir a mi clave»."
        } else {
            // Si no hubo respuesta (sin internet), la clave salió de su propia página: se guarda igual.
            Settings.saveComicVineKey(key)
            saved = true
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
private fun makeWebView(context: Context, model: AccountSignUpModel): WebView = WebView(context).apply {
    settings.javaScriptEnabled = true
    settings.domStorageEnabled = true
    settings.setSupportMultipleWindows(false)   // los links que abren otra ventana se abren en esta misma
    // Metron: siempre la página nueva (en Comic Vine ya lo asegura la dirección).
    if (model.service == SignUpService.METRON) settings.cacheMode = WebSettings.LOAD_NO_CACHE
    CookieManager.getInstance().setAcceptCookie(true)
    webChromeClient = WebChromeClient()
    webViewClient = object : WebViewClient() {
        override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
            model.loading = true
            model.loadFailed = false
        }

        override fun onPageFinished(view: WebView, url: String?) {
            model.loading = false
            CookieManager.getInstance().flush()   // la sesión queda recordada adentro de la app
            model.lookForKey()
        }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (request.isForMainFrame) model.loadFailed = true
        }
    }
    loadUrl(model.service.firstPage)
}

@Composable
fun AccountSignUpScreen(service: SignUpService, onClose: () -> Unit) {
    val context = LocalContext.current
    val uri = LocalUriHandler.current
    val metron = service == SignUpService.METRON
    val scope = rememberCoroutineScope()
    val model = remember { AccountSignUpModel(service, scope) }
    val web = remember { makeWebView(context, model).also { model.web = it } }
    DisposableEffect(Unit) {
        onDispose { model.web = null; web.stopLoading(); web.destroy() }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { model.cameBack() }
    BackHandler { if (!model.saved && web.canGoBack()) web.goBack() else onClose() }

    Surface(color = AppColors.paper, modifier = Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
                IconButton(onClick = onClose) { Icon(Icons.Filled.Close, "Cerrar", tint = AppColors.ink) }
                Text("Tu cuenta de ${service.label}", color = AppColors.ink, fontWeight = FontWeight.Bold,
                     style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                if (!model.saved) IconButton(onClick = { web.reload() }) { Icon(Icons.Filled.Refresh, "Recargar", tint = AppColors.ink) }
            }
            if (model.saved) {
                SavedPage(service, onClose)
                return@Column
            }
            Column(Modifier.fillMaxWidth().background(AppColors.card).padding(horizontal = 16.dp, vertical = 10.dp),
                   verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val problem = model.problem
                when {
                    model.checking -> Text("¡Encontré tu clave! La estoy probando…", color = AppColors.ink, fontWeight = FontWeight.SemiBold,
                                           style = MaterialTheme.typography.bodyMedium)
                    problem != null -> Text(problem, color = AppColors.ink, style = MaterialTheme.typography.bodyMedium)
                    else -> {
                        Text(when {
                                 model.needsMail -> "Metron te mandó un mail. Tocá el link para confirmar la cuenta, volvé acá y entrá."
                                 metron -> "Creá tu cuenta o entrá. Después la app crea tu clave y la guarda sola."
                                 else -> "Creá tu cuenta o entrá. Cuando aparezca tu clave, la app la guarda sola: no hace falta copiar nada."
                             },
                             color = AppColors.ink, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
                        Text(when {
                                 model.needsMail -> "Si no lo ves, mirá en correo no deseado. El link vale 24 horas."
                                 metron -> "La app no guarda tu contraseña de Metron. Si te piden confirmar el mail, confirmalo y volvé acá."
                                 else -> "Si te mandan un mail para confirmar la cuenta, confirmalo, volvé acá y entrá con tu mail y tu contraseña."
                             },
                             color = AppColors.ink2, style = MaterialTheme.typography.bodySmall)
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (metron) {
                        TextButton(onClick = { model.open(MetronSignUp.signUpPage) }) { Text("Crear cuenta", color = AppColors.accent, fontWeight = FontWeight.Bold) }
                        TextButton(onClick = { model.open() }) { Text("Entrar", color = AppColors.accent, fontWeight = FontWeight.Bold) }
                    } else {
                        TextButton(onClick = { model.open() }) { Text("Ir a mi clave", color = AppColors.accent, fontWeight = FontWeight.Bold) }
                        TextButton(onClick = { uri.openUri(ComicVineSignUp.keyPage) }) { Text("Abrir en el navegador", color = AppColors.ink2) }
                    }
                    if (model.loading || model.checking) CircularProgressIndicator(Modifier.padding(start = 8.dp).size(18.dp), color = AppColors.accent, strokeWidth = 2.dp)
                }
            }
            // clipToBounds: sin esto la página se dibuja también arriba de la guía y la tapa.
            Box(Modifier.fillMaxWidth().weight(1f).clipToBounds()) {
                AndroidView(factory = { web }, modifier = Modifier.fillMaxSize())
                if (model.loadFailed) {
                    Column(Modifier.fillMaxSize().background(AppColors.paper).padding(24.dp),
                           verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
                           horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("No se pudo abrir ${service.label}", color = AppColors.ink, fontWeight = FontWeight.ExtraBold,
                             style = MaterialTheme.typography.titleMedium)
                        Text("Revisá tu conexión a internet y probá de nuevo.", color = AppColors.ink2, textAlign = TextAlign.Center)
                        SecondaryButton("Reintentar") { model.open() }
                    }
                }
            }
        }
    }
}

@Composable
private fun SavedPage(service: SignUpService, onClose: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically),
           horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(Icons.Filled.CheckCircle, null, tint = AppColors.accent, modifier = Modifier.size(56.dp))
        Text(if (service == SignUpService.METRON) "¡Listo! Metron quedó conectado" else "¡Listo! Tu clave quedó guardada", color = AppColors.ink, fontWeight = FontWeight.ExtraBold,
             style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        Text("No tenés que hacer nada más. Queda solo en este teléfono.", color = AppColors.ink2, textAlign = TextAlign.Center)
        PrimaryButton("Seguir", onClick = onClose)
    }
}
