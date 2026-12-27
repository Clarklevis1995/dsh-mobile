package com.clarklevis.dsh.shared.facade

import kotlinx.serialization.json.*

/** 手机能力固定白名单；通讯录不属于连接器能力。 */
class SharedDeviceConnectors {
    fun computerPreviewPolicy(capabilities: List<String>): ComputerPreviewPolicy {
        val video = "computer-video-v1" in capabilities
        val updates = "computer-video-permissions-v1" in capabilities || "computer-connectors-v1" in capabilities
        return when {
            updates && video -> ComputerPreviewPolicy.ENABLED
            updates -> ComputerPreviewPolicy.DISABLED
            video -> ComputerPreviewPolicy.LEGACY
            else -> ComputerPreviewPolicy.UNSUPPORTED
        }
    }


    fun toolModule(tool: String): String? = when (tool) {
        "calendar.busy", "calendar.create" -> "calendar"
        "reminders.list", "reminders.create" -> "reminders"
        "location.current", "location.precise", "maps.search", "maps.geocode", "maps.reverse-geocode", "maps.directions", "maps.open", "maps.markers.create", "maps.markers.list", "maps.markers.update", "maps.markers.delete" -> "location"
        "photos.select" -> "photos"
        "music.search", "music.state", "music.play", "music.pause", "music.seek", "music.library", "music.play-library", "music.catalog-search" -> "music"
        "health.daily-summary" -> "health"
        "alarms.create", "alarms.list", "alarms.cancel", "alarms.open-create" -> "alarms"
        else -> null
    }

    fun validateInvocationJson(json: String): String {
        if (json.length > 16_384) return "invalid_request"
        val value = runCatching { Json.parseToJsonElement(json).jsonObject }.getOrNull() ?: return "invalid_request"
        val version = value["version"] as? JsonPrimitive
        if (version == null || version.isString || version.intOrNull != 1) return "invalid_request"
        for (key in listOf("invocationId", "connectionLeaseId", "tool")) {
            val text = (value[key] as? JsonPrimitive)?.contentOrNull
            if ((value[key] as? JsonPrimitive)?.isString != true || text.isNullOrBlank() || text.length > 128) return "invalid_request"
        }
        if (toolModule(value["tool"]!!.jsonPrimitive.content) == null) return "tool_unsupported"
        if (value["arguments"] !is JsonObject) return "invalid_request"
        return ""
    }
}

/** 配对后立即按 hello 订阅。只有支持动态授权的网关才用当前租约的权限更新覆盖初始状态。 */
enum class ComputerPreviewPolicy(private val initial: Boolean, private val dynamic: Boolean) {
    UNSUPPORTED(false, false), LEGACY(true, false), ENABLED(true, true), DISABLED(false, true);

    fun allowsPreview(reported: Boolean, granted: Boolean): Boolean =
        if (dynamic && reported) granted else initial
}
