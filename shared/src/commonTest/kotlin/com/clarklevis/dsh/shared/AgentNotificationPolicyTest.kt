package com.clarklevis.dsh.shared

import com.clarklevis.dsh.shared.projection.AgentNotificationPolicy
import com.clarklevis.dsh.shared.projection.LocalAlertAction
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AgentNotificationPolicyTest {
    @Test fun scopeMatchesOnlyTheChosenSessionUnlessAllIsEnabled() {
        assertTrue(AgentNotificationPolicy.includesSession(AgentNotificationPolicy.defaultAllSessions, null, "web"))
        assertTrue(AgentNotificationPolicy.includesSession(false, "selected", "selected"))
        assertEquals(false, AgentNotificationPolicy.includesSession(false, null, "web"))
        assertEquals(false, AgentNotificationPolicy.includesSession(false, "selected", "web"))
    }

    @Test fun notificationsDefaultOnAndOnlyFireInBackground() {
        assertTrue(AgentNotificationPolicy.defaultEnabled)
        for (pending in listOf(true, false)) {
            assertEquals(LocalAlertAction.SKIP, AgentNotificationPolicy.localAction(false, true, pending))
            assertEquals(LocalAlertAction.NOTIFY, AgentNotificationPolicy.localAction(true, true, pending))
        }
    }

    @Test fun foregroundReadStateDoesNotDependOnTheSwitch() {
        for (enabled in listOf(true, false)) {
            assertEquals(LocalAlertAction.SKIP, AgentNotificationPolicy.localAction(enabled, false, true))
            assertEquals(LocalAlertAction.MARK_READ, AgentNotificationPolicy.localAction(enabled, false, false))
        }
    }
}
