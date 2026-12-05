package app.foldcade

import android.annotation.SuppressLint
import android.app.DownloadManager
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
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
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.doOnAttach
import androidx.lifecycle.Lifecycle
import app.foldcade.language.Meaning
import app.foldcade.language.PromptKey
import app.foldcade.language.WebLink
import app.foldcade.language.WebPageCopy
import app.foldcade.language.WebPageKeyActivity
import app.foldcade.language.promptKeyOf
import app.foldcade.language.webDownloadName
import app.foldcade.language.webInstallHints
import app.foldcade.language.webLink
import app.foldcade.language.webPageHints
import app.foldcade.ui.DialogFrame
import app.foldcade.ui.LocalFoldTheme
import app.foldcade.ui.PageHeader
import app.foldcade.ui.SETTINGS_PAGE_H
import app.foldcade.ui.SETTINGS_PAGE_V
import app.foldcade.ui.control
import kotlinx.coroutines.delay
import java.net.URISyntaxException

class WebPageActivity : WebPageKeyActivity() {
    private val app get() = application as FoldcadeApp
    private val downloads by lazy { getSystemService(DownloadManager::class.java) }
    private val pendingApks = mutableSetOf<Long>()
    private var pendingDownloads by mutableStateOf<Map<Long, String>>(emptyMap())
    private val intentFallbacks = mutableSetOf<String>()
    private var receivingDownloads = false
    private data class InstallQuestion(val id: Long, val fileName: String)
    private var installQuestion by mutableStateOf<InstallQuestion?>(null)
    private var permissionApk by mutableStateOf<Long?>(null)
    private var installerOpen by mutableStateOf(false)
    private val installHandoff get() = permissionApk != null || installerOpen
    private val requestInstallAccess = registerForActivityResult(StartActivityForResult()) {
        val id = permissionApk ?: return@registerForActivityResult
        permissionApk = null
        if (packageManager.canRequestPackageInstalls()) launchInstaller(id)
        else leaveApkInDownloads(id, WebPageCopy.installDenied)
    }
    private val openApkInstaller = registerForActivityResult(StartActivityForResult()) {
        installerOpen = false
        // Installed or cancelled, Android doesn't say which. Either way the file stays in Downloads.
        downloadResult = WebPageCopy.downloaded
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) checkDownloads()
    }
    private var webView by mutableStateOf<WebView?>(null)
    private var webContentVisible by mutableStateOf(false)
    private var pageLoad by mutableIntStateOf(0)
    private var pageLoading by mutableStateOf(true)
    private var currentUrl by mutableStateOf("")
    private var canGoBack by mutableStateOf(false)
    private var keyboardVisible by mutableStateOf(false)
    private var progress by mutableFloatStateOf(0f)
    private var note by mutableStateOf<String?>(null)
    private var downloadResult by mutableStateOf<String?>(null)

    override fun faceMap() = app.shell.model.faceMap
    override fun companionTitle(): String = WebPageCopy.titleForHost(Uri.parse(currentUrl).host)
    override fun companionHints() = when {
        installHandoff -> emptyList()
        installQuestion != null -> webInstallHints(faceMap())
        else -> webPageHints(faceMap(), canGoBack, keyboardVisible)
    }

    override fun webInputCovered() = installQuestion != null || installHandoff

    override fun onMeaningRepeated(meaning: Meaning, repeatCount: Int) {
        if (!webInputCovered()) {
            super.onMeaningRepeated(meaning, repeatCount)
        } else if (repeatCount == 0) {
            when (meaning) {
                Meaning.Activate -> answerInstallQuestion(allow = true)
                Meaning.Back -> answerInstallQuestion(allow = false)
                else -> Unit
            }
        }
    }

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
        if (view?.canGoBack() == true) view.goBack() else finish()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        currentUrl = intent.getStringExtra(URL)?.takeIf { webLink(it) == WebLink.Page } ?: run {
            finish()
            return
        }
        val paint = app.paintFor(app.shell.model.themeIndex)
        val theme = paint.theme
        savedInstanceState?.getLongArray(APK_IDS)?.let { pendingApks.addAll(it.toList()) }
        savedInstanceState?.getStringArrayList(INTENT_FALLBACKS)?.let(intentFallbacks::addAll)
        savedInstanceState?.getBundle(DOWNLOADS)?.let { names ->
            pendingDownloads = names.keySet().associate { it.toLong() to checkNotNull(names.getString(it)) }
        }
        permissionApk = savedInstanceState?.getLong(PERMISSION_APK, -1L)?.takeIf { it >= 0L }
        installerOpen = savedInstanceState?.getBoolean(INSTALLER_OPEN) == true
        val background = theme.background.toArgb()
        window.setBackgroundDrawable(ColorDrawable(background))
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.decorView.setOnApplyWindowInsetsListener { view, insets ->
            keyboardVisible = insets.isVisible(WindowInsets.Type.ime())
            view.onApplyWindowInsets(insets)
        }
        setContent {
            val result = downloadResult
            LaunchedEffect(result) {
                if (result != null) {
                    delay(4_000)
                    downloadResult = null
                }
            }
            val load = pageLoad
            val loading = pageLoading
            var stalled by remember(load, loading) { mutableStateOf(false) }
            LaunchedEffect(load, loading) {
                if (loading) {
                    delay(12_000)
                    stalled = true
                }
            }
            CompositionLocalProvider(LocalFoldTheme provides paint) {
                Box(Modifier.fillMaxSize().background(theme.background).imePadding()) {
                    Column(Modifier.fillMaxSize()) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = SETTINGS_PAGE_H, vertical = SETTINGS_PAGE_V),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            val back = promptKeyOf(faceMap().backKey) ?: PromptKey.FaceB
                            PageHeader(theme, back, companionTitle(), ::goBackInPage)
                            val downloading = pendingDownloads.values.lastOrNull()?.let(WebPageCopy::downloading)
                            val slowPage = WebPageCopy.pageStalled.takeIf { stalled && progress < 1f }
                            (result ?: note ?: downloading ?: slowPage)?.let { message ->
                                BasicText(
                                    message,
                                    modifier = Modifier.weight(1f, fill = false).heightIn(max = 48.dp)
                                        .background(theme.surface, theme.style.shape.control())
                                        .padding(horizontal = 16.dp, vertical = 6.dp),
                                    style = TextStyle(color = theme.onBackground, fontFamily = theme.font, fontSize = theme.style.type.dialogBody),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        Box(Modifier.fillMaxWidth().height(2.dp)) {
                            if (progress < 1f) {
                                Box(Modifier.fillMaxSize().background(theme.surface))
                                Box(Modifier.fillMaxWidth(progress.coerceAtLeast(0.08f)).height(2.dp).background(theme.focus))
                            }
                        }
                        webView?.let { view ->
                            AndroidView(
                                factory = { view.apply { doOnAttach { requestFocus() } } },
                                modifier = Modifier.fillMaxWidth().weight(1f).alpha(if (webContentVisible) 1f else 0f),
                            )
                        }
                    }
                    installQuestion?.let { question ->
                        DialogFrame(
                            app = app,
                            title = WebPageCopy.allowInstalls,
                            body = WebPageCopy.installPermission(question.fileName),
                            buttons = listOf(WebPageCopy.allow, WebPageCopy.notNow),
                            focused = 0,
                            hints = emptyList(),
                            backButton = 1,
                            onButton = { answerInstallQuestion(allow = it == 0) },
                        )
                    }
                }
            }
        }
        hideSystemBars()
        val focus = (theme.focus.toArgb() and 0xFFFFFF).toString(16).padStart(6, '0')
        // WebView startup can block the main thread. Submit the shell's frame before starting it.
        val decor = window.decorView
        decor.viewTreeObserver.registerFrameCommitCallback {
            decor.post {
                if (!isFinishing && !isDestroyed) createWebView(savedInstanceState?.getBundle(WEB_STATE), background, focus)
            }
        }
    }

    private fun createWebView(savedState: Bundle?, background: Int, focus: String) {
        val view = try {
            WebView(this).apply { setBackgroundColor(background) }
        } catch (_: RuntimeException) {
            openBrowser()
            return
        }
        webView = view
        configure(view, focus)
        val history = savedState?.let(view::restoreState)
        if (history == null) view.loadUrl(currentUrl)
        else history.currentItem?.url?.let { currentUrl = it }
        canGoBack = view.canGoBack()
        if (!lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) view.onPause()
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun configure(view: WebView, focus: String) {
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
                if (link == WebLink.Page) return false
                if (request.isForMainFrame) followExternalLink(view, url, link, tapped = request.hasGesture())
                return true
            }

            override fun onPageStarted(view: WebView, url: String, favicon: android.graphics.Bitmap?) {
                if (webLink(url) == WebLink.Page) currentUrl = url
                pageLoad++
                pageLoading = true
                progress = 0f
                note = null
            }

            override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
                if (webLink(url) == WebLink.Page) currentUrl = url
                canGoBack = view.canGoBack()
            }

            override fun onPageCommitVisible(view: WebView, url: String) {
                pageLoading = false
                webContentVisible = true
            }

            override fun onPageFinished(view: WebView, url: String) {
                webContentVisible = true
                view.evaluateJavascript("""
                    (() => {
                        if (!document.head || document.getElementById('foldcade-focus')) return;
                        const style = document.createElement('style');
                        style.id = 'foldcade-focus';
                        style.textContent = ':is(a,button,input,[tabindex]):is(:focus,:focus-visible) {' +
                            'outline: 3px solid #$focus !important; outline-offset: 2px !important; ' +
                            'border-radius: 4px; color-scheme: light dark only; }';
                        document.head.append(style);
                        if (document.activeElement === document.body) {
                            Array.from(document.links).find(link => {
                                const r = link.getBoundingClientRect();
                                return r.width > 4 && r.height > 4 && r.right > 0 && r.bottom > 0 &&
                                    getComputedStyle(link).visibility === 'visible';
                            })?.focus();
                        }
                    })();
                """.trimIndent(), null)
            }

            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                if (request.isForMainFrame && error.description.toString() != "net::ERR_ABORTED") note = WebPageCopy.pageFailed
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

    private fun followExternalLink(view: WebView, url: String, link: WebLink, tapped: Boolean) {
        note = if (link is WebLink.AndroidIntent) {
            val parsed = try {
                Intent.parseUri(url, Intent.URI_INTENT_SCHEME)
            } catch (_: URISyntaxException) {
                null
            }
            val data = parsed?.data
            val target = data?.toString()?.let(::webLink)
            // Only carry the destination and package from a site's intent. A web address goes to an
            // app that claims it, never to a browser: that would leave this page and its Back.
            if (data != null && target == WebLink.External && startExternal(browsable(data).setPackage(parsed.`package`))) return
            if (data != null && target == WebLink.Page && startExternal(
                    browsable(data).setPackage(parsed.`package`).addFlags(Intent.FLAG_ACTIVITY_REQUIRE_NON_BROWSER),
                )
            ) return
            // With no app named, the web address itself is the page to show.
            val fallback = link.fallbackUrl ?: data?.toString()?.takeIf { target == WebLink.Page && parsed.`package` == null }
            // Each fallback loads once, so a page that redirects to its intent again can't hold Back.
            // Only a tap on that same link tries it again.
            if (tapped && fallback != null) intentFallbacks.remove(fallback)
            if (fallback != null && fallback != currentUrl && intentFallbacks.add(fallback)) {
                // Leave the intercepted navigation before starting the fallback.
                view.post { if (webView === view && !isFinishing) view.loadUrl(fallback) }
                return
            }
            WebPageCopy.unhandledLink(data?.scheme, data?.host, parsed?.`package`)
        } else {
            val uri = Uri.parse(url)
            if (link == WebLink.External && startExternal(browsable(uri))) return
            WebPageCopy.unhandledLink(uri.scheme, uri.host)
        }
        progress = 1f
    }

    private fun browsable(uri: Uri): Intent = Intent(Intent.ACTION_VIEW, uri.normalizeScheme())
        .addCategory(Intent.CATEGORY_BROWSABLE)

    override fun openBrowser() {
        val uri = Uri.parse(currentUrl)
        if (startExternal(browsable(uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))) finish()
        else note = WebPageCopy.unhandledLink(uri.scheme, uri.host)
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
            downloadResult = WebPageCopy.downloadFailed
            return
        }
        val uri = Uri.parse(url)
        val name = webDownloadName(URLUtil.guessFileName(url, disposition, mimeType), uri.lastPathSegment)
        val apk = mimeType.equals(APK_MIME, ignoreCase = true) || name.endsWith(".apk", ignoreCase = true)
        try {
            val request = DownloadManager.Request(uri)
                .setTitle(name)
                .setMimeType(if (apk) APK_MIME else mimeType)
                .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name)
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            CookieManager.getInstance().getCookie(url)?.let { request.addRequestHeader("Cookie", it) }
            userAgent?.let { request.addRequestHeader("User-Agent", it) }
            val id = downloads.enqueue(request)
            if (apk) pendingApks += id
            note = null
            downloadResult = null
            pendingDownloads += id to name
        } catch (_: RuntimeException) {
            downloadResult = WebPageCopy.downloadFailed
        }
    }

    private val downloadReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val id = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1L)
            if ((id in pendingApks || id in pendingDownloads) && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                checkDownloads()
            }
        }
    }

    private fun checkDownloads() {
        val ids = (pendingDownloads.keys + pendingApks).toMutableSet()
        if (ids.isEmpty() || isFinishing) return
        var readyApk: InstallQuestion? = null
        var completed = false
        val query = DownloadManager.Query().setFilterById(*ids.toLongArray())
        downloads.query(query)?.use { rows ->
            val idColumn = rows.getColumnIndexOrThrow(DownloadManager.COLUMN_ID)
            val statusColumn = rows.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)
            val titleColumn = rows.getColumnIndexOrThrow(DownloadManager.COLUMN_TITLE)
            while (rows.moveToNext()) {
                val id = rows.getLong(idColumn)
                val status = rows.getInt(statusColumn)
                if (status == DownloadManager.STATUS_FAILED) continue
                ids.remove(id)
                if (status == DownloadManager.STATUS_SUCCESSFUL) {
                    if (id in pendingDownloads) {
                        pendingDownloads -= id
                        completed = true
                    }
                    if (id in pendingApks && readyApk == null) readyApk = InstallQuestion(id, rows.getString(titleColumn))
                }
            }
        } ?: return
        // Failed and deleted downloads both leave the queue.
        if (ids.isNotEmpty()) {
            pendingDownloads -= ids
            pendingApks.removeAll(ids)
            if (installQuestion?.id in ids) installQuestion = null
            downloadResult = WebPageCopy.downloadFailed
        } else if (completed) downloadResult = WebPageCopy.downloaded

        val apk = readyApk ?: return
        if (installHandoff || installQuestion != null) return
        if (packageManager.canRequestPackageInstalls()) launchInstaller(apk.id)
        else installQuestion = apk
    }

    private fun answerInstallQuestion(allow: Boolean) {
        val id = installQuestion?.id ?: return
        installQuestion = null
        if (!allow) {
            leaveApkInDownloads(id, WebPageCopy.downloaded)
        } else if (packageManager.canRequestPackageInstalls()) {
            launchInstaller(id)
        } else {
            val permission = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.fromParts("package", packageName, null))
            permissionApk = id
            if (!launchInstallScreen(requestInstallAccess, permission)) {
                permissionApk = null
                leaveApkInDownloads(id, WebPageCopy.installDenied)
            }
        }
    }

    private fun leaveApkInDownloads(id: Long, message: String) {
        pendingApks.remove(id)
        downloadResult = message
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) checkDownloads()
    }

    private fun launchInstaller(id: Long) {
        pendingApks.remove(id)
        val uri = downloads.getUriForDownloadedFile(id)
        if (uri == null) {
            downloadResult = WebPageCopy.downloadFailed
            return
        }
        val installer = Intent(Intent.ACTION_VIEW).setDataAndType(uri, APK_MIME)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        installerOpen = true
        if (!launchInstallScreen(openApkInstaller, installer)) {
            installerOpen = false
            downloadResult = WebPageCopy.installerUnavailable
        }
    }

    private fun launchInstallScreen(launcher: ActivityResultLauncher<Intent>, intent: Intent): Boolean = try {
        launcher.launch(intent)
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }

    override fun onStart() {
        super.onStart()
        if (isFinishing) return
        app.settingsPageActivity = this
        app.noteSettingsPage(this)
        registerReceiver(downloadReceiver, IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE), RECEIVER_EXPORTED)
        receivingDownloads = true
    }

    override fun onResume() {
        super.onResume()
        webView?.onResume()
        checkDownloads()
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
        // Android's permission switch hands back with Back, so its companion stays. The installer can
        // open the new app on top instead, so that screen is another app's like any other.
        if (permissionApk == null) app.settingsPageCovered(this)
        super.onStop()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        webView?.let { view -> outState.putBundle(WEB_STATE, Bundle().apply { view.saveState(this) }) }
        outState.putLongArray(APK_IDS, pendingApks.toLongArray())
        outState.putStringArrayList(INTENT_FALLBACKS, ArrayList(intentFallbacks))
        outState.putBundle(DOWNLOADS, Bundle().apply {
            pendingDownloads.forEach { (id, name) -> putString(id.toString(), name) }
        })
        permissionApk?.let { outState.putLong(PERMISSION_APK, it) }
        outState.putBoolean(INSTALLER_OPEN, installerOpen)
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
        private const val INTENT_FALLBACKS = "webPageIntentFallbacks"
        private const val DOWNLOADS = "webPageDownloads"
        private const val PERMISSION_APK = "webPagePermissionApk"
        private const val INSTALLER_OPEN = "webPageInstallerOpen"
        private const val APK_MIME = "application/vnd.android.package-archive"
    }
}
