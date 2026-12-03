package io.homeassistant.companion.android.stevora

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.KeyGenerator
import javax.crypto.Mac
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Local maintenance credential. It is independent of STEVORA account authorization. */
internal class StevoraPanelPin(context: Context) {
    private val store = context.getSharedPreferences("stevora.panel.pin", Context.MODE_PRIVATE)

    val configured: Boolean
        get() = store.contains("verifier")

    suspend fun provision(pin: String): Boolean = withContext(Dispatchers.IO) {
        access.withLock {
            if (configured || !valid(pin)) return@withLock false
            runCatching {
                val salt = ByteArray(32).also(SecureRandom()::nextBytes)
                store.edit().putString("salt", encode(salt)).putString("verifier", encode(derive(pin, salt, createKey = true))).commit()
            }.getOrDefault(false)
        }
    }

    suspend fun verify(pin: String): Boolean = withContext(Dispatchers.IO) {
        access.withLock {
            val now = java.time.Instant.now().epochSecond
            if (!valid(pin) || now < store.getLong("blocked_until", 0)) return@withLock false
            runCatching {
                val salt = decode(requireNotNull(store.getString("salt", null)))
                val verifier = decode(requireNotNull(store.getString("verifier", null)))
                // Persist the attempt before computing the verifier to survive a process restart.
                val failed = store.getInt("attempts", 0).coerceIn(0, 10) + 1
                if (!store.edit().putInt("attempts", failed).putLong("blocked_until", now + retryDelaySeconds(failed)).commit()) {
                    return@runCatching false
                }
                if (!MessageDigest.isEqual(verifier, derive(pin, salt, createKey = false))) return@runCatching false
                store.edit().remove("attempts").remove("blocked_until").commit()
            }.getOrDefault(false)
        }
    }

    private fun derive(pin: String, salt: ByteArray, createKey: Boolean): ByteArray {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val key = store.getKey(KEY_ALIAS, null) as? SecretKey ?: run {
            require(createKey)
            KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_HMAC_SHA256, "AndroidKeyStore").run {
                init(KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY).build())
                generateKey()
            }
        }
        val spec = PBEKeySpec(pin.toCharArray(), salt, 310_000, 256)
        val hash = try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
        try {
            return Mac.getInstance("HmacSHA256").run { init(key); doFinal(hash) }
        } finally {
            hash.fill(0)
        }
    }

    companion object {
        private val access = Mutex()
        internal fun retryDelaySeconds(attempt: Int): Long = minOf(600L, 1L shl attempt.coerceIn(1, 11))
        private const val KEY_ALIAS = "stevora.wallpanel.maintenance"
        fun valid(pin: String): Boolean = pin.length in 6..32 && pin.all { it in '0'..'9' }
        private fun encode(value: ByteArray): String = Base64.encodeToString(value, Base64.NO_WRAP)
        private fun decode(value: String): ByteArray = Base64.decode(value, Base64.NO_WRAP)
    }
}
