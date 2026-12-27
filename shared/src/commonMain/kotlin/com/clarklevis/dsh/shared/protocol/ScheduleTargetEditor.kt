package com.clarklevis.dsh.shared.protocol

import com.clarklevis.dsh.shared.i18n.UiMessage
import kotlinx.serialization.json.Json

/** 新宿主用 ID 指定工作区，cwd 仅表示独立目录。两者均空才是宿主默认值。 */
data class ScheduleTargetDraft(val kind: String, val cwd: String, val workspaceId: String = "") {
    val selectionKey: String get() = ScheduleTargetEditor.selectionKey(workspaceId, cwd)
}

object ScheduleTargetEditor {
    // 旧选择器的值是绝对路径，给工作区 ID 加前缀以区分两种目标。前缀不进入协议。
    private const val ID_PREFIX = "workspace:"
    internal fun selectionKey(id: String, path: String) = if (id.isBlank()) path else ID_PREFIX + id

    fun workspaceKey(workspaceId: String, path: String, defaultEnvironmentId: String?): String =
        if (defaultEnvironmentId.isNullOrBlank()) path else selectionKey(workspaceId, path)

    fun select(kind: String, key: String): ScheduleTargetDraft =
        if (key.startsWith(ID_PREFIX)) ScheduleTargetDraft(kind, "", key.removePrefix(ID_PREFIX))
        else ScheduleTargetDraft(kind, key)

    private fun record(json: String) = JsonValue.fromJsonElement(Json.parseToJsonElement(json))

    fun fromRecord(recordJson: String): ScheduleTargetDraft {
        val raw = record(recordJson)
        val target = raw["target"]
        return ScheduleTargetDraft(
            kind = target?.get("kind")?.stringValue ?: if (!raw["sessionId"]?.stringValue.isNullOrEmpty()) "session" else "new_once",
            cwd = target?.get("create")?.get("cwd")?.stringValue.orEmpty(),
            workspaceId = target?.get("create")?.get("workspaceId")?.stringValue.orEmpty()
        )
    }

    /** new_once 的 sessionId 在首次运行前只是宿主保留的 ID，不能当作已有会话。 */
    fun currentSessionId(recordJson: String): String? {
        val raw = record(recordJson)
        val target = raw["target"]
        val id = if (target == null) raw["sessionId"]?.stringValue
            else if (target["kind"]?.stringValue == "session") target["sessionId"]?.stringValue else null
        return id?.takeIf { it.isNotBlank() }
    }

    fun validationError(draft: ScheduleTargetDraft, recordJson: String): UiMessage? = when {
        draft.kind !in listOf("session", "new_once", "new") -> UiMessage("schedule.target.missing")
        draft.kind == "session" && currentSessionId(recordJson) == null -> UiMessage("schedule.target.noLinkedSession")
        else -> null
    }

    fun changeJson(draft: ScheduleTargetDraft, recordJson: String): String? {
        val original = fromRecord(recordJson)
        // 不重发 new_once，避免宿主重置预留会话；session 模式忽略隐藏的工作区草稿。
        val sameDestination = draft.selectionKey == original.selectionKey
        if (draft.kind == original.kind && (draft.kind == "session" || sameDestination)) return null
        if (validationError(draft, recordJson) != null) return null
        val raw = record(recordJson)
        val fields = mutableMapOf<String, JsonValue>("kind" to JsonValue.StringValue(draft.kind))
        if (draft.kind == "session") {
            fields["sessionId"] = JsonValue.StringValue(requireNotNull(currentSessionId(recordJson)))
        } else {
            val previous = raw["target"]?.get("create")
            // 与官方 UI 一致：工作区不变时保留原 agentPreset，换工作区时采用默认预设。
            val create = mutableMapOf<String, JsonValue>()
            if (draft.workspaceId.isNotBlank()) create["workspaceId"] = JsonValue.StringValue(draft.workspaceId)
            else if (draft.cwd.isNotEmpty()) create["cwd"] = JsonValue.StringValue(draft.cwd)
            if (sameDestination) previous?.get("agentPreset")?.let { create["agentPreset"] = it }
            fields["create"] = JsonValue.ObjectValue(create)
        }
        return JsonValue.ObjectValue(fields).displayText()
    }
}
