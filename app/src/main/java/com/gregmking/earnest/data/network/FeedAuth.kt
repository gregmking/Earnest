package com.gregmking.earnest.data.network

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import okhttp3.Authenticator
import okhttp3.Credentials
import okhttp3.Request
import okhttp3.Response
import okhttp3.Route
import java.io.IOException
import java.security.KeyStore
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Never send a password preemptively. Match the exact HTTPS origin and Basic realm, including on redirects. */
data class ProtectionSpace(val origin: String, val realm: String, val utf8: Boolean)

fun Response.protectionSpace(): ProtectionSpace? {
    val url = request.url
    if (code != 401 || !url.isHttps) return null
    val basic = challenges().firstOrNull { it.scheme.equals("Basic", true) } ?: return null
    return ProtectionSpace(url.newBuilder().encodedPath("/").query(null).fragment(null)
        .username("").password("").build().toString(), basic.realm.orEmpty(), basic.charset == Charsets.UTF_8)
}

class LoginRequired(val space: ProtectionSpace, val rejected: Boolean) : IOException()
class FeedLogin(val space: ProtectionSpace, username: String, password: String) {
    val header = Credentials.basic(username, password, if (space.utf8) Charsets.UTF_8 else Charsets.ISO_8859_1)
}

class FeedAuth(context: Context) : Authenticator {
    private val prefs = context.getSharedPreferences("private_feeds", Context.MODE_PRIVATE)
    private val alias = "earnest.feed.passwords"
    private val transform = "AES/GCM/NoPadding"

    @Synchronized private fun key(): SecretKey {
        val keys = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keys.getKey(alias, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        }.generateKey()
    }

    private fun id(space: ProtectionSpace) = Base64.encodeToString(
        MessageDigest.getInstance("SHA-256").digest((space.origin + "\n" + space.realm).toByteArray()), Base64.NO_WRAP)

    fun save(login: FeedLogin) {
        val name = id(login.space)
        val cipher = Cipher.getInstance(transform)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        cipher.updateAAD(name.toByteArray())
        val bytes = cipher.iv + cipher.doFinal(login.header.toByteArray())
        prefs.edit().putString(name, Base64.encodeToString(bytes, Base64.NO_WRAP)).apply()
    }

    override fun authenticate(route: Route?, response: Response): Request? {
        val space = response.protectionSpace() ?: return null
        if (response.request.header("Authorization") != null) return null
        val login = response.request.tag(FeedLogin::class.java)
        val header = if (login != null) {
            if (login.space != space) return null
            login.header
        } else {
            val name = id(space)
            val saved = prefs.getString(name, null) ?: return null
            runCatching {
                val bytes = Base64.decode(saved, Base64.NO_WRAP)
                val cipher = Cipher.getInstance(transform)
                cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 0, 12))
                cipher.updateAAD(name.toByteArray())
                String(cipher.doFinal(bytes, 12, bytes.size - 12), Charsets.UTF_8)
            }.getOrNull() ?: return null
        }
        return response.request.newBuilder()
            .header("Authorization", header)
            .cacheControl(okhttp3.CacheControl.Builder().noStore().build())
            .build()
    }
}
