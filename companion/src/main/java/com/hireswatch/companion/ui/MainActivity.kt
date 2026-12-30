package com.hireswatch.companion.ui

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
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Watch
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.hireswatch.companion.data.PlatformType

class MainActivity : ComponentActivity() {

    private val viewModel: CompanionViewModel by viewModels()

    private val permLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        viewModel.scanPhoneAudio()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestPermissionsIfNeeded()
        handleDeepLink(intent)

        setContent {
            PhoneCompanionTheme {
                val state by viewModel.uiState.collectAsState()
                var activeTab by remember { mutableIntStateOf(0) }

                LaunchedEffect(state.statusMessage) {
                    if (state.statusMessage.isNotBlank()) {
                        Toast.makeText(this@MainActivity, state.statusMessage, Toast.LENGTH_LONG).show()
                        viewModel.clearStatus()
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(PhonePalette.Background)
                ) {
                    // Subtle ambient glass glow behind pitch-black #000000 canvas
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(Color(0x2222D3EE), Color.Transparent),
                                radius = size.width * 0.85f
                            )
                        )
                    }

                    Scaffold(
                        containerColor = Color.Transparent,
                        bottomBar = {
                            PhoneGlassCard(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                shape = RoundedCornerShape(28.dp),
                                padding = PaddingValues(vertical = 8.dp, horizontal = 8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceEvenly
                                ) {
                                    PhoneGlassPill(
                                        text = "Tài khoản",
                                        active = activeTab == 0,
                                        onClick = { activeTab = 0 }
                                    )
                                    PhoneGlassPill(
                                        text = "Nhạc Offline",
                                        accentColor = PhonePalette.Amber,
                                        active = activeTab == 1,
                                        onClick = { activeTab = 1 }
                                    )
                                    PhoneGlassPill(
                                        text = "Đồng hồ",
                                        accentColor = PhonePalette.Green,
                                        active = activeTab == 2,
                                        onClick = { activeTab = 2 }
                                    )
                                }
                            }
                        }
                    ) { innerPadding ->
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(innerPadding)
                                .padding(horizontal = 14.dp)
                        ) {
                            Spacer(modifier = Modifier.height(10.dp))
                            HeaderBanner(state)
                            if (state.isBusy) {
                                Spacer(modifier = Modifier.height(6.dp))
                                LinearProgressIndicator(
                                    modifier = Modifier.fillMaxWidth(),
                                    color = PhonePalette.Cyan,
                                    trackColor = Color(0x22FFFFFF)
                                )
                            }
                            Spacer(modifier = Modifier.height(10.dp))

                            when (activeTab) {
                                0 -> AccountsTab(
                                    state = state,
                                    onSaveClientId = viewModel::saveClientId,
                                    onLogin = { p ->
                                        viewModel.beginOAuth(p)?.let { url ->
                                            CustomTabsIntent.Builder().build().launchUrl(this@MainActivity, Uri.parse(url))
                                        }
                                    },
                                    onSync = viewModel::syncPlatformAndPush,
                                    onDisconnect = viewModel::disconnectPlatform,
                                    onPushAllNow = viewModel::pushAllAuthToWatchNow
                                )
                                1 -> OfflineLibraryTab(
                                    state = state,
                                    onScanPhone = viewModel::scanPhoneAudio,
                                    onAutoMatchSync = viewModel::syncMatchedLosslessPlaylistToWatch,
                                    onSendFile = viewModel::sendPhoneFileToWatch,
                                    onDownloadSoundCloud = viewModel::downloadSoundCloudMasterToWatch,
                                    onDownloadDirectUrl = viewModel::downloadDirectUrlToWatch,
                                    onSaveSubsonic = viewModel::saveSubsonicConfig
                                )
                                2 -> WatchStatusTab(
                                    state = state,
                                    onRefreshWatch = viewModel::refreshConnectedWatch,
                                    onSaveWifiIp = viewModel::saveWatchWifiIp,
                                    onPushAuthNow = viewModel::pushAllAuthToWatchNow
                                )
                            }
                        }
                    }
                }
            }
        }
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

    private fun requestPermissionsIfNeeded() {
        val perms = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= 33) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_MEDIA_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                perms.add(Manifest.permission.READ_MEDIA_AUDIO)
            }
        } else {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
                perms.add(Manifest.permission.READ_EXTERNAL_STORAGE)
            }
        }
        if (perms.isNotEmpty()) permLauncher.launch(perms.toTypedArray())
    }
}

@Composable
private fun HeaderBanner(state: CompanionUiState) {
    val watchStatus = if (state.connectedWatchNames.isNotEmpty()) {
        "Đã nối: ${state.connectedWatchNames.joinToString()}"
    } else {
        "Chờ kết nối Galaxy Watch"
    }
    PhoneGlassCard(
        modifier = Modifier.fillMaxWidth(),
        highlighted = state.connectedWatchNames.isNotEmpty(),
        accentColor = if (state.connectedWatchNames.isNotEmpty()) PhonePalette.Green else PhonePalette.Cyan
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "HiRes Watch Companion",
                    color = PhonePalette.TextPrimary,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "$watchStatus • ${state.importedTracks.size} bài đã nhập",
                    color = PhonePalette.TextSecondary,
                    fontSize = 12.sp
                )
            }
            Icon(
                imageVector = Icons.Rounded.Watch,
                contentDescription = null,
                tint = if (state.connectedWatchNames.isNotEmpty()) PhonePalette.Green else PhonePalette.Cyan,
                modifier = Modifier.size(28.dp)
            )
        }
    }
}

@Composable
private fun AccountsTab(
    state: CompanionUiState,
    onSaveClientId: (PlatformType, String) -> Unit,
    onLogin: (PlatformType) -> Unit,
    onSync: (PlatformType) -> Unit,
    onDisconnect: (PlatformType) -> Unit,
    onPushAllNow: () -> Unit
) {
    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            PhoneGlassCard(modifier = Modifier.fillMaxWidth(), accentColor = PhonePalette.Cyan) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Tự động xác thực cho Đồng hồ",
                        color = PhonePalette.Cyan,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp
                    )
                    Text(
                        text = "Đăng nhập Spotify / YouTube / SoundCloud ngay trên điện thoại. Khi mở app trên Samsung Watch, đồng hồ sẽ tự nhận toàn bộ tài khoản & playlist qua Bluetooth.",
                        color = PhonePalette.TextSecondary,
                        fontSize = 12.sp
                    )
                    Button(
                        onClick = onPushAllNow,
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = PhonePalette.Cyan, contentColor = Color.Black)
                    ) {
                        Icon(Icons.Rounded.Sync, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Đẩy ngay sang Đồng hồ", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        items(PlatformType.entries) { platform ->
            val acc = state.accounts[platform]
            var clientIdInput by remember(acc?.clientId) { mutableStateOf(acc?.clientId.orEmpty()) }
            val brandColor = Color(platform.colorHex)

            PhoneGlassCard(
                modifier = Modifier.fillMaxWidth(),
                accentColor = brandColor,
                highlighted = acc?.isLinked == true
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.AccountCircle, contentDescription = null, tint = brandColor)
                        Spacer(Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(platform.label, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                            Text(
                                text = if (acc?.isLinked == true) {
                                    "Đã kết nối (${acc.displayName}) • ${acc.importedCount} bài"
                                } else {
                                    "Redirect URI: ${platform.redirectUri}"
                                },
                                color = PhonePalette.TextSecondary,
                                fontSize = 11.sp
                            )
                        }
                    }

                    OutlinedTextField(
                        value = clientIdInput,
                        onValueChange = { clientIdInput = it },
                        label = { Text("${platform.label} Client ID") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = brandColor,
                            unfocusedBorderColor = Color(0x44FFFFFF),
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White
                        )
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { onSaveClientId(platform, clientIdInput) },
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0x28FFFFFF), contentColor = Color.White)
                        ) {
                            Text("Lưu ID")
                        }
                        if (acc?.isLinked == true) {
                            Button(
                                onClick = { onSync(platform) },
                                modifier = Modifier.weight(1f),
                                colors = ButtonDefaults.buttonColors(containerColor = brandColor, contentColor = Color.Black)
                            ) {
                                Icon(Icons.Rounded.Sync, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Đồng bộ", fontWeight = FontWeight.Bold)
                            }
                            Button(
                                onClick = { onDisconnect(platform) },
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0x44EF4444), contentColor = Color.White)
                            ) {
                                Text("Ngắt")
                            }
                        } else {
                            Button(
                                onClick = {
                                    onSaveClientId(platform, clientIdInput)
                                    onLogin(platform)
                                },
                                modifier = Modifier.weight(1f),
                                colors = ButtonDefaults.buttonColors(containerColor = brandColor, contentColor = Color.Black)
                            ) {
                                Icon(Icons.Rounded.Link, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Đăng nhập OAuth", fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(16.dp)) }
    }
}

@Composable
private fun OfflineLibraryTab(
    state: CompanionUiState,
    onScanPhone: () -> Unit,
    onAutoMatchSync: () -> Unit,
    onSendFile: (com.hireswatch.companion.data.PhoneAudioFile) -> Unit,
    onDownloadSoundCloud: (com.hireswatch.companion.data.ImportedTrack) -> Unit,
    onDownloadDirectUrl: (String) -> Unit,
    onSaveSubsonic: (String, String, String) -> Unit
) {
    var directUrl by remember { mutableStateOf("") }
    var subUrl by remember(state.subsonicConfig) { mutableStateOf(state.subsonicConfig.serverUrl) }
    var subUser by remember(state.subsonicConfig) { mutableStateOf(state.subsonicConfig.username) }
    var subPass by remember(state.subsonicConfig) { mutableStateOf(state.subsonicConfig.password) }
    val scDownloadables = state.importedTracks.filter { it.soundCloudDownloadable }

    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            PhoneGlassCard(modifier = Modifier.fillMaxWidth(), accentColor = PhonePalette.Amber, highlighted = true) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Tự khớp & Gửi nhạc Lossless Offline",
                        color = PhonePalette.Amber,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp
                    )
                    Text(
                        text = "Tự động đối chiếu playlist đã nhập từ Spotify/YouTube/SoundCloud với kho FLAC/WAV trên điện thoại hoặc máy chủ Navidrome/Subsonic của bạn rồi gửi thẳng sang đồng hồ. (Lưu ý: Spotify/YouTube mã hóa DRM nên không hỗ trợ rip trực tiếp ngoài app chính thức.)",
                        color = PhonePalette.TextSecondary,
                        fontSize = 11.5.sp
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = onAutoMatchSync,
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(containerColor = PhonePalette.Amber, contentColor = Color.Black)
                        ) {
                            Icon(Icons.Rounded.Send, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Khớp & Gửi đồng hồ", fontWeight = FontWeight.Bold)
                        }
                        Button(
                            onClick = onScanPhone,
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0x28FFFFFF), contentColor = Color.White)
                        ) {
                            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }
        }

        // Direct Hi-Res URL -> Watch
        item {
            PhoneGlassCard(modifier = Modifier.fillMaxWidth(), accentColor = PhonePalette.Cyan) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Tải từ link FLAC / WAV / MP3 trực tiếp", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    OutlinedTextField(
                        value = directUrl,
                        onValueChange = { directUrl = it },
                        label = { Text("https://.../song.flac") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = PhonePalette.Cyan,
                            unfocusedBorderColor = Color(0x44FFFFFF),
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White
                        )
                    )
                    Button(
                        onClick = { onDownloadDirectUrl(directUrl) },
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = PhonePalette.Cyan, contentColor = Color.Black)
                    ) {
                        Icon(Icons.Rounded.CloudDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Tải & Gửi sang Đồng hồ", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        // Personal Navidrome / Subsonic Hi-Res Server
        item {
            PhoneGlassCard(modifier = Modifier.fillMaxWidth(), accentColor = PhonePalette.Green) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Kho nhạc cá nhân Navidrome / Subsonic", color = PhonePalette.Green, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    OutlinedTextField(
                        value = subUrl, onValueChange = { subUrl = it },
                        label = { Text("URL (vd https://music.nhacua.ban)") }, singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        colors = OutlinedTextFieldDefaults.colors(focusedTextColor = Color.White, unfocusedTextColor = Color.White)
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedTextField(
                            value = subUser, onValueChange = { subUser = it },
                            label = { Text("User") }, singleLine = true, modifier = Modifier.weight(1f),
                            colors = OutlinedTextFieldDefaults.colors(focusedTextColor = Color.White, unfocusedTextColor = Color.White)
                        )
                        OutlinedTextField(
                            value = subPass, onValueChange = { subPass = it },
                            label = { Text("Pass") }, singleLine = true, modifier = Modifier.weight(1f),
                            colors = OutlinedTextFieldDefaults.colors(focusedTextColor = Color.White, unfocusedTextColor = Color.White)
                        )
                    }
                    Button(
                        onClick = { onSaveSubsonic(subUrl, subUser, subPass) },
                        colors = ButtonDefaults.buttonColors(containerColor = PhonePalette.Green, contentColor = Color.Black)
                    ) {
                        Text("Lưu máy chủ Hi-Res", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        // Official SoundCloud Downloadable Master Tracks
        if (scDownloadables.isNotEmpty()) {
            item {
                Text("SoundCloud cho phép tải gốc (${scDownloadables.size})", color = PhonePalette.SoundCloud, fontWeight = FontWeight.Bold, fontSize = 13.sp)
            }
            items(scDownloadables.take(20), key = { it.id }) { scTrack ->
                PhoneGlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    accentColor = PhonePalette.SoundCloud,
                    onClick = { onDownloadSoundCloud(scTrack) }
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Rounded.CloudDownload, contentDescription = null, tint = PhonePalette.SoundCloud)
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(scTrack.title, color = Color.White, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${scTrack.artist} • Bấm để tải gốc sang đồng hồ", color = PhonePalette.TextSecondary, fontSize = 11.sp)
                        }
                    }
                }
            }
        }

        item {
            Text("Nhạc trên điện thoại (${state.phoneAudioFiles.size})", color = PhonePalette.Cyan, fontWeight = FontWeight.Bold, fontSize = 13.sp)
        }
        items(state.phoneAudioFiles.take(40), key = { it.id }) { file ->
            val mb = "%.1f MB".format(file.sizeBytes / 1_048_576.0)
            PhoneGlassCard(
                modifier = Modifier.fillMaxWidth(),
                accentColor = if (file.isLossless) PhonePalette.Cyan else PhonePalette.Amber,
                highlighted = file.isLossless,
                onClick = { onSendFile(file) }
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Icon(
                        imageVector = if (file.isLossless) Icons.Rounded.HighQuality else Icons.Rounded.Send,
                        contentDescription = null,
                        tint = if (file.isLossless) PhonePalette.Cyan else PhonePalette.Amber
                    )
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(file.title, color = Color.White, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${file.artist} • ${file.format} ($mb) • Chạm để gửi", color = PhonePalette.TextSecondary, fontSize = 11.sp)
                    }
                }
            }
        }
        item { Spacer(Modifier.height(16.dp)) }
    }
}

@Composable
private fun WatchStatusTab(
    state: CompanionUiState,
    onRefreshWatch: () -> Unit,
    onSaveWifiIp: (String) -> Unit,
    onPushAuthNow: () -> Unit
) {
    var ip by remember(state.watchWifiIp) { mutableStateOf(state.watchWifiIp) }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            PhoneGlassCard(modifier = Modifier.fillMaxWidth(), accentColor = PhonePalette.Green) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Kết nối Bluetooth Galaxy Watch", color = PhonePalette.Green, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    Text(
                        text = if (state.connectedWatchNames.isNotEmpty()) {
                            "Đã ghép đôi: ${state.connectedWatchNames.joinToString()}\nTài khoản trên ĐT sẽ tự động đồng bộ khi bạn mở app trên đồng hồ."
                        } else {
                            "Chưa phát hiện node Bluetooth Wearable. Hãy đảm bảo cài cùng bản APK này trên cả Điện thoại và Đồng hồ (hoặc dùng IP Wi-Fi bên dưới)."
                        },
                        color = PhonePalette.TextSecondary,
                        fontSize = 12.sp
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = onRefreshWatch,
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0x28FFFFFF), contentColor = Color.White)
                        ) { Text("Tìm lại ĐH") }
                        Button(
                            onClick = onPushAuthNow,
                            colors = ButtonDefaults.buttonColors(containerColor = PhonePalette.Green, contentColor = Color.Black)
                        ) { Text("Đồng bộ ngay", fontWeight = FontWeight.Bold) }
                    }
                }
            }
        }

        item {
            PhoneGlassCard(modifier = Modifier.fillMaxWidth(), accentColor = PhonePalette.Cyan) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Chuyển nhanh qua Wi-Fi (tốc độ cao)", color = PhonePalette.Cyan, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    Text(
                        text = "Khi gửi file FLAC nặng hoặc dùng dự phòng, bật Wi-Fi Transfer trên đồng hồ và nhập IP (vd: 192.168.1.45) vào đây:",
                        color = PhonePalette.TextSecondary,
                        fontSize = 12.sp
                    )
                    OutlinedTextField(
                        value = ip, onValueChange = { ip = it },
                        label = { Text("IP Đồng hồ (vd 192.168.1.45)") },
                        singleLine = true, modifier = Modifier.fillMaxWidth(),
                        colors = OutlinedTextFieldDefaults.colors(focusedTextColor = Color.White, unfocusedTextColor = Color.White)
                    )
                    Button(
                        onClick = { onSaveWifiIp(ip) },
                        colors = ButtonDefaults.buttonColors(containerColor = PhonePalette.Cyan, contentColor = Color.Black)
                    ) { Text("Lưu IP Đồng hồ", fontWeight = FontWeight.Bold) }
                }
            }
        }

        item {
            PhoneGlassCard(modifier = Modifier.fillMaxWidth(), accentColor = PhonePalette.Amber) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Hiển thị điều khiển ở màn hình chờ", color = PhonePalette.Amber, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    Text(
                        text = "• Ongoing Activity: Khi phát nhạc, biểu tượng nốt nhạc xuất hiện ngay dưới mặt đồng hồ Samsung — chạm vào để lùi/sang bài.\n" +
                            "• Thẻ tiện ích (Tile): Vuốt từ mặt đồng hồ → Thêm Thẻ → chọn \"HiRes Player\" để có nút ⏮ / ⏯ / ⏭ ngay màn hình chờ.\n" +
                            "• Tổ hợp mặt đồng hồ (Complication): Chạm giữ mặt đồng hồ → Tùy chỉnh → chọn \"HiRes Đang phát\".",
                        color = PhonePalette.TextSecondary,
                        fontSize = 12.sp
                    )
                }
            }
        }
        item { Spacer(Modifier.height(16.dp)) }
    }
}
