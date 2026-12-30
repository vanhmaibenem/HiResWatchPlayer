package com.hireswatch.player.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import androidx.wear.compose.navigation.SwipeDismissableNavHost
import androidx.wear.compose.navigation.composable
import androidx.wear.compose.navigation.rememberSwipeDismissableNavController
import com.hireswatch.player.ui.screens.EqModesScreen
import com.hireswatch.player.ui.screens.LibraryScreen
import com.hireswatch.player.ui.screens.NormalizationScreen
import com.hireswatch.player.ui.screens.NowPlayingScreen
import com.hireswatch.player.ui.screens.PlatformLinkScreen
import com.hireswatch.player.ui.screens.TransferAndOutputScreen
import com.hireswatch.player.ui.theme.HiResWatchTheme

object WatchRoutes {
    const val NOW_PLAYING = "now_playing"
    const val LIBRARY = "library"
    const val EQ_MODES = "eq_modes"
    const val NORMALIZATION = "normalization"
    const val PLATFORMS = "platforms"
    const val TRANSFER = "transfer"
}

class MainActivity : ComponentActivity() {

    private val viewModel: PlayerViewModel by viewModels()

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        viewModel.scanLocalLibrary()
        viewModel.refreshOutputInfo()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestWatchPermissions()
        handleDeepLink(intent)

        setContent {
            HiResWatchTheme {
                val navController = rememberSwipeDismissableNavController()
                val uiState by viewModel.uiState.collectAsState()
                val tracks by viewModel.tracks.collectAsState()

                LaunchedEffect(uiState.statusMessage) {
                    if (uiState.statusMessage.isNotBlank()) {
                        Toast.makeText(this@MainActivity, uiState.statusMessage, Toast.LENGTH_SHORT).show()
                        viewModel.clearStatus()
                    }
                }

                SwipeDismissableNavHost(
                    navController = navController,
                    startDestination = WatchRoutes.NOW_PLAYING
                ) {
                    composable(WatchRoutes.NOW_PLAYING) {
                        NowPlayingScreen(
                            state = uiState,
                            onTogglePlay = viewModel::togglePlayPause,
                            onPrev = viewModel::skipPrevious,
                            onNext = viewModel::skipNext,
                            onOpenLibrary = { navController.navigate(WatchRoutes.LIBRARY) },
                            onOpenEq = { navController.navigate(WatchRoutes.EQ_MODES) },
                            onOpenNorm = { navController.navigate(WatchRoutes.NORMALIZATION) },
                            onOpenPlatforms = { navController.navigate(WatchRoutes.PLATFORMS) },
                            onOpenTransfer = { navController.navigate(WatchRoutes.TRANSFER) }
                        )
                    }
                    composable(WatchRoutes.LIBRARY) {
                        LibraryScreen(
                            tracks = tracks,
                            selectedFilter = uiState.selectedFilter,
                            onSelectFilter = viewModel::setFilter,
                            onPlayTrack = { track ->
                                viewModel.playTrack(track)
                                if (track.canPlayDirectly) navController.popBackStack()
                            },
                            onScanLocal = viewModel::scanLocalLibrary
                        )
                    }
                    composable(WatchRoutes.EQ_MODES) {
                        EqModesScreen(
                            state = uiState,
                            onSelectPreset = viewModel::selectPreset,
                            onAdjustCustomBand = viewModel::updateCustomBand,
                            onAdjustExtraBass = viewModel::setExtraBassDb,
                            onToggleLimiter = viewModel::toggleLimiter
                        )
                    }
                    composable(WatchRoutes.NORMALIZATION) {
                        NormalizationScreen(
                            state = uiState,
                            onSelectMode = viewModel::setNormalizationMode,
                            onSelectTarget = viewModel::setLoudnessTarget,
                            onAnalyzeAll = viewModel::analyzeAllTracksLoudness
                        )
                    }
                    composable(WatchRoutes.PLATFORMS) {
                        PlatformLinkScreen(
                            state = uiState,
                            onRequestPhoneAuthSync = { viewModel.syncWithPhoneCompanion(silent = false) },
                            onLinkPlatform = { platform ->
                                val authUrl = viewModel.buildOAuthUrl(platform)
                                if (authUrl != null) openAuthUrl(authUrl)
                            },
                            onSyncPlatform = viewModel::syncPlatform,
                            onDisconnectPlatform = viewModel::disconnectPlatform,
                            onOpenWifiTransfer = { navController.navigate(WatchRoutes.TRANSFER) }
                        )
                    }
                    composable(WatchRoutes.TRANSFER) {
                        TransferAndOutputScreen(
                            state = uiState,
                            onRequestPhoneSync = { viewModel.syncWithPhoneCompanion(silent = false) },
                            onToggleWifiServer = viewModel::toggleWifiServer,
                            onScanLocal = viewModel::scanLocalLibrary,
                            onRefreshOutput = viewModel::refreshOutputInfo
                        )
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.syncWithPhoneCompanion(silent = true)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleDeepLink(intent)
    }

    private fun handleDeepLink(intent: Intent?) {
        val data = intent?.data ?: return
        if (data.scheme == "hireswatch" && data.host == "callback") {
            viewModel.handleOAuthCallback(data)
        }
    }

    private fun openAuthUrl(url: String) {
        runCatching {
            CustomTabsIntent.Builder().build().launchUrl(this, Uri.parse(url))
        }.onFailure {
            runCatching {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
            }.onFailure {
                Toast.makeText(
                    this,
                    "Hãy đăng nhập trên app Phone Companion rồi bấm đồng bộ",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    private fun requestWatchPermissions() {
        val needed = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= 33) {
            if (!hasPerm(Manifest.permission.READ_MEDIA_AUDIO)) needed.add(Manifest.permission.READ_MEDIA_AUDIO)
            if (!hasPerm(Manifest.permission.POST_NOTIFICATIONS)) needed.add(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            if (!hasPerm(Manifest.permission.READ_EXTERNAL_STORAGE)) needed.add(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
        if (Build.VERSION.SDK_INT >= 31 && !hasPerm(Manifest.permission.BLUETOOTH_CONNECT)) {
            needed.add(Manifest.permission.BLUETOOTH_CONNECT)
        }

        if (needed.isNotEmpty()) {
            permissionLauncher.launch(needed.toTypedArray())
        } else {
            viewModel.scanLocalLibrary()
        }
    }

    private fun hasPerm(permission: String): Boolean {
        return ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED
    }
}
