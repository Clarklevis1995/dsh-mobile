package com.clarklevis.dsh.shared

import com.clarklevis.dsh.shared.facade.SharedPluginToggle
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SharedPluginToggleTest {
    @Test
    fun interruptedBundleUsesOnlyMatchingCatalogRow() {
        val toggle = SharedPluginToggle("r", "review", null, true)
        assertTrue(toggle.accepts("r"))
        assertFalse(toggle.accepts("other"))
        assertFalse(toggle.matchesRow("review", entry = false))
        toggle.interrupt()
        assertFalse(toggle.accepts("r"))
        assertFalse(toggle.accepts(null))
        assertFalse(toggle.matchesRow("review", entry = true))
        assertFalse(toggle.matchesRow("other", entry = false))
        assertTrue(toggle.matchesRow("review", entry = false))
        assertTrue(toggle.confirmed(true))
        assertFalse(toggle.confirmed(false))
    }

    @Test
    fun disabledEntryCannotBeConfirmedByParent() {
        val toggle = SharedPluginToggle("r", "bundle", "entry", false)
        toggle.interrupt()
        assertFalse(toggle.matchesRow("bundle", entry = false))
        assertTrue(toggle.matchesRow("entry", entry = true))
        assertFalse(toggle.confirmed(true))
        assertTrue(toggle.confirmed(false))
    }
}
