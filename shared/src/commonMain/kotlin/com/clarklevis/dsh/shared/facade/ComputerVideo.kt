package com.clarklevis.dsh.shared.facade

import com.clarklevis.dsh.shared.protocol.wireJson
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put

/** 每个观看连接仅绑定一个主机下的一次会话。二进制像素只交给平台解码器，不进入历史、日志和共享快照。 */
data class ComputerVideoState(
    val phase: String = "idle",
    val id: String = "",
    val host: String = "",
    val app: String = "",
    val control: Boolean = false,
    val live: Boolean = false,
    val width: Int = 0,
    val height: Int = 0,
    val revision: Int = 0,
) {
    val visible get() = phase != "idle"
    val canPause get() = control && (phase == "watch" || phase == "unavailable")
    val canResume get() = control && phase == "paused"
    val acceptsImage get() = phase == "watch" && !live
    val acceptsVideo get() = phase == "watch" && live && width > 0 && height > 0
}

class ComputerVideoSession(private val sessionId: String) {
    var state = ComputerVideoState()
        private set

    fun subscribe() = buildJsonObject {
        put("type", "watch")
        put("sessionId", sessionId)
    }.toString()

    fun command(action: String): String? {
        val current = state
        if (current.id.isBlank()) return null
        when (action) {
            "live", "snapshot" -> if (current.phase !in setOf("watch", "unavailable")) return null
            "pause" -> if (current.canPause) state = current.copy(phase = "pausing", live = false) else return null
            "resume" -> if (current.canResume) state = current.copy(phase = "resuming") else return null
            else -> return null
        }
        return buildJsonObject { put("type", action); put("id", current.id) }.toString()
    }

    fun disconnected(): ComputerVideoState {
        if (state.visible && state.phase != "ended") {
            state = state.copy(phase = "offline", control = false, live = false, revision = state.revision + 1)
        }
        return state
    }

    fun accept(text: String): ComputerVideoState {
        if (text.length > 4096) return state
        val obj = runCatching { wireJson.parseToJsonElement(text) as? JsonObject }.getOrNull() ?: return state
        fun field(key: String) = obj[key] as? JsonPrimitive
        fun label(key: String) = field(key)?.takeIf { it.isString }?.content.orEmpty()
        if (label("sessionId") != sessionId) return state
        val phase = label("phase")
        if (phase == "unconfirmed" && label("id") == state.id) return disconnected()
        if (phase == "idle") {
            state = ComputerVideoState(revision = state.revision + 1)
            return state
        }
        if (phase !in setOf("watch", "pausing", "paused", "resuming", "ended", "unavailable")) return state
        val id = label("id")
        if (id.length !in 1..128) return state
        val live = phase == "watch" && field("live")?.booleanOrNull == true
        val w = field("width")?.intOrNull ?: 0
        val h = field("height")?.intOrNull ?: 0
        if (w !in 0..1920 || h !in 0..1920) return state
        val clear = phase != "watch" || id != state.id || field("clear")?.booleanOrNull == true
        state = ComputerVideoState(phase, id, label("host").take(80), label("app").take(128),
            field("control")?.booleanOrNull == true, live, w, h, state.revision + if (clear) 1 else 0)
        return state
    }
}
