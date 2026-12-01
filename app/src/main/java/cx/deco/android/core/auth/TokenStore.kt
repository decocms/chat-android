package cx.deco.android.core.auth

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import cx.deco.android.core.chat.ChatSession
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.Json
import java.security.KeyStore
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Where the session lives. iOS: `App/Core/Auth/TokenStore.swift` (Keychain).
 * The registered OAuth client id is kept too, per server origin, so a sign-in
 * does not register a new client every time.
 */
interface TokenStore {
    suspend fun load(): ChatSession?
    suspend fun save(session: ChatSession)
    suspend fun clear()
    suspend fun clientId(origin: String): String?
    suspend fun saveClientId(origin: String, clientId: String?)
}

/** Seals bytes; the Android implementation keeps its key in the Keystore. */
interface Sealer {
    fun seal(plain: ByteArray): ByteArray
    fun open(sealed: ByteArray): ByteArray
}

/**
 * AES-256-GCM with a non-exportable key in the Android Keystore (no
 * deprecated security-crypto). Output is `iv (12 bytes) ‖ ciphertext+tag`.
 */
class KeystoreSealer(private val alias: String = "cx.deco.android.tokens") : Sealer {
    private fun key(): SecretKey {
        val store = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (store.getEntry(alias, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE).apply {
            init(
                KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build(),
            )
        }.generateKey()
    }

    override fun seal(plain: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION).apply { init(Cipher.ENCRYPT_MODE, key()) }
        return cipher.iv + cipher.doFinal(plain)
    }

    override fun open(sealed: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION).apply {
            init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, sealed, 0, IV_BYTES))
        }
        return cipher.doFinal(sealed, IV_BYTES, sealed.size - IV_BYTES)
    }

    private companion object {
        const val KEYSTORE = "AndroidKeyStore"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_BYTES = 12
    }
}

/**
 * The session as one sealed JSON blob in Preferences DataStore. The file is
 * excluded from backups (`allowBackup=false`, data_extraction_rules), and the
 * key never leaves the Keystore, so a copied file is useless anyway.
 */
class DataStoreTokenStore(
    private val dataStore: DataStore<Preferences>,
    private val sealer: Sealer,
) : TokenStore {
    private val json = Json { ignoreUnknownKeys = true }
    private val b64 = Base64.getEncoder()
    private val unb64 = Base64.getDecoder()

    override suspend fun load(): ChatSession? {
        val sealed = dataStore.data.first()[SESSION] ?: return null
        return try {
            json.decodeFromString<ChatSession>(String(sealer.open(unb64.decode(sealed)), Charsets.UTF_8))
        } catch (_: Exception) {
            // The key is gone (app data restored elsewhere, Keystore reset): sign in again.
            clear()
            null
        }
    }

    override suspend fun save(session: ChatSession) {
        val sealed = b64.encodeToString(sealer.seal(json.encodeToString(ChatSession.serializer(), session).toByteArray(Charsets.UTF_8)))
        dataStore.edit { it[SESSION] = sealed }
    }

    override suspend fun clear() {
        dataStore.edit { it.remove(SESSION) }
    }

    override suspend fun clientId(origin: String): String? = dataStore.data.first()[clientKey(origin)]

    override suspend fun saveClientId(origin: String, clientId: String?) {
        dataStore.edit { if (clientId == null) it.remove(clientKey(origin)) else it[clientKey(origin)] = clientId }
    }

    private companion object {
        val SESSION = stringPreferencesKey("session")
        fun clientKey(origin: String) = stringPreferencesKey("client_id:$origin")
    }
}
