package com.tubegate.family

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

const val API_BASE = "https://tubegate-livid.vercel.app/api/gate"

class GateStateStore(context: Context) {

    companion object {
        val PLATFORM_PACKAGES: Map<String, Set<String>> = mapOf(
            "youtube" to setOf(
                "com.google.android.youtube",
                "com.google.android.apps.youtube.kids",
                "com.google.android.apps.youtube.music"
            ),
            "tiktok" to setOf(
                "com.zhiliaoapp.musically",
                "com.ss.android.ugc.trill"
            ),
            "instagram" to setOf(
                "com.instagram.android",
                "com.instagram.lite"
            ),
            "facebook" to setOf(
                "com.facebook.katana",
                "com.facebook.lite",
                "com.facebook.orca"
            )
        )

        val PLATFORM_DOMAINS: Map<String, Set<String>> = mapOf(
            "youtube" to setOf("youtube.com", "youtu.be", "googlevideo.com", "ytimg.com"),
            "tiktok" to setOf("tiktok.com", "tiktokcdn.com", "tiktokv.com", "musical.ly"),
            "instagram" to setOf("instagram.com", "cdninstagram.com"),
            "facebook" to setOf("facebook.com", "fb.com", "fbcdn.net", "messenger.com")
        )
    }

    private val prefs by lazy {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()

        EncryptedSharedPreferences.create(
            context,
            "tubegate_secure_prefs",
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }

    // Mode / Role helpers (used by both MainActivity and AppBlockerService)
    fun getDeviceMode(): String =
        prefs.getString("device_mode", "unset") ?: "unset"

    fun setDeviceMode(mode: String) {
        prefs.edit().putString("device_mode", mode).apply()
    }

    fun getRole(): String = getDeviceMode()

    fun getDeviceToken(): String? =
        prefs.getString("device_token", null)

    fun getBlockedApps(): Set<String> =
        prefs.getStringSet("blocked_apps", setOf("youtube", "tiktok", "instagram", "facebook"))
            ?: emptySet()

    // Property alias expected by AppBlockerService & TubeGateVpnService
    val lockedPlatforms: Set<String>
        get() = if (isLocked()) getBlockedApps() else emptySet()

    fun isLocked(): Boolean =
        prefs.getBoolean("locked", true)

    suspend fun pairChildDevice(code: String): Boolean = withContext(Dispatchers.IO) {
        try {
            val conn = (URL(API_BASE).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                setRequestProperty("Content-Type", "application/json")
                connectTimeout = 10_000
                readTimeout = 10_000
                doOutput = true
            }

            val payload = JSONObject().apply {
                put("code", code.trim().uppercase())
                put("platform", "android")
            }.toString()

            conn.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }

            if (conn.responseCode !in 200..299) return@withContext false

            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val json = JSONObject(body)
            val token = json.optString("device_token", "")
            val familyId = json.optString("family_id", "")

            if (token.isEmpty()) return@withContext false

            prefs.edit()
                .putString("device_token", token)
                .putString("family_id", familyId)
                .apply()

            syncNow()
            true
        } catch (_: Exception) {
            false
        }
    }

    suspend fun syncNow(): Boolean = withContext(Dispatchers.IO) {
        val token = getDeviceToken() ?: return@withContext false
        try {
            val conn = (URL("$API_BASE?token=$token").openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 10_000
                readTimeout = 10_000
            }

            if (conn.responseCode !in 200..299) return@withContext false

            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val json = JSONObject(body)
            val locked = json.optBoolean("locked", true)
            val arr = json.optJSONArray("blocked_apps")

            val apps = mutableSetOf<String>()
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    apps.add(arr.optString(i).lowercase())
                }
            }

            prefs.edit()
                .putBoolean("locked", locked)
                .putStringSet("blocked_apps", apps)
                .apply()

            true
        } catch (_: Exception) {
            false
        }
    }

    // Alias expected by AppBlockerService
    suspend fun syncChildFromServer(): Boolean = syncNow()
}
