package com.tubegate.family

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

object GateStateStore {
    const val API_BASE = "https://tubegate-livid.vercel.app/api/gate"

    val PLATFORM_PACKAGES = mapOf(
        "youtube" to setOf(
            "com.google.android.youtube",
            "com.google.android.apps.youtube.kids",
            "com.google.android.apps.youtube.music"
        ),
        "tiktok" to setOf(
            "com.zhiliaoapp.musically",
            "com.ss.android.ugc.trill",
            "com.zhiliaoapp.musically.go"
        ),
        "facebook" to setOf(
            "com.facebook.katana",
            "com.facebook.lite",
            "com.facebook.orca"
        ),
        "instagram" to setOf(
            "com.instagram.android",
            "com.instagram.lite"
        )
    )

    val PLATFORM_DOMAINS = mapOf(
        "youtube" to listOf("youtube.com", "youtu.be", "googlevideo.com", "ytimg.com", "youtubei.googleapis.com"),
        "tiktok" to listOf("tiktok.com", "tiktokv.com", "tiktokcdn.com", "musical.ly", "byteoversea.com"),
        "facebook" to listOf("facebook.com", "fb.com", "fbcdn.net", "fbsbx.com"),
        "instagram" to listOf("instagram.com", "cdninstagram.com", "ig.me")
    )

    // In-memory live lock set: platforms currently LOCKED for this child device
    @Volatile
    var lockedPlatforms: Set<String> = setOf("youtube", "tiktok", "facebook", "instagram")

    @Volatile
    var childCoins: Int = 0

    @Volatile
    var childName: String = ""

    private fun prefs(context: Context) = EncryptedSharedPreferences.create(
        context,
        "tubegate_secure_prefs",
        MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
    )

    fun saveKidPairing(context: Context, childId: String, pin: String) {
        prefs(context).edit()
            .putString("role", "kid")
            .putString("child_id", childId)
            .putString("parent_pin", pin)
            .apply()
    }

    fun getRole(context: Context): String? = prefs(context).getString("role", null)
    fun getChildId(context: Context): String? = prefs(context).getString("child_id", null)
    fun getParentPin(context: Context): String = prefs(context).getString("parent_pin", "1234") ?: "1234"

    fun clearRole(context: Context) {
        prefs(context).edit().clear().apply()
    }

    fun syncChildFromServer(context: Context): JSONObject? {
        val childId = getChildId(context) ?: return null
        return try {
            val conn = (URL("$API_BASE?childId=$childId").openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 3000
                readTimeout = 3000
            }
            val body = conn.inputStream.bufferedReader().readText()
            conn.disconnect()

            val json = JSONObject(body)
            val childObj = json.getJSONObject("child")
            childName = childObj.optString("name", "Kid")
            childCoins = childObj.optInt("coins", 0)

            val platformsArr = json.getJSONArray("platforms")
            val newLocked = mutableSetOf<String>()
            for (i in 0 until platformsArr.length()) {
                val item = platformsArr.getJSONObject(i)
                if (item.getString("status").equals("LOCKED", ignoreCase = true)) {
                    newLocked.add(item.getString("platform"))
                }
            }
            lockedPlatforms = newLocked
            json
        } catch (_: Exception) {
            null
        }
    }

    fun postAction(payload: JSONObject): Boolean {
        return try {
            val conn = (URL(API_BASE).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                setRequestProperty("Content-Type", "application/json")
                doOutput = true
                connectTimeout = 4000
                readTimeout = 4000
            }
            conn.outputStream.use { it.write(payload.toString().toByteArray()) }
            val ok = conn.responseCode in 200..299
            conn.disconnect()
            ok
        } catch (_: Exception) {
            false
        }
    }
}