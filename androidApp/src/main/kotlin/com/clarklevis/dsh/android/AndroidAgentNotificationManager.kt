package com.clarklevis.dsh.android

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.clarklevis.dsh.shared.facade.BotNotification
import com.clarklevis.dsh.shared.facade.SharedMobileSnapshot
import com.clarklevis.dsh.shared.gateway.GatewayProfile
import com.clarklevis.dsh.shared.projection.AgentNotificationPolicy
import com.clarklevis.dsh.shared.projection.LocalAlertAction
import com.clarklevis.dsh.shared.protocol.GatewayFrame
import org.json.JSONArray
import java.net.URI
import java.net.URLDecoder

internal const val EXTRA_NOTIFICATION_GATEWAY_ID = "com.clarklevis.dsh.android.notification.GATEWAY_ID"
internal const val EXTRA_NOTIFICATION_BOT = "com.clarklevis.dsh.android.notification.BOT"
internal const val EXTRA_NOTIFICATION_SESSION_ID = "com.clarklevis.dsh.android.notification.SESSION_ID"

internal data class AndroidNotificationSessionRoute(
    val gatewayId: String,
    val sessionId: String,
    val isBot: Boolean = false,
) {
    companion object {
        /**
         * 与 iOS 相同的会话链接：`dshmobile://session?gatewayId=<网关身份>&id=<会话>`。
         * 旧参数 `gateway=<本机主机 ID>` 优先，仍只允许打开当前主机；无效时不回退到网关身份。
         */
        fun parseDeepLink(link: String, profiles: List<GatewayProfile>, activeLocalId: String?): AndroidNotificationSessionRoute? {
            val uri = runCatching { URI(link) }.getOrNull() ?: return null
            if (uri.scheme != "dshmobile" || uri.host != "session") return null
            val query = uri.rawQuery.orEmpty().split('&').mapNotNull { pair ->
                val name = pair.substringBefore('=')
                if (name.isEmpty() || '=' !in pair) return@mapNotNull null
                // 只做百分号解码；与 iOS URLComponents 一致，'+' 不当作空格。
                val value = runCatching { URLDecoder.decode(pair.substringAfter('=').replace("+", "%2B"), "UTF-8") }
                    .getOrNull() ?: return@mapNotNull null
                name to value
            }
            fun first(name: String) = query.firstOrNull { it.first == name }?.second
            val sessionId = first("id")?.takeIf(String::isNotBlank) ?: return null
            val localGateway = query.firstOrNull { it.first == "gateway" }
            val localId = if (localGateway != null) {
                localGateway.second.takeIf { it == activeLocalId } ?: return null
            } else {
                val identity = first("gatewayId")?.takeIf(String::isNotBlank) ?: return null
                profiles.firstOrNull { it.gatewayId.equals(identity, ignoreCase = true) }?.localId ?: return null
            }
            return AndroidNotificationSessionRoute(localId, sessionId)
        }
    }
}

/** 复用实时请求的通知入口，后台切换时只补发仍需用户处理的请求。 */
internal fun pendingAgentNotificationFrames(snapshot: SharedMobileSnapshot): List<GatewayFrame> =
    snapshot.pendingApprovals
        .filter {
            snapshot.approvalRequestStatuses[it.rpcId]?.kind !in setOf("submitting", "accepted")
        }.map {
            GatewayFrame(kind = "approval-requested", rpcId = it.rpcId, sessionId = it.sessionId)
        } +
        snapshot.pendingQuestions.map {
            GatewayFrame(kind = "question-requested", rpcId = it.rpcId, sessionId = it.sessionId)
        }

internal const val NOTIFICATION_PREFERENCES = "agent_user_notifications"

internal class LocalNotificationSettings(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences(NOTIFICATION_PREFERENCES, Context.MODE_PRIVATE)
    var allSessions: Boolean
        get() = preferences.getBoolean(AgentNotificationPolicy.allSessionsKey, AgentNotificationPolicy.defaultAllSessions)
        set(value) { preferences.edit().putBoolean(AgentNotificationPolicy.allSessionsKey, value).apply() }
    var masterEnabled: Boolean
        get() = preferences.getBoolean(AgentNotificationPolicy.masterKey, true)
        set(value) { preferences.edit().putBoolean(AgentNotificationPolicy.masterKey, value).apply() }
    var enabled: Boolean
        get() = preferences.getBoolean(AgentNotificationPolicy.preferenceKey, AgentNotificationPolicy.defaultEnabled)
        set(value) { preferences.edit().putBoolean(AgentNotificationPolicy.preferenceKey, value).apply() }
}

/** 用户选择、审批和执行结果使用提醒渠道；保活服务的常驻通知不承担提醒职责。 */
internal class AndroidAgentNotificationManager(
    context: Context,
    private val isInForeground: () -> Boolean = {
        (context.applicationContext as? DshAndroidApplication)?.isInForeground == true
    },
) {
    private val appContext = context.applicationContext
    private val manager = NotificationManagerCompat.from(appContext)
    private val localNotifications = LocalNotificationSettings(appContext)
    private val preferences = appContext.getSharedPreferences(NOTIFICATION_PREFERENCES, Context.MODE_PRIVATE)
    private val history =
        AgentNotificationHistory(
            runCatching {
                val saved = JSONArray(preferences.getString(RECENT_IDENTIFIERS_KEY, "[]"))
                (0 until saved.length()).map { saved.optString(it) }
            }.getOrDefault(emptyList()),
        )

    init {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            appContext.getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    appContext.getString(R.string.agent_alert_notification_channel),
                    NotificationManager.IMPORTANCE_HIGH,
                ).apply {
                    description = appContext.getString(R.string.agent_alert_notification_channel_description)
                },
            )
        }
    }

    fun notifyApprovalRequired(
        gatewayId: String,
        requestId: String,
        sessionId: String,
        sessionTitle: String,
        detail: String?,
        selectedSessionId: String? = null,
    ) {
        if (!AgentNotificationPolicy.includesSession(localNotifications.allSessions, selectedSessionId, sessionId)) return
        val body =
            detail?.trim()?.takeIf(String::isNotEmpty)?.let {
                appContext.getString(R.string.agent_approval_notification_detail, sessionTitle, it)
            } ?: appContext.getString(R.string.agent_approval_notification_generic, sessionTitle)
        notifyOnce(
            identifier = "approval:$gatewayId:$requestId",
            gatewayId = gatewayId,
            sessionId = sessionId,
            title = appContext.getString(R.string.agent_approval_notification_title),
            body = body,
            requiresResponse = true,
        )
    }

    fun notifyExecutionEnded(
        gatewayId: String,
        sessionId: String,
        eventId: String,
        sessionTitle: String,
        failed: Boolean,
        selectedSessionId: String? = null,
    ) {
        if (!AgentNotificationPolicy.includesSession(localNotifications.allSessions, selectedSessionId, sessionId)) return
        notifyOnce(
            identifier = "execution-ended:$gatewayId:$sessionId:$eventId",
            gatewayId = gatewayId,
            sessionId = sessionId,
            title =
                appContext.getString(
                    if (failed) {
                        R.string.agent_execution_failed_notification_title
                    } else {
                        R.string.agent_execution_completed_notification_title
                    },
                ),
            body =
                appContext.getString(
                    if (failed) {
                        R.string.agent_execution_failed_notification_body
                    } else {
                        R.string.agent_execution_completed_notification_body
                    },
                    sessionTitle,
                ),
        )
    }

    fun notifyQuestionRequired(
        gatewayId: String,
        requestId: String,
        sessionId: String,
        sessionTitle: String,
        prompt: String?,
        selectedSessionId: String? = null,
    ) {
        if (!AgentNotificationPolicy.includesSession(localNotifications.allSessions, selectedSessionId, sessionId)) return
        val body =
            prompt?.trim()?.takeIf(String::isNotEmpty)?.let {
                appContext.getString(R.string.agent_question_notification_detail, sessionTitle, it)
            } ?: appContext.getString(R.string.agent_question_notification_generic, sessionTitle)
        notifyOnce(
            identifier = "question:$gatewayId:$requestId",
            gatewayId = gatewayId,
            sessionId = sessionId,
            title = appContext.getString(R.string.agent_question_notification_title),
            body = body,
            requiresResponse = true,
        )
    }

    fun notifyBot(gatewayId: String, event: BotNotification) {
        val name = event.chatName.ifBlank { "DS Bot" }
        val title = when (event.kind) {
            "approval" -> R.string.agent_approval_notification_title
            "question", "view" -> R.string.agent_question_notification_title
            "done" -> R.string.agent_execution_completed_notification_title
            else -> R.string.bot_message_notification_title
        }
        notifyOnce(
            identifier = "bot:$gatewayId:${event.id}",
            gatewayId = gatewayId,
            sessionId = event.chatId,
            title = appContext.getString(title),
            body = if (event.text.isEmpty()) name else appContext.getString(R.string.agent_question_notification_detail, name, event.text),
            requiresResponse = event.requiresResponse,
            isBot = true,
        )
    }

    // 投递入口显式接收路由与文案；前台、权限和去重检查使用提前返回。
    @Suppress("LongParameterList", "ReturnCount")
    @Synchronized
    private fun notifyOnce(
        identifier: String,
        gatewayId: String,
        sessionId: String,
        title: String,
        body: String,
        requiresResponse: Boolean = false,
        isBot: Boolean = false,
    ) {
        if (history.contains(identifier)) return
        val enabled = localNotifications.masterEnabled && localNotifications.enabled
        when (AgentNotificationPolicy.localAction(enabled, !isInForeground(), requiresResponse)) {
            LocalAlertAction.SKIP -> return
            LocalAlertAction.MARK_READ -> return rememberIdentifier(identifier)
            LocalAlertAction.NOTIFY -> Unit
        }
        if (!manager.areNotificationsEnabled()) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(appContext, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }

        val openIntent =
            PendingIntent.getActivity(
                appContext,
                identifier.hashCode(),
                Intent(appContext, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                    putExtra(EXTRA_NOTIFICATION_GATEWAY_ID, gatewayId)
                    putExtra(EXTRA_NOTIFICATION_SESSION_ID, sessionId)
                    if (isBot) putExtra(EXTRA_NOTIFICATION_BOT, true)
                },
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        val notification =
            NotificationCompat
                .Builder(appContext, CHANNEL_ID)
                .setSmallIcon(R.drawable.dsh_orca_mark)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                .setContentIntent(openIntent)
                .setAutoCancel(true)
                .setCategory(NotificationCompat.CATEGORY_MESSAGE)
                .setGroup(if (isBot) "bot.chat.$gatewayId.$sessionId" else "agent.session.$gatewayId.$sessionId")
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setDefaults(Notification.DEFAULT_ALL)
                .build()
        try {
            manager.notify(identifier, 0, notification)
        } catch (_: SecurityException) {
            return
        }
        rememberIdentifier(identifier)
    }

    private fun rememberIdentifier(identifier: String) {
        history.remember(identifier)
        preferences
            .edit()
            .putString(RECENT_IDENTIFIERS_KEY, JSONArray(history.identifiers).toString())
            .apply()
    }

    private companion object {
        const val CHANNEL_ID = "agent-alerts"
        const val RECENT_IDENTIFIERS_KEY = "recent_identifiers"
    }
}

/** 有界、可持久化的通知去重记录。仅在已提醒或执行结果在前台已读时写入。 */
internal class AgentNotificationHistory(
    saved: List<String>,
    private val maximumCount: Int = 256,
) {
    private val recent =
        saved
            .filter(String::isNotBlank)
            .distinct()
            .takeLast(maximumCount)
            .toMutableList()
    private val recentSet = recent.toMutableSet()
    val identifiers: List<String> get() = recent.toList()

    fun contains(identifier: String): Boolean = identifier in recentSet

    fun remember(identifier: String) {
        if (!recentSet.add(identifier)) return
        recent += identifier
        if (recent.size > maximumCount) recentSet -= recent.removeAt(0)
    }
}
