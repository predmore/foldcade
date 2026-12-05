package app.foldcade

import android.annotation.SuppressLint
import android.app.DownloadManager
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.view.KeyEvent
import android.view.ViewGroup
import android.view.WindowInsets
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.URLUtil
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import app.foldcade.language.PromptKey
import app.foldcade.language.WebLink
import app.foldcade.language.WebPageCopy
import app.foldcade.language.WebPageKeyActivity
import app.foldcade.language.promptKeyOf
import app.foldcade.language.webLink
import app.foldcade.language.webPageHints
import app.foldcade.ui.LocalFoldTheme
import app.foldcade.ui.PageHeader
import kotlinx.coroutines.delay
import java.net.URISyntaxException

class WebPageActivity : WebPageKeyActivity() {
    private val app get() = application as FoldcadeApp
    private val downloads by lazy { getSystemService(DownloadManager::class.java) }
    private val pendingApks = mutableSetOf<Long>()
    private val intentFallbacks = mutableSetOf<String>()
    private var receivingDownloads = false
    private var webView by mutableStateOf<WebView?>(null)
    private var currentUrl by mutableStateOf("")
    private var canGoBack by mutableStateOf(false)
    private var progress by mutableFloatStateOf(0f)
    private var note by mutableStateOf<String?>(null)
    private var downloadNote by mutableStateOf<String?>(null)

    override fun faceMap() = app.shell.model.faceMap
    override fun companionTitle(): String = Uri.parse(currentUrl).host ?: WebPageCopy.title
    override fun companionHints() = webPageHints(faceMap(), canGoBack)

    override fun sendWebKey(event: KeyEvent) {
        webView?.let { view ->
            if (!view.hasFocus()) view.requestFocus()
            view.dispatchKeyEvent(event)
        }
    }

    override fun goBackInPage() {
        val insets = window.decorView.rootWindowInsets
        if (insets?.isVisible(WindowInsets.Type.ime()) == true) {
            window.insetsController?.hide(WindowInsets.Type.ime())
            return
        }
        val view = webView
        if (view?.canGoBack() == true) {
            intentFallbacks.clear()
            view.goBack()
        } else finish()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        currentUrl = intent.getStringExtra(URL)?.takeIf { webLink(it) == WebLink.Page } ?: run {
            finish()
            return
        }
        val paint = app.paintFor(app.shell.model.themeIndex)
        val theme = paint.theme
        webView = try {
            WebView(this).apply { setBackgroundColor(theme.background.toArgb()) }
        } catch (_: RuntimeException) {
            openBrowser()
            if (isFinishing) return
            null
        }
        webView?.let { view ->
            configure(view)
            val history = savedInstanceState?.getBundle(WEB_STATE)?.let(view::restoreState)
            if (history == null) view.loadUrl(currentUrl)
            else history.currentItem?.url?.let { currentUrl = it }
            canGoBack = view.canGoBack()
        }
        savedInstanceState?.getLongArray(APK_IDS)?.let { pendingApks.addAll(it.toList()) }
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContent {
            val startedDownload = downloadNote
            LaunchedEffect(startedDownload) {
                if (startedDownload != null) {
                    delay(4_000)
                    downloadNote = null
                }
            }
            CompositionLocalProvider(LocalFoldTheme provides paint) {
                Column(Modifier.fillMaxSize().background(theme.background).imePadding()) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        val back = promptKeyOf(faceMap().backKey) ?: PromptKey.FaceB
                        PageHeader(theme, back, companionTitle(), ::goBackInPage)
                        (note ?: startedDownload)?.let { message ->
                            BasicText(
                                message,
                                style = TextStyle(color = theme.onBackground, fontFamily = theme.font, fontSize = theme.style.type.hint),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    Box(Modifier.fillMaxWidth().height(2.dp)) {
                        if (progress < 1f) {
                            Box(Modifier.fillMaxSize().background(theme.surface))
                            Box(Modifier.fillMaxWidth(progress).height(2.dp).background(theme.focus))
                        }
                    }
                    webView?.let { view ->
                        AndroidView(factory = { view }, modifier = Modifier.fillMaxWidth().weight(1f))
                    }
                }
            }
        }
        hideSystemBars()
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun configure(view: WebView) {
        view.isFocusableInTouchMode = true
        view.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            @Suppress("DEPRECATION")
            allowFileAccessFromFileURLs = false
            @Suppress("DEPRECATION")
            allowUniversalAccessFromFileURLs = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            setAlgorithmicDarkeningAllowed(true)
            useWideViewPort = true
            loadWithOverviewMode = true
        }
        view.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val url = request.url.toString()
                val link = webLink(url)
                if (request.isForMainFrame && request.hasGesture()) intentFallbacks.clear()
                if (link == WebLink.Page) return false
                if (request.isForMainFrame) followExternalLink(view, url, link)
                return true
            }

            override fun onPageStarted(view: WebView, url: String, favicon: android.graphics.Bitmap?) {
                if (webLink(url) == WebLink.Page) currentUrl = url
                progress = 0f
                note = null
            }

            override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
                if (webLink(url) == WebLink.Page) currentUrl = url
                canGoBack = view.canGoBack()
            }

            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                if (request.isForMainFrame) note = WebPageCopy.pageFailed
            }

            override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, error: WebResourceResponse) {
                if (request.isForMainFrame) note = WebPageCopy.pageFailed
            }

            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                releaseWebView()
                canGoBack = false
                progress = 1f
                note = WebPageCopy.pageFailed
                return true
            }
        }
        view.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, newProgress: Int) {
                progress = newProgress / 100f
            }
        }
        view.setDownloadListener { url, userAgent, disposition, mimeType, _ ->
            download(url, userAgent, disposition, mimeType)
        }
    }

    private fun followExternalLink(view: WebView, url: String, link: WebLink) {
        if (link is WebLink.AndroidIntent) {
            val fallback = link.fallbackUrl
            if (fallback != null && fallback != currentUrl && intentFallbacks.add(fallback)) {
                // Leave the intercepted navigation before starting the fallback.
                view.post { if (webView === view && !isFinishing) view.loadUrl(fallback) }
                return
            }
            val parsed = try {
                Intent.parseUri(url, Intent.URI_INTENT_SCHEME)
            } catch (_: URISyntaxException) {
                null
            }
            val data = parsed?.data
            val target = data?.toString()?.let(::webLink)
            if (data != null && (target == WebLink.External || target == WebLink.Page)) {
                // Only carry the destination and package from a site's intent.
                if (startExternal(browsable(data).setPackage(parsed.`package`))) return
            }
        } else if (link == WebLink.External && startExternal(browsable(Uri.parse(url)))) return
        note = WebPageCopy.noLinkApp
        downloadNote = null
        progress = 1f
    }

    private fun browsable(uri: Uri): Intent = Intent(Intent.ACTION_VIEW, uri.normalizeScheme())
        .addCategory(Intent.CATEGORY_BROWSABLE)

    override fun openBrowser() {
        if (startExternal(browsable(Uri.parse(currentUrl)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))) finish()
        else note = WebPageCopy.noLinkApp
    }

    private fun startExternal(intent: Intent): Boolean = try {
        startActivity(intent)
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }

    private fun download(url: String, userAgent: String?, disposition: String?, mimeType: String?) {
        if (webLink(url) != WebLink.Page) {
            note = WebPageCopy.downloadFailed
            return
        }
        val name = URLUtil.guessFileName(url, disposition, mimeType).substringAfterLast('/').substringAfterLast('\\')
        try {
            val request = DownloadManager.Request(Uri.parse(url))
                .setTitle(name)
                .setMimeType(mimeType)
                .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name)
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            CookieManager.getInstance().getCookie(url)?.let { request.addRequestHeader("Cookie", it) }
            userAgent?.let { request.addRequestHeader("User-Agent", it) }
            val id = downloads.enqueue(request)
            if (mimeType.equals(APK_MIME, ignoreCase = true) || name.endsWith(".apk", ignoreCase = true)) pendingApks += id
            note = null
            downloadNote = WebPageCopy.downloading(name)
        } catch (_: RuntimeException) {
            note = WebPageCopy.downloadFailed
        }
    }

    private val downloadReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val id = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1L)
            if (id !in pendingApks || isFinishing || !lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return
            // The provider sends this broadcast. Only open our own completed downloads.
            val uri = downloads.getUriForDownloadedFile(id) ?: return
            pendingApks.remove(id)
            val installer = Intent(Intent.ACTION_VIEW).setDataAndType(uri, APK_MIME)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            if (!startExternal(installer)) note = WebPageCopy.installerUnavailable
        }
    }

    override fun onStart() {
        super.onStart()
        if (isFinishing) return
        app.settingsPageActivity = this
        app.noteSettingsPage(this)
        if (webView != null) {
            registerReceiver(downloadReceiver, IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE), RECEIVER_EXPORTED)
            receivingDownloads = true
        }
    }

    override fun onResume() {
        super.onResume()
        webView?.onResume()
    }

    override fun onPause() {
        webView?.onPause()
        super.onPause()
    }

    override fun onStop() {
        if (receivingDownloads) {
            unregisterReceiver(downloadReceiver)
            receivingDownloads = false
        }
        app.settingsPageCovered(this)
        super.onStop()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        webView?.let { view -> outState.putBundle(WEB_STATE, Bundle().apply { view.saveState(this) }) }
        outState.putLongArray(APK_IDS, pendingApks.toLongArray())
        super.onSaveInstanceState(outState)
    }

    private fun releaseWebView() {
        val view = webView ?: return
        webView = null
        (view.parent as? ViewGroup)?.removeView(view)
        view.destroy()
    }

    override fun onDestroy() {
        if (app.settingsPageActivity === this) app.settingsPageActivity = null
        releaseWebView()
        super.onDestroy()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    companion object {
        internal const val URL = "webPageUrl"
        private const val WEB_STATE = "webPageState"
        private const val APK_IDS = "webPageApkIds"
        private const val APK_MIME = "application/vnd.android.package-archive"
    }
}
