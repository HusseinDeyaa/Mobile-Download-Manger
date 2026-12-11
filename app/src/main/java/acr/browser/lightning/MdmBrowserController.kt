package acr.browser.lightning.mdm

import acr.browser.lightning.R
import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.ActivityManager
import android.app.NotificationManager
import android.app.PictureInPictureParams
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.net.ConnectivityManager
import android.net.Network
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.print.PrintAttributes
import android.print.PrintManager
import android.provider.Settings
import android.speech.tts.TextToSpeech
import android.util.Base64
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.JavascriptInterface
import android.webkit.JsPromptResult
import android.webkit.PermissionRequest
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.Toast
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import java.util.UUID

object MdmDownloadInterceptor {
    var onIntercept: ((url: String, userAgent: String?, cd: String?, mime: String?, len: Long) -> Unit)? = null
}

@SuppressLint("SetJavaScriptEnabled")
class MdmBrowserController(
    private val activity: Activity,
    private val launchFileChooser: (Intent) -> Unit,
    private val isIncognitoLaunch: Boolean = false,
    private val onIptvFullscreenChanged: (Boolean) -> Unit = {},
    private val onTabCountChanged: (Int) -> Unit = {},
) {
    private val mainScope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private val appCtx = activity.applicationContext
    private val prefs = activity.getSharedPreferences("mdm_bridge_prefs", Context.MODE_PRIVATE)
    private val inspectToken = "__MDM_INSPECT_${UUID.randomUUID()}__"

    val rootFrame = FrameLayout(activity)
    private val uiWebView = WebView(activity)
    private val nativeBrowserContainer = FrameLayout(activity)
    private val customViewContainer = FrameLayout(activity)

    private val gamepadView by lazy {
        MdmPs2GamepadView(
            context = activity,
            activeWebViewProvider = { nativeTabs[activeTabId] },
            onCloseClicked = {
                gamepadVisible = false
                updateNativeContainerVisibility()
                evalJs("if(window.onNativeGamepadClosed) window.onNativeGamepadClosed();")
            }
        )
    }

    private val nativeTabs = LinkedHashMap<String, WebView>()
    private val incognitoTabIds = HashSet<String>()
    private var activeTabId: String? = null
    private var topBarHeightDp = 92f
    private var browserOverlayActive = false
    private var nativeBrowserPaused = false
    private var gamepadVisible = false
    private var touchEditEnabled = false
    private var lightningShowingRealWebPage = false
    private var forceVisibleForDownload = false

    private var customView: View? = null
    private var customViewCallback: WebChromeClient.CustomViewCallback? = null
    private var filePathCallback: ValueCallback<Array<Uri>>? = null

    private var adBlockerEnabled = true
    private var snifferEnabled = true
    private var desktopMode = false
    private var pageDarkMode = false
    private var jsEnabled = true
    private var backgroundPlay = false
    private var disabledAdHosts = emptySet<String>()
    private var customAdFilters = emptyList<String>()
    private var forceContextHosts = emptySet<String>()
    private var userscriptsJson = "[]"
    private var cachedLogoDataUrl: String? = null

    private var tts: TextToSpeech? = null
    private var uiReady = false
    private var pendingLaunchUrl: String? = null

    private val downloadEngine = MdmDownloadEngine(
        context = appCtx,
        onProgress = { id, dl, total, speed ->
            evalJs("if(window.onNativeDownloadProgress) window.onNativeDownloadProgress(${JSONObject.quote(id)}, $dl, $total, $speed, null);")
        },
        onCompleted = { id, totalBytes, _ ->
            evalJs("if(window.onNativeDownloadCompleted) window.onNativeDownloadCompleted(${JSONObject.quote(id)}, $totalBytes);")
        },
        onError = { id, msg ->
            evalJs("if(window.onNativeDownloadError) window.onNativeDownloadError(${JSONObject.quote(id)}, ${JSONObject.quote(msg)});")
        },
        onPermissionRequired = {
            mainScope.launch {
                Toast.makeText(activity, "يجب منح إذن الوصول إلى الملفات أولاً للتحميل!", Toast.LENGTH_LONG).show()
                evalJs("if(typeof openBgPermissionsModal==='function') openBgPermissionsModal();")
            }
        },
        onFloatProgress = { _, _, _ -> }
    )

    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private var notifReceiver: BroadcastReceiver? = null

    fun createEmbeddedView(initialUrl: String?): View {
        pendingLaunchUrl = initialUrl
        rootFrame.setBackgroundColor(Color.WHITE)

        MdmDownloadInterceptor.onIntercept = { url, _, cd, mime, len ->
            mainScope.launch {
                val quickName = downloadEngine.resolveBestFileName(url, cd, mime, ByteArray(0))
                forceVisibleForDownload = true
                nativeBrowserPaused = true
                updateRootVisibility()
                updateNativeContainerVisibility()
                evalJs(
                    "if(window.onNativeDownloadIntercept) window.onNativeDownloadIntercept(" +
                        "${JSONObject.quote(url)}, ${JSONObject.quote(quickName)}, $len);"
                )
            }
        }

        uiWebView.apply {
            setBackgroundColor(Color.TRANSPARENT)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.databaseEnabled = true
            settings.allowFileAccess = true
            settings.allowContentAccess = true
            @Suppress("DEPRECATION")
            settings.allowFileAccessFromFileURLs = true
            @Suppress("DEPRECATION")
            settings.allowUniversalAccessFromFileURLs = true
            settings.mediaPlaybackRequiresUserGesture = false
            settings.useWideViewPort = true
            settings.loadWithOverviewMode = true
            addJavascriptInterface(MdmAndroidBridge(), "Android")
            webChromeClient = object : WebChromeClient() {
                override fun onPermissionRequest(request: PermissionRequest?) {
                    request?.deny()
                    mainScope.launch {
                        Toast.makeText(activity, "تم رفض الوصول إلى الكاميرا والميكروفون حفاظاً على خصوصيتك", Toast.LENGTH_SHORT).show()
                    }
                }

                override fun onGeolocationPermissionsShowPrompt(
                    origin: String?,
                    callback: GeolocationPermissions.Callback?
                ) {
                    callback?.invoke(origin, false, false)
                }

                override fun onShowFileChooser(
                    webView: WebView?,
                    callback: ValueCallback<Array<Uri>>?,
                    params: FileChooserParams?
                ): Boolean {
                    filePathCallback?.onReceiveValue(null)
                    filePathCallback = callback
                    return try {
                        val intent = Intent(Intent.ACTION_GET_CONTENT).apply {
                            addCategory(Intent.CATEGORY_OPENABLE)
                            type = "*/*"
                            if (params?.mode == FileChooserParams.MODE_OPEN_MULTIPLE) {
                                putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                            }
                        }
                        launchFileChooser(intent)
                        true
                    } catch (_: Exception) {
                        filePathCallback = null
                        false
                    }
                }
            }
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    uiReady = true
                    val openUrl = pendingLaunchUrl
                    pendingLaunchUrl = null
                    if (!openUrl.isNullOrBlank()) {
                        evalJs("if(typeof openUrlFromTopBar==='function') openUrlFromTopBar(${JSONObject.quote(openUrl)}); else openInternalBrowser(${JSONObject.quote(openUrl)});")
                    } else if (isIncognitoLaunch) {
                        evalJs("openInternalBrowser(); openNewBrowserTab('https://www.google.com', true);")
                    }
                }
            }
            loadUrl("file:///android_asset/index.html")
        }

        nativeBrowserContainer.apply {
            setBackgroundColor(Color.WHITE)
            visibility = View.GONE
        }

        gamepadView.visibility = View.GONE

        customViewContainer.apply {
            setBackgroundColor(Color.BLACK)
            visibility = View.GONE
        }

        rootFrame.addView(
            uiWebView,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )
        rootFrame.addView(
            nativeBrowserContainer,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT).apply {
                topMargin = dpToPx(topBarHeightDp)
            }
        )
        rootFrame.addView(
            gamepadView,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )
        rootFrame.addView(
            customViewContainer,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )

        registerNetworkObserver()
        registerNotifReceiver()
        updateRootVisibility()
        return rootFrame
    }

    fun openUrlInNewMdmTab(url: String) {
        if (url.isBlank()) return
        lightningShowingRealWebPage = false
        forceVisibleForDownload = false
        updateRootVisibility()
        if (uiReady) {
            evalJs("if(typeof openUrlFromTopBar==='function') openUrlFromTopBar(${JSONObject.quote(url)}); else openNewBrowserTab(${JSONObject.quote(url)}, false);")
        } else {
            pendingLaunchUrl = url
        }
    }

    fun returnToMdmHome() {
        lightningShowingRealWebPage = false
        forceVisibleForDownload = false
        gamepadVisible = false
        gamepadView.resetAllInputs()
        onIptvFullscreenChanged(false)
        updateRootVisibility()
        if (uiReady) {
            evalJs("if(typeof returnToMdmMainHome==='function') returnToMdmMainHome(); else closeInternalBrowser();")
        }
    }

    fun openTabsManager() {
        lightningShowingRealWebPage = false
        updateRootVisibility()
        if (uiReady) {
            evalJs("if(typeof openTabsManagerModal==='function') openTabsManagerModal();")
        }
    }

    private fun registerNotifReceiver() {
        if (notifReceiver != null) return
        val r = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (intent == null) return
                val act = intent.getStringExtra("action")
                val tid = intent.getStringExtra("taskId") ?: return
                val nid = intent.getIntExtra("notifId", -1)
                downloadEngine.pauseDownload(tid)
                if (act == "stop") {
                    if (nid > 0) {
                        (appCtx.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager)?.cancel(nid)
                    }
                    evalJs("if(window.onNativeNotificationStop) window.onNativeNotificationStop(${JSONObject.quote(tid)});")
                } else {
                    evalJs("if(window.onNativeNotificationPause) window.onNativeNotificationPause(${JSONObject.quote(tid)});")
                }
            }
        }
        notifReceiver = r
        runCatching {
            ContextCompat.registerReceiver(
                appCtx,
                r,
                IntentFilter(MdmDownloadEngine.ACTION_NOTIF_BTN),
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
        }
    }

    fun onLightningWebPageActive(isRealWebPage: Boolean) {
        lightningShowingRealWebPage = isRealWebPage
        if (isRealWebPage) {
            forceVisibleForDownload = false
        }
        updateRootVisibility()
    }

    fun isVisible(): Boolean = rootFrame.visibility == View.VISIBLE

    private fun updateRootVisibility() {
        val shouldShow = !lightningShowingRealWebPage || forceVisibleForDownload
        rootFrame.visibility = if (shouldShow) View.VISIBLE else View.GONE
    }

    fun onNewIntentUrl(url: String?) {
        if (url.isNullOrBlank()) return
        openUrlInNewMdmTab(url)
    }

    fun onFileChooserResult(resultCode: Int, data: Intent?) {
        val cb = filePathCallback ?: return
        filePathCallback = null
        if (resultCode != Activity.RESULT_OK || data == null) {
            cb.onReceiveValue(null)
            return
        }
        val clip = data.clipData
        if (clip != null && clip.itemCount > 0) {
            val uris = Array(clip.itemCount) { i -> clip.getItemAt(i).uri }
            cb.onReceiveValue(uris)
            return
        }
        val uris = WebChromeClient.FileChooserParams.parseResult(resultCode, data)
        cb.onReceiveValue(uris)
    }

    fun handleBackPressed(onUnhandledBack: () -> Unit) {
        if (customView != null) {
            exitFullscreen()
            return
        }
        if (forceVisibleForDownload && lightningShowingRealWebPage) {
            forceVisibleForDownload = false
            updateRootVisibility()
            return
        }
        uiWebView.evaluateJavascript("window.handleAndroidBack ? window.handleAndroidBack() : 'exit';") { raw ->
            val cleaned = raw?.trim('"', ' ') ?: "exit"
            if (cleaned == "exit") {
                onUnhandledBack()
            }
        }
    }

    fun onResume() {
        uiWebView.onResume()
        nativeTabs[activeTabId]?.onResume()
        evalJs("if(window.onNativePermissionsUpdated) window.onNativePermissionsUpdated();")
    }

    fun onPause() {
        gamepadView.resetAllInputs()
        if (!backgroundPlay) {
            nativeTabs[activeTabId]?.onPause()
        }
        CookieManager.getInstance().flush()
    }

    fun onDestroy() {
        gamepadView.resetAllInputs()
        onIptvFullscreenChanged(false)
        MdmDownloadInterceptor.onIntercept = null
        notifReceiver?.let { runCatching { appCtx.unregisterReceiver(it) } }
        notifReceiver = null
        unregisterNetworkObserver()
        tts?.stop()
        tts?.shutdown()
        downloadEngine.shutdown()
        nativeTabs.values.forEach { wv ->
            runCatching {
                wv.stopLoading()
                wv.destroy()
            }
        }
        nativeTabs.clear()
        uiWebView.destroy()
        mainScope.cancel()
    }

    private fun updateNativeContainerVisibility() {
        val lp = nativeBrowserContainer.layoutParams as FrameLayout.LayoutParams
        val targetMargin = dpToPx(topBarHeightDp)
        if (lp.topMargin != targetMargin) {
            lp.topMargin = targetMargin
            nativeBrowserContainer.layoutParams = lp
        }
        val shouldShow = browserOverlayActive && !nativeBrowserPaused && activeTabId != null
        nativeBrowserContainer.visibility = if (shouldShow) View.VISIBLE else View.GONE
        gamepadView.visibility = if (shouldShow && gamepadVisible) View.VISIBLE else View.GONE
    }

    private fun applyTouchInspectJs(wv: WebView?, enable: Boolean) {
        wv ?: return
        val js = if (enable) {
            """
            (function(){
                if(window._mdmInspectClick) document.removeEventListener('click', window._mdmInspectClick, true);
                window._mdmInspectClick = function(e){
                    e.preventDefault();
                    e.stopPropagation();
                    window.prompt(${JSONObject.quote(inspectToken)}, e.target ? e.target.outerHTML : '');
                };
                document.addEventListener('click', window._mdmInspectClick, true);
            })();
            """.trimIndent()
        } else {
            """
            (function(){
                if(window._mdmInspectClick){
                    document.removeEventListener('click', window._mdmInspectClick, true);
                    window._mdmInspectClick = null;
                }
            })();
            """.trimIndent()
        }
        wv.evaluateJavascript(js, null)
    }

    private fun getOrCreateNativeTab(tabId: String, isIncognito: Boolean): WebView {
        nativeTabs[tabId]?.let { return it }
        if (isIncognito) incognitoTabIds.add(tabId)

        val wv = WebView(activity).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            applyTabSettings(this)

            setDownloadListener { url, _, contentDisposition, mimeType, contentLength ->
                if (url.isNullOrBlank()) return@setDownloadListener
                if (isRestrictedVideoUrl(url) || isRestrictedVideoUrl(this.url)) {
                    mainScope.launch { Toast.makeText(activity, "التنزيل من YouTube غير مدعوم حسب سياسات المتجر", Toast.LENGTH_SHORT).show() }
                    return@setDownloadListener
                }
                mainScope.launch {
                    val quickName = downloadEngine.resolveBestFileName(url, contentDisposition, mimeType, ByteArray(0))
                    nativeBrowserPaused = true
                    updateNativeContainerVisibility()
                    evalJs(
                        "if(window.onNativeDownloadIntercept) window.onNativeDownloadIntercept(" +
                            "${JSONObject.quote(url)}, ${JSONObject.quote(quickName)}, $contentLength);"
                    )
                }
            }

            setOnLongClickListener {
                val res = hitTestResult
                val extra = res.extra ?: return@setOnLongClickListener false
                val link = if (res.type == WebView.HitTestResult.SRC_ANCHOR_TYPE || res.type == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE) extra else ""
                val img = if (res.type == WebView.HitTestResult.IMAGE_TYPE || res.type == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE) extra else ""
                if (link.isNotEmpty() || img.isNotEmpty()) {
                    nativeBrowserPaused = true
                    updateNativeContainerVisibility()
                    evalJs("if(window.onNativeContextMenu) window.onNativeContextMenu(${JSONObject.quote(link)}, ${JSONObject.quote(img)}, '', '');")
                    true
                } else false
            }

            webChromeClient = object : WebChromeClient() {
                override fun onJsPrompt(
                    view: WebView?,
                    url: String?,
                    message: String?,
                    defaultValue: String?,
                    result: JsPromptResult?
                ): Boolean {
                    if (message == inspectToken) {
                        result?.confirm("")
                        val html = defaultValue.orEmpty()
                        evalJs("if(window.onNativeElementInspected) window.onNativeElementInspected(${JSONObject.quote(html)});")
                        return true
                    }
                    return super.onJsPrompt(view, url, message, defaultValue, result)
                }

                override fun onPermissionRequest(request: PermissionRequest?) {
                    request?.deny()
                    mainScope.launch {
                        Toast.makeText(activity, "تم رفض الوصول إلى الكاميرا والميكروفون حفاظاً على خصوصيتك", Toast.LENGTH_SHORT).show()
                    }
                }

                override fun onGeolocationPermissionsShowPrompt(
                    origin: String?,
                    callback: GeolocationPermissions.Callback?
                ) {
                    callback?.invoke(origin, false, false)
                    mainScope.launch {
                        Toast.makeText(activity, "تم رفض الوصول إلى الموقع الجغرافي حفاظاً على خصوصيتك", Toast.LENGTH_SHORT).show()
                    }
                }

                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                    if (tabId == activeTabId) {
                        evalJs("if(window.onNativePageProgress) window.onNativePageProgress(${JSONObject.quote(tabId)}, $newProgress);")
                    }
                }

                override fun onReceivedTitle(view: WebView?, title: String?) {
                    val u = view?.url.orEmpty()
                    if (u.isNotBlank() && !u.startsWith("about:")) {
                        evalJs("if(window.onNativeUrlChanged) window.onNativeUrlChanged(${JSONObject.quote(tabId)}, ${JSONObject.quote(u)}, ${JSONObject.quote(title.orEmpty())});")
                    }
                }

                override fun onShowFileChooser(
                    webView: WebView?,
                    callback: ValueCallback<Array<Uri>>?,
                    params: FileChooserParams?
                ): Boolean {
                    filePathCallback?.onReceiveValue(null)
                    filePathCallback = callback
                    return try {
                        val intent = Intent(Intent.ACTION_GET_CONTENT).apply {
                            addCategory(Intent.CATEGORY_OPENABLE)
                            type = "*/*"
                            if (params?.mode == FileChooserParams.MODE_OPEN_MULTIPLE) {
                                putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                            }
                        }
                        launchFileChooser(intent)
                        true
                    } catch (_: Exception) {
                        filePathCallback = null
                        false
                    }
                }

                override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
                    if (customView != null) {
                        callback?.onCustomViewHidden()
                        return
                    }
                    customView = view
                    customViewCallback = callback
                    customViewContainer.removeAllViews()
                    if (view != null) {
                        customViewContainer.addView(
                            view,
                            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                        )
                    }
                    customViewContainer.visibility = View.VISIBLE
                    activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                }

                override fun onHideCustomView() {
                    exitFullscreen()
                }
            }

            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                    val url = request?.url?.toString().orEmpty()
                    if (url.isBlank()) return false
                    if (url.startsWith("http://") || url.startsWith("https://")) {
                        if (adBlockerEnabled && isBlockedAdUrl(url, view?.url)) {
                            evalJs("if(window.onNativeAdBlocked) window.onNativeAdBlocked();")
                            return true
                        }
                        return false
                    }
                    if (url.startsWith("magnet:?")) {
                        nativeBrowserPaused = true
                        updateNativeContainerVisibility()
                        evalJs("if(window.onNativeDownloadIntercept) window.onNativeDownloadIntercept(${JSONObject.quote(url)}, '', 0);")
                        return true
                    }
                    runCatching {
                        activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                    }
                    return true
                }

                override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
                    val url = request?.url?.toString().orEmpty()
                    if (url.isBlank()) return null
                    if (adBlockerEnabled && isBlockedAdUrl(url, null)) {
                        return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
                    }
                    return super.shouldInterceptRequest(view, request)
                }

                override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                    val u = url.orEmpty()
                    if (u.isNotBlank() && !u.startsWith("about:")) {
                        evalJs("if(window.onNativeUrlChanged) window.onNativeUrlChanged(${JSONObject.quote(tabId)}, ${JSONObject.quote(u)}, ${JSONObject.quote(view?.title.orEmpty())});")
                    }
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    val u = url.orEmpty()
                    if (u.isNotBlank() && !u.startsWith("about:")) {
                        evalJs("if(window.onNativeUrlChanged) window.onNativeUrlChanged(${JSONObject.quote(tabId)}, ${JSONObject.quote(u)}, ${JSONObject.quote(view?.title.orEmpty())});")
                        if (pageDarkMode) applyDarkCss(view)
                        if (touchEditEnabled) applyTouchInspectJs(view, true)
                        if (gamepadVisible) gamepadView.installVirtualGamepadShim(view)
                        injectUserscripts(view, u)
                        if (snifferEnabled) scanDomResources(view, tabId)
                    }
                }
            }
        }

        nativeTabs[tabId] = wv
        return wv
    }

    private fun applyTabSettings(wv: WebView) {
        wv.settings.apply {
            javaScriptEnabled = jsEnabled
            domStorageEnabled = true
            databaseEnabled = true
            setSupportZoom(true)
            builtInZoomControls = true
            displayZoomControls = false
            useWideViewPort = true
            loadWithOverviewMode = true
            mediaPlaybackRequiresUserGesture = false
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            userAgentString = if (desktopMode) {
                "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"
            } else null
        }
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(wv, true)
    }

    private fun showTab(tabId: String) {
        activeTabId = tabId
        val target = nativeTabs[tabId] ?: return
        nativeBrowserContainer.removeAllViews()
        nativeBrowserContainer.addView(target)
        updateNativeContainerVisibility()
        if (gamepadVisible) gamepadView.installVirtualGamepadShim(target)
    }

    private fun exitFullscreen(): Boolean {
        if (customView == null) return false
        customViewContainer.removeAllViews()
        customViewContainer.visibility = View.GONE
        customViewCallback?.onCustomViewHidden()
        customView = null
        customViewCallback = null
        activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        return true
    }

    private fun isRestrictedVideoUrl(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        val host = runCatching { Uri.parse(url.lowercase(Locale.ROOT)).host.orEmpty() }.getOrDefault("")
        return host == "youtube.com" ||
            host.endsWith(".youtube.com") ||
            host == "youtu.be" ||
            host.endsWith(".youtu.be") ||
            host == "googlevideo.com" ||
            host.endsWith(".googlevideo.com")
    }

    private fun isBlockedAdUrl(url: String, pageUrl: String?): Boolean {
        val pageHost = runCatching { Uri.parse(pageUrl.orEmpty()).host.orEmpty().lowercase(Locale.ROOT) }.getOrDefault("")
        if (pageHost.isNotEmpty() && disabledAdHosts.contains(pageHost)) return false
        val low = url.lowercase(Locale.ROOT)
        if (customAdFilters.any { it.isNotBlank() && low.contains(it.lowercase(Locale.ROOT)) }) return true
        val host = runCatching { Uri.parse(low).host.orEmpty() }.getOrDefault("")
        return AD_HOSTS.any { host == it || host.endsWith(".$it") }
    }

    private fun scanDomResources(wv: WebView?, tabId: String) {
        if (isRestrictedVideoUrl(wv?.url)) {
            evalJs("if(window.onNativeResourcesBatch) window.onNativeResourcesBatch(${JSONObject.quote(tabId)}, '[]');")
            return
        }
        val js = """
            (function(){
                var arr=[];
                document.querySelectorAll('video,audio,source,a[href],img[src]').forEach(function(el){
                    var u = el.currentSrc || el.src || el.href || '';
                    if(!u || u.indexOf('http')!==0) return;
                    var t = el.tagName==='IMG' ? 'image' : (el.tagName==='VIDEO' ? 'video' : (el.tagName==='AUDIO' ? 'audio' : ''));
                    arr.push({u:u, t:t, l:(el.innerText||el.alt||'').trim().slice(0,40)});
                });
                return JSON.stringify(arr.slice(0,120));
            })();
        """.trimIndent()
        wv?.evaluateJavascript(js) { res ->
            if (!res.isNullOrBlank() && res != "null") {
                val unquoted = runCatching { JSONObject("{\"v\":$res}").getString("v") }.getOrNull() ?: return@evaluateJavascript
                evalJs("if(window.onNativeResourcesBatch) window.onNativeResourcesBatch(${JSONObject.quote(tabId)}, ${JSONObject.quote(unquoted)});")
            }
        }
    }

    private fun applyDarkCss(wv: WebView?) {
        val css = "html{filter:invert(90%) hue-rotate(180deg)!important;background:#111!important;}img,video,picture{filter:invert(100%) hue-rotate(180deg)!important;}"
        val js = "(function(){var s=document.getElementById('mdm_dark_css');if(!s){s=document.createElement('style');s.id='mdm_dark_css';document.head.appendChild(s);}s.textContent=${JSONObject.quote(css)};})();"
        wv?.evaluateJavascript(js, null)
    }

    private fun injectUserscripts(wv: WebView?, url: String) {
        runCatching {
            val arr = JSONArray(userscriptsJson)
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                if (!obj.optBoolean("enabled", true)) continue
                val match = obj.optString("match", "*")
                val code = obj.optString("code", "")
                if (code.isNotBlank() && (match == "*" || url.contains(match, ignoreCase = true))) {
                    wv?.evaluateJavascript(code, null)
                }
            }
        }
    }

    private fun registerNetworkObserver() {
        val cm = activity.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                evalJs("if(window.setNetworkStatus) window.setNetworkStatus(true);")
            }
            override fun onLost(network: Network) {
                evalJs("if(window.setNetworkStatus) window.setNetworkStatus(false);")
            }
        }
        networkCallback = cb
        runCatching { cm.registerDefaultNetworkCallback(cb) }
    }

    private fun unregisterNetworkObserver() {
        val cm = activity.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        networkCallback?.let { runCatching { cm.unregisterNetworkCallback(it) } }
    }

    private fun evalJs(script: String) {
        mainScope.launch {
            uiWebView.evaluateJavascript(script, null)
        }
    }

    private fun dpToPx(dp: Float): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, dp, activity.resources.displayMetrics).toInt()

    inner class MdmAndroidBridge {
        @JavascriptInterface
        fun notifyTabCount(count: Int) {
            mainScope.launch {
                onTabCountChanged(count)
            }
        }

        @JavascriptInterface
        fun getAppLogoBase64(): String {
            cachedLogoDataUrl?.let { return it }
            return runCatching {
                val d = ContextCompat.getDrawable(activity, R.drawable.my_logo) ?: return ""
                val size = 64
                val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(bmp)
                d.setBounds(0, 0, size, size)
                d.draw(canvas)
                val baos = ByteArrayOutputStream()
                bmp.compress(Bitmap.CompressFormat.PNG, 100, baos)
                val encoded = "data:image/png;base64," + Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)
                cachedLogoDataUrl = encoded
                encoded
            }.getOrDefault("")
        }

        @JavascriptInterface
        fun setIptvFullscreen(full: Boolean) {
            mainScope.launch {
                onIptvFullscreenChanged(full)
            }
        }

        @JavascriptInterface
        fun copyToClipboard(text: String) {
            mainScope.launch {
                runCatching {
                    val cm = activity.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    cm?.setPrimaryClip(ClipData.newPlainText("Copied", text))
                }
            }
        }

        @JavascriptInterface
        fun showInterstitialAd(actionTag: String) {
            mainScope.launch {
                UnityAdsManager.showInterstitial(activity) {
                    evalJs("if(window.onNativeAdActionReady) window.onNativeAdActionReady(${JSONObject.quote(actionTag)});")
                }
            }
        }

        @JavascriptInterface
        fun showRewardedAd(actionTag: String) {
            mainScope.launch {
                UnityAdsManager.showRewarded(activity) {
                    evalJs("if(window.onNativeRewardGranted) window.onNativeRewardGranted(${JSONObject.quote(actionTag)});")
                }
            }
        }

        @JavascriptInterface
        fun saveState(json: String) {
            prefs.edit().putString("state_json", json).apply()
        }

        @JavascriptInterface
        fun loadState(): String = prefs.getString("state_json", "") ?: ""

        @JavascriptInterface
        fun openNativeTab(id: String, url: String, isIncognito: Boolean) {
            mainScope.launch {
                browserOverlayActive = true
                nativeBrowserPaused = false
                val wv = getOrCreateNativeTab(id, isIncognito)
                showTab(id)
                if (url.isNotBlank() && wv.url != url) {
                    wv.loadUrl(url)
                }
            }
        }

        @JavascriptInterface
        fun openNativeTabHtml(id: String, url: String, html: String) {
            mainScope.launch {
                browserOverlayActive = true
                nativeBrowserPaused = false
                val wv = getOrCreateNativeTab(id, false)
                showTab(id)
                wv.loadDataWithBaseURL(url, html, "text/html", "UTF-8", url)
            }
        }

        @JavascriptInterface
        fun switchNativeTab(id: String, url: String, isIncognito: Boolean) {
            mainScope.launch {
                browserOverlayActive = true
                val existed = nativeTabs.containsKey(id)
                val wv = getOrCreateNativeTab(id, isIncognito)
                showTab(id)
                if (!existed && url.isNotBlank()) {
                    wv.loadUrl(url)
                }
            }
        }

        @JavascriptInterface
        fun closeNativeTab(id: String) {
            mainScope.launch {
                nativeTabs.remove(id)?.let { wv ->
                    nativeBrowserContainer.removeView(wv)
                    wv.stopLoading()
                    wv.destroy()
                }
                if (activeTabId == id) {
                    activeTabId = nativeTabs.keys.lastOrNull()
                    if (activeTabId != null) {
                        showTab(activeTabId!!)
                    } else {
                        nativeBrowserContainer.removeAllViews()
                        updateNativeContainerVisibility()
                    }
                }
            }
        }

        @JavascriptInterface
        fun closeAllNativeTabs() {
            mainScope.launch {
                nativeBrowserContainer.removeAllViews()
                nativeTabs.values.forEach { wv ->
                    wv.stopLoading()
                    wv.destroy()
                }
                nativeTabs.clear()
                activeTabId = null
                gamepadVisible = false
                gamepadView.resetAllInputs()
                updateNativeContainerVisibility()
            }
        }

        @JavascriptInterface
        fun openNativeBrowser(url: String) {
            openNativeTab("default_tab", url.ifBlank { "https://www.google.com" }, false)
        }

        @JavascriptInterface
        fun resumeNativeBrowser() {
            mainScope.launch {
                browserOverlayActive = true
                nativeBrowserPaused = false
                updateNativeContainerVisibility()
            }
        }

        @JavascriptInterface
        fun closeNativeBrowser() {
            mainScope.launch {
                browserOverlayActive = false
                forceVisibleForDownload = false
                gamepadVisible = false
                gamepadView.resetAllInputs()
                updateNativeContainerVisibility()
                updateRootVisibility()
            }
        }

        @JavascriptInterface
        fun pauseNativeBrowser(paused: Boolean) {
            mainScope.launch {
                nativeBrowserPaused = paused
                updateNativeContainerVisibility()
            }
        }

        @JavascriptInterface
        fun updateBrowserTopBarHeight(dp: Float) {
            mainScope.launch {
                if (dp > 20f) {
                    topBarHeightDp = dp
                    gamepadView.setTopBarOffsetDp(dp)
                    updateNativeContainerVisibility()
                }
            }
        }

        @JavascriptInterface
        fun nativeBrowserBack() {
            mainScope.launch {
                val wv = nativeTabs[activeTabId]
                if (wv != null && wv.canGoBack()) wv.goBack()
            }
        }

        @JavascriptInterface
        fun nativeBrowserForward() {
            mainScope.launch {
                val wv = nativeTabs[activeTabId]
                if (wv != null && wv.canGoForward()) wv.goForward()
            }
        }

        @JavascriptInterface
        fun nativeBrowserReload() {
            mainScope.launch { nativeTabs[activeTabId]?.reload() }
        }

        @JavascriptInterface
        fun nativeBrowserCanGoBack(): Boolean = nativeTabs[activeTabId]?.canGoBack() == true

        @JavascriptInterface
        fun clearIncognitoData() {
            mainScope.launch {
                incognitoTabIds.toList().forEach { id ->
                    nativeTabs[id]?.clearHistory()
                    nativeTabs[id]?.clearCache(true)
                }
            }
        }

        @JavascriptInterface
        fun probeUrlInfo(url: String, referer: String) {
            if (isRestrictedVideoUrl(url) || isRestrictedVideoUrl(referer)) {
                mainScope.launch { showToast("التنزيل من YouTube غير مدعوم حسب سياسات المتجر") }
                return
            }
            mainScope.launch {
                val res = downloadEngine.probeUrl(url, referer)
                evalJs(
                    "if(window.onProbeResult) window.onProbeResult(" +
                        "${JSONObject.quote(res.finalUrl)}, " +
                        "${JSONObject.quote(res.fileName)}, " +
                        "${res.contentLength}, " +
                        "${JSONObject.quote(res.mimeType)});"
                )
            }
        }

        @JavascriptInterface
        fun startRealDownload(id: String, url: String, fileName: String, connCount: Int, referer: String, savePath: String, speedLimitKB: Int) {
            if (isRestrictedVideoUrl(url) || isRestrictedVideoUrl(referer)) {
                mainScope.launch {
                    showToast("التنزيل من YouTube غير مدعوم حسب سياسات المتجر")
                    evalJs("if(window.onNativeDownloadError) window.onNativeDownloadError(${JSONObject.quote(id)}, 'التنزيل من YouTube غير مدعوم حسب سياسات المتجر');")
                }
                return
            }
            downloadEngine.startOrResumeDownload(id, url, fileName, referer, 0L, savePath, speedLimitKB)
        }

        @JavascriptInterface
        fun resumeRealDownload(id: String, url: String, fileName: String, connCount: Int, referer: String, offset: Long, savePath: String, speedLimitKB: Int) {
            downloadEngine.startOrResumeDownload(id, url, fileName, referer, offset, savePath, speedLimitKB)
        }

        @JavascriptInterface
        fun pauseNativeDownload(id: String) {
            downloadEngine.pauseDownload(id)
        }

        @JavascriptInterface
        fun cancelNativeDownload(id: String) {
            downloadEngine.cancelDownload(id)
        }

        @JavascriptInterface
        fun saveHtmlSourceFile(id: String, fileName: String, content: String, savePath: String) {
            downloadEngine.saveTextFile(id, fileName, content, savePath)
        }

        @JavascriptInterface
        fun startSiteZipDownload(id: String, url: String, zipName: String, urlsJson: String, savePath: String) {
            val urls = mutableListOf<String>()
            runCatching {
                val arr = JSONArray(urlsJson)
                for (i in 0 until arr.length()) urls.add(arr.optString(i))
            }
            downloadEngine.saveSiteZip(id, url, zipName, urls, savePath)
        }

        @JavascriptInterface
        fun fetchTextUrl(reqId: String, url: String, referer: String) {
            mainScope.launch {
                val res = downloadEngine.fetchText(url, referer)
                if (res.isSuccess) {
                    evalJs("if(window.onNativeTextFetched) window.onNativeTextFetched(${JSONObject.quote(reqId)}, true, ${JSONObject.quote(res.getOrNull().orEmpty())});")
                } else {
                    evalJs("if(window.onNativeTextFetched) window.onNativeTextFetched(${JSONObject.quote(reqId)}, false, ${JSONObject.quote(res.exceptionOrNull()?.localizedMessage ?: "Error")});")
                }
            }
        }

        @JavascriptInterface
        fun openDownloadedFile(filePath: String, fileName: String) {
            mainScope.launch {
                val target = resolveExistingFile(filePath, fileName)
                if (target == null || !target.exists()) {
                    showToast("الملف محفوظ في مجلد Download/MDM")
                    openFolder("/storage/emulated/0/Download/MDM/", fileName)
                    return@launch
                }
                val ext = target.extension.lowercase(Locale.ROOT)
                if (ext in setOf("apk", "xapk", "apks", "apkm")) {
                    openFolder("/storage/emulated/0/Download/MDM/", fileName)
                    return@launch
                }
                runCatching {
                    val uri = FileProvider.getUriForFile(activity, "${activity.packageName}.fileprovider", target)
                    val mime = android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "*/*"
                    val intent = Intent(Intent.ACTION_VIEW).apply {
                        setDataAndType(uri, mime)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    activity.startActivity(Intent.createChooser(intent, fileName))
                }.onFailure {
                    showToast("تعذر فتح الملف مباشرة")
                }
            }
        }

        @JavascriptInterface
        fun openFolder(folderPath: String, fileName: String) {
            mainScope.launch {
                runCatching {
                    val intent = Intent(Intent.ACTION_VIEW).apply {
                        setDataAndType(
                            Uri.parse("content://com.android.externalstorage.documents/document/primary:Download%2FMDM"),
                            "vnd.android.document/directory"
                        )
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    activity.startActivity(intent)
                }.onFailure {
                    runCatching {
                        val dlIntent = Intent(android.app.DownloadManager.ACTION_VIEW_DOWNLOADS).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        activity.startActivity(dlIntent)
                    }.onFailure {
                        showToast("مسار الحفظ: /storage/emulated/0/Download/MDM/")
                    }
                }
            }
        }

        @JavascriptInterface
        fun startForegroundService(title: String, body: String) {
            MdmDownloadService.start(activity, title, body)
        }

        @JavascriptInterface
        fun stopForegroundService() {
            MdmDownloadService.stop(activity)
        }

        @JavascriptInterface
        fun showToast(msg: String) {
            mainScope.launch { Toast.makeText(activity, msg, Toast.LENGTH_SHORT).show() }
        }

        @JavascriptInterface
        fun vibrate(ms: Long) {
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    val vm = activity.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                    vm?.defaultVibrator?.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE))
                } else {
                    @Suppress("DEPRECATION")
                    val v = activity.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        v?.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE))
                    } else {
                        @Suppress("DEPRECATION")
                        v?.vibrate(ms)
                    }
                }
            }
        }

        @JavascriptInterface
        fun getClipboardText(): String {
            val cm = activity.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return ""
            return cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(activity)?.toString().orEmpty()
        }

        @JavascriptInterface
        fun shareText(url: String, title: String) {
            mainScope.launch {
                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_SUBJECT, title)
                    putExtra(Intent.EXTRA_TEXT, url)
                }
                activity.startActivity(Intent.createChooser(intent, "مشاركة"))
            }
        }

        @JavascriptInterface
        fun openEmail(email: String) {
            mainScope.launch {
                runCatching {
                    val gm = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:$email")).apply {
                        setPackage("com.google.android.gm")
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    activity.startActivity(gm)
                }.onFailure {
                    runCatching {
                        activity.startActivity(Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:$email")))
                    }
                }
            }
        }

        @JavascriptInterface
        fun getDeviceInfo(): String {
            val pm = appCtx.getSystemService(Context.POWER_SERVICE) as? PowerManager
            val batOpt = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                pm?.isIgnoringBatteryOptimizations(appCtx.packageName) != true
            } else false

            var ramGB = "?"
            runCatching {
                val am = appCtx.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
                if (am != null) {
                    val mi = ActivityManager.MemoryInfo()
                    am.getMemoryInfo(mi)
                    ramGB = String.format(Locale.US, "%.2fGB", mi.totalMem / 1073741824.0)
                }
            }

            var wvPkg = "Android System WebView"
            var wvVer = "--"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                runCatching {
                    WebView.getCurrentWebViewPackage()?.let { pi ->
                        wvPkg = pi.packageName
                        wvVer = "${pi.versionName} - ${PackageInfoCompat.getLongVersionCode(pi)}"
                    }
                }
            }

            return JSONObject().apply {
                put("sdk", Build.VERSION.SDK_INT)
                put("release", Build.VERSION.RELEASE)
                put("manufacturer", Build.MANUFACTURER)
                put("model", Build.MODEL)
                put("rom", Build.DISPLAY)
                put("cpu", "${Runtime.getRuntime().availableProcessors()} نواة (${Build.SUPPORTED_ABIS.firstOrNull() ?: "arm"})")
                put("ramGB", ramGB)
                put("batOpt", batOpt)
                put("wvPkg", wvPkg)
                put("wvVer", wvVer)
            }.toString()
        }

        @JavascriptInterface
        fun hasOverlayPermission(): Boolean = false

        @JavascriptInterface
        fun getAllPermissionsStatus(): String {
            val storageOk = downloadEngine.hasStoragePermission()
            val notifOk = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                ContextCompat.checkSelfPermission(activity, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
            } else true

            return JSONObject().apply {
                put("storage", storageOk)
                put("notifications", notifOk)
            }.toString()
        }

        @JavascriptInterface
        fun requestAppPermission(key: String) {
            mainScope.launch {
                when (key) {
                    "storage" -> if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                        ActivityCompat.requestPermissions(
                            activity,
                            arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE),
                            201
                        )
                    }
                    "notifications" -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        ActivityCompat.requestPermissions(activity, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 202)
                    }
                    else -> runCatching {
                        activity.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${activity.packageName}")))
                    }
                }
            }
        }

        @JavascriptInterface
        fun updateFloatingSummary(dl: Int, pq: Int, titleLine: String, statsLine: String) {}

        @JavascriptInterface
        fun configureFloatingWindow(
            enabled: Boolean,
            shape: Int,
            textCol: String,
            bgCol: String,
            progCol: String,
            alphaPct: String,
            widthPx: String,
            heightPx: String,
            fontSp: String,
            askPerm: Boolean
        ) {}

        @JavascriptInterface fun setAdBlocker(en: Boolean) { adBlockerEnabled = en }
        @JavascriptInterface fun setDisabledAdblockHosts(json: String) {
            val s = HashSet<String>()
            runCatching { val a = JSONArray(json); for (i in 0 until a.length()) s.add(a.optString(i).lowercase(Locale.ROOT)) }
            disabledAdHosts = s
        }
        @JavascriptInterface fun setCustomAdblockFilters(json: String) {
            val l = mutableListOf<String>()
            runCatching { val a = JSONArray(json); for (i in 0 until a.length()) l.add(a.optString(i)) }
            customAdFilters = l
        }
        @JavascriptInterface fun setForceContextMenuHosts(json: String) {
            val s = HashSet<String>()
            runCatching { val a = JSONArray(json); for (i in 0 until a.length()) s.add(a.optString(i).lowercase(Locale.ROOT)) }
            forceContextHosts = s
        }
        @JavascriptInterface fun setUserscripts(json: String) { userscriptsJson = json }
        @JavascriptInterface fun setSnifferEnabled(en: Boolean) { snifferEnabled = en }
        @JavascriptInterface fun triggerSnifferScan() {
            mainScope.launch { activeTabId?.let { scanDomResources(nativeTabs[it], it) } }
        }
        @JavascriptInterface fun setPreallocate(en: Boolean) {}
        @JavascriptInterface fun setBackgroundPlay(en: Boolean) { backgroundPlay = en }
        @JavascriptInterface fun setPageDarkMode(en: Boolean) {
            mainScope.launch {
                pageDarkMode = en
                if (en) applyDarkCss(nativeTabs[activeTabId]) else nativeTabs[activeTabId]?.reload()
            }
        }
        @JavascriptInterface fun setDesktopMode(en: Boolean) {
            mainScope.launch {
                desktopMode = en
                nativeTabs.values.forEach { applyTabSettings(it) }
                nativeTabs[activeTabId]?.reload()
            }
        }
        @JavascriptInterface fun setJavaScriptEnabled(en: Boolean) {
            mainScope.launch {
                jsEnabled = en
                nativeTabs.values.forEach { it.settings.javaScriptEnabled = en }
                nativeTabs[activeTabId]?.reload()
            }
        }

        @JavascriptInterface fun findInPage(q: String) { mainScope.launch { nativeTabs[activeTabId]?.findAllAsync(q) } }
        @JavascriptInterface fun findNextInPage(fwd: Boolean) { mainScope.launch { nativeTabs[activeTabId]?.findNext(fwd) } }
        @JavascriptInterface fun clearFindInPage() { mainScope.launch { nativeTabs[activeTabId]?.clearMatches() } }

        @JavascriptInterface fun fetchPageSource() {
            mainScope.launch {
                nativeTabs[activeTabId]?.evaluateJavascript("document.documentElement.outerHTML") { res ->
                    val html = runCatching { JSONObject("{\"v\":$res}").getString("v") }.getOrDefault("")
                    evalJs("if(window.onNativePageSource) window.onNativePageSource(${JSONObject.quote(html)});")
                }
            }
        }

        @JavascriptInterface fun fetchHtmlForEdit() {
            mainScope.launch {
                nativeTabs[activeTabId]?.evaluateJavascript("document.documentElement.outerHTML") { res ->
                    val html = runCatching { JSONObject("{\"v\":$res}").getString("v") }.getOrDefault("")
                    evalJs("if(window.onNativeEditHtmlOpened) window.onNativeEditHtmlOpened(${JSONObject.quote(html)});")
                }
            }
        }

        @JavascriptInterface fun applyEditedHtml(html: String) {
            mainScope.launch {
                val wv = nativeTabs[activeTabId] ?: return@launch
                wv.loadDataWithBaseURL(wv.url, html, "text/html", "UTF-8", wv.url)
            }
        }

        @JavascriptInterface fun viewSiteCookies(url: String) {
            val c = CookieManager.getInstance().getCookie(url).orEmpty()
            evalJs("if(window.onNativeCookiesLoaded) window.onNativeCookiesLoaded(${JSONObject.quote(url)}, ${JSONObject.quote(c)});")
        }

        @JavascriptInterface fun importSiteCookies(url: String, cookies: String) {
            val cm = CookieManager.getInstance()
            cookies.split(";").map { it.trim() }.filter { it.isNotEmpty() }.forEach { cm.setCookie(url, it) }
            cm.flush()
        }

        @JavascriptInterface fun flushCookies() { CookieManager.getInstance().flush() }

        @JavascriptInterface fun clearBrowsingData(hist: Boolean, ck: Boolean, ca: Boolean, fm: Boolean, inc: Boolean) {
            mainScope.launch {
                if (ck) CookieManager.getInstance().removeAllCookies(null)
                nativeTabs.values.forEach { wv ->
                    if (hist) wv.clearHistory()
                    if (ca) wv.clearCache(true)
                    if (fm) wv.clearFormData()
                }
            }
        }

        @JavascriptInterface fun saveOfflinePage(id: String, fn: String, title: String, url: String) {
            mainScope.launch {
                val dir = File(activity.filesDir, "offline_pages").apply { mkdirs() }
                val out = File(dir, "${id}.mht")
                val wv = nativeTabs[activeTabId]
                if (wv != null) {
                    wv.saveWebArchive(out.absolutePath, false) { savedPath ->
                        if (!savedPath.isNullOrBlank()) {
                            evalJs("if(window.onNativeOfflinePageSaved) window.onNativeOfflinePageSaved(${JSONObject.quote(id)}, ${JSONObject.quote(title)}, ${JSONObject.quote(url)}, ${JSONObject.quote(savedPath)});")
                            evalJs("if(window.onNativeDownloadCompleted) window.onNativeDownloadCompleted(${JSONObject.quote(id)}, ${File(savedPath).length()});")
                        } else {
                            evalJs("if(window.onNativeDownloadError) window.onNativeDownloadError(${JSONObject.quote(id)}, 'تعذر حفظ الصفحة');")
                        }
                    }
                }
            }
        }

        @JavascriptInterface fun loadOfflinePage(fp: String) {
            mainScope.launch {
                val f = File(fp)
                if (f.exists()) nativeTabs[activeTabId]?.loadUrl("file://${f.absolutePath}")
            }
        }

        @JavascriptInterface fun deleteOfflinePage(fp: String) { runCatching { File(fp).delete() } }

        @JavascriptInterface fun openInExternalBrowser(url: String) { openInExternalApp(url) }
        @JavascriptInterface fun openVideoExternal(url: String) {
            mainScope.launch {
                runCatching {
                    val i = Intent(Intent.ACTION_VIEW).apply { setDataAndType(Uri.parse(url), "video/*") }
                    activity.startActivity(i)
                }.onFailure { openInExternalApp(url) }
            }
        }
        @JavascriptInterface fun openInExternalApp(url: String) {
            mainScope.launch { runCatching { activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } }
        }

        @JavascriptInterface fun printCurrentPage() {
            mainScope.launch {
                val wv = nativeTabs[activeTabId] ?: return@launch
                val pm = activity.getSystemService(Context.PRINT_SERVICE) as? PrintManager ?: return@launch
                pm.print(wv.title ?: "WebPage", wv.createPrintDocumentAdapter("MDM_Document"), PrintAttributes.Builder().build())
            }
        }

        @JavascriptInterface fun captureWebViewScreenshot() {
            if (!downloadEngine.hasStoragePermission()) {
                showToast("يرجى منح إذن التخزين أولاً")
                evalJs("if(typeof openBgPermissionsModal==='function') openBgPermissionsModal();")
                return
            }
            mainScope.launch {
                val wv = nativeTabs[activeTabId] ?: return@launch
                if (wv.width <= 0 || wv.height <= 0) return@launch
                val bmp = Bitmap.createBitmap(wv.width, wv.height, Bitmap.Config.ARGB_8888)
                wv.draw(Canvas(bmp))
                val out = File(downloadEngine.getMdmDownloadDir(), "screenshot_${System.currentTimeMillis()}.png")
                FileOutputStream(out).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
                showToast("تم حفظ اللقطة في Download/MDM")
            }
        }

        @JavascriptInterface fun createHomeShortcut(title: String, url: String) {
            mainScope.launch {
                if (ShortcutManagerCompat.isRequestPinShortcutSupported(activity)) {
                    val intent = Intent(activity, activity::class.java).apply {
                        action = Intent.ACTION_VIEW
                        data = Uri.parse(url)
                    }
                    val info = ShortcutInfoCompat.Builder(activity, "sc_${url.hashCode()}")
                        .setShortLabel(title.ifBlank { "اختصار" })
                        .setIcon(IconCompat.createWithResource(activity, R.drawable.my_logo))
                        .setIntent(intent)
                        .build()
                    ShortcutManagerCompat.requestPinShortcut(activity, info, null)
                }
            }
        }

        @JavascriptInterface fun readPageAloud(start: Boolean) {
            mainScope.launch {
                if (!start) {
                    tts?.stop()
                    evalJs("if(window.onNativeTtsState) window.onNativeTtsState(false);")
                    return@launch
                }
                nativeTabs[activeTabId]?.evaluateJavascript("document.body ? document.body.innerText : ''") { res ->
                    val txt = runCatching { JSONObject("{\"v\":$res}").getString("v") }.getOrDefault("")
                    readTextAloud(txt)
                }
            }
        }

        @JavascriptInterface fun readTextAloud(txt: String) {
            mainScope.launch {
                if (txt.isBlank()) return@launch
                if (tts == null) {
                    tts = TextToSpeech(activity) { status ->
                        if (status == TextToSpeech.SUCCESS) {
                            tts?.language = Locale("ar")
                            tts?.speak(txt.take(3800), TextToSpeech.QUEUE_FLUSH, null, "mdm_tts")
                            evalJs("if(window.onNativeTtsState) window.onNativeTtsState(true);")
                        }
                    }
                } else {
                    tts?.speak(txt.take(3800), TextToSpeech.QUEUE_FLUSH, null, "mdm_tts")
                    evalJs("if(window.onNativeTtsState) window.onNativeTtsState(true);")
                }
            }
        }

        @JavascriptInterface fun extractReaderContent() {
            mainScope.launch {
                nativeTabs[activeTabId]?.evaluateJavascript(
                    "(function(){return JSON.stringify({t:document.title,b:(document.body?document.body.innerText:'')});})();"
                ) { res ->
                    val raw = runCatching { JSONObject("{\"v\":$res}").getString("v") }.getOrNull() ?: return@evaluateJavascript
                    val obj = runCatching { JSONObject(raw) }.getOrNull() ?: return@evaluateJavascript
                    evalJs("if(window.onNativeReaderExtracted) window.onNativeReaderExtracted(${JSONObject.quote(obj.optString("t"))}, ${JSONObject.quote(obj.optString("b"))});")
                }
            }
        }

        @JavascriptInterface fun translateActivePageInternal(sl: String, tl: String) {
            mainScope.launch {
                val cur = nativeTabs[activeTabId]?.url ?: return@launch
                val gTrans = "https://translate.google.com/translate?sl=${Uri.encode(sl)}&tl=${Uri.encode(tl)}&u=${Uri.encode(cur)}"
                nativeTabs[activeTabId]?.loadUrl(gTrans)
            }
        }

        @JavascriptInterface fun revertInternalTranslation() {
            mainScope.launch {
                val wv = nativeTabs[activeTabId] ?: return@launch
                val u = wv.url.orEmpty()
                val orig = runCatching { Uri.parse(u).getQueryParameter("u") }.getOrNull()
                if (!orig.isNullOrBlank()) wv.loadUrl(orig) else wv.reload()
            }
        }

        @JavascriptInterface fun setLandscapeMode(land: Boolean) {
            mainScope.launch {
                activity.requestedOrientation = if (land) {
                    ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                } else {
                    ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                }
            }
        }

        @JavascriptInterface fun resetOrientation() {
            mainScope.launch {
                activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            }
        }

        @JavascriptInterface fun exitFullscreenIfActive(): Boolean = exitFullscreen()

        @JavascriptInterface fun setGamepadVisible(s: Boolean) {
            mainScope.launch {
                gamepadVisible = s
                if (s) {
                    gamepadView.installVirtualGamepadShim(nativeTabs[activeTabId])
                } else {
                    gamepadView.resetAllInputs()
                }
                updateNativeContainerVisibility()
            }
        }

        @JavascriptInterface fun setEditTextMode(en: Boolean) {
            mainScope.launch {
                nativeTabs[activeTabId]?.evaluateJavascript("document.designMode = ${if (en) "'on'" else "'off'"};", null)
            }
        }

        @JavascriptInterface fun setTouchEditMode(en: Boolean) {
            mainScope.launch {
                touchEditEnabled = en
                applyTouchInspectJs(nativeTabs[activeTabId], en)
            }
        }

        @JavascriptInterface fun setHideElementMode(en: Boolean) {
            mainScope.launch {
                val js = if (en) {
                    "window._mdmHideFn=function(e){e.preventDefault();e.stopPropagation();e.target.style.display='none';};document.addEventListener('click',window._mdmHideFn,true);"
                } else {
                    "if(window._mdmHideFn){document.removeEventListener('click',window._mdmHideFn,true);}"
                }
                nativeTabs[activeTabId]?.evaluateJavascript(js, null)
            }
        }

        @JavascriptInterface fun forceVideoFullscreen() {
            mainScope.launch {
                nativeTabs[activeTabId]?.evaluateJavascript("var v=document.querySelector('video');if(v&&v.requestFullscreen)v.requestFullscreen();", null)
            }
        }

        @JavascriptInterface fun enterPictureInPicture() {
            mainScope.launch {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    activity.enterPictureInPictureMode(PictureInPictureParams.Builder().build())
                }
            }
        }

        @JavascriptInterface fun viewSourceExternal() { fetchPageSource() }

        @JavascriptInterface fun openPrivateDnsSettings() {
            mainScope.launch { runCatching { activity.startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS)) } }
        }

        private fun resolveExistingFile(filePath: String, fileName: String): File? {
            val f1 = File(filePath)
            if (f1.exists()) return f1
            val f2 = File(downloadEngine.getMdmDownloadDir(), fileName)
            if (f2.exists()) return f2
            return null
        }
    }

    companion object {
        private val AD_HOSTS = listOf(
            "doubleclick.net", "googlesyndication.com", "googleadservices.com",
            "popads.net", "popcash.net", "propellerads.com", "adsterra.com",
            "exoclick.com", "taboola.com", "outbrain.com", "mgid.com", "criteo.com"
        )
    }
}