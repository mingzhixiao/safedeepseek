package com.safedeepseek.app.gateway

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/**
 * Stores real production targets (SSH, MySQL, Redis) inside Android Keystore-backed
 * EncryptedSharedPreferences. This storage lives in the Android host sandbox and is
 * never mounted or exposed to the PRoot Linux / DeepSeek-Harness environment.
 */
class SecureTargetStore(context: Context) {

    private val prefs: SharedPreferences by lazy {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        EncryptedSharedPreferences.create(
            context,
            "safedeepseek_secure_targets",
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }

    fun loadTargets(): GatewayTargets {
        return GatewayTargets(
            ssh = TargetEndpoint(
                host = prefs.getString("ssh_host", "") ?: "",
                port = prefs.getInt("ssh_port", 22)
            ),
            db = TargetEndpoint(
                host = prefs.getString("db_host", "") ?: "",
                port = prefs.getInt("db_port", 3306)
            ),
            redis = TargetEndpoint(
                host = prefs.getString("redis_host", "") ?: "",
                port = prefs.getInt("redis_port", 6379)
            )
        )
    }

    fun saveTargets(targets: GatewayTargets) {
        prefs.edit()
            .putString("ssh_host", targets.ssh.host.trim())
            .putInt("ssh_port", targets.ssh.port)
            .putString("db_host", targets.db.host.trim())
            .putInt("db_port", targets.db.port)
            .putString("redis_host", targets.redis.host.trim())
            .putInt("redis_port", targets.redis.port)
            .apply()
    }
}
