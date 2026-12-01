package cx.deco.android.core.auth

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

/** RFC 7636 PKCE, S256. iOS: `App/Core/Auth/PKCE.swift`. */
data class Pkce(val verifier: String) {
    val challenge: String = challengeFor(verifier)

    companion object {
        private val urlSafe = Base64.getUrlEncoder().withoutPadding()

        fun generate(random: SecureRandom = SecureRandom()): Pkce {
            val bytes = ByteArray(32).also(random::nextBytes)
            return Pkce(urlSafe.encodeToString(bytes))
        }

        fun challengeFor(verifier: String): String =
            urlSafe.encodeToString(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII)))
    }
}
