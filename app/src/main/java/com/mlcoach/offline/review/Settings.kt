package com.mlcoach.offline.review

import android.content.Context
import com.mlcoach.offline.coach.AdviceType
import com.mlcoach.offline.coach.Damage
import com.mlcoach.offline.coach.MatchReport
import com.mlcoach.offline.coach.Profile
import com.mlcoach.offline.coach.Role
import java.io.File
import org.json.JSONArray
import org.json.JSONObject

data class Settings(
    val role: Role? = null,
    val damage: Damage = Damage.PHYSICAL,
    val textSize: Int = 12,
    val mini: Boolean = false,
    /** Posisi panel, pecahan 0..1 dari area video. */
    val panelX: Float = 0.30f,
    val panelY: Float = 0.80f,
    /** Jarak baca teks dalam detik video. */
    val interval: Int = 5,
    val server: String = "",
    val token: String = "",
) {
    val profile: Profile get() = Profile(role = role, damage = damage)

    companion object {
        val TEXT_SIZES = listOf(10, 11, 12, 13, 14)
    }
}

/** Menyimpan pengaturan dan tinjauan terakhir di penyimpanan pribadi aplikasi. */
class SettingsStore(context: Context) {

    private val prefs = context.getSharedPreferences("coach", Context.MODE_PRIVATE)
    private val file = File(context.filesDir, "review.json")

    fun load() = Settings(
        role = Role.entries.find { it.name == prefs.getString("role", null) },
        damage = Damage.entries.find { it.name == prefs.getString("damage", null) } ?: Damage.PHYSICAL,
        textSize = prefs.getInt("textSize", 12).takeIf { it in Settings.TEXT_SIZES } ?: 12,
        mini = prefs.getBoolean("mini", false),
        panelX = prefs.getFloat("panelX", 0.30f),
        panelY = prefs.getFloat("panelY", 0.80f),
        interval = prefs.getInt("interval", 5).coerceIn(3, 8),
        server = prefs.getString("server", "").orEmpty(),
        token = prefs.getString("token", "").orEmpty(),
    )

    fun save(s: Settings) = prefs.edit()
        .putString("role", s.role?.name).putString("damage", s.damage.name)
        .putInt("textSize", s.textSize).putBoolean("mini", s.mini)
        .putFloat("panelX", s.panelX).putFloat("panelY", s.panelY)
        .putInt("interval", s.interval).putString("server", s.server).putString("token", s.token)
        .apply()

    fun saveReview(uri: String, review: Review) {
        val moments = JSONArray()
        review.moments.forEach {
            moments.put(
                JSONObject().put("t", it.tMs).put("clock", it.clock ?: JSONObject.NULL).put("type", it.type.name).put("text", it.instruction)
                    .put("reason", it.reason).put("confidence", it.confidence.toDouble()).put("origin", it.origin.name),
            )
        }
        val root = JSONObject().put("uri", uri).put("moments", moments)
            .put("roster", review.roster ?: JSONObject.NULL).put("summary", review.summary ?: JSONObject.NULL)
        review.report?.let {
            root.put("score", it.score ?: JSONObject.NULL).put("lines", JSONArray(it.lines)).put("training", JSONArray(it.training))
        }
        file.writeText(root.toString())
    }

    /** @return null bila belum ada atau isinya rusak. */
    fun loadReview(): Pair<String, Review>? = runCatching {
        val root = JSONObject(file.readText())
        fun strings(key: String) = root.getJSONArray(key).let { a -> List(a.length()) { a.getString(it) } }
        fun text(key: String) = if (root.isNull(key)) null else root.getString(key)
        val moments = root.getJSONArray("moments").let { a ->
            List(a.length()) { i ->
                val m = a.getJSONObject(i)
                Moment(
                    m.getLong("t"), if (m.isNull("clock")) null else m.getInt("clock"), AdviceType.valueOf(m.getString("type")),
                    m.getString("text"), m.getString("reason"), m.getDouble("confidence").toFloat(), Origin.valueOf(m.getString("origin")),
                )
            }
        }
        val report = if (root.has("lines")) {
            MatchReport(if (root.isNull("score")) null else root.getInt("score"), strings("lines"), strings("training"))
        } else null
        root.getString("uri") to Review(moments, report, text("roster"), text("summary"))
    }.getOrNull()
}
