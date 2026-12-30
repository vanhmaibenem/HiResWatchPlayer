package com.hireswatch.player.integrations

import android.util.Base64
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * OAuth 2.0 Proof Key for Code Exchange (PKCE - RFC 7636) helper.
 * Enables secure account linking on Wear OS without bundling any client_secret in the APK.
 */
object PkceHelper {
    private val secureRandom = SecureRandom()

    fun generateCodeVerifier(): String {
        val bytes = ByteArray(48)
        secureRandom.nextBytes(bytes)
        return Base64.encodeToString(
            bytes,
            Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING
        )
    }

    fun generateCodeChallenge(verifier: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(verifier.toByteArray(Charsets.US_ASCII))
        return Base64.encodeToString(
            digest,
            Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING
        )
    }
}
