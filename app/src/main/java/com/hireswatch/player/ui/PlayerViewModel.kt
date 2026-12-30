package com.hireswatch.player.ui

import android.app.Application
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.MoreExecutors
import com.hireswatch.player.HiResWatchApp
import com.hireswatch.player.audio.AudioOutputInfo
import com.hireswatch.player.audio.AudioOutputInfoProvider
import com.hireswatch.player.audio.LoudnessAnalyzer
import com.hireswatch.player.audio.PlaybackService
import com.hireswatch.player.companion.WatchCompanionSyncManager
import com.hireswatch.player.companion.WatchWearListenerService
import com.hireswatch.player.data.model.EqPreset
import com.hireswatch.player.data.model.EqPresets
import com.hireswatch.player.data.model.LoudnessTarget
import com.hireswatch.player.data.model.NormalizationMode
import com.hireswatch.player.data.model.PlatformAccount
import com.hireswatch.player.data.model.PlatformType
import com.hireswatch.player.data.model.Track
import com.hireswatch.player.data.model.TrackSource
import com.hireswatch.player.transfer.WifiTransferServer
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class PlayerUiState(
    val currentTrack: Track? = null,
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val activePreset: EqPreset = EqPresets.ALL.first(),
    val customBandsDb: FloatArray = FloatArray(10),
    val extraBassDb: Float = 0f,
    val limiterEnabled: Boolean = true,
    val normalizationMode: NormalizationMode = NormalizationMode.SMART_LIMIT,
    val loudnessTarget: LoudnessTarget = LoudnessTarget.STREAMING,
    val appliedGainDb: Float = 0f,
    val isAnalyzingLoudness: Boolean = false,
    val analyzeProgressText: String = "",
    val wifiServerRunning: Boolean = false,
    val wifiServerUrl: String = "",
    val statusMessage: String = "",
    val accounts: Map<PlatformType, PlatformAccount> = emptyMap(),
    val outputInfo: AudioOutputInfo? = null,
    val selectedFilter: TrackSource? = null,
    val companionConnected: Boolean = false,
    val companionSyncing: Boolean = false
)

@OptIn(UnstableApi::class)
class PlayerViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as HiResWatchApp
    private val settings = app.settingsStore
    private val dsp = app.masteringAudioProcessor
    private val musicRepo = app.musicRepository
    private val platformRepo = app.platformImportRepository

    val tracks: StateFlow<List<Track>> = musicRepo.tracksFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _uiState = MutableStateFlow(initialState())
    val uiState: StateFlow<PlayerUiState> = _uiState.asStateFlow()

    private var controller: MediaController? = null
    private val wifiServer = WifiTransferServer(
        context = app,
        musicRepository = musicRepo,
        db = app.database,
        settingsStore = settings,
        onEvent = { msg ->
            _uiState.update { it.copy(statusMessage = msg) }
            refreshAccounts()
        }
    )

    private val companionReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                WatchWearListenerService.ACTION_COMPANION_UPDATED -> {
                    refreshAccounts()
                    _uiState.update {
                        it.copy(
                            companionConnected = true,
                            companionSyncing = false,
                            statusMessage = "Đã tự đồng bộ tài khoản từ điện thoại"
                        )
                    }
                }
                WatchWearListenerService.ACTION_COMPANION_AUDIO_RECEIVED -> {
                    val title = intent.getStringExtra("title").orEmpty()
                    val badge = intent.getStringExtra("badge").orEmpty()
                    _uiState.update {
                        it.copy(statusMessage = "Đã nhận từ ĐT: $title [$badge]")
                    }
                }
            }
        }
    }

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            _uiState.update { it.copy(isPlaying = isPlaying) }
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            val id = mediaItem?.mediaId ?: return
            viewModelScope.launch {
                val track = app.database.trackDao().getById(id)
                _uiState.update { it.copy(currentTrack = track) }
                applyNormalizationForCurrentTrack(track)
                refreshOutputInfo()
            }
        }
    }

    init {
        registerCompanionReceiver()
        connectMediaController()
        refreshOutputInfo()
        startProgressTicker()
        syncWithPhoneCompanion(silent = true)
    }

    private fun registerCompanionReceiver() {
        val filter = IntentFilter().apply {
            addAction(WatchWearListenerService.ACTION_COMPANION_UPDATED)
            addAction(WatchWearListenerService.ACTION_COMPANION_AUDIO_RECEIVED)
        }
        if (Build.VERSION.SDK_INT >= 33) {
            app.registerReceiver(companionReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            ContextCompat.registerReceiver(
                app,
                companionReceiver,
                filter,
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
        }
    }

    private fun initialState(): PlayerUiState {
        val preset = EqPresets.findById(settings.selectedPresetId)
        val custom = settings.customBandGainsDb.copyOf()
        val effective = if (preset.id == "custom") preset.copy(bandGainsDb = custom) else preset
        return PlayerUiState(
            activePreset = effective,
            customBandsDb = custom,
            extraBassDb = settings.extraBassDb,
            limiterEnabled = settings.limiterEnabled,
            normalizationMode = settings.normalizationMode,
            loudnessTarget = settings.loudnessTarget,
            accounts = loadAccounts()
        )
    }

    private fun loadAccounts(): Map<PlatformType, PlatformAccount> {
        return PlatformType.entries.associateWith { platformRepo.getAccount(it) }
    }

    fun refreshAccounts() {
        _uiState.update { it.copy(accounts = loadAccounts()) }
    }

    fun refreshOutputInfo() {
        val info = AudioOutputInfoProvider.inspect(app, dsp.lastActiveSampleRateHz)
        _uiState.update { it.copy(outputInfo = info) }
    }

    /**
     * Automatically asks paired Phone Companion app for any linked Spotify / YouTube / SoundCloud
     * accounts & imported playlists so user never has to re-login on the watch.
     */
    fun syncWithPhoneCompanion(silent: Boolean = false) {
        if (_uiState.value.companionSyncing) return
        viewModelScope.launch {
            _uiState.update { it.copy(companionSyncing = true) }
            val result = runCatching {
                WatchCompanionSyncManager.requestSyncAndPull(
                    context = app,
                    settingsStore = settings,
                    db = app.database,
                    musicRepository = musicRepo
                )
            }.getOrNull()

            if (result != null) {
                refreshAccounts()
                _uiState.update {
                    it.copy(
                        companionConnected = result.phoneConnected,
                        companionSyncing = false,
                        statusMessage = if (!silent || result.linkedPlatformsCount > 0) result.message else it.statusMessage
                    )
                }
            } else {
                _uiState.update { it.copy(companionSyncing = false) }
            }
        }
    }

    private fun connectMediaController() {
        val token = SessionToken(app, ComponentName(app, PlaybackService::class.java))
        val future = MediaController.Builder(app, token).buildAsync()
        future.addListener(
            {
                runCatching {
                    controller = future.get().also { c ->
                        c.addListener(playerListener)
                        _uiState.update { it.copy(isPlaying = c.isPlaying) }
                    }
                }
            },
            MoreExecutors.directExecutor()
        )
    }

    private fun startProgressTicker() {
        viewModelScope.launch {
            while (true) {
                controller?.let { c ->
                    if (c.isPlaying || c.duration > 0) {
                        _uiState.update {
                            it.copy(
                                positionMs = c.currentPosition.coerceAtLeast(0L),
                                durationMs = c.duration.coerceAtLeast(0L),
                                appliedGainDb = dsp.lastAppliedGainDb
                            )
                        }
                    }
                }
                delay(500L)
            }
        }
    }

    fun setFilter(source: TrackSource?) {
        _uiState.update { it.copy(selectedFilter = source) }
    }

    fun playTrack(track: Track) {
        if (!track.canPlayDirectly) {
            val targetUrl = track.externalUrl ?: track.uri
            runCatching {
                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(targetUrl)).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                app.startActivity(intent)
                _uiState.update { it.copy(statusMessage = "Mở ${track.source.label}: ${track.title}") }
            }.onFailure {
                _uiState.update { it.copy(statusMessage = "Hãy tải file về từ app Phone Companion") }
            }
            return
        }

        val currentList = tracks.value.filter { it.canPlayDirectly }
        val queue = if (currentList.any { it.id == track.id }) currentList else listOf(track)
        val startIndex = queue.indexOfFirst { it.id == track.id }.coerceAtLeast(0)

        val mediaItems = queue.map { t ->
            val extras = Bundle().apply { putString("qualityBadge", t.qualityBadge) }
            MediaItem.Builder()
                .setMediaId(t.id)
                .setUri(t.effectivePlayableUri)
                .setMediaMetadata(
                    MediaMetadata.Builder()
                        .setTitle(t.title)
                        .setArtist(t.artist)
                        .setAlbumTitle(t.album)
                        .setExtras(extras)
                        .build()
                )
                .build()
        }

        controller?.let { c ->
            c.setMediaItems(mediaItems, startIndex, 0L)
            c.prepare()
            c.play()
        }

        settings.saveNowPlayingSnapshot(track.title, track.artist, track.qualityBadge, true)
        PlaybackService.activeInstance?.syncStandbySurfaces()

        _uiState.update { it.copy(currentTrack = track, isPlaying = true) }
        applyNormalizationForCurrentTrack(track)

        if (track.loudnessLufs == null && track.effectivePlayableUri.startsWith("file://")) {
            viewModelScope.launch {
                val res = LoudnessAnalyzer.analyze(app, track.effectivePlayableUri)
                if (res != null) {
                    app.database.trackDao().updateLoudness(
                        track.id, res.loudnessLufs, res.truePeak,
                        res.replayGainDb, res.sampleRateHz, res.bitDepth
                    )
                    val updated = app.database.trackDao().getById(track.id)
                    if (_uiState.value.currentTrack?.id == track.id) {
                        _uiState.update { it.copy(currentTrack = updated) }
                        applyNormalizationForCurrentTrack(updated)
                    }
                }
            }
        }
    }

    fun togglePlayPause() {
        controller?.let { if (it.isPlaying) it.pause() else it.play() }
    }

    fun skipNext() { controller?.seekToNextMediaItem() }
    fun skipPrevious() { controller?.seekToPreviousMediaItem() }

    fun selectPreset(preset: EqPreset) {
        val effective = if (preset.id == "custom") {
            preset.copy(bandGainsDb = _uiState.value.customBandsDb.copyOf())
        } else {
            preset
        }
        settings.selectedPresetId = effective.id
        dsp.updatePreset(effective)
        _uiState.update {
            it.copy(
                activePreset = effective,
                appliedGainDb = dsp.lastAppliedGainDb,
                statusMessage = "Chế độ: ${effective.name}"
            )
        }
    }

    fun updateCustomBand(index: Int, deltaDb: Float) {
        val bands = _uiState.value.customBandsDb.copyOf()
        bands[index] = (bands[index] + deltaDb).coerceIn(-12f, 12f)
        settings.customBandGainsDb = bands
        settings.selectedPresetId = "custom"
        val customPreset = EqPresets.findById("custom").copy(bandGainsDb = bands.copyOf())
        dsp.updatePreset(customPreset)
        _uiState.update { it.copy(customBandsDb = bands, activePreset = customPreset) }
    }

    fun setExtraBassDb(db: Float) {
        val clamped = db.coerceIn(0f, 10f)
        settings.extraBassDb = clamped
        dsp.updateExtraBassDb(clamped)
        _uiState.update { it.copy(extraBassDb = clamped) }
    }

    fun toggleLimiter() {
        val next = !_uiState.value.limiterEnabled
        settings.limiterEnabled = next
        dsp.updateLimiterEnabled(next)
        _uiState.update { it.copy(limiterEnabled = next) }
    }

    fun setNormalizationMode(mode: NormalizationMode) {
        settings.normalizationMode = mode
        _uiState.update { it.copy(normalizationMode = mode) }
        applyNormalizationForCurrentTrack(_uiState.value.currentTrack)
    }

    fun setLoudnessTarget(target: LoudnessTarget) {
        settings.loudnessTarget = target
        _uiState.update { it.copy(loudnessTarget = target) }
        applyNormalizationForCurrentTrack(_uiState.value.currentTrack)
    }

    private fun applyNormalizationForCurrentTrack(track: Track?) {
        val state = _uiState.value
        val gainDb = if (track == null || state.normalizationMode == NormalizationMode.OFF) {
            0f
        } else {
            LoudnessAnalyzer.computeGainDb(
                targetLufs = state.loudnessTarget.lufs,
                measuredLufs = track.loudnessLufs,
                embeddedReplayGainDb = track.replayGainDb,
                preferReplayGainTag = state.normalizationMode == NormalizationMode.REPLAY_GAIN,
                truePeak = track.truePeak,
                smartLimit = state.normalizationMode == NormalizationMode.SMART_LIMIT
            )
        }
        dsp.updateNormalizationGainDb(gainDb)
        _uiState.update { it.copy(appliedGainDb = gainDb) }
    }

    fun scanLocalLibrary() {
        viewModelScope.launch {
            _uiState.update { it.copy(statusMessage = "Đang quét nhạc...") }
            val count = musicRepo.scanLocalLibrary()
            _uiState.update { it.copy(statusMessage = "Tìm thấy $count file nội bộ") }
        }
    }

    fun analyzeAllTracksLoudness() {
        if (_uiState.value.isAnalyzingLoudness) return
        viewModelScope.launch {
            _uiState.update { it.copy(isAnalyzingLoudness = true, analyzeProgressText = "Đang chuẩn bị...") }
            val count = musicRepo.analyzeAllLoudness { done, total, title ->
                _uiState.update {
                    it.copy(analyzeProgressText = "$done/$total: $title")
                }
            }
            _uiState.update {
                it.copy(
                    isAnalyzingLoudness = false,
                    analyzeProgressText = "",
                    statusMessage = "Đã cân bằng LUFS cho $count bài"
                )
            }
            _uiState.value.currentTrack?.let { cur ->
                val updated = app.database.trackDao().getById(cur.id)
                _uiState.update { it.copy(currentTrack = updated) }
                applyNormalizationForCurrentTrack(updated)
            }
        }
    }

    fun toggleWifiServer() {
        if (wifiServer.isRunning) {
            wifiServer.stop()
            _uiState.update { it.copy(wifiServerRunning = false, wifiServerUrl = "") }
        } else {
            wifiServer.start()
            _uiState.update {
                it.copy(
                    wifiServerRunning = true,
                    wifiServerUrl = wifiServer.getServerUrl(),
                    statusMessage = "Mở ${wifiServer.getServerUrl()} trên ĐT/PC"
                )
            }
        }
    }

    fun buildOAuthUrl(platform: PlatformType): String? {
        return runCatching { platformRepo.beginOAuth(platform) }
            .onFailure { err -> _uiState.update { it.copy(statusMessage = err.message ?: "Lỗi OAuth") } }
            .getOrNull()
    }

    fun handleOAuthCallback(uri: Uri) {
        val platformKey = uri.pathSegments.firstOrNull()?.uppercase() ?: settings.pendingOAuthPlatform
        val platform = runCatching { PlatformType.valueOf(platformKey) }.getOrNull() ?: return
        val code = uri.getQueryParameter("code")
        val error = uri.getQueryParameter("error")
        if (!error.isNullOrBlank()) {
            _uiState.update { it.copy(statusMessage = "Hủy liên kết ${platform.label}: $error") }
            return
        }
        if (code.isNullOrBlank()) return

        viewModelScope.launch {
            _uiState.update { it.copy(statusMessage = "Đang đồng bộ ${platform.label}...") }
            runCatching { platformRepo.finishOAuthAndImport(platform, code) }
                .onSuccess { msg ->
                    _uiState.update { it.copy(statusMessage = msg) }
                    refreshAccounts()
                }
                .onFailure { e ->
                    _uiState.update { it.copy(statusMessage = "Lỗi ${platform.label}: ${e.message}") }
                }
        }
    }

    fun syncPlatform(platform: PlatformType) {
        viewModelScope.launch {
            _uiState.update { it.copy(statusMessage = "Đang đồng bộ ${platform.label}...") }
            runCatching { platformRepo.syncPlatform(platform) }
                .onSuccess { msg ->
                    _uiState.update { it.copy(statusMessage = msg) }
                    refreshAccounts()
                }
                .onFailure { e ->
                    _uiState.update { it.copy(statusMessage = "Lỗi đồng bộ: ${e.message}") }
                }
        }
    }

    fun disconnectPlatform(platform: PlatformType) {
        platformRepo.disconnect(platform)
        refreshAccounts()
        _uiState.update { it.copy(statusMessage = "Đã ngắt liên kết ${platform.label}") }
    }

    fun clearStatus() {
        _uiState.update { it.copy(statusMessage = "") }
    }

    override fun onCleared() {
        runCatching { app.unregisterReceiver(companionReceiver) }
        wifiServer.stop()
        controller?.release()
        controller = null
        super.onCleared()
    }
}
