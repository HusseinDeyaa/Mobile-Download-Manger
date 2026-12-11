package acr.browser.lightning.browser.tab

import acr.browser.lightning.R
import acr.browser.lightning.browser.view.CustomViewCoordinator
import acr.browser.lightning.browser.webrtc.WebRtcPermissionsModel
import acr.browser.lightning.browser.webrtc.WebRtcPermissionsView
import acr.browser.lightning.concurrency.TabCoroutineScope
import acr.browser.lightning.extensions.color
import acr.browser.lightning.favicon.FaviconModel
import acr.browser.lightning.preference.UserPreferencesDataStore
import acr.browser.lightning.utils.Utils
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.Message
import android.view.View
import android.webkit.GeolocationPermissions
import android.webkit.PermissionRequest
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.widget.Toast
import androidx.activity.result.ActivityResult
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.core.graphics.scale
import androidx.fragment.app.FragmentActivity
import androidx.palette.graphics.Palette
import coil3.decode.DecodeUtils
import coil3.size.Scale
import coil3.size.Size
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * A [WebChromeClient] that supports the tab adaptation.
 */
class TabWebChromeClient @AssistedInject constructor(
    private val activity: FragmentActivity,
    private val faviconModel: FaviconModel,
    private val userPreferencesDataStore: UserPreferencesDataStore,
    private val webRtcPermissionsModel: WebRtcPermissionsModel,
    @Assisted private val tabCoroutineScope: TabCoroutineScope,
    private val customViewCoordinator: CustomViewCoordinator,
) : WebChromeClient(), WebRtcPermissionsView {

    @AssistedFactory
    interface Factory {
        fun create(tabCoroutineScope: TabCoroutineScope): TabWebChromeClient
    }

    private val faviconMaxSize = with(Density(activity)) { 24.dp.roundToPx() }
    private val defaultColor = activity.color(R.color.primary_color)

    val progressSharedFlow: MutableSharedFlow<Int> = MutableSharedFlow()
    val titleShareFlow: MutableSharedFlow<String> = MutableSharedFlow()
    val faviconSharedFlow: MutableSharedFlow<TabModel.Favicon.Icon> = MutableSharedFlow()
    val createWindowSharedFlow: MutableSharedFlow<TabInitializer> = MutableSharedFlow()
    val closeWindowSharedFlow: MutableSharedFlow<Unit> = MutableSharedFlow()
    val colorChangeStateFlow: MutableStateFlow<Int> = MutableStateFlow(defaultColor)
    val fileChooserSharedFlow: MutableSharedFlow<Intent> = MutableSharedFlow()
    val showCustomViewSharedFlow: MutableSharedFlow<Unit> = MutableSharedFlow()
    val hideCustomViewObservable: MutableSharedFlow<Unit> = MutableSharedFlow()

    private var filePathCallback: ValueCallback<Array<Uri>>? = null
    private var customViewCallback: CustomViewCallback? = null

    fun onResult(activityResult: ActivityResult) {
        val resultCode = activityResult.resultCode
        val intent = activityResult.data
        val result = FileChooserParams.parseResult(resultCode, intent)

        filePathCallback?.onReceiveValue(result)
        filePathCallback = null
    }

    fun hideCustomView() {
        customViewCallback?.onCustomViewHidden()
        customViewCallback = null
    }

    override fun onCreateWindow(
        view: WebView,
        isDialog: Boolean,
        isUserGesture: Boolean,
        resultMsg: Message
    ): Boolean {
        tabCoroutineScope.launch {
            createWindowSharedFlow.emit(ResultMessageInitializer(resultMsg))
        }
        return true
    }

    override fun onCloseWindow(window: WebView) {
        tabCoroutineScope.launch {
            closeWindowSharedFlow.emit(Unit)
        }
    }

    override fun onProgressChanged(view: WebView, newProgress: Int) {
        tabCoroutineScope.launch {
            progressSharedFlow.emit(newProgress)
        }
    }

    override fun onReceivedTitle(view: WebView, title: String) {
        tabCoroutineScope.launch {
            titleShareFlow.emit(title)
            generateColorAndPropagate(null)
        }
    }

    override fun onReceivedIcon(view: WebView, icon: Bitmap) {
        tabCoroutineScope.launch {
            val scaledBitmap = if (icon.width > faviconMaxSize || icon.height > faviconMaxSize) {
                val multiplier = DecodeUtils.computeSizeMultiplier(
                    srcWidth = icon.width,
                    srcHeight = icon.height,
                    dstWidth = faviconMaxSize,
                    dstHeight = faviconMaxSize,
                    scale = Scale.FIT,
                    maxSize = Size.ORIGINAL
                )
                val width = (multiplier * icon.width).roundToInt()
                val height = (multiplier * icon.height).roundToInt()
                try {
                    icon.scale(width, height)
                } finally {
                    icon.recycle()
                }
            } else {
                icon
            }
            faviconSharedFlow.emit(TabModel.Favicon.Icon(scaledBitmap.asImageBitmap()))
            val url = view.url ?: return@launch
            faviconModel.cacheFaviconForUrl(scaledBitmap, url)
            generateColorAndPropagate(scaledBitmap)
        }
    }

    private suspend fun generateColorAndPropagate(favicon: Bitmap?) {
        val icon = favicon ?: return run {
            colorChangeStateFlow.emit(defaultColor)
        }
        Palette.from(icon).generate { palette ->
            val color = Color.BLACK or (palette?.getDominantColor(defaultColor) ?: defaultColor)
            val finalColor = if (Utils.isColorTooDark(color)) {
                Utils.mixTwoColors(defaultColor, color, 0.25f)
            } else {
                color
            }
            tabCoroutineScope.launch {
                colorChangeStateFlow.emit(finalColor)
            }
        }
    }

    override fun onShowFileChooser(
        webView: WebView,
        filePathCallback: ValueCallback<Array<Uri>>,
        fileChooserParams: FileChooserParams
    ): Boolean {
        this.filePathCallback?.onReceiveValue(null)
        this.filePathCallback = filePathCallback
        tabCoroutineScope.launch {
            fileChooserSharedFlow.emit(fileChooserParams.createIntent())
        }
        return true
    }

    override fun onShowCustomView(view: View, callback: CustomViewCallback) {
        customViewCallback = callback
        tabCoroutineScope.launch {
            showCustomViewSharedFlow.emit(Unit)
        }
        customViewCoordinator.showCustomView(view)
    }

    override fun onHideCustomView() {
        tabCoroutineScope.launch {
            hideCustomViewObservable.emit(Unit)
        }
        customViewCoordinator.hideCustomView()
        customViewCallback = null
    }

    override fun requestPermissions(permissions: Set<String>, onGrant: (Boolean) -> Unit) {
        onGrant(false)
    }

    override fun requestResources(
        source: String,
        resources: Array<String>,
        onGrant: (Boolean) -> Unit
    ) {
        onGrant(false)
    }

    override fun onPermissionRequest(request: PermissionRequest) {
        request.deny()
        activity.runOnUiThread {
            Toast.makeText(
                activity,
                "تم رفض الوصول إلى الكاميرا والميكروفون حفاظاً على خصوصيتك",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    override fun onGeolocationPermissionsShowPrompt(
        origin: String,
        callback: GeolocationPermissions.Callback
    ) {
        callback.invoke(origin, false, false)
        activity.runOnUiThread {
            Toast.makeText(
                activity,
                "تم رفض الوصول إلى الموقع الجغرافي حفاظاً على خصوصيتك",
                Toast.LENGTH_SHORT
            ).show()
        }
    }
}