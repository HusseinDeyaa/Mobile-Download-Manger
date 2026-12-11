package acr.browser.lightning.iptv.ui

import acr.browser.lightning.iptv.data.AspectMode
import acr.browser.lightning.iptv.data.PlaybackStatus
import acr.browser.lightning.iptv.data.PlaylistRepository
import acr.browser.lightning.iptv.data.SavedPlaylistSource
import acr.browser.lightning.iptv.data.TvChannel
import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
import android.media.AudioManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.annotation.OptIn
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

data class TvUiState(
    val isPoweredOn: Boolean = true,
    val channels: List<TvChannel> = emptyList(),
    val currentChannelIndex: Int = 0,
    val virtualChannelNumber: Int = 1,
    val volume: Float = 0.5f,
    val aspectMode: AspectMode = AspectMode.FIT,
    val isZoomedFullscreen: Boolean = false,
    val isLandscape: Boolean = false,
    val playbackStatus: PlaybackStatus = PlaybackStatus.READY,
    val isPlaying: Boolean = false,
    val errorMessage: String? = null,
    val isLoadingPlaylist: Boolean = false,
    val playlistError: String? = null,
    val lastPlaylistUrl: String = "",
    val savedSources: List<SavedPlaylistSource> = emptyList(),
    val rawPlaylistContent: String = "",
    val osdBanner: String? = null,
    val saveMessage: String? = null
) {
    val activeChannel: TvChannel?
        get() = channels.getOrNull(currentChannelIndex)

    val displayedChannelNumber: Int
        get() = activeChannel?.number ?: virtualChannelNumber

    val formattedChannelCode: String
        get() = "CH ${displayedChannelNumber.toString().padStart(2, '0')}"

    val volumePercent: Int
        get() = (volume * 100f).toInt().coerceIn(0, 100)
}

class TvViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    private val repository = PlaylistRepository(appContext)
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    private val _uiState = MutableStateFlow(TvUiState(volume = readSystemVolumeRatio()))
    val uiState: StateFlow<TvUiState> = _uiState.asStateFlow()

    val player: ExoPlayer = createExoPlayer(application)

    private var osdJob: Job? = null
    private var persistJob: Job? = null

    private val volumeReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == "android.media.VOLUME_CHANGED_ACTION") {
                syncVolumeFromSystem(showOsdIfChanged = true)
            }
        }
    }

    private val volumeObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) {
            super.onChange(selfChange)
            syncVolumeFromSystem(showOsdIfChanged = false)
        }
    }

    private val playerListener = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            if (!_uiState.value.isPoweredOn) return
            val status = when (playbackState) {
                Player.STATE_BUFFERING -> PlaybackStatus.BUFFERING
                Player.STATE_READY -> {
                    if (player.playWhenReady) PlaybackStatus.PLAYING else PlaybackStatus.READY
                }
                Player.STATE_ENDED -> PlaybackStatus.READY
                Player.STATE_IDLE -> {
                    if (_uiState.value.activeChannel != null) PlaybackStatus.LOADING else PlaybackStatus.READY
                }
                else -> PlaybackStatus.READY
            }
            _uiState.update {
                it.copy(
                    playbackStatus = status,
                    isPlaying = player.isPlaying,
                    errorMessage = if (status == PlaybackStatus.PLAYING) null else it.errorMessage
                )
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (!_uiState.value.isPoweredOn) return
            _uiState.update {
                it.copy(
                    isPlaying = isPlaying,
                    playbackStatus = if (isPlaying) {
                        PlaybackStatus.PLAYING
                    } else if (player.playbackState == Player.STATE_BUFFERING) {
                        PlaybackStatus.BUFFERING
                    } else {
                        PlaybackStatus.READY
                    },
                    errorMessage = if (isPlaying) null else it.errorMessage
                )
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            if (!_uiState.value.isPoweredOn) return
            _uiState.update {
                it.copy(
                    isPlaying = false,
                    playbackStatus = PlaybackStatus.ERROR,
                    errorMessage = error.localizedMessage ?: "تعذر تشغيل بث القناة"
                )
            }
        }
    }

    init {
        player.addListener(playerListener)
        registerVolumeObservers()
        viewModelScope.launch {
            val saved = repository.loadPersistedState()
            val systemVol = readSystemVolumeRatio()
            _uiState.update {
                it.copy(
                    channels = saved.channels,
                    currentChannelIndex = saved.currentChannelIndex,
                    volume = systemVol,
                    aspectMode = saved.aspectMode,
                    isPoweredOn = saved.isPoweredOn,
                    lastPlaylistUrl = saved.lastPlaylistUrl,
                    savedSources = saved.savedSources,
                    rawPlaylistContent = saved.rawPlaylistContent,
                    playbackStatus = if (saved.isPoweredOn) PlaybackStatus.READY else PlaybackStatus.POWER_OFF
                )
            }
            player.volume = if (saved.isPoweredOn) 1f else 0f
            if (saved.isPoweredOn && saved.channels.isNotEmpty()) {
                playChannelAt(saved.currentChannelIndex, showOsd = false)
            }
        }
    }

    @OptIn(UnstableApi::class)
    private fun createExoPlayer(application: Application): ExoPlayer {
        val httpFactory = DefaultHttpDataSource.Factory()
            .setUserAgent("RetroTV-IPTV/1.0")
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(12_000)
            .setReadTimeoutMs(20_000)

        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .build()

        return ExoPlayer.Builder(application)
            .setMediaSourceFactory(DefaultMediaSourceFactory(application).setDataSourceFactory(httpFactory))
            .setAudioAttributes(audioAttributes, true)
            .setHandleAudioBecomingNoisy(true)
            .build()
    }

    fun togglePower() {
        val newPower = !_uiState.value.isPoweredOn
        _uiState.update {
            it.copy(
                isPoweredOn = newPower,
                isZoomedFullscreen = if (newPower) it.isZoomedFullscreen else false,
                playbackStatus = if (newPower) PlaybackStatus.READY else PlaybackStatus.POWER_OFF,
                isPlaying = false,
                errorMessage = if (newPower) it.errorMessage else null
            )
        }
        if (newPower) {
            player.volume = 1f
            val ch = _uiState.value.activeChannel
            if (ch != null) {
                playChannelAt(_uiState.value.currentChannelIndex, showOsd = true)
            } else {
                showOsd(_uiState.value.formattedChannelCode)
            }
        } else {
            player.pause()
            player.stop()
            player.volume = 0f
        }
        schedulePersistPreferences()
    }

    fun togglePlayPause() {
        if (!_uiState.value.isPoweredOn || _uiState.value.activeChannel == null) return
        if (player.isPlaying) {
            player.pause()
            showOsd("PAUSED")
        } else {
            if (player.playbackState == Player.STATE_IDLE || player.playbackState == Player.STATE_ENDED) {
                player.prepare()
            }
            player.play()
            showOsd("PLAY")
        }
    }

    fun seekBy(deltaMs: Long) {
        if (!_uiState.value.isPoweredOn || _uiState.value.activeChannel == null) return
        val duration = player.duration
        val current = player.currentPosition
        val target = if (duration > 0) {
            (current + deltaMs).coerceIn(0L, duration)
        } else {
            (current + deltaMs).coerceAtLeast(0L)
        }
        player.seekTo(target)
        val label = if (deltaMs >= 0) "+${deltaMs / 1000}s" else "${deltaMs / 1000}s"
        showOsd("SEEK $label")
    }

    fun seekTo(positionMs: Long) {
        if (!_uiState.value.isPoweredOn || _uiState.value.activeChannel == null) return
        player.seekTo(positionMs.coerceAtLeast(0L))
    }

    fun stepChannel(delta: Int) {
        if (!_uiState.value.isPoweredOn) return
        val channels = _uiState.value.channels
        if (channels.isEmpty()) {
            val nextVirtual = ((_uiState.value.virtualChannelNumber - 1 + delta).mod(99)) + 1
            _uiState.update { it.copy(virtualChannelNumber = nextVirtual) }
            showOsd("CH ${nextVirtual.toString().padStart(2, '0')}")
            return
        }
        val nextIndex = (_uiState.value.currentChannelIndex + delta).mod(channels.size)
        selectChannel(nextIndex)
    }

    fun selectChannel(index: Int) {
        val channels = _uiState.value.channels
        if (index !in channels.indices) return
        if (!_uiState.value.isPoweredOn) {
            _uiState.update { it.copy(isPoweredOn = true) }
            player.volume = 1f
        }
        playChannelAt(index, showOsd = true)
        schedulePersistPreferences()
    }

    private fun playChannelAt(index: Int, showOsd: Boolean) {
        val channel = _uiState.value.channels.getOrNull(index) ?: return
        _uiState.update {
            it.copy(
                currentChannelIndex = index,
                playbackStatus = PlaybackStatus.LOADING,
                errorMessage = null
            )
        }
        if (showOsd) {
            val num = channel.number.toString().padStart(2, '0')
            showOsd("CH $num • ${channel.name}")
        }
        player.setMediaItem(MediaItem.fromUri(channel.streamUrl))
        player.prepare()
        player.playWhenReady = true
    }

    fun retryCurrentStream() {
        if (!_uiState.value.isPoweredOn) return
        if (_uiState.value.activeChannel != null) {
            playChannelAt(_uiState.value.currentChannelIndex, showOsd = true)
        }
    }

    fun setVolume(newVolume: Float, showSystemUi: Boolean = true) {
        val clamped = newVolume.coerceIn(0f, 1f)
        val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val currentStep = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC).coerceIn(0, maxVol)
        val targetStep = (clamped * maxVol).roundToInt().coerceIn(0, maxVol)
        if (targetStep != currentStep) {
            val flags = if (showSystemUi) AudioManager.FLAG_SHOW_UI else 0
            audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, targetStep, flags)
        }
        _uiState.update { it.copy(volume = clamped) }
        if (_uiState.value.isPoweredOn) {
            player.volume = 1f
            showOsd("VOL ${(clamped * 100).roundToInt()}%")
        }
        schedulePersistPreferences()
    }

    fun stepVolume(delta: Float) {
        if (delta == 0f) return
        val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val minStep = 1f / maxVol.toFloat()
        val effectiveDelta = if (delta > 0f) maxOf(delta, minStep) else -maxOf(abs(delta), minStep)
        setVolume((_uiState.value.volume + effectiveDelta).coerceIn(0f, 1f), showSystemUi = true)
    }

    private fun readSystemVolumeRatio(): Float {
        val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val currentStep = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC).coerceIn(0, maxVol)
        return currentStep.toFloat() / maxVol.toFloat()
    }

    private fun syncVolumeFromSystem(showOsdIfChanged: Boolean) {
        val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val currentStep = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC).coerceIn(0, maxVol)
        val uiStep = (_uiState.value.volume * maxVol).roundToInt().coerceIn(0, maxVol)
        if (currentStep != uiStep) {
            val ratio = currentStep.toFloat() / maxVol.toFloat()
            _uiState.update { it.copy(volume = ratio) }
            if (showOsdIfChanged && _uiState.value.isPoweredOn) {
                showOsd("VOL ${(ratio * 100).roundToInt()}%")
            }
        }
    }

    private fun registerVolumeObservers() {
        try {
            ContextCompat.registerReceiver(
                appContext,
                volumeReceiver,
                IntentFilter("android.media.VOLUME_CHANGED_ACTION"),
                ContextCompat.RECEIVER_EXPORTED
            )
        } catch (_: Exception) {
        }
        try {
            appContext.contentResolver.registerContentObserver(
                Settings.System.CONTENT_URI,
                true,
                volumeObserver
            )
        } catch (_: Exception) {
        }
    }

    fun cycleAspectMode() {
        val next = _uiState.value.aspectMode.next()
        _uiState.update { it.copy(aspectMode = next) }
        if (_uiState.value.isPoweredOn) {
            showOsd("ASPECT ${next.labelOsd}")
        }
        schedulePersistPreferences()
    }

    fun toggleZoomFullscreen() {
        _uiState.update { it.copy(isZoomedFullscreen = !it.isZoomedFullscreen) }
    }

    fun setZoomFullscreen(zoomed: Boolean) {
        _uiState.update { it.copy(isZoomedFullscreen = zoomed) }
    }

    fun syncOrientation(isLandscape: Boolean) {
        _uiState.update { it.copy(isLandscape = isLandscape) }
    }

    fun saveCurrentPlaylistAsTxt() {
        viewModelScope.launch {
            val s = _uiState.value
            val titleHint = s.savedSources.firstOrNull()?.title ?: "iptv_playlist"
            val result = repository.savePlaylistAsTxtToMdm(
                channels = s.channels,
                rawContent = s.rawPlaylistContent,
                titleHint = titleHint
            )
            result.fold(
                onSuccess = { savedPath ->
                    _uiState.update { it.copy(saveMessage = "تم حفظ القائمة في: $savedPath") }
                },
                onFailure = { err ->
                    _uiState.update { it.copy(saveMessage = err.localizedMessage ?: "تعذر حفظ القائمة") }
                }
            )
        }
    }

    fun clearSaveMessage() {
        _uiState.update { it.copy(saveMessage = null) }
    }

    fun loadPlaylistFromUrl(url: String, onSuccess: () -> Unit = {}) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingPlaylist = true, playlistError = null) }
            val result = repository.fetchFromUrl(url)
            result.fold(
                onSuccess = { (rawText, parsed) ->
                    val normalizedUrl = url.trim().let {
                        if (!it.startsWith("http://", true) && !it.startsWith("https://", true)) "https://$it" else it
                    }
                    val hostTitle = Uri.parse(normalizedUrl).host?.removePrefix("www.") ?: "قائمة رابط"
                    val newSource = SavedPlaylistSource(
                        title = hostTitle,
                        source = normalizedUrl,
                        isUrl = true,
                        channelCount = parsed.size
                    )
                    val updatedSources = (listOf(newSource) + _uiState.value.savedSources
                        .filterNot { it.source == normalizedUrl })
                        .take(6)

                    repository.saveChannels(parsed, rawText)
                    _uiState.update {
                        it.copy(
                            isLoadingPlaylist = false,
                            channels = parsed,
                            currentChannelIndex = 0,
                            lastPlaylistUrl = normalizedUrl,
                            savedSources = updatedSources,
                            rawPlaylistContent = rawText,
                            playlistError = null,
                            isPoweredOn = true
                        )
                    }
                    player.volume = 1f
                    playChannelAt(0, showOsd = true)
                    schedulePersistPreferences()
                    onSuccess()
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            isLoadingPlaylist = false,
                            playlistError = err.localizedMessage ?: "تعذر تحميل رابط القائمة"
                        )
                    }
                }
            )
        }
    }

    fun loadPlaylistFromUri(uri: Uri) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingPlaylist = true, playlistError = null) }
            val result = repository.loadFromUri(uri)
            result.fold(
                onSuccess = { (name, rawText, parsed) ->
                    val newSource = SavedPlaylistSource(
                        title = name,
                        source = uri.toString(),
                        isUrl = false,
                        channelCount = parsed.size
                    )
                    val updatedSources = (listOf(newSource) + _uiState.value.savedSources
                        .filterNot { it.title == name && !it.isUrl })
                        .take(6)

                    repository.saveChannels(parsed, rawText)
                    _uiState.update {
                        it.copy(
                            isLoadingPlaylist = false,
                            channels = parsed,
                            currentChannelIndex = 0,
                            savedSources = updatedSources,
                            rawPlaylistContent = rawText,
                            playlistError = null,
                            isPoweredOn = true
                        )
                    }
                    player.volume = 1f
                    playChannelAt(0, showOsd = true)
                    schedulePersistPreferences()
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            isLoadingPlaylist = false,
                            playlistError = err.localizedMessage ?: "تعذر قراءة ملف M3U"
                        )
                    }
                }
            )
        }
    }

    fun clearPlaylist() {
        viewModelScope.launch {
            player.stop()
            player.clearMediaItems()
            repository.saveChannels(emptyList(), "")
            _uiState.update {
                it.copy(
                    channels = emptyList(),
                    currentChannelIndex = 0,
                    virtualChannelNumber = 1,
                    rawPlaylistContent = "",
                    isPlaying = false,
                    playbackStatus = if (it.isPoweredOn) PlaybackStatus.READY else PlaybackStatus.POWER_OFF,
                    errorMessage = null
                )
            }
            schedulePersistPreferences()
        }
    }

    fun clearPlaylistError() {
        _uiState.update { it.copy(playlistError = null) }
    }

    fun onHostPause() {
        if (player.isPlaying) {
            player.pause()
        }
    }

    fun onHostResume() {
        syncVolumeFromSystem(showOsdIfChanged = false)
        val state = _uiState.value
        if (state.isPoweredOn && state.activeChannel != null && !player.isPlaying) {
            player.playWhenReady = true
        }
    }

    private fun showOsd(text: String) {
        osdJob?.cancel()
        _uiState.update { it.copy(osdBanner = text) }
        osdJob = viewModelScope.launch {
            delay(2600)
            _uiState.update { it.copy(osdBanner = null) }
        }
    }

    private fun schedulePersistPreferences() {
        persistJob?.cancel()
        persistJob = viewModelScope.launch {
            delay(350)
            val s = _uiState.value
            repository.savePreferences(
                channelIndex = s.currentChannelIndex,
                volume = s.volume,
                aspectMode = s.aspectMode,
                isPoweredOn = s.isPoweredOn,
                lastUrl = s.lastPlaylistUrl,
                savedSources = s.savedSources
            )
        }
    }

    override fun onCleared() {
        super.onCleared()
        try {
            appContext.unregisterReceiver(volumeReceiver)
        } catch (_: Exception) {
        }
        try {
            appContext.contentResolver.unregisterContentObserver(volumeObserver)
        } catch (_: Exception) {
        }
        player.removeListener(playerListener)
        player.release()
    }
}