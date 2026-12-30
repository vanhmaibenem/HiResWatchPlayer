package com.hireswatch.companion.sync

import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.WearableListenerService
import com.hireswatch.companion.data.CompanionPrefs
import com.hireswatch.companion.data.PhonePlatformApis
import com.hireswatch.companion.data.PlatformType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Background listener on the Phone Companion app:
 * Automatically wakes up when the user opens HiRes Watch on their Samsung Watch,
 * refreshes any expiring OAuth tokens, and pushes connected accounts & playlists to the Watch.
 */
class CompanionWearListenerService : WearableListenerService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onMessageReceived(messageEvent: MessageEvent) {
        if (messageEvent.path == PhoneWearSyncManager.PATH_REQUEST_AUTH_SYNC) {
            scope.launch {
                val prefs = CompanionPrefs(applicationContext)
                val apis = PhonePlatformApis()
                PlatformType.entries.forEach { p ->
                    val acc = prefs.getAccount(p)
                    if (acc.isLinked && acc.isExpired && acc.refreshToken.isNotBlank() && acc.isConfigured) {
                        runCatching {
                            val bundle = apis.refreshToken(p, acc.clientId, acc.refreshToken)
                            prefs.saveAccount(
                                acc.copy(
                                    accessToken = bundle.accessToken,
                                    refreshToken = bundle.refreshToken,
                                    expiresAtMs = bundle.expiresAtMs
                                )
                            )
                        }
                    }
                }
                PhoneWearSyncManager.pushAuthBundleToWatch(applicationContext, prefs)
            }
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
