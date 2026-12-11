package acr.browser.lightning.browser

import acr.browser.lightning.BrowserUiEvent
import acr.browser.lightning.IncognitoBrowserActivity
import acr.browser.lightning.PrivacyPolicyDialog
import acr.browser.lightning.ThemableActivity
import acr.browser.lightning.browser.keys.KeyEventAdapter
import acr.browser.lightning.browser.search.IntentExtractor
import acr.browser.lightning.browser.tab.TabPager
import acr.browser.lightning.browser.ui.TabConfiguration
import acr.browser.lightning.compose.BrowserTheme
import acr.browser.lightning.di.injector
import acr.browser.lightning.mdm.MdmBrowserController
import acr.browser.lightning.mdm.UnityAdsManager
import acr.browser.lightning.search.SuggestionsModel
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.ActivityInfo
import android.os.Bundle
import android.view.KeyEvent
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.addCallback
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import javax.inject.Inject
import javax.inject.Named

abstract class BrowserActivity : ThemableActivity(), BrowserContract.View {

    private lateinit var mdmController: MdmBrowserController
    private lateinit var rootBrowserContainer: FrameLayout
    private lateinit var iptvFullscreenContainer: FrameLayout
    private var privacyAccepted by mutableStateOf(false)
    private var isIptvFullscreen by mutableStateOf(false)

    private val launcher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (::mdmController.isInitialized) {
            mdmController.onFileChooserResult(result.resultCode, result.data)
        }
        presenter.onEvent(BrowserUiEvent.FileChooserResult(result))
    }

    @Inject
    internal lateinit var keyEventAdapter: KeyEventAdapter

    @Inject
    internal lateinit var presenter: BrowserPresenter

    @Inject
    internal lateinit var tabPager: TabPager

    @Inject
    internal lateinit var intentExtractor: IntentExtractor

    @Named("tab")
    @Inject
    internal lateinit var tabConfigurationProvider: StateFlow<@JvmSuppressWildcards TabConfiguration?>

    @Inject
    internal lateinit var suggestionsModel: SuggestionsModel

    override fun onCreate(savedInstanceState: Bundle?) {
        val lightningBrowserFrame = FrameLayout(this)
        rootBrowserContainer = FrameLayout(this)
        iptvFullscreenContainer = FrameLayout(this)
        val customFrame = FrameLayout(this)

        injector.browserComponentBuilder()
            .activity(this)
            .incognitoMode(this is IncognitoBrowserActivity)
            .browserFrame(lightningBrowserFrame)
            .customFrame(customFrame)
            .initialIntent(intent.takeIf { savedInstanceState == null })
            .build()
            .inject(this)

        super.onCreate(savedInstanceState)
        privacyAccepted = PrivacyPolicyDialog.isAccepted(this)
        PrivacyPolicyDialog.showIfNeeded(this) {
            privacyAccepted = true
            UnityAdsManager.init(this)
        }

        mdmController = MdmBrowserController(
            activity = this,
            launchFileChooser = { chooserIntent -> launcher.launch(chooserIntent) },
            isIncognitoLaunch = this is IncognitoBrowserActivity,
            onIptvFullscreenChanged = { full ->
                isIptvFullscreen = full
            },
            onTabCountChanged = { count ->
                presenter.updateMdmTabCount(count)
            }
        )

        presenter.onOpenInMdmBrowser = { url ->
            mdmController.openUrlInNewMdmTab(url)
        }
        presenter.onReturnToMdmHome = {
            mdmController.returnToMdmHome()
        }
        presenter.onOpenMdmTabs = {
            mdmController.openTabsManager()
        }

        rootBrowserContainer.addView(
            lightningBrowserFrame,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )
        rootBrowserContainer.addView(
            mdmController.createEmbeddedView(intent?.dataString),
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )

        setContent {
            val currentState = presenter.state.collectAsMutableState(
                produceState = { BrowserComposeState(it) },
                updateFrom = { updateFrom(it) }
            )

            LaunchedEffect(currentState.enableFullMenu) {
                mdmController.onLightningWebPageActive(currentState.enableFullMenu)
            }

            LaunchedEffect(isIptvFullscreen) {
                val rootView = mdmController.rootFrame
                if (isIptvFullscreen) {
                    if (rootView.parent !== iptvFullscreenContainer) {
                        (rootView.parent as? ViewGroup)?.removeView(rootView)
                        iptvFullscreenContainer.removeAllViews()
                        iptvFullscreenContainer.addView(
                            rootView,
                            FrameLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT
                            )
                        )
                    }
                    setFullscreen(enabled = true, immersive = true)
                } else {
                    if (rootView.parent !== rootBrowserContainer) {
                        (rootView.parent as? ViewGroup)?.removeView(rootView)
                        rootBrowserContainer.addView(
                            rootView,
                            FrameLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT
                            )
                        )
                    }
                    if (!currentState.showCustomView) {
                        setFullscreen(enabled = false, immersive = false)
                    }
                }
            }

            BrowserTheme(appThemeStateFlow) {
                Box(modifier = Modifier.fillMaxSize()) {
                    BrowserScreen(
                        tabConfigurationProvider,
                        useBlackStatusBarStateFlow,
                        currentState,
                        presenter,
                        rootBrowserContainer,
                        customFrame,
                        suggestionsModel
                    )

                    if (isIptvFullscreen) {
                        AndroidView(
                            factory = { iptvFullscreenContainer },
                            modifier = Modifier.fillMaxSize()
                        )
                    }

                    if (privacyAccepted && !currentState.showCustomView) {
                        AndroidView(
                            factory = { ctx ->
                                FrameLayout(ctx).also { bannerContainer ->
                                    UnityAdsManager.attachBanner(this@BrowserActivity, bannerContainer)
                                }
                            },
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .navigationBarsPadding()
                                .height(50.dp)
                        )
                    }
                }

                if (!isIptvFullscreen) {
                    if (currentState.showCustomView) {
                        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_USER_LANDSCAPE
                        setFullscreen(enabled = true, immersive = true)
                    } else {
                        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                        setFullscreen(enabled = false, immersive = false)
                    }
                }
            }
        }

        presenter.onViewAttached(this)

        tabPager.longPressListener = { id, longPress ->
            presenter.onEvent(BrowserUiEvent.PageLongPress(id, longPress))
        }

        onBackPressedDispatcher.addCallback {
            if (isIptvFullscreen || mdmController.isVisible()) {
                mdmController.handleBackPressed {
                    presenter.onEvent(BrowserUiEvent.NavigateBack)
                }
            } else {
                presenter.onEvent(BrowserUiEvent.NavigateBack)
            }
        }
    }

    @SuppressLint("StateFlowValueCalledInComposition")
    @Composable
    fun <T, R> StateFlow<T>.collectAsMutableState(
        produceState: (T) -> R,
        updateFrom: R.(T) -> Unit
    ): R {
        val state = remember { produceState(value) }
        LaunchedEffect(null) {
            collectLatest {
                state.updateFrom(it)
            }
        }
        return state
    }

    override fun onNewIntent(intent: Intent) {
        intentExtractor.extractUrlFromIntent(intent)?.let {
            presenter.onEvent(BrowserUiEvent.NewAction(it))
        }
        super.onNewIntent(intent)
    }

    override fun onDestroy() {
        mdmController.onDestroy()
        super.onDestroy()
        presenter.onViewDetached()
    }

    override fun onResume() {
        UnityAdsManager.isShowingFullscreenAd = false
        super.onResume()
        mdmController.onResume()
        presenter.onViewShown()
    }

    override fun onPause() {
        mdmController.onPause()
        super.onPause()
        if (!UnityAdsManager.isShowingFullscreenAd) {
            presenter.onViewHidden()
        }
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        return keyEventAdapter.adaptKeyEvent(event)?.let {
            presenter.onEvent(BrowserUiEvent.KeyComboClick(it))
            true
        } ?: super.onKeyUp(keyCode, event)
    }

    override fun showFileChooser(intent: Intent) {
        launcher.launch(intent)
    }

    private fun setFullscreen(enabled: Boolean, immersive: Boolean) {
        WindowCompat.getInsetsController(window, window.decorView).apply {
            if (enabled) {
                systemBarsBehavior =
                    WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                if (immersive) {
                    hide(WindowInsetsCompat.Type.systemBars())
                } else {
                    hide(WindowInsetsCompat.Type.statusBars())
                }
            } else {
                systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_DEFAULT
                show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }
}