package com.blogdoumi.app.data

import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * 로그인 쿠키·인스타 토큰을 안드로이드 키 저장소(AES/GCM) 키로 암호화해 설정값에 둔다 (라이브러리 없음).
 * 값은 "<이름>.enc" = base64(iv 12바이트 + 암호문). 예전 평문 "<이름>" 이 있으면 처음 읽을 때 옮기고 지운다.
 * 키를 못 쓰거나 풀 수 없으면(다른 폰으로 옮긴 경우 등) null → 다시 로그인·연결하면 된다.
 */
class Secret(private val prefs: SharedPreferences) {
    private val alias = "blogdoumi_secret"

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(alias, null) as? SecretKey)?.let { return it }
        val g = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        g.init(
            KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return g.generateKey()
    }

    @Synchronized
    fun get(name: String): String? {
        prefs.getString(name, null)?.let { plain ->   // 예전 평문 값 → 암호화해 옮기고 지움 (로그인이 풀리지 않게)
            if (put(name, plain)) prefs.edit().remove(name).apply()
            return plain.ifEmpty { null }
        }
        val enc = prefs.getString("$name.enc", null) ?: return null
        return try {
            val raw = Base64.getDecoder().decode(enc)
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, raw, 0, 12))
            String(c.doFinal(raw, 12, raw.size - 12), Charsets.UTF_8).ifEmpty { null }
        } catch (e: Exception) {
            null
        }
    }

    /** 성공하면 true. 키 저장소가 고장 나면 false (값은 저장하지 않음 — 평문으로 남기지 않는다) */
    @Synchronized
    fun put(name: String, value: String): Boolean = try {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key())
        val out = c.iv + c.doFinal(value.toByteArray(Charsets.UTF_8))
        prefs.edit().putString("$name.enc", Base64.getEncoder().encodeToString(out)).apply()
        true
    } catch (e: Exception) {
        false
    }

    @Synchronized
    fun remove(name: String) {
        prefs.edit().remove(name).remove("$name.enc").apply()
    }
}
