package ru.p10.pdd.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.net.http.SslError
import android.os.Bundle
import android.os.Parcel
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.delay

internal enum class LinkRoute { PAGE, EXTERNAL, SYSTEM, BLOCKED }

// Sign-in on these sites refuses embedded browsers.
private val externalSites = listOf(
    "openai.com", "chatgpt.com", "deepseek.com", "openrouter.ai", "perplexity.ai",
)

internal fun linkRoute(url: String): LinkRoute {
    val scheme = url.substringBefore(':', "").lowercase()
    if (scheme == "tel" || scheme == "mailto") return LinkRoute.SYSTEM
    if (scheme != "https") return LinkRoute.BLOCKED
    // Search engines produce addresses that java.net.URI rejects, so only the authority is parsed strictly.
    val rest = url.substringAfter(':')
    if (!rest.startsWith("//")) return LinkRoute.BLOCKED
    val authority = rest.drop(2).takeWhile { it !in "/?#\\" }
    val host = authority.substringBefore(':').lowercase().trimEnd('.')
    if (host.isBlank() || '@' in authority || authority.any(Char::isWhitespace)) return LinkRoute.BLOCKED
    val path = rest.drop(2 + authority.length).substringBefore('#').substringBefore('?')
    return when {
        externalSites.any { host == it || host.endsWith(".$it") } -> LinkRoute.EXTERNAL
        path.endsWith(".pdf", ignoreCase = true) -> LinkRoute.EXTERNAL
        else -> LinkRoute.PAGE
    }
}

/** Cleartext links are common in search results; the same address is tried over HTTPS. */
internal fun secureAddress(url: String): String =
    if (url.startsWith("http://", ignoreCase = true)) "https://" + url.drop(7) else url

/** Opens links from any screen. Every function returns false when the link could not be opened. */
internal class LinkOpener(
    val open: (String) -> Boolean,
    val openExternally: (String) -> Boolean,
)

internal val LocalLinks = staticCompositionLocalOf { LinkOpener({ false }, { false }) }

@Composable
internal fun LinkButton(label: String, url: String, external: Boolean = false) {
    val links = LocalLinks.current
    var failed by remember(url) { mutableStateOf(false) }
    TextButton(onClick = { failed = !(if (external) links.openExternally(url) else links.open(url)) }) { Text(label) }
    if (failed) Text("На телефоне нет приложения для этой ссылки. $url", style = MaterialTheme.typography.bodySmall)
}

private const val MAX_SAVED_HISTORY = 200 * 1024
private const val PATIENCE_MILLIS = 40_000L

private class PageState(var address: String, var history: Bundle? = null) {
    var view: WebView? = null

    fun save(): Bundle = Bundle().apply {
        val current = view
        putString("address", current?.url?.takeIf { linkRoute(it) == LinkRoute.PAGE } ?: address)
        val pages = if (current == null) history else Bundle().also(current::saveState)
        if (pages != null && pages.byteSize() < MAX_SAVED_HISTORY) putBundle("history", pages)
    }
}

private fun Bundle.byteSize(): Int {
    val parcel = Parcel.obtain()
    return try {
        parcel.writeBundle(this)
        parcel.dataSize()
    } finally {
        parcel.recycle()
    }
}

private val pageStateSaver = Saver<PageState, Bundle>(
    save = { it.save() },
    restore = { PageState(it.getString("address").orEmpty(), it.getBundle("history")) },
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun InAppBrowser(address: String, openExternally: (String) -> Boolean, onClose: () -> Unit) {
    val context = LocalContext.current
    val page = rememberSaveable(address, saver = pageStateSaver) { PageState(address) }
    var title by remember { mutableStateOf("") }
    var current by remember { mutableStateOf(page.address) }
    var progress by remember { mutableIntStateOf(0) }
    var error by remember { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    var generation by remember { mutableIntStateOf(0) }
    // Before the first paint WebView shows a black rectangle.
    var painted by remember { mutableStateOf(false) }

    fun leave(url: String) {
        notice = if (openExternally(url)) null else "На телефоне нет браузера, который откроет эту ссылку."
    }
    fun goBack() {
        val view = page.view
        if (view != null && view.canGoBack()) {
            error = null
            view.goBack()
        } else onClose()
    }
    fun reload() {
        error = null
        notice = null
        painted = false
        val view = page.view
        if (view == null) generation++
        else if (view.url.isNullOrBlank() || view.url == "about:blank") view.loadUrl(current)
        else view.reload()
    }
    BackHandler(onBack = ::goBack)
    LaunchedEffect(generation, painted, error) {
        if (!painted && error == null) {
            delay(PATIENCE_MILLIS)
            page.view?.stopLoading()
            error = "Сайт долго не отвечает. Проверьте интернет и повторите."
        }
    }

    Surface(Modifier.fillMaxSize().testTag("browser"), color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.statusBarsPadding().navigationBarsPadding().imePadding()) {
            Row(Modifier.fillMaxWidth().padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(if (error != null) "Страница не открылась" else title.ifBlank { "Загрузка страницы" }, Modifier.semantics { heading() }, maxLines = 1,
                        overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                    Text(hostOf(current), maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodySmall)
                }
                TextButton(onClick = onClose) { Text("Закрыть") }
            }
            FlowRow(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
                TextButton(onClick = ::goBack) { Text("Назад") }
                TextButton(onClick = ::reload) { Text("Обновить") }
                TextButton(onClick = { leave(current) }) { Text("Открыть в браузере") }
            }
            Box(Modifier.fillMaxWidth().height(4.dp)) {
                if (progress in 0..99 && error == null) LinearProgressIndicator(
                    progress = { progress / 100f },
                    modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Загрузка страницы" },
                )
            }
            notice?.let {
                Text(it, Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                    .semantics { liveRegion = LiveRegionMode.Polite })
            }
            // WebView paints outside its own bounds, without the clip it covers the buttons above.
            Box(Modifier.fillMaxWidth().weight(1f).clipToBounds()) {
                key(generation) {
                    val view = remember {
                        runCatching {
                            createWebView(
                                context,
                                onAddress = { current = it },
                                onStart = { error = null; notice = null; progress = 0 },
                                onPainted = { painted = true },
                                onProgress = { progress = it },
                                onTitle = { title = it },
                                onError = { error = it },
                                onNotice = { notice = it },
                                onExternal = ::leave,
                                onSystem = { url ->
                                    val intent = if (url.startsWith("tel:", true)) Intent(Intent.ACTION_DIAL, Uri.parse(url))
                                    else Intent(Intent.ACTION_SENDTO, Uri.parse(url))
                                    if (runCatching { context.startActivity(intent) }.isFailure) {
                                        notice = "На телефоне нет приложения для этой ссылки."
                                    }
                                },
                                onCrash = {
                                    page.view = null
                                    page.history = null
                                    page.address = current
                                    error = "Страница перестала отвечать."
                                },
                            ).also { created ->
                                val restored = page.history?.let(created::restoreState)
                                if (restored == null || restored.size == 0) created.loadUrl(page.address)
                                page.history = null
                                page.view = created
                            }
                        }.getOrNull()
                    }
                    DisposableEffect(view) {
                        onDispose {
                            if (view != null) {
                                if (page.view === view) page.view = null
                                (view.parent as? ViewGroup)?.removeView(view)
                                view.destroy()
                            }
                        }
                    }
                    // A dead renderer leaves the view unusable until «Повторить» creates a new one.
                    if (view != null && page.view === view) {
                        AndroidView({ view }, Modifier.fillMaxSize(), update = {
                            it.visibility = if (error == null && painted) View.VISIBLE else View.INVISIBLE
                        })
                    } else if (error == null) {
                        BrowserError("Встроенный просмотр недоступен на этом телефоне.", { generation++ }) { leave(current) }
                    }
                }
                error?.let { message ->
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
                        BrowserError(message, ::reload) { leave(current) }
                    }
                }
            }
        }
    }
}

@Composable
private fun BrowserError(message: String, retry: () -> Unit, external: () -> Unit) {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(message, Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        Button(onClick = retry) { Text("Повторить") }
        OutlinedButton(onClick = external) { Text("Открыть во внешнем браузере") }
    }
}

private fun hostOf(url: String): String = runCatching { Uri.parse(url).host }.getOrNull().orEmpty()

@SuppressLint("SetJavaScriptEnabled")
private fun createWebView(
    context: Context,
    onAddress: (String) -> Unit,
    onStart: () -> Unit,
    onPainted: () -> Unit,
    onProgress: (Int) -> Unit,
    onTitle: (String) -> Unit,
    onError: (String) -> Unit,
    onNotice: (String) -> Unit,
    onExternal: (String) -> Unit,
    onSystem: (String) -> Unit,
    onCrash: () -> Unit,
): WebView = WebView(context).apply {
    var target = ""
    layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
    settings.apply {
        javaScriptEnabled = true
        domStorageEnabled = true
        javaScriptCanOpenWindowsAutomatically = false
        allowFileAccess = false
        allowContentAccess = false
        setGeolocationEnabled(false)
        mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        builtInZoomControls = true
        displayZoomControls = false
        useWideViewPort = true
        loadWithOverviewMode = true
    }
    CookieManager.getInstance().setAcceptThirdPartyCookies(this, false)
    setDownloadListener { url, _, _, _, _ ->
        onProgress(100)
        if (linkRoute(url).let { it == LinkRoute.PAGE || it == LinkRoute.EXTERNAL }) onExternal(url)
        else onNotice("Файл нельзя скачать по небезопасной ссылке.")
    }
    webChromeClient = object : WebChromeClient() {
        override fun onProgressChanged(view: WebView, newProgress: Int) = onProgress(newProgress)
        override fun onReceivedTitle(view: WebView, title: String?) = onTitle(title.orEmpty())
    }
    webViewClient = object : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val url = request.url.toString()
            if (!request.isForMainFrame) return linkRoute(url) != LinkRoute.PAGE
            val secure = secureAddress(url)
            val route = linkRoute(secure)
            if (route == LinkRoute.PAGE) target = hostOf(secure)
            when {
                route == LinkRoute.PAGE && secure == url -> return false
                route == LinkRoute.PAGE -> view.loadUrl(secure)
                route == LinkRoute.BLOCKED -> onNotice("Переход остановлен: ссылка ведёт за пределы безопасных страниц.")
                // Only a tap may leave the app, a script on the page may not.
                !request.hasGesture() && !request.isRedirect ->
                    onNotice("Страница пыталась открыть другое приложение. Переход остановлен.")
                route == LinkRoute.EXTERNAL -> onExternal(secure)
                else -> onSystem(url)
            }
            return true
        }

        override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
            if (!url.startsWith("https://", true)) {
                if (url != "about:blank") {
                    view.stopLoading()
                    onNotice("Переход остановлен: ссылка ведёт за пределы безопасных страниц.")
                }
                return
            }
            target = hostOf(url)
            onStart()
            onAddress(url)
        }

        override fun onPageCommitVisible(view: WebView, url: String) = onPainted()

        override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
            if (url.startsWith("https://", true)) onAddress(url)
            // A page restored from the history keeps its title without a new title event.
            onTitle(view.title.orEmpty())
        }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (request.isForMainFrame) onError(
                when (error.errorCode) {
                    ERROR_HOST_LOOKUP, ERROR_CONNECT, ERROR_IO -> "Нет связи с сайтом. Проверьте интернет и повторите."
                    ERROR_TIMEOUT -> "Сайт долго не отвечает. Повторите позже."
                    ERROR_FAILED_SSL_HANDSHAKE -> "Сайт не поддерживает безопасное соединение с этим телефоном."
                    else -> "Сайт не ответил. Повторите или откройте страницу в браузере."
                },
            )
        }

        override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
            handler.cancel()
            // Pictures and scripts of other sites are dropped silently, the page itself is not.
            if (target.isEmpty() || hostOf(error.url) == target) {
                onError("Не удалось проверить сертификат сайта. Соединение остановлено.")
            }
        }

        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            onCrash()
            return true
        }
    }
}
