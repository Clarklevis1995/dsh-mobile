package com.clarklevis.dsh.shared.domain

import com.clarklevis.dsh.shared.protocol.GatewaySessionSummary
import com.clarklevis.dsh.shared.protocol.JsonValue
import com.clarklevis.dsh.shared.protocol.SessionEvent

data class SessionSummary(
    val id: String,
    val title: String,
    val lastActivityEpochSeconds: Double,
    val isRunning: Boolean,
    val hasUnread: Boolean,
    val agentPreset: String? = null,
    // null 兼容旧缓存；网关列表到达后使用 Host 的 blank 标记决定历史可见性。
    val hasConversation: Boolean? = null,
    val parentSessionId: String? = null,
    val origin: String? = null,
    // 会话所属目录，供跨工作区列表标注归属。
    val cwd: String? = null
) {
    // 普通 fork 也可能有父会话，只隐藏 Host 明确标记的子智能体。
    val isSubagent: Boolean get() = origin == "subagent"
    val isVisibleInHistory: Boolean get() = hasConversation != false && !isSubagent
}

data class SessionListLabels(
    val newSessionTitle: String = "New session",
    val remoteSessionPrefix: String = "Remote session ",
    val blankSessionPrefix: String = "Blank session "
) {
    fun remoteTitle(id: String): String = remoteSessionPrefix + id.take(8)
    fun blankTitle(id: String): String = blankSessionPrefix + id.take(8)
}

data class SessionListState(
    val sessions: List<SessionSummary> = emptyList(),
    val archivedSessionIds: Set<String> = emptySet(),
    val selectedSessionId: String? = null,
    val titleSequences: Map<String, Int> = emptyMap()
)

sealed interface SessionListAction {
    data class Select(val sessionId: String?) : SessionListAction
    data class SetArchivedSessionIds(val sessionIds: Set<String>) : SessionListAction
    data class RemoteSessionsReceived(val sessions: List<GatewaySessionSummary>) : SessionListAction
    data class MessageSent(
        val sessionId: String,
        val agentPreset: String?,
        val insertedAtEpochSeconds: Double
    ) : SessionListAction
    data class KnownSessionAdded(
        val sessionId: String,
        val insertedAtEpochSeconds: Double,
        val hasConversation: Boolean = false
    ) : SessionListAction
    data class EventReceived(
        val event: SessionEvent,
        val insertedAtEpochSeconds: Double
    ) : SessionListAction
    data class MarkRead(val sessionId: String) : SessionListAction

    /** 仅接收网络快照或已合并实时尾部的历史；磁盘缓存不能决定当前运行状态。 */
    data class HistoryReceived(
        val sessionId: String,
        val events: List<SessionEvent>,
        val projections: JsonValue? = null,
        val reconcileRunning: Boolean = true
    ) : SessionListAction
}

object SessionListReducer {
    fun reduce(
        state: SessionListState,
        action: SessionListAction,
        labels: SessionListLabels = SessionListLabels()
    ): SessionListState = when (action) {
        is SessionListAction.Select -> state.copy(selectedSessionId = action.sessionId)
        is SessionListAction.SetArchivedSessionIds -> state.copy(archivedSessionIds = action.sessionIds)
        is SessionListAction.RemoteSessionsReceived -> mergeRemoteSessions(state, action.sessions, labels)
        is SessionListAction.MessageSent -> {
            val sessions = upsert(
                state.sessions,
                action.sessionId,
                labels.newSessionTitle,
                labels,
                action.insertedAtEpochSeconds
            ).map {
                if (it.id == action.sessionId) it.copy(agentPreset = action.agentPreset ?: it.agentPreset, hasConversation = true) else it
            }
            state.copy(
                sessions = sessions,
                selectedSessionId = state.selectedSessionId ?: action.sessionId
            )
        }
        is SessionListAction.KnownSessionAdded -> state.copy(
            sessions = upsert(
                state.sessions,
                action.sessionId,
                labels.remoteTitle(action.sessionId),
                labels,
                action.insertedAtEpochSeconds
            ).map {
                if (it.id == action.sessionId && action.hasConversation) it.copy(hasConversation = true) else it
            }
        )
        is SessionListAction.EventReceived -> applyEvent(
            state,
            action.event,
            labels,
            action.insertedAtEpochSeconds
        )
        is SessionListAction.MarkRead -> state.copy(
            sessions = state.sessions.map {
                if (it.id == action.sessionId) it.copy(hasUnread = false) else it
            }
        )
        is SessionListAction.HistoryReceived -> {
            val records = action.events.asSequence().filter { it.sessionId == action.sessionId }
            val latest = records.filter { it.event.type == "session/title" && it.sessionTitle != null }
                .maxByOrNull { it.seq }
            val projection = action.projections
            val projected = projection?.get("values")?.get("title")?.stringValue?.takeIf { it.isNotBlank() }
            val seq = projection.titleSequence
            val titled = when {
                projected != null && seq != null && (latest == null || seq >= latest.seq) ->
                    applyTitle(state, action.sessionId, projected, seq, labels, 0.0)
                latest != null -> applyEvent(state, latest, labels, normalizeEpochSeconds(latest.time))
                else -> state
            }
            val boundary = records
                .filter { it.event.type == "user/message" || it.event.type == "turn/start" || it.event.type == "turn/end" }
                .maxByOrNull { it.seq }
            // 历史 start 不能证明主机仍在运行（例如主机异常退出）；明确的 end 可以补齐漏收的终态。
            if (!action.reconcileRunning || boundary?.event?.type != "turn/end") {
                titled
            } else {
                titled.copy(
                    sessions = titled.sessions.map {
                        if (it.id == action.sessionId) it.copy(isRunning = false) else it
                    }
                )
            }
        }
    }

    private fun mergeRemoteSessions(
        state: SessionListState,
        remote: List<GatewaySessionSummary>,
        labels: SessionListLabels
    ): SessionListState {
        val previous = state.sessions.associateBy(SessionSummary::id)
        // sessions 是 Host 的完整列表，不能将已消失的缓存会话再次并入。
        val sessions = mutableMapOf<String, SessionSummary>()
        val sequences = mutableMapOf<String, Int>()
        remote.filterNot { it.sessionId in state.archivedSessionIds }.forEach { item ->
            val fallback = item.cwd?.trimEnd('/')?.substringAfterLast('/')?.takeIf(String::isNotEmpty)
            val timestamp = normalizeEpochSeconds(item.updatedAt)
            val existing = previous[item.sessionId]
            // 控制通道的列表可能晚于会话通道中的新标题。只比较同一会话的持久序号。
            val known = state.titleSequences[item.sessionId]
            val incoming = item.projections.titleSequence
            val projected = item.projectedTitle?.takeIf { it.isNotBlank() }
            val title = if (existing != null && known != null &&
                (projected == null || incoming == null || incoming <= known)
            ) {
                sequences[item.sessionId] = known
                existing.title
            } else {
                if (projected != null && incoming != null) sequences[item.sessionId] = incoming
                projected ?: if (item.blank && existing == null) labels.blankTitle(item.sessionId)
                    else fallback ?: labels.remoteTitle(item.sessionId)
            }
            sessions[item.sessionId] = existing?.copy(
                title = title,
                lastActivityEpochSeconds = timestamp,
                isRunning = item.running,
                agentPreset = item.agentPreset ?: existing.agentPreset,
                hasConversation = !item.blank,
                parentSessionId = item.parentSessionId ?: existing.parentSessionId,
                origin = item.origin ?: existing.origin,
                cwd = item.cwd ?: existing.cwd
            ) ?: SessionSummary(
                id = item.sessionId,
                title = title,
                lastActivityEpochSeconds = timestamp,
                isRunning = item.running,
                hasUnread = false,
                agentPreset = item.agentPreset,
                hasConversation = !item.blank,
                parentSessionId = item.parentSessionId,
                origin = item.origin,
                cwd = item.cwd
            )
        }
        return state.copy(titleSequences = sequences, sessions = sessions.values
            .filterNot { it.id in state.archivedSessionIds }
            .sortedByDescending(SessionSummary::lastActivityEpochSeconds))
    }

    private val JsonValue?.titleSequence: Int?
        get() = this?.get("asOfSeq")?.doubleValue?.let { value ->
            value.toInt().takeIf { it >= 0 && it.toDouble() == value }
        }

    private val SessionEvent.sessionTitle: String?
        get() = (event.title ?: event.text)?.takeIf(String::isNotBlank)

    private fun applyTitle(
        state: SessionListState, id: String, title: String, seq: Int,
        labels: SessionListLabels, insertedAt: Double
    ): SessionListState {
        if (seq <= (state.titleSequences[id] ?: -1)) return state
        val sessions = upsert(state.sessions, id, title, labels, insertedAt)
            .map { if (it.id == id) it.copy(title = title) else it }
        return state.copy(sessions = sessions, titleSequences = state.titleSequences + (id to seq))
    }

    private fun applyEvent(
        state: SessionListState,
        record: SessionEvent,
        labels: SessionListLabels,
        insertedAtEpochSeconds: Double
    ): SessionListState {
        val event = record.event
        if (event.type == "session/title") {
            return applyTitle(state, record.sessionId, record.sessionTitle ?: return state,
                record.seq, labels, insertedAtEpochSeconds)
        }
        val title = when (event.type) {
            "user/message" -> event.text?.take(28)
            else -> null
        }
        var sessions = upsert(state.sessions, record.sessionId, title, labels, insertedAtEpochSeconds)
        val updatesMetadata = event.type in setOf(
            "user/message", "turn/start", "turn/end", "assistant/message"
        )
        if (!updatesMetadata) return state.copy(sessions = sessions)
        sessions = sessions.map { session ->
            if (session.id != record.sessionId) return@map session
            session.copy(
                lastActivityEpochSeconds = normalizeEpochSeconds(record.time),
                hasConversation = true,
                isRunning = when (event.type) {
                    "turn/start" -> true
                    "turn/end" -> false
                    else -> session.isRunning
                },
                hasUnread = state.selectedSessionId != record.sessionId
            )
        }.sortedByDescending(SessionSummary::lastActivityEpochSeconds)
        return state.copy(sessions = sessions)
    }

    private fun upsert(
        sessions: List<SessionSummary>,
        id: String,
        title: String?,
        labels: SessionListLabels,
        insertedAtEpochSeconds: Double
    ): List<SessionSummary> {
        val index = sessions.indexOfFirst { it.id == id }
        if (index < 0) {
            return listOf(
                SessionSummary(
                    id,
                    title ?: labels.remoteTitle(id),
                    insertedAtEpochSeconds,
                    false,
                    false,
                    hasConversation = false
                )
            ) + sessions
        }
        val existing = sessions[index]
        val canReplace = existing.title == labels.newSessionTitle ||
            existing.title.startsWith(labels.remoteSessionPrefix)
        if (title.isNullOrEmpty() || !canReplace) return sessions
        return sessions.toMutableList().apply { this[index] = existing.copy(title = title) }
    }
}

internal fun normalizeEpochSeconds(value: Double): Double =
    if (value > 10_000_000_000) value / 1_000 else value
