package acr.browser.lightning.mdm

import android.app.Activity
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.unity3d.ads.AdExpiredListener
import com.unity3d.ads.BannerAd
import com.unity3d.ads.BannerConfiguration
import com.unity3d.ads.BannerShowListener
import com.unity3d.ads.BannerSize
import com.unity3d.ads.InitializationConfiguration
import com.unity3d.ads.InterstitialAd
import com.unity3d.ads.InterstitialShowListener
import com.unity3d.ads.LoadConfiguration
import com.unity3d.ads.RewardedAd
import com.unity3d.ads.RewardedShowListener
import com.unity3d.ads.ShowConfiguration
import com.unity3d.ads.ShowFinishState
import com.unity3d.ads.UnityAds
import com.unity3d.ads.UnityAdsError
import java.lang.ref.WeakReference

object UnityAdsManager {

    private const val GAME_ID = "800459262"
    private const val BANNER_ID = "BP_Banner_Android"
    private const val INTERSTITIAL_ID = "BP_Interstitial_Android"
    private const val REWARDED_ID = "BP_Rewarded_Android"
    private const val TEST_MODE = true

    @Volatile
    var isShowingFullscreenAd = false

    private val mainHandler = Handler(Looper.getMainLooper())
    private var initialized = false
    private var initializing = false
    private val pendingReadyCallbacks = mutableListOf<() -> Unit>()

    private var initAttempt = 0
    private var bannerAttempt = 0
    private var interstitialAttempt = 0
    private var rewardedAttempt = 0

    private var loadedInterstitial: InterstitialAd? = null
    private var loadedRewarded: RewardedAd? = null
    private var loadedBanner: BannerAd? = null

    private var lastBannerActivityRef: WeakReference<Activity>? = null
    private var lastBannerContainerRef: WeakReference<FrameLayout>? = null

    private var bannerRetryRunnable: Runnable? = null
    private var interstitialRetryRunnable: Runnable? = null
    private var rewardedRetryRunnable: Runnable? = null

    var isBannerLoaded by mutableStateOf(false)
        private set

    private fun nextRetryDelayMs(attempt: Int): Long = when (attempt) {
        0 -> 3_000L
        1 -> 10_000L
        else -> 30_000L
    }

    fun init(context: Context, onReady: (() -> Unit)? = null) {
        val appCtx = context.applicationContext
        mainHandler.post {
            if (initialized) {
                onReady?.invoke()
                return@post
            }
            if (onReady != null) {
                pendingReadyCallbacks.add(onReady)
            }
            if (initializing) return@post
            initializing = true

            val config = InitializationConfiguration.Builder(GAME_ID)
                .withContext(appCtx)
                .withTestMode(TEST_MODE)
                .build()

            UnityAds.initialize(config) { error ->
                mainHandler.post {
                    initializing = false
                    if (error == null) {
                        initialized = true
                        initAttempt = 0
                        Log.d("UnityAdsManager", "تمت التهيئة بنجاح")
                        loadInterstitial()
                        loadRewarded()
                        val callbacks = pendingReadyCallbacks.toList()
                        pendingReadyCallbacks.clear()
                        callbacks.forEach { it.invoke() }
                    } else {
                        Log.e("UnityAdsManager", "فشل التهيئة: ${error.message}")
                        val delay = nextRetryDelayMs(initAttempt)
                        initAttempt++
                        mainHandler.postDelayed({
                            if (!initialized) init(appCtx)
                        }, delay)
                    }
                }
            }
        }
    }

    private fun cancelBannerRetry() {
        bannerRetryRunnable?.let { mainHandler.removeCallbacks(it) }
        bannerRetryRunnable = null
    }

    private fun cancelInterstitialRetry() {
        interstitialRetryRunnable?.let { mainHandler.removeCallbacks(it) }
        interstitialRetryRunnable = null
    }

    private fun cancelRewardedRetry() {
        rewardedRetryRunnable?.let { mainHandler.removeCallbacks(it) }
        rewardedRetryRunnable = null
    }

    private fun scheduleBannerRetry() {
        cancelBannerRetry()
        val delay = nextRetryDelayMs(bannerAttempt)
        bannerAttempt++
        val runnable = Runnable {
            val act = lastBannerActivityRef?.get()
            val cont = lastBannerContainerRef?.get()
            if (act != null && !act.isFinishing && !act.isDestroyed && cont != null) {
                Log.d("UnityAdsManager", "إعادة محاولة تحميل البانر...")
                attachBanner(act, cont)
            }
        }
        bannerRetryRunnable = runnable
        mainHandler.postDelayed(runnable, delay)
    }

    private fun scheduleInterstitialRetry() {
        cancelInterstitialRetry()
        val delay = nextRetryDelayMs(interstitialAttempt)
        interstitialAttempt++
        val runnable = Runnable {
            Log.d("UnityAdsManager", "إعادة محاولة تحميل الإعلان البيني...")
            loadInterstitial()
        }
        interstitialRetryRunnable = runnable
        mainHandler.postDelayed(runnable, delay)
    }

    private fun scheduleRewardedRetry() {
        cancelRewardedRetry()
        val delay = nextRetryDelayMs(rewardedAttempt)
        rewardedAttempt++
        val runnable = Runnable {
            Log.d("UnityAdsManager", "إعادة محاولة تحميل إعلان المكافأة...")
            loadRewarded()
        }
        rewardedRetryRunnable = runnable
        mainHandler.postDelayed(runnable, delay)
    }

    // ---------- 1. إعلان البانر (Banner) ----------
    fun attachBanner(activity: Activity, container: FrameLayout) {
        lastBannerActivityRef = WeakReference(activity)
        lastBannerContainerRef = WeakReference(container)

        init(activity) {
            val existingView = loadedBanner?.view
            if (existingView != null) {
                cancelBannerRetry()
                bannerAttempt = 0
                mainHandler.post {
                    (existingView.parent as? ViewGroup)?.removeView(existingView)
                    container.removeAllViews()
                    container.addView(
                        existingView,
                        FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT
                        )
                    )
                    isBannerLoaded = true
                }
                return@init
            }

            isBannerLoaded = false

            val showListener = object : BannerShowListener {
                override fun onImpression(banner: BannerAd) {
                    cancelBannerRetry()
                    bannerAttempt = 0
                    isBannerLoaded = true
                }

                override fun onClicked(banner: BannerAd) {}

                override fun onFailedToShow(banner: BannerAd, error: UnityAdsError) {
                    isBannerLoaded = false
                    Log.e("UnityAdsManager", "فشل عرض البانر: ${error.message}")
                    scheduleBannerRetry()
                }
            }

            val bannerConfig = BannerConfiguration.Builder(
                BANNER_ID,
                BannerSize(320, 50),
                showListener
            ).build()

            BannerAd.load(bannerConfig) { bannerAd, error ->
                if (bannerAd != null) {
                    cancelBannerRetry()
                    bannerAttempt = 0
                    loadedBanner = bannerAd
                    val bannerView = bannerAd.view
                    mainHandler.post {
                        (bannerView.parent as? ViewGroup)?.removeView(bannerView)
                        container.removeAllViews()
                        container.addView(
                            bannerView,
                            FrameLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.WRAP_CONTENT
                            )
                        )
                        isBannerLoaded = true
                    }
                } else {
                    isBannerLoaded = false
                    if (error != null) {
                        Log.e("UnityAdsManager", "فشل تحميل البانر: ${error.message}")
                    }
                    scheduleBannerRetry()
                }
            }
        }
    }

    // ---------- 2. الإعلان البيني (Interstitial) ----------
    fun loadInterstitial() {
        cancelInterstitialRetry()
        val config = LoadConfiguration.Builder(INTERSTITIAL_ID).build()
        InterstitialAd.load(config) { ad, error ->
            if (ad != null) {
                cancelInterstitialRetry()
                interstitialAttempt = 0
                loadedInterstitial = ad
                ad.onAdExpired = AdExpiredListener {
                    loadedInterstitial = null
                    loadInterstitial()
                }
            } else {
                if (error != null) {
                    Log.e("UnityAdsManager", "فشل تحميل البيني: ${error.message}")
                }
                scheduleInterstitialRetry()
            }
        }
    }

    fun showInterstitial(activity: Activity, onClosed: (() -> Unit)? = null) {
        val ad = loadedInterstitial
        if (ad == null) {
            loadInterstitial()
            onClosed?.invoke()
            return
        }
        isShowingFullscreenAd = true
        val showConfig = ShowConfiguration.Builder().build()
        ad.show(activity, showConfig, object : InterstitialShowListener {
            override fun onStarted(unityAd: InterstitialAd) {}
            override fun onClicked(unityAd: InterstitialAd) {}
            override fun onCompleted(unityAd: InterstitialAd, state: ShowFinishState) {
                isShowingFullscreenAd = false
                loadedInterstitial = null
                loadInterstitial()
                mainHandler.post { onClosed?.invoke() }
            }

            override fun onFailed(unityAd: InterstitialAd, error: UnityAdsError) {
                isShowingFullscreenAd = false
                loadedInterstitial = null
                loadInterstitial()
                mainHandler.post {
                    onClosed?.invoke()
                }
            }
        })
    }

    // ---------- 3. إعلان المكافأة (Rewarded Video) ----------
    fun loadRewarded() {
        cancelRewardedRetry()
        val config = LoadConfiguration.Builder(REWARDED_ID).build()
        RewardedAd.load(config) { ad, error ->
            if (ad != null) {
                cancelRewardedRetry()
                rewardedAttempt = 0
                loadedRewarded = ad
                ad.onAdExpired = AdExpiredListener {
                    loadedRewarded = null
                    loadRewarded()
                }
            } else {
                if (error != null) {
                    Log.e("UnityAdsManager", "فشل تحميل المكافأة: ${error.message}")
                }
                scheduleRewardedRetry()
            }
        }
    }

    fun showRewarded(activity: Activity, onRewardEarned: () -> Unit) {
        val ad = loadedRewarded
        if (ad == null) {
            loadRewarded()
            showInterstitial(activity) {
                onRewardEarned()
            }
            return
        }

        isShowingFullscreenAd = true
        var earned = false
        val showConfig = ShowConfiguration.Builder().build()
        ad.show(activity, showConfig, object : RewardedShowListener {
            override fun onStarted(unityAd: RewardedAd) {}
            override fun onClicked(unityAd: RewardedAd) {}
            override fun onRewarded(rewardedAd: RewardedAd) {
                earned = true
            }

            override fun onCompleted(unityAd: RewardedAd, state: ShowFinishState) {
                isShowingFullscreenAd = false
                loadedRewarded = null
                loadRewarded()
                mainHandler.post {
                    if (earned || state == ShowFinishState.COMPLETED) {
                        onRewardEarned()
                    } else {
                        Toast.makeText(
                            activity,
                            "يجب إكمال مشاهدة الإعلان لبدء التنزيل",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
            }

            override fun onFailed(unityAd: RewardedAd, error: UnityAdsError) {
                isShowingFullscreenAd = false
                loadedRewarded = null
                loadRewarded()
                mainHandler.post {
                    onRewardEarned()
                }
            }
        })
    }
}