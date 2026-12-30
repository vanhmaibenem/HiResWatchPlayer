package com.hireswatch.companion.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.hireswatch.companion.data.CompanionPrefs
import com.hireswatch.companion.data.ImportedTrack
import com.hireswatch.companion.data.PhoneAudioFile
import com.hireswatch.companion.data.PhoneMusicScanner
import com.hireswatch.companion.data.PhonePlatformApis
import com.hireswatch.companion.data.PkceHelper
import com.hireswatch.companion.data.PlatformAccount
import com.hireswatch.companion.data.PlatformType
import com.hireswatch.companion.data.SubsonicClient
import com.hireswatch.companion.data.SubsonicConfig
import com.hireswatch.companion.sync.PhoneWearSyncManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileInputStream

data class CompanionUiState(
    val accounts: Map<PlatformType, PlatformAccount> = emptyMap(),
    val importedTracks: List<ImportedTrack> = emptyList(),
    val phoneAudioFiles: List<PhoneAudioFile> = emptyList(),
    val connectedWatchNames: List<String> = emptyList(),
    val watchWifiIp: String = "",
    val subsonicConfig: SubsonicConfig = SubsonicConfig(),
    val isBusy: Boolean = false,
    val statusMessage: String = ""
)

class CompanionViewModel(application: Application) : AndroidViewModel(application) {

    private val ctx = application
    private val prefs = CompanionPrefs(ctx)
    private val apis = PhonePlatformApis()
    private val subsonic = SubsonicClient()

    private val _uiState = MutableStateFlow(
        CompanionUiState(
            accounts = loadAccounts(),
            importedTracks = prefs.getImportedTracks(),
            watchWifiIp = prefs.watchWifiIp,
            subsonicConfig = prefs.subsonicConfig
        )
    )
    val uiState: StateFlow<CompanionUiState> = _uiState.asStateFlow()

    init {
        refreshConnectedWatch()
        scanPhoneAudio()
    }

    private fun loadAccounts(): Map<PlatformType, PlatformAccount> =
        PlatformType.entries.associateWith { prefs.getAccount(it) }

    fun refreshState() {
        _uiState.update {
            it.copy(
                accounts = loadAccounts(),
                importedTracks = prefs.getImportedTracks(),
                watchWifiIp = prefs.watchWifiIp,
                subsonicConfig = prefs.subsonicConfig
            )
        }
    }

    fun refreshConnectedWatch() {
        viewModelScope.launch {
            val nodes = PhoneWearSyncManager.findConnectedWatches(ctx)
            _uiState.update { it.copy(connectedWatchNames = nodes.map { n -> n.second }) }
        }
    }

    fun saveClientId(platform: PlatformType, clientId: String) {
        val acc = prefs.getAccount(platform)
        prefs.saveAccount(acc.copy(clientId = clientId.trim()))
        refreshState()
        _uiState.update { it.copy(statusMessage = "Đã lưu Client ID cho ${platform.label}") }
    }

    fun beginOAuth(platform: PlatformType): String? {
        val acc = prefs.getAccount(platform)
        if (!acc.isConfigured) {
            _uiState.update { it.copy(statusMessage = "Hãy nhập Client ID của ${platform.label} trước") }
            return null
        }
        val verifier = PkceHelper.generateVerifier()
        val challenge = PkceHelper.generateChallenge(verifier)
        prefs.pendingVerifier = verifier
        prefs.pendingPlatform = platform.name
        return apis.buildAuthorizeUrl(platform, acc.clientId, challenge)
    }

    fun handleOAuthCallback(uri: Uri) {
        val pName = uri.pathSegments.firstOrNull()?.uppercase() ?: prefs.pendingPlatform
        val platform = runCatching { PlatformType.valueOf(pName) }.getOrNull() ?: return
        val code = uri.getQueryParameter("code")
        val err = uri.getQueryParameter("error")
        if (!err.isNullOrBlank()) {
            _uiState.update { it.copy(statusMessage = "Hủy đăng nhập ${platform.label}: $err") }
            return
        }
        if (code.isNullOrBlank()) return

        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, statusMessage = "Đang xác thực ${platform.label}...") }
            runCatching {
                val acc = prefs.getAccount(platform)
                val verifier = prefs.pendingVerifier
                val bundle = apis.exchangeCode(platform, acc.clientId, code, verifier)
                prefs.pendingVerifier = ""
                val imported = apis.importTracks(platform, bundle.accessToken)
                prefs.saveAccount(
                    acc.copy(
                        accessToken = bundle.accessToken,
                        refreshToken = bundle.refreshToken,
                        expiresAtMs = bundle.expiresAtMs,
                        displayName = imported.displayName,
                        importedCount = imported.tracks.size
                    )
                )
                prefs.saveImportedTracks(imported.tracks)
                val pushMsg = PhoneWearSyncManager.pushAuthBundleToWatch(ctx, prefs)
                "Đã liên kết ${platform.label} (${imported.tracks.size} bài). $pushMsg"
            }.onSuccess { msg ->
                refreshState()
                _uiState.update { it.copy(isBusy = false, statusMessage = msg) }
            }.onFailure { e ->
                _uiState.update { it.copy(isBusy = false, statusMessage = "Lỗi ${platform.label}: ${e.message}") }
            }
        }
    }

    fun syncPlatformAndPush(platform: PlatformType) {
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, statusMessage = "Đang đồng bộ ${platform.label}...") }
            runCatching {
                var acc = prefs.getAccount(platform)
                if (!acc.isLinked) error("Chưa liên kết ${platform.label}")
                if (acc.isExpired && acc.refreshToken.isNotBlank()) {
                    val b = apis.refreshToken(platform, acc.clientId, acc.refreshToken)
                    acc = acc.copy(accessToken = b.accessToken, refreshToken = b.refreshToken, expiresAtMs = b.expiresAtMs)
                }
                val out = apis.importTracks(platform, acc.accessToken)
                prefs.saveAccount(acc.copy(displayName = out.displayName, importedCount = out.tracks.size))
                prefs.saveImportedTracks(out.tracks)
                val pushMsg = PhoneWearSyncManager.pushAuthBundleToWatch(ctx, prefs)
                "${platform.label}: ${out.tracks.size} bài. $pushMsg"
            }.onSuccess { msg ->
                refreshState()
                _uiState.update { it.copy(isBusy = false, statusMessage = msg) }
            }.onFailure { e ->
                _uiState.update { it.copy(isBusy = false, statusMessage = "Lỗi: ${e.message}") }
            }
        }
    }

    fun pushAllAuthToWatchNow() {
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, statusMessage = "Đang đẩy tài khoản tới đồng hồ...") }
            val msg = PhoneWearSyncManager.pushAuthBundleToWatch(ctx, prefs)
            _uiState.update { it.copy(isBusy = false, statusMessage = msg) }
        }
    }

    fun disconnectPlatform(platform: PlatformType) {
        prefs.disconnect(platform)
        refreshState()
        pushAllAuthToWatchNow()
    }

    fun saveWatchWifiIp(ip: String) {
        prefs.watchWifiIp = ip
        refreshState()
    }

    fun saveSubsonicConfig(url: String, user: String, pass: String) {
        prefs.subsonicConfig = SubsonicConfig(url, user, pass)
        refreshState()
        _uiState.update { it.copy(statusMessage = "Đã lưu máy chủ Navidrome / Subsonic") }
    }

    fun scanPhoneAudio() {
        viewModelScope.launch {
            val files = PhoneMusicScanner.scanPhoneAudio(ctx)
            _uiState.update { it.copy(phoneAudioFiles = files) }
        }
    }

    fun sendPhoneFileToWatch(file: PhoneAudioFile) {
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, statusMessage = "Đang gửi ${file.displayName} sang đồng hồ...") }
            runCatching {
                val uri = Uri.parse(file.uri)
                PhoneWearSyncManager.sendAudioToWatch(
                    context = ctx,
                    prefs = prefs,
                    fileName = file.displayName,
                    contentLength = file.sizeBytes,
                    openStream = {
                        ctx.contentResolver.openInputStream(uri) ?: error("Không đọc được file")
                    }
                )
            }.onSuccess { msg ->
                _uiState.update { it.copy(isBusy = false, statusMessage = msg) }
            }.onFailure { e ->
                _uiState.update { it.copy(isBusy = false, statusMessage = "Lỗi gửi: ${e.message}") }
            }
        }
    }

    fun downloadSoundCloudMasterToWatch(track: ImportedTrack) {
        viewModelScope.launch {
            val scAcc = prefs.getAccount(PlatformType.SOUNDCLOUD)
            if (!scAcc.isLinked) {
                _uiState.update { it.copy(statusMessage = "Chưa liên kết SoundCloud") }
                return@launch
            }
            _uiState.update { it.copy(isBusy = true, statusMessage = "Đang tải master từ SoundCloud...") }
            runCatching {
                val cacheDir = File(ctx.cacheDir, "sc_downloads").apply { mkdirs() }
                val file = apis.downloadOfficialSoundCloudMaster(track, scAcc.accessToken, cacheDir)
                val msg = PhoneWearSyncManager.sendAudioToWatch(
                    context = ctx,
                    prefs = prefs,
                    fileName = file.name,
                    contentLength = file.length(),
                    openStream = { FileInputStream(file) }
                )
                file.delete()
                msg
            }.onSuccess { msg ->
                _uiState.update { it.copy(isBusy = false, statusMessage = msg) }
            }.onFailure { e ->
                _uiState.update { it.copy(isBusy = false, statusMessage = e.message ?: "Lỗi tải SoundCloud") }
            }
        }
    }

    fun syncMatchedLosslessPlaylistToWatch() {
        viewModelScope.launch {
            val imported = _uiState.value.importedTracks
            val phoneFiles = _uiState.value.phoneAudioFiles
            val subCfg = _uiState.value.subsonicConfig
            if (imported.isEmpty()) {
                _uiState.update { it.copy(statusMessage = "Hãy liên kết & đồng bộ playlist trước") }
                return@launch
            }

            _uiState.update { it.copy(isBusy = true, statusMessage = "Đang đối chiếu bài hát với nguồn Lossless...") }
            var sentCount = 0
            val matchedPhone = PhoneMusicScanner.matchPlaylistToPhoneFiles(imported, phoneFiles)

            for (pf in matchedPhone.take(25)) {
                runCatching {
                    PhoneWearSyncManager.sendAudioToWatch(
                        context = ctx,
                        prefs = prefs,
                        fileName = pf.displayName,
                        contentLength = pf.sizeBytes,
                        openStream = { ctx.contentResolver.openInputStream(Uri.parse(pf.uri))!! }
                    )
                    sentCount++
                }
            }

            // Also check personal Navidrome/Subsonic server for remaining unmatched tracks
            if (subCfg.isConfigured) {
                val cacheDir = File(ctx.cacheDir, "subsonic_dl").apply { mkdirs() }
                val matchedTitles = matchedPhone.map { it.title.lowercase() }.toSet()
                for (imp in imported.filter { it.title.lowercase() !in matchedTitles }.take(15)) {
                    runCatching {
                        val hits = subsonic.searchSong(subCfg, "${imp.artist} ${imp.title}")
                        val best = hits.firstOrNull { it.suffix.equals("flac", true) || it.suffix.equals("wav", true) }
                            ?: hits.firstOrNull()
                        if (best != null) {
                            val file = subsonic.downloadOriginalMaster(subCfg, best, cacheDir)
                            PhoneWearSyncManager.sendAudioToWatch(
                                context = ctx,
                                prefs = prefs,
                                fileName = file.name,
                                contentLength = file.length(),
                                openStream = { FileInputStream(file) }
                            )
                            file.delete()
                            sentCount++
                        }
                    }
                }
            }

            _uiState.update {
                it.copy(
                    isBusy = false,
                    statusMessage = if (sentCount > 0) "Đã gửi $sentCount file chất lượng cao sang đồng hồ!"
                    else "Chưa tìm thấy file trùng trong ĐT/Navidrome. Bạn có thể chọn gửi thủ công bên dưới."
                )
            }
        }
    }

    fun downloadDirectUrlToWatch(url: String) {
        if (url.isBlank()) return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, statusMessage = "Đang tải file Hi-Res từ URL...") }
            runCatching {
                val cacheDir = File(ctx.cacheDir, "direct_dl").apply { mkdirs() }
                val file = subsonic.downloadDirectAudioUrl(url.trim(), cacheDir)
                val msg = PhoneWearSyncManager.sendAudioToWatch(
                    context = ctx,
                    prefs = prefs,
                    fileName = file.name,
                    contentLength = file.length(),
                    openStream = { FileInputStream(file) }
                )
                file.delete()
                msg
            }.onSuccess { msg ->
                _uiState.update { it.copy(isBusy = false, statusMessage = msg) }
            }.onFailure { e ->
                _uiState.update { it.copy(isBusy = false, statusMessage = "Lỗi tải URL: ${e.message}") }
            }
        }
    }

    fun clearStatus() {
        _uiState.update { it.copy(statusMessage = "") }
    }
}
