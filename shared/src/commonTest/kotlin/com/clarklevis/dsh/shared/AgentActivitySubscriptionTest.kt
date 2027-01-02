package com.clarklevis.dsh.shared

import com.clarklevis.dsh.shared.projection.AgentActivitySubscription
import kotlin.test.*

class AgentActivitySubscriptionTest {
    @Test fun onlyAConfirmedLocalMessageCanClaimTheActivity() {
        val activity = AgentActivitySubscription()
        assertFalse(activity.accept("g", "web", null, null))
        assertFalse(activity.accept("g", "web", "local", "other"))
        assertFalse(activity.includes("g", "web"))
        assertTrue(activity.accept("g", "s", "local", "local"))
        assertTrue(activity.includes("g", "s"))
        assertFalse(activity.includes("other", "s"))
        assertFalse(activity.includes("g", "web"))
        activity.finish("other", "s")
        assertTrue(activity.includes("g", "s"))
        assertTrue(activity.accept("g", "next", "2", "2"))
        assertFalse(activity.includes("g", "s"))
        activity.finish("g", "next")
        assertFalse(activity.includes("g", "next"))
    }

    @Test fun restoresOnlyAnAppInitiatedActivityWithoutReplacingCurrentWork() {
        val activity = AgentActivitySubscription()
        activity.restore("g", "old", false)
        assertFalse(activity.includes("g", "old"))
        activity.restore("g", "mine", true)
        activity.restore("g", "other", true)
        assertTrue(activity.includes("g", "mine"))
    }
}
