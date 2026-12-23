package dev.healthlog.android.services

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.ProviderException
import java.security.UnrecoverableKeyException
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import okio.ByteString
import okio.ByteString.Companion.encodeUtf8
import okio.ByteString.Companion.toByteString

/**
 * The Keychain of iOS. The values stand in a file of the app, sealed with a key
 * that never leaves the Keystore. The name of a value is part of the seal, so
 * one cannot be put in the place of another.
 */
class AndroidKeychainStore(
    context: Context,
    private val key: SealingKey = KeystoreSealingKey(),
    fileName: String = "dev.healthlog.keychain",
) : KeychainStoring {
    private val file: SharedPreferences = context.applicationContext.getSharedPreferences(fileName, Context.MODE_PRIVATE)

    override fun setString(value: String, forKey: String) = setData(value.encodeUtf8(), forKey)

    override fun getString(forKey: String): String? = getData(forKey)?.utf8()

    override fun setData(data: ByteString, forKey: String) {
        val sealed = try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, key.get(createIfMissing = true))
            cipher.updateAAD(forKey.encodeToByteArray())
            cipher.iv + cipher.doFinal(data.toByteArray())
        } catch (error: GeneralSecurityException) {
            throw KeychainError.OsStatus(error.javaClass.simpleName)
        } catch (error: ProviderException) {
            throw KeychainError.OsStatus(error.javaClass.simpleName)
        }
        // On disk before anybody relies on it: a rotated token that is lost ends the session.
        if (!file.edit().putString(forKey, Base64.encodeToString(sealed, Base64.NO_WRAP)).commit()) {
            throw KeychainError.OsStatus("commit")
        }
    }

    override fun getData(forKey: String): ByteString? = (readData(forKey) as? KeychainRead.Found)?.data

    override fun readData(forKey: String): KeychainRead {
        val stored = file.getString(forKey, null) ?: return KeychainRead.Missing
        return try {
            val sealed = Base64.decode(stored, Base64.NO_WRAP)
            val sealingKey = key.get(createIfMissing = false) ?: return KeychainRead.Missing
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, sealingKey, GCMParameterSpec(TAG_BITS, sealed, 0, NONCE_BYTES))
            cipher.updateAAD(forKey.encodeToByteArray())
            KeychainRead.Found(cipher.doFinal(sealed, NONCE_BYTES, sealed.size - NONCE_BYTES).toByteString())
        } catch (_: AEADBadTagException) {
            // Sealed with another key: nobody can open it again.
            KeychainRead.Missing
        } catch (_: KeyPermanentlyInvalidatedException) {
            KeychainRead.Missing
        } catch (_: UnrecoverableKeyException) {
            KeychainRead.Missing
        } catch (_: IllegalArgumentException) {
            KeychainRead.Missing
        } catch (error: GeneralSecurityException) {
            // The Keystore does not answer now. That says nothing about the value.
            KeychainRead.Unavailable(error.javaClass.simpleName)
        } catch (error: ProviderException) {
            // What the Keystore throws when its own process has trouble.
            KeychainRead.Unavailable(error.javaClass.simpleName)
        } catch (error: IllegalStateException) {
            KeychainRead.Unavailable(error.javaClass.simpleName)
        }
    }

    override fun remove(forKey: String) {
        if (!file.edit().remove(forKey).commit()) throw KeychainError.OsStatus("commit")
    }

    override fun removeAll() {
        if (!file.edit().clear().commit()) throw KeychainError.OsStatus("commit")
    }

    /** Where the key comes from. A test has no Keystore. */
    fun interface SealingKey {
        fun get(createIfMissing: Boolean): SecretKey?
    }

    private companion object {
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val NONCE_BYTES = 12
        const val TAG_BITS = 128
    }
}

/** 256 bits in the hardware, for this app alone, on this device alone. */
class KeystoreSealingKey(private val alias: String = "dev.healthlog.keychain") : AndroidKeychainStore.SealingKey {
    @Volatile
    private var cached: SecretKey? = null

    override fun get(createIfMissing: Boolean): SecretKey? = cached ?: synchronized(this) {
        cached ?: (stored() ?: if (createIfMissing) create() else null)?.also { cached = it }
    }

    private fun stored(): SecretKey? = KeyStore.getInstance(PROVIDER).apply { load(null) }.getKey(alias, null) as? SecretKey

    private fun create(): SecretKey = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER).apply {
        init(
            KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
    }.generateKey()

    private companion object {
        const val PROVIDER = "AndroidKeyStore"
    }
}
