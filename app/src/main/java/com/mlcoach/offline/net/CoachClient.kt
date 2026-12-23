package com.mlcoach.offline.net

import android.graphics.Bitmap
import android.util.Base64
import com.mlcoach.offline.coach.AdviceType
import com.mlcoach.offline.coach.Role
import com.mlcoach.offline.review.Detection
import com.mlcoach.offline.review.Moment
import com.mlcoach.offline.review.Origin
import java.io.ByteArrayOutputStream
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject

/**
 * Sambungan ke backend milik pengguna. Setiap frame ditunggu jawabannya sebelum data berikutnya dikirim,
 * jadi antrean di server tidak menumpuk walau analisis di HP lebih cepat.
 */
class CoachClient(private val address: String, private val token: String, private val role: Role?) {

    class Failure(message: String) : Exception(message)

    private val http = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .pingInterval(20, TimeUnit.SECONDS)
        .build()
    private var inbox = Channel<JSONObject>(Channel.UNLIMITED)
    private var socket: WebSocket? = null
    private val received = mutableListOf<Moment>()

    val moments: List<Moment> get() = received
    var aiEnabled = false
        private set
    /** Alasan terakhir AI tidak dipakai, untuk ditampilkan apa adanya. */
    var aiNote: String? = null
        private set

    suspend fun connect() {
        var wait = 1_000L
        repeat(3) { attempt ->
            try {
                open()
                return
            } catch (e: Failure) {
                close()
                if (attempt == 2 || e.message == BAD_TOKEN) throw e
                delay(wait)
                wait *= 2
            }
        }
    }

    private suspend fun open() {
        val box = Channel<JSONObject>(Channel.UNLIMITED)
        inbox = box
        val request = Request.Builder().url(address.replaceFirst("ws", "http")).build()
        socket = http.newWebSocket(request, object : WebSocketListener() {
            override fun onMessage(webSocket: WebSocket, text: String) {
                runCatching { JSONObject(text) }.onSuccess { box.trySend(it) }
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(1000, null)
                box.close(Failure(if (code == 4401) BAD_TOKEN else "Server memutus sambungan"))
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                box.close(Failure("Server tidak bisa dihubungi"))
            }
        })
        send(JSONObject().put("type", "hello").put("token", token).put("role", role?.name ?: JSONObject.NULL))
        aiEnabled = await("ready", 10_000).optBoolean("ai")
    }

    fun observe(detections: List<Detection>) {
        val list = JSONArray()
        detections.forEach {
            list.put(
                JSONObject().put("kind", it.kind).put("value", json(it.value))
                    .put("confidence", it.confidence.toDouble()).put("t", it.tMs).put("status", it.status.wire).put("source", it.source),
            )
        }
        send(JSONObject().put("type", "observation").put("detections", list))
    }

    suspend fun analyze(frame: Bitmap, tMs: Long) {
        send(JSONObject().put("type", "frame").put("t", tMs).put("jpeg", encode(frame)))
        aiNote = await("frame_done", 75_000).optString("why").takeIf { it.isNotEmpty() && it != "null" }
    }

    /** @return ringkasan server dalam bentuk kalimat. */
    suspend fun finish(): String {
        send(JSONObject().put("type", "finish"))
        val done = await("summary", 20_000)
        val usage = done.getJSONObject("usage")
        val matchup = done.optJSONObject("matchup")
        return listOfNotNull(
            matchup?.names("dangerousEnemies")?.let { "Lawan yang menyulitkan ${matchup.getString("hero")}: $it" },
            matchup?.names("goodTargets")?.let { "Lawan yang bisa kamu manfaatkan: $it" },
            "AI dipanggil ${usage.getInt("aiCalls")} kali, perkiraan biaya \$${usage.getDouble("usd")}",
        ).joinToString("\n")
    }

    fun close() {
        socket?.cancel()
        socket = null
    }

    private fun JSONObject.names(key: String): String? {
        val list = getJSONArray(key)
        return if (list.length() == 0) null else (0 until list.length()).joinToString { list.getString(it) }
    }

    private fun json(value: Any?): Any = when (value) {
        null -> JSONObject.NULL
        is Map<*, *> -> JSONObject().also { o -> value.forEach { (k, v) -> o.put(k.toString(), json(v)) } }
        is List<*> -> JSONArray().also { a -> value.forEach { a.put(json(it)) } }
        is Float -> value.toDouble()
        else -> value
    }

    private fun send(message: JSONObject) {
        if (socket?.send(message.toString()) != true) throw Failure("Sambungan ke server terputus")
    }

    private suspend fun await(type: String, timeoutMs: Long): JSONObject = withTimeoutOrNull(timeoutMs) {
        var hit: JSONObject? = null
        while (hit == null) {
            val message = inbox.receive()
            when (message.optString("type")) {
                type -> hit = message
                "moment" -> received += message.toMoment()
                "error" -> throw Failure(message.optString("message", "Server menolak data"))
            }
        }
        hit
    } ?: throw Failure("Server terlalu lama menjawab")

    private fun JSONObject.toMoment() = Moment(
        tMs = getLong("t"),
        clock = null,
        type = when (optString("category")) {
            "positioning", "map_awareness", "matchup" -> AdviceType.RETREAT
            "objective" -> AdviceType.OBJECTIVE
            "team_fight", "rotation", "target", "skill_timing" -> AdviceType.WAR
            else -> AdviceType.FARMING
        },
        instruction = getString("instruction"),
        reason = getString("reason"),
        confidence = getDouble("confidence").toFloat(),
        origin = if (optString("source") == "ai") Origin.AI else Origin.RULE,
    )

    private fun encode(frame: Bitmap): String {
        val width = minOf(1280, frame.width)
        val small = Bitmap.createScaledBitmap(frame, width, frame.height * width / frame.width, true)
        val bytes = ByteArrayOutputStream()
        small.compress(Bitmap.CompressFormat.JPEG, 70, bytes)
        if (small !== frame) small.recycle()
        return Base64.encodeToString(bytes.toByteArray(), Base64.NO_WRAP)
    }

    private companion object {
        const val BAD_TOKEN = "Token server salah"
    }
}
