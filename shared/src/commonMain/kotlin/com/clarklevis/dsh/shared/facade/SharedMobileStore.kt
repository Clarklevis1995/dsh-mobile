package com.clarklevis.dsh.shared.facade

import com.clarklevis.dsh.shared.SharedModuleInfo
import com.clarklevis.dsh.shared.domain.ApprovalAction
import com.clarklevis.dsh.shared.domain.ApprovalReducer
import com.clarklevis.dsh.shared.domain.ApprovalState
import com.clarklevis.dsh.shared.domain.QuestionAction
import com.clarklevis.dsh.shared.domain.QuestionReducer
import com.clarklevis.dsh.shared.domain.QuestionState
import com.clarklevis.dsh.shared.domain.SessionListAction
import com.clarklevis.dsh.shared.domain.SessionListReducer
import com.clarklevis.dsh.shared.domain.SessionListState
import com.clarklevis.dsh.shared.domain.SessionSummary
import com.clarklevis.dsh.shared.domain.normalizeEpochSeconds
import com.clarklevis.dsh.shared.projection.ConversationItem
import com.clarklevis.dsh.shared.projection.ConversationProjectionLabels
import com.clarklevis.dsh.shared.projection.ConversationProjector
import com.clarklevis.dsh.shared.protocol.GatewayAgentPreset
import com.clarklevis.dsh.shared.protocol.GatewayApprovalOutcome
import com.clarklevis.dsh.shared.protocol.GatewayContextSnapshot
import com.clarklevis.dsh.shared.protocol.GatewayEvent
import com.clarklevis.dsh.shared.protocol.GatewayGoalSnapshot
import com.clarklevis.dsh.shared.protocol.GatewayHostSnapshot
import com.clarklevis.dsh.shared.protocol.GatewayModelCatalog
import com.clarklevis.dsh.shared.protocol.GatewayModelGroup
import com.clarklevis.dsh.shared.protocol.GatewayModelSelection
import com.clarklevis.dsh.shared.protocol.GatewayPendingApprovalRequest
import com.clarklevis.dsh.shared.protocol.GatewayPendingQuestionRequest
import com.clarklevis.dsh.shared.protocol.GatewayPermissionOption
import com.clarklevis.dsh.shared.protocol.GatewayQuestionAction
import com.clarklevis.dsh.shared.protocol.GatewaySearchItem
import com.clarklevis.dsh.shared.protocol.GatewaySessionPermissions
import com.clarklevis.dsh.shared.protocol.GatewaySessionStatsSnapshot
import com.clarklevis.dsh.shared.protocol.GatewaySessionSummary
import com.clarklevis.dsh.shared.protocol.GatewayTask
import com.clarklevis.dsh.shared.protocol.GatewayWireDecoder
import com.clarklevis.dsh.shared.protocol.GatewayWorkspace
import com.clarklevis.dsh.shared.protocol.JsonValue
import com.clarklevis.dsh.shared.protocol.SessionEvent
import com.clarklevis.dsh.shared.protocol.wireJson
import kotlin.time.Clock
import kotlinx.serialization.json.decodeFromJsonElement

data class SharedMobileSnapshot(
    val sessions: List<SessionSummary> = emptyList(),
    val workspaces: List<GatewayWorkspace> = emptyList(),
    val searchResultSessionIds: List<String> = emptyList(),
    val selectedSessionId: String? = null,
    val conversation: List<ConversationItem> = emptyList(),
    val markdownImages: Map<String, com.clarklevis.dsh.shared.protocol.GatewayImageAttachment> = emptyMap(),
    val activeTurnTiming: SharedTurnTimingSnapshot? = null,
    val pendingQuestions: List<GatewayPendingQuestionRequest> = emptyList(),
    val pendingQuestionCount: Int = 0,
    val pendingApprovals: List<GatewayPendingApprovalRequest> = emptyList(),
    val approvalRequestStatuses: Map<String, SharedApprovalStatusSnapshot> = emptyMap(),
    val approvalCommandPreviews: Map<String, String> = emptyMap(),
    val approvalDetails: Map<String, JsonValue> = emptyMap(),
    val pendingApprovalCount: Int = 0,
    val agentPresets: List<GatewayAgentPreset> = emptyList(),
    val agentPresetDefault: String? = null,
    val permissionDefault: String? = null,
    val permissionDefaultOptions: List<GatewayPermissionOption> = emptyList(),
    val defaultModel: GatewayModelSelection? = null,
    val modelCatalog: GatewayModelCatalog? = null,
    val permissions: GatewaySessionPermissions? = null,
    val contextSnapshot: GatewayContextSnapshot? = null,
    val statsSnapshot: GatewaySessionStatsSnapshot? = null,
    val taskSnapshot: GatewayTaskSnapshot? = null,
    val goalSnapshot: GatewayGoalProjection? = null,
    val hostSnapshot: GatewayHostSnapshot? = null,
    val selectedHistoryHasMore: Boolean = false,
    val selectedHistoryEarliestSequence: Int? = null,
    val selectedHistoryIsLoading: Boolean = false,
    val selectedHistoryError: String? = null,
    val selectedHistoryIsLoadingOlder: Boolean = false,
    val selectedHistoryLoadedEventCount: Int = 0,
    val selectedHistoryTotalEventCount: Int? = null,
    val lastFrameKind: String? = null,
    val lastError: String? = null,
    val archivedSessionIds: Set<String> = emptySet()
)

/** 与 Gateway 的 asOfSeq 对齐；同一会话只接受不早于当前水位的更新。 */
data class GatewayTaskSnapshot(
    val asOfSeq: Long?,
    val tasks: List<GatewayTask>?
)

data class GatewayGoalProjection(
    val asOfSeq: Long?,
    val goal: GatewayGoalSnapshot?
)

data class SharedMobileApprovalSubmission(
    val snapshot: SharedMobileSnapshot,
    val effect: SharedApprovalEffect? = null
)

/**
 * Android 与 SwiftUI 的粗粒度共享业务入口。
 *
 * 平台层负责网络、持久化与线程切换；调用方必须在自己的串行 UI/store
 * 上下文中提交 intent。该类只做 wire decode、Reducer 和纯投影。
 */
class SharedMobileStore(
    private val nowEpochSeconds: () -> Double = {
        Clock.System.now().toEpochMilliseconds().toDouble() / 1_000.0
    }
) {
    private var sessionListState = SessionListState()
    private var sessionCatalogInitialized = false
    private var workspaceCatalogInitialized = false
    private var archiveCatalogInitialized = false
    private var offlineSelectionChanged = false
    private var questionState = QuestionState()
    private var approvalState = ApprovalState()
    private val eventsBySession = mutableMapOf<String, List<SessionEvent>>()
    private var workspaces = emptyList<GatewayWorkspace>()
    private var searchResultSessionIds = emptyList<String>()
    private var agentPresets = emptyList<GatewayAgentPreset>()
    private var agentPresetDefault: String? = null
    private var permissionDefault: String? = null
    private var permissionDefaultOptions = emptyList<GatewayPermissionOption>()
    private var defaultModel: GatewayModelSelection? = null
    private var modelCatalog: GatewayModelCatalog? = null
    private var permissions: GatewaySessionPermissions? = null
    private var contextSnapshot: GatewayContextSnapshot? = null
    private var statsSnapshot: GatewaySessionStatsSnapshot? = null
    private val tasksBySession = mutableMapOf<String, GatewayTaskSnapshot>()
    private val goalsBySession = mutableMapOf<String, GatewayGoalProjection>()
    private var hostSnapshot: GatewayHostSnapshot? = null
    private var lastFrameKind: String? = null
    private var lastError: String? = null

    fun snapshot(): SharedMobileSnapshot = makeSnapshot()

    /** 仅导航元数据；不导出正文、网络水位、审批或临时请求状态。 */
    fun exportOfflineCatalog(selectedWorkspaceId: String?): String = runCatching {
        val sessions = sessionListState.sessions.map {
            SharedSessionSummarySnapshot(
                it.id,
                it.title,
                it.lastActivityEpochSeconds,
                it.isRunning,
                it.hasUnread,
                it.agentPreset,
                it.hasConversation,
                it.parentSessionId,
                it.origin
            )
        }
        SharedOfflineCatalogCodec().encode(
            SharedOfflineCatalog(
                sessionList = SharedSessionListSnapshot(
                    sessions,
                    sessionListState.archivedSessionIds.sorted(),
                    sessionListState.selectedSessionId
                ),
                workspaces = workspaces,
                selectedWorkspaceId = selectedWorkspaceId
            )
        )
    }.getOrDefault("")

    /** 平台异步恢复完成时复核，复用共享层严格的权威目录判定。 */
    fun canRestoreOfflineCatalog(): Boolean = canRestoreOfflineSessions() || canRestoreOfflineWorkspaces() || !archiveCatalogInitialized
    fun canRestoreOfflineSessions(): Boolean = !sessionCatalogInitialized
    fun canRestoreOfflineWorkspaces(): Boolean = !workspaceCatalogInitialized
    fun canRestoreOfflineSelection(): Boolean = !offlineSelectionChanged && canRestoreOfflineSessions()

    /** 分组件补齐目录；新权威会话/工作区和用户选择各自胜过迟到的磁盘恢复。 */
    fun restoreOfflineCatalog(catalogJson: String): SharedMobileSnapshot {
        if (!canRestoreOfflineCatalog()) return makeSnapshot()
        val catalog = runCatching { SharedOfflineCatalogCodec().decode(catalogJson) }.getOrNull() ?: return makeSnapshot()
        if (canRestoreOfflineSessions()) {
            val list = catalog.sessionList
            sessionListState = SessionListState(
                sessions = list.sessions.map {
                    SessionSummary(
                        it.id,
                        it.title,
                        it.lastActivityEpochSeconds,
                        it.isRunning,
                        it.hasUnread,
                        it.agentPreset,
                        it.hasConversation,
                        it.parentSessionId,
                        it.origin
                    )
                },
                archivedSessionIds = if (archiveCatalogInitialized) {
                    sessionListState.archivedSessionIds
                } else {
                    list.archivedSessionIds.toSet()
                },
                selectedSessionId = if (offlineSelectionChanged) sessionListState.selectedSessionId else list.selectedSessionId
            )
            sessionCatalogInitialized = true
        }
        if (canRestoreOfflineWorkspaces()) {
            workspaces = catalog.workspaces
            workspaceCatalogInitialized = true
        }
        if (!archiveCatalogInitialized) {
            sessionListState = sessionListState.copy(archivedSessionIds = catalog.sessionList.archivedSessionIds.toSet())
            archiveCatalogInitialized = true
        }
        return makeSnapshot()
    }

    fun selectSession(sessionId: String?): SharedMobileSnapshot {
        offlineSelectionChanged = true
        sessionListState = SessionListReducer.reduce(sessionListState, SessionListAction.Select(sessionId))
        sessionId?.let {
            sessionListState = SessionListReducer.reduce(sessionListState, SessionListAction.MarkRead(it))
        }
        return makeSnapshot()
    }

    fun reconcileHistory(
        sessionId: String, records: List<SessionEvent>, projections: JsonValue? = null,
        reconcileRunning: Boolean = true
    ): SharedMobileSnapshot {
        sessionListState = SessionListReducer.reduce(
            sessionListState, SessionListAction.HistoryReceived(sessionId, records, projections, reconcileRunning)
        )
        return makeSnapshot()
    }

    fun submitApprovalDecision(
        rpcId: String,
        outcome: String,
        isConnected: Boolean
    ): SharedMobileApprovalSubmission {
        val request = approvalState.pendingRequests.firstOrNull { it.rpcId == rpcId }
            ?: return SharedMobileApprovalSubmission(makeSnapshot())
        val current = approvalState.requestStatuses[rpcId]
        if (current is com.clarklevis.dsh.shared.domain.ApprovalRequestStatus.Submitting ||
            current is com.clarklevis.dsh.shared.domain.ApprovalRequestStatus.Accepted) {
            return SharedMobileApprovalSubmission(makeSnapshot())
        }
        val parsed = outcome.toMobileApprovalOutcome()
            ?: return SharedMobileApprovalSubmission(makeSnapshot())
        approvalState = ApprovalReducer.reduce(
            approvalState,
            ApprovalAction.Submit(request, parsed, isConnected)
        )
        val effect = if (
            approvalState.requestStatuses[rpcId] is
                com.clarklevis.dsh.shared.domain.ApprovalRequestStatus.Submitting
        ) {
            SharedApprovalEffect(
                action = "respond",
                rpcId = request.rpcId,
                sessionId = request.sessionId,
                approvalId = request.approvalId,
                outcome = outcome
            )
        } else null
        return SharedMobileApprovalSubmission(makeSnapshot(), effect)
    }

    fun approvalRequestFailed(rpcId: String, message: String?): SharedMobileSnapshot {
        approvalState = ApprovalReducer.reduce(
            approvalState,
            ApprovalAction.RequestFailed(rpcId, message)
        )
        return makeSnapshot()
    }

    fun approvalSessionRequestsFailed(sessionId: String, message: String?): SharedMobileSnapshot {
        approvalState = ApprovalReducer.reduce(
            approvalState,
            ApprovalAction.SessionRequestsFailed(sessionId, message)
        )
        return makeSnapshot()
    }

    fun acceptFrame(json: String): SharedMobileSnapshot {
        try {
            val frame = GatewayWireDecoder.decode(json)
            lastFrameKind = frame.kind
            lastError = null
            when (frame.kind) {
                "projection-baseline" -> {
                    tasksBySession.clear()
                    goalsBySession.clear()
                    frame.projections?.objectValue.orEmpty().forEach { (id, projection) ->
                        installTaskGoalProjection(id, projection)
                    }
                }
                "session-snapshot" -> frame.sessionId?.let { id ->
                    sessionCatalogInitialized = true
                    installTaskGoalProjection(id, frame.projections)
                    sessionListState = SessionListReducer.reduce(
                        sessionListState,
                        SessionListAction.HistoryReceived(id, frame.events.orEmpty().map { it.normalized(id) },
                            frame.projections, reconcileRunning = frame.assistantStream?.get("activeAttempt")?.objectValue == null)
                    )
                }
                "session-archives", "session-archived" -> frame.archivedSessionIds?.let { ids ->
                    archiveCatalogInitialized = true
                    sessionListState = SessionListReducer.reduce(
                        sessionListState, SessionListAction.SetArchivedSessionIds(ids.toSet())
                    )
                }
                "session-title-changed", "session-renamed" -> {
                    val id = frame.sessionId
                    val title = frame.title
                    val seq = frame.seq
                    if (!id.isNullOrBlank() && !title.isNullOrBlank() && seq != null) {
                        sessionCatalogInitialized = true
                        sessionListState = SessionListReducer.reduce(
                            sessionListState,
                            SessionListAction.EventReceived(
                                SessionEvent(id, seq, frame.time ?: 0.0, GatewayEvent(type = "session/title", text = title)),
                                nowEpochSeconds()
                            )
                        )
                    }
                }
                "sessions" -> frame.items?.let { items ->
                    // 完整列表必须整体有效；缺失/null/坏条目不能冒充权威空列表。
                    val sessions = items.map { item ->
                        wireJson.decodeFromJsonElement(GatewaySessionSummary.serializer(), item.toJsonElement())
                    }
                    require(sessions.all { it.sessionId.isNotBlank() })
                    sessionListState = SessionListReducer.reduce(
                        sessionListState,
                        SessionListAction.RemoteSessionsReceived(sessions)
                    )
                    sessionCatalogInitialized = true
                }
                "sent" -> frame.sessionId?.takeIf(String::isNotBlank)?.let { sessionId ->
                    sessionCatalogInitialized = true
                    sessionListState = SessionListReducer.reduce(
                        sessionListState,
                        SessionListAction.MessageSent(
                            sessionId = sessionId,
                            agentPreset = frame.agentPreset,
                            insertedAtEpochSeconds = frame.time
                                ?.let(::normalizeEpochSeconds)
                                ?: nowEpochSeconds()
                        )
                    )
                }
                "workspaces" -> frame.items?.let { items ->
                    val incoming = items.map { item ->
                        wireJson.decodeFromJsonElement(GatewayWorkspace.serializer(), item.toJsonElement())
                    }
                    require(incoming.all { it.workspaceId.isNotBlank() })
                    frame.archivedSessionIds?.let { ids ->
                        archiveCatalogInitialized = true
                        sessionListState = SessionListReducer.reduce(
                            sessionListState,
                            SessionListAction.SetArchivedSessionIds(ids.toSet())
                        )
                    }
                    workspaces = incoming
                    workspaceCatalogInitialized = true
                }
                "search" -> {
                    searchResultSessionIds = frame.items.orEmpty().mapNotNull { item ->
                        runCatching {
                            wireJson.decodeFromJsonElement(GatewaySearchItem.serializer(), item.toJsonElement())
                        }.getOrNull()?.sessionId
                    }
                }
                "agent-presets" -> {
                    agentPresets = frame.presets.orEmpty()
                    agentPresetDefault = frame.agentPresetDefault
                        ?: agentPresets.firstOrNull { it.isDefault }?.id
                }
                "defaults" -> {
                    agentPresetDefault = frame.agentPresetDefault ?: agentPresetDefault
                    permissionDefault = frame.permissionDefault ?: permissionDefault
                    permissionDefaultOptions = frame.permissionDefaultOptions.orEmpty()
                }
                "set-default" -> if (frame.applied != false) {
                    when (frame.target) {
                        "agent-preset" -> agentPresetDefault = frame.value?.stringValue ?: agentPresetDefault
                        "permission" -> permissionDefault = frame.value?.stringValue ?: permissionDefault
                    }
                }
                "default-model", "save-default-model" -> {
                    defaultModel = frame.current ?: frame.selection ?: frame.saved ?: defaultModel
                }
                "models" -> modelCatalog = GatewayModelCatalog(
                    current = frame.current,
                    routable = frame.routable != false,
                    groups = frame.groups.orEmpty().mapNotNull { group ->
                        runCatching {
                            wireJson.decodeFromJsonElement(
                                GatewayModelGroup.serializer(),
                                group.toJsonElement()
                            )
                        }.getOrNull()
                    }
                )
                "permission-options", "permission" -> {
                    permissions = frame.sessionPermissions ?: permissions
                }
                "context-usage" -> contextSnapshot = GatewayContextSnapshot(
                    asOfSeq = frame.asOfSeq,
                    tokenUsage = frame.tokenUsage,
                    pressure = frame.contextPressure
                )
                "session-stats" -> statsSnapshot = GatewaySessionStatsSnapshot(
                    asOfSeq = frame.asOfSeq,
                    stats = frame.sessionStats,
                    tokenUsage = frame.tokenUsage?.let { usage ->
                        com.clarklevis.dsh.shared.protocol.GatewaySessionTokenUsage(usage.totals)
                    },
                    contextPressure = frame.contextPressure
                )
                "tasks", "tasks-updated" -> frame.sessionId?.takeIf(String::isNotBlank)?.let { sessionId ->
                    val candidate = GatewayTaskSnapshot(frame.asOfSeq, frame.todos)
                    val existing = tasksBySession[sessionId]
                    if (existing == null || projectionIsNotOlder(candidate.asOfSeq, existing.asOfSeq)) {
                        tasksBySession[sessionId] = candidate
                    }
                }
                "goal", "goal-updated" -> frame.sessionId?.takeIf(String::isNotBlank)?.let { sessionId ->
                    val candidate = GatewayGoalProjection(frame.asOfSeq, frame.goal)
                    val existing = goalsBySession[sessionId]
                    if (existing == null || projectionIsNotOlder(candidate.asOfSeq, existing.asOfSeq)) {
                        goalsBySession[sessionId] = candidate
                    }
                }
                "host" -> hostSnapshot = GatewayHostSnapshot(
                    version = frame.version,
                    dshVersion = frame.dshVersion,
                    cwd = frame.cwd,
                    provider = frame.provider,
                    model = frame.model,
                    attachedSessions = frame.attachedSessions,
                    canOpenPath = frame.canOpenPath
                )
                "event" -> {
                    val event = frame.event
                    val sessionId = frame.sessionId
                    val sequence = frame.seq
                    val time = frame.time
                    if (event != null && sessionId != null && sequence != null && time != null) {
                        acceptEvent(SessionEvent(sessionId, sequence, time, event))
                    }
                }
                "history" -> {
                    val sessionId = frame.sessionId ?: sessionListState.selectedSessionId
                    if (sessionId != null) {
                        sessionCatalogInitialized = true
                        val normalized = frame.events.orEmpty().map { it.normalized(sessionId) }
                        eventsBySession[sessionId] = normalized
                        val insertedAtEpochSeconds = normalized
                            .maxOfOrNull { normalizeEpochSeconds(it.time) }
                            ?: frame.time?.let(::normalizeEpochSeconds)
                            ?: nowEpochSeconds()
                        sessionListState = SessionListReducer.reduce(
                            sessionListState,
                            SessionListAction.KnownSessionAdded(
                                sessionId,
                                insertedAtEpochSeconds,
                                hasConversation = normalized.any {
                                    it.event.type in setOf("user/message", "assistant/message", "turn/start", "turn/end")
                                }
                            )
                        )
                        sessionListState = SessionListReducer.reduce(
                            sessionListState,
                            SessionListAction.HistoryReceived(sessionId, normalized, frame.projections, reconcileRunning = false)
                        )
                    }
                }
                "question-requested" -> {
                    val rpcId = frame.rpcId
                    val sessionId = frame.sessionId
                    val questions = frame.questions
                    if (rpcId != null && sessionId != null && !questions.isNullOrEmpty()) {
                        questionState = QuestionReducer.reduce(
                            questionState,
                            QuestionAction.RequestReceived(
                                GatewayPendingQuestionRequest(rpcId, sessionId, questions, frame.replay == true)
                            )
                        )
                    }
                }
                "question-response" -> {
                    val rpcId = frame.rpcId
                    val action = when (frame.action) {
                        "answer" -> GatewayQuestionAction.ANSWER
                        "cancel" -> GatewayQuestionAction.CANCEL
                        else -> null
                    }
                    if (rpcId != null && action != null && frame.accepted != null) {
                        questionState = QuestionReducer.reduce(
                            questionState,
                            QuestionAction.ResponseReceived(rpcId, action, frame.accepted, frame.reason)
                        )
                    }
                }
                "question-resolved" -> frame.rpcId?.let { rpcId ->
                    questionState = QuestionReducer.reduce(questionState, QuestionAction.Resolved(rpcId))
                }
                "approval-requested" -> {
                    val rpcId = frame.rpcId
                    val sessionId = frame.sessionId
                    val approvalId = frame.approvalId
                    val toolName = frame.toolName
                    if (!rpcId.isNullOrBlank() && !sessionId.isNullOrBlank() &&
                        !approvalId.isNullOrBlank() && !toolName.isNullOrBlank()) {
                        approvalState = ApprovalReducer.reduce(
                            approvalState,
                            ApprovalAction.RequestReceived(GatewayPendingApprovalRequest(
                                rpcId = rpcId,
                                sessionId = sessionId,
                                approvalId = approvalId,
                                toolName = toolName,
                                callId = frame.callId,
                                reason = frame.reason,
                                displayReason = frame.displayReason,
                                replay = frame.replay == true
                            ))
                        )
                    }
                }
                "approval-response" -> {
                    val rpcId = frame.rpcId
                    val outcome = frame.outcome?.toMobileApprovalOutcome()
                    if (rpcId != null && outcome != null && frame.accepted != null) {
                        approvalState = ApprovalReducer.reduce(
                            approvalState,
                            ApprovalAction.ResponseReceived(rpcId, outcome, frame.accepted, frame.reason)
                        )
                    }
                }
                "approval-resolved" -> frame.rpcId?.let { rpcId ->
                    approvalState = ApprovalReducer.reduce(approvalState, ApprovalAction.Resolved(rpcId))
                }
            }
        } catch (error: Throwable) {
            lastError = error.message ?: error::class.simpleName ?: "decode-error"
        }
        return makeSnapshot()
    }

    private fun installTaskGoalProjection(sessionId: String, projection: JsonValue?) {
        val seq = projection?.get("asOfSeq")?.doubleValue?.toLong()
        val values = projection?.get("values")
        val todos = values?.get("todos")?.arrayValue?.mapNotNull {
            runCatching { wireJson.decodeFromJsonElement(GatewayTask.serializer(), it.toJsonElement()) }.getOrNull()
        }
        val goal = values?.get("goal")?.let {
            runCatching { wireJson.decodeFromJsonElement(GatewayGoalSnapshot.serializer(), it.toJsonElement()) }.getOrNull()
        }
        tasksBySession[sessionId] = GatewayTaskSnapshot(seq, todos)
        goalsBySession[sessionId] = GatewayGoalProjection(seq, goal)
    }

    fun loadManualTestFixture(): SharedMobileSnapshot {
        reset()
        acceptFrame("""{"kind":"sessions","items":[{"sessionId":"android-demo","updatedAt":1786937352000,"running":true,"blank":false,"cwd":"/tmp/kmp-demo","agentPreset":"standard"}]}""")
        selectSession("android-demo")
        acceptFrame("""{"kind":"event","sessionId":"android-demo","seq":1,"time":1786937352,"event":{"type":"user/message","source":"user","text":"Verify that Android uses the shared reducer"}}""")
        acceptFrame("""{"sessionId":"android-demo","seq":2,"time":1786937353,"event":{"type":"assistant/chunk","turn":1,"step":1,"chunkType":"text-delta","text":"Shared protocol decoding, "}}""")
        acceptFrame("""{"sessionId":"android-demo","seq":3,"time":1786937354,"event":{"type":"assistant/chunk","turn":1,"step":1,"chunkType":"text-delta","text":"reducer, and projection are connected."}}""")
        acceptFrame("""{"kind":"question-requested","rpcId":"android-question","sessionId":"android-demo","replay":false,"questions":[{"id":"result","question":"Did the manual test pass?","options":[{"label":"Pass"},{"label":"Needs fix"}]}]}""")
        return makeSnapshot()
    }

    /** 仅释放可重建的聊天投影；保留会话列表、问题、审批和待处理业务。 */
    fun retainCachedSessions(sessionIds: List<String>): List<String> {
        val keep = sessionIds.toSet() + listOfNotNull(sessionListState.selectedSessionId)
        val removed = eventsBySession.keys.filter { it !in keep }
        removed.forEach(eventsBySession::remove)
        return removed
    }

    fun reset(): SharedMobileSnapshot {
        sessionCatalogInitialized = false
        workspaceCatalogInitialized = false
        archiveCatalogInitialized = false
        offlineSelectionChanged = false
        sessionListState = SessionListState()
        questionState = QuestionState()
        approvalState = ApprovalState()
        eventsBySession.clear()
        workspaces = emptyList()
        searchResultSessionIds = emptyList()
        agentPresets = emptyList()
        agentPresetDefault = null
        permissionDefault = null
        permissionDefaultOptions = emptyList()
        defaultModel = null
        modelCatalog = null
        permissions = null
        contextSnapshot = null
        statsSnapshot = null
        tasksBySession.clear()
        goalsBySession.clear()
        hostSnapshot = null
        lastFrameKind = null
        lastError = null
        return makeSnapshot()
    }

    private fun acceptEvent(record: SessionEvent) {
        sessionCatalogInitialized = true
        sessionListState = SessionListReducer.reduce(
            sessionListState,
            SessionListAction.EventReceived(record, normalizeEpochSeconds(record.time))
        )
        val existing = eventsBySession[record.sessionId].orEmpty()
        val records = existing.associateBy(SessionEvent::seq).toMutableMap().apply { put(record.seq, record) }
        eventsBySession[record.sessionId] = records.values.sortedBy(SessionEvent::seq)
    }

    private fun makeSnapshot(): SharedMobileSnapshot {
        val selected = sessionListState.selectedSessionId
        return SharedMobileSnapshot(
            sessions = sessionListState.sessions.filterNot { it.id in sessionListState.archivedSessionIds },
            archivedSessionIds = sessionListState.archivedSessionIds,
            workspaces = workspaces,
            searchResultSessionIds = searchResultSessionIds,
            selectedSessionId = selected,
            conversation = selected?.let { ConversationProjector.make(eventsBySession[it].orEmpty()) }.orEmpty(),
            pendingQuestions = questionState.pendingRequests,
            pendingQuestionCount = questionState.pendingRequests.size,
            pendingApprovals = approvalState.pendingRequests,
            approvalRequestStatuses = approvalState.requestStatuses.mapValues { (_, status) ->
                status.toSharedApprovalStatusSnapshot()
            },
            approvalCommandPreviews = approvalState.pendingRequests.mapNotNull { request ->
                request.commandPreview()?.let { request.rpcId to it }
            }.toMap(),
            approvalDetails = approvalState.pendingRequests.mapNotNull { request ->
                request.approvalArguments()?.let { request.rpcId to it }
            }.toMap(),
            pendingApprovalCount = approvalState.pendingRequests.size,
            agentPresets = agentPresets,
            agentPresetDefault = agentPresetDefault,
            permissionDefault = permissionDefault,
            permissionDefaultOptions = permissionDefaultOptions,
            defaultModel = defaultModel,
            modelCatalog = modelCatalog,
            permissions = permissions,
            contextSnapshot = contextSnapshot,
            statsSnapshot = statsSnapshot,
            taskSnapshot = selected?.let(tasksBySession::get),
            goalSnapshot = selected?.let(goalsBySession::get),
            hostSnapshot = hostSnapshot,
            lastFrameKind = lastFrameKind,
            lastError = lastError
        )
    }

    private fun projectionIsNotOlder(candidate: Long?, current: Long?): Boolean = when {
        candidate == null || current == null -> true
        else -> candidate >= current
    }

    private fun GatewayPendingApprovalRequest.commandPreview(): String? {
        val arguments = approvalArguments() ?: return null
        return arguments["cmd"]?.stringValue
            ?: arguments["command"]?.stringValue
    }

    private fun GatewayPendingApprovalRequest.approvalArguments(): JsonValue? {
        val targetCallId = callId ?: return null
        return eventsBySession[sessionId]
            ?.lastOrNull { it.event.callId == targetCallId }
            ?.event
            ?.arguments
            ?.normalizedJsonValue()
    }
}

private fun String.toMobileApprovalOutcome(): GatewayApprovalOutcome? = when (this) {
    "allowed-once" -> GatewayApprovalOutcome.ALLOWED_ONCE
    "rejected" -> GatewayApprovalOutcome.REJECTED
    else -> null
}

/** Swift/Objective-C 友好的稳定门面，避免平台 UI 直接依赖内部 Reducer。 */
class SharedMobileFacade {
    fun moduleSummary(): String = SharedModuleInfo.summary()

    fun decodeFrameKind(json: String): String? =
        runCatching { GatewayWireDecoder.decode(json).kind }.getOrNull()

    fun validateConversationPatch(patchJson: String): Boolean =
        SharedConversationPatchGuard.validate(patchJson)

    fun makeStore(): SharedMobileStore = SharedMobileStore()

    fun makeSessionListStore(
        newSessionTitle: String,
        remoteSessionPrefix: String,
        blankSessionPrefix: String
    ): SharedSessionListStore = SharedSessionListStore(
        newSessionTitle = newSessionTitle,
        remoteSessionPrefix = remoteSessionPrefix,
        blankSessionPrefix = blankSessionPrefix
    )

    fun makeQuestionStore(): SharedQuestionStore = SharedQuestionStore()

    fun makeApprovalStore(): SharedApprovalStore = SharedApprovalStore()

    fun makeSessionControlStore(): SharedSessionControlStore = SharedSessionControlStore()

    fun makeTrajectoryStore(): SharedTrajectoryStore = SharedTrajectoryStore()

    fun makeHistoryStore(): SharedHistoryStore = SharedHistoryStore()

    fun makeWorkspaceFileStore(): SharedWorkspaceFileStore = SharedWorkspaceFileStore()

    fun makeConversationStore(
        userMessage: String,
        context: String,
        streamingAssistant: String,
        streamingReasoning: String,
        finalAssistant: String,
        finalReasoning: String,
        assemblingTool: String,
        toolResultDone: String,
        toolResultFailed: String,
        commandRunning: String,
        commandCompacting: String,
        commandCompleted: String,
        commandFailed: String,
        compactedHistory: String,
        interrupted: String = "Generation interrupted",
        modelAttemptFailed: String = "Model request failed",
        modelRetrying: String = "Retrying model request",
        modelRetried: String = "Model request retried",
        generationFailed: String = "Generation failed",
        generationCancelled: String = "Generation cancelled",
        outputTruncated: String = "Output truncated; showing the beginning and end"
    ): SharedConversationStore = SharedConversationStore(
        ConversationProjectionLabels(
            userMessage = userMessage,
            context = context,
            streamingAssistant = streamingAssistant,
            streamingReasoning = streamingReasoning,
            finalAssistant = finalAssistant,
            finalReasoning = finalReasoning,
            assemblingTool = assemblingTool,
            toolResultDone = toolResultDone,
            toolResultFailed = toolResultFailed,
            commandRunning = commandRunning,
            commandCompacting = commandCompacting,
            commandCompleted = commandCompleted,
            commandFailed = commandFailed,
            compactedHistory = compactedHistory,
            interrupted = interrupted,
            modelAttemptFailed = modelAttemptFailed,
            modelRetrying = modelRetrying,
            modelRetried = modelRetried,
            generationFailed = generationFailed,
            generationCancelled = generationCancelled,
            outputTruncated = outputTruncated
        )
    )

}
