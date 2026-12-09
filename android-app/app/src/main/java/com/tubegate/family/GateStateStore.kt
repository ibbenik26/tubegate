package com.tubegate.family

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

const val API_BASE = "https://tubegate-livid.vercel.app/api/gate"

data class QuizQuestion(
    val prompt: String,
    val options: List<String>
)

data class SchoolQuiz(
    val id: String,
    val title: String,
    val rewardMinutes: Int,
    val passingScorePct: Int,
    val questions: List<QuizQuestion>
)

data class QuizSubmitResult(
    val ok: Boolean,
    val passed: Boolean,
    val scorePct: Int,
    val minutesAwarded: Int,
    val earnedSeconds: Int
)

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
            ),
            "snapchat" to setOf(
                "com.snapchat.android"
            )
        )

        val PLATFORM_DOMAINS: Map<String, Set<String>> = mapOf(
            "youtube" to setOf("youtube.com", "youtu.be", "googlevideo.com", "ytimg.com"),
            "tiktok" to setOf("tiktok.com", "tiktokcdn.com", "tiktokv.com", "musical.ly"),
            "instagram" to setOf("instagram.com", "cdninstagram.com"),
            "facebook" to setOf("facebook.com", "fb.com", "fbcdn.net", "messenger.com"),
            "snapchat" to setOf("snapchat.com", "sc-cdn.net")
        )
    }

    private val prefs by lazy {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()

        EncryptedSharedPreferences.create(
            context,
            "tubegate_school_prefs",
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }

    fun getDeviceMode(): String = prefs.getString("device_mode", "unset") ?: "unset"
    fun setDeviceMode(mode: String) = prefs.edit().putString("device_mode", mode).apply()
    fun getRole(): String = getDeviceMode()

    fun getDeviceToken(): String? = prefs.getString("device_token", null)
    fun getStudentName(): String = prefs.getString("student_name", "Student") ?: "Student"
    fun getClassroomName(): String = prefs.getString("classroom_name", "Classroom") ?: "Classroom"

    fun getEarnedSeconds(): Int = prefs.getInt("earned_seconds", 0)
    fun isClassLocked(): Boolean = prefs.getBoolean("class_lock", false)
    fun isBlurActive(): Boolean = prefs.getBoolean("blur_active", true)

    fun isRestricted(): Boolean = isClassLocked() || getEarnedSeconds() <= 0

    fun getBlockedApps(): Set<String> =
        prefs.getStringSet("blocked_apps", setOf("youtube", "tiktok", "instagram", "facebook", "snapchat"))
            ?: emptySet()

    val lockedPlatforms: Set<String>
        get() = if (isRestricted()) getBlockedApps() else emptySet()

    fun getCachedQuizzes(): List<SchoolQuiz> {
        val raw = prefs.getString("cached_quizzes", "[]") ?: "[]"
        return parseQuizzes(JSONArray(raw))
    }

    private fun parseQuizzes(arr: JSONArray): List<SchoolQuiz> {
        val list = mutableListOf<SchoolQuiz>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val qArr = obj.optJSONArray("questions") ?: JSONArray()
            val questions = mutableListOf<QuizQuestion>()
            for (j in 0 until qArr.length()) {
                val qObj = qArr.optJSONObject(j) ?: continue
                val optsArr = qObj.optJSONArray("options") ?: JSONArray()
                val opts = mutableListOf<String>()
                for (k in 0 until optsArr.length()) {
                    opts.add(optsArr.optString(k))
                }
                questions.add(QuizQuestion(qObj.optString("q"), opts))
            }
            list.add(
                SchoolQuiz(
                    id = obj.optString("id"),
                    title = obj.optString("title"),
                    rewardMinutes = obj.optInt("reward_minutes", 15),
                    passingScorePct = obj.optInt("passing_score_pct", 70),
                    questions = questions
                )
            )
        }
        return list
    }

    suspend fun joinClassroom(classCode: String, studentName: String): Boolean = withContext(Dispatchers.IO) {
        try {
            val payload = JSONObject().apply {
                put("action", "join_class")
                put("code", classCode.trim().uppercase())
                put("student_name", studentName.trim().ifEmpty { "Student" })
            }
            val json = postJson(payload) ?: return@withContext false
            if (!json.optBoolean("ok", false)) return@withContext false

            prefs.edit()
                .putString("device_token", json.optString("device_token"))
                .putString("student_name", json.optString("student_name", studentName))
                .putString("classroom_name", json.optString("classroom_name", "Classroom"))
                .putInt("earned_seconds", json.optInt("earned_seconds", 0))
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

            val json = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
            if (!json.optBoolean("ok", false)) return@withContext false

            val appsArr = json.optJSONArray("blocked_apps")
            val apps = mutableSetOf<String>()
            if (appsArr != null) {
                for (i in 0 until appsArr.length()) {
                    apps.add(appsArr.optString(i).lowercase())
                }
            }

            val quizzesJson = json.optJSONArray("quizzes")?.toString() ?: "[]"

            prefs.edit()
                .putString("student_name", json.optString("student_name", getStudentName()))
                .putString("classroom_name", json.optString("classroom_name", getClassroomName()))
                .putInt("earned_seconds", json.optInt("earned_seconds", 0))
                .putBoolean("class_lock", json.optBoolean("class_lock", false))
                .putBoolean("blur_active", json.optBoolean("blur_active", true))
                .putStringSet("blocked_apps", apps)
                .putString("cached_quizzes", quizzesJson)
                .apply()

            true
        } catch (_: Exception) {
            false
        }
    }

    suspend fun syncChildFromServer(): Boolean = syncNow()

    suspend fun submitQuiz(quizId: String, answers: List<Int>): QuizSubmitResult = withContext(Dispatchers.IO) {
        val token = getDeviceToken() ?: return@withContext QuizSubmitResult(false, false, 0, 0, getEarnedSeconds())
        try {
            val payload = JSONObject().apply {
                put("action", "submit_quiz")
                put("token", token)
                put("quiz_id", quizId)
                put("answers", JSONArray(answers))
            }
            val json = postJson(payload)
                ?: return@withContext QuizSubmitResult(false, false, 0, 0, getEarnedSeconds())

            val earned = json.optInt("earned_seconds", getEarnedSeconds())
            prefs.edit()
                .putInt("earned_seconds", earned)
                .putBoolean("blur_active", json.optBoolean("blur_active", earned <= 0))
                .apply()

            QuizSubmitResult(
                ok = json.optBoolean("ok", false),
                passed = json.optBoolean("passed", false),
                scorePct = json.optInt("score_pct", 0),
                minutesAwarded = json.optInt("minutes_awarded", 0),
                earnedSeconds = earned
            )
        } catch (_: Exception) {
            QuizSubmitResult(false, false, 0, 0, getEarnedSeconds())
        }
    }

    suspend fun consumeSeconds(seconds: Int, appLabel: String): Int = withContext(Dispatchers.IO) {
        val token = getDeviceToken() ?: return@withContext getEarnedSeconds()
        try {
            val payload = JSONObject().apply {
                put("action", "consume")
                put("token", token)
                put("seconds", seconds)
                put("app", appLabel)
            }
            val json = postJson(payload) ?: return@withContext getEarnedSeconds()
            val remaining = json.optInt("earned_seconds", 0)
            prefs.edit()
                .putInt("earned_seconds", remaining)
                .putBoolean("blur_active", json.optBoolean("blur_active", remaining <= 0))
                .apply()
            remaining
        } catch (_: Exception) {
            val localNext = (getEarnedSeconds() - seconds).coerceAtLeast(0)
            prefs.edit().putInt("earned_seconds", localNext).apply()
            localNext
        }
    }

    private fun postJson(payload: JSONObject): JSONObject? {
        val conn = (URL(API_BASE).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            setRequestProperty("Content-Type", "application/json")
            connectTimeout = 10_000
            readTimeout = 10_000
            doOutput = true
        }
        conn.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
        if (conn.responseCode !in 200..299) return null
        val text = conn.inputStream.bufferedReader().use { it.readText() }
        return JSONObject(text)
    }
}
