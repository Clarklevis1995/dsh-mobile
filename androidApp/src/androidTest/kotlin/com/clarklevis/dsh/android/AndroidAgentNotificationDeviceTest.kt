package com.clarklevis.dsh.android

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.os.Build
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.clarklevis.dsh.shared.facade.BotNotification
import com.clarklevis.dsh.shared.protocol.GatewayWireDecoder
import java.util.UUID
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AndroidAgentNotificationDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val system = context.getSystemService(NotificationManager::class.java)

    @Test
    fun localSwitchAppliesImmediatelyAndSurvivesManagerRestart() = runBlocking {
        val gateway = "notification-test-${UUID.randomUUID()}"
        grantNotificationPermission()
        val settings = LocalNotificationSettings(context)
        val original = settings.enabled
        val originalMaster = settings.masterEnabled
        val originalScope = settings.allSessions
        val manager = AndroidAgentNotificationManager(context) { false }
        val question = BotNotification("q", "chief", "Chief", "question", "Which?")
        try {
            settings.masterEnabled = true
            settings.enabled = false
            assertEquals(false, LocalNotificationSettings(context).enabled)
            manager.notifyBot(gateway, question)
            AndroidAgentNotificationManager(context) { false }.notifyApprovalRequired(gateway, "a", "s", "Test", null)
            delay(350)
            assertEquals(0, count(gateway))
            settings.enabled = true
            settings.masterEnabled = false
            manager.notifyBot(gateway, question)
            delay(250)
            assertEquals(0, count(gateway))
            settings.masterEnabled = true
            settings.allSessions = false
            manager.notifyQuestionRequired(gateway, "one", "web", "Web", null, selectedSessionId = "phone")
            manager.notifyBot(gateway, question)
            awaitCount(gateway, 1)
            assertEquals(false, LocalNotificationSettings(context).allSessions)
            settings.allSessions = true
            manager.notifyQuestionRequired(gateway, "one", "web", "Web", null, selectedSessionId = "phone")
            awaitCount(gateway, 2)
        } finally {
            settings.enabled = original
            settings.masterEnabled = originalMaster
            settings.allSessions = originalScope
            // 测试进程结束前等异步 apply 写盘，避免留下临时关闭状态。
            context.getSharedPreferences(NOTIFICATION_PREFERENCES, android.content.Context.MODE_PRIVATE).edit().commit()
            clear(gateway)
        }
    }

    @Test
    fun botAlertsReachSystemAndOnlyPendingRequestsReplay() = runBlocking {
        val gateway = "notification-test-${UUID.randomUUID()}"
        grantNotificationPermission()
        var foreground = true
        val manager = AndroidAgentNotificationManager(context) { foreground }
        val group = BotNotification("boot:1", "room", "Team", "group", "Ready")
        val question = BotNotification("q", "chief", "Chief", "question", "Which?")
        try {
            manager.notifyBot(gateway, group)
            manager.notifyBot(gateway, question)
            assertEquals(0, count(gateway))
            foreground = false
            manager.notifyBot(gateway, group)
            manager.notifyBot(gateway, question)
            manager.notifyBot(gateway, group.copy(id = "boot:2"))
            awaitCount(gateway, 2)
            val alert = system.activeNotifications.single { it.tag == "bot:$gateway:boot:2" }.notification
            assertEquals("bot.chat.$gateway.room", alert.group)
            assertTrue(alert.extras.getString(Notification.EXTRA_TEXT).orEmpty().contains("Ready"))
            assertTrue(alert.contentIntent != null)
            clear(gateway)
            AndroidAgentNotificationManager(context) { false }.notifyBot(gateway, question)
            delay(300)
            assertEquals(0, count(gateway))
        } finally { clear(gateway) }
    }

    @Test
    fun backgroundCompletionReachesSystemAndSurvivesManagerRestartWithoutDuplicate() = runBlocking {
        val gateway = "notification-test-${UUID.randomUUID()}"
        grantNotificationPermission()
        val manager = AndroidAgentNotificationManager(context, isInForeground = { false })
        val ended = requireNotNull(AndroidAgentExecutionNotifications().accept(
            GatewayWireDecoder.decode("""{"kind":"event","sessionId":"session","seq":42,"event":{"type":"turn/end"}}"""),
            emptySet()
        ))
        fun complete(notifier: AndroidAgentNotificationManager) = notifier.notifyExecutionEnded(
            gatewayId = gateway, sessionId = ended.sessionId, eventId = ended.eventId,
            sessionTitle = "Notification test", failed = ended.failed
        )
        try {
            complete(manager)
            awaitCount(gateway, 1)
            val notification = system.activeNotifications.single { it.tag?.contains(gateway) == true }.notification
            assertEquals(context.applicationContext.getString(R.string.agent_execution_completed_notification_title),
                notification.extras.getString(Notification.EXTRA_TITLE))
            assertTrue(notification.contentIntent != null)
            clear(gateway)
            complete(AndroidAgentNotificationManager(context, isInForeground = { false }))
            delay(300)
            assertEquals(0, count(gateway))
        } finally { clear(gateway) }
    }

    @Test
    fun foregroundQuestionsAndApprovalsCanStillNotifyAfterEnteringBackground() = runBlocking {
        val gateway = "notification-test-${UUID.randomUUID()}"
        grantNotificationPermission()
        var foreground = true
        val manager = AndroidAgentNotificationManager(context, isInForeground = { foreground })
        fun send() {
            manager.notifyQuestionRequired(gateway, "question", "session", "Notification test", "Choose a direction")
            manager.notifyApprovalRequired(gateway, "approval", "session", "Notification test", "Run command")
        }
        try {
            send()
            assertEquals(0, count(gateway))
            foreground = false
            send()
            awaitCount(gateway, 2)
        } finally { clear(gateway) }
    }

    private fun grantNotificationPermission() {
        if (Build.VERSION.SDK_INT >= 33) {
            instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    private fun count(gateway: String): Int = system.activeNotifications.count { it.tag?.contains(gateway) == true }

    private suspend fun awaitCount(gateway: String, expected: Int) = withTimeout(5_000) {
        while (count(gateway) != expected) delay(25)
    }

    private fun clear(gateway: String) {
        system.activeNotifications.filter { it.tag?.contains(gateway) == true }.forEach { system.cancel(it.tag, it.id) }
    }
}
